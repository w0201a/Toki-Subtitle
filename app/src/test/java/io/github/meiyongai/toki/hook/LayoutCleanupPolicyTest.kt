package io.github.meiyongai.toki.subtitle.hook

import io.github.meiyongai.toki.subtitle.model.LayoutElement
import io.github.meiyongai.toki.subtitle.model.LayoutGroup
import io.github.meiyongai.toki.subtitle.provider.ConfigSchema
import io.github.meiyongai.toki.subtitle.provider.ConfigSnapshot
import org.junit.Assert.*
import org.junit.Test

class LayoutCleanupPolicyTest {
    @Test fun missingBottomDataAndAbsentFollowViewDoNotBlockLaterBindings() {
        val bound = mutableListOf<Pair<String, LayoutElement>>()
        fun record(view: String, item: LayoutElement) { bound.add(view to item) }
        for (tag in listOf(null, "", " ", "unknown", "publish")) {
            assertFalse(LayoutCleanupPolicy.bindIfPresent("bottom", LayoutCleanupPolicy.bottomElement(tag), ::record))
        }
        assertTrue(LayoutCleanupPolicy.bindIfPresent("follow", LayoutElement.FOLLOW, ::record))
        assertFalse(LayoutCleanupPolicy.bindIfPresent<String>(null, LayoutElement.FOLLOW, ::record))
        assertTrue(LayoutCleanupPolicy.bindIfPresent("bottom", LayoutCleanupPolicy.bottomElement("PUBLISH"), ::record))
        assertEquals(listOf("follow" to LayoutElement.FOLLOW, "bottom" to LayoutElement.BOTTOM_CREATE), bound)
    }

    @Test fun bindingFailuresStillReachTheRegistrationGuard() {
        assertThrows(IllegalStateException::class.java) {
            LayoutCleanupPolicy.bindIfPresent("follow", LayoutElement.FOLLOW) { _, _ -> error("binding failed") }
        }
    }

    @Test fun followAndBottomCreateSwitchesAreIndependentAndReversible() {
        for (follow in listOf(false, true)) for (create in listOf(false, true)) {
            val values = mapOf("layout_hide_follow" to follow, "layout_hide_bottom_create" to create)
            ConfigSchema.validate(values)
            val config = ConfigSnapshot(values)
            assertEquals(follow, LayoutCleanupPolicy.hidden(LayoutElement.FOLLOW, config))
            assertEquals(create, LayoutCleanupPolicy.hidden(LayoutElement.BOTTOM_CREATE, config))
            assertFalse(LayoutCleanupPolicy.hidden(LayoutElement.AVATAR, config))
            assertFalse(LayoutCleanupPolicy.hidden(LayoutElement.CREATION_BUTTONS, config))
        }
    }

    @Test fun bottomSuggestionsHaveAnIndependentValidatedSwitchWithoutHidingTopSearch() {
        val option = LayoutElement.BOTTOM_SEARCH_RECOMMENDATIONS
        assertEquals(LayoutGroup.BOTTOM, option.group)
        val values = mapOf(option.key to true)
        ConfigSchema.validate(values)
        val config = ConfigSnapshot(values)
        assertTrue(LayoutCleanupPolicy.hidden(option, config))
        assertFalse(LayoutCleanupPolicy.hidden(LayoutElement.TOP_SEARCH, config))
        assertFalse(LayoutCleanupPolicy.hidden(LayoutElement.BOTTOM_HOME, config))
        assertFalse(LayoutCleanupPolicy.hidden(LayoutElement.SEARCH_LABEL, config))
        assertFalse(LayoutCleanupPolicy.hidden(option, ConfigSnapshot(emptyMap())))
        assertFalse(LayoutCleanupPolicy.hidden(option, null))
    }

    @Test fun oldSearchAndCreationTogglesRemainBackwardCompatible() {
        assertTrue(LayoutCleanupPolicy.hidden(LayoutElement.BOTTOM_SEARCH_RECOMMENDATIONS,
            ConfigSnapshot(mapOf(LayoutElement.SEARCH_LABEL.key to true))))
        assertTrue(LayoutCleanupPolicy.hidden(LayoutElement.VIDEO_TEMPLATE,
            ConfigSnapshot(mapOf(LayoutElement.CREATION_BUTTONS.key to true))))
        assertFalse(LayoutCleanupPolicy.hidden(LayoutElement.TOP_SEARCH,
            ConfigSnapshot(mapOf(LayoutElement.SEARCH_LABEL.key to true))))
    }
}
