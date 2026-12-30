package io.github.meiyongai.toki.subtitle.ui.screen

import android.os.Bundle
import io.github.meiyongai.toki.subtitle.BuildConfig
import io.github.meiyongai.toki.subtitle.R
import io.github.meiyongai.toki.subtitle.provider.ManualHostAdaptation
import kotlinx.coroutines.runBlocking
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [29, 35])
class HostRuntimeStatusTest {
    @get:Rule val temporary = TemporaryFolder()
    private val host = ManualHostAdaptation.packages.first()

    @Test fun delayedProcessAndPublicationCanRecoverWithoutReopeningThePage() = runBlocking {
        val stages = listOf(
            R.string.host_scan_no_response, R.string.host_scan_no_response, R.string.host_scan_sync_pending,
            R.string.host_scan_unconfirmed, R.string.host_receipt_scanning, R.string.host_receipt_saving,
            R.string.host_receipt_ready
        )
        var i = 0
        val messages = mutableListOf<Int>()
        val pauses = mutableListOf<Long>()
        pollHostRuntime(probe = { stages[i++] }, update = { messages += it }, pause = { pauses += it })
        assertEquals(stages.drop(1), messages)
        assertEquals(listOf(1800L, 3000L, 6000L, 12000L, 3000L, 3000L), pauses)
    }

    @Test fun pollingIsBoundedAndCannotReportLoadingFromRepeatedMisses() = runBlocking {
        var probes = 0
        var pauses = 0
        pollHostRuntime(probe = { probes++; R.string.host_runtime_waiting },
            update = { assertEquals(R.string.host_runtime_waiting, it) },
            pause = { pauses++; assertTrue(it in 1800L..15000L) })
        assertEquals(90, probes)
        assertEquals(probes - 1, pauses)
    }

    @Test fun slowSubtitleDiscoveryStillReachesTheFinalReceipt() = runBlocking {
        // Android 10 observed core at 16:03:33.143, extensions at 16:04:51.521,
        // verified save at 16:09:49.072. Simulate the timing, not the final outcome.
        for (terminal in listOf(R.string.host_receipt_ready, R.string.host_receipt_partial,
                R.string.host_receipt_failed)) {
            var elapsed = 0L
            val messages = mutableListOf<Int>()
            pollHostRuntime(probe = {
                when {
                    elapsed < 78_378L -> R.string.host_receipt_scanning
                    elapsed < 375_929L -> R.string.host_receipt_extensions
                    elapsed < 380_000L -> R.string.host_receipt_saving
                    else -> terminal
                }
            }, update = { messages += it }, pause = { elapsed += it })
            assertTrue(R.string.host_receipt_extensions in messages)
            assertEquals(terminal, messages.last())
            assertTrue(elapsed in 380_000L..390_000L)
        }
    }

    @Test fun lateScanGetsItsOwnBudgetAndSurvivesOneMissingReply() = runBlocking {
        var calls = 0
        val messages = mutableListOf<Int>()
        pollHostRuntime(probe = {
            when (++calls) {
                in 1..89, 92 -> R.string.host_scan_no_response
                90 -> R.string.host_receipt_scanning
                91 -> R.string.host_receipt_extensions
                93 -> R.string.host_receipt_saving
                else -> R.string.host_receipt_partial
            }
        }, update = { messages += it }, pause = {})
        assertEquals(94, calls)
        assertEquals(R.string.host_receipt_partial, messages.last())
    }

    @Test fun stalledScanStopsWithoutLeavingAStaleProgressMessage() = runBlocking {
        var calls = 0
        var elapsed = 0L
        var last = 0
        pollHostRuntime(probe = {
            check(++calls <= 300)
            R.string.host_receipt_extensions
        }, update = { last = it }, pause = { elapsed += it })
        assertTrue(elapsed in 600_000L..1_800_000L)
        assertEquals(R.string.host_receipt_poll_ended, last)
    }

    @Test fun restoredReceiptStaysDistinctFromFreshCompletion() = runBlocking {
        val messages = mutableListOf<Int>()
        pollHostRuntime(probe = { R.string.host_receipt_saved }, update = { messages += it },
            pause = { fail("A matching saved record has no running scan") })
        assertEquals(listOf(R.string.host_receipt_saved), messages)
    }

