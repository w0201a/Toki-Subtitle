package io.github.meiyongai.toki.subtitle.ui.screen

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import android.app.Activity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewModelScope
import androidx.compose.runtime.DisposableEffect
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.withResumed
import io.github.meiyongai.toki.subtitle.BuildConfig
import io.github.meiyongai.toki.subtitle.R
import io.github.meiyongai.toki.subtitle.update.AppRelease
import io.github.meiyongai.toki.subtitle.update.ReleaseVersion
import io.github.meiyongai.toki.subtitle.update.UpdateEngine
import io.github.meiyongai.toki.subtitle.update.UpdatePreferences
import io.github.meiyongai.toki.subtitle.update.UpdateResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun ShellAccess.statusLabel(pending: Boolean): Int = if (pending) R.string.host_permission_wait else when (this) {
    ShellAccess.HIDDEN, ShellAccess.CHECKING -> R.string.host_control_checking
    ShellAccess.MISSING -> R.string.host_control_missing
    ShellAccess.OFFLINE -> R.string.host_control_offline
    ShellAccess.UNSUPPORTED -> R.string.host_control_unsupported
    ShellAccess.REQUESTABLE -> R.string.host_control_requestable
    ShellAccess.DENIED -> R.string.host_control_denied
    ShellAccess.ADB -> R.string.host_control_adb
    ShellAccess.ROOT -> R.string.host_control_root
    ShellAccess.SU_REQUESTABLE -> R.string.host_su_requestable
    ShellAccess.SU_DENIED -> R.string.host_su_denied
    ShellAccess.SU_GRANTED -> R.string.host_su_granted
}

@Composable
internal fun PermissionNotice(access: ShellAccess, requesting: Boolean, onControl: () -> Unit) {
    if (!access.visible) return
    val strings = LocalContext.current.resources
    val title = if (access.direct) R.string.host_su_title else R.string.host_adb_title
    val colors = MaterialTheme.colorScheme
    Surface(onClick = onControl, color = if (access.authorized) colors.secondaryContainer else colors.primaryContainer,
        shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth().testTag("permission-notice")) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(strings.getString(title), style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            Text(strings.getString(access.statusLabel(requesting)), style = MaterialTheme.typography.bodyMedium)
            Text(strings.getString(R.string.host_permission_scope), style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 4.dp))
        }
    }
}

/** A restored dialog or a previously installed build must never advertise an obsolete release. */
internal class HomeUpdateEntry(installed: ReleaseVersion, candidate: AppRelease?) {
    val available = candidate?.takeIf { it.version > installed }
    val label = "v${available?.version ?: installed}"
}

/** Keep one automatic request through configuration changes, including a network call still in flight. */
internal class UpdateVisit : ViewModel() {
    private var work: Deferred<Pair<UpdateEngine, UpdateResult>>? = null
    private var delivered = false
    fun entered() = work != null
    suspend fun poll(engine: UpdateEngine): Pair<UpdateEngine, UpdateResult>? {
        if (delivered) return null
        val request = work ?: viewModelScope.async(Dispatchers.IO) {
            val current = engine.forVisit()
            current to current.check(false)
        }
            .also { work = it }
        val result = request.await()
        return result.takeIf { work === request && !delivered }
    }
    fun delivered() { delivered = true }
    fun leave() {
        work?.cancel()
        work = null
        delivered = false
    }
}

