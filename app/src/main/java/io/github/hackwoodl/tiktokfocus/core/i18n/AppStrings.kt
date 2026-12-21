package io.github.hackwoodl.tiktokfocus.core.i18n

import io.github.hackwoodl.tiktokfocus.core.logic.TimeFormatter
import io.github.hackwoodl.tiktokfocus.core.model.AppLanguage
import io.github.hackwoodl.tiktokfocus.core.model.FloatingPillMode
import io.github.hackwoodl.tiktokfocus.core.model.LogMode
import io.github.hackwoodl.tiktokfocus.core.model.ModuleConfig
import java.util.Locale

/**
 * Pure Kotlin bilingual copy layer (Simplified Chinese / English).
 * Shared between the Jetpack Compose settings app and the zero-dependency native overlay
 * inside TikTok, supporting instant hot language switching via XSharedPreferences / Binder IPC.
 */
data class AppStrings(
    val isEnglish: Boolean,

    // Navigation & App Bars
    val topBarTitles: List<String>,
    val navFocus: String,
    val navRules: String,
    val navInsights: String,

    // Language selector
    val languageTitle: String,
    val languageSubtitle: String,
    val languageSystem: String,
    val languageZh: String,
    val languageEn: String,

    // Home Tab
    val notDetected: String,
    val moduleActiveTitle: (hostVer: String) -> String,
    val moduleWaitingTitle: String,
    val moduleActiveSubtitle: String,
    val moduleWaitingSubtitle: (target: String) -> String,
    val masterCardTitle: String,
    val masterActiveDesc: String,
    val masterPausedDesc: String,
    val statePaused: String,
    val stateBrowsing: (countdown: String) -> String,
    val stateCooldown: (countdown: String) -> String,
    val stateCurfew: (window: String) -> String,
    val stateDailyQuotaExhausted: String,
    val stateHardcore: String,
    val stateDefaultRule: (defaultMin: Int, cooldownText: String) -> String,
    val stateDefaultRuleNoCooldown: (defaultMin: Int) -> String,
    val endEarlyAction: String,
    val todayOverviewTitle: String,
    val streakChip: (days: Int) -> String,
    val metricIntercepted: String,
    val metricSessions: String,
    val metricBrowsed: String,
    val unitCount: String,
    val unitCountOf: (max: Int) -> String,
    val unitMin: String,
    val unitMinOf: (max: Int) -> String,
    val dailyLimitProgressHint: (maxMin: Int, maxSessions: Int, resetClock: String) -> String,
    val openHostButton: String,
    val editRulesButton: String,

    // Rules Tab
    val sectionBrowseCooldownTitle: String,
    val sectionBrowseCooldownSubtitle: String,
    val togglePermanentBlockTitle: String,
    val togglePermanentBlockSubtitle: String,
    val defaultDurationTitle: String,
    val defaultDurationSubtitle: String,
    val minutesLabel: (minutes: Int) -> String,
    val maxCustomDurationLabel: String,
    val cooldownAfterBrowseLabel: String,
    val presetOff: String,
    val floatingPillTitle: String,
    val pillModeLabel: (FloatingPillMode) -> String,
    val pillModeSubtitle: (FloatingPillMode) -> String,
    val toggleRemindTitle: String,
    val toggleRemindSubtitle: String,

    val sectionDailyLimitTitle: String,
    val sectionDailyLimitSubtitle: String,
    val toggleDailyLimitTitle: String,
    val toggleDailyLimitSubtitle: String,
    val dailyMaxMinutesLabel: String,
    val dailyMaxSessionsLabel: String,
    val sessionsCountLabel: (count: Int) -> String,
    val dailyResetHourLabel: String,

    val sectionCurfewTitle: String,
    val sectionCurfewSubtitle: String,
    val toggleCurfewTitle: String,
    val toggleCurfewSubtitle: String,
    val curfewStartBtn: (clock: String) -> String,
    val curfewEndBtn: (clock: String) -> String,
    val curfewWindowHint: String,
    val curfewDialogStartTitle: String,
    val curfewDialogEndTitle: String,
    val hourLabel: (hour: Int) -> String,
    val minuteLabel: (minute: Int) -> String,

    val sectionBottomBarTitle: String,
    val sectionBottomBarSubtitle: String,
    val toggleHideFriendsTitle: String,
    val toggleHideFriendsSubtitle: String,
    val toggleHideShopTitle: String,
    val toggleHideShopSubtitle: String,
    val toggleHidePublishTitle: String,
    val toggleHidePublishSubtitle: String,
    val toggleHideInboxTitle: String,
    val toggleHideInboxSubtitle: String,

    val sectionOverlayTitle: String,
    val sectionOverlaySubtitle: String,
    val toggleAllowFollowTitle: String,
    val toggleAllowFollowSubtitle: String,
    val toggleMuteTitle: String,
    val toggleMuteSubtitle: String,
    val toggleShowHintTitle: String,
    val toggleShowHintSubtitle: String,
    val customQuoteLabel: String,
    val applyAction: String,
    val toggleShowQuotaTitle: String,
    val toggleShowQuotaSubtitle: String,
    val defaultQuote: String,

    // Insights Tab
    val sectionWeeklyTrendTitle: String,
    val sectionWeeklyTrendSubtitle: (intercepts: Int, minutes: Int) -> String,
    val todayShort: String,
    val sectionRecentSessionsTitle: String,
    val sectionRecentSessionsSubtitle: String,
    val noRecentSessions: String,
    val sessionDetail: (planned: Int, actual: Int) -> String,
    val endedEarlyTag: String,
    val sectionAppEntryTitle: String,
    val sectionAppEntrySubtitle: String,
    val toggleHideLauncherTitle: String,
    val toggleHideLauncherSubtitle: String,
    val logPolicyTitle: String,
    val logModeLabel: (LogMode) -> String,
    val logModeSubtitle: (LogMode) -> String,
    val logMaxEntriesTitle: String,
    val logMaxEntriesSubtitle: String,
    val logMaxEntriesLabel: (Int) -> String,
    val diagnosticCmdHint: String,
    val infoModuleVersion: String,
    val infoConfigSyncVersion: String,
    val infoHostVersion: String,
    val clearStatsButton: String,
    val clearStatsDialogTitle: String,
    val clearStatsDialogBody: String,
    val clearStatsConfirm: String,
    val confirmAction: String,
    val cancelAction: String,

    // Activity toasts
    val toastEarlyEndFromApp: String,
    val toastLauncherHidden: String,
    val toastLauncherRestored: String,
    val toastStatsCleared: String,
    val toastHostNotFound: String,

    // Host Overlay & Dialogs (TikTok process)
    val overlayTitle: String,
    val overlayFooterHint: String,
    val badgeFocus: String,
    val badgeHardcore: String,
    val badgeCooldown: String,
    val badgeCurfew: String,
    val badgeQuotaFull: String,
    val overlayBrowseButton: String,
    val overlayBrowseCaptionWithCooldown: (defaultMin: Int, cdText: String) -> String,
    val overlayBrowseCaptionNoCooldown: (defaultMin: Int) -> String,
    val overlayCooldownButton: (countdown: String) -> String,
    val overlayCooldownCaption: String,
    val overlayCurfewButton: (window: String) -> String,
    val overlayCurfewCaption: String,
    val overlayDailyMinButton: String,
    val overlayDailyMinCaption: (resetClock: String) -> String,
    val overlayDailySessButton: String,
    val overlayDailySessCaption: (used: Int, max: Int) -> String,
    val overlayStatIntercepted: (count: Int) -> String,
    val overlayStatBrowsedOf: (used: Int, max: Int) -> String,
    val overlayStatBrowsed: (used: Int) -> String,
    val toastCooldownWait: (left: String) -> String,
    val toastCurfewActive: (window: String) -> String,
    val toastDailyMinFull: String,
    val toastDailySessFull: String,
    val toastDialogFailed: String,
    val pickerTitle: String,
    val pickerSubtitle: (cooldownText: String?, remainingDailyMin: Int?) -> String,
    val pickerQuickChip: (minutes: Int) -> String,
    val pickerCustomChip: String,
    val pickerCustomUnit: String,
    val pickerCancel: String,
    val pickerStart: String,
    val pillFinalCountdown: (sec: Int) -> String,
    val pillLastMinute: (sec: Int) -> String,
    val pillBrowsing: (countdown: String) -> String,
    val earlyEndDialogTitle: String,
    val earlyEndDialogBodyWithCooldown: (cdText: String) -> String,
    val earlyEndDialogBodyNoCooldown: String,
    val earlyEndKeepBrowsing: String,
    val earlyEndLockNow: String,
    val toastBrowseStartWithCooldown: (granted: Int, cdText: String) -> String,
    val toastBrowseStartNoCooldown: (granted: Int) -> String,
    val toastBrowseEndedEarly: String,
    val toastBrowseRemainingMin: (minutes: Int) -> String,

    // OverlayMockCard chrome labels
    val mockTopFollowing: String,
    val mockTopForYou: String,
    val mockTopSearch: String,
    val mockNavHome: String,
    val mockNavFriends: String,
    val mockNavShop: String,
    val mockNavInbox: String,
    val mockNavProfile: String
) {
    fun formatDuration(minutes: Int): String = if (isEnglish) {
        when {
            minutes <= 0 -> "No cooldown"
            minutes % 60 == 0 -> "${minutes / 60}h"
            minutes > 60 -> "${minutes / 60}h ${minutes % 60}m"
            else -> "$minutes min"
        }
    } else {
        TimeFormatter.formatDurationZh(minutes)
    }

    fun resolveQuote(rawQuote: String): String {
        val trimmed = rawQuote.trim()
        return if (trimmed.isEmpty() || trimmed == ModuleConfig.DEFAULT_QUOTE) {
            defaultQuote
        } else {
            trimmed
        }
    }

    companion object {
        fun of(language: AppLanguage, systemLocale: Locale = Locale.getDefault()): AppStrings =
            if (language.resolveIsEnglish(systemLocale)) EN else ZH

        val ZH: AppStrings = AppStrings(
            isEnglish = false,
            topBarTitles = listOf("TikTok 自律", "自律规则", "统计与诊断"),
            navFocus = "专注",
            navRules = "规则",
            navInsights = "统计",

            languageTitle = "界面语言",
            languageSubtitle = "同时应用于本设置页与 TikTok 内遮罩（免重启热同步）",
            languageSystem = "跟随系统",
            languageZh = "简体中文",
            languageEn = "English",

            notDetected = "未检测到",
            moduleActiveTitle = { ver -> "模块已激活并注入 TikTok $ver" },
            moduleWaitingTitle = "等待 TikTok 注入心跳",
            moduleActiveSubtitle = "配置直读热同步（无需自启动权限），纯本地黑屏遮罩与静音",
            moduleWaitingSubtitle = { target -> "请在 LSPosed 勾选 TikTok（$target）并打开一次" },
            masterCardTitle = "首页信息流屏蔽",
            masterActiveDesc = "已开启纯黑保护，保留顶部搜索、私信、个人主页与单个视频",
            masterPausedDesc = "当前已暂停，TikTok 首页恢复原生推荐流",
            statePaused = "当前状态：已暂停",
            stateBrowsing = { cd -> "正在放风：剩余 $cd" },
            stateCooldown = { cd -> "冷静期锁定中：剩余 $cd" },
            stateCurfew = { w -> "夜间/专注宵禁中（$w）" },
            stateDailyQuotaExhausted = "今日放风配额已用完",
            stateHardcore = "永久屏蔽模式（已彻底关闭放风入口）",
            stateDefaultRule = { min, cd -> "默认放风 $min 分钟，结束后锁定 $cd" },
            stateDefaultRuleNoCooldown = { min -> "默认放风 $min 分钟，到点自动恢复遮罩" },
            endEarlyAction = "提前结束",
            todayOverviewTitle = "今日自律概览",
            streakChip = { d -> "连续 $d 天" },
            metricIntercepted = "拦截首页",
            metricSessions = "放风次数",
            metricBrowsed = "已刷时长",
            unitCount = "次",
            unitCountOf = { max -> "/ $max 次" },
            unitMin = "分钟",
            unitMinOf = { max -> "/ $max 分" },
            dailyLimitProgressHint = { maxMin, maxSess, reset ->
                "每日限额已开启：每天最多 $maxMin 分钟或 $maxSess 次（凌晨 $reset 重置）"
            },
            openHostButton = "打开 TikTok",
            editRulesButton = "调整自律规则",

            sectionBrowseCooldownTitle = "放风与冷静期",
            sectionBrowseCooldownSubtitle = "默认每次放风 15 分钟，结束后强制锁定 2 小时；放风按固定时间窗连续计时，切后台不暂停",
            togglePermanentBlockTitle = "永久屏蔽模式",
            togglePermanentBlockSubtitle = "默认关闭；开启后立刻覆盖放风并彻底移除「刷一会儿」入口",
            defaultDurationTitle = "弹窗默认选中时长",
            defaultDurationSubtitle = "TikTok 内放风弹窗固定提供 5 / 10 / 15 分钟与自定义",
            minutesLabel = { m -> "$m 分钟" },
            maxCustomDurationLabel = "单次自定义上限",
            cooldownAfterBrowseLabel = "结束后强制锁定（冷静期）",
            presetOff = "关闭",
            floatingPillTitle = "放风时悬浮倒计时微胶囊",
            pillModeLabel = { mode ->
                when (mode) {
                    FloatingPillMode.LAST_MINUTE -> "仅最后 1 分钟"
                    FloatingPillMode.ALWAYS -> "全程显示"
                    FloatingPillMode.OFF -> "不显示"
                }
            },
            pillModeSubtitle = { mode ->
                when (mode) {
                    FloatingPillMode.LAST_MINUTE -> "平时完全无遮挡，最后 60 秒浮现极小倒计时"
                    FloatingPillMode.ALWAYS -> "放风期间始终在右上角显示剩余时间，点击可提前结束"
                    FloatingPillMode.OFF -> "放风期间画面零悬浮，到点自动恢复黑屏"
                }
            },
            toggleRemindTitle = "剩余时间提醒",
            toggleRemindSubtitle = "剩余 10 / 5 / 2 分钟温和 Toast 提示",

            sectionDailyLimitTitle = "每日总配额上限（可选）",
            sectionDailyLimitSubtitle = "默认关闭，需要更强约束时手动开启并调节",
            toggleDailyLimitTitle = "启用每日总配额上限",
            toggleDailyLimitSubtitle = "达到当日时长或次数上限后锁定放风至次日重置",
            dailyMaxMinutesLabel = "每日累计时长上限",
            dailyMaxSessionsLabel = "每日最多放风次数",
            sessionsCountLabel = { c -> "$c 次" },
            dailyResetHourLabel = "每日重置时刻",

            sectionCurfewTitle = "夜间 / 专注宵禁（可选）",
            sectionCurfewSubtitle = "默认关闭，开启后在设定时段内禁止放风",
            toggleCurfewTitle = "启用时段宵禁",
            toggleCurfewSubtitle = "宵禁期间仅保留搜索、收件箱与个人主页，隐藏放风入口",
            curfewStartBtn = { c -> "开始 $c" },
            curfewEndBtn = { c -> "结束 $c" },
            curfewWindowHint = "支持跨午夜时段（如 23:00 - 07:00）与白天专注时段（如 09:00 - 12:00）",
            curfewDialogStartTitle = "设置宵禁开始时间",
            curfewDialogEndTitle = "设置宵禁结束时间",
            hourLabel = { h -> "小时：$h" },
            minuteLabel = { m -> "分钟：${String.format(Locale.US, "%02d", m)}" },

            sectionBottomBarTitle = "底部导航栏精简（可选）",
            sectionBottomBarSubtitle = "默认全部关闭；按需隐藏多余入口，永远保留首页与个人主页",
            toggleHideFriendsTitle = "隐藏「朋友 / Friends」入口",
            toggleHideFriendsSubtitle = "移除底栏朋友标签，若当前位于该页将自动切回首页",
            toggleHideShopTitle = "隐藏「商城 / Shop」入口",
            toggleHideShopSubtitle = "移除底栏商城购物入口，减少电商推荐干扰",
            toggleHidePublishTitle = "隐藏「+」发布按钮",
            toggleHidePublishSubtitle = "移除底栏中间拍摄发布按钮，保持界面纯粹",
            toggleHideInboxTitle = "隐藏「收件箱 / Inbox」入口",
            toggleHideInboxSubtitle = "隐藏底栏消息入口，若当前位于该页将自动切回首页",

            sectionOverlayTitle = "屏蔽范围、外观与静音",
            sectionOverlaySubtitle = "纯黑 AMOLED 遮罩屏蔽 For You、Friends、Shop、LIVE、STEM 与 Explore",
            toggleAllowFollowTitle = "放行「关注 / Following」频道",
            toggleAllowFollowSubtitle = "默认关闭；开启后仅放行已关注作者的时间线，热切换即刻生效",
            toggleMuteTitle = "静音首页自动播放视频与直播",
            toggleMuteSubtitle = "底层播放器与 AudioTrack 多层门控静音，进入单个视频或私信立即恢复出声",
            toggleShowHintTitle = "在遮罩上显示提示语",
            toggleShowHintSubtitle = "默认关闭；开启后显示自定义自律语录与底部引导文字",
            customQuoteLabel = "自定义自律提示语",
            applyAction = "应用",
            toggleShowQuotaTitle = "在遮罩上显示今日统计摘要",
            toggleShowQuotaSubtitle = "低压展示今日已拦截次数与已刷时长",
            defaultQuote = ModuleConfig.DEFAULT_QUOTE,

            sectionWeeklyTrendTitle = "近 7 天放风时长趋势",
            sectionWeeklyTrendSubtitle = { i, m -> "本周累计拦截 $i 次，共放风 $m 分钟（纯本地数据）" },
            todayShort = "今天",
            sectionRecentSessionsTitle = "最近放风记录",
            sectionRecentSessionsSubtitle = "提前结束放风会高亮标记，记录每一次克制",
            noRecentSessions = "暂无放风记录，保持专注中。",
            sessionDetail = { p, a -> "计划 $p 分钟，实际 $a 分钟" },
            endedEarlyTag = "提前结束",
            sectionAppEntryTitle = "应用设置与诊断",
            sectionAppEntrySubtitle = "支持从 LSPosed 管理器内直接打开本 Material 3 设置页",
            toggleHideLauncherTitle = "隐藏桌面应用图标",
            toggleHideLauncherSubtitle = "开启后仅从 LSPosed 管理器进入设置页，桌面更清爽",
            logPolicyTitle = "日志输出策略",
            logModeLabel = { mode ->
                when (mode) {
                    LogMode.OFF -> "关闭日志"
                    LogMode.ERRORS_ONLY -> "仅错误"
                    LogMode.VERBOSE -> "完整诊断"
                }
            },
            logModeSubtitle = { mode ->
                when (mode) {
                    LogMode.OFF -> "全部静默，不向 logcat 与 LSPosed 输出任何日志"
                    LogMode.ERRORS_ONLY -> "默认模式，仅记录异常错误（内置单进程上限，避免日志刷屏）"
                    LogMode.VERBOSE -> "输出 Hook、配置同步、静音与视图诊断日志，用于排障与新版适配"
                }
            },
            logMaxEntriesTitle = "单进程最大输出条数",
            logMaxEntriesSubtitle = "达到上限后自动静默，切换模式或重启 TikTok 后重置计数",
            logMaxEntriesLabel = { count -> if (count <= 0) "不限" else "$count 条" },
            diagnosticCmdHint = "排障命令：adb logcat -s TikTokFocus",
            infoModuleVersion = "模块版本",
            infoConfigSyncVersion = "配置热同步版本",
            infoHostVersion = "本机 TikTok 版本",
            clearStatsButton = "清空本地统计记录",
            clearStatsDialogTitle = "清空本地统计？",
            clearStatsDialogBody = "仅清空历史拦截与放风时长图表数据，不影响你的配置开关和正在进行的冷静期。",
            clearStatsConfirm = "确认清空",
            confirmAction = "确定",
            cancelAction = "取消",

            toastEarlyEndFromApp = "已提前结束放风，切回 TikTok 即刻恢复黑屏",
            toastLauncherHidden = "已隐藏桌面图标，可从 LSPosed 管理器进入设置",
            toastLauncherRestored = "已恢复桌面图标",
            toastStatsCleared = "已清空本地统计记录",
            toastHostNotFound = "未找到已安装的 TikTok 客户端",

            overlayTitle = "首页信息流已屏蔽",
            overlayFooterHint = "顶部搜索、收件箱、个人主页与单个视频照常可用",
            badgeFocus = "专注模式",
            badgeHardcore = "永久屏蔽",
            badgeCooldown = "冷静期锁定",
            badgeCurfew = "宵禁时段",
            badgeQuotaFull = "今日配额已满",
            overlayBrowseButton = "刷一会儿",
            overlayBrowseCaptionWithCooldown = { min, cd -> "默认 $min 分钟，结束后锁定 $cd" },
            overlayBrowseCaptionNoCooldown = { min -> "默认 $min 分钟，到点自动恢复黑屏" },
            overlayCooldownButton = { cd -> "冷静期 $cd" },
            overlayCooldownCaption = "冷静期结束后可再次申请放风",
            overlayCurfewButton = { w -> "宵禁中（$w）" },
            overlayCurfewCaption = "当前处于夜间/专注宵禁时段，暂不开放放风",
            overlayDailyMinButton = "今日时长配额已用完",
            overlayDailyMinCaption = { reset -> "次日 $reset 自动重置配额" },
            overlayDailySessButton = "今日放风次数已达上限",
            overlayDailySessCaption = { u, m -> "今日已放风 $u / $m 次" },
            overlayStatIntercepted = { c -> "今日已拦截 $c 次" },
            overlayStatBrowsedOf = { u, m -> "今日已刷 $u / $m 分钟" },
            overlayStatBrowsed = { u -> "今日已刷 $u 分钟" },
            toastCooldownWait = { left -> "冷静期还剩 $left，先专注一会儿吧" },
            toastCurfewActive = { w -> "当前处于宵禁时段（$w）" },
            toastDailyMinFull = "今日放风总时长已达上限",
            toastDailySessFull = "今日放风次数已达上限",
            toastDialogFailed = "无法弹出窗口，请重试",
            pickerTitle = "想刷多久？",
            pickerSubtitle = { cd, rem ->
                buildString {
                    append("到点自动恢复黑屏（切后台连续计时）")
                    if (cd != null) append("，结束后强制锁定 $cd")
                    if (rem != null) append("\n今日剩余额度：$rem 分钟")
                }
            },
            pickerQuickChip = { m -> "${m}分" },
            pickerCustomChip = "自定义",
            pickerCustomUnit = "分钟",
            pickerCancel = "暂不刷",
            pickerStart = "开始放风",
            pillFinalCountdown = { s -> "即将锁定 ${s}s" },
            pillLastMinute = { s -> "剩 ${s}s" },
            pillBrowsing = { cd -> "放风 $cd" },
            earlyEndDialogTitle = "提前结束本次放风？",
            earlyEndDialogBodyWithCooldown = { cd -> "确认后立刻恢复纯黑屏蔽，并进入 $cd 冷静期。" },
            earlyEndDialogBodyNoCooldown = "确认后立刻恢复纯黑屏蔽。",
            earlyEndKeepBrowsing = "继续刷",
            earlyEndLockNow = "立即锁屏",
            toastBrowseStartWithCooldown = { g, cd -> "开始放风 $g 分钟，结束后锁定 $cd" },
            toastBrowseStartNoCooldown = { g -> "开始放风 $g 分钟" },
            toastBrowseEndedEarly = "已提前结束放风并恢复屏蔽",
            toastBrowseRemainingMin = { m -> "TikTok 放风剩余 $m 分钟" },

            mockTopFollowing = "关注",
            mockTopForYou = "推荐",
            mockTopSearch = "搜索",
            mockNavHome = "首页",
            mockNavFriends = "朋友",
            mockNavShop = "商城",
            mockNavInbox = "收件箱",
            mockNavProfile = "我"
        )

        val EN: AppStrings = AppStrings(
            isEnglish = true,
            topBarTitles = listOf("TikTokFocus", "Rules", "Insights"),
            navFocus = "Focus",
            navRules = "Rules",
            navInsights = "Insights",

            languageTitle = "Language",
            languageSubtitle = "Applies to both this app and the TikTok shield instantly",
            languageSystem = "System",
            languageZh = "简体中文",
            languageEn = "English",

            notDetected = "Not detected",
            moduleActiveTitle = { ver -> "Active in TikTok $ver" },
            moduleWaitingTitle = "Waiting for TikTok hook",
            moduleActiveSubtitle = "Settings sync live without autostart permission; local AMOLED shield & mute only",
            moduleWaitingSubtitle = { target -> "Enable TikTok ($target) in LSPosed and open it once" },
            masterCardTitle = "Block Home Feeds",
            masterActiveDesc = "Pure-black shield active; Search, Inbox, Profile & single videos stay usable",
            masterPausedDesc = "Paused, native TikTok home feed restored",
            statePaused = "Status: Paused",
            stateBrowsing = { cd -> "Break active: $cd left" },
            stateCooldown = { cd -> "Cooldown lock: $cd left" },
            stateCurfew = { w -> "Curfew active ($w)" },
            stateDailyQuotaExhausted = "Daily browse quota reached",
            stateHardcore = "Permanent block mode (breaks disabled)",
            stateDefaultRule = { min, cd -> "Default $min min break, then $cd lock" },
            stateDefaultRuleNoCooldown = { min -> "Default $min min break, auto-lock when done" },
            endEarlyAction = "End now",
            todayOverviewTitle = "Today's Overview",
            streakChip = { d -> if (d == 1) "1-day streak" else "$d-day streak" },
            metricIntercepted = "Blocked",
            metricSessions = "Breaks",
            metricBrowsed = "Browsed",
            unitCount = "x",
            unitCountOf = { max -> "/ $max" },
            unitMin = "min",
            unitMinOf = { max -> "/ ${max}m" },
            dailyLimitProgressHint = { maxMin, maxSess, reset ->
                "Daily cap: up to $maxMin min or $maxSess breaks (resets at $reset)"
            },
            openHostButton = "Open TikTok",
            editRulesButton = "Edit Rules",

            sectionBrowseCooldownTitle = "Timed Breaks & Cooldown",
            sectionBrowseCooldownSubtitle = "Default 15 min break then 2h lock; fixed continuous timer (does not pause in background)",
            togglePermanentBlockTitle = "Permanent block mode",
            togglePermanentBlockSubtitle = "Off by default; immediately locks active breaks and removes the Take a Break button",
            defaultDurationTitle = "Default break duration",
            defaultDurationSubtitle = "In-app picker offers 5 / 10 / 15 min and custom duration",
            minutesLabel = { m -> "$m min" },
            maxCustomDurationLabel = "Max custom session",
            cooldownAfterBrowseLabel = "Mandatory lock (cooldown)",
            presetOff = "Off",
            floatingPillTitle = "Floating countdown pill",
            pillModeLabel = { mode ->
                when (mode) {
                    FloatingPillMode.LAST_MINUTE -> "Last 1 min"
                    FloatingPillMode.ALWAYS -> "Always"
                    FloatingPillMode.OFF -> "Hidden"
                }
            },
            pillModeSubtitle = { mode ->
                when (mode) {
                    FloatingPillMode.LAST_MINUTE -> "Unobstructed browsing until the final 60 seconds"
                    FloatingPillMode.ALWAYS -> "Always show remaining time in top-right; tap to lock early"
                    FloatingPillMode.OFF -> "Zero overlay while browsing; auto-locks when time expires"
                }
            },
            toggleRemindTitle = "Milestone reminders",
            toggleRemindSubtitle = "Gentle toast reminders at 10 / 5 / 2 min remaining",

            sectionDailyLimitTitle = "Daily Quota Cap (Optional)",
            sectionDailyLimitSubtitle = "Off by default; enable for stricter daily limits",
            toggleDailyLimitTitle = "Enable daily quota cap",
            toggleDailyLimitSubtitle = "Locks breaks until next reset once limit is reached",
            dailyMaxMinutesLabel = "Daily total minutes cap",
            dailyMaxSessionsLabel = "Daily max breaks",
            sessionsCountLabel = { c -> "$c" },
            dailyResetHourLabel = "Daily reset time",

            sectionCurfewTitle = "Night / Focus Curfew (Optional)",
            sectionCurfewSubtitle = "Off by default; disables breaks during scheduled hours",
            toggleCurfewTitle = "Enable scheduled curfew",
            toggleCurfewSubtitle = "Keeps Search, Inbox & Profile usable while hiding break access",
            curfewStartBtn = { c -> "Start $c" },
            curfewEndBtn = { c -> "End $c" },
            curfewWindowHint = "Supports overnight windows (e.g. 23:00 - 07:00) or daytime focus blocks",
            curfewDialogStartTitle = "Curfew start time",
            curfewDialogEndTitle = "Curfew end time",
            hourLabel = { h -> "Hour: $h" },
            minuteLabel = { m -> "Minute: ${String.format(Locale.US, "%02d", m)}" },

            sectionBottomBarTitle = "Bottom Bar Cleanup (Optional)",
            sectionBottomBarSubtitle = "All off by default; hide extra tabs while always keeping Home and Profile",
            toggleHideFriendsTitle = "Hide Friends tab",
            toggleHideFriendsSubtitle = "Removes Friends from the bottom bar and switches back to Home if selected",
            toggleHideShopTitle = "Hide Shop tab",
            toggleHideShopSubtitle = "Removes Shop from the bottom bar to cut storefront distractions",
            toggleHidePublishTitle = "Hide + Create button",
            toggleHidePublishSubtitle = "Removes the center upload button from the bottom bar",
            toggleHideInboxTitle = "Hide Inbox tab",
            toggleHideInboxSubtitle = "Removes Inbox from the bottom bar and returns to Home if selected",

            sectionOverlayTitle = "Shield Scope, Look & Audio",
            sectionOverlaySubtitle = "Pure-black AMOLED shield for For You, Friends, Shop, LIVE, STEM & Explore",
            toggleAllowFollowTitle = "Allow Following feed",
            toggleAllowFollowSubtitle = "Off by default; lets you browse accounts you follow with live hot-toggle",
            toggleMuteTitle = "Mute home auto-playing videos & LIVE",
            toggleMuteSubtitle = "Focus-gated player and AudioTrack mute; single videos and Inbox restore audio immediately",
            toggleShowHintTitle = "Show reminder text on shield",
            toggleShowHintSubtitle = "Off by default; shows custom prompt and footer tip when enabled",
            customQuoteLabel = "Custom focus prompt",
            applyAction = "Apply",
            toggleShowQuotaTitle = "Show today's stats on shield",
            toggleShowQuotaSubtitle = "Subtle badge showing blocked count and browsed minutes",
            defaultQuote = "What did you open TikTok to search for?",

            sectionWeeklyTrendTitle = "7-Day Browse Trend",
            sectionWeeklyTrendSubtitle = { i, m -> "$i feeds blocked, $m min browsed this week (local only)" },
            todayShort = "Today",
            sectionRecentSessionsTitle = "Recent Breaks",
            sectionRecentSessionsSubtitle = "Early stops are highlighted to reward self-control",
            noRecentSessions = "No breaks taken yet. Stay focused!",
            sessionDetail = { p, a -> "Planned $p min, actual $a min" },
            endedEarlyTag = "Ended early",
            sectionAppEntryTitle = "App Settings & Diagnostics",
            sectionAppEntrySubtitle = "Accessible directly from LSPosed Manager",
            toggleHideLauncherTitle = "Hide launcher icon",
            toggleHideLauncherSubtitle = "Access settings via LSPosed Manager only",
            logPolicyTitle = "Logging policy",
            logModeLabel = { mode ->
                when (mode) {
                    LogMode.OFF -> "Off"
                    LogMode.ERRORS_ONLY -> "Errors only"
                    LogMode.VERBOSE -> "Verbose"
                }
            },
            logModeSubtitle = { mode ->
                when (mode) {
                    LogMode.OFF -> "Silent — suppresses all logcat and LSPosed log output"
                    LogMode.ERRORS_ONLY -> "Default — logs errors only with a built-in per-process cap"
                    LogMode.VERBOSE -> "Logs hooks, config sync, mute, and view diagnostics for debugging"
                }
            },
            logMaxEntriesTitle = "Max entries per process",
            logMaxEntriesSubtitle = "Auto-silences once reached; resets when switching mode or restarting TikTok",
            logMaxEntriesLabel = { count -> if (count <= 0) "Unlimited" else "$count" },
            diagnosticCmdHint = "Command: adb logcat -s TikTokFocus",
            infoModuleVersion = "Module version",
            infoConfigSyncVersion = "Sync version",
            infoHostVersion = "Installed TikTok",
            clearStatsButton = "Clear local stats",
            clearStatsDialogTitle = "Clear local stats?",
            clearStatsDialogBody = "Clears local charts and history only. Settings and active cooldowns stay intact.",
            clearStatsConfirm = "Clear",
            confirmAction = "OK",
            cancelAction = "Cancel",

            toastEarlyEndFromApp = "Break ended early. Returning to TikTok locks immediately.",
            toastLauncherHidden = "Launcher icon hidden. Open settings from LSPosed Manager.",
            toastLauncherRestored = "Launcher icon restored",
            toastStatsCleared = "Local stats cleared",
            toastHostNotFound = "TikTok app not installed",

            overlayTitle = "Home Feed Blocked",
            overlayFooterHint = "Search, Inbox, Profile, and single videos remain available",
            badgeFocus = "Focus Mode",
            badgeHardcore = "Permanent Block",
            badgeCooldown = "Cooldown Lock",
            badgeCurfew = "Curfew Active",
            badgeQuotaFull = "Daily Limit Reached",
            overlayBrowseButton = "Take a Break",
            overlayBrowseCaptionWithCooldown = { min, cd -> "Default $min min, then $cd lock" },
            overlayBrowseCaptionNoCooldown = { min -> "Default $min min, auto-lock when done" },
            overlayCooldownButton = { cd -> "Cooldown $cd" },
            overlayCooldownCaption = "Available again once cooldown ends",
            overlayCurfewButton = { w -> "Curfew ($w)" },
            overlayCurfewCaption = "Breaks are disabled during your scheduled curfew",
            overlayDailyMinButton = "Daily time limit reached",
            overlayDailyMinCaption = { reset -> "Resets tomorrow at $reset" },
            overlayDailySessButton = "Daily break count reached",
            overlayDailySessCaption = { u, m -> "Used $u / $m breaks today" },
            overlayStatIntercepted = { c -> "$c blocked today" },
            overlayStatBrowsedOf = { u, m -> "${u}/${m}m browsed" },
            overlayStatBrowsed = { u -> "${u}m browsed today" },
            toastCooldownWait = { left -> "Cooldown active ($left left). Stay focused!" },
            toastCurfewActive = { w -> "Curfew active ($w)" },
            toastDailyMinFull = "Daily browse time limit reached",
            toastDailySessFull = "Daily break count limit reached",
            toastDialogFailed = "Unable to show dialog, please retry",
            pickerTitle = "Browse for how long?",
            pickerSubtitle = { cd, rem ->
                buildString {
                    append("Auto-locks when time expires (fixed window, continues in background)")
                    if (cd != null) append(", followed by $cd lock")
                    if (rem != null) append("\nRemaining today: $rem min")
                }
            },
            pickerQuickChip = { m -> "${m}m" },
            pickerCustomChip = "Custom",
            pickerCustomUnit = "min",
            pickerCancel = "Cancel",
            pickerStart = "Start",
            pillFinalCountdown = { s -> "Locking ${s}s" },
            pillLastMinute = { s -> "${s}s left" },
            pillBrowsing = { cd -> "Break $cd" },
            earlyEndDialogTitle = "End break early?",
            earlyEndDialogBodyWithCooldown = { cd -> "Locks the home feed immediately, starting a $cd cooldown." },
            earlyEndDialogBodyNoCooldown = "Locks the home feed immediately.",
            earlyEndKeepBrowsing = "Keep browsing",
            earlyEndLockNow = "Lock now",
            toastBrowseStartWithCooldown = { g, cd -> "$g min break started ($cd lock after)" },
            toastBrowseStartNoCooldown = { g -> "$g min break started" },
            toastBrowseEndedEarly = "Break ended early, home feed locked",
            toastBrowseRemainingMin = { m -> "$m min left in TikTok break" },

            mockTopFollowing = "Following",
            mockTopForYou = "For You",
            mockTopSearch = "Search",
            mockNavHome = "Home",
            mockNavFriends = "Friends",
            mockNavShop = "Shop",
            mockNavInbox = "Inbox",
            mockNavProfile = "Profile"
        )
    }
}
