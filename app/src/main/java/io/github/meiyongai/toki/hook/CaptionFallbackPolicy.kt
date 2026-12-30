package io.github.meiyongai.toki.subtitle.hook

/** 保留可用轨道；普通字幕轨不可用时回退原字幕，无原字幕时保持宿主结果。 */
internal object CaptionFallbackPolicy {
    // subId 是有符号轨道标识，真机存在 -1111210457；只有 -1 是缺失哨兵。
    fun choose(selected: Int, original: Int?, selectedUsable: Boolean = selected != -1): Int =
        if (!selectedUsable && original != null && original != -1) original else selected

    fun sameLanguage(left: String?, right: String?): Boolean =
        !left.isNullOrBlank() && !right.isNullOrBlank() &&
            left.trim().replace('_', '-').equals(right.trim().replace('_', '-'), ignoreCase = true)

    // A missing language ID is unrelated to subId, for which zero and negative values are valid.
    fun <T> original(items: List<T>, id: Long, code: String?, itemId: (T) -> Long, itemCode: (T) -> String?): T? {
        if (id > 0) {
            val matches = items.filter { itemId(it) == id }
            matches.firstOrNull { sameLanguage(code, itemCode(it)) }?.let { return it }
            matches.firstOrNull()?.let { return it }
        }
        return items.firstOrNull { sameLanguage(code, itemCode(it)) }
    }
}
