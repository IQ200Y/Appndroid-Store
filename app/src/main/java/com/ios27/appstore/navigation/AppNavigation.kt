package com.ios27.appstore.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import com.ios27.appstore.ui.components.morphMenuAnchor
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import android.provider.Settings
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.google.gson.Gson
import com.ios27.appstore.R
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.EditorialStory
import com.ios27.appstore.data.repository.AppRepository
import com.ios27.appstore.data.repository.UpdatesRepository
import com.ios27.appstore.data.settings.DownloadNetworkMode
import com.ios27.appstore.data.settings.SettingsRepository
import com.ios27.appstore.data.updates.StoreSelfUpdateManager
import com.ios27.appstore.installer.root.InstallManager
import com.ios27.appstore.ui.components.AccountSettingsSheet
import com.ios27.appstore.ui.components.AvailableUpdatesSheet
import com.ios27.appstore.ui.components.GitHubTrackedAppsSheet
import com.ios27.appstore.ui.components.InstalledAppsSheet
import com.ios27.appstore.ui.components.IosLiquidGlassMorphMenu
import com.ios27.appstore.ui.components.IosLiquidGlassMorphMenuHost
import com.ios27.appstore.ui.components.LiquidGlassNavigationBar
import com.ios27.appstore.ui.components.LocalIosMorphMenuController
import com.ios27.appstore.ui.components.LocalNavAnimatedVisibilityScope
import com.ios27.appstore.data.settings.LocalBatterySaverState
import com.ios27.appstore.ui.components.AppContextMenuController
import com.ios27.appstore.ui.components.AppContextMenuHost
import com.ios27.appstore.ui.components.LocalAppContextMenuController
import com.ios27.appstore.ui.components.LocalSharedTransitionScope
import com.ios27.appstore.ui.components.LocalTabActive
import com.ios27.appstore.ui.components.LocalTabletChromeState
import com.ios27.appstore.ui.components.LocalUserAvatarModel
import com.ios27.appstore.ui.components.TabletChromeState
import com.ios27.appstore.ui.components.TabletDetailFloatingActionPill
import com.ios27.appstore.ui.components.TabletTopNavigationBar
import com.ios27.appstore.ui.components.rememberIosMorphMenuController
import com.ios27.appstore.ui.theme.LocalAppColors
import com.ios27.appstore.ui.theme.LocalAppWindowLayout
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import com.ios27.appstore.ui.screens.AppDetailScreen
import com.ios27.appstore.ui.screens.AppsScreen
import com.ios27.appstore.ui.screens.ArcadePerkDetailScreen
import com.ios27.appstore.ui.screens.ArcadePerkDetailSeed
import com.ios27.appstore.ui.screens.ArcadePerkNavigationState
import com.ios27.appstore.ui.screens.ArcadeScreen
import com.ios27.appstore.ui.screens.ArcadeSeeAllNavigationState
import com.ios27.appstore.ui.screens.ArcadeSeeAllScreen
import com.ios27.appstore.ui.screens.ArticleScreen
import com.ios27.appstore.ui.screens.DeveloperPortfolioScreen
import com.ios27.appstore.ui.screens.GamesEditorialDetailScreen
import com.ios27.appstore.ui.screens.GamesEditorialDetailSeed
import com.ios27.appstore.ui.screens.GamesEditorialNavigationState
import com.ios27.appstore.ui.screens.GamesScreen
import com.ios27.appstore.ui.screens.SearchScreen
import com.ios27.appstore.ui.screens.ShelfScreen
import com.ios27.appstore.ui.screens.TodayScreen
import com.ios27.appstore.ui.screens.TodayShelfCardUiModel
import com.ios27.appstore.ui.screens.TodayStoryDetailScreen
import com.ios27.appstore.ui.screens.TodayStoryNavigationState
import com.ios27.appstore.ui.shaders.GlassContentTone
import com.ios27.appstore.ui.shaders.LiquidGlassBackdrop
import com.ios27.appstore.ui.shaders.LocalGlassContentTone
import com.ios27.appstore.ui.shaders.LocalGlassScrollVelocity
import com.ios27.appstore.ui.shaders.LocalHazeState
import com.ios27.appstore.ui.shaders.frostedGlass
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.border
import androidx.compose.material.icons.rounded.ArrowDownward
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Fixed route table shared with the rest of the app. */
private val IosNavEasing = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)

object Routes {
    const val TODAY = "today"
    const val GAMES = "games"
    const val APPS = "apps"
    const val ARCADE = "arcade"
    const val DETAIL = "detail/{packageName}"
    fun detail(pkg: String) = "detail/$pkg"
    const val ARTICLE = "article"   // story is passed via a saved-state JSON string; see AppNavigation
    const val TODAY_STORY = "today_story"
    const val GAMES_EDITORIAL = "games_editorial"
    const val ARCADE_SEE_ALL = "arcade_see_all"
    const val ARCADE_PERK_DETAIL = "arcade_perk_detail"
    const val SHELF = "shelf/{feedKey}"
    fun shelf(feedKey: String) = "shelf/${android.net.Uri.encode(feedKey)}"
    const val DEVELOPER = "developer/{developer}"
    fun developer(name: String) = "developer/${android.net.Uri.encode(name)}"
}

/**
 * Small holder that drives the floating tab bar's collapsed state.
 *
 * The screen contract does not expose a scroll callback, so the bar is driven
 * by a nested-scroll connection installed on the haze/backdrop container: a
 * downward drag (finger up / content scrolling down) collapses the capsule, an
 * upward drag expands it. Screens that already own a lazy list need no changes
 * — their nested scroll deltas reach this connection automatically. Screens
 * that use a custom scroll surface may additionally call [onScrollDelta].
 * The bar is always expanded by default and after a tab switch.
 */
object TabBarScrollController {
    private val _collapsed = MutableStateFlow(false)
    val collapsed: StateFlow<Boolean> = _collapsed.asStateFlow()

    /** Negative [dy] = content scrolling down -> collapse; positive -> expand. */
    fun onScrollDelta(dy: Float) {
        if (dy <= -SCROLL_EPSILON) _collapsed.value = true
        else if (dy >= SCROLL_EPSILON) _collapsed.value = false
    }

    fun reset() {
        if (_collapsed.value) _collapsed.value = false
    }

    private const val SCROLL_EPSILON = 6f
}

/**
 * Root navigation graph.
 *
 * Layout is "Scaffold-like": a sibling haze host records a live, drifting
 * backdrop ([LiquidGlassBackdrop]); the active tab screen, the floating Liquid
 * Glass tab bar and the search / account overlays are drawn on top. Glass
 * surfaces read the host via [LocalHazeState] and sample that live backdrop.
 * (Haze 1.1.1 forbids nesting a hazeChild inside its own haze host, so the
 * screens themselves cannot be the recorded backdrop without crashing.)
 *
 * A single [SharedTransitionLayout] wraps the whole graph; each destination
 * publishes both W5 composition locals so HeroCard / AppDetail / Article shared
 * elements match inside that one scope.
 *
 * @param initialDetailPackage package to open on first composition (deep link).
 * @param deepLinkVersion bumped by MainActivity on every new deep-link intent
 *   so a repeated link for the same package is still honoured. Both extra
 *   parameters have defaults, so the contract form `AppNavigation(repository)`
 *   remains source compatible.
 */
