package com.ios27.appstore.ui.components

import android.os.Build
import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.ios27.appstore.data.settings.GlassSurfaceStyle
import com.ios27.appstore.ui.theme.LocalAppColors
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.runtimeShaderEffect
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.shadow.Shadow
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

internal const val SWITCH_WIDTH_DP = 58f
internal const val SWITCH_HEIGHT_DP = 28f
internal const val SWITCH_TRACK_HEIGHT_DP = 25f
internal const val SWITCH_INSET_DP = 2f
internal const val SWITCH_THUMB_REST_WIDTH_DP = 34f
internal const val SWITCH_THUMB_REST_HEIGHT_DP = 21f
internal const val SWITCH_THUMB_EXPANDED_WIDTH_DP = 44f
internal const val SWITCH_THUMB_EXPANDED_HEIGHT_DP = 36f

private val SWITCH_WIDTH = SWITCH_WIDTH_DP.dp
private val SWITCH_HEIGHT = SWITCH_HEIGHT_DP.dp
private val SWITCH_TRACK_HEIGHT = SWITCH_TRACK_HEIGHT_DP.dp
private val SWITCH_INSET = SWITCH_INSET_DP.dp
private val THUMB_REST_WIDTH = SWITCH_THUMB_REST_WIDTH_DP.dp
private val CAPTURE_WIDTH = 86.dp
private val CAPTURE_HEIGHT = 56.dp

private val IosSwitchGreen = Color(0xFF34C759)
private val IosSwitchOffLight = Color(0xFFD1D1D6)
private val IosSwitchOffDark = Color(0xFF3A3A3C)
private val IosSwitchSurfaceDark = Color(0xFF1C1C1E)
private val CrystalPrismCyan = Color(0xFF5AC8FA)
private val CrystalPrismMagenta = Color(0xFFFF4F9A)

