@file:Suppress("unused")

package com.ios27.appstore.ui.shaders

import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ios27.appstore.data.settings.GlassSurfaceStyle
import com.ios27.appstore.ui.components.GlassSurfaceRole
import com.ios27.appstore.ui.components.resolveRoleSurfaceTuning
import com.ios27.appstore.ui.theme.LocalAppColors
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.glass.GlassOptics
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.OpticalSizeValue
import dev.chrisbanes.haze.glass.RefractionProfile
import dev.chrisbanes.haze.glass.hazeGlass
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

/* ========================================================================== *
 * LiquidGlassSystem
 *
 * The single, standalone design system for the whole store. It defines the two
 * material tiers, the shared tokens (radii, springs, rim colours) and the AGSL
 * optical shader. Every glass surface in the app is built from these APIs so
 * the material behaves identically from the tab bar to the smallest GET pill.
 *
 *  Tier 1 - HIGH_REFRACTION : primary focal chrome (tab bar, sliding lens,
 *           floating search field). Real live-backdrop refraction from Haze 2
 *           plus a runtime AGSL shader that adds a convex barrel lens,
 *           chromatic dispersion along the curved border, an 18.dp blurred
 *           core and a 1.5.dp top-to-bottom specular rim.
 *  Tier 2 - FROSTED : high-frequency surfaces (card overlays, sticky headers,
 *           modal sheets, small controls). Live backdrop blur + saturation
 *           boost + White@0.25 tint + a 1.dp specular hairline. Cheap enough
 *           to keep scrolling at 60/120fps.
 * ========================================================================== */

enum class GlassVariant { REGULAR, CLEAR }

enum class GlassContentTone { AUTO, LIGHT, DARK }

/** Which of the two material tiers a surface uses. */
enum class GlassTier { HIGH_REFRACTION, FROSTED }

val LocalHazeState: ProvidableCompositionLocal<HazeState?> = staticCompositionLocalOf { null }
val LocalGlassVariant = staticCompositionLocalOf { GlassVariant.REGULAR }
val LocalGlassScrollVelocity = staticCompositionLocalOf<State<Float>> { mutableStateOf(0f) }
val LocalGlassContentTone = staticCompositionLocalOf { GlassContentTone.AUTO }

/** Central design tokens — change here to restyle glass across the entire app. */
object LiquidGlassTokens {
    val CardRadius = 28.dp
    val IconRadius = 16.dp
    val PillRadius = 50.dp
    val SheetRadius = 28.dp
    val BlurCore = 18.dp
    val RimWidth = 1.5.dp

    /** Damped spring used by every interactive glass element (0.65 / 300). */
    fun <T> glassSpring() = spring<T>(dampingRatio = 0.65f, stiffness = 300f)

    const val PressScale = 0.94f
    const val ActiveTabScale = 1.15f
    const val LensMagnification = 1.08f

    val RimTop: Color get() = Color.White.copy(alpha = 0.75f)
    val RimBottom: Color get() = Color.White.copy(alpha = 0.15f)
    val Tier2Tint: Color get() = Color.White.copy(alpha = 0.25f)
    const val SaturationBoost = 1.35f
    const val AberrationPx = 1.6f
}

/* -------------------------------------------------------------------------- *
 * Continuous-corner (squircle) shapes
 * -------------------------------------------------------------------------- */

/**
 * A superellipse (n = 4) rounded rectangle: the corner curves flow into the
 * straight edges with no tangent discontinuity, the way iOScontinuous corners
 * do. [corner] is the inset/radius of the curved region.
 */
