package io.github.meiyongai.toki.subtitle.ui

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.meiyongai.toki.subtitle.provider.ConfigClient
import io.github.meiyongai.toki.subtitle.hook.HostSettingsSurface
import io.github.meiyongai.toki.subtitle.provider.HostSettingsSyncStatus
import androidx.compose.material3.Text
import io.github.meiyongai.toki.subtitle.ui.screen.HomeScreen
import io.github.meiyongai.toki.subtitle.ui.screen.SettingsCategory
import io.github.meiyongai.toki.subtitle.ui.screen.TokiSettingsHub
import io.github.meiyongai.toki.subtitle.util.AppLanguage
import io.github.meiyongai.toki.subtitle.util.LocaleHelper
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w390dp-h900dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class UnifiedSettingsUiTest {
    @get:Rule val compose = createEmptyComposeRule()
    private lateinit var controller: ActivityController<ComponentActivity>
    private lateinit var view: ComposeView
    @Before fun prepare() {
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup().visible()
        ConfigClient.init(controller.get())
        view = ComposeView(controller.get()); controller.get().setContentView(view)
    }
    @After fun finish() {
        compose.runOnUiThread { view.disposeComposition() }
        controller.pause().stop().destroy(); shadowOf(Looper.getMainLooper()).idle()
    }
    private fun scene(dark: Boolean = false, large: Boolean = false, language: AppLanguage = AppLanguage.SIMPLIFIED_CHINESE, content: @Composable () -> Unit) {
        view.setContent {
            val configuration = Configuration(controller.get().resources.configuration).apply {
                uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                    if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
            }
            val context = LocaleHelper.wrapContext(controller.get(), language, configuration)
            CompositionLocalProvider(LocalContext provides context, LocalConfiguration provides configuration,
                LocalDensity provides Density(1f, if (large) 1.5f else 1f), LocalLayoutDirection provides LayoutDirection.Ltr) {
                LocalizedTokiApp(systemConfiguration = context.resources.configuration) { TokiAppTheme { Surface(Modifier.fillMaxSize(), color = androidx.compose.material3.MaterialTheme.colorScheme.background) { content() } } }
            }
        }
        renderFrames()
        compose.waitForIdle()
    }

    // Robolectric's paused looper needs the activity traversal after navigation and resizing.
    private fun renderFrames() {
        repeat(2) {
            compose.mainClock.advanceTimeByFrame()
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(16))
            compose.runOnUiThread {
                val decor = controller.get().window.decorView
                val metrics = controller.get().resources.displayMetrics
                val exact = android.view.View.MeasureSpec.EXACTLY
                decor.measure(android.view.View.MeasureSpec.makeMeasureSpec(metrics.widthPixels, exact),
                    android.view.View.MeasureSpec.makeMeasureSpec(metrics.heightPixels, exact))
                decor.layout(0, 0, decor.measuredWidth, decor.measuredHeight)
            }
        }
    }

    private fun pressBack() {
        renderFrames()
        compose.runOnIdle { controller.get().onBackPressedDispatcher.onBackPressed() }
        renderFrames()
    }

    private fun capture(name: String) {
        val directory = File("build/reports/unified-ui"); check(directory.isDirectory || directory.mkdirs())
        val image = compose.runOnIdle {
            val decor = controller.get().window.decorView
            Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888).also { decor.draw(Canvas(it)) }
        }
        File(directory, "$name.png").outputStream().use { assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,it)) }
        image.recycle()
    }
    @Test fun everyCategoryIsReachableAndReturningDoesNotChangeFeatureConfiguration() {
        val before = ConfigClient.snapshot().configuration()
        scene { TokiSettingsHub() }
        capture("settings-hub-light")
        for (category in SettingsCategory.entries) {
            compose.onNodeWithTag("settings-category-" + category.name).performScrollTo().performClick()
            renderFrames()
            compose.onNodeWithTag("settings-category-" + category.name).assertDoesNotExist()
            if (category == SettingsCategory.SUBTITLES) capture("subtitles-light")
            pressBack()
            compose.waitForIdle()
            compose.onNodeWithTag("settings-category-" + category.name).assertExists()
        }
        compose.runOnIdle { assertEquals(before, ConfigClient.snapshot().configuration()) }
    }
    @Test fun darkLargeTypeHubKeepsAllCategoriesScrollable() {
        scene(dark = true, large = true) { TokiSettingsHub() }
        for (category in SettingsCategory.entries) compose.onNodeWithTag("settings-category-" + category.name).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("settings-category-SUBTITLES").performScrollTo()
        capture("settings-hub-dark-large")
    }
    @Test fun standaloneOverviewUsesTheSameThemeAndPreservesRealStatusContent() {
        scene { HomeScreen(onHookStatusClick = {}, onLanguageClick = {}) }
        compose.onNodeWithText("Toki Subtitle").assertExists()
        capture("manager-overview-light")
    }

    @Test fun injectedSettingsRetainActionsSearchAndRetryWithoutManagerPrompts() {
        var retries = 0
        var subtitles = 0
        var closed = 0
        var adapted = 0
        scene(dark = true, language = AppLanguage.ZH_HANT_TW) {
            HostSettingsSurface(HostSettingsSyncStatus(2, error = "offline"), { retries++ },
                { subtitles++ }, { adapted++ }, { closed++ }) { Text("Diagnostics") }
        }
        compose.onNodeWithTag("host-settings").assertIsDisplayed()
        compose.onNodeWithTag("permission-notice").assertDoesNotExist()
        compose.onNodeWithTag("host-retry").performClick()
        renderFrames()
        compose.onNodeWithTag("host-subtitles").performClick()
        renderFrames()
        compose.onNodeWithText("留言與貼圖").assertExists()
        capture("host-settings-hant-dark")
        compose.onNodeWithTag("category-search").performTextInput("留言")
        compose.onNodeWithTag("settings-category-COMMENTS").assertExists()
        compose.onNodeWithTag("settings-category-REGION").assertDoesNotExist()
        compose.onNodeWithTag("category-search").performTextClearance()
        compose.onNodeWithTag("host-menu").performClick()
        renderFrames()
        compose.onNodeWithTag("host-adapt").performClick()
        renderFrames()
        compose.onNodeWithTag("host-menu").performClick()
        renderFrames()
        compose.onNodeWithTag("host-diagnostics").performClick()
        renderFrames()
        compose.onNodeWithText("Diagnostics").assertExists()
        compose.onNodeWithTag("host-back").performClick()
        renderFrames()
        compose.onNodeWithTag("settings-category-COMMENTS").assertExists()
        compose.onNodeWithTag("host-close").performClick()
        renderFrames()
        compose.runOnIdle { assertEquals(listOf(1,1,1,1), listOf(retries, subtitles, adapted, closed)) }
    }

    @Test @Config(qualifiers = "w900dp-h680dp-mdpi")
    fun injectedWideLayoutKeepsCategoriesBesideTheActivePage() {
        scene(language = AppLanguage.ENGLISH) {
            HostSettingsSurface(HostSettingsSyncStatus(revision = 3L), {}, {}, {}, {}) {}
        }
        compose.onNodeWithText("Subtitles and translation").assertIsDisplayed()
        capture("host-settings-en-wide")
        compose.onNodeWithTag("settings-category-COMMENTS").performClick()
        renderFrames()
        compose.onNodeWithTag("settings-category-COMMENTS").assertIsSelected()
        compose.onNodeWithTag("settings-detail").assertIsDisplayed()
        capture("host-comments-en-wide")
        pressBack()
        compose.onNodeWithTag("settings-detail").assertDoesNotExist()
        compose.onNodeWithTag("settings-category-DOWNLOADS").assertIsDisplayed()
    }

    @Test @Config(qualifiers = "w920dp-h720dp-mdpi")
    fun wideManagerUsesSidebarAndBackReturnsToSelectedCategory() {
        scene(dark = true, language = AppLanguage.ENGLISH) { MainAppScreen() }
        compose.onNodeWithTag("manager-sidebar").assertIsDisplayed()
        compose.onNodeWithTag("nav-FEATURES").performClick()
        renderFrames()
        compose.onNodeWithTag("settings-category-TOOLS").performScrollTo().performClick()
        renderFrames()
        compose.onNodeWithTag("settings-detail").assertExists()
        capture("manager-tools-en-dark-wide")
        compose.onNodeWithTag("nav-LANGUAGE").performClick()
        renderFrames()
        compose.onNodeWithTag("nav-LANGUAGE").assertIsSelected()
        compose.onNodeWithTag("settings-detail").assertDoesNotExist()
        pressBack()
        compose.onNodeWithTag("nav-FEATURES").assertIsSelected()
        compose.onNodeWithTag("settings-detail").assertExists()
        compose.onNodeWithTag("settings-category-TOOLS").assertIsSelected()
    }

    @Test @Config(qualifiers = "w320dp-h720dp-mdpi")
    fun compactManagerHasTwoTabsAndReturnsToOverview() {
        scene { MainAppScreen() }
        compose.onNodeWithTag("manager-tabs").assertIsDisplayed()
        compose.onNodeWithTag("nav-HOME").assertIsSelected()
        capture("manager-compact-light")
        compose.onNodeWithTag("nav-FEATURES").performClick()
        renderFrames()
        compose.onNodeWithTag("nav-FEATURES").assertIsSelected()
        compose.onNodeWithTag("settings-category-CLEANUP").performScrollTo().assertIsDisplayed()
        pressBack()
        compose.onNodeWithTag("nav-HOME").assertIsSelected()
    }
}
