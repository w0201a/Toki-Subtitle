package io.github.meiyongai.toki.subtitle.provider

import io.github.meiyongai.toki.subtitle.hook.CleanupDiscovery
import io.github.meiyongai.toki.subtitle.model.PageCleanupItem
import org.junit.Assert.*
import org.junit.Test

class CleanupSettingsTest {
    @Test fun onlySelectedPageBooleansAreReported() {
        val selected = CleanupSettings.select(ConfigSnapshot(mapOf(
            PageCleanupItem.SEARCH_VOICE.key to true,
            PageCleanupItem.INBOX_HORIZONTAL.key to true,
            PageCleanupItem.LIVE_GIFT_TRAY.key to true,
            "unrelated_value" to "text"
        )))
        assertEquals(setOf("page_hide_search_voice", "page_hide_inbox_horizontal"), selected.filterValues { it }.keys)
        assertEquals(false, selected[CleanupDiscovery.ENABLED])
        assertEquals(false, selected["page_hide_inbox_accounts"])
        assertTrue(selected.keys.all { it == CleanupDiscovery.ENABLED ||
            it.startsWith("page_hide_search_") || it.startsWith("page_hide_inbox_") })
        assertEquals(CleanupSettings.keys.size, selected.size)
    }

    @Test fun requestedAndSessionSelectionsAreIndependent() {
        val key = PageCleanupItem.SEARCH_HISTORY.key
        val requested = ConfigSnapshot(mapOf(key to true, CleanupDiscovery.ENABLED to true), 20)
        val effective = ConfigSnapshot(mapOf(key to false, CleanupDiscovery.ENABLED to true), 20)
        assertEquals(true, CleanupSettings.select(requested)[key])
        assertEquals(false, CleanupSettings.select(effective)[key])
        assertEquals(true, CleanupSettings.select(effective)[CleanupDiscovery.ENABLED])
    }

    @Test fun extraSwitchesAppendVideoWithoutReorderingVersion157() {
        val extra = CleanupSettings.extraKeys
        assertEquals(15, CleanupSettings.keys.size)
        assertEquals(130, extra.size)
        assertEquals(extra.size, extra.toSet().size)
        assertTrue(extra.none { it in CleanupSettings.keys })
        assertTrue(extra.all { it in ConfigSchema.booleanDefaults })
        assertEquals(ConfigSchema.featureSwitches.getValue("FeedFilterHook"), extra.subList(116, 127))
        // Also verify the pinned local manifest when available in a release workspace.
        // A clean checkout used by CI does not include local build evidence.
        val path = "work/toki-only-20261227/T094-extra-keys.txt"
        listOf(java.io.File(path), java.io.File("../$path")).firstOrNull { it.isFile }?.let {
            assertEquals(it.readLines(), extra.take(128))
        }
        assertEquals("page_hide_live_follow_bottom", extra.first())
        assertEquals("layout_hide_top_search", extra[5])
        assertEquals("share_hide_recipients", extra[76])
        assertEquals("share_custom_keys_enabled", extra[115])
        assertEquals("status_bar_hidden", extra[127])
        assertEquals("page_hide_video_repost_guide", extra[128])
        assertEquals("page_hide_video_repost_info", extra[129])
    }

    @Test fun onlyTheSpecifiedBitChangesForEachExtraSwitch() {
        val unrelated = mapOf(
            PageCleanupItem.SEARCH_VOICE.key to true,
            CleanupDiscovery.ENABLED to true,
            "video_translate_enabled" to true,
            "feed_filter_keywords_json" to "ignored",
            "share_hidden_custom_keys" to "ignored",
            "cleanup_hidden_entries" to "ignored",
            "layout_hide_unknown" to true
        )
        assertEquals("0".repeat(130), CleanupSettings.extraBits(ConfigSnapshot(unrelated)))
        CleanupSettings.extraKeys.forEachIndexed { index, key ->
            val selected = ConfigSnapshot(unrelated + (key to true))
            assertEquals(key, "0".repeat(index) + "1" + "0".repeat(CleanupSettings.extraKeys.lastIndex - index), CleanupSettings.extraBits(selected))
        }
    }

    @Test fun reportOnlyValidatedPageIdentifiers() {
        assertEquals(listOf("inbox:klb", "search:search_history"), CleanupSettings.pageIds(listOf(
            "inbox:klb", "search:search_history", "search:search_history", "search:bad key", "inbox:123456789",
            "side:unrelated", "top:unrelated", "profile:cell_4", "share:unrelated", "inbox:two:parts"
        )))
    }
}
