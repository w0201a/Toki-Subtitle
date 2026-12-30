package io.github.meiyongai.toki.subtitle.hook

import android.content.Context
import io.github.meiyongai.toki.subtitle.provider.ConfigSnapshot
import java.io.File
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [29, 35])
class OfflineCaptionDownloadsTest {
    private val enabled = ConfigSnapshot(mapOf(OfflineVideoHook.KEY to true))
    private val local = ConfigSnapshot(mapOf(OfflineVideoHook.KEY to true, TranslationNetworkPolicy.KEY to true))
    private val body = "WEBVTT\n\n00:00:00.100 --> 00:00:01.800\n本地原文\n\n"

    // Robolectric gives every method a different application, while the runtime
    // keeps the process application. Scope the synthetic host to this test.
    private val host = HookRuntime::class.java.getDeclaredField("hostContext").apply { isAccessible = true }
    private val previous = host.get(HookRuntime)

    @org.junit.After fun releaseHost() {
        OfflinePlaybackContext.state.clear()
        CaptionPrefetch.note("sample", null)
        host.set(HookRuntime, previous)
    }

    @Test fun onlyExplicitOptInCanSplitVideoOrRaiseCaptionConcurrency() {
        val key = io.github.meiyongai.toki.subtitle.provider.ConfigSchema.PARALLEL_DOWNLOADS
        val worker = java.util.concurrent.ThreadPoolExecutor(1, 1, 1, java.util.concurrent.TimeUnit.SECONDS,
            java.util.concurrent.ArrayBlockingQueue<Runnable>(8))
        val on = ConfigSnapshot(mapOf(OfflineVideoHook.KEY to true, key to true))
        val blocked = ConfigSnapshot(mapOf(OfflineVideoHook.KEY to true, key to true, TranslationNetworkPolicy.KEY to true))
        try {
            for (settings in listOf(null, enabled, on, blocked, on, ConfigSnapshot(mapOf(key to true)), on, enabled, null)) {
                val expected = settings === on
                assertEquals(expected, OfflineVideoDispatch.parallelAllowed(settings))
                OfflineCaptionDownloads.resize(worker, settings)
                assertEquals(if (expected) 3 else 1, worker.corePoolSize)
                assertEquals(worker.corePoolSize, worker.maximumPoolSize)
            }
        } finally { worker.shutdownNow() }
    }

    @Before fun prepare() {
        HookRuntime.start("offline-caption-fixture") { _, _ -> }
        val context = RuntimeEnvironment.getApplication()
        host.set(HookRuntime, context)
        assertSame(context, HookRuntime.hostContext)
        context.getSharedPreferences("toki_caption_timelines", Context.MODE_PRIVATE).edit().clear().commit()
        CaptionPrefetch.note("sample", null)
    }

    @Test fun downloadingAndShowingOriginalHaveIndependentEligibility() {
        assertTrue(OfflineCaptionDownloads.permitted(enabled))
        assertFalse(OfflineCaptionDownloads.permitted(null))
        assertFalse(OfflineCaptionDownloads.permitted(local))
        assertFalse(OfflineCaptionDownloads.permitted(ConfigSnapshot(mapOf("video_translate_enabled" to true))))
        val playback = OfflinePlaybackState()
        val owner = Any()
        playback.select(owner, "sample", true)
        assertTrue(OfflineCaptionDownloads.original(local, true, "sample", playback))
        assertFalse(OfflineCaptionDownloads.original(enabled, null, "sample", playback))
        assertFalse(OfflineCaptionDownloads.original(enabled, false, "sample", playback))
        assertFalse(OfflineCaptionDownloads.original(enabled, true, "other", playback))
        assertFalse(OfflineCaptionDownloads.original(ConfigSnapshot(emptyMap()), true, "sample", playback))
        playback.select(owner, "sample", false)
        assertFalse(OfflineCaptionDownloads.original(local, true, "sample", playback))
        playback.select(owner, "sample", true)
        playback.retire(owner)
        assertFalse(OfflineCaptionDownloads.original(local, true, "sample", playback))
    }

