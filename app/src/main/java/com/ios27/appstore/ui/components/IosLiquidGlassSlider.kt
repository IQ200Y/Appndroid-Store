package com.ios27.appstore.ui.components

import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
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
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.highlight.HighlightStyle
import com.kyant.backdrop.shadow.Shadow
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

private val SLIDER_CONTAINER_HEIGHT = 42.dp
private val SLIDER_TRACK_HEIGHT = 6.dp
private val SLIDER_THUMB_WIDTH = 38.dp
private val SLIDER_THUMB_HEIGHT = 24.dp

private val IosSliderBlue = Color(0xFF007AFF)
private val IosSliderUnfilledLight = Color(0xFFD1D1D6)
private val IosSliderUnfilledDark = Color(0xFF3A3A3C)

private fun lerpSliderFloat(a: Float, b: Float, t: Float): Float = a + (b - a) * t

/**
 * Custom iOS 27 Liquid Glass slider with an elongated capsule thumb (`38.dp` × `24.dp`)
 * over a sleek `6.dp` track.
 *
 * Pressing or dragging horizontally morphs the white capsule into a live refractive
 * Liquid Glass droplet via its own self-contained [rememberLayerBackdrop] over an opaque
 * [surfaceColor] backing so the active iOS Blue fill bends cleanly without transparent-edge
 * sampling artifacts.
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
    surfaceColor: Color = Color.Unspecified
) {
    val controlsStyle = LocalLiquidGlassConfig.current.controlsStyle
    val controlsStyleState = rememberUpdatedState(controlsStyle)
    val isDark = LocalAppColors.current.isDark
    val resolvedSurfaceColor = if (surfaceColor == Color.Unspecified) {
        if (isDark) Color(0xFF1C1C1E) else Color.White
    } else {
        surfaceColor
    }
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    val trackBackdrop = rememberLayerBackdrop()
    val morphSpring = remember { spring<Float>(dampingRatio = 0.62f, stiffness = 420f) }

    val start = valueRange.start
    val end = valueRange.endInclusive
    val span = (end - start).let { if (it > 0f) it else 1f }
    val clampedValue = value.coerceIn(minOf(start, end), maxOf(start, end))
    val normalized = ((clampedValue - start) / span).coerceIn(0f, 1f)
    val defaultNorm = defaultValue?.let { ((it - start) / span).coerceIn(0f, 1f) }

    val widthPxState = remember { mutableFloatStateOf(0f) }
    var isPressed by remember { mutableStateOf(false) }
    var isDragging by remember { mutableStateOf(false) }
    var velocityX by remember { mutableFloatStateOf(0f) }
    var lastDragUptimeMs by remember { mutableLongStateOf(0L) }
    var lastHapticNorm by remember { mutableFloatStateOf(normalized) }

    val normState = rememberUpdatedState(normalized)
    val currentStart by rememberUpdatedState(start)
    val currentSpan by rememberUpdatedState(span)
    val defaultNormState = rememberUpdatedState(defaultNorm)
    val enabledState = rememberUpdatedState(enabled)
    val isDarkState = rememberUpdatedState(isDark)
    val isRtlState = rememberUpdatedState(isRtl)
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val currentOnFinished by rememberUpdatedState(onValueChangeFinished)

    LaunchedEffect(isDragging) {
        if (!isDragging) {
            velocityX = 0f
            return@LaunchedEffect
        }
        while (isDragging) {
            delay(16)
            if (SystemClock.uptimeMillis() - lastDragUptimeMs > 24L && abs(velocityX) > 10f) {
                velocityX *= 0.72f
                if (abs(velocityX) <= 10f) velocityX = 0f
            }
        }
    }

    val morphState = animateFloatAsState(
        targetValue = if ((isPressed || isDragging) && enabled) 1f else 0f,
        animationSpec = morphSpring,
        label = "sliderMorphProgress"
    )
    val velNormState = animateFloatAsState(
        targetValue = (velocityX / 1500f).coerceIn(-1f, 1f),
        animationSpec = morphSpring,
        label = "sliderVelNorm"
    )
    val isMorphActive by remember {
        derivedStateOf { morphState.value > 0.01f }
    }

    val thumbWidthPx = with(density) { SLIDER_THUMB_WIDTH.toPx() }
    val thumbHalfPx = thumbWidthPx / 2f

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

    fun normForPointerX(xPx: Float): Float {
        val currentWidth = widthPxState.floatValue
        if (currentWidth <= thumbWidthPx) return 0f
        val currentUsable = (currentWidth - thumbWidthPx).coerceAtLeast(1f)
        val rawNorm = ((xPx - thumbHalfPx) / currentUsable).coerceIn(0f, 1f)
        return if (isRtlState.value) 1f - rawNorm else rawNorm
    }

    fun emitNorm(nextNorm: Float) {
        val prev = lastHapticNorm
        maybeTriggerHaptic(prev, nextNorm)
        lastHapticNorm = nextNorm
        val mapped = currentStart + nextNorm * currentSpan
        currentOnValueChange(mapped)
    }

    val trackUnfilledColor = if (isDark) IosSliderUnfilledDark else IosSliderUnfilledLight

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(SLIDER_CONTAINER_HEIGHT)
            .onSizeChanged { size ->
                if (size.width > 0) widthPxState.floatValue = size.width.toFloat()
            }
            .graphicsLayer { alpha = if (enabledState.value) 1f else 0.48f }
            .pointerInput(enabled, isRtl) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    isPressed = true
                    val downPos = down.position
                    var lastPos = downPos
                    var lastMoveX = downPos.x
                    var hasDragged = false
                    var releasedCleanly = false
                    var dragNorm = normState.value
                    velocityX = 0f
                    lastDragUptimeMs = SystemClock.uptimeMillis()
                    lastHapticNorm = normState.value

                    val dragSlop = viewConfiguration.touchSlop * 0.4f

                    try {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Main)
                            val change = event.changes.firstOrNull { it.id == down.id }
                                ?: event.changes.firstOrNull()
                            if (change == null || !change.pressed) {
                                if (change != null) {
                                    lastPos = change.position
                                    change.consume()
                                    releasedCleanly = true
                                }
                                break
                            }
                            change.consume()
                            lastPos = change.position

                            val totalDx = lastPos.x - downPos.x
                            val currentUsable = (widthPxState.floatValue - thumbWidthPx).coerceAtLeast(1f)
                            if (!hasDragged && abs(totalDx) > dragSlop) {
                                hasDragged = true
                                isDragging = true
                                velocityX = 0f
                                lastDragUptimeMs = SystemClock.uptimeMillis()
                                lastMoveX = lastPos.x
                                dragNorm = normForPointerX(lastPos.x)
                                emitNorm(dragNorm)
                            } else if (hasDragged) {
                                val rawDragDeltaX = lastPos.x - lastMoveX
                                lastMoveX = lastPos.x
                                val now = SystemClock.uptimeMillis()
                                val dtMs = (now - lastDragUptimeMs).coerceAtLeast(1L)
                                val instantVx = rawDragDeltaX / (dtMs / 1000f)
                                velocityX = velocityX * 0.35f + instantVx * 0.65f
                                lastDragUptimeMs = now

                                val effectiveDeltaX = if (isRtlState.value) -rawDragDeltaX else rawDragDeltaX
                                dragNorm = (dragNorm + effectiveDeltaX / currentUsable).coerceIn(0f, 1f)
                                emitNorm(dragNorm)
                            }
                        }
                    } finally {
                        isDragging = false
                        isPressed = false
                        velocityX = 0f
                        if (!releasedCleanly) {
                            currentOnFinished?.invoke()
                        }
                    }

                    if (releasedCleanly && enabledState.value) {
                        if (!hasDragged) {
                            val nextNorm = normForPointerX(lastPos.x)
                            emitNorm(nextNorm)
                        }
                        currentOnFinished?.invoke()
                    }
                }
            },
        contentAlignment = Alignment.CenterStart
    ) {
        val captureBackdrop = isMorphActive && controlsStyle != GlassSurfaceStyle.SOLID
        // Backdrop layer capturing solid opaque backing + 6.dp track + active iOS Blue fill
        // so drawBackdrop never samples transparent pixels while refracting.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(SLIDER_CONTAINER_HEIGHT)
                .then(
                    if (captureBackdrop) Modifier.layerBackdrop(trackBackdrop)
                    else Modifier
                )
                .background(resolvedSurfaceColor),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(SLIDER_TRACK_HEIGHT)
                    .clip(CircleShape)
                    .background(trackUnfilledColor)
                    .drawBehind {
                        val w = size.width
                        if (w <= 0f) return@drawBehind
                        val usableW = (w - thumbWidthPx).coerceAtLeast(1f)

                        val rtl = isRtlState.value
                        val def = defaultNormState.value
                        if (def != null) {
                            val detentW = 2.dp.toPx()
                            val visualDef = if (rtl) 1f - def else def
                            val detentX = ((thumbHalfPx + usableW * visualDef) - 1.dp.toPx())
                                .coerceIn(0f, (w - detentW).coerceAtLeast(0f))
                            drawRect(
                                color = if (isDarkState.value) Color.White.copy(alpha = 0.22f)
                                else Color.Black.copy(alpha = 0.16f),
                                topLeft = Offset(detentX, 0f),
                                size = Size(detentW, size.height)
                            )
                        }

                        val norm = normState.value
                        if (norm > 0f) {
                            val fillW = (thumbHalfPx + usableW * norm).coerceIn(0f, w)
                            if (fillW > 0f) {
                                val r = size.height * 0.5f
                                val topLeftX = if (rtl) (w - fillW).coerceAtLeast(0f) else 0f
                                drawRoundRect(
                                    color = IosSliderBlue,
                                    topLeft = Offset(topLeftX, 0f),
                                    size = Size(fillW, size.height),
                                    cornerRadius = CornerRadius(r, r)
                                )
                            }
                        }
                    }
            )
        }

        // Unclipped sibling capsule thumb: white pill at rest, morphing smoothly into a
        // refractive Liquid Glass droplet with hydrodynamic velocity stretch while sliding.
        // Reads animation and norm states strictly inside offset/graphicsLayer/drawBackdrop phases.
        val thumbBaseModifier = Modifier
            .offset {
                val w = widthPxState.floatValue
                if (w <= 0f) {
                    IntOffset.Zero
                } else {
                    val usableW = (w - thumbWidthPx).coerceAtLeast(1f)
                    IntOffset(x = (usableW * normState.value).roundToInt(), y = 0)
                }
            }
            .width(SLIDER_THUMB_WIDTH)
            .height(SLIDER_THUMB_HEIGHT)
            .graphicsLayer {
                if (widthPxState.floatValue <= 0f) {
                    alpha = 0f
                    return@graphicsLayer
                }
                alpha = 1f
                val m = morphState.value
                val stretch = abs(velNormState.value) * 0.14f * m
                scaleX = lerpSliderFloat(1f, 1.15f, m) + stretch
                scaleY = lerpSliderFloat(1f, 1.15f, m) - stretch * 0.55f
            }

        if (captureBackdrop) {
            Box(
                modifier = thumbBaseModifier.drawBackdrop(
                    backdrop = trackBackdrop,
                    shape = { CircleShape },
                    effects = {
                        val m = morphState.value.coerceIn(0f, 1f)
                        vibrancy()
                        if (controlsStyleState.value == GlassSurfaceStyle.FROSTED) {
                            blur(8.dp.toPx())
                        } else {
                            val refH = 12.dp.toPx() * m
                            val refA = 20.dp.toPx() * m
                            if (refH > 0.01f && refA > 0.01f) {
                                lens(
                                    refractionHeight = refH,
                                    refractionAmount = refA,
                                    depthEffect = true,
                                    chromaticAberration = true
                                )
                            }
                        }
                    },
                    highlight = {
                        Highlight(
                            width = 0.75.dp,
                            alpha = 0.92f,
                            style = HighlightStyle.Default
                        )
                    },
                    shadow = {
                        val m = morphState.value.coerceIn(0f, 1f)
                        Shadow(
                            radius = (3f + 5f * m).dp,
                            offset = DpOffset(0.dp, 2.dp),
                            color = Color.Black.copy(alpha = lerpSliderFloat(0.16f, 0.22f, m))
                        )
                    },
                    onDrawSurface = {
                        val m = morphState.value.coerceIn(0f, 1f)
                        val targetAlpha = if (controlsStyleState.value == GlassSurfaceStyle.FROSTED) 0.56f else 0.06f
                        drawRect(
                            Color.White.copy(alpha = lerpSliderFloat(1f, targetAlpha, m))
                        )
                    }
                )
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
