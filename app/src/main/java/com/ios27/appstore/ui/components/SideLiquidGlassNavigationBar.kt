package com.ios27.appstore.ui.components

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.ArrowCircleDown
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.ios27.appstore.R
import com.ios27.appstore.data.settings.AppTab
import com.ios27.appstore.data.settings.GlassSurfaceStyle
import com.ios27.appstore.data.settings.LiquidGlassNavBarConfig
import com.ios27.appstore.data.settings.NavBarGlassStyle
import com.ios27.appstore.data.settings.SideNavBarEdge
import com.ios27.appstore.ui.theme.LocalAppColors
import com.ios27.appstore.ui.theme.LocalAppWindowLayout
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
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
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sqrt

private const val SIDE_TAB_COUNT = 5
private val SIDE_ACTIVE_BLUE_DARK = Color(0xFF0A84FF)
private val SIDE_ACTIVE_BLUE_LIGHT = Color(0xFF007AFF)
private val SIDE_MAX_JELLY_Y = 8.dp
private val SIDE_MAX_JELLY_X = 3.dp

private fun sideLerpFloat(a: Float, b: Float, t: Float): Float = a + (b - a) * t

/** Smooth C1 asymptotic saturation strictly within [-limit, +limit]. */
private fun sideSoftLimit(value: Float, limit: Float, scale: Float): Float {
    if (limit <= 0f || scale <= 0f) return 0f
    val normalized = value / scale
    return limit * (normalized / (1f + abs(normalized)))
}

private fun normalizeSideTabOrder(tabOrder: List<AppTab>): List<AppTab> {
    val result = ArrayList<AppTab>(SIDE_TAB_COUNT)
    val seen = HashSet<AppTab>(SIDE_TAB_COUNT)
    for (tab in tabOrder) {
        if (seen.add(tab)) {
            result.add(tab)
            if (result.size == SIDE_TAB_COUNT) return result
        }
    }
    for (fallback in AppTab.DefaultOrder) {
        if (seen.add(fallback)) {
            result.add(fallback)
            if (result.size == SIDE_TAB_COUNT) break
        }
    }
    return result
}

private fun nearestSideTabIndex(y: Float, centers: FloatArray): Int {
    var bestIndex = 0
    var bestDist = Float.MAX_VALUE
    for (i in 0 until SIDE_TAB_COUNT) {
        val dist = abs(y - centers[i])
        if (dist < bestDist) {
            bestDist = dist
            bestIndex = i
        }
    }
    return bestIndex
}

private fun computeSideContinuousIndex(
    centerY: Float,
    centers: FloatArray,
    fallbackIndex: Int
): Float {
    val first = centers[0]
    val last = centers[SIDE_TAB_COUNT - 1]
    if (last <= first) return fallbackIndex.toFloat()
    if (centerY <= first) return 0f
    if (centerY >= last) return (SIDE_TAB_COUNT - 1).toFloat()
    for (i in 0 until SIDE_TAB_COUNT - 1) {
        val c0 = centers[i]
        val c1 = centers[i + 1]
        if (c1 <= c0) continue
        if (centerY in c0..c1) {
            val frac = (centerY - c0) / (c1 - c0)
            return (i + frac).coerceIn(0f, (SIDE_TAB_COUNT - 1).toFloat())
        }
    }
    return fallbackIndex.toFloat()
}

/**
 * 120Hz critically-damped Y-axis physics controller ported 1:1 from [LiquidGlassNavigationBar]'s
 * `NavBarPhysicsController` (transposed from X-axis to Y-axis):
 * - Zero-recomposition primitive state slots read strictly inside `graphicsLayer` / `layout` / draw.
 * - Continuous delta-free finger tracking along Y (never cancels if finger drifts left/right).
 * - Smooth 2D elastic jelly nudge (`jellyY` + `jellyX`) and rubber-band edge pull.
 * - Velocity-driven Y stretch (`scaleY`) and X squish (`scaleX`).
 */
/**
 * Zero-recomposition bridge exposing [SideLiquidGlassNavigationBar]'s live jelly offset
 * and Layer 2 lens state to [SideLiquidGlassNavigationBarOverlay] for seamless AGSL SDF
 * metaball merging with companion `Back` & `Share` droplets.
 */
@Stable
class SideNavBarLiveOffset {
    val jellyXState = mutableFloatStateOf(0f)
    val jellyYState = mutableFloatStateOf(0f)
    val isDropletActiveState = mutableStateOf(false)
}

/**
 * Interactive 2D spring drag state for a companion `Back` or `Share` droplet in
 * [SideLiquidGlassNavigationBarOverlay].
 */
@Stable
private class SideCompanionDragState {
    val offsetX = Animatable(0f)
    val offsetY = Animatable(0f)
    val pressScale = Animatable(1f)
    var isDragging by mutableStateOf(false)
    var isPressed by mutableStateOf(false)

    val isMovingOrReturning: Boolean
        get() = isDragging || abs(offsetX.value) > 0.5f || abs(offsetY.value) > 0.5f

    suspend fun snapToRest() {
        isDragging = false
        isPressed = false
        offsetX.snapTo(0f)
        offsetY.snapTo(0f)
        pressScale.snapTo(1f)
    }
}

private class SideNavBarPhysicsController(
    private val scope: CoroutineScope,
    initialActiveIndex: Int = 0,
    var liveOffset: SideNavBarLiveOffset? = null
) {
    val centerYState = mutableFloatStateOf(0f)
    val expandState = mutableFloatStateOf(0f)
    val velNormState = mutableFloatStateOf(0f)
    val jellyYState = mutableFloatStateOf(0f)
    val jellyXState = mutableFloatStateOf(0f)
    val flightDirState = mutableFloatStateOf(0f)
    val arrivalSlotState = mutableIntStateOf(-1)
    val arrivalNonceState = mutableIntStateOf(0)

    val tabCenters = FloatArray(SIDE_TAB_COUNT)

    var hasSnappedInitial: Boolean = false
    var barHeightPx: Float = 0f
    var activeIndex: Int = initialActiveIndex
    var liquidSelection: Boolean = true
    var styleMode: NavBarGlassStyle = NavBarGlassStyle.LIQUID

    var isPointerDown: Boolean = false
    var isGlidingToInitialTouch: Boolean = false
    var hasMovedDuringGesture: Boolean = false
    var isFlightActive: Boolean = false
    var pendingArrivalSlot: Int = -1

    var targetCenterY: Float = 0f
    var targetJellyY: Float = 0f
    var targetJellyX: Float = 0f

    private var velY: Float = 0f
    private var expandVel: Float = 0f
    private var jellyVelY: Float = 0f
    private var jellyVelX: Float = 0f
    private var filteredVelNorm: Float = 0f
    private var tickerJob: Job? = null

    fun updateGeometry(verticalPaddingPx: Float, slotHeightPx: Float, pillHeightPx: Float) {
        barHeightPx = pillHeightPx
        for (i in 0 until SIDE_TAB_COUNT) {
            tabCenters[i] = verticalPaddingPx + slotHeightPx * (i + 0.5f)
        }
        if (!hasSnappedInitial && slotHeightPx > 0f) {
            val c = tabCenters[activeIndex.coerceIn(0, SIDE_TAB_COUNT - 1)]
            centerYState.floatValue = c
            targetCenterY = c
            expandState.floatValue = 0f
            velY = 0f
            expandVel = 0f
            jellyYState.floatValue = 0f
            jellyXState.floatValue = 0f
            velNormState.floatValue = 0f
            hasSnappedInitial = true
        } else if (hasSnappedInitial && !isPointerDown && !isFlightActive) {
            val c = tabCenters[activeIndex.coerceIn(0, SIDE_TAB_COUNT - 1)]
            targetCenterY = c
            centerYState.floatValue = c
        }
    }

    fun onExternalActiveIndexChanged(newIndex: Int) {
        activeIndex = newIndex.coerceIn(0, SIDE_TAB_COUNT - 1)
        if (!hasSnappedInitial) return
        val destY = tabCenters[activeIndex]
        if (!isPointerDown && abs(centerYState.floatValue - destY) > 3f) {
            flightDirState.floatValue = if (destY >= centerYState.floatValue) 1f else -1f
            targetCenterY = destY
            isFlightActive = abs(destY - centerYState.floatValue) > 10f
            pendingArrivalSlot = activeIndex
            wake()
        } else if (!isPointerDown) {
            targetCenterY = destY
            wake()
        }
    }

    fun onDown(rawY: Float, startedSlot: Int) {
        if (!hasSnappedInitial) return
        val minC = tabCenters[0]
        val maxC = tabCenters[SIDE_TAB_COUNT - 1]
        val clampedY = rawY.coerceIn(minC, maxC)
        val touchedSlot = nearestSideTabIndex(clampedY, tabCenters)

        isPointerDown = true
        hasMovedDuringGesture = false
        isGlidingToInitialTouch = touchedSlot != startedSlot
        isFlightActive = false
        pendingArrivalSlot = -1
        targetCenterY = clampedY
        flightDirState.floatValue = if (clampedY >= centerYState.floatValue) 1f else -1f
        targetJellyY = 0f
        targetJellyX = 0f
        wake()
    }

    fun onPointerMove(
        rawY: Float,
        dragDxTotal: Float,
        maxJellyYPx: Float,
        maxJellyXPx: Float,
        horizontalScalePx: Float
    ) {
        if (!hasSnappedInitial) return
        val minC = tabCenters[0]
        val maxC = tabCenters[SIDE_TAB_COUNT - 1]
        val clampedY = rawY.coerceIn(minC, maxC)
        hasMovedDuringGesture = true
        targetCenterY = clampedY
        if (abs(centerYState.floatValue - clampedY) <= 14f) {
            isGlidingToInitialTouch = false
        }
        val h = barHeightPx.coerceAtLeast(1f)
        targetJellyY = sideSoftLimit(rawY - h * 0.5f, maxJellyYPx, scale = h * 0.45f)
        targetJellyX = sideSoftLimit(dragDxTotal, maxJellyXPx, scale = horizontalScalePx)
        wake()
    }

    fun onUpOrCancel(commitSlot: Int) {
        isPointerDown = false
        isGlidingToInitialTouch = false
        targetJellyY = 0f
        targetJellyX = 0f
        if (!hasSnappedInitial) return

        val safeSlot = commitSlot.coerceIn(0, SIDE_TAB_COUNT - 1)
        val destY = tabCenters[safeSlot]
        flightDirState.floatValue = if (destY >= centerYState.floatValue) 1f else -1f
        targetCenterY = destY
        isFlightActive = abs(destY - centerYState.floatValue) > 10f
        pendingArrivalSlot = safeSlot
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
        val distToTarget = abs(targetCenterY - centerYState.floatValue)
        if (distToTarget <= 12f) {
            isGlidingToInitialTouch = false
        }

        val yStiffness = when {
            isPointerDown && !isGlidingToInitialTouch -> 1250f
            isPointerDown -> 620f
            else -> 540f
        }
        val yDamping = when {
            isPointerDown && !isGlidingToInitialTouch -> 0.90f
            isPointerDown -> 0.84f
            else -> 0.80f
        }
        val (nextY, nextVy) = stepSpring(
            value = centerYState.floatValue,
            velocity = velY,
            target = targetCenterY,
            stiffness = yStiffness,
            dampingRatio = yDamping,
            dt = dt
        )
        centerYState.floatValue = nextY
        velY = nextVy

        if (isFlightActive && abs(targetCenterY - nextY) <= 10f) {
            isFlightActive = false
            if (pendingArrivalSlot >= 0) {
                arrivalSlotState.intValue = pendingArrivalSlot
                arrivalNonceState.intValue = arrivalNonceState.intValue + 1
                pendingArrivalSlot = -1
            }
        } else if (!isPointerDown && !isFlightActive && pendingArrivalSlot >= 0 && abs(targetCenterY - nextY) <= 10f) {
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

        // 2D elastic bar jelly nudge (Y primary + X perpendicular)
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
        liveOffset?.let { out ->
            out.jellyXState.floatValue = if (styleMode == NavBarGlassStyle.SOLID) 0f else nextJx
            out.jellyYState.floatValue = nextJy
        }

        val rawVelNorm = (nextVy / 2100f).coerceIn(-1f, 1f)
        val alphaVel = (1f - exp(-dt * 22f)).coerceIn(0.15f, 1f)
        filteredVelNorm += (rawVelNorm - filteredVelNorm) * alphaVel
        if (!isPointerDown && abs(nextVy) < 4f && abs(filteredVelNorm) < 0.005f) {
            filteredVelNorm = 0f
        }
        velNormState.floatValue = filteredVelNorm

        val ySettled = abs(targetCenterY - nextY) < 0.15f && abs(nextVy) < 2f
        val expandSettled = abs(targetExpand - expandState.floatValue) < 0.002f && abs(nextExpandVel) < 0.01f
        val jellySettled = abs(targetJellyY - nextJy) < 0.1f && abs(nextJvy) < 2f &&
            abs(targetJellyX - nextJx) < 0.1f && abs(nextJvx) < 2f
        val velSettled = abs(filteredVelNorm) < 0.004f

        if (!isPointerDown && !isFlightActive && ySettled && expandSettled && jellySettled && velSettled) {
            centerYState.floatValue = targetCenterY
            velY = 0f
            expandState.floatValue = targetExpand
            expandVel = 0f
            jellyYState.floatValue = 0f
            jellyXState.floatValue = 0f
            jellyVelY = 0f
            jellyVelX = 0f
            velNormState.floatValue = 0f
            liveOffset?.let { out ->
                out.jellyXState.floatValue = 0f
                out.jellyYState.floatValue = 0f
            }
            return false
        }
        return true
    }
}

@Composable
private fun SideTabGlyph(
    tabId: Int,
    tint: Color,
    iconSize: Dp
) {
    androidx.compose.runtime.key(iconSize) {
        val mod = Modifier.size(iconSize)
        when (tabId) {
            AppTab.TODAY.id -> CalendarGlyph(mod, tint)
            AppTab.GAMES.id -> RocketGlyph(mod, tint)
            AppTab.APPS.id -> StackedDiamondsGlyph(mod, tint)
            AppTab.ARCADE.id -> ArcadeGlyph(mod, tint)
            else -> SearchGlyph(mod, tint)
        }
    }
}

/**
 * Dynamic `Today` quick-action configuration for [SideLiquidGlassNavigationBarOverlay].
 * Passed ONLY when on the root `Today` tab with no pushed detail screen active.
 */
@Immutable
data class SideTodayQuickActions(
    val updatesCount: Int,
    val showGitHubQuickButton: Boolean,
    val mergeUpdatesWithInstalled: Boolean,
    val moveInstalledAppsToSettings: Boolean,
    val canvasBackground: Color,
    val onOpenAvailableUpdates: () -> Unit,
    val onOpenGitHubApps: () -> Unit,
    val onOpenInstalledApps: () -> Unit,
    val onOpenAccount: () -> Unit
)

private enum class SideTodayActionKey {
    ACCOUNT,
    INSTALLED,
    GITHUB,
    UPDATES
}

private data class SideTodayDropletSpec(
    val key: SideTodayActionKey,
    val contentDescription: String,
    val onClick: () -> Unit,
    val badgeCount: Int = 0,
    val icon: ImageVector? = null
)

private data class SideDropletPlacement(
    val offsetXFromRailCenterDp: Dp,
    val topDp: Dp
)

private fun computeSideTodayDropletPlacements(
    count: Int,
    availableH: Dp,
    visiblePillTop: Dp,
    visiblePillBottom: Dp,
    buttonSize: Dp,
    buttonGap: Dp,
    railGap: Dp,
    edge: SideNavBarEdge
): List<SideDropletPlacement> {
    if (count <= 0) return emptyList()
    val spaceAbove = visiblePillTop.coerceAtLeast(0.dp)
    val spaceBelow = (availableH - visiblePillBottom).coerceAtLeast(0.dp)
    val step = buttonSize + buttonGap
    val totalClusterH = buttonSize * count + buttonGap * (count - 1).coerceAtLeast(0)
    val neededOneSide = totalClusterH + railGap + 4.dp
    val maxTop = (availableH - buttonSize - 4.dp).coerceAtLeast(4.dp)

    // Case 1: All ABOVE the Side rail (index 0 = Account closest to rail -> outermost at top).
    if (spaceAbove >= spaceBelow && spaceAbove >= neededOneSide) {
        return List(count) { i ->
            val top = (visiblePillTop - railGap - buttonSize - step * i).coerceIn(4.dp, maxTop)
            SideDropletPlacement(offsetXFromRailCenterDp = 0.dp, topDp = top)
        }
    }

    // Case 2: All BELOW the Side rail (index 0 = Account closest to rail -> outermost at bottom).
    if (spaceBelow > spaceAbove && spaceBelow >= neededOneSide) {
        return List(count) { i ->
            val top = (visiblePillBottom + railGap + step * i).coerceIn(4.dp, maxTop)
            SideDropletPlacement(offsetXFromRailCenterDp = 0.dp, topDp = top)
        }
    }

    // Case 3: Smart Split across above & below, plus inward 2nd-column overflow on ultra-short landscape.
    val maxFitAbove = if (spaceAbove >= railGap + buttonSize + 4.dp) {
        1 + ((spaceAbove - railGap - buttonSize - 4.dp) / step).toInt().coerceAtLeast(0)
    } else {
        0
    }
    val maxFitBelow = if (spaceBelow >= railGap + buttonSize + 4.dp) {
        1 + ((spaceBelow - railGap - buttonSize - 4.dp) / step).toInt().coerceAtLeast(0)
    } else {
        0
    }

    val result = ArrayList<SideDropletPlacement>(count)
    val preferAboveFirst = spaceAbove >= spaceBelow
    val primaryCap = if (preferAboveFirst) maxFitAbove else maxFitBelow
    val secondaryCap = if (preferAboveFirst) maxFitBelow else maxFitAbove

    var placedPrimary = 0
    var placedSecondary = 0
    var placedOverflow = 0
    val inwardOffsetX = if (edge == SideNavBarEdge.RIGHT) -(buttonSize + 8.dp) else (buttonSize + 8.dp)

    for (i in 0 until count) {
        when {
            placedPrimary < primaryCap -> {
                val top = if (preferAboveFirst) {
                    (visiblePillTop - railGap - buttonSize - step * placedPrimary).coerceIn(4.dp, maxTop)
                } else {
                    (visiblePillBottom + railGap + step * placedPrimary).coerceIn(4.dp, maxTop)
                }
                result.add(SideDropletPlacement(0.dp, top))
                placedPrimary++
            }
            placedSecondary < secondaryCap -> {
                val top = if (preferAboveFirst) {
                    (visiblePillBottom + railGap + step * placedSecondary).coerceIn(4.dp, maxTop)
                } else {
                    (visiblePillTop - railGap - buttonSize - step * placedSecondary).coerceIn(4.dp, maxTop)
                }
                result.add(SideDropletPlacement(0.dp, top))
                placedSecondary++
            }
            else -> {
                // Ultra-short landscape overflow: tuck neatly inward beside the rail's top/bottom slot.
                val anchorTop = if (preferAboveFirst) {
                    (visiblePillTop + step * placedOverflow).coerceIn(4.dp, maxTop)
                } else {
                    (visiblePillBottom - buttonSize - step * placedOverflow).coerceIn(4.dp, maxTop)
                }
                result.add(SideDropletPlacement(inwardOffsetX, anchorTop))
                placedOverflow++
            }
        }
    }
    return result
}

/**
 * First-class descriptor for the minimized Download Queue orb rendered directly inside
 * [SideLiquidGlassNavigationBarOverlay] so it shares exact button glass optics, 2D elastic
 * drag, magnetic attraction, and 3-mode AGSL metaball fusion with `Side` companion buttons.
 */
@Immutable
data class SideDownloadQueueOrbSpec(
    val aggregateProgress: Float,
    val isMenuOpen: Boolean,
    val morphAnchor: IosMorphMenuAnchor,
    val glideToken: Long,
    val glideStartCenterInRootPx: Offset?,
    val onOpenQueueMenu: () -> Unit
)

internal fun resolveButtonCompanionSurfaceColor(
    buttonsStyle: GlassSurfaceStyle,
    syncedTuning: ResolvedGlassSurfaceTuning?,
    isDark: Boolean
): Color = syncedTuning?.surfaceColor ?: when (buttonsStyle) {
    GlassSurfaceStyle.SOLID -> if (isDark) Color(0xFF2C2C2E) else Color.White
    GlassSurfaceStyle.FROSTED -> if (isDark) {
        Color(0xFF262629).copy(alpha = 0.56f)
    } else {
        Color(0xFFF5F7FA).copy(alpha = 0.68f)
    }
    GlassSurfaceStyle.LIQUID_GLASS -> if (isDark) {
        Color.White.copy(alpha = 0.08f)
    } else {
        Color.White.copy(alpha = 0.18f)
    }
}

/**
 * Shared crisp progress ring + download arrow foreground rendered inside the minimized
 * Download Queue orb across all navigation bar modes (`Bottom`, `Top`, `Auto`, `Side`).
 */
@Composable
internal fun DownloadQueueOrbForeground(
    aggregateProgress: Float,
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    val animatedProgress by animateFloatAsState(
        targetValue = aggregateProgress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 260),
        label = "dlOrbForegroundProgress"
    )
    val spinAngle = if (aggregateProgress < 0f) {
        val transition = rememberInfiniteTransition(label = "dlOrbForegroundSpin")
        val angle by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "dlOrbForegroundSpinAngle"
        )
        angle
    } else {
        0f
    }

    val iosBlue = if (isDark) Color(0xFF0A84FF) else Color(0xFF007AFF)
    val ringTrackColor = if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.10f)
    val iconTint = if (isDark) Color(0xFFF5F5F7) else Color(0xFF1C1C1E)

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = 2.dp.toPx()
            val insetPx = 4.dp.toPx()
            val arcSize = Size(
                (size.width - insetPx * 2f).coerceAtLeast(1f),
                (size.height - insetPx * 2f).coerceAtLeast(1f)
            )
            val topLeft = Offset(insetPx, insetPx)
            val stroke = Stroke(width = strokePx, cap = StrokeCap.Round)
            drawArc(
                color = ringTrackColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = stroke
            )
            if (aggregateProgress < 0f) {
                drawArc(
                    color = iosBlue,
                    startAngle = -90f + spinAngle,
                    sweepAngle = 84f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = stroke
                )
            } else if (animatedProgress > 0.005f) {
                drawArc(
                    color = iosBlue,
                    startAngle = -90f,
                    sweepAngle = 360f * animatedProgress,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = stroke
                )
            }
        }
        Icon(
            imageVector = Icons.Rounded.ArrowDownward,
            contentDescription = stringResource(R.string.download_queue_title),
            tint = iconTint,
            modifier = Modifier.size(16.5.dp)
        )
    }
}

