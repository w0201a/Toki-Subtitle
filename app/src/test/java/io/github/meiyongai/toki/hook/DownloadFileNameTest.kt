package io.github.meiyongai.toki.subtitle.hook

import io.github.meiyongai.toki.subtitle.provider.ConfigSchema
import io.github.meiyongai.toki.subtitle.provider.ConfigSnapshot
import io.github.meiyongai.toki.subtitle.provider.DownloadFileName as Names
import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar

class DownloadFileNameTest {
    private val time = Calendar.getInstance().apply { set(2026, 11, 30, 8, 9, 7) }.time
    private val id = "f0123456789a"

    @Test fun allPresetsAreUsableAndRetainRealFormat() {
        assertTrue(Names.templates.distinct().size >= 5)
        for (rule in Names.templates) {
            ConfigSchema.validate(mapOf(Names.RULE to rule))
            val file = Names.render(rule, "clip.part.mp4", "offline", "mp4", time, id)
            assertTrue(file.contains(id))
            assertTrue(Names.allowed(file, "mp4"))
            assertFalse(file.contains("{"))
        }
    }

    @Test fun previewIsDeterministicWithDateAndOriginalStem() {
        val rule = "{year}-{month}-{day} {time}_{type}_{name}_{id}"
        assertEquals("2026-12-30 080907_image_海边_$id.jpg",
            Names.render(rule, "海边.jpeg", "image", "jpg", time, id))
        assertEquals("Toki_20261230_080907_$id.mp4",
            Names.render(Names.DEFAULT, "clip.mp4", "video", "mp4", time, id))
    }

    @Test fun foldersControlsAndUnknownVariablesCannotBecomeRules() {
        for (bad in listOf("", " ", "a/b", "..", "x\\y", "a:b", "x\n", "{author}", "{id", "{{date}}",
            ".hidden", "file.gif", "a".repeat(97), "\u202eabc")) {
            assertFalse(bad, Names.valid(bad))
            assertTrue(runCatching { ConfigSchema.validate(mapOf(Names.RULE to bad)) }.isFailure)
        }
        for (bad in listOf("../a.jpg", ".x.jpg", "x.mp4", "CON.jpg", "a\\b.jpg"))
            assertFalse(bad, Names.allowed(bad, "jpg"))
    }

    @Test fun outputIsBoundedAndStripsSourcePath() {
        val name = Names.render("{name}".repeat(8), "dir/文🌍".plus("图🌍".repeat(200))+".gif", "sticker", "gif", time, id)
        assertTrue(name.toByteArray().size <= 220)
        assertEquals(name, name.toByteArray().decodeToString())
        assertTrue(name.endsWith("-$id.gif"))
        assertFalse(name.contains("dir"))
        assertTrue(Names.allowed(name, "gif"))
    }

    @Test fun originalIsUntouchedWhenOffAndNameOnlyCanBeEnabledLive() {
        val off = ConfigSnapshot(emptyMap())
        val on = ConfigSnapshot(mapOf(Names.ENABLED to true, Names.RULE to "手记"))
        assertEquals("old.jpg", Names.resolve(off, "old.jpg", "panorama", "jpg"))
        assertEquals("old.jpg", Names.resolve(null, "old.jpg", "panorama", "jpg"))
        assertEquals(listOf("DownloadHook"), HostFeaturePlan(off).liveCandidates(on))
        assertTrue(Names.resolve(on, "old.jpg", "panorama", "jpg").startsWith("手记-"))
        assertNotEquals(Names.resolve(on, "old.jpg", "panorama", "jpg"),
            Names.resolve(on, "old.jpg", "panorama", "jpg"))
    }
}
