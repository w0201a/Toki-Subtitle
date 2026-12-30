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
    fun noGrowth(previous: Int, before: Set<String>, after: Set<String>, hasMore: Boolean): Int =
        if (!hasMore || after.any { it !in before }) 0 else (previous + 1).coerceAtMost(3)

    /** Include exhausted streams so neither a repeated main page nor the saved cursor can requeue them. */
    fun knownReplies(job: JSONObject): MutableSet<String> {
        val roots = job.getJSONArray("roots")
        val known = (0 until roots.length()).mapTo(hashSetOf()) { roots.getJSONObject(it).getString("id") }
        job.optJSONObject("stalledReplies")?.keys()?.forEach { known.add(it) }
        return known
    }

    fun advanceReply(job: JSONObject, next: Long?, before: List<OfflineCommentData.Row>,
        after: List<OfflineCommentData.Row>, limits: OfflineCommentBudget.Quotas) {
        val roots = job.getJSONArray("roots")
        val stream = roots.getJSONObject(0)
        val root = stream.getString("id")
        val remaining = JSONArray()
        for (i in 1 until roots.length()) remaining.put(roots.get(i))
        if (next != null && limits.acceptsReplies(after, root)) {
            val grew = limits.threadCount(after, root) > limits.threadCount(before, root)
            val repeats = if (grew) 0 else stream.optInt("noGrowth") + 1
            if (repeats < 3) remaining.put(stream.put("cursor", next).put("noGrowth", repeats))
            else {
                val stalled = job.optJSONObject("stalledReplies") ?: JSONObject()
                job.put("stalledReplies", stalled.put(root, true)).put("sourceIncomplete", true)
            }
        }
        job.put("roots", remaining).put("nextReply", false)
    }

    fun translated(page:OfflineCommentData.Snapshot,target:String):Boolean=page.rows.all{
        it.source.isBlank()||!it.sourceTruncated&&!it.translation.isNullOrBlank()&&
            CommentTranslationKey.normalizedTarget(it.language)==target
    }
    fun complete(expectedTop:Long,actualTop:Long,expectedReplies:Map<String,Long>,actualReplies:Map<String,Long>):Boolean=
        actualTop>=expectedTop&&expectedReplies.all{(id,count)->(actualReplies[id]?:0L)>=count}
}
