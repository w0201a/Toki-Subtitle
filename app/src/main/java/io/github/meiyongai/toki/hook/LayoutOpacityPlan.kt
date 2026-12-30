package io.github.meiyongai.toki.subtitle.hook

import io.github.meiyongai.toki.subtitle.model.LayoutElement
import io.github.meiyongai.toki.subtitle.model.LayoutGroup
import io.github.meiyongai.toki.subtitle.provider.ConfigSnapshot

/** A specific override wins over an aggregate and then the actual screen region. */
internal data class LayoutOpacityPlan(
    val groups: Map<LayoutGroup, Float> = LayoutGroup.entries.associateWith { 1f },
    val items: Map<LayoutElement, Float> = emptyMap(),
    val fadeSeconds: Map<LayoutElement, Int> = emptyMap()
) {
    init {
        require(fadeSeconds.all { (item, seconds) -> item.supportsOpacity && seconds in 1..30 })
        require(groups.keys == LayoutGroup.entries.toSet())
        require((groups.values + items.values).all { it.isFinite() && it in 0f..1f })
    }

    fun factor(group: LayoutGroup, element: LayoutElement?): Float {
        var item = element
        while (item != null) {
            items[item]?.let { return it }
            item = item.opacityParent
        }
        return groups.getValue(group)
    }

    /** A duration belongs to one component. Only the minimum opacity follows inheritance. */
    fun faded(minimum: Float, element: LayoutElement?, elapsedMs: Long): Float {
        val duration = (fadeSeconds[element] ?: return minimum) * 1000L
        if (elapsedMs >= duration) return minimum
        val fraction = elapsedMs.coerceAtLeast(0).toFloat() / duration
        return 1f - (1f - minimum) * fraction
    }

    companion object {
        fun from(snapshot: ConfigSnapshot?): LayoutOpacityPlan {
            if (snapshot == null) return LayoutOpacityPlan()
            fun read(key: String, enabled: String): Float? = if (!snapshot.boolean(enabled)) null else
                snapshot.string(key)?.toIntOrNull()?.takeIf { it in 0..100 }?.div(100f)
            return LayoutOpacityPlan(LayoutGroup.entries.associateWith { read(it.opacityKey, it.opacityEnabledKey) ?: 1f },
                LayoutElement.entries.mapNotNull { item ->
                    if (!item.supportsOpacity) null else read(item.opacityKey, item.opacityEnabledKey)?.let { item to it }
                }.toMap(),
                LayoutElement.entries.mapNotNull { item ->
                    if (!item.supportsOpacity) null else snapshot.string(item.fadeSecondsKey)?.toIntOrNull()
                        ?.takeIf { it in 1..30 }?.let { item to it }
                }.toMap())
        }

        /** Only descend on paths to nested targets. Split a dim parent when a child needs to be brighter. */
        fun <V : Any> distribute(targets: Map<V, Float>, parent: (V) -> V?, children: (V) -> List<V>): Map<V, Float> {
            val result = mutableMapOf<V, Float>()
            val paths = mutableMapOf<V, MutableSet<V>>()
            val roots = mutableSetOf<V>()
            for (target in targets.keys) {
                var below = target
                var above = parent(below)
                while (above != null && above !in targets) { below = above; above = parent(below) }
                if (above == null) roots.add(target) else {
                    var child = target
                    while (child != above) {
                        val p = parent(child) ?: break
                        paths.getOrPut(p) { mutableSetOf() }.add(child)
                        child = p
                    }
                }
            }
            val maximum = mutableMapOf<V, Float>()
            fun measure(view: V, inherited: Float): Float {
                val own = targets[view] ?: inherited
                val brightest = maxOf(own, paths[view]?.maxOfOrNull { measure(it, own) } ?: 0f)
                maximum[view] = brightest
                return brightest
            }
            fun assign(view: V, inherited: Float, applied: Float) {
                val own = targets[view] ?: inherited
                val peak = maximum[view] ?: own
                val split = peak > own
                val next = if (split) applied else own
                val local = if (applied == 0f) 1f else (next / applied).coerceIn(0f, 1f)
                if (local != 1f) result[view] = local
                if (split) children(view).forEach { assign(it, own, next) }
                else paths[view]?.forEach { assign(it, own, next) }
            }
            roots.forEach { measure(it, 1f); assign(it, 1f, 1f) }
            return result
        }
    }
}
