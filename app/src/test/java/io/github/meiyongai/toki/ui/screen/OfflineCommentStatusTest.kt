package io.github.meiyongai.toki.subtitle.ui.screen

import android.os.Bundle
import io.github.meiyongai.toki.subtitle.R
import io.github.meiyongai.toki.subtitle.hook.OfflineCommentProgressUi
import java.util.concurrent.Executor
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35])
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

    @Test fun readinessUsesRegisteredVideosAndNeverInventsAnEmptyProgressBar() {
        fun progress(videos: Int, ready: Int, verified: Boolean = true, error: Boolean = false) =
            OfflineCommentStatus("legacy-v1", videos, ready, 7, 1, 0, 0, verified, true,
                readFailed = error, scanVideos = 100).readyFraction
        assertEquals(0.5f, progress(4, 2)!!, 0.001f)
        assertNull(progress(0, 0))
        assertNull(progress(2, 3))
        assertNull(progress(3, 1, verified = false))
        assertNull(progress(3, 1, error = true))
    }

    @Test fun freshScanAndScanFailureOverridePreviousLibraryCounts() {
        fun label(count: Int, scanning: Boolean = false, failed: Boolean = false) =
            OfflineCommentStatus("sqlite-v3", 2, 1, 0, 0, 0, 0, true, true,
                scanning = scanning, scanVideos = count, scanFailed = failed).scanLabel
        assertNull(label(-1))
        assertEquals(R.string.offline_comment_status_scanned, label(0))
        assertEquals(R.string.offline_comment_status_scan_failed, label(9, failed = true))
        assertEquals(R.string.offline_comment_status_scanning, label(9, scanning = true, failed = true))
    }

    private fun offlineReport() = Bundle().apply {
        putString("storage", "legacy-v1")
        putBoolean("verified", true)
        putBoolean("network", false)
        putInt("videos", 120)
        putInt("ready", 3)
        putInt("sourcesReady", 120)
        putInt("partial", 117)
        putInt("preparedPartial", 117)
    }

    private fun sheet(report: Bundle?) =
        OfflineCommentProgressUi.message(RuntimeEnvironment.getApplication(), report, true, false)

    @Test fun asynchronousProgressHandlesStartupDisconnectionRecoveryAndReinitialization() {
        val context = RuntimeEnvironment.getApplication()
        val workers = ArrayDeque<Runnable>()
        val main = ArrayDeque<Runnable>()
        var report: Bundle? = null
        val read = OfflineCommentProgressUi.ProgressRead(Executor { workers.addLast(it) }, Executor { main.addLast(it) }) {
            report
        }
        var text = ""
        fun refresh() {
            read.request { text = sheet(it) }
            read.request { fail("concurrent refresh was not coalesced") }
            assertEquals(1, workers.size)
            val previous = text
            workers.removeFirst().run()
            assertEquals(previous, text)
            main.removeFirst().run()
        }
        refresh()
        val preparing = context.getString(R.string.offline_comment_status_preparing)
        val waiting = context.getString(R.string.offline_comment_sheet_waiting)
        assertTrue(text.contains(preparing))
        report = offlineReport().apply { putInt("preparedPartial", 116) }
        refresh()
        assertTrue(text.contains(waiting))
        assertTrue(text.contains("120"))
        report = Bundle(requireNotNull(report)).apply { putBoolean("network", true) }
        refresh()
        assertFalse(text.contains(waiting))
        report = Bundle(requireNotNull(report)).apply { putBoolean("verified", false) }
        refresh()
        assertTrue(text.contains(preparing))
        assertFalse(text.contains("120"))
    }

    @Test fun lateSheetReadsDoNotOverwriteNewBindingsAndFailedReadsHideOldCounts() {
        val workers = ArrayDeque<Runnable>()
        val main = ArrayDeque<Runnable>()
        var failed = false
        val read = OfflineCommentProgressUi.ProgressRead(Executor { workers.addLast(it) }, Executor { main.addLast(it) }) {
            if (failed) throw SecurityException("offline")
            offlineReport()
        }
        read.request { fail("old binding received progress") }
        workers.removeFirst().run()
        read.cancel()
        failed = true
        var text = ""
        read.request { text = sheet(it) }
        workers.removeFirst().run()
        main.removeFirst().run()
        assertTrue(text.isEmpty())
        main.removeFirst().run()
        assertTrue(text.contains(RuntimeEnvironment.getApplication().getString(R.string.offline_comment_status_read_failed)))
        assertFalse(text.contains("120"))
    }

    @Test fun finishedPartialVideosAreCountedWithoutClaimingFullReadinessOrAConnectionWait() {
        val report = offlineReport()
        val status = report.cacheStatus()
        assertEquals(3, status.ready)
        assertEquals(117, status.finishedPartial)
        assertEquals(0, status.remaining)
        assertEquals(120, status.settled)
        assertEquals(1f, status.progressFraction!!, 0.001f)
        assertFalse(status.showNetworkHint)
        val context = RuntimeEnvironment.getApplication()
        val message = sheet(report)
        assertTrue(message.contains(context.getString(R.string.offline_comment_sheet_counts, 3, 120, 120)))
        assertTrue(message.contains(context.getString(R.string.offline_comment_status_partial, 117)))
        assertFalse(message.contains(context.getString(R.string.offline_comment_sheet_waiting)))
    }

    @Test fun unregisteredDownloadsStaySeparateFromCompletedVideosAndNetworkWork() {
        val report = offlineReport().apply { putInt("queued", 4) }
        val status = report.cacheStatus()
        assertEquals(0, status.remaining)
        assertFalse(status.showNetworkHint)
        val context = RuntimeEnvironment.getApplication()
        assertTrue(sheet(report).contains(context.getString(R.string.offline_comment_status_awaiting_registration, 4)))
        assertFalse(sheet(report).contains(context.getString(R.string.offline_comment_sheet_waiting)))
    }

    @Test fun overlappingPendingLanesCountEachRegisteredVideoOnceAndStillWaitOffline() {
        val report = offlineReport().apply {
            putInt("preparedPartial", 115)
            putInt("pendingSource", 0)
            putInt("pendingTranslation", 2)
            putInt("pendingMedia", 1)
            putInt("translationReady", 118)
            putInt("limited", 5)
        }
        val status = report.cacheStatus()
        assertEquals(2, status.remaining)
        assertEquals(115, status.finishedPartial)
        assertEquals(118, status.translationReady)
        assertEquals(5, status.limited)
        val context = RuntimeEnvironment.getApplication()
        assertTrue(sheet(report).contains(context.getString(R.string.offline_comment_status_remaining, 2)))
        assertTrue(sheet(report).contains(context.getString(R.string.offline_comment_sheet_waiting)))
        report.putBoolean("network", true)
        assertFalse(sheet(report).contains(context.getString(R.string.offline_comment_sheet_waiting)))
    }

    @Test fun legacySnapshotsWithoutFinalCountsDoNotTreatAllPartialFailuresAsFinished() {
        val report = offlineReport().apply { remove("preparedPartial") }
        val status = report.cacheStatus()
        assertNull(status.remaining)
        assertNull(status.finishedPartial)
        assertNull(status.pendingMedia)
        assertEquals(3f / 120f, status.progressFraction!!, 0.001f)
        assertFalse(sheet(report).contains("117"))
        report.putInt("pendingSource", 2)
        assertTrue(report.cacheStatus().showNetworkHint)
        report.putBoolean("readFailed", true)
        assertFalse(report.cacheStatus().showNetworkHint)
        assertFalse(sheet(report).contains("120"))
    }

    @Test fun sqlitePartialAndPausedVideosDoNotCreateAPhantomBacklogOnTheSheet() {
        val report = offlineReport().apply {
            putString("storage", "sqlite-v3")
            putInt("partial", 100)
            putInt("paused", 17)
            putInt("networkBlocked", 0)
        }
        assertEquals(100, report.cacheStatus().finishedPartial)
        assertNull(report.cacheStatus().remaining)
        val context = RuntimeEnvironment.getApplication()
        assertTrue(sheet(report).contains(context.getString(R.string.offline_comment_status_partial, 100)))
        assertFalse(sheet(report).contains(context.getString(R.string.offline_comment_sheet_waiting)))
    }
}
