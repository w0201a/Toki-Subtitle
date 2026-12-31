package io.github.meiyongai.toki.subtitle.hook

import android.content.Context
import io.github.meiyongai.toki.subtitle.hook.OfflineCommentDownloadProgress.Coverage
import io.github.meiyongai.toki.subtitle.ui.screen.cacheStatus
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35])
class OfflineCommentJobStoreTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private fun prefs() = context.getSharedPreferences("jobs-test", Context.MODE_PRIVATE)
    private fun row(account: String = "a", video: String = "video") = JSONObject()
        .put("account", account).put("video", video).put("epoch", 0L).put("cursor", 0L).put("roots", JSONArray())
        .put("sourceRevision", 1L).put("firstPage", true).put("sourceReady", false).put("translationReady", false)
    private class CountingPreferences(val backing: SharedPreferences) : SharedPreferences by backing {
        var commits = 0
        var fail = false
        override fun edit(): SharedPreferences.Editor {
            val delegate = backing.edit()
            return object : SharedPreferences.Editor by delegate {
                // Keep chained putString(...).commit() on this counting editor.
                override fun putString(key: String?, value: String?): SharedPreferences.Editor {
                    delegate.putString(key, value)
                    return this
                }
                override fun commit(): Boolean {
                    commits++
                    return !fail && delegate.commit()
                }
            }
        }
    }

    @Test fun unchangedLibraryScanSkipsAllSecondPassCommitsAndHonorsClear() {
        val counted = CountingPreferences(prefs())
        val store = OfflineCommentJobStore(counted)
        repeat(2) { round ->
            repeat(65) { i ->
                val video = "scan-$i"
                assertTrue(store.register(video, row(video = video)) { it.put("firstPage", true) })
                val saved = JSONObject(checkNotNull(counted.backing.getString(video, null)))
                assertEquals(video, saved.getString("video"))
                assertTrue(saved.getBoolean("firstPage"))
            }
            assertEquals("round $round", 65, counted.commits)
        }
        assertTrue(store.register("scan-0", row(video = "scan-0")) { it.put("firstPage", false) })
        assertEquals(66, counted.commits)
        assertFalse(store.get("scan-0")!!.getBoolean("firstPage"))
        assertTrue(counted.backing.edit().putLong("epoch:a", 1L).commit())
        assertFalse(store.register("scan-0", row(video = "scan-0")) { fail("expired registration") })
        assertEquals(66, counted.commits)
    }

    @Test fun progressLineUsesRealCountsOnlyAndNeverClaimsUnverifiedCompletion() {
        val report = android.os.Bundle().apply {
            putInt("videos", 65)
            putInt("ready", 32)
            putInt("sourcesReady", 57)
            putBoolean("network", true)
        }
        val ui = OfflineCommentProgressUi
        assertFalse(ui.message(context, report, true, false).contains("65"))
        report.putBoolean("verified", true)
        assertTrue(ui.message(context, report, true, false).contains("32"))
        assertTrue(ui.message(context, report, true, false).contains("65"))
        assertTrue(ui.message(context, report, true, false).contains("57"))
        assertNotEquals(ui.message(context, report, true, false), ui.message(context, report, false, true))
        report.putBoolean("readFailed", true)
        assertFalse(ui.message(context, report, false, false).contains("65"))
    }

    @Test fun sheetInsertionStaysInItsOwnVerticalSection() {
        val root = android.widget.FrameLayout(context)
        val column = android.widget.LinearLayout(context).apply { orientation = android.widget.LinearLayout.VERTICAL }
        val row = android.widget.LinearLayout(context)
        val title = android.widget.TextView(context)
        root.addView(column)
        column.addView(row)
        row.addView(title)
        assertEquals(column to row, OfflineCommentProgressUi.parent(title, root))
        assertNull(OfflineCommentProgressUi.parent(title, android.widget.FrameLayout(context)))
        assertNull(OfflineCommentProgressUi.parent(title, row))
        assertEquals(1, column.childCount)
    }

    @Test fun reconnectAndRetargetCommitOnceForSixtyFiveVideosAndSkipNoOps() {
        val prefs = CountingPreferences(prefs())
        val store = OfflineCommentJobStore(prefs)
        val seed = prefs.backing.edit()
        repeat(65) { i ->
            seed.putString("job-$i", row(video = "video-$i").put("target", "fr")
                .put("cursor", 123L).put("sourceRevision", 7L).put("translationReady", true)
                .put("sourceRetryAt", 10L).put("translationRetryAt", 20L).put("mediaRetryAt", 30L).toString())
        }
        seed.putString("foreign", row("b").put("target", "fr").put("mediaRetryAt", 30L).toString())
        seed.putString("expired", row().put("epoch", 3L).put("target", "fr").put("sourceRetryAt", 10L).toString())
        seed.putString("unchanged", row().put("target", "ja").put("translationReady", true).toString())
        assertTrue(seed.commit())
        store.updateTarget("a", "ja")
        store.updateTarget("a", "ja")
        assertEquals(1, prefs.commits)
        repeat(65) { i ->
            val job = store.get("job-$i")!!
            assertEquals("ja", job.getString("target"))
            assertFalse(job.getBoolean("translationReady"))
            assertEquals(0L, job.getLong("translationRetryAt"))
            assertEquals(30L, job.getLong("mediaRetryAt"))
            assertEquals(123L, job.getLong("cursor"))
            assertEquals(7L, job.getLong("sourceRevision"))
        }
        store.retry("a")
        store.retry("a")
        assertEquals(2, prefs.commits)
        repeat(65) { i ->
            val job = store.get("job-$i")!!
            assertEquals(0L, job.getLong("sourceRetryAt"))
            assertEquals(0L, job.getLong("mediaRetryAt"))
        }
        assertEquals(10L, store.get("expired")!!.getLong("sourceRetryAt"))
        assertEquals("fr", store.get("expired")!!.getString("target"))
        assertEquals(30L, store.get("foreign")!!.getLong("mediaRetryAt"))
        assertEquals("fr", store.get("foreign")!!.getString("target"))
        assertTrue(store.get("unchanged")!!.getBoolean("translationReady"))
    }

    @Test fun failedBulkWriteIsReportedAndClearedJobsCannotBeReactivated() {
        val prefs = CountingPreferences(prefs())
        val store = OfflineCommentJobStore(prefs)
        store.put("old", row().put("sourceRetryAt", 100L))
        store.put("other", row("b"))
        prefs.fail = true
        assertThrows(IllegalStateException::class.java) { store.updateTarget("a", "en") }
        assertThrows(IllegalStateException::class.java) { store.retry("a") }
        prefs.fail = false
        assertTrue(prefs.backing.edit().putLong("epoch:a", 1L).commit())
        store.put("current", row().put("epoch", 1L))
        store.updateTarget("a", "en")
        assertFalse(store.get("old")!!.has("target"))
        store.removeExpired("a")
        assertNull(store.get("old"))
        assertEquals("en", store.get("current")!!.getString("target"))
        assertNotNull(store.get("other"))
    }

    @Test fun lastAndSinglePagesNotifyBothIdleQueuesAfterCommit() {
        val store = OfflineCommentJobStore(prefs())
        val lanes = listOf(OfflineCommentWorkPlan.Lane.TRANSLATION, OfflineCommentWorkPlan.Lane.MEDIA)
        for (hadPage in listOf(false, true)) {
            val job = row().put("firstPage", hadPage).put("rootPhase", true)
                .put("translationReady", hadPage).put("mediaReady", hadPage)
            assertTrue(store.put("last", job))
            for (lane in lanes) assertNull(OfflineCommentWorkPlan.nextDelay(store.plans("a", lane), lane, 0L))
            var wakes = 0
            assertTrue(store.commitPage("last", job, covered = true, quota = false) {
                wakes++
                assertFalse(Thread.holdsLock(store))
                val source = OfflineCommentWorkPlan.Lane.SOURCE
                assertNull(OfflineCommentWorkPlan.nextDelay(store.plans("a", source), source, 0L))
                for (lane in lanes) assertEquals("last", OfflineCommentWorkPlan.batch(store.plans("a", lane), lane, 0L).single().key)
            })
            assertEquals(1, wakes)
            assertFalse(store.commitPage("last", job, true, false) { fail("stale revision notified") })
            assertTrue(store.finishTranslation("last", 0L, 2L, ""))
            assertTrue(store.finishMedia("last", 0L, 2L))
            assertEquals("complete", store.get("last")!!.getString("state"))
        }
    }

    @Test fun savedPageRespectsDelayedTranslationAndRejectsClearedAccount() {
        val store = OfflineCommentJobStore(prefs())
        val job = row().put("translationRetryAt", 5_000L)
        store.put("quota", job)
        assertTrue(store.commitPage("quota", job, false, true) {})
        val lane = OfflineCommentWorkPlan.Lane.TRANSLATION
        val plans = store.plans("a", lane)
        assertTrue(OfflineCommentWorkPlan.batch(plans, lane, 100L).isEmpty())
        assertEquals(4_900L, OfflineCommentWorkPlan.nextDelay(plans, lane, 100L))
        assertTrue(store.get("quota")!!.getBoolean("limited"))
        val current = store.get("quota")!!
        prefs().edit().putLong("epoch:a", 1L).commit()
        assertFalse(store.commitPage("quota", current, true, false) { fail("cleared job notified") })
    }

    @Test fun sourceAndTranslationUpdatesMergeWithoutResettingEachOtherOrTheCursor() {
        val store = OfflineCommentJobStore(prefs()); store.put("key", row())
        store.change("key", 0L) { it.put("cursor", 20L).put("sourceRevision", 2L) }
        store.change("key", 0L) { it.put("translationAttempts", 2) }
        store.register("key", row()) { it.put("firstPage", true) }
        assertEquals(20L, store.get("key")!!.getLong("cursor")); assertEquals(2, store.get("key")!!.getInt("translationAttempts"))
        assertEquals(20L, OfflineCommentJobStore(prefs()).get("key")!!.getLong("cursor"))
    }
    @Test fun translationCannotCompleteARevisionWithNewOriginalPages() {
        val store = OfflineCommentJobStore(prefs()); store.put("key", row().put("sourceReady", true))
        store.change("key", 0L) { it.put("sourceRevision", 2L).put("translationReady", false) }
        assertFalse(store.finishTranslation("key", 0L, 1L, "")); assertFalse(store.get("key")!!.getBoolean("translationReady"))
        assertTrue(store.finishTranslation("key", 0L, 2L, "")); assertEquals("complete", store.get("key")!!.getString("state"))
    }
    @Test fun translatedFirstPageIsStillPendingUntilAllOriginalsAndRepliesAreReady() {
        val store = OfflineCommentJobStore(prefs()); store.put("key", row())
        assertTrue(store.finishTranslation("key", 0L, 1L, ""))
        assertEquals("pending", store.get("key")!!.getString("state"))
        assertTrue(store.get("key")!!.getBoolean("translationReady")); assertFalse(store.get("key")!!.getBoolean("sourceReady"))
    }
    @Test fun epochChangeRejectsStaleSourceTranslationAndRegistrationWritersWithoutClearingAnything() {
        val store = OfflineCommentJobStore(prefs()); store.put("key", row())
        prefs().edit().putLong("epoch:a", 1L).commit()
        assertFalse(store.change("key", 0L) { it.put("cursor", 999L) })
        assertFalse(store.finishTranslation("key", 0L, 1L, ""))
        assertFalse(store.register("key", row().put("epoch", 1L)) { it.put("cursor", 888L) })
        assertEquals(0L, store.get("key")!!.getLong("cursor"))
    }
    @Test fun retryAndEnumerationAreAccountIsolatedAndKeepCompletedData() {
        val store = OfflineCommentJobStore(prefs())
        store.put("one", row().put("sourceRetryAt", 999L).put("cursor", 20L))
        store.put("other", row("b").put("sourceRetryAt", 999L))
        store.retry("a")
        assertEquals(0L, store.get("one")!!.getLong("sourceRetryAt")); assertEquals(20L, store.get("one")!!.getLong("cursor"))
        assertEquals(999L, store.get("other")!!.getLong("sourceRetryAt")); assertEquals(listOf("one"), store.rows("a").map { it.first })
    }
    @Test fun legacyMigrationCannotResetAnAdvancedRevisionAndAdmitAStaleCompletion() {
        val store = OfflineCommentJobStore(prefs()); store.put("key", row().put("sourceReady", true))
        store.change("key", 0L) { it.put("sourceRevision", 3L) }
        assertTrue(store.register("key", row()) { it.put("schema", 2).put("sourceRevision", 1L) })
        assertEquals(3L, store.get("key")!!.getLong("sourceRevision"))
        assertFalse(store.finishTranslation("key", 0L, 1L, ""))
        assertTrue(store.finishTranslation("key", 0L, 3L, ""))
    }

    @Test fun completionRequiresMediaAndStaleMediaCannotFinishANewSourceRevision() {
        val store = OfflineCommentJobStore(prefs())
        store.put("rich", row().put("sourceReady", true).put("mediaReady", false))
        assertTrue(store.finishTranslation("rich", 0L, 1L, ""))
        assertEquals("pending", store.get("rich")!!.getString("state"))
        store.change("rich", 0L) { it.put("sourceRevision", 2L) }
        assertFalse(store.finishMedia("rich", 0L, 1L))
        assertFalse(store.get("rich")!!.getBoolean("mediaReady"))
        assertTrue(store.finishMedia("rich", 0L, 2L))
        assertEquals("complete", store.get("rich")!!.getString("state"))
        assertTrue(store.get("rich")!!.getBoolean("translationReady"))
    }
    @Test fun mediaLaneHasItsOwnRetryClockAndDoesNotWaitForTranslation() {
        val store = OfflineCommentJobStore(prefs())
        store.put("media", row().put("mediaReady", false).put("translationRetryAt", 9000L).put("mediaRetryAt", 0L))
        assertEquals(listOf("media"), OfflineCommentWorkPlan.batch(store.plans("a", OfflineCommentWorkPlan.Lane.MEDIA),
            OfflineCommentWorkPlan.Lane.MEDIA, 1L).map { it.key })
        assertTrue(OfflineCommentWorkPlan.batch(store.plans("a", OfflineCommentWorkPlan.Lane.TRANSLATION),
            OfflineCommentWorkPlan.Lane.TRANSLATION, 1L).isEmpty())
        assertTrue(store.finishMedia("media", 0L, 1L))
        assertEquals("pending", store.get("media")!!.getString("state"))
        assertFalse(store.get("media")!!.getBoolean("translationReady"))
    }
    @Test fun oldTwentyRowCompleteJobIsReopenedWithoutDroppingAccountOrExistingArchives() {
        val row = JSONObject().put("account", "a".repeat(64)).put("video", "saved-video")
            .put("schema", 3).put("cacheLimit", 200).put("firstPage", true).put("sourceReady", true)
            .put("translationReady", true).put("mediaReady", true).put("sourceRevision", 8)
            .put("state", "complete").put("epoch", 3)
        assertTrue(OfflineCommentJobStore.repairSource(row, 200, true))
        assertEquals(7, row.getInt("schema")); assertEquals(9L, row.getLong("sourceRevision"))
        assertTrue(row.getBoolean("firstPage")); assertTrue(row.getBoolean("refreshSource"))
        assertFalse(row.getBoolean("sourceReady")); assertFalse(row.getBoolean("translationReady")); assertFalse(row.getBoolean("mediaReady"))
        assertEquals("saved-video", row.getString("video")); assertEquals(3L, row.getLong("epoch"))
        assertFalse(OfflineCommentJobStore.repairSource(row, 200, true))
    }

    @Test fun replyLimitChangeReopensSourceButKeepsItsAccountAndEpoch() {
        val row = JSONObject().put("account", "a".repeat(64)).put("video", "quota-change").put("epoch", 7)
        assertTrue(OfflineCommentJobStore.repairSource(row, 200, true, OfflineCommentBudget.Quotas(200, 1000, 50)))
        assertFalse(OfflineCommentJobStore.repairSource(row, 200, true, OfflineCommentBudget.Quotas(200, 1000, 50)))
        assertTrue(OfflineCommentJobStore.repairSource(row, 200, true, OfflineCommentBudget.Quotas(200, 200, 10)))
        assertEquals(200, row.getInt("replyLimit")); assertEquals(10, row.getInt("threadLimit")); assertEquals(7, row.getInt("epoch"))
    }

    private fun comment(id: String, parent: String = "") =
        OfflineCommentData.Row(id, "a", "h", "u", "text", null, "", if (parent.isBlank()) 0 else 1, 0L, parentId = parent)

    @Test fun overlappingRepliesStopOnlyTheStalledThreadAndSurviveAReopen() {
        val store = OfflineCommentJobStore(prefs())
        val limits = OfflineCommentBudget.Quotas(2, 10, 5)
        val job = row()
        OfflineCommentJobStore.repairSource(job, 2, true, limits)
        val rows = listOf(comment("a"), comment("b"))
        job.getJSONArray("roots").put(JSONObject().put("id", "a").put("cursor", 0L))
        for (next in listOf(1L, 2L)) {
            OfflineCommentDownloadProgress.advanceReply(job, next, rows, rows, limits)
            assertEquals(next, job.getJSONArray("roots").getJSONObject(0).getLong("cursor"))
            assertFalse(job.optBoolean("sourceIncomplete"))
        }
        job.getJSONArray("roots").put(JSONObject().put("id", "b").put("cursor", 4L))
        OfflineCommentDownloadProgress.advanceReply(job, 3L, rows, rows + comment("child", "b"), limits)
        assertTrue(store.put("threads", job))
        val reopened = OfflineCommentJobStore(prefs()).get("threads")!!
        assertEquals(1, reopened.getJSONArray("roots").length())
        assertEquals("b", reopened.getJSONArray("roots").getJSONObject(0).getString("id"))
        assertTrue(reopened.getBoolean("sourceIncomplete"))
        assertEquals(setOf("a", "b"), OfflineCommentDownloadProgress.knownReplies(reopened))
        OfflineCommentDownloadProgress.advanceReply(reopened, null, rows, rows, limits)
        assertEquals(setOf("a"), OfflineCommentDownloadProgress.knownReplies(reopened))
        assertTrue(OfflineCommentJobStore.repairSource(reopened, 2, true, limits.copy(perThread = 6)))
        assertTrue(OfflineCommentDownloadProgress.knownReplies(reopened).isEmpty())
        assertFalse(reopened.getBoolean("sourceIncomplete"))
    }

    @Test fun newReplyResetsTheCounterAndQuotaDoesNotCountAsAStall() {
        val job = row().put("nextReply", true)
        val limits = OfflineCommentBudget.Quotas(2, 10, 2)
        val rows = listOf(comment("a"), comment("b"))
        job.getJSONArray("roots").put(JSONObject().put("id", "a").put("noGrowth", 2))
            .put(JSONObject().put("id", "b").put("cursor", 8L))
        val grew = rows + comment("first", "a")
        OfflineCommentDownloadProgress.advanceReply(job, 4L, rows, grew, limits)
        val queue = job.getJSONArray("roots")
        assertEquals("b", queue.getJSONObject(0).getString("id"))
        assertEquals(0, queue.getJSONObject(1).getInt("noGrowth"))
        assertFalse(job.getBoolean("nextReply"))
        OfflineCommentDownloadProgress.advanceReply(job, null, grew, grew, limits)
        OfflineCommentDownloadProgress.advanceReply(job, 5L, grew, grew + comment("second", "a"), limits)
        assertTrue(OfflineCommentDownloadProgress.knownReplies(job).isEmpty())
        assertFalse(job.optBoolean("sourceIncomplete"))
    }

    @Test fun reopenedJobRejectsOldReplyQueueAndSourceCompletion() {
        val store = OfflineCommentJobStore(prefs())
        val old = row()
        store.put("reopened", old)
        store.change("reopened", 0L) { OfflineCommentJobStore.repairSource(it, 100, true) }
        assertFalse(store.changeSource("reopened", old) { it.put("cursor", 33L) })
        assertFalse(store.finishSource("reopened", old, covered = true, quota = false))
        val current = store.get("reopened")!!
        assertEquals(0L, current.getLong("cursor"))
        assertFalse(current.getBoolean("sourceReady"))
    }

    @Test fun sourceFinishingLastResolvesPendingAndPreservesAnyStall() {
        val store = OfflineCommentJobStore(prefs())
        fun checkState(covered: Boolean, quota: Boolean, stall: Boolean, expected: String) {
            val job = row().put("sourceIncomplete", stall).put("mediaReady", true)
            store.put("last", job)
            assertTrue(store.finishTranslation("last", 0L, 1L, ""))
            assertTrue(store.finishSource("last", job, covered, quota))
            assertEquals(expected, store.get("last")!!.getString("state"))
        }
        checkState(covered = true, quota = false, stall = false, expected = "complete")
        checkState(covered = false, quota = true, stall = false, expected = "complete")
        checkState(covered = false, quota = false, stall = false, expected = "partial")
        checkState(covered = true, quota = true, stall = true, expected = "partial")
    }

    @Test fun fullyTranslatedPartialServerCoverageNeverBecomesACompleteArchive() {
        val prefs = org.robolectric.RuntimeEnvironment.getApplication().getSharedPreferences("partial-source", android.content.Context.MODE_PRIVATE)
        val store = OfflineCommentJobStore(prefs)
        store.put("partial", org.json.JSONObject().put("account", "a".repeat(64)).put("video", "partial").put("epoch", 0L)
            .put("sourceRevision", 1L).put("sourceReady", true).put("sourceIncomplete", true).put("mediaReady", true))
        assertTrue(store.finishTranslation("partial", 0L, 1L, ""))
        assertEquals("partial", store.get("partial")!!.getString("state"))
        assertTrue(store.finishMedia("partial", 0L, 1L))
        assertEquals("partial", store.get("partial")!!.getString("state"))
    }


    private fun prepared() = row().put("sourceReady", true).put("translationReady", true)
        .put("mediaReady", true).put("sourceIncomplete", true).put("state", "partial")

    @Test fun replyLimitsAreIndependentOfTopQuotaAndCannotMaskMissingRepliesOrStalls() {
        val root = comment("a").copy(replyCount = 5, mediaKnown = true)
        val rows = listOf(root, comment("b","a").copy(mediaKnown = true), comment("c","a").copy(mediaKnown = true))
        val snapshot = OfflineCommentData.Snapshot("a", "video", 1, rows, 1, false, false)
        val window = OfflineCommentArchive.Window(snapshot, 0, null, hasFirstPage = true)
        fun assess(q: OfflineCommentBudget.Quotas, job: JSONObject = prepared(), data: OfflineCommentArchive.Window = window) =
            OfflineCommentDownloadProgress.assess(data, q, job)
        val q = OfflineCommentBudget.Quotas(200, 1000, 2)
        assertEquals(Coverage.LIMITED, assess(q))
        assertEquals(Coverage.LIMITED, assess(q.copy(replies = 2, perThread = 9)))
        assertEquals(Coverage.LIMITED, assess(q.copy(replies = 0), data = window.copy(snapshot = snapshot.copy(rows = listOf(root)))))
        assertEquals(Coverage.SHORT_REPLIES, assess(q.copy(perThread = 3, comments = 1)))
        assertEquals(Coverage.SHORT_MAIN, assess(q, data = window.copy(snapshot = snapshot.copy(total = 2))))
        assertEquals(Coverage.STALLED, assess(q, prepared().put("sourceNoGrowth", 3)))
        assertEquals(Coverage.STALLED, assess(q, prepared().put("stalledReplies", JSONObject().put("a", true))))
        assertEquals(Coverage.UNVERIFIED, assess(q, data = window.copy(hasFirstPage = false)))
        assertEquals(Coverage.FULL, assess(q, data = window.copy(snapshot = snapshot.copy(rows = listOf(root.copy(replyCount = 0))))))
    }

    @Test fun unchangedQuotasCorrectOldPartialLocallyAndReopenOnlyMissingWork() {
        val job = prepared()
        fun audit(gap: Boolean = false, media: Boolean = false, revision: Long = 1L) =
            OfflineCommentJobStore.reconcile(job, revision, true, gap, Coverage.LIMITED, media)
        audit()
        assertEquals("complete", job.getString("state"))
        assertTrue(job.getBoolean("limited"))
        assertEquals(1L, job.getLong("sourceRevision"))
        audit(media = true)
        assertTrue(job.getBoolean("sourceReady"))
        assertTrue(job.getBoolean("translationReady"))
        assertFalse(job.getBoolean("mediaReady"))
        assertEquals(2L, job.getLong("sourceRevision"))
        audit(gap = true)
        assertTrue(job.getBoolean("sourceReady"))
        audit(gap = true, revision = 2)
        assertFalse(job.getBoolean("sourceReady"))
        assertTrue(job.getBoolean("firstPage"))
        assertEquals(3L, job.getLong("sourceRevision"))
        assertEquals("pending", job.getString("state"))
    }

    @Test fun productionProgressSeparatesTerminalPartialAndThreeOverlappingQueues() {
        val limited = prepared()
        OfflineCommentJobStore.reconcile(limited, 1, true, false, Coverage.LIMITED, false)
        val partial = prepared().put("coverage", "SHORT_MAIN")
        val pending = row().put("mediaReady", false).put("sourceRetryAt", 999L)
        val report = android.os.Bundle().apply {
            putString("storage", "legacy-v1"); putBoolean("verified", true); putBoolean("cacheEnabled", true)
        }
        OfflineCommentJobStore.report(report, listOf(limited, partial, pending), 500)
        val ui = report.cacheStatus()
        assertEquals(1, ui.finishedPartial)
        assertEquals(1, ui.remaining)
        assertEquals(1, ui.limited)
        assertEquals(2, ui.translationReady)
        assertEquals(1, ui.pendingMedia)
        assertEquals(1, ui.pendingTranslation)
        assertEquals(1, ui.pendingSource)
        assertEquals(1, ui.retrying)
        assertEquals(1, report.getInt("shortMain"))
        assertTrue(ui.showNetworkHint)
        OfflineCommentJobStore.report(report, listOf(limited, partial), 500)
        assertFalse(report.cacheStatus().showNetworkHint)
        assertEquals(0, report.cacheStatus().remaining)
    }

    @Test fun multipleMissingPagesKeepTheReplyPhaseAndDoNotCancelBackoffOrMarkReady() {
        val store = OfflineCommentJobStore(prefs())
        val job = prepared().put("rootPhase", true)
        OfflineCommentJobStore.reconcile(job, 1, true, true, null, false)
        job.put("sourceRetryAt", 99L)
        OfflineCommentJobStore.reconcile(job, 2, true, true, null, false)
        assertEquals(99L, job.getLong("sourceRetryAt"))
        assertEquals(2L, job.getLong("sourceRevision"))
        store.put("repair", job)
        assertTrue(store.commitPage("repair", job, false, false) {})
        val next = store.get("repair")!!
        assertTrue(next.getBoolean("rootPhase"))
        assertFalse(next.getBoolean("sourceReady"))
        assertTrue(next.getBoolean("repairingPage"))
        assertEquals(0, next.optInt("coverageFailures"))
    }

    @Test fun cachedReplyContinuationDoesNotSpendRealNoGrowthRetries() {
        val job = row()
        val rows = listOf(comment("a"))
        val q = OfflineCommentBudget.Quotas(20, 50, 10)
        job.getJSONArray("roots").put(JSONObject().put("id", "a").put("cursor", 0L))
        repeat(6) {
            OfflineCommentDownloadProgress.advanceReply(job, it + 1L, rows, rows, q, replay = true)
            assertEquals(0, job.getJSONArray("roots").getJSONObject(0).getInt("noGrowth"))
        }
        repeat(3) { OfflineCommentDownloadProgress.advanceReply(job, it + 7L, rows, rows, q) }
        assertTrue(job.getBoolean("sourceIncomplete"))
        assertTrue(job.getJSONObject("stalledReplies").has("a"))
    }

    @Test fun oldPartialCanResumeOnlyOnceFromAProvenCursorWithoutDiscardingTranslations() {
        val job = prepared().put("sourceNoGrowth",3).put("cursor",40L)
            .put("stalledReplies",JSONObject().put("a",true))
        val row = comment("a").copy(replyCount = 3, mediaKnown = true)
        val page = OfflineCommentData.Snapshot("a","video",1,listOf(row),100,true,false,80L,
            replyCursors = mapOf("a" to OfflineCommentData.ReplyCursor(60L, true)))
        val window = OfflineCommentArchive.Window(page,0,null,hasFirstPage=true)
        val q = OfflineCommentBudget.Quotas(200,20,10)
        val progress = OfflineCommentDownloadProgress
        assertTrue(progress.resumeLegacyStall(job, window, q))
        assertEquals(80L, job.getLong("cursor"))
        assertEquals(60L, job.getJSONArray("roots").getJSONObject(0).getLong("cursor"))
        assertFalse(job.getBoolean("rootPhase"))
        assertTrue(job.getBoolean("translationReady"))
        assertTrue(job.getBoolean("mediaReady"))
        assertFalse(job.getBoolean("sourceReady"))
        assertFalse(job.getBoolean("sourceIncomplete"))
        assertEquals(2L,job.getLong("sourceRevision"))
        job.put("sourceNoGrowth",3).put("cursor",40L).put("sourceReady",true).put("state","partial")
        assertFalse(progress.resumeLegacyStall(job,window,q))
    }

    @Test fun endedCursorOrOccupiedQuotaNeverStartsAnotherRequest() {
        val job = prepared().put("sourceNoGrowth",3).put("cursor",40L)
        val page = OfflineCommentData.Snapshot("a","video",1,listOf(comment("a")),100,true,false,40L)
        val window = OfflineCommentArchive.Window(page,0,null,hasFirstPage=true)
        val q = OfflineCommentBudget.Quotas(200,20,10)
        val progress = OfflineCommentDownloadProgress
        val original = job.toString()
        assertFalse(progress.resumeLegacyStall(job,window,q))
        assertFalse(progress.resumeLegacyStall(job,window.copy(snapshot = page.copy(hasMore = false, nextCursor = 60)),q))
        assertFalse(progress.resumeLegacyStall(job,window.copy(snapshot = page.copy(nextCursor = 60)),q.copy(comments=1)))
        assertFalse(progress.resumeLegacyStall(job,window.copy(hasFirstPage=false),q))
        assertEquals(original,job.toString())
    }

    @Test fun shortCountsResumeOnlyAnAdvertisedForwardCursorOnce() {
        val q = OfflineCommentBudget.Quotas(10, 5, 2)
        val page = OfflineCommentData.Snapshot("a","video",1,listOf(comment("a").copy(mediaKnown=true)),9,true,false,80L)
        val window = OfflineCommentArchive.Window(page,0,null,hasFirstPage=true,lastMainCursor=60L)
        val progress = OfflineCommentDownloadProgress
        fun short() = prepared().put("coverage", Coverage.SHORT_MAIN.name).put("cursor", 20L)
        for (end in listOf(page.copy(hasMore=false), page.copy(nextCursor=null), page.copy(nextCursor=60L))) {
            assertFalse(progress.resumeLegacyStall(short(),window.copy(snapshot=end),q))
        }
        assertFalse(progress.resumeLegacyStall(short().put("mediaReady",false),window,q))
        assertFalse(progress.resumeLegacyStall(short().put("translationReady",false),window,q))
        assertFalse(progress.resumeLegacyStall(short().put("replayChecked",true),window,q))
        val job = short()
        assertTrue(progress.resumeLegacyStall(job,window,q))
        assertEquals(80L,job.getLong("cursor"))
        assertTrue(job.getBoolean("resumedLegacy"))
        assertFalse(job.getBoolean("sourceIncomplete"))
        assertEquals(0,job.getJSONArray("roots").length())
    }

    @Test fun terminalRepliesStayClosedWhenAnOverlappingMainPageOmitsChildren() {
        val q = OfflineCommentBudget.Quotas(10, 5, 2)
        val root = comment("a").copy(replyCount=2,mediaKnown=true)
        val page = OfflineCommentData.Snapshot("a","video",1,listOf(root),1,false,false)
        val window = OfflineCommentArchive.Window(page,0,null,hasFirstPage=true,lastReplyCursors=mapOf("a" to 15L))
        val progress = OfflineCommentDownloadProgress
        val index = q.indexReplies(page.rows)
        fun saved(next: Long?, more: Boolean=true) = window.copy(snapshot=page.copy(
            replyCursors=mapOf("a" to OfflineCommentData.ReplyCursor(next,more))))
        assertEquals(0L,progress.replyStart(window,root,index))
        assertNull(progress.replyStart(window,root.copy(replyCount=0),index))
        assertNull(progress.replyStart(saved(null),root,index))
        assertNull(progress.replyStart(saved(16,false),root,index))
        assertNull(progress.replyStart(saved(15),root,index))
        assertNull(progress.replyStart(saved(16),root,q.copy(replies=0).indexReplies(page.rows)))
        assertEquals(16L,progress.replyStart(saved(16),root,index))
        val job = prepared().put("coverage",Coverage.SHORT_REPLIES.name)
        assertFalse(progress.resumeLegacyStall(job,window,q))
        assertTrue(progress.resumeLegacyStall(job,saved(16),q))
        assertTrue(job.getBoolean("rootPhase"))
        assertEquals(16L,job.getJSONArray("roots").getJSONObject(0).getLong("cursor"))
    }

    @Test fun recoveryAndTerminalCountsAreDisjointAndExcludeWorkInProgress() {
        fun state(c: Coverage) = prepared().put("coverage",c.name)
        val rows = listOf(state(Coverage.SHORT_MAIN).put("mainEnded",true), state(Coverage.SHORT_MAIN),
            state(Coverage.STALLED).put("sourceNoGrowth",3).put("stalledReplies",JSONObject().put("a",true)),
            state(Coverage.STALLED).put("stalledReplies",JSONObject().put("a",true)),
            state(Coverage.SHORT_MAIN).put("mainEnded",true).put("sourceReady",false).put("resumedLegacy",true))
        val report = android.os.Bundle()
        OfflineCommentJobStore.report(report,rows,1)
        assertEquals(2,report.getInt("shortMain"))
        assertEquals(1,report.getInt("mainEnded"))
        assertEquals(1,report.getInt("stalledMain"))
        assertEquals(1,report.getInt("stalledRepliesOnly"))
        assertEquals(2,report.getInt("stalled"))
        assertEquals(1,report.getInt("resumedLegacy"))
        assertEquals(4,report.getInt("preparedPartial"))
    }

    @Test fun lastRepairContinuesOnlyAnUnfinishedUnblockedMainStream() {
        val progress = OfflineCommentDownloadProgress
        val q = OfflineCommentBudget.Quotas(3,2,2)
        val page = OfflineCommentData.Snapshot("a","video",1,listOf(comment("a")),4,true,false,60)
        val window = OfflineCommentArchive.Window(page,0,null,hasFirstPage=true,lastMainCursor=40)
        val result = OfflineCommentArchive.Inspection(window,null)
        val job = row().put("rootPhase",true).put("sourceIncomplete",true)
        progress.resumeRepairedMain(job,result.copy(missing=OfflineCommentArchive.Page(20,"")),q)
        assertTrue(job.getBoolean("rootPhase"))
        progress.resumeRepairedMain(job,result,q.copy(comments=1))
        assertTrue(job.getBoolean("rootPhase"))
        progress.resumeRepairedMain(job.put("sourceNoGrowth",3),result,q)
        assertTrue(job.getBoolean("rootPhase"))
        progress.resumeRepairedMain(job.put("sourceNoGrowth",0),result,q)
        assertFalse(job.getBoolean("rootPhase"))
        assertFalse(job.getBoolean("sourceIncomplete"))
        assertEquals(60L, job.getLong("cursor"))
    }

    @Test fun blockedCursorClosesOnlyTheBadThreadAndPersistsUntilQuotaReset() {
        val progress = OfflineCommentDownloadProgress
        val q = OfflineCommentBudget.Quotas(3,3,2)
        val store = OfflineCommentJobStore(prefs())
        val job = row().put("rootPhase", true).put("mainCursorBlocked",true)
        val roots = job.getJSONArray("roots")
        roots.put(JSONObject().put("id","a")).put(JSONObject().put("id","b"))
        val rows = listOf(comment("a"),comment("b"))
        progress.advanceReply(job,null,rows,rows,q,replay=true,blocked=true)
        assertTrue(job.getJSONObject("stalledReplies").has("a"))
        assertEquals("b",job.getJSONArray("roots").getJSONObject(0).getString("id"))
        assertTrue(store.put("blocked",row()))
        assertTrue(store.commitPage("blocked",job,false,false) {})
        val restored = store.get("blocked")!!
        assertTrue(progress.mainStalled(restored))
        assertEquals(0, restored.optInt("sourceNoGrowth"))
        assertTrue(OfflineCommentJobStore.repairSource(restored,3,true,q))
        assertFalse(progress.mainStalled(restored))
    }

    @Test fun terminalComparisonsKeepPartialCountsAndClearStaleState() {
        val progress = OfflineCommentDownloadProgress
        val base = OfflineCommentData.Snapshot("a","video",1,
            listOf(comment("one"), comment("two").copy(parentId = "one", depth = 1)),5,false,false,null)
        val window = OfflineCommentArchive.Window(base,0,null,hasFirstPage=true)
        fun end(n: Long?) = prepared().also { progress.recordCoverage(it, Coverage.SHORT_MAIN, window.copy(lastMainTotal=n)) }
        val rows = listOf(end(1),end(2),end(4),end(null),end(1).put("mediaReady",false),end(10))
        val report = android.os.Bundle()
        OfflineCommentJobStore.report(report,rows,1L)
        assertEquals(5, report.getInt("mainEnded"))
        for (field in listOf("endedLowerTotal","endedWithReplies","endedBelowTotal")) assertEquals(1,report.getInt(field))
        assertEquals(0, report.getInt("ready"))
        assertEquals(5, report.getInt("preparedPartial"))
        progress.recordCoverage(rows.first(),Coverage.FULL,window)
        assertFalse(rows.first().getBoolean("mainEnded"))
        assertFalse(rows.first().has("endComparison"))
        assertTrue(progress.showMainGap(base.copy(total=2),1,20))
        assertFalse(progress.showMainGap(base.copy(hasMore=true),1,20))
        assertFalse(progress.showMainGap(base,1,1))
        assertFalse(progress.showMainGap(base.copy(total=1),1,20))
    }

    @Test fun commitAndFinishPreserveOnlyCurrentEndComparison() {
        val jobs = OfflineCommentJobStore(prefs())
        val job = row().put("rootPhase",true).put("mainEnded",true)
            .put("endComparison","below").put("coverage",Coverage.SHORT_MAIN.name)
        assertTrue(jobs.put("end",job))
        assertTrue(jobs.commitPage("end",job,false,false) {})
        val current = jobs.get("end")!!
        assertEquals("below",current.getString("endComparison"))
        current.put("endComparison","lower")
        assertTrue(jobs.finishSource("end",current,false,false))
        assertEquals("lower",jobs.get("end")!!.getString("endComparison"))
        current.remove("endComparison")
        assertTrue(jobs.finishSource("end",current,false,false))
        assertFalse(jobs.get("end")!!.has("endComparison"))
    }


    @Test fun languageChangesResetRotationWithoutChangingOtherLaneBackoff() {
        val jobs = OfflineCommentJobStore(prefs())
        assertTrue(jobs.put("language",row().put("target","en").put("translationAttempts",4).put("translationOffset",7)
            .put("translationRetryAt",505L).put("sourceRetryAt",900L).put("mediaRetryAt",980L)))
        jobs.updateTarget("a","en")
        assertEquals(4,jobs.get("language")!!.getInt("translationAttempts"))
        val previous = jobs.get("language")!!
        jobs.updateTarget("a","zh-hans")
        assertFalse(jobs.finishTranslation("language", 0L, 1L, "en"))
        assertFalse(jobs.translationProgress("language", previous))
        assertFalse(jobs.translationFailed("language", previous, "stale", 100L))
        val current=jobs.get("language")!!
        assertEquals(0,current.getInt("translationAttempts"))
        assertEquals(0,current.getInt("translationOffset"))
        assertEquals(0L,current.getLong("translationRetryAt"))
        assertEquals(900L,current.getLong("sourceRetryAt"))
        assertEquals(980L,current.getLong("mediaRetryAt"))
        assertFalse(current.getBoolean("translationReady"))
    }
}
