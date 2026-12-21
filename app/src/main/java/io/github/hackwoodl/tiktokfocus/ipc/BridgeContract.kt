package io.github.hackwoodl.tiktokfocus.ipc

import android.content.SharedPreferences
import android.net.Uri
import android.os.Bundle
import io.github.hackwoodl.tiktokfocus.core.model.AppLanguage
import io.github.hackwoodl.tiktokfocus.core.model.DailyUsageRecord
import io.github.hackwoodl.tiktokfocus.core.model.FloatingPillMode
import io.github.hackwoodl.tiktokfocus.core.model.LogMode
import io.github.hackwoodl.tiktokfocus.core.model.ModuleConfig
import io.github.hackwoodl.tiktokfocus.core.model.TimerSnapshot

object BridgeContract {
    val AUTHORITY_URI: Uri by lazy { Uri.parse("content://${ModuleConfig.PROVIDER_AUTHORITY}") }

    const val METHOD_GET_CONFIG = "getConfig"
    const val METHOD_GET_VERSION = "getVersion"
    const val METHOD_GET_TODAY_USAGE = "getTodayUsage"
    const val METHOD_REPORT_HEARTBEAT = "reportHeartbeat"
    const val METHOD_REPORT_INTERCEPT = "reportIntercept"
    const val METHOD_REPORT_SESSION_START = "reportSessionStart"
    const val METHOD_REPORT_SESSION_SETTLE = "reportSessionSettle"

    // Config keys
    const val KEY_MASTER_ENABLED = "master_enabled"
    const val KEY_ALLOW_FOLLOW_TAB = "allow_follow_tab"
    const val KEY_MUTE_PLAYER = "mute_player"

    const val KEY_HIDE_FRIENDS_TAB = "hide_friends_tab"
    const val KEY_HIDE_SHOP_TAB = "hide_shop_tab"
    const val KEY_HIDE_PUBLISH_BUTTON = "hide_publish_button"
    const val KEY_HIDE_INBOX_TAB = "hide_inbox_tab"

    const val KEY_SHOW_HINT = "show_hint"
    const val KEY_CUSTOM_QUOTE = "custom_quote"
    const val KEY_SHOW_QUOTA_ON_OVERLAY = "show_quota_on_overlay"

    const val KEY_TIMER_ENABLED = "timer_enabled"
    const val KEY_DEFAULT_SESSION_MIN = "default_session_minutes"
    const val KEY_MAX_SESSION_MIN = "max_session_minutes"
    const val KEY_COOLDOWN_MIN = "cooldown_minutes"
    const val KEY_REMIND_ENABLED = "remind_enabled"
    const val KEY_FLOATING_PILL_MODE = "floating_pill_mode"

    const val KEY_DAILY_LIMIT_ENABLED = "daily_limit_enabled"
    const val KEY_DAILY_MAX_MIN = "daily_max_minutes"
    const val KEY_DAILY_MAX_SESSIONS = "daily_max_sessions"
    const val KEY_DAY_RESET_HOUR = "day_reset_hour"

    const val KEY_CURFEW_ENABLED = "curfew_enabled"
    const val KEY_CURFEW_START_MIN = "curfew_start_minute"
    const val KEY_CURFEW_END_MIN = "curfew_end_minute"

    const val KEY_APP_LANGUAGE = "app_language"
    const val KEY_SYSTEM_IS_ENGLISH = "system_is_english"
    const val KEY_DIAGNOSTIC = "diagnostic"
    const val KEY_LOG_MODE = "log_mode"
    const val KEY_LOG_MAX_ENTRIES = "log_max_entries"
    const val KEY_FORCE_LOCK_AT_MS = "force_lock_at_ms"
    const val KEY_CONFIG_VERSION = "config_version"

    // Stats & event keys
    const val KEY_DAY_KEY = "day_key"
    const val KEY_INTERCEPTED_COUNT = "intercepted_count"
    const val KEY_SESSIONS_COUNT = "sessions_count"
    const val KEY_BROWSED_MINUTES = "browsed_minutes"
    const val KEY_EARLY_ENDED_COUNT = "early_ended_count"

    // Heartbeat keys
    const val KEY_HOST_VERSION_NAME = "host_version_name"
    const val KEY_HOST_VERSION_CODE = "host_version_code"
    const val KEY_HOST_PID = "host_pid"
    const val KEY_TIMESTAMP_MS = "timestamp_ms"

