package io.github.hackwoodl.tiktokfocus.core.logic

import io.github.hackwoodl.tiktokfocus.core.model.ModuleConfig

enum class BottomTabKind {
    HOME,
    FRIENDS,
    SHOP,
    PUBLISH,
    INBOX,
    PROFILE,
    OTHER
}

/**
 * Pure Kotlin TikTok v47.9.3 bottom navigation tab classifier & visibility policy.
 *
 * Verified BottomTabProtocol.getTag() values from TikTok v47.9.3 DEX:
 * - "HOME" -> HomeTabProtocol (always kept)
 * - "FRIENDS_TAB" -> FriendsTabProtocol (optional hide)
 * - "SHOP_MALL" -> ShopBottomTabProtocol (optional hide)
 * - "PUBLISH" -> PublishTabProtocol (optional hide)
 * - "NOTIFICATION" -> NotificationTabProtocol / Inbox (optional hide)
 * - "USER" -> ProfileTabProtocol (always kept)
 * - "explore_bottom_tab" / "DISCOVER" -> optional regional tabs
 */
object TikTokBottomBarMatcher {

    const val TAG_HOME = "HOME"
    const val TAG_FRIENDS = "FRIENDS_TAB"
    const val TAG_SHOP = "SHOP_MALL"
    const val TAG_PUBLISH = "PUBLISH"
    const val TAG_INBOX = "NOTIFICATION"
    const val TAG_PROFILE = "USER"

    private val FEED_BOTTOM_TAGS = setOf(
        "home",
        "friends_tab",
        "friends_feed",
        "shop_mall",
        "shop",
        "explore_bottom_tab",
        "discover"
    )

    private val NON_FEED_BOTTOM_TAGS = setOf(
        "notification",
        "inbox",
        "user",
        "profile",
        "publish"
    )

    fun isFeedBottomTabTag(tag: String?): Boolean {
        val norm = tag?.trim()?.lowercase() ?: return true
        if (norm.isEmpty()) return true
        if (norm in NON_FEED_BOTTOM_TAGS) return false
        if (norm in FEED_BOTTOM_TAGS) return true
        return true
    }

    fun classifyTab(
        tabTag: String?,
        contentDesc: String? = null,
        labelText: String? = null
    ): BottomTabKind {
        val normTag = tabTag?.trim()?.lowercase().orEmpty()
        if (normTag.isNotEmpty()) {
            when {
                normTag == "home" -> return BottomTabKind.HOME
                normTag == "friends_tab" || normTag == "friends_feed" || normTag == "friends" -> return BottomTabKind.FRIENDS
                normTag == "shop_mall" || normTag == "shop" || normTag == "mall" -> return BottomTabKind.SHOP
                normTag == "publish" || normTag == "shoot" || normTag == "create" -> return BottomTabKind.PUBLISH
                normTag == "notification" || normTag == "inbox" || normTag == "message" -> return BottomTabKind.INBOX
                normTag == "user" || normTag == "profile" || normTag == "me" -> return BottomTabKind.PROFILE
            }
        }

        val combined = listOfNotNull(labelText, contentDesc)
            .joinToString(" ")
            .trim()
            .lowercase()
        if (combined.isEmpty()) return BottomTabKind.OTHER

        return when {
            combined == "home" || combined == "首页" || combined == "首頁" || combined.contains("home") -> BottomTabKind.HOME
            combined == "friends" || combined == "朋友" || combined.contains("friend") -> BottomTabKind.FRIENDS
            combined == "shop" || combined == "mall" || combined == "商城" || combined.contains("shop") || combined.contains("mall") -> BottomTabKind.SHOP
            combined == "+" || combined == "create" || combined == "publish" || combined == "发布" || combined == "拍攝" || combined == "拍摄" || combined.contains("create") || combined.contains("publish") -> BottomTabKind.PUBLISH
            combined == "inbox" || combined == "messages" || combined == "收件箱" || combined == "消息" || combined == "通知" || combined.contains("inbox") -> BottomTabKind.INBOX
            combined == "profile" || combined == "me" || combined == "个人资料" || combined == "個人檔案" || combined == "我" || combined.contains("profile") -> BottomTabKind.PROFILE
            else -> BottomTabKind.OTHER
        }
    }

    fun shouldHideTab(kind: BottomTabKind, config: ModuleConfig): Boolean {
        if (!config.masterEnabled) return false
        return when (kind) {
            BottomTabKind.HOME, BottomTabKind.PROFILE, BottomTabKind.OTHER -> false
            BottomTabKind.FRIENDS -> config.hideFriendsTab
            BottomTabKind.SHOP -> config.hideShopTab
            BottomTabKind.PUBLISH -> config.hidePublishButton
            BottomTabKind.INBOX -> config.hideInboxTab
        }
    }
}
