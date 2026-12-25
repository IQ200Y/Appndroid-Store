package com.ios27.appstore.ui.components

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.ios27.appstore.data.settings.GlassSurfaceStyle
import com.ios27.appstore.ui.theme.LocalAppColors
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sqrt

private val SLIDER_CONTAINER_HEIGHT = 40.dp
private val SLIDER_TRACK_HEIGHT = 6.dp
private val SLIDER_THUMB_REST_W = 38.dp
private val SLIDER_THUMB_REST_H = 24.dp
private val SLIDER_LIQUID_W = 58.dp
private val SLIDER_LIQUID_H = 38.dp
private val SLIDER_FROSTED_W = 44.dp
private val SLIDER_FROSTED_H = 28.dp
private val SLIDER_PAD_V = 26.dp
private val SLIDER_PAD_H = 40.dp

private val IosSliderBlueLight = Color(0xFF007AFF)
private val IosSliderBlueDark = Color(0xFF0A84FF)
private val IosSliderUnfilledLight = Color(0xFFE5E5EA)
private val IosSliderUnfilledDark = Color(0xFF48484A)

private enum class SliderRenderMode {
    LIQUID_GLASS,
    FROSTED,
    SOLID
}

/**
 * Verified iOS 26/27 borderless optical Liquid Glass slider AGSL shader (API 33+),
 * rendered via [ShaderBrush] on an unclipped padded [Canvas] with fluid velocity slosh,
 * sideways-Y dome flaring, saturated directional caustics, and strictly ascending smoothstep bounds.
 */
