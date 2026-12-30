package io.github.meiyongai.toki.subtitle.ui.screen

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import io.github.meiyongai.toki.subtitle.ui.component.TokiMark
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.meiyongai.toki.subtitle.ui.LauncherIconController
import io.github.meiyongai.toki.subtitle.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import io.github.meiyongai.toki.subtitle.ui.SubtitleSponsorDialog
import io.github.meiyongai.toki.subtitle.ui.component.PreferenceItem
import io.github.meiyongai.toki.subtitle.ui.component.PreferenceSection
import io.github.meiyongai.toki.subtitle.ui.component.SwitchPreferenceItem
import io.github.meiyongai.toki.subtitle.ui.component.getGroupedShape
import io.github.meiyongai.toki.subtitle.util.AppLanguage
import io.github.meiyongai.toki.subtitle.util.LSPosedStatus
import io.github.meiyongai.toki.subtitle.util.LSPosedStatusHelper
import io.github.meiyongai.toki.subtitle.ui.LocalAppLanguage
import io.github.meiyongai.toki.subtitle.util.TikTokInstallStatus
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.meiyongai.toki.subtitle.hook.HostCompatibilityPreview
import io.github.meiyongai.toki.subtitle.util.TikTokVersionHelper

/** Restore the selected package on resume, falling back if it has been removed. */
@Composable
internal fun currentInstalledHost(): TikTokInstallStatus {
    val app = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var status by remember { mutableStateOf(TikTokInstallStatus(isInstalled = false)) }
    LaunchedEffect(app, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            HostCompatibilityPreview.selection.collect {
                status = withContext(Dispatchers.IO) {
                    TikTokVersionHelper.getInstalledTikTokStatus(app, HostCompatibilityPreview.preferredHost(app))
                }
            }
        }
    }
    return status
}

/**
 * 模块管理端首页视图（HomeScreen）。
 *
 * 遵循 Material 3 分组自适应圆角设计体系，集中呈现：
 * 1. 模块激活状态头部容器；
 * 2. 目标应用 TikTok 当前安装状态 Section；
 * 3. 功能配置文件导入、导出与官方社区快捷入口；
 * 4. 界面多语言切换、桌面图标隐藏开关及开发者赞助支持 Section。
 *
 * Args:
 *     scrollState (ScrollState): 外部传入的滚动状态实例，默认为 rememberScrollState()。
 *     onHookStatusClick (() -> Unit): 打开功能状态监控次级页面。
 *     onLanguageClick (() -> Unit): 打开界面语言次级页面。
 *
 * Returns:
 *     Unit: 无返回值。
 *
 * Callers:
 *     - `io.github.meiyongai.toki.subtitle.ui.MainActivity`: 底部导航栏切换至首页时的内容渲染。
 */