    @Test fun alternatingTimeoutsAndProgressCannotRenewTheWaitBudgetForever() = runBlocking {
        var probes = 0
        var last = 0
        pollHostRuntime(probe = {
            check(++probes <= 180)
            if (probes % 2 == 1) R.string.host_receipt_extensions else R.string.host_scan_no_response
        }, update = { last = it }, pause = {})
        assertEquals(180, probes)
        assertEquals(R.string.host_scan_no_response, last)
    }

    @Test fun reportsAreIsolatedAndRequireTheActualSelectedMainProcess() {
        val other = ManualHostAdaptation.packages.last()
        val report = Bundle().apply {
            putString("process", host)
            putLong("updated", 12L)
            putInt("runtimeProtocol", 1)
        }
        val reply = Bundle().apply { putString(other, "malformed") }
        assertFalse(hostResponded(reply, host))
        reply.putBundle(host, report)
        assertTrue(hostResponded(reply, host))
        report.putBundle("features", Bundle())
        assertTrue(hostResponded(reply, host))
        report.putString("process", "$host:worker")
        assertFalse(hostResponded(reply, host))
        report.putString("process", other)
        assertFalse(hostResponded(reply, host))
    }

    @Test fun anOlderHostReceiptCannotSuppressTheCurrentLocalPreview() {
        val old = ManualHostAdaptation.receiptId(host, "old")
        val current = ManualHostAdaptation.receiptId(host, "current")
        val report = Bundle().apply {
            putString("process", host)
            putLong("updated", 12L)
            putInt("runtimeProtocol", 1)
            putString("scanRequest", old)
        }
        val reply = Bundle().apply { putBundle(host, report) }
        assertTrue(hostResponded(reply, host))
        assertFalse(hostRespondedForRequest(reply, host, current))
        assertTrue(hostRespondedForRequest(reply, host, old))
    }

    @Test fun onlyTheSelectedMainProcessCanConfirmLoading() {
        val report = Bundle()
        val reply = Bundle().apply { putBundle(host, report) }
        assertFalse(hostResponded(null, host))
        assertFalse(hostResponded(reply, host))
        report.putString("process", "$host:worker")
        report.putLong("updated", 123L)
        report.putBundle("features", Bundle())
        assertFalse(hostResponded(reply, host))
        report.putString("process", host)
        assertFalse(hostResponded(reply, ManualHostAdaptation.packages.last()))
        assertTrue(hostResponded(reply, host))
    }

