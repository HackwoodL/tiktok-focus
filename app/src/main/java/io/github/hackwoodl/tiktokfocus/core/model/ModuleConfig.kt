package io.github.hackwoodl.tiktokfocus.core.model

import java.util.Locale

enum class AppLanguage(val id: String) {
    SYSTEM("system"),
    ZH("zh"),
    EN("en");

    fun resolveIsEnglish(systemLocale: Locale = Locale.getDefault()): Boolean = when (this) {
        ZH -> false
        EN -> true
        SYSTEM -> !systemLocale.language.equals("zh", ignoreCase = true)
    }

    companion object {
        fun fromId(id: String?): AppLanguage =
            entries.firstOrNull { it.id == id } ?: SYSTEM
    }
}

enum class FloatingPillMode(val id: String) {
    LAST_MINUTE("last_minute"),
    ALWAYS("always"),
    OFF("off");

    companion object {
        fun fromId(id: String?): FloatingPillMode =
            entries.firstOrNull { it.id == id } ?: LAST_MINUTE
    }
}

enum class LogMode(val id: String) {
    OFF("off"),
    ERRORS_ONLY("errors"),
    VERBOSE("verbose");

    companion object {
        fun fromId(id: String?): LogMode = when (id?.trim()?.lowercase()) {
            "off", "none", "disabled" -> OFF
            "errors", "normal", "error" -> ERRORS_ONLY
            "verbose", "all", "debug" -> VERBOSE
            else -> ERRORS_ONLY
        }
    }
}