private const val LIQUID_GLASS_SLIDER_AGSL = """
    uniform float2 inactiveTrackCenter;
    uniform float2 inactiveTrackHalfSize;
    uniform float2 activeTrackCenter;
    uniform float2 activeTrackHalfSize;
    uniform float hasActiveTrack;
    uniform float2 lensCenter;
    uniform float2 lensHalfSize;
    uniform float4 activeTrackColor;
    uniform float4 inactiveTrackColor;
    uniform float4 surfaceColor;
    uniform float lensProgress;
    uniform float velNorm;
    uniform float isDark;
    uniform float isRtl;
    uniform float refractionScale;
    uniform float caScale;
    uniform float sheenScale;

    float sdCapsule(float2 p, float2 halfSize) {
        float r = min(halfSize.x, halfSize.y);
        float2 b = max(halfSize - float2(r), float2(0.0));
        float2 q = abs(p) - b;
        return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;
    }

    float2 capsuleNormal(float2 p, float2 halfSize) {
        float e = 0.75;
        float dx = sdCapsule(p + float2(e, 0.0), halfSize) - sdCapsule(p - float2(e, 0.0), halfSize);
        float dy = sdCapsule(p + float2(0.0, e), halfSize) - sdCapsule(p - float2(0.0, e), halfSize);
        float2 g = float2(dx, dy);
        float len = length(g);
        return len > 0.0001 ? (g / len) : float2(0.0, -1.0);
    }

    float4 sampleSliderScene(float2 pos, float edgeSoftness) {
        float s = max(edgeSoftness, 0.001);
        float dInactive = sdCapsule(pos - inactiveTrackCenter, inactiveTrackHalfSize);
        float inInactive = 1.0 - smoothstep(-s, s, dInactive);
        float3 trackOnlyCol = inactiveTrackColor.rgb;
        float cov = inInactive;

        if (hasActiveTrack > 0.5) {
            float dActive = sdCapsule(pos - activeTrackCenter, activeTrackHalfSize);
            float inActive = 1.0 - smoothstep(-s, s, dActive);
            trackOnlyCol = mix(trackOnlyCol, activeTrackColor.rgb, inActive);
            cov = max(cov, inActive);
        }
        if (surfaceColor.a < 0.5) {
            return float4(trackOnlyCol * cov, cov);
        }
        float3 col = mix(surfaceColor.rgb, trackOnlyCol, cov);
        return float4(col, 1.0);
    }

    half4 main(float2 fragCoord) {
        float aa = 1.15;
        float R = max(lensHalfSize.y, 1.0);
        float lpClamp = clamp(lensProgress, 0.0, 1.0);

        // 1. Base track outside the droplet
        float dInactiveBase = sdCapsule(fragCoord - inactiveTrackCenter, inactiveTrackHalfSize);
        float inactiveAlpha = 1.0 - smoothstep(-aa, aa, dInactiveBase);
        float3 trackRgb = inactiveTrackColor.rgb;
        float trackAlpha = inactiveAlpha;

        if (hasActiveTrack > 0.5) {
            float dActiveBase = sdCapsule(fragCoord - activeTrackCenter, activeTrackHalfSize);
            float activeAlpha = 1.0 - smoothstep(-aa, aa, dActiveBase);
            trackRgb = mix(trackRgb, activeTrackColor.rgb, activeAlpha);
            trackAlpha = max(trackAlpha, activeAlpha);
        }

        float2 lp = fragCoord - lensCenter;
        float dLens = sdCapsule(lp, lensHalfSize);
        float lensAlpha = 1.0 - smoothstep(-aa, aa, dLens);

        float shadowAlpha = (1.0 - smoothstep(0.0, R * 0.28, max(dLens, 0.0)))
            * (isDark > 0.5 ? 0.24 : 0.12) * lpClamp;

        float baseAlpha = clamp(trackAlpha + shadowAlpha * (1.0 - trackAlpha), 0.0, 1.0);
        float3 basePremul = trackRgb * trackAlpha * (1.0 - shadowAlpha);

        if (lensAlpha <= 0.001) {
            return half4(basePremul, baseAlpha);
        }

        // 2. Optical Liquid Glass refraction inside the droplet
        float t = clamp(-dLens / R, 0.0, 1.0); // 0 at outer edge, 1 at center spine
        float2 n = capsuleNormal(lp, lensHalfSize);
        float signedX = (isRtl > 0.5 ? -lp.x : lp.x) / max(lensHalfSize.x, 1.0);

        // Dome mask: strong on curved left/right hemispheres, fades smoothly toward 0 at flat top/bottom center
        float domeMask = smoothstep(0.06, 0.72, abs(n.x));
        float sideShoulder = smoothstep(0.05, 0.45, abs(signedX));

        // Rim refraction profile
        float rimWide = 1.0 - smoothstep(0.0, 0.52, t);
        float rimTight = 1.0 - smoothstep(0.0, 0.24, t);
        float rimFlare = rimWide * rimWide;

        // Center vertical magnification (~1.26x thicker crisp bar in center) +
        // Strong sideways-"Y" dome flaring where the horizontal bar enters the left & right curved domes
        float flareCompress = mix(1.0, 0.12, rimFlare * (0.28 + 0.72 * domeMask) * lpClamp);
        float centerMag = mix(1.0, 0.79, smoothstep(0.20, 0.65, t) * lpClamp);
        float sloshX = -velNorm * R * 0.16 * (1.0 - t) * lpClamp;

        float2 refractedBase = float2(
            fragCoord.x - n.x * (rimFlare * 0.62 * R * lpClamp * refractionScale) + sloshX,
            lensCenter.y + lp.y * mix(1.0, centerMag * flareCompress, refractionScale)
        );

        // Chromatic RGB vertical/radial dispersion along curved dome rims
        float dispAmt = rimTight * R * lpClamp * refractionScale * caScale;
        float2 posR = refractedBase + float2(-n.x * dispAmt * 0.18, -dispAmt * 0.14);
        float2 posG = refractedBase + float2(-n.x * dispAmt * 0.10,  dispAmt * 0.10);
        float2 posB = refractedBase + float2(-n.x * dispAmt * 0.02, -dispAmt * 0.20);

        // Optical softness: crisp sharp bar in center, luminous soft flare along curved dome walls
        float softness = R * mix(0.022, 0.16, rimFlare * (0.45 + 0.55 * domeMask));

        float4 sR = sampleSliderScene(posR, softness);
        float4 sG = sampleSliderScene(posG, softness);
        float4 sB = sampleSliderScene(posB, softness);
        float3 glassRgb = float3(sR.r, sG.g, sB.b);
        float sceneAlpha = max(sR.a, max(sG.a, sB.a));

        // 3. Saturated directional spectral rim caustics (no 360-degree uniform white/gray ring)
        float activeSide = 1.0 - smoothstep(-0.32, 0.06, signedX);
        float inactiveSide = smoothstep(-0.06, 0.32, signedX);
        float topArc = 1.0 - smoothstep(-0.88, -0.10, n.y);
        float bottomArc = smoothstep(0.10, 0.88, n.y);
        float equatorBand = 1.0 - smoothstep(0.0, 0.62, abs(lp.y) / R);

        float activeApexGlow = hasActiveTrack * activeSide * domeMask * rimWide * equatorBand * lpClamp;
        float inactiveApexGlow = inactiveSide * domeMask * rimTight * (0.35 + 0.65 * equatorBand) * lpClamp;
        float3 silverTint = isDark > 0.5 ? float3(0.46, 0.48, 0.52) : float3(0.76, 0.78, 0.82);

        float rimCaustic = (1.0 - smoothstep(0.0, 0.19, t)) * sideShoulder * lpClamp;
        float3 emeraldGlow = float3(0.06, 0.82, 0.38) * topArc * activeSide * hasActiveTrack * rimCaustic * 0.58;
        float3 cobaltGlow  = float3(0.08, 0.44, 1.00) * bottomArc * activeSide * hasActiveTrack * rimCaustic * 0.62;
        float3 amberGlow   = float3(0.92, 0.56, 0.24) * bottomArc * inactiveSide * rimCaustic * (isDark > 0.5 ? 0.34 : 0.22);

        float domeRimSheen = (1.0 - smoothstep(0.0, 0.07, t)) * pow(abs(n.x), 1.65)
            * (isDark > 0.5 ? 0.24 : 0.32) * lpClamp * sheenScale;

        float whiteMix = 1.0 - smoothstep(0.05, 0.58, lpClamp);

        if (surfaceColor.a < 0.5) {
            // Transparent-container crystal glass composite (MorphMenu popups)
            float3 trackPremul = glassRgb;
            float crystalAlpha = (isDark > 0.5 ? 0.09 : 0.14) * lpClamp;
            float3 crystalTint = isDark > 0.5 ? float3(0.86, 0.91, 1.0) : float3(1.0, 1.0, 1.0);
            float3 bodyPremul = trackPremul + crystalTint * crystalAlpha * (1.0 - sceneAlpha);
            float bodyAlpha = clamp(sceneAlpha + crystalAlpha * (1.0 - sceneAlpha), 0.0, 1.0);

            float3 lightAdd = emeraldGlow + cobaltGlow + amberGlow
                + float3(0.08, 0.62, 1.00) * (activeApexGlow * 0.42)
                + silverTint * (inactiveApexGlow * 0.40)
                + float3(0.90, 0.94, 1.0) * domeRimSheen;
            float lightAlpha = clamp(max(lightAdd.r, max(lightAdd.g, lightAdd.b)), 0.0, 1.0);
            float3 glassPremul = clamp(bodyPremul + lightAdd, 0.0, 1.0);
            float glassFillAlpha = clamp(max(bodyAlpha, lightAlpha), 0.0, 1.0);
            float finalLensAlpha = mix(glassFillAlpha, 1.0, whiteMix);
            float3 lensPremul = mix(glassPremul, float3(1.0, 1.0, 1.0), whiteMix);

            float effectiveLensAlpha = lensAlpha * finalLensAlpha;
            float outAlpha = effectiveLensAlpha + baseAlpha * (1.0 - effectiveLensAlpha);
            float3 outPremul = lensPremul * lensAlpha + basePremul * (1.0 - effectiveLensAlpha);
            return half4(outPremul, outAlpha);
        }

        // Opaque Settings card path (100% preserved)
        glassRgb = mix(glassRgb, float3(0.08, 0.62, 1.00), activeApexGlow * 0.42);
        glassRgb = mix(glassRgb, silverTint, inactiveApexGlow * 0.40);
        glassRgb = clamp(glassRgb + emeraldGlow + cobaltGlow + amberGlow, 0.0, 1.0);
        glassRgb = clamp(glassRgb + float3(0.90, 0.94, 1.0) * domeRimSheen, 0.0, 1.0);

        float subtleDepth = (1.0 - smoothstep(0.05, 0.28, t)) * (1.0 - smoothstep(0.0, 0.06, t))
            * (isDark > 0.5 ? 0.08 : 0.04) * lpClamp;
        glassRgb *= (1.0 - subtleDepth);

        float3 lensRgb = mix(glassRgb, float3(1.0, 1.0, 1.0), whiteMix);
        float outAlpha = lensAlpha + baseAlpha * (1.0 - lensAlpha);
        float3 outPremul = lensRgb * lensAlpha + basePremul * (1.0 - lensAlpha);
        return half4(outPremul, outAlpha);
    }
"""