@Composable
internal fun HomeScreen(
    scrollState: ScrollState = rememberScrollState(),
    access: ShellAccess = ShellAccess.HIDDEN,
    requesting: Boolean = false,
    onControlClick: (() -> Unit)? = null,
    onHookStatusClick: () -> Unit,
    onLanguageClick: () -> Unit
) {
    val strings = LocalContext.current.resources
    val context = LocalContext.current
    val lsposedStatus by LSPosedStatusHelper.status.collectAsState()
    val tikTokStatus = currentInstalledHost()
    val currentLanguage = LocalAppLanguage.current.language
    var isIconHidden by remember { mutableStateOf(LauncherIconController.isIconHidden(context)) }
    var showSponsorDialog by remember { mutableStateOf(false) }

    val githubUrl = "https://github.com/w0201a/Toki-Subtitle"
    val telegramUrl = "https://t.me/Toki_Subtitle"

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TokiMark()
            Column(Modifier.weight(1f)) {
                Text("Toki Subtitle", style = MaterialTheme.typography.headlineSmall)
                Text(strings.getString(R.string.toki_settings_intro), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        val host = tikTokStatus.packageName
        val request = currentManualRequest(host)
        val runtime = hostRuntimeState(host, request)
        val message = runtime.message
        LSPosedStatusCard(lsposedStatus, runtime)
        if (access.visible && onControlClick != null) {
            Spacer(Modifier.height(8.dp))
            PermissionNotice(access, requesting, onControlClick)
        }
        if (host != null && request != null) key(host, request) {
            SavedLocalCheck(host, request, allowRetry = shouldOfferLocalCheck(message))
        }

        Spacer(modifier = Modifier.height(10.dp))

        // === 2. 宿主应用适配 Section ===
        HostStatusSection(tikTokStatus = tikTokStatus)
        if (onControlClick != null) PreferenceItem(
            title = strings.getString(R.string.host_control_title),
            summary = strings.getString(when {
                access.direct -> R.string.host_su_title
                access.visible -> R.string.host_adb_title
                else -> R.string.host_control_start
            }),
            shape = getGroupedShape(0, 2),
            icon = Icons.Outlined.PowerSettingsNew,
            onClick = onControlClick
        )
        PreferenceItem(
            title = strings.getString(R.string.page_hook_status),
            shape = if (onControlClick == null) getGroupedShape(0, 1) else getGroupedShape(1, 2),
            icon = Icons.Outlined.Code,
            onClick = onHookStatusClick
        )

        // === 3. 开源与社区 Section ===
        ConfigTransferSection()
        TrialLogSection()
        OpenSourceSection(
            githubUrl = githubUrl,
            telegramUrl = telegramUrl,
            onOpenUrl = { url -> openBrowserUrl(context, url) }
        )

        // === 4. 偏好设置 Section ===
        PreferencesSection(
            currentLanguage = currentLanguage,
            isIconHidden = isIconHidden,
            onLanguageClick = onLanguageClick,
            onIconHiddenChange = { state ->
                LauncherIconController.setIconHidden(context, state)
                isIconHidden = LauncherIconController.isIconHidden(context)
                val tip = if (state) strings.getString(R.string.home_icon_hidden) else strings.getString(R.string.home_icon_restored)
                Toast.makeText(context, tip, Toast.LENGTH_SHORT).show()
            },
            onSponsorClick = { showSponsorDialog = true }
        )

        Spacer(modifier = Modifier.height(20.dp))
        PreferenceSection(title = strings.getString(R.string.toki_about_title)) {
            // 保留原作者及上游入口，字幕版贡献单独署名。
            androidx.compose.material3.TextButton(
                onClick = { openBrowserUrl(context, "https://github.com/MeiYongAI/Toki") }
            ) {
                Text(strings.getString(R.string.upstream_author))
            }

            // 字幕版联合创作：154Er 与 Gi-Ai154M。
            Text(
                text = strings.getString(R.string.subtitle_credits),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 12.dp)
            )

            PreferenceItem(
                title = strings.getString(R.string.subtitle_sponsor_title),
                summary = strings.getString(R.string.subtitle_sponsor_methods),
                shape = getGroupedShape(0, 1),
                icon = Icons.Outlined.Favorite,
                onClick = { showSponsorDialog = true }
            )
            Spacer(modifier = Modifier.height(10.dp))
        }

    }

    // 赞助对话框
    if (showSponsorDialog) {
        SubtitleSponsorDialog(onDismiss = { showSponsorDialog = false })
    }
}

/**
 * 本地模式显示内嵌模块与实际回执，框架模式显示配置同步状态。
 *
 * Args:
 *     lsposedStatus (LSPosedStatus): 当前探测到的框架运行状态模型。
 *
 * Returns:
 *     Unit: 无返回值。
 *
 * Callers:
 *     - `io.github.meiyongai.toki.subtitle.ui.screen.HomeScreen`: 首页顶部呈现模块运行状态。
 */