@Composable
fun squircle(corner: Dp): Shape {
    val rPx = corner.value * LocalDensity.current.density
    return remember(rPx) {
        GenericShape { size, _ ->
            val r = rPx.coerceAtMost(minOf(size.width, size.height) / 2f)
            val e = 0.5f // 2 / n, n = 4
            val w = size.width
            val h = size.height

            fun arc(cx: Float, cy: Float, from: Float, to: Float) {
                val steps = 14
                for (i in 0..steps) {
                    val t = Math.toRadians((from + (to - from) * (i.toFloat() / steps)).toDouble()).toFloat()
                    val c = cos(t)
                    val s = sin(t)
                    val x = cx + r * sign(c) * abs(c).pow(e)
                    val y = cy + r * sign(s) * abs(s).pow(e)
                    lineTo(x, y)
                }
            }

            // Start at the left edge of the top-left corner and walk clockwise.
            moveTo(0f, r)
            arc(r, r, 180f, 270f)            // top-left
            lineTo(w - r, 0f)
            arc(w - r, r, 270f, 360f)        // top-right
            lineTo(w, h - r)
            arc(w - r, h - r, 0f, 90f)       // bottom-right
            lineTo(r, h)
            arc(r, h - r, 90f, 180f)         // bottom-left
            close()
        }
    }
}

/** Full superellipse used for app icons (no straight edges). */
val IconSquircle: Shape = GenericShape { size, _ ->
    val a = size.width / 2f
    val b = size.height / 2f
    val exponent = 0.455f // 2 / n with n ~ 4.4
    val steps = 96
    for (i in 0..steps) {
        val t = (i.toFloat() / steps) * 2f * PI.toFloat()
        val ct = cos(t)
        val st = sin(t)
        val x = a + a * sign(ct) * abs(ct).pow(exponent)
        val y = b + b * sign(st) * abs(st).pow(exponent)
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

/* -------------------------------------------------------------------------- *
 * AGSL optical shader - Tier 1
 * -------------------------------------------------------------------------- */

/**
 * Convex barrel lens + chromatic dispersion + specular rim.
 *
 * `content` is the live backdrop supplied by RenderEffect.createRuntimeShaderEffect.
 * The SDF keeps the lens, prismatic fringe and rim confined to the glass shape,
 * and the top-to-bottom rim gradient gives the material its light direction.
 */
private const val OPTICAL_AGSL = """
uniform shader content;
uniform float2 resolution;
uniform float cornerRadius;
uniform float rimWidth;
uniform float lens;
uniform float aberration;
uniform half3 rimTop;
uniform half3 rimBottom;
uniform float sheen;

float sdRoundRect(float2 p, float2 halfSize, float r) {
    float2 q = abs(p) - halfSize + float2(r, r);
    return min(max(q.x, q.y), 0.0) + length(max(q, float2(0.0, 0.0))) - r;
}

half4 main(float2 xy) {
    float2 center = 0.5 * resolution;
    float2 halfSize = 0.5 * resolution;
    float sd = sdRoundRect(xy - center, halfSize, cornerRadius);

    // Convex magnifier: sample closer to the centre, easing to no shift at the
    // outer radius so the artwork stays anchored at the borders.
    float2 d = xy - center;
    float rr = clamp(length(d) / max(length(halfSize), 1.0), 0.0, 1.0);
    float bend = lens * (1.0 - rr * rr);
    float2 src = clamp(center + d * (1.0 - bend), float2(0.0, 0.0), resolution);

    // Prismatic RGB split that only appears near the curved border.
    float edge = smoothstep(-rimWidth * 4.0, 0.0, sd);
    float2 dir = d / max(length(d), 1.0);
    float2 off = dir * aberration * edge;
    half4 cr = content.eval(clamp(src + off, float2(0.0, 0.0), resolution));
    half4 cg = content.eval(src);
    half4 cb = content.eval(clamp(src - off, float2(0.0, 0.0), resolution));
    half3 rgb = half3(cr.r, cg.g, cb.b);
    float a = max(cr.a, max(cg.a, cb.a));

    // 1.5.dp specular rim, white at the top fading towards the bottom.
    float rim = smoothstep(-rimWidth, 0.0, sd) * (1.0 - smoothstep(0.0, rimWidth, sd));
    half3 rimColor = mix(rimTop, rimBottom, clamp(xy.y / resolution.y, 0.0, 1.0));
    rgb = mix(rgb, rimColor, rim);

    // Soft top-left sheen + shape mask keeps the highlight inside the glass.
    float sheenValue = sheen * (1.0 - clamp(xy.y / resolution.y, 0.0, 1.0))
                     * (1.0 - clamp(xy.x / resolution.x, 0.0, 1.0));
    rgb += half3(sheenValue);
    float inside = 1.0 - smoothstep(-1.0, 1.0, sd);
    return half4(rgb, max(a, rim) * inside);
}
"""

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun createOpticalShader(): RuntimeShader = RuntimeShader(OPTICAL_AGSL)

@Composable
private fun rememberOpticalEffect(): Pair<RuntimeShader?, androidx.compose.ui.graphics.RenderEffect?> {
    return remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val shader = runCatching { createOpticalShader() }.getOrNull()
            val effect = shader?.let {
                android.graphics.RenderEffect
                    .createRuntimeShaderEffect(it, "content")
                    .asComposeRenderEffect()
            }
            shader to effect
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Android 12: no AGSL RuntimeShader, use a clean blur RenderEffect.
            null to android.graphics.RenderEffect
                .createBlurEffect(6f, 6f, Shader.TileMode.CLAMP)
                .asComposeRenderEffect()
        } else {
            null to null
        }
    }
}

