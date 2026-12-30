package io.github.meiyongai.toki.subtitle.ui.screen

import io.github.meiyongai.toki.subtitle.R
import io.github.meiyongai.toki.subtitle.model.PageCleanupGroup
import io.github.meiyongai.toki.subtitle.model.PageCleanupItem
import io.github.meiyongai.toki.subtitle.model.SharePanelItem

/** Only localized control labels and built-in action identifiers belong in the search index. */
internal data class CleanupHit(val section: Int, val label: Int = section, val filter: String = "")

internal val feedFilterTitles = listOf(
    R.string.feature_remove_ads, R.string.feature_remove_live, R.string.feature_remove_photos,
    R.string.feature_filter_views, R.string.feature_filter_likes, R.string.feature_filter_duration,
    R.string.feature_filter_keywords, R.string.feature_block_offline, R.string.feature_remove_ai,
    R.string.feature_filter_topics, R.string.feature_filter_creators
)

internal fun cleanupHits(query: String, label: (Int) -> String): List<CleanupHit> {
    val term = query.trim()
    if (term.isEmpty()) return emptyList()
    fun matches(id: Int) = label(id).contains(term, ignoreCase = true)
    return buildList {
        val page = R.string.page_cleanup_title
        if (matches(page)) add(CleanupHit(page))
        else for (group in PageCleanupGroup.entries) {
            if (matches(group.title)) add(CleanupHit(page, group.title, label(group.title)))
            else PageCleanupItem.entries.filter { it.group == group && matches(it.title) }.forEach {
                add(CleanupHit(page, it.title, label(it.title)))
            }
        }
        val share = R.string.share_cleanup_title
        if (matches(share)) add(CleanupHit(share))
        else {
            SharePanelItem.entries.filter { item ->
                matches(item.title) || item.hostKeys.any { it.contains(term, ignoreCase = true) }
            }.forEach { add(CleanupHit(share, it.title, label(it.title))) }
            if (matches(R.string.share_cleanup_custom_enabled) || matches(R.string.share_cleanup_custom_keys))
                add(CleanupHit(share, R.string.share_cleanup_custom_enabled))
        }
        val feed = R.string.feature_filter_section
        if (matches(feed)) add(CleanupHit(feed))
        feedFilterTitles.filter(::matches).forEach { add(CleanupHit(feed, it)) }
        if (matches(R.string.discovery_title)) add(CleanupHit(R.string.discovery_title))
    }
}
