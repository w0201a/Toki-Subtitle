package io.github.meiyongai.toki.subtitle.ui.screen

import android.os.Bundle
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.meiyongai.toki.subtitle.R
import io.github.meiyongai.toki.subtitle.hook.HookRuntime
import io.github.meiyongai.toki.subtitle.hook.OfflineCommentDownloadHook
import io.github.meiyongai.toki.subtitle.provider.HookDiagnostics
import io.github.meiyongai.toki.subtitle.ui.component.stableDialogHeight

/** Legacy partial also includes transient failures. Only preparedPartial is terminal there.
 * In SQLite, queued refers to registered work and excludes paused and partial videos. */
internal class OfflineCommentStatus(
    storage: String?,
    val videos: Int,
    val ready: Int,
    val queued: Int,
    val retrying: Int,
    partial: Int?,
    preparedPartial: Int?,
    verified: Boolean,
    network: Boolean,
    val networkBlocked: Int? = null,
    cacheEnabled: Boolean? = null,
) {
    private val sqlite = storage == "sqlite-v3"
    val engineLabel = when (storage) {
        "legacy-v1" -> R.string.offline_comment_status_legacy
        "sqlite-v3" -> R.string.offline_comment_status_v3
        else -> null
    }
    val queueLabel = if (sqlite) R.string.offline_comment_status_queued
        else R.string.offline_comment_status_awaiting_registration
    val finishedPartial = if (sqlite) partial ?: preparedPartial else preparedPartial
    private val workPending = queued > 0 || retrying > 0 ||
        (!sqlite && finishedPartial != null && videos - ready > finishedPartial)
    // Older hosts only report the cache switch. Newer ones check each pending task.
    val showCacheOff = verified && !sqlite && cacheEnabled == false && workPending
    val showNetworkHint = verified && !showCacheOff && if (sqlite && networkBlocked != null) networkBlocked > 0
        else !network && workPending
    val showRetryHint = verified && !showCacheOff && retrying > 0
}

private fun Bundle.cacheStatus() = OfflineCommentStatus(
    storage = getString("storage"),
    videos = getInt("videos"),
    ready = getInt("ready"),
    queued = getInt("queued"),
    retrying = getInt("retrying"),
    partial = getInt("partial").takeIf { containsKey("partial") },
    preparedPartial = getInt("preparedPartial").takeIf { containsKey("preparedPartial") },
    verified = getBoolean("verified"),
    network = getBoolean("network"),
    networkBlocked = getInt("networkBlocked").takeIf { containsKey("networkBlocked") },
    cacheEnabled = getBoolean("cacheEnabled").takeIf { containsKey("cacheEnabled") }
)

/** Explicit settings-only read. No broadcasts, polling, overlays or requests until the user opens this dialog. */
@Composable
internal fun OfflineCommentStatusSection() {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var reports by remember { mutableStateOf<List<Pair<String, Bundle>>>(emptyList()) }
    LaunchedEffect(open, refresh) {
        if (open) {
            loading = true
            reports = emptyList()
            reports = try {
                val local = OfflineCommentDownloadHook.statusSnapshot()
                if (local != null) listOf((HookRuntime.hostContext?.packageName ?: "Toki") to local)
                else {
                    val sessions = HookDiagnostics.request(context)
                    HookDiagnostics.hosts.mapNotNull { host -> sessions.getBundle(host)?.getBundle("offlineComments")?.let { host to it } }
                }
            } catch (_: Exception) { emptyList() }
            loading = false
        }
    }
    TextButton(onClick = { open = true }, modifier = Modifier.padding(horizontal = 12.dp)) {
        Text(context.getString(R.string.offline_comment_status_open))
    }
    if (open) AlertDialog(onDismissRequest = { open = false },
        title = { Text(context.getString(R.string.offline_comment_status_title)) },
        text = {
            Column(Modifier.stableDialogHeight(360.dp).verticalScroll(rememberScrollState())) {
                Text(context.getString(R.string.offline_comment_status_hint), style = MaterialTheme.typography.bodySmall)
                if (loading) Text(context.getString(R.string.offline_comments_loading), Modifier.padding(top = 12.dp))
                else if (reports.isEmpty()) Text(context.getString(R.string.offline_comment_status_unavailable), Modifier.padding(top = 12.dp))
                if (!loading) for ((host, report) in reports) {
                    val status = report.cacheStatus()
                    Text(host, Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleSmall)
                    status.engineLabel?.let { Text(context.getString(it), style = MaterialTheme.typography.bodySmall) }
                    Text(context.getString(R.string.offline_comment_status_values, status.videos, report.getInt("originals"),
                        report.getInt("sourcesReady"), status.ready, status.retrying, report.getInt("batchSize")))
                    status.finishedPartial?.let { Text(context.getString(R.string.offline_comment_status_partial, it)) }
                    Text(context.getString(status.queueLabel, status.queued))
                    report.getInt("localOnly").takeIf { it > 0 }?.let {
                        Text(context.getString(R.string.offline_comment_status_local_only, it))
                    }
                    if (report.containsKey("running") && report.containsKey("paused")) {
                        Text(context.getString(R.string.offline_comment_status_active,
                            report.getInt("running"), report.getInt("paused")))
                    }
                    if (report.containsKey("mediaReady")) Text(context.getString(R.string.offline_comment_media_status, report.getInt("mediaReady"), report.getInt("commentLimit")))
                    if (!report.getBoolean("verified")) Text(context.getString(R.string.offline_comment_status_preparing))
                    else if (status.showCacheOff) Text(context.getString(R.string.offline_comment_status_cache_off))
                    else if (status.showNetworkHint) {
                        val count = status.networkBlocked
                        Text(if (count == null) context.getString(R.string.offline_comment_status_wait_network)
                            else context.getString(R.string.offline_comment_status_blocked, count))
                    }
                    val failure = report.getString("failure").orEmpty()
                    if (status.showRetryHint) Text(context.getString(when {
                        "stage=translation" in failure -> R.string.offline_comment_status_translation_retry
                        "stage=source" in failure -> R.string.offline_comment_status_source_retry
                        else -> R.string.offline_comment_status_retry
                    }), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }, confirmButton = { TextButton(onClick = { open = false }) { Text(context.getString(R.string.common_done)) } },
        dismissButton = { TextButton(onClick = { refresh++ }, enabled = !loading) { Text(context.getString(R.string.offline_comment_status_refresh)) } })
}
