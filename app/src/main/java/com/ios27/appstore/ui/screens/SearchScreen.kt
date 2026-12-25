package com.ios27.appstore.ui.screens

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.provider.Settings
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.StarHalf
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ios27.appstore.R
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.ImmutableList
import com.ios27.appstore.data.model.toImmutableList
import com.ios27.appstore.data.model.upgradePlayImageUrl
import com.ios27.appstore.data.network.NetworkMonitor
import com.ios27.appstore.data.repository.AppRepository
import com.ios27.appstore.data.settings.AppVisibilityManager
import com.ios27.appstore.data.settings.CategoryLocalizer
import com.ios27.appstore.data.settings.GlassSurfaceStyle
import com.ios27.appstore.data.settings.StoreCopyLocalizer
import com.ios27.appstore.ui.components.AppsSectionDivider
import com.ios27.appstore.ui.components.AppsSectionHeader
import com.ios27.appstore.ui.components.CrossfadeAsyncImage
import com.ios27.appstore.ui.components.AppOriginWarningText
import com.ios27.appstore.ui.components.GetButton
import com.ios27.appstore.ui.components.rememberAppHasPendingUpdate
import com.ios27.appstore.ui.components.rememberAppOriginWarning
import com.ios27.appstore.ui.components.IosCategoryAppRow
import com.ios27.appstore.ui.components.IosCategoryListScreen
import com.ios27.appstore.ui.components.IosProgressiveStatusBarBlur
import com.ios27.appstore.ui.components.rememberProgressiveBlurRevealState
import com.ios27.appstore.ui.components.IosShimmerBox
import com.ios27.appstore.ui.components.IosShimmerGroup
import com.ios27.appstore.ui.components.LiquidGlassMetaballGroup
import com.ios27.appstore.ui.components.LocalTabletChromeState
import com.ios27.appstore.ui.components.OfflineStateView
import com.ios27.appstore.ui.components.appContextClickable
import com.ios27.appstore.ui.components.iosCardShadow
import com.ios27.appstore.ui.components.iosLiquidGlassIconRim
import com.ios27.appstore.ui.theme.IosFontFamily
import com.ios27.appstore.ui.theme.AppTypography
import com.ios27.appstore.ui.components.morphMenuAnchor
import com.ios27.appstore.ui.components.rememberIosMorphMenuAnchor
import com.ios27.appstore.ui.theme.LocalAppColors
import com.ios27.appstore.ui.theme.LocalAppWindowLayout
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import com.ios27.appstore.ui.theme.TabletCenteredContainer
import com.ios27.appstore.ui.theme.computeTabletShelfColumnWidth
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.flow.distinctUntilChanged
import java.util.Locale

private val BROWSE_TILE_SHAPE = RoundedCornerShape(16.dp)
private val ROW_SQUIRCLE_SHAPE = RoundedCornerShape(14.dp)
private val RESULT_ICON_SHAPE = RoundedCornerShape(15.dp)
private val TABLET_RESULT_CARD_SHAPE = RoundedCornerShape(22.dp)
private val DUAL_COLLECTION_ICON_SHAPE = RoundedCornerShape(10.dp)
private val LANDSCAPE_SHOT_SHAPE = RoundedCornerShape(14.dp)
private val PORTRAIT_SHOT_SHAPE = RoundedCornerShape(12.dp)
private val SEARCH_SKEL_SMALL_SHAPE = RoundedCornerShape(5.dp)
private val SEARCH_SKEL_MED_SHAPE = RoundedCornerShape(6.dp)
private val SEARCH_CLEAR_SHAPE = RoundedCornerShape(8.dp)
private val BROWSE_TILE_BORDER_BRUSH = Brush.verticalGradient(
    listOf(Color.White.copy(alpha = 0.34f), Color.White.copy(alpha = 0.08f))
)
private val BROWSE_TILE_SHEEN_BRUSH = Brush.verticalGradient(
    listOf(
        Color.White.copy(alpha = 0.12f),
        Color.Transparent,
        Color.Black.copy(alpha = 0.22f)
    )
)

/**
 * Primary iOS 27 Search tab:
 * - State A: Large "Search" title + badged Profile button + inline search pill +
 *   "Suggested >" 3-row snapping pager + "Browse >" 2-column gradient grid.
 * - State B: Scrolled sticky Liquid Glass search pill (Kyant0 Backdrop lens + Haze
 *   progressive status-bar blur).
 * - State C: Active typing & BiDi-safe live autocomplete / recent searches overlay.
 * - State D: Rich search results feed with adaptive landscape / 3-column portrait shots.
 * - State E: Browse tile drill-down list with optional chart rankings.
 */
@Composable
fun SearchScreen(
    repository: AppRepository,
    updatesCount: Int = 0,
    onOpenApp: (AppInfo) -> Unit,
    onOpenAccount: () -> Unit,
    onOpenShelf: (String) -> Unit,
    isTabActive: Boolean = true,
    onActiveSearchChanged: (Boolean) -> Unit = {},
    deepLinkQuery: String? = null,
    deepLinkQueryVersion: Long = 0L,
    autoFocusRequestToken: Long = 0L
) {
    val context = LocalContext.current
    val application = context.applicationContext as Application
    val owner = (context.findSearchActivity() as? ViewModelStoreOwner)
        ?: LocalViewModelStoreOwner.current
        ?: error("No ViewModelStoreOwner available for SearchViewModel")
    val viewModelKey = remember(repository) { "search-${System.identityHashCode(repository)}" }
    val viewModel: SearchViewModel = viewModel(
        viewModelStoreOwner = owner,
        key = viewModelKey,
        factory = remember(application, repository) { SearchViewModel.factory(application, repository) }
    )

    val uiState by viewModel.uiState.collectAsState()
    val isOnline by NetworkMonitor.isOnline.collectAsState()
    val layout = LocalAppWindowLayout.current
    val tabletChromeState = LocalTabletChromeState.current
    val colors = LocalAppColors.current
    val canvasBackground = if (colors.isDark) Color(0xFF000000) else Color(0xFFFFFFFF)
    val browseListState = com.ios27.appstore.ui.components.rememberNestedPrefetchLazyListState(3)
    val searchTileDensity = LocalDensity.current
    val searchTileIconPx = remember(searchTileDensity) {
        with(searchTileDensity) { 64.dp.roundToPx() }.coerceAtLeast(1)
    }
    LaunchedEffect(context, uiState.browseTiles, searchTileIconPx) {
        val iconResIds = uiState.browseTiles.mapNotNull { it.icon3dRes }.distinct()
        if (iconResIds.isEmpty()) return@LaunchedEffect
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val loader = coil.Coil.imageLoader(context)
            iconResIds.forEach { resId ->
                loader.enqueue(
                    coil.request.ImageRequest.Builder(context)
                        .data(resId)
                        .size(searchTileIconPx, searchTileIconPx)
                        .precision(coil.size.Precision.INEXACT)
                        .scale(coil.size.Scale.FIT)
                        .memoryCacheKey("search-browse-icon:$resId@$searchTileIconPx")
                        .build()
                )
            }
        }
    }

    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val view = LocalView.current

    LaunchedEffect(deepLinkQuery, deepLinkQueryVersion) {
        val q = deepLinkQuery?.trim().orEmpty()
        if (q.isNotEmpty() && viewModel.consumeDeepLinkQueryVersion(deepLinkQueryVersion)) {
            onActiveSearchChanged(true)
            viewModel.onSubmitQuery(q)
        }
    }

    LaunchedEffect(autoFocusRequestToken, isTabActive, isOnline) {
        if (autoFocusRequestToken > 0L) {
            val autoFocusEnabled =
                com.ios27.appstore.data.settings.SettingsRepository.settings.value.autoFocusSearchOnTabTap
            if (!autoFocusEnabled) {
                viewModel.consumeAutoFocusToken(autoFocusRequestToken, autoFocusEnabled = false)
            } else if (isTabActive && isOnline) {
                if (viewModel.consumeAutoFocusToken(autoFocusRequestToken, autoFocusEnabled = true)) {
                    onActiveSearchChanged(true)
                }
            }
        }
    }

    LaunchedEffect(isTabActive, uiState.mode) {
        if (!isTabActive) {
            keyboardController?.hide()
            focusManager.clearFocus(force = true)
            if (uiState.mode == SearchMode.ActiveTyping && uiState.query.isBlank()) {
                onActiveSearchChanged(false)
                viewModel.onCancelSearch()
            }
        } else if (uiState.mode == SearchMode.Results || uiState.mode == SearchMode.Searching) {
            // Returning from AppDetailScreen or any overlay into Results/Searching must keep
            // the keyboard closed and clear any passive focus restoration from Compose FocusOwner.
            keyboardController?.hide()
            focusManager.clearFocus(force = true)
        }
    }

    LaunchedEffect(isTabActive, colors.isDark) {
        if (!isTabActive) return@LaunchedEffect
        val window = view.context.findSearchActivity()?.window ?: return@LaunchedEffect
        WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !colors.isDark
    }
    DisposableEffect(colors.isDark) {
        onDispose {
            val window = view.context.findSearchActivity()?.window ?: return@onDispose
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !colors.isDark
        }
    }

    val voiceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            if (spoken.isNotEmpty()) {
                keyboardController?.hide()
                focusManager.clearFocus(force = true)
                onActiveSearchChanged(true)
                viewModel.onVoiceResult(spoken)
            }
        }
    }

    val voicePrompt = stringResource(R.string.search_prompt_title)
    val voiceUnavailableMsg = stringResource(R.string.search_voice_unavailable)
    val launchVoiceSearch: () -> Unit = remember(context, voiceLauncher, voicePrompt, voiceUnavailableMsg) {
        {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                putExtra(RecognizerIntent.EXTRA_PROMPT, voicePrompt)
            }
            runCatching {
                voiceLauncher.launch(intent)
            }.onFailure {
                com.ios27.appstore.ui.components.LiquidGlassNotificationManager.show(
                    message = voiceUnavailableMsg,
                    type = com.ios27.appstore.ui.components.LiquidGlassNotificationType.Error
                )
            }
        }
    }

    val isMorphOverlayOpen = com.ios27.appstore.ui.components.LocalIosMorphMenuController.current?.isActive == true
    val isUnavailableSheetOpen = com.ios27.appstore.data.availability.AppUnavailableEventBus
        .pendingUnavailableApp
        .collectAsState()
        .value != null

    BackHandler(
        enabled = isTabActive &&
            !isMorphOverlayOpen &&
            !isUnavailableSheetOpen &&
            uiState.mode != SearchMode.IdleBrowse
    ) {
        keyboardController?.hide()
        focusManager.clearFocus(force = true)
        when (uiState.mode) {
            SearchMode.CategoryDrillDown -> viewModel.onBackFromDrillDown()
            SearchMode.ActiveTyping,
            SearchMode.Searching,
            SearchMode.Results -> {
                onActiveSearchChanged(false)
                viewModel.onCancelSearch()
            }
            SearchMode.IdleBrowse -> Unit
        }
    }

    val isActiveSearchUi = isOnline && (
        uiState.mode == SearchMode.ActiveTyping ||
            uiState.mode == SearchMode.Searching ||
            uiState.mode == SearchMode.Results ||
            uiState.query.isNotEmpty()
        )
    LaunchedEffect(isTabActive, isActiveSearchUi) {
        onActiveSearchChanged(isTabActive && isActiveSearchUi)
    }
    DisposableEffect(Unit) {
        onDispose { onActiveSearchChanged(false) }
    }

    val drillDownVisible = uiState.mode == SearchMode.CategoryDrillDown
    val showBrowseLayer = uiState.mode == SearchMode.IdleBrowse || drillDownVisible
    var lastDrillDownTile by remember { mutableStateOf<SearchBrowseTile?>(null) }
    var lastDrillDownApps by remember { mutableStateOf(uiState.drillDownApps) }
    var lastDrillDownLoading by remember { mutableStateOf(false) }
    if (drillDownVisible) {
        lastDrillDownTile = uiState.drillDownTile
        lastDrillDownApps = uiState.drillDownApps
        lastDrillDownLoading = uiState.isLoadingDrillDown
    }

    val slideEnterMs = remember(context) {
        val scale = runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            )
        }.getOrDefault(1f)
        if (scale == 0f) 0 else 280
    }
    val slideExitMs = remember(slideEnterMs) { if (slideEnterMs == 0) 0 else 260 }
    val iosSlideEasing = remember { CubicBezierEasing(0.32f, 0.72f, 0f, 1f) }

    LaunchedEffect(
        tabletChromeState,
        isTabActive,
        layout.isTablet,
        layout.useTopFloatingNavBar,
        uiState.mode,
        uiState.query,
        autoFocusRequestToken
    ) {
        if (tabletChromeState == null) return@LaunchedEffect
        if (isTabActive && layout.useTopFloatingNavBar) {
            if (layout.isTablet) {
                tabletChromeState.searchActiveInput = uiState.mode == SearchMode.ActiveTyping ||
                    uiState.mode == SearchMode.Searching ||
                    uiState.mode == SearchMode.Results
                tabletChromeState.searchIsTyping = uiState.mode == SearchMode.ActiveTyping
                tabletChromeState.searchQuery = uiState.query
                tabletChromeState.searchFocusToken = if (uiState.mode == SearchMode.ActiveTyping) {
                    autoFocusRequestToken
                } else {
                    0L
                }
            } else {
                tabletChromeState.searchActiveInput = false
                tabletChromeState.searchIsTyping = false
                tabletChromeState.searchQuery = ""
                tabletChromeState.searchFocusToken = 0L
            }
            tabletChromeState.searchIsDrillDown = uiState.mode == SearchMode.CategoryDrillDown
            tabletChromeState.onSearchQueryChange = viewModel::onQueryChange
            tabletChromeState.onSearchSubmit = viewModel::onSubmitQuery
            tabletChromeState.onSearchClear = {
                viewModel.onClearQuery()
                viewModel.onSearchBarFocused()
            }
            tabletChromeState.onSearchCancel = {
                keyboardController?.hide()
                focusManager.clearFocus(force = true)
                onActiveSearchChanged(false)
                viewModel.onCancelSearch()
            }
            tabletChromeState.onSearchFocus = {
                onActiveSearchChanged(true)
                viewModel.onSearchBarFocused()
            }
            tabletChromeState.onSearchVoiceClick = {
                keyboardController?.hide()
                focusManager.clearFocus(force = true)
                launchVoiceSearch()
            }
            tabletChromeState.onSearchBackFromDrillDown = { viewModel.onBackFromDrillDown() }
        } else {
            tabletChromeState.clearSearchBinding()
        }
    }
    DisposableEffect(tabletChromeState, isTabActive, layout.isTablet, layout.useTopFloatingNavBar) {
        onDispose {
            tabletChromeState?.clearSearchBinding()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(canvasBackground)
    ) {
        if (!isOnline) {
            val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
            val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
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
                onRetry = { viewModel.retryActiveRequest() },
                topClearance = offlineTopClearance,
                bottomClearance = offlineBottomClearance
            )
            if (!layout.isTablet) {
                SearchLargeHeader(
                    updatesCount = updatesCount,
                    canvasBackground = canvasBackground,
                    onOpenAccount = onOpenAccount,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = layout.activeTopNavBarClearance)
                )
            }
        } else {
        if (showBrowseLayer) {
            SearchBrowseContent(
                uiState = uiState,
                updatesCount = updatesCount,
                listState = browseListState,
                canvasBackground = canvasBackground,
                isTabActive = isTabActive && uiState.mode == SearchMode.IdleBrowse,
                onOpenAccount = onOpenAccount,
                onFocusSearch = {
                    onActiveSearchChanged(true)
                    viewModel.onSearchBarFocused()
                },
                onVoiceClick = launchVoiceSearch,
                onOpenSuggested = { viewModel.onOpenSuggested() },
                onOpenShelf = onOpenShelf,
                onOpenApp = onOpenApp,
                onOpenBrowseTile = { tile -> viewModel.onOpenBrowseTile(tile) }
            )
        }

        AnimatedVisibility(
            visible = drillDownVisible,
            enter = slideInHorizontally(
                animationSpec = tween(durationMillis = slideEnterMs, easing = iosSlideEasing)
            ) { it },
            exit = slideOutHorizontally(
                animationSpec = tween(durationMillis = slideExitMs, easing = iosSlideEasing)
            ) { it }
        ) {
            SearchDrillDownContent(
                tile = if (drillDownVisible) uiState.drillDownTile else lastDrillDownTile,
                apps = if (drillDownVisible) uiState.drillDownApps else lastDrillDownApps,
                isLoading = if (drillDownVisible) uiState.isLoadingDrillDown else lastDrillDownLoading,
                isTabActive = isTabActive && drillDownVisible,
                onBack = { viewModel.onBackFromDrillDown() },
                onOpenApp = onOpenApp
            )
        }

        when (uiState.mode) {
            SearchMode.ActiveTyping -> {
                SearchTypingOverlay(
                    uiState = uiState,
                    canvasBackground = canvasBackground,
                    isTabActive = isTabActive,
                    focusRequestToken = autoFocusRequestToken,
                    onQueryChange = { viewModel.onQueryChange(it) },
                    onClearQuery = { viewModel.onClearQuery() },
                    onSubmitQuery = { query -> viewModel.onSubmitQuery(query) },
                    onSelectRecentSearch = { term -> viewModel.onSelectRecentSearch(term) },
                    onClearRecentSearches = { viewModel.onClearRecentSearches() },
                    onCancelSearch = {
                        onActiveSearchChanged(false)
                        viewModel.onCancelSearch()
                    },
                    onVoiceClick = launchVoiceSearch
                )
            }

            SearchMode.Searching,
            SearchMode.Results -> {
                SearchResultsContent(
                    uiState = uiState,
                    canvasBackground = canvasBackground,
                    isTabActive = isTabActive,
                    onFocusSearch = {
                        onActiveSearchChanged(true)
                        viewModel.onSearchBarFocused()
                    },
                    onClearToTyping = {
                        onActiveSearchChanged(true)
                        viewModel.onClearQuery()
                        viewModel.onSearchBarFocused()
                    },
                    onCancelSearch = {
                        onActiveSearchChanged(false)
                        viewModel.onCancelSearch()
                    },
                    onVoiceClick = launchVoiceSearch,
                    onOpenApp = onOpenApp,
                    onSelectSourceFilter = viewModel::setSourceFilter,
                    onUpdateAdvancedFilters = viewModel::updateAdvancedFilters,
                    onResetAdvancedFilters = viewModel::resetAdvancedFilters,
                    onLoadMoreResults = viewModel::loadMoreResults,
                    onResultsScrolledChanged = viewModel::setResultsScrolled
                )
            }

            SearchMode.IdleBrowse,
            SearchMode.CategoryDrillDown -> Unit
        }
        }
    }
}

