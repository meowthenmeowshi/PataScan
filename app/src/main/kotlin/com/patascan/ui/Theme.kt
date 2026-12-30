package com.patascan.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import com.patascan.data.ThemeMode

/** The colours of the app, once for dark and once for light. */
@Immutable
class Palette(
    val dark: Boolean,
    /** Behind everything. */
    val ground: Color,
    /** Cards, lists and bars. */
    val sheet: Color,
    /** Buttons and chips lying on a card. */
    val raised: Color,
    val field: Color,
    val line: Color,
    val text: Color,
    val soft: Color,
    val faint: Color,
    /** Filled shapes. */
    val accent: Color,
    /** Text and icons in the brand colour; darker in light mode so that it stays readable. */
    val accentText: Color,
    val danger: Color,
)

private val Dark = Palette(
    dark = true,
    ground = Color(0xFF1C1C1E), sheet = Color(0xFF2C2C2E), raised = Color(0xFF48484A), field = Color(0xFF161618),
    line = Color(0xFF414143), text = Color(0xFFF2F2F3), soft = Color(0xFFA4A4A8), faint = Color(0xFF77777C),
    accent = Color(0xFF52B599), accentText = Color(0xFF5CC0A3), danger = Color(0xFFF07A66),
)

private val Light = Palette(
    dark = false,
    ground = Color(0xFFF2F3F5), sheet = Color(0xFFFFFFFF), raised = Color(0xFFECEEF0), field = Color(0xFFFFFFFF),
    line = Color(0xFFE2E4E7), text = Color(0xFF1F2123), soft = Color(0xFF62676C), faint = Color(0xFF8D9298),
    accent = Color(0xFF3FA488), accentText = Color(0xFF1C7F65), danger = Color(0xFFC8412B),
)

/** Material spaces its letters rather far apart; this is the font as it was drawn. */
private val Letters = Typography().run {
    copy(
        bodyLarge = bodyLarge.copy(letterSpacing = 0.sp), bodyMedium = bodyMedium.copy(letterSpacing = 0.sp), bodySmall = bodySmall.copy(letterSpacing = 0.sp),
        labelLarge = labelLarge.copy(letterSpacing = 0.sp), titleMedium = titleMedium.copy(letterSpacing = 0.sp),
    )
}

private val LocalPalette = staticCompositionLocalOf { Dark }

object Pata {
    val colors: Palette
        @Composable @ReadOnlyComposable get() = LocalPalette.current
}

@Composable
fun isDark(mode: ThemeMode): Boolean = when (mode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

@Composable
fun PataTheme(dark: Boolean, content: @Composable () -> Unit) {
    val p = if (dark) Dark else Light
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val scheme = base.copy(
        primary = p.accent, onPrimary = Color.White, primaryContainer = p.accent.copy(alpha = 0.2f), onPrimaryContainer = p.text,
        secondary = p.accent, onSecondary = Color.White, secondaryContainer = p.raised, onSecondaryContainer = p.text,
        tertiary = p.accent, background = p.ground, onBackground = p.text, surface = p.sheet, onSurface = p.text,
        surfaceVariant = p.raised, onSurfaceVariant = p.soft, surfaceTint = Color.Transparent,
        surfaceContainerLowest = p.ground, surfaceContainerLow = p.sheet, surfaceContainer = p.sheet, surfaceContainerHigh = p.sheet,
        surfaceContainerHighest = p.raised, outline = p.faint, outlineVariant = p.line, error = p.danger, onError = Color.White,
        inverseSurface = if (dark) Color(0xFFE9E9EA) else Color(0xFF303235), inverseOnSurface = if (dark) Color(0xFF1C1C1E) else Color.White,
        inversePrimary = if (dark) Color(0xFF1C7F65) else Color(0xFF7FD3BA),
    )
    CompositionLocalProvider(LocalPalette provides p) {
        MaterialTheme(colorScheme = scheme, typography = Letters, content = content)
    }
}
