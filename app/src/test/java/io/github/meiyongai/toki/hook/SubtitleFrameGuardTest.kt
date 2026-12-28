package io.github.meiyongai.toki.subtitle.hook

import org.junit.Assert.*
import org.junit.Test

class SubtitleFrameGuardTest {
    @Test fun pendingAndHiddenFramesKeepOnlyAnOwnedCustomRenderer() {
        for (single in listOf(false, true)) for (state in listOf("HIDDEN", "EXPANDED")) {
            assertTrue(SubtitleFrameGuard.keepDuringGap(true, false, true, true, single, single, state))
            assertFalse(SubtitleFrameGuard.keepDuringGap(false, false, true, true, single, single, state))
            assertFalse(SubtitleFrameGuard.keepDuringGap(true, false, false, true, single, single, state))
            assertFalse(SubtitleFrameGuard.keepDuringGap(true, false, true, false, single, single, state))
        }
    }
    @Test fun timelineGapsNeverSuppressTheVideoSurface() {
        assertTrue(SubtitleFrameGuard.keepDuringGap(true, true, false, false, true, true, "HIDDEN"))
        assertFalse(SubtitleFrameGuard.keepDuringGap(true, true, true, true, false, true, "HIDDEN"))
        assertFalse(SubtitleFrameGuard.keepDuringGap(false, true, true, true, true, true, "HIDDEN"))
    }
    @Test fun newHostAlphaSurvivesRepeatedSuppression() {
        var saved = SubtitleFrameGuard.nativeAlpha(null, .8f)
        saved = SubtitleFrameGuard.nativeAlpha(saved, 0f)
        assertEquals(.8f, saved)
        saved = SubtitleFrameGuard.nativeAlpha(saved, .35f)
        assertEquals(.35f, SubtitleFrameGuard.nativeAlpha(saved, 0f))
        assertEquals(0f, SubtitleFrameGuard.nativeAlpha(null, 0f))
    }
}