    @Test fun savedSourcePlaysBeforeNetworkAndSurvivesTemporaryFileRemoval() {
        val root = File(RuntimeEnvironment.getApplication().filesDir, "realtime_captions_cache").apply { mkdirs() }
        val file = File(root, "cla_realtime_sample")
        file.writeText(body)
        val location = file.toURI().toString()
        val source = CaptionTimelineSource { it == 7L }
        val offline = LocalOnlyRequest { false }
        val track = FeedCaptionLookAhead.Track("sample", location)
        assertTrue(OfflineCaptionDownloads.archive(track, offline, { true }) { source.loadCues(it, 7, offline) })
        assertTrue(file.delete())
        val fresh = CaptionTimelineSource { it == 9L }
        val cues = fresh.loadCues(location, 9, offline)
        val index = CaptionTimeline.Index(cues)
        assertNull(index.at(20))
        assertEquals("本地原文", index.at(990))
        assertNull(index.at(1800))
        assertEquals(CaptionPrefetch.trackFingerprint(location), CaptionPrefetch.identity("sample"))
        assertThrows(IllegalStateException::class.java) { fresh.loadCues(location, 8, offline) }
    }

    @Test fun unavailableAndReplacedTracksCannotReviveAStaleTimeline() {
        val track = FeedCaptionLookAhead.Track("sample", "https://cdn.tiktok.com/sample.vtt")
        val allow = LocalOnlyRequest { true }
        val deny = LocalOnlyRequest { false }
        assertFalse(OfflineCaptionDownloads.archive(track, deny, { true }) { error("not allowed") })
        assertFalse(OfflineCaptionDownloads.archive(track, allow, { true }) { emptyList() })
        var current = true
        assertFalse(OfflineCaptionDownloads.archive(track, allow, { current }) {
            current = false
            CaptionTimeline.parse(body)
        })
        assertEquals("", CaptionPrefetch.identity("sample"))
        CaptionPrefetch.noteRealtime("sample", 25)
        assertFalse(OfflineCaptionDownloads.archive(track, allow, { true }) { error("realtime wins") })
        assertEquals("live:25", CaptionPrefetch.identity("sample"))
        CaptionPrefetch.note("sample", null)
    }

    @Test fun disconnectedBackfillCanReadALocalFileAndNeverOpensTheRemoteEntry() {
        val root = File(RuntimeEnvironment.getApplication().filesDir, "realtime_captions_cache").apply { mkdirs() }
        val file = File(root, "cla_realtime_offline")
        file.writeText(body)
        val offline = LocalOnlyRequest { false }
        val localTrack = FeedCaptionLookAhead.Track("offline-local", file.toURI().toString())
        val remoteTrack = FeedCaptionLookAhead.Track("offline-remote", "https://cdn.tiktok.com/test.vtt")
        val queue = ArrayDeque<() -> Unit>()
        val loaded = mutableListOf<String>()
        val source = CaptionTimelineSource { it == 42L }
        try {
            OfflineCaptionDownloads.backfill(listOf(remoteTrack, localTrack), { true }, queue::addLast) {
                val track = it as FeedCaptionLookAhead.Track
                val saved = OfflineCaptionDownloads.archive(track, offline, { true }) { location ->
                    assertEquals(localTrack.url, location)
                    loaded.add(location)
                    source.loadCues(location, 42L, offline)
                }
                assertEquals(track == localTrack, saved)
            }
            while (queue.isNotEmpty()) queue.removeFirst().invoke()
            assertEquals(listOf(localTrack.url), loaded)
            assertEquals(CaptionPrefetch.trackFingerprint(localTrack.url),
                CaptionTimelineDiskCache.archivedTrack(localTrack.video))
            assertNull(CaptionTimelineDiskCache.archivedTrack(remoteTrack.video))
        } finally {
            CaptionPrefetch.note(localTrack.video, null)
            file.delete()
        }
    }

