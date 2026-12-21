package io.github.hackwoodl.tiktokfocus.hook

import android.content.Context
import android.content.res.Resources
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import de.robv.android.xposed.XSharedPreferences
import io.github.hackwoodl.tiktokfocus.BuildConfig
import io.github.hackwoodl.tiktokfocus.XLog
import io.github.hackwoodl.tiktokfocus.core.i18n.AppStrings
import io.github.hackwoodl.tiktokfocus.core.logic.DisciplineEngine
import io.github.hackwoodl.tiktokfocus.core.model.AppLanguage
import io.github.hackwoodl.tiktokfocus.core.model.DailyUsageRecord
import io.github.hackwoodl.tiktokfocus.core.model.ModuleConfig
import io.github.hackwoodl.tiktokfocus.core.model.TimerSnapshot
import io.github.hackwoodl.tiktokfocus.ipc.BridgeContract
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

internal enum class BridgeFailureLogAction {
    LOG_XSP_SOFT,
    LOG_BACKGROUND_SOFT,
    LOG_CONFIG_ERROR,
    SUPPRESS
}

/**
 * Pure Kotlin Tier 1 (XSharedPreferences) / Tier 2 (BridgeProvider) fallback and backoff state machine.
 * Thread-safe and free of Android/Xposed runtime dependencies for full JVM unit testing.
 */
internal class BridgeFallbackState(
    private val backoffScheduleMs: LongArray = longArrayOf(60_000L, 300_000L, 900_000L)
) {
    @Volatile var xspWorking: Boolean = false
        private set
    private var lastFailureMono: Long = -1L
    private var failureCount: Int = 0
    private var configErrorLogged: Boolean = false
    private var softErrorLogged: Boolean = false

    /**
     * Records the Tier 1 XSharedPreferences read result.
     * @return true if Tier 1 just transitioned from working to unavailable, signaling the caller to
     *         probe Tier 2 immediately without being blocked by prior background telemetry backoff.
     */
    @Synchronized
    fun onXspReadResult(succeeded: Boolean): Boolean {
        val justFailed = xspWorking && !succeeded
        xspWorking = succeeded
        if (justFailed) {
            lastFailureMono = -1L
            failureCount = 0
            softErrorLogged = false
        }
        return justFailed
    }

    @Synchronized
    fun isInBackoff(nowMono: Long): Boolean {
        if (lastFailureMono < 0L || failureCount <= 0) return false
        val idx = (failureCount - 1).coerceIn(0, backoffScheduleMs.lastIndex)
        return (nowMono - lastFailureMono) < backoffScheduleMs[idx]
    }

    @Synchronized
    fun recordBridgeFailure(nowMono: Long, isConfigFallback: Boolean): BridgeFailureLogAction {
        lastFailureMono = nowMono
        failureCount = (failureCount + 1).coerceAtMost(backoffScheduleMs.size)
        if (xspWorking) {
            return if (!softErrorLogged) {
                softErrorLogged = true
                BridgeFailureLogAction.LOG_XSP_SOFT
            } else {
                BridgeFailureLogAction.SUPPRESS
            }
        }
        if (!isConfigFallback) {
            return if (!softErrorLogged) {
                softErrorLogged = true
                BridgeFailureLogAction.LOG_BACKGROUND_SOFT
            } else {
                BridgeFailureLogAction.SUPPRESS
            }
        }
        return if (!configErrorLogged) {
            configErrorLogged = true
            BridgeFailureLogAction.LOG_CONFIG_ERROR
        } else {
            BridgeFailureLogAction.SUPPRESS
        }
    }

    @Synchronized
    fun clearBridgeFailure() {
        lastFailureMono = -1L
        failureCount = 0
        configErrorLogged = false
        softErrorLogged = false
    }

    @Synchronized
    fun resetBackoffOnly() {
        lastFailureMono = -1L
        failureCount = 0
    }
}

