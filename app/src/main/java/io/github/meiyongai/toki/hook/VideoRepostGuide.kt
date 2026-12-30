package io.github.meiyongai.toki.subtitle.hook

import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView

/** The repost variants share tv_upvote. Never use it alone to hide repost information. */
internal object VideoRepostGuide {
    fun target(guide: View, id: (View) -> String?): View? {
        if (guide !is ViewGroup || id(guide) != "wb_guide" || guide.childCount != 1) return null
        val touch = guide.getChildAt(0) as? ViewGroup ?: return null
        if (id(touch) != "v_touch_area" || touch.childCount != 1) return null
        val label = touch.getChildAt(0) as? TextView ?: return null
        if (id(label) != "tv_upvote") return null
        val frame = guide.parent as? ViewGroup ?: return null
        val slot = frame.parent as? ViewGroup ?: return null
        val stack = slot.parent as? ViewGroup ?: return null
        if (id(slot) != "ey3" || id(stack) != "ljh" || frame.childCount != 3) return null
        val siblings = (0 until frame.childCount).map(frame::getChildAt).filter { it !== guide }
        if (siblings.map(id).toSet() != setOf("wb_info_opt", "uhh")) return null
        // A dedicated slot can collapse its gap. On reuse leave other repost information intact.
        return if (slot.childCount == 1 && siblings.all { it.visibility == View.GONE }) slot else guide
    }

    // The static attribution and the scrolling avatar / note are different alternatives
    // inside hrp. A repost prompt or a shared text ID alone is never attribution.
    fun attribution(
        carousel: View,
        id: (View) -> String?,
        type: (View) -> String = { it.javaClass.name }
    ): List<View> {
        if (carousel !is ViewGroup || id(carousel) != "uhh" || type(carousel) != "X.0AQt") return emptyList()
        val frame = carousel.parent as? ViewGroup ?: return emptyList()
        val slot = frame.parent as? ViewGroup ?: return emptyList()
        val stack = slot.parent as? ViewGroup ?: return emptyList()
        if (id(slot) != "ey3" || id(stack) != "ljh" || frame.childCount != 3) return emptyList()
        val guide = frame.getChildAt(0)
        val info = frame.getChildAt(1)
        if (frame.getChildAt(2) !== carousel || id(guide) != "wb_guide" || type(guide) != "X.0AOQ" ||
            id(info) != "wb_info_opt" || type(info) != "X.0AP4") return emptyList()
        return listOf(info, carousel)
    }

    // 47.6.3, classes6 + classes12. The carousel reuses two pages. A hidden page can
    // become current without another layout pass, so bind both dedicated prompt views.
    fun notePrompts(
        carousel: View,
        id: (View) -> String?,
        type: (View) -> String = { it.javaClass.name }
    ): List<View> {
        if (carousel !is ViewGroup || id(carousel) != "uhh" || type(carousel) != "X.0AQt") return emptyList()
        val frame = carousel.parent as? ViewGroup ?: return emptyList()
        val slot = frame.parent as? ViewGroup ?: return emptyList()
        val stack = slot.parent as? ViewGroup ?: return emptyList()
        if (id(slot) != "ey3" || id(stack) != "ljh" || frame.childCount != 3 ||
            (0..2).map { id(frame.getChildAt(it)) }.toSet() != setOf("wb_guide", "wb_info_opt", "uhh") ||
            carousel.childCount !in 1..2) return emptyList()
        return (0 until carousel.childCount).mapNotNull { index ->
            val page = carousel.getChildAt(index) as? ViewGroup ?: return@mapNotNull null
            if (type(page) != "X.0AP4" || page.childCount != 3) return@mapNotNull null
            val note = page.getChildAt(2) as? ViewGroup ?: return@mapNotNull null
            if (type(note) != "X.0Ohy" || note.childCount != 4 ||
                type(note.getChildAt(0)) != "X.0Oi0" || type(note.getChildAt(1)) != "X.0Oi2" ||
                type(note.getChildAt(2)) != "X.0Oi5") return@mapNotNull null
            // X.0Oi8 is the pencil + invitation only. X.0Oi2 and X.0Oi5 belong to real notes.
            val prompt = note.getChildAt(3) as? ViewGroup ?: return@mapNotNull null
            prompt.takeIf {
                type(it) == "X.0Oi8" && it.childCount == 2 &&
                    it.getChildAt(0) is ImageView && it.getChildAt(1) is TextView
            }
        }
    }
}
