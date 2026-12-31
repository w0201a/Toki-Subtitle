package io.github.meiyongai.toki.subtitle.hook

import android.content.SharedPreferences
import android.os.Bundle
import io.github.meiyongai.toki.subtitle.hook.OfflineCommentDownloadProgress.Coverage
import org.json.JSONObject
import org.json.JSONArray

/** Durable job updates merge only lane-owned fields; an epoch/revision guard prevents stale writers completing new work. */
internal class OfflineCommentJobStore(private val preferences: SharedPreferences) {
    @Synchronized fun rows(account: String): List<Pair<String, JSONObject>> = preferences.all.mapNotNull { (key, value) ->
        val row = try { JSONObject(value as? String ?: return@mapNotNull null) } catch (_: Exception) { return@mapNotNull null }
        if (row.optString("account") != account || row.optString("video").isBlank()) null else key to row
    }
    @Synchronized fun get(key: String): JSONObject? = preferences.getString(key, null)?.let(::JSONObject)
    @Synchronized fun put(key: String, row: JSONObject): Boolean {
        if (preferences.getLong("epoch:" + row.getString("account"), 0L) != row.optLong("epoch")) return false
        check(preferences.edit().putString(key, row.toString()).commit()) { "Comment job write failed" }
        return true
    }
    @Synchronized fun register(key: String, seed: JSONObject, action: (JSONObject) -> Unit): Boolean {
        val previous = get(key)
        val current = previous ?: seed
        if (current.optLong("epoch") != seed.optLong("epoch") ||
            preferences.getLong("epoch:" + current.getString("account"), 0L) != current.optLong("epoch")) return false
        val before = previous?.toString()
        val beforeRevision = current.optLong("sourceRevision")
        action(current)
        // Legacy migration may run after a source worker has already advanced this job.
        current.put("sourceRevision", maxOf(beforeRevision, current.optLong("sourceRevision")))
        if (before != null && before == current.toString()) return true
        return put(key, current)
    }
    @Synchronized fun change(key: String, epoch: Long, action: (JSONObject) -> Unit): Boolean {
        val current = get(key) ?: return false
        if (current.optLong("epoch") != epoch || preferences.getLong("epoch:" + current.getString("account"), 0L) != epoch) return false
        action(current)
        return put(key, current)
    }
    /** A quota change may have reopened the same account's job during a page request. */
    @Synchronized fun changeSource(key: String, job: JSONObject, action: (JSONObject) -> Unit): Boolean {
        val current = get(key) ?: return false
        if (current.optLong("epoch") != job.optLong("epoch") ||
            current.optLong("sourceRevision") != job.optLong("sourceRevision")) return false
        action(current)
        return put(key, current)
    }
    /** Only a durable page can make new translations or media runnable. Notify outside the
     * store lock, even for the last page where the source queue has no next timer. */
    fun commitPage(key: String, job: JSONObject, covered: Boolean, quota: Boolean, onSaved: () -> Unit): Boolean {
        val ended = !job.optBoolean("repairingPage") && job.optBoolean("rootPhase") && job.getJSONArray("roots").length() == 0
        val saved = changeSource(key, job) { row ->
            if (ended && !covered && !quota) row.put("coverageFailures", row.optInt("coverageFailures") + 1)
            else if (covered || quota) row.put("coverageFailures", 0)
            row.put("cursor", job.optLong("cursor"))
                .put("roots", job.getJSONArray("roots"))
                .put("stalledReplies", job.optJSONObject("stalledReplies") ?: JSONObject())
                .put("rootPhase", job.optBoolean("rootPhase"))
                .put("sourceNoGrowth", job.optInt("sourceNoGrowth"))
                .put("mainCursorBlocked", job.optBoolean("mainCursorBlocked"))
                .put("sourceIncomplete", ended && !covered && !quota || job.optBoolean("sourceIncomplete"))
                .put("nextReply", job.optBoolean("nextReply")).put("firstPage", true)
                .put("coverage", job.optString("coverage")).put("replayChecked", true)
                .put("mainEnded", job.optBoolean("mainEnded")).put("endComparison", job.opt("endComparison"))
                .put("repairingPage", job.optBoolean("repairingPage"))
                .put("sourceReady", ended || covered || quota).put("limited", quota && !covered)
                .put("translationReady", false).put("mediaReady", false).put("refreshSource", false).put("refreshMedia", false).put("mediaRetryAt", 0L)
                .put("sourceRevision", row.optLong("sourceRevision") + 1L)
                .put("sourceAttempts", 0).put("sourceRetryAt", 0L).put("state", "pending")
        }
        if (saved) onSaved()
        return saved
    }