/**
 * Host-process config sync and local persistence client (three-tier fault-tolerant architecture):
 * 1. Tier 1: LSPosed XSharedPreferences direct read (zero IPC, zero autostart permission, hot-syncs even if module app is killed);
 * 2. Tier 2: BridgeProvider Binder IPC fallback (used only when XSharedPreferences is unreadable, with exponential backoff & log-once);
 * 3. Tier 3: Host-private config mirror cache (recovers last known config if both live tiers are unavailable);
 * 4. Persists TimerSnapshot and today's DailyUsageRecord locally in host private prefs so cooldowns & daily caps keep working offline.
 */
object HostBridgeClient {

    private const val HOST_TIMER_PREFS = "tiktok_focus_timer_v1"
    private const val K_STARTED_WALL = "sw"
    private const val K_STARTED_MONO = "sm"
    private const val K_BROWSE_WALL = "bw"
    private const val K_BROWSE_MONO = "bm"
    private const val K_CD_WALL = "cw"
    private const val K_CD_MONO = "cm"
    private const val K_PLANNED = "pm"
    private const val K_SETTLED = "st"

    private const val HOST_CONFIG_CACHE_SP = "tiktok_focus_config_cache"
    private const val HOST_USAGE_CACHE_SP = "tiktok_focus_usage_cache"
    private const val KEY_USAGE_DAY = "day"
    private const val KEY_USAGE_INTERCEPT = "intercept"
    private const val KEY_USAGE_SESSIONS = "sessions"
    private const val KEY_USAGE_MINUTES = "minutes"
    private const val KEY_USAGE_EARLY = "early"

    private const val VERSION_CHECK_INTERVAL_MS = 1_500L
    private const val HEARTBEAT_RETRY_INTERVAL_MS = 30_000L
    private const val INTERCEPT_THROTTLE_MS = 3_000L

    @Volatile var appContext: Context? = null
        private set
    @Volatile var config: ModuleConfig = ModuleConfig()
        private set
    @Volatile var timerSnapshot: TimerSnapshot = TimerSnapshot()
        private set
    @Volatile var todayUsage: DailyUsageRecord = DailyUsageRecord("")
        private set

    @Volatile private var configLoaded = false
    @Volatile private var configLoadedFromLive = false
    @Volatile private var timerLoaded = false
    @Volatile private var usageLoaded = false
    @Volatile private var usageSyncedFromBridge = false
    @Volatile private var lastConfigCheckMono: Long = 0L
    @Volatile private var lastHeartbeatAttemptMono: Long = 0L
    @Volatile private var lastInterceptReportMono: Long = 0L
    @Volatile private var moduleSystemIsEnglish: Boolean? = null
    @Volatile private var xSharedPrefs: XSharedPreferences? = null

    private val heartbeatSucceeded = AtomicBoolean(false)
    private val fallbackState = BridgeFallbackState()

    fun systemLocale(): Locale = try {
        val locales = Resources.getSystem().configuration.locales
        if (!locales.isEmpty) locales.get(0) ?: Locale.getDefault() else Locale.getDefault()
    } catch (_: Throwable) {
        Locale.getDefault()
    }

    fun resolveStrings(language: AppLanguage = config.language): AppStrings = when (language) {
        AppLanguage.ZH -> AppStrings.ZH
        AppLanguage.EN -> AppStrings.EN
        AppLanguage.SYSTEM -> {
            val isEn = moduleSystemIsEnglish ?: AppLanguage.SYSTEM.resolveIsEnglish(systemLocale())
            if (isEn) AppStrings.EN else AppStrings.ZH
        }
    }

