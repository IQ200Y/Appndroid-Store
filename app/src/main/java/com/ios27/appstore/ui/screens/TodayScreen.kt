package com.ios27.appstore.ui.screens

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.text.format.DateFormat
import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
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
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.ArrowCircleDown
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
import androidx.compose.runtime.produceState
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowCompat
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Precision
import com.ios27.appstore.R
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.EditorialStory
import com.ios27.appstore.data.model.ImmutableList
import com.ios27.appstore.data.model.StoreTextSanitizer
import com.ios27.appstore.data.model.cleanDisplayName
import com.ios27.appstore.data.model.formatAppCategoryLabel
import com.ios27.appstore.data.model.formatAppRowSubtitle
import com.ios27.appstore.data.model.formatGameGenreLabel
import com.ios27.appstore.data.model.isGameOnly
import com.ios27.appstore.data.model.rawPlayImageUrl
import com.ios27.appstore.data.model.toImmutableList
import com.ios27.appstore.data.model.upgradePlayImageUrl
import com.ios27.appstore.data.network.NetworkMonitor
import com.ios27.appstore.data.repository.AppRepository
import com.ios27.appstore.data.repository.InstalledAppsRepository
import com.ios27.appstore.data.repository.UpdatesRepository
import com.ios27.appstore.data.settings.AppVisibilityManager
import com.ios27.appstore.data.settings.AppVisibilityState
import com.ios27.appstore.data.settings.CategoryLocalizer
import com.ios27.appstore.data.settings.StoreCopyLocalizer
import com.ios27.appstore.ui.components.CrossfadeAsyncImage
import com.ios27.appstore.ui.components.AppOriginWarningText
import com.ios27.appstore.ui.components.GetButton
import com.ios27.appstore.ui.components.rememberAppHasPendingUpdate
import com.ios27.appstore.ui.components.rememberAppOriginWarning
import com.ios27.appstore.ui.components.IosActionButtonVariant
import com.ios27.appstore.ui.components.IosAppActionButton
import com.ios27.appstore.ui.components.IosLiquidGlassCircleButton
import com.ios27.appstore.ui.components.IosProgressiveStatusBarBlur
import com.ios27.appstore.ui.components.IosPullToRefreshBox
import com.ios27.appstore.ui.components.IosShimmerBox
import com.ios27.appstore.ui.components.IosShimmerGroup
import com.ios27.appstore.data.settings.NavBarPosition
import com.ios27.appstore.ui.components.LiquidDropletCluster
import com.ios27.appstore.ui.components.LocalMetaballOverlayOpen
import com.ios27.appstore.ui.components.OfflineStateView
import com.ios27.appstore.ui.components.TabletAccountAvatarButton
import com.ios27.appstore.ui.components.appContextClickable
import com.ios27.appstore.ui.components.iosCardShadow
import com.ios27.appstore.ui.theme.IosFontFamily
import com.ios27.appstore.ui.theme.AppTypography
import com.ios27.appstore.ui.theme.LocalAppColors
import com.ios27.appstore.ui.theme.LocalAppWindowLayout
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import com.ios27.appstore.ui.theme.LocalScreenBackdrop
import com.ios27.appstore.ui.theme.TabletCenteredContainer
import com.ios27.appstore.ui.theme.computeTabletShelfColumnWidth
import java.text.SimpleDateFormat
import java.util.Date
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt
import kotlin.math.sqrt

private val TODAY_CARD_SHAPE = RoundedCornerShape(18.dp)
private val TODAY_ARTWORK_INSET_SHAPE = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp)
private val TODAY_STRIP_ICON_SHAPE = RoundedCornerShape(10.dp)
private val TODAY_GROUPED_ICON_SHAPE = RoundedCornerShape(12.dp)
private val TODAY_SHELF_ICON_SHAPE = RoundedCornerShape(14.dp)
private val TODAY_RIBBON_SHAPE = RoundedCornerShape(bottomEnd = 12.dp)
private val TODAY_HORIZONTAL_PADDING = 20.dp

/**
 * Today tab: iOS 27 Magazine editorial feed powered by multi-storefront Apple
 * editorial cards, compact spotlight, grouped trending list, Dream Big feature,
 * top events stream, and three horizontal 3-row discovery shelves.
 */
