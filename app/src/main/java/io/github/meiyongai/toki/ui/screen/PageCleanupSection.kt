package io.github.meiyongai.toki.subtitle.ui.screen

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.meiyongai.toki.subtitle.R
import io.github.meiyongai.toki.subtitle.model.PageCleanupGroup
import io.github.meiyongai.toki.subtitle.model.PageCleanupItem
import io.github.meiyongai.toki.subtitle.provider.ConfigClient
import io.github.meiyongai.toki.subtitle.ui.component.CompactPreferenceSwitch
import io.github.meiyongai.toki.subtitle.ui.component.MorphingPreferenceContainer
import io.github.meiyongai.toki.subtitle.ui.component.SwitchPreferenceItem
import io.github.meiyongai.toki.subtitle.ui.component.PreferenceSection
import io.github.meiyongai.toki.subtitle.ui.component.getGroupedShape
import io.github.meiyongai.toki.subtitle.ui.component.stableDialogHeight

/** Independently persisted presentation controls, never an implied permission to delete messages or filter data. */
@Composable
internal fun PageCleanupSection() {
    val context = LocalContext.current
    val strings = context.resources
    var open by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val jump = LocalCleanupJump.current
    LaunchedEffect(jump) {
        if (jump?.hit?.section == R.string.page_cleanup_title) {
            query = jump.hit.filter
            open = true
        }
    }
    var values by remember { mutableStateOf(PageCleanupItem.entries.associateWith { ConfigClient.getBoolean(context, it.key) }) }
    var error by remember { mutableStateOf(false) }
    DisposableEffect(context) {
        val subscription = ConfigClient.addStateListener {
            values = PageCleanupItem.entries.associateWith { ConfigClient.getBoolean(context, it.key) }
        }
        onDispose { subscription.close() }
    }
    fun save(item: PageCleanupItem, enabled: Boolean) {
        try {
            ConfigClient.putBoolean(context, item.key, enabled)
            error = false
        } catch (_: Exception) { error = true }
    }
    PreferenceSection(title = strings.getString(R.string.page_cleanup_title)) {
        val guide = PageCleanupItem.VIDEO_REPOST_GUIDE
        SwitchPreferenceItem(
            title = strings.getString(guide.title),
            summary = strings.getString(guide.summary),
            checked = values.getValue(guide),
            onCheckedChange = { save(guide, it) },
            shape = getGroupedShape(0, 2)
        )
        MorphingPreferenceContainer(shape = getGroupedShape(1, 2), onClick = { query = ""; open = true }) {
            Column(Modifier.padding(16.dp)) {
                Text(strings.getString(R.string.page_cleanup_choose))
                Text(strings.getString(R.string.page_cleanup_selected, values.values.count { it }, values.size),
                    style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    if (error && !open) Text(strings.getString(R.string.page_cleanup_save_error), color = MaterialTheme.colorScheme.error)
    if (open) AlertDialog(onDismissRequest = { open = false },
        title = { Text(strings.getString(R.string.page_cleanup_title)) },
        text = {
            Column(Modifier.stableDialogHeight(460.dp)) {
                OutlinedTextField(value = query, onValueChange = { query = it.take(100) }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(), label = { Text(strings.getString(R.string.layout_filter_hint)) })
                val term = query.trim()
                val matches = PageCleanupItem.entries.filter { item ->
                    strings.getString(item.group.title).contains(term, true) || strings.getString(item.title).contains(term, true)
                }
                key(term) {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                        if (matches.isEmpty()) Text(strings.getString(R.string.layout_filter_empty), Modifier.padding(12.dp))
                        PageCleanupGroup.entries.forEach { group ->
                            val items = matches.filter { it.group == group }
                            if (items.isEmpty()) return@forEach
                            val all = PageCleanupItem.entries.filter { it.group == group }
                            val count = strings.getString(R.string.page_cleanup_selected, all.count { values.getValue(it) }, all.size)
                            Text(strings.getString(group.title) + " · " + count, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                                style = MaterialTheme.typography.titleSmall)
                            items.forEach { item ->
                                CompactPreferenceSwitch(title = strings.getString(item.title), checked = values.getValue(item),
                                    onCheckedChange = { save(item, it) }, modifier = Modifier.padding(top = 8.dp))
                                Text(strings.getString(item.summary), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        Text(strings.getString(R.string.page_cleanup_hint), modifier = Modifier.padding(top = 12.dp),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (error) Text(strings.getString(R.string.page_cleanup_save_error), color = MaterialTheme.colorScheme.error)
            }
        }, confirmButton = { TextButton(onClick = { open = false }) { Text(strings.getString(R.string.common_done)) } })
}
