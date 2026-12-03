package com.ios27.appstore.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.LayerBackdrop
import kotlin.math.roundToInt

enum class DropdownHorizontalAlignment {
    Start,
    Center,
    End
}

internal fun DropdownHorizontalAlignment.toMorphMenuAlignment(): MorphMenuAlignment = when (this) {
    DropdownHorizontalAlignment.Start -> MorphMenuAlignment.Start
    DropdownHorizontalAlignment.Center -> MorphMenuAlignment.Center
    DropdownHorizontalAlignment.End -> MorphMenuAlignment.End
}

@Immutable
data class DropdownPlacementResult(
    val offset: IntOffset,
    val placeAbove: Boolean,
    val transformOrigin: TransformOrigin,
    val maxAvailableHeightPx: Int
)

/**
 * Pure JVM-testable anchored dropdown/tooltip placement calculator.
 *
 * Places below [anchorInHost] by default (or above when [preferAbove] is true),
 * automatically flips to the side with more vertical space when the preferred
 * side does not fit above [imeBottomPx] / below [safeTopPx], clamps horizontally
 * and vertically within [marginPx], and computes a [TransformOrigin] pointing
 * back toward the anchor.
 */
fun computeDropdownPlacement(
    anchorInHost: Rect,
    menuSize: IntSize,
    hostSize: IntSize,
    imeBottomPx: Int = 0,
    safeTopPx: Int = 0,
    gapPx: Int = 0,
    marginPx: Int = 0,
    horizontalAlignment: DropdownHorizontalAlignment = DropdownHorizontalAlignment.Start,
    preferAbove: Boolean = false
): DropdownPlacementResult {
    val safeMargin = marginPx.coerceAtLeast(0)
    val safeGap = gapPx.coerceAtLeast(0)
    val safeIme = imeBottomPx.coerceAtLeast(0)

    val effectiveTop = maxOf(safeMargin, safeTopPx).toFloat()
    val effectiveBottom = (hostSize.height - safeIme - safeMargin)
        .toFloat()
        .coerceAtLeast(effectiveTop)

    val spaceBelow = (effectiveBottom - (anchorInHost.bottom + safeGap)).coerceAtLeast(0f)
    val spaceAbove = ((anchorInHost.top - safeGap) - effectiveTop).coerceAtLeast(0f)

    val menuW = menuSize.width.coerceAtLeast(0).toFloat()
    val menuH = menuSize.height.coerceAtLeast(0).toFloat()

    val placeAbove = if (preferAbove) {
        spaceAbove >= menuH || spaceAbove >= spaceBelow
    } else {
        spaceBelow < menuH && spaceAbove > spaceBelow
    }

    val rawY = if (placeAbove) {
        anchorInHost.top - safeGap - menuH
    } else {
        anchorInHost.bottom + safeGap
    }
    val maxY = (effectiveBottom - menuH).coerceAtLeast(effectiveTop)
    val clampedY = rawY.coerceIn(effectiveTop, maxY).roundToInt()

    val rawX = when (horizontalAlignment) {
        DropdownHorizontalAlignment.Start -> anchorInHost.left
        DropdownHorizontalAlignment.Center -> anchorInHost.left + (anchorInHost.width - menuW) * 0.5f
        DropdownHorizontalAlignment.End -> anchorInHost.right - menuW
    }
    val minX = safeMargin.toFloat()
    val maxX = (hostSize.width - menuSize.width.coerceAtLeast(0) - safeMargin)
        .coerceAtLeast(safeMargin)
        .toFloat()
    val clampedX = rawX.coerceIn(minX, maxX).roundToInt()

    val anchorCenterX = (anchorInHost.left + anchorInHost.right) * 0.5f
    val pivotX = if (menuW > 0f) {
        ((anchorCenterX - clampedX) / menuW).coerceIn(0f, 1f)
    } else {
        when (horizontalAlignment) {
            DropdownHorizontalAlignment.Start -> 0f
            DropdownHorizontalAlignment.Center -> 0.5f
            DropdownHorizontalAlignment.End -> 1f
        }
    }
    val pivotY = if (placeAbove) 1f else 0f

    val availableHeightPx = maxOf(spaceAbove, spaceBelow)
        .roundToInt()
        .coerceAtLeast(0)

    return DropdownPlacementResult(
        offset = IntOffset(clampedX, clampedY),
        placeAbove = placeAbove,
        transformOrigin = TransformOrigin(pivotX, pivotY),
        maxAvailableHeightPx = availableHeightPx
    )
}

/**
 * Legacy anchor handle delegating cleanly to [IosMorphMenuAnchor].
 */
@Stable
class LiquidGlassDropdownAnchor internal constructor() {
    internal val morphAnchor = IosMorphMenuAnchor()

    internal fun updateCoordinates(coords: LayoutCoordinates?) {
        morphAnchor.updateCoordinates(coords)
    }

    fun currentBoundsInWindow(): Rect? {
        val coords = morphAnchor.coordinates ?: return null
        return if (coords.isAttached) coords.boundsInWindow() else null
    }
}

@Composable
fun rememberLiquidGlassDropdownAnchor(): LiquidGlassDropdownAnchor =
    remember { LiquidGlassDropdownAnchor() }

fun Modifier.liquidGlassDropdownAnchor(anchor: LiquidGlassDropdownAnchor): Modifier =
    morphMenuAnchor(anchor.morphAnchor)

