package io.github.meiyongai.toki.subtitle.ui.component

import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performScrollTo
import io.github.meiyongai.toki.subtitle.ui.screen.HostStatusSection
import io.github.meiyongai.toki.subtitle.ui.screen.ManualHostAdaptationContent
import io.github.meiyongai.toki.subtitle.provider.ManualHostAdaptation
import io.github.meiyongai.toki.subtitle.util.TikTokInstallStatus
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.MultiParagraph
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.meiyongai.toki.subtitle.R
import io.github.meiyongai.toki.subtitle.ui.screen.CustomGpsDialog
import io.github.meiyongai.toki.subtitle.ui.screen.CustomLanguageDialog
import io.github.meiyongai.toki.subtitle.ui.screen.CustomTimeZoneDialog
import io.github.meiyongai.toki.subtitle.ui.screen.HookFeatureReport
import io.github.meiyongai.toki.subtitle.ui.screen.HookProcessReport
import io.github.meiyongai.toki.subtitle.ui.screen.HookStatusCatalog
import io.github.meiyongai.toki.subtitle.ui.screen.HookStatusContent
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
import kotlin.math.ceil
import java.io.File

/** 使用真实Compose测量和Android字体在本地验证多语言控件，不启动Toki或TikTok。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w320dp-h1000dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class MultilingualLayoutTest {
    @get:Rule val compose = createEmptyComposeRule()
    private lateinit var controller: ActivityController<ComponentActivity>
    private lateinit var composeView: ComposeView
    private var language by mutableStateOf(AppLanguage.ENGLISH)
    private var fontScale by mutableStateOf(1f)
    private val representativeTags = setOf("en", "de-DE", "ar", "zh-Hans")

    @Test fun preferenceSpringFramesClampOnlyNegativeCorners() {
        val size = androidx.compose.ui.geometry.Size(320f, 128f)
        val density = Density(2.5f)
        val negative = (-0.00573f).dp
        for (direction in LayoutDirection.entries) {
            for (mask in 0..15) {
                fun radius(bit: Int) = if (mask and bit != 0) negative else bit.dp
                fun expected(bit: Int) = if (mask and bit != 0) 0.dp else bit.dp
                val frame = preferenceFrameShape(radius(1), radius(2), radius(4), radius(8))
                val reference = GroupCornerShape(expected(1), expected(2), expected(4), expected(8))
                assertEquals(reference.createOutline(size, direction, density), frame.createOutline(size, direction, density))
            }
        }
    }

    @Test fun groupedPreferenceReleaseAndRapidRepressKeepRendering() {
        var clicks = 0
        setScene {
            Column {
                repeat(3) { index ->
                    PreferenceItem("Row $index", shape = getGroupedShape(index, 3), onClick = { clicks++ })
                }
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        try {
            val canvas = Canvas(Bitmap.createBitmap(320, 400, Bitmap.Config.ARGB_8888))
            fun frames(count: Int) {
                repeat(count) {
                    compose.mainClock.advanceTimeByFrame()
                    compose.runOnUiThread { composeView.draw(canvas) }
                }
            }
            for (index in listOf(0, 1, 1, 2)) {
                val row = compose.onNodeWithText("Row $index")
                row.performTouchInput { down(center) }
                frames(if (index == 1) 4 else 14)
                row.performTouchInput { up() }
                frames(if (index == 1) 2 else 24)
            }
            frames(36)
        } finally {
            compose.mainClock.autoAdvance = true
        }
        compose.runOnIdle { assertEquals(4, clicks) }
    }

    /**
     * 无描述的话题与创作者过滤开关在全部语言及放大字体下完整显示，并保持点击交互。
     * @return Unit；无入参。
     * Callers: JUnit。
     */
    @Test fun recommendationSwitchesAreReadableAndInteractiveAcrossLanguages() {
        var checked by mutableStateOf(false)
        var changes = 0
        var titleResource by mutableStateOf(R.string.feature_filter_topics)
        setScene {
            SwitchPreferenceItem(
                title = LocalContext.current.getString(titleResource),
                checked = checked,
                onCheckedChange = { checked = it; changes++ },
                shape = getGroupedShape(0, 1)
            )
        }
        val screenshots = representativeTags + setOf("ur", "ja-JP")
        val cases = listOf(
            Triple(R.string.feature_filter_topics, "topics", "Hide suggested topics"),
            Triple(R.string.feature_filter_creators, "creators", "Hide suggested creators")
        )
        for ((resource, name, englishTitle) in cases) {
            compose.runOnIdle { titleResource = resource; checked = false; changes = 0 }
            for (selected in AppLanguage.entries.filter { it != AppLanguage.SYSTEM }) {
                for (scale in listOf(1f, 1.5f)) {
                    compose.runOnIdle { language = selected; fontScale = scale }
                    layoutScene()
                    compose.waitForIdle()
                    if (selected.languageTag in screenshots) {
                        saveScreenshot("$name-${selected.languageTag}-$scale")
                    }
                    assertNoTextOverflow("$name/${selected.languageTag}/$scale")
                }
            }
            compose.runOnIdle { language = AppLanguage.ENGLISH; fontScale = 1f }
            layoutScene()
            compose.onNodeWithText(englishTitle).performClick()
            compose.runOnIdle {
                assertTrue(checked)
                assertEquals(1, changes)
            }
        }
    }

    /**
     * 建立仅供控件测试的Activity，不加载业务入口或设备连接。
     * @return Unit；无入参。
     * Callers: JUnit。
     */
    @Test fun manualAdaptationEntryAppearsImmediatelyBelowHost() {
        language = AppLanguage.entries.first { it.languageTag == "zh-Hans" }
        setScene { HostStatusSection(TikTokInstallStatus(true, ManualHostAdaptation.packages[0], "47.6.3", 476030)) }
        val host = compose.onNodeWithText("v47.6.3").fetchSemanticsNode().boundsInRoot
        val entry = compose.onNodeWithText("手动选择适配").fetchSemanticsNode().boundsInRoot
        assertTrue(entry.top >= host.bottom)
        assertNoTextOverflow("manual-home")
        saveScreenshot("manual-adaptation-home-zh-Hans")
    }

    @Test fun manualAdaptationHostChoicesAreExclusiveAndUnavailableHostIsDisabled() {
        val global = ManualHostAdaptation.packages[0]; val trill = ManualHostAdaptation.packages[1]
        var hosts by mutableStateOf(listOf(TikTokInstallStatus(true, global, "47.6.3"), TikTokInstallStatus(false, trill)))
        var selected by mutableStateOf<String?>(global)
        setScene(horizontalPadding = 16.dp) {
            ManualHostAdaptationContent(hosts, selected, null, false, null, { selected = it }, {})
        }
        compose.onNodeWithTag("manual-host:$global").assertIsSelected().assertIsEnabled()
        compose.onNodeWithTag("manual-host:$trill").assertIsNotEnabled().assertIsNotSelected()
        compose.runOnIdle { hosts = listOf(hosts[0], TikTokInstallStatus(true, trill, "47.5.3")) }
        compose.onNodeWithTag("manual-host:$trill").performClick().assertIsSelected()
        compose.onNodeWithTag("manual-host:$global").assertIsNotSelected()
        compose.runOnIdle { assertEquals(trill, selected) }
    }

    @Test fun manualAdaptationContentFitsNarrowScreensAndLargeFonts() {
        val global = ManualHostAdaptation.packages[0]; val trill = ManualHostAdaptation.packages[1]
        setScene(horizontalPadding = 16.dp) {
            ManualHostAdaptationContent(listOf(TikTokInstallStatus(true, global, "47.6.3"),
                TikTokInstallStatus(false, trill)), global, null, false, null, {}, {})
        }
        for (tag in listOf("en", "zh-Hans", "zh-Hant-TW")) for (scale in listOf(1f, 1.5f)) {
            compose.runOnIdle { language = AppLanguage.entries.first { it.languageTag == tag }; fontScale = scale }
            layoutScene()
            compose.waitForIdle()
            assertNoTextOverflow("manual-dialog/$tag/$scale")
            saveScreenshot("manual-adaptation-$tag-$scale")
        }
    }

    @Test fun savedAdaptationIsARequestNotASuccessReceiptAndLocksChoices() {
        val host = ManualHostAdaptation.packages[0]
        var opened: String? = null
        language = AppLanguage.entries.first { it.languageTag == "zh-Hans" }
        setScene(horizontalPadding = 16.dp) {
            ManualHostAdaptationContent(listOf(TikTokInstallStatus(true, host, "47.6.3")), host, host, false, null,
                { fail("Saved selection must stay locked") }, { opened = it })
        }
        compose.onNodeWithTag("manual-host:$host").assertIsNotEnabled()
        val message = compose.onNodeWithTag("manual-adaptation-saved").fetchSemanticsNode().config[SemanticsProperties.Text].joinToString()
        assertTrue(message.contains("请求已保存")); assertTrue(message.contains("强行停止"))
        assertTrue(message.contains("不要清除数据")); assertFalse(message.contains("适配成功"))
        compose.onNodeWithText("打开所选宿主").performScrollTo().assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(host, opened) }
        assertNoTextOverflow("manual-saved")
        saveScreenshot("manual-adaptation-saved-zh-Hans")
    }

    @Test fun monitorDialogRecoversSavedSecondHostBeforeParentLoads() {
        val (global, trill) = ManualHostAdaptation.packages
        val activity = controller.get()
        io.github.meiyongai.toki.subtitle.hook.HostCompatibilityPreview.rememberHost(activity, trill)
        setScene {
            io.github.meiyongai.toki.subtitle.ui.screen.ManualHostAdaptationDialog(
                initialHost = null,
                loadHosts = { listOf(TikTokInstallStatus(true, global), TikTokInstallStatus(true, trill)) },
                onDismiss = {}
            )
        }
        waitForHostChoice(trill)
        compose.onNodeWithTag("manual-host:$trill").assertIsSelected()
        compose.onNodeWithTag("manual-host:$global").performClick().assertIsSelected()
        compose.onNodeWithTag("manual-host:$trill").assertIsNotSelected()
    }

    @Test fun localModeExplainsModuleUpdatesWithoutClaimingFrameworkActivation() {
        language = AppLanguage.entries.first { it.languageTag == "zh-Hans" }
        setScene {
            io.github.meiyongai.toki.subtitle.ui.screen.LSPosedStatusCard(
                io.github.meiyongai.toki.subtitle.util.LSPosedStatus(),
                io.github.meiyongai.toki.subtitle.ui.screen.HostRuntimeState(
                    io.github.meiyongai.toki.subtitle.ui.screen.HostPackageMode.LOCAL_TOKI,
                    io.github.meiyongai.toki.subtitle.R.string.host_scan_no_response))
        }
        compose.onNodeWithText("LSPatch 集成模式").assertExists()
        compose.onNodeWithText("LSPatch 本地模式").assertDoesNotExist()
        compose.onNodeWithText("更新独立应用不会替换内嵌模块", substring = true).assertExists()
        compose.onNodeWithText("尚未收到 TikTok 回应", substring = true).assertExists()
        compose.onNodeWithText("等待框架配置同步", substring = true).assertDoesNotExist()
        compose.onNodeWithText("未在 LSPosed", substring = true).assertDoesNotExist()
    }

    private fun waitForHostChoice(host: String) {
        // Let the dialog attach before measuring its separate window on the paused looper.
        compose.waitForIdle()
        compose.waitUntil(10_000) {
            org.robolectric.shadows.ShadowDialog.getLatestDialog()?.window?.decorView?.let { view ->
                compose.runOnUiThread {
                    view.measure(android.view.View.MeasureSpec.makeMeasureSpec(320, android.view.View.MeasureSpec.EXACTLY),
                        android.view.View.MeasureSpec.makeMeasureSpec(1000, android.view.View.MeasureSpec.AT_MOST))
                    view.layout(0, 0, view.measuredWidth, view.measuredHeight)
                }
            }
            compose.mainClock.advanceTimeByFrame()
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(16))
            compose.onAllNodesWithTag("manual-host:$host").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test fun homeDialogRestoresAnUnsyncedRequestAndPublishesWithoutLaunchingHost() {
        val host = ManualHostAdaptation.packages[0]
        val activity = controller.get()
        shadowOf(activity.packageManager).installPackage(android.content.pm.PackageInfo().apply {
            packageName = host; versionName = "47.6.3"; longVersionCode = 476030
            applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = host }
        })
        // Other full-suite host-entry tests use this process-wide singleton; this scene is a fresh manager process.
        fun field(type: Class<*>, name: String) = type.getDeclaredField(name).apply { isAccessible = true }
        val client = io.github.meiyongai.toki.subtitle.provider.ConfigClient::class.java
        val storage = io.github.meiyongai.toki.subtitle.provider.ConfigStore::class.java
        for (name in listOf("listeners", "stateListeners")) (field(client, name).get(null) as MutableCollection<*>).clear()
        for (name in listOf("initialized", "host")) field(client, name).set(null, false)
        for (name in listOf("connectionChanged", "hostSessionTransform", "effectiveCache")) field(client, name).set(null, null)
        val store = field(client, "store").get(null)
        for (name in listOf("current", "syncError", "local", "remote")) field(storage, name).set(store, null)
        for (name in listOf("isReady", "host")) field(storage, name).set(store, false)
        io.github.meiyongai.toki.subtitle.provider.ConfigClient.init(activity)
        // Match the home screen's initial preferences read. The paused Robolectric looper
        // must finish the initial disk load before the dialog reads it on Dispatchers.IO.
        assertNull(io.github.meiyongai.toki.subtitle.hook.HostCompatibilityPreview.preferredHost(activity))
        // Keep the actual save and readback. The process-wide preview queue otherwise
        // schedules ordered broadcasts after this paused Robolectric scene is destroyed.
        val previews = mutableListOf<Pair<String, String>>()
        val published = activity.getSharedPreferences("manual-request-published", android.content.Context.MODE_PRIVATE)
        language = AppLanguage.entries.first { it.languageTag == "zh-Hans" }
        setScene {
            HostStatusSection(TikTokInstallStatus(true, host, "47.6.3", 476030), adaptationDialog = { initial, dismiss ->
                io.github.meiyongai.toki.subtitle.ui.screen.ManualHostAdaptationDialog(initial,
                    loadHosts = { ctx -> io.github.meiyongai.toki.subtitle.util.TikTokVersionHelper.getInstalledTikTokStatuses(ctx) },
                    saveRequest = { ctx, target -> io.github.meiyongai.toki.subtitle.ui.screen.saveManualHostAdaptation(ctx, target) { _, selected, request, automatic ->
                        assertTrue(automatic)
                        previews.add(selected to request)
                    } },
                    onDismiss = dismiss)
            })
        }
        fun openDialog() {
            compose.onNodeWithText("手动选择适配").performClick()
            try {
                waitForHostChoice(host)
            } catch (error: Throwable) {
                val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog()
                val roots = compose.onAllNodes(isRoot(), useUnmergedTree = true).printToString(maxDepth = 20)
                throw AssertionError("Dialog=${dialog?.isShowing}; installed=${io.github.meiyongai.toki.subtitle.util.TikTokVersionHelper.getInstalledTikTokStatuses(activity)}; roots=$roots", error)
            }
        }
        fun waitForPendingState() {
            compose.waitUntil(10_000) {
                compose.mainClock.advanceTimeByFrame()
                shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(16))
                compose.onAllNodes(hasText("重新适配请求已保存在本机，正在等待框架配置同步。"))
                    .fetchSemanticsNodes().isNotEmpty()
            }
        }
        openDialog()
        compose.onNodeWithTag("manual-host:$host").assertIsSelected()
        compose.onNodeWithText("重新适配").assertIsEnabled().performClick()
        waitForPendingState()
        compose.onNodeWithTag("manual-host:$host").assertIsEnabled()
        compose.onNodeWithText("重新适配").assertIsEnabled()
        compose.onNodeWithText("应用信息").assertDoesNotExist()
        compose.onNodeWithTag("manual-adaptation-saved").assertDoesNotExist()
        val stored = io.github.meiyongai.toki.subtitle.provider.ConfigClient.getString(ManualHostAdaptation.KEY, "")
        assertTrue(ManualHostAdaptation.requested(stored, host))
        assertEquals(listOf(host to ManualHostAdaptation.requestId(stored, host)), previews)
        assertNull(published.getString(ManualHostAdaptation.KEY, null))
        compose.onNodeWithText("关闭").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("manual-host:$host").assertDoesNotExist()
        openDialog()
        waitForPendingState()
        assertEquals(stored, io.github.meiyongai.toki.subtitle.provider.ConfigClient.getString(ManualHostAdaptation.KEY, ""))
        assertTrue(io.github.meiyongai.toki.subtitle.provider.ConfigClient.connectFramework { published })
        assertEquals(stored, published.getString(ManualHostAdaptation.KEY, null))
        compose.onNodeWithTag("manual-host:$host").assertIsSelected()
        compose.onNodeWithText("重新适配").assertIsEnabled().performClick()
        compose.waitUntil(10_000) {
            compose.mainClock.advanceTimeByFrame()
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(16))
            compose.onAllNodesWithTag("manual-adaptation-saved").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("应用信息").assertIsEnabled()
        val savedMessage = compose.onNodeWithTag("manual-adaptation-saved").fetchSemanticsNode().config[SemanticsProperties.Text].joinToString()
        assertTrue("Dialog body must keep the selected Chinese locale", savedMessage.contains("请求已保存"))
        assertTrue(ManualHostAdaptation.pending(published.getString(ManualHostAdaptation.KEY, null), host, ""))
        assertFalse(ManualHostAdaptation.requested(published.getString(ManualHostAdaptation.KEY, null), ManualHostAdaptation.packages[1]))
        assertEquals(2, previews.size)
        assertEquals(host to ManualHostAdaptation.requestId(published.getString(ManualHostAdaptation.KEY, null), host), previews.last())
        assertNull(shadowOf(activity).nextStartedActivity)
        val bitmap = compose.runOnIdle {
            val view = requireNotNull(org.robolectric.shadows.ShadowDialog.getLatestDialog().window).decorView
            Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
        }
        val directory = File("build/reports/ui-polish")
        check(directory.isDirectory || directory.mkdirs())
        File(directory, "manual-adaptation-real-dialog-saved.png").outputStream().use {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }

    @Before fun createHost() {
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup().visible()
        composeView = ComposeView(controller.get())
        controller.get().setContentView(composeView)
    }

    /**
     * 先释放测试拥有的Composition和弹窗，再销毁Activity并执行已提交的主线程清理任务。
     * 保证Compose调度器完成清理，避免Robolectric重置消息队列后仍保留“已提交”的任务状态。
     * @return Unit；无入参。
     * Callers: JUnit。
     */
    @After fun destroyHost() {
        compose.runOnUiThread { composeView.disposeComposition() }
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /**
     * 全部语言在320dp窄屏、标准和放大字体下均完整测量，无文字被控件裁切。
     * @return Unit；无入参。
     * Callers: JUnit。
     */
    @Test fun controlsKeepCompleteTextAcrossLanguagesAndFontScales() {
        setScene {
            val strings = LocalContext.current.resources
            CompactPreferenceSwitch(strings.getString(R.string.clean_on_play), true, {})
            CompactPreferenceSwitch(strings.getString(R.string.environment_follow_region), true, {})
            CompactPreferenceActions(strings.getString(R.string.region_select_preset), {},
                strings.getString(R.string.region_custom_parameters), {})
            CompactPreferenceActions(strings.getString(R.string.speed_add_option), {},
                strings.getString(R.string.speed_restore), {}, firstOutlined = true)
            CompactPreferenceCategories(listOf(R.string.keyword_description, R.string.keyword_tag, R.string.keyword_author)
                .map { strings.getString(R.string.keyword_category_count, strings.getString(it), 123) }, 0, {})
        }
        for (selected in AppLanguage.entries.filter { it != AppLanguage.SYSTEM }) {
            for (scale in listOf(1f, 1.5f)) {
                compose.runOnIdle { language = selected; fontScale = scale }
                layoutScene()
                compose.waitForIdle()
                assertNoTextOverflow("${selected.languageTag}/$scale")
                if (selected.languageTag in representativeTags) saveScreenshot("controls-${selected.languageTag}-$scale")
            }
        }
    }

    /**
     * 在窄屏和放大字体下验证状态页的长标题、状态及问题说明，覆盖左右两种阅读方向。
     * @return Unit；无入参。
     * Callers: JUnit。
     */
    @Test fun statusRowsKeepTitlesAndStatesReadable() {
        val reports = HookStatusCatalog.features.mapIndexed { index, definition ->
            definition.id to when (index % 4) {
                0 -> HookFeatureReport(enabled = true, state = "已注册", registered = 1)
                1 -> HookFeatureReport(enabled = false)
                2 -> HookFeatureReport(enabled = true, state = "注册失败，已撤销")
                else -> HookFeatureReport(enabled = true)
            }
        }.toMap()
        val session = HookProcessReport("test.tiktok", 0L, reports)
        setScene(horizontalPadding = 0.dp) { HookStatusContent(listOf(session), null) }
        for (selected in AppLanguage.entries.filter { it.languageTag in representativeTags }) {
            for (scale in listOf(1f, 1.5f)) {
                compose.runOnIdle { language = selected; fontScale = scale }
                layoutScene()
                for (index in listOf(0, 6, 12, 17)) {
                    compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex)).performScrollToIndex(index)
                    assertNoTextOverflow("status/${selected.languageTag}/$scale/$index")
                    if (index == 0) saveScreenshot("status-${selected.languageTag}-$scale")
                }
            }
        }
    }

    /**
     * 验证语言、时区与位置预设在窄弹窗内完整显示名称和标识，不将后者挤成窄列。
     * @return Unit；无入参。
     * Callers: JUnit。
     */
    @Test fun presetDialogsKeepNamesAndValuesReadable() {
        var page by mutableStateOf(0)
        setScene {
            when (page) {
                0 -> CustomLanguageDialog("en-US", {}, {})
                1 -> CustomTimeZoneDialog("America/New_York", {}, {})
                else -> CustomGpsDialog("40.7128", "-74.0060", {}, { _, _ -> })
            }
        }
        for (selected in AppLanguage.entries.filter { it.languageTag in representativeTags }) {
            for (scale in listOf(1f, 1.5f)) {
                for (preset in 0..2) {
                    compose.runOnIdle { language = selected; fontScale = scale; page = preset }
                    layoutScene()
                    compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex)).performScrollToIndex(3)
                    assertNoTextOverflow("preset/$preset/${selected.languageTag}/$scale")
                }
            }
        }
    }

    /**
     * 文字尺寸自适应之后两个按钮仍各调用一次原始回调。
     * @return Unit；无入参。
     * Callers: JUnit。
     */
    @Test fun compactActionsRetainClickCallbacks() {
        var firstClicks = 0
        var secondClicks = 0
        setScene {
            CompactPreferenceActions("A long primary action", { firstClicks++ },
                "A long secondary action", { secondClicks++ })
        }
        compose.onNodeWithText("A long primary action").performClick()
        compose.onNodeWithText("A long secondary action").performClick()
        compose.runOnIdle {
            assertEquals(1, firstClicks)
            assertEquals(1, secondClicks)
        }
    }

    /**
     * 验证布局断言确实识别被裁切的文字，不将测试接口的测量修正变成无效检查。
     * @return Unit；无入参。
     * Callers: JUnit。
     */
    @Test fun overflowCheckRejectsClippedText() {
        setScene { Text("This text must not fit", Modifier.width(30.dp).height(10.dp), softWrap = false) }
        assertThrows(AssertionError::class.java) { assertNoTextOverflow("intentional clipping") }
    }

    /**
     * 在固定窄屏容器中提供当前语言及字体配置，以重复测量同一控件树。
     * @param horizontalPadding 模拟页面和配置卡片的总水平内边距；自带边距的页面传零。
     * @param content 不访问业务状态的待验证Compose控件。
     * @return Unit。
     * Callers: 本类布局和交互测试。
     */
    private fun setScene(horizontalPadding: Dp = 32.dp, content: @Composable () -> Unit) {
        composeView.setContent {
            val activity = controller.get()
            val context = LocaleHelper.wrapContext(activity, language, activity.resources.configuration)
            val direction = if (context.resources.configuration.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL)
                LayoutDirection.Rtl else LayoutDirection.Ltr
            CompositionLocalProvider(
                LocalContext provides context,
                LocalConfiguration provides context.resources.configuration,
                LocalDensity provides Density(1f, fontScale),
                LocalLayoutDirection provides direction
            ) {
                MaterialTheme {
                    Surface {
                        Column(Modifier.width(320.dp).padding(horizontal = horizontalPadding, vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            content()
                        }
                    }
                }
            }
        }
        layoutScene()
        compose.waitForIdle()
    }

    // In PAUSED mode the decor may be waiting for traversal after a configuration change.
    // Drive both the activity and its own dialog before asking Espresso for an idle tree.
    private fun layoutScene() {
        repeat(2) {
            compose.mainClock.advanceTimeByFrame()
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(16))
            compose.runOnUiThread {
                val activityRoot = controller.get().window.decorView
                val dialogRoot = org.robolectric.shadows.ShadowDialog.getLatestDialog()
                    ?.takeIf { it.isShowing }?.window?.decorView
                for (root in listOfNotNull(activityRoot, dialogRoot)) {
                    val spec = android.view.View.MeasureSpec.EXACTLY
                    root.measure(android.view.View.MeasureSpec.makeMeasureSpec(320, spec),
                        android.view.View.MeasureSpec.makeMeasureSpec(1000,
                            if (root === activityRoot) spec else android.view.View.MeasureSpec.AT_MOST))
                    root.layout(0, 0, root.measuredWidth, root.measuredHeight)
                }
            }
        }
    }

    /**
     * 用Android View绘制接口保存本地Robolectric结果，检查文字密度、换行与从右向左布局。
     * 不依赖真实设备窗口的PixelCopy请求；所有绘制在测试主线程完成。
     * @param name 包含界面、语言和字体比例的文件名，不含扩展名。
     * @return Unit。
     * Callers: controlsKeepCompleteTextAcrossLanguagesAndFontScales、statusRowsKeepTitlesAndStatesReadable、
     * recommendationSwitchesAreReadableAndInteractiveAcrossLanguages。
     */
    private fun saveScreenshot(name: String) {
        val directory = File("build/reports/ui-polish")
        check(directory.isDirectory || directory.mkdirs())
        val bitmap = compose.runOnIdle {
            val view = controller.get().window.decorView
            Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
        }
        File(directory, "$name.png").outputStream().use { output ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
        }
    }

    /**
     * 按每个Text实际分配到的尺寸检测文字裁切，而非仅检查资源字符串长度。
     * Compose 1.7.5的String语义结果以父级最大宽度重建段落，段落空白宽度不等于控件宽度；
     * 因此沿用其字体和文本参数，按实际尺寸排版并校验完整行宽、行数及所需高度。
     * @param caseName 当前语言和字体缩放，用于测试失败诊断。
     * @return Unit。
     * Callers: controlsKeepCompleteTextAcrossLanguagesAndFontScales。
     */
    private fun assertNoTextOverflow(caseName: String) {
        val texts = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
        val count = texts.fetchSemanticsNodes().size
        assertTrue("$caseName: no text nodes", count > 0)
        for (index in 0 until count) {
            val results = mutableListOf<TextLayoutResult>()
            texts[index].performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
            assertEquals(1, results.size)
            val result = results.single()
            val paragraph = MultiParagraph(
                intrinsics = result.multiParagraph.intrinsics,
                constraints = Constraints(maxWidth = if (result.layoutInput.softWrap) result.size.width
                    else ceil(result.multiParagraph.intrinsics.maxIntrinsicWidth).toInt()),
                maxLines = result.layoutInput.maxLines,
                ellipsis = false
            )
            val diagnostic = "$caseName: ${result.layoutInput.text}; size=${result.size}; " +
                "requiredHeight=${paragraph.height}; lines=${paragraph.lineCount}"
            assertFalse(diagnostic, paragraph.didExceedMaxLines)
            assertTrue(diagnostic, paragraph.height <= result.size.height)
            for (line in 0 until paragraph.lineCount) {
                val lineWidth = paragraph.getLineRight(line) - paragraph.getLineLeft(line)
                assertTrue("$diagnostic; lineWidth=$lineWidth", lineWidth <= result.size.width)
            }
        }
    }
}
