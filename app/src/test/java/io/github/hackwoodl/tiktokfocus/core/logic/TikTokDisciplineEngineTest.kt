package io.github.hackwoodl.tiktokfocus.core.logic

import io.github.hackwoodl.tiktokfocus.core.i18n.AppStrings
import io.github.hackwoodl.tiktokfocus.core.model.AppLanguage
import io.github.hackwoodl.tiktokfocus.core.model.BlockReason
import io.github.hackwoodl.tiktokfocus.core.model.DailyUsageRecord
import io.github.hackwoodl.tiktokfocus.core.model.FloatingPillMode
import io.github.hackwoodl.tiktokfocus.core.model.GateDecision
import io.github.hackwoodl.tiktokfocus.core.model.ModuleConfig
import io.github.hackwoodl.tiktokfocus.core.model.TimerSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

class TikTokDisciplineEngineTest {

    private val defaultConfig = ModuleConfig()

    @Test
    fun defaultsMatchFinalizedRequirements() {
        assertEquals(listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill"), ModuleConfig.TARGET_PACKAGES)
        assertEquals("io.github.hackwoodl.tiktokfocus.config", ModuleConfig.PROVIDER_AUTHORITY)
        assertEquals(15, defaultConfig.defaultSessionMinutes)
        assertEquals(30, defaultConfig.maxSessionMinutes)
        assertEquals(120, defaultConfig.cooldownMinutes)
        assertTrue(defaultConfig.masterEnabled)
        assertFalse(defaultConfig.allowFollowTab)
        assertTrue(defaultConfig.mutePlayer)
        assertFalse(defaultConfig.showHint)
        assertFalse(defaultConfig.hideFriendsTab)
        assertFalse(defaultConfig.hideShopTab)
        assertFalse(defaultConfig.hidePublishButton)
        assertFalse(defaultConfig.hideInboxTab)
        assertFalse(defaultConfig.permanentBlockMode)
        assertEquals(FloatingPillMode.LAST_MINUTE, defaultConfig.floatingPillMode)
        assertEquals(AppLanguage.SYSTEM, defaultConfig.language)
        assertFalse(defaultConfig.dailyLimitEnabled)
        assertFalse(defaultConfig.curfewEnabled)
        assertEquals(listOf(5, 10, 15), ModuleConfig.QUICK_DURATIONS_MIN)
    }

    @Test
    fun startSessionGrants15MinAnd2HourCooldownByDefault() {
        val nowWall = 1_700_000_000_000L
        val nowMono = 500_000L
        val today = DailyUsageRecord("2026-11-30")

        val (snap, granted) = DisciplineEngine.startSession(defaultConfig, 15, today, nowWall, nowMono)
        assertEquals(15, granted)
        assertEquals(nowWall + 15 * 60_000L, snap.browseUntilWallMs)
        assertEquals(nowWall + 135 * 60_000L, snap.cooldownUntilWallMs)

        val during = DisciplineEngine.evaluateGate(
            defaultConfig, snap, today,
            nowWallMs = nowWall + 5 * 60_000L,
            nowElapsedMs = nowMono + 5 * 60_000L,
            minuteOfDay = 12 * 60
        )
        assertTrue(during is GateDecision.Allow)
        assertEquals(10 * 60_000L, (during as GateDecision.Allow).browseRemainingMs)

        val inCooldown = DisciplineEngine.evaluateGate(
            defaultConfig, snap, today,
            nowWallMs = nowWall + 15 * 60_000L + 1000L,
            nowElapsedMs = nowMono + 15 * 60_000L + 1000L,
            minuteOfDay = 12 * 60 + 15
        )
        assertTrue(inCooldown is GateDecision.Block)
        assertEquals(BlockReason.COOLDOWN, (inCooldown as GateDecision.Block).reason)
    }

    @Test
    fun dualClockDefendsAgainstWallClockTamperingAndSurvivesReboot() {
        val nowWall = 1_700_000_000_000L
        val nowMono = 1_000_000L
        val today = DailyUsageRecord("2026-11-30")
        val (snap, _) = DisciplineEngine.startSession(defaultConfig, 15, today, nowWall, nowMono)

        val browseLeftTampered = DisciplineEngine.browseRemainingMs(
            snap,
            nowWallMs = nowWall - 3_600_000L,
            nowElapsedMs = nowMono + 14 * 60_000L
        )
        assertEquals(60_000L, browseLeftTampered)

        val cdLeftTampered = DisciplineEngine.cooldownRemainingMs(
            snap,
            nowWallMs = nowWall + 3 * 3_600_000L,
            nowElapsedMs = nowMono + 20 * 60_000L
        )
        assertEquals(115 * 60_000L, cdLeftTampered)

        val cdAfterReboot = DisciplineEngine.cooldownRemainingMs(
            snap,
            nowWallMs = nowWall + 35 * 60_000L,
            nowElapsedMs = 30_000L
        )
        assertEquals(100 * 60_000L, cdAfterReboot)
    }

    @Test
    fun earlyEndAndAnchoredEarlyEndLockImmediatelyAndPreserveCooldown() {
        val t0Wall = 1_700_000_000_000L
        val t0Mono = 500_000L
        val today = DailyUsageRecord("2026-11-30")
        val (snap, _) = DisciplineEngine.startSession(defaultConfig, 15, today, t0Wall, t0Mono)

        // Ending within 10s records 0 actual minutes
        val quick = DisciplineEngine.settleSession(
            defaultConfig, snap, t0Wall + 10_000L, t0Mono + 10_000L, endedEarly = true
        )
        assertEquals(0, quick.actualMinutes)

        // Ending from Settings at +3m, returning to TikTok at +25m
        val reqWall = t0Wall + 3 * 60_000L
        val lateWall = t0Wall + 25 * 60_000L
        val lateMono = t0Mono + 25 * 60_000L
        val (anchorWall, anchorMono) = DisciplineEngine.anchorEarlyEndTime(snap, reqWall, lateWall, lateMono)
        assertEquals(reqWall, anchorWall)
        assertEquals(t0Mono + 3 * 60_000L, anchorMono)

        val settlement = DisciplineEngine.settleSession(defaultConfig, snap, anchorWall, anchorMono, endedEarly = true)
        assertTrue(settlement.endedEarly)
        assertEquals(3, settlement.actualMinutes)
        assertEquals(98 * 60_000L, DisciplineEngine.cooldownRemainingMs(settlement.updatedSnapshot, lateWall, lateMono))
    }

    @Test
    fun permanentBlockModeOverridesActiveBreakImmediately() {
        assertFalse(defaultConfig.permanentBlockMode)
        val nowWall = 1_700_000_000_000L
        val nowMono = 500_000L
        val today = DailyUsageRecord("2026-11-30")
        val (activeSnap, _) = DisciplineEngine.startSession(defaultConfig, 15, today, nowWall, nowMono)

        val permCfg = defaultConfig.copy(timerEnabled = false)
        assertTrue(permCfg.permanentBlockMode)
        val decision = DisciplineEngine.evaluateGate(
            permCfg, activeSnap, today,
            nowWallMs = nowWall + 2 * 60_000L,
            nowElapsedMs = nowMono + 2 * 60_000L,
            minuteOfDay = 12 * 60
        ) as GateDecision.Block
        assertEquals(BlockReason.TIMER_DISABLED, decision.reason)
        assertFalse(decision.canStartBrowse)

        // Settling upon enabling permanent block guarantees turning it off later enters cooldown, not residual break
        val settlement = DisciplineEngine.settleSession(
            permCfg, activeSnap,
            nowWallMs = nowWall + 2 * 60_000L,
            nowElapsedMs = nowMono + 2 * 60_000L,
            endedEarly = true
        )
        val afterOff = DisciplineEngine.evaluateGate(
            defaultConfig, settlement.updatedSnapshot, today,
            nowWallMs = nowWall + 3 * 60_000L,
            nowElapsedMs = nowMono + 3 * 60_000L,
            minuteOfDay = 12 * 60
        ) as GateDecision.Block
        assertEquals(BlockReason.COOLDOWN, afterOff.reason)
    }

    @Test
    fun curfewDailyQuotaDayResetAndStreakWorkCorrectly() {
        val overnightCfg = defaultConfig.copy(curfewEnabled = true, curfewStartMinute = 23 * 60, curfewEndMinute = 7 * 60)
        val hit = DisciplineEngine.evaluateGate(
            overnightCfg, TimerSnapshot(), DailyUsageRecord("2026-11-30"),
            nowWallMs = 1_700_000_000_000L, nowElapsedMs = 1000L, minuteOfDay = 1 * 60
        ) as GateDecision.Block
        assertEquals(BlockReason.CURFEW, hit.reason)

        assertTrue(DisciplineEngine.isInCurfew(10 * 60, 9 * 60, 12 * 60))
        assertFalse(DisciplineEngine.isInCurfew(12 * 60, 9 * 60, 12 * 60))
        assertFalse(DisciplineEngine.isInCurfew(10 * 60, 10 * 60, 10 * 60))

        val limitCfg = defaultConfig.copy(dailyLimitEnabled = true, dailyMaxMinutes = 25, dailyMaxSessions = 2)
        val sessFull = DisciplineEngine.evaluateGate(
            limitCfg, TimerSnapshot(), DailyUsageRecord("2026-11-30", sessionsCount = 2, browsedMinutes = 20),
            1000L, 1000L, 12 * 60
        ) as GateDecision.Block
        assertEquals(BlockReason.DAILY_SESSIONS_EXCEEDED, sessFull.reason)

        val minFull = DisciplineEngine.evaluateGate(
            limitCfg, TimerSnapshot(), DailyUsageRecord("2026-11-30", sessionsCount = 1, browsedMinutes = 25),
            1000L, 1000L, 12 * 60
        ) as GateDecision.Block
        assertEquals(BlockReason.DAILY_MINUTES_EXCEEDED, minFull.reason)

        val partial = DisciplineEngine.evaluateGate(
            limitCfg, TimerSnapshot(), DailyUsageRecord("2026-11-30", sessionsCount = 1, browsedMinutes = 18),
            1000L, 1000L, 12 * 60
        ) as GateDecision.Block
        assertEquals(BlockReason.READY_TO_BROWSE, partial.reason)
        assertEquals(7, partial.allowedMaxMinutes)

        val tz = TimeZone.getTimeZone("Asia/Shanghai")
        val cal = Calendar.getInstance(tz).apply {
            set(2026, Calendar.NOVEMBER, 30, 2, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }
        assertEquals("2026-11-29", DisciplineEngine.computeDayKey(cal.timeInMillis, 4, tz))

        val records = listOf(
            DailyUsageRecord("2026-11-30", interceptedCount = 3),
            DailyUsageRecord("2026-11-29"),
            DailyUsageRecord("2026-11-28")
        )
        assertEquals(1, DisciplineEngine.computeStreakDays(records, defaultConfig))
    }

    @Test
    fun feedMatcherCoversAllTikTok4793FeedsAndProtectsNonFeedPages() {
        // Exact main host Activity check (must reject unrelated *MainActivity classes in TikTok 47.9.3!)
        assertTrue(TikTokFeedMatcher.isMainHostActivityName("com.ss.android.ugc.aweme.main.MainActivity"))
        assertTrue(TikTokFeedMatcher.isMainHostActivityName("com.ss.android.ugc.aweme.homepage.msadapt.DoubleFragmentMainActivity"))
        assertFalse(TikTokFeedMatcher.isMainHostActivityName("com.ss.android.ugc.aweme.detail.ui.DetailActivity"))
        assertFalse(TikTokFeedMatcher.isMainHostActivityName("com.ss.android.ugc.aweme.kids.homepage.ui.KidsMainActivity"))
        assertFalse(TikTokFeedMatcher.isMainHostActivityName("com.ss.android.ugc.profile.business.ur.aigc.ProfileAigcMainActivity"))
        assertFalse(TikTokFeedMatcher.isMainHostActivityName("com.ss.android.ugc.aweme.live.LivePlayActivity"))
        assertFalse(TikTokFeedMatcher.isMainHostActivityName("com.ss.android.ugc.aweme.ecommerce.search.page.EcSearchActivity"))

        // Outer shell containers & sheets must be NonFeed (never overlaid directly, never unmute background feed)
        assertEquals(TikTokFeedMatcher.MatchResult.NonFeed, TikTokFeedMatcher.classify("com.ss.android.ugc.aweme.main.MainFragment"))
        assertEquals(TikTokFeedMatcher.MatchResult.NonFeed, TikTokFeedMatcher.classify("com.ss.android.ugc.aweme.main.MainPageFragment"))
        assertEquals(TikTokFeedMatcher.MatchResult.NonFeed, TikTokFeedMatcher.classify("com.ss.android.ugc.aweme.main.MainRootFragment"))
        assertEquals(TikTokFeedMatcher.MatchResult.NonFeed, TikTokFeedMatcher.classify("com.ss.android.ugc.aweme.ui.FriendsTabContainerFragment"))
        assertEquals(TikTokFeedMatcher.MatchResult.NonFeed, TikTokFeedMatcher.classify("com.ss.android.ugc.aweme.explore.topic.ExploreRecommendTopicBottomSheetFragment"))
        assertEquals(TikTokFeedMatcher.MatchResult.NonFeed, TikTokFeedMatcher.classify("com.ss.android.ugc.aweme.explore.topic.ExploreTopicManagementFragment"))
        assertEquals(TikTokFeedMatcher.MatchResult.NonFeed, TikTokFeedMatcher.classify("com.ss.android.ugc.aweme.explore.common.ExplorePreviewFragment"))

        // DEX-verified passive home feeds in TikTok v47.9.3
        assertEquals(
            TikTokFeedMatcher.MatchResult.Feed("feed_for_you", "For You", isFollowFeed = false),
            TikTokFeedMatcher.classify("com.ss.android.ugc.aweme.feed.ui.FeedRecommendFragment")
        )
        assertEquals(
            TikTokFeedMatcher.MatchResult.Feed("feed_following", "Following", isFollowFeed = true),
            TikTokFeedMatcher.classify("com.ss.android.ugc.aweme.feed.ui.FeedFollowFragment")
        )
        assertEquals(
            TikTokFeedMatcher.MatchResult.Feed("feed_friends", "Friends"),
            TikTokFeedMatcher.classify("com.ss.android.ugc.aweme.friendstab.ui.SocialFriendsFeedFragment")
        )
        assertEquals(
            TikTokFeedMatcher.MatchResult.Feed("feed_shop", "Shop"),
            TikTokFeedMatcher.classify("com.ss.android.ugc.aweme.ecommerce.mall.ShopMallMixFragment")
        )
        assertEquals(
            TikTokFeedMatcher.MatchResult.Feed("feed_live", "LIVE"),
            TikTokFeedMatcher.classify("com.ss.android.ugc.aweme.toptab.ui.LiveDualFeedFragment")
        )
        assertEquals(
            TikTokFeedMatcher.MatchResult.Feed("feed_live", "LIVE"),
            TikTokFeedMatcher.classify("com.ss.android.ugc.aweme.toptab.ui.LiveSingleFeedFragment")
        )
        assertEquals(
            TikTokFeedMatcher.MatchResult.Feed("feed_live", "LIVE"),
            TikTokFeedMatcher.classify("com.ss.android.ugc.aweme.hangout.container.LiveHangoutFragmentV2")
        )
        assertEquals(
            TikTokFeedMatcher.MatchResult.Feed("feed_stem", "STEM"),
            TikTokFeedMatcher.classify("com.ss.android.ugc.aweme.stemfeed.ui.StemFeedFragment")
        )
        assertEquals(
            TikTokFeedMatcher.MatchResult.Feed("feed_explore", "Explore"),
            TikTokFeedMatcher.classify("com.ss.android.ugc.aweme.explore.ui.container.ExploreXTabFeedFragment")
        )
        assertEquals(
            TikTokFeedMatcher.MatchResult.Feed("feed_explore", "Explore"),
            TikTokFeedMatcher.classify("com.ss.android.ugc.aweme.explore.ui.container.Explore2TabFeedFragment")
        )
        assertEquals(
            TikTokFeedMatcher.MatchResult.Feed("feed_explore", "Explore"),
            TikTokFeedMatcher.classify("com.ss.android.ugc.aweme.explore.topic.ExploreTopicMainFeedFragment")
        )
        assertEquals(
            TikTokFeedMatcher.MatchResult.Feed("feed_topic", "Topic"),
            TikTokFeedMatcher.classify("com.ss.android.ugc.aweme.topicfeed.ui.fragment.TopicGamingFeedFragment")
        )
        assertEquals(
            TikTokFeedMatcher.MatchResult.Feed("feed_repost", "Repost"),
            TikTokFeedMatcher.classify("com.ss.android.ugc.aweme.repostfeed.ui.RepostFeedFragment")
        )
        assertEquals(
            TikTokFeedMatcher.MatchResult.Feed("feed_series", "Series"),
            TikTokFeedMatcher.classify("com.ss.android.ugc.aweme.series.feed.tab.v2.DramaPicksFragment")
        )
        assertEquals(
            TikTokFeedMatcher.MatchResult.Feed("feed_series", "Series"),
            TikTokFeedMatcher.classify("com.ss.android.ugc.aweme.series.feed.tab.AiDramaHomeTabFragment")
        )
        assertEquals(
            TikTokFeedMatcher.MatchResult.Feed("feed_series", "Series"),
            TikTokFeedMatcher.classify("com.ss.android.ugc.aweme.series.feed.tab.SeriesHomeTabFragment")
        )
        assertEquals(
            TikTokFeedMatcher.MatchResult.Feed("feed_popular", "Popular"),
            TikTokFeedMatcher.classify("com.ss.android.ugc.aweme.popularfeed.ui.FeedPopularFragment")
        )
        assertEquals(
            TikTokFeedMatcher.MatchResult.Feed("feed_nearby", "Nearby"),
            TikTokFeedMatcher.classify("com.ss.android.ugc.nearby.container.NearbyFragment")
        )

        // Structural fallback only fires under MainFragment / FriendsTabContainerFragment
        assertEquals(
            TikTokFeedMatcher.MatchResult.Feed(TikTokFeedMatcher.CATCHALL_KEY, "Video Feed"),
            TikTokFeedMatcher.classify("com.ss.android.ugc.aweme.newfeed.FutureTabFragment", isUnderHomeContainer = true, hasVideoMarker = true)
        )
        assertEquals(
            TikTokFeedMatcher.MatchResult.NonFeed,
            TikTokFeedMatcher.classify("com.ss.android.ugc.aweme.newfeed.FutureTabFragment", isUnderHomeContainer = false, hasVideoMarker = true)
        )

        // Active screens & SAF roots MUST be Excluded (100% preserved, immediately unmutes audio)
        val excludedScreens = listOf(
            "com.ss.android.ugc.feed.platform.fragment.detail.DetailComponentFragment",
            "com.ss.android.ugc.aweme.detail.ui.saf.DetailSafRootFragment",
            "com.ss.android.ugc.aweme.detail.ui.saf.WithoutShellDetailSafRootFragment",
            "com.ss.android.ugc.aweme.search.pages.core.ui.fragment.SearchRootFragment",
            "com.ss.android.ugc.aweme.inbox.InboxShellFragment",
            "com.ss.android.ugc.aweme.inbox.BaseInboxFragment",
            "com.ss.android.ugc.profile.business.profile.ui.v2.I18nMyProfileFragment",
            "com.ss.android.ugc.profile.business.ur.ui.UserProfileSafeFragment",
            "com.ss.android.ugc.aweme.im.sdk.chat.ui.singleactivity.ChatRootFragment",
            "com.ss.android.ugc.aweme.inbox.search.InboxSearchFragment",
            "com.ss.android.ugc.aweme.live.LivePlayRootFragment",
            "com.ss.android.ugc.aweme.live.root.tab.room.LiveRoomPageFragment",
            "com.ss.android.ugc.aweme.feed.landscape.LandscapeFeedFragment",
            "com.ss.android.ugc.aweme.spark.SparkSAFFragment",
            "com.ss.android.ugc.aweme.favorites.business.video.FavoriteVideoTabRootFragment",
            "com.ss.android.ugc.aweme.series.innerfeed.activity.SeriesInnerFeedSafRootFragment",
            "com.ss.android.ugc.aweme.series.innerfeed.fragment.SeriesInnerFeedFragment",
            "com.ss.android.ugc.aweme.mix.videodetail.MixVideoDetailSafRootFragment",
            "com.ss.android.ugc.aweme.music.ui.MusicDetailRootFragment",
            "com.ss.android.ugc.aweme.ui.fragment.PostModeDetailRootFragment"
        )
        for (cls in excludedScreens) {
            assertEquals("Expected Excluded for $cls", TikTokFeedMatcher.MatchResult.Excluded, TikTokFeedMatcher.classify(cls))
        }
    }

    @Test
    fun safRootDetectionAndFollowingSwipeFocusWorkAccurately() {
        // MainRootFragment & MainRootFragmentBase are home SAF containers, never non-home SAF roots
        assertTrue(TikTokFeedMatcher.isMainRootFragmentName("com.ss.android.ugc.aweme.main.MainRootFragment"))
        assertTrue(TikTokFeedMatcher.isMainRootFragmentName("com.ss.android.ugc.aweme.main.MainRootFragmentBase"))
        assertFalse(TikTokFeedMatcher.isNonHomeSafRootName("com.ss.android.ugc.aweme.main.MainRootFragment"))
        assertFalse(TikTokFeedMatcher.isNonHomeSafRootName("com.ss.android.ugc.aweme.main.MainRootFragmentBase"))
        // Feed child fragment ending with RootFragment (extends AbsFragment, not SAFTikTokFragment) must NOT be misclassified
        assertFalse(TikTokFeedMatcher.isNonHomeSafRootName("com.ss.android.ugc.aweme.feed.title.TitlePanelRootFragment"))

        // Non-home SAF root pages inside MainActivity MUST be detected
        val nonHomeSafRoots = listOf(
            "com.ss.android.ugc.aweme.detail.ui.saf.DetailSafRootFragment",
            "com.ss.android.ugc.aweme.detail.ui.saf.WithoutShellDetailSafRootFragment",
            "com.ss.android.ugc.aweme.search.pages.core.ui.fragment.SearchRootFragment",
            "com.ss.android.ugc.aweme.im.sdk.chat.ui.singleactivity.ChatRootFragment",
            "com.ss.android.ugc.aweme.live.LivePlayRootFragment",
            "com.ss.android.ugc.aweme.spark.SparkSAFFragment",
            "com.ss.android.ugc.profile.business.ur.ui.UserProfileSafeFragment",
            "com.ss.android.ugc.aweme.favorites.business.video.FavoriteVideoTabRootFragment",
            "com.ss.android.ugc.aweme.series.innerfeed.activity.SeriesInnerFeedSafRootFragment",
            "com.ss.android.ugc.aweme.music.ui.MusicDetailRootFragment",
            "com.ss.android.ugc.aweme.ui.fragment.PostModeDetailRootFragment"
        )
        for (cls in nonHomeSafRoots) {
            assertTrue("Expected non-home SAF root for $cls", TikTokFeedMatcher.isNonHomeSafRootName(cls))
        }

        // Mid-swipe ViewPager dual visibility: For You (540px) & Following (540px) both on screen
        assertTrue(TikTokFeedMatcher.shouldTreatFollowingAsFocused(540, 540, activeRootIsFollow = true))
        assertFalse(TikTokFeedMatcher.shouldTreatFollowingAsFocused(540, 540, activeRootIsFollow = false))
        assertTrue(TikTokFeedMatcher.shouldTreatFollowingAsFocused(700, 380, activeRootIsFollow = null))
        assertFalse(TikTokFeedMatcher.shouldTreatFollowingAsFocused(380, 700, activeRootIsFollow = null))
        // Settled single-page visibility
        assertTrue(TikTokFeedMatcher.shouldTreatFollowingAsFocused(1080, 0, activeRootIsFollow = false))
        assertFalse(TikTokFeedMatcher.shouldTreatFollowingAsFocused(0, 1080, activeRootIsFollow = true))
        // Fallback when neither root has measured width yet
        assertTrue(TikTokFeedMatcher.shouldTreatFollowingAsFocused(0, 0, activeRootIsFollow = true))
        assertFalse(TikTokFeedMatcher.shouldTreatFollowingAsFocused(0, 0, activeRootIsFollow = false))
        assertFalse(TikTokFeedMatcher.shouldTreatFollowingAsFocused(0, 0, activeRootIsFollow = null))
    }

    @Test
    fun bottomBarMatcherClassifiesRealTikTok4793TabsAndProtectsHomeAndProfile() {
        // Exact BottomTabProtocol.getTag() values from TikTok v47.9.3 DEX
        assertEquals(BottomTabKind.HOME, TikTokBottomBarMatcher.classifyTab("HOME"))
        assertEquals(BottomTabKind.FRIENDS, TikTokBottomBarMatcher.classifyTab("FRIENDS_TAB"))
        assertEquals(BottomTabKind.SHOP, TikTokBottomBarMatcher.classifyTab("SHOP_MALL"))
        assertEquals(BottomTabKind.PUBLISH, TikTokBottomBarMatcher.classifyTab("PUBLISH"))
        assertEquals(BottomTabKind.INBOX, TikTokBottomBarMatcher.classifyTab("NOTIFICATION"))
        assertEquals(BottomTabKind.PROFILE, TikTokBottomBarMatcher.classifyTab("USER"))

        // Multilingual fallback (EN & ZH)
        assertEquals(BottomTabKind.HOME, TikTokBottomBarMatcher.classifyTab(null, "Home", "首页"))
        assertEquals(BottomTabKind.FRIENDS, TikTokBottomBarMatcher.classifyTab(null, "Friends", "朋友"))
        assertEquals(BottomTabKind.SHOP, TikTokBottomBarMatcher.classifyTab(null, "Shop", "商城"))
        assertEquals(BottomTabKind.PUBLISH, TikTokBottomBarMatcher.classifyTab(null, "Create", "+"))
        assertEquals(BottomTabKind.INBOX, TikTokBottomBarMatcher.classifyTab(null, "Inbox", "收件箱"))
        assertEquals(BottomTabKind.PROFILE, TikTokBottomBarMatcher.classifyTab(null, "Profile", "个人资料"))
        assertEquals(BottomTabKind.OTHER, TikTokBottomBarMatcher.classifyTab(null, "", "  "))

        // Audio focus classification for bottom tabs
        assertTrue(TikTokBottomBarMatcher.isFeedBottomTabTag("HOME"))
        assertTrue(TikTokBottomBarMatcher.isFeedBottomTabTag("FRIENDS_TAB"))
        assertTrue(TikTokBottomBarMatcher.isFeedBottomTabTag("SHOP_MALL"))
        assertTrue(TikTokBottomBarMatcher.isFeedBottomTabTag("explore_bottom_tab"))
        assertFalse(TikTokBottomBarMatcher.isFeedBottomTabTag("NOTIFICATION"))
        assertFalse(TikTokBottomBarMatcher.isFeedBottomTabTag("USER"))

        // Visibility policy: always keep Home and Profile even when all hide switches are enabled
        val allHiddenCfg = defaultConfig.copy(
            hideFriendsTab = true,
            hideShopTab = true,
            hidePublishButton = true,
            hideInboxTab = true
        )
        assertTrue(TikTokBottomBarMatcher.shouldHideTab(BottomTabKind.FRIENDS, allHiddenCfg))
        assertTrue(TikTokBottomBarMatcher.shouldHideTab(BottomTabKind.SHOP, allHiddenCfg))
        assertTrue(TikTokBottomBarMatcher.shouldHideTab(BottomTabKind.PUBLISH, allHiddenCfg))
        assertTrue(TikTokBottomBarMatcher.shouldHideTab(BottomTabKind.INBOX, allHiddenCfg))
        assertFalse(TikTokBottomBarMatcher.shouldHideTab(BottomTabKind.HOME, allHiddenCfg))
        assertFalse(TikTokBottomBarMatcher.shouldHideTab(BottomTabKind.PROFILE, allHiddenCfg))
        assertFalse(TikTokBottomBarMatcher.shouldHideTab(BottomTabKind.OTHER, allHiddenCfg))

        // Master switch OFF restores every bottom tab
        val pausedCfg = allHiddenCfg.copy(masterEnabled = false)
        assertFalse(TikTokBottomBarMatcher.shouldHideTab(BottomTabKind.FRIENDS, pausedCfg))
        assertFalse(TikTokBottomBarMatcher.shouldHideTab(BottomTabKind.SHOP, pausedCfg))
        assertFalse(TikTokBottomBarMatcher.shouldHideTab(BottomTabKind.PUBLISH, pausedCfg))
        assertFalse(TikTokBottomBarMatcher.shouldHideTab(BottomTabKind.INBOX, pausedCfg))
    }

    @Test
    fun configSanitizationClampsOutOfRangeValues() {
        val dirty = ModuleConfig(
            defaultSessionMinutes = 999,
            maxSessionMinutes = 3,
            cooldownMinutes = -50,
            dailyMaxMinutes = 2,
            dailyMaxSessions = 0,
            dayResetHour = 99,
            curfewStartMinute = -5,
            curfewEndMinute = 9999,
            customQuote = "   "
        ).sanitized()
        assertEquals(5, dirty.maxSessionMinutes)
        assertEquals(5, dirty.defaultSessionMinutes)
        assertEquals(0, dirty.cooldownMinutes)
        assertEquals(5, dirty.dailyMaxMinutes)
        assertEquals(1, dirty.dailyMaxSessions)
        assertEquals(23, dirty.dayResetHour)
        assertEquals(0, dirty.curfewStartMinute)
        assertEquals(1439, dirty.curfewEndMinute)
        assertEquals(ModuleConfig.DEFAULT_QUOTE, dirty.customQuote)
    }

    @Test
    fun bilingualStringsFormatProperlyAndContainNoMiddleDots() {
        val zh = AppStrings.of(AppLanguage.ZH)
        val en = AppStrings.of(AppLanguage.EN)
        assertFalse(AppLanguage.SYSTEM.resolveIsEnglish(Locale.SIMPLIFIED_CHINESE))
        assertTrue(AppLanguage.SYSTEM.resolveIsEnglish(Locale.US))
        assertEquals("2 小时", zh.formatDuration(120))
        assertEquals("2h", en.formatDuration(120))
        assertEquals("What did you open TikTok to search for?", en.resolveQuote(ModuleConfig.DEFAULT_QUOTE))

        val badChars = listOf('\u00B7', '\u2022', '\u30FB', '\u2027')
        for (bundle in listOf(zh, en)) {
            for (field in AppStrings::class.java.declaredFields) {
                field.isAccessible = true
                when (val v = field.get(bundle)) {
                    is String -> {
                        for (bad in badChars) {
                            assertFalse("Forbidden dot in ${field.name}: $v", v.contains(bad))
                        }
                    }
                    is List<*> -> {
                        for (item in v) {
                            if (item is String) {
                                for (bad in badChars) {
                                    assertFalse("Forbidden dot in ${field.name}: $item", item.contains(bad))
                                }
                            }
                        }
                    }
                }
            }
            // Also verify dynamic lambda outputs contain no forbidden dot characters
            val dynamicSamples = listOf(
                bundle.moduleActiveTitle("47.9.3"),
                bundle.moduleWaitingSubtitle("com.zhiliaoapp.musically"),
                bundle.stateBrowsing("12:34"),
                bundle.stateCooldown("01:59:00"),
                bundle.stateCurfew("23:00 - 07:00"),
                bundle.stateDefaultRule(15, bundle.formatDuration(120)),
                bundle.stateDefaultRuleNoCooldown(15),
                bundle.streakChip(5),
                bundle.dailyLimitProgressHint(45, 3, "04:00"),
                bundle.sectionWeeklyTrendSubtitle(10, 30),
                bundle.sessionDetail(15, 10),
                bundle.overlayBrowseCaptionWithCooldown(15, bundle.formatDuration(120)),
                bundle.pickerSubtitle(bundle.formatDuration(120), 30),
                bundle.toastBrowseStartWithCooldown(15, bundle.formatDuration(120))
            )
            for (sample in dynamicSamples) {
                for (bad in badChars) {
                    assertFalse("Forbidden dot in lambda output: $sample", sample.contains(bad))
                }
            }
        }
    }
}
