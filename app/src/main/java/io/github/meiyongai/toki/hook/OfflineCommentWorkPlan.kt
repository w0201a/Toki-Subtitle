package io.github.meiyongai.toki.subtitle.hook

/** Independent source, translation and media lanes. Registration batches contain at most five videos. */
internal object OfflineCommentWorkPlan {
    const val BATCH_SIZE = 5
    enum class Lane { SOURCE, TRANSLATION, MEDIA }
    class Workers(lane: Lane, private val parallel: () -> Boolean = { false }) : AutoCloseable {
        private val capacity = when (lane) { Lane.SOURCE -> 3; Lane.TRANSLATION -> 4; Lane.MEDIA -> 2 }
        private val executor = java.util.concurrent.Executors.newFixedThreadPool(capacity) { task -> Thread(task, "toki-cache-" + lane.name.lowercase()).apply { isDaemon = true } }

        private data class Turn(val item: Job, val number: Int)

        fun runWindow(items: List<Job>, action: (Job) -> Unit) {
            runWindow(items, 1) { action(it); false }
        }

        // Only the owner edits the FIFO. A continuation is appended after its previous call
        // completes, so first visits take priority and no two requests share a video cursor.
        fun runWindow(items: List<Job>, maxTurns: Int, action: (Job) -> Boolean) {
            require(maxTurns in 1..4)
            val queue = ArrayDeque(items.distinctBy { it.key }.map { Turn(it, 1) })
            val completed = java.util.concurrent.ExecutorCompletionService<Turn?>(executor)
            var pending = 0
            var tailStarted: Long? = null
            var failure: java.util.concurrent.ExecutionException? = null
            while (queue.isNotEmpty() || pending > 0) {
                if (executor.isShutdown) return
                while (queue.isNotEmpty() && failure == null && pending < capacity) {
                    val parallelNow = parallel()
                    val turn = queue.first()
                    if (turn.number > 1) {
                        val started = tailStarted ?: System.nanoTime().also { tailStarted = it }
                        // Yield to newly registered videos and to updated configuration.
                        if (!parallelNow || System.nanoTime() - started >= 1_500_000_000L) {
                            queue.clear()
                            break
                        }
                    }
                    if (!parallelNow && pending > 0) break
                    queue.removeFirst()
                    if (!parallelNow) {
                        try { action(turn.item) }
                        catch (error: Exception) { throw java.util.concurrent.ExecutionException(error) }
                        continue
                    }
                    completed.submit(java.util.concurrent.Callable {
                        if (action(turn.item) && turn.number < maxTurns) Turn(turn.item, turn.number + 1) else null
                    })
                    pending++
                }
                if (pending == 0) break
                try { completed.take().get()?.let { queue.addLast(it) } }
                catch (error: java.util.concurrent.ExecutionException) { failure = failure ?: error }
                pending--
            }
            failure?.let { throw it }
        }

        override fun close() { executor.shutdownNow() }
    }

    data class Job(val key: String, val firstPage: Boolean, val sourceReady: Boolean, val translationReady: Boolean,
        val retryAt: Long, val lastRun: Long, val mediaReady: Boolean = true)
    fun batch(jobs: List<Job>, lane: Lane, now: Long) = ordered(jobs, lane, now).take(BATCH_SIZE)

    // New registrations must not sit behind every deep page across 60+ videos.
    // Give already admitted first pages priority, then take one bounded slice
    // of the backlog before reading the durable queue again. The transient
    // last-run clock rotates the slice without another full preferences sync.
    fun window(jobs: List<Job>, lane: Lane, now: Long): List<Job> {
        val ordered = ordered(jobs, lane, now)
        if (lane != Lane.SOURCE) return ordered
        val first = ordered.indexOfFirst { it.firstPage }
        return if (first < 0) ordered else ordered.take(first + BATCH_SIZE * 2)
    }
    fun ordered(jobs: List<Job>, lane: Lane, now: Long): List<Job> = jobs.asSequence()
        .filter { when (lane) { Lane.SOURCE -> !it.sourceReady; Lane.TRANSLATION -> it.firstPage && !it.translationReady; Lane.MEDIA -> it.firstPage && !it.mediaReady } }
        .filter { it.retryAt <= now }
        .sortedWith(compareBy<Job> { if (lane == Lane.SOURCE && !it.firstPage) 0 else 1 }.thenBy { it.lastRun }.thenBy { it.key })
        .toList()
    fun nextDelay(jobs: List<Job>, lane: Lane, now: Long): Long? = jobs.asSequence()
        .filter { when (lane) { Lane.SOURCE -> !it.sourceReady; Lane.TRANSLATION -> it.firstPage && !it.translationReady; Lane.MEDIA -> it.firstPage && !it.mediaReady } }
        .map { (it.retryAt - now).coerceAtLeast(250L) }.minOrNull()
    fun retryDelay(attempt: Int): Long = when {
        attempt <= 1 -> 5_000L
        attempt == 2 -> 15_000L
        attempt == 3 -> 60_000L
        else -> 300_000L
    }
}
