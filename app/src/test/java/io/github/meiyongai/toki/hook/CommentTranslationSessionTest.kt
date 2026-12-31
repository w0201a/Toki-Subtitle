package io.github.meiyongai.toki.subtitle.hook

import org.junit.Assert.*
import org.junit.Test

class CommentTranslationSessionTest {
    private class Model(val id: String, var source: String = id, val video: String = "clip",
        var existing: String? = null, val children: List<Model> = emptyList())
    private class Cell(var model: Model, var video: String = "clip") {
        var text = model.source
        var marked: String? = null
        var seeTranslation = false
        var bodyReady = true
        var attempts = 0
    }
    private class Fixture : CommentTranslationSession.Host {
        var setting: Boolean? = true
        var available = true
        var ready = true
        var reads = 0
        var scope = CommentTranslationSession.Scope("a".repeat(64), "zh", 1)
        val requests = mutableListOf<String>()
        val callbacks = mutableListOf<(String?) -> Unit>()
        val saved = mutableListOf<String>()
        private val jobs = linkedMapOf<Runnable, Long>()
        private var now = 0L
        val session = CommentTranslationSession(this, { source, done ->
            requests += source
            callbacks += done
            AutoCloseable { }
        }, { action, delay -> jobs[action] = now + delay }, { jobs.remove(it) }, allowParallel = { true })
        fun advance(delta: Long = 0) {
            val end = now + delta
            var budget = 10000
            while (true) {
                val job = jobs.minByOrNull { it.value } ?: break
                if (job.value > end) break
                check(--budget > 0)
                now = job.value
                jobs.remove(job.key)
                job.key.run()
            }
            now = end
        }
        fun answer(text: String) { callbacks.last()(text); advance(150) }
        override fun enabled() = setting
        var scopeReads = 0
        override fun scope() = scope.takeIf { scopeReads++; available }
        override fun model(cell: Any) = (cell as Cell).model.takeIf { ready }
        override fun video(cell: Any) = (cell as Cell).video
        override fun read(model: Any) = (model as Model).let {
            reads++
            CommentTranslationSession.Content(it.id, it.video, it.source)
        }
        override fun existing(model: Any, target: String) = (model as Model).existing
        override fun showing(cell: Any, text: String) = (cell as Cell).text == text
        override fun markTranslated(cell: Any, text: String?) {
            cell as Cell
            if (text != null) assertEquals(cell.text, text)
            cell.seeTranslation = false
            cell.marked = text
        }
        override fun markOriginal(cell: Any, source: String) {
            cell as Cell
            assertEquals(source, cell.text)
            assertNull(cell.marked)
            cell.seeTranslation = true
        }
        override fun showSource(cell: Any, model: Any, previous: String, source: String): Boolean {
            assertEquals((model as Model).source, source)
            return render(cell, model, previous, null)
        }
        override fun bodyReady(cell: Any): Boolean {
            cell as Cell
            cell.attempts++
            return cell.bodyReady
        }
        override fun replies(model: Any) = (model as Model).children
        override fun render(cell: Any, model: Any, previous: String?, text: String?): Boolean {
            cell as Cell
            assertSame(model, cell.model)
            if (!cell.bodyReady) return false
            if (previous != null && cell.text != previous) return false
            cell.text = text ?: cell.model.source
            return true
        }
        override fun save(model: Any, row: CommentTranslationSession.Content, target: String, text: String) {
            saved += text
        }
        override fun failed(error: Throwable) { throw AssertionError(error) }
    }

    @Test fun originalInNativeTranslationSlotDoesNotSuppressAutomaticTranslation() = with(Fixture()) {
        val model = Model("c", "hello world", existing = "hello world")
        val cell = Cell(model)
        session.response(listOf(model))
        session.bind(cell)
        advance()
        assertEquals(listOf("hello world"), requests)
        answer("你好世界")
        assertEquals("你好世界", cell.text)
        assertEquals(cell.text, cell.marked)
        session.bind(cell)
        advance()
        assertEquals(1, requests.size)
        assertEquals("你好世界", cell.marked)
    }

    @Test fun copiedOriginalCannotCancelPendingVisibleRetryOrOverwriteCompletedTranslation() = with(Fixture()) {
        val cell = Cell(Model("reply", "thanks"))
        session.bind(cell)
        advance()
        callbacks.single()(null)
        advance(200)
        session.response(listOf(Model("reply", "thanks", existing = "thanks")))
        advance(1300)
        assertEquals(listOf("thanks", "thanks"), requests)
        answer("谢谢")
        assertEquals("谢谢", cell.marked)
        val replacement = Cell(Model("reply", "thanks", existing = "thanks"))
        session.bind(replacement)
        advance()
        assertEquals("谢谢", replacement.text)
        assertEquals(2, requests.size)
        session.toggle(replacement, true)
        advance()
        assertEquals("thanks", replacement.text)
        session.bind(replacement)
        advance(7000)
        assertEquals("thanks", replacement.text)
        assertNull(replacement.marked)
        assertEquals(2, requests.size)
    }

    @Test fun genuineUnchangedResultIsNotRepeatedOnEveryPayload() = with(Fixture()) {
        val cell = Cell(Model("name", "abc", existing = "abc"))
        session.bind(cell)
        advance()
        assertEquals(listOf("abc"), requests)
        answer("abc")
        repeat(3) { session.bind(cell); advance(5000) }
        assertEquals(1, requests.size)
        assertNull(cell.marked)
        cell.model.existing = "真实译文"
        session.bind(cell)
        advance()
        assertEquals("真实译文", cell.marked)
    }

