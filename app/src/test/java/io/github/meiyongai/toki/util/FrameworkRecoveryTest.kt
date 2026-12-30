package io.github.meiyongai.toki.subtitle.util

import io.github.meiyongai.toki.subtitle.util.FrameworkLink.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class FrameworkRecoveryTest {
    private fun cycles(vararg states: FrameworkLink): Int = runBlocking {
        var retries = 0
        recoverFrameworkWhileVisible(flowOf(*states), pause = {}, retry = { retries++ })
        retries
    }

    @Test fun initialConnectionHasItsOwnRetryBudget() {
        assertEquals(0, cycles(OFFLINE, MANAGER_PENDING, MANAGER_SYNCED))
        assertEquals(0, cycles(OFFLINE, OFFLINE))
    }

    @Test fun lostBinderOrLostDeliveryCanRecoverWithoutLeavingTheScreen() {
        assertEquals(1, cycles(MANAGER_SYNCED, OFFLINE))
        assertEquals(1, cycles(MANAGER_SYNCED, MANAGER_PENDING))
    }

    @Test fun repeatedFailuresCannotCreateAnEndlessPullLoop() {
        assertEquals(1, cycles(MANAGER_SYNCED, OFFLINE, OFFLINE, MANAGER_PENDING, MANAGER_SYNCED, OFFLINE))
    }

    @Test fun otherFrameworkAndRetiredBinderNeverTriggerPull() {
        assertEquals(0, cycles(OTHER, OFFLINE))
        assertEquals(0, cycles(MANAGER_SYNCED, OTHER, OFFLINE))
        val connection = FrameworkServiceConnection()
        val first = Any()
        val second = Any()
        connection.bind(first) {}
        connection.bind(second) {}
        connection.died(first) { fail("stale death") }
        assertSame(second, connection.currentService())
        connection.died(second) {}
        assertNull(connection.currentService())
    }

    @Test fun timelyRecoveryCancelsDelayedRetry() = runBlocking {
        var started = 0
        recoverFrameworkWhileVisible(flowOf(MANAGER_SYNCED, OFFLINE, MANAGER_SYNCED),
            pause = { started++; awaitCancellation() }, retry = { fail("service is healthy") })
        assertEquals(1, started)
    }

    @Test fun leavingForegroundCancelsPendingRetry() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val job = launch {
            recoverFrameworkWhileVisible(flow { emit(MANAGER_SYNCED); emit(OFFLINE); awaitCancellation() },
                pause = { started.complete(Unit); awaitCancellation() }, retry = { fail("background retry") })
        }
        withTimeout(3000) { started.await() }
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
    }
}
