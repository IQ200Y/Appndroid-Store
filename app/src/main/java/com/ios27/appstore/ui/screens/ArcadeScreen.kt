package com.ios27.appstore.ui.screens

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ios27.appstore.R
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.EditorialStory
import com.ios27.appstore.data.model.ImmutableList
import com.ios27.appstore.data.model.cleanDisplayName
import com.ios27.appstore.data.model.toImmutableList
import com.ios27.appstore.data.network.NetworkMonitor
import com.ios27.appstore.data.remote.apple.ArcadeShelfKind
import com.ios27.appstore.data.repository.AppRepository
import com.ios27.appstore.data.repository.ArcadeResolvedShelfCache
import com.ios27.appstore.data.repository.ArcadeShelfLoadState
import com.ios27.appstore.data.settings.AppVisibilityManager
import com.ios27.appstore.ui.components.AppsSectionDivider
import com.ios27.appstore.ui.components.CrossfadeAsyncImage
import com.ios27.appstore.ui.components.GetButton
import com.ios27.appstore.ui.components.IosActionButtonVariant
import com.ios27.appstore.ui.components.IosAppActionButton
import com.ios27.appstore.ui.components.CardAmbientAnchor
import com.ios27.appstore.ui.components.IosProgressiveStatusBarBlur
import com.ios27.appstore.ui.components.iosRefinedAppCardSurface
import com.ios27.appstore.ui.components.rememberSubtleCardIconTint
import com.ios27.appstore.ui.components.rememberProgressiveBlurRevealState
import com.ios27.appstore.ui.components.IosPullToRefreshBox
import com.ios27.appstore.ui.components.IosShimmerBox
import com.ios27.appstore.ui.components.IosShimmerGroup
import com.ios27.appstore.ui.components.LocalActiveDownloadsDockState
import com.ios27.appstore.ui.components.OfflineStateView
import com.ios27.appstore.ui.components.SquircleAppIcon
import com.ios27.appstore.ui.components.appContextClickable
import com.ios27.appstore.ui.theme.AppTypography
import com.ios27.appstore.ui.theme.LocalAppColors
import com.ios27.appstore.ui.theme.LocalAppWindowLayout
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import com.ios27.appstore.ui.theme.TabletCenteredContainer
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.delay
import kotlin.math.abs

private val ARCADE_RIBBON_CHIP_SHAPE = RoundedCornerShape(10.dp)
private val ARCADE_CHART_CARD_SHAPE = RoundedCornerShape(22.dp)
private val ARCADE_CATEGORY_TILE_SHAPE = RoundedCornerShape(18.dp)
private val ARCADE_SHOWCASE_SHAPE = RoundedCornerShape(22.dp)
private val ARCADE_VIDEO_CARD_SHAPE = RoundedCornerShape(16.dp)
private val ARCADE_PERK_CARD_SHAPE = RoundedCornerShape(18.dp)
private val ARCADE_EVENT_CARD_SHAPE = RoundedCornerShape(16.dp)
private val ARCADE_FOOTER_CARD_SHAPE = RoundedCornerShape(24.dp)
private val ARCADE_SKELETON_SHAPE = RoundedCornerShape(6.dp)

private val ARCADE_HERO_BLUR_MASK = Brush.verticalGradient(
    colorStops = arrayOf(
        0.00f to Color.Transparent,
        0.46f to Color.Transparent,
        0.68f to Color.Black,
        1.00f to Color.Black
    )
)

private val ARCADE_MARQUEE_EDGE_MASK = Brush.horizontalGradient(
    colorStops = arrayOf(
        0.00f to Color.Transparent,
        0.08f to Color.Black,
        0.92f to Color.Black,
        1.00f to Color.Transparent
    )
)

