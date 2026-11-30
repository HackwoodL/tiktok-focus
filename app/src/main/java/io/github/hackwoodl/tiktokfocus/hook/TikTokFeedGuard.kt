package io.github.hackwoodl.tiktokfocus.hook

import android.app.Activity
import android.content.Context
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.LinearLayout
import android.widget.Toast
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import io.github.hackwoodl.tiktokfocus.XLog
import io.github.hackwoodl.tiktokfocus.core.logic.DisciplineEngine
import io.github.hackwoodl.tiktokfocus.core.logic.TikTokBottomBarMatcher
import io.github.hackwoodl.tiktokfocus.core.logic.TikTokFeedMatcher
import io.github.hackwoodl.tiktokfocus.core.logic.TikTokFocusPolicy
import io.github.hackwoodl.tiktokfocus.core.logic.TimeFormatter
import io.github.hackwoodl.tiktokfocus.core.model.BlockReason
import io.github.hackwoodl.tiktokfocus.core.model.FloatingPillMode
import io.github.hackwoodl.tiktokfocus.core.model.GateDecision
import io.github.hackwoodl.tiktokfocus.core.model.ModuleConfig
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.IdentityHashMap
import java.util.WeakHashMap

/**
 * TikTok home feed guard & single unified config hot-sync coordinator.
 *
 * - Single coordinated entry for HostBridgeClient.refreshConfigIfNeeded() (no competing Activity#onResume
 *   in TikTokBottomBarGuard, preventing lost configVersion updates);
 * - Pre-mutes on MainActivity#onCreate / onStart BEFORE first For You video starts (zero cold-start leak);
 * - Immediately unmutes on non-main Activity#onStart / onResume (Search, single video DetailActivity,
 *   LivePlayActivity, Profile, Chat) and when switching to Inbox / Profile bottom tabs or Following (when allowed);
 * - Shields For You, Following (optional hot-toggleable allowlist), Friends, Shop, LIVE, STEM, Explore,
 *   Topic, Repost, Series, and Nearby feeds with pure-black AMOLED (#000000) overlay while keeping the top
 *   Search button, top tabs, and bottom navigation bar 100% accessible.
 */
