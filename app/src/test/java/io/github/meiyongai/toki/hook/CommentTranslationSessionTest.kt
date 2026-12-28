package io.github.meiyongai.toki.subtitle.hook

import org.junit.Assert.*
import org.junit.Test

class CommentTranslationSessionTest {
    private class Model(val id: String, var source: String = id, val video: String = "clip",
        var existing: String? = null, val children: List<Model> = emptyList())
    private class Cell(var model: Model, var video: String = "clip") {
        var text = model.source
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
        }, { action, delay -> jobs[action] = now + delay }, { jobs.remove(it) })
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
        override fun scope() = scope.takeIf { available }
        override fun model(cell: Any) = (cell as Cell).model.takeIf { ready }
        override fun video(cell: Any) = (cell as Cell).video
        override fun read(model: Any) = (model as Model).let {
            reads++
            CommentTranslationSession.Content(it.id, it.video, it.source)
        }
        override fun existing(model: Any, target: String) = (model as Model).existing
        override fun showing(cell: Any, text: String) = (cell as Cell).text == text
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
        assertTrue(saved.isEmpty())
        answer("第二段")
        assertEquals("第一段\n第二段", cell.text)
        assertEquals(listOf(cell.text), saved)
        cell.text = "用户查看原文"
        session.close()
        assertEquals("用户查看原文", cell.text)
    }
}