    @Test fun missingVisibleTranslationRetriesWithoutScrollingAndYieldsToNextRow() = with(Fixture()) {
        val first = Cell(Model("first"))
        val reply = Cell(Model("reply", video = ""))
        session.bind(first)
        advance()
        session.bind(reply)
        advance()
        callbacks.first()(null)
        advance(150)
        assertEquals(listOf("first", "reply"), requests)
        answer("回复")
        advance(1199)
        assertEquals(2, requests.size)
        advance(1)
        assertEquals(listOf("first", "reply", "first"), requests)
        answer("第一条")
        assertEquals("第一条", first.marked)
        assertEquals("回复", reply.marked)
        assertEquals(listOf("回复", "第一条"), saved)
    }

    @Test fun visibleFailureRetriesOnlyMissingSegmentAndOnlyTwice() = with(Fixture()) {
        val first = Cell(Model("part", source = "a".repeat(750)))
        session.bind(first)
        advance()
        answer("第一段")
        val missing = requests.last()
        callbacks.last()(null)
        advance(1500)
        assertEquals(3, requests.size)
        assertEquals(missing, requests.last())
        callbacks.last()(null)
        advance(5000)
        assertEquals(listOf(missing, missing, missing), requests.drop(1))
        answer("第二段")
        assertEquals("第一段\n第二段", first.marked)
        assertEquals(listOf(first.marked), saved)
        advance(30000)
        assertEquals(4, requests.size)
    }

    @Test fun failedVisibleRequestExpiresAfterTwoRetriesEvenWithPayloadRefreshes() = with(Fixture()) {
        val cell = Cell(Model("first"))
        session.bind(cell)
        advance()
        repeat(3) { i ->
            callbacks.last()(null)
            advance()
            if (i < 2) {
                session.bind(cell)
                advance(if (i == 0) 1500 else 5000)
            }
        }
        advance(60000)
        assertEquals(3, requests.size)
        assertEquals("first", cell.text)
        assertNull(cell.marked)
        assertTrue(saved.isEmpty())
    }

    @Test fun delayedRetryCannotOverrideConsentIdentityNativeResultOrOriginalChoice() {
        repeat(9) { change -> with(Fixture()) {
            val cell = Cell(Model("first"))
            session.bind(cell)
            advance()
            callbacks.first()(null)
            advance(50)
            when (change) {
                0 -> session.unbind(cell)
                1 -> setting = false
                2 -> scope = scope.copy(target = "ja")
                3 -> scope = scope.copy(playback = 2)
                4 -> session.chooseOriginal("first", true)
                5 -> { cell.model.existing = "原生结果"; session.bind(cell) }
                6 -> session.close()
                7 -> cell.model = Model("reused")
                8 -> scope = scope.copy(account = "b".repeat(64))
            }
            advance(30000)
            assertEquals(1, requests.size)
            assertTrue(saved.isEmpty())
            assertEquals(if (change == 5) "原生结果" else "first", cell.text)
        } }
    }

    @Test fun lateCommentBodyRepaintsFromCacheAfterOriginalRetryWindow() = with(Fixture()) {
        val cell = Cell(Model("late"))
        cell.bodyReady = false
        session.bind(cell)
        advance()
        answer("补译")
        advance(7000)
        cell.bodyReady = true
        advance(8000)
        assertEquals("补译", cell.marked)
        assertEquals(1, requests.size)
    }

    @Test fun rowActionUsesCompletedResultAcrossReplyRecycleWithoutNewRequests() = with(Fixture()) {
        val first = Cell(Model("main"))
        val reply = Cell(Model("reply", video = ""))
        session.bind(first)
        advance()
        answer("甲")
        session.bind(reply)
        advance()
        answer("乙")
        session.toggle(first, true)
        session.toggle(reply, true)
        assertTrue(first.seeTranslation && reply.seeTranslation)
        assertEquals(listOf("main", "reply"), listOf(first.text, reply.text))
        session.unbind(reply)
        assertFalse(reply.seeTranslation)
        val replacement = Cell(Model("reply")).apply { text = "乙" }
        session.bind(replacement)
        advance()
        assertEquals("reply", replacement.text)
        assertTrue(replacement.seeTranslation)
        session.toggle(replacement, false)
        advance()
        assertFalse(replacement.seeTranslation)
        assertEquals("乙", replacement.marked)
        assertEquals("main", first.text)
        assertTrue(first.seeTranslation)
        assertEquals(listOf("main", "reply"), requests)
        assertEquals(listOf("甲", "乙"), saved)
        session.close()
        assertFalse(first.seeTranslation)
    }

    @Test fun originalChoiceTracksChangedNativeTranslationAcrossRebinds() {
        for (visible in listOf("旧译", "新译", "reply")) with(Fixture()) {
            val initial = Cell(Model("reply", existing = "旧译"))
            session.bind(initial)
            advance()
            session.toggle(initial, true)
            session.unbind(initial)
            val row = Cell(Model("reply", existing = "新译")).apply { text = visible }
            session.bind(row)
            advance()
            assertEquals("reply", row.text)
            assertTrue(row.seeTranslation)
            session.unbind(row)
            // The next holder no longer carries the native translation.
            val replacement = Cell(Model("reply"))
            session.bind(replacement)
            advance()
            assertTrue(replacement.seeTranslation)
            session.toggle(replacement, false)
            advance()
            assertEquals("新译", replacement.text)
            assertEquals("新译", replacement.marked)
            assertTrue(requests.isEmpty() && saved.isEmpty())
            session.close()
        }
    }