/**
 * Full-screen physical-edge positioning host for [SideLiquidGlassNavigationBar].
 *
 * Forces [LayoutDirection.Ltr] strictly on the outer alignment box so [SideNavBarEdge.LEFT]
 * always anchors to the physical left edge and [SideNavBarEdge.RIGHT] always anchors to the
 * physical right edge (even in RTL Arabic locales). Touches outside the floating capsule pass
 * 100% unobstructed to underlying store content.
 */
@Composable
fun SideLiquidGlassNavigationBarOverlay(
    selectedTab: Int,
    onTab: (Int) -> Unit,
    screenBackdrop: Backdrop,
    navBarConfig: LiquidGlassNavBarConfig,
    tabOrder: List<AppTab>,
    edge: SideNavBarEdge,
    verticalBias: Float,
    modifier: Modifier = Modifier,
    interactive: Boolean = true,
    onBackClick: (() -> Unit)? = null,
    onShareClick: (() -> Unit)? = null,
    todayQuickActions: SideTodayQuickActions? = null,
    downloadQueueOrb: SideDownloadQueueOrbSpec? = null
) {
    val layout = LocalAppWindowLayout.current
    val isDark = LocalAppColors.current.isDark
    val density = LocalDensity.current
    val glassConfig = LocalLiquidGlassConfig.current
    val outerLayoutDirection = LocalLayoutDirection.current
    val scope = rememberCoroutineScope()

    val targetHorizontalBias = if (edge == SideNavBarEdge.LEFT) -1f else 1f
    val targetVerticalBias = (-1f + 2f * verticalBias.coerceIn(0f, 1f)).coerceIn(-1f, 1f)

    val animatedHorizontalBias by animateFloatAsState(
        targetValue = targetHorizontalBias,
        animationSpec = spring(dampingRatio = 0.80f, stiffness = 340f),
        label = "sideNavHorizontalBias"
    )
    val animatedVerticalBias by animateFloatAsState(
        targetValue = targetVerticalBias,
        animationSpec = spring(dampingRatio = 0.80f, stiffness = 340f),
        label = "sideNavVerticalBias"
    )

    val widthLevel = navBarConfig.clampedBarWidthLevel
    // Vertical length (slotHeight, verticalPadding, pillHeight) stays 100% FIXED across levels 1..7.
    val slotHeight = if (layout.isTablet) 48.dp else 46.dp
    val verticalPadding = 4.dp

    val pillWidth = if (layout.isTablet) {
        when (widthLevel) {
            1 -> 40.dp
            2 -> 43.dp
            3 -> 45.dp
            4 -> 48.dp
            5 -> 51.dp
            6 -> 53.dp
            else -> 56.dp
        }
    } else {
        when (widthLevel) {
            1 -> 38.dp
            2 -> 41.dp
            3 -> 43.dp
            4 -> 46.dp
            5 -> 49.dp
            6 -> 51.dp
            else -> 54.dp
        }
    }
    val sideIconSize = if (layout.isTablet) {
        when (widthLevel) {
            1 -> 21.dp
            2 -> 23.dp
            3 -> 24.dp
            4 -> 26.dp
            5 -> 28.dp
            6 -> 30.dp
            else -> 32.dp
        }
    } else {
        when (widthLevel) {
            1 -> 20.dp
            2 -> 22.dp
            3 -> 23.dp
            4 -> 25.dp
            5 -> 27.dp
            6 -> 29.dp
            else -> 31.dp
        }
    }
    val bleed = 16.dp
    val pillHeight = slotHeight * SIDE_TAB_COUNT + verticalPadding * 2
    val railOuterWidth = pillWidth + bleed * 2
    val railOuterHeight = pillHeight + bleed * 2

    val buttonSize = (pillWidth - 2.dp).coerceIn(36.dp, 52.dp)
    val companionDetailIconSize = (buttonSize.value * 0.45f).roundToInt().dp.coerceIn(17.dp, 23.dp)
    val buttonGap = 8.dp
    val railGap = 9.dp
    val maxDragDisplacementDp = 20.dp
    val mergeThresholdDp = METABALL_DEFAULT_MERGE_THRESHOLD_DP.dp
    val circleIconTint = if (isDark) Color(0xFFF5F5F7) else Color(0xFF1C1C1E)
    val syncedButtonTuning = resolveRoleSurfaceTuning(
        glassConfig = glassConfig,
        sectionStyle = glassConfig.buttonsAndPillsStyle,
        role = GlassSurfaceRole.BUTTON_OR_PILL,
        isDark = isDark
    )
    val circleSurfaceColor = resolveButtonCompanionSurfaceColor(
        buttonsStyle = glassConfig.buttonsAndPillsStyle,
        syncedTuning = syncedButtonTuning,
        isDark = isDark
    )

    val backDrag = remember { SideCompanionDragState() }
    val shareDrag = remember { SideCompanionDragState() }
    val todayAccountDrag = remember { SideCompanionDragState() }
    val todayInstalledDrag = remember { SideCompanionDragState() }
    val todayGitHubDrag = remember { SideCompanionDragState() }
    val todayUpdatesDrag = remember { SideCompanionDragState() }
    val queueDrag = remember { SideCompanionDragState() }
    val queueEntryGlideX = remember { Animatable(0f) }
    val queueEntryGlideY = remember { Animatable(0f) }
    var lastHandledGlideToken by remember { mutableLongStateOf(downloadQueueOrb?.glideToken ?: 0L) }
    val sideLiveOffset = remember { SideNavBarLiveOffset() }
    val isOverlayOpen = LocalMetaballOverlayOpen.current

    val hasBack = onBackClick != null
    val hasShare = onShareClick != null
    val isDetailCompanionMode = hasBack || hasShare
    val showTodayActions = !isDetailCompanionMode && todayQuickActions != null
    val hasQueueOrb = downloadQueueOrb != null
    val isQueueOrbGliding by remember {
        derivedStateOf { abs(queueEntryGlideX.value) > 1f || abs(queueEntryGlideY.value) > 1f }
    }
    val queueInteractive = hasQueueOrb && downloadQueueOrb?.isMenuOpen != true && !isQueueOrbGliding

    val todayDragMap = remember {
        mapOf(
            SideTodayActionKey.ACCOUNT to todayAccountDrag,
            SideTodayActionKey.INSTALLED to todayInstalledDrag,
            SideTodayActionKey.GITHUB to todayGitHubDrag,
            SideTodayActionKey.UPDATES to todayUpdatesDrag
        )
    }

    LaunchedEffect(isOverlayOpen, showTodayActions, hasQueueOrb, downloadQueueOrb?.isMenuOpen) {
        if (isOverlayOpen) {
            backDrag.snapToRest()
            shareDrag.snapToRest()
            todayAccountDrag.snapToRest()
            todayInstalledDrag.snapToRest()
            todayGitHubDrag.snapToRest()
            todayUpdatesDrag.snapToRest()
            queueDrag.snapToRest()
        } else {
            if (!showTodayActions) {
                todayAccountDrag.snapToRest()
                todayInstalledDrag.snapToRest()
                todayGitHubDrag.snapToRest()
                todayUpdatesDrag.snapToRest()
            }
            if (!hasQueueOrb || downloadQueueOrb?.isMenuOpen == true) {
                queueDrag.snapToRest()
            }
        }
    }

    // Build ordered list of ONLY currently visible Today droplets (closest-to-rail -> outermost).
    val accountCd = stringResource(R.string.settings_account)
    val installedCd = stringResource(
        if (todayQuickActions?.mergeUpdatesWithInstalled == true) {
            R.string.settings_installed_and_updates
        } else {
            R.string.settings_installed
        }
    )
    val githubCd = stringResource(R.string.github_apps_sheet_title)
    val updatesCd = stringResource(R.string.settings_available_updates)
    val githubIcon = ImageVector.vectorResource(R.drawable.ic_github_mark)

    val visibleTodaySpecs: List<SideTodayDropletSpec> = if (showTodayActions && todayQuickActions != null) {
        val routing = computeTopBarDropletRouting(
            updatesCount = todayQuickActions.updatesCount,
            mergeUpdatesWithInstalled = todayQuickActions.mergeUpdatesWithInstalled,
            moveInstalledAppsToSettings = todayQuickActions.moveInstalledAppsToSettings
        )
        buildList(4) {
            add(
                SideTodayDropletSpec(
                    key = SideTodayActionKey.ACCOUNT,
                    contentDescription = accountCd,
                    onClick = todayQuickActions.onOpenAccount,
                    badgeCount = routing.accountBadgeCount
                )
            )
            if (routing.showInstalledDroplet) {
                add(
                    SideTodayDropletSpec(
                        key = SideTodayActionKey.INSTALLED,
                        contentDescription = installedCd,
                        onClick = todayQuickActions.onOpenInstalledApps,
                        badgeCount = routing.installedBadgeCount,
                        icon = Icons.Rounded.Apps
                    )
                )
            }
            if (todayQuickActions.showGitHubQuickButton) {
                add(
                    SideTodayDropletSpec(
                        key = SideTodayActionKey.GITHUB,
                        contentDescription = githubCd,
                        onClick = todayQuickActions.onOpenGitHubApps,
                        icon = githubIcon
                    )
                )
            }
            if (routing.showUpdatesDroplet) {
                add(
                    SideTodayDropletSpec(
                        key = SideTodayActionKey.UPDATES,
                        contentDescription = updatesCd,
                        onClick = todayQuickActions.onOpenAvailableUpdates,
                        badgeCount = routing.updatesBadgeCount,
                        icon = Icons.Rounded.ArrowCircleDown
                    )
                )
            }
        }
    } else {
        emptyList()
    }

    val sdfShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            createMetaballSdfShader()
        } else {
            null
        }
    }
    val slotsBuffer = remember { ArrayList<MetaballSlotInput>(METABALL_MAX_SLOTS) }
    val tintsBuffer = remember { FloatArray(METABALL_MAX_SLOTS * 4) }

    val effectiveTintAlpha = when (navBarConfig.styleMode) {
        NavBarGlassStyle.LIQUID -> navBarConfig.tintOpacity.coerceIn(0f, 1f)
        NavBarGlassStyle.FROSTED -> navBarConfig.tintOpacity.coerceIn(0f, 1f).coerceAtLeast(0.42f)
        NavBarGlassStyle.CLEAR -> navBarConfig.tintOpacity.coerceIn(0f, 1f) * 0.45f
        NavBarGlassStyle.SOLID -> 1f
    }
    val railMetaballTint = when (navBarConfig.styleMode) {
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
    val companionBlurPx = with(density) {
        if (syncedButtonTuning != null) {
            syncedButtonTuning.blurRadiusDp.dp.toPx()
        } else if (glassConfig.buttonsAndPillsStyle == GlassSurfaceStyle.FROSTED) {
            12.dp.toPx()
        } else {
            1.5.dp.toPx()
        }
    }
    val canRunMetaball = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        sdfShader != null &&
        glassConfig.metaballContactEnabled &&
        !glassConfig.isBatterySaverOverrideActive &&
        !isOverlayOpen &&
        (hasBack || hasShare || visibleTodaySpecs.isNotEmpty() || queueInteractive)

    var overlayOriginInRootPx by remember { mutableStateOf<Offset?>(null) }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(
            modifier = modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .displayCutoutPadding()
                .padding(top = 0.dp, bottom = 4.dp, start = 6.dp, end = 6.dp)
                .onGloballyPositioned { coords ->
                    overlayOriginInRootPx = coords.positionInRoot()
                }
                .graphicsLayer { clip = false }
        ) {
            val availableW = maxWidth
            val availableH = maxHeight
            val barFraction = ((animatedVerticalBias + 1f) * 0.5f).coerceIn(0f, 1f)
            val barTopDp = ((availableH - railOuterHeight).coerceAtLeast(0.dp)) * barFraction

            val visiblePillTop = barTopDp + bleed
            val visiblePillBottom = barTopDp + bleed + pillHeight
            val spaceAbove = visiblePillTop.coerceAtLeast(0.dp)
            val spaceBelow = (availableH - visiblePillBottom).coerceAtLeast(0.dp)

            val buttonCount = (if (hasBack) 1 else 0) + (if (hasShare) 1 else 0)
            val clusterHeight = if (buttonCount == 0) {
                0.dp
            } else {
                buttonSize * buttonCount + if (buttonCount == 2) buttonGap else 0.dp
            }
            val neededSpace = clusterHeight + railGap + 4.dp
            val maxButtonTop = (availableH - buttonSize - 4.dp).coerceAtLeast(4.dp)

            val rawBackTopDp: Dp
            val rawShareTopDp: Dp
            when {
                spaceAbove >= spaceBelow && spaceAbove >= neededSpace -> {
                    rawBackTopDp = (visiblePillTop - railGap - buttonSize).coerceIn(4.dp, maxButtonTop)
                    rawShareTopDp = (rawBackTopDp - buttonGap - buttonSize).coerceIn(4.dp, maxButtonTop)
                }
                spaceBelow > spaceAbove && spaceBelow >= neededSpace -> {
                    rawBackTopDp = (visiblePillBottom + railGap).coerceIn(4.dp, maxButtonTop)
                    rawShareTopDp = (rawBackTopDp + buttonSize + buttonGap).coerceIn(4.dp, maxButtonTop)
                }
                else -> {
                    if (spaceAbove >= spaceBelow) {
                        rawBackTopDp = (visiblePillTop - railGap - buttonSize).coerceIn(4.dp, maxButtonTop)
                        rawShareTopDp = (visiblePillBottom + railGap).coerceIn(4.dp, maxButtonTop)
                    } else {
                        rawBackTopDp = (visiblePillBottom + railGap).coerceIn(4.dp, maxButtonTop)
                        rawShareTopDp = (visiblePillTop - railGap - buttonSize).coerceIn(4.dp, maxButtonTop)
                    }
                }
            }

            val animatedBackTopDp by animateDpAsState(
                targetValue = rawBackTopDp,
                animationSpec = spring(dampingRatio = 0.82f, stiffness = 380f),
                label = "sideCompanionBackTop"
            )
            val animatedShareTopDp by animateDpAsState(
                targetValue = rawShareTopDp,
                animationSpec = spring(dampingRatio = 0.82f, stiffness = 380f),
                label = "sideCompanionShareTop"
            )

            val todayButtonSize = if (availableH < 440.dp) {
                (pillWidth - 4.dp).coerceIn(34.dp, 44.dp)
            } else {
                (pillWidth - 4.dp).coerceIn(36.dp, 50.dp)
            }
            val todayIconSize = (todayButtonSize.value * 0.48f).roundToInt().dp.coerceIn(17.dp, 24.dp)
            val todayAvatarSize = (todayButtonSize.value * 0.72f).roundToInt().dp.coerceIn(26.dp, 36.dp)
            val todayButtonRadiusPx = with(density) { (todayButtonSize * 0.5f).toPx() }
            val todayPlacements = computeSideTodayDropletPlacements(
                count = visibleTodaySpecs.size,
                availableH = availableH,
                visiblePillTop = visiblePillTop,
                visiblePillBottom = visiblePillBottom,
                buttonSize = todayButtonSize,
                buttonGap = buttonGap,
                railGap = railGap,
                edge = edge
            )
            val placementByTodayKey = remember(visibleTodaySpecs, todayPlacements) {
                buildMap<SideTodayActionKey, SideDropletPlacement>(visibleTodaySpecs.size) {
                    visibleTodaySpecs.forEachIndexed { idx, spec ->
                        todayPlacements.getOrNull(idx)?.let { put(spec.key, it) }
                    }
                }
            }

            val fallbackTodayTop = (visiblePillTop - railGap - todayButtonSize).coerceIn(4.dp, maxButtonTop)
            val animAccountTopDp by animateDpAsState(
                targetValue = placementByTodayKey[SideTodayActionKey.ACCOUNT]?.topDp ?: fallbackTodayTop,
                animationSpec = spring(dampingRatio = 0.82f, stiffness = 380f),
                label = "sideTodayAccountTop"
            )
            val animAccountOffXDp by animateDpAsState(
                targetValue = placementByTodayKey[SideTodayActionKey.ACCOUNT]?.offsetXFromRailCenterDp ?: 0.dp,
                animationSpec = spring(dampingRatio = 0.82f, stiffness = 380f),
                label = "sideTodayAccountOffX"
            )
            val animInstalledTopDp by animateDpAsState(
                targetValue = placementByTodayKey[SideTodayActionKey.INSTALLED]?.topDp ?: fallbackTodayTop,
                animationSpec = spring(dampingRatio = 0.82f, stiffness = 380f),
                label = "sideTodayInstalledTop"
            )
            val animInstalledOffXDp by animateDpAsState(
                targetValue = placementByTodayKey[SideTodayActionKey.INSTALLED]?.offsetXFromRailCenterDp ?: 0.dp,
                animationSpec = spring(dampingRatio = 0.82f, stiffness = 380f),
                label = "sideTodayInstalledOffX"
            )
            val animGitHubTopDp by animateDpAsState(
                targetValue = placementByTodayKey[SideTodayActionKey.GITHUB]?.topDp ?: fallbackTodayTop,
                animationSpec = spring(dampingRatio = 0.82f, stiffness = 380f),
                label = "sideTodayGitHubTop"
            )
            val animGitHubOffXDp by animateDpAsState(
                targetValue = placementByTodayKey[SideTodayActionKey.GITHUB]?.offsetXFromRailCenterDp ?: 0.dp,
                animationSpec = spring(dampingRatio = 0.82f, stiffness = 380f),
                label = "sideTodayGitHubOffX"
            )
            val animUpdatesTopDp by animateDpAsState(
                targetValue = placementByTodayKey[SideTodayActionKey.UPDATES]?.topDp ?: fallbackTodayTop,
                animationSpec = spring(dampingRatio = 0.82f, stiffness = 380f),
                label = "sideTodayUpdatesTop"
            )
            val animUpdatesOffXDp by animateDpAsState(
                targetValue = placementByTodayKey[SideTodayActionKey.UPDATES]?.offsetXFromRailCenterDp ?: 0.dp,
                animationSpec = spring(dampingRatio = 0.82f, stiffness = 380f),
                label = "sideTodayUpdatesOffX"
            )

            fun animatedTodayPlacement(key: SideTodayActionKey): SideDropletPlacement = when (key) {
                SideTodayActionKey.ACCOUNT -> SideDropletPlacement(animAccountOffXDp, animAccountTopDp)
                SideTodayActionKey.INSTALLED -> SideDropletPlacement(animInstalledOffXDp, animInstalledTopDp)
                SideTodayActionKey.GITHUB -> SideDropletPlacement(animGitHubOffXDp, animGitHubTopDp)
                SideTodayActionKey.UPDATES -> SideDropletPlacement(animUpdatesOffXDp, animUpdatesTopDp)
            }

            // Exact pixel geometry for CPU fast-path proximity gate & AGSL SDF uniforms.
            val railLeftDp = ((availableW - railOuterWidth).coerceAtLeast(0.dp)) *
                ((animatedHorizontalBias + 1f) * 0.5f).coerceIn(0f, 1f)
            val railCenterXPx = with(density) { (railLeftDp + railOuterWidth * 0.5f).toPx() }

            // Outermost dock slot for the minimized Download Queue ball (strictly beyond existing
            // companion buttons so existing buttons never shift when downloads start/minimize/finish).
            val queueBallSize = if (isDetailCompanionMode) buttonSize else todayButtonSize
            val queueStep = queueBallSize + buttonGap
            val queueMaxTop = (availableH - queueBallSize - 4.dp).coerceAtLeast(4.dp)
            val queueInwardOffsetX = if (edge == SideNavBarEdge.RIGHT) {
                -(queueBallSize + 8.dp)
            } else {
                queueBallSize + 8.dp
            }
            val queuePrefersAbove = spaceAbove >= spaceBelow
            val rawQueuePlacement: SideDropletPlacement = when {
                showTodayActions && todayPlacements.isNotEmpty() -> {
                    when {
                        queuePrefersAbove && todayPlacements.all {
                            it.offsetXFromRailCenterDp == 0.dp && it.topDp < visiblePillTop
                        } -> {
                            val topAbove = (todayPlacements.minOfOrNull { it.topDp }
                                ?: (visiblePillTop - railGap - queueBallSize)) - queueStep
                            when {
                                topAbove >= 4.dp -> SideDropletPlacement(0.dp, topAbove)
                                spaceBelow >= railGap + queueBallSize + 4.dp ->
                                    SideDropletPlacement(0.dp, (visiblePillBottom + railGap).coerceIn(4.dp, queueMaxTop))
                                else ->
                                    SideDropletPlacement(queueInwardOffsetX, visiblePillTop.coerceIn(4.dp, queueMaxTop))
                            }
                        }
                        !queuePrefersAbove && todayPlacements.all {
                            it.offsetXFromRailCenterDp == 0.dp && it.topDp >= visiblePillBottom
                        } -> {
                            val topBelow = (todayPlacements.maxOfOrNull { it.topDp }
                                ?: (visiblePillBottom + railGap)) + queueStep
                            when {
                                topBelow <= queueMaxTop -> SideDropletPlacement(0.dp, topBelow)
                                spaceAbove >= railGap + queueBallSize + 4.dp ->
                                    SideDropletPlacement(0.dp, (visiblePillTop - railGap - queueBallSize).coerceIn(4.dp, queueMaxTop))
                                else ->
                                    SideDropletPlacement(queueInwardOffsetX, (visiblePillBottom - queueBallSize).coerceIn(4.dp, queueMaxTop))
                            }
                        }
                        else -> {
                            computeSideTodayDropletPlacements(
                                count = visibleTodaySpecs.size + 1,
                                availableH = availableH,
                                visiblePillTop = visiblePillTop,
                                visiblePillBottom = visiblePillBottom,
                                buttonSize = todayButtonSize,
                                buttonGap = buttonGap,
                                railGap = railGap,
                                edge = edge
                            ).last()
                        }
                    }
                }
                isDetailCompanionMode -> {
                    val detailTops = buildList(2) {
                        if (hasBack) add(rawBackTopDp)
                        if (hasShare) add(rawShareTopDp)
                    }
                    when {
                        detailTops.all { it < visiblePillTop } -> {
                            val topAbove = detailTops.min() - queueStep
                            when {
                                topAbove >= 4.dp -> SideDropletPlacement(0.dp, topAbove)
                                spaceBelow >= railGap + queueBallSize + 4.dp ->
                                    SideDropletPlacement(0.dp, (visiblePillBottom + railGap).coerceIn(4.dp, queueMaxTop))
                                else ->
                                    SideDropletPlacement(queueInwardOffsetX, visiblePillTop.coerceIn(4.dp, queueMaxTop))
                            }
                        }
                        detailTops.all { it >= visiblePillBottom } -> {
                            val topBelow = detailTops.max() + queueStep
                            when {
                                topBelow <= queueMaxTop -> SideDropletPlacement(0.dp, topBelow)
                                spaceAbove >= railGap + queueBallSize + 4.dp ->
                                    SideDropletPlacement(0.dp, (visiblePillTop - railGap - queueBallSize).coerceIn(4.dp, queueMaxTop))
                                else ->
                                    SideDropletPlacement(queueInwardOffsetX, (visiblePillBottom - queueBallSize).coerceIn(4.dp, queueMaxTop))
                            }
                        }
                        else -> {
                            val topAbove = detailTops.min() - queueStep
                            val topBelow = detailTops.max() + queueStep
                            when {
                                topAbove >= 4.dp -> SideDropletPlacement(0.dp, topAbove)
                                topBelow <= queueMaxTop -> SideDropletPlacement(0.dp, topBelow)
                                else ->
                                    SideDropletPlacement(queueInwardOffsetX, visiblePillTop.coerceIn(4.dp, queueMaxTop))
                            }
                        }
                    }
                }
                else -> {
                    if (queuePrefersAbove) {
                        SideDropletPlacement(0.dp, (visiblePillTop - railGap - queueBallSize).coerceIn(4.dp, queueMaxTop))
                    } else {
                        SideDropletPlacement(0.dp, (visiblePillBottom + railGap).coerceIn(4.dp, queueMaxTop))
                    }
                }
            }
            val animQueueTopDp by animateDpAsState(
                targetValue = rawQueuePlacement.topDp,
                animationSpec = spring(dampingRatio = 0.82f, stiffness = 380f),
                label = "sideQueueDockTop"
            )
            val animQueueOffXDp by animateDpAsState(
                targetValue = rawQueuePlacement.offsetXFromRailCenterDp,
                animationSpec = spring(dampingRatio = 0.82f, stiffness = 380f),
                label = "sideQueueDockOffX"
            )
            val queueButtonRadiusPx = with(density) { (queueBallSize * 0.5f).toPx() }
            val currentOverlayOrigin = overlayOriginInRootPx
            LaunchedEffect(downloadQueueOrb?.glideToken, currentOverlayOrigin != null) {
                val spec = downloadQueueOrb ?: return@LaunchedEffect
                if (spec.glideToken <= lastHandledGlideToken) return@LaunchedEffect
                val origin = currentOverlayOrigin ?: return@LaunchedEffect
                lastHandledGlideToken = spec.glideToken
                val glideStart = spec.glideStartCenterInRootPx
                if (glideStart != null) {
                    val slotCenterX = railCenterXPx + with(density) { rawQueuePlacement.offsetXFromRailCenterDp.toPx() }
                    val slotCenterY = with(density) { (rawQueuePlacement.topDp + queueBallSize * 0.5f).toPx() }
                    val startDx = (glideStart.x - origin.x) - slotCenterX
                    val startDy = (glideStart.y - origin.y) - slotCenterY
                    queueEntryGlideX.snapTo(startDx)
                    queueEntryGlideY.snapTo(startDy)
                    launch {
                        queueEntryGlideX.animateTo(0f, spring(dampingRatio = 0.82f, stiffness = 340f))
                    }
                    launch {
                        queueEntryGlideY.animateTo(0f, spring(dampingRatio = 0.82f, stiffness = 340f))
                    }
                } else {
                    queueEntryGlideX.snapTo(0f)
                    queueEntryGlideY.snapTo(0f)
                }
            }
            val pillHalfWPx = with(density) { (pillWidth * 0.5f).toPx() }
            val pillHalfHPx = with(density) { (pillHeight * 0.5f).toPx() }
            val pillCenterYPx = with(density) { (visiblePillTop + pillHeight * 0.5f).toPx() }
            val buttonRadiusPx = with(density) { (buttonSize * 0.5f).toPx() }
            val backCenterYPx = with(density) { (animatedBackTopDp + buttonSize * 0.5f).toPx() }
            val shareCenterYPx = with(density) { (animatedShareTopDp + buttonSize * 0.5f).toPx() }
            val mergeThresholdPx = with(density) { mergeThresholdDp.toPx() }
            val railCaptureThresholdPx = mergeThresholdPx
            val maxDragPx = with(density) { maxDragDisplacementDp.toPx() }
            val minPullPx = with(density) { 2.dp.toPx() }
            val maxPullPx = with(density) { 4.dp.toPx() }
            val magneticMaxDistPx = with(density) { (buttonSize + buttonGap + 24.dp).toPx() }
            val hasInwardOverflow = todayPlacements.any { it.offsetXFromRailCenterDp != 0.dp } ||
                (hasQueueOrb && rawQueuePlacement.offsetXFromRailCenterDp != 0.dp)
            val extraInwardBleedDp = if (hasInwardOverflow) todayButtonSize + 12.dp else 0.dp
            val metaballStripBleedDp = 36.dp
            val verticalBleedPxInt = with(density) { 36.dp.toPx() }.roundToInt()
            val padY = verticalBleedPxInt.toFloat()
            val leftBleedDp = metaballStripBleedDp + if (edge == SideNavBarEdge.RIGHT) extraInwardBleedDp else 0.dp
            val rightBleedDp = metaballStripBleedDp + if (edge == SideNavBarEdge.LEFT) extraInwardBleedDp else 0.dp
            val stripLeftDp = (railLeftDp - leftBleedDp).coerceAtLeast(0.dp)
            val stripWidthDp = (railOuterWidth + leftBleedDp + rightBleedDp).coerceAtMost(availableW - stripLeftDp)
            val stripLeftPx = with(density) { stripLeftDp.toPx() }

            fun todayRestCenterPx(key: SideTodayActionKey): Offset {
                val p = animatedTodayPlacement(key)
                return Offset(
                    x = railCenterXPx + with(density) { p.offsetXFromRailCenterDp.toPx() },
                    y = with(density) { (p.topDp + todayButtonSize * 0.5f).toPx() }
                )
            }

            fun queueRestCenterPx(): Offset = Offset(
                x = railCenterXPx + with(density) { animQueueOffXDp.toPx() },
                y = with(density) { (animQueueTopDp + queueBallSize * 0.5f).toPx() }
            )

            val queueMagneticOffset: () -> Offset = {
                if (!queueInteractive || queueDrag.isDragging || !glassConfig.metaballContactEnabled) {
                    Offset.Zero
                } else {
                    val ownCenter = queueRestCenterPx()
                    var accX = 0f
                    var accY = 0f
                    if (isDetailCompanionMode) {
                        if (hasBack && backDrag.isMovingOrReturning) {
                            val pull = computeMagneticAttraction(
                                ownCenter = ownCenter,
                                neighborCenter = Offset(railCenterXPx + backDrag.offsetX.value, backCenterYPx + backDrag.offsetY.value),
                                neighborDragMagPx = hypot(backDrag.offsetX.value, backDrag.offsetY.value),
                                maxDragPx = maxDragPx,
                                minPullPx = minPullPx,
                                maxPullPx = maxPullPx,
                                maxDistPx = magneticMaxDistPx
                            )
                            accX += pull.x
                            accY += pull.y
                        }
                        if (hasShare && shareDrag.isMovingOrReturning) {
                            val pull = computeMagneticAttraction(
                                ownCenter = ownCenter,
                                neighborCenter = Offset(railCenterXPx + shareDrag.offsetX.value, shareCenterYPx + shareDrag.offsetY.value),
                                neighborDragMagPx = hypot(shareDrag.offsetX.value, shareDrag.offsetY.value),
                                maxDragPx = maxDragPx,
                                minPullPx = minPullPx,
                                maxPullPx = maxPullPx,
                                maxDistPx = magneticMaxDistPx
                            )
                            accX += pull.x
                            accY += pull.y
                        }
                    } else if (showTodayActions) {
                        for (other in visibleTodaySpecs) {
                            val otherDrag = todayDragMap[other.key] ?: continue
                            if (!otherDrag.isMovingOrReturning) continue
                            val otherRest = todayRestCenterPx(other.key)
                            val pull = computeMagneticAttraction(
                                ownCenter = ownCenter,
                                neighborCenter = Offset(
                                    otherRest.x + otherDrag.offsetX.value,
                                    otherRest.y + otherDrag.offsetY.value
                                ),
                                neighborDragMagPx = hypot(otherDrag.offsetX.value, otherDrag.offsetY.value),
                                maxDragPx = maxDragPx,
                                minPullPx = minPullPx,
                                maxPullPx = maxPullPx,
                                maxDistPx = magneticMaxDistPx
                            )
                            accX += pull.x
                            accY += pull.y
                        }
                    }
                    Offset(accX, accY)
                }
            }

            fun computeQueueSlot(): PackedMetaballSlot {
                val rest = queueRestCenterPx()
                val mag = queueMagneticOffset()
                val scaledR = queueButtonRadiusPx * queueDrag.pressScale.value
                return PackedMetaballSlot(
                    centerX = rest.x + queueDrag.offsetX.value + mag.x,
                    centerY = rest.y + queueDrag.offsetY.value + mag.y,
                    halfWidth = scaledR,
                    halfHeight = scaledR,
                    radius = scaledR
                )
            }

            fun todayMagneticOffsetFor(key: SideTodayActionKey): Offset {
                if (!showTodayActions || !glassConfig.metaballContactEnabled) return Offset.Zero
                val ownDrag = todayDragMap[key] ?: return Offset.Zero
                if (ownDrag.isDragging) return Offset.Zero
                val ownCenter = todayRestCenterPx(key)
                var accX = 0f
                var accY = 0f
                for (other in visibleTodaySpecs) {
                    if (other.key == key) continue
                    val otherDrag = todayDragMap[other.key] ?: continue
                    if (!otherDrag.isMovingOrReturning) continue
                    val otherRest = todayRestCenterPx(other.key)
                    val pull = computeMagneticAttraction(
                        ownCenter = ownCenter,
                        neighborCenter = Offset(
                            otherRest.x + otherDrag.offsetX.value,
                            otherRest.y + otherDrag.offsetY.value
                        ),
                        neighborDragMagPx = hypot(otherDrag.offsetX.value, otherDrag.offsetY.value),
                        maxDragPx = maxDragPx,
                        minPullPx = minPullPx,
                        maxPullPx = maxPullPx,
                        maxDistPx = magneticMaxDistPx
                    )
                    accX += pull.x
                    accY += pull.y
                }
                if (queueInteractive && queueDrag.isMovingOrReturning) {
                    val qRest = queueRestCenterPx()
                    val pull = computeMagneticAttraction(
                        ownCenter = ownCenter,
                        neighborCenter = Offset(qRest.x + queueDrag.offsetX.value, qRest.y + queueDrag.offsetY.value),
                        neighborDragMagPx = hypot(queueDrag.offsetX.value, queueDrag.offsetY.value),
                        maxDragPx = maxDragPx,
                        minPullPx = minPullPx,
                        maxPullPx = maxPullPx,
                        maxDistPx = magneticMaxDistPx
                    )
                    accX += pull.x
                    accY += pull.y
                }
                return Offset(accX, accY)
            }

            fun computeTodaySlot(key: SideTodayActionKey): PackedMetaballSlot {
                val rest = todayRestCenterPx(key)
                val drag = todayDragMap[key] ?: todayAccountDrag
                val mag = todayMagneticOffsetFor(key)
                val scaledR = todayButtonRadiusPx * drag.pressScale.value
                return PackedMetaballSlot(
                    centerX = rest.x + drag.offsetX.value + mag.x,
                    centerY = rest.y + drag.offsetY.value + mag.y,
                    halfWidth = scaledR,
                    halfHeight = scaledR,
                    radius = scaledR
                )
            }

            val backMagneticOffset: () -> Offset = {
                if (!hasBack || backDrag.isDragging || !glassConfig.metaballContactEnabled) {
                    Offset.Zero
                } else {
                    val ownCenter = Offset(railCenterXPx, backCenterYPx)
                    var accX = 0f
                    var accY = 0f
                    if (hasShare && shareDrag.isMovingOrReturning) {
                        val pull = computeMagneticAttraction(
                            ownCenter = ownCenter,
                            neighborCenter = Offset(
                                railCenterXPx + shareDrag.offsetX.value,
                                shareCenterYPx + shareDrag.offsetY.value
                            ),
                            neighborDragMagPx = hypot(shareDrag.offsetX.value, shareDrag.offsetY.value),
                            maxDragPx = maxDragPx,
                            minPullPx = minPullPx,
                            maxPullPx = maxPullPx,
                            maxDistPx = magneticMaxDistPx
                        )
                        accX += pull.x
                        accY += pull.y
                    }
                    if (queueInteractive && queueDrag.isMovingOrReturning) {
                        val qRest = queueRestCenterPx()
                        val pull = computeMagneticAttraction(
                            ownCenter = ownCenter,
                            neighborCenter = Offset(qRest.x + queueDrag.offsetX.value, qRest.y + queueDrag.offsetY.value),
                            neighborDragMagPx = hypot(queueDrag.offsetX.value, queueDrag.offsetY.value),
                            maxDragPx = maxDragPx,
                            minPullPx = minPullPx,
                            maxPullPx = maxPullPx,
                            maxDistPx = magneticMaxDistPx
                        )
                        accX += pull.x
                        accY += pull.y
                    }
                    Offset(accX, accY)
                }
            }

            val shareMagneticOffset: () -> Offset = {
                if (!hasShare || shareDrag.isDragging || !glassConfig.metaballContactEnabled) {
                    Offset.Zero
                } else {
                    val ownCenter = Offset(railCenterXPx, shareCenterYPx)
                    var accX = 0f
                    var accY = 0f
                    if (hasBack && backDrag.isMovingOrReturning) {
                        val pull = computeMagneticAttraction(
                            ownCenter = ownCenter,
                            neighborCenter = Offset(
                                railCenterXPx + backDrag.offsetX.value,
                                backCenterYPx + backDrag.offsetY.value
                            ),
                            neighborDragMagPx = hypot(backDrag.offsetX.value, backDrag.offsetY.value),
                            maxDragPx = maxDragPx,
                            minPullPx = minPullPx,
                            maxPullPx = maxPullPx,
                            maxDistPx = magneticMaxDistPx
                        )
                        accX += pull.x
                        accY += pull.y
                    }
                    if (queueInteractive && queueDrag.isMovingOrReturning) {
                        val qRest = queueRestCenterPx()
                        val pull = computeMagneticAttraction(
                            ownCenter = ownCenter,
                            neighborCenter = Offset(qRest.x + queueDrag.offsetX.value, qRest.y + queueDrag.offsetY.value),
                            neighborDragMagPx = hypot(queueDrag.offsetX.value, queueDrag.offsetY.value),
                            maxDragPx = maxDragPx,
                            minPullPx = minPullPx,
                            maxPullPx = maxPullPx,
                            maxDistPx = magneticMaxDistPx
                        )
                        accX += pull.x
                        accY += pull.y
                    }
                    Offset(accX, accY)
                }
            }

            fun computeRailSlot(): PackedMetaballSlot = PackedMetaballSlot(
                centerX = railCenterXPx + sideLiveOffset.jellyXState.floatValue,
                centerY = pillCenterYPx + sideLiveOffset.jellyYState.floatValue,
                halfWidth = pillHalfWPx,
                halfHeight = pillHalfHPx,
                radius = pillHalfWPx
            )

            fun computeBackSlot(): PackedMetaballSlot {
                val mag = backMagneticOffset()
                val scaledR = buttonRadiusPx * backDrag.pressScale.value
                return PackedMetaballSlot(
                    centerX = railCenterXPx + backDrag.offsetX.value + mag.x,
                    centerY = backCenterYPx + backDrag.offsetY.value + mag.y,
                    halfWidth = scaledR,
                    halfHeight = scaledR,
                    radius = scaledR
                )
            }

            fun computeShareSlot(): PackedMetaballSlot {
                val mag = shareMagneticOffset()
                val scaledR = buttonRadiusPx * shareDrag.pressScale.value
                return PackedMetaballSlot(
                    centerX = railCenterXPx + shareDrag.offsetX.value + mag.x,
                    centerY = shareCenterYPx + shareDrag.offsetY.value + mag.y,
                    halfWidth = scaledR,
                    halfHeight = scaledR,
                    radius = scaledR
                )
            }

            // Strict 0% idle, tap & free-drag GPU gate: AGSL RuntimeShader mounts ONLY for the
            // exact companion button(s) (and rail, if within 6.dp) that are actively within
            // `mergeThresholdPx` of another element. Non-merging elements stay 100% on native
            // `kyant drawBackdrop` so resting, free drag, and fusion are optically indistinguishable.
            val mergeState by remember(
                canRunMetaball,
                hasBack,
                hasShare,
                visibleTodaySpecs,
                queueInteractive,
                railCenterXPx,
                pillCenterYPx,
                backCenterYPx,
                shareCenterYPx,
                mergeThresholdPx,
                railCaptureThresholdPx
            ) {
                derivedStateOf {
                    if (!canRunMetaball || sideLiveOffset.isDropletActiveState.value) {
                        return@derivedStateOf (emptySet<String>() to false)
                    }
                    val anyMoving = (queueInteractive && queueDrag.isMovingOrReturning) || if (isDetailCompanionMode) {
                        (hasBack && backDrag.isMovingOrReturning) || (hasShare && shareDrag.isMovingOrReturning)
                    } else {
                        visibleTodaySpecs.any { spec -> todayDragMap[spec.key]?.isMovingOrReturning == true }
                    }
                    if (!anyMoving) {
                        return@derivedStateOf (emptySet<String>() to false)
                    }

                    val activeSlots = ArrayList<Pair<String, PackedMetaballSlot>>(5)
                    if (isDetailCompanionMode) {
                        if (hasBack) activeSlots.add("back" to computeBackSlot())
                        if (hasShare) activeSlots.add("share" to computeShareSlot())
                    } else {
                        for (spec in visibleTodaySpecs) {
                            activeSlots.add(spec.key.name to computeTodaySlot(spec.key))
                        }
                    }
                    if (queueInteractive) {
                        activeSlots.add("queue" to computeQueueSlot())
                    }

                    val merging = LinkedHashSet<String>(4)
                    for (i in 0 until activeSlots.size) {
                        val (idA, slotA) = activeSlots[i]
                        for (j in i + 1 until activeSlots.size) {
                            val (idB, slotB) = activeSlots[j]
                            if (computePairEdgeGap(slotA, slotB) <= mergeThresholdPx) {
                                merging.add(idA)
                                merging.add(idB)
                            }
                        }
                    }

                    var nearRail = false
                    val railSlot = computeRailSlot()
                    for ((id, slot) in activeSlots) {
                        if (computeVerticalCapsuleCircleEdgeGap(
                                slot.centerX, slot.centerY, slot.radius,
                                railSlot.centerX, railSlot.centerY, pillHalfWPx, pillHalfHPx
                            ) <= railCaptureThresholdPx
                        ) {
                            merging.add(id)
                            nearRail = true
                        }
                    }

                    (merging as Set<String>) to nearRail
                }
            }
            val mergingCompanionIds = mergeState.first
            val includeRailInAgsl = mergeState.second
            val shouldMountMetaballAgsl = mergingCompanionIds.isNotEmpty() &&
                (mergingCompanionIds.size + if (includeRailInAgsl) 1 else 0) >= 2

            // Zero-recomposition contact-localized DstOut cutout for the native Side rail's
            // 0.75.dp border — read strictly inside the border's `drawWithContent` so ONLY the
            // tiny arc directly inside the liquid neck opens while the rail stays 100% native.
            val railBorderCutoutProvider: () -> SideRailBorderCutout? = {
                if (!includeRailInAgsl) {
                    null
                } else {
                    val railSlot = computeRailSlot()
                    var bestSlot: PackedMetaballSlot? = null
                    var bestK = 0f
                    if (isDetailCompanionMode) {
                        if (hasBack) {
                            val b = computeBackSlot()
                            val k = computePairMetaballK(railSlot, b, density.density)
                            if (k > bestK) {
                                bestK = k
                                bestSlot = b
                            }
                        }
                        if (hasShare) {
                            val s = computeShareSlot()
                            val k = computePairMetaballK(railSlot, s, density.density)
                            if (k > bestK) {
                                bestK = k
                                bestSlot = s
                            }
                        }
                    } else {
                        for (spec in visibleTodaySpecs) {
                            val tSlot = computeTodaySlot(spec.key)
                            val k = computePairMetaballK(railSlot, tSlot, density.density)
                            if (k > bestK) {
                                bestK = k
                                bestSlot = tSlot
                            }
                        }
                    }
                    if (queueInteractive) {
                        val qSlot = computeQueueSlot()
                        val k = computePairMetaballK(railSlot, qSlot, density.density)
                        if (k > bestK) {
                            bestK = k
                            bestSlot = qSlot
                        }
                    }
                    val target = bestSlot
                    if (target == null || bestK <= 0.5f) {
                        null
                    } else {
                        val segHalf = (pillHalfHPx - pillHalfWPx).coerceAtLeast(0f)
                        val clampedDy = (target.centerY - railSlot.centerY).coerceIn(-segHalf, segHalf)
                        val dx = target.centerX - railSlot.centerX
                        val dy = target.centerY - (railSlot.centerY + clampedDy)
                        val len = hypot(dx, dy)
                        val ux = if (len > 0.0001f) dx / len else 0f
                        val uy = if (len > 0.0001f) dy / len else -1f
                        val contactX = railSlot.centerX + ux * pillHalfWPx
                        val contactY = railSlot.centerY + clampedDy + uy * pillHalfWPx
                        SideRailBorderCutout(
                            localCenterX = contactX - (railSlot.centerX - pillHalfWPx),
                            localCenterY = contactY - (railSlot.centerY - pillHalfHPx),
                            radiusPx = (bestK * 1.15f).coerceAtLeast(0f)
                        )
                    }
                }
            }

            // 1. FIRST: Main vertical Side rail — ALWAYS 100% native `alpha = 1f` (never hidden
            // or redrawn by AGSL during companion fusion; only its 0.75.dp rim opens at contact).
            Box(
                modifier = Modifier
                    .align(BiasAlignment(horizontalBias = animatedHorizontalBias, verticalBias = -1f))
                    .offset(y = barTopDp)
                    .graphicsLayer { clip = false }
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides outerLayoutDirection) {
                    SideLiquidGlassNavigationBar(
                        selectedTab = selectedTab,
                        onTab = onTab,
                        screenBackdrop = screenBackdrop,
                        navBarConfig = navBarConfig,
                        tabOrder = tabOrder,
                        pillWidth = pillWidth,
                        slotHeight = slotHeight,
                        verticalPadding = verticalPadding,
                        iconSize = sideIconSize,
                        bleed = bleed,
                        interactive = interactive,
                        liveOffset = sideLiveOffset,
                        railBorderCutout = railBorderCutoutProvider
                    )
                }
            }

            // 2. SECOND: Contact-localized AGSL metaball layer ABOVE the native Side rail and
            // BELOW companion foreground icons/badges. When `hasRailSlot == true`, emits pixels
            // strictly for the merging companion button(s) + liquid neck + soft 8.dp cap feather.
            if (shouldMountMetaballAgsl && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && sdfShader != null) {
                val fallbackBackdropColor = if (isDark) Color(0xFF000000) else Color(0xFFF2F2F7)
                val activeSurfaceMode = when (glassConfig.buttonsAndPillsStyle) {
                    GlassSurfaceStyle.SOLID -> METABALL_SURFACE_SOLID
                    GlassSurfaceStyle.FROSTED -> METABALL_SURFACE_FROSTED
                    GlassSurfaceStyle.LIQUID_GLASS -> METABALL_SURFACE_LIQUID
                }
                val activeButtonDiameterPx = with(density) {
                    (if (isDetailCompanionMode) buttonSize else todayButtonSize).toPx()
                }
                val (btnLensH, btnLensA) = if (activeSurfaceMode == METABALL_SURFACE_LIQUID) {
                    if (syncedButtonTuning != null) {
                        syncedButtonTuning.clampLensForSize(activeButtonDiameterPx, density.density)
                    } else {
                        with(density) {
                            14.dp.toPx().coerceAtMost(activeButtonDiameterPx * 0.32f) to
                                26.dp.toPx().coerceAtMost(activeButtonDiameterPx * 0.56f)
                        }
                    }
                } else {
                    0f to 0f
                }
                val btnHighlightAlpha = syncedButtonTuning?.highlightAlpha ?: if (isDark) 0.85f else 0.95f
                val effectiveRailSlotTint = if (activeSurfaceMode == METABALL_SURFACE_SOLID) {
                    railMetaballTint.copy(alpha = 1f)
                } else {
                    railMetaballTint
                }
                val effectiveBtnSlotTint = if (activeSurfaceMode == METABALL_SURFACE_SOLID) {
                    circleSurfaceColor.copy(alpha = 1f)
                } else {
                    circleSurfaceColor
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .offset(x = stripLeftDp)
                        .width(stripWidthDp)
                        .height(availableH)
                        .layout { measurable, constraints ->
                            val extraV = verticalBleedPxInt * 2
                            val h = (constraints.maxHeight + extraV).coerceAtLeast(1)
                            val w = constraints.maxWidth.coerceAtLeast(1)
                            val placeable = measurable.measure(
                                constraints.copy(minWidth = w, maxWidth = w, minHeight = h, maxHeight = h)
                            )
                            layout(constraints.maxWidth, constraints.maxHeight) {
                                placeable.place(0, -verticalBleedPxInt)
                            }
                        }
                        .graphicsLayer {
                            clip = false
                            if (size.width <= 1f || size.height <= 1f) {
                                alpha = 0f
                                renderEffect = null
                                return@graphicsLayer
                            }
                            alpha = 1f
                            slotsBuffer.clear()
                            var slotIdx = 0
                            fun pushSlot(slot: PackedMetaballSlot, tint: Color) {
                                if (slotIdx >= METABALL_MAX_SLOTS) return
                                slotsBuffer.add(
                                    MetaballSlotInput(
                                        centerX = slot.centerX - stripLeftPx,
                                        centerY = slot.centerY + padY,
                                        halfWidth = slot.halfWidth,
                                        halfHeight = slot.halfHeight,
                                        cornerRadius = slot.radius
                                    )
                                )
                                val base = slotIdx * 4
                                tintsBuffer[base] = tint.red
                                tintsBuffer[base + 1] = tint.green
                                tintsBuffer[base + 2] = tint.blue
                                tintsBuffer[base + 3] = tint.alpha
                                slotIdx++
                            }
                            if (includeRailInAgsl) {
                                pushSlot(computeRailSlot(), effectiveRailSlotTint)
                            }
                            if (isDetailCompanionMode) {
                                if (hasBack && "back" in mergingCompanionIds) {
                                    pushSlot(computeBackSlot(), effectiveBtnSlotTint)
                                }
                                if (hasShare && "share" in mergingCompanionIds) {
                                    pushSlot(computeShareSlot(), effectiveBtnSlotTint)
                                }
                            } else {
                                for (spec in visibleTodaySpecs) {
                                    if (spec.key.name in mergingCompanionIds) {
                                        pushSlot(computeTodaySlot(spec.key), effectiveBtnSlotTint)
                                    }
                                }
                            }
                            if (queueInteractive && "queue" in mergingCompanionIds) {
                                pushSlot(computeQueueSlot(), effectiveBtnSlotTint)
                            }
                            if (slotsBuffer.size < 2) {
                                alpha = 0f
                                renderEffect = null
                                return@graphicsLayer
                            }
                            while (slotIdx < METABALL_MAX_SLOTS) {
                                val base = slotIdx * 4
                                tintsBuffer[base] = effectiveRailSlotTint.red
                                tintsBuffer[base + 1] = effectiveRailSlotTint.green
                                tintsBuffer[base + 2] = effectiveRailSlotTint.blue
                                tintsBuffer[base + 3] = effectiveRailSlotTint.alpha
                                slotIdx++
                            }
                            val packed = packMetaballUniforms(slotsBuffer, padPx = 0f)
                            renderEffect = buildMetaballRenderEffect(
                                shader = sdfShader,
                                packed = packed,
                                slotTints = tintsBuffer,
                                density = density.density,
                                isDark = isDark,
                                layerWidth = size.width,
                                layerHeight = size.height,
                                metaballEnabled = true,
                                refractionScale = if (activeSurfaceMode == METABALL_SURFACE_LIQUID && btnLensH >= 0.75f && btnLensA >= 0.75f) 1f else 0f,
                                caScale = if (activeSurfaceMode == METABALL_SURFACE_LIQUID) {
                                    syncedButtonTuning?.agslCaScale ?: 1f
                                } else {
                                    0f
                                },
                                rimScale = syncedButtonTuning?.agslRimScale ?: 1f,
                                shadowScale = syncedButtonTuning?.agslShadowScale ?: 1f,
                                sheenScale = if (activeSurfaceMode == METABALL_SURFACE_SOLID) {
                                    0f
                                } else {
                                    syncedButtonTuning?.agslSheenScale ?: 1f
                                },
                                btnLensHeightPx = btnLensH,
                                btnLensAmountPx = btnLensA,
                                hasRailSlot = includeRailInAgsl,
                                highlightAlpha = btnHighlightAlpha,
                                surfaceMode = activeSurfaceMode
                            )
                        }
                ) {
                    if (activeSurfaceMode == METABALL_SURFACE_SOLID) {
                        // ZERO drawBackdrop, ZERO backdrop copy, ZERO GPU blur in SOLID mode.
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .drawBehind { drawRect(Color.Black) }
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .drawBackdrop(
                                    backdrop = screenBackdrop,
                                    shape = { RectangleShape },
                                    effects = {
                                        if (syncedButtonTuning?.vibrancy ?: true) {
                                            vibrancy()
                                        }
                                        if (companionBlurPx > 0.5f) {
                                            blur(companionBlurPx)
                                        }
                                    },
                                    highlight = { null },
                                    shadow = { null },
                                    onDrawBackdrop = { drawBackdrop ->
                                        drawRect(fallbackBackdropColor)
                                        drawBackdrop()
                                    }
                                )
                        )
                    }
                }
            }

            // Companion draggable Back droplet aligned 1:1 to the horizontal center of the Side rail.
            Box(
                modifier = Modifier
                    .align(BiasAlignment(horizontalBias = animatedHorizontalBias, verticalBias = -1f))
                    .offset(y = animatedBackTopDp)
                    .width(railOuterWidth)
                    .graphicsLayer { clip = false },
                contentAlignment = Alignment.Center
            ) {
                AnimatedVisibility(
                    visible = hasBack,
                    enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.85f, animationSpec = tween(180)),
                    exit = fadeOut(tween(140)) + scaleOut(targetScale = 0.85f, animationSpec = tween(140))
                ) {
                    CompositionLocalProvider(LocalLayoutDirection provides outerLayoutDirection) {
                        SideCompanionMetaballCircleButton(
                            icon = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.common_back),
                            onClick = { onBackClick?.invoke() },
                            dragState = backDrag,
                            magneticOffset = backMagneticOffset,
                            isRenderedByAgsl = "back" in mergingCompanionIds,
                            backdrop = screenBackdrop,
                            buttonsStyle = glassConfig.buttonsAndPillsStyle,
                            isGlassActive = !glassConfig.isBatterySaverOverrideActive,
                            syncedTuning = syncedButtonTuning,
                            navBarConfig = navBarConfig,
                            blurPx = companionBlurPx,
                            isDark = isDark,
                            size = buttonSize,
                            iconSize = companionDetailIconSize,
                            iconTint = circleIconTint,
                            surfaceColor = circleSurfaceColor,
                            maxDragPx = maxDragPx,
                            draggable = glassConfig.interactiveDragEnabled,
                            scope = scope
                        )
                    }
                }
            }

            // Companion draggable Share droplet aligned 1:1 to the horizontal center of the Side rail.
            Box(
                modifier = Modifier
                    .align(BiasAlignment(horizontalBias = animatedHorizontalBias, verticalBias = -1f))
                    .offset(y = animatedShareTopDp)
                    .width(railOuterWidth)
                    .graphicsLayer { clip = false },
                contentAlignment = Alignment.Center
            ) {
                AnimatedVisibility(
                    visible = hasShare,
                    enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.85f, animationSpec = tween(180)),
                    exit = fadeOut(tween(140)) + scaleOut(targetScale = 0.85f, animationSpec = tween(140))
                ) {
                    CompositionLocalProvider(LocalLayoutDirection provides outerLayoutDirection) {
                        SideCompanionMetaballCircleButton(
                            icon = Icons.Rounded.IosShare,
                            contentDescription = stringResource(R.string.common_share),
                            onClick = { onShareClick?.invoke() },
                            dragState = shareDrag,
                            magneticOffset = shareMagneticOffset,
                            isRenderedByAgsl = "share" in mergingCompanionIds,
                            backdrop = screenBackdrop,
                            buttonsStyle = glassConfig.buttonsAndPillsStyle,
                            isGlassActive = !glassConfig.isBatterySaverOverrideActive,
                            syncedTuning = syncedButtonTuning,
                            navBarConfig = navBarConfig,
                            blurPx = companionBlurPx,
                            isDark = isDark,
                            size = buttonSize,
                            iconSize = companionDetailIconSize,
                            iconTint = circleIconTint,
                            surfaceColor = circleSurfaceColor,
                            maxDragPx = maxDragPx,
                            draggable = glassConfig.interactiveDragEnabled,
                            scope = scope
                        )
                    }
                }
            }
            // Companion draggable Today action droplets (Account, Installed, GitHub, Updates),
            // rendered strictly on root Today tab when no detail Back/Share mode is active.
            if (todayQuickActions != null) {
                val appColors = LocalAppColors.current
                val specByKey = remember(visibleTodaySpecs) {
                    visibleTodaySpecs.associateBy { it.key }
                }
                for (actionKey in SideTodayActionKey.entries) {
                    val spec = specByKey[actionKey]
                    val placement = animatedTodayPlacement(actionKey)
                    val dragState = todayDragMap[actionKey] ?: todayAccountDrag
                    Box(
                        modifier = Modifier
                            .align(BiasAlignment(horizontalBias = animatedHorizontalBias, verticalBias = -1f))
                            .offset(x = placement.offsetXFromRailCenterDp, y = placement.topDp)
                            .width(railOuterWidth)
                            .graphicsLayer { clip = false },
                        contentAlignment = Alignment.Center
                    ) {
                        AnimatedVisibility(
                            visible = showTodayActions && spec != null,
                            enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.85f, animationSpec = tween(180)),
                            exit = fadeOut(tween(140)) + scaleOut(targetScale = 0.85f, animationSpec = tween(140))
                        ) {
                            val activeSpec = spec ?: return@AnimatedVisibility
                            CompositionLocalProvider(LocalLayoutDirection provides outerLayoutDirection) {
                                SideCompanionMetaballCircleButton(
                                    icon = activeSpec.icon ?: Icons.Rounded.Apps,
                                    contentDescription = activeSpec.contentDescription,
                                    onClick = activeSpec.onClick,
                                    dragState = dragState,
                                    magneticOffset = { todayMagneticOffsetFor(actionKey) },
                                    isRenderedByAgsl = actionKey.name in mergingCompanionIds,
                                    backdrop = screenBackdrop,
                                    buttonsStyle = glassConfig.buttonsAndPillsStyle,
                                    isGlassActive = !glassConfig.isBatterySaverOverrideActive,
                                    syncedTuning = syncedButtonTuning,
                                    navBarConfig = navBarConfig,
                                    blurPx = companionBlurPx,
                                    isDark = isDark,
                                    size = todayButtonSize,
                                    iconSize = todayIconSize,
                                    iconTint = circleIconTint,
                                    surfaceColor = circleSurfaceColor,
                                    maxDragPx = maxDragPx,
                                    draggable = glassConfig.interactiveDragEnabled,
                                    scope = scope,
                                    overlayBadge = if (activeSpec.badgeCount > 0) {
                                        {
                                            DropletCountBadge(
                                                count = activeSpec.badgeCount,
                                                canvasBackground = todayQuickActions.canvasBackground
                                            )
                                        }
                                    } else {
                                        null
                                    },
                                    customContent = if (actionKey == SideTodayActionKey.ACCOUNT) {
                                        {
                                            ProfileAvatarContent(
                                                avatarModel = LocalUserAvatarModel.current,
                                                tint = appColors.blue,
                                                iconSize = (todayAvatarSize.value * 0.60f).roundToInt().dp.coerceIn(16.dp, 22.dp),
                                                modifier = Modifier
                                                    .align(Alignment.Center)
                                                    .size(todayAvatarSize)
                                                    .clip(CircleShape)
                                            )
                                        }
                                    } else {
                                        null
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // First-class draggable & metaball-mergeable minimized Download Queue orb docked in
            // the outermost slot above/below the Side companion buttons (ABOVE AGSL layer).
            if (downloadQueueOrb != null) {
                Box(
                    modifier = Modifier
                        .align(BiasAlignment(horizontalBias = animatedHorizontalBias, verticalBias = -1f))
                        .offset(x = animQueueOffXDp, y = animQueueTopDp)
                        .width(railOuterWidth)
                        .graphicsLayer {
                            clip = false
                            translationX = queueEntryGlideX.value
                            translationY = queueEntryGlideY.value
                            alpha = if (downloadQueueOrb.isMenuOpen) 0f else 1f
                        },
                    contentAlignment = Alignment.Center
                ) {
                    CompositionLocalProvider(LocalLayoutDirection provides outerLayoutDirection) {
                        SideCompanionMetaballCircleButton(
                            icon = Icons.Rounded.ArrowDownward,
                            contentDescription = stringResource(R.string.download_queue_title),
                            onClick = downloadQueueOrb.onOpenQueueMenu,
                            dragState = queueDrag,
                            magneticOffset = queueMagneticOffset,
                            isRenderedByAgsl = queueInteractive && ("queue" in mergingCompanionIds),
                            backdrop = screenBackdrop,
                            buttonsStyle = glassConfig.buttonsAndPillsStyle,
                            isGlassActive = !glassConfig.isBatterySaverOverrideActive,
                            syncedTuning = syncedButtonTuning,
                            navBarConfig = navBarConfig,
                            blurPx = companionBlurPx,
                            isDark = isDark,
                            size = queueBallSize,
                            iconSize = 16.5.dp,
                            iconTint = circleIconTint,
                            surfaceColor = circleSurfaceColor,
                            maxDragPx = maxDragPx,
                            draggable = glassConfig.interactiveDragEnabled && !isQueueOrbGliding && !downloadQueueOrb.isMenuOpen,
                            scope = scope,
                            buttonModifier = Modifier.morphMenuAnchor(downloadQueueOrb.morphAnchor),
                            customContent = {
                                DownloadQueueOrbForeground(
                                    aggregateProgress = downloadQueueOrb.aggregateProgress,
                                    isDark = isDark
                                )
                            }
                        )
                    }
                }
            }
        }
    }
}

/**
 * Pure visual-only non-interactive circular glass disc for resting `Back`/`Share` companion
 * droplets and minimized Download Queue orb across all navigation bar modes. Zero `pointerInput`,
 * zero internal translation/scale, and zero `alpha < 1f` offscreen clipping — cleanly unmounted
 * (`if (!isRenderedByAgsl)`) during AGSL fusion.
 */
@Composable
internal fun SideCompanionGlassDisc(
    backdrop: Backdrop,
    buttonsStyle: GlassSurfaceStyle,
    isGlassActive: Boolean,
    syncedTuning: ResolvedGlassSurfaceTuning?,
    navBarConfig: LiquidGlassNavBarConfig,
    blurPx: Float,
    isDark: Boolean,
    surfaceColor: Color,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val useLiveBackdrop = isGlassActive && buttonsStyle != GlassSurfaceStyle.SOLID
    val topSheenBrush = remember(isDark) {
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = if (isDark) 0.11f else 0.24f),
                Color.Transparent
            )
        )
    }
    val rimBrush = remember(isDark) {
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = if (isDark) 0.42f else 0.90f),
                Color.White.copy(alpha = if (isDark) 0.10f else 0.26f)
            )
        )
    }
    val solidSurfaceColor = if (isDark) Color(0xFF2C2C2E) else Color.White
    val solidBorderColor = if (isDark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.10f)
    val fallbackBackdropColor = if (isDark) Color(0xFF000000) else Color(0xFFF2F2F7)

    when {
        buttonsStyle == GlassSurfaceStyle.SOLID || !useLiveBackdrop -> {
            Box(
                modifier = modifier
                    .then(
                        if (syncedTuning?.dropShadow ?: true) {
                            Modifier.shadow(
                                elevation = 8.dp,
                                shape = CircleShape,
                                clip = false,
                                ambientColor = syncedTuning?.shadowColor
                                    ?: Color.Black.copy(alpha = if (isDark) 0.30f else 0.13f),
                                spotColor = syncedTuning?.shadowColor
                                    ?: Color.Black.copy(alpha = if (isDark) 0.30f else 0.13f)
                            )
                        } else {
                            Modifier
                        }
                    )
                    .clip(CircleShape)
                    .background(
                        if (buttonsStyle == GlassSurfaceStyle.SOLID) {
                            syncedTuning?.surfaceColor ?: surfaceColor.takeIf { it.alpha >= 0.99f } ?: solidSurfaceColor
                        } else {
                            surfaceColor
                        }
                    )
                    .then(
                        if (syncedTuning?.edgeHighlight ?: true) {
                            if (buttonsStyle == GlassSurfaceStyle.SOLID) {
                                Modifier.border(0.75.dp, solidBorderColor, CircleShape)
                            } else {
                                Modifier.border(0.75.dp, rimBrush, CircleShape)
                            }
                        } else {
                            Modifier
                        }
                    )
            )
        }

        buttonsStyle == GlassSurfaceStyle.FROSTED -> {
            val frostedMod = modifier.drawBackdrop(
                backdrop = backdrop,
                shape = { CircleShape },
                effects = {
                    if (syncedTuning?.vibrancy ?: true) {
                        vibrancy()
                    }
                    val effBlurPx = if (syncedTuning != null) {
                        syncedTuning.blurRadiusDp.dp.toPx()
                    } else {
                        maxOf(blurPx, 12.dp.toPx())
                    }
                    if (effBlurPx > 0.5f) {
                        blur(effBlurPx)
                    }
                },
                highlight = { null },
                shadow = {
                    if (syncedTuning?.dropShadow ?: true) {
                        Shadow(
                            radius = 8.dp,
                            offset = DpOffset(0.dp, 3.dp),
                            color = syncedTuning?.shadowColor ?: Color.Black.copy(alpha = if (isDark) 0.26f else 0.14f)
                        )
                    } else {
                        null
                    }
                },
                onDrawBackdrop = { drawBackdrop ->
                    drawRect(fallbackBackdropColor)
                    drawBackdrop()
                },
                onDrawSurface = {
                    drawRect(syncedTuning?.surfaceColor ?: surfaceColor)
                    if (syncedTuning?.topSheen ?: true) {
                        drawRect(topSheenBrush)
                    }
                }
            )
            Box(
                modifier = if (syncedTuning?.edgeHighlight ?: true) {
                    frostedMod.border(0.75.dp, rimBrush, CircleShape)
                } else {
                    frostedMod
                }
            )
        }

        else -> {
            Box(
                modifier = modifier.drawBackdrop(
                    backdrop = backdrop,
                    shape = { CircleShape },
                    effects = {
                        if (syncedTuning?.vibrancy ?: true) {
                            vibrancy()
                        }
                        val effBlurPx = if (syncedTuning != null) {
                            syncedTuning.blurRadiusDp.dp.toPx()
                        } else {
                            blurPx
                        }
                        if (effBlurPx > 0.5f) {
                            blur(effBlurPx)
                        }
                        if (syncedTuning != null) {
                            val (lensH, lensA) = syncedTuning.clampLensForSize(
                                minDimensionPx = size.minDimension,
                                density = density.density
                            )
                            if (lensH >= 0.75f && lensA >= 0.75f) {
                                lens(
                                    refractionHeight = lensH,
                                    refractionAmount = lensA,
                                    depthEffect = syncedTuning.depthEffect,
                                    chromaticAberration = syncedTuning.chromaticAberration
                                )
                            }
                        } else {
                            val minDim = size.minDimension
                            val safeH = 14.dp.toPx().coerceAtMost(minDim * 0.32f)
                            val safeA = 26.dp.toPx().coerceAtMost(minDim * 0.56f)
                            if (safeH >= 0.75f && safeA >= 0.75f) {
                                lens(
                                    refractionHeight = safeH,
                                    refractionAmount = safeA,
                                    depthEffect = true,
                                    chromaticAberration = true
                                )
                            }
                        }
                    },
                    highlight = {
                        if (syncedTuning?.edgeHighlight ?: true) {
                            Highlight(
                                width = 0.85.dp,
                                alpha = syncedTuning?.highlightAlpha ?: if (isDark) 0.85f else 0.95f,
                                style = HighlightStyle.Default
                            )
                        } else {
                            null
                        }
                    },
                    shadow = {
                        if (syncedTuning?.dropShadow ?: true) {
                            Shadow(
                                radius = 8.dp,
                                offset = DpOffset(0.dp, 3.dp),
                                color = syncedTuning?.shadowColor ?: Color.Black.copy(alpha = if (isDark) 0.26f else 0.14f)
                            )
                        } else {
                            null
                        }
                    },
                    onDrawBackdrop = { drawBackdrop ->
                        drawRect(fallbackBackdropColor)
                        drawBackdrop()
                    },
                    onDrawSurface = {
                        drawRect(syncedTuning?.surfaceColor ?: surfaceColor)
                        if (syncedTuning?.topSheen ?: true) {
                            drawRect(topSheenBrush)
                        }
                    }
                )
            )
        }
    }
}