@OptIn(ExperimentalHazeApi::class, ExperimentalSharedTransitionApi::class)
@Composable
fun AppNavigation(
    repository: AppRepository,
    initialDetailPackage: String? = null,
    deepLinkVersion: Long = 0L,
    initialSearchQuery: String? = null,
    searchDeepLinkVersion: Long = 0L,
    openUpdatesSheetVersion: Long = 0L,
) {
    val hazeState = rememberHazeState()
    // Live pixels of the scrolling screens, captured once here and shared with
    // the bottom bar so its Backdrop lens refracts the actual app cards behind it.
    val screenBackdrop = rememberLayerBackdrop()
    val context = LocalContext.current
    val batterySaverState = LocalBatterySaverState.current
    // Respect the system animator duration scale (Reduce Motion) and Battery Saver reduceAnimations toggle.
    val systemAnimatorEnabled = remember {
        val scale = runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            )
        }.getOrDefault(1f)
        scale != 0f
    }
    val animatorEnabled = systemAnimatorEnabled && !batterySaverState.shouldReduceAnimations
    val navEnterMs = if (animatorEnabled) 300 else 0
    val navPopMs = if (animatorEnabled) 280 else 0
    val articleFadeInMs = if (animatorEnabled) 220 else 0
    val articleFadeOutMs = if (animatorEnabled) 160 else 0

    val iosEnterTransition: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition =
        remember(navEnterMs) {
            { slideInHorizontally(animationSpec = tween(navEnterMs, easing = IosNavEasing)) { it } }
        }
    val iosExitTransition: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition =
        remember(navEnterMs) {
            { slideOutHorizontally(animationSpec = tween(navEnterMs, easing = IosNavEasing)) { -it / 4 } }
        }
    val iosPopEnterTransition: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition =
        remember(navPopMs) {
            { slideInHorizontally(animationSpec = tween(navPopMs, easing = IosNavEasing)) { -it / 4 } }
        }
    val iosPopExitTransition: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition =
        remember(navPopMs) {
            { slideOutHorizontally(animationSpec = tween(navPopMs, easing = IosNavEasing)) { it } }
        }
    val iosPredictivePopEnterTransition:
        AnimatedContentTransitionScope<NavBackStackEntry>.(Int) -> EnterTransition =
        remember(navPopMs) {
            { _ -> slideInHorizontally(animationSpec = tween(navPopMs, easing = IosNavEasing)) { -it / 4 } }
        }
    val iosPredictivePopExitTransition:
        AnimatedContentTransitionScope<NavBackStackEntry>.(Int) -> ExitTransition =
        remember(navPopMs) {
            { _ -> slideOutHorizontally(animationSpec = tween(navPopMs, easing = IosNavEasing)) { it } }
        }
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var mountedTabsMask by rememberSaveable { mutableIntStateOf(1 shl 0) }
    LaunchedEffect(selectedTab) {
        mountedTabsMask = mountedTabsMask or (1 shl selectedTab.coerceIn(0, 4))
        com.ios27.appstore.data.repository.BackgroundTabPrefetchCoordinator.onActiveTabChanged(
            selectedTab.coerceIn(0, 4)
        )
    }

    var showAccount by rememberSaveable { mutableStateOf(false) }
    var renderAccountSheet by remember { mutableStateOf(showAccount) }
    LaunchedEffect(showAccount) {
        if (showAccount) renderAccountSheet = true
    }
    LaunchedEffect(renderAccountSheet, showAccount) {
        if (renderAccountSheet && !showAccount) {
            delay(600L)
            if (!showAccount) renderAccountSheet = false
        }
    }

    var showInstalledSheet by rememberSaveable { mutableStateOf(false) }
    var renderInstalledSheet by remember { mutableStateOf(showInstalledSheet) }
    LaunchedEffect(showInstalledSheet) {
        if (showInstalledSheet) renderInstalledSheet = true
    }
    LaunchedEffect(renderInstalledSheet, showInstalledSheet) {
        if (renderInstalledSheet && !showInstalledSheet) {
            delay(600L)
            if (!showInstalledSheet) renderInstalledSheet = false
        }
    }

    var showUpdatesSheet by rememberSaveable { mutableStateOf(false) }
    var renderUpdatesSheet by remember { mutableStateOf(showUpdatesSheet) }
    LaunchedEffect(showUpdatesSheet) {
        if (showUpdatesSheet) renderUpdatesSheet = true
    }
    LaunchedEffect(renderUpdatesSheet, showUpdatesSheet) {
        if (renderUpdatesSheet && !showUpdatesSheet) {
            delay(600L)
            if (!showUpdatesSheet) renderUpdatesSheet = false
        }
    }

    var showGitHubSheet by rememberSaveable { mutableStateOf(false) }
    var renderGitHubSheet by remember { mutableStateOf(showGitHubSheet) }
    LaunchedEffect(showGitHubSheet) {
        if (showGitHubSheet) renderGitHubSheet = true
    }
    LaunchedEffect(renderGitHubSheet, showGitHubSheet) {
        if (renderGitHubSheet && !showGitHubSheet) {
            delay(600L)
            if (!showGitHubSheet) renderGitHubSheet = false
        }
    }

    val areOverlaysOpen = showAccount || showInstalledSheet || showUpdatesSheet || showGitHubSheet
    val updatesState = remember { mutableStateOf<List<AppInfo>>(emptyList()) }
    val avatarModel by SettingsRepository.avatarModelFlow.collectAsState()
    val effectiveGlass = LocalLiquidGlassConfig.current
    val needsNavBackdrop = effectiveGlass.needsNavBarScreenBackdrop

    // EditorialStory is not Parcelable: it is stored as JSON in saved state so
    // that the article route survives rotation and can be popped gracefully if
    // the state cannot be restored.
    var storyJson by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedStory = remember(storyJson) {
        storyJson?.let { json ->
            runCatching { Gson().fromJson(json, EditorialStory::class.java) }.getOrNull()
        }
    }

    val tabStateHolder = rememberSaveableStateHolder()

    // Live scroll velocity drives the glass refraction: decay runs only while
    // non-zero after an actual scroll, avoiding an idle 50ms coroutine loop.
    val glassVelocity = remember { mutableStateOf(0f) }
    val velocityScope = rememberCoroutineScope()
    var velocityDecayJob by remember { mutableStateOf<Job?>(null) }
    val nestedScrollConnection = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                TabBarScrollController.onScrollDelta(consumed.y)
                val next = (consumed.y / 70f).coerceIn(-1f, 1f)
                if (abs(next) > 0.005f) {
                    glassVelocity.value = next
                    if (velocityDecayJob?.isActive != true) {
                        velocityDecayJob = velocityScope.launch {
                            while (abs(glassVelocity.value) > 0.005f) {
                                delay(50)
                                glassVelocity.value *= 0.82f
                            }
                            glassVelocity.value = 0f
                        }
                    }
                }
                return Offset.Zero
            }
        }
    }

    val currentRouteState = rememberUpdatedState(currentRoute)
    val selectTabCallback: (Int) -> Unit = remember(navController) {
        { index ->
            val target = index.coerceIn(0, 4)
            mountedTabsMask = mountedTabsMask or (1 shl target)
            if (selectedTab != target) {
                selectedTab = target
            }
            TabBarScrollController.reset()
            val route = currentRouteState.value
            if (route != null && route != Routes.TODAY) {
                navController.popBackStack(Routes.TODAY, inclusive = false)
            }
        }
    }

    fun openStory(story: EditorialStory) {
        storyJson = runCatching { Gson().toJson(story) }.getOrNull()
        navController.navigate(Routes.ARTICLE)
    }

    fun openShelf(feedKey: String) {
        navController.navigate(Routes.shelf(feedKey))
    }

    val openAppDetail: (AppInfo) -> Unit = remember(navController, repository) {
        { app ->
            runCatching {
                repository.seedPreviewCache(app)
                navController.navigate(Routes.detail(app.packageName))
            }
        }
    }
    val openStoryCallback: (EditorialStory) -> Unit = remember(navController) { ::openStory }
    val openShelfCallback: (String) -> Unit = remember(navController) { ::openShelf }
    val openAccountCallback: () -> Unit = remember { { showAccount = true } }
    val openInstalledAppsCallback: () -> Unit = remember { { showInstalledSheet = true } }
    val openAvailableUpdatesCallback: () -> Unit = remember { { showUpdatesSheet = true } }
    val openGitHubAppsCallback: () -> Unit = remember { { showGitHubSheet = true } }
    val popBackStackCallback: () -> Unit = remember(navController) { { navController.popBackStack() } }
    val openDeveloperCallback: (String) -> Unit = remember(navController) {
        { name -> navController.navigate(Routes.developer(name)) }
    }

    // Seed a detail route from a market://, play.google.com, or notification deep link.
    LaunchedEffect(initialDetailPackage, deepLinkVersion) {
        val pkg = initialDetailPackage
        if (!pkg.isNullOrBlank()) {
            showAccount = false
            showInstalledSheet = false
            showUpdatesSheet = false
            showGitHubSheet = false
            runCatching {
                navController.navigate(Routes.detail(pkg)) {
                    launchSingleTop = true
                    restoreState = true
                }
            }
        }
    }

    var handledSearchDeepLinkVersion by rememberSaveable { mutableLongStateOf(0L) }
    LaunchedEffect(initialSearchQuery, searchDeepLinkVersion) {
        val q = initialSearchQuery
        if (!q.isNullOrBlank() && searchDeepLinkVersion > 0L && searchDeepLinkVersion != handledSearchDeepLinkVersion) {
            handledSearchDeepLinkVersion = searchDeepLinkVersion
            showAccount = false
            showInstalledSheet = false
            showUpdatesSheet = false
            showGitHubSheet = false
            if (currentRoute != Routes.TODAY) {
                runCatching { navController.popBackStack(Routes.TODAY, inclusive = false) }
            }
            selectTabCallback(4)
        }
    }

    var handledUpdatesSheetVersion by rememberSaveable { mutableLongStateOf(0L) }
    LaunchedEffect(openUpdatesSheetVersion) {
        if (openUpdatesSheetVersion > 0L && openUpdatesSheetVersion != handledUpdatesSheetVersion) {
            handledUpdatesSheetVersion = openUpdatesSheetVersion
            showAccount = false
            showInstalledSheet = false
            showUpdatesSheet = true
        }
    }

    LaunchedEffect(repository) {
        updatesState.value = runCatching { repository.getAvailableUpdates() }.getOrDefault(emptyList())
    }

    LaunchedEffect(showAccount) {
        if (showAccount) {
            updatesState.value = runCatching { repository.getAvailableUpdates() }.getOrDefault(emptyList())
        }
    }

    val isTabDestination = currentRoute == null ||
        currentRoute == Routes.TODAY ||
        currentRoute == Routes.GAMES ||
        currentRoute == Routes.APPS ||
        currentRoute == Routes.ARCADE

    BackHandler(enabled = isTabDestination && !areOverlaysOpen && selectedTab != 0) {
        selectTabCallback(0)
    }

    // Haze root: W4's liquidGlass children read LocalHazeState and become real
    // hazeChild modifiers sampling the live content of this container.
    val layout = LocalAppWindowLayout.current
    val tabletChromeState = remember { TabletChromeState() }
    var isPhoneSearchActive by remember { mutableStateOf(false) }
    val phoneSearchActiveChangedCallback: (Boolean) -> Unit = remember {
        { isPhoneSearchActive = it }
    }
    val appContextMenuController = remember { AppContextMenuController() }
    val activeDownloadsDockState = remember { com.ios27.appstore.ui.components.ActiveDownloadsDockState() }
    LaunchedEffect(selectedTab) {
        activeDownloadsDockState.activeTabIndex = selectedTab
    }
    CompositionLocalProvider(
        LocalHazeState provides if (effectiveGlass.needsScreenHazeSource) hazeState else null,
        LocalUserAvatarModel provides avatarModel,
        LocalTabletChromeState provides tabletChromeState,
        LocalAppContextMenuController provides appContextMenuController,
        com.ios27.appstore.ui.components.LocalActiveDownloadsDockState provides activeDownloadsDockState
    ) {
        SharedTransitionLayout {
            // Also publish the shared scope outside the graph so overlay
            // surfaces (search / account) can opt into shared elements.
            CompositionLocalProvider(LocalSharedTransitionScope provides this@SharedTransitionLayout) {
                CompositionLocalProvider(LocalGlassScrollVelocity provides glassVelocity) {
                    val navMorphController = rememberIosMorphMenuController()
                    val activeNotification by com.ios27.appstore.ui.components.LiquidGlassNotificationManager.current.collectAsState()
                    val storeUpdateState by StoreSelfUpdateManager.state.collectAsState()
                    val isOnSearchTab = isTabDestination && selectedTab == 4
                    val hideDetailTopChrome = currentRoute == Routes.DETAIL && tabletChromeState.detailIsOverlayActive
                    val isFullScreenEditorialRoute = currentRoute == Routes.TODAY_STORY ||
                        currentRoute == Routes.GAMES_EDITORIAL ||
                        currentRoute == Routes.ARCADE_SEE_ALL ||
                        currentRoute == Routes.ARCADE_PERK_DETAIL ||
                        currentRoute == Routes.ARTICLE
                    val hideTopChrome = hideDetailTopChrome || isFullScreenEditorialRoute
                    val showPersistentStoreUpdatePill = storeUpdateState.availableRelease != null &&
                        !storeUpdateState.isCardVisible &&
                        !areOverlaysOpen &&
                        !hideTopChrome &&
                        !isOnSearchTab &&
                        (!storeUpdateState.isPillDismissedForSession || storeUpdateState.isActiveTransfer)
                    val isNotificationVisible = activeNotification != null ||
                        showPersistentStoreUpdatePill ||
                        storeUpdateState.isCardVisible
                    var activeDownloadsTopCenterOccupied by remember { mutableStateOf(false) }
                    val hidePhoneTopBarForSearch = !layout.isTablet && selectedTab == 4 && isPhoneSearchActive
                    val showTopBarChrome = if (layout.useTopFloatingNavBar) {
                        !hideTopChrome && (layout.isTablet || (isTabDestination && !hidePhoneTopBarForSearch))
                    } else {
                        layout.isTablet && !isTabDestination && !hideTopChrome
                    }
                    val showBottomTabBar = !layout.useTopFloatingNavBar && isTabDestination
                    val navHostCapturesScreenBackdrop = !hideTopChrome &&
                        ((showBottomTabBar && needsNavBackdrop) ||
                            (showTopBarChrome && (needsNavBackdrop || effectiveGlass.needsButtonsLiveBackdrop)) ||
                            ((navMorphController.isActive || isNotificationVisible) && effectiveGlass.needsPopupsLiveBackdrop))
                    Box(modifier = Modifier.fillMaxSize()) {
                    IosLiquidGlassMorphMenuHost(
                        backdrop = screenBackdrop,
                        controller = navMorphController,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .nestedScroll(nestedScrollConnection),
                        ) {
                    // Only attach the root Haze source + background field when a root Haze consumer
                    // (notification pill, store update card, morph menu/dialog, or modal sheet) is
                    // actually visible — eliminating 1 full-screen Haze GPU capture on every scroll frame.
                    val rootHazeActive = effectiveGlass.needsScreenHazeSource &&
                        (isNotificationVisible || navMorphController.isActive || areOverlaysOpen)
                    if (rootHazeActive) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.background)
                                .hazeSource(hazeState)
                        ) {
                            LiquidGlassBackdrop()
                        }
                    } else {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.background)
                        )
                    }
                    NavHost(
                        navController = navController,
                        startDestination = Routes.TODAY,
                        modifier = Modifier
                            .fillMaxSize()
                            // Capture the single root screen container (including Search and all
                            // in-tab chart/category drill-downs) for Kyant0 Backdrop's outer nav
                            // bar frost & droplet refraction whenever live nav bar glass or a root
                            // morph menu is active; skip only when modal sheets cover the screen.
                            .then(
                                if (navHostCapturesScreenBackdrop) {
                                    Modifier.layerBackdrop(screenBackdrop)
                                } else {
                                    Modifier
                                }
                            )
                            .background(MaterialTheme.colorScheme.background),
                        enterTransition = iosEnterTransition,
                        exitTransition = iosExitTransition,
                        popEnterTransition = iosPopEnterTransition,
                        popExitTransition = iosPopExitTransition,
                        predictivePopEnterTransition = iosPredictivePopEnterTransition,
                        predictivePopExitTransition = iosPredictivePopExitTransition,
                        sizeTransform = null,
                    ) {
                        composable(
                            route = Routes.TODAY,
                            enterTransition = iosEnterTransition,
                            exitTransition = iosExitTransition,
                            popEnterTransition = iosPopEnterTransition,
                            popExitTransition = iosPopExitTransition,
                            sizeTransform = null,
                        ) {
                            CompositionLocalProvider(
                                LocalSharedTransitionScope provides this@SharedTransitionLayout,
                                LocalNavAnimatedVisibilityScope provides this@composable,
                            ) {
                                val openTodayStoryCallback: (TodayShelfCardUiModel) -> Unit = remember(navController) {
                                    { card ->
                                        TodayStoryNavigationState.activeCard = card
                                        navController.navigate(Routes.TODAY_STORY) {
                                            launchSingleTop = true
                                        }
                                    }
                                }
                                val openGamesEditorialCallback: (GamesEditorialDetailSeed) -> Unit = remember(navController) {
                                    { seed ->
                                        GamesEditorialNavigationState.activeEditorial = seed
                                        navController.navigate(Routes.GAMES_EDITORIAL) {
                                            launchSingleTop = true
                                        }
                                    }
                                }
                                val openArcadeSeeAllCallback: (String) -> Unit = remember(navController) {
                                    { url ->
                                        ArcadeSeeAllNavigationState.activeSeeAllUrl = url
                                        navController.navigate(Routes.ARCADE_SEE_ALL) {
                                            launchSingleTop = true
                                        }
                                    }
                                }
                                val openArcadePerkCallback: (ArcadePerkDetailSeed) -> Unit = remember(navController) {
                                    { seed ->
                                        ArcadePerkNavigationState.activePerk = seed
                                        navController.navigate(Routes.ARCADE_PERK_DETAIL) {
                                            launchSingleTop = true
                                        }
                                    }
                                }
                                TabKeepAliveContainer(
                                    selectedTab = selectedTab,
                                    mountedTabsMask = mountedTabsMask,
                                    isTabDestination = isTabDestination,
                                    areOverlaysOpen = areOverlaysOpen,
                                    tabStateHolder = tabStateHolder,
                                    repository = repository,
                                    onOpenApp = openAppDetail,
                                    onOpenStory = openStoryCallback,
                                    onOpenTodayStory = openTodayStoryCallback,
                                    onOpenGamesEditorial = openGamesEditorialCallback,
                                    onOpenArcadeSeeAll = openArcadeSeeAllCallback,
                                    onOpenArcadePerk = openArcadePerkCallback,
                                    onOpenShelf = openShelfCallback,
                                    onOpenAccount = openAccountCallback,
                                    onOpenInstalledApps = openInstalledAppsCallback,
                                    onOpenAvailableUpdates = openAvailableUpdatesCallback,
                                    onOpenGitHubApps = openGitHubAppsCallback,
                                    onPhoneSearchActiveChanged = phoneSearchActiveChangedCallback,
                                    deepLinkSearchQuery = initialSearchQuery,
                                    deepLinkSearchVersion = searchDeepLinkVersion,
                                )
                            }
                        }

                        composable(
                            route = Routes.DETAIL,
                            arguments = listOf(navArgument("packageName") { type = NavType.StringType }),
                            enterTransition = iosEnterTransition,
                            exitTransition = iosExitTransition,
                            popEnterTransition = iosPopEnterTransition,
                            popExitTransition = iosPopExitTransition,
                            sizeTransform = null,
                        ) { entry ->
                            CompositionLocalProvider(
                                LocalSharedTransitionScope provides this@SharedTransitionLayout,
                                LocalNavAnimatedVisibilityScope provides this@composable,
                            ) {
                                val pkg = entry.arguments?.getString("packageName").orEmpty()
                                AppDetailScreen(
                                    packageName = pkg,
                                    repository = repository,
                                    onBack = popBackStackCallback,
                                    onOpenDeveloper = openDeveloperCallback,
                                    onOpenApp = openAppDetail,
                                    onOpenShelf = openShelfCallback,
                                )
                            }
                        }

                        composable(
                            route = Routes.TODAY_STORY,
                            enterTransition = iosEnterTransition,
                            exitTransition = iosExitTransition,
                            popEnterTransition = iosPopEnterTransition,
                            popExitTransition = iosPopExitTransition,
                            sizeTransform = null,
                        ) {
                            val activeCard = TodayStoryNavigationState.activeCard
                            if (activeCard != null) {
                                TodayStoryDetailScreen(
                                    card = activeCard,
                                    repository = repository,
                                    onBack = popBackStackCallback,
                                    onOpenApp = openAppDetail
                                )
                            } else {
                                LaunchedEffect(Unit) { popBackStackCallback() }
                            }
                        }

                        composable(
                            route = Routes.GAMES_EDITORIAL,
                            enterTransition = iosEnterTransition,
                            exitTransition = iosExitTransition,
                            popEnterTransition = iosPopEnterTransition,
                            popExitTransition = iosPopExitTransition,
                            sizeTransform = null,
                        ) {
                            val activeEditorial = GamesEditorialNavigationState.activeEditorial
                            if (activeEditorial != null) {
                                GamesEditorialDetailScreen(
                                    seed = activeEditorial,
                                    repository = repository,
                                    onBack = popBackStackCallback,
                                    onOpenApp = openAppDetail,
                                    onOpenNestedEditorial = { nested ->
                                        GamesEditorialNavigationState.activeEditorial = nested
                                        navController.navigate(Routes.GAMES_EDITORIAL)
                                    }
                                )
                            } else {
                                LaunchedEffect(Unit) { popBackStackCallback() }
                            }
                        }

                        composable(
                            route = Routes.ARCADE_SEE_ALL,
                            enterTransition = iosEnterTransition,
                            exitTransition = iosExitTransition,
                            popEnterTransition = iosPopEnterTransition,
                            popExitTransition = iosPopExitTransition,
                            sizeTransform = null,
                        ) {
                            ArcadeSeeAllScreen(
                                seeAllUrl = ArcadeSeeAllNavigationState.activeSeeAllUrl,
                                repository = repository,
                                onBack = popBackStackCallback,
                                onOpenApp = openAppDetail
                            )
                        }

                        composable(
                            route = Routes.ARCADE_PERK_DETAIL,
                            enterTransition = iosEnterTransition,
                            exitTransition = iosExitTransition,
                            popEnterTransition = iosPopEnterTransition,
                            popExitTransition = iosPopExitTransition,
                            sizeTransform = null,
                        ) {
                            val activePerk = ArcadePerkNavigationState.activePerk
                            if (activePerk != null) {
                                ArcadePerkDetailScreen(
                                    seed = activePerk,
                                    repository = repository,
                                    onBack = popBackStackCallback,
                                    onOpenApp = openAppDetail
                                )
                            } else {
                                LaunchedEffect(Unit) { popBackStackCallback() }
                            }
                        }

                        composable(
                            route = Routes.ARTICLE,
                            enterTransition = iosEnterTransition,
                            exitTransition = iosExitTransition,
                            popEnterTransition = iosPopEnterTransition,
                            popExitTransition = iosPopExitTransition,
                            sizeTransform = null,
                        ) {
                            CompositionLocalProvider(
                                LocalSharedTransitionScope provides this@SharedTransitionLayout,
                                LocalNavAnimatedVisibilityScope provides this@composable,
                            ) {
                                val story = selectedStory
                                if (story != null) {
                                    // Story-to-story switches cross-fade while
                                    // shared hero/title bounds stay in the one
                                    // SharedTransitionScope above.
                                    AnimatedContent(
                                        targetState = story.id,
                                        transitionSpec = {
                                            (fadeIn(animationSpec = tween(articleFadeInMs)) togetherWith
                                                fadeOut(animationSpec = tween(articleFadeOutMs)))
                                                .using(null)
                                        },
                                        label = "article-story",
                                    ) {
                                        ArticleScreen(
                                            story = story,
                                            onClose = popBackStackCallback,
                                            onOpenApp = openAppDetail,
                                        )
                                    }
                                } else {
                                    // Restored article route without its story:
                                    // go back rather than render an empty page.
                                    LaunchedEffect(Unit) { navController.popBackStack() }
                                }
                            }
                        }

                        composable(
                            route = Routes.SHELF,
                            arguments = listOf(navArgument("feedKey") { type = NavType.StringType }),
                            enterTransition = iosEnterTransition,
                            exitTransition = iosExitTransition,
                            popEnterTransition = iosPopEnterTransition,
                            popExitTransition = iosPopExitTransition,
                            sizeTransform = null,
                        ) { entry ->
                            CompositionLocalProvider(
                                LocalSharedTransitionScope provides this@SharedTransitionLayout,
                                LocalNavAnimatedVisibilityScope provides this@composable,
                            ) {
                                ShelfScreen(
                                    feedKey = entry.arguments?.getString("feedKey").orEmpty(),
                                    repository = repository,
                                    onOpenApp = openAppDetail,
                                    onBack = popBackStackCallback,
                                )
                            }
                        }

                        composable(
                            route = Routes.DEVELOPER,
                            arguments = listOf(navArgument("developer") { type = NavType.StringType }),
                            enterTransition = iosEnterTransition,
                            exitTransition = iosExitTransition,
                            popEnterTransition = iosPopEnterTransition,
                            popExitTransition = iosPopExitTransition,
                            sizeTransform = null,
                        ) { entry ->
                            CompositionLocalProvider(
                                LocalSharedTransitionScope provides this@SharedTransitionLayout,
                                LocalNavAnimatedVisibilityScope provides this@composable,
                            ) {
                                DeveloperPortfolioScreen(
                                    developer = entry.arguments?.getString("developer").orEmpty(),
                                    repository = repository,
                                    onOpenApp = openAppDetail,
                                    onBack = popBackStackCallback,
                                )
                            }
                        }
                    }

                    // Intercept hardware/gesture back after NavHost so NavHost's internal
                    // PredictiveBackHandler never triggers a shrinking-box pop animation.
                    BackHandler(enabled = !isTabDestination && !areOverlaysOpen) {
                        navController.popBackStack()
                    }

                    val navBarConfig = effectiveGlass.navBarConfig
                    val tabOrder by SettingsRepository.tabOrderFlow.collectAsState()

                    if (showBottomTabBar) {
                        NavigationBarHost(
                            selectedTab = selectedTab.coerceIn(0, 3),
                            searchActive = (selectedTab == 4),
                            onTab = selectTabCallback,
                            screenBackdrop = screenBackdrop,
                            modifier = if (layout.isTablet) {
                                Modifier
                                    .align(Alignment.BottomCenter)
                                    .navigationBarsPadding()
                                    .padding(bottom = 10.dp)
                                    .widthIn(max = 560.dp)
                                    .fillMaxWidth()
                            } else {
                                Modifier
                                    .align(Alignment.BottomCenter)
                                    .navigationBarsPadding()
                                    .padding(vertical = 4.dp)
                                    .fillMaxWidth()
                            }
                        )
                    }

                    if (showTopBarChrome) {
                        TabletTopNavigationBar(
                            selectedTab = selectedTab.coerceIn(0, 3),
                            searchTabSelected = (selectedTab == 4),
                            currentRoute = currentRoute,
                            onSelectTab = selectTabCallback,
                            onBack = popBackStackCallback,
                            onOpenAccount = openAccountCallback,
                            screenBackdrop = screenBackdrop,
                            navBarConfig = navBarConfig,
                            tabOrder = tabOrder,
                            chromeState = tabletChromeState,
                            isActive = true,
                            showCenterTabPill = layout.useTopFloatingNavBar,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .zIndex(3f)
                        )
                    }

                    if (layout.isTablet) {
                        val detailApp = tabletChromeState.detailAppInfo
                        val showFloatingDetailPill = currentRoute == Routes.DETAIL &&
                            !areOverlaysOpen &&
                            !tabletChromeState.detailIsOverlayActive &&
                            tabletChromeState.detailHeaderScrolledOut &&
                            detailApp != null
                        AnimatedVisibility(
                            visible = showFloatingDetailPill,
                            enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { it / 2 },
                            exit = fadeOut(tween(150)) + slideOutVertically(tween(180)) { it / 2 },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .zIndex(3f)
                                .navigationBarsPadding()
                                .padding(bottom = 20.dp)
                        ) {
                            if (detailApp != null) {
                                TabletDetailFloatingActionPill(
                                    appInfo = detailApp,
                                    title = tabletChromeState.detailTitle.ifBlank { detailApp.name },
                                    iconUrl = tabletChromeState.detailIconUrl ?: detailApp.iconUrl,
                                    forcedMirror = tabletChromeState.detailForcedMirror,
                                    screenBackdrop = screenBackdrop,
                                    navBarConfig = navBarConfig,
                                    onScrollToTop = { tabletChromeState.onDetailScrollToTop?.invoke() }
                                )
                            }
                        }
                    }

                    // Route install / mirror / permission messages into the unified
                    // floating Liquid Glass top notification pill.
                    LaunchedEffect(Unit) {
                        InstallManager.userMessage.collect { message ->
                            com.ios27.appstore.ui.components.LiquidGlassNotificationManager.show(message)
                        }
                    }

                    if (renderAccountSheet) {
                        AccountSettingsSheetHost(
                            visible = showAccount,
                            updatesState = updatesState,
                            repository = repository,
                            onDismiss = { showAccount = false },
                            onExitAnimationFinished = {
                                if (!showAccount) renderAccountSheet = false
                            },
                            onOpenApp = { app ->
                                showAccount = false
                                openAppDetail(app)
                            },
                            modifier = Modifier.zIndex(10f)
                        )
                    }

                    if (renderInstalledSheet) {
                        InstalledAppsSheet(
                            visible = showInstalledSheet,
                            onDismiss = { showInstalledSheet = false },
                            onExitAnimationFinished = {
                                if (!showInstalledSheet) renderInstalledSheet = false
                            },
                            onOpenApp = { app ->
                                showInstalledSheet = false
                                openAppDetail(app)
                            },
                            modifier = Modifier.zIndex(10f)
                        )
                    }

                    if (renderUpdatesSheet) {
                        AvailableUpdatesSheet(
                            visible = showUpdatesSheet,
                            onDismiss = { showUpdatesSheet = false },
                            onExitAnimationFinished = {
                                if (!showUpdatesSheet) renderUpdatesSheet = false
                            },
                            onOpenApp = { app ->
                                showUpdatesSheet = false
                                openAppDetail(app)
                            },
                            modifier = Modifier.zIndex(10f)
                        )
                    }

                    if (renderGitHubSheet) {
                        GitHubTrackedAppsSheet(
                            visible = showGitHubSheet,
                            onDismiss = { showGitHubSheet = false },
                            onExitAnimationFinished = {
                                if (!showGitHubSheet) renderGitHubSheet = false
                            },
                            modifier = Modifier.zIndex(10f)
                        )
                    }

                    AppContextMenuHost(
                        controller = appContextMenuController,
                        modifier = Modifier
                            .fillMaxSize()
                            .zIndex(9f)
                    )

                    GeoBlockAlertHost()
                    AppUnavailableAlertHost()
                    DownloadNetworkRestrictionHost()
                    SignatureConflictAlertHost()
                    DowngradeFallbackAlertHost()
                    ActiveDownloadsIndicatorHost(
                        isBrowseFeedTab = isTabDestination && selectedTab in 0..3 && !areOverlaysOpen,
                        selectedTab = selectedTab,
                        dockState = activeDownloadsDockState,
                        onTopCenterOccupiedChanged = { activeDownloadsTopCenterOccupied = it }
                    )
                }
                    }
                    // In-window Liquid Glass Store Update card rendered above modal sheets
                    // (zIndex 10f) and below the top notification pill (zIndex 30f).
                    com.ios27.appstore.ui.components.StoreSelfUpdateCardHost(
                        updateState = storeUpdateState,
                        backdrop = screenBackdrop,
                        backdropLive = navHostCapturesScreenBackdrop,
                        modifier = Modifier.zIndex(25f)
                    )
                    // Global in-window Liquid Glass top notification pill rendered above
                    // all screens, modal sheets (zIndex 10f), morph menus, and top bars.
                    val notificationTopClearanceDp = when {
                        areOverlaysOpen -> 0.dp
                        showTopBarChrome && activeDownloadsTopCenterOccupied ->
                            layout.activeTopNavBarClearance + 46.dp
                        showTopBarChrome ->
                            layout.activeTopNavBarClearance + 4.dp
                        activeDownloadsTopCenterOccupied -> 44.dp
                        else -> 0.dp
                    }
                    com.ios27.appstore.ui.components.LiquidGlassNotificationHost(
                        backdrop = screenBackdrop,
                        backdropLive = navHostCapturesScreenBackdrop,
                        topClearanceDp = notificationTopClearanceDp,
                        storeUpdateState = storeUpdateState,
                        showPersistentStoreUpdatePill = showPersistentStoreUpdatePill,
                        onOpenStoreUpdateCard = { StoreSelfUpdateManager.openUpdateCard() },
                        onDismissStoreUpdatePill = { StoreSelfUpdateManager.dismissPillForSession() },
                        modifier = Modifier.zIndex(30f)
                    )
                    }
                }
            }
        }
    }
}

