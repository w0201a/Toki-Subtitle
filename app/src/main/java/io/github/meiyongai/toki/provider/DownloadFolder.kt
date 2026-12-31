package io.github.meiyongai.toki.subtitle.provider

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.OutputStream
import java.util.UUID

/** A tree permission belongs to the app that opened the picker. Shared settings contain
 * a local reference and display label, never a grant or an arbitrary document URI. */
internal object DownloadFolder {
    const val CREATE = "createDownloadMedia"
    private const val PICKS = "toki.user.download.folders"
    private val saving = Mutex()
    private val reference = Regex("""Tree/[a-f0-9]{32}/[^/\\:\p{Cc}]{1,140}""")
    private val formats = mapOf("image/png" to "png", "image/jpeg" to "jpg", "image/webp" to "webp",
        "image/gif" to "gif", "image/avif" to "avif", "image/heic" to "heic", "image/bmp" to "bmp",
        "video/mp4" to "mp4", "video/webm" to "webm", "video/quicktime" to "mov")
    fun tree(value: String?) = value != null && reference.matches(value) && value.substringAfterLast('/') !in setOf(".", "..")
    fun label(value: String) = if (tree(value)) value.substringAfterLast('/') else value
    fun publicFolder(id: String, image: Boolean): String? {
        if (!id.startsWith("primary:")) return null
        val path = id.removePrefix("primary:")
        val root = path.substringBefore('/')
        if (root != "DCIM" && root != (if (image) "Pictures" else "Movies")) return null
        if ('/' !in path || ':' in path || '\\' in path || path.any(Char::isISOControl)) return null
        return path.takeIf { it.split('/').all { part -> part.isNotBlank() && part == part.trim() && part != "." && part != ".." } }
    }

    /** Preview only. A cancelled picker or settings dialog must not retain access. */
    fun select(context: Context, uri: Uri, image: Boolean): String {
        require(uri.scheme == "content" && DocumentsContract.isTreeUri(uri))
        val id = DocumentsContract.getTreeDocumentId(uri)
        if (uri.authority == "com.android.externalstorage.documents")
            publicFolder(id, image)?.let { return it }
        val resolver = context.contentResolver
        val root = DocumentsContract.buildDocumentUriUsingTree(uri, id)
        val column = DocumentsContract.Document.COLUMN_DISPLAY_NAME
        val title = resolver.query(root, arrayOf(column, DocumentsContract.Document.COLUMN_FLAGS), null, null, null)?.use {
            check(it.moveToFirst())
            check(it.getInt(1) and DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE != 0)
            it.getString(0)
        }
        val display = title.orEmpty().filterNot { it.isISOControl() || it in "/\\:" }.trim().take(140)
            .takeUnless { it.isBlank() || it == "." || it == ".." } ?: "Folder"
        val existing = context.getSharedPreferences(PICKS, Context.MODE_PRIVATE).all.entries
            .firstOrNull { (key, value) -> tree(key) && label(key) == display && value == uri.toString() }
        return existing?.key ?: "Tree/" + UUID.randomUUID().toString().replace("-", "") + "/" + display
    }

    /** Commit only the final picks. On failure, roll back only what this save acquired. */
    suspend fun persist(context: Context, picks: Map<String, Uri>, save: () -> Boolean): Boolean {
        if (picks.isEmpty()) return save()
        return withContext(Dispatchers.IO) {
            saving.withLock {
                val prefs = context.getSharedPreferences(PICKS, Context.MODE_PRIVATE)
                val resolver = context.contentResolver
                val added = mutableMapOf<Uri, Int>()
                val fresh = mutableSetOf<String>()
                var saved = false
                try {
                    val editor = prefs.edit()
                    for ((code, uri) in picks) {
                        require(tree(code) && uri.scheme == "content" && DocumentsContract.isTreeUri(uri))
                        val prior = prefs.getString(code, null)
                        check(prior == null || prior == uri.toString())
                        val grants = resolver.persistedUriPermissions.filter { it.uri == uri }
                        if (grants.none { it.isWritePermission }) {
                            val flags = Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                                (if (grants.any { it.isReadPermission }) 0 else Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            resolver.takePersistableUriPermission(uri, flags)
                            added[uri] = flags
                            check(resolver.persistedUriPermissions.any { it.uri == uri && it.isWritePermission })
                        }
                        if (prior == null) {
                            fresh.add(code)
                            editor.putString(code, uri.toString())
                        }
                    }
                    if (fresh.isNotEmpty()) check(editor.commit())
                    withContext(Dispatchers.Main.immediate) { save().also { saved = it } }
                } finally {
                    if (!saved) {
                        if (fresh.isNotEmpty()) runCatching {
                            val rollback = prefs.edit()
                            fresh.forEach { rollback.remove(it) }
                            rollback.commit()
                        }
                        for ((uri, flags) in added) runCatching {
                            resolver.releasePersistableUriPermission(uri, flags)
                        }
                    }
                }
            }
        }
    }

    fun extension(mime: String): String? = formats[mime]

    fun category(mime: String): String {
        require(mime in formats)
        return if (mime.startsWith("image/")) "download_image_path" else "download_video_path"
    }

    private fun local(context: Context, code: String, mime: String, display: String?): ParcelFileDescriptor? {
        require(tree(code))
        val suffix = formats.getValue(mime)
        val name = display?.takeIf { DownloadFileName.allowed(it, suffix) } ?: "Toki-${UUID.randomUUID()}.$suffix"
        val uri = context.getSharedPreferences(PICKS, Context.MODE_PRIVATE).getString(code, null)?.let(Uri::parse) ?: return null
        val resolver = context.contentResolver
        check(resolver.persistedUriPermissions.any { it.uri == uri && it.isWritePermission })
        val root = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
        val child = checkNotNull(DocumentsContract.createDocument(resolver, root, mime, name))
        return checkNotNull(resolver.openFileDescriptor(child, "w"))
    }

    // Called by the existing UID-checked provider. Only create a fresh media file in
    // the currently configured folder. No listing, path input or existing-file access.
    fun create(context: Context, code: String, mime: String, display: String? = null): Bundle {
        val snapshot = ConfigClient.layoutSnapshot(context)
        require(snapshot.boolean("download_path_enabled") && code == snapshot.string(category(mime)))
        return Bundle().apply { putParcelable("out", checkNotNull(local(context, code, mime, display))) }
    }

    @Suppress("DEPRECATION")
    fun write(context: Context, code: String, mime: String, display: String? = null, block: (OutputStream) -> Unit) {
        val snapshot = checkNotNull(ConfigClient.effectiveSnapshotOrNull())
        require(snapshot.boolean("download_path_enabled") && code == snapshot.string(category(mime)))
        val fd = local(context, code, mime, display) ?: checkNotNull(context.contentResolver.call(
            Uri.parse("content://io.github.meiyongai.toki.subtitle.position"), CREATE, code,
            Bundle().apply { putString("mime", mime); putString("display", display) })?.getParcelable<ParcelFileDescriptor>("out"))
        ParcelFileDescriptor.AutoCloseOutputStream(fd).use { stream ->
            try {
                block(stream)
                stream.flush()
            } catch (error: Exception) {
                runCatching { fd.closeWithError("Media export incomplete") }
                throw error
            }
        }
    }
}
