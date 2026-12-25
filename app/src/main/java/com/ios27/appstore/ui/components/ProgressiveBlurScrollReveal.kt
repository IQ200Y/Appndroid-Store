package com.ios27.appstore.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Default scroll distance over which top progressive blur smoothly fades from 0f to 1f. */
val DefaultProgressiveBlurRampDistance: Dp = 56.dp

/**
 * Pure, JVM-testable scroll-to-alpha math for gradual progressive blur reveal.
 * Prevents abrupt boolean snapping even when top items (`index < 4`) are shorter than `rampPx`.
 */
internal object ProgressiveBlurScrollMath {
    const val REVEAL_THRESHOLD = 0.005f
    const val MAX_TRACKED_TOP_ITEMS = 4

    fun revealAlphaForPixels(scrolledPx: Float, rampPx: Float): Float {
        if (scrolledPx <= 0f) return 0f
        val safeRamp = rampPx.coerceAtLeast(1f)
        return (scrolledPx / safeRamp).coerceIn(0f, 1f)
    }

    fun revealAlphaForLazyScroll(
        firstVisibleItemIndex: Int,
        firstVisibleItemScrollOffset: Int,
        cachedItemHeightsPx: IntArray,
        rampPx: Float
    ): Float {
        if (firstVisibleItemIndex <= 0 && firstVisibleItemScrollOffset <= 0) return 0f
        if (firstVisibleItemIndex >= MAX_TRACKED_TOP_ITEMS) return 1f
        var priorHeightPx = 0L
        for (i in 0 until firstVisibleItemIndex) {
            val h = cachedItemHeightsPx.getOrElse(i) { 0 }
            if (h <= 0) return 1f
            priorHeightPx += h.toLong()
        }
        val totalScrolledPx = (priorHeightPx + firstVisibleItemScrollOffset.coerceAtLeast(0).toLong()).toFloat()
        return revealAlphaForPixels(totalScrolledPx, rampPx)
    }
}

/**
 * Scroll-driven reveal state for [IosProgressiveStatusBarBlur].
 *
 * Read [isVisible] to skip mounting the blur completely at scroll 0, and read [alpha] inside
 * `Modifier.graphicsLayer { alpha = reveal.alpha }` so scrolling ramps continuously at 120Hz
 * with zero full-screen recompositions.
 */
@Stable
class ProgressiveBlurRevealState(
    private val alphaProvider: () -> Float
) {
    val alpha: Float
        get() = alphaProvider()

    val isVisible: Boolean by derivedStateOf {
        alphaProvider() > ProgressiveBlurScrollMath.REVEAL_THRESHOLD
    }
}

/** Creates a continuous 0f..1f progressive blur reveal state driven by a [ScrollState]. */
@Composable
fun rememberProgressiveBlurRevealState(
    scrollState: ScrollState,
    rampDistance: Dp = DefaultProgressiveBlurRampDistance
): ProgressiveBlurRevealState {
    val rampPx = with(LocalDensity.current) { rampDistance.toPx() }
    return remember(scrollState, rampPx) {
        ProgressiveBlurRevealState {
            ProgressiveBlurScrollMath.revealAlphaForPixels(
                scrolledPx = scrollState.value.toFloat(),
                rampPx = rampPx
            )
        }
    }
}

/** Creates a continuous 0f..1f progressive blur reveal state driven by a [LazyListState]. */
@Composable
fun rememberProgressiveBlurRevealState(
    listState: LazyListState,
    rampDistance: Dp = DefaultProgressiveBlurRampDistance
): ProgressiveBlurRevealState {
    val rampPx = with(LocalDensity.current) { rampDistance.toPx() }
    val cachedHeights = remember(listState) { IntArray(ProgressiveBlurScrollMath.MAX_TRACKED_TOP_ITEMS) }
    return remember(listState, rampPx) {
        ProgressiveBlurRevealState {
            val visible = listState.layoutInfo.visibleItemsInfo
            for (i in visible.indices) {
                val item = visible[i]
                if (item.index in 0 until ProgressiveBlurScrollMath.MAX_TRACKED_TOP_ITEMS && item.size > 0) {
                    val next = visible.getOrNull(i + 1)
                    val stride = if (next != null && next.index == item.index + 1) {
                        maxOf(item.size, next.offset - item.offset)
                    } else {
                        item.size
                    }
                    cachedHeights[item.index] = stride
                }
            }
            ProgressiveBlurScrollMath.revealAlphaForLazyScroll(
                firstVisibleItemIndex = listState.firstVisibleItemIndex,
                firstVisibleItemScrollOffset = listState.firstVisibleItemScrollOffset,
                cachedItemHeightsPx = cachedHeights,
                rampPx = rampPx
            )
        }
    }
}

/** Creates a continuous 0f..1f progressive blur reveal state driven by a [LazyGridState]. */
@Composable
fun rememberProgressiveBlurRevealState(
    gridState: LazyGridState,
    rampDistance: Dp = DefaultProgressiveBlurRampDistance
): ProgressiveBlurRevealState {
    val rampPx = with(LocalDensity.current) { rampDistance.toPx() }
    val cachedRowHeights = remember(gridState) { IntArray(ProgressiveBlurScrollMath.MAX_TRACKED_TOP_ITEMS) }
    return remember(gridState, rampPx) {
        ProgressiveBlurRevealState {
            val visible = gridState.layoutInfo.visibleItemsInfo
            var firstVisibleRow = -1
            for (i in visible.indices) {
                val item = visible[i]
                val row = item.row
                if (row >= 0) {
                    if (firstVisibleRow < 0 || row < firstVisibleRow) {
                        firstVisibleRow = row
                    }
                    if (row < ProgressiveBlurScrollMath.MAX_TRACKED_TOP_ITEMS && item.size.height > 0) {
                        if (item.size.height > cachedRowHeights[row]) {
                            cachedRowHeights[row] = item.size.height
                        }
                    }
                }
            }
            val effectiveRow = if (firstVisibleRow >= 0) firstVisibleRow else gridState.firstVisibleItemIndex
            ProgressiveBlurScrollMath.revealAlphaForLazyScroll(
                firstVisibleItemIndex = effectiveRow,
                firstVisibleItemScrollOffset = gridState.firstVisibleItemScrollOffset,
                cachedItemHeightsPx = cachedRowHeights,
                rampPx = rampPx
            )
        }
    }
}