    /**
     * Invoked at the earliest stage of handleLoadPackage (no host Context required):
     * preloads config via LSPosed XSharedPreferences and configures XLog immediately
     * so default ERRORS_ONLY mode emits zero startup log lines.
     */
    fun preloadConfig() {
        synchronized(this) {
            val xspCfg = readFromXSharedPreferencesLocked()
            fallbackState.onXspReadResult(xspCfg != null)
            if (xspCfg != null) {
                applyLoadedConfigLocked(
                    newCfg = xspCfg,
                    source = "XSharedPreferences",
                    isLiveSource = true,
                    persistToHostCache = false
                )
            } else {
                XLog.configure(config.logMode, config.logMaxEntries)
            }
        }
    }

    fun attachContext(ctx: Context?) {
        if (ctx == null) return
        val firstAttach: Boolean
        synchronized(this) {
            firstAttach = appContext == null
            if (firstAttach) {
                try {
                    appContext = ctx.applicationContext ?: ctx
                } catch (_: Throwable) {}
            }
            val app = appContext ?: return
            if (firstAttach) {
                if (configLoadedFromLive) {
                    persistConfigToHostCache(app, config)
                } else if (!configLoaded) {
                    loadConfigFromHostCache(app)?.let { cached ->
                        applyLoadedConfigLocked(
                            newCfg = cached,
                            source = "HostCache",
                            isLiveSource = false,
                            persistToHostCache = false
                        )
                    }
                }
            }
        }
        ensureTimerLoaded()
        ensureUsageLoaded()
        if (firstAttach) {
            // Complete config load (including Tier 2 fallback) BEFORE heartbeat so a failed
            // heartbeat cannot enter backoff and suppress initial config loading/error logging.
            refreshConfigIfNeeded(force = true)
            reportHeartbeatIfNeeded()
        }
    }

    /**
     * Coordinated config hot-sync method (invoked by TikTokFeedGuard and break-button click;
     * never call from TikTokBottomBarGuard to avoid racing on config refreshes).
     *
     * @param force Ignores both throttle and BridgeProvider backoff.
     * @param bypassThrottle Ignores the 1.5s polling throttle (e.g. Activity#onResume or break click).
     * @return true if config (or system language resolution) changed and callers should refresh UI.
     */
    fun refreshConfigIfNeeded(force: Boolean = false, bypassThrottle: Boolean = false): Boolean {
        val nowMono = SystemClock.elapsedRealtime()
        if (!force && !bypassThrottle && (nowMono - lastConfigCheckMono) < VERSION_CHECK_INTERVAL_MS) {
            return false
        }
        lastConfigCheckMono = nowMono

        return synchronized(this) {
            val ctx = appContext

            // Tier 1: LSPosed XSharedPreferences direct read (zero IPC, zero autostart)
            val xspCfg = readFromXSharedPreferencesLocked()
            val xspJustFailed = fallbackState.onXspReadResult(xspCfg != null)
            if (xspCfg != null) {
                moduleSystemIsEnglish = null
                val prevLiveVersion = if (configLoadedFromLive) config.configVersion else -1L
                val changed = applyLoadedConfigLocked(
                    newCfg = xspCfg,
                    source = "XSharedPreferences",
                    isLiveSource = true,
                    persistToHostCache = true
                )
                if (prevLiveVersion > 0L && xspCfg.configVersion != prevLiveVersion) {
                    // Config version changed -> user recently interacted with module Settings;
                    // clear backoff so heartbeat and stats sync immediately.
                    resetBridgeBackoffForLiveChange()
                }
                if (ctx != null && !isBridgeInBackoff(nowMono) && (changed || !usageSyncedFromBridge)) {
                    refreshTodayUsageLocked(ctx, nowMono)
                }
                return@synchronized changed
            }

            // Tier 2: BridgeProvider Binder IPC fallback (only when XSharedPreferences is unreadable)
            if (ctx != null && (force || xspJustFailed || !isBridgeInBackoff(nowMono))) {
                val prevSysEn = moduleSystemIsEnglish
                val bridgeCfg = readFromBridgeProviderLocked(ctx, force, nowMono)
                val sysLangChanged = config.language == AppLanguage.SYSTEM &&
                    prevSysEn != null &&
                    moduleSystemIsEnglish != null &&
                    prevSysEn != moduleSystemIsEnglish
                if (bridgeCfg != null) {
                    val changed = applyLoadedConfigLocked(
                        newCfg = bridgeCfg,
                        source = "BridgeProvider",
                        isLiveSource = true,
                        persistToHostCache = true
                    )
                    refreshTodayUsageLocked(ctx, nowMono)
                    return@synchronized changed || sysLangChanged
                }
                if (sysLangChanged) {
                    return@synchronized true
                }
            }

            // Tier 3: Host-private mirror cache fallback (prevents falling back to hardcoded defaults)
            if (!configLoaded && ctx != null) {
                val cached = loadConfigFromHostCache(ctx)
                if (cached != null) {
                    return@synchronized applyLoadedConfigLocked(
                        newCfg = cached,
                        source = "HostCache",
                        isLiveSource = false,
                        persistToHostCache = false
                    )
                }
            }

            false
        }
    }