/* -------------------------------------------------------------------------- *
 * Modifier helpers
 * -------------------------------------------------------------------------- */

private fun Modifier.clipCompat(shape: Shape): Modifier = this.clip(shape)

private fun Modifier.glassFallback(
    shape: Shape,
    scrim: Color,
    rim: Float
): Modifier = this
    .clipCompat(shape)
    .background(scrim)
    .then(
        if (rim > 0f) Modifier.border(
            rim.dp,
            Brush.verticalGradient(listOf(LiquidGlassTokens.RimTop, LiquidGlassTokens.RimBottom)),
            shape
        ) else Modifier
    )

/**
 * Tier 1 — high-refraction optical glass.
 *
 * Haze 2 records the live scrollable content behind the surface and applies a
 * real edge lens. On top of that, an AGSL RuntimeShader (API 33+) adds convex
 * barrel magnification, chromatic dispersion at the rim, the blurred core and
 * the specular light gradient. Android 12 falls back to a blur RenderEffect and
 * older devices to a tinted scrim.
 */
@Composable
fun Modifier.highRefractionGlass(
    cornerRadius: Dp = LiquidGlassTokens.CardRadius,
    rimIntensity: Float = 1f,
    enabled: Boolean = true,
    contentTone: GlassContentTone = GlassContentTone.AUTO,
    lens: Float = LiquidGlassTokens.LensMagnification - 1f,
    /** Optional translucent fill drawn inside the optical layer. Use it when
     * the backdrop is plain white and the glass would otherwise disappear. */
    tint: Color = Color.Unspecified,
    /** RGB prismatic fringe strength along the curved border. */
    chromatic: Float = 0.12f
): Modifier {
    if (!enabled) return this
    val cardsStyle = LocalLiquidGlassConfig.current.cardsAndToolbarsStyle
    if (cardsStyle != GlassSurfaceStyle.LIQUID_GLASS) {
        return this.frostedGlass(
            cornerRadius = cornerRadius,
            tint = if (tint == Color.Unspecified) LiquidGlassTokens.Tier2Tint else tint,
            blurRadius = LiquidGlassTokens.BlurCore,
            rimIntensity = rimIntensity,
            enabled = enabled
        )
    }

    val glassConfig = LocalLiquidGlassConfig.current
    val colors = LocalAppColors.current
    val shape = squircle(cornerRadius)
    if (!glassConfig.cardsAndToolbarsBlurEnabled && !glassConfig.needsButtonsLiveBackdrop) {
        val solidBg = if (tint != Color.Unspecified) {
            tint.copy(alpha = 0.96f)
        } else if (colors.isDark) {
            Color(0xFF1C1C1E).copy(alpha = 0.96f)
        } else {
            Color(0xFFF7F7F9).copy(alpha = 0.96f)
        }
        val solidRim = if (colors.isDark) {
            Color.White.copy(alpha = 0.14f * rimIntensity)
        } else {
            Color.Black.copy(alpha = 0.08f * rimIntensity)
        }
        return this
            .clipCompat(shape)
            .background(solidBg)
            .then(if (rimIntensity > 0f) Modifier.border(0.75.dp, solidRim, shape) else Modifier)
    }

    val hazeState = LocalHazeState.current
    val velocityState = LocalGlassScrollVelocity.current
    val ambientTone = LocalGlassContentTone.current
    val tone = if (contentTone == GlassContentTone.AUTO) ambientTone else contentTone
    val (shader, effect) = rememberOpticalEffect()

    // Touch response: the material brightens slightly while held.
    var isPressed by remember { mutableStateOf(false) }
    val pressState = animateFloatAsState(
        targetValue = if (isPressed) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 300f),
        label = "glassPress"
    )
    val touch = Modifier.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                isPressed = awaitPointerEvent(PointerEventPass.Initial).changes.any { it.pressed }
            }
        }
    }

    val fallbackScrim = if (colors.isDark) Color(0xFF171B22).copy(alpha = 0.72f)
                        else Color.White.copy(alpha = 0.72f)
    if (hazeState == null) return this.then(touch).glassFallback(shape, fallbackScrim, rimIntensity)

    val style = remember(cornerRadius, tone, colors.isDark, rimIntensity, chromatic) {
        GlassStyle.regular.then {
            this.shape(RoundedCornerShape(cornerRadius))
            tint(
                when {
                    tone == GlassContentTone.DARK && !colors.isDark -> Color.White.copy(alpha = 0.14f)
                    tone == GlassContentTone.LIGHT -> Color.Black.copy(alpha = 0.18f)
                    colors.isDark -> Color.White.copy(alpha = 0.08f)
                    else -> Color.White.copy(alpha = 0.10f)
                }
            )
            specularIntensity(0.6f * rimIntensity)
            chromaticAberrationStrength(chromatic)
            optics {
                copy(
                    refractionStrength = 0.95f,
                    refractionDisplacement = 10.dp,
                    refractionProfile = RefractionProfile.Edge(30.dp),
                    blurRadius = OpticalSizeValue.Fixed(LiquidGlassTokens.BlurCore)
                )
            }
        }
    }

    return this
        .then(touch)
        .graphicsLayer {
            if (effect != null) {
                if (shader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val velocity = velocityState.value.coerceIn(-1f, 1f)
                    val press = pressState.value
                    shader.setFloatUniform("resolution", size.width, size.height)
                    shader.setFloatUniform("cornerRadius", cornerRadius.toPx())
                    shader.setFloatUniform("rimWidth", LiquidGlassTokens.RimWidth.toPx() * rimIntensity)
                    shader.setFloatUniform("lens", lens * (1f + abs(velocity) * 0.35f))
                    shader.setFloatUniform("aberration", LiquidGlassTokens.AberrationPx)
                    shader.setFloatUniform(
                        "rimTop",
                        LiquidGlassTokens.RimTop.red,
                        LiquidGlassTokens.RimTop.green,
                        LiquidGlassTokens.RimTop.blue
                    )
                    shader.setFloatUniform(
                        "rimBottom",
                        LiquidGlassTokens.RimBottom.red,
                        LiquidGlassTokens.RimBottom.green,
                        LiquidGlassTokens.RimBottom.blue
                    )
                    shader.setFloatUniform("sheen", 0.06f + press * 0.05f)
                }
                renderEffect = effect
            }
        }
        .hazeGlass(input = HazeInput.Sources(hazeState), style = style)
        .then(
            if (tint == Color.Unspecified) Modifier
            else Modifier.background(tint, RoundedCornerShape(cornerRadius))
        )
}