data class ModuleConfig(
    val masterEnabled: Boolean = DEFAULT_MASTER_ENABLED,
    val allowFollowTab: Boolean = DEFAULT_ALLOW_FOLLOW_TAB,
    val mutePlayer: Boolean = DEFAULT_MUTE_PLAYER,

    // Optional bottom navigation bar cleanup (all off by default; Home and Profile are always kept)
    val hideFriendsTab: Boolean = DEFAULT_HIDE_FRIENDS_TAB,
    val hideShopTab: Boolean = DEFAULT_HIDE_SHOP_TAB,
    val hidePublishButton: Boolean = DEFAULT_HIDE_PUBLISH_BUTTON,
    val hideInboxTab: Boolean = DEFAULT_HIDE_INBOX_TAB,

    val showHint: Boolean = DEFAULT_SHOW_HINT,
    val customQuote: String = DEFAULT_QUOTE,
    val showQuotaOnOverlay: Boolean = DEFAULT_SHOW_QUOTA_ON_OVERLAY,

    val timerEnabled: Boolean = DEFAULT_TIMER_ENABLED,
    val defaultSessionMinutes: Int = DEFAULT_SESSION_MIN,
    val maxSessionMinutes: Int = DEFAULT_MAX_SESSION_MIN,
    val cooldownMinutes: Int = DEFAULT_COOLDOWN_MIN,
    val remindEnabled: Boolean = DEFAULT_REMIND_ENABLED,
    val floatingPillMode: FloatingPillMode = FloatingPillMode.LAST_MINUTE,

    // Daily total quota cap (off by default)
    val dailyLimitEnabled: Boolean = DEFAULT_DAILY_LIMIT_ENABLED,
    val dailyMaxMinutes: Int = DEFAULT_DAILY_MAX_MIN,
    val dailyMaxSessions: Int = DEFAULT_DAILY_MAX_SESSIONS,
    val dayResetHour: Int = DEFAULT_DAY_RESET_HOUR,

    // Night / focus curfew (off by default)
    val curfewEnabled: Boolean = DEFAULT_CURFEW_ENABLED,
    val curfewStartMinute: Int = DEFAULT_CURFEW_START_MIN,
    val curfewEndMinute: Int = DEFAULT_CURFEW_END_MIN,

    val language: AppLanguage = AppLanguage.SYSTEM,
    val logMode: LogMode = DEFAULT_LOG_MODE,
    val logMaxEntries: Int = DEFAULT_LOG_MAX_ENTRIES,
    val forceLockRequestedAtMs: Long = 0L,
    val configVersion: Long = 1L
) {
    /** Permanent block mode: locks home feeds permanently and removes the Take a Break button (off by default). */
    val permanentBlockMode: Boolean
        get() = !timerEnabled

    /** Compatibility accessor: full diagnostic logging corresponds to logMode == LogMode.VERBOSE. */
    val diagnosticEnabled: Boolean
        get() = logMode == LogMode.VERBOSE

    fun sanitized(): ModuleConfig {
        val safeMax = maxSessionMinutes.coerceIn(5, 180)
        val safeDefault = defaultSessionMinutes.coerceIn(1, safeMax)
        return copy(
            customQuote = customQuote.trim().ifEmpty { DEFAULT_QUOTE }.take(60),
            defaultSessionMinutes = safeDefault,
            maxSessionMinutes = safeMax,
            cooldownMinutes = cooldownMinutes.coerceIn(0, 24 * 60),
            dailyMaxMinutes = dailyMaxMinutes.coerceIn(5, 12 * 60),
            dailyMaxSessions = dailyMaxSessions.coerceIn(1, 30),
            dayResetHour = dayResetHour.coerceIn(0, 23),
            curfewStartMinute = curfewStartMinute.coerceIn(0, 24 * 60 - 1),
            curfewEndMinute = curfewEndMinute.coerceIn(0, 24 * 60 - 1),
            logMaxEntries = logMaxEntries.coerceIn(0, MAX_LOG_ENTRIES_CAP)
        )
    }

    companion object {
        const val PRIMARY_TARGET_PACKAGE = "com.zhiliaoapp.musically"
        const val SECONDARY_TARGET_PACKAGE = "com.ss.android.ugc.trill"
        val TARGET_PACKAGES = listOf(PRIMARY_TARGET_PACKAGE, SECONDARY_TARGET_PACKAGE)

        const val PROVIDER_AUTHORITY = "io.github.hackwoodl.tiktokfocus.config"
        const val PREFS_NAME = "tiktok_focus_prefs"
        const val LOG_TAG = "TikTokFocus"

        const val DEFAULT_MASTER_ENABLED = true
        const val DEFAULT_ALLOW_FOLLOW_TAB = false
        const val DEFAULT_MUTE_PLAYER = true

        const val DEFAULT_HIDE_FRIENDS_TAB = false
        const val DEFAULT_HIDE_SHOP_TAB = false
        const val DEFAULT_HIDE_PUBLISH_BUTTON = false
        const val DEFAULT_HIDE_INBOX_TAB = false

        const val DEFAULT_SHOW_HINT = false
        const val DEFAULT_QUOTE = "打开 TikTok，本来想搜什么？"
        const val DEFAULT_SHOW_QUOTA_ON_OVERLAY = true

        const val DEFAULT_TIMER_ENABLED = true
        const val DEFAULT_SESSION_MIN = 15
        const val DEFAULT_MAX_SESSION_MIN = 30
        const val DEFAULT_COOLDOWN_MIN = 120
        const val DEFAULT_REMIND_ENABLED = true

        const val DEFAULT_DAILY_LIMIT_ENABLED = false
        const val DEFAULT_DAILY_MAX_MIN = 45
        const val DEFAULT_DAILY_MAX_SESSIONS = 3
        const val DEFAULT_DAY_RESET_HOUR = 4

        const val DEFAULT_CURFEW_ENABLED = false
        const val DEFAULT_CURFEW_START_MIN = 23 * 60
        const val DEFAULT_CURFEW_END_MIN = 7 * 60

        val DEFAULT_LOG_MODE = LogMode.ERRORS_ONLY
        const val DEFAULT_LOG_MAX_ENTRIES = 200
        const val MAX_LOG_ENTRIES_CAP = 10_000
        val LOG_MAX_ENTRY_PRESETS = listOf(50, 100, 200, 500, 0)

        val QUICK_DURATIONS_MIN = listOf(5, 10, 15)
        val REMINDER_MINUTES = listOf(10, 5, 2)
        const val LAST_MINUTE_PILL_SECONDS = 60
        const val FINAL_WARNING_SECONDS = 30
    }
}
