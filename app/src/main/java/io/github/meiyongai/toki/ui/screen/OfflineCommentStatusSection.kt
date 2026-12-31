package io.github.meiyongai.toki.subtitle.ui.screen

import android.content.Context
import android.os.Bundle
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.meiyongai.toki.subtitle.R
import io.github.meiyongai.toki.subtitle.hook.HookRuntime
import io.github.meiyongai.toki.subtitle.hook.OfflineCommentDownloadHook
import io.github.meiyongai.toki.subtitle.provider.HookDiagnostics
import io.github.meiyongai.toki.subtitle.ui.component.stableDialogHeight
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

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
    val readFailed: Boolean = false,
    scanning: Boolean = false,
    val scanVideos: Int = -1,
    scanFailed: Boolean = false,
    val translationReady: Int? = null,
    val pendingSource: Int? = null,
    val pendingTranslation: Int? = null,
    val pendingMedia: Int? = null,
    val limited: Int? = null,
) {
    // Scan results describe the offline library, not the denominator of registered work.
    val scanLabel = when {
        scanning -> R.string.offline_comment_status_scanning
        scanFailed -> R.string.offline_comment_status_scan_failed
        scanVideos >= 0 -> R.string.offline_comment_status_scanned
        else -> null
    }
    val readyFraction = if (verified && !readFailed && videos > 0 && ready in 0..videos)
        ready.toFloat() / videos else null
    private val sqlite = storage == "sqlite-v3"
    val engineLabel = when (storage) {
        "legacy-v1" -> R.string.offline_comment_status_legacy
        "sqlite-v3" -> R.string.offline_comment_status_v3
        else -> null
    }
    val queueLabel = if (sqlite) R.string.offline_comment_status_queued
        else R.string.offline_comment_status_awaiting_registration
    val finishedPartial = (if (sqlite) partial ?: preparedPartial else preparedPartial)
        ?.takeIf { ready in 0..videos && it in 0..(videos - ready) }
    // Legacy queued is a separate registration queue. The three lanes can overlap on one video.
    // SQLite also has paused and local-only videos, so its remainder is not a pending count.
    val remaining = if (!sqlite && verified && !readFailed && finishedPartial != null)
        videos - ready - finishedPartial else null
    val settled = ready + (finishedPartial ?: 0)
    val progressFraction = readyFraction?.let { settled.toFloat() / videos }
    private val workPending = retrying > 0 || if (sqlite) queued > 0 else
        (remaining ?: 0) > 0 || (pendingSource ?: 0) > 0 || (pendingTranslation ?: 0) > 0 || (pendingMedia ?: 0) > 0
    // Older hosts only report the cache switch. Newer ones check each pending task.
    val showCacheOff = verified && !readFailed && !sqlite && cacheEnabled == false && (workPending || queued > 0)
    val showNetworkHint = verified && !readFailed && !showCacheOff && if (sqlite && networkBlocked != null) networkBlocked > 0
        else !network && workPending
    val showRetryHint = verified && !readFailed && !showCacheOff && retrying > 0
}

private fun Bundle.reportCount(name: String) = getInt(name, -1).takeIf { it >= 0 }

internal fun Bundle.cacheStatus() = OfflineCommentStatus(
    storage = getString("storage"),
    videos = getInt("videos"),
    ready = getInt("ready"),
    queued = getInt("queued"),
    retrying = getInt("retrying"),
    partial = reportCount("partial"),
    preparedPartial = reportCount("preparedPartial"),
    verified = getBoolean("verified"),
    network = getBoolean("network"),
    networkBlocked = getInt("networkBlocked").takeIf { containsKey("networkBlocked") },
    cacheEnabled = getBoolean("cacheEnabled").takeIf { containsKey("cacheEnabled") },
    readFailed = getBoolean("readFailed"),
    scanning = getBoolean("scanning"),
    scanVideos = getInt("scanVideos", -1),
    scanFailed = getBoolean("scanFailed"),
    translationReady = reportCount("translationReady"),
    pendingSource = reportCount("pendingSource"),
    pendingTranslation = reportCount("pendingTranslation"),
    pendingMedia = reportCount("pendingMedia"),
    limited = reportCount("limited")
)

