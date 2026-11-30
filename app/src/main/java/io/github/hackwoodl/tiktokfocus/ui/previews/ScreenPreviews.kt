package io.github.hackwoodl.tiktokfocus.ui.previews

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.hackwoodl.tiktokfocus.core.model.AppLanguage
import io.github.hackwoodl.tiktokfocus.core.model.BlockReason
import io.github.hackwoodl.tiktokfocus.core.model.DailyUsageRecord
import io.github.hackwoodl.tiktokfocus.core.model.GateDecision
import io.github.hackwoodl.tiktokfocus.core.model.HeartbeatInfo
import io.github.hackwoodl.tiktokfocus.core.model.ModuleConfig
import io.github.hackwoodl.tiktokfocus.core.model.SessionLogEntry
import io.github.hackwoodl.tiktokfocus.core.model.UsageSummary
import io.github.hackwoodl.tiktokfocus.ui.MainScreen
import io.github.hackwoodl.tiktokfocus.ui.components.OverlayMockCard
import io.github.hackwoodl.tiktokfocus.ui.theme.TikTokFocusTheme

private const val SAMPLE_NOW = 1_795_990_000_000L

private fun sampleSummary(): UsageSummary {
    val days = listOf(
        DailyUsageRecord("2026-11-24", interceptedCount = 8, sessionsCount = 1, browsedMinutes = 15),
        DailyUsageRecord("2026-11-25", interceptedCount = 12, sessionsCount = 0, browsedMinutes = 0),
        DailyUsageRecord("2026-11-26", interceptedCount = 6, sessionsCount = 2, browsedMinutes = 25),
        DailyUsageRecord("2026-11-27", interceptedCount = 9, sessionsCount = 1, browsedMinutes = 10, earlyEndedCount = 1),
        DailyUsageRecord("2026-11-28", interceptedCount = 5, sessionsCount = 0, browsedMinutes = 0),
        DailyUsageRecord("2026-11-29", interceptedCount = 11, sessionsCount = 1, browsedMinutes = 15),
        DailyUsageRecord("2026-11-30", interceptedCount = 7, sessionsCount = 1, browsedMinutes = 12, earlyEndedCount = 1)
    )
    return UsageSummary(
        today = days.last(),
        last7Days = days,
        recentSessions = listOf(
            SessionLogEntry(SAMPLE_NOW - 3_600_000L, plannedMinutes = 15, actualMinutes = 12, endedEarly = true),
            SessionLogEntry(SAMPLE_NOW - 86_400_000L, plannedMinutes = 15, actualMinutes = 15, endedEarly = false),
            SessionLogEntry(SAMPLE_NOW - 2 * 86_400_000L, plannedMinutes = 10, actualMinutes = 6, endedEarly = true)
        ),
        heartbeat = HeartbeatInfo("47.9.3", 2024709030L, SAMPLE_NOW - 60_000L, 18420),
        streakDays = 7
    )
}

