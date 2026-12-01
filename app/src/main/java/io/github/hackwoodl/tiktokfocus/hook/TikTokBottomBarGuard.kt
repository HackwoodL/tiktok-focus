package io.github.hackwoodl.tiktokfocus.hook

import android.app.Activity
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TabHost
import android.widget.TextView
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import io.github.hackwoodl.tiktokfocus.XLog
import io.github.hackwoodl.tiktokfocus.core.logic.BottomTabKind
import io.github.hackwoodl.tiktokfocus.core.logic.TikTokBottomBarMatcher
import io.github.hackwoodl.tiktokfocus.core.logic.TikTokFeedMatcher
import io.github.hackwoodl.tiktokfocus.core.logic.TikTokFocusPolicy
import io.github.hackwoodl.tiktokfocus.core.model.ModuleConfig
import java.lang.ref.WeakReference
import java.lang.reflect.Modifier

/**
 * TikTok v47.9.3 bottom navigation bar cleanup & tab-focus observer.
 *
 * Architecture highlights:
 * - Zero reliance on obfuscated resource IDs: hooks BottomTabNode's View-creating method
 *   (the unique View-returning method on BottomTabNode) and reads its unobfuscated tag()
 *   ("HOME", "FRIENDS_TAB", "SHOP_MALL", "PUBLISH", "NOTIFICATION", "USER");
 * - Hooks com.ss.android.ugc.aweme.ui.FragmentTabHost (extends android.widget.TabHost) to track
 *   the active bottom tab tag and notify TikTokFeedGuard immediately for focus-gated audio control;
 * - Does NOT hook Activity#onResume or call HostBridgeClient.refreshConfigIfNeeded() directly:
 *   all config hot-sync is driven by TikTokFeedGuard as the single unified coordinator;
 * - Always preserves Home and Profile; if the currently selected tab gets hidden, automatically
 *   switches back to Home.
 */
class TikTokBottomBarGuard {

    var onTabSelectionChanged: ((tabTag: String) -> Unit)? = null

    private val lock = Any()
    private val tabViewsByTag = LinkedHashMap<String, WeakReference<View>>()

    @Volatile private var cachedActivityRef: WeakReference<Activity>? = null
    @Volatile private var cachedTabHostRef: WeakReference<ViewGroup>? = null
    @Volatile private var cachedBottomContainerRef: WeakReference<ViewGroup>? = null
    @Volatile private var currentBottomTabTag: String = TikTokBottomBarMatcher.TAG_HOME
    @Volatile private var lastNotifiedTabTag: String? = null
    @Volatile private var businessModuleServiceClass: Class<*>? = null
    @Volatile private var businessModuleServiceInstance: Any? = null
    @Volatile private var lastTabDelayFlushMono: Long = 0L

    fun install(classLoader: ClassLoader) {
        installColdBootTabDelayGuard(classLoader)
        installBottomTabNodeHook(classLoader)
        installFragmentTabHostHook(classLoader)
    }

