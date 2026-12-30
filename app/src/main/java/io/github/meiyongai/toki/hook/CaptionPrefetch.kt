package io.github.meiyongai.toki.subtitle.hook

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.RejectedExecutionException

/** 已选字幕文件优先读取私有离线存档；切换视频使迟到结果失效。 */
internal class CaptionPrefetch(
    private val translator: NativeSubtitleTranslator,
    private val foregroundWorker: ThreadPoolExecutor = downloadWorker(1),
    private val worker: ThreadPoolExecutor = downloadWorker(5),
    private val fetchTimeline: ((String, Long, LocalOnlyRequest) -> List<CaptionTimeline.Cue>)? = null,
) : AutoCloseable {
    private val main = Handler(Looper.getMainLooper())
    // 当前文件独占一条通道，后五条共用另一条；拒绝可重试，不静默丢弃已标记的任务。
    private var currentLoading = false
    private var currentRetryAt = 0L
    private var currentFailures = 0
    private var missingTimelineNotified = false
    private var video = ""
    private var url = ""
    private var loadedIdentity = ""
    @Volatile private var token = 0L
    private var cueIndex = CaptionTimeline.Index(emptyList())
    private var cues = emptyList<CaptionTimeline.Cue>()
        set(value) { field = value; cueIndex = CaptionTimeline.Index(value) }
    private var normalized = emptyList<String>()
    private var latestText = ""
    private var current: () -> Boolean = { false }
    private var index = -1
    private val timelines = object : LinkedHashMap<String, List<CaptionTimeline.Cue>>(4, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<CaptionTimeline.Cue>>?) = size > 100
    }
    private var upcoming = emptyList<FeedCaptionLookAhead.Track>()
    private val batches = CaptionBatchCursor()
    private val retryDownloads = mutableMapOf<String, Long>()
    private var checkedAheadAt = 0L
    private var queuedPlan: List<Any?>? = null
    private val loading = mutableSetOf<String>()
    private val attempted = mutableSetOf<String>()
    @Volatile private var closed = false
    private val remoteResume = SubtitleRemoteResume()
    private val source = CaptionTimelineSource { !closed && token == it }
    private val refreshAhead = object : Runnable {
        override fun run() {
            if (closed || !current() || !translator.canPrefetch(video)) return
            ensureCurrentTimeline()
            warmUpcoming()
            main.postDelayed(this, 1500)
        }
    }
    fun cueAt(id: String, positionMs: Long): String? =
        if (timelineReady(id)) cueIndex.at(positionMs) else null

    fun cueRangeAt(id: String, positionMs: Long): CaptionTimeline.Cue? = if (timelineReady(id)) cueIndex.cueAt(positionMs) else null
    fun timelineReady(id: String): Boolean =
        matchesTimeline(id, video, loadedIdentity, identity(id), cues.isNotEmpty())

    fun update(id: String, text: String, valid: () -> Boolean) {
        if (closed) return
        val trackUrl = track(id).orEmpty()
        val nextIdentity = if (trackUrl.isEmpty()) restoredIdentity(id) else identityFor(trackUrl)
        val changed = latestText != text
        latestText = text; current = valid
        val networkResumed = remoteResume.observe(android.os.SystemClock.uptimeMillis(), TranslationNetworkPolicy::remoteAvailable)
        if (video != id || loadedIdentity != nextIdentity || networkResumed && cues.isEmpty()) {
            loadedIdentity = nextIdentity
            video = id; url = trackUrl; cues = emptyList(); normalized = emptyList(); index = -1
            token++
            source.disconnectAll()
            foregroundWorker.queue.clear()
            worker.queue.clear()
            currentLoading = false; currentRetryAt = 0L; currentFailures = 0
            missingTimelineNotified = false
            loading.clear()
            attempted.clear()
            upcoming = emptyList()
            batches.reset()
            retryDownloads.clear()
            checkedAheadAt = 0L
            timelines[loadedIdentity]?.let {
                cues = it; normalized = it.map { cue -> CaptionTimeline.normalize(cue.text) }
                queue()
            }
        } else {
            url = trackUrl // Signed URL refresh must not cancel a valid timeline or batch.
            if (changed) queue()
        }
        ensureCurrentTimeline()
        val now = android.os.SystemClock.uptimeMillis()
        if (now >= checkedAheadAt) {
            checkedAheadAt = now + 1500
            warmUpcoming()
        }
        main.removeCallbacks(refreshAhead)
        main.postDelayed(refreshAhead, 1500)
    }
    private fun fetch(location: String, generation: Long, remote: LocalOnlyRequest): List<CaptionTimeline.Cue> =
        fetchTimeline?.invoke(location, generation, remote) ?: source.loadCues(location, generation, remote)

    private fun ensureCurrentTimeline() {
        val local = HostCaptionFile.isLocal(url)
        val id = video
        val archivedOnly = url.isEmpty() && OfflinePlaybackContext.state.selectedOffline(id) && !realtimeSelected(id)
        if (closed || !current() || !translator.canPrefetch(video) || cues.isNotEmpty() && !local ||
            (!archivedOnly && url.isBlank()) || currentLoading || android.os.SystemClock.uptimeMillis() < currentRetryAt) return
        val generation = token
        val trackUrl = url // A retry uses the newest signed URL, not the first failed one.
        val requestedTrack = loadedIdentity
        val remote = TranslationNetworkPolicy.capture()
        currentLoading = true
        try {
            foregroundWorker.execute {
                if (closed || token != generation) return@execute
                val identity = if (archivedOnly) CaptionTimelineDiskCache.archivedTrack(id).orEmpty() else requestedTrack
                val parsed = try {
                    if (archivedOnly) CaptionTimelineDiskCache.read(identity)?.let(CaptionTimeline::parse).orEmpty()
                    else fetch(trackUrl, generation, remote)
                } catch (error: Exception) {
                    if (token == generation) HookRuntime.event("CaptionPrefetch", "current fetch failed=${error.javaClass.simpleName}")
                    emptyList()
                }
                if (closed || token != generation) return@execute
                val keys = parsed.map { CaptionTimeline.normalize(it.text) }
                main.post {
                    if (closed || token != generation) return@post
                    currentLoading = false
                    if (parsed.isNotEmpty()) {
                        if (archivedOnly) {
                            if (!current() || !translator.canPrefetch(id) || !restoreOffline(id, identity)) return@post
                            loadedIdentity = identity
                        }
                        cues = parsed; normalized = keys
                        timelines[identity] = parsed
                        currentFailures = 0
                        currentRetryAt = if (local) android.os.SystemClock.uptimeMillis() + 1500 else 0L
                        if (current() && timelineReady(video)) translator.timelineUpdated?.invoke(video)
                        HookRuntime.event("CaptionPrefetch", "current timeline ready cues=${parsed.size}")
                        queue()
                    } else {
                        retryCurrentTimeline()
                        if (!remote.permitsNetwork() && !missingTimelineNotified) {
                            missingTimelineNotified = true
                            TranslationNetworkPolicy.showMissingCaption()
                        }
                    }
                }
            }
        } catch (_: RejectedExecutionException) {
            currentLoading = false
            retryCurrentTimeline()
        }
    }

    private fun retryCurrentTimeline() {
        currentFailures = (currentFailures + 1).coerceAtMost(5)
        val delay = retryDelay(currentFailures)
        currentRetryAt = android.os.SystemClock.uptimeMillis() + delay
        HookRuntime.event("CaptionPrefetch", "current timeline unavailable backoffStep=$currentFailures retryMs=$delay; original retained")
    }

    private fun warmUpcoming() {
        if (!current() || !translator.allowLookAhead()) return
        if (upcoming.isNotEmpty() && upcoming.all { track ->
                track.url.isBlank() || timelines[identityFor(track.url)]?.let { cues -> translator.completed(track.video, cues.map { it.text }) } == true
            }) {
            HookRuntime.event("CaptionPrefetch", "batch complete videos=${upcoming.size} completedCache=${translator.completedVideos}/100")
            batches.complete(upcoming.size, translator.completedVideos)
            upcoming = emptyList()
            queuedPlan = null
        }
        // A full cache stays intact while the user watches the first batch.
        // Only selectVideo releases an older watched batch and creates refill space.
        if (translator.completedVideos >= 100) return
        upcoming = try { translator.upcomingTracks(video, batches.offset).take(5) } catch (_: Exception) { emptyList() }
        upcoming.forEach { track -> if (track.url.isNotBlank()) noteCandidate(track.video, track.url) }
        upcoming = upcoming.map { candidate -> candidate.copy(url = track(candidate.video) ?: candidate.url) }
        val generation = token
        upcoming.forEach { track ->
            if (track.url.isBlank()) return@forEach
            val identity = identityFor(track.url)
            if ((retryDownloads[identity] ?: 0L) > android.os.SystemClock.uptimeMillis()) return@forEach
            if (identity in timelines || !attempted.add(identity) || !loading.add(identity)) return@forEach
            val remote = TranslationNetworkPolicy.capture()
            try {
                worker.execute {
                    if (closed || token != generation) return@execute
                    val parsed = try { fetch(track.url, generation, remote) } catch (error: Exception) {
                        if (token == generation) HookRuntime.event("CaptionPrefetch", "upcoming fetch failed=${error.javaClass.simpleName}")
                        emptyList()
                    }
                    main.post {
                        if (!closed && token == generation) {
                            loading.remove(identity)
                            if (parsed.isNotEmpty()) timelines[identity] = parsed
                            else { attempted.remove(identity); retryDownloads[identity] = android.os.SystemClock.uptimeMillis() + 15_000 }
                            HookRuntime.event("CaptionPrefetch", "upcoming timeline cues=${parsed.size}")
                            queue()
                        }
                    }
                }
            } catch (_: RejectedExecutionException) {
                loading.remove(identity); attempted.remove(identity)
                retryDownloads[identity] = android.os.SystemClock.uptimeMillis() + 1500
                HookRuntime.event("CaptionPrefetch", "upcoming queue busy; retry scheduled")
            }
        }
        queue()
    }
    private fun queue() {
        if (!current()) return
        val text = CaptionTimeline.normalize(latestText)
        val found = (maxOf(0, index)..minOf(cues.lastIndex, index + 12)).firstOrNull { normalized[it] == text }
            ?: normalized.indexOf(text).takeIf { it >= 0 }
        if (found != null) index = found
        val generation = token
        val planKey = listOf(generation, found, cues.size, upcoming.map { Triple(it.video, identityFor(it.url), timelines[identityFor(it.url)]?.size) })
        if (queuedPlan == planKey && !translator.prefetchIdle) return
        queuedPlan = planKey
        val currentTexts = cues.subList(found ?: 0, cues.size).map { it.text }
        translator.expect(video, cues.map { it.text })
        val refill = if (translator.completedVideos < 100) upcoming else emptyList()
        for (track in refill) translator.expect(track.video, timelines[identityFor(track.url)].orEmpty().map { it.text })
        val planned = planVideos(video, currentTexts, refill.map { track ->
            track.video to timelines[identityFor(track.url)].orEmpty().map { cue -> cue.text }
        })
        translator.prefetchVideos(planned) {
            !closed && token == generation && current() && translator.canPrefetch(video)
        }
    }
    fun cancel() {
        main.removeCallbacks(refreshAhead)
        token++; source.disconnectAll(); foregroundWorker.queue.clear(); worker.queue.clear()
        currentLoading = false; currentRetryAt = 0L; currentFailures = 0; missingTimelineNotified = false
        video = ""; url = ""; loadedIdentity = ""; latestText = ""; index = -1
        cues = emptyList(); normalized = emptyList(); current = { false }
        upcoming = emptyList(); loading.clear(); attempted.clear(); checkedAheadAt = 0L
        batches.reset(); retryDownloads.clear()
        queuedPlan = null
    }
    override fun close() { closed = true; cancel(); foregroundWorker.shutdown(); worker.shutdown(); timelines.clear() }

    companion object {
        internal fun matchesTimeline(requested: String, loaded: String, loadedTrack: String,
            selectedTrack: String, hasCues: Boolean): Boolean =
            hasCues && requested.isNotBlank() && requested == loaded && loadedTrack.isNotEmpty() &&
                loadedTrack == selectedTrack && !selectedTrack.startsWith("live:")

        private fun downloadWorker(capacity: Int) = ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS,
            ArrayBlockingQueue(capacity), ThreadPoolExecutor.AbortPolicy())
        internal fun retryDelay(failures: Int): Long = (1500L shl (failures.coerceIn(1, 5) - 1)).coerceAtMost(15_000)

        internal fun plan(current: List<String>, upcoming: List<List<String>>): List<String> {
            return planVideos("current", current, upcoming.mapIndexed { index, texts -> "next$index" to texts })
                .map { it.text }.distinct()
        }
        internal fun planVideos(video: String, current: List<String>, upcoming: List<Pair<String, List<String>>>): List<CaptionTranslationInput> {
            val bounded = upcoming.take(5)
            val future = (0 until (bounded.maxOfOrNull { it.second.size } ?: 0)).flatMap { position ->
                bounded.mapNotNull { (id, texts) -> texts.getOrNull(position)?.let { CaptionTranslationInput(id, it) } }
            }
            return (current.take(3).map { CaptionTranslationInput(video, it) } + future +
                current.drop(3).map { CaptionTranslationInput(video, it) }).distinct()
        }
        private val tracks = LinkedHashMap<String, String>()
        private val trackIdentities = LinkedHashMap<String, String>()
        // A confirmed realtime selection can lack a file. Keep the offline record, but never
        // let a stale feed candidate or its timeline override live renderer frames.
        private val realtime = LinkedHashMap<String, Int>()
        private const val PREF_NAME = "toki_subtitle_tracks"
        private const val KEY_JSON = "tracks"
        private var persisted = false

        private fun trackPrefs(): android.content.SharedPreferences? =
            HookRuntime.hostContext?.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

        @Synchronized fun loadTracks() {
            if (persisted) return
            try {
                val preferences = trackPrefs() ?: return
                persisted = true
                val raw = preferences.getString(KEY_JSON, null) ?: return
                if (raw.length > 2 * 1024 * 1024) return
                val decoded = String(Base64.getDecoder().decode(raw), Charsets.UTF_8)
                val rows = decoded.lineSequence().filter { it.isNotBlank() }.mapNotNull { line ->
                    val sep = line.indexOf('\u0001')
                    if (sep <= 0) null else line.substring(0, sep) to line.substring(sep + 1)
                }.take(128).toMap()
                rows.forEach { (video, location) ->
                    if (video.isNotBlank() && video.length <= 256 && location.length <= 8192 && video !in tracks) {
                        tracks[video] = location
                        trackIdentities[video] = trackFingerprint(location)
                    }
                }
                while (tracks.size > 128) {
                    val oldest = tracks.keys.first()
                    tracks.remove(oldest)
                    trackIdentities.remove(oldest)
                }
                persisted = true
                HookRuntime.event("CaptionPrefetch", "track identities restored=${rows.size}")
            } catch (error: Exception) {
                HookRuntime.event("CaptionPrefetch", "track restore unavailable type=" + error.javaClass.simpleName)
            }
        }

        @Synchronized private fun persistTracks() {
            try {
                val preferences = trackPrefs() ?: return
                val text = buildString {
                    tracks.forEach { (video, location) -> append(video).append('\u0001').append(location).append('\n') }
                }
                val encoded = Base64.getEncoder().encodeToString(text.toByteArray(Charsets.UTF_8))
                preferences.edit().putString(KEY_JSON, encoded).apply()
            } catch (error: Exception) {
                HookRuntime.event("CaptionPrefetch", "track write unavailable type=" + error.javaClass.simpleName)
            }
        }
        @Synchronized fun noteCandidate(video: String, location: String?) {
            loadTracks()
            // Playback selection is authoritative; a stale feed model cannot flip it back.
            if (!location.isNullOrBlank() && video.isNotBlank() && video !in tracks && video !in realtime) note(video, location)
        }
        @Synchronized fun noteRealtime(video: String, subId: Int) {
            if (video.isBlank() || subId == -1) return
            if (restored?.first == video) restored = null
            realtime[video] = subId
            while (realtime.size > 128) realtime.remove(realtime.keys.first())
        }
        private fun identityFor(location: String): String = if (location.isBlank()) "" else trackFingerprint(location)
        @Synchronized fun note(video: String, location: String?) {
            loadTracks()
            if (restored?.first == video) restored = null
            realtime.remove(video)
            if (!location.isNullOrBlank()) {
                if (tracks[video] == location) return
                tracks[video] = location
                trackIdentities[video] = trackFingerprint(location)
            } else {
                tracks.remove(video)
                trackIdentities.remove(video)
            }
            while (tracks.size > 128) {
                val oldest = tracks.keys.first()
                tracks.remove(oldest)
                trackIdentities.remove(oldest)
            }
            persistTracks()
        }
        @Synchronized private fun track(video: String) = if (video in realtime) null else tracks[video]
        private var restored: Pair<String, String>? = null
        @Synchronized private fun realtimeSelected(video: String) = video in realtime
        @Synchronized private fun restoredIdentity(video: String): String =
            restored?.takeIf { it.first == video && video !in realtime && OfflinePlaybackContext.state.selectedOffline(video) }
                ?.second.orEmpty()

        @Synchronized private fun restoreOffline(video: String, identity: String): Boolean {
            if (identity.isEmpty() || video in realtime || video in tracks ||
                !OfflinePlaybackContext.state.selectedOffline(video)) return false
            restored = video to identity
            return true
        }

        @Synchronized fun identity(video: String): String = realtime[video]?.let { "live:$it" }
            ?: trackIdentities[video] ?: restoredIdentity(video)

        /** Only the stable digest partitions translations; signed URLs are kept in host-private track preferences. */
        internal fun trackFingerprint(location: String): String {
            val stable = runCatching {
                val uri = java.net.URI(location).normalize()
                val volatile = setOf("ts", "_rticket", "timestamp", "expires", "expire", "x-expires",
                    "signature", "x-signature", "sign", "sig", "token", "auth", "auth_key",
                    "authorization", "x-bogus", "x-tt-params", "x-tt-token")
                val query = uri.rawQuery.orEmpty().split('&').filter { pair ->
                    pair.substringBefore('=').lowercase() !in volatile
                }.sorted().joinToString("&")
                "${uri.scheme?.lowercase()}://${uri.rawAuthority?.lowercase()}${uri.rawPath}" +
                    if (query.isBlank()) "" else "?$query"
            }.getOrDefault(location)
            val bytes = java.security.MessageDigest.getInstance("SHA-256")
                .digest(stable.toByteArray(Charsets.UTF_8)).take(12)
            val digits = "0123456789abcdef"
            return buildString(24) {
                bytes.forEach { byte ->
                    val value = byte.toInt() and 0xff
                    append(digits[value ushr 4]); append(digits[value and 0x0f])
                }
            }
        }
    }
}

