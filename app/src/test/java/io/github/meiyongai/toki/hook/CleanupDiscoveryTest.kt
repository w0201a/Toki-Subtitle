package io.github.meiyongai.toki.subtitle.hook

import io.github.meiyongai.toki.subtitle.provider.ConfigSnapshot
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class CleanupDiscoveryTest {
    @After fun reset() = CleanupDiscovery.clear()

    class Tree(@JvmField var structure: Map<String, Set<String>>? = null)

    private class MemoryHistory(var saved: String? = null) : CleanupDiscovery.History {
        var pending: Runnable? = null
        var writes = 0
        override fun read() = saved
        override fun save(value: String?) { writes++; saved = value }
        override fun schedule(task: Runnable) { check(pending == null); pending = task }
        override fun cancel(task: Runnable) { if (pending === task) pending = null }
        fun flush() { val task = checkNotNull(pending); pending = null; task.run() }
    }

    @Test fun oneOffPageEntriesSurviveRestartAndDuplicateEventsDoNotWriteAgain() {
        val store = MemoryHistory()
        CleanupDiscovery.attach(store, true)
        repeat(10) { CleanupDiscovery.record("search", "suggestion_tile") }
        CleanupDiscovery.record("inbox", "guide_row")
        store.flush()
        assertEquals(1, store.writes)
        CleanupDiscovery.clear()
        assertTrue(CleanupDiscovery.snapshot().isEmpty())
        CleanupDiscovery.attach(store, true)
        assertEquals(listOf("search:suggestion_tile", "inbox:guide_row"), CleanupDiscovery.snapshot())
        CleanupDiscovery.record("inbox", "guide_row")
        assertNull(store.pending)
        assertEquals(1, store.writes)
    }

    @Test fun temporaryConfigurationLossPreservesHistoryButExplicitOffClearsPendingAndSavedRows() {
        val store = MemoryHistory()
        CleanupDiscovery.attach(store, true)
        CleanupDiscovery.record("side", "rare_button")
        CleanupDiscovery.configure(null)
        assertTrue(CleanupDiscovery.snapshot().isEmpty())
        assertNull(store.pending)
        CleanupDiscovery.record("search", "unavailable")
        CleanupDiscovery.configure(true)
        assertEquals(listOf("side:rare_button"), CleanupDiscovery.snapshot())
        CleanupDiscovery.record("inbox", "later")
        val delayed = checkNotNull(store.pending)
        CleanupDiscovery.configure(false)
        delayed.run()
        CleanupDiscovery.record("inbox", "disabled")
        assertNull(store.saved)
        assertNull(store.pending)
        CleanupDiscovery.configure(true)
        assertTrue(CleanupDiscovery.snapshot().isEmpty())
    }

    @Test fun diskAndRemoteRowsAreValidatedBeforeUseAndBoundedPerSection() {
        val rows = listOf("inbox:person_123456", "search:a:b", "search:two words", "inbox:中文",
            "profile:cell_0", "top:", "search:tile", "search:tile") + List(48) { "inbox:row_$it" }
        val expected = listOf("search:tile") + List(32) { "inbox:row_$it" }
        assertEquals(expected, CleanupDiscovery.parse(rows))
        val store = MemoryHistory(rows.joinToString("\n"))
        CleanupDiscovery.attach(store, true)
        assertEquals(expected, CleanupDiscovery.snapshot())
        assertTrue(CleanupDiscovery.decode("x".repeat(24000)).isEmpty())
        CleanupDiscovery.clear()
        CleanupDiscovery.attach(store, false)
        assertNull(store.saved)
    }

    @Test fun refreshReadsLateAndMutableStructuresAndClearForgetsTheModel() {
        val tree = Tree()
        val field = Tree::class.java.getField("structure")
        CleanupDiscovery.observeSide(tree, field, null)
        assertTrue(CleanupDiscovery.snapshot().isEmpty())
        val children = linkedSetOf("right_digg", "right_comment", "right_remix")
        tree.structure = mapOf("feed" to children)
        assertEquals(listOf("side:right_remix"), CleanupDiscovery.snapshot())
        children.add("right_shop")
        assertEquals(listOf("side:right_remix", "side:right_shop"), CleanupDiscovery.snapshot())
        CleanupDiscovery.clear()
        assertTrue(CleanupDiscovery.snapshot().isEmpty())
        assertEquals(4, tree.structure?.get("feed")?.size)
    }

    @Test fun constructorOnlyFallbackAndBoundedWeakObservations() {
        fun branch(key: String) = mapOf("feed" to setOf("like", "share", key))
        CleanupDiscovery.observeSide(null, null, branch("instant"))
        val models = List(9) { Tree() }
        for (model in models) CleanupDiscovery.observeSide(model, Tree::class.java.getField("structure"), null)
        models.first().structure = branch("expired")
        models.last().structure = branch("current")
        assertEquals(listOf("side:instant", "side:current"), CleanupDiscovery.snapshot())
    }

    @Test fun diagnosticsUseTheSameStandaloneSwitchAndTolerateChildHooks() {
        val active = ConfigSnapshot(mapOf(CleanupDiscovery.ENABLED to true))
        assertTrue(HostFeaturePlan.enabled("LayoutCleanupHook", active))
        assertTrue(HostFeaturePlan.enabled("SharePanelCleanupHook", active))
        assertTrue(HostFeaturePlan.enabled("PageCleanupHook", active))
        assertFalse(HostFeaturePlan.enabled("LayoutSideDiscovery", active))
        assertFalse(HostFeaturePlan.enabled("LayoutCleanupHook", ConfigSnapshot(emptyMap())))
    }

    @Test fun detectionCanRunAloneWithoutSelectingAnyHidingRule() {
        val idle = ConfigSnapshot(emptyMap())
        val active = ConfigSnapshot(mapOf(CleanupDiscovery.ENABLED to true))
        assertTrue(active.hasEnabledFeatures())
        assertEquals(setOf("LayoutCleanupHook", "SharePanelCleanupHook", "PageCleanupHook"), HostFeaturePlan(active).features)
        assertTrue(HostFeaturePlan(idle).liveCandidates(active).containsAll(HostFeaturePlan(active).features))
        assertFalse(HostFeaturePlan(active).apply(idle).boolean(CleanupDiscovery.ENABLED))
    }
    @Test fun identifiersAreBoundedAndDeduplicatedPerArea() {
        repeat(2) { for (area in CleanupDiscovery.areas) CleanupDiscovery.record(area, if (area == "profile") "cell_3" else "new_tab") }
        assertEquals(8, CleanupDiscovery.snapshot().size)
        repeat(100) { CleanupDiscovery.record("share", "future_$it") }
        val rows = CleanupDiscovery.snapshot()
        assertEquals(39, rows.size)
        assertTrue("share:future_99" in rows)
        assertFalse("share:future_0" in rows)
        assertTrue("top:new_tab" in rows)
    }
    @Test fun neverSanitizePrivateOrMissingInputIntoAUsableEntry() {
        for (v in listOf(null, "", " ", "two words", "https://invalid", "a@b", "user_123456", "a".repeat(81), "中文")) {
            CleanupDiscovery.record("top", v)
        }
        CleanupDiscovery.record("profile", "cell_0001")
        CleanupDiscovery.record("other", "abc")
        assertTrue(CleanupDiscovery.snapshot().isEmpty())
        assertEquals(listOf("bottom:tab"), CleanupDiscovery.parse(listOf("bottom:tab","share:","side:a:b","profile:cell_0")))
    }
    @Test fun firstProfileBatchIsBaselineAndLaterMenuNumbersAreNew() {
        val first = CleanupDiscovery.withProfileBaseline(emptySet(), listOf("profile:cell_5", "top:games"))
        assertEquals(setOf("profile:cell_5"), first)
        assertEquals(first, CleanupDiscovery.withProfileBaseline(first, listOf("profile:cell_9")))
    }
    @Test fun shareReadsOneKeyPerItemEvenWhenFilteringAndRetainsUnknownItems() {
        var calls = 0
        val observed = mutableListOf<String?>()
        val state = ShareListBindings({ calls++; it as? String }, { _, _ -> }, knownKeys = setOf("copy"), discover = { observed.add(it) })
        val source = listOf("copy", null, "future")
        assertSame(source, state.incoming(Any(), source))
        state.configure(setOf("copy"))
        calls = 0
        observed.clear()
        assertEquals(listOf(null, "future"), state.incoming(Any(), source))
        assertEquals(3, calls)
        assertEquals(listOf("future"), observed)
        state.close()
    }
}
