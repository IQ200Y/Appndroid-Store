package com.ios27.appstore.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp as lerpDp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.ios27.appstore.R
import com.ios27.appstore.ui.theme.LocalAppColors
import com.ios27.appstore.ui.theme.LocalAppWindowLayout
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Shared in-window expandable iOS 27 modal sheet container matching [AccountSettingsSheet].
 *
 * Opens smoothly as a partial ~84% modal sheet with 28.dp rounded top corners and
 * expands seamlessly to 100% fullscreen edge-to-edge under the status bar on upward
 * scroll or header drag, keeping Kyant0 Backdrop and Haze blur live.
 */
@Composable
fun IosExpandableSheetOverlay(
    visible: Boolean,
    title: String,
    onDismiss: () -> Unit,
    onExitAnimationFinished: () -> Unit,
    modifier: Modifier = Modifier,
    isScrolled: Boolean = false,
    scrollReveal: ProgressiveBlurRevealState? = null,
    onBackPress: (() -> Unit)? = null,
    leadingAction: (@Composable (backdrop: Backdrop) -> Unit)? = null,
    trailingAction: (@Composable (backdrop: Backdrop) -> Unit)? = null,
    modalActive: Boolean = false,
    modalOverlay: (@Composable BoxScope.(backdrop: Backdrop) -> Unit)? = null,
    content: @Composable (topContentPadding: Dp, bottomContentPadding: Dp) -> Unit
) {
    val layout = LocalAppWindowLayout.current
    val colors = LocalAppColors.current
    val isDark = colors.isDark
    val canvasBackground = if (isDark) Color(0xFF000000) else Color(0xFFF2F2F7)
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val view = LocalView.current

    val sheetMorphController = rememberIosMorphMenuController()
    val presentation = remember { Animatable(0f) }
    val expansion = remember { Animatable(0f) }
    val dismissDragPx = remember { Animatable(0f) }
    var settleJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(visible) {
        if (visible) {
            settleJob?.cancel()
            dismissDragPx.snapTo(0f)
            presentation.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = 0.86f,
                    stiffness = 360f
                )
            )
        } else {
            settleJob?.cancel()
            presentation.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing)
            )
            expansion.snapTo(0f)
            dismissDragPx.snapTo(0f)
            sheetMorphController.dismissActive()
            onExitAnimationFinished()
        }
    }

    val expandedLightStatus = !layout.isTablet && !isDark && expansion.value >= 0.70f && visible
    LaunchedEffect(visible, layout.isTablet, isDark, expandedLightStatus) {
        if (!visible) return@LaunchedEffect
        val window = view.context.findSheetActivity()?.window ?: return@LaunchedEffect
        WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars =
            if (layout.isTablet) !isDark else expandedLightStatus
    }
    DisposableEffect(isDark) {
        onDispose {
            val window = view.context.findSheetActivity()?.window ?: return@onDispose
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !isDark
        }
    }

    BackHandler(enabled = visible) {
        when {
            sheetMorphController.isActive -> sheetMorphController.dismissActive()
            onBackPress != null -> onBackPress()
            else -> onDismiss()
        }
    }

    BoxWithConstraints(
        modifier = modifier.fillMaxSize()
    ) {
        val containerHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val restTopPx = containerHeightPx * 0.16f
        val expandRangePx = restTopPx.coerceAtLeast(1f)
        val dismissThresholdPx = with(density) { 112.dp.toPx() }

        fun applyDragDelta(dy: Float): Float {
            if (dy == 0f) return 0f
            settleJob?.cancel()
            var consumed = 0f
            if (dy < 0f) {
                var remainingUp = -dy
                if (dismissDragPx.value > 0f) {
                    val used = minOf(remainingUp, dismissDragPx.value)
                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        dismissDragPx.snapTo((dismissDragPx.value - used).coerceAtLeast(0f))
                    }
                    remainingUp -= used
                    consumed -= used
                }
                if (remainingUp > 0f && expansion.value < 1f) {
                    val remainingExpandPx = (1f - expansion.value) * expandRangePx
                    val used = minOf(remainingUp, remainingExpandPx)
                    val next = (expansion.value + used / expandRangePx).coerceIn(0f, 1f)
                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        expansion.snapTo(next)
                    }
                    consumed -= used
                }
            } else {
                var remainingDown = dy
                if (expansion.value > 0f) {
                    val currentExpandPx = expansion.value * expandRangePx
                    val used = minOf(remainingDown, currentExpandPx)
                    val next = (expansion.value - used / expandRangePx).coerceIn(0f, 1f)
                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        expansion.snapTo(next)
                    }
                    remainingDown -= used
                    consumed += used
                }
                if (remainingDown > 0f) {
                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        dismissDragPx.snapTo(dismissDragPx.value + remainingDown * 0.88f)
                    }
                    consumed += remainingDown
                }
            }
            return consumed
        }

        fun settleAfterDrag(velocityY: Float): Boolean {
            if (dismissDragPx.value > dismissThresholdPx ||
                (velocityY > 1400f && expansion.value <= 0.08f)
            ) {
                onDismiss()
                return true
            }
            if (dismissDragPx.value > 0f) {
                settleJob?.cancel()
                settleJob = scope.launch {
                    launch {
                        dismissDragPx.animateTo(
                            targetValue = 0f,
                            animationSpec = spring(dampingRatio = 0.85f, stiffness = 380f)
                        )
                    }
                    launch {
                        expansion.animateTo(
                            targetValue = 0f,
                            animationSpec = spring(dampingRatio = 0.85f, stiffness = 380f)
                        )
                    }
                }
                return true
            }
            if (expansion.value in 0.001f..0.999f) {
                val targetExpand = if (expansion.value >= 0.40f || velocityY < -700f) 1f else 0f
                settleJob?.cancel()
                settleJob = scope.launch {
                    expansion.animateTo(
                        targetValue = targetExpand,
                        animationSpec = spring(dampingRatio = 0.86f, stiffness = 380f)
                    )
                }
                return true
            }
            return false
        }

        val sheetNestedScroll = remember(expandRangePx, dismissThresholdPx) {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (available.y < 0f && (dismissDragPx.value > 0f || expansion.value < 1f)) {
                        val consumedY = applyDragDelta(available.y)
                        return Offset(0f, consumedY)
                    }
                    if (available.y > 0f && dismissDragPx.value > 0f) {
                        val consumedY = applyDragDelta(available.y)
                        return Offset(0f, consumedY)
                    }
                    return Offset.Zero
                }

                override fun onPostScroll(
                    consumed: Offset,
                    available: Offset,
                    source: NestedScrollSource
                ): Offset {
                    if (source == NestedScrollSource.UserInput && available.y > 0f) {
                        val consumedY = applyDragDelta(available.y)
                        return Offset(0f, consumedY)
                    }
                    return Offset.Zero
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    val shouldConsumeVelocity = settleAfterDrag(available.y)
                    return if (shouldConsumeVelocity) available else Velocity.Zero
                }
            }
        }

        val expandFraction = expansion.value.coerceIn(0f, 1f)
        val dismissFactor = (1f - (dismissDragPx.value / (containerHeightPx * 0.45f))).coerceIn(0f, 1f)
        val phoneScrimAlpha = (0.48f + 0.24f * expandFraction) * presentation.value * dismissFactor
        val scrimAlpha = if (layout.isTablet) 0.38f * presentation.value else phoneScrimAlpha

        val currentTopPx = (restTopPx * (1f - expandFraction) + dismissDragPx.value)
            .coerceIn(0f, containerHeightPx)
        val currentSheetHeightDp = with(density) { (containerHeightPx - currentTopPx).coerceAtLeast(0f).toDp() }
        val cornerDp = lerpDp(28.dp, 0.dp, expandFraction)
        val sheetShape = if (layout.isTablet) {
            RoundedCornerShape(26.dp)
        } else {
            RoundedCornerShape(topStart = cornerDp, topEnd = cornerDp)
        }

        val statusBarTopDp = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val navBarBottomDp = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val dynamicStatusPad = if (layout.isTablet) 0.dp else lerpDp(0.dp, statusBarTopDp, expandFraction)
        val topContentPadding = dynamicStatusPad + 64.dp
        val bottomContentPadding = if (layout.isTablet) 24.dp else navBarBottomDp + 28.dp
        val modalMaxWidth = if (layout.isTablet) {
            minOf(layout.modalSheetMaxWidth, (maxWidth - 48.dp).coerceAtLeast(320.dp))
        } else {
            maxWidth
        }
        val effectiveSheetHeightDp = if (layout.isTablet) {
            val safeMaxH = (maxHeight - 32.dp).coerceAtLeast(240.dp)
            val minH = 520.dp.coerceAtMost(safeMaxH)
            val maxH = 760.dp.coerceAtLeast(minH)
            (maxHeight * 0.86f).coerceIn(minH, maxH)
        } else {
            currentSheetHeightDp
        }

        val headerDragState = rememberDraggableState { delta ->
            applyDragDelta(delta)
        }

        val glassConfig = LocalLiquidGlassConfig.current
        val popupBackdrop = rememberLayerBackdrop()
        val sheetBackdrop = rememberLayerBackdrop()
        val sheetHaze = rememberHazeState()
        val showTopBarBlur = visible && (scrollReveal?.isVisible ?: isScrolled)
        val captureSheetBackdrop = !sheetMorphController.isActive &&
            ((visible && (glassConfig.needsButtonsLiveBackdrop || glassConfig.needsPopupsLiveBackdrop)) ||
                (modalActive && glassConfig.needsPopupsLiveBackdrop))
        // Never pass popupBackdrop into descendants of Box(Modifier.layerBackdrop(popupBackdrop))
        // because drawing a LayerBackdrop into itself causes an immediate cyclic RenderNode crash.
        val headerGlassActive = visible && !sheetMorphController.isActive

        IosLiquidGlassMorphMenuHost(
            backdrop = popupBackdrop,
            controller = sheetMorphController,
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (sheetMorphController.isActive && glassConfig.needsPopupsLiveBackdrop) {
                            Modifier.layerBackdrop(popupBackdrop)
                        } else {
                            Modifier
                        }
                    )
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = scrimAlpha))
                        .clickable(interactionSource = null, indication = null) {
                            if (visible) onDismiss()
                        }
                )

                Box(
                    modifier = Modifier
                        .align(if (layout.isTablet) Alignment.Center else Alignment.BottomCenter)
                        .then(
                            if (layout.isTablet) Modifier.width(modalMaxWidth)
                            else Modifier.fillMaxWidth()
                        )
                        .height(effectiveSheetHeightDp)
                        .graphicsLayer {
                            if (layout.isTablet) {
                                val scale = 0.94f + 0.06f * presentation.value
                                scaleX = scale
                                scaleY = scale
                                alpha = presentation.value
                            } else {
                                translationY = (1f - presentation.value) * (containerHeightPx - currentTopPx).coerceAtLeast(1f)
                            }
                        }
                        .shadow(
                            elevation = if (layout.isTablet) 28.dp else lerpDp(24.dp, 0.dp, expandFraction),
                            shape = sheetShape,
                            clip = false,
                            ambientColor = Color.Black.copy(alpha = 0.28f),
                            spotColor = Color.Black.copy(alpha = 0.28f)
                        )
                        .clip(sheetShape)
                        .background(canvasBackground)
                        .clickable(interactionSource = null, indication = null) {}
                        .then(if (!layout.isTablet) Modifier.nestedScroll(sheetNestedScroll) else Modifier)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(canvasBackground)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .then(
                                    if (visible && glassConfig.cardsAndToolbarsBlurEnabled) {
                                        Modifier.hazeSource(sheetHaze)
                                    } else {
                                        Modifier
                                    }
                                )
                                .then(
                                    if (captureSheetBackdrop) {
                                        Modifier.layerBackdrop(sheetBackdrop)
                                    } else {
                                        Modifier
                                    }
                                )
                                .background(canvasBackground)
                        ) {
                            content(topContentPadding, bottomContentPadding)
                        }

                        if (showTopBarBlur) {
                            val topBarFadeAlpha = if (layout.isTablet) {
                                1f
                            } else {
                                (0.55f + 0.45f * expandFraction).coerceIn(0f, 1f)
                            }
                            IosProgressiveStatusBarBlur(
                                hazeState = sheetHaze,
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .graphicsLayer {
                                        alpha = ((scrollReveal?.alpha ?: 1f) * topBarFadeAlpha).coerceIn(0f, 1f)
                                    },
                                extraHeightBelowStatusBar = if (!layout.isTablet && expandFraction > 0.35f) 76.dp else 56.dp,
                                blurRadius = 24.dp
                            )
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .fillMaxWidth()
                                    .height(dynamicStatusPad + 72.dp)
                                    .graphicsLayer {
                                        alpha = ((scrollReveal?.alpha ?: 1f) * topBarFadeAlpha).coerceIn(0f, 1f)
                                    }
                                    .background(
                                        Brush.verticalGradient(
                                            colorStops = arrayOf(
                                                0.00f to canvasBackground.copy(alpha = if (isDark) 0.72f else 0.78f),
                                                0.55f to canvasBackground.copy(alpha = if (isDark) 0.36f else 0.42f),
                                                1.00f to Color.Transparent
                                            )
                                        )
                                    )
                            )
                        }

                        Column(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxWidth()
                                .draggable(
                                    state = headerDragState,
                                    orientation = Orientation.Vertical,
                                    enabled = !layout.isTablet,
                                    onDragStopped = { velocity -> settleAfterDrag(velocity) }
                                )
                                .padding(top = dynamicStatusPad)
                        ) {
                            if (!layout.isTablet) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(14.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    val handleAlpha = (1f - expandFraction * 1.4f).coerceIn(0f, 1f)
                                    if (handleAlpha > 0.02f) {
                                        Box(
                                            modifier = Modifier
                                                .size(width = 36.dp, height = 5.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.24f * handleAlpha)
                                                )
                                        )
                                    }
                                }
                            } else {
                                Spacer(Modifier.height(10.dp))
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (leadingAction != null) {
                                    Box(
                                        modifier = Modifier.size(40.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        leadingAction(sheetBackdrop)
                                    }
                                } else {
                                    Spacer(Modifier.size(40.dp))
                                }

                                Text(
                                    text = title,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(horizontal = 6.dp)
                                )

                                Box(
                                    modifier = Modifier.size(40.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (trailingAction != null) {
                                        trailingAction(sheetBackdrop)
                                    } else {
                                        IosSheetGlassCircleButton(
                                            icon = Icons.Rounded.Close,
                                            contentDescription = stringResource(R.string.common_close),
                                            backdrop = sheetBackdrop,
                                            isActive = headerGlassActive,
                                            onClick = onDismiss
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (modalOverlay != null) {
                        modalOverlay(sheetBackdrop)
                    }
                }
            }
        }
    }
}

private val GroupedTopShape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
private val GroupedMiddleShape = RoundedCornerShape(0.dp)
private val GroupedBottomShape = RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp)
private val GroupedSingleShape = RoundedCornerShape(22.dp)