/** Same disk-first, bounded transport for the selected player and completed downloads.
 * Each owner has its own cancellation generation and connections.
 */
internal class CaptionTimelineSource(private val valid: (Long) -> Boolean) {
    private val connections = java.util.concurrent.ConcurrentHashMap.newKeySet<HttpURLConnection>()
    fun disconnectAll() { connections.toList().forEach { it.disconnect() }; connections.clear() }
    private val domains = setOf("tiktokcdn.com", "tiktokcdn-us.com", "tiktokcdn-eu.com", "tiktokv.com",
            "byteoversea.com", "ibytedtos.com", "muscdn.com", "tiktok.com", "ibyteimg.com")
    fun loadCues(location: String, generation: Long, remote: LocalOnlyRequest): List<CaptionTimeline.Cue> {
        check(valid(generation))
        val identity = CaptionPrefetch.trackFingerprint(location)
        // Real-time captions are host-private WEBVTT files and can grow while playing.
        // Read them before an archived body; never turn a local path into an HTTPS request.
        if (HostCaptionFile.isLocal(location)) {
            val app = checkNotNull(HookRuntime.hostContext)
            val body = try {
                HostCaptionFile.read(app.filesDir, location) { valid(generation) }
            } catch (_: java.io.FileNotFoundException) {
                // The host removes its temporary WEBVTT after playback. Only an exact archived
                // match may replace a missing, previously validated file. Never fetch a path.
                check(valid(generation))
                return CaptionTimelineDiskCache.read(identity)?.let(CaptionTimeline::parse).orEmpty()
            }
            val parsed = CaptionTimeline.parse(body)
            if (parsed.isNotEmpty() && valid(generation)) CaptionTimelineDiskCache.save(identity, body)
            return parsed
        }
        CaptionTimelineDiskCache.read(identity)?.let { stored ->
            val parsed = CaptionTimeline.parse(stored)
            if (parsed.isNotEmpty()) return parsed
        }
        val body = read(location, generation, remote)
        val parsed = CaptionTimeline.parse(body)
        if (parsed.isNotEmpty() && valid(generation)) CaptionTimelineDiskCache.save(identity, body)
        return parsed
    }

