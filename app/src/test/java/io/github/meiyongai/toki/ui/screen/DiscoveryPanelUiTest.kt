package io.github.meiyongai.toki.subtitle.ui.screen

import android.app.Application
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.github.meiyongai.toki.subtitle.R
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isToggleable
import io.github.meiyongai.toki.subtitle.hook.HostFeaturePlan
import io.github.meiyongai.toki.subtitle.hook.PageCleanupCodeGate
import io.github.meiyongai.toki.subtitle.hook.RepostGuideLoading
import io.github.meiyongai.toki.subtitle.model.PageCleanupItem
import io.github.meiyongai.toki.subtitle.provider.ConfigArchive
import io.github.meiyongai.toki.subtitle.provider.ConfigStore
import io.github.meiyongai.toki.subtitle.provider.ConfigClient
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [29, 35], qualifiers = "zh-rCN-w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class DiscoveryPanelUiTest {
    // Robolectric reuses a sandbox across classes but supplies a new application.
    // Do not retain a previous test's SharedPreferences in the process singleton.
    @org.junit.Before @org.junit.After fun isolateStore() =
        io.github.meiyongai.toki.subtitle.provider.ConfigClientStateTest().reset()

    @get:Rule val compose = createEmptyComposeRule()

    @Test fun oneEntryOpensAndClosesWithSettingsAndSearch() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup().visible()
        val activity = controller.get()
        ConfigClient.init(activity)
        val view = ComposeView(activity)
        activity.setContentView(view)
        fun node(id: Int) = compose.onNodeWithText(activity.getString(id))
        fun render(jump: CleanupJump? = null) {
            view.setContent {
                MaterialTheme {
                    androidx.compose.runtime.CompositionLocalProvider(LocalCleanupJump provides jump) {
                        Surface { Column(Modifier.verticalScroll(rememberScrollState())) { CleanupDiscoverySection() } }
                    }
                }
            }
            if (jump == null) compose.waitForIdle()
        }
        fun layoutDialog() {
            repeat(4) {
                compose.mainClock.advanceTimeByFrame()
                shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(16))
                compose.runOnUiThread {
                    val main = activity.window.decorView
                    val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog()
                        ?.takeIf { it.isShowing }?.window?.decorView
                    for (root in listOfNotNull(main, dialog)) {
                        val spec = android.view.View.MeasureSpec.EXACTLY
                        root.measure(android.view.View.MeasureSpec.makeMeasureSpec(360, spec),
                            android.view.View.MeasureSpec.makeMeasureSpec(800,
                                if (root === main) spec else android.view.View.MeasureSpec.AT_MOST))
                        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
                    }
                }
            }
        }
        val title = R.string.discovery_title
        val hint = R.string.discovery_hint
        val setting = io.github.meiyongai.toki.subtitle.hook.CleanupDiscovery.ENABLED
        val toggle = compose.onNode(hasText(activity.getString(title)) and isToggleable())
        try {
            render()
            node(title).assertIsDisplayed()
            node(hint).assertDoesNotExist()
            toggle.assertDoesNotExist()
            node(title).performClick()
            layoutDialog()
            toggle.assertIsDisplayed().assertIsOff().performClick()
            layoutDialog()
            toggle.assertIsOn()
            assertTrue(ConfigClient.getBoolean(activity, setting))
            node(R.string.common_done).performClick()
            layoutDialog()
            node(title).assertIsDisplayed()
            node(hint).assertDoesNotExist()
            toggle.assertDoesNotExist()
            assertTrue(ConfigClient.getBoolean(activity, setting))
            compose.runOnUiThread { view.disposeComposition() }
            render(CleanupJump(cleanupHits(activity.getString(title)) { activity.getString(it) }.single()))
            layoutDialog()
            toggle.assertIsDisplayed().assertIsOn().performClick()
            layoutDialog()
            toggle.assertIsOff()
            assertFalse(ConfigClient.getBoolean(activity, setting))
            node(R.string.common_done).performClick()
            layoutDialog()
            node(title).assertIsDisplayed()
            node(hint).assertDoesNotExist()
        } finally {
            compose.runOnUiThread { view.disposeComposition() }
            controller.pause().stop().destroy()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }
}