    private fun getOrCreateXspLocked(): XSharedPreferences? {
        xSharedPrefs?.let { return it }
        return try {
            val xsp = XSharedPreferences(BuildConfig.APPLICATION_ID, ModuleConfig.PREFS_NAME)
            try { xsp.makeWorldReadable() } catch (_: Throwable) {}
            xSharedPrefs = xsp
            xsp
        } catch (_: Throwable) {
            null
        }
    }

    private fun readFromXSharedPreferencesLocked(): ModuleConfig? {
        val xsp = getOrCreateXspLocked() ?: return null
        return try {
            val file = try { xsp.file } catch (_: Throwable) { null }
            if (file == null || !file.canRead()) {
                xSharedPrefs = null
                return null
            }
            xsp.reload()
            if (!xsp.contains(BridgeContract.KEY_CONFIG_VERSION) && xsp.all.isEmpty()) {
                xSharedPrefs = null
                return null
            }
            BridgeContract.prefsToConfig(xsp)
        } catch (_: Throwable) {
            xSharedPrefs = null
            null
        }
    }

    private fun readFromBridgeProviderLocked(ctx: Context, force: Boolean, nowMono: Long): ModuleConfig? {
        return try {
            val cr = ctx.contentResolver
            if (configLoadedFromLive && !force) {
                val vb = cr.call(BridgeContract.AUTHORITY_URI, BridgeContract.METHOD_GET_VERSION, null, null)
                if (vb == null) {
                    markBridgeFailed(nowMono, null)
                    return null
                }
                if (vb.containsKey(BridgeContract.KEY_SYSTEM_IS_ENGLISH)) {
                    moduleSystemIsEnglish = vb.getBoolean(BridgeContract.KEY_SYSTEM_IS_ENGLISH)
                }
                val remoteVer = vb.getLong(BridgeContract.KEY_CONFIG_VERSION, -1L)
                if (remoteVer > 0L && remoteVer == config.configVersion) {
                    clearBridgeFailure()
                    return null
                }
            }

            val cb = cr.call(BridgeContract.AUTHORITY_URI, BridgeContract.METHOD_GET_CONFIG, null, null)
            if (cb != null) {
                clearBridgeFailure()
                if (cb.containsKey(BridgeContract.KEY_SYSTEM_IS_ENGLISH)) {
                    moduleSystemIsEnglish = cb.getBoolean(BridgeContract.KEY_SYSTEM_IS_ENGLISH)
                }
                BridgeContract.bundleToConfig(cb)
            } else {
                markBridgeFailed(nowMono, null)
                null
            }
        } catch (t: Throwable) {
            markBridgeFailed(nowMono, t)
            null
        }
    }

