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
     * from a live snapshot of MainActivity's FragmentManager tree.
     */
    fun resolveTopSafIsHome(
        snapshots: List<SafFragmentState>,
        fallbackIsHome: Boolean
    ): Boolean {
        if (snapshots.any { it.isActiveNonHomeSaf }) return false
        val hasHiddenMainRoot = snapshots.any {
            it.isMainRoot && it.isAdded && !it.isRemoving && !it.isDetached && it.isHidden
        }
        val hasVisibleMainRoot = snapshots.any {
            it.isMainRoot && it.isAdded && !it.isRemoving && !it.isDetached && !it.isHidden
        }
        if (hasHiddenMainRoot && !hasVisibleMainRoot) return false
        if (snapshots.isEmpty()) return fallbackIsHome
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
     * Only tracks an Excluded root view while the user is still on a feed bottom tab and Home SAF
     * (e.g., swipe-left UserProfileFragment); non-feed bottom tabs (Inbox / Profile) and non-home SAF
     * roots are already unmuted directly without risking 1-frame async tab-switch audio leaks.
     */
    fun shouldTrackExcludedRoot(
        isHiddenOrAncestorHidden: Boolean,
        isRemovingOrDetached: Boolean,
        userVisibleHint: Boolean,
        topSafIsHome: Boolean,
        isCurrentTabFeedContainer: Boolean,
        isViewOccupyingScreen: Boolean
    ): Boolean =
        !isHiddenOrAncestorHidden &&
            !isRemovingOrDetached &&
            userVisibleHint &&
            topSafIsHome &&
            isCurrentTabFeedContainer &&
            isViewOccupyingScreen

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
