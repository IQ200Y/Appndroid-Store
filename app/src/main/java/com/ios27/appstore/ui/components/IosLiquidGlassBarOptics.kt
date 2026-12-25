package com.ios27.appstore.ui.components

import android.graphics.BlurMaskFilter
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Physical iOS 26 capsule SDF specular rim AGSL shader.
 *
 * Strictly unrolled (zero loops, zero dynamic array indexing, all `sqrt`/divisors guarded)
 * for 100% Exynos Xclipse / Mali / Adreno compatibility. Emits premultiplied RGBA output.
 */
private const val CAPSULE_HIGHLIGHT_AGSL = """
    uniform float2 size;
    uniform float density;
    uniform float rimWidthPx;
    uniform float isDark;

    float sdCapsule(float2 p, float2 halfSize) {
        float r = min(halfSize.x, halfSize.y);
        float2 b = max(halfSize - float2(r), float2(0.0));
        float2 q = abs(p) - b;
        return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
    }

    half4 main(float2 fragCoord) {
        float2 halfSize = size * 0.5;
        if (halfSize.x <= 0.5 || halfSize.y <= 0.5) {
            return half4(0.0);
        }
        float2 p = fragCoord - halfSize;
        float d = sdCapsule(p, halfSize);
        if (d > 1.2 || d < -(rimWidthPx + 2.2)) {
            return half4(0.0);
        }

        float eps = 0.75;
        float2 grad = float2(
            sdCapsule(p + float2(eps, 0.0), halfSize) - sdCapsule(p - float2(eps, 0.0), halfSize),
            sdCapsule(p + float2(0.0, eps), halfSize) - sdCapsule(p - float2(0.0, eps), halfSize)
        );
        float gradLen = length(grad);
        float2 n = gradLen > 0.0001 ? (grad / gradLen) : float2(0.0, -1.0);

        float2 keyLight = normalize(float2(-0.55, -0.83));
        float primarySpec = pow(clamp(dot(n, keyLight), 0.0, 1.0), 1.7);
        float secondarySpec = pow(clamp(dot(n, -keyLight), 0.0, 1.0), 1.85);
        float spec = max(primarySpec, 0.64 * secondarySpec);

        float rimMask = smoothstep(-(rimWidthPx + 0.65), -rimWidthPx * 0.25, d) *
            (1.0 - smoothstep(-0.35, 0.55, d));

        if (isDark > 0.5) {
            float a = clamp(rimMask * (0.09 + 0.52 * spec), 0.0, 1.0);
            half3 col = half3(0.95, 0.97, 1.0);
            return half4(col * half(a), half(a));
        } else {
            float aW = clamp(rimMask * (0.28 + 0.64 * spec), 0.0, 1.0);
            float outerMask = smoothstep(-0.4, 0.0, d) * (1.0 - smoothstep(0.05, 0.55, d));
            float aB = outerMask * 0.09;
            float finalA = aW + aB * (1.0 - aW);
            return half4(half3(1.0) * half(aW), half(finalA));
        }
    }
"""

/**
 * Continuous exponential outer atmospheric bloom + delicate inner-edge caustic glow AGSL shader.
 *
 * Zero stepped rings, zero milky center wash, zero loops, zero dynamic arrays. Premultiplied RGBA.
 */
private const val CAPSULE_GLOW_AGSL = """
    uniform float2 canvasSize;
    uniform float2 pillSize;
    uniform float density;
    uniform float glowExtentPx;
    uniform float isDark;

    float sdCapsule(float2 p, float2 halfSize) {
        float r = min(halfSize.x, halfSize.y);
        float2 b = max(halfSize - float2(r), float2(0.0));
        float2 q = abs(p) - b;
        return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
    }

    half4 main(float2 fragCoord) {
        float2 halfPill = pillSize * 0.5;
        if (halfPill.x <= 0.5 || halfPill.y <= 0.5) {
            return half4(0.0);
        }
        float2 p = fragCoord - canvasSize * 0.5;
        float d = sdCapsule(p, halfPill);
        float innerCutoff = 4.5 * max(density, 0.5);
        if (d > glowExtentPx || d < -innerCutoff) {
            return half4(0.0);
        }

        float eps = 1.0;
        float2 grad = float2(
            sdCapsule(p + float2(eps, 0.0), halfPill) - sdCapsule(p - float2(eps, 0.0), halfPill),
            sdCapsule(p + float2(0.0, eps), halfPill) - sdCapsule(p - float2(0.0, eps), halfPill)
        );
        float gradLen = length(grad);
        float2 n = gradLen > 0.0001 ? (grad / gradLen) : float2(0.0, -1.0);

        float2 keyLight = normalize(float2(-0.55, -0.83));
        float primarySpec = pow(clamp(dot(n, keyLight), 0.0, 1.0), 1.7);
        float secondarySpec = pow(clamp(dot(n, -keyLight), 0.0, 1.0), 1.85);
        float lightBias = 0.58 + 0.42 * max(primarySpec, 0.72 * secondarySpec);

        float outerD = max(d, 0.0);
        float tOut = clamp(outerD / max(glowExtentPx, 1.0), 0.0, 1.0);
        float outerFalloff = exp(-tOut * 3.4) * (1.0 - smoothstep(0.62, 1.0, tOut));
        float outerPeak = isDark > 0.5 ? 0.17 : 0.24;
        float outerAlpha = outerFalloff * outerPeak * lightBias;

        float innerExtent = max(3.8 * density, 1.0);
        float innerD = max(-d, 0.0);
        float tIn = clamp(innerD / innerExtent, 0.0, 1.0);
        float innerFalloff = exp(-tIn * 3.2) * (1.0 - smoothstep(0.65, 1.0, tIn));
        float innerPeak = isDark > 0.5 ? 0.095 : 0.16;
        float innerAlpha = innerFalloff * innerPeak * lightBias;

        float outMix = smoothstep(-0.6, 0.6, d);
        float a = clamp(mix(innerAlpha, outerAlpha, outMix), 0.0, 1.0);
        half3 tint = isDark > 0.5 ? half3(0.88, 0.93, 1.0) : half3(1.0);
        return half4(tint * half(a), half(a));
    }
"""

