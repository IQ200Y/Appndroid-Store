package com.ios27.appstore.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.SentimentSatisfiedAlt
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import com.ios27.appstore.R
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.ImmutableList
import com.ios27.appstore.data.model.cleanDisplayName
import com.ios27.appstore.data.model.formatAppCategoryLabel
import com.ios27.appstore.data.model.formatAppRowSubtitle
import com.ios27.appstore.data.model.toImmutableList
import com.ios27.appstore.data.model.upgradePlayImageUrl
import com.ios27.appstore.data.settings.CategoryLocalizer
import com.ios27.appstore.ui.screens.AppsEditorialHero
import com.ios27.appstore.ui.screens.AppsEventCard
import com.ios27.appstore.ui.shaders.LocalHazeState
import com.ios27.appstore.ui.shaders.frostedGlass
import com.ios27.appstore.ui.theme.IosFontFamily
import com.ios27.appstore.ui.theme.AppTypography
import com.ios27.appstore.ui.theme.LocalAppColors
import com.ios27.appstore.ui.theme.LocalAppWindowLayout
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import com.ios27.appstore.ui.theme.computeTabletShelfColumnWidth
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

/** 11 quick category pills with 100% unique crisp monochrome SF-style vector icons (zero reuse). */
val APPS_QUICK_CATEGORIES: ImmutableList<TopCategoryPillItem> = listOf(
    TopCategoryPillItem("Education", Icons.Rounded.School, "category:APPLICATION:Education"),
    TopCategoryPillItem("Medical", Icons.Rounded.MedicalServices, "category:APPLICATION:Medical"),
    TopCategoryPillItem("Utilities", Icons.Rounded.Build, "category:APPLICATION:Utilities"),
    TopCategoryPillItem("Productivity", Icons.Rounded.TaskAlt, "category:APPLICATION:Productivity"),
    TopCategoryPillItem("Kids", Icons.Rounded.SentimentSatisfiedAlt, "category:APPLICATION:Kids"),
    TopCategoryPillItem("Photo & Video", Icons.Rounded.PhotoCamera, "category:APPLICATION:Photo & Video"),
    TopCategoryPillItem("Music", Icons.Rounded.MusicNote, "category:APPLICATION:Music"),
    TopCategoryPillItem("Finance", Icons.Rounded.AccountBalanceWallet, "category:APPLICATION:Finance"),
    TopCategoryPillItem("Food & Drink", Icons.Rounded.Restaurant, "category:APPLICATION:Food & Drink"),
    TopCategoryPillItem("Health & Fitness", Icons.AutoMirrored.Rounded.DirectionsRun, "category:APPLICATION:Health & Fitness"),
    TopCategoryPillItem("Developer Tools", Icons.Rounded.Code, "category:APPLICATION:Developer Tools")
).toImmutableList()

@Immutable
data class AppsCategoryTileSpec(
    val title: String,
    @DrawableRes val iconRes: Int,
    val colors: List<Color>,
    val feedKey: String,
    val rotationDeg: Float = 0f
)

