package io.github.meiyongai.toki.subtitle.hook

import org.junit.Assert.*
import org.junit.Test

class UpdateForegroundTest {
    @Test fun navigationAndDuplicateStartsDoNotRecheck() {
        val state = UpdateForeground(); val home = Any(); val next = Any()
        assertTrue(state.start(home)); assertFalse(state.start(home))
        assertFalse(state.start(next)); state.stop(home, false)
        assertTrue(state.accepts(1)); assertEquals(1L, state.generation)
    }
    @Test fun rotationKeepsRequestAndDialogEligible() {
        val state = UpdateForeground(); val page = Any()
        state.start(page); state.stop(page, true)
        assertTrue(state.accepts(1)); assertFalse(state.start(Any()))
        assertTrue(state.accepts(1))
    }
    @Test fun returnFromBackgroundRejectsOldResult() {
        val state = UpdateForeground(); val page = Any()
        state.start(page); state.stop(page, false)
        assertFalse(state.accepts(1)); assertTrue(state.start(page))
        assertFalse(state.accepts(1)); assertTrue(state.accepts(2))
    }
    @Test fun oldStopCannotInvalidateNewVisit() {
        val state = UpdateForeground(); val page = Any()
        state.start(page); state.stop(page, false); state.start(Any())
        state.stop(page, false)
        assertTrue(state.accepts(2))
    }
}
