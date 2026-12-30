package io.github.meiyongai.toki.subtitle.hook

import org.junit.Assert.*
import org.junit.Test

class OfflineCommentWorkPlanTest {
    @Test fun differentVideosRunTogetherAndDuplicateCursorsRunOnce() {
        for (lane in OfflineCommentWorkPlan.Lane.values()) {
            val entered = java.util.concurrent.CountDownLatch(2)
            val keys = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
            val active = java.util.concurrent.atomic.AtomicInteger()
            val peak = java.util.concurrent.atomic.AtomicInteger()
            val workers = OfflineCommentWorkPlan.Workers(lane) { true }
            try {
                workers.runWindow(listOf(job(1), job(2), job(1), job(3), job(4), job(5))) {
                    assertTrue(keys.add(it.key))
                    peak.accumulateAndGet(active.incrementAndGet()) { a, b -> maxOf(a, b) }
                    entered.countDown()
                    assertTrue(entered.await(4, java.util.concurrent.TimeUnit.SECONDS))
                    active.decrementAndGet()
                }
                assertEquals(5, keys.size)
                assertEquals(0, active.get())
                assertTrue(peak.get() in 2..listOf(3, 4, 2)[lane.ordinal])
            } finally { workers.close() }
        }
    }

    @Test fun defaultIsSerialAndOptOutDrainsBeforeNewAdmission() {
        for (lane in OfflineCommentWorkPlan.Lane.values()) {
            val rows = (0..59).map { job(it) }
            val seen = mutableListOf<String>()
            val owner = Thread.currentThread()
            OfflineCommentWorkPlan.Workers(lane).use { workers ->
                workers.runWindow(rows) { assertSame(owner, Thread.currentThread()); seen.add(it.key) }
            }
            assertEquals(rows.map { it.key }, seen)
            val flag = java.util.concurrent.atomic.AtomicBoolean(true)
            val first = java.util.concurrent.CountDownLatch(2)
            val active = java.util.concurrent.atomic.AtomicInteger()
            val after = java.util.concurrent.atomic.AtomicInteger()
            OfflineCommentWorkPlan.Workers(lane, flag::get).use { workers ->
                workers.runWindow(rows) { item ->
                    val count = active.incrementAndGet()
                    if (item in rows.take(4)) {
                        first.countDown()
                        assertTrue(first.await(3, java.util.concurrent.TimeUnit.SECONDS))
                        flag.set(false)
                    } else {
                        assertEquals(1, count)
                        after.incrementAndGet()
                    }
                    active.decrementAndGet()
                }
            }
            assertEquals(56, after.get())
        }
    }

    private fun job(id: Int, first: Boolean = false, source: Boolean = false, translation: Boolean = false,
        retry: Long = 0L, last: Long = 0L) = OfflineCommentWorkPlan.Job("video-%02d".format(id), first, source, translation, retry, last)
    @Test fun everyTurnContainsAtMostFiveVideosAndUnseenVideosPrecedeDeepPages() {
        val rows = (0..59).map { job(it, first = it < 5) }
        val batch = OfflineCommentWorkPlan.batch(rows, OfflineCommentWorkPlan.Lane.SOURCE, 100L)
        assertEquals(5, batch.size); assertTrue(batch.all { !it.firstPage })
        assertEquals((5..9).map { "video-%02d".format(it) }, batch.map { it.key })
    }
    @Test fun untranslatedHeadDoesNotStopSourceWorkOrOtherVideoTranslations() {
        val rows = listOf(job(0, first = true, source = true, retry = 5000L), job(1), job(2, first = true))
        assertEquals(listOf("video-01", "video-02"), OfflineCommentWorkPlan.batch(rows, OfflineCommentWorkPlan.Lane.SOURCE, 100L).map { it.key })
        assertEquals(listOf("video-02"), OfflineCommentWorkPlan.batch(rows, OfflineCommentWorkPlan.Lane.TRANSLATION, 100L).map { it.key })
    }
    @Test fun futureRetriesAlwaysHaveAWakeupInsteadOfSilentlyStoppingAfterThreeAttempts() {
        val retry = OfflineCommentWorkPlan.retryDelay(3)
        assertEquals(60_000L, retry)
        val rows = listOf(job(1, retry = 100L + retry))
        assertTrue(OfflineCommentWorkPlan.batch(rows, OfflineCommentWorkPlan.Lane.SOURCE, 100L).isEmpty())
        assertEquals(retry, OfflineCommentWorkPlan.nextDelay(rows, OfflineCommentWorkPlan.Lane.SOURCE, 100L))
        assertEquals(1, OfflineCommentWorkPlan.batch(rows, OfflineCommentWorkPlan.Lane.SOURCE, 100L + retry).size)
        assertEquals(300_000L, OfflineCommentWorkPlan.retryDelay(100))
    }
    @Test fun lastRunRotatesEqualPriorityVideosAndCompletedWorkHasNoTimer() {
        val rows = (0..9).map { job(it, first = true, last = if (it < 5) 100L else 0L) }
        assertEquals((5..9).map { "video-%02d".format(it) }, OfflineCommentWorkPlan.batch(rows, OfflineCommentWorkPlan.Lane.SOURCE, 200L).map { it.key })
        assertNull(OfflineCommentWorkPlan.nextDelay(listOf(job(1, true, true, true)), OfflineCommentWorkPlan.Lane.TRANSLATION, 0L))
    }
    @Test fun completionCallbacksBeforeVerificationAreRetainedAndDrainedInFiveVideoBatches() {
        val ingress = OfflineCommentIngress<Int>()
        repeat(60) { ingress.offer("video-$it", it) }
        assertTrue(ingress.take(false).isEmpty()); assertEquals(60, ingress.size())
        ingress.offer("video-0", 1000); assertEquals(60, ingress.size())
        val values = mutableListOf<Int>()
        while (ingress.size() > 0) { val batch = ingress.take(true); assertTrue(batch.size <= 5); values += batch }
        assertEquals(60, values.size); assertTrue(1000 in values); assertFalse(0 in values)
    }