@Immutable
data class LiquidGlassDropdownConfig(
    val shape: Shape = RoundedCornerShape(26.dp),
    val horizontalAlignment: DropdownHorizontalAlignment = DropdownHorizontalAlignment.Start,
    val preferAbove: Boolean = false,
    val gapDp: Dp = 4.dp,
    val edgeMarginDp: Dp = 12.dp,
    val dismissOnBackPress: Boolean = true,
    val dismissOnClickOutside: Boolean = true,
    val blurRadiusDp: Dp = 24.dp,
    val refractionHeightDp: Dp = 5.dp,
    val refractionAmountDp: Dp = 10.dp,
    val shadowRadiusDp: Dp = 26.dp,
    val shadowOffsetYDp: Dp = 12.dp
)

@Stable
class LiquidGlassDropdownController internal constructor(
    internal val morphController: IosMorphMenuController = IosMorphMenuController()
) {
    val isActive: Boolean
        get() = morphController.isActive

    fun dismissActive() {
        morphController.dismissActive()
    }
}

@Composable
fun rememberLiquidGlassDropdownController(): LiquidGlassDropdownController {
    val morphController = rememberIosMorphMenuController()
    return remember(morphController) { LiquidGlassDropdownController(morphController) }
}

val LocalLiquidGlassDropdownController =
    staticCompositionLocalOf<LiquidGlassDropdownController?> { null }

/**
 * Legacy host wrapper delegating cleanly onto [IosLiquidGlassMorphMenuHost] so all menus
 * and tooltips share the unified Control-Centre smoked morph engine without extra layers.
 */
@Composable
fun LiquidGlassDropdownHost(
    backdrop: LayerBackdrop,
    modifier: Modifier = Modifier,
    controller: LiquidGlassDropdownController = rememberLiquidGlassDropdownController(),
    content: @Composable () -> Unit
) {
    IosLiquidGlassMorphMenuHost(
        backdrop = backdrop,
        modifier = modifier,
        controller = controller.morphController
    ) {
        CompositionLocalProvider(LocalLiquidGlassDropdownController provides controller) {
            content()
        }
    }
}

/**
 * Legacy anchored dropdown wrapper backed by [IosLiquidGlassMorphMenu].
 */
@Suppress("UNUSED_PARAMETER")
@Composable
fun IosLiquidGlassDropdown(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    anchor: LiquidGlassDropdownAnchor? = null,
    horizontalAlignment: DropdownHorizontalAlignment = DropdownHorizontalAlignment.Start,
    preferAbove: Boolean = false,
    shape: Shape = RoundedCornerShape(26.dp),
    gapDp: Dp = 4.dp,
    edgeMarginDp: Dp = 12.dp,
    dismissOnBackPress: Boolean = true,
    dismissOnClickOutside: Boolean = true,
    blurRadiusDp: Dp = 24.dp,
    refractionHeightDp: Dp = 5.dp,
    refractionAmountDp: Dp = 10.dp,
    shadowRadiusDp: Dp = 26.dp,
    shadowOffsetYDp: Dp = 12.dp,
    content: @Composable (maxHeightDp: Dp) -> Unit
) {
    val fallbackAnchor = rememberIosMorphMenuAnchor()
    if (expanded && anchor == null) {
        Box(
            modifier = modifier
                .size(0.dp)
                .onGloballyPositioned { coords ->
                    fallbackAnchor.updateCoordinates(
                        if (coords.isAttached) {
                            coords.parentLayoutCoordinates ?: coords
                        } else {
                            null
                        }
                    )
                }
        )
    }

    val density = LocalDensity.current
    val resolvedTargetCornerDp = remember(shape, density) {
        if (shape is CornerBasedShape) {
            val topStartPx = shape.topStart.toPx(
                androidx.compose.ui.geometry.Size(200f, 200f),
                density
            )
            with(density) { topStartPx.toDp().coerceIn(14.dp, 32.dp) }
        } else {
            26.dp
        }
    }

    IosLiquidGlassMorphMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        anchor = anchor?.morphAnchor ?: fallbackAnchor,
        anchorCornerRadiusDp = 16.dp,
        targetCornerRadiusDp = resolvedTargetCornerDp,
        horizontalAlignment = horizontalAlignment.toMorphMenuAlignment(),
        preferAbove = preferAbove,
        overlapAnchor = true,
        gapDp = gapDp,
        edgeMarginDp = edgeMarginDp,
        dismissOnBackPress = dismissOnBackPress,
        dismissOnClickOutside = dismissOnClickOutside,
        content = content
    )
}

/**
 * Legacy anchored tooltip wrapper backed by [IosLiquidGlassMorphMenu].
 */
@Composable
fun IosLiquidGlassTooltip(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    anchor: LiquidGlassDropdownAnchor? = null,
    horizontalAlignment: DropdownHorizontalAlignment = DropdownHorizontalAlignment.Center,
    gapDp: Dp = 6.dp,
    edgeMarginDp: Dp = 12.dp,
    content: @Composable () -> Unit
) {
    val fallbackAnchor = rememberIosMorphMenuAnchor()
    if (expanded && anchor == null) {
        Box(
            modifier = modifier
                .size(0.dp)
                .onGloballyPositioned { coords ->
                    fallbackAnchor.updateCoordinates(
                        if (coords.isAttached) {
                            coords.parentLayoutCoordinates ?: coords
                        } else {
                            null
                        }
                    )
                }
        )
    }

    IosLiquidGlassMorphMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        anchor = anchor?.morphAnchor ?: fallbackAnchor,
        anchorCornerRadiusDp = 14.dp,
        targetCornerRadiusDp = 22.dp,
        horizontalAlignment = horizontalAlignment.toMorphMenuAlignment(),
        preferAbove = true,
        overlapAnchor = false,
        gapDp = gapDp,
        edgeMarginDp = edgeMarginDp
    ) {
        content()
    }
}
