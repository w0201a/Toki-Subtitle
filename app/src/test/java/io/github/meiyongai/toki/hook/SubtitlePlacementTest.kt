package io.github.meiyongai.toki.subtitle.hook

import org.junit.Assert.*
import org.junit.Test

class SubtitlePlacementTest {
    @Test fun commentsMoveSubtitleIntoThePlayerAndClosingRestoresItWithoutEditingOffsets() {
        val full = SubtitleViewport(0, 0, 1080, 1800)
        val compact = SubtitleViewport(360, 84, 360, 600)
        val saved = 10f to -5f
        val before = checkNotNull(full.place(200, 80, saved, 12))
        assertEquals(548, before.left) // (1080 - 200) / 2 + 108
        assertEquals(1234, before.top)
        val small = checkNotNull(compact.place(200, 80, saved, 12))
        assertEquals(476, small.left)
        assertEquals(442, small.top)
        assertTrue(small.top + small.height <= compact.top + compact.height)
        val restored = compact.offsets(small, saved, false, false)
        assertEquals(saved.first, restored.first, .0001f)
        assertEquals(saved.second, restored.second, .0001f)
        assertEquals(small, compact.place(200, 80, restored, 12))
        assertEquals(before, full.place(200, 80, saved, 12))
    }

    @Test fun slideDoesNotClampCaptionIntoTheIncomingVideo() {
        val frame = SubtitleViewport(100, 90, 880, 700)
        val box = checkNotNull(frame.place(300, 50, 0f to 0f, 12))
        assertEquals(586, box.top)
        fun hit(bottom: Int) = SubtitleTouchPolicy.visibleHit(540f, 610f, box.left, box.top,
            box.left + box.width, box.top + box.height, frame.left, frame.top, frame.left + frame.width, bottom)
        assertTrue(hit(790))
        assertFalse(hit(500))
        assertTrue(hit(790))
        assertEquals(box, frame.place(300, 50, 0f to 0f, 12))
    }

    @Test fun draggingInsideTheCommentsPlayerUsesItsOwnDimensionsAndLocks() {
        val frame = SubtitleViewport(330, 50, 420, 600)
        val start = 0f to -10f
        assertEquals(10f to -10f, frame.drag(start, 42f, 120f, false, true))
        assertEquals(0f to 10f, frame.drag(start, 42f, 120f, true, false))
        assertEquals(start, frame.drag(start, 42f, 120f, true, true))
        val moved = frame.drag(start, 42f, 120f, false, false)
        val box = checkNotNull(frame.place(180, 60, moved, 12))
        val restored = frame.offsets(box, start, false, false)
        assertEquals(moved.first, restored.first, .0001f)
        assertEquals(moved.second, restored.second, .0001f)
        assertEquals(box, frame.place(180, 60, restored, 12))
        assertEquals(10f to -10f, frame.offsets(box, start, false, true))
    }

    @Test fun longBilingualLineFitsShortPlayerAndRegainsFullSizeAfterClosingComments() {
        val short = SubtitleViewport(230, 22, 620, 200)
        val box = checkNotNull(short.place(560, 400, 0f to 50f, 12))
        assertEquals(SubtitleViewport.Label(400, 22, 280, 200, .5f), box)
        assertEquals(1f, checkNotNull(SubtitleViewport(0, 0, 1080, 1900).place(560, 400, 0f to 50f, 12)).scale)
        assertNull(short.place(0, 100, 0f to 0f, 12))
    }

    @Test fun transformedPlayerIsClippedOnlyToItsOwnCard() {
        assertEquals(SubtitleViewport(0, 40, 960, 660), SubtitleViewport.inside(1080, 1800, -120, 40, 960, 700))
        assertEquals(SubtitleViewport(80, 0, 1000, 1800), SubtitleViewport.inside(1080, 1800, 80, -50, 1200, 1850))
        assertNull(SubtitleViewport.inside(1080, 1800, 1080, 20, 1360, 700))
        assertNull(SubtitleViewport.inside(1080, 1800, 20, -800, 600, 0))
    }

