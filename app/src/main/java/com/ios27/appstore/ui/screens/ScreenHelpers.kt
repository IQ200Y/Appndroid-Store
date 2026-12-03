package com.ios27.appstore.ui.screens

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.ios27.appstore.data.settings.StoreCopyLocalizer
import com.ios27.appstore.ui.theme.AppTypography
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ios27.appstore.ui.components.IosLiquidGlassCircleButton
import com.ios27.appstore.ui.shaders.frostedGlass
import com.ios27.appstore.ui.theme.LocalAppColors
import com.kyant.backdrop.Backdrop
import dev.chrisbanes.haze.HazeState

/**
 * Private helpers shared by the screens in this package. Everything here lives
 * inside W6's owned subtree so no other worker's files are touched.
 */

/**
 * Tactile 0.96f scale-down press state. Implemented locally because W5's
 * pressScale helper is `internal` to the components package. The Initial
 * pointer pass observes without consuming, so the host `clickable` still
 * receives the click.
 */
@Composable
internal fun Modifier.pressScale(target: Float = 0.94f): Modifier {
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (pressed) target else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "screenPressScale"
    )
    return this
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    pressed = event.changes.any { it.pressed }
                }
            }
        }
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
}

/** Small floating glass circular icon button (back / share / close). */
@Composable
internal fun GlassIconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
    backdrop: Backdrop? = null
) {
    IosLiquidGlassCircleButton(
        icon = icon,
        contentDescription = description,
        onClick = onClick,
        modifier = modifier,
        backdrop = backdrop,
        isActive = true,
        size = 44.dp,
        iconSize = 20.dp,
        surfaceColor = null,
        refractionAmountDp = 24.dp,
        elevation = if (backdrop != null) 8.dp else 0.dp,
        hazeState = hazeState
    )
}

