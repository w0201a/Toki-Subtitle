package io.github.meiyongai.toki.subtitle.hook

/** Only the current page may keep a renderer suppressed between cues. */
internal object SubtitleFrameGuard {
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
