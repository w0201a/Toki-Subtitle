package io.github.meiyongai.toki.subtitle.ui

import android.content.Context
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/** Stable Toki palette; wallpaper colors cannot split the manager and injected dialogs. */
@Suppress("UNUSED_PARAMETER")
internal fun tokiColorScheme(context: Context, dark: Boolean): ColorScheme = if (dark) darkColorScheme(
    primary = Color(TokiPalette.ACCENT_DARK), onPrimary = Color(0xFF00263A),
    primaryContainer = Color(0xFF173D55), onPrimaryContainer = Color(0xFFC4EAFF),
    secondary = Color(0xFF6CCB84), secondaryContainer = Color(0xFF203D30), onSecondaryContainer = Color(0xFFB5EAC5),
    background = Color(TokiPalette.CANVAS_DARK), onBackground = Color(TokiPalette.INK_DARK),
    surface = Color(TokiPalette.SURFACE_DARK), onSurface = Color(TokiPalette.INK_DARK),
    surfaceVariant = Color(0xFF393939), onSurfaceVariant = Color(TokiPalette.SECONDARY_DARK),
    surfaceContainer = Color(0xFF2C2C2C), surfaceContainerLow = Color(TokiPalette.SURFACE_DARK),
    surfaceContainerHigh = Color(0xFF353535), surfaceContainerHighest = Color(0xFF393939),
    surfaceContainerLowest = Color(TokiPalette.CANVAS_DARK),
    outline = Color(0xFF8A8A8A), outlineVariant = Color(0xFF414141), surfaceTint = Color.Transparent
) else lightColorScheme(
    primary = Color(TokiPalette.ACCENT), onPrimary = Color.White,
    primaryContainer = Color(0xFFE5F1FB), onPrimaryContainer = Color(0xFF004C87),
    secondary = Color(0xFF0F6C3B), secondaryContainer = Color(0xFFE6F4EA), onSecondaryContainer = Color(0xFF115732),
    background = Color(TokiPalette.CANVAS), onBackground = Color(TokiPalette.INK),
    surface = Color(TokiPalette.SURFACE), onSurface = Color(TokiPalette.INK),
    surfaceVariant = Color(0xFFECEEF2), onSurfaceVariant = Color(TokiPalette.SECONDARY),
    surfaceContainer = Color.White, surfaceContainerLow = Color.White,
    surfaceContainerHigh = Color(0xFFECEEF2), surfaceContainerHighest = Color(0xFFDDE1E7),
    surfaceContainerLowest = Color.White, outline = Color(0xFF838A92),
    outlineVariant = Color(0xFFDDE1E7), surfaceTint = Color.Transparent
)
