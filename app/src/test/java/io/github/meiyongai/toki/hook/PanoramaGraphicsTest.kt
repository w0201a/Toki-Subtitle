package io.github.meiyongai.toki.subtitle.hook

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PanoramaGraphicsTest {
    private fun image(w: Int, h: Int, color: Int): ByteArray {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        return try {
            bmp.eraseColor(color)
            ByteArrayOutputStream().also { check(bmp.compress(Bitmap.CompressFormat.PNG, 100, it)) }.toByteArray()
        } finally { bmp.recycle() }
    }
    @Test fun joinsActualPixelsWithoutCroppingOrReordering() {
        val files = List(2) { File.createTempFile("test-panorama", ".tmp") }
        try {
            val a = PanoramaExport.load(PanoramaFeed.Part(0,listOf("bad","red")), files[0], 4096L, {true}) {
                if (it == "bad") byteArrayOf(1) else image(96, 64, Color.RED)
            }
            val b = PanoramaExport.load(PanoramaFeed.Part(1,listOf("blue")), files[1], 4096L, {true}) { image(32,32,Color.BLUE) }
            val buffer = ByteArrayOutputStream()
            assertThrows(IllegalStateException::class.java) { PanoramaExport.render(listOf(a,b),buffer) { false } }
            assertEquals(0,buffer.size())
            PanoramaExport.render(listOf(a,b),buffer) { true }
            val result = BitmapFactory.decodeByteArray(buffer.toByteArray(),0,buffer.size())
            try {
                assertEquals(80,result.width)
                assertEquals(32,result.height)
                assertTrue(Color.red(result.getPixel(42,16)) > 245)
                assertTrue(Color.blue(result.getPixel(54,16)) > 245)
            } finally { result.recycle() }
        } finally { files.forEach { it.delete() } }
    }
    @Test fun missingHostDecoderStillConvertsEveryFrameInBothDirections() {
        val context = RuntimeEnvironment.getApplication()
        for ((bytes,mode) in listOf(AnimatedStickerFixtures.GIF to StickerExportMode.ANIMATED_WEBP,
            AnimatedStickerFixtures.WEBP to StickerExportMode.ANIMATED_GIF)) {
            val original = AnimatedStickerData.parse(bytes)
            val exported = AnimatedStickerExporter.convert(context,context.classLoader,bytes,mode,{true})
            val after = AnimatedStickerData.parse(exported.bytes)
            assertEquals(original.plays, after.plays)
            assertEquals(original.frames.map { it.durationMs }, after.frames.map { it.durationMs })
            assertEquals(mode.extension, after.source)
            val decoder = PlatformStickerFrames(exported.bytes,after)
            val image = Bitmap.createBitmap(after.width,after.height,Bitmap.Config.ARGB_8888)
            try {
                decoder.render(0,after.frames[0],image)
                assertTrue(Color.red(image.getPixel(0,0)) > 220)
                decoder.render(1,after.frames[1],image)
                assertTrue(Color.blue(image.getPixel(0,0)) > 220)
            } finally { image.recycle() }
        }
    }
}
