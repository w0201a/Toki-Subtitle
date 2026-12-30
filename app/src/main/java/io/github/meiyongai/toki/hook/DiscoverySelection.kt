package io.github.meiyongai.toki.subtitle.hook

import io.github.meiyongai.toki.subtitle.model.PageCleanupItem
import io.github.meiyongai.toki.subtitle.model.SharePanelItem
import io.github.meiyongai.toki.subtitle.provider.ConfigClient
import io.github.meiyongai.toki.subtitle.provider.ConfigSnapshot

/** A recorded identifier is not a view selector. Only validated binding sites can hide an entry. */
internal object DiscoverySelection {
    const val KEY = "cleanup_hidden_entries"
    const val MAX_LENGTH = 16384
    private const val MAX_ROWS = 128
    private val layoutAreas = setOf("top", "toolbar", "bottom")
    private val knownShare = SharePanelItem.entries.flatMapTo(hashSetOf()) { it.hostKeys }
    private val pages = buildMap {
        for (item in PageCleanupItem.entries) {
            val area = item.group.discoveryArea ?: continue
            put("$area:${item.key.removePrefix("page_hide_")}", item)
        }
        // Older reports sometimes contain a resource name. Route to the verified
        // structure, never directly hide a view that happens to have the same ID.
        put("search:o9i", PageCleanupItem.SEARCH_DETAIL_BAR)
        put("search:js6", PageCleanupItem.SEARCH_SUGGESTIONS)
        put("search:k9q", PageCleanupItem.SEARCH_HISTORY)
        put("inbox:d_e", PageCleanupItem.INBOX_ACCOUNTS)
        put("inbox:klb", PageCleanupItem.INBOX_ACCOUNTS)
        put("inbox:y9u", PageCleanupItem.INBOX_FILTER_GUIDE)
        put("inbox:iz9", PageCleanupItem.INBOX_FOLLOW_GUIDE)
        put("inbox:bki", PageCleanupItem.INBOX_ARCHIVE_GUIDE)
        put("inbox:r3q", PageCleanupItem.INBOX_CONTACTS)
        // Old reports contain resource entry names. The rule still requires a
        // matching list, card structure and siblings before it can hide a row.
        for (anchor in PageSurfacePolicy.cardIds) put("inbox:$anchor", PageCleanupItem.INBOX_HORIZONTAL)
        put("inbox:gfk", PageCleanupItem.INBOX_BANNER)
    }

    fun page(row: String): PageCleanupItem? = pages[row]

    private fun dynamic(row: String): Boolean {
        if (row.length !in 3..89) return false
        val area = row.substringBefore(':')
        val tag = row.substringAfter(':', "")
        return when (area) {
            in layoutAreas -> LayoutCleanupPolicy.dynamicKey(area, tag) != null
            "share" -> CleanupDiscovery.valid(area, tag) && tag !in knownShare
            else -> false
        }
    }

    fun allows(row: String): Boolean = page(row) != null || dynamic(row)

    fun parse(raw: String?): Set<String> {
        if (raw.isNullOrEmpty()) return emptySet()
        require(raw.length <= MAX_LENGTH)
        val rows = raw.split('\n', limit = MAX_ROWS + 1)
        require(rows.size <= MAX_ROWS && rows.all(::dynamic))
        return rows.toSet()
    }

    fun encode(rows: Set<String>): String {
        require(rows.size <= MAX_ROWS && rows.all(::dynamic))
        return rows.sorted().joinToString("\n")
    }

    // Layout binding is frequent. Cache only the small selection string, never a configuration snapshot.
    private class Selection(val raw: String, val rows: Set<String>)
    @Volatile private var cached: Selection? = null

    private fun entries(snapshot: ConfigSnapshot?): Set<String> {
        val raw = snapshot?.string(KEY)
        if (raw.isNullOrEmpty()) return emptySet()
        cached?.let { if (it.raw == raw) return it.rows }
        val rows = try { parse(raw) } catch (_: IllegalArgumentException) { emptySet() }
        cached = Selection(raw, rows)
        return rows
    }

    fun keys(area: String, snapshot: ConfigSnapshot?): Set<String> =
        entries(snapshot).filter { it.startsWith("$area:") }.mapTo(linkedSetOf()) { it.substringAfter(':') }

    fun requires(feature: String, snapshot: ConfigSnapshot): Boolean = when (feature) {
        "LayoutCleanupHook" -> entries(snapshot).any { it.substringBefore(':') in layoutAreas }
        "SharePanelCleanupHook" -> entries(snapshot).any { it.startsWith("share:") }
        else -> false
    }

    fun selected(area: String, tag: String): Boolean =
        "$area:$tag" in entries(ConfigClient.effectiveSnapshotOrNull())

    fun has(area: String): Boolean =
        entries(ConfigClient.effectiveSnapshotOrNull()).any { it.startsWith("$area:") }
}