private const val CRYSTAL_SWITCH_LENS_AGSL = """
    uniform shader content;
    uniform float2 size;
    uniform float2 offset;
    uniform float morph;
    uniform float density;
    uniform float refractionHeight;
    uniform float refractionAmount;

    float sdCapsule(float2 p, float2 halfSize) {
        float r = min(halfSize.x, halfSize.y);
        float2 q = abs(p) - halfSize + float2(r, r);
        return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
    }

    half4 main(float2 coord) {
        float2 halfSize = max(size * 0.5, float2(1.0, 1.0));
        float2 center = halfSize;
        float2 p = coord + offset - center;
        float sd = sdCapsule(p, halfSize);

        float rimBand = max(refractionHeight, 1.0);
        if (-sd >= rimBand) {
            float2 coreUv = coord - p * (0.12 * morph);
            return content.eval(coreUv);
        }

        float eps = 1.25;
        float2 g = float2(
            sdCapsule(p + float2(eps, 0.0), halfSize) - sdCapsule(p - float2(eps, 0.0), halfSize),
            sdCapsule(p + float2(0.0, eps), halfSize) - sdCapsule(p - float2(0.0, eps), halfSize)
        );
        float gLen = length(g);
        float2 n = gLen > 0.0001 ? (g / gLen) : float2(0.0, -1.0);

        // Convex meniscus sweeps rays laterally across the track-to-card contrast edge
        // (outward in the outer rim wall, reversing smoothly into slight center magnification)
        float u = clamp((-sd) / rimBand, 0.0, 1.0);
        float rimCurve = 1.0 - sqrt(1.0 - (1.0 - u) * (1.0 - u));
        float meniscusShift = mix(-refractionAmount * 0.35, refractionAmount * 0.62, u) * rimCurve * morph;
        float2 uv = coord + n * meniscusShift;
        float2 ca = n * (1.7 * density * rimCurve * morph);

        half4 cR = content.eval(uv + ca);
        half4 cG = content.eval(uv);
        half4 cB = content.eval(uv - ca);
        half4 outCol = half4(cR.r, cG.g, cB.b, cG.a);

        // Subtle curved crystal bevel brightness along upper/lower meniscus
        float bevel = smoothstep(0.0, 0.45, rimCurve) * (1.0 - smoothstep(0.55, 1.0, u));
        float topKey = clamp(-n.y, 0.0, 1.0) * 0.16 * bevel * morph;
        outCol.rgb = clamp(outCol.rgb + half3(topKey * outCol.a), half3(0.0), half3(outCol.a));
        return outCol;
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

/**
 * Authentic iOS 26/27 Overflowing Crystal Chromatic Toggle (`58.dp` × `28.dp` layout footprint).
 *
 * Renders a centered `58.dp x 25.dp` rounded stadium track and expands the pressed/dragged
 * thumb from a `34.dp x 21.dp` solid white pill to a `44.dp x 36.dp` 3D crystal water droplet
 * (`5.5.dp` unclipped vertical overflow above and below the track) over an oversized `86.dp x 56.dp`
 * card + track [rememberLayerBackdrop] capture region so `lens(...)` refracts the real
 * track-to-card edge with chromatic dispersion and Fresnel specular optics.
 */
@Composable
fun IosLiquidGlassSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    surfaceColor: Color? = null
) {
    val controlsStyle = LocalLiquidGlassConfig.current.controlsStyle
    val isDark = LocalAppColors.current.isDark
    val density = LocalDensity.current
    val densityScale = density.density
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val trackBackdrop = rememberLayerBackdrop()

    val thumbSpring = remember { spring<Float>(dampingRatio = 0.72f, stiffness = 460f) }
    val morphSpring = remember { spring<Float>(dampingRatio = 0.68f, stiffness = 480f) }

    val fractionAnim = remember { Animatable(if (checked) 1f else 0f) }
    var isPressed by remember { mutableStateOf(false) }
    var isDragging by remember { mutableStateOf(false) }
    var pendingTargetChecked by remember { mutableStateOf<Boolean?>(null) }
    val velocityXRef = remember { mutableFloatStateOf(0f) }
    var lastDragUptimeMs by remember { mutableLongStateOf(0L) }

    val currentChecked by rememberUpdatedState(checked)
    val currentEnabled by rememberUpdatedState(enabled)
    val currentOnCheckedChange by rememberUpdatedState(onCheckedChange)
    val isDarkState = rememberUpdatedState(isDark)
    val enabledState = rememberUpdatedState(enabled)
    val surfaceColorState = rememberUpdatedState(surfaceColor)
    val controlsStyleState = rememberUpdatedState(controlsStyle)

    val velNormAnim = remember { Animatable(0f) }
    val velNormFlow = remember { MutableStateFlow(0f) }
    LaunchedEffect(velNormAnim, morphSpring) {
        velNormFlow.collect { target ->
            launch {
                if (velNormAnim.targetValue != target) {
                    velNormAnim.animateTo(target, morphSpring)
                }
            }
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
            velocityXRef.floatValue = 0f
            velNormFlow.value = 0f
            return@LaunchedEffect
        }
        while (isDragging) {
            delay(16)
            if (SystemClock.uptimeMillis() - lastDragUptimeMs > 24L && abs(velocityXRef.floatValue) > 10f) {
                velocityXRef.floatValue *= 0.72f
                if (abs(velocityXRef.floatValue) <= 10f) velocityXRef.floatValue = 0f
                velNormFlow.value = (velocityXRef.floatValue / 1200f).coerceIn(-1f, 1f)
            }
        }
    }

    val morphState = animateFloatAsState(
        targetValue = if ((isPressed || isDragging) && enabled) 1f else 0f,
        animationSpec = morphSpring,
        label = "switchMorphProgress"
    )
    val isMorphActive by remember {
        derivedStateOf { morphState.value > 0.01f }
    }

    val travelPx = with(density) {
        (SWITCH_WIDTH - SWITCH_INSET * 2 - THUMB_REST_WIDTH).toPx()
    }.coerceAtLeast(1f)
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val layoutSign = if (isRtl) -1f else 1f

    Box(
        modifier = modifier
            .size(width = SWITCH_WIDTH, height = SWITCH_HEIGHT)
            .graphicsLayer { clip = false }
            .semantics(mergeDescendants = true) {
                role = Role.Switch
                toggleableState = if (checked) ToggleableState.On else ToggleableState.Off
            }
            .pointerInput(enabled, travelPx, isRtl) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = true)
                    isPressed = true
                    velocityXRef.floatValue = 0f
                    velNormFlow.value = 0f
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
                                    abs(totalDy) > abs(totalDx) * 1.2f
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
                                val nextVx = velocityXRef.floatValue * 0.35f + instantVx * 0.65f
                                velocityXRef.floatValue = nextVx
                                velNormFlow.value = (nextVx / 1200f).coerceIn(-1f, 1f)
                                lastEventUptimeMs = now
                                lastDragUptimeMs = now

                                val prevFraction = fractionAnim.value
                                val nextFraction = (startFraction + signedTotalDx / travelPx).coerceIn(0f, 1f)
                                if ((prevFraction < 0.5f && nextFraction >= 0.5f) ||
                                    (prevFraction >= 0.5f && nextFraction < 0.5f)
                                ) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                    fractionAnim.snapTo(nextFraction)
                                }
                            }
                        }

                        if (!cancelled && currentEnabled) {
                            if (!hasDragged) {
                                val targetChecked = !currentChecked
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                pendingTargetChecked = targetChecked
                                currentOnCheckedChange(targetChecked)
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
                        velocityXRef.floatValue = 0f
                        velNormFlow.value = 0f
                    }
                }
            },
        contentAlignment = Alignment.CenterStart
    ) {
        val captureBackdrop = isMorphActive && controlsStyle != GlassSurfaceStyle.SOLID
        // Oversized unclipped card+track backdrop capture layer centered over the 58x28 switch so
        // the 44x36 crystal droplet refracts the true track-to-card contrast edge with zero idle GPU cost.
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .requiredSize(width = CAPTURE_WIDTH, height = CAPTURE_HEIGHT)
                .graphicsLayer { clip = false }
                .then(
                    if (captureBackdrop) Modifier.layerBackdrop(trackBackdrop)
                    else Modifier
                )
                .drawBehind {
                    val dark = isDarkState.value
                    val morphActive = morphState.value > 0.01f &&
                        controlsStyleState.value != GlassSurfaceStyle.SOLID
                    if (morphActive) {
                        val backdropSurface = surfaceColorState.value
                            ?: if (dark) IosSwitchSurfaceDark else Color.White
                        drawRect(backdropSurface)
                    }

                    val trackW = SWITCH_WIDTH.toPx()
                    val trackH = SWITCH_TRACK_HEIGHT.toPx()
                    val left = (size.width - trackW) / 2f
                    val top = (size.height - trackH) / 2f
                    val corner = CornerRadius(trackH / 2f, trackH / 2f)
                    val offColor = if (dark) IosSwitchOffDark else IosSwitchOffLight
                    val colorFraction = computeSwitchTrackColorFraction(fractionAnim.value)
                    val trackColor = lerp(offColor, IosSwitchGreen, colorFraction)
                    val disabledAlpha = if (enabledState.value) 1f else 0.48f

                    drawRoundRect(
                        color = trackColor.copy(alpha = trackColor.alpha * disabledAlpha),
                        topLeft = Offset(left, top),
                        size = Size(trackW, trackH),
                        cornerRadius = corner
                    )
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = (if (dark) 0.18f else 0.07f) * disabledAlpha),
                                Color.Transparent,
                                Color.White.copy(alpha = (if (dark) 0.08f else 0.16f) * disabledAlpha)
                            ),
                            startY = top,
                            endY = top + trackH
                        ),
                        topLeft = Offset(left, top),
                        size = Size(trackW, trackH),
                        cornerRadius = corner
                    )
                }
        )

        // Unclipped thumb reads animation state strictly in layout/draw/graphicsLayer phases
        // so dragging horizontally causes zero recomposition.
        val thumbBaseModifier = Modifier
            .offset {
                val layoutMorph = if (controlsStyleState.value == GlassSurfaceStyle.SOLID) 0f else morphState.value
                val metrics = computeSwitchVisualMetrics(layoutMorph, 0f)
                val insetPx = SWITCH_INSET.toPx()
                val restHalfPx = (THUMB_REST_WIDTH / 2f).toPx()
                val fraction = computeSwitchTrackColorFraction(fractionAnim.value)
                val centerXPx = insetPx + restHalfPx + travelPx * fraction
                val thumbWPx = metrics.thumbWidthDp.dp.roundToPx()
                IntOffset(x = (centerXPx - thumbWPx / 2f).roundToInt(), y = 0)
            }
            .layout { measurable, _ ->
                val layoutMorph = if (controlsStyleState.value == GlassSurfaceStyle.SOLID) 0f else morphState.value
                val metrics = computeSwitchVisualMetrics(layoutMorph, 0f)
                val wPx = metrics.thumbWidthDp.dp.roundToPx()
                val hPx = metrics.thumbHeightDp.dp.roundToPx()
                val placeable = measurable.measure(Constraints.fixed(wPx, hPx))
                layout(wPx, hPx) {
                    placeable.place(0, 0)
                }
            }
            .graphicsLayer {
                clip = false
                val m = morphState.value
                val metrics = computeSwitchVisualMetrics(m, velNormAnim.value)
                if (controlsStyleState.value == GlassSurfaceStyle.SOLID) {
                    val pressPop = 1f + 0.08f * m
                    scaleX = pressPop * metrics.scaleX
                    scaleY = pressPop * metrics.scaleY
                } else {
                    scaleX = metrics.scaleX
                    scaleY = metrics.scaleY
                }
                alpha = if (enabledState.value) 1f else 0.48f
            }

        if (captureBackdrop) {
            Box(
                modifier = thumbBaseModifier
                    .drawBackdrop(
                        backdrop = trackBackdrop,
                        shape = { CircleShape },
                        effects = {
                            val style = controlsStyleState.value
                            val m = morphState.value.coerceIn(0f, 1f)
                            val metrics = computeSwitchVisualMetrics(m, 0f)
                            vibrancy()
                            if (style == GlassSurfaceStyle.FROSTED) {
                                blur(maxOf(metrics.blurRadiusDp, 6f).dp.toPx())
                            } else {
                                val blurPx = metrics.blurRadiusDp.dp.toPx()
                                if (blurPx > 0.01f) {
                                    blur(blurPx)
                                }
                                val refH = metrics.refractionHeightDp.dp.toPx()
                                val refA = metrics.refractionAmountDp.dp.toPx()
                                if (refH > 0.01f && refA > 0.01f) {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        runtimeShaderEffect(
                                            key = "CrystalSwitchMeniscus",
                                            shaderString = CRYSTAL_SWITCH_LENS_AGSL,
                                            uniformShaderName = "content"
                                        ) {
                                            setFloatUniform("size", size.width, size.height)
                                            setFloatUniform("offset", -padding, -padding)
                                            setFloatUniform("morph", m)
                                            setFloatUniform("density", densityScale)
                                            setFloatUniform("refractionHeight", refH)
                                            setFloatUniform("refractionAmount", refA)
                                        }
                                    } else {
                                        lens(
                                            refractionHeight = refH,
                                            refractionAmount = refA,
                                            depthEffect = false,
                                            chromaticAberration = true
                                        )
                                    }
                                }
                            }
                        },
                        highlight = { null },
                        shadow = {
                            val m = morphState.value.coerceIn(0f, 1f)
                            Shadow(
                                radius = (3f + 3f * m).dp,
                                offset = DpOffset(0.dp, 2.dp),
                                color = Color.Black.copy(alpha = 0.14f)
                            )
                        },
                        onDrawSurface = {
                            val m = morphState.value.coerceIn(0f, 1f)
                            val metrics = computeSwitchVisualMetrics(m, 0f)
                            val surfaceAlpha = if (controlsStyleState.value == GlassSurfaceStyle.FROSTED) {
                                maxOf(metrics.solidWhiteAlpha, 0.56f * m)
                            } else {
                                maxOf(metrics.solidWhiteAlpha, 0.04f * m)
                            }
                            if (surfaceAlpha > 0.001f) {
                                drawRect(Color.White.copy(alpha = surfaceAlpha))
                            }
                        }
                    )
                    .drawWithContent {
                        drawContent()
                        val m = morphState.value.coerceIn(0f, 1f)
                        if (m <= 0.01f) return@drawWithContent

                        val style = controlsStyleState.value
                        val dark = isDarkState.value
                        val cornerR = minOf(size.width, size.height) * 0.5f
                        val cornerRadius = CornerRadius(cornerR, cornerR)
                        val rimAlpha = (if (dark) 0.38f else 0.55f) * m
                        val centerAlpha = 0.04f * m

                        // Radial + vertical Fresnel glass body: ultra-clear center -> bright meniscus rim
                        drawRoundRect(
                            brush = Brush.radialGradient(
                                colorStops = arrayOf(
                                    0.00f to Color.White.copy(alpha = centerAlpha),
                                    0.52f to Color.White.copy(alpha = centerAlpha * 0.75f),
                                    0.82f to Color.White.copy(alpha = rimAlpha * 0.48f),
                                    1.00f to Color.White.copy(alpha = rimAlpha)
                                ),
                                center = Offset(size.width * 0.5f, size.height * 0.5f),
                                radius = maxOf(size.width, size.height) * 0.52f
                            ),
                            cornerRadius = cornerRadius
                        )
                        drawRoundRect(
                            brush = Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0.00f to Color.White.copy(alpha = rimAlpha * 0.45f),
                                    0.22f to Color.Transparent,
                                    0.78f to Color.Transparent,
                                    1.00f to Color.White.copy(alpha = rimAlpha * 0.32f)
                                )
                            ),
                            cornerRadius = cornerRadius
                        )

                        // Razor-sharp 1.2.dp top-arc & bottom-arc white specular reflection
                        val strokePx = 1.2.dp.toPx()
                        val halfStroke = strokePx * 0.5f
                        if (size.width > strokePx && size.height > strokePx) {
                            drawRoundRect(
                                brush = Brush.verticalGradient(
                                    colorStops = arrayOf(
                                        0.00f to Color.White.copy(alpha = 0.88f * m),
                                        0.24f to Color.White.copy(alpha = 0.16f * m),
                                        0.50f to Color.Transparent,
                                        0.78f to Color.White.copy(alpha = 0.12f * m),
                                        1.00f to Color.White.copy(alpha = 0.52f * m)
                                    )
                                ),
                                topLeft = Offset(halfStroke, halfStroke),
                                size = Size(size.width - strokePx, size.height - strokePx),
                                cornerRadius = CornerRadius(
                                    (cornerR - halfStroke).coerceAtLeast(0f),
                                    (cornerR - halfStroke).coerceAtLeast(0f)
                                ),
                                style = Stroke(width = strokePx)
                            )
                        }

                        // Subtle cyan/magenta prismatic edge glint for cut-crystal gleam on ON & OFF tracks
                        if (style == GlassSurfaceStyle.LIQUID_GLASS) {
                            val prismStrokePx = 0.9.dp.toPx()
                            val prismInset = strokePx + prismStrokePx * 0.5f
                            if (size.width > prismInset * 2f && size.height > prismInset * 2f) {
                                val prismAlpha = (if (dark) 0.30f else 0.22f) * m
                                drawRoundRect(
                                    brush = Brush.linearGradient(
                                        colorStops = arrayOf(
                                            0.00f to CrystalPrismCyan.copy(alpha = prismAlpha),
                                            0.28f to Color.Transparent,
                                            0.72f to Color.Transparent,
                                            1.00f to CrystalPrismMagenta.copy(alpha = prismAlpha * 0.9f)
                                        ),
                                        start = Offset.Zero,
                                        end = Offset(size.width, size.height)
                                    ),
                                    topLeft = Offset(prismInset, prismInset),
                                    size = Size(size.width - prismInset * 2f, size.height - prismInset * 2f),
                                    cornerRadius = CornerRadius(
                                        (cornerR - prismInset).coerceAtLeast(0f),
                                        (cornerR - prismInset).coerceAtLeast(0f)
                                    ),
                                    style = Stroke(width = prismStrokePx)
                                )
                            }
                        }
                    }
            )
        } else {
            Box(
                modifier = thumbBaseModifier
                    .shadow(
                        elevation = 3.dp,
                        shape = CircleShape,
                        clip = false,
                        ambientColor = Color.Black.copy(alpha = 0.16f),
                        spotColor = Color.Black.copy(alpha = 0.18f)
                    )
                    .background(Color.White, CircleShape)
            )
        }
    }
}