@Composable
private fun AccountSettingsSheetHost(
    visible: Boolean,
    updatesState: androidx.compose.runtime.State<List<AppInfo>>,
    repository: AppRepository,
    onDismiss: () -> Unit,
    onExitAnimationFinished: () -> Unit,
    onOpenApp: (AppInfo) -> Unit,
    modifier: Modifier = Modifier
) {
    val updates = updatesState.value
    AccountSettingsSheet(
        visible = visible,
        updates = updates,
        repository = repository,
        onDismiss = onDismiss,
        onExitAnimationFinished = onExitAnimationFinished,
        onUpdate = { app -> InstallManager.installSmart(app) },
        onUpdateAll = { InstallManager.updateAll(updatesState.value) },
        onOpenApp = onOpenApp,
        modifier = modifier
    )
}

@Composable
private fun NavigationBarHost(
    selectedTab: Int,
    searchActive: Boolean,
    onTab: (Int) -> Unit,
    screenBackdrop: Backdrop,
    modifier: Modifier = Modifier
) {
    val collapsed by TabBarScrollController.collapsed.collectAsState()
    val navBarConfig = LocalLiquidGlassConfig.current.navBarConfig
    val tabOrder by SettingsRepository.tabOrderFlow.collectAsState()

    // Dark labels live on this bar in light theme, so keep its glass light
    // while screens use the contrast-safe smoked material for white foreground text.
    CompositionLocalProvider(
        LocalGlassContentTone provides GlassContentTone.DARK
    ) {
        Box(
            modifier = modifier,
            contentAlignment = Alignment.BottomCenter,
        ) {
            LiquidGlassNavigationBar(
                selectedTab = selectedTab,
                searchActive = searchActive,
                onTab = onTab,
                collapsed = collapsed,
                screenBackdrop = screenBackdrop,
                navBarConfig = navBarConfig,
                tabOrder = tabOrder,
            )
        }
    }
}

