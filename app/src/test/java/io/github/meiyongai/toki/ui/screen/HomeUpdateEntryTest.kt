package io.github.meiyongai.toki.subtitle.ui.screen

import io.github.meiyongai.toki.subtitle.update.AppRelease
import io.github.meiyongai.toki.subtitle.update.ReleaseVersion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeUpdateEntryTest {
    private val installed = ReleaseVersion(2, 1, 9)
    private fun offer(patch: Int) = AppRelease(ReleaseVersion(2, 1, patch), "v2.1.$patch", "")

    @Test fun unknownEqualAndOlderReleasesShowInstalledVersionOnly() {
        for (candidate in listOf(null, offer(9), offer(8))) {
            val home = HomeUpdateEntry(installed, candidate)
            assertEquals("v2.1.9", home.label)
            assertNull(home.available)
        }
    }

    @Test fun onlyStrictlyNewerReleaseCanUseTheUpdateAction() {
        val release = offer(10)
        val home = HomeUpdateEntry(installed, release)
        assertEquals("v2.1.10", home.label)
        assertEquals(release, home.available)
        assertNull(HomeUpdateEntry(release.version, release).available)
    }
}