    @Test fun originalChoiceRechecksDelayedNativeTextAndPreservesUnknownEdits() {
        for (visible in listOf("新译", "无关编辑")) with(Fixture()) {
            val initial = Cell(Model("reply", existing = "旧译"))
            session.bind(initial)
            advance()
            session.toggle(initial, true)
            session.unbind(initial)
            val row = Cell(Model("reply")).apply { bodyReady = false; text = "" }
            session.bind(row)
            advance()
            row.model.existing = "新译"
            row.text = visible
            row.bodyReady = true
            advance(5000)
            assertEquals(if (visible == "新译") "reply" else visible, row.text)
            assertEquals(visible == "新译", row.seeTranslation)
            assertNull(row.marked)
            assertTrue(requests.isEmpty() && saved.isEmpty())
            session.close()
        }
    }

    @Test fun originalChoiceSurvivesDelayedReplyBodyAndNeverWritesToAnotherBinding() {
        repeat(5) { change -> with(Fixture()) {
            val initial = Cell(Model("reply", existing = "完成"))
            session.bind(initial)
            advance()
            session.toggle(initial, true)
            session.unbind(initial)
            val row = Cell(Model("reply")).apply { bodyReady = false; text = "" }
            session.bind(row)
            advance()
            assertFalse(row.seeTranslation)
            row.text = "完成"
            row.bodyReady = true
            when (change) {
                1 -> row.model = Model("another")
                2 -> session.unbind(row)
                3 -> setting = false
                4 -> scope = scope.copy(target = "ja")
            }
            advance(5000)
            assertEquals(if (change == 0) "reply" else "完成", row.text)
            assertEquals(change == 0, row.seeTranslation)
            assertNull(row.marked)
            assertTrue(requests.isEmpty() && saved.isEmpty())
        } }
    }

    @Test fun nativeResultSupportsRowActionWithoutChangingUntouchedNativeRows() = with(Fixture()) {
        val a = Cell(Model("a", existing = "完成")).apply { text = "完成" }
        val b = Cell(Model("a", video = "other", existing = "完成")).apply { text = "完成" }
        session.bind(a)
        session.bind(b)
        advance()
        session.toggle(a, true)
        assertEquals("a", a.text)
        assertTrue(a.seeTranslation)
        assertEquals("完成", b.marked)
        session.toggle(a, false)
        advance()
        assertEquals("完成", a.marked)
        assertFalse(a.seeTranslation)
        session.close()
        assertEquals("完成", b.text)
        assertTrue(requests.isEmpty() && saved.isEmpty())
    }

    @Test fun staleActionCannotAffectReusedEditedDisabledOrDifferentLanguageRows() {
        repeat(6) { change -> with(Fixture()) {
            val cell = Cell(Model("a", existing = "已有译文"))
            session.bind(cell)
            advance()
            when (change) {
                0 -> cell.model = Model("b")
                1 -> cell.text = "edited"
                2 -> setting = false
                3 -> scope = scope.copy(target = "ja")
                4 -> session.bind(cell)
                5 -> session.unbind(cell)
            }
            val visible = cell.text
            session.toggle(cell, true)
            assertEquals(visible, cell.text)
            assertFalse(cell.seeTranslation)
            assertTrue(requests.isEmpty())
        } }
    }

    @Test fun automaticOffAtOpenSuppressesCachedRowsRequestsAndRepliesUntilEnabled() = with(Fixture()) {
        setting = false
        val cached = Cell(Model("cached", existing = "缓存"))
        val reply = Cell(Model("reply"))
        session.response(listOf(Model("main", children = listOf(reply.model)), cached.model))
        session.bind(cached)
        session.bind(reply)
        advance(6000)
        assertTrue(requests.isEmpty())
        assertEquals("cached", cached.text)
        assertNull(cached.marked)
        assertEquals("reply", reply.text)
        setting = true
        session.configurationChanged()
        advance()
        assertEquals("缓存", cached.text)
        assertEquals(listOf("reply"), requests)
        setting = false
        session.configurationChanged()
        answer("迟到")
        assertEquals("cached", cached.text)
        assertEquals("reply", reply.text)
        assertNull(cached.marked)
        assertTrue(saved.isEmpty())
    }

    @Test fun twoOriginalsSurvivePageRefreshAndOnlyTheExplicitlyChosenRowRetranslates() = with(Fixture()) {
        val a = Cell(Model("main", existing = "甲"))
        val b = Cell(Model("reply", existing = "乙"))
        val c = Cell(Model("third", existing = "丙"))
        val cells = listOf(a, b, c)
        cells.forEach(session::bind)
        advance()
        assertEquals(listOf("甲", "乙", "丙"), cells.map { it.text })
        session.chooseOriginal("main", true)
        session.chooseOriginal("reply", true)
        cells.forEach(session::bind)
        session.response(cells.map { it.model })
        advance(5000)
        assertEquals(listOf("main", "reply", "丙"), cells.map { it.text })
        assertEquals(listOf(null, null, "丙"), cells.map { it.marked })
        session.chooseOriginal("reply", false)
        advance()
        assertEquals(listOf("main", "乙", "丙"), cells.map { it.text })
        assertTrue(requests.isEmpty())
    }

    @Test fun visibleOriginalProtectsCopiedAndRecycledRowsWithoutBlockingAnotherVideo() = with(Fixture()) {
        val a = Cell(Model("a"))
        session.bind(a)
        advance()
        answer("已完成")
        a.text = "a"
        session.beforeBind(a)
        session.bind(a)
        advance()
        assertEquals("a", a.text)
        assertNull(a.marked)
        session.unbind(a)
        val replacement = Cell(Model("a"))
        session.bind(replacement)
        session.response(listOf(Model("a")))
        advance(1000)
        assertEquals("a", replacement.text)
        assertEquals(1, requests.size)
        replacement.model = Model("a", video = "elsewhere", existing = "另一条")
        session.bind(replacement)
        advance()
        assertEquals("另一条", replacement.text)
    }