// Standard luminance-preserving saturation matrix allocated once for Tier 2 glass.
private val TIER2_SATURATION_FILTER: ColorFilter = run {
    val s = LiquidGlassTokens.SaturationBoost
    ColorFilter.colorMatrix(
        ColorMatrix(
            floatArrayOf(
                0.213f + 0.787f * s, 0.715f - 0.715f * s, 0.072f - 0.072f * s, 0f, 0f,
                0.213f - 0.213f * s, 0.715f + 0.285f * s, 0.072f - 0.072f * s, 0f, 0f,
                0.213f - 0.213f * s, 0.715f - 0.715f * s, 0.072f + 0.928f * s, 0f, 0f,
                0f, 0f, 0f, 1f, 0f,
                0f, 0f, 0f, 0f, 1f
            )
        )
    )
}

/**
 * Tier 2 — lightweight specular frosted glass for scrolling surfaces.
 *
 * Real-time backdrop blur with a saturation boost, a translucent white tint and
 * a 1.dp specular hairline. Deliberately cheap: no AGSL lens, no chromatic
 * shader, so lists stay at 60/120fps.
 */
@Composable
fun Modifier.frostedGlass(
    cornerRadius: Dp = LiquidGlassTokens.CardRadius,
    tint: Color = LiquidGlassTokens.Tier2Tint,
    blurRadius: Dp = 14.dp,
    rimIntensity: Float = 1f,
    enabled: Boolean = true,
    hazeStateOverride: HazeState? = null
): Modifier {
    if (!enabled) return this
    val glassConfig = LocalLiquidGlassConfig.current
    val colors = LocalAppColors.current
    val hazeState = hazeStateOverride ?: LocalHazeState.current
    val shape = squircle(cornerRadius)
    val synced = resolveRoleSurfaceTuning(
        glassConfig = glassConfig,
        sectionStyle = glassConfig.cardsAndToolbarsStyle,
        role = GlassSurfaceRole.CARD_OR_TOOLBAR,
        isDark = colors.isDark
    )
    val resolvedTint = when {
        synced != null && tint == LiquidGlassTokens.Tier2Tint -> synced.surfaceColor
        colors.isDark -> tint.copy(alpha = tint.alpha * 0.6f)
        else -> tint
    }
    val effectiveBlurRadius = synced?.blurRadiusDp?.dp ?: blurRadius
    val effectiveRimIntensity = if (synced != null && !synced.edgeHighlight) 0f else rimIntensity
    val enableVibrancy = synced?.vibrancy ?: true

    if (!glassConfig.cardsAndToolbarsBlurEnabled) {
        val solidSurface = if (colors.isDark && tint == LiquidGlassTokens.Tier2Tint) {
            Color(0xFF2C2C2E).copy(alpha = 0.94f)
        } else {
            resolvedTint.copy(alpha = 0.94f)
        }
        val solidRimTop = if (colors.isDark) {
            Color.White.copy(alpha = 0.16f * rimIntensity)
        } else {
            Color.Black.copy(alpha = 0.08f * rimIntensity)
        }
        val solidRimBottom = if (colors.isDark) {
            Color.White.copy(alpha = 0.06f * rimIntensity)
        } else {
            Color.Black.copy(alpha = 0.04f * rimIntensity)
        }
        return this
            .clipCompat(shape)
            .background(solidSurface)
            .then(
                if (rimIntensity > 0f) Modifier.border(
                    1.dp,
                    Brush.verticalGradient(listOf(solidRimTop, solidRimBottom)),
                    shape
                ) else Modifier
            )
    }

    if (hazeState == null) {
        return this.glassFallback(shape, resolvedTint.copy(alpha = 0.8f), rimIntensity)
    }

    val blurStyle = remember(cornerRadius, resolvedTint, effectiveBlurRadius, enableVibrancy) {
        HazeBlurStyle {
            blurRadius(effectiveBlurRadius)
            backgroundColor(resolvedTint)
            colorEffects(
                if (enableVibrancy) {
                    listOf(
                        HazeColorEffect.tint(resolvedTint),
                        HazeColorEffect.colorFilter(TIER2_SATURATION_FILTER)
                    )
                } else {
                    listOf(HazeColorEffect.tint(resolvedTint))
                }
            )
            noiseFactor(0.015f)
        }
    }

    return this
        .clipCompat(shape)
        .hazeBlur(input = HazeInput.Sources(hazeState), style = blurStyle)
        .then(
            if (effectiveRimIntensity > 0f) Modifier.border(
                1.dp,
                Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = 0.75f * effectiveRimIntensity),
                        Color.White.copy(alpha = 0.15f * effectiveRimIntensity)
                    )
                ),
                shape
            ) else Modifier
        )
}

