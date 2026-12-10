package com.ios27.appstore.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.SportsBasketball
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import com.ios27.appstore.data.model.ImmutableList
import com.ios27.appstore.data.model.toImmutableList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ios27.appstore.R
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.formatArcadeRowSubtitle
import com.ios27.appstore.data.model.formatGameGenreLabel
import com.ios27.appstore.data.model.samePlayAsset
import com.ios27.appstore.data.model.upgradePlayImageUrl
import com.ios27.appstore.data.settings.CategoryLocalizer
import com.ios27.appstore.data.settings.StoreCopyLocalizer
import com.ios27.appstore.ui.shaders.LocalHazeState
import com.ios27.appstore.ui.shaders.frostedGlass
import com.ios27.appstore.ui.theme.IosFontFamily
import com.ios27.appstore.ui.theme.AppTypography
import com.ios27.appstore.ui.theme.AppFormFactor
import com.ios27.appstore.ui.theme.LocalAppColors
import com.ios27.appstore.ui.theme.LocalAppWindowLayout
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import com.ios27.appstore.ui.theme.computeTabletShelfColumnWidth
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import java.util.Locale

/* -------------------------------------------------------------------------- *
 * Live Data UI Models & Category Specs
 * -------------------------------------------------------------------------- */

@Immutable
data class ArcadeCategoryOption(
    val label: String,
    val icon: ImageVector
)

val ARCADE_FILTER_CATEGORIES: ImmutableList<ArcadeCategoryOption> = listOf(
    ArcadeCategoryOption("All Games", Icons.Rounded.SportsEsports),
    ArcadeCategoryOption("Action", Icons.Rounded.Bolt),
    ArcadeCategoryOption("Adventure", Icons.Rounded.Explore),
    ArcadeCategoryOption("Puzzle", Icons.Rounded.Extension),
    ArcadeCategoryOption("Strategy", Icons.Rounded.Psychology),
    ArcadeCategoryOption("Racing", Icons.Rounded.DirectionsCar),
    ArcadeCategoryOption("Sports", Icons.Rounded.SportsBasketball),
    ArcadeCategoryOption("Card", Icons.Rounded.Style),
    ArcadeCategoryOption("Family", Icons.Rounded.Groups),
    ArcadeCategoryOption("Casual", Icons.Rounded.AutoAwesome),
    ArcadeCategoryOption("Word", Icons.Rounded.AutoStories)
).toImmutableList()

@Immutable
data class ArcadeCollectionCardModel(
    val title: String,
    val subtitle: String,
    val feedKey: String,
    val leadApp: AppInfo?,
    val artworkUrl: String?,
    val fallbackColors: List<Color>
)

@Immutable
data class ArcadeTileCategory(
    val title: String,
    val colors: List<Color>,
    val rotationDeg: Float = 0f
)

val ARCADE_CATEGORY_TILES_SPEC: ImmutableList<ImmutableList<ArcadeTileCategory>> = listOf(
    listOf(
        ArcadeTileCategory("Action", listOf(Color(0xFFFF8250), Color(0xFFFF4D38), Color(0xFFE02424)), -4f),
        ArcadeTileCategory("Strategy", listOf(Color(0xFF4ADE80), Color(0xFF22C55E), Color(0xFF15803D)), 4f),
        ArcadeTileCategory("Card", listOf(Color(0xFFFF7A9E), Color(0xFFFB4B74), Color(0xFFD62458)), -5f),
        ArcadeTileCategory("Puzzle", listOf(Color(0xFF56CCF2), Color(0xFF2F9CF4), Color(0xFF0B6BD6)), 5f)
    ).toImmutableList(),
    listOf(
        ArcadeTileCategory("Sports", listOf(Color(0xFFFFC145), Color(0xFFF58216), Color(0xFFD9480F)), -4f),
        ArcadeTileCategory("Casual", listOf(Color(0xFFC084FC), Color(0xFF9333EA), Color(0xFF6D28D9)), 5f),
        ArcadeTileCategory("Adventure", listOf(Color(0xFF2DD4BF), Color(0xFF0D9488), Color(0xFF0F6466)), -5f),
        ArcadeTileCategory("Family", listOf(Color(0xFFF472B6), Color(0xFFEC4899), Color(0xFFBE185D)), 4f)
    ).toImmutableList()
).toImmutableList()

@Immutable
data class ArcadeFeaturedGameModel(
    val app: AppInfo,
    val artworkUrl: String,
    val subtitle: String
)

@Immutable
data class ArcadePopularShowcaseModel(
    val headline: String,
    val app: AppInfo,
    val mediaUrls: List<String>
)

private val SPOTLIGHT_CARD_SHAPE = RoundedCornerShape(22.dp)
private val SPOTLIGHT_DOCK_SHAPE = RoundedCornerShape(18.dp)
private val COLLECTION_CARD_SHAPE = RoundedCornerShape(18.dp)
private val CATEGORY_PILL_SHAPE = RoundedCornerShape(12.dp)
private val CATEGORY_TILE_SHAPE = RoundedCornerShape(18.dp)
private val FEATURED_CARD_SHAPE = RoundedCornerShape(22.dp)
private val FEATURED_CATEGORY_PILL_SHAPE = RoundedCornerShape(8.dp)
private val FEATURED_BADGE_SHAPE = RoundedCornerShape(6.dp)
private val POPULAR_CARD_SHAPE = RoundedCornerShape(20.dp)
private val GAME_OF_THE_DAY_SHAPE = RoundedCornerShape(22.dp)
private val HERO_LOCKUP_SCRIM_BRUSH = Brush.verticalGradient(
    colorStops = arrayOf(
        0.0f to Color.Transparent,
        0.38f to Color(0xCC04050A),
        0.78f to Color(0xF5000000),
        1.0f to Color(0xFF000000)
    )
)
private val SPOTLIGHT_TOP_SCRIM_BRUSH = Brush.verticalGradient(
    listOf(Color.Black.copy(alpha = 0.56f), Color.Transparent)
)
private val SPOTLIGHT_DOCK_SCRIM_BRUSH = Brush.verticalGradient(
    listOf(
        Color.Black.copy(alpha = 0.28f),
        Color.Black.copy(alpha = 0.54f)
    )
)
private val CATEGORY_TILE_BORDER_BRUSH = Brush.verticalGradient(
    listOf(Color.White.copy(alpha = 0.32f), Color.White.copy(alpha = 0.04f))
)
private val CATEGORY_TILE_SHEEN_BRUSH = Brush.verticalGradient(
    listOf(
        Color.White.copy(alpha = 0.18f),
        Color.Transparent,
        Color.Black.copy(alpha = 0.18f)
    )
)
private val GAME_OF_THE_DAY_BORDER_BRUSH = Brush.verticalGradient(
    listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.04f))
)

