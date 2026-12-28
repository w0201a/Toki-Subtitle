package io.github.meiyongai.toki.subtitle.hook

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import io.github.meiyongai.toki.subtitle.provider.ManualHostAdaptation
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.jf.dexlib2.Opcodes
import org.jf.dexlib2.writer.io.MemoryDataStore
import org.jf.dexlib2.writer.pool.DexPool
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [29])
class HostCompatibilityPreviewTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun validEmptyDexIsCheckedLocallyWithoutWritingHostState() {
        val app = RuntimeEnvironment.getApplication()
        val host = ManualHostAdaptation.packages.first()
        val file = temporary.newFile("fixture.apk")
        val dex = MemoryDataStore()
        DexPool(Opcodes.forApi(29)).writeTo(dex)
        ZipOutputStream(file.outputStream()).use {
            it.putNextEntry(ZipEntry("classes.dex"))
            it.write(dex.data)
            it.closeEntry()
        }
        val before = file.readBytes()
        shadowOf(app.packageManager).installPackage(PackageInfo().apply {
            packageName = host
            applicationInfo = ApplicationInfo().apply {
                packageName = host
                sourceDir = file.absolutePath
                publicSourceDir = file.absolutePath
            }
        })
        val initial = HostScanController.session.status
        val updates = mutableListOf<Int>()
        val result = HostCompatibilityPreview.scan(app, host, "first") { updates.add(it) }
        assertEquals(result, HostCompatibilityPreview.previous(app, host, "first"))
        assertNull(HostCompatibilityPreview.previous(app, host, "next"))
        assertEquals(0, result.matched)
        assertEquals(HostSymbol.entries.size, result.total)
        assertEquals(99, updates.last())
        assertEquals(initial, HostScanController.session.status)
        assertArrayEquals(before, file.readBytes())
        HostCompatibilityPreview.rememberHost(app, host)
        assertEquals(host, HostCompatibilityPreview.preferredHost(app))
        val replacement = temporary.newFile("replacement.apk")
        ZipOutputStream(replacement.outputStream()).use {
            it.putNextEntry(ZipEntry("classes.dex"))
            it.write(dex.data + byteArrayOf(0))
            it.closeEntry()
        }
        shadowOf(app.packageManager).installPackage(PackageInfo().apply {
            packageName = host
            applicationInfo = ApplicationInfo().apply {
                packageName = host
                sourceDir = replacement.absolutePath
                publicSourceDir = replacement.absolutePath
            }
        })
        assertNull(HostCompatibilityPreview.previous(app, host, "first"))
    }

    @Test fun previewRejectsUnrelatedPackagesBeforeReadingCode() {
        assertThrows(IllegalArgumentException::class.java) {
            HostCompatibilityPreview.scan(RuntimeEnvironment.getApplication(), "unrelated.package") {}
        }
    }

    @Test fun batchesBoundMemoryAndKeepAllNumberedDexFilesExactlyOnce() {
        val file = temporary.newFile("many.apk")
        ZipOutputStream(file.outputStream()).use { zip ->
            for (name in listOf("classes.dex", "classes2.dex", "classes10.dex", "classes1.dex", "assets/classes.dex")) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(ByteArray(8))
                zip.closeEntry()
            }
        }
        java.util.zip.ZipFile(file).use { zip ->
            assertEquals(listOf(listOf("classes.dex", "classes2.dex"), listOf("classes10.dex")),
                HostNativeIndex.previewBatches(zip, 16))
            assertThrows(IllegalArgumentException::class.java) { HostNativeIndex.previewBatches(zip, 7) }
        }
    }
}
