package io.github.meiyongai.toki.subtitle.provider

import android.content.Context
import android.content.SharedPreferences
import android.database.ContentObserver
import android.net.Uri
import android.os.Bundle
import android.util.Log
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean

/** Read-only manager snapshot for embedded modules. Host overrides still belong to ConfigStore. */
internal class LocalHostPreferences(context: Context) : SharedPreferences, AutoCloseable {
    companion object {
        const val METHOD = "local_host_settings_v1"
        val URI: Uri = Uri.parse("content://io.github.meiyongai.toki.subtitle.position/settings")

        @Suppress("DEPRECATION")
        internal fun decode(reply: Bundle): Map<String, Any> {
            require(reply.getInt(ConfigStore.PROTOCOL) == 1)
            val revision = reply.getLong(ConfigStore.REVISION, -1)
            val imported = reply.getLong(ConfigStore.IMPORT_REVISION, -1)
            require(revision >= 0 && imported in 0..revision)
            val clocks = ConfigConflictClock.revisions(reply.getString(ConfigConflictClock.KEY_REVISIONS), revision)
            val settings = ConfigArchive.validate(reply.keySet().filter { it in ConfigSchema.keys }
                .associateWith { requireNotNull(reply.get(it)) })
            return settings + mapOf(
                ConfigStore.PROTOCOL to 1, ConfigStore.REVISION to revision, ConfigStore.IMPORT_REVISION to imported,
                ConfigConflictClock.KEY_REVISIONS to ConfigConflictClock.encode(clocks)
            )
        }
    }

    private val resolver = context.contentResolver
    private val target = context.packageName.also { require(it in ManualHostAdaptation.packages) }
    private val listeners = CopyOnWriteArraySet<SharedPreferences.OnSharedPreferenceChangeListener>()
    private val worker = Executors.newSingleThreadExecutor { task -> Thread(task, "Toki-local-settings").apply { isDaemon = true } }
    private val queued = AtomicBoolean()
    @Volatile private var values: Map<String, Any> = emptyMap()
    @Volatile private var closed = false
    private var observing = false
    private val observer = object : ContentObserver(null) {
        override fun onChange(selfChange: Boolean) = refresh()
    }

    init {
        // Preserve startup-only switches when Toki is available. Never wait indefinitely
        // for another process. A late result uses the ordinary configuration listener.
        val initial = worker.submit { readManager() }
        try { initial.get(600, TimeUnit.MILLISECONDS) }
        catch (_: TimeoutException) { Log.i("TokiConfig", "Local settings pending") }
        catch (_: InterruptedException) { Thread.currentThread().interrupt() }
    }

    @Synchronized fun refresh() {
        if (closed || !queued.compareAndSet(false, true)) return
        worker.execute {
            queued.set(false)
            if (!closed) readManager()
        }
    }

    private fun readManager() {
        if (!observing) {
            try {
                resolver.registerContentObserver(URI, false, observer)
                observing = true
            } catch (error: RuntimeException) {
                Log.w("TokiConfig", "Local observer unavailable: " + error.javaClass.simpleName)
            }
        }
        val next = try {
            decode(checkNotNull(resolver.call(URI, METHOD, target, null)))
        } catch (error: Exception) {
            // A missing/older manager must not clear a previously validated snapshot.
            Log.w("TokiConfig", "Local settings unavailable: " + error.javaClass.simpleName)
            return
        }
        if (closed || next == values) return
        values = next
        Log.i("TokiConfig", "Local settings received revision=" + next[ConfigStore.REVISION])
        listeners.forEach { it.onSharedPreferenceChanged(this, ConfigStore.REVISION) }
    }

    @Synchronized override fun close() {
        if (closed) return
        closed = true
        listeners.clear()
        worker.execute { if (observing) resolver.unregisterContentObserver(observer) }
        worker.shutdown()
    }

    override fun getAll() = values.toMap()
    override fun contains(key: String?) = key != null && values.containsKey(key)
    override fun getBoolean(key: String?, defValue: Boolean) = values[key] as? Boolean ?: defValue
    override fun getLong(key: String?, defValue: Long) = values[key] as? Long ?: defValue
    override fun getInt(key: String?, defValue: Int) = values[key] as? Int ?: defValue
    override fun getFloat(key: String?, defValue: Float) = values[key] as? Float ?: defValue
    override fun getString(key: String?, defValue: String?) = values[key] as? String ?: defValue
    override fun getStringSet(key: String?, defValues: MutableSet<String>?) = defValues?.toMutableSet()
    override fun edit(): SharedPreferences.Editor = throw UnsupportedOperationException("Read-only manager settings")
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {
        if (listener != null) listeners.add(listener)
    }
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {
        listeners.remove(listener)
    }
}