val APPS_CATEGORY_TILES: ImmutableList<AppsCategoryTileSpec> = listOf(
    AppsCategoryTileSpec(
        title = "Education",
        iconRes = R.drawable.apps_cat_25d_education,
        colors = listOf(Color(0xFFF8B638), Color(0xFFE87A1E)),
        feedKey = "category:APPLICATION:Education",
        rotationDeg = -4f
    ),
    AppsCategoryTileSpec(
        title = "Utilities",
        iconRes = R.drawable.apps_cat_25d_utilities,
        colors = listOf(Color(0xFFFF9F68), Color(0xFFF6635C)),
        feedKey = "category:APPLICATION:Utilities",
        rotationDeg = 5f
    ),
    AppsCategoryTileSpec(
        title = "Medical",
        iconRes = R.drawable.apps_cat_25d_medical,
        colors = listOf(Color(0xFFB39DDB), Color(0xFF8B7AE8)),
        feedKey = "category:APPLICATION:Medical",
        rotationDeg = -4f
    ),
    AppsCategoryTileSpec(
        title = "Productivity",
        iconRes = R.drawable.apps_cat_25d_productivity,
        colors = listOf(Color(0xFF7EC8FF), Color(0xFF4D9EF6)),
        feedKey = "category:APPLICATION:Productivity",
        rotationDeg = 4f
    ),
    AppsCategoryTileSpec(
        title = "Kids",
        iconRes = R.drawable.apps_cat_25d_kids,
        colors = listOf(Color(0xFF8D9EFF), Color(0xFF6C7BFF)),
        feedKey = "category:APPLICATION:Kids",
        rotationDeg = -4f
    ),
    AppsCategoryTileSpec(
        title = "Photo & Video",
        iconRes = R.drawable.apps_cat_25d_photo_video,
        colors = listOf(Color(0xFFFFD166), Color(0xFFF4A226)),
        feedKey = "category:APPLICATION:Photo & Video",
        rotationDeg = 5f
    ),
    AppsCategoryTileSpec(
        title = "Music",
        iconRes = R.drawable.apps_cat_25d_music,
        colors = listOf(Color(0xFF64D2FF), Color(0xFF30A2FF)),
        feedKey = "category:APPLICATION:Music",
        rotationDeg = -5f
    ),
    AppsCategoryTileSpec(
        title = "Entertainment",
        iconRes = R.drawable.apps_cat_25d_entertainment,
        colors = listOf(Color(0xFFFF85A1), Color(0xFFF25C78)),
        feedKey = "category:APPLICATION:Entertainment",
        rotationDeg = 4f
    )
).toImmutableList()

private val HERO_ART_SHAPE = RoundedCornerShape(16.dp)
private val EVENT_CARD_SHAPE = RoundedCornerShape(20.dp)
private val CATEGORY_TILE_SHAPE = RoundedCornerShape(16.dp)
private val GIANT_SQUIRCLE_SHAPE = RoundedCornerShape(36.dp)
private val ROW_ICON_SHAPE = RoundedCornerShape(14.dp)
private val APPS_SKELETON_SMALL_SHAPE = RoundedCornerShape(4.dp)
private val APPS_SKELETON_MED_SHAPE = RoundedCornerShape(6.dp)
private val APPS_HERO_LOWER_SCRIM_BRUSH = Brush.verticalGradient(
    colorStops = arrayOf(
        0.00f to Color.Transparent,
        0.64f to Color.Transparent,
        0.84f to Color.Black.copy(alpha = 0.34f),
        1.00f to Color.Black.copy(alpha = 0.68f)
    )
)
private val APPS_EVENT_SCRIM_BRUSH = Brush.verticalGradient(
    colorStops = arrayOf(
        0.00f to Color.Transparent,
        0.68f to Color.Transparent,
        0.78f to Color.Black.copy(alpha = 0.42f),
        0.90f to Color.Black.copy(alpha = 0.70f),
        1.00f to Color.Black.copy(alpha = 0.84f)
    )
)
private val APPS_CATEGORY_TILE_BORDER_BRUSH = Brush.verticalGradient(
    listOf(Color.White.copy(alpha = 0.34f), Color.White.copy(alpha = 0.06f))
)
private val APPS_CATEGORY_TILE_SHEEN_BRUSH = Brush.verticalGradient(
    listOf(
        Color.White.copy(alpha = 0.14f),
        Color.Transparent,
        Color.Black.copy(alpha = 0.22f)
    )
)

/* -------------------------------------------------------------------------- *
 * 1. Top Large Header & Category Pills
 * -------------------------------------------------------------------------- */