    @Test fun restoringAnInFlightCommentCancelsOnlyItsResultAndDoesNotStarveNextRow() = with(Fixture()) {
        val a = Cell(Model("first"))
        session.bind(a)
        advance()
        val stale = callbacks.single()
        val b = Cell(Model("next"))
        session.bind(b)
        advance()
        session.chooseOriginal("first", true)
        stale("迟到")
        advance(300)
        assertEquals(listOf("first", "next"), requests)
        answer("继续")
        assertEquals("first", a.text)
        assertNull(a.marked)
        assertEquals("继续", b.text)
        assertEquals(listOf("继续"), saved)
    }

    @Test fun originalChoiceCancelsPendingRetryAndExpiresWithThePlaybackScope() = with(Fixture()) {
        val cell = Cell(Model("first", existing = "缓存"))
        cell.bodyReady = false
        session.bind(cell)
        advance()
        session.chooseOriginal("first", true)
        cell.bodyReady = true
        advance(10000)
        assertEquals("first", cell.text)
        scope = scope.copy(playback = 2)
        session.configurationChanged()
        advance()
        assertEquals("缓存", cell.text)
    }

    @Test fun aNativeTranslationReturningToSourceStaysOriginalButAnOrdinaryPayloadCanRepaint() = with(Fixture()) {
        val cell = Cell(Model("source", existing = "译文"))
        cell.text = "译文"
        session.bind(cell)
        advance()
        session.beforeBind(cell)
        cell.text = "source" // host resets text during an unrelated payload
        session.bind(cell)
        advance()
        assertEquals("译文", cell.text)
        cell.text = "source" // user returned to the source before another payload
        session.beforeBind(cell)
        session.bind(cell)
        advance()
        assertEquals("source", cell.text)
        assertNull(cell.marked)
    }

    @Test fun editedTextCannotBeReplacedByACachedResultOrDelayedCallback() = with(Fixture()) {
        val cell = Cell(Model("source"))
        session.bind(cell)
        advance()
        cell.text = "另一段内容"
        answer("迟到")
        session.bind(cell)
        advance()
        assertEquals("另一段内容", cell.text)
        assertNull(cell.marked)
    }

    @Test fun newBindingsAndExpandedRepliesTranslateWithoutAnotherListRead() = with(Fixture()) {
        val cell = Cell(Model("first"))
        session.bind(cell)
        advance()
        assertEquals(listOf("first"), requests)
        answer("首屏")
        assertEquals("首屏", cell.text)
        for (i in 1..8) {
            val next = Model("next$i", video = if (i == 8) "" else "clip")
            cell.model = next
            cell.text = next.source
            session.bind(cell)
            session.bind(cell)
            advance()
            answer("译文$i")
            assertEquals("译文$i", cell.text)
        }
        assertEquals(9, requests.size)
        assertEquals(9, saved.size)
    }

    @Test fun visibleRowsJumpAheadOfPrefetchAndPageAndNestedRepliesStillFinish() = with(Fixture()) {
        val first = Model("first", children = listOf(Model("reply")))
        val second = Model("second")
        session.response(listOf(first))
        session.response(listOf(second))
        val cell = Cell(second)
        session.bind(cell)
        advance()
        assertEquals(listOf("second"), requests)
        answer("第二页")
        assertEquals("第二页", cell.text)
        answer("第一条")
        answer("回复")
        assertEquals(setOf("first", "second", "reply"), requests.toSet())
        assertEquals(3, saved.size)
        cell.model = Model("reply")
        cell.text = "reply"
        session.bind(cell)
        advance()
        assertEquals("回复", cell.text)
        assertEquals(3, requests.size)
        assertEquals(3, saved.size)
    }

    @Test fun lateResultCannotPaintRecycledOrUnboundCells() = with(Fixture()) {
        val cell = Cell(Model("old"))
        session.bind(cell)
        advance()
        val old = callbacks.single()
        cell.model = Model("new")
        cell.text = "new"
        session.bind(cell)
        advance(200)
        old("旧")
        advance()
        assertEquals("new", cell.text)
        assertEquals(listOf("old", "new"), requests)
        session.unbind(cell)
        answer("解绑")
        assertEquals("new", cell.text)
        assertTrue(saved.isEmpty())
    }

    @Test fun unbindingTheOnlyInFlightCellLetsAlreadyQueuedVisibleRowProceed() = with(Fixture()) {
        val first = Cell(Model("first"))
        val second = Cell(Model("second"))
        session.bind(first)
        advance()
        val late = callbacks.single()
        session.bind(second)
        advance()
        session.unbind(first)
        advance(149)
        assertEquals(listOf("first"), requests)
        advance(1)
        assertEquals(listOf("first", "second"), requests)
        late("过期")
        answer("第二条")
        assertEquals("第二条", second.text)
        assertEquals(listOf("第二条"), saved)
    }

    @Test fun sameFrameTransferKeepsTheInFlightTranslation() = with(Fixture()) {
        val old = Cell(Model("first"))
        session.bind(old)
        advance()
        session.unbind(old)
        val rebound = Cell(Model("first"))
        session.bind(rebound)
        advance(200)
        answer("接续")
        assertEquals(listOf("first"), requests)
        assertEquals("接续", rebound.text)
        assertEquals("first", old.text)
    }

    @Test fun temporaryScopeLossRetriesRejectedResultWithoutScrolling() = with(Fixture()) {
        val cell = Cell(Model("first"))
        session.bind(cell)
        advance()
        available = false
        session.configurationChanged()
        advance()
        answer("已失效")
        assertTrue(saved.isEmpty())
        assertEquals("first", cell.text)
        available = true
        advance(1000)
        assertEquals(listOf("first", "first"), requests)
        answer("恢复翻译")
        assertEquals("恢复翻译", cell.text)
        assertEquals(listOf("恢复翻译"), saved)
    }

