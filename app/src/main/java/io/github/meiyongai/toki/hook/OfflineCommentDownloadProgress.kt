package io.github.meiyongai.toki.subtitle.hook

import org.json.JSONArray
import org.json.JSONObject

internal object OfflineCommentDownloadProgress {
    fun advance(cursor:Long,page:OfflineCommentData.Snapshot):Long? {
        require(cursor>=0)
        require(page.rows.none{it.sourceTruncated}){"Comment source truncated; cache incomplete"}
        if(!page.hasMore)return null
        val next=page.nextCursor
        require(next!=null&&next>cursor){"Non-progressing offline comment cursor"}
        return next
    }
    /** A cursor can advance while the server repeats the same ids. Stop a bounded no-growth run,
     * retain the partial archive, and continue pending replies rather than downloading forever. */
    fun noGrowth(previous: Int, before: Set<String>, after: Set<String>, hasMore: Boolean,
        replay: Boolean = false): Int = when {
        !hasMore -> 0
        replay -> previous
        after.any { it !in before } -> 0
        else -> (previous + 1).coerceAtMost(3)
    }

    /** Keep the useful rows but close a non-advancing stream. Retrying a
     * verified local response cannot change the cursor it contains. */
    fun blockedCursor(cursor: Long, page: OfflineCommentData.Snapshot): Boolean =
        page.hasMore && (page.nextCursor == null || page.nextCursor <= cursor)

    fun mainStalled(job: JSONObject): Boolean =
        job.optInt("sourceNoGrowth") >= 3 || job.optBoolean("mainCursorBlocked")

    fun resumeRepairedMain(job: JSONObject, result: OfflineCommentArchive.Inspection,
        limits: OfflineCommentBudget.Quotas) {
        val window = result.window ?: return
        if (result.missing != null || !window.hasFirstPage || !job.optBoolean("rootPhase") || mainStalled(job)) return
        val page = window.snapshot
        val next = page.nextCursor ?: return
        if (!page.hasMore || next <= maxOf(window.lastMainCursor, job.optLong("cursor")) ||
            limits.rootCount(page.rows) >= limits.comments) return
        job.put("cursor", next).put("rootPhase", false)
            .put("sourceIncomplete", (job.optJSONObject("stalledReplies")?.length() ?: 0) > 0)
    }

    /** Verify progress against the affected originals, not the totals of other pages. */
    fun metadataStuck(saved: OfflineCommentData.Snapshot?, before: List<OfflineCommentData.Row>,
        after: List<OfflineCommentData.Row>): Boolean {
        if (saved == null || before.none { !it.mediaKnown }) return false
        val ids = saved.rows.mapTo(hashSetOf()) { it.id }
        val pending = before.filter { !it.mediaKnown && it.id in ids }.mapTo(hashSetOf()) { it.id }
        if (pending.isEmpty()) return false
        return after.count { !it.mediaKnown && it.id in pending } >= pending.size
    }

    /** Include exhausted streams so neither a repeated main page nor the saved cursor can requeue them. */
    fun knownReplies(job: JSONObject): MutableSet<String> {
        val roots = job.getJSONArray("roots")
        val known = (0 until roots.length()).mapTo(hashSetOf()) { roots.getJSONObject(it).getString("id") }
        job.optJSONObject("stalledReplies")?.keys()?.forEach { known.add(it) }
        return known
    }

    /** A saved terminal or invalid cursor must never restart at zero.
     * Only a thread without a stored response can start from its first page. */
    fun replyStart(window: OfflineCommentArchive.Window?, row: OfflineCommentData.Row,
        index: OfflineCommentBudget.Quotas.ReplyIndex): Long? {
        if (row.depth != 0 || row.parentId.isNotBlank() || !index.acceptsReplies(row.id)) return null
        val saved = window?.snapshot?.replyCursors?.get(row.id)
            ?: return 0L.takeIf { row.replyCount > index.directCount(row.id) }
        return saved.next?.takeIf { saved.hasMore && it > (window.lastReplyCursors[row.id] ?: 0L) }
    }

    fun advanceReply(job: JSONObject, next: Long?, before: List<OfflineCommentData.Row>,
        after: List<OfflineCommentData.Row>, limits: OfflineCommentBudget.Quotas, replay: Boolean = false, blocked: Boolean = false) {
        val roots = job.getJSONArray("roots")
        val stream = roots.getJSONObject(0)
        val root = stream.getString("id")
        val remaining = JSONArray()
        for (i in 1 until roots.length()) remaining.put(roots.get(i))
        if (blocked && limits.acceptsReplies(after, root)) {
            markStalledReply(job, root)
        } else if (next != null && limits.acceptsReplies(after, root)) {
            val grew = !replay && limits.threadCount(after, root) > limits.threadCount(before, root)
            val repeats = when {
                replay -> stream.optInt("noGrowth")
                grew -> 0
                else -> stream.optInt("noGrowth") + 1
            }
            if (repeats < 3) remaining.put(stream.put("cursor", next).put("noGrowth", repeats))
            else markStalledReply(job, root)
        }
        job.put("roots", remaining).put("nextReply", false)
    }

    private fun markStalledReply(job: JSONObject, root: String) {
        val stalled = job.optJSONObject("stalledReplies") ?: JSONObject()
        job.put("stalledReplies", stalled.put(root, true)).put("sourceIncomplete", true)
    }

