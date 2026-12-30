package io.github.meiyongai.toki.subtitle.hook

/** A gesture is routed exactly once, on DOWN. Only a completed Home hold consumes the native tap. */
internal class HostHomeGesture {
    private enum class Owner { HOST, HOME, OPENED, SUBTITLE }
    private var owner = Owner.HOST
    val waiting get() = owner == Owner.HOME
    val opened get() = owner == Owner.OPENED
    val subtitle get() = owner == Owner.SUBTITLE

    fun down(onHome: Boolean, captureSubtitle: () -> Boolean): Boolean {
        owner = when {
            onHome -> Owner.HOME
            captureSubtitle() -> Owner.SUBTITLE
            else -> Owner.HOST
        }
        return subtitle
    }

    fun move(dx: Float, dy: Float, slop: Int, insideHome: Boolean = true) {
        if (waiting && (!insideHome || kotlin.math.hypot(dx, dy) > slop)) owner = Owner.HOST
    }

    fun claim(stillOnHome: Boolean): Boolean {
        if (!waiting) return false
        owner = if (stillOnHome) Owner.OPENED else Owner.HOST
        return opened
    }

    fun finish(): Boolean {
        val consumed = opened || subtitle
        owner = Owner.HOST
        return consumed
    }

    companion object {
        private val labels = setOf("home", "首页", "首頁", "主页", "主頁", "ホーム", "beranda", "inicio", "accueil")
        fun label(value: String?) = value?.substringBefore(',')?.substringBefore('，')?.trim()
            ?.lowercase(java.util.Locale.ROOT) in labels

        fun navigationTop(bottom: Int, inset: Int, density: Float) =
            bottom - inset.coerceIn(0, (96 * density).toInt()) - 96 * density
    }
}
