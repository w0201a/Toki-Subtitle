package io.github.meiyongai.toki.subtitle.ui

import android.os.Binder
import android.os.Process
import io.github.meiyongai.toki.subtitle.provider.HostRestartPolicy
import toki.ITikTokStopService
import java.util.concurrent.TimeUnit

/** Instantiated by Shizuku in its own shell process. Never exported as an Android service. */
class TikTokStopService : ITikTokStopService.Stub() {
    override fun stop(targetPackage: String): Boolean {
        val args = HostRestartPolicy.stopArguments(targetPackage, Binder.getCallingUid())
        val process = try {
            ProcessBuilder(args).redirectErrorStream(true).start()
        } catch (_: Exception) { return false }
        return try {
            // A successful cmd activity force-stop is silent. Do not log shell output.
            process.waitFor(8, TimeUnit.SECONDS) && process.exitValue() == 0 &&
                process.inputStream.bufferedReader().use { it.readLine().isNullOrBlank() }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        } catch (_: Exception) {
            false
        } finally {
            if (process.isAlive) process.destroyForcibly()
            process.inputStream.close()
        }
    }

    override fun destroy() = Process.killProcess(Process.myPid())
}
