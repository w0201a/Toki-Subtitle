package io.github.meiyongai.toki.subtitle.hook

import org.junit.Assert.*
import org.junit.Test

class SubtitleDisplayControllerTest {
    @Test fun aLongNativeLineAndPauseHaveNoWallClockExpiration() {
        val c=SubtitleDisplayController();c.select("v",1,"track")
        repeat(100){assertEquals("long sentence",c.native("v",1,"long sentence",true).text)}
        repeat(100){assertEquals("long sentence",c.frame().text)}
    }
    @Test fun timelineGapIsAuthoritativeAndNativeCannotTakeOver() {
        val c=SubtitleDisplayController();c.select("v",1,"t");c.native("v",1,"old",true)
        assertEquals("new",c.progress("v",1,true,CaptionTimeline.Cue(1000,3000,"new")).text)
        assertEquals("new",c.native("v",1,"old",true).text)
        assertEquals("",c.progress("v",1,true,null).text)
        assertEquals("",c.native("v",1,"old",true).text)
        assertEquals("timeline",c.frame().source)
    }
    @Test fun forwardSeekRewindLoopAndNeighbourFramesCannotRetainPreviousCue() {
        val c=SubtitleDisplayController();c.select("v",1,"t")
        c.progress("v",1,true,CaptionTimeline.Cue(0,1000,"first"))
        assertEquals("last",c.progress("v",1,true,CaptionTimeline.Cue(9000,10000,"last")).text)
        c.select("v",2,"t");assertEquals("",c.frame().text)
        c.native("v",1,"late previous pass",true);assertEquals("",c.frame().text)
        assertEquals("first",c.progress("v",2,true,CaptionTimeline.Cue(0,1000,"first")).text)
        assertEquals("first",c.native("neighbour",2,"wrong",true).text)
    }
    @Test fun trackAndVideoSwitchClearTimelineAndAcceptOnlyNewInput() {
        val c=SubtitleDisplayController();c.select("v",1,"a");c.progress("v",1,true,CaptionTimeline.Cue(0,1000,"old"))
        c.select("v",1,"b");assertEquals("",c.frame().text)
        assertEquals("fresh",c.native("v",1,"fresh",true).text)
        c.select("other",2,"c");assertEquals("",c.frame().text)
        assertEquals("",c.progress("v",1,true,CaptionTimeline.Cue(0,1000,"late")).text)
    }
    @Test fun emptyNativeFrameHidesAndUnavailableTimelineFallsBackToTheLatestNativeInput() {
        val c=SubtitleDisplayController();c.select("v",1,"t")
        c.native("v",1,"native",true);assertEquals("",c.native("v",1,"native",false).text)
        c.progress("v",1,true,CaptionTimeline.Cue(0,1000,"current"))
        c.native("v",1,"fresh native",true)
        assertEquals("fresh native",c.progress("v",1,false,null).text)
        assertEquals("native",c.frame().source)
    }

    @Test fun advancingRendererReleasesOnlyTheMatchingTimedLineBeforeTheNextTick() {
        val c = SubtitleDisplayController()
        val first = CaptionTimeline.Cue(0, 1000, "first")
        c.select("v", 2, "t")
        c.native("v", 2, "first", true)
        c.progress("v", 2, true, first)
        assertEquals("first", c.native("neighbour", 2, "", false).text)
        assertEquals("", c.native("v", 2, "", false).text)
        assertEquals("", c.progress("v", 2, true, first.copy()).text)
        assertEquals("second", c.native("v", 2, "second", true).text)
        assertEquals("second", c.progress("v", 2, true, first).text)
        assertEquals("", c.progress("v", 2, true, null).text)
        assertEquals("", c.native("v", 2, "late", true).text)
        assertEquals("first", c.progress("v", 2, true, CaptionTimeline.Cue(2000, 3000, "first")).text)
    }

    @Test fun differentlyWrappedNativeEndDoesNotLeaveThePreviousTimedCueOnScreen() {
        val cue = CaptionTimeline.Cue(1000, 2000, "one two")
        for (source in listOf("one\ntwo", "one  two", " one two ", "one\u00a0two", "one\r\ntwo")) {
            val c = SubtitleDisplayController()
            c.select("v", 1, "track")
            c.native("v", 1, source, true)
            c.progress("v", 1, true, cue)
            assertEquals("", c.native("v", 1, "", false).text)
            assertEquals("", c.progress("v", 1, true, cue.copy()).text)
            assertEquals("three", c.native("v", 1, "three", true).text)
            assertEquals("three", c.progress("v", 1, true, cue).text)
            assertEquals("", c.progress("v", 1, true, null).text)
            assertEquals("one two", c.progress("v", 1, true, cue.copy(startMs = 4000, endMs = 5000)).text)
        }
    }

    @Test fun formatOnlyRefreshPreservesTimedTextButDirectAdvanceUsesNewNativeText() {
        val c = SubtitleDisplayController()
        val cue = CaptionTimeline.Cue(100, 800, "one\ntwo")
        c.select("v", 1, "track")
        c.native("v", 1, "one two", true)
        c.progress("v", 1, true, cue)
        val same = c.native("v", 1, " one\u00a0two ", true)
        assertEquals("timeline", same.source)
        assertEquals(cue.text, same.text)
        assertEquals("next\nline", c.native("v", 1, "next\nline", true).text)
        assertEquals("next\nline", c.progress("v", 1, true, cue).text)
    }

    @Test fun endingADifferentLineCannotClearOrReplaceTheTimedLine() {
        val c = SubtitleDisplayController()
        c.select("v", 1, "track")
        c.native("v", 1, "one two!", true)
        c.progress("v", 1, true, CaptionTimeline.Cue(100, 800, "one two"))
        assertEquals("one two", c.native("v", 1, "", false).text)
        assertEquals("timeline", c.native("v", 1, "other", true).source)
    }
}