@Composable
internal fun ArcadeScreenContent(
    repository: AppRepository,
    @Suppress("UNUSED_PARAMETER") catalogSize: Int = 0,
    onOpenApp: (AppInfo) -> Unit,
    onOpenAccount: () -> Unit,
    onOpenShelf: (String) -> Unit,
    @Suppress("UNUSED_PARAMETER") onOpenStory: (EditorialStory) -> Unit = {},
    onOpenSeeAll: (String) -> Unit = {},
    onOpenPerkDetail: (ArcadePerkDetailSeed) -> Unit = {},
    isTabActive: Boolean = true
) {
    val context = LocalContext.current
    val application = context.applicationContext as Application
    val owner = (context.findArcadeActivity() as? ViewModelStoreOwner)
        ?: LocalViewModelStoreOwner.current
        ?: error("No ViewModelStoreOwner available for ArcadeViewModel")
    val viewModelKey = remember(repository) { "arcade-live-v1-${System.identityHashCode(repository)}" }
    val viewModel: ArcadeViewModel = viewModel(
        viewModelStoreOwner = owner,
        key = viewModelKey,
        factory = remember(application, repository) { ArcadeViewModel.factory(application, repository) }
    )

    val uiState by viewModel.uiState.collectAsState()
    val isOnline by NetworkMonitor.isOnline.collectAsState()
    val visibility by AppVisibilityManager.state.collectAsState()
    val layout = LocalAppWindowLayout.current
    val listState = com.ios27.appstore.ui.components.rememberNestedPrefetchLazyListState(3)
    val density = LocalDensity.current
    val screenHaze = rememberHazeState()
    val colors = LocalAppColors.current
    val canvasBackground = if (colors.isDark) Color(0xFF000000) else Color(0xFFFFFFFF)
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val blurThresholdPx = with(density) { 12.dp.toPx() }
    val showStatusBlur by remember(listState, blurThresholdPx) {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > blurThresholdPx
        }
    }
    val statusBlurReveal = rememberProgressiveBlurRevealState(listState)
    val isHeroVisible by remember(listState) {
        derivedStateOf { listState.firstVisibleItemIndex == 0 }
    }

    val visibleHeroes = remember(uiState.heroItems, visibility) {
        visibility.filterDiscoveryBy(uiState.heroItems) { it.app }.toImmutableList()
    }
    val hasFullBleedHero = visibleHeroes.isNotEmpty()

    val view = LocalView.current
    LaunchedEffect(isTabActive, colors.isDark, hasFullBleedHero, showStatusBlur) {
        if (!isTabActive) return@LaunchedEffect
        val window = view.context.findArcadeActivity()?.window ?: return@LaunchedEffect
        val lightIcons = if (hasFullBleedHero && !showStatusBlur) false else !colors.isDark
        WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = lightIcons
    }
    DisposableEffect(colors.isDark) {
        onDispose {
            val window = view.context.findArcadeActivity()?.window ?: return@onDispose
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !colors.isDark
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(canvasBackground)
    ) {
        if (!isOnline && !uiState.hasContent) {
            val offlineTopClearance = statusBarTop + layout.activeTopNavBarClearance + 60.dp
            val offlineBottomClearance = if (!layout.isTablet && !layout.useTopFloatingNavBar) {
                104.dp
            } else {
                navBarBottom + layout.activeBottomNavBarClearance + 24.dp
            }
            OfflineStateView(
                onRetry = { viewModel.refresh() },
                topClearance = offlineTopClearance,
                bottomClearance = offlineBottomClearance
            )
            if (!layout.isTablet) {
                ArcadeLargeHeader(
                    updatesCount = uiState.updatesCount,
                    onOpenAccount = onOpenAccount,
                    lightOnHero = false,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = layout.activeTopNavBarClearance)
                )
            }
        } else {
            val dockState = LocalActiveDownloadsDockState.current
            val dockThresholdPx = with(density) { 84.dp.toPx() }
            val isHeaderScrolledOut by remember(listState, dockThresholdPx) {
                derivedStateOf {
                    listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > dockThresholdPx
                }
            }
            LaunchedEffect(dockState, isHeaderScrolledOut) {
                dockState?.updateTabScrolled(3, isHeaderScrolledOut)
            }

            IosPullToRefreshBox(
                isRefreshing = uiState.isRefreshing,
                onRefresh = { viewModel.refresh() },
                modifier = Modifier.fillMaxSize()
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(
                            if (isTabActive && LocalLiquidGlassConfig.current.cardsAndToolbarsBlurEnabled) {
                                Modifier.hazeSource(screenHaze)
                            } else {
                                Modifier
                            }
                        )
                        .background(canvasBackground),
                    contentPadding = PaddingValues(
                        bottom = if (!layout.isTablet && !layout.useTopFloatingNavBar) {
                            136.dp
                        } else {
                            navBarBottom + layout.activeBottomNavBarClearance
                        }
                    )
                ) {
                    // 1. Edge-to-Edge Full-Bleed Hero Carousel on Phone, iPad-style multi-card peeking carousel with top clearance on Tablet
                    if (hasFullBleedHero) {
                        item(key = "arcade-hero-carousel", contentType = "arcade-hero") {
                            if (layout.isTablet) {
                                TabletCenteredContainer {
                                    ArcadeTabletHeroCarousel(
                                        heroes = visibleHeroes,
                                        isLandscape = layout.formFactor == com.ios27.appstore.ui.theme.AppFormFactor.TABLET_LANDSCAPE,
                                        horizontalPadding = layout.horizontalPadding,
                                        topClearance = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() +
                                            layout.activeTopNavBarClearance,
                                        isVideoActive = isTabActive && isHeroVisible && LocalLiquidGlassConfig.current.allowFeedAutoplayVideos,
                                        surfaceBg = canvasBackground,
                                        onOpenApp = onOpenApp
                                    )
                                }
                            } else {
                                ArcadeFullBleedHeroCarousel(
                                    heroes = visibleHeroes,
                                    updatesCount = uiState.updatesCount,
                                    showInlineHeader = !layout.isTablet,
                                    isVideoActive = isTabActive && isHeroVisible && LocalLiquidGlassConfig.current.allowFeedAutoplayVideos,
                                    surfaceBg = canvasBackground,
                                    onOpenAccount = onOpenAccount,
                                    onOpenApp = onOpenApp
                                )
                            }
                        }
                    } else if (!layout.isTablet) {
                        item(key = "arcade-plain-header", contentType = "arcade-header") {
                            ArcadeLargeHeader(
                                updatesCount = uiState.updatesCount,
                                onOpenAccount = onOpenAccount,
                                lightOnHero = false,
                                modifier = Modifier.padding(top = layout.activeTopNavBarClearance)
                            )
                        }
                    }

                    // 2. Compact Borderless Top Category Ribbon Pills
                    if (uiState.ribbonPills.isNotEmpty()) {
                        item(key = "arcade-ribbon-pills", contentType = "arcade-ribbon") {
                            TabletCenteredContainer {
                                Column {
                                    Spacer(Modifier.height(14.dp))
                                    ArcadeRibbonPillsRow(
                                        pills = uiState.ribbonPills,
                                        horizontalPadding = layout.horizontalPadding,
                                        onPillClick = { pill -> onOpenShelf(pill.feedKey) }
                                    )
                                    Spacer(Modifier.height(10.dp))
                                }
                            }
                        }
                    }

                    // 3. Initial Loading Skeleton
                    if (uiState.isLoading && !uiState.hasContent) {
                        item(key = "arcade-initial-skeleton", contentType = "arcade-skeleton") {
                            TabletCenteredContainer {
                                ArcadeInitialLoadingSkeleton(horizontalPadding = layout.horizontalPadding)
                            }
                        }
                    } else if (uiState.hasError && !uiState.hasContent) {
                        item(key = "arcade-error", contentType = "arcade-error") {
                            ArcadeErrorState(onRetry = { viewModel.retry() })
                        }
                    } else {
                        // 4. All Live Apple Arcade Shelves in Exact Vertical Order
                        itemsIndexed(
                            items = uiState.shelves,
                            key = { _, shelf -> "arcade-shelf-${shelf.id}" },
                            contentType = { _, shelf -> "arcade-${shelf.kind.name}-${shelf.loadState.name}" }
                        ) { _, shelf ->
                            LaunchedEffect(shelf.id, shelf.loadState) {
                                viewModel.onShelfApproachingViewport(shelf.id)
                            }

                            TabletCenteredContainer {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    when {
                                        shelf.kind == ArcadeShelfKind.PERKS_BRICKS && shelf.perkCards.isNotEmpty() -> {
                                            AppsSectionDivider()
                                            Spacer(Modifier.height(14.dp))
                                            ArcadeShelfHeader(
                                                title = shelf.title,
                                                subtitle = shelf.subtitle,
                                                horizontalPadding = layout.horizontalPadding,
                                                showChevron = false,
                                                onClick = null
                                            )
                                            Spacer(Modifier.height(10.dp))
                                            ArcadePerksCarousel(
                                                perks = shelf.perkCards,
                                                horizontalPadding = layout.horizontalPadding,
                                                onPerkClick = { perk ->
                                                    onOpenPerkDetail(
                                                        ArcadePerkDetailSeed(
                                                            id = perk.id,
                                                            title = perk.title,
                                                            artworkUrl = perk.artworkUrl,
                                                            bgColorArgb = perk.bgColorArgb,
                                                            pageUrl = perk.pageUrl
                                                        )
                                                    )
                                                }
                                            )
                                            Spacer(Modifier.height(18.dp))
                                        }

                                        shelf.kind == ArcadeShelfKind.CATEGORY_BRICKS && shelf.categoryTiles.isNotEmpty() -> {
                                            AppsSectionDivider()
                                            Spacer(Modifier.height(14.dp))
                                            ArcadeShelfHeader(
                                                title = shelf.title,
                                                subtitle = shelf.subtitle,
                                                horizontalPadding = layout.horizontalPadding,
                                                showChevron = false,
                                                onClick = null
                                            )
                                            Spacer(Modifier.height(10.dp))
                                            ArcadeCategoryTilesRow(
                                                tiles = shelf.categoryTiles,
                                                horizontalPadding = layout.horizontalPadding,
                                                onTileClick = { tile -> onOpenShelf(tile.feedKey) }
                                            )
                                            Spacer(Modifier.height(18.dp))
                                        }

                                        shelf.kind == ArcadeShelfKind.SHOWCASE && shelf.showcase != null -> {
                                            val sc = shelf.showcase
                                            val visibleSc = remember(sc, visibility) {
                                                visibility.filterDiscovery(listOf(sc.app)).firstOrNull()
                                            }
                                            if (visibleSc != null) {
                                                val showcaseItemKey = "arcade-shelf-${shelf.id}"
                                                val isShowcaseInViewport by remember(listState, showcaseItemKey) {
                                                    derivedStateOf {
                                                        listState.layoutInfo.visibleItemsInfo.any { it.key == showcaseItemKey }
                                                    }
                                                }
                                                var isShowcaseVideoActive by remember(showcaseItemKey) { mutableStateOf(false) }
                                                LaunchedEffect(isTabActive, isShowcaseInViewport, listState.isScrollInProgress) {
                                                    if (!isTabActive || !isShowcaseInViewport) {
                                                        isShowcaseVideoActive = false
                                                    } else if (!listState.isScrollInProgress) {
                                                        delay(220L)
                                                        isShowcaseVideoActive = true
                                                    }
                                                }
                                                AppsSectionDivider()
                                                Spacer(Modifier.height(18.dp))
                                                ArcadeShowcaseCard(
                                                    showcase = sc,
                                                    isVideoActive = isShowcaseVideoActive && LocalLiquidGlassConfig.current.allowFeedAutoplayVideos,
                                                    horizontalPadding = layout.horizontalPadding,
                                                    onOpenApp = onOpenApp
                                                )
                                                Spacer(Modifier.height(20.dp))
                                            }
                                        }

                                        shelf.kind == ArcadeShelfKind.VERTICAL_CHART && shelf.loadState == ArcadeShelfLoadState.RESOLVED -> {
                                            val chartApps = remember(shelf.apps, visibility) {
                                                visibility.filterDiscovery(shelf.apps).toImmutableList()
                                            }
                                            if (chartApps.isNotEmpty()) {
                                                AppsSectionDivider()
                                                Spacer(Modifier.height(14.dp))
                                                ArcadeShelfHeader(
                                                    title = shelf.title,
                                                    subtitle = shelf.subtitle,
                                                    horizontalPadding = layout.horizontalPadding,
                                                    showChevron = true,
                                                    onClick = { onOpenShelf(ArcadeResolvedShelfCache.feedKeyFor(shelf.id)) }
                                                )
                                                Spacer(Modifier.height(10.dp))
                                                ArcadeVerticalNumberedChartRow(
                                                    apps = chartApps,
                                                    horizontalPadding = layout.horizontalPadding,
                                                    onOpenApp = onOpenApp
                                                )
                                                Spacer(Modifier.height(18.dp))
                                            }
                                        }

                                        shelf.kind == ArcadeShelfKind.TRAILER_CARDS && shelf.loadState == ArcadeShelfLoadState.RESOLVED -> {
                                            val visibleTrailers = remember(shelf.trailers, visibility) {
                                                visibility.filterDiscoveryBy(shelf.trailers) { it.app }.toImmutableList()
                                            }
                                            if (visibleTrailers.isNotEmpty()) {
                                                AppsSectionDivider()
                                                Spacer(Modifier.height(14.dp))
                                                ArcadeShelfHeader(
                                                    title = shelf.title,
                                                    subtitle = shelf.subtitle,
                                                    horizontalPadding = layout.horizontalPadding,
                                                    showChevron = true,
                                                    onClick = { onOpenShelf(ArcadeResolvedShelfCache.feedKeyFor(shelf.id)) }
                                                )
                                                Spacer(Modifier.height(10.dp))
                                                ArcadeGameplayVideoCarousel(
                                                    trailers = visibleTrailers,
                                                    isTabActive = isTabActive,
                                                    horizontalPadding = layout.horizontalPadding,
                                                    onOpenApp = onOpenApp
                                                )
                                                Spacer(Modifier.height(18.dp))
                                            }
                                        }

                                        shelf.kind == ArcadeShelfKind.EVENTS && shelf.loadState == ArcadeShelfLoadState.RESOLVED -> {
                                            val visibleEvents = remember(shelf.events, visibility) {
                                                visibility.filterDiscoveryBy(shelf.events) { it.app }.toImmutableList()
                                            }
                                            if (visibleEvents.isNotEmpty()) {
                                                AppsSectionDivider()
                                                Spacer(Modifier.height(14.dp))
                                                ArcadeShelfHeader(
                                                    title = shelf.title,
                                                    subtitle = shelf.subtitle,
                                                    horizontalPadding = layout.horizontalPadding,
                                                    showChevron = false,
                                                    onClick = null
                                                )
                                                Spacer(Modifier.height(10.dp))
                                                ArcadeEventsCarousel(
                                                    events = visibleEvents,
                                                    horizontalPadding = layout.horizontalPadding,
                                                    onOpenApp = onOpenApp
                                                )
                                                Spacer(Modifier.height(18.dp))
                                            }
                                        }

                                        shelf.loadState == ArcadeShelfLoadState.RESOLVED -> {
                                            val visibleApps = remember(shelf.apps, visibility) {
                                                visibility.filterDiscovery(shelf.apps).toImmutableList()
                                            }
                                            if (visibleApps.isNotEmpty()) {
                                                AppsSectionDivider()
                                                Spacer(Modifier.height(14.dp))
                                                ArcadeShelfHeader(
                                                    title = shelf.title,
                                                    subtitle = shelf.subtitle,
                                                    horizontalPadding = layout.horizontalPadding,
                                                    showChevron = true,
                                                    onClick = { onOpenShelf(ArcadeResolvedShelfCache.feedKeyFor(shelf.id)) }
                                                )
                                                Spacer(Modifier.height(6.dp))
                                                ArcadeThreeRowPagedShelf(
                                                    apps = visibleApps,
                                                    horizontalPadding = layout.horizontalPadding,
                                                    onOpenApp = onOpenApp
                                                )
                                                Spacer(Modifier.height(18.dp))
                                            }
                                        }

                                        shelf.kind != ArcadeShelfKind.SHOWCASE -> {
                                            AppsSectionDivider()
                                            Spacer(Modifier.height(14.dp))
                                            ArcadeShelfHeader(
                                                title = shelf.title,
                                                subtitle = shelf.subtitle,
                                                horizontalPadding = layout.horizontalPadding,
                                                showChevron = false,
                                                onClick = null
                                            )
                                            Spacer(Modifier.height(8.dp))
                                            ArcadeShelfSkeletonRows(horizontalPadding = layout.horizontalPadding)
                                            Spacer(Modifier.height(18.dp))
                                        }
                                    }
                                }
                            }
                        }

                        // 5. Bottom Animated Two-Row Icon Marquee Card + "See All Games" Button
                        uiState.footer?.let { footer ->
                            item(key = "arcade-footer-marquee", contentType = "arcade-footer") {
                                TabletCenteredContainer {
                                    Column {
                                        AppsSectionDivider()
                                        Spacer(Modifier.height(18.dp))
                                        ArcadeFooterMarqueeCard(
                                            footer = footer,
                                            horizontalPadding = layout.horizontalPadding,
                                            onSeeAllClick = { onOpenSeeAll(footer.seeAllUrl) }
                                        )
                                        Spacer(Modifier.height(24.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (statusBlurReveal.isVisible) {
            IosProgressiveStatusBarBlur(
                hazeState = screenHaze,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .graphicsLayer { alpha = statusBlurReveal.alpha },
                extraHeightBelowStatusBar = if (layout.isTablet) 74.dp else 18.dp
            )
        }
    }
}

@Composable
private fun ArcadeLargeHeader(
    @Suppress("UNUSED_PARAMETER") updatesCount: Int,
    @Suppress("UNUSED_PARAMETER") onOpenAccount: () -> Unit,
    lightOnHero: Boolean,
    modifier: Modifier = Modifier
) {
    val dockState = LocalActiveDownloadsDockState.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(top = 10.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.tab_arcade),
            style = AppTypography.largeTitle,
            color = if (lightOnHero) Color.White else MaterialTheme.colorScheme.onSurface,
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

@Composable
private fun ArcadeTabletHeroCarousel(
    heroes: ImmutableList<ArcadeHeroUiModel>,
    isLandscape: Boolean,
    horizontalPadding: Dp,
    topClearance: Dp,
    isVideoActive: Boolean,
    surfaceBg: Color,
    onOpenApp: (AppInfo) -> Unit
) {
    val rowState = rememberLazyListState()
    val snap = rememberSnapFlingBehavior(lazyListState = rowState)
    val cardWidth = if (isLandscape) 620.dp else 540.dp
    val settledIndex by remember(rowState) {
        derivedStateOf { rowState.firstVisibleItemIndex }
    }

    LazyRow(
        state = rowState,
        flingBehavior = snap,
        contentPadding = PaddingValues(
            start = horizontalPadding,
            end = horizontalPadding,
            top = topClearance + 8.dp,
            bottom = 6.dp
        ),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        itemsIndexed(
            items = heroes,
            key = { _, h -> "arcade-tablet-hero-${h.id}-${h.app.packageName}" },
            contentType = { _, _ -> "arcade-tablet-hero" }
        ) { idx, hero ->
            Box(
                modifier = Modifier
                    .width(cardWidth)
                    .height(420.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .clipToBounds()
            ) {
                ArcadeHeroSlide(
                    hero = hero,
                    isVideoActive = isVideoActive && idx == settledIndex,
                    surfaceBg = surfaceBg,
                    onOpenApp = onOpenApp
                )
            }
        }
    }
}

/**
 * Edge-to-edge full-bleed top Hero Carousel (`height = 490.dp`) with Apple's `1080x1920`
 * `portraitVideo`, seamless color-matched progressive blur lower third (ZERO bottom slab,
 * ZERO divider, ZERO button border), centered editorial text, bottom lockup row, and pager dots.
 */
@Composable
private fun ArcadeFullBleedHeroCarousel(
    heroes: ImmutableList<ArcadeHeroUiModel>,
    updatesCount: Int,
    showInlineHeader: Boolean,
    isVideoActive: Boolean,
    surfaceBg: Color,
    onOpenAccount: () -> Unit,
    onOpenApp: (AppInfo) -> Unit
) {
    val pagerState = rememberPagerState(pageCount = { heroes.size })

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(490.dp)
            .clipToBounds()
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxSize()
                .clipToBounds()
        ) { page ->
            val hero = heroes[page]
            val shouldPlay = isVideoActive && pagerState.settledPage == page
            ArcadeHeroSlide(
                hero = hero,
                isVideoActive = shouldPlay,
                surfaceBg = surfaceBg,
                onOpenApp = onOpenApp
            )
        }

        // Top subtle scrim for header readability over bright videos
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(110.dp)
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to Color.Black.copy(alpha = 0.42f),
                            1.0f to Color.Transparent
                        )
                    )
                )
        )

        if (showInlineHeader) {
            ArcadeLargeHeader(
                updatesCount = updatesCount,
                onOpenAccount = onOpenAccount,
                lightOnHero = true,
                modifier = Modifier.align(Alignment.TopCenter)
            )
        }

        // Centered subtle pager dots at bottom
        if (heroes.size > 1) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(heroes.size) { idx ->
                    val selected = pagerState.currentPage == idx
                    Box(
                        modifier = Modifier
                            .size(if (selected) 7.dp else 5.5.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = if (selected) 0.95f else 0.38f))
                    )
                }
            }
        }
    }
}