    private fun read(location: String, generation: Long, remote: LocalOnlyRequest): String {
        var next = location
        repeat(4) {
            check(valid(generation))
            val address = URL(next)
            require(address.protocol == "https")
            val host = address.host.lowercase()
            require(domains.any { host == it || host.endsWith(".$it") })
            check(valid(generation) && remote.permitsNetwork()) { "Local-only caption file unavailable" }
            val request = address.openConnection() as HttpURLConnection
            connections.add(request)
            request.connectTimeout = 5000; request.readTimeout = 5000; request.instanceFollowRedirects = false
            try {
                check(valid(generation) && remote.permitsNetwork()) { "Caption network access revoked" }
                val code = request.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    next = URL(address, request.getHeaderField("Location") ?: error("redirect")).toString()
                } else {
                    require(code == 200 && request.contentLengthLong <= 1_048_576)
                    val bytes = request.inputStream.use { input ->
                        java.io.ByteArrayOutputStream().use { output ->
                            val buffer = ByteArray(8192)
                            while (true) {
                                check(valid(generation) && remote.permitsNetwork())
                                val size = input.read(buffer); if (size < 0) break
                                require(output.size() + size <= 1_048_576)
                                output.write(buffer, 0, size)
                            }
                            output.toByteArray()
                        }
                    }
                    require(bytes.size <= 1_048_576)
                    return bytes.toString(Charsets.UTF_8)
                }
            } finally { request.disconnect(); connections.remove(request) }
        }
        error("redirect limit")
    }
}