    /**
     * Prevents TikTok's cold-boot tab UI deferral (optimize_boot_perf_delay_tab_ui_bottom /
     * optimize_boot_perf_delay_tab_logo_black_4440) from leaving the bottom nav bar blank black
     * when our shield pauses/hides the first For You video before first-frame render fires.
     *
     * Uses unobfuscated public TikTok classes and signature-based hooks only:
     * 1. Hooks IColdBootTabDelayAppDiff$DowngradeInstance ()Z -> false and (J)J -> 0L while
     *    masterEnabled is active so bottom & top tabs build synchronously on frame 0;
     * 2. Caches BusinessModuleServiceImpl so flushColdBootTabDelayIfNeeded() can invoke
     *    notifyTabDelayRunsIfNeeded() if any other branch still queued deferred tab tasks.
     */
    private fun installColdBootTabDelayGuard(classLoader: ClassLoader) {
        businessModuleServiceClass = XposedHelpers.findClassIfExists(
            HookAnchors.BUSINESS_MODULE_SERVICE_IMPL_CLASS,
            classLoader
        )
        val diffImplCls = XposedHelpers.findClassIfExists(
            HookAnchors.COLD_BOOT_TAB_DELAY_DIFF_IMPL_CLASS,
            classLoader
        )
        if (diffImplCls == null) {
            XLog.d("未找到 IColdBootTabDelayAppDiff\$DowngradeInstance（将依赖 notifyTabDelayRunsIfNeeded 兜底）")
            return
        }
        try {
            var hookedBool = 0
            var hookedLong = 0
            for (m in diffImplCls.declaredMethods) {
                val mods = m.modifiers
                if (Modifier.isStatic(mods) || Modifier.isAbstract(mods) || m.isSynthetic || m.isBridge) continue
                val params = m.parameterTypes
                when {
                    params.isEmpty() && m.returnType == Boolean::class.javaPrimitiveType -> {
                        XposedBridge.hookMethod(m, object : XC_MethodHook() {
                            override fun beforeHookedMethod(param: MethodHookParam) {
                                if (HostBridgeClient.config.masterEnabled) {
                                    param.result = false
                                }
                            }
                        })
                        hookedBool++
                    }
                    params.size == 1 && params[0] == Long::class.javaPrimitiveType &&
                        m.returnType == Long::class.javaPrimitiveType -> {
                        XposedBridge.hookMethod(m, object : XC_MethodHook() {
                            override fun beforeHookedMethod(param: MethodHookParam) {
                                if (HostBridgeClient.config.masterEnabled) {
                                    param.result = 0L
                                }
                            }
                        })
                        hookedLong++
                    }
                }
            }
            XLog.i("已挂冷启动底栏防延迟 Hook (bool=$hookedBool, long=$hookedLong)")
        } catch (t: Throwable) {
            XLog.e("挂载冷启动底栏防延迟 Hook 失败（已忽略）", t)
        }
    }

    /**
     * Proactively flushes TikTok's deferred cold-boot tab UI queue via the unobfuscated
     * BusinessModuleServiceImpl.notifyTabDelayRunsIfNeeded() API on the main thread.
     */
    fun flushColdBootTabDelayIfNeeded(force: Boolean = false) {
        if (!HostBridgeClient.config.masterEnabled) return
        if (Looper.myLooper() != Looper.getMainLooper()) return
        if (!force && snapshotTrackedTabs().isNotEmpty()) return
        val nowMono = SystemClock.elapsedRealtime()
        if (!force && nowMono - lastTabDelayFlushMono < FLUSH_THROTTLE_MS) return
        lastTabDelayFlushMono = nowMono

        val svcCls = businessModuleServiceClass ?: return
        try {
            val svc = businessModuleServiceInstance ?: XposedHelpers.newInstance(svcCls).also {
                businessModuleServiceInstance = it
            }
            val enabled = (XposedHelpers.callMethod(svc, "isColdBootTabDelayEnabled") as? Boolean) ?: false
            if (enabled) {
                XposedHelpers.callMethod(svc, "notifyTabDelayRunsIfNeeded")
                if (HostBridgeClient.config.diagnosticEnabled) {
                    XLog.i("已主动冲刷 TikTok 冷启动延迟底栏/顶栏 UI 队列")
                }
            }
        } catch (_: Throwable) {}
    }

