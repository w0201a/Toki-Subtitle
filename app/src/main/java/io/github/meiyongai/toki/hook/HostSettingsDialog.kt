package io.github.meiyongai.toki.subtitle.hook

import android.app.Activity
import android.view.ViewGroup
import androidx.activity.ComponentDialog
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.platform.testTag
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import io.github.meiyongai.toki.subtitle.provider.HostSettingsSyncStatus
import io.github.meiyongai.toki.subtitle.ui.component.TokiMark
import androidx.compose.ui.Alignment
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.meiyongai.toki.subtitle.R
import io.github.meiyongai.toki.subtitle.ui.TokiAppTheme
import io.github.meiyongai.toki.subtitle.ui.LocalizedTokiApp
import io.github.meiyongai.toki.subtitle.ui.screen.LanguageScreen
import io.github.meiyongai.toki.subtitle.ui.screen.TokiSettingsHub
import io.github.meiyongai.toki.subtitle.ui.screen.SubtitleDialog

/** A host-owned window: no external Activity, provider, or overlay permission. */
internal class HostSettingsDialog(activity: Activity, resources: ModuleResources, private val subtitleOnly: Boolean = false,
    panoramaSource: (() -> PanoramaFeed.Album?)? = null) :
    ComponentDialog(io.github.meiyongai.toki.subtitle.provider.ConfigClient.EditingContext(resources.createActivityContext(activity)), R.style.Theme_Toki) {
    init {
        if (subtitleOnly || panoramaSource != null) window?.setBackgroundDrawableResource(android.R.color.transparent)
        setContentView(ComposeView(context).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                val systemConfiguration = android.content.res.Configuration(LocalConfiguration.current).apply {
                    setLocales(android.content.res.Resources.getSystem().configuration.locales)
                }
                LocalizedTokiApp(systemConfiguration) {
                    TokiAppTheme {
                        if (panoramaSource != null) {
                            PanoramaDialog(panoramaSource) { dismiss() }
                            return@TokiAppTheme
                        }
                        if (subtitleOnly) {
                            SubtitleDialog { dismiss() }
                            return@TokiAppTheme
                        }
                        var performance by remember { mutableStateOf<String?>(null) }
                        var capturing by remember { mutableStateOf(false) }
                        var subtitles by remember { mutableStateOf(false) }
                        var manualAdaptation by remember { mutableStateOf(false) }
                        val settingsSync by io.github.meiyongai.toki.subtitle.provider.HostSettingsMirror.status.collectAsState()
                        DisposableEffect(Unit) {
                            io.github.meiyongai.toki.subtitle.provider.HostSettingsMirror.kick()
                            onDispose { }
                        }
                        val localizedContext = LocalContext.current
                        var scan by remember { mutableStateOf(HostScanController.session.status) }
                        DisposableEffect(Unit) {
                            val main = android.os.Handler(android.os.Looper.getMainLooper())
                            val update = Runnable { scan = HostScanController.session.status }
                            val subscription = HostScanController.session.addListener {
                                main.removeCallbacks(update); main.post(update)
                            }
                            onDispose { subscription.close(); main.removeCallbacks(update) }
                        }
                        HostSettingsSurface(settingsSync,
                            onRetry = {
                                io.github.meiyongai.toki.subtitle.provider.ConfigClient.queueUnsyncedHostValues()
                                io.github.meiyongai.toki.subtitle.provider.HostSettingsMirror.kick()
                            },
                            onSubtitles = { subtitles = true }, onAdapt = { manualAdaptation = true },
                            onClose = { dismiss() }) {
                            Text(HostScanPresentation.summary(localizedContext, scan), style = MaterialTheme.typography.bodyMedium)
                            OutlinedButton(enabled = scan.phase != HostScanPhase.IDLE, shape = MaterialTheme.shapes.small,
                                onClick = { dismiss(); HostScanController.reopenProgress() }) {
                                Text(stringResource(R.string.host_settings_progress))
                            }
                            OutlinedButton(enabled = !capturing, shape = MaterialTheme.shapes.small, onClick = {
                                capturing = true
                                HostPerformance.capture { performance = it; capturing = false }
                            }) { Text(stringResource(if (capturing) R.string.toki_sample_running else R.string.toki_sample_start)) }
                        }
                        performance?.let { report ->
                            AlertDialog(onDismissRequest = { performance = null }, title = { Text(stringResource(R.string.toki_sample_report)) },
                                text = { Text(report, Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) },
                                confirmButton = { TextButton(onClick = { performance = null }) { Text(stringResource(R.string.common_close)) } })
                        }
                        if (subtitles) SubtitleDialog { subtitles = false }
                        if (manualAdaptation) io.github.meiyongai.toki.subtitle.ui.screen.ManualHostAdaptationDialog(
                            localizedContext.packageName) { manualAdaptation = false }
                    }
                }
            }
        })
    }
    override fun show() {
        super.show()
        window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }
}

private enum class HostPage { SETTINGS, LANGUAGE, DIAGNOSTICS }

