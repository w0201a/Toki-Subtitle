package io.github.meiyongai.toki.subtitle.ui.screen

import android.content.Context
import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.meiyongai.toki.subtitle.BuildConfig
import io.github.meiyongai.toki.subtitle.R
import io.github.meiyongai.toki.subtitle.hook.HostScanPhase
import io.github.meiyongai.toki.subtitle.provider.ConfigClient
import io.github.meiyongai.toki.subtitle.provider.HookDiagnostics
import io.github.meiyongai.toki.subtitle.provider.ManualHostAdaptation
import io.github.meiyongai.toki.subtitle.util.LSPosedStatusHelper
import io.github.meiyongai.toki.subtitle.util.FrameworkServicePullClient
import java.util.zip.ZipFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** A manager Binder does not establish that this particular host has entered the module. */
internal fun hostResponded(reply: Bundle?, host: String): Boolean {
    if (host !in HookDiagnostics.hosts) return false
    val report = reply?.getBundle(host) ?: return false
    return report.getString("process") == host &&
        (report.getInt("runtimeProtocol") == 1 || report.getBundle("features") != null) &&
        report.getLong("updated") > 0
}

/** A host heartbeat is insufficient for a new adaptation request. */
internal fun hostRespondedForRequest(reply: Bundle?, host: String, request: String): Boolean {
    if (!hostResponded(reply, host)) return false
    return reply?.getBundle(host)?.getString("scanRequest") == request
}

internal fun rootlessMessage(issue: RootlessIssue?): Int? = when (issue) {
    RootlessIssue.MISSING_LOADER -> R.string.host_no_lspatch
    RootlessIssue.NOT_SELECTED -> R.string.host_outside_scope
    RootlessIssue.MISSING_MODULE -> R.string.host_integrated_missing
    null -> null
}

internal fun isRootlessIssue(message: Int?): Boolean = message == R.string.host_no_lspatch ||
    message == R.string.host_outside_scope || message == R.string.host_integrated_missing

private val buildFormat = Regex("toki-build-[0-9a-f]{32}")

/** Independent of scan progress and feature results. Never compare two missing IDs as equal. */
internal fun moduleBuildMessage(reply: Bundle?, host: String, expected: String = BuildConfig.TOKI_BUILD_ID): Int? {
    if (!hostResponded(reply, host)) return null
    val report = reply?.getBundle(host) ?: return null
    val actual = report.getString("moduleBuild").orEmpty()
    val version = report.getString("moduleVersion")
    val code = report.getInt("moduleVersionCode", -1)
    return when {
        version != null && version != BuildConfig.VERSION_NAME -> R.string.host_build_different
        code >= 0 && code != BuildConfig.VERSION_CODE -> R.string.host_build_different
        !expected.matches(buildFormat) || !actual.matches(buildFormat) -> R.string.host_build_unknown
        actual != expected -> R.string.host_build_different
        version == null || code < 0 -> R.string.host_build_unknown
        else -> R.string.host_build_current
    }
}

internal data class HostRuntimeState(
    val mode: HostPackageMode? = null,
    val message: Int? = null,
    val moduleDiffers: Boolean = false,
    val buildMessage: Int? = null,
) {
    // Only moduleBuildMessage on this probe can supply a value. A scan result or Binder alone cannot.
    val verifiedRuntime: Boolean get() = !isRootlessIssue(message) && mode != HostPackageMode.MIXED &&
        mode != HostPackageMode.LOCAL_TOKI && buildMessage in setOf(R.string.host_build_current,
            R.string.host_build_unknown, R.string.host_build_different)
}

private const val EMBEDDED_TOKI = "assets/lspatch/modules/io.github.meiyongai.toki.subtitle.apk"
private const val BUNDLED_TOKI = "assets/toki/legacy-payload.apk"

// Builds can share the same version number. Compare the two payloads, never the
// outer APKs. This says nothing about which code a running process has loaded.
internal fun localModuleDiffers(hostPath: String, tokiPath: String): Boolean? = try {
    ZipFile(hostPath).use { host ->
        ZipFile(tokiPath).use app@{ app ->
            val embedded = host.getEntry(EMBEDDED_TOKI) ?: return@app null
            val bundled = app.getEntry(BUNDLED_TOKI) ?: return@app null
            val valid = 1L..(128L * 1024 * 1024)
            if (embedded.size !in valid || bundled.size !in valid) return@app null
            if (embedded.size != bundled.size) return@app true
            java.io.DataInputStream(host.getInputStream(embedded)).use { a ->
                java.io.DataInputStream(app.getInputStream(bundled)).use { b ->
                    val left = ByteArray(32 * 1024)
                    val right = ByteArray(left.size)
                    var remaining = embedded.size
                    while (remaining > 0) {
                        val length = minOf(remaining, left.size.toLong()).toInt()
                        a.readFully(left, 0, length)
                        b.readFully(right, 0, length)
                        if (!left.contentEquals(right)) return@app true
                        remaining -= length
                    }
                    if (a.read() == -1 && b.read() == -1) false else null
                }
            }
        }
    }
} catch (_: Exception) { null }

