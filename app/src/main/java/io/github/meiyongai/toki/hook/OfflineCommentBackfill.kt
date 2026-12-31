package io.github.meiyongai.toki.subtitle.hook

import android.os.Bundle
import android.os.Handler
import io.github.meiyongai.toki.subtitle.provider.ConfigClient
import java.lang.reflect.Modifier
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicInteger

/** One scan per startup, reconnect or explicit visit to the offline sheet. Never
 * performed in the settings query or on the UI thread. A cold host can return
 * an empty library while initializing. Retry only empty/failed scans, boundedly. */
internal class OfflineCommentBackfill(
    private val main: Handler,
    private val index: Executor,
    private val ready: () -> Boolean,
    private val read: () -> List<*>,
    private val identity: (Any) -> String?,
    private val register: (Any) -> Unit,
    private val publish: () -> Unit,
    private val wake: () -> Unit
) : AutoCloseable {
    companion object {
        fun library(loader: ClassLoader): () -> List<*> {
            val list = loader.loadClass("X.0A6x").getDeclaredMethod("LJIJI").apply {
                check(Modifier.isStatic(modifiers) && List::class.java.isAssignableFrom(returnType))
                isAccessible = true
            }
            return { checkNotNull(list.invoke(null) as? List<*>) }
        }

        fun allow(): Boolean = ConfigClient.effectiveSnapshotOrNull()?.let {
            it.boolean(OfflineCommentDownloadHook.KEY) && it.boolean(OfflineCommentDownloadHook.BACKFILL)
        } == true

        fun retryAfter(attempt: Int, videos: Int, failed: Boolean): Long? =
            if (!failed && videos > 0) null else when (attempt) {
                0 -> 4_000L
                1 -> 20_000L
                else -> null
            }

        fun visit(rows: List<*>, valid: () -> Boolean, identity: (Any) -> String?, register: (Any) -> Unit): Result {
            val seen = hashSetOf<String>()
            var failed = false
            for (model in rows) {
                if (!valid()) return Result()
                if (model == null) { failed = true; continue }
                try {
                    val key = identity(model)
                    if (key.isNullOrBlank()) failed = true
                    else if (seen.add(key) && valid()) register(model)
                } catch (_: Exception) { failed = true }
            }
            return Result(seen.size, failed)
        }
    }

    data class Result(val videos: Int = -1, val failed: Boolean = false, val scanning: Boolean = false)
    private val revision = AtomicInteger()
    @Volatile private var state = Result()
    @Volatile private var closed = false
    private var attempt = 0
    private val retry = Runnable { start(false) }
    @Volatile private var lastStart: Long? = null

    fun report(bundle: Bundle) {
        val current = state
        bundle.putBoolean("scanning", current.scanning)
        bundle.putBoolean("scanFailed", current.failed)
        if (current.videos >= 0) bundle.putInt("scanVideos", current.videos)
    }

    fun request() { main.post { start(true) } }
    private fun start(fresh: Boolean) {
        if (closed || !ready() || !allow() || state.scanning) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (fresh && lastStart?.let { now - it < 2_000L } == true) return
        lastStart = now
        main.removeCallbacks(retry)
        if (fresh) attempt = 0
        val ticket = revision.get()
        fun valid() = !closed && ticket == revision.get() && ready() && allow()
        state = Result(scanning = true)
        try {
            index.execute {
                val result = try {
                    if (!valid()) Result() else {
                        publish()
                        visit(read(), ::valid, identity, register)
                    }
                } catch (_: Exception) { Result(failed = true) }
                main.post {
                    if (closed || ticket != revision.get()) return@post
                    state = if (valid()) result else Result()
                    if (!valid()) return@post
                    try { index.execute { publish() } } catch (_: RejectedExecutionException) { return@post }
                    wake()
                    retryAfter(attempt++, result.videos, result.failed)?.let { main.postDelayed(retry, it) }
                }
            }
        } catch (_: RejectedExecutionException) { state = Result(failed = true) }
    }

    fun cancel() {
        revision.incrementAndGet()
        main.removeCallbacks(retry)
        state = Result()
        lastStart = null
    }
    override fun close() { closed = true; cancel() }
}
