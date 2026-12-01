package io.github.hackwoodl.tiktokfocus.core.logic

import java.util.WeakHashMap

/**
 * Pure-Kotlin focus-gating and paused-engine tracking policy for TikTokFeedGuard & TikTokAudioSilencer.
 * Kept free of Android framework dependencies so every SAF transition, offscreen Excluded fragment,
 * and break-resume edge case can be exhaustively verified by JVM unit tests.
 */
object TikTokFocusPolicy {

    data class SafFragmentState(
        val isMainRoot: Boolean,
        val isNonHomeSaf: Boolean,
        val isAdded: Boolean,
        val isHidden: Boolean,
        val isRemoving: Boolean,
        val isDetached: Boolean,
        val isAtLeastStarted: Boolean
    ) {
        val isActiveNonHomeSaf: Boolean
            get() = isNonHomeSaf && isAdded && !isHidden && !isRemoving && !isDetached && isAtLeastStarted
    }

    enum class AudioFocusAction {
        MUTE,
        UNMUTE,
        KEEP
    }

    /**
     * Resolves whether TikTok's Home SAF container (MainRootFragment) is currently on top
     * from BOTH:
     * 1. TikTok's ordered ByteDance NavigationScene SAF stack (bottom-to-top), where the top-most
     *    non-hidden / non-removing / non-detached scene IS the active SAF page even during
     *    MainActivity#onStart / onResume BEFORE sceneLifecycleDispatcher restarts child fragments,
     *    and during Detail#onStop when popping back onto Search;
     * 2. Traditional FragmentManager snapshots (supporting add + hide(MainRootFragment) and
     *    direct overlay FragmentTransactions on non-NavigationScene or future TikTok builds).
     */
    fun resolveTopSafIsHome(
        navStackBottomToTop: List<SafFragmentState> = emptyList(),
        fragmentManagerSnapshots: List<SafFragmentState> = emptyList(),
        fallbackIsHome: Boolean
    ): Boolean {
        val topNav = navStackBottomToTop.lastOrNull {
            !it.isHidden && !it.isRemoving && !it.isDetached
        }
        if (topNav != null) {
            if (topNav.isNonHomeSaf) return false
            // Top of NavigationScene is MainRoot; still check FragmentManager in case a non-home
            // SAF fragment was overlaid or hid MainRoot directly via FragmentTransaction.
            if (fragmentManagerSnapshots.any { it.isActiveNonHomeSaf }) return false
            val hasHiddenMainRoot = fragmentManagerSnapshots.any {
                it.isMainRoot && it.isAdded && !it.isRemoving && !it.isDetached && it.isHidden
            }
            val hasVisibleMainRoot = fragmentManagerSnapshots.any {
                it.isMainRoot && it.isAdded && !it.isRemoving && !it.isDetached && !it.isHidden
            }
            if (hasHiddenMainRoot && !hasVisibleMainRoot) return false
            return true
        }

        if (fragmentManagerSnapshots.any { it.isActiveNonHomeSaf }) return false
        val hasHiddenMainRoot = fragmentManagerSnapshots.any {
            it.isMainRoot && it.isAdded && !it.isRemoving && !it.isDetached && it.isHidden
        }
        val hasVisibleMainRoot = fragmentManagerSnapshots.any {
            it.isMainRoot && it.isAdded && !it.isRemoving && !it.isDetached && !it.isHidden
        }
        if (hasHiddenMainRoot && !hasVisibleMainRoot) return false
        if (fragmentManagerSnapshots.isEmpty()) return fallbackIsHome
        return true
    }

    /** Returns true only when a non-home SAF fragment is actually visible and not tearing down. */
    fun isForegroundSafCandidate(
        isHidden: Boolean,
        isRemovingOrDetached: Boolean
    ): Boolean = !isHidden && !isRemovingOrDetached

    /**
     * Decides whether an Excluded fragment (e.g., Profile, Inbox, Search, Detail) inside MainActivity
     * is allowed to unmute audio. Blocks offscreen-preloaded fragments such as swipe-left
     * UserProfileFragment on page 1 of MainPageFragment's ViewPager.
     */
    fun shouldExcludedFragmentUnmute(
        isHiddenOrAncestorHidden: Boolean,
        isRemovingOrDetached: Boolean,
        userVisibleHint: Boolean,
        topSafIsHome: Boolean,
        isCurrentTabFeedContainer: Boolean,
        isViewOccupyingScreen: Boolean
    ): Boolean {
        if (isHiddenOrAncestorHidden || isRemovingOrDetached || !userVisibleHint) return false
        if (!topSafIsHome || !isCurrentTabFeedContainer) return true
        return isViewOccupyingScreen
    }

    /**
     * Decides whether an Excluded fragment's root View should be tracked as a live screen-geometry
     * candidate (e.g., swipe-left UserProfileFragment on page 1 of MainPageFragment while on Home).
     * Non-feed bottom tabs (Inbox / Profile) and non-home SAF roots are unmuted directly and never
     * tracked here, preventing stale 1-frame tab-switch audio leaks.
     */
    fun shouldTrackExcludedCandidate(
        isHiddenOrAncestorHidden: Boolean,
        isRemovingOrDetached: Boolean,
        topSafIsHome: Boolean,
        isCurrentTabFeedContainer: Boolean
    ): Boolean =
        !isHiddenOrAncestorHidden &&
            !isRemovingOrDetached &&
            topSafIsHome &&
            isCurrentTabFeedContainer

