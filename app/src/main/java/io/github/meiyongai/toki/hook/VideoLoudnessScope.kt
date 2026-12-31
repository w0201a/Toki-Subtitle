package io.github.meiyongai.toki.subtitle.hook

import java.lang.ref.WeakReference
import kotlin.math.pow

/** Per-engine dry levels are never reconstructed from a previously scaled output. */
internal class VideoLoudnessScope(private val output: (Any, Stereo) -> Unit) {
    data class Stereo(val left: Float, val right: Float) {
        fun valid() = left in 0f..1f && right in 0f..1f
        fun scaled(gain: Float): Stereo {
            if (!valid() || gain == 1f) return this
            val high = maxOf(left, right)
            if (high == 0f) return this
            val factor = minOf(gain, 1f / high)
            return Stereo((left * factor).coerceAtMost(1f), (right * factor).coerceAtMost(1f))
        }
    }

    private class Player(engine: Any, var dry: Stereo) {
        val ref = WeakReference(engine)
        var source: String? = null
        var generation = 0L
        var gain = 1f
        var measuredHere = false
        var applied = dry
        var released = false
    }

    private val players = ArrayList<Player>()
    private val recent = LinkedHashMap<String, Float>(32, 0.75f, true)
    private val writing = ThreadLocal<Any>()
    @Volatile private var enabled = false

    private fun player(engine: Any, initial: Stereo? = null): Player? = synchronized(players) {
        players.removeAll { it.ref.get() == null }
        players.firstOrNull { it.ref.get() === engine }
            ?: initial?.let { Player(engine, it).also(players::add) }
    }

    // Config changes, host writes and binding all serialize on that player alone.
    private fun apply(p: Player, engine: Any, force: Boolean = false) {
        if (p.released || !p.dry.valid()) return
        if (enabled && !p.measuredHere && p.source != null) {
            synchronized(recent) { recent[p.source] }?.let { p.gain = it }
        }
        val target = if (enabled) p.dry.scaled(p.gain) else p.dry
        if (target == p.applied && !force) return
        val previous = writing.get()
        try {
            writing.set(engine)
            output(engine, target)
            p.applied = target
        } finally {
            if (previous == null) writing.remove() else writing.set(previous)
        }
    }

    fun configure(on: Boolean) {
        enabled = on
        for (p in synchronized(players) { players.toList() }) synchronized(p) {
            p.ref.get()?.let { apply(p, it) }
        }
    }

    fun bind(engine: Any, id: String?, dry: Stereo, loudness: Double?): Long {
        val p = checkNotNull(player(engine, dry))
        var published: String? = null
        val ticket = synchronized(p) {
            if (p.released) return -1L
            val key = id?.takeIf { it.length in 1..128 && it.isNotBlank() && it != "0" }
            p.generation++
            p.source = key
            p.measuredHere = key != null && measured(loudness)
            p.gain = when {
                key == null -> 1f
                measured(loudness) -> gain(loudness!!).also { remember(key, it); published = key }
                else -> synchronized(recent) { recent[key] } ?: 1f
            }
            apply(p, engine)
            p.generation
        }
        published?.let { refreshUnmeasured(p, it) }
        return ticket
    }

    // A preloader can be the first to see a measurement for a video already playing.
    // Never lock two players at once. Recheck identity under the destination lock,
    // then use the newest cached value instead of replaying an older callback.
    private fun refreshUnmeasured(origin: Player, id: String) {
        if (!enabled) return
        val others = synchronized(players) { players.filter { it !== origin } }
        for (other in others) synchronized(other) {
            if (enabled && !other.released && !other.measuredHere && other.source == id)
                other.ref.get()?.let { apply(other, it) }
        }
    }

    private fun remember(id: String, gain: Float) = synchronized(recent) {
        recent[id] = gain
        if (recent.size > 96) recent.remove(recent.keys.first())
    }

    fun prepared(engine: Any, id: String?, generation: Long, loudness: Double?) {
        val p = player(engine) ?: return
        val published = synchronized(p) {
            if (p.released || id.isNullOrBlank() || id == "0" || id.length > 128 || generation != p.generation) return
            if (p.source != null && p.source != id) return
            p.source = id
            if (measured(loudness)) {
                p.gain = gain(loudness!!)
                p.measuredHere = true
                remember(id, p.gain)
            }
            apply(p, engine)
            if (measured(loudness)) id else null
        }
        published?.let { refreshUnmeasured(p, it) }
    }

    fun playing(engine: Any, id: String?) {
        val p = player(engine) ?: return
        synchronized(p) {
            if (p.released) return
            if (id != p.source) {
                p.generation++
                p.source = id
                p.measuredHere = false
                p.gain = synchronized(recent) { recent[id] } ?: 1f
            }
            apply(p, engine, force = enabled && p.gain != 1f)
        }
    }

    fun <T> volume(engine: Any, dry: Stereo, write: (Stereo) -> T): T {
        if (writing.get() === engine) return write(dry)
        val p = checkNotNull(player(engine, dry))
        return synchronized(p) {
            if (p.released) return write(dry)
            val target = if (enabled) dry.scaled(p.gain) else dry
            val result = write(target)
            p.dry = dry
            p.applied = target
            result
        }
    }

    fun release(engine: Any) {
        val p = player(engine) ?: return
        synchronized(p) { p.released = true }
        synchronized(players) { players.remove(p) }
    }

    companion object {
        fun measured(value: Double?) = value != null && value in -60.0..-0.1
        // Target -20 LUFS. Limit attenuation and boost, keeping quiet material quiet if
        // there is no digital headroom. Silence, missing data and sentinels pass through.
        fun gain(lufs: Double): Float = if (!measured(lufs)) 1f else
            10.0.pow((-20.0 - lufs).coerceIn(-14.0, 4.0) / 20.0).toFloat()
        fun vod(type: String?) = type == "TT" || type == "TT_HARDWARE" || type == "TT_IJK_ENGINE"
    }
}
