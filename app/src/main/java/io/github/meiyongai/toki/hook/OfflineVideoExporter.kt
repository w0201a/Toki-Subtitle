package io.github.meiyongai.toki.subtitle.hook

import io.github.meiyongai.toki.subtitle.provider.DownloadFolder
import io.github.meiyongai.toki.subtitle.provider.DownloadFileName
import io.github.meiyongai.toki.subtitle.provider.ConfigClient

import io.github.meiyongai.toki.subtitle.provider.OperationJournal
import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import java.util.UUID

/** Export downloaded offline video to a user-accessible playable MP4, without modifying its cache or fetching bytes. */
internal object OfflineVideoExporter {
    fun save(context: Context, source: LocalVideoTracks.Plan, directory: String, active: () -> Boolean, operation: OperationJournal.Run? = null): String {
        val outputName = DownloadFileName.resolve(ConfigClient.effectiveSnapshotOrNull(),
            "TikTok_offline_" + UUID.randomUUID() + ".mp4", "offline", "mp4")
        if (DownloadFolder.tree(directory)) {
            source.verify(active)
            // MediaMuxer requires a seekable descriptor. A cloud or removable provider may return a pipe.
            val temporary = java.io.File.createTempFile("Toki-export-", ".mp4", context.cacheDir)
            try {
                java.io.RandomAccessFile(temporary, "rw").use { out ->
                    operation?.stage(OperationJournal.Step.MUX, mapOf("tracks" to source.tracks.size.toLong()))
                    LocalVideoRemuxer.write(source, out.fd, active)
                    out.fd.sync()
                    operation?.stage(OperationJournal.Step.READBACK, mapOf("outputBytes" to out.length()))
                    LocalVideoRemuxer.verifyOutput(source, out.fd, out.length(), active)
                }
                source.verify(active)
                operation?.stage(OperationJournal.Step.PUBLISH)
                DownloadFolder.write(context, directory, "video/mp4", outputName) { output ->
                    temporary.inputStream().use { input ->
                        val buffer = ByteArray(128 * 1024)
                        while (true) {
                            check(active())
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                        }
                    }
                }
                HookRuntime.count("OfflineVideoHook", "离线视频导出成功")
                return directory
            } finally { java.nio.file.Files.deleteIfExists(temporary.toPath()) }
        }
        if (Build.VERSION.SDK_INT < 29) throw LocalVideoFile.Unavailable(LocalVideoFile.Failure.PLATFORM)
        require(directory.substringBefore('/') in setOf("Movies", "DCIM", "Pictures", "Download") &&
            directory.split('/').all { it.isNotBlank() && it == it.trim() && it != "." && it != ".." } &&
            !directory.contains('\\') && ':' !in directory && directory.none(Char::isISOControl))
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, outputName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, directory)
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        source.verify(active)
        val resolver = context.contentResolver
        val target = checkNotNull(DownloadTreePublication.ownInsert { resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) })
        // Pending on failure; do not delete any user/provider data without confirmation, or publish incomplete output.
        resolver.openFileDescriptor(target, "rw")?.use { destination ->
            operation?.stage(if (LocalVideoRemuxer.preservesContainer(source)) OperationJournal.Step.LOCAL_COPY else OperationJournal.Step.MUX, mapOf("tracks" to source.tracks.size.toLong()))
            LocalVideoRemuxer.write(source, destination.fileDescriptor, active)
            destination.fileDescriptor.sync()
            val size = destination.statSize
            operation?.stage(OperationJournal.Step.READBACK, mapOf("outputBytes" to size.coerceAtLeast(0)))
            LocalVideoRemuxer.verifyOutput(source, destination.fileDescriptor, size, active)
        } ?: error("Local export destination unavailable")
        source.verify(active)
        operation?.stage(OperationJournal.Step.PUBLISH)
        check(resolver.update(target, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null) == 1)
        HookRuntime.count("OfflineVideoHook", "离线视频导出成功")
        return target.toString()
    }
}
