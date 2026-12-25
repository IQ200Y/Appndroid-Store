package com.ios27.appstore.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.ios27.appstore.data.settings.GlassSurfaceStyle
import com.ios27.appstore.ui.shaders.frostedGlass
import com.ios27.appstore.ui.theme.LocalAppColors
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.highlight.HighlightStyle
import com.kyant.backdrop.shadow.Shadow
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.tanh

/**
 * Universal iOS 27 interactive Liquid Glass circular icon button.
 *
 * Keeps a fixed layout footprint (`size` x `size`) so siblings never jitter while driving
 * 120Hz `graphicsLayer` droplet expansion (`1.14f`), luminous specular illumination,
 * nonlinear rubber-band finger tracking (`tanh`, capped at `10.dp`), directional liquid
 * squash/stretch along the pull axis, and an underdamped spring rebound on release.
 */
@Composable
fun IosLiquidGlassCircleButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    backdrop: Backdrop? = null,
    isActive: Boolean = true,
    size: Dp = 40.dp,
    iconSize: Dp = 20.dp,
    iconTint: Color = MaterialTheme.colorScheme.onSurface,
    surfaceColor: Color? = null,
    refractionAmountDp: Dp = 26.dp,
    elevation: Dp = 8.dp,
    hazeState: HazeState? = null,
) {
    val glassConfig = LocalLiquidGlassConfig.current
    val buttonsStyle = glassConfig.buttonsAndPillsStyle
    val dragEnabled = glassConfig.interactiveDragEnabled
    val isDark = LocalAppColors.current.isDark
    val density = LocalDensity.current
    val synced = resolveRoleSurfaceTuning(
        glassConfig = glassConfig,
        sectionStyle = buttonsStyle,
        role = GlassSurfaceRole.BUTTON_OR_PILL,
        isDark = isDark
    )
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val currentOnClick by rememberUpdatedState(onClick)

    // Crystal-clear Liquid Glass surface matching LiquidGlassNavigationBar droplet:
    // background text, cards, and artwork visibly show through, bend, and refract inside.
    val resolvedSurfaceColor = surfaceColor ?: if (isDark) {
        Color.White.copy(alpha = 0.08f)
    } else {
        Color.White.copy(alpha = 0.18f)
    }
    val frostedSurfaceColor = surfaceColor?.let {
        it.copy(alpha = maxOf(it.alpha, 0.34f))
    } ?: if (isDark) {
        Color(0xFF2C2C2E).copy(alpha = 0.56f)
    } else {
        Color.White.copy(alpha = 0.62f)
    }
    val solidSurfaceColor = surfaceColor?.let {
        it.copy(alpha = it.alpha.coerceIn(0.94f, 1f))
    } ?: if (isDark) {
        Color(0xFF2C2C2E)
    } else {
        Color.White
    }
    val solidBorderColor = if (isDark) {
        Color.White.copy(alpha = 0.16f)
    } else {
        Color.Black.copy(alpha = 0.10f)
    }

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

    val pressScaleAnim = remember { Animatable(1f) }
    val glowAnim = remember { Animatable(0f) }
    val offsetXAnim = remember { Animatable(0f) }
    val offsetYAnim = remember { Animatable(0f) }

    LaunchedEffect(dragEnabled) {
        if (!dragEnabled) {
            offsetXAnim.snapTo(0f)
            offsetYAnim.snapTo(0f)
        }
    }

    val maxDisplacementPx = with(density) { 10.dp.toPx() }
    val dragScalePx = with(density) { 28.dp.toPx() }
    val hitSlopPx = with(density) { 16.dp.toPx() }
    val maxClickDragPx = with(density) { 48.dp.toPx() }
    val sizePx = with(density) { size.toPx() }

    Box(
        modifier = modifier
            .size(size)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                this.contentDescription = contentDescription
                onClick(label = contentDescription) {
                    currentOnClick()
                    true
                }
            }
            .pointerInput(sizePx, maxDisplacementPx, dragEnabled) {
                var activeAnimJob: Job? = null
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    activeAnimJob?.cancel()
                    activeAnimJob = scope.launch {
                        launch {
                            pressScaleAnim.animateTo(
                                targetValue = if (dragEnabled) 1.15f else 0.94f,
                                animationSpec = spring(dampingRatio = 0.58f, stiffness = 540f)
                            )
                        }
                        launch {
                            glowAnim.animateTo(
                                targetValue = 1f,
                                animationSpec = spring(dampingRatio = 0.85f, stiffness = 620f)
                            )
                        }
                    }

                    var lastPos = down.position
                    var releasedCleanly = false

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
                            if (dragEnabled) {
                                val rawDx = lastPos.x - down.position.x
                                val rawDy = lastPos.y - down.position.y
                                val rawDist = hypot(rawDx, rawDy)

                                if (rawDist > 0.5f) {
                                    val displaced = maxDisplacementPx * tanh(rawDist / dragScalePx)
                                    val targetX = (rawDx / rawDist) * displaced
                                    val targetY = (rawDy / rawDist) * displaced
                                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                        offsetXAnim.snapTo(targetX)
                                        offsetYAnim.snapTo(targetY)
                                    }
                                } else if (offsetXAnim.value != 0f || offsetYAnim.value != 0f) {
                                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                        offsetXAnim.snapTo(0f)
                                        offsetYAnim.snapTo(0f)
                                    }
                                }
                            }
                        }
                    } finally {
                        activeAnimJob?.cancel()
                        activeAnimJob = scope.launch {
                            val releaseSpring = spring<Float>(
                                dampingRatio = 0.55f,
                                stiffness = 380f
                            )
                            launch { pressScaleAnim.animateTo(1f, releaseSpring) }
                            if (dragEnabled || offsetXAnim.value != 0f || offsetYAnim.value != 0f) {
                                launch { offsetXAnim.animateTo(0f, releaseSpring) }
                                launch { offsetYAnim.animateTo(0f, releaseSpring) }
                            }
                            launch {
                                glowAnim.animateTo(
                                    targetValue = 0f,
                                    animationSpec = spring(dampingRatio = 0.78f, stiffness = 420f)
                                )
                            }
                        }
                    }

                    if (releasedCleanly) {
                        val withinBounds = lastPos.x >= -hitSlopPx &&
                            lastPos.x <= sizePx + hitSlopPx &&
                            lastPos.y >= -hitSlopPx &&
                            lastPos.y <= sizePx + hitSlopPx
                        val dragDist = hypot(lastPos.x - down.position.x, lastPos.y - down.position.y)
                        val maxTapDistPx = if (dragEnabled) maxClickDragPx else viewConfiguration.touchSlop
                        if (withinBounds && dragDist <= maxTapDistPx) {
                            currentOnClick()
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        val useLiveBackdrop = backdrop != null && isActive && buttonsStyle != GlassSurfaceStyle.SOLID
        Box(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer {
                    val tx = offsetXAnim.value
                    val ty = offsetYAnim.value
                    val baseScale = pressScaleAnim.value
                    val dist = hypot(tx, ty)
                    val pullNorm = if (maxDisplacementPx > 0f) {
                        (dist / maxDisplacementPx).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    val (sx, sy) = if (dist > 0.25f && pullNorm > 0f) {
                        val ux = abs(tx) / dist
                        val uy = abs(ty) / dist
                        val axisBias = ux * ux - uy * uy
                        val stretch = pullNorm * 0.085f
                        (baseScale * (1f + stretch * axisBias)) to
                            (baseScale * (1f - stretch * axisBias))
                    } else {
                        baseScale to baseScale
                    }
                    translationX = tx
                    translationY = ty
                    scaleX = sx
                    scaleY = sy
                }
                .then(
                    if (!useLiveBackdrop && elevation > 0.dp) {
                        Modifier.shadow(
                            elevation = elevation,
                            shape = CircleShape,
                            clip = false,
                            ambientColor = Color.Black.copy(alpha = if (isDark) 0.30f else 0.13f),
                            spotColor = Color.Black.copy(alpha = if (isDark) 0.30f else 0.13f)
                        )
                    } else {
                        Modifier
                    }
                )
        ) {
            val innerModifier = Modifier
                .matchParentSize()
                .clip(CircleShape)

            when {
                buttonsStyle == GlassSurfaceStyle.SOLID -> {
                    Box(
                        modifier = innerModifier
                            .background(solidSurfaceColor)
                            .border(0.75.dp, solidBorderColor, CircleShape)
                    )
                }

                useLiveBackdrop && buttonsStyle == GlassSurfaceStyle.FROSTED -> {
                    val frostedModifier = Modifier
                        .matchParentSize()
                        .drawBackdrop(
                            backdrop = backdrop,
                            shape = { CircleShape },
                            effects = {
                                if (synced == null || synced.vibrancy) {
                                    vibrancy()
                                }
                                val blurPx = if (synced != null) {
                                    synced.blurRadiusDp.dp.toPx()
                                } else {
                                    12.dp.toPx()
                                }
                                if (blurPx > 0.5f) {
                                    blur(blurPx)
                                }
                            },
                            highlight = {
                                if (synced == null || synced.edgeHighlight) {
                                    Highlight(
                                        width = 0.85.dp,
                                        alpha = synced?.highlightAlpha ?: if (isDark) 0.58f else 0.78f,
                                        style = HighlightStyle.Default
                                    )
                                } else {
                                    null
                                }
                            },
                            shadow = {
                                if (elevation > 0.dp && (synced == null || synced.dropShadow)) {
                                    Shadow(
                                        radius = elevation,
                                        offset = DpOffset(0.dp, 3.dp),
                                        color = synced?.shadowColor ?: Color.Black.copy(
                                            alpha = if (isDark) 0.26f else 0.14f
                                        )
                                    )
                                } else {
                                    null
                                }
                            },
                            onDrawSurface = {
                                drawRect(synced?.surfaceColor ?: frostedSurfaceColor)
                                if (synced == null || synced.topSheen) {
                                    drawRect(topSheenBrush)
                                }
                            }
                        )
                    Box(
                        modifier = if (synced == null || synced.edgeHighlight) {
                            frostedModifier.border(0.75.dp, rimBrush, CircleShape)
                        } else {
                            frostedModifier
                        }
                    )
                }

                useLiveBackdrop -> {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .drawBackdrop(
                                backdrop = backdrop,
                                shape = { CircleShape },
                                effects = {
                                    if (synced == null || synced.vibrancy) {
                                        vibrancy()
                                    }
                                    val blurPx = if (synced != null) {
                                        synced.blurRadiusDp.dp.toPx()
                                    } else {
                                        1.5.dp.toPx()
                                    }
                                    if (blurPx > 0.5f) {
                                        blur(blurPx)
                                    }
                                    if (synced != null) {
                                        val (lensH, lensA) = synced.clampLensForSize(
                                            minDimensionPx = this.size.minDimension,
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
                                        lens(
                                            refractionHeight = 14.dp.toPx(),
                                            refractionAmount = refractionAmountDp.toPx(),
                                            depthEffect = true,
                                            chromaticAberration = true
                                        )
                                    }
                                },
                                highlight = {
                                    if (synced == null || synced.edgeHighlight) {
                                        Highlight(
                                            width = 0.85.dp,
                                            alpha = synced?.highlightAlpha ?: if (isDark) 0.85f else 0.95f,
                                            style = HighlightStyle.Default
                                        )
                                    } else {
                                        null
                                    }
                                },
                                shadow = {
                                    if (elevation > 0.dp && (synced == null || synced.dropShadow)) {
                                        Shadow(
                                            radius = elevation,
                                            offset = DpOffset(0.dp, 3.dp),
                                            color = synced?.shadowColor ?: Color.Black.copy(
                                                alpha = if (isDark) 0.26f else 0.14f
                                            )
                                        )
                                    } else {
                                        null
                                    }
                                },
                                onDrawSurface = {
                                    drawRect(synced?.surfaceColor ?: resolvedSurfaceColor)
                                    if (synced == null || synced.topSheen) {
                                        drawRect(topSheenBrush)
                                    }
                                }
                            )
                    )
                }

                isActive && surfaceColor == null -> {
                    Box(
                        modifier = innerModifier.frostedGlass(
                            cornerRadius = size / 2,
                            blurRadius = synced?.blurRadiusDp?.dp
                                ?: if (buttonsStyle == GlassSurfaceStyle.FROSTED) 12.dp else 8.dp,
                            hazeStateOverride = hazeState
                        )
                    )
                }

                else -> {
                    val fallbackMod = innerModifier.background(synced?.surfaceColor ?: resolvedSurfaceColor)
                    Box(
                        modifier = if (synced == null || synced.edgeHighlight) {
                            fallbackMod.border(0.75.dp, rimBrush, CircleShape)
                        } else {
                            fallbackMod
                        }
                    )
                }
            }

            // Read glowAnim ONLY in the draw phase so touch/release animations never
            // recompose the button or recreate backdrop/Haze blur modifiers.
            val glowSurfaceMaxAlpha = if (isDark) 0.14f else 0.22f
            val glowStrokeMaxAlpha = if (isDark) 0.45f else 0.55f
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .clip(CircleShape)
                    .drawWithContent {
                        drawContent()
                        val glow = glowAnim.value.coerceIn(0f, 1f)
                        if (glow > 0.005f) {
                            drawCircle(color = Color.White.copy(alpha = glowSurfaceMaxAlpha * glow))
                            val strokePx = 0.95.dp.toPx()
                            drawCircle(
                                color = Color.White.copy(alpha = glowStrokeMaxAlpha * glow),
                                radius = (this.size.minDimension - strokePx) * 0.5f,
                                style = Stroke(width = strokePx)
                            )
                        }
                    }
            )

            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(iconSize)
            )
        }
    }
}