/**
 * A ready-made glass surface: an absolute-positioned glass layer behind the
 * caller's content, so the AGSL lens never distorts foreground text or icons.
 */
@Composable
fun LiquidGlassSurface(
    modifier: Modifier = Modifier,
    tier: GlassTier = GlassTier.HIGH_REFRACTION,
    cornerRadius: Dp = LiquidGlassTokens.CardRadius,
    rimIntensity: Float = 1f,
    contentTone: GlassContentTone = GlassContentTone.AUTO,
    content: @Composable () -> Unit
) {
    Box(modifier) {
        val glass = when (tier) {
            GlassTier.HIGH_REFRACTION -> Modifier.highRefractionGlass(
                cornerRadius = cornerRadius,
                rimIntensity = rimIntensity,
                contentTone = contentTone
            )
            GlassTier.FROSTED -> Modifier.frostedGlass(
                cornerRadius = cornerRadius,
                rimIntensity = rimIntensity
            )
        }
        // The glass layer is pinned behind the content so the AGSL lens never
        // distorts text or icons drawn by the caller.
        Box(Modifier.fillMaxSize().then(glass))
        content()
    }
}

/* -------------------------------------------------------------------------- *
 * Legacy compatibility API - same package, same names, new material.
 * Keeping these delegates means existing callers compile unchanged while every
 * surface now uses the two-tier system above.
 * -------------------------------------------------------------------------- */

