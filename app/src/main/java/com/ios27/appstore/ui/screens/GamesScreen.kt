package com.ios27.appstore.ui.screens

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import kotlinx.coroutines.delay
import com.ios27.appstore.R
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.ImmutableList
import com.ios27.appstore.data.model.cleanDisplayName
import com.ios27.appstore.data.model.toImmutableList
import com.ios27.appstore.data.network.NetworkMonitor
import com.ios27.appstore.data.remote.apple.AppleGamesTabSource
import com.ios27.appstore.data.remote.apple.GamesChartType
import com.ios27.appstore.data.remote.apple.GamesCopySanitizer
import com.ios27.appstore.data.remote.apple.GamesShelfKind
import com.ios27.appstore.data.repository.AppRepository
import com.ios27.appstore.data.repository.GamesResolvedShelfCache
import com.ios27.appstore.data.repository.GamesShelfLoadState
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
import com.ios27.appstore.ui.components.iosCardShadow
import com.ios27.appstore.ui.theme.AppTypography
import com.ios27.appstore.ui.theme.LocalAppColors
import com.ios27.appstore.ui.theme.LocalAppWindowLayout
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import com.ios27.appstore.ui.theme.TabletCenteredContainer
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

private val GAMES_HERO_CARD_SHAPE = RoundedCornerShape(22.dp)
private val GAMES_EVENT_CARD_SHAPE = RoundedCornerShape(16.dp)
private val GAMES_CHART_CARD_SHAPE = RoundedCornerShape(22.dp)
private val GAMES_BRICK_CARD_SHAPE = RoundedCornerShape(18.dp)
private val GAMES_BREAKOUT_CARD_SHAPE = RoundedCornerShape(22.dp)
private val GAMES_CATEGORY_TILE_SHAPE = RoundedCornerShape(18.dp)
private val GAMES_RIBBON_CHIP_SHAPE = RoundedCornerShape(10.dp)
private val GAMES_SKELETON_SHAPE = RoundedCornerShape(6.dp)

private val HERO_BLUR_ALPHA_MASK = Brush.verticalGradient(
    colorStops = arrayOf(
        0.00f to Color.Transparent,
        0.44f to Color.Transparent,
        0.66f to Color.Black,
        1.00f to Color.Black
    )
)

private val CATEGORY_FALLBACK_PALETTE = listOf(
    Color(0xFFE04B4B),
    Color(0xFF3E7BFA),
    Color(0xFF8B5CF6),
    Color(0xFF0FA968),
    Color(0xFFF59E0B),
    Color(0xFFEC4899),
    Color(0xFF06B6D4),
    Color(0xFF6366F1)
)