/**
 * Physical iOS 26 specular glass hairline rim for horizontal (`Bottom`, `Top`) and vertical
 * (`Side`) navigation bar capsules. Must be placed OUTSIDE `tabsBackdrop` and underneath Layer 2.
 */
@Composable
fun IosLiquidGlassCapsuleHighlightOverlay(
    isDark: Boolean,
    modifier: Modifier = Modifier,
    rimWidth: Dp = 0.9.dp,
    sizeScale: Float = 1f,
    cutoutProvider: (() -> SideRailBorderCutout?)? = null
) {
    val density = LocalDensity.current
    val scaledRimWidth = (rimWidth * sizeScale.coerceIn(0.45f, 1.25f)).coerceAtLeast(0.55.dp)
    val highlightShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { RuntimeShader(CAPSULE_HIGHLIGHT_AGSL) }.getOrNull()
        } else {
            null
        }
    }
    val offscreenMod = if (cutoutProvider != null) {
        modifier.graphicsLayer {
            compositingStrategy = CompositingStrategy.Offscreen
        }
    } else {
        modifier
    }

    Canvas(modifier = offscreenMod) {
        val w = size.width
        val h = size.height
        if (w <= 1f || h <= 1f) return@Canvas
        val rimPx = scaledRimWidth.toPx().coerceAtLeast(0.75f)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && highlightShader != null) {
            highlightShader.setFloatUniform("size", w, h)
            highlightShader.setFloatUniform("density", density.density)
            highlightShader.setFloatUniform("rimWidthPx", rimPx)
            highlightShader.setFloatUniform("isDark", if (isDark) 1f else 0f)
            drawRect(brush = ShaderBrush(highlightShader))
        } else {
            // API < 33 fallback: subtle uniform base hairline + true 45-degree dual-catchlight stroke.
            val inset = rimPx * 0.5f
            val rrSize = Size((w - rimPx).coerceAtLeast(1f), (h - rimPx).coerceAtLeast(1f))
            val r = min(rrSize.width, rrSize.height) * 0.5f
            val corner = CornerRadius(r, r)
            val stroke = Stroke(width = rimPx)

            drawRoundRect(
                color = if (isDark) Color(0xFFF2F7FF).copy(alpha = 0.14f) else Color.White.copy(alpha = 0.34f),
                topLeft = Offset(inset, inset),
                size = rrSize,
                cornerRadius = corner,
                style = stroke
            )

            val diag = min(w, h) * 0.85f
            val cx = w * 0.5f
            val cy = h * 0.5f
            val catchlightBrush = Brush.linearGradient(
                0.0f to Color.White.copy(alpha = if (isDark) 0.58f else 0.90f),
                0.35f to Color.White.copy(alpha = if (isDark) 0.12f else 0.28f),
                0.65f to Color.White.copy(alpha = if (isDark) 0.10f else 0.24f),
                1.0f to Color.White.copy(alpha = if (isDark) 0.38f else 0.64f),
                start = Offset(cx - diag * 0.55f, cy - diag * 0.83f),
                end = Offset(cx + diag * 0.55f, cy + diag * 0.83f)
            )
            drawRoundRect(
                brush = catchlightBrush,
                topLeft = Offset(inset, inset),
                size = rrSize,
                cornerRadius = corner,
                style = stroke
            )
        }

        if (cutoutProvider != null) {
            val cutout = cutoutProvider()
            if (cutout != null && cutout.radiusPx > 0.5f) {
                val c = Offset(cutout.localCenterX, cutout.localCenterY)
                val r = cutout.radiusPx
                drawCircle(
                    brush = Brush.radialGradient(
                        0.0f to Color.Black,
                        0.55f to Color.Black,
                        1.0f to Color.Transparent,
                        center = c,
                        radius = r
                    ),
                    radius = r,
                    center = c,
                    blendMode = BlendMode.DstOut
                )
            }
        }
    }
}