@Composable
private fun GeoBlockAlertHost() {
    val geoBlockAlert by InstallManager.geoBlockAlert.collectAsState()
    var lastAlert by remember { mutableStateOf(geoBlockAlert) }
    if (geoBlockAlert != null) {
        lastAlert = geoBlockAlert
    }
    val morphController = LocalIosMorphMenuController.current
    val isMorphActive = morphController?.isActive == true
    LaunchedEffect(geoBlockAlert, isMorphActive) {
        if (geoBlockAlert == null && !isMorphActive) {
            lastAlert = null
        }
    }

    val alert = geoBlockAlert ?: lastAlert ?: return

    com.ios27.appstore.ui.components.Ios26LiquidGlassAlert(
        expanded = geoBlockAlert != null,
        title = stringResource(R.string.settings_region_restricted),
        message = alert.message,
        actions = listOf(
            com.ios27.appstore.ui.components.Ios26AlertAction(
                label = stringResource(R.string.common_ok),
                role = com.ios27.appstore.ui.components.Ios26AlertActionRole.DEFAULT,
                onClick = { InstallManager.dismissGeoBlockAlert() }
            )
        ),
        onDismissRequest = { InstallManager.dismissGeoBlockAlert() }
    )
}

@Composable
private fun AppUnavailableAlertHost() {
    val context = LocalContext.current
    val pendingEntry by com.ios27.appstore.data.availability.AppUnavailableEventBus
        .pendingUnavailableApp
        .collectAsState()

    com.ios27.appstore.ui.components.AppUnavailableSheet(
        entry = pendingEntry,
        onDismiss = {
            com.ios27.appstore.data.availability.AppUnavailableEventBus.dismiss()
        },
        onOpenPlayStore = {
            val pkg = pendingEntry?.packageName?.trim().orEmpty()
            if (pkg.isNotEmpty()) {
                val playIntent = android.content.Intent(
                    android.content.Intent.ACTION_VIEW,
                    android.net.Uri.parse("https://play.google.com/store/apps/details?id=$pkg")
                ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(playIntent) }
            }
        }
    )
}

