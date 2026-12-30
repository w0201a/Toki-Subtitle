package io.github.meiyongai.toki.subtitle.hook

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class OfflineVideoDispatchTest {
    @Test fun onlyManualBackgroundDownloadsWithoutAggregateCallbacks() {
        for (reason in listOf("CLICK_DOWNLOAD", "USER_RESUME", "CLICK_CONTINUE")) {
            assertTrue(OfflineVideoDispatch.eligible(reason, false, true, true))
            assertFalse(OfflineVideoDispatch.eligible(reason, true, true, true))
            assertFalse(OfflineVideoDispatch.eligible(reason, false, false, true))
            assertFalse(OfflineVideoDispatch.eligible(reason, false, true, false))
        }
        for (reason in listOf(null, "SYSTEM_RESUME", "DEFAULT_ENABLE", "OTHER"))
            assertFalse(OfflineVideoDispatch.eligible(reason, false, true, true))
    }

    @Test fun uncertainOrSharedModelsNeverSplit() {
        val items = List(8) { Any() }
        assertNull(OfflineVideoDispatch.split(items.take(3)) { it })
        assertNull(OfflineVideoDispatch.split(items + items) { it })
        assertNull(OfflineVideoDispatch.split(items) { items.first() })
        assertNull(OfflineVideoDispatch.split(items) { null })
        assertNull(OfflineVideoDispatch.split(items + listOf(null)) { it })
    }

    @Test fun sixtyFiveExactlyOnceWithBoundedReentryAndCallerOwnership() {
        val dispatcher = OfflineVideoDispatch.Dispatcher()
        val callerThread = Thread.currentThread()
        val items = List(65) { Any() }
        val submitted = java.util.concurrent.ConcurrentHashMap.newKeySet<Any>()
        val entered = CountDownLatch(2)
        fun record(part: List<Any>) {
            entered.countDown()
            assertTrue(entered.await(3, TimeUnit.SECONDS))
            part.forEach { assertTrue(submitted.add(it)) }
        }
        try {
            assertTrue(dispatcher.submit(items, { it }, {
                assertSame(callerThread, Thread.currentThread())
                record(it)
            }, {
                assertNotSame(callerThread, Thread.currentThread())
                assertFalse(dispatcher.submit(it, { it }, { fail() }, { fail() }, { fail() }))
                record(it)
            }, { fail("helper failed") }))
            assertEquals(items.toSet(), submitted)
        } finally { dispatcher.close() }
        assertFalse(dispatcher.submit(items, { it }, { fail() }, { fail() }, { fail() }))
    }

    @Test fun noReplayAfterPartialSubmission() {
        val dispatcher = OfflineVideoDispatch.Dispatcher()
        val failures = AtomicInteger()
        val calls = AtomicInteger()
        try {
            assertTrue(dispatcher.submit(List(12) { Any() }, { it }, { calls.incrementAndGet() },
                { calls.incrementAndGet(); error("partial") }, { failures.incrementAndGet() }))
            assertEquals(1, failures.get())
            assertEquals(2, calls.get())
        } finally { dispatcher.close() }
    }

    @Test fun differentEntriesSharingModelsStayOnOneSideInOrder() {
        val items = List(65) { Any() }
        val shared = Any()
        val pair = OfflineVideoDispatch.split(items) {
            if (it === items[7] || it === items[64]) shared else it
        }!!
        val parts = pair.toList()
        assertTrue(parts.all { it.isNotEmpty() })
        assertEquals(65, parts.flatten().size)
        assertEquals(items.toSet(), parts.flatten().toSet())
        assertTrue(parts.single { items[7] in it }.let { it.indexOf(items[64]) > it.indexOf(items[7]) })
        parts.forEach { part -> assertEquals(items.filter { it in part }, part) }
        assertNull(OfflineVideoDispatch.split(items + items.first()) { it })
        assertNull(OfflineVideoDispatch.split(items) { if (it === items.last()) null else it })
    }
}
