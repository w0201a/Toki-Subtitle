package io.github.meiyongai.toki.subtitle.ui.screen

import io.github.meiyongai.toki.subtitle.R
import io.github.meiyongai.toki.subtitle.hook.DiscoverySelection
import io.github.meiyongai.toki.subtitle.model.SharePanelPolicy
import io.github.meiyongai.toki.subtitle.provider.ConfigSnapshot
import io.github.meiyongai.toki.subtitle.model.PageCleanupGroup
import io.github.meiyongai.toki.subtitle.model.PageCleanupItem
import io.github.meiyongai.toki.subtitle.model.SharePanelItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CleanupSearchTest {
    private fun label(id: Int) = "[$id]"

    @Test fun emptyAndUnmatchedQueriesDoNotCreateShortcuts() {
        assertTrue(cleanupHits("   ", ::label).isEmpty())
        assertTrue(cleanupHits("no-such-control", ::label).isEmpty())
    }

    @Test fun everyPageAndShareItemIsReachableByItsCurrentTitle() {
        for (item in PageCleanupItem.entries) {
            val title = label(item.title)
            assertTrue(CleanupHit(R.string.page_cleanup_title, item.title, title) in cleanupHits(title, ::label))
        }
        for (item in SharePanelItem.entries) {
            val title = label(item.title)
            assertTrue(CleanupHit(R.string.share_cleanup_title, item.title, title) in cleanupHits(title, ::label))
        }
    }

    @Test fun groupResultShowsTheWholeGroupAndShareAliasUsesLocalizedTitle() {
        val inbox = PageCleanupGroup.INBOX.title
        val share = SharePanelItem.COPY_LINK.title
        fun localized(id: Int) = when (id) {
            inbox -> "收件箱"
            share -> "复制链接"
            else -> label(id)
        }
        assertEquals(listOf(CleanupHit(R.string.page_cleanup_title, inbox, "收件箱")), cleanupHits(" 收件箱 ", ::localized))
        assertTrue(CleanupHit(R.string.share_cleanup_title, share, "复制链接") in cleanupHits("CoPy", ::localized))
    }

    @Test fun allDistinctFeedControlsAndDiscoveryHaveDestinations() {
        assertEquals(11, feedFilterTitles.distinct().size)
        for (id in feedFilterTitles) {
            assertEquals(listOf(CleanupHit(R.string.feature_filter_section, id)), cleanupHits(label(id), ::label))
        }
        assertEquals(listOf(CleanupHit(R.string.discovery_title)), cleanupHits(label(R.string.discovery_title), ::label))
    }

    @Test fun selectedRowsAreRestorableAfterTheHistoryIsGone() {
        val selected = setOf("top:seasonal_tab", "toolbar:seasonal_tab")
        val before = DiscoveryChoices(ConfigSnapshot(mapOf(DiscoverySelection.KEY to DiscoverySelection.encode(selected))))
        assertEquals(selected, before.outside(emptySet()))
        assertEquals(setOf("top:seasonal_tab"), before.outside(setOf("toolbar:seasonal_tab")))
        val updated = before.change("top:seasonal_tab", false)
        assertEquals(setOf(DiscoverySelection.KEY), updated.keys)
        val after = DiscoveryChoices(ConfigSnapshot(updated))
        assertTrue(!after.hidden("top:seasonal_tab"))
        assertTrue(after.hidden("toolbar:seasonal_tab"))
        assertEquals(selected, DiscoveryChoices(ConfigSnapshot(after.change("top:seasonal_tab", true))).outside(emptySet()))
    }

    @Test fun sharedContainersAndCustomShareRulesCannotBeOverwrittenByDetection() {
        val state = DiscoveryChoices(ConfigSnapshot(mapOf(
            SharePanelPolicy.CUSTOM_ENABLED to true, SharePanelPolicy.CUSTOM_KEYS to "seasonal_item"
        )))
        assertTrue(state.hidden("share:seasonal_item"))
        assertTrue(!state.selected("share:seasonal_item"))
        assertTrue(runCatching { state.change("share:seasonal_item", true) }.exceptionOrNull() is IllegalArgumentException)
        assertTrue(runCatching { state.change("top:back", true) }.exceptionOrNull() is IllegalArgumentException)
        assertTrue(runCatching { state.change("inbox:container", true) }.exceptionOrNull() is IllegalArgumentException)
    }

    @Test fun reportIdsUseTheSamePageSwitchAndLeaveOtherChoicesAlone() {
        val state = DiscoveryChoices(ConfigSnapshot(mapOf(PageCleanupItem.INBOX_ACCOUNTS.key to true)))
        assertTrue(state.hidden("inbox:d_e"))
        assertTrue(state.hidden("inbox:inbox_accounts"))
        assertEquals(mapOf(PageCleanupItem.INBOX_ACCOUNTS.key to false), state.change("inbox:d_e", false))
        assertEquals(mapOf(PageCleanupItem.SEARCH_TRENDS.key to true), state.change("search:search_trends", true))
        assertTrue(!state.hidden("search:search_suggestions"))
    }

    @Test fun invalidOldRulesAreNeverReplacedByAnEmptySelection() {
        val state = DiscoveryChoices(ConfigSnapshot(mapOf(DiscoverySelection.KEY to "inbox:container")))
        assertTrue(runCatching { state.change("top:seasonal_tab", true) }.exceptionOrNull() is IllegalArgumentException)
        assertEquals(mapOf(PageCleanupItem.SEARCH_TRENDS.key to true), state.change("search:search_trends", true))
    }
}
