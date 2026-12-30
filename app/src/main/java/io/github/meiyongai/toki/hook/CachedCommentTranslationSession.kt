package io.github.meiyongai.toki.subtitle.hook

/** Partial previews remain visible and retryable, but never enter the archive. */
internal val ManualCommentTranslation.State.cacheableTranslation: String?
    get() = translated?.takeIf { !busy && failed == 0 }

/** Main-thread per-dialog coordinator; injected scheduling/transport keeps stale-result behavior testable without Android. */
internal class CachedCommentTranslationSession(
    private val post: (Runnable, Long) -> Unit,
    private val remove: (Runnable) -> Unit,
    private val valid: () -> Boolean,
    private val changed: (OfflineCommentData.Row, String, ManualCommentTranslation.State) -> Unit,
    private val complete: (OfflineCommentData.Row, String, String) -> Unit,
) : AutoCloseable {
    private var task: ManualCommentTranslation? = null
    private var request: ((String, (String?) -> Unit) -> AutoCloseable)? = null
    private var row: OfflineCommentData.Row? = null
    private var target = ""
    private var generation = 0L
    private var settled = false
    private var closed = false
    val busy: Boolean get() = task?.snapshot()?.busy == true

    fun start(value: OfflineCommentData.Row, language: String,
        transport: (String, (String?) -> Unit) -> AutoCloseable): Boolean {
        if (closed || !valid() || value.source.isBlank() || value.source.length > ManualCommentTranslation.MAX_SOURCE_LENGTH ||
            value.sourceTruncated || CommentTranslationKey.normalizedTarget(language) == null || busy) return false
        if (row?.id == value.id && row?.source == value.source && target == language && task?.snapshot()?.failed?.let { it > 0 } == true) {
            settled = false; request = transport; task?.retryFailed(); return true
        }
        cancel()
        row = value; target = language; settled = false; request = transport
        val token = generation
        val session = ManualCommentTranslation(translate = { text, done ->
            if (closed || generation != token || !valid()) { done(null); AutoCloseable { } }
            else checkNotNull(request).invoke(text, done) // Completion is marshalled to the main scheduler by ManualCommentTranslation.
        }, post = post, remove = remove, changed = { state ->
            if (!closed && token == generation && !settled && valid()) {
                // The final segment and the scheduled pump can both publish completion.
                if (!state.busy) settled = true
                changed(value, language, state)
                val text = state.cacheableTranslation
                if (text != null && !closed && token == generation && valid()) {
                    complete(value, language, text)
                }
            }
        })
        task = session
        session.start(value.source)
        return true
    }

    fun cancel() {
        generation++; task?.close(); task = null; request = null; row = null; target = ""; settled = false
    }
    override fun close() { if (!closed) { closed = true; cancel() } }
}