    // Session & timer mirror keys
    const val KEY_PLANNED_MIN = "planned_minutes"
    const val KEY_ACTUAL_MIN = "actual_minutes"
    const val KEY_ENDED_EARLY = "ended_early"
    const val KEY_STARTED_WALL_MS = "started_wall_ms"
    const val KEY_STARTED_ELAPSED_MS = "started_elapsed_ms"
    const val KEY_BROWSE_UNTIL_WALL_MS = "browse_until_wall_ms"
    const val KEY_BROWSE_UNTIL_ELAPSED_MS = "browse_until_elapsed_ms"
    const val KEY_COOLDOWN_UNTIL_WALL_MS = "cooldown_until_wall_ms"
    const val KEY_COOLDOWN_UNTIL_ELAPSED_MS = "cooldown_until_elapsed_ms"
    const val KEY_SETTLED = "settled"

    fun resolveLogMode(rawLogMode: String?, legacyDiagnostic: Boolean): LogMode =
        if (!rawLogMode.isNullOrBlank()) {
            LogMode.fromId(rawLogMode)
        } else if (legacyDiagnostic) {
            LogMode.VERBOSE
        } else {
            ModuleConfig.DEFAULT_LOG_MODE
        }

    fun writeConfigToEditor(editor: SharedPreferences.Editor, config: ModuleConfig): SharedPreferences.Editor {
        val c = config.sanitized()
        return editor
            .putBoolean(KEY_MASTER_ENABLED, c.masterEnabled)
            .putBoolean(KEY_ALLOW_FOLLOW_TAB, c.allowFollowTab)
            .putBoolean(KEY_MUTE_PLAYER, c.mutePlayer)
            .putBoolean(KEY_HIDE_FRIENDS_TAB, c.hideFriendsTab)
            .putBoolean(KEY_HIDE_SHOP_TAB, c.hideShopTab)
            .putBoolean(KEY_HIDE_PUBLISH_BUTTON, c.hidePublishButton)
            .putBoolean(KEY_HIDE_INBOX_TAB, c.hideInboxTab)
            .putBoolean(KEY_SHOW_HINT, c.showHint)
            .putString(KEY_CUSTOM_QUOTE, c.customQuote)
            .putBoolean(KEY_SHOW_QUOTA_ON_OVERLAY, c.showQuotaOnOverlay)
            .putBoolean(KEY_TIMER_ENABLED, c.timerEnabled)
            .putInt(KEY_DEFAULT_SESSION_MIN, c.defaultSessionMinutes)
            .putInt(KEY_MAX_SESSION_MIN, c.maxSessionMinutes)
            .putInt(KEY_COOLDOWN_MIN, c.cooldownMinutes)
            .putBoolean(KEY_REMIND_ENABLED, c.remindEnabled)
            .putString(KEY_FLOATING_PILL_MODE, c.floatingPillMode.id)
            .putBoolean(KEY_DAILY_LIMIT_ENABLED, c.dailyLimitEnabled)
            .putInt(KEY_DAILY_MAX_MIN, c.dailyMaxMinutes)
            .putInt(KEY_DAILY_MAX_SESSIONS, c.dailyMaxSessions)
            .putInt(KEY_DAY_RESET_HOUR, c.dayResetHour)
            .putBoolean(KEY_CURFEW_ENABLED, c.curfewEnabled)
            .putInt(KEY_CURFEW_START_MIN, c.curfewStartMinute)
            .putInt(KEY_CURFEW_END_MIN, c.curfewEndMinute)
            .putString(KEY_APP_LANGUAGE, c.language.id)
            .putString(KEY_LOG_MODE, c.logMode.id)
            .putInt(KEY_LOG_MAX_ENTRIES, c.logMaxEntries)
            .putBoolean(KEY_DIAGNOSTIC, c.diagnosticEnabled)
            .putLong(KEY_FORCE_LOCK_AT_MS, c.forceLockRequestedAtMs)
            .putLong(KEY_CONFIG_VERSION, c.configVersion)
    }

