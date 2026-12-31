package io.github.meiyongai.toki.subtitle.provider

import io.github.meiyongai.toki.subtitle.provider.DownloadFileName as Names
import org.junit.Assert.*
import org.junit.Test

class DownloadFileNameProviderTest {
    private val id = "abc012345678"

    @Test fun templatesRoundTripWithoutEnablingCustomFolders() {
        val formats = mapOf("video" to "webm", "image" to "avif", "sticker" to "gif",
            "offline" to "mp4", "panorama" to "jpg")
        for (rule in Names.templates) {
            val preference = mapOf(Names.ENABLED to true, Names.RULE to rule)
            val restored = ConfigSnapshot(ConfigSchema.validate(preference))
            assertEquals(preference, restored.configuration())
            assertTrue(restored.hasEnabledFeatures())
            assertFalse(restored.boolean("download_path_enabled"))
            for ((kind, suffix) in formats) {
                val result = Names.resolve(restored, "相册/旅行.片段.png", kind, suffix)
                assertTrue("$rule / $kind", Names.allowed(result, suffix))
                if ("{type}" in rule) assertTrue(result.contains(kind))
                if ("{name}" in rule) assertTrue(result.contains("旅行.片段"))
            }
        }
    }

    @Test fun savedRuleAloneIsInertAndOlderSettingsKeepTheOriginalName() {
        val original = "Photo.edited.JPEG"
        val saved = ConfigSnapshot(ConfigSchema.validate(mapOf(Names.RULE to "{type}")))
        assertFalse(saved.hasEnabledFeatures())
        val legacy = ConfigSnapshot(ConfigSchema.validate(mapOf(
            "download_path_enabled" to true, "download_image_path" to "Pictures/Travel")))
        val invalid = ConfigSnapshot(mapOf(Names.ENABLED to true, Names.RULE to "{missing}"))
        for (snapshot in listOf(saved, legacy, invalid))
            assertEquals(original, Names.resolve(snapshot, original, "image", "jpg"))
    }

    @Test fun enablingBeforeChoosingAPresetUsesTheDefaultRule() {
        val current = ConfigSnapshot(mapOf(Names.ENABLED to true))
        val output = Names.resolve(current, "movie.mov", "video", "mov")
        assertTrue(output.matches(Regex("""Toki_[0-9]{8}_[0-9]{6}_[a-f0-9]{12}\.mov""")))
    }

    @Test fun sourceIsLiteralAndDoesNotChangeTheRuleOrActualFormat() {
        val file = Names.render("{name}_{type}_{id}", "folder/camera\\{date}.p:1?.png",
            "sticker", "webp", id = id)
        assertEquals("{date}.p_1__sticker_$id.webp", file)
        assertTrue(Names.allowed(file, "webp"))
        assertFalse(Names.allowed(file, "png"))
        assertEquals("image-$id.jpg", Names.render("{name}", ".jpeg", "image", "jpg", id = id))
    }

    @Test fun reservedSourceNamesAreSafeToCopyBetweenDevices() {
        for (stem in listOf("cOn", "Lpt9", "AUX.video", "prn", "Com1.backup", "NUL")) {
            val source = "$stem.mp4"
            assertFalse(source, Names.allowed(source, "mp4"))
            val renamed = Names.render("{name}", source, "video", "mp4", id = id)
            assertTrue(renamed, Names.allowed(renamed, "mp4"))
        }
        assertTrue(Names.allowed("COM10.final.MP4", "mp4"))
    }

    @Test fun ruleLimitAndFileByteLimitAreSeparate() {
        assertTrue(Names.valid("旅".repeat(96)))
        assertFalse(Names.valid("旅".repeat(97)))
        assertFalse(Names.valid("旅\uD800"))
        assertTrue(Names.allowed("旅".repeat(72) + ".jpg", "jpg"))
        assertFalse(Names.allowed("旅".repeat(72) + "x.jpg", "jpg"))
        val result = Names.render("旅".repeat(92) + "{id}", "a.jpg", "image", "jpg", id = id)
        assertTrue(result.endsWith("-$id.jpg"))
        assertTrue(Names.allowed(result, "jpg"))
    }
}