@Composable
fun TodayScreen(
    repository: AppRepository,
    @Suppress("UNUSED_PARAMETER") catalogSize: Int = 0,
    onOpenApp: (AppInfo) -> Unit,
    @Suppress("UNUSED_PARAMETER") onOpenStory: (EditorialStory) -> Unit = {},
    onOpenAccount: () -> Unit,
    onOpenInstalledApps: () -> Unit = {},
    onOpenAvailableUpdates: () -> Unit = {},
    onOpenShelf: (String) -> Unit = {},
    isTabActive: Boolean = true,
    areOverlaysOpen: Boolean = false
) {
    val context = LocalContext.current
    val application = context.applicationContext as Application
    val owner = (context.findTodayActivity() as? ViewModelStoreOwner)
        ?: LocalViewModelStoreOwner.current
        ?: error("No ViewModelStoreOwner available for TodayViewModel")
    val viewModelKey = remember(repository) { "today-${System.identityHashCode(repository)}" }
    val viewModel: TodayViewModel = viewModel(
        viewModelStoreOwner = owner,
        key = viewModelKey,
        factory = remember(application, repository) { TodayViewModel.factory(application, repository) }
    )

    LaunchedEffect(Unit) {
        InstalledAppsRepository.ensureStarted(context)
        UpdatesRepository.ensureStarted(context)
    }

    val uiState by viewModel.uiState.collectAsState()
    val isOnline by NetworkMonitor.isOnline.collectAsState()
    val visibility by AppVisibilityManager.state.collectAsState()
    val layout = LocalAppWindowLayout.current
    val listState = rememberLazyListState()
    val density = LocalDensity.current
    val glassConfig = LocalLiquidGlassConfig.current
    val screenHaze = rememberHazeState()
    val todayBackdrop = rememberLayerBackdrop()
    val isGlassActive = isTabActive
    val isDropletBackdropActive = isGlassActive && glassConfig.needsButtonsLiveBackdrop
    val isHazeBlurActive = isTabActive && glassConfig.cardsAndToolbarsBlurEnabled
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
        dockState?.updateTabScrolled(0, isHeaderScrolledOut)
    }
    val showStatusBlur by remember(listState, statusBlurThresholdPx) {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 ||
                listState.firstVisibleItemScrollOffset > statusBlurThresholdPx
        }
    }

    val view = LocalView.current
    LaunchedEffect(isTabActive, colors.isDark) {
        if (!isTabActive) return@LaunchedEffect
        val window = view.context.findTodayActivity()?.window ?: return@LaunchedEffect
        WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !colors.isDark
    }
    DisposableEffect(colors.isDark) {
        onDispose {
            val window = view.context.findTodayActivity()?.window ?: return@onDispose
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !colors.isDark
        }
    }

    val validTopEvents = remember(uiState.todaysTopEvents, visibility) {
        uiState.todaysTopEvents
            .filter { it.artworkUrl.isNotBlank() && !visibility.isExcludedFromDiscovery(it.app.packageName) }
            .distinctBy { it.id }
    }
    val visibleLeadHeroCard = remember(uiState.leadHeroCard, visibility) {
        uiState.leadHeroCard
            ?.takeIf { it.artworkUrl.isNotBlank() && !visibility.isExcludedFromDiscovery(it.app.packageName) }
    }
    val visiblePopularAppsCard = remember(uiState.popularAppsCard, visibility) {
        uiState.popularAppsCard
            ?.let { model ->
                model.copy(apps = visibility.filterDiscovery(model.apps).toImmutableList())
            }
            ?.takeIf { it.apps.isNotEmpty() }
    }
    val visibleDiscoverArcadeApps = remember(uiState.discoverArcadeShelf.apps, visibility) {
        visibility.filterDiscovery(uiState.discoverArcadeShelf.apps).toImmutableList()
    }
    val visiblePoweredByAiApps = remember(uiState.poweredByAiShelf.apps, visibility) {
        visibility.filterDiscovery(uiState.poweredByAiShelf.apps).toImmutableList()
    }
    val visibleEssentialDailyApps = remember(uiState.essentialDailyShelf.apps, visibility) {
        visibility.filterDiscovery(uiState.essentialDailyShelf.apps).toImmutableList()
    }
    val tabletLeadPlan = remember(
        visibleLeadHeroCard,
        visiblePopularAppsCard,
        uiState.dreamBigStoryCard,
        validTopEvents,
        layout.todayColumns
    ) {
        val baseLeadCards = buildList {
            visibleLeadHeroCard?.let { add(TodayTabletLeadCard.Tall(it)) }
            visiblePopularAppsCard?.let { add(TodayTabletLeadCard.Popular(it)) }
            uiState.dreamBigStoryCard?.takeIf { it.artworkUrl.isNotBlank() }?.let {
                add(TodayTabletLeadCard.DreamBig(it))
            }
        }
        val promoteFirstEventToLead = layout.todayColumns == 2 &&
            baseLeadCards.size == 3 &&
            validTopEvents.isNotEmpty()
        val leadCards = if (promoteFirstEventToLead) {
            baseLeadCards + TodayTabletLeadCard.Tall(validTopEvents.first())
        } else {
            baseLeadCards
        }
        val tabletTopEvents = if (promoteFirstEventToLead) {
            validTopEvents.drop(1)
        } else {
            validTopEvents
        }
        val leadCols = if (leadCards.size == 4 && layout.todayColumns == 3) 2 else layout.todayColumns
        val leadRows = leadCards.chunked(leadCols)
        val eventRows = tabletTopEvents.chunked(layout.todayColumns)
        Triple(leadCols to leadRows, tabletTopEvents, eventRows)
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
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(
                        top = if (layout.isTablet) {
                            statusBarTop + layout.activeTopNavBarClearance
                        } else {
                            layout.activeTopNavBarClearance
                        }
                    )
            ) {
                if (layout.isTablet) {
                    TabletCenteredContainer {
                        TodayTabletDateHeader(
                            canvasBackground = canvasBackground,
                            isGlassActive = false,
                            showAccountButton = !layout.useTopFloatingNavBar,
                            onOpenAvailableUpdates = onOpenAvailableUpdates,
                            onOpenInstalledApps = onOpenInstalledApps,
                            onOpenAccount = onOpenAccount
                        )
                    }
                } else {
                    TodayLargeHeader(
                        canvasBackground = canvasBackground,
                        todayBackdrop = todayBackdrop,
                        isGlassActive = false,
                        areOverlaysOpen = areOverlaysOpen,
                        onOpenAvailableUpdates = onOpenAvailableUpdates,
                        onOpenInstalledApps = onOpenInstalledApps,
                        onOpenAccount = onOpenAccount
                    )
                }
            }
        } else {
            IosPullToRefreshBox(
            isRefreshing = uiState.isRefreshing,
            onRefresh = { viewModel.refresh() },
            modifier = Modifier.fillMaxSize()
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (isHazeBlurActive) Modifier.hazeSource(screenHaze) else Modifier)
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
                // Top Row: Phone shows large "Today" + droplet cluster; Tablet shows iPadOS date header + shortcut pills
                item(key = "today-header", contentType = "today-header") {
                    if (layout.isTablet) {
                        TabletCenteredContainer {
                            TodayTabletDateHeader(
                                canvasBackground = canvasBackground,
                                isGlassActive = isHazeBlurActive && !areOverlaysOpen,
                                showAccountButton = !layout.useTopFloatingNavBar,
                                onOpenAvailableUpdates = onOpenAvailableUpdates,
                                onOpenInstalledApps = onOpenInstalledApps,
                                onOpenAccount = onOpenAccount
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                    } else {
                        TodayLargeHeader(
                            canvasBackground = canvasBackground,
                            todayBackdrop = todayBackdrop,
                            isGlassActive = isDropletBackdropActive,
                            areOverlaysOpen = areOverlaysOpen,
                            onOpenAvailableUpdates = onOpenAvailableUpdates,
                            onOpenInstalledApps = onOpenInstalledApps,
                            onOpenAccount = onOpenAccount
                        )
                        Spacer(Modifier.height(10.dp))
                    }
                }

                // First-launch shimmer ONLY when disk cache is completely empty
                if (uiState.leadHeroCard == null && uiState.todaysTopEvents.isEmpty()) {
                    item(key = "today-first-launch-skeleton", contentType = "today-skeleton") {
                        if (layout.isTablet) {
                            TabletCenteredContainer {
                                TodayTabletFirstLaunchSkeleton(
                                    columns = layout.todayColumns,
                                    horizontalPadding = layout.horizontalPadding
                                )
                            }
                        } else {
                            TodayFirstLaunchSkeleton()
                        }
                    }
                } else if (layout.isTablet) {
                    val (leadColsAndRows, tabletTopEvents, eventRows) = tabletLeadPlan
                    val (leadCols, leadRows) = leadColsAndRows
                    if (leadRows.isNotEmpty()) {
                        items(
                            items = leadRows,
                            key = { row -> row.joinToString("|") { it.key } },
                            contentType = { "today-tablet-lead-row" }
                        ) { rowItems ->
                            TabletCenteredContainer {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = layout.horizontalPadding),
                                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    rowItems.forEach { cardItem ->
                                        val editorialCellModifier = Modifier
                                            .weight(1f)
                                            .height(430.dp)
                                        val listCellModifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 430.dp)
                                        when (cardItem) {
                                            is TodayTabletLeadCard.Tall -> TodayTallEditorialCard(
                                                card = cardItem.card,
                                                onOpenApp = onOpenApp,
                                                useFixedAspectRatio = false,
                                                modifier = editorialCellModifier
                                            )
                                            is TodayTabletLeadCard.Popular -> TodayGroupedListCard(
                                                model = cardItem.model,
                                                onOpenApp = onOpenApp,
                                                maxRows = 4,
                                                fillHeight = false,
                                                modifier = listCellModifier
                                            )
                                            is TodayTabletLeadCard.DreamBig -> TodayDreamBigCard(
                                                story = cardItem.story,
                                                onOpenShelf = onOpenShelf,
                                                useFixedAspectRatio = false,
                                                modifier = editorialCellModifier
                                            )
                                        }
                                    }
                                    repeat((leadCols - rowItems.size).coerceAtLeast(0)) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                            Spacer(Modifier.height(20.dp))
                        }
                    }

                    if (tabletTopEvents.isNotEmpty()) {
                        item(key = "today-top-events-header", contentType = "today-events-header") {
                            Spacer(Modifier.height(4.dp))
                            TabletCenteredContainer {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = layout.horizontalPadding)
                                ) {
                                    Text(
                                        text = stringResource(R.string.today_events_header),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontSize = 24.sp,
                                        lineHeight = 28.sp,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = (-0.4).sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = stringResource(R.string.today_events_subtitle),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontSize = 14.sp,
                                        lineHeight = 18.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Spacer(Modifier.height(14.dp))
                        }

                        items(
                            items = eventRows,
                            key = { row -> row.joinToString("|") { "today-event-${it.id}-${it.app.packageName}" } },
                            contentType = { "today-tablet-event-row" }
                        ) { rowCards ->
                            TabletCenteredContainer {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = layout.horizontalPadding),
                                    horizontalArrangement = Arrangement.spacedBy(20.dp)
                                ) {
                                    rowCards.forEach { card ->
                                        TodayTallEditorialCard(
                                            card = card,
                                            onOpenApp = onOpenApp,
                                            useFixedAspectRatio = false,
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(430.dp)
                                        )
                                    }
                                    repeat((layout.todayColumns - rowCards.size).coerceAtLeast(0)) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                            Spacer(Modifier.height(20.dp))
                        }
                    }

                    todayDiscoveryShelfSection(
                        key = "today-shelf-discover-arcade",
                        shelf = uiState.discoverArcadeShelf,
                        visibleApps = visibleDiscoverArcadeApps,
                        onOpenShelf = onOpenShelf,
                        onOpenApp = onOpenApp
                    )
                    todayDiscoveryShelfSection(
                        key = "today-shelf-powered-by-ai",
                        shelf = uiState.poweredByAiShelf,
                        visibleApps = visiblePoweredByAiApps,
                        onOpenShelf = onOpenShelf,
                        onOpenApp = onOpenApp
                    )
                    todayDiscoveryShelfSection(
                        key = "today-shelf-essential-daily",
                        shelf = uiState.essentialDailyShelf,
                        visibleApps = visibleEssentialDailyApps,
                        onOpenShelf = onOpenShelf,
                        onOpenApp = onOpenApp
                    )
                } else {
                    // Block 1: Lead Tall Editorial Card
                    visibleLeadHeroCard?.let { lead ->
                            item(key = "today-lead-hero-${lead.id}", contentType = "today-tall-card") {
                                TodayTallEditorialCard(
                                    card = lead,
                                    onOpenApp = onOpenApp,
                                    modifier = Modifier.padding(horizontal = TODAY_HORIZONTAL_PADDING)
                                )
                                Spacer(Modifier.height(24.dp))
                            }
                        }

                    // Block 3: Grouped Trending List Card ("Try These Popular Apps")
                    visiblePopularAppsCard?.let { popular ->
                            item(key = "today-popular-grouped", contentType = "today-grouped-list") {
                                TodayGroupedListCard(
                                    model = popular,
                                    onOpenApp = onOpenApp,
                                    modifier = Modifier.padding(horizontal = TODAY_HORIZONTAL_PADDING)
                                )
                                Spacer(Modifier.height(24.dp))
                            }
                        }

                    // Block 4: Dream Big Pure Visual Editorial Story Card
                    uiState.dreamBigStoryCard?.takeIf { it.artworkUrl.isNotBlank() }?.let { dreamBig ->
                        item(key = "today-dream-big", contentType = "today-dream-big") {
                            TodayDreamBigSection(
                                story = dreamBig,
                                onOpenShelf = onOpenShelf
                            )
                            Spacer(Modifier.height(24.dp))
                        }
                    }

                    // Block 5: Today's Top Events Vertical Magazine Stream
                    if (validTopEvents.isNotEmpty()) {
                        item(key = "today-top-events-header", contentType = "today-events-header") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = TODAY_HORIZONTAL_PADDING)
                            ) {
                                Text(
                                    text = stringResource(R.string.today_events_header),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = 24.sp,
                                    lineHeight = 28.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = (-0.4).sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = stringResource(R.string.today_events_subtitle),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 14.sp,
                                    lineHeight = 18.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.height(14.dp))
                        }

                        items(
                            items = validTopEvents,
                            key = { "today-event-${it.id}-${it.app.packageName}" },
                            contentType = { "today-tall-card" }
                        ) { card ->
                            TodayTallEditorialCard(
                                card = card,
                                onOpenApp = onOpenApp,
                                modifier = Modifier.padding(horizontal = TODAY_HORIZONTAL_PADDING)
                            )
                            Spacer(Modifier.height(24.dp))
                        }
                    }

                    // Block 6: Bottom 3-Row Discovery Shelves
                    todayDiscoveryShelfSection(
                        key = "today-shelf-discover-arcade",
                        shelf = uiState.discoverArcadeShelf,
                        visibleApps = visibleDiscoverArcadeApps,
                        onOpenShelf = onOpenShelf,
                        onOpenApp = onOpenApp
                    )
                    todayDiscoveryShelfSection(
                        key = "today-shelf-powered-by-ai",
                        shelf = uiState.poweredByAiShelf,
                        visibleApps = visiblePoweredByAiApps,
                        onOpenShelf = onOpenShelf,
                        onOpenApp = onOpenApp
                    )
                    todayDiscoveryShelfSection(
                        key = "today-shelf-essential-daily",
                        shelf = uiState.essentialDailyShelf,
                        visibleApps = visibleEssentialDailyApps,
                        onOpenShelf = onOpenShelf,
                        onOpenApp = onOpenApp
                    )
                }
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

private sealed interface TodayTabletLeadCard {
    val key: String
    data class Tall(val card: TodayTallCardModel) : TodayTabletLeadCard {
        override val key: String get() = "tall:${card.id}"
    }
    data class Popular(val model: TodayPopularAppsCardModel) : TodayTabletLeadCard {
        override val key: String get() = "pop:${model.title}"
    }
    data class DreamBig(val story: TodayDreamBigStoryModel) : TodayTabletLeadCard {
        override val key: String get() = "dream:${story.feedKey}:${story.headline}"
    }
}

@Composable
private fun TodayTabletDateHeader(
    canvasBackground: Color,
    isGlassActive: Boolean,
    showAccountButton: Boolean,
    onOpenAvailableUpdates: () -> Unit,
    onOpenInstalledApps: () -> Unit,
    onOpenAccount: () -> Unit,
    modifier: Modifier = Modifier
) {
    val updatesCount by remember {
        UpdatesRepository.availableUpdates
            .map { it.size }
            .distinctUntilChanged()
    }.collectAsState(initial = UpdatesRepository.availableUpdates.value.size)

    val layout = LocalAppWindowLayout.current
    val configuration = LocalConfiguration.current
    val activeLocale = remember(configuration) {
        configuration.locales.takeIf { !it.isEmpty }?.get(0) ?: Locale.getDefault()
    }
    val dateText = remember(activeLocale) {
        val pattern = DateFormat.getBestDateTimePattern(activeLocale, "EEEEMMMMd")
        SimpleDateFormat(pattern, activeLocale).format(Date())
    }
    val isDark = LocalAppColors.current.isDark
    val pillTint = if (isDark) Color(0xFF1C1C1E).copy(alpha = 0.44f) else Color.White.copy(alpha = 0.50f)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = layout.horizontalPadding)
            .padding(top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = dateText,
            style = AppTypography.subheadline.copy(
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (updatesCount > 0) {
                val badgeText = if (updatesCount > 99) "99+" else updatesCount.toString()
                Box {
                    IosLiquidGlassCircleButton(
                        icon = Icons.Rounded.ArrowCircleDown,
                        contentDescription = stringResource(R.string.settings_available_updates),
                        onClick = onOpenAvailableUpdates,
                        backdrop = null,
                        isActive = isGlassActive,
                        size = 36.dp,
                        iconSize = 18.dp,
                        surfaceColor = pillTint
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 3.dp, y = (-3).dp)
                            .defaultMinSize(minWidth = 16.dp, minHeight = 16.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFFF3B30))
                            .border(1.5.dp, canvasBackground, CircleShape)
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = badgeText,
                            color = Color.White,
                            fontSize = 10.sp,
                            lineHeight = 11.sp,
                            fontWeight = FontWeight.Bold,
                            style = TextStyle(fontFamily = IosFontFamily, fontFeatureSettings = "tnum"),
                            maxLines = 1
                        )
                    }
                }
            }
            IosLiquidGlassCircleButton(
                icon = Icons.Rounded.Apps,
                contentDescription = stringResource(R.string.settings_installed),
                onClick = onOpenInstalledApps,
                backdrop = null,
                isActive = isGlassActive,
                size = 36.dp,
                iconSize = 18.dp,
                surfaceColor = pillTint
            )
            if (showAccountButton) {
                TabletAccountAvatarButton(
                    updatesCount = 0,
                    backdrop = null,
                    isActive = isGlassActive,
                    onClick = onOpenAccount,
                    buttonSize = 36.dp,
                    avatarSize = 27.dp
                )
            }
        }
    }
}