class TikTokFeedGuard(
    private val audioSilencer: TikTokAudioSilencer,
    private val bottomBarGuard: TikTokBottomBarGuard
) {

    private val feedRoots = Collections.newSetFromMap(WeakHashMap<ViewGroup, Boolean>())
    private val excludedRoots = WeakHashMap<ViewGroup, WeakReference<Any>>()
    private val startedNonHomeSafs = Collections.newSetFromMap(WeakHashMap<Any, Boolean>())
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private val reminderCallbacks = ArrayList<Runnable>()

    @Volatile private var mainActivityRef: WeakReference<Activity>? = null
    @Volatile private var activeFeedRootRef: WeakReference<ViewGroup>? = null
    @Volatile private var isMainActivityForeground: Boolean = false
    @Volatile private var lastTopSafIsHome: Boolean = true
    @Volatile private var scheduledForBrowseUntil = 0L
    @Volatile private var lastAppliedConfigVersion = -1L
    @Volatile private var lastMasterEnabled: Boolean = true

    private val postSwipeAudioSyncRunnable = Runnable {
        syncAudioFocusState(force = false)
    }

    private val overlayRenderer: TikTokOverlayRenderer by lazy {
        TikTokOverlayRenderer(
            evaluateCurrentGate = { evaluateNow() },
            onStartBrowseRequested = { minutes, ctx -> startBrowseSession(minutes, ctx) },
            onEndBrowseEarlyRequested = { ctx -> endBrowseEarly(ctx) },
            getBottomNavTopOnScreen = { bottomBarGuard.getVisibleBottomNavTopOnScreen() }
        )
    }

    private val reblackRunnable = Runnable { settleAndRelock(endedEarly = false) }

    private val pillTickerRunnable = object : Runnable {
        override fun run() {
            val cfg = HostBridgeClient.config
            if (!cfg.masterEnabled || cfg.permanentBlockMode) {
                cancelScheduledTimers()
                overlayRenderer.removeFloatingPill()
                return
            }
            val nowWall = System.currentTimeMillis()
            val nowMono = SystemClock.elapsedRealtime()
            val left = DisciplineEngine.browseRemainingMs(HostBridgeClient.timerSnapshot, nowWall, nowMono)
            if (left <= 0L) {
                settleAndRelock(endedEarly = false)
                return
            }
            val inLastMinute = left <= ModuleConfig.LAST_MINUTE_PILL_SECONDS * 1000L
            val inFinalWarning = left <= ModuleConfig.FINAL_WARNING_SECONDS * 1000L
            val act = mainActivityRef?.get()
            val topIsHome = if (act != null) resolveLiveTopSafIsHome(act) else lastTopSafIsHome
            lastTopSafIsHome = topIsHome
            val onFeedTab = bottomBarGuard.isCurrentTabFeedContainer(act)
            val shouldShowPill = isMainActivityForeground && topIsHome && onFeedTab &&
                !hasVisibleExcludedRootOnScreen() && when (cfg.floatingPillMode) {
                    FloatingPillMode.ALWAYS -> true
                    FloatingPillMode.LAST_MINUTE -> inLastMinute
                    FloatingPillMode.OFF -> false
                }
            if (shouldShowPill) {
                overlayRenderer.showOrUpdateFloatingPill(
                    activity = mainActivityRef?.get(),
                    remainingMs = left,
                    isFinalCountdown = inFinalWarning
                )
            } else {
                overlayRenderer.removeFloatingPill()
            }
            val nextDelay = if (shouldShowPill || left <= (ModuleConfig.LAST_MINUTE_PILL_SECONDS + 5) * 1000L) 1000L else 5000L
            mainHandler.postDelayed(this, nextDelay)
        }
    }

    fun install(classLoader: ClassLoader) {
        installActivityFocusHooks()
        installFragmentHooks(classLoader)
    }

    /**
     * Unified Activity focus & config-sync hook:
     * - MainActivity#onCreate / onStart pre-mutes before the first For You video renders audio (zero cold-start leak);
     * - Non-main Activity#onStart / onResume immediately unmutes and hides the floating pill;
     * - MainActivity#onResume performs the single authoritative config hot-sync and refreshes both feeds and bottom bar.
     */
    private fun installActivityFocusHooks() {
        try {
            XposedBridge.hookAllMethods(Activity::class.java, "onCreate", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    try {
                        val act = param.thisObject as? Activity ?: return
                        if (!TikTokFeedMatcher.isMainHostActivityName(act.javaClass.name)) return
                        HostBridgeClient.attachContext(act)
                        applyForceLockIfRequested()
                        settleIfExpiredUnsettled()
                        isMainActivityForeground = true
                        lastTopSafIsHome = true
                        mainActivityRef = WeakReference(act)
                        syncAudioFocusState(force = true)
                    } catch (_: Throwable) {}
                }
            })

            XposedBridge.hookAllMethods(Activity::class.java, "onStart", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        val act = param.thisObject as? Activity ?: return
                        if (TikTokFeedMatcher.isMainHostActivityName(act.javaClass.name)) {
                            HostBridgeClient.attachContext(act)
                            applyForceLockIfRequested()
                            settleIfExpiredUnsettled()
                            isMainActivityForeground = true
                            mainActivityRef = WeakReference(act)
                            lastTopSafIsHome = resolveLiveTopSafIsHome(act)
                            syncAudioFocusState(force = false)
                        } else {
                            isMainActivityForeground = false
                            audioSilencer.setMuted(false, force = true)
                            overlayRenderer.removeFloatingPill()
                        }
                    } catch (_: Throwable) {}
                }
            })

            XposedBridge.hookAllMethods(Activity::class.java, "onResume", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        val act = param.thisObject as? Activity ?: return
                        HostBridgeClient.attachContext(act)
                        val isMain = TikTokFeedMatcher.isMainHostActivityName(act.javaClass.name)
                        isMainActivityForeground = isMain
                        if (!isMain) {
                            audioSilencer.setMuted(false, force = true)
                            overlayRenderer.removeFloatingPill()
                            return
                        }
                        mainActivityRef = WeakReference(act)
                        lastTopSafIsHome = resolveLiveTopSafIsHome(act)
                        HostBridgeClient.refreshConfigIfNeeded(bypassThrottle = true)
                        applyForceLockIfRequested()
                        settleIfExpiredUnsettled()
                        bottomBarGuard.syncForActivity(act)
                        act.window?.decorView?.post { bottomBarGuard.syncForActivity(act) }
                        refreshAllTrackedRoots(forceMuteCheck = true)
                    } catch (t: Throwable) {
                        XLog.e("Activity#onResume 焦点同步异常（已忽略）", t)
                    }
                }
            })

            // Runs inside FragmentActivity#onStop BEFORE Fragment#onStop dispatches, so backgrounding
            // TikTok from a non-home SAF page (e.g., PiP/Live) never looks like returning to Home.
            XposedBridge.hookAllMethods(Activity::class.java, "onStop", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    try {
                        val act = param.thisObject as? Activity ?: return
                        if (mainActivityRef?.get() === act) {
                            isMainActivityForeground = false
                            overlayRenderer.removeFloatingPill()
                        }
                    } catch (_: Throwable) {}
                }
            })
            XLog.i("已挂 Activity 统一焦点与热同步 Hook: onCreate / onStart / onResume / onStop")
        } catch (t: Throwable) {
            XLog.e("挂载 Activity 焦点 Hook 失败", t)
        }
    }

    private fun installFragmentHooks(classLoader: ClassLoader) {
        for (clazzName in HookAnchors.FRAGMENT_BASE_CLASSES) {
            val fragClass = XposedHelpers.findClassIfExists(clazzName, classLoader) ?: continue
            for (method in HookAnchors.FRAGMENT_LIFECYCLE_METHODS) {
                val mName = method
                try {
                    XposedBridge.hookAllMethods(fragClass, method, object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            try {
                                onFragmentLifecycle(param.thisObject, mName)
                            } catch (t: Throwable) {
                                XLog.e("Fragment 回调异常（已忽略）", t)
                            }
                        }
                    })
                    XLog.i("已挂 Fragment Hook: $clazzName#$method")
                } catch (t: Throwable) {
                    XLog.e("挂载 $clazzName#$method 失败", t)
                }
            }

            try {
                XposedBridge.hookAllMethods(fragClass, "onStart", object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        try {
                            onFragmentStart(param.thisObject)
                        } catch (_: Throwable) {}
                    }
                })
                XLog.i("已挂 Fragment Hook: $clazzName#onStart")
            } catch (t: Throwable) {
                XLog.d("挂载 $clazzName#onStart 失败: ${t.message}")
            }

            for (teardownMethod in HookAnchors.FRAGMENT_TEARDOWN_METHODS) {
                try {
                    XposedBridge.hookAllMethods(fragClass, teardownMethod, object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            try {
                                onFragmentTeardown(param.thisObject)
                            } catch (_: Throwable) {}
                        }
                    })
                    XLog.i("已挂 Fragment Hook: $clazzName#$teardownMethod")
                } catch (t: Throwable) {
                    XLog.d("挂载 $clazzName#$teardownMethod 失败: ${t.message}")
                }
            }

            try {
                XposedBridge.hookAllMethods(fragClass, "onHiddenChanged", object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        try {
                            val hidden = param.args?.firstOrNull() as? Boolean ?: return
                            onFragmentVisibilityChanged(param.thisObject, visible = !hidden, source = "onHiddenChanged")
                        } catch (_: Throwable) {}
                    }
                })
                XLog.i("已挂 Fragment Hook: $clazzName#onHiddenChanged")
            } catch (t: Throwable) {
                XLog.d("挂载 $clazzName#onHiddenChanged 失败: ${t.message}")
            }

            try {
                XposedBridge.hookAllMethods(fragClass, "setUserVisibleHint", object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        try {
                            val isVisible = param.args?.firstOrNull() as? Boolean ?: return
                            onFragmentVisibilityChanged(param.thisObject, visible = isVisible, source = "setUserVisibleHint")
                        } catch (_: Throwable) {}
                    }
                })
                XLog.i("已挂 Fragment Hook: $clazzName#setUserVisibleHint")
            } catch (t: Throwable) {
                XLog.d("挂载 $clazzName#setUserVisibleHint 失败: ${t.message}")
            }
        }
    }

    /** Triggered by TikTokBottomBarGuard when FragmentTabHost switches bottom tabs. */
    fun onBottomTabChanged(tabTag: String) {
        if (!TikTokBottomBarMatcher.isFeedBottomTabTag(tabTag)) {
            audioSilencer.setMuted(false, force = true)
            overlayRenderer.removeFloatingPill()
            return
        }
        synchronized(excludedRoots) { excludedRoots.clear() }
        val changed = HostBridgeClient.refreshConfigIfNeeded()
        applyForceLockIfRequested()
        settleIfExpiredUnsettled()
        val needsBottomSync = changed || HostBridgeClient.config.configVersion != lastAppliedConfigVersion
        refreshAllTrackedRoots(forceMuteCheck = true)
        if (needsBottomSync) {
            bottomBarGuard.syncTracked()
        }
    }

    private fun onFragmentStart(fragment: Any?) {
        if (fragment == null) return
        val hostAct = fragmentActivityOf(fragment)
        if (hostAct != null && !TikTokFeedMatcher.isMainHostActivityName(hostAct.javaClass.name)) {
            audioSilencer.setMuted(false, force = true)
            overlayRenderer.removeFloatingPill()
            return
        }
        if (isNonHomeSafFragment(fragment)) {
            synchronized(startedNonHomeSafs) { startedNonHomeSafs.add(fragment) }
            val isCandidate = TikTokFocusPolicy.isForegroundSafCandidate(
                isHidden = isFragmentHiddenIncludingAncestors(fragment),
                isRemovingOrDetached = isFragmentRemovingOrDetached(fragment)
            )
            if (isCandidate) {
                lastTopSafIsHome = false
                audioSilencer.setMuted(false, force = true)
                overlayRenderer.removeFloatingPill()
            }
        }
    }

    private fun onFragmentTeardown(fragment: Any?) {
        if (fragment == null) return
        if (isNonHomeSafFragment(fragment)) {
            synchronized(startedNonHomeSafs) { startedNonHomeSafs.remove(fragment) }
            val hostAct = fragmentActivityOf(fragment) ?: mainActivityRef?.get()
            if (hostAct != null && !TikTokFeedMatcher.isMainHostActivityName(hostAct.javaClass.name)) return
            if (!isMainActivityForeground) return
            val topIsHome = resolveLiveTopSafIsHome(hostAct, excludingFragment = fragment)
            val changed = lastTopSafIsHome != topIsHome
            lastTopSafIsHome = topIsHome
            if (topIsHome) {
                refreshAllTrackedRoots(forceMuteCheck = true)
            } else if (changed) {
                syncAudioFocusState(force = true)
            }
            return
        }
        val root = fragmentViewOf(fragment) as? ViewGroup
        if (removeExcludedRoot(root, fragment) && isMainActivityForeground) {
            syncAudioFocusState(force = true)
        }
    }

    private fun onFragmentVisibilityChanged(fragment: Any?, visible: Boolean, source: String) {
        if (fragment == null) return
        val hostAct = fragmentActivityOf(fragment)
        if (hostAct != null && !TikTokFeedMatcher.isMainHostActivityName(hostAct.javaClass.name)) {
            if (visible) audioSilencer.setMuted(false, force = true)
            return
        }

        val fragName = fragment.javaClass.name
        if (isNonHomeSafFragment(fragment)) {
            if (visible) {
                val isCandidate = TikTokFocusPolicy.isForegroundSafCandidate(
                    isHidden = isFragmentHiddenIncludingAncestors(fragment),
                    isRemovingOrDetached = isFragmentRemovingOrDetached(fragment)
                )
                if (isCandidate) {
                    if (isFragmentAtLeastStarted(fragment)) {
                        synchronized(startedNonHomeSafs) { startedNonHomeSafs.add(fragment) }
                    }
                    lastTopSafIsHome = false
                    audioSilencer.setMuted(false, force = true)
                    overlayRenderer.removeFloatingPill()
                }
            } else if (isMainActivityForeground) {
                val topIsHome = resolveLiveTopSafIsHome(hostAct ?: mainActivityRef?.get(), excludingFragment = fragment)
                lastTopSafIsHome = topIsHome
                if (topIsHome) {
                    refreshAllTrackedRoots(forceMuteCheck = true)
                } else {
                    syncAudioFocusState(force = true)
                }
            }
            return
        }
        if (TikTokFeedMatcher.isHomeContainerName(fragName)) {
            if (!visible) {
                // MainFragment hidden (e.g., switched to Inbox/Profile) -> re-check bottom tab
                syncAudioFocusState(force = true)
            } else {
                if (TikTokFeedMatcher.isMainRootFragmentName(fragName)) {
                    lastTopSafIsHome = resolveLiveTopSafIsHome(hostAct ?: mainActivityRef?.get())
                }
                val changed = HostBridgeClient.refreshConfigIfNeeded()
                applyForceLockIfRequested()
                settleIfExpiredUnsettled()
                refreshAllTrackedRoots(forceMuteCheck = true)
                if (changed) bottomBarGuard.syncTracked()
            }
            return
        }

        val root = fragmentViewOf(fragment) as? ViewGroup
        val isUnderHome = hasHomeContainerAncestor(parentFragmentOf(fragment))
        val match = TikTokFeedMatcher.classify(fragName, isUnderHomeContainer = isUnderHome, hasVideoMarker = false)
        when (match) {
            is TikTokFeedMatcher.MatchResult.Excluded -> {
                if (!visible) {
                    removeExcludedRoot(root, fragment)
                    if (isMainActivityForeground) {
                        if (source == "onHiddenChanged") {
                            syncAudioFocusState(force = true)
                        }
                        schedulePostSwipeAudioSync()
                    }
                } else {
                    handleExcludedFragmentVisible(
                        fragment = fragment,
                        root = root,
                        hostAct = hostAct,
                        fromUserVisibleHint = source == "setUserVisibleHint"
                    )
                }
            }
            is TikTokFeedMatcher.MatchResult.Feed -> {
                if (!visible) {
                    if (root != null && activeFeedRootRef?.get() === root) {
                        schedulePostSwipeAudioSync()
                    }
                    return
                }
                if (root != null) {
                    activeFeedRootRef = WeakReference(root)
                    try {
                        root.setTag(HookAnchors.KEY_FEED_KEY, match.feedKey)
                        root.setTag(HookAnchors.KEY_IS_FOLLOW_FEED, match.isFollowFeed)
                    } catch (_: Throwable) {}
                    attachKeeper(root)
                    applyDecisionToRoot(
                        root = root,
                        isFollowFeed = match.isFollowFeed,
                        isForegroundEvent = true,
                        feedLabel = match.label,
                        fragName = fragName
                    )
                    schedulePostSwipeAudioSync()
                }
            }
            is TikTokFeedMatcher.MatchResult.NonFeed -> {
                if (visible && HostBridgeClient.config.diagnosticEnabled && root != null) {
                    DiagnosticCollector.maybeDump(root, fragName, parentFragmentOf(fragment)?.javaClass?.name, source, match)
                }
            }
        }
    }

    private fun onFragmentLifecycle(fragment: Any?, method: String) {
        if (fragment == null) return
        val isResume = method == "onResume"
        val fragName = fragment.javaClass.name
        val hostActivity = fragmentActivityOf(fragment)

        // Update SAF foreground state BEFORE any config refresh or root sync runs,
        // respecting hidden / teardown state and live FragmentManager stack.
        val isNonHomeSaf = isNonHomeSafFragment(fragment)
        val isMainRoot = TikTokFeedMatcher.isMainRootFragmentName(fragName)
        val isHidden = isFragmentHiddenIncludingAncestors(fragment)
        val isTearingDown = isFragmentRemovingOrDetached(fragment)
        if (isResume) {
            if (isNonHomeSaf) {
                if (TikTokFocusPolicy.isForegroundSafCandidate(isHidden, isTearingDown)) {
                    synchronized(startedNonHomeSafs) { startedNonHomeSafs.add(fragment) }
                    lastTopSafIsHome = false
                    audioSilencer.setMuted(false, force = true)
                    overlayRenderer.removeFloatingPill()
                }
            } else if (isMainRoot) {
                val liveTopIsHome = resolveLiveTopSafIsHome(hostActivity ?: mainActivityRef?.get())
                lastTopSafIsHome = if (isHidden || isTearingDown) false else liveTopIsHome
            }
        }

        val root = fragmentViewOf(fragment) as? ViewGroup ?: run {
            if (isResume && isMainRoot && !isHidden && !isTearingDown) {
                HostBridgeClient.refreshConfigIfNeeded()
                applyForceLockIfRequested()
                settleIfExpiredUnsettled()
                refreshAllTrackedRoots(forceMuteCheck = true)
            }
            return
        }

        HostBridgeClient.attachContext(root.context)
        val configChanged = HostBridgeClient.refreshConfigIfNeeded()
        applyForceLockIfRequested()
        settleIfExpiredUnsettled()

        if (hostActivity != null && !TikTokFeedMatcher.isMainHostActivityName(hostActivity.javaClass.name)) {
            if (isResume) {
                audioSilencer.setMuted(false, force = true)
                overlayRenderer.removeFloatingPill()
            }
            return
        }
        if (hostActivity != null) {
            mainActivityRef = WeakReference(hostActivity)
            if (isResume && !isNonHomeSaf || configChanged) {
                bottomBarGuard.syncForActivity(hostActivity)
            }
        }

        if (isResume && isNonHomeSaf) {
            DiagnosticCollector.maybeDump(root, fragName, parentFragmentOf(fragment)?.javaClass?.name, method, TikTokFeedMatcher.MatchResult.Excluded)
            return
        }

        if (configChanged || HostBridgeClient.config.configVersion != lastAppliedConfigVersion) {
            refreshAllTrackedRoots()
            bottomBarGuard.syncTracked()
        }

        if (isResume && TikTokFeedMatcher.isHomeContainerName(fragName)) {
            if (!isHidden && !isTearingDown) {
                refreshAllTrackedRoots(forceMuteCheck = true)
            }
            return
        }

        val parentFrag = parentFragmentOf(fragment)
        val parentName = parentFrag?.javaClass?.name
        val isUnderHome = hasHomeContainerAncestor(parentFrag)

        val initialMatch = TikTokFeedMatcher.classify(
            fragmentClassName = fragName,
            isUnderHomeContainer = isUnderHome,
            hasVideoMarker = false
        )
        val match = if (initialMatch is TikTokFeedMatcher.MatchResult.NonFeed &&
            isUnderHome &&
            !TikTokFeedMatcher.isContainerDenied(fragName)
        ) {
            if (treeHasVideoMarker(root, 0)) {
                TikTokFeedMatcher.MatchResult.Feed(TikTokFeedMatcher.CATCHALL_KEY, "Video Feed")
            } else {
                initialMatch
            }
        } else {
            initialMatch
        }

        DiagnosticCollector.maybeDump(root, fragName, parentName, method, match)

        when (match) {
            is TikTokFeedMatcher.MatchResult.Excluded -> {
                if (isResume) {
                    handleExcludedFragmentVisible(
                        fragment = fragment,
                        root = root,
                        hostAct = hostActivity,
                        fromUserVisibleHint = false
                    )
                }
            }
            is TikTokFeedMatcher.MatchResult.NonFeed -> return
            is TikTokFeedMatcher.MatchResult.Feed -> {
                try {
                    root.setTag(HookAnchors.KEY_FEED_KEY, match.feedKey)
                    root.setTag(HookAnchors.KEY_IS_FOLLOW_FEED, match.isFollowFeed)
                } catch (_: Throwable) {}
                val isForegroundFeed = isResume && !isHidden && !isTearingDown && fragmentUserVisibleHintOf(fragment)
                if (isForegroundFeed) {
                    activeFeedRootRef = WeakReference(root)
                }
                attachKeeper(root)
                applyDecisionToRoot(
                    root = root,
                    isFollowFeed = match.isFollowFeed,
                    isForegroundEvent = isForegroundFeed,
                    feedLabel = match.label,
                    fragName = fragName
                )
            }
        }
    }

    private fun handleExcludedFragmentVisible(
        fragment: Any,
        root: ViewGroup?,
        hostAct: Activity?,
        fromUserVisibleHint: Boolean
    ) {
        val act = hostAct ?: mainActivityRef?.get()
        val topIsHome = if (act != null) resolveLiveTopSafIsHome(act) else lastTopSafIsHome
        lastTopSafIsHome = topIsHome
        val isFeedTab = bottomBarGuard.isCurrentTabFeedContainer(act)
        val isHidden = isFragmentHiddenIncludingAncestors(fragment)
        val isTearingDown = isFragmentRemovingOrDetached(fragment)
        val userHint = fragmentUserVisibleHintOf(fragment)
        val occupying = root != null && isViewVisiblyOccupyingScreen(root)

        if (root != null) {
            if (topIsHome && isFeedTab && !isHidden && !isTearingDown) {
                // Keep candidate tracked so hasVisibleExcludedRootOnScreen() reflects live screen geometry
                // across mid-swipe ViewPager animations without polluting non-feed bottom tab transitions.
                synchronized(excludedRoots) { excludedRoots[root] = WeakReference(fragment) }
            } else {
                synchronized(excludedRoots) { excludedRoots.remove(root) }
            }
        }

        val shouldUnmute = TikTokFocusPolicy.shouldExcludedFragmentUnmute(
            isHiddenOrAncestorHidden = isHidden,
            isRemovingOrDetached = isTearingDown,
            userVisibleHint = userHint,
            topSafIsHome = topIsHome,
            isCurrentTabFeedContainer = isFeedTab,
            isViewOccupyingScreen = occupying
        )
        if (shouldUnmute) {
            audioSilencer.setMuted(false, force = true)
            overlayRenderer.removeFloatingPill()
            return
        }

        if (!isHidden && !isTearingDown && userHint && root != null && root.visibility == View.VISIBLE) {
            val needsDeferredCheck = (!root.isLaidOut || root.width <= 0 || root.height <= 0) || fromUserVisibleHint
            if (needsDeferredCheck) {
                val fragRef = WeakReference(fragment)
                val rootRef = WeakReference(root)
                val actRef = WeakReference(act)
                root.post {
                    try {
                        val f = fragRef.get() ?: return@post
                        val r = rootRef.get() ?: return@post
                        if (!r.isAttachedToWindow) return@post
                        val a = actRef.get() ?: mainActivityRef?.get()
                        val liveHome = if (a != null) resolveLiveTopSafIsHome(a) else lastTopSafIsHome
                        lastTopSafIsHome = liveHome
                        val liveFeedTab = bottomBarGuard.isCurrentTabFeedContainer(a)
                        val liveHidden = isFragmentHiddenIncludingAncestors(f)
                        val liveTear = isFragmentRemovingOrDetached(f)
                        val liveHint = fragmentUserVisibleHintOf(f)
                        val liveOcc = isViewVisiblyOccupyingScreen(r)
                        if (TikTokFocusPolicy.shouldExcludedFragmentUnmute(
                                isHiddenOrAncestorHidden = liveHidden,
                                isRemovingOrDetached = liveTear,
                                userVisibleHint = liveHint,
                                topSafIsHome = liveHome,
                                isCurrentTabFeedContainer = liveFeedTab,
                                isViewOccupyingScreen = liveOcc
                            )
                        ) {
                            syncAudioFocusState(force = true)
                        }
                    } catch (_: Throwable) {}
                }
                if (fromUserVisibleHint) {
                    schedulePostSwipeAudioSync()
                }
            }
        }
    }

    private fun applyDecisionToRoot(
        root: ViewGroup,
        isFollowFeed: Boolean,
        isForegroundEvent: Boolean,
        feedLabel: String? = null,
        fragName: String? = null
    ) {
        val config = HostBridgeClient.config
        val host = overlayRenderer.resolveOverlayHost(root)
        if (!config.masterEnabled || (isFollowFeed && config.allowFollowTab)) {
            overlayRenderer.removeOverlay(root)
            restoreHostContent(root, host)
            if (!config.masterEnabled) {
                overlayRenderer.removeFloatingPill()
            }
            if (isForegroundEvent) {
                syncAudioFocusState(force = true)
            }
            return
        }

        val decision = evaluateNow()
        when (decision) {
            is GateDecision.Allow -> {
                overlayRenderer.removeOverlay(root)
                restoreHostContent(root, host)
                if (isForegroundEvent) {
                    audioSilencer.setMuted(false, force = true)
                }
                if (decision.isFromTimer) {
                    ensureBrowseTimersScheduled()
                } else {
                    overlayRenderer.removeFloatingPill()
                }
            }
            is GateDecision.Block -> {
                overlayRenderer.removeFloatingPill()
                hideHostContent(root, host)
                overlayRenderer.ensureOverlay(root, config, decision)
                if (isForegroundEvent || isMainActivityForeground) {
                    syncAudioFocusState(force = isForegroundEvent)
                }
                if (isForegroundEvent) {
                    HostBridgeClient.reportInterceptIfDue()
                    if (config.diagnosticEnabled && feedLabel != null) {
                        XLog.i("已屏蔽 feed=$feedLabel reason=${decision.reason} frag=$fragName")
                    }
                }
            }
        }
    }

    private fun syncAudioFocusState(force: Boolean) {
        val cfg = HostBridgeClient.config
        val act = mainActivityRef?.get()
        val topIsHome = if (isMainActivityForeground && act != null) {
            resolveLiveTopSafIsHome(act).also { lastTopSafIsHome = it }
        } else {
            lastTopSafIsHome
        }
        val isFeedTab = if (isMainActivityForeground) {
            bottomBarGuard.isCurrentTabFeedContainer(act)
        } else {
            true
        }
        val visibleExcluded = isMainActivityForeground && topIsHome && isFeedTab && hasVisibleExcludedRootOnScreen()
        val isGateBlocked = if (cfg.masterEnabled && cfg.mutePlayer && isMainActivityForeground && topIsHome && isFeedTab && !visibleExcluded) {
            evaluateNow() is GateDecision.Block
        } else {
            false
        }
        val isFollowingFocused = isGateBlocked && cfg.allowFollowTab && isFollowingFeedCurrentlyVisible()

        when (
            TikTokFocusPolicy.evaluateAudioFocus(
                masterEnabled = cfg.masterEnabled,
                mutePlayer = cfg.mutePlayer,
                isMainActivityForeground = isMainActivityForeground,
                topSafIsHome = topIsHome,
                isCurrentTabFeedContainer = isFeedTab,
                hasVisibleExcludedOverlay = visibleExcluded,
                isGateBlocked = isGateBlocked,
                allowFollowTab = cfg.allowFollowTab,
                isFollowingFocused = isFollowingFocused
            )
        ) {
            TikTokFocusPolicy.AudioFocusAction.MUTE -> audioSilencer.setMuted(true, force = force)
            TikTokFocusPolicy.AudioFocusAction.UNMUTE -> audioSilencer.setMuted(false, force = force)
            TikTokFocusPolicy.AudioFocusAction.KEEP -> {}
        }
    }

    private fun schedulePostSwipeAudioSync() {
        try {
            mainHandler.removeCallbacks(postSwipeAudioSyncRunnable)
            mainHandler.postDelayed(postSwipeAudioSyncRunnable, 260L)
        } catch (_: Throwable) {}
    }

    private fun isFollowingFeedCurrentlyVisible(): Boolean {
        val roots = snapshotRoots()
        var maxFollowW = 0
        var maxOtherW = 0
        for (r in roots) {
            val w = visibleWidthOnScreen(r)
            if (w <= 0) continue
            val isFollow = (r.getTag(HookAnchors.KEY_IS_FOLLOW_FEED) as? Boolean) == true
            if (isFollow) {
                if (w > maxFollowW) maxFollowW = w
            } else {
                if (w > maxOtherW) maxOtherW = w
            }
        }
        val active = activeFeedRootRef?.get()?.takeIf { it.isAttachedToWindow }
        val activeIsFollow = active?.let { (it.getTag(HookAnchors.KEY_IS_FOLLOW_FEED) as? Boolean) == true }
        return TikTokFeedMatcher.shouldTreatFollowingAsFocused(
            maxFollowVisibleWidth = maxFollowW,
            maxOtherVisibleWidth = maxOtherW,
            activeRootIsFollow = activeIsFollow
        )
    }

    private fun visibleRectOnScreen(root: ViewGroup): Rect? {
        if (!root.isAttachedToWindow || !root.isShown || root.width <= 0 || root.height <= 0) return null
        return try {
            val rect = Rect()
            if (!root.getGlobalVisibleRect(rect)) return null
            val dm = root.resources.displayMetrics
            val boundsW = root.rootView?.width?.takeIf { it > 0 } ?: dm.widthPixels
            val boundsH = root.rootView?.height?.takeIf { it > 0 } ?: dm.heightPixels
            if (!rect.intersect(0, 0, boundsW, boundsH)) return null
            rect
        } catch (_: Throwable) {
            null
        }
    }

    private fun visibleWidthOnScreen(root: ViewGroup): Int {
        val rect = visibleRectOnScreen(root) ?: return 0
        val dm = root.resources.displayMetrics
        val boundsW = root.rootView?.width?.takeIf { it > 0 } ?: dm.widthPixels
        val minW = (boundsW * 0.25f).toInt().coerceAtLeast(1)
        return if (rect.width() >= minW) rect.width() else 0
    }

    private fun isViewVisiblyOccupyingScreen(root: ViewGroup): Boolean {
        val rect = visibleRectOnScreen(root) ?: return false
        val dm = root.resources.displayMetrics
        val boundsW = root.rootView?.width?.takeIf { it > 0 } ?: dm.widthPixels
        val boundsH = root.rootView?.height?.takeIf { it > 0 } ?: dm.heightPixels
        val minW = (boundsW * 0.50f).toInt().coerceAtLeast(1)
        val minH = (boundsH * 0.25f).toInt().coerceAtLeast(1)
        return rect.width() >= minW && rect.height() >= minH
    }

    private fun hasVisibleExcludedRootOnScreen(): Boolean {
        val snapshot = synchronized(excludedRoots) {
            excludedRoots.entries.map { it.key to it.value.get() }
        }
        for ((root, frag) in snapshot) {
            if (!root.isAttachedToWindow || !root.isShown) continue
            if (frag != null) {
                if (isFragmentHiddenIncludingAncestors(frag) ||
                    isFragmentRemovingOrDetached(frag) ||
                    !fragmentUserVisibleHintOf(frag)
                ) {
                    continue
                }
            }
            if (isViewVisiblyOccupyingScreen(root)) return true
        }
        return false
    }

    private fun removeExcludedRoot(root: ViewGroup?, fragment: Any?): Boolean {
        var removed = false
        synchronized(excludedRoots) {
            if (root != null && excludedRoots.remove(root) != null) {
                removed = true
            }
            if (fragment != null) {
                val it = excludedRoots.entries.iterator()
                while (it.hasNext()) {
                    val entry = it.next()
                    val ref = entry.value.get()
                    if (ref == null || ref === fragment) {
                        it.remove()
                        if (ref === fragment) removed = true
                    }
                }
            }
        }
        return removed
    }

    private fun evaluateNow(): GateDecision {
        val nowWall = System.currentTimeMillis()
        val nowMono = SystemClock.elapsedRealtime()
        val minuteOfDay = DisciplineEngine.currentMinuteOfDay(nowWall)
        return DisciplineEngine.evaluateGate(
            rawConfig = HostBridgeClient.config,
            snapshot = HostBridgeClient.timerSnapshot,
            todayUsage = HostBridgeClient.todayUsage,
            nowWallMs = nowWall,
            nowElapsedMs = nowMono,
            minuteOfDay = minuteOfDay
        )
    }

    private fun settleIfExpiredUnsettled() {
        val snap = HostBridgeClient.timerSnapshot
        if (snap.settled || snap.browseUntilWallMs <= 0L) return
        val nowWall = System.currentTimeMillis()
        val nowMono = SystemClock.elapsedRealtime()
        if (DisciplineEngine.browseRemainingMs(snap, nowWall, nowMono) <= 0L) {
            val result = DisciplineEngine.settleSession(
                rawConfig = HostBridgeClient.config,
                snapshot = snap,
                nowWallMs = nowWall,
                nowElapsedMs = nowMono,
                endedEarly = false
            )
            HostBridgeClient.saveTimerOnSessionSettle(
                snapshot = result.updatedSnapshot,
                startedAtMs = snap.sessionStartedWallMs,
                plannedMinutes = snap.plannedMinutes,
                actualMinutes = result.actualMinutes,
                endedEarly = false
            )
        }
    }

    private fun applyForceLockIfRequested() {
        val snap = HostBridgeClient.timerSnapshot
        val reqAt = HostBridgeClient.config.forceLockRequestedAtMs
        if (!snap.settled && snap.sessionStartedWallMs > 0L && reqAt > snap.sessionStartedWallMs) {
            val endedEarly = snap.browseUntilWallMs <= 0L || reqAt < snap.browseUntilWallMs
            settleAndRelock(endedEarly = endedEarly, anchorWallMs = reqAt)
            XLog.i("收到模块主页提前结束信号，已立即恢复纯黑遮罩")
        }
    }

    private fun startBrowseSession(requestedMinutes: Int, context: Context) {
        HostBridgeClient.refreshConfigIfNeeded(bypassThrottle = true)
        applyForceLockIfRequested()
        settleIfExpiredUnsettled()
        val cfg = HostBridgeClient.config
        val s = HostBridgeClient.resolveStrings(cfg.language)
        val latestDecision = evaluateNow()
        if (!cfg.masterEnabled || latestDecision !is GateDecision.Block || latestDecision.reason != BlockReason.READY_TO_BROWSE) {
            refreshAllTrackedRoots(forceMuteCheck = true)
            if (latestDecision is GateDecision.Block) {
                when (latestDecision.reason) {
                    BlockReason.COOLDOWN -> toast(context, s.toastCooldownWait(TimeFormatter.formatCountdown(latestDecision.cooldownRemainingMs)))
                    BlockReason.CURFEW -> toast(context, s.toastCurfewActive(latestDecision.curfewWindowText ?: ""))
                    BlockReason.DAILY_MINUTES_EXCEEDED -> toast(context, s.toastDailyMinFull)
                    BlockReason.DAILY_SESSIONS_EXCEEDED -> toast(context, s.toastDailySessFull)
                    else -> {}
                }
            }
            return
        }
        val nowWall = System.currentTimeMillis()
        val nowMono = SystemClock.elapsedRealtime()
        val (snapshot, granted) = DisciplineEngine.startSession(
            rawConfig = cfg,
            requestedMinutes = requestedMinutes,
            todayUsage = HostBridgeClient.todayUsage,
            nowWallMs = nowWall,
            nowElapsedMs = nowMono
        )
        HostBridgeClient.saveTimerOnSessionStart(snapshot)
        for (r in snapshotRoots()) {
            val host = overlayRenderer.resolveOverlayHost(r)
            overlayRenderer.removeOverlay(r)
            restoreHostContent(r, host)
        }
        audioSilencer.setMuted(false, force = true)
        audioSilencer.resumePausedEngines()

        scheduledForBrowseUntil = 0L
        ensureBrowseTimersScheduled()
        val cdText = s.formatDuration(cfg.cooldownMinutes)
        val msg = if (cfg.cooldownMinutes > 0) {
            s.toastBrowseStartWithCooldown(granted, cdText)
        } else {
            s.toastBrowseStartNoCooldown(granted)
        }
        toast(context, msg)
        XLog.i("放风开始: $granted 分钟，冷静期 ${cfg.cooldownMinutes} 分钟")
    }

    private fun endBrowseEarly(context: Context) {
        settleAndRelock(endedEarly = true)
        toast(context, HostBridgeClient.resolveStrings(HostBridgeClient.config.language).toastBrowseEndedEarly)
        XLog.i("用户提前结束放风")
    }

    private fun settleAndRelock(endedEarly: Boolean, anchorWallMs: Long? = null) {
        cancelScheduledTimers()
        overlayRenderer.removeFloatingPill()

        val snap = HostBridgeClient.timerSnapshot
        if (!snap.settled && snap.browseUntilWallMs > 0L) {
            val nowWall = System.currentTimeMillis()
            val nowMono = SystemClock.elapsedRealtime()
            val (settleWall, settleMono) = if (endedEarly && anchorWallMs != null && anchorWallMs > 0L) {
                DisciplineEngine.anchorEarlyEndTime(snap, anchorWallMs, nowWall, nowMono)
            } else {
                nowWall to nowMono
            }
            val settlement = DisciplineEngine.settleSession(
                rawConfig = HostBridgeClient.config,
                snapshot = snap,
                nowWallMs = settleWall,
                nowElapsedMs = settleMono,
                endedEarly = endedEarly
            )
            HostBridgeClient.saveTimerOnSessionSettle(
                snapshot = settlement.updatedSnapshot,
                startedAtMs = snap.sessionStartedWallMs,
                plannedMinutes = snap.plannedMinutes,
                actualMinutes = settlement.actualMinutes,
                endedEarly = endedEarly
            )
        }

        refreshAllTrackedRoots(forceMuteCheck = true)
    }

    private fun refreshAllTrackedRoots(forceMuteCheck: Boolean = false) {
        val cfg = HostBridgeClient.config
        val wasMasterEnabled = lastAppliedConfigVersion >= 0L && lastMasterEnabled
        lastMasterEnabled = cfg.masterEnabled
        lastAppliedConfigVersion = cfg.configVersion
        if (cfg.permanentBlockMode) {
            val snap = HostBridgeClient.timerSnapshot
            if (!snap.settled && snap.browseUntilWallMs > 0L) {
                val reqAt = cfg.forceLockRequestedAtMs.takeIf { it > snap.sessionStartedWallMs }
                settleAndRelock(endedEarly = true, anchorWallMs = reqAt)
                return
            }
            cancelScheduledTimers()
            overlayRenderer.removeFloatingPill()
        }
        val decision = evaluateNow()
        for (r in snapshotRoots()) {
            try {
                val host = overlayRenderer.resolveOverlayHost(r)
                val isFollow = (r.getTag(HookAnchors.KEY_IS_FOLLOW_FEED) as? Boolean) == true
                val allowThisRoot = !cfg.masterEnabled || (isFollow && cfg.allowFollowTab) || decision is GateDecision.Allow
                if (allowThisRoot) {
                    overlayRenderer.removeOverlay(r)
                    restoreHostContent(r, host)
                } else if (decision is GateDecision.Block) {
                    hideHostContent(r, host)
                    overlayRenderer.ensureOverlay(r, cfg, decision)
                }
            } catch (_: Throwable) {}
        }
        if (cfg.masterEnabled && !cfg.permanentBlockMode && decision is GateDecision.Allow && decision.isFromTimer) {
            ensureBrowseTimersScheduled()
            mainHandler.removeCallbacks(pillTickerRunnable)
            mainHandler.post(pillTickerRunnable)
        } else {
            overlayRenderer.removeFloatingPill()
        }
        syncAudioFocusState(force = forceMuteCheck)
        val act = mainActivityRef?.get()
        if (TikTokFocusPolicy.shouldResumeOnMasterDisabled(
                wasMasterEnabled = wasMasterEnabled,
                isMasterEnabled = cfg.masterEnabled,
                isMainActivityForeground = isMainActivityForeground,
                topSafIsHome = lastTopSafIsHome,
                isCurrentTabFeedContainer = bottomBarGuard.isCurrentTabFeedContainer(act),
                hasVisibleExcludedOverlay = hasVisibleExcludedRootOnScreen()
            )
        ) {
            audioSilencer.resumePausedEngines()
        }
    }

    private fun ensureBrowseTimersScheduled() {
        val snap = HostBridgeClient.timerSnapshot
        val bu = snap.browseUntilWallMs
        if (bu <= 0L || scheduledForBrowseUntil == bu) return
        scheduledForBrowseUntil = bu

        val nowWall = System.currentTimeMillis()
        val nowMono = SystemClock.elapsedRealtime()
        val leftMs = DisciplineEngine.browseRemainingMs(snap, nowWall, nowMono)
        if (leftMs <= 0L) {
            settleAndRelock(endedEarly = false)
            return
        }

        cancelScheduledTimers()
        scheduledForBrowseUntil = bu
        try {
            mainHandler.postDelayed(reblackRunnable, leftMs)
            val cfg = HostBridgeClient.config
            if (cfg.remindEnabled) {
                for (m in ModuleConfig.REMINDER_MINUTES) {
                    val delay = leftMs - m * 60_000L
                    if (delay > 10_000L) {
                        val cb = Runnable {
                            val s = HostBridgeClient.resolveStrings(HostBridgeClient.config.language)
                            toastCurrent(s.toastBrowseRemainingMin(m))
                        }
                        reminderCallbacks.add(cb)
                        mainHandler.postDelayed(cb, delay)
                    }
                }
            }
            mainHandler.post(pillTickerRunnable)
        } catch (_: Throwable) {}
    }

    private fun cancelScheduledTimers() {
        scheduledForBrowseUntil = 0L
        try {
            mainHandler.removeCallbacks(reblackRunnable)
            mainHandler.removeCallbacks(pillTickerRunnable)
            for (cb in reminderCallbacks) mainHandler.removeCallbacks(cb)
            reminderCallbacks.clear()
        } catch (_: Throwable) {}
    }

    private fun attachKeeper(root: ViewGroup) {
        try { synchronized(feedRoots) { feedRoots.add(root) } } catch (_: Throwable) {}
        try {
            if (root.getTag(HookAnchors.KEY_KEEPER) != null) return
            val vto = root.viewTreeObserver ?: return
            val listener = ViewTreeObserver.OnGlobalLayoutListener {
                try {
                    val cfg = HostBridgeClient.config
                    val host = overlayRenderer.resolveOverlayHost(root)
                    val isFollow = (root.getTag(HookAnchors.KEY_IS_FOLLOW_FEED) as? Boolean) == true
                    if (!cfg.masterEnabled || (isFollow && cfg.allowFollowTab)) {
                        overlayRenderer.removeOverlay(root)
                        restoreHostContent(root, host)
                        if (isFollow && cfg.allowFollowTab && audioSilencer.muted &&
                            root.isShown && root.hasWindowFocus() && lastTopSafIsHome &&
                            isFollowingFeedCurrentlyVisible()
                        ) {
                            syncAudioFocusState(force = false)
                        }
                        return@OnGlobalLayoutListener
                    }
                    val decision = evaluateNow()
                    when (decision) {
                        is GateDecision.Block -> {
                            hideHostContent(root, host)
                            overlayRenderer.ensureOverlay(root, cfg, decision)
                            if (root.isShown && root.hasWindowFocus() && lastTopSafIsHome &&
                                (root.width <= 0 || visibleWidthOnScreen(root) > 0)
                            ) {
                                syncAudioFocusState(force = false)
                            }
                        }
                        is GateDecision.Allow -> {
                            overlayRenderer.removeOverlay(root)
                            restoreHostContent(root, host)
                            if (decision.isFromTimer) ensureBrowseTimersScheduled()
                        }
                    }
                } catch (_: Throwable) {}
            }
            vto.addOnGlobalLayoutListener(listener)
            root.setTag(HookAnchors.KEY_KEEPER, listener)
        } catch (t: Throwable) {
            XLog.e("挂载 O(1) keeper 失败", t)
        }
    }

    /**
     * Safely hides currently VISIBLE feed children & video surfaces (SurfaceView / TextureView),
     * tagging only views hidden by this module so originally GONE host views are never mistakenly revealed.
     */
    private fun hideHostContent(root: ViewGroup, host: ViewGroup) {
        val hideMode = if (host is LinearLayout) View.GONE else View.INVISIBLE
        for (i in 0 until host.childCount) {
            val child = host.getChildAt(i) ?: continue
            if (child.tag == HookAnchors.OVERLAY_TAG) continue
            if (child.visibility == View.VISIBLE) {
                child.setTag(HookAnchors.KEY_HIDDEN_BY_MODULE, true)
                child.visibility = hideMode
            }
            maybeDisableRefreshLayout(child)
        }
        if (host !== root) {
            maybeDisableRefreshLayout(root)
            for (i in 0 until root.childCount) {
                val child = root.getChildAt(i) ?: continue
                if (child === host || child.tag == HookAnchors.OVERLAY_TAG) continue
                if (child.visibility == View.VISIBLE) {
                    child.setTag(HookAnchors.KEY_HIDDEN_BY_MODULE, true)
                    child.visibility = View.INVISIBLE
                }
            }
        }
        hideSurfacesInTree(root, 0)
    }

    private fun restoreHostContent(root: ViewGroup, host: ViewGroup) {
        restoreMarkedViewsInTree(root, 0)
        if (host !== root) {
            restoreMarkedViewsInTree(host, 0)
        }
    }

    private fun maybeDisableRefreshLayout(v: View) {
        val cn = v.javaClass.name.lowercase()
        if ((cn.contains("swiperefresh") || cn.contains("refreshlayout")) && v.isEnabled) {
            try {
                v.setTag(HookAnchors.KEY_DISABLED_REFRESH, true)
                v.isEnabled = false
            } catch (_: Throwable) {}
        }
    }

    private fun hideSurfacesInTree(v: View, depth: Int) {
        if (depth > HookAnchors.MAX_TREE_DEPTH) return
        if (v.tag == HookAnchors.OVERLAY_TAG) return
        if (v is SurfaceView || v is TextureView) {
            if (v.visibility == View.VISIBLE) {
                try {
                    v.setTag(HookAnchors.KEY_HIDDEN_BY_MODULE, true)
                    v.visibility = View.INVISIBLE
                } catch (_: Throwable) {}
            }
            return
        }
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                val c = try { v.getChildAt(i) } catch (_: Throwable) { null } ?: continue
                hideSurfacesInTree(c, depth + 1)
            }
        }
    }

    private fun restoreMarkedViewsInTree(v: View, depth: Int) {
        if (depth > HookAnchors.MAX_TREE_DEPTH) return
        if (v.tag == HookAnchors.OVERLAY_TAG) return
        try {
            if (v.getTag(HookAnchors.KEY_HIDDEN_BY_MODULE) == true) {
                v.setTag(HookAnchors.KEY_HIDDEN_BY_MODULE, null)
                if (v.visibility != View.VISIBLE) {
                    v.visibility = View.VISIBLE
                }
            }
            if (v.getTag(HookAnchors.KEY_DISABLED_REFRESH) == true) {
                v.setTag(HookAnchors.KEY_DISABLED_REFRESH, null)
                if (!v.isEnabled) {
                    v.isEnabled = true
                }
            }
        } catch (_: Throwable) {}
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                val c = try { v.getChildAt(i) } catch (_: Throwable) { null } ?: continue
                restoreMarkedViewsInTree(c, depth + 1)
            }
        }
    }

    private fun treeHasVideoMarker(v: View, depth: Int): Boolean {
        if (depth > HookAnchors.MAX_TREE_DEPTH) return false
        val sn = v.javaClass.simpleName
        if (TikTokFeedMatcher.VIDEO_MARKER_KEYWORDS.any { sn.contains(it) }) return true
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                val c = try { v.getChildAt(i) } catch (_: Throwable) { null } ?: continue
                if (treeHasVideoMarker(c, depth + 1)) return true
            }
        }
        return false
    }

    private fun fragmentViewOf(fragment: Any?): View? = try {
        XposedHelpers.callMethod(fragment, "getView") as? View
    } catch (_: Throwable) {
        null
    }

    private fun fragmentActivityOf(fragment: Any?): Activity? = try {
        XposedHelpers.callMethod(fragment, "getActivity") as? Activity
    } catch (_: Throwable) {
        null
    }

    private fun parentFragmentOf(fragment: Any?): Any? {
        if (fragment == null) return null
        return try {
            XposedHelpers.callMethod(fragment, "getParentFragment")
        } catch (_: Throwable) {
            null
        }
    }

    private fun fragmentBooleanOf(fragment: Any, method: String, defaultVal: Boolean): Boolean = try {
        (XposedHelpers.callMethod(fragment, method) as? Boolean) ?: defaultVal
    } catch (_: Throwable) {
        defaultVal
    }

    private fun isFragmentHiddenIncludingAncestors(fragment: Any): Boolean {
        var f: Any? = fragment
        var guard = 0
        while (f != null && guard < 16) {
            guard++
            if (fragmentBooleanOf(f, "isHidden", defaultVal = false)) return true
            f = parentFragmentOf(f)
        }
        return false
    }

    private fun isFragmentRemovingOrDetached(fragment: Any): Boolean {
        var f: Any? = fragment
        var guard = 0
        while (f != null && guard < 16) {
            guard++
            if (fragmentBooleanOf(f, "isRemoving", defaultVal = false) ||
                fragmentBooleanOf(f, "isDetached", defaultVal = false) ||
                !fragmentBooleanOf(f, "isAdded", defaultVal = true)
            ) {
                return true
            }
            f = parentFragmentOf(f)
        }
        return false
    }

    private fun fragmentUserVisibleHintOf(fragment: Any): Boolean {
        var f: Any? = fragment
        var guard = 0
        while (f != null && guard < 16) {
            guard++
            if (!fragmentBooleanOf(f, "getUserVisibleHint", defaultVal = true)) return false
            f = parentFragmentOf(f)
        }
        return true
    }

    private fun isFragmentAtLeastStarted(fragment: Any): Boolean {
        if (fragmentBooleanOf(fragment, "isResumed", defaultVal = false)) return true
        val lcState = try {
            val lc = XposedHelpers.callMethod(fragment, "getLifecycle")
            if (lc != null) XposedHelpers.callMethod(lc, "getCurrentState")?.toString() else null
        } catch (_: Throwable) {
            null
        }
        if (lcState != null) {
            return lcState == "STARTED" || lcState == "RESUMED"
        }
        val inTracked = synchronized(startedNonHomeSafs) { fragment in startedNonHomeSafs }
        return inTracked || fragmentBooleanOf(fragment, "isVisible", defaultVal = false)
    }

    private fun resolveLiveTopSafIsHome(
        activity: Activity?,
        excludingFragment: Any? = null
    ): Boolean {
        val snapshots = collectSafFragmentSnapshots(activity, excludingFragment)
        val fallback = if (excludingFragment != null) true else lastTopSafIsHome
        return TikTokFocusPolicy.resolveTopSafIsHome(snapshots, fallbackIsHome = fallback)
    }

    private fun collectSafFragmentSnapshots(
        activity: Activity?,
        excludingFragment: Any?
    ): List<TikTokFocusPolicy.SafFragmentState> {
        val out = ArrayList<TikTokFocusPolicy.SafFragmentState>()
        val seen = Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())
        var inspectedLiveManager = false

        if (activity != null && !activity.isDestroyed) {
            val fm = try {
                XposedHelpers.callMethod(activity, "getSupportFragmentManager")
            } catch (_: Throwable) {
                null
            }
            if (fm != null) {
                val rootList = fragmentListOf(fm)
                if (rootList != null) {
                    inspectedLiveManager = true
                    collectSafFromFragmentList(rootList, excludingFragment, seen, out, depth = 0)
                }
            }
        }

        if (!inspectedLiveManager) {
            val tracked = synchronized(startedNonHomeSafs) { startedNonHomeSafs.toList() }
            for (f in tracked) {
                if (f === excludingFragment || !seen.add(f)) continue
                out.add(buildSafSnapshot(f, isFromStartedSet = true))
            }
        }
        return out
    }

    private fun collectSafFromFragmentList(
        fragments: List<*>,
        excludingFragment: Any?,
        seen: MutableSet<Any>,
        out: MutableList<TikTokFocusPolicy.SafFragmentState>,
        depth: Int
    ) {
        if (depth > 4) return
        for (f in fragments) {
            if (f == null || f === excludingFragment) continue
            if (!seen.add(f)) continue
            val name = f.javaClass.name
            val isMainRoot = TikTokFeedMatcher.isMainRootFragmentName(name)
            val isNonHomeSaf = !isMainRoot && isNonHomeSafFragment(f)
            if (isMainRoot || isNonHomeSaf) {
                out.add(buildSafSnapshot(f, isFromStartedSet = false))
            }
            val isAdded = fragmentBooleanOf(f, "isAdded", defaultVal = true)
            val isHidden = fragmentBooleanOf(f, "isHidden", defaultVal = false)
            val isRemoving = fragmentBooleanOf(f, "isRemoving", defaultVal = false)
            val isDetached = fragmentBooleanOf(f, "isDetached", defaultVal = false)
            if (isAdded && !isHidden && !isRemoving && !isDetached) {
                val childFm = try {
                    XposedHelpers.callMethod(f, "getChildFragmentManager")
                } catch (_: Throwable) {
                    null
                }
                val children = if (childFm != null) fragmentListOf(childFm) else null
                if (!children.isNullOrEmpty()) {
                    collectSafFromFragmentList(children, excludingFragment, seen, out, depth + 1)
                }
            }
        }
    }

    private fun buildSafSnapshot(f: Any, isFromStartedSet: Boolean): TikTokFocusPolicy.SafFragmentState {
        val name = f.javaClass.name
        val isMainRoot = TikTokFeedMatcher.isMainRootFragmentName(name)
        val isNonHomeSaf = !isMainRoot && isNonHomeSafFragment(f)
        val isAdded = fragmentBooleanOf(f, "isAdded", defaultVal = true)
        val isHidden = isFragmentHiddenIncludingAncestors(f)
        val isRemoving = fragmentBooleanOf(f, "isRemoving", defaultVal = false)
        val isDetached = fragmentBooleanOf(f, "isDetached", defaultVal = false)
        val isAtLeastStarted = isFromStartedSet || isFragmentAtLeastStarted(f)
        return TikTokFocusPolicy.SafFragmentState(
            isMainRoot = isMainRoot,
            isNonHomeSaf = isNonHomeSaf,
            isAdded = isAdded,
            isHidden = isHidden,
            isRemoving = isRemoving,
            isDetached = isDetached,
            isAtLeastStarted = isAtLeastStarted
        )
    }

    private fun fragmentListOf(fm: Any): List<*>? = try {
        XposedHelpers.callMethod(fm, "getFragments") as? List<*>
    } catch (_: Throwable) {
        null
    }

    private fun hasHomeContainerAncestor(startParent: Any?): Boolean {
        var f = startParent
        var guard = 0
        while (f != null && guard < 16) {
            guard++
            if (TikTokFeedMatcher.isHomeContainerName(f.javaClass.name)) return true
            f = parentFragmentOf(f)
        }
        return false
    }

    /**
     * Detects non-home SAF (Single Activity Framework) pages hosted inside MainActivity
     * (e.g., SearchRootFragment, DetailSafRootFragment, ChatRootFragment, LivePlayRootFragment,
     * SparkSAFFragment, UserProfileSafeFragment) while excluding MainRootFragment itself.
     */
    private fun isNonHomeSafFragment(fragment: Any?): Boolean {
        if (fragment == null) return false
        val name = fragment.javaClass.name
        if (TikTokFeedMatcher.isMainRootFragmentName(name)) return false
        if (TikTokFeedMatcher.isNonHomeSafRootName(name)) return true
        var cls: Class<*>? = fragment.javaClass.superclass
        var guard = 0
        while (cls != null && guard < 10) {
            guard++
            val cn = cls.name
            if (cn in HookAnchors.SAF_FRAGMENT_BASE_CLASSES) return true
            if (cn == "androidx.fragment.app.Fragment" || cn == "java.lang.Object") break
            cls = cls.superclass
        }
        return false
    }

    private fun snapshotRoots(): List<ViewGroup> = try {
        synchronized(feedRoots) { feedRoots.toList() }
    } catch (_: Throwable) {
        emptyList()
    }

    private fun toastCurrent(msg: String) {
        val ctx = mainActivityRef?.get() ?: HostBridgeClient.appContext ?: return
        toast(ctx, msg)
    }

    private fun toast(context: Context, msg: String) {
        try { Toast.makeText(context, msg, Toast.LENGTH_SHORT).show() } catch (_: Throwable) {}
    }
}
