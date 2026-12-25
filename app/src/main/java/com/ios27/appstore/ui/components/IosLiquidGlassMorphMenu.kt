package com.ios27.appstore.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.ios27.appstore.data.settings.GlassSurfaceStyle
import com.ios27.appstore.ui.theme.LocalAppColors
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.shadow.Shadow
import kotlin.math.roundToInt

enum class MorphMenuAlignment {
    Start,
    Center,
    End
}

typealias IosMorphMenuAlignment = MorphMenuAlignment

@Immutable
data class MorphTargetPlacement(
    val offset: IntOffset,
    val size: IntSize,
    val maxAvailableHeightPx: Int,
    val placeAbove: Boolean
)

@Immutable
data class MorphFrameState(
    val rect: Rect,
    val cornerRadiusPx: Float,
    val cardAlpha: Float,
    val contentAlpha: Float,
    val contentScale: Float,
    val contentTranslationX: Float,
    val contentTranslationY: Float,
    val contentTransformOrigin: TransformOrigin
)

/**
 * Pure JVM-testable target placement calculator for morphing Control-Centre Liquid Glass menus.
 *
 * When [anchorInHost] is null or completely outside the host viewport, centers cleanly inside
 * safe margins above [imeBottomPx] and [navBarBottomPx].
 */
fun computeMorphTargetRect(
    anchorInHost: Rect?,
    menuSize: IntSize,
    hostSize: IntSize,
    imeBottomPx: Int = 0,
    safeTopPx: Int = 0,
    navBarBottomPx: Int = 0,
    gapPx: Int = 0,
    marginPx: Int = 0,
    horizontalAlignment: MorphMenuAlignment = MorphMenuAlignment.Start,
    preferAbove: Boolean = false,
    overlapAnchorEdge: Boolean = true,
    isRtl: Boolean = false
): MorphTargetPlacement {
    val safeMargin = marginPx.coerceAtLeast(0)
    val safeGap = gapPx.coerceAtLeast(0)
    val safeBottomInset = maxOf(imeBottomPx.coerceAtLeast(0), navBarBottomPx.coerceAtLeast(0))

    val effectiveTop = maxOf(safeMargin, safeTopPx.coerceAtLeast(0)).toFloat()
    val effectiveBottom = (hostSize.height - safeBottomInset - safeMargin)
        .toFloat()
        .coerceAtLeast(effectiveTop)
    val safeLeft = safeMargin.toFloat()
    val safeRight = (hostSize.width - safeMargin).toFloat().coerceAtLeast(safeLeft)

    val maxSafeW = (safeRight - safeLeft).roundToInt().coerceAtLeast(0)
    val maxSafeH = (effectiveBottom - effectiveTop).roundToInt().coerceAtLeast(0)
    val clampedW = menuSize.width.coerceIn(0, maxSafeW)
    val clampedH = menuSize.height.coerceIn(0, maxSafeH)

    if (anchorInHost == null ||
        hostSize.width <= 0 ||
        hostSize.height <= 0 ||
        anchorInHost.bottom <= 0f ||
        anchorInHost.top >= hostSize.height ||
        anchorInHost.right <= 0f ||
        anchorInHost.left >= hostSize.width
    ) {
        val maxX = (safeRight - clampedW).coerceAtLeast(safeLeft)
        val maxY = (effectiveBottom - clampedH).coerceAtLeast(effectiveTop)
        val centeredX = (safeLeft + ((safeRight - safeLeft) - clampedW) * 0.5f)
            .coerceIn(safeLeft, maxX)
            .roundToInt()
        val centeredY = (effectiveTop + ((effectiveBottom - effectiveTop) - clampedH) * 0.5f)
            .coerceIn(effectiveTop, maxY)
            .roundToInt()
        return MorphTargetPlacement(
            offset = IntOffset(centeredX, centeredY),
            size = IntSize(clampedW, clampedH),
            maxAvailableHeightPx = maxSafeH,
            placeAbove = false
        )
    }

    val menuW = clampedW.toFloat()
    val menuH = clampedH.toFloat()

    val spaceBelow = if (overlapAnchorEdge) {
        (effectiveBottom - anchorInHost.top).coerceAtLeast(0f)
    } else {
        (effectiveBottom - (anchorInHost.bottom + safeGap)).coerceAtLeast(0f)
    }
    val spaceAbove = if (overlapAnchorEdge) {
        (anchorInHost.bottom - effectiveTop).coerceAtLeast(0f)
    } else {
        ((anchorInHost.top - safeGap) - effectiveTop).coerceAtLeast(0f)
    }

    val placeAbove = if (preferAbove) {
        spaceAbove >= menuH || spaceAbove >= spaceBelow
    } else {
        spaceBelow < menuH && spaceAbove > spaceBelow
    }

    val rawY = if (placeAbove) {
        if (overlapAnchorEdge) {
            anchorInHost.bottom - menuH
        } else {
            anchorInHost.top - safeGap - menuH
        }
    } else {
        if (overlapAnchorEdge) {
            anchorInHost.top
        } else {
            anchorInHost.bottom + safeGap
        }
    }
    val maxY = (effectiveBottom - menuH).coerceAtLeast(effectiveTop)
    val clampedY = rawY.coerceIn(effectiveTop, maxY).roundToInt()

    val effectiveAlignment = if (isRtl) {
        when (horizontalAlignment) {
            MorphMenuAlignment.Start -> MorphMenuAlignment.End
            MorphMenuAlignment.Center -> MorphMenuAlignment.Center
            MorphMenuAlignment.End -> MorphMenuAlignment.Start
        }
    } else {
        horizontalAlignment
    }
    val rawX = when (effectiveAlignment) {
        MorphMenuAlignment.Start -> anchorInHost.left
        MorphMenuAlignment.Center -> anchorInHost.left + (anchorInHost.width - menuW) * 0.5f
        MorphMenuAlignment.End -> anchorInHost.right - menuW
    }
    val maxX = (safeRight - menuW).coerceAtLeast(safeLeft)
    val clampedX = rawX.coerceIn(safeLeft, maxX).roundToInt()

    val availableHeightPx = if (overlapAnchorEdge) {
        maxSafeH
    } else {
        maxOf(spaceAbove, spaceBelow).roundToInt().coerceIn(0, maxSafeH)
    }

    return MorphTargetPlacement(
        offset = IntOffset(clampedX, clampedY),
        size = IntSize(clampedW, clampedH),
        maxAvailableHeightPx = availableHeightPx,
        placeAbove = placeAbove
    )
}