/**
 * Continuous optical perimeter glow + delicate inner-edge caustic bloom for a fixed-size
 * navigation capsule (`Side` bar). Must be placed OUTSIDE `tabsBackdrop`.
 */
@Composable
fun IosLiquidGlassCapsuleGlowOverlay(
    pillWidth: Dp,
    pillHeight: Dp,
    isDark: Boolean,
    modifier: Modifier = Modifier,
    glowExtent: Dp = 11.dp,
    sizeScale: Float = 1f
) {
    IosLiquidGlassCapsuleGlowOverlay(
        isDark = isDark,
        modifier = modifier
            .width(pillWidth)
            .height(pillHeight),
        glowExtent = glowExtent,
        sizeScale = sizeScale
    )
}

/**
 * Continuous optical perimeter glow + delicate inner-edge caustic bloom expanding cleanly
 * beyond any measured pill bounds via unclipped bleed layout (supports dynamic-width
 * `Bottom` and `Top` bars as well as fixed-size `Side` bars and mini previews).
 */
@Composable
fun IosLiquidGlassCapsuleGlowOverlay(
    isDark: Boolean,
    modifier: Modifier = Modifier,
    glowExtent: Dp = 11.dp,
    sizeScale: Float = 1f
) {
    val density = LocalDensity.current
    val scaledExtent = (glowExtent * sizeScale.coerceIn(0.35f, 1.25f)).coerceAtLeast(4.dp)
    val extentPxInt = with(density) { scaledExtent.toPx() }.roundToInt().coerceAtLeast(1)
    val glowShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { RuntimeShader(CAPSULE_GLOW_AGSL) }.getOrNull()
        } else {
            null
        }
    }

    Canvas(
        modifier = modifier
            .layout { measurable, constraints ->
                val baseW = if (constraints.hasBoundedWidth) constraints.maxWidth.coerceAtLeast(1) else 1
                val baseH = if (constraints.hasBoundedHeight) constraints.maxHeight.coerceAtLeast(1) else 1
                val extra = extentPxInt * 2
                val expandedW = (baseW + extra).coerceAtLeast(1)
                val expandedH = (baseH + extra).coerceAtLeast(1)
                val placeable = measurable.measure(
                    constraints.copy(
                        minWidth = expandedW,
                        maxWidth = expandedW,
                        minHeight = expandedH,
                        maxHeight = expandedH
                    )
                )
                layout(baseW, baseH) {
                    placeable.place(-extentPxInt, -extentPxInt)
                }
            }
            .graphicsLayer { clip = false }
    ) {
        val cw = size.width
        val ch = size.height
        val extentPx = extentPxInt.toFloat()
        val pw = (cw - extentPx * 2f).coerceAtLeast(1f)
        val ph = (ch - extentPx * 2f).coerceAtLeast(1f)
        if (pw <= 1f || ph <= 1f) return@Canvas

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && glowShader != null) {
            glowShader.setFloatUniform("canvasSize", cw, ch)
            glowShader.setFloatUniform("pillSize", pw, ph)
            glowShader.setFloatUniform("density", density.density)
            glowShader.setFloatUniform("glowExtentPx", extentPx)
            glowShader.setFloatUniform("isDark", if (isDark) 1f else 0f)
            drawRect(brush = ShaderBrush(glowShader))
        } else {
            // API < 33 fallback: smooth native BlurMaskFilter outer glow + delicate inner caustic stroke.
            val corner = min(pw, ph) * 0.5f
            val blurRadius = (extentPx * 0.7f).coerceAtLeast(1f)
            val glowColor = if (isDark) {
                Color(0xFFE0EDFF).copy(alpha = 0.20f)
            } else {
                Color.White.copy(alpha = 0.30f)
            }
            drawIntoCanvas { canvas ->
                val paint = Paint().asFrameworkPaint().apply {
                    isAntiAlias = true
                    style = android.graphics.Paint.Style.FILL
                    color = glowColor.toArgb()
                    maskFilter = BlurMaskFilter(blurRadius, BlurMaskFilter.Blur.OUTER)
                }
                canvas.nativeCanvas.drawRoundRect(
                    extentPx,
                    extentPx,
                    extentPx + pw,
                    extentPx + ph,
                    corner,
                    corner,
                    paint
                )
            }
            val innerStrokePx = 1.5.dp.toPx() * sizeScale.coerceIn(0.45f, 1.25f)
            drawRoundRect(
                color = if (isDark) Color(0xFFE0EDFF).copy(alpha = 0.08f) else Color.White.copy(alpha = 0.14f),
                topLeft = Offset(extentPx + innerStrokePx * 0.5f, extentPx + innerStrokePx * 0.5f),
                size = Size((pw - innerStrokePx).coerceAtLeast(1f), (ph - innerStrokePx).coerceAtLeast(1f)),
                cornerRadius = CornerRadius(corner, corner),
                style = Stroke(width = innerStrokePx)
            )
        }
    }
}