/* -------------------------------------------------------------------------- *
 * Brand Lockup & Navigation Top Chrome
 * -------------------------------------------------------------------------- */

@Composable
fun ArcadeLockupBadge(
    tint: Color = Color.White,
    iconSize: Dp = 18.dp,
    fontSizeSp: Float = 18f,
    modifier: Modifier = Modifier
) {
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        ArcadeGlyph(modifier = Modifier.size(iconSize), tint = tint)
        Text(
            text = stringResource(R.string.tab_arcade),
            color = tint,
            fontSize = fontSizeSp.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = if (isRtl) 0.sp else (-0.3).sp,
            maxLines = 1
        )
    }
}

/**
 * Edge-to-edge 430.dp theatrical panoramic hero header starting behind the status
 * bar (`statusBarsPadding() + 12.dp` on the floating "Arcade" title so it never
 * collides with system status icons).
 */
@Composable
fun ArcadeHeroHeader(
    heroBanners: List<ArcadeHeroBanner>,
    headerAlpha: () -> Float = { 1f },
    onExploreClick: () -> Unit,
    @Suppress("UNUSED_PARAMETER") onOpenAccount: () -> Unit,
    modifier: Modifier = Modifier
) {
    val layout = LocalAppWindowLayout.current
    val heroHeight = when (layout.formFactor) {
        AppFormFactor.PHONE -> 448.dp
        AppFormFactor.TABLET_PORTRAIT -> 430.dp
        AppFormFactor.TABLET_LANDSCAPE -> 460.dp
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(heroHeight)
            .background(Color(0xFF07080D))
    ) {
        ArcadePanoramicHeroStage(heroBanners = heroBanners)

        // Floating large title on Phone only; Tablet uses persistent TabletTopNavigationBar
        if (!layout.isTablet) {
            val dockState = LocalActiveDownloadsDockState.current
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(
                        top = if (layout.useTopFloatingNavBar) {
                            layout.activeTopNavBarClearance + 4.dp
                        } else {
                            12.dp
                        }
                    )
                    .graphicsLayer { alpha = headerAlpha() }
                    .align(Alignment.TopCenter),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.tab_arcade),
                    style = AppTypography.largeTitle.copy(
                        fontSize = 34.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = if (LocalLayoutDirection.current == LayoutDirection.Rtl) {
                            0.sp
                        } else {
                            (-0.5).sp
                        }
                    ),
                    color = Color.White,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(34.dp)
                        .padding(start = 12.dp)
                        .onGloballyPositioned { coords ->
                            dockState?.updateDockSlot(3, coords.boundsInRoot(), compact = false)
                        }
                )
            }
        }

        // Bottom vertical vignette lockup + honest headline + #007AFF pill CTA
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(HERO_LOCKUP_SCRIM_BRUSH)
                .padding(horizontal = 24.dp, vertical = if (layout.isTablet) 26.dp else 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = if (layout.isTablet) Modifier.widthIn(max = 560.dp) else Modifier,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                ArcadeLockupBadge(tint = Color.White, iconSize = 18.dp, fontSizeSp = 17f)
                Spacer(Modifier.height(7.dp))
                Text(
                    text = stringResource(R.string.arcade_hero_headline),
                    color = Color.White,
                    fontSize = 22.sp,
                    lineHeight = 27.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = if (LocalLayoutDirection.current == LayoutDirection.Rtl) 0.sp else (-0.3).sp,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(14.dp))
                Box(
                    modifier = Modifier
                        .width(240.dp)
                        .height(46.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF007AFF))
                        .pressScale(0.95f)
                        .clickable(onClick = onExploreClick),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.arcade_explore_top_games),
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.arcade_hero_subtitle),
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Compact header shown when a specific category pill (`!= "All Games"`) is active,
 * collapsing the full 430.dp Hero so filtered games surface immediately at the top.
 */
