package io.github.meiyongai.toki.subtitle.hook

import android.content.Context
import io.github.meiyongai.toki.subtitle.model.PageCleanupItem
import java.security.MessageDigest
import java.util.zip.ZipFile

/** Hash only inspected component DEX off-thread; each item needs its own relevant code, not a version-name guess. */
internal object PageCleanupCodeGate {
    private val hashes = mapOf(
        "classes5.dex" to "60d095d1bf85b222fa691453133c29b976b274d4ceed215a30603858ac5e18ff",
        "classes6.dex" to "98b4a71a732ac816310537df8e3642839213ca0f5c4806972159e48dfedc2688",
        "classes12.dex" to "ed6054e1f5836c56b4c1bb3e0f8d7ba5fbc0557654d1f4e7ba3edf52ea4b4b61",
        "classes8.dex" to "733a8169bb16c61256cf7de528539bcace48c7778e155edb6dcdc4775de15cd3",
        "classes13.dex" to "3cf02a1bfae4dc0a5b3f9ce01388be69e56aff68e080ae3f53b0574010cc86d8",
        "classes26.dex" to "cb4e5cd4e34116ec214fe5c432e92d5820e1e89b89bda954368c17e1d6c6469b",
        "classes11.dex" to "af192e6086912ccab90bde46556fae451de1dda7892f9fc04716b364543c4c06",
        "classes27.dex" to "e7bce03d25706dab71f8dc3964c5f6c55e0c71810b2c513fe9a2f14f0d96b9ee",
        "classes30.dex" to "bbd26b2f364dac6409ae3ad8b2bba032f9c51ef7bf303287e6e6b6c15a659c34",
        "classes34.dex" to "bcdcc1dc4f7c26643a3944c37394fb3b496138305fccca49830b97bad89bf061",
        "classes10.dex" to "02c0273c05a26a73670bab39e253b1dd8aa049fa07f8aa78ebbdcda5417b7655",
    )
    internal fun required(item: PageCleanupItem): Set<String> = when (item) {
        // For layout-based items the page DEX is a prerequisite. Each view must also match its structure.
        // Feed bubble frame hrp and its standalone guide hs7 in 47.6.3.
        PageCleanupItem.VIDEO_REPOST_GUIDE, PageCleanupItem.VIDEO_REPOST_INFO -> setOf("classes5.dex", "classes6.dex", "classes12.dex", "classes13.dex", "classes26.dex")
        PageCleanupItem.SEARCH_VOICE, PageCleanupItem.SEARCH_DETAIL_BAR,
        PageCleanupItem.SEARCH_SUGGESTIONS, PageCleanupItem.SEARCH_TRENDS, PageCleanupItem.SEARCH_HISTORY -> setOf("classes34.dex")
        PageCleanupItem.SEARCH_TAKO -> setOf("classes8.dex", "classes34.dex")
        PageCleanupItem.INBOX_SHOP_MIGRATION, PageCleanupItem.INBOX_ACCOUNTS,
        PageCleanupItem.INBOX_HORIZONTAL, PageCleanupItem.INBOX_FILTER_GUIDE,
        PageCleanupItem.INBOX_FOLLOW_GUIDE, PageCleanupItem.INBOX_CONTACTS, PageCleanupItem.INBOX_BANNER, PageCleanupItem.INBOX_ARCHIVE_GUIDE -> setOf("classes11.dex")
        PageCleanupItem.LIVE_FOLLOW_BOTTOM, PageCleanupItem.LIVE_FOLLOW_PIN -> setOf("classes27.dex", "classes10.dex")
        PageCleanupItem.LIVE_GIFT_GUIDE, PageCleanupItem.LIVE_GIFT_TRAY, PageCleanupItem.LIVE_EXTENDED_GIFT_TRAY -> setOf("classes30.dex", "classes10.dex")
    }
    internal fun supported(matched: Set<String>): Set<PageCleanupItem> =
        PageCleanupItem.entries.filterTo(linkedSetOf()) { matched.containsAll(required(it)) }
    @Volatile private var verified: Set<PageCleanupItem>? = null
    @Synchronized fun verify(context: Context, onGuideVerified: () -> Unit = {}): Set<PageCleanupItem> {
        verified?.let { return it }
        val matched = mutableSetOf<String>()
        val info = context.applicationInfo
        try {
            val guide = required(PageCleanupItem.VIDEO_REPOST_GUIDE)
            val ordered = hashes.entries.sortedBy { it.key !in guide }
            var announced = false
            (listOf(info.sourceDir) + info.splitSourceDirs.orEmpty()).forEach { path -> ZipFile(path).use { zip ->
                ordered.forEach { (name, expected) ->
                    val entry = zip.getEntry(name)
                    if (entry != null && entry.size in 1..32L * 1024 * 1024) {
                        val digest = MessageDigest.getInstance("SHA-256")
                        zip.getInputStream(entry).use { input ->
                            val buffer = ByteArray(128 * 1024)
                            while (true) {
                                if (Thread.currentThread().isInterrupted) return emptySet()
                                val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n)
                            }
                        }
                        if (digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) } == expected) matched += name
                        if (!announced && matched.containsAll(guide)) {
                            announced = true
                            onGuideVerified()
                        }
                    }
                }
            } }
        } catch (_: Exception) { matched.clear() }
        return supported(matched).also { verified = it }
    }
}
