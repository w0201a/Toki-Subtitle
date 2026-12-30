package io.github.meiyongai.toki.subtitle.hook

import org.junit.Assert.*
import org.junit.Test

class CommentResponseTranslationQueueTest {
    @Test fun parallelRowsStayBoundWhenResultsReverseAndOneIsCancelled() {
        val clock = Clock()
        val requests = mutableListOf<(String?) -> Unit>()
        val applied = mutableListOf<Int>()
        val queue = CommentResponseTranslationQueue<Int>({ _, done ->
            requests += done
            AutoCloseable { }
        }, clock::post, clock::remove, { value, _, _ -> applied += value }, parallelism = 3, allowParallel = { true })
        repeat(5) { queue.offer("item$it", it, "text $it") { true } }
        clock.advance(149)
        assertEquals(1, requests.size)
        clock.advance(151)
        assertEquals(3, requests.size)
        queue.offer("item2", 22, "text 2") { true }
        queue.resolved("item1", "原生")
        requests[2]("第三")
        requests[1]("迟到")
        requests[0]("第一")
        clock.advance()
        assertEquals(listOf(22, 0), applied)
        clock.advance(300)
        assertEquals(5, requests.size)
        queue.cancel()
        requests[3]("旧页")
        clock.advance()
        assertEquals(listOf(22, 0), applied)
        assertEquals(0, queue.queued)
        queue.close()
    }
    @Test fun liveOptInAndOptOutRespectPendingAndInFlightRows() {
        val clock = Clock()
        var enabled = false
        val requests = mutableListOf<(String?) -> Unit>()
        val queue = CommentResponseTranslationQueue<Int>({ _, done ->
            requests += done
            AutoCloseable { }
        }, clock::post, clock::remove, { _, _, _ -> }, parallelism = 3, allowParallel = { enabled })
        repeat(6) { queue.offer("key$it", it, "text $it") { true } }
        clock.advance(600)
        assertEquals(1, requests.size)
        enabled = true
        requests[0]("zero")
        clock.advance(500)
        assertEquals(4, requests.size)
        enabled = false
        requests[1]("one"); requests[2]("two")
        clock.advance(500)
        assertEquals(4, requests.size)
        requests[3]("three")
        clock.advance(500)
        assertEquals(5, requests.size)
        queue.close()
    }

    private class Clock {
        private var time = 0L
        private val tasks = mutableMapOf<Runnable, Long>()
        fun post(task: Runnable, delay: Long) { tasks[task] = time + delay }
        fun remove(task: Runnable) { tasks.remove(task) }
        fun advance(delta: Long = 0) {
            val end = time + delta
            var count = 0
            while (true) {
                val next = tasks.minByOrNull { it.value } ?: break
                if (next.value > end) break
                check(++count < 10000); time = next.value; tasks.remove(next.key); next.key.run()
            }
            time = end
        }
    }
    @Test fun recycledInFlightModelDoesNotMakeTheNextBindingWaitForTheNetworkTimeout() {
        val clock = Clock()
        val requests = mutableListOf<String>()
        val done = mutableListOf<(String?) -> Unit>()
        val applied = mutableListOf<Int>()
        val queue = CommentResponseTranslationQueue<Int>({ source, callback ->
            requests += source
            done += callback
            AutoCloseable { }
        }, clock::post, clock::remove, { row, _, _ -> applied += row })
        var current = true
        queue.offer("old", 1, "old") { current }
        clock.advance()
        current = false
        queue.offer("new", 2, "new") { true }
        clock.advance(200)
        assertEquals(listOf("old", "new"), requests)
        done[0]("过期")
        done[1]("新译文")
        clock.advance()
        assertEquals(listOf(2), applied)
        queue.close()
    }

    @Test fun rebindingDuringTheInterRequestDelayCannotBypassRateLimiting() {
        val clock = Clock()
        val requests = mutableListOf<String>()
        val queue = CommentResponseTranslationQueue<Int>({ text, done ->
            requests += text
            done("译文")
            AutoCloseable { }
        }, clock::post, clock::remove, { _, _, _ -> })
        queue.offer("first", 1, "first") { true }
        clock.advance()
        repeat(10) { queue.offer("next", 2, "next") { true } }
        clock.advance(149)
        assertEquals(listOf("first"), requests)
        clock.advance(1)
        assertEquals(listOf("first", "next"), requests)
        queue.close()
    }

    @Test fun visibleToggleSurvivesBackgroundResultsEvictingOlderCompletedRows() {
        val queue = CommentResponseTranslationQueue<String>(
            { _, _ -> error("unexpected request") }, { _, _ -> }, { _ -> }, { _, _, _ -> },
            capacity = 2, visibleKeys = { listOf("bound") })
        queue.resolved("bound", "已完成")
        queue.resolved("old", "旧")
        queue.resolved("new", "新")
        assertEquals("已完成", queue.completedTranslation("bound"))
        assertEquals("新", queue.completedTranslation("new"))
        assertNull(queue.completedTranslation("old"))
    }