/* -------------------------------------------------------------------------- *
 * States A & B — Landing Browse & Scrolled Sticky Liquid Glass Search Bar
 * -------------------------------------------------------------------------- */

@Composable
private fun SearchBrowseContent(
    uiState: SearchUiState,
    updatesCount: Int,
    listState: LazyListState,
    canvasBackground: Color,
    isTabActive: Boolean,
    onOpenAccount: () -> Unit,
    onFocusSearch: () -> Unit,
    onVoiceClick: () -> Unit,
    onOpenSuggested: () -> Unit,
    onOpenShelf: (String) -> Unit,
    onOpenApp: (AppInfo) -> Unit,
    onOpenBrowseTile: (SearchBrowseTile) -> Unit
) {
    val layout = LocalAppWindowLayout.current
    val visibility by AppVisibilityManager.state.collectAsState()
    val glassConfig = LocalLiquidGlassConfig.current
    val density = LocalDensity.current
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val searchCanvasBackdrop = rememberLayerBackdrop()
    val searchCanvasHaze = rememberHazeState()
    val pinThresholdPx = with(density) { 55.dp.toPx() }
    val statusBlurThresholdPx = with(density) { 8.dp.toPx() }
    val usesTopChromeBar = layout.useTopFloatingNavBar
    val isPinned by remember(listState, pinThresholdPx) {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 ||
                listState.firstVisibleItemScrollOffset > pinThresholdPx
        }
    }
    val captureBrowseBackdrop = !layout.isTablet && !usesTopChromeBar && isTabActive && isPinned && glassConfig.needsButtonsLiveBackdrop
    val statusBlurReveal = rememberProgressiveBlurRevealState(listState)
    val browseColumns = layout.searchBrowseColumns
    val browseRows = remember(uiState.browseTiles, browseColumns) {
        uiState.browseTiles.chunked(browseColumns)
    }
    val visibleSuggestedApps = remember(uiState.suggestedApps, visibility) {
        visibility.filterDiscovery(uiState.suggestedApps).toImmutableList()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (isTabActive && glassConfig.cardsAndToolbarsBlurEnabled) {
                        Modifier.hazeSource(searchCanvasHaze)
                    } else {
                        Modifier
                    }
                )
                .then(
                    if (captureBrowseBackdrop) {
                        Modifier.layerBackdrop(searchCanvasBackdrop)
                    } else {
                        Modifier
                    }
                )
                .background(canvasBackground),
            contentPadding = PaddingValues(
                top = if (layout.isTablet) {
                    statusBarTop + layout.activeTopNavBarClearance + 8.dp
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
            if (!layout.isTablet) {
                item(key = "search-header", contentType = "search-header") {
                    SearchLargeHeader(
                        updatesCount = updatesCount,
                        canvasBackground = canvasBackground,
                        onOpenAccount = onOpenAccount
                    )
                }
            }

            item(key = "search-inline-pill", contentType = "search-inline-pill") {
                if (layout.isTablet) {
                    TabletCenteredContainer {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = layout.horizontalPadding)
                                .padding(bottom = 22.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            InlineSearchBarPill(
                                enabled = true,
                                onBarClick = onFocusSearch,
                                onVoiceClick = onVoiceClick,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .widthIn(max = 560.dp)
                            )
                        }
                    }
                } else {
                    val hideInlineForPinned = !usesTopChromeBar && isPinned
                    InlineSearchBarPill(
                        enabled = !hideInlineForPinned,
                        onBarClick = onFocusSearch,
                        onVoiceClick = onVoiceClick,
                        modifier = Modifier
                            .padding(horizontal = 20.dp)
                            .padding(bottom = 20.dp)
                            .graphicsLayer { alpha = if (hideInlineForPinned) 0f else 1f }
                    )
                }
            }

            if (uiState.isLoadingSuggested || visibleSuggestedApps.isNotEmpty()) {
                item(key = "search-suggested-section", contentType = "search-suggested-section") {
                    TabletCenteredContainer {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            AppsSectionHeader(
                                title = stringResource(R.string.search_suggested),
                                showChevron = true,
                                onClick = onOpenSuggested
                            )
                            Spacer(Modifier.height(8.dp))
                            if (uiState.isLoadingSuggested && visibleSuggestedApps.isEmpty()) {
                                SuggestedShimmerSkeleton()
                            } else {
                                SuggestedAppsPager(
                                    apps = visibleSuggestedApps,
                                    onAppClick = onOpenApp
                                )
                            }
                            Spacer(Modifier.height(24.dp))
                        }
                    }
                }
            }

            item(key = "search-browse-header", contentType = "search-browse-header") {
                TabletCenteredContainer {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        AppsSectionDivider()
                        Spacer(Modifier.height(18.dp))
                        AppsSectionHeader(
                            title = stringResource(R.string.search_browse),
                            showChevron = true,
                            onClick = { onOpenShelf("top_free") }
                        )
                        Spacer(Modifier.height(10.dp))
                    }
                }
            }

            items(
                items = browseRows,
                key = { row -> row.joinToString("|") { it.id } },
                contentType = { "search-browse-row" }
            ) { rowTiles ->
                TabletCenteredContainer {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = layout.horizontalPadding, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        rowTiles.forEach { tile ->
                            SearchBrowseTileCard(
                                tile = tile,
                                onClick = { onOpenBrowseTile(tile) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        repeat((browseColumns - rowTiles.size).coerceAtLeast(0)) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        if (isTabActive && statusBlurReveal.isVisible) {
            IosProgressiveStatusBarBlur(
                hazeState = searchCanvasHaze,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .graphicsLayer { alpha = statusBlurReveal.alpha },
                extraHeightBelowStatusBar = if (usesTopChromeBar) {
                    layout.activeTopNavBarClearance + 10.dp
                } else if (isPinned) {
                    72.dp
                } else {
                    48.dp
                }
            )
        }

        if (!usesTopChromeBar && !layout.isTablet && isPinned) {
            LiquidGlassSearchPill(
                query = "",
                placeholder = stringResource(R.string.search_placeholder),
                backdrop = searchCanvasBackdrop,
                isTabActive = isTabActive,
                onBarClick = onFocusSearch,
                onClearClick = {},
                onVoiceClick = onVoiceClick,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 8.dp, start = 16.dp, end = 16.dp)
                    .fillMaxWidth()
            )
        }
    }
}

@Composable
private fun SearchLargeHeader(
    @Suppress("UNUSED_PARAMETER") updatesCount: Int,
    @Suppress("UNUSED_PARAMETER") canvasBackground: Color,
    @Suppress("UNUSED_PARAMETER") onOpenAccount: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(top = 12.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.tab_search),
            style = AppTypography.largeTitle.copy(
                fontSize = 34.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = if (LocalLayoutDirection.current == LayoutDirection.Rtl) 0.sp else (-0.5).sp
            ),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun InlineSearchBarPill(
    enabled: Boolean,
    onBarClick: () -> Unit,
    onVoiceClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = LocalAppColors.current.isDark
    val fill = if (isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.055f)
    val rim = if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.06f)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(CircleShape)
            .background(fill)
            .border(0.5.dp, rim, CircleShape)
            .clickable(enabled = enabled, onClick = onBarClick)
            .padding(start = 14.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = muted,
            modifier = Modifier.size(19.dp)
        )
        Spacer(Modifier.width(9.dp))
        Text(
            text = stringResource(R.string.search_placeholder),
            color = muted,
            fontSize = 15.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .clickable(enabled = enabled, onClick = onVoiceClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Mic,
                contentDescription = stringResource(R.string.search_voice_cd),
                tint = muted,
                modifier = Modifier.size(19.dp)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SuggestedAppsPager(
    apps: ImmutableList<AppInfo>,
    onAppClick: (AppInfo) -> Unit,
    modifier: Modifier = Modifier
) {
    if (apps.isEmpty()) return
    val layout = LocalAppWindowLayout.current
    val columns = remember(apps) { apps.take(12).chunked(3) }
    val pageKeys = remember(columns) {
        columns.mapIndexed { pageIndex, col ->
            col.joinToString("|") { it.packageName }.ifEmpty { "suggested-page-$pageIndex" }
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
                    contentType = { _, _ -> "suggested-tablet-col" }
                ) { _, columnApps ->
                    Column(modifier = Modifier.width(colWidth)) {
                        columnApps.forEachIndexed { rowIndex, app ->
                            IosCategoryAppRow(
                                app = app,
                                rank = null,
                                showDivider = rowIndex < columnApps.lastIndex,
                                horizontalPadding = 0.dp,
                                iconSize = 56.dp,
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
                        IosCategoryAppRow(
                            app = app,
                            rank = null,
                            showDivider = rowIndex < columnApps.lastIndex,
                            horizontalPadding = 0.dp,
                            onClick = { onAppClick(app) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SuggestedShimmerSkeleton() {
    IosShimmerGroup {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
        ) {
            repeat(3) { rowIndex ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IosShimmerBox(
                        modifier = Modifier.size(60.dp),
                        shape = ROW_SQUIRCLE_SHAPE
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        IosShimmerBox(
                            modifier = Modifier
                                .fillMaxWidth(0.65f)
                                .height(16.dp),
                            shape = SEARCH_SKEL_MED_SHAPE
                        )
                        Spacer(Modifier.height(6.dp))
                        IosShimmerBox(
                            modifier = Modifier
                                .fillMaxWidth(0.42f)
                                .height(12.dp),
                            shape = SEARCH_SKEL_SMALL_SHAPE
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    IosShimmerBox(
                        modifier = Modifier
                            .width(68.dp)
                            .height(30.dp),
                        shape = CircleShape
                    )
                }
                if (rowIndex < 2) {
                    Spacer(Modifier.height(0.5.dp))
                }
            }
        }
    }
}

@Composable
private fun SearchBrowseTileCard(
    tile: SearchBrowseTile,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val localizedTitle = StoreCopyLocalizer.localizedBrowseTileTitle(tile.id, tile.title)
    val tileBrush = remember(tile.gradientStartArgb, tile.gradientEndArgb) {
        Brush.linearGradient(
            colors = listOf(Color(tile.gradientStartArgb), Color(tile.gradientEndArgb)),
            start = Offset(0f, 0f),
            end = Offset(420f, 260f)
        )
    }

    Box(
        modifier = modifier
            .height(112.dp)
            .clip(BROWSE_TILE_SHAPE)
            .background(tileBrush)
            .border(
                width = 0.6.dp,
                brush = BROWSE_TILE_BORDER_BRUSH,
                shape = BROWSE_TILE_SHAPE
            )
            .pressScale(0.96f)
            .clickable(onClick = onClick)
    ) {
        // Subtle editorial lighting gradient so white labels remain legible across bright tiles.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(BROWSE_TILE_SHEEN_BRUSH)
        )

        when (tile.kind) {
            SearchBrowseTileKind.ICON_3D -> {
                val resId = tile.icon3dRes
                if (resId != null) {
                    val tileContext = LocalContext.current
                    val tileDensity = LocalDensity.current
                    val tileIconPx = remember(tileDensity) {
                        with(tileDensity) { 64.dp.roundToPx() }.coerceAtLeast(1)
                    }
                    val tileIconRequest = remember(tileContext, resId, tileIconPx) {
                        coil.request.ImageRequest.Builder(tileContext)
                            .data(resId)
                            .size(tileIconPx, tileIconPx)
                            .precision(coil.size.Precision.INEXACT)
                            .scale(coil.size.Scale.FIT)
                            .memoryCacheKey("search-browse-icon:$resId@$tileIconPx")
                            .crossfade(false)
                            .build()
                    }
                    coil.compose.AsyncImage(
                        model = tileIconRequest,
                        contentDescription = "$localizedTitle 3D icon",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 6.dp, end = 8.dp)
                            .size(64.dp)
                    )
                }
            }

            SearchBrowseTileKind.COLLECTION_DUAL_ICON -> {
                CollectionDualIconsCluster(
                    iconUrls = tile.collectionIconUrls,
                    title = localizedTitle,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 8.dp, end = 12.dp)
                )
            }
        }

        Text(
            text = localizedTitle,
            style = TextStyle(
                fontFamily = IosFontFamily,
                color = Color.White,
                fontSize = 15.5.sp,
                lineHeight = 19.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.2).sp,
                shadow = Shadow(
                    color = Color.Black.copy(alpha = 0.34f),
                    offset = Offset(0f, 1.5f),
                    blurRadius = 6f
                )
            ),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(horizontal = 12.dp, vertical = 12.dp)
        )
    }
}

@Composable
private fun CollectionDualIconsCluster(
    iconUrls: ImmutableList<String>,
    title: String,
    modifier: Modifier = Modifier
) {
    val frontUrl = iconUrls.getOrNull(0)
    val backUrl = iconUrls.getOrNull(1)

    Box(
        modifier = modifier
            .width(62.dp)
            .height(58.dp)
    ) {
        CollectionTiltedSquircle(
            url = backUrl,
            contentDescription = stringResource(R.string.search_collection_secondary_cd, title),
            rotationDeg = 10f,
            modifier = Modifier
                .offset(x = 18.dp, y = 14.dp)
                .zIndex(0f)
        )
        CollectionTiltedSquircle(
            url = frontUrl,
            contentDescription = stringResource(R.string.search_collection_primary_cd, title),
            rotationDeg = -8f,
            modifier = Modifier
                .offset(x = 0.dp, y = 0.dp)
                .zIndex(1f)
        )
    }
}

@Composable
private fun CollectionTiltedSquircle(
    url: String?,
    contentDescription: String,
    rotationDeg: Float,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(40.dp)
            .graphicsLayer { rotationZ = rotationDeg }
            .shadow(
                elevation = 6.dp,
                shape = DUAL_COLLECTION_ICON_SHAPE,
                clip = false,
                ambientColor = Color.Black.copy(alpha = 0.28f),
                spotColor = Color.Black.copy(alpha = 0.28f)
            )
            .clip(DUAL_COLLECTION_ICON_SHAPE)
            .background(Color.White.copy(alpha = 0.22f))
            .then(
                if (!url.isNullOrBlank()) {
                    Modifier.iosLiquidGlassIconRim(
                        shape = DUAL_COLLECTION_ICON_SHAPE,
                        isDarkTheme = true,
                        strokeWidth = 0.85.dp
                    )
                } else {
                    Modifier
                }
            )
    ) {
        if (!url.isNullOrBlank()) {
            CrossfadeAsyncImage(
                url = url,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.High,
                showShimmer = true,
                targetWidth = 40.dp,
                targetHeight = 40.dp,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            IosShimmerBox(
                modifier = Modifier.fillMaxSize(),
                shape = DUAL_COLLECTION_ICON_SHAPE
            )
        }
    }
}

/* -------------------------------------------------------------------------- *
 * State C — Active Typing & BiDi Live Autocomplete Overlay
 * -------------------------------------------------------------------------- */

@Composable
private fun SearchTypingOverlay(
    uiState: SearchUiState,
    canvasBackground: Color,
    isTabActive: Boolean,
    focusRequestToken: Long = 0L,
    onQueryChange: (String) -> Unit,
    onClearQuery: () -> Unit,
    onSubmitQuery: (String) -> Unit,
    onSelectRecentSearch: (String) -> Unit,
    onClearRecentSearches: () -> Unit,
    onCancelSearch: () -> Unit,
    onVoiceClick: () -> Unit
) {
    val layout = LocalAppWindowLayout.current
    val visibility by AppVisibilityManager.state.collectAsState()
    val glassConfig = LocalLiquidGlassConfig.current
    val isDark = LocalAppColors.current.isDark
    val colors = LocalAppColors.current
    val usesTabletTopSearchBar = layout.isTablet && layout.useTopFloatingNavBar
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val typingBackdrop = rememberLayerBackdrop()
    val captureTypingBackdrop = !usesTabletTopSearchBar && isTabActive && glassConfig.needsButtonsLiveBackdrop
    val typingHaze = rememberHazeState()
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val dividerColor = if (isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.08f)
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant

    LaunchedEffect(isTabActive, uiState.mode, usesTabletTopSearchBar, focusRequestToken) {
        if (!usesTabletTopSearchBar && isTabActive && uiState.mode == SearchMode.ActiveTyping) {
            kotlinx.coroutines.yield()
            runCatching { focusRequester.requestFocus() }
            keyboardController?.show()
        }
    }

    val typingListState = rememberLazyListState()
    val typingBlurReveal = rememberProgressiveBlurRevealState(typingListState)

    Box(modifier = Modifier.fillMaxSize()) {
        IosShimmerGroup(
            enabled = isTabActive && uiState.isLoadingSuggestions && uiState.suggestions.isEmpty()
        ) {
            LazyColumn(
            state = typingListState,
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .then(
                    if (isTabActive && glassConfig.cardsAndToolbarsBlurEnabled) {
                        Modifier.hazeSource(typingHaze)
                    } else {
                        Modifier
                    }
                )
                .then(
                    if (captureTypingBackdrop) {
                        Modifier.layerBackdrop(typingBackdrop)
                    } else {
                        Modifier
                    }
                )
                .background(canvasBackground),
            contentPadding = PaddingValues(
                top = statusBarTop + if (usesTabletTopSearchBar) layout.activeTopNavBarClearance + 8.dp else 76.dp,
                bottom = if (!layout.isTablet && !layout.useTopFloatingNavBar) {
                    120.dp
                } else {
                    navBarBottom + layout.activeBottomNavBarClearance
                }
            )
        ) {
            if (uiState.query.isBlank()) {
                if (uiState.recentSearches.isNotEmpty()) {
                    item(key = "recent-header", contentType = "recent-header") {
                        TabletCenteredContainer(maxWidth = 720.dp) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.search_recent_searches),
                                    style = AppTypography.title3.copy(
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = (-0.3).sp
                                    ),
                                    color = onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = stringResource(R.string.common_clear),
                                    color = colors.blue,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier
                                        .clip(SEARCH_CLEAR_SHAPE)
                                        .clickable(onClick = onClearRecentSearches)
                                        .padding(horizontal = 6.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }

                    itemsIndexed(
                        items = uiState.recentSearches,
                        key = { idx, term -> "recent-$idx-$term" },
                        contentType = { _, _ -> "recent-row" }
                    ) { index, term ->
                        TabletCenteredContainer(maxWidth = 720.dp) {
                            SearchSuggestionRow(
                                icon = Icons.Rounded.History,
                                text = AnnotatedString(term),
                                showDivider = index < uiState.recentSearches.lastIndex,
                                dividerColor = dividerColor,
                                onClick = {
                                    keyboardController?.hide()
                                    focusManager.clearFocus(force = true)
                                    onSelectRecentSearch(term)
                                }
                            )
                        }
                    }
                } else {
                    item(key = "recent-empty", contentType = "recent-empty") {
                        TabletCenteredContainer(maxWidth = 720.dp) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 32.dp, vertical = 56.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = stringResource(R.string.search_empty_prompt),
                                    style = AppTypography.subheadline,
                                    color = onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            } else {
                if (uiState.isLoadingSuggestions && uiState.suggestions.isEmpty()) {
                    items(
                        count = 4,
                        key = { "suggest-skel-$it" },
                        contentType = { "suggest-skel" }
                    ) { idx ->
                        TabletCenteredContainer(maxWidth = 720.dp) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .padding(horizontal = 20.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IosShimmerBox(modifier = Modifier.size(16.dp), shape = CircleShape)
                                Spacer(Modifier.width(14.dp))
                                IosShimmerBox(
                                    modifier = Modifier
                                        .fillMaxWidth(0.55f - idx * 0.06f)
                                        .height(14.dp),
                                    shape = SEARCH_SKEL_MED_SHAPE
                                )
                            }
                        }
                    }
                } else {
                    itemsIndexed(
                        items = uiState.suggestions,
                        key = { idx, suggestion -> "suggest-$idx-$suggestion" },
                        contentType = { _, _ -> "suggest-row" }
                    ) { index, suggestion ->
                        val highlighted = remember(suggestion, uiState.query, onSurface, onSurfaceVariant) {
                            buildAutocompleteAnnotatedString(
                                suggestion = suggestion,
                                query = uiState.query.trim(),
                                matchColor = onSurface,
                                restColor = onSurfaceVariant
                            )
                        }
                        TabletCenteredContainer(maxWidth = 720.dp) {
                            SearchSuggestionRow(
                                icon = Icons.Rounded.Search,
                                text = highlighted,
                                showDivider = index < uiState.suggestions.lastIndex,
                                dividerColor = dividerColor,
                                onClick = {
                                    keyboardController?.hide()
                                    focusManager.clearFocus(force = true)
                                    onSubmitQuery(suggestion)
                                }
                            )
                        }
                    }

                    if (uiState.suggestions.isEmpty() && !uiState.isLoadingSuggestions) {
                        val trimmed = uiState.query.trim()
                        item(key = "direct-submit-row", contentType = "suggest-row") {
                            TabletCenteredContainer(maxWidth = 720.dp) {
                                SearchSuggestionRow(
                                    icon = Icons.Rounded.Search,
                                    text = AnnotatedString(stringResource(R.string.search_direct_fmt, trimmed)),
                                    showDivider = false,
                                    dividerColor = dividerColor,
                                    onClick = {
                                        keyboardController?.hide()
                                        focusManager.clearFocus(force = true)
                                        onSubmitQuery(trimmed)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
        }

        if (isTabActive && typingBlurReveal.isVisible) {
            IosProgressiveStatusBarBlur(
                hazeState = typingHaze,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .graphicsLayer { alpha = typingBlurReveal.alpha },
                extraHeightBelowStatusBar = if (usesTabletTopSearchBar) layout.activeTopNavBarClearance + 10.dp else 80.dp,
                blurRadius = 22.dp
            )
            if (!usesTabletTopSearchBar) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(statusBarTop + 76.dp)
                        .graphicsLayer { alpha = typingBlurReveal.alpha }
                        .background(
                            Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0.00f to canvasBackground.copy(alpha = if (isDark) 0.78f else 0.84f),
                                    0.58f to canvasBackground.copy(alpha = if (isDark) 0.36f else 0.42f),
                                    1.00f to Color.Transparent
                                )
                            )
                        )
                )
            }
        }

        if (!usesTabletTopSearchBar) {
            val typingGlassTint = if (isDark) {
                Color(0xFF242428).copy(alpha = 0.56f)
            } else {
                Color(0xFFF3F5FA).copy(alpha = 0.72f)
            }
            LiquidGlassMetaballGroup(
                backdrop = typingBackdrop,
                isGlassActive = isTabActive,
                mergeThreshold = 6.dp,
                spacing = 10.dp,
                blurRadius = 14.dp,
                refractionHeight = 14.dp,
                refractionAmount = 26.dp,
                surfaceColor = typingGlassTint,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .widthIn(max = if (layout.isTablet) 640.dp else Dp.Unspecified)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(top = 8.dp, start = 16.dp, end = 16.dp)
            ) {
                RoundedPillMember(
                    key = "search_typing_pill",
                    height = 44.dp,
                    draggable = false,
                    surfaceColor = typingGlassTint,
                    blurRadius = 14.dp,
                    refractionHeight = 14.dp,
                    refractionAmount = 26.dp,
                    elevation = 10.dp,
                    modifier = Modifier.weight(1f)
                ) {
                    EditableSearchPillContent(
                        query = uiState.query,
                        onQueryChange = onQueryChange,
                        onClearClick = onClearQuery,
                        onVoiceClick = {
                            keyboardController?.hide()
                            focusManager.clearFocus(force = true)
                            onVoiceClick()
                        },
                        onImeSearch = {
                            keyboardController?.hide()
                            focusManager.clearFocus(force = true)
                            onSubmitQuery(uiState.query)
                        },
                        focusRequester = focusRequester
                    )
                }
                CircleMember(
                    key = "search_typing_close",
                    size = 44.dp,
                    contentDescription = stringResource(R.string.search_close_search_cd),
                    surfaceColor = typingGlassTint,
                    blurRadius = 14.dp,
                    refractionHeight = 14.dp,
                    refractionAmount = 26.dp,
                    elevation = 8.dp,
                    onClick = {
                        keyboardController?.hide()
                        focusManager.clearFocus(force = true)
                        onCancelSearch()
                    }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = null,
                        tint = onSurface,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchSuggestionRow(
    icon: ImageVector,
    text: AnnotatedString,
    showDivider: Boolean,
    dividerColor: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp)
            .drawBehind {
                if (showDivider) {
                    val startX = 30.dp.toPx()
                    drawLine(
                        color = dividerColor,
                        start = Offset(startX, size.height),
                        end = Offset(size.width, size.height),
                        strokeWidth = 0.5.dp.toPx()
                    )
                }
            },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(14.dp))
        Text(
            text = text,
            style = TextStyle(
                fontFamily = IosFontFamily,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 16.sp,
                lineHeight = 21.sp,
                textDirection = TextDirection.ContentOrLtr
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

private fun buildAutocompleteAnnotatedString(
    suggestion: String,
    query: String,
    matchColor: Color,
    restColor: Color
): AnnotatedString {
    if (query.isEmpty()) return AnnotatedString(suggestion)
    val matchIdx = suggestion.indexOf(query, ignoreCase = true)
    if (matchIdx < 0) {
        return buildAnnotatedString {
            withStyle(SpanStyle(color = matchColor, fontWeight = FontWeight.Normal)) {
                append(suggestion)
            }
        }
    }
    val matchEnd = (matchIdx + query.length).coerceAtMost(suggestion.length)
    return buildAnnotatedString {
        if (matchIdx > 0) {
            withStyle(SpanStyle(color = restColor, fontWeight = FontWeight.Normal)) {
                append(suggestion.substring(0, matchIdx))
            }
        }
        withStyle(SpanStyle(color = matchColor, fontWeight = FontWeight.SemiBold)) {
            append(suggestion.substring(matchIdx, matchEnd))
        }
        if (matchEnd < suggestion.length) {
            withStyle(SpanStyle(color = restColor, fontWeight = FontWeight.Normal)) {
                append(suggestion.substring(matchEnd))
            }
        }
    }
}

/* -------------------------------------------------------------------------- *
 * State D — Rich iOS Search Results Feed
 * -------------------------------------------------------------------------- */

@Composable
private fun SearchResultsContent(
    uiState: SearchUiState,
    canvasBackground: Color,
    isTabActive: Boolean,
    onFocusSearch: () -> Unit,
    onClearToTyping: () -> Unit,
    onCancelSearch: () -> Unit,
    onVoiceClick: () -> Unit,
    onOpenApp: (AppInfo) -> Unit,
    onSelectSourceFilter: (SearchSourceFilter) -> Unit = {},
    onUpdateAdvancedFilters: (SearchAdvancedFilters) -> Unit = {},
    onResetAdvancedFilters: () -> Unit = {},
    onLoadMoreResults: () -> Unit = {},
    onResultsScrolledChanged: (Boolean) -> Unit = {}
) {
    val layout = LocalAppWindowLayout.current
    val visibility by AppVisibilityManager.state.collectAsState()
    val currencySnapshot by com.ios27.appstore.data.settings.CurrencyRepository.displaySnapshot.collectAsState()
    val glassConfig = LocalLiquidGlassConfig.current
    val isDark = LocalAppColors.current.isDark
    var showFilterSheet by remember { mutableStateOf(false) }
    val filterAnchor = rememberIosMorphMenuAnchor()
    val activeAdvancedFilterCount = remember(
        uiState.advancedFilters,
        uiState.sourceFilter,
        uiState.hasFdroidReposEnabled,
        uiState.archivedAppsEnabled
    ) {
        uiState.advancedFilters.activeFilterCount(
            sourceFilter = uiState.sourceFilter,
            hasFoss = uiState.hasFdroidReposEnabled,
            hasArchive = uiState.archivedAppsEnabled
        )
    }
    val usesTabletTopSearchBar = layout.isTablet && layout.useTopFloatingNavBar
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val resultsBackdrop = rememberLayerBackdrop()
    val captureResultsBackdrop = !usesTabletTopSearchBar && isTabActive && glassConfig.needsButtonsLiveBackdrop
    val resultsHaze = rememberHazeState()
    val activeQuery = uiState.submittedQuery.ifBlank { uiState.query }
    val dividerColor = if (isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.08f)
    val visibleResults = remember(uiState.results, visibility) {
        uiState.results.filterNot { visibility.isHidden(it.app.packageName) }
    }
    val resultColumns = layout.searchResultColumns
    val resultRows = remember(visibleResults, resultColumns, layout.isTablet) {
        if (layout.isTablet) visibleResults.chunked(resultColumns) else emptyList()
    }
    val resultsListState = rememberLazyListState()
    val resultsBlurReveal = rememberProgressiveBlurRevealState(resultsListState)
    val density = androidx.compose.ui.platform.LocalDensity.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val relevantLabel = stringResource(R.string.search_chip_relevant)
    val allShortLabel = stringResource(R.string.search_filter_all_short)
    val fossLabel = when (uiState.fossFilterLabelKind) {
        FossFilterLabelKind.FDROID -> stringResource(R.string.search_filter_fdroid_only)
        FossFilterLabelKind.IZZYONDROID -> stringResource(R.string.search_filter_izzyondroid)
        FossFilterLabelKind.FOSS -> stringResource(R.string.search_filter_foss_short)
    }
    val archiveShortLabel = stringResource(R.string.search_chip_archive_short)
    val activeFilters = remember(
        uiState.hasFdroidReposEnabled,
        uiState.archivedAppsEnabled,
        relevantLabel,
        allShortLabel,
        fossLabel,
        archiveShortLabel
    ) {
        buildList {
            add(SearchSourceFilter.RELEVANT to relevantLabel)
            add(SearchSourceFilter.ALL_SOURCES to allShortLabel)
            if (uiState.hasFdroidReposEnabled) {
                add(SearchSourceFilter.FDROID to fossLabel)
            }
            if (uiState.archivedAppsEnabled) {
                add(SearchSourceFilter.ARCHIVE to archiveShortLabel)
            }
        }
    }
    val selectedFilterIndex = activeFilters
        .indexOfFirst { it.first == uiState.sourceFilter }
        .coerceAtLeast(0)
    var previousFilterIndex by remember { androidx.compose.runtime.mutableIntStateOf(selectedFilterIndex) }
    var slideDirection by remember { androidx.compose.runtime.mutableFloatStateOf(1f) }
    val filterTransition = remember { androidx.compose.animation.core.Animatable(1f) }
    val slideDistancePx = with(density) { 18.dp.toPx() }

    LaunchedEffect(uiState.sourceFilter) {
        val nextIndex = activeFilters
            .indexOfFirst { it.first == uiState.sourceFilter }
            .coerceAtLeast(0)
        if (nextIndex != previousFilterIndex) {
            val rawDir = if (nextIndex > previousFilterIndex) 1f else -1f
            slideDirection = if (isRtl) -rawDir else rawDir
            previousFilterIndex = nextIndex
            if (resultsListState.firstVisibleItemIndex > 0 || resultsListState.firstVisibleItemScrollOffset > 0) {
                resultsListState.scrollToItem(0)
            }
            filterTransition.snapTo(0f)
            filterTransition.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = 220,
                    easing = androidx.compose.animation.core.FastOutSlowInEasing
                )
            )
        }
    }

    val resultsTransitionModifier = Modifier.graphicsLayer {
        val p = filterTransition.value
        alpha = p
        translationX = (1f - p) * slideDirection * slideDistancePx
    }

    LaunchedEffect(resultsListState) {
        androidx.compose.runtime.snapshotFlow {
            resultsListState.firstVisibleItemIndex > 1
        }.distinctUntilChanged().collect { scrolledPastTop ->
            onResultsScrolledChanged(scrolledPastTop)
        }
    }

    LaunchedEffect(
        resultsListState,
        uiState.mode,
        uiState.sourceFilter,
        uiState.submittedQuery,
        uiState.hasMoreResults,
        uiState.isLoadingMore,
        uiState.isSearching,
        visibleResults.size
    ) {
        if (uiState.mode != SearchMode.Results ||
            uiState.isSearching ||
            uiState.isLoadingMore ||
            !uiState.hasMoreResults ||
            visibleResults.isEmpty()
        ) {
            return@LaunchedEffect
        }
        androidx.compose.runtime.snapshotFlow {
            val info = resultsListState.layoutInfo
            val total = info.totalItemsCount
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            total > 0 && (lastVisible >= total - 4 || !resultsListState.canScrollForward)
        }.distinctUntilChanged().collect { nearBottom ->
            if (nearBottom) {
                onLoadMoreResults()
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        IosShimmerGroup(
            enabled = isTabActive && uiState.isSearching && visibleResults.isEmpty()
        ) {
            LazyColumn(
                state = resultsListState,
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (isTabActive && glassConfig.cardsAndToolbarsBlurEnabled) {
                            Modifier.hazeSource(resultsHaze)
                        } else {
                            Modifier
                        }
                    )
                    .then(
                        if (captureResultsBackdrop) {
                            Modifier.layerBackdrop(resultsBackdrop)
                        } else {
                            Modifier
                        }
                    )
                    .background(canvasBackground),
                contentPadding = PaddingValues(
                    top = statusBarTop + if (usesTabletTopSearchBar) layout.activeTopNavBarClearance + 8.dp else 78.dp,
                    bottom = if (!layout.isTablet && !layout.useTopFloatingNavBar) {
                        136.dp
                    } else {
                        navBarBottom + layout.activeBottomNavBarClearance
                    }
                )
            ) {
                item(key = "search-source-filter", contentType = "search-source-filter") {
                    val accentBlue = Color(0xFF007AFF)
                    val filterBtnBg = when {
                        activeAdvancedFilterCount > 0 -> accentBlue
                        isDark -> Color(0xFF2C2C2E).copy(alpha = 0.86f)
                        else -> Color.Black.copy(alpha = 0.06f)
                    }
                    val filterBtnBorder = when {
                        activeAdvancedFilterCount > 0 -> Color.White.copy(alpha = 0.22f)
                        isDark -> Color.White.copy(alpha = 0.14f)
                        else -> Color.Black.copy(alpha = 0.08f)
                    }
                    val filterBtnTint = if (activeAdvancedFilterCount > 0) {
                        Color.White
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }

                    TabletCenteredContainer {
                        if (uiState.hasFdroidReposEnabled || uiState.archivedAppsEnabled) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = layout.horizontalPadding, vertical = 6.dp)
                                    .graphicsLayer { clip = false },
                                contentAlignment = Alignment.Center
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .widthIn(max = 568.dp)
                                        .graphicsLayer { clip = false },
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    com.ios27.appstore.ui.components.IosLiquidGlassSegmentedControl(
                                        items = activeFilters.map { it.second },
                                        selectedIndex = selectedFilterIndex,
                                        onSelectIndex = { idx ->
                                            activeFilters.getOrNull(idx)?.first?.let { targetFilter ->
                                                onSelectSourceFilter(targetFilter)
                                            }
                                        },
                                        height = 38.dp,
                                        fontSize = when {
                                            activeFilters.size >= 4 && layout.isTablet -> 13.sp
                                            activeFilters.size >= 4 -> 12.sp
                                            else -> 13.5.sp
                                        },
                                        modifier = Modifier.weight(1f)
                                    )

                                    Box(
                                        modifier = Modifier
                                            .padding(top = 3.dp, end = 3.dp)
                                            .size(38.dp)
                                            .graphicsLayer { clip = false },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(38.dp)
                                                .morphMenuAnchor(filterAnchor)
                                                .clip(CircleShape)
                                                .background(filterBtnBg)
                                                .border(0.75.dp, filterBtnBorder, CircleShape)
                                                .clickable { showFilterSheet = true },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Tune,
                                                contentDescription = stringResource(R.string.search_filters_cd),
                                                tint = filterBtnTint,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                        if (activeAdvancedFilterCount > 0) {
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .offset(x = 3.dp, y = (-3).dp)
                                                    .size(17.dp)
                                                    .clip(CircleShape)
                                                    .background(if (isDark) Color(0xFF1C1C1E) else Color.White)
                                                    .border(1.dp, accentBlue, CircleShape),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = activeAdvancedFilterCount.toString(),
                                                    color = accentBlue,
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    lineHeight = 10.sp
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = layout.horizontalPadding, vertical = 6.dp),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier
                                        .height(34.dp)
                                        .morphMenuAnchor(filterAnchor)
                                        .clip(CircleShape)
                                        .background(filterBtnBg)
                                        .border(0.75.dp, filterBtnBorder, CircleShape)
                                        .clickable { showFilterSheet = true }
                                        .padding(horizontal = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Tune,
                                        contentDescription = stringResource(R.string.search_filters_cd),
                                        tint = filterBtnTint,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = stringResource(R.string.search_filters_title),
                                        color = filterBtnTint,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    if (activeAdvancedFilterCount > 0) {
                                        Box(
                                            modifier = Modifier
                                                .size(18.dp)
                                                .clip(CircleShape)
                                                .background(Color.White),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = activeAdvancedFilterCount.toString(),
                                                color = accentBlue,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                item(key = "search-active-filter-chips", contentType = "search-active-filter-chips") {
                    AnimatedVisibility(
                        visible = activeAdvancedFilterCount > 0,
                        enter = expandVertically(
                            animationSpec = spring(dampingRatio = 0.88f, stiffness = 400f),
                            expandFrom = Alignment.Top
                        ) + fadeIn(tween(180)),
                        exit = shrinkVertically(
                            animationSpec = spring(dampingRatio = 0.90f, stiffness = 420f),
                            shrinkTowards = Alignment.Top
                        ) + fadeOut(tween(140))
                    ) {
                        val accentBlue = Color(0xFF007AFF)
                        val filters = uiState.advancedFilters
                        TabletCenteredContainer {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = layout.horizontalPadding, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (filters.sortBy != SearchSortOption.BEST_MATCH) {
                                    val sortLabel = when (filters.sortBy) {
                                        SearchSortOption.TOP_RATED -> stringResource(R.string.search_filters_sort_top_rated)
                                        SearchSortOption.MOST_POPULAR -> stringResource(R.string.search_filters_sort_most_popular)
                                        SearchSortOption.SMALLEST_SIZE -> stringResource(R.string.search_filters_sort_smallest)
                                        SearchSortOption.LOWEST_PRICE -> stringResource(R.string.search_filters_sort_lowest_price)
                                        SearchSortOption.BEST_MATCH -> ""
                                    }
                                    ActiveSearchFilterChip(
                                        label = sortLabel,
                                        accentBlue = accentBlue,
                                        onRemove = {
                                            onUpdateAdvancedFilters(filters.copy(sortBy = SearchSortOption.BEST_MATCH))
                                        }
                                    )
                                }
                                if (filters.appType != SearchAppTypeFilter.ALL) {
                                    val typeLabel = when (filters.appType) {
                                        SearchAppTypeFilter.APPS_ONLY -> stringResource(R.string.search_filters_type_apps)
                                        SearchAppTypeFilter.GAMES_ONLY -> stringResource(R.string.search_filters_type_games)
                                        SearchAppTypeFilter.ALL -> ""
                                    }
                                    ActiveSearchFilterChip(
                                        label = typeLabel,
                                        accentBlue = accentBlue,
                                        onRemove = {
                                            onUpdateAdvancedFilters(filters.copy(appType = SearchAppTypeFilter.ALL))
                                        }
                                    )
                                }
                                if (uiState.sourceFilter == SearchSourceFilter.ALL_SOURCES &&
                                    filters.hasCustomSourceSelectionInAll(
                                        hasFoss = uiState.hasFdroidReposEnabled,
                                        hasArchive = uiState.archivedAppsEnabled
                                    )
                                ) {
                                    ActiveSearchFilterChip(
                                        label = stringResource(R.string.search_filters_chip_sources),
                                        accentBlue = accentBlue,
                                        onRemove = {
                                            onUpdateAdvancedFilters(
                                                filters.copy(
                                                    includePlayInAll = true,
                                                    includeFossInAll = true,
                                                    includeArchiveInAll = true
                                                )
                                            )
                                        }
                                    )
                                }
                                if (filters.priceFilter != SearchPriceFilter.ANY) {
                                    val priceChipLabel = when (filters.priceFilter) {
                                        SearchPriceFilter.FREE -> stringResource(R.string.search_filters_free)
                                        SearchPriceFilter.PAID -> stringResource(R.string.search_filters_paid)
                                        SearchPriceFilter.ANY -> ""
                                    }
                                    ActiveSearchFilterChip(
                                        label = priceChipLabel,
                                        accentBlue = accentBlue,
                                        onRemove = {
                                            onUpdateAdvancedFilters(filters.copy(priceFilter = SearchPriceFilter.ANY))
                                        }
                                    )
                                }
                                if (filters.onSaleOnly) {
                                    ActiveSearchFilterChip(
                                        label = stringResource(R.string.search_filters_chip_on_sale),
                                        accentBlue = accentBlue,
                                        onRemove = {
                                            onUpdateAdvancedFilters(filters.copy(onSaleOnly = false))
                                        }
                                    )
                                }
                                if (filters.maxPriceStep > 0 && filters.priceFilter != SearchPriceFilter.FREE) {
                                    val usd = filters.maxPriceUsd ?: 0.0
                                    ActiveSearchFilterChip(
                                        label = "≤ ${formatUsdCeilingInActiveCurrency(usd, currencySnapshot)}",
                                        accentBlue = accentBlue,
                                        onRemove = {
                                            onUpdateAdvancedFilters(filters.copy(maxPriceStep = 0))
                                        }
                                    )
                                }
                                if (filters.noInAppPurchases) {
                                    ActiveSearchFilterChip(
                                        label = stringResource(R.string.search_filters_chip_no_iap),
                                        accentBlue = accentBlue,
                                        onRemove = {
                                            onUpdateAdvancedFilters(filters.copy(noInAppPurchases = false))
                                        }
                                    )
                                }
                                if (filters.noAds) {
                                    ActiveSearchFilterChip(
                                        label = stringResource(R.string.search_filters_no_ads),
                                        accentBlue = accentBlue,
                                        onRemove = {
                                            onUpdateAdvancedFilters(filters.copy(noAds = false))
                                        }
                                    )
                                }
                                if (filters.minRating != SearchMinRatingFilter.ANY) {
                                    val ratingChip = when (filters.minRating) {
                                        SearchMinRatingFilter.STAR_3_5 -> "3.5+ ★"
                                        SearchMinRatingFilter.STAR_4_0 -> "4.0+ ★"
                                        SearchMinRatingFilter.STAR_4_5 -> "4.5+ ★"
                                        SearchMinRatingFilter.ANY -> ""
                                    }
                                    ActiveSearchFilterChip(
                                        label = ratingChip,
                                        accentBlue = accentBlue,
                                        onRemove = {
                                            onUpdateAdvancedFilters(filters.copy(minRating = SearchMinRatingFilter.ANY))
                                        }
                                    )
                                }
                                if (filters.minDownloads != SearchMinDownloadsFilter.ANY) {
                                    val dlChip = when (filters.minDownloads) {
                                        SearchMinDownloadsFilter.K_100 -> "100K+"
                                        SearchMinDownloadsFilter.M_1 -> "1M+"
                                        SearchMinDownloadsFilter.M_10 -> "10M+"
                                        SearchMinDownloadsFilter.M_100 -> "100M+"
                                        SearchMinDownloadsFilter.ANY -> ""
                                    }
                                    ActiveSearchFilterChip(
                                        label = dlChip,
                                        accentBlue = accentBlue,
                                        onRemove = {
                                            onUpdateAdvancedFilters(filters.copy(minDownloads = SearchMinDownloadsFilter.ANY))
                                        }
                                    )
                                }
                                if (filters.ageFilter != SearchAgeFilter.ANY) {
                                    val ageChip = when (filters.ageFilter) {
                                        SearchAgeFilter.EVERYONE -> stringResource(R.string.search_filters_age_everyone)
                                        SearchAgeFilter.TEEN_12_AND_UNDER -> stringResource(R.string.search_filters_age_12_under)
                                        SearchAgeFilter.ANY -> ""
                                    }
                                    ActiveSearchFilterChip(
                                        label = ageChip,
                                        accentBlue = accentBlue,
                                        onRemove = {
                                            onUpdateAdvancedFilters(filters.copy(ageFilter = SearchAgeFilter.ANY))
                                        }
                                    )
                                }
                                if (filters.maxSizeStep > 0) {
                                    val mb = filters.maxSizeMb ?: 0L
                                    ActiveSearchFilterChip(
                                        label = "≤ ${formatMaxSizeMbLabel(mb)}",
                                        accentBlue = accentBlue,
                                        onRemove = {
                                            onUpdateAdvancedFilters(filters.copy(maxSizeStep = 0))
                                        }
                                    )
                                }
                                if (filters.installStatus != SearchInstallStatusFilter.ANY) {
                                    val statusChip = when (filters.installStatus) {
                                        SearchInstallStatusFilter.INSTALLED -> stringResource(R.string.search_filters_installed)
                                        SearchInstallStatusFilter.NOT_INSTALLED -> stringResource(R.string.search_filters_not_installed)
                                        SearchInstallStatusFilter.ANY -> ""
                                    }
                                    ActiveSearchFilterChip(
                                        label = statusChip,
                                        accentBlue = accentBlue,
                                        onRemove = {
                                            onUpdateAdvancedFilters(filters.copy(installStatus = SearchInstallStatusFilter.ANY))
                                        }
                                    )
                                }
                                if (filters.compatibleOnly) {
                                    ActiveSearchFilterChip(
                                        label = stringResource(R.string.search_filters_chip_compatible),
                                        accentBlue = accentBlue,
                                        onRemove = {
                                            onUpdateAdvancedFilters(filters.copy(compatibleOnly = false))
                                        }
                                    )
                                }

                                Text(
                                    text = stringResource(R.string.search_filters_reset),
                                    color = accentBlue,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable(onClick = onResetAdvancedFilters)
                                        .padding(horizontal = 6.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
                if (uiState.sourceFilter == SearchSourceFilter.ARCHIVE &&
                    !uiState.isSearching &&
                    visibleResults.isEmpty() &&
                    activeQuery.isBlank()
                ) {
                    item(key = "search-archive-hint", contentType = "search-archive-hint") {
                        TabletCenteredContainer(modifier = resultsTransitionModifier) {
                            Text(
                                text = stringResource(R.string.search_archive_hint),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 14.sp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = layout.horizontalPadding, vertical = 20.dp)
                            )
                        }
                    }
                }
                when {
                    uiState.isSearching && visibleResults.isEmpty() -> {
                        if (layout.isTablet) {
                            items(
                                count = 2,
                                key = { "tablet-res-skel-$it" },
                                contentType = { "tablet-res-skel" }
                            ) {
                                TabletCenteredContainer(modifier = resultsTransitionModifier) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = layout.horizontalPadding, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                                    ) {
                                        repeat(resultColumns) {
                                            TabletSearchResultShimmerCard(modifier = Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        } else {
                            items(
                                count = 3,
                                key = { "res-skel-$it" },
                                contentType = { "res-skel" }
                            ) { idx ->
                                Box(modifier = resultsTransitionModifier) {
                                    SearchResultShimmerBlock(showDivider = idx < 2, dividerColor = dividerColor)
                                }
                            }
                        }
                    }

                    !uiState.isSearching && visibleResults.isEmpty() -> {
                        item(key = "no-results", contentType = "no-results") {
                            TabletCenteredContainer(modifier = resultsTransitionModifier) {
                                if (uiState.rawResultCount > 0 && activeAdvancedFilterCount > 0) {
                                    SearchFilteredEmptyState(
                                        hiddenCount = uiState.rawResultCount,
                                        onResetFilters = onResetAdvancedFilters
                                    )
                                } else {
                                    SearchNoResultsState(query = activeQuery)
                                }
                            }
                        }
                    }

                    else -> {
                        if (layout.isTablet) {
                            items(
                                items = resultRows,
                                key = { row -> row.joinToString("|") { it.app.packageName } },
                                contentType = { "tablet-search-result-row" }
                            ) { rowItems ->
                                val rowHasScreenshots = rowItems.any { it.screenshots.isNotEmpty() }
                                TabletCenteredContainer(
                                    modifier = resultsTransitionModifier.animateItem(
                                        fadeInSpec = tween(200),
                                        fadeOutSpec = tween(150),
                                        placementSpec = spring(dampingRatio = 0.88f, stiffness = 360f)
                                    )
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = layout.horizontalPadding, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        rowItems.forEach { item ->
                                            TabletSearchResultCard(
                                                item = item,
                                                dividerColor = dividerColor,
                                                onClick = {
                                                    if (item.app.source.startsWith("archive:", ignoreCase = true)) {
                                                        com.ios27.appstore.data.remote.archive.ArchiveMetadataCache.putArchivedApp(item.app)
                                                        com.ios27.appstore.data.remote.archive.ArchiveMetadataCache.markPendingArchiveTap(item.app.packageName)
                                                    } else {
                                                        com.ios27.appstore.data.remote.archive.ArchiveMetadataCache.clearPendingArchiveTap()
                                                    }
                                                    onOpenApp(item.app)
                                                },
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .heightIn(min = if (rowHasScreenshots) 316.dp else 132.dp)
                                            )
                                        }
                                        repeat((resultColumns - rowItems.size).coerceAtLeast(0)) {
                                            Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        } else {
                            itemsIndexed(
                                items = visibleResults,
                                key = { _, item -> item.app.packageName },
                                contentType = { _, _ -> "search-result-item" }
                            ) { index, item ->
                                Box(
                                    modifier = resultsTransitionModifier.animateItem(
                                        fadeInSpec = tween(200),
                                        fadeOutSpec = tween(150),
                                        placementSpec = spring(dampingRatio = 0.88f, stiffness = 360f)
                                    )
                                ) {
                                    SearchResultBlock(
                                        item = item,
                                        showDivider = index < visibleResults.lastIndex,
                                        dividerColor = dividerColor,
                                        onClick = {
                                            if (item.app.source.startsWith("archive:", ignoreCase = true)) {
                                                com.ios27.appstore.data.remote.archive.ArchiveMetadataCache.putArchivedApp(item.app)
                                                com.ios27.appstore.data.remote.archive.ArchiveMetadataCache.markPendingArchiveTap(item.app.packageName)
                                            } else {
                                                com.ios27.appstore.data.remote.archive.ArchiveMetadataCache.clearPendingArchiveTap()
                                            }
                                            onOpenApp(item.app)
                                        }
                                    )
                                }
                            }
                        }
                        if (uiState.isLoadingMore || (!uiState.isSearching && !uiState.hasMoreResults && visibleResults.isNotEmpty())) {
                            item(key = "search-results-footer", contentType = "search-results-footer") {
                                if (uiState.isLoadingMore) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 20.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        androidx.compose.material3.CircularProgressIndicator(
                                            modifier = Modifier.size(22.dp),
                                            strokeWidth = 2.2.dp,
                                            color = Color(0xFF007AFF)
                                        )
                                    }
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 20.dp, bottom = 14.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = stringResource(R.string.search_no_more_results),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Medium,
                                            textAlign = TextAlign.Center,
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

        if (isTabActive && resultsBlurReveal.isVisible) {
            IosProgressiveStatusBarBlur(
                hazeState = resultsHaze,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .graphicsLayer { alpha = resultsBlurReveal.alpha },
                extraHeightBelowStatusBar = if (usesTabletTopSearchBar) layout.activeTopNavBarClearance + 10.dp else 80.dp,
                blurRadius = 22.dp
            )
            if (!usesTabletTopSearchBar) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(statusBarTop + 78.dp)
                        .graphicsLayer { alpha = resultsBlurReveal.alpha }
                        .background(
                            Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0.00f to canvasBackground.copy(alpha = if (isDark) 0.78f else 0.84f),
                                    0.58f to canvasBackground.copy(alpha = if (isDark) 0.36f else 0.42f),
                                    1.00f to Color.Transparent
                                )
                            )
                        )
                )
            }
        }

        if (!usesTabletTopSearchBar) {
            val resultsGlassTint = if (isDark) {
                Color(0xFF242428).copy(alpha = 0.56f)
            } else {
                Color(0xFFF3F5FA).copy(alpha = 0.72f)
            }
            LiquidGlassMetaballGroup(
                backdrop = resultsBackdrop,
                isGlassActive = isTabActive,
                mergeThreshold = 6.dp,
                spacing = 10.dp,
                blurRadius = 14.dp,
                refractionHeight = 14.dp,
                refractionAmount = 26.dp,
                surfaceColor = resultsGlassTint,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .widthIn(max = if (layout.isTablet) 640.dp else Dp.Unspecified)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(top = 8.dp, start = 16.dp, end = 16.dp)
            ) {
                RoundedPillMember(
                    key = "search_results_pill",
                    height = 44.dp,
                    draggable = false,
                    surfaceColor = resultsGlassTint,
                    blurRadius = 14.dp,
                    refractionHeight = 14.dp,
                    refractionAmount = 26.dp,
                    elevation = 10.dp,
                    modifier = Modifier.weight(1f)
                ) {
                    SearchPillRowContent(
                        query = activeQuery,
                        placeholder = stringResource(R.string.search_placeholder),
                        onBarClick = onFocusSearch,
                        onClearClick = onClearToTyping,
                        onVoiceClick = onVoiceClick
                    )
                }
                CircleMember(
                    key = "search_results_close",
                    size = 44.dp,
                    contentDescription = stringResource(R.string.search_close_search_cd),
                    surfaceColor = resultsGlassTint,
                    blurRadius = 14.dp,
                    refractionHeight = 14.dp,
                    refractionAmount = 26.dp,
                    elevation = 8.dp,
                    onClick = onCancelSearch
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(20.dp)
                    )
                }
            }
        }
    }

    com.ios27.appstore.ui.components.SearchFilterSheet(
        expanded = showFilterSheet,
        anchor = filterAnchor,
        filters = uiState.advancedFilters,
        sourceFilter = uiState.sourceFilter,
        hasFoss = uiState.hasFdroidReposEnabled,
        fossLabel = fossLabel,
        hasArchive = uiState.archivedAppsEnabled,
        archiveLabel = archiveShortLabel,
        matchedResultCount = visibleResults.size,
        isHydratingFilters = uiState.isHydratingFilters,
        onUpdateFilters = onUpdateAdvancedFilters,
        onResetFilters = onResetAdvancedFilters,
        onDismiss = { showFilterSheet = false }
    )
}

@Composable
private fun ActiveSearchFilterChip(
    label: String,
    accentBlue: Color,
    onRemove: () -> Unit
) {
    Row(
        modifier = Modifier
            .height(30.dp)
            .clip(CircleShape)
            .background(accentBlue)
            .clickable(onClick = onRemove)
            .padding(horizontal = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(
            text = label,
            color = Color.White,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
        Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(13.dp)
        )
    }
}

@Composable
private fun SearchFilteredEmptyState(
    hiddenCount: Int,
    onResetFilters: () -> Unit
) {
    val isDark = LocalAppColors.current.isDark
    val accentBlue = if (isDark) Color(0xFF0A84FF) else Color(0xFF007AFF)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 28.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.Tune,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
            modifier = Modifier.size(40.dp)
        )
        Text(
            text = stringResource(R.string.search_filters_no_matches_title),
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center
        )
        Text(
            text = stringResource(R.string.search_filters_no_matches_subtitle_fmt, hiddenCount),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 14.sp,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .height(38.dp)
                .clip(RoundedCornerShape(19.dp))
                .background(accentBlue)
                .clickable(onClick = onResetFilters)
                .padding(horizontal = 20.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.search_filters_reset_all),
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun SearchResultBlock(
    item: SearchResultItem,
    showDivider: Boolean,
    dividerColor: Color,
    onClick: () -> Unit
) {
    val isDark = LocalAppColors.current.isDark
    val borderColor = if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.08f)
    val iconUrl = remember(item.app.iconUrl) { item.app.iconUrl?.let { upgradePlayImageUrl(it, 256) } }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .appContextClickable(app = item.app, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        // Row 1: 64.dp icon + title / subtitle / 5 mini stars / count + GET pill
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(RESULT_ICON_SHAPE)
                    .border(0.5.dp, borderColor, RESULT_ICON_SHAPE)
            ) {
                CrossfadeAsyncImage(
                    url = iconUrl,
                    contentDescription = item.cleanTitle,
                    contentScale = ContentScale.Crop,
                    filterQuality = FilterQuality.High,
                    showShimmer = true,
                    targetWidth = 64.dp,
                    targetHeight = 64.dp,
                    modifier = Modifier.fillMaxSize()
                )
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.cleanTitle,
                    style = TextStyle(
                        fontFamily = IosFontFamily,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 16.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        textDirection = TextDirection.ContentOrLtr
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val isArchivedItem = com.ios27.appstore.data.remote.archive.ArchiveAppsClient
                    .isArchiveSource(item.app.source)
                val localizedSubtitle = if (
                    !isArchivedItem &&
                    item.metadataTags.firstOrNull()?.equals(item.subtitle, ignoreCase = true) == true
                ) {
                    CategoryLocalizer.localizedCategoryName(item.subtitle)
                } else {
                    item.subtitle
                }
                Text(
                    text = localizedSubtitle,
                    style = TextStyle(
                        fontFamily = IosFontFamily,
                        color = muted,
                        fontSize = 13.sp,
                        lineHeight = 17.sp,
                        textDirection = TextDirection.ContentOrLtr
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (item.rating > 0f || item.ratingCountText.isNotBlank()) {
                    Spacer(Modifier.height(3.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (item.rating > 0f) {
                            MiniStarRatingRow(rating = item.rating, tint = muted)
                        }
                        if (item.ratingCountText.isNotBlank()) {
                            if (item.rating > 0f) Spacer(Modifier.width(5.dp))
                            Text(
                                text = item.ratingCountText,
                                color = muted,
                                fontSize = 12.sp,
                                lineHeight = 14.sp,
                                style = TextStyle(fontFamily = IosFontFamily, fontFeatureSettings = "tnum"),
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.width(10.dp))

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                GetButton(app = item.app, compact = true)
                if (item.inAppPurchases) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.detail_in_app_purchases),
                        color = muted,
                        fontSize = 8.5.sp,
                        lineHeight = 10.sp,
                        maxLines = 1
                    )
                }
            }
        }

        // Row 2: Compact developer + metadata tags strip
        if (item.developerName.isNotBlank() || item.metadataTags.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (item.developerName.isNotBlank()) {
                    Icon(
                        imageVector = Icons.Outlined.Person,
                        contentDescription = null,
                        tint = muted,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = item.developerName,
                        style = TextStyle(
                            fontFamily = IosFontFamily,
                            color = muted,
                            fontSize = 12.sp,
                            lineHeight = 15.sp,
                            textDirection = TextDirection.ContentOrLtr
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 160.dp)
                    )
                }
                if (item.developerName.isNotBlank() && item.metadataTags.isNotEmpty()) {
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .width(0.75.dp)
                            .height(10.dp)
                            .background(dividerColor)
                    )
                    Spacer(Modifier.width(8.dp))
                }
                if (item.metadataTags.isNotEmpty()) {
                    val isArchivedItem = com.ios27.appstore.data.remote.archive.ArchiveAppsClient
                        .isArchiveSource(item.app.source)
                    val localizedTags = item.metadataTags.map { tag ->
                        when {
                            tag.equals("Free", ignoreCase = true) -> stringResource(R.string.common_free)
                            isArchivedItem -> tag
                            else -> CategoryLocalizer.localizedCategoryName(tag)
                        }
                    }
                    Text(
                        text = localizedTags.joinToString(" • "),
                        style = TextStyle(
                            fontFamily = IosFontFamily,
                            color = muted,
                            fontSize = 12.sp,
                            lineHeight = 15.sp,
                            textDirection = TextDirection.ContentOrLtr
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
            }
        } else if (item.screenshots.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
        }

        val hasPendingUpdate = rememberAppHasPendingUpdate(item.app)
        val originWarning = rememberAppOriginWarning(
            packageName = item.app.packageName,
            isUpdateAvailable = hasPendingUpdate
        )
        AppOriginWarningText(
            warning = originWarning,
            maxLines = 2,
            modifier = Modifier.padding(
                top = if (item.developerName.isBlank() && item.metadataTags.isEmpty() && item.screenshots.isEmpty()) 6.dp else 0.dp,
                bottom = if (item.screenshots.isNotEmpty()) 8.dp else 2.dp
            )
        )

        // Row 3: Adaptive screenshots preview (1 full-width landscape OR 3 portrait columns)
        if (item.screenshots.isNotEmpty()) {
            if (item.isLandscape) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9.2f)
                        .clip(LANDSCAPE_SHOT_SHAPE)
                        .border(0.5.dp, borderColor, LANDSCAPE_SHOT_SHAPE)
                ) {
                    CrossfadeAsyncImage(
                        url = item.screenshots.first(),
                        contentDescription = stringResource(R.string.search_item_preview_cd, item.cleanTitle),
                        contentScale = ContentScale.Crop,
                        filterQuality = FilterQuality.High,
                        showShimmer = true,
                        targetWidth = 380.dp,
                        targetHeight = 218.dp,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            } else {
                val shots = remember(item.screenshots) { item.screenshots.take(3) }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for (idx in 0 until 3) {
                        val shotUrl = shots.getOrNull(idx)
                        if (shotUrl != null) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(9f / 19f)
                                    .clip(PORTRAIT_SHOT_SHAPE)
                                    .border(0.5.dp, borderColor, PORTRAIT_SHOT_SHAPE)
                            ) {
                                CrossfadeAsyncImage(
                                    url = shotUrl,
                                    contentDescription = stringResource(R.string.search_item_screenshot_cd, item.cleanTitle, idx + 1),
                                    contentScale = ContentScale.Crop,
                                    filterQuality = FilterQuality.High,
                                    showShimmer = true,
                                    targetWidth = 140.dp,
                                    targetHeight = 295.dp,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        } else {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }

    if (showDivider) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .height(0.5.dp)
                .background(dividerColor)
        )
    }
}

@Composable
private fun MiniStarRatingRow(
    rating: Float,
    tint: Color
) {
    val clamped = rating.coerceIn(0f, 5f)
    Row(horizontalArrangement = Arrangement.spacedBy(1.dp)) {
        for (i in 0 until 5) {
            val icon = when {
                clamped >= i + 0.75f -> Icons.Rounded.Star
                clamped >= i + 0.25f -> Icons.AutoMirrored.Rounded.StarHalf
                else -> Icons.Rounded.StarBorder
            }
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(11.dp)
            )
        }
    }
}

@Composable
private fun SearchResultShimmerBlock(
    showDivider: Boolean,
    dividerColor: Color
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IosShimmerBox(modifier = Modifier.size(64.dp), shape = RESULT_ICON_SHAPE)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                IosShimmerBox(
                    modifier = Modifier
                        .fillMaxWidth(0.58f)
                        .height(16.dp),
                    shape = SEARCH_SKEL_MED_SHAPE
                )
                Spacer(Modifier.height(6.dp))
                IosShimmerBox(
                    modifier = Modifier
                        .fillMaxWidth(0.40f)
                        .height(12.dp),
                    shape = SEARCH_SKEL_SMALL_SHAPE
                )
                Spacer(Modifier.height(6.dp))
                IosShimmerBox(
                    modifier = Modifier
                        .width(88.dp)
                        .height(11.dp),
                    shape = SEARCH_SKEL_SMALL_SHAPE
                )
            }
            Spacer(Modifier.width(10.dp))
            IosShimmerBox(
                modifier = Modifier
                    .width(68.dp)
                    .height(30.dp),
                shape = CircleShape
            )
        }
        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            repeat(3) {
                IosShimmerBox(
                    modifier = Modifier
                        .weight(1f)
                        .aspectRatio(9f / 19f),
                    shape = PORTRAIT_SHOT_SHAPE
                )
            }
        }
    }
    if (showDivider) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .height(0.5.dp)
                .background(dividerColor)
        )
    }
}

@Composable
private fun TabletSearchResultCard(
    item: SearchResultItem,
    dividerColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = LocalAppColors.current.isDark
    val cardBg = if (isDark) Color(0xFF1C1C1E) else Color(0xFFF9FAFC)
    val borderColor = if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f)
    val shotBorder = if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.08f)
    val iconUrl = remember(item.app.iconUrl) { item.app.iconUrl?.let { upgradePlayImageUrl(it, 256) } }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant

    Column(
        modifier = modifier
            .iosCardShadow(
                cornerRadius = 22.dp,
                isDark = isDark,
                blurRadius = 18.dp,
                offsetY = 6.dp,
                spread = 0.dp,
                alpha = 0.10f
            )
            .clip(TABLET_RESULT_CARD_SHAPE)
            .background(cardBg)
            .border(0.6.dp, borderColor, TABLET_RESULT_CARD_SHAPE)
            .appContextClickable(app = item.app, onClick = onClick)
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .clip(ROW_SQUIRCLE_SHAPE)
                    .border(0.5.dp, shotBorder, ROW_SQUIRCLE_SHAPE)
            ) {
                CrossfadeAsyncImage(
                    url = iconUrl,
                    contentDescription = item.cleanTitle,
                    contentScale = ContentScale.Crop,
                    filterQuality = FilterQuality.High,
                    showShimmer = true,
                    targetWidth = 54.dp,
                    targetHeight = 54.dp,
                    modifier = Modifier.fillMaxSize()
                )
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.cleanTitle,
                    style = TextStyle(
                        fontFamily = IosFontFamily,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 15.5.sp,
                        lineHeight = 19.sp,
                        fontWeight = FontWeight.SemiBold,
                        textDirection = TextDirection.ContentOrLtr
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val isArchivedItem = com.ios27.appstore.data.remote.archive.ArchiveAppsClient
                    .isArchiveSource(item.app.source)
                val localizedSubtitle = if (
                    !isArchivedItem &&
                    item.metadataTags.firstOrNull()?.equals(item.subtitle, ignoreCase = true) == true
                ) {
                    CategoryLocalizer.localizedCategoryName(item.subtitle)
                } else {
                    item.subtitle
                }
                Text(
                    text = localizedSubtitle,
                    style = TextStyle(
                        fontFamily = IosFontFamily,
                        color = muted,
                        fontSize = 12.5.sp,
                        lineHeight = 16.sp,
                        textDirection = TextDirection.ContentOrLtr
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (item.rating > 0f || item.ratingCountText.isNotBlank()) {
                    Spacer(Modifier.height(3.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (item.rating > 0f) {
                            MiniStarRatingRow(rating = item.rating, tint = muted)
                        }
                        if (item.ratingCountText.isNotBlank()) {
                            if (item.rating > 0f) Spacer(Modifier.width(5.dp))
                            Text(
                                text = item.ratingCountText,
                                color = muted,
                                fontSize = 11.5.sp,
                                lineHeight = 13.sp,
                                style = TextStyle(fontFamily = IosFontFamily, fontFeatureSettings = "tnum"),
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.width(8.dp))

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                GetButton(app = item.app, compact = true)
                if (item.inAppPurchases) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.detail_in_app_purchases),
                        color = muted,
                        fontSize = 8.sp,
                        lineHeight = 10.sp,
                        maxLines = 1
                    )
                }
            }
        }

        if (item.developerName.isNotBlank() || item.metadataTags.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = if (item.screenshots.isNotEmpty()) 10.dp else 0.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (item.developerName.isNotBlank()) {
                    Icon(
                        imageVector = Icons.Outlined.Person,
                        contentDescription = null,
                        tint = muted,
                        modifier = Modifier.size(12.5.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = item.developerName,
                        style = TextStyle(
                            fontFamily = IosFontFamily,
                            color = muted,
                            fontSize = 11.5.sp,
                            lineHeight = 14.sp,
                            textDirection = TextDirection.ContentOrLtr
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 140.dp)
                    )
                }
                if (item.developerName.isNotBlank() && item.metadataTags.isNotEmpty()) {
                    Spacer(Modifier.width(7.dp))
                    Box(
                        modifier = Modifier
                            .width(0.75.dp)
                            .height(10.dp)
                            .background(dividerColor)
                    )
                    Spacer(Modifier.width(7.dp))
                }
                if (item.metadataTags.isNotEmpty()) {
                    val isArchivedItem = com.ios27.appstore.data.remote.archive.ArchiveAppsClient
                        .isArchiveSource(item.app.source)
                    val localizedTags = item.metadataTags.map { tag ->
                        when {
                            tag.equals("Free", ignoreCase = true) -> stringResource(R.string.common_free)
                            isArchivedItem -> tag
                            else -> CategoryLocalizer.localizedCategoryName(tag)
                        }
                    }
                    Text(
                        text = localizedTags.joinToString(" • "),
                        style = TextStyle(
                            fontFamily = IosFontFamily,
                            color = muted,
                            fontSize = 11.5.sp,
                            lineHeight = 14.sp,
                            textDirection = TextDirection.ContentOrLtr
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
            }
        } else if (item.screenshots.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
        }

        val tabletHasPendingUpdate = rememberAppHasPendingUpdate(item.app)
        val tabletOriginWarning = rememberAppOriginWarning(
            packageName = item.app.packageName,
            isUpdateAvailable = tabletHasPendingUpdate
        )
        AppOriginWarningText(
            warning = tabletOriginWarning,
            maxLines = 2,
            modifier = Modifier.padding(
                top = if (item.developerName.isBlank() && item.metadataTags.isEmpty() && item.screenshots.isEmpty()) 6.dp else 0.dp,
                bottom = if (item.screenshots.isNotEmpty()) 8.dp else 2.dp
            )
        )

        if (item.screenshots.isNotEmpty()) {
            if (item.isLandscape) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(176.dp)
                        .clip(LANDSCAPE_SHOT_SHAPE)
                        .border(0.5.dp, shotBorder, LANDSCAPE_SHOT_SHAPE)
                ) {
                    CrossfadeAsyncImage(
                        url = item.screenshots.first(),
                        contentDescription = stringResource(R.string.search_item_preview_cd, item.cleanTitle),
                        contentScale = ContentScale.Crop,
                        filterQuality = FilterQuality.High,
                        showShimmer = true,
                        targetWidth = 360.dp,
                        targetHeight = 176.dp,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            } else {
                val shots = remember(item.screenshots) { item.screenshots.take(3) }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for (idx in 0 until 3) {
                        val shotUrl = shots.getOrNull(idx)
                        if (shotUrl != null) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(176.dp)
                                    .clip(PORTRAIT_SHOT_SHAPE)
                                    .border(0.5.dp, shotBorder, PORTRAIT_SHOT_SHAPE)
                            ) {
                                CrossfadeAsyncImage(
                                    url = shotUrl,
                                    contentDescription = stringResource(
                                        R.string.search_item_screenshot_cd,
                                        item.cleanTitle,
                                        idx + 1
                                    ),
                                    contentScale = ContentScale.Crop,
                                    filterQuality = FilterQuality.High,
                                    showShimmer = true,
                                    targetWidth = 120.dp,
                                    targetHeight = 176.dp,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        } else {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TabletSearchResultShimmerCard(
    modifier: Modifier = Modifier
) {
    val isDark = LocalAppColors.current.isDark
    val cardBg = if (isDark) Color(0xFF1C1C1E) else Color(0xFFF9FAFC)
    val borderColor = if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f)

    Column(
        modifier = modifier
            .clip(TABLET_RESULT_CARD_SHAPE)
            .background(cardBg)
            .border(0.6.dp, borderColor, TABLET_RESULT_CARD_SHAPE)
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IosShimmerBox(modifier = Modifier.size(54.dp), shape = ROW_SQUIRCLE_SHAPE)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                IosShimmerBox(
                    modifier = Modifier
                        .fillMaxWidth(0.62f)
                        .height(15.dp),
                    shape = SEARCH_SKEL_MED_SHAPE
                )
                Spacer(Modifier.height(6.dp))
                IosShimmerBox(
                    modifier = Modifier
                        .fillMaxWidth(0.42f)
                        .height(12.dp),
                    shape = SEARCH_SKEL_SMALL_SHAPE
                )
                Spacer(Modifier.height(6.dp))
                IosShimmerBox(
                    modifier = Modifier
                        .width(78.dp)
                        .height(11.dp),
                    shape = SEARCH_SKEL_SMALL_SHAPE
                )
            }
            Spacer(Modifier.width(8.dp))
            IosShimmerBox(
                modifier = Modifier
                    .width(64.dp)
                    .height(28.dp),
                shape = CircleShape
            )
        }
        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            repeat(3) {
                IosShimmerBox(
                    modifier = Modifier
                        .weight(1f)
                        .height(176.dp),
                    shape = PORTRAIT_SHOT_SHAPE
                )
            }
        }
    }
}

@Composable
private fun SearchNoResultsState(query: String) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 72.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = muted.copy(alpha = 0.65f),
            modifier = Modifier.size(40.dp)
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.search_no_results),
            style = AppTypography.title3.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = if (query.isBlank()) stringResource(R.string.search_no_results_hint)
            else stringResource(R.string.search_no_matches_fmt, query),
            style = AppTypography.subheadline.copy(textDirection = TextDirection.ContentOrLtr),
            color = muted,
            textAlign = TextAlign.Center
        )
    }
}

/* -------------------------------------------------------------------------- *
 * State E — Browse Tile / Suggested Drill-Down (Unified Liquid Glass List)
 * -------------------------------------------------------------------------- */

@Composable
private fun SearchDrillDownContent(
    tile: SearchBrowseTile?,
    apps: List<AppInfo>,
    isLoading: Boolean,
    isTabActive: Boolean,
    onBack: () -> Unit,
    onOpenApp: (AppInfo) -> Unit
) {
    val layout = LocalAppWindowLayout.current
    IosCategoryListScreen(
        title = tile?.let { StoreCopyLocalizer.localizedBrowseTileTitle(it.id, it.title) }.orEmpty(),
        apps = apps,
        isLoading = isLoading,
        isRanked = tile?.isRankedChart == true,
        hasMore = false,
        emptyMessage = stringResource(R.string.search_no_apps_category),
        isTabActive = isTabActive,
        showBackChrome = !layout.useTopFloatingNavBar,
        onBack = onBack,
        onOpenApp = onOpenApp
    )
}

/* -------------------------------------------------------------------------- *
 * Kyant0 Liquid Glass Search Pills
 * -------------------------------------------------------------------------- */

@Composable
private fun LiquidGlassSearchPill(
    query: String,
    placeholder: String,
    backdrop: Backdrop,
    isTabActive: Boolean,
    onBarClick: () -> Unit,
    onClearClick: () -> Unit,
    onVoiceClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val buttonsStyle = LocalLiquidGlassConfig.current.buttonsAndPillsStyle
    val isDark = LocalAppColors.current.isDark
    val surfaceColor = if (isDark) {
        Color(0xFF1C1C1E).copy(alpha = 0.24f)
    } else {
        Color.White.copy(alpha = 0.28f)
    }
    val frostedSurfaceColor = if (isDark) {
        Color(0xFF1C1C1E).copy(alpha = 0.62f)
    } else {
        Color.White.copy(alpha = 0.68f)
    }
    val solidSurfaceColor = if (isDark) Color(0xFF2C2C2E) else Color.White
    val solidBorderColor = if (isDark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.10f)
    val topSheenBrush = remember(isDark) {
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = if (isDark) 0.11f else 0.24f),
                Color.Transparent
            )
        )
    }
    val rimBrush = remember(isDark) {
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = if (isDark) 0.42f else 0.92f),
                Color.White.copy(alpha = if (isDark) 0.10f else 0.26f)
            )
        )
    }

    Box(
        modifier = modifier
            .height(44.dp)
            .shadow(
                elevation = 10.dp,
                shape = CircleShape,
                clip = false,
                ambientColor = Color.Black.copy(alpha = if (isDark) 0.30f else 0.14f),
                spotColor = Color.Black.copy(alpha = if (isDark) 0.30f else 0.14f)
            )
            .clip(CircleShape)
    ) {
        when {
            buttonsStyle == GlassSurfaceStyle.SOLID -> {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(solidSurfaceColor)
                )
            }

            isTabActive && buttonsStyle == GlassSurfaceStyle.FROSTED -> {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .drawBackdrop(
                            backdrop = backdrop,
                            shape = { CircleShape },
                            effects = {
                                vibrancy()
                                blur(8.dp.toPx())
                            },
                            highlight = { null },
                            shadow = { null },
                            onDrawSurface = {
                                drawRect(frostedSurfaceColor)
                                drawRect(topSheenBrush)
                            }
                        )
                )
            }

            isTabActive -> {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .drawBackdrop(
                            backdrop = backdrop,
                            shape = { CircleShape },
                            effects = {
                                vibrancy()
                                blur(2.5.dp.toPx())
                                lens(
                                    refractionHeight = 14.dp.toPx(),
                                    refractionAmount = 26.dp.toPx(),
                                    depthEffect = true,
                                    chromaticAberration = true
                                )
                            },
                            highlight = { null },
                            shadow = { null },
                            onDrawSurface = {
                                drawRect(surfaceColor)
                                drawRect(topSheenBrush)
                            }
                        )
                )
            }

            else -> {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(surfaceColor)
                        .background(topSheenBrush)
                )
            }
        }
        if (buttonsStyle == GlassSurfaceStyle.SOLID) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .border(width = 0.75.dp, color = solidBorderColor, shape = CircleShape)
            )
        } else {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .border(width = 1.dp, brush = rimBrush, shape = CircleShape)
            )
        }
        SearchPillRowContent(
            query = query,
            placeholder = placeholder,
            onBarClick = onBarClick,
            onClearClick = onClearClick,
            onVoiceClick = onVoiceClick
        )
    }
}

@Composable
private fun SearchPillRowContent(
    query: String,
    placeholder: String,
    onBarClick: () -> Unit,
    onClearClick: () -> Unit,
    onVoiceClick: () -> Unit
) {
    val isDark = LocalAppColors.current.isDark
    val onSurface = MaterialTheme.colorScheme.onSurface
    val muted = MaterialTheme.colorScheme.onSurfaceVariant

    Row(
        modifier = Modifier
            .fillMaxSize()
            .clickable(onClick = onBarClick)
            .padding(start = 14.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = if (query.isNotEmpty()) onSurface else muted,
            modifier = Modifier.size(19.dp)
        )
        Spacer(Modifier.width(9.dp))
        Text(
            text = query.ifEmpty { placeholder },
            style = TextStyle(
                fontFamily = IosFontFamily,
                color = if (query.isNotEmpty()) onSurface else muted,
                fontSize = 16.sp,
                fontWeight = if (query.isNotEmpty()) FontWeight.Medium else FontWeight.Normal,
                textDirection = TextDirection.ContentOrLtr
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (query.isNotEmpty()) {
            Spacer(Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(if (isDark) Color.White.copy(0.24f) else Color.Black.copy(0.20f))
                    .clickable(onClick = onClearClick),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.search_clear_search_cd),
                    tint = Color.White,
                    modifier = Modifier.size(13.dp)
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onVoiceClick),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Mic,
                    contentDescription = stringResource(R.string.search_voice_cd),
                    tint = muted,
                    modifier = Modifier.size(19.dp)
                )
            }
        }
    }
}

@Composable
private fun EditableSearchPillContent(
    query: String,
    onQueryChange: (String) -> Unit,
    onClearClick: () -> Unit,
    onVoiceClick: () -> Unit,
    onImeSearch: () -> Unit,
    focusRequester: FocusRequester
) {
    val isDark = LocalAppColors.current.isDark
    val colors = LocalAppColors.current
    val onSurface = MaterialTheme.colorScheme.onSurface
    val muted = MaterialTheme.colorScheme.onSurfaceVariant

    var textFieldState by remember {
        mutableStateOf(TextFieldValue(text = query, selection = TextRange(query.length)))
    }
    val activeFieldValue = if (textFieldState.text == query) {
        textFieldState
    } else {
        TextFieldValue(text = query, selection = TextRange(query.length))
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 14.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = muted,
            modifier = Modifier.size(19.dp)
        )
        Spacer(Modifier.width(9.dp))
        BasicTextField(
            value = activeFieldValue,
            onValueChange = { next ->
                textFieldState = next
                if (next.text != query) {
                    onQueryChange(next.text)
                }
            },
            modifier = Modifier
                .weight(1f)
                .focusRequester(focusRequester),
            singleLine = true,
            cursorBrush = SolidColor(colors.blue),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onImeSearch() }),
            textStyle = TextStyle(
                fontFamily = IosFontFamily,
                color = onSurface,
                fontSize = 16.sp,
                fontWeight = FontWeight.Normal,
                textDirection = TextDirection.ContentOrLtr
            ),
            decorationBox = { inner ->
                if (query.isEmpty()) {
                    Text(
                        text = stringResource(R.string.search_placeholder),
                        color = muted,
                        fontSize = 15.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                inner()
            }
        )
        if (query.isNotEmpty()) {
            Spacer(Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(if (isDark) Color.White.copy(0.24f) else Color.Black.copy(0.22f))
                    .clickable(onClick = onClearClick),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.search_clear_query_cd),
                    tint = Color.White,
                    modifier = Modifier.size(13.dp)
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onVoiceClick),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Mic,
                    contentDescription = stringResource(R.string.search_voice_cd),
                    tint = muted,
                    modifier = Modifier.size(19.dp)
                )
            }
        }
    }
}

private tailrec fun Context.findSearchActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findSearchActivity()
    else -> null
}
