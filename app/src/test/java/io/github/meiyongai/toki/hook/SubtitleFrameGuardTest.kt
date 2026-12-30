package io.github.meiyongai.toki.subtitle.hook

import org.junit.Assert.*
import org.junit.Test

class SubtitleFrameGuardTest {
    @Test fun lateRendererCanAnchorOnlyWhenNoAttachedPageOrInTheSameWindow() {
        val page = Any()
        assertTrue(SubtitleFrameGuard.acceptsWindow(null, page))
        assertTrue(SubtitleFrameGuard.acceptsWindow(page, page))
        assertFalse(SubtitleFrameGuard.acceptsWindow(page, Any()))
    }

    @Test fun sameVideoInAdjacentCellsRejectsTheOldRendererButAllowsTheCurrentOwner() {
        val old = Any()
        val active = Any()
        val window = Any()
        assertTrue(SubtitleFrameGuard.acceptsWindow(window, window))
        assertFalse(SubtitleFrameGuard.samePage(active, old))
        assertTrue(SubtitleFrameGuard.samePage(active, active))
        assertTrue(SubtitleFrameGuard.samePage(null, active))
        assertTrue(SubtitleFrameGuard.samePage(active, null))
    }

    @Test fun selectedCellRejectsThePreviousCellsLateFrameEvenBeforeAttachment() {
        val previous = Any()
        val selected = Any()
        for (attached in listOf(false, true)) {
            fun allow(incoming: Any?) = SubtitleFrameGuard.acceptsRenderer(
                true, attached, SubtitleFrameGuard.samePage(selected, incoming))
            assertFalse(allow(previous))
            assertTrue(allow(selected))
            assertTrue(allow(null))
        }
        assertTrue(SubtitleFrameGuard.acceptsRenderer(true, false, SubtitleFrameGuard.samePage(null, selected)))
    }

    @Test fun rendererOnlySessionCanFollowAReplacementAfterDetachment() {
        assertFalse(SubtitleFrameGuard.acceptsRenderer(false, true, samePage = false))
        assertTrue(SubtitleFrameGuard.acceptsRenderer(false, false, samePage = false))
    }

    @Test fun attachmentSurvivesFirstTrackIdentificationButNeverSwitchesVideoPassOrKnownTrack() {
        fun accept(id: String, revision: Long, old: String, track: String) =
            SubtitleFrameGuard.acceptsAttachment("a", id, 4L, revision, old, track)
        assertTrue(accept("a", 4, "", "en"))
        assertTrue(accept("a", 4, "en", "en"))
        assertFalse(accept("b", 4, "", "en"))
        assertFalse(accept("a", 5, "", "en"))
        assertFalse(accept("a", 4, "ko", "en"))
        assertFalse(accept("a", 4, "ko", ""))
    }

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
