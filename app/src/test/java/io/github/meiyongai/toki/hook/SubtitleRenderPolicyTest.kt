package io.github.meiyongai.toki.subtitle.hook

import io.github.meiyongai.toki.subtitle.model.SubtitleRenderPolicy
import io.github.meiyongai.toki.subtitle.provider.ConfigSchema
import io.github.meiyongai.toki.subtitle.provider.ConfigSnapshot
import org.junit.Assert.*
import org.junit.Test

class SubtitleRenderPolicyTest {
    private val nativeTranslation = SubtitleRenderPolicy.choice(false) + mapOf(
        "video_translate_enabled" to true, "subtitle_text_mode" to "translated",
        "subtitle_drag_enabled" to true, "subtitle_lock_x" to false, "subtitle_lock_y" to true)

    @Test fun nativeTranslationWithVerticalLockSupportsHorizontalDragAndPersistsAcrossCues() {
        val settings = ConfigSnapshot(nativeTranslation)
        assertFalse(SubtitleRenderPolicy.custom(settings))
        assertTrue(SubtitleRenderPolicy.canDrag(settings))
        assertTrue(SubtitleRenderPolicy.positionsNativeCaption(settings))
        val offset = SubtitlePlacement.drag(1440, 3000, SubtitleRenderPolicy.position(settings), 180f, -300f,
            settings.boolean("subtitle_lock_x"), settings.boolean("subtitle_lock_y"))
        assertEquals(12.5f to 0f, SubtitleRenderPolicy.position(settings, offset))
        val saved = ConfigSnapshot(nativeTranslation + mapOf("subtitle_x" to "12.5", "subtitle_y" to "0"))
        assertEquals(offset, SubtitleRenderPolicy.position(saved))
        assertEquals(180, SubtitlePlacement.onPage(1440,3000,600,120,offset.first,offset.second,36)!!.first -
            SubtitlePlacement.onPage(1440,3000,600,120,0f,0f,36)!!.first)
    }

    @Test fun nativeAndCustomUseTheSameLocksAndDisablingDragKeepsSavedPosition() {
        for (custom in listOf(true, false)) {
            val values = nativeTranslation + SubtitleRenderPolicy.choice(custom)
            assertFalse(SubtitleRenderPolicy.canDrag(ConfigSnapshot(values + ("subtitle_lock_x" to true))))
            assertTrue(SubtitleRenderPolicy.canDrag(ConfigSnapshot(values + mapOf("subtitle_lock_x" to true, "subtitle_lock_y" to false))))
            val off = ConfigSnapshot(values + mapOf("subtitle_drag_enabled" to false, "subtitle_y" to "-13.25"))
            assertFalse(SubtitleRenderPolicy.canDrag(off))
            assertEquals(0f to -13.25f, SubtitleRenderPolicy.position(off))
            assertTrue(SubtitleRenderPolicy.positionsNativeCaption(off))
        }
    }

    @Test fun dragCannotActivateAnInactivePresentationOrChangeAutomaticTranslation() {
        val off = ConfigSnapshot(nativeTranslation + mapOf("video_translate_enabled" to false, "subtitle_y" to "3"))
        assertFalse(SubtitleRenderPolicy.canDrag(off))
        assertFalse(SubtitleRenderPolicy.positionsNativeCaption(off))
        assertFalse(SubtitleRenderPolicy.positionsNativeCaption(ConfigSnapshot(nativeTranslation + ("subtitle_drag_enabled" to false))))
        assertFalse(SubtitleRenderPolicy.timeline(false, false) { error("hidden captions") })
        assertTrue(SubtitleRenderPolicy.canDrag(ConfigSnapshot(SubtitleRenderPolicy.choice(true))))
    }

    @Test fun translatedCueStaysAboveStickersEvenWithNativeFontAndMovementLocked() {
        val saved = ConfigSnapshot(nativeTranslation + mapOf("subtitle_drag_enabled" to false,
            "subtitle_lock_x" to true, "subtitle_lock_y" to true))
        assertFalse(SubtitleRenderPolicy.positionsNativeCaption(saved))
        assertTrue(SubtitleRenderPolicy.translatedLayer(saved, true))
        assertFalse(SubtitleRenderPolicy.translatedLayer(saved, false))
        assertFalse(SubtitleRenderPolicy.translatedLayer(ConfigSnapshot(nativeTranslation +
            ("video_translate_enabled" to false)), true))
        assertFalse(SubtitleRenderPolicy.translatedLayer(ConfigSnapshot(nativeTranslation +
            ("subtitle_text_mode" to "original")), true))
        assertEquals(0f to 0f, SubtitleRenderPolicy.position(saved))
    }

