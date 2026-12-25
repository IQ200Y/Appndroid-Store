package com.ios27.appstore.ui.components

import android.graphics.RuntimeShader
import android.os.Build
import android.os.SystemClock
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.ios27.appstore.data.settings.GlassSurfaceStyle
import com.ios27.appstore.ui.theme.LocalAppColors
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.tanh

internal const val SWITCH_WIDTH_DP = 58f
internal const val SWITCH_HEIGHT_DP = 28f
internal const val SWITCH_TRACK_HEIGHT_DP = 25f
internal const val SWITCH_INSET_DP = 2f
internal const val SWITCH_THUMB_REST_WIDTH_DP = 34f
internal const val SWITCH_THUMB_REST_HEIGHT_DP = 21f
internal const val SWITCH_THUMB_EXPANDED_WIDTH_DP = 44f
internal const val SWITCH_THUMB_EXPANDED_HEIGHT_DP = 36f

// Exact resting and expanded dimensions matching iOS 26/27 Liquid Glass switch.
private val TRACK_WIDTH = 60.dp
private val TRACK_HEIGHT = 28.dp
private val THUMB_INSET = 2.5.dp
private val THUMB_REST_W = 35.dp
private val THUMB_REST_H = 23.dp
private val REST_TRAVEL_HALF = 10.dp
private val LIQUID_TRAVEL_HALF = 11.dp
private val LIQUID_EXPANDED_W = 52.dp
private val LIQUID_EXPANDED_H = 42.dp
private val FROSTED_EXPANDED_W = 38.5.dp
private val FROSTED_EXPANDED_H = 28.dp
private val SOLID_PRESS_STRETCH_W = 5.dp
private val CANVAS_PAD = 22.dp

private val IosSwitchGreenLight = Color(0xFF30D158)
private val IosSwitchGreenDark = Color(0xFF30D158)
private val IosSwitchOffLight = Color(0xFFE5E5EA)
private val IosSwitchOffDark = Color(0xFF3A3A3D)
private val IosSwitchSurfaceDark = Color(0xFF1C1C1E)

private enum class SwitchRenderMode {
    LIQUID_GLASS,
    FROSTED,
    SOLID
}

/**
 * Physical iOS 26/27 Liquid Glass optical droplet AGSL shader (API 33+), rendered via
 * [ShaderBrush] on an unclipped +22dp padded [Canvas].
 */
