package io.github.meiyongai.toki.subtitle.ui.screen

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import io.github.meiyongai.toki.subtitle.ui.component.FluentDestination
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.meiyongai.toki.subtitle.BuildConfig
import io.github.meiyongai.toki.subtitle.R
import io.github.meiyongai.toki.subtitle.ui.component.PreferenceItem
import io.github.meiyongai.toki.subtitle.ui.component.getGroupedShape

/** UI navigation only: no setting values or feature defaults live here. */
enum class SettingsCategory(val title: Int, val hint: Int) {
    SUBTITLES(R.string.toki_category_subtitles, R.string.toki_category_subtitles_hint),
    COMMENTS(R.string.toki_category_comments, R.string.toki_category_comments_hint),
    CLEANUP(R.string.toki_category_cleanup, R.string.toki_category_cleanup_hint),
    PLAYBACK(R.string.toki_category_playback, R.string.toki_category_playback_hint),
    DOWNLOADS(R.string.toki_category_downloads, R.string.toki_category_downloads_hint),
    REGION(R.string.toki_category_region, R.string.toki_category_region_hint),
    TOOLS(R.string.toki_category_tools, R.string.toki_category_tools_hint);
}

private fun SettingsCategory.icon(): ImageVector = when (this) {
    SettingsCategory.SUBTITLES -> Icons.Outlined.Translate
    SettingsCategory.COMMENTS -> Icons.Outlined.Forum
    SettingsCategory.CLEANUP -> Icons.Outlined.AutoAwesome
    SettingsCategory.PLAYBACK -> Icons.Outlined.PlayArrow
    SettingsCategory.DOWNLOADS -> Icons.Outlined.Download
    SettingsCategory.REGION -> Icons.Outlined.Public
    SettingsCategory.TOOLS -> Icons.Outlined.Tune
}

/** A request is issued only on a result click. Repeating the same click is a new navigation. */
internal class CleanupJump(val hit: CleanupHit)
internal val LocalCleanupJump = staticCompositionLocalOf<CleanupJump?> { null }

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun cleanupAnchor(label: Int): Modifier {
    val jump = LocalCleanupJump.current ?: return Modifier
    val target = if (jump.hit.label == R.string.feature_filter_section) feedFilterTitles.first() else jump.hit.label
    if (target != label) return Modifier
    val requester = remember { BringIntoViewRequester() }
    LaunchedEffect(jump) {
        withFrameNanos { }
        requester.bringIntoView()
    }
    return Modifier.bringIntoViewRequester(requester)
}

@Composable
fun TokiSettingsHub(scrollState: ScrollState = rememberScrollState(), onDiagnostics: (() -> Unit)? = null) {
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var jump by remember { mutableStateOf<CleanupJump?>(null) }
    val focus = LocalFocusManager.current
    fun navigate(target: SettingsCategory, hit: CleanupHit? = null) {
        focus.clearFocus()
        jump = hit?.let(::CleanupJump)
        selected = target.name
    }
    fun backToCategories() {
        jump = null
        selected = null
    }
    val category = selected?.let { name -> SettingsCategory.entries.firstOrNull { it.name == name } }
    BackHandler(enabled = category != null) { backToCategories() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 660.dp
        val context = LocalContext.current
        val results = remember(query, context, LocalConfiguration.current) {
            cleanupHits(query) { context.getString(it) }
        }
        val matches = SettingsCategory.entries.filter {
            val term = query.trim()
            context.getString(it.title).contains(term, ignoreCase = true) ||
                context.getString(it.hint).contains(term, ignoreCase = true) ||
                (it == SettingsCategory.PLAYBACK && (context.getString(R.string.hold_speed_down_lock).contains(term, true) ||
                    context.getString(R.string.hold_speed_down_lock_hint).contains(term, true))) ||
                (it == SettingsCategory.CLEANUP && (
                    results.isNotEmpty() ||
                    context.getString(R.string.layout_opacity).contains(term, ignoreCase = true) ||
                    io.github.meiyongai.toki.subtitle.model.LayoutElement.entries.any { element ->
                        context.getString(element.title).contains(term, ignoreCase = true)
                    }))
        }
        Row(Modifier.fillMaxSize()) {
            if (category == null || wide) {
                val sidebar = wide && category != null
                val pane = if (sidebar) Modifier.width(244.dp) else Modifier.weight(1f)
                Column(pane.fillMaxHeight().verticalScroll(scrollState).padding(horizontal = if (sidebar) 8.dp else 16.dp)
                    .padding(top = 12.dp, bottom = 20.dp)) {
                    Text(stringResource(R.string.toki_settings_title), style = if (sidebar)
                        MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall)
                    if (!sidebar) Text(stringResource(R.string.toki_settings_intro),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp))
                    OutlinedTextField(value = query, onValueChange = { query = it.take(100) }, singleLine = true,
                        leadingIcon = { Icon(Icons.Outlined.Search, null, Modifier.size(20.dp)) },
                        placeholder = { Text(stringResource(R.string.toki_settings_filter), style = MaterialTheme.typography.bodyMedium) },
                        trailingIcon = if (query.isEmpty()) null else ({
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Outlined.Close, stringResource(R.string.toki_clear_filter))
                            }
                        }), shape = MaterialTheme.shapes.medium, textStyle = MaterialTheme.typography.bodyMedium,
                        colors = OutlinedTextFieldDefaults.colors(
                            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                            focusedContainerColor = MaterialTheme.colorScheme.surface,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp).testTag("category-search"))
                    if (matches.isEmpty()) Text(stringResource(R.string.toki_filter_empty),
                        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 14.dp))
                    if (sidebar) {
                        for (item in matches) FluentDestination(stringResource(item.title), item.icon(), item == category,
                            false, Modifier.testTag("settings-category-" + item.name)) { navigate(item) }
                    } else {
                        val columns = if (wide) 2 else 1
                        for (line in matches.chunked(columns)) Row(Modifier.fillMaxWidth().padding(vertical = 3.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (item in line) PreferenceItem(title = stringResource(item.title), summary = stringResource(item.hint),
                                shape = getGroupedShape(0, 1), icon = item.icon(),
                                modifier = Modifier.weight(1f).testTag("settings-category-" + item.name),
                                onClick = { navigate(item) })
                            if (line.size < columns) Spacer(Modifier.weight(1f))
                        }
                    }
                    results.forEachIndexed { index, hit ->
                        PreferenceItem(title = stringResource(hit.label),
                            summary = stringResource(if (hit.label == hit.section) SettingsCategory.CLEANUP.title else hit.section),
                            shape = getGroupedShape(index, results.size),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp),
                            onClick = { navigate(SettingsCategory.CLEANUP, hit) })
                    }
                    Text("Toki Subtitle · ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 2.dp, top = 18.dp))
                }
            }
            if (category != null) {
                Column(Modifier.weight(1f).fillMaxHeight().testTag("settings-detail")) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { backToCategories() }) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.nav_back))
                        }
                        Text(stringResource(category.title), style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f).padding(horizontal = 4.dp))
                    }
                    if (category == SettingsCategory.TOOLS && onDiagnostics != null) {
                        TextButton(onClick = onDiagnostics, modifier = Modifier.padding(horizontal = 16.dp)) {
                            Text(stringResource(R.string.toki_tools_open))
                        }
                    }
                    key(category) {
                        CompositionLocalProvider(LocalCleanupJump provides jump) {
                            Box(Modifier.weight(1f)) { DashboardScreen(category = category) }
                        }
                    }
                }
            }
        }
    }
}