/** Kept independent of framework and permission services so both layouts can be rendered in isolation. */
@Composable
internal fun HostSettingsSurface(
    settingsSync: HostSettingsSyncStatus,
    onRetry: () -> Unit, onSubtitles: () -> Unit, onAdapt: () -> Unit, onClose: () -> Unit,
    diagnostics: @Composable ColumnScope.() -> Unit
) {
    var page by rememberSaveable { mutableStateOf(HostPage.SETTINGS) }
    var moreActions by remember { mutableStateOf(false) }
    val state = rememberSaveableStateHolder()
    val secondary = page != HostPage.SETTINGS
    BackHandler(enabled = secondary) { page = HostPage.SETTINGS }
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxSize().testTag("host-settings"), color = colors.background) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (secondary) IconButton(onClick = { page = HostPage.SETTINGS }, modifier = Modifier.testTag("host-back")) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.nav_back))
                } else Box(Modifier.padding(start = 6.dp)) { TokiMark() }
                Text(when (page) {
                    HostPage.SETTINGS -> "Toki"
                    HostPage.LANGUAGE -> stringResource(R.string.language_title)
                    HostPage.DIAGNOSTICS -> stringResource(R.string.host_settings_tools)
                }, Modifier.weight(1f).padding(horizontal = 10.dp), style = MaterialTheme.typography.titleMedium)
                if (!secondary) IconButton(onClick = onSubtitles, modifier = Modifier.testTag("host-subtitles")) {
                    Icon(Icons.Outlined.Subtitles, stringResource(R.string.host_settings_subtitles))
                }
                Box {
                    IconButton(onClick = { moreActions = true }, modifier = Modifier.testTag("host-menu")) {
                        Icon(Icons.Outlined.MoreHoriz, stringResource(R.string.toki_more_actions))
                    }
                    DropdownMenu(expanded = moreActions, onDismissRequest = { moreActions = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.language_title)) },
                            leadingIcon = { Icon(Icons.Outlined.Language, null) },
                            modifier = Modifier.testTag("host-language"),
                            onClick = { moreActions = false; page = if (page == HostPage.LANGUAGE) HostPage.SETTINGS else HostPage.LANGUAGE })
                        DropdownMenuItem(text = { Text(stringResource(R.string.manual_adaptation_title)) },
                            leadingIcon = { Icon(Icons.Outlined.Refresh, null) },
                            modifier = Modifier.testTag("host-adapt"),
                            onClick = { moreActions = false; onAdapt() })
                        DropdownMenuItem(text = { Text(stringResource(R.string.host_settings_tools)) },
                            leadingIcon = { Icon(Icons.Outlined.MonitorHeart, null) },
                            modifier = Modifier.testTag("host-diagnostics"),
                            onClick = { moreActions = false; page = if (page == HostPage.DIAGNOSTICS) HostPage.SETTINGS else HostPage.DIAGNOSTICS })
                    }
                }
                IconButton(onClick = onClose, modifier = Modifier.testTag("host-close")) {
                    Icon(Icons.Outlined.Close, stringResource(R.string.common_close))
                }
            }
            val error = settingsSync.error != null
            val pending = settingsSync.pending > 0
            val saved = settingsSync.revision != null
            Surface(Modifier.padding(horizontal = 14.dp).fillMaxWidth(), shape = MaterialTheme.shapes.medium,
                color = when { error -> colors.errorContainer; pending -> colors.primaryContainer
                    saved -> colors.secondaryContainer; else -> colors.surface }) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(when { error -> Icons.Outlined.ErrorOutline; pending -> Icons.Outlined.Sync
                        saved -> Icons.Outlined.CheckCircle; else -> Icons.Outlined.Info }, null, Modifier.size(18.dp))
                    Text(stringResource(when {
                        settingsSync.error == "HistoricalLocalValuesNotConfirmed" -> R.string.host_settings_sync_history
                        error -> R.string.host_settings_sync_error
                        pending -> R.string.host_settings_sync_pending
                        saved -> R.string.host_settings_sync_saved
                        else -> R.string.toki_sync_ready
                    }, settingsSync.pending), Modifier.weight(1f).heightIn(max = 88.dp).verticalScroll(rememberScrollState())
                        .padding(vertical = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodySmall)
                    if (pending || error) TextButton(onClick = onRetry, modifier = Modifier.widthIn(max = 110.dp)
                        .testTag("host-retry")) { Text(stringResource(R.string.host_settings_sync_retry)) }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                Box(Modifier.widthIn(max = 1060.dp).fillMaxSize()) {
                    state.SaveableStateProvider(page.name) {
                        when (page) {
                            HostPage.LANGUAGE -> LanguageScreen()
                            HostPage.DIAGNOSTICS -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                                .padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = diagnostics)
                            HostPage.SETTINGS -> TokiSettingsHub(onDiagnostics = { page = HostPage.DIAGNOSTICS })
                        }
                    }
                }
            }
        }
    }
}
