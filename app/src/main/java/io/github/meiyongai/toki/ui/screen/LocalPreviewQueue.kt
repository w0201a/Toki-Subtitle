package io.github.meiyongai.toki.subtitle.ui.screen

import android.content.Context
import io.github.meiyongai.toki.subtitle.hook.HostCompatibilityPreview
import io.github.meiyongai.toki.subtitle.provider.HookDiagnostics
import io.github.meiyongai.toki.subtitle.provider.ManualHostAdaptation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** One process-owned check per selection. No Activity, dialog or view is retained by a scan. */
internal class LocalPreviewQueue(private val scope: CoroutineScope) {
    data class Status(val request: String, val progress: Int? = null, val failed: Boolean = false)

    private val active = mutableMapOf<String, Job>()
    private val scanner = Mutex()
    private val state = MutableStateFlow<Map<String, Status>>(emptyMap())
    val updates: StateFlow<Map<String, Status>> get() = state

    @Synchronized
    fun submit(
        host: String,
        request: String,
        shouldScan: suspend () -> Boolean,
        scan: ((Int) -> Unit) -> Unit
    ): Job {
        require(host in ManualHostAdaptation.packages && request.isNotEmpty())
        active[host]?.let { previous ->
            if (state.value[host]?.request == request && !previous.isCompleted) return previous
            previous.cancel()
        }
        state.value = state.value + (host to Status(request))
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val owner = checkNotNull(coroutineContext[Job])
            var failed = false
            try {
                if (shouldScan()) scanner.withLock {
                    ensureActive()
                    publish(host, owner, Status(request, 0))
                    scan { percent ->
                        ensureActive()
                        publish(host, owner, Status(request, percent))
                    }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                failed = true
            } catch (_: LinkageError) {
                failed = true
            } finally {
                // Success is read back from disk and revalidated against the currently installed APK.
                publish(host, owner, if (failed) Status(request, failed = true) else null, finished = true)
            }
        }
        active[host] = job
        job.start()
        return job
    }

    @Synchronized
    private fun publish(host: String, owner: Job, status: Status?, finished: Boolean = false) {
        if (active[host] !== owner) return
        if (finished) active.remove(host)
        state.value = if (status == null) state.value - host else state.value + (host to status)
    }
}

internal object LocalPreview {
    private val queue = LocalPreviewQueue(CoroutineScope(SupervisorJob() + Dispatchers.IO))
    val updates get() = queue.updates

    /** Only a confirmed submission or an explicit read-only retry can enqueue work. */
    fun start(context: Context, host: String, request: String, automatic: Boolean) {
        val app = context.applicationContext
        require(app.packageName !in ManualHostAdaptation.packages)
        queue.submit(host, request, shouldScan = {
            !automatic || (!responding(app, host, request) && run {
                delay(1800)
                !responding(app, host, request)
            })
        }) { progress -> HostCompatibilityPreview.scan(app, host, request, progress) }
    }

    private suspend fun responding(app: Context, host: String, request: String): Boolean = try {
        hostRespondedForRequest(
            withTimeoutOrNull(2500) { HookDiagnostics.requestHost(app, host, runtimeOnly = true) },
            host,
            request
        )
    } catch (cancel: CancellationException) { throw cancel }
    catch (_: Exception) { false }
}
