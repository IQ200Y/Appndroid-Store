package com.ios27.appstore.ui.screens

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.graphics.drawable.BitmapDrawable
import android.text.format.DateFormat
import android.util.LruCache
import android.view.Gravity
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import com.ios27.appstore.ui.components.iosLiquidGlassIconRim
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Precision
import coil.size.Scale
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
import com.ios27.appstore.ui.components.rememberProgressiveBlurRevealState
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

private val TODAY_CARD_SHAPE = RoundedCornerShape(18.dp)
private val TODAY_ARTWORK_INSET_SHAPE = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp)
private val TODAY_STRIP_ICON_SHAPE = RoundedCornerShape(10.dp)
private val TODAY_GROUPED_ICON_SHAPE = RoundedCornerShape(12.dp)
private val TODAY_SHELF_ICON_SHAPE = RoundedCornerShape(14.dp)
private val TODAY_RIBBON_SHAPE = RoundedCornerShape(bottomEnd = 12.dp)
private val TODAY_HORIZONTAL_PADDING = 20.dp

@Volatile
private var hasCompletedColdStartVideoGrace = false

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
    onOpenTodayStory: (TodayShelfCardUiModel) -> Unit = {},
    onOpenAccount: () -> Unit,
    onOpenInstalledApps: () -> Unit = {},
    onOpenAvailableUpdates: () -> Unit = {},
    onOpenGitHubApps: () -> Unit = {},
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

    val uiState by viewModel.uiState.collectAsState()
    val isOnline by NetworkMonitor.isOnline.collectAsState()
    val visibility by AppVisibilityManager.state.collectAsState()
    val layout = LocalAppWindowLayout.current
    val listState = com.ios27.appstore.ui.components.rememberNestedPrefetchLazyListState(3)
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
    val statusBlurReveal = rememberProgressiveBlurRevealState(listState)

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
    var activeAppListModal by remember { mutableStateOf<TodayAppListModalPayload?>(null) }
    val lifecycleOwner = LocalLifecycleOwner.current
    var isLifecycleResumed by remember { mutableStateOf(true) }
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

    val visibleShelves = remember(uiState.shelves, visibility) {
        uiState.shelves.mapNotNull { shelf ->
            val filteredCards = shelf.cards.mapNotNull { card ->
                when (card) {
                    is TodaySingleCardUiModel ->
                        card.takeIf { it.artworkUrl.isNotBlank() && !visibility.isExcludedFromDiscovery(it.app.packageName) }
                    is TodayMultiAppListCardUiModel -> {
                        val apps = visibility.filterDiscovery(card.apps).toImmutableList()
                        if (apps.size >= 3) card.copy(apps = apps) else null
                    }
                    is TodayIconRiverChartCardUiModel -> {
                        val apps = visibility.filterDiscovery(card.apps).toImmutableList()
                        if (apps.size >= 6) card.copy(apps = apps) else null
                    }
                    is TodayEditorialMultiAppHeroCardUiModel -> {
                        val apps = visibility.filterDiscovery(card.apps).toImmutableList()
                        if (apps.size >= 2 && card.artworkUrl.isNotBlank()) card.copy(apps = apps) else null
                    }
                    is TodayStreamingPosterRiverCardUiModel ->
                        card.takeIf { it.posterArtworks.size >= 4 && !visibility.isExcludedFromDiscovery(it.app.packageName) }
                }
            }
            if (filteredCards.isEmpty()) null else shelf.copy(cards = filteredCards.toImmutableList())
        }
    }

    val videoItemKeyToCardId = remember(visibleShelves) {
        buildMap<String, String> {
            visibleShelves.forEach { shelf ->
                shelf.cards.forEach { card ->
                    val hasVideo = when (card) {
                        is TodaySingleCardUiModel -> !card.videoUrl.isNullOrBlank()
                        is TodayEditorialMultiAppHeroCardUiModel -> !card.videoUrl.isNullOrBlank()
                        else -> false
                    }
                    if (hasVideo) {
                        put("vcard-${shelf.shelfIndex}-${card.id}", card.id)
                    }
                }
            }
        }
    }

    var coldStartVideoReady by remember { mutableStateOf(hasCompletedColdStartVideoGrace) }
    LaunchedEffect(Unit) {
        if (!coldStartVideoReady) {
            delay(2_600L)
            hasCompletedColdStartVideoGrace = true
            coldStartVideoReady = true
        }
    }

    val canAutoPlayVideo = isTabActive &&
        isLifecycleResumed &&
        !areOverlaysOpen &&
        activeAppListModal == null &&
        !glassConfig.isBatterySaverOverrideActive &&
        coldStartVideoReady

    val videoPositionsMs = remember { HashMap<String, Long>() }
    val videoPausedFrames = remember { mutableStateMapOf<String, ImageBitmap>() }
    val videoFrameOrder = remember { ArrayList<String>() }

    fun savePausedVideoState(cardId: String, positionMs: Long, frame: ImageBitmap?) {
        if (positionMs > 0L) videoPositionsMs[cardId] = positionMs
        if (frame != null) {
            videoPausedFrames[cardId] = frame
            videoFrameOrder.remove(cardId)
            videoFrameOrder.add(cardId)
            while (videoFrameOrder.size > 5) {
                val oldest = videoFrameOrder.removeAt(0)
                videoPausedFrames.remove(oldest)
            }
        }
    }

    var activeVideoCardId by remember { mutableStateOf<String?>(null) }

    val visibleVideoMetrics by remember(listState, videoItemKeyToCardId, canAutoPlayVideo) {
        derivedStateOf {
            if (!canAutoPlayVideo || videoItemKeyToCardId.isEmpty()) return@derivedStateOf emptyList<Triple<String, Float, Int>>()
            val info = listState.layoutInfo
            val start = info.viewportStartOffset
            val end = info.viewportEndOffset
            val viewportCenter = (start + end) / 2
            val out = ArrayList<Triple<String, Float, Int>>(4)
            for (itemInfo in info.visibleItemsInfo) {
                val cardId = videoItemKeyToCardId[itemInfo.key as? String] ?: continue
                val itemStart = itemInfo.offset
                val itemEnd = itemInfo.offset + itemInfo.size
                val visiblePx = (minOf(itemEnd, end) - maxOf(itemStart, start)).coerceAtLeast(0)
                val fraction = visiblePx.toFloat() / itemInfo.size.coerceAtLeast(1).toFloat()
                val dist = abs((itemStart + itemInfo.size / 2) - viewportCenter)
                out += Triple(cardId, fraction, dist)
            }
            out
        }
    }

    LaunchedEffect(visibleVideoMetrics, canAutoPlayVideo, listState.isScrollInProgress) {
        if (!canAutoPlayVideo || visibleVideoMetrics.isEmpty()) {
            activeVideoCardId = null
            return@LaunchedEffect
        }
        val currentId = activeVideoCardId
        val currentEntry = visibleVideoMetrics.firstOrNull { it.first == currentId && it.second > 0.05f }
        if (currentId != null && currentEntry == null) {
            activeVideoCardId = null
        }
        if (listState.isScrollInProgress) return@LaunchedEffect
        val targetId = if (currentEntry != null) {
            val dominantOther = visibleVideoMetrics
                .filter { it.first != currentId && it.second >= 0.65f && it.second > currentEntry.second + 0.25f }
                .maxWithOrNull(compareBy<Triple<String, Float, Int>> { it.second }.thenByDescending { -it.third })
            dominantOther?.first ?: currentId
        } else {
            visibleVideoMetrics
                .filter { it.second > 0.05f }
                .maxWithOrNull(compareBy<Triple<String, Float, Int>> { it.second }.thenByDescending { -it.third })
                ?.first
        }
        if (targetId != activeVideoCardId) {
            delay(220L)
            activeVideoCardId = targetId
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
                            onOpenAccount = onOpenAccount,
                            onOpenGitHubApps = onOpenGitHubApps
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
                        onOpenAccount = onOpenAccount,
                        onOpenGitHubApps = onOpenGitHubApps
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
                                onOpenAccount = onOpenAccount,
                                onOpenGitHubApps = onOpenGitHubApps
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
                            onOpenAccount = onOpenAccount,
                            onOpenGitHubApps = onOpenGitHubApps
                        )
                        Spacer(Modifier.height(10.dp))
                    }
                }

                if (visibleShelves.isEmpty()) {
                    item(key = "today-apple-status", contentType = "today-apple-status") {
                        if (!uiState.isLoadingAppleToday && uiState.appleTodayLoadFailed) {
                            if (layout.isTablet) {
                                TabletCenteredContainer {
                                    TodayStoriesRetryCard(
                                        onRetry = { viewModel.retryAppleToday() },
                                        modifier = Modifier.padding(horizontal = layout.horizontalPadding)
                                    )
                                }
                            } else {
                                TodayStoriesRetryCard(
                                    onRetry = { viewModel.retryAppleToday() },
                                    modifier = Modifier.padding(horizontal = TODAY_HORIZONTAL_PADDING)
                                )
                            }
                            Spacer(Modifier.height(24.dp))
                        } else {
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
                    }
                } else {
                    visibleShelves.forEachIndexed { visibleIdx, shelf ->
                        val shelfHPad = if (layout.isTablet) layout.horizontalPadding else 16.dp

                        if (shelf.title.isNotBlank()) {
                            item(key = "today-shelf-header-${shelf.shelfIndex}", contentType = "today-shelf-header") {
                                val headerContent: @Composable () -> Unit = {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = shelfHPad)
                                    ) {
                                        if (visibleIdx > 0) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(bottom = 14.dp)
                                                    .height(0.5.dp)
                                                    .background(
                                                        if (colors.isDark) Color.White.copy(alpha = 0.12f)
                                                        else Color.Black.copy(alpha = 0.10f)
                                                    )
                                            )
                                        }
                                        Text(
                                            text = shelf.title,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            fontSize = 22.sp,
                                            lineHeight = 26.sp,
                                            fontWeight = FontWeight.Bold,
                                            letterSpacing = (-0.35).sp,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (shelf.subtitle.isNotBlank()) {
                                            Spacer(Modifier.height(2.dp))
                                            Text(
                                                text = shelf.subtitle,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                fontSize = 14.sp,
                                                lineHeight = 18.sp,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                                if (layout.isTablet) {
                                    TabletCenteredContainer { headerContent() }
                                } else {
                                    headerContent()
                                }
                                Spacer(Modifier.height(12.dp))
                            }
                        }

                        if (layout.isTablet && shelf.cards.size >= 2) {
                            val shelfCols = when {
                                shelf.cards.size <= 1 -> 1
                                shelf.cards.size == 2 -> 2
                                shelf.cards.size == 4 && layout.todayColumns == 3 -> 2
                                else -> layout.todayColumns
                            }
                            val rows = shelf.cards.chunked(shelfCols)
                            items(
                                items = rows,
                                key = { row -> "trow-${shelf.shelfIndex}-${row.joinToString("|") { it.id }}" },
                                contentType = { "today-tablet-shelf-row" }
                            ) { rowCards ->
                                TabletCenteredContainer {
                                    if (rowCards.size == 1) {
                                        val card = rowCards.first()
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = shelfHPad),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            TodayShelfCardItem(
                                                card = card,
                                                onOpenApp = onOpenApp,
                                                onOpenTodayStory = onOpenTodayStory,
                                                onOpenAppList = { activeAppListModal = it },
                                                isVideoActive = glassConfig.allowFeedAutoplayVideos && activeVideoCardId == card.id,
                                                savedPositionMs = videoPositionsMs[card.id] ?: 0L,
                                                pausedFrame = videoPausedFrames[card.id],
                                                onSaveVideoState = { pos, bmp -> savePausedVideoState(card.id, pos, bmp) },
                                                useFixedHeight = true,
                                                modifier = Modifier
                                                    .widthIn(max = 580.dp)
                                                    .fillMaxWidth()
                                            )
                                        }
                                    } else {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = shelfHPad),
                                            horizontalArrangement = Arrangement.spacedBy(20.dp),
                                            verticalAlignment = Alignment.Top
                                        ) {
                                            rowCards.forEach { card ->
                                                TodayShelfCardItem(
                                                    card = card,
                                                    onOpenApp = onOpenApp,
                                                    onOpenTodayStory = onOpenTodayStory,
                                                    onOpenAppList = { activeAppListModal = it },
                                                    isVideoActive = glassConfig.allowFeedAutoplayVideos && activeVideoCardId == card.id,
                                                    savedPositionMs = videoPositionsMs[card.id] ?: 0L,
                                                    pausedFrame = videoPausedFrames[card.id],
                                                    onSaveVideoState = { pos, bmp -> savePausedVideoState(card.id, pos, bmp) },
                                                    useFixedHeight = true,
                                                    modifier = Modifier.weight(1f)
                                                )
                                            }
                                        }
                                    }
                                }
                                Spacer(Modifier.height(20.dp))
                            }
                        } else {
                            items(
                                items = shelf.cards,
                                key = { "vcard-${shelf.shelfIndex}-${it.id}" },
                                contentType = { it::class.simpleName }
                            ) { card ->
                                val isActiveVid = glassConfig.allowFeedAutoplayVideos && activeVideoCardId == card.id
                                if (layout.isTablet) {
                                    TabletCenteredContainer {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = shelfHPad),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            TodayShelfCardItem(
                                                card = card,
                                                onOpenApp = onOpenApp,
                                                onOpenTodayStory = onOpenTodayStory,
                                                onOpenAppList = { activeAppListModal = it },
                                                isVideoActive = isActiveVid,
                                                savedPositionMs = videoPositionsMs[card.id] ?: 0L,
                                                pausedFrame = videoPausedFrames[card.id],
                                                onSaveVideoState = { pos, bmp -> savePausedVideoState(card.id, pos, bmp) },
                                                useFixedHeight = true,
                                                modifier = Modifier
                                                    .widthIn(max = 580.dp)
                                                    .fillMaxWidth()
                                            )
                                        }
                                    }
                                } else {
                                    TodayShelfCardItem(
                                        card = card,
                                        onOpenApp = onOpenApp,
                                        onOpenTodayStory = onOpenTodayStory,
                                        onOpenAppList = { activeAppListModal = it },
                                        isVideoActive = isActiveVid,
                                        savedPositionMs = videoPositionsMs[card.id] ?: 0L,
                                        pausedFrame = videoPausedFrames[card.id],
                                        onSaveVideoState = { pos, bmp -> savePausedVideoState(card.id, pos, bmp) },
                                        modifier = Modifier.padding(horizontal = shelfHPad)
                                    )
                                }
                                Spacer(Modifier.height(20.dp))
                            }
                        }
                    }

                    if (visibleShelves.isNotEmpty() && uiState.isLoadingMoreAppleToday && isTabActive) {
                        item(key = "today_footer_loading_more", contentType = "today_footer") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 12.dp, bottom = 20.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 1.75.dp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                                )
                                Text(
                                    text = stringResource(R.string.today_loading_more),
                                    fontSize = 13.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                                    maxLines = 1
                                )
                            }
                        }
                    } else if (visibleShelves.isNotEmpty() && !uiState.isLoadingAppleToday && !uiState.isLoadingMoreAppleToday) {
                        item(key = "today_footer_end", contentType = "today_footer") {
                            Text(
                                text = stringResource(R.string.today_end_of_feed),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 14.dp, bottom = 22.dp),
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                                textAlign = TextAlign.Center
                            )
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
        activeAppListModal?.let { payload ->
            TodayChartAppsModal(
                payload = payload,
                onOpenApp = { app ->
                    activeAppListModal = null
                    onOpenApp(app)
                },
                onDismiss = { activeAppListModal = null }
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
    onOpenGitHubApps: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            com.ios27.appstore.data.repos.GitHubReleasesRepository.init(context)
        }
    }
    val updatesCount by remember {
        UpdatesRepository.availableUpdates
            .map { it.size }
            .distinctUntilChanged()
    }.collectAsState(initial = UpdatesRepository.availableUpdates.value.size)
    val settingsState by com.ios27.appstore.data.settings.SettingsRepository.settings.collectAsState()
    val trackedGitHubApps by com.ios27.appstore.data.repos.GitHubReleasesRepository.trackedApps.collectAsState()
    val showGitHubQuickButton = settingsState.showGitHubQuickButton && trackedGitHubApps.isNotEmpty()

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

        if (!layout.useSideFloatingNavBar) {
            val routing = com.ios27.appstore.ui.components.computeTopBarDropletRouting(
                updatesCount = updatesCount,
                mergeUpdatesWithInstalled = settingsState.mergeUpdatesWithInstalled,
                moveInstalledAppsToSettings = settingsState.moveInstalledAppsToSettings
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
            if (routing.showUpdatesDroplet) {
                val badgeText = if (routing.updatesBadgeCount > 99) "99+" else routing.updatesBadgeCount.toString()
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
            if (showGitHubQuickButton) {
                IosLiquidGlassCircleButton(
                    icon = ImageVector.vectorResource(R.drawable.ic_github_mark),
                    contentDescription = stringResource(R.string.github_apps_sheet_title),
                    onClick = onOpenGitHubApps,
                    backdrop = null,
                    isActive = isGlassActive,
                    size = 36.dp,
                    iconSize = 18.dp,
                    surfaceColor = pillTint
                )
            }
            if (routing.showInstalledDroplet) {
                Box {
                    IosLiquidGlassCircleButton(
                        icon = Icons.Rounded.Apps,
                        contentDescription = stringResource(
                            if (settingsState.mergeUpdatesWithInstalled) R.string.settings_installed_and_updates
                            else R.string.settings_installed
                        ),
                        onClick = onOpenInstalledApps,
                        backdrop = null,
                        isActive = isGlassActive,
                        size = 36.dp,
                        iconSize = 18.dp,
                        surfaceColor = pillTint
                    )
                    if (routing.installedBadgeCount > 0) {
                        val badgeText = if (routing.installedBadgeCount > 99) "99+" else routing.installedBadgeCount.toString()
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
            }
            if (showAccountButton) {
                TabletAccountAvatarButton(
                    updatesCount = routing.accountBadgeCount,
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
    onOpenGitHubApps: () -> Unit = {},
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
                    onOpenGitHubApps = onOpenGitHubApps,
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
    onOpenGitHubApps: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    if (LocalAppWindowLayout.current.useSideFloatingNavBar) return
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            com.ios27.appstore.data.repos.GitHubReleasesRepository.init(context)
        }
    }
    val updatesCount by remember {
        UpdatesRepository.availableUpdates
            .map { it.size }
            .distinctUntilChanged()
    }.collectAsState(initial = UpdatesRepository.availableUpdates.value.size)
    val settingsState by com.ios27.appstore.data.settings.SettingsRepository.settings.collectAsState()
    val trackedGitHubApps by com.ios27.appstore.data.repos.GitHubReleasesRepository.trackedApps.collectAsState()
    val showGitHubQuickButton = settingsState.showGitHubQuickButton && trackedGitHubApps.isNotEmpty()

    LiquidDropletCluster(
        updatesCount = updatesCount,
        canvasBackground = canvasBackground,
        backdrop = backdrop,
        isGlassActive = isGlassActive,
        onOpenAvailableUpdates = onOpenAvailableUpdates,
        onOpenInstalledApps = onOpenInstalledApps,
        onOpenAccount = onOpenAccount,
        showGitHubQuickButton = showGitHubQuickButton,
        onOpenGitHubApps = onOpenGitHubApps,
        mergeUpdatesWithInstalled = settingsState.mergeUpdatesWithInstalled,
        moveInstalledAppsToSettings = settingsState.moveInstalledAppsToSettings,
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
    useFixedAspectRatio: Boolean = true,
    isVideoActive: Boolean = false,
    onCardBodyClick: (() -> Unit)? = null,
    savedPositionMs: Long = 0L,
    pausedFrame: ImageBitmap? = null,
    onSaveVideoState: (Long, ImageBitmap?) -> Unit = { _, _ -> }
) {
    val colors = LocalAppColors.current
    val hasTopBadge = card.statusLabel.isNotBlank() &&
        !card.statusLabel.equals(card.eyebrow, ignoreCase = true)
    val artworkAccent = remember(card.artworkBgColorArgb) {
        card.artworkBgColorArgb?.let { applyTodayAppleHslGuard(Color(it.toInt())) }
    }
    val targetBaseColor = artworkAccent ?: rememberTodayEditorialColor(
        primaryUrl = card.artworkUrl,
        secondaryUrl = card.app.iconUrl,
        fallback = Color(0xFF1E568E)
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
                .appContextClickable(app = card.app) {
                    if (onCardBodyClick != null) onCardBodyClick() else onOpenApp(card.app)
                }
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

        Box(modifier = artworkBoxModifier.then(Modifier.clipToBounds())) {
            val artContext = LocalContext.current
            val artRequest = remember(card.artworkUrl) {
                ImageRequest.Builder(artContext)
                    .data(card.artworkUrl)
                    .size(900, 960)
                    .scale(Scale.FILL)
                    .crossfade(240)
                    .precision(Precision.INEXACT)
                    .build()
            }
            val artPainter = rememberAsyncImagePainter(model = artRequest)
            val isArtLoading = artPainter.state is AsyncImagePainter.State.Loading

            Image(
                painter = artPainter,
                contentDescription = card.headline,
                contentScale = ContentScale.Crop,
                alignment = Alignment.Center,
                modifier = Modifier.fillMaxSize()
            )

            if (isArtLoading && pausedFrame == null) {
                TodayColorMatchedShimmerOverlay(
                    baseColor = cardBaseColor,
                    modifier = Modifier.fillMaxSize()
                )
            }

            if (pausedFrame != null) {
                Image(
                    bitmap = pausedFrame,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.Center,
                    modifier = Modifier.fillMaxSize()
                )
            }

            if (!card.videoUrl.isNullOrBlank()) {
                TodayCardVideoOverlay(
                    videoUrl = card.videoUrl,
                    isActive = isVideoActive,
                    savedPositionMs = savedPositionMs,
                    onSaveVideoState = onSaveVideoState,
                    modifier = Modifier.fillMaxSize()
                )
            }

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
                subtitle = card.subtitle,
                isDayPick = card.isDayPick
            )

            Spacer(Modifier.height(14.dp))

            TodayCardAppFooterStrip(
                app = card.app,
                subtitleOverride = categoryText,
                modifier = Modifier.clickable { onOpenApp(card.app) }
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
    val targetBaseColor = artworkAccent ?: rememberTodayEditorialColor(
        primaryUrl = story.artworkUrl,
        secondaryUrl = null,
        fallback = Color(0xFF1E4C7A)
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
    modifier: Modifier = Modifier,
    isDayPick: Boolean = false
) {
    val cleanEyebrow = remember(eyebrow) { StoreTextSanitizer.sanitizeSingleLine(eyebrow) }
    val cleanHeadline = remember(headline, isDayPick) {
        if (isDayPick) headline.trim() else StoreTextSanitizer.sanitizeSingleLine(headline)
    }
    val cleanSubtitle = remember(subtitle) { StoreTextSanitizer.sanitizeSingleLine(subtitle) }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
    ) {
        val contentDirStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Content)
        if (!isDayPick && cleanEyebrow.isNotBlank()) {
            Text(
                text = localizeTodayEditorialLabel(cleanEyebrow.uppercase(Locale.US)),
                color = Color.White.copy(alpha = 0.78f),
                fontSize = 12.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.4.sp,
                style = contentDirStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(6.dp))
        }
        if (isDayPick) {
            Text(
                text = cleanHeadline,
                color = Color.White,
                fontSize = 34.sp,
                lineHeight = 40.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = (-0.6).sp,
                style = contentDirStyle,
                softWrap = true,
                maxLines = 3,
                overflow = TextOverflow.Clip,
                modifier = Modifier.fillMaxWidth()
            )
        } else {
            Text(
                text = cleanHeadline,
                color = Color.White,
                fontSize = 24.sp,
                lineHeight = 29.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.3).sp,
                style = contentDirStyle,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (cleanSubtitle.isNotBlank()) {
            Spacer(Modifier.height(if (isDayPick) 6.dp else 4.dp))
            Text(
                text = cleanSubtitle,
                color = Color.White.copy(alpha = 0.86f),
                fontSize = 13.5.sp,
                lineHeight = 17.sp,
                fontWeight = FontWeight.Normal,
                style = contentDirStyle,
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
        val footerDirStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Content)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = cleanName,
                color = Color.White,
                fontSize = 15.sp,
                lineHeight = 19.sp,
                fontWeight = FontWeight.SemiBold,
                style = footerDirStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = appSubtitle,
                color = Color.White.copy(alpha = 0.78f),
                fontSize = 12.5.sp,
                lineHeight = 16.sp,
                style = footerDirStyle,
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

@Composable
internal fun TodayColorMatchedShimmerOverlay(
    baseColor: Color,
    modifier: Modifier = Modifier
) {
    val highlightColor = remember(baseColor) {
        Color(ColorUtils.blendARGB(baseColor.toArgb(), android.graphics.Color.WHITE, 0.22f))
    }
    val transition = rememberInfiniteTransition(label = "todayColorShimmer")
    val phase by transition.animateFloat(
        initialValue = -1f,
        targetValue = 2f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1250, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "todayColorShimmerPhase"
    )
    Box(
        modifier = modifier.drawBehind {
            val w = size.width.coerceAtLeast(1f)
            val h = size.height.coerceAtLeast(1f)
            val startX = phase * w
            drawRect(
                brush = Brush.linearGradient(
                    colors = listOf(baseColor, highlightColor, baseColor),
                    start = Offset(startX - w * 0.5f, 0f),
                    end = Offset(startX + w * 0.5f, h)
                )
            )
        }
    )
}

@Composable
private fun TodayStoriesRetryCard(
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalAppColors.current
    val shape = RoundedCornerShape(20.dp)
    val surfaceColor = if (colors.isDark) Color(0xFF1C1C1E) else Color(0xFFF2F2F7)
    val borderColor = if (colors.isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.06f)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(surfaceColor)
            .border(0.75.dp, borderColor, shape)
            .padding(horizontal = 24.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = stringResource(R.string.today_stories_unavailable_title),
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.today_stories_unavailable_subtitle),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 14.sp
        )
        Spacer(Modifier.height(16.dp))
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(Color(0xFF0A84FF))
                .clickable(onClick = onRetry)
                .padding(horizontal = 22.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.today_stories_retry),
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

private data class TodayAppListModalPayload(
    val heading: String,
    val title: String,
    val apps: ImmutableList<AppInfo>
)

/**
 * Scroll-safe, aspect-accurate full-bleed center-crop (`RESIZE_MODE_ZOOM`) [FrameLayout] +
 * [TextureView] container matching [GamesMediaPlayer] / [ArcadeMediaPlayer]. Because the child
 * [TextureView] is measured and centered at the video's exact native aspect ratio inside a
 * `clipChildren = true` container, the video buffer renders with an identity transform (100%
 * full-bleed center-crop, zero pillarboxing, zero `Matrix.setTransform` artifacts on tablet).
 */
private class TodayAspectRatioVideoFrame(context: Context) : FrameLayout(context) {
    private var videoAspectRatio: Float = 0f

    init {
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        clipChildren = true
        clipToPadding = true
    }

    fun setAspectRatio(ratio: Float) {
        if (ratio > 0f && abs(videoAspectRatio - ratio) > 0.001f) {
            videoAspectRatio = ratio
            requestLayout()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val parentW = MeasureSpec.getSize(widthMeasureSpec)
        val parentH = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(parentW, parentH)
        if (childCount == 0) return

        var childW = parentW
        var childH = parentH
        if (videoAspectRatio > 0f && parentW > 0 && parentH > 0) {
            val viewRatio = parentW.toFloat() / parentH.toFloat()
            val deformation = (videoAspectRatio / viewRatio) - 1f
            if (abs(deformation) > 0.01f) {
                // Always full-bleed center-crop (RESIZE_MODE_ZOOM)
                if (deformation > 0f) {
                    childW = (parentH * videoAspectRatio).toInt().coerceAtLeast(1)
                } else {
                    childH = (parentW / videoAspectRatio).toInt().coerceAtLeast(1)
                }
            }
        }

        val childWSpec = MeasureSpec.makeMeasureSpec(childW, MeasureSpec.EXACTLY)
        val childHSpec = MeasureSpec.makeMeasureSpec(childH, MeasureSpec.EXACTLY)
        for (i in 0 until childCount) {
            getChildAt(i).measure(childWSpec, childHSpec)
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val parentW = right - left
        val parentH = bottom - top
        for (i in 0 until childCount) {
            val child: View = getChildAt(i)
            val cw = child.measuredWidth
            val ch = child.measuredHeight
            val cl = (parentW - cw) / 2
            val ct = (parentH - ch) / 2
            child.layout(cl, ct, cl + cw, ct + ch)
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
internal fun TodayCardVideoOverlay(
    videoUrl: String,
    isActive: Boolean,
    modifier: Modifier = Modifier,
    savedPositionMs: Long = 0L,
    onSaveVideoState: (Long, ImageBitmap?) -> Unit = { _, _ -> }
) {
    if (!isActive || videoUrl.isBlank()) return
    val context = LocalContext.current
    val appCtx = remember(context) { context.applicationContext }
    val currentSaveState by rememberUpdatedState(onSaveVideoState)
    var hasFirstFrame by remember(videoUrl) { mutableStateOf(false) }
    var isHdLocked by remember(videoUrl) { mutableStateOf(false) }
    var hdSafetyElapsed by remember(videoUrl) { mutableStateOf(false) }
    val readyToReveal = hasFirstFrame && (isHdLocked || hdSafetyElapsed)
    val animatedAlpha by animateFloatAsState(
        targetValue = if (readyToReveal && isActive) 1f else 0f,
        animationSpec = tween(durationMillis = 180),
        label = "todayVideoRevealAlpha"
    )
    val aspectFrameRef = remember(videoUrl) { arrayOfNulls<TodayAspectRatioVideoFrame>(1) }
    val textureViewRef = remember(videoUrl) { arrayOfNulls<TextureView>(1) }
    val latestAspectRatioRef = remember(videoUrl) { floatArrayOf(0f) }

    LaunchedEffect(videoUrl, hasFirstFrame, isHdLocked) {
        if (hasFirstFrame && !isHdLocked) {
            delay(700L)
            hdSafetyElapsed = true
        }
    }

    val resumeTargetMs = remember(videoUrl) { savedPositionMs }
    var didApplyReadyResume by remember(videoUrl) { mutableStateOf(false) }

    val exoPlayer = remember(videoUrl) {
        val bandwidthMeter = DefaultBandwidthMeter.Builder(appCtx)
            .setInitialBitrateEstimate(5_000_000L)
            .build()
        val trackSelector = DefaultTrackSelector(appCtx).apply {
            setParameters(
                buildUponParameters()
                    .setMaxVideoSize(1280, 720)
                    .setExceedRendererCapabilitiesIfNecessary(false)
            )
        }
        ExoPlayer.Builder(appCtx)
            .setBandwidthMeter(bandwidthMeter)
            .setTrackSelector(trackSelector)
            .setDetachSurfaceTimeoutMs(500L)
            .setReleaseTimeoutMs(500L)
            .build()
            .apply {
                volume = 0f
                repeatMode = Player.REPEAT_MODE_ONE
                playWhenReady = true
                val mediaItem = MediaItem.fromUri(videoUrl)
                if (resumeTargetMs > 0L) {
                    setMediaItem(mediaItem, resumeTargetMs)
                    seekTo(resumeTargetMs)
                } else {
                    setMediaItem(mediaItem)
                }
                prepare()
            }
    }

    LaunchedEffect(isActive, exoPlayer) {
        while (isActive) {
            delay(1_000L)
            val pos = runCatching { exoPlayer.currentPosition }.getOrDefault(0L)
            if (pos > 0L) {
                currentSaveState(pos, null)
            }
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY && !didApplyReadyResume && resumeTargetMs > 500L) {
                    didApplyReadyResume = true
                    val curPos = runCatching { exoPlayer.currentPosition }.getOrDefault(0L)
                    if (curPos < 250L) {
                        exoPlayer.seekTo(resumeTargetMs)
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                hasFirstFrame = false
                isHdLocked = false
                exoPlayer.playWhenReady = false
            }

            override fun onRenderedFirstFrame() {
                hasFirstFrame = true
                val vs = exoPlayer.videoSize
                if (vs.width > 0 && vs.height > 0) {
                    if (vs.height >= 480 || vs.width >= 720) {
                        isHdLocked = true
                    }
                    val ratio = (vs.width.toFloat() * vs.pixelWidthHeightRatio) / vs.height.toFloat()
                    if (ratio > 0f) {
                        latestAspectRatioRef[0] = ratio
                        aspectFrameRef[0]?.setAspectRatio(ratio)
                    }
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    if (videoSize.height >= 480 || videoSize.width >= 720) {
                        isHdLocked = true
                    }
                    val ratio = (videoSize.width.toFloat() * videoSize.pixelWidthHeightRatio) /
                        videoSize.height.toFloat()
                    if (ratio > 0f) {
                        latestAspectRatioRef[0] = ratio
                        aspectFrameRef[0]?.setAspectRatio(ratio)
                    }
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            val tv = textureViewRef[0]
            val pos = runCatching { exoPlayer.currentPosition }.getOrDefault(0L)
            // Save position only (null bitmap) so the crisp full-bleed card poster stays intact
            // without flashing a distorted/untransformed TextureView snapshot behind the title.
            currentSaveState(pos, null)
            hasFirstFrame = false
            isHdLocked = false
            hdSafetyElapsed = false
            exoPlayer.playWhenReady = false
            exoPlayer.removeListener(listener)
            tv?.let { exoPlayer.clearVideoTextureView(it) }
            textureViewRef[0] = null
            aspectFrameRef[0] = null
            exoPlayer.release()
        }
    }

    AndroidView(
        factory = { ctx ->
            val aspectFrame = TodayAspectRatioVideoFrame(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
            val tv = TextureView(ctx).apply {
                isOpaque = false
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    Gravity.CENTER
                )
            }
            aspectFrame.addView(tv)
            aspectFrameRef[0] = aspectFrame
            textureViewRef[0] = tv
            val knownRatio = latestAspectRatioRef[0]
            if (knownRatio > 0f) {
                aspectFrame.setAspectRatio(knownRatio)
            } else {
                val vs = exoPlayer.videoSize
                if (vs.width > 0 && vs.height > 0) {
                    val ratio = (vs.width.toFloat() * vs.pixelWidthHeightRatio) / vs.height.toFloat()
                    if (ratio > 0f) {
                        latestAspectRatioRef[0] = ratio
                        aspectFrame.setAspectRatio(ratio)
                    }
                }
            }
            exoPlayer.setVideoTextureView(tv)
            aspectFrame
        },
        update = { frame ->
            aspectFrameRef[0] = frame
            val knownRatio = latestAspectRatioRef[0]
            if (knownRatio > 0f) {
                frame.setAspectRatio(knownRatio)
            } else {
                val vs = exoPlayer.videoSize
                if (vs.width > 0 && vs.height > 0) {
                    val ratio = (vs.width.toFloat() * vs.pixelWidthHeightRatio) / vs.height.toFloat()
                    if (ratio > 0f) {
                        latestAspectRatioRef[0] = ratio
                        frame.setAspectRatio(ratio)
                    }
                }
            }
        },
        modifier = modifier
            .clipToBounds()
            .alpha(animatedAlpha)
    )
}

@Composable
private fun TodayShelfCardItem(
    card: TodayShelfCardUiModel,
    onOpenApp: (AppInfo) -> Unit,
    onOpenTodayStory: (TodayShelfCardUiModel) -> Unit,
    onOpenAppList: (TodayAppListModalPayload) -> Unit,
    isVideoActive: Boolean,
    savedPositionMs: Long = 0L,
    pausedFrame: ImageBitmap? = null,
    onSaveVideoState: (Long, ImageBitmap?) -> Unit = { _, _ -> },
    useFixedHeight: Boolean = false,
    modifier: Modifier = Modifier
) {
    val fixedCardHeight = 430.dp
    when (card) {
        is TodaySingleCardUiModel -> {
            val tallCard = remember(card) {
                TodayTallCardModel(
                    id = card.id,
                    app = card.app,
                    statusLabel = card.eventStatusBadge,
                    eyebrow = card.heading,
                    headline = card.title,
                    subtitle = card.subtitle,
                    artworkUrl = card.artworkUrl,
                    artworkBgColorArgb = card.artworkBgColorArgb,
                    isAppleEditorial = true,
                    videoUrl = card.videoUrl,
                    isDayPick = card.isDayPick
                )
            }
            TodayTallEditorialCard(
                card = tallCard,
                onOpenApp = onOpenApp,
                onCardBodyClick = { onOpenTodayStory(card) },
                useFixedAspectRatio = !useFixedHeight,
                isVideoActive = isVideoActive,
                savedPositionMs = savedPositionMs,
                pausedFrame = pausedFrame,
                onSaveVideoState = onSaveVideoState,
                modifier = if (useFixedHeight) modifier.height(fixedCardHeight) else modifier
            )
        }
        is TodayMultiAppListCardUiModel -> TodayMultiAppListCard(
            card = card,
            onOpenApp = onOpenApp,
            onOpenStory = { onOpenTodayStory(card) },
            modifier = if (useFixedHeight) modifier.height(fixedCardHeight) else modifier
        )
        is TodayIconRiverChartCardUiModel -> TodayIconRiverChartCard(
            card = card,
            onClick = { onOpenTodayStory(card) },
            modifier = if (useFixedHeight) modifier.height(fixedCardHeight) else modifier
        )
        is TodayEditorialMultiAppHeroCardUiModel -> TodayEditorialMultiAppHeroCard(
            card = card,
            isVideoActive = isVideoActive,
            savedPositionMs = savedPositionMs,
            pausedFrame = pausedFrame,
            onSaveVideoState = onSaveVideoState,
            onClick = { onOpenTodayStory(card) },
            useFixedAspectRatio = !useFixedHeight,
            modifier = if (useFixedHeight) modifier.height(fixedCardHeight) else modifier
        )
        is TodayStreamingPosterRiverCardUiModel -> TodayStreamingPosterRiverCard(
            card = card,
            onOpenApp = onOpenApp,
            onOpenStory = { onOpenTodayStory(card) },
            modifier = if (useFixedHeight) modifier.height(fixedCardHeight) else modifier
        )
    }
}

@Composable
private fun TodayMultiAppListCard(
    card: TodayMultiAppListCardUiModel,
    onOpenApp: (AppInfo) -> Unit,
    onOpenStory: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val colors = LocalAppColors.current
    val cardShape = RoundedCornerShape(20.dp)
    val surfaceColor = if (colors.isDark) Color(0xFF1C1C1E) else Color(0xFFF2F2F7)
    val borderColor = if (colors.isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.06f)
    val dividerColor = if (colors.isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.08f)
    val displayApps = card.apps
    val scrollState = rememberScrollState()
    val isScrollable = displayApps.size > 4
    var scrolledInnerInGesture by remember { mutableStateOf(false) }
    val innerNestedScroll = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (abs(consumed.y) > 0.5f) {
                    scrolledInnerInGesture = true
                }
                return if (scrolledInnerInGesture && abs(available.y) > 0f) {
                    Offset(0f, available.y)
                } else {
                    Offset.Zero
                }
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                val blockFling = scrolledInnerInGesture
                scrolledInnerInGesture = false
                return if (blockFling) Velocity(0f, available.y) else Velocity.Zero
            }
        }
    }
    val contentDirStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Content)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = if (colors.isDark) 10.dp else 14.dp,
                shape = cardShape,
                clip = false,
                ambientColor = Color.Black.copy(alpha = if (colors.isDark) 0.45f else 0.16f),
                spotColor = Color.Black.copy(alpha = if (colors.isDark) 0.45f else 0.16f)
            )
            .clip(cardShape)
            .background(surfaceColor)
            .border(0.75.dp, borderColor, cardShape)
            .padding(horizontal = 18.dp, vertical = 18.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenStory)
        ) {
            if (card.heading.isNotBlank()) {
                Text(
                    text = localizeTodayEditorialLabel(card.heading).uppercase(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.6.sp,
                    style = contentDirStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
            }
            Text(
                text = card.title,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 23.sp,
                lineHeight = 27.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.4).sp,
                style = contentDirStyle,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(14.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (isScrollable) {
                        Modifier
                            .height(318.dp)
                            .pointerInput(Unit) {
                                awaitPointerEventScope {
                                    while (true) {
                                        val event = awaitPointerEvent(PointerEventPass.Initial)
                                        if (event.type == PointerEventType.Press) {
                                            scrolledInnerInGesture = false
                                        }
                                    }
                                }
                            }
                            .nestedScroll(innerNestedScroll)
                    } else {
                        Modifier
                    }
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (isScrollable) Modifier.verticalScroll(scrollState) else Modifier)
            ) {
                displayApps.forEachIndexed { index, app ->
                    val hasPendingUpdate = rememberAppHasPendingUpdate(app)
                    val originWarning = rememberAppOriginWarning(app.packageName, hasPendingUpdate)
                    val subtitle = localizedTodayAppSubtitle(app)
                    val displayName = remember(app.name) { cleanDisplayName(app.name) }
                    val iconUrl = remember(app.iconUrl) {
                        upgradePlayImageUrl(app.iconUrl.orEmpty(), 192).ifBlank { rawPlayImageUrl(app.iconUrl.orEmpty()) }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .appContextClickable(
                                app = app,
                                onClick = { onOpenApp(app) }
                            )
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val listIconShape = RoundedCornerShape(12.dp)
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(listIconShape)
                                .background(if (colors.isDark) Color(0xFF2C2C2E) else Color(0xFFE5E5EA))
                                .then(
                                    if (iconUrl.isNotBlank()) {
                                        Modifier.iosLiquidGlassIconRim(
                                            shape = listIconShape,
                                            isDarkTheme = colors.isDark,
                                            strokeWidth = 0.85.dp
                                        )
                                    } else {
                                        Modifier
                                    }
                                )
                        ) {
                            CrossfadeAsyncImage(
                                url = iconUrl,
                                contentDescription = displayName,
                                targetWidth = 48.dp,
                                targetHeight = 48.dp,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = displayName,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 15.sp,
                                lineHeight = 19.sp,
                                fontWeight = FontWeight.SemiBold,
                                style = contentDirStyle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (subtitle.isNotBlank()) {
                                Text(
                                    text = subtitle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 12.sp,
                                    lineHeight = 16.sp,
                                    style = contentDirStyle,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            AppOriginWarningText(
                                warning = originWarning,
                                fontSize = 11.sp,
                                lineHeight = 14.sp,
                                maxLines = 2
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        GetButton(
                            app = app,
                            compact = true
                        )
                    }
                    if (index < displayApps.lastIndex) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 60.dp)
                                .height(0.5.dp)
                                .background(dividerColor)
                        )
                    }
                }
            }

            if (isScrollable && scrollState.canScrollForward) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, surfaceColor)
                            )
                        )
                )
            }
        }
    }
}

@Composable
private fun TodayIconRiverChartCard(
    card: TodayIconRiverChartCardUiModel,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalAppColors.current
    val cardShape = RoundedCornerShape(20.dp)
    val baseColor = remember(card.artworkBgColorArgb) {
        val raw = card.artworkBgColorArgb?.let { Color(it.toInt()) }
            ?: Color(0xFF141824)
        applyTodayAppleHslGuard(raw)
    }
    val darkerEdge = remember(baseColor) {
        Color(ColorUtils.blendARGB(baseColor.toArgb(), android.graphics.Color.BLACK, 0.36f))
    }
    val borderColor = if (colors.isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.10f)

    val row1Apps = remember(card.apps) {
        val list = card.apps.filterIndexed { i, _ -> i % 2 == 0 }
        if (list.size >= 4) list else card.apps.take(6)
    }
    val row2Apps = remember(card.apps) {
        val list = card.apps.filterIndexed { i, _ -> i % 2 == 1 }
        if (list.size >= 4) list else card.apps.reversed().take(6)
    }

    val iconSizeDp = 72.dp
    val iconSpacingDp = 12.dp
    val density = LocalDensity.current
    val stepPx = with(density) { (iconSizeDp + iconSpacingDp).toPx() }
    val row1LoopPx = (row1Apps.size.coerceAtLeast(1) * stepPx).coerceAtLeast(1f)
    val row2LoopPx = (row2Apps.size.coerceAtLeast(1) * stepPx).coerceAtLeast(1f)

    val isTabActive = com.ios27.appstore.ui.components.LocalTabActive.current &&
        LocalLiquidGlassConfig.current.allowContinuousMarqueeAnimations
    val staticZeroState = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val driftProgressState: androidx.compose.runtime.State<Float> = if (isTabActive) {
        val infiniteTransition = rememberInfiniteTransition(label = "todayIconRiver")
        infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 28000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "todayIconRiverDrift"
        )
    } else {
        staticZeroState
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(348.dp)
            .todayPressScale(0.975f)
            .shadow(
                elevation = if (colors.isDark) 12.dp else 16.dp,
                shape = cardShape,
                clip = false,
                ambientColor = Color.Black.copy(alpha = if (colors.isDark) 0.50f else 0.18f),
                spotColor = Color.Black.copy(alpha = if (colors.isDark) 0.50f else 0.18f)
            )
            .clip(cardShape)
            .background(
                Brush.verticalGradient(
                    colors = listOf(baseColor, darkerEdge)
                )
            )
            .border(0.75.dp, borderColor, cardShape)
            .clickable(onClick = onClick)
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(iconSpacingDp),
                        modifier = Modifier
                            .wrapContentWidth(align = Alignment.Start, unbounded = true)
                            .graphicsLayer {
                                translationX = -(driftProgressState.value * row1LoopPx)
                            }
                    ) {
                        repeat(2) {
                            row1Apps.forEach { app ->
                                TodayRiverAppIcon(app = app, size = iconSizeDp)
                            }
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(iconSpacingDp),
                        modifier = Modifier
                            .wrapContentWidth(align = Alignment.Start, unbounded = true)
                            .graphicsLayer {
                                translationX = -row2LoopPx + (driftProgressState.value * row2LoopPx)
                            }
                    ) {
                        repeat(2) {
                            row2Apps.forEach { app ->
                                TodayRiverAppIcon(app = app, size = iconSizeDp)
                            }
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(28.dp)
                        .align(Alignment.CenterStart)
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(baseColor, Color.Transparent)
                            )
                        )
                )
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(28.dp)
                        .align(Alignment.CenterEnd)
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(Color.Transparent, baseColor)
                            )
                        )
                )
            }
        }

        val riverContentDirStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Content)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp)
        ) {
            if (card.heading.isNotBlank()) {
                Text(
                    text = localizeTodayEditorialLabel(card.heading).uppercase(),
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.7.sp,
                    style = riverContentDirStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
            }
            Text(
                text = card.title,
                color = Color.White,
                fontSize = 24.sp,
                lineHeight = 28.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.4).sp,
                style = riverContentDirStyle,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (card.subtitle.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = card.subtitle,
                    color = Color.White.copy(alpha = 0.78f),
                    fontSize = 13.sp,
                    lineHeight = 17.sp,
                    style = riverContentDirStyle,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun TodayRiverAppIcon(
    app: AppInfo,
    size: Dp
) {
    val iconShape = RoundedCornerShape(16.dp)
    val displayName = remember(app.name) { cleanDisplayName(app.name) }
    val iconUrl = remember(app.iconUrl) {
        upgradePlayImageUrl(app.iconUrl.orEmpty(), 192).ifBlank { rawPlayImageUrl(app.iconUrl.orEmpty()) }
    }
    Box(
        modifier = Modifier
            .size(size)
            .shadow(4.dp, iconShape, clip = false)
            .clip(iconShape)
            .background(Color.White.copy(alpha = 0.12f))
            .then(
                if (iconUrl.isNotBlank()) {
                    Modifier.iosLiquidGlassIconRim(
                        shape = iconShape,
                        isDarkTheme = true,
                        strokeWidth = 0.85.dp
                    )
                } else {
                    Modifier
                }
            )
    ) {
        CrossfadeAsyncImage(
            url = iconUrl,
            contentDescription = displayName,
            targetWidth = size,
            targetHeight = size,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop
        )
    }
}

@Composable
private fun TodayEditorialMultiAppHeroCard(
    card: TodayEditorialMultiAppHeroCardUiModel,
    isVideoActive: Boolean,
    savedPositionMs: Long = 0L,
    pausedFrame: ImageBitmap? = null,
    onSaveVideoState: (Long, ImageBitmap?) -> Unit = { _, _ -> },
    onClick: () -> Unit,
    useFixedAspectRatio: Boolean = true,
    modifier: Modifier = Modifier
) {
    val colors = LocalAppColors.current
    val artworkAccent = remember(card.artworkBgColorArgb) {
        card.artworkBgColorArgb?.let { applyTodayAppleHslGuard(Color(it.toInt())) }
    }
    val targetBaseColor = artworkAccent ?: rememberTodayEditorialColor(
        primaryUrl = card.artworkUrl,
        secondaryUrl = card.apps.firstOrNull()?.iconUrl,
        fallback = Color(0xFF1A2236)
    )
    val cardBaseColor by animateColorAsState(
        targetValue = targetBaseColor,
        animationSpec = tween(durationMillis = 240),
        label = "todayMultiHeroBaseColor"
    )
    val artworkFeatherBrush = remember(cardBaseColor) {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.00f to Color.Transparent,
                0.40f to Color.Transparent,
                0.68f to cardBaseColor.copy(alpha = 0.64f),
                0.88f to cardBaseColor.copy(alpha = 0.96f),
                1.00f to cardBaseColor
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
                .background(cardBaseColor)
                .clickable(onClick = onClick)
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .fillMaxHeight(0.76f)
                    .clipToBounds()
            ) {
                val heroArtContext = LocalContext.current
                val heroArtRequest = remember(card.artworkUrl) {
                    ImageRequest.Builder(heroArtContext)
                        .data(card.artworkUrl)
                        .size(900, 960)
                        .scale(Scale.FILL)
                        .crossfade(240)
                        .precision(Precision.INEXACT)
                        .build()
                }
                val heroArtPainter = rememberAsyncImagePainter(model = heroArtRequest)
                Image(
                    painter = heroArtPainter,
                    contentDescription = card.title,
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.Center,
                    modifier = Modifier.fillMaxSize()
                )
                if (heroArtPainter.state is AsyncImagePainter.State.Loading && pausedFrame == null) {
                    TodayColorMatchedShimmerOverlay(
                        baseColor = cardBaseColor,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                if (pausedFrame != null) {
                    Image(
                        bitmap = pausedFrame,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        alignment = Alignment.Center,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                if (!card.videoUrl.isNullOrBlank()) {
                    TodayCardVideoOverlay(
                        videoUrl = card.videoUrl,
                        isActive = isVideoActive,
                        savedPositionMs = savedPositionMs,
                        onSaveVideoState = onSaveVideoState,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(artworkFeatherBrush)
                )
            }

            Column(modifier = Modifier.fillMaxSize()) {
                Spacer(Modifier.weight(1f))

                TodayCardEditorialCopyBlock(
                    eyebrow = card.heading,
                    headline = card.title,
                    subtitle = card.subtitle
                )

                Spacer(Modifier.height(14.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.24f))
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    card.apps.take(6).forEach { app ->
                        TodayRiverAppIcon(app = app, size = 44.dp)
                    }
                    Spacer(Modifier.weight(1f))
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.80f),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun TodayStreamingPosterRiverCard(
    card: TodayStreamingPosterRiverCardUiModel,
    onOpenApp: (AppInfo) -> Unit,
    onOpenStory: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val colors = LocalAppColors.current
    val cardShape = RoundedCornerShape(20.dp)
    val baseColor = remember(card.artworkBgColorArgb) {
        val raw = card.artworkBgColorArgb?.let { Color(it.toInt()) } ?: Color(0xFF141824)
        applyTodayAppleHslGuard(raw)
    }
    val darkerEdge = remember(baseColor) {
        Color(ColorUtils.blendARGB(baseColor.toArgb(), android.graphics.Color.BLACK, 0.36f))
    }
    val borderColor = if (colors.isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.10f)

    val row1Posters = remember(card.posterArtworks) {
        val list = card.posterArtworks.filterIndexed { i, _ -> i % 2 == 0 }
        if (list.size >= 3) list else card.posterArtworks.take(6)
    }
    val row2Posters = remember(card.posterArtworks) {
        val list = card.posterArtworks.filterIndexed { i, _ -> i % 2 == 1 }
        if (list.size >= 3) list else card.posterArtworks.reversed().take(6)
    }

    val posterW = 92.dp
    val posterH = 112.dp
    val spacing = 10.dp
    val density = LocalDensity.current
    val stepPx = with(density) { (posterW + spacing).toPx() }
    val row1LoopPx = (row1Posters.size.coerceAtLeast(1) * stepPx).coerceAtLeast(1f)
    val row2LoopPx = (row2Posters.size.coerceAtLeast(1) * stepPx).coerceAtLeast(1f)

    val isTabActive = com.ios27.appstore.ui.components.LocalTabActive.current &&
        LocalLiquidGlassConfig.current.allowContinuousMarqueeAnimations
    val staticZeroState = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val driftProgressState: androidx.compose.runtime.State<Float> = if (isTabActive) {
        val infiniteTransition = rememberInfiniteTransition(label = "todayPosterRiver")
        infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 32000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "todayPosterRiverDrift"
        )
    } else {
        staticZeroState
    }
    val categoryText = localizedTodayAppSubtitle(card.app)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .todayPressScale(0.985f)
            .shadow(
                elevation = if (colors.isDark) 12.dp else 16.dp,
                shape = cardShape,
                clip = false,
                ambientColor = Color.Black.copy(alpha = if (colors.isDark) 0.50f else 0.18f),
                spotColor = Color.Black.copy(alpha = if (colors.isDark) 0.50f else 0.18f)
            )
            .clip(cardShape)
            .background(Brush.verticalGradient(colors = listOf(baseColor, darkerEdge)))
            .border(0.75.dp, borderColor, cardShape)
            .appContextClickable(app = card.app) { onOpenStory() }
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(252.dp)
                    .padding(top = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(spacing),
                        modifier = Modifier
                            .wrapContentWidth(align = Alignment.Start, unbounded = true)
                            .graphicsLayer { translationX = -(driftProgressState.value * row1LoopPx) }
                    ) {
                        repeat(2) {
                            row1Posters.forEach { url ->
                                Box(
                                    modifier = Modifier
                                        .size(width = posterW, height = posterH)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Color.White.copy(alpha = 0.10f))
                                ) {
                                    CrossfadeAsyncImage(
                                        url = url,
                                        contentDescription = card.title,
                                        contentScale = ContentScale.Crop,
                                        targetWidth = posterW,
                                        targetHeight = posterH,
                                        opaque = true,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(spacing),
                        modifier = Modifier
                            .wrapContentWidth(align = Alignment.Start, unbounded = true)
                            .graphicsLayer { translationX = -row2LoopPx + (driftProgressState.value * row2LoopPx) }
                    ) {
                        repeat(2) {
                            row2Posters.forEach { url ->
                                Box(
                                    modifier = Modifier
                                        .size(width = posterW, height = posterH)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Color.White.copy(alpha = 0.10f))
                                ) {
                                    CrossfadeAsyncImage(
                                        url = url,
                                        contentDescription = card.title,
                                        contentScale = ContentScale.Crop,
                                        targetWidth = posterW,
                                        targetHeight = posterH,
                                        opaque = true,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(24.dp)
                        .align(Alignment.CenterStart)
                        .background(Brush.horizontalGradient(listOf(baseColor, Color.Transparent)))
                )
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(24.dp)
                        .align(Alignment.CenterEnd)
                        .background(Brush.horizontalGradient(listOf(Color.Transparent, baseColor)))
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        TodayCardEditorialCopyBlock(
            eyebrow = card.heading,
            headline = card.title,
            subtitle = card.subtitle
        )
        Spacer(Modifier.height(14.dp))
        TodayCardAppFooterStrip(
            app = card.app,
            subtitleOverride = categoryText,
            modifier = Modifier.clickable { onOpenApp(card.app) }
        )
    }
}

@Composable
private fun TodayChartAppsModal(
    payload: TodayAppListModalPayload,
    onOpenApp: (AppInfo) -> Unit,
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)
    val colors = LocalAppColors.current
    val contentDirStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Content)
    val sheetBg = if (colors.isDark) Color(0xFF141416) else Color(0xFFF8F8FA)
    val borderColor = if (colors.isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f)
    val dividerColor = if (colors.isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.08f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(40f)
            .background(Color.Black.copy(alpha = 0.56f))
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.84f)
                .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                .background(sheetBg)
                .border(
                    width = 0.75.dp,
                    color = borderColor,
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
                )
                .clickable(enabled = false) {}
                .padding(top = 14.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    if (payload.heading.isNotBlank()) {
                        Text(
                            text = localizeTodayEditorialLabel(payload.heading).uppercase(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.6.sp,
                            maxLines = 1
                        )
                    }
                    Text(
                        text = payload.title,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 21.sp,
                        lineHeight = 25.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(12.dp))
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(if (colors.isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.08f))
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(dividerColor)
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 20.dp,
                    end = 20.dp,
                    top = 8.dp,
                    bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp
                )
            ) {
                itemsIndexed(
                    items = payload.apps,
                    key = { idx, app -> "chart-app-$idx-${app.packageName}" }
                ) { index, app ->
                    val hasPendingUpdate = rememberAppHasPendingUpdate(app)
                    val originWarning = rememberAppOriginWarning(app.packageName, hasPendingUpdate)
                    val subtitle = localizedTodayAppSubtitle(app)
                    val displayName = remember(app.name) { cleanDisplayName(app.name) }
                    val iconUrl = remember(app.iconUrl) {
                        upgradePlayImageUrl(app.iconUrl.orEmpty(), 192).ifBlank { rawPlayImageUrl(app.iconUrl.orEmpty()) }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .appContextClickable(
                                app = app,
                                onClick = { onOpenApp(app) }
                            )
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${index + 1}",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.width(24.dp)
                        )
                        val chartIconShape = RoundedCornerShape(12.dp)
                        Box(
                            modifier = Modifier
                                .size(50.dp)
                                .clip(chartIconShape)
                                .background(if (colors.isDark) Color(0xFF2C2C2E) else Color(0xFFE5E5EA))
                                .then(
                                    if (iconUrl.isNotBlank()) {
                                        Modifier.iosLiquidGlassIconRim(
                                            shape = chartIconShape,
                                            isDarkTheme = colors.isDark,
                                            strokeWidth = 0.85.dp
                                        )
                                    } else {
                                        Modifier
                                    }
                                )
                        ) {
                            CrossfadeAsyncImage(
                                url = iconUrl,
                                contentDescription = displayName,
                                targetWidth = 50.dp,
                                targetHeight = 50.dp,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = displayName,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 15.sp,
                                lineHeight = 19.sp,
                                fontWeight = FontWeight.SemiBold,
                                style = contentDirStyle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (subtitle.isNotBlank()) {
                                Text(
                                    text = subtitle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 12.sp,
                                    lineHeight = 16.sp,
                                    style = contentDirStyle,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            AppOriginWarningText(
                                warning = originWarning,
                                fontSize = 11.sp,
                                lineHeight = 14.sp,
                                maxLines = 2
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        GetButton(
                            app = app,
                            compact = true
                        )
                    }
                    if (index < payload.apps.lastIndex) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 86.dp)
                                .height(0.5.dp)
                                .background(dividerColor)
                        )
                    }
                }
            }
        }
    }
}
