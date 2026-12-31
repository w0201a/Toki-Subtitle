package io.github.meiyongai.toki.subtitle.hook

import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout

/** The search landing page can mount an independent Lynx ranking below native search history.
 * Match its whole anonymous list, never a keyword, user text, a mixed slot or the history row.
 */
internal object SearchTrendPanel {
    private const val LYNX_ROW = "com.lynx.tasm.behavior.ui.view.AndroidView"

    fun target(slot: ViewGroup, id: (View) -> String?,
               isRow: (View) -> Boolean = { it.javaClass.name == LYNX_ROW }): View? {
        if (slot !is LinearLayout || id(slot) != "ux_" || slot.childCount != 1) return null
        val stack = slot.parent as? ViewGroup ?: return null
        if (id(stack.parent as? View ?: return null) != "ll4" || stack.childCount !in 2..12) return null
        if ((0 until stack.childCount).none { id(stack.getChildAt(it)) in setOf("k9q", "js5", "ve8") }) return null
        val panel = slot.getChildAt(0) as? ViewGroup ?: return null
        var list = panel
        repeat(3) {
            if (id(list) != null || list.childCount != 1) return null
            list = list.getChildAt(0) as? ViewGroup ?: return null
        }
        if (id(list) != null || list.childCount !in 2..24) return null
        // The heading can draw before the first ranking row. Once GONE, Android may
        // skip measuring new children, so validate the same content without bounds.
        if (landingRanking(stack, panel, list, id, isRow)) return panel
        if (list.childCount < 5 || list.height <= 0) return null
        var rows = 0
        var header = false
        var lastBottom = 0
        for (index in 0 until list.childCount) {
            val child = list.getChildAt(index)
            if (id(child) != null || child is EditText) return null
            // A zero-height spacer and an offscreen measurement view bracket the visible rows.
            if (child.height == 0 || child.top >= list.height) continue
            if (child.top < lastBottom || child.bottom > list.height || child.width <= 0) return null
            lastBottom = child.bottom
            val group = child as? ViewGroup ?: return null
            if (!header) {
                val inner = group.getChildAt(0) as? ViewGroup ?: return null
                if (isRow(group) || group.childCount != 1 || inner.childCount != 1 ||
                    id(inner) != null || id(inner.getChildAt(0)) != null || inner.getChildAt(0) is EditText) return null
                header = true
                continue
            }
            if (!isRow(group) || group.childCount !in 1..2) return null
            for (i in 0 until group.childCount) {
                val label = group.getChildAt(i)
                if (label is EditText || id(label) != null || label.left <= 0 ||
                    (label is ViewGroup && label.childCount > 0)) return null
            }
            rows++
        }
        return panel.takeIf { rows >= 3 }
    }

    // 47.6.3 en8 landing page only. A generic Lynx wrapper, a fixed pixel height,
    // or the slot ID on its own is not evidence of a ranking.
    private val landingSlots = arrayOf("k9q", "ve8", "js5", "ux_")

    // Separate one-card Lynx mount between history and native suggestions on
    // 47.6.3. Only hide its content. Other ve8 uses and mixed slots stay intact.
    fun suggestionCard(slot: ViewGroup, id: (View) -> String?): View? {
        if (id(slot) != "ve8" || slot !is android.widget.FrameLayout || slot.childCount != 1) return null
        val stack = slot.parent as? ViewGroup ?: return null
        val root = stack.parent as? ViewGroup ?: return null
        if (id(root) != "ll4" || root.childCount != 1 || stack.childCount != landingSlots.size ||
            stack.getChildAt(1) !== slot || landingSlots.indices.any { id(stack.getChildAt(it)) != landingSlots[it] }) return null
        fun child(parent: ViewGroup, name: String): ViewGroup? {
            if (parent.childCount != 1) return null
            val v = parent.getChildAt(0) as? ViewGroup ?: return null
            return v.takeIf { it.id == View.NO_ID && it.javaClass.name == name }
        }
        val panel = child(slot, "X.0Gni") ?: return null
        val bridge = child(panel, "X.0HJ6") ?: return null
        val card = child(bridge, LYNX_ROW) ?: return null
        if (card.childCount != 1) return null
        val icon = card.getChildAt(0)
        return panel.takeIf { icon.id == View.NO_ID && icon.javaClass.name == "X.0EFl" }
    }

    private fun landingRanking(stack: ViewGroup, panel: ViewGroup, list: ViewGroup,
                               id: (View) -> String?, isRow: (View) -> Boolean): Boolean {
        if (panel.javaClass.name != "X.0H3e" || stack.childCount != landingSlots.size ||
            (stack.parent as? ViewGroup)?.childCount != 1 ||
            landingSlots.indices.any { id(stack.getChildAt(it)) != landingSlots[it] }) return false
        fun View.matches(type: String) = javaClass.name == type && id(this) == null
        fun lynxRoot(view: View?): ViewGroup? {
            if (view !is ViewGroup || !view.matches("X.0H6z") || view.childCount != 1) return null
            val bridge = view.getChildAt(0) as? ViewGroup ?: return null
            if (!bridge.matches("X.0HIo") || bridge.childCount != 1) return null
            return (bridge.getChildAt(0) as? ViewGroup)?.takeIf { it.matches("X.0HIm") }
        }
        if (lynxRoot(panel.getChildAt(0)) !== list || !list.getChildAt(0).matches("X.0HJ8") ||
            lynxRoot(list.getChildAt(1))?.childCount != 0) return false
        for (index in 2 until list.childCount) {
            val child = list.getChildAt(index)
            if (index == list.childCount - 1 && child.matches("X.0EFl")) continue
            if (child !is ViewGroup || id(child) != null || !isRow(child) || child.childCount > 2) return false
            for (i in 0 until child.childCount) {
                if (!child.getChildAt(i).matches("X.0H6N")) return false
            }
        }
        return true
    }
}