private fun lerpSliderFloat(a: Float, b: Float, t: Float): Float = a + (b - a) * t

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun updateSliderShaderUniforms(
    shader: RuntimeShader,
    inactiveCenterX: Float,
    inactiveCenterY: Float,
    inactiveHalfW: Float,
    inactiveHalfH: Float,
    activeCenterX: Float,
    activeCenterY: Float,
    activeHalfW: Float,
    activeHalfH: Float,
    hasActiveTrack: Boolean,
    lensCenterX: Float,
    lensCenterY: Float,
    lensHalfW: Float,
    lensHalfH: Float,
    activeTrackColor: Color,
    inactiveTrackColor: Color,
    surfaceColor: Color,
    lensProgress: Float,
    velNorm: Float,
    isDark: Boolean,
    isRtl: Boolean,
    refractionScale: Float = 1f,
    caScale: Float = 1f,
    sheenScale: Float = 1f
) {
    shader.setFloatUniform("inactiveTrackCenter", inactiveCenterX, inactiveCenterY)
    shader.setFloatUniform("inactiveTrackHalfSize", inactiveHalfW.coerceAtLeast(1f), inactiveHalfH.coerceAtLeast(1f))
    shader.setFloatUniform("activeTrackCenter", activeCenterX, activeCenterY)
    shader.setFloatUniform("activeTrackHalfSize", activeHalfW.coerceAtLeast(0.5f), activeHalfH.coerceAtLeast(1f))
    shader.setFloatUniform("hasActiveTrack", if (hasActiveTrack) 1f else 0f)
    shader.setFloatUniform("lensCenter", lensCenterX, lensCenterY)
    shader.setFloatUniform("lensHalfSize", lensHalfW.coerceAtLeast(1f), lensHalfH.coerceAtLeast(1f))
    shader.setFloatUniform("activeTrackColor", activeTrackColor.red, activeTrackColor.green, activeTrackColor.blue, 1f)
    shader.setFloatUniform("inactiveTrackColor", inactiveTrackColor.red, inactiveTrackColor.green, inactiveTrackColor.blue, 1f)
    shader.setFloatUniform("surfaceColor", surfaceColor.red, surfaceColor.green, surfaceColor.blue, surfaceColor.alpha)
    shader.setFloatUniform("lensProgress", lensProgress.coerceIn(0f, 1.08f))
    shader.setFloatUniform("velNorm", velNorm.coerceIn(-1f, 1f))
    shader.setFloatUniform("isDark", if (isDark) 1f else 0f)
    shader.setFloatUniform("isRtl", if (isRtl) 1f else 0f)
    shader.setFloatUniform("refractionScale", refractionScale)
    shader.setFloatUniform("caScale", caScale)
    shader.setFloatUniform("sheenScale", sheenScale)
}

/**
 * Shared iOS 26/27 optical Liquid Glass slider (`40.dp` resting height, `6.dp` track,
 * `38.dp x 24.dp` resting white pill) with a 120Hz `withFrameNanos` jelly physics engine:
 * - Zero idle CPU/GPU overhead when settled and unpressed (`lensProgress <= 0.001f`).
 * - `Liquid Glass` (API 33+, Battery Saver OFF): inertial position spring, underdamped
 *   jelly squash/stretch/wobble, elastic edge rubber-band, fluid `velNorm` slosh, and
 *   borderless optical AGSL [ShaderBrush] droplet.
 * - `Frosted` (Battery Saver OFF): modest `~1.16x` milky frosted translucent pill.
 * - `Solid` / Battery Saver: crisp opaque white pill with 1:1 tracking and `1.06x` press scale.
 */
