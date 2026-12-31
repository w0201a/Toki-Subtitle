package io.github.meiyongai.toki.subtitle.hook

import io.github.meiyongai.toki.subtitle.hook.DownloadQuality.Variant
import org.junit.Assert.*
import org.junit.Test

class DownloadQualityTest {
    private val a = "https://p16.tiktokcdn.com/a.jpeg"
    private val b = "https://p16.tiktokcdn.com/b.jpg"
    private val c = "https://p16.tiktokcdn.com/c.webp"
    private val low = Variant(listOf(a), 720, 1280, 40000)
    private val high = Variant(listOf(b), 1080, 1920, 39000)

    @Test fun resolutionThenBitrateOrComparableBytes() {
        assertTrue(high.improves(low))
        assertFalse(low.improves(high))
        assertTrue(Variant(a, 720, 1280, 50000).improves(low))
        assertTrue(Variant(a, 720, 1280, 50000, 5000).improves(Variant(b, 720, 1280, 51000, 3000)))
        assertFalse(Variant(a, 720, 1280, 51000, 3000).improves(Variant(b, 720, 1280, 50000, 5000)))
        assertFalse(low.improves(low))
    }

    @Test fun noCropOrGuessWhenDimensionsAreInvalid() {
        assertFalse(Variant(b, 2160, 2160).improves(low))
        assertFalse(Variant(b, Int.MAX_VALUE, Int.MAX_VALUE).improves(low))
        assertFalse(high.improves(Variant(a, -1, -1)))
        assertFalse(high.improves(Variant(a, 1080, 1920)))
    }

    @Test fun onlyKnownProgressiveSdrAvcVariantsAreEligible() {
        assertTrue(DownloadQuality.progressive(false, "MP4", 0, 0))
        assertFalse(DownloadQuality.progressive(true, "mp4", 0, 0))
        assertFalse(DownloadQuality.progressive(false, "dash", 0, 0))
        assertFalse(DownloadQuality.progressive(false, null, 0, 0))
        assertFalse(DownloadQuality.progressive(false, "mp4", 1, 0))
        assertFalse(DownloadQuality.progressive(false, "mp4", 0, 1))
        assertFalse(DownloadQuality.progressive(false, "mp4", 0, null))
    }

    @Test fun singleImageRequiresMatchingOriginalFormatAndPost() {
        val options = listOf(Variant(listOf(c), 2160, 3840), high, low)
        assertEquals(b, DownloadQuality.betterPhoto(a, low, options))
        assertEquals(c, DownloadQuality.betterPhoto(c, low, options))
        assertEquals(a, DownloadQuality.betterPhoto(a, low, listOf(options.first())))
        assertEquals(a, DownloadQuality.betterPhoto(a, low, listOf(Variant(listOf("file:///b.jpg"), 1080, 1920))))
    }

    @Test fun panoramaRanksBeforeLimitingMirrorsAndRetainsFallback() {
        val options = listOf(Variant(listOf(a, a, a, a), 720, 1280), high, Variant(listOf(c), 1800, 1800))
        assertEquals(listOf(b, a, c), DownloadQuality.panorama(options))
        assertEquals(listOf(a, b), DownloadQuality.panorama(listOf(Variant(listOf(a), 0, 0), high)))
    }

    @Test fun neverCompareOutsideTheSynchronousSelection() {
        val scope = DownloadSourceScope()
        val post = Any()
        assertFalse(scope.selectingSame(post))
        assertFalse(scope.selectingSame(null))
        scope.selecting(post) {
            assertTrue(scope.selectingSame(post))
            assertFalse(scope.selectingSame(Any()))
        }
        assertFalse(scope.selectingSame(post))
    }
}