@Composable
private fun ArcadeHeroSlide(
    hero: ArcadeHeroUiModel,
    isVideoActive: Boolean,
    surfaceBg: Color,
    onOpenApp: (AppInfo) -> Unit
) {
    val baseColor = remember(hero.bgColorArgb) {
        val raw = hero.bgColorArgb?.let { Color(it.toInt()) } ?: Color(0xFF141B29)
        if (raw.luminance() > 0.55f) Color(0xFF141B29) else raw
    }
    var firstFrameRendered by remember(hero.videoUrl) { mutableStateOf(false) }
    val posterAlpha by animateFloatAsState(
        targetValue = if (hero.videoUrl.isNotBlank() && firstFrameRendered && isVideoActive) 0f else 1f,
        animationSpec = tween(180),
        label = "arcadeHeroPosterAlpha"
    )
    val meltScrim = remember(baseColor, surfaceBg) {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.00f to Color.Transparent,
                0.44f to Color.Transparent,
                0.62f to baseColor.copy(alpha = 0.52f),
                0.80f to baseColor.copy(alpha = 0.88f),
                0.96f to baseColor.copy(alpha = 0.96f),
                1.00f to surfaceBg
            )
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .background(baseColor)
            .appContextClickable(app = hero.app, onClick = { onOpenApp(hero.app) })
    ) {
        // Layer 1: Poster base
        if (hero.previewArtworkUrl.isNotBlank() && posterAlpha > 0f) {
            CrossfadeAsyncImage(
                url = hero.previewArtworkUrl,
                contentDescription = hero.title,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(posterAlpha),
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                showShimmer = false,
                filterQuality = FilterQuality.Medium,
                targetWidth = 420.dp,
                targetHeight = 490.dp,
                opaque = true
            )
            // Layer 2: Progressive blurred lower half for static poster (pre-blurred cached decode)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                LocalLiquidGlassConfig.current.cardsAndToolbarsBlurEnabled
            ) {
                CrossfadeAsyncImage(
                    url = hero.previewArtworkUrl,
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(posterAlpha)
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        .drawWithContent {
                            drawContent()
                            drawRect(brush = ARCADE_HERO_BLUR_MASK, blendMode = BlendMode.DstIn)
                        },
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopCenter,
                    showShimmer = false,
                    filterQuality = FilterQuality.Low,
                    targetWidth = 180.dp,
                    targetHeight = 220.dp,
                    blurRadius = 24.dp,
                    opaque = true
                )
            }
        }

        // Live muted looping 1080x1920 portrait video (TextureView + HD HLS start, strictly clipped)
        if (LocalLiquidGlassConfig.current.allowFeedAutoplayVideos && hero.videoUrl.isNotBlank()) {
            ArcadeAutoPlayVideoOverlay(
                videoUrl = hero.videoUrl,
                isActive = isVideoActive,
                resizeMode = ArcadeVideoResizeMode.ZOOM,
                onFirstFrameRendered = { firstFrameRendered = true },
                modifier = Modifier.fillMaxSize()
            )
        }

        // Layer 3: Seamless color-matched melt (ZERO bottom box, ZERO divider!)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(meltScrim)
        )

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (hero.badgeText.isNotBlank()) {
                Text(
                    text = hero.badgeText.uppercase(),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.5.sp
                    ),
                    color = Color.White.copy(alpha = 0.82f),
                    textAlign = TextAlign.Center,
                    maxLines = 1
                )
                Spacer(Modifier.height(4.dp))
            }
            Text(
                text = hero.title,
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontSize = 24.sp,
                    lineHeight = 28.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.sp,
                    textDirection = TextDirection.ContentOrLtr
                ),
                color = Color.White,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (hero.subtitle.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = hero.subtitle,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 14.sp,
                        lineHeight = 19.sp,
                        letterSpacing = 0.sp,
                        textDirection = TextDirection.Content
                    ),
                    color = Color.White.copy(alpha = 0.86f),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(16.dp))

            // Unified bottom app lockup sitting directly on the seamless color melt (NO box, NO divider, NO button border!)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SquircleAppIcon(
                    url = hero.app.iconUrl,
                    name = cleanDisplayName(hero.app.name),
                    size = 46.dp
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = cleanDisplayName(hero.app.name),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.sp,
                            textDirection = TextDirection.ContentOrLtr
                        ),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(1.dp))
                    Text(
                        text = hero.app.summary,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 13.sp,
                            letterSpacing = 0.sp,
                            textDirection = TextDirection.Content
                        ),
                        color = Color.White.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(10.dp))
                key(hero.app.packageName, hero.app.isFree, hero.app.formattedPrice) {
                    IosAppActionButton(
                        app = hero.app,
                        variant = IosActionButtonVariant.HERO_TRANSLUCENT_BORDERLESS,
                        compact = true
                    )
                }
            }
        }
    }
}

