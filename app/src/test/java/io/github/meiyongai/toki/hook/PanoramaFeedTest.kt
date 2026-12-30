package io.github.meiyongai.toki.subtitle.hook

import org.junit.Assert.*
import org.junit.Test

class PanoramaFeedTest {
    private val a = "https://p16.tiktokcdn.com/a"
    private val b = "https://p16.tiktokcdn.com/b"
    private val c = "https://p16.tiktokcdn.com/c"

    @Test fun rejectReboundPostAndSameLengthImageReplacement() {
        val post = Any()
        fun album(id: Any, second: String) = PanoramaFeed.Album(id,
            PanoramaFeed.parts(listOf(listOf(a), listOf(second)), emptyList()))
        val initial = album(post, b)
        assertTrue(initial.available())
        assertTrue(initial.matches(album(post, b)))
        assertFalse(initial.matches(album(Any(), b)))
        assertFalse(initial.matches(album(post, c)))
        assertFalse(initial.matches(null))
        assertFalse(album(post, "").available())
    }

    @Test fun missingSegmentsKeepTheirNumbersAndBlockIncompleteExports() {
        val parts = PanoramaFeed.parts(listOf(listOf(a), emptyList(), listOf(c)), listOf(listOf(b), listOf(b)))
        assertEquals(listOf(0, 1, 2), parts.map { it.index })
        assertTrue(parts[1].sources.isEmpty())
        val album = PanoramaFeed.Album(Any(), parts)
        assertThrows(IllegalArgumentException::class.java) { album.selection(setOf(0)) }
        assertThrows(IllegalArgumentException::class.java) { album.selection(setOf(0, 1)) }
        assertThrows(IllegalArgumentException::class.java) { album.selection(setOf(0, 3)) }
        assertEquals(listOf(a, c), album.selection(linkedSetOf(2, 0)).flatMap { it.sources })
    }

    @Test fun compatibleBackupListOnlyFillsTheCorrespondingSlot() {
        val parts = PanoramaFeed.parts(listOf(listOf(a), emptyList()), listOf(listOf(a, b), listOf(c)))
        assertEquals(listOf(a, b), parts[0].sources)
        assertEquals(listOf(c), parts[1].sources)
        assertEquals(listOf(listOf(a),listOf(a)), PanoramaFeed.parts(emptyList(),listOf(listOf(a), listOf(a))).map { it.sources })
    }

    @Test fun noSourceRequestsOutsideImageRules() {
        assertEquals(listOf(a, b), PanoramaFeed.sources(listOf(3, "file:///tmp/a", "http://p16.tiktokcdn.com/b", a),
            listOf("https://tiktokcdn.com.invalid/image", a, b)))
        assertThrows(IllegalArgumentException::class.java) { PanoramaFeed.parts(listOf(listOf(a)), emptyList()) }
        assertThrows(IllegalArgumentException::class.java) { PanoramaFeed.parts(List(36) { listOf(a) }, emptyList()) }
    }

    @Test fun bothFormatsHaveSeparateSingleFramePayloads() {
        for (bytes in listOf(AnimatedStickerFixtures.GIF, AnimatedStickerFixtures.WEBP)) {
            val source = AnimatedStickerData.parse(bytes)
            val decoder = PlatformStickerFrames(bytes, source)
            val first = decoder.packet(0, source.frames[0])
            val last = decoder.packet(1, source.frames[1])
            assertFalse(first.contentEquals(last))
            for (data in listOf(first, last)) {
                assertEquals(source.source, CommentStickerMedia.format(data)?.extension)
                if (source.source == "gif") assertEquals(1, AnimatedStickerData.parse(data).frames.size)
                else assertEquals(data.size - 8, java.nio.ByteBuffer.wrap(data).order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt(4))
            }
        }
    }
}
