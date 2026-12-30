package io.github.meiyongai.toki.subtitle.hook

import android.view.View
import org.junit.Assert.*
import org.junit.Test

class StatusBarHookTest {
    private val live = "com.ss.android.ugc.aweme.live.LivePlayActivity"
    private fun hide(name: String, enabled: Boolean = true, tab: String = "HOME",
                     profile: Boolean = false, paused: Boolean = false) =
        StatusBarHook.shouldHideStatusBar(name, enabled, tab, profile, paused)

    @Test fun retryPolicyStopsAfterBoundedAttemptsAndCanReset() {
        val policy = StatusBarRetryPolicy(maxAttempts = 3, baseDelayMs = 25L)
        assertEquals(25L, policy.nextDelayMs())
        assertEquals(50L, policy.nextDelayMs())
        assertEquals(75L, policy.nextDelayMs())
        assertNull(policy.nextDelayMs())
        policy.reset()
        assertEquals(25L, policy.nextDelayMs())
    }

    @Test fun liveHidesRegardlessOfBackgroundFeedState() {
        for (tab in listOf("HOME", "USER", "NOTIFICATION")) {
            for (profile in listOf(false, true)) for (paused in listOf(false, true)) {
                assertTrue(hide(live, tab = tab, profile = profile, paused = paused))
            }
        }
    }

    @Test fun disabledOptionShowsStatusBarOnLiveAndFeed() {
        for (name in listOf(live, "com.ss.android.ugc.aweme.main.MainActivity", "com.ss.android.ugc.aweme.detail.ui.DetailActivity")) {
            assertFalse(hide(name, enabled = false))
        }
    }

    @Test fun returningFromLivePreservesFeedPauseAndProfilePolicy() {
        val main = "com.ss.android.ugc.aweme.main.MainActivity"
        assertTrue(hide(main))
        assertFalse(hide(main, paused = true))
        assertFalse(hide(main, profile = true))
        assertFalse(hide(main, tab = "USER"))
        assertTrue(hide("com.ss.android.ugc.aweme.detail.ui.DetailActivity"))
        assertFalse(hide("com.ss.android.ugc.aweme.detail.ui.DetailActivity", paused = true))
    }

    @Test fun liveSettingsAndUnrelatedLivePagesRemainVisible() {
        for (name in listOf("com.ss.android.ugc.aweme.live.LiveSettingActivity",
            "com.ss.android.ugc.aweme.live.LiveContainerActivity",
            "com.ss.android.ugc.aweme.live.LiveBroadcastActivity", "example.LivePlayActivity")) {
            assertFalse(hide(name))
        }
    }

    @Test fun legacyHideAddsOnlyOwnedFlagsAndRestoresThem() {
        val window = StatusBarWindow()
        val base = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        val hidden = window.legacyFlags(base, true)
        assertTrue(hidden and View.SYSTEM_UI_FLAG_FULLSCREEN != 0)
        assertTrue(hidden and View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY != 0)
        assertEquals(base, window.legacyFlags(hidden, false))
    }

    @Test fun legacyRestoreKeepsFlagsAddedByTheHostWhileHidden() {
        val window = StatusBarWindow()
        val base = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        val hidden = window.legacyFlags(base, true)
        val hostChanged = hidden or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        val restored = window.legacyFlags(hostChanged, false)
        assertEquals(View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR, restored)
    }

    @Test fun legacyAlreadyFullscreenIsNotClaimedOrChanged() {
        val window = StatusBarWindow()
        val fullscreen = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        assertEquals(fullscreen, window.legacyFlags(fullscreen, true))
        assertEquals(fullscreen, window.legacyFlags(fullscreen, false))
    }

    @Test fun visibleProgressRecoversAfterEachSelectionEvenWhenFrameArrivedFirst() {
        val feed = StatusBarPlayback().apply { resumed = true }
        var previous = Any()
        feed.play(previous)
        repeat(5) { index ->
            val current = Any()
            val now = index * 120L
            feed.firstFrame(current)
            feed.select(current)
            assertTrue(feed.paused)
            assertFalse(feed.progress(previous, now) { true })
            assertFalse(feed.progress(current, now) { false })
            assertTrue(feed.progress(current, now + 1) { true })
            feed.pause(previous)
            feed.release(previous)
            assertFalse(feed.paused)
            previous = current
        }
    }

