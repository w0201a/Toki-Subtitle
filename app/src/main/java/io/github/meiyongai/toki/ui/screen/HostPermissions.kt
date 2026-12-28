package io.github.meiyongai.toki.subtitle.ui.screen

import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.meiyongai.toki.subtitle.BuildConfig
import io.github.meiyongai.toki.subtitle.hook.HostCompatibilityPreview
import io.github.meiyongai.toki.subtitle.provider.HostRestartPolicy
import io.github.meiyongai.toki.subtitle.ui.RootCommandExecutor
import io.github.meiyongai.toki.subtitle.util.FrameworkServicePullClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

/** No binding, app launch, host action or settings write is part of environment discovery. */
internal fun discoverPermission(app: Context): ShellAccess {
    if (app.packageName != BuildConfig.APPLICATION_ID) return ShellAccess.HIDDEN
    if (RootCommandExecutor.suBinary() != null) return permissionRoute(true, false, ShellAccess.HIDDEN)
    val patched = HostRestartPolicy.packages.any { installedHostMode(app, it) != HostPackageMode.OTHER } ||
        try { FrameworkServicePullClient.discoverServices(app).isNotEmpty() } catch (_: Exception) { false }
    return permissionRoute(false, patched, if (patched) ShizukuHostControl.access(app) else ShellAccess.HIDDEN)
}

/** One coordinator for the standalone activity, including the panel. No activity is retained. */
internal class HostPermissions {
    private val gate = PermissionGate()
    private var directResult: ShellAccess? = null
    private var refused = false
    var access by mutableStateOf(ShellAccess.CHECKING)
        private set
    var pending by mutableStateOf(false)
        private set
    var revision by mutableIntStateOf(0)
        private set

    fun refresh() { revision++ }

    fun observed(status: ShellAccess) {
        if (!status.direct) directResult = null
        if (status.authorized) refused = false
        access = when {
            status.direct -> directResult ?: status
            refused && status == ShellAccess.REQUESTABLE -> ShellAccess.DENIED
            else -> status
        }
    }

    fun invalidateDirect() {
        directResult = ShellAccess.SU_DENIED
        if (access.direct) access = ShellAccess.SU_DENIED
    }

    fun bridgeResult(granted: Boolean) {
        if (!pending || access.direct) return
        refused = !granted
        if (!granted) access = ShellAccess.DENIED
        finish()
    }

    private fun finish() {
        gate.finish()
        pending = false
        refresh()
    }

    suspend fun request(app: Context, lifecycle: Lifecycle, manual: Boolean) {
        val route = access
        if (!gate.claim(route, app.packageName == BuildConfig.APPLICATION_ID,
                lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED), manual)) return
        pending = true
        if (route.direct) {
            try {
                val granted = withContext(Dispatchers.IO) { runCatching { RootCommandExecutor.requestAccess() }.getOrDefault(false) }
                directResult = if (granted) ShellAccess.SU_GRANTED else ShellAccess.SU_DENIED
                access = checkNotNull(directResult)
            } finally { finish() }
        } else {
            try { Shizuku.requestPermission(ShizukuHostControl.REQUEST) }
            catch (_: Exception) { bridgeResult(false) }
        }
    }
}

// Do not store contexts or callbacks here. Recreating the UI must not repeat a refused prompt.
private val processPermissions by lazy { HostPermissions() }

@Composable
internal fun rememberHostPermissions(): HostPermissions {
    val app = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    if (app.packageName != BuildConfig.APPLICATION_ID) return remember { HostPermissions() }
    val permissions = processPermissions
    DisposableEffect(permissions) {
        val connected = Shizuku.OnBinderReceivedListener { permissions.refresh() }
        val disconnected = Shizuku.OnBinderDeadListener {
            if (!permissions.access.direct && permissions.pending) permissions.bridgeResult(false)
            permissions.refresh()
        }
        val permission = Shizuku.OnRequestPermissionResultListener { code, grant ->
            if (code == ShizukuHostControl.REQUEST) permissions.bridgeResult(grant == PackageManager.PERMISSION_GRANTED)
        }
        Shizuku.addBinderReceivedListener(connected)
        Shizuku.addBinderDeadListener(disconnected)
        Shizuku.addRequestPermissionResultListener(permission)
        onDispose {
            Shizuku.removeBinderReceivedListener(connected)
            Shizuku.removeBinderDeadListener(disconnected)
            Shizuku.removeRequestPermissionResultListener(permission)
        }
    }
    LaunchedEffect(permissions.pending, permissions.access.direct) {
        if (permissions.pending && !permissions.access.direct) {
            delay(45_000)
            permissions.bridgeResult(false)
        }
    }
    LaunchedEffect(lifecycle, permissions.revision) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            HostCompatibilityPreview.selection.collect {
                if (!permissions.pending) {
                    val route = withContext(Dispatchers.IO) { discoverPermission(app) }
                    if (!permissions.pending) {
                        permissions.observed(route)
                        // A system permission dialog pauses the activity. Do not cancel its result on pause.
                        scope.launch { permissions.request(app, lifecycle, manual = false) }
                    }
                }
            }
        }
    }
    return permissions
}
