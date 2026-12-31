package io.github.meiyongai.toki.subtitle.hook

import io.github.meiyongai.toki.subtitle.provider.DownloadFolder
import io.github.meiyongai.toki.subtitle.provider.DownloadFileName

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.os.Build
import android.provider.MediaStore
import io.github.meiyongai.toki.subtitle.provider.ConfigClient
import java.io.File
import java.io.OutputStream
import java.util.UUID
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

/** 临时文件只存用户选中的分段。逐段解码，整幅编码成功后才在相册发布。 */
internal object PanoramaExport {
    private const val MAX_INPUT = 96L * 1024 * 1024
    private val busy = AtomicBoolean(false)
    private val images = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    internal data class Input(val file: File, val size: PanoramaLayout.Size)

    internal fun load(part: PanoramaFeed.Part, file: File, remaining: Long, active: () -> Boolean,
                      fetch: (String) -> ByteArray = CommentStickerDownloadHook::fetch): Input {
        var failure: Exception? = null
        for (url in part.sources) {
            check(active())
            try {
                val bytes = fetch(url)
                require(bytes.isNotEmpty() && bytes.size <= remaining && bytes.size <= CommentStickerMedia.MAX_BYTES)
                check(active())
                file.writeBytes(bytes)
                var bounds: PanoramaLayout.Size? = null
                // ImageDecoder 按 EXIF 方向返回画面尺寸，不用图集缩略图的宽高。
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
                    require(!info.isAnimated && info.size.width in 1..32768 && info.size.height in 1..32768)
                    bounds = PanoramaLayout.Size(info.size.width, info.size.height)
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    decoder.setOnPartialImageListener { false }
                    decoder.setTargetSize(1, 1)
                }.recycle()
                return Input(file, checkNotNull(bounds))
            } catch (e: Exception) {
                failure = e
                check(active())
            }
        }
        throw IllegalStateException("No complete photo for selected segment", failure)
    }

    internal fun render(inputs: List<Input>, out: OutputStream, active: () -> Boolean) {
        check(active())
        val plan = PanoramaLayout.plan(inputs.map { it.size })
        val result = Bitmap.createBitmap(plan.width, plan.height, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(result)
            canvas.drawColor(Color.WHITE)
            var left = 0
            inputs.forEachIndexed { i, input ->
                check(active())
                val width = plan.widths[i]
                val part = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(input.file.readBytes()))) { decoder, info, _ ->
                    require(!info.isAnimated && info.size.width == input.size.width && info.size.height == input.size.height)
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    decoder.setOnPartialImageListener { false }
                    decoder.setTargetSize(width, plan.height)
                }
                try {
                    canvas.drawBitmap(part, null, Rect(left, 0, left + width, plan.height), null)
                    left += width
                } finally { part.recycle() }
            }
            check(active() && left == plan.width)
            check(result.compress(Bitmap.CompressFormat.JPEG, 96, out))
        } finally { result.recycle() }
    }

    fun save(context: Context, parts: List<PanoramaFeed.Part>, active: () -> Boolean, progress: (Int) -> Unit) {
        require(parts.size in 2..35 && parts.zipWithNext().all { (a, b) -> a.index < b.index })
        val files = ArrayList<File>()
        check(busy.compareAndSet(false, true))
        try {
            var remaining = MAX_INPUT
            val inputs = parts.mapIndexed { index, part ->
                check(active())
                val temp = File.createTempFile("toki-panorama-", ".part", context.cacheDir).also(files::add)
                val input = load(part, temp, remaining, active)
                remaining -= temp.length()
                progress(index + 1)
                input
            }
            val jpg = File.createTempFile("toki-panorama-", ".jpg", context.cacheDir).also(files::add)
            jpg.outputStream().buffered().use { render(inputs, it, active) }
            check(active() && jpg.length() > 0L)
            publish(context, jpg, active)
        } finally {
            try { files.forEach { it.delete() } } finally { busy.set(false) }
        }
    }

    private fun publish(context: Context, jpg: File, active: () -> Boolean) {
        val path = if (ConfigClient.getBoolean(DownloadHook.KEY_DOWNLOAD_PATH_ENABLED))
            DownloadHook.resolveConfiguredImagePath() else DownloadHook.DEFAULT_IMAGE_RELATIVE_PATH
        val outputName = DownloadFileName.resolve(ConfigClient.effectiveSnapshotOrNull(),
            "Toki-panorama-" + UUID.randomUUID() + ".jpg", "panorama", "jpg")
        if (DownloadFolder.tree(path)) {
            check(active())
            DownloadFolder.write(context, path, "image/jpeg", outputName) { out ->
                jpg.inputStream().use { check(it.copyTo(out) == jpg.length()) }
                check(active())
            }
            return
        }
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, outputName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.Images.Media.RELATIVE_PATH, path)
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        check(active())
        val uri = checkNotNull(DownloadTreePublication.ownInsert { resolver.insert(images, values) })
        var complete = false
        try {
            checkNotNull(resolver.openOutputStream(uri)).use { out ->
                jpg.inputStream().use { check(it.copyTo(out) == jpg.length()) }
            }
            check(active())
            if (Build.VERSION.SDK_INT >= 29) {
                val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                check(resolver.update(uri, done, null, null) == 1)
            }
            complete = true
        } finally {
            if (!complete) resolver.delete(uri, null, null)
        }
    }
}
