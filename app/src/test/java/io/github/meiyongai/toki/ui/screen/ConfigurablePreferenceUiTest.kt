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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.unit.dp
import io.github.meiyongai.toki.subtitle.ui.component.ConfigurablePreferenceItem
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
class ConfigurablePreferenceUiTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun titleSummaryPaddingAndChevronOpenSettingsWithoutChangingTheSwitch() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup().visible()
        val view = ComposeView(controller.get())
        controller.get().setContentView(view)
        val title = "按播放量筛选"
        val description = "已设置下限和上限，点击这里修改"
        var opened = 0
        var changes = 0
        try {
            view.setContent {
                var active by remember { mutableStateOf(false) }
                MaterialTheme {
                    Column {
                        ConfigurablePreferenceItem(title, description, active,
                            { active = it; changes++ }, RoundedCornerShape(10.dp), { opened++ })
                    }
                }
            }
            compose.waitForIdle()
            val toggle = compose.onNodeWithContentDescription(title)
            val card = compose.onNodeWithText(title)
            val bounds = toggle.fetchSemanticsNode().boundsInRoot
            val container = card.fetchSemanticsNode().boundsInRoot
            assertEquals(48f, bounds.width, 1f)
            assertEquals(48f, bounds.height, 1f)
            val start = bounds.left - container.left
            val end = bounds.right - container.left
            fun tap(x: Float, y: Float) {
                card.performTouchInput { click(Offset(x, y)) }
                compose.waitForIdle()
            }
            for (enabled in listOf(false, true)) {
                val initial = opened
                val previous = changes
                tap(36f, 20f)
                tap(36f, container.height - 18f)
                tap(6f, container.height / 2)
                tap(start - 2f, container.height / 2)
                tap(end + 2f, container.height / 2)
                tap(container.width - 21f, container.height / 2)
                assertEquals(initial + 6, opened)
                assertEquals(previous, changes)
                if (enabled) toggle.assertIsOn() else toggle.assertIsOff()
                tap((start + end) / 2, container.height / 2)
                assertEquals(previous + 1, changes)
                assertEquals(initial + 6, opened)
                if (enabled) toggle.assertIsOff() else toggle.assertIsOn()
            }
        } finally {
            compose.runOnUiThread { view.disposeComposition() }
            controller.pause().stop().destroy()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }
}
