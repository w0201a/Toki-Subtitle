package io.github.meiyongai.toki.subtitle.hook

import org.junit.Assert.*
import org.junit.Test

class OfflineCommentStreamPlanTest {
    private fun row(id: String, parent: String = "") = OfflineCommentData.Row(id, "author", "user", "uid", id, null, "", if (parent.isBlank()) 0 else 1, 0, parentId = parent)
    private fun snapshot() = OfflineCommentData.Snapshot("a".repeat(64), "video", 1,
        listOf(row("top").copy(replyCount = 2)), 261, true, false, 20)
    @Test fun localOnlyScrollingNeverDispatchesARequest() {
        assertEquals(OfflineCommentStreamPlan.Step.Idle, OfflineCommentStreamPlan.next(snapshot(), false, false, 200, true))
        assertEquals(OfflineCommentStreamPlan.Step.Idle, OfflineCommentStreamPlan.next(snapshot(), true, true, 200, true))
    }
    @Test fun repliesAndRootsHaveIndependentContinuousCursors() {
        val first = snapshot()
        assertEquals(OfflineCommentStreamPlan.Step.Replies("top", 0), OfflineCommentStreamPlan.next(first, true, false, 200, true))
        assertEquals(OfflineCommentStreamPlan.Step.Root(20), OfflineCommentStreamPlan.next(first, true, false, 200, false))
        val replies = first.copy(rows = first.rows + row("child", "top"), replyCursors = mapOf("top" to OfflineCommentData.ReplyCursor(20, true)))
        assertEquals(OfflineCommentStreamPlan.Step.Replies("top", 20), OfflineCommentStreamPlan.next(replies, true, false, 200, true))
        val endReply = replies.copy(replyCursors = mapOf("top" to OfflineCommentData.ReplyCursor(20, false)))
        assertEquals(OfflineCommentStreamPlan.Step.Root(20), OfflineCommentStreamPlan.next(endReply, true, false, 200, true))
    }
    @Test fun configuredSharedBudgetEndsWithoutAPageButtonOrInfiniteRepeat() {
        assertEquals(OfflineCommentStreamPlan.Step.Limit, OfflineCommentStreamPlan.next(snapshot(), true, false, 1, true, OfflineCommentBudget.Quotas(1, 0, 0)))
        val end = snapshot().copy(hasMore = false, nextCursor = null,
            replyCursors = mapOf("top" to OfflineCommentData.ReplyCursor(null, false)))
        assertEquals(OfflineCommentStreamPlan.Step.End, OfflineCommentStreamPlan.next(end, true, false, 200, true))
        assertEquals(OfflineCommentStreamPlan.Step.Root(0), OfflineCommentStreamPlan.next(null, true, false, 200, true))
    }
    @Test fun hittingRootQuotaStillAllowsRepliesWithoutBlockingAnotherRootBeforeItsQuota() {
        val limits = OfflineCommentBudget.Quotas(2, 10, 1)
        val first = snapshot().copy(rows = listOf(row("top").copy(replyCount = 10), row("r1", "top")))
        assertEquals(OfflineCommentStreamPlan.Step.Root(20), OfflineCommentStreamPlan.next(first, true, false, 2, true, limits))
        val second = first.copy(rows = first.rows + row("other").copy(replyCount = 2))
        assertEquals(OfflineCommentStreamPlan.Step.Replies("other", 0), OfflineCommentStreamPlan.next(second, true, false, 2, true, limits))
        val capped = second.copy(rows = second.rows + row("r2", "other"))
        assertEquals(OfflineCommentStreamPlan.Step.Limit, OfflineCommentStreamPlan.next(capped, true, false, 2, true, limits))
    }


    @Test fun nestedRepliesCountAgainstAThreadButDoNotInflateDirectReplies() {
        val rows = listOf(row("a").copy(replyCount = 2), row("b"), row("one","a"), row("nested","one"))
        val limits = OfflineCommentBudget.Quotas(2, 4, 3)
        val replies = limits.indexReplies(rows)
        assertEquals(1, replies.directCount("a"))
        assertEquals(2, replies.threadCount("a"))
        assertEquals(OfflineCommentStreamPlan.Step.Replies("a", 0),
            OfflineCommentStreamPlan.next(snapshot().copy(rows = rows), true, false, 2, true, limits))
        assertFalse(limits.copy(perThread = 2).indexReplies(rows).acceptsReplies("a"))
        assertTrue(limits.copy(perThread = 2).indexReplies(rows).acceptsReplies("b"))
        assertFalse(limits.copy(replies = 2).indexReplies(rows).acceptsReplies("b"))
    }

    @Test fun replyIndexMatchesOneOffChecksAcrossLimitsOrdersAndMalformedRows() {
        val rows = listOf(row("a"), row("b"), row("c"), row("1","a"), row("2","1"),
            row("3","2"), row("4","3"), row("5","4"), row("6","b"), row("7","absent"),
            row("8","9"), row("9","8"), row("10").copy(depth = 1))
        for (total in listOf(0, 1, 6, 10, 11)) for (thread in listOf(0, 1, 3, 6)) {
            val limits = OfflineCommentBudget.Quotas(3, total, thread)
            for (selection in listOf(rows, rows.reversed(), rows.take(6), emptyList())) {
                val index = limits.indexReplies(selection)
                for (root in listOf("a", "b", "c", "absent")) {
                    assertEquals(selection.count { it.parentId == root }, index.directCount(root))
                    assertEquals(limits.threadCount(selection, root), index.threadCount(root))
                    assertEquals(limits.acceptsReplies(selection, root), index.acceptsReplies(root))
                }
            }
        }
    }

    @Test fun lastRootRemainsReachableAtTheLargestCommentLimit() {
        val roots = (1..2500).map { row(it.toString()) }
        val value = snapshot().copy(rows = roots.dropLast(1) + roots.last().copy(replyCount = 1))
        assertEquals(OfflineCommentStreamPlan.Step.Replies("2500", 0),
            OfflineCommentStreamPlan.next(value, true, false, 2500, true))
        assertEquals(OfflineCommentStreamPlan.Step.Limit,
            OfflineCommentStreamPlan.next(value.copy(rows = roots), true, false, 2500, true))
    }
}