    /**
     * Ensures the bottom navigation bar container (X.05Dk and its bar-height wrapper) stays
     * VISIBLE with full opacity whenever the user is viewing a shielded Home screen.
     */
    fun ensureBottomBarVisibleWhileBlocked(activity: Activity? = null) {
        if (!HostBridgeClient.config.masterEnabled) return
        val act = activity ?: cachedActivityRef?.get()
        if (snapshotTrackedTabs().isEmpty()) {
            flushColdBootTabDelayIfNeeded()
            if (act != null && !act.isDestroyed && !act.isFinishing) {
                discoverBottomBarFallback(act)
            }
        }
        val container = resolveBottomContainerAnyVisibility() ?: return
        val screenH = try {
            container.resources.displayMetrics.heightPixels
        } catch (_: Throwable) {
            0
        }
        try {
            var changed = false
            if (container.visibility != View.VISIBLE) {
                container.visibility = View.VISIBLE
                changed = true
            }
            if (container.alpha < 0.99f) {
                container.alpha = 1f
                changed = true
            }
            if (container.translationY != 0f) {
                container.translationY = 0f
                changed = true
            }

            // Also ensure immediate bar-sized wrappers (e.g., LX/07aJ & its inner FrameLayout)
            // are visible without ever touching full-screen containers like VideoSeekBarMaskView.
            var parentView = container.parent as? ViewGroup
            var levels = 0
            while (parentView != null && levels < 2) {
                levels++
                val measuredH = parentView.height
                val lpH = parentView.layoutParams?.height ?: 0
                val isBarSized = if (measuredH > 0) {
                    TikTokFocusPolicy.isBottomBarSizedContainer(measuredH, screenH)
                } else {
                    lpH > 0 && TikTokFocusPolicy.isBottomBarSizedContainer(lpH, screenH)
                }
                if (!isBarSized) break
                if (parentView.visibility != View.VISIBLE) {
                    parentView.visibility = View.VISIBLE
                    changed = true
                }
                if (parentView.alpha < 0.99f) {
                    parentView.alpha = 1f
                    changed = true
                }
                if (parentView.translationY != 0f) {
                    parentView.translationY = 0f
                    changed = true
                }
                parentView = parentView.parent as? ViewGroup
            }

            // Rescue any visible non-hidden tab child stuck at alpha == 0f without ever
            // revealing host tabs that TikTok itself intentionally kept GONE.
            val cfg = HostBridgeClient.config
            for ((tag, tabView) in snapshotTrackedTabs()) {
                val kind = (tabView.getTag(HookAnchors.KEY_TAB_KIND) as? BottomTabKind)
                    ?: TikTokBottomBarMatcher.classifyTab(tag, tabView.contentDescription?.toString(), extractVisibleLabel(tabView))
                if (!TikTokBottomBarMatcher.shouldHideTab(kind, cfg) &&
                    tabView.visibility == View.VISIBLE &&
                    tabView.alpha < 0.05f
                ) {
                    tabView.alpha = 1f
                    changed = true
                }
            }

            if (changed) {
                container.requestLayout()
                if (cfg.diagnosticEnabled) {
                    XLog.i("已强制恢复首页屏蔽态底栏容器可见性")
                }
            }
        } catch (_: Throwable) {}
    }

