package io.github.meiyongai.toki.subtitle.ui.screen

import io.github.meiyongai.toki.subtitle.ui.screen.HostPackageMode.*
import org.junit.Assert.*
import org.junit.Test

class RootlessHostCheckTest {
    @Test fun managerAloneCannotLoadAPlainPackage() {
        for (selected in listOf(null, false, true))
            assertEquals(RootlessIssue.MISSING_LOADER, rootlessIssue(NO_LSPATCH, true, selected, false))
        assertFalse(NO_LSPATCH.hasLspatch)
        assertFalse(OTHER.hasLspatch)
        assertTrue(MANAGER.hasLspatch)
    }

    @Test fun rootAndUnrecognizedHostsDoNotGetFalseWarnings() {
        assertNull(rootlessIssue(NO_LSPATCH, false, null, false))
        for (mode in listOf(OTHER, MIXED, LOCAL_TOKI))
            assertNull(rootlessIssue(mode, true, false, false))
    }

    @Test fun scopeLookupFailureIsNotProofOfMissingScope() {
        for (mode in listOf(MANAGER, DIRECT_MANAGER_DEX)) {
            assertNull(rootlessIssue(mode, true, null, false))
            assertNull(rootlessIssue(mode, true, true, false))
            assertNull(rootlessIssue(mode, false, false, false))
            assertEquals(RootlessIssue.NOT_SELECTED, rootlessIssue(mode, true, false, false))
        }
    }

    @Test fun integratedHostMissingTokiHasADifferentRemedy() {
        assertEquals(RootlessIssue.MISSING_MODULE, rootlessIssue(INTEGRATED_WITHOUT_TOKI, false, null, false))
        assertNull(rootlessIssue(LOCAL_TOKI, false, null, false))
    }

    @Test fun aVerifiedMainProcessOutranksPackageAndScopeHints() {
        for (mode in HostPackageMode.entries) for (selected in listOf(null, true, false))
            assertNull(rootlessIssue(mode, true, selected, true))
    }
}