    @Test fun continuousSelectionKeepsExistingHideUntilFrameOrDeadline() {
        val feed = StatusBarPlayback().apply { resumed = true }
        val window = StatusBarWindow()
        val base = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        var flags = base
        fun sync() { flags = window.legacyFlags(flags, feed.hideForPlayback(true)) }
        val first = Any()
        val next = Any()
        feed.select(first)
        sync()
        assertEquals(base, flags)
        feed.play(first)
        sync()
        val hidden = flags
        assertTrue(hidden and View.SYSTEM_UI_FLAG_FULLSCREEN != 0)
        feed.firstFrame(next)
        feed.select(next)
        feed.pause(first)
        feed.release(first)
        sync()
        assertTrue(feed.transitioning)
        assertEquals(hidden, flags)
        assertTrue(feed.progress(next, 10) { true })
        sync()
        assertFalse(feed.transitioning)
        feed.expireTransition()
        sync()
        assertEquals(hidden, flags)
        feed.release(next)
        sync()
        assertTrue(feed.transitioning)
        assertEquals(hidden, flags)
        feed.select(Any())
        sync()
        assertEquals(hidden, flags)
        feed.expireTransition()
        sync()
        assertFalse(feed.transitioning)
        assertEquals(base, flags)
    }

    @Test fun pauseFailureOrIneligiblePageEndsTransitionImmediately() {
        for (paused in listOf(true, false)) {
            val feed = StatusBarPlayback()
            val first = Any()
            val next = Any()
            feed.play(first)
            assertTrue(feed.hideForPlayback(true))
            feed.select(next)
            assertTrue(feed.hideForPlayback(true))
            if (paused) feed.pause(next)
            assertFalse(feed.hideForPlayback(eligible = paused))
            assertFalse(feed.transitioning)
            assertFalse(feed.hideForPlayback(true))
        }
    }

    @Test fun afterReleaseOnlyVisibleNewCardCanRecoverWithoutSelection() {
        val feed = StatusBarPlayback().apply { resumed = true }
        val first = Any()
        val second = Any()
        val next = Any()
        assertTrue(feed.progress(first, 0) { true })
        feed.select(second)
        feed.play(second)
        feed.release(second)
        feed.firstFrame(next)
        feed.play(second)
        assertTrue(feed.empty())
        assertFalse(feed.progress(first, 1) { true })
        assertFalse(feed.progress(second, 2) { true })
        assertFalse(feed.progress(next, 3) { false })
        assertTrue(feed.empty())
        assertTrue(feed.progress(next, 4) { true })
        assertTrue(feed.owns(next))
        feed.pause(next)
        assertFalse(feed.progress(next, 505) { true })
        feed.select(first)
        assertTrue(feed.progress(first, 506) { true })
    }

    @Test fun visibleProgressReplacesAnOffscreenCachedOwnerWithoutSelectionOrUnbind() {
        for (paused in listOf(true, false)) {
            val feed = StatusBarPlayback().apply { resumed = true }
            var previous = Any()
            assertTrue(feed.progress(previous, 0) { true })
            assertTrue(feed.hideForPlayback(true))
            repeat(4) { index ->
                val next = Any()
                if (paused) {
                    feed.pause(previous)
                    assertFalse(feed.hideForPlayback(true))
                }
                feed.play(next)
                feed.firstFrame(next)
                assertTrue(feed.owns(previous))
                // The old card's throttle must not delay a new visible card.
                assertTrue(feed.progress(next, index * 50L + 1, previousOffscreen = { it === previous }) { true })
                assertTrue(feed.owns(next))
                assertTrue(feed.hideForPlayback(true))
                feed.pause(previous)
                feed.release(previous)
                assertFalse(feed.progress(previous, index * 50L + 2, previousOffscreen = { true }) { true })
                assertTrue(feed.owns(next))
                assertFalse(feed.paused)
                previous = next
            }
        }
    }

    @Test fun unselectedProgressCannotStealFromVisiblePausedOrNewlySelectedCards() {
        val feed = StatusBarPlayback().apply { resumed = true }
        val current = Any()
        val next = Any()
        feed.play(current)
        feed.pause(current)
        assertFalse(feed.progress(current, 1000, previousOffscreen = { true }) { true })
        assertFalse(feed.progress(next, 1001, previousOffscreen = { error("hidden candidate") }) { false })
        assertFalse(feed.progress(next, 1002, previousOffscreen = { false }) { true })
        assertFalse(feed.progress(next, 1003) { true })
        assertTrue(feed.owns(current))
        assertTrue(feed.paused)
        feed.resumed = false
        assertFalse(feed.progress(next, 1004, previousOffscreen = { true }) { true })
        feed.resumed = true
        feed.select(next)
        assertFalse(feed.progress(Any(), 1005, previousOffscreen = { true }) { true })
        assertTrue(feed.owns(next))
        assertTrue(feed.paused)
        assertTrue(feed.progress(next, 1006) { true })
    }