@Composable
private fun TodayTabletFirstLaunchSkeleton(
    columns: Int,
    horizontalPadding: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier
) {
    IosShimmerGroup {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPadding),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            repeat(2) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    repeat(columns) {
                        IosShimmerBox(
                            modifier = Modifier
                                .weight(1f)
                                .height(410.dp),
                            shape = TODAY_CARD_SHAPE
                        )
                    }
                }
            }
        }
    }
}

/* -------------------------------------------------------------------------- *
 * Top Large Header ("Today" + Updates, Installed & Profile Action Cluster)
 * -------------------------------------------------------------------------- */

@Composable
private fun TodayLargeHeader(
    canvasBackground: Color,
    todayBackdrop: LayerBackdrop,
    isGlassActive: Boolean,
    areOverlaysOpen: Boolean,
    onOpenAvailableUpdates: () -> Unit,
    onOpenInstalledApps: () -> Unit,
    onOpenAccount: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sharedBackdrop = LocalScreenBackdrop.current
    val activeBackdrop = sharedBackdrop ?: todayBackdrop
    val captureLocalHeaderBackdrop = isGlassActive && sharedBackdrop == null

    Box(
        modifier = modifier
            .fillMaxWidth()
            .zIndex(1f)
            .statusBarsPadding()
            .graphicsLayer { clip = false }
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .then(
                    if (captureLocalHeaderBackdrop) Modifier.layerBackdrop(todayBackdrop)
                    else Modifier
                )
                .background(canvasBackground)
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = TODAY_HORIZONTAL_PADDING)
                .padding(top = 12.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val dockState = com.ios27.appstore.ui.components.LocalActiveDownloadsDockState.current
            Text(
                text = stringResource(R.string.tab_today),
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
                    .padding(horizontal = 8.dp)
                    .onGloballyPositioned { coords ->
                        dockState?.updateDockSlot(0, coords.boundsInRoot(), compact = true)
                    }
            )

            CompositionLocalProvider(LocalMetaballOverlayOpen provides areOverlaysOpen) {
                TodayDropletClusterHost(
                    canvasBackground = canvasBackground,
                    backdrop = if (isGlassActive) activeBackdrop else null,
                    isGlassActive = isGlassActive,
                    onOpenAvailableUpdates = onOpenAvailableUpdates,
                    onOpenInstalledApps = onOpenInstalledApps,
                    onOpenAccount = onOpenAccount,
                    modifier = Modifier.wrapContentWidth()
                )
            }
        }
    }
}

