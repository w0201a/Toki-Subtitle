package io.github.meiyongai.toki.subtitle.hook

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import io.github.meiyongai.toki.subtitle.model.SubtitleRenderPolicy
import io.github.meiyongai.toki.subtitle.provider.ConfigClient
import java.util.Base64
import java.lang.reflect.Proxy
import java.util.Locale

/** 当前句与预读各一条请求通道，按 100 个视频保存译文；主线程持有状态。 */
internal class NativeSubtitleTranslator(
    private val enabled: (String) -> Boolean,
    private val translate: (String, (String?) -> Unit) -> AutoCloseable,
    private val report: (String) -> Unit = {},
    private val access: () -> LocalOnlyRequest = TranslationNetworkPolicy::capture,
    private val timelineEnabled: (String) -> Boolean = enabled,
) : AutoCloseable {
    private class Job(val text: String, var current: () -> Boolean, var deliver: (String) -> Unit,
        var foreground: Boolean = true, val video: String = "", val trackIdentity: String = "", val remote: LocalOnlyRequest) {
        val key = Triple(video, trackIdentity, CaptionTimeline.normalize(text))
        var subscription: AutoCloseable? = null
        var retries = 0
        var retryAt = 0L
        var startedAt = 0L
        var timeout: Runnable? = null
    }
    private val main = Handler(Looper.getMainLooper())
    private val cache = VideoCaptionCache(100)

    init {
        CaptionPrefetch.loadTracks()
        restorePersistentCache()
    }

    private fun prefs(): android.content.SharedPreferences? = HookRuntime.hostContext?.getSharedPreferences(
        "toki_subtitle_persist", Context.MODE_PRIVATE)

    private fun restorePersistentCache() {
        try { readPersistentCache() } catch (error: Exception) {
            HookRuntime.event("NativeSubtitleTranslation", "cache restore unavailable type=" + error.javaClass.simpleName)
        }
    }

    private fun readPersistentCache() {
        val preferences = prefs() ?: return
        if (preferences.contains("videos_v2")) {
            CaptionCacheStorage.load(preferences, "videos_v2")?.let(cache::restore)
            return
        }
        // Best-effort migration only; retain the original archive for recovery.
        val stored = preferences.getString("videos", null) ?: return
        if (stored.length > 12 * 1024 * 1024) return
        val restored = runCatching {
            val decoded = String(Base64.getDecoder().decode(stored), Charsets.UTF_8)
            val videos = linkedMapOf<String, VideoCaptionCache.Video>()
            var currentVideo: String? = null
            var currentTrack = ""
            var currentValues = linkedMapOf<String, String>()
            var currentExpected: MutableSet<String>? = null
            fun flush() {
                val id = currentVideo ?: return
                videos[id] = VideoCaptionCache.Video(currentTrack, LinkedHashMap(currentValues), currentExpected?.toSet())
                currentValues = linkedMapOf(); currentExpected = null; currentVideo = null; currentTrack = ""
            }
            decoded.lineSequence().forEach { line ->
                when {
                    line.startsWith("V:") -> { flush(); currentVideo = line.removePrefix("V:"); }
                    line.startsWith("T:") -> currentTrack = line.removePrefix("T:")
                    line.startsWith("E:") -> { currentExpected = (currentExpected ?: mutableSetOf()).also { it.add(line.removePrefix("E:")) } }
                    line.startsWith("C:") -> { val cSep = '\u0001'; val sep = line.indexOf(cSep); if (sep > 0) currentValues[line.substring(2, sep)] = line.substring(sep + 1) }
                }
            }
            flush()
            videos
        }.getOrNull() ?: return
        cache.restore(restored)
        CaptionCacheStorage.save(preferences, "videos_v2", cache.snapshot())
        HookRuntime.event("NativeSubtitleTranslation", "persistent cache restored videos=${restored.size}")
    }

    private var persistenceScheduled = false
    private val flushPersistence = Runnable {
        persistenceScheduled = false
        try {
            prefs()?.let { CaptionCacheStorage.save(it, "videos_v2", cache.snapshot()) }
        } catch (error: Exception) {
            HookRuntime.event("NativeSubtitleTranslation", "cache submission unavailable type=" + error.javaClass.simpleName)
        }
    }

    private fun persistCache() {
        if (persistenceScheduled) return
        persistenceScheduled = true
        main.postDelayed(flushPersistence, 400)
    }

    private fun flushCache() {
        main.removeCallbacks(flushPersistence)
        flushPersistence.run()
    }
    private var pending: Job? = null
    private var active: Job? = null
    private var background: Job? = null
    private val ahead = ArrayDeque<Job>()
    private val trackPrefetch = CaptionPrefetch(this)
    internal var timelineUpdated: ((String) -> Unit)? = null
    internal var allowLookAhead: () -> Boolean = { true }
    var upcomingTracks: (String, Int) -> List<FeedCaptionLookAhead.Track> = { _, _ -> emptyList() }
    private var nextRequestAt = 0L
    private var nextForegroundAt = 0L
    private var prefetchBackoffAt = 0L
    private var failures = 0
    private var diagnosticAt = 0L
    private var lastDiagnostic = ""
    private var closed = false
    private var selectedVideo = ""
    private val nativeFrames = LinkedHashMap<String, Long>()
    private val nativeFrameTexts = LinkedHashMap<String, String>()
    private val playback = CaptionPlaybackClock()
    internal val playbackRevision: Long get() = playback.revision
    internal var requestRevision = 0L
        private set
    internal var cacheRevision = 0L
        private set
    internal fun cached(video: String, text: String, track: String): String? = cache[video, text, track]
    internal fun playbackProgress(video: String, positionMs: Long): Boolean {
        if (!playback.progress(video, positionMs)) return false
        invalidatePlaybackPresentation()
        return true
    }
    private fun invalidatePlaybackPresentation() {
        requestRevision++
        nativeFrames.clear(); nativeFrameTexts.clear()
        pending = null
        releaseActive()
        main.removeCallbacks(pump)
        main.post(pump)
    }
    private val pump = Runnable { startNext() }

    fun isEnabled(videoId: String): Boolean = !closed && videoId.isNotBlank() && try {
        enabled(videoId) && !isChinese(trackLanguage(videoId))
    } catch (_: Exception) { false }
    fun canPrefetch(videoId: String): Boolean = !closed && videoId.isNotBlank() &&
        try { timelineEnabled(videoId) } catch (_: Exception) { false }

    fun request(text: String, current: () -> Boolean, deliver: (String) -> Unit) {
        request("", text, current, deliver)
    }

    private val localMissVideos = linkedSetOf<String>()
    private fun localMiss(video: String) {
        report("local translation unavailable; original retained; no local engine")
        if (localMissVideos.add(video)) {
            while (localMissVideos.size > 100) localMissVideos.remove(localMissVideos.first())
            TranslationNetworkPolicy.showMissingTranslation()
        }
    }

    fun request(videoId: String, text: String, current: () -> Boolean, deliver: (String) -> Unit) {
        if (closed || text.length !in 1..1000 || !text.any(Char::isLetter) || !current()) return
        val sourceTrack = trackIdentity(videoId)
        cache.selectTrack(videoId, sourceTrack)
        val key = Triple(videoId, sourceTrack, CaptionTimeline.normalize(text))
        cache[videoId, text, sourceTrack]?.let {
            pending = null
            report("cache-hit videos=${cache.size}")
            updateDiagnostics()
            deliver(it)
            return
        }
        val remote = access()
        if (!remote.permitsNetwork()) { localMiss(videoId); return }
        // 先按正文复用，再检查旧代次；同句重现不能取消已经发出的同一请求。
        listOfNotNull(active, background).firstOrNull { it.key == key && it.remote.permitsNetwork() }?.let {
            it.current = current
            it.deliver = deliver
            it.foreground = true
            pending = null
            report("reuse lane=${if (it === active) "current" else "prefetch"}")
            return
        }
        if (active?.let { !it.current() || !it.remote.permitsNetwork() } == true) releaseActive()
        // 后来的当前帧替换尚未发送的旧帧，不积累视频/字幕队列。
        pending = Job(text, current, deliver, video = videoId, trackIdentity = sourceTrack, remote = remote)
        main.removeCallbacks(pump)
        // 当前句立即排程；同一主线程周期内仍合并为最新句。
        main.post(pump)
    }

    fun readAhead(videoId: String, text: String, current: () -> Boolean) {
        if (acceptsReadAhead(videoId) && canPrefetch(videoId)) trackPrefetch.update(videoId, text, current)
    }
    internal fun acceptsReadAhead(videoId: String): Boolean = selectedVideo.isBlank() || selectedVideo == videoId

    internal fun prefetch(texts: List<String>, current: () -> Boolean) {
        prefetchVideos(texts.take(32).map { CaptionTranslationInput("", it) }, current)
    }

    internal fun prefetchVideos(texts: List<CaptionTranslationInput>, current: () -> Boolean) {
        ahead.clear()
        val remote = access()
        if (!remote.permitsNetwork()) return
        texts.forEach { cache.selectTrack(it.video, trackIdentity(it.video)) }
        val allowed = texts.map { it.video }.distinct().associateWith { it.isBlank() || isEnabled(it) }
        texts.asSequence().filter { it.text.length in 1..1000 && it.text.any(Char::isLetter) &&
                allowed[it.video] == true }
            .map { Job(it.text, current, {}, foreground = false, video = it.video,
                trackIdentity = trackIdentity(it.video), remote = remote) }
            .filter { cache[it.video, it.text, it.trackIdentity] == null && it.key != active?.key && it.key != background?.key }
            .distinctBy { it.key }.forEach { ahead += it }
        main.removeCallbacks(pump)
        main.post(pump)
    }

    private fun startNext() {
        if (closed) return
        if (pending?.current?.invoke() == false) pending = null
        while (ahead.firstOrNull()?.let { !it.current() || it.key == active?.key || it.key == background?.key } == true)
            ahead.removeFirst()
        // 两条有界通道：当前句不排在预读后面，也不取消仍能用于缓存的预读。
        val foreground = active == null && pending != null
        val job = if (foreground) checkNotNull(pending)
            else if (background == null && pending == null) ahead.removeFirstOrNull() ?: return
            else return
        if (!job.current()) { if (foreground) pending = null; main.post(pump); return }
        cache[job.video, job.text, job.trackIdentity]?.let {
            if (foreground) pending = null
            if (job.current()) job.deliver(it)
            main.post(pump)
            return
        }
        if (!job.remote.permitsNetwork()) {
            if (foreground) { pending = null; localMiss(job.video) }
            main.post(pump)
            return
        }
        // Prefetch pacing must not reserve the foreground lane. Foreground
        // requests keep their own 250ms bound, while prefetch yields to both.
        val wait = maxOf(if (foreground) nextForegroundAt else nextRequestAt,
            if (foreground) job.retryAt else prefetchBackoffAt) - SystemClock.uptimeMillis()
        if (wait > 0) {
            if (!foreground) ahead.addFirst(job)
            main.postDelayed(pump, wait)
            return
        }
        if (foreground) { pending = null; active = job } else background = job
        job.startedAt = SystemClock.uptimeMillis()
        nextRequestAt = job.startedAt + 250
        if (foreground) nextForegroundAt = nextRequestAt
        job.timeout = Runnable { finish(job, null, "timeout") }.also { main.postDelayed(it, 6000) }
        report("request lane=${if (foreground) "current" else "prefetch"} chars=${job.text.length}")
        try {
            val subscription = translate(job.text) { result ->
                if (Looper.myLooper() == main.looper) finish(job, result, "empty-or-error")
                else main.post { finish(job, result, "empty-or-error") }
            }
            if (active === job || background === job) job.subscription = subscription else subscription.close()
            main.post(pump)
        } catch (error: Exception) {
            finish(job, null, error.cause?.javaClass?.simpleName ?: error.javaClass.simpleName)
        }
    }

    private fun finish(job: Job, result: String?, failure: String) {
        if (closed || (active !== job && background !== job)) return
        job.timeout?.let(main::removeCallbacks)
        if (active === job) active = null else background = null
        try { job.subscription?.close() } catch (_: Exception) { }
        val remoteAllowed = job.remote.permitsNetwork()
        val translated = result?.trim()?.takeIf { remoteAllowed && it.isNotEmpty() && it.length <= 4000 }
        if (translated != null) {
            failures = 0
            val trackCurrent = trackIdentity(job.video) == job.trackIdentity
            if (trackCurrent) {
                cache.put(job.video, job.text, translated, job.trackIdentity)
                cacheRevision++
                persistCache()
            }
            val current = job.current() && trackCurrent
            report("success lane=${if (job.foreground) "current" else "prefetch"} chars=${translated.length} current=$current trackCurrent=$trackCurrent cachedVideos=${cache.size} elapsedMs=${SystemClock.uptimeMillis() - job.startedAt}")
            updateDiagnostics()
            if (current) job.deliver(translated)
        } else if (!remoteAllowed) {
            report("remote operation revoked; original retained; no retry")
        } else {
            failures = (failures + 1).coerceAtMost(5)
            val delay = (1000L shl (failures - 1)).coerceAtMost(15000L)
            // 预读失败不能让当前字幕跟着等待最多 15 秒。
            if (job.foreground && job.current()) job.retryAt = SystemClock.uptimeMillis() + delay
            else prefetchBackoffAt = SystemClock.uptimeMillis() + delay
            // 短暂网络错误仅为仍在显示的当前句重试一次，不追逐旧句，也不自动重试预读句。
            if (job.foreground && job.retries == 0 && pending == null && job.current()) {
                job.retries++
                job.subscription = null
                pending = job
            }
            report("unavailable reason=$failure; backoffMs=$delay; original retained")
        }
        main.removeCallbacks(pump)
        main.post(pump)
    }

    fun cancel() {
        requestRevision++
        if (persistenceScheduled) flushCache()
        trackPrefetch.cancel()
        main.removeCallbacks(pump)
        pending = null
        ahead.clear()
        releaseActive()
        background?.let { job ->
            background = null
            job.timeout?.let(main::removeCallbacks)
            try { job.subscription?.close() } catch (_: Exception) { }
        }
    }

    private fun releaseActive() {
        active?.timeout?.let(main::removeCallbacks)
        val subscription = active?.subscription
        active = null
        try { subscription?.close() } catch (_: Exception) { }
    }

    override fun close() { timelineUpdated = null; flushCache(); closed = true; cancel(); trackPrefetch.close(); cache.clear() }

    internal fun completed(video: String, texts: List<String>) = cache.complete(video, texts, trackIdentity(video))
    internal fun expect(video: String, texts: List<String>) {
        cache.expect(video, texts, trackIdentity(video))
        updateDiagnostics()
    }
    internal val completedVideos: Int get() = cache.size
    internal val prefetchIdle: Boolean get() = background == null && ahead.isEmpty()
    internal fun cueAt(video: String, positionMs: Long) = trackPrefetch.cueAt(video, positionMs)
    internal fun timelineReady(video: String): Boolean = trackPrefetch.timelineReady(video)
    internal fun cueRangeAt(video: String, positionMs: Long): CaptionTimeline.Cue? = trackPrefetch.cueRangeAt(video, positionMs)
    internal fun trackIdentity(video: String): String = CaptionPrefetch.identity(video)
    internal fun clearCache() {
        cancel()
        cache.clear()
        flushCache()
        report("cache cleared")
        updateDiagnostics()
    }
    private fun updateDiagnostics() {
        if (!CaptionDebugOverlay.enabled) return
        val now = SystemClock.uptimeMillis()
        if (now - diagnosticAt < 1000) return
        val current = diagnosticSummary()
        if (current == lastDiagnostic) return
        diagnosticAt = now
        lastDiagnostic = current
        HookRuntime.detail("NativeSubtitleTranslation", current)
    }
    internal fun diagnosticSummary(): String = "${cache.diagnostic()} active=${active != null} background=${background != null} queued=${ahead.size}"
    internal fun trackSummary(video: String): String = trackIdentity(video).take(8).ifBlank { "pending" }
    internal fun noteNativeFrame(video: String, visible: Boolean = true, text: String? = null) {
        if (video.isBlank()) return
        if (!visible) { nativeFrames.remove(video); nativeFrameTexts.remove(video); return }
        // Rebinding the same stuck native line must not renew its suppression lease forever.
        // Null remains an explicit ownership signal for callers without a text frame.
        if (text != null && nativeFrameTexts[video] == text && video in nativeFrames) return
        nativeFrames[video] = SystemClock.uptimeMillis()
        if (text != null) nativeFrameTexts[video] = text
        while (nativeFrames.size > 100) {
            val oldest = nativeFrames.keys.first(); nativeFrames.remove(oldest); nativeFrameTexts.remove(oldest)
        }
    }
    /** Legacy overlay compatibility only; installed SubtitleSessionPresenter never uses this lease. */
    internal fun hasNativeFrame(video: String): Boolean = nativeFrames[video]?.let {
        SystemClock.uptimeMillis() - it < 2000
    } == true
    internal fun selectVideo(video: String, owner: Any? = null) {
        if (playback.select(video, owner)) invalidatePlaybackPresentation()
        selectedVideo = video
        val released = cache.select(video)
        if (released > 0) {
            persistCache()
            report("watched batch released=$released completedCache=${cache.size}/100")
        }
    }

    companion object {
        // 来自播放器实际选择结果，仅用于避免重复翻译已选中的中文轨。不保留字幕正文。
        private val trackLanguages = object : LinkedHashMap<String, String>(256, .75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 128
        }
        private val hostVisibility = object : LinkedHashMap<String, Boolean>(128, .75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?) = size > 128
        }
        @Synchronized fun noteCaptionsEnabled(video: String, enabled: Boolean) {
            if (video.isNotBlank() && video != "?") hostVisibility[video] = enabled
        }
        @Synchronized private fun captionsEnabled(video: String): Boolean? = hostVisibility[video]

        @Synchronized fun noteTrack(videoId: String, language: String?) {
            if (language == null) trackLanguages.remove(videoId) else trackLanguages[videoId] = language
        }
        @Synchronized private fun trackLanguage(videoId: String): String? = trackLanguages[videoId]
        private fun isChinese(language: String?): Boolean = language?.lowercase(Locale.ROOT)
            ?.replace('_', '-')?.let { it == "zh" || it.startsWith("zh-") } == true

        fun connect(loader: ClassLoader): NativeSubtitleTranslator {
            val facade = loader.adaptiveClass("X.03hV")
            val service = facade.adaptiveDeclaredField("LIZIZ").get(null)
            val override = facade.adaptiveDeclaredMethod("LJL", String::class.java)
            val automaticPreference = runCatching {
                loader.adaptiveClass("X.08aF").adaptiveDeclaredMethod("LIZ") to
                    loader.adaptiveClass("com.ss.android.ugc.aweme.translation.service.ITranslationKevaService").adaptiveMethod("LIZ")
            }.getOrNull()
            if (automaticPreference == null) HookRuntime.event("NativeSubtitleTranslation", "optional automatic preference unavailable; module switch and per-video override remain active")
            fun captionEnabled(videoId: String): Boolean =
                ConfigClient.getBoolean("video_translate_enabled") &&
                    when ((override.invoke(service, videoId) as? Enum<*>)?.name) {
                        "OVERRIDE_TO_ORIGINAL" -> false
                        "OVERRIDE_TO_TRANSLATED" -> true
                        else -> automaticPreference?.let { (holder, automatic) -> automatic.invoke(holder.invoke(null)) == true } ?: true
                    }
            return NativeSubtitleTranslator(enabled = { videoId ->
                captionEnabled(videoId) &&
                    ConfigClient.getString("subtitle_text_mode", "translated") != "original" &&
                    (SubtitleRenderPolicy.styled(ConfigClient.snapshot()) ||
                        ConfigClient.getString("subtitle_text_mode", "translated") == "bilingual")
            }, translate = transport(loader), report = { HookRuntime.event("NativeSubtitleTranslation", it) },
                timelineEnabled = { id ->
                    val settings = ConfigClient.snapshot()
                    val visible = captionsEnabled(id)
                    OfflineCaptionDownloads.original(settings, visible, id) ||
                        SubtitleRenderPolicy.timeline(SubtitleRenderPolicy.styled(settings), visible) { captionEnabled(id) }
                }).also { translator ->
                    translator.allowLookAhead = { ConfigClient.getBoolean("video_translate_enabled") }
                }
        }

        /** 独立请求通道，供评论投票使用；不进入视频字幕的排程或预读队列。 */
        fun transport(loader: ClassLoader, access: () -> LocalOnlyRequest = TranslationNetworkPolicy::capture,
            failure: (Throwable) -> Unit = {}): (String, (String?) -> Unit) -> AutoCloseable {
            val facade = loader.adaptiveClass("X.03hV")
            val serviceField = facade.adaptiveDeclaredField("LIZIZ")
            val method = facade.adaptiveDeclaredMethod("LJIIJ", String::class.java)
            val consumer = loader.adaptiveClass("X.02u8")
            check(consumer.isInterface && consumer.adaptiveMethod("accept", Any::class.java).returnType == Void.TYPE)
            val disposable = loader.adaptiveClass("X.02tV")
            val dispose = disposable.adaptiveMethod("dispose")
            val subscribe = loader.adaptiveClass("X.02tQ").adaptiveMethod("LJJZ", consumer, consumer)
            check(disposable.isAssignableFrom(subscribe.returnType))
            val result = loader.adaptiveClass("com.ss.android.ugc.aweme.translation.model.TranslationResult")
            val content = result.adaptiveField("translatedContent")
            check(content.type == String::class.java)
            fun callback(action: (Any?) -> Unit): Any = Proxy.newProxyInstance(loader, arrayOf(consumer)) { proxy, invoked, args ->
                when (invoked.name) {
                    "accept" -> { action(args?.firstOrNull()); null }
                    "equals" -> proxy === args?.firstOrNull()
                    "hashCode" -> System.identityHashCode(proxy)
                    "toString" -> "TokiSubtitleConsumer"
                    else -> null
                }
            }
            return request@{ text, complete ->
                val remote = access()
                if (!remote.permitsNetwork()) {
                    HookRuntime.event("NativeSubtitleTranslation", "local-only: host transport not invoked")
                    complete(null)
                    return@request AutoCloseable { }
                }
                val service = serviceField.get(null)
                val observable = checkNotNull(method.invoke(service, text))
                val subscription = subscribe.invoke(observable,
                    callback { value -> complete(if (remote.permitsNetwork() && result.isInstance(value)) content.get(value) as? String else null) },
                    callback { error ->
                        val cause=error as? Throwable ?: IllegalStateException("Host translation failed without Throwable")
                        HookRuntime.event("NativeSubtitleTranslation", OfflineCommentRequestFailure.describe("translation",cause))
                        failure(cause)
                        complete(null)
                    })
                AutoCloseable { if (subscription != null) dispose.invoke(subscription) }
            }
        }
    }
}