@Composable
internal fun LoadingState(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(200.dp),
        contentAlignment = Alignment.Center
    ) {
        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
internal fun EmptyState(message: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(180.dp)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

/**
 * Human friendly relative time (e.g. "3 days ago") derived from an epoch
 * millisecond timestamp. Defensive against missing / future timestamps.
 */
@Composable
internal fun relativeTime(timestampMillis: Long): String =
    StoreCopyLocalizer.formatRelativeTime(timestampMillis, LocalContext.current)

/* -------------------------------------------------------------------------- */
/* Collapsible large-title header + sticky Tier 2 glass header                 */
/* -------------------------------------------------------------------------- */

/**
 * Haze-backed status-bar + sticky-header surface.
 *
 * The glass is applied BEFORE statusBarsPadding so the 24.dp live backdrop blur
 * covers the system-bar area too: scrolling artwork blurs behind the clock and
 * battery icons instead of colliding with the title. A 0.5.dp hairline divider
 * closes the bottom edge.
 */
@Composable
internal fun Modifier.hazeTopBarSurface(hazeState: HazeState? = null): Modifier {
    val colors = LocalAppColors.current
    val tint = if (colors.isDark) Color(0xFF1C1C1E).copy(alpha = 0.72f)
               else Color.White.copy(alpha = 0.72f)
    val hairline = if (colors.isDark) Color.White.copy(alpha = 0.12f)
                   else Color.Black.copy(alpha = 0.08f)
    return this
        .frostedGlass(
            cornerRadius = 0.dp,
            tint = tint,
            blurRadius = 24.dp,
            rimIntensity = 0f,
            hazeStateOverride = hazeState
        )
        .drawBehind {
            drawLine(
                color = hairline,
                start = androidx.compose.ui.geometry.Offset(0f, size.height),
                end = androidx.compose.ui.geometry.Offset(size.width, size.height),
                strokeWidth = 0.5.dp.toPx()
            )
        }
        .statusBarsPadding()
}

/**
 * The 34.sp large title that lives inside the scroll content. As the user
 * scrolls it shrinks and fades, handing off to [GlassStickyHeader] pinned at the
 * top. The status-bar inset is applied here so the title never sits under the
 * system icons while the scroller itself still flows behind them.
 */
@Composable
internal fun CollapsibleTitleHeader(
    title: String,
    dateLabel: String?,
    scrollState: ScrollState,
    onOpenAccount: () -> Unit,
    modifier: Modifier = Modifier
) {
    CollapsibleTitleHeaderContent(
        title = title,
        dateLabel = dateLabel,
        progressProvider = { (scrollState.value / 130f).coerceIn(0f, 1f) },
        onOpenAccount = onOpenAccount,
        modifier = modifier
    )
}

@Composable
private fun CollapsibleTitleHeaderContent(
    title: String,
    dateLabel: String?,
    progressProvider: () -> Float,
    @Suppress("UNUSED_PARAMETER") onOpenAccount: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(top = 8.dp)
            .graphicsLayer {
                val p = progressProvider()
                alpha = 1f - p
                translationY = -p * 14f
            },
        verticalAlignment = Alignment.Top
    ) {
        Column(modifier = Modifier.weight(1f)) {
            if (!dateLabel.isNullOrBlank()) {
                Text(
                    text = dateLabel,
                    style = AppTypography.sectionHeader,
                    color = MaterialTheme.colorScheme.primary,
                    letterSpacing = (0.08).em
                )
                Spacer(Modifier.height(4.dp))
            }
            Text(
                text = title,
                style = AppTypography.largeTitle.copy(
                    fontSize = 34.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = if (LocalLayoutDirection.current == LayoutDirection.Rtl) {
                        0.sp
                    } else {
                        (-0.5).sp
                    }
                ),
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** Progress-based overload for LazyList-backed screens. */
@Composable
internal fun CollapsibleTitleHeader(
    title: String,
    dateLabel: String?,
    collapseProgress: Float,
    onOpenAccount: () -> Unit,
    modifier: Modifier = Modifier
) {
    CollapsibleTitleHeaderContent(title, dateLabel, { collapseProgress }, onOpenAccount, modifier)
}

/** Deferred progress-provider overload avoiding per-pixel scroll recompositions. */
@Composable
internal fun CollapsibleTitleHeader(
    title: String,
    dateLabel: String?,
    collapseProgress: () -> Float,
    onOpenAccount: () -> Unit,
    modifier: Modifier = Modifier
) {
    CollapsibleTitleHeaderContent(title, dateLabel, collapseProgress, onOpenAccount, modifier)
}

/** Progress-based overload for LazyList-backed screens. */
@Composable
internal fun GlassStickyHeader(
    title: String,
    progress: Float,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null
) {
    GlassStickyHeaderContent(title = title, progressProvider = { progress }, modifier = modifier, hazeState = hazeState)
}

/** Deferred progress-provider overload avoiding per-pixel scroll recompositions. */
@Composable
internal fun GlassStickyHeader(
    title: String,
    progress: () -> Float,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null
) {
    GlassStickyHeaderContent(title = title, progressProvider = progress, modifier = modifier, hazeState = hazeState)
}

/**
 * Pinned translucent header. Fades in once the large title has collapsed, with
 * a Tier 2 frosted backdrop and a hairline bottom divider.
 */
@Composable
internal fun GlassStickyHeader(
    title: String,
    scrollState: ScrollState,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null
) {
    GlassStickyHeaderContent(
        title = title,
        progressProvider = { ((scrollState.value - 70f) / 60f).coerceIn(0f, 1f) },
        modifier = modifier,
        hazeState = hazeState
    )
}

@Composable
internal fun GlassStickyHeaderContent(
    title: String,
    progress: Float,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null
) = GlassStickyHeaderContent(
    title = title,
    progressProvider = { progress },
    modifier = modifier,
    hazeState = hazeState
)

@Composable
private fun GlassStickyHeaderContent(
    title: String,
    progressProvider: () -> Float,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = progressProvider() }
            .hazeTopBarSurface(hazeState)
            .height(52.dp)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = AppTypography.title3,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1
        )
    }
}
