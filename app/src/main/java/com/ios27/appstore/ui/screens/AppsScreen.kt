package com.ios27.appstore.ui.screens

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlin.math.abs
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ios27.appstore.R
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.toImmutableList
import com.ios27.appstore.data.network.NetworkMonitor
import com.ios27.appstore.data.repository.AppRepository
import com.ios27.appstore.data.settings.AppVisibilityManager
import com.ios27.appstore.ui.components.APPS_CATEGORY_TILES
import com.ios27.appstore.ui.components.APPS_QUICK_CATEGORIES
import com.ios27.appstore.ui.components.AppsBrowseCategoriesGrid
import com.ios27.appstore.ui.components.AppsEditorialHeroCarousel
import com.ios27.appstore.ui.components.AppsEditorsChoiceSquircleGallery
import com.ios27.appstore.ui.components.AppsEventCarousel
import com.ios27.appstore.ui.components.AppsLargeHeader
import com.ios27.appstore.ui.components.AppsQuickCategoryPillsRow
import com.ios27.appstore.ui.components.AppsSectionDivider
import com.ios27.appstore.ui.components.AppsSectionHeader
import com.ios27.appstore.ui.components.AppsShelfPagerGrid
import androidx.compose.ui.graphics.graphicsLayer
import com.ios27.appstore.ui.components.IosProgressiveStatusBarBlur
import com.ios27.appstore.ui.components.rememberProgressiveBlurRevealState
import com.ios27.appstore.ui.components.IosPullToRefreshBox
import com.ios27.appstore.ui.components.IosShimmerGroup
import com.ios27.appstore.ui.components.OfflineStateView
import com.ios27.appstore.ui.theme.LocalAppColors
import com.ios27.appstore.ui.theme.LocalAppWindowLayout
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import com.ios27.appstore.ui.theme.TabletCenteredContainer
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

