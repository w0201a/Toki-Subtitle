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
}