@Composable
internal fun LSPosedStatusCard(lsposedStatus: LSPosedStatus, runtime: HostRuntimeState) {
    val strings = LocalContext.current.resources
    val hostMessage = runtime.message
    val local = runtime.mode == HostPackageMode.LOCAL_TOKI
    val mixed = runtime.mode == HostPackageMode.MIXED
    val missing = isRootlessIssue(hostMessage)
    val detecting = hostMessage == R.string.host_runtime_checking && !lsposedStatus.isActivated
    val connected = !missing && lsposedStatus.isActivated && lsposedStatus.configurationSynced
    val isActivated = connected || runtime.verifiedRuntime

    val badgeColor = if (local || detecting || mixed) {
        MaterialTheme.colorScheme.secondaryContainer
    } else if (isActivated) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.errorContainer
    }

    val iconColor = if (local || detecting || mixed) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else if (isActivated) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.error
    }

    val statusTitle = strings.getString(when {
        mixed -> R.string.host_mixed_loaders
        local -> R.string.host_local_mode
        detecting -> R.string.host_runtime_checking
        missing -> R.string.host_rootless_action
        connected -> R.string.host_framework_connected
        runtime.verifiedRuntime -> R.string.host_injection_confirmed
        lsposedStatus.isActivated -> R.string.host_framework_sync_pending
        else -> R.string.home_inactive
    })
    val statusDetails = when {
        mixed -> strings.getString(R.string.host_mixed_loaders_details)
        local && runtime.moduleDiffers -> strings.getString(R.string.host_local_module_differs)
        local -> strings.getString(R.string.host_local_mode_details)
        detecting || missing -> null
        runtime.verifiedRuntime && !lsposedStatus.isActivated -> strings.getString(R.string.host_framework_unconfirmed)
        runtime.verifiedRuntime && !connected -> strings.getString(R.string.host_framework_sync_pending)
        lsposedStatus.isActivated -> lsposedStatus.details
        else -> strings.getString(R.string.home_activation_missing)
    }

    Surface(
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = badgeColor,
                modifier = Modifier.size(36.dp)
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = when {
                            local || detecting || mixed -> Icons.Outlined.Code
                            isActivated -> Icons.Filled.CheckCircle
                            else -> Icons.Filled.Cancel
                        },
                        contentDescription = statusTitle,
                        tint = iconColor,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = statusTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (statusDetails != null) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(statusDetails, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (hostMessage != null && !detecting) {
                    Spacer(Modifier.height(6.dp))
                    Text(strings.getString(hostMessage), style = MaterialTheme.typography.bodySmall,
                        color = if (missing || hostMessage == R.string.host_runtime_direct_dex ||
                            hostMessage == R.string.host_scan_direct_wait || hostMessage == R.string.host_receipt_failed)
                            MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                runtime.buildMessage?.let { build ->
                    Spacer(Modifier.height(4.dp))
                    Text(strings.getString(build), style = MaterialTheme.typography.bodySmall,
                        color = if (build == R.string.host_build_different) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/**
 * 宿主应用 TikTok 当前版本与支持清单 Section。
 *
 * Args:
 *     tikTokStatus (TikTokInstallStatus): 目标宿主安装状态模型。
 *
 * Returns:
 *     Unit: 无返回值。
 *
 * Callers:
 *     - `io.github.meiyongai.toki.subtitle.ui.screen.HomeScreen`: 渲染宿主适配信息。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HostStatusSection(
    tikTokStatus: TikTokInstallStatus,
    adaptationDialog: @Composable (String?, () -> Unit) -> Unit = { host, dismiss -> ManualHostAdaptationDialog(host, onDismiss = dismiss) },
) {
    val strings = LocalContext.current.resources
    var manualAdaptation by remember { mutableStateOf(false) }
    PreferenceSection(title = strings.getString(R.string.home_host_section)) {
        // 第一项：宿主应用安装与版本
        PreferenceItem(
            title = strings.getString(R.string.home_host_current),
            summary = if (tikTokStatus.isInstalled) {
                tikTokStatus.packageName.orEmpty()
            } else {
                strings.getString(R.string.home_host_missing)
            },
            shape = getGroupedShape(0, 2),
            icon = if (tikTokStatus.isInstalled) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline,
            iconTint = if (tikTokStatus.isInstalled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            trailingContent = {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (tikTokStatus.isInstalled) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer
                ) {
                    Text(
                        text = if (tikTokStatus.isInstalled) "v${tikTokStatus.versionName ?: strings.getString(R.string.common_unknown)}" else strings.getString(R.string.home_host_not_installed),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (tikTokStatus.isInstalled) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
        )
        PreferenceItem(
            title = strings.getString(R.string.manual_adaptation_title),
            summary = strings.getString(R.string.manual_adaptation_summary),
            shape = getGroupedShape(1, 2), icon = Icons.Outlined.Code,
            onClick = { manualAdaptation = true }
        )
    }
    if (manualAdaptation) adaptationDialog(tikTokStatus.packageName) { manualAdaptation = false }
}

/**
 * 开源与社区 Section。
 *
 * Args:
 *     githubUrl (String): 官方 GitHub 项目地址。
 *     telegramUrl (String): Toki 字幕版 Telegram 交流群地址。
 *     onOpenUrl ((String) -> Unit): 外部链接跳转处理回调。
 *
 * Returns:
 *     Unit: 无返回值。
 *
 * Callers:
 *     - `io.github.meiyongai.toki.subtitle.ui.screen.HomeScreen`: 渲染社区链接模块。
 */
@Composable
private fun OpenSourceSection(
    githubUrl: String,
    telegramUrl: String,
    onOpenUrl: (String) -> Unit
) {
    val strings = LocalContext.current.resources
    PreferenceSection(title = strings.getString(R.string.home_community)) {
        PreferenceItem(
            title = strings.getString(R.string.home_github),
            summary = githubUrl,
            shape = getGroupedShape(0, 2),
            icon = ImageVector.vectorResource(R.drawable.ic_brand_github),
            onClick = { onOpenUrl(githubUrl) },
            trailingContent = {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        )

        PreferenceItem(
            title = strings.getString(R.string.home_telegram),
            summary = telegramUrl,
            shape = getGroupedShape(1, 2),
            icon = ImageVector.vectorResource(R.drawable.ic_brand_telegram),
            onClick = { onOpenUrl(telegramUrl) },
            trailingContent = {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        )
    }
}

/**
 * 模块偏好设置 Section。
 *
 * Args:
 *     currentLanguage (AppLanguage): 当前界面语言枚举。
 *     isIconHidden (Boolean): 桌面图标当前隐藏状态。
 *     onLanguageClick (() -> Unit): 界面语言设置项点击回调。
 *     onIconHiddenChange ((Boolean) -> Unit): 隐藏桌面图标开关切换回调。
 *     onSponsorClick (() -> Unit): 支持开发点击回调。
 *
 * Returns:
 *     Unit: 无返回值。
 *
 * Callers:
 *     - `io.github.meiyongai.toki.subtitle.ui.screen.HomeScreen`: 渲染偏好设置模块。
 */
@Composable
private fun PreferencesSection(
    currentLanguage: AppLanguage,
    isIconHidden: Boolean,
    onLanguageClick: () -> Unit,
    onIconHiddenChange: (Boolean) -> Unit,
    onSponsorClick: () -> Unit
) {
    val strings = LocalContext.current.resources
    PreferenceSection(title = strings.getString(R.string.home_preferences)) {
        // 界面语言
        PreferenceItem(
            title = strings.getString(R.string.language_title),
            summary = if (currentLanguage == AppLanguage.SYSTEM) strings.getString(R.string.language_system) else currentLanguage.displayName,
            shape = getGroupedShape(0, 3),
            icon = Icons.Outlined.Language,
            onClick = onLanguageClick
        )

        // 隐藏桌面图标开关
        SwitchPreferenceItem(
            title = strings.getString(R.string.home_hide_icon),
            summary = strings.getString(R.string.home_hide_icon_summary),
            checked = isIconHidden,
            onCheckedChange = onIconHiddenChange,
            shape = getGroupedShape(1, 3),
            icon = Icons.Outlined.VisibilityOff
        )

        // 支持开发
        PreferenceItem(
            title = strings.getString(R.string.home_support),
            summary = strings.getString(R.string.home_support_summary),
            shape = getGroupedShape(2, 3),
            icon = Icons.Outlined.Favorite,
            onClick = onSponsorClick
        )
    }
}

/**
 * 启动系统外部浏览器或应用加载指定 URL。
 *
 * Args:
 *     context (Context): 系统上下文环境。
 *     url (String): 待访问的目标超链接。
 *
 * Returns:
 *     Unit: 无返回值。
 *
 * Callers:
 *     - `io.github.meiyongai.toki.subtitle.ui.screen.OpenSourceSection`: 打开 GitHub 与 Telegram 社区链接。
 */
internal fun openBrowserUrl(context: Context, url: String) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    context.startActivity(intent)
}
