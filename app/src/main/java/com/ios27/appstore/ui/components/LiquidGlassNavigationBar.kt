@file:Suppress("unused")

package com.ios27.appstore.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ios27.appstore.R
import com.ios27.appstore.data.settings.AppTab
import com.ios27.appstore.data.settings.LiquidGlassNavBarConfig
import com.ios27.appstore.data.settings.NavBarDisplayMode
import com.ios27.appstore.data.settings.NavBarGlassStyle
import com.ios27.appstore.ui.theme.AppTypography
import com.ios27.appstore.ui.theme.LocalAppColors
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.highlight.HighlightStyle
import com.kyant.backdrop.shadow.Shadow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/* ========================================================================== *
 * LiquidGlassNavigationBar — Kyant0 LiquidBottomTabs + iOS 58.dp sleek pill.
 *
 * - 100% zero-recomposition 120Hz drag/glide: all live motion (`centerX`,
 *   `expandProgress`, `velNorm`, `jellyX/Y`, tab highlight alpha/scale) is
 *   computed & read strictly inside `Modifier.graphicsLayer`, `Modifier.layout`,
 *   `drawBackdrop`, and draw scopes — zero per-frame `@Composable` recomposition.
 * - Independent of `Interactive Drag Physics` (always draggable across all
 *   4 bar styles: LIQUID, FROSTED, CLEAR, SOLID).
 * - LIQUID / CLEAR: Layer 1 (captured into `tabsBackdrop` ONLY when LIQUID or
 *   CLEAR + `liquidSelection`) contains the ALREADY-BLURRED bar surface plus
 *   the single foreground `NavTab` row; Layer 2 renders directly on top inside
 *   coordinate-locked `(fillMaxSize(), scale = 1f)` bounds, sampling ONLY
 *   `tabsBackdrop` inside a single continuous droplet with `lens` refraction,
 *   `chromaticAberration` RGB split, and Fresnel rim — never raw `screenBackdrop`.
 * - FROSTED: sleek translucent pill clipped strictly to `CircleShape` (zero
 *   square box, zero `tabsBackdrop` capture) behind crisp foreground icons.
 * - SOLID: opaque elevated iOS pill locked inside `barHeight - 8.dp`
 *   (`scaleY = 1f` strictly), behind crisp foreground icons, zero GPU blur.
 * ========================================================================== */

private const val TAB_COUNT = 5
private val OUTER_CONTAINER_HEIGHT = 88.dp
private val OUTER_BAR_HEIGHT = 58.dp
private val INNER_HORIZONTAL_PADDING = 4.dp
private val IDLE_CAPSULE_HEIGHT = OUTER_BAR_HEIGHT - 8.dp // 50.dp
private val ACTIVE_DROPLET_HEIGHT = 68.dp
private val MAX_JELLY_NUDGE_X = 8.dp
private val MAX_JELLY_NUDGE_Y = 3.dp
private val ACTIVE_TINT_BLUE = Color(0xFF007AFF)

private fun lerpFloat(a: Float, b: Float, t: Float): Float = a + (b - a) * t

/** Smooth C1 asymptotic saturation strictly within [-limit, +limit]. */
private fun softLimit(value: Float, limit: Float, scale: Float): Float {
    if (limit <= 0f || scale <= 0f) return 0f
    val normalized = value / scale
    return limit * (normalized / (1f + abs(normalized)))
}

/** Ensures [tabOrder] always maps safely to 5 distinct [AppTab] entries. */
private fun normalizeTabOrder(tabOrder: List<AppTab>): List<AppTab> {
    val result = ArrayList<AppTab>(TAB_COUNT)
    val seen = HashSet<AppTab>(TAB_COUNT)
    for (tab in tabOrder) {
        if (seen.add(tab)) {
            result.add(tab)
            if (result.size == TAB_COUNT) return result
        }
    }
    for (fallback in AppTab.DefaultOrder) {
        if (seen.add(fallback)) {
            result.add(fallback)
            if (result.size == TAB_COUNT) break
        }
    }
    return result
}

private fun nearestTabIndex(x: Float, centers: FloatArray): Int {
    var bestIndex = 0
    var bestDist = Float.MAX_VALUE
    for (i in 0 until TAB_COUNT) {
        val dist = abs(x - centers[i])
        if (dist < bestDist) {
            bestDist = dist
            bestIndex = i
        }
    }
    return bestIndex
}

private fun computeContinuousIndex(
    centerX: Float,
    centers: FloatArray,
    allMeasured: Boolean,
    fallbackIndex: Int
): Float {
    if (!allMeasured) return fallbackIndex.toFloat()
    val first = centers[0]
    val last = centers[TAB_COUNT - 1]
    val ascending = last >= first
    if (ascending) {
        if (centerX <= first) return 0f
        if (centerX >= last) return (TAB_COUNT - 1).toFloat()
    } else {
        if (centerX >= first) return 0f
        if (centerX <= last) return (TAB_COUNT - 1).toFloat()
    }
    for (i in 0 until TAB_COUNT - 1) {
        val c0 = centers[i]
        val c1 = centers[i + 1]
        if (c0 == c1) continue
        val segMin = minOf(c0, c1)
        val segMax = maxOf(c0, c1)
        if (centerX in segMin..segMax) {
            val frac = (centerX - c0) / (c1 - c0)
            return (i + frac).coerceIn(0f, (TAB_COUNT - 1).toFloat())
        }
    }
    return fallbackIndex.toFloat()
}

/**
 * Self-contained 120Hz critically-damped physics driver holding all live droplet
 * state in primitive [mutableFloatStateOf] slots read strictly during graphics/draw passes.
 */