    @Test fun trailingProgressCannotUndoPauseFailureReleaseOrLeavingThePage() {
        val feed = StatusBarPlayback()
        val card = Any()
        assertFalse(feed.progress(card, 0) { true })
        feed.resumed = true
        assertFalse(feed.progress(card, 1) { false })
        assertTrue(feed.empty())
        assertTrue(feed.progress(card, 2) { true })
        feed.pause(card)
        assertFalse(feed.progress(card, 510) { true })
        assertTrue(feed.paused)
        feed.play(card)
        assertTrue(feed.progress(card, 530) { true })
        feed.release(card)
        assertFalse(feed.progress(card, 1040) { true })
        assertTrue(feed.empty())
        feed.select(card)
        feed.resumed = false
        assertFalse(feed.progress(card, 1200) { true })
        assertTrue(feed.paused)
    }

    @Test fun playbackRechecksAreThrottledAndRepairOnlyOwnedFlags() {
        val feed = StatusBarPlayback().apply { resumed = true }
        val card = Any()
        val window = StatusBarWindow()
        val base = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        assertTrue(feed.progress(card, 0) { true })
        val hidden = window.legacyFlags(base, true)
        assertFalse(feed.progress(card, 499) { error("unnecessary visibility check") })
        assertTrue(feed.progress(card, 500) { true })
        val light = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        val repaired = window.legacyFlags((hidden and View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY.inv()) or light, true)
        assertEquals(hidden or light, repaired)
        assertTrue(feed.progress(card, 1000) { true })
        assertEquals(hidden or light, window.legacyFlags(base or light, true))
        assertEquals(base or light, window.legacyFlags(hidden or light, false))
    }

    @Test fun legacyReapplyRespectsNavigationModeChangesWhilePlaying() {
        for (mode in listOf(View.SYSTEM_UI_FLAG_HIDE_NAVIGATION, View.SYSTEM_UI_FLAG_IMMERSIVE)) {
            for (preservePrevious in listOf(false, true)) {
                val window = StatusBarWindow()
                val hidden = window.legacyFlags(0, true)
                val current = if (preservePrevious) hidden or mode else mode
                val reapplied = window.legacyFlags(current, true)
                assertEquals(mode or View.SYSTEM_UI_FLAG_FULLSCREEN, reapplied)
                assertEquals(mode, window.legacyFlags(reapplied, false))
            }
        }
    }

    @Test fun legacyHostStickyModeAndOtherWindowsRemainIndependent() {
        val hostSticky = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        val first = StatusBarWindow()
        val second = StatusBarWindow()
        val firstHidden = first.legacyFlags(hostSticky, true)
        val secondHidden = second.legacyFlags(0, true)
        val withNavigationHidden = first.legacyFlags(firstHidden or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION, true)
        assertEquals(hostSticky or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION, first.legacyFlags(withNavigationHidden, false))
        assertEquals(0, second.legacyFlags(secondHidden, false))
    }

    @Test fun delayedFirstFrameAfterPauseOrUnbindCannotRestartPlayback() {
        val feed = StatusBarPlayback()
        val card = Any()
        feed.select(card)
        feed.pause(card)
        feed.firstFrame(card)
        assertTrue(feed.paused)
        feed.play(card)
        assertFalse(feed.paused)
        feed.release(card)
        feed.firstFrame(card)
        assertTrue(feed.empty())
        assertTrue(feed.paused)
        feed.select(card)
        feed.firstFrame(card)
        assertFalse(feed.paused)
    }

    @Test fun staleCardEventsDoNotChangeTheCurrentWindowOrOtherPlayback() {
        val feed = StatusBarPlayback()
        val detail = StatusBarPlayback()
        val previous = Any()
        val current = Any()
        feed.play(previous)
        detail.play(previous)
        feed.select(current)
        feed.firstFrame(previous)
        feed.play(previous)
        assertTrue(feed.paused)
        feed.play(current)
        feed.pause(previous)
        feed.release(previous)
        assertFalse(feed.paused)
        feed.release(current)
        assertTrue(feed.paused)
        assertFalse(detail.paused)
    }

    @Test fun playbackCutoutUsesOnlyTheTopShortEdgeAndRestoresTheHostPolicy() {
        val w = StatusBarWindow()
        assertEquals(0, w.cutoutMode(0, true, true, 0))
        assertEquals(0, w.cutoutMode(0, true, false, 60))
        assertEquals(2, w.cutoutMode(2, true, true, 60))
        assertEquals(1, w.cutoutMode(1, false, true, 0))
        repeat(3) {
            assertEquals(1, w.cutoutMode(0, true, true, 60))
            assertEquals(1, w.cutoutMode(1, true, true, 0))
            assertEquals(0, w.cutoutMode(1, false, true, 0))
        }
        assertEquals(1, w.cutoutMode(0, true, true, 60))
        assertEquals(0, w.cutoutMode(1, true, false, 0))
        assertEquals(1, w.cutoutMode(0, true, true, 60))
        assertEquals(2, w.cutoutMode(2, false, true, 0))
        val flags = w.legacyFlags(0, true)
        assertTrue(flags and View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN != 0)
        assertEquals(0, w.legacyFlags(flags, false))
    }
}
