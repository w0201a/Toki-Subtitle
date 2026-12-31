package io.github.meiyongai.toki.subtitle.hook

import android.content.ContentResolver
import android.content.ContentValues
import android.net.Uri
import android.os.Bundle
import io.github.libxposed.api.XposedModule
import io.github.meiyongai.toki.subtitle.provider.ConfigClient
import io.github.meiyongai.toki.subtitle.provider.ConfigSnapshot
import io.github.meiyongai.toki.subtitle.provider.DownloadFolder
import io.github.meiyongai.toki.subtitle.provider.DownloadFileName
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Only a new pending media row inserted by this process can be copied. Never
 * replace the native URI, enumerate the gallery, or delete its original. */
internal object DownloadTreePublication {
    internal data class Pending(val code: String?, val mime: String, val display: String?, val directory: String?)
    // Two insert overloads may delegate to one another. Toki's own exports already
    // have a category-specific name and the intended destination.
    private val inserting = ThreadLocal<Boolean>()
    fun <T> ownInsert(block: () -> T): T {
        if (inserting.get() == true) return block()
        inserting.set(true)
        return try { block() } finally { inserting.remove() }
    }
    private val rows = LinkedHashMap<Uri, Pending>()
    private val worker by lazy {
        ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS, ArrayBlockingQueue(64)) {
            task -> Thread(task, "Toki-media-export").apply { isDaemon = true }
        }.apply { allowCoreThreadTimeOut(true) }
    }

    private fun candidate(uri: Uri, values: ContentValues): Pending? {
        if (uri.authority != "media" || values.containsKey("_data")) return null
        val path = values.getAsString("relative_path") ?: return null
        val mime = values.getAsString("mime_type")?.lowercase() ?: return null
        return plan(ConfigClient.effectiveSnapshotOrNull() ?: return null, uri.path.orEmpty(), path,
            mime, values.getAsString("_display_name").orEmpty(), values.getAsInteger("is_pending") == 1)
    }

    // Resolve the final ContentValues only once. A DCIM path is shared by photos and movies.
    internal fun plan(current: ConfigSnapshot, collection: String, path: String, mime: String,
        original: String, pending: Boolean): Pending? {
        val extension = DownloadFolder.extension(mime) ?: return null
        if (!eligible(collection, path, mime)) return null
        val image = mime.startsWith("image/")
        val configured = if (current.boolean("download_path_enabled"))
            current.string(DownloadFolder.category(mime)) else null
        // Document copies need a completion event. In-place naming and routing do not.
        val tree = configured?.takeIf { pending && DownloadFolder.tree(it) }
        val directory = configured?.let { DownloadFolder.publicFolder("primary:$it", image) }
            ?.takeUnless { it == path.trim('/') }
        val display = if (current.boolean(DownloadFileName.ENABLED))
            DownloadFileName.resolve(current, original, if (image) "image" else "video", extension)
                .takeIf { DownloadFileName.allowed(it, extension) } else null
        if (tree == null && display == null && directory == null) return null
        return Pending(tree, mime, display, directory)
    }

    internal fun eligible(collection: String, path: String, mime: String): Boolean {
        val kind = when {
            collection.endsWith("/images/media") -> "image/"
            collection.endsWith("/video/media") -> "video/"
            else -> return false
        }
        if (!mime.startsWith(kind)) return false
        val parts = path.trim('/').split('/')
        if (parts.any { it.isBlank() || it == "." || it == ".." }) return false
        val root = parts.first()
        if (root !in setOf("DCIM", "Movies", "Pictures", "Download")) return false
        if (parts.size == 1) return root == (if (kind == "image/") "Pictures" else "Movies")
        return parts.drop(1).any { it.equals("TikTok", true) || it.equals("Camera", true) }
    }

    private fun publish(uri: Uri) {
        val item = synchronized(rows) { rows.remove(uri) } ?: return
        val code = item.code ?: return
        val app = HookRuntime.hostContext ?: return
        try {
            worker.execute {
                try {
                    checkNotNull(app.contentResolver.openInputStream(uri)).use { input ->
                        DownloadFolder.write(app, code, item.mime, item.display) { output ->
                            check(input.copyTo(output, 128 * 1024) > 0)
                        }
                    }
                    HookRuntime.count("DownloadHook", "原生保存已复制到所选目录")
                } catch (_: Exception) { HookRuntime.count("DownloadHook", "目录写入失败，原生文件保留") }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            HookRuntime.count("DownloadHook", "目录复制队列已满，原生文件保留")
        }
    }

    fun install(module: XposedModule) {
        val resolver = ContentResolver::class.java
        val uri = Uri::class.java
        val cv = ContentValues::class.java
        val inserts = listOfNotNull(resolver.getMethod("insert", uri, cv),
            runCatching { resolver.getMethod("insert", uri, cv, Bundle::class.java) }.getOrNull())
        val updates = listOfNotNull(resolver.getMethod("update", uri, cv, String::class.java, Array<String>::class.java),
            runCatching { resolver.getMethod("update", uri, cv, Bundle::class.java) }.getOrNull())
        for (method in inserts) module.trackHook("DownloadHook", method).intercept { chain ->
            val values = chain.args[1] as? ContentValues
            val item = if (values == null || inserting.get() == true) null else
                runCatching { candidate(chain.args[0] as Uri, values) }.getOrNull()
            val result = when {
                item == null || values == null -> chain.proceed()
                item.display == null && item.directory == null -> ownInsert { chain.proceed() }
                else -> ownInsert {
                    val args = chain.args.toTypedArray()
                    args[1] = ContentValues(values).apply {
                        item.display?.let { put("_display_name", it) }
                        item.directory?.let { put("relative_path", it) }
                    }
                    chain.proceed(args)
                }
            }
            if (item?.code != null && result is Uri && result.authority == "media") synchronized(rows) {
                rows[result] = item
                if (rows.size > 128) rows.remove(rows.keys.first())
            }
            result
        }
        for (method in updates) module.trackHook("DownloadHook", method).intercept { chain ->
            val result = chain.proceed()
            if (result == 1 && (chain.args[1] as? ContentValues)?.getAsInteger("is_pending") == 0)
                (chain.args[0] as? Uri)?.let(::publish)
            result
        }
        HookRuntime.onDispose("DownloadHook") { synchronized(rows) { rows.clear() } }
    }
}
