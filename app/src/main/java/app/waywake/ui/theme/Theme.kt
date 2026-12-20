// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.waywake.model.AppThemeMode

@Immutable
data class GeoPalette(
    val isDark: Boolean,
    val background: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val surfaceVariant: Color,
    val outline: Color,
    val cyan: Color,
    val cyanDim: Color,
    val amber: Color,
    val amberDim: Color,
    val mint: Color,
    val mintDim: Color,
    val coral: Color,
    val coralDim: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val onPrimary: Color
)

val OneUiDarkPalette = GeoPalette(
    isDark = true,
    background = Color(0xFF000000),
    surface = Color(0xFF17171A),
    surfaceElevated = Color(0xFF252529),
    surfaceVariant = Color(0xFF252529),
    outline = Color(0xFF2C2C30),
    cyan = Color(0xFF3E91FF),
    cyanDim = Color(0x263E91FF),
    amber = Color(0xFFFFAB40),
    amberDim = Color(0x2BFFAB40),
    mint = Color(0xFF34D399),
    mintDim = Color(0x2634D399),
    coral = Color(0xFFFF5252),
    coralDim = Color(0x26FF5252),
    textPrimary = Color(0xFFFAFAFA),
    textSecondary = Color(0xFFA0A0A8),
    textMuted = Color(0xFF73737C),
    onPrimary = Color(0xFFFFFFFF)
)

val OneUiLightPalette = GeoPalette(
    isDark = false,
    background = Color(0xFFF2F2F5),
    surface = Color(0xFFFFFFFF),
    surfaceElevated = Color(0xFFEBEBF0),
    surfaceVariant = Color(0xFFEBEBF0),
    outline = Color(0xFFE2E2E8),
    cyan = Color(0xFF0381FE),
    cyanDim = Color(0x1F0381FE),
    amber = Color(0xFFE67E00),
    amberDim = Color(0x1FE67E00),
    mint = Color(0xFF12A168),
    mintDim = Color(0x1F12A168),
    coral = Color(0xFFE53935),
    coralDim = Color(0x1FE53935),
    textPrimary = Color(0xFF010102),
    textSecondary = Color(0xFF5A5A62),
    textMuted = Color(0xFF8A8A94),
    onPrimary = Color(0xFFFFFFFF)
)

val LocalGeoPalette = staticCompositionLocalOf { OneUiDarkPalette }

object GeoColors {
    val Background: Color
        @Composable get() = LocalGeoPalette.current.background
    val Surface: Color
        @Composable get() = LocalGeoPalette.current.surface
    val SurfaceElevated: Color
        @Composable get() = LocalGeoPalette.current.surfaceElevated
    val SurfaceVariant: Color
        @Composable get() = LocalGeoPalette.current.surfaceVariant
    val Outline: Color
        @Composable get() = LocalGeoPalette.current.outline

    val Cyan: Color
        @Composable get() = LocalGeoPalette.current.cyan
    val CyanDim: Color
        @Composable get() = LocalGeoPalette.current.cyanDim
    val Amber: Color
        @Composable get() = LocalGeoPalette.current.amber
    val AmberDim: Color
        @Composable get() = LocalGeoPalette.current.amberDim
    val Mint: Color
        @Composable get() = LocalGeoPalette.current.mint
    val MintDim: Color
        @Composable get() = LocalGeoPalette.current.mintDim
    val Coral: Color
        @Composable get() = LocalGeoPalette.current.coral
    val CoralDim: Color
        @Composable get() = LocalGeoPalette.current.coralDim

    val TextPrimary: Color
        @Composable get() = LocalGeoPalette.current.textPrimary
    val TextSecondary: Color
        @Composable get() = LocalGeoPalette.current.textSecondary
    val TextMuted: Color
        @Composable get() = LocalGeoPalette.current.textMuted
    val OnPrimary: Color
        @Composable get() = LocalGeoPalette.current.onPrimary
}

private fun oneUiColorScheme(palette: GeoPalette) = if (palette.isDark) {
    darkColorScheme(
        primary = palette.cyan,
        onPrimary = palette.onPrimary,
        primaryContainer = palette.cyanDim,
        onPrimaryContainer = palette.cyan,
        secondary = palette.amber,
        onSecondary = palette.onPrimary,
        secondaryContainer = palette.amberDim,
        onSecondaryContainer = palette.amber,
        tertiary = palette.mint,
        onTertiary = palette.onPrimary,
        error = palette.coral,
        onError = palette.onPrimary,
        background = palette.background,
        onBackground = palette.textPrimary,
        surface = palette.surface,
        onSurface = palette.textPrimary,
        surfaceVariant = palette.surfaceVariant,
        onSurfaceVariant = palette.textSecondary,
        outline = palette.outline
    )
} else {
    lightColorScheme(
        primary = palette.cyan,
        onPrimary = palette.onPrimary,
        primaryContainer = palette.cyanDim,
        onPrimaryContainer = palette.cyan,
        secondary = palette.amber,
        onSecondary = palette.onPrimary,
        secondaryContainer = palette.amberDim,
        onSecondaryContainer = palette.amber,
        tertiary = palette.mint,
        onTertiary = palette.onPrimary,
        error = palette.coral,
        onError = palette.onPrimary,
        background = palette.background,
        onBackground = palette.textPrimary,
        surface = palette.surface,
        onSurface = palette.textPrimary,
        surfaceVariant = palette.surfaceVariant,
        onSurfaceVariant = palette.textSecondary,
        outline = palette.outline
    )
}

private val GeoTypography = Typography(
    headlineLarge = TextStyle(
        fontSize = 32.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.5).sp
    ),
    headlineMedium = TextStyle(
        fontSize = 24.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.3).sp
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        fontWeight = FontWeight.SemiBold
    ),
    titleSmall = TextStyle(
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        fontWeight = FontWeight.Normal
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        fontWeight = FontWeight.Normal
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium
    )
)

@Composable
fun WayWakeTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
    }
    val palette = if (isDark) OneUiDarkPalette else OneUiLightPalette
    val colorScheme = remember(palette) { oneUiColorScheme(palette) }

    CompositionLocalProvider(LocalGeoPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = GeoTypography,
            content = content
        )
    }
}
