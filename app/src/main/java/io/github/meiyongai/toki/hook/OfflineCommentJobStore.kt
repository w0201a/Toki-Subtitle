package io.github.meiyongai.toki.subtitle.hook

import android.content.SharedPreferences
import org.json.JSONObject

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
        val current = get(key) ?: seed
        if (current.optLong("epoch") != seed.optLong("epoch")) return false
        val beforeRevision = current.optLong("sourceRevision")
        action(current)
        // Legacy migration may run after a source worker has already advanced this job.
        current.put("sourceRevision", maxOf(beforeRevision, current.optLong("sourceRevision")))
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
        val ended = job.optBoolean("rootPhase") && job.getJSONArray("roots").length() == 0
        val saved = changeSource(key, job) { row ->
            if (ended && !covered && !quota) row.put("coverageFailures", row.optInt("coverageFailures") + 1)
            else if (covered || quota) row.put("coverageFailures", 0)
            row.put("cursor", job.optLong("cursor"))
                .put("roots", job.getJSONArray("roots"))
                .put("stalledReplies", job.optJSONObject("stalledReplies") ?: JSONObject())
                .put("rootPhase", job.optBoolean("rootPhase"))
                .put("sourceNoGrowth", job.optInt("sourceNoGrowth"))
                .put("sourceIncomplete", ended && !covered && !quota || job.optBoolean("sourceIncomplete"))
                .put("nextReply", job.optBoolean("nextReply")).put("firstPage", true)
                .put("sourceReady", ended || covered || quota).put("limited", quota && !covered)
                .put("translationReady", false).put("mediaReady", false).put("refreshSource", false).put("refreshMedia", false).put("mediaRetryAt", 0L)
                .put("sourceRevision", row.optLong("sourceRevision") + 1L)
                .put("sourceAttempts", 0).put("sourceRetryAt", 0L).put("state", "pending")
        }
        if (saved) onSaved()
        return saved
    }

    private fun updateState(row: JSONObject) {
        val ready = row.optBoolean("sourceReady") && row.optBoolean("translationReady") && row.optBoolean("mediaReady", true)
        row.put("state", when {
            !ready -> "pending"
            row.optBoolean("sourceIncomplete") -> "partial"
            else -> "complete"
        })
    }
    fun finishSource(key: String, job: JSONObject, covered: Boolean, quota: Boolean): Boolean =
        changeSource(key, job) { row ->
            row.put("sourceReady", true).put("sourceIncomplete", job.optBoolean("sourceIncomplete") || !covered && !quota)
                .put("roots", job.getJSONArray("roots")).put("limited", quota && !covered)
                .put("sourceAttempts", 0).put("sourceRetryAt", 0L)
            updateState(row)
        }
    companion object {
        /** Re-open source coverage after replacing the old offline-only request scene. Pages/media are never cleared. */
        fun repairSource(row: JSONObject, limit: Int, first: Boolean, quotas: OfflineCommentBudget.Quotas = OfflineCommentBudget.Quotas(limit)): Boolean {
            if (row.optInt("schema") == 7 && row.optInt("cacheLimit") == limit && row.optInt("replyLimit", -1) == quotas.replies && row.optInt("threadLimit", -1) == quotas.perThread) return false
            row.put("schema", 7).put("replyLimit", quotas.replies).put("threadLimit", quotas.perThread).put("refreshSource", true).put("cacheLimit", limit).put("firstPage", first)
                .put("sourceRevision", maxOf(1L, row.optLong("sourceRevision") + 1L))
                .put("cursor", 0L).put("roots", org.json.JSONArray()).put("rootPhase", false).put("nextReply", false)
                .put("stalledReplies", JSONObject())
                .put("sourceIncomplete", false).put("sourceNoGrowth", 0).put("sourceReady", false).put("translationReady", false).put("mediaReady", false).put("state", "pending")
                .put("sourceRetryAt", 0L).put("translationRetryAt", 0L).put("mediaRetryAt", 0L)
            return true
        }
    }
    @Synchronized fun finishTranslation(key: String, epoch: Long, sourceRevision: Long): Boolean {
        val current = get(key) ?: return false
        if (current.optLong("sourceRevision") != sourceRevision) return false
        return change(key, epoch) {
            it.put("translationReady", true).put("translationAttempts", 0).put("translationRetryAt", 0L)
            updateState(it)
        }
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
        row.put("target", language).put("translationReady", false).put("translationRetryAt", 0L)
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
