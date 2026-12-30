package io.github.meiyongai.toki.subtitle.ui.screen

import android.os.Bundle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.annotation.StringRes
import io.github.meiyongai.toki.subtitle.R
import io.github.meiyongai.toki.subtitle.provider.HookDiagnostics
import io.github.meiyongai.toki.subtitle.provider.ConfigClient
import io.github.meiyongai.toki.subtitle.ui.component.getGroupedShape
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import java.text.DateFormat
import java.util.Date

/** Validate the selected main process before parsing its feature collection. */
internal fun selectedHookReports(reply: Bundle, host: String): List<HookProcessReport> {
    require(host in HookDiagnostics.hosts)
    if (!reply.containsKey(host)) return emptyList()
    require(hostResponded(reply, host))
    val report = requireNotNull(reply.getBundle(host))
    return readHookSessions(Bundle().apply { putBundle(host, report) })
}

/**
 * 页面可见时读取功能报告，进入后台暂停，不修改宿主和配置。
 * @return Unit；无入参。
 * Callers: MainAppScreen 的功能状态监控次级页面。
 */
@Composable
internal fun HookStatusSection() {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val host = if (context.packageName in HookDiagnostics.hosts) context.packageName else currentInstalledHost().packageName
    var sessions by remember(host) { mutableStateOf<List<HookProcessReport>?>(null) }
    var communicationError by remember(host) { mutableStateOf<Int?>(null) }
    LaunchedEffect(context, lifecycle, host) {
        if (host == null || host !in HookDiagnostics.hosts) {
            sessions = emptyList()
            return@LaunchedEffect
        }
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                try {
                    val reply = withTimeoutOrNull(2500) { HookDiagnostics.requestHost(context, host) }
                    sessions = selectedHookReports(requireNotNull(reply), host)
                    communicationError = if (ConfigClient.syncError == null) null else R.string.status_update_failed
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: RuntimeException) {
                    communicationError = if (currentHookSession(sessions.orEmpty(), host) == null) {
                        R.string.status_read_failed
                    } else {
                        R.string.status_update_failed
                    }
                }
                delay(2000)
            }
        }
    }
    HookStatusContent(sessions, communicationError, selectedHost = host)
}

/**
 * 以单一列表展示功能与状态，只在准备、通信失败或无记录时补充提示。
 * @param sessions 最近报告；null 表示首次读取尚未结束。
 * @param communicationError 通信失败提示的资源标识；不将缓存结果解释为实时状态。
 * @return Unit。
 * Callers: HookStatusSection。
 */