    private fun installBottomTabNodeHook(classLoader: ClassLoader) {
        val nodeCls = XposedHelpers.findClassIfExists(HookAnchors.BOTTOM_TAB_NODE_CLASS, classLoader)
        if (nodeCls == null) {
            XLog.d("未找到 BottomTabNode 类（将使用视图树兜底识别底栏）")
            return
        }
        try {
            var hooked = 0
            for (m in nodeCls.declaredMethods) {
                val mods = m.modifiers
                if (Modifier.isStatic(mods) || Modifier.isAbstract(mods) || m.isSynthetic || m.isBridge) continue
                if (!View::class.java.isAssignableFrom(m.returnType)) continue
                XposedBridge.hookMethod(m, object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        try {
                            val tabView = param.result as? View ?: return
                            val tag = try {
                                XposedHelpers.callMethod(param.thisObject, "tag") as? String
                            } catch (_: Throwable) {
                                null
                            } ?: return
                            registerTabView(tag, tabView)
                        } catch (_: Throwable) {}
                    }
                })
                hooked++
            }
            XLog.i("已挂底栏 BottomTabNode View 创建 Hook ($hooked 个方法)")
        } catch (t: Throwable) {
            XLog.e("挂载 BottomTabNode Hook 失败（已忽略）", t)
        }
    }

    private fun installFragmentTabHostHook(classLoader: ClassLoader) {
        val tabHostCls = XposedHelpers.findClassIfExists(HookAnchors.FRAGMENT_TAB_HOST_CLASS, classLoader)
        if (tabHostCls == null) {
            XLog.d("未找到 FragmentTabHost 类（跳过）")
            return
        }
        try {
            XposedBridge.hookAllMethods(tabHostCls, "onAttachedToWindow", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        val host = param.thisObject as? ViewGroup ?: return
                        cachedTabHostRef = WeakReference(host)
                        readCurrentTabTag(host)?.let { currentBottomTabTag = it }
                    } catch (_: Throwable) {}
                }
            })
            XposedBridge.hookAllMethods(tabHostCls, "onTabChanged", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        val host = param.thisObject as? ViewGroup
                        if (host != null) cachedTabHostRef = WeakReference(host)
                        val tag = (param.args?.firstOrNull() as? String) ?: host?.let { readCurrentTabTag(it) } ?: return
                        notifyTabChangedIfNeeded(tag)
                    } catch (_: Throwable) {}
                }
            })
            // FragmentTabHost inherits setCurrentTabByTag from android.widget.TabHost without overriding it
            XposedBridge.hookAllMethods(TabHost::class.java, "setCurrentTabByTag", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        val host = param.thisObject as? ViewGroup ?: return
                        if (!tabHostCls.isInstance(host)) return
                        cachedTabHostRef = WeakReference(host)
                        val tag = (param.args?.firstOrNull() as? String) ?: readCurrentTabTag(host) ?: return
                        notifyTabChangedIfNeeded(tag)
                    } catch (_: Throwable) {}
                }
            })
            XLog.i("已挂 FragmentTabHost 切换 Hook: onTabChanged / TabHost#setCurrentTabByTag")
        } catch (t: Throwable) {
            XLog.e("挂载 FragmentTabHost Hook 失败（已忽略）", t)
        }
    }

    private fun notifyTabChangedIfNeeded(tag: String) {
        if (tag.isBlank()) return
        currentBottomTabTag = tag
        if (lastNotifiedTabTag == tag) return
        lastNotifiedTabTag = tag
        onTabSelectionChanged?.invoke(tag)
    }

    fun syncForActivity(activity: Activity?) {
        val act = activity ?: return
        if (act.isDestroyed || act.isFinishing) return
        if (!TikTokFeedMatcher.isMainHostActivityName(act.javaClass.name)) return
        cachedActivityRef = WeakReference(act)

        val tabHost = resolveTabHost(act)
        if (tabHost != null) {
            readCurrentTabTag(tabHost)?.let {
                currentBottomTabTag = it
                lastNotifiedTabTag = it
            }
        }

        if (snapshotTrackedTabs().isEmpty()) {
            flushColdBootTabDelayIfNeeded()
            discoverBottomBarFallback(act)
        }

        applyToTrackedTabs(HostBridgeClient.config)
    }

    fun syncTracked() {
        val act = cachedActivityRef?.get()
        if (act != null && !act.isDestroyed && !act.isFinishing) {
            resolveTabHost(act)?.let { host ->
                readCurrentTabTag(host)?.let { currentBottomTabTag = it }
            }
        }
        applyToTrackedTabs(HostBridgeClient.config)
    }

    /** Returns true when the active bottom tab hosts a passive feed (Home / Friends / Shop / Explore). */
    fun isCurrentTabFeedContainer(activity: Activity? = null): Boolean {
        val host = cachedTabHostRef?.get()?.takeIf { it.isAttachedToWindow }
            ?: activity?.let { resolveTabHost(it) }
        val liveTag = host?.let { readCurrentTabTag(it) }
        if (!liveTag.isNullOrBlank()) {
            currentBottomTabTag = liveTag
        }
        return TikTokBottomBarMatcher.isFeedBottomTabTag(currentBottomTabTag)
    }

    /** Returns top screen Y coordinate of the visible bottom nav bar for optical vertical centering. */
    fun getVisibleBottomNavTopOnScreen(): Int? {
        val container = resolveVisibleBottomContainer() ?: return null
        return try {
            val loc = IntArray(2)
            container.getLocationOnScreen(loc)
            if (loc[1] > 0) loc[1] else null
        } catch (_: Throwable) {
            null
        }
    }

    private fun registerTabView(tag: String, view: View) {
        val kind = TikTokBottomBarMatcher.classifyTab(
            tabTag = tag,
            contentDesc = view.contentDescription?.toString(),
            labelText = extractVisibleLabel(view)
        )
        try {
            view.setTag(HookAnchors.KEY_TAB_TAG, tag)
            view.setTag(HookAnchors.KEY_TAB_KIND, kind)
        } catch (_: Throwable) {}

        synchronized(lock) {
            tabViewsByTag[tag] = WeakReference(view)
        }

        attachGuardListeners(view)
        view.post {
            try {
                attachGuardListeners(view)
                applyToTrackedTabs(HostBridgeClient.config)
            } catch (_: Throwable) {}
        }
    }

    private fun attachGuardListeners(tabView: View) {
        if (tabView.getTag(HookAnchors.KEY_BOTTOM_BAR_GUARDED) != true) {
            try {
                tabView.setTag(HookAnchors.KEY_BOTTOM_BAR_GUARDED, true)
                tabView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                    applyToTrackedTabs(HostBridgeClient.config)
                }
            } catch (_: Throwable) {}
        }
        val parent = tabView.parent as? ViewGroup ?: return
        cachedBottomContainerRef = WeakReference(parent)
        if (parent.getTag(HookAnchors.KEY_BOTTOM_BAR_GUARDED) != true) {
            try {
                parent.setTag(HookAnchors.KEY_BOTTOM_BAR_GUARDED, true)
                parent.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                    applyToTrackedTabs(HostBridgeClient.config)
                }
            } catch (_: Throwable) {}
        }
    }

    private fun applyToTrackedTabs(config: ModuleConfig) {
        val entries = snapshotTrackedTabs()
        if (entries.isEmpty()) return

        val liveCurTag = cachedTabHostRef?.get()?.takeIf { it.isAttachedToWindow }?.let { readCurrentTabTag(it) }
        if (!liveCurTag.isNullOrBlank()) {
            currentBottomTabTag = liveCurTag
        }

        var anyChanged = false
        var hidingCurrentTab = false
        var homeView: View? = null
        var parentToRelayout: ViewGroup? = null

        for ((tag, view) in entries) {
            val kind = (view.getTag(HookAnchors.KEY_TAB_KIND) as? BottomTabKind)
                ?: TikTokBottomBarMatcher.classifyTab(tag, view.contentDescription?.toString(), extractVisibleLabel(view))
            if (kind == BottomTabKind.HOME) {
                homeView = view
            }
            val wasHiddenByModule = view.getTag(HookAnchors.KEY_HIDDEN_BY_MODULE) == true

            if (kind == BottomTabKind.HOME || kind == BottomTabKind.PROFILE || kind == BottomTabKind.OTHER) {
                if (wasHiddenByModule) {
                    view.setTag(HookAnchors.KEY_HIDDEN_BY_MODULE, null)
                    view.visibility = View.VISIBLE
                    view.isClickable = true
                    view.isEnabled = true
                    anyChanged = true
                }
                continue
            }

            val shouldHide = TikTokBottomBarMatcher.shouldHideTab(kind, config)
            if (shouldHide) {
                val isCurrentByTag = currentBottomTabTag.equals(tag, ignoreCase = true) ||
                    TikTokBottomBarMatcher.classifyTab(currentBottomTabTag) == kind
                if (view.isSelected || isCurrentByTag) {
                    hidingCurrentTab = true
                }
                if (view.visibility != View.GONE) {
                    view.setTag(HookAnchors.KEY_HIDDEN_BY_MODULE, true)
                    view.visibility = View.GONE
                    anyChanged = true
                }
                if (view.getTag(HookAnchors.KEY_HIDDEN_BY_MODULE) == true) {
                    if (view.isClickable) view.isClickable = false
                    if (view.isEnabled) view.isEnabled = false
                }
                if (parentToRelayout == null) parentToRelayout = view.parent as? ViewGroup
            } else if (wasHiddenByModule) {
                view.setTag(HookAnchors.KEY_HIDDEN_BY_MODULE, null)
                if (view.visibility != View.VISIBLE) {
                    view.visibility = View.VISIBLE
                    anyChanged = true
                }
                if (!view.isClickable) view.isClickable = true
                if (!view.isEnabled) view.isEnabled = true
                if (parentToRelayout == null) parentToRelayout = view.parent as? ViewGroup
            }
        }

        if (hidingCurrentTab) {
            switchBackToHome(homeView)
        }

        if (anyChanged) {
            try {
                parentToRelayout?.requestLayout()
            } catch (_: Throwable) {}
            if (config.diagnosticEnabled) {
                XLog.i("底栏状态已更新 tabs=${entries.map { it.first }} hide=${config.hideFriendsTab}/${config.hideShopTab}/${config.hidePublishButton}/${config.hideInboxTab}")
            }
        }
    }

    private fun switchBackToHome(homeView: View?) {
        val anchor = homeView ?: cachedTabHostRef?.get() ?: return
        val switchAction = Runnable {
            try {
                val host = cachedTabHostRef?.get()?.takeIf { it.isAttachedToWindow }
                val cur = host?.let { readCurrentTabTag(it) } ?: currentBottomTabTag
                if (cur.equals(TikTokBottomBarMatcher.TAG_HOME, ignoreCase = true)) return@Runnable

                // Prefer real click on Home tab so TabChangeManager updates both FragmentTabHost and bottom-bar highlight
                if (homeView != null && homeView.isAttachedToWindow && homeView.visibility == View.VISIBLE) {
                    try {
                        homeView.performClick()
                    } catch (_: Throwable) {}
                }

                // Fallback to FragmentTabHost.setCurrentTabByTag("HOME") if click did not switch
                val afterClick = host?.let { readCurrentTabTag(it) }
                if (host != null && !TikTokBottomBarMatcher.TAG_HOME.equals(afterClick, ignoreCase = true)) {
                    try {
                        XposedHelpers.callMethod(host, "setCurrentTabByTag", TikTokBottomBarMatcher.TAG_HOME)
                    } catch (_: Throwable) {}
                }

                currentBottomTabTag = TikTokBottomBarMatcher.TAG_HOME
                lastNotifiedTabTag = TikTokBottomBarMatcher.TAG_HOME
                onTabSelectionChanged?.invoke(TikTokBottomBarMatcher.TAG_HOME)
                XLog.i("当前选中的底栏入口已被隐藏，已自动切回 Home")
            } catch (t: Throwable) {
                XLog.d("切回 Home Tab 失败（已忽略）: ${t.message}")
            }
        }

        if (anchor.isInLayout) {
            anchor.post(switchAction)
        } else {
            switchAction.run()
        }
    }

    private fun resolveTabHost(activity: Activity): ViewGroup? {
        val cached = cachedTabHostRef?.get()
        if (cached != null && cached.isAttachedToWindow) return cached
        val decor = try {
            activity.window?.decorView as? ViewGroup
        } catch (_: Throwable) {
            null
        } ?: return null
        val found = findFragmentTabHost(decor, 0) ?: return null
        cachedTabHostRef = WeakReference(found)
        return found
    }

    private fun findFragmentTabHost(vg: ViewGroup, depth: Int): ViewGroup? {
        if (depth > HookAnchors.MAX_TREE_DEPTH) return null
        if (vg.javaClass.name == HookAnchors.FRAGMENT_TAB_HOST_CLASS ||
            vg.javaClass.simpleName == "FragmentTabHost"
        ) {
            return vg
        }
        for (i in 0 until vg.childCount) {
            val c = vg.getChildAt(i) as? ViewGroup ?: continue
            val hit = findFragmentTabHost(c, depth + 1)
            if (hit != null) return hit
        }
        return null
    }

    private fun readCurrentTabTag(tabHost: ViewGroup): String? = try {
        XposedHelpers.callMethod(tabHost, "getCurrentTabTag") as? String
    } catch (_: Throwable) {
        null
    }

    /** Fallback bottom-bar discovery if BottomTabNode was skipped on a future TikTok build. */
    private fun discoverBottomBarFallback(activity: Activity) {
        val decor = try {
            activity.window?.decorView as? ViewGroup
        } catch (_: Throwable) {
            null
        } ?: return
        val screenH = activity.resources.displayMetrics.heightPixels
        val row = findBottomTabRowFallback(decor, 0, screenH) ?: return
        cachedBottomContainerRef = WeakReference(row)
        for (i in 0 until row.childCount) {
            val child = row.getChildAt(i) ?: continue
            val desc = child.contentDescription?.toString()
            val label = extractVisibleLabel(child)
            val kind = TikTokBottomBarMatcher.classifyTab(null, desc, label)
            val syntheticTag = when (kind) {
                BottomTabKind.HOME -> TikTokBottomBarMatcher.TAG_HOME
                BottomTabKind.FRIENDS -> TikTokBottomBarMatcher.TAG_FRIENDS
                BottomTabKind.SHOP -> TikTokBottomBarMatcher.TAG_SHOP
                BottomTabKind.PUBLISH -> TikTokBottomBarMatcher.TAG_PUBLISH
                BottomTabKind.INBOX -> TikTokBottomBarMatcher.TAG_INBOX
                BottomTabKind.PROFILE -> TikTokBottomBarMatcher.TAG_PROFILE
                BottomTabKind.OTHER -> continue
            }
            registerTabView(syntheticTag, child)
        }
    }

    private fun findBottomTabRowFallback(vg: ViewGroup, depth: Int, screenH: Int): ViewGroup? {
        if (depth > 20) return null
        if (vg is LinearLayout && vg.orientation == LinearLayout.HORIZONTAL && vg.childCount in 4..6) {
            val loc = IntArray(2)
            try {
                vg.getLocationOnScreen(loc)
                if (loc[1] > screenH * 0.78f && vg.height in 1..(screenH * 0.2f).toInt()) {
                    var hasHome = false
                    var hasProfile = false
                    for (i in 0 until vg.childCount) {
                        val c = vg.getChildAt(i) ?: continue
                        val k = TikTokBottomBarMatcher.classifyTab(null, c.contentDescription?.toString(), extractVisibleLabel(c))
                        if (k == BottomTabKind.HOME) hasHome = true
                        if (k == BottomTabKind.PROFILE) hasProfile = true
                    }
                    if (hasHome && hasProfile) return vg
                }
            } catch (_: Throwable) {}
        }
        for (i in 0 until vg.childCount) {
            val c = vg.getChildAt(i) as? ViewGroup ?: continue
            val hit = findBottomTabRowFallback(c, depth + 1, screenH)
            if (hit != null) return hit
        }
        return null
    }

    private fun resolveBottomContainerAnyVisibility(): ViewGroup? {
        val c = cachedBottomContainerRef?.get()
        if (c != null && c.isAttachedToWindow) return c
        for ((_, v) in snapshotTrackedTabs()) {
            if (!v.isAttachedToWindow) continue
            val p = v.parent as? ViewGroup
            if (p != null && p.isAttachedToWindow) {
                cachedBottomContainerRef = WeakReference(p)
                return p
            }
        }
        return null
    }

    private fun resolveVisibleBottomContainer(): View? {
        val c = cachedBottomContainerRef?.get()
        if (c != null && c.isAttachedToWindow && c.visibility == View.VISIBLE) return c
        val entries = snapshotTrackedTabs()
        for ((_, v) in entries) {
            if (v.isAttachedToWindow && v.visibility == View.VISIBLE) {
                val p = v.parent as? ViewGroup
                if (p != null && p.visibility == View.VISIBLE) {
                    cachedBottomContainerRef = WeakReference(p)
                    return p
                }
                return v
            }
        }
        return null
    }

    private fun snapshotTrackedTabs(): List<Pair<String, View>> = synchronized(lock) {
        val out = ArrayList<Pair<String, View>>()
        val stale = ArrayList<String>()
        for ((tag, ref) in tabViewsByTag) {
            val v = ref.get()
            if (v == null) {
                stale.add(tag)
            } else {
                out.add(tag to v)
            }
        }
        for (k in stale) tabViewsByTag.remove(k)
        out
    }

    private fun extractVisibleLabel(view: View): String? {
        if (view is TextView) {
            val t = view.text?.toString()?.trim()
            if (!t.isNullOrEmpty() && t.none { it.isDigit() }) {
                return t
            }
            return null
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                val c = view.getChildAt(i) ?: continue
                val t = extractVisibleLabel(c)
                if (t != null) return t
            }
        }
        return null
    }

    companion object {
        private const val FLUSH_THROTTLE_MS = 400L
    }
}