@Composable
fun AppsLargeHeader(
    @Suppress("UNUSED_PARAMETER") onOpenAccount: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dockState = LocalActiveDownloadsDockState.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(top = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.tab_apps),
            style = AppTypography.largeTitle.copy(
                fontSize = 34.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = if (
                    androidx.compose.ui.platform.LocalLayoutDirection.current ==
                        androidx.compose.ui.unit.LayoutDirection.Rtl
                ) 0.sp else (-0.5).sp
            ),
            color = MaterialTheme.colorScheme.onSurface
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(34.dp)
                .padding(start = 12.dp)
                .onGloballyPositioned { coords ->
                    dockState?.updateDockSlot(2, coords.boundsInRoot(), compact = false)
                }
        )
    }
}

@Composable
fun AppsQuickCategoryPillsRow(
    categories: ImmutableList<TopCategoryPillItem>,
    onCategoryClick: (TopCategoryPillItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val layout = LocalAppWindowLayout.current
    TopCategoryPillRow(
        categories = categories,
        selectedCategory = null,
        onSelect = onCategoryClick,
        modifier = modifier,
        horizontalContentPadding = layout.horizontalPadding
    )
}

/* -------------------------------------------------------------------------- *
 * Shared Full-Bleed Editorial Artwork Backdrop (with Clean Palette Fallback)
 * -------------------------------------------------------------------------- */

@Composable
private fun AppsEditorialBackdrop(
    imageUrl: String?,
    app: AppInfo,
    accentColorOverride: Color?,
    modifier: Modifier = Modifier
) {
    val cleanName = remember(app.name) { cleanDisplayName(app.name) }
    if (!imageUrl.isNullOrBlank()) {
        CrossfadeAsyncImage(
            url = imageUrl,
            contentDescription = cleanName,
            contentScale = ContentScale.Crop,
            filterQuality = FilterQuality.Low,
            showShimmer = true,
            targetWidth = 400.dp,
            targetHeight = 232.dp,
            opaque = true,
            modifier = modifier.fillMaxSize()
        )
    } else {
        val studioAccent = rememberStudioColor(app.iconUrl, Color(0xFF1C2744))
        val accent = accentColorOverride ?: studioAccent
        val topStop = remember(accent) { lerp(accent, Color(0xFF141B2D), 0.34f) }
        val midStop = remember(accent) { lerp(accent, Color(0xFF0B101D), 0.54f) }
        val bottomStop = remember(accent) { lerp(accent, Color(0xFF060810), 0.76f) }
        val backdropBrush = remember(topStop, midStop, bottomStop) {
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0.00f to topStop,
                    0.52f to midStop,
                    1.00f to bottomStop
                )
            )
        }

        Box(
            modifier = modifier
                .fillMaxSize()
                .background(backdropBrush)
                .drawWithCache {
                    val glowBrush = Brush.radialGradient(
                        colors = listOf(accent.copy(alpha = 0.28f), Color.Transparent),
                        center = Offset(size.width * 0.5f, size.height * 0.22f),
                        radius = size.maxDimension * 0.72f
                    )
                    onDrawBehind {
                        drawRect(brush = glowBrush)
                    }
                }
        )
    }
}