@Composable
fun IosLiquidGlassSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    defaultValue: Float? = null,
    onValueChangeFinished: (() -> Unit)? = null,
    surfaceColor: Color = Color.Unspecified,
    activeTrackColor: Color = Color.Unspecified,
    transparentContainer: Boolean = LocalInsideMorphMenu.current
) {
    val glassConfig = LocalLiquidGlassConfig.current
    val isDark = LocalAppColors.current.isDark
    val density = LocalDensity.current
    val densityScale = density.density
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    val sliderMode = when {
        glassConfig.isBatterySaverOverrideActive -> SliderRenderMode.SOLID
        glassConfig.controlsStyle == GlassSurfaceStyle.SOLID -> SliderRenderMode.SOLID
        glassConfig.controlsStyle == GlassSurfaceStyle.FROSTED -> SliderRenderMode.FROSTED
        else -> SliderRenderMode.LIQUID_GLASS
    }

    val resolvedSurfaceColor = when {
        surfaceColor != Color.Unspecified -> surfaceColor
        transparentContainer -> Color.Transparent
        isDark -> Color(0xFF1C1C1E)
        else -> Color.White
    }
    val resolvedActiveColor = if (activeTrackColor == Color.Unspecified) {
        if (isDark) IosSliderBlueDark else IosSliderBlueLight
    } else {
        activeTrackColor
    }
    val resolvedInactiveColor = if (isDark) IosSliderUnfilledDark else IosSliderUnfilledLight

    val start = valueRange.start
    val end = valueRange.endInclusive
    val span = (end - start).let { if (it > 0f) it else 1f }
    val clampedValue = value.coerceIn(minOf(start, end), maxOf(start, end))
    val normalized = ((clampedValue - start) / span).coerceIn(0f, 1f)
    val defaultNorm = defaultValue?.let { ((it - start) / span).coerceIn(0f, 1f) }

    // 120Hz coupled spring-damper physics states (read strictly in Canvas draw phase).
    val visualFractionState = remember { mutableFloatStateOf(normalized) }
    val lensProgressState = remember { mutableFloatStateOf(0f) }
    val jellyDeformState = remember { mutableFloatStateOf(0f) }
    val rubberDpState = remember { mutableFloatStateOf(0f) }
    val velNormState = remember { mutableFloatStateOf(0f) }

    // Internal simulation targets and velocities (non-snapshot refs for zero-alloc stepping).
    val targetFractionRef = remember { mutableFloatStateOf(normalized) }
    val pendingCommitNormRef = remember { mutableFloatStateOf(Float.NaN) }
    val edgeOverdragDpRef = remember { mutableFloatStateOf(0f) }
    val smoothedVxRef = remember { mutableFloatStateOf(0f) }
    val jellyVelRef = remember { mutableFloatStateOf(0f) }
    val lensVelRef = remember { mutableFloatStateOf(0f) }
    val rubberVelRef = remember { mutableFloatStateOf(0f) }

    val widthPxState = remember { mutableFloatStateOf(0f) }
    var isPressed by remember { mutableStateOf(false) }
    var isDragging by remember { mutableStateOf(false) }
    var tapPulseActive by remember { mutableStateOf(false) }
    var tapPulseJob by remember { mutableStateOf<Job?>(null) }
    var physicsWakeNonce by remember { mutableIntStateOf(0) }
    var lastHapticNorm by remember { mutableFloatStateOf(normalized) }

    val currentStart by rememberUpdatedState(start)
    val currentSpan by rememberUpdatedState(span)
    val defaultNormState = rememberUpdatedState(defaultNorm)
    val enabledState = rememberUpdatedState(enabled)
    val isDarkState = rememberUpdatedState(isDark)
    val isRtlState = rememberUpdatedState(isRtl)
    val sliderModeState = rememberUpdatedState(sliderMode)
    val synced = resolveRoleSurfaceTuning(
        glassConfig = glassConfig,
        sectionStyle = glassConfig.controlsStyle,
        role = GlassSurfaceRole.CONTROL_SWITCH,
        isDark = isDark
    )
    val syncedState = rememberUpdatedState(synced)
    val surfaceColorState = rememberUpdatedState(resolvedSurfaceColor)
    val activeColorState = rememberUpdatedState(resolvedActiveColor)
    val inactiveColorState = rememberUpdatedState(resolvedInactiveColor)
    val isPressedState = rememberUpdatedState(isPressed)
    val isDraggingState = rememberUpdatedState(isDragging)
    val tapPulseState = rememberUpdatedState(tapPulseActive)
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val currentOnFinished by rememberUpdatedState(onValueChangeFinished)

    val needsLiquidShader = sliderMode == SliderRenderMode.LIQUID_GLASS
    val agslShader = remember(needsLiquidShader) {
        if (needsLiquidShader && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { RuntimeShader(LIQUID_GLASS_SLIDER_AGSL) }.getOrNull()
        } else {
            null
        }
    }
    val agslBrush = remember(agslShader) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && agslShader != null) {
            ShaderBrush(agslShader)
        } else {
            null
        }
    }

    val containerHPx = with(density) { SLIDER_CONTAINER_HEIGHT.toPx() }
    val trackHPx = with(density) { SLIDER_TRACK_HEIGHT.toPx() }
    val restWPx = with(density) { SLIDER_THUMB_REST_W.toPx() }
    val restHPx = with(density) { SLIDER_THUMB_REST_H.toPx() }
    val liquidWPx = with(density) { SLIDER_LIQUID_W.toPx() }
    val liquidHPx = with(density) { SLIDER_LIQUID_H.toPx() }
    val frostedWPx = with(density) { SLIDER_FROSTED_W.toPx() }
    val frostedHPx = with(density) { SLIDER_FROSTED_H.toPx() }
    val padVPx = with(density) { SLIDER_PAD_V.toPx() }
    val padHPx = with(density) { SLIDER_PAD_H.toPx() }
    val thumbHalfPx = restWPx * 0.5f

    // Sync external value changes only when idle and not waiting on a just-committed drag value.
    LaunchedEffect(normalized) {
        if (isDraggingState.value) return@LaunchedEffect
        val pending = pendingCommitNormRef.floatValue
        if (!pending.isNaN()) {
            if (abs(normalized - pending) <= 0.004f) {
                pendingCommitNormRef.floatValue = Float.NaN
            } else {
                // External reset or programmatic change: accept it and clear pending commit.
                pendingCommitNormRef.floatValue = Float.NaN
            }
        }
        targetFractionRef.floatValue = normalized
        if (abs(visualFractionState.floatValue - normalized) > 0.0005f) {
            physicsWakeNonce += 1
        } else {
            visualFractionState.floatValue = normalized
        }
    }

    // 120Hz physics frame loop: runs ONLY while active or settling, exits to 0% CPU at rest.
    // Horizontal position tracks 1:1 during drag and decays monotonically on tap/external updates;
    // jelly physics is strictly isolated to visual droplet deformation (zero position overshoot).
    LaunchedEffect(isPressed, isDragging, tapPulseActive, physicsWakeNonce, enabled) {
        val activeInput = (isPressedState.value || isDraggingState.value || tapPulseState.value) && enabledState.value
        val needsStart = activeInput ||
            abs(visualFractionState.floatValue - targetFractionRef.floatValue) > 0.0004f ||
            lensProgressState.floatValue > 0.001f ||
            abs(jellyDeformState.floatValue) > 0.001f ||
            abs(rubberDpState.floatValue) > 0.01f
        if (!needsStart) return@LaunchedEffect

        val jellyK = 340f
        val jellyC = 2f * 0.40f * sqrt(jellyK) // Underdamped for organic liquid wobble
        val lensPressK = 460f
        val lensPressC = 2f * 0.50f * sqrt(lensPressK) // Bouncy liquid pop on press-in
        val lensReleaseK = 520f
        val lensReleaseC = 2f * 0.68f * sqrt(lensReleaseK)
        val rubberK = 540f
        val rubberC = 2f * 0.65f * sqrt(rubberK)

        var prevNanos = 0L
        var prevFramePos = visualFractionState.floatValue.let { if (it.isFinite()) it.coerceIn(0f, 1f) else 0f }
        while (isActive) {
            val frameNanos = withFrameNanos { it }
            // Strictly clamp dt to 16ms max so frame drops on heavy preview screens never destabilize springs.
            val dt = if (prevNanos == 0L) {
                0.008f
            } else {
                ((frameNanos - prevNanos) / 1_000_000_000f).coerceIn(0.001f, 0.016f)
            }
            prevNanos = frameNanos

            val pressedNow = (isPressedState.value || isDraggingState.value || tapPulseState.value) && enabledState.value
            val draggingNow = isDraggingState.value && enabledState.value
            val targetFrac = targetFractionRef.floatValue.let { if (it.isFinite()) it.coerceIn(0f, 1f) else 0f }
            val usableW = (widthPxState.floatValue - restWPx).coerceAtLeast(1f)
            val rtlSign = if (isRtlState.value) -1f else 1f

            // 1. Horizontal position: 1:1 instantaneous during drag; unconditionally stable
            // monotonic exponential settle on tap/reset (zero overshoot, zero oscillation).
            val pos = if (draggingNow) {
                targetFrac
            } else {
                val followAlpha = 1f - exp(-dt * 26f)
                val next = prevFramePos + (targetFrac - prevFramePos) * followAlpha
                if (abs(targetFrac - next) < 0.0004f) targetFrac else next.coerceIn(0f, 1f)
            }
            visualFractionState.floatValue = pos

            // Smooth horizontal pixel velocity for jelly deformation & fluid slosh only.
            val rawVxPxPerSec = (((pos - prevFramePos) / dt) * usableW * rtlSign)
                .let { if (it.isFinite()) it.coerceIn(-4000f, 4000f) else 0f }
            prevFramePos = pos
            val lpAlpha = 1f - exp(-dt * 24f)
            val smoothedVx = (smoothedVxRef.floatValue + (rawVxPxPerSec - smoothedVxRef.floatValue) * lpAlpha)
                .let { if (it.isFinite()) it.coerceIn(-4000f, 4000f) else 0f }
            smoothedVxRef.floatValue = smoothedVx
            velNormState.floatValue = (smoothedVx / (densityScale * 1400f)).coerceIn(-1f, 1f)

            // 2. Elastic edge rubber-band pull
            val overdragDp = if (draggingNow) edgeOverdragDpRef.floatValue.let { if (it.isFinite()) it else 0f } else 0f
            val targetRubberDp = if (draggingNow && abs(overdragDp) > 0.01f) {
                val sign = if (overdragDp >= 0f) 1f else -1f
                sign * 7.5f * (1f - exp(-abs(overdragDp) / 36f))
            } else {
                0f
            }
            var rubberDp = rubberDpState.floatValue.let { if (it.isFinite()) it else 0f }
            var rubberVel = rubberVelRef.floatValue.let { if (it.isFinite()) it else 0f }
            if (draggingNow && abs(overdragDp) > 0.01f) {
                rubberDp = targetRubberDp
                rubberVel = 0f
            } else {
                val rubAccel = (targetRubberDp - rubberDp) * rubberK - rubberVel * rubberC
                rubberVel = (rubberVel + rubAccel * dt).coerceIn(-240f, 240f)
                rubberDp = (rubberDp + rubberVel * dt).coerceIn(-10f, 10f)
            }
            rubberDpState.floatValue = rubberDp
            rubberVelRef.floatValue = rubberVel

            // 3. Underdamped jelly squash-and-stretch + wobble spring (visual deformation only)
            val rawSpeedDpPerSec = (abs(smoothedVx) / densityScale).coerceAtMost(2800f)
            val speedStretch = (1f - exp(-rawSpeedDpPerSec / 520f)) * 0.30f
            val edgeStretch = (abs(rubberDp) / 7.5f) * 0.14f
            val targetStretch = if (sliderModeState.value == SliderRenderMode.LIQUID_GLASS) {
                (speedStretch + edgeStretch).coerceIn(0f, 0.38f)
            } else {
                0f
            }
            var jelly = jellyDeformState.floatValue.let { if (it.isFinite()) it else 0f }
            var jellyVel = jellyVelRef.floatValue.let { if (it.isFinite()) it else 0f }
            val jellyAccel = (targetStretch - jelly) * jellyK - jellyVel * jellyC
            jellyVel = (jellyVel + jellyAccel * dt).coerceIn(-12f, 12f)
            jelly = (jelly + jellyVel * dt).coerceIn(-0.18f, 0.38f)
            jellyDeformState.floatValue = jelly
            jellyVelRef.floatValue = jellyVel

            // 4. Bouncy liquid pop on press-in / smooth settle on release
            val targetLens = if (pressedNow) 1f else 0f
            var lens = lensProgressState.floatValue.let { if (it.isFinite()) it else 0f }
            var lensVel = lensVelRef.floatValue.let { if (it.isFinite()) it else 0f }
            val lK = if (pressedNow) lensPressK else lensReleaseK
            val lC = if (pressedNow) lensPressC else lensReleaseC
            val lensAccel = (targetLens - lens) * lK - lensVel * lC
            lensVel = (lensVel + lensAccel * dt).coerceIn(-18f, 18f)
            lens = (lens + lensVel * dt).coerceIn(0f, 1.08f)
            lensProgressState.floatValue = lens
            lensVelRef.floatValue = lensVel

            // Exit cleanly to 0% idle CPU/GPU once fully settled.
            if (!pressedNow &&
                abs(pos - targetFrac) < 0.0004f &&
                abs(smoothedVx) < 4f &&
                abs(jelly) < 0.001f &&
                abs(jellyVel) < 0.005f &&
                lens < 0.001f &&
                abs(lensVel) < 0.005f &&
                abs(rubberDp) < 0.01f &&
                abs(rubberVel) < 0.05f
            ) {
                visualFractionState.floatValue = targetFrac
                smoothedVxRef.floatValue = 0f
                velNormState.floatValue = 0f
                jellyDeformState.floatValue = 0f
                jellyVelRef.floatValue = 0f
                lensProgressState.floatValue = 0f
                lensVelRef.floatValue = 0f
                rubberDpState.floatValue = 0f
                rubberVelRef.floatValue = 0f
                break
            }
        }
    }

    fun maybeTriggerHaptic(prevNorm: Float, nextNorm: Float) {
        val hitStart = prevNorm > 0.002f && nextNorm <= 0.002f
        val hitEnd = prevNorm < 0.998f && nextNorm >= 0.998f
        val def = defaultNormState.value
        val crossedDefault = def != null && (
            (prevNorm < def && nextNorm >= def) ||
                (prevNorm > def && nextNorm <= def)
            )
        if (hitStart || hitEnd || crossedDefault) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    fun rawNormForPointerX(xPx: Float): Float {
        val currentWidth = widthPxState.floatValue
        if (currentWidth <= restWPx) return 0f
        val usable = (currentWidth - restWPx).coerceAtLeast(1f)
        val raw = (xPx - thumbHalfPx) / usable
        return if (isRtlState.value) 1f - raw else raw
    }

    fun emitNorm(nextNorm: Float, snapVisual: Boolean = false) {
        val clamped = nextNorm.coerceIn(0f, 1f)
        targetFractionRef.floatValue = clamped
        if (snapVisual) {
            visualFractionState.floatValue = clamped
        }
        maybeTriggerHaptic(lastHapticNorm, clamped)
        lastHapticNorm = clamped
        currentOnValueChange(currentStart + clamped * currentSpan)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(SLIDER_CONTAINER_HEIGHT)
            .graphicsLayer { clip = false }
            .onSizeChanged { size ->
                if (size.width > 0) widthPxState.floatValue = size.width.toFloat()
            }
            .pointerInput(enabled, isRtl) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    // Yield vertical swipes cleanly to parent Settings scroll containers.
                    val down = awaitFirstDown(requireUnconsumed = true)
                    isPressed = true
                    edgeOverdragDpRef.floatValue = 0f
                    val downPos = down.position
                    var lastPos = downPos
                    var hasDragged = false
                    var cancelled = false
                    var releasedCleanly = false
                    lastHapticNorm = targetFractionRef.floatValue
                    val dragSlop = viewConfiguration.touchSlop * 0.4f

                    try {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Main)
                            val change = event.changes.firstOrNull { it.id == down.id }
                                ?: event.changes.firstOrNull()
                            if (change == null || !change.pressed) {
                                if (change != null) {
                                    lastPos = change.position
                                    releasedCleanly = true
                                }
                                break
                            }
                            if (change.isConsumed) {
                                cancelled = true
                                break
                            }

                            lastPos = change.position
                            val totalDx = lastPos.x - downPos.x
                            val totalDy = lastPos.y - downPos.y

                            if (!hasDragged) {
                                if (abs(totalDy) > viewConfiguration.touchSlop &&
                                    abs(totalDy) > abs(totalDx) * 1.15f
                                ) {
                                    cancelled = true
                                    break
                                }
                                if (abs(totalDx) > dragSlop) {
                                    hasDragged = true
                                    isDragging = true
                                }
                            }

                            if (hasDragged) {
                                change.consume()
                                // Authoritative direct pointer-X mapping (RTL-aware, zero delta drift).
                                val dragRawNorm = rawNormForPointerX(lastPos.x)
                                val usable = (widthPxState.floatValue - restWPx).coerceAtLeast(1f)
                                val overPx = when {
                                    dragRawNorm < 0f -> dragRawNorm * usable
                                    dragRawNorm > 1f -> (dragRawNorm - 1f) * usable
                                    else -> 0f
                                }
                                edgeOverdragDpRef.floatValue = overPx / densityScale
                                emitNorm(dragRawNorm, snapVisual = true)
                            }
                        }
                    } finally {
                        if (hasDragged) {
                            pendingCommitNormRef.floatValue = targetFractionRef.floatValue
                        }
                        isDragging = false
                        isPressed = false
                        edgeOverdragDpRef.floatValue = 0f
                    }

                    if (!cancelled && releasedCleanly && enabledState.value) {
                        if (!hasDragged) {
                            val tappedNorm = rawNormForPointerX(lastPos.x).coerceIn(0f, 1f)
                            if (sliderModeState.value != SliderRenderMode.SOLID) {
                                tapPulseJob?.cancel()
                                tapPulseActive = true
                                tapPulseJob = scope.launch {
                                    delay(300L)
                                    tapPulseActive = false
                                }
                            }
                            emitNorm(tappedNorm)
                            physicsWakeNonce += 1
                        }
                        currentOnFinished?.invoke()
                    } else if (hasDragged) {
                        currentOnFinished?.invoke()
                    }
                }
            },
        contentAlignment = Alignment.CenterStart
    ) {
        // Unclipped padded Canvas (+40dp horizontal, +26dp vertical) reporting only resting slider size.
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(SLIDER_CONTAINER_HEIGHT)
                .layout { measurable, constraints ->
                    val w = constraints.maxWidth.coerceAtLeast(1)
                    val h = containerHPx.roundToInt().coerceAtLeast(1)
                    val padH = padHPx.roundToInt()
                    val padV = padVPx.roundToInt()
                    val placeable = measurable.measure(
                        Constraints.fixed(w + padH * 2, h + padV * 2)
                    )
                    layout(w, h) {
                        placeable.place(-padH, -padV)
                    }
                }
                .graphicsLayer {
                    clip = false
                    alpha = if (enabledState.value) 1f else 0.48f
                }
        ) {
            val sliderW = (size.width - padHPx * 2f).coerceAtLeast(1f)
            val usableW = (sliderW - restWPx).coerceAtLeast(1f)
            val trackCenterY = size.height * 0.5f
            val trackStartX = padHPx
            val trackEndX = padHPx + sliderW
            val trackHalfH = trackHPx * 0.5f

            val dark = isDarkState.value
            val rtl = isRtlState.value
            val mode = sliderModeState.value
            val lp = lensProgressState.floatValue
            val lpClamped = lp.coerceIn(0f, 1f)
            val liveNorm = visualFractionState.floatValue.coerceIn(0f, 1f)
            val visualNorm = if (rtl) 1f - liveNorm else liveNorm
            val rubberOffsetPx = (rubberDpState.floatValue * 0.55f) * densityScale * (if (rtl) -1f else 1f)

            val thumbCenterX = trackStartX + thumbHalfPx + usableW * visualNorm + rubberOffsetPx
            val activeColor = activeColorState.value
            val inactiveColor = inactiveColorState.value
            val cardSurface = surfaceColorState.value

            val activeWidth = if (rtl) {
                (trackEndX - thumbCenterX).coerceIn(0f, sliderW)
            } else {
                (thumbCenterX - trackStartX).coerceIn(0f, sliderW)
            }
            val hasActive = activeWidth > 1f
            val activeCenterX = if (rtl) {
                trackEndX - activeWidth * 0.5f
            } else {
                trackStartX + activeWidth * 0.5f
            }

            // 1. Liquid Glass active press/drag (API 33+): 120Hz jelly physics + borderless AGSL ShaderBrush.
            if (mode == SliderRenderMode.LIQUID_GLASS &&
                lp > 0.001f &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                agslShader != null &&
                agslBrush != null
            ) {
                val jelly = jellyDeformState.floatValue
                val scaleX = (1f + jelly).coerceIn(0.86f, 1.34f)
                val scaleY = (1f - jelly * 0.65f).coerceIn(0.78f, 1.14f)
                val popFactor = lp.coerceIn(0f, 1.08f)

                val lensW = lerpSliderFloat(restWPx, liquidWPx * scaleX, popFactor)
                val lensH = lerpSliderFloat(restHPx, liquidHPx * scaleY, popFactor)

                updateSliderShaderUniforms(
                    shader = agslShader,
                    inactiveCenterX = trackStartX + sliderW * 0.5f,
                    inactiveCenterY = trackCenterY,
                    inactiveHalfW = sliderW * 0.5f,
                    inactiveHalfH = trackHalfH,
                    activeCenterX = activeCenterX,
                    activeCenterY = trackCenterY,
                    activeHalfW = activeWidth * 0.5f,
                    activeHalfH = trackHalfH,
                    hasActiveTrack = hasActive,
                    lensCenterX = thumbCenterX,
                    lensCenterY = trackCenterY,
                    lensHalfW = lensW * 0.5f,
                    lensHalfH = lensH * 0.5f,
                    activeTrackColor = activeColor,
                    inactiveTrackColor = inactiveColor,
                    surfaceColor = cardSurface,
                    lensProgress = lp,
                    velNorm = velNormState.floatValue,
                    isDark = dark,
                    isRtl = rtl,
                    refractionScale = syncedState.value?.agslRefractionScale ?: 1f,
                    caScale = syncedState.value?.agslCaScale ?: 1f,
                    sheenScale = syncedState.value?.agslSheenScale ?: 1f
                )
                drawRect(brush = agslBrush)
                return@Canvas
            }

            // Base track drawing for resting state, Frosted, Solid, and API < 33 fallback.
            drawSliderBaseTrack(
                trackStartX = trackStartX,
                trackCenterY = trackCenterY,
                sliderW = sliderW,
                trackHPx = trackHPx,
                activeCenterX = activeCenterX,
                activeWidth = activeWidth,
                hasActive = hasActive,
                activeColor = activeColor,
                inactiveColor = inactiveColor,
                defaultNorm = defaultNormState.value,
                usableW = usableW,
                thumbHalfPx = thumbHalfPx,
                isDark = dark,
                isRtl = rtl
            )

            // 2. Resting state (lp <= 0.001f): zero shader cost, crisp opaque white pill.
            if (lp <= 0.001f) {
                drawSliderOpaqueThumb(
                    centerX = thumbCenterX,
                    centerY = trackCenterY,
                    width = restWPx,
                    height = restHPx
                )
                return@Canvas
            }

            when (mode) {
                SliderRenderMode.SOLID -> {
                    val scale = lerpSliderFloat(1f, 1.06f, lpClamped)
                    drawSliderOpaqueThumb(
                        centerX = thumbCenterX,
                        centerY = trackCenterY,
                        width = restWPx * scale,
                        height = restHPx * scale
                    )
                }

                SliderRenderMode.FROSTED -> {
                    val w = lerpSliderFloat(restWPx, frostedWPx, lpClamped)
                    val h = lerpSliderFloat(restHPx, frostedHPx, lpClamped)
                    drawSliderFrostedThumb(
                        centerX = thumbCenterX,
                        centerY = trackCenterY,
                        width = w,
                        height = h,
                        lensProgress = lpClamped,
                        isDark = dark
                    )
                }

                SliderRenderMode.LIQUID_GLASS -> {
                    // API 26-32 lightweight translucent bevelled glass capsule fallback.
                    val jelly = jellyDeformState.floatValue
                    val scaleX = (1f + jelly).coerceIn(0.86f, 1.34f)
                    val scaleY = (1f - jelly * 0.65f).coerceIn(0.78f, 1.14f)
                    val w = lerpSliderFloat(restWPx, liquidWPx * scaleX, lpClamped)
                    val h = lerpSliderFloat(restHPx, liquidHPx * scaleY, lpClamped)
                    drawSliderApi26FallbackThumb(
                        centerX = thumbCenterX,
                        centerY = trackCenterY,
                        width = w,
                        height = h,
                        lensProgress = lpClamped,
                        isDark = dark
                    )
                }
            }
        }
    }
}

