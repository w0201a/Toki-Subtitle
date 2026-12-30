package io.github.meiyongai.toki.subtitle.hook

import android.content.Context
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
                override fun commit(): Boolean {
                    commits++
                    return !fail && delegate.commit()
                }
            }
        }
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
            assertTrue(store.finishTranslation("last", 0L, 2L))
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
        assertFalse(store.finishTranslation("key", 0L, 1L)); assertFalse(store.get("key")!!.getBoolean("translationReady"))
        assertTrue(store.finishTranslation("key", 0L, 2L)); assertEquals("complete", store.get("key")!!.getString("state"))
    }
    @Test fun translatedFirstPageIsStillPendingUntilAllOriginalsAndRepliesAreReady() {
        val store = OfflineCommentJobStore(prefs()); store.put("key", row())
        assertTrue(store.finishTranslation("key", 0L, 1L))
        assertEquals("pending", store.get("key")!!.getString("state"))
        assertTrue(store.get("key")!!.getBoolean("translationReady")); assertFalse(store.get("key")!!.getBoolean("sourceReady"))
    }
    @Test fun epochChangeRejectsStaleSourceTranslationAndRegistrationWritersWithoutClearingAnything() {
        val store = OfflineCommentJobStore(prefs()); store.put("key", row())
        prefs().edit().putLong("epoch:a", 1L).commit()
        assertFalse(store.change("key", 0L) { it.put("cursor", 999L) })
        assertFalse(store.finishTranslation("key", 0L, 1L))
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
        assertFalse(store.finishTranslation("key", 0L, 1L))
        assertTrue(store.finishTranslation("key", 0L, 3L))
    }

    @Test fun completionRequiresMediaAndStaleMediaCannotFinishANewSourceRevision() {
        val store = OfflineCommentJobStore(prefs())
        store.put("rich", row().put("sourceReady", true).put("mediaReady", false))
        assertTrue(store.finishTranslation("rich", 0L, 1L))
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
            assertTrue(store.finishTranslation("last", 0L, 1L))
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
        assertTrue(store.finishTranslation("partial", 0L, 1L))
        assertEquals("partial", store.get("partial")!!.getString("state"))
        assertTrue(store.finishMedia("partial", 0L, 1L))
        assertEquals("partial", store.get("partial")!!.getString("state"))
    }

}