@Composable
private fun ArcadeRibbonPillsRow(
    pills: ImmutableList<ArcadeRibbonPillUiModel>,
    horizontalPadding: Dp,
    onPillClick: (ArcadeRibbonPillUiModel) -> Unit
) {
    val colors = LocalAppColors.current
    val chipBg = if (colors.isDark) Color(0xFF1C1C1E) else Color(0xFFF2F2F7)
    val labelColor = MaterialTheme.colorScheme.onSurface

    LazyRow(
        contentPadding = PaddingValues(horizontal = horizontalPadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(items = pills, key = { "arcade-pill-${it.id}" }, contentType = { "arcade-pill" }) { pill ->
            Row(
                modifier = Modifier
                    .wrapContentWidth(unbounded = false)
                    .clip(ARCADE_RIBBON_CHIP_SHAPE)
                    .background(chipBg)
                    .clickable { onPillClick(pill) }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (pill.iconUrl.isNotBlank()) {
                    CrossfadeAsyncImage(
                        url = pill.iconUrl,
                        contentDescription = null,
                        targetWidth = 20.dp,
                        targetHeight = 20.dp,
                        modifier = Modifier.size(20.dp),
                        contentScale = ContentScale.Fit,
                        showShimmer = false,
                        filterQuality = FilterQuality.Medium
                    )
                }
                Text(
                    text = pill.title,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.sp
                    ),
                    color = labelColor,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Visible
                )
            }
        }
    }
}