    @Test fun losingNetworkMidScanDoesNotStopTheLocalTailOrRestartAnOldRequest() {
        val root = File(RuntimeEnvironment.getApplication().filesDir, "realtime_captions_cache").apply { mkdirs() }
        val file = File(root, "cla_realtime_after_drop").apply { writeText(body) }
        val tail = FeedCaptionLookAhead.Track("allowed-tail", file.toURI().toString())
        val remote = FeedCaptionLookAhead.Track("denied-remote", "https://cdn.tiktok.com/test.vtt")
        val queue = ArrayDeque<() -> Unit>()
        val source = CaptionTimelineSource { it == 43L }
        var connected = true
        val request = LocalOnlyRequest { connected }
        var processed = 0
        try {
            OfflineCaptionDownloads.backfill(listOf(remote, remote, remote, remote, tail), { true }, queue::addLast) {
                val track = it as FeedCaptionLookAhead.Track
                processed++
                val saved = OfflineCaptionDownloads.archive(track, request, { true }) { location ->
                    assertEquals(tail.url, location)
                    source.loadCues(location, 43L, request)
                }
                assertEquals(track == tail, saved)
            }
            connected = false
            queue.removeFirst().invoke()
            while (queue.isNotEmpty()) queue.removeFirst().invoke()
            assertEquals(5, processed)
            connected = true
            assertFalse(request.permitsNetwork())
            assertEquals(CaptionPrefetch.trackFingerprint(tail.url), CaptionTimelineDiskCache.archivedTrack(tail.video))
            assertNull(CaptionTimelineDiskCache.archivedTrack(remote.video))
        } finally {
            CaptionPrefetch.note(tail.video, null)
            file.delete()
        }
    }

    @Test fun growingTrackKeepsEveryDownloadLinkUntilRealEviction() {
        val app = RuntimeEnvironment.getApplication()
        val longer = body + "\n\n00:00:03.000 --> 00:00:04.000\n新增片段\n"
        CaptionArchive(app, maxTracks = 3, maxBytes = 1_048_576L).use { archive ->
            archive.save("growing", body)
            assertTrue(archive.associate("video-1", "growing"))
            assertTrue(archive.associate("video-2", "growing"))
            archive.save("older", body)
            archive.save("growing", longer)
            assertEquals("growing", archive.archivedTrack("video-1"))
            assertEquals("growing", archive.archivedTrack("video-2"))
            archive.save("next", body)
            archive.save("last", body)
            assertNull(archive.read("older"))
        }
        CaptionArchive(app, maxTracks = 3, maxBytes = 1_048_576L).use { archive ->
            assertEquals(longer, archive.read("growing"))
            assertEquals("growing", archive.archivedTrack("video-1"))
            assertEquals("growing", archive.archivedTrack("video-2"))
            archive.save("growing", longer)
            archive.save("new", body)
            assertNull(archive.archivedTrack("video-1"))
            assertNull(archive.archivedTrack("video-2"))
        }
    }

    @Test fun boundedArchiveMigratesOldDataAndKeepsRecentRowsAfterReopening() {
        val app = RuntimeEnvironment.getApplication()
        val prefs = app.getSharedPreferences("toki_caption_timelines", Context.MODE_PRIVATE)
        prefs.edit().putString("_track_order", "a,b").putString("a", body).putString("b", body).commit()
        CaptionArchive(app, maxTracks = 2, maxBytes = 2L * 1_048_576).use { archive ->
            assertEquals(body, archive.read("a"))
            assertTrue(archive.associate("first", "a"))
            archive.save("a", body)
            archive.save("c", body)
            assertNull(archive.read("a"))
            assertNull(archive.archivedTrack("first"))
            assertEquals(body, archive.read("b"))
            val full = "x".repeat(1_048_576)
            archive.save("largeOne", full)
            archive.save("largeTwo", full)
            assertNull(archive.read("c"))
            assertEquals(full.length, archive.read("largeOne")?.length)
            assertEquals(full.length, archive.read("largeTwo")?.length)
            archive.save("largeOne", "界".repeat(500_000))
            assertEquals(full.length, archive.read("largeOne")?.length)
        }
        CaptionArchive(app, maxTracks = 8, maxBytes = 1_048_580L).use { reopened ->
            assertEquals(1_048_576, reopened.read("largeTwo")?.length)
            reopened.save("new", body)
            assertNull(reopened.read("largeOne"))
            assertNull(reopened.read("largeTwo"))
            assertNull(reopened.read("a"))
            assertEquals(body, reopened.read("new"))
        }
        assertEquals(body, prefs.getString("a", null))
    }

