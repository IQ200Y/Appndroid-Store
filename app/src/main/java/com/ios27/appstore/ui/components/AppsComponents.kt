package com.ios27.appstore.ui.components

import coil.compose.AsyncImage
import coil.request.ImageRequest
import androidx.compose.ui.platform.LocalContext
import android.os.Build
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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import com.ios27.appstore.ui.screens.TodayCardVideoOverlay
import com.ios27.appstore.ui.screens.TodayColorMatchedShimmerOverlay
import kotlinx.coroutines.delay
import kotlin.math.abs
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
 * 2. Editorial Hero Carousel (iOS 26 Full-Bleed Progressive-Blur + Video)
 * -------------------------------------------------------------------------- */

private val APPS_HERO_BLUR_ALPHA_MASK = Brush.verticalGradient(
    colorStops = arrayOf(
        0.00f to Color.Transparent,
        0.46f to Color.Transparent,
        0.72f to Color.Black,
        1.00f to Color.Black
    )
)

private val APPS_HERO_CARD_SHAPE_TABLET = RoundedCornerShape(18.dp)
private val APPS_EVENT_CARD_SHAPE_UNIFIED = RoundedCornerShape(18.dp)

private fun applyAppsEditorialHslGuard(
    rawColor: Color,
    minL: Float = 0.18f,
    maxL: Float = 0.38f
): Color {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(rawColor.copy(alpha = 1f).toArgb(), hsl)
    if (hsl[1] >= 0.14f) {
        hsl[1] = hsl[1].coerceIn(0.36f, 0.78f)
        hsl[2] = hsl[2].coerceIn(minL, maxL)
    } else {
        hsl[1] = hsl[1].coerceAtMost(0.06f)
        hsl[2] = hsl[2].coerceIn(minL, maxL)
    }
    return Color(ColorUtils.HSLToColor(hsl))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AppsEditorialHeroCarousel(
    heroes: ImmutableList<AppsEditorialHero>,
    onAppClick: (AppInfo) -> Unit,
    isHeroLoading: Boolean = true,
    isSectionVideoEligible: Boolean = false,
    savedPositionFor: (String) -> Long = { 0L },
    onSaveVideoPosition: (String, Long) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    val layout = LocalAppWindowLayout.current
    // Strictly ban artwork-less plain-color hero boxes: only cards with real artwork render here.
    val validHeroes = remember(heroes) {
        heroes.filter { !it.artworkUrl.isNullOrBlank() }
    }

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val hPad = if (layout.isTablet) layout.horizontalPadding else 20.dp
        val spacing = if (layout.isTablet) 16.dp else 12.dp
        val cardWidth = if (layout.isTablet) {
            if (maxWidth >= 900.dp) {
                ((maxWidth - hPad * 2 - spacing) / 2.08f).coerceIn(390.dp, 500.dp)
            } else {
                ((maxWidth - hPad * 2 - spacing) * 0.68f).coerceIn(380.dp, 480.dp)
            }
        } else {
            (maxWidth - 40.dp).coerceIn(280.dp, 380.dp)
        }
        val cardHeight = if (layout.isTablet) {
            (cardWidth / 1.62f).coerceIn(230.dp, 278.dp)
        } else {
            (cardWidth / 1.56f).coerceIn(206.dp, 236.dp)
        }
        val cardShape = if (layout.isTablet) APPS_HERO_CARD_SHAPE_TABLET else HERO_ART_SHAPE

        if (validHeroes.isEmpty()) {
            if (!isHeroLoading) return@BoxWithConstraints
            IosShimmerGroup {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = hPad, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(spacing)
                ) {
                    val skeletonCount = if (layout.isTablet) 2 else 1
                    repeat(skeletonCount) {
                        Column(
                            modifier = if (layout.isTablet) Modifier.width(cardWidth) else Modifier.fillMaxWidth()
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
                                    .height(cardHeight),
                                shape = cardShape
                            )
                        }
                    }
                }
            }
            return@BoxWithConstraints
        }

        val listState = rememberLazyListState()
        val candidateVideoKey by remember(listState, validHeroes, isSectionVideoEligible) {
            derivedStateOf {
                if (!isSectionVideoEligible) return@derivedStateOf null
                val info = listState.layoutInfo
                val vpCenter = (info.viewportStartOffset + info.viewportEndOffset) / 2f
                var bestKey: String? = null
                var bestDist = Float.MAX_VALUE
                for (item in info.visibleItemsInfo) {
                    val hero = validHeroes.getOrNull(item.index) ?: continue
                    if (hero.videoUrl.isNullOrBlank()) continue
                    val dist = abs((item.offset + item.size / 2f) - vpCenter)
                    if (dist < bestDist) {
                        bestDist = dist
                        bestKey = "hero:${hero.app.packageName}"
                    }
                }
                bestKey
            }
        }
        var activeVideoKey by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(isSectionVideoEligible, candidateVideoKey) {
            if (!isSectionVideoEligible || candidateVideoKey == null) {
                activeVideoKey = null
            } else {
                delay(180L)
                activeVideoKey = candidateVideoKey
            }
        }

        LazyRow(
            state = listState,
            flingBehavior = rememberSnapFlingBehavior(lazyListState = listState),
            contentPadding = PaddingValues(
                start = hPad,
                end = hPad,
                top = 10.dp,
                bottom = 24.dp
            ),
            horizontalArrangement = Arrangement.spacedBy(spacing),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(
                items = validHeroes,
                key = { it.app.packageName },
                contentType = { "apps-hero-card" }
            ) { hero ->
                val videoKey = "hero:${hero.app.packageName}"
                AppsHeroCardItem(
                    hero = hero,
                    cardHeight = cardHeight,
                    isTablet = layout.isTablet,
                    isVideoActive = activeVideoKey == videoKey && !hero.videoUrl.isNullOrBlank(),
                    savedPositionMs = savedPositionFor(videoKey),
                    onSaveVideoPosition = { pos -> onSaveVideoPosition(videoKey, pos) },
                    onAppClick = onAppClick,
                    modifier = Modifier.width(cardWidth)
                )
            }
        }
    }
}

