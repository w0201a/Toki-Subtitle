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

    @Test fun engineAndDashFallbackUseTheOrdinaryListWithoutChangingHdrPolicy() {
        val scope = HdrSelectionScope()
        val source = Any()
        val first = 1 to 2400
        val second = 0 to 2400
        val normal = mutableListOf(first, second)
        fun rates() = scope.call?.candidates(source, normal) { it.first } ?: normal
        scope.selectingDash(true, source) {
            assertSame(second, rates().single())
            assertEquals(1, scope.call!!.filteredReads)
            assertTrue(scope.call!!.candidatesOnly)
            assertFalse(scope.gate(false))
            assertTrue(scope.gate(true))
            assertEquals(0, scope.call!!.gateReads)
        }
        assertSame(normal, rates())
        assertEquals(listOf(first, second), normal)
    }

    @Test fun nestedPreloadDoesNotOverwriteTheOuterPlayerPolicyOrAnotherVideo() {
        val scope = HdrSelectionScope()
        val first = Any()
        val second = Any()
        val mixed = listOf(2, 0)
        fun rates(owner: Any) = scope.call!!.candidates(owner, mixed) { it }
        scope.selecting(true) { outer ->
            outer.source = first
            assertTrue(scope.gate(false))
            scope.selectingDash(true, second) {
                assertFalse(scope.gate(false))
                assertSame(mixed, rates(first))
                assertEquals(listOf(0), rates(second))
                scope.selectingDash(false, second) { assertSame(mixed, rates(second)) }
                assertEquals(listOf(0), rates(second))
            }
            assertSame(outer, scope.call)
            assertTrue(scope.gate(false))
            assertSame(mixed, rates(second))
            assertEquals(listOf(0), rates(first))
        }
        assertNull(scope.call)
    }

    @Test fun videoModelBuilderDoesNotModifyOriginalVideoOrAudioLists() {
        val scope = HdrSelectionScope()
        val video = Any()
        val original = mutableListOf(1, 2, 0, 0)
        val audio = listOf(1, 0)
        scope.selectingDash(true, video) {
            val call = scope.call!!
            val copy = call.candidates(video, original) { it }
            assertEquals(listOf(0, 0), copy)
            (copy as MutableList).clear()
            assertEquals(listOf(1, 2, 0, 0), original)
            assertSame(audio, call.candidates(Any(), audio) { it })
            assertFalse(scope.gate(false))
        }
        assertNull(scope.call)
    }

    private data class Rate(val hdr: Int, val gear: String)
    private val hdr = Rate(1, "hd")
    private val sdr = Rate(0, "hd")
    private val low = Rate(0, "sd")
    private val model = Any()
    private val mixed = listOf(hdr, sdr, low)

    @Test fun manualResolutionKeepsSdrAtTheSameGearAndPreservesTheInputSize() {
        val scope = HdrSelectionScope()
        scope.selectingDash(true, model) {
            // The native caller compares the original size to the distinct result.
            val selected = scope.call!!.candidates(model, mixed) { it.hdr }.distinctBy { it.gear }
            assertEquals(listOf(sdr, low), selected)
            assertEquals(3, mixed.size)
        }
    }

    @Test fun dashExplicitRowsTakePriorityAndNullUsesOnlyTheVideoFallback() {
        val scope = HdrSelectionScope()
        fun type(rate: Any?) = (rate as? Rate)?.hdr
        assertEquals(listOf(sdr, low), scope.dashVideo(true, model, mixed, { error("unexpected fallback") }, ::type))
        var reads = 0
        assertEquals(listOf(sdr, low), scope.dashVideo(true, model, null, {
            assertSame(model, it)
            reads++
            mixed
        }, ::type))
        assertEquals(1, reads)
        val empty = emptyList<Rate>()
        assertSame(empty, scope.dashVideo(true, model, empty, { reads++; mixed }, ::type))
        assertEquals(1, reads)
        assertEquals(listOf(hdr, sdr, low), mixed)
    }

    @Test fun dashUnknownDisabledOrUnavailableRetainsOriginalArguments() {
        val scope = HdrSelectionScope()
        val invalid = listOf(sdr, null, hdr)
        var reads = 0
        fun fallback(m: Any): List<*> { reads++; return mixed }
        assertNull(scope.dashVideo(false, model, null, ::fallback) { 0 })
        assertNull(scope.dashVideo(true, null, null, ::fallback) { 0 })
        assertSame(invalid, scope.dashVideo(true, model, invalid, ::fallback) { (it as? Rate)?.hdr })
        assertSame(mixed, scope.dashVideo(true, model, mixed, ::fallback) { throw IllegalArgumentException() })
        assertEquals(0, reads)
        assertNull(scope.dashVideo(true, model, null, { throw IllegalStateException() }) { 0 })
        assertNull(scope.dashVideo(true, model, null, { listOf(hdr, hdr) }) { 1 })
    }

    private fun HdrSelectionScope.Call.forced(gate: Boolean = true, nativeOff: Boolean = false) {
        source = model
        noteGate(gate)
        notePolicy(nativeOff)
        ordinaryRead(model, mixed, candidates(model, mixed) { it.hdr })
    }

    @Test fun forcedProgressiveWriteIsTemporaryAndDisableGetsTheOriginalRates() {
        val scope = HdrSelectionScope()
        var saved = mixed
        scope.selecting(true) { call ->
            call.forced()
            val copy = arrayListOf(sdr, low)
            if (!call.temporaryWrite(model, copy)) saved = copy
            assertFalse(call.temporaryWrite(model, copy))
        }
        scope.selecting(false) { call ->
            call.source = model
            assertSame(mixed, call.candidates(model, saved) { it.hdr })
        }
    }

    @Test fun nativeSdrBranchesAndUnrelatedWritesStillRun() {
        HdrSelectionScope().selecting(true) { call ->
            val copy = arrayListOf(sdr, low)
            call.forced(gate = false)
            assertFalse(call.temporaryWrite(model, copy))
            call.forced(nativeOff = true)
            assertFalse(call.temporaryWrite(model, copy))
            call.forced()
            assertFalse(call.temporaryWrite(Any(), copy))
            call.forced()
            assertFalse(call.temporaryWrite(model, arrayListOf(low, sdr)))
            call.forced()
            assertFalse(call.temporaryWrite(model, arrayListOf(sdr.copy(), low)))
            call.forced()
            assertFalse(call.temporaryWrite(model, arrayListOf(sdr)))
            call.forced()
            call.ordinaryRead(model, mixed, mixed)
            assertFalse(call.temporaryWrite(model, copy))
        }
    }

    @Test fun nestedSelectionAndExceptionDoNotStealPendingWrite() {
        val scope = HdrSelectionScope()
        scope.selecting(true) { outer ->
            outer.forced()
            assertThrows(IllegalStateException::class.java) {
                scope.selectingDash(true, model) {
                    assertFalse(scope.call!!.temporaryWrite(model, arrayListOf(sdr, low)))
                    throw IllegalStateException()
                }
            }
            assertTrue(outer.temporaryWrite(model, arrayListOf(sdr, low)))
        }
        assertNull(scope.call)
    }
}