private class NavBarPhysicsController(
    private val scope: CoroutineScope
) {
    val centerXState = mutableFloatStateOf(0f)
    val expandState = mutableFloatStateOf(0f)
    val velNormState = mutableFloatStateOf(0f)
    val jellyXState = mutableFloatStateOf(0f)
    val jellyYState = mutableFloatStateOf(0f)
    val flightDirState = mutableFloatStateOf(0f)
    val arrivalSlotState = mutableIntStateOf(-1)
    val arrivalNonceState = mutableIntStateOf(0)

    val tabCenters = FloatArray(TAB_COUNT)
    val tabWidths = FloatArray(TAB_COUNT)

    var allMeasured: Boolean = false
    var hasSnappedInitial: Boolean = false
    var barWidthPx: Float = 0f
    var activeIndex: Int = 0
    var liquidSelection: Boolean = true
    var styleMode: NavBarGlassStyle = NavBarGlassStyle.LIQUID

    var isPointerDown: Boolean = false
    var isGlidingToInitialTouch: Boolean = false
    var hasMovedDuringGesture: Boolean = false
    var isFlightActive: Boolean = false
    var pendingArrivalSlot: Int = -1

    var targetCenterX: Float = 0f
    var targetJellyX: Float = 0f
    var targetJellyY: Float = 0f

    private var velX: Float = 0f
    private var expandVel: Float = 0f
    private var jellyVelX: Float = 0f
    private var jellyVelY: Float = 0f
    private var filteredVelNorm: Float = 0f
    private var tickerJob: Job? = null

    fun snapInitialIfReady() {
        if (!allMeasured || hasSnappedInitial) return
        val c = tabCenters[activeIndex]
        centerXState.floatValue = c
        targetCenterX = c
        expandState.floatValue = 0f
        velX = 0f
        expandVel = 0f
        jellyXState.floatValue = 0f
        jellyYState.floatValue = 0f
        velNormState.floatValue = 0f
        hasSnappedInitial = true
    }

    fun onExternalActiveIndexChanged(newIndex: Int) {
        activeIndex = newIndex
        if (!allMeasured) return
        if (!hasSnappedInitial) {
            snapInitialIfReady()
            return
        }
        val destX = tabCenters[newIndex]
        if (!isPointerDown && abs(centerXState.floatValue - destX) > 3f) {
            flightDirState.floatValue = if (destX >= centerXState.floatValue) 1f else -1f
            targetCenterX = destX
            isFlightActive = abs(destX - centerXState.floatValue) > 10f
            pendingArrivalSlot = newIndex
            wake()
        } else if (!isPointerDown) {
            targetCenterX = destX
            wake()
        }
    }

    fun onDown(rawX: Float, startedSlot: Int) {
        if (!allMeasured) return
        val minC = minOf(tabCenters[0], tabCenters[TAB_COUNT - 1])
        val maxC = maxOf(tabCenters[0], tabCenters[TAB_COUNT - 1])
        val clampedX = rawX.coerceIn(minC, maxC)
        val touchedSlot = nearestTabIndex(clampedX, tabCenters)

        isPointerDown = true
        hasMovedDuringGesture = false
        isGlidingToInitialTouch = touchedSlot != startedSlot
        isFlightActive = false
        pendingArrivalSlot = -1
        targetCenterX = clampedX
        flightDirState.floatValue = if (clampedX >= centerXState.floatValue) 1f else -1f
        targetJellyX = 0f
        targetJellyY = 0f
        wake()
    }

    fun onPointerMove(
        rawX: Float,
        dragDyTotal: Float,
        maxJellyXPx: Float,
        maxJellyYPx: Float,
        verticalScalePx: Float
    ) {
        if (!allMeasured) return
        val minC = minOf(tabCenters[0], tabCenters[TAB_COUNT - 1])
        val maxC = maxOf(tabCenters[0], tabCenters[TAB_COUNT - 1])
        val clampedX = rawX.coerceIn(minC, maxC)
        hasMovedDuringGesture = true
        targetCenterX = clampedX
        if (abs(centerXState.floatValue - clampedX) <= 14f) {
            isGlidingToInitialTouch = false
        }
        val w = barWidthPx.coerceAtLeast(1f)
        targetJellyX = softLimit(rawX - w * 0.5f, maxJellyXPx, scale = w * 0.45f)
        targetJellyY = softLimit(dragDyTotal, maxJellyYPx, scale = verticalScalePx)
        wake()
    }

    fun onUpOrCancel(commitSlot: Int) {
        isPointerDown = false
        isGlidingToInitialTouch = false
        targetJellyX = 0f
        targetJellyY = 0f
        if (!allMeasured) return

        val destX = tabCenters[commitSlot]
        flightDirState.floatValue = if (destX >= centerXState.floatValue) 1f else -1f
        targetCenterX = destX
        isFlightActive = abs(destX - centerXState.floatValue) > 10f
        pendingArrivalSlot = commitSlot
        wake()
    }

    private fun wake() {
        if (tickerJob?.isActive == true) return
        tickerJob = scope.launch {
            var lastNanos = -1L
            while (isActive) {
                var shouldContinue = false
                withFrameNanos { frameNanos ->
                    val rawDt = if (lastNanos < 0L) 1f / 120f else (frameNanos - lastNanos) / 1_000_000_000f
                    lastNanos = frameNanos
                    val dt = rawDt.coerceIn(0.001f, 0.032f)
                    shouldContinue = stepPhysics(dt)
                }
                if (!shouldContinue) {
                    tickerJob = null
                    break
                }
            }
        }
    }

    private fun stepSpring(
        value: Float,
        velocity: Float,
        target: Float,
        stiffness: Float,
        dampingRatio: Float,
        dt: Float
    ): Pair<Float, Float> {
        val omega = sqrt(stiffness)
        val c = 2f * dampingRatio * omega
        var x = value
        var v = velocity
        val subDt = dt * 0.5f
        for (step in 0 until 2) {
            val acc = stiffness * (target - x) - c * v
            v += acc * subDt
            x += v * subDt
        }
        return x to v
    }

    private fun stepPhysics(dt: Float): Boolean {
        val distToTarget = abs(targetCenterX - centerXState.floatValue)
        if (distToTarget <= 12f) {
            isGlidingToInitialTouch = false
        }

        // Critically-damped X spring: glides smoothly on initial press-and-hold of another tab,
        // then tracks the active finger tightly from pixel 1 with zero touchSlop discontinuity.
        val xStiffness = when {
            isPointerDown && !isGlidingToInitialTouch -> 1250f
            isPointerDown -> 620f
            else -> 540f
        }
        val xDamping = when {
            isPointerDown && !isGlidingToInitialTouch -> 0.90f
            isPointerDown -> 0.84f
            else -> 0.80f
        }
        val (nextX, nextVx) = stepSpring(
            value = centerXState.floatValue,
            velocity = velX,
            target = targetCenterX,
            stiffness = xStiffness,
            dampingRatio = xDamping,
            dt = dt
        )
        centerXState.floatValue = nextX
        velX = nextVx

        // Keep liquid droplet inflated across flight until arriving near target slot.
        if (isFlightActive && abs(targetCenterX - nextX) <= 10f) {
            isFlightActive = false
            if (pendingArrivalSlot >= 0) {
                arrivalSlotState.intValue = pendingArrivalSlot
                arrivalNonceState.intValue = arrivalNonceState.intValue + 1
                pendingArrivalSlot = -1
            }
        } else if (!isPointerDown && !isFlightActive && pendingArrivalSlot >= 0 && abs(targetCenterX - nextX) <= 10f) {
            arrivalSlotState.intValue = pendingArrivalSlot
            arrivalNonceState.intValue = arrivalNonceState.intValue + 1
            pendingArrivalSlot = -1
        }

        val allowExpand = liquidSelection && styleMode != NavBarGlassStyle.SOLID
        val targetExpand = if (allowExpand && (isPointerDown || isFlightActive)) 1f else 0f
        val (nextExpand, nextExpandVel) = stepSpring(
            value = expandState.floatValue,
            velocity = expandVel,
            target = targetExpand,
            stiffness = if (targetExpand > 0.5f) 520f else 360f,
            dampingRatio = if (targetExpand > 0.5f) 0.72f else 0.76f,
            dt = dt
        )
        expandState.floatValue = nextExpand.coerceIn(0f, 1.15f)
        expandVel = nextExpandVel

        // 2D elastic bar jelly nudge
        val (nextJx, nextJvx) = stepSpring(
            value = jellyXState.floatValue,
            velocity = jellyVelX,
            target = targetJellyX,
            stiffness = if (isPointerDown) 680f else 340f,
            dampingRatio = if (isPointerDown) 0.84f else 0.65f,
            dt = dt
        )
        jellyXState.floatValue = nextJx
        jellyVelX = nextJvx

        val (nextJy, nextJvy) = stepSpring(
            value = jellyYState.floatValue,
            velocity = jellyVelY,
            target = targetJellyY,
            stiffness = if (isPointerDown) 680f else 340f,
            dampingRatio = if (isPointerDown) 0.84f else 0.65f,
            dt = dt
        )
        jellyYState.floatValue = nextJy
        jellyVelY = nextJvy

        // Smooth velocity-driven stretch without spiking abruptly on single fast touch samples
        val rawVelNorm = (nextVx / 2100f).coerceIn(-1f, 1f)
        val alphaVel = (1f - kotlin.math.exp(-dt * 22f)).coerceIn(0.15f, 1f)
        filteredVelNorm += (rawVelNorm - filteredVelNorm) * alphaVel
        if (!isPointerDown && abs(nextVx) < 4f && abs(filteredVelNorm) < 0.005f) {
            filteredVelNorm = 0f
        }
        velNormState.floatValue = filteredVelNorm

        val xSettled = abs(targetCenterX - nextX) < 0.15f && abs(nextVx) < 2f
        val expandSettled = abs(targetExpand - expandState.floatValue) < 0.002f && abs(nextExpandVel) < 0.01f
        val jellySettled = abs(targetJellyX - nextJx) < 0.1f && abs(nextJvx) < 2f &&
            abs(targetJellyY - nextJy) < 0.1f && abs(nextJvy) < 2f
        val velSettled = abs(filteredVelNorm) < 0.004f

        if (!isPointerDown && !isFlightActive && xSettled && expandSettled && jellySettled && velSettled) {
            centerXState.floatValue = targetCenterX
            velX = 0f
            expandState.floatValue = targetExpand
            expandVel = 0f
            jellyXState.floatValue = 0f
            jellyYState.floatValue = 0f
            jellyVelX = 0f
            jellyVelY = 0f
            velNormState.floatValue = 0f
            return false
        }
        return true
    }
}