@Composable
private fun DownloadNetworkRestrictionHost() {
    val prompt by InstallManager.networkRestrictionPrompt.collectAsState()
    var lastPrompt by remember { mutableStateOf(prompt) }
    if (prompt != null) {
        lastPrompt = prompt
    }
    val morphController = LocalIosMorphMenuController.current
    val isMorphActive = morphController?.isActive == true
    LaunchedEffect(prompt, isMorphActive) {
        if (prompt == null && !isMorphActive) {
            lastPrompt = null
        }
    }

    val activePrompt = prompt ?: lastPrompt ?: return

    val titleRes = when (activePrompt.mode) {
        DownloadNetworkMode.WIFI_ONLY -> R.string.download_network_wifi_only_title
        DownloadNetworkMode.MOBILE_DATA_ONLY -> R.string.download_network_mobile_only_title
        DownloadNetworkMode.ANY_NETWORK -> R.string.download_network_wifi_only_title
    }
    val messageRes = when (activePrompt.mode) {
        DownloadNetworkMode.WIFI_ONLY -> R.string.download_network_wifi_only_message
        DownloadNetworkMode.MOBILE_DATA_ONLY -> R.string.download_network_mobile_only_message
        DownloadNetworkMode.ANY_NETWORK -> R.string.download_network_wifi_only_message
    }

    com.ios27.appstore.ui.components.Ios26LiquidGlassAlert(
        expanded = prompt != null,
        title = stringResource(titleRes),
        message = stringResource(messageRes),
        actions = listOf(
            com.ios27.appstore.ui.components.Ios26AlertAction(
                label = stringResource(R.string.download_network_download_anyway),
                role = com.ios27.appstore.ui.components.Ios26AlertActionRole.PRIMARY,
                onClick = { InstallManager.confirmNetworkRestrictionBypass() }
            ),
            com.ios27.appstore.ui.components.Ios26AlertAction(
                label = stringResource(R.string.action_cancel),
                role = com.ios27.appstore.ui.components.Ios26AlertActionRole.DEFAULT,
                onClick = { InstallManager.dismissNetworkRestrictionPrompt() }
            )
        ),
        onDismissRequest = { InstallManager.dismissNetworkRestrictionPrompt() }
    )
}

