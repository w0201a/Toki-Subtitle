package io.github.meiyongai.toki.subtitle.ui.screen

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import io.github.meiyongai.toki.subtitle.BuildConfig
import io.github.meiyongai.toki.subtitle.provider.HostRestartPolicy
import io.github.meiyongai.toki.subtitle.ui.TikTokStopService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import toki.ITikTokStopService

/** Only the standalone manager UI uses this object. Permission callbacks never perform actions. */
internal object ShizukuHostControl {
    const val MANAGER = "moe.shizuku.privileged.api"
    const val REQUEST = 1725

    fun access(context: Context): ShellAccess = try {
        when {
            context.packageName != BuildConfig.APPLICATION_ID -> ShellAccess.UNSUPPORTED
            !Shizuku.pingBinder() -> {
                try {
                    context.packageManager.getApplicationInfo(MANAGER, 0)
                    ShellAccess.OFFLINE
                } catch (_: PackageManager.NameNotFoundException) { ShellAccess.MISSING }
            }
            Shizuku.getVersion() < 11 -> ShellAccess.UNSUPPORTED
            Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED ->
                if (Shizuku.shouldShowRequestPermissionRationale()) ShellAccess.DENIED else ShellAccess.REQUESTABLE
            Shizuku.getUid() == 2000 -> ShellAccess.ADB
            Shizuku.getUid() == 0 -> ShellAccess.ROOT
            else -> ShellAccess.UNSUPPORTED
        }
    } catch (_: Exception) { ShellAccess.OFFLINE }

    /** Run on IO. Bind only for the selected action and never cache a privileged service. */
    suspend fun stop(context: Context, target: String): Boolean {
        if (target !in HostRestartPolicy.packages || !access(context).authorized) return false
        val args = Shizuku.UserServiceArgs(ComponentName(context, TikTokStopService::class.java))
            .processNameSuffix("tiktok_stop").daemon(false).version(BuildConfig.VERSION_CODE)
        val ready = CompletableDeferred<IBinder?>()
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) { ready.complete(binder) }
            override fun onServiceDisconnected(name: ComponentName) { ready.complete(null) }
        }
        return try {
            Shizuku.bindUserService(args, connection)
            val binder = withTimeoutOrNull(10_000) { ready.await() } ?: return false
            currentCoroutineContext().ensureActive()
            if (!binder.pingBinder() || !access(context).authorized) return false
            ITikTokStopService.Stub.asInterface(binder).stop(target)
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { false }
        finally {
            try { Shizuku.unbindUserService(args, connection, true) } catch (_: Exception) { }
        }
    }
}
