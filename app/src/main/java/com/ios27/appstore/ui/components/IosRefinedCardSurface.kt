package com.ios27.appstore.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils

enum class CardAmbientAnchor {
    /** For vertical centered-icon cards (Games charts, Arcade charts, Today story featured app card). */
    CENTER_UPPER,
    /** For horizontal row cards (Updates item cards — automatically respects LTR & RTL). */
    LEADING_ICON
}

private val DARK_CARD_BASE_BRUSH = Brush.verticalGradient(
    colorStops = arrayOf(
        0.00f to Color(0xFF17171B),
        0.50f to Color(0xFF111114),
        1.00f to Color(0xFF0E0E11)
    )
)

private val LIGHT_CARD_BASE_BRUSH = Brush.verticalGradient(
    colorStops = arrayOf(
        0.00f to Color(0xFFF9F9FC),
        1.00f to Color(0xFFF2F2F7)
    )
)

private val LIGHT_CARD_BORDER_BRUSH = Brush.verticalGradient(
    colorStops = arrayOf(
        0.00f to Color.Black.copy(alpha = 0.045f),
        1.00f to Color.Black.copy(alpha = 0.09f)
    )
)

/**
 * Extracts a refined, luminous ambient tint from [iconUrl] using the app's existing
 * off-main cached [ArtworkPalette] (zero main-thread bitmap decoding).
 * Returns `null` for monochrome/neutral icons so they fall back to a crisp neutral sheen.
 */
@Composable
fun rememberSubtleCardIconTint(
    iconUrl: String?,
    isDark: Boolean
): Color? {
    val cachedRaw = remember(iconUrl) { ArtworkPalette.peekDominant(iconUrl) }
    val context = LocalContext.current
    val rawColor: Color? = if (cachedRaw != null) {
        cachedRaw
    } else {
        produceState<Color?>(initialValue = null, iconUrl) {
            if (!iconUrl.isNullOrBlank()) {
                value = ArtworkPalette.dominant(context, iconUrl)
            }
        }.value
    }

    val refinedTarget = remember(rawColor, isDark) {
        rawColor?.let { refineCardAmbientHsl(it, isDark) }
    }
    if (cachedRaw != null) {
        return refinedTarget
    }
    val hasChromatic = refinedTarget != null
    val animatedColor by animateColorAsState(
        targetValue = refinedTarget ?: Color.Transparent,
        animationSpec = tween(durationMillis = 220),
        label = "refinedCardAmbientTint"
    )
    return if (hasChromatic && animatedColor.alpha > 0.01f) animatedColor else null
}

private fun refineCardAmbientHsl(rawColor: Color, isDark: Boolean): Color? {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(rawColor.copy(alpha = 1f).toArgb(), hsl)
    if (hsl[1] < 0.14f) return null
    hsl[1] = hsl[1].coerceIn(0.45f, 0.82f)
    hsl[2] = if (isDark) {
        hsl[2].coerceIn(0.48f, 0.62f)
    } else {
        hsl[2].coerceIn(0.42f, 0.56f)
    }
    return Color(ColorUtils.HSLToColor(hsl))
}

/**
 * Unified, zero-lag iOS 26 obsidian / pearl card surface with whisper-subtle icon-tinted
 * ambient aura and directional top-lit specular hairline border (`0.75.dp`).
 *
 * Uses strictly pure Compose gradients + `drawBehind` (zero Blur, Haze, RenderEffect, or Offscreen).
 */
@Composable
fun Modifier.iosRefinedAppCardSurface(
    shape: Shape,
    isDark: Boolean,
    ambientTint: Color?,
    ambientAnchor: CardAmbientAnchor = CardAmbientAnchor.CENTER_UPPER,
    ambientStrength: Float = 1f
): Modifier {
    val baseBrush = if (isDark) DARK_CARD_BASE_BRUSH else LIGHT_CARD_BASE_BRUSH
    val borderBrush = remember(isDark, ambientTint) {
        if (isDark) {
            val topTint = (ambientTint?.let { lerp(Color.White, it, 0.22f) } ?: Color.White)
                .copy(alpha = 0.16f)
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0.00f to topTint,
                    0.32f to Color.White.copy(alpha = 0.065f),
                    1.00f to Color.White.copy(alpha = 0.025f)
                )
            )
        } else {
            LIGHT_CARD_BORDER_BRUSH
        }
    }

    return this
        .clip(shape)
        .background(baseBrush)
        .drawWithCache {
            val anchor = when (ambientAnchor) {
                CardAmbientAnchor.CENTER_UPPER -> Offset(size.width * 0.5f, size.height * 0.36f)
                CardAmbientAnchor.LEADING_ICON -> {
                    val insetPx = 42.dp.toPx()
                    val x = if (layoutDirection == LayoutDirection.Rtl) size.width - insetPx else insetPx
                    Offset(x, insetPx)
                }
            }
            val radius = (size.maxDimension * if (ambientAnchor == CardAmbientAnchor.CENTER_UPPER) 0.72f else 0.58f)
                .coerceAtLeast(1f)

            val cachedBrush = if (ambientTint != null) {
                val peakAlpha = if (isDark) {
                    (0.13f * ambientStrength).coerceIn(0f, 0.16f)
                } else {
                    (0.075f * ambientStrength).coerceIn(0f, 0.10f)
                }
                val midAlpha = peakAlpha * if (isDark) 0.35f else 0.30f
                Brush.radialGradient(
                    colorStops = arrayOf(
                        0.00f to ambientTint.copy(alpha = peakAlpha),
                        0.52f to ambientTint.copy(alpha = midAlpha),
                        1.00f to Color.Transparent
                    ),
                    center = anchor,
                    radius = radius
                )
            } else if (isDark) {
                val sheenAlpha = (0.04f * ambientStrength).coerceIn(0f, 0.06f)
                Brush.radialGradient(
                    colorStops = arrayOf(
                        0.00f to Color.White.copy(alpha = sheenAlpha),
                        1.00f to Color.Transparent
                    ),
                    center = anchor,
                    radius = radius
                )
            } else {
                null
            }
            onDrawBehind {
                if (cachedBrush != null) {
                    drawRect(brush = cachedBrush)
                }
            }
        }
        .border(width = 0.75.dp, brush = borderBrush, shape = shape)
}
