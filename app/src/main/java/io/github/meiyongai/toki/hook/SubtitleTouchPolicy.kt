package io.github.meiyongai.toki.subtitle.hook

/** Hit testing stays within the player even for very short or single-line captions. */
internal object SubtitleTouchPolicy {
    fun contains(x: Float, y: Float, left: Int, top: Int, width: Int, height: Int,
        hostWidth: Int, hostHeight: Int, density: Float): Boolean {
        if (width <= 0 || height <= 0 || x < 0 || y < 0 || x >= hostWidth || y >= hostHeight) return false
        val padX = ((48f * density - width) / 2f).coerceAtLeast(0f)
        val padY = ((48f * density - height) / 2f).coerceAtLeast(0f)
        return x >= left - padX && x <= left + width + padX && y >= top - padY && y <= top + height + padY
    }

    // A partly clipped caption must not intercept the neighbouring video's touch area.
    fun visibleHit(x: Float, y: Float, left: Int, top: Int, right: Int, bottom: Int,
        visibleLeft: Int, visibleTop: Int, visibleRight: Int, visibleBottom: Int): Boolean =
        x >= visibleLeft && x < visibleRight && y >= visibleTop && y < visibleBottom &&
            left < visibleRight && right > visibleLeft && top < visibleBottom && bottom > visibleTop

    fun moved(dx: Float, dy: Float, slop: Int) = kotlin.math.hypot(dx, dy) > slop

    /** A cue may reflow or end while a finger is down. Only a change of the mounted page ends capture. */
    class Capture(private val page: Any) {
        var moved = false
            private set

        fun owns(currentPage: Any?) = page === currentPage
        fun canHold(currentPage: Any?) = !moved && owns(currentPage)

        // Decide on release. A slow drag can start after the long-press timeout.
        fun openOnRelease(currentPage: Any?, durationMs: Long, timeoutMs: Int): Boolean =
            canHold(currentPage) && durationMs >= timeoutMs

        fun move(dx: Float, dy: Float, slop: Int): Boolean {
            if (moved || !SubtitleTouchPolicy.moved(dx, dy, slop)) return false
            moved = true
            return true
        }
    }
}