    @Test fun switchAndChipAlwaysWriteAConsistentChoiceAndKeepOtherPreferences() {
        val old = mapOf("subtitle_x" to "42", "subtitle_lock_y" to true, "video_translate_enabled" to false)
        for (enabled in listOf(true, false, true)) {
            val choice = SubtitleRenderPolicy.choice(enabled)
            assertEquals(setOf("subtitle_render_mode", "subtitle_style_enabled"), choice.keys)
            val settings = ConfigSnapshot(ConfigSchema.validate(old + choice))
            assertEquals(enabled, SubtitleRenderPolicy.custom(settings))
            assertEquals(if (enabled) "custom" else "native", settings.string("subtitle_render_mode"))
            assertTrue(settings.boolean("subtitle_lock_y"))
            assertEquals("42", settings.string("subtitle_x"))
            assertFalse(settings.boolean("video_translate_enabled"))
        }
    }

    @Test fun oldSwitchOnlySettingsUseCustomButExplicitNativeAndDisabledStillWin() {
        val oldOn = mapOf("subtitle_style_enabled" to true)
        assertTrue(SubtitleRenderPolicy.custom(ConfigSnapshot(oldOn)))
        assertFalse(SubtitleRenderPolicy.custom(ConfigSnapshot(oldOn + ("subtitle_render_mode" to "native"))))
        assertFalse(SubtitleRenderPolicy.custom(ConfigSnapshot(mapOf(
            "subtitle_style_enabled" to false, "subtitle_render_mode" to "custom"))))
        assertFalse(SubtitleRenderPolicy.custom(ConfigSnapshot(emptyMap())))
    }

    @Test fun styleOnlyUsesCaptionsWithoutConsultingTranslationOrIgnoringHostOptOut() {
        assertTrue(SubtitleRenderPolicy.timeline(true, true) { error("unnecessary translation lookup") })
        assertFalse(SubtitleRenderPolicy.timeline(true, false) { true })
        assertFalse(SubtitleRenderPolicy.timeline(true, null) { false })
        assertFalse(SubtitleRenderPolicy.timeline(false, true) { false })
        assertTrue(SubtitleRenderPolicy.timeline(false, true) { true })
        assertTrue(SubtitleRenderPolicy.timeline(false, null) { true })
    }

    @Test fun refreshedAddressKeepsCuesButOtherTracksVideosAndRealtimeCannotBorrowThem() {
        val original = CaptionPrefetch.trackFingerprint("https://example.invalid/captions?lang=en&expires=1")
        val refreshed = CaptionPrefetch.trackFingerprint("https://example.invalid/captions?expires=2&lang=en")
        val different = CaptionPrefetch.trackFingerprint("https://example.invalid/captions?lang=ko")
        assertTrue(CaptionPrefetch.matchesTimeline("a", "a", original, refreshed, true))
        assertFalse(CaptionPrefetch.matchesTimeline("a", "b", original, refreshed, true))
        assertFalse(CaptionPrefetch.matchesTimeline("a", "a", original, different, true))
        assertFalse(CaptionPrefetch.matchesTimeline("a", "a", "", "", true))
        assertFalse(CaptionPrefetch.matchesTimeline("a", "a", "live:1", "live:1", true))
        assertFalse(CaptionPrefetch.matchesTimeline("a", "a", original, refreshed, false))
    }

    @Test fun delayedFirstTrackIdentityKeepsLiveTextButOnlyOnThisPlaybackPass() {
        val controller = SubtitleDisplayController()
        controller.select("a", 1, "")
        controller.native("a", 1, "first", true)
        controller.select("a", 1, "en")
        assertEquals("first", controller.frame().text)
        controller.select("a", 1, "ko")
        assertEquals("", controller.frame().text)
        controller.select("a", 2, "")
        controller.native("a", 2, "old", true)
        controller.select("a", 3, "ko")
        assertEquals("", controller.frame().text)
        controller.native("a", 3, "current", true)
        controller.select("b", 3, "ko")
        assertEquals("", controller.frame().text)
    }

    @Test fun nativeBaseStillAppliesCustomSettingsWithoutTranslation() {
        val values = SubtitleRenderPolicy.choice(false, enabled = true) + mapOf(
            "subtitle_background" to "#80402010", "subtitle_x" to "15", "subtitle_size" to "27")
        val native = ConfigSnapshot(values)
        assertFalse(SubtitleRenderPolicy.custom(native))
        assertTrue(SubtitleRenderPolicy.enabled(native))
        assertTrue(SubtitleRenderPolicy.styled(native))
        assertFalse(SubtitleRenderPolicy.styled(ConfigSnapshot(SubtitleRenderPolicy.choice(false, enabled = true))))
        assertTrue(SubtitleRenderPolicy.canDrag(native))
        assertEquals(15f to 0f, SubtitleRenderPolicy.position(native))
        val off = values + SubtitleRenderPolicy.master(false)
        assertFalse(SubtitleRenderPolicy.canDrag(ConfigSnapshot(off)))
        val back = ConfigSnapshot(off + SubtitleRenderPolicy.master(true))
        assertFalse(SubtitleRenderPolicy.tokiBase(back))
        assertEquals("#80402010", back.string("subtitle_background"))
        assertEquals("27", back.string("subtitle_size"))
    }
}