    @Test fun unbindRestoresOnlyTextStillOwnedByThisBinding() {
        for (edited in listOf(false, true)) with(Fixture()) {
            val cell = Cell(Model("first"))
            session.bind(cell)
            advance()
            answer("译文")
            if (edited) cell.text = "用户文字"
            session.unbind(cell)
            assertEquals(if (edited) "用户文字" else "first", cell.text)
            session.close()
        }
    }

    @Test fun copiedModelAndTwoCellsShareOneRequestAndReceiveTheSameResult() = with(Fixture()) {
        val a = Cell(Model("same"))
        session.bind(a)
        advance()
        val b = Cell(Model("same"))
        session.bind(b)
        a.model = Model("same")
        session.bind(a)
        advance()
        answer("同一条")
        assertEquals("同一条", a.text)
        assertEquals(a.text, b.text)
        assertEquals(1, requests.size)
        assertEquals(listOf("同一条"), saved)
    }

    @Test fun existingTargetTranslationIsRenderedAndCancelsRedundantWork() = with(Fixture()) {
        val cell = Cell(Model("first", existing = "已有译文"))
        session.bind(cell)
        advance()
        assertEquals("已有译文", cell.text)
        assertTrue(requests.isEmpty())
        cell.model = Model("second")
        cell.text = "second"
        session.bind(cell)
        advance()
        cell.model.existing = "原生结果"
        session.bind(cell)
        advance()
        answer("迟到")
        assertEquals("原生结果", cell.text)
        assertTrue(saved.isEmpty())
    }

    @Test fun configurationAndTargetReadinessRecoverWithoutScrollingOrRepeatedNetworkCalls() = with(Fixture()) {
        val cell = Cell(Model("initial"))
        setting = null
        session.bind(cell)
        advance(500)
        assertTrue(requests.isEmpty())
        setting = true
        available = false
        session.configurationChanged()
        advance(200)
        assertTrue(requests.isEmpty())
        available = true
        advance(3000)
        answer("就绪")
        assertEquals("就绪", cell.text)
        assertEquals(1, requests.size)
        setting = false
        session.configurationChanged()
        advance()
        assertEquals("initial", cell.text)
        session.bind(cell)
        advance(10000)
        assertEquals(1, requests.size)
    }

    @Test fun invalidatedConsentAccountTargetPlaybackAndEditedSourceDropCallbacks() {
        repeat(7) { change ->
            with(Fixture()) {
                val cell = Cell(Model("first"))
                session.bind(cell)
                advance()
                when (change) {
                    0 -> { setting = false; session.configurationChanged() }
                    1 -> scope = scope.copy(account = "b".repeat(64))
                    2 -> scope = scope.copy(target = "ja")
                    3 -> scope = scope.copy(playback = 2)
                    4 -> cell.model.source = "edited"
                    5 -> available = false
                    6 -> session.close()
                }
                answer("过期")
                assertEquals("first", cell.text)
                assertTrue(saved.isEmpty())
            }
        }
    }

    @Test fun lateHolderModelRecoversAndAnUnchangedPayloadBindRetainsRestoration() = with(Fixture()) {
        ready = false
        val cell = Cell(Model("initial"))
        session.bind(cell)
        advance()
        assertTrue(requests.isEmpty())
        ready = true
        advance(200)
        answer("就绪")
        assertEquals("就绪", cell.text)
        session.bind(cell)
        advance()
        setting = false
        session.configurationChanged()
        assertEquals("initial", cell.text)
        assertEquals(1, requests.size)
    }

    @Test fun largePageYieldsToTheNextFrameAndANewlyBoundRow() = with(Fixture()) {
        val page = List(500) { Model("page$it") }
        session.response(page)
        session.response(page)
        advance()
        assertTrue("the entire page ran in one turn", reads < 200)
        val cell = Cell(Model("visible"))
        session.bind(cell)
        answer("第一页")
        assertEquals(listOf("page0", "visible"), requests)
        callbacks.last()("新出现")
        advance()
        assertEquals("新出现", cell.text)
        session.close()
        advance(10000)
        assertEquals(2, requests.size)
    }

    @Test fun lateReplyVideoAndSourceRecoverWithoutASecondBind() = with(Fixture()) {
        val cell = Cell(Model("reply", source = "", video = ""), video = "")
        session.bind(cell)
        advance()
        cell.model.source = "late"
        cell.text = "late"
        advance(170)
        assertTrue(requests.isEmpty())
        cell.video = "clip"
        advance(1000)
        assertEquals(listOf("late"), requests)
        answer("回复")
        assertEquals("回复", cell.text)
    }

    @Test fun delayedBodyReceivesCachedOrFreshTranslationWithoutRebinding() {
        for (cached in listOf(true, false)) with(Fixture()) {
            val cell = Cell(Model("first", existing = if (cached) "译文" else null))
            cell.bodyReady = false
            session.bind(cell)
            advance()
            if (!cached) answer("译文")
            assertEquals("first", cell.text)
            cell.bodyReady = true
            advance(3000)
            assertEquals("译文", cell.text)
            assertEquals(if (cached) 0 else 1, requests.size)
            assertEquals(requests.size, saved.size)
        }
    }

    @Test fun pendingRenderExpiresAndCannotWriteToRecycledOrDisabledRows() {
        repeat(5) { change ->
            with(Fixture()) {
                val cell = Cell(Model("first", existing = "译文"))
                cell.bodyReady = false
                session.bind(cell)
                advance()
                when (change) {
                    0 -> session.unbind(cell)
                    1 -> { setting = false; session.configurationChanged() }
                    2 -> cell.model = Model("replacement")
                    3 -> session.close()
                    4 -> advance(20000)
                }
                cell.bodyReady = true
                advance(20000)
                assertEquals("first", cell.text)
                assertTrue(cell.attempts in 1..6)
                assertTrue(requests.isEmpty())
            }
        }
    }

