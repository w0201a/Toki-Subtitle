package io.github.meiyongai.toki.subtitle.ui.screen

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.meiyongai.toki.subtitle.R
import io.github.meiyongai.toki.subtitle.hook.CleanupDiscovery
import io.github.meiyongai.toki.subtitle.hook.DiscoverySelection
import io.github.meiyongai.toki.subtitle.hook.HookRuntime
import io.github.meiyongai.toki.subtitle.model.SharePanelPolicy
import io.github.meiyongai.toki.subtitle.provider.ConfigClient
import io.github.meiyongai.toki.subtitle.provider.ConfigSnapshot
import io.github.meiyongai.toki.subtitle.provider.HookDiagnostics
import io.github.meiyongai.toki.subtitle.ui.component.CompactPreferenceSwitch
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import io.github.meiyongai.toki.subtitle.ui.component.PreferenceItem
import io.github.meiyongai.toki.subtitle.ui.component.getGroupedShape
import io.github.meiyongai.toki.subtitle.ui.component.stableDialogHeight
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

private data class DiscoveryReport(val host: String, val rows: List<String>, val seen: Set<String>, val cached: Boolean)

/** Always use the editing snapshot so both settings surfaces show the same choices as Page cleanup. */
internal class DiscoveryChoices(private val snapshot: ConfigSnapshot) {
    private val validated = try {
        DiscoverySelection.parse(snapshot.string(DiscoverySelection.KEY))
    } catch (_: IllegalArgumentException) { null }
    private val selected = validated.orEmpty()
    private val custom = if (snapshot.boolean(SharePanelPolicy.CUSTOM_ENABLED))
        SharePanelPolicy.customKeys(snapshot.string(SharePanelPolicy.CUSTOM_KEYS).orEmpty()) else emptySet()

    fun custom(row: String) = row.startsWith("share:") && row.substringAfter(':') in custom
    fun selected(row: String) = DiscoverySelection.page(row)?.let { snapshot.boolean(it.key) } ?: (row in selected)
    fun hidden(row: String) = selected(row) || custom(row)
    fun outside(visible: Set<String>) = selected - visible

    // A click writes one existing switch or the current set with just this row updated.
    fun change(row: String, hide: Boolean): Map<String, Any> {
        require(DiscoverySelection.allows(row) && !(hide && custom(row)))
        DiscoverySelection.page(row)?.let { return mapOf(it.key to hide) }
        // An older or incompatible rule must not be silently discarded when another one changes.
        requireNotNull(validated)
        val next = if (hide) selected + row else selected - row
        return mapOf(DiscoverySelection.KEY to DiscoverySelection.encode(next))
    }
}

private fun discoveryAreaTitle(area: String) = when (area) {
    "top" -> R.string.layout_top
    "toolbar" -> R.string.discovery_toolbar
    "bottom" -> R.string.layout_bottom
    "share" -> R.string.share_cleanup_title
    "side" -> R.string.discovery_side
    "search" -> R.string.page_cleanup_search
    "inbox" -> R.string.page_cleanup_inbox
    "video" -> R.string.page_cleanup_video
    else -> R.string.discovery_profile
}

