package io.github.meiyongai.toki.subtitle.provider

import android.os.Bundle
import io.github.meiyongai.toki.subtitle.hook.CleanupDiscovery
import io.github.meiyongai.toki.subtitle.model.LayoutElement
import io.github.meiyongai.toki.subtitle.model.PageCleanupGroup
import io.github.meiyongai.toki.subtitle.model.PageCleanupItem
import io.github.meiyongai.toki.subtitle.model.SharePanelItem
import io.github.meiyongai.toki.subtitle.model.SharePanelPolicy

/** Signed diagnostics restricted to cleanup switches. Never include custom rule text or filter values. */
internal object CleanupSettings {
    val keys = PageCleanupItem.entries
        .filter { it.group == PageCleanupGroup.SEARCH || it.group == PageCleanupGroup.INBOX }
        .map { it.key } + CleanupDiscovery.ENABLED

    fun select(snapshot: ConfigSnapshot): Map<String, Boolean> = keys.associateWith { snapshot.boolean(it) }

    // Version 157 wire order. Preserve the original 15 booleans for older readers.
    // Do not include arbitrary snapshot keys, numeric limits or opacity controls.
    val extraKeys = buildList {
        PageCleanupItem.entries.filter { it.group == PageCleanupGroup.LIVE }.forEach { add(it.key) }
        LayoutElement.entries.forEach { add(it.key) }
        SharePanelItem.entries.forEach { add(it.key) }
        add(SharePanelPolicy.CUSTOM_ENABLED)
        addAll(listOf(
            "feed_remove_ads", "feed_remove_live", "feed_remove_image",
            "feed_filter_views_enabled", "feed_filter_likes_enabled", "feed_filter_duration_enabled",
            "feed_filter_keywords_enabled", "feed_remove_offline", "feed_remove_ai_generated",
            "feed_remove_topic_recommendations", "feed_remove_creator_recommendations"
        ))
        add("status_bar_hidden")
        add(PageCleanupItem.VIDEO_REPOST_GUIDE.key) // v168 appends to the original 128 bits.
        add(PageCleanupItem.VIDEO_REPOST_INFO.key) // v182 keeps all previous bit positions.
    }

    fun extraBits(snapshot: ConfigSnapshot): String = buildString(extraKeys.size) {
        for (key in extraKeys) append(if (snapshot.boolean(key)) '1' else '0')
    }

    fun switches(snapshot: ConfigSnapshot) = Bundle().apply {
        select(snapshot).forEach { (key, value) -> putBoolean(key, value) }
        putString("cleanupExtra", extraBits(snapshot))
    }

    fun pageIds(rows: List<String>): ArrayList<String> = CleanupDiscovery.parse(rows).filterTo(arrayListOf()) {
        it.startsWith("search:") || it.startsWith("inbox:")
    }

    fun appendHost(reply: Bundle) {
        val requested = ConfigClient.requestedSnapshotOrNull() ?: return
        val effective = ConfigClient.effectiveSnapshotOrNull() ?: return
        if (requested !== ConfigClient.requestedSnapshotOrNull() || requested.revision != effective.revision) return
        reply.putBundle("cleanupRequested", switches(requested))
        reply.putBundle("cleanupEffective", switches(effective))
        if (effective.boolean(CleanupDiscovery.ENABLED)) {
            reply.putStringArrayList("cleanupPageIds", pageIds(CleanupDiscovery.pageRows()))
        }
    }
}