private fun DrawScope.drawSliderBaseTrack(
    trackStartX: Float,
    trackCenterY: Float,
    sliderW: Float,
    trackHPx: Float,
    activeCenterX: Float,
    activeWidth: Float,
    hasActive: Boolean,
    activeColor: Color,
    inactiveColor: Color,
    defaultNorm: Float?,
    usableW: Float,
    thumbHalfPx: Float,
    isDark: Boolean,
    isRtl: Boolean
) {
    val top = trackCenterY - trackHPx * 0.5f
    val corner = CornerRadius(trackHPx * 0.5f, trackHPx * 0.5f)
    drawRoundRect(
        color = inactiveColor,
        topLeft = Offset(trackStartX, top),
        size = Size(sliderW, trackHPx),
        cornerRadius = corner
    )
    if (defaultNorm != null) {
        val detentW = 2.dp.toPx()
        val visualDef = if (isRtl) 1f - defaultNorm else defaultNorm
        val detentX = (trackStartX + thumbHalfPx + usableW * visualDef - detentW * 0.5f)
            .coerceIn(trackStartX, trackStartX + sliderW - detentW)
        drawRect(
            color = if (isDark) Color.White.copy(alpha = 0.22f) else Color.Black.copy(alpha = 0.16f),
            topLeft = Offset(detentX, top),
            size = Size(detentW, trackHPx)
        )
    }
    if (hasActive) {
        val activeLeft = activeCenterX - activeWidth * 0.5f
        drawRoundRect(
            color = activeColor,
            topLeft = Offset(activeLeft, top),
            size = Size(activeWidth, trackHPx),
            cornerRadius = corner
        )
    }
}

