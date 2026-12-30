package io.github.meiyongai.toki.subtitle.ui.screen

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import io.github.meiyongai.toki.subtitle.R
import io.github.meiyongai.toki.subtitle.provider.ManualHostAdaptation
import io.github.meiyongai.toki.subtitle.util.TikTokInstallStatus

/** The manager owns permission requests and execution. Opening this panel has no side effects. */
@Composable
internal fun HostControlPanel(
    hosts: List<TikTokInstallStatus>?,
    selected: String?,
    access: ShellAccess,
    busy: Boolean,
    feedback: Int?,
    onSelect: (String) -> Unit,
    onPermission: () -> Unit,
    onManager: () -> Unit,
    onAction: (HostAction) -> Unit,
    onDismiss: () -> Unit,
    requesting: Boolean = false,
) {
    // Capture the manager language before AlertDialog replaces LocalContext with its window.
    val context = LocalContext.current
    val installed = hosts.orEmpty().filter { it.isInstalled && it.packageName in ManualHostAdaptation.packages }
    val enabled = !busy && installed.any { it.packageName == selected }
    val granted = access.authorized && !requesting
    val status = access.statusLabel(requesting)
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        shape = MaterialTheme.shapes.large,
        containerColor = MaterialTheme.colorScheme.surface,
        properties = DialogProperties(dismissOnBackPress = !busy, dismissOnClickOutside = !busy),
        title = { Text(context.getString(R.string.host_control_title)) },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when {
                    hosts == null -> Text(context.getString(R.string.manual_adaptation_loading))
                    installed.isEmpty() -> Text(context.getString(R.string.manual_adaptation_none))
                    else -> Column(Modifier.selectableGroup()) {
                        for (host in installed) {
                            val pkg = host.packageName ?: continue
                            val label = if (pkg == ManualHostAdaptation.packages.first())
                                R.string.manual_adaptation_global else R.string.manual_adaptation_trill
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("control-host:$pkg")
                                    .selectable(selected = pkg == selected, enabled = !busy, role = Role.RadioButton,
                                        onClick = { onSelect(pkg) })
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                RadioButton(selected = pkg == selected, onClick = null, enabled = !busy)
                                Column(Modifier.weight(1f)) {
                                    Text(context.getString(label), style = MaterialTheme.typography.titleSmall)
                                    Text(context.getString(R.string.manual_adaptation_host_info, pkg,
                                        host.versionName ?: context.getString(R.string.common_unknown)),
                                        style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
                if (access.visible) {
                    Surface(
                        modifier = Modifier.fillMaxWidth().testTag("permission-status"),
                        shape = MaterialTheme.shapes.medium,
                        color = if (granted) MaterialTheme.colorScheme.secondaryContainer
                            else MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text(context.getString(status), style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                            if (!requesting) when (access) {
                                ShellAccess.SU_DENIED, ShellAccess.SU_REQUESTABLE, ShellAccess.REQUESTABLE -> Button(
                                    onClick = onPermission, enabled = !busy, modifier = Modifier.fillMaxWidth(),
                                    shape = MaterialTheme.shapes.small
                                ) { Text(context.getString(if (access.direct) R.string.host_su_permit else R.string.host_control_permit)) }
                                ShellAccess.OFFLINE, ShellAccess.UNSUPPORTED, ShellAccess.DENIED -> TextButton(
                                    onClick = onManager, enabled = !busy, modifier = Modifier.fillMaxWidth()
                                ) { Text(context.getString(R.string.host_control_manager)) }
                                else -> Unit
                            }
                        }
                    }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (feedback != null && feedback != status) {
                    Text(context.getString(feedback), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = if (feedback == R.string.host_control_stopped) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.error)
                }
                if (access.visible) Text(context.getString(R.string.host_control_warning), style = MaterialTheme.typography.bodySmall)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(shape = MaterialTheme.shapes.small, modifier = Modifier.weight(1f), enabled = enabled,
                        onClick = { onAction(HostAction.START) }) {
                        Text(context.getString(R.string.host_control_start))
                    }
                    if (access.visible) OutlinedButton(shape = MaterialTheme.shapes.small, modifier = Modifier.weight(1f), enabled = enabled && granted,
                        onClick = { onAction(HostAction.STOP) }) {
                        Text(context.getString(R.string.host_control_stop))
                    }
                }
                if (access.visible) Button(modifier = Modifier.fillMaxWidth(), enabled = enabled && granted,
                    shape = MaterialTheme.shapes.small,
                    onClick = { onAction(if (access.direct) HostAction.ROOT_RESTART else HostAction.RESTART) }) {
                    Text(context.getString(if (access.direct) R.string.host_control_root_restart else R.string.host_control_restart))
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = onDismiss) { Text(context.getString(R.string.common_close)) }
        }
    )
}