    private fun applyLoadedConfigLocked(
        newCfg: ModuleConfig,
        source: String,
        isLiveSource: Boolean,
        persistToHostCache: Boolean
    ): Boolean {
        val changed = !configLoaded || newCfg != config
        config = newCfg
        configLoaded = true
        if (isLiveSource) {
            configLoadedFromLive = true
        }
        // Apply log policy BEFORE logging sync completion to honor OFF / ERRORS_ONLY
        XLog.configure(newCfg.logMode, newCfg.logMaxEntries)
        if (persistToHostCache) {
            appContext?.let { persistConfigToHostCache(it, newCfg) }
        }
        if (changed) {
            XLog.i(
                "配置同步完成 source=$source ver=${newCfg.configVersion} master=${newCfg.masterEnabled} " +
                    "perm=${newCfg.permanentBlockMode} follow=${newCfg.allowFollowTab} " +
                    "hideBottom=${newCfg.hideFriendsTab}/${newCfg.hideShopTab}/${newCfg.hidePublishButton}/${newCfg.hideInboxTab} " +
                    "default=${newCfg.defaultSessionMinutes}m max=${newCfg.maxSessionMinutes}m " +
                    "cooldown=${newCfg.cooldownMinutes}m log=${newCfg.logMode.id}/${newCfg.logMaxEntries}"
            )
        }
        return changed
    }

    private fun isBridgeInBackoff(nowMono: Long): Boolean = fallbackState.isInBackoff(nowMono)

    private fun markBridgeFailed(nowMono: Long, t: Throwable?, isConfigFallback: Boolean = true) {
        when (fallbackState.recordBridgeFailure(nowMono, isConfigFallback)) {
            BridgeFailureLogAction.LOG_XSP_SOFT ->
                XLog.d("BridgeProvider 暂不可达（XSharedPreferences 已生效，跳过后台统计上报）: ${t?.message ?: "null"}")
            BridgeFailureLogAction.LOG_BACKGROUND_SOFT ->
                XLog.d("BridgeProvider 后台上报暂不可达（已进入退避）: ${t?.message ?: "null"}")
            BridgeFailureLogAction.LOG_CONFIG_ERROR -> {
                if (t != null) {
                    XLog.e("BridgeProvider 暂不可达（已启用本地缓存/退避，不会重复刷屏）", t)
                } else {
                    XLog.e("BridgeProvider 返回空结果（已启用本地缓存/退避，不会重复刷屏）")
                }
            }
            BridgeFailureLogAction.SUPPRESS -> Unit
        }
    }

    private fun clearBridgeFailure() {
        fallbackState.clearBridgeFailure()
    }

    private fun resetBridgeBackoffForLiveChange() {
        fallbackState.resetBackoffOnly()
        lastHeartbeatAttemptMono = 0L
    }

    private fun refreshTodayUsageLocked(ctx: Context, nowMono: Long) {
        val fallbackDay = DisciplineEngine.computeDayKey(System.currentTimeMillis(), config.dayResetHour)
        normalizeLocalUsageDay(fallbackDay)
        try {
            val ub = ctx.contentResolver.call(
                BridgeContract.AUTHORITY_URI,
                BridgeContract.METHOD_GET_TODAY_USAGE,
                null,
                null
            )
            if (ub != null) {
                clearBridgeFailure()
                usageSyncedFromBridge = true
                val remote = BridgeContract.bundleToUsage(ub, fallbackDay)
                updateTodayUsageLocally(mergeUsage(todayUsage, remote, fallbackDay))
            } else {
                markBridgeFailed(nowMono, null, isConfigFallback = false)
            }
        } catch (t: Throwable) {
            markBridgeFailed(nowMono, t, isConfigFallback = false)
        }
    }

