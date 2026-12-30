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
class RepostGuideUiTest {
    // Robolectric reuses a sandbox across classes but supplies a new application.
    // Do not retain a previous test's SharedPreferences in the process singleton.
    @org.junit.Before @org.junit.After fun isolateStore() =
        io.github.meiyongai.toki.subtitle.provider.ConfigClientStateTest().reset()

    @get:Rule val compose = createEmptyComposeRule()

    @Test fun bothControlsPublishOneSettingAndRestoreTheNativePaths() {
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
                        Surface { Column(Modifier.verticalScroll(rememberScrollState())) { PageCleanupSection() } }
                    }
                }
            }
            if (jump == null) compose.waitForIdle()
        }
        val guide = PageCleanupItem.VIDEO_REPOST_GUIDE
        val local = activity.getSharedPreferences(ConfigStore.LOCAL_NAME, 0)
        val wire = activity.getSharedPreferences("guide-test", 0)
        val host = ConfigStore({}, { throw it })
        val gate = RepostGuideLoading()
        val feature = "PageCleanupHook"
        val support = PageCleanupCodeGate.supported(PageCleanupCodeGate.required(guide))
        val plan = HostFeaturePlan(ConfigClient.requestedSnapshot())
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
        fun verify(on: Boolean) {
            compose.waitForIdle()
            assertEquals(on, local.getBoolean(guide.key, false))
            host.reloadHost()
            val requested = host.snapshot()
            assertEquals(ConfigClient.requestedSnapshot().revision, requested.revision)
            assertEquals(on, requested.boolean(guide.key))
            assertTrue(PageCleanupItem.entries.none { it != guide && requested.boolean(it.key) })
            val restored = ConfigArchive.read(ConfigArchive.encode(requested.configuration()).inputStream())
            assertEquals(on, restored[guide.key] ?: false)
            if (feature in plan.liveCandidates(requested)) assertTrue(plan.admitLive(feature))
            val effective = plan.apply(requested)
            assertEquals(on, effective.boolean(guide.key))
            assertEquals(on, HostFeaturePlan(requested).apply(requested).boolean(guide.key))
            val enabled = support.filterTo(linkedSetOf()) { effective.boolean(it.key) }
            gate.configure(false, enabled)
            assertEquals("request", gate.load { "request" })
            gate.configure(true, enabled)
            for (entry in listOf("Vq", "LIZLLL")) {
                assertEquals(if (on) null else entry, gate.load { entry })
            }
        }
        try {
            assertTrue(ConfigClient.connectFramework { wire })
            assertTrue(host.attachHost({ wire }, {}))
            assertEquals(guide.title, cleanupHits("转发给粉丝") { activity.getString(it) }.single().label)
            render()
            verify(false)
            node(guide.title).assertIsDisplayed().assertIsOff().performClick()
            verify(true)
            node(guide.title).assertIsOn()
            compose.runOnUiThread { view.disposeComposition() }
            render()
            node(guide.title).assertIsOn()
            // Robolectric's paused looper must lay out the new window separately.
            node(R.string.page_cleanup_choose).performClick()
            layoutDialog()
            val inner = compose.onNode(hasText(activity.getString(guide.title)) and hasAnyAncestor(isDialog()) and isToggleable())
            inner.assertIsDisplayed().assertIsOn().performClick()
            layoutDialog()
            verify(false)
            inner.assertIsOff()
            node(R.string.common_done).performClick()
            layoutDialog()
            node(guide.title).assertIsOff()
            compose.runOnUiThread { view.disposeComposition() }
            render(CleanupJump(cleanupHits("转发给粉丝") { activity.getString(it) }.single()))
            layoutDialog()
            inner.assertIsDisplayed().assertIsOff().performClick()
            layoutDialog()
            verify(true)
            node(R.string.common_done).performClick()
            layoutDialog()
            node(guide.title).assertIsOn().performClick()
            verify(false)
        } finally {
            compose.runOnUiThread { view.disposeComposition() }
            controller.pause().stop().destroy()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }
}
