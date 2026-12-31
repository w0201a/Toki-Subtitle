package io.github.meiyongai.toki.subtitle.hook

import android.view.View
import android.widget.TextView
import java.lang.ref.WeakReference
import java.lang.reflect.Modifier
import java.util.WeakHashMap

/**
 * 47.6.3 classes8.dex, installed only after CommentPageCodeGate verification.
 * Both CommentItemCell and CommentSecondaryItemCell call these base implementations
 * for normal and payload binds. J6 reads the live PowerCell item, including replies.
 */
internal class CommentCellContract(loader: ClassLoader, comment: Class<*>,
    private val toggle: (Any, Boolean) -> Unit) {
    private val base = loader.loadClass("com.ss.android.ugc.aweme.commentv2.commentlist.powercell.BaseCommentCell")
    private val item = loader.loadClass("X.0FFQ")
    private val aweme = loader.loadClass("com.ss.android.ugc.aweme.feed.model.Aweme")
    private fun method(name: String, result: Class<*>, vararg params: Class<*>) =
        base.getDeclaredMethod(name, *params).apply {
            check(returnType == result && !Modifier.isStatic(modifiers))
            isAccessible = true
        }
    val bindings = listOf(method("s7", Void.TYPE, item), method("t7", Void.TYPE, item, List::class.java))
    val unbind = method("unBind", Void.TYPE)
    private val current = method("J6", comment)
    private val video = method("p6", aweme)
    private val aid = aweme.getMethod("getAid").apply { check(returnType == String::class.java) }
    private val body = base.getDeclaredField("LLLF").apply {
        check(TextView::class.java.isAssignableFrom(type))
        isAccessible = true
    }
    private val restore = method("C8", Void.TYPE, String::class.java)
    private val draw = base.getDeclaredMethod("H8", base, CharSequence::class.java, String::class.java,
        Boolean::class.javaPrimitiveType, Int::class.javaPrimitiveType).apply {
        check(Modifier.isStatic(modifiers) && returnType == Void.TYPE)
        isAccessible = true
    }

    fun model(cell: Any): Any? = current.invoke(cell)
    fun bodyReady(cell: Any): Boolean {
        val view = body.get(cell) as? TextView ?: return false
        return view.visibility == View.VISIBLE && !view.text.isNullOrBlank()
    }
    // 47.6.3 X.0F8I keeps the full and collapsed renderings separately. Do not
    // infer ownership from a common prefix, localized expand text or an ellipsis.
    private val folded = runCatching {
        val type = loader.loadClass("X.0F8I")
        val collapsed = type.getDeclaredMethod("getCollapsed").apply { check(returnType == Boolean::class.javaPrimitiveType) }
        val full = type.getDeclaredMethod("getOriginalText").apply { check(returnType == CharSequence::class.java) }
        val short = type.getDeclaredField("LLLLII").apply {
            check(this.type == CharSequence::class.java && !Modifier.isStatic(modifiers))
            isAccessible = true
        }
        fun matches(view: TextView, expected: String, visible: String): Boolean =
            type.isInstance(view) && collapsed.invoke(view) == true &&
                short.get(view)?.toString() == visible && full.invoke(view)?.toString() == expected
        ::matches
    }.getOrNull()

    fun showing(cell: Any, text: String): Boolean {
        val view = body.get(cell) as? TextView ?: return false
        val visible = view.text?.toString() ?: return false
        if (visible == text) return true
        return visible.isNotBlank() && folded?.invoke(view, text, visible) == true
    }
    fun video(cell: Any): String? = video.invoke(cell)?.let { aid.invoke(it) as? String }

    private val markers = WeakHashMap<Any, CommentTranslationBadge>()
    fun markTranslated(cell: Any, text: String?) = mark(cell, text, true)
    fun markOriginal(cell: Any, source: String) = mark(cell, source, false)

    private fun mark(cell: Any, text: String?, translated: Boolean) {
        val old = markers[cell]
        val view = if (text == null) null else body.get(cell) as? TextView
        if (view != null && view.visibility == View.VISIBLE && text != null && showing(cell, text)) {
            if (old?.attachedTo(view) == true && old.translated == translated) return
            old?.detach()
            markers.remove(cell)
            val target = WeakReference(cell)
            CommentTranslationBadge.attach(view, translated) {
                target.get()?.let { toggle(it, translated) }
            }?.let { markers[cell] = it }
        } else {
            markers.remove(cell)?.detach()
        }
    }

    fun clearMarkers() {
        markers.values.toList().forEach { it.detach() }
        markers.clear()
    }

    // A normal C8 restore can select the cached translation again. An explicit
    // "see original" uses the native original-text renderer, including its spans.
    fun showSource(cell: Any, expectedModel: Any, previous: String, source: String): Boolean {
        if (model(cell) !== expectedModel || !bodyReady(cell) || !showing(cell, previous)) return false
        draw.invoke(null, cell, source, null, false, 0)
        return showing(cell, source)
    }

    fun render(cell: Any, expectedModel: Any, previous: String?, text: String?): Boolean {
        if (model(cell) !== expectedModel) return false
        val view = body.get(cell) as? TextView ?: return false
        val visible = view.text?.toString() ?: return false
        if (visible.isBlank() || view.visibility != View.VISIBLE) return false
        if (previous != null && !showing(cell, previous)) return false
        if (text == null) {
            restore.invoke(cell, null as Any?)
        } else {
            if (showing(cell, text)) return false
            // Native translated-text path. The true flag skips original-language span offsets.
            draw.invoke(null, cell, text, null, true, 0)
        }
        return true
    }
}
