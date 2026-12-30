package io.github.meiyongai.toki.subtitle.hook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CleanupComponentDiscoveryTest {
    private fun candidates(vararg children: Any?) =
        CleanupComponentDiscovery.sideCandidates(mapOf("feed" to children.toSet()))

    @Test fun onlyTechnicalSiblingsOfRecognizedControlsAreProposed() {
        assertEquals(setOf("right_new_action"), candidates(
            "video_digg_container", "right_comment", "right_share", "right_favorite", "right_avatar",
            "right_music", "right_follow", "right_new_action", "right_divider", "right_layout",
            "an arbitrary label", "https://example.invalid", "x".repeat(81), null, 1
        ))
    }

    @Test fun unrelatedOrIncompleteBranchesAreIgnored() {
        assertEquals(setOf("share_remix"), candidates("digg", "right_share", "share_remix"))
        assertTrue(candidates("digg", "like", "other_action").isEmpty())
        assertTrue(CleanupComponentDiscovery.sideCandidates(mapOf(
            "one" to setOf("digg", "other_action", "new_action"),
            "two" to setOf("share", "other_action", "new_action"),
            "invalid" to listOf("share", "digg", "other_action")
        )).isEmpty())
        assertTrue(CleanupComponentDiscovery.sideCandidates(null).isEmpty())
    }

    @Test fun menuUsesOnlyBoundedTypeCodes() {
        assertEquals("cell_123", CleanupComponentDiscovery.profileKey(123))
        for (type in listOf(null, -1, 0, 10000, Int.MAX_VALUE)) {
            assertNull(CleanupComponentDiscovery.profileKey(type))
        }
    }
}