/**
 * Draggable Liquid Glass circular companion droplet (`Back` / `Share`) with single-owner 2D
 * spring drag physics (`maxDragPx = 20.dp`), 1:1 `pressScale` (`0.94f` tap / `1.08f` drag),
 * magnetic sibling yield, `systemGestureExclusion`, and clean binary AGSL handoff.
 */
@Composable
private fun SideCompanionMetaballCircleButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    dragState: SideCompanionDragState,
    magneticOffset: () -> Offset,
    isRenderedByAgsl: Boolean,
    backdrop: Backdrop,
    buttonsStyle: GlassSurfaceStyle,
    isGlassActive: Boolean,
    syncedTuning: ResolvedGlassSurfaceTuning?,
    navBarConfig: LiquidGlassNavBarConfig,
    blurPx: Float,
    isDark: Boolean,
    size: Dp,
    iconSize: Dp,
    iconTint: Color,
    surfaceColor: Color,
    maxDragPx: Float,
    draggable: Boolean,
    scope: CoroutineScope,
    overlayBadge: (@Composable BoxScope.() -> Unit)? = null,
    customContent: (@Composable BoxScope.() -> Unit)? = null,
    buttonModifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val viewConfig = LocalViewConfiguration.current
    val currentOnClick by rememberUpdatedState(onClick)
    val currentDraggable by rememberUpdatedState(draggable)

    Box(
        modifier = Modifier
            .size(size)
            .then(buttonModifier)
            .systemGestureExclusion()
            .graphicsLayer {
                clip = false
                val mag = magneticOffset()
                translationX = dragState.offsetX.value + mag.x
                translationY = dragState.offsetY.value + mag.y
                val s = dragState.pressScale.value
                if (!isRenderedByAgsl && maxDragPx > 0.5f) {
                    val pullNorm = (hypot(dragState.offsetX.value, dragState.offsetY.value) / maxDragPx)
                        .coerceIn(0f, 1f)
                    val stretch = pullNorm * 0.08f
                    val absX = abs(dragState.offsetX.value)
                    val absY = abs(dragState.offsetY.value)
                    val axisBias = if (absX + absY > 0.5f) (absX - absY) / (absX + absY) else 0f
                    scaleX = s * (1f + stretch * axisBias)
                    scaleY = s * (1f - stretch * axisBias)
                } else {
                    scaleX = s
                    scaleY = s
                }
            }
            .semantics {
                this.contentDescription = contentDescription
                this.role = Role.Button
                onClick(label = contentDescription) {
                    currentOnClick()
                    true
                }
            }
            .pointerInput(maxDragPx) {
                val touchSlop = viewConfig.touchSlop
                var scaleJob: Job? = null
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    dragState.isPressed = true
                    scaleJob?.cancel()
                    scaleJob = scope.launch {
                        dragState.pressScale.animateTo(
                            0.94f,
                            spring(dampingRatio = 0.70f, stiffness = 540f)
                        )
                    }
                    var dragStarted = false
                    var rawDx = 0f
                    var rawDy = 0f
                    var prevX = down.position.x
                    var prevY = down.position.y
                    var releasedCleanly = true
                    try {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Main)
                            val change = event.changes.firstOrNull { it.id == down.id }
                                ?: event.changes.firstOrNull()
                                ?: break
                            if (change.changedToUpIgnoreConsumed() || !change.pressed) {
                                break
                            }
                            val dx = change.position.x - prevX
                            val dy = change.position.y - prevY
                            prevX = change.position.x
                            prevY = change.position.y
                            rawDx += dx
                            rawDy += dy

                            if (currentDraggable && (dragStarted || hypot(rawDx, rawDy) > touchSlop)) {
                                if (!dragStarted) {
                                    dragStarted = true
                                    dragState.isDragging = true
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    scaleJob?.cancel()
                                    scaleJob = scope.launch {
                                        dragState.pressScale.animateTo(
                                            1.08f,
                                            spring(dampingRatio = 0.62f, stiffness = 460f)
                                        )
                                    }
                                }
                                change.consume()
                                val dist = hypot(rawDx, rawDy).coerceAtLeast(0.001f)
                                val limited = sideSoftLimit(dist, limit = maxDragPx, scale = maxDragPx * 1.15f)
                                val tx = (rawDx / dist) * limited
                                val ty = (rawDy / dist) * limited
                                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                    dragState.offsetX.snapTo(tx)
                                    dragState.offsetY.snapTo(ty)
                                }
                            }
                        }
                    } catch (ce: CancellationException) {
                        releasedCleanly = false
                        throw ce
                    } finally {
                        dragState.isPressed = false
                        val wasDrag = dragStarted
                        dragState.isDragging = false
                        scaleJob?.cancel()
                        scaleJob = scope.launch {
                            dragState.pressScale.animateTo(
                                1f,
                                spring(dampingRatio = 0.62f, stiffness = 420f)
                            )
                        }
                        if (wasDrag) {
                            scope.launch {
                                launch {
                                    dragState.offsetX.animateTo(
                                        0f,
                                        spring(dampingRatio = 0.62f, stiffness = 420f)
                                    )
                                }
                                launch {
                                    dragState.offsetY.animateTo(
                                        0f,
                                        spring(dampingRatio = 0.62f, stiffness = 420f)
                                    )
                                }
                            }
                        } else if (releasedCleanly) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            currentOnClick()
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        if (!isRenderedByAgsl) {
            SideCompanionGlassDisc(
                backdrop = backdrop,
                buttonsStyle = buttonsStyle,
                isGlassActive = isGlassActive,
                syncedTuning = syncedTuning,
                navBarConfig = navBarConfig,
                blurPx = blurPx,
                isDark = isDark,
                surfaceColor = surfaceColor,
                modifier = Modifier.matchParentSize()
            )
        }
        // Crisp foreground content & optional count badge stay 100% opaque on top at all merge states.
        if (customContent != null) {
            customContent()
        } else {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(iconSize)
            )
        }
        overlayBadge?.invoke(this)
    }
}