    @Test fun movementUsesPageAreaInsteadOfCaptionContainer() {
        assertEquals(340 to 1700, SubtitlePlacement.place(1080, 2400, 400, 100, 1700f, 0f, 0f, 12))
        assertEquals(12 to 12, SubtitlePlacement.place(1080, 2400, 400, 100, 1700f, -100f, -100f, 12))
        assertEquals(668 to 2288, SubtitlePlacement.place(1080, 2400, 400, 100, 1700f, 100f, 100f, 12))
    }
    @Test fun oversizedTextDoesNotCreateInvalidClampRange() {
        assertEquals(0 to 0, SubtitlePlacement.place(100, 100, 120, 120, 50f, 100f, -100f, 12))
    }
    @Test fun shortPlayerComputesTheBaselineInsideItsOwnCard() {
        assertEquals(340 to 1043, SubtitlePlacement.onPage(1080, 1440, 400, 80, 0f, 0f, 12))
        assertEquals(668 to 1348, SubtitlePlacement.onPage(1080, 1440, 400, 80, 200f, 200f, 12))
        assertEquals(12 to 12, SubtitlePlacement.onPage(1080, 1440, 400, 80, -200f, -200f, 12))
    }

    @Test fun swipeTranslatesTheCaptionWithItsPageEvenWhenItLeavesTheVisibleArea() {
        val position = checkNotNull(SubtitlePlacement.onPage(1080, 1800, 400, 80, 0f, 0f, 12))
        assertEquals(340 to 1324, position)
        fun hit(scroll: Int, touchY: Int): Boolean {
            val top = maxOf(0, -scroll)
            val bottom = minOf(1800, 1800 - scroll)
            return SubtitleTouchPolicy.visibleHit(540f, (touchY - scroll).toFloat(),
                position.first, position.second, position.first + 400, position.second + 80,
                0, top, 1080, bottom) && SubtitleTouchPolicy.contains(540f, (touchY - scroll).toFloat(),
                position.first, position.second, 400, 80, 1080, 1800, 1f)
        }
        assertTrue(hit(0, 1350))
        assertTrue(hit(-500, 850))
        assertFalse(hit(-500, 1350))
        assertTrue(hit(-1350, 5))
        assertFalse(hit(-1350, -1))
        assertFalse(hit(500, 1799))
        assertFalse(hit(500, 1850))
    }

    @Test fun savedOffsetsFollowAnotherPlayerSizeAndDifferentCueHeight() {
        val saved = SubtitlePlacement.offsets(1000, 1500, 400, 90, 400, 780, 0f to 0f, false, false)
        assertEquals(10f to -20f, saved)
        assertEquals(280 to 1000, SubtitlePlacement.onPage(800, 2000, 400, 160, saved.first, saved.second, 12))
    }

    @Test fun startAtRenderedPositionAndRespectBothDirectionLocks() {
        val origin = SubtitlePlacement.offsets(1000, 1500, 400, 90, 600, 930, 999f to -999f, true, false)
        assertEquals(999f to -10f, origin)
        assertEquals(999f to -30f, SubtitlePlacement.drag(1000, 1500, origin, 300f, -300f, true, false))
        assertEquals(969f to -10f, SubtitlePlacement.drag(1000, 1500, origin, -300f, -300f, false, true))
        assertEquals(origin, SubtitlePlacement.drag(1000, 1500, origin, 500f, 30f, true, true))
    }

    @Test fun dragAndSaveRoundTripAtOddSizesDoesNotDriftOrStickToTheEdge() {
        val size = 1031 to 1743
        val start = SubtitlePlacement.offsets(size.first, size.second, 354, 81, 12, 12, -999f to -999f, false, false)
        val moved = SubtitlePlacement.drag(size.first, size.second, start, 139f, 277f, false, false)
        var placed = checkNotNull(SubtitlePlacement.onPage(size.first, size.second, 354, 81, moved.first, moved.second, 12))
        repeat(30) {
            assertEquals(151 to 289, placed)
            val saved = SubtitlePlacement.offsets(size.first, size.second, 354, 81, placed.first, placed.second, moved, false, false)
            placed = checkNotNull(SubtitlePlacement.onPage(size.first, size.second, 354, 81, saved.first, saved.second, 12))
        }
    }

    @Test fun invalidCardOrOversizeLabelCannotTakeOverNativeRendering() {
        assertNull(SubtitlePlacement.onPage(1080, 1440, 1081, 80, 0f, 0f, 12))
        assertNull(SubtitlePlacement.onPage(1080, 1440, 400, 1441, 0f, 0f, 12))
        assertNull(SubtitlePlacement.onPage(1080, 1440, 0, 80, 0f, 0f, 12))
        assertNull(SubtitlePlacement.onPage(0, 0, 400, 80, 0f, 0f, 12))
    }
}
