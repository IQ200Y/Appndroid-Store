package com.ios27.appstore.ui.screens

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.core.Spring
import androidx.annotation.StringRes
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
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
import com.ios27.appstore.R
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.ImmutableList
import com.ios27.appstore.data.model.cleanDisplayName
import com.ios27.appstore.data.model.formatAppCategoryLabel
import com.ios27.appstore.data.model.formatAppRowSubtitle
import com.ios27.appstore.data.model.formatGameGenreLabel
import com.ios27.appstore.data.model.toImmutableList
import com.ios27.appstore.data.model.upgradePlayImageUrl
import com.ios27.appstore.data.network.NetworkMonitor
import com.ios27.appstore.data.repository.AppRepository
import com.ios27.appstore.data.settings.AppVisibilityManager
import com.ios27.appstore.data.settings.AppVisibilityState
import com.ios27.appstore.data.settings.CategoryLocalizer
import com.ios27.appstore.data.settings.StoreCopyLocalizer
import com.ios27.appstore.ui.components.AppsSectionDivider
import com.ios27.appstore.ui.components.AppsSectionHeader
import com.ios27.appstore.ui.components.CrossfadeAsyncImage
import com.ios27.appstore.ui.components.AppOriginWarningText
import com.ios27.appstore.ui.components.GetButton
import com.ios27.appstore.ui.components.rememberAppHasPendingUpdate
import com.ios27.appstore.ui.components.rememberAppOriginWarning
import com.ios27.appstore.ui.components.IosProgressiveStatusBarBlur
import com.ios27.appstore.ui.components.IosPullToRefreshBox
import com.ios27.appstore.ui.components.IosShimmerBox
import com.ios27.appstore.ui.components.IosShimmerGroup
import com.ios27.appstore.ui.components.LocalTabActive
import com.ios27.appstore.ui.components.OfflineStateView
import com.ios27.appstore.ui.components.SquircleAppIcon
import com.ios27.appstore.ui.components.TopCategoryPillItem
import com.ios27.appstore.ui.components.TopCategoryPillRow
import com.ios27.appstore.ui.components.appContextClickable
import com.ios27.appstore.ui.components.iosCardShadow
import com.ios27.appstore.ui.components.rememberBottomEdgeColor
import com.ios27.appstore.ui.components.rememberStudioColor
import com.ios27.appstore.ui.shaders.LocalHazeState
import com.ios27.appstore.ui.shaders.frostedGlass
import com.ios27.appstore.ui.theme.IosFontFamily
import com.ios27.appstore.ui.theme.AppTypography
import com.ios27.appstore.ui.theme.LocalAppColors
import com.ios27.appstore.ui.theme.LocalAppWindowLayout
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import com.ios27.appstore.ui.theme.TabletCenteredContainer
import com.ios27.appstore.ui.theme.computeTabletShelfColumnWidth
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import java.util.Locale
import kotlin.math.sqrt

private val GAMES_HERO_CARD_SHAPE = RoundedCornerShape(18.dp)
private val GAMES_EVENT_CARD_SHAPE = RoundedCornerShape(20.dp)
private val GAMES_ROW_ICON_SHAPE = RoundedCornerShape(14.dp)
private val GAMES_SKELETON_SMALL_SHAPE = RoundedCornerShape(4.dp)
private val GAMES_SKELETON_MED_SHAPE = RoundedCornerShape(6.dp)
private val GAMES_HERO_LOWER_SCRIM_BRUSH = Brush.verticalGradient(
    colorStops = arrayOf(
        0.00f to Color.Transparent,
        0.64f to Color.Transparent,
        0.84f to Color.Black.copy(alpha = 0.30f),
        1.00f to Color.Black.copy(alpha = 0.62f)
    )
)

