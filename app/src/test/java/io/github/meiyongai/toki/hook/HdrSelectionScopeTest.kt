package io.github.meiyongai.toki.subtitle.hook

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class HdrSelectionScopeTest {
    @Test fun dashOnlyPostProvidesRealSdrOnEachPassAndLeavesTheHostListIntact() {
        val scope = HdrSelectionScope()
        val post = Any()
        val hdr = 1 to 1800
        val sdr = 0 to 1800
        val second = 0 to 1200
        val dash = listOf(hdr, sdr, second)
        val audio = listOf(1 to 128, 0 to 96)
        fun rates() = scope.call?.candidates(post, dash) { it.first } ?: dash
        assertSame(dash, rates())
        scope.selectingDash(true, post) {
            assertEquals(listOf(sdr, second), rates())
            assertSame(audio, scope.call!!.candidates(Any(), audio) { it.first })
            scope.selectingDash(true, post) {
                val local = rates() as MutableList
                local.removeAt(0)
                assertEquals(listOf(second), local)
            }
            assertSame(sdr, rates().first { it.second == 1800 })
            assertEquals(listOf(hdr, sdr, second), dash)
        }
        assertSame(dash, rates())
        assertNull(scope.call)
    }

    @Test fun disabledOrUnrelatedDashSelectionCannotInheritTheOuterFilter() {
        val scope = HdrSelectionScope()
        val source = Any()
        val mixed = listOf(2, 0)
        fun read() = scope.call!!.candidates(source, mixed) { it }
        scope.selectingDash(true, source) {
            scope.selectingDash(false, source) { assertSame(mixed, read()) }
            scope.selectingDash(true, Any()) { assertSame(mixed, read()) }
            scope.selectingDash(true, null) { assertSame(mixed, read()) }
            assertEquals(listOf(0), read())
        }
        scope.selectingDash(false, source) { assertSame(mixed, read()) }
    }

    @Test fun dashCancellationAndHdrOnlyNeverDiscardTheLastPlayableSource() {
        val scope = HdrSelectionScope()
        val source = Any()
        var held: HdrSelectionScope.Call? = null
        assertThrows(IllegalStateException::class.java) {
            scope.selectingDash(true, source) {
                held = scope.call
                for (items in listOf(listOf(1, 2), listOf(0), listOf(0, null), listOf(-1, 1, 0))) {
                    assertSame(items, held!!.candidates(source, items) { it })
                }
                error("cancel")
            }
        }
        assertNull(held!!.source)
        assertNull(scope.call)
    }

    @Test fun earlyRateReadsPreferRealSdrCandidatesOnlyInsideTheirOwnSelection() {
        val source = Any()
        val scope = HdrSelectionScope()
        val mixed = mutableListOf(1 to "high", 0 to "regular", 2 to "other", 0 to "second")
        scope.selecting(true) { call ->
            call.source = source
            assertSame(mixed, call.candidates(Any(), mixed) { it.first })
            val filtered = call.candidates(source, mixed) { it.first }
            assertEquals(listOf(0 to "regular", 0 to "second"), filtered)
            assertSame(mixed[1], filtered[0])
            assertEquals(4, mixed.size)
            assertEquals(1, call.filteredReads)
            assertEquals(0, call.policyReads)
            scope.selecting(false) { nested ->
                nested.source = source
                assertSame(mixed, nested.candidates(source, mixed) { it.first })
            }
            assertSame(call, scope.call)
        }
        assertNull(scope.call)
    }

    @Test fun onlyHdrUnknownEmptyOrSdrOnlyRetainTheNativeList() {
        val source = Any()
        HdrSelectionScope().selecting(true) { call ->
            call.source = source
            for (list in listOf(emptyList(), listOf(1), listOf(1, 2), listOf(0, 0),
                listOf(null, 0, 1), listOf(-1, 0, 1), List(257) { it % 2 })) {
                assertSame(list, call.candidates(source, list) { it })
            }
            assertEquals(0, call.filteredReads)
        }
    }

    @Test fun unrelatedGetterReadsAndDisabledSelectionKeepNativeDecision() {
        val scope = HdrSelectionScope()
        assertFalse(scope.gate(false)); assertTrue(scope.gate(true)); assertNull(scope.call)
        scope.selecting(false) { call ->
            assertFalse(scope.gate(false)); assertTrue(scope.gate(true))
            assertEquals(2, call.gateReads)
        }
        assertNull(scope.call)
    }
    @Test fun onlyEnabledSynchronousSelectionCanBypassTheOuterGate() {
        val scope = HdrSelectionScope()
        scope.selecting(true) { call ->
            assertSame(call, scope.call); assertTrue(scope.gate(false))
            assertTrue(HdrPlaybackHook.requestedOff(false, call.disabled))
        }
        assertFalse(scope.gate(false)); assertNull(scope.call)
    }
    @Test fun nestedDecisionsAndExceptionsRestoreThePreviousScope() {
        val scope = HdrSelectionScope()
        scope.selecting(true) { outer ->
            assertThrows(IllegalArgumentException::class.java) {
                scope.selecting(false) { assertFalse(scope.gate(false)); throw IllegalArgumentException() }
            }
            assertSame(outer, scope.call); assertTrue(scope.gate(false))
        }
        assertNull(scope.call)
        assertThrows(IllegalStateException::class.java) { scope.selecting(true) { throw IllegalStateException() } }
        assertFalse(scope.gate(false))
    }
    @Test fun playerThreadScopesCannotLeakIntoOtherThreads() {
        val scope = HdrSelectionScope(); val executor = Executors.newSingleThreadExecutor()
        try {
            scope.selecting(true) {
                assertFalse(executor.submit<Boolean> { scope.gate(false) }.get(5, TimeUnit.SECONDS))
                assertTrue(scope.gate(false))
            }
        } finally { executor.shutdownNow() }
    }
}