private fun DrawScope.drawSliderOpaqueThumb(
    centerX: Float,
    centerY: Float,
    width: Float,
    height: Float
) {
    val left = centerX - width * 0.5f
    val top = centerY - height * 0.5f
    val r = minOf(width, height) * 0.5f
    val corner = CornerRadius(r, r)

    drawRoundRect(
        color = Color.Black.copy(alpha = 0.16f),
        topLeft = Offset(left, top + 1.6.dp.toPx()),
        size = Size(width, height),
        cornerRadius = corner
    )
    drawRoundRect(
        color = Color.White,
        topLeft = Offset(left, top),
        size = Size(width, height),
        cornerRadius = corner
    )
}

private fun DrawScope.drawSliderFrostedThumb(
    centerX: Float,
    centerY: Float,
    width: Float,
    height: Float,
    lensProgress: Float,
    isDark: Boolean
) {
    val left = centerX - width * 0.5f
    val top = centerY - height * 0.5f
    val r = minOf(width, height) * 0.5f
    val corner = CornerRadius(r, r)

    drawRoundRect(
        color = Color.Black.copy(alpha = 0.14f),
        topLeft = Offset(left, top + 1.8.dp.toPx()),
        size = Size(width, height),
        cornerRadius = corner
    )
    val fillAlpha = lerpSliderFloat(1f, if (isDark) 0.42f else 0.58f, lensProgress)
    drawRoundRect(
        color = Color.White.copy(alpha = fillAlpha),
        topLeft = Offset(left, top),
        size = Size(width, height),
        cornerRadius = corner
    )
    drawRoundRect(
        brush = Brush.radialGradient(
            colors = listOf(Color.White.copy(alpha = 0.22f * lensProgress), Color.Transparent),
            center = Offset(centerX, centerY - height * 0.18f),
            radius = maxOf(width, height) * 0.6f
        ),
        topLeft = Offset(left, top),
        size = Size(width, height),
        cornerRadius = corner
    )
    val strokePx = 1.dp.toPx()
    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.78f * lensProgress),
                Color.White.copy(alpha = 0.26f * lensProgress)
            ),
            startY = top,
            endY = top + height
        ),
        topLeft = Offset(left + strokePx * 0.5f, top + strokePx * 0.5f),
        size = Size((width - strokePx).coerceAtLeast(1f), (height - strokePx).coerceAtLeast(1f)),
        cornerRadius = CornerRadius((r - strokePx * 0.5f).coerceAtLeast(0f), (r - strokePx * 0.5f).coerceAtLeast(0f)),
        style = Stroke(width = strokePx)
    )
}