/** Only verified host realtime-caption files. No content resolver, arbitrary path or network fallback. */
internal object HostCaptionFile {
    private const val MAX_BYTES = 1_048_576
    fun isLocal(location: String): Boolean = location.startsWith("/") || location.startsWith("file:")
    fun read(filesDir: java.io.File, location: String, current: () -> Boolean): String {
        require(isLocal(location))
        val namedRoot = java.io.File(filesDir.canonicalFile, "realtime_captions_cache")
        val allowed = namedRoot.canonicalFile
        require(allowed == namedRoot.absoluteFile) { "Symlinked caption root" }
        val named = if (location.startsWith("file:")) java.io.File(java.net.URI(location)) else java.io.File(location)
        val file = named.canonicalFile
        require(file.parentFile == allowed && file.name.startsWith("cla_realtime_")) { "Caption file outside host realtime directory" }
        if (!file.exists()) throw java.io.FileNotFoundException("Caption file expired")
        require(file.isFile && file.length() in 1..MAX_BYTES.toLong()) { "Local caption file missing or oversized" }
        return file.inputStream().use { input ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                check(current()) { "Local caption read cancelled" }
                val count = input.read(buffer)
                if (count < 0) break
                require(output.size() + count <= MAX_BYTES)
                output.write(buffer, 0, count)
            }
            output.toString("UTF-8")
        }
    }
}