    fun finishSource(key: String, job: JSONObject, covered: Boolean, quota: Boolean): Boolean =
        changeSource(key, job) { row ->
            row.put("coverage", job.optString("coverage")).put("replayChecked", true)
                .put("mainEnded", job.optBoolean("mainEnded")).put("endComparison", job.opt("endComparison"))
                .put("sourceReady", true).put("sourceIncomplete", job.optBoolean("sourceIncomplete") || !covered && !quota)
                .put("roots", job.getJSONArray("roots")).put("limited", quota && !covered)
                .put("sourceAttempts", 0).put("sourceRetryAt", 0L)
            updateState(row)
        }
    companion object {
        private fun updateState(row: JSONObject) {
            val ready = row.optBoolean("sourceReady") && row.optBoolean("translationReady") && row.optBoolean("mediaReady", true)
            row.put("state", when {
                !ready -> "pending"
                row.optBoolean("sourceIncomplete") -> "partial"
                else -> "complete"
            })
        }
        /** Reconcile only the revision inspected outside the preferences lock. Neither
         * a quota-only correction nor a lost asset should redownload source pages. */
        fun reconcile(row: JSONObject, revision: Long, first: Boolean, missing: Boolean,
            coverage: Coverage?, missingMedia: Boolean) {
            if (row.optLong("sourceRevision") != revision) return
            if (missing || !first && (row.optBoolean("firstPage") || row.optBoolean("sourceReady") ||
                    row.optLong("cursor") > 0L || row.optBoolean("rootPhase") || row.getJSONArray("roots").length() > 0)) {
                if (!first) {
                    row.put("cursor", 0L).put("roots", JSONArray()).put("rootPhase", false).put("nextReply", false)
                        .put("stalledReplies", JSONObject()).put("sourceNoGrowth", 0).put("mainCursorBlocked", false).put("sourceIncomplete", false)
                }
                if (row.optBoolean("sourceReady") || !row.optBoolean("repairingPage")) {
                    row.put("sourceRevision", revision + 1L).put("sourceRetryAt", 0L)
                        .put("sourceReady", false).put("translationReady", false).put("mediaReady", false)
                        .put("repairingPage", true).put("limited", false).put("coverage", Coverage.UNVERIFIED.name)
                }
            } else if (row.optBoolean("sourceReady") && coverage != null) {
                row.put("coverage", coverage.name)
                if (coverage != Coverage.UNVERIFIED) {
                    val complete = coverage == Coverage.LIMITED || coverage == Coverage.FULL
                    row.put("sourceIncomplete", !complete).put("limited", coverage == Coverage.LIMITED)
                    if (complete) row.put("coverageFailures", 0)
                }
                if (missingMedia && row.optBoolean("mediaReady", true)) {
                    row.put("mediaReady", false).put("mediaRetryAt", 0L).put("mediaAttempts", 0)
                        .put("sourceRevision", revision + 1L)
                }
            }
            row.put("firstPage", first)
            if (missing || !first || coverage != null) updateState(row)
        }

        fun report(bundle: Bundle, rows: List<JSONObject>, now: Long) {
            var originals = 0; var source = 0; var translated = 0; var media = 0
            var complete = 0; var partial = 0; var settled = 0; var limited = 0; var retry = 0
            var mainShort = 0; var repliesShort = 0; var stalled = 0
            var mainEnded = 0; var stalledMain = 0; var resumed = 0
            var endedLower = 0; var endedWithReplies = 0; var endedBelow = 0
            for (row in rows) {
                val s = row.optBoolean("sourceReady")
                val t = row.optBoolean("translationReady")
                val m = row.optBoolean("mediaReady", true)
                if (row.optBoolean("firstPage")) originals++
                if (row.optBoolean("resumedLegacy")) resumed++
                if (s) source++
                if (t) translated++
                if (m) media++
                if (row.optString("state") == "partial") partial++
                if (s && t && m) {
                    if (row.optString("state") == "complete") {
                        complete++
                        if (row.optBoolean("limited")) limited++
                    } else {
                        settled++
                        when (row.optString("coverage")) {
                            Coverage.SHORT_MAIN.name -> {
                                mainShort++
                                if (row.optBoolean("mainEnded")) {
                                    mainEnded++
                                    when (row.optString("endComparison")) {
                                        "lower" -> endedLower++
                                        "withReplies" -> endedWithReplies++
                                        "below" -> endedBelow++
                                    }
                                }
                            }
                            Coverage.SHORT_REPLIES.name -> repliesShort++
                            Coverage.STALLED.name -> {
                                stalled++
                                if (OfflineCommentDownloadProgress.mainStalled(row)) stalledMain++
                            }
                        }
                    }
                }
                if (!s && row.optLong("sourceRetryAt") > now || !t && row.optLong("translationRetryAt") > now ||
                    !m && row.optLong("mediaRetryAt") > now) retry++
            }
            with(bundle) {
                putInt("videos", rows.size); putInt("originals", originals)
                putInt("sourcesReady", source); putInt("translationReady", translated); putInt("mediaReady", media)
                putInt("pendingSource", rows.size - source); putInt("pendingTranslation", rows.size - translated)
                putInt("pendingMedia", rows.size - media); putInt("limited", limited)
                putInt("ready", complete); putInt("preparedPartial", settled); putInt("partial", partial)
                putInt("retrying", retry); putInt("shortMain", mainShort); putInt("shortReplies", repliesShort)
                putInt("stalled", stalled); putInt("stalledMain", stalledMain)
                putInt("stalledRepliesOnly", stalled - stalledMain)
                putInt("mainEnded", mainEnded); putInt("resumedLegacy", resumed)
                putInt("endedLowerTotal", endedLower)
                putInt("endedWithReplies", endedWithReplies)
                putInt("endedBelowTotal", endedBelow)
            }
        }

        /** Re-open source coverage after replacing the old offline-only request scene. Pages/media are never cleared. */
        fun repairSource(row: JSONObject, limit: Int, first: Boolean, quotas: OfflineCommentBudget.Quotas = OfflineCommentBudget.Quotas(limit)): Boolean {
            if (row.optInt("schema") == 7 && row.optInt("cacheLimit") == limit && row.optInt("replyLimit", -1) == quotas.replies && row.optInt("threadLimit", -1) == quotas.perThread) return false
            row.put("translationAttempts", 0).put("translationOffset", 0)
            row.put("schema", 7).put("repairingPage", false).put("coverage", "").put("limited", false).put("replyLimit", quotas.replies).put("threadLimit", quotas.perThread).put("refreshSource", true).put("cacheLimit", limit).put("firstPage", first)
                .put("sourceRevision", maxOf(1L, row.optLong("sourceRevision") + 1L))
                .put("cursor", 0L).put("roots", org.json.JSONArray()).put("rootPhase", false).put("nextReply", false)
                .put("stalledReplies", JSONObject())
                .put("sourceIncomplete", false).put("sourceNoGrowth", 0).put("mainCursorBlocked", false).put("sourceReady", false).put("translationReady", false).put("mediaReady", false).put("state", "pending")
                .put("sourceRetryAt", 0L).put("translationRetryAt", 0L).put("mediaRetryAt", 0L)
            return true
        }
    }
    /** A switch of language or quota invalidates both success and retry callbacks. */
    @Synchronized private fun changeTranslation(key: String, epoch: Long, sourceRevision: Long,
        target: String, change: (JSONObject) -> Unit): Boolean {
        val current = get(key) ?: return false
        if (current.optLong("epoch") != epoch || current.optLong("sourceRevision") != sourceRevision ||
            current.optString("target") != target) return false
        change(current)
        return put(key, current)
    }