@Composable
fun LiquidGlassNavigationBar(
    selectedTab: Int,
    searchActive: Boolean,
    onTab: (Int) -> Unit,
    collapsed: Boolean,
    screenBackdrop: Backdrop,
    modifier: Modifier = Modifier,
    navBarConfig: LiquidGlassNavBarConfig = LiquidGlassNavBarConfig.Default,
    tabOrder: List<AppTab> = AppTab.DefaultOrder
) {
    LiquidGlassNavigationBarContent(
        selectedTab = selectedTab,
        searchActive = searchActive,
        onTab = onTab,
        collapsed = collapsed,
        screenBackdrop = screenBackdrop,
        modifier = modifier,
        navBarConfig = navBarConfig,
        tabOrder = tabOrder,
        interactive = true
    )
}

@Composable
private fun LiquidGlassNavigationBarContent(
    selectedTab: Int,
    searchActive: Boolean,
    onTab: (Int) -> Unit,
    @Suppress("UNUSED_PARAMETER") collapsed: Boolean,
    screenBackdrop: Backdrop,
    modifier: Modifier = Modifier,
    navBarConfig: LiquidGlassNavBarConfig = LiquidGlassNavBarConfig.Default,
    tabOrder: List<AppTab> = AppTab.DefaultOrder,
    interactive: Boolean = true
) {
    val colors = LocalAppColors.current
    val isDark = colors.isDark
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    val configState = rememberUpdatedState(navBarConfig)
    val isDarkState = rememberUpdatedState(isDark)

    // Captures the already-blurred bar surface + single NavTab row ONLY for LIQUID/CLEAR + liquidSelection.
    val tabsBackdrop = rememberLayerBackdrop()

    val orderedTabs = remember(tabOrder) { normalizeTabOrder(tabOrder) }
    val activeTabId = if (searchActive) AppTab.SEARCH.id else selectedTab.coerceIn(0, 4)
    val activeIndex = orderedTabs.indexOfFirst { it.id == activeTabId }.coerceAtLeast(0)

    val inactiveTint = if (navBarConfig.defaultIconColor) {
        Color(0xFF8E8E93)
    } else {
        if (isDark) Color(0xFFF5F5F7) else Color(0xFF1C1C1E)
    }
    val activeTint = ACTIVE_TINT_BLUE

    val effectiveTintAlpha = when (navBarConfig.styleMode) {
        NavBarGlassStyle.LIQUID -> navBarConfig.tintOpacity.coerceIn(0f, 1f)
        NavBarGlassStyle.FROSTED -> navBarConfig.tintOpacity.coerceIn(0f, 1f).coerceAtLeast(0.42f)
        NavBarGlassStyle.CLEAR -> navBarConfig.tintOpacity.coerceIn(0f, 1f) * 0.45f
        NavBarGlassStyle.SOLID -> 1f
    }

    val glassSurfaceColor = when (navBarConfig.styleMode) {
        NavBarGlassStyle.SOLID -> {
            val t = navBarConfig.tintOpacity.coerceIn(0f, 1f)
            if (isDark) lerp(Color(0xFF1C1C1E), Color(0xFF2C2C2E), t)
            else lerp(Color(0xFFE9E9EE), Color(0xFFF2F2F7), t)
        }
        else -> {
            if (isDark) {
                val base = lerp(Color(0xFF48484C), Color(0xFF1C1C1E), effectiveTintAlpha)
                base.copy(alpha = (effectiveTintAlpha * 0.92f).coerceIn(0f, 0.94f))
            } else {
                Color.White.copy(alpha = (effectiveTintAlpha * 0.94f).coerceIn(0f, 0.94f))
            }
        }
    }

    val idlePillTint = when {
        navBarConfig.styleMode == NavBarGlassStyle.SOLID ->
            if (isDark) Color(0xFF3A3A3C) else Color(0xFFFFFFFF)
        navBarConfig.styleMode == NavBarGlassStyle.FROSTED ->
            if (isDark) Color.White.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.72f)
        !isDark && effectiveTintAlpha > 0.50f ->
            lerp(
                Color.White.copy(alpha = 0.42f),
                Color(0xFF767680).copy(alpha = 0.14f),
                ((effectiveTintAlpha - 0.50f) / 0.50f).coerceIn(0f, 1f)
            )
        isDark -> Color.White.copy(alpha = 0.16f)
        else -> Color.White.copy(alpha = 0.38f)
    }

    val resolvedDisplayMode = when (navBarConfig.displayMode) {
        NavBarDisplayMode.AUTO -> NavBarDisplayMode.ICONS_AND_LABELS
        else -> navBarConfig.displayMode
    }
    val outerBarHeight = when (resolvedDisplayMode) {
        NavBarDisplayMode.ICONS_AND_LABELS -> OUTER_BAR_HEIGHT
        NavBarDisplayMode.ICONS_ONLY -> 50.dp
        NavBarDisplayMode.LABELS_ONLY, NavBarDisplayMode.AUTO -> 46.dp
    }
    val outerContainerHeight = outerBarHeight + 30.dp
    val idleCapsuleHeight = outerBarHeight - 8.dp
    val activeDropletHeight = outerBarHeight + 10.dp

    val innerPadPx = with(density) { INNER_HORIZONTAL_PADDING.toPx() }
    val maxJellyXPx = with(density) { MAX_JELLY_NUDGE_X.toPx() }
    val maxJellyYPx = with(density) { MAX_JELLY_NUDGE_Y.toPx() }
    val verticalJellyScalePx = with(density) { 36.dp.toPx() }
    val idleHeightPx = with(density) { idleCapsuleHeight.toPx() }
    val activeHeightPx = with(density) { activeDropletHeight.toPx() }

    val physics = remember(scope) { NavBarPhysicsController(scope) }
    var barWidthPx by remember { mutableFloatStateOf(0f) }
    var slotWidthPx by remember { mutableFloatStateOf(0f) }
    var allMeasured by remember { mutableStateOf(false) }

    SideEffect {
        physics.liquidSelection = navBarConfig.liquidSelection
        physics.styleMode = navBarConfig.styleMode
        physics.barWidthPx = barWidthPx
    }

    LaunchedEffect(allMeasured, activeIndex) {
        if (!allMeasured) return@LaunchedEffect
        physics.onExternalActiveIndexChanged(activeIndex)
    }

    val currentOrderedTabs by rememberUpdatedState(orderedTabs)
    val currentOnTab by rememberUpdatedState(onTab)

    val slotWidthDp: Dp = with(density) { slotWidthPx.toDp() }
    val idleWidth = (slotWidthDp - 2.dp).coerceAtLeast(48.dp)
    val activeBaseWidth = (slotWidthDp + 16.dp).coerceAtLeast(idleWidth)
    val idleWidthPx = with(density) { idleWidth.toPx() }
    val activeWidthPx = with(density) { activeBaseWidth.toPx() }

    val isSolidMode = navBarConfig.styleMode == NavBarGlassStyle.SOLID
    val isFrostedMode = navBarConfig.styleMode == NavBarGlassStyle.FROSTED
    val isLiquidLensMode = !isSolidMode && !isFrostedMode
    val isDropletActive by remember(isLiquidLensMode, navBarConfig.liquidSelection) {
        derivedStateOf {
            isLiquidLensMode && navBarConfig.liquidSelection && physics.expandState.floatValue > 0.001f
        }
    }

    // Unclipped outer canvas: overflowing LIQUID/CLEAR droplet never clips.
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(outerContainerHeight)
            .graphicsLayer { clip = false },
        contentAlignment = Alignment.Center
    ) {
        val barSurfaceTransformModifier = Modifier.graphicsLayer {
            clip = false
            val expand = physics.expandState.floatValue
            val flightNudgePx = if (physics.isFlightActive) {
                physics.flightDirState.floatValue * 4.dp.toPx() * expand.coerceIn(0f, 1f)
            } else {
                0f
            }
            val offsetPx = physics.jellyXState.floatValue + flightNudgePx
            translationX = offsetPx
            translationY = if (isSolidMode) 0f else physics.jellyYState.floatValue
            if (!isSolidMode) {
                val stretchX = if (barWidthPx > 0f) {
                    (abs(offsetPx) / barWidthPx).coerceAtMost(0.35f) * 0.05f
                } else 0f
                scaleX = 1f + stretchX + 0.016f * expand
                scaleY = 1f - 0.008f * expand
            }
        }

        // Strict 1:1 translation-only jelly transform shared identically by NavTab row (Layer 1)
        // and the refractive droplet container (Layer 2) so tabsBackdrop stays pixel-locked.
        val translationSyncModifier = Modifier.graphicsLayer {
            clip = false
            val expand = physics.expandState.floatValue
            val flightNudgePx = if (physics.isFlightActive) {
                physics.flightDirState.floatValue * 4.dp.toPx() * expand.coerceIn(0f, 1f)
            } else {
                0f
            }
            translationX = physics.jellyXState.floatValue + flightNudgePx
            translationY = if (isSolidMode) 0f else physics.jellyYState.floatValue
        }

        // Soft perimeter luminous glow behind floating 58.dp pill (kept OUTSIDE `tabsBackdrop`
        // so the +14.dp vertical bleed region stays purely transparent outside the bar pill).
        if (navBarConfig.glassGlow && !isSolidMode) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
                    .height(outerBarHeight + 24.dp)
                    .then(barSurfaceTransformModifier)
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            ) {
                val padPx = 12.dp.toPx()
                val pillW = (size.width - padPx * 2f).coerceAtLeast(1f)
                val pillH = outerBarHeight.toPx()
                val corner = pillH / 2f
                val glowBase = if (isDark) Color(0xFFE8F1FF) else Color.White
                val alphaScale = if (isDark) 1f else 1.45f
                val rings = listOf(
                    9.dp to 0.045f,
                    6.dp to 0.075f,
                    3.dp to 0.115f,
                    1.2.dp to 0.165f
                )
                for ((expandDp, baseAlpha) in rings) {
                    val e = expandDp.toPx()
                    drawRoundRect(
                        color = glowBase.copy(alpha = (baseAlpha * alphaScale).coerceAtMost(0.42f)),
                        topLeft = Offset(padPx - e, padPx - e),
                        size = Size(pillW + e * 2f, pillH + e * 2f),
                        cornerRadius = CornerRadius(corner + e, corner + e)
                    )
                }
                drawRoundRect(
                    color = Color.Black,
                    topLeft = Offset(padPx, padPx),
                    size = Size(pillW, pillH),
                    cornerRadius = CornerRadius(corner, corner),
                    blendMode = BlendMode.Clear
                )
            }
        }

        // ---- LAYER 1: Outer bar surface (blurred screenBackdrop) + indicator + single NavTab row ----
        // Explicitly sized to `OUTER_BAR_HEIGHT + 28.dp` (+14.dp transparent vertical bleed top & bottom)
        // and captured into `tabsBackdrop` ONLY while `isDropletActive` (`expandProgress > 0.001f`)
        // so normal scrolling pays 0% `tabsBackdrop` copy / droplet shader GPU cost.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(outerBarHeight + 28.dp)
                .graphicsLayer { clip = false }
                .then(
                    if (isDropletActive) Modifier.layerBackdrop(tabsBackdrop)
                    else Modifier
                ),
            contentAlignment = Alignment.Center
        ) {

            // `CircleShape` floating navigation pill surface
            // Note: `edgeHighlight` border is rendered in a sibling overlay OUTSIDE `tabsBackdrop`
            // so the bright perimeter stroke is NEVER sampled, refracted, or smeared across the droplet.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .height(outerBarHeight)
                    .then(barSurfaceTransformModifier)
                    .onSizeChanged { size ->
                        if (size.width > 0) {
                            val w = size.width.toFloat()
                            if (abs(barWidthPx - w) > 0.25f) {
                                barWidthPx = w
                                physics.barWidthPx = w
                            }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                if (isSolidMode) {
                    val solidShadowModifier = if (navBarConfig.shadowEnabled) {
                        Modifier.shadow(
                            elevation = 10.dp,
                            shape = CircleShape,
                            clip = false,
                            ambientColor = Color.Black.copy(alpha = if (isDark) 0.42f else 0.14f),
                            spotColor = Color.Black.copy(alpha = if (isDark) 0.42f else 0.14f)
                        )
                    } else {
                        Modifier
                    }
                    val solidBorderModifier = if (navBarConfig.edgeHighlight) {
                        Modifier.border(
                            width = 0.75.dp,
                            brush = Brush.verticalGradient(
                                listOf(
                                    Color.White.copy(alpha = if (isDark) 0.28f else 0.90f),
                                    if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.09f)
                                )
                            ),
                            shape = CircleShape
                        )
                    } else {
                        Modifier.border(
                            width = 0.5.dp,
                            color = if (isDark) Color(0xFF38383A) else Color(0xFFE5E5EA),
                            shape = CircleShape
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(solidShadowModifier)
                            .clip(CircleShape)
                            .background(glassSurfaceColor)
                            .then(solidBorderModifier)
                    )
                } else {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .drawBackdrop(
                                backdrop = screenBackdrop,
                                shape = { CircleShape },
                                effects = {
                                    val cfg = configState.value
                                    val mode = cfg.styleMode
                                    if (cfg.vibrancy) {
                                        vibrancy()
                                    }
                                    val blurDp = when (mode) {
                                        NavBarGlassStyle.LIQUID -> cfg.blurRadiusDp.coerceIn(0f, 32f)
                                        NavBarGlassStyle.FROSTED -> maxOf(cfg.blurRadiusDp, 16f).coerceIn(16f, 32f)
                                        NavBarGlassStyle.CLEAR -> cfg.blurRadiusDp.coerceIn(0f, 1f)
                                        NavBarGlassStyle.SOLID -> 0f
                                    }
                                    if (blurDp > 0f) {
                                        blur(blurDp.dp.toPx())
                                    }
                                    val (refHDp, refADp) = when (mode) {
                                        NavBarGlassStyle.LIQUID, NavBarGlassStyle.CLEAR ->
                                            cfg.refractionHeightDp.coerceIn(0f, 48f) to
                                                cfg.refractionAmountDp.coerceIn(0f, 64f)
                                        NavBarGlassStyle.FROSTED, NavBarGlassStyle.SOLID -> 0f to 0f
                                    }
                                    val safeBarRefH = refHDp.dp.toPx().coerceAtMost(size.minDimension * 0.34f)
                                    val safeBarRefA = refADp.dp.toPx()
                                    if (safeBarRefH >= 0.75f && safeBarRefA >= 0.75f) {
                                        lens(
                                            refractionHeight = safeBarRefH,
                                            refractionAmount = safeBarRefA,
                                            depthEffect = cfg.depthEffect,
                                            chromaticAberration = cfg.chromaticAberration
                                        )
                                    }
                                },
                                highlight = { null },
                                shadow = {
                                    if (configState.value.shadowEnabled) {
                                        Shadow(
                                            radius = if (isDarkState.value) 14.dp else 10.dp,
                                            offset = DpOffset(0.dp, 4.dp),
                                            color = Color.Black.copy(
                                                alpha = if (isDarkState.value) 0.36f else 0.12f
                                            )
                                        )
                                    } else {
                                        null
                                    }
                                },
                                onDrawSurface = {
                                    drawRect(glassSurfaceColor)
                                    if (configState.value.glassGlow) {
                                        drawRect(
                                            Brush.verticalGradient(
                                                listOf(
                                                    Color.White.copy(
                                                        alpha = if (isDarkState.value) 0.09f else 0.22f
                                                    ),
                                                    Color.Transparent
                                                )
                                            )
                                        )
                                    }
                                }
                            )
                    )
                }
            }

            // Behind-icons indicator capsule:
            // - SOLID: opaque elevated iOS pill (`height = barHeight - 8.dp`, `scaleY = 1f` strictly,
            //   `scaleX = 1.0f..1.03f`), behind icons, 0% GPU blur.
            // - FROSTED: translucent frosted pill + 0.75.dp specular highlight, clipped strictly to
            //   `CircleShape` (zero square bleed or extra blur), behind icons.
            // - LIQUID/CLEAR: resting pill visible at rest; fades strictly to `alpha = 0f` as the
            //   droplet expands (`restingPillAlpha = (1f - expand * 3f).coerceIn(0f, 1f)`) so zero
            //   inner circle ever appears trapped inside the active droplet (even at 0dp blur/refraction).
            if (allMeasured) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .height(outerBarHeight)
                        .then(translationSyncModifier),
                    contentAlignment = AbsoluteAlignment.CenterLeft
                ) {
                    val indicatorShadowMod = if (isSolidMode && navBarConfig.shadowEnabled) {
                        Modifier.shadow(
                            elevation = 3.dp,
                            shape = CircleShape,
                            clip = false,
                            ambientColor = Color.Black.copy(alpha = if (isDark) 0.36f else 0.12f),
                            spotColor = Color.Black.copy(alpha = if (isDark) 0.36f else 0.12f)
                        )
                    } else {
                        Modifier
                    }
                    val indicatorBorderMod = when {
                        isSolidMode -> Modifier.border(
                            width = 0.5.dp,
                            color = if (isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.06f),
                            shape = CircleShape
                        )
                        isFrostedMode -> Modifier.border(
                            width = 0.75.dp,
                            brush = Brush.verticalGradient(
                                listOf(
                                    Color.White.copy(alpha = if (isDark) 0.42f else 0.88f),
                                    Color.White.copy(alpha = if (isDark) 0.10f else 0.24f)
                                )
                            ),
                            shape = CircleShape
                        )
                        else -> Modifier
                    }
                    when {
                        isSolidMode -> {
                            Box(
                                modifier = Modifier
                                    .width(idleWidth)
                                    .height(idleCapsuleHeight)
                                    .graphicsLayer {
                                        clip = false
                                        val cx = physics.centerXState.floatValue
                                        val vNorm = abs(physics.velNormState.floatValue)
                                        translationX = cx - idleWidthPx * 0.5f
                                        scaleX = 1f + vNorm * 0.03f
                                        scaleY = 1f
                                        alpha = 1f
                                    }
                                    .then(indicatorShadowMod)
                                    .clip(CircleShape)
                                    .background(idlePillTint, CircleShape)
                                    .then(indicatorBorderMod)
                            )
                        }
                        isFrostedMode -> {
                            val opaquePillColor = idlePillTint.copy(alpha = 1f)
                            val pillBaseAlpha = idlePillTint.alpha
                            Box(
                                modifier = Modifier
                                    .width(idleWidth)
                                    .height(idleCapsuleHeight)
                                    .graphicsLayer {
                                        clip = false
                                        val cx = physics.centerXState.floatValue
                                        val expand = physics.expandState.floatValue.coerceIn(0f, 1f)
                                        val vNorm = abs(physics.velNormState.floatValue)
                                        val e = if (navBarConfig.liquidSelection) expand else 0f
                                        translationX = cx - idleWidthPx * 0.5f
                                        scaleX = lerpFloat(1f, 1.05f, e) * (1f + vNorm * 0.08f * e)
                                        scaleY = lerpFloat(1f, 1.04f, e) * (1f - vNorm * 0.03f * e)
                                        alpha = 1f
                                    }
                                    .then(indicatorBorderMod)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            compositingStrategy = CompositingStrategy.Offscreen
                                            clip = false
                                            val extraGlow = if (navBarConfig.liquidSelection) {
                                                (physics.expandState.floatValue * 0.10f).coerceIn(0f, 0.12f)
                                            } else {
                                                0f
                                            }
                                            alpha = (pillBaseAlpha + extraGlow).coerceIn(0f, 1f)
                                        }
                                        .drawBehind {
                                            val r = (size.minDimension * 0.5f - 1.5f).coerceAtLeast(0f)
                                            drawRoundRect(
                                                color = opaquePillColor,
                                                cornerRadius = CornerRadius(r, r)
                                            )
                                        }
                                )
                            }
                        }
                        else -> {
                            val opaquePillColor = idlePillTint.copy(alpha = 1f)
                            val pillBaseAlpha = idlePillTint.alpha
                            Box(
                                modifier = Modifier
                                    .width(idleWidth)
                                    .height(idleCapsuleHeight)
                                    .graphicsLayer {
                                        compositingStrategy = CompositingStrategy.Offscreen
                                        clip = false
                                        val cx = physics.centerXState.floatValue
                                        val expand = physics.expandState.floatValue.coerceIn(0f, 1f)
                                        val vNorm = abs(physics.velNormState.floatValue)
                                        translationX = cx - idleWidthPx * 0.5f
                                        scaleX = 1f + vNorm * 0.06f
                                        scaleY = 1f
                                        val fade = if (navBarConfig.liquidSelection) {
                                            (1f - expand * 3f).coerceIn(0f, 1f)
                                        } else {
                                            1f
                                        }
                                        alpha = pillBaseAlpha * fade
                                    }
                                    .drawBehind {
                                        val r = (size.minDimension * 0.5f - 1.5f).coerceAtLeast(0f)
                                        drawRoundRect(
                                            color = opaquePillColor,
                                            cornerRadius = CornerRadius(r, r)
                                        )
                                    }
                            )
                        }
                    }
                }
            }

            // Single foreground row of crisp tab icons & labels + zero-deadzone gesture surface
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .height(outerBarHeight)
                    .then(translationSyncModifier)
                    .pointerInput(interactive) {
                        if (!interactive) return@pointerInput
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val minC = if (physics.allMeasured) {
                                minOf(physics.tabCenters[0], physics.tabCenters[TAB_COUNT - 1])
                            } else 0f
                            val maxC = if (physics.allMeasured) {
                                maxOf(physics.tabCenters[0], physics.tabCenters[TAB_COUNT - 1])
                            } else size.width.toFloat()

                            physics.onDown(down.position.x, physics.activeIndex)

                            var prevX = down.position.x
                            var prevY = down.position.y
                            var cumulativeDy = 0f
                            var lastPointerX = down.position.x.coerceIn(minC, maxC)
                            var completedCleanly = true

                            try {
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Main)
                                    val change = event.changes.firstOrNull { it.id == down.id }
                                        ?: event.changes.firstOrNull()
                                        ?: break
                                    if (change.changedToUpIgnoreConsumed() || !change.pressed) {
                                        lastPointerX = change.position.x.coerceIn(minC, maxC)
                                        break
                                    }
                                    val curX = change.position.x
                                    val curY = change.position.y
                                    val dx = curX - prevX
                                    val dy = curY - prevY
                                    prevX = curX
                                    prevY = curY
                                    cumulativeDy += dy
                                    lastPointerX = curX.coerceIn(minC, maxC)

                                    if (physics.hasMovedDuringGesture || abs(dx) > 0.25f || abs(dy) > 0.25f) {
                                        change.consume()
                                        physics.onPointerMove(
                                            rawX = curX,
                                            dragDyTotal = cumulativeDy,
                                            maxJellyXPx = maxJellyXPx,
                                            maxJellyYPx = maxJellyYPx,
                                            verticalScalePx = verticalJellyScalePx
                                        )
                                    }
                                }
                            } catch (ce: CancellationException) {
                                completedCleanly = false
                                throw ce
                            } finally {
                                val finalSlot = if (physics.allMeasured) {
                                    val queryX = if (completedCleanly) lastPointerX else physics.centerXState.floatValue
                                    nearestTabIndex(queryX, physics.tabCenters)
                                } else {
                                    physics.activeIndex
                                }
                                physics.onUpOrCancel(finalSlot)
                                if (completedCleanly) {
                                    currentOnTab(currentOrderedTabs[finalSlot].id)
                                }
                            }
                        }
                    }
                    .padding(horizontal = INNER_HORIZONTAL_PADDING),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(0.dp)
            ) {
                repeat(TAB_COUNT) { slotIndex ->
                    val tab = orderedTabs[slotIndex]
                    val localizedLabel = when (tab) {
                        AppTab.TODAY -> stringResource(R.string.tab_today)
                        AppTab.GAMES -> stringResource(R.string.tab_games)
                        AppTab.APPS -> stringResource(R.string.tab_apps)
                        AppTab.ARCADE -> stringResource(R.string.tab_arcade)
                        AppTab.SEARCH -> stringResource(R.string.tab_search)
                    }
                    NavTab(
                        slotIndex = slotIndex,
                        tabId = tab.id,
                        label = localizedLabel,
                        displayMode = resolvedDisplayMode,
                        physics = physics,
                        activeTint = activeTint,
                        inactiveTint = inactiveTint,
                        innerPaddingPx = innerPadPx,
                        onMeasured = { containerCenter, widthPx ->
                            val prevCenter = physics.tabCenters[slotIndex]
                            val prevWidth = physics.tabWidths[slotIndex]
                            var changed = false
                            if (abs(prevCenter - containerCenter) > 0.25f) {
                                physics.tabCenters[slotIndex] = containerCenter
                                changed = true
                            }
                            if (abs(prevWidth - widthPx) > 0.25f) {
                                physics.tabWidths[slotIndex] = widthPx
                                changed = true
                            }
                            val nowAllMeasured = (0 until TAB_COUNT).all { physics.tabWidths[it] > 0f } && barWidthPx > 0f
                            if (nowAllMeasured) {
                                physics.allMeasured = true
                                val firstW = physics.tabWidths[0]
                                if (abs(slotWidthPx - firstW) > 0.25f) {
                                    slotWidthPx = firstW
                                }
                                if (!allMeasured) {
                                    allMeasured = true
                                }
                                physics.snapInitialIfReady()
                                if (changed && !physics.isPointerDown && !physics.isFlightActive) {
                                    physics.targetCenterX = physics.tabCenters[physics.activeIndex]
                                    physics.centerXState.floatValue = physics.targetCenterX
                                }
                            }
                        }
                    )
                }
            }
        }

        // Sibling 58.dp Edge Highlight rim rendered OUTSIDE `tabsBackdrop` (and underneath Layer 2)
        // so the bar's bright white perimeter is never refracted/smeared across Layer 2's droplet.
        if (navBarConfig.edgeHighlight && !isSolidMode) {
            val rimTopAlpha = if (isDark) 0.58f else 0.88f
            val rimBottomAlpha = if (isDark) 0.16f else 0.28f
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .height(outerBarHeight)
                    .then(barSurfaceTransformModifier)
                    .border(
                        width = 0.75.dp,
                        brush = Brush.verticalGradient(
                            listOf(
                                Color.White.copy(alpha = rimTopAlpha),
                                Color.White.copy(alpha = rimBottomAlpha)
                            )
                        ),
                        shape = CircleShape
                    )
            )
        }

        // ---- LAYER 2 (LIQUID & CLEAR + isDropletActive ONLY): Single continuous refractive lens droplet ----
        // Shares the exact parent Box origin & translation with Layer 1, sampling ONLY `tabsBackdrop`
        // (with +14.dp transparent vertical bleed) at 1:1 scale and alpha = 1f.
        // Strictly gated on `isDropletActive` (`expandProgress > 0.001f`) for 0% idle GPU cost.
        if (allMeasured && isDropletActive) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 20.dp)
                    .then(translationSyncModifier),
                contentAlignment = AbsoluteAlignment.CenterLeft
            ) {
                Box(
                    modifier = Modifier
                        .layout { measurable, _ ->
                            val expand = physics.expandState.floatValue.coerceIn(0f, 1f)
                            val vAbs = abs(physics.velNormState.floatValue)
                            val targetW = (lerpFloat(idleWidthPx, activeWidthPx, expand) *
                                (1f + vAbs * 0.14f * expand)).roundToInt().coerceAtLeast(1)
                            val targetH = (lerpFloat(idleHeightPx, activeHeightPx, expand) *
                                (1f - vAbs * 0.06f * expand)).roundToInt().coerceAtLeast(1)
                            val placeable = measurable.measure(Constraints.fixed(targetW, targetH))
                            layout(targetW, targetH) {
                                placeable.place(0, 0)
                            }
                        }
                        .graphicsLayer {
                            clip = false
                            val cx = physics.centerXState.floatValue
                            val expand = physics.expandState.floatValue.coerceIn(0f, 1f)
                            val vAbs = abs(physics.velNormState.floatValue)
                            val curW = lerpFloat(idleWidthPx, activeWidthPx, expand) *
                                (1f + vAbs * 0.14f * expand)
                            translationX = cx - curW * 0.5f
                        }
                        .drawBackdrop(
                            backdrop = tabsBackdrop,
                            shape = { CircleShape },
                            effects = {
                                val cfg = configState.value
                                val expand = physics.expandState.floatValue.coerceIn(0f, 1f)
                                if (cfg.vibrancy && expand > 0.02f) {
                                    vibrancy()
                                }
                                // Clamp refractionHeight strictly <= 0.34f * dropletHeightPx so top & bottom
                                // bevels never collide at the vertical centerline (zero horizontal fold seam).
                                val targetH = cfg.refractionHeightDp.coerceIn(0f, 48f).dp.toPx()
                                val targetA = cfg.refractionAmountDp.coerceIn(0f, 64f).dp.toPx()
                                val safeRefractionHeight = (targetH * expand).coerceAtMost(size.minDimension * 0.34f)
                                val safeRefractionAmount = (targetA * expand).coerceAtMost(size.minDimension * 0.48f)
                                if (safeRefractionHeight >= 0.75f && safeRefractionAmount >= 0.75f) {
                                    lens(
                                        refractionHeight = safeRefractionHeight,
                                        refractionAmount = safeRefractionAmount,
                                        depthEffect = cfg.depthEffect,
                                        chromaticAberration = cfg.chromaticAberration
                                    )
                                }
                            },
                            highlight = {
                                val expand = physics.expandState.floatValue.coerceIn(0f, 1f)
                                if (configState.value.edgeHighlight && expand > 0.02f) {
                                    Highlight(
                                        width = 0.75.dp,
                                        alpha = (0.90f * expand).coerceIn(0f, 1f),
                                        style = HighlightStyle.Default
                                    )
                                } else {
                                    null
                                }
                            },
                            shadow = {
                                val expand = physics.expandState.floatValue.coerceIn(0f, 1f)
                                if (configState.value.shadowEnabled && expand > 0.02f) {
                                    Shadow(
                                        radius = 10.dp,
                                        offset = DpOffset(0.dp, 3.dp),
                                        color = Color.Black.copy(alpha = (0.16f * expand).coerceIn(0f, 1f))
                                    )
                                } else {
                                    null
                                }
                            },
                            onDrawSurface = {
                                val expand = physics.expandState.floatValue.coerceIn(0f, 1f)
                                if (expand > 0.02f) {
                                    drawRect(
                                        Color.White.copy(
                                            alpha = (if (isDarkState.value) 0.10f else 0.05f) * expand
                                        )
                                    )
                                }
                            }
                        )
                )
            }
        }
    }
}

