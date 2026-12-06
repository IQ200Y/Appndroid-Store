package com.ios27.appstore.ui.screens

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ios27.appstore.R
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.EditorialStory
import com.ios27.appstore.data.model.formatArcadeHeadline
import com.ios27.appstore.data.model.toImmutableList
import com.ios27.appstore.data.network.NetworkMonitor
import com.ios27.appstore.data.repository.AppRepository
import com.ios27.appstore.data.settings.AppVisibilityManager
import com.ios27.appstore.data.settings.CategoryLocalizer
import com.ios27.appstore.ui.components.ARCADE_CATEGORY_TILES_SPEC
import com.ios27.appstore.ui.components.ARCADE_FILTER_CATEGORIES
import com.ios27.appstore.ui.components.ArcadeCategoryPillBar
import com.ios27.appstore.ui.components.ArcadeCategoryTileGrid
import com.ios27.appstore.ui.components.ArcadeCompactCategoryHeader
import com.ios27.appstore.ui.components.ArcadeExploreCollectionsCarousel
import com.ios27.appstore.ui.components.ArcadeFeaturedGamesCarousel
import com.ios27.appstore.ui.components.ArcadeGameOfTheDayCard
import com.ios27.appstore.ui.components.ArcadeGameSpotlightCard
import com.ios27.appstore.ui.components.ArcadeHeroHeader
import com.ios27.appstore.ui.components.ArcadePopularShowcaseCarousel
import com.ios27.appstore.ui.components.ArcadeSectionDivider
import com.ios27.appstore.ui.components.ArcadeSectionHeader
import com.ios27.appstore.ui.components.ArcadeShelfPagerGrid
import com.ios27.appstore.ui.components.ArcadeStickyTopBar
import com.ios27.appstore.ui.components.IosProgressiveStatusBarBlur
import com.ios27.appstore.ui.components.IosPullToRefreshBox
import com.ios27.appstore.ui.components.IosShimmerBox
import com.ios27.appstore.ui.components.IosShimmerGroup
import com.ios27.appstore.ui.components.OfflineStateView
import com.ios27.appstore.ui.components.RankedAppRow
import com.ios27.appstore.ui.theme.AppTypography
import com.ios27.appstore.ui.theme.LocalAppColors
import com.ios27.appstore.ui.theme.LocalAppWindowLayout
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import com.ios27.appstore.ui.theme.TabletCenteredContainer
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.launch