private fun morphLerp(start: Float, stop: Float, fraction: Float): Float =
    start + (stop - start) * fraction

/**
 * Pure JVM-testable asymmetric content alpha choreography:
 * - Opening (`isClosing = false`): stays hidden until `p = 0.18f`, then fades in cleanly by `p = 0.70f`.
 * - Closing (`isClosing = true`): fades out completely first (`0f` by `p <= 0.50f`) so the pure
 *   translucent smoked glass card smoothly shrinks and melts back into the originating trigger.
 */
fun computeMorphContentAlpha(
    progress: Float,
    isClosing: Boolean
): Float = if (isClosing) {
    ((progress - 0.50f) / 0.45f).coerceIn(0f, 1f)
} else {
    ((progress - 0.18f) / 0.52f).coerceIn(0f, 1f)
}

/**
 * Resolves the starting/ending glass silhouette bounds. When [anchorInHost] is null (centered
 * modals), synthesizes a compact ~52% x 36% origin centered on [targetRect].
 */
fun computeMorphOriginRect(
    anchorInHost: Rect?,
    targetRect: Rect
): Rect {
    if (anchorInHost != null) return anchorInHost
    val originW = (targetRect.width * 0.52f).coerceAtLeast(1f)
    val originH = (targetRect.height * 0.36f).coerceAtLeast(1f)
    val cx = targetRect.center.x
    val cy = targetRect.center.y
    return Rect(
        left = cx - originW * 0.5f,
        top = cy - originH * 0.5f,
        right = cx + originW * 0.5f,
        bottom = cy + originH * 0.5f
    )
}

/**
 * Pure JVM-testable per-frame bounds, corner-radius, and anchor-aligned anti-slicing transform
 * calculator between [anchorInHost] (`p = 0f`) and [targetRect] (`p = 1f`).
 */
fun computeMorphFrame(
    anchorInHost: Rect?,
    targetRect: Rect,
    anchorCornerRadiusPx: Float,
    targetCornerRadiusPx: Float,
    progress: Float,
    isClosing: Boolean = false,
    horizontalAlignment: MorphMenuAlignment = MorphMenuAlignment.Start,
    placeAbove: Boolean = false,
    nullAnchorCornerRadiusPx: Float = anchorCornerRadiusPx,
    isRtl: Boolean = false
): MorphFrameState {
    val hasAnchor = anchorInHost != null
    val originRect = computeMorphOriginRect(anchorInHost, targetRect)
    val originRadiusPx = if (hasAnchor) anchorCornerRadiusPx else nullAnchorCornerRadiusPx

    val curLeft = morphLerp(originRect.left, targetRect.left, progress)
    val curTop = morphLerp(originRect.top, targetRect.top, progress)
    val curWidth = morphLerp(originRect.width, targetRect.width, progress).coerceAtLeast(1f)
    val curHeight = morphLerp(originRect.height, targetRect.height, progress).coerceAtLeast(1f)
    val rect = Rect(
        left = curLeft,
        top = curTop,
        right = curLeft + curWidth,
        bottom = curTop + curHeight
    )

    val maxCorner = minOf(curWidth, curHeight) * 0.5f
    val cornerRadiusPx = morphLerp(originRadiusPx, targetCornerRadiusPx, progress)
        .coerceIn(0f, maxCorner)

    val cardAlpha = if (hasAnchor) {
        (progress / 0.14f).coerceIn(0f, 1f)
    } else {
        (progress / 0.32f).coerceIn(0f, 1f)
    }

    val contentAlpha = computeMorphContentAlpha(progress = progress, isClosing = isClosing)
    val contentScale = morphLerp(0.90f, 1.0f, progress.coerceIn(0f, 1.05f))

    val targetW = targetRect.width.coerceAtLeast(1f)
    val targetH = targetRect.height.coerceAtLeast(1f)

    val effectiveAlignment = if (isRtl) {
        when (horizontalAlignment) {
            MorphMenuAlignment.Start -> MorphMenuAlignment.End
            MorphMenuAlignment.Center -> MorphMenuAlignment.Center
            MorphMenuAlignment.End -> MorphMenuAlignment.Start
        }
    } else {
        horizontalAlignment
    }

    val pivotX = if (!hasAnchor) {
        0.5f
    } else {
        when (effectiveAlignment) {
            MorphMenuAlignment.Start -> 0f
            MorphMenuAlignment.Center -> 0.5f
            MorphMenuAlignment.End -> 1f
        }
    }
    val pivotY = when {
        !hasAnchor -> 0.5f
        placeAbove -> 1f
        else -> 0f
    }

    val contentLeft = if (!hasAnchor) {
        rect.center.x - targetW * 0.5f
    } else {
        when (effectiveAlignment) {
            MorphMenuAlignment.Start -> rect.left
            MorphMenuAlignment.Center -> rect.center.x - targetW * 0.5f
            MorphMenuAlignment.End -> rect.right - targetW
        }
    }
    val contentTop = when {
        !hasAnchor -> rect.center.y - targetH * 0.5f
        placeAbove -> rect.bottom - targetH
        else -> rect.top
    }

    return MorphFrameState(
        rect = rect,
        cornerRadiusPx = cornerRadiusPx,
        cardAlpha = cardAlpha,
        contentAlpha = contentAlpha,
        contentScale = contentScale,
        contentTranslationX = contentLeft - targetRect.left,
        contentTranslationY = contentTop - targetRect.top,
        contentTransformOrigin = TransformOrigin(pivotX, pivotY)
    )
}

