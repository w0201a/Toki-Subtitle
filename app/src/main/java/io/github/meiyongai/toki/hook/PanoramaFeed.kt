package io.github.meiyongai.toki.subtitle.hook

import android.app.Activity

/** Read only the post bound to the selected save action. No pager or feed history. */
internal object PanoramaFeed {
    private const val MODEL = "com.ss.android.ugc.aweme.feed.model."

    class Part(val index: Int, val sources: List<String>)
    class Album(val identity: Any, val parts: List<Part>) {
        fun available() = parts.count { it.sources.isNotEmpty() } >= 2
        fun matches(other: Album?): Boolean = other != null && identity === other.identity &&
            parts.size == other.parts.size && parts.indices.all { i ->
                parts[i].index == other.parts[i].index && parts[i].sources == other.parts[i].sources
            }

        fun selection(indices: Set<Int>): List<Part> {
            require(indices.size in 2..35)
            val chosen = parts.filter { it.index in indices }
            require(chosen.size == indices.size && chosen.all { it.sources.isNotEmpty() })
            return chosen
        }
    }

    internal fun sources(primary: List<*>, fallback: List<*>): List<String> =
        (primary.asSequence() + fallback.asSequence()).filterIsInstance<String>()
            .filter(CommentStickerMedia::allowed).distinct().take(4).toList()

    internal fun parts(primary: List<List<String>>, fallback: List<List<String>>): List<Part> {
        // 两表长度不同时绝不跨表补段，空段保留原编号。
        val base = primary.ifEmpty { fallback }
        require(base.size in 2..35)
        return base.mapIndexed { i, urls ->
            val other = if (primary.size == fallback.size) fallback[i] else emptyList()
            Part(i, sources(urls, other))
        }
    }

    fun fromPost(activity: Activity, item: Any): Album? {
        if (activity.isFinishing || activity.isDestroyed) return null
        return try {
            val loader = activity.classLoader
            val aweme = loader.loadClass(MODEL + "Aweme")
            if (!aweme.isInstance(item)) return null
            val info = aweme.getMethod("getPhotoModeImageInfo").invoke(item) ?: return null
            val url = loader.loadClass("com.ss.android.ugc.aweme.base.model.UrlModel")
            val quality = DownloadQuality(url)
            fun rows(name: String) = (info.javaClass.getMethod(name).invoke(info) as? List<*>).orEmpty()
            val original = rows("getPhotoModeImageList")
            val display = rows("getImageList")
            val count = original.ifEmpty { display }.size
            require(count in 2..35 && display.size <= 35)
            val part = loader.loadClass(MODEL + "PhotoModeImage")
            val image = loader.loadClass(MODEL + "PhotoModeImageUrlModel")
            val field = part.getField("urlModel").apply { check(type == url) }
            Album(item, List(count) { i ->
                val primary = original.getOrNull(i)?.takeIf(part::isInstance)?.let { quality.photo(field.get(it)) }
                val other = if (display.size == count) display[i]?.takeIf(image::isInstance) else null
                val options = listOfNotNull(primary) + other?.let(quality::photos).orEmpty()
                Part(i, sources(DownloadQuality.panorama(options), emptyList<String>()))
            })
        } catch (_: Exception) { null } catch (_: LinkageError) { null }
    }
}
