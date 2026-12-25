package com.ios27.appstore.ui.components

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Multi-segment Liquid Glass sliding segmented control matching the `MB/s | KB/s`
 * switcher in [LimitDownloadSpeedScreen], with tap + drag interaction, spring slide
 * physics, refractive Liquid Glass droplet on press/drag, and exact LTR/RTL alignment.
 */
@Composable
fun IosLiquidGlassSegmentedControl(
    items: List<String>,
    selectedIndex: Int,
    onSelectIndex: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp = 40.dp,
    fontSize: TextUnit = if (items.size >= 4) 12.sp else 14.5.sp
) {
    if (items.isEmpty()) return

    val count = items.size
    val maxIdx = (count - 1).coerceAtLeast(1)
    val hasSelection = selectedIndex in items.indices
    val safeSelected = selectedIndex.coerceIn(0, count - 1)
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    fun toVisualSlot(index: Int): Int = if (isRtl) (count - 1 - index) else index
    fun toLogicalIndex(visualSlot: Int): Int = if (isRtl) (count - 1 - visualSlot) else visualSlot

    val glassConfig = LocalLiquidGlassConfig.current
    val controlsStyle = glassConfig.controlsStyle
    val controlsStyleState = rememberUpdatedState(controlsStyle)
    val isDark = LocalAppColors.current.isDark
    val density = LocalDensity.current
    val synced = resolveRoleSurfaceTuning(
        glassConfig = glassConfig,
        sectionStyle = controlsStyle,
        role = GlassSurfaceRole.CONTROL_SWITCH,
        isDark = isDark
    )
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val segmentBackdrop = rememberLayerBackdrop()

    val trackColor = if (isDark) Color(0xFF2C2C2E) else Color(0xFFE5E5EA)
    val trackRimColor = if (isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.06f)

    val dropletPosition = remember(count, isRtl) {
        Animatable(toVisualSlot(safeSelected).toFloat())
    }
    var isPressed by remember { mutableStateOf(false) }
    var isDragging by remember { mutableStateOf(false) }
    var velocityX by remember { mutableFloatStateOf(0f) }
    var lastDragUptimeMs by remember { mutableLongStateOf(0L) }

    val springSpec = remember { spring<Float>(dampingRatio = 0.78f, stiffness = 460f) }
    val currentSelectedIndex by rememberUpdatedState(safeSelected)
    val currentEnabled by rememberUpdatedState(enabled)
    val currentOnSelect by rememberUpdatedState(onSelectIndex)
    val currentIsRtl by rememberUpdatedState(isRtl)

    LaunchedEffect(safeSelected, isDragging, isRtl) {
        if (!isDragging) {
            dropletPosition.animateTo(
                targetValue = toVisualSlot(safeSelected).toFloat(),
                animationSpec = springSpec
            )
        }
    }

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

    val morphProgress by animateFloatAsState(
        targetValue = if ((isPressed || isDragging) && enabled) 1f else 0f,
        animationSpec = springSpec,
        label = "segSwitchMorph"
    )
    val animatedVelNorm by animateFloatAsState(
        targetValue = (velocityX / 1200f).coerceIn(-1f, 1f),
        animationSpec = springSpec,
        label = "segSwitchVelNorm"
    )

    BoxWithConstraints(
        modifier = modifier.height(height)
    ) {
        val inset = 3.dp
        val slotWidth = (maxWidth - inset * 2) / count.toFloat()
        val pillHeight = maxHeight - inset * 2
        val insetPx = with(density) { inset.toPx() }
        val slotWidthPx = with(density) { slotWidth.toPx() }
        val pos = dropletPosition.value.coerceIn(0f, maxIdx.toFloat())
        val activeVisualSlot = pos.roundToInt().coerceIn(0, count - 1)
        val activeLogicalIndex = toLogicalIndex(activeVisualSlot)

        val isLiquidGlass = controlsStyle == GlassSurfaceStyle.LIQUID_GLASS
        val isFrosted = controlsStyle == GlassSurfaceStyle.FROSTED
        val captureBackdrop = morphProgress > 0.01f && isLiquidGlass

        // Layer 1: Track + labels captured into segmentBackdrop during Liquid Glass morph.
        Box(
            modifier = Modifier
                .matchParentSize()
                .clip(CircleShape)
                .then(
                    if (captureBackdrop) Modifier.layerBackdrop(segmentBackdrop) else Modifier
                )
                .background(trackColor)
                .border(0.5.dp, trackRimColor, CircleShape)
        ) {
            // Resting pill thumb (and Frosted/Solid fallback) anchored to physical TopLeft for exact LTR/RTL math.
            if (!captureBackdrop && (hasSelection || isDragging || isPressed)) {
                val pillFillColor = if (isFrosted) {
                    Color.White.copy(alpha = if (isDark) 0.20f else 0.85f)
                } else {
                    if (isDark) Color(0xFF48484A) else Color.White
                }
                val pillRimColor = Color.White.copy(alpha = if (isDark) 0.28f else 0.95f)
                Box(
                    modifier = Modifier
                        .align(AbsoluteAlignment.TopLeft)
                        .graphicsLayer {
                            val stretch = abs(animatedVelNorm) * 0.03f * morphProgress
                            translationX = insetPx + slotWidthPx * pos
                            translationY = insetPx
                            if (controlsStyleState.value != GlassSurfaceStyle.LIQUID_GLASS && morphProgress > 0.01f) {
                                scaleX = (1f + 0.04f * morphProgress + stretch).coerceIn(1f, 1.07f)
                                scaleY = (1f - stretch * 1.4f).coerceIn(0.95f, 1.0f)
                            }
                        }
                        .width(slotWidth)
                        .height(pillHeight)
                        .shadow(
                            elevation = if ((isFrosted && isDark) || (synced != null && !synced.dropShadow)) 0.dp else 2.dp,
                            shape = CircleShape,
                            clip = false,
                            ambientColor = synced?.shadowColor ?: Color.Black.copy(alpha = if (isDark) 0.30f else 0.14f),
                            spotColor = synced?.shadowColor ?: Color.Black.copy(alpha = if (isDark) 0.30f else 0.14f)
                        )
                        .clip(CircleShape)
                        .background(color = pillFillColor, shape = CircleShape)
                        .then(
                            if (isFrosted && (synced == null || synced.edgeHighlight)) {
                                Modifier.border(0.75.dp, pillRimColor, CircleShape)
                            } else {
                                Modifier
                            }
                        )
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(inset),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items.forEachIndexed { index, label ->
                    val isSelected = (hasSelection || isDragging || isPressed) && index == activeLogicalIndex
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .semantics {
                                role = Role.Tab
                                selected = hasSelection && index == safeSelected
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            fontSize = fontSize,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = if (count >= 4) 4.dp else 6.dp)
                        )
                    }
                }
            }
        }

        // Layer 2: Crystal-clear refractive Liquid Glass droplet overlaid on press/drag.
        if (captureBackdrop) {
            Box(
                modifier = Modifier
                    .align(AbsoluteAlignment.TopLeft)
                    .graphicsLayer {
                        val stretch = abs(animatedVelNorm) * 0.03f * morphProgress
                        translationX = insetPx + slotWidthPx * pos
                        translationY = insetPx
                        scaleX = (1f + 0.04f * morphProgress + stretch).coerceIn(1f, 1.07f)
                        scaleY = (1f - stretch * 1.4f).coerceIn(0.95f, 1.0f)
                    }
                    .width(slotWidth)
                    .height(pillHeight)
                    .drawBackdrop(
                        backdrop = segmentBackdrop,
                        shape = { CircleShape },
                        effects = {
                            if (synced == null || synced.vibrancy) {
                                vibrancy()
                            }
                            if (synced != null) {
                                val effBlurPx = synced.blurRadiusDp.dp.toPx()
                                if (effBlurPx > 0.5f) {
                                    blur(effBlurPx)
                                }
                                val (lensH, lensA) = synced.clampLensForSize(
                                    minDimensionPx = minOf(size.width, size.height),
                                    density = density.density
                                )
                                val scaledH = lensH * morphProgress
                                val scaledA = lensA * morphProgress
                                if (scaledH >= 0.75f && scaledA >= 0.75f) {
                                    lens(
                                        refractionHeight = scaledH,
                                        refractionAmount = scaledA,
                                        depthEffect = synced.depthEffect,
                                        chromaticAberration = synced.chromaticAberration
                                    )
                                }
                            } else if (controlsStyleState.value == GlassSurfaceStyle.FROSTED) {
                                blur(8.dp.toPx())
                            } else {
                                lens(
                                    refractionHeight = 10.dp.toPx() * morphProgress,
                                    refractionAmount = 16.dp.toPx() * morphProgress,
                                    depthEffect = true,
                                    chromaticAberration = true
                                )
                            }
                        },
                        highlight = {
                            if (synced == null || synced.edgeHighlight) {
                                Highlight(
                                    width = 0.75.dp,
                                    alpha = synced?.highlightAlpha ?: 0.90f,
                                    style = HighlightStyle.Default
                                )
                            } else {
                                null
                            }
                        },
                        shadow = {
                            if (synced == null || synced.dropShadow) {
                                Shadow(
                                    radius = 6.dp,
                                    offset = DpOffset(0.dp, 2.dp),
                                    color = synced?.shadowColor ?: Color.Black.copy(alpha = if (isDark) 0.28f else 0.15f)
                                )
                            } else {
                                null
                            }
                        },
                        onDrawSurface = {
                            if (synced != null) {
                                drawRect(synced.surfaceColor.copy(alpha = synced.surfaceColor.alpha * morphProgress))
                            } else {
                                val surfaceAlpha = if (controlsStyleState.value == GlassSurfaceStyle.FROSTED) {
                                    (if (isDark) 0.24f else 0.56f) * morphProgress
                                } else {
                                    (if (isDark) 0.10f else 0.18f) * morphProgress
                                }
                                drawRect(Color.White.copy(alpha = surfaceAlpha))
                            }
                        }
                    )
            )
        }

        // Unified tap & horizontal drag pointer overlay.
        Box(
            modifier = Modifier
                .matchParentSize()
                .pointerInput(enabled, slotWidthPx, insetPx, count, isRtl) {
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
                        velocityX = 0f
                        lastDragUptimeMs = SystemClock.uptimeMillis()

                        val rtl = currentIsRtl
                        var lastHapticSlot = if (rtl) (count - 1 - currentSelectedIndex) else currentSelectedIndex
                        val dragSlop = viewConfiguration.touchSlop * 0.4f
                        val safeSlotWidth = slotWidthPx.coerceAtLeast(1f)
                        val startNorm = ((downPos.x - insetPx - safeSlotWidth * 0.5f) / safeSlotWidth)
                            .coerceIn(0f, maxIdx.toFloat())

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
                                if (!hasDragged && abs(totalDx) > dragSlop) {
                                    hasDragged = true
                                    isDragging = true
                                    velocityX = 0f
                                    lastDragUptimeMs = SystemClock.uptimeMillis()
                                    lastMoveX = lastPos.x
                                    val initPos = (startNorm + totalDx / safeSlotWidth)
                                        .coerceIn(0f, maxIdx.toFloat())
                                    val hovered = initPos.roundToInt().coerceIn(0, count - 1)
                                    if (hovered != lastHapticSlot) {
                                        lastHapticSlot = hovered
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                        dropletPosition.snapTo(initPos)
                                    }
                                } else if (hasDragged) {
                                    val dragDeltaX = lastPos.x - lastMoveX
                                    lastMoveX = lastPos.x
                                    val now = SystemClock.uptimeMillis()
                                    val dtMs = (now - lastDragUptimeMs).coerceAtLeast(1L)
                                    val instantVx = dragDeltaX / (dtMs / 1000f)
                                    velocityX = velocityX * 0.35f + instantVx * 0.65f
                                    lastDragUptimeMs = now

                                    val nextPos = (dropletPosition.value + dragDeltaX / safeSlotWidth)
                                        .coerceIn(0f, maxIdx.toFloat())
                                    val hovered = nextPos.roundToInt().coerceIn(0, count - 1)
                                    if (hovered != lastHapticSlot) {
                                        lastHapticSlot = hovered
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                        dropletPosition.snapTo(nextPos)
                                    }
                                }
                            }
                        } finally {
                            isDragging = false
                            isPressed = false
                            velocityX = 0f
                            if (!releasedCleanly) {
                                val revertSlot = if (rtl) (count - 1 - currentSelectedIndex) else currentSelectedIndex
                                scope.launch { dropletPosition.animateTo(revertSlot.toFloat(), springSpec) }
                            }
                        }

                        if (releasedCleanly && currentEnabled) {
                            val targetVisualSlot = if (!hasDragged) {
                                ((lastPos.x - insetPx) / safeSlotWidth).toInt().coerceIn(0, count - 1)
                            } else {
                                dropletPosition.value.roundToInt().coerceIn(0, count - 1)
                            }
                            val targetLogicalIndex = if (rtl) (count - 1 - targetVisualSlot) else targetVisualSlot
                            scope.launch {
                                dropletPosition.animateTo(targetVisualSlot.toFloat(), springSpec)
                            }
                            if (targetLogicalIndex != currentSelectedIndex) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                currentOnSelect(targetLogicalIndex)
                            }
                        }
                    }
                }
        )
    }
}
