package io.github.hackwoodl.tiktokfocus.core.logic

import io.github.hackwoodl.tiktokfocus.core.logic.TikTokFocusPolicy.AudioFocusAction
import io.github.hackwoodl.tiktokfocus.core.logic.TikTokFocusPolicy.PausedEngineTracker
import io.github.hackwoodl.tiktokfocus.core.logic.TikTokFocusPolicy.SafFragmentState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TikTokFocusPolicyTest {

    private fun mainRoot(
        hidden: Boolean = false,
        added: Boolean = true,
        removing: Boolean = false,
        detached: Boolean = false,
        started: Boolean = true
    ) = SafFragmentState(
        isMainRoot = true,
        isNonHomeSaf = false,
        isAdded = added,
        isHidden = hidden,
        isRemoving = removing,
        isDetached = detached,
        isAtLeastStarted = started
    )

    private fun nonHomeSaf(
        hidden: Boolean = false,
        added: Boolean = true,
        removing: Boolean = false,
        detached: Boolean = false,
        started: Boolean = true
    ) = SafFragmentState(
        isMainRoot = false,
        isNonHomeSaf = true,
        isAdded = added,
        isHidden = hidden,
        isRemoving = removing,
        isDetached = detached,
        isAtLeastStarted = started
    )

    @Test
    fun safResolutionHandlesAddHideResumeAndOverlayPopBack() {
        // Cold start before fragments attach uses fallback
        assertTrue(TikTokFocusPolicy.resolveTopSafIsHome(emptyList(), fallbackIsHome = true))
        assertFalse(TikTokFocusPolicy.resolveTopSafIsHome(emptyList(), fallbackIsHome = false))

        // Normal Home foreground
        assertTrue(TikTokFocusPolicy.resolveTopSafIsHome(listOf(mainRoot()), fallbackIsHome = false))

        // add + hide(MainRootFragment): background/resume firing MainRootFragment#onResume while hidden MUST stay non-home
        assertFalse(
            TikTokFocusPolicy.resolveTopSafIsHome(
                listOf(mainRoot(hidden = true), nonHomeSaf(hidden = false, started = true)),
                fallbackIsHome = true
            )
        )

        // Even an unknown SAF that hides MainRootFragment must not falsely report Home
        assertFalse(
            TikTokFocusPolicy.resolveTopSafIsHome(
                listOf(mainRoot(hidden = true)),
                fallbackIsHome = true
            )
        )

        // add WITHOUT hiding MainRootFragment: visible non-home SAF on top -> non-home
        assertFalse(
            TikTokFocusPolicy.resolveTopSafIsHome(
                listOf(mainRoot(hidden = false), nonHomeSaf(hidden = false, started = true)),
                fallbackIsHome = true
            )
        )

        // Pressing Back pops non-home SAF (excluded on onStop/onDestroyView) without MainRootFragment#onResume -> back to Home
        assertTrue(
            TikTokFocusPolicy.resolveTopSafIsHome(
                listOf(mainRoot(hidden = false)),
                fallbackIsHome = false
            )
        )

        // Stacked SAF (MainRoot hidden + Search visible + Detail tearing down/excluded) -> still non-home
        assertFalse(
            TikTokFocusPolicy.resolveTopSafIsHome(
                listOf(mainRoot(hidden = true), nonHomeSaf(hidden = false, started = true)),
                fallbackIsHome = true
            )
        )

        // Cached hidden non-home SAF alongside visible MainRoot -> Home (must NOT leak audio!)
        assertTrue(
            TikTokFocusPolicy.resolveTopSafIsHome(
                listOf(mainRoot(hidden = false), nonHomeSaf(hidden = true, started = true)),
                fallbackIsHome = false
            )
        )

        // Stopped, removing, detached, or unadded non-home SAF -> Home
        assertTrue(TikTokFocusPolicy.resolveTopSafIsHome(listOf(mainRoot(), nonHomeSaf(started = false)), false))
        assertTrue(TikTokFocusPolicy.resolveTopSafIsHome(listOf(mainRoot(), nonHomeSaf(removing = true)), false))
        assertTrue(TikTokFocusPolicy.resolveTopSafIsHome(listOf(mainRoot(), nonHomeSaf(detached = true)), false))
        assertTrue(TikTokFocusPolicy.resolveTopSafIsHome(listOf(mainRoot(), nonHomeSaf(added = false)), false))

        // Foreground SAF candidate check gates hidden/tearing-down fragments in onStart / onResume
        assertTrue(TikTokFocusPolicy.isForegroundSafCandidate(isHidden = false, isRemovingOrDetached = false))
        assertFalse(TikTokFocusPolicy.isForegroundSafCandidate(isHidden = true, isRemovingOrDetached = false))
        assertFalse(TikTokFocusPolicy.isForegroundSafCandidate(isHidden = false, isRemovingOrDetached = true))
    }

    @Test
    fun excludedFragmentGatingBlocksOffscreenPreloadAndAllowsVisibleScreens() {
        // Offscreen-preloaded UserProfileFragment on page 1 of MainPageFragment (userVisibleHint = false)
        assertFalse(
            TikTokFocusPolicy.shouldExcludedFragmentUnmute(
                isHiddenOrAncestorHidden = false,
                isRemovingOrDetached = false,
                userVisibleHint = false,
                topSafIsHome = true,
                isCurrentTabFeedContainer = true,
                isViewOccupyingScreen = false
            )
        )

        // Offscreen-preloaded Excluded fragment even if userVisibleHint = true (view offscreen, width = 0)
        assertFalse(
            TikTokFocusPolicy.shouldExcludedFragmentUnmute(
                isHiddenOrAncestorHidden = false,
                isRemovingOrDetached = false,
                userVisibleHint = true,
                topSafIsHome = true,
                isCurrentTabFeedContainer = true,
                isViewOccupyingScreen = false
            )
        )

        // Hidden Inbox / Profile fragment receiving onResume while on Home tab
        assertFalse(
            TikTokFocusPolicy.shouldExcludedFragmentUnmute(
                isHiddenOrAncestorHidden = true,
                isRemovingOrDetached = false,
                userVisibleHint = true,
                topSafIsHome = true,
                isCurrentTabFeedContainer = true,
                isViewOccupyingScreen = true
            )
        )

        // Active Inbox / Profile bottom tab (even before first layout pass!) unmutes without polluting excludedRoots
        assertTrue(
            TikTokFocusPolicy.shouldExcludedFragmentUnmute(
                isHiddenOrAncestorHidden = false,
                isRemovingOrDetached = false,
                userVisibleHint = true,
                topSafIsHome = true,
                isCurrentTabFeedContainer = false,
                isViewOccupyingScreen = false
            )
        )
        assertFalse(
            TikTokFocusPolicy.shouldTrackExcludedRoot(
                isHiddenOrAncestorHidden = false,
                isRemovingOrDetached = false,
                userVisibleHint = true,
                topSafIsHome = true,
                isCurrentTabFeedContainer = false,
                isViewOccupyingScreen = true
            )
        )

        // Child fragment inside non-home SAF unmutes without polluting excludedRoots
        assertTrue(
            TikTokFocusPolicy.shouldExcludedFragmentUnmute(
                isHiddenOrAncestorHidden = false,
                isRemovingOrDetached = false,
                userVisibleHint = true,
                topSafIsHome = false,
                isCurrentTabFeedContainer = true,
                isViewOccupyingScreen = false
            )
        )
        assertFalse(
            TikTokFocusPolicy.shouldTrackExcludedRoot(
                isHiddenOrAncestorHidden = false,
                isRemovingOrDetached = false,
                userVisibleHint = true,
                topSafIsHome = false,
                isCurrentTabFeedContainer = true,
                isViewOccupyingScreen = true
            )
        )

        // User genuinely swiped left onto UserProfileFragment (occupying screen while on Home tab)
        assertTrue(
            TikTokFocusPolicy.shouldExcludedFragmentUnmute(
                isHiddenOrAncestorHidden = false,
                isRemovingOrDetached = false,
                userVisibleHint = true,
                topSafIsHome = true,
                isCurrentTabFeedContainer = true,
                isViewOccupyingScreen = true
            )
        )
        assertTrue(
            TikTokFocusPolicy.shouldTrackExcludedRoot(
                isHiddenOrAncestorHidden = false,
                isRemovingOrDetached = false,
                userVisibleHint = true,
                topSafIsHome = true,
                isCurrentTabFeedContainer = true,
                isViewOccupyingScreen = true
            )
        )

        // Removing / detached Excluded fragment never unmutes
        assertFalse(
            TikTokFocusPolicy.shouldExcludedFragmentUnmute(
                isHiddenOrAncestorHidden = false,
                isRemovingOrDetached = true,
                userVisibleHint = true,
                topSafIsHome = false,
                isCurrentTabFeedContainer = false,
                isViewOccupyingScreen = true
            )
        )
    }

    @Test
    fun audioFocusPolicyCoversForegroundBackgroundSafTabsAndFollowing() {
        // Blocked Home feed in foreground -> MUTE
        assertEquals(
            AudioFocusAction.MUTE,
            TikTokFocusPolicy.evaluateAudioFocus(
                masterEnabled = true,
                mutePlayer = true,
                isMainActivityForeground = true,
                topSafIsHome = true,
                isCurrentTabFeedContainer = true,
                hasVisibleExcludedOverlay = false,
                isGateBlocked = true,
                allowFollowTab = false,
                isFollowingFocused = false
            )
        )

        // MainActivity stopped / backgrounded -> KEEP (never unmutes blocked Home, never mutes PiP/Live)
        assertEquals(
            AudioFocusAction.KEEP,
            TikTokFocusPolicy.evaluateAudioFocus(
                masterEnabled = true,
                mutePlayer = true,
                isMainActivityForeground = false,
                topSafIsHome = true,
                isCurrentTabFeedContainer = true,
                hasVisibleExcludedOverlay = false,
                isGateBlocked = true,
                allowFollowTab = false,
                isFollowingFocused = false
            )
        )

        // Master disabled or mutePlayer disabled -> UNMUTE
        assertEquals(
            AudioFocusAction.UNMUTE,
            TikTokFocusPolicy.evaluateAudioFocus(
                masterEnabled = false,
                mutePlayer = true,
                isMainActivityForeground = false,
                topSafIsHome = true,
                isCurrentTabFeedContainer = true,
                hasVisibleExcludedOverlay = false,
                isGateBlocked = true,
                allowFollowTab = false,
                isFollowingFocused = false
            )
        )

        // Non-home SAF, non-feed tab, visible Excluded screen, active break, or allowed Following -> UNMUTE
        assertEquals(
            AudioFocusAction.UNMUTE,
            TikTokFocusPolicy.evaluateAudioFocus(true, true, true, false, true, false, true, false, false)
        )
        assertEquals(
            AudioFocusAction.UNMUTE,
            TikTokFocusPolicy.evaluateAudioFocus(true, true, true, true, false, false, true, false, false)
        )
        assertEquals(
            AudioFocusAction.UNMUTE,
            TikTokFocusPolicy.evaluateAudioFocus(true, true, true, true, true, true, true, false, false)
        )
        assertEquals(
            AudioFocusAction.UNMUTE,
            TikTokFocusPolicy.evaluateAudioFocus(true, true, true, true, true, false, false, false, false)
        )
        assertEquals(
            AudioFocusAction.UNMUTE,
            TikTokFocusPolicy.evaluateAudioFocus(true, true, true, true, true, false, true, true, true)
        )
        assertEquals(
            AudioFocusAction.MUTE,
            TikTokFocusPolicy.evaluateAudioFocus(true, true, true, true, true, false, true, true, false)
        )
    }

    @Test
    fun masterDisableResumeGatingOnlyFiresOnActiveFeed() {
        assertTrue(
            TikTokFocusPolicy.shouldResumeOnMasterDisabled(
                wasMasterEnabled = true,
                isMasterEnabled = false,
                isMainActivityForeground = true,
                topSafIsHome = true,
                isCurrentTabFeedContainer = true,
                hasVisibleExcludedOverlay = false
            )
        )
        // Cold start with master already off
        assertFalse(TikTokFocusPolicy.shouldResumeOnMasterDisabled(false, false, true, true, true, false))
        // Still enabled
        assertFalse(TikTokFocusPolicy.shouldResumeOnMasterDisabled(true, true, true, true, true, false))
        // Backgrounded / non-home SAF / Inbox or Profile tab / visible Excluded overlay -> must NOT resume feed
        assertFalse(TikTokFocusPolicy.shouldResumeOnMasterDisabled(true, false, false, true, true, false))
        assertFalse(TikTokFocusPolicy.shouldResumeOnMasterDisabled(true, false, true, false, true, false))
        assertFalse(TikTokFocusPolicy.shouldResumeOnMasterDisabled(true, false, true, true, false, false))
        assertFalse(TikTokFocusPolicy.shouldResumeOnMasterDisabled(true, false, true, true, true, true))
    }

    @Test
    fun pausedEngineTrackerOnlyResumesSilencerPausedActiveEngines() {
        val tracker = PausedEngineTracker()
        val preloaded = Any()
        val feedA = Any()
        val feedB = Any()

        // Preloaded engine never requested playback -> silencing it must NOT schedule resume
        assertFalse(tracker.onSilencerPaused(preloaded))
        assertEquals(0, tracker.pausedCount())
        assertTrue(tracker.drainEnginesToResume().isEmpty())

        // Feed A requested playback and was paused by silencer -> tracked
        tracker.onPlaybackRequested(feedA)
        assertTrue(tracker.onSilencerPaused(feedA))
        assertEquals(1, tracker.pausedCount())

        // Host pauses/stops Feed A (e.g., tab switch / scroll) -> must NOT resume later
        tracker.onHostPausedOrStopped(feedA)
        assertEquals(0, tracker.pausedCount())
        assertTrue(tracker.drainEnginesToResume().isEmpty())

        // Feed A then Feed B requested playback & silenced -> drained newest-first, cleared after drain
        tracker.onPlaybackRequested(feedA)
        assertTrue(tracker.onSilencerPaused(feedA))
        tracker.onPlaybackRequested(feedB)
        assertTrue(tracker.onSilencerPaused(feedB))
        assertEquals(listOf(feedB, feedA), tracker.drainEnginesToResume())
        assertEquals(0, tracker.pausedCount())
        assertTrue(tracker.drainEnginesToResume().isEmpty())

        // Released engine is removed and never resumed
        tracker.onPlaybackRequested(feedB)
        assertTrue(tracker.onSilencerPaused(feedB))
        tracker.onReleased(feedB)
        assertEquals(0, tracker.pausedCount())
        assertTrue(tracker.drainEnginesToResume().isEmpty())
    }
}
