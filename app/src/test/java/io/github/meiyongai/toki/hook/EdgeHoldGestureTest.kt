package io.github.meiyongai.toki.subtitle.hook

import io.github.meiyongai.toki.subtitle.hook.EdgeHoldGesture.Change
import org.junit.Assert.*
import org.junit.Test

class EdgeHoldGestureTest {
    @Test fun newModeActivatesWithoutOldModeOrFixedSpeed() {
        val values = mapOf("edge_hold_speed_enabled" to true)
        val snap = io.github.meiyongai.toki.subtitle.provider.ConfigSnapshot(
            io.github.meiyongai.toki.subtitle.provider.ConfigSchema.validate(values))
        val plan = HostFeaturePlan(snap)
        assertEquals(setOf("HoldSpeedGestureHook"), plan.directHostFeatures)
        assertTrue(plan.apply(snap).boolean("edge_hold_speed_enabled"))
        assertFalse(plan.apply(snap).boolean("hold_speed_down_lock_enabled"))
        assertFalse(plan.apply(snap).boolean("fixed_speed_enabled"))
    }
    @Test fun bothEdgesBeginAtTwoAndMoveVerticallyThroughTheThreeRates() {
        for (edge in listOf(10f, 1070f)) {
            val g = EdgeHoldGesture(edge, 500f, 1000, 40f)
            assertEquals(2f, g.speed)
            assertEquals(Change.NONE, g.move(edge, 539f, 1010))
            assertEquals(Change.RATE, g.move(edge, 540f, 1020))
            assertEquals(1.5f, g.speed)
            assertEquals(Change.RATE, g.move(edge, 500f, 1025))
            assertEquals(2f, g.speed)
            assertEquals(Change.RATE, g.move(edge, 460f, 1030))
            assertEquals(3f, g.speed)
            assertEquals(Change.NONE, g.move(edge, 420f, 1040))
            assertEquals(Change.LOCK, g.move(edge + 50, 420f, 1050))
            assertTrue(g.locked)
            assertFalse(g.reversed)
        }
    }
    @Test fun immediateSwipeIsExclusiveAndCannotToggleTwiceOnOneStroke() {
        for (sign in listOf(-1, 1)) {
            val g = EdgeHoldGesture(0f, 0f, 250, 40f)
            assertEquals(Change.REVERSE, g.move(sign * 40f, 1f, 650))
            assertTrue(g.reversed)
            assertFalse(g.locked)
            assertEquals(Change.NONE, g.move(sign * 180f, 2f, 705))
            assertEquals(Change.RATE, g.move(sign * 180f, -41f, 790))
            assertEquals(3f, g.speed)
            assertEquals(Change.LOCK, g.move(sign * 100f, -41f, 840))
            assertTrue(g.locked)
            assertEquals(Change.LOCK, g.move(sign * 150f, -41f, 900))
            assertFalse(g.locked)
            assertTrue(g.reversed)
        }
    }
    @Test fun stableHoldLocksAndALockedHoldAlwaysUnlocksFirst() {
        val g = EdgeHoldGesture(0f, 0f, 0, 60f)
        assertEquals(Change.LOCK, g.move(60f, 0f, 401))
        assertTrue(g.locked)
        val next = EdgeHoldGesture(0f, 0f, 900, 60f, 1.5f, true, true)
        assertEquals(Change.LOCK, next.move(-60f, 0f, 905))
        assertTrue(next.reversed)
        assertFalse(next.locked)
        assertEquals(1.5f, next.speed)
    }
    @Test fun failedReverseNeverBecomesALockOrASeek() {
        val g = EdgeHoldGesture(0f, 0f, 0, 60f)
        assertEquals(Change.NONE, g.move(64f, 61f, 10))
        assertEquals(Change.NONE, g.move(Float.NaN, 0f, 15))
        assertEquals(Change.REVERSE, g.move(80f, 0f, 120))
        g.rejectReverse()
        assertFalse(g.reversed)
        assertFalse(g.locked)
        assertEquals(2f, g.speed)
        assertEquals(Change.NONE, g.move(190f, 0f, 700))
    }
    @Test fun reversalIsMonotoneAtEveryRateAndClampsAtZero() {
        for (rate in listOf(1.5f, 2f, 3f)) {
            val clock = ReversePlaybackClock(12000, 100, rate)
            val samples = (0..20).map { clock.position(100L + it * 50) }
            assertTrue(samples.zipWithNext().all { it.first > it.second })
            assertEquals((12000 - rate * 1000).toLong(), samples.last())
            assertEquals(0, clock.position(100000))
        }
    }
    class LocalPlayback {
        var running = true
        var at = 5900
        var seeks = 0
        fun isPlaying() = running
        fun start() { running = true }
        fun pause() { running = false }
        fun getDuration() = 9000
        fun getCurrentPosition() = at
        fun seekTo(ms: Int) { at = ms; seeks++ }
    }
    @Test fun transportRequiresACompletePlayerAndOnlySeeksAtHandoff() {
        assertNull(EdgePlaybackTarget.resolve(Any()))
        val local = LocalPlayback()
        val player = checkNotNull(EdgePlaybackTarget.resolve(local))
        assertTrue(player.playing())
        val clock = ReversePlaybackClock(player.positionMs(), 0, 2f)
        player.pause()
        assertFalse(player.playing())
        repeat(45) { clock.position(it * 20L) }
        assertEquals(0, local.seeks)
        player.seek(clock.position(900))
        player.resume()
        assertEquals(1, local.seeks)
        assertEquals(4100, local.at)
        assertTrue(player.playing())
    }

    @Test fun reverseRateChangesPreserveContinuity() {
        val clock = ReversePlaybackClock(8000, 0, 2f)
        clock.setSpeed(1.5f, 1000)
        assertEquals(6000L, clock.position(1000))
        clock.setSpeed(3f, 2000)
        assertEquals(4500L, clock.position(2000))
        assertEquals(3000L, clock.position(2500))
        assertThrows(IllegalArgumentException::class.java) { clock.setSpeed(-2f, 2500) }
    }
}