@Composable
private fun SignatureConflictAlertHost() {
    val context = LocalContext.current
    val conflictAlert by InstallManager.signatureConflictAlert.collectAsState()
    var lastAlert by remember { mutableStateOf(conflictAlert) }
    if (conflictAlert != null) {
        lastAlert = conflictAlert
    }
    val morphController = LocalIosMorphMenuController.current
    val isMorphActive = morphController?.isActive == true
    LaunchedEffect(conflictAlert, isMorphActive) {
        if (conflictAlert == null && !isMorphActive) {
            lastAlert = null
        }
    }

    val alert = conflictAlert ?: lastAlert ?: return

    com.ios27.appstore.ui.components.Ios26LiquidGlassAlert(
        expanded = conflictAlert != null,
        title = stringResource(R.string.signature_conflict_title, alert.appName),
        message = alert.message,
        actions = listOf(
            com.ios27.appstore.ui.components.Ios26AlertAction(
                label = stringResource(R.string.updates_ignore_action),
                role = com.ios27.appstore.ui.components.Ios26AlertActionRole.DESTRUCTIVE,
                onClick = {
                    UpdatesRepository.ignoreUpdate(
                        context = context,
                        packageName = alert.packageName,
                        title = alert.appName,
                        iconUrl = alert.iconUrl
                    )
                    InstallManager.dismissSignatureConflictAlert()
                }
            ),
            com.ios27.appstore.ui.components.Ios26AlertAction(
                label = stringResource(R.string.common_close),
                role = com.ios27.appstore.ui.components.Ios26AlertActionRole.DEFAULT,
                onClick = { InstallManager.dismissSignatureConflictAlert() }
            )
        ),
        onDismissRequest = { InstallManager.dismissSignatureConflictAlert() }
    )
}

