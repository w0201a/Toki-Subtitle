package io.github.meiyongai.toki.subtitle.hook

import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Main-thread owner of loaded pages and the much smaller set of bound comment cells. */
internal class CommentTranslationSession(
    private val host: Host,
    translate: (String, (String?) -> Unit) -> AutoCloseable,
    private val post: (Runnable, Long) -> Unit,
    private val remove: (Runnable) -> Unit,
) : AutoCloseable {
    data class Scope(val account: String, val target: String, val playback: Long)
    data class Content(val id: String, val video: String, val source: String)

    interface Host {
        /** null while the initial settings snapshot is unavailable. */
        fun enabled(): Boolean?
        fun scope(): Scope?
        fun model(cell: Any): Any?
        fun video(cell: Any): String?
        fun read(model: Any): Content?
        fun existing(model: Any, target: String): String?
        fun showing(cell: Any, text: String): Boolean
        fun bodyReady(cell: Any): Boolean
        fun replies(model: Any): List<*>?
        fun render(cell: Any, model: Any, previous: String?, text: String?): Boolean
        fun save(model: Any, row: Content, target: String, text: String)
        fun failed(error: Throwable)
    }

    private class Row(model: Any, cell: Any?, val content: Content, val scope: Scope) {
        val model = WeakReference(model)
        val cell = cell?.let { WeakReference(it) }
        val key = CommentTranslationKey.key(scope.account, content.video, content.id, content.source, scope.target)
    }
    private class Binding {
        var row: Row? = null
        var shown: String? = null
        var dirty = true
        var redraw: Runnable? = null
    }
    private val cells = WeakHashMap<Any, Binding>()
    private val pages = ArrayDeque<Pair<Any, Int>>()
    private val seen = java.util.IdentityHashMap<Any, Boolean>()
    private var pageScope: Scope? = null
    private var closed = false
    private var retry = 0
    private var scheduled = false
    private var collecting: Scope? = null
    private var lastScope: Scope? = null
    private val drain = Runnable { scheduled = false; if (!closed) collect() }
    private val queue = CommentResponseTranslationQueue<Row>(translate, post, remove,
        apply = { row, text, _ -> display(row, text) },
        sameBinding = { a, b -> a.model.get() === b.model.get() && a.cell?.get() === b.cell?.get() },
        visibleKeys = { cells.values.mapNotNull { it.row?.key } },
        save = { row, text ->
            safely { liveModel(row)?.let { host.save(it, row.content, row.scope.target, text) } }
        })

    fun response(values: List<*>) {
        if (closed || values.isEmpty()) return
        val enabled = host.enabled()
        if (enabled == false) return
        // A previous video's 16 ms batch may still be pending. Separate the
        // scopes before appending so we never discard the new page with the old.
        val incoming = if (enabled == true) safely { host.scope() } else null
        if (pageScope != null && pageScope != incoming) clearPages()
        pageScope = incoming
        for (index in 0 until minOf(values.size, MAX_PAGE)) {
            enqueue(values[index], 0)
            if (seen.size >= MAX_ROWS) break
        }
        if (pages.isNotEmpty()) request()
    }

    private fun enqueue(model: Any?, depth: Int) {
        if (model != null && seen.size < MAX_ROWS && seen.put(model, true) == null) {
            pages.add(model to depth)
        }
    }

    private fun clearPages() {
        pages.clear()
        seen.clear()
        pageScope = null
    }

    fun bind(cell: Any) {
        if (closed) return
        val binding = cells.getOrPut(cell) { Binding() }
        cancelRedraw(binding)
        binding.dirty = true
        request()
    }

    fun unbind(cell: Any) {
        val binding = cells.remove(cell) ?: return
        restoreBinding(cell, binding)
        // Wait for same-turn replacement holders before deciding the request is stale.
        if (!closed && queue.queued > 0) request()
    }

    fun configurationChanged() {
        if (closed) return
        if (host.enabled() != true) {
            reset()
        } else {
            if (cells.isNotEmpty() || pages.isNotEmpty()) request()
        }
    }

    private fun request() {
        if (scheduled && retry == 0) return
        if (scheduled) remove(drain)
        scheduled = true
        retry = 0
        post(drain, 0)
    }

    private fun retryLater() {
        if (retry < RETRY_MS.size) {
            scheduled = true
            post(drain, RETRY_MS[retry++])
        } else clearPages()
    }

    private fun collect() {
        if (host.enabled() == false) { reset(); return }
        val scope = if (host.enabled() == true) safely { host.scope() } else null
        if (scope == null) {
            // A callback rejected during a temporary loss of scope cannot be
            // recovered by skipping a previously admitted, still visible row.
            if (lastScope != null) {
                queue.cancel()
                restoreBindings()
                lastScope = null
            }
            retryLater()
            return
        }
        if (pageScope != null && pageScope != scope) clearPages()
        pageScope = scope
        if (lastScope != null && lastScope != scope) {
            queue.cancel()
            restoreBindings()
        }
        lastScope = scope
        // All admissions in this turn share the same scope. Each asynchronous request
        // and delivery checks the live configuration, account, target and playback again.
        collecting = scope
        try {
            for ((cell, binding) in cells.toMap()) {
                if (!binding.dirty && binding.row?.scope == scope) continue
                safely {
                    val model = host.model(cell) ?: return@safely
                    val previous = binding.row
                    // A payload bind may leave the existing body intact. Keep ownership
                    // only while it is still our text on this exact model.
                    if (previous?.model?.get() !== model || binding.shown?.let { host.showing(cell, it) } != true) {
                        binding.shown = null
                    }
                    binding.row = null
                    binding.dirty = false
                    admit(model, cell, binding, scope)
                    // The source or the parent video can arrive after the model.
                    binding.dirty = binding.row == null
                }
            }
            queue.releaseStale()
            var budget = ROWS_PER_TURN
            while (pages.isNotEmpty() && budget-- > 0) {
                val (model, depth) = pages.removeFirst()
                safely {
                    if (depth < 3) for (child in host.replies(model).orEmpty()) {
                        if (seen.size >= MAX_ROWS) break
                        enqueue(child, depth + 1)
                    }
                    admit(model, null, null, scope)
                }
            }
        } finally { collecting = null }
        if (pages.isNotEmpty()) {
            scheduled = true
            post(drain, 16)
        } else {
            clearPages()
            if (cells.values.any { it.dirty }) retryLater()
        }
    }

    private fun content(model: Any, cell: Any?): Content? {
        val data = host.read(model) ?: return null
        val video = data.video.ifBlank { cell?.let(host::video).orEmpty() }
        if (data.id.isBlank() || data.id.length > 128 || video.isBlank() || video.length > 128 ||
            data.source.isBlank() || data.source.length > ManualCommentTranslation.MAX_SOURCE_LENGTH) return null
        return if (video == data.video) data else data.copy(video = video)
    }

    private fun admit(model: Any, cell: Any?, binding: Binding?, scope: Scope) {
        val row = Row(model, cell, content(model, cell) ?: return, scope)
        binding?.row = row
        val existing = host.existing(model, scope.target)
        if (!existing.isNullOrBlank() && !queue.isPreview(row.key, existing)) {
            queue.resolved(row.key, existing)
            display(row, existing)
            return
        }
        queue.offer(row.key, row, row.content.source) { current(row) }
    }

    private fun matches(row: Row, cell: Any?): Any? {
        val model = row.model.get() ?: return null
        if (cell != null && host.model(cell) !== model) return null
        return model.takeIf { content(model, cell) == row.content }
    }

    private fun liveModel(row: Row): Any? {
        val cell = row.cell?.get()
        if (row.cell == null || cell != null && cells[cell]?.row?.key == row.key) {
            matches(row, cell)?.let { return it }
        }
        // A response and a holder can have different instances of the same comment.
        for ((other, binding) in cells) {
            val candidate = binding.row ?: continue
            if (candidate.key == row.key && candidate.scope == row.scope) {
                matches(candidate, other)?.let { return it }
            }
        }
        return null
    }

    private fun current(row: Row): Boolean = !closed && safely {
        liveModel(row) != null && (collecting ?: if (host.enabled() == true) host.scope() else null) == row.scope
    } == true

    private fun display(row: Row, text: String) {
        if (closed || text == row.content.source) return
        for ((cell, binding) in cells.toMap()) {
            val bound = binding.row ?: continue
            if (bound.key != row.key || bound.scope != row.scope || binding.shown == text) continue
            cancelRedraw(binding)
            safely { paint(bound, binding, text, 0) }
        }
    }

    private fun cancelRedraw(binding: Binding) {
        binding.redraw?.let(remove)
        binding.redraw = null
    }

    // Retry a missing body only. A native refusal (e.g. a user changed the
    // text) must never trigger a later overwrite or another network request.
    private fun paint(row: Row, binding: Binding, text: String, attempt: Int) {
        val cell = row.cell?.get() ?: return
        if (closed || cells[cell] !== binding || binding.row !== row || binding.dirty) return
        val model = matches(row, cell) ?: return
        if (attempt > 0 && (host.enabled() != true || host.scope() != row.scope)) return
        if (host.bodyReady(cell)) {
            if (host.render(cell, model, binding.shown, text)) binding.shown = text
        } else if (attempt < RETRY_MS.size) {
            val redraw = Runnable {
                binding.redraw = null
                safely { paint(row, binding, text, attempt + 1) }
            }
            binding.redraw = redraw
            post(redraw, RETRY_MS[attempt])
        }
    }

    private fun reset() {
        remove(drain)
        scheduled = false
        retry = 0
        queue.cancel()
        lastScope = null
        clearPages()
        restoreBindings()
    }

    private fun restoreBinding(cell: Any, binding: Binding) {
        cancelRedraw(binding)
        val row = binding.row
        val shown = binding.shown
        binding.row = null
        binding.shown = null
        binding.dirty = true
        if (row != null && shown != null) safely {
            matches(row, cell)?.let { model ->
                if (host.showing(cell, shown)) host.render(cell, model, shown, null)
            }
        }
    }

    private fun restoreBindings() {
        for ((cell, binding) in cells.toMap()) restoreBinding(cell, binding)
    }

    override fun close() {
        if (closed) return
        closed = true
        reset()
        cells.clear()
        queue.close()
    }

    private inline fun <T> safely(action: () -> T): T? = try {
        action()
    } catch (error: Exception) {
        host.failed(error)
        null
    } catch (error: LinkageError) {
        host.failed(error)
        null
    }

    companion object {
        const val MAX_PAGE = 500
        private const val MAX_ROWS = 2500
        private const val ROWS_PER_TURN = 24
        private val RETRY_MS = longArrayOf(150, 500, 1500, 4000)
    }
}