@Preview(name = "Home Dark (ZH Browsing)", widthDp = 390, heightDp = 820, uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
fun HomeDarkPreview() {
    TikTokFocusTheme(darkTheme = true, dynamicColor = false) {
        MainScreen(
            config = ModuleConfig(language = AppLanguage.ZH),
            summary = sampleSummary(),
            gateDecision = GateDecision.Allow(
                browseRemainingMs = (12 * 60 + 34) * 1000L,
                isFromTimer = true
            ),
            installedHostVersion = "47.9.3",
            launcherIconHidden = false,
            nowWallMs = SAMPLE_NOW,
            onUpdateConfig = {},
            onEndBrowseEarly = {},
            onToggleLauncherIconHidden = {},
            onClearStats = {},
            onOpenHost = {},
            initialTab = 0
        )
    }
}

@Preview(name = "Home Light (English)", widthDp = 390, heightDp = 820, uiMode = Configuration.UI_MODE_NIGHT_NO, showBackground = true)
@Composable
fun HomeLightPreview() {
    TikTokFocusTheme(darkTheme = false, dynamicColor = false) {
        MainScreen(
            config = ModuleConfig(language = AppLanguage.EN),
            summary = sampleSummary(),
            gateDecision = GateDecision.Allow(
                browseRemainingMs = (12 * 60 + 34) * 1000L,
                isFromTimer = true
            ),
            installedHostVersion = "47.9.3",
            launcherIconHidden = false,
            nowWallMs = SAMPLE_NOW,
            onUpdateConfig = {},
            onEndBrowseEarly = {},
            onToggleLauncherIconHidden = {},
            onClearStats = {},
            onOpenHost = {},
            initialTab = 0
        )
    }
}

@Preview(name = "Rules Dark (ZH)", widthDp = 390, heightDp = 980, uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
fun RulesDarkPreview() {
    TikTokFocusTheme(darkTheme = true, dynamicColor = false) {
        MainScreen(
            config = ModuleConfig(language = AppLanguage.ZH),
            summary = sampleSummary(),
            gateDecision = GateDecision.Block(reason = BlockReason.READY_TO_BROWSE, allowedMaxMinutes = 30),
            installedHostVersion = "47.9.3",
            launcherIconHidden = false,
            nowWallMs = SAMPLE_NOW,
            onUpdateConfig = {},
            onEndBrowseEarly = {},
            onToggleLauncherIconHidden = {},
            onClearStats = {},
            onOpenHost = {},
            initialTab = 1
        )
    }
}

@Preview(name = "Insights Dark (ZH + Language)", widthDp = 390, heightDp = 1120, uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
fun InsightsDarkPreview() {
    TikTokFocusTheme(darkTheme = true, dynamicColor = false) {
        MainScreen(
            config = ModuleConfig(language = AppLanguage.ZH),
            summary = sampleSummary(),
            gateDecision = GateDecision.Block(reason = BlockReason.READY_TO_BROWSE, allowedMaxMinutes = 30),
            installedHostVersion = "47.9.3",
            launcherIconHidden = false,
            nowWallMs = SAMPLE_NOW,
            onUpdateConfig = {},
            onEndBrowseEarly = {},
            onToggleLauncherIconHidden = {},
            onClearStats = {},
            onOpenHost = {},
            initialTab = 2
        )
    }
}

@Preview(name = "Overlay States (AMOLED Shield & Cooldown)", widthDp = 390, heightDp = 1020, uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
fun OverlayStatesPreview() {
    TikTokFocusTheme(darkTheme = true, dynamicColor = false) {
        Surface(color = Color(0xFF14171D)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF14171D))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text("AMOLED 纯黑遮罩（默认无提示语，保留顶部搜索与底栏）", color = Color(0xFFB4BDC9), style = MaterialTheme.typography.labelMedium)
                OverlayMockCard(
                    config = ModuleConfig(showHint = false, language = AppLanguage.ZH),
                    decision = GateDecision.Block(
                        reason = BlockReason.READY_TO_BROWSE,
                        allowedMaxMinutes = 30,
                        interceptedToday = 5,
                        dailyUsedMinutes = 15
                    ),
                    compact = true
                )

                Text("Dark AMOLED Cooldown (English + Bottom Bar Cleanup)", color = Color(0xFFB4BDC9), style = MaterialTheme.typography.labelMedium)
                OverlayMockCard(
                    config = ModuleConfig(
                        showHint = false,
                        allowFollowTab = true,
                        hideFriendsTab = true,
                        hideShopTab = true,
                        hidePublishButton = true,
                        language = AppLanguage.EN
                    ),
                    decision = GateDecision.Block(
                        reason = BlockReason.COOLDOWN,
                        cooldownRemainingMs = (1 * 3600 + 54 * 60 + 18) * 1000L,
                        interceptedToday = 8,
                        dailyUsedMinutes = 15
                    ),
                    compact = true
                )
            }
        }
    }
}
