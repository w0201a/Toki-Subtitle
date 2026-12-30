package io.github.meiyongai.toki.subtitle.hook

import io.github.libxposed.api.XposedModule
import io.github.meiyongai.toki.subtitle.provider.ConfigClient
import io.github.meiyongai.toki.subtitle.provider.ConfigSnapshot
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** Save timed text when the video download completes, before the first offline play.
 * No comment account, translation request, playback selection or overlay is involved.
 */
internal object OfflineCaptionDownloads {
    const val FEATURE = "OfflineCaptionDownloads"
    const val PARALLELISM = 3

    /** Shrinking keeps submitted captions and lets any in-progress reads finish. */
    internal fun resize(worker: ThreadPoolExecutor, settings: ConfigSnapshot?) = synchronized(worker) {
        val lanes = if (permitted(settings) && DownloadParallelism.enabled(settings)) PARALLELISM else 1
        if (lanes > worker.maximumPoolSize) worker.maximumPoolSize = lanes
        worker.corePoolSize = lanes
        if (lanes < worker.maximumPoolSize) worker.maximumPoolSize = lanes
    }

    fun permitted(settings: ConfigSnapshot?): Boolean = settings != null &&
        !settings.boolean(TranslationNetworkPolicy.KEY) &&
        settings.boolean(OfflineVideoHook.KEY)

    fun original(settings: ConfigSnapshot, hostCaptions: Boolean?, video: String,
        playback: OfflinePlaybackState = OfflinePlaybackContext.state): Boolean =
        hostCaptions == true && settings.boolean(OfflineVideoHook.KEY) && playback.selectedOffline(video)

    fun install(module: XposedModule, loader: ClassLoader, reader: CaptionTrackReader, visible: Method) {
        val app = checkNotNull(HookRuntime.hostContext)
        val model = loader.loadClass("com.ss.android.ugc.aweme.feed.model.Aweme")
        val completed = loader.loadClass("X.0rF7").getDeclaredMethod("LIZ", model, String::class.java)
        val stored = loader.loadClass("X.0A6x").getDeclaredMethod("LJIJI")
        check(Modifier.isStatic(completed.modifiers) && completed.returnType == Void.TYPE)
        check(Modifier.isStatic(stored.modifiers) && List::class.java.isAssignableFrom(stored.returnType))
        check(Modifier.isStatic(visible.modifiers) && visible.returnType == Boolean::class.javaPrimitiveType)
        val revision = AtomicLong()
        val activeVideos = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        val worker = ThreadPoolExecutor(1, 1, 15L, TimeUnit.SECONDS, ArrayBlockingQueue(CaptionTimelineDiskCache.MAX_TRACKS + PARALLELISM),
            { job -> Thread(job, "toki-offline-captions").apply { isDaemon = true } },
            ThreadPoolExecutor.AbortPolicy()).apply { allowCoreThreadTimeOut(true) }
        fun valid(epoch: Long) = revision.get() == epoch && !worker.isShutdown &&
            permitted(ConfigClient.effectiveSnapshotOrNull())
        val source = CaptionTimelineSource(::valid)
        fun cancel() { revision.incrementAndGet(); worker.queue.clear(); source.disconnectAll() }
        HookRuntime.onDispose(FEATURE) { worker.shutdownNow(); cancel() }

        fun save(video: Any, epoch: Long) {
            if (!valid(epoch) || !model.isInstance(video) || visible.invoke(null, video) != true) return
            val track = reader.track(video) ?: return
            if (!activeVideos.add(track.video)) return
            try {
                val request = LocalOnlyRequest { valid(epoch) && TranslationNetworkPolicy.remoteAvailable() }
                if (archive(track, request, { valid(epoch) }) { location ->
                    val cues = source.loadCues(location, epoch, request)
                    if (CaptionTimelineDiskCache.read(CaptionPrefetch.trackFingerprint(location)) != null) cues else emptyList()
                }) HookRuntime.count(FEATURE, "字幕时间轴可读")
            } finally { activeVideos.remove(track.video) }
        }
        fun schedule(task: (Long) -> Unit) {
            val epoch = revision.get()
            if (!valid(epoch)) return
            try {
                worker.execute {
                    try {
                        if (valid(epoch) && OfflineCommentDownloadContract.verify(app)) task(epoch)
                    } catch (_: Exception) {
                        if (valid(epoch)) HookRuntime.count(FEATURE, "未取得可用字幕")
                    }
                }
            } catch (_: RejectedExecutionException) {
                if (valid(epoch)) HookRuntime.count(FEATURE, "字幕队列已满")
            }
        }
        module.trackHook(FEATURE, completed).intercept { chain ->
            val video = chain.args[0]
            val result = chain.proceed()
            if (video != null) schedule { epoch -> save(video, epoch) }
            result
        }
        var active = false
        HookRuntime.subscribe(FEATURE) { settings ->
            val enabled = permitted(settings)
            if (!enabled) cancel()
            resize(worker, settings)
            if (enabled && !active) schedule { epoch ->
                // Local WEBVTT files remain usable without a network. The per-track
                // request in save() still checks network permission for each remote URL.
                val videos = stored.invoke(null) as? List<*> ?: return@schedule
                backfill(videos, { valid(epoch) },
                    { job -> schedule { scheduled -> if (scheduled == epoch) job() } },
                    { save(it, epoch) })
            }
            active = enabled
        }
    }

    // Keep just three cursor tasks on the same opt-in executor. New download
    // completions can run between stored items instead of queuing behind a full scan.
    internal fun backfill(videos: List<*>, current: () -> Boolean, submit: (() -> Unit) -> Unit,
                          save: (Any) -> Unit) {
        val items = videos.take(CaptionTimelineDiskCache.MAX_TRACKS).filterNotNull()
        val index = java.util.concurrent.atomic.AtomicInteger()
        fun next() {
            if (!current()) return
            val video = items.getOrNull(index.getAndIncrement()) ?: return
            submit {
                if (current()) {
                    try { save(video) } finally { next() }
                }
            }
        }
        repeat(minOf(PARALLELISM, items.size)) { next() }
    }

    internal fun archive(track: FeedCaptionLookAhead.Track, request: LocalOnlyRequest, current: () -> Boolean,
        load: (String) -> List<CaptionTimeline.Cue>): Boolean {
        if (track.video.isBlank() || track.url.isBlank() || !current()) return false
        val identity = CaptionPrefetch.trackFingerprint(track.url)
        val prior = CaptionPrefetch.identity(track.video)
        if (prior.isNotEmpty() && prior != identity) return false
        if (!HostCaptionFile.isLocal(track.url) && !request.permitsNetwork()) return false
        if (load(track.url).isEmpty() || !current()) return false
        CaptionPrefetch.noteCandidate(track.video, track.url)
        if (CaptionPrefetch.identity(track.video) != identity || !current()) return false
        return CaptionTimelineDiskCache.associate(track.video, identity)
    }
}
