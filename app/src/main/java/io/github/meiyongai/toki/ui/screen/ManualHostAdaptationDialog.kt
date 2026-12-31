package io.github.meiyongai.toki.subtitle.ui.screen

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.meiyongai.toki.subtitle.R
import io.github.meiyongai.toki.subtitle.hook.HostCompatibilityPreview
import io.github.meiyongai.toki.subtitle.provider.ConfigClient
import io.github.meiyongai.toki.subtitle.provider.ManualHostAdaptation
import io.github.meiyongai.toki.subtitle.util.TikTokInstallStatus
import io.github.meiyongai.toki.subtitle.util.TikTokVersionHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Saving a retry is not a scan-success receipt. The user controls the host restart. */
@Composable
internal fun ManualHostAdaptationDialog(
    initialHost: String?,
    loadHosts: suspend (Context) -> List<TikTokInstallStatus> = { ctx ->
        withContext(Dispatchers.IO) { TikTokVersionHelper.getInstalledTikTokStatuses(ctx) }
    },
    saveRequest: suspend (Context, String) -> Boolean = { ctx, host ->
        withContext(Dispatchers.IO) { saveManualHostAdaptation(ctx, host) }
    },
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val strings = context.resources
    val scope = rememberCoroutineScope()
    var hosts by remember { mutableStateOf<List<TikTokInstallStatus>?>(null) }
    var selected by remember { mutableStateOf<String?>(null) }
    var savedHost by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(Unit) {
        try {
            val available = loadHosts(context).filter {
                context.packageName !in ManualHostAdaptation.packages || it.packageName == context.packageName
            }
            val installed = available.filter { it.isInstalled }.mapNotNull { it.packageName }
            // A single installed host is unambiguous. Do not wait for another preferences
            // read when reopening immediately after a save. With two hosts the saved
            // selection can be newer than the parent screen at either entry point.
            selected = if (installed.size < 2) installed.firstOrNull() else {
                val preferred = withContext(Dispatchers.IO) {
                    HostCompatibilityPreview.preferredHost(context.applicationContext)
                }
                preferred?.takeIf { it in installed } ?: initialHost?.takeIf { it in installed }
                    ?: installed.first()
            }
            hosts = available
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { hosts = emptyList(); error = R.string.manual_adaptation_load_error }
    }
    fun open(host: String, information: Boolean) {
        try {
            require(host in ManualHostAdaptation.packages)
            val intent = if (information) Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$host"))
                else context.packageManager.getLaunchIntentForPackage(host) ?: throw IllegalStateException("No launcher")
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) { error = R.string.manual_adaptation_open_error }
    }
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(strings.getString(R.string.manual_adaptation_title)) },
        text = {
            // Dialog windows replace LocalContext; retain the selected module language for the body too.
            CompositionLocalProvider(LocalContext provides context) {
                ManualHostAdaptationContent(hosts, selected, savedHost, saving, error,
                    onSelected = { selected = it; error = null }, onOpen = { open(it, false) },
                    previewHost = (savedHost ?: selected)
                        ?.takeUnless { context.packageName in ManualHostAdaptation.packages })
            }
        },
        confirmButton = {
            TextButton(enabled = !saving && (savedHost != null || hosts.orEmpty().any { it.isInstalled && it.packageName == selected }),
                onClick = {
                    val saved = savedHost
                    if (saved != null) open(saved, true) else {
                        val target = selected ?: return@TextButton
                        saving = true; error = null
                        scope.launch {
                            val published = try { saveRequest(context.applicationContext, target) }
                                catch (cancel: CancellationException) { throw cancel }
                                catch (_: Exception) { null }
                            saving = false
                            when (published) {
                                true -> savedHost = target
                                false -> Unit // The current request displays its own delivery state.
                                null -> error = R.string.manual_adaptation_save_error
                            }
                        }
                    }
                }) { Text(strings.getString(if (savedHost == null) R.string.manual_adaptation_confirm else R.string.manual_adaptation_app_info)) }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !saving) { Text(strings.getString(R.string.common_close)) } }
    )
}