@Composable
internal fun GamesScreenContent(
    repository: AppRepository,
    @Suppress("UNUSED_PARAMETER") catalogSize: Int = 0,
    onOpenApp: (AppInfo) -> Unit,
    onOpenAccount: () -> Unit,
    onOpenShelf: (String) -> Unit,
    onOpenGamesEditorial: (GamesEditorialDetailSeed) -> Unit = {},
    isTabActive: Boolean = true
) {
    val context = LocalContext.current
    val application = context.applicationContext as Application
    val owner = (context.findGamesActivity() as? ViewModelStoreOwner)
        ?: LocalViewModelStoreOwner.current
        ?: error("No ViewModelStoreOwner available for GamesViewModel")
    val viewModelKey = remember(repository) { "games-v4-${System.identityHashCode(repository)}" }
    val viewModel: GamesViewModel = viewModel(
        viewModelStoreOwner = owner,
        key = viewModelKey,
        factory = remember(application, repository) { GamesViewModel.factory(application, repository) }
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
    val statusBlurReveal = rememberProgressiveBlurRevealState(listState)

    val view = LocalView.current
    LaunchedEffect(isTabActive, colors.isDark) {
        if (!isTabActive) return@LaunchedEffect
        val window = view.context.findGamesActivity()?.window ?: return@LaunchedEffect
        WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !colors.isDark
    }
    DisposableEffect(colors.isDark) {
        onDispose {
            val window = view.context.findGamesActivity()?.window ?: return@onDispose
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !colors.isDark
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(canvasBackground)
    ) {
        if (!isOnline && !uiState.hasContent) {
            val offlineTopClearance = if (layout.isTablet) {
                statusBarTop + layout.activeTopNavBarClearance + 48.dp
            } else {
                statusBarTop + layout.activeTopNavBarClearance + 60.dp
            }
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
                GamesLargeHeader(
                    updatesCount = uiState.updatesCount,
                    onOpenAccount = onOpenAccount,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = layout.activeTopNavBarClearance)
                )
            }
        } else {
            val visibleHeroes = remember(uiState.heroEditorialCards, visibility) {
                visibility.filterDiscoveryBy(uiState.heroEditorialCards) { it.app }.toImmutableList()
            }
            val dockState = LocalActiveDownloadsDockState.current
            val dockScrollThresholdPx = with(density) { 84.dp.toPx() }
            val isHeaderScrolledOut by remember(listState, dockScrollThresholdPx) {
                derivedStateOf {
                    listState.firstVisibleItemIndex > 0 ||
                        listState.firstVisibleItemScrollOffset > dockScrollThresholdPx
                }
            }
            LaunchedEffect(dockState, isHeaderScrolledOut) {
                dockState?.updateTabScrolled(1, isHeaderScrolledOut)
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
                        top = if (layout.isTablet) {
                            statusBarTop + layout.activeTopNavBarClearance
                        } else {
                            layout.activeTopNavBarClearance
                        },
                        bottom = if (!layout.isTablet && !layout.useTopFloatingNavBar) {
                            136.dp
                        } else {
                            navBarBottom + layout.activeBottomNavBarClearance
                        }
                    )
                ) {
                    // 1. Large Header + Apple Compact Borderless Rounded-Rect Ribbon Chips
                    item(key = "games-header-pills", contentType = "games-header-pills") {
                        TabletCenteredContainer {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                if (!layout.isTablet) {
                                    GamesLargeHeader(
                                        updatesCount = uiState.updatesCount,
                                        onOpenAccount = onOpenAccount
                                    )
                                    Spacer(Modifier.height(6.dp))
                                } else {
                                    Spacer(Modifier.height(if (layout.useTopFloatingNavBar) 4.dp else 12.dp))
                                }

                                if (uiState.ribbonPills.isNotEmpty()) {
                                    GamesRibbonPillsRow(
                                        pills = uiState.ribbonPills,
                                        horizontalPadding = layout.horizontalPadding,
                                        onPillClick = { pill -> onOpenShelf(pill.feedKey) }
                                    )
                                    Spacer(Modifier.height(14.dp))
                                }
                            }
                        }
                    }

                    // 2. Full-Feed Initial Loading Skeleton
                    if (uiState.isLoading && !uiState.hasContent) {
                        item(key = "games-initial-skeleton", contentType = "games-skeleton") {
                            TabletCenteredContainer {
                                GamesInitialLoadingSkeleton(horizontalPadding = layout.horizontalPadding)
                            }
                        }
                    }

                    // 3. Error / Retry Card
                    if (!uiState.isLoading && uiState.hasError && !uiState.hasContent) {
                        item(key = "games-error-retry", contentType = "games-error") {
                            TabletCenteredContainer {
                                GamesErrorRetryCard(onRetry = { viewModel.retry() })
                            }
                        }
                    }

                    // 4. Apple Tall Portrait Hero Carousel with Seamless Progressive Blur
                    if (visibleHeroes.isNotEmpty()) {
                        item(key = "games-hero-carousel", contentType = "games-hero") {
                            TabletCenteredContainer {
                                GamesHeroCarousel(
                                    heroes = visibleHeroes,
                                    onOpenApp = onOpenApp
                                )
                                Spacer(Modifier.height(20.dp))
                            }
                        }
                    }

                    // 5. Ordered Live Apple Shelves
                    items(
                        items = uiState.shelves,
                        key = { "games-shelf-${it.id}" },
                        contentType = { shelf ->
                            when {
                                shelf.kind == GamesShelfKind.EDITORIAL_BRICKS -> "games-bricks"
                                shelf.kind == GamesShelfKind.HERO_BREAKOUT -> "games-breakout"
                                shelf.kind == GamesShelfKind.CATEGORY_BRICKS -> "games-categories"
                                shelf.chartType != GamesChartType.NONE -> "games-vertical-chart"
                                shelf.kind == GamesShelfKind.APP_EVENTS -> "games-event-shelf"
                                shelf.loadState != GamesShelfLoadState.RESOLVED -> "games-pending-shelf"
                                else -> "games-lockup-shelf"
                            }
                        }
                    ) { shelf ->
                        LaunchedEffect(shelf.id) {
                            viewModel.onShelfApproachingViewport(shelf.id)
                        }

                        TabletCenteredContainer {
                            when {
                                shelf.kind == GamesShelfKind.EDITORIAL_BRICKS && shelf.bricks.isNotEmpty() -> {
                                    GamesEditorialBricksSection(
                                        title = shelf.title,
                                        subtitle = shelf.subtitle,
                                        bricks = shelf.bricks,
                                        horizontalPadding = layout.horizontalPadding,
                                        onBrickClick = { brick ->
                                            onOpenGamesEditorial(
                                                GamesEditorialDetailSeed(
                                                    id = brick.id,
                                                    eyebrow = shelf.title,
                                                    title = brick.title,
                                                    subtitle = brick.subtitle,
                                                    artworkUrl = brick.artworkUrl,
                                                    bgColorArgb = brick.bgColorArgb,
                                                    pageUrl = brick.pageUrl
                                                )
                                            )
                                        }
                                    )
                                }

                                shelf.kind == GamesShelfKind.HERO_BREAKOUT && shelf.breakout != null -> {
                                    val breakoutItemKey = "games-shelf-${shelf.id}"
                                    val isBreakoutInViewport by remember(listState, breakoutItemKey) {
                                        derivedStateOf {
                                            listState.layoutInfo.visibleItemsInfo.any { it.key == breakoutItemKey }
                                        }
                                    }
                                    var isBreakoutVideoActive by remember(breakoutItemKey) { mutableStateOf(false) }
                                    LaunchedEffect(isTabActive, isBreakoutInViewport, listState.isScrollInProgress) {
                                        if (!isTabActive || !isBreakoutInViewport) {
                                            isBreakoutVideoActive = false
                                        } else if (!listState.isScrollInProgress) {
                                            delay(220L)
                                            isBreakoutVideoActive = true
                                        }
                                    }
                                    GamesHeroBreakoutSection(
                                        breakout = shelf.breakout,
                                        isTabActive = isBreakoutVideoActive,
                                        horizontalPadding = layout.horizontalPadding,
                                        onClick = {
                                            onOpenGamesEditorial(
                                                GamesEditorialDetailSeed(
                                                    id = shelf.breakout.id,
                                                    eyebrow = shelf.breakout.eyebrow,
                                                    title = shelf.breakout.title,
                                                    subtitle = shelf.breakout.subtitle,
                                                    artworkUrl = shelf.breakout.artworkUrl,
                                                    videoUrl = shelf.breakout.videoUrl,
                                                    bgColorArgb = shelf.breakout.bgColorArgb,
                                                    pageUrl = shelf.breakout.pageUrl
                                                )
                                            )
                                        }
                                    )
                                }

                                shelf.kind == GamesShelfKind.CATEGORY_BRICKS && shelf.categoryTiles.isNotEmpty() -> {
                                    GamesBrowseCategoriesSection(
                                        title = shelf.title,
                                        subtitle = shelf.subtitle,
                                        tiles = shelf.categoryTiles,
                                        horizontalPadding = layout.horizontalPadding,
                                        onTileClick = { tile -> onOpenShelf(tile.feedKey) }
                                    )
                                }

                                shelf.chartType == GamesChartType.TOP_FREE -> {
                                    val visibleApps = remember(shelf.apps, visibility) {
                                        visibility.filterDiscovery(shelf.apps).toImmutableList()
                                    }
                                    if (visibleApps.isNotEmpty()) {
                                        val chartTitle = shelf.title.ifBlank {
                                            stringResource(R.string.games_top_free)
                                        }
                                        GamesVerticalNumberedChartSection(
                                            title = chartTitle,
                                            subtitle = shelf.subtitle,
                                            apps = visibleApps,
                                            horizontalPadding = layout.horizontalPadding,
                                            onHeaderClick = { onOpenShelf("top_free_games") },
                                            onAppClick = onOpenApp
                                        )
                                    }
                                }

                                shelf.chartType == GamesChartType.TOP_PAID -> {
                                    val visibleApps = remember(shelf.apps, visibility) {
                                        visibility.filterDiscovery(shelf.apps).toImmutableList()
                                    }
                                    if (visibleApps.isNotEmpty()) {
                                        val chartTitle = shelf.title.ifBlank {
                                            stringResource(R.string.shelf_top_paid_games)
                                        }
                                        GamesVerticalNumberedChartSection(
                                            title = chartTitle,
                                            subtitle = shelf.subtitle,
                                            apps = visibleApps,
                                            horizontalPadding = layout.horizontalPadding,
                                            onHeaderClick = { onOpenShelf("top_paid_games") },
                                            onAppClick = onOpenApp
                                        )
                                    }
                                }

                                shelf.chartType == GamesChartType.TOP_PLAYED -> {
                                    if (shelf.loadState != GamesShelfLoadState.RESOLVED) {
                                        GamesVerticalChartSkeletonSection(
                                            title = shelf.title,
                                            subtitle = shelf.subtitle,
                                            horizontalPadding = layout.horizontalPadding
                                        )
                                    } else {
                                        val visibleApps = remember(shelf.apps, visibility) {
                                            visibility.filterDiscovery(shelf.apps).toImmutableList()
                                        }
                                        if (visibleApps.isNotEmpty()) {
                                            GamesVerticalNumberedChartSection(
                                                title = shelf.title,
                                                subtitle = shelf.subtitle,
                                                apps = visibleApps,
                                                horizontalPadding = layout.horizontalPadding,
                                                onHeaderClick = {
                                                    onOpenShelf(GamesResolvedShelfCache.feedKeyFor(shelf.id))
                                                },
                                                onAppClick = onOpenApp
                                            )
                                        }
                                    }
                                }

                                shelf.kind == GamesShelfKind.APP_EVENTS -> {
                                    if (shelf.loadState != GamesShelfLoadState.RESOLVED) {
                                        GamesShelfSkeletonSection(
                                            title = shelf.title,
                                            subtitle = shelf.subtitle,
                                            horizontalPadding = layout.horizontalPadding
                                        )
                                    } else {
                                        val visibleEvents = remember(shelf.events, visibility) {
                                            visibility.filterDiscoveryBy(shelf.events) { it.app }.toImmutableList()
                                        }
                                        if (visibleEvents.isNotEmpty()) {
                                            GamesEventsShelfSection(
                                                title = shelf.title,
                                                subtitle = shelf.subtitle,
                                                events = visibleEvents,
                                                horizontalPadding = layout.horizontalPadding,
                                                onAppClick = onOpenApp
                                            )
                                        }
                                    }
                                }

                                shelf.loadState != GamesShelfLoadState.RESOLVED -> {
                                    GamesShelfSkeletonSection(
                                        title = shelf.title,
                                        subtitle = shelf.subtitle,
                                        horizontalPadding = layout.horizontalPadding
                                    )
                                }

                                else -> {
                                    val visibleApps = remember(shelf.apps, visibility) {
                                        visibility.filterDiscovery(shelf.apps).toImmutableList()
                                    }
                                    if (visibleApps.isNotEmpty()) {
                                        GamesThreeRowShelfSection(
                                            title = shelf.title,
                                            subtitle = shelf.subtitle,
                                            apps = visibleApps,
                                            horizontalPadding = layout.horizontalPadding,
                                            onHeaderClick = {
                                                onOpenShelf(GamesResolvedShelfCache.feedKeyFor(shelf.id))
                                            },
                                            onAppClick = onOpenApp
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 6. Subtle End-of-Feed Footer
                    if (uiState.allShelvesSettled && uiState.hasContent) {
                        item(key = "games-end-footer", contentType = "games-footer") {
                            TabletCenteredContainer {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 12.dp, bottom = 28.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = stringResource(R.string.games_end_of_feed),
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Medium,
                                            letterSpacing = 0.sp
                                        ),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (isTabActive && statusBlurReveal.isVisible) {
                IosProgressiveStatusBarBlur(
                    hazeState = screenHaze,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .graphicsLayer { alpha = statusBlurReveal.alpha },
                    extraHeightBelowStatusBar = if (layout.useTopFloatingNavBar) {
                        layout.activeTopNavBarClearance + 10.dp
                    } else {
                        48.dp
                    }
                )
            }
        }
    }
}

/* -------------------------------------------------------------------------- *
 * Bidi First-Strong Isolate + Guaranteed Non-Blank Localized Subtitle + Price
 * -------------------------------------------------------------------------- */

private fun bidiSafeGameTitle(raw: String): String =
    cleanDisplayName(raw)

@Composable
private fun rememberLocalizedGameSubtitle(app: AppInfo): String {
    val langCode = remember { AppleGamesTabSource.activeLanguageCode() }
    return remember(app.packageName, app.summary, app.category, langCode) {
        GamesCopySanitizer.resolveDisplaySubtitle(
            appleSubtitle = null,
            playSubtitle = app.summary,
            playCategory = app.category,
            appLang = langCode
        )
    }
}

@Composable
private fun rememberCleanPriceApp(app: AppInfo): AppInfo = app

/* -------------------------------------------------------------------------- *
 * Top Header + Apple Compact Borderless Rounded-Rect Ribbon Chips
 * -------------------------------------------------------------------------- */

@Composable
private fun GamesLargeHeader(
    @Suppress("UNUSED_PARAMETER") updatesCount: Int,
    @Suppress("UNUSED_PARAMETER") onOpenAccount: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dockState = LocalActiveDownloadsDockState.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Row(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(top = 12.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.tab_games),
            style = AppTypography.largeTitle.copy(
                fontSize = 34.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = if (isRtl) 0.sp else (-0.5).sp
            ),
            color = MaterialTheme.colorScheme.onSurface,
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
                    dockState?.updateDockSlot(1, coords.boundsInRoot(), compact = false)
                }
        )
    }
}

@Composable
private fun GamesRibbonPillsRow(
    pills: ImmutableList<GamesRibbonPillUiModel>,
    horizontalPadding: Dp,
    onPillClick: (GamesRibbonPillUiModel) -> Unit
) {
    val colors = LocalAppColors.current
    val chipBg = if (colors.isDark) Color(0xFF1C1C1E) else Color(0xFFF2F2F7)

    LazyRow(
        contentPadding = PaddingValues(horizontal = horizontalPadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        items(items = pills, key = { "pill-${it.id}-${it.title}" }, contentType = { "games-pill" }) { pill ->
            Row(
                modifier = Modifier
                    .wrapContentWidth(unbounded = false)
                    .clip(GAMES_RIBBON_CHIP_SHAPE)
                    .background(chipBg)
                    .clickable { onPillClick(pill) }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (pill.iconUrl.isNotBlank()) {
                    CrossfadeAsyncImage(
                        url = pill.iconUrl,
                        contentDescription = pill.title,
                        targetWidth = 20.dp,
                        targetHeight = 20.dp,
                        modifier = Modifier.size(20.dp),
                        contentScale = ContentScale.Fit,
                        filterQuality = FilterQuality.Medium
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.SportsEsports,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Text(
                    text = pill.title,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Visible
                )
            }
        }
    }
}

/* -------------------------------------------------------------------------- *
 * Apple Tall Hero Carousel — Seamless Color-Matched Progressive Blur
 * -------------------------------------------------------------------------- */

@Composable
private fun GamesHeroCarousel(
    heroes: ImmutableList<GamesEditorialHero>,
    onOpenApp: (AppInfo) -> Unit
) {
    val layout = LocalAppWindowLayout.current
    val isTablet = layout.isTablet
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val cardWidth = if (isTablet) {
            (maxWidth * 0.56f).coerceIn(520.dp, 620.dp)
        } else {
            (maxWidth - 36.dp).coerceIn(280.dp, 400.dp)
        }
        // Compact near-square Apple mobile Hero proportion (~0.92f, 380..410dp) so What We're Playing peeks below!
        val cardHeight = if (isTablet) 400.dp else (cardWidth / 0.92f).coerceIn(380.dp, 410.dp)
        val rowState = rememberLazyListState()
        val snapBehavior = rememberSnapFlingBehavior(lazyListState = rowState)

        LazyRow(
            state = rowState,
            flingBehavior = snapBehavior,
            contentPadding = PaddingValues(horizontal = if (isTablet) layout.horizontalPadding else 18.dp),
            horizontalArrangement = Arrangement.spacedBy(if (isTablet) 16.dp else 12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(items = heroes, key = { "hero-${it.id}-${it.app.packageName}" }, contentType = { "games-hero" }) { hero ->
                GamesHeroCard(
                    hero = hero,
                    cardWidth = cardWidth,
                    cardHeight = cardHeight,
                    onOpenApp = onOpenApp
                )
            }
        }
    }
}

@Composable
private fun GamesColorMatchedArtwork(
    url: String,
    contentDescription: String?,
    baseColor: Color,
    modifier: Modifier = Modifier,
    alignment: Alignment = Alignment.Center,
    targetWidth: Dp = 420.dp,
    targetHeight: Dp = 420.dp
) {
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val wPx = remember(targetWidth, density) {
        with(density) { targetWidth.roundToPx() }.coerceIn(64, 1080)
    }
    val hPx = remember(targetHeight, density) {
        with(density) { targetHeight.roundToPx() }.coerceIn(64, 1080)
    }
    val request = remember(url, wPx, hPx) {
        ImageRequest.Builder(ctx)
            .data(url)
            .size(wPx, hPx)
            .scale(Scale.FILL)
            .crossfade(240)
            .precision(Precision.INEXACT)
            .build()
    }
    val painter = rememberAsyncImagePainter(model = request)
    val isLoading = painter.state is AsyncImagePainter.State.Loading
    Box(modifier = modifier) {
        Image(
            painter = painter,
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            alignment = alignment,
            modifier = Modifier.fillMaxSize()
        )
        if (isLoading) {
            TodayColorMatchedShimmerOverlay(
                baseColor = baseColor,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
private fun GamesHeroCard(
    hero: GamesEditorialHero,
    cardWidth: Dp,
    cardHeight: Dp,
    onOpenApp: (AppInfo) -> Unit
) {
    val colors = LocalAppColors.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val baseColor = remember(hero.artworkBgColorArgb) {
        hero.artworkBgColorArgb?.let { Color(it.toInt()) } ?: Color(0xFF141821)
    }
    val colorMeltBrush = remember(baseColor) {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.00f to Color.Transparent,
                0.42f to Color.Transparent,
                0.60f to baseColor.copy(alpha = 0.52f),
                0.78f to baseColor.copy(alpha = 0.88f),
                1.00f to baseColor.copy(alpha = 0.96f)
            )
        )
    }
    val appSubtitle = rememberLocalizedGameSubtitle(hero.app)
    val actionApp = rememberCleanPriceApp(hero.app)

    Box(
        modifier = Modifier
            .width(cardWidth)
            .height(cardHeight)
            .iosCardShadow(cornerRadius = 22.dp, isDark = colors.isDark)
            .clip(GAMES_HERO_CARD_SHAPE)
            .background(baseColor)
            .appContextClickable(app = hero.app, onClick = { onOpenApp(hero.app) })
    ) {
        // Layer 1: Full-bleed sharp hero artwork with Today-style card-colored loading shimmer
        if (hero.artworkUrl.isNotBlank()) {
            GamesColorMatchedArtwork(
                url = hero.artworkUrl,
                contentDescription = hero.headline,
                baseColor = baseColor,
                alignment = Alignment.TopCenter,
                targetWidth = cardWidth,
                targetHeight = cardHeight,
                modifier = Modifier.fillMaxSize()
            )

            // Layer 2: Genuine progressive blurred lower half (API 31+) masked with DstIn alpha ramp
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                LocalLiquidGlassConfig.current.cardsAndToolbarsBlurEnabled
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        .drawWithContent {
                            drawContent()
                            drawRect(brush = HERO_BLUR_ALPHA_MASK, blendMode = BlendMode.DstIn)
                        }
                ) {
                    CrossfadeAsyncImage(
                        url = hero.artworkUrl,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                        alignment = Alignment.TopCenter,
                        showShimmer = false,
                        filterQuality = FilterQuality.Low,
                        targetWidth = (cardWidth / 2f).coerceAtLeast(160.dp),
                        targetHeight = (cardHeight / 2f).coerceAtLeast(180.dp),
                        blurRadius = 24.dp,
                        opaque = true
                    )
                }
            }
        }

        // Layer 3: Continuous seamless bgColor color melt (ZERO box, ZERO divider line!)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colorMeltBrush)
        )

        // Unified editorial text + borderless app lockup sitting directly on the seamless blurred bgColor
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (hero.eyebrow.isNotBlank()) {
                Text(
                    text = hero.eyebrow.uppercase(),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = if (isRtl) 0.sp else 0.5.sp,
                        textDirection = TextDirection.Content
                    ),
                    color = Color.White.copy(alpha = 0.80f),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
            }
            Text(
                text = hero.headline,
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontSize = 24.sp,
                    lineHeight = 28.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.sp,
                    textDirection = TextDirection.Content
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
                        lineHeight = 18.sp,
                        letterSpacing = 0.sp,
                        textDirection = TextDirection.Content
                    ),
                    color = Color.White.copy(alpha = 0.86f),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(Modifier.height(18.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SquircleAppIcon(
                    url = hero.app.iconUrl,
                    name = cleanDisplayName(hero.app.name),
                    size = 46.dp
                )
                Spacer(Modifier.width(11.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = bidiSafeGameTitle(hero.app.name),
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.sp,
                            textDirection = TextDirection.ContentOrLtr
                        ),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = appSubtitle,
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
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    key(actionApp.packageName, actionApp.isFree, actionApp.formattedPrice) {
                        IosAppActionButton(
                            app = actionApp,
                            variant = IosActionButtonVariant.HERO_TRANSLUCENT_BORDERLESS
                        )
                    }
                    if (hero.app.offersIap == true) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = stringResource(R.string.detail_in_app_purchases),
                            color = Color.White.copy(alpha = 0.76f),
                            fontSize = 8.5.sp,
                            lineHeight = 10.sp,
                            letterSpacing = 0.sp,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

/* -------------------------------------------------------------------------- *
 * Editorial Bricks (Uncropped 16:9), Breakout, Full-Bleed Browse Categories
 * -------------------------------------------------------------------------- */

@Composable
private fun GamesEditorialBricksSection(
    title: String,
    subtitle: String,
    bricks: ImmutableList<GamesEditorialBrickUiModel>,
    horizontalPadding: Dp,
    onBrickClick: (GamesEditorialBrickUiModel) -> Unit
) {
    val rowState = rememberLazyListState()
    val snapBehavior = rememberSnapFlingBehavior(lazyListState = rowState)

    Column(modifier = Modifier.fillMaxWidth()) {
        AppsSectionDivider()
        Spacer(Modifier.height(10.dp))
        GamesShelfHeader(
            title = title,
            subtitle = subtitle,
            showChevron = false,
            horizontalPadding = horizontalPadding,
            onClick = null
        )
        Spacer(Modifier.height(8.dp))

        LazyRow(
            state = rowState,
            flingBehavior = snapBehavior,
            contentPadding = PaddingValues(horizontal = horizontalPadding),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(items = bricks, key = { "brick-${it.id}-${it.title}" }, contentType = { "games-brick" }) { brick ->
                val bg = remember(brick.bgColorArgb) {
                    brick.bgColorArgb?.let { Color(it.toInt()) } ?: Color(0xFF1C1C1E)
                }
                Column(
                    modifier = Modifier
                        .width(316.dp)
                        .clickable { onBrickClick(brick) }
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1.78f)
                            .clip(GAMES_BRICK_CARD_SHAPE)
                            .background(bg)
                    ) {
                        if (brick.artworkUrl.isNotBlank()) {
                            GamesColorMatchedArtwork(
                                url = brick.artworkUrl,
                                contentDescription = brick.title,
                                baseColor = bg,
                                targetWidth = 316.dp,
                                targetHeight = 178.dp,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                    Text(
                        text = brick.title,
                        style = MaterialTheme.typography.bodyLarge.copy(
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
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun GamesHeroBreakoutSection(
    breakout: GamesBreakoutUiModel,
    isTabActive: Boolean,
    horizontalPadding: Dp,
    onClick: () -> Unit
) {
    val colors = LocalAppColors.current
    val baseColor = remember(breakout.bgColorArgb) {
        breakout.bgColorArgb?.let { Color(it.toInt()) } ?: Color(0xFF0E1624)
    }
    val scrim = remember(baseColor) {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.00f to Color.Transparent,
                0.48f to Color.Transparent,
                0.76f to baseColor.copy(alpha = 0.78f),
                1.00f to baseColor.copy(alpha = 0.96f)
            )
        )
    }
    val allowFeedAutoplayVideos = LocalLiquidGlassConfig.current.allowFeedAutoplayVideos
    var firstFrameRendered by remember(breakout.videoUrl) { mutableStateOf(false) }
    val posterAlpha by animateFloatAsState(
        targetValue = if (allowFeedAutoplayVideos && breakout.videoUrl.isNotBlank() && firstFrameRendered) 0f else 1f,
        animationSpec = tween(180),
        label = "breakoutPosterAlpha"
    )

    val isTabletBreakout = LocalAppWindowLayout.current.isTablet
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isTabletBreakout) Alignment.CenterHorizontally else Alignment.Start
    ) {
        val breakoutBoxModifier = if (isTabletBreakout) {
            Modifier
                .widthIn(max = 760.dp)
                .fillMaxWidth()
                .padding(horizontal = horizontalPadding, vertical = 8.dp)
                .aspectRatio(16f / 9f)
                .heightIn(max = 430.dp)
        } else {
            Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPadding, vertical = 8.dp)
                .height(420.dp)
        }
        Box(
            modifier = breakoutBoxModifier
                .iosCardShadow(cornerRadius = 22.dp, isDark = colors.isDark)
                .clip(GAMES_BREAKOUT_CARD_SHAPE)
                .background(baseColor)
                .clickable(onClick = onClick)
        ) {
            if (breakout.artworkUrl.isNotBlank() && posterAlpha > 0f) {
                GamesColorMatchedArtwork(
                    url = breakout.artworkUrl,
                    contentDescription = breakout.title,
                    baseColor = baseColor,
                    alignment = Alignment.TopCenter,
                    targetWidth = 760.dp,
                    targetHeight = 430.dp,
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(posterAlpha)
                )
            }
            if (allowFeedAutoplayVideos && breakout.videoUrl.isNotBlank()) {
                GamesAutoPlayVideoOverlay(
                    videoUrl = breakout.videoUrl,
                    isActive = isTabActive,
                    onFirstFrameRendered = { firstFrameRendered = true },
                    modifier = Modifier.fillMaxSize()
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(scrim)
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 20.dp)
            ) {
                if (breakout.eyebrow.isNotBlank()) {
                    Text(
                        text = breakout.eyebrow.uppercase(),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.sp
                        ),
                        color = Color.White.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                }
                Text(
                    text = breakout.title,
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = 24.sp,
                        lineHeight = 28.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.sp,
                        textDirection = TextDirection.Content
                    ),
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (breakout.subtitle.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = breakout.subtitle,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 14.sp,
                            lineHeight = 19.sp,
                            letterSpacing = 0.sp,
                            textDirection = TextDirection.Content
                        ),
                        color = Color.White.copy(alpha = 0.82f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        Spacer(Modifier.height(14.dp))
    }
}

@Composable
private fun GamesBrowseCategoriesSection(
    title: String,
    subtitle: String,
    tiles: ImmutableList<GamesCategoryTileUiModel>,
    horizontalPadding: Dp,
    onTileClick: (GamesCategoryTileUiModel) -> Unit
) {
    val rowState = rememberLazyListState()
    val snapBehavior = rememberSnapFlingBehavior(lazyListState = rowState)

    Column(modifier = Modifier.fillMaxWidth()) {
        AppsSectionDivider()
        Spacer(Modifier.height(10.dp))
        GamesShelfHeader(
            title = title,
            subtitle = subtitle,
            showChevron = false,
            horizontalPadding = horizontalPadding,
            onClick = null
        )
        Spacer(Modifier.height(8.dp))

        LazyRow(
            state = rowState,
            flingBehavior = snapBehavior,
            contentPadding = PaddingValues(horizontal = horizontalPadding),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            itemsIndexed(
                items = tiles,
                key = { idx, tile -> "cat-tile-$idx-${tile.id}" },
                contentType = { _, _ -> "games-cat-tile" }
            ) { idx, tile ->
                val baseBg = remember(tile.bgColorArgb, idx) {
                    tile.bgColorArgb?.let { Color(it.toInt()) }
                        ?: CATEGORY_FALLBACK_PALETTE[idx % CATEGORY_FALLBACK_PALETTE.size]
                }
                Box(
                    modifier = Modifier
                        .width(184.dp)
                        .height(106.dp)
                        .clip(GAMES_CATEGORY_TILE_SHAPE)
                        .background(baseBg)
                        .clickable { onTileClick(tile) }
                ) {
                    // Full-bleed edge-to-edge Apple illustrated landscape artwork
                    if (tile.artworkUrl.isNotBlank()) {
                        CrossfadeAsyncImage(
                            url = tile.artworkUrl,
                            contentDescription = tile.title,
                            targetWidth = 184.dp,
                            targetHeight = 106.dp,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                            filterQuality = FilterQuality.Medium
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colorStops = arrayOf(
                                        0.00f to Color.Transparent,
                                        0.55f to Color.Transparent,
                                        1.00f to Color.Black.copy(alpha = 0.36f)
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
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    )
                }
            }
        }
        Spacer(Modifier.height(18.dp))
    }
}

/* -------------------------------------------------------------------------- *
 * Apple Vertical Numbered Chart Cards (Top Free / Top Paid / Top Played)
 * -------------------------------------------------------------------------- */

@Composable
private fun GamesVerticalNumberedChartSection(
    title: String,
    subtitle: String,
    apps: ImmutableList<AppInfo>,
    horizontalPadding: Dp,
    onHeaderClick: () -> Unit,
    onAppClick: (AppInfo) -> Unit
) {
    val rowState = rememberLazyListState()

    Column(modifier = Modifier.fillMaxWidth()) {
        AppsSectionDivider()
        Spacer(Modifier.height(10.dp))
        GamesShelfHeader(
            title = title,
            subtitle = subtitle,
            showChevron = true,
            horizontalPadding = horizontalPadding,
            onClick = onHeaderClick
        )
        Spacer(Modifier.height(10.dp))

        LazyRow(
            state = rowState,
            contentPadding = PaddingValues(horizontal = horizontalPadding),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            itemsIndexed(
                items = apps,
                key = { idx, app -> "chart-$idx-${app.packageName}" },
                contentType = { _, _ -> "games-chart-card" }
            ) { index, app ->
                GamesVerticalChartCard(
                    rank = index + 1,
                    app = app,
                    onClick = { onAppClick(app) }
                )
            }
        }
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun GamesVerticalChartCard(
    rank: Int,
    app: AppInfo,
    onClick: () -> Unit
) {
    val colors = LocalAppColors.current
    val iconTint = rememberSubtleCardIconTint(iconUrl = app.iconUrl, isDark = colors.isDark)
    val subtitle = rememberLocalizedGameSubtitle(app)
    val actionApp = rememberCleanPriceApp(app)

    Box(
        modifier = Modifier
            .width(166.dp)
            .height(228.dp)
            .iosRefinedAppCardSurface(
                shape = GAMES_CHART_CARD_SHAPE,
                isDark = colors.isDark,
                ambientTint = iconTint,
                ambientAnchor = CardAmbientAnchor.CENTER_UPPER,
                ambientStrength = 1.0f
            )
            .appContextClickable(app = app, onClick = onClick)
    ) {
        Text(
            text = rank.toString(),
            style = MaterialTheme.typography.titleSmall.copy(
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.sp,
                fontFeatureSettings = "tnum"
            ),
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (colors.isDark) 0.52f else 0.48f),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 14.dp, top = 12.dp)
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Spacer(Modifier.height(8.dp))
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
                text = bidiSafeGameTitle(app.name),
                style = MaterialTheme.typography.titleSmall.copy(
                    fontSize = 14.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.Bold,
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
                text = subtitle,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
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
            key(actionApp.packageName, actionApp.isFree, actionApp.formattedPrice) {
                GetButton(app = actionApp, compact = true)
            }
        }
    }
}

/* -------------------------------------------------------------------------- *
 * Real Events You Might Like Horizontal Shelf (appEvent)
 * -------------------------------------------------------------------------- */

@Composable
private fun GamesEventsShelfSection(
    title: String,
    subtitle: String,
    events: ImmutableList<GamesEventCard>,
    horizontalPadding: Dp,
    onAppClick: (AppInfo) -> Unit
) {
    val rowState = rememberLazyListState()
    val snapBehavior = rememberSnapFlingBehavior(lazyListState = rowState)

    Column(modifier = Modifier.fillMaxWidth()) {
        AppsSectionDivider()
        Spacer(Modifier.height(10.dp))
        GamesShelfHeader(
            title = title,
            subtitle = subtitle,
            showChevron = false,
            horizontalPadding = horizontalPadding,
            onClick = null
        )
        Spacer(Modifier.height(10.dp))

        LazyRow(
            state = rowState,
            flingBehavior = snapBehavior,
            contentPadding = PaddingValues(horizontal = horizontalPadding),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(items = events, key = { "event-${it.id}-${it.app.packageName}" }, contentType = { "games-event" }) { ev ->
                GamesEventHorizontalCard(event = ev, onOpenApp = onAppClick)
            }
        }
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun GamesEventHorizontalCard(
    event: GamesEventCard,
    onOpenApp: (AppInfo) -> Unit
) {
    val colors = LocalAppColors.current
    val surfaceColor = if (colors.isDark) Color(0xFF1C1C1E) else Color(0xFFF5F5F7)
    val baseColor = remember(event.artworkBgColorArgb) {
        event.artworkBgColorArgb?.let { Color(it.toInt()) } ?: Color(0xFF1A1F2C)
    }
    val fallbackSubtitle = rememberLocalizedGameSubtitle(event.app)
    val actionApp = rememberCleanPriceApp(event.app)

    Column(
        modifier = Modifier
            .width(300.dp)
            .clip(GAMES_EVENT_CARD_SHAPE)
            .background(surfaceColor)
            .appContextClickable(app = event.app, onClick = { onOpenApp(event.app) })
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(baseColor)
        ) {
            if (event.artworkUrl.isNotBlank()) {
                GamesColorMatchedArtwork(
                    url = event.artworkUrl,
                    contentDescription = event.title,
                    baseColor = baseColor,
                    targetWidth = 300.dp,
                    targetHeight = 169.dp,
                    modifier = Modifier.fillMaxSize()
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
                                1.0f to Color.Black.copy(alpha = 0.72f)
                            )
                        )
                    )
            )
            val pillLabel = listOf(event.badge, event.formattedDate)
                .filter { it.isNotBlank() }
                .joinToString(" · ")
            if (pillLabel.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.48f))
                        .padding(horizontal = 9.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = pillLabel,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.sp
                        ),
                        color = Color.White,
                        maxLines = 1
                    )
                }
            }
            Text(
                text = event.title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.sp,
                    textDirection = TextDirection.Content
                ),
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SquircleAppIcon(
                url = event.app.iconUrl,
                name = cleanDisplayName(event.app.name),
                size = 40.dp
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = bidiSafeGameTitle(event.app.name),
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.sp,
                        textDirection = TextDirection.ContentOrLtr
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = event.subtitle.ifBlank { fallbackSubtitle },
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 12.sp,
                        letterSpacing = 0.sp,
                        textDirection = TextDirection.Content
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            key(actionApp.packageName, actionApp.isFree, actionApp.formattedPrice) {
                GetButton(app = actionApp, compact = true)
            }
        }
    }
}

/* -------------------------------------------------------------------------- *
 * Apple 3-Row Paged Horizontal Game Shelves + Clean RTL/LTR Shelf Header
 * -------------------------------------------------------------------------- */

@Composable
private fun GamesThreeRowShelfSection(
    title: String,
    subtitle: String,
    apps: ImmutableList<AppInfo>,
    horizontalPadding: Dp,
    onHeaderClick: () -> Unit,
    onAppClick: (AppInfo) -> Unit
) {
    val columns = remember(apps) { apps.chunked(3) }

    Column(modifier = Modifier.fillMaxWidth()) {
        AppsSectionDivider()
        Spacer(Modifier.height(10.dp))
        GamesShelfHeader(
            title = title,
            subtitle = subtitle,
            showChevron = true,
            horizontalPadding = horizontalPadding,
            onClick = onHeaderClick
        )
        Spacer(Modifier.height(6.dp))

        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val columnWidth = (maxWidth - horizontalPadding * 2 - 8.dp).coerceIn(270.dp, 356.dp)
            val rowState = rememberLazyListState()
            val snapBehavior = rememberSnapFlingBehavior(lazyListState = rowState)

            LazyRow(
                state = rowState,
                flingBehavior = snapBehavior,
                contentPadding = PaddingValues(horizontal = horizontalPadding),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                itemsIndexed(
                    items = columns,
                    key = { colIdx, colApps ->
                        "col-$colIdx-${colApps.firstOrNull()?.packageName.orEmpty()}"
                    },
                    contentType = { _, _ -> "games-col" }
                ) { _, colApps ->
                    Column(modifier = Modifier.width(columnWidth)) {
                        colApps.forEachIndexed { rowIdx, app ->
                            key(app.packageName) {
                                GamesCompactLockupRow(
                                    app = app,
                                    onClick = { onAppClick(app) }
                                )
                            }
                            if (rowIdx < colApps.lastIndex) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 70.dp)
                                        .height(0.5.dp)
                                        .background(
                                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                                        )
                                )
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun GamesShelfHeader(
    title: String,
    subtitle: String,
    showChevron: Boolean,
    horizontalPadding: Dp,
    onClick: (() -> Unit)?
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = horizontalPadding, vertical = 6.dp)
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
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                    modifier = Modifier.size(22.dp)
                )
            }
        }
        if (subtitle.isNotBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 14.sp,
                    lineHeight = 18.sp,
                    letterSpacing = 0.sp
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}

@Composable
private fun GamesCompactLockupRow(
    app: AppInfo,
    onClick: () -> Unit
) {
    val subtitle = rememberLocalizedGameSubtitle(app)
    val actionApp = rememberCleanPriceApp(app)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .appContextClickable(app = app, onClick = onClick)
            .padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SquircleAppIcon(
            url = app.iconUrl,
            name = cleanDisplayName(app.name),
            size = 58.dp
        )

        Spacer(Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = bidiSafeGameTitle(app.name),
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 15.5.sp,
                    lineHeight = 19.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 0.sp,
                    textDirection = TextDirection.ContentOrLtr
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 12.5.sp,
                    lineHeight = 16.sp,
                    letterSpacing = 0.sp,
                    textDirection = TextDirection.Content
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(Modifier.width(10.dp))

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            key(actionApp.packageName, actionApp.isFree, actionApp.formattedPrice) {
                GetButton(app = actionApp, compact = true)
            }
            if (app.offersIap == true) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.detail_in_app_purchases),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 8.5.sp,
                    lineHeight = 10.sp,
                    letterSpacing = 0.sp,
                    maxLines = 1
                )
            }
        }
    }
}

/* -------------------------------------------------------------------------- *
 * Skeletons & Error Retry Card
 * -------------------------------------------------------------------------- */

@Composable
private fun GamesInitialLoadingSkeleton(horizontalPadding: Dp) {
    IosShimmerGroup {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPadding)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(4) {
                    IosShimmerBox(
                        modifier = Modifier
                            .width(92.dp)
                            .height(34.dp),
                        shape = GAMES_RIBBON_CHIP_SHAPE
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            IosShimmerBox(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(396.dp),
                shape = GAMES_HERO_CARD_SHAPE
            )
            Spacer(Modifier.height(20.dp))
            IosShimmerBox(
                modifier = Modifier
                    .width(180.dp)
                    .height(22.dp),
                shape = GAMES_SKELETON_SHAPE
            )
            Spacer(Modifier.height(12.dp))
            repeat(3) {
                GamesSkeletonLockupRow()
                Spacer(Modifier.height(10.dp))
            }
        }
    }
}

@Composable
private fun GamesVerticalChartSkeletonSection(
    title: String,
    subtitle: String,
    horizontalPadding: Dp
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        AppsSectionDivider()
        Spacer(Modifier.height(10.dp))
        GamesShelfHeader(
            title = title,
            subtitle = subtitle,
            showChevron = false,
            horizontalPadding = horizontalPadding,
            onClick = null
        )
        Spacer(Modifier.height(10.dp))
        IosShimmerGroup {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPadding),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                repeat(3) {
                    IosShimmerBox(
                        modifier = Modifier
                            .width(166.dp)
                            .height(228.dp),
                        shape = GAMES_CHART_CARD_SHAPE
                    )
                }
            }
        }
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun GamesShelfSkeletonSection(
    title: String,
    subtitle: String,
    horizontalPadding: Dp
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        AppsSectionDivider()
        Spacer(Modifier.height(10.dp))
        GamesShelfHeader(
            title = title,
            subtitle = subtitle,
            showChevron = false,
            horizontalPadding = horizontalPadding,
            onClick = null
        )
        Spacer(Modifier.height(6.dp))
        IosShimmerGroup {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPadding)
            ) {
                repeat(3) {
                    GamesSkeletonLockupRow()
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun GamesSkeletonLockupRow() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IosShimmerBox(
            modifier = Modifier.size(58.dp),
            shape = RoundedCornerShape(13.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            IosShimmerBox(
                modifier = Modifier
                    .fillMaxWidth(0.62f)
                    .height(15.dp),
                shape = GAMES_SKELETON_SHAPE
            )
            Spacer(Modifier.height(6.dp))
            IosShimmerBox(
                modifier = Modifier
                    .fillMaxWidth(0.42f)
                    .height(12.dp),
                shape = GAMES_SKELETON_SHAPE
            )
        }
        Spacer(Modifier.width(12.dp))
        IosShimmerBox(
            modifier = Modifier
                .width(68.dp)
                .height(28.dp),
            shape = CircleShape
        )
    }
}

@Composable
private fun GamesErrorRetryCard(onRetry: () -> Unit) {
    val colors = LocalAppColors.current
    val cardBg = if (colors.isDark) Color(0xFF1C1C1E) else Color(0xFFF2F2F7)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 48.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(cardBg)
            .padding(horizontal = 24.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Rounded.SportsEsports,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(40.dp)
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.games_load_error),
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.sp
            ),
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = onRetry,
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = Color(0xFF0A84FF),
                contentColor = Color.White
            )
        ) {
            Icon(
                imageVector = Icons.Rounded.Refresh,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(text = stringResource(R.string.common_retry))
        }
    }
}

private tailrec fun Context.findGamesActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findGamesActivity()
    else -> null
}
