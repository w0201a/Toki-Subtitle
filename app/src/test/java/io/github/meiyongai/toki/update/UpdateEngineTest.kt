package io.github.meiyongai.toki.subtitle.update

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class UpdateEngineTest {
    private class Store(var state: UpdateState = UpdateState()) : UpdateStateStore {
        var failWrite = false
        override fun read() = state
        override fun write(state: UpdateState) { check(!failWrite); this.state = state }
    }
    private val installed = ReleaseVersion(2, 1, 23)
    private fun release(patch: Int = 24) = AppRelease(ReleaseVersion(2, 1, patch), "v2.1.$patch", "Features\nBug fixes")
    @Test fun everyOpeningChecksAgainAcrossForegroundAndProcessRecreation() {
        val store = Store(); var calls = 0
        val source = ReleaseSource { calls++; null }
        val engine = UpdateEngine(installed, store, source)
        repeat(3) { assertEquals(UpdateResult.UpToDate, engine.check(false)) }
        assertEquals(UpdateResult.UpToDate, UpdateEngine(installed, store, source).check(false))
        assertEquals(4, calls)
    }
    @Test fun legacyMonthlyDeadlineAndOldNotificationDoNotMuteTheRelease() {
        val item = release()
        val store = Store(UpdateState(Long.MAX_VALUE, item, item.version))
        val engine = UpdateEngine(installed, store, ReleaseSource { item })
        assertEquals(UpdateResult.Available(item), engine.check(false))
        assertTrue(engine.claimNotice(item, false))
        assertEquals(UpdateState(pending = item), store.state)
    }
    @Test fun automaticFailureAllowsAnotherAutomaticCheckOnNextEntry() {
        var calls = 0
        val engine = UpdateEngine(installed, Store(), ReleaseSource { if (++calls == 1) error("offline"); release() })
        assertEquals(UpdateResult.Failed, engine.check(false))
        assertEquals(UpdateResult.Available(release()), engine.check(false))
        assertEquals(2, calls)
    }
    @Test fun noUpdateOrOlderReleaseNeverReturnsAvailable() {
        for (item in listOf(null, AppRelease(installed, "v2.1.23", ""), release(22))) {
            val engine = UpdateEngine(installed, Store(), ReleaseSource { item })
            assertEquals(UpdateResult.UpToDate, engine.check(false))
        }
    }
    @Test fun closeDoesNotPersistSuppressionAndEachCheckIsConsumedOnce() {
        val item = release(); val store = Store()
        repeat(2) {
            val engine = UpdateEngine(installed, store, ReleaseSource { item })
            assertEquals(UpdateResult.Available(item), engine.check(false))
            assertTrue(engine.claimNotice(item, false))
            assertFalse(engine.claimNotice(item, false))
            assertNull(store.state.ignored)
        }
    }
    @Test fun ignoreOnlyThisVersionAndCheckAgainForNewerReleases() {
        val store = Store(); var current = release(); var calls = 0
        val source = ReleaseSource { calls++; current }
        val host = UpdateEngine(installed, store, source)
        val app = UpdateEngine(installed, store, source)
        host.check(false)
        assertTrue(host.claimNotice(current, false))
        assertTrue(app.ignoreVersion(current.version))
        assertEquals(UpdateResult.NotDue, host.check(false))
        assertFalse(host.claimNotice(current, false))
        current = release(25)
        assertEquals(UpdateResult.Available(current), app.check(false))
        assertTrue(app.claimNotice(current, false))
        assertEquals(3, calls)
    }
    @Test fun manualCheckCanRedisplayIgnoredVersionWithoutClearingPreference() {
        val store = Store(); val item = release()
        val engine = UpdateEngine(installed, store, ReleaseSource { item })
        engine.check(false); assertTrue(engine.ignore(item))
        assertEquals(UpdateResult.Available(item), engine.check(true))
        assertTrue(engine.claimNotice(item, true))
        assertEquals(UpdateResult.NotDue, engine.check(false))
    }
    @Test fun newerReleaseCannotBeMutedByStaleButton() {
        val store = Store(); var current = release()
        val engine = UpdateEngine(installed, store, ReleaseSource { current })
        engine.check(false); current = release(25); engine.check(false)
        assertFalse(engine.ignore(release()))
        assertFalse(engine.ignoreVersion(installed))
        assertTrue(engine.claimNotice(current, false))
        assertNull(store.state.ignored)
    }
    @Test fun ignoredDuringAnotherRequestIsRespected() {
        val store = Store(UpdateState(pending = release()))
        val host = UpdateEngine(installed, store, ReleaseSource { release() })
        val app = UpdateEngine(installed, store, ReleaseSource { assertTrue(host.ignore(release())); release() })
        assertEquals(UpdateResult.NotDue, app.check(false))
        assertFalse(app.claimNotice(release(), false))
    }
    @Test fun ignoredAfterFetchPreventsAnotherFrontEndClaim() {
        val store = Store(); val source = ReleaseSource { release() }
        val first = UpdateEngine(installed, store, source)
        first.check(false)
        assertTrue(UpdateEngine(installed, store, source).ignore(release()))
        assertFalse(first.claimNotice(release(), false))
    }
    @Test fun installingTheOfferedVersionClearsOldPendingNotice() {
        val store = Store(UpdateState(Long.MAX_VALUE, release(), installed))
        val engine = UpdateEngine(release().version, store, ReleaseSource { release() })
        assertEquals(UpdateResult.UpToDate, engine.check(false))
        assertFalse(engine.claimNotice(release(), true))
        assertNull(store.state.pending)
    }
    @Test fun failedPersistenceNeverOffersUnconfirmedMetadata() {
        val store = Store().apply { failWrite = true }
        val engine = UpdateEngine(installed, store, ReleaseSource { release() })
        assertEquals(UpdateResult.Failed, engine.check(false))
        assertFalse(engine.claimNotice(release(), false))
        assertNull(store.state.pending)
    }
    @Test fun failedIgnoreDoesNotPretendToMute() {
        val store = Store()
        val engine = UpdateEngine(installed, store, ReleaseSource { release() })
        engine.check(false); store.failWrite = true
        assertFalse(engine.ignore(release()))
        assertNull(store.state.ignored)
        assertEquals(UpdateResult.Available(release()), engine.check(false))
    }
    @Test fun failedRefreshInvalidatesUndeliveredOldOffer() {
        var calls = 0
        val engine = UpdateEngine(installed, Store(), ReleaseSource { if (++calls > 1) error("offline"); release() })
        engine.check(false)
        assertEquals(UpdateResult.Failed, engine.check(false))
        assertFalse(engine.claimNotice(release(), false))
    }
    @Test fun successfulRecheckClearsWithdrawnOfferAndKeepsExplicitChoice() {
        for (latest in listOf(null, release(23), release(22))) {
            val store = Store(UpdateState(pending = release(), ignored = release().version))
            val engine = UpdateEngine(installed, store, ReleaseSource { latest })
            assertEquals(UpdateResult.UpToDate, engine.check(true))
            assertNull(store.state.pending)
            assertEquals(release().version, store.state.ignored)
            assertFalse(engine.claimNotice(release(), true))
        }
    }
    @Test fun concurrentChecksDoNotQueueExtraNetworkCalls() {
        val entered = CountDownLatch(1); val finish = CountDownLatch(1); val calls = AtomicInteger()
        val engine = UpdateEngine(installed, Store(), ReleaseSource { calls.incrementAndGet(); entered.countDown(); check(finish.await(5, TimeUnit.SECONDS)); null })
        val thread = Thread { engine.check(false) }; thread.start(); assertTrue(entered.await(5, TimeUnit.SECONDS))
        try { assertEquals(UpdateResult.Busy, engine.check(false)); assertEquals(UpdateResult.Busy, engine.check(true)) }
        finally { finish.countDown(); thread.join(5_000) }
        assertEquals(1, calls.get()); assertFalse(thread.isAlive)
    }
    @Test fun lateAutomaticResultCannotEraseOrReviveAReleaseAfterManualCheck() {
        for (manual in listOf(null, release(25))) {
            val store = Store()
            val newer = UpdateEngine(installed, store, ReleaseSource { manual })
            val older = UpdateEngine(installed, store, ReleaseSource {
                // The newer request wins even if an earlier response arrives last.
                val result = newer.check(true)
                if (manual == null) assertEquals(UpdateResult.UpToDate, result)
                else assertEquals(UpdateResult.Available(manual), result)
                if (manual == null) release() else null
            })
            assertEquals(UpdateResult.Busy, older.check(false))
            assertEquals(manual, store.state.pending)
            assertFalse(older.claimNotice(release(), false))
        }
    }
}
