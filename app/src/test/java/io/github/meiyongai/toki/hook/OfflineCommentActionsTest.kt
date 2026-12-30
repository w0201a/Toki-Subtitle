package io.github.meiyongai.toki.subtitle.hook

import org.junit.Assert.*
import org.junit.Test

class OfflineCommentActionsTest {
    @Test fun stopImmediatelyClearsBusyStateAndRejectsLateMedia() {
        val state = OfflineCommentActions()
        val first = state.beginMedia()
        val second = state.beginMedia()
        assertTrue(state.loadingMedia)
        state.cancel()
        assertFalse(state.loadingMedia)
        assertFalse(state.current(first))
        assertFalse(state.finishMedia(first))
        val restarted = state.beginMedia()
        assertFalse(state.finishMedia(second))
        assertTrue(state.loadingMedia)
        assertTrue(state.finishMedia(restarted))
        assertFalse(state.loadingMedia)
    }

    @Test fun queuedTranslationAndPagingDoNotResumeAfterStopOrRestart() {
        val state = OfflineCommentActions()
        val calls = mutableListOf<String>()
        val translation = state.guard { calls.add("stale translation") }
        val page = state.guard { calls.add("stale page") }
        state.cancel()
        translation.run()
        state.cancel()
        val current = state.guard { calls.add("new request") }
        page.run()
        current.run()
        assertEquals(listOf("new request"), calls)
    }

    @Test fun onlyTheFinalCurrentMediaCompletionClearsBusy() {
        val state = OfflineCommentActions()
        val first = state.beginMedia()
        val second = state.beginMedia()
        assertTrue(state.finishMedia(first))
        assertTrue(state.loadingMedia)
        assertTrue(state.finishMedia(second))
        assertFalse(state.loadingMedia)
        assertFalse(state.finishMedia(second))
    }

    @Test fun repeatedLateCompletionsNeverCancelTheReplacementRequest() {
        val state = OfflineCommentActions()
        val delayed = mutableListOf<Runnable>()
        var processed = 0
        repeat(100) {
            val old = state.beginMedia()
            delayed += state.guard { processed++ }
            state.cancel()
            val current = state.beginMedia()
            assertFalse(state.finishMedia(old))
            assertTrue(state.loadingMedia)
            delayed += state.guard { processed++ }
            assertTrue(state.finishMedia(current))
        }
        delayed.reversed().forEach(Runnable::run)
        assertEquals(1, processed)
        assertFalse(state.loadingMedia)
    }

    @Test fun everyRootAndReplyPageGetsATranslationPassBeforeTheNextRequest() {
        val state = OfflineCommentActions()
        state.beginOnline()
        repeat(4) {
            assertTrue(state.canPage)
            state.pageReady()
            assertTrue(state.preparing)
            assertFalse(state.canPage)
            state.beginRow()
            assertTrue(state.rowPending)
            assertFalse(state.canPage)
            state.endRow()
            assertFalse(state.canPage)
            state.endPass()
        }
        state.finish()
        assertFalse(state.running)
        assertFalse(state.canPage)
    }

    @Test fun missingChannelKeepsOnlyExplicitPagingAlive() {
        val state = OfflineCommentActions()
        state.pageReady() // An individual reply expansion, without continuous loading.
        assertFalse(state.running)
        state.beginLocal()
        assertTrue(state.preparing)
        state.endPass()
        assertFalse(state.canPage)
        assertFalse(state.running)
        state.beginOnline()
        state.pageReady()
        state.endPass()
        assertTrue(state.canPage)
        state.finish()
        assertFalse(state.canPage)
    }

    @Test fun cancelWhileSavingPreventsResumingOrClearingTheReplacementRow() {
        val state = OfflineCommentActions()
        state.beginOnline()
        state.pageReady()
        state.beginRow()
        val late = state.guard { state.endRow(); state.endPass() }
        state.cancel()
        assertFalse(state.rowPending)
        assertFalse(state.running)
        state.beginLocal()
        state.beginRow()
        late.run()
        assertTrue(state.rowPending)
        assertTrue(state.preparing)
        assertFalse(state.canPage)
        state.endRow()
        state.endPass()
        assertFalse(state.running)
    }

    @Test fun individualRowAllowsNoPagingAndMediaCanFinishIndependently() {
        val state = OfflineCommentActions()
        state.beginRow()
        assertTrue(state.running)
        assertFalse(state.canPage)
        state.endRow()
        assertFalse(state.running)
        state.beginOnline()
        val old = state.beginMedia()
        state.pageReady()
        state.endPass()
        assertTrue(state.canPage)
        state.finish()
        assertTrue(state.loadingMedia)
        assertFalse(state.canPage)
        assertTrue(state.finishMedia(old))
        assertFalse(state.running)
    }
}