@Composable
private fun AppsHeroCardItem(
    hero: AppsEditorialHero,
    cardHeight: Dp,
    isTablet: Boolean,
    isVideoActive: Boolean,
    savedPositionMs: Long,
    onSaveVideoPosition: (Long) -> Unit,
    onAppClick: (AppInfo) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalAppColors.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val eyebrowBlue = if (colors.isDark) Color(0xFF0A84FF) else Color(0xFF007AFF)
    val cardCorner = if (isTablet) 18.dp else 16.dp
    val cardShape = if (isTablet) APPS_HERO_CARD_SHAPE_TABLET else HERO_ART_SHAPE
    val borderColor = if (colors.isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.06f)

    val artworkAccent = remember(hero.artworkBgColorArgb) {
        hero.artworkBgColorArgb?.let { Color(it.toInt()) }
    }
    val baseColor = if (artworkAccent != null) {
        remember(artworkAccent) {
            applyAppsEditorialHslGuard(artworkAccent, minL = 0.18f, maxL = 0.38f)
        }
    } else {
        val sampledBottomTone = rememberBottomEdgeColor(
            url = hero.artworkUrl,
            fallback = Color(0xFF161A24)
        )
        remember(sampledBottomTone) {
            applyAppsEditorialHslGuard(sampledBottomTone, minL = 0.18f, maxL = 0.38f)
        }
    }
    val scrimBrush = remember(baseColor) {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.00f to Color.Transparent,
                0.42f to Color.Transparent,
                0.66f to baseColor.copy(alpha = 0.56f),
                0.86f to baseColor.copy(alpha = 0.86f),
                1.00f to baseColor.copy(alpha = 0.94f)
            )
        )
    }
    val cleanName = remember(hero.app.name) { cleanDisplayName(hero.app.name) }
    val blurEnabled = LocalLiquidGlassConfig.current.cardsAndToolbarsBlurEnabled
    val isTabActive = LocalTabActive.current
    val headlineStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Content)
    val appNameStyle = LocalTextStyle.current.copy(textDirection = TextDirection.ContentOrLtr)
    var artLoaded by remember(hero.artworkUrl) { mutableStateOf(false) }

    Column(
        modifier = modifier
            .pressScale(0.985f)
            .appContextClickable(app = hero.app) { onAppClick(hero.app) }
    ) {
        Text(
            text = com.ios27.appstore.data.settings.StoreCopyLocalizer
                .localizedEditorialBadge(hero.eyebrow)
                .uppercase(Locale.getDefault()),
            color = eyebrowBlue,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = if (isRtl) 0.sp else 0.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = hero.headline,
            style = headlineStyle,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = if (isTablet) 22.sp else 21.sp,
            lineHeight = 25.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.3).sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = hero.subtitle.ifBlank { " " },
            style = headlineStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 16.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.Normal,
            letterSpacing = (-0.15).sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(10.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(cardHeight)
                .iosCardShadow(
                    cornerRadius = cardCorner,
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
                    .clip(cardShape)
                    .background(baseColor)
                    .border(width = 0.5.dp, color = borderColor, shape = cardShape)
            ) {
                // Layer 1: Full-bleed sharp artwork (100% of card height, zero stitched footer)
                if (!artLoaded) {
                    TodayColorMatchedShimmerOverlay(
                        baseColor = baseColor,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                if (!hero.artworkUrl.isNullOrBlank()) {
                    val context = LocalContext.current
                    val artRequest = remember(hero.artworkUrl, context) {
                        ImageRequest.Builder(context)
                            .data(hero.artworkUrl)
                            .size(1280, 720)
                            .crossfade(180)
                            .build()
                    }
                    AsyncImage(
                        model = artRequest,
                        contentDescription = hero.headline,
                        contentScale = ContentScale.Crop,
                        alignment = Alignment.Center,
                        onSuccess = { artLoaded = true },
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // Layer 2: Optional auto-playing silent video
                val videoUrl = hero.videoUrl
                if (!videoUrl.isNullOrBlank() && isVideoActive) {
                    TodayCardVideoOverlay(
                        videoUrl = videoUrl,
                        isActive = true,
                        savedPositionMs = savedPositionMs,
                        onSaveVideoState = { pos, _ -> onSaveVideoPosition(pos) },
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // Layer 3: Seamless API 31+ progressive lower blur behind the floating app lockup
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    isTabActive &&
                    blurEnabled &&
                    !isVideoActive &&
                    !hero.artworkUrl.isNullOrBlank()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                            .drawWithContent {
                                drawContent()
                                drawRect(brush = APPS_HERO_BLUR_ALPHA_MASK, blendMode = BlendMode.DstIn)
                            }
                    ) {
                        CrossfadeAsyncImage(
                            url = hero.artworkUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            alignment = Alignment.Center,
                            showShimmer = false,
                            filterQuality = FilterQuality.Low,
                            targetWidth = 220.dp,
                            targetHeight = 140.dp,
                            blurRadius = 22.dp,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                // Layer 4: Smooth color-matched bottom feather scrim
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(scrimBrush)
                )

                // Layer 5: Floating borderless app lockup overlay
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SquircleAppIcon(
                        url = hero.app.iconUrl,
                        name = cleanName,
                        size = if (isTablet) 44.dp else 42.dp
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = cleanName,
                            style = appNameStyle,
                            color = Color.White,
                            fontSize = 15.sp,
                            lineHeight = 19.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = CategoryLocalizer.localizedCategoryName(formatAppRowSubtitle(hero.app)),
                            style = headlineStyle,
                            color = Color.White.copy(alpha = 0.82f),
                            fontSize = 12.5.sp,
                            lineHeight = 16.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        IosAppActionButton(
                            app = hero.app,
                            variant = IosActionButtonVariant.HERO_TRANSLUCENT_BORDERLESS
                        )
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
                .then(
                    if (!highResUrl.isNullOrBlank()) {
                        Modifier.iosLiquidGlassIconRim(
                            shape = ROW_ICON_SHAPE,
                            isDarkTheme = isDark,
                            strokeWidth = 0.85.dp
                        )
                    } else {
                        Modifier
                    }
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
    isSectionVideoEligible: Boolean = false,
    savedPositionFor: (String) -> Long = { 0L },
    onSaveVideoPosition: (String, Long) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    if (events.isEmpty()) return
    val layout = LocalAppWindowLayout.current

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val hPad = if (layout.isTablet) layout.horizontalPadding else 20.dp
        val spacing = if (layout.isTablet) 16.dp else 12.dp
        val cardWidth = if (layout.isTablet) {
            if (maxWidth >= 900.dp) {
                ((maxWidth - hPad * 2 - spacing * 2) / 2.55f).coerceIn(320.dp, 390.dp)
            } else {
                ((maxWidth - hPad * 2 - spacing) / 2.05f).coerceIn(304.dp, 376.dp)
            }
        } else {
            (maxWidth - 40.dp - 12.dp).coerceIn(286.dp, 356.dp)
        }
        val cardHeight = if (layout.isTablet) 322.dp else 304.dp

        val listState = rememberLazyListState()
        val candidateVideoKey by remember(listState, events, isSectionVideoEligible) {
            derivedStateOf {
                if (!isSectionVideoEligible) return@derivedStateOf null
                val info = listState.layoutInfo
                val vpCenter = (info.viewportStartOffset + info.viewportEndOffset) / 2f
                var bestKey: String? = null
                var bestDist = Float.MAX_VALUE
                for (item in info.visibleItemsInfo) {
                    val event = events.getOrNull(item.index) ?: continue
                    if (event.videoUrl.isNullOrBlank()) continue
                    val dist = abs((item.offset + item.size / 2f) - vpCenter)
                    if (dist < bestDist) {
                        bestDist = dist
                        bestKey = "event:${event.app.packageName}:${event.title}"
                    }
                }
                bestKey
            }
        }
        var activeVideoKey by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(isSectionVideoEligible, candidateVideoKey) {
            if (!isSectionVideoEligible || candidateVideoKey == null) {
                activeVideoKey = null
            } else {
                delay(180L)
                activeVideoKey = candidateVideoKey
            }
        }

        LazyRow(
            state = listState,
            flingBehavior = rememberSnapFlingBehavior(lazyListState = listState),
            contentPadding = PaddingValues(
                start = hPad,
                end = hPad,
                top = 10.dp,
                bottom = 24.dp
            ),
            horizontalArrangement = Arrangement.spacedBy(spacing),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(
                items = events,
                key = { it.app.packageName },
                contentType = { "apps-event-card" }
            ) { event ->
                val videoKey = "event:${event.app.packageName}:${event.title}"
                AppsEventCardItem(
                    event = event,
                    cardHeight = cardHeight,
                    isTablet = layout.isTablet,
                    isVideoActive = activeVideoKey == videoKey && !event.videoUrl.isNullOrBlank(),
                    savedPositionMs = savedPositionFor(videoKey),
                    onSaveVideoPosition = { pos -> onSaveVideoPosition(videoKey, pos) },
                    onAppClick = onAppClick,
                    modifier = Modifier.width(cardWidth)
                )
            }
        }
    }
}

@Composable
private fun AppsEventCardItem(
    event: AppsEventCard,
    cardHeight: Dp,
    isTablet: Boolean,
    isVideoActive: Boolean,
    savedPositionMs: Long,
    onSaveVideoPosition: (Long) -> Unit,
    onAppClick: (AppInfo) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalAppColors.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val eyebrowBlue = if (colors.isDark) Color(0xFF0A84FF) else Color(0xFF007AFF)
    val borderColor = if (colors.isDark) Color.White.copy(alpha = 0.09f) else Color.Black.copy(alpha = 0.06f)
    val cleanName = remember(event.app.name) { cleanDisplayName(event.app.name) }
    val artworkAccent = remember(event.artworkBgColorArgb) {
        event.artworkBgColorArgb?.let { Color(it.toInt()) }
    }
    val cardBaseColor = if (artworkAccent != null) {
        remember(artworkAccent) {
            applyAppsEditorialHslGuard(artworkAccent, minL = 0.20f, maxL = 0.38f)
        }
    } else {
        val sampledTone = rememberBottomEdgeColor(
            url = event.artworkUrl,
            fallback = Color(0xFF1A2236)
        )
        remember(sampledTone) {
            applyAppsEditorialHslGuard(sampledTone, minL = 0.20f, maxL = 0.38f)
        }
    }
    val mediaMeltBrush = remember(cardBaseColor) {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.00f to Color.Transparent,
                0.38f to Color.Transparent,
                0.66f to cardBaseColor.copy(alpha = 0.65f),
                0.88f to cardBaseColor.copy(alpha = 0.96f),
                1.00f to cardBaseColor
            )
        )
    }
    val contentStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Content)
    val appNameStyle = LocalTextStyle.current.copy(textDirection = TextDirection.ContentOrLtr)
    val showSubtitle = event.subtitle.isNotBlank() &&
        !event.subtitle.equals(event.title, ignoreCase = true)
    var artLoaded by remember(event.artworkUrl) { mutableStateOf(false) }

    Column(modifier = modifier) {
        Text(
            text = com.ios27.appstore.data.settings.StoreCopyLocalizer
                .localizedEditorialBadge(event.eyebrow)
                .uppercase(Locale.getDefault()),
            color = eyebrowBlue,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = if (isRtl) 0.sp else 0.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(6.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(cardHeight)
                .pressScale(0.98f)
                .iosCardShadow(
                    cornerRadius = 18.dp,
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
                    .clip(APPS_EVENT_CARD_SHAPE_UNIFIED)
                    .background(cardBaseColor)
                    .border(0.5.dp, borderColor, APPS_EVENT_CARD_SHAPE_UNIFIED)
                    .appContextClickable(app = event.app) { onAppClick(event.app) }
            ) {
                // Upper Full-Bleed Media Zone (76% height) with seamless vertical feather melt
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .fillMaxHeight(0.76f)
                        .clipToBounds()
                ) {
                    if (!artLoaded) {
                        TodayColorMatchedShimmerOverlay(
                            baseColor = cardBaseColor,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    if (!event.artworkUrl.isNullOrBlank()) {
                        val context = LocalContext.current
                        val artRequest = remember(event.artworkUrl, context) {
                            ImageRequest.Builder(context)
                                .data(event.artworkUrl)
                                .size(1280, 720)
                                .crossfade(180)
                                .build()
                        }
                        AsyncImage(
                            model = artRequest,
                            contentDescription = event.title,
                            contentScale = ContentScale.Crop,
                            alignment = Alignment.Center,
                            onSuccess = { artLoaded = true },
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        AppsEditorialBackdrop(
                            imageUrl = null,
                            app = event.app,
                            accentColorOverride = cardBaseColor,
                            modifier = Modifier.fillMaxSize()
                        )
                        artLoaded = true
                    }

                    val videoUrl = event.videoUrl
                    if (!videoUrl.isNullOrBlank() && isVideoActive) {
                        TodayCardVideoOverlay(
                            videoUrl = videoUrl,
                            isActive = true,
                            savedPositionMs = savedPositionMs,
                            onSaveVideoState = { pos, _ -> onSaveVideoPosition(pos) },
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(mediaMeltBrush)
                    )
                }

                // Bottom Editorial Copy + Integrated Translucent-Darkened App Strip
                Column(modifier = Modifier.fillMaxSize()) {
                    Spacer(Modifier.weight(1f))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = com.ios27.appstore.data.settings.StoreCopyLocalizer
                                .localizedEditorialBadge(event.badge)
                                .uppercase(Locale.getDefault()),
                            color = Color.White.copy(alpha = 0.78f),
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = if (isRtl) 0.sp else 0.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = event.title,
                            style = contentStyle,
                            color = Color.White,
                            fontSize = if (isTablet) 19.sp else 18.sp,
                            lineHeight = 22.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.2).sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (showSubtitle) {
                            Text(
                                text = event.subtitle,
                                style = contentStyle,
                                color = Color.White.copy(alpha = 0.84f),
                                fontSize = 13.sp,
                                lineHeight = 17.sp,
                                fontWeight = FontWeight.Normal,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(60.dp)
                            .background(Color.Black.copy(alpha = 0.20f))
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SquircleAppIcon(
                            url = event.app.iconUrl,
                            name = cleanName,
                            size = 40.dp
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = cleanName,
                                style = appNameStyle,
                                color = Color.White,
                                fontSize = 14.5.sp,
                                lineHeight = 18.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = CategoryLocalizer.localizedCategoryName(formatAppRowSubtitle(event.app)),
                                style = contentStyle,
                                color = Color.White.copy(alpha = 0.78f),
                                fontSize = 12.sp,
                                lineHeight = 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        IosAppActionButton(
                            app = event.app,
                            variant = IosActionButtonVariant.HERO_TRANSLUCENT_BORDERLESS
                        )
                    }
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
                            .then(
                                if (!iconUrl.isNullOrBlank()) {
                                    Modifier.iosLiquidGlassIconRim(
                                        shape = GIANT_SQUIRCLE_SHAPE,
                                        isDarkTheme = isDark,
                                        strokeWidth = 0.85.dp
                                    )
                                } else {
                                    Modifier
                                }
                            )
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
