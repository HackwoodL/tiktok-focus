package io.github.hackwoodl.tiktokfocus.core.logic

import android.content.SharedPreferences
import io.github.hackwoodl.tiktokfocus.LogEmitDecision
import io.github.hackwoodl.tiktokfocus.LogPolicyGate
import io.github.hackwoodl.tiktokfocus.core.i18n.AppStrings
import io.github.hackwoodl.tiktokfocus.core.model.AppLanguage
import io.github.hackwoodl.tiktokfocus.core.model.FloatingPillMode
import io.github.hackwoodl.tiktokfocus.core.model.LogMode
import io.github.hackwoodl.tiktokfocus.core.model.ModuleConfig
import io.github.hackwoodl.tiktokfocus.hook.BridgeFailureLogAction
import io.github.hackwoodl.tiktokfocus.hook.BridgeFallbackState
import io.github.hackwoodl.tiktokfocus.ipc.BridgeContract
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogPolicyAndConfigTest {

    @Test
    fun logModeFromIdParsesAliasesAndDefaultsSafely() {
        assertEquals(LogMode.OFF, LogMode.fromId("off"))
        assertEquals(LogMode.OFF, LogMode.fromId("NONE"))
        assertEquals(LogMode.OFF, LogMode.fromId("disabled"))
        assertEquals(LogMode.ERRORS_ONLY, LogMode.fromId("errors"))
        assertEquals(LogMode.ERRORS_ONLY, LogMode.fromId("normal"))
        assertEquals(LogMode.ERRORS_ONLY, LogMode.fromId("error"))
        assertEquals(LogMode.VERBOSE, LogMode.fromId("verbose"))
        assertEquals(LogMode.VERBOSE, LogMode.fromId("all"))
        assertEquals(LogMode.VERBOSE, LogMode.fromId("debug"))
        assertEquals(LogMode.ERRORS_ONLY, LogMode.fromId(null))
        assertEquals(LogMode.ERRORS_ONLY, LogMode.fromId("unknown_value"))
    }

    @Test
    fun defaultConfigUsesErrorsOnlyAndFiniteCap() {
        val cfg = ModuleConfig()
        assertEquals(LogMode.ERRORS_ONLY, cfg.logMode)
        assertEquals(200, cfg.logMaxEntries)
        assertFalse(cfg.diagnosticEnabled)
        assertEquals(listOf(50, 100, 200, 500, 0), ModuleConfig.LOG_MAX_ENTRY_PRESETS)

        val verbose = cfg.copy(logMode = LogMode.VERBOSE)
        assertTrue(verbose.diagnosticEnabled)

        val sanitizedLow = cfg.copy(logMaxEntries = -50).sanitized()
        assertEquals(0, sanitizedLow.logMaxEntries)

        val sanitizedHigh = cfg.copy(logMaxEntries = 999_999).sanitized()
        assertEquals(ModuleConfig.MAX_LOG_ENTRIES_CAP, sanitizedHigh.logMaxEntries)
    }

    @Test
    fun gateSuppressesEverythingInOffMode() {
        val gate = LogPolicyGate(LogMode.OFF, 200)
        assertFalse(gate.isVerboseAvailable())
        assertEquals(0, gate.activeCapForNotice())
        assertEquals(LogEmitDecision.DROP, gate.acquireSlot('I'))
        assertEquals(LogEmitDecision.DROP, gate.acquireSlot('D'))
        assertEquals(LogEmitDecision.DROP, gate.acquireSlot('E'))
    }

    @Test
    fun gateErrorsOnlySuppressesInfoDebugAndCapsErrors() {
        val gate = LogPolicyGate(LogMode.ERRORS_ONLY, 200, errorsOnlyHardCap = 3)
        assertFalse(gate.isVerboseAvailable())
        assertEquals(3, gate.activeCapForNotice())
        assertEquals(LogEmitDecision.DROP, gate.acquireSlot('I'))
        assertEquals(LogEmitDecision.DROP, gate.acquireSlot('D'))

        assertEquals(LogEmitDecision.EMIT, gate.acquireSlot('E'))
        assertEquals(LogEmitDecision.EMIT, gate.acquireSlot('E'))
        assertEquals(LogEmitDecision.EMIT, gate.acquireSlot('E'))
        assertEquals(LogEmitDecision.EMIT_TRUNCATION_NOTICE, gate.acquireSlot('E'))
        assertEquals(LogEmitDecision.DROP, gate.acquireSlot('E'))
        assertEquals(LogEmitDecision.DROP, gate.acquireSlot('E'))
    }

    @Test
    fun gateVerboseEnforcesLimitAndResetsOnlyOnPolicyChange() {
        val gate = LogPolicyGate(LogMode.VERBOSE, 2)
        assertTrue(gate.isVerboseAvailable())
        assertEquals(2, gate.activeCapForNotice())
        assertEquals(LogEmitDecision.EMIT, gate.acquireSlot('I'))
        assertEquals(LogEmitDecision.EMIT, gate.acquireSlot('D'))
        assertFalse(gate.isVerboseAvailable())
        assertEquals(LogEmitDecision.EMIT_TRUNCATION_NOTICE, gate.acquireSlot('E'))
        assertEquals(LogEmitDecision.DROP, gate.acquireSlot('I'))

        // Re-configuring with identical policy must NOT reset the counter or bump generation
        val genBefore = gate.generation()
        gate.configure(LogMode.VERBOSE, 2)
        assertEquals(genBefore, gate.generation())
        assertEquals(LogEmitDecision.DROP, gate.acquireSlot('I'))

        // Changing maxEntries resets counter and bumps generation
        gate.configure(LogMode.VERBOSE, 1)
        assertEquals(genBefore + 1, gate.generation())
        assertTrue(gate.isVerboseAvailable())
        assertEquals(LogEmitDecision.EMIT, gate.acquireSlot('I'))
        assertEquals(LogEmitDecision.EMIT_TRUNCATION_NOTICE, gate.acquireSlot('I'))
        assertEquals(LogEmitDecision.DROP, gate.acquireSlot('I'))

        // Explicit resetCounter bumps generation and restores slots
        val genBeforeReset = gate.generation()
        gate.resetCounter()
        assertEquals(genBeforeReset + 1, gate.generation())
        assertTrue(gate.isVerboseAvailable())
        assertEquals(LogEmitDecision.EMIT, gate.acquireSlot('I'))

        // Unlimited (0) never drops
        gate.configure(LogMode.VERBOSE, 0)
        assertTrue(gate.isVerboseAvailable())
        repeat(500) {
            assertEquals(LogEmitDecision.EMIT, gate.acquireSlot('D'))
        }
    }

    @Test
    fun prefsRoundTripPreservesAllTikTokFieldsAndMigratesLegacyDiagnosticFlag() {
        val prefs = InMemorySharedPreferences()
        val original = ModuleConfig(
            masterEnabled = false,
            allowFollowTab = true,
            mutePlayer = false,
            hideFriendsTab = true,
            hideShopTab = true,
            hidePublishButton = true,
            hideInboxTab = true,
            showHint = true,
            customQuote = "Stay sharp!",
            showQuotaOnOverlay = false,
            timerEnabled = true,
            defaultSessionMinutes = 5,
            maxSessionMinutes = 45,
            cooldownMinutes = 30,
            remindEnabled = false,
            floatingPillMode = FloatingPillMode.ALWAYS,
            dailyLimitEnabled = true,
            dailyMaxMinutes = 60,
            dailyMaxSessions = 4,
            dayResetHour = 3,
            curfewEnabled = true,
            curfewStartMinute = 22 * 60 + 30,
            curfewEndMinute = 6 * 60 + 15,
            language = AppLanguage.EN,
            logMode = LogMode.VERBOSE,
            logMaxEntries = 500,
            forceLockRequestedAtMs = 1_700_000_123_456L,
            configVersion = 42L
        )
        BridgeContract.writeConfigToEditor(prefs.edit(), original).commit()
        val restored = BridgeContract.prefsToConfig(prefs)
        assertEquals(original, restored)

        // Legacy upgrade: no KEY_LOG_MODE, only KEY_DIAGNOSTIC = true -> migrates to LogMode.VERBOSE
        val legacyPrefs = InMemorySharedPreferences()
        legacyPrefs.edit()
            .putBoolean(BridgeContract.KEY_DIAGNOSTIC, true)
            .putBoolean(BridgeContract.KEY_HIDE_SHOP_TAB, true)
            .putBoolean(BridgeContract.KEY_HIDE_INBOX_TAB, true)
            .putInt(BridgeContract.KEY_DEFAULT_SESSION_MIN, 5)
            .putInt(BridgeContract.KEY_COOLDOWN_MIN, 10)
            .putLong(BridgeContract.KEY_CONFIG_VERSION, 7L)
            .commit()
        val migrated = BridgeContract.prefsToConfig(legacyPrefs)
        assertEquals(LogMode.VERBOSE, migrated.logMode)
        assertTrue(migrated.hideShopTab)
        assertTrue(migrated.hideInboxTab)
        assertEquals(5, migrated.defaultSessionMinutes)
        assertEquals(10, migrated.cooldownMinutes)
        assertEquals(7L, migrated.configVersion)

        // Legacy upgrade: no KEY_LOG_MODE, KEY_DIAGNOSTIC = false -> defaults to ERRORS_ONLY
        val legacyOffPrefs = InMemorySharedPreferences()
        legacyOffPrefs.edit().putBoolean(BridgeContract.KEY_DIAGNOSTIC, false).commit()
        assertEquals(LogMode.ERRORS_ONLY, BridgeContract.prefsToConfig(legacyOffPrefs).logMode)

        // Explicit KEY_LOG_MODE takes precedence over legacy KEY_DIAGNOSTIC
        assertEquals(LogMode.OFF, BridgeContract.resolveLogMode("off", legacyDiagnostic = true))
        assertEquals(LogMode.VERBOSE, BridgeContract.resolveLogMode("   ", legacyDiagnostic = true))
        assertEquals(LogMode.ERRORS_ONLY, BridgeContract.resolveLogMode(null, legacyDiagnostic = false))
    }

    @Test
    fun bridgeFallbackStateResetsXspWorkingAndEmitsTier2ConfigErrorOnce() {
        val state = BridgeFallbackState(longArrayOf(60_000L, 300_000L, 900_000L))
        assertFalse(state.xspWorking)
        assertFalse(state.isInBackoff(0L))

        // Tier 1 succeeds initially
        assertFalse(state.onXspReadResult(true))
        assertTrue(state.xspWorking)

        // Background telemetry failure while XSP works -> soft XSP log once + 60s backoff
        assertEquals(BridgeFailureLogAction.LOG_XSP_SOFT, state.recordBridgeFailure(0L, isConfigFallback = false))
        assertTrue(state.isInBackoff(0L))
        assertTrue(state.isInBackoff(59_999L))
        assertEquals(BridgeFailureLogAction.SUPPRESS, state.recordBridgeFailure(1_000L, isConfigFallback = false))

        // Tier 1 later returns null -> xspWorking resets to false, clears stale backoff for immediate Tier 2 probe
        assertTrue(state.onXspReadResult(false))
        assertFalse(state.xspWorking)
        assertFalse(state.isInBackoff(5_000L))
        assertFalse(state.onXspReadResult(false))

        // Tier 2 config fallback fails -> MUST emit LOG_CONFIG_ERROR (not LOG_XSP_SOFT!), re-enters backoff
        assertEquals(BridgeFailureLogAction.LOG_CONFIG_ERROR, state.recordBridgeFailure(5_000L, isConfigFallback = true))
        assertTrue(state.isInBackoff(64_999L))
        assertFalse(state.isInBackoff(65_000L))

        // Subsequent Tier 2 failures suppress log spam and escalate backoff (60s -> 300s -> 900s)
        assertEquals(BridgeFailureLogAction.SUPPRESS, state.recordBridgeFailure(65_000L, isConfigFallback = true))
        assertTrue(state.isInBackoff(364_999L))
        assertFalse(state.isInBackoff(365_000L))

        assertEquals(BridgeFailureLogAction.SUPPRESS, state.recordBridgeFailure(365_000L, isConfigFallback = true))
        assertTrue(state.isInBackoff(1_264_999L))
        assertFalse(state.isInBackoff(1_265_000L))

        // resetBackoffOnly clears timer without re-enabling suppressed config error logs
        state.resetBackoffOnly()
        assertFalse(state.isInBackoff(1_265_000L))
        assertEquals(BridgeFailureLogAction.SUPPRESS, state.recordBridgeFailure(1_265_000L, isConfigFallback = true))

        // Background telemetry failure when xspWorking=false emits LOG_BACKGROUND_SOFT once
        assertEquals(BridgeFailureLogAction.LOG_BACKGROUND_SOFT, state.recordBridgeFailure(1_265_100L, isConfigFallback = false))
        assertEquals(BridgeFailureLogAction.SUPPRESS, state.recordBridgeFailure(1_266_000L, isConfigFallback = false))

        // Recovery clears backoff and log-once gates
        state.clearBridgeFailure()
        assertFalse(state.isInBackoff(1_266_000L))
        assertEquals(BridgeFailureLogAction.LOG_CONFIG_ERROR, state.recordBridgeFailure(1_267_000L, isConfigFallback = true))
    }

    @Test
    fun loggingStringsArePopulatedInBothLanguagesWithoutMiddleDots() {
        val badChars = listOf('\u00B7', '\u2022', '\u30FB', '\u2027')
        for (s in listOf(AppStrings.ZH, AppStrings.EN)) {
            assertTrue(s.logPolicyTitle.isNotBlank())
            assertTrue(s.logMaxEntriesTitle.isNotBlank())
            assertTrue(s.logMaxEntriesSubtitle.isNotBlank())
            val samples = LogMode.entries.flatMap { mode ->
                listOf(s.logModeLabel(mode), s.logModeSubtitle(mode))
            } + ModuleConfig.LOG_MAX_ENTRY_PRESETS.map { preset ->
                s.logMaxEntriesLabel(preset)
            }
            for (text in samples) {
                assertTrue(text.isNotBlank())
                for (bad in badChars) {
                    assertFalse("Forbidden dot in logging copy: $text", text.contains(bad))
                }
            }
        }
    }

    private class InMemorySharedPreferences : SharedPreferences {
        private val data = LinkedHashMap<String, Any?>()

        override fun getAll(): MutableMap<String, *> = LinkedHashMap(data)
        override fun getString(key: String, defValue: String?): String? = data[key] as? String ?: defValue
        override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? = defValues
        override fun getInt(key: String, defValue: Int): Int = data[key] as? Int ?: defValue
        override fun getLong(key: String, defValue: Long): Long = data[key] as? Long ?: defValue
        override fun getFloat(key: String, defValue: Float): Float = data[key] as? Float ?: defValue
        override fun getBoolean(key: String, defValue: Boolean): Boolean = data[key] as? Boolean ?: defValue
        override fun contains(key: String): Boolean = data.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val staged = LinkedHashMap<String, Any?>()
            private var clearAll = false

            override fun putString(key: String, value: String?): SharedPreferences.Editor = apply { staged[key] = value }
            override fun putStringSet(key: String, values: MutableSet<String>?): SharedPreferences.Editor = apply { staged[key] = values }
            override fun putInt(key: String, value: Int): SharedPreferences.Editor = apply { staged[key] = value }
            override fun putLong(key: String, value: Long): SharedPreferences.Editor = apply { staged[key] = value }
            override fun putFloat(key: String, value: Float): SharedPreferences.Editor = apply { staged[key] = value }
            override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor = apply { staged[key] = value }
            override fun remove(key: String): SharedPreferences.Editor = apply { staged[key] = null }
            override fun clear(): SharedPreferences.Editor = apply { clearAll = true }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() {
                if (clearAll) data.clear()
                for ((k, v) in staged) {
                    if (v == null) data.remove(k) else data[k] = v
                }
            }
        }
    }
}
