package io.github.meiyongai.toki.subtitle.hook

import io.github.meiyongai.toki.subtitle.hook.VideoLoudnessScope.Stereo
import org.junit.Assert.*
import org.junit.Test

class VideoLoudnessScopeTest {
    private val a = Any()
    private val b = Any()
    private val raw = Stereo(.8f, .4f)
    private val writes = mutableMapOf<Any, Stereo>()
    private val scope = VideoLoudnessScope { engine, level -> writes[engine] = level }
    private val loud = raw.scaled(VideoLoudnessScope.gain(-10.0))

    @Test fun switchingInPlaceAlsoUpdatesThePreloadedPlayer() {
        scope.bind(a, "1", raw, -10.0)
        scope.bind(b, "2", raw, -8.0)
        assertTrue(writes.isEmpty())
        scope.configure(true)
        assertEquals(loud, writes[a])
        assertEquals(raw.scaled(VideoLoudnessScope.gain(-8.0)), writes[b])
        scope.configure(false)
        assertEquals(raw, writes[a])
        assertEquals(raw, writes[b])
    }

    @Test fun rapidSwipeBackRejectsBothEarlierGenerations() {
        scope.configure(true)
        val first = scope.bind(a, "A", raw, -10.0)
        val second = scope.bind(a, "B", raw, -16.0)
        scope.bind(a, "A", raw, null)
        scope.prepared(a, "A", first, -14.0)
        scope.prepared(a, "B", second, -11.0)
        assertEquals(loud, writes[a])
    }

    @Test fun cacheResumeCanChangeVideosWithoutPreparingAgain() {
        scope.configure(true)
        scope.bind(a, "1", raw, -10.0)
        scope.bind(b, "2", raw, -14.0)
        scope.playing(b, "1")
        assertEquals(loud, writes[b])
        scope.playing(b, "unknown")
        assertEquals(raw, writes[b])
    }

    @Test fun lateMetadataOnlyUpdatesTheSameEngineAndVideo() {
        scope.configure(true)
        val ticket = scope.bind(a, "1", raw, null)
        scope.prepared(b, "1", ticket, -14.0)
        scope.prepared(a, "2", ticket, -13.0)
        assertTrue(writes.isEmpty())
        scope.prepared(a, "1", ticket, -10.0)
        assertEquals(loud, writes[a])
    }

    @Test fun repeatedWritesAndPlaybackNeverCompound() {
        scope.configure(true)
        scope.bind(a, "1", raw, -10.0)
        repeat(100) {
            scope.volume(a, raw) { assertEquals(loud, it) }
            scope.playing(a, "1")
            assertEquals(loud, writes[a])
        }
        scope.configure(false)
        assertEquals(raw, writes[a])
    }

    @Test fun muteBalanceAndLiveVolumeChangesSurviveDisable() {
        scope.volume(a, Stereo(0f, 0f)) { assertEquals(0f, it.left) }
        scope.configure(true)
        scope.bind(a, "1", raw, -10.0)
        assertTrue(writes.isEmpty())
        val muted = Stereo(0f, .25f)
        scope.volume(a, muted) { assertEquals(0f, it.left); assertTrue(it.right < .25f) }
        scope.configure(false)
        assertEquals(muted, writes[a])
    }

    @Test fun unmeasuredSourcesDoNotInheritThePreviousGain() {
        scope.configure(true)
        scope.bind(a, "1", raw, -10.0)
        scope.bind(a, "unknown", raw, Double.NaN)
        assertEquals(raw, writes[a])
        scope.bind(a, null, raw, -10.0)
        assertEquals(raw, writes[a])
    }

    @Test fun releasingBeforeAToggleOrCompletionDoesNotTouchTheEngine() {
        val ticket = scope.bind(a, "1", raw, -10.0)
        scope.release(a)
        scope.configure(true)
        scope.prepared(a, "1", ticket, -8.0)
        scope.playing(a, "1")
        assertTrue(writes.isEmpty())
    }

