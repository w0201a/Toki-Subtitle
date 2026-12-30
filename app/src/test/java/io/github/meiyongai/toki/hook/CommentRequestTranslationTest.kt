package io.github.meiyongai.toki.subtitle.hook

import org.junit.Assert.*
import org.junit.Test

class CommentRequestTranslationTest {
    @Test fun moduleAutomaticTranslationRequiresBothSwitchAndRemoteWhileKeepingHostResult() {
        assertFalse(CommentTranslateHook.requestEnabled(false, false, true))
        assertFalse(CommentTranslateHook.requestEnabled(false, true, false))
        assertTrue(CommentTranslateHook.requestEnabled(false, true, true))
        assertTrue(CommentTranslateHook.requestEnabled(true, false, false))
    }

    @Test fun oneTapEntryAloneNeverOptsIntoAutomaticTranslation() {
        for (entry in listOf(false, true)) for (localOnly in listOf(false, true)) {
            assertFalse(CommentAutomaticState.permits(entry, localOnly, null))
            assertFalse(CommentAutomaticState.permits(entry, localOnly, false))
            assertEquals(entry && !localOnly, CommentAutomaticState.permits(entry, localOnly, true))
        }
    }

    @Test fun unknownPreferenceNeverEnablesAutomaticRequestsAndNativeActionsRemainAvailable() {
        assertFalse(CommentTranslateHook.requestEnabled(false, null, true))
        assertFalse(CommentTranslateHook.requestEnabled(false, null, false))
        assertTrue(CommentTranslateHook.requestEnabled(true, null, false))
    }

    @Test fun nativeDefaultsAndUnrelatedEventsCannotResetIndividualOriginals() {
        assertEquals(true, CommentTranslateHook.originalChoice("OVERRIDE_TO_ORIGINAL"))
        assertEquals(false, CommentTranslateHook.originalChoice("OVERRIDE_TO_TRANSLATED"))
        assertNull(CommentTranslateHook.originalChoice("NOT_OVERWRITTEN"))
        assertNull(CommentTranslateHook.originalChoice("UNKNOWN"))
        assertNull(CommentTranslateHook.originalChoice(null))
    }
}