    @Test fun capacityPressureEvictsOnlyWaitingBackgroundWorkForAVisibleRow() {
        val clock = Clock()
        val requests = mutableListOf<String>()
        val visible = linkedSetOf("visible")
        val queue = CommentResponseTranslationQueue<String>({ source, done ->
            requests += source
            done(source)
            AutoCloseable { }
        }, clock::post, clock::remove, { _, _, _ -> }, capacity = 2, visibleKeys = { visible })
        for (key in listOf("first", "background", "visible")) assertTrue(queue.offer(key, key, key) { true })
        assertFalse(queue.offer("another", "another", "another") { true })
        clock.advance(1000)
        assertEquals(listOf("visible", "first"), requests)
        queue.close()
    }

    @Test fun invalidatedBacklogYieldsBetweenBatchesAndCannotStarveNewBindings() {
        val clock = Clock()
        val requests = mutableListOf<String>()
        var valid = true
        val queue = CommentResponseTranslationQueue<Int>({ source, done ->
            requests += source
            done(source)
            AutoCloseable { }
        }, clock::post, clock::remove, { _, _, _ -> }, visibleKeys = { listOf("live") })
        repeat(500) { queue.offer("row$it", it, "source$it") { valid } }
        valid = false
        clock.advance()
        assertTrue(queue.queued in 1..499)
        queue.offer("live", 501, "new") { true }
        clock.advance(16)
        assertEquals(listOf("new"), requests)
        clock.advance(2000)
        assertEquals(0, queue.queued)
        queue.close()
    }

    @Test fun everyLoadedRowAndReplyIsTranslatedWithoutAnyViewBinding() {
        val clock = Clock(); val requests = mutableListOf<String>(); val results = mutableMapOf<Int, String>()
        val queue = CommentResponseTranslationQueue<Int>({ text, done -> requests += text; done("译文 $text"); AutoCloseable { } },
            clock::post, clock::remove, { row, text, _ -> results[row] = text })
        repeat(75) { assertTrue(queue.offer("row$it", it, "source$it") { true }) }
        clock.advance(20_000)
        assertEquals(75, requests.size); assertEquals(75, results.size)
        assertEquals("译文 source74", results[74]); assertEquals(0, queue.queued)
        queue.close()
    }
    @Test fun accountOrSettingChangeRejectsLateResultsAndDoesNotStartPendingRows() {
        val clock = Clock(); var allowed = true; var done: ((String?) -> Unit)? = null
        val results = mutableListOf<String>(); var requests = 0
        val queue = CommentResponseTranslationQueue<Int>({ _, complete -> requests++; done = complete; AutoCloseable { } },
            clock::post, clock::remove, { _, text, _ -> results += text })
        queue.offer("first", 1, "source") { allowed }; queue.offer("second", 2, "next") { allowed }
        clock.advance(); assertEquals(1, requests)
        allowed = false; done!!("old account")
        clock.advance(1000)
        assertTrue(results.isEmpty()); assertEquals(1, requests)
        assertEquals(0, queue.queued)
        queue.close()
    }
    @Test fun duplicateResponseRowsShareWorkAndQueueIsBounded() {
        val clock = Clock(); var requests = 0
        val queue = CommentResponseTranslationQueue<Int>({ _, _ -> requests++; AutoCloseable { } },
            clock::post, clock::remove, { _, _, _ -> }, capacity = 2)
        assertTrue(queue.offer("one", 1, "one") { true })
        assertTrue(queue.offer("one", 1, "one") { true })
        assertTrue(queue.offer("two", 2, "two") { true })
        assertFalse(queue.offer("three", 3, "three") { true })
        clock.advance(); assertEquals(1, requests)
        queue.cancel(); assertEquals(0, queue.queued)
    }

    @Test fun completedSegmentsAreAppliedBeforeTheWholeCommentFinishes() {
        val clock = Clock()
        val requests = mutableListOf<Pair<String, (String?) -> Unit>>()
        val applied = mutableListOf<Triple<Int, String, Boolean>>()
        val queue = CommentResponseTranslationQueue<Int>({ text, done ->
            requests += text to done
            AutoCloseable { }
        }, clock::post, clock::remove, { row, text, complete -> applied += Triple(row, text, complete) })
        val source = "A".repeat(750)
        assertTrue(queue.offer("row", 1, source) { true })
        clock.advance()
        assertEquals(1, requests.size)
        requests[0].second("第一段译文")
        clock.advance(100)
        assertEquals(2, requests.size)
        assertEquals(1, applied.size)
        assertFalse(applied.single().third)
        assertTrue(applied.single().second.startsWith("第一段译文"))
        requests[1].second("第二段译文")
        clock.advance(100)
        assertEquals(2, applied.size)
        assertTrue(applied.last().third)
        assertEquals("第一段译文\n第二段译文", applied.last().second)
        queue.close()
    }