@Composable
private fun TodayDropletClusterHost(
    canvasBackground: Color,
    backdrop: Backdrop?,
    isGlassActive: Boolean,
    onOpenAvailableUpdates: () -> Unit,
    onOpenInstalledApps: () -> Unit,
    onOpenAccount: () -> Unit,
    modifier: Modifier = Modifier
) {
    val updatesCount by remember {
        UpdatesRepository.availableUpdates
            .map { it.size }
            .distinctUntilChanged()
    }.collectAsState(initial = UpdatesRepository.availableUpdates.value.size)

    LiquidDropletCluster(
        updatesCount = updatesCount,
        canvasBackground = canvasBackground,
        backdrop = backdrop,
        isGlassActive = isGlassActive,
        onOpenAvailableUpdates = onOpenAvailableUpdates,
        onOpenInstalledApps = onOpenInstalledApps,
        onOpenAccount = onOpenAccount,
        modifier = modifier
    )
}

@Composable
private fun TodayFirstLaunchSkeleton(modifier: Modifier = Modifier) {
    IosShimmerGroup {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = TODAY_HORIZONTAL_PADDING)
        ) {
            IosShimmerBox(
                modifier = Modifier.todayEditorialCardSize(),
                shape = TODAY_CARD_SHAPE
            )
            Spacer(Modifier.height(24.dp))
            IosShimmerBox(
                modifier = Modifier.todayEditorialCardSize(),
                shape = TODAY_CARD_SHAPE
            )
        }
    }
}