@Composable
private fun DiscoveryRow(row: String, choices: DiscoveryChoices, fresh: Boolean, includeArea: Boolean,
                         saveFailed: Boolean, onChange: (String, Boolean) -> Unit) {
    val context = LocalContext.current
    val item = DiscoverySelection.page(row)
    val selected = choices.selected(row)
    val custom = choices.custom(row)
    val allowed = DiscoverySelection.allows(row)
    val id = row.substringAfter(':')
    val title = when {
        item != null -> context.getString(item.title)
        includeArea -> context.getString(discoveryAreaTitle(row.substringBefore(':'))) + " · " + id
        else -> id
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            if (fresh) Text(context.getString(R.string.discovery_new), style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary)
            Text(title, style = MaterialTheme.typography.bodyMedium)
            val summary = when {
                custom -> context.getString(R.string.discovery_manual_share)
                !allowed -> context.getString(R.string.discovery_unavailable)
                item != null -> id + " · " + context.getString(item.summary)
                else -> null
            }
            if (summary != null) Text(summary, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (saveFailed) Text(context.getString(R.string.page_cleanup_save_error),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        if (allowed && (!custom || selected)) {
            if (selected) OutlinedButton(onClick = { onChange(row, false) }) {
                Text(context.getString(if (custom) R.string.discovery_remove_rule else R.string.discovery_restore))
            } else FilledTonalButton(onClick = { onChange(row, true) }) {
                Text(context.getString(R.string.discovery_hide))
            }
        }
    }
}

/** Explicit metadata-only query. A report alone never changes a visibility setting. */
@Composable
internal fun CleanupDiscoverySection() {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("cleanup_discovery_seen", Context.MODE_PRIVATE) }
    fun clearResults() {
        if (HookDiagnostics.hosts.none { prefs.contains(it) || prefs.contains("history_$it") }) return
        val edit = prefs.edit()
        for (host in HookDiagnostics.hosts) edit.remove(host).remove("history_$host")
        edit.apply()
    }
    var enabled by remember { mutableStateOf(ConfigClient.getBoolean(context, CleanupDiscovery.ENABLED)) }
    var open by remember { mutableStateOf(false) }
    val jump = LocalCleanupJump.current
    LaunchedEffect(jump) {
        if (jump?.hit?.section == R.string.discovery_title) open = true
    }
    var refresh by remember { mutableIntStateOf(0) }
    var reports by remember { mutableStateOf(emptyList<DiscoveryReport>()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun currentChoices() = DiscoveryChoices(ConfigClient.layoutSnapshot(context))
    var choices by remember(context) { mutableStateOf(currentChoices()) }
    fun change(row: String, hide: Boolean) {
        try {
            ConfigClient.putValues(context, currentChoices().change(row, hide))
            choices = currentChoices()
            error = null
        } catch (_: Exception) { error = row }
    }
    DisposableEffect(context) {
        val subscription = ConfigClient.addStateListener { snapshot ->
            if (snapshot == null) return@addStateListener
            enabled = ConfigClient.getBoolean(context, CleanupDiscovery.ENABLED)
            if (!enabled) clearResults()
            choices = currentChoices()
        }
        onDispose { subscription.close() }
    }
    LaunchedEffect(enabled, refresh) {
        reports = emptyList()
        loading = enabled
        if (!enabled) return@LaunchedEffect
        try {
            val local = HookRuntime.hostContext?.packageName
            reports = HookDiagnostics.hosts.mapNotNull { host ->
                if (local != null && local != host) return@mapNotNull null
                val values = if (local == host) CleanupDiscovery.snapshot()
                    else try {
                        withTimeoutOrNull(3500L) {
                            HookDiagnostics.requestHost(context, host, discoveryOnly = true)
                                .getBundle(host)?.getStringArrayList(CleanupDiscovery.REPORT)
                        }
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (_: RuntimeException) {
                        null
                    }
                if (!enabled) return@mapNotNull null
                // The standalone app cannot access host storage. Retain only its last validated reply.
                val key = "history_$host"
                val saved = if (local == null) prefs.getString(key, null) else null
                val rows = if (values == null) CleanupDiscovery.decode(saved).ifEmpty { return@mapNotNull null }
                    else CleanupDiscovery.parse(values)
                if (local == null && values != null) {
                    val encoded = rows.joinToString("\n").ifEmpty { null }
                    if (encoded != saved) prefs.edit().putString(key, encoded).apply()
                }
                val previous = prefs.getStringSet(host, emptySet()).orEmpty().filterTo(linkedSetOf()) {
                    it.length <= 89 && CleanupDiscovery.valid(it.substringBefore(':'), it.substringAfter(':', ""))
                }
                val seen = CleanupDiscovery.withProfileBaseline(previous, rows)
                if (seen != previous) prefs.edit().putStringSet(host, seen).apply()
                DiscoveryReport(host, rows, seen, values == null)
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            reports = emptyList()
        } finally {
            loading = false
        }
    }
    val title = context.getString(R.string.discovery_title)
    val status = when {
        !enabled -> context.getString(R.string.status_disabled)
        loading -> null
        reports.isEmpty() -> context.getString(R.string.offline_comment_status_unavailable)
        else -> context.getString(R.string.discovery_counts,
            reports.sumOf { report -> report.rows.count { it !in report.seen } },
            reports.sumOf { it.rows.size }, reports.sumOf { it.rows.count(choices::hidden) })
    }
    PreferenceItem(title = title, summary = status, shape = getGroupedShape(0, 1), onClick = { open = true })
    if (!open) return
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(title) },
        confirmButton = {
            TextButton(onClick = { open = false }) { Text(context.getString(R.string.common_done)) }
        },
        text = {
            Column(Modifier.stableDialogHeight(460.dp).verticalScroll(rememberScrollState())) {
                CompactPreferenceSwitch(title = context.getString(R.string.discovery_title), checked = enabled,
                    modifier = Modifier.padding(horizontal = 12.dp), summary = context.getString(R.string.discovery_hint),
                    onCheckedChange = { value ->
                        try {
                            ConfigClient.putBoolean(context, CleanupDiscovery.ENABLED, value)
                            enabled = value
                            if (!value) clearResults()
                            error = null
                        } catch (_: Exception) { error = CleanupDiscovery.ENABLED }
                    })
                if (error == CleanupDiscovery.ENABLED) Text(context.getString(R.string.page_cleanup_save_error),
                    color = MaterialTheme.colorScheme.error)
                val visible: Set<String> = if (enabled) reports.flatMapTo(mutableSetOf()) { it.rows } else emptySet()
                val outside = choices.outside(visible)
                if (outside.isNotEmpty()) Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                    Text(context.getString(R.string.discovery_selection), style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(vertical = 8.dp))
                    for (row in outside) DiscoveryRow(row, choices, false, true, error == row, ::change)
                }
                if (enabled) Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                    Text(context.getString(R.string.discovery_history_hint), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 4.dp))
                    Text(context.getString(R.string.discovery_action_hint), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 4.dp))
                    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else if (reports.isEmpty()) Text(context.getString(R.string.offline_comment_status_unavailable),
                        style = MaterialTheme.typography.bodySmall)
                    for (report in reports) {
                        val fresh = report.rows.filterNot { it in report.seen }
                        if (reports.size > 1) Text(report.host, style = MaterialTheme.typography.labelMedium)
                        if (report.cached) Text(context.getString(R.string.discovery_history_cached),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        Text(context.getString(R.string.discovery_counts, fresh.size, report.rows.size, report.rows.count(choices::hidden)),
                            style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(vertical = 8.dp))
                        for (area in CleanupDiscovery.areas) {
                            val items = report.rows.filter { it.startsWith("$area:") }
                            if (items.isEmpty()) continue
                            Text(context.getString(discoveryAreaTitle(area)), style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp))
                            for (row in items.sortedBy { it in report.seen }) {
                                DiscoveryRow(row, choices, row in fresh, false, error == row, ::change)
                            }
                        }
                        if (fresh.isNotEmpty()) TextButton(onClick = {
                            val seen = ((report.seen - report.rows.toSet()).toList().takeLast(256) + report.rows).toSet()
                            prefs.edit().putStringSet(report.host, seen).apply()
                            reports = reports.map { if (it.host == report.host) it.copy(seen = seen) else it }
                        }) { Text(context.getString(R.string.discovery_mark_seen)) }
                    }
                    TextButton(enabled = !loading, onClick = { refresh++ }) { Text(context.getString(R.string.offline_comment_status_refresh)) }
                }
            }
        }
    )
}