@Composable
private fun DowngradeFallbackAlertHost() {
    val context = LocalContext.current
    val fallbackApp by InstallManager.downgradeFallbackAlert.collectAsState()
    val target = fallbackApp ?: return
    androidx.compose.material3.AlertDialog(
        onDismissRequest = { InstallManager.dismissDowngradeFallbackAlert() },
        title = { Text(stringResource(R.string.downgrade_blocked_title)) },
        text = {
            Text(
                text = stringResource(R.string.downgrade_blocked_message_fmt, target.name),
                fontSize = 14.sp,
                lineHeight = 20.sp
            )
        },
        confirmButton = {
            androidx.compose.material3.TextButton(
                onClick = {
                    InstallManager.dismissDowngradeFallbackAlert()
                    runCatching {
                        val intent = android.content.Intent(android.content.Intent.ACTION_DELETE).apply {
                            data = android.net.Uri.parse("package:${target.packageName}")
                            addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(intent)
                    }
                    InstallManager.startDownload(target, allowDowngrade = false)
                }
            ) {
                Text(
                    text = stringResource(R.string.downgrade_uninstall_and_install),
                    color = Color(0xFFFF3B30),
                    fontWeight = FontWeight.SemiBold
                )
            }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(
                onClick = { InstallManager.dismissDowngradeFallbackAlert() }
            ) {
                Text(stringResource(R.string.common_cancel))
            }
        }
    )
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.ActiveDownloadsIndicatorHost(
    isBrowseFeedTab: Boolean,
    selectedTab: Int,
    dockState: com.ios27.appstore.ui.components.ActiveDownloadsDockState,
    onTopCenterOccupiedChanged: (Boolean) -> Unit = {}
) {
    val progressMap by InstallManager.progressByPackage.collectAsState()
    val pausedMap by InstallManager.pausedDownloads.collectAsState()
    val layout = LocalAppWindowLayout.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val isRtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    val statusTopPx = with(density) {
        androidx.compose.foundation.layout.WindowInsets.statusBars.getTop(density).toFloat()
    }
    val downloadsAnchor = com.ios27.appstore.ui.components.rememberIosMorphMenuAnchor()
    var showQueueMenu by remember { mutableStateOf(false) }
    var isMinimizedToEdge by remember { mutableStateOf(false) }
    var idleTimerNonce by remember { mutableLongStateOf(0L) }
    var hostSize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    var lastActivePackages by remember { mutableStateOf<Set<String>>(emptySet()) }

    val counts = remember(progressMap, pausedMap) {
        var downloading = 0
        var queued = 0
        var paused = 0
        var progressSum = 0f
        var progressItems = 0
        var hasIndeterminate = false
        val seen = HashSet<String>()
        progressMap.forEach { (pkg, p) ->
            when (p.phase) {
                com.ios27.appstore.installer.root.InstallPhase.DOWNLOADING,
                com.ios27.appstore.installer.root.InstallPhase.CONNECTING,
                com.ios27.appstore.installer.root.InstallPhase.INSTALLING -> {
                    downloading++
                    seen += pkg
                    if (p.progress > 0f) {
                        progressSum += p.progress.coerceIn(0f, 1f)
                        progressItems++
                    } else {
                        hasIndeterminate = true
                    }
                }
                com.ios27.appstore.installer.root.InstallPhase.QUEUED -> {
                    queued++
                    seen += pkg
                }
                com.ios27.appstore.installer.root.InstallPhase.PAUSED -> {
                    paused++
                    seen += pkg
                    if (p.progress > 0f) {
                        progressSum += p.progress.coerceIn(0f, 1f)
                        progressItems++
                    }
                }
                else -> Unit
            }
        }
        pausedMap.forEach { (pkg, pausedState) ->
            if (pkg !in seen) {
                paused++
                seen += pkg
                if (pausedState.progress > 0f) {
                    progressSum += pausedState.progress.coerceIn(0f, 1f)
                    progressItems++
                }
            }
        }
        val avgProgress = when {
            progressItems > 0 -> (progressSum / progressItems).coerceIn(0.02f, 1f)
            hasIndeterminate -> -1f
            else -> 0f
        }
        Pair(
            Triple(downloading, queued, paused),
            Pair(seen.toSet(), avgProgress)
        )
    }
    val downloadingCount = counts.first.first
    val queuedCount = counts.first.second
    val totalActiveCount = downloadingCount + queuedCount + counts.first.third
    val activePackages = counts.second.first
    val aggregateProgress = counts.second.second

    // Wake indicator smoothly when a brand-new download is added.
    LaunchedEffect(activePackages) {
        if (activePackages.isEmpty()) {
            showQueueMenu = false
            isMinimizedToEdge = false
            lastActivePackages = emptySet()
        } else {
            val addedNew = activePackages.any { it !in lastActivePackages }
            lastActivePackages = activePackages
            if (addedNew) {
                isMinimizedToEdge = false
                idleTimerNonce += 1L
            }
        }
    }

    LaunchedEffect(isBrowseFeedTab) {
        if (!isBrowseFeedTab) {
            showQueueMenu = false
        }
    }

    // 10-second idle auto-collapse into compact top-level Liquid Glass orb.
    LaunchedEffect(totalActiveCount, showQueueMenu, idleTimerNonce) {
        if (totalActiveCount > 0 && !showQueueMenu && !isMinimizedToEdge) {
            kotlinx.coroutines.delay(10_000L)
            if (!showQueueMenu && totalActiveCount > 0) {
                isMinimizedToEdge = true
            }
        }
    }

    val isScrolled = dockState.isScrolled(selectedTab)
    val slot = dockState.dockSlot(selectedTab)
    val hasInlineSlot = !isScrolled && slot != null && !layout.isTablet &&
        slot.rectInRoot.width > 0f && slot.rectInRoot.height > 0f
    val useDockedInline = !isMinimizedToEdge && hasInlineSlot
    val useDockedOrb = isMinimizedToEdge && hasInlineSlot
    val useCompactInline = useDockedInline && slot != null && slot.compact
    val occupiesTopCenterSlot = totalActiveCount > 0 && isBrowseFeedTab && !isMinimizedToEdge && !hasInlineSlot
    SideEffect {
        onTopCenterOccupiedChanged(occupiesTopCenterSlot)
    }

    val pillLabel = when {
        useCompactInline -> "$totalActiveCount"
        downloadingCount > 0 && queuedCount > 0 ->
            stringResource(R.string.download_queue_active_and_queued_pill_fmt, downloadingCount, queuedCount)
        else ->
            stringResource(R.string.download_queue_active_pill_fmt, totalActiveCount)
    }

    // Compute exact target position & size across all 3 states in physical coordinates.
    val circleSizePx = with(density) { 42.dp.toPx() }
    val pillHeightPx = with(density) { 32.dp.toPx() }
    val compactPillWidthPx = with(density) { 64.dp.toPx() }
    val fullPillWidthPx = with(density) {
        if (downloadingCount > 0 && queuedCount > 0) 208.dp.toPx() else 164.dp.toPx()
    }
    val edgeMarginPx = with(density) { 14.dp.toPx() }

    val targetWidthPx = when {
        isMinimizedToEdge -> circleSizePx
        useCompactInline && slot != null -> compactPillWidthPx.coerceAtMost(slot.rectInRoot.width.coerceAtLeast(52f))
        useDockedInline && slot != null -> fullPillWidthPx.coerceAtMost(slot.rectInRoot.width.coerceAtLeast(110f))
        else -> fullPillWidthPx
    }
    val targetHeightPx = if (isMinimizedToEdge) circleSizePx else pillHeightPx
    val hostW = hostSize.width.toFloat().coerceAtLeast(1f)

    // Physical X: keep orb/pill docked beside the tab title until header clears the top zone; then glide to top-left edge.
    val targetX = when {
        (useDockedInline || useDockedOrb) && slot != null -> {
            val maxX = (hostW - targetWidthPx - edgeMarginPx).coerceAtLeast(edgeMarginPx)
            if (isRtl) {
                (slot.rectInRoot.right - targetWidthPx).coerceIn(edgeMarginPx, maxX)
            } else {
                slot.rectInRoot.left.coerceIn(edgeMarginPx, maxX)
            }
        }
        isMinimizedToEdge -> edgeMarginPx
        else -> ((hostW - targetWidthPx) * 0.5f).coerceAtLeast(edgeMarginPx)
    }
    val floatingTopY = statusTopPx + with(density) {
        when {
            layout.isTablet -> layout.activeTopNavBarClearance.toPx() + 10.dp.toPx()
            selectedTab == 3 && isScrolled -> 56.dp.toPx() // Clear below Arcade compact sticky bar
            else -> 10.dp.toPx()
        }
    }
    // Physical Y: ALWAYS stay at the top bar level (never drop to middle of screen).
    val targetY = when {
        (useDockedInline || useDockedOrb) && slot != null ->
            (slot.rectInRoot.center.y - targetHeightPx * 0.5f).coerceAtLeast(floatingTopY)
        else -> floatingTopY
    }

    val springSpec = androidx.compose.animation.core.spring<Float>(dampingRatio = 0.84f, stiffness = 360f)
    val animX by androidx.compose.animation.core.animateFloatAsState(targetValue = targetX, animationSpec = springSpec, label = "dlPillX")
    val animY by androidx.compose.animation.core.animateFloatAsState(targetValue = targetY, animationSpec = springSpec, label = "dlPillY")
    val animW by androidx.compose.animation.core.animateFloatAsState(targetValue = targetWidthPx, animationSpec = springSpec, label = "dlPillW")
    val animH by androidx.compose.animation.core.animateFloatAsState(targetValue = targetHeightPx, animationSpec = springSpec, label = "dlPillH")
    val animatedOrbProgress by androidx.compose.animation.core.animateFloatAsState(
        targetValue = aggregateProgress.coerceIn(0f, 1f),
        animationSpec = androidx.compose.animation.core.tween(durationMillis = 260),
        label = "dlOrbProgress"
    )
    val orbSpinAngle = if (isMinimizedToEdge && aggregateProgress < 0f && totalActiveCount > 0 && isBrowseFeedTab) {
        val transition = androidx.compose.animation.core.rememberInfiniteTransition(label = "dlOrbSpin")
        val angle by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                animation = androidx.compose.animation.core.tween(
                    durationMillis = 1200,
                    easing = androidx.compose.animation.core.LinearEasing
                ),
                repeatMode = androidx.compose.animation.core.RepeatMode.Restart
            ),
            label = "dlOrbSpinAngle"
        )
        angle
    } else {
        0f
    }

    val isDark = com.ios27.appstore.ui.theme.LocalAppColors.current.isDark

    CompositionLocalProvider(
        androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { coords ->
                    if (coords.size != hostSize) hostSize = coords.size
                }
        ) {
            if (totalActiveCount > 0 && isBrowseFeedTab && hostSize.width > 0) {
                val widthDp = with(density) { animW.toDp() }
                val heightDp = with(density) { animH.toDp() }
                // Match Today's circular header glass buttons (neutral translucent frosted glass, no navy fill).
                val orbGlassTint = if (isDark) {
                    Color(0xFF262629).copy(alpha = 0.56f)
                } else {
                    Color(0xFFF5F7FA).copy(alpha = 0.68f)
                }
                val orbRimBrush = androidx.compose.ui.graphics.Brush.verticalGradient(
                    colors = if (isDark) {
                        listOf(
                            Color.White.copy(alpha = 0.24f),
                            Color.White.copy(alpha = 0.06f)
                        )
                    } else {
                        listOf(
                            Color.White.copy(alpha = 0.72f),
                            Color.Black.copy(alpha = 0.08f)
                        )
                    }
                )
                val iosBlue = Color(0xFF0A84FF)
                val ringTrackColor = if (isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.08f)
                val orbIconTint = if (isDark) Color.White else iosBlue
                Box(
                    modifier = Modifier
                        .offset { androidx.compose.ui.unit.IntOffset(animX.toInt(), animY.toInt()) }
                        .size(width = widthDp, height = heightDp)
                        .morphMenuAnchor(downloadsAnchor)
                        .graphicsLayer { alpha = if (showQueueMenu) 0f else 1f }
                        .shadow(
                            elevation = when {
                                isMinimizedToEdge -> 8.dp
                                useDockedInline -> 3.dp
                                else -> 10.dp
                            },
                            shape = CircleShape,
                            clip = false,
                            ambientColor = Color.Black.copy(alpha = if (isDark) 0.34f else 0.14f),
                            spotColor = Color.Black.copy(alpha = if (isDark) 0.30f else 0.12f)
                        )
                        .clip(CircleShape)
                        .then(
                            if (isMinimizedToEdge) {
                                Modifier
                                    .frostedGlass(
                                        cornerRadius = 21.dp,
                                        tint = orbGlassTint,
                                        blurRadius = 18.dp,
                                        rimIntensity = 0f
                                    )
                                    .border(width = 0.75.dp, brush = orbRimBrush, shape = CircleShape)
                            } else {
                                Modifier.background(Color(0xFF007AFF))
                            }
                        )
                        .clickable(role = Role.Button) {
                            showQueueMenu = true
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (isMinimizedToEdge) {
                        // Razor-thin 2dp iOS Blue progress ring inset 4dp from outer glass rim.
                        androidx.compose.foundation.Canvas(modifier = Modifier.fillMaxSize()) {
                            val strokePx = 2.dp.toPx()
                            val insetPx = 4.dp.toPx()
                            val arcSize = androidx.compose.ui.geometry.Size(
                                (size.width - insetPx * 2f).coerceAtLeast(1f),
                                (size.height - insetPx * 2f).coerceAtLeast(1f)
                            )
                            val topLeft = androidx.compose.ui.geometry.Offset(insetPx, insetPx)
                            val stroke = androidx.compose.ui.graphics.drawscope.Stroke(
                                width = strokePx,
                                cap = androidx.compose.ui.graphics.StrokeCap.Round
                            )
                            drawArc(
                                color = ringTrackColor,
                                startAngle = 0f,
                                sweepAngle = 360f,
                                useCenter = false,
                                topLeft = topLeft,
                                size = arcSize,
                                style = stroke
                            )
                            if (aggregateProgress < 0f) {
                                drawArc(
                                    color = iosBlue,
                                    startAngle = -90f + orbSpinAngle,
                                    sweepAngle = 84f,
                                    useCenter = false,
                                    topLeft = topLeft,
                                    size = arcSize,
                                    style = stroke
                                )
                            } else if (animatedOrbProgress > 0.005f) {
                                drawArc(
                                    color = iosBlue,
                                    startAngle = -90f,
                                    sweepAngle = 360f * animatedOrbProgress,
                                    useCenter = false,
                                    topLeft = topLeft,
                                    size = arcSize,
                                    style = stroke
                                )
                            }
                        }
                        // Pure minimalist optically centered download arrow icon.
                        Icon(
                            imageVector = androidx.compose.material.icons.Icons.Rounded.ArrowDownward,
                            contentDescription = stringResource(R.string.download_queue_title),
                            tint = orbIconTint,
                            modifier = Modifier.size(16.5.dp)
                        )
                    } else {
                        androidx.compose.foundation.layout.Row(
                            modifier = Modifier.padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = androidx.compose.material.icons.Icons.Rounded.Download,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = pillLabel,
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            com.ios27.appstore.ui.components.IosLiquidGlassMorphMenu(
                expanded = showQueueMenu && isBrowseFeedTab && totalActiveCount > 0,
                onDismissRequest = {
                    showQueueMenu = false
                    idleTimerNonce += 1L
                },
                anchor = downloadsAnchor,
                anchorCornerRadiusDp = if (isMinimizedToEdge) 21.dp else 16.dp,
                targetCornerRadiusDp = 22.dp,
                horizontalAlignment = if (isMinimizedToEdge) {
                    com.ios27.appstore.ui.components.MorphMenuAlignment.Start
                } else {
                    com.ios27.appstore.ui.components.MorphMenuAlignment.Center
                }
            ) { maxHeightDp ->
                com.ios27.appstore.ui.components.DownloadQueueMorphCardContent(
                    onDismiss = {
                        showQueueMenu = false
                        idleTimerNonce += 1L
                    },
                    maxHeightDp = maxHeightDp
                )
            }
        }
    }
}

/**
 * Zero-teardown keep-alive tab container powered by a custom [Layout] composable.
 *
 * Each visited tab's composition and `LazyListState` remain alive inside
 * [SaveableStateHolder] (`key(tabIndex)` + `SaveableStateProvider`), lazy-mounted
 * on first visit via [mountedTabsMask]. Only the active tab's [Measurable] is
 * measured and placed; inactive tabs incur 0% measure, 0% layout, 0% GPU draw,
 * and 0% pointer hit-testing cost, and pause animations via [LocalTabActive].
 */
@Composable
private fun TabKeepAliveContainer(
    selectedTab: Int,
    mountedTabsMask: Int,
    isTabDestination: Boolean,
    areOverlaysOpen: Boolean,
    tabStateHolder: SaveableStateHolder,
    repository: AppRepository,
    onOpenApp: (AppInfo) -> Unit,
    onOpenStory: (EditorialStory) -> Unit,
    onOpenTodayStory: (TodayShelfCardUiModel) -> Unit = {},
    onOpenGamesEditorial: (GamesEditorialDetailSeed) -> Unit = {},
    onOpenArcadeSeeAll: (String) -> Unit = {},
    onOpenArcadePerk: (ArcadePerkDetailSeed) -> Unit = {},
    onOpenShelf: (String) -> Unit,
    onOpenAccount: () -> Unit,
    onOpenInstalledApps: () -> Unit,
    onOpenAvailableUpdates: () -> Unit,
    onOpenGitHubApps: () -> Unit = {},
    onPhoneSearchActiveChanged: (Boolean) -> Unit = {},
    deepLinkSearchQuery: String? = null,
    deepLinkSearchVersion: Long = 0L,
) {
    val activeTab = selectedTab.coerceIn(0, 4)
    val effectiveMountedMask = mountedTabsMask or (1 shl activeTab)
    val tabInteractable = isTabDestination
    val isRtl = androidx.compose.ui.platform.LocalLayoutDirection.current ==
        androidx.compose.ui.unit.LayoutDirection.Rtl
    val tabOpaqueBg = MaterialTheme.colorScheme.background

    var settledTargetTab by remember { mutableIntStateOf(activeTab) }
    var outgoingTab by remember { mutableStateOf<Int?>(null) }
    val slideProgress = remember { Animatable(1f) }

    // Synchronous Frame-1 guard: on the exact composition frame selectedTab changes (before
    // LaunchedEffect executes), force p = 0f so the incoming tab starts off-screen with ZERO flash.
    val isPendingStart = activeTab != settledTargetTab
    val activeIncoming = activeTab
    val activeOutgoing = if (isPendingStart) settledTargetTab else outgoingTab
    val visualDir = remember(activeOutgoing, activeIncoming, isRtl) {
        val logicalDir = if (activeOutgoing == null || activeIncoming >= activeOutgoing) 1 else -1
        if (isRtl) -logicalDir else logicalDir
    }

    LaunchedEffect(activeTab) {
        if (activeTab == settledTargetTab) return@LaunchedEffect
        val prev = settledTargetTab
        slideProgress.snapTo(0f)
        outgoingTab = prev
        settledTargetTab = activeTab
        try {
            slideProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = 200,
                    easing = CubicBezierEasing(0.2f, 0.9f, 0.25f, 1f)
                )
            )
        } finally {
            if (settledTargetTab == activeTab) {
                outgoingTab = null
            }
        }
    }

    Layout(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .background(tabOpaqueBg),
        content = {
            if ((effectiveMountedMask and (1 shl 0)) != 0) {
                val isActive = activeTab == 0
                TabKeepAliveSlot(
                    tabIndex = 0,
                    tabKey = "tab-today",
                    active = isActive,
                    opaqueBackground = tabOpaqueBg,
                    tabStateHolder = tabStateHolder,
                ) {
                    TodayScreen(
                        repository = repository,
                        onOpenApp = onOpenApp,
                        onOpenStory = onOpenStory,
                        onOpenTodayStory = onOpenTodayStory,
                        onOpenShelf = onOpenShelf,
                        onOpenAccount = onOpenAccount,
                        onOpenInstalledApps = onOpenInstalledApps,
                        onOpenAvailableUpdates = onOpenAvailableUpdates,
                        onOpenGitHubApps = onOpenGitHubApps,
                        isTabActive = tabInteractable && isActive,
                        areOverlaysOpen = areOverlaysOpen,
                    )
                }
            }

            if ((effectiveMountedMask and (1 shl 1)) != 0) {
                val isActive = activeTab == 1
                TabKeepAliveSlot(
                    tabIndex = 1,
                    tabKey = "tab-games",
                    active = isActive,
                    opaqueBackground = tabOpaqueBg,
                    tabStateHolder = tabStateHolder,
                ) {
                    GamesScreen(
                        repository = repository,
                        onOpenApp = onOpenApp,
                        onOpenShelf = onOpenShelf,
                        onOpenStory = onOpenStory,
                        onOpenTodayStory = onOpenTodayStory,
                        onOpenGamesEditorial = onOpenGamesEditorial,
                        onOpenAccount = onOpenAccount,
                        isTabActive = tabInteractable && isActive,
                    )
                }
            }

            if ((effectiveMountedMask and (1 shl 2)) != 0) {
                val isActive = activeTab == 2
                TabKeepAliveSlot(
                    tabIndex = 2,
                    tabKey = "tab-apps",
                    active = isActive,
                    opaqueBackground = tabOpaqueBg,
                    tabStateHolder = tabStateHolder,
                ) {
                    AppsScreen(
                        repository = repository,
                        onOpenApp = onOpenApp,
                        onOpenShelf = onOpenShelf,
                        onOpenStory = onOpenStory,
                        onOpenAccount = onOpenAccount,
                        isTabActive = tabInteractable && isActive,
                    )
                }
            }

            if ((effectiveMountedMask and (1 shl 3)) != 0) {
                val isActive = activeTab == 3
                TabKeepAliveSlot(
                    tabIndex = 3,
                    tabKey = "tab-arcade",
                    active = isActive,
                    opaqueBackground = tabOpaqueBg,
                    tabStateHolder = tabStateHolder,
                ) {
                    ArcadeScreen(
                        repository = repository,
                        onOpenApp = onOpenApp,
                        onOpenShelf = onOpenShelf,
                        onOpenStory = onOpenStory,
                        onOpenSeeAll = onOpenArcadeSeeAll,
                        onOpenPerkDetail = onOpenArcadePerk,
                        onOpenAccount = onOpenAccount,
                        isTabActive = tabInteractable && isActive,
                    )
                }
            }

            if ((effectiveMountedMask and (1 shl 4)) != 0) {
                val isActive = activeTab == 4
                TabKeepAliveSlot(
                    tabIndex = 4,
                    tabKey = "tab-search",
                    active = isActive,
                    opaqueBackground = tabOpaqueBg,
                    tabStateHolder = tabStateHolder,
                ) {
                    SearchScreen(
                        repository = repository,
                        onOpenApp = onOpenApp,
                        onOpenAccount = onOpenAccount,
                        onOpenShelf = onOpenShelf,
                        isTabActive = tabInteractable && isActive,
                        onActiveSearchChanged = onPhoneSearchActiveChanged,
                        deepLinkQuery = deepLinkSearchQuery,
                        deepLinkQueryVersion = deepLinkSearchVersion,
                    )
                }
            }
        }
    ) { measurables, constraints ->
        // Strictly measure & place ONLY activeIncoming (plus activeOutgoing during the 200ms slide).
        val activeMeasurable = measurables.firstOrNull { it.layoutId == activeIncoming }
        val outgoingMeasurable = if (activeOutgoing != null && activeOutgoing != activeIncoming) {
            measurables.firstOrNull { it.layoutId == activeOutgoing }
        } else {
            null
        }
        val activePlaceable = activeMeasurable?.measure(constraints)
        val outgoingPlaceable = outgoingMeasurable?.measure(constraints)
        val width = activePlaceable?.width
            ?: if (constraints.hasBoundedWidth) constraints.maxWidth else constraints.minWidth
        val height = activePlaceable?.height
            ?: if (constraints.hasBoundedHeight) constraints.maxHeight else constraints.minHeight
        layout(width, height) {
            outgoingPlaceable?.placeWithLayer(0, 0, zIndex = 1f) {
                val p = if (isPendingStart) 0f else slideProgress.value.coerceIn(0f, 1f)
                alpha = 1f
                translationX = -p * visualDir * (size.width * 0.20f)
            }
            activePlaceable?.placeWithLayer(0, 0, zIndex = 2f) {
                val p = if (isPendingStart) 0f else slideProgress.value.coerceIn(0f, 1f)
                alpha = 1f
                translationX = (1f - p) * visualDir * size.width
            }
        }
    }
}

@Composable
private fun TabKeepAliveSlot(
    tabIndex: Int,
    tabKey: String,
    active: Boolean,
    opaqueBackground: Color,
    tabStateHolder: SaveableStateHolder,
    content: @Composable () -> Unit
) {
    key(tabIndex) {
        tabStateHolder.SaveableStateProvider(tabKey) {
            CompositionLocalProvider(LocalTabActive provides active) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(opaqueBackground)
                        .layoutId(tabIndex)
                        .then(
                            if (!active) {
                                Modifier.pointerInput(Unit) {
                                    awaitPointerEventScope {
                                        while (true) {
                                            awaitPointerEvent(PointerEventPass.Initial)
                                                .changes
                                                .forEach { it.consume() }
                                        }
                                    }
                                }
                            } else {
                                Modifier
                            }
                        )
                ) {
                    content()
                }
            }
        }
    }
}