@Composable
fun Modifier.liquidGlassScrim(
    color: Color = Color.White.copy(alpha = 0.24f),
    cornerRadius: Dp = 22.dp
): Modifier = this.clipCompat(squircle(cornerRadius)).background(color)

@Composable
fun Modifier.liquidGlassFallback(
    color: Color = Color.White.copy(alpha = 0.24f),
    cornerRadius: Dp = 22.dp
): Modifier = liquidGlassScrim(color = color, cornerRadius = cornerRadius)

/**
 * Opaque content-layer surface. Content sits on quiet neutral surfaces with a
 * hairline; the two glass tiers are reserved for the functional layer.
 */
@Composable
fun Modifier.contentSurface(cornerRadius: Dp = 16.dp): Modifier {
    val colors = LocalAppColors.current
    val surface = if (colors.isDark) Color(0xFF171B22) else Color(0xFFFFFFFF)
    val shape = squircle(cornerRadius)
    return this
        .clipCompat(shape)
        .background(surface)
        .border(1.dp, colors.separator, shape)
}

@Composable
fun Modifier.liquidGlass(
    variant: GlassVariant = GlassVariant.REGULAR,
    cornerRadius: Dp = 22.dp,
    rimIntensity: Float = 0.6f,
    enabled: Boolean = true,
    contentTone: GlassContentTone = GlassContentTone.AUTO
): Modifier = highRefractionGlass(
    cornerRadius = cornerRadius,
    rimIntensity = rimIntensity,
    enabled = enabled,
    contentTone = contentTone
)

/* -------------------------------------------------------------------------- *
 * Live backdrop recorded by the app's single Haze host.
 * -------------------------------------------------------------------------- */

@Composable
fun LiquidGlassBackdrop(modifier: Modifier = Modifier) {
    val colors = LocalAppColors.current
    val shapeColor = if (colors.isDark) Color(0xFF2B323D) else Color(0xFFFFFFFF)
    val strength = if (colors.isDark) 0.42f else 0.85f

    // Static soft radial field: avoids running a continuous 60/120fps Canvas
    // animation behind opaque screens when idle.
    Canvas(modifier.fillMaxSize()) {
        drawRect(colors.systemBackground)
        val span = maxOf(size.width, size.height)

        fun softField(cx: Float, cy: Float, radius: Float) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        shapeColor.copy(alpha = strength),
                        shapeColor.copy(alpha = 0f)
                    ),
                    center = Offset(cx, cy),
                    radius = radius
                ),
                center = Offset(cx, cy),
                radius = radius
            )
        }

        softField(
            cx = size.width * 0.24f,
            cy = size.height * 0.16f,
            radius = span * 0.62f
        )
        softField(
            cx = size.width * 0.80f,
            cy = size.height * 0.78f,
            radius = span * 0.58f
        )
    }
}
