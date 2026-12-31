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
    parallelism: Int = 1,
    private val sameBinding: (T, T) -> Boolean = { first, second -> first == second },
    private val visibleKeys: () -> Collection<String> = { emptyList() },
    private val save: (T, String) -> Unit = { _, _ -> },
    private val allowParallel: () -> Boolean = { false },
) : AutoCloseable {
    private class Entry<T>(val key: String, var value: T, val source: String, var current: () -> Boolean) {
        var partial: String? = null
        var attempts = 0
        var task: ManualCommentTranslation? = null
        var resume: ManualCommentTranslation? = null
        var wake: Runnable? = null
    }
    private val pending = LinkedHashMap<String, Entry<T>>()
    // Park only failed visible rows. Other rows keep using available transport slots.
    private val waiting = LinkedHashMap<String, Entry<T>>()
    // Keep only validated segments for visible comments interrupted between
    // deliveries. The full identity is the key. Scope reset drops every part.
    private val accepted = LinkedHashMap<String, ManualCommentTranslation.Progress>()
    private val completed = LinkedHashMap<String, String>()
    // The host can copy a preview into a replacement model, including its target
    // language. Preserve the last preview across cancellation and failed segments
    // so a later response can retry or recover the completed translation.
    private val previews = LinkedHashMap<String, String>()
    private val maximum = parallelism.also { require(it in 1..4) }
    private val parallelism: Int get() = if (maximum > 1 && allowParallel()) maximum else 1
    private val active = linkedMapOf<String, Entry<T>>()
    private var closed = false
    private var revision = 0L
    private var scheduled = false
    private val pump = Runnable { scheduled = false; next() }
    val queued: Int get() = waiting.size + pending.size + active.size
    fun completedTranslation(key: String): String? = completed[key]
    fun isPreview(key: String, text: String): Boolean = previews[key] == text

    fun offer(key: String, value: T, source: String, current: () -> Boolean): Boolean {
        if (closed || !current() || source.isBlank() || source.length > ManualCommentTranslation.MAX_SOURCE_LENGTH) return false
        completed[key]?.let { if (current()) apply(value, it, true); return true }
        (waiting[key] ?: pending[key])?.let { queued ->
            queued.value = value
            queued.current = current
            return true
        }
        val running = active[key]
        if (running != null) {
            // The key includes the account, video, comment, source and target. A new
            // response may replace the model while its translation is still in flight.
            val rebound = !sameBinding(running.value, value)
            running.value = value
            running.current = current
            if (rebound) running.partial?.let { apply(value, it, false) }
            return true
        }
        if (active.size >= parallelism) releaseStale()
        if (key !in pending && queued >= capacity) {
            val visible = visibleKeys().toSet()
            if (key !in visible) return false
            val displaced = pending.keys.lastOrNull { it !in visible } ?: return false
            pending.remove(displaced)?.let(::discard)
        }
        pending[key] = Entry(key, value, source, current)
        if (active.size < parallelism && !scheduled) schedule(0)
        return true
    }
    /** Called after all holder changes in one main-thread turn have been reconciled. */
    fun releaseStale() {
        active.values.toList().forEach { if (!it.current()) release(it) }
    }
    /** Native results can arrive while our own translation is still queued or in flight. */
    fun resolved(key: String, text: String) {
        if (closed || text.isBlank()) return
        pending.remove(key)?.let(::discard)
        waiting.remove(key)?.let(::discard)
        active[key]?.let(::release)
        accepted.remove(key)
        completed[key] = text
        if (previews[key] == text) previews.remove(key)
        if (completed.size > capacity) {
            // Keep the visible action usable when a page of background replies finishes.
            val visible = visibleKeys().toSet()
            completed.remove(completed.keys.firstOrNull { it !in visible } ?: completed.keys.first())
        }
    }
    private fun discard(entry: Entry<T>) {
        entry.wake?.let(remove)
        entry.wake = null
        entry.resume?.close()
        entry.resume = null
    }

    private fun defer(entry: Entry<T>) {
        if (entry.attempts >= 2 || entry.key !in visibleKeys() || waiting.size >= 32) return
        entry.resume = entry.task ?: return
        entry.task = null // release the lane but preserve successful segments until the retry
        waiting[entry.key] = entry
        val wake = Runnable {
            if (waiting[entry.key] !== entry) return@Runnable
            waiting.remove(entry.key)
            entry.wake = null
            if (closed || entry.key !in visibleKeys() || !entry.current()) {
                discard(entry)
                return@Runnable
            }
            pending[entry.key] = entry
            if (active.size < parallelism && !scheduled) schedule(0)
        }
        entry.wake = wake
        post(wake, if (entry.attempts++ == 0) 1500L else 5000L)
    }

    private fun schedule(delay: Long) {
        scheduled = true
        post(pump, delay)
    }
    private fun release(entry: Entry<T>) {
        if (active[entry.key] !== entry) return
        active.remove(entry.key)
        entry.task?.close()
        entry.task = null
        if (!scheduled) schedule(150)
    }
    private fun next() {
        if (closed || active.size >= parallelism) return
        val visible = visibleKeys()
        var budget = 24
        while (pending.isNotEmpty()) {
            // A video switch can invalidate a whole backlog. Do not check thousands
            // of old identities and host models on one frame.
            if (budget-- == 0) { schedule(16); return }
            val key = visible.firstOrNull { it in pending } ?: pending.keys.first()
            val value = checkNotNull(pending.remove(key))
            if (!value.current() || (value.resume != null && key !in visible)) {
                discard(value)
                continue
            }
            active[key] = value
            // Preserve the start interval even when multiple replies are waiting on transport.
            if (parallelism > 1 && active.size < parallelism && !scheduled) schedule(150)
            val resume = value.resume
            if (resume != null) {
                value.resume = null
                value.task = resume
                resume.retryFailed()
                return
            }
            val token = revision
            val session = ManualCommentTranslation(translate = { text, done ->
                if (!closed && token == revision && value.current()) translate(text, done)
                else { done(null); AutoCloseable { } }
            }, post = post, remove = remove, changed = changed@{ state ->
                if (closed || token != revision || active[key] !== value) return@changed
                if (!value.current()) {
                    // A collected/recycled model must not block all subsequent rows.
                    release(value)
                    return@changed
                }
                if (state.busy && state.completed > 0 && state.total > 1 && key in visibleKeys()) {
                    val task = value.task
                    if (task != null && accepted[key]?.results?.count { it != null } != state.completed) {
                        accepted[key] = task.progress()
                        if (accepted.size > 32) accepted.remove(accepted.keys.first())
                    }
                }
                val finished = !state.busy && state.failed == 0 && state.completed == state.total
                val result = state.translated ?: state.original.takeIf { finished }
                if (!state.busy) {
                    if (state.failed > 0) defer(value)
                    release(value)
                }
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
            value.task = session
            session.start(value.source, accepted[key])
            return
        }
    }
    fun cancel() {
        revision++
        accepted.clear()
        val cancelled = active.values.toList()
        active.clear()
        cancelled.forEach { it.task?.close(); it.task = null }
        waiting.values.forEach(::discard)
        waiting.clear()
        pending.values.forEach(::discard)
        pending.clear()
        remove(pump)
        scheduled = false
    }
    override fun close() { if (!closed) { cancel(); closed = true; completed.clear(); previews.clear() } }
}
