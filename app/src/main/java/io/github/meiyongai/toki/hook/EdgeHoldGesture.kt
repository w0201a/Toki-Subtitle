package io.github.meiyongai.toki.subtitle.hook

/** Starts only after the native left/right edge delegate confirms a hold. Coordinates are screen pixels. */
internal class EdgeHoldGesture(x: Float, y: Float, private val began: Long, private val step: Float,
    initialSpeed: Float = 2f, initiallyLocked: Boolean = false, initiallyReversed: Boolean = false) {
    enum class Change { NONE, RATE, LOCK, REVERSE }
    private val rates = listOf(1.5f, 2f, 3f)
    private var index = rates.indexOf(initialSpeed)
    private var anchorX = x
    private var anchorY = y
    private var horizontalDirection = 0
    private var immediate = !initiallyLocked
    var locked = initiallyLocked
        private set
    var reversed = initiallyReversed
        private set
    val speed: Float get() = rates[index]
    init { require(step.isFinite() && step > 0f && index >= 0) }

    fun move(x: Float, y: Float, now: Long): Change {
        if (!x.isFinite() || !y.isFinite() || now < began) return Change.NONE
        val dx = x - anchorX
        val dy = y - anchorY
        if (kotlin.math.abs(dy) >= step && kotlin.math.abs(dy) > kotlin.math.abs(dx) * 1.2f) {
            immediate = false
            val next = (index - (dy / step).toInt()).coerceIn(rates.indices)
            anchorX = x
            anchorY = y
            horizontalDirection = 0
            if (next == index) return Change.NONE
            index = next
            return Change.RATE
        }
        if (kotlin.math.abs(dx) < step || kotlin.math.abs(dx) < kotlin.math.abs(dy) * 1.2f) return Change.NONE
        val direction = if (dx > 0) 1 else -1
        // A long continuous horizontal drag is one decision. Returning a full step makes another.
        if (direction == horizontalDirection) {
            anchorX = x
            anchorY = y
            return Change.NONE
        }
        horizontalDirection = direction
        anchorX = x
        anchorY = y
        val reverse = immediate && now - began <= IMMEDIATE_MS && !locked
        immediate = false
        if (reverse) {
            reversed = true
            return Change.REVERSE
        }
        locked = !locked
        return Change.LOCK
    }

    fun rejectReverse() { reversed = false }
    companion object { const val IMMEDIATE_MS = 400L }
}

/** Media time follows elapsed playback time, independent of decoder throughput or skipped display frames. */
internal class ReversePlaybackClock(startMs: Long, now: Long, speed: Float) {
    private var origin = startMs
    private var epoch = now
    private var rate = speed
    init { require(startMs >= 0 && valid(speed)) }
    private fun valid(value: Float) = value == 1.5f || value == 2f || value == 3f
    fun position(now: Long): Long =
        (origin - ((now - epoch).coerceAtLeast(0) * rate.toDouble()).toLong()).coerceAtLeast(0)
    fun setSpeed(speed: Float, now: Long) {
        require(valid(speed))
        origin = position(now)
        epoch = now
        rate = speed
    }
}