private const val LIQUID_GLASS_SWITCH_BRUSH_AGSL = """
    uniform float2 trackCenter;
    uniform float2 trackHalfSize;
    uniform float2 lensCenter;
    uniform float2 lensHalfSize;
    uniform float4 trackColor;
    uniform float4 glassVoidColor;
    uniform float lensProgress;
    uniform float isDark;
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

    float4 sampleTrackScene(float2 pos, float edgeSoftness) {
        float s = max(edgeSoftness, 0.001);
        float dTrack = sdCapsule(pos - trackCenter, trackHalfSize);
        if (glassVoidColor.a < 0.5) {
            float inTrack = 1.0 - smoothstep(-s, s, dTrack);
            return float4(trackColor.rgb * inTrack, inTrack);
        }
        float outside = smoothstep(-s, s, dTrack);
        float3 rgb = mix(trackColor.rgb, glassVoidColor.rgb, outside);
        return float4(rgb, 1.0);
    }

    half4 main(float2 fragCoord) {
        float aa = 1.15;
        float R = max(lensHalfSize.y, 1.0);

        // 1. Base layer: crisp track + soft drop shadow directly beneath the lens
        float dTrackBase = sdCapsule(fragCoord - trackCenter, trackHalfSize);
        float trackAlpha = 1.0 - smoothstep(-aa, aa, dTrackBase);

        float2 lp = fragCoord - lensCenter;
        float dLens = sdCapsule(lp, lensHalfSize);
        float lensAlpha = 1.0 - smoothstep(-aa, aa, dLens);

        float shadowAlpha = (1.0 - smoothstep(0.0, R * 0.26, max(dLens, 0.0)))
            * (isDark > 0.5 ? 0.30 : 0.16) * lensProgress;

        float baseAlpha = clamp(trackAlpha + shadowAlpha * (1.0 - trackAlpha), 0.0, 1.0);
        float3 basePremul = trackColor.rgb * trackAlpha * (1.0 - shadowAlpha);

        if (lensAlpha <= 0.001) {
            return half4(basePremul, baseAlpha);
        }

        // 2. Physical refraction inside the glass droplet
        float t = clamp(-dLens / R, 0.0, 1.0); // 0 at outer rim, 1 at center spine
        float2 n = capsuleNormal(lp, lensHalfSize);

        // Smooth optical displacement curve:
        // - Mid shoulder (t ~ 0.12..0.75): gentle outward bend (+n) so overhanging edges pull in dark glassVoidColor
        //   while edges sitting over the track keep sampling the track
        // - Extreme outer rim (t < 0.22): steep inward refraction (-n) pulling track light back onto the rim
        //   with real R/G/B chromatic dispersion
        float rimCurve = pow(max(1.0 - t / 0.23, 0.0), 2.05);
        float bodyPhase = clamp((t - 0.10) / 0.68, 0.0, 1.0);
        float bodyPush = sin(bodyPhase * 3.14159265) * 0.165;

        float dispG = (bodyPush - rimCurve * 0.55) * R * lensProgress * refractionScale;
        float caSpread = 0.13 * rimCurve * R * lensProgress * refractionScale * caScale;
        float dispR = dispG - caSpread;
        float dispB = dispG + caSpread;

        // Slight optical softness on the curved wall & rim, razor sharp in the flat center
        float softness = R * mix(0.028, 0.085, 1.0 - smoothstep(0.0, 0.58, t));

        float4 sR = sampleTrackScene(fragCoord + n * dispR, softness);
        float4 sG = sampleTrackScene(fragCoord + n * dispG, softness);
        float4 sB = sampleTrackScene(fragCoord + n * dispB, softness);
        float3 glassRgb = float3(sR.r, sG.g, sB.b);
        float sceneAlpha = max(sR.a, max(sG.a, sB.a));

        float edgeSheen = (1.0 - smoothstep(0.0, 0.11, t)) * (0.06 + 0.10 * abs(n.y)) * lensProgress * sheenScale;
        float3 sheenTint = isDark > 0.5 ? float3(0.75, 0.88, 1.0) : float3(1.0, 1.0, 1.0);
        float whiteMix = 1.0 - smoothstep(0.04, 0.68, lensProgress);

        if (glassVoidColor.a < 0.5) {
            // Transparent-container crystal glass composite (MorphMenu popups)
            float3 trackPremul = glassRgb;
            if (sceneAlpha > 0.001) {
                float3 unpremul = trackPremul / sceneAlpha;
                float lumaT = dot(unpremul, float3(0.299, 0.587, 0.114));
                float3 boostedT = clamp(mix(float3(lumaT), unpremul, 1.0 + 0.55 * rimCurve * lensProgress), 0.0, 1.0);
                trackPremul = boostedT * sceneAlpha;
            }
            float crystalAlpha = (isDark > 0.5 ? 0.10 : 0.15) * lensProgress;
            float3 crystalTint = isDark > 0.5 ? float3(0.86, 0.91, 1.0) : float3(1.0, 1.0, 1.0);
            float3 bodyPremul = trackPremul + crystalTint * crystalAlpha * (1.0 - sceneAlpha);
            float bodyAlpha = clamp(sceneAlpha + crystalAlpha * (1.0 - sceneAlpha), 0.0, 1.0);
            float3 rimAdd = sheenTint * (edgeSheen * 1.45);
            float rimAlpha = clamp(max(rimAdd.r, max(rimAdd.g, rimAdd.b)), 0.0, 1.0);
            float3 glassPremul = clamp(bodyPremul + rimAdd, 0.0, 1.0);
            float glassFillAlpha = clamp(max(bodyAlpha, rimAlpha), 0.0, 1.0);
            float finalLensAlpha = mix(glassFillAlpha, 1.0, whiteMix);
            float3 lensPremul = mix(glassPremul, float3(1.0, 1.0, 1.0), whiteMix);

            float effectiveLensAlpha = lensAlpha * finalLensAlpha;
            float outAlpha = effectiveLensAlpha + baseAlpha * (1.0 - effectiveLensAlpha);
            float3 outPremul = lensPremul * lensAlpha + basePremul * (1.0 - effectiveLensAlpha);
            return half4(outPremul, outAlpha);
        }

        // Opaque Settings card path (100% preserved)
        float luma = dot(glassRgb, float3(0.299, 0.587, 0.114));
        float3 boosted = mix(float3(luma), glassRgb, 1.0 + 0.55 * rimCurve * lensProgress);
        glassRgb = clamp(boosted, 0.0, 1.0);
        glassRgb = clamp(glassRgb + sheenTint * edgeSheen, 0.0, 1.0);

        float meniscusDepth = (1.0 - smoothstep(0.0, 0.18, t)) * (1.0 - smoothstep(0.0, 0.05, t)) * 0.06 * lensProgress;
        glassRgb *= (1.0 - meniscusDepth);

        float3 lensRgb = mix(glassRgb, float3(1.0, 1.0, 1.0), whiteMix);
        float outAlpha = lensAlpha + baseAlpha * (1.0 - lensAlpha);
        float3 outPremul = lensRgb * lensAlpha + basePremul * (1.0 - lensAlpha);
        return half4(outPremul, outAlpha);
    }
"""