    @Test fun recycledRowDoesNotBlockTheNextLiveCommentOrCacheALateAnswer() {
        val clock = Clock()
        val requests = mutableListOf<(String?) -> Unit>()
        val applied = mutableListOf<Pair<Int, String>>()
        val queue = CommentResponseTranslationQueue<Int>({ _, done -> requests += done; AutoCloseable { } },
            clock::post, clock::remove, { row, result, _ -> applied += row to result })
        var bound = true
        queue.offer("old", 1, "first") { bound }
        queue.offer("next", 2, "second") { true }
        clock.advance()
        bound = false
        requests[0]("过期")
        clock.advance(150)
        assertEquals(2, requests.size)
        requests[1]("有效")
        clock.advance()
        assertEquals(listOf(2 to "有效"), applied)
        queue.offer("old", 3, "first") { true }
        clock.advance(149)
        assertEquals(2, requests.size)
        clock.advance(1)
        assertEquals(3, requests.size)
        queue.cancel()
        requests[2]("取消")
        clock.advance(10_000)
        assertEquals(listOf(2 to "有效"), applied)
        assertEquals(0, queue.queued)
        queue.close()
    }

    @Test fun replacementModelGetsPartialAndFinalTextWithoutRetranslatingOrReplayingToSameModel() {
        val clock = Clock()
        val requests = mutableListOf<(String?) -> Unit>()
        val applied = mutableListOf<Triple<Int, String, Boolean>>()
        val queue = CommentResponseTranslationQueue<Int>({ _, done -> requests += done; AutoCloseable { } },
            clock::post, clock::remove, { row, result, complete -> applied += Triple(row, result, complete) })
        val source = "B".repeat(750)
        var bound = true
        queue.offer("row", 1, source) { bound }
        clock.advance()
        requests[0]("前段")
        clock.advance(100)
        val preview = applied.single().second
        assertTrue(queue.isPreview("row", preview))
        assertFalse(queue.isPreview("other", preview))
        assertFalse(queue.isPreview("row", "原生译文"))
        bound = false
        queue.offer("row", 2, source) { true }
        queue.offer("row", 2, source) { true }
        assertEquals(2, applied.size)
        assertEquals(Triple(2, applied[0].second, false), applied[1])
        requests[1]("后段")
        clock.advance()
        val result = "前段\n后段"
        assertEquals(Triple(2, result, true), applied.last())
        assertFalse(queue.isPreview("row", result))
        assertTrue(queue.isPreview("row", preview))
        queue.offer("row", 3, source) { true }
        assertEquals(Triple(3, result, true), applied.last())
        assertEquals(4, applied.size)
        assertEquals(2, requests.size)
        assertEquals(0, queue.queued)
        queue.close()
        assertFalse(queue.isPreview("row", preview))
    }

    @Test fun aFailedSegmentCanBeRetriedEvenWhenHostCopiedThePreview() {
        val clock = Clock()
        val requests = mutableListOf<(String?) -> Unit>()
        val applied = mutableListOf<Pair<String, Boolean>>()
        val queue = CommentResponseTranslationQueue<Int>({ _, done -> requests += done; AutoCloseable { } },
            clock::post, clock::remove, { _, result, complete -> applied += result to complete })
        val source = "A".repeat(750)
        queue.offer("row", 1, source) { true }
        clock.advance()
        requests[0]("首段")
        clock.advance(100)
        requests[1](null)
        clock.advance(500)
        val preview = applied.single()
        assertFalse(preview.second)
        assertTrue(queue.isPreview("row", preview.first))
        assertEquals(0, queue.queued)
        queue.offer("row", 2, source) { true }
        clock.advance()
        assertEquals(3, requests.size)
        queue.close()
    }

    @Test fun unchangedTranslationIsFinalOnBothFirstResponseAndCacheHit() {
        val clock = Clock()
        val applied = mutableListOf<Triple<Int, String, Boolean>>()
        val queue = CommentResponseTranslationQueue<Int>({ text, done -> done(text); AutoCloseable { } },
            clock::post, clock::remove, { row, result, complete -> applied += Triple(row, result, complete) })
        queue.offer("row", 1, "unchanged") { true }
        clock.advance()
        queue.offer("row", 2, "unchanged") { true }
        assertEquals(listOf(Triple(1, "unchanged", true), Triple(2, "unchanged", true)), applied)
        queue.close()
    }
}