    /** One upgrade repair for a previously exhausted job. Only resume a
     * forward cursor from the saved response, never guess a new offset or
     * reopen a server-exhausted page. Quota changes have their own reset. */
    fun resumeLegacyStall(job: JSONObject, window: OfflineCommentArchive.Window?,
        limits: OfflineCommentBudget.Quotas): Boolean {
        if (job.optBoolean("replayChecked") || !job.optBoolean("sourceReady") ||
            window == null || !window.hasFirstPage || job.optString("state") != "partial" ||
            !job.optBoolean("translationReady") || !job.optBoolean("mediaReady", true)) return false
        val page = window.snapshot
        val stalled = job.optJSONObject("stalledReplies") ?: JSONObject()
        val mainStalled = mainStalled(job)
        // An earlier version could finish with a short count even though the last
        // stored page advertised a continuation. Never infer one from the total.
        val coverage = job.optString("coverage")
        val short = coverage == Coverage.SHORT_MAIN.name || coverage == Coverage.SHORT_REPLIES.name
        if (!short && !mainStalled && stalled.length() == 0) return false
        val main = page.nextCursor?.takeIf {
            page.hasMore && it > maxOf(job.optLong("cursor"), window.lastMainCursor) &&
                limits.rootCount(page.rows) < limits.comments
        }
        val replies = limits.indexReplies(page.rows)
        val stream = JSONArray()
        for (row in page.rows) {
            val next = replyStart(window, row, replies)?.takeIf { it > 0L } ?: continue
            stream.put(JSONObject().put("id", row.id).put("cursor", next))
            stalled.remove(row.id)
        }
        if (main == null && stream.length() == 0) return false
        if (main != null) job.put("cursor", main).put("sourceNoGrowth", 0).put("mainCursorBlocked", false)
        job.put("replayChecked", true).put("resumedLegacy", true).put("roots", stream).put("rootPhase", main == null)
            .put("nextReply", false).put("stalledReplies", stalled)
            .put("sourceIncomplete", stalled.length() > 0 || mainStalled && main == null)
            .put("sourceReady", false).put("sourceAttempts", 0).put("sourceRetryAt", 0L)
            .put("coverage", "").put("limited", false).put("state", "pending")
            .put("sourceRevision", job.optLong("sourceRevision") + 1L)
        return true
    }

    enum class Coverage { FULL, LIMITED, SHORT_MAIN, SHORT_REPLIES, STALLED, UNVERIFIED }

    /** The archive keeps the historical maximum. Compare it to the last main
     * response only for diagnostics. Replies never count toward main coverage. */
    fun recordCoverage(job: JSONObject, assessment: Coverage, window: OfflineCommentArchive.Window?) {
        val ended = assessment == Coverage.SHORT_MAIN && window?.hasFirstPage == true && !window.snapshot.hasMore
        job.put("coverage", assessment.name).put("mainEnded", ended).remove("endComparison")
        if (!ended || window == null) return
        val latest = window.lastMainTotal ?: return
        val page = window.snapshot
        if (latest < 0L || latest > page.total) return
        val top = page.rows.count { it.depth == 0 && it.parentId.isBlank() }
        job.put("endComparison", when {
            top >= latest && latest < page.total -> "lower"
            top < latest && page.rows.size >= latest -> "withReplies"
            page.rows.size < latest -> "below"
            else -> return
        })
    }

    fun showMainGap(page: OfflineCommentData.Snapshot, mainCount: Int, limit: Int): Boolean =
        !page.hasMore && mainCount < limit && mainCount < page.total

    /** Evaluate the same selection users can actually read. A server total is
     * not evidence that a missing child was cached. Only occupied quotas can
     * excuse that gap, never a stalled cursor or missing metadata. */
    fun assess(window: OfflineCommentArchive.Window?, limits: OfflineCommentBudget.Quotas, job: JSONObject): Coverage {
        if (window == null || !window.hasFirstPage) return Coverage.UNVERIFIED
        val page = window.snapshot
        if (mainStalled(job) || (job.optJSONObject("stalledReplies")?.length() ?: 0) > 0)
            return Coverage.STALLED
        if (page.rows.any { it.sourceTruncated || !it.mediaKnown }) return Coverage.UNVERIFIED
        val top = limits.rootCount(page.rows)
        var limited = top < page.total || page.hasMore
        if (limited && top < limits.comments) return Coverage.SHORT_MAIN
        val index = limits.indexReplies(page.rows)
        for (row in page.rows) {
            if (row.depth != 0 || row.parentId.isNotBlank()) continue
            if (row.replyCount > index.directCount(row.id) || page.replyCursors[row.id]?.hasMore == true) {
                if (index.acceptsReplies(row.id)) return Coverage.SHORT_REPLIES
                limited = true
            }
        }
        return if (limited) Coverage.LIMITED else Coverage.FULL
    }

    fun translated(page:OfflineCommentData.Snapshot,target:String):Boolean=page.rows.all{
        it.source.isBlank()||!it.sourceTruncated&&!it.translation.isNullOrBlank()&&
            CommentTranslationKey.normalizedTarget(it.language)==target
    }
    fun complete(expectedTop:Long,actualTop:Long,expectedReplies:Map<String,Long>,actualReplies:Map<String,Long>):Boolean=
        actualTop>=expectedTop&&expectedReplies.all{(id,count)->(actualReplies[id]?:0L)>=count}
}
