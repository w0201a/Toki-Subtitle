package io.github.meiyongai.toki.subtitle.hook

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HookRuntimeAttachTest {
    @Test fun blankStartedProcessUsesTheHostMainProcess() {
        assertTrue(HookRuntime.shouldAttachDiagnostics("", "com.example.host", "com.example.host"))
    }

    @Test fun wrapperStartedNameStillUsesTheActualHostMainProcess() {
        assertTrue(HookRuntime.shouldAttachDiagnostics("framework-wrapper", "com.example.host", "com.example.host"))
    }

    @Test fun childProcessDoesNotRegisterTheMainDiagnosticReceiver() {
        assertFalse(HookRuntime.shouldAttachDiagnostics("com.example.host:push", "com.example.host", "com.example.host:push"))
    }

    @Test fun unavailableActualProcessRetainsTheStrictMainProcessFallback() {
        assertTrue(HookRuntime.shouldAttachDiagnostics("com.example.host", "com.example.host", null))
        assertFalse(HookRuntime.shouldAttachDiagnostics("com.example.host:push", "com.example.host", null))
    }
}