/**
 * Lightweight anchor handle capturing `boundsInRoot()` / `LayoutCoordinates` with a cached
 * fallback rect so closing animations morph back cleanly even inside scrolled or updated lists.
 */
@Stable
class IosMorphMenuAnchor internal constructor() {
    internal var coordinates: LayoutCoordinates? = null
    internal var lastBoundsInRoot: Rect? = null
    internal var attachedTick by mutableIntStateOf(0)
        private set
    internal var triggerHideAlpha by mutableFloatStateOf(1f)

    internal fun updateCoordinates(coords: LayoutCoordinates?) {
        val wasNull = coordinates == null
        coordinates = coords
        if (coords != null && coords.isAttached) {
            lastBoundsInRoot = coords.boundsInRoot()
            if (wasNull) {
                attachedTick++
            }
        }
    }

    fun currentBoundsInRoot(): Rect? {
        val coords = coordinates
        if (coords != null && coords.isAttached) {
            return coords.boundsInRoot().also { lastBoundsInRoot = it }
        }
        return lastBoundsInRoot
    }
}

@Composable
fun rememberIosMorphMenuAnchor(): IosMorphMenuAnchor =
    remember { IosMorphMenuAnchor() }

fun Modifier.morphMenuAnchor(anchor: IosMorphMenuAnchor): Modifier =
    this
        .onGloballyPositioned { coords ->
            anchor.updateCoordinates(if (coords.isAttached) coords else null)
        }
        .graphicsLayer {
            alpha = anchor.triggerHideAlpha
        }

fun Modifier.morphMenuAnchor(onBoundsChanged: (Rect) -> Unit): Modifier =
    onGloballyPositioned { coords ->
        if (coords.isAttached) {
            onBoundsChanged(coords.boundsInRoot())
        }
    }

@Immutable
internal data class IosMorphMenuConfig(
    val anchorCornerRadiusDp: Dp = 16.dp,
    val targetCornerRadiusDp: Dp = 22.dp,
    val horizontalAlignment: MorphMenuAlignment = MorphMenuAlignment.Start,
    val preferAbove: Boolean = false,
    val overlapAnchor: Boolean = true,
    val gapDp: Dp = 4.dp,
    val edgeMarginDp: Dp = 12.dp,
    val dismissOnBackPress: Boolean = true,
    val dismissOnClickOutside: Boolean = true,
    val hideAnchorWhenOpen: Boolean = overlapAnchor,
    val surfaceTintColor: Color? = null,
    val rimAlpha: Float? = null
)

internal class IosMorphMenuEntry(
    val id: Any,
    anchor: IosMorphMenuAnchor?,
    config: IosMorphMenuConfig,
    onDismissRequest: () -> Unit,
    content: @Composable (maxHeightDp: Dp) -> Unit
) {
    var anchor by mutableStateOf(anchor)
    var config by mutableStateOf(config)
    var onDismissRequest by mutableStateOf(onDismissRequest)
    var content by mutableStateOf(content)
    var lastValidAnchorInHost: Rect? = null
}

@Stable
class IosMorphMenuController internal constructor() {
    internal var activeEntry by mutableStateOf<IosMorphMenuEntry?>(null)
    internal var isOverlayMounted by mutableStateOf(false)
    internal var activeAnchor by mutableStateOf<IosMorphMenuAnchor?>(null)

    val isActive: Boolean
        get() = activeEntry != null || isOverlayMounted

    internal fun showOrUpdate(
        id: Any,
        anchor: IosMorphMenuAnchor?,
        config: IosMorphMenuConfig,
        onDismissRequest: () -> Unit,
        content: @Composable (maxHeightDp: Dp) -> Unit
    ) {
        val current = activeEntry
        if (current != null && current.id == id) {
            if (current.anchor !== anchor) {
                current.lastValidAnchorInHost = null
            }
            current.anchor = anchor
            current.config = config
            current.onDismissRequest = onDismissRequest
            current.content = content
            activeAnchor = anchor
        } else {
            if (current != null) {
                current.onDismissRequest()
            }
            activeEntry = IosMorphMenuEntry(
                id = id,
                anchor = anchor,
                config = config,
                onDismissRequest = onDismissRequest,
                content = content
            )
            activeAnchor = anchor
        }
    }

    internal fun dismiss(id: Any) {
        if (activeEntry?.id == id) {
            activeEntry = null
            activeAnchor = null
        }
    }

    fun dismissActive() {
        val current = activeEntry ?: return
        activeEntry = null
        activeAnchor = null
        current.onDismissRequest()
    }
}

@Composable
fun rememberIosMorphMenuController(): IosMorphMenuController =
    remember { IosMorphMenuController() }

val LocalIosMorphMenuController: ProvidableCompositionLocal<IosMorphMenuController?> =
    staticCompositionLocalOf { null }

val LocalInsideMorphMenu: ProvidableCompositionLocal<Boolean> =
    staticCompositionLocalOf { false }

private class MorphHostCoordinatesHolder {
    var coordinates: LayoutCoordinates? = null
    var attachedTick by mutableIntStateOf(0)
        private set

    fun updateCoordinates(coords: LayoutCoordinates?) {
        val wasNull = coordinates == null
        coordinates = coords
        if (wasNull && coords != null) {
            attachedTick++
        }
    }
}

private class MorphFrameHolder {
    var anchorInHost: Rect? = null
    var anchorFrozen: Boolean = false
    var targetRect: Rect = Rect(0f, 0f, 1f, 1f)
    var anchorCornerRadiusPx: Float = 0f
    var targetCornerRadiusPx: Float = 0f
    var nullAnchorCornerRadiusPx: Float = 0f
    var horizontalAlignment: MorphMenuAlignment = MorphMenuAlignment.Start
    var isRtl: Boolean = false
    var placeAbove: Boolean = false
    var isClosing: Boolean = false
    var lastTriggerHideAlpha: Float = 1f

