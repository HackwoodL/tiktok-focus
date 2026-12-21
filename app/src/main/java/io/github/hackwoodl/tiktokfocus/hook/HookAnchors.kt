package io.github.hackwoodl.tiktokfocus.hook

/**
 * TikTok v47.9.3 (com.zhiliaoapp.musically / com.ss.android.ugc.trill) DEX-verified hook anchors.
 * Keep all host-version-dependent class names and View tag keys centralized here.
 */
object HookAnchors {
    val FRAGMENT_BASE_CLASSES = listOf("androidx.fragment.app.Fragment")
    val FRAGMENT_LIFECYCLE_METHODS = listOf("onResume", "onViewCreated")
    val FRAGMENT_TEARDOWN_METHODS = listOf("onStop", "onDestroyView")
    val SAF_FRAGMENT_BASE_CLASSES = setOf(
        "androidx.fragment.app.SAFTikTokFragment",
        "androidx.fragment.app.SAFBaseFragment"
    )
    const val SAF_ROOT_SCENE_CLASS = "com.ss.android.ugc.aweme.SAFFragmentRootScene"

    // Verified ByteDance player classes in TikTok v47.9.3 DEX
    const val TT_PLAYER_CLASS = "com.ss.ttm.player.TTPlayer"
    const val TT_PLAYER_OPTION_IS_MUTE = 12 // verified via TTPlayerClient -> TTPlayer._setIntValue(handle, 12, 1/0)
    const val TT_VIDEO_ENGINE_CLASS = "com.ss.ttvideoengine.TTVideoEngine"
    val TT_VIDEO_ENGINE_CAPTURE_METHODS = listOf("play", "start", "prepare", "setSurface")
    val TT_VIDEO_ENGINE_PLAYBACK_START_METHODS = setOf("play", "start")
    val TT_VIDEO_ENGINE_STOP_METHODS = listOf("stop")
    val TT_VIDEO_ENGINE_RELEASE_METHODS = listOf("release", "releaseAsync")

    // Verified bottom bar & tab host classes in TikTok v47.9.3 DEX
    const val BOTTOM_TAB_NODE_CLASS = "com.ss.android.ugc.aweme.hometab.base.BottomTabNode"
    const val FRAGMENT_TAB_HOST_CLASS = "com.ss.android.ugc.aweme.ui.FragmentTabHost"

    // Verified cold-boot tab UI deferral classes in TikTok v47.9.3 DEX
    // (TikTok defers building Home/Friends/+/Inbox/Profile until first video frame renders,
    // which can stall when our shield hides/pauses the first For You video on cold start)
    const val COLD_BOOT_TAB_DELAY_DIFF_IMPL_CLASS =
        "com.ss.android.ugc.aweme.strategy.appdiff.IColdBootTabDelayAppDiff\$DowngradeInstance"
    const val BUSINESS_MODULE_SERVICE_IMPL_CLASS =
        "com.ss.android.ugc.aweme.services.BusinessModuleServiceImpl"

    // Safe high-byte View.setTag keys ((key ushr 24) >= 2)
    const val KEY_OVERLAY_REF = 0x0F000001
    const val KEY_KEEPER = 0x0F000002
    const val KEY_FEED_KEY = 0x0F000003
    const val KEY_IS_FOLLOW_FEED = 0x0F000004
    const val KEY_OVERLAY_VERSION = 0x0F000005
    const val KEY_HIDDEN_BY_MODULE = 0x0F000006
    const val KEY_DISABLED_REFRESH = 0x0F000007
    const val KEY_BOTTOM_BAR_GUARDED = 0x0F000008
    const val KEY_TAB_TAG = 0x0F000009
    const val KEY_TAB_KIND = 0x0F00000A
    const val KEY_DUMPED = 0x0F00000B

    const val OVERLAY_TAG = "tiktok_focus_overlay"
    const val MAX_TREE_DEPTH = 48
}
