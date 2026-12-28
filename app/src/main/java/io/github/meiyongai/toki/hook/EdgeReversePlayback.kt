package io.github.meiyongai.toki.subtitle.hook

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.media.MediaMetadataRetriever
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/** One verified local track, one in-flight decode and no network, screen recording or disk writes. */
internal class EdgeReversePlayback(
    private val loader: ClassLoader, private val video: OfflineVideoContract.Video,
    private val transport: EdgePlaybackTarget, private val current: () -> Boolean,
    private val started: () -> Unit, private val stopped: (Boolean) -> Unit
) {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { task -> Thread(task, "toki-reverse").apply { isDaemon = true } }
    private val closed = AtomicBoolean()
    private var decoder: MediaMetadataRetriever? = null
    private var data: OfflineMdlDataSource? = null
    private var paused = false
    private var startMs = 0L
    private var shownMs: Long? = null
    private var clock: ReversePlaybackClock? = null
    private var rate = 2f
    private var width = 0
    private var height = 0
    private val image = object : Drawable() {
        var frame: Bitmap? = null
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        override fun draw(canvas: Canvas) {
            val bitmap = frame ?: return
            val scale = maxOf(bounds.width().toFloat() / bitmap.width, bounds.height().toFloat() / bitmap.height)
            val x = (bounds.width() - bitmap.width * scale) / 2
            val y = (bounds.height() - bitmap.height * scale) / 2
            canvas.drawBitmap(bitmap, null, RectF(x, y, bounds.width() - x, bounds.height() - y), paint)
        }
        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter }
        @Deprecated("Drawable contract") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
    private val tick = Runnable { decode() }
    private val timeout = Runnable { if (!closed.get()) stopped(false) }
    private fun now() = SystemClock.uptimeMillis()
    private fun ready() = !closed.get() && current() && video.view.isAttachedToWindow && video.view.isShown
    private fun runDecoder(block: () -> Unit) {
        worker.execute {
            try {
                if (!closed.get()) block()
            } catch (_: Exception) {
                main.post { if (!closed.get()) stopped(false) }
            }
        }
    }

    fun start(speed: Float) {
        rate = speed
        val app = video.view.context.applicationContext
        main.postDelayed(timeout, 5000)
        runDecoder {
            val plan = HostLocalVideoCache(loader).resolve(app, video.model, { !closed.get() })
            val track = plan.video.tracks.single { it.mime.startsWith("video/") }
            check(track.count > 1 && track.durationUs > 0 && track.rotation in setOf(0, 90, 180, 270))
            val source = OfflineMdlDataSource(plan.video.file) { !closed.get() }
            data = source
            val reader = MediaMetadataRetriever()
            decoder = reader
            reader.setDataSource(source)
            val length = checkNotNull(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull())
            main.post {
                if (closed.get()) return@post
                try {
                    check(ready() && transport.playing() && abs(transport.durationMs() - length) <= 750)
                    startMs = transport.positionMs()
                    check(startMs in 100..length)
                    val v = video.view
                    check(v.width > 0 && v.height > 0)
                    val scale = minOf(1f, 960f / maxOf(v.width, v.height))
                    width = (v.width * scale).toInt().coerceAtLeast(1)
                    height = (v.height * scale).toInt().coerceAtLeast(1)
                    transport.pause()
                    paused = true
                    check(!transport.playing())
                    decode()
                } catch (_: Exception) { stopped(false) }
            }
        }
    }

    fun speed(value: Float) {
        rate = value
        clock?.setSpeed(value, now())
    }

    private fun decode() {
        if (closed.get()) return
        if (!ready() || runCatching { transport.playing() }.getOrDefault(true)) { stopped(false); return }
        val position = clock?.position(now()) ?: startMs
        if (shownMs != null && position >= checkNotNull(shownMs)) {
            main.postDelayed(tick, 8)
            return
        }
        main.removeCallbacks(timeout)
        main.postDelayed(timeout, 2000)
        runDecoder {
            val bitmap = checkNotNull(decoder?.getScaledFrameAtTime(position * 1000,
                MediaMetadataRetriever.OPTION_CLOSEST, width, height))
            main.post {
                if (closed.get()) { bitmap.recycle(); return@post }
                if (!ready() || runCatching { transport.playing() }.getOrDefault(true)) {
                    bitmap.recycle()
                    stopped(false)
                    return@post
                }
                main.removeCallbacks(timeout)
                val v = video.view
                if (clock == null) {
                    clock = ReversePlaybackClock(position, now(), rate)
                    v.overlay.add(image)
                    started()
                }
                image.setBounds(0, 0, v.width, v.height)
                image.frame = bitmap
                image.invalidateSelf()
                shownMs = position
                try { SubtitleOverlay.reverseFrame(v, video.id, position) }
                catch (_: Exception) { stopped(false); return@post }
                if (position == 0L) stopped(true) else v.postOnAnimation(tick)
            }
        }
    }

    fun close(resume: Boolean, commit: Boolean) {
        if (!closed.compareAndSet(false, true)) return
        main.removeCallbacks(timeout)
        main.removeCallbacks(tick)
        video.view.removeCallbacks(tick)
        video.view.overlay.remove(image)
        image.frame = null
        SubtitleOverlay.endReverse(video.id)
        worker.execute {
            try { decoder?.release() } catch (_: Exception) { }
            try { data?.close() } catch (_: Exception) { }
        }
        worker.shutdown()
        if (paused && resume && current() && runCatching { !transport.playing() }.getOrDefault(false)) {
            // The host was silent throughout. One seek hands back the last actually displayed frame.
            if (commit) shownMs?.let { runCatching { transport.seek(it) } }
            runCatching { transport.resume() }
        }
    }
}
