package io.github.meiyongai.toki.subtitle.ui.screen

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.meiyongai.toki.subtitle.R
import io.github.meiyongai.toki.subtitle.hook.LayoutOpacityPlan
import io.github.meiyongai.toki.subtitle.model.LayoutElement
import io.github.meiyongai.toki.subtitle.model.LayoutGroup
import io.github.meiyongai.toki.subtitle.provider.ConfigClient
import kotlin.math.roundToInt

/** Commit on release. A reset removes the override, even after explicitly setting 100%. */
@Composable
internal fun LayoutOpacityControl(group: LayoutGroup, plan: LayoutOpacityPlan, element: LayoutElement? = null) {
    val context = LocalContext.current
    val own = element == null || element in plan.items
    val saved = (plan.factor(group, element) * 100).roundToInt()
    var percent by remember(group, element, saved, own) { mutableFloatStateOf(saved.toFloat()) }
    var expanded by remember(group, element) { mutableStateOf(element == null) }
    var failed by remember(group, element) { mutableStateOf(false) }
    val title = stringResource(element?.title ?: group.title)
    val label = stringResource(R.string.layout_opacity)
    val description = "$title · $label"
    fun save(value: Int?) {
        try {
            if (element == null) ConfigClient.putLayoutOpacity(context, group, value ?: 100)
            else ConfigClient.putLayoutOpacity(context, element, value)
            failed = false
        } catch (_: Exception) {
            percent = saved.toFloat()
            failed = true
        }
    }
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val status = when {
                element == null -> stringResource(R.string.layout_opacity_group)
                own -> label
                else -> stringResource(R.string.layout_opacity_inherited)
            }
            Text("$status · ${percent.roundToInt()}%", Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (element != null) {
                TextButton(onClick = { expanded = !expanded }) {
                    Text(stringResource(if (expanded) R.string.common_done else R.string.layout_opacity_adjust))
                }
            }
        }
        if (expanded) {
            Slider(value = percent, onValueChange = { percent = it }, valueRange = 0f..100f,
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = description },
                onValueChangeFinished = { save(percent.roundToInt()) })
            if (element != null) {
                TextButton(onClick = { if (own) save(null) else save(percent.roundToInt()) }) {
                    Text(stringResource(if (own) R.string.layout_opacity_reset else R.string.layout_opacity_pin))
                }
            }
        }
        if (failed) Text(stringResource(R.string.layout_opacity_error), color = MaterialTheme.colorScheme.error)
    }
}
