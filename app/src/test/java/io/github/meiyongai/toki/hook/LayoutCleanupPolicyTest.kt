package io.github.meiyongai.toki.subtitle.hook

import io.github.meiyongai.toki.subtitle.model.LayoutElement
import io.github.meiyongai.toki.subtitle.model.LayoutGroup
import io.github.meiyongai.toki.subtitle.provider.ConfigSchema
import io.github.meiyongai.toki.subtitle.provider.ConfigSnapshot
import org.junit.Assert.*
import org.junit.Test

class LayoutCleanupPolicyTest {
    private open class SharedLifecycle
    private open class Avatar(@JvmField var button: Any?) : SharedLifecycle()
    private class AvatarVariant(button: Any?) : Avatar(button)
    private class OtherComponent : SharedLifecycle()

    @Test fun sharedCallbacksIgnoreOtherReceiversAndNeverHideTheHostRoot() {
        val field = Avatar::class.java.getDeclaredField("button").apply { isAccessible = true }
        val root = Any()
        val button = Any()
        val avatar = AvatarVariant(button)
        assertNull(LayoutCleanupPolicy.childTarget(field, OtherComponent(), root))
        assertNull(LayoutCleanupPolicy.childTarget(field, null, root))
        assertSame(button, LayoutCleanupPolicy.childTarget(field, avatar, root))
        avatar.button = root
        assertNull(LayoutCleanupPolicy.childTarget(field, avatar, root))
        avatar.button = null
        assertNull(LayoutCleanupPolicy.childTarget(field, avatar, root))
        avatar.button = button
        assertSame(button, LayoutCleanupPolicy.childTarget(field, avatar, root))
    }

    @Test fun followRebindingReleasesOnlyTheButtonStillOwnedByThatAvatar() {
        val released = mutableListOf<Any>()
        val buttons = FollowBindings<Any> { released.add(it) }
        val first = Any()
        val second = Any()
        val old = Any()
        val fresh = Any()
        buttons.update(first, old)
        buttons.update(first, fresh)
        assertEquals(listOf(old), released)
        buttons.update(second, fresh)
        buttons.update(first, null)
        buttons.update(second, fresh)
        assertEquals(listOf(old), released)
        buttons.update(second, null)
        assertEquals(listOf(old, fresh), released)
        buttons.update(first, old)
        buttons.clear()
        buttons.clear()
        assertEquals(listOf(old, fresh, old), released)
    }

    @Test fun eachLayoutSwitchHasOnlyItsDocumentedScopeAndRestoresWhenOff() {
        val elements = LayoutElement.entries
        assertEquals(elements.size, elements.map { it.key }.toSet().size)
        for (chosen in elements) {
            val enabled = ConfigSnapshot(mapOf(chosen.key to true))
            val disabled = ConfigSnapshot(mapOf(chosen.key to false))
            val expected = elements.filterTo(mutableSetOf()) { it == chosen || it.aggregate == chosen }
            if (chosen == LayoutElement.SEARCH_LABEL) expected += LayoutElement.BOTTOM_SEARCH_RECOMMENDATIONS
            if (chosen == LayoutElement.CREATION_BUTTONS) expected += LayoutElement.VIDEO_TEMPLATE
            assertEquals(chosen.name, expected, elements.filterTo(mutableSetOf()) { LayoutCleanupPolicy.hidden(it, enabled) })
            assertFalse(chosen.name, elements.any { LayoutCleanupPolicy.hidden(it, disabled) })
        }
        assertFalse(elements.any { LayoutCleanupPolicy.hidden(it, null) })
    }

    @Test fun topBottomAndToolbarDoNotShareTheSameDiscoverySelection() {
        val tag = "homepage_explore"
        assertEquals(LayoutElement.TOP_EXPLORE, LayoutElement.toolbar(tag))
        assertEquals(LayoutElement.BOTTOM_EXPLORE, LayoutCleanupPolicy.bottomElement(tag))
        assertFalse(LayoutCleanupPolicy.hiddenTab(tag, setOf(LayoutElement.BOTTOM_EXPLORE)) { _, _ -> true })
        assertTrue(LayoutCleanupPolicy.hiddenTab(tag, setOf(LayoutElement.TOP_EXPLORE)) { _, _ -> false })
        for (area in listOf("top", "bottom", "toolbar")) {
            val hidden = mutableSetOf<String>()
            val bindings = DynamicLayoutBindings<String>({ place, key -> place == area && key == "seasonal" }) { view, hide ->
                if (hide) hidden.add(view) else hidden.remove(view)
            }
            bindings.refresh(true)
            for (place in listOf("top", "bottom", "toolbar")) bindings.bind(place, place, "seasonal")
            assertEquals(setOf(area), hidden)
            bindings.bind(area, area, tag)
            assertTrue(hidden.isEmpty())
        }
    }

    @Test fun dynamicKeysAreExactAndExcludeProtectedOrBuiltInControls() {
        for (area in listOf("top", "bottom", "toolbar")) {
            assertEquals("homepage_games", LayoutCleanupPolicy.dynamicKey(area, "homepage_games"))
            for (tag in listOf(null, "", "not a tag", "close", "NavBar", "goBack", "root_layout",
                "settings_entry", "Home", "profile-menu", "For_You", "search", "new_item_123456")) {
                assertNull("$area:$tag", LayoutCleanupPolicy.dynamicKey(area, tag))
            }
        }
        assertNull(LayoutCleanupPolicy.dynamicKey("top", "Shop"))
        assertNull(LayoutCleanupPolicy.dynamicKey("bottom", "PUBLISH"))
        assertNull(LayoutCleanupPolicy.dynamicKey("toolbar", "story_camera"))
        assertNull(LayoutCleanupPolicy.dynamicKey("side", "right_new_action"))
        assertNull(LayoutCleanupPolicy.dynamicKey("profile", "cell_1"))
    }

    @Test fun selectionRefreshRebindingAndDisposalReleaseOnlyTheExactOwner() {
        val chosen = mutableSetOf("toolbar:new_action")
        val hidden = mutableSetOf<Int>()
        val bindings = DynamicLayoutBindings<Int>({ area, key -> "$area:$key" in chosen }) { view, hide ->
            if (hide) assertTrue(hidden.add(view)) else assertTrue(hidden.remove(view))
        }
        bindings.bind(1, "toolbar", "new_action")
        bindings.bind(2, "bottom", "new_action")
        bindings.bind(3, "toolbar", "NEW_ACTION")
        bindings.bind(4, "toolbar", "new_action_plus")
        assertTrue(hidden.isEmpty())
        bindings.refresh(true)
        assertEquals(setOf(1), hidden)
        bindings.bind(1, "toolbar", "new_action")
        bindings.bind(1, "toolbar", "settings_entry")
        assertTrue(hidden.isEmpty())
        chosen.add("bottom:new_action")
        bindings.refresh(true)
        assertEquals(setOf(2), hidden)
        bindings.refresh(false)
        assertTrue(hidden.isEmpty())
        bindings.refresh(true)
        assertEquals(setOf(2), hidden)
        bindings.bind(2, null, null)
        assertTrue(hidden.isEmpty())
        bindings.bind(3, "toolbar", "new_action")
        chosen.clear()
        bindings.refresh(true)
        assertTrue(hidden.isEmpty())
        chosen.add("toolbar:new_action")
        bindings.refresh(true)
        assertEquals(setOf(3), hidden)
        bindings.clear()
        bindings.refresh(true)
        assertTrue(hidden.isEmpty())
    }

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
