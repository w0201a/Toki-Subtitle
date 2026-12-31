package io.github.meiyongai.toki.subtitle.hook

import java.lang.reflect.Field
import java.lang.reflect.Modifier

/** The visible action owns availability. Only its verified delegate supplies the post. */
internal class PanoramaSaveBinding(
    action: Class<*>,
    activity: Class<*>,
    post: Class<*>,
    types: Map<Class<*>, String>,
    wrapper: Class<*>?,
    base: Class<*>?,
) {
    private val key = action.getMethod("key")
    private val enable = action.getMethod("enable")
    private class Fields(val key: String, val activity: Field, val post: Field)

    private fun Class<*>.field(name: String, expected: Class<*>) = declaredFields.singleOrNull {
        it.name == name && it.type == expected && !Modifier.isStatic(it.modifiers)
    }?.apply { isAccessible = true }

    private val fields = buildMap {
        for ((type, expected) in types) {
            if (!action.isAssignableFrom(type)) continue
            put(type, Fields(expected, type.field("LL", activity) ?: continue,
                type.field("LLJJIII", post) ?: continue))
        }
    }
    private val wrapperType = wrapper?.takeIf { base != null && it.superclass == base && action.isAssignableFrom(it) }
    private val wrapped = if (wrapperType != null) base?.field("LL", action) else null

    init {
        check(fields.isNotEmpty() && action.isInterface && key.returnType == String::class.java &&
            enable.returnType == Boolean::class.javaPrimitiveType)
    }

    private fun delegate(entry: Any): Any? = if (entry.javaClass == wrapperType) wrapped?.get(entry) else entry

    class Match(val entry: Any, val activity: Any, val post: Any, val photo: Boolean, val enabled: () -> Boolean)

    private fun bind(entry: Any, target: Any, f: Fields): Match? {
        if (key.invoke(entry) != f.key || key.invoke(target) != f.key) return null
        val screen = f.activity.get(target) ?: return null
        val item = f.post.get(target) ?: return null
        return Match(entry, screen, item, f.key == "save_photo") {
            try {
                delegate(entry) === target && key.invoke(entry) == f.key &&
                    f.activity.get(target) === screen && f.post.get(target) === item &&
                    enable.invoke(entry) == true && (entry === target || enable.invoke(target) == true)
            } catch (_: Exception) { false }
        }
    }

    /** Prefer the photo action only when both actions belong to the very same post and activity. */
    fun select(items: List<*>): Match? {
        try {
            var photo: Match? = null
            var generic: Match? = null
            for (entry in items) {
                val target = delegate(entry ?: continue) ?: continue
                val f = fields[target.javaClass] ?: continue
                val candidate = bind(entry, target, f) ?: return null
                val previous = photo ?: generic
                if (previous != null && (previous.post !== candidate.post || previous.activity !== candidate.activity)) return null
                if (candidate.photo) {
                    if (photo != null) return null
                    photo = candidate
                } else {
                    if (generic != null) return null
                    generic = candidate
                }
            }
            return (photo ?: generic)?.takeIf { it.enabled() }
        } catch (_: Exception) { return null }
    }
}
