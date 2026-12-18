package com.ios27.appstore.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ios27.appstore.ui.theme.LocalAppColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

private val LightModeSpinnerGray = Color(0xFF8E8E93)

/**
 * Native iOS-style 12-tick radial activity indicator (`UIActivityIndicatorView` / `UIRefreshControl`).
 *
 * - Idle (`!isRefreshing && pullFraction() <= 0.04f`): draws nothing and runs zero animations.
 * - Pulling: reveals ticks `1..12` clockwise from 12 o'clock with gentle fade/scale-in and fires
 *   a single tick haptic when crossing the `pullFraction >= 1f` release threshold.
 * - Refreshing: discrete 12 steps/sec clockwise rotation (`83ms` cadence) with authentic fading tail.
 */
@Composable
fun IosRadialActivitySpinner(
    isRefreshing: Boolean,
    pullFraction: () -> Float = { 0f },
    modifier: Modifier = Modifier,
    size: Dp = 22.dp,
    alphaMultiplier: () -> Float = { 1f }
) {
    val isDark = LocalAppColors.current.isDark
    val tickColor = if (isDark) Color.White else LightModeSpinnerGray
    val haptic = LocalHapticFeedback.current

    var thresholdHapticFired by remember { mutableStateOf(false) }
    val isPastThreshold by remember(isRefreshing) {
        derivedStateOf { !isRefreshing && pullFraction() >= 1f }
    }
    val isReset by remember(isRefreshing) {
        derivedStateOf { !isRefreshing && pullFraction() <= 0.12f }
    }
    LaunchedEffect(isPastThreshold, isReset) {
        if (isReset) {
            thresholdHapticFired = false
        } else if (isPastThreshold && !thresholdHapticFired) {
            thresholdHapticFired = true
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    val isTabActive = LocalTabActive.current
    val showSpinner by remember(isRefreshing, isTabActive) {
        derivedStateOf { isTabActive && (isRefreshing || pullFraction() > 0.04f) }
    }
    if (!showSpinner) return

    var stepIndex by remember { mutableIntStateOf(0) }
    LaunchedEffect(isRefreshing, isTabActive) {
        if (!isRefreshing || !isTabActive) {
            stepIndex = 0
            return@LaunchedEffect
        }
        while (isActive) {
            delay(83L)
            stepIndex = (stepIndex + 1) % 12
        }
    }

    Canvas(modifier = modifier.size(size)) {
        val clampedPull = pullFraction().coerceIn(0f, 1.0f)
        val scale = if (isRefreshing) 1f else (0.72f + 0.28f * clampedPull)
        val pullAlpha = if (isRefreshing) {
            1f
        } else {
            (clampedPull / 0.45f).coerceIn(0f, 1f) * alphaMultiplier().coerceIn(0f, 1f)
        }
        val visibleCount = if (isRefreshing) {
            12
        } else {
            ((clampedPull - 0.08f) / 0.92f * 12f).roundToInt().coerceIn(0, 12)
        }
        if (visibleCount <= 0 || pullAlpha <= 0.005f) return@Canvas

        val cx = this.size.width * 0.5f
        val cy = this.size.height * 0.5f
        val radius = (minOf(this.size.width, this.size.height) * 0.5f) * scale
        val innerRadius = radius * 0.40f
        val outerRadius = radius * 0.92f
        val strokeWidthPx = 2.1.dp.toPx() * scale

        for (i in 0 until visibleCount) {
            val tickAlpha = if (isRefreshing) {
                val distanceBehindHead = (stepIndex - i + 12) % 12
                val t = distanceBehindHead / 11f
                0.22f + 0.78f * (1f - t).pow(1.35f)
            } else {
                0.88f * pullAlpha
            }
            val angleRad = (-90.0 + i * 30.0) * (PI / 180.0)
            val cosA = cos(angleRad).toFloat()
            val sinA = sin(angleRad).toFloat()
            drawLine(
                color = tickColor.copy(alpha = tickAlpha),
                start = Offset(cx + cosA * innerRadius, cy + sinA * innerRadius),
                end = Offset(cx + cosA * outerRadius, cy + sinA * outerRadius),
                strokeWidth = strokeWidthPx,
                cap = StrokeCap.Round
            )
        }
    }
}

/**
 * Native iOS pull-to-refresh container that shifts the scrollable content cleanly down via
 * `graphicsLayer { translationY = ... }` (zero per-frame recomposition) to open dedicated empty
 * space above item 0 for [IosRadialActivitySpinner] without overlapping titles or artwork.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IosPullToRefreshBox(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    state: PullToRefreshState = rememberPullToRefreshState(),
    refreshingShiftDp: Dp = 44.dp,
    isFullBleedUnderStatusBar: Boolean = false,
    content: @Composable BoxScope.() -> Unit
) {
    val density = LocalDensity.current
    val statusTopPx = WindowInsets.statusBars.getTop(density).toFloat()
    val refreshingShiftPx = with(density) { refreshingShiftDp.toPx() }
    val targetFullShiftPx = if (isFullBleedUnderStatusBar) {
        statusTopPx + refreshingShiftPx
    } else {
        refreshingShiftPx
    }
    val refreshHoldProgress = animateFloatAsState(
        targetValue = if (isRefreshing) 1f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "iosRefreshHold"
    )

    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        state = state,
        modifier = modifier,
        indicator = {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 8.dp)
            ) {
                IosRadialActivitySpinner(
                    isRefreshing = isRefreshing,
                    pullFraction = { state.distanceFraction },
                    size = 22.dp,
                    alphaMultiplier = {
                        if (!isFullBleedUnderStatusBar || isRefreshing) 1f
                        else ((state.distanceFraction - 0.35f) / 0.35f).coerceIn(0f, 1f)
                    }
                )
            }
        }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val d = state.distanceFraction.coerceAtLeast(0f)
                    val dragRatio = if (isFullBleedUnderStatusBar) {
                        val clamped = d.coerceAtMost(1f)
                        val eased = 1f - (1f - clamped) * (1f - clamped)
                        if (d <= 1f) eased else eased + (d - 1f).coerceAtMost(0.45f) * 0.28f
                    } else {
                        val soft = if (d <= 1f) d else 1f + (d - 1f) * 0.35f
                        soft.coerceAtMost(1.18f) * 0.95f
                    }
                    val activeRatio = maxOf(refreshHoldProgress.value, dragRatio)
                    translationY = activeRatio * targetFullShiftPx
                }
        ) {
            content()
        }
    }
}