internal fun installedHostMode(context: Context, host: String): HostPackageMode = try {
    hostPackageMode(context.packageManager.getApplicationInfo(host, 0).sourceDir)
} catch (_: Exception) { HostPackageMode.OTHER }

/** A host receipt belongs to one request. A fresh process can attest to a saved record, not prior execution. */
internal fun runtimeStatus(reply: Bundle?, host: String, requested: String?, mode: HostPackageMode, published: Boolean): Int {
    val responded = hostResponded(reply, host)
    val report = if (responded) reply?.getBundle(host) else null
    // The embedded module reads LocalHostPreferences through a provider, independently of framework publication.
    if (mode != HostPackageMode.LOCAL_TOKI && requested != null && report?.getString("scanRequest") != requested && !published) {
        return R.string.host_scan_sync_pending
    }
    if (!responded) return when {
        mode == HostPackageMode.DIRECT_MANAGER_DEX && requested != null -> R.string.host_scan_direct_wait
        mode == HostPackageMode.DIRECT_MANAGER_DEX -> R.string.host_runtime_direct_dex
        requested != null -> R.string.host_scan_no_response
        else -> R.string.host_runtime_waiting
    }
    if (requested == null) return R.string.host_runtime_loaded
    if (report == null || report.getString("scanRequest") != requested) return R.string.host_scan_unconfirmed
    return when (report.getString("scanPhase")) {
        HostScanPhase.SCANNING.name -> R.string.host_receipt_scanning
        HostScanPhase.EXTENSIONS.name -> R.string.host_receipt_extensions
        HostScanPhase.SAVING.name -> R.string.host_receipt_saving
        HostScanPhase.READY.name -> R.string.host_receipt_ready
        HostScanPhase.PARTIAL.name -> R.string.host_receipt_partial
        HostScanPhase.FAILED.name -> R.string.host_receipt_failed
        HostScanPhase.IDLE.name -> R.string.host_receipt_saved
        else -> R.string.host_scan_unconfirmed
    }
}

private fun requestPublished(host: String, request: String): Boolean = try {
    val raw = ConfigClient.requestedSnapshotOrNull()?.string(ManualHostAdaptation.KEY)
    raw != null && ManualHostAdaptation.requestId(raw, host) == request &&
        ConfigClient.deliveryConfirmed(mapOf(ManualHostAdaptation.KEY to raw))
} catch (_: Exception) { false }

@Composable
internal fun currentManualRequest(host: String?): String? {
    var request by remember(host) { mutableStateOf<String?>(null) }
    DisposableEffect(host) {
        val subscription = host?.takeIf { it in HookDiagnostics.hosts }?.let { selected ->
            ConfigClient.addStateListener { snapshot ->
                request = ManualHostAdaptation.requestId(snapshot?.string(ManualHostAdaptation.KEY), selected)
            }
        }
        onDispose { subscription?.close() }
    }
    return request
}

/** Packaging identifies the expected settings channel, never proof of loading or request delivery. */
internal fun hostPackageMode(path: String): HostPackageMode = try {
    ZipFile(path).use { apk ->
        val isApp = (apk.getEntry("AndroidManifest.xml")?.size ?: 0) > 0 &&
            (apk.getEntry("classes.dex")?.size ?: 0) > 0
        val entry = apk.getEntry("assets/lspatch/config.json") ?: return@use if (isApp &&
            apk.getEntry("assets/npatch/config.json") == null && apk.getEntry("assets/npatch/loader.bin") == null)
            HostPackageMode.NO_LSPATCH else HostPackageMode.OTHER
        // NPatch can wrap an already patched host. The inner LSPatch flags alone
        // cannot describe the active loader or explain why the process exited.
        if ((apk.getEntry("assets/npatch/config.json")?.size ?: 0) in 1L..65536L &&
            (apk.getEntry("assets/npatch/loader.bin")?.size ?: 0) > 0) return@use HostPackageMode.MIXED
        if (entry.size !in 1..65536L) return@use HostPackageMode.OTHER
        val bytes = ByteArray(entry.size.toInt())
        apk.getInputStream(entry).use { java.io.DataInputStream(it).readFully(bytes) }
        val config = JSONObject(String(bytes, Charsets.UTF_8))
        when {
            config.opt("useManager") == true && config.opt("injectDex") == true -> HostPackageMode.DIRECT_MANAGER_DEX
            config.opt("useManager") == true && config.opt("injectDex") == false -> HostPackageMode.MANAGER
            config.opt("useManager") == false &&
                (apk.getEntry(EMBEDDED_TOKI)?.size ?: 0L) in
                1L..(128L * 1024 * 1024) -> HostPackageMode.LOCAL_TOKI
            isApp && config.opt("useManager") == false && apk.getEntry(EMBEDDED_TOKI) == null ->
                HostPackageMode.INTEGRATED_WITHOUT_TOKI
            else -> HostPackageMode.OTHER
        }
    }
} catch (_: Exception) { HostPackageMode.OTHER }