private fun lerpSwitchFloat(a: Float, b: Float, t: Float): Float = a + (b - a) * t

/**
 * Pure optical and geometric metrics for [IosLiquidGlassSwitch] across its
 * resting (`morphProgress = 0f`) to overflowing crystal droplet (`1f`) states.
 */
@Immutable
internal data class SwitchVisualMetrics(
    val trackWidthDp: Float,
    val trackHeightDp: Float,
    val thumbWidthDp: Float,
    val thumbHeightDp: Float,
    val verticalOverflowDp: Float,
    val solidWhiteAlpha: Float,
    val scaleX: Float,
    val scaleY: Float,
    val refractionHeightDp: Float,
    val refractionAmountDp: Float,
    val blurRadiusDp: Float
)

internal fun computeSwitchTrackColorFraction(fraction: Float): Float {
    if (fraction.isNaN()) return 0f
    return fraction.coerceIn(0f, 1f)
}

internal fun computeSwitchVisualMetrics(
    morphProgress: Float,
    velNorm: Float
): SwitchVisualMetrics {
    val m = if (morphProgress.isNaN()) 0f else morphProgress.coerceIn(0f, 1f)
    val clampedVel = if (velNorm.isNaN()) 0f else velNorm.coerceIn(-1f, 1f)
    val absVel = abs(clampedVel)

    val thumbWidth = lerpSwitchFloat(SWITCH_THUMB_REST_WIDTH_DP, SWITCH_THUMB_EXPANDED_WIDTH_DP, m)
    val thumbHeight = lerpSwitchFloat(SWITCH_THUMB_REST_HEIGHT_DP, SWITCH_THUMB_EXPANDED_HEIGHT_DP, m)
    val verticalOverflow = ((thumbHeight - SWITCH_TRACK_HEIGHT_DP) / 2f).coerceAtLeast(0f)
    val solidWhiteAlpha = (1f - m * 2f).coerceIn(0f, 1f)

    return SwitchVisualMetrics(
        trackWidthDp = SWITCH_WIDTH_DP,
        trackHeightDp = SWITCH_TRACK_HEIGHT_DP,
        thumbWidthDp = thumbWidth,
        thumbHeightDp = thumbHeight,
        verticalOverflowDp = verticalOverflow,
        solidWhiteAlpha = solidWhiteAlpha,
        scaleX = 1f + 0.06f * absVel * m,
        scaleY = 1f - 0.03f * absVel * m,
        refractionHeightDp = 9f * m,
        refractionAmountDp = 16f * m,
        blurRadiusDp = 0.6f * m
    )
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun updateSwitchShaderUniforms(
    shader: RuntimeShader,
    trackCenterX: Float,
    trackCenterY: Float,
    trackHalfW: Float,
    trackHalfH: Float,
    lensCenterX: Float,
    lensCenterY: Float,
    lensHalfW: Float,
    lensHalfH: Float,
    trackColor: Color,
    glassVoidColor: Color,
    lensProgress: Float,
    isDark: Boolean,
    refractionScale: Float = 1f,
    caScale: Float = 1f,
    sheenScale: Float = 1f
) {
    shader.setFloatUniform("trackCenter", trackCenterX, trackCenterY)
    shader.setFloatUniform("trackHalfSize", trackHalfW.coerceAtLeast(1f), trackHalfH.coerceAtLeast(1f))
    shader.setFloatUniform("lensCenter", lensCenterX, lensCenterY)
    shader.setFloatUniform("lensHalfSize", lensHalfW.coerceAtLeast(1f), lensHalfH.coerceAtLeast(1f))
    shader.setFloatUniform("trackColor", trackColor.red, trackColor.green, trackColor.blue, 1f)
    shader.setFloatUniform("glassVoidColor", glassVoidColor.red, glassVoidColor.green, glassVoidColor.blue, glassVoidColor.alpha)
    shader.setFloatUniform("lensProgress", lensProgress.coerceIn(0f, 1f))
    shader.setFloatUniform("isDark", if (isDark) 1f else 0f)
    shader.setFloatUniform("refractionScale", refractionScale)
    shader.setFloatUniform("caScale", caScale)
    shader.setFloatUniform("sheenScale", sheenScale)
}

/**
 * Shared iOS 26/27 On/Off Switch (`58.dp x 28.dp` resting layout footprint) with 3 distinct modes:
 * - `Liquid Glass`: analytic 4-zone AGSL [ShaderBrush] droplet (`~54dp x 42dp`, ~1.5x vertical swell)
 *   drawn on an unclipped padded canvas (zero idle GPU overhead at rest; Canvas fallback on API 26-32).
 * - `Frosted`: distinct milky frosted translucent pill (`~1.19x` height, soft white frost border,
 *   zero black refraction band, zero rainbow RGB dispersion).
 * - `Solid` / Battery Saver: crisp opaque iOS switch with unified 1:1 live drag tracking and subtle
 *   horizontal press stretch.
 */
@Composable
fun IosLiquidGlassSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    surfaceColor: Color? = null,
    containerColor: Color? = null,
    transparentContainer: Boolean = LocalInsideMorphMenu.current
) {
    val glassConfig = LocalLiquidGlassConfig.current
    val isDark = LocalAppColors.current.isDark
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val layoutSign = if (isRtl) -1f else 1f

    val switchMode = when {
        glassConfig.isBatterySaverOverrideActive -> SwitchRenderMode.SOLID
        glassConfig.controlsStyle == GlassSurfaceStyle.SOLID -> SwitchRenderMode.SOLID
        glassConfig.controlsStyle == GlassSurfaceStyle.FROSTED -> SwitchRenderMode.FROSTED
        else -> SwitchRenderMode.LIQUID_GLASS
    }

    val thumbSpring = remember { spring<Float>(dampingRatio = 0.75f, stiffness = 650f) }
    val lensSpring = remember { spring<Float>(dampingRatio = 0.68f, stiffness = 500f) }
    val stretchSpring = remember { spring<Float>(dampingRatio = 0.64f, stiffness = 420f) }

    // Single source of truth for thumb position across Liquid Glass, Frosted, and Solid modes.
    val fractionAnim = remember { Animatable(if (checked) 1f else 0f) }
    val overshootAnim = remember { Animatable(0f) }

    var isPressed by remember { mutableStateOf(false) }
    var isDragging by remember { mutableStateOf(false) }
    var tapPulseActive by remember { mutableStateOf(false) }
    var tapPulseJob by remember { mutableStateOf<Job?>(null) }
    var pendingTargetChecked by remember { mutableStateOf<Boolean?>(null) }
    var velocityStretchTarget by remember { mutableFloatStateOf(0f) }
    var lastDragUptimeMs by remember { mutableLongStateOf(0L) }

    val currentChecked by rememberUpdatedState(checked)
    val currentEnabled by rememberUpdatedState(enabled)
    val currentOnCheckedChange by rememberUpdatedState(onCheckedChange)
    val isDarkState = rememberUpdatedState(isDark)
    val enabledState = rememberUpdatedState(enabled)
    val surfaceColorState = rememberUpdatedState(
        containerColor ?: surfaceColor ?: if (transparentContainer) Color.Transparent else null
    )
    val switchModeState = rememberUpdatedState(switchMode)
    val synced = resolveRoleSurfaceTuning(
        glassConfig = glassConfig,
        sectionStyle = glassConfig.controlsStyle,
        role = GlassSurfaceRole.CONTROL_SWITCH,
        isDark = isDark
    )
    val syncedState = rememberUpdatedState(synced)
    val isRtlState = rememberUpdatedState(isRtl)

    val needsLiquidShader = switchMode == SwitchRenderMode.LIQUID_GLASS
    val agslShader = remember(needsLiquidShader) {
        if (needsLiquidShader && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { RuntimeShader(LIQUID_GLASS_SWITCH_BRUSH_AGSL) }.getOrNull()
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

    LaunchedEffect(checked, isDragging) {
        if (!isDragging) {
            if (pendingTargetChecked != null && pendingTargetChecked != checked) {
                delay(48L)
            }
            pendingTargetChecked = null
            fractionAnim.animateTo(
                targetValue = if (checked) 1f else 0f,
                animationSpec = thumbSpring
            )
        }
    }

    LaunchedEffect(isDragging) {
        if (!isDragging) {
            velocityStretchTarget = 0f
            overshootAnim.animateTo(0f, stretchSpring)
            return@LaunchedEffect
        }
        while (isDragging) {
            delay(16L)
            if (SystemClock.uptimeMillis() - lastDragUptimeMs > 28L && abs(velocityStretchTarget) > 0.02f) {
                velocityStretchTarget *= 0.70f
                if (abs(velocityStretchTarget) <= 0.02f) velocityStretchTarget = 0f
            }
        }
    }

    val lensProgressState = animateFloatAsState(
        targetValue = if ((isPressed || isDragging || tapPulseActive) && enabled) 1f else 0f,
        animationSpec = lensSpring,
        label = "iosSwitchLensProgress"
    )
    val stretchState = animateFloatAsState(
        targetValue = if (enabled) velocityStretchTarget else 0f,
        animationSpec = stretchSpring,
        label = "iosSwitchStretch"
    )

    val trackWPx = with(density) { TRACK_WIDTH.toPx() }
    val trackHPx = with(density) { TRACK_HEIGHT.toPx() }
    val padPx = with(density) { CANVAS_PAD.toPx() }
    val insetPx = with(density) { THUMB_INSET.toPx() }
    val restWPx = with(density) { THUMB_REST_W.toPx() }
    val restHPx = with(density) { THUMB_REST_H.toPx() }
    val restTravelHalfPx = with(density) { REST_TRAVEL_HALF.toPx() }
    val liquidTravelHalfPx = with(density) { LIQUID_TRAVEL_HALF.toPx() }
    val liquidExpandedWPx = with(density) { LIQUID_EXPANDED_W.toPx() }
    val liquidExpandedHPx = with(density) { LIQUID_EXPANDED_H.toPx() }
    val frostedExpandedWPx = with(density) { FROSTED_EXPANDED_W.toPx() }
    val frostedExpandedHPx = with(density) { FROSTED_EXPANDED_H.toPx() }
    val solidStretchWPx = with(density) { SOLID_PRESS_STRETCH_W.toPx() }
    val travelPx = (restTravelHalfPx * 2f).coerceAtLeast(1f)
    val maxOvershootPx = with(density) { 3.5.dp.toPx() }

    Box(
        modifier = modifier
            .size(width = TRACK_WIDTH, height = TRACK_HEIGHT)
            .graphicsLayer { clip = false }
            .semantics(mergeDescendants = true) {
                role = Role.Switch
                toggleableState = if (checked) ToggleableState.On else ToggleableState.Off
            }
            .pointerInput(enabled, travelPx, isRtl) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    // Yield vertical swipes cleanly to parent Settings scroll containers.
                    val down = awaitFirstDown(requireUnconsumed = true)
                    isPressed = true
                    velocityStretchTarget = 0f
                    val startFraction = fractionAnim.value
                    val downPos = down.position
                    var lastEventUptimeMs = SystemClock.uptimeMillis()
                    lastDragUptimeMs = lastEventUptimeMs
                    var hasDragged = false
                    var cancelled = false
                    val dragThreshold = viewConfiguration.touchSlop * 0.4f

                    try {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Main)
                            val change = event.changes.firstOrNull { it.id == down.id }
                                ?: event.changes.firstOrNull()
                            if (change == null || !change.pressed) {
                                break
                            }
                            if (change.isConsumed) {
                                cancelled = true
                                break
                            }

                            val totalDx = change.position.x - downPos.x
                            val totalDy = change.position.y - downPos.y

                            if (!hasDragged) {
                                if (abs(totalDy) > viewConfiguration.touchSlop &&
                                    abs(totalDy) > abs(totalDx) * 1.15f
                                ) {
                                    cancelled = true
                                    break
                                }
                                if (abs(totalDx) > dragThreshold) {
                                    hasDragged = true
                                    isDragging = true
                                }
                            }

                            if (hasDragged) {
                                change.consume()
                                val stepDx = (change.position.x - change.previousPosition.x) * layoutSign
                                val signedTotalDx = totalDx * layoutSign
                                val now = SystemClock.uptimeMillis()
                                val dtMs = (now - lastEventUptimeMs).coerceAtLeast(1L)
                                val instantVx = stepDx / (dtMs / 1000f)
                                velocityStretchTarget = (instantVx / 1100f).coerceIn(-0.9f, 0.9f)
                                lastEventUptimeMs = now
                                lastDragUptimeMs = now

                                val rawFraction = startFraction + signedTotalDx / travelPx
                                val prevFraction = fractionAnim.value
                                val clampedFraction = rawFraction.coerceIn(0f, 1f)
                                val excess = when {
                                    rawFraction < 0f -> rawFraction
                                    rawFraction > 1f -> rawFraction - 1f
                                    else -> 0f
                                }
                                val rubberOvershoot = if (excess != 0f) {
                                    tanh((excess * 2.2f).toDouble()).toFloat()
                                } else {
                                    0f
                                }

                                if ((prevFraction < 0.5f && clampedFraction >= 0.5f) ||
                                    (prevFraction >= 0.5f && clampedFraction < 0.5f)
                                ) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                    fractionAnim.snapTo(clampedFraction)
                                    overshootAnim.snapTo(rubberOvershoot)
                                }
                            }
                        }

                        if (!cancelled && currentEnabled) {
                            if (!hasDragged) {
                                val targetChecked = !currentChecked
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                pendingTargetChecked = targetChecked
                                currentOnCheckedChange(targetChecked)
                                if (switchModeState.value != SwitchRenderMode.SOLID) {
                                    tapPulseJob?.cancel()
                                    tapPulseActive = true
                                    tapPulseJob = scope.launch {
                                        delay(250L)
                                        tapPulseActive = false
                                    }
                                }
                                scope.launch {
                                    fractionAnim.animateTo(
                                        targetValue = if (targetChecked) 1f else 0f,
                                        animationSpec = thumbSpring
                                    )
                                }
                            } else {
                                val finalChecked = fractionAnim.value >= 0.5f
                                pendingTargetChecked = finalChecked
                                if (finalChecked != currentChecked) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    currentOnCheckedChange(finalChecked)
                                }
                                scope.launch {
                                    fractionAnim.animateTo(
                                        targetValue = if (finalChecked) 1f else 0f,
                                        animationSpec = thumbSpring
                                    )
                                }
                            }
                        } else if (hasDragged) {
                            scope.launch {
                                fractionAnim.animateTo(
                                    targetValue = if (currentChecked) 1f else 0f,
                                    animationSpec = thumbSpring
                                )
                            }
                        }
                    } finally {
                        isDragging = false
                        isPressed = false
                        velocityStretchTarget = 0f
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        // Unclipped +20dp padded Canvas reporting only the resting 58dp x 28dp layout footprint.
        Canvas(
            modifier = Modifier
                .layout { measurable, _ ->
                    val w = trackWPx.roundToInt().coerceAtLeast(1)
                    val h = trackHPx.roundToInt().coerceAtLeast(1)
                    val pad = padPx.roundToInt()
                    val placeable = measurable.measure(
                        Constraints.fixed(w + pad * 2, h + pad * 2)
                    )
                    layout(w, h) {
                        placeable.place(-pad, -pad)
                    }
                }
                .graphicsLayer {
                    clip = false
                    alpha = if (enabledState.value) 1f else 0.48f
                }
        ) {
            val dark = isDarkState.value
            val rtl = isRtlState.value
            val mode = switchModeState.value
            val lp = lensProgressState.value.coerceIn(0f, 1f)
            val liveThumbFraction = computeSwitchTrackColorFraction(fractionAnim.value)
            val visualFrac = if (rtl) (1f - liveThumbFraction) else liveThumbFraction

            val offColor = if (dark) IosSwitchOffDark else IosSwitchOffLight
            val onColor = if (dark) IosSwitchGreenDark else IosSwitchGreenLight
            val trackColor = lerp(offColor, onColor, liveThumbFraction)
            val backdropColor = surfaceColorState.value
                ?: if (dark) IosSwitchSurfaceDark else Color.White

            val trackCenterX = padPx + trackWPx * 0.5f
            val trackCenterY = padPx + trackHPx * 0.5f
            val overshootPx = overshootAnim.value * maxOvershootPx * (if (rtl) -1f else 1f)
            val elasticStretch = (abs(stretchState.value) * 0.08f + abs(overshootAnim.value) * 0.10f)
                .coerceIn(0f, 0.18f)

            // 1. Liquid Glass active press/drag (API 33+): physical AGSL ShaderBrush.
            if (mode == SwitchRenderMode.LIQUID_GLASS &&
                lp > 0.001f &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                agslShader != null &&
                agslBrush != null
            ) {
                val signedVisual = (visualFrac * 2f - 1f) // -1 at left, +1 at right
                val travelHalf = lerpSwitchFloat(restTravelHalfPx, liquidTravelHalfPx, lp)
                val lensCenterX = trackCenterX + signedVisual * travelHalf + overshootPx
                val lensW = lerpSwitchFloat(restWPx, liquidExpandedWPx, lp) * (1f + elasticStretch * 0.55f)
                val lensH = lerpSwitchFloat(restHPx, liquidExpandedHPx, lp) * (1f - elasticStretch * 0.25f)

                val activeSynced = syncedState.value
                updateSwitchShaderUniforms(
                    shader = agslShader,
                    trackCenterX = trackCenterX,
                    trackCenterY = trackCenterY,
                    trackHalfW = trackWPx * 0.5f,
                    trackHalfH = trackHPx * 0.5f,
                    lensCenterX = lensCenterX,
                    lensCenterY = trackCenterY,
                    lensHalfW = lensW * 0.5f,
                    lensHalfH = lensH * 0.5f,
                    trackColor = trackColor,
                    glassVoidColor = backdropColor,
                    lensProgress = lp,
                    isDark = dark,
                    refractionScale = activeSynced?.agslRefractionScale ?: 1f,
                    caScale = activeSynced?.agslCaScale ?: 1f,
                    sheenScale = activeSynced?.agslSheenScale ?: 1f
                )
                drawRect(brush = agslBrush)
                return@Canvas
            }

            // Draw crisp pill track for resting state, Frosted, Solid, and API < 33 fallback.
            drawSwitchTrack(
                left = padPx,
                top = padPx,
                width = trackWPx,
                height = trackHPx,
                trackColor = trackColor,
                isDark = dark
            )

            // 2. Resting state (lp <= 0.001f): zero shader cost, crisp opaque white pill.
            if (lp <= 0.001f) {
                val restCenterX = padPx + insetPx + restWPx * 0.5f + travelPx * visualFrac
                drawOpaqueWhiteThumb(
                    centerX = restCenterX,
                    centerY = trackCenterY,
                    width = restWPx,
                    height = restHPx
                )
                return@Canvas
            }

            when (mode) {
                SwitchRenderMode.SOLID -> {
                    // Authentic iOS Solid switch: live 1:1 thumb tracking + +5dp stretch toward open track side.
                    val solidThumbW = restWPx + solidStretchWPx * lp
                    val solidTravel = (trackWPx - insetPx * 2f - solidThumbW).coerceAtLeast(1f)
                    val thumbLeft = padPx + insetPx + solidTravel * visualFrac + overshootPx * 0.45f
                    drawOpaqueWhiteThumb(
                        centerX = thumbLeft + solidThumbW * 0.5f,
                        centerY = trackCenterY,
                        width = solidThumbW,
                        height = restHPx
                    )
                }

                SwitchRenderMode.FROSTED -> {
                    // Distinct milky frosted translucent pill (zero dark refraction band, zero RGB dispersion).
                    val thumbCenterX = padPx + insetPx + restWPx * 0.5f + travelPx * visualFrac + overshootPx * 0.6f
                    val frostedW = lerpSwitchFloat(restWPx, frostedExpandedWPx, lp) * (1f + elasticStretch * 0.5f)
                    val frostedH = lerpSwitchFloat(restHPx, frostedExpandedHPx, lp) * (1f - elasticStretch * 0.25f)
                    drawFrostedThumb(
                        centerX = thumbCenterX,
                        centerY = trackCenterY,
                        width = frostedW,
                        height = frostedH,
                        lensProgress = lp,
                        isDark = dark
                    )
                }

                SwitchRenderMode.LIQUID_GLASS -> {
                    // API 26-32 lightweight multi-layer Canvas optical approximation.
                    val thumbCenterX = padPx + insetPx + restWPx * 0.5f + travelPx * visualFrac + overshootPx
                    val glassW = lerpSwitchFloat(restWPx, liquidExpandedWPx, lp) * (1f + elasticStretch)
                    val glassH = lerpSwitchFloat(restHPx, liquidExpandedHPx, lp) * (1f - elasticStretch * 0.35f)
                    drawApi26LiquidGlassFallbackThumb(
                        centerX = thumbCenterX,
                        centerY = trackCenterY,
                        width = glassW,
                        height = glassH,
                        lensProgress = lp,
                        trackColor = trackColor,
                        backdropColor = backdropColor,
                        isDark = dark
                    )
                }
            }
        }
    }
}