    fun reportHeartbeatIfNeeded(force: Boolean = false) {
        val ctx = appContext ?: return
        if (heartbeatSucceeded.get()) return
        val nowMono = SystemClock.elapsedRealtime()
        if (!force && lastHeartbeatAttemptMono > 0L && (nowMono - lastHeartbeatAttemptMono) < HEARTBEAT_RETRY_INTERVAL_MS) {
            return
        }
        if (!force && isBridgeInBackoff(nowMono)) return
        lastHeartbeatAttemptMono = nowMono
        try {
            val pm = ctx.packageManager
            val pInfo = pm.getPackageInfo(ctx.packageName, 0)
            val verName = pInfo.versionName ?: ""
            val verCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                pInfo.versionCode.toLong()
            }
            val extras = Bundle().apply {
                putString(BridgeContract.KEY_HOST_VERSION_NAME, verName)
                putLong(BridgeContract.KEY_HOST_VERSION_CODE, verCode)
                putInt(BridgeContract.KEY_HOST_PID, Process.myPid())
                putLong(BridgeContract.KEY_TIMESTAMP_MS, System.currentTimeMillis())
            }
            val res = ctx.contentResolver.call(
                BridgeContract.AUTHORITY_URI,
                BridgeContract.METHOD_REPORT_HEARTBEAT,
                null,
                extras
            )
            if (res != null) {
                heartbeatSucceeded.set(true)
                clearBridgeFailure()
            } else {
                markBridgeFailed(nowMono, null, isConfigFallback = false)
            }
        } catch (t: Throwable) {
            markBridgeFailed(nowMono, t, isConfigFallback = false)
        }
    }

    fun reportInterceptIfDue() {
        val ctx = appContext ?: return
        val nowMono = SystemClock.elapsedRealtime()
        if (nowMono - lastInterceptReportMono < INTERCEPT_THROTTLE_MS) return
        lastInterceptReportMono = nowMono

        val dayKey = DisciplineEngine.computeDayKey(System.currentTimeMillis(), config.dayResetHour)
        val localNext = normalizeDay(todayUsage, dayKey).let { it.copy(interceptedCount = it.interceptedCount + 1) }
        updateTodayUsageLocally(localNext)

        if (isBridgeInBackoff(nowMono)) return
        try {
            val ub = ctx.contentResolver.call(
                BridgeContract.AUTHORITY_URI,
                BridgeContract.METHOD_REPORT_INTERCEPT,
                null,
                null
            )
            if (ub != null) {
                clearBridgeFailure()
                val remote = BridgeContract.bundleToUsage(ub, dayKey)
                updateTodayUsageLocally(mergeUsage(localNext, remote, dayKey))
            } else {
                markBridgeFailed(nowMono, null, isConfigFallback = false)
            }
        } catch (t: Throwable) {
            markBridgeFailed(nowMono, t, isConfigFallback = false)
        }
    }

    fun ensureTimerLoaded() {
        if (timerLoaded) return
        val ctx = appContext ?: return
        synchronized(this) {
            if (timerLoaded) return
            try {
                val sp = ctx.getSharedPreferences(HOST_TIMER_PREFS, Context.MODE_PRIVATE)
                timerSnapshot = TimerSnapshot(
                    sessionStartedWallMs = sp.getLong(K_STARTED_WALL, 0L),
                    sessionStartedElapsedMs = sp.getLong(K_STARTED_MONO, 0L),
                    browseUntilWallMs = sp.getLong(K_BROWSE_WALL, 0L),
                    browseUntilElapsedMs = sp.getLong(K_BROWSE_MONO, 0L),
                    cooldownUntilWallMs = sp.getLong(K_CD_WALL, 0L),
                    cooldownUntilElapsedMs = sp.getLong(K_CD_MONO, 0L),
                    plannedMinutes = sp.getInt(K_PLANNED, 0),
                    settled = sp.getBoolean(K_SETTLED, true)
                )
                timerLoaded = true
            } catch (_: Throwable) {}
        }
    }

    private fun ensureUsageLoaded() {
        if (usageLoaded) return
        val ctx = appContext ?: return
        synchronized(this) {
            if (usageLoaded) return
            try {
                val sp = ctx.getSharedPreferences(HOST_USAGE_CACHE_SP, Context.MODE_PRIVATE)
                val savedDay = sp.getString(KEY_USAGE_DAY, "") ?: ""
                val todayKey = DisciplineEngine.computeDayKey(System.currentTimeMillis(), config.dayResetHour)
                todayUsage = if (savedDay == todayKey) {
                    DailyUsageRecord(
                        dayKey = savedDay,
                        interceptedCount = sp.getInt(KEY_USAGE_INTERCEPT, 0),
                        sessionsCount = sp.getInt(KEY_USAGE_SESSIONS, 0),
                        browsedMinutes = sp.getInt(KEY_USAGE_MINUTES, 0),
                        earlyEndedCount = sp.getInt(KEY_USAGE_EARLY, 0)
                    )
                } else {
                    DailyUsageRecord(todayKey)
                }
                usageLoaded = true
            } catch (_: Throwable) {}
        }
    }

    fun saveTimerOnSessionStart(snapshot: TimerSnapshot) {
        persistTimerLocally(snapshot)
        val dayKey = DisciplineEngine.computeDayKey(System.currentTimeMillis(), config.dayResetHour)
        val localNext = normalizeDay(todayUsage, dayKey).let { it.copy(sessionsCount = it.sessionsCount + 1) }
        updateTodayUsageLocally(localNext)

        val ctx = appContext ?: return
        val nowMono = SystemClock.elapsedRealtime()
        if (isBridgeInBackoff(nowMono)) return
        try {
            val extras = BridgeContract.timerToBundle(snapshot)
            val ub = ctx.contentResolver.call(
                BridgeContract.AUTHORITY_URI,
                BridgeContract.METHOD_REPORT_SESSION_START,
                null,
                extras
            )
            if (ub != null) {
                clearBridgeFailure()
                val remote = BridgeContract.bundleToUsage(ub, dayKey)
                updateTodayUsageLocally(mergeUsage(localNext, remote, dayKey))
            } else {
                markBridgeFailed(nowMono, null, isConfigFallback = false)
            }
        } catch (t: Throwable) {
            markBridgeFailed(nowMono, t, isConfigFallback = false)
        }
    }

    fun saveTimerOnSessionSettle(
        snapshot: TimerSnapshot,
        startedAtMs: Long,
        plannedMinutes: Int,
        actualMinutes: Int,
        endedEarly: Boolean
    ) {
        persistTimerLocally(snapshot)
        val dayKey = DisciplineEngine.computeDayKey(System.currentTimeMillis(), config.dayResetHour)
        val localNext = normalizeDay(todayUsage, dayKey).let {
            it.copy(
                browsedMinutes = it.browsedMinutes + actualMinutes.coerceAtLeast(0),
                earlyEndedCount = it.earlyEndedCount + if (endedEarly) 1 else 0
            )
        }
        updateTodayUsageLocally(localNext)

        val ctx = appContext ?: return
        val nowMono = SystemClock.elapsedRealtime()
        if (isBridgeInBackoff(nowMono)) return
        try {
            val extras = BridgeContract.timerToBundle(snapshot).apply {
                putLong(BridgeContract.KEY_STARTED_WALL_MS, startedAtMs)
                putInt(BridgeContract.KEY_PLANNED_MIN, plannedMinutes)
                putInt(BridgeContract.KEY_ACTUAL_MIN, actualMinutes)
                putBoolean(BridgeContract.KEY_ENDED_EARLY, endedEarly)
            }
            val ub = ctx.contentResolver.call(
                BridgeContract.AUTHORITY_URI,
                BridgeContract.METHOD_REPORT_SESSION_SETTLE,
                null,
                extras
            )
            if (ub != null) {
                clearBridgeFailure()
                val remote = BridgeContract.bundleToUsage(ub, dayKey)
                updateTodayUsageLocally(mergeUsage(localNext, remote, dayKey))
            } else {
                markBridgeFailed(nowMono, null, isConfigFallback = false)
            }
        } catch (t: Throwable) {
            markBridgeFailed(nowMono, t, isConfigFallback = false)
        }
    }

    private fun normalizeDay(rec: DailyUsageRecord, targetDay: String): DailyUsageRecord =
        if (rec.dayKey == targetDay) rec else DailyUsageRecord(targetDay)

    private fun normalizeLocalUsageDay(targetDay: String) {
        if (todayUsage.dayKey != targetDay) {
            updateTodayUsageLocally(DailyUsageRecord(targetDay))
        }
    }

    private fun mergeUsage(local: DailyUsageRecord, remote: DailyUsageRecord, dayKey: String): DailyUsageRecord {
        val l = normalizeDay(local, dayKey)
        val r = normalizeDay(remote, dayKey)
        return DailyUsageRecord(
            dayKey = dayKey,
            interceptedCount = maxOf(l.interceptedCount, r.interceptedCount),
            sessionsCount = maxOf(l.sessionsCount, r.sessionsCount),
            browsedMinutes = maxOf(l.browsedMinutes, r.browsedMinutes),
            earlyEndedCount = maxOf(l.earlyEndedCount, r.earlyEndedCount)
        )
    }

    private fun updateTodayUsageLocally(rec: DailyUsageRecord) {
        todayUsage = rec
        usageLoaded = true
        val ctx = appContext ?: return
        try {
            ctx.getSharedPreferences(HOST_USAGE_CACHE_SP, Context.MODE_PRIVATE).edit()
                .putString(KEY_USAGE_DAY, rec.dayKey)
                .putInt(KEY_USAGE_INTERCEPT, rec.interceptedCount)
                .putInt(KEY_USAGE_SESSIONS, rec.sessionsCount)
                .putInt(KEY_USAGE_MINUTES, rec.browsedMinutes)
                .putInt(KEY_USAGE_EARLY, rec.earlyEndedCount)
                .apply()
        } catch (_: Throwable) {}
    }

    private fun loadConfigFromHostCache(ctx: Context): ModuleConfig? = try {
        val sp = ctx.getSharedPreferences(HOST_CONFIG_CACHE_SP, Context.MODE_PRIVATE)
        if (!sp.contains(BridgeContract.KEY_CONFIG_VERSION)) null
        else BridgeContract.prefsToConfig(sp)
    } catch (_: Throwable) {
        null
    }

    private fun persistConfigToHostCache(ctx: Context, cfg: ModuleConfig) {
        try {
            val editor = ctx.getSharedPreferences(HOST_CONFIG_CACHE_SP, Context.MODE_PRIVATE).edit()
            BridgeContract.writeConfigToEditor(editor, cfg).apply()
        } catch (_: Throwable) {}
    }

    private fun persistTimerLocally(snapshot: TimerSnapshot) {
        timerSnapshot = snapshot
        timerLoaded = true
        val ctx = appContext ?: return
        try {
            ctx.getSharedPreferences(HOST_TIMER_PREFS, Context.MODE_PRIVATE).edit()
                .putLong(K_STARTED_WALL, snapshot.sessionStartedWallMs)
                .putLong(K_STARTED_MONO, snapshot.sessionStartedElapsedMs)
                .putLong(K_BROWSE_WALL, snapshot.browseUntilWallMs)
                .putLong(K_BROWSE_MONO, snapshot.browseUntilElapsedMs)
                .putLong(K_CD_WALL, snapshot.cooldownUntilWallMs)
                .putLong(K_CD_MONO, snapshot.cooldownUntilElapsedMs)
                .putInt(K_PLANNED, snapshot.plannedMinutes)
                .putBoolean(K_SETTLED, snapshot.settled)
                .apply()
        } catch (_: Throwable) {}
    }
}