    @Test fun languageChangeRestoresOriginalWhileWaitingForNewResult() = with(Fixture()) {
        val cell = Cell(Model("first"))
        session.bind(cell)
        advance()
        answer("中文")
        scope = scope.copy(target = "ja")
        session.configurationChanged()
        advance()
        assertEquals("first", cell.text)
        answer("日本語")
        assertEquals("日本語", cell.text)
        assertEquals(2, requests.size)
    }

    @Test fun latePageForOldScopeIsNotSentWithTheNewScope() = with(Fixture()) {
        val oldPage = List(50) { Model("old$it") }
        session.response(oldPage)
        advance()
        scope = scope.copy(playback = 2)
        session.response(listOf(Model("next")))
        advance(300)
        assertEquals(listOf("old0", "next"), requests)
        answer("新视频")
        assertEquals(listOf("新视频"), saved)
    }

    @Test fun longCommentPreviewsNeverEnterTheNativeCacheAndUserChangesArePreserved() = with(Fixture()) {
        val cell = Cell(Model("long", source = "x".repeat(750)))
        session.bind(cell)
        advance()
        answer("第一段")
        assertTrue(cell.text.startsWith("第一段"))
        assertNull(cell.marked)
        assertTrue(saved.isEmpty())
        answer("第二段")
        assertEquals("第一段\n第二段", cell.text)
        assertEquals(cell.text, cell.marked)
        assertEquals(listOf(cell.text), saved)
        cell.text = "用户查看原文"
        session.close()
        assertEquals("用户查看原文", cell.text)
        assertNull(cell.marked)
    }

    @Test fun completedMainAndReplyAreMarkedWithoutChangingOrSavingDecoratedText() = with(Fixture()) {
        val main = Cell(Model("main"))
        val reply = Cell(Model("reply", video = ""))
        session.bind(main)
        advance()
        answer("主评论")
        session.bind(reply)
        advance()
        answer("回复")
        assertEquals(listOf("主评论", "回复"), saved)
        assertEquals("主评论", main.marked)
        assertEquals("回复", reply.marked)
        session.bind(reply)
        advance()
        assertEquals("回复", reply.marked)
        assertEquals(2, requests.size)
        session.unbind(reply)
        assertNull(reply.marked)
        setting = false
        session.configurationChanged()
        assertNull(main.marked)
        assertEquals("main", main.text)
    }

    @Test fun nativeResultAlreadyOnScreenOnlyReceivesAMarkerAndKeepsItsBody() = with(Fixture()) {
        val cell = Cell(Model("native", existing = "现有译文"))
        cell.text = "现有译文"
        session.bind(cell)
        advance()
        assertEquals(cell.text, cell.marked)
        session.close()
        assertNull(cell.marked)
        assertEquals("现有译文", cell.text)
        assertTrue(requests.isEmpty() && saved.isEmpty())
    }

    @Test fun identicalTranslationAndReusedRowsDoNotInheritAMarker() = with(Fixture()) {
        val cell = Cell(Model("first", existing = "完成"))
        session.bind(cell)
        advance()
        assertEquals("完成", cell.marked)
        cell.model = Model("same")
        cell.text = "same"
        session.bind(cell)
        assertNull(cell.marked)
        advance()
        answer("same")
        assertNull(cell.marked)
    }

    @Test fun matchingLastSegmentPromotesAnUnchangedPreviewToCompleted() = with(Fixture()) {
        val cell = Cell(Model("long", source = "x".repeat(750)))
        session.bind(cell)
        advance()
        answer("第一段")
        val preview = cell.text
        assertNull(cell.marked)
        answer(requests.last())
        assertEquals(preview, cell.text)
        assertEquals(preview, cell.marked)
        assertEquals(listOf(preview), saved)
    }

    @Test fun failedSegmentAndLateCallbackCannotMarkAnIncompleteTranslation() = with(Fixture()) {
        val cell = Cell(Model("long", source = "x".repeat(750)))
        session.bind(cell)
        advance()
        answer("第一段")
        callbacks.last()(null)
        advance(1000)
        assertNull(cell.marked)
        assertTrue(saved.isEmpty())
        session.unbind(cell)
        answer("迟到")
        assertNull(cell.marked)
    }
    @Test fun recycledNonemptyBodyCanCatchUpToTheBoundModelWithoutAnotherRequest() {
        for (cached in listOf(false, true)) for (reply in listOf(false, true)) with(Fixture()) {
            val model = Model("incoming", "fresh source", if (reply) "" else "clip",
                existing = if (cached) "新的译文" else null)
            val cell = Cell(model).apply { text = "last holder body" }
            session.bind(cell)
            advance()
            if (!cached) answer("新的译文")
            advance(900)
            assertEquals("last holder body", cell.text)
            assertNull(cell.marked)
            cell.text = model.source
            advance(2500)
            assertEquals("新的译文", cell.text)
            assertEquals(cell.text, cell.marked)
            assertEquals(if (cached) 0 else 1, requests.size)
            assertEquals(requests.size, saved.size)
        }
    }

    @Test fun delayedVisibleTextStillRespectsTheChosenOriginalOnRecycledReply() = with(Fixture()) {
        val model = Model("id", "body", "", "译文")
        val first = Cell(model)
        session.bind(first)
        advance()
        session.toggle(first, true)
        assertEquals("body", first.text)
        session.unbind(first)
        val replacement = Cell(model).apply { text = "another comment" }
        session.bind(replacement)
        advance(300)
        assertEquals("another comment", replacement.text)
        replacement.text = "译文"
        advance(2000)
        assertEquals("body", replacement.text)
        assertTrue(replacement.seeTranslation)
        assertTrue(requests.isEmpty())
    }

