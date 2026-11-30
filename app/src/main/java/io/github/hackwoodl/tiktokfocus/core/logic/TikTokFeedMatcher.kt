package io.github.hackwoodl.tiktokfocus.core.logic

/**
 * Pure Kotlin TikTok host activity & fragment matcher verified against TikTok v47.9.3
 * (com.zhiliaoapp.musically, versionCode 2024709030) DEX bytecode.
 *
 * Covers passive home feeds (For You, Following, Friends, Shop, LIVE, STEM, Explore, Topic,
 * Nearby, Repost, Series, Activity) while strictly excluding outer shells (MainFragment /
 * MainPageFragment / MainRootFragment) and active screens (Search, Detail, Inbox, Profile).
 */
object TikTokFeedMatcher {

    data class FeedRule(
        val keyword: String,
        val feedKey: String,
        val label: String,
        val isFollowFeed: Boolean = false
    )

    sealed interface MatchResult {
        data class Feed(
            val feedKey: String,
            val label: String,
            val isFollowFeed: Boolean = false
        ) : MatchResult

        data object Excluded : MatchResult
        data object NonFeed : MatchResult
    }

    const val CATCHALL_KEY = "feed_catchall"

    /** Exact main host Activity classes (excludes KidsMainActivity / ProfileAigcMainActivity / CustomTabMainActivity). */
    val MAIN_HOST_ACTIVITIES = setOf(
        "com.ss.android.ugc.aweme.main.MainActivity",
        "com.ss.android.ugc.aweme.homepage.msadapt.DoubleFragmentMainActivity"
    )

    /** Outer container shells hosting top Search button, top tab strip, or bottom nav bar; never overlay directly. */
    val HOME_CONTAINER_KEYWORDS = listOf(
        "mainfragment",
        "mainpagefragment",
        "mainrootfragment",
        "friendstabcontainerfragment"
    )

    /** Auxiliary overlays/sheets/containers that must not receive a feed shield nor unmute a blocked feed behind them. */
    val CONTAINER_DENY_KEYWORDS = listOf(
        "mainfragment",
        "mainpagefragment",
        "mainrootfragment",
        "friendstabcontainerfragment",
        "bottomsheet",
        "dialog",
        "popup",
        "sheet",
        "sidebar",
        "halfscreen",
        "managementfragment",
        "previewfragment"
    )

    /** Active non-home screens that must remain 100% unblocked and immediately restore audio. */
    val EXCLUDE_FRAGMENT_KEYWORDS = listOf(
        "search",
        "detail",
        "profile",
        "inbox",
        "notification",
        "notice",
        "bulletin",
        "chat",
        ".im.",
        "im_",
        "message",
        "comment",
        "setting",
        "login",
        "publish",
        "camera",
        "record",
        "shoot",
        "edit",
        "webview",
        "browser",
        "landscapefeed",
        "liveplayroot",
        "livebroadcast",
        "liveroompage",
        "voicebroadcast",
        "livereply",
        "livehighlight",
        "sharepanel",
        "sendto",
        "safrootfragment",
        "saffragment",
        "seriesinnerfeed",
        "favoritevideotab"
    )

    /** DEX-verified passive home feed fragments in TikTok v47.9.3 (order matters: Following tagged explicitly). */
    val FEED_FRAGMENT_RULES: List<FeedRule> = listOf(
        FeedRule("feedrecommendfragment", "feed_for_you", "For You"),
        FeedRule("feedfollowfragment", "feed_following", "Following", isFollowFeed = true),
        FeedRule("socialfriendsfeedfragment", "feed_friends", "Friends"),
        FeedRule("friendsfeedfragment", "feed_friends", "Friends"),
        FeedRule("shopmallmixfragment", "feed_shop", "Shop"),
        FeedRule("fashionmall", "feed_shop", "Shop"),
        FeedRule("godealscentralfragment", "feed_shop", "Shop"),
        FeedRule("livedualfeedfragment", "feed_live", "LIVE"),
        FeedRule("livesinglefeedfragment", "feed_live", "LIVE"),
        FeedRule("livehangoutfragment", "feed_live", "LIVE"),
        FeedRule("livenearbypagefragment", "feed_live", "LIVE"),
        FeedRule("livefeedfragment", "feed_live", "LIVE"),
        FeedRule("stemfeedfragment", "feed_stem", "STEM"),
        FeedRule("explorextabfeedfragment", "feed_explore", "Explore"),
        FeedRule("explore2tabfeedfragment", "feed_explore", "Explore"),
        FeedRule("exploretopicmainfeedfragment", "feed_explore", "Explore"),
        FeedRule("exploretopicgeneralfeedfragment", "feed_explore", "Explore"),
        FeedRule("baseexplorefeedfragment", "feed_explore", "Explore"),
        FeedRule("baseexploretopicfeedfragment", "feed_explore", "Explore"),
        FeedRule("topicfeed", "feed_topic", "Topic"),
        FeedRule("repostfeedfragment", "feed_repost", "Repost"),
        FeedRule("popularfeedfragment", "feed_popular", "Popular"),
        FeedRule("feedpopularfragment", "feed_popular", "Popular"),
        FeedRule("dramapicksfragment", "feed_series", "Series"),
        FeedRule("dramatoptabmainfragment", "feed_series", "Series"),
        FeedRule("aidramahometabfragment", "feed_series", "Series"),
        FeedRule("serieshometabfragment", "feed_series", "Series"),
        FeedRule("baseseriestabfragment", "feed_series", "Series"),
        FeedRule("nearbyfragment", "feed_nearby", "Nearby"),
        FeedRule("activitytabcontainerfragment", "feed_activity", "Activity")
    )