@Composable
internal fun AppsScreenContent(
    repository: AppRepository,
    @Suppress("UNUSED_PARAMETER") catalogSize: Int = 0,
    onOpenApp: (AppInfo) -> Unit,
    onOpenAccount: () -> Unit,
    onOpenShelf: (String) -> Unit,
    isTabActive: Boolean = true
) {
    val context = LocalContext.current
    val application = context.applicationContext as Application
    val owner = (context.findActivity() as? ViewModelStoreOwner)
        ?: LocalViewModelStoreOwner.current
        ?: error("No ViewModelStoreOwner available for AppsViewModel")
    val viewModelKey = remember(repository) { "apps-${System.identityHashCode(repository)}" }
    val viewModel: AppsViewModel = viewModel(
        viewModelStoreOwner = owner,
        key = viewModelKey,
        factory = remember(application, repository) { AppsViewModel.factory(application, repository) }
    )

    val uiState by viewModel.uiState.collectAsState()
    val isOnline by NetworkMonitor.isOnline.collectAsState()
    val visibility by AppVisibilityManager.state.collectAsState()
    val layout = LocalAppWindowLayout.current
    val listState = com.ios27.appstore.ui.components.rememberNestedPrefetchLazyListState(3)
    val density = LocalDensity.current
    val catIconSizePx = remember(density) { with(density) { 70.dp.roundToPx() }.coerceAtLeast(1) }
    LaunchedEffect(context, catIconSizePx) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val loader = coil.Coil.imageLoader(context)
            APPS_CATEGORY_TILES.forEach { tile ->
                loader.enqueue(
                    coil.request.ImageRequest.Builder(context)
                        .data(tile.iconRes)
                        .size(catIconSizePx, catIconSizePx)
                        .precision(coil.size.Precision.INEXACT)
                        .scale(coil.size.Scale.FIT)
                        .memoryCacheKey("apps-cat-icon|${tile.iconRes}|$catIconSizePx")
                        .build()
                )
            }
        }
    }
    val screenHaze = rememberHazeState()
    val colors = LocalAppColors.current
    val canvasBackground = if (colors.isDark) Color(0xFF000000) else Color(0xFFFFFFFF)
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val statusBlurThresholdPx = with(density) { 8.dp.toPx() }
    val dockState = com.ios27.appstore.ui.components.LocalActiveDownloadsDockState.current
    val dockScrollThresholdPx = with(density) { 84.dp.toPx() }
    val isHeaderScrolledOut by remember(listState, dockScrollThresholdPx) {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > dockScrollThresholdPx
        }
    }
    LaunchedEffect(dockState, isHeaderScrolledOut) {
        dockState?.updateTabScrolled(2, isHeaderScrolledOut)
    }
    val statusBlurReveal = rememberProgressiveBlurRevealState(listState)
    val lifecycleOwner = LocalLifecycleOwner.current
    var isLifecycleResumed by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isLifecycleResumed = true
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> isLifecycleResumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val liquidGlassCapabilities = LocalLiquidGlassConfig.current
    val canAutoPlayVideo = isTabActive &&
        isLifecycleResumed &&
        liquidGlassCapabilities.allowFeedAutoplayVideos &&
        !liquidGlassCapabilities.isBatterySaverOverrideActive
    val videoPositionsMs = remember { HashMap<String, Long>() }
    val candidateVideoSectionKey by remember(listState, canAutoPlayVideo) {
        derivedStateOf {
            if (!canAutoPlayVideo) return@derivedStateOf null
            val layoutInfo = listState.layoutInfo
            val viewportStart = layoutInfo.viewportStartOffset
            val viewportEnd = layoutInfo.viewportEndOffset
            val viewportCenter = (viewportStart + viewportEnd) / 2f
            var bestKey: String? = null
            var bestDist = Float.MAX_VALUE
            for (item in layoutInfo.visibleItemsInfo) {
                val key = item.key as? String ?: continue
                if (key != "sec2-hero-carousel" && key != "sec6-events-now" && key != "sec12-events-like") continue
                if (item.size <= 0) continue
                val visTop = maxOf(item.offset, viewportStart)
                val visBottom = minOf(item.offset + item.size, viewportEnd)
                val visibleFraction = (visBottom - visTop).coerceAtLeast(0).toFloat() / item.size.toFloat()
                if (visibleFraction <= 0.25f) continue
                val itemCenter = item.offset + item.size / 2f
                val dist = abs(itemCenter - viewportCenter)
                if (dist < bestDist) {
                    bestDist = dist
                    bestKey = key
                }
            }
            bestKey
        }
    }
    var settledVideoSectionKey by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(candidateVideoSectionKey, canAutoPlayVideo) {
        if (!canAutoPlayVideo || candidateVideoSectionKey == null) {
            settledVideoSectionKey = null
        } else {
            delay(180L)
            settledVideoSectionKey = candidateVideoSectionKey
        }
    }

    val view = LocalView.current
    LaunchedEffect(isTabActive, colors.isDark) {
        if (!isTabActive) return@LaunchedEffect
        val window = view.context.findActivity()?.window ?: return@LaunchedEffect
        WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !colors.isDark
    }
    DisposableEffect(colors.isDark) {
        onDispose {
            val window = view.context.findActivity()?.window ?: return@onDispose
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !colors.isDark
        }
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
                AppsLargeHeader(
                    onOpenAccount = onOpenAccount,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = layout.activeTopNavBarClearance)
                )
            }
        } else {
        val visibleHeroes = remember(uiState.heroes, visibility) {
            visibility.filterDiscoveryBy(uiState.heroes) { it.app }.toImmutableList()
        }
        val visibleEssentialApps = remember(uiState.essentialApps, visibility) {
            visibility.filterDiscovery(uiState.essentialApps).toImmutableList()
        }
        val visibleTopFreeApps = remember(uiState.topFreeApps, visibility) {
            visibility.filterDiscovery(uiState.topFreeApps).toImmutableList()
        }
        val visibleMissedApps = remember(uiState.missedApps, visibility) {
            visibility.filterDiscovery(uiState.missedApps).toImmutableList()
        }
        val visibleWhatsHappening = remember(uiState.whatsHappeningEvents, visibility) {
            visibility.filterDiscoveryBy(uiState.whatsHappeningEvents) { it.app }.toImmutableList()
        }
        val visibleLatestFindsApps = remember(uiState.latestFindsApps, visibility) {
            visibility.filterDiscovery(uiState.latestFindsApps).toImmutableList()
        }
        val visibleEditorsChoiceApps = remember(uiState.editorsChoiceApps, visibility) {
            visibility.filterDiscovery(uiState.editorsChoiceApps).toImmutableList()
        }
        val visibleFreshlyUpdatedApps = remember(uiState.freshlyUpdatedApps, visibility) {
            visibility.filterDiscovery(uiState.freshlyUpdatedApps).toImmutableList()
        }
        val visiblePopularApps = remember(uiState.popularApps, visibility) {
            visibility.filterDiscovery(uiState.popularApps).toImmutableList()
        }
        val visibleEventsLike = remember(uiState.eventsYouMightLike, visibility) {
            visibility.filterDiscoveryBy(uiState.eventsYouMightLike) { it.app }.toImmutableList()
        }
        val visibleAiApps = remember(uiState.aiApps, visibility) {
            visibility.filterDiscovery(uiState.aiApps).toImmutableList()
        }
        val visiblePopCultureApps = remember(uiState.popCultureApps, visibility) {
            visibility.filterDiscovery(uiState.popCultureApps).toImmutableList()
        }
        val visibleBetterDayApps = remember(uiState.betterDayApps, visibility) {
            visibility.filterDiscovery(uiState.betterDayApps).toImmutableList()
        }
        val visibleFitnessApps = remember(uiState.fitnessApps, visibility) {
            visibility.filterDiscovery(uiState.fitnessApps).toImmutableList()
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
                // 1. Large "Apps" Header (Phone only) + Quick Category Pills Row
                item(key = "sec1-header-and-pills", contentType = "apps-header-pills") {
                    TabletCenteredContainer {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            if (!layout.isTablet) {
                                AppsLargeHeader(
                                    onOpenAccount = onOpenAccount
                                )
                                Spacer(Modifier.height(6.dp))
                            } else {
                                Spacer(Modifier.height(if (layout.useTopFloatingNavBar) 4.dp else 12.dp))
                            }
                            AppsQuickCategoryPillsRow(
                                categories = APPS_QUICK_CATEGORIES,
                                onCategoryClick = { spec -> onOpenShelf(spec.feedKey) }
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }

                // 2. Editorial Hero Carousel (Text ABOVE Artwork)
                item(key = "sec2-hero-carousel", contentType = "apps-hero-carousel") {
                    val hasHeroArt = visibleHeroes.any { !it.artworkUrl.isNullOrBlank() }
                    if (hasHeroArt || uiState.isHeroLoading) {
                        TabletCenteredContainer {
                            AppsEditorialHeroCarousel(
                                heroes = visibleHeroes,
                                isHeroLoading = uiState.isHeroLoading,
                                onAppClick = onOpenApp,
                                isSectionVideoEligible = canAutoPlayVideo && settledVideoSectionKey == "sec2-hero-carousel",
                                savedPositionFor = { key -> videoPositionsMs[key] ?: 0L },
                                onSaveVideoPosition = { key, pos -> videoPositionsMs[key] = pos }
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                    }
                }

                // 3. Essential Apps >
                if (visibleEssentialApps.isNotEmpty()) {
                    item(key = "sec3-essential-apps", contentType = "apps-shelf-plain") {
                        TabletCenteredContainer {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                AppsSectionDivider()
                                Spacer(Modifier.height(18.dp))
                                AppsSectionHeader(
                                    title = stringResource(R.string.apps_essential),
                                    subtitle = stringResource(R.string.apps_essential_subtitle),
                                    showChevron = true,
                                    onClick = { onOpenShelf("apps_shelf:essential") }
                                )
                                Spacer(Modifier.height(8.dp))
                                AppsShelfPagerGrid(
                                    apps = visibleEssentialApps,
                                    ranked = false,
                                    onAppClick = onOpenApp
                                )
                            }
                        }
                        Spacer(Modifier.height(28.dp))
                    }
                }

                // 4. Top Free Apps > (Ranked 1..15)
                if (visibleTopFreeApps.isNotEmpty()) {
                    item(key = "sec4-top-free", contentType = "apps-shelf-ranked") {
                        TabletCenteredContainer {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                AppsSectionDivider()
                                Spacer(Modifier.height(18.dp))
                                AppsSectionHeader(
                                    title = stringResource(R.string.apps_top_free),
                                    showChevron = true,
                                    onClick = { onOpenShelf("top_free") }
                                )
                                Spacer(Modifier.height(8.dp))
                                AppsShelfPagerGrid(
                                    apps = visibleTopFreeApps,
                                    ranked = true,
                                    onAppClick = onOpenApp
                                )
                            }
                        }
                        Spacer(Modifier.height(28.dp))
                    }
                }

                // 5. Apps You Might Have Missed >
                if (visibleMissedApps.isNotEmpty()) {
                    item(key = "sec5-missed-apps", contentType = "apps-shelf-plain") {
                        TabletCenteredContainer {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                AppsSectionDivider()
                                Spacer(Modifier.height(18.dp))
                                AppsSectionHeader(
                                    title = stringResource(R.string.apps_missed),
                                    subtitle = stringResource(R.string.apps_missed_subtitle),
                                    showChevron = true,
                                    onClick = { onOpenShelf("apps_shelf:missed") }
                                )
                                Spacer(Modifier.height(8.dp))
                                AppsShelfPagerGrid(
                                    apps = visibleMissedApps,
                                    ranked = false,
                                    onAppClick = onOpenApp
                                )
                            }
                        }
                        Spacer(Modifier.height(28.dp))
                    }
                }

                // 6. What's Happening Now (In-App Events Carousel #1)
                if (visibleWhatsHappening.isNotEmpty()) {
                    item(key = "sec6-events-now", contentType = "apps-events-carousel") {
                        TabletCenteredContainer {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                AppsSectionDivider()
                                Spacer(Modifier.height(18.dp))
                                AppsSectionHeader(title = stringResource(R.string.apps_whats_happening_now))
                                Spacer(Modifier.height(0.dp))
                                AppsEventCarousel(
                                    events = visibleWhatsHappening,
                                    onAppClick = onOpenApp,
                                    isSectionVideoEligible = canAutoPlayVideo && settledVideoSectionKey == "sec6-events-now",
                                    savedPositionFor = { key -> videoPositionsMs[key] ?: 0L },
                                    onSaveVideoPosition = { key, pos -> videoPositionsMs[key] = pos }
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                    }
                }

                // 7. Browse Categories > (2-Row Horizontal 2.5D Gradient Tiles Grid)
                item(key = "sec7-browse-categories", contentType = "apps-categories-grid") {
                    TabletCenteredContainer {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            AppsSectionDivider()
                            Spacer(Modifier.height(18.dp))
                            AppsSectionHeader(
                                title = stringResource(R.string.apps_browse_categories),
                                showChevron = true,
                                onClick = { onOpenShelf("top_free") }
                            )
                            Spacer(Modifier.height(12.dp))
                            AppsBrowseCategoriesGrid(
                                tiles = APPS_CATEGORY_TILES,
                                onTileClick = { tile -> onOpenShelf(tile.feedKey) }
                            )
                        }
                    }
                    Spacer(Modifier.height(28.dp))
                }

                // 8. Our Latest Finds >
                if (visibleLatestFindsApps.isNotEmpty()) {
                    item(key = "sec8-latest-finds", contentType = "apps-shelf-plain") {
                        TabletCenteredContainer {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                AppsSectionDivider()
                                Spacer(Modifier.height(18.dp))
                                AppsSectionHeader(
                                    title = stringResource(R.string.apps_latest_finds),
                                    subtitle = stringResource(R.string.apps_latest_finds_subtitle),
                                    showChevron = true,
                                    onClick = { onOpenShelf("apps_shelf:latest_finds") }
                                )
                                Spacer(Modifier.height(8.dp))
                                AppsShelfPagerGrid(
                                    apps = visibleLatestFindsApps,
                                    ranked = false,
                                    onAppClick = onOpenApp
                                )
                            }
                        }
                        Spacer(Modifier.height(28.dp))
                    }
                }

                // 9. Editors' Choice Apps > (Giant Squircle Gallery LazyRow)
                if (visibleEditorsChoiceApps.isNotEmpty()) {
                    item(key = "sec9-editors-choice", contentType = "apps-editors-gallery") {
                        TabletCenteredContainer {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                AppsSectionDivider()
                                Spacer(Modifier.height(18.dp))
                                AppsSectionHeader(
                                    title = stringResource(R.string.apps_editors_choice),
                                    subtitle = stringResource(R.string.apps_editors_choice_subtitle),
                                    showChevron = true,
                                    onClick = { onOpenShelf("apps_shelf:editors_choice") }
                                )
                                Spacer(Modifier.height(2.dp))
                                AppsEditorsChoiceSquircleGallery(
                                    apps = visibleEditorsChoiceApps,
                                    onAppClick = onOpenApp
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                    }
                }

                // 10. Freshly Updated Apps > (Paid + Free Mix)
                if (visibleFreshlyUpdatedApps.isNotEmpty()) {
                    item(key = "sec10-freshly-updated", contentType = "apps-shelf-plain") {
                        TabletCenteredContainer {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                AppsSectionDivider()
                                Spacer(Modifier.height(18.dp))
                                AppsSectionHeader(
                                    title = stringResource(R.string.apps_freshly_updated),
                                    subtitle = stringResource(R.string.apps_freshly_updated_subtitle),
                                    showChevron = true,
                                    onClick = { onOpenShelf("apps_shelf:freshly_updated") }
                                )
                                Spacer(Modifier.height(8.dp))
                                AppsShelfPagerGrid(
                                    apps = visibleFreshlyUpdatedApps,
                                    ranked = false,
                                    onAppClick = onOpenApp
                                )
                            }
                        }
                        Spacer(Modifier.height(28.dp))
                    }
                }

                // 11. Popular Apps >
                if (visiblePopularApps.isNotEmpty()) {
                    item(key = "sec11-popular-apps", contentType = "apps-shelf-plain") {
                        TabletCenteredContainer {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                AppsSectionDivider()
                                Spacer(Modifier.height(18.dp))
                                AppsSectionHeader(
                                    title = stringResource(R.string.apps_popular),
                                    showChevron = true,
                                    onClick = { onOpenShelf("apps_shelf:popular") }
                                )
                                Spacer(Modifier.height(8.dp))
                                AppsShelfPagerGrid(
                                    apps = visiblePopularApps,
                                    ranked = false,
                                    onAppClick = onOpenApp
                                )
                            }
                        }
                        Spacer(Modifier.height(28.dp))
                    }
                }

                // 12. Events You Might Like (In-App Events Carousel #2)
                if (visibleEventsLike.isNotEmpty()) {
                    item(key = "sec12-events-like", contentType = "apps-events-carousel") {
                        TabletCenteredContainer {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                AppsSectionDivider()
                                Spacer(Modifier.height(18.dp))
                                AppsSectionHeader(title = stringResource(R.string.today_editorial_events_you_might_like))
                                Spacer(Modifier.height(0.dp))
                                AppsEventCarousel(
                                    events = visibleEventsLike,
                                    onAppClick = onOpenApp,
                                    isSectionVideoEligible = canAutoPlayVideo && settledVideoSectionKey == "sec12-events-like",
                                    savedPositionFor = { key -> videoPositionsMs[key] ?: 0L },
                                    onSaveVideoPosition = { key, pos -> videoPositionsMs[key] = pos }
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                    }
                }

                // 13. Get Started With AI Apps >
                if (visibleAiApps.isNotEmpty()) {
                    item(key = "sec13-ai-apps", contentType = "apps-shelf-plain") {
                        TabletCenteredContainer {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                AppsSectionDivider()
                                Spacer(Modifier.height(18.dp))
                                AppsSectionHeader(
                                    title = stringResource(R.string.apps_ai),
                                    subtitle = stringResource(R.string.apps_ai_subtitle),
                                    showChevron = true,
                                    onClick = { onOpenShelf("apps_shelf:ai_apps") }
                                )
                                Spacer(Modifier.height(8.dp))
                                AppsShelfPagerGrid(
                                    apps = visibleAiApps,
                                    ranked = false,
                                    onAppClick = onOpenApp
                                )
                            }
                        }
                        Spacer(Modifier.height(28.dp))
                    }
                }

                // 14. Keep Up With Pop Culture >
                if (visiblePopCultureApps.isNotEmpty()) {
                    item(key = "sec14-pop-culture", contentType = "apps-shelf-plain") {
                        TabletCenteredContainer {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                AppsSectionDivider()
                                Spacer(Modifier.height(18.dp))
                                AppsSectionHeader(
                                    title = stringResource(R.string.apps_pop_culture),
                                    subtitle = stringResource(R.string.apps_pop_culture_subtitle),
                                    showChevron = true,
                                    onClick = { onOpenShelf("apps_shelf:pop_culture") }
                                )
                                Spacer(Modifier.height(8.dp))
                                AppsShelfPagerGrid(
                                    apps = visiblePopCultureApps,
                                    ranked = false,
                                    onAppClick = onOpenApp
                                )
                            }
                        }
                        Spacer(Modifier.height(28.dp))
                    }
                }

                // 15. A Better Version of Your Day >
                if (visibleBetterDayApps.isNotEmpty()) {
                    item(key = "sec15-better-day", contentType = "apps-shelf-plain") {
                        TabletCenteredContainer {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                AppsSectionDivider()
                                Spacer(Modifier.height(18.dp))
                                AppsSectionHeader(
                                    title = stringResource(R.string.apps_better_day),
                                    subtitle = stringResource(R.string.apps_better_day_subtitle),
                                    showChevron = true,
                                    onClick = { onOpenShelf("apps_shelf:better_day") }
                                )
                                Spacer(Modifier.height(8.dp))
                                AppsShelfPagerGrid(
                                    apps = visibleBetterDayApps,
                                    ranked = false,
                                    onAppClick = onOpenApp
                                )
                            }
                        }
                        Spacer(Modifier.height(28.dp))
                    }
                }

                // 16. Find the Right Fitness Routine >
                if (visibleFitnessApps.isNotEmpty()) {
                    item(key = "sec16-fitness", contentType = "apps-shelf-plain") {
                        TabletCenteredContainer {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                AppsSectionDivider()
                                Spacer(Modifier.height(18.dp))
                                AppsSectionHeader(
                                    title = stringResource(R.string.apps_fitness),
                                    subtitle = stringResource(R.string.apps_fitness_subtitle),
                                    showChevron = true,
                                    onClick = { onOpenShelf("apps_shelf:fitness") }
                                )
                                Spacer(Modifier.height(8.dp))
                                AppsShelfPagerGrid(
                                    apps = visibleFitnessApps,
                                    ranked = false,
                                    onAppClick = onOpenApp
                                )
                            }
                        }
                    }
                }
            }
        }

        // Genuine iOS progressive Gaussian blur fade pinned over status-bar edge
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

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