    fun finishTranslation(key: String, epoch: Long, sourceRevision: Long, target: String): Boolean =
        changeTranslation(key, epoch, sourceRevision, target) {
            it.put("translationReady", true).put("translationAttempts", 0).put("translationOffset", 0)
                .put("translationRetryAt", 0L)
            updateState(it)
        }

    fun translationProgress(key: String, job: JSONObject): Boolean =
        changeTranslation(key, job.optLong("epoch"), job.optLong("sourceRevision"), job.getString("target")) {
            // Keep the cursor through short successful turns. Only reset backoff.
            it.put("translationAttempts", 0).put("translationRetryAt", 0L).put("state", "pending")
        }

    fun translationFailed(key: String, job: JSONObject, detail: String, now: Long): Boolean =
        changeTranslation(key, job.optLong("epoch"), job.optLong("sourceRevision"), job.getString("target")) {
            val offset = it.optInt("translationOffset").coerceAtLeast(0)
            val attempt = it.optInt("translationAttempts").coerceIn(0, Int.MAX_VALUE - 1) + 1
            it.put("translationOffset", if (offset == Int.MAX_VALUE) 0 else offset + 1)
                .put("translationAttempts", attempt)
                .put("translationRetryAt", now + OfflineCommentWorkPlan.retryDelay(attempt))
                .put("state", "partial").put("lastFailure", detail)
        }

