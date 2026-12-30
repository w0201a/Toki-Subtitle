package io.github.meiyongai.toki.subtitle.hook

import io.github.meiyongai.toki.subtitle.hook.PanoramaLayout.Plan
import io.github.meiyongai.toki.subtitle.hook.PanoramaLayout.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class PanoramaLayoutTest {
    private fun checkPlan(parts: List<Size>): Plan {
        val result = PanoramaLayout.plan(parts)
        assertEquals(parts.size, result.widths.size)
        assertEquals(result.width, result.widths.sum())
        assertTrue(result.width in 1..16384 && result.height in 1..16384)
        assertTrue(result.width.toLong() * result.height <= 12_000_000L)
        parts.forEachIndexed { index, part ->
            val width = result.widths[index]
            assertTrue(width in 1..part.width && result.height <= part.height)
            val expected = part.width.toDouble() * result.height / part.height
            assertEquals(expected, width.toDouble(), 0.500001)
        }
        return result
    }

    private fun reject(parts: List<Size>) {
        try {
            PanoramaLayout.plan(parts)
            fail("Invalid panorama accepted")
        } catch (_: IllegalArgumentException) {
            // 预期拒绝。
        }
    }

    @Test fun portraitSlicesKeepOriginalPixels() {
        assertEquals(Plan(4320, 1920, List(4) { 1080 }), checkPlan(List(4) { Size(1080, 1920) }))
    }

    @Test fun mixedImagesKeepOrderAndRoundHalfUp() {
        val parts = listOf(Size(1801, 1800), Size(640, 900), Size(3000, 2700))
        assertEquals(Plan(2541, 900, listOf(901, 640, 1000)), checkPlan(parts))
    }

    @Test fun exactWidthAndOnePixelBeyond() {
        val left = Size(8192, 500)
        assertEquals(16384, checkPlan(listOf(left, left)).width)
        assertEquals(Plan(16353, 499, listOf(8176, 8177)), checkPlan(listOf(left, Size(8193, 500))))
    }

    @Test fun pixelBudgetIsInclusiveAndUsesLargestFittingHeight() {
        assertEquals(Plan(6000, 2000, listOf(3000, 3000)), checkPlan(List(2) { Size(3000, 2000) }))
        assertEquals(Plan(4898, 2449, listOf(2449, 2449)), checkPlan(List(2) { Size(4000, 4000) }))
    }

    @Test fun largeValidDimensionsCannotOverflow() {
        assertEquals(2449, checkPlan(List(2) { Size(Int.MAX_VALUE, Int.MAX_VALUE) }).height)
        checkPlan(List(35) { Size(64000, 2000) })
        checkPlan(List(2) { Size(1024, 32768) })
    }

    @Test fun segmentCountBoundaries() {
        for (count in listOf(0, 1, 36)) reject(List(count) { Size(100, 100) })
        assertEquals(35, checkPlan(List(35) { Size(100, 100) }).widths.size)
    }

    @Test fun invalidAndExtremeShapesCannotLoseSegments() {
        for (bad in listOf(Size(0, 1), Size(1, -1), Size(Int.MIN_VALUE, 1),
            Size(Int.MAX_VALUE, 1), Size(1, Int.MAX_VALUE), Size(33, 1), Size(1, 33))) {
            reject(listOf(Size(300, 400), bad))
        }
        reject(listOf(Size(1, 1), Size(1, 32)))
    }
}
