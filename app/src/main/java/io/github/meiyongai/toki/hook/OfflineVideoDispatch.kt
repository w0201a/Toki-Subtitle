package io.github.meiyongai.toki.subtitle.hook

import android.os.Looper
import io.github.libxposed.api.XposedModule
import io.github.meiyongai.toki.subtitle.provider.ConfigClient
import java.lang.reflect.Modifier
import java.util.IdentityHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean

/** 47.6.3 only. The native offline dispatcher prepares each video and registers
 * its own download with the player. Do not change the shared player or its limits. */
internal object OfflineVideoDispatch {
    const val FEATURE = "OfflineVideoDispatch"

    fun parallelAllowed(settings: io.github.meiyongai.toki.subtitle.provider.ConfigSnapshot?): Boolean =
        DownloadParallelism.enabled(settings) && settings != null && settings.boolean(OfflineVideoHook.KEY) &&
            !settings.boolean(TranslationNetworkPolicy.KEY)

    fun eligible(reason: String?, hasCallback: Boolean, background: Boolean, enabled: Boolean): Boolean =
        enabled && background && !hasCallback &&
            (reason == "CLICK_DOWNLOAD" || reason == "CLICK_CONTINUE" || reason == "USER_RESUME")

    // Both host branches mutate Video.bitRate. Never share a mutable model across lanes.
    fun split(items: List<*>, video: (Any) -> Any?): Pair<List<Any>, List<Any>>? {
        if (items.size < 4) return null
        val seen = IdentityHashMap<Any, Boolean>()
        val lanes = IdentityHashMap<Any, MutableList<Any>>()
        val first = ArrayList<Any>()
        val second = ArrayList<Any>()
        for (item in items) {
            // Keep a repeated entry on the native path. Distinct entries may legitimately
            // reference one mutable Video. Pin them to one side in their original order.
            if (item == null || seen.put(item, true) != null) return null
            val model = video(item) ?: return null
            val lane = lanes.getOrPut(model) { if (first.size <= second.size) first else second }
            lane.add(item)
        }
        if (second.isEmpty()) return null
        return first to second
    }

    class Dispatcher : AutoCloseable {
        private val busy = AtomicBoolean(false)
        private val executor = Executors.newSingleThreadExecutor { task ->
            Thread(task, "toki-offline-video").apply { isDaemon = true }
        }

        // The intercepted chain is confined to its original thread. Re-entry on
        // the helper and concurrent host calls take the untouched native path.
        fun submit(items: List<*>, video: (Any) -> Any?, caller: (List<Any>) -> Unit,
                   helper: (List<Any>) -> Unit, failed: () -> Unit): Boolean {
            if (items.size < 4 || executor.isShutdown || !busy.compareAndSet(false, true)) return false
            try {
                val parts = split(items, video) ?: return false
                val pending = try { executor.submit { helper(parts.second) } }
                    catch (_: RejectedExecutionException) { return false }
                try { caller(parts.first) }
                finally {
                    // A replay after partial submission could duplicate downloads.
                    var interrupted = false
                    while (true) {
                        try { pending.get(); break }
                        catch (_: InterruptedException) { interrupted = true }
                        catch (_: ExecutionException) { failed(); break }
                    }
                    if (interrupted) Thread.currentThread().interrupt()
                }
                return true
            } finally { busy.set(false) }
        }

        override fun close() { executor.shutdown() }
    }

    fun install(module: XposedModule, loader: ClassLoader) {
        val context = checkNotNull(HookRuntime.hostContext)
        val reason = loader.loadClass("X.0A6P")
        val callback = loader.loadClass("X.02qe")
        val target = loader.loadClass("X.0A9A").getDeclaredMethod("LIZ", List::class.java, reason, callback)
        check(reason.isEnum && callback.isInterface && Modifier.isStatic(target.modifiers) && target.returnType == Void.TYPE)
        target.isAccessible = true
        val model = loader.loadClass("com.ss.android.ugc.aweme.feed.model.Aweme")
        val video = model.getMethod("getVideo")
        val verified = AtomicBoolean(false)
        val dispatcher = Dispatcher()
        val verifier = Thread({
            if (OfflineCommentDownloadContract.verify(context) && HookRuntime.scope(FEATURE).active) {
                verified.set(true)
                HookRuntime.detail(FEATURE, "已核对离线下载入口，等待用户手动下载")
            }
        }, "toki-video-check").apply { isDaemon = true }
        HookRuntime.onDispose(FEATURE) { verified.set(false); dispatcher.close() }
        module.trackHook(FEATURE, target).intercept { chain ->
            val items = chain.args[0] as? List<*> ?: return@intercept chain.proceed()
            val trigger = chain.args[1] as? Enum<*>
            if (!eligible(trigger?.name, chain.args[2] != null, Looper.myLooper() != Looper.getMainLooper(),
                    verified.get() && parallelAllowed(ConfigClient.effectiveSnapshotOrNull()))) return@intercept chain.proceed()
            val used = dispatcher.submit(items, { if (model.isInstance(it)) video.invoke(it) else null },
                caller = { chain.proceed(arrayOf(it, trigger, null)) },
                helper = { target.invoke(null, it, trigger, null) },
                failed = { HookRuntime.count(FEATURE, "原生下载分组异常，未重复提交") })
            if (used) {
                HookRuntime.count(FEATURE, "双线程提交离线视频")
                null
            } else chain.proceed()
        }
        module.deoptimize(target)
        verifier.start()
    }
}
