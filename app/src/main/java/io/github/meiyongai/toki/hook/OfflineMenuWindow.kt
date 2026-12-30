package io.github.meiyongai.toki.subtitle.hook

import android.view.View
import android.view.ViewGroup
import java.util.WeakHashMap

/** A native sheet can be mounted in the same window. Compare visible panel identities only.
 * Never look at labels, accounts, editable contents or the accessibility tree. */
internal class OfflineMenuWindow private constructor(private val panels: WeakHashMap<View, Unit>) {
    fun unchanged(window: View): Boolean {
        val now = capture(window) ?: return false
        return now.panels.keys.all { it in panels }
    }

    companion object {
        fun capture(window: View): OfflineMenuWindow? {
            if (!window.isAttachedToWindow || window.width <= 0 || window.height <= 0) return null
            val seen = WeakHashMap<View, Unit>()
            val pending = ArrayDeque<View>()
            pending.add(window)
            var visited = 0
            while (pending.isNotEmpty()) {
                if (++visited > 2400) return null
                val view = pending.removeLast()
                if (view.visibility != View.VISIBLE || view.alpha <= 0f || view !is ViewGroup) continue
                if (view.width >= window.width / 2 && view.height >= window.height / 8) seen[view] = Unit
                for (i in 0 until view.childCount) pending.add(view.getChildAt(i))
            }
            return OfflineMenuWindow(seen)
        }
    }
}