    fun currentLocalCornerRadiusPx(progress: Float): Float {
        val safeP = (if (progress.isFinite()) progress else 0f).coerceIn(0f, 1f)
        val hasAnchor = anchorInHost != null
        val originRect = computeMorphOriginRect(anchorInHost, targetRect)
        val originRadiusPx = if (hasAnchor) anchorCornerRadiusPx else nullAnchorCornerRadiusPx
        val targetW = targetRect.width.coerceAtLeast(1f)
        val targetH = targetRect.height.coerceAtLeast(1f)
        val curW = morphLerp(originRect.width, targetW, safeP).coerceAtLeast(1f)
        val curH = morphLerp(originRect.height, targetH, safeP).coerceAtLeast(1f)
        val sx = (curW / targetW).coerceIn(0.05f, 1f)
        val sy = (curH / targetH).coerceIn(0.05f, 1f)
        val avgScale = (sx + sy) * 0.5f
        val desiredVisualRadius = morphLerp(originRadiusPx, targetCornerRadiusPx, safeP)
            .let { if (it.isFinite()) it else 0f }
            .coerceAtLeast(0f)
        val maxLocalCorner = (minOf(targetW, targetH) * 0.5f).coerceAtLeast(0f)
        return (desiredVisualRadius / avgScale).coerceIn(0f, maxLocalCorner)
    }

    fun currentCardAlpha(progress: Float): Float {
        val safeProgress = (if (progress.isFinite()) progress else 0f).coerceIn(0f, 1f)
        return if (anchorInHost != null) {
            (safeProgress / 0.14f).coerceIn(0f, 1f)
        } else {
            (safeProgress / 0.32f).coerceIn(0f, 1f)
        }
    }
}

private fun safeRoundToInt(value: Float): Int =
    if (value.isFinite()) value.roundToInt() else 0

private fun Rect.isValidInHost(hostW: Float, hostH: Float): Boolean =
    left.isFinite() &&
        top.isFinite() &&
        right.isFinite() &&
        bottom.isFinite() &&
        width > 0f &&
        height > 0f &&
        bottom > 0f &&
        top < hostH &&
        right > 0f &&
        left < hostW

private fun resolveLiveAnchorInHost(
    hostCoords: LayoutCoordinates?,
    entry: IosMorphMenuEntry,
    isOpen: Boolean
): Rect? {
    val anchor = entry.anchor ?: return null
    if (hostCoords != null && hostCoords.isAttached) {
        val hostW = hostCoords.size.width.toFloat()
        val hostH = hostCoords.size.height.toFloat()
        val anchorCoords = anchor.coordinates
        if (anchorCoords != null && anchorCoords.isAttached) {
            val local = runCatching {
                hostCoords.localBoundingBoxOf(anchorCoords, clipBounds = false)
            }.getOrElse {
                val bounds = anchorCoords.boundsInRoot()
                val hb = hostCoords.boundsInRoot()
                bounds.translate(-hb.left, -hb.top)
            }
            if (local.isValidInHost(hostW, hostH)) {
                entry.lastValidAnchorInHost = local
                return local
            }
        }
        if (isOpen) {
            val fallbackBounds = anchor.lastBoundsInRoot
            if (fallbackBounds != null) {
                val hb = hostCoords.boundsInRoot()
                val local = fallbackBounds.translate(-hb.left, -hb.top)
                if (local.isValidInHost(hostW, hostH)) {
                    entry.lastValidAnchorInHost = local
                    return local
                }
            }
        }
    }
    return entry.lastValidAnchorInHost?.takeIf {
        it.left.isFinite() && it.top.isFinite() && it.right.isFinite() && it.bottom.isFinite()
    }
}

/**
 * In-window host rendering iOS 27 Control-Centre Smoked Liquid Glass morphing menus over
 * [backdrop]. Completely unmounts overlay nodes and shaders when closed (0% idle GPU/RAM).
 */
