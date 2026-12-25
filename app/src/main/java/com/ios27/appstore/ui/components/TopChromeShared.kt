package com.ios27.appstore.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ios27.appstore.data.model.ImmutableList
import com.ios27.appstore.data.settings.CategoryLocalizer
import com.ios27.appstore.ui.theme.LocalAppColors
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazePerformanceMode
import dev.chrisbanes.haze.HazeProgressive
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur

@Immutable
data class TopCategoryPillItem(
    val label: String,
    val icon: ImageVector,
    val feedKey: String = ""
)

/**
 * Clean iOS-style category filter pill strip (`CircleShape`, `38.dp` height,
 * `14.dp` horizontal padding, translucent surface fill, hairline border, and
 * `17.dp` monochrome icons).
 */
@Composable
fun TopCategoryPillRow(
    categories: ImmutableList<TopCategoryPillItem>,
    selectedCategory: String? = null,
    onSelect: (TopCategoryPillItem) -> Unit,
    modifier: Modifier = Modifier,
    horizontalContentPadding: Dp = 20.dp
) {
    val colors = LocalAppColors.current
    val unselectedBg = if (colors.isDark) {
        Color.White.copy(alpha = 0.10f)
    } else {
        Color.Black.copy(alpha = 0.055f)
    }
    val unselectedBorder = if (colors.isDark) {
        Color.White.copy(alpha = 0.14f)
    } else {
        Color.Black.copy(alpha = 0.08f)
    }

    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = horizontalContentPadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(
            items = categories,
            key = { it.label },
            contentType = { "top-category-pill" }
        ) { item ->
            val isSelected = selectedCategory != null && item.label == selectedCategory
            val bg = if (isSelected) Color(0xFF007AFF) else unselectedBg
            val border = if (isSelected) Color.White.copy(alpha = 0.24f) else unselectedBorder
            val fg = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurface

            Row(
                modifier = Modifier
                    .height(38.dp)
                    .clip(CircleShape)
                    .background(bg)
                    .border(0.5.dp, border, CircleShape)
                    .pressScale(0.95f)
                    .clickable { onSelect(item) }
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = item.icon,
                    contentDescription = null,
                    tint = fg,
                    modifier = Modifier.size(17.dp)
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    text = CategoryLocalizer.localizedCategoryName(item.label),
                    color = fg,
                    fontSize = 14.sp,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

/**
 * Hardware-accelerated progressive status-bar blur powered by [dev.chrisbanes.haze]
 * [HazeProgressive.verticalGradient] (`startIntensity = 1f` to `endIntensity = 0f`,
 * `HazePerformanceMode.Quality`, `blurRadius = 20.dp`, `noiseFactor = 0f`, and
 * subtle adaptive surface tint `0.25f` Dark / `0.35f` Light).
 */
@Composable
fun IosProgressiveStatusBarBlur(
    hazeState: HazeState,
    modifier: Modifier = Modifier,
    extraHeightBelowStatusBar: Dp = 48.dp,
    blurRadius: Dp = 20.dp
) {
    val blurEnabled = LocalLiquidGlassConfig.current.cardsAndToolbarsBlurEnabled
    val colors = LocalAppColors.current
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bandHeight = statusTop + extraHeightBelowStatusBar
    val baseBg = if (colors.isDark) Color(0xFF000000) else Color(0xFFFFFFFF)
    if (!blurEnabled) {
        val scrimBrush = remember(baseBg, colors.isDark) {
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0.00f to baseBg.copy(alpha = if (colors.isDark) 0.90f else 0.92f),
                    0.55f to baseBg.copy(alpha = if (colors.isDark) 0.56f else 0.60f),
                    1.00f to Color.Transparent
                )
            )
        }
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(bandHeight)
                .background(scrimBrush)
        )
        return
    }
    val subtleTint = baseBg.copy(alpha = if (colors.isDark) 0.25f else 0.35f)
    val style = remember(subtleTint, blurRadius) {
        HazeBlurStyle {
            blurRadius(blurRadius)
            noiseFactor(0f)
            colorEffects(listOf(HazeColorEffect.tint(subtleTint)))
            progressive(
                HazeProgressive.verticalGradient(
                    easing = LinearEasing,
                    startY = 0f,
                    startIntensity = 1f,
                    endY = Float.POSITIVE_INFINITY,
                    endIntensity = 0f
                )
            )
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(bandHeight)
            .hazeBlur(
                input = HazeInput.Sources(hazeState),
                style = style,
                performanceMode = LocalLiquidGlassConfig.current.effectiveHazePerformanceMode
            )
    )
}

/**
 * Real-time GPU frosted glass surface for sticky rectangular top navigation bars,
 * powered by Haze non-progressive solid blur with clamped edges and an opaque
 * base canvas fill to prevent top-edge status-bar flicker while scrolling.
 */
@Composable
fun IosFrostedStickyBarBackground(
    hazeState: HazeState,
    tint: Color,
    blurRadius: Dp = 26.dp,
    modifier: Modifier = Modifier
) {
    val blurEnabled = LocalLiquidGlassConfig.current.cardsAndToolbarsBlurEnabled
    val colors = LocalAppColors.current
    val baseBg = if (colors.isDark) Color(0xFF000000) else Color(0xFFFFFFFF)
    if (!blurEnabled) {
        Box(modifier = modifier.background(baseBg.copy(alpha = 0.96f)))
        return
    }
    val style = remember(baseBg, tint, blurRadius) {
        HazeBlurStyle {
            blurRadius(blurRadius)
            noiseFactor(0f)
            backgroundColor(baseBg)
            colorEffects(listOf(HazeColorEffect.tint(tint)))
            blurredEdgeTreatment(BlurredEdgeTreatment.Rectangle)
        }
    }
    Box(
        modifier = modifier.hazeBlur(
            input = HazeInput.Sources(hazeState),
            style = style
        )
    )
}
