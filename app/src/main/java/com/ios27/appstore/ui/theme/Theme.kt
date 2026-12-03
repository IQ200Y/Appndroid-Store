package com.ios27.appstore.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography as MaterialTypography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.ios27.appstore.ui.shaders.GlassVariant
import com.ios27.appstore.ui.shaders.LocalGlassVariant

/** Semantic colours for the current [AppTheme]. */
val LocalAppColors = staticCompositionLocalOf { LightAppColors }

/** Convenience accessor: `MaterialTheme.appColors.label`, etc. */
val MaterialTheme.appColors: AppColors
    @Composable get() = LocalAppColors.current

private val LightColorScheme = lightColorScheme(
    primary = systemBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE3EDFB),
    onPrimaryContainer = Color(0xFF0B3F78),
    secondary = systemIndigo,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE9ECF2),
    onSecondaryContainer = Color(0xFF333C4C),
    tertiary = systemTeal,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFE6EEF0),
    onTertiaryContainer = Color(0xFF244A54),
    background = Color(0xFFF5F5F7),
    onBackground = Color(0xFF1D1D1F),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1D1D1F),
    surfaceVariant = Color(0xFFFFFFFF),
    onSurfaceVariant = Color(0xFF86868B),
    surfaceTint = Color.Transparent,
    inverseSurface = Color(0xFF21262F),
    inverseOnSurface = Color(0xFFF4F6F9),
    error = systemRed,
    onError = Color.White,
    errorContainer = Color(0xFFFCE8E5),
    onErrorContainer = Color(0xFF7A2018),
    outline = Color(0xFFC6C6C8).copy(alpha = 0.55f),
    outlineVariant = Color(0xFFC6C6C8),
    scrim = Color(0x99000000)
)

private val DarkColorScheme = darkColorScheme(
    primary = darkSystemBlue,
    onPrimary = Color(0xFF06182E),
    primaryContainer = Color(0xFF173354),
    onPrimaryContainer = Color(0xFFD7E7FF),
    secondary = darkSystemIndigo,
    onSecondary = Color(0xFF0E1116),
    secondaryContainer = Color(0xFF2A3140),
    onSecondaryContainer = Color(0xFFDCE3EF),
    tertiary = darkSystemTeal,
    onTertiary = Color(0xFF0E1116),
    tertiaryContainer = Color(0xFF1E3A42),
    onTertiaryContainer = Color(0xFFD6EFF4),
    background = Color(0xFF000000),
    onBackground = Color(0xFFFFFFFF),
    surface = Color(0xFF1C1C1E),
    onSurface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFF1C1C1E),
    onSurfaceVariant = Color(0xFF98989D),
    surfaceTint = Color.Transparent,
    inverseSurface = Color(0xFFEDEFF3),
    inverseOnSurface = Color(0xFF171B22),
    error = darkSystemRed,
    onError = Color(0xFF3A0B07),
    errorContainer = Color(0xFF5A1712),
    onErrorContainer = Color(0xFFFFDAD6),
    outline = Color(0xFFC6C6C8).copy(alpha = 0.30f),
    outlineVariant = Color(0xFF38383A),
    scrim = Color(0xB3000000)
)

private val AppMaterialTypography = MaterialTypography(
    displayLarge = AppTypography.largeTitle,
    displayMedium = AppTypography.title1,
    displaySmall = AppTypography.title2,
    headlineLarge = AppTypography.title1,
    headlineMedium = AppTypography.title2,
    headlineSmall = AppTypography.title3,
    titleLarge = AppTypography.title3,
    titleMedium = AppTypography.headline,
    titleSmall = AppTypography.subheadline,
    bodyLarge = AppTypography.body,
    bodyMedium = AppTypography.callout,
    bodySmall = AppTypography.footnote,
    labelLarge = AppTypography.headline,
    labelMedium = AppTypography.subheadline,
    labelSmall = AppTypography.caption1
)

private val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(26.dp)
)

/**
 * Root theme. Material 3 is a theming carrier only; the palette is our own
 * neutral ramp with one accent, and the type scale is the iOS text hierarchy.
 */
@Composable
fun AppTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val appColors = if (darkTheme) DarkAppColors else LightAppColors
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    CompositionLocalProvider(
        LocalAppColors provides appColors,
        LocalGlassVariant provides GlassVariant.REGULAR
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AppMaterialTypography,
            shapes = AppShapes
        ) {
            CompositionLocalProvider(
                LocalTextStyle provides LocalTextStyle.current.copy(fontFamily = IosFontFamily),
                content = content
            )
        }
    }
}
