package io.github.meiyongai.toki.subtitle.hook

import io.github.meiyongai.toki.subtitle.model.LayoutElement
import io.github.meiyongai.toki.subtitle.model.LayoutGroup
import io.github.meiyongai.toki.subtitle.provider.ConfigSnapshot

/** Keep legacy cleanup keys functional while separating explicit bottom-search and template controls. */
internal object LayoutCleanupPolicy {
    fun bottomElement(tag: String?): LayoutElement? =
        tag?.let { LayoutElement.navigation(LayoutGroup.BOTTOM, it) }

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
