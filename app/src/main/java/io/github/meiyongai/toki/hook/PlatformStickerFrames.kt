package io.github.meiyongai.toki.subtitle.hook

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.PorterDuff
import java.nio.ByteBuffer

/** 使用已经校验边界的单帧数据。系统只解码这一帧，位置、混合、清除和时长仍由原合成器处理。 */
internal class PlatformStickerFrames(private val bytes: ByteArray, source: AnimatedStickerData.Sequence) {
    private val packets = mutableListOf<AnimatedStickerData.Packet>()
    init {
        val decoded = AnimatedStickerData.parse(bytes, packets)
        require(decoded == source && packets.size == source.frames.size)
    }

    internal fun packet(index: Int, frame: AnimatedStickerData.Frame): ByteArray {
        val p = packets[index]
        val size = p.end - p.start
        val out = AnimatedStickerContainers.Sink()
        if (p.gifHeaderEnd > 0) {
            out.text("GIF89a")
            out.short(frame.width)
            out.short(frame.height)
            out.data(bytes, 10, p.gifHeaderEnd - 10)
            if (p.transparent >= 0) {
                out.byte(0x21)
                out.byte(0xf9)
                out.byte(4)
                out.byte(1)
                out.short(0)
                out.byte(p.transparent)
                out.byte(0)
            }
            out.byte(0x2c)
            out.short(0)
            out.short(0)
            out.data(bytes, p.start, size)
            out.byte(0x3b)
        } else {
            out.text("RIFF")
            out.long(4 + size + if (p.alpha) 18 else 0)
            out.text("WEBP")
            if (p.alpha) {
                out.text("VP8X")
                out.long(10)
                out.long(0x10)
                out.three(frame.width - 1)
                out.three(frame.height - 1)
            }
            out.data(bytes, p.start, size)
        }
        return out.bytes()
    }

    fun render(index: Int, frame: AnimatedStickerData.Frame, target: Bitmap) {
        val data = packet(index, frame)
        val image = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(data))) { decoder, info, _ ->
            require(!info.isAnimated && info.size.width == frame.width && info.size.height == frame.height)
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setOnPartialImageListener { false }
        }
        try {
            check(target.width == image.width && target.height == image.height)
            val canvas = Canvas(target)
            canvas.drawColor(0, PorterDuff.Mode.CLEAR)
            canvas.drawBitmap(image, null, android.graphics.Rect(0, 0, target.width, target.height), null)
        } finally { image.recycle() }
    }
}