private fun DrawScope.drawSwitchTrack(
    left: Float,
    top: Float,
    width: Float,
    height: Float,
    trackColor: Color,
    isDark: Boolean
) {
    val corner = CornerRadius(height * 0.5f, height * 0.5f)
    drawRoundRect(
        color = trackColor,
        topLeft = Offset(left, top),
        size = Size(width, height),
        cornerRadius = corner
    )
    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color.Black.copy(alpha = if (isDark) 0.14f else 0.05f),
                Color.Transparent,
                Color.White.copy(alpha = if (isDark) 0.05f else 0.12f)
            ),
            startY = top,
            endY = top + height
        ),
        topLeft = Offset(left, top),
        size = Size(width, height),
        cornerRadius = corner
    )
}

private fun DrawScope.drawOpaqueWhiteThumb(
    centerX: Float,
    centerY: Float,
    width: Float,
    height: Float
) {
    val left = centerX - width * 0.5f
    val top = centerY - height * 0.5f
    val radius = minOf(width, height) * 0.5f
    val corner = CornerRadius(radius, radius)

    drawRoundRect(
        color = Color.Black.copy(alpha = 0.16f),
        topLeft = Offset(left, top + 1.5.dp.toPx()),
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

private fun DrawScope.drawFrostedThumb(
    centerX: Float,
    centerY: Float,
    width: Float,
    height: Float,
    lensProgress: Float,
    isDark: Boolean
) {
    val left = centerX - width * 0.5f
    val top = centerY - height * 0.5f
    val radius = minOf(width, height) * 0.5f
    val corner = CornerRadius(radius, radius)

    // Soft ambient shadow.
    drawRoundRect(
        color = Color.Black.copy(alpha = 0.14f),
        topLeft = Offset(left, top + 1.8.dp.toPx()),
        size = Size(width, height),
        cornerRadius = corner
    )

    // Milky frosted translucent body (0.42 dark / 0.58 light at full press).
    val targetFrostAlpha = if (isDark) 0.42f else 0.58f
    val fillAlpha = lerpSwitchFloat(1f, targetFrostAlpha, lensProgress)
    drawRoundRect(
        color = Color.White.copy(alpha = fillAlpha),
        topLeft = Offset(left, top),
        size = Size(width, height),
        cornerRadius = corner
    )

    // Soft inner frost glow.
    drawRoundRect(
        brush = Brush.radialGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.22f * lensProgress),
                Color.Transparent
            ),
            center = Offset(centerX, centerY - height * 0.18f),
            radius = maxOf(width, height) * 0.6f
        ),
        topLeft = Offset(left, top),
        size = Size(width, height),
        cornerRadius = corner
    )

    // Delicate 1dp soft white top-to-bottom frosted border (no black bevel, no RGB dispersion).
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
        cornerRadius = CornerRadius(
            (radius - strokePx * 0.5f).coerceAtLeast(0f),
            (radius - strokePx * 0.5f).coerceAtLeast(0f)
        ),
        style = Stroke(width = strokePx)
    )
}