    @Test fun localModuleComparisonUsesPayloadBytesAndIgnoresMissingEvidence() {
        fun archive(name: String, bytes: ByteArray): String {
            val file = temporary.newFile()
            ZipOutputStream(file.outputStream()).use { zip ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
            return file.path
        }
        val bundled = "assets/toki/legacy-payload.apk"
        val payload = ByteArray(32771) { it.toByte() }
        val installed = archive("assets/lspatch/modules/io.github.meiyongai.toki.subtitle.apk", payload)
        assertEquals(false, localModuleDiffers(installed, archive(bundled, payload)))
        assertEquals(true, localModuleDiffers(installed, archive(bundled, payload.copyOf(97))))
        payload[payload.lastIndex]++
        assertEquals(true, localModuleDiffers(installed, archive(bundled, payload)))
        assertNull(localModuleDiffers(installed, archive("unrelated", payload)))
        assertNull(localModuleDiffers(installed, archive(bundled, byteArrayOf())))
        assertNull(localModuleDiffers(temporary.newFile().path, installed))
    }

    @Test fun buildMatchRequiresRunningMainProcessVersionAndPairedId() {
        val current = "toki-build-" + "a".repeat(32)
        val report = Bundle().apply {
            putString("process", host)
            putLong("updated", 12L)
            putInt("runtimeProtocol", 1)
            putInt("moduleVersionCode", BuildConfig.VERSION_CODE)
            putString("moduleVersion", BuildConfig.VERSION_NAME)
        }
        val reply = Bundle().apply { putBundle(host, report) }
        assertNull(moduleBuildMessage(null, host, current))
        assertEquals(R.string.host_build_unknown, moduleBuildMessage(reply, host, current))
        report.putString("moduleBuild", current)
        assertEquals(R.string.host_build_current, moduleBuildMessage(reply, host, current))
        assertEquals(R.string.host_build_different, moduleBuildMessage(reply, host, "toki-build-" + "b".repeat(32)))
        report.putInt("moduleVersionCode", BuildConfig.VERSION_CODE - 1)
        assertEquals(R.string.host_build_different, moduleBuildMessage(reply, host, current))
        report.remove("moduleVersionCode")
        assertEquals(R.string.host_build_unknown, moduleBuildMessage(reply, host, current))
        report.putString("moduleBuild", "toki-build-")
        assertEquals(R.string.host_build_unknown, moduleBuildMessage(reply, host, "toki-build-"))
        report.putString("process", "$host:child")
        assertNull(moduleBuildMessage(reply, host, current))
    }

    @Test fun nestedPackageNeverUsesInnerDirectDexDiagnosis() {
        val file = temporary.newFile()
        ZipOutputStream(file.outputStream()).use { zip ->
            for (name in listOf("lspatch/config.json", "npatch/config.json", "npatch/loader.bin")) {
                zip.putNextEntry(ZipEntry("assets/$name"))
                zip.write("""{"useManager":true,"injectDex":true}""".toByteArray())
                zip.closeEntry()
            }
        }
        val mode = hostPackageMode(file.path)
        assertEquals(HostPackageMode.MIXED, mode)
        assertEquals(R.string.host_runtime_waiting, runtimeStatus(null, host, null, mode, false))
    }

    @Test fun packageModeRequiresReadableConfigAndEmbeddedModule() {
        fun inspect(config: String?, moduleBytes: Int = 0): HostPackageMode {
            val file = temporary.newFile()
            ZipOutputStream(file.outputStream()).use { zip ->
                if (config != null) {
                    zip.putNextEntry(ZipEntry("assets/lspatch/config.json"))
                    zip.write(config.toByteArray())
                    zip.closeEntry()
                }
                if (moduleBytes > 0) {
                    zip.putNextEntry(ZipEntry("assets/lspatch/modules/io.github.meiyongai.toki.subtitle.apk"))
                    zip.write(ByteArray(moduleBytes))
                    zip.closeEntry()
                }
            }
            return hostPackageMode(file.path)
        }
        assertEquals(HostPackageMode.OTHER, inspect(null))
        assertEquals(HostPackageMode.OTHER, inspect("{"))
        assertEquals(HostPackageMode.MANAGER, inspect("""{"useManager":true,"injectDex":false}"""))
        assertEquals(HostPackageMode.OTHER, inspect("""{"useManager":false,"injectDex":true}"""))
        val direct = """{"useManager":true,"injectDex":true}"""
        assertEquals(HostPackageMode.OTHER, inspect(direct + " ".repeat(65536)))
        assertEquals(HostPackageMode.DIRECT_MANAGER_DEX, inspect(direct))
        assertEquals(HostPackageMode.OTHER, inspect("""{"useManager":false,"injectDex":false}"""))
        assertEquals(HostPackageMode.LOCAL_TOKI, inspect("""{"useManager":false,"injectDex":false}""", 1))
    }

    @Test fun localSnapshotEnablesSavedActionsButCannotConfirmDeliveryToTheHost() {
        val scoped = ManualHostAdaptation.values(null, host, "rescan")
        val snapshot = Bundle().apply {
            putString(ManualHostAdaptation.KEY, scoped.getValue(ManualHostAdaptation.KEY) as String)
        }
        val request = ManualHostAdaptation.receiptId(host, "rescan")
        assertTrue(matchesLocalRequest(snapshot, host, request))
        assertFalse(matchesLocalRequest(Bundle(), host, request))
        assertFalse(matchesLocalRequest(snapshot, host, ManualHostAdaptation.receiptId(host, "old")))
        assertFalse(matchesLocalRequest(snapshot, ManualHostAdaptation.packages.last(), request))
        assertEquals(R.string.host_scan_no_response,
            runtimeStatus(null, host, request, HostPackageMode.LOCAL_TOKI, published = false))
    }

    @Test fun localOrStaleRequestsNeverConfirmHostExecution() {
        val first = ManualHostAdaptation.receiptId(host, "first")
        val next = ManualHostAdaptation.receiptId(host, "second")
        assertNotEquals(first, ManualHostAdaptation.receiptId(ManualHostAdaptation.packages.last(), "first"))
        val report = Bundle().apply {
            putString("process", host)
            putLong("updated", 123)
            putInt("runtimeProtocol", 1)
            putString("scanRequest", first)
        }
        val reply = Bundle().apply { putBundle(host, report) }
        assertEquals(R.string.host_scan_direct_wait,
            runtimeStatus(null, host, first, HostPackageMode.DIRECT_MANAGER_DEX, published = true))
        assertEquals(R.string.host_scan_no_response,
            runtimeStatus(null, host, first, HostPackageMode.OTHER, published = true))
        assertEquals(R.string.host_runtime_loaded,
            runtimeStatus(reply, host, null, HostPackageMode.DIRECT_MANAGER_DEX, published = false))
        assertEquals(R.string.host_scan_sync_pending,
            runtimeStatus(null, host, first, HostPackageMode.DIRECT_MANAGER_DEX, published = false))
        assertEquals(R.string.host_scan_no_response,
            runtimeStatus(null, host, first, HostPackageMode.LOCAL_TOKI, published = false))
        for ((phase, message) in mapOf(
            "SCANNING" to R.string.host_receipt_scanning, "EXTENSIONS" to R.string.host_receipt_extensions,
            "SAVING" to R.string.host_receipt_saving, "READY" to R.string.host_receipt_ready,
            "PARTIAL" to R.string.host_receipt_partial, "FAILED" to R.string.host_receipt_failed,
            "IDLE" to R.string.host_receipt_saved, "UNKNOWN" to R.string.host_scan_unconfirmed
        )) {
            report.putString("scanPhase", phase)
            assertEquals(message, runtimeStatus(reply, host, first, HostPackageMode.DIRECT_MANAGER_DEX, published = true))
            assertEquals(message, runtimeStatus(reply, host, first, HostPackageMode.DIRECT_MANAGER_DEX, published = false))
            assertEquals(message, runtimeStatus(reply, host, first, HostPackageMode.LOCAL_TOKI, published = false))
            assertEquals(R.string.host_scan_unconfirmed,
                runtimeStatus(reply, host, next, HostPackageMode.LOCAL_TOKI, published = false))
            assertEquals(R.string.host_scan_unconfirmed,
                runtimeStatus(reply, host, next, HostPackageMode.DIRECT_MANAGER_DEX, published = true))
            assertEquals(R.string.host_scan_sync_pending,
                runtimeStatus(reply, host, next, HostPackageMode.DIRECT_MANAGER_DEX, published = false))
        }
        report.putString("process", "$host:worker")
        assertEquals(R.string.host_scan_direct_wait,
            runtimeStatus(reply, host, first, HostPackageMode.DIRECT_MANAGER_DEX, published = true))
        assertEquals(R.string.host_scan_no_response,
            runtimeStatus(reply, host, first, HostPackageMode.OTHER, published = true))
    }

    @Test fun liveHostAndFrameworkLinkAreIndependent() {
        val state = HostRuntimeState(HostPackageMode.NO_LSPATCH, R.string.host_runtime_loaded)
        assertFalse(state.verifiedRuntime)
        for (build in listOf(R.string.host_build_current, R.string.host_build_unknown, R.string.host_build_different)) {
            val reply = state.copy(buildMessage = build)
            assertTrue(reply.verifiedRuntime)
            assertFalse(reply.copy(mode = HostPackageMode.MIXED).verifiedRuntime)
            assertFalse(reply.copy(mode = HostPackageMode.LOCAL_TOKI).verifiedRuntime)
            assertFalse(reply.copy(message = R.string.host_no_lspatch).verifiedRuntime)
        }
    }
}