    @Test fun aSlowFirstItemDoesNotBlockTheSixthOrDuplicateAnyOfSixtyFiveCursors() {
        for (lane in OfflineCommentWorkPlan.Lane.values()) {
            val sixth = java.util.concurrent.CountDownLatch(1)
            val calls = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
            val rows = (0..64).map { job(it) }
            val workers = OfflineCommentWorkPlan.Workers(lane) { true }
            try {
                workers.runWindow(rows + rows.reversed()) { item ->
                    assertTrue(calls.add(item.key))
                    if (item == rows[0]) assertTrue(sixth.await(3, java.util.concurrent.TimeUnit.SECONDS))
                    if (item == rows[5]) sixth.countDown()
                }
                assertEquals(65, calls.size)
            } finally { workers.close() }
        }
    }

    @Test fun failureDrainsAdmittedWorkBeforeTheNextTurn() {
        val workers = OfflineCommentWorkPlan.Workers(OfflineCommentWorkPlan.Lane.SOURCE)
        val active = java.util.concurrent.atomic.AtomicInteger()
        try {
            assertThrows(java.util.concurrent.ExecutionException::class.java) {
                workers.runWindow((0..9).map { job(it) }) {
                    if (it == job(0)) error("fixture failure")
                    active.incrementAndGet()
                    try { Thread.sleep(20) } finally { active.decrementAndGet() }
                }
            }
            assertEquals(0, active.get())
        } finally { workers.close() }
    }

    @Test fun pendingFirstPageDoesNotBlockAnotherVideosNextPage() {
        for (lane in OfflineCommentWorkPlan.Lane.entries) {
            val second = java.util.concurrent.CountDownLatch(1)
            val rows = (0 until 65).map { job(it) }
            val active = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
            val seen = java.util.concurrent.ConcurrentHashMap<String, Int>()
            OfflineCommentWorkPlan.Workers(lane) { true }.use { workers ->
                workers.runWindow(rows + rows, 4) { item ->
                    assertTrue(active.add(item.key))
                    val count = seen.merge(item.key, 1, Int::plus)!!
                    if (item == rows.first()) {
                        assertTrue(second.await(4, java.util.concurrent.TimeUnit.SECONDS))
                    } else if (count == 2) second.countDown()
                    assertTrue(active.remove(item.key))
                    item != rows.first() && count < 3
                }
            }
            assertEquals(65, seen.size)
            assertEquals(1, seen[rows.first().key])
            assertTrue(rows.drop(1).all { seen[it.key] == 3 })
            assertTrue(active.isEmpty())
        }
    }

    @Test fun serialAndRevokedWindowsDoNotRunExtraTurns() {
        val rows = (0 until 65).map { job(it) }
        for (start in listOf(false, true)) {
            val enabled = java.util.concurrent.atomic.AtomicBoolean(start)
            val once = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
            OfflineCommentWorkPlan.Workers(OfflineCommentWorkPlan.Lane.SOURCE, enabled::get).use { workers ->
                workers.runWindow(rows, 4) {
                    enabled.set(false)
                    assertTrue(once.add(it.key))
                    true
                }
            }
            assertEquals(65, once.size)
        }
    }

    @Test fun turnLimitAndBackoffApplyIndependently() {
        val seen = java.util.concurrent.ConcurrentHashMap<String, Int>()
        val rows = listOf(job(1), job(2))
        OfflineCommentWorkPlan.Workers(OfflineCommentWorkPlan.Lane.MEDIA) { true }.use { workers ->
            workers.runWindow(rows, 4) {
                seen.merge(it.key, 1, Int::plus)
                it == rows.first()
            }
        }
        assertEquals(4, seen[rows.first().key])
        assertEquals(1, seen[rows.last().key])
    }
}