    @Test fun outputCallbackCannotBecomeTheDryVolume() {
        val levels = mutableListOf<Stereo>()
        lateinit var nested: VideoLoudnessScope
        nested = VideoLoudnessScope { engine, value -> nested.volume(engine, value) { levels.add(it) } }
        nested.bind(a, "1", raw, -10.0)
        nested.configure(true)
        nested.configure(false)
        assertEquals(listOf(loud, raw), levels)
    }

    @Test fun boundedGainAndPeakProtectionRespectStereo() {
        assertEquals(.31623f, VideoLoudnessScope.gain(-10.0), .00001f)
        val quiet = raw.scaled(VideoLoudnessScope.gain(-42.0))
        assertEquals(1f, quiet.left, .00001f)
        assertEquals(.5f, quiet.right, .00001f)
        assertEquals(1.5849f, VideoLoudnessScope.gain(-42.0), .0001f)
        assertEquals(.19953f, VideoLoudnessScope.gain(-1.0), .00001f)
        assertEquals(1f, VideoLoudnessScope.gain(Double.POSITIVE_INFINITY))
        assertEquals(1f, VideoLoudnessScope.gain(0.0))
    }

    @Test fun liveAndOtherUnsupportedPlayersStayOut() {
        assertTrue(VideoLoudnessScope.vod("TT_HARDWARE"))
        assertFalse(VideoLoudnessScope.vod("LIVE"))
        assertFalse(VideoLoudnessScope.vod(null))
    }

    @Test fun missingMetadataCanArriveOnAPreloadOfTheSameVideo() {
        scope.bind(a, "a", raw, null)
        scope.bind(b, "a", raw, -10.0)
        scope.configure(true)
        assertEquals(loud, writes[a])
        scope.bind(a, "b", raw, null)
        scope.bind(b, "b", raw, -10.0)
        scope.playing(a, "b")
        assertEquals(loud, writes[a])
        scope.bind(a, "a", raw, -20.0)
        scope.bind(b, "a", raw, -10.0)
        scope.playing(a, "a")
        assertEquals(raw, writes[a])
    }

    @Test fun newlyResolvedIdMustBelongToCurrentBinding() {
        scope.configure(true)
        val stale = scope.bind(a, null, raw, null)
        val current = scope.bind(a, null, raw, null)
        scope.prepared(a, "old", stale, -10.0)
        assertTrue(writes.isEmpty())
        scope.prepared(a, "new", current, -10.0)
        assertEquals(loud, writes[a])
    }

    @Test fun playingVideoGetsPreloadMeasurementWithoutAnotherPlayOrSwipe() {
        scope.configure(true)
        scope.bind(a, "1", raw, null)
        scope.playing(a, "1")
        scope.bind(b, "1", raw, -10.0)
        assertEquals(loud, writes[a])
        scope.configure(false)
        assertEquals(raw, writes[a])
    }

    @Test fun lateMetadataOnSecondPlayerRefreshesOnlyTheUnmeasuredPeer() {
        scope.configure(true)
        scope.bind(a, "1", raw, null)
        val ticket = scope.bind(b, "1", raw, null)
        scope.prepared(b, "1", ticket, -10.0)
        assertEquals(loud, writes[a])
        scope.bind(a, "1", raw, -20.0)
        scope.prepared(b, "1", ticket, -13.0)
        assertEquals(raw, writes[a])
    }

    @Test fun rapidSwitchMuteAndReleaseAreRespectedOnPeerMeasurement() {
        scope.configure(true)
        scope.bind(a, "1", raw, null)
        val old = scope.bind(b, "1", raw, null)
        scope.bind(a, "2", raw, null)
        scope.prepared(b, "1", old, -10.0)
        assertNull(writes[a])
        val mute = Stereo(0f, 0f)
        scope.volume(a, mute) { assertEquals(mute, it) }
        scope.bind(b, "2", raw, -11.0)
        assertNull(writes[a])
        scope.release(a)
        scope.bind(b, "2", raw, -14.0)
        assertNull(writes[a])
    }
}
