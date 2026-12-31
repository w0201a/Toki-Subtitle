package io.github.meiyongai.toki.subtitle.hook

import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Main-thread owner of loaded pages and the much smaller set of bound comment cells. */
internal class CommentTranslationSession(
    private val host: Host,
    translate: (String, (String?) -> Unit) -> AutoCloseable,
    private val post: (Runnable, Long) -> Unit,
    private val remove: (Runnable) -> Unit,
    allowParallel: () -> Boolean = { false },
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
        fun markTranslated(cell: Any, text: String?)
        fun markOriginal(cell: Any, source: String)
        fun showSource(cell: Any, model: Any, previous: String, source: String): Boolean
        fun save(model: Any, row: Content, target: String, text: String)
        fun failed(error: Throwable)
    }

    private var localSequence = 0L
    private data class NativeSlot(val video: String, val id: String, val target: String, val length: Int, val hash: Int)
    private val nativeOwners = linkedMapOf<NativeSlot, String>()

    private class Row(model: Any, cell: Any?, val content: Content, val scope: Scope, localId: Long) {
        val model = WeakReference(model)
        val cell = cell?.let { WeakReference(it) }
        val temporary = content.id.isBlank() || content.id == "0"
        val key = if (temporary) "cell-$localId" else
            CommentTranslationKey.key(scope.account, content.video, content.id, content.source, scope.target)
    }
    private class Binding {
        var row: Row? = null
        var shown: String? = null
        // Includes native translations. Only shown is owned and restored by Toki.
        var translated: String? = null
        var dirty = true
        var redraw: Runnable? = null
        var recoveries = 0
    }
    private val cells = WeakHashMap<Any, Binding>()
    private val originals = linkedSetOf<String>()
    private var choiceScope: Scope? = null
    private val pages = ArrayDeque<Pair<Any, Int>>()
    private val seen = java.util.IdentityHashMap<Any, Boolean>()
    private var pageScope: Scope? = null
    private var closed = false
    private var retry = 0
    private var scheduled = false
    private var collecting: Scope? = null
    private var lastScope: Scope? = null
    private val drain = Runnable { scheduled = false; if (!closed) collect() }
    private val queue = CommentResponseTranslationQueue<Row>(translate, post, remove, parallelism = 3, allowParallel = allowParallel,
        apply = { row, text, complete -> display(row, text, complete) },
        sameBinding = { a, b -> a.model.get() === b.model.get() && a.cell?.get() === b.cell?.get() },
        visibleKeys = { cells.values.mapNotNull { it.row?.key } },
        save = { row, text ->
            if (!row.temporary) safely {
                liveModel(row)?.let {
                    host.save(it, row.content, row.scope.target, text)
                    rememberNative(row, text)
                }
            }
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

    private fun rememberOriginal(key: String) {
        originals += key
        while (originals.size > MAX_ROWS) originals.remove(originals.first())
    }

    // A button belongs to one bound row. Do not replay a stale tap on a
    // replacement model, a new target language or an incomplete translation.
    fun toggle(cell: Any, toOriginal: Boolean) {
        if (closed || host.enabled() != true) return
        val binding = cells[cell] ?: return
        val row = binding.row ?: return
        if (binding.dirty || row.scope != lastScope || row.scope != safely { host.scope() }) return
        val text = queue.completedTranslation(row.key) ?: return
        if (text == row.content.source || (row.key in originals) == toOriginal) return
        if (toOriginal && binding.translated != text) return
        val visible = if (toOriginal) text else row.content.source
        if (safely { matches(row, cell) != null && host.showing(cell, visible) } != true) return
        choose(row.key, toOriginal)
    }

    // A native list refresh can rebind many unrelated rows. Change only the requested
    // comment, using its full account, video, source and target identity for later binds.
    fun chooseOriginal(id: String, original: Boolean) {
        if (closed || id.isBlank()) return
        val matching = cells.toMap().entries.mapNotNull { (cell, binding) ->
            val row = binding.row ?: return@mapNotNull null
            if (row.scope != lastScope || row.content.id != id ||
                safely { matches(row, cell) } == null) null else row
        }
        val key = matching.map { it.key }.distinct().singleOrNull() ?: return
        choose(key, original)
    }

    private fun choose(key: String, original: Boolean) {
        if (original) rememberOriginal(key) else originals.remove(key)
        for (binding in cells.values.toList()) {
            val row = binding.row ?: continue
            if (row.key != key || row.scope != lastScope) continue
            val cell = row.cell?.get() ?: continue
            if (safely { matches(row, cell) } == null) continue
            if (original) {
                cancelRedraw(binding)
                safely { presentOriginal(row, cell, binding) }
            } else {
                safely { host.markTranslated(cell, null) }
                binding.dirty = true
            }
        }
        queue.releaseStale()
        if (!original) request()
    }

    private fun presentOriginal(row: Row, cell: Any, binding: Binding, attempt: Int = 0) {
        if (closed || row.key !in originals || cells[cell] !== binding || binding.row !== row || binding.dirty) return
        val model = readyModel(row, cell) {
            retryBody(binding, attempt) {
                row.cell?.get()?.let { presentOriginal(row, it, binding, attempt + 1) }
            }
        } ?: return
        val source = row.content.source
        host.markTranslated(cell, null)
        if (!host.bodyReady(cell)) return retryBody(binding, attempt) {
            row.cell?.get()?.let { presentOriginal(row, it, binding, attempt + 1) }
        }
        // Rebinding the same comment can supply a newer native translation, even
        // after the body became ready. Never replace an unrelated visible edit.
        val cached = queue.completedTranslation(row.key)
        val native = nativeTranslation(model, row)
        if (!host.showing(cell, source)) {
            val previous = listOfNotNull(binding.translated, binding.shown, cached, native)
                .firstOrNull { it != source && host.showing(cell, it) }
                ?: return retryBody(binding, attempt) {
                    row.cell?.get()?.let { presentOriginal(row, it, binding, attempt + 1) }
                }
            if (!host.showSource(cell, model, previous, source)) return
        }
        binding.shown = null
        binding.translated = null
        if (native != null && native != cached) queue.resolved(row.key, native)
        if ((native != null || (cached != null && cached != source)) && host.showing(cell, source)) {
            host.markOriginal(cell, source)
        }
    }

    // Some native text changes have no choice callback. Observe the old body BEFORE
    // the host resets the view for a payload bind. A normal bind is not a user choice.
    fun beforeBind(cell: Any) {
        val binding = cells[cell] ?: return
        val row = binding.row ?: return
        if (closed || binding.translated == null || binding.dirty || row.scope != lastScope ||
            queue.isPreview(row.key, binding.translated ?: return)) return
        safely {
            if (matches(row, cell) != null && host.showing(cell, row.content.source)) {
                rememberOriginal(row.key)
                binding.shown = null
                binding.translated = null
                cancelRedraw(binding)
                host.markTranslated(cell, null)
            }
        }
    }

    fun bind(cell: Any) {
        if (closed) return
        val binding = cells.getOrPut(cell) { Binding() }
        cancelRedraw(binding)
        // Payload binds can reuse a view without changing its text.
        safely { host.markTranslated(cell, null) }
        binding.dirty = true
        request()
    }

    fun unbind(cell: Any) {
        beforeBind(cell)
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
        if (choiceScope != scope) {
            originals.clear()
            choiceScope = scope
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
                    if (previous?.temporary != true) binding.row = null
                    binding.translated = null
                    binding.dirty = false
                    admit(model, cell, binding, scope)
                    // The source or the parent video can arrive after the model.
                    binding.dirty = binding.row == null
                    if (previous?.key != binding.row?.key || previous?.scope != scope) binding.recoveries = 0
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
        // A missing server ID may still be translated on the visible model. Never persist
        // it, use an occupied server cache slot or dispatch it from a background page.
        if (cell == null && (data.id.isBlank() || data.id == "0")) return null
        if (data.id.length > 128 || video.isBlank() || video.length > 128 ||
            data.source.isBlank() || data.source.length > ManualCommentTranslation.MAX_SOURCE_LENGTH) return null
        return if (video == data.video) data else data.copy(video = video)
    }

    // A copied source in the native slot must not cancel a pending retry or displace a
    // completed translation. An unchanged result from our own transport is still cached.
    private fun nativeTranslation(model: Any, row: Row): String? {
        if (row.temporary) return null
        val text = host.existing(model, row.scope.target) ?: return null
        return text.takeIf { it.isNotBlank() && it != row.content.source &&
            !queue.isPreview(row.key, it) && rememberNative(row, it) }
    }

    // Native cache entries may outlive an edit. Only a known mismatch suppresses
    // reuse. Even a fingerprint collision merely requests a fresh translation.
    private fun rememberNative(row: Row, text: String): Boolean {
        val slot = NativeSlot(row.content.video, row.content.id, row.scope.target, text.length, text.hashCode())
        nativeOwners[slot]?.let { return it == row.key }
        nativeOwners[slot] = row.key
        if (nativeOwners.size > MAX_ROWS) nativeOwners.remove(nativeOwners.keys.first())
        return true
    }

    private fun admit(model: Any, cell: Any?, binding: Binding?, scope: Scope) {
        val data = content(model, cell) ?: run { binding?.row = null; return }
        val prior = binding?.row
        val row = if (prior != null && prior.temporary && prior.model.get() === model &&
            prior.content == data && prior.scope == scope) prior else Row(model, cell, data, scope, ++localSequence)
        binding?.row = row
        if (row.key in originals) {
            if (cell != null && binding != null) presentOriginal(row, cell, binding)
            return
        }
        submit(row, model)
    }

    private fun submit(row: Row, model: Any) {
        val existing = nativeTranslation(model, row)
        if (existing != null) {
            queue.resolved(row.key, existing)
            display(row, existing, complete = true)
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

    private fun current(row: Row): Boolean {
        if (closed || row.key in originals) return false
        return safely {
            val enabled = if (collecting != null) true else host.enabled()
            if (enabled == false) return@safely false
            val scope = collecting ?: if (enabled == true) host.scope() else null
            if (scope != null && scope != row.scope) return@safely false
            if (scope != null && liveModel(row) != null) return@safely true
            // The queue drops this result. Only a still-visible holder can request
            // it again. A page model and its visible reply can be different objects.
            for (binding in cells.values) {
                val bound = binding.row ?: continue
                if (bound.key == row.key && bound.scope == row.scope) recover(bound, binding, 0)
            }
            false
        } == true
    }

    private fun recover(row: Row, binding: Binding, attempt: Int) {
        if (binding.dirty || binding.recoveries >= 2) return
        retryBody(binding, attempt) {
            val cell = row.cell?.get() ?: return@retryBody
            if (closed || row.key in originals || cells[cell] !== binding || binding.row !== row || binding.dirty) return@retryBody
            val model = readyModel(row, cell) { recover(row, binding, attempt + 1) } ?: return@retryBody
            binding.recoveries++
            submit(row, model)
        }
    }

    // Poll only missing data. A different account, language, playback, holder
    // or source invalidates this operation, even if the old data returns later.
    private inline fun readyModel(row: Row, cell: Any, verified: Scope? = null, unavailable: () -> Unit): Any? {
        val enabled = host.enabled()
        if (enabled == false) return null
        val scope = if (enabled == true) verified ?: collecting ?: host.scope() else null
        if (scope != null && scope != row.scope) return null
        val model = row.model.get() ?: return null
        val attached = host.model(cell)
        if (attached != null && attached !== model) return null
        val data = if (attached != null) content(model, cell) else null
        if (data != null && data != row.content) return null
        if (scope != null && data != null) return model
        unavailable()
        return null
    }

    private fun display(row: Row, text: String, complete: Boolean) {
        if (closed || row.key in originals || text == row.content.source || host.enabled() != true) return
        for ((cell, binding) in cells.toMap()) {
            val bound = binding.row ?: continue
            if (bound.key != row.key || bound.scope != row.scope) continue
            cancelRedraw(binding)
            safely { paint(bound, binding, text, complete, 0) }
        }
    }

    private fun cancelRedraw(binding: Binding) {
        binding.redraw?.let(remove)
        binding.redraw = null
    }

    // Share a bounded timer for missing binding data and late bodies. A native
    // refusal must never trigger a later overwrite or another network request.
    // A nonempty body can still belong to the previous holder. Wait only for an
    // exact match. The callback captures the weak row, never the live cell or model.
    private fun retryBody(binding: Binding, attempt: Int, retry: () -> Unit) {
        if (attempt >= RETRY_MS.size) return
        cancelRedraw(binding)
        val redraw = Runnable {
            binding.redraw = null
            safely { retry() }
        }
        binding.redraw = redraw
        post(redraw, RETRY_MS[attempt])
    }

    private fun paint(row: Row, binding: Binding, text: String, complete: Boolean, attempt: Int) {
        val cell = row.cell?.get() ?: return
        if (closed || row.key in originals || cells[cell] !== binding || binding.row !== row || binding.dirty) return
        // Immediate delivery has already checked the scope in the queue or collect().
        // Timer callbacks must obtain a fresh scope instead.
        val model = readyModel(row, cell, if (attempt == 0) row.scope else null) {
            retryBody(binding, attempt) { paint(row, binding, text, complete, attempt + 1) }
        } ?: return
        val previous = binding.shown?.takeUnless {
            !host.showing(cell, it) && host.showing(cell, row.content.source)
        }
        if (!host.bodyReady(cell) || (previous == null && !host.showing(cell, text) &&
                !host.showing(cell, row.content.source))) {
            return retryBody(binding, attempt) { paint(row, binding, text, complete, attempt + 1) }
        }
        if (previous != null && !host.showing(cell, previous)) return
        // Native translations can already be visible. Do not take ownership of them.
        if (!host.showing(cell, text)) {
            if (!host.render(cell, model, previous, text)) return
            binding.shown = text
        }
        if (host.showing(cell, text)) binding.translated = text
        if (complete && host.showing(cell, text)) host.markTranslated(cell, text)
    }

    private fun reset() {
        remove(drain)
        scheduled = false
        retry = 0
        queue.cancel()
        nativeOwners.clear()
        lastScope = null
        clearPages()
        restoreBindings()
    }

    private fun restoreBinding(cell: Any, binding: Binding) {
        cancelRedraw(binding)
        safely { host.markTranslated(cell, null) }
        val row = binding.row
        val shown = binding.shown
        binding.row = null
        binding.shown = null
        binding.translated = null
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
        originals.clear()
        choiceScope = null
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
        private val RETRY_MS = longArrayOf(150, 500, 1500, 4000, 8000)
    }
}