// Cold starts and pending publication should not eat into a confirmed scan's time.
// Keep both limits finite even when delivery alternates between timeouts and progress.
private const val MAX_WAIT_PROBES = 90
private const val MAX_SCAN_PROBES = 180

internal suspend fun pollHostRuntime(
    probe: suspend () -> Int,
    update: (Int) -> Unit,
    pause: suspend (Long) -> Unit = { delay(it) }
) {
    var unanswered = 0
    var waiting = 0
    var scanning = 0
    while (true) {
        val status = probe()
        val missing = status == R.string.host_scan_no_response || status == R.string.host_scan_direct_wait ||
            status == R.string.host_runtime_waiting || status == R.string.host_runtime_direct_dex
        if (waiting + scanning > 0 || !missing) update(status)
        val next = when (status) {
            R.string.host_receipt_scanning, R.string.host_receipt_extensions, R.string.host_receipt_saving -> {
                unanswered = 0
                // Only the first confirmed progress reply starts a new wait budget.
                if (scanning == 0) waiting = 0
                if (++scanning >= MAX_SCAN_PROBES) {
                    update(R.string.host_receipt_poll_ended)
                    return
                }
                // Full subtitle discovery can take several minutes on an Android 10 phone.
                if (scanning <= 20) 3000L else 8000L
            }
            R.string.host_runtime_loaded, R.string.host_receipt_ready, R.string.host_receipt_partial,
            R.string.host_receipt_failed, R.string.host_receipt_saved -> return
            else -> {
                if (++waiting >= MAX_WAIT_PROBES) return
                when (++unanswered) {
                    1 -> 1800L
                    2 -> 3000L
                    3 -> 6000L
                    4 -> 12000L
                    else -> 15000L
                }
            }
        }
        pause(next)
    }
}

@Composable
internal fun hostRuntimeMessage(host: String?, request: String?): Int? = hostRuntimeState(host, request).message

@Composable
internal fun hostRuntimeState(host: String?, request: String?): HostRuntimeState {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val framework by LSPosedStatusHelper.status.collectAsState()
    var state by remember(host, request) { mutableStateOf(HostRuntimeState()) }
    LaunchedEffect(host, lifecycle, request, framework.configurationSynced, framework.bindingId) {
        if (host == null || host !in HookDiagnostics.hosts || context.packageName in HookDiagnostics.hosts) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            state = HostRuntimeState(message = R.string.host_runtime_checking)
            val snapshot = withContext(Dispatchers.IO) {
                val path = try { context.packageManager.getApplicationInfo(host, 0).sourceDir }
                    catch (_: Exception) { null }
                val mode = path?.let(::hostPackageMode) ?: HostPackageMode.OTHER
                val differs = mode == HostPackageMode.LOCAL_TOKI && path != null &&
                    localModuleDiffers(path, context.applicationInfo.sourceDir) == true
                HostRuntimeState(mode, R.string.host_runtime_checking, differs)
            }
            state = snapshot
            val mode = checkNotNull(snapshot.mode)
            val manager = framework.isLspatch || (!framework.isActivated && mode == HostPackageMode.NO_LSPATCH &&
                withContext(Dispatchers.IO) {
                    try { FrameworkServicePullClient.discoverServices(context).isNotEmpty() }
                    catch (_: Exception) { false }
                })
            val selected = if (mode.managerMode && framework.isLspatch)
                LSPosedStatusHelper.selectedByManager(host, framework.bindingId) else null
            var buildMessage: Int? = null
            pollHostRuntime(probe = {
                val reply = try {
                    withTimeoutOrNull(2500) { HookDiagnostics.requestHost(context, host, runtimeOnly = true) }
                } catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { null }
                buildMessage = moduleBuildMessage(reply, host)
                val warning = rootlessMessage(rootlessIssue(mode, manager, selected, hostResponded(reply, host)))
                if (warning != null) return@pollHostRuntime warning
                val published = mode != HostPackageMode.LOCAL_TOKI && request != null &&
                    withContext(Dispatchers.IO) { requestPublished(host, request) }
                runtimeStatus(reply, host, request, mode, published)
            }, update = { state = snapshot.copy(message = it, buildMessage = buildMessage) })
        }
    }
    return state
}