/* -------------------------------------------------------------------------- *
 * Block 1 & Block 5: Apple Today Magazine Editorial Card (aspectRatio 0.84f)
 * -------------------------------------------------------------------------- */

@Composable
private fun TodayTallEditorialCard(
    card: TodayTallCardModel,
    onOpenApp: (AppInfo) -> Unit,
    modifier: Modifier = Modifier,
    useFixedAspectRatio: Boolean = true
) {
    val colors = LocalAppColors.current
    val hasTopBadge = card.statusLabel.isNotBlank()
    val artworkAccent = remember(card.artworkBgColorArgb) {
        card.artworkBgColorArgb?.let { applyTodayAppleHslGuard(Color(it.toInt())) }
    }
    val targetBaseColor = rememberTodayEditorialColor(
        primaryUrl = card.artworkUrl,
        secondaryUrl = card.app.iconUrl,
        fallback = artworkAccent ?: Color(0xFF1E568E)
    )
    val cardBaseColor by animateColorAsState(
        targetValue = targetBaseColor,
        animationSpec = tween(durationMillis = 240),
        label = "todayTallBaseColor"
    )
    val artworkFeatherBrush = remember(cardBaseColor) {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.00f to Color.Transparent,
                0.42f to Color.Transparent,
                0.68f to cardBaseColor.copy(alpha = 0.62f),
                0.88f to cardBaseColor.copy(alpha = 0.96f),
                1.00f to cardBaseColor
            )
        )
    }
    val categoryText = localizedTodayAppSubtitle(card.app)

    Box(
        modifier = modifier
            .then(if (useFixedAspectRatio) Modifier.todayEditorialCardSize() else Modifier)
            .todayPressScale(0.985f)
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
                .clip(TODAY_CARD_SHAPE)
                .background(cardBaseColor)
                .appContextClickable(app = card.app) { onOpenApp(card.app) }
        ) {
        // Upper artwork reaching ~74% of card height so it sits cleanly behind eyebrow & headline.
        // Cards with a top badge inset artwork by 4.dp concentric bezel (18.dp - 4.dp = 14.dp top corners).
        val artworkBoxModifier = if (hasTopBadge) {
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .fillMaxHeight(0.74f)
                .padding(start = 4.dp, end = 4.dp, top = 4.dp)
                .clip(TODAY_ARTWORK_INSET_SHAPE)
        } else {
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .fillMaxHeight(0.74f)
        }

        Box(modifier = artworkBoxModifier) {
            CrossfadeAsyncImage(
                url = card.artworkUrl,
                contentDescription = card.headline,
                contentScale = ContentScale.Crop,
                alignment = Alignment.Center,
                filterQuality = FilterQuality.Low,
                showShimmer = true,
                targetWidth = 420.dp,
                targetHeight = 330.dp,
                modifier = Modifier.fillMaxSize()
            )

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(artworkFeatherBrush)
            )
        }

        // Flush Top-Start badge sharing exact cardBaseColor — zero seam/crack against the 4.dp frame.
        if (hasTopBadge) {
            val cleanStatusLabel = remember(card.statusLabel) {
                StoreTextSanitizer.sanitizeSingleLine(card.statusLabel)
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .clip(TODAY_RIBBON_SHAPE)
                    .background(cardBaseColor)
                    .padding(start = 14.dp, end = 12.dp, top = 7.dp, bottom = 7.dp)
            ) {
                Text(
                    text = localizeTodayEditorialLabel(cleanStatusLabel.uppercase(Locale.US)),
                    color = Color.White,
                    fontSize = 11.sp,
                    lineHeight = 13.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Crisp Editorial Copy Block + Flush 64.dp Integrated Bottom App Strip
        Column(modifier = Modifier.fillMaxSize()) {
            Spacer(Modifier.weight(1f))

            TodayCardEditorialCopyBlock(
                eyebrow = card.eyebrow,
                headline = card.headline,
                subtitle = card.subtitle
            )

            Spacer(Modifier.height(14.dp))

            TodayCardAppFooterStrip(
                app = card.app,
                subtitleOverride = categoryText
            )
        }
        }
    }
}

/* -------------------------------------------------------------------------- *
 * Block 3: Grouped List Card ("Try These Popular Apps")
 * -------------------------------------------------------------------------- */

@Composable
private fun TodayGroupedListCard(
    model: TodayPopularAppsCardModel,
    onOpenApp: (AppInfo) -> Unit,
    modifier: Modifier = Modifier,
    maxRows: Int = 5,
    fillHeight: Boolean = false
) {
    val colors = LocalAppColors.current
    val surfaceColor = if (colors.isDark) Color(0xFF1C1C1E) else Color.White
    val iconBorderColor = if (colors.isDark) {
        Color.White.copy(alpha = 0.12f)
    } else {
        Color.Black.copy(alpha = 0.08f)
    }
    val dividerColor = if (colors.isDark) {
        Color.White.copy(alpha = 0.10f)
    } else {
        Color.Black.copy(alpha = 0.08f)
    }
    val rows = remember(model.apps, maxRows) { model.apps.distinctBy { it.packageName }.take(maxRows) }
    if (rows.isEmpty()) return

    Box(
        modifier = modifier
            .fillMaxWidth()
            .iosCardShadow(
                cornerRadius = 18.dp,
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
                .then(if (fillHeight) Modifier.fillMaxHeight() else Modifier)
                .clip(TODAY_CARD_SHAPE)
                .background(surfaceColor)
                .then(
                    if (!colors.isDark) {
                        Modifier.border(0.5.dp, Color.Black.copy(alpha = 0.04f), TODAY_CARD_SHAPE)
                    } else {
                        Modifier
                    }
                )
                .padding(20.dp)
        ) {
            if (model.eyebrow.isNotBlank()) {
                Text(
                    text = StoreCopyLocalizer.localizedTodaySectionCopy(model.eyebrow.trim().uppercase(Locale.US)),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    lineHeight = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.4.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
            }
            Text(
                text = StoreCopyLocalizer.localizedTodaySectionCopy(model.title),
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 24.sp,
                lineHeight = 28.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.4).sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(14.dp))

            rows.forEachIndexed { index, app ->
                TodayGroupedAppRow(
                    app = app,
                    dividerColor = dividerColor,
                    iconBorderColor = iconBorderColor,
                    showDivider = index < rows.lastIndex,
                    onClick = { onOpenApp(app) }
                )
            }
        }
    }
}

