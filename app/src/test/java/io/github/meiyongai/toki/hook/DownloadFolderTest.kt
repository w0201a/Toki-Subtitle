package io.github.meiyongai.toki.subtitle.hook

import io.github.meiyongai.toki.subtitle.provider.ConfigSchema
import io.github.meiyongai.toki.subtitle.provider.DownloadFolder
import org.junit.Assert.*
import io.github.meiyongai.toki.subtitle.provider.ConfigSnapshot
import org.junit.Test

class DownloadFolderTest {
    private val code = "Tree/" + "a".repeat(32) + "/我的视频"

    @Test fun sharedSettingsOnlyContainAnOpaqueChoiceAndLabel() {
        ConfigSchema.validate(mapOf("download_image_path" to code))
        assertEquals("我的视频", DownloadFolder.label(code))
        assertEquals(code, DownloadHook.sanitizeRelativePath(code, "Pictures/TikTok"))
        assertFalse(DownloadFolder.tree("content://provider/tree/primary%3AMovies"))
        assertFalse(DownloadFolder.tree("$code/file"))
        assertFalse(DownloadFolder.tree(code.substringBeforeLast('/') + "/.."))
        assertFalse(DownloadFolder.tree("Tree/abc/name"))
    }

    @Test fun onlyMatchingMediaFoldersUseDirectRelativePaths() {
        assertEquals("DCIM/记录", DownloadFolder.publicFolder("primary:DCIM/记录", true))
        assertEquals("Movies/Video", DownloadFolder.publicFolder("primary:Movies/Video", false))
        assertNull(DownloadFolder.publicFolder("primary:Movies/Video", true))
        assertNull(DownloadFolder.publicFolder("card:Movies/Video", false))
        assertNull(DownloadFolder.publicFolder("primary:Download/Video", false))
        assertNull(DownloadFolder.publicFolder("primary:DCIM/../Video", false))
        assertNull(DownloadFolder.publicFolder("primary:DCIM", false))
    }

    @Test fun noExistingFileNamesOrArbitraryTypesAreAccepted() {
        assertEquals("download_image_path", DownloadFolder.category("image/gif"))
        assertEquals("download_video_path", DownloadFolder.category("video/mp4"))
        assertTrue(runCatching { DownloadFolder.category("text/plain") }.isFailure)
        assertTrue(runCatching { DownloadFolder.category("video/../../movie") }.isFailure)
    }

    @Test fun nativeCopiesOnlyUseMatchingMediaCollections() {
        assertTrue(DownloadTreePublication.eligible("/external/video/media", "DCIM/TikTok/", "video/mp4"))
        assertFalse(DownloadTreePublication.eligible("/external/video/media", "DCIM/TikTok", "image/jpeg"))
        assertFalse(DownloadTreePublication.eligible("/external/images/media", "Pictures/Other", "image/jpeg"))
        assertFalse(DownloadTreePublication.eligible("/external/file", "DCIM/TikTok", "video/mp4"))
    }

    @Test fun sharedCameraFolderUsesTheFinalCollectionAndNeverRewritesUnknownRows() {
        val config = ConfigSnapshot(mapOf("download_path_enabled" to true,
            "download_video_path" to "Movies/Trip", "download_image_path" to "Pictures/Travel"))
        fun plan(collection: String, mime: String, path: String = "DCIM/Camera/") =
            DownloadTreePublication.plan(config, "/external/$collection/media", path, mime, "", false)
        assertEquals("Pictures/Travel", plan("images", "image/jpeg")?.directory)
        assertEquals("Movies/Trip", plan("video", "video/mp4")?.directory)
        assertNull(plan("video", "image/jpeg"))
        assertNull(plan("images", "image/jpeg", "Pictures/Other"))
        assertNull(plan("images", "image/jpeg", "Pictures/../Camera"))
        assertNull(plan("images", "image/unknown"))
    }

    @Test fun namingWorksAloneWithoutAPublicationEvent() {
        val config = ConfigSnapshot(mapOf("download_filename_enabled" to true, "download_filename_rule" to "{type}"))
        val row = DownloadTreePublication.plan(config, "/external/images/media", "Pictures", "image/png", "old.png", false)
        assertTrue(row?.display?.startsWith("image-") == true)
        assertNull(row?.directory)
        assertNull(row?.code)
        assertNull(DownloadTreePublication.plan(ConfigSnapshot(emptyMap()), "/external/images/media",
            "Pictures/TikTok", "image/png", "old.png", true))
    }

    @Test fun treeCopiesRequireAnActualPendingRowAndNeverRedirectTheGalleryToATreeCode() {
        val tree = "Tree/" + "a".repeat(32) + "/Trip"
        val config = ConfigSnapshot(mapOf("download_path_enabled" to true, "download_video_path" to tree))
        fun plan(pending: Boolean) = DownloadTreePublication.plan(config, "/external/video/media",
            "Movies/TikTok", "video/mp4", "old.mp4", pending)
        assertNull(plan(false))
        assertEquals(tree, plan(true)?.code)
        assertNull(plan(true)?.directory)
    }
}