@Composable
internal fun GamesScreenContent(
    repository: AppRepository,
    @Suppress("UNUSED_PARAMETER") catalogSize: Int = 0,
    onOpenApp: (AppInfo) -> Unit,
    onOpenAccount: () -> Unit,
    onOpenShelf: (String) -> Unit,
    isTabActive: Boolean = true
) {
    val context = LocalContext.current
    val application = context.applicationContext as Application
    val owner = (context.findGamesActivity() as? ViewModelStoreOwner)
        ?: LocalViewModelStoreOwner.current
        ?: error("No ViewModelStoreOwner available for GamesViewModel")
    val viewModelKey = remember(repository) { "games-${System.identityHashCode(repository)}" }
    val viewModel: GamesViewModel = viewModel(
        viewModelStoreOwner = owner,
        key = viewModelKey,
        factory = remember(application, repository) { GamesViewModel.factory(application, repository) }
    )

    val uiState by viewModel.uiState.collectAsState()
    val isOnline by NetworkMonitor.isOnline.collectAsState()
    val visibility by AppVisibilityManager.state.collectAsState()
    val layout = LocalAppWindowLayout.current
    val listState = rememberLazyListState()
    val density = LocalDensity.current
    val screenHaze = rememberHazeState()
    val colors = LocalAppColors.current
    val canvasBackground = if (colors.isDark) Color(0xFF000000) else Color(0xFFFFFFFF)
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val statusBlurThresholdPx = with(density) { 8.dp.toPx() }
    val showStatusBlur by remember(listState, statusBlurThresholdPx) {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 ||
                listState.firstVisibleItemScrollOffset > statusBlurThresholdPx
        }
    }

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
                GamesLargeHeader(
                    updatesCount = uiState.updatesCount,
                    canvasBackground = canvasBackground,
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
        val visibleWhatWerePlaying = remember(uiState.whatWerePlaying, visibility) {
            visibility.filterDiscovery(uiState.whatWerePlaying).toImmutableList()
        }
        val visibleGreatGames = remember(uiState.greatGames, visibility) {
            visibility.filterDiscovery(uiState.greatGames).toImmutableList()
        }
        val visibleRecentDownloads = remember(uiState.basedOnRecentDownloads, visibility) {
            visibility.filterDiscovery(uiState.basedOnRecentDownloads).toImmutableList()
        }
        val visibleTrendingGames = remember(uiState.trendingGames, visibility) {
            visibility.filterDiscovery(uiState.trendingGames).toImmutableList()
        }
        val visibleArcadePicks = remember(uiState.arcadePicksForYou, visibility) {
            visibility.filterDiscovery(uiState.arcadePicksForYou).toImmutableList()
        }
        val visibleMoreLike = remember(uiState.moreGamesYouMightLike, visibility) {
            visibility.filterDiscovery(uiState.moreGamesYouMightLike).toImmutableList()
        }
        val visibleTopFree = remember(uiState.topFreeGames, visibility) {
            visibility.filterDiscovery(uiState.topFreeGames).toImmutableList()
        }
        val visibleBlastsPast = remember(uiState.blastsFromThePast, visibility) {
            visibility.filterDiscovery(uiState.blastsFromThePast).toImmutableList()
        }
        val visibleGameEvents = remember(uiState.eventsYouMightLike, visibility) {
            visibility.filterDiscoveryBy(uiState.eventsYouMightLike) { it.app }
                .filter { it.artworkUrl.isNotBlank() }
                .toImmutableList()
        }
        val visibleBestHot = remember(uiState.bestOfWhatsHot, visibility) {
            visibility.filterDiscovery(uiState.bestOfWhatsHot).toImmutableList()
        }
        val visibleNewUpdates = remember(uiState.bestGamesWithNewUpdates, visibility) {
            visibility.filterDiscovery(uiState.bestGamesWithNewUpdates).toImmutableList()
        }
        val visibleNewWeLove = remember(uiState.newGamesWeLove, visibility) {
            visibility.filterDiscovery(uiState.newGamesWeLove).toImmutableList()
        }
        val visibleIndieWeLove = remember(uiState.indieGamesWeLove, visibility) {
            visibility.filterDiscovery(uiState.indieGamesWeLove).toImmutableList()
        }
        val dockState = com.ios27.appstore.ui.components.LocalActiveDownloadsDockState.current
        val dockScrollThresholdPx = with(density) { 84.dp.toPx() }
        val isHeaderScrolledOut by remember(listState, dockScrollThresholdPx) {
            derivedStateOf {
                listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > dockScrollThresholdPx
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
                // Top Header (Phone only) + 8 Strict 2.5D Category Pills
                item(key = "games-header-and-pills", contentType = "games-header-pills") {
                    TabletCenteredContainer {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            if (!layout.isTablet) {
                                GamesLargeHeader(
                                    updatesCount = uiState.updatesCount,
                                    canvasBackground = canvasBackground,
                                    onOpenAccount = onOpenAccount
                                )
                                Spacer(Modifier.height(6.dp))
                            } else {
                                Spacer(Modifier.height(if (layout.useTopFloatingNavBar) 4.dp else 12.dp))
                            }
                            GamesCategoryPillsRow(
                                pills = uiState.categoryPills,
                                onPillClick = { pill -> onOpenShelf(pill.feedKey) }
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }

                // 1. Hero Editorial Carousel
                if (visibleHeroes.isNotEmpty()) {
                    item(key = "games-sec1-hero-carousel", contentType = "games-hero-carousel") {
                        TabletCenteredContainer {
                            GamesHeroEditorialCarousel(
                                heroes = visibleHeroes,
                                onAppClick = onOpenApp
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                    }
                }

                // 2. What We're Playing >
                gamesShelfSection(
                    key = "games-sec2-what-were-playing",
                    contentType = "games-shelf-plain",
                    titleRes = R.string.games_what_were_playing,
                    apps = visibleWhatWerePlaying,
                    showChevron = true,
                    onHeaderClick = { onOpenShelf("games_shelf:what_were_playing") },
                    onAppClick = onOpenApp
                )

                // 3. Great Games (NO chevron)
                gamesShelfSection(
                    key = "games-sec3-great-games",
                    contentType = "games-shelf-plain",
                    titleRes = R.string.games_great_games,
                    apps = visibleGreatGames,
                    showChevron = false,
                    onHeaderClick = null,
                    onAppClick = onOpenApp
                )

                // 4. Based on Your Recent Downloads >
                gamesShelfSection(
                    key = "games-sec4-recent-downloads",
                    contentType = "games-shelf-plain",
                    titleRes = R.string.games_recent_downloads,
                    apps = visibleRecentDownloads,
                    showChevron = true,
                    onHeaderClick = { onOpenShelf("games_shelf:recent_downloads") },
                    onAppClick = onOpenApp
                )

                // 5. Trending Games (NO chevron)
                gamesShelfSection(
                    key = "games-sec5-trending-games",
                    contentType = "games-shelf-plain",
                    titleRes = R.string.games_trending_games,
                    apps = visibleTrendingGames,
                    showChevron = false,
                    onHeaderClick = null,
                    onAppClick = onOpenApp
                )

                // 6. Arcade Picks for You (NO chevron, "Arcade" eyebrow above each game title)
                gamesShelfSection(
                    key = "games-sec6-arcade-picks",
                    contentType = "games-shelf-eyebrow",
                    titleRes = R.string.games_arcade_picks,
                    apps = visibleArcadePicks,
                    showChevron = false,
                    showArcadeEyebrow = true,
                    onHeaderClick = null,
                    onAppClick = onOpenApp
                )

                // 7. More Games You Might Like >
                gamesShelfSection(
                    key = "games-sec7-more-like",
                    contentType = "games-shelf-plain",
                    titleRes = R.string.games_more_like,
                    apps = visibleMoreLike,
                    showChevron = true,
                    onHeaderClick = { onOpenShelf("games_shelf:more_you_might_like") },
                    onAppClick = onOpenApp
                )

                // 8. Top Free Games > (Ranked 1..15, rank aligned to top baseline of title)
                gamesShelfSection(
                    key = "games-sec8-top-free",
                    contentType = "games-shelf-ranked",
                    titleRes = R.string.games_top_free,
                    apps = visibleTopFree,
                    showChevron = true,
                    ranked = true,
                    onHeaderClick = { onOpenShelf("top_free_games") },
                    onAppClick = onOpenApp
                )

                // 9. Blasts From the Past >
                gamesShelfSection(
                    key = "games-sec9-blasts-past",
                    contentType = "games-shelf-plain",
                    titleRes = R.string.games_blasts_past,
                    apps = visibleBlastsPast,
                    showChevron = true,
                    onHeaderClick = { onOpenShelf("games_shelf:blasts_from_the_past") },
                    onAppClick = onOpenApp
                )

                // 10. Events You Might Like (NO chevron, palette-tinted scrim <= 42%)
                if (visibleGameEvents.isNotEmpty()) {
                    item(key = "games-sec10-events", contentType = "games-events-carousel") {
                        TabletCenteredContainer {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                AppsSectionDivider()
                                Spacer(Modifier.height(18.dp))
                                AppsSectionHeader(title = stringResource(R.string.today_editorial_events_you_might_like))
                                Spacer(Modifier.height(0.dp))
                                GamesEventCarousel(
                                    events = visibleGameEvents,
                                    onAppClick = onOpenApp
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                    }
                }

                // 11. The Best of What's Hot >
                gamesShelfSection(
                    key = "games-sec11-best-hot",
                    contentType = "games-shelf-plain",
                    titleRes = R.string.games_best_hot,
                    apps = visibleBestHot,
                    showChevron = true,
                    onHeaderClick = { onOpenShelf("games_shelf:best_of_whats_hot") },
                    onAppClick = onOpenApp
                )

                // 12. The Best Games With New Updates >
                gamesShelfSection(
                    key = "games-sec12-new-updates",
                    contentType = "games-shelf-plain",
                    titleRes = R.string.games_new_updates,
                    apps = visibleNewUpdates,
                    showChevron = true,
                    onHeaderClick = { onOpenShelf("games_shelf:new_updates") },
                    onAppClick = onOpenApp
                )

                // 13. New Games We Love > (real Play prices via GetButton)
                gamesShelfSection(
                    key = "games-sec13-new-games",
                    contentType = "games-shelf-plain",
                    titleRes = R.string.games_new_we_love,
                    apps = visibleNewWeLove,
                    showChevron = true,
                    onHeaderClick = { onOpenShelf("games_shelf:new_games_we_love") },
                    onAppClick = onOpenApp
                )

                // 14. Indie Games We Love > ("Unmatched fun from indie developers")
                gamesShelfSection(
                    key = "games-sec14-indie-games",
                    contentType = "games-shelf-plain",
                    titleRes = R.string.games_indie_we_love,
                    subtitleRes = R.string.games_indie_subtitle,
                    apps = visibleIndieWeLove,
                    showChevron = true,
                    onHeaderClick = { onOpenShelf("games_shelf:indie_games_we_love") },
                    onAppClick = onOpenApp
                )
            }
        }

        if (isTabActive && showStatusBlur) {
            IosProgressiveStatusBarBlur(
                hazeState = screenHaze,
                modifier = Modifier.align(Alignment.TopCenter),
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
 * Top Large Header + 2.5D Category Pills
 * -------------------------------------------------------------------------- */

@Composable
private fun GamesLargeHeader(
    @Suppress("UNUSED_PARAMETER") updatesCount: Int,
    @Suppress("UNUSED_PARAMETER") canvasBackground: Color,
    @Suppress("UNUSED_PARAMETER") onOpenAccount: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dockState = com.ios27.appstore.ui.components.LocalActiveDownloadsDockState.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(top = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.tab_games),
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
private fun GamesCategoryPillsRow(
    pills: ImmutableList<GamesCategoryPillSpec>,
    onPillClick: (GamesCategoryPillSpec) -> Unit,
    modifier: Modifier = Modifier
) {
    val monochromePills = remember(pills) {
        pills.map { spec ->
            TopCategoryPillItem(
                label = spec.label,
                icon = gamesGenreIcon(spec.label),
                feedKey = spec.feedKey
            )
        }.toImmutableList()
    }
    val layout = LocalAppWindowLayout.current
    TopCategoryPillRow(
        categories = monochromePills,
        selectedCategory = null,
        onSelect = { item ->
            val matched = pills.firstOrNull { it.label == item.label }
                ?: GamesCategoryPillSpec(item.label, 0, item.feedKey)
            onPillClick(matched)
        },
        modifier = modifier,
        horizontalContentPadding = layout.horizontalPadding
    )
}

private fun gamesGenreIcon(label: String): ImageVector = when (label.trim().lowercase(Locale.US)) {
    "action" -> Icons.Rounded.Bolt
    "adventure" -> Icons.Rounded.Explore
    "card" -> Icons.Rounded.Style
    "casual" -> Icons.Rounded.AutoAwesome
    "family" -> Icons.Rounded.Groups
    "puzzle" -> Icons.Rounded.Extension
    "sports" -> Icons.Rounded.SportsBasketball
    "strategy" -> Icons.Rounded.Psychology
    else -> Icons.Rounded.SportsEsports
}

/* -------------------------------------------------------------------------- *
 * 1. Hero Editorial Carousel
 * -------------------------------------------------------------------------- */

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GamesHeroEditorialCarousel(
    heroes: ImmutableList<GamesEditorialHero>,
    onAppClick: (AppInfo) -> Unit,
    modifier: Modifier = Modifier
) {
    // Only show shimmer skeleton when completely empty on first launch; never render empty gradient boxes.
    if (heroes.isEmpty()) {
        GamesHeroShimmerSkeleton(modifier = modifier)
        return
    }
    val validHeroes = remember(heroes) {
        heroes.filter { it.artworkUrl.isNotBlank() }.distinctBy { it.app.packageName }
    }
    if (validHeroes.isEmpty()) return

    val layout = LocalAppWindowLayout.current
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
                contentType = { "games-hero-card" }
            ) { hero ->
                GamesHeroCardItem(
                    hero = hero,
                    cardWidth = cardWidth,
                    cardHeight = artHeight,
                    onAppClick = onAppClick,
                    modifier = Modifier.width(cardWidth)
                )
            }
        }
    } else {
        BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
            val currentHeroes by rememberUpdatedState(validHeroes)
            val pagerState = rememberPagerState(pageCount = { currentHeroes.size })
            val pageWidth = (maxWidth - 40.dp) * 0.94f
            HorizontalPager(
                state = pagerState,
                pageSize = PageSize.Fixed(pageWidth),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 24.dp),
                pageSpacing = 12.dp,
                key = { idx -> currentHeroes.getOrNull(idx)?.app?.packageName ?: "hero-fallback-$idx" },
                modifier = Modifier.fillMaxWidth()
            ) { pageIndex ->
                val hero = currentHeroes.getOrNull(pageIndex) ?: return@HorizontalPager
                GamesHeroCardItem(
                    hero = hero,
                    cardWidth = pageWidth,
                    cardHeight = 228.dp,
                    onAppClick = onAppClick,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun GamesHeroCardItem(
    hero: GamesEditorialHero,
    cardWidth: Dp,
    cardHeight: Dp,
    onAppClick: (AppInfo) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalAppColors.current
    val isTabActive = LocalTabActive.current
    val cardBorder = if (colors.isDark) {
        Color.White.copy(alpha = 0.14f)
    } else {
        Color.Black.copy(alpha = 0.08f)
    }
    val artworkAccent = remember(hero.artworkBgColorArgb) {
        hero.artworkBgColorArgb?.let { Color(it.toInt()) }
    }
    val iconStudioTone = rememberStudioColor(
        url = hero.app.iconUrl,
        fallback = artworkAccent ?: Color(0xFF141824)
    )
    val bottomTone = rememberBottomEdgeColor(
        url = hero.artworkUrl,
        fallback = artworkAccent ?: iconStudioTone
    )
    val stripTop = remember(bottomTone) { lerp(bottomTone, Color(0xFF0A0D16), 0.42f) }
    val stripBottom = remember(bottomTone) { lerp(bottomTone, Color(0xFF05070C), 0.74f) }
    val cardHaze = rememberHazeState()
    val cleanName = remember(hero.app.name) { cleanDisplayName(hero.app.name) }
    val genreSubtitle = localizedGameShelfSubtitle(hero.app)

    Column(
        modifier = modifier
            .gamesPressScale(0.985f)
            .appContextClickable(app = hero.app) { onAppClick(hero.app) }
    ) {
        Text(
            text = StoreCopyLocalizer.localizedEditorialBadge(hero.eyebrow)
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
            val blurEnabled = LocalLiquidGlassConfig.current.cardsAndToolbarsBlurEnabled
            val dockOverlayBrush = remember(stripTop, stripBottom, isTabActive, blurEnabled) {
                Brush.verticalGradient(
                    listOf(
                        stripTop.copy(alpha = if (isTabActive && blurEnabled) 0.34f else 0.72f),
                        stripBottom.copy(alpha = if (isTabActive && blurEnabled) 0.68f else 0.90f)
                    )
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(cardHeight)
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
                        .clip(GAMES_HERO_CARD_SHAPE)
                        .border(0.5.dp, cardBorder, GAMES_HERO_CARD_SHAPE)
                ) {
                CrossfadeAsyncImage(
                    url = hero.artworkUrl,
                    contentDescription = cleanName,
                    contentScale = ContentScale.Crop,
                    filterQuality = FilterQuality.Low,
                    showShimmer = true,
                    targetWidth = cardWidth,
                    targetHeight = cardHeight,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (isTabActive && blurEnabled) Modifier.hazeSource(cardHaze) else Modifier)
                )

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(GAMES_HERO_LOWER_SCRIM_BRUSH)
                )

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
                            text = genreSubtitle,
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

@Composable
private fun GamesHeroShimmerSkeleton(modifier: Modifier = Modifier) {
    val layout = LocalAppWindowLayout.current
    IosShimmerGroup {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = layout.horizontalPadding)
        ) {
            IosShimmerBox(
                modifier = Modifier.size(width = 96.dp, height = 12.dp),
                shape = GAMES_SKELETON_SMALL_SHAPE
            )
            Spacer(Modifier.height(6.dp))
            IosShimmerBox(
                modifier = Modifier.size(width = 230.dp, height = 22.dp),
                shape = GAMES_SKELETON_MED_SHAPE
            )
            Spacer(Modifier.height(6.dp))
            IosShimmerBox(
                modifier = Modifier.size(width = 160.dp, height = 18.dp),
                shape = GAMES_SKELETON_MED_SHAPE
            )
            Spacer(Modifier.height(10.dp))
            IosShimmerBox(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(228.dp),
                shape = GAMES_HERO_CARD_SHAPE
            )
        }
    }
}

/* -------------------------------------------------------------------------- *
 * 2..9 & 11..14. 3-Row Snapping Shelves (Standard, Arcade Eyebrow & Ranked)
 * -------------------------------------------------------------------------- */

private fun LazyListScope.gamesShelfSection(
    key: String,
    contentType: String,
    @StringRes titleRes: Int,
    apps: ImmutableList<AppInfo>,
    onAppClick: (AppInfo) -> Unit,
    @StringRes subtitleRes: Int? = null,
    showChevron: Boolean = false,
    ranked: Boolean = false,
    showArcadeEyebrow: Boolean = false,
    onHeaderClick: (() -> Unit)? = null
) {
    if (apps.isEmpty()) return
    item(key = key, contentType = contentType) {
        TabletCenteredContainer {
            Column(modifier = Modifier.fillMaxWidth()) {
                AppsSectionDivider()
                Spacer(Modifier.height(18.dp))
                AppsSectionHeader(
                    title = stringResource(titleRes),
                    subtitle = subtitleRes?.let { stringResource(it) },
                    showChevron = showChevron,
                    onClick = onHeaderClick
                )
                Spacer(Modifier.height(8.dp))
                GamesShelfPagerGrid(
                    apps = apps,
                    ranked = ranked,
                    showArcadeEyebrow = showArcadeEyebrow,
                    onAppClick = onAppClick
                )
            }
        }
        Spacer(Modifier.height(28.dp))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GamesShelfPagerGrid(
    apps: ImmutableList<AppInfo>,
    ranked: Boolean = false,
    showArcadeEyebrow: Boolean = false,
    onAppClick: (AppInfo) -> Unit,
    modifier: Modifier = Modifier
) {
    val layout = LocalAppWindowLayout.current
    val columns = remember(apps) {
        apps.distinctBy { it.packageName }.take(15).chunked(3)
    }
    if (columns.isEmpty()) return
    val pageKeys = remember(columns) {
        columns.mapIndexed { pageIndex, col ->
            col.joinToString("|") { it.packageName }.ifEmpty { "games-page-$pageIndex" }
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
                    key = { pageIndex, _ -> pageKeys.getOrNull(pageIndex) ?: "games-page-$pageIndex" },
                    contentType = { _, _ -> "games-tablet-shelf-col" }
                ) { pageIndex, columnApps ->
                    Column(modifier = Modifier.width(colWidth)) {
                        columnApps.forEachIndexed { rowIndex, app ->
                            GamesShelfRow(
                                app = app,
                                rank = if (ranked) pageIndex * 3 + rowIndex + 1 else null,
                                showArcadeEyebrow = showArcadeEyebrow,
                                showDivider = rowIndex < columnApps.lastIndex,
                                onClick = { onAppClick(app) }
                            )
                        }
                    }
                }
            }
        } else {
            val currentColumns by rememberUpdatedState(columns)
            val currentPageKeys by rememberUpdatedState(pageKeys)
            val pagerState = rememberPagerState(pageCount = { currentColumns.size })
            val pageWidth = maxWidth * 0.89f
            HorizontalPager(
                state = pagerState,
                pageSize = PageSize.Fixed(pageWidth),
                contentPadding = PaddingValues(horizontal = 20.dp),
                pageSpacing = 12.dp,
                key = { pageIndex -> currentPageKeys.getOrNull(pageIndex) ?: "games-page-fallback-$pageIndex" },
                modifier = Modifier.fillMaxWidth()
            ) { pageIndex ->
                val columnApps = currentColumns.getOrNull(pageIndex) ?: return@HorizontalPager
                Column(modifier = Modifier.fillMaxWidth()) {
                    columnApps.forEachIndexed { rowIndex, app ->
                        GamesShelfRow(
                            app = app,
                            rank = if (ranked) pageIndex * 3 + rowIndex + 1 else null,
                            showArcadeEyebrow = showArcadeEyebrow,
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
private fun GamesShelfRow(
    app: AppInfo,
    rank: Int?,
    showArcadeEyebrow: Boolean,
    showDivider: Boolean,
    onClick: () -> Unit
) {
    val iconSize = if (LocalAppWindowLayout.current.isTablet) 56.dp else 60.dp
    val isDark = LocalAppColors.current.isDark
    val dividerColor = if (isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.08f)
    val iconBorderColor = if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f)
    val highResUrl = remember(app.iconUrl) { app.iconUrl?.let { upgradePlayImageUrl(it, 256) } }
    val subtitle = localizedGameShelfSubtitle(app)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .appContextClickable(app = app, onClick = onClick)
            .padding(vertical = 8.dp)
            .drawBehind {
                if (showDivider) {
                    val startX = (if (rank != null) (iconSize + 40.dp) else (iconSize + 12.dp)).toPx()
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
                .clip(GAMES_ROW_ICON_SHAPE)
                .border(0.5.dp, iconBorderColor, GAMES_ROW_ICON_SHAPE),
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

        // Rank aligns strictly to the TOP baseline of the game title, never vertically centered.
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.Top
        ) {
            if (rank != null) {
                Text(
                    text = rank.toString(),
                    style = AppTypography.headline.copy(
                        fontSize = 17.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum"
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .width(24.dp)
                        .padding(top = 0.5.dp),
                    maxLines = 1
                )
                Spacer(Modifier.width(4.dp))
            }

            Column(modifier = Modifier.weight(1f)) {
                if (showArcadeEyebrow) {
                    Text(
                        text = stringResource(R.string.tab_arcade),
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = app.name,
                    style = AppTypography.subheadline.copy(
                        fontSize = 16.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.Medium,
                        textDirection = TextDirection.ContentOrLtr
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = if (showArcadeEyebrow) 1 else 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = AppTypography.footnote.copy(
                        fontSize = 13.sp,
                        lineHeight = 17.sp,
                        textDirection = TextDirection.ContentOrLtr
                    ),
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
        }

        Spacer(Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            GetButton(app = app, compact = true)
            if (app.offersIap == true) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.detail_in_app_purchases),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 8.5.sp,
                    lineHeight = 10.sp,
                    maxLines = 1
                )
            }
        }
    }
}

/* -------------------------------------------------------------------------- *
 * 10. Events You Might Like (iOS 27 In-App Event Cards + Palette Scrim)
 * -------------------------------------------------------------------------- */

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GamesEventCarousel(
    events: ImmutableList<GamesEventCard>,
    onAppClick: (AppInfo) -> Unit,
    modifier: Modifier = Modifier
) {
    val validEvents = remember(events) {
        events
            .filter { it.artworkUrl.isNotBlank() }
            .distinctBy { "${it.app.packageName}:${it.eventTitle}" }
    }
    if (validEvents.isEmpty()) return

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
                items = validEvents,
                key = { "${it.app.packageName}:${it.eventTitle}" },
                contentType = { "games-event-card" }
            ) { event ->
                GamesEventCardItem(
                    event = event,
                    cardWidth = cardWidth,
                    onAppClick = onAppClick,
                    modifier = Modifier.width(cardWidth)
                )
            }
        }
    } else {
        BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
            val currentEvents by rememberUpdatedState(validEvents)
            val pagerState = rememberPagerState(pageCount = { currentEvents.size })
            val pageWidth = (maxWidth - 40.dp) * 0.91f
            HorizontalPager(
                state = pagerState,
                pageSize = PageSize.Fixed(pageWidth),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 24.dp),
                pageSpacing = 12.dp,
                key = { idx ->
                    currentEvents.getOrNull(idx)?.let { "${it.app.packageName}:${it.eventTitle}" }
                        ?: "event-fallback-$idx"
                },
                modifier = Modifier.fillMaxWidth()
            ) { pageIndex ->
                val event = currentEvents.getOrNull(pageIndex) ?: return@HorizontalPager
                GamesEventCardItem(
                    event = event,
                    cardWidth = pageWidth,
                    onAppClick = onAppClick,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun GamesEventCardItem(
    event: GamesEventCard,
    cardWidth: Dp,
    onAppClick: (AppInfo) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalAppColors.current
    val dockBg = if (colors.isDark) Color(0xFF1C1C1E) else Color.White
    val borderColor = if (colors.isDark) {
        Color.White.copy(alpha = 0.12f)
    } else {
        Color.Black.copy(alpha = 0.04f)
    }
    val cleanName = remember(event.app.name) { cleanDisplayName(event.app.name) }
    val genreSubtitle = localizedGameShelfSubtitle(event.app)

    // Palette-extracted color-matched scrim (amber, ice-blue, teal, purple, emerald)
    val artworkAccent = remember(event.artworkBgColorArgb) {
        event.artworkBgColorArgb?.let { Color(it.toInt()) }
    }
    val iconStudioTone = rememberStudioColor(
        url = event.app.iconUrl,
        fallback = artworkAccent ?: Color(0xFF1B3A6B)
    )
    val studioColor = rememberStudioColor(
        url = event.artworkUrl,
        fallback = artworkAccent ?: iconStudioTone
    )
    val bottomEdgeTone = rememberBottomEdgeColor(
        url = event.artworkUrl,
        fallback = studioColor
    )
    val tintedScrim = remember(bottomEdgeTone, studioColor, artworkAccent) {
        val base = lerp(bottomEdgeTone, studioColor, 0.38f)
        val merged = artworkAccent?.let { lerp(base, it, 0.25f) } ?: base
        ensureEventScrimContrast(merged)
    }
    val eventScrimBrush = remember(tintedScrim) {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.00f to Color.Transparent,
                0.58f to Color.Transparent,
                0.74f to tintedScrim.copy(alpha = 0.58f),
                0.88f to tintedScrim.copy(alpha = 0.86f),
                1.00f to tintedScrim.copy(alpha = 0.96f)
            )
        )
    }

    Column(modifier = modifier) {
        val statusText = if (event.statusLabel.isBlank()) {
            stringResource(R.string.today_editorial_happening_now)
        } else {
            StoreCopyLocalizer.localizedEditorialBadge(event.statusLabel)
        }
        Text(
            text = statusText,
            color = colors.blue,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(6.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .gamesPressScale(0.98f)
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
                    .clip(GAMES_EVENT_CARD_SHAPE)
                    .border(0.5.dp, borderColor, GAMES_EVENT_CARD_SHAPE)
                    .background(dockBg)
                    .appContextClickable(app = event.app) { onAppClick(event.app) }
            ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(208.dp)
            ) {
                CrossfadeAsyncImage(
                    url = event.artworkUrl,
                    contentDescription = cleanName,
                    contentScale = ContentScale.Crop,
                    filterQuality = FilterQuality.Low,
                    showShimmer = true,
                    targetWidth = cardWidth,
                    targetHeight = 208.dp,
                    modifier = Modifier.fillMaxSize()
                )

                // Smooth feathered bottom scrim (<= 42% height) tinted with artwork's palette color
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(eventScrimBrush)
                )

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    if (event.eventKind.isNotBlank()) {
                        Text(
                            text = StoreCopyLocalizer.localizedEditorialBadge(event.eventKind)
                                .uppercase(Locale.getDefault()),
                            color = Color.White.copy(alpha = 0.82f),
                            fontSize = 10.sp,
                            lineHeight = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.6.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = event.eventTitle,
                        style = TextStyle(
                            fontFamily = IosFontFamily,
                            color = Color.White,
                            fontSize = 18.sp,
                            lineHeight = 22.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.2).sp,
                            shadow = Shadow(
                                color = Color.Black.copy(alpha = 0.28f),
                                offset = Offset(0f, 1f),
                                blurRadius = 4f
                            )
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (event.eventSubtitle.isNotBlank()) {
                        Text(
                            text = event.eventSubtitle,
                            style = TextStyle(
                                fontFamily = IosFontFamily,
                                color = Color.White.copy(alpha = 0.90f),
                                fontSize = 13.sp,
                                lineHeight = 17.sp,
                                shadow = Shadow(
                                    color = Color.Black.copy(alpha = 0.22f),
                                    offset = Offset(0f, 1f),
                                    blurRadius = 3f
                                )
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Seamless 68.dp flush bottom docked app bar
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
                        text = genreSubtitle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    GetButton(app = event.app, compact = true)
                    if (event.app.offersIap == true) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = stringResource(R.string.detail_in_app_purchases),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
 * Helpers
 * -------------------------------------------------------------------------- */

private fun formatGameShelfSubtitle(app: AppInfo): String {
    val base = formatAppRowSubtitle(app)
    return if (base == formatAppCategoryLabel(app.category)) {
        formatGameGenreLabel(app.category)
    } else {
        base
    }
}

@Composable
private fun localizedGameShelfSubtitle(app: AppInfo): String {
    val raw = remember(app.packageName, app.summary, app.category) {
        formatGameShelfSubtitle(app)
    }
    val fallbackGenre = remember(app.category) { formatGameGenreLabel(app.category) }
    return StoreCopyLocalizer.localizedRowSubtitle(raw = raw, fallbackCategory = fallbackGenre)
}

private fun ensureEventScrimContrast(color: Color): Color {
    val lum = color.luminance()
    return if (lum <= 0.16f) {
        color.copy(alpha = 1f)
    } else {
        val factor = sqrt(0.16f / lum).coerceIn(0.42f, 0.92f)
        Color(
            red = (color.red * factor).coerceIn(0f, 1f),
            green = (color.green * factor).coerceIn(0f, 1f),
            blue = (color.blue * factor).coerceIn(0f, 1f),
            alpha = 1f
        )
    }
}

@Composable
private fun Modifier.gamesPressScale(target: Float = 0.94f): Modifier {
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (pressed) target else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "gamesPressScale"
    )
    return this
        .pointerInput(Unit) {
            try {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Final)
                        pressed = when (event.type) {
                            PointerEventType.Release,
                            PointerEventType.Exit -> false
                            else -> event.changes.any { it.pressed && !it.isConsumed }
                        }
                    }
                }
            } finally {
                pressed = false
            }
        }
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
}

private tailrec fun Context.findGamesActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findGamesActivity()
    else -> null
}
