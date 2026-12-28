package io.github.meiyongai.toki.subtitle.ui.screen

import org.junit.Assert.*
import org.junit.Test

class HostPermissionPolicyTest {
    @Test fun rootWinsEvenWithAnAuthorizedBridge() {
        assertEquals(ShellAccess.SU_REQUESTABLE, permissionRoute(true, true, ShellAccess.ADB))
        assertEquals(ShellAccess.SU_REQUESTABLE, permissionRoute(true, false, ShellAccess.MISSING))
        assertFalse(ShellAccess.SU_REQUESTABLE.authorized)
        assertFalse(ShellAccess.SU_DENIED.authorized)
        assertTrue(ShellAccess.SU_GRANTED.authorized)
        assertFalse(ShellAccess.ROOT.direct)
        assertTrue(ShellAccess.ROOT.authorized)
    }

    @Test fun shizukuAloneIsNeverPatchEvidence() {
        for (bridge in listOf(ShellAccess.ROOT, ShellAccess.ADB, ShellAccess.REQUESTABLE,
            ShellAccess.OFFLINE, ShellAccess.DENIED, ShellAccess.MISSING, ShellAccess.UNSUPPORTED)) {
            assertEquals(ShellAccess.HIDDEN, permissionRoute(false, false, bridge))
            assertEquals(bridge, permissionRoute(false, true, bridge))
        }
    }

    @Test fun onlyForegroundStandaloneCanPromptAndDenialRequiresExplicitRetry() {
        val gate = PermissionGate()
        for (status in ShellAccess.entries - setOf(ShellAccess.REQUESTABLE, ShellAccess.SU_REQUESTABLE, ShellAccess.SU_DENIED)) {
            assertFalse(gate.claim(status, true, true, manual = true))
        }
        for (status in listOf(ShellAccess.REQUESTABLE, ShellAccess.SU_REQUESTABLE)) {
            assertFalse(gate.claim(status, true, false))
            assertFalse(gate.claim(status, false, true))
            assertTrue(gate.claim(status, true, true))
            assertFalse(gate.claim(status, true, true, manual = true))
            gate.finish()
            repeat(5) { assertFalse(gate.claim(status, true, true)) }
            assertTrue(gate.claim(status, true, true, manual = true))
            gate.finish()
        }
        assertFalse(gate.claim(ShellAccess.SU_DENIED, true, true))
        assertTrue(gate.claim(ShellAccess.SU_DENIED, true, true, manual = true))
    }

    @Test fun probeOnlyAcceptsSuccessfulUidZeroAndNeverRunsAHostAction() {
        assertTrue(rootIdentity(0, "0\n"))
        assertFalse(rootIdentity(1, "0"))
        assertFalse(rootIdentity(0, "2000"))
        assertFalse(rootIdentity(0, ""))
        assertFalse(rootIdentity(0, "0\n1"))
    }
}
