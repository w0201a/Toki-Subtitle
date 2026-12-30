package io.github.meiyongai.toki.subtitle.hook

/** Pure playback state. No wall-clock expiration, views, transport or competing caption owners. */
internal class SubtitleDisplayController {
    data class Frame(val video:String,val pass:Long,val track:String,val text:String,val source:String,
        val startMs:Long?=null,val endMs:Long?=null)
    private var video="";private var pass=-1L;private var track=""
    private var native="";private var timelineReady=false;private var timeline:CaptionTimeline.Cue?=null
    // When the renderer has just advanced past the exact timed line on screen, do not
    // replay that line while awaiting the next progress callback. Gaps still own silence.
    private var endedCue: CaptionTimeline.Cue? = null
    // A late identifier for the same playing video is not a track replacement.
    fun completesTrack(id: String, revision: Long, identity: String): Boolean =
        video == id && pass == revision && track.isEmpty() && identity.isNotEmpty()

    fun select(video:String,pass:Long,track:String):Boolean {
        if(this.video==video&&this.pass==pass&&this.track==track)return false
        if (!completesTrack(video, pass, track)) native = ""
        this.video=video;this.pass=pass;this.track=track;timeline=null;timelineReady=false;endedCue=null;return true
    }
    fun native(video:String,pass:Long,text:String,visible:Boolean):Frame {
        if (video == this.video && pass == this.pass) {
            val next = if (visible) text else ""
            // The native renderer wraps the same line differently from the VTT track.
            // Compare only when the input changes. Preserve the original display text and
            // the exact timed cue so a later repetition at a different timestamp can play.
            val cue = timeline
            if (timelineReady && cue != null && native != next && native.isNotBlank()) {
                val previous = CaptionTimeline.normalize(native)
                if (previous.isNotEmpty() && previous == CaptionTimeline.normalize(cue.text) &&
                    previous != CaptionTimeline.normalize(next)) {
                    endedCue = cue
                }
            }
            native = next
        }
        return frame()
    }
    fun progress(video:String,pass:Long,ready:Boolean,cue:CaptionTimeline.Cue?):Frame {
        if(video==this.video&&pass==this.pass) {
            if (!ready || cue != endedCue) endedCue = null
            timelineReady=ready;timeline=if(ready)cue else null
            // A verified gap owns an empty frame; an unavailable/mismatched timeline falls back to current native input.
        }
        return frame()
    }
    fun frame():Frame=if(timelineReady && (endedCue == null || timeline != endedCue))Frame(video,pass,track,timeline?.text.orEmpty(),"timeline",timeline?.startMs,timeline?.endMs)
        else Frame(video,pass,track,native,"native")
}
