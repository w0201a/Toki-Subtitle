package io.github.meiyongai.toki.subtitle.hook

import android.view.View
import android.widget.TextView
import java.lang.reflect.Modifier

/**
 * 47.6.3 classes8.dex, installed only after CommentPageCodeGate verification.
 * Both CommentItemCell and CommentSecondaryItemCell call these base implementations
 * for normal and payload binds. J6 reads the live PowerCell item, including replies.
 */
internal class CommentCellContract(loader: ClassLoader, comment: Class<*>) {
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
    fun showing(cell: Any, text: String): Boolean = (body.get(cell) as? TextView)?.text?.toString() == text
    fun video(cell: Any): String? = video.invoke(cell)?.let { aid.invoke(it) as? String }

    fun render(cell: Any, expectedModel: Any, previous: String?, text: String?): Boolean {
        if (model(cell) !== expectedModel) return false
        val view = body.get(cell) as? TextView ?: return false
        val visible = view.text?.toString() ?: return false
        if (visible.isBlank() || view.visibility != View.VISIBLE) return false
        if (previous != null && visible != previous) return false
        if (text == null) {
            restore.invoke(cell, null as Any?)
        } else {
            if (visible == text) return false
            // Native translated-text path. The true flag skips original-language span offsets.
            draw.invoke(null, cell, text, null, true, 0)
        }
        return true
    }
}