@Composable
private fun TodayGroupedAppRow(
    app: AppInfo,
    dividerColor: Color,
    iconBorderColor: Color,
    showDivider: Boolean,
    onClick: () -> Unit
) {
    val iconUrl = remember(app.iconUrl) { app.iconUrl?.let { upgradePlayImageUrl(it, 256) } }
    val cleanName = remember(app.name) { cleanDisplayName(app.name) }
    val subtitle = localizedTodayAppSubtitle(app)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .appContextClickable(app = app, onClick = onClick)
            .padding(vertical = 8.dp)
            .drawBehind {
                if (showDivider) {
                    val startX = 62.dp.toPx()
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
                .size(50.dp)
                .clip(TODAY_GROUPED_ICON_SHAPE)
                .border(0.5.dp, iconBorderColor, TODAY_GROUPED_ICON_SHAPE)
        ) {
            CrossfadeAsyncImage(
                url = iconUrl,
                contentDescription = cleanName,
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.Low,
                showShimmer = true,
                targetWidth = 50.dp,
                targetHeight = 50.dp,
                modifier = Modifier.fillMaxSize()
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = cleanName,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 15.sp,
                lineHeight = 19.sp,
                fontWeight = FontWeight.SemiBold,
                style = TextStyle(fontFamily = IosFontFamily, textDirection = TextDirection.ContentOrLtr),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
                lineHeight = 17.sp,
                style = TextStyle(fontFamily = IosFontFamily, textDirection = TextDirection.ContentOrLtr),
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
 * Block 4: Dream Big Pure Visual Editorial Story Card (~410.dp)
 * -------------------------------------------------------------------------- */

@Composable
private fun TodayDreamBigSection(
    story: TodayDreamBigStoryModel,
    onOpenShelf: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = StoreCopyLocalizer.localizedTodaySectionCopy(story.sectionHeading.ifBlank { "Dream Big" }),
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 24.sp,
            lineHeight = 28.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.4).sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = TODAY_HORIZONTAL_PADDING)
        )
        Spacer(Modifier.height(12.dp))

        TodayDreamBigCard(
            story = story,
            onOpenShelf = onOpenShelf,
            useFixedAspectRatio = true,
            modifier = Modifier.padding(horizontal = TODAY_HORIZONTAL_PADDING)
        )
    }
}

@Composable
private fun TodayDreamBigCard(
    story: TodayDreamBigStoryModel,
    onOpenShelf: (String) -> Unit,
    modifier: Modifier = Modifier,
    useFixedAspectRatio: Boolean = true
) {
    val colors = LocalAppColors.current
    val artworkAccent = remember(story.artworkBgColorArgb) {
        story.artworkBgColorArgb?.let { applyTodayAppleHslGuard(Color(it.toInt())) }
    }
    val targetBaseColor = rememberTodayEditorialColor(
        primaryUrl = story.artworkUrl,
        secondaryUrl = null,
        fallback = artworkAccent ?: Color(0xFF1E4C7A)
    )
    val baseColor by animateColorAsState(
        targetValue = targetBaseColor,
        animationSpec = tween(durationMillis = 240),
        label = "dreamBigBaseColor"
    )
    val dreamBigFeatherBrush = remember(baseColor) {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.00f to Color.Transparent,
                0.42f to Color.Transparent,
                0.68f to baseColor.copy(alpha = 0.62f),
                0.88f to baseColor.copy(alpha = 0.96f),
                1.00f to baseColor
            )
        )
    }

    Box(
        modifier = modifier
            .then(if (useFixedAspectRatio) Modifier.todayEditorialCardSize() else Modifier)
            .todayPressScale(0.985f)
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
                .clip(TODAY_CARD_SHAPE)
                .background(baseColor)
                .clickable { onOpenShelf(story.feedKey.ifBlank { "today_shelf:dream_big" }) }
        ) {
            CrossfadeAsyncImage(
                url = story.artworkUrl,
                contentDescription = story.headline,
                contentScale = ContentScale.Crop,
                alignment = Alignment.Center,
                filterQuality = FilterQuality.Low,
                showShimmer = true,
                targetWidth = 420.dp,
                targetHeight = 438.dp,
                modifier = Modifier.fillMaxSize()
            )

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(dreamBigFeatherBrush)
            )

            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(bottom = 18.dp)
            ) {
                TodayCardEditorialCopyBlock(
                    eyebrow = StoreCopyLocalizer.localizedTodaySectionCopy(
                        story.eyebrow.ifBlank { story.sectionHeading }
                    ),
                    headline = StoreCopyLocalizer.localizedTodaySectionCopy(story.headline),
                    subtitle = StoreCopyLocalizer.localizedTodaySectionCopy(story.subtitle)
                )
            }
        }
    }
}

/* -------------------------------------------------------------------------- *
 * Block 6: Bottom 3-Row Snapping Discovery Shelves
 * -------------------------------------------------------------------------- */