private fun DrawScope.drawApi26LiquidGlassFallbackThumb(
    centerX: Float,
    centerY: Float,
    width: Float,
    height: Float,
    lensProgress: Float,
    trackColor: Color,
    backdropColor: Color,
    isDark: Boolean
) {
    val left = centerX - width * 0.5f
    val top = centerY - height * 0.5f
    val radius = minOf(width, height) * 0.5f
    val corner = CornerRadius(radius, radius)
    val whiteAlpha = (1f - ((lensProgress - 0.05f) / 0.67f).coerceIn(0f, 1f))

    drawRoundRect(
        color = Color.Black.copy(alpha = 0.22f * lensProgress),
        topLeft = Offset(left, top + 2.5.dp.toPx()),
        size = Size(width, height),
        cornerRadius = corner
    )

    // Glossy inner refraction bevel ring around clear center.
    val bevelColor = if (backdropColor.alpha < 0.5f) {
        Color.White.copy(alpha = 0.12f * lensProgress)
    } else {
        backdropColor.copy(alpha = (if (isDark) 0.72f else 0.28f) * lensProgress)
    }
    drawRoundRect(
        brush = Brush.radialGradient(
            colorStops = arrayOf(
                0.00f to Color.Transparent,
                0.56f to Color.Transparent,
                0.80f to bevelColor,
                0.95f to trackColor.copy(alpha = 0.52f * lensProgress),
                1.00f to Color.White.copy(alpha = 0.42f * lensProgress)
            ),
            center = Offset(centerX, centerY),
            radius = maxOf(width, height) * 0.52f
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

    val strokePx = 1.25.dp.toPx()
    drawRoundRect(
        brush = Brush.linearGradient(
            colorStops = arrayOf(
                0.00f to Color.White.copy(alpha = 0.80f * lensProgress),
                0.35f to Color.White.copy(alpha = 0.14f * lensProgress),
                0.70f to Color.White.copy(alpha = 0.12f * lensProgress),
                1.00f to Color.White.copy(alpha = 0.50f * lensProgress)
            ),
            start = Offset(left, top),
            end = Offset(left + width, top + height)
        ),
        topLeft = Offset(left + strokePx * 0.5f, top + strokePx * 0.5f),
        size = Size((width - strokePx).coerceAtLeast(1f), (height - strokePx).coerceAtLeast(1f)),
        cornerRadius = CornerRadius(
            (radius - strokePx * 0.5f).coerceAtLeast(0f),
            (radius - strokePx * 0.5f).coerceAtLeast(0f)
        ),
        style = Stroke(width = strokePx)
    )
}
