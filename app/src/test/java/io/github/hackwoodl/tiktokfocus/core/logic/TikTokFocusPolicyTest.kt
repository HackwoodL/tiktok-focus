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
        assertTrue(TikTokFocusPolicy.resolveTopSafIsHome(fragmentManagerSnapshots = emptyList(), fallbackIsHome = true))
        assertFalse(TikTokFocusPolicy.resolveTopSafIsHome(fragmentManagerSnapshots = emptyList(), fallbackIsHome = false))

        // Normal Home foreground
        assertTrue(TikTokFocusPolicy.resolveTopSafIsHome(fragmentManagerSnapshots = listOf(mainRoot()), fallbackIsHome = false))

        // add + hide(MainRootFragment): background/resume firing MainRootFragment#onResume while hidden MUST stay non-home
        assertFalse(
            TikTokFocusPolicy.resolveTopSafIsHome(
                fragmentManagerSnapshots = listOf(mainRoot(hidden = true), nonHomeSaf(hidden = false, started = true)),
                fallbackIsHome = true
            )
        )

        // Even an unknown SAF that hides MainRootFragment must not falsely report Home
        assertFalse(
            TikTokFocusPolicy.resolveTopSafIsHome(
                fragmentManagerSnapshots = listOf(mainRoot(hidden = true)),
                fallbackIsHome = true
            )
        )

        // add WITHOUT hiding MainRootFragment: visible non-home SAF on top -> non-home
        assertFalse(
            TikTokFocusPolicy.resolveTopSafIsHome(
                fragmentManagerSnapshots = listOf(mainRoot(hidden = false), nonHomeSaf(hidden = false, started = true)),
                fallbackIsHome = true
            )
        )

        // Pressing Back pops non-home SAF (excluded on onStop/onDestroyView) without MainRootFragment#onResume -> back to Home
        assertTrue(
            TikTokFocusPolicy.resolveTopSafIsHome(
                fragmentManagerSnapshots = listOf(mainRoot(hidden = false)),
                fallbackIsHome = false
            )
        )

        // Stacked SAF (MainRoot hidden + Search visible + Detail tearing down/excluded) -> still non-home
        assertFalse(
            TikTokFocusPolicy.resolveTopSafIsHome(
                fragmentManagerSnapshots = listOf(mainRoot(hidden = true), nonHomeSaf(hidden = false, started = true)),
                fallbackIsHome = true
            )
        )

        // Cached hidden non-home SAF alongside visible MainRoot -> Home (must NOT leak audio!)
        assertTrue(
            TikTokFocusPolicy.resolveTopSafIsHome(
                fragmentManagerSnapshots = listOf(mainRoot(hidden = false), nonHomeSaf(hidden = true, started = true)),
                fallbackIsHome = false
            )
        )

        // Stopped, removing, detached, or unadded non-home SAF in FragmentManager -> Home
        assertTrue(TikTokFocusPolicy.resolveTopSafIsHome(fragmentManagerSnapshots = listOf(mainRoot(), nonHomeSaf(started = false)), fallbackIsHome = false))
        assertTrue(TikTokFocusPolicy.resolveTopSafIsHome(fragmentManagerSnapshots = listOf(mainRoot(), nonHomeSaf(removing = true)), fallbackIsHome = false))
        assertTrue(TikTokFocusPolicy.resolveTopSafIsHome(fragmentManagerSnapshots = listOf(mainRoot(), nonHomeSaf(detached = true)), fallbackIsHome = false))
        assertTrue(TikTokFocusPolicy.resolveTopSafIsHome(fragmentManagerSnapshots = listOf(mainRoot(), nonHomeSaf(added = false)), fallbackIsHome = false))

        // Foreground SAF candidate check gates hidden/tearing-down fragments in onStart / onResume
        assertTrue(TikTokFocusPolicy.isForegroundSafCandidate(isHidden = false, isRemovingOrDetached = false))
        assertFalse(TikTokFocusPolicy.isForegroundSafCandidate(isHidden = true, isRemovingOrDetached = false))
        assertFalse(TikTokFocusPolicy.isForegroundSafCandidate(isHidden = false, isRemovingOrDetached = true))
    }

    @Test
    fun navigationSceneSafStackHandlesBackgroundResumeAndStackedBackPop() {
        // Real TikTok v47.9.3 SAFTikTokActivity#onStart / onResume order:
        // Activity#onStart & onResume fire BEFORE sceneLifecycleDispatcher restarts DetailSafRootFragment!
        // MainRoot is NOT hidden (only stopped) and Detail is still CREATED (started = false),
        // yet NavigationScene stack [MainRoot, Detail] MUST immediately resolve non-home (false).
        assertFalse(
            TikTokFocusPolicy.resolveTopSafIsHome(
                navStackBottomToTop = listOf(
                    mainRoot(hidden = false, started = false),
                    nonHomeSaf(hidden = false, started = false)
                ),
                fragmentManagerSnapshots = emptyList(),
                fallbackIsHome = true
            )
        )

        // Stacked SAF [MainRoot, Search, Detail] -> pressing Back pops Detail (excluded during Detail#onStop):
        // Remaining NavigationScene stack [MainRoot, Search(started = false)] MUST stay non-home with zero mute glitch!
        assertFalse(
            TikTokFocusPolicy.resolveTopSafIsHome(
                navStackBottomToTop = listOf(
                    mainRoot(hidden = false, started = false),
                    nonHomeSaf(hidden = false, started = false)
                ),
                fragmentManagerSnapshots = emptyList(),
                fallbackIsHome = true
            )
        )

        // Pressing Back from Search pops Search (excluded during Search#onStop):
        // Remaining NavigationScene stack [MainRoot] MUST resolve Home immediately to re-mute!
        assertTrue(
            TikTokFocusPolicy.resolveTopSafIsHome(
                navStackBottomToTop = listOf(mainRoot(hidden = false, started = false)),
                fragmentManagerSnapshots = emptyList(),
                fallbackIsHome = false
            )
        )

        // Cached hidden or removing non-home SAF on top of NavigationScene is ignored -> resolves to MainRoot underneath
        assertTrue(
            TikTokFocusPolicy.resolveTopSafIsHome(
                navStackBottomToTop = listOf(mainRoot(hidden = false), nonHomeSaf(hidden = true)),
                fragmentManagerSnapshots = emptyList(),
                fallbackIsHome = false
            )
        )
        assertTrue(
            TikTokFocusPolicy.resolveTopSafIsHome(
                navStackBottomToTop = listOf(mainRoot(hidden = false), nonHomeSaf(removing = true)),
                fragmentManagerSnapshots = emptyList(),
                fallbackIsHome = false
            )
        )

        // Hybrid: NavigationScene top is MainRoot, but an active non-home SAF was overlaid via FragmentManager -> non-home
        assertFalse(
            TikTokFocusPolicy.resolveTopSafIsHome(
                navStackBottomToTop = listOf(mainRoot(hidden = false)),
                fragmentManagerSnapshots = listOf(nonHomeSaf(hidden = false, started = true)),
                fallbackIsHome = true
            )
        )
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
            TikTokFocusPolicy.shouldTrackExcludedCandidate(
                isHiddenOrAncestorHidden = false,
                isRemovingOrDetached = false,
                topSafIsHome = true,
                isCurrentTabFeedContainer = false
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
            TikTokFocusPolicy.shouldTrackExcludedCandidate(
                isHiddenOrAncestorHidden = false,
                isRemovingOrDetached = false,
                topSafIsHome = false,
                isCurrentTabFeedContainer = true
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
            TikTokFocusPolicy.shouldTrackExcludedCandidate(
                isHiddenOrAncestorHidden = false,
                isRemovingOrDetached = false,
                topSafIsHome = true,
                isCurrentTabFeedContainer = true
            )
        )
        // Hidden or removing Excluded fragment is never tracked as a candidate
        assertFalse(
            TikTokFocusPolicy.shouldTrackExcludedCandidate(
                isHiddenOrAncestorHidden = true,
                isRemovingOrDetached = false,
                topSafIsHome = true,
                isCurrentTabFeedContainer = true
            )
        )
        assertFalse(
            TikTokFocusPolicy.shouldTrackExcludedCandidate(
                isHiddenOrAncestorHidden = false,
                isRemovingOrDetached = true,
                topSafIsHome = true,
                isCurrentTabFeedContainer = true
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

        // Preloaded engine never requested playback -> silencing it must NOT schedule resume or trigger periodic pause
        assertFalse(tracker.shouldSilencerPause(preloaded))
        assertFalse(tracker.isAlreadyPausedBySilencer(preloaded))
        assertFalse(tracker.onSilencerPaused(preloaded))
        assertEquals(0, tracker.pausedCount())
        assertTrue(tracker.drainEnginesToResume().isEmpty())

        // Feed A requested playback -> shouldSilencerPause is true until paused, then false (no 500ms pause spam)
        tracker.onPlaybackRequested(feedA)
        assertTrue(tracker.shouldSilencerPause(feedA))
        assertTrue(tracker.onSilencerPaused(feedA))
        assertFalse(tracker.shouldSilencerPause(feedA))
        assertTrue(tracker.isAlreadyPausedBySilencer(feedA))
        assertEquals(1, tracker.pausedCount())

        // If TikTok re-requests playback on Feed A while muted, shouldSilencerPause flips back to true
        tracker.onPlaybackRequested(feedA)
        assertTrue(tracker.shouldSilencerPause(feedA))
        assertTrue(tracker.onSilencerPaused(feedA))
        assertFalse(tracker.shouldSilencerPause(feedA))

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

    @Test
    fun bottomBarVisibilityGuardOnlyActivatesOnBlockedHomeAndRespectsBarSize() {
        // Blocked Home feed -> MUST keep bottom bar container visible
        assertTrue(
            TikTokFocusPolicy.shouldEnsureBottomBarVisible(
                masterEnabled = true,
                isMainActivityForeground = true,
                topSafIsHome = true,
                isCurrentTabFeedContainer = true,
                hasVisibleExcludedOverlay = false,
                isGateBlocked = true
            )
        )
        // Take a Break (not blocked) -> allow TikTok clear mode / animations natively
        assertFalse(
            TikTokFocusPolicy.shouldEnsureBottomBarVisible(
                masterEnabled = true,
                isMainActivityForeground = true,
                topSafIsHome = true,
                isCurrentTabFeedContainer = true,
                hasVisibleExcludedOverlay = false,
                isGateBlocked = false
            )
        )
        // Master disabled, backgrounded, non-home SAF, Inbox/Profile tab, or Excluded overlay -> false
        assertFalse(TikTokFocusPolicy.shouldEnsureBottomBarVisible(false, true, true, true, false, true))
        assertFalse(TikTokFocusPolicy.shouldEnsureBottomBarVisible(true, false, true, true, false, true))
        assertFalse(TikTokFocusPolicy.shouldEnsureBottomBarVisible(true, true, false, true, false, true))
        assertFalse(TikTokFocusPolicy.shouldEnsureBottomBarVisible(true, true, true, false, false, true))
        assertFalse(TikTokFocusPolicy.shouldEnsureBottomBarVisible(true, true, true, true, true, true))

        // Bar-sized container bounds: 150px bar on 2400px screen -> true; 2400px VideoSeekBarMaskView -> false
        assertTrue(TikTokFocusPolicy.isBottomBarSizedContainer(150, 2400))
        assertTrue(TikTokFocusPolicy.isBottomBarSizedContainer(528, 2400))
        assertFalse(TikTokFocusPolicy.isBottomBarSizedContainer(2400, 2400))
        assertFalse(TikTokFocusPolicy.isBottomBarSizedContainer(800, 2400))
        assertFalse(TikTokFocusPolicy.isBottomBarSizedContainer(0, 2400))
        assertFalse(TikTokFocusPolicy.isBottomBarSizedContainer(-1, 2400))
    }
}