private fun LazyListScope.todayDiscoveryShelfSection(
    key: String,
    shelf: TodayDiscoveryShelfModel,
    visibleApps: ImmutableList<AppInfo>,
    onOpenShelf: (String) -> Unit,
    onOpenApp: (AppInfo) -> Unit
) {
    if (visibleApps.isEmpty()) return
    item(key = key, contentType = "today-discovery-shelf") {
        TabletCenteredContainer {
            Column(modifier = Modifier.fillMaxWidth()) {
                TodaySectionDivider()
                Spacer(Modifier.height(18.dp))
                TodayShelfSectionHeader(
                    title = StoreCopyLocalizer.localizedTodaySectionCopy(shelf.title),
                    subtitle = StoreCopyLocalizer.localizedTodaySectionCopy(shelf.subtitle),
                    onClick = { onOpenShelf(shelf.feedKey) }
                )
                Spacer(Modifier.height(10.dp))
                TodayDiscoveryShelfPager(
                    apps = visibleApps,
                    onAppClick = onOpenApp
                )
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun TodaySectionDivider(modifier: Modifier = Modifier) {
    val layout = LocalAppWindowLayout.current
    val hPad = if (layout.isTablet) layout.horizontalPadding else TODAY_HORIZONTAL_PADDING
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

@Composable
private fun TodayShelfSectionHeader(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val layout = LocalAppWindowLayout.current
    val hPad = if (layout.isTablet) layout.horizontalPadding else TODAY_HORIZONTAL_PADDING
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = hPad, vertical = 2.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = title,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 22.sp,
                lineHeight = 26.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.4).sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.width(2.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = stringResource(R.string.common_see_all_item, title),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp)
            )
        }
        if (subtitle.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 14.sp,
                lineHeight = 18.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TodayDiscoveryShelfPager(
    apps: ImmutableList<AppInfo>,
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
            col.joinToString("|") { it.packageName }.ifEmpty { "today-page-$pageIndex" }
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
                    key = { pageIndex, _ -> pageKeys.getOrNull(pageIndex) ?: "today-page-$pageIndex" },
                    contentType = { _, _ -> "today-shelf-column" }
                ) { _, columnApps ->
                    Column(modifier = Modifier.width(colWidth)) {
                        columnApps.forEachIndexed { rowIndex, app ->
                            TodayDiscoveryShelfRow(
                                app = app,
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
            val pageWidth = (maxWidth - 36.dp) * 0.94f

            HorizontalPager(
                state = pagerState,
                pageSize = PageSize.Fixed(pageWidth),
                contentPadding = PaddingValues(horizontal = TODAY_HORIZONTAL_PADDING),
                pageSpacing = 12.dp,
                key = { pageIndex ->
                    currentPageKeys.getOrNull(pageIndex) ?: "today-page-fallback-$pageIndex"
                },
                modifier = Modifier.fillMaxWidth()
            ) { pageIndex ->
                val columnApps = currentColumns.getOrNull(pageIndex) ?: return@HorizontalPager
                Column(modifier = Modifier.fillMaxWidth()) {
                    columnApps.forEachIndexed { rowIndex, app ->
                        TodayDiscoveryShelfRow(
                            app = app,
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
private fun TodayDiscoveryShelfRow(
    app: AppInfo,
    showDivider: Boolean,
    onClick: () -> Unit
) {
    val iconSize = if (LocalAppWindowLayout.current.isTablet) 56.dp else 60.dp
    val isDark = LocalAppColors.current.isDark
    val dividerColor = if (isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.08f)
    val iconBorderColor = if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f)
    val highResUrl = remember(app.iconUrl) { app.iconUrl?.let { upgradePlayImageUrl(it, 256) } }
    val subtitle = localizedTodayAppSubtitle(app)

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
                .clip(TODAY_SHELF_ICON_SHAPE)
                .border(0.5.dp, iconBorderColor, TODAY_SHELF_ICON_SHAPE),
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

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = app.name,
                style = AppTypography.subheadline.copy(
                    fontSize = 16.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Medium,
                    textDirection = TextDirection.ContentOrLtr
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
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
 * Shared Today Card Geometry, Editorial Copy & Sleek 64.dp Footer Strip
 * -------------------------------------------------------------------------- */

/**
 * Deterministic `0.84f` aspect ratio clamped smoothly between `395.dp` and `438.dp`
 * so Today cards maintain authentic iPhone vertical proportions without subcomposition.
 */
@Composable
private fun Modifier.todayEditorialCardSize(): Modifier {
    val density = LocalDensity.current
    val minHeightPx = with(density) { 395.dp.toPx() }.roundToInt()
    val maxHeightPx = with(density) { 438.dp.toPx() }.roundToInt()
    return this
        .fillMaxWidth()
        .layout { measurable, constraints ->
            val width = if (constraints.hasBoundedWidth) {
                constraints.maxWidth
            } else {
                constraints.minWidth
            }.coerceAtLeast(1)
            val targetHeight = (width / 0.84f).roundToInt().coerceIn(minHeightPx, maxHeightPx)
            val placeable = measurable.measure(Constraints.fixed(width, targetHeight))
            layout(placeable.width, placeable.height) {
                placeable.placeRelative(0, 0)
            }
        }
}

@Composable
private fun TodayCardEditorialCopyBlock(
    eyebrow: String,
    headline: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    val cleanEyebrow = remember(eyebrow) { StoreTextSanitizer.sanitizeSingleLine(eyebrow) }
    val cleanHeadline = remember(headline) { StoreTextSanitizer.sanitizeSingleLine(headline) }
    val cleanSubtitle = remember(subtitle) { StoreTextSanitizer.sanitizeSingleLine(subtitle) }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
    ) {
        if (cleanEyebrow.isNotBlank()) {
            Text(
                text = localizeTodayEditorialLabel(cleanEyebrow.uppercase(Locale.US)),
                color = Color.White.copy(alpha = 0.78f),
                fontSize = 12.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.4.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(3.dp))
        }
        Text(
            text = cleanHeadline,
            color = Color.White,
            fontSize = 24.sp,
            lineHeight = 27.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.3).sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (cleanSubtitle.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = cleanSubtitle,
                color = Color.White.copy(alpha = 0.84f),
                fontSize = 13.5.sp,
                lineHeight = 17.sp,
                fontWeight = FontWeight.Normal,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun TodayCardAppFooterStrip(
    app: AppInfo,
    subtitleOverride: String? = null,
    modifier: Modifier = Modifier
) {
    val cleanName = remember(app.name) { cleanDisplayName(app.name) }
    val appSubtitle = subtitleOverride?.takeIf { it.isNotBlank() } ?: localizedTodayAppSubtitle(app)
    val iconUrl = remember(app.iconUrl) {
        app.iconUrl?.let { upgradePlayImageUrl(it, 256) }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp)
            .background(Color.Black.copy(alpha = 0.16f))
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CrossfadeAsyncImage(
            url = iconUrl,
            contentDescription = cleanName,
            contentScale = ContentScale.Crop,
            filterQuality = FilterQuality.Low,
            showShimmer = true,
            targetWidth = 42.dp,
            targetHeight = 42.dp,
            modifier = Modifier
                .size(42.dp)
                .clip(TODAY_STRIP_ICON_SHAPE)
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
                text = appSubtitle,
                color = Color.White.copy(alpha = 0.78f),
                fontSize = 12.5.sp,
                lineHeight = 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            IosAppActionButton(
                app = app,
                variant = IosActionButtonVariant.HERO_TRANSLUCENT,
                compactTodayFooterStyle = true
            )
            if (app.offersIap == true) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.detail_in_app_purchases),
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 8.sp,
                    lineHeight = 9.sp,
                    maxLines = 1
                )
            }
        }
    }
}

/* -------------------------------------------------------------------------- *
 * Vivid Apple Palette Extractor & HSL Saturation-Preserving Contrast Guard
 * -------------------------------------------------------------------------- */

private object TodayEditorialPaletteCache {
    private val cache = LruCache<String, Color>(256)
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<Color?>>()

    fun peek(url: String?): Color? = url?.takeIf { it.isNotBlank() }?.let { cache.get(it) }

    suspend fun getOrExtract(context: Context, url: String?): Color? {
        if (url.isNullOrBlank()) return null
        cache.get(url)?.let { return it }
        inFlight[url]?.let { return it.await() }
        val deferred = CompletableDeferred<Color?>()
        inFlight.putIfAbsent(url, deferred)?.let { return it.await() }
        return try {
            val extracted = extractVividAppleSwatch(context, url)
            if (extracted != null) cache.put(url, extracted)
            deferred.complete(extracted)
            extracted
        } catch (_: Throwable) {
            deferred.complete(null)
            null
        } finally {
            inFlight.remove(url, deferred)
        }
    }

    private suspend fun extractVividAppleSwatch(context: Context, url: String): Color? {
        val bitmap = withContext(Dispatchers.IO) {
            val appContext = context.applicationContext
            val rawFallback = rawPlayImageUrl(url).takeIf { it != url }
            suspend fun fetch(target: String): Bitmap? = runCatching {
                val request = ImageRequest.Builder(appContext)
                    .data(target)
                    .size(48, 48)
                    .precision(Precision.INEXACT)
                    .bitmapConfig(Bitmap.Config.RGB_565)
                    .memoryCachePolicy(CachePolicy.DISABLED)
                    .allowHardware(false)
                    .build()
                val result = appContext.imageLoader.execute(request) as? SuccessResult
                (result?.drawable as? BitmapDrawable)?.bitmap
            }.getOrNull()
            fetch(url) ?: rawFallback?.let { fetch(it) }
        } ?: return null

        return withContext(Dispatchers.Default) {
            runCatching {
                val w = bitmap.width
                val h = bitmap.height
                if (w <= 0 || h <= 0) return@runCatching null
                val pixels = IntArray(w * h)
                bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

                // Quantize into 5-bit RGB buckets (32768-space sparse map) to compute true
                // Palette-equivalent swatches: vibrant -> darkVibrant -> dominant -> muted.
                val counts = HashMap<Int, Int>(128)
                val sumR = HashMap<Int, Int>(128)
                val sumG = HashMap<Int, Int>(128)
                val sumB = HashMap<Int, Int>(128)
                for (p in pixels) {
                    val r = (p shr 16) and 0xFF
                    val g = (p shr 8) and 0xFF
                    val b = p and 0xFF
                    val key = ((r shr 4) shl 8) or ((g shr 4) shl 4) or (b shr 4)
                    counts[key] = (counts[key] ?: 0) + 1
                    sumR[key] = (sumR[key] ?: 0) + r
                    sumG[key] = (sumG[key] ?: 0) + g
                    sumB[key] = (sumB[key] ?: 0) + b
                }

                val hsl = FloatArray(3)
                var vibrantArgb: Int? = null
                var vibrantScore = -1.0
                var darkVibrantArgb: Int? = null
                var darkVibrantScore = -1.0
                var dominantArgb: Int? = null
                var dominantPop = -1
                var mutedArgb: Int? = null
                var mutedPop = -1

                for ((key, pop) in counts) {
                    val avgR = (sumR[key] ?: 0) / pop
                    val avgG = (sumG[key] ?: 0) / pop
                    val avgB = (sumB[key] ?: 0) / pop
                    val argb = android.graphics.Color.rgb(avgR, avgG, avgB)
                    ColorUtils.colorToHSL(argb, hsl)
                    val s = hsl[1]
                    val l = hsl[2]
                    val popWeight = sqrt(pop.toDouble())

                    if (l in 0.08f..0.94f && pop > dominantPop) {
                        dominantPop = pop
                        dominantArgb = argb
                    }
                    if (s >= 0.30f && l in 0.28f..0.72f) {
                        val score = popWeight * (0.45 + s * 2.2) * (1.0 - kotlin.math.abs(l - 0.50) * 0.5)
                        if (score > vibrantScore) {
                            vibrantScore = score
                            vibrantArgb = argb
                        }
                    }
                    if (s >= 0.30f && l in 0.14f..0.42f) {
                        val score = popWeight * (0.45 + s * 2.0)
                        if (score > darkVibrantScore) {
                            darkVibrantScore = score
                            darkVibrantArgb = argb
                        }
                    }
                    if (s in 0.08f..0.35f && l in 0.18f..0.78f && pop > mutedPop) {
                        mutedPop = pop
                        mutedArgb = argb
                    }
                }

                val chosenArgb = vibrantArgb
                    ?: darkVibrantArgb
                    ?: dominantArgb
                    ?: mutedArgb
                    ?: return@runCatching null
                applyTodayAppleHslGuard(Color(chosenArgb))
            }.getOrNull()
        }
    }
}

@Composable
private fun rememberTodayEditorialColor(
    primaryUrl: String?,
    secondaryUrl: String?,
    fallback: Color
): Color {
    val activeUrl = primaryUrl?.takeIf { it.isNotBlank() } ?: secondaryUrl
    val cached = remember(activeUrl) { TodayEditorialPaletteCache.peek(activeUrl) }
    if (cached != null) return cached
    val context = LocalContext.current
    return produceState(initialValue = fallback, activeUrl, secondaryUrl, fallback) {
        val resolved = TodayEditorialPaletteCache.getOrExtract(context, primaryUrl)
            ?: if (!secondaryUrl.isNullOrBlank() && secondaryUrl != primaryUrl) {
                TodayEditorialPaletteCache.getOrExtract(context, secondaryUrl)
            } else {
                null
            }
        if (resolved != null) {
            value = resolved
        }
    }.value
}

/**
 * HSL saturation-preserving contrast guard for white Today card typography:
 * - Chromatic artwork (`S >= 0.14f`): enriches vivid hue (`S in 0.42..0.85`), keeps
 *   `L in 0.24..0.44` so cyan, pink, blue, emerald, and gold stay vibrant — never muddy brown.
 * - Neutral monochrome artwork (`S < 0.14f`): clamps `S <= 0.06` and `L in 0.38..0.48`
 *   for a crisp silver-slate gradient.
 */
private fun applyTodayAppleHslGuard(rawColor: Color): Color {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(rawColor.copy(alpha = 1f).toArgb(), hsl)
    if (hsl[1] >= 0.14f) {
        hsl[1] = hsl[1].coerceIn(0.42f, 0.85f)
        hsl[2] = hsl[2].coerceIn(0.24f, 0.44f)
    } else {
        hsl[1] = hsl[1].coerceAtMost(0.06f)
        hsl[2] = hsl[2].coerceIn(0.38f, 0.48f)
    }
    return Color(ColorUtils.HSLToColor(hsl))
}

private fun formatTodayAppSubtitle(app: AppInfo): String {
    val base = formatAppRowSubtitle(app)
    return if (isGameOnly(app) && base == formatAppCategoryLabel(app.category)) {
        formatGameGenreLabel(app.category)
    } else {
        base
    }
}

@Composable
private fun localizedTodayAppSubtitle(app: AppInfo): String {
    val raw = remember(app.packageName, app.summary, app.category) {
        formatTodayAppSubtitle(app)
    }
    val fallbackCat = remember(app.category) {
        val baseCat = formatAppCategoryLabel(app.category)
        if (isGameOnly(app)) formatGameGenreLabel(app.category) else baseCat
    }
    return StoreCopyLocalizer.localizedRowSubtitle(raw = raw, fallbackCategory = fallbackCat)
}

@Composable
private fun Modifier.todayPressScale(target: Float = 0.94f): Modifier {
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (pressed) target else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "todayPressScale"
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

private tailrec fun Context.findTodayActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findTodayActivity()
    else -> null
}

@Composable
private fun localizeTodayEditorialLabel(raw: String): String =
    StoreCopyLocalizer.localizedEditorialBadge(raw)