    fun prefsToConfig(prefs: SharedPreferences): ModuleConfig = ModuleConfig(
        masterEnabled = prefs.getBoolean(KEY_MASTER_ENABLED, ModuleConfig.DEFAULT_MASTER_ENABLED),
        allowFollowTab = prefs.getBoolean(KEY_ALLOW_FOLLOW_TAB, ModuleConfig.DEFAULT_ALLOW_FOLLOW_TAB),
        mutePlayer = prefs.getBoolean(KEY_MUTE_PLAYER, ModuleConfig.DEFAULT_MUTE_PLAYER),
        hideFriendsTab = prefs.getBoolean(KEY_HIDE_FRIENDS_TAB, ModuleConfig.DEFAULT_HIDE_FRIENDS_TAB),
        hideShopTab = prefs.getBoolean(KEY_HIDE_SHOP_TAB, ModuleConfig.DEFAULT_HIDE_SHOP_TAB),
        hidePublishButton = prefs.getBoolean(KEY_HIDE_PUBLISH_BUTTON, ModuleConfig.DEFAULT_HIDE_PUBLISH_BUTTON),
        hideInboxTab = prefs.getBoolean(KEY_HIDE_INBOX_TAB, ModuleConfig.DEFAULT_HIDE_INBOX_TAB),
        showHint = prefs.getBoolean(KEY_SHOW_HINT, ModuleConfig.DEFAULT_SHOW_HINT),
        customQuote = prefs.getString(KEY_CUSTOM_QUOTE, ModuleConfig.DEFAULT_QUOTE) ?: ModuleConfig.DEFAULT_QUOTE,
        showQuotaOnOverlay = prefs.getBoolean(KEY_SHOW_QUOTA_ON_OVERLAY, ModuleConfig.DEFAULT_SHOW_QUOTA_ON_OVERLAY),

        timerEnabled = prefs.getBoolean(KEY_TIMER_ENABLED, ModuleConfig.DEFAULT_TIMER_ENABLED),
        defaultSessionMinutes = prefs.getInt(KEY_DEFAULT_SESSION_MIN, ModuleConfig.DEFAULT_SESSION_MIN),
        maxSessionMinutes = prefs.getInt(KEY_MAX_SESSION_MIN, ModuleConfig.DEFAULT_MAX_SESSION_MIN),
        cooldownMinutes = prefs.getInt(KEY_COOLDOWN_MIN, ModuleConfig.DEFAULT_COOLDOWN_MIN),
        remindEnabled = prefs.getBoolean(KEY_REMIND_ENABLED, ModuleConfig.DEFAULT_REMIND_ENABLED),
        floatingPillMode = FloatingPillMode.fromId(prefs.getString(KEY_FLOATING_PILL_MODE, null)),

        dailyLimitEnabled = prefs.getBoolean(KEY_DAILY_LIMIT_ENABLED, ModuleConfig.DEFAULT_DAILY_LIMIT_ENABLED),
        dailyMaxMinutes = prefs.getInt(KEY_DAILY_MAX_MIN, ModuleConfig.DEFAULT_DAILY_MAX_MIN),
        dailyMaxSessions = prefs.getInt(KEY_DAILY_MAX_SESSIONS, ModuleConfig.DEFAULT_DAILY_MAX_SESSIONS),
        dayResetHour = prefs.getInt(KEY_DAY_RESET_HOUR, ModuleConfig.DEFAULT_DAY_RESET_HOUR),

        curfewEnabled = prefs.getBoolean(KEY_CURFEW_ENABLED, ModuleConfig.DEFAULT_CURFEW_ENABLED),
        curfewStartMinute = prefs.getInt(KEY_CURFEW_START_MIN, ModuleConfig.DEFAULT_CURFEW_START_MIN),
        curfewEndMinute = prefs.getInt(KEY_CURFEW_END_MIN, ModuleConfig.DEFAULT_CURFEW_END_MIN),

        language = AppLanguage.fromId(prefs.getString(KEY_APP_LANGUAGE, null)),
        logMode = resolveLogMode(
            rawLogMode = prefs.getString(KEY_LOG_MODE, null),
            legacyDiagnostic = prefs.getBoolean(KEY_DIAGNOSTIC, false)
        ),
        logMaxEntries = prefs.getInt(KEY_LOG_MAX_ENTRIES, ModuleConfig.DEFAULT_LOG_MAX_ENTRIES),
        forceLockRequestedAtMs = prefs.getLong(KEY_FORCE_LOCK_AT_MS, 0L),
        configVersion = prefs.getLong(KEY_CONFIG_VERSION, 1L)
    ).sanitized()

