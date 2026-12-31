package io.github.meiyongai.toki.subtitle.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.launch
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.meiyongai.toki.subtitle.R
import io.github.meiyongai.toki.subtitle.provider.ConfigClient
import io.github.meiyongai.toki.subtitle.ui.component.FluentDestination
import io.github.meiyongai.toki.subtitle.ui.component.TokiMark
import io.github.meiyongai.toki.subtitle.ui.screen.*

class MainActivity : ComponentActivity() {
    /** Foreground recovery does not restart TikTok or change saved user settings. */
    override fun onResume() {
        super.onResume()
        io.github.meiyongai.toki.subtitle.util.LSPosedStatusHelper.requestConnection(applicationContext)
    }

    /**
     * 活动组件生命周期创建入口。
     *
     * 开启沉浸式无边框布局并绑定自适应主题与双页面主视图树。
     *
     * @param savedInstanceState 界面重建时保存的状态包。
     * @return Unit。
     *
     * Callers:
     * - `android.app.ActivityThread.performLaunchActivity`: 系统启动桌面组件的标准流程。
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        ConfigClient.init(applicationContext)
        io.github.meiyongai.toki.subtitle.util.LSPosedStatusHelper.init()
        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                io.github.meiyongai.toki.subtitle.util.LSPosedStatusHelper.recoverWhileVisible(applicationContext)
            }
        }
        setContent {
            LocalizedTokiApp {
                TokiAppTheme {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background
                    ) {
                        MainAppScreen()
                    }
                }
            }
        }
    }
}

/**
 * 应用全局主题包装器。
 *
 * 根据当前深浅色模式，为独立应用和注入设置提供同一套 Toki 配色、字号与圆角。
 *
 * @param content 子可组合项树。
 * @return Unit。
 *
 * Callers:
 * - `io.github.meiyongai.toki.subtitle.ui.MainActivity.onCreate`: 注入全局主题外观。
 */
@Composable
fun TokiAppTheme(content: @Composable () -> Unit) {
    val darkTheme = isSystemInDarkTheme()
    val context = LocalContext.current

    val colorScheme = tokiColorScheme(context, darkTheme)

    MaterialTheme(
        colorScheme = colorScheme,
        shapes = Shapes(extraSmall = RoundedCornerShape(3.dp), small = RoundedCornerShape(4.dp),
            medium = RoundedCornerShape(6.dp), large = RoundedCornerShape(8.dp), extraLarge = RoundedCornerShape(10.dp)),
        typography = Typography(
            headlineSmall = TextStyle(fontSize = 25.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold),
            titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
            titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold),
            bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
            bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 21.sp),
            bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 18.sp),
            labelLarge = TextStyle(fontSize = 13.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium)),
        content = content
    )
}

/** 共用导航过渡的首页次级页面，不保存与功能开关有关的数据。 */
private enum class ManagerPage(val title: Int) {
    HOME(R.string.nav_home), FEATURES(R.string.nav_features),
    STATUS(R.string.page_hook_status), LANGUAGE(R.string.language_title)
}

@Composable
fun MainAppScreen() {
    val permissions = rememberHostPermissions()
    var controls by rememberSaveable { mutableStateOf(false) }
    if (controls) HostControlDialog(permissions) { controls = false }
    var tab by rememberSaveable { mutableStateOf(ManagerPage.HOME) }
    var secondary by rememberSaveable { mutableStateOf<ManagerPage?>(null) }
    val current = secondary ?: tab
    val holder = rememberSaveableStateHolder()
    val importedRevision by ConfigClient.importedRevision.collectAsState()
    BackHandler(enabled = secondary != null || tab != ManagerPage.HOME) {
        if (secondary != null) secondary = null else tab = ManagerPage.HOME
    }

    @Composable fun destination(page: ManagerPage, compact: Boolean, modifier: Modifier = Modifier) {
        val icon = when (page) {
            ManagerPage.HOME -> Icons.Outlined.Home
            ManagerPage.FEATURES -> Icons.Outlined.Tune
            ManagerPage.STATUS -> Icons.Outlined.MonitorHeart
            ManagerPage.LANGUAGE -> Icons.Outlined.Language
        }
        FluentDestination(stringResource(page.title), icon, current == page, compact,
            modifier.testTag("nav-" + page.name)) {
            if (page == ManagerPage.HOME || page == ManagerPage.FEATURES) {
                tab = page
                secondary = null
            } else secondary = page
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        val wide = maxWidth >= 720.dp
        val showUpdateLabel = maxWidth >= 340.dp
        Row(Modifier.fillMaxSize()) {
            if (wide) Column(Modifier.width(196.dp).fillMaxHeight().verticalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 16.dp).testTag("manager-sidebar"),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.padding(start = 10.dp, bottom = 18.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TokiMark()
                    Text("Toki", style = MaterialTheme.typography.titleLarge)
                }
                ManagerPage.entries.forEach { destination(it, false) }
            }
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (secondary != null) IconButton(onClick = { secondary = null }) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.nav_back))
                    }
                    Text(stringResource(if (current == ManagerPage.FEATURES) R.string.page_features else current.title),
                        Modifier.weight(1f).padding(horizontal = 8.dp), style = MaterialTheme.typography.titleLarge)
                    // Keep the foreground observer mounted across navigation. Only Home has the entry.
                    val context = LocalContext.current
                    AppUpdateSection(onOpenUrl = { openBrowserUrl(context, it) },
                        showLabel = showUpdateLabel, showEntry = current == ManagerPage.HOME)
                    if (!wide && current != ManagerPage.LANGUAGE) IconButton(onClick = { secondary = ManagerPage.LANGUAGE }) {
                        Icon(Icons.Outlined.Language, stringResource(R.string.language_title))
                    }
                    IconButton(onClick = { controls = true }, modifier = Modifier.testTag("manager-controls")) {
                        Icon(Icons.Outlined.PowerSettingsNew, stringResource(R.string.host_control_title))
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                    Box(Modifier.widthIn(max = 1100.dp).fillMaxSize()) {
                        holder.SaveableStateProvider(current.name) {
                            when (current) {
                                ManagerPage.HOME -> HomeScreen(
                                    access = permissions.access, requesting = permissions.pending,
                                    onControlClick = { controls = true },
                                    onHookStatusClick = { secondary = ManagerPage.STATUS },
                                    onLanguageClick = { secondary = ManagerPage.LANGUAGE })
                                ManagerPage.FEATURES -> key(importedRevision) {
                                    TokiSettingsHub(onDiagnostics = { secondary = ManagerPage.STATUS })
                                }
                                ManagerPage.STATUS -> HookStatusSection()
                                ManagerPage.LANGUAGE -> LanguageScreen()
                            }
                        }
                    }
                }
                if (!wide && secondary == null) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
                        .padding(horizontal = 12.dp, vertical = 5.dp).testTag("manager-tabs"),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        destination(ManagerPage.HOME, true, Modifier.weight(1f))
                        destination(ManagerPage.FEATURES, true, Modifier.weight(1f))
                    }
                }
            }
        }
    }
}
