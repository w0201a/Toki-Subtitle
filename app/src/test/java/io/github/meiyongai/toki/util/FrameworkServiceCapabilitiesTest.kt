package io.github.meiyongai.toki.subtitle.util

import io.github.libxposed.service.XposedService
import org.junit.Assert.*
import org.junit.Test

class FrameworkServiceCapabilitiesTest {
    @Test fun documentedRemoteService101And102AreBothAccepted() {
        FrameworkServiceCapabilities.requireConfigurationService(XposedService.API_101, XposedService.PROP_CAP_REMOTE)
        FrameworkServiceCapabilities.requireConfigurationService(XposedService.API_102, XposedService.PROP_CAP_REMOTE)
    }
    @Test fun newerServiceWithTheSameRemoteCapabilityIsNotRejectedByVersionEquality() {
        FrameworkServiceCapabilities.requireConfigurationService(103, XposedService.PROP_CAP_REMOTE)
    }
    @Test fun rootSystemCapabilityIsNotRequiredForAppLocalRemotePreferences() {
        FrameworkServiceCapabilities.requireConfigurationService(XposedService.API_102, XposedService.PROP_CAP_REMOTE)
    }
    @Test fun systemOnlyServiceCannotPretendToSupportRemoteConfiguration() {
        val failure = assertThrows(IllegalStateException::class.java) {
            FrameworkServiceCapabilities.requireConfigurationService(XposedService.API_102, XposedService.PROP_CAP_SYSTEM)
        }
        assertTrue(failure.message!!.contains("remote configuration"))
    }
    @Test fun missingRemoteCapabilityIsRejectedRegardlessOfModernVersionNumber() {
        for (api in listOf(101, 102, 103)) assertThrows(IllegalStateException::class.java) {
            FrameworkServiceCapabilities.requireConfigurationService(api, 0)
        }
    }
    @Test fun olderOrInvalidServiceApisFailBeforeAConfigurationAttempt() {
        for (api in listOf(-1, 0, 82, 93, 100)) assertThrows(IllegalStateException::class.java) {
            FrameworkServiceCapabilities.requireConfigurationService(api, XposedService.PROP_CAP_REMOTE)
        }
    }
    @Test fun unrelatedFlagsDoNotDisableTheRemoteCapability() {
        FrameworkServiceCapabilities.requireConfigurationService(102,
            XposedService.PROP_CAP_REMOTE or XposedService.PROP_CAP_SYSTEM or XposedService.PROP_RT_API_PROTECTION)
    }
}