/**
 * Interactive live preview card for the Settings customization & tab-order sub-pages.
 */
@Composable
fun LiquidGlassNavBarPreview(
    navBarConfig: LiquidGlassNavBarConfig,
    tabOrder: List<AppTab> = AppTab.DefaultOrder,
    modifier: Modifier = Modifier,
    initialSelectedTabId: Int = AppTab.TODAY.id,
    interactive: Boolean = true
) {
    val isDark = LocalAppColors.current.isDark
    val previewBackdrop = rememberLayerBackdrop()
    var selectedTabId by rememberSaveable(initialSelectedTabId) {
        mutableIntStateOf(initialSelectedTabId.coerceIn(0, 4))
    }

    val cardShape = RoundedCornerShape(24.dp)
    val rimColor = if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.08f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(132.dp)
            .graphicsLayer { clip = false },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .clip(cardShape)
                .layerBackdrop(previewBackdrop)
        ) {
            Image(
                painter = painterResource(R.drawable.navbar_preview_bg),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        Box(
            modifier = Modifier
                .matchParentSize()
                .border(0.75.dp, rimColor, cardShape)
        )

        LiquidGlassNavigationBarContent(
            selectedTab = selectedTabId,
            searchActive = selectedTabId == AppTab.SEARCH.id,
            onTab = { tappedId ->
                if (interactive) {
                    selectedTabId = tappedId
                }
            },
            collapsed = false,
            screenBackdrop = previewBackdrop,
            navBarConfig = navBarConfig,
            tabOrder = tabOrder,
            interactive = interactive
        )
    }
}