private val ARCADE_SHIMMER_ROW_SHAPE = RoundedCornerShape(14.dp)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ArcadeScreenContent(
    repository: AppRepository,
    @Suppress("UNUSED_PARAMETER") catalogSize: Int = 0,
    onOpenApp: (AppInfo) -> Unit,
    onOpenAccount: () -> Unit,
    onOpenShelf: (String) -> Unit,
    @Suppress("UNUSED_PARAMETER") onOpenStory: (EditorialStory) -> Unit,
    isTabActive: Boolean = true
) {
    val context = LocalContext.current
    val application = context.applicationContext as Application
    val owner = (context.findActivity() as? ViewModelStoreOwner)
        ?: LocalViewModelStoreOwner.current
        ?: error("No ViewModelStoreOwner available for ArcadeViewModel")
    val viewModelKey = remember(repository) { "arcade-${System.identityHashCode(repository)}" }
    val viewModel: ArcadeViewModel = viewModel(
        viewModelStoreOwner = owner,
        key = viewModelKey,
        factory = remember(application, repository) { ArcadeViewModel.factory(application, repository) }
    )

    val uiState by viewModel.uiState.collectAsState()
    val isOnline by NetworkMonitor.isOnline.collectAsState()
    val visibility by AppVisibilityManager.state.collectAsState()
    val selectedCategory by viewModel.selectedCategory.collectAsState()
    val categoryUi by viewModel.categoryState.collectAsState()

    val layout = LocalAppWindowLayout.current
    val listState = rememberLazyListState()
    val screenHaze = rememberHazeState()
    val scope = rememberCoroutineScope()
    val colors = LocalAppColors.current
    val canvasBackground = if (colors.isDark) Color(0xFF000000) else Color(0xFFFFFFFF)
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    val isCategoryFiltered = selectedCategory != "All Games"
    val density = LocalDensity.current
    val stickyHeroThresholdPx = with(density) { 280.dp.toPx() }
    val stickyCompactThresholdPx = with(density) { 56.dp.toPx() }
    val heroHeaderFadeDistancePx = with(density) { 44.dp.toPx() }
    val topChartsLeadOffsetPx = with(density) { 225.dp.roundToPx() }

    val heroHeaderAlpha: () -> Float = remember(listState, heroHeaderFadeDistancePx) {
        {
            if (listState.firstVisibleItemIndex > 0) 0f
            else (1f - (listState.firstVisibleItemScrollOffset / heroHeaderFadeDistancePx))
                .coerceIn(0f, 1f)
        }
    }

    val showStickyTopBar by remember(listState, stickyHeroThresholdPx, stickyCompactThresholdPx, isCategoryFiltered, layout.isTablet) {
        derivedStateOf {
            if (layout.isTablet) false
            else {
                val threshold = if (isCategoryFiltered) stickyCompactThresholdPx else stickyHeroThresholdPx
                listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > threshold
            }
        }
    }
    val dockState = com.ios27.appstore.ui.components.LocalActiveDownloadsDockState.current
    LaunchedEffect(dockState, showStickyTopBar, isCategoryFiltered) {
        dockState?.updateTabScrolled(3, showStickyTopBar || isCategoryFiltered)
    }
    val tabletBlurThresholdPx = with(density) { 40.dp.toPx() }
    val showStatusBarProgressiveBlur by remember(listState, showStickyTopBar, isCategoryFiltered, layout.isTablet, tabletBlurThresholdPx) {
        derivedStateOf {
            if (layout.isTablet) {
                isCategoryFiltered ||
                    listState.firstVisibleItemIndex > 0 ||
                    listState.firstVisibleItemScrollOffset > tabletBlurThresholdPx
            } else {
                !showStickyTopBar && (
                    isCategoryFiltered ||
                        listState.firstVisibleItemIndex > 0 ||
                        listState.firstVisibleItemScrollOffset > 0
                    )
            }
        }
    }

    val pullState = rememberPullToRefreshState()
    val isPullHeaderExposed by remember(pullState, uiState.isRefreshing, isCategoryFiltered) {
        derivedStateOf {
            !isCategoryFiltered && (uiState.isRefreshing || pullState.distanceFraction > 0.25f)
        }
    }

    // Status bar icons: dark icons on light surface when Hero is collapsed or scrolled past,
    // or when pull-to-refresh exposes the light canvas above the hero banner.
    val view = LocalView.current
    LaunchedEffect(isTabActive, showStickyTopBar, isCategoryFiltered, isPullHeaderExposed, colors.isDark) {
        val window = view.context.findActivity()?.window ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, view)
        controller.isAppearanceLightStatusBars = if (!isTabActive) {
            !colors.isDark
        } else if (!colors.isDark) {
            isCategoryFiltered || showStickyTopBar || isPullHeaderExposed
        } else {
            false
        }
    }
    DisposableEffect(colors.isDark) {
        onDispose {
            val window = view.context.findActivity()?.window ?: return@onDispose
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !colors.isDark
        }
    }

    fun selectCategoryAndScrollTop(category: String) {
        if (selectedCategory != category) {
            viewModel.selectCategory(category)
            scope.launch { listState.scrollToItem(0, 0) }
        }
    }

    suspend fun jumpToTopCharts() {
        if (selectedCategory != "All Games") {
            viewModel.selectCategory("All Games")
            listState.scrollToItem(0, 0)
        }
        if (listState.firstVisibleItemIndex > 5) {
            listState.scrollToItem(5)
        }
        listState.animateScrollToItem(2, topChartsLeadOffsetPx)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(canvasBackground)
    ) {
        if (!isOnline) {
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
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(top = layout.activeTopNavBarClearance)
                        .statusBarsPadding()
                        .padding(horizontal = 20.dp)
                        .padding(top = 12.dp, bottom = 8.dp),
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
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        } else {
        val categoryApps = remember(categoryUi.apps, visibility) {
            visibility.filterDiscovery(categoryUi.apps).toImmutableList()
        }
        val chunkedCategory = remember(categoryApps) {
            categoryApps.chunked(2)
        }
        val visibleEditorsApps = remember(uiState.editorsApps, visibility) {
            visibility.filterDiscovery(uiState.editorsApps).toImmutableList()
        }
        val visibleTopArcadeApps = remember(uiState.topArcadeApps, visibility) {
            visibility.filterDiscovery(uiState.topArcadeApps).toImmutableList()
        }
        val visibleNewApps = remember(uiState.newApps, visibility) {
            visibility.filterDiscovery(uiState.newApps).toImmutableList()
        }
        val visibleSpotlightGame = remember(uiState.spotlightGame, visibility) {
            uiState.spotlightGame?.takeIf { !visibility.isExcludedFromDiscovery(it.packageName) }
        }
        val visibleClassicsApps = remember(uiState.classicsApps, visibility) {
            visibility.filterDiscovery(uiState.classicsApps).toImmutableList()
        }
        val visibleFeaturedCards = remember(uiState.featuredCarouselCards, visibility) {
            visibility.filterDiscoveryBy(uiState.featuredCarouselCards) { it.app }.toImmutableList()
        }
        val visiblePopularShowcases = remember(uiState.popularShowcases, visibility) {
            visibility.filterDiscoveryBy(uiState.popularShowcases) { it.app }.toImmutableList()
        }
        val visibleGameOfTheDay = remember(uiState.gameOfTheDay, visibility) {
            uiState.gameOfTheDay?.takeIf { !visibility.isExcludedFromDiscovery(it.packageName) }
        }
        val visibleSportsApps = remember(uiState.sportsApps, visibility) {
            visibility.filterDiscovery(uiState.sportsApps).toImmutableList()
        }
        val visibleFamilyApps = remember(uiState.familyApps, visibility) {
            visibility.filterDiscovery(uiState.familyApps).toImmutableList()
        }
        val visibleCozyApps = remember(uiState.cozyApps, visibility) {
            visibility.filterDiscovery(uiState.cozyApps).toImmutableList()
        }
        val visiblePuzzleApps = remember(uiState.puzzleApps, visibility) {
            visibility.filterDiscovery(uiState.puzzleApps).toImmutableList()
        }
        val visibleUpdatedApps = remember(uiState.updatedApps, visibility) {
            visibility.filterDiscovery(uiState.updatedApps).toImmutableList()
        }
        val visibleForYouApps = remember(uiState.forYouApps, visibility) {
            visibility.filterDiscovery(uiState.forYouApps).toImmutableList()
        }
        IosPullToRefreshBox(
            isRefreshing = uiState.isRefreshing,
            onRefresh = { viewModel.refresh() },
            state = pullState,
            isFullBleedUnderStatusBar = !isCategoryFiltered,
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
                // 1. Theatrical Panoramic Hero (All Games) OR Compact Category Header (Category Filtered)
                if (!isCategoryFiltered) {
                    item(key = "arcade-hero", contentType = "hero") {
                        ArcadeHeroHeader(
                            heroBanners = uiState.heroBanners,
                            headerAlpha = heroHeaderAlpha,
                            onExploreClick = { scope.launch { jumpToTopCharts() } },
                            onOpenAccount = onOpenAccount
                        )
                    }
                } else {
                    item(key = "arcade-compact-category-header", contentType = "compact-header") {
                        TabletCenteredContainer {
                            ArcadeCompactCategoryHeader(
                                category = selectedCategory,
                                onOpenAccount = onOpenAccount
                            )
                        }
                    }
                }

                // 2. Interactive GAME_* Category Filter Pills
                item(key = "arcade-category-pills", contentType = "category-pills") {
                    Spacer(Modifier.height(if (isCategoryFiltered) 10.dp else 16.dp))
                    TabletCenteredContainer {
                        ArcadeCategoryPillBar(
                            categories = ARCADE_FILTER_CATEGORIES,
                            selectedCategory = selectedCategory,
                            onSelect = { category ->
                                if (category == "All Games") {
                                    selectCategoryAndScrollTop("All Games")
                                } else {
                                    onOpenShelf("category:GAME:$category")
                                }
                            }
                        )
                    }
                    Spacer(Modifier.height(if (isCategoryFiltered) 16.dp else 22.dp))
                }

                if (isCategoryFiltered) {
                    val categoryFeedKey = categoryUi.feedKey

                    // Single unified ranked list (#1..#40) with ZERO duplicate games!
                    item(key = "category-header-$selectedCategory", contentType = "section-header") {
                        TabletCenteredContainer {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                val localizedSelectedCategory = CategoryLocalizer.localizedCategoryName(selectedCategory)
                                ArcadeSectionHeader(
                                    title = stringResource(R.string.arcade_top_category_games_fmt, localizedSelectedCategory),
                                    subtitle = stringResource(R.string.arcade_top_category_games_sub),
                                    showChevron = true,
                                    onClick = { onOpenShelf(categoryFeedKey) }
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }

                    if (categoryApps.isNotEmpty()) {
                        if (layout.isTablet) {
                            itemsIndexed(
                                items = chunkedCategory,
                                key = { rowIdx, row -> "cat-tablet-$selectedCategory-$rowIdx-${row.firstOrNull()?.packageName}" },
                                contentType = { _, _ -> "ranked-row-tablet" }
                            ) { rowIdx, pair ->
                                TabletCenteredContainer {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = layout.horizontalPadding),
                                        horizontalArrangement = Arrangement.spacedBy(24.dp)
                                    ) {
                                        pair.forEachIndexed { colIdx, app ->
                                            Box(modifier = Modifier.weight(1f)) {
                                                RankedAppRow(
                                                    rank = rowIdx * 2 + colIdx + 1,
                                                    app = app,
                                                    onAppClick = onOpenApp,
                                                    enableSharedTransition = false
                                                )
                                            }
                                        }
                                        if (pair.size == 1) {
                                            Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                                Spacer(Modifier.height(2.dp))
                            }
                        } else {
                            itemsIndexed(
                                items = categoryApps,
                                key = { _, it -> "cat-$selectedCategory-${it.packageName}" },
                                contentType = { _, _ -> "ranked-row" }
                            ) { index, app ->
                                RankedAppRow(
                                    rank = index + 1,
                                    app = app,
                                    onAppClick = onOpenApp,
                                    enableSharedTransition = false
                                )
                                Spacer(Modifier.height(2.dp))
                            }
                        }
                    }

                    item(key = "category-footer-$selectedCategory", contentType = "category-footer") {
                        TabletCenteredContainer {
                            if (categoryUi.loading || categoryUi.hasMore) {
                                LaunchedEffect(categoryFeedKey, categoryApps.size, categoryUi.hasMore) {
                                    if (categoryUi.hasMore && categoryApps.size < 40) {
                                        viewModel.loadMoreCategory()
                                    }
                                }
                                IosShimmerGroup {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(if (categoryApps.isEmpty()) 480.dp else 56.dp),
                                        contentAlignment = if (categoryApps.isEmpty()) Alignment.TopCenter else Alignment.Center
                                    ) {
                                        if (isTabActive) {
                                            IosShimmerBox(
                                                modifier = Modifier
                                                    .then(if (categoryApps.isEmpty()) Modifier.padding(top = 64.dp) else Modifier)
                                                    .fillMaxWidth()
                                                    .padding(horizontal = layout.horizontalPadding)
                                                    .height(if (categoryApps.isEmpty()) 76.dp else 44.dp),
                                                shape = ARCADE_SHIMMER_ROW_SHAPE
                                            )
                                        }
                                    }
                                }
                            } else if (categoryApps.isEmpty()) {
                                Box(Modifier.fillMaxWidth().height(480.dp)) {
                                    EmptyState(
                                        stringResource(
                                            R.string.arcade_no_games_in_cat_fmt,
                                            CategoryLocalizer.localizedCategoryName(selectedCategory)
                                        )
                                    )
                                }
                            }
                        }
                    }
                } else {
                    // 3. "Editor's Picks" (>) — quality-gated live picks
                    if (visibleEditorsApps.isNotEmpty()) {
                        item(key = "sec3-editors-picks", contentType = "shelf-pager-plain") {
                            TabletCenteredContainer {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    ArcadeSectionHeader(
                                        title = stringResource(R.string.arcade_editors_picks),
                                        showChevron = true,
                                        onClick = { onOpenShelf("editors_picks_games") }
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    ArcadeShelfPagerGrid(
                                        apps = visibleEditorsApps,
                                        ranked = false,
                                        showEyebrow = false,
                                        onAppClick = onOpenApp
                                    )
                                }
                            }
                            Spacer(Modifier.height(32.dp))
                        }
                    }

                    // 4. "Top Arcade Games" (>) — ranked 1..15 live Play chart
                    if (visibleTopArcadeApps.isNotEmpty()) {
                        item(key = "sec4-top-arcade", contentType = "shelf-pager-ranked") {
                            TabletCenteredContainer {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    ArcadeSectionDivider()
                                    Spacer(Modifier.height(18.dp))
                                    ArcadeSectionHeader(
                                        title = stringResource(R.string.arcade_top_arcade_games),
                                        showChevron = true,
                                        onClick = { onOpenShelf("top_arcade_games") }
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    ArcadeShelfPagerGrid(
                                        apps = visibleTopArcadeApps,
                                        ranked = true,
                                        showEyebrow = true,
                                        onAppClick = onOpenApp
                                    )
                                }
                            }
                            Spacer(Modifier.height(32.dp))
                        }
                    }

                    // 5. "New & Noteworthy" ("Fresh releases & big updates")
                    if (visibleNewApps.isNotEmpty()) {
                        item(key = "sec5-new-noteworthy", contentType = "shelf-pager-eyebrow") {
                            TabletCenteredContainer {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    ArcadeSectionDivider()
                                    Spacer(Modifier.height(18.dp))
                                    ArcadeSectionHeader(
                                        title = stringResource(R.string.arcade_new_noteworthy),
                                        subtitle = stringResource(R.string.arcade_new_noteworthy_sub),
                                        showChevron = true,
                                        onClick = { onOpenShelf("new_free_games") }
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    ArcadeShelfPagerGrid(
                                        apps = visibleNewApps,
                                        ranked = false,
                                        showEyebrow = true,
                                        onAppClick = onOpenApp
                                    )
                                }
                            }
                            Spacer(Modifier.height(32.dp))
                        }
                    }

                    // 6. Full-Bleed Editorial Feature Card #1 ("Game Spotlight", 310.dp)
                    if (visibleSpotlightGame != null) {
                        item(key = "sec6-game-spotlight", contentType = "spotlight-card") {
                            TabletCenteredContainer {
                                ArcadeGameSpotlightCard(
                                    app = visibleSpotlightGame,
                                    artworkUrl = uiState.spotlightArtUrl,
                                    onClick = { onOpenApp(visibleSpotlightGame) }
                                )
                            }
                            Spacer(Modifier.height(32.dp))
                        }
                    }

                    // 7. "Explore Collections" (5 genre-matched editorial cards, 216x236)
                    item(key = "sec7-explore-collections", contentType = "explore-collections") {
                        TabletCenteredContainer {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                ArcadeSectionHeader(title = stringResource(R.string.arcade_explore_collections))
                                ArcadeExploreCollectionsCarousel(
                                    collections = uiState.exploreCollections,
                                    onCollectionClick = { card -> onOpenShelf(card.feedKey) }
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }

                    // 8. "Beloved Classics" ("Timeless hits players love")
                    if (visibleClassicsApps.isNotEmpty()) {
                        item(key = "sec8-beloved-classics", contentType = "shelf-pager-plain") {
                            TabletCenteredContainer {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    ArcadeSectionDivider()
                                    Spacer(Modifier.height(18.dp))
                                    ArcadeSectionHeader(
                                        title = stringResource(R.string.arcade_beloved_classics),
                                        subtitle = stringResource(R.string.arcade_beloved_classics_sub),
                                        showChevron = true,
                                        onClick = { onOpenShelf("arcade_collection:classics") }
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    ArcadeShelfPagerGrid(
                                        apps = visibleClassicsApps,
                                        ranked = false,
                                        showEyebrow = false,
                                        onAppClick = onOpenApp
                                    )
                                }
                            }
                            Spacer(Modifier.height(32.dp))
                        }
                    }

                    // 9. "Categories" (2x2 Luminous Tiles with Colorful Glossy 2.5D Artwork)
                    item(key = "sec9-categories", contentType = "categories-grid") {
                        TabletCenteredContainer {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                ArcadeSectionHeader(title = stringResource(R.string.arcade_categories))
                                Spacer(Modifier.height(10.dp))
                                ArcadeCategoryTileGrid(
                                    pages = ARCADE_CATEGORY_TILES_SPEC,
                                    onCategoryClick = { cat -> onOpenShelf("category:GAME:$cat") }
                                )
                            }
                        }
                        Spacer(Modifier.height(32.dp))
                    }

                    // 10. "Featured Games" Editorial Carousel (332.dp x 296.dp, verified 16:9 studio art)
                    if (visibleFeaturedCards.isNotEmpty()) {
                        item(key = "sec10-featured-games", contentType = "featured-games") {
                            TabletCenteredContainer {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    ArcadeSectionHeader(title = stringResource(R.string.arcade_featured_games))
                                    ArcadeFeaturedGamesCarousel(
                                        cards = visibleFeaturedCards,
                                        onCardClick = onOpenApp
                                    )
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                    }

                    // 11. "Popular Games" (Wide 16:9 verified landscape studio banners, unique headlines)
                    if (visiblePopularShowcases.isNotEmpty()) {
                        item(key = "sec11-popular-games", contentType = "popular-games") {
                            TabletCenteredContainer {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    ArcadeSectionHeader(
                                        title = stringResource(R.string.arcade_popular_games),
                                        subtitle = stringResource(R.string.arcade_popular_games_sub),
                                        showChevron = true,
                                        onClick = { onOpenShelf("arcade") }
                                    )
                                    ArcadePopularShowcaseCarousel(
                                        cards = visiblePopularShowcases,
                                        onAppClick = onOpenApp
                                    )
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                    }

                    // 12. Jewel-Like "Game of the Day" Studio Card (300.dp, pre-blurred featureGraphic backdrop)
                    if (visibleGameOfTheDay != null) {
                        item(key = "sec12-game-of-the-day", contentType = "game-of-the-day") {
                            TabletCenteredContainer {
                                ArcadeGameOfTheDayCard(
                                    app = visibleGameOfTheDay,
                                    featureGraphicUrl = uiState.gameOfTheDayBanner,
                                    onClick = { onOpenApp(visibleGameOfTheDay) }
                                )
                            }
                            Spacer(Modifier.height(32.dp))
                        }
                    }

                    // 13. Curated Live GAME_* Mood Shelves
                    if (visibleSportsApps.isNotEmpty()) {
                        item(key = "sec13a-sports-games", contentType = "shelf-pager-plain") {
                            TabletCenteredContainer {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    ArcadeSectionDivider()
                                    Spacer(Modifier.height(18.dp))
                                    ArcadeSectionHeader(
                                        title = stringResource(R.string.arcade_great_sports_games),
                                        subtitle = stringResource(R.string.arcade_great_sports_games_sub),
                                        showChevron = true,
                                        onClick = { onOpenShelf("category:GAME:Sports") }
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    ArcadeShelfPagerGrid(
                                        apps = visibleSportsApps,
                                        ranked = false,
                                        showEyebrow = false,
                                        onAppClick = onOpenApp
                                    )
                                }
                            }
                            Spacer(Modifier.height(32.dp))
                        }
                    }

                    if (visibleFamilyApps.isNotEmpty()) {
                        item(key = "sec13b-family-fun", contentType = "shelf-pager-plain") {
                            TabletCenteredContainer {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    ArcadeSectionDivider()
                                    Spacer(Modifier.height(18.dp))
                                    ArcadeSectionHeader(
                                        title = stringResource(R.string.arcade_family_fun),
                                        subtitle = stringResource(R.string.arcade_family_fun_sub),
                                        showChevron = true,
                                        onClick = { onOpenShelf("category:GAME:Family") }
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    ArcadeShelfPagerGrid(
                                        apps = visibleFamilyApps,
                                        ranked = false,
                                        showEyebrow = false,
                                        onAppClick = onOpenApp
                                    )
                                }
                            }
                            Spacer(Modifier.height(32.dp))
                        }
                    }

                    if (visibleCozyApps.isNotEmpty()) {
                        item(key = "sec13c-cozy-relaxing", contentType = "shelf-pager-plain") {
                            TabletCenteredContainer {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    ArcadeSectionDivider()
                                    Spacer(Modifier.height(18.dp))
                                    ArcadeSectionHeader(
                                        title = stringResource(R.string.arcade_cozy_relaxing),
                                        subtitle = stringResource(R.string.arcade_cozy_relaxing_sub),
                                        showChevron = true,
                                        onClick = { onOpenShelf("arcade_collection:cozy") }
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    ArcadeShelfPagerGrid(
                                        apps = visibleCozyApps,
                                        ranked = false,
                                        showEyebrow = false,
                                        onAppClick = onOpenApp
                                    )
                                }
                            }
                            Spacer(Modifier.height(32.dp))
                        }
                    }

                    if (visiblePuzzleApps.isNotEmpty()) {
                        item(key = "sec13d-daily-puzzles", contentType = "shelf-pager-plain") {
                            TabletCenteredContainer {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    ArcadeSectionDivider()
                                    Spacer(Modifier.height(18.dp))
                                    ArcadeSectionHeader(
                                        title = stringResource(R.string.arcade_daily_puzzle),
                                        subtitle = stringResource(R.string.arcade_daily_puzzle_sub),
                                        showChevron = true,
                                        onClick = { onOpenShelf("arcade_collection:puzzle") }
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    ArcadeShelfPagerGrid(
                                        apps = visiblePuzzleApps,
                                        ranked = false,
                                        showEyebrow = false,
                                        onAppClick = onOpenApp
                                    )
                                }
                            }
                            Spacer(Modifier.height(32.dp))
                        }
                    }

                    if (visibleUpdatedApps.isNotEmpty()) {
                        item(key = "sec13e-recently-updated", contentType = "shelf-pager-plain") {
                            TabletCenteredContainer {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    ArcadeSectionDivider()
                                    Spacer(Modifier.height(18.dp))
                                    ArcadeSectionHeader(
                                        title = stringResource(R.string.arcade_recently_updated),
                                        subtitle = stringResource(R.string.arcade_recently_updated_sub),
                                        showChevron = true,
                                        onClick = { onOpenShelf("arcade_collection:updated") }
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    ArcadeShelfPagerGrid(
                                        apps = visibleUpdatedApps,
                                        ranked = false,
                                        showEyebrow = false,
                                        onAppClick = onOpenApp
                                    )
                                }
                            }
                            Spacer(Modifier.height(32.dp))
                        }
                    }

                    if (visibleForYouApps.isNotEmpty()) {
                        item(key = "sec13f-games-for-you", contentType = "shelf-pager-eyebrow") {
                            TabletCenteredContainer {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    ArcadeSectionDivider()
                                    Spacer(Modifier.height(18.dp))
                                    ArcadeSectionHeader(
                                        title = stringResource(R.string.arcade_games_for_you),
                                        showChevron = true,
                                        onClick = { onOpenShelf("arcade") }
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    ArcadeShelfPagerGrid(
                                        apps = visibleForYouApps,
                                        ranked = false,
                                        showEyebrow = true,
                                        onAppClick = onOpenApp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (isTabActive && showStatusBarProgressiveBlur) {
            IosProgressiveStatusBarBlur(
                hazeState = screenHaze,
                modifier = Modifier.align(Alignment.TopCenter),
                extraHeightBelowStatusBar = if (layout.useTopFloatingNavBar) {
                    layout.activeTopNavBarClearance + 10.dp
                } else {
                    68.dp
                }
            )
        }

        // Sticky Haze-frosted top bar pinned outside PullToRefresh/LazyColumn (Phone + Bottom only)
        if (!layout.isTablet && !layout.useTopFloatingNavBar) {
            ArcadeStickyTopBar(
                visible = isTabActive && showStickyTopBar,
                hazeState = screenHaze,
                onTopChartsClick = { onOpenShelf("top_free_games") }
            )
        }
        }
    }
}

/**
 * Produces natural, concise iOS-style editorial headlines (max 5–6 words) from
 * real Play taglines or canonical genre themes—never robotic `"Jump into X on Google Play"` copy.
 */
internal fun cleanShowcaseHeadline(app: AppInfo): String = formatArcadeHeadline(app)

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
