package com.ios27.appstore.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.DraggableState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ios27.appstore.R
import com.ios27.appstore.ui.theme.LocalAppColors
import com.ios27.appstore.ui.theme.LocalAppWindowLayout
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

private val IosNavSlideEasing = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)

/**
 * Opaque iOS-style push/pop navigation container for settings sheets.
 *
 * Every destination page is wrapped in an opaque [canvasBackground] surface with [clipToBounds],
 * and push/pop z-ordering guarantees the top page always slides cleanly over the underlying page
 * without transparent bleed-through.
 */
@Composable
fun <T : Any> IosOpaqueNavigationStack(
    currentRoute: T,
    routeDepth: (T) -> Int,
    canvasBackground: Color,
    modifier: Modifier = Modifier,
    pageContent: @Composable (route: T) -> Unit
) {
    AnimatedContent(
        targetState = currentRoute,
        modifier = modifier
            .fillMaxSize()
            .background(canvasBackground)
            .clipToBounds(),
        transitionSpec = {
            val targetDepth = routeDepth(targetState)
            val initialDepth = routeDepth(initialState)
            val isPush = targetDepth > initialDepth || (targetDepth == initialDepth && targetDepth > 0)
            if (isPush) {
                (slideInHorizontally(
                    animationSpec = tween(durationMillis = 300, easing = IosNavSlideEasing)
                ) { it } togetherWith slideOutHorizontally(
                    animationSpec = tween(durationMillis = 300, easing = IosNavSlideEasing)
                ) { -it / 4 }).apply {
                    targetContentZIndex = 1f
                }
            } else {
                (slideInHorizontally(
                    animationSpec = tween(durationMillis = 280, easing = IosNavSlideEasing)
                ) { -it / 4 } togetherWith slideOutHorizontally(
                    animationSpec = tween(durationMillis = 280, easing = IosNavSlideEasing)
                ) { it }).apply {
                    targetContentZIndex = 0f
                }
            }
        },
        label = "iosOpaqueSettingsNav"
    ) { route ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(canvasBackground)
                .clipToBounds()
        ) {
            pageContent(route)
        }
    }
}

/**
 * Self-contained page frame with its own local [rememberLayerBackdrop], [rememberHazeState],
 * progressive top status-bar blur, draggable grab handle, and floating Liquid Glass header bar
 * so the header, title, and page content slide together as one cohesive opaque surface.
 */
@Composable
fun IosSettingsPageFrame(
    title: String,
    canvasBackground: Color,
    expandFraction: Float,
    dynamicStatusPad: Dp,
    headerDragState: DraggableState,
    onHeaderDragStopped: (Float) -> Unit,
    isSheetVisible: Boolean,
    showBackButton: Boolean,
    onBackClick: () -> Unit,
    isScrolled: Boolean = false,
    scrollReveal: ProgressiveBlurRevealState? = null,
    captureBackdrop: Boolean = true,
    trailingAction: (@Composable (backdrop: Backdrop) -> Unit)? = null,
    content: @Composable (topContentPadding: Dp) -> Unit
) {
    val layout = LocalAppWindowLayout.current
    val glassConfig = LocalLiquidGlassConfig.current
    val isDark = LocalAppColors.current.isDark
    val sheetBackdrop = rememberLayerBackdrop()
    val sheetHaze = rememberHazeState()
    val topContentPadding = dynamicStatusPad + 64.dp
    val showTopBarBlur = isSheetVisible && (scrollReveal?.isVisible ?: isScrolled)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(canvasBackground)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (isSheetVisible && glassConfig.cardsAndToolbarsBlurEnabled) {
                        Modifier.hazeSource(sheetHaze)
                    } else {
                        Modifier
                    }
                )
                .then(
                    if (captureBackdrop && isSheetVisible && glassConfig.needsButtonsLiveBackdrop) {
                        Modifier.layerBackdrop(sheetBackdrop)
                    } else {
                        Modifier
                    }
                )
                .background(canvasBackground)
        ) {
            content(topContentPadding)
        }

        if (showTopBarBlur) {
            val topBarFadeAlpha = (0.55f + 0.45f * expandFraction).coerceIn(0f, 1f)
            IosProgressiveStatusBarBlur(
                hazeState = sheetHaze,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .graphicsLayer {
                        alpha = ((scrollReveal?.alpha ?: 1f) * topBarFadeAlpha).coerceIn(0f, 1f)
                    },
                extraHeightBelowStatusBar = if (expandFraction > 0.35f) 84.dp else 64.dp,
                blurRadius = 24.dp
            )
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(dynamicStatusPad + 84.dp)
                    .graphicsLayer {
                        alpha = ((scrollReveal?.alpha ?: 1f) * topBarFadeAlpha).coerceIn(0f, 1f)
                    }
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.00f to canvasBackground.copy(alpha = if (isDark) 0.82f else 0.88f),
                                0.55f to canvasBackground.copy(alpha = if (isDark) 0.44f else 0.48f),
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
                    onDragStopped = { velocity -> onHeaderDragStopped(velocity) }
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
                if (showBackButton) {
                    IosSheetGlassCircleButton(
                        icon = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                        contentDescription = stringResource(R.string.common_back),
                        backdrop = sheetBackdrop,
                        isActive = isSheetVisible,
                        onClick = onBackClick
                    )
                } else {
                    Spacer(Modifier.size(40.dp))
                }

                Text(
                    text = title,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = if (!showBackButton) 17.sp else 16.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 6.dp)
                )

                if (trailingAction != null) {
                    Box(
                        modifier = Modifier.defaultMinSize(minWidth = 40.dp, minHeight = 40.dp),
                        contentAlignment = Alignment.CenterEnd
                    ) {
                        trailingAction(sheetBackdrop)
                    }
                } else {
                    Spacer(Modifier.size(40.dp))
                }
            }
        }
    }
}

/**
 * Floating `40.dp` Liquid Glass circular icon button used in settings sheet top bars.
 */
@Composable
fun IosSheetGlassCircleButton(
    icon: ImageVector,
    contentDescription: String,
    backdrop: Backdrop,
    isActive: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    IosLiquidGlassCircleButton(
        icon = icon,
        contentDescription = contentDescription,
        onClick = onClick,
        modifier = modifier,
        backdrop = backdrop,
        isActive = isActive,
        size = 40.dp,
        iconSize = 20.dp,
        surfaceColor = null,
        refractionAmountDp = 24.dp,
        elevation = 8.dp
    )
}
