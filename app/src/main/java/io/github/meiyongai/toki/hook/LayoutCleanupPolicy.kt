package io.github.meiyongai.toki.subtitle.hook

import io.github.meiyongai.toki.subtitle.model.LayoutElement
import io.github.meiyongai.toki.subtitle.model.LayoutGroup
import io.github.meiyongai.toki.subtitle.provider.ConfigSnapshot
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.util.Locale
import java.util.WeakHashMap

/** Keep legacy cleanup keys functional while separating explicit bottom-search and template controls. */
internal object LayoutCleanupPolicy {
    fun bottomElement(tag: String?): LayoutElement? =
        tag?.let { LayoutElement.navigation(LayoutGroup.BOTTOM, it) }

    // Dynamic switches only apply to the original area and a previously unclassified tag.
    // Protect structural/navigation aliases even if the host changes their spelling.
    private val reserved = setOf(
        "back", "return", "close", "dismiss", "cancel", "setting", "settings", "menu", "root",
        "container", "navigation", "navbar", "tabbar", "toolbar", "profile", "account",
        "user", "login", "inbox", "notification", "notifications", "search", "foryou"
    )
    private val boundary = Regex("(?<=[a-z0-9])(?=[A-Z])|[_.-]+")

    fun dynamicKey(area: String, tag: String?): String? {
        if (tag == null || !CleanupDiscovery.valid(area, tag)) return null
        val known = when (area) {
            "top" -> LayoutElement.navigation(LayoutGroup.TOP, tag)
            "toolbar" -> LayoutElement.toolbar(tag)
            "bottom" -> bottomElement(tag)
            else -> return null
        }
        if (known != null) return null
        val parts = tag.split(boundary).map { it.lowercase(Locale.ROOT) }
        if (parts.any { it in reserved } || parts.joinToString("") in reserved + setOf("home", "homepage")) return null
        return tag
    }

    fun hiddenTab(tag: String, hidden: Set<LayoutElement>, selected: (String, String) -> Boolean): Boolean {
        val known = LayoutElement.navigation(LayoutGroup.TOP, tag)
        if (known != null) return known in hidden
        val key = dynamicKey("top", tag) ?: return false
        return selected("top", key)
    }

    // An inherited lifecycle method may also receive siblings. Its root belongs to the host,
    // even if a changed implementation exposes that same root through the target field.
    fun childTarget(field: Field, receiver: Any?, root: Any?): Any? {
        if (!field.declaringClass.isInstance(receiver)) return null
        return field.get(receiver)?.takeUnless { it === root }
    }

    /** 热启用时已有的图标数据可能缺少标签，头像也可能暂时没有关注控件。 */
    inline fun <T : Any> bindIfPresent(view: T?, element: LayoutElement?, bind: (T, LayoutElement) -> Unit): Boolean {
        if (view == null || element == null) return false
        bind(view, element)
        return true
    }

    fun hidden(element: LayoutElement, config: ConfigSnapshot?): Boolean {
        if (config == null) return false
        if (config.boolean(element.key)) return true
        element.aggregate?.let { if (config.boolean(it.key)) return true }
        return when (element) {
            LayoutElement.BOTTOM_SEARCH_RECOMMENDATIONS -> config.boolean(LayoutElement.SEARCH_LABEL.key)
            LayoutElement.VIDEO_TEMPLATE -> config.boolean(LayoutElement.CREATION_BUTTONS.key)
            else -> false
        }
    }
}

/** A follow button can change on rebind, or be recycled by a different avatar. Caller holds the gate lock. */
internal class FollowBindings<T : Any>(private val release: (T) -> Unit) {
    private val targets = WeakHashMap<T, WeakReference<Any>>()

    fun update(owner: Any, target: T?) {
        for ((view, previous) in targets.toList()) {
            if (view !== target && previous.get() === owner) {
                targets.remove(view)
                release(view)
            }
        }
        if (target != null) targets[target] = WeakReference(owner)
    }

    fun clear() {
        val bound = targets.keys.toList()
        targets.clear()
        bound.forEach(release)
    }
}

/** Weak keys keep only the last validated binding per view. Caller holds the visibility gate lock. */
internal class DynamicLayoutBindings<T : Any>(
    private val selected: (String, String) -> Boolean,
    private val visibility: (T, Boolean) -> Unit
) {
    private class Binding(val area: String, val tag: String, var hidden: Boolean)
    private val entries = WeakHashMap<T, Binding>()
    private var ready = false

    fun bind(view: T, area: String?, tag: String?) {
        val old = entries.remove(view)
        val key = area?.let { LayoutCleanupPolicy.dynamicKey(it, tag) }
        val hide = ready && area != null && key != null && selected(area, key)
        if (area != null && key != null) entries[view] = Binding(area, key, hide)
        if (hide != (old?.hidden == true)) visibility(view, hide)
    }

    fun refresh(available: Boolean) {
        ready = available
        for ((view, binding) in entries.toList()) {
            val hide = ready && selected(binding.area, binding.tag)
            if (hide != binding.hidden) {
                binding.hidden = hide
                visibility(view, hide)
            }
        }
    }

    fun clear() {
        refresh(false)
        entries.clear()
    }
}
