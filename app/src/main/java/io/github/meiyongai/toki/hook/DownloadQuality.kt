package io.github.meiyongai.toki.subtitle.hook

import java.net.URI
import kotlin.math.abs

/** Only rank complete variants already supplied with this post. Never rewrite or construct a URL. */
internal class DownloadQuality(private val urlClass: Class<*>) {
    internal class Variant<T>(val source: T, val width: Int, val height: Int, val bytes: Long = 0,
                              val bitrate: Int = 0) {
        val pixels = if (width in 1..32768 && height in 1..32768) width.toLong() * height else 0L

        fun fits(other: Variant<*>): Boolean {
            if (pixels == 0L || other.pixels == 0L) return false
            val a = width.toLong() * other.height
            val b = height.toLong() * other.width
            return abs(a - b) * 100 <= maxOf(a, b) * 2
        }

        fun improves(other: Variant<*>): Boolean {
            if (!fits(other)) return false
            if (pixels != other.pixels) return pixels > other.pixels
            if (bitrate > 0 && other.bitrate > 0 && bitrate != other.bitrate) return bitrate > other.bitrate
            return bytes > other.bytes && other.bytes > 0
        }
    }

    private val width = urlClass.getMethod("getWidth")
    private val height = urlClass.getMethod("getHeight")
    private val size = urlClass.getMethod("getSize")
    private val urls = urlClass.getMethod("getUrlList")

    private fun describe(value: Any, bitrate: Int = 0): Variant<Any> =
        Variant(value, width.invoke(value) as Int, height.invoke(value) as Int,
            (size.invoke(value) as Number).toLong(), bitrate)

    /** BitRate.getVideoWidth / getVideoHeight in 47.6.3 return -1. Use its own playAddr dimensions. */
    fun video(video: Any, original: Any, returns: Class<*>, usable: (Any) -> Boolean): Any {
        return try {
            val baseline = describe(original)
            if (baseline.pixels == 0L || video.javaClass.getMethod("is3DVideo").invoke(video) != false) return original
            val uri = urlClass.getMethod("getUri")
            var best = baseline
            val raw = video.javaClass.getMethod("getRawPlayAddr\$common_model_release").invoke(video)
            if (raw != null && returns.isInstance(raw) && raw !== original && usable(raw) &&
                raw.javaClass.getMethod("isHaveHdr").invoke(raw) == false &&
                !(uri.invoke(raw) as? String).isNullOrBlank()) {
                val option = describe(raw)
                if (option.improves(best)) best = option
            }
            val rates = video.javaClass.getMethod("getRawBitRate").invoke(video) as? List<*> ?: return best.source
            if (rates.size !in 1..64) return best.source
            val type = video.javaClass.classLoader?.loadClass("com.ss.android.ugc.aweme.feed.model.BitRate") ?: return best.source
            val dash = type.getMethod("isDash")
            val format = type.getMethod("getFormat")
            val codec = type.getMethod("isBytevc1")
            val hdr = type.getMethod("getHdrType")
            val address = type.getMethod("getPlayAddr")
            val rate = type.getMethod("getBitRate")
            for (entry in rates) {
                if (!type.isInstance(entry) || !progressive(dash.invoke(entry), format.invoke(entry),
                        codec.invoke(entry), hdr.invoke(entry))) continue
                val value = address.invoke(entry) ?: continue
                if (!returns.isInstance(value) || !usable(value) || (uri.invoke(value) as? String).isNullOrBlank()) continue
                val option = describe(value, rate.invoke(entry) as Int)
                if (option.fits(baseline) && option.improves(best)) best = option
            }
            best.source
        } catch (_: Exception) { original } catch (_: LinkageError) { original }
    }

    fun photo(value: Any?): Variant<List<String>>? {
        if (value == null || !urlClass.isInstance(value)) return null
        val links = (urls.invoke(value) as? List<*>)?.filterIsInstance<String>()
            ?.filter(CommentStickerMedia::allowed).orEmpty()
        if (links.isEmpty()) return null
        val v = describe(value)
        return Variant(links, v.width, v.height, v.bytes)
    }

    /** The three address families belong to the same image row. Never consider covers or translations. */
    fun photos(row: Any): List<Variant<List<String>>> {
        fun read(name: String) = row.javaClass.getField(name).get(row)
        val display = photo(read("displayImageNoWatermark"))
        val target = photo(read("targetMultiRateImageUrl"))
        val base = listOfNotNull(target, display)
        val reference = display ?: target ?: return base
        return try {
            val extra = read("bitrateImages") as? List<*> ?: return base
            if (extra.size !in 1..32) return base
            base + extra.mapNotNull { variant ->
                if (variant?.javaClass?.name != "com.ss.android.ugc.aweme.feed.model.MultiImageUrlInfo") null
                else photo(variant.javaClass.getField("image").get(variant))?.takeIf { it.fits(reference) }
            }
        } catch (_: Exception) { base } catch (_: LinkageError) { base }
    }

    fun singlePhoto(item: Any, index: Int, chosen: String): String {
        return try {
            val info = item.javaClass.getMethod("getPhotoModeImageInfo").invoke(item) ?: return chosen
            val rows = info.javaClass.getMethod("getImageList").invoke(info) as? List<*> ?: return chosen
            val row = rows.getOrNull(index) ?: return chosen
            if (row.javaClass.getField("livePhotoStruct").get(row) != null) return chosen
            val display = photo(row.javaClass.getField("displayImageNoWatermark").get(row)) ?: return chosen
            if (chosen !in display.source) return chosen
            betterPhoto(chosen, display, photos(row))
        } catch (_: Exception) { chosen } catch (_: LinkageError) { chosen }
    }

    companion object {
        // Exclude video-only tracks, alternate codecs and unknown containers.
        fun progressive(dash: Any?, format: Any?, codec: Any?, hdr: Any?): Boolean =
            dash == false && (format as? String).equals("mp4", true) && codec == 0 && hdr == 0

        private fun format(url: String): String? {
            val ext = try { URI(url).path?.substringAfterLast('.', "")?.lowercase() } catch (_: Exception) { null }
            return when (ext) {
                "jpg", "jpeg" -> "jpg"
                "webp", "png", "avif" -> ext
                else -> null
            }
        }

        fun betterPhoto(chosen: String, display: Variant<List<String>>, options: List<Variant<List<String>>>): String {
            if (chosen !in display.source) return chosen
            val ext = format(chosen) ?: return chosen
            var best = display
            var link = chosen
            for (option in options) {
                if (!option.fits(display) || !option.improves(best)) continue
                val candidate = option.source.firstOrNull { format(it) == ext && CommentStickerMedia.allowed(it) } ?: continue
                link = candidate
                best = option
            }
            return link
        }

        fun panorama(options: List<Variant<List<String>>>): List<String> {
            val first = options.firstOrNull() ?: return emptyList()
            if (first.pixels == 0L) return options.flatMap { it.source }
            val ranked = options.filter { it.fits(first) }.sortedWith(
                compareByDescending<Variant<List<String>>> { it.pixels }.thenByDescending { it.bytes })
            return (ranked + options).flatMap { it.source }.distinct()
        }
    }
}
