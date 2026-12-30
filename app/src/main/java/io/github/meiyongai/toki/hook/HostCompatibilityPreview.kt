package io.github.meiyongai.toki.subtitle.hook

import android.content.Context
import io.github.meiyongai.toki.subtitle.provider.ManualHostAdaptation
import java.util.concurrent.atomic.AtomicBoolean

/** Read the installed APK in Toki. Never publish a host cache or a hook receipt from this process. */
internal object HostCompatibilityPreview {
    private val running = AtomicBoolean(false)
    data class Result(val matched: Int, val total: Int)

    private const val PREFS = "toki_local_preview"
    private const val SELECTED = "selectedHost"
    private val selected = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val selection: kotlinx.coroutines.flow.StateFlow<String?> get() = selected

    fun rememberHost(context: Context, host: String) {
        require(host in ManualHostAdaptation.packages && context.packageName !in ManualHostAdaptation.packages)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(SELECTED, host).apply()
        selected.value = host
    }

    fun preferredHost(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all[SELECTED] as? String
    private val changed = kotlinx.coroutines.flow.MutableStateFlow(0L)
    val updates: kotlinx.coroutines.flow.StateFlow<Long> get() = changed

    private fun installedPaths(context: Context, host: String): List<String> {
        require(host in ManualHostAdaptation.packages && context.packageName !in ManualHostAdaptation.packages)
        val info = context.packageManager.getApplicationInfo(host, 0)
        return listOf(requireNotNull(info.sourceDir)) + info.splitSourceDirs.orEmpty()
    }

    private fun rules() = checkNotNull(ModuleCodeResources.open(javaClass, "/toki-host-rules.tsv"))
        .bufferedReader().use { it.readText() }

    private fun key(requestId: String, identity: String, rules: String) =
        HostDexIndex.digest("$requestId\n$identity\n${HostCoreScanner.REVISION}\n$rules")

    /** Toki-only summary, invalidated by any new request, host code change or rule change. */
    fun previous(context: Context, host: String, requestId: String): Result? {
        require(host in ManualHostAdaptation.packages && context.packageName !in ManualHostAdaptation.packages)
        val values = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all
        val stored = values["$host.key"] as? String ?: return null
        val matched = values["$host.matched"] as? Int ?: return null
        if (matched !in 0..HostSymbol.entries.size) return null
        val identity = HostDexIndex.identity(installedPaths(context, host))
        if (key(requestId, identity, rules()) != stored) return null
        return Result(matched, HostSymbol.entries.size)
    }

    fun scan(context: Context, host: String, requestId: String? = null, progress: (Int) -> Unit): Result {
        require(host in ManualHostAdaptation.packages && context.packageName !in ManualHostAdaptation.packages)
        check(running.compareAndSet(false, true)) { "Local scan already running" }
        try {
            val installed = installedPaths(context, host)
            val identity = HostDexIndex.identity(installed)
            val rules = rules()
            val results = HostCoreScanner.scan(installed, rules, boundedPreview = true) { done, total ->
                progress((done * 100L / total.coerceAtLeast(1)).coerceIn(0, 99).toInt())
            }
            check(HostDexIndex.identity(installedPaths(context, host)) == identity) { "Installed host changed during scan" }
            check(HostSymbol.entries.none {
                results.getProperty("error.${it.name}").orEmpty().startsWith("local verification ")
            }) { "Some installed code could not be checked" }
            val matched = HostSymbol.entries.count {
                !results.getProperty(it.name).isNullOrBlank() && results.getProperty("error.${it.name}").isNullOrBlank()
            }
            if (requestId != null) {
                // This runs on the scanner thread. Publish completion only after the result survives a restart.
                check(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putString("$host.key", key(requestId, identity, rules))
                    .putInt("$host.matched", matched).commit())
                changed.value += 1
            }
            return Result(matched, HostSymbol.entries.size)
        } finally {
            running.set(false)
        }
    }
}