@Composable
fun ArcadeCompactCategoryHeader(
    category: String,
    @Suppress("UNUSED_PARAMETER") onOpenAccount: () -> Unit,
    modifier: Modifier = Modifier
) {
    val layout = LocalAppWindowLayout.current
    val hPad = if (layout.isTablet) layout.horizontalPadding else 20.dp
    Row(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(
                top = if (layout.useTopFloatingNavBar) layout.activeTopNavBarClearance else 12.dp,
                bottom = 4.dp
            )
            .padding(horizontal = hPad),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.tab_arcade).uppercase(Locale.US),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.9.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Text(
                text = stringResource(
                    R.string.shelf_cat_games_fmt,
                    CategoryLocalizer.localizedCategoryName(category)
                ),
                style = AppTypography.largeTitle.copy(
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = if (LocalLayoutDirection.current == LayoutDirection.Rtl) 0.sp else (-0.5).sp
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Sticky Haze-frosted collapsed top bar that crossfades in once scrolled
 * past the hero (> 280.dp), displaying the compact Arcade lockup + trailing
 * `#007AFF` `"Top Charts"` pill button.
 */
@Composable
fun ArcadeStickyTopBar(
    visible: Boolean,
    hazeState: HazeState,
    onTopChartsClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val animAlpha = animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = spring(stiffness = 420f),
        label = "arcadeStickyTopBarAlpha"
    )
    val shouldShow by remember { derivedStateOf { animAlpha.value > 0.02f } }
    if (!shouldShow) return

    val colors = LocalAppColors.current
    val tint = if (colors.isDark) Color(0xFF1C1C1E).copy(alpha = 0.82f)
    else Color.White.copy(alpha = 0.86f)
    val hairline = if (colors.isDark) Color.White.copy(alpha = 0.12f)
    else Color.Black.copy(alpha = 0.10f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = animAlpha.value }
    ) {
        IosFrostedStickyBarBackground(
            hazeState = hazeState,
            tint = tint,
            blurRadius = 26.dp,
            modifier = Modifier.matchParentSize()
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    drawLine(
                        color = hairline,
                        start = Offset(0f, size.height),
                        end = Offset(size.width, size.height),
                        strokeWidth = 0.5.dp.toPx()
                    )
                }
                .statusBarsPadding()
                .height(52.dp)
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ArcadeLockupBadge(
                tint = MaterialTheme.colorScheme.onSurface,
                iconSize = 18.dp,
                fontSizeSp = 18f
            )
            Spacer(Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .height(30.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF007AFF))
                    .pressScale(0.95f)
                    .clickable(onClick = onTopChartsClick)
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.arcade_top_charts),
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
        }
    }
}

/* -------------------------------------------------------------------------- *
 * Category Filter Pills, Section Headers & Inset Hairline Dividers
 * -------------------------------------------------------------------------- */