/* -------------------------------------------------------------------------- *
 * 2. Editorial Hero Carousel (Text ABOVE Artwork + Color-Matched Frosted Dock)
 * -------------------------------------------------------------------------- */

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AppsEditorialHeroCarousel(
    heroes: ImmutableList<AppsEditorialHero>,
    onAppClick: (AppInfo) -> Unit,
    isHeroLoading: Boolean = true,
    modifier: Modifier = Modifier
) {
    val layout = LocalAppWindowLayout.current
    // Strictly ban artwork-less plain-color hero boxes: only cards with real artwork render here.
    val validHeroes = remember(heroes) {
        heroes.filter { !it.artworkUrl.isNullOrBlank() }
    }
    if (validHeroes.isEmpty()) {
        if (!isHeroLoading) return
        IosShimmerGroup {
            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .padding(horizontal = layout.horizontalPadding)
            ) {
                IosShimmerBox(
                    modifier = Modifier.size(width = 96.dp, height = 12.dp),
                    shape = APPS_SKELETON_SMALL_SHAPE
                )
                Spacer(Modifier.height(6.dp))
                IosShimmerBox(
                    modifier = Modifier.size(width = 230.dp, height = 22.dp),
                    shape = APPS_SKELETON_MED_SHAPE
                )
                Spacer(Modifier.height(6.dp))
                IosShimmerBox(
                    modifier = Modifier.size(width = 160.dp, height = 18.dp),
                    shape = APPS_SKELETON_MED_SHAPE
                )
                Spacer(Modifier.height(10.dp))
                IosShimmerBox(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(228.dp),
                    shape = HERO_ART_SHAPE
                )
            }
        }
        return
    }

    if (layout.isTablet) {
        val listState = rememberLazyListState()
        val cardWidth = layout.heroCardWidth
        val artHeight = (cardWidth * 10f / 16f).coerceIn(228.dp, 286.dp)
        LazyRow(
            state = listState,
            flingBehavior = rememberSnapFlingBehavior(lazyListState = listState),
            contentPadding = PaddingValues(
                start = layout.horizontalPadding,
                end = layout.horizontalPadding,
                top = 10.dp,
                bottom = 24.dp
            ),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            modifier = modifier.fillMaxWidth()
        ) {
            items(
                items = validHeroes,
                key = { it.app.packageName },
                contentType = { "apps-hero-card" }
            ) { hero ->
                AppsHeroCardItem(
                    hero = hero,
                    cardHeight = artHeight,
                    onAppClick = onAppClick,
                    modifier = Modifier.width(cardWidth)
                )
            }
        }
    } else {
        val pagerState = rememberPagerState(pageCount = { validHeroes.size })

        BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
            val pageWidth = (maxWidth - 40.dp) * 0.94f
            HorizontalPager(
                state = pagerState,
                pageSize = PageSize.Fixed(pageWidth),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 24.dp),
                pageSpacing = 12.dp,
                key = { idx -> validHeroes[idx].app.packageName },
                modifier = Modifier.fillMaxWidth()
            ) { pageIndex ->
                AppsHeroCardItem(
                    hero = validHeroes[pageIndex],
                    cardHeight = 228.dp,
                    onAppClick = onAppClick,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun AppsHeroCardItem(
    hero: AppsEditorialHero,
    cardHeight: Dp,
    onAppClick: (AppInfo) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalAppColors.current
    val artworkAccent = remember(hero.artworkBgColorArgb) {
        hero.artworkBgColorArgb?.let { Color(it.toInt()) }
    }
    val iconStudioTone = rememberStudioColor(
        hero.app.iconUrl,
        artworkAccent ?: Color(0xFF141824)
    )
    val sampledBottomTone = rememberBottomEdgeColor(
        url = hero.artworkUrl,
        fallback = artworkAccent ?: iconStudioTone
    )
    val bottomTone = if (!hero.artworkUrl.isNullOrBlank()) {
        sampledBottomTone
    } else {
        artworkAccent ?: iconStudioTone
    }
    val stripTop = remember(bottomTone) { lerp(bottomTone, Color(0xFF0A0D16), 0.42f) }
    val stripBottom = remember(bottomTone) { lerp(bottomTone, Color(0xFF05070C), 0.74f) }
    val cardHaze = rememberHazeState()
    val cleanName = remember(hero.app.name) { cleanDisplayName(hero.app.name) }
    val isTabActive = LocalTabActive.current
    val blurEnabled = LocalLiquidGlassConfig.current.cardsAndToolbarsBlurEnabled

    Column(
        modifier = modifier
            .pressScale(0.985f)
            .appContextClickable(app = hero.app) { onAppClick(hero.app) }
    ) {
        Text(
            text = com.ios27.appstore.data.settings.StoreCopyLocalizer
                .localizedEditorialBadge(hero.eyebrow)
                .uppercase(Locale.getDefault()),
            color = colors.blue,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.6.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = hero.headline,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 22.sp,
            lineHeight = 26.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.4).sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = hero.subtitle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 17.sp,
            lineHeight = 21.sp,
            fontWeight = FontWeight.Normal,
            letterSpacing = (-0.2).sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(10.dp))

        CompositionLocalProvider(LocalHazeState provides cardHaze) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(cardHeight)
                    .iosCardShadow(
                        cornerRadius = 16.dp,
                        isDark = colors.isDark,
                        blurRadius = 22.dp,
                        offsetY = 9.dp,
                        spread = 0.dp,
                        alpha = 0.16f
                    )
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(HERO_ART_SHAPE)
                        .border(
                            width = 0.5.dp,
                            color = if (colors.isDark) Color.White.copy(alpha = 0.14f)
                            else Color.Black.copy(alpha = 0.08f),
                            shape = HERO_ART_SHAPE
                        )
                ) {
                AppsEditorialBackdrop(
                    imageUrl = hero.artworkUrl,
                    app = hero.app,
                    accentColorOverride = artworkAccent,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (isTabActive && blurEnabled) Modifier.hazeSource(cardHaze) else Modifier)
                )

                // Soft lower scrim only behind the 64.dp docked frosted overlay strip
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(APPS_HERO_LOWER_SCRIM_BRUSH)
                )

                val dockOverlayBrush = remember(stripTop, stripBottom, isTabActive, blurEnabled) {
                    Brush.verticalGradient(
                        listOf(
                            stripTop.copy(alpha = if (isTabActive && blurEnabled) 0.34f else 0.72f),
                            stripBottom.copy(alpha = if (isTabActive && blurEnabled) 0.68f else 0.90f)
                        )
                    )
                }

                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(64.dp)
                        .then(
                            if (isTabActive) {
                                Modifier.frostedGlass(
                                    cornerRadius = 0.dp,
                                    tint = stripTop.copy(alpha = 0.46f),
                                    blurRadius = 20.dp,
                                    rimIntensity = 0f,
                                    hazeStateOverride = cardHaze
                                )
                            } else {
                                Modifier
                            }
                        )
                        .background(dockOverlayBrush)
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                SquircleAppIcon(
                    url = hero.app.iconUrl,
                    name = cleanName,
                    size = 44.dp
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = cleanName,
                        color = Color.White,
                        fontSize = 15.sp,
                        lineHeight = 19.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = CategoryLocalizer.localizedCategoryName(formatAppRowSubtitle(hero.app)),
                        color = Color.White.copy(alpha = 0.84f),
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    GetButton(app = hero.app, hero = true, heroTranslucent = true)
                    if (hero.app.offersIap == true) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = stringResource(R.string.detail_in_app_purchases),
                            color = Color.White.copy(alpha = 0.78f),
                            fontSize = 8.5.sp,
                            lineHeight = 10.sp,
                            maxLines = 1
                        )
                    }
                }
            }
            }
            }
        }
    }
}

