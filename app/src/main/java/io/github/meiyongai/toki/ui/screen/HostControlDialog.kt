package io.github.meiyongai.toki.subtitle.ui.screen

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.meiyongai.toki.subtitle.BuildConfig
import io.github.meiyongai.toki.subtitle.R
import io.github.meiyongai.toki.subtitle.hook.HostCompatibilityPreview
import io.github.meiyongai.toki.subtitle.provider.HostRestartPolicy
import io.github.meiyongai.toki.subtitle.ui.RootCommandExecutor
import io.github.meiyongai.toki.subtitle.util.TikTokInstallStatus
import io.github.meiyongai.toki.subtitle.util.TikTokVersionHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class HostAction { START, STOP, RESTART, ROOT_RESTART }

/** Never redirect an explicit selection to a different app if the selected app disappears. */
internal fun controlSelection(installed: List<String>, preferred: String?, selected: String?, initial: Boolean): String? {
    val available = installed.filter { it in HostRestartPolicy.packages }
    if (selected != null || !initial) return selected?.takeIf { it in available }
    return preferred?.takeIf { it in available } ?: available.firstOrNull()
}

/** The launcher is resolved before stopping. Only a successful stop may lead to a relaunch. */
internal suspend fun runHostAction(
    action: HostAction, target: String, launcher: Intent?,
    stop: suspend (String) -> Boolean, launch: (Intent) -> Boolean, rootRestart: suspend (String) -> Boolean
): Int? {
    if (target !in HostRestartPolicy.packages) return R.string.host_control_no_launcher
    if (action == HostAction.STOP) {
        return if (stop(target)) R.string.host_control_stopped else R.string.host_control_stop_failed
    }
    if (launcher?.component?.packageName != target) return R.string.host_control_no_launcher
    if (action == HostAction.ROOT_RESTART) {
        return if (rootRestart(target)) null else R.string.host_control_root_failed
    }
    if (action == HostAction.RESTART && !stop(target)) return R.string.host_control_stop_failed
    if (launch(launcher)) return null
    return if (action == HostAction.RESTART) R.string.host_control_stopped_start_failed
        else R.string.host_control_start_failed
}

private fun Context.openActivity(intent: Intent?): Boolean = try {
    startActivity(requireNotNull(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    true
} catch (_: Exception) { false }

@Composable
internal fun HostControlDialog(permissions: HostPermissions, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext
    if (app.packageName != BuildConfig.APPLICATION_ID) return
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var hosts by remember { mutableStateOf<List<TikTokInstallStatus>?>(null) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val access = permissions.access
    var feedback by remember { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }

    LaunchedEffect(refresh, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val (available, preferred) = withContext(Dispatchers.IO) {
                val installed = TikTokVersionHelper.getInstalledTikTokStatuses(app).filter { it.isInstalled }
                installed to HostCompatibilityPreview.preferredHost(app)
            }
            val packages = available.mapNotNull { it.packageName }
            val next = controlSelection(packages, preferred, selected, initial = hosts == null)
            if (next != selected) feedback = null
            selected = next
            hosts = available
        }
    }

    fun execute(action: HostAction) {
        val target = selected ?: return
        if (busy || hosts.orEmpty().none { it.packageName == target } || target !in HostRestartPolicy.packages) return
        if (action != HostAction.START && (!access.authorized || permissions.pending)) return
        if (action == HostAction.ROOT_RESTART && !access.direct || action == HostAction.RESTART && access.direct) return
        busy = true
        feedback = null
        scope.launch {
            try {
                val launcher = if (action == HostAction.STOP) null else withContext(Dispatchers.IO) {
                    app.packageManager.getLaunchIntentForPackage(target)
                }
                feedback = runHostAction(action, target, launcher,
                    stop = { withContext(Dispatchers.IO) {
                        if (access.direct) RootCommandExecutor.stopPackage(app, it) else ShizukuHostControl.stop(app, it)
                    } },
                    launch = { context.openActivity(it) },
                    rootRestart = { withContext(Dispatchers.IO) { RootCommandExecutor.restartPackage(app, it).success } })
                if (access.direct && feedback == R.string.host_control_stop_failed) feedback = R.string.host_su_stop_failed
                if (feedback == null) onDismiss()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                feedback = when (action) {
                    HostAction.START -> R.string.host_control_start_failed
                    HostAction.ROOT_RESTART -> R.string.host_control_root_failed
                    else -> if (access.direct) R.string.host_su_stop_failed else R.string.host_control_stop_failed
                }
            } finally {
                if (access.direct && (feedback == R.string.host_control_root_failed ||
                        feedback == R.string.host_su_stop_failed)) permissions.invalidateDirect()
                permissions.refresh()
                busy = false
                refresh++
            }
        }
    }

    HostControlPanel(hosts, selected, access, busy, feedback,
        onSelect = { target ->
            if (!busy && target in HostRestartPolicy.packages && hosts.orEmpty().any { it.packageName == target }) {
                HostCompatibilityPreview.rememberHost(app, target)
                selected = target
                feedback = null
            }
        },
        onPermission = {
            feedback = null
            scope.launch { permissions.request(app, lifecycle, manual = true) }
        },
        onManager = {
            if (!context.openActivity(app.packageManager.getLaunchIntentForPackage(ShizukuHostControl.MANAGER))) {
                feedback = R.string.host_control_manager_failed
            }
        },
        requesting = permissions.pending,
        onAction = ::execute,
        onDismiss = onDismiss)
}