@Composable
private fun TabIcon(
    tabId: Int,
    tint: Color,
    iconSize: Dp = 28.dp,
    modifier: Modifier = Modifier
) {
    val iconModifier = modifier.size(iconSize)
    when (tabId) {
        AppTab.TODAY.id -> CalendarGlyph(iconModifier, tint)
        AppTab.GAMES.id -> RocketGlyph(iconModifier, tint)
        AppTab.APPS.id -> StackedDiamondsGlyph(iconModifier, tint)
        AppTab.ARCADE.id -> ArcadeGlyph(iconModifier, tint)
        else -> SearchGlyph(iconModifier, tint)
    }
}

@Composable
private fun RowScope.NavTab(
    slotIndex: Int,
    tabId: Int,
    label: String,
    displayMode: NavBarDisplayMode,
    physics: NavBarPhysicsController,
    activeTint: Color,
    inactiveTint: Color,
    innerPaddingPx: Float,
    onMeasured: (containerCenterX: Float, widthPx: Float) -> Unit
) {
    val arrivalPopScale = remember { Animatable(1f) }
    LaunchedEffect(physics, slotIndex) {
        var lastHandledNonce = physics.arrivalNonceState.intValue
        snapshotFlow { physics.arrivalNonceState.intValue }
            .collect { nonce ->
                if (nonce > lastHandledNonce) {
                    lastHandledNonce = nonce
                    if (physics.arrivalSlotState.intValue == slotIndex) {
                        arrivalPopScale.snapTo(1.12f)
                        arrivalPopScale.animateTo(
                            targetValue = 1f,
                            animationSpec = spring(dampingRatio = 0.50f, stiffness = 400f)
                        )
                    }
                }
            }
    }

    fun proximity(): Float {
        val contIdx = computeContinuousIndex(
            centerX = physics.centerXState.floatValue,
            centers = physics.tabCenters,
            allMeasured = physics.allMeasured,
            fallbackIndex = physics.activeIndex
        )
        return (1f - abs(contIdx - slotIndex)).coerceIn(0f, 1f)
    }

    val iconScaleModifier = Modifier.graphicsLayer {
        val prox = proximity()
        val morph = if (physics.liquidSelection && physics.styleMode != NavBarGlassStyle.SOLID) {
            physics.expandState.floatValue.coerceIn(0f, 1f)
        } else {
            0f
        }
        val touchMag = lerpFloat(1f, 1.08f, prox * morph)
        val totalScale = touchMag * arrivalPopScale.value
        scaleX = totalScale
        scaleY = totalScale
    }

    Box(
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .onGloballyPositioned { coords ->
                val containerCenter = innerPaddingPx + coords.positionInParent().x + coords.size.width / 2f
                onMeasured(containerCenter, coords.size.width.toFloat())
            },
        contentAlignment = Alignment.Center
    ) {
        // Inactive base layer (visible cleanly at rest for non-selected tabs)
        NavTabFace(
            tabId = tabId,
            label = label,
            displayMode = displayMode,
            tint = inactiveTint,
            iconScaleModifier = iconScaleModifier,
            modifier = Modifier.graphicsLayer {
                alpha = (1f - proximity()).coerceIn(0f, 1f)
            }
        )
        // Active foreground tint layer (crossfades smoothly in GPU graphicsLayer with 0 recompositions)
        NavTabFace(
            tabId = tabId,
            label = label,
            displayMode = displayMode,
            tint = activeTint,
            iconScaleModifier = iconScaleModifier,
            modifier = Modifier.graphicsLayer {
                alpha = proximity().coerceIn(0f, 1f)
            }
        )
    }
}

