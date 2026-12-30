package io.github.meiyongai.toki.subtitle.hook

/** Only the current page may keep a renderer suppressed between cues. */
internal object SubtitleFrameGuard {
    // A late renderer can be the first attached anchor. Once a page is attached,
    // only callbacks from its own window may change the current caption.
    fun acceptsWindow(attachedPageRoot: Any?, rendererRoot: Any): Boolean =
        attachedPageRoot == null || attachedPageRoot === rendererRoot

    // The same video can be bound in two neighbouring cells of a single window.
    // A renderer without a proven cell may still supply the first frame during attach.
    fun samePage(selected: Any?, incoming: Any?): Boolean =
        selected == null || incoming == null || selected === incoming

    // A player selection takes effect before its cell is attached. Only a renderer-only
    // session can follow another known cell after its previous anchor has detached.
    fun acceptsRenderer(playerSelected: Boolean, anchorAttached: Boolean, samePage: Boolean): Boolean =
        samePage || (!playerSelected && !anchorAttached)

    fun acceptsAttachment(video: String, currentVideo: String, pass: Long, currentPass: Long,
                          track: String, currentTrack: String): Boolean =
        video.isNotBlank() && video == currentVideo && pass == currentPass &&
            (track.isEmpty() || track == currentTrack)

    fun keepDuringGap(pageVisible: Boolean, timelineGap: Boolean, styled: Boolean,
        ownsRenderer: Boolean, singleOwner: Boolean, timelineSource: Boolean, state: String): Boolean {
        if (!pageVisible) return false
        if (singleOwner && timelineGap) return true
        if (!styled || !ownsRenderer || (timelineSource && !singleOwner)) return false
        return state == "EXPANDED" || state == "HIDDEN"
    }

    // A host animation can write a new nonzero value after the previous pre-draw.
    fun nativeAlpha(saved: Float?, current: Float): Float =
        if (current != 0f || saved == null) current else saved
}