@Composable
fun IosLiquidGlassMorphMenuHost(
    backdrop: LayerBackdrop,
    modifier: Modifier = Modifier,
    controller: IosMorphMenuController = rememberIosMorphMenuController(),
    content: @Composable () -> Unit
) {
    val hostHolder = remember { MorphHostCoordinatesHolder() }
    val activeEntry = controller.activeEntry
    var renderedEntry by remember { mutableStateOf<IosMorphMenuEntry?>(null) }
    var lastRenderedId by remember { mutableStateOf<Any?>(null) }
    val animProgress = remember { Animatable(0f) }

    LaunchedEffect(activeEntry) {
        if (activeEntry != null) {
            if (lastRenderedId != null && lastRenderedId != activeEntry.id) {
                animProgress.snapTo(0f)
            }
            lastRenderedId = activeEntry.id
            renderedEntry = activeEntry
            controller.isOverlayMounted = true
            animProgress.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = 520f,
                    visibilityThreshold = 0.0005f
                )
            )
        } else if (renderedEntry != null) {
            animProgress.animateTo(
                targetValue = 0f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = 620f,
                    visibilityThreshold = 0.001f
                )
            )
            renderedEntry = null
            lastRenderedId = null
            controller.isOverlayMounted = false
        }
    }

    Box(
        modifier = modifier.onGloballyPositioned { coords ->
            hostHolder.updateCoordinates(if (coords.isAttached) coords else null)
        }
    ) {
        CompositionLocalProvider(LocalIosMorphMenuController provides controller) {
            content()
        }

        val currentEntry = renderedEntry
        if (currentEntry != null) {
            val isDark = LocalAppColors.current.isDark
            val density = LocalDensity.current
            val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
            val config = currentEntry.config
            val isOpen = activeEntry?.id == currentEntry.id
            val isClosing = !isOpen

            BackHandler(
                enabled = isOpen && config.dismissOnBackPress
            ) {
                currentEntry.onDismissRequest()
            }

            val scrimMaxAlpha = if (isDark) 0.24f else 0.12f
            val imeBottomPx = WindowInsets.ime.getBottom(density)
            val navBarBottomPx = WindowInsets.navigationBars.getBottom(density)
            val statusBarTopPx = WindowInsets.statusBars.getTop(density)
            val gapPx = with(density) { config.gapDp.roundToPx() }
            val marginPx = with(density) { config.edgeMarginDp.roundToPx() }
            val anchorCornerPx = with(density) { config.anchorCornerRadiusDp.toPx() }
            val targetCornerPx = with(density) { config.targetCornerRadiusDp.toPx() }
            val nullOriginCornerPx = with(density) { 18.dp.toPx() }
            val blurPx = with(density) { 28.dp.toPx() }
            val refHeightPx = with(density) { 5.dp.toPx() }
            val refAmountPx = with(density) { 10.dp.toPx() }

            val glassSurfaceTint = if (isDark) {
                Color(0xFF222226).copy(alpha = 0.46f)
            } else {
                Color(0xFFF9F9FB).copy(alpha = 0.66f)
            }
            val topSpecularWash = remember(isDark) {
                Brush.verticalGradient(
                    0.0f to Color.White.copy(alpha = if (isDark) 0.08f else 0.16f),
                    0.38f to Color.White.copy(alpha = if (isDark) 0.015f else 0.03f),
                    1.0f to Color.Transparent
                )
            }
            val rimBrush = remember(isDark) {
                if (isDark) {
                    Brush.linearGradient(
                        0.0f to Color.White.copy(alpha = 0.28f),
                        0.50f to Color.White.copy(alpha = 0.07f),
                        1.0f to Color.White.copy(alpha = 0.18f)
                    )
                } else {
                    Brush.linearGradient(
                        0.0f to Color.White.copy(alpha = 0.72f),
                        0.50f to Color.White.copy(alpha = 0.20f),
                        1.0f to Color.White.copy(alpha = 0.45f)
                    )
                }
            }
            val shadowColor = Color.Black.copy(alpha = if (isDark) 0.44f else 0.16f)

            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = AbsoluteAlignment.TopLeft
            ) {
                // Layer 1: Dismiss scrim behind the card.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .drawBehind {
                            val alpha = scrimMaxAlpha * animProgress.value.coerceIn(0f, 1f)
                            if (alpha > 0.001f) {
                                drawRect(Color.Black.copy(alpha = alpha))
                            }
                        }
                        .then(
                            if (isOpen && config.dismissOnClickOutside) {
                                Modifier.pointerInput(currentEntry.id) {
                                    detectTapGestures {
                                        currentEntry.onDismissRequest()
                                    }
                                }
                            } else {
                                Modifier
                            }
                        )
                )

                // Layer 2: Morphing menu card.
                key(currentEntry.id) {
                    val frameHolder = remember(currentEntry.id) { MorphFrameHolder() }
                    val reusedClipPath = remember(currentEntry.id) { Path() }
                    frameHolder.isClosing = isClosing
                    frameHolder.anchorCornerRadiusPx = anchorCornerPx
                    frameHolder.targetCornerRadiusPx = targetCornerPx
                    frameHolder.nullAnchorCornerRadiusPx = nullOriginCornerPx
                    frameHolder.horizontalAlignment = config.horizontalAlignment
                    frameHolder.isRtl = isRtl

                    val anchorToHide = currentEntry.anchor
                    val shouldHideAnchor = anchorToHide != null && config.hideAnchorWhenOpen
                    DisposableEffect(anchorToHide, shouldHideAnchor) {
                        if (!shouldHideAnchor) {
                            frameHolder.lastTriggerHideAlpha = 1f
                            anchorToHide?.triggerHideAlpha = 1f
                        }
                        onDispose {
                            frameHolder.lastTriggerHideAlpha = 1f
                            anchorToHide?.triggerHideAlpha = 1f
                        }
                    }

                    hostHolder.attachedTick
                    currentEntry.anchor?.attachedTick

                    val hostCoords = hostHolder.coordinates?.takeIf { it.isAttached }
                    val (safeTopInHost, safeImeInHost, safeNavInHost) = if (hostCoords != null) {
                        val hb = hostCoords.boundsInRoot()
                        val rootH = hostCoords.findRootCoordinates().size.height
                        val top = (statusBarTopPx - hb.top).roundToInt().coerceAtLeast(0)
                        val bottomOverlap = (rootH - hb.bottom).coerceAtLeast(0f)
                        val ime = (imeBottomPx - bottomOverlap).roundToInt().coerceAtLeast(0)
                        val nav = (navBarBottomPx - bottomOverlap).roundToInt().coerceAtLeast(0)
                        Triple(top, ime, nav)
                    } else {
                        Triple(statusBarTopPx, imeBottomPx, navBarBottomPx)
                    }

                    val compositionAnchorInHost = resolveLiveAnchorInHost(
                        hostCoords = hostCoords,
                        entry = currentEntry,
                        isOpen = isOpen
                    )

                    val availableMaxHeightDp = if (hostCoords != null) {
                        val res = computeMorphTargetRect(
                            anchorInHost = compositionAnchorInHost,
                            menuSize = IntSize.Zero,
                            hostSize = hostCoords.size,
                            imeBottomPx = safeImeInHost,
                            safeTopPx = safeTopInHost,
                            navBarBottomPx = safeNavInHost,
                            gapPx = gapPx,
                            marginPx = marginPx,
                            horizontalAlignment = config.horizontalAlignment,
                            preferAbove = config.preferAbove,
                            overlapAnchorEdge = config.overlapAnchor,
                            isRtl = isRtl
                        )
                        with(density) { res.maxAvailableHeightPx.coerceAtLeast(1).toDp() }
                    } else {
                        460.dp
                    }

                    val glassConfig = LocalLiquidGlassConfig.current
                    val popupsStyle = glassConfig.popupsAndMenusStyle
                    val synced = resolveRoleSurfaceTuning(
                        glassConfig = glassConfig,
                        sectionStyle = popupsStyle,
                        role = GlassSurfaceRole.POPUP_MENU,
                        isDark = isDark
                    )
                    val customRimAlpha = config.rimAlpha ?: if (config.surfaceTintColor != null) 0.78f else null
                    val solidShadowElevationPx = with(density) { 26.dp.toPx() }
                    val solidSurfaceColor = config.surfaceTintColor?.copy(alpha = 0.96f)
                        ?: if (isDark) Color(0xFF1C1C1E) else Color.White

                    val cardSurfaceModifier = if (popupsStyle == GlassSurfaceStyle.SOLID) {
                        Modifier
                            .graphicsLayer {
                                val p = animProgress.value.coerceIn(0f, 1f)
                                val cardAlpha = frameHolder.currentCardAlpha(p)
                                val originRect = computeMorphOriginRect(frameHolder.anchorInHost, frameHolder.targetRect)
                                val targetW = frameHolder.targetRect.width.coerceAtLeast(1f)
                                val targetH = frameHolder.targetRect.height.coerceAtLeast(1f)
                                val curW = morphLerp(originRect.width, targetW, p).coerceAtLeast(1f)
                                val curH = morphLerp(originRect.height, targetH, p).coerceAtLeast(1f)
                                val curCenterX = morphLerp(originRect.center.x, frameHolder.targetRect.center.x, p)
                                val curCenterY = morphLerp(originRect.center.y, frameHolder.targetRect.center.y, p)
                                transformOrigin = TransformOrigin.Center
                                translationX = curCenterX - frameHolder.targetRect.center.x
                                translationY = curCenterY - frameHolder.targetRect.center.y
                                scaleX = (curW / targetW).coerceIn(0.01f, 1f)
                                scaleY = (curH / targetH).coerceIn(0.01f, 1f)
                                alpha = cardAlpha
                                shape = RoundedCornerShape(frameHolder.currentLocalCornerRadiusPx(p))
                                clip = true
                                shadowElevation = if (cardAlpha > 0.002f) solidShadowElevationPx else 0f
                                ambientShadowColor = shadowColor
                                spotShadowColor = shadowColor
                            }
                            .background(solidSurfaceColor)
                    } else {
                        Modifier
                            .graphicsLayer {
                                val p = animProgress.value.coerceIn(0f, 1f)
                                val originRect = computeMorphOriginRect(frameHolder.anchorInHost, frameHolder.targetRect)
                                val targetW = frameHolder.targetRect.width.coerceAtLeast(1f)
                                val targetH = frameHolder.targetRect.height.coerceAtLeast(1f)
                                val curW = morphLerp(originRect.width, targetW, p).coerceAtLeast(1f)
                                val curH = morphLerp(originRect.height, targetH, p).coerceAtLeast(1f)
                                val curCenterX = morphLerp(originRect.center.x, frameHolder.targetRect.center.x, p)
                                val curCenterY = morphLerp(originRect.center.y, frameHolder.targetRect.center.y, p)
                                transformOrigin = TransformOrigin.Center
                                translationX = curCenterX - frameHolder.targetRect.center.x
                                translationY = curCenterY - frameHolder.targetRect.center.y
                                scaleX = (curW / targetW).coerceIn(0.01f, 1f)
                                scaleY = (curH / targetH).coerceIn(0.01f, 1f)
                            }
                            .drawBackdrop(
                                backdrop = backdrop,
                                shape = { RoundedCornerShape(targetCornerPx) },
                                effects = {
                                    val minDim = minOf(size.width, size.height)
                                    if (minDim.isFinite() && minDim > 2f) {
                                        if (synced == null || synced.vibrancy) {
                                            vibrancy()
                                        }
                                        val effBlurPx = if (synced != null) {
                                            synced.blurRadiusDp.dp.toPx()
                                        } else {
                                            blurPx
                                        }
                                        if (effBlurPx.isFinite() && effBlurPx > 0.5f) {
                                            blur(effBlurPx, edgeTreatment = TileMode.Clamp)
                                        }
                                        if (popupsStyle == GlassSurfaceStyle.LIQUID_GLASS) {
                                            if (synced != null) {
                                                val (lensH, lensA) = synced.clampLensForSize(
                                                    minDimensionPx = minDim,
                                                    density = density.density
                                                )
                                                if (lensH >= 0.75f && lensA >= 0.75f) {
                                                    lens(
                                                        refractionHeight = lensH,
                                                        refractionAmount = lensA,
                                                        depthEffect = synced.depthEffect,
                                                        chromaticAberration = synced.chromaticAberration
                                                    )
                                                }
                                            } else {
                                                val safeRefH = refHeightPx.coerceAtMost(minDim * 0.38f)
                                                val safeRefA = refAmountPx.coerceAtMost(minDim * 0.45f)
                                                if (safeRefH.isFinite() && safeRefA.isFinite() &&
                                                    safeRefH > 0.5f && safeRefA > 0.5f
                                                ) {
                                                    lens(
                                                        refractionHeight = safeRefH,
                                                        refractionAmount = safeRefA,
                                                        depthEffect = true,
                                                        chromaticAberration = false
                                                    )
                                                }
                                            }
                                        }
                                    }
                                },
                                highlight = { null },
                                shadow = {
                                    if (frameHolder.currentCardAlpha(animProgress.value) <= 0.002f ||
                                        (synced != null && !synced.dropShadow)
                                    ) {
                                        null
                                    } else {
                                        Shadow(
                                            radius = 26.dp,
                                            offset = DpOffset(0.dp, 12.dp),
                                            color = synced?.shadowColor ?: shadowColor
                                        )
                                    }
                                },
                                layerBlock = {
                                    alpha = frameHolder.currentCardAlpha(animProgress.value)
                                },
                                onDrawBackdrop = { drawBackdrop ->
                                    drawRect(if (isDark) Color(0xFF0A0A0C) else Color(0xFFF2F2F7))
                                    drawBackdrop()
                                },
                                onDrawSurface = {
                                    val customSurfaceTint = config.surfaceTintColor
                                    if (customSurfaceTint != null) {
                                        drawRect(customSurfaceTint)
                                    } else {
                                        drawRect(synced?.surfaceColor ?: glassSurfaceTint)
                                        if (synced == null || synced.topSheen) {
                                            drawRect(topSpecularWash)
                                        }
                                    }
                                }
                            )
                    }

                    // Measure and place the popup ONCE at its exact final resting size and
                    // coordinates; all morph motion runs strictly on the GPU via graphicsLayer.
                    Layout(
                        content = {
                            Box(
                                modifier = cardSurfaceModifier
                                    .drawWithContent {
                                        val p = animProgress.value.coerceIn(0f, 1f)
                                        val cardAlpha = frameHolder.currentCardAlpha(p)
                                        val r = frameHolder.currentLocalCornerRadiusPx(p)
                                        if (config.hideAnchorWhenOpen && anchorToHide != null) {
                                            val nextTriggerAlpha = 1f - (p / 0.14f).coerceIn(0f, 1f)
                                            if (frameHolder.lastTriggerHideAlpha != nextTriggerAlpha) {
                                                frameHolder.lastTriggerHideAlpha = nextTriggerAlpha
                                                anchorToHide.triggerHideAlpha = nextTriggerAlpha
                                            }
                                        }
                                        if (popupsStyle == GlassSurfaceStyle.SOLID) {
                                            this@drawWithContent.drawContent()
                                        } else {
                                            reusedClipPath.rewind()
                                            reusedClipPath.addRoundRect(
                                                RoundRect(
                                                    left = 0f,
                                                    top = 0f,
                                                    right = size.width,
                                                    bottom = size.height,
                                                    cornerRadius = CornerRadius(r, r)
                                                )
                                            )
                                            clipPath(reusedClipPath) {
                                                this@drawWithContent.drawContent()
                                            }
                                        }
                                        if (cardAlpha > 0.002f &&
                                            (popupsStyle == GlassSurfaceStyle.SOLID || synced == null || synced.edgeHighlight)
                                        ) {
                                            val stroke = 0.75.dp.toPx()
                                            if (size.width > stroke && size.height > stroke) {
                                                val half = stroke * 0.5f
                                                val maxR = minOf(
                                                    size.width - stroke,
                                                    size.height - stroke
                                                ) * 0.5f
                                                val rimR = (r - half).coerceIn(0f, maxR)
                                                val rimLayerAlpha = if (popupsStyle == GlassSurfaceStyle.SOLID) 1f else cardAlpha
                                                if (customRimAlpha != null) {
                                                    drawRoundRect(
                                                        color = Color.White.copy(alpha = customRimAlpha),
                                                        topLeft = Offset(half, half),
                                                        size = Size(
                                                            width = size.width - stroke,
                                                            height = size.height - stroke
                                                        ),
                                                        cornerRadius = CornerRadius(rimR, rimR),
                                                        alpha = rimLayerAlpha,
                                                        style = Stroke(width = stroke)
                                                    )
                                                } else if (popupsStyle == GlassSurfaceStyle.SOLID && !isDark) {
                                                    drawRoundRect(
                                                        color = Color.Black.copy(alpha = 0.09f),
                                                        topLeft = Offset(half, half),
                                                        size = Size(
                                                            width = size.width - stroke,
                                                            height = size.height - stroke
                                                        ),
                                                        cornerRadius = CornerRadius(rimR, rimR),
                                                        alpha = rimLayerAlpha,
                                                        style = Stroke(width = stroke)
                                                    )
                                                } else {
                                                    drawRoundRect(
                                                        brush = rimBrush,
                                                        topLeft = Offset(half, half),
                                                        size = Size(
                                                            width = size.width - stroke,
                                                            height = size.height - stroke
                                                        ),
                                                        cornerRadius = CornerRadius(rimR, rimR),
                                                        alpha = rimLayerAlpha,
                                                        style = Stroke(width = stroke)
                                                    )
                                                }
                                            }
                                        }
                                    }
                            ) {
                                // Click absorber strictly BEHIND content so dead-padding taps inside
                                // the card never leak through to Layer 1's dismiss scrim.
                                Box(
                                    modifier = Modifier
                                        .matchParentSize()
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                            onClick = {}
                                        )
                                )

                                // Fixed-size menu content with asymmetric GPU alpha choreography.
                                Box(
                                    modifier = Modifier.graphicsLayer {
                                        val p = animProgress.value.coerceIn(0f, 1f)
                                        val contentAlpha = computeMorphContentAlpha(
                                            progress = p,
                                            isClosing = frameHolder.isClosing
                                        )
                                        alpha = if (contentAlpha.isFinite()) contentAlpha.coerceIn(0f, 1f) else 1f
                                    }
                                ) {
                                    CompositionLocalProvider(LocalInsideMorphMenu provides true) {
                                        currentEntry.content(availableMaxHeightDp)
                                    }
                                }
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    ) { measurables, constraints ->
                        val liveHostCoords = hostHolder.coordinates?.takeIf { it.isAttached } ?: hostCoords
                        val hostW = if (constraints.hasBoundedWidth) {
                            constraints.maxWidth
                        } else {
                            liveHostCoords?.size?.width ?: 0
                        }
                        val hostH = if (constraints.hasBoundedHeight) {
                            constraints.maxHeight
                        } else {
                            liveHostCoords?.size?.height ?: 0
                        }
                        val hostSize = IntSize(hostW, hostH)

                        // Freeze the anchor snapshot on first valid resolution so background
                        // layout changes never perturb the morph trajectory mid-flight.
                        val anchorForSession = if (frameHolder.anchorFrozen) {
                            frameHolder.anchorInHost
                        } else {
                            val resolved = resolveLiveAnchorInHost(
                                hostCoords = liveHostCoords,
                                entry = currentEntry,
                                isOpen = isOpen
                            )
                            if (resolved != null || currentEntry.anchor == null) {
                                frameHolder.anchorInHost = resolved
                                frameHolder.anchorFrozen = true
                            }
                            resolved
                        }
                        val (liveSafeTop, liveSafeIme, liveSafeNav) = if (liveHostCoords != null) {
                            val hb = liveHostCoords.boundsInRoot()
                            val rootH = liveHostCoords.findRootCoordinates().size.height
                            val top = safeRoundToInt(statusBarTopPx - hb.top).coerceAtLeast(0)
                            val bottomOverlap = (rootH - hb.bottom).coerceAtLeast(0f)
                            val ime = safeRoundToInt(imeBottomPx - bottomOverlap).coerceAtLeast(0)
                            val nav = safeRoundToInt(navBarBottomPx - bottomOverlap).coerceAtLeast(0)
                            Triple(top, ime, nav)
                        } else {
                            Triple(safeTopInHost, safeImeInHost, safeNavInHost)
                        }

                        val pre = computeMorphTargetRect(
                            anchorInHost = anchorForSession,
                            menuSize = IntSize.Zero,
                            hostSize = hostSize,
                            imeBottomPx = liveSafeIme,
                            safeTopPx = liveSafeTop,
                            navBarBottomPx = liveSafeNav,
                            gapPx = gapPx,
                            marginPx = marginPx,
                            horizontalAlignment = config.horizontalAlignment,
                            preferAbove = config.preferAbove,
                            overlapAnchorEdge = config.overlapAnchor,
                            isRtl = isRtl
                        )
                        val maxTargetW = (hostW - marginPx * 2).coerceAtLeast(0)
                        val maxTargetH = pre.maxAvailableHeightPx.coerceIn(1, hostH.coerceAtLeast(1))

                        val cardPlaceable = measurables[0].measure(
                            Constraints(
                                minWidth = 0,
                                maxWidth = maxTargetW,
                                minHeight = 0,
                                maxHeight = maxTargetH
                            )
                        )

                        val placement = computeMorphTargetRect(
                            anchorInHost = anchorForSession,
                            menuSize = IntSize(cardPlaceable.width, cardPlaceable.height),
                            hostSize = hostSize,
                            imeBottomPx = liveSafeIme,
                            safeTopPx = liveSafeTop,
                            navBarBottomPx = liveSafeNav,
                            gapPx = gapPx,
                            marginPx = marginPx,
                            horizontalAlignment = config.horizontalAlignment,
                            preferAbove = config.preferAbove,
                            overlapAnchorEdge = config.overlapAnchor,
                            isRtl = isRtl
                        )

                        frameHolder.placeAbove = placement.placeAbove
                        frameHolder.targetRect = Rect(
                            left = placement.offset.x.toFloat(),
                            top = placement.offset.y.toFloat(),
                            right = (placement.offset.x + placement.size.width).toFloat(),
                            bottom = (placement.offset.y + placement.size.height).toFloat()
                        )

                        layout(hostW, hostH) {
                            cardPlaceable.place(placement.offset.x, placement.offset.y)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Anchored in-window Control-Centre Smoked Liquid Glass morphing menu rendered inside the
 * nearest [IosLiquidGlassMorphMenuHost].
 */
@Composable
fun IosLiquidGlassMorphMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    anchor: IosMorphMenuAnchor? = null,
    anchorCornerRadiusDp: Dp = 16.dp,
    targetCornerRadiusDp: Dp = 22.dp,
    horizontalAlignment: MorphMenuAlignment = MorphMenuAlignment.Start,
    preferAbove: Boolean = false,
    overlapAnchor: Boolean = true,
    gapDp: Dp = 4.dp,
    edgeMarginDp: Dp = 12.dp,
    dismissOnBackPress: Boolean = true,
    dismissOnClickOutside: Boolean = true,
    hideAnchorWhenOpen: Boolean = overlapAnchor,
    surfaceTintColor: Color? = null,
    rimAlpha: Float? = null,
    content: @Composable (maxHeightDp: Dp) -> Unit
) {
    val controller = LocalIosMorphMenuController.current ?: return
    val entryId = remember { Any() }

    val config = remember(
        anchorCornerRadiusDp,
        targetCornerRadiusDp,
        horizontalAlignment,
        preferAbove,
        overlapAnchor,
        gapDp,
        edgeMarginDp,
        dismissOnBackPress,
        dismissOnClickOutside,
        hideAnchorWhenOpen,
        surfaceTintColor,
        rimAlpha
    ) {
        IosMorphMenuConfig(
            anchorCornerRadiusDp = anchorCornerRadiusDp,
            targetCornerRadiusDp = targetCornerRadiusDp,
            horizontalAlignment = horizontalAlignment,
            preferAbove = preferAbove,
            overlapAnchor = overlapAnchor,
            gapDp = gapDp,
            edgeMarginDp = edgeMarginDp,
            dismissOnBackPress = dismissOnBackPress,
            dismissOnClickOutside = dismissOnClickOutside,
            hideAnchorWhenOpen = hideAnchorWhenOpen,
            surfaceTintColor = surfaceTintColor,
            rimAlpha = rimAlpha
        )
    }

    SideEffect {
        if (expanded) {
            controller.showOrUpdate(
                id = entryId,
                anchor = anchor,
                config = config,
                onDismissRequest = onDismissRequest,
                content = content
            )
        } else {
            controller.dismiss(entryId)
        }
    }

    DisposableEffect(controller, entryId) {
        onDispose {
            controller.dismiss(entryId)
        }
    }
}
