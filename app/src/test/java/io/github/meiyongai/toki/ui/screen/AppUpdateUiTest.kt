package io.github.meiyongai.toki.subtitle.ui.screen

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import io.github.meiyongai.toki.subtitle.R
import io.github.meiyongai.toki.subtitle.update.AppRelease
import io.github.meiyongai.toki.subtitle.update.ReleaseSource
import io.github.meiyongai.toki.subtitle.update.ReleaseVersion
import io.github.meiyongai.toki.subtitle.update.UpdateEngine
import io.github.meiyongai.toki.subtitle.update.UpdateState
import io.github.meiyongai.toki.subtitle.update.UpdateStateStore
import io.github.meiyongai.toki.subtitle.util.AppLanguage
import io.github.meiyongai.toki.subtitle.util.LocaleHelper
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w360dp-h1000dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class AppUpdateUiTest {
    @get:Rule val compose = createEmptyComposeRule()
    private lateinit var controller: ActivityController<ComponentActivity>
    private lateinit var view: ComposeView
    private val onHome = mutableStateOf(true)
    private class Store : UpdateStateStore {
        var state = UpdateState()
        @Volatile var writable = true
        override fun read() = state
        override fun write(state: UpdateState) { check(writable); this.state = state }
    }
    @Before fun createHost() {
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup().visible()
        view = ComposeView(controller.get()); controller.get().setContentView(view)
    }
    @After fun destroyHost() {
        compose.runOnUiThread { view.disposeComposition() }
        controller.pause().stop().destroy(); shadowOf(Looper.getMainLooper()).idle()
    }
    private fun scene(source: ReleaseSource, store: Store = Store(), language: AppLanguage = AppLanguage.ENGLISH, access: ShellAccess = ShellAccess.HIDDEN, showLabel: Boolean = true, onOpen: (String) -> Unit = {}) {
        val engine = UpdateEngine(ReleaseVersion(2, 1, 23), store, source)
        view.setContent {
            val context = LocaleHelper.wrapContext(controller.get(), language, controller.get().resources.configuration)
            CompositionLocalProvider(LocalContext provides context, LocalConfiguration provides context.resources.configuration) {
                MaterialTheme { Surface { Column(Modifier.width(360.dp).padding(16.dp)) {
                    PermissionNotice(access, false) {}
                    AppUpdateSection(onOpenUrl = onOpen, engine = engine, showLabel = showLabel, showEntry = onHome.value)
                } } }
            }
        }
        compose.waitForIdle()
    }
    private fun openUpdates(calls: AtomicInteger) {
        compose.waitUntil(10_000) { calls.get() > 0 }
        compose.onNodeWithTag("manual-update-check").assertDoesNotExist()
        compose.onNodeWithTag("current-release-notes").assertDoesNotExist()
        compose.onNodeWithTag("home-updates").assertIsDisplayed().performClick()
        compose.onNodeWithTag("installed-version").assertIsDisplayed()
        compose.waitUntil(10_000) {
            runCatching { compose.onNodeWithTag("manual-update-check").assertIsEnabled(); true }.getOrDefault(false)
        }
    }
    @Test fun noUpdateIsSilentAutomaticallyAndManualCheckShowsInlineFeedbackOnly() {
        val calls = AtomicInteger(); scene(ReleaseSource { calls.incrementAndGet(); null })
        compose.onNodeWithText("v2.1.23").assertIsDisplayed()
        compose.onAllNodesWithText("App updates").assertCountEquals(0)
        openUpdates(calls)
        compose.onAllNodesWithText("You are using the latest available stable version.").assertCountEquals(0)
        compose.onNodeWithTag("manual-update-check").performClick()
        compose.waitUntil(10_000) { calls.get() == 2 }
        compose.onNodeWithText("You are using the latest available stable version.").assertIsDisplayed()
        compose.onAllNodesWithText("New features and bug fixes").assertCountEquals(0)
    }
    @Test fun newVersionOpensOfficialReleaseOnlyOnClickAndPauseAloneIsNotAnotherVisit() {
        val calls = AtomicInteger(); val store = Store(); var opened: String? = null
        val item = AppRelease(ReleaseVersion(2, 1, 24), "v2.1.24", "New: subtitles.\nFix: comment performance.")
        scene(ReleaseSource { calls.incrementAndGet(); item }, store, onOpen = { opened = it })
        compose.waitUntil(10_000) { compose.onAllNodesWithText("New version 2.1.24").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(item.notes).assertIsDisplayed(); assertNull(opened)
        compose.onNodeWithText("View update and download").performClick()
        assertEquals("https://github.com/w0201a/Toki-Subtitle/releases/tag/v2.1.24", opened)
        compose.onNodeWithText("Close").performClick()
        compose.runOnUiThread { controller.pause(); controller.resume() }
        compose.waitForIdle(); assertEquals(1, calls.get())
        compose.onAllNodesWithText("New version 2.1.24").assertCountEquals(0)
        compose.onNodeWithText("v2.1.24").assertIsDisplayed()
        openUpdates(calls)
        compose.onNodeWithTag("available-release-notes").performClick()
        compose.onNodeWithText(item.notes).assertIsDisplayed()
        assertEquals(1, calls.get())
    }
    private fun reopen() {
        compose.runOnUiThread { controller.pause().stop() }
        compose.waitForIdle()
        compose.runOnUiThread { controller.restart().start().resume().visible() }
    }
    private fun waitForOffer() {
        compose.waitUntil(10_000) {
            runCatching { compose.onNodeWithTag("ignore-update-version").assertIsEnabled(); true }.getOrDefault(false)
        }
    }
    @Test fun closingRepeatsOnlyAfterForegroundAndWorksAwayFromHome() {
        val calls = AtomicInteger()
        val item = AppRelease(ReleaseVersion(2, 1, 24), "v2.1.24", "Details")
        scene(ReleaseSource { calls.incrementAndGet(); item })
        waitForOffer()
        compose.onNodeWithText("Close").performClick()
        compose.runOnIdle { onHome.value = false }
        compose.onNodeWithTag("home-updates").assertDoesNotExist()
        compose.runOnIdle { onHome.value = true }
        compose.onNodeWithTag("home-updates").assertIsDisplayed()
        compose.onNodeWithTag("ignore-update-version").assertDoesNotExist()
        assertEquals(1, calls.get())
        compose.runOnIdle { onHome.value = false }
        reopen()
        waitForOffer()
        compose.onNodeWithText(item.notes).assertIsDisplayed()
        assertEquals(2, calls.get())
    }
    @Test fun quickReopenWhileFirstRequestIsBlockedChecksAgainAndRejectsStaleResult() {
        val calls = AtomicInteger()
        val finish = java.util.concurrent.CountDownLatch(1)
        val current = AppRelease(ReleaseVersion(2, 1, 25), "v2.1.25", "Current release")
        val old = AppRelease(ReleaseVersion(2, 1, 24), "v2.1.24", "Obsolete release")
        val store = Store()
        try {
            scene(ReleaseSource {
                if (calls.incrementAndGet() == 1) {
                    check(finish.await(20, java.util.concurrent.TimeUnit.SECONDS))
                    old
                } else current
            }, store)
            compose.waitUntil(10_000) { calls.get() == 1 }
            reopen()
            waitForOffer()
            compose.onNodeWithText(current.notes).assertIsDisplayed()
            assertEquals(2, calls.get())
        } finally { finish.countDown() }
        compose.waitForIdle()
        assertEquals(current, store.state.pending)
        compose.onNodeWithText(old.notes).assertDoesNotExist()
    }
    @Test fun ignoringOnlyThisVersionPersistsAndManualCheckCanStillShowIt() {
        val calls = AtomicInteger()
        val item = AppRelease(ReleaseVersion(2, 1, 24), "v2.1.24", "Release notes")
        val newer = AppRelease(ReleaseVersion(2, 1, 25), "v2.1.25", "More improvements")
        scene(ReleaseSource { if (calls.incrementAndGet() >= 4) newer else item })
        waitForOffer()
        compose.onNodeWithTag("ignore-update-version").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText(item.notes).fetchSemanticsNodes().isEmpty() }
        reopen()
        compose.waitUntil(10_000) { calls.get() == 2 }
        openUpdates(calls)
        compose.onNodeWithTag("ignore-update-version").assertDoesNotExist()
        compose.onNodeWithTag("manual-update-check").performClick()
        waitForOffer()
        compose.onNodeWithText(item.notes).assertIsDisplayed()
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithText("Close").performClick()
        reopen()
        waitForOffer()
        compose.onNodeWithText(newer.notes).assertIsDisplayed()
        assertEquals(4, calls.get())
    }
    @Test fun failedIgnoreLeavesAVisibleRetryAndTheReleaseOpen() {
        val store = Store()
        val item = AppRelease(ReleaseVersion(2, 1, 24), "v2.1.24", "Release notes")
        scene(ReleaseSource { item }, store)
        waitForOffer()
        store.writable = false
        compose.onNodeWithTag("ignore-update-version").performClick()
        val error = controller.get().getString(R.string.app_update_ignore_failed)
        compose.waitUntil(10_000) { compose.onAllNodesWithText(error).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(item.notes).assertIsDisplayed()
        compose.onNodeWithTag("ignore-update-version").assertIsEnabled()
    }
    @Test fun noPermissionEnvironmentHidesAllPermissionTextEvenInReleaseNotes() {
        val calls = AtomicInteger()
        scene(ReleaseSource { calls.incrementAndGet(); null })
        compose.onNodeWithTag("permission-notice").assertDoesNotExist()
        openUpdates(calls)
        compose.onNodeWithTag("current-release-notes").performClick()
        for (name in listOf("Root", "ADB", "Shizuku")) {
            compose.onAllNodesWithText(name, substring = true).assertCountEquals(0)
        }
    }
    @Test fun directModeDoesNotAdvertiseTheBridge() {
        val calls = AtomicInteger()
        scene(ReleaseSource { calls.incrementAndGet(); null }, access = ShellAccess.SU_GRANTED)
        compose.waitUntil(10_000) { calls.get() > 0 }
        compose.onNodeWithTag("permission-notice").assertIsDisplayed()
        compose.onNodeWithText("Root access granted").assertIsDisplayed()
        compose.onAllNodesWithText("Shizuku", substring = true).assertCountEquals(0)
    }
    @Test fun bridgeAndCurrentFeatureFixNotesAreVisibleInChinese() {
        val calls = AtomicInteger(); val chinese = AppLanguage.SIMPLIFIED_CHINESE
        scene(ReleaseSource { calls.incrementAndGet(); null }, language = chinese, access = ShellAccess.ADB)
        compose.waitUntil(10_000) { calls.get() > 0 }
        compose.onAllNodesWithText("模块功能需要 Root").assertCountEquals(0)
        compose.onNodeWithText("启动 TikTok 无需授权", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Shizuku（ADB）", substring = true).assertIsDisplayed()
        compose.onNodeWithText("不能证明模块已注入", substring = true).assertIsDisplayed()
        compose.onNodeWithTag("permission-notice").assertIsDisplayed()
        val output = File("build/reports/app-updates").apply { check(isDirectory || mkdirs()) }
        val bitmap = compose.runOnIdle {
            val decor = controller.get().window.decorView
            Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888).also { decor.draw(Canvas(it)) }
        }
        File(output, "adb-update-panel-zh.png").outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        openUpdates(calls)
        compose.onNodeWithTag("current-release-notes").performClick()
        compose.onNodeWithText("新增功能与 Bug 修复").assertIsDisplayed()
        val context = LocaleHelper.wrapContext(controller.get(), chinese, controller.get().resources.configuration)
        compose.onNodeWithText(context.getString(R.string.toki_current_changes)).assertIsDisplayed()
    }
    @Test fun automaticFailureIsSilentAndManualFailureIsInlineNotAPopup() {
        val calls = AtomicInteger(); scene(ReleaseSource { calls.incrementAndGet(); error("offline") }); openUpdates(calls)
        compose.onAllNodesWithText("Could not check. You can try again manually later.").assertCountEquals(0)
        compose.onNodeWithTag("manual-update-check").performClick()
        compose.waitUntil(10_000) { calls.get() == 2 }
        compose.onNodeWithText("Could not check. You can try again manually later.").assertIsDisplayed()
        compose.onAllNodesWithText("New features and bug fixes").assertCountEquals(0)
    }
    @Test fun compactToolbarReturnsFromNotesWithoutRepeatingTheCheck() {
        val calls = AtomicInteger()
        scene(ReleaseSource { calls.incrementAndGet(); null }, showLabel = false)
        openUpdates(calls)
        compose.onNodeWithTag("current-release-notes").performClick()
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithTag("installed-version").assertIsDisplayed()
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithTag("manual-update-check").assertDoesNotExist()
        assertEquals(1, calls.get())
    }
    @Test fun diagnosticsOpensOnlyOnDemandAndCollapsesWithoutStartingCapture() {
        view.setContent { MaterialTheme { Surface { TrialLogSection() } } }
        compose.onNodeWithTag("diagnostics-details").assertDoesNotExist()
        compose.onNodeWithTag("home-diagnostics").assertIsDisplayed().performClick()
        compose.onNodeWithTag("diagnostics-details").assertIsDisplayed()
        compose.onNodeWithText(controller.get().getString(R.string.common_close)).performClick()
        compose.onNodeWithTag("diagnostics-details").assertDoesNotExist()
        compose.onNodeWithTag("home-diagnostics").assertIsDisplayed()
    }
}