    fun configToBundle(config: ModuleConfig): Bundle = Bundle().apply {
        val c = config.sanitized()
        putBoolean(KEY_MASTER_ENABLED, c.masterEnabled)
        putBoolean(KEY_ALLOW_FOLLOW_TAB, c.allowFollowTab)
        putBoolean(KEY_MUTE_PLAYER, c.mutePlayer)
        putBoolean(KEY_HIDE_FRIENDS_TAB, c.hideFriendsTab)
        putBoolean(KEY_HIDE_SHOP_TAB, c.hideShopTab)
        putBoolean(KEY_HIDE_PUBLISH_BUTTON, c.hidePublishButton)
        putBoolean(KEY_HIDE_INBOX_TAB, c.hideInboxTab)
        putBoolean(KEY_SHOW_HINT, c.showHint)
        putString(KEY_CUSTOM_QUOTE, c.customQuote)
        putBoolean(KEY_SHOW_QUOTA_ON_OVERLAY, c.showQuotaOnOverlay)

        putBoolean(KEY_TIMER_ENABLED, c.timerEnabled)
        putInt(KEY_DEFAULT_SESSION_MIN, c.defaultSessionMinutes)
        putInt(KEY_MAX_SESSION_MIN, c.maxSessionMinutes)
        putInt(KEY_COOLDOWN_MIN, c.cooldownMinutes)
        putBoolean(KEY_REMIND_ENABLED, c.remindEnabled)
        putString(KEY_FLOATING_PILL_MODE, c.floatingPillMode.id)

        putBoolean(KEY_DAILY_LIMIT_ENABLED, c.dailyLimitEnabled)
        putInt(KEY_DAILY_MAX_MIN, c.dailyMaxMinutes)
        putInt(KEY_DAILY_MAX_SESSIONS, c.dailyMaxSessions)
        putInt(KEY_DAY_RESET_HOUR, c.dayResetHour)

        putBoolean(KEY_CURFEW_ENABLED, c.curfewEnabled)
        putInt(KEY_CURFEW_START_MIN, c.curfewStartMinute)
        putInt(KEY_CURFEW_END_MIN, c.curfewEndMinute)

        putString(KEY_APP_LANGUAGE, c.language.id)
        putString(KEY_LOG_MODE, c.logMode.id)
        putInt(KEY_LOG_MAX_ENTRIES, c.logMaxEntries)
        putBoolean(KEY_DIAGNOSTIC, c.diagnosticEnabled)
        putLong(KEY_FORCE_LOCK_AT_MS, c.forceLockRequestedAtMs)
        putLong(KEY_CONFIG_VERSION, c.configVersion)
    }

    fun bundleToConfig(b: Bundle): ModuleConfig = ModuleConfig(
        masterEnabled = b.getBoolean(KEY_MASTER_ENABLED, ModuleConfig.DEFAULT_MASTER_ENABLED),
        allowFollowTab = b.getBoolean(KEY_ALLOW_FOLLOW_TAB, ModuleConfig.DEFAULT_ALLOW_FOLLOW_TAB),
        mutePlayer = b.getBoolean(KEY_MUTE_PLAYER, ModuleConfig.DEFAULT_MUTE_PLAYER),
        hideFriendsTab = b.getBoolean(KEY_HIDE_FRIENDS_TAB, ModuleConfig.DEFAULT_HIDE_FRIENDS_TAB),
        hideShopTab = b.getBoolean(KEY_HIDE_SHOP_TAB, ModuleConfig.DEFAULT_HIDE_SHOP_TAB),
        hidePublishButton = b.getBoolean(KEY_HIDE_PUBLISH_BUTTON, ModuleConfig.DEFAULT_HIDE_PUBLISH_BUTTON),
        hideInboxTab = b.getBoolean(KEY_HIDE_INBOX_TAB, ModuleConfig.DEFAULT_HIDE_INBOX_TAB),
        showHint = b.getBoolean(KEY_SHOW_HINT, ModuleConfig.DEFAULT_SHOW_HINT),
        customQuote = b.getString(KEY_CUSTOM_QUOTE, ModuleConfig.DEFAULT_QUOTE) ?: ModuleConfig.DEFAULT_QUOTE,
        showQuotaOnOverlay = b.getBoolean(KEY_SHOW_QUOTA_ON_OVERLAY, ModuleConfig.DEFAULT_SHOW_QUOTA_ON_OVERLAY),

        timerEnabled = b.getBoolean(KEY_TIMER_ENABLED, ModuleConfig.DEFAULT_TIMER_ENABLED),
        defaultSessionMinutes = b.getInt(KEY_DEFAULT_SESSION_MIN, ModuleConfig.DEFAULT_SESSION_MIN),
        maxSessionMinutes = b.getInt(KEY_MAX_SESSION_MIN, ModuleConfig.DEFAULT_MAX_SESSION_MIN),
        cooldownMinutes = b.getInt(KEY_COOLDOWN_MIN, ModuleConfig.DEFAULT_COOLDOWN_MIN),
        remindEnabled = b.getBoolean(KEY_REMIND_ENABLED, ModuleConfig.DEFAULT_REMIND_ENABLED),
        floatingPillMode = FloatingPillMode.fromId(b.getString(KEY_FLOATING_PILL_MODE)),

        dailyLimitEnabled = b.getBoolean(KEY_DAILY_LIMIT_ENABLED, ModuleConfig.DEFAULT_DAILY_LIMIT_ENABLED),
        dailyMaxMinutes = b.getInt(KEY_DAILY_MAX_MIN, ModuleConfig.DEFAULT_DAILY_MAX_MIN),
        dailyMaxSessions = b.getInt(KEY_DAILY_MAX_SESSIONS, ModuleConfig.DEFAULT_DAILY_MAX_SESSIONS),
        dayResetHour = b.getInt(KEY_DAY_RESET_HOUR, ModuleConfig.DEFAULT_DAY_RESET_HOUR),

        curfewEnabled = b.getBoolean(KEY_CURFEW_ENABLED, ModuleConfig.DEFAULT_CURFEW_ENABLED),
        curfewStartMinute = b.getInt(KEY_CURFEW_START_MIN, ModuleConfig.DEFAULT_CURFEW_START_MIN),
        curfewEndMinute = b.getInt(KEY_CURFEW_END_MIN, ModuleConfig.DEFAULT_CURFEW_END_MIN),

        language = AppLanguage.fromId(b.getString(KEY_APP_LANGUAGE)),
        logMode = resolveLogMode(
            rawLogMode = b.getString(KEY_LOG_MODE),
            legacyDiagnostic = b.getBoolean(KEY_DIAGNOSTIC, false)
        ),
        logMaxEntries = b.getInt(KEY_LOG_MAX_ENTRIES, ModuleConfig.DEFAULT_LOG_MAX_ENTRIES),
        forceLockRequestedAtMs = b.getLong(KEY_FORCE_LOCK_AT_MS, 0L),
        configVersion = b.getLong(KEY_CONFIG_VERSION, 1L)
    ).sanitized()

