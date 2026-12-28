package io.github.meiyongai.toki.subtitle.ui.screen

import android.app.Application
import android.os.Looper
import android.view.View.MeasureSpec
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import io.github.meiyongai.toki.subtitle.R
import io.github.meiyongai.toki.subtitle.provider.ManualHostAdaptation
import io.github.meiyongai.toki.subtitle.util.AppLanguage
import io.github.meiyongai.toki.subtitle.util.LocaleHelper
import io.github.meiyongai.toki.subtitle.util.TikTokInstallStatus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
import org.robolectric.shadows.ShadowDialog

/** Render the manager dialog without a real shell, installed hosts or permission requests. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w320dp-h1000dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class HostControlPanelTest {
    @get:Rule val compose = createEmptyComposeRule()
    private lateinit var controller: ActivityController<ComponentActivity>
    private lateinit var view: ComposeView
    private val global = ManualHostAdaptation.packages.first()
    private val trill = ManualHostAdaptation.packages.last()
    private var hosts by mutableStateOf<List<TikTokInstallStatus>?>(
        listOf(TikTokInstallStatus(true, global, "47.6.3"), TikTokInstallStatus(true, trill, "47.1.4"))
    )
    private var selected by mutableStateOf<String?>(trill)
    private var access by mutableStateOf(ShellAccess.REQUESTABLE)
    private var busy by mutableStateOf(false)
    private var feedback by mutableStateOf<Int?>(null)
    private val actions = mutableListOf<Pair<String?, HostAction>>()
    private var permissions = 0
    private var managers = 0
    private var dismissals = 0

    @Before fun createHost() {
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup().visible()
        view = ComposeView(controller.get())
        controller.get().setContentView(view)
    }

    @After fun destroyHost() {
        compose.runOnUiThread { view.disposeComposition() }
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun scene(language: AppLanguage = AppLanguage.ENGLISH) {
        val activity = controller.get()
        val ctx = LocaleHelper.wrapContext(activity, language, activity.resources.configuration)
        view.setContent {
            CompositionLocalProvider(LocalContext provides ctx, LocalConfiguration provides ctx.resources.configuration) {
                MaterialTheme {
                    HostControlPanel(hosts, selected, access, busy, feedback,
                        onSelect = { selected = it }, onPermission = { permissions++ }, onManager = { managers++ },
                        onAction = { actions += selected to it }, onDismiss = { dismissals++ })
                }
            }
        }
        // Robolectric's paused looper does not always measure a new dialog window on the first frame.
        repeat(2) { layoutDialogFrame() }
        compose.waitForIdle()
        compose.waitUntil(10_000) {
            layoutDialogFrame()
            compose.onAllNodesWithText(ctx.getString(R.string.host_control_title)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    // The panel lives in its own window. A state change can add/remove whole rows
    // after initial measurement. Drive that window before Espresso waits for layout.
    private fun layoutDialogFrame() {
        compose.mainClock.advanceTimeByFrame()
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(16))
        compose.runOnUiThread {
            val activityRoot = controller.get().window.decorView
            val dialog = ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.window?.decorView
            for (root in listOfNotNull(activityRoot, dialog)) {
                root.measure(MeasureSpec.makeMeasureSpec(320, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(1000, if (root === activityRoot) MeasureSpec.EXACTLY else MeasureSpec.AT_MOST))
                root.layout(0, 0, root.measuredWidth, root.measuredHeight)
            }
        }
    }

    private fun changePanelState(update: () -> Unit) {
        compose.runOnIdle { update() }
        // The first frame delivers the snapshot, the second measures recomposed rows.
        repeat(2) { layoutDialogFrame() }
    }

    @Test fun requestDoesNotStopTheHostAndNeverOffersSuForAnAdbEnvironment() {
        scene(AppLanguage.SIMPLIFIED_CHINESE)
        compose.onNodeWithTag("control-host:$trill").assertIsSelected()
        compose.onNodeWithText("结束").assertIsNotEnabled()
        compose.onNodeWithText("重启").assertIsNotEnabled()
        compose.onNodeWithText("请求 Shizuku 授权").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(1, permissions)
            assertTrue(actions.isEmpty())
        }
        compose.onNodeWithText("启动").performScrollTo().performClick()
        compose.onNodeWithText("使用 Root（su）重启").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(listOf(trill to HostAction.START), actions)
        }
    }

    @Test fun noEnvironmentHidesPermissionsAndKeepsOnlyNormalLaunch() {
        access = ShellAccess.HIDDEN
        scene()
        compose.onNodeWithTag("permission-status").assertDoesNotExist()
        for (text in listOf("Restart with Root (su)", "Stop", "Restart")) {
            compose.onNodeWithText(text).assertDoesNotExist()
        }
        compose.onNodeWithText("Start").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf(trill to HostAction.START), actions) }
    }

    @Test fun directSuAuthorizationAndRestartAreSeparateActions() {
        access = ShellAccess.SU_REQUESTABLE
        scene(AppLanguage.SIMPLIFIED_CHINESE)
        compose.onNodeWithText("请求 Root 授权").performScrollTo().performClick()
        changePanelState { access = ShellAccess.SU_DENIED }
        compose.onNodeWithText("使用 Root（su）重启").assertIsNotEnabled()
        compose.onNodeWithText("请求 Shizuku 授权").assertDoesNotExist()
        changePanelState { access = ShellAccess.SU_GRANTED }
        compose.runOnIdle { assertTrue(actions.isEmpty()); assertEquals(1, permissions) }
        compose.onNodeWithText("使用 Root（su）重启").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf(trill to HostAction.ROOT_RESTART), actions) }
    }

    @Test fun grantedShizukuUsesTheChosenHostAndLocksControlsDuringExecution() {
        access = ShellAccess.ADB
        scene()
        compose.onNodeWithText("Shizuku · ADB access granted").assertExists()
        compose.onNodeWithText("Restart with Root (su)").assertDoesNotExist()
        compose.onNodeWithTag("control-host:$global").performClick().assertIsSelected()
        compose.onNodeWithText("Stop").performScrollTo().performClick()
        changePanelState { busy = true }
        compose.onNodeWithTag("control-host:$trill").assertIsNotEnabled()
        for (label in listOf("Start", "Stop", "Restart", "Close")) {
            compose.onNodeWithText(label).assertIsNotEnabled()
        }
        changePanelState {
            assertEquals(0, dismissals)
            busy = false
            access = ShellAccess.ROOT
            feedback = R.string.host_control_stopped
        }
        compose.onNodeWithText("Shizuku · Root access granted").assertExists()
        compose.onNodeWithText("TikTok stopped.").assertExists()
        compose.onNodeWithText("Restart with Root (su)").assertDoesNotExist()
        compose.onNodeWithText("Restart").performScrollTo().performClick()
        compose.onNodeWithText("Close").performClick()
        compose.runOnIdle {
            assertEquals(1, dismissals)
            assertEquals(listOf(global to HostAction.STOP, global to HostAction.RESTART), actions)
        }
    }

    @Test fun unavailableShizukuOffersManagerOnlyForInstalledStates() {
        access = ShellAccess.MISSING
        scene(AppLanguage.ZH_HANT_TW)
        compose.onNodeWithText("開啟 Shizuku 管理器").assertDoesNotExist()
        for (state in listOf(ShellAccess.DENIED, ShellAccess.UNSUPPORTED, ShellAccess.OFFLINE)) {
            changePanelState { access = state }
            compose.onNodeWithText("開啟 Shizuku 管理器").performScrollTo().performClick()
            compose.onNodeWithText("啟動").assertIsEnabled()
            compose.onNodeWithText("結束").assertIsNotEnabled()
            compose.onNodeWithText("重新啟動").assertIsNotEnabled()
        }
        compose.runOnIdle {
            assertEquals(3, managers)
            assertEquals(0, permissions)
            assertTrue(actions.isEmpty())
        }
    }

    @Test fun noActionCanRunWhileTargetsLoadOrAfterTheChosenHostDisappears() {
        hosts = null
        access = ShellAccess.CHECKING
        scene()
        compose.onNodeWithText("Start").assertIsNotEnabled()
        changePanelState {
            access = ShellAccess.ADB
            hosts = listOf(TikTokInstallStatus(true, global), TikTokInstallStatus(false, trill))
        }
        compose.onNodeWithTag("control-host:$trill").assertDoesNotExist()
        compose.onNodeWithTag("control-host:$global").assertIsNotSelected()
        for (label in listOf("Start", "Stop", "Restart")) {
            compose.onNodeWithText(label).assertIsNotEnabled()
        }
        compose.runOnIdle { assertTrue(actions.isEmpty()) }
    }
}