@Composable
private fun ArcadeShelfHeader(
    title: String,
    subtitle: String,
    horizontalPadding: Dp,
    showChevron: Boolean,
    onClick: (() -> Unit)?
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = horizontalPadding, vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                modifier = Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 21.sp,
                    lineHeight = 26.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.sp
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (showChevron) {
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                )
            }
        }
        if (subtitle.isNotBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 14.sp,
                    letterSpacing = 0.sp
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}

@Composable
private fun ArcadeVerticalNumberedChartRow(
    apps: ImmutableList<AppInfo>,
    horizontalPadding: Dp,
    onOpenApp: (AppInfo) -> Unit
) {
    val colors = LocalAppColors.current

    LazyRow(
        contentPadding = PaddingValues(horizontal = horizontalPadding),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        itemsIndexed(items = apps, key = { _, app -> "arcade-chart-${app.packageName}" }, contentType = { _, _ -> "arcade-chart" }) { index, app ->
            val iconTint = rememberSubtleCardIconTint(iconUrl = app.iconUrl, isDark = colors.isDark)
            Box(
                modifier = Modifier
                    .width(166.dp)
                    .height(228.dp)
                    .iosRefinedAppCardSurface(
                        shape = ARCADE_CHART_CARD_SHAPE,
                        isDark = colors.isDark,
                        ambientTint = iconTint,
                        ambientAnchor = CardAmbientAnchor.CENTER_UPPER,
                        ambientStrength = 1.0f
                    )
                    .appContextClickable(app = app, onClick = { onOpenApp(app) })
            ) {
                Text(
                    text = "${index + 1}",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (colors.isDark) 0.52f else 0.48f),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 14.dp, top = 12.dp)
                )

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Spacer(Modifier.height(10.dp))
                    Box(
                        modifier = if (colors.isDark) {
                            Modifier.shadow(
                                elevation = 8.dp,
                                shape = RoundedCornerShape(16.dp),
                                clip = false,
                                ambientColor = Color.Black.copy(alpha = 0.55f),
                                spotColor = Color.Black.copy(alpha = 0.55f)
                            )
                        } else {
                            Modifier
                        }
                    ) {
                        SquircleAppIcon(
                            url = app.iconUrl,
                            name = cleanDisplayName(app.name),
                            size = 68.dp
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = cleanDisplayName(app.name),
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.sp,
                            textDirection = TextDirection.ContentOrLtr
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = app.summary,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 12.sp,
                            letterSpacing = 0.sp,
                            textDirection = TextDirection.Content
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.80f),
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(12.dp))
                    key(app.packageName, app.isFree, app.formattedPrice) {
                        GetButton(
                            app = app,
                            compact = true,
                            modifier = Modifier.widthIn(max = 138.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ArcadeThreeRowPagedShelf(
    apps: ImmutableList<AppInfo>,
    horizontalPadding: Dp,
    onOpenApp: (AppInfo) -> Unit
) {
    val columns = remember(apps) { apps.chunked(3) }
    val rowState = rememberLazyListState()
    val snap = rememberSnapFlingBehavior(lazyListState = rowState)

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val colWidth = (maxWidth - horizontalPadding * 2 - 12.dp).coerceIn(272.dp, 360.dp)
        LazyRow(
            state = rowState,
            flingBehavior = snap,
            contentPadding = PaddingValues(horizontal = horizontalPadding),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            itemsIndexed(
                items = columns,
                key = { idx, col -> "arcade-col-$idx-${col.firstOrNull()?.packageName}" },
                contentType = { _, _ -> "arcade-col" }
            ) { _, colApps ->
                Column(modifier = Modifier.width(colWidth)) {
                    colApps.forEachIndexed { rIdx, app ->
                        key(app.packageName) {
                            ArcadeLockupRow(app = app, onOpenApp = onOpenApp)
                        }
                        if (rIdx < colApps.lastIndex) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 74.dp)
                                    .height(0.5.dp)
                                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ArcadeLockupRow(
    app: AppInfo,
    onOpenApp: (AppInfo) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .appContextClickable(app = app, onClick = { onOpenApp(app) })
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SquircleAppIcon(
            url = app.iconUrl,
            name = cleanDisplayName(app.name),
            size = 60.dp
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = cleanDisplayName(app.name),
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.sp,
                    textDirection = TextDirection.ContentOrLtr
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = app.summary,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 12.5.sp,
                    letterSpacing = 0.sp,
                    textDirection = TextDirection.Content
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(10.dp))
        key(app.packageName, app.isFree, app.formattedPrice) {
            GetButton(app = app, compact = true)
        }
    }
}

@Composable
private fun ArcadeCategoryTilesRow(
    tiles: ImmutableList<ArcadeCategoryTileUiModel>,
    horizontalPadding: Dp,
    onTileClick: (ArcadeCategoryTileUiModel) -> Unit
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = horizontalPadding),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(items = tiles, key = { "arcade-cat-${it.id}" }, contentType = { "arcade-cat" }) { tile ->
            val bg = tile.bgColorArgb?.let { Color(it.toInt()) } ?: Color(0xFF2C2C2E)
            Box(
                modifier = Modifier
                    .width(184.dp)
                    .height(106.dp)
                    .clip(ARCADE_CATEGORY_TILE_SHAPE)
                    .background(bg)
                    .clickable { onTileClick(tile) }
            ) {
                if (tile.artworkUrl.isNotBlank()) {
                    CrossfadeAsyncImage(
                        url = tile.artworkUrl,
                        contentDescription = tile.title,
                        targetWidth = 184.dp,
                        targetHeight = 106.dp,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                        showShimmer = false,
                        filterQuality = FilterQuality.Medium
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0.0f to Color.Transparent,
                                    0.55f to Color.Transparent,
                                    1.0f to Color.Black.copy(alpha = 0.45f)
                                )
                            )
                        )
                )
                Text(
                    text = tile.title,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.sp
                    ),
                    color = Color.White,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Visible,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                )
            }
        }
    }
}

@Composable
private fun ArcadeShowcaseCard(
    showcase: ArcadeShowcaseUiModel,
    isVideoActive: Boolean,
    horizontalPadding: Dp,
    onOpenApp: (AppInfo) -> Unit
) {
    val bg = remember(showcase.bgColorArgb) {
        val raw = showcase.bgColorArgb?.let { Color(it.toInt()) } ?: Color(0xFF141B29)
        if (raw.luminance() > 0.55f) Color(0xFF141B29) else raw
    }
    var firstFrameRendered by remember(showcase.videoUrl) { mutableStateOf(false) }
    val posterAlpha by animateFloatAsState(
        targetValue = if (showcase.videoUrl.isNotBlank() && firstFrameRendered && isVideoActive) 0f else 1f,
        animationSpec = tween(180),
        label = "arcadeShowcasePosterAlpha"
    )
    val scrim = remember(bg) {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.00f to Color.Transparent,
                0.45f to Color.Transparent,
                0.74f to bg.copy(alpha = 0.72f),
                1.00f to bg.copy(alpha = 0.96f)
            )
        )
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding)
            .height(460.dp)
            .clip(ARCADE_SHOWCASE_SHAPE)
            .background(bg)
            .appContextClickable(app = showcase.app, onClick = { onOpenApp(showcase.app) })
    ) {
        if (showcase.previewArtworkUrl.isNotBlank() && posterAlpha > 0f) {
            CrossfadeAsyncImage(
                url = showcase.previewArtworkUrl,
                contentDescription = showcase.title,
                targetWidth = 460.dp,
                targetHeight = 460.dp,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(posterAlpha),
                contentScale = ContentScale.Crop,
                showShimmer = false,
                filterQuality = FilterQuality.Medium
            )
        }
        if (LocalLiquidGlassConfig.current.allowFeedAutoplayVideos && showcase.videoUrl.isNotBlank()) {
            ArcadeAutoPlayVideoOverlay(
                videoUrl = showcase.videoUrl,
                isActive = isVideoActive,
                resizeMode = ArcadeVideoResizeMode.ZOOM,
                onFirstFrameRendered = { firstFrameRendered = true },
                modifier = Modifier.fillMaxSize()
            )
        }
        Box(modifier = Modifier.fillMaxSize().background(scrim))

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (showcase.badge.isNotBlank()) {
                Text(
                    text = showcase.badge.uppercase(),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.5.sp
                    ),
                    color = Color.White.copy(alpha = 0.82f),
                    maxLines = 1
                )
                Spacer(Modifier.height(4.dp))
            }
            Text(
                text = showcase.title,
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.sp,
                    textDirection = TextDirection.ContentOrLtr
                ),
                color = Color.White,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (showcase.subtitle.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = showcase.subtitle,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 14.sp,
                        letterSpacing = 0.sp,
                        textDirection = TextDirection.Content
                    ),
                    color = Color.White.copy(alpha = 0.86f),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(14.dp))
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.22f))
                    .clickable { onOpenApp(showcase.app) }
                    .padding(horizontal = 20.dp, vertical = 8.dp)
            ) {
                Text(
                    text = showcase.ctaLabel,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = Color.White
                )
            }
        }
    }
}