    @Test fun staleNonemptyTextExpiresAndDelayedResultsCannotOverrideNewChoices() {
        repeat(8) { change -> with(Fixture()) {
            val cell = Cell(Model("id", "original", existing = "target")).apply { text = "unrelated" }
            session.bind(cell)
            advance(100)
            when (change) {
                0 -> session.unbind(cell)
                1 -> setting = false
                2 -> cell.model = Model("new", "original")
                3 -> session.close()
                4 -> advance(20000)
                5 -> scope = scope.copy(target = "ja")
                6 -> session.chooseOriginal("id", true)
                7 -> cell.model.source = "edited"
            }
            cell.text = "original"
            advance(20000)
            assertEquals("original", cell.text)
            assertNull(cell.marked)
            assertTrue(cell.attempts in 1..7)
            assertTrue(requests.isEmpty())
        } }
    }

    @Test fun staleNonemptyBodyNeverOverwritesUnrelatedEditsOrRestartsTranslation() = with(Fixture()) {
        val cell = Cell(Model("id", "body")).apply { text = "unrelated" }
        session.bind(cell)
        advance()
        answer("target")
        advance(20000)
        assertEquals("unrelated", cell.text)
        assertNull(cell.marked)
        assertEquals(1, requests.size)
        assertEquals(1, saved.size)
        assertTrue(cell.attempts in 1..6)
    }

    @Test fun lostContextAtDeliveryRecoversWithoutAConfigurationEventOrAnotherBind() {
        repeat(3) { loss ->
            with(Fixture()) {
                val cell = Cell(Model("first"))
                session.bind(cell)
                advance()
                when (loss) {
                    0 -> available = false
                    1 -> ready = false
                    else -> setting = null
                }
                answer("失效")
                assertTrue(saved.isEmpty())
                assertEquals("first", cell.text)
                available = true
                ready = true
                setting = true
                advance(3000)
                assertEquals(listOf("first", "first"), requests)
                answer("恢复")
                assertEquals("恢复", cell.marked)
                assertEquals(listOf("恢复"), saved)
            }
        }
    }

    @Test fun queuedReplySkippedDuringScopeLossRecoversAlongsideAnActiveRow() = with(Fixture()) {
        val first = Cell(Model("first"))
        val reply = Cell(Model("reply", video = ""))
        session.bind(first)
        advance()
        session.bind(reply)
        advance()
        available = false
        advance(160)
        assertEquals(listOf("first"), requests)
        available = true
        callbacks.first()("首条")
        advance(3000)
        assertEquals(listOf("first", "reply"), requests)
        answer("回复")
        assertEquals("首条", first.text)
        assertEquals("回复", reply.marked)
    }

    @Test fun missingScopeOrHolderDuringDelayedPaintUsesReadyResultWithoutNetwork() {
        repeat(3) { loss ->
            with(Fixture()) {
                val cell = Cell(Model("first", existing = "原生"))
                cell.bodyReady = false
                session.bind(cell)
                advance()
                when (loss) {
                    0 -> available = false
                    1 -> ready = false
                    else -> setting = null
                }
                cell.bodyReady = true
                advance(170)
                assertEquals("first", cell.text)
                available = true
                ready = true
                setting = true
                advance(3000)
                assertEquals("原生", cell.marked)
                assertTrue(requests.isEmpty())
            }
        }
    }

    @Test fun rejectedCallbackDoesNotResendAfterRecyclingDisablingOrChangingIdentity() {
        repeat(10) { change ->
            with(Fixture()) {
                val cell = Cell(Model("first"))
                session.bind(cell)
                advance()
                available = false
                answer("失效")
                available = true
                when (change) {
                    0 -> setting = false
                    1 -> scope = scope.copy(account = "b".repeat(64))
                    2 -> scope = scope.copy(target = "ja")
                    3 -> scope = scope.copy(playback = 2)
                    4 -> cell.model.source = "edited"
                    5 -> cell.model = Model("first")
                    6 -> session.unbind(cell)
                    7 -> session.close()
                    8 -> session.chooseOriginal("first", true)
                    9 -> { available = false; advance(20000); available = true }
                }
                advance(30000)
                assertTrue(saved.isEmpty())
                assertNull(cell.marked)
                assertEquals("first", cell.text)
                assertEquals(listOf("first"), requests)
            }
        }
    }

    @Test fun nativeResultArrivingDuringRecoveryTakesPrecedenceOverResending() = with(Fixture()) {
        val cell = Cell(Model("first"))
        session.bind(cell)
        advance()
        available = false
        answer("失效")
        cell.model.existing = "原生"
        available = true
        advance(3000)
        assertEquals("原生", cell.marked)
        assertTrue(saved.isEmpty())
        assertEquals(listOf("first"), requests)
    }

    @Test fun repeatedSilentLossCannotRestartTranslationIndefinitely() = with(Fixture()) {
        val cell = Cell(Model("first"))
        session.bind(cell)
        advance()
        repeat(6) {
            available = false
            answer("失效")
            available = true
            // Reply before the separate 6 s transport timeout can trigger a network retry.
            advance(2000)
        }
        advance(30000)
        assertEquals(listOf("first", "first", "first"), requests)
        assertTrue(saved.isEmpty())
        assertEquals("first", cell.text)
    }

    @Test fun explicitOriginalWaitsForAReadyScopeButNeverSendsAgain() = with(Fixture()) {
        val cell = Cell(Model("first", existing = "译文"))
        session.bind(cell)
        advance()
        cell.bodyReady = false
        session.chooseOriginal("first", true)
        available = false
        advance(200)
        cell.bodyReady = true
        available = true
        advance(2000)
        assertEquals("first", cell.text)
        assertTrue(cell.seeTranslation)
        assertTrue(requests.isEmpty())
    }

