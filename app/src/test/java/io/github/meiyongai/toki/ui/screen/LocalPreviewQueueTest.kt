package io.github.meiyongai.toki.subtitle.ui.screen

import io.github.meiyongai.toki.subtitle.R
import io.github.meiyongai.toki.subtitle.provider.ManualHostAdaptation
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class LocalPreviewQueueTest {
    private val app = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queue = LocalPreviewQueue(app)
    private val host = ManualHostAdaptation.packages.first()

    @After fun close() { app.cancel() }

    @Test fun closingTheDialogDuringProbeDoesNotDropWorkAndADuplicateDoesNotRestartIt() = runBlocking {
        val proceed = CompletableDeferred<Boolean>()
        val scans = AtomicInteger()
        val job = queue.submit(host, "one", { proceed.await() }) { progress ->
            scans.incrementAndGet()
            progress(47)
            assertEquals(47, queue.updates.value[host]?.progress)
        }
        assertSame(job, queue.submit(host, "one", { true }) { scans.incrementAndGet() })
        assertEquals("one", queue.updates.value[host]?.request)
        proceed.complete(true)
        withTimeout(5_000) { job.join() }
        assertEquals(1, scans.get())
        assertFalse(job.isCancelled)
        assertTrue(queue.updates.value.isEmpty())
    }

    @Test fun respondingHostsNeverStartAnAutomaticLocalScan() = runBlocking {
        val scans = AtomicInteger()
        queue.submit(host, "live", { false }) { scans.incrementAndGet() }.join()
        assertEquals(0, scans.get())
        assertTrue(queue.updates.value.isEmpty())
        assertFalse(shouldOfferLocalCheck(R.string.host_receipt_scanning))
        assertFalse(shouldOfferLocalCheck(R.string.host_receipt_ready))
        assertFalse(shouldOfferLocalCheck(null))
        assertTrue(shouldOfferLocalCheck(R.string.host_scan_direct_wait))
        assertTrue(shouldOfferLocalCheck(R.string.host_scan_no_response))
        assertTrue(shouldOfferLocalCheck(R.string.host_scan_sync_pending))
    }

    @Test fun staleScanCannotOverwriteNewProgressOrRunConcurrently() = runBlocking {
        val entered = CountDownLatch(1)
        val resume = CountDownLatch(1)
        val events = java.util.concurrent.CopyOnWriteArrayList<String>()
        val old = queue.submit(host, "old", { true }) { progress ->
            progress(21)
            entered.countDown()
            resume.await(5, TimeUnit.SECONDS)
            events.add("old finished")
            progress(82)
            events.add("stale write")
        }
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val next = queue.submit(host, "next", { true }) { progress ->
                events.add("new started")
                progress(30)
                assertEquals("next", queue.updates.value[host]?.request)
            }
            assertEquals("next", queue.updates.value[host]?.request)
            resume.countDown()
            withTimeout(5_000) { old.join(); next.join() }
            assertTrue(old.isCancelled)
            assertFalse(next.isCancelled)
            assertEquals(listOf("old finished", "new started"), events.toList())
            assertTrue(queue.updates.value.isEmpty())
        } finally { resume.countDown() }
    }

    @Test fun failureIsScopedToItsRequestAndRetryIsExplicit() = runBlocking {
        queue.submit(host, "failed", { true }) { throw UnsatisfiedLinkError() }.join()
        assertEquals(LocalPreviewQueue.Status("failed", failed = true), queue.updates.value[host])
        val other = ManualHostAdaptation.packages.last()
        queue.submit(other, "other", { false }) {}.join()
        assertTrue(queue.updates.value.getValue(host).failed)
        queue.submit(host, "failed", { true }) { it(99) }.join()
        assertTrue(queue.updates.value.isEmpty())
    }
}
