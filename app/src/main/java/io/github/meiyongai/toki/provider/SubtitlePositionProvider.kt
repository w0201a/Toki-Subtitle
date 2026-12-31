package io.github.meiyongai.toki.subtitle.provider

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import io.github.meiyongai.toki.subtitle.update.UpdateBridge

/** 按调用 UID 校验读写。仅返回功能白名单、版本和调用方自己的适配请求。 */
class SubtitlePositionProvider : ContentProvider() {
    override fun onCreate() = true
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val ctx = checkNotNull(context)
        val uid = Binder.getCallingUid()
        val allowed = ManualHostAdaptation.packages.filter {
            try { ctx.packageManager.getApplicationInfo(it, 0).uid == uid }
            catch (_: android.content.pm.PackageManager.NameNotFoundException) { false }
        }
        if (method == UpdateBridge.CHECK || method == UpdateBridge.IGNORE) {
            check(arg != null && arg in allowed)
            val identity = Binder.clearCallingIdentity()
            return try { UpdateBridge.handle(ctx, method, checkNotNull(extras)) }
            finally { Binder.restoreCallingIdentity(identity) }
        }
        if (method == DownloadFolder.CREATE) {
            check(allowed.isNotEmpty())
            val identity = Binder.clearCallingIdentity()
            return try { DownloadFolder.create(ctx, checkNotNull(arg), checkNotNull(extras?.getString("mime")), extras?.getString("display")) }
            finally { Binder.restoreCallingIdentity(identity) }
        }
        if (method == LocalHostPreferences.METHOD) {
            check(arg != null && arg in allowed && extras == null) { "Unsupported local settings caller" }
            val identity = Binder.clearCallingIdentity()
            return try { ConfigClient.localHostSnapshot(ctx, arg) }
            finally { Binder.restoreCallingIdentity(identity) }
        }
        check(allowed.isNotEmpty() && method in setOf("position", HostSettingsWire.METHOD)) { "Unsupported subtitle caller" }
        val input = checkNotNull(extras)
        val patch = if (method == HostSettingsWire.METHOD) HostSettingsWire.decode(checkNotNull(input.getString("patch"))).also {
            check(it.host in allowed) { "Caller cannot impersonate another host" }
        } else null
        // Authenticate before clearing identity; nested framework calls must run as the manager, not TikTok.
        val identity = Binder.clearCallingIdentity()
        try {
            if (patch != null) {
                val revision = ConfigClient.applyHostPatch(ctx, patch)
                return Bundle().apply { putInt("protocol", 1); putBoolean("saved", true); putString("id", patch.id); putLong("revision", revision) }
            }
            val values = listOf("subtitle_x", "subtitle_y").associateWith {
                require(input.containsKey(it))
                val value = input.getFloat(it)
                require(value.isFinite() && value in -1000f..1000f)
                value.toString()
            }
            ConfigClient.putStrings(ctx, values)
            return Bundle().apply { putBoolean("saved", true) }
        } finally { Binder.restoreCallingIdentity(identity) }
    }
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