    /**
     * Evaluates the desired audio focus action for TikTokFeedGuard.
     * Returns KEEP when MainActivity is not foreground so backgrounding from blocked Home never
     * leaks sound, while background/PiP playback from non-home SAF or non-main Activities stays unmuted.
     */
    fun evaluateAudioFocus(
        masterEnabled: Boolean,
        mutePlayer: Boolean,
        isMainActivityForeground: Boolean,
        topSafIsHome: Boolean,
        isCurrentTabFeedContainer: Boolean,
        hasVisibleExcludedOverlay: Boolean,
        isGateBlocked: Boolean,
        allowFollowTab: Boolean,
        isFollowingFocused: Boolean
    ): AudioFocusAction {
        if (!masterEnabled || !mutePlayer) return AudioFocusAction.UNMUTE
        if (!isMainActivityForeground) return AudioFocusAction.KEEP
        if (!topSafIsHome) return AudioFocusAction.UNMUTE
        if (!isCurrentTabFeedContainer) return AudioFocusAction.UNMUTE
        if (hasVisibleExcludedOverlay) return AudioFocusAction.UNMUTE
        if (!isGateBlocked) return AudioFocusAction.UNMUTE
        if (allowFollowTab && isFollowingFocused) return AudioFocusAction.UNMUTE
        return AudioFocusAction.MUTE
    }

    /**
     * Returns true only when masterEnabled transitions from enabled to disabled while the user is
     * actively viewing a Home feed container (never on Inbox / Profile / Search / Detail / background).
     */
    fun shouldResumeOnMasterDisabled(
        wasMasterEnabled: Boolean,
        isMasterEnabled: Boolean,
        isMainActivityForeground: Boolean,
        topSafIsHome: Boolean,
        isCurrentTabFeedContainer: Boolean,
        hasVisibleExcludedOverlay: Boolean
    ): Boolean =
        wasMasterEnabled &&
            !isMasterEnabled &&
            isMainActivityForeground &&
            topSafIsHome &&
            isCurrentTabFeedContainer &&
            !hasVisibleExcludedOverlay

    /**
     * Returns true when the user is viewing a shielded Home feed and the bottom navigation bar
     * container MUST remain visible (preventing splash / clean-mode / cold-boot animations from
     * leaving the bottom bar blacked out while the feed shield is active).
     */
    fun shouldEnsureBottomBarVisible(
        masterEnabled: Boolean,
        isMainActivityForeground: Boolean,
        topSafIsHome: Boolean,
        isCurrentTabFeedContainer: Boolean,
        hasVisibleExcludedOverlay: Boolean,
        isGateBlocked: Boolean
    ): Boolean =
        masterEnabled &&
            isMainActivityForeground &&
            topSafIsHome &&
            isCurrentTabFeedContainer &&
            !hasVisibleExcludedOverlay &&
            isGateBlocked

    /**
     * Guardrail ensuring bottom-bar container visibility restoration only ever touches the
     * bottom-bar container and its immediate bar-height wrapper (never full-screen root shells).
     */
    fun isBottomBarSizedContainer(heightPx: Int, screenHeightPx: Int): Boolean {
        if (heightPx <= 0 || screenHeightPx <= 0) return false
        return heightPx <= (screenHeightPx * 0.22f).toInt().coerceAtLeast(1)
    }

    /**
     * WeakHashMap-backed tracker for TTVideoEngine instances paused by the silencer.
     * Distinguishes engines that actually requested playback from preloaded-only or host-paused engines
     * so resuming on "Take a Break" never starts preloaded offscreen videos.
     */
    class PausedEngineTracker {
        private val wantedPlayOrder = WeakHashMap<Any, Long>()
        private val pausedBySilencerOrder = WeakHashMap<Any, Long>()
        private var seq = 0L

        fun onPlaybackRequested(engine: Any) {
            val next = ++seq
            wantedPlayOrder[engine] = next
            pausedBySilencerOrder.remove(engine)
        }

        fun onSilencerPaused(engine: Any): Boolean {
            val order = wantedPlayOrder[engine] ?: return false
            pausedBySilencerOrder[engine] = order
            return true
        }

        fun isAlreadyPausedBySilencer(engine: Any): Boolean =
            pausedBySilencerOrder.containsKey(engine)

        /**
         * Returns true when an engine requested playback and has not yet been paused by this silencer.
         * Prevents periodic throttled enforceMuteAll() calls from spamming host TTVideoEngine#pause()
         * (which allocates telemetry HashMap/JSONObjects in TikTok's MTTVideoEngine on every call).
         */
        fun shouldSilencerPause(engine: Any): Boolean =
            wantedPlayOrder.containsKey(engine) && !pausedBySilencerOrder.containsKey(engine)

        fun onHostPausedOrStopped(engine: Any) {
            wantedPlayOrder.remove(engine)
            pausedBySilencerOrder.remove(engine)
        }

        fun onReleased(engine: Any) {
            wantedPlayOrder.remove(engine)
            pausedBySilencerOrder.remove(engine)
        }

        fun drainEnginesToResume(): List<Any> {
            if (pausedBySilencerOrder.isEmpty()) return emptyList()
            val ordered = pausedBySilencerOrder.entries
                .sortedByDescending { it.value }
                .map { it.key }
            pausedBySilencerOrder.clear()
            return ordered
        }

        fun pausedCount(): Int = pausedBySilencerOrder.size
    }
}