@Composable
internal fun HookStatusContent(
    sessions: List<HookProcessReport>?,
    @StringRes communicationError: Int?,
    selectedHost: String? = null
) {
    val context = LocalContext.current
    val strings = context.resources
    var showAdaptation by remember { mutableStateOf(false) }
    val current = currentHookSession(sessions.orEmpty(), selectedHost)
    val request = if (selectedHost != null && context.packageName !in HookDiagnostics.hosts)
        currentManualRequest(selectedHost) else null
    // A lightweight reply can confirm loading, never the status of an individual feature.
    val runtime = if (selectedHost != null && context.packageName !in HookDiagnostics.hosts &&
        (request != null || (current == null && (sessions != null || communicationError != null)))) {
        hostRuntimeMessage(selectedHost, request)
    } else null
    if (showAdaptation) {
        ManualHostAdaptationDialog(selectedHost ?: current?.process ?: context.packageName, onDismiss = { showAdaptation = false })
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 24.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        item(key = "retry-adaptation") {
            Column {
                TextButton(onClick = { showAdaptation = true }) { Text(strings.getString(R.string.adaptation_retry)) }
                Text(strings.getString(R.string.adaptation_retry_hint),
                    Modifier.padding(horizontal = 8.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall)
            }
        }
        if (selectedHost != null && (request != null || runtime == R.string.host_runtime_loaded ||
                isRootlessIssue(runtime))) item(key = "manual-receipt") {
            Column(Modifier.padding(horizontal = 8.dp)) {
                if (runtime != null) Text(strings.getString(runtime), style = MaterialTheme.typography.bodySmall)
                if (request != null) SavedLocalCheck(selectedHost, request, allowRetry = shouldOfferLocalCheck(runtime))
            }
        }
        if (communicationError != null) item(key = "communication-error") {
            StatusNotice(strings.getString(communicationError), error = true)
        }
        if (current == null) {
            item(key = "empty") {
                if (sessions == null && communicationError == null) {
                    Row(
                        Modifier.padding(20.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text(strings.getString(R.string.status_reading), style = MaterialTheme.typography.bodyMedium)
                    }
                } else if (communicationError == null) {
                    if (runtime == R.string.host_runtime_loaded) {
                        StatusNotice(strings.getString(R.string.status_read_failed), error = true)
                    } else if (!isRootlessIssue(runtime)) {
                        StatusNotice(strings.getString(R.string.status_empty))
                    }
                }
            }
        } else {
            if (context.packageName !in HookDiagnostics.hosts && communicationError == null) {
                current.buildMessage?.let { message ->
                    item(key = "module-build") {
                        StatusNotice(strings.getString(message), error = message == R.string.host_build_different)
                    }
                }
            }
            current.notice?.let { message ->
                item(key = "preparation") { StatusNotice(strings.getString(message), error = current.preparationFailed) }
            }
            itemsIndexed(current.features, key = { _, feature -> feature.definition.id }) { index, feature ->
                FeatureStatusRow(feature, index, current.features.size)
            }
            TranslationPathCatalog.paths.forEach { (id, label) ->
                current.reports[id]?.let { report ->
                    item(key = "translation-path-$id") {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(strings.getString(label), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            val state = TranslationPathCatalog.state(report)
                            Text(strings.getString(state.label), style = MaterialTheme.typography.labelLarge,
                                color = if (state == HookVisualState.ISSUE) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            item(key = "report-note") {
                val time = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, strings.configuration.locales[0]).format(Date(current.updated))
                Text(
                    strings.getString(R.string.status_report_note, time),
                    Modifier.padding(horizontal = 8.dp, vertical = 16.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * 显示不可展开的功能状态行，有问题时附一条简短说明。
 * 按文字实际宽度安排状态标签，宽度不足时整项移到名称下方，避免挤占名称或拆开状态词。
 * @param feature 功能名称、状态及问题摘要。
 * @param index 列表内位置。
 * @param count 功能总数，用于首尾圆角。
 * @return Unit。
 * Callers: HookStatusContent。
 */
@Composable
private fun FeatureStatusRow(feature: HookFeatureStatus, index: Int, count: Int) {
    val strings = LocalContext.current.resources
    val color = when (feature.state) {
        HookVisualState.NORMAL -> MaterialTheme.colorScheme.primary
        HookVisualState.ISSUE -> MaterialTheme.colorScheme.error
        HookVisualState.DISABLED, HookVisualState.PENDING -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val icon = when (feature.state) {
        HookVisualState.NORMAL -> Icons.Outlined.CheckCircle
        HookVisualState.ISSUE -> Icons.Outlined.WarningAmber
        HookVisualState.DISABLED -> Icons.Outlined.RadioButtonUnchecked
        HookVisualState.PENDING -> Icons.Outlined.HourglassEmpty
    }
    Surface(
        shape = getGroupedShape(index, count),
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Row(
            Modifier.fillMaxWidth().semantics(mergeDescendants = true) { }
                .heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
            BoxWithConstraints(Modifier.weight(1f)) {
                val title = strings.getString(feature.definition.title)
                val status = strings.getString(feature.state.label)
                val titleStyle = MaterialTheme.typography.bodyLarge
                val statusStyle = MaterialTheme.typography.labelLarge
                val measurer = rememberTextMeasurer()
                val density = LocalDensity.current
                val inline = measurer.measure(title, titleStyle, softWrap = false).size.width +
                    measurer.measure(status, statusStyle, softWrap = false).size.width +
                    with(density) { 12.dp.roundToPx() } <= constraints.maxWidth
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(title, style = titleStyle)
                        feature.problem?.let {
                            Text(strings.getString(it), style = MaterialTheme.typography.bodySmall,
                                color = if (feature.state == HookVisualState.ISSUE) MaterialTheme.colorScheme.error else color)
                        }
                        if (!inline) Text(status, style = statusStyle, color = color)
                    }
                    if (inline) Text(status, style = statusStyle, color = color)
                }
            }
        }
    }
}

/**
 * 显示必要的使用提示，不展示原始异常和技术字段。
 * @param message 普通用户可理解的说明。
 * @param error 是否需要错误强调。
 * @return Unit。
 * Callers: HookStatusContent。
 */
@Composable
private fun StatusNotice(message: String, error: Boolean = false) {
    Text(
        message,
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 16.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
    )
}