    @Synchronized fun finishMedia(key: String, epoch: Long, sourceRevision: Long): Boolean {
        val current = get(key) ?: return false
        if (current.optLong("sourceRevision") != sourceRevision) return false
        return change(key, epoch) {
            it.put("mediaReady", true).put("mediaAttempts", 0).put("mediaRetryAt", 0L)
            updateState(it)
        }
    }
    /** One edit per account, even when reconnecting with hundreds of pending videos. */
    @Synchronized private fun updateJobs(account: String, update: (JSONObject) -> Boolean) {
        val epochKey = "epoch:" + account
        val epoch = preferences.getLong(epochKey, 0L)
        var editor: SharedPreferences.Editor? = null
        for ((key, row) in rows(account)) {
            if (row.optLong("epoch") != epoch || !update(row)) continue
            val batch = editor ?: preferences.edit().also { editor = it }
            batch.putString(key, row.toString())
        }
        if (preferences.getLong(epochKey, 0L) != epoch) return
        editor?.let { check(it.commit()) { "Comment job write failed" } }
    }

    fun retry(account: String) = updateJobs(account) { row ->
        if (row.optLong("sourceRetryAt") == 0L && row.optLong("translationRetryAt") == 0L &&
            row.optLong("mediaRetryAt") == 0L) return@updateJobs false
        row.put("sourceRetryAt", 0L).put("translationRetryAt", 0L).put("mediaRetryAt", 0L)
        true
    }

    fun updateTarget(account: String, language: String) = updateJobs(account) { row ->
        if (row.optString("target") == language) return@updateJobs false
        row.put("target", language).put("translationReady", false).put("translationAttempts", 0).put("translationOffset", 0).put("translationRetryAt", 0L)
            .put("state", "pending")
        true
    }
    /** Cleanup runs on the index worker after the synchronous account barrier. */
    @Synchronized fun removeExpired(account: String) {
        val current = preferences.getLong("epoch:" + account, 0L)
        val editor = preferences.edit()
        for ((key, row) in rows(account)) if (row.optLong("epoch") != current) editor.remove(key)
        check(editor.commit()) { "Comment job cleanup failed" }
    }
    fun plans(account: String, lane: OfflineCommentWorkPlan.Lane): List<OfflineCommentWorkPlan.Job> = rows(account).map { (key, row) ->
        val prefix = when (lane) { OfflineCommentWorkPlan.Lane.SOURCE -> "source"; OfflineCommentWorkPlan.Lane.TRANSLATION -> "translation"; OfflineCommentWorkPlan.Lane.MEDIA -> "media" }
        OfflineCommentWorkPlan.Job(key, row.optBoolean("firstPage"), row.optBoolean("sourceReady"), row.optBoolean("translationReady"),
            row.optLong(prefix + "RetryAt"), row.optLong(prefix + "LastRun"), row.optBoolean("mediaReady", true))
    }
}