    @Test fun expiredOrRecycledDelayedPaintNeverBecomesValidAgain() {
        repeat(3) { change ->
            with(Fixture()) {
                val cell = Cell(Model("first", existing = "原生"))
                cell.bodyReady = false
                session.bind(cell)
                advance()
                val old = cell.model
                val originalScope = scope
                when (change) {
                    0 -> cell.model = Model("first")
                    1 -> scope = scope.copy(playback = 2)
                    else -> setting = false
                }
                advance(200)
                cell.model = old
                scope = originalScope
                setting = true
                cell.bodyReady = true
                advance(20000)
                assertEquals("first", cell.text)
                assertNull(cell.marked)
                assertTrue(requests.isEmpty())
            }
        }
    }

    @Test fun pageAndTwoHoldersRecoverUsingOneFreshRequest() = with(Fixture()) {
        val first = Cell(Model("first"))
        val second = Cell(Model("first"))
        val page = Model("first")
        session.bind(first)
        session.bind(second)
        session.response(listOf(page))
        advance()
        available = false
        answer("失效")
        available = true
        advance(1500)
        assertEquals(listOf("first", "first"), requests)
        answer("恢复")
        assertEquals("恢复", first.marked)
        assertEquals("恢复", second.marked)
        assertEquals(listOf("恢复"), saved)
    }

    @Test fun recoveryKeepsOnlySegmentsAcceptedBeforeSilentScopeLoss() = with(Fixture()) {
        val cell = Cell(Model("part", source = "x".repeat(750)))
        session.bind(cell)
        advance()
        answer("第一段")
        val first = requests.first()
        val last = requests.last()
        assertNotEquals(first, last)
        available = false
        answer("失效")
        assertTrue(saved.isEmpty())
        assertNull(cell.marked)
        available = true
        advance(2000)
        assertEquals(listOf(first, last, last), requests)
        answer("第二段")
        assertEquals("第一段\n第二段", cell.marked)
        assertEquals(listOf(cell.marked), saved)
    }

    @Test fun acceptedSegmentsNeverCrossPlaybackOrConsentReset() {
        repeat(2) { change ->
            with(Fixture()) {
                val cell = Cell(Model("part", source = "x".repeat(750)))
                session.bind(cell)
                advance()
                answer("旧段")
                available = false
                answer("失效")
                if (change == 0) {
                    scope = scope.copy(playback = 2)
                } else {
                    setting = false
                    session.configurationChanged()
                    setting = true
                }
                available = true
                session.configurationChanged()
                advance(1000)
                assertEquals(requests.first(), requests.last())
                assertEquals(3, requests.size)
                assertFalse(cell.text.contains("旧段"))
                assertTrue(saved.isEmpty())
            }
        }
    }

    @Test fun freshResultValidatesScopeOnceRegardlessOfDuplicateHolderCount() {
        fun count(size: Int): Int = with(Fixture()) {
            val cells = List(size) { Cell(Model("first")) }
            cells.forEach { session.bind(it) }
            advance()
            scopeReads = 0
            answer("译文")
            assertTrue(cells.all { it.marked == "译文" })
            scopeReads
        }
        assertEquals(count(1), count(4))
    }

    @Test fun temporaryIdsAreVisibleOnlyNeverStoredAndNeverShared() {
        for (id in listOf("", "0")) with(Fixture()) {
            val cell = Cell(Model(id, "fresh", existing = "stale"))
            session.response(listOf(cell.model))
            advance()
            assertTrue(requests.isEmpty())
            session.bind(cell)
            advance()
            answer("新")
            assertEquals("新", cell.text)
            session.toggle(cell, true)
            assertEquals("fresh", cell.text)
            session.bind(cell)
            advance()
            assertEquals("fresh", cell.text)
            cell.model = Model(id, "fresh")
            session.bind(cell)
            advance()
            assertEquals(2, requests.size)
            answer("另一条")
            assertEquals("另一条", cell.text)
            assertTrue(saved.isEmpty())
        }
    }

    @Test fun unchangedNativeSlotCannotOverrideEditedSourceWithSameId() = with(Fixture()) {
        val cell = Cell(Model("c", "first", existing = "第一"))
        session.bind(cell)
        advance()
        assertEquals("第一", cell.text)
        cell.model = Model("c", "second", existing = "第一")
        cell.text = "second"
        session.bind(cell)
        advance()
        assertEquals(listOf("second"), requests)
        answer("第二")
        assertEquals("第二", cell.text)
        cell.text = "second"
        session.bind(cell)
        advance()
        assertEquals("第二", cell.text)
    }

    @Test fun hostRestoringSourceBetweenSegmentsDoesNotLoseFinalTranslation() = with(Fixture()) {
        val cell = Cell(Model("long", source = "x".repeat(750)))
        session.bind(cell)
        advance()
        answer("第一段")
        assertNull(cell.marked)
        cell.text = cell.model.source
        answer("第二段")
        assertEquals("第一段\n第二段", cell.text)
        assertEquals(cell.text, cell.marked)
        assertEquals(2, requests.size)
    }

    @Test fun completedPreviewCannotReplaceAnEditOrAnExplicitOriginalChoice() {
        repeat(2) { kind -> with(Fixture()) {
            val cell = Cell(Model("long", source = "x".repeat(750)))
            session.bind(cell)
            advance()
            answer("第一段")
            if (kind == 0) cell.text = "unrelated edit" else {
                session.chooseOriginal("long", true)
                cell.text = cell.model.source
            }
            val expected = cell.text
            answer("第二段")
            advance(20000)
            assertEquals(expected, cell.text)
            assertNull(cell.marked)
        } }
    }
}
