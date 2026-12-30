package io.github.meiyongai.toki.subtitle.ui.screen

import io.github.meiyongai.toki.subtitle.R
import org.junit.Assert.*
import org.junit.Test

class OfflineCommentStatusTest {
    private fun status(storage: String? = "sqlite-v3", queued: Int = 0, retry: Int = 0,
                       partial: Int? = 1, prepared: Int? = 0, verified: Boolean = true,
                       network: Boolean = false) =
        OfflineCommentStatus(storage, 3, 1, queued, retry, partial, prepared, verified, network)

    @Test fun legacyCacheOffIsDistinctFromOfflineAndOnlyShownForPendingWork() {
        fun report(enabled: Boolean, online: Boolean, waiting: Boolean = true) =
            OfflineCommentStatus("legacy-v1", 1, if (waiting) 0 else 1, 0, if (waiting) 1 else 0,
                0, 0, true, online, cacheEnabled = enabled)
        val disabled = report(false, false)
        assertTrue(disabled.showCacheOff)
        assertFalse(disabled.showRetryHint)
        assertFalse(disabled.showNetworkHint)
        assertFalse(report(false, false, waiting = false).showCacheOff)
        assertTrue(report(true, false).showNetworkHint)
        assertFalse(report(true, true).showNetworkHint)
        assertEquals(R.string.offline_comment_status_legacy, disabled.engineLabel)
        assertEquals(R.string.offline_comment_status_v3, status().engineLabel)
        assertNull(status(null).engineLabel)
    }

    @Test fun reportedWaitsOverrideTheBackgroundFlagOnlyForNewHosts() {
        fun hint(background: Boolean, blocked: Int?, verified: Boolean = true) =
            OfflineCommentStatus("sqlite-v3", 3, 1, 1, 0, 0, 0, verified, background, blocked).showNetworkHint
        assertFalse(hint(false, 0))
        assertTrue(hint(true, 1))
        assertTrue(hint(false, 2))
        assertFalse(hint(false, 1, verified = false))
        assertTrue(hint(false, null))
        assertFalse(hint(true, null))
    }

    @Test fun partialAndPausedDoNotIndicateAStalledNetwork() {
        val s = status()
        assertEquals(1, s.finishedPartial)
        assertFalse(s.showNetworkHint)
        assertFalse(s.showRetryHint)
        assertEquals(R.string.offline_comment_status_queued, s.queueLabel)
    }
    @Test fun legacyPartialCountExcludesTransientFailures() {
        val pending = status(null, partial = 2, prepared = 1)
        assertEquals(1, pending.finishedPartial)
        assertTrue(pending.showNetworkHint)
        assertEquals(R.string.offline_comment_status_awaiting_registration, pending.queueLabel)
        assertFalse(status(null, prepared = 2).showNetworkHint)
        assertNull(status(null, prepared = null).finishedPartial)
    }
    @Test fun retriesAndQueueAreIndependentOfMissingStatusFields() {
        assertTrue(status(queued = 1).showNetworkHint)
        assertFalse(status(queued = 1, network = true).showNetworkHint)
        assertTrue(status(retry = 1).showRetryHint)
        assertFalse(status(retry = 1, verified = false).showRetryHint)
        assertFalse(status(retry = 1, verified = false).showNetworkHint)
        assertEquals(2, status(partial = null, prepared = 2).finishedPartial)
    }
}
