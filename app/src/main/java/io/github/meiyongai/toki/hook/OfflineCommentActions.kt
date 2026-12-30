package io.github.meiyongai.toki.subtitle.hook

/** One dialog owns these main-thread counters. Workers can only check their generation. */
internal class OfflineCommentActions {
    @Volatile var epoch = 0L
        private set
    private var mediaTasks = 0
    val loadingMedia get() = mediaTasks > 0

    // Only an explicit online request may fetch another page. While translating an
    // admitted page, scrolling and archive refreshes must not replace that snapshot.
    private enum class Phase { IDLE, FETCH, PAGE_TRANSLATION, LOCAL_TRANSLATION }
    private var phase = Phase.IDLE
    var rowPending = false
        private set
    val preparing get() = phase == Phase.PAGE_TRANSLATION || phase == Phase.LOCAL_TRANSLATION
    val canPage get() = phase == Phase.FETCH && !rowPending
    val running get() = phase != Phase.IDLE || rowPending || loadingMedia

    fun beginOnline() { phase = Phase.FETCH }
    fun beginLocal() { phase = Phase.LOCAL_TRANSLATION }

    fun pageReady() {
        if (canPage) phase = Phase.PAGE_TRANSLATION
    }

    // One row stays pending until the archive write returns, even after the
    // translation service has gone idle.
    fun beginRow() { rowPending = true }
    fun endRow() { rowPending = false }

    fun endPass() {
        phase = if (phase == Phase.PAGE_TRANSLATION) Phase.FETCH else Phase.IDLE
    }

    fun finish() {
        phase = Phase.IDLE
        rowPending = false
    }

    fun current(token: Long) = token == epoch

    fun guard(action: () -> Unit): Runnable {
        val token = epoch
        return Runnable { if (current(token)) action() }
    }

    fun beginMedia(): Long {
        mediaTasks++
        return epoch
    }

    fun finishMedia(token: Long): Boolean {
        if (!current(token) || mediaTasks == 0) return false
        mediaTasks--
        return true
    }

    fun cancel() {
        epoch++
        finish()
        mediaTasks = 0
    }
}
