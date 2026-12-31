package io.github.meiyongai.toki.subtitle.hook

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35])
class OfflineCommentTranslationBatchTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val account = "a".repeat(64)
    private val target = "zh-hans"
    private val limits = OfflineCommentBudget.Quotas(20, 10, 4)
    private val archive = OfflineCommentArchive
    private val batch = OfflineCommentTranslationBatch
    private fun row(id: String, text: String = "original-$id") =
        OfflineCommentData.Row(id, "author", "handle", "uid", text, null, "", 0, 0L)
    private fun page(video: String, rows: List<OfflineCommentData.Row>) =
        OfflineCommentData.Snapshot(account, video, 10L, rows, rows.size.toLong(), false, false, null)
    private fun translated(row: OfflineCommentData.Row) = row.copy(language = target, translation = "ok-" + row.source)
    private fun pending(video: String) = archive.translationBatch(app, account, video, target, limits)!!.rows

    @Test fun duplicatesAreLocalToOneTurnAndRestoredTextIsReused() {
        val calls = mutableListOf<String>()
        val rows = listOf(row("1", "same"), row("2", "same"), translated(row("3")), row("4", "original-3"))
        repeat(2) {
            batch.run(rows, target, { true }, { calls.add(it); "ok-$it" }, { saved ->
                assertEquals(rows.map(::translated), saved)
            })
        }
        assertEquals(listOf("same", "same"), calls)
    }
    @Test fun boundedSelectionExcludesTruncatedAndOutOfQuotaRows() {
        val video = "bounded"
        archive.save(app, page(video, listOf(row("cut").copy(sourceTruncated = true)) + (1..10).map { row("$it") }), 0L)
        assertEquals((1..8).map { it.toString() }, pending(video).map { it.id })
        val small = archive.translationBatch(app, account, video, target, limits.copy(comments = 2))!!
        assertEquals("1", small.rows.single().id)
        assertTrue(archive.commitTranslations(app, account, video, pending(video).map(::translated)) { true })
        assertEquals(listOf("9", "10"), pending(video).map { it.id })
        assertTrue(archive.commitTranslations(app, account, video, pending(video).map(::translated)) { true })
        assertTrue(pending(video).single().sourceTruncated)
        assertFalse(archive.translationsReady(app, account, video, target, quotas = limits))
        assertEquals(8, archive.translationBatch(app, account, video, "en", limits)!!.rows.size)
    }
    @Test fun latestOverlapsAreUpdatedWithoutReplacingEditsOrRecreatingClearedPages() {
        val video = "overlap"
        val first = row("one")
        val reply = row("two").copy(parentId = first.id, depth = 1)
        archive.save(app, page(video, listOf(first, reply)), 0L)
        val results = pending(video).map(::translated)
        archive.save(app, page(video, listOf(reply)), 2L, first.id)
        archive.save(app, page(video, listOf(first.copy(source = "edited"), row("three"))), 0L)
        assertFalse(archive.commitTranslations(app, account, video, results) { true })
        val top = archive.page(app, account, video, 0L)!!.rows.associateBy { it.id }
        assertNull(top.getValue("one").translation)
        assertEquals("edited", top.getValue("one").source)
        assertTrue("three" in top)
        assertEquals("ok-original-two", top.getValue("two").translation)
        assertEquals("ok-original-two", archive.page(app, account, video, 2L, first.id)!!.rows.single().translation)
        archive.clearAccountAfterManualClear(app, account)
        assertFalse(archive.commitTranslations(app, account, video, results) { true })
        assertNull(archive.page(app, account, video, 0L))
    }
    @Test fun cancelledTurnAndRevocationBeforeWriteHaveNoEffect() {
        val video = "cancel"
        val rows = listOf(row("1"), row("2"))
        archive.save(app, page(video, rows), 0L)
        var valid = true
        batch.run(rows, target, { valid }, { valid = false; "ok" }, { fail("committed stale batch") })
        var checks = 0
        assertFalse(archive.commitTranslations(app, account, video, rows.map(::translated)) { ++checks == 1 })
        assertEquals(rows, pending(video))
        assertFalse(archive.commitTranslations(app, "b".repeat(64), video, rows.map(::translated)) { true })
        assertNull(archive.page(app, "b".repeat(64), video, 0L))
    }
    @Test fun failureCommitsEarlierSuccessAndDoesNotSignalCompletion() {
        val video = "failed"
        val rows = listOf(row("1"), row("2"), row("3"))
        archive.save(app, page(video, rows), 0L)
        try {
            batch.run(rows, target, { true }, { if (it == "original-2") throw java.io.IOException() else "ok" },
                { assertTrue(archive.commitTranslations(app, account, video, it) { true }) })
            fail("original exception lost")
        } catch (_: java.io.IOException) { }
        assertEquals(listOf("2", "3"), pending(video).map { it.id })
    }
    @Test fun slowResponseYieldsBeforeNextRequestAndNoMonitorIsHeldForNetwork() {
        var now = 0L
        var calls = 0
        batch.run(listOf(row("1"), row("2")), target, { true }, {
            assertFalse(Thread.holdsLock(archive))
            now += 1_500_000_000L
            calls++
            "ok"
        }, { assertEquals("1", it.single().id) }, { now })
        assertEquals(1, calls)
    }
    @Test fun unchangedPageIsNotRewrittenAndTruncatedDuplicateIsNotFilled() {
        val video = "same"
        val r = row("one")
        archive.save(app, page(video, listOf(r)), 0L)
        archive.save(app, page(video, listOf(r.copy(sourceTruncated = true))), 1L)
        var events = 0
        archive.observe { _, v -> if (v == video) events++ }.use {
            repeat(2) { assertTrue(archive.commitTranslations(app, account, video, listOf(translated(r))) { true }) }
        }
        assertEquals(1, events)
        assertNull(archive.page(app, account, video, 1L)!!.rows.single().translation)
    }

    /** Optional disk benchmark. Same codec, fixtures and durability checks on both paths.
     * Measures the translation archive stage only, never a live download. */
    @Test fun compareSingleAndGroupedCommitsWithSixtyAndNinetySixVideos() {
        if (System.getenv("TOKI_ARCHIVE_BENCH") != "1") return
        for (size in listOf(60, 96)) {
            val names = (0 until size).map { "bench-$size-$it" }
            for (video in names) repeat(3) { index ->
                val rows = (0..3).map { row("$index-$it") }
                archive.save(app, page(video, rows), index.toLong(), verifiedReplyTotals = true)
            }
            for (grouped in if (size == 60) listOf(false, true) else listOf(true, false)) {
                val language = if (grouped) target else "en"
                var turns = 0
                var written = 0
                val start = System.nanoTime()
                for (video in names) {
                    while (true) {
                        val selected = if (grouped) archive.translationBatch(app, account, video, language, limits)!!.rows
                            else listOfNotNull(archive.nextTranslation(app, account, video, language, quotas = limits)?.row)
                        if (selected.isEmpty()) break
                        assertTrue(++turns <= size * 12)
                        val results = selected.map { translated(it).copy(language = language) }
                        assertTrue(archive.commitTranslations(app, account, video, results) { true })
                        written += results.size
                    }
                }
                val ms = (System.nanoTime() - start) / 1_000_000L
                assertEquals(size * 12, written)
                assertEquals(size * (if (grouped) 2 else 12), turns)
                for (video in names) repeat(3) { cursor ->
                    val saved = archive.page(app, account, video, cursor.toLong())!!.rows
                    assertEquals(4, saved.size)
                    assertTrue(saved.all { it.translation == "ok-" + it.source && it.language == language })
                }
                println("ARCHIVE_BENCH videos=$size pages=3 grouped=$grouped turns=$turns rows=$written ms=$ms")
            }
        }
    }

    @Test fun permanentFailureDoesNotHideLaterOriginalsOrMarkItselfComplete() {
        val video = "deferred"
        archive.save(app, page(video, (0..11).map { row("$it") }), 0)
        fun pick(failures: Int) = archive.translationBatch(app,account,video,target,limits,failures)!!.rows
        val failed = pick(0).first()
        val firstRetry = pick(1)
        assertEquals(8, firstRetry.size)
        assertFalse(firstRetry.any { it.id == failed.id })
        assertTrue(archive.commitTranslations(app,account,video,firstRetry.map(::translated)) { true })
        assertEquals(failed.id, pick(0).first().id)
        assertTrue(archive.commitTranslations(app,account,video,pick(1).map(::translated)) { true })
        assertEquals(listOf(failed.id), pick(Int.MAX_VALUE).map { it.id })
        assertFalse(archive.translationsReady(app,account,video,target,quotas=limits))
        assertTrue(archive.commitTranslations(app,account,video,listOf(translated(failed))) { true })
        assertTrue(pick(1).isEmpty())
        assertTrue(archive.translationsReady(app,account,video,target,quotas=limits))
    }

    @Test fun rotationSkipsOnlyPendingRowsAndNeverLosesTruncatedOrOtherLanguages() {
        val cut = row("cut").copy(sourceTruncated=true)
        val input = listOf(cut,translated(row("done")),row("blank","  "),row("1"),row("2"),row("3"))
        fun pick(n: Int) = batch.pending(input,target,8,n).map { it.id }
        assertEquals(listOf("1","2","3"),pick(-1))
        assertEquals(listOf("2","3"),pick(1))
        assertEquals(listOf("3"),pick(2))
        assertEquals(pick(0),pick(3))
        assertEquals(pick(1),pick(Int.MAX_VALUE))
        assertEquals("done",batch.pending(input,"en",8,0).first().id)
        assertEquals(listOf(cut),batch.pending(listOf(cut),target,8,8))
    }

    @Test fun successfulTurnsKeepFailedPrefixBehindThemAcrossReopen() {
        val quota = OfflineCommentBudget.Quotas(40, 10, 4)
        for (slow in listOf(false, true)) {
            val video = "prefix-$slow"
            val preferences = app.getSharedPreferences(video, android.content.Context.MODE_PRIVATE)
            val rows = (0..27).map { row("$it") }
            archive.save(app, page(video, rows), 0L)
            val blocked = rows.take(4).map { it.source }
            val key = CommentSnapshotStore.key(account, video)
            assertTrue(OfflineCommentJobStore(preferences).put(key, org.json.JSONObject()
                .put("account", account).put("video", video).put("epoch", 0L)
                .put("target", target).put("sourceRevision", 1L)))
            var failures = 0
            var saved = 0
            var now = 0L
            repeat(if (slow) 28 else 7) {
                val store = OfflineCommentJobStore(preferences)
                val job = store.get(key)!!
                val selected = archive.translationBatch(app, account, video, target, quota, job.optInt("translationOffset"))!!
                try {
                    batch.run(selected.rows, target, { true }, { source ->
                        if (source in blocked) throw java.io.IOException("unavailable")
                        if (slow) now += 2_000_000_000L
                        "ok-$source"
                    }, { results ->
                        assertTrue(archive.commitTranslations(app, account, video, results) { true })
                        assertTrue(store.translationProgress(key, job))
                        saved += results.size
                    }, clock = { now })
                } catch (error: java.io.IOException) {
                    failures++
                    assertTrue(store.translationFailed(key, job, "unavailable", now))
                }
            }
            assertEquals(4, failures)
            assertEquals(24, saved)
            val job = OfflineCommentJobStore(preferences).get(key)!!
            assertEquals(0, job.getInt("translationAttempts"))
            assertEquals(0L, job.getLong("translationRetryAt"))
            assertEquals(4, job.getInt("translationOffset"))
            val remaining = archive.translationBatch(app, account, video, target, quota, job.optInt("translationOffset"))!!
            assertEquals(blocked, remaining.rows.map { it.source })
            assertFalse(archive.translationsReady(app, account, video, target, quotas = quota))
        }
    }
}
