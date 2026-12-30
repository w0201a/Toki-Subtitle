package io.github.meiyongai.toki.subtitle.hook

import org.junit.Assert.*
import org.junit.Test

class HostHomeGestureTest {
    @Test fun homeWinsEvenWhenTheCaptionHitBoxOverlapsAndTheHoldOnlyOpensOnce() {
        val gesture = HostHomeGesture()
        assertFalse(gesture.down(true) { error("Home must skip the subtitle lookup") })
        assertTrue(gesture.waiting)
        gesture.move(3f, -4f, 5)
        assertTrue(gesture.claim(true))
        assertFalse(gesture.claim(true))
        assertTrue(gesture.opened)
        assertTrue(gesture.finish())
        assertFalse(gesture.opened)
    }

    @Test fun nativeTapAndOtherTabsRemainAvailable() {
        val gesture = HostHomeGesture()
        assertFalse(gesture.down(true) { true })
        assertFalse(gesture.finish())
        assertFalse(gesture.claim(true))
        assertFalse(gesture.down(false) { false })
        assertFalse(gesture.claim(true))
        assertFalse(gesture.finish())
    }

    @Test fun moveBeyondSlopOrLostHomePreventsALateHold() {
        val gesture = HostHomeGesture()
        gesture.down(true) { false }
        gesture.move(4f, 4f, 5)
        gesture.move(0f, 0f, 5)
        assertFalse(gesture.claim(true))
        assertFalse(gesture.finish())
        gesture.down(true) { false }
        assertFalse(gesture.claim(false))
        assertFalse(gesture.claim(true))
        assertFalse(gesture.finish())
    }

    @Test fun leavingHomeByTwoPixelsCancelsTheHoldEvenAfterReturningInsideSlop() {
        val gesture = HostHomeGesture()
        gesture.down(true) { error("Subtitle must not steal Home") }
        gesture.move(2f, 0f, 8, insideHome = false)
        gesture.move(0f, 0f, 8, insideHome = true)
        assertFalse(gesture.waiting)
        assertFalse(gesture.claim(true))
        assertFalse(gesture.finish())
        gesture.down(true) { false }
        gesture.move(2f, 0f, 8, insideHome = true)
        assertTrue(gesture.claim(true))
        assertTrue(gesture.finish())
    }

    @Test fun subtitleDragKeepsCaptureAcrossHomeAndNextGestureCanStillOpenSettings() {
        val gesture = HostHomeGesture()
        assertTrue(gesture.down(false) { true })
        gesture.move(50f, 500f, 5)
        assertTrue(gesture.subtitle)
        assertFalse(gesture.claim(true))
        assertTrue(gesture.finish())
        assertFalse(gesture.down(true) { true })
        assertTrue(gesture.claim(true))
        assertTrue(gesture.finish())
    }

    @Test fun anotherPageDoesNotCancelAPendingHomeHold() {
        val home = HostHomeGesture()
        val player = HostHomeGesture()
        home.down(true) { false }
        player.down(false) { true }
        assertTrue(player.finish())
        assertTrue(home.claim(true))
    }

    @Test fun localizedLabelsAcceptAccessibilitySelectionButNotPartialMatches() {
        for (value in listOf("首页，已选中", "首頁", "Home, selected", "ホーム", "Beranda", "Inicio", "Accueil"))
            assertTrue(value, HostHomeGesture.label(value))
        for (value in listOf("首页推荐", "个人主页", "Homepage", "home sweet home", "Profile", "", null))
            assertFalse(HostHomeGesture.label(value))
    }

    @Test fun navigationBandIncludesSystemBarAndRejectsExcessiveInsets() {
        assertEquals(704f, HostHomeGesture.navigationTop(800, 0, 1f), 0f)
        assertEquals(656f, HostHomeGesture.navigationTop(800, 48, 1f), 0f)
        assertEquals(608f, HostHomeGesture.navigationTop(800, 640, 1f), 0f)
        assertEquals(1312f, HostHomeGesture.navigationTop(1600, 96, 2f), 0f)
    }
}
