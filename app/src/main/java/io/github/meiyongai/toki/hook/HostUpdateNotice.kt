package io.github.meiyongai.toki.subtitle.hook

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Messenger
import io.github.meiyongai.toki.subtitle.R
import io.github.meiyongai.toki.subtitle.update.AppRelease
import io.github.meiyongai.toki.subtitle.update.UpdateBridge
import java.lang.ref.WeakReference
import java.util.concurrent.Executors

/** Count application entries, not transitions between pages inside the same task. */
internal class UpdateForeground {
    private val started = mutableSetOf<Any>()
    private var rotating = false
    var generation = 0L
        private set
    fun start(page: Any): Boolean {
        if (!started.add(page)) return false
        val fresh = started.size == 1 && !rotating
        rotating = false
        if (fresh) generation++
        return fresh
    }
    fun stop(page: Any, changing: Boolean) {
        if (started.remove(page) && started.isEmpty()) rotating = changing
    }
    fun accepts(ticket: Long) = ticket == generation && (started.isNotEmpty() || rotating)
}

/** A framework Messenger needs no app-specific Parcelable or shared class loader. */
internal fun updateReply(callback: (Int, String?) -> Unit) =
    Messenger(Handler(Looper.getMainLooper()) { message ->
        callback(message.what, message.data.getString("release"))
        true
    })

internal object HostUpdateNotice {
    private val foreground = UpdateForeground()
    private val main = Handler(Looper.getMainLooper())
    private val provider = Uri.parse("content://io.github.meiyongai.toki.subtitle.position")
    private val worker by lazy {
        Executors.newSingleThreadExecutor { task -> Thread(task, "Toki-update-bridge").apply { isDaemon = true } }
    }
    private var resumed = WeakReference<Activity>(null)
    private var pending: AppRelease? = null
    private var window: AlertDialog? = null
    private var displayed: AppRelease? = null

    fun start(activity: Activity) {
        if (!foreground.start(activity)) return
        pending = null
        val ticket = foreground.generation
        val app = activity.applicationContext
        val result = updateReply { code, release ->
            if (!foreground.accepts(ticket)) return@updateReply
            if (code == UpdateBridge.FAILED) HookRuntime.event("Updates", "release check failed")
            if (code != UpdateBridge.AVAILABLE || release == null) return@updateReply
            pending = runCatching { AppRelease.fromCache(release) }.getOrNull()
            present()
        }
        worker.execute {
            runCatching {
                app.contentResolver.call(provider, UpdateBridge.CHECK, app.packageName,
                    Bundle().apply { putParcelable("result", result) })
                    ?: error("No response")
            }.onFailure { HookRuntime.event("Updates", "bridge unavailable type=" + it.javaClass.simpleName) }
        }
    }

    fun resume(activity: Activity) {
        resumed = WeakReference(activity)
        present()
    }

    fun pause(activity: Activity) {
        if (resumed.get() === activity) resumed.clear()
    }

    fun stop(activity: Activity) {
        foreground.stop(activity, activity.isChangingConfigurations)
        if (window?.ownerActivity === activity) {
            if (activity.isChangingConfigurations && window?.isShowing == true) pending = displayed
            window?.dismiss()
            window = null
            displayed = null
        }
        if (!foreground.accepts(foreground.generation)) pending = null
    }

    private fun present() {
        val item = pending ?: return
        val activity = resumed.get() ?: return
        if (activity.isFinishing || activity.isDestroyed || window?.isShowing == true) return
        runCatching {
            val context = HostSettingsEntry.localizedContext(activity)
            val title = context.getString(R.string.app_update_available, item.version.toString())
            val notice = AlertDialog.Builder(activity)
                .setTitle("Toki · " + title)
                .setMessage(item.notes.ifBlank { context.getString(R.string.app_update_notes_empty) })
                .setPositiveButton(context.getString(R.string.app_update_open)) { _, _ ->
                    runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(item.pageUrl))) }
                }
                .setNegativeButton(context.getString(R.string.common_close), null)
                .setNeutralButton(context.getString(R.string.app_update_ignore)) { _, _ ->
                    ignore(activity.applicationContext, item)
                }.create()
            notice.setOwnerActivity(activity)
            notice.setOnDismissListener { if (window === notice) { window = null; displayed = null } }
            notice.show()
            window = notice
            displayed = item
            pending = null
        }.onFailure { HookRuntime.event("Updates", "display unavailable type=" + it.javaClass.simpleName) }
    }

    private fun ignore(app: Context, item: AppRelease) {
        worker.execute {
            val saved = runCatching {
                app.contentResolver.call(provider, UpdateBridge.IGNORE, app.packageName,
                    Bundle().apply { putString("version", item.version.toString()) })?.getBoolean("saved")
            }.getOrNull()
            if (saved != true) main.post {
                if (resumed.get() != null) HostSettingsEntry.showMessage(R.string.app_update_ignore_failed)
            }
        }
    }
}