    @Test fun moreThanOneHundredDownloadsSurviveAnOfflineReplayWithoutTheSourceFiles() {
        val count = 160
        val pending = ArrayDeque<() -> Unit>()
        val completed = linkedSetOf<Int>()
        val root = File(RuntimeEnvironment.getApplication().filesDir, "realtime_captions_cache").apply { mkdirs() }
        val source = CaptionTimelineSource { it == 1L }
        val offline = LocalOnlyRequest { false }
        val urls = List(count) { File(root, "cla_realtime_batch" + it) }
        val padding = " ".repeat(16_000)
        OfflineCaptionDownloads.backfill(urls.indices.toList(), { true }, pending::addLast) {
            val index = it as Int
            val file = urls[index]
            file.writeText(body.replace("本地原文", "cue" + index) + padding)
            val location = file.toURI().toString()
            val track = FeedCaptionLookAhead.Track("batch" + index, location)
            assertTrue(OfflineCaptionDownloads.archive(track, offline, { true }) { source.loadCues(it, 1, offline) })
            assertTrue(file.delete())
            assertTrue(completed.add(index))
        }
        while (pending.isNotEmpty()) {
            assertTrue(pending.size <= OfflineCaptionDownloads.PARALLELISM)
            pending.removeFirst().invoke()
        }
        assertEquals(count, completed.size)
        assertEquals("", CaptionPrefetch.identity("batch0"))
        val fresh = CaptionTimelineSource { it == 2L }
        for ((index, file) in urls.withIndex()) {
            val location = file.toURI().toString()
            assertEquals(CaptionPrefetch.trackFingerprint(location), CaptionTimelineDiskCache.archivedTrack("batch" + index))
            val cues = fresh.loadCues(location, 2, offline)
            assertEquals("cue" + index, CaptionTimeline.Index(cues).at(990))
            assertNull(CaptionTimeline.Index(cues).at(1800))
        }
    }

    @Test fun missingDownloadUrlRestoresOnlyTheCurrentOfflineTrackWithoutAnyRequest() {
        val id = "sample"
        val identity = CaptionPrefetch.trackFingerprint("https://cdn.tiktok.com/file.vtt")
        CaptionTimelineDiskCache.save(identity, body)
        assertTrue(CaptionTimelineDiskCache.associate(id, identity))
        val owner = Any()
        val selected = OfflinePlaybackContext.state
        val translator = NativeSubtitleTranslator({ false }, { _, _ -> error("must not translate") },
            timelineEnabled = { selected.selectedOffline(it) })
        val work = object : java.util.concurrent.ThreadPoolExecutor(1, 1, 0,
            java.util.concurrent.TimeUnit.MILLISECONDS, java.util.concurrent.ArrayBlockingQueue<Runnable>(2)) {
            override fun execute(command: Runnable) { queue.add(command) }
        }
        val foreground = CaptionPrefetch(translator, work) { _, _, _ -> error("must not fetch") }
        fun finish() {
            work.queue.remove().run()
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        }
        try {
            selected.select(owner, id, false)
            foreground.update(id, "") { true }
            assertTrue(work.queue.isEmpty())
            selected.select(owner, id, true)
            foreground.update(id, "") { true }
            finish()
            assertEquals("本地原文", foreground.cueAt(id, 990))
            assertNull(foreground.cueAt(id, 1800))
            foreground.update(id, "") { true }
            assertTrue(work.queue.isEmpty())
            selected.select(owner, "other", true)
            assertNull(foreground.cueAt(id, 990))
            foreground.cancel()
            selected.select(owner, id, true)
            CaptionPrefetch.note(id, null)
            foreground.update(id, "") { true }
            CaptionPrefetch.noteRealtime(id, 42)
            finish()
            assertNull(foreground.cueAt(id, 990))
            assertEquals("live:42", CaptionPrefetch.identity(id))
        } finally { foreground.close(); translator.close() }
    }

    @Test fun cancelledBackfillCannotSubmitOrStartAnyMoreJobs() {
        var active = true
        val pending = ArrayDeque<() -> Unit>()
        var completed = 0
        OfflineCaptionDownloads.backfill((1..160).toList(), { active }, pending::addLast) {
            completed++
            if (completed == 61) active = false
        }
        while (pending.isNotEmpty()) pending.removeFirst().invoke()
        assertEquals(61, completed)
    }
}