/* -------------------------------------------------------------------------- *
 * 3. Section Headers, Dividers & 3-Row Snapping Shelves (Standard + Ranked)
 * -------------------------------------------------------------------------- */

@Composable
fun AppsSectionHeader(
    title: String,
    subtitle: String? = null,
    showChevron: Boolean = false,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val layout = LocalAppWindowLayout.current
    val hPad = if (layout.isTablet) layout.horizontalPadding else 20.dp
    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = hPad, vertical = 4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val isRtlOrArabic = androidx.compose.ui.platform.LocalLayoutDirection.current ==
                androidx.compose.ui.unit.LayoutDirection.Rtl ||
                title.any { it in '\u0600'..'\u06FF' }
            Text(
                text = title,
                style = AppTypography.title2.copy(
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = if (isRtlOrArabic) 0.sp else (-0.4).sp
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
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
fun AppsSectionDivider(modifier: Modifier = Modifier) {
    val layout = LocalAppWindowLayout.current
    val hPad = if (layout.isTablet) layout.horizontalPadding else 20.dp
    val isDark = LocalAppColors.current.isDark
    val lineColor = if (isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.08f)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = hPad)
            .height(0.5.dp)
            .background(lineColor)
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppsShelfPagerGrid(
    apps: ImmutableList<AppInfo>,
    ranked: Boolean = false,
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
                    contentType = { _, _ -> "apps-tablet-shelf-col" }
                ) { pageIndex, columnApps ->
                    Column(modifier = Modifier.width(colWidth)) {
                        columnApps.forEachIndexed { rowIndex, app ->
                            AppsShelfRow(
                                app = app,
                                rank = if (ranked) pageIndex * 3 + rowIndex + 1 else null,
                                showDivider = rowIndex < columnApps.lastIndex,
                                onClick = { onAppClick(app) }
                            )
                        }
                    }
                }
            }
        } else {
            val pagerState = rememberPagerState(pageCount = { columns.size })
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
                        AppsShelfRow(
                            app = app,
                            rank = if (ranked) pageIndex * 3 + rowIndex + 1 else null,
                            showDivider = rowIndex < columnApps.lastIndex,
                            onClick = { onAppClick(app) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AppsShelfRow(
    app: AppInfo,
    rank: Int?,
    showDivider: Boolean,
    onClick: () -> Unit
) {
    val iconSize = if (LocalAppWindowLayout.current.isTablet) 56.dp else 60.dp
    val isDark = LocalAppColors.current.isDark
    val dividerColor = if (isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.08f)
    val highResUrl = remember(app.iconUrl) { app.iconUrl?.let { upgradePlayImageUrl(it, 256) } }
    val rawSubtitle = remember(app.packageName, app.summary, app.category) { formatAppRowSubtitle(app) }
    val subtitle = CategoryLocalizer.localizedCategoryName(rawSubtitle)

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
        Box(
            modifier = Modifier
                .size(iconSize)
                .clip(ROW_ICON_SHAPE)
                .border(
                    width = 0.5.dp,
                    color = if (isDark) Color.White.copy(alpha = 0.12f)
                    else Color.Black.copy(alpha = 0.08f),
                    shape = ROW_ICON_SHAPE
                ),
            contentAlignment = Alignment.Center
        ) {
            CrossfadeAsyncImage(
                url = highResUrl,
                contentDescription = app.name,
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.Low,
                showShimmer = true,
                targetWidth = iconSize,
                targetHeight = iconSize,
                modifier = Modifier.matchParentSize()
            )
        }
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
                modifier = Modifier.width(26.dp),
                maxLines = 1
            )
            Spacer(Modifier.width(4.dp))
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = app.name,
                style = AppTypography.subheadline.copy(
                    fontSize = 16.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Medium
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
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

/* -------------------------------------------------------------------------- *
 * 4. In-App Events Carousel ("What's Happening Now" / "Events You Might Like")
 * -------------------------------------------------------------------------- */

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AppsEventCarousel(
    events: ImmutableList<AppsEventCard>,
    onAppClick: (AppInfo) -> Unit,
    modifier: Modifier = Modifier
) {
    if (events.isEmpty()) return
    val layout = LocalAppWindowLayout.current

    if (layout.isTablet) {
        val listState = rememberLazyListState()
        val cardWidth = (layout.heroCardWidth * 0.88f).coerceIn(340.dp, 420.dp)
        LazyRow(
            state = listState,
            flingBehavior = rememberSnapFlingBehavior(lazyListState = listState),
            contentPadding = PaddingValues(
                start = layout.horizontalPadding,
                end = layout.horizontalPadding,
                top = 10.dp,
                bottom = 24.dp
            ),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            modifier = modifier.fillMaxWidth()
        ) {
            items(
                items = events,
                key = { it.app.packageName },
                contentType = { "apps-event-card" }
            ) { event ->
                AppsEventCardItem(
                    event = event,
                    onAppClick = onAppClick,
                    modifier = Modifier.width(cardWidth)
                )
            }
        }
    } else {
        val pagerState = rememberPagerState(pageCount = { events.size })
        BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
            val pageWidth = (maxWidth - 40.dp) * 0.91f
            HorizontalPager(
                state = pagerState,
                pageSize = PageSize.Fixed(pageWidth),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 24.dp),
                pageSpacing = 12.dp,
                key = { idx -> events[idx].app.packageName },
                modifier = Modifier.fillMaxWidth()
            ) { pageIndex ->
                AppsEventCardItem(
                    event = events[pageIndex],
                    onAppClick = onAppClick,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun AppsEventCardItem(
    event: AppsEventCard,
    onAppClick: (AppInfo) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalAppColors.current
    val dockBg = if (colors.isDark) Color(0xFF1C1C1E) else Color.White
    val borderColor = if (colors.isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.04f)
    val cleanName = remember(event.app.name) { cleanDisplayName(event.app.name) }
    val artworkAccent = remember(event.artworkBgColorArgb) {
        event.artworkBgColorArgb?.let { Color(it.toInt()) }
    }

    Column(modifier = modifier) {
        Text(
            text = com.ios27.appstore.data.settings.StoreCopyLocalizer
                .localizedEditorialBadge(event.eyebrow)
                .uppercase(Locale.getDefault()),
            color = colors.blue,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.6.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(6.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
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
                    .clip(EVENT_CARD_SHAPE)
                    .border(0.5.dp, borderColor, EVENT_CARD_SHAPE)
                    .background(dockBg)
                    .appContextClickable(app = event.app) { onAppClick(event.app) }
            ) {
            // Top Artwork Area (208.dp) with compact bottom scrim ONLY behind the 2 box-free lines
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(208.dp)
            ) {
                AppsEditorialBackdrop(
                    imageUrl = event.artworkUrl,
                    app = event.app,
                    accentColorOverride = artworkAccent,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(APPS_EVENT_SCRIM_BRUSH)
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = com.ios27.appstore.data.settings.StoreCopyLocalizer
                            .localizedEditorialBadge(event.badge)
                            .uppercase(Locale.getDefault()),
                        color = Color.White.copy(alpha = 0.78f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.6.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = event.title,
                        color = Color.White,
                        fontSize = 18.sp,
                        lineHeight = 22.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.2).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Seamless Bottom Docked App Bar (68.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(68.dp)
                    .background(dockBg)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SquircleAppIcon(
                    url = event.app.iconUrl,
                    name = cleanName,
                    size = 44.dp
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = cleanName,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 15.sp,
                        lineHeight = 19.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = CategoryLocalizer.localizedCategoryName(formatAppRowSubtitle(event.app)),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(10.dp))
                GetButton(app = event.app, compact = true)
            }
            }
        }
    }
}

/* -------------------------------------------------------------------------- *
 * 5. Browse Categories: 2-Row Horizontal 2.5D Gradient Tiles Grid
 * -------------------------------------------------------------------------- */

@Composable
fun AppsBrowseCategoriesGrid(
    tiles: ImmutableList<AppsCategoryTileSpec>,
    onTileClick: (AppsCategoryTileSpec) -> Unit,
    modifier: Modifier = Modifier
) {
    val layout = LocalAppWindowLayout.current
    val hPad = if (layout.isTablet) layout.horizontalPadding else 20.dp
    val context = androidx.compose.ui.platform.LocalContext.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val iconSizePx = remember(density) { with(density) { 70.dp.roundToPx() }.coerceAtLeast(1) }

    LazyHorizontalGrid(
        rows = GridCells.Fixed(2),
        modifier = modifier
            .fillMaxWidth()
            .height(228.dp),
        contentPadding = PaddingValues(horizontal = hPad),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(
            items = tiles,
            key = { it.title },
            contentType = { "apps-category-tile" }
        ) { tile ->
            val tileBrush = remember(tile.colors) {
                Brush.linearGradient(
                    colors = tile.colors,
                    start = Offset(0f, 0f),
                    end = Offset(420f, 260f)
                )
            }
            val iconRequest = remember(context, tile.iconRes, iconSizePx) {
                coil.request.ImageRequest.Builder(context)
                    .data(tile.iconRes)
                    .size(iconSizePx, iconSizePx)
                    .precision(coil.size.Precision.INEXACT)
                    .scale(coil.size.Scale.FIT)
                    .memoryCacheKey("apps-cat-icon|${tile.iconRes}|$iconSizePx")
                    .crossfade(false)
                    .build()
            }
            Box(
                modifier = Modifier
                    .width(172.dp)
                    .clip(CATEGORY_TILE_SHAPE)
                    .background(tileBrush)
                    .border(
                        width = 0.6.dp,
                        brush = APPS_CATEGORY_TILE_BORDER_BRUSH,
                        shape = CATEGORY_TILE_SHAPE
                    )
                    .pressScale(0.96f)
                    .clickable { onTileClick(tile) }
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(APPS_CATEGORY_TILE_SHEEN_BRUSH)
                )

                val localizedTileTitle = com.ios27.appstore.data.settings.CategoryLocalizer
                    .localizedCategoryName(tile.title)

                coil.compose.AsyncImage(
                    model = iconRequest,
                    contentDescription = localizedTileTitle,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 6.dp, end = 8.dp)
                        .size(70.dp)
                        .graphicsLayer { rotationZ = tile.rotationDeg }
                )

                Text(
                    text = localizedTileTitle,
                    style = TextStyle(
                        fontFamily = IosFontFamily,
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.2).sp,
                        shadow = Shadow(
                            color = Color.Black.copy(alpha = 0.34f),
                            offset = Offset(0f, 1.5f),
                            blurRadius = 6f
                        )
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                )
            }
        }
    }
}

/* -------------------------------------------------------------------------- *
 * 6. Editors' Choice Apps: Giant 164.dp Squircle Gallery LazyRow (No GET Pill)
 * -------------------------------------------------------------------------- */

@Composable
fun AppsEditorsChoiceSquircleGallery(
    apps: ImmutableList<AppInfo>,
    onAppClick: (AppInfo) -> Unit,
    modifier: Modifier = Modifier
) {
    if (apps.isEmpty()) return
    val layout = LocalAppWindowLayout.current
    val hPad = if (layout.isTablet) layout.horizontalPadding else 20.dp
    val isDark = LocalAppColors.current.isDark
    val borderColor = if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.08f)

    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = hPad, end = hPad, top = 10.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(if (layout.isTablet) 18.dp else 16.dp)
    ) {
        items(
            items = apps,
            key = { it.packageName },
            contentType = { "editors-choice-squircle" }
        ) { app ->
            val iconUrl = remember(app.iconUrl) { app.iconUrl?.let { upgradePlayImageUrl(it, 256) } }
            val rawCatLabel = remember(app.category) { formatAppCategoryLabel(app.category) }
            val catLabel = CategoryLocalizer.localizedCategoryName(rawCatLabel)
            val shortName = remember(app.name) { cleanDisplayName(app.name) }

            Column(
                modifier = Modifier
                    .width(164.dp)
                    .pressScale(0.97f)
                    .appContextClickable(app = app) { onAppClick(app) }
            ) {
                Box(
                    modifier = Modifier
                        .size(164.dp)
                        .iosCardShadow(
                            cornerRadius = 36.dp,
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
                            .clip(GIANT_SQUIRCLE_SHAPE)
                            .border(0.6.dp, borderColor, GIANT_SQUIRCLE_SHAPE)
                    ) {
                        CrossfadeAsyncImage(
                            url = iconUrl,
                            contentDescription = shortName,
                            contentScale = ContentScale.Crop,
                            filterQuality = FilterQuality.Low,
                            showShimmer = true,
                            targetWidth = 164.dp,
                            targetHeight = 164.dp,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = shortName,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 15.sp,
                    lineHeight = 19.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = catLabel,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp,
                    lineHeight = 17.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
