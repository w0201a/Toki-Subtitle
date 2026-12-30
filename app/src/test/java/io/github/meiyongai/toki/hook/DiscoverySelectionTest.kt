package io.github.meiyongai.toki.subtitle.hook

import io.github.meiyongai.toki.subtitle.model.PageCleanupGroup
import io.github.meiyongai.toki.subtitle.model.PageCleanupItem
import io.github.meiyongai.toki.subtitle.model.SharePanelItem
import io.github.meiyongai.toki.subtitle.provider.ConfigArchive
import io.github.meiyongai.toki.subtitle.provider.ConfigSchema
import io.github.meiyongai.toki.subtitle.provider.ConfigSnapshot
import org.junit.Assert.*
import org.junit.Test

class DiscoverySelectionTest {
    private fun selection(vararg rows: String) = ConfigSnapshot(ConfigSchema.validate(
        mapOf(DiscoverySelection.KEY to DiscoverySelection.encode(rows.toSet()))))

    @Test fun pageActionsUseExistingSwitchesAndRequireTheRightArea() {
        for (item in PageCleanupItem.entries) {
            val key = item.key.removePrefix("page_hide_")
            for ((area, group) in listOf("search" to PageCleanupGroup.SEARCH, "inbox" to PageCleanupGroup.INBOX, "video" to PageCleanupGroup.VIDEO)) {
                val row = "$area:$key"
                assertEquals(item.takeIf { it.group == group }, DiscoverySelection.page(row))
                assertEquals(item.group == group, DiscoverySelection.allows(row))
                assertThrows(IllegalArgumentException::class.java) { DiscoverySelection.parse(row) }
            }
        }
        assertEquals(PageCleanupItem.INBOX_ACCOUNTS, DiscoverySelection.page("inbox:klb"))
        assertEquals(PageCleanupItem.SEARCH_HISTORY, DiscoverySelection.page("search:k9q"))
        assertNull(DiscoverySelection.page("inbox:k9q"))
    }

    @Test fun oldCardAnchorsUseTheScopedRuleWithoutHidingSharedRows() {
        for (id in PageSurfacePolicy.cardIds + "gfk") {
            val expected = if (id == "gfk") PageCleanupItem.INBOX_BANNER else PageCleanupItem.INBOX_HORIZONTAL
            assertEquals(expected, DiscoverySelection.page("inbox:$id"))
            assertNull(DiscoverySelection.page("search:$id"))
            assertThrows(IllegalArgumentException::class.java) { DiscoverySelection.parse("inbox:$id") }
        }
        for (id in listOf("uz0", "w22", "l7k", "l7t", "izc", "wrs", "gfh", "l90")) {
            assertFalse(id, DiscoverySelection.allows("inbox:$id"))
        }
    }

    @Test fun neverHideContainersOrUnverifiedMetadata() {
        val invalid = listOf("search:ll4", "search:vmx", "inbox:l97", "inbox:l7s", "inbox:l7t",
            "inbox:izc", "inbox:unverified", "profile:cell_5", "side:new_icon", "bottom:HOME",
            "top:backButton", "toolbar:settings", "toolbar:coin", "share:x:y", "top:fake123456",
            "share:" + SharePanelItem.entries.first { it.hostKeys.isNotEmpty() }.hostKeys.first())
        for (row in invalid) {
            assertFalse(row, DiscoverySelection.allows(row))
            assertThrows(IllegalArgumentException::class.java) { selection("toolbar:new_badge", row) }
            assertThrows(IllegalArgumentException::class.java) {
                ConfigSchema.validate(mapOf(DiscoverySelection.KEY to "toolbar:new_badge\n$row"))
            }
        }
    }

    @Test fun detectionAndHiddenSelectionsAreIndependent() {
        val empty = selection()
        assertFalse(empty.hasEnabledFeatures())
        val layout = selection("top:new_badge", "toolbar:promo", "bottom:new_badge")
        assertTrue(layout.hasEnabledFeatures())
        assertFalse(layout.boolean(CleanupDiscovery.ENABLED))
        assertTrue(HostFeaturePlan.enabled("LayoutCleanupHook", layout))
        assertFalse(HostFeaturePlan.enabled("SharePanelCleanupHook", layout))
        assertFalse(HostFeaturePlan.enabled("PageCleanupHook", layout))
        assertEquals(setOf("promo"), DiscoverySelection.keys("toolbar", layout))
        val share = selection("share:promo")
        assertFalse(HostFeaturePlan.enabled("LayoutCleanupHook", share))
        assertTrue(HostFeaturePlan.enabled("SharePanelCleanupHook", share))
        assertEquals(setOf("promo"), DiscoverySelection.keys("share", share))
        assertTrue(DiscoverySelection.keys("toolbar", share).isEmpty())
        assertTrue(DiscoverySelection.keys("share", null).isEmpty())
        assertTrue(DiscoverySelection.keys("share", empty).isEmpty())
    }

    @Test fun boundedSelectionSurvivesExportAndRestoresToEmpty() {
        val rows = (1..128).map { "toolbar:experiment_label_in_the_next_batch_$it" }.toSet()
        val encoded = DiscoverySelection.encode(rows)
        assertTrue(encoded.length > 4096)
        val stored = ConfigSchema.validate(mapOf(DiscoverySelection.KEY to encoded))
        val restored = ConfigArchive.read(ConfigArchive.encode(stored).inputStream())
        assertEquals(rows, DiscoverySelection.parse(ConfigSnapshot(restored).string(DiscoverySelection.KEY)))
        assertThrows(IllegalArgumentException::class.java) { DiscoverySelection.encode(rows + "top:other") }
        assertThrows(IllegalArgumentException::class.java) { DiscoverySelection.parse("$encoded\ntop:other") }
        assertTrue(DiscoverySelection.parse(null).isEmpty())
        assertTrue(DiscoverySelection.parse(DiscoverySelection.encode(emptySet())).isEmpty())
    }
}