/**
 * Localized radial cutout descriptor on the native `Side` rail's `0.75.dp` border during
 * companion-button metaball fusion, expressed in the `pillWidth × pillHeight` border box's
 * local pixel coordinates.
 */
@Immutable
data class SideRailBorderCutout(
    val localCenterX: Float,
    val localCenterY: Float,
    val radiusPx: Float
)

/**
 * Authentic vertical iOS 26 floating Liquid Glass navigation rail.
 *
 * Ports [LiquidGlassNavigationBar]'s exact 120Hz damped jelly physics and coordinate-locked
 * two-layer `tabsBackdrop` + `drawBackdrop` lens refraction engine transposed to the Y-axis,
 * with borderless resting & pressed droplets and [Modifier.systemGestureExclusion].
 */
@Composable
fun SideLiquidGlassNavigationBar(
    selectedTab: Int,
    onTab: (Int) -> Unit,
    screenBackdrop: Backdrop,
    navBarConfig: LiquidGlassNavBarConfig = LiquidGlassNavBarConfig.Default,
    tabOrder: List<AppTab> = AppTab.DefaultOrder,
    modifier: Modifier = Modifier,
    pillWidth: Dp = 46.dp,
    slotHeight: Dp = 46.dp,
    verticalPadding: Dp = 4.dp,
    iconSize: Dp = 25.dp,
    bleed: Dp = 16.dp,
    interactive: Boolean = true,
    liveOffset: SideNavBarLiveOffset? = null,
    railBorderCutout: () -> SideRailBorderCutout? = { null }
) {
    val isDark = LocalAppColors.current.isDark
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val configState = rememberUpdatedState(navBarConfig)
    val isDarkState = rememberUpdatedState(isDark)
    val orderedTabs = remember(tabOrder) { normalizeSideTabOrder(tabOrder) }
    val activeTabId = selectedTab.coerceIn(0, 4)
    val activeIndex = orderedTabs.indexOfFirst { it.id == activeTabId }.coerceAtLeast(0)
    val currentOrderedTabs by rememberUpdatedState(orderedTabs)
    val currentOnTab by rememberUpdatedState(onTab)

    val pillHeight = slotHeight * SIDE_TAB_COUNT + verticalPadding * 2
    val isMiniPreview = pillWidth < 36.dp
    val concentricInset = if (isMiniPreview) 1.5.dp else verticalPadding
    val idleDropletWidth = (pillWidth - concentricInset * 2).coerceAtLeast(if (isMiniPreview) 10.dp else 22.dp)
    val idleDropletHeight = if (isMiniPreview) {
        (slotHeight - 1.dp).coerceAtLeast(9.dp)
    } else {
        slotHeight
    }
    val activeDropletWidth = if (isMiniPreview) {
        (pillWidth + 1.dp).coerceAtLeast(idleDropletWidth)
    } else {
        (pillWidth + 1.dp).coerceAtLeast(idleDropletWidth)
    }
    val activeDropletHeight = if (isMiniPreview) {
        (slotHeight * 1.24f).coerceAtLeast(idleDropletHeight)
    } else {
        (slotHeight + 12.dp).coerceAtLeast(idleDropletHeight)
    }

    val motionScale = if (isMiniPreview) {
        (slotHeight / 46.dp).coerceIn(0.28f, 1f)
    } else {
        (pillWidth / 46.dp).coerceIn(0.80f, 1.20f)
    }
    val slotHeightPx = with(density) { slotHeight.toPx() }
    val verticalPaddingPx = with(density) { verticalPadding.toPx() }
    val pillHeightPx = with(density) { pillHeight.toPx() }
    val idleWidthPx = with(density) { idleDropletWidth.toPx() }
    val idleHeightPx = with(density) { idleDropletHeight.toPx() }
    val activeWidthPx = with(density) { activeDropletWidth.toPx() }
    val activeHeightPx = with(density) { activeDropletHeight.toPx() }
    val maxJellyYPx = with(density) { SIDE_MAX_JELLY_Y.toPx() } * motionScale
    val maxJellyXPx = with(density) { SIDE_MAX_JELLY_X.toPx() } * motionScale
    val horizontalJellyScalePx = with(density) { 36.dp.toPx() } * motionScale

    val physics = remember(scope) {
        SideNavBarPhysicsController(scope, initialActiveIndex = activeIndex, liveOffset = liveOffset)
    }
    physics.liveOffset = liveOffset
    physics.updateGeometry(
        verticalPaddingPx = verticalPaddingPx,
        slotHeightPx = slotHeightPx,
        pillHeightPx = pillHeightPx
    )

    SideEffect {
        physics.liquidSelection = navBarConfig.liquidSelection
        physics.styleMode = navBarConfig.styleMode
        if (!physics.hasSnappedInitial) {
            physics.activeIndex = activeIndex
        }
    }

    LaunchedEffect(activeIndex) {
        physics.onExternalActiveIndexChanged(activeIndex)
    }

    val inactiveTint = if (navBarConfig.defaultIconColor) {
        Color(0xFF8E8E93)
    } else {
        if (isDark) Color(0xFFF5F5F7) else Color(0xFF1C1C1E)
    }
    val activeTint = if (isDark) SIDE_ACTIVE_BLUE_DARK else SIDE_ACTIVE_BLUE_LIGHT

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

    val isSolidMode = navBarConfig.styleMode == NavBarGlassStyle.SOLID
    val isFrostedMode = navBarConfig.styleMode == NavBarGlassStyle.FROSTED
    val isLiquidLensMode = !isSolidMode && !isFrostedMode

    val tabsBackdrop = rememberLayerBackdrop()
    val dropletBackdrop = rememberCombinedBackdrop(screenBackdrop, tabsBackdrop)
    val isDropletActive by remember(isLiquidLensMode, navBarConfig.liquidSelection) {
        derivedStateOf {
            isLiquidLensMode && navBarConfig.liquidSelection && physics.expandState.floatValue > 0.001f
        }
    }
    SideEffect {
        liveOffset?.isDropletActiveState?.value = isDropletActive
    }

    // Outer pill surface transform: Y-axis jelly nudge + subtle elastic stretch during drag/flight.
    val barSurfaceTransformModifier = Modifier.graphicsLayer {
        clip = false
        val expand = physics.expandState.floatValue
        val flightNudgePx = if (physics.isFlightActive) {
            physics.flightDirState.floatValue * 4.dp.toPx() * expand.coerceIn(0f, 1f)
        } else {
            0f
        }
        val offsetYPx = physics.jellyYState.floatValue + flightNudgePx
        translationY = offsetYPx
        translationX = if (isSolidMode) 0f else physics.jellyXState.floatValue
        if (!isSolidMode) {
            val stretchY = if (pillHeightPx > 0f) {
                (abs(offsetYPx) / pillHeightPx).coerceAtMost(0.35f) * 0.05f
            } else 0f
            scaleY = 1f + stretchY + 0.016f * expand
            scaleX = 1f - 0.008f * expand
        }
    }

    // Strict 1:1 translation-only jelly transform shared identically by Layer 1 (icons) and
    // Layer 2 (refractive droplet) so `tabsBackdrop` stays pixel-locked with zero double-icon drift.
    val translationSyncModifier = Modifier.graphicsLayer {
        clip = false
        val expand = physics.expandState.floatValue
        val flightNudgePx = if (physics.isFlightActive) {
            physics.flightDirState.floatValue * 4.dp.toPx() * expand.coerceIn(0f, 1f)
        } else {
            0f
        }
        translationY = physics.jellyYState.floatValue + flightNudgePx
        translationX = if (isSolidMode) 0f else physics.jellyXState.floatValue
    }

    val bleedHorizontal = bleed
    val bleedVertical = bleed

    Box(
        modifier = modifier
            .width(pillWidth + bleedHorizontal * 2)
            .height(pillHeight + bleedVertical * 2)
            .graphicsLayer { clip = false },
        contentAlignment = Alignment.Center
    ) {
        // Continuous optical perimeter glow + inner-edge caustic bloom (OUTSIDE `tabsBackdrop`).
        if (navBarConfig.glassGlow && !isSolidMode) {
            IosLiquidGlassCapsuleGlowOverlay(
                pillWidth = pillWidth,
                pillHeight = pillHeight,
                isDark = isDark,
                sizeScale = motionScale,
                modifier = barSurfaceTransformModifier
            )
        }

        // ---- LAYER 1: Outer vertical glass pill + resting indicator + single vertical icon Column ----
        // Captured into `tabsBackdrop` ONLY while `isDropletActive` (`expandProgress > 0.001f`)
        // so normal scrolling pays 0% `tabsBackdrop` copy / droplet shader GPU cost.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { clip = false }
                .then(
                    if (isDropletActive) Modifier.layerBackdrop(tabsBackdrop)
                    else Modifier
                ),
            contentAlignment = Alignment.Center
        ) {
            // Outer floating vertical capsule surface (always 100% native `alpha = 1f`).
            Box(
                modifier = Modifier
                    .width(pillWidth)
                    .height(pillHeight)
                    .then(barSurfaceTransformModifier),
                contentAlignment = Alignment.Center
            ) {
                if (isSolidMode) {
                    val solidShadow = if (navBarConfig.shadowEnabled) {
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
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(solidShadow)
                            .clip(CircleShape)
                            .background(glassSurfaceColor)
                    )
                } else {
                    Box(
                        modifier = Modifier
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
                                }
                            )
                    )
                }
            }

            // Behind-icons resting indicator capsule (borderless in Solid, Frosted, and Liquid;
            // in Liquid/Clear fades strictly to alpha = 0f as expand rises so zero dark inner circle
            // is ever trapped inside Layer 2's refractive lens!).
            Box(
                modifier = Modifier
                    .width(pillWidth)
                    .height(pillHeight)
                    .then(translationSyncModifier),
                contentAlignment = Alignment.TopCenter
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
                when {
                    isSolidMode -> {
                        Box(
                            modifier = Modifier
                                .width(idleDropletWidth)
                                .height(idleDropletHeight)
                                .graphicsLayer {
                                    clip = false
                                    val cy = physics.centerYState.floatValue
                                    val vNorm = abs(physics.velNormState.floatValue)
                                    translationY = cy - idleHeightPx * 0.5f
                                    scaleY = 1f + vNorm * 0.03f
                                    scaleX = 1f
                                    alpha = 1f
                                }
                                .then(indicatorShadowMod)
                                .clip(CircleShape)
                                .background(idlePillTint, CircleShape)
                        )
                    }
                    isFrostedMode -> {
                        val opaquePillColor = idlePillTint.copy(alpha = 1f)
                        val pillBaseAlpha = idlePillTint.alpha
                        Box(
                            modifier = Modifier
                                .width(idleDropletWidth)
                                .height(idleDropletHeight)
                                .graphicsLayer {
                                    clip = false
                                    val cy = physics.centerYState.floatValue
                                    val expand = physics.expandState.floatValue.coerceIn(0f, 1f)
                                    val vNorm = abs(physics.velNormState.floatValue)
                                    val e = if (navBarConfig.liquidSelection) expand else 0f
                                    translationY = cy - idleHeightPx * 0.5f
                                    scaleY = sideLerpFloat(1f, 1.05f, e) * (1f + vNorm * 0.08f * e)
                                    scaleX = sideLerpFloat(1f, 1.04f, e) * (1f - vNorm * 0.03f * e)
                                    alpha = 1f
                                }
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
                                        val r = size.minDimension * 0.5f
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
                                .width(idleDropletWidth)
                                .height(idleDropletHeight)
                                .graphicsLayer {
                                    compositingStrategy = CompositingStrategy.Offscreen
                                    clip = false
                                    val cy = physics.centerYState.floatValue
                                    val expand = physics.expandState.floatValue.coerceIn(0f, 1f)
                                    val vNorm = abs(physics.velNormState.floatValue)
                                    translationY = cy - idleHeightPx * 0.5f
                                    scaleY = 1f + vNorm * 0.06f
                                    scaleX = 1f
                                    val fade = if (navBarConfig.liquidSelection) {
                                        (1f - expand * 1.65f).coerceIn(0f, 1f)
                                    } else {
                                        1f
                                    }
                                    alpha = pillBaseAlpha * fade
                                }
                                .drawBehind {
                                    val r = size.minDimension * 0.5f
                                    drawRoundRect(
                                        color = opaquePillColor,
                                        cornerRadius = CornerRadius(r, r)
                                    )
                                }
                        )
                    }
                }
            }

            // Foreground vertical Column of 5 crisp icons + continuous zero-deadzone gesture surface.
            Column(
                modifier = Modifier
                    .width(pillWidth)
                    .height(pillHeight)
                    .systemGestureExclusion()
                    .then(translationSyncModifier)
                    .pointerInput(interactive) {
                        if (!interactive) return@pointerInput
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val minC = physics.tabCenters[0]
                            val maxC = physics.tabCenters[SIDE_TAB_COUNT - 1]

                            physics.onDown(down.position.y, physics.activeIndex)

                            var prevX = down.position.x
                            var prevY = down.position.y
                            var cumulativeDx = 0f
                            var lastPointerY = down.position.y.coerceIn(minC, maxC)
                            var lastHoveredSlot = nearestSideTabIndex(lastPointerY, physics.tabCenters)
                            var completedCleanly = true

                            try {
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Main)
                                    val change = event.changes.firstOrNull { it.id == down.id }
                                        ?: event.changes.firstOrNull()
                                        ?: break
                                    if (change.changedToUpIgnoreConsumed() || !change.pressed) {
                                        lastPointerY = change.position.y.coerceIn(minC, maxC)
                                        break
                                    }
                                    val curX = change.position.x
                                    val curY = change.position.y
                                    val dx = curX - prevX
                                    val dy = curY - prevY
                                    prevX = curX
                                    prevY = curY
                                    cumulativeDx += dx
                                    lastPointerY = curY.coerceIn(minC, maxC)

                                    if (physics.hasMovedDuringGesture || abs(dy) > 0.25f || abs(dx) > 0.25f) {
                                        change.consume()
                                        val hoveredSlot = nearestSideTabIndex(lastPointerY, physics.tabCenters)
                                        if (hoveredSlot != lastHoveredSlot) {
                                            lastHoveredSlot = hoveredSlot
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                        physics.onPointerMove(
                                            rawY = curY,
                                            dragDxTotal = cumulativeDx,
                                            maxJellyYPx = maxJellyYPx,
                                            maxJellyXPx = maxJellyXPx,
                                            horizontalScalePx = horizontalJellyScalePx
                                        )
                                    }
                                }
                            } catch (ce: CancellationException) {
                                completedCleanly = false
                                throw ce
                            } finally {
                                val queryY = if (completedCleanly) lastPointerY else physics.centerYState.floatValue
                                val finalSlot = nearestSideTabIndex(queryY, physics.tabCenters)
                                physics.onUpOrCancel(finalSlot)
                                if (completedCleanly) {
                                    if (finalSlot != physics.activeIndex && !physics.hasMovedDuringGesture) {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    currentOnTab(currentOrderedTabs[finalSlot].id)
                                }
                            }
                        }
                    }
                    .padding(vertical = verticalPadding),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(0.dp)
            ) {
                repeat(SIDE_TAB_COUNT) { slotIndex ->
                    val tab = orderedTabs[slotIndex]
                    SideNavTabSlot(
                        slotIndex = slotIndex,
                        tabId = tab.id,
                        pillWidth = pillWidth,
                        slotHeight = slotHeight,
                        iconSize = iconSize,
                        physics = physics,
                        activeTint = activeTint,
                        inactiveTint = inactiveTint
                    )
                }
            }
        }

        // Specular / solid outer rim overlay rendered OUTSIDE `tabsBackdrop` (underneath Layer 2)
        // so the bar's bright perimeter stroke is NEVER sampled or smeared across Layer 2's lens.
        // During companion metaball contact (in Liquid, Frosted, AND Solid), punches out ONLY the
        // tiny arc inside the liquid neck via `BlendMode.DstOut` so the rest of the rail rim
        // remains 100% unchanged.
        if (isSolidMode) {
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
                    .width(pillWidth)
                    .height(pillHeight)
                    .then(barSurfaceTransformModifier)
                    .graphicsLayer {
                        compositingStrategy = CompositingStrategy.Offscreen
                    }
                    .drawWithContent {
                        drawContent()
                        if (!isDropletActive) {
                            val cutout = railBorderCutout()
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
                    .then(solidBorderModifier)
            )
        } else if (navBarConfig.edgeHighlight) {
            IosLiquidGlassCapsuleHighlightOverlay(
                isDark = isDark,
                rimWidth = if (pillWidth >= 48.dp) 0.95.dp else 0.9.dp,
                sizeScale = motionScale,
                cutoutProvider = { if (!isDropletActive) railBorderCutout() else null },
                modifier = Modifier
                    .width(pillWidth)
                    .height(pillHeight)
                    .then(barSurfaceTransformModifier)
            )
        }

        // ---- LAYER 2 (LIQUID & CLEAR + isDropletActive ONLY): Coordinate-locked refractive lens ----
        // Shares the exact origin and `translationSyncModifier` with Layer 1, sampling ONLY
        // `tabsBackdrop` at 1:1 scale so icons between two slots refract & magnify seamlessly
        // with ZERO dark occluding circle, ZERO double-icon offset, and ZERO white outline ring.
        if (isDropletActive) {
            Box(
                modifier = Modifier
                    .width(pillWidth)
                    .height(pillHeight)
                    .then(translationSyncModifier),
                contentAlignment = Alignment.TopCenter
            ) {
                Box(
                    modifier = Modifier
                        .layout { measurable, _ ->
                            val expand = physics.expandState.floatValue.coerceIn(0f, 1f)
                            val vAbs = abs(physics.velNormState.floatValue)
                            // Transposed Y-axis velocity stretch: vertical speed stretches height & gently squishes width.
                            val targetW = (sideLerpFloat(idleWidthPx, activeWidthPx, expand) *
                                (1f - vAbs * 0.06f * expand)).roundToInt().coerceAtLeast(1)
                            val targetH = (sideLerpFloat(idleHeightPx, activeHeightPx, expand) *
                                (1f + vAbs * 0.14f * expand)).roundToInt().coerceAtLeast(1)
                            val placeable = measurable.measure(Constraints.fixed(targetW, targetH))
                            layout(targetW, targetH) {
                                placeable.place(0, 0)
                            }
                        }
                        .graphicsLayer {
                            clip = false
                            val cy = physics.centerYState.floatValue
                            val expand = physics.expandState.floatValue.coerceIn(0f, 1f)
                            val vAbs = abs(physics.velNormState.floatValue)
                            val curH = sideLerpFloat(idleHeightPx, activeHeightPx, expand) *
                                (1f + vAbs * 0.14f * expand)
                            translationY = cy - curH * 0.5f
                        }
                        .drawBackdrop(
                            backdrop = dropletBackdrop,
                            shape = { CircleShape },
                            effects = {
                                val defaultCfg = LiquidGlassNavBarConfig.Default
                                val expand = physics.expandState.floatValue.coerceIn(0f, 1f)
                                if (defaultCfg.vibrancy && expand > 0.02f) {
                                    vibrancy()
                                }
                                // Slim-rail-safe refraction caps: preserve crisp icon magnification
                                // between adjacent slots without folding icons or pulling void edges.
                                val targetH = defaultCfg.refractionHeightDp.dp.toPx()
                                val targetA = defaultCfg.refractionAmountDp.dp.toPx()
                                val safeRefractionHeight = (targetH * 0.55f * expand)
                                    .coerceAtMost(size.minDimension * 0.22f)
                                val safeRefractionAmount = (targetA * 0.45f * expand)
                                    .coerceAtMost(size.minDimension * 0.24f)
                                if (safeRefractionHeight >= 0.75f && safeRefractionAmount >= 0.75f) {
                                    lens(
                                        refractionHeight = safeRefractionHeight,
                                        refractionAmount = safeRefractionAmount,
                                        depthEffect = defaultCfg.depthEffect,
                                        chromaticAberration = defaultCfg.chromaticAberration
                                    )
                                }
                            },
                            highlight = { null },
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
                                            alpha = (if (isDarkState.value) 0.08f else 0.05f) * expand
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

@Composable
private fun SideNavTabSlot(
    slotIndex: Int,
    tabId: Int,
    pillWidth: Dp,
    slotHeight: Dp,
    iconSize: Dp,
    physics: SideNavBarPhysicsController,
    activeTint: Color,
    inactiveTint: Color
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

    val proximity: () -> Float = remember(physics, slotIndex) {
        {
            val continuousIdx = computeSideContinuousIndex(
                centerY = physics.centerYState.floatValue,
                centers = physics.tabCenters,
                fallbackIndex = physics.activeIndex
            )
            (1f - abs(continuousIdx - slotIndex)).coerceIn(0f, 1f)
        }
    }

    val iconScaleModifier = Modifier.graphicsLayer {
        clip = false
        val prox = proximity()
        val pressBoost = 1f + 0.08f * prox * physics.expandState.floatValue.coerceIn(0f, 1f)
        val s = arrivalPopScale.value * pressBoost
        scaleX = s
        scaleY = s
    }

    Box(
        modifier = Modifier
            .width(pillWidth)
            .height(slotHeight),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(iconSize + 4.dp)
                .then(iconScaleModifier)
                .graphicsLayer {
                    clip = false
                    alpha = (1f - proximity()).coerceIn(0f, 1f)
                },
            contentAlignment = Alignment.Center
        ) {
            SideTabGlyph(tabId = tabId, tint = inactiveTint, iconSize = iconSize)
        }
        Box(
            modifier = Modifier
                .size(iconSize + 4.dp)
                .then(iconScaleModifier)
                .graphicsLayer {
                    clip = false
                    alpha = proximity()
                },
            contentAlignment = Alignment.Center
        ) {
            SideTabGlyph(tabId = tabId, tint = activeTint, iconSize = iconSize)
        }
    }
}