/** The standalone home toolbar keeps automatic checks active even when the panel is closed. */
@Composable
internal fun AppUpdateSection(onOpenUrl: (String) -> Unit, engine: UpdateEngine? = null, showLabel: Boolean = true,
    showEntry: Boolean = true) {
    val context = LocalContext.current
    val strings = context.resources
    val owner = LocalLifecycleOwner.current
    val lifecycle = owner.lifecycle
    val visit = remember(owner) { ViewModelProvider(owner as ViewModelStoreOwner)[UpdateVisit::class.java] }
    val updater = remember(engine, context.applicationContext) { engine ?: UpdatePreferences.engine(context, BuildConfig.VERSION_NAME) }
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var ignoring by remember { mutableStateOf(false) }
    var ignoreFailed by remember { mutableStateOf(false) }
    var panelOpen by rememberSaveable { mutableStateOf(false) }
    var feedback by rememberSaveable { mutableStateOf<Int?>(null) }
    var availableJson by rememberSaveable { mutableStateOf<String?>(null) }
    var noticeOpen by rememberSaveable { mutableStateOf(false) }
    var currentNotes by rememberSaveable { mutableStateOf(false) }
    val home = remember(updater, availableJson) {
        HomeUpdateEntry(updater.installed, availableJson?.let(AppRelease::fromCache))
    }
    val available = home.available

    suspend fun check(manual: Boolean) {
        if (checking || ignoring) return
        checking = true
        if (manual) feedback = null
        try {
            val (origin, result) = if (manual) updater to withContext(Dispatchers.IO) { updater.check(true) }
                else visit.poll(updater) ?: return
            when (result) {
                is UpdateResult.Available -> {
                    lifecycle.withResumed { Unit }
                    if (withContext(Dispatchers.IO) { origin.claimNotice(result.release, manual) }) {
                        availableJson = result.release.encode()
                        feedback = null
                        ignoreFailed = false
                        noticeOpen = true
                    } else if (manual) {
                        availableJson = null
                        noticeOpen = false
                        feedback = R.string.app_update_failed
                    }
                }
                UpdateResult.UpToDate, UpdateResult.Failed -> {
                    availableJson = null
                    noticeOpen = false
                    if (manual) feedback = if (result == UpdateResult.UpToDate) R.string.app_update_latest
                        else R.string.app_update_failed
                }
                UpdateResult.NotDue -> {
                    availableJson = null
                    noticeOpen = false
                }
                UpdateResult.Busy -> if (manual) feedback = R.string.app_update_failed
            }
            if (!manual) visit.delivered()
        } finally { checking = false }
    }

    DisposableEffect(owner, visit) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && (owner as? Activity)?.isChangingConfigurations != true) {
                visit.leave()
                noticeOpen = false
                availableJson = null
                ignoreFailed = false
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(lifecycle, updater) {
        // An interruption that only pauses the activity is still the same visit.
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (!visit.entered()) {
                // A saved window may predate a choice made in the other app.
                noticeOpen = false
                availableJson = null
            }
            lifecycle.withResumed { Unit }
            check(manual = false)
            awaitCancellation()
        }
    }
    val title = strings.getString(R.string.app_update_title)
    val newVersion = available?.let { strings.getString(R.string.app_update_available, it.version.toString()) }
    val description = newVersion ?: "${home.label} · ${strings.getString(R.string.app_update_manual)}"
    val entry = Modifier.testTag("home-updates").semantics { contentDescription = description }
    val expanded = showLabel && home.label.length <= 12 && LocalDensity.current.fontScale <= 1.15f
    val openPanel = { panelOpen = true }
    val padding = PaddingValues(horizontal = 10.dp)
    if (showEntry && available == null) {
        if (expanded) {
            TextButton(onClick = openPanel, modifier = entry, contentPadding = padding) {
                Text(home.label, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
        } else {
            IconButton(onClick = openPanel, modifier = entry) { Icon(Icons.Outlined.Info, null) }
        }
    } else if (showEntry && expanded) {
        FilledTonalButton(onClick = openPanel, modifier = entry,
            shape = MaterialTheme.shapes.medium, contentPadding = padding) {
            Icon(Icons.Outlined.SystemUpdate, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(home.label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    } else if (showEntry) {
        FilledTonalIconButton(onClick = openPanel, modifier = entry) {
            Icon(Icons.Outlined.SystemUpdate, null)
        }
    }
    if (noticeOpen && available != null) {
        ReleaseNotesDialog(requireNotNull(newVersion),
            available.notes.ifBlank { strings.getString(R.string.app_update_notes_empty) },
            onDismiss = { ignoreFailed = false; noticeOpen = false },
            ignoring = ignoring, ignoreFailed = ignoreFailed, checking = checking,
            onIgnore = {
                if (!ignoring && !checking) {
                    ignoring = true
                    scope.launch {
                        try {
                            ignoreFailed = !withContext(Dispatchers.IO) { updater.ignore(available) }
                            if (!ignoreFailed) {
                                availableJson = null
                                noticeOpen = false
                            }
                        } finally { ignoring = false }
                    }
                }
            },
            onOpen = { onOpenUrl(available.pageUrl) })
    } else if (currentNotes) {
        ReleaseNotesDialog("${BuildConfig.VERSION_NAME} · ${strings.getString(R.string.app_update_current_notes)}",
            strings.getString(R.string.toki_current_changes), onDismiss = { currentNotes = false })
    } else if (panelOpen) {
        AlertDialog(onDismissRequest = { panelOpen = false },
            title = { Text(title) },
            text = {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    Text("Toki Subtitle  v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                        style = MaterialTheme.typography.titleSmall, modifier = Modifier.testTag("installed-version"))
                    Spacer(Modifier.height(8.dp))
                    Text(strings.getString(R.string.app_update_policy), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (newVersion != null) {
                        TextButton(onClick = { noticeOpen = true }, enabled = !checking,
                            modifier = Modifier.fillMaxWidth().testTag("available-release-notes")) {
                            Text(newVersion)
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    FilledTonalButton(enabled = !checking, onClick = { scope.launch { check(manual = true) } },
                        shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth().testTag("manual-update-check")) {
                        Text(strings.getString(if (checking) R.string.app_update_checking else R.string.app_update_manual))
                    }
                    feedback?.let {
                        Text(strings.getString(it), style = MaterialTheme.typography.bodySmall,
                            color = if (it == R.string.app_update_failed) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 6.dp).testTag("manual-update-result")
                                .semantics { liveRegion = LiveRegionMode.Polite })
                    }
                    TextButton(onClick = { currentNotes = true }, modifier = Modifier.fillMaxWidth().testTag("current-release-notes")) {
                        Text(strings.getString(R.string.app_update_current_notes))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { panelOpen = false }) { Text(strings.getString(R.string.common_close)) } })
    }
}

@Composable
private fun ReleaseNotesDialog(title: String, notes: String, onDismiss: () -> Unit, onOpen: (() -> Unit)? = null,
    onIgnore: (() -> Unit)? = null, ignoring: Boolean = false, ignoreFailed: Boolean = false, checking: Boolean = false) {
    val strings = LocalContext.current.resources
    AlertDialog(onDismissRequest = { if (!ignoring) onDismiss() },
        title = { Text(title) },
        text = { Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
            if (onIgnore != null) {
                TextButton(onClick = onIgnore, enabled = !ignoring && !checking,
                    modifier = Modifier.fillMaxWidth().testTag("ignore-update-version")) {
                    Text(strings.getString(R.string.app_update_ignore))
                }
                if (ignoreFailed) Text(strings.getString(R.string.app_update_ignore_failed),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
            Text(strings.getString(R.string.app_update_notes), style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))
            // Plain text only: remote release notes never become executable HTML or arbitrary links.
            Text(notes, style = MaterialTheme.typography.bodyMedium)
        } },
        confirmButton = { TextButton(onClick = onOpen ?: onDismiss, enabled = !ignoring) {
            Text(strings.getString(if (onOpen == null) R.string.common_close else R.string.app_update_open))
        } },
        dismissButton = { if (onOpen != null) TextButton(onClick = onDismiss, enabled = !ignoring) {
            Text(strings.getString(R.string.common_close))
        } })
}
