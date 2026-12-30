package io.github.meiyongai.toki.subtitle.hook

import org.junit.Assert.*
import org.junit.Test

class SubtitleTouchPolicyTest {
    @Test fun positionIsRelativeToThePlayerAndShortCaptionsAreReachable() {
        fun hit(screenX: Float, screenY: Float) = SubtitleTouchPolicy.contains(screenX - 30, screenY - 110,
            100, 200, 20, 24, 1080, 1900, 2f)
        assertTrue(hit(140f, 322f))
        assertTrue(hit(140f, 280f))
        assertFalse(hit(140f, 260f))
        assertFalse(hit(140f, 212f))
    }
    @Test fun neverClaimOutsideThePlayerOrEmptyBounds() {
        assertFalse(SubtitleTouchPolicy.contains(-1f, 20f, 0, 0, 10, 20, 360, 640, 3f))
        assertFalse(SubtitleTouchPolicy.contains(350f, 640f, 345, 620, 15, 20, 360, 640, 3f))
        assertFalse(SubtitleTouchPolicy.contains(50f, 50f, 50, 50, 0, 0, 360, 640, 3f))
    }
    @Test fun stationaryHoldSurvivesJitterAndDragCancelsHold() {
        assertFalse(SubtitleTouchPolicy.moved(6f, -8f, 10))
        assertTrue(SubtitleTouchPolicy.moved(-7f, 8f, 10))
    }

    @Test fun reflowOrCueGapDoesNotRepeatTheDownHitTest() {
        val page = Any()
        assertTrue(SubtitleTouchPolicy.contains(50f, 220f, 40, 200, 250, 64, 360, 640, 1f))
        val gesture = SubtitleTouchPolicy.Capture(page)
        assertFalse(gesture.move(2f, -3f, 10))
        assertFalse(SubtitleTouchPolicy.contains(50f, 220f, 145, 228, 70, 36, 360, 640, 1f))
        assertTrue(gesture.canHold(page))
        assertFalse(gesture.canHold(null))
        assertFalse(gesture.canHold(Any()))
    }

    @Test fun dragRemainsADragAfterReturningToStartAndNeverTransfersToAnotherPage() {
        val page = Any()
        val gesture = SubtitleTouchPolicy.Capture(page)
        assertTrue(gesture.move(0f, 11f, 10))
        assertFalse(gesture.move(0f, 0f, 10))
        assertTrue(gesture.moved)
        assertFalse(gesture.canHold(page))
        assertTrue(gesture.owns(page))
        assertFalse(gesture.owns(Any()))
        assertFalse(gesture.owns(null))
    }

    @Test fun delayedDragAfterHoldDeadlineStillWinsOverSettings() {
        val page = Any()
        val drag = SubtitleTouchPolicy.Capture(page)
        assertTrue(drag.move(0f, -65f, 10))
        assertFalse(drag.openOnRelease(page, 1250, 500))
        assertFalse(drag.move(0f, 0f, 10))
        assertFalse(drag.openOnRelease(page, 1500, 500))
    }

    @Test fun onlyStationaryHoldReleasedOnOriginalPageOpensSettings() {
        val page = Any()
        val press = SubtitleTouchPolicy.Capture(page)
        assertFalse(press.move(3f, 4f, 8))
        assertFalse(press.openOnRelease(page, 499, 500))
        assertTrue(press.openOnRelease(page, 500, 500))
        assertFalse(press.openOnRelease(null, 800, 500))
        assertFalse(press.openOnRelease(Any(), 800, 500))
    }
}
