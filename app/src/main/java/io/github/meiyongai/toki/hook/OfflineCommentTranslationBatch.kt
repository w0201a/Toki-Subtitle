package io.github.meiyongai.toki.subtitle.hook

/** A short turn for one account, video and target. No pending text survives the turn.
 * Host calls happen outside the archive monitor and keep the existing per-lane concurrency. */
internal object OfflineCommentTranslationBatch {
    const val SIZE = 8
    private const val TURN_NS = 1_500_000_000L

    fun pending(rows: List<OfflineCommentData.Row>, target: String, count: Int, offset: Int = 0): List<OfflineCommentData.Row> {
        require(count in 1..SIZE)
        // The offset counts still-pending originals, never translated or truncated rows.
        // A productive turn removes its results, leaving the failed prefix in place.
        val candidates = rows.asSequence().filter { it.source.isNotBlank() && !it.sourceTruncated &&
            (it.translation.isNullOrBlank() || CommentTranslationKey.normalizedTarget(it.language) != target)
        }
        val skip = offset.coerceAtLeast(0)
        val ready = candidates.drop(skip).take(count).toList().ifEmpty {
            // Wrap only at the end. Avoid counting an entire archive before each
            // successful batch, or sizing an allocation from a persisted offset.
            if (skip == 0) emptyList() else {
                val size = candidates.count()
                if (size == 0) emptyList() else candidates.drop(skip % size).take(count).toList()
            }
        }
        // A truncated original must prevent completion but never starve later complete rows.
        return ready.ifEmpty { listOfNotNull(rows.firstOrNull { it.sourceTruncated && it.source.isNotBlank() }) }
    }

    fun run(rows: List<OfflineCommentData.Row>, target: String, current: () -> Boolean,
            translate: (String) -> String, commit: (List<OfflineCommentData.Row>) -> Unit,
            clock: () -> Long = System::nanoTime) {
        require(rows.size in 1..SIZE)
        val start = clock()
        val results = ArrayList<OfflineCommentData.Row>(rows.size)
        val byText = HashMap<String, String>()
        try {
            for (row in rows) {
                if (!current() || results.isNotEmpty() && clock() - start >= TURN_NS) break
                require(!row.sourceTruncated && row.source.isNotBlank()) { "Comment original is incomplete" }
                val text = row.translation?.takeIf { it.isNotBlank() && CommentTranslationKey.normalizedTarget(row.language) == target }
                    ?: byText[row.source] ?: translate(row.source)
                require(text.isNotBlank() && text.length <= 80000)
                byText[row.source] = text
                results.add(row.copy(translation = text, language = target))
            }
        } finally {
            // Preserve earlier successes if a later request times out. The caller still backs off on failure.
            if (results.isNotEmpty() && current()) commit(results)
        }
    }
}