/**
 * Horizontal `16:9` gameplay video shelf (`Finish in a Weekend`, `Game With Fame`).
 * Auto-plays muted ONLY for the single most-centered visible card in the viewport.
 */
@Composable
private fun ArcadeGameplayVideoCarousel(
    trailers: ImmutableList<ArcadeTrailerUiModel>,
    isTabActive: Boolean,
    horizontalPadding: Dp,
    onOpenApp: (AppInfo) -> Unit
) {
    val rowState = rememberLazyListState()
    val snap = rememberSnapFlingBehavior(lazyListState = rowState)
    val centeredIndex by remember(rowState) {
        derivedStateOf {
            val info = rowState.layoutInfo
            val vpCenter = (info.viewportStartOffset + info.viewportEndOffset) / 2
            info.visibleItemsInfo.minByOrNull { item ->
                abs((item.offset + item.size / 2) - vpCenter)
            }?.index ?: -1
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val cardWidth = (maxWidth - 48.dp).coerceIn(280.dp, 380.dp)
        LazyRow(
            state = rowState,
            flingBehavior = snap,
            contentPadding = PaddingValues(horizontal = horizontalPadding),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            itemsIndexed(
                items = trailers,
                key = { _, tr -> "arcade-tr-${tr.app.packageName}" },
                contentType = { _, _ -> "arcade-trailer" }
            ) { idx, tr ->
                val isPlaying = isTabActive && idx == centeredIndex
                val bg = tr.bgColorArgb?.let { Color(it.toInt()) } ?: Color(0xFF1C1C1E)
                var firstFrame by remember(tr.videoUrl) { mutableStateOf(false) }
                val posterAlpha by animateFloatAsState(
                    targetValue = if (tr.videoUrl.isNotBlank() && firstFrame && isPlaying) 0f else 1f,
                    animationSpec = tween(180),
                    label = "trailerPosterAlpha"
                )

                Column(
                    modifier = Modifier
                        .width(cardWidth)
                        .appContextClickable(app = tr.app, onClick = { onOpenApp(tr.app) })
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .clip(ARCADE_VIDEO_CARD_SHAPE)
                            .clipToBounds()
                            .background(bg)
                    ) {
                        if (tr.previewArtworkUrl.isNotBlank() && posterAlpha > 0f) {
                            CrossfadeAsyncImage(
                                url = tr.previewArtworkUrl,
                                contentDescription = cleanDisplayName(tr.app.name),
                                targetWidth = cardWidth,
                                targetHeight = 220.dp,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .alpha(posterAlpha),
                                contentScale = ContentScale.Crop,
                                showShimmer = false,
                                filterQuality = FilterQuality.Medium
                            )
                        }
                        if (tr.videoUrl.isNotBlank() && isPlaying) {
                            ArcadeAutoPlayVideoOverlay(
                                videoUrl = tr.videoUrl,
                                isActive = true,
                                resizeMode = ArcadeVideoResizeMode.ZOOM,
                                onFirstFrameRendered = { firstFrame = true },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SquircleAppIcon(
                            url = tr.app.iconUrl,
                            name = cleanDisplayName(tr.app.name),
                            size = 48.dp
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = cleanDisplayName(tr.app.name),
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 0.sp,
                                    textDirection = TextDirection.ContentOrLtr
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = tr.app.summary,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = 12.5.sp,
                                    letterSpacing = 0.sp,
                                    textDirection = TextDirection.Content
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        key(tr.app.packageName, tr.app.isFree, tr.app.formattedPrice) {
                            GetButton(app = tr.app, compact = true)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ArcadeEventsCarousel(
    events: ImmutableList<ArcadeEventUiModel>,
    horizontalPadding: Dp,
    onOpenApp: (AppInfo) -> Unit
) {
    val colors = LocalAppColors.current
    val cardBg = if (colors.isDark) Color(0xFF1C1C1E) else Color(0xFFF2F2F7)
    val rowState = rememberLazyListState()
    val snap = rememberSnapFlingBehavior(lazyListState = rowState)

    LazyRow(
        state = rowState,
        flingBehavior = snap,
        contentPadding = PaddingValues(horizontal = horizontalPadding),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(items = events, key = { "arcade-ev-${it.id}" }, contentType = { "arcade-event" }) { ev ->
            Column(
                modifier = Modifier
                    .width(296.dp)
                    .clip(ARCADE_EVENT_CARD_SHAPE)
                    .background(cardBg)
                    .appContextClickable(app = ev.app, onClick = { onOpenApp(ev.app) })
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .background(ev.bgColorArgb?.let { Color(it.toInt()) } ?: Color(0xFF2C2C2E))
                ) {
                    CrossfadeAsyncImage(
                        url = ev.artworkUrl,
                        contentDescription = ev.title,
                        targetWidth = 296.dp,
                        targetHeight = 168.dp,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                        showShimmer = false,
                        filterQuality = FilterQuality.Medium
                    )
                }
                Column(modifier = Modifier.padding(12.dp)) {
                    val headerText = ev.badge.ifBlank { ev.formattedDate }
                    if (headerText.isNotBlank()) {
                        Text(
                            text = headerText.uppercase(),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = Color(0xFF0A84FF),
                            maxLines = 1
                        )
                        Spacer(Modifier.height(2.dp))
                    }
                    Text(
                        text = ev.title,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            textDirection = TextDirection.ContentOrLtr
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SquircleAppIcon(
                            url = ev.app.iconUrl,
                            name = cleanDisplayName(ev.app.name),
                            size = 38.dp
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = cleanDisplayName(ev.app.name),
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                textDirection = TextDirection.ContentOrLtr
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.width(8.dp))
                        key(ev.app.packageName, ev.app.isFree, ev.app.formattedPrice) {
                            GetButton(app = ev.app, compact = true)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Bottom Animated Two-Row Icon Marquee Card + prominent `See All Games` capsule button.
 * Scrolls Row 1 & Row 2 continuously in opposite horizontal directions at 120Hz using
 * `rememberInfiniteTransition` + `graphicsLayer { translationX }` (zero layout thrash!).
 */
@Composable
private fun ArcadeFooterMarqueeCard(
    footer: ArcadeFooterUiModel,
    horizontalPadding: Dp,
    onSeeAllClick: () -> Unit
) {
    val colors = LocalAppColors.current
    val cardBg = if (colors.isDark) Color(0xFF1C1C1E) else Color(0xFFF2F2F7)
    val cardBorder = if (colors.isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.06f)

    val row1Icons = remember(footer.iconUrls) {
        val half = (footer.iconUrls.size / 2).coerceAtLeast(1)
        val slice = footer.iconUrls.take(half)
        if (slice.isEmpty()) emptyList() else slice
    }
    val row2Icons = remember(footer.iconUrls) {
        val half = (footer.iconUrls.size / 2).coerceAtLeast(1)
        val slice = footer.iconUrls.drop(half).ifEmpty { footer.iconUrls }
        if (slice.isEmpty()) emptyList() else slice
    }

    val isTabActive = com.ios27.appstore.ui.components.LocalTabActive.current &&
        LocalLiquidGlassConfig.current.allowContinuousMarqueeAnimations
    val staticZeroState = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val progressState: androidx.compose.runtime.State<Float> = if (isTabActive) {
        val infinite = rememberInfiniteTransition(label = "arcadeMarquee")
        infinite.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 18_000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "arcadeMarqueeProgress"
        )
    } else {
        staticZeroState
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding)
            .clip(ARCADE_FOOTER_CARD_SHAPE)
            .background(cardBg)
            .border(1.dp, cardBorder, ARCADE_FOOTER_CARD_SHAPE)
            .padding(vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (row1Icons.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clipToBounds()
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        drawRect(brush = ARCADE_MARQUEE_EDGE_MASK, blendMode = BlendMode.DstIn)
                    },
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ArcadeMarqueeIconRow(icons = row1Icons, progressState = progressState, reverse = false)
                ArcadeMarqueeIconRow(icons = row2Icons, progressState = progressState, reverse = true)
            }
            Spacer(Modifier.height(20.dp))
        }

        Text(
            text = stringResource(R.string.arcade_marquee_title),
            style = MaterialTheme.typography.titleLarge.copy(
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.sp
            ),
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 20.dp)
        )
        Spacer(Modifier.height(14.dp))
        Button(
            onClick = onSeeAllClick,
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = Color(0xFF0A84FF),
                contentColor = Color.White
            ),
            modifier = Modifier
                .heightIn(min = 46.dp)
                .widthIn(max = 300.dp)
                .wrapContentWidth(),
            contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp)
        ) {
            Text(
                text = stringResource(R.string.arcade_see_all_games),
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.sp
                ),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ArcadePerksCarousel(
    perks: ImmutableList<ArcadePerkCardUiModel>,
    horizontalPadding: Dp,
    onPerkClick: (ArcadePerkCardUiModel) -> Unit
) {
    val rowState = rememberLazyListState()
    val snap = rememberSnapFlingBehavior(lazyListState = rowState)

    LazyRow(
        state = rowState,
        flingBehavior = snap,
        contentPadding = PaddingValues(horizontal = horizontalPadding),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(items = perks, key = { "arcade-perk-${it.id}" }, contentType = { "arcade-perk" }) { perk ->
            val bg = perk.bgColorArgb?.let { Color(it.toInt()) } ?: Color(0xFFFF5A36)
            Column(
                modifier = Modifier
                    .width(286.dp)
                    .clickable(enabled = perk.pageUrl.isNotBlank()) { onPerkClick(perk) }
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1.62f)
                        .clip(ARCADE_PERK_CARD_SHAPE)
                        .background(bg)
                ) {
                    if (perk.artworkUrl.isNotBlank()) {
                        CrossfadeAsyncImage(
                            url = perk.artworkUrl,
                            contentDescription = perk.title,
                            targetWidth = 286.dp,
                            targetHeight = 178.dp,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                            showShimmer = false,
                            filterQuality = FilterQuality.Medium
                        )
                    }
                }
                Text(
                    text = perk.title,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 15.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.Normal,
                        letterSpacing = 0.sp,
                        textDirection = TextDirection.Content
                    ),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun ArcadeMarqueeIconRow(
    icons: List<String>,
    progressState: androidx.compose.runtime.State<Float>,
    reverse: Boolean
) {
    val density = LocalDensity.current
    // Ensure enough icons in one cycle to always exceed full screen width (zero dark side gaps!)
    val baseCycle = remember(icons) {
        if (icons.isEmpty()) emptyList()
        else {
            val out = ArrayList<String>()
            while (out.size < 10) out.addAll(icons)
            out
        }
    }
    val itemStepPx = with(density) { (56.dp + 12.dp).toPx() }
    val cyclePx = itemStepPx * baseCycle.size.coerceAtLeast(1)
    val repeated = remember(baseCycle) { baseCycle + baseCycle + baseCycle }

    Row(
        modifier = Modifier
            .wrapContentWidth(align = Alignment.Start, unbounded = true)
            .graphicsLayer {
                val p = progressState.value
                translationX = if (reverse) {
                    -cyclePx + (p * cyclePx)
                } else {
                    -(p * cyclePx)
                }
            },
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        repeated.forEachIndexed { idx, url ->
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(Color.White.copy(alpha = 0.06f))
            ) {
                CrossfadeAsyncImage(
                    url = url,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    showShimmer = false,
                    filterQuality = FilterQuality.Low,
                    targetWidth = 56.dp,
                    targetHeight = 56.dp
                )
            }
        }
    }
}

@Composable
private fun ArcadeInitialLoadingSkeleton(horizontalPadding: Dp) {
    IosShimmerGroup {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPadding, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            IosShimmerBox(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(340.dp),
                shape = RoundedCornerShape(22.dp)
            )
            repeat(3) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IosShimmerBox(modifier = Modifier.size(60.dp), shape = RoundedCornerShape(14.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        IosShimmerBox(modifier = Modifier.fillMaxWidth(0.62f).height(15.dp), shape = ARCADE_SKELETON_SHAPE)
                        IosShimmerBox(modifier = Modifier.fillMaxWidth(0.40f).height(12.dp), shape = ARCADE_SKELETON_SHAPE)
                    }
                    Spacer(Modifier.width(12.dp))
                    IosShimmerBox(modifier = Modifier.width(66.dp).height(28.dp), shape = CircleShape)
                }
            }
        }
    }
}

@Composable
private fun ArcadeShelfSkeletonRows(horizontalPadding: Dp) {
    IosShimmerGroup {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            repeat(3) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IosShimmerBox(modifier = Modifier.size(56.dp), shape = RoundedCornerShape(13.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        IosShimmerBox(modifier = Modifier.fillMaxWidth(0.58f).height(14.dp), shape = ARCADE_SKELETON_SHAPE)
                        IosShimmerBox(modifier = Modifier.fillMaxWidth(0.38f).height(11.dp), shape = ARCADE_SKELETON_SHAPE)
                    }
                    Spacer(Modifier.width(12.dp))
                    IosShimmerBox(modifier = Modifier.width(64.dp).height(26.dp), shape = CircleShape)
                }
            }
        }
    }
}

@Composable
private fun ArcadeErrorState(onRetry: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 64.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Rounded.SportsEsports,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier.size(44.dp)
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.common_retry),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(14.dp))
        Button(onClick = onRetry, shape = CircleShape) {
            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.common_retry))
        }
    }
}

private tailrec fun Context.findArcadeActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findArcadeActivity()
    else -> null
}