@Composable
fun ArcadeCategoryPillBar(
    categories: List<ArcadeCategoryOption>,
    selectedCategory: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val layout = LocalAppWindowLayout.current
    val hPad = if (layout.isTablet) layout.horizontalPadding else 16.dp
    val colors = LocalAppColors.current
    val inactiveBg = if (colors.isDark) Color(0xFF1C1C1E) else Color(0xFFF2F2F7)

    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = hPad),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(
            items = categories,
            key = { it.label },
            contentType = { "category-pill" }
        ) { option ->
            val isSelected = option.label == selectedCategory
            val bg = if (isSelected) Color(0xFF007AFF) else inactiveBg
            val contentColor = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurface

            Row(
                modifier = Modifier
                    .height(36.dp)
                    .clip(CATEGORY_PILL_SHAPE)
                    .background(bg)
                    .pressScale(0.95f)
                    .clickable { onSelect(option.label) }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = option.icon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = CategoryLocalizer.localizedCategoryName(option.label),
                    color = contentColor,
                    fontSize = 14.sp,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
fun ArcadeSectionHeader(
    title: String,
    subtitle: String? = null,
    showChevron: Boolean = false,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val layout = LocalAppWindowLayout.current
    val hPad = if (layout.isTablet) layout.horizontalPadding else 20.dp
    val isRtlOrArabic = LocalLayoutDirection.current == LayoutDirection.Rtl
    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
            )
            .padding(horizontal = hPad, vertical = 4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = title,
                style = AppTypography.title2.copy(
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = if (isRtlOrArabic) 0.sp else (-0.4).sp
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (showChevron) {
                Spacer(Modifier.width(2.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = stringResource(R.string.common_see_all_item, title),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
        if (!subtitle.isNullOrBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = AppTypography.subheadline.copy(fontSize = 14.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun ArcadeSectionDivider(modifier: Modifier = Modifier) {
    val layout = LocalAppWindowLayout.current
    val hPad = if (layout.isTablet) layout.horizontalPadding else 20.dp
    val isDark = LocalAppColors.current.isDark
    val lineColor = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.08f)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = hPad)
            .height(0.5.dp)
            .background(lineColor)
    )
}

/* -------------------------------------------------------------------------- *
 * 3-Row Snapping Horizontal Shelves (0.89f column peek, 62.dp borderless icons)
 * -------------------------------------------------------------------------- */

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ArcadeShelfPagerGrid(
    apps: List<AppInfo>,
    ranked: Boolean = false,
    showEyebrow: Boolean = false,
    resetKey: Any? = null,
    onAppClick: (AppInfo) -> Unit,
    modifier: Modifier = Modifier
) {
    if (apps.isEmpty()) return
    val layout = LocalAppWindowLayout.current
    val columns = remember(apps) { apps.take(15).chunked(3) }
    val pageKeys = remember(columns) {
        columns.mapIndexed { pageIndex, col ->
            col.joinToString("|") { it.packageName }.ifEmpty { "page-$pageIndex" }
        }
    }
    val firstPkg = remember(columns) { columns.firstOrNull()?.firstOrNull()?.packageName }

    key(resetKey) {
        BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
            if (layout.isTablet) {
                val spacing = 18.dp
                val colWidth = computeTabletShelfColumnWidth(
                    availableWidth = maxWidth,
                    horizontalPadding = layout.horizontalPadding,
                    spacing = spacing,
                    visibleColumns = layout.appListVisibleColumns,
                    totalColumns = columns.size
                )
                val rowState = rememberLazyListState()
                LaunchedEffect(resetKey, firstPkg) {
                    if (rowState.firstVisibleItemIndex != 0) rowState.scrollToItem(0)
                }
                LazyRow(
                    state = rowState,
                    flingBehavior = rememberSnapFlingBehavior(lazyListState = rowState),
                    contentPadding = PaddingValues(horizontal = layout.horizontalPadding),
                    horizontalArrangement = Arrangement.spacedBy(spacing),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    itemsIndexed(
                        items = columns,
                        key = { pageIndex, _ -> pageKeys[pageIndex] },
                        contentType = { _, _ -> "arcade-tablet-shelf-col" }
                    ) { pageIndex, columnApps ->
                        Column(modifier = Modifier.width(colWidth)) {
                            columnApps.forEachIndexed { rowIndex, app ->
                                ArcadeShelfRow(
                                    app = app,
                                    rank = if (ranked) pageIndex * 3 + rowIndex + 1 else null,
                                    showEyebrow = showEyebrow,
                                    showDivider = rowIndex < columnApps.lastIndex,
                                    onClick = { onAppClick(app) }
                                )
                            }
                        }
                    }
                }
            } else {
                val pagerState = rememberPagerState(pageCount = { columns.size })
                LaunchedEffect(resetKey, firstPkg) {
                    if (pagerState.currentPage != 0) pagerState.scrollToPage(0)
                }
                val pageWidth = maxWidth * 0.89f
                HorizontalPager(
                    state = pagerState,
                    pageSize = PageSize.Fixed(pageWidth),
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    pageSpacing = 12.dp,
                    key = { pageIndex -> pageKeys[pageIndex] },
                    modifier = Modifier.fillMaxWidth()
                ) { pageIndex ->
                    val columnApps = columns[pageIndex]
                    Column(modifier = Modifier.fillMaxWidth()) {
                        columnApps.forEachIndexed { rowIndex, app ->
                            ArcadeShelfRow(
                                app = app,
                                rank = if (ranked) pageIndex * 3 + rowIndex + 1 else null,
                                showEyebrow = showEyebrow,
                                showDivider = rowIndex < columnApps.lastIndex,
                                onClick = { onAppClick(app) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ArcadeShelfRow(
    app: AppInfo,
    rank: Int?,
    showEyebrow: Boolean,
    showDivider: Boolean,
    onClick: () -> Unit
) {
    val iconSize = if (LocalAppWindowLayout.current.isTablet) 56.dp else 62.dp
    val isDark = LocalAppColors.current.isDark
    val dividerColor = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.08f)
    val cleanCat = remember(app.category) {
        app.category.removePrefix("GAME_").removePrefix("game_").trim()
    }
    val localizedCat = if (cleanCat.isBlank()) {
        stringResource(R.string.common_games)
    } else {
        CategoryLocalizer.localizedCategoryName(displayCategory(cleanCat))
    }
    val eyebrowText = remember(localizedCat) { localizedCat.uppercase(Locale.getDefault()) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .appContextClickable(app = app, onClick = onClick)
            .padding(vertical = 8.dp)
            .drawBehind {
                if (showDivider) {
                    val startX = (iconSize + 12.dp).toPx()
                    drawLine(
                        color = dividerColor,
                        start = Offset(startX, size.height + 8.dp.toPx()),
                        end = Offset(size.width, size.height + 8.dp.toPx()),
                        strokeWidth = 0.5.dp.toPx()
                    )
                }
            },
        verticalAlignment = Alignment.CenterVertically
    ) {
        ArcadeGameIcon(
            url = app.iconUrl,
            name = app.name,
            size = iconSize
        )
        Spacer(Modifier.width(12.dp))

        if (rank != null) {
            Text(
                text = rank.toString(),
                style = AppTypography.headline.copy(
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum"
                ),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.widthIn(min = 24.dp),
                maxLines = 1
            )
            Spacer(Modifier.width(6.dp))
        }

        Column(modifier = Modifier.weight(1f)) {
            if (showEyebrow) {
                Text(
                    text = eyebrowText,
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.7.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
            Text(
                text = app.name,
                style = AppTypography.subheadline.copy(
                    fontSize = 16.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = if (showEyebrow) 1 else 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = localizedHonestGameSubtitle(app),
                style = AppTypography.footnote.copy(fontSize = 13.sp, lineHeight = 17.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val hasPendingUpdate = rememberAppHasPendingUpdate(app)
            val originWarning = rememberAppOriginWarning(
                packageName = app.packageName,
                isUpdateAvailable = hasPendingUpdate
            )
            AppOriginWarningText(
                warning = originWarning,
                maxLines = 2,
                fontSize = 11.sp,
                lineHeight = 14.sp,
                modifier = Modifier.padding(top = 2.dp)
            )
        }

        Spacer(Modifier.width(10.dp))
        GetButton(app = app, compact = true)
    }
}

/**
 * Returns strictly honest, ultra-clean 1-line metadata (`Genre • ★ 4.7` or
 * concise <=28-char tagline) — never truncated multi-line marketing copy.
 */
internal fun cleanHonestGameSubtitle(app: AppInfo): String = formatArcadeRowSubtitle(app)

@Composable
internal fun localizedHonestGameSubtitle(app: AppInfo): String {
    val raw = remember(app) { formatArcadeRowSubtitle(app) }
    val genre = remember(app.category) { formatGameGenreLabel(app.category) }
    return StoreCopyLocalizer.localizedRowSubtitle(raw = raw, fallbackCategory = genre)
}

/* -------------------------------------------------------------------------- *
 * Section 6: Full-Bleed "Game Spotlight" Editorial Feature Card (310.dp)
 * -------------------------------------------------------------------------- */

@Composable
fun ArcadeGameSpotlightCard(
    app: AppInfo,
    artworkUrl: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cardHaze = rememberHazeState()
    val spotlightWidthDp = (LocalConfiguration.current.screenWidthDp - 32).coerceAtLeast(240).dp
    val cleanArtUrl = remember(artworkUrl, app.iconUrl) {
        artworkUrl?.takeIf { it.isNotBlank() && !samePlayAsset(it, app.iconUrl) }
    }
    val description = remember(app) {
        val raw = app.summary.ifBlank {
            app.description.lineSequence().firstOrNull { it.isNotBlank() }?.take(100)
                ?: cleanHonestGameSubtitle(app)
        }
        raw.trim()
    }

    val isTabActive = LocalTabActive.current
    val isDark = LocalAppColors.current.isDark
    val blurEnabled = LocalLiquidGlassConfig.current.cardsAndToolbarsBlurEnabled
    val layout = LocalAppWindowLayout.current
    val hPad = if (layout.isTablet) layout.horizontalPadding else 16.dp
    val cardHeight = if (layout.isTablet) 280.dp else 246.dp
    CompositionLocalProvider(LocalHazeState provides cardHaze) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = hPad)
                .height(cardHeight)
                .pressScale(0.98f)
                .iosCardShadow(
                    cornerRadius = 22.dp,
                    isDark = isDark,
                    blurRadius = 22.dp,
                    offsetY = 9.dp,
                    spread = 0.dp,
                    alpha = 0.16f
                )
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(SPOTLIGHT_CARD_SHAPE)
                    .appContextClickable(app = app, onClick = onClick)
            ) {
            ArcadeRealArtworkBackdrop(
                artworkUrl = cleanArtUrl,
                iconUrl = app.iconUrl,
                fallbackGradient = listOf(Color(0xFF15243A), Color(0xFF0A0F1A)),
                targetWidth = spotlightWidthDp,
                targetHeight = cardHeight,
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (isTabActive && blurEnabled) Modifier.hazeSource(cardHaze) else Modifier)
            )

            // Subtle top dark gradient scrim behind "Game Spotlight" (never obscures focal faces)
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(78.dp)
                    .align(Alignment.TopCenter)
                    .background(SPOTLIGHT_TOP_SCRIM_BRUSH)
            )

            Text(
                text = stringResource(R.string.arcade_game_spotlight),
                fontSize = 23.sp,
                lineHeight = 27.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = if (LocalLayoutDirection.current == LayoutDirection.Rtl) 0.sp else (-0.4).sp,
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(horizontal = 18.dp, vertical = 16.dp)
            )

            // Compact frosted bottom glass bar (76.dp tall — keeps ~75% of the artwork open!)
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(10.dp)
                    .height(76.dp)
                    .clip(SPOTLIGHT_DOCK_SHAPE)
                    .then(
                        if (isTabActive) {
                            Modifier.frostedGlass(
                                cornerRadius = 18.dp,
                                tint = Color(0xFF0B0F18).copy(alpha = 0.58f),
                                blurRadius = 18.dp,
                                rimIntensity = 0f,
                                hazeStateOverride = cardHaze
                            )
                        } else {
                            Modifier
                        }
                    )
                    .background(SPOTLIGHT_DOCK_SCRIM_BRUSH)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ArcadeGameIcon(
                    url = app.iconUrl,
                    name = app.name,
                    size = 48.dp
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = app.name,
                        fontSize = 16.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = description,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        color = Color.White.copy(alpha = 0.84f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.arcade_view_chevron),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF64D2FF),
                        maxLines = 1
                    )
                }
                Spacer(Modifier.width(10.dp))
                GetButton(app = app, compact = true)
            }
            }
        }
    }
}

/* -------------------------------------------------------------------------- *
 * Section 7: "Explore Collections" Carousel (216.dp x 236.dp, 16:9 studio art)
 * -------------------------------------------------------------------------- */

@Composable
fun ArcadeExploreCollectionsCarousel(
    collections: List<ArcadeCollectionCardModel>,
    onCollectionClick: (ArcadeCollectionCardModel) -> Unit,
    modifier: Modifier = Modifier
) {
    val layout = LocalAppWindowLayout.current
    val hPad = if (layout.isTablet) layout.horizontalPadding else 16.dp
    val cardWidth = if (layout.isTablet) 264.dp else 248.dp
    val cardHeight = if (layout.isTablet) 170.dp else 160.dp
    val isDark = LocalAppColors.current.isDark
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = hPad, end = hPad, top = 10.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(if (layout.isTablet) 16.dp else 12.dp)
    ) {
        items(
            items = collections,
            key = { it.feedKey },
            contentType = { "explore-collection" }
        ) { item ->
            val cleanArt = remember(item.artworkUrl, item.leadApp?.iconUrl) {
                item.artworkUrl?.takeIf { !samePlayAsset(it, item.leadApp?.iconUrl) }
            }
            val studioAccent = rememberBottomEdgeColor(
                cleanArt ?: item.leadApp?.iconUrl,
                item.fallbackColors.first()
            )
            val scrimBrush = remember(studioAccent) {
                val tintMid = lerp(studioAccent, Color(0xFF080C16), 0.36f)
                val tintBottom = lerp(studioAccent, Color(0xFF04060C), 0.72f)
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to Color.Transparent,
                        0.46f to Color.Transparent,
                        0.72f to tintMid.copy(alpha = 0.74f),
                        1.0f to tintBottom.copy(alpha = 0.96f)
                    )
                )
            }

            Box(
                modifier = Modifier
                    .size(width = cardWidth, height = cardHeight)
                    .pressScale(0.96f)
                    .iosCardShadow(
                        cornerRadius = 18.dp,
                        isDark = isDark,
                        blurRadius = 22.dp,
                        offsetY = 9.dp,
                        spread = 0.dp,
                        alpha = 0.16f
                    )
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(COLLECTION_CARD_SHAPE)
                        .clickable { onCollectionClick(item) }
                ) {
                ArcadeRealArtworkBackdrop(
                    artworkUrl = cleanArt,
                    iconUrl = item.leadApp?.iconUrl,
                    fallbackGradient = item.fallbackColors,
                    targetWidth = cardWidth,
                    targetHeight = cardHeight,
                    modifier = Modifier.fillMaxSize()
                )

                // Smooth color-extracted bottom fade (zero opaque grey slab)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(scrimBrush)
                )

                val localizedTitle = when (item.title.trim()) {
                    "Multiplayer Hits" -> stringResource(R.string.arcade_col_multiplayer)
                    "Top Action & Combat" -> stringResource(R.string.arcade_col_action)
                    "Brain-Teasing Puzzles" -> stringResource(R.string.arcade_col_puzzle)
                    "High-Speed Racing" -> stringResource(R.string.arcade_col_racing)
                    "Top Strategy & Tactics" -> stringResource(R.string.arcade_col_strategy)
                    else -> item.title
                }
                val localizedSubtitle = when (item.subtitle.trim()) {
                    "Squad up & compete" -> stringResource(R.string.arcade_col_multiplayer_sub)
                    "Fast reflex gameplay" -> stringResource(R.string.arcade_col_action_sub)
                    "Clever levels daily" -> stringResource(R.string.arcade_col_puzzle_sub)
                    "Track & street sprints" -> stringResource(R.string.arcade_col_racing_sub)
                    "Command & conquer" -> stringResource(R.string.arcade_col_strategy_sub)
                    else -> item.subtitle
                }
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 14.dp)
                ) {
                    Text(
                        text = localizedTitle,
                        color = Color.White,
                        fontSize = 15.sp,
                        lineHeight = 19.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (localizedSubtitle.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = localizedSubtitle,
                            color = Color.White.copy(alpha = 0.84f),
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                }
            }
        }
    }
}

/* -------------------------------------------------------------------------- *
 * Section 9: "Categories" 2x2 Horizontal Paging Grid (108.dp, 2.5D Artwork)
 * -------------------------------------------------------------------------- */

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ArcadeCategoryTileGrid(
    pages: List<List<ArcadeTileCategory>>,
    onCategoryClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val layout = LocalAppWindowLayout.current
    if (layout.isTablet) {
        val allTiles = remember(pages) { pages.flatten() }
        val listState = rememberLazyListState()
        BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
            val tileWidth = ((maxWidth - layout.horizontalPadding * 2 - 42.dp) / 4f)
                .coerceIn(160.dp, 250.dp)
            LazyRow(
                state = listState,
                flingBehavior = rememberSnapFlingBehavior(lazyListState = listState),
                contentPadding = PaddingValues(horizontal = layout.horizontalPadding),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(
                    items = allTiles,
                    key = { it.title },
                    contentType = { "arcade-tablet-cat-tile" }
                ) { tile ->
                    CategoryDimensionalTile(
                        tile = tile,
                        modifier = Modifier.width(tileWidth),
                        height = 110.dp
                    ) { onCategoryClick(tile.title) }
                }
            }
        }
    } else {
        val pagerState = rememberPagerState(pageCount = { pages.size })
        BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
            val pageWidth = maxWidth - 36.dp
            HorizontalPager(
                state = pagerState,
                pageSize = PageSize.Fixed(pageWidth),
                contentPadding = PaddingValues(horizontal = 16.dp),
                pageSpacing = 12.dp,
                key = { pageIndex -> "tile-page-$pageIndex" },
                modifier = Modifier.fillMaxWidth()
            ) { pageIndex ->
                val tiles = pages[pageIndex]
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        tiles.getOrNull(0)?.let { tile ->
                            CategoryDimensionalTile(tile, Modifier.weight(1f)) { onCategoryClick(tile.title) }
                        }
                        tiles.getOrNull(1)?.let { tile ->
                            CategoryDimensionalTile(tile, Modifier.weight(1f)) { onCategoryClick(tile.title) }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        tiles.getOrNull(2)?.let { tile ->
                            CategoryDimensionalTile(tile, Modifier.weight(1f)) { onCategoryClick(tile.title) }
                        }
                        tiles.getOrNull(3)?.let { tile ->
                            CategoryDimensionalTile(tile, Modifier.weight(1f)) { onCategoryClick(tile.title) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryDimensionalTile(
    tile: ArcadeTileCategory,
    modifier: Modifier = Modifier,
    height: Dp = 108.dp,
    onClick: () -> Unit
) {
    val tileBrush = remember(tile.colors) {
        Brush.linearGradient(
            colors = tile.colors,
            start = Offset(0f, 0f),
            end = Offset(420f, 260f)
        )
    }
    Box(
        modifier = modifier
            .height(height)
            .clip(CATEGORY_TILE_SHAPE)
            .background(tileBrush)
            .border(
                width = 0.6.dp,
                brush = CATEGORY_TILE_BORDER_BRUSH,
                shape = CATEGORY_TILE_SHAPE
            )
            .pressScale(0.96f)
            .clickable(onClick = onClick)
    ) {
        // Soft studio top sheen + lower contrast glaze
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(CATEGORY_TILE_SHEEN_BRUSH)
        )

        // Glossy multi-color 2.5D/3D illustrated artwork at trailing-top (76.dp)
        ArcadeCategory25DIllustration(
            category = tile.title,
            rotationDeg = tile.rotationDeg,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 6.dp, end = 8.dp)
                .size(76.dp)
        )

        Text(
            text = CategoryLocalizer.localizedCategoryName(tile.title),
            style = TextStyle(
                fontFamily = IosFontFamily,
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = if (LocalLayoutDirection.current == LayoutDirection.Rtl) 0.sp else (-0.2).sp,
                shadow = Shadow(
                    color = Color.Black.copy(alpha = 0.34f),
                    offset = Offset(0f, 1.5f),
                    blurRadius = 6f
                )
            ),
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(horizontal = 14.dp, vertical = 12.dp)
        )
    }
}

/* -------------------------------------------------------------------------- *
 * Section 10: "Featured Games" Editorial Carousel (332.dp x 296.dp, 16:9 Art)
 * -------------------------------------------------------------------------- */

@Composable
fun ArcadeFeaturedGamesCarousel(
    cards: List<ArcadeFeaturedGameModel>,
    onCardClick: (AppInfo) -> Unit,
    modifier: Modifier = Modifier
) {
    val layout = LocalAppWindowLayout.current
    val hPad = if (layout.isTablet) layout.horizontalPadding else 16.dp
    val cardWidth = if (layout.isTablet) layout.heroCardWidth else 332.dp
    val cardHeight = if (layout.isTablet) (cardWidth * 0.62f).coerceIn(240.dp, 290.dp) else 218.dp
    val listState = rememberLazyListState()
    val isDark = LocalAppColors.current.isDark
    LazyRow(
        state = listState,
        flingBehavior = rememberSnapFlingBehavior(lazyListState = listState),
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = hPad, end = hPad, top = 10.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(if (layout.isTablet) 18.dp else 12.dp)
    ) {
        items(
            items = cards,
            key = { it.app.packageName },
            contentType = { "featured-game" }
        ) { card ->
            val cleanArt = remember(card.artworkUrl, card.app.iconUrl) {
                card.artworkUrl.takeIf { it.isNotBlank() && !samePlayAsset(it, card.app.iconUrl) }
            }
            val edgeTone = rememberBottomEdgeColor(cleanArt ?: card.app.iconUrl, Color(0xFF141B2D))
            val scrimTone = remember(edgeTone) { lerp(edgeTone, Color(0xFF060912), 0.58f) }
            val featuredScrimBrush = remember(scrimTone) {
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.00f to Color.Transparent,
                        0.56f to Color.Transparent,
                        0.72f to scrimTone.copy(alpha = 0.36f),
                        0.85f to scrimTone.copy(alpha = 0.68f),
                        1.00f to scrimTone.copy(alpha = 0.90f)
                    )
                )
            }
            val rawCat = remember(card.app.category) {
                card.app.category.removePrefix("GAME_").removePrefix("game_").trim()
            }
            val localizedCat = if (rawCat.isBlank()) {
                stringResource(R.string.common_games)
            } else {
                CategoryLocalizer.localizedCategoryName(displayCategory(rawCat))
            }
            val categoryPillText = remember(localizedCat) {
                localizedCat.uppercase(Locale.getDefault())
            }

            Box(
                modifier = Modifier
                    .size(width = cardWidth, height = cardHeight)
                    .pressScale(0.98f)
                    .iosCardShadow(
                        cornerRadius = 22.dp,
                        isDark = isDark,
                        blurRadius = 22.dp,
                        offsetY = 9.dp,
                        spread = 0.dp,
                        alpha = 0.16f
                    )
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(FEATURED_CARD_SHAPE)
                        .appContextClickable(app = card.app) { onCardClick(card.app) }
                ) {
                ArcadeRealArtworkBackdrop(
                    artworkUrl = cleanArt,
                    iconUrl = card.app.iconUrl,
                    fallbackGradient = listOf(edgeTone, scrimTone),
                    targetWidth = cardWidth,
                    targetHeight = cardHeight,
                    modifier = Modifier.fillMaxSize()
                )

                // Smooth multi-stop vertical feathered scrim across bottom ~38% (zero seam)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(featuredScrimBrush)
                )

                // Unified bottom info row (48.dp icon + pure box-free uppercase eyebrow + title + subtitle + GET)
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ArcadeGameIcon(
                        url = card.app.iconUrl,
                        name = card.app.name,
                        size = 48.dp
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.arcade_featured_badge_fmt, categoryPillText),
                            color = Color.White.copy(alpha = 0.80f),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.6.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = card.app.name,
                            color = Color.White,
                            fontSize = 18.sp,
                            lineHeight = 22.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = localizedHonestGameSubtitle(card.app),
                            color = Color.White.copy(alpha = 0.84f),
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    GetButton(app = card.app, compact = true)
                }
                }
            }
        }
    }
}

/* -------------------------------------------------------------------------- *
 * Section 11: "Popular Games" Wide 16:9 Showcase (ZERO clipping, ZERO stretch)
 * -------------------------------------------------------------------------- */

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ArcadePopularShowcaseCarousel(
    cards: List<ArcadePopularShowcaseModel>,
    onAppClick: (AppInfo) -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    val colors = LocalAppColors.current
    val cardBg = if (colors.isDark) Color(0xFF1C1C1E) else Color.White

    val layout = LocalAppWindowLayout.current
    val hPad = if (layout.isTablet) layout.horizontalPadding else 16.dp
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val cardWidth = if (layout.isTablet) layout.heroCardWidth else (maxWidth - 40.dp).coerceIn(280.dp, 336.dp)
        LazyRow(
            state = listState,
            flingBehavior = rememberSnapFlingBehavior(lazyListState = listState),
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(start = hPad, end = hPad, top = 10.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(if (layout.isTablet) 18.dp else 12.dp)
        ) {
            items(
                items = cards,
                key = { it.app.packageName },
                contentType = { "popular-showcase" }
            ) { card ->
                val shots = remember(card.mediaUrls) {
                    card.mediaUrls.distinct().take(4).map { upgradePlayImageUrl(it, 1280) }
                }
                val shotHeight = cardWidth * (9f / 16f)

                Box(
                    modifier = Modifier
                        .width(cardWidth)
                        .pressScale(0.98f)
                        .iosCardShadow(
                            cornerRadius = 20.dp,
                            isDark = colors.isDark,
                            blurRadius = 22.dp,
                            offsetY = 9.dp,
                            spread = 0.dp,
                            alpha = 0.16f
                        )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(POPULAR_CARD_SHAPE)
                            .background(cardBg)
                            .then(
                                if (!colors.isDark) {
                                    Modifier.border(0.5.dp, Color.Black.copy(alpha = 0.04f), POPULAR_CARD_SHAPE)
                                } else {
                                    Modifier
                                }
                            )
                            .appContextClickable(app = card.app) { onAppClick(card.app) }
                    ) {
                    Text(
                        text = StoreCopyLocalizer.localizedArcadeHeadline(card.headline),
                        style = AppTypography.headline.copy(
                            fontSize = 16.sp,
                            lineHeight = 20.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                    )

                    // Strict true 16:9 container for verified featureGraphic / landscape media
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                    ) {
                        if (shots.size > 1) {
                            val pagerState = rememberPagerState(pageCount = { shots.size })
                            HorizontalPager(
                                state = pagerState,
                                key = { idx -> "${card.app.packageName}:$idx:${shots[idx]}" },
                                modifier = Modifier.fillMaxSize()
                            ) { idx ->
                                ArcadeRealArtworkBackdrop(
                                    artworkUrl = shots[idx],
                                    iconUrl = card.app.iconUrl,
                                    targetWidth = cardWidth,
                                    targetHeight = shotHeight
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 8.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.42f))
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                repeat(shots.size) { dotIdx ->
                                    val active = dotIdx == pagerState.currentPage
                                    Box(
                                        modifier = Modifier
                                            .size(if (active) 6.dp else 5.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (active) Color.White else Color.White.copy(alpha = 0.45f)
                                            )
                                    )
                                }
                            }
                        } else {
                            ArcadeRealArtworkBackdrop(
                                artworkUrl = shots.firstOrNull(),
                                iconUrl = card.app.iconUrl,
                                targetWidth = cardWidth,
                                targetHeight = shotHeight
                            )
                        }
                    }

                    // Unified bottom app strip: 48.dp borderless icon + title + genre + GET
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ArcadeGameIcon(
                            url = card.app.iconUrl,
                            name = card.app.name,
                            size = 48.dp
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = card.app.name,
                                style = AppTypography.subheadline.copy(
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = localizedHonestGameSubtitle(card.app),
                                style = AppTypography.footnote.copy(fontSize = 13.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        GetButton(app = card.app, compact = true)
                    }
                    }
                }
            }
        }
    }
}

/* -------------------------------------------------------------------------- *
 * Section 12: Jewel-Like "Game of the Day" Studio Showcase Card (300.dp)
 * -------------------------------------------------------------------------- */

@Composable
fun ArcadeGameOfTheDayCard(
    app: AppInfo,
    featureGraphicUrl: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val rawCat = remember(app.category) {
        app.category.removePrefix("GAME_").removePrefix("game_").trim()
    }
    val localizedCat = if (rawCat.isBlank()) {
        stringResource(R.string.common_games)
    } else {
        CategoryLocalizer.localizedCategoryName(displayCategory(rawCat))
    }
    val ratingPill = remember(app.rating, app.hasRealRatings, localizedCat) {
        if (app.hasRealRatings && app.rating >= 3.5f) {
            "★ ${String.format(Locale.US, "%.1f", app.rating)} • $localizedCat"
        } else {
            localizedCat
        }
    }
    val fallbackTagline = stringResource(R.string.arcade_gotd_fallback_tagline)
    val tagline = remember(app, fallbackTagline) {
        app.summary.trim().takeIf { it.length in 10..84 }
            ?: app.description.lineSequence().firstOrNull { it.trim().length >= 12 }?.trim()?.take(84)
            ?: fallbackTagline
    }

    val layout = LocalAppWindowLayout.current
    val hPad = if (layout.isTablet) layout.horizontalPadding else 16.dp
    val isDark = LocalAppColors.current.isDark
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = hPad)
            .height(300.dp)
            .pressScale(0.98f)
            .iosCardShadow(
                cornerRadius = 22.dp,
                isDark = isDark,
                blurRadius = 22.dp,
                offsetY = 9.dp,
                spread = 0.dp,
                alpha = 0.16f
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(GAME_OF_THE_DAY_SHAPE)
                .border(
                    width = 0.6.dp,
                    brush = GAME_OF_THE_DAY_BORDER_BRUSH,
                    shape = GAME_OF_THE_DAY_SHAPE
                )
                .appContextClickable(app = app, onClick = onClick)
        ) {
        ArcadeGameOfTheDayBackdrop(
            app = app,
            featureGraphicUrl = featureGraphicUrl
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(20.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top-leading eyebrow + bold title
            Column {
                Text(
                    text = stringResource(R.string.today_editorial_game_of_the_day),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.1.sp,
                    color = Color.White.copy(alpha = 0.80f),
                    maxLines = 1
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = app.name,
                    fontSize = 25.sp,
                    lineHeight = 29.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = if (LocalLayoutDirection.current == LayoutDirection.Rtl) 0.sp else (-0.5).sp,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Middle focal row: floating 88.dp borderless icon + tagline + rating pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(88.dp)
                        .shadow(22.dp, GAME_OF_THE_DAY_SHAPE, ambientColor = Color.Black, spotColor = Color.Black)
                        .clip(GAME_OF_THE_DAY_SHAPE)
                ) {
                    ArcadeGameIcon(
                        url = app.iconUrl,
                        name = app.name,
                        size = 88.dp
                    )
                }
                Spacer(Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.18f))
                            .border(0.5.dp, Color.White.copy(alpha = 0.24f), CircleShape)
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = ratingPill,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = tagline,
                        fontSize = 14.sp,
                        lineHeight = 19.sp,
                        color = Color.White.copy(alpha = 0.90f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Bottom action bar: inline frosted GET button + "View Game ›"
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.arcade_view_game_chevron),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFF64D2FF),
                    maxLines = 1
                )
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.18f))
                        .border(0.5.dp, Color.White.copy(alpha = 0.26f), CircleShape)
                        .padding(horizontal = 3.dp, vertical = 2.dp)
                ) {
                    GetButton(app = app, compact = true)
                }
            }
        }
        }
    }
}
