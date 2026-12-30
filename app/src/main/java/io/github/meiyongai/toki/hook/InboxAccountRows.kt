package io.github.meiyongai.toki.subtitle.hook

import android.view.View
import android.view.ViewGroup

/** 47.6.3 can append a header and individual accounts directly to the message recycler.
 * Match the relation layout, never account labels or a range of positions after a title.
 */
internal object InboxAccountRows {
    private val rowIds = listOf("x_q", "iqh", "p53", "u_s", "fza", "hmq")
    val ids = rowIds.toSet() + setOf("q1c", "pck", "ua3", "j07", "pzg", "q4m", "pxv", "u35", "laa")

    fun matches(row: ViewGroup, id: (View) -> String?): Boolean {
        val list = row.parent as? ViewGroup ?: return false
        if (id(list) !in PageSurfacePolicy.inboxLists || id(row) != null) return false
        if (account(row, id)) return true

        // ecm.xml after the first stub inflates. Do not collapse a shared or standalone title.
        if (row.childCount != 2 || id(row.getChildAt(1)) != "pxv") return false
        val title = row.getChildAt(0) as? ViewGroup ?: return false
        if (id(title) != "q4m" || title.childCount != 1) return false
        val labels = title.getChildAt(0) as? ViewGroup ?: return false
        if (labels.childCount != 2 || id(labels.getChildAt(0)) != "u35" || id(labels.getChildAt(1)) != "laa") return false
        val index = list.indexOfChild(row)
        if (index < 0 || index + 1 >= list.childCount) return false
        val next = list.getChildAt(index + 1) as? ViewGroup ?: return false
        return id(next) == null && account(next, id)
    }

    private fun account(row: ViewGroup, id: (View) -> String?): Boolean {
        if (row.childCount != rowIds.size || rowIds.indices.any { id(row.getChildAt(it)) != rowIds[it] }) return false
        // ec1.xml. Leave the trailing video reason stub free to inflate.
        val details = row.getChildAt(2) as? ViewGroup ?: return false
        if (details.childCount != 9 || id(details.getChildAt(4)) != "ua3" ||
            id(details.getChildAt(5)) != "j07" || id(details.getChildAt(7)) != "pzg") return false
        val name = details.getChildAt(0) as? ViewGroup ?: return false
        return name.childCount == 2 && id(name.getChildAt(0)) == "q1c" && id(name.getChildAt(1)) == "pck"
    }
}