@Composable
private fun NavTabFace(
    tabId: Int,
    label: String,
    displayMode: NavBarDisplayMode,
    tint: Color,
    iconScaleModifier: Modifier,
    modifier: Modifier = Modifier
) {
    when (displayMode) {
        NavBarDisplayMode.ICONS_ONLY -> {
            Box(
                modifier = modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .then(iconScaleModifier),
                    contentAlignment = Alignment.Center
                ) {
                    TabIcon(tabId, tint, iconSize = 28.dp)
                }
            }
        }

        NavBarDisplayMode.LABELS_ONLY -> {
            Box(
                modifier = modifier
                    .fillMaxSize()
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = AppTypography.caption2.copy(
                        fontSize = 12.5.sp,
                        lineHeight = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = (-0.15).sp,
                        textAlign = TextAlign.Center
                    ),
                    color = tint,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = iconScaleModifier
                )
            }
        }

        NavBarDisplayMode.ICONS_AND_LABELS, NavBarDisplayMode.AUTO -> {
            Column(
                modifier = modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .then(iconScaleModifier),
                    contentAlignment = Alignment.Center
                ) {
                    TabIcon(tabId, tint, iconSize = 28.dp)
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = label,
                    style = AppTypography.caption2.copy(
                        fontSize = 10.5.sp,
                        lineHeight = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = (-0.1).sp,
                        textAlign = TextAlign.Center
                    ),
                    color = tint,
                    maxLines = 1
                )
            }
        }
    }
}