@Composable
internal fun ManualHostAdaptationContent(
    hosts: List<TikTokInstallStatus>?, selected: String?, savedHost: String?, saving: Boolean, error: Int?,
    onSelected: (String) -> Unit, onOpen: (String) -> Unit,
    previewHost: String? = null,
) {
    val strings = LocalContext.current.resources
    Column(Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(strings.getString(R.string.manual_adaptation_hint), style = MaterialTheme.typography.bodySmall)
        if (hosts == null) Text(strings.getString(R.string.manual_adaptation_loading))
        else if (hosts.none { it.isInstalled }) Text(strings.getString(R.string.manual_adaptation_none))
        hosts.orEmpty().forEach { host ->
            val name = host.packageName ?: return@forEach
            val enabled = host.isInstalled && !saving && savedHost == null
            Row(Modifier.fillMaxWidth().testTag("manual-host:$name").selectable(
                selected = selected == name, enabled = enabled, role = Role.RadioButton, onClick = { onSelected(name) })
                .padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = selected == name, onClick = null, enabled = enabled)
                Column(Modifier.weight(1f)) {
                    Text(strings.getString(if (name == ManualHostAdaptation.packages[0]) R.string.manual_adaptation_global else R.string.manual_adaptation_trill))
                    Text(if (host.isInstalled) strings.getString(R.string.manual_adaptation_host_info, name, host.versionName ?: strings.getString(R.string.common_unknown))
                        else strings.getString(R.string.manual_adaptation_not_installed, name), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (saving) LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let { Text(strings.getString(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        if (previewHost != null && !saving) key(previewHost) {
            LocalCompatibilityCheck(previewHost, error == R.string.manual_adaptation_save_error)
        }
        if (savedHost != null) {
            Text(strings.getString(R.string.manual_adaptation_saved, savedHost), Modifier.testTag("manual-adaptation-saved"))
            TextButton(onClick = { onOpen(savedHost) }) { Text(strings.getString(R.string.manual_adaptation_open)) }
        }
        Text(strings.getString(R.string.manual_adaptation_scope_note), style = MaterialTheme.typography.bodySmall)
        Text(strings.getString(R.string.manual_adaptation_registration_note), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun SavedLocalCheck(host: String, request: String, allowRetry: Boolean = false) {
    val context = LocalContext.current
    if (context.packageName in ManualHostAdaptation.packages) return
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val jobs by LocalPreview.updates.collectAsState()
    val job = jobs[host]?.takeIf { it.request == request }
    var loaded by remember(host, request) { mutableStateOf(false) }
    var result by remember(host, request) { mutableStateOf<HostCompatibilityPreview.Result?>(null) }
    LaunchedEffect(host, request, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            loaded = false
            result = null
            HostCompatibilityPreview.updates.collect {
                result = try {
                    withContext(Dispatchers.IO) {
                        HostCompatibilityPreview.previous(context.applicationContext, host, request)
                    }
                } catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { null }
                catch (_: LinkageError) { null }
                loaded = true
            }
        }
    }
    val matches = result
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        when {
            job?.progress != null -> PreviewProgress(job.progress)
            job != null && !job.failed -> LinearProgressIndicator(Modifier.fillMaxWidth())
            matches != null -> Text(context.getString(R.string.host_preview_result, matches.matched, matches.total),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("last-local-check"))
            loaded && (allowRetry || job?.failed == true) -> {
                if (job?.failed == true) Text(context.getString(R.string.host_preview_failed), color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = { LocalPreview.start(context, host, request, automatic = false) }) {
                    Text(context.getString(R.string.host_preview_action))
                }
            }
        }
    }
}

@Composable
private fun PreviewProgress(percent: Int) {
    LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth())
    Text(LocalContext.current.getString(R.string.host_preview_progress, percent),
        style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("local-check-progress"))
}

@Composable
private fun LocalCompatibilityCheck(host: String, deliveryFailed: Boolean) {
    val context = LocalContext.current
    val request = currentManualRequest(host)
    if (deliveryFailed) {
        // A failed write must never attach an independent check to the preceding delivered request.
        UnsavedCompatibilityCheck(host)
        return
    }
    if (request == null) return
    val message = hostRuntimeMessage(host, request)
    if (message != null) Text(context.getString(message), style = MaterialTheme.typography.bodySmall)
    SavedLocalCheck(host, request, allowRetry = shouldOfferLocalCheck(message))
}

internal fun shouldOfferLocalCheck(message: Int?) = message == R.string.host_scan_direct_wait ||
    message == R.string.host_scan_no_response || message == R.string.host_scan_unconfirmed ||
    message == R.string.host_scan_sync_pending || isRootlessIssue(message)

@Composable
private fun UnsavedCompatibilityCheck(host: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var progress by remember { mutableStateOf<Int?>(null) }
    var result by remember { mutableStateOf<HostCompatibilityPreview.Result?>(null) }
    var failed by remember { mutableStateOf(false) }
    val matches = result
    when {
        matches != null -> Text(context.getString(R.string.host_preview_result, matches.matched, matches.total),
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("local-check-result"))
        progress != null -> PreviewProgress(progress ?: 0)
        else -> {
            if (failed) Text(context.getString(R.string.host_preview_failed), color = MaterialTheme.colorScheme.error)
            OutlinedButton(onClick = {
                if (progress == null) {
                    progress = 0
                    failed = false
                    scope.launch {
                        try {
                            result = withContext(Dispatchers.IO) {
                                HostCompatibilityPreview.scan(context.applicationContext, host) {
                                    ensureActive()
                                    progress = it
                                }
                            }
                        } catch (cancel: CancellationException) { throw cancel }
                        catch (_: Exception) { failed = true }
                        catch (_: LinkageError) { failed = true }
                        finally { progress = null }
                    }
                }
            }) { Text(context.getString(R.string.host_preview_action)) }
        }
    }
}

/** Returns whether the locally saved request is also visible through the host's configuration channel. */
internal fun saveManualHostAdaptation(
    context: Context,
    target: String,
    enqueuePreview: (Context, String, String, Boolean) -> Unit = LocalPreview::start,
): Boolean {
    require(target in ManualHostAdaptation.packages)
    require(context.packageName !in ManualHostAdaptation.packages || context.packageName == target)
    check(TikTokVersionHelper.getInstalledTikTokStatuses(context).any { it.isInstalled && it.packageName == target })
    ConfigClient.init(context)
    val changes = ManualHostAdaptation.values(ConfigClient.getString(ManualHostAdaptation.KEY, ""), target)
    ConfigClient.putValues(context, changes)
    check(ConfigClient.getString(ManualHostAdaptation.KEY, "") == changes.getValue(ManualHostAdaptation.KEY))
    if (context.packageName !in ManualHostAdaptation.packages) {
        HostCompatibilityPreview.rememberHost(context, target)
        val request = checkNotNull(ManualHostAdaptation.requestId(changes.getValue(ManualHostAdaptation.KEY) as String, target))
        enqueuePreview(context, target, request, true)
        // The saved actions require readback from the selected channel. Only a live
        // reply for this request can confirm that the host actually read it.
        if (installedHostMode(context, target) == HostPackageMode.LOCAL_TOKI) {
            return try {
                matchesLocalRequest(ConfigClient.localHostSnapshot(context, target), target, request)
            } catch (_: Exception) { false }
        }
        return try { ConfigClient.deliveryConfirmed(changes) } catch (_: Exception) { false }
    }
    ConfigClient.syncError?.let { throw it }
    check(ConfigClient.deliveryConfirmed(changes)) { "Adaptation request has not reached host-readable storage" }
    return true
}

internal fun matchesLocalRequest(snapshot: android.os.Bundle, host: String, request: String): Boolean =
    ManualHostAdaptation.requestId(snapshot.getString(ManualHostAdaptation.KEY), host) == request