private fun DrawScope.drawSliderApi26FallbackThumb(
    centerX: Float,
    centerY: Float,
    width: Float,
    height: Float,
    lensProgress: Float,
    isDark: Boolean
) {
    val left = centerX - width * 0.5f
    val top = centerY - height * 0.5f
    val r = minOf(width, height) * 0.5f
    val corner = CornerRadius(r, r)
    val whiteAlpha = (1f - ((lensProgress - 0.05f) / 0.53f).coerceIn(0f, 1f))

    drawRoundRect(
        color = Color.Black.copy(alpha = 0.20f * lensProgress),
        topLeft = Offset(left, top + 2.2.dp.toPx()),
        size = Size(width, height),
        cornerRadius = corner
    )
    drawRoundRect(
        brush = Brush.radialGradient(
            colorStops = arrayOf(
                0.00f to Color.White.copy(alpha = 0.06f * lensProgress),
                0.70f to Color.White.copy(alpha = 0.10f * lensProgress),
                0.92f to Color.Black.copy(alpha = (if (isDark) 0.16f else 0.08f) * lensProgress),
                1.00f to Color.White.copy(alpha = 0.36f * lensProgress)
            ),
            center = Offset(centerX, centerY),
            radius = maxOf(width, height) * 0.54f
        ),
        topLeft = Offset(left, top),
        size = Size(width, height),
        cornerRadius = corner
    )
    if (whiteAlpha > 0.005f) {
        drawRoundRect(
            color = Color.White.copy(alpha = whiteAlpha),
            topLeft = Offset(left, top),
            size = Size(width, height),
            cornerRadius = corner
        )
    }
    val strokePx = 1.15.dp.toPx()
    drawRoundRect(
        brush = Brush.linearGradient(
            colorStops = arrayOf(
                0.00f to Color.White.copy(alpha = 0.80f * lensProgress),
                0.35f to Color.White.copy(alpha = 0.16f * lensProgress),
                0.70f to Color.White.copy(alpha = 0.14f * lensProgress),
                1.00f to Color.White.copy(alpha = 0.52f * lensProgress)
            ),
            start = Offset(left, top),
            end = Offset(left + width, top + height)
        ),
        topLeft = Offset(left + strokePx * 0.5f, top + strokePx * 0.5f),
        size = Size((width - strokePx).coerceAtLeast(1f), (height - strokePx).coerceAtLeast(1f)),
        cornerRadius = CornerRadius((r - strokePx * 0.5f).coerceAtLeast(0f), (r - strokePx * 0.5f).coerceAtLeast(0f)),
        style = Stroke(width = strokePx)
    )
}
