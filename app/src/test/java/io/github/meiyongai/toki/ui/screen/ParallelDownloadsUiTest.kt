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
import io.github.meiyongai.toki.subtitle.hook.DownloadParallelism
import io.github.meiyongai.toki.subtitle.hook.OfflineCommentDownloadHook
import io.github.meiyongai.toki.subtitle.hook.OfflineVideoHook
import io.github.meiyongai.toki.subtitle.provider.ConfigClient
import io.github.meiyongai.toki.subtitle.provider.ConfigSchema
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
@Config(application = Application::class, sdk = [35], qualifiers = "zh-rCN-w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class ParallelDownloadsUiTest {
    // Robolectric reuses a sandbox across classes but supplies a new application.
    // Do not retain a previous test's SharedPreferences in the process singleton.
    @org.junit.Before @org.junit.After fun isolateStore() =
        io.github.meiyongai.toki.subtitle.provider.ConfigClientStateTest().reset()

    @get:Rule val compose = createEmptyComposeRule()

    @Test fun warningIsVisibleAndOnlyConfirmationEnablesParallelism() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup().visible()
        val activity = controller.get()
        ConfigClient.init(activity)
        val view = ComposeView(activity)
        activity.setContentView(view)
        fun node(id: Int) = compose.onNodeWithText(activity.getString(id))
        fun render() {
            view.setContent {
                MaterialTheme {
                    Surface { Column(Modifier.verticalScroll(rememberScrollState())) { OfflineVideoSection() } }
                }
            }
            compose.waitForIdle()
        }
        try {
            render()
            val key = ConfigSchema.PARALLEL_DOWNLOADS
            val toggle = R.string.parallel_downloads_title
            val warning = R.string.parallel_downloads_warning
            val confirm = R.string.parallel_downloads_confirm
            val accept = R.string.parallel_downloads_accept
            assertEquals("多线程下载与翻译", activity.getString(toggle))
            node(toggle).assertIsDisplayed().assertIsOff()
            node(warning).assertIsDisplayed()
            node(toggle).performClick()
            node(confirm).assertIsDisplayed()
            assertFalse(ConfigClient.getBoolean(activity, key))
            node(R.string.common_cancel).performClick()
            node(toggle).assertIsOff()
            node(confirm).assertDoesNotExist()
            node(toggle).performClick()
            compose.onNodeWithText(activity.getString(warning) + "\n\n" +
                activity.getString(R.string.parallel_downloads_details)).assertIsDisplayed()
            node(accept).assertIsDisplayed().performClick()
            node(toggle).assertIsOn()
            assertTrue(DownloadParallelism.current())
            assertFalse(ConfigClient.getBoolean(activity, OfflineCommentDownloadHook.KEY))
            assertFalse(ConfigClient.getBoolean(activity, OfflineVideoHook.KEY))
            compose.runOnUiThread { view.disposeComposition() }
            render()
            node(toggle).assertIsOn().performClick()
            node(confirm).assertDoesNotExist()
            node(toggle).assertIsOff()
            node(warning).assertIsDisplayed()
            assertFalse(DownloadParallelism.current())
        } finally {
            compose.runOnUiThread { view.disposeComposition() }
            controller.pause().stop().destroy()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }
}
