package io.github.meiyongai.toki.subtitle.ui.screen

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import io.github.meiyongai.toki.subtitle.hook.LayoutOpacityPlan
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.meiyongai.toki.subtitle.R
import io.github.meiyongai.toki.subtitle.model.LayoutElement
import io.github.meiyongai.toki.subtitle.model.LayoutGroup
import io.github.meiyongai.toki.subtitle.provider.ConfigClient
import io.github.meiyongai.toki.subtitle.ui.component.CompactPreferenceSwitch
import io.github.meiyongai.toki.subtitle.ui.component.MorphingPreferenceContainer
import io.github.meiyongai.toki.subtitle.ui.component.PreferenceSection
import io.github.meiyongai.toki.subtitle.ui.component.getGroupedShape
import io.github.meiyongai.toki.subtitle.ui.component.stableDialogHeight

/**
 * 提供三个独立分区入口和可滚动的控件开关，条目支持自然换行。
 * @return Unit；无参数。
 * Callers: DashboardScreen。
 */
@Composable
internal fun LayoutCleanupSection() {
    val context = LocalContext.current
    val strings = context.resources
    var group by remember { mutableStateOf<LayoutGroup?>(null) }
    var snapshot by remember(context) { mutableStateOf(ConfigClient.layoutSnapshot(context)) }
    val opacity = remember(snapshot) { LayoutOpacityPlan.from(snapshot) }
    DisposableEffect(context) {
        val subscription = ConfigClient.addStateListener {
            // Read through the editing context: injected settings must show requested values too.
            if (it != null) snapshot = ConfigClient.layoutSnapshot(context)
        }
        onDispose { subscription.close() }
    }
    PreferenceSection(title = strings.getString(R.string.layout_title)) {
        LayoutGroup.entries.forEachIndexed { index, entry ->
            MorphingPreferenceContainer(shape = getGroupedShape(index, LayoutGroup.entries.size), onClick = { group = entry }) {
                Text(strings.getString(entry.title), Modifier.padding(16.dp))
            }
        }
    }
    group?.let { selected ->
        var query by remember(selected) { mutableStateOf("") }
        val term = query.trim()
        val matchOpacity = term.isNotEmpty() && strings.getString(R.string.layout_opacity).contains(term, ignoreCase = true)
        val filtered = LayoutElement.entries.filter { it.group == selected &&
            (strings.getString(it.title).contains(term, ignoreCase = true) || matchOpacity && it.supportsOpacity) }
        AlertDialog(
        onDismissRequest = { group = null },
        title = { Text(strings.getString(selected.title)) },
        text = {
            Column(Modifier.stableDialogHeight(420.dp)) {
                Text(strings.getString(R.string.layout_hint))
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(value = query, onValueChange = { query = it }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(strings.getString(R.string.layout_filter_hint)) })
                Spacer(Modifier.height(8.dp))
                androidx.compose.runtime.key(selected, term) {
                    LazyColumn(Modifier.weight(1f)) {
                        if (term.isEmpty() || matchOpacity) item {
                            LayoutOpacityControl(selected, opacity)
                            HorizontalDivider()
                        }
                        if (filtered.isEmpty()) item { Text(strings.getString(R.string.layout_filter_empty), Modifier.padding(16.dp)) }
                        items(filtered, key = { it.key }) { element ->
                            CompactPreferenceSwitch(
                                title = strings.getString(element.title),
                                summary = when (element) {
                                    LayoutElement.BOTTOM_SEARCH_RECOMMENDATIONS -> strings.getString(R.string.layout_bottom_search_recommendations_hint)
                                    LayoutElement.DANMAKU_ENTRANCE -> strings.getString(R.string.layout_danmaku_entrance_hint)
                                    LayoutElement.QUICK_COMMENT -> strings.getString(R.string.layout_quick_comment_hint)
                                    LayoutElement.VIDEO_TEMPLATE -> strings.getString(R.string.layout_template_business_hint)
                                    else -> element.aggregate?.let { strings.getString(R.string.layout_individual_component_hint, strings.getString(it.title)) }
                                        ?: if (element in io.github.meiyongai.toki.subtitle.hook.TemplateAnchorPolicy.controls)
                                            strings.getString(R.string.layout_individual_anchor_hint) else null
                                },
                                checked = snapshot.boolean(element.key),
                                onCheckedChange = { enabled ->
                                    ConfigClient.putBoolean(context, element.key, enabled)
                                    snapshot = ConfigClient.layoutSnapshot(context)
                                },
                                modifier = Modifier.padding(vertical = 4.dp)
                            )
                            if (element.supportsOpacity) LayoutOpacityControl(selected, opacity, element)
                            HorizontalDivider()
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { group = null }) { Text(strings.getString(R.string.common_done)) } }
    ) }
}