/**
 * Virtualized iOS 27 inset-grouped row container for [LazyColumn] items that renders
 * outer `22.dp` rounded corners on first/last items and indented hairline dividers
 * between rows without inflating all rows inside a single non-lazy card.
 */
@Composable
internal fun IosGroupedCardRow(
    index: Int,
    totalCount: Int,
    dividerStartPadding: Dp = 76.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val isDark = LocalAppColors.current.isDark
    val cardBg = if (isDark) Color(0xFF1C1C1E) else Color.White
    val borderColor = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.05f)
    val dividerColor = if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.10f)

    val isFirst = index == 0
    val isLast = index == totalCount - 1
    val shape: Shape = when {
        totalCount <= 1 -> GroupedSingleShape
        isFirst -> GroupedTopShape
        isLast -> GroupedBottomShape
        else -> GroupedMiddleShape
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(cardBg)
            .then(
                if (totalCount <= 1) {
                    Modifier.border(0.5.dp, borderColor, shape)
                } else {
                    Modifier.drawBehind {
                        val strokePx = 0.5.dp.toPx()
                        drawLine(
                            color = borderColor,
                            start = Offset(strokePx / 2f, 0f),
                            end = Offset(strokePx / 2f, size.height),
                            strokeWidth = strokePx
                        )
                        drawLine(
                            color = borderColor,
                            start = Offset(size.width - strokePx / 2f, 0f),
                            end = Offset(size.width - strokePx / 2f, size.height),
                            strokeWidth = strokePx
                        )
                        if (isFirst) {
                            drawLine(
                                color = borderColor,
                                start = Offset(0f, strokePx / 2f),
                                end = Offset(size.width, strokePx / 2f),
                                strokeWidth = strokePx
                            )
                        }
                        if (isLast) {
                            drawLine(
                                color = borderColor,
                                start = Offset(0f, size.height - strokePx / 2f),
                                end = Offset(size.width, size.height - strokePx / 2f),
                                strokeWidth = strokePx
                            )
                        }
                    }
                }
            )
    ) {
        content()
        if (!isLast) {
            HorizontalDivider(
                modifier = Modifier.padding(start = dividerStartPadding),
                thickness = 0.5.dp,
                color = dividerColor
            )
        }
    }
}

private tailrec fun Context.findSheetActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findSheetActivity()
    else -> null
}