    /** Generic home feed class name fallbacks for future TikTok releases. */
    val FEED_NAME_KEYWORDS = listOf(
        "feedlistfragment",
        "feedchannelfragment",
        "tabfeedfragment"
    )

    /** DEX-verified player view markers inside TikTok feed roots for structural fallback under MainFragment. */
    val VIDEO_MARKER_KEYWORDS = listOf(
        "FeedVideoPlayerView",
        "BaseFeedPlayerView",
        "VideoViewHolderRootView"
    )

    fun isMainHostActivityName(className: String?): Boolean {
        if (className.isNullOrBlank()) return false
        return className in MAIN_HOST_ACTIVITIES
    }

    fun isHomeContainerName(className: String?): Boolean {
        if (className.isNullOrBlank()) return false
        val lower = className.lowercase()
        return HOME_CONTAINER_KEYWORDS.any { lower.contains(it) }
    }

    fun isMainRootFragmentName(className: String?): Boolean {
        if (className.isNullOrBlank()) return false
        return className.lowercase().contains("mainrootfragment")
    }

    /**
     * Identifies non-home SAF (Single Activity Framework) root pages hosted inside MainActivity
     * (e.g., SearchRootFragment, DetailSafRootFragment, ChatRootFragment, LivePlayRootFragment,
     * SparkSAFFragment, UserProfileSafeFragment).
     */
    fun isNonHomeSafRootName(className: String?): Boolean {
        if (className.isNullOrBlank()) return false
        val lower = className.lowercase()
        if (lower.contains("mainrootfragment")) return false
        return lower.contains("safrootfragment") ||
            lower.contains("saffragment") ||
            lower.contains("searchrootfragment") ||
            lower.contains("chatrootfragment") ||
            lower.contains("liveplayrootfragment") ||
            lower.contains("livebroadcastrootfragment") ||
            lower.contains("detailrootfragment") ||
            lower.contains("userprofilesafefragment") ||
            lower.contains("favoritevideotabrootfragment")
    }

    /**
     * Resolves whether the allowed Following feed is currently the active focused page,
     * handling mid-swipe ViewPager animations where both For You and Following occupy screen width.
     */
    fun shouldTreatFollowingAsFocused(
        maxFollowVisibleWidth: Int,
        maxOtherVisibleWidth: Int,
        activeRootIsFollow: Boolean?
    ): Boolean {
        if (maxFollowVisibleWidth > 0 && maxOtherVisibleWidth > 0) {
            if (activeRootIsFollow != null) return activeRootIsFollow
            return maxFollowVisibleWidth > maxOtherVisibleWidth
        }
        if (maxFollowVisibleWidth > 0) return true
        if (maxOtherVisibleWidth > 0) return false
        return activeRootIsFollow == true
    }

    fun isContainerDenied(className: String?): Boolean {
        if (className.isNullOrBlank()) return false
        val lower = className.lowercase()
        return CONTAINER_DENY_KEYWORDS.any { lower.contains(it) }
    }

    fun classify(
        fragmentClassName: String,
        isUnderHomeContainer: Boolean = false,
        hasVideoMarker: Boolean = false
    ): MatchResult {
        if (fragmentClassName.isBlank()) return MatchResult.NonFeed
        val lower = fragmentClassName.lowercase()

        // 1. Never overlay outer containers, bottom sheets, or dialogs; do not unmute background feeds either
        if (isContainerDenied(fragmentClassName)) {
            return MatchResult.NonFeed
        }

        // 2. Strict safe exclusion list: Search / Detail / Inbox / Profile / Live Room / Publish / Settings
        if (EXCLUDE_FRAGMENT_KEYWORDS.any { lower.contains(it) }) {
            return MatchResult.Excluded
        }

        // 3. DEX-verified home feed fragment rules
        FEED_FRAGMENT_RULES.firstOrNull { lower.contains(it.keyword) }?.let { rule ->
            return MatchResult.Feed(
                feedKey = rule.feedKey,
                label = rule.label,
                isFollowFeed = rule.isFollowFeed
            )
        }

        // 4. Generic home feed name fallback (restricted to MainFragment subtree to protect unknown non-home screens)
        if (isUnderHomeContainer && FEED_NAME_KEYWORDS.any { lower.contains(it) }) {
            return MatchResult.Feed(feedKey = CATCHALL_KEY, label = "Feed")
        }

        // 5. Structural video marker fallback strictly under MainFragment / FriendsTabContainerFragment
        if (isUnderHomeContainer && hasVideoMarker) {
            return MatchResult.Feed(feedKey = CATCHALL_KEY, label = "Video Feed")
        }

        return MatchResult.NonFeed
    }
}
