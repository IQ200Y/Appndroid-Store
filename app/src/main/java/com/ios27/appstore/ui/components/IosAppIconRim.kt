package com.ios27.appstore.ui.components

import androidx.compose.foundation.border
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val DARK_ICON_RIM_BRUSH = Brush.linearGradient(
    colorStops = arrayOf(
        0.00f to Color.White.copy(alpha = 0.46f), // Crisp top-left catch-light
        0.24f to Color.White.copy(alpha = 0.20f), // Smooth taper along top & left
        0.50f to Color.White.copy(alpha = 0.06f), // Whisper-subtle edge at top-right & bottom-left
        0.76f to Color.White.copy(alpha = 0.13f), // Soft ramp toward bottom-right
        1.00f to Color.White.copy(alpha = 0.28f), // Softer bottom-right secondary reflection
    ),
    start = Offset.Zero,
    end = Offset.Infinite,
)

private val LIGHT_ICON_RIM_BRUSH = Brush.linearGradient(
    colorStops = arrayOf(
        0.00f to Color.White.copy(alpha = 0.42f),
        0.24f to Color.White.copy(alpha = 0.16f),
        0.50f to Color.Black.copy(alpha = 0.08f), // Clean subtle separation on light theme
        0.76f to Color.White.copy(alpha = 0.12f),
        1.00f to Color.White.copy(alpha = 0.24f),
    ),
    start = Offset.Zero,
    end = Offset.Infinite,
)

/**
 * Draws a single razor-thin, anti-aliased diagonal iOS 26 Liquid Glass specular hairline
 * using the exact [shape] of the clipped app icon.
 */
fun Modifier.iosLiquidGlassIconRim(
    shape: Shape,
    isDarkTheme: Boolean = true,
    strokeWidth: Dp = 0.9.dp,
): Modifier {
    val brush = if (isDarkTheme) DARK_ICON_RIM_BRUSH else LIGHT_ICON_RIM_BRUSH
    return this.border(width = strokeWidth, brush = brush, shape = shape)
}
