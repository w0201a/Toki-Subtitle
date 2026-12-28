package io.github.meiyongai.toki.subtitle.ui.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

@Composable
internal fun TokiMark() {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.size(38.dp).clip(RoundedCornerShape(8.dp))
        .background(Brush.linearGradient(listOf(colors.primary, colors.primary.copy(alpha = .78f)))),
        contentAlignment = Alignment.Center) {
        Icon(Icons.Outlined.Subtitles, null, tint = colors.onPrimary, modifier = Modifier.size(24.dp))
    }
}

@Composable
internal fun FluentDestination(label: String, icon: ImageVector, selected: Boolean, compact: Boolean,
    modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val fill by animateColorAsState(if (selected) colors.primary.copy(alpha = .10f) else Color.Transparent,
        tween(120), label = "Navigation selection")
    Box(modifier.fillMaxWidth().heightIn(min = 48.dp).clip(MaterialTheme.shapes.medium)
        .background(fill).selectable(selected, role = Role.Tab, onClick = onClick)) {
        if (selected) Box((if (compact) Modifier.align(Alignment.BottomCenter).size(28.dp, 3.dp)
            else Modifier.align(Alignment.CenterStart).size(3.dp, 18.dp)).background(colors.primary, CircleShape))
        Row(Modifier.align(if (compact) Alignment.Center else Alignment.CenterStart)
            .padding(horizontal = if (compact) 8.dp else 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(icon, null, Modifier.size(20.dp), tint = if (selected) colors.primary else colors.onSurface)
            Text(label, style = if (selected) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium)
        }
    }
}

/** The parent owns the full touch target, role, label and checked state. */
@Composable
internal fun FluentSwitch(checked: Boolean) {
    val colors = MaterialTheme.colorScheme
    val track by animateColorAsState(if (checked) colors.primary else colors.surfaceContainerHigh,
        tween(130), label = "Switch color")
    val offset by animateDpAsState(if (checked) 22.dp else 4.dp, tween(130), label = "Switch thumb")
    Box(Modifier.size(40.dp, 22.dp).background(track, CircleShape)
        .border(1.dp, if (checked) track else colors.outline, CircleShape)) {
        Box(Modifier.align(Alignment.CenterStart).offset(x = offset).size(14.dp)
            .background(if (checked) colors.onPrimary else colors.onSurfaceVariant, CircleShape))
    }
}