    fun usageToBundle(rec: DailyUsageRecord): Bundle = Bundle().apply {
        putString(KEY_DAY_KEY, rec.dayKey)
        putInt(KEY_INTERCEPTED_COUNT, rec.interceptedCount)
        putInt(KEY_SESSIONS_COUNT, rec.sessionsCount)
        putInt(KEY_BROWSED_MINUTES, rec.browsedMinutes)
        putInt(KEY_EARLY_ENDED_COUNT, rec.earlyEndedCount)
    }

    fun bundleToUsage(b: Bundle, fallbackDayKey: String): DailyUsageRecord = DailyUsageRecord(
        dayKey = b.getString(KEY_DAY_KEY) ?: fallbackDayKey,
        interceptedCount = b.getInt(KEY_INTERCEPTED_COUNT, 0),
        sessionsCount = b.getInt(KEY_SESSIONS_COUNT, 0),
        browsedMinutes = b.getInt(KEY_BROWSED_MINUTES, 0),
        earlyEndedCount = b.getInt(KEY_EARLY_ENDED_COUNT, 0)
    )

    fun timerToBundle(snap: TimerSnapshot): Bundle = Bundle().apply {
        putLong(KEY_STARTED_WALL_MS, snap.sessionStartedWallMs)
        putLong(KEY_STARTED_ELAPSED_MS, snap.sessionStartedElapsedMs)
        putLong(KEY_BROWSE_UNTIL_WALL_MS, snap.browseUntilWallMs)
        putLong(KEY_BROWSE_UNTIL_ELAPSED_MS, snap.browseUntilElapsedMs)
        putLong(KEY_COOLDOWN_UNTIL_WALL_MS, snap.cooldownUntilWallMs)
        putLong(KEY_COOLDOWN_UNTIL_ELAPSED_MS, snap.cooldownUntilElapsedMs)
        putInt(KEY_PLANNED_MIN, snap.plannedMinutes)
        putBoolean(KEY_SETTLED, snap.settled)
    }

    fun bundleToTimer(b: Bundle): TimerSnapshot = TimerSnapshot(
        sessionStartedWallMs = b.getLong(KEY_STARTED_WALL_MS, 0L),
        sessionStartedElapsedMs = b.getLong(KEY_STARTED_ELAPSED_MS, 0L),
        browseUntilWallMs = b.getLong(KEY_BROWSE_UNTIL_WALL_MS, 0L),
        browseUntilElapsedMs = b.getLong(KEY_BROWSE_UNTIL_ELAPSED_MS, 0L),
        cooldownUntilWallMs = b.getLong(KEY_COOLDOWN_UNTIL_WALL_MS, 0L),
        cooldownUntilElapsedMs = b.getLong(KEY_COOLDOWN_UNTIL_ELAPSED_MS, 0L),
        plannedMinutes = b.getInt(KEY_PLANNED_MIN, 0),
        settled = b.getBoolean(KEY_SETTLED, true)
    )
}
