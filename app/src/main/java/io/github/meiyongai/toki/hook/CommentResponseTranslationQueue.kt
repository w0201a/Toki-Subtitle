package io.github.meiyongai.toki.subtitle.hook

/** Translate all admitted response rows, independent of which RecyclerView cells happen to be visible. */
internal class CommentResponseTranslationQueue<T>(
    private val translate: (String, (String?) -> Unit) -> AutoCloseable,
    private val post: (Runnable, Long) -> Unit,
    private val remove: (Runnable) -> Unit,
    /**
     * Applies the latest visible text on the main thread. The third argument is
     * true only for the final, fully translated result. Partial results are
     * intentionally delivered as soon as a segment finishes so a visible
     * comment does not wait for unrelated segments in the same row.
     */
    private val apply: (T, String, Boolean) -> Unit,
    private val capacity: Int = 2500,
    private val sameBinding: (T, T) -> Boolean = { first, second -> first == second },
    private val visibleKeys: () -> Collection<String> = { emptyList() },
    private val save: (T, String) -> Unit = { _, _ -> },
) : AutoCloseable {
    private class Entry<T>(val key: String, var value: T, val source: String, var current: () -> Boolean) {
        var partial: String? = null
    }
    private val pending = LinkedHashMap<String, Entry<T>>()
    private val completed = LinkedHashMap<String, String>()
    // The host can copy a preview into a replacement model, including its target
    // language. Preserve the last preview across cancellation and failed segments
    // so a later response can retry or recover the completed translation.
    private val previews = LinkedHashMap<String, String>()
    private var active: Entry<T>? = null
    private var task: ManualCommentTranslation? = null
    private var closed = false
    private var revision = 0L
    private var scheduled = false
    private val pump = Runnable { scheduled = false; next() }
    val queued: Int get() = pending.size + if (active == null) 0 else 1
    fun isPreview(key: String, text: String): Boolean = previews[key] == text

    fun offer(key: String, value: T, source: String, current: () -> Boolean): Boolean {
        if (closed || !current() || source.isBlank() || source.length > ManualCommentTranslation.MAX_SOURCE_LENGTH) return false
        completed[key]?.let { if (current()) apply(value, it, true); return true }
        val running = active
        if (running != null && running.key == key) {
            // The key includes the account, video, comment, source and target. A new
            // response may replace the model while its translation is still in flight.
            val rebound = !sameBinding(running.value, value)
            running.value = value
            running.current = current
            if (rebound) running.partial?.let { apply(value, it, false) }
            return true
        }
        if (running != null && !running.current()) release()
        if (key !in pending && queued >= capacity) {
            val visible = visibleKeys().toSet()
            if (key !in visible) return false
            val displaced = pending.keys.lastOrNull { it !in visible } ?: return false
            pending.remove(displaced)
        }
        pending[key] = Entry(key, value, source, current)
        if (active == null && !scheduled) schedule(0)
        return true
    }
    /** Called after all holder changes in one main-thread turn have been reconciled. */
    fun releaseStale() {
        if (active?.current?.invoke() == false) release()
    }
    /** Native results can arrive while our own translation is still queued or in flight. */
    fun resolved(key: String, text: String) {
        if (closed || text.isBlank()) return
        pending.remove(key)
        if (active?.key == key) release()
        completed[key] = text
        if (previews[key] == text) previews.remove(key)
        while (completed.size > capacity) completed.remove(completed.keys.first())
    }
    private fun schedule(delay: Long) {
        scheduled = true
        post(pump, delay)
    }
    private fun release() {
        active = null
        task?.close()
        task = null
        remove(pump)
        schedule(150)
    }
    private fun next() {
        if (closed || active != null) return
        val visible = visibleKeys()
        var budget = 24
        while (pending.isNotEmpty()) {
            // A video switch can invalidate a whole backlog. Do not check thousands
            // of old identities and host models on one frame.
            if (budget-- == 0) { schedule(16); return }
            val key = visible.firstOrNull { it in pending } ?: pending.keys.first()
            val value = checkNotNull(pending.remove(key))
            if (!value.current()) continue
            active = value
            val token = revision
            val session = ManualCommentTranslation(translate = { text, done ->
                if (!closed && token == revision && value.current()) translate(text, done)
                else { done(null); AutoCloseable { } }
            }, post = post, remove = remove, changed = changed@{ state ->
                if (closed || token != revision || active !== value) return@changed
                if (!value.current()) {
                    // A collected/recycled model must not block all subsequent rows.
                    release()
                    return@changed
                }
                val finished = !state.busy && state.failed == 0 && state.completed == state.total
                val result = state.translated ?: state.original.takeIf { finished }
                if (!state.busy) release()
                if (finished) {
                    resolved(value.key, checkNotNull(result))
                    save(value.value, result)
                }
                if (!result.isNullOrBlank() && (result != value.partial || finished)) {
                    value.partial = result
                    if (!finished) {
                        previews[value.key] = result
                        while (previews.size > capacity) previews.remove(previews.keys.first())
                    }
                    apply(value.value, result, finished)
                }
            })
            task = session
            session.start(value.source)
            return
        }
    }
    fun cancel() {
        revision++; task?.close(); task = null; active = null; pending.clear(); remove(pump); scheduled = false
    }
    override fun close() { if (!closed) { cancel(); closed = true; completed.clear(); previews.clear() } }
}