/** Read published counts only. Never start a host, scan the library or load diagnostic logs. */
private suspend fun offlineReports(context: Context): List<Pair<String, Bundle>> {
    val local = HookRuntime.hostContext
    if (local != null || context.packageName in HookDiagnostics.hosts) {
        val report = withContext(Dispatchers.Default) { OfflineCommentDownloadHook.statusSnapshot() }
        return if (report == null) emptyList() else listOf((local?.packageName ?: context.packageName) to report)
    }
    return HookDiagnostics.hosts.mapNotNull { host ->
        try {
            withTimeoutOrNull(2500L) {
                HookDiagnostics.requestHost(context, host, runtimeOnly = true)
                    .getBundle(host)?.getBundle("offlineComments")?.let { host to it }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }
}

@Composable
internal fun OfflineCommentStatusSection(downloadEnabled: Boolean, needsCache: Boolean) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var visible by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var reports by remember(context, downloadEnabled) { mutableStateOf<List<Pair<String, Bundle>>>(emptyList()) }
    val observing = open || (downloadEnabled && visible)
    LaunchedEffect(context, lifecycle, observing, downloadEnabled, refresh) {
        if (!observing) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            do {
                loading = true
                try {
                    reports = offlineReports(context)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    reports = emptyList()
                } finally {
                    loading = false
                }
                // An explicit query while caching is off is a single read.
                if (!downloadEnabled) break
                delay(8_000L)
            } while (true)
        }
    }
    Column(Modifier.fillMaxWidth().onGloballyPositioned {
        visible = !it.boundsInWindow().isEmpty
    }.padding(horizontal = 12.dp, vertical = 4.dp)) {
        if (needsCache) Text(context.getString(R.string.offline_comment_status_needs_cache),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        if (downloadEnabled) {
            Text(context.getString(R.string.offline_comment_status_title), style = MaterialTheme.typography.titleSmall)
            OfflineCommentReports(reports, loading, details = false)
        }
        TextButton(onClick = { open = true }) {
            Text(context.getString(R.string.offline_comment_status_open))
        }
    }
    if (open) AlertDialog(onDismissRequest = { open = false },
        title = { Text(context.getString(R.string.offline_comment_status_title)) },
        text = {
            Column(Modifier.stableDialogHeight(360.dp).verticalScroll(rememberScrollState())) {
                Text(context.getString(R.string.offline_comment_status_hint), style = MaterialTheme.typography.bodySmall)
                OfflineCommentReports(reports, loading, details = true)
            }
        }, confirmButton = { TextButton(onClick = { open = false }) { Text(context.getString(R.string.common_done)) } },
        dismissButton = { TextButton(onClick = { refresh++ }, enabled = !loading) { Text(context.getString(R.string.offline_comment_status_refresh)) } })
}

@Composable
private fun OfflineCommentReports(reports: List<Pair<String, Bundle>>, loading: Boolean, details: Boolean) {
    val context = LocalContext.current
    if (reports.isEmpty()) {
        Text(context.getString(if (loading) R.string.offline_comments_loading else R.string.offline_comment_status_unavailable),
            Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall)
        return
    }
    for ((host, report) in reports) {
        val status = report.cacheStatus()
        if (details || reports.size > 1) Text(host, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleSmall)
        if (details) status.engineLabel?.let { Text(context.getString(it), style = MaterialTheme.typography.bodySmall) }
        status.scanLabel?.let {
            Text(if (it == R.string.offline_comment_status_scanned) context.getString(it, status.scanVideos)
                else context.getString(it), style = MaterialTheme.typography.bodySmall)
        }
        if (status.readFailed) {
            Text(context.getString(R.string.offline_comment_status_read_failed), color = MaterialTheme.colorScheme.error)
            continue
        }
        status.progressFraction?.let { fraction ->
            if ((status.finishedPartial ?: 0) > 0) {
                Text(context.getString(R.string.offline_comment_status_settled, status.settled, status.videos))
            }
            LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
        }
        if (details) {
            Text(context.getString(R.string.offline_comment_status_values, status.videos, report.getInt("originals"),
                report.getInt("sourcesReady"), status.ready, status.retrying, report.getInt("batchSize")))
            status.finishedPartial?.let { Text(context.getString(R.string.offline_comment_status_partial, it)) }
            status.translationReady?.let { Text(context.getString(R.string.offline_comment_status_translation_ready, it)) }
            status.limited?.takeIf { it > 0 }?.let { Text(context.getString(R.string.offline_comment_status_limited, it)) }
            if ((status.finishedPartial ?: 0) > 0 && report.containsKey("shortMain") &&
                report.containsKey("shortReplies") && report.containsKey("stalled")) {
                val main = report.getInt("shortMain")
                val replies = report.getInt("shortReplies")
                val stalled = report.getInt("stalled")
                if (main > 0 || replies > 0 || stalled > 0) {
                    Text(context.getString(R.string.offline_comment_status_reasons, main, replies, stalled),
                        style = MaterialTheme.typography.bodySmall)
                    val ended = report.getInt("mainEnded", 0)
                    if (ended in 1..main) {
                        Text(context.getString(R.string.offline_comment_status_ended, ended),
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (status.pendingSource != null && status.pendingTranslation != null && status.pendingMedia != null) {
                Text(context.getString(R.string.offline_comment_status_lanes, status.pendingSource,
                    status.pendingTranslation, status.pendingMedia), style = MaterialTheme.typography.bodySmall)
            }
            report.getInt("localOnly").takeIf { it > 0 }?.let {
                Text(context.getString(R.string.offline_comment_status_local_only, it))
            }
            if (report.containsKey("mediaReady")) Text(context.getString(R.string.offline_comment_media_status,
                report.getInt("mediaReady"), report.getInt("commentLimit")))
        } else {
            Text(context.getString(R.string.offline_comment_status_summary, status.ready, status.videos,
                report.getInt("sourcesReady"), status.retrying), style = MaterialTheme.typography.bodyMedium)
            status.finishedPartial?.takeIf { it > 0 }?.let { Text(context.getString(R.string.offline_comment_status_partial, it)) }
        }
        status.remaining?.takeIf { details || it > 0 }?.let {
            Text(context.getString(R.string.offline_comment_status_remaining, it))
        }
        if (details || status.queued > 0) Text(context.getString(status.queueLabel, status.queued))
        if (report.containsKey("running") && report.containsKey("paused")) {
            Text(context.getString(R.string.offline_comment_status_active, report.getInt("running"), report.getInt("paused")))
        }
        if (!report.getBoolean("verified")) Text(context.getString(R.string.offline_comment_status_preparing))
        else if (status.showCacheOff) Text(context.getString(R.string.offline_comment_status_cache_off))
        else if (status.showNetworkHint) {
            val count = status.networkBlocked
            Text(if (count == null) context.getString(R.string.offline_comment_status_wait_network)
                else context.getString(R.string.offline_comment_status_blocked, count))
        }
        val failure = report.getString("failure").orEmpty()
        if (details && status.showRetryHint) Text(context.getString(when {
            "stage=translation" in failure -> R.string.offline_comment_status_translation_retry
            "stage=source" in failure -> R.string.offline_comment_status_source_retry
            else -> R.string.offline_comment_status_retry
        }), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall)
    }
}
