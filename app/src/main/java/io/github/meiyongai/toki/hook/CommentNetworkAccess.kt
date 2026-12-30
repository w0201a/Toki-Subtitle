package io.github.meiyongai.toki.subtitle.hook

import io.github.meiyongai.toki.subtitle.provider.ConfigClient

/** One configuration snapshot for both routes. A running request keeps the route it started with. */
internal data class CommentNetworkAccess(val background: Boolean, val manual: Boolean) {
    val available get() = background || manual
    fun permits(manualRequest: Boolean) = if (manualRequest) manual else background

    companion object {
        val NONE = CommentNetworkAccess(false, false)

        fun current(): CommentNetworkAccess {
            val settings = ConfigClient.effectiveSnapshotOrNull() ?: return NONE
            val cache = settings.boolean(OfflineCommentDownloadHook.KEY)
            val localOnly = settings.boolean(TranslationNetworkPolicy.KEY)
            if (!cache && localOnly) return NONE
            return resolve(cache, localOnly, TranslationNetworkPolicy.hasValidatedInternet())
        }

        fun resolve(cache: Boolean, localOnly: Boolean, connected: Boolean): CommentNetworkAccess {
            if (!connected) return NONE
            return CommentNetworkAccess(background = cache, manual = !localOnly)
        }
    }
}
