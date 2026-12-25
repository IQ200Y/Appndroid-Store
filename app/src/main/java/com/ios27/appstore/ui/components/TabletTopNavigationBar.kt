package com.ios27.appstore.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.os.SystemClock
import com.ios27.appstore.R
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.repository.UpdatesRepository
import com.ios27.appstore.data.settings.AppTab
import com.ios27.appstore.data.settings.DownloadSourceId
import com.ios27.appstore.data.settings.GlassSurfaceStyle
import com.ios27.appstore.data.settings.LiquidGlassNavBarConfig
import com.ios27.appstore.data.settings.NavBarDisplayMode
import com.ios27.appstore.data.settings.NavBarGlassStyle
import com.ios27.appstore.navigation.Routes
import com.ios27.appstore.ui.theme.IosFontFamily
import com.ios27.appstore.ui.theme.LocalAppColors
import com.ios27.appstore.ui.theme.LocalAppWindowLayout
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.highlight.HighlightStyle
import com.kyant.backdrop.shadow.Shadow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private fun topNavLerpFloat(a: Float, b: Float, t: Float): Float = a + (b - a) * t

private val TABLET_TOP_PILL_HEIGHT = 46.dp
private val TABLET_ACTIVE_BLUE = Color(0xFF007AFF)
private val TABLET_BADGE_RED = Color(0xFFFF3B30)

@Stable
class TabletChromeState {
    var searchActiveInput by mutableStateOf(false)
    var searchIsTyping by mutableStateOf(false)
    var searchIsDrillDown by mutableStateOf(false)
    var searchQuery by mutableStateOf("")
    var searchFocusToken by androidx.compose.runtime.mutableLongStateOf(0L)
    var onSearchQueryChange: ((String) -> Unit)? by mutableStateOf(null)
    var onSearchSubmit: ((String) -> Unit)? by mutableStateOf(null)
    var onSearchClear: (() -> Unit)? by mutableStateOf(null)
    var onSearchCancel: (() -> Unit)? by mutableStateOf(null)
    var onSearchFocus: (() -> Unit)? by mutableStateOf(null)
    var onSearchVoiceClick: (() -> Unit)? by mutableStateOf(null)
    var onSearchBackFromDrillDown: (() -> Unit)? by mutableStateOf(null)

    var detailPackageName by mutableStateOf<String?>(null)
    var detailAppInfo by mutableStateOf<AppInfo?>(null)
    var detailTitle by mutableStateOf("")
    var detailIconUrl by mutableStateOf<String?>(null)
    var detailForcedMirror by mutableStateOf<DownloadSourceId?>(null)
    var detailHeaderScrolledOut by mutableStateOf(false)
    var detailIsOverlayActive by mutableStateOf(false)
    var onDetailShare: (() -> Unit)? by mutableStateOf(null)
    var onDetailScrollToTop: (() -> Unit)? by mutableStateOf(null)
    var onDetailBackOverride: (() -> Unit)? by mutableStateOf(null)

    fun clearSearchBinding() {
        searchActiveInput = false
        searchIsTyping = false
        searchIsDrillDown = false
        searchQuery = ""
        searchFocusToken = 0L
        onSearchQueryChange = null
        onSearchSubmit = null
        onSearchClear = null
        onSearchCancel = null
        onSearchFocus = null
        onSearchVoiceClick = null
        onSearchBackFromDrillDown = null
    }

    fun clearDetailBinding(packageName: String) {
        if (detailPackageName == packageName) {
            detailPackageName = null
            detailAppInfo = null
            detailTitle = ""
            detailIconUrl = null
            detailForcedMirror = null
            detailHeaderScrolledOut = false
            detailIsOverlayActive = false
            onDetailShare = null
            onDetailScrollToTop = null
            onDetailBackOverride = null
        }
    }
}

val LocalTabletChromeState = staticCompositionLocalOf<TabletChromeState?> { null }

private fun normalizeTabletOrder(tabOrder: List<AppTab>): List<AppTab> {
    val result = ArrayList<AppTab>(5)
    val seen = HashSet<AppTab>(5)
    for (tab in tabOrder) {
        if (seen.add(tab)) {
            result.add(tab)
            if (result.size == 5) return result
        }
    }
    for (fallback in AppTab.DefaultOrder) {
        if (seen.add(fallback)) {
            result.add(fallback)
            if (result.size == 5) break
        }
    }
    return result
}

private fun appTabLabelRes(tab: AppTab): Int = when (tab) {
    AppTab.TODAY -> R.string.tab_today
    AppTab.GAMES -> R.string.tab_games
    AppTab.APPS -> R.string.tab_apps
    AppTab.ARCADE -> R.string.tab_arcade
    AppTab.SEARCH -> R.string.tab_search
}

@Composable
fun TabletTopNavigationBar(
    selectedTab: Int,
    searchTabSelected: Boolean,
    currentRoute: String?,
    onSelectTab: (Int) -> Unit,
    onBack: () -> Unit,
    onOpenAccount: () -> Unit,
    screenBackdrop: Backdrop,
    navBarConfig: LiquidGlassNavBarConfig,
    tabOrder: List<AppTab>,
    chromeState: TabletChromeState,
    isActive: Boolean,
    modifier: Modifier = Modifier,
    showCenterTabPill: Boolean = true
) {
    val layout = LocalAppWindowLayout.current
    val updatesCount by remember {
        UpdatesRepository.availableUpdates
            .map { it.size }
            .distinctUntilChanged()
    }.collectAsState(initial = UpdatesRepository.availableUpdates.value.size)
    val settingsState by com.ios27.appstore.data.settings.SettingsRepository.settings.collectAsState()
    val dropletRouting = computeTopBarDropletRouting(
        updatesCount = updatesCount,
        mergeUpdatesWithInstalled = settingsState.mergeUpdatesWithInstalled,
        moveInstalledAppsToSettings = settingsState.moveInstalledAppsToSettings
    )

    val isDetailRoute = currentRoute == Routes.DETAIL
    val isPushedSubRoute = currentRoute != null && currentRoute != Routes.TODAY
    val isSearchInputMode = showCenterTabPill && !isPushedSubRoute && searchTabSelected && chromeState.searchActiveInput
    val isSearchDrillDown = showCenterTabPill && !isPushedSubRoute && searchTabSelected && chromeState.searchIsDrillDown
    val showBackButton = isPushedSubRoute || isSearchInputMode || isSearchDrillDown
    val activeBackdrop = if (isActive) screenBackdrop else null
    val activeTabId = if (searchTabSelected) AppTab.SEARCH.id else selectedTab.coerceIn(0, 4)

    // Strict FIX 1: Account avatar appears ONLY on the Today tab on Tablet (never on Games, Apps, Arcade, Search, or sub-screens).
    val showAccountButton = showCenterTabPill &&
        layout.isTablet &&
        !isPushedSubRoute &&
        !isSearchInputMode &&
        !isSearchDrillDown &&
        activeTabId == AppTab.TODAY.id

    val topPillHeight = layout.topFloatingPillHeight
    val edgePad = if (layout.isTablet) layout.horizontalPadding else 12.dp
    val hasLeadingButton = showBackButton
    val hasTrailingButton = isDetailRoute || showAccountButton

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(top = 8.dp, start = edgePad, end = edgePad)
            .height(topPillHeight)
            .graphicsLayer { clip = false }
    ) {
        val reservedSideWidth = when {
            hasLeadingButton && hasTrailingButton -> 104.dp
            hasLeadingButton || hasTrailingButton -> 56.dp
            else -> 0.dp
        }
        val centerMaxWidth = (maxWidth - reservedSideWidth).coerceAtLeast(160.dp)

        if (showBackButton) {
            val colors = LocalAppColors.current
            val glassColor = if (colors.isDark) Color(0xFF1C1C1E).copy(alpha = 0.42f) else Color.White.copy(alpha = 0.44f)
            IosLiquidGlassCircleButton(
                icon = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                contentDescription = stringResource(R.string.common_back),
                onClick = {
                    when {
                        isDetailRoute && chromeState.onDetailBackOverride != null ->
                            chromeState.onDetailBackOverride?.invoke()
                        isSearchInputMode && chromeState.onSearchCancel != null ->
                            chromeState.onSearchCancel?.invoke()
                        isSearchDrillDown && chromeState.onSearchBackFromDrillDown != null ->
                            chromeState.onSearchBackFromDrillDown?.invoke()
                        else -> onBack()
                    }
                },
                backdrop = activeBackdrop,
                isActive = isActive,
                size = 42.dp,
                iconSize = 24.dp,
                surfaceColor = glassColor,
                modifier = Modifier.align(Alignment.CenterStart)
            )
        }

        if (showCenterTabPill) {
            AnimatedContent(
                targetState = isSearchInputMode,
                transitionSpec = {
                    (fadeIn(animationSpec = tween(180)) togetherWith fadeOut(animationSpec = tween(150)))
                        .using(SizeTransform(clip = false))
                },
                label = "tabletTopCenterMorph",
                modifier = Modifier
                    .align(Alignment.Center)
                    .graphicsLayer { clip = false }
            ) { searchMode ->
                if (searchMode) {
                    TabletFloatingSearchBarPill(
                        query = chromeState.searchQuery,
                        isTyping = chromeState.searchIsTyping,
                        focusToken = chromeState.searchFocusToken,
                        onQueryChange = { chromeState.onSearchQueryChange?.invoke(it) },
                        onSubmit = { chromeState.onSearchSubmit?.invoke(it) },
                        onFocusClick = { chromeState.onSearchFocus?.invoke() },
                        onClearClick = { chromeState.onSearchClear?.invoke() },
                        onVoiceClick = { chromeState.onSearchVoiceClick?.invoke() },
                        screenBackdrop = activeBackdrop,
                        navBarConfig = navBarConfig,
                        maxPillWidth = minOf(centerMaxWidth, 520.dp).coerceAtLeast(160.dp)
                    )
                } else {
                    TabletFloatingTabPill(
                        activeTabId = activeTabId,
                        hasActiveHighlight = !isPushedSubRoute,
                        onSelectTab = onSelectTab,
                        screenBackdrop = activeBackdrop,
                        navBarConfig = navBarConfig,
                        tabOrder = tabOrder,
                        maxPillWidth = centerMaxWidth,
                        displayMode = layout.effectiveNavBarDisplayMode,
                        isCompactWidth = !layout.isTablet,
                        interactive = true
                    )
                }
            }
        }

        if (isDetailRoute) {
            val colors = LocalAppColors.current
            val glassColor = if (colors.isDark) Color(0xFF1C1C1E).copy(alpha = 0.42f) else Color.White.copy(alpha = 0.44f)
            IosLiquidGlassCircleButton(
                icon = Icons.Rounded.IosShare,
                contentDescription = stringResource(R.string.common_share),
                onClick = { chromeState.onDetailShare?.invoke() },
                backdrop = activeBackdrop,
                isActive = isActive,
                size = 42.dp,
                iconSize = 20.dp,
                surfaceColor = glassColor,
                modifier = Modifier.align(Alignment.CenterEnd)
            )
        } else if (showAccountButton) {
            TabletAccountAvatarButton(
                updatesCount = dropletRouting.accountBadgeCount,
                backdrop = activeBackdrop,
                isActive = isActive,
                onClick = onOpenAccount,
                modifier = Modifier.align(Alignment.CenterEnd)
            )
        }
    }
}

@Composable
private fun TabletLiquidGlassPillSurface(
    screenBackdrop: Backdrop?,
    navBarConfig: LiquidGlassNavBarConfig,
    modifier: Modifier = Modifier,
    renderEdgeHighlight: Boolean = true,
    content: @Composable BoxScope.() -> Unit
) {
    val isDark = LocalAppColors.current.isDark
    val configState = rememberUpdatedState(navBarConfig)
    val isDarkState = rememberUpdatedState(isDark)
    val isSolidMode = navBarConfig.styleMode == NavBarGlassStyle.SOLID || screenBackdrop == null

    val effectiveTintAlpha = when (navBarConfig.styleMode) {
        NavBarGlassStyle.LIQUID -> navBarConfig.tintOpacity.coerceIn(0f, 1f)
        NavBarGlassStyle.FROSTED -> navBarConfig.tintOpacity.coerceIn(0f, 1f).coerceAtLeast(0.42f)
        NavBarGlassStyle.CLEAR -> navBarConfig.tintOpacity.coerceIn(0f, 1f) * 0.45f
        NavBarGlassStyle.SOLID -> 1f
    }

    val glassSurfaceColor = when {
        navBarConfig.styleMode == NavBarGlassStyle.SOLID -> {
            val t = navBarConfig.tintOpacity.coerceIn(0f, 1f)
            if (isDark) lerp(Color(0xFF1C1C1E), Color(0xFF2C2C2E), t)
            else lerp(Color(0xFFE9E9EE), Color(0xFFF2F2F7), t)
        }
        screenBackdrop == null -> {
            if (isDark) Color(0xFF1C1C1E).copy(alpha = 0.92f) else Color(0xFFF7F7FA).copy(alpha = 0.94f)
        }
        isDark -> {
            val base = lerp(Color(0xFF48484C), Color(0xFF1C1C1E), effectiveTintAlpha)
            base.copy(alpha = (effectiveTintAlpha * 0.92f).coerceIn(0f, 0.94f))
        }
        else -> Color.White.copy(alpha = (effectiveTintAlpha * 0.94f).coerceIn(0f, 0.94f))
    }

    val surfaceMod = if (isSolidMode) {
        val shadowMod = if (navBarConfig.shadowEnabled) {
            Modifier.shadow(
                elevation = 10.dp,
                shape = CircleShape,
                clip = false,
                ambientColor = Color.Black.copy(alpha = if (isDark) 0.40f else 0.14f),
                spotColor = Color.Black.copy(alpha = if (isDark) 0.40f else 0.14f)
            )
        } else Modifier
        val borderColor = if (navBarConfig.edgeHighlight) {
            if (isDark) Color.White.copy(alpha = 0.18f) else Color.Black.copy(alpha = 0.10f)
        } else {
            if (isDark) Color(0xFF38383A) else Color(0xFFE5E5EA)
        }
        Modifier
            .then(shadowMod)
            .clip(CircleShape)
            .background(glassSurfaceColor)
            .then(if (renderEdgeHighlight) Modifier.border(0.6.dp, borderColor, CircleShape) else Modifier)
    } else {
        Modifier.drawBackdrop(
            backdrop = screenBackdrop,
            shape = { CircleShape },
            effects = {
                val minDim = minOf(size.width, size.height)
                if (minDim > 1f) {
                    val cfg = configState.value
                    val mode = cfg.styleMode
                    if (cfg.vibrancy) vibrancy()
                    val safeRawBlur = cfg.blurRadiusDp.takeIf { it.isFinite() } ?: 0f
                    val blurDp = when (mode) {
                        NavBarGlassStyle.LIQUID -> safeRawBlur.coerceIn(0f, 32f)
                        NavBarGlassStyle.FROSTED -> maxOf(safeRawBlur, 16f).coerceIn(16f, 32f)
                        NavBarGlassStyle.CLEAR -> safeRawBlur.coerceIn(0f, 1f)
                        NavBarGlassStyle.SOLID -> 0f
                    }
                    if (blurDp > 0f) blur(blurDp.dp.toPx())
                    val safeRawRefH = cfg.refractionHeightDp.takeIf { it.isFinite() } ?: 0f
                    val safeRawRefA = cfg.refractionAmountDp.takeIf { it.isFinite() } ?: 0f
                    val (refHDp, refADp) = when (mode) {
                        NavBarGlassStyle.LIQUID, NavBarGlassStyle.CLEAR ->
                            safeRawRefH.coerceIn(0f, 48f) to safeRawRefA.coerceIn(0f, 64f)
                        NavBarGlassStyle.FROSTED, NavBarGlassStyle.SOLID -> 0f to 0f
                    }
                    val safeRefH = refHDp.dp.toPx().coerceIn(0f, (minDim * 0.34f).coerceAtLeast(0f))
                    val safeRefA = refADp.dp.toPx().coerceAtLeast(0f)
                    if (safeRefH >= 0.75f && safeRefA >= 0.75f) {
                        lens(
                            refractionHeight = safeRefH,
                            refractionAmount = safeRefA,
                            depthEffect = cfg.depthEffect,
                            chromaticAberration = cfg.chromaticAberration
                        )
                    }
                }
            },
            highlight = {
                if (renderEdgeHighlight && configState.value.edgeHighlight) {
                    Highlight(
                        width = 0.8.dp,
                        alpha = if (isDarkState.value) 0.45f else 0.78f,
                        style = HighlightStyle.Default
                    )
                } else null
            },
            shadow = {
                if (configState.value.shadowEnabled) {
                    Shadow(
                        radius = if (isDarkState.value) 14.dp else 10.dp,
                        offset = DpOffset(0.dp, 4.dp),
                        color = Color.Black.copy(alpha = if (isDarkState.value) 0.34f else 0.12f)
                    )
                } else null
            },
            onDrawSurface = {
                drawRect(glassSurfaceColor)
            }
        )
    }

    Box(
        modifier = modifier.then(surfaceMod),
        content = content
    )
}

@Composable
private fun TopNavTabIcon(
    tabId: Int,
    tint: Color,
    size: Dp,
    modifier: Modifier = Modifier
) {
    androidx.compose.runtime.key(size) {
        val iconModifier = modifier.size(size)
        when (tabId) {
            AppTab.TODAY.id -> CalendarGlyph(iconModifier, tint)
            AppTab.GAMES.id -> RocketGlyph(iconModifier, tint)
            AppTab.APPS.id -> StackedDiamondsGlyph(iconModifier, tint)
            AppTab.ARCADE.id -> ArcadeGlyph(iconModifier, tint)
            else -> SearchGlyph(iconModifier, tint)
        }
    }
}

@Composable
internal fun TabletFloatingTabPill(
    activeTabId: Int,
    hasActiveHighlight: Boolean,
    onSelectTab: (Int) -> Unit,
    screenBackdrop: Backdrop?,
    navBarConfig: LiquidGlassNavBarConfig,
    tabOrder: List<AppTab>,
    maxPillWidth: Dp,
    displayMode: NavBarDisplayMode = LocalAppWindowLayout.current.effectiveNavBarDisplayMode,
    isCompactWidth: Boolean = !LocalAppWindowLayout.current.isTablet,
    interactive: Boolean = true
) {
    val isDark = LocalAppColors.current.isDark
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val configState = rememberUpdatedState(navBarConfig)
    val isDarkState = rememberUpdatedState(isDark)

    val orderedTabs = remember(tabOrder) { normalizeTabletOrder(tabOrder) }
    val activeIndex = orderedTabs.indexOfFirst { it.id == activeTabId }.coerceAtLeast(0)
    val currentTabs by rememberUpdatedState(orderedTabs)
    val currentOnSelectTab by rememberUpdatedState(onSelectTab)
    val currentActiveIndex by rememberUpdatedState(activeIndex)

    val widthLevel = navBarConfig.clampedBarWidthLevel
    val widthScale = navBarConfig.barWidthScale
    val basePillHeight = when (displayMode) {
        NavBarDisplayMode.ICONS_AND_LABELS -> 54.dp
        NavBarDisplayMode.ICONS_ONLY -> 50.dp
        NavBarDisplayMode.LABELS_ONLY, NavBarDisplayMode.AUTO -> TABLET_TOP_PILL_HEIGHT
    }
    val pillHeight = if (widthLevel == LiquidGlassNavBarConfig.DEFAULT_BAR_WIDTH_LEVEL) {
        basePillHeight
    } else {
        (basePillHeight.value * widthScale).roundToInt().dp.coerceIn(38.dp, 64.dp)
    }
    val innerHeight = (pillHeight - 8.dp).coerceAtLeast(28.dp)
    val activeDropletHeight = pillHeight + 10.dp
    val innerPadPx = with(density) { 4.dp.toPx() }
    val touchSlopPx = with(density) { 8.dp.toPx() }
    val horizontalBleed = 8.dp
    val verticalBleed = 14.dp
    val maxSurfaceWidth = (maxPillWidth - horizontalBleed * 2).coerceAtLeast(160.dp)
    val useEqualWidthSlots = isCompactWidth ||
        maxSurfaceWidth < 430.dp ||
        displayMode == NavBarDisplayMode.ICONS_AND_LABELS ||
        displayMode == NavBarDisplayMode.ICONS_ONLY
    val equalBarTargetWidth = when {
        isCompactWidth -> maxSurfaceWidth
        displayMode == NavBarDisplayMode.ICONS_ONLY -> minOf(maxSurfaceWidth, 340.dp)
        displayMode == NavBarDisplayMode.ICONS_AND_LABELS -> minOf(maxSurfaceWidth, 480.dp)
        else -> minOf(maxSurfaceWidth, 520.dp)
    }
    val slotHorizontalPadding = when {
        maxSurfaceWidth < 460.dp -> 11.dp
        displayMode == NavBarDisplayMode.LABELS_ONLY -> 15.dp
        else -> 17.dp
    }
    val searchSlotWidth = if (maxSurfaceWidth < 460.dp) 38.dp else 44.dp
    val scaledTopIconSize = when (widthLevel) {
        1 -> 22.dp
        2 -> 24.dp
        3 -> 26.dp
        4 -> 28.dp
        5 -> 30.dp
        6 -> 32.dp
        else -> 34.dp
    }

    val slotLefts = remember { FloatArray(5) }
    val slotWidths = remember { FloatArray(5) }
    var measuredMask by remember { mutableIntStateOf(0) }
    var measureVersion by remember { mutableIntStateOf(0) }
    val allMeasured = (measuredMask and 0b11111) == 0b11111 &&
        (0 until 5).all { slotWidths[it] > 0f }

    val animCenterX = remember { Animatable(0f) }
    val animWidth = remember { Animatable(0f) }
    val animExpand = remember { Animatable(0f) }
    var velNormState by remember { mutableFloatStateOf(0f) }
    var lastMoveUptimeMs by remember { mutableLongStateOf(0L) }
    var hasSnappedInitial by remember { mutableStateOf(false) }
    var isDragging by remember { mutableStateOf(false) }

    val tabsBackdrop = rememberLayerBackdrop()

    fun slotCenter(idx: Int): Float = slotLefts[idx] + slotWidths[idx] * 0.5f

    fun continuousIndex(cx: Float): Float {
        if (!allMeasured) return currentActiveIndex.toFloat()
        val orderedByX = (0 until 5).sortedBy { slotCenter(it) }
        val firstIdx = orderedByX.first()
        val lastIdx = orderedByX.last()
        val firstC = slotCenter(firstIdx)
        val lastC = slotCenter(lastIdx)
        if (cx <= firstC) return firstIdx.toFloat()
        if (cx >= lastC) return lastIdx.toFloat()
        for (k in 0 until orderedByX.lastIndex) {
            val i0 = orderedByX[k]
            val i1 = orderedByX[k + 1]
            val c0 = slotCenter(i0)
            val c1 = slotCenter(i1)
            if (cx in c0..c1 && c1 > c0) {
                val frac = ((cx - c0) / (c1 - c0)).coerceIn(0f, 1f)
                return i0 + (i1 - i0) * frac
            }
        }
        return currentActiveIndex.toFloat()
    }

    fun nearestSlotIndex(physicalX: Float): Int {
        var bestIdx = 0
        var bestDist = Float.MAX_VALUE
        for (i in 0 until 5) {
            val d = abs(physicalX - slotCenter(i))
            if (d < bestDist) {
                bestDist = d
                bestIdx = i
            }
        }
        return bestIdx
    }

    fun widthAtPhysicalX(physicalX: Float): Float {
        if (!allMeasured) return 60f
        val orderedByX = (0 until 5).sortedBy { slotCenter(it) }
        val firstIdx = orderedByX.first()
        val lastIdx = orderedByX.last()
        if (physicalX <= slotCenter(firstIdx)) return slotWidths[firstIdx]
        if (physicalX >= slotCenter(lastIdx)) return slotWidths[lastIdx]
        for (k in 0 until orderedByX.lastIndex) {
            val i0 = orderedByX[k]
            val i1 = orderedByX[k + 1]
            val c0 = slotCenter(i0)
            val c1 = slotCenter(i1)
            if (physicalX in c0..c1 && c1 > c0) {
                val frac = ((physicalX - c0) / (c1 - c0)).coerceIn(0f, 1f)
                return slotWidths[i0] + (slotWidths[i1] - slotWidths[i0]) * frac
            }
        }
        return slotWidths[currentActiveIndex]
    }

    LaunchedEffect(allMeasured, activeIndex, maxPillWidth, displayMode, orderedTabs, measureVersion, widthLevel) {
        if (!allMeasured || isDragging) return@LaunchedEffect
        val targetCx = slotCenter(activeIndex)
        val targetW = slotWidths[activeIndex].coerceAtLeast(1f)
        if (!hasSnappedInitial) {
            animCenterX.snapTo(targetCx)
            animWidth.snapTo(targetW)
            hasSnappedInitial = true
        } else {
            val movedDistance = abs(animCenterX.value - targetCx)
            val spec = spring<Float>(dampingRatio = 0.78f, stiffness = 480f)
            launch { animCenterX.animateTo(targetCx, spec) }
            launch { animWidth.animateTo(targetW, spec) }
            if (movedDistance > 16f && navBarConfig.liquidSelection &&
                navBarConfig.styleMode != NavBarGlassStyle.SOLID &&
                navBarConfig.styleMode != NavBarGlassStyle.FROSTED
            ) {
                launch {
                    animExpand.animateTo(0.92f, spring(dampingRatio = 0.72f, stiffness = 700f))
                    animExpand.animateTo(0f, spring(dampingRatio = 0.76f, stiffness = 420f))
                }
            }
        }
    }

    val isSolidMode = navBarConfig.styleMode == NavBarGlassStyle.SOLID
    val isFrostedMode = navBarConfig.styleMode == NavBarGlassStyle.FROSTED
    val isLiquidLensMode = !isSolidMode && !isFrostedMode && screenBackdrop != null
    val isDropletActive by remember(hasActiveHighlight, isLiquidLensMode, navBarConfig.liquidSelection) {
        derivedStateOf {
            hasActiveHighlight &&
                isLiquidLensMode &&
                navBarConfig.liquidSelection &&
                animExpand.value > 0.001f
        }
    }

    val inactiveTint = if (navBarConfig.defaultIconColor) {
        Color(0xFF8E8E93)
    } else if (isDark) {
        Color(0xFFF5F5F7)
    } else {
        Color(0xFF1C1C1E)
    }

    val capsuleFill = when {
        navBarConfig.styleMode == NavBarGlassStyle.SOLID ->
            if (isDark) Color(0xFF3A3A3C) else Color.White
        navBarConfig.styleMode == NavBarGlassStyle.FROSTED ->
            if (isDark) Color.White.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.74f)
        isDark -> Color.White.copy(alpha = 0.16f)
        else -> Color.White.copy(alpha = 0.54f)
    }

    val idleHeightPx = with(density) { innerHeight.toPx() }
    val activeHeightPx = with(density) { activeDropletHeight.toPx() }
    val extraDropletWidthPx = with(density) { 14.dp.toPx() }

    val surfaceTransformModifier = Modifier.graphicsLayer {
        clip = false
        val expand = animExpand.value.coerceIn(0f, 1f)
        if (!isSolidMode && expand > 0.001f) {
            scaleX = 1f + 0.014f * expand
            scaleY = 1f - 0.006f * expand
        }
    }

    // Outer unclipped canvas of layout height `pillHeight` + internal `+14.dp` vertical bleed
    // so Layer 2's magnifying droplet overflows cleanly above/below the pill without pushing chrome bounds.
    Box(
        modifier = Modifier
            .requiredHeight(pillHeight + verticalBleed * 2)
            .widthIn(max = maxPillWidth)
            .graphicsLayer { clip = false },
        contentAlignment = Alignment.Center
    ) {
        // Continuous optical perimeter glow + inner-edge caustic bloom (OUTSIDE `tabsBackdrop`).
        if (navBarConfig.glassGlow && !isSolidMode) {
            IosLiquidGlassCapsuleGlowOverlay(
                isDark = isDark,
                sizeScale = (pillHeight / 50.dp).coerceIn(0.45f, 1.25f),
                modifier = Modifier
                    .matchParentSize()
                    .padding(horizontal = horizontalBleed, vertical = verticalBleed)
                    .then(surfaceTransformModifier)
            )
        }

        // ---- LAYER 1: Captured into `tabsBackdrop` ONLY while droplet is active ----
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .graphicsLayer { clip = false }
                .then(
                    if (isDropletActive) Modifier.layerBackdrop(tabsBackdrop)
                    else Modifier
                ),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .padding(horizontal = horizontalBleed, vertical = verticalBleed)
                    .height(pillHeight)
                    .then(if (useEqualWidthSlots) Modifier.width(equalBarTargetWidth) else Modifier.widthIn(max = maxSurfaceWidth))
            ) {
                // Pill glass surface (`edgeHighlight` border deferred outside `tabsBackdrop` when not SOLID).
                TabletLiquidGlassPillSurface(
                    screenBackdrop = screenBackdrop,
                    navBarConfig = navBarConfig,
                    renderEdgeHighlight = isSolidMode,
                    modifier = Modifier
                        .matchParentSize()
                        .then(surfaceTransformModifier)
                ) {}

                // Behind-items resting capsule (fades cleanly out when refractive droplet expands).
                if (allMeasured && hasActiveHighlight) {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .padding(horizontal = 4.dp),
                        contentAlignment = AbsoluteAlignment.CenterLeft
                    ) {
                        val widthLayoutMod = Modifier
                            .height(innerHeight)
                            .layout { measurable, constraints ->
                                val rawW = animWidth.value.takeIf { it.isFinite() }?.roundToInt() ?: 1
                                val maxAllowedW = if (constraints.hasBoundedWidth) {
                                    constraints.maxWidth.coerceAtLeast(1)
                                } else {
                                    Int.MAX_VALUE
                                }
                                val minAllowedW = constraints.minWidth.coerceIn(1, maxAllowedW)
                                val w = rawW.coerceIn(minAllowedW, maxAllowedW)
                                val placeable = measurable.measure(
                                    constraints.copy(minWidth = w, maxWidth = w)
                                )
                                layout(placeable.width, placeable.height) {
                                    placeable.placeRelative(0, 0)
                                }
                            }
                        if (isSolidMode) {
                            Box(
                                modifier = widthLayoutMod
                                    .graphicsLayer {
                                        clip = false
                                        val cx = animCenterX.value.takeIf { it.isFinite() } ?: 0f
                                        val w = animWidth.value.takeIf { it.isFinite() && it > 0f } ?: 1f
                                        val vNorm = abs(velNormState).coerceIn(0f, 1f)
                                        translationX = cx - w * 0.5f
                                        scaleX = 1f + vNorm * 0.03f
                                        scaleY = 1f
                                        alpha = 1f
                                    }
                                    .clip(CircleShape)
                                    .background(capsuleFill)
                            )
                        } else {
                            val opaqueCapsuleFill = capsuleFill.copy(alpha = 1f)
                            val capsuleBaseAlpha = capsuleFill.alpha
                            Box(
                                modifier = widthLayoutMod
                                    .graphicsLayer {
                                        clip = false
                                        val cx = animCenterX.value.takeIf { it.isFinite() } ?: 0f
                                        val w = animWidth.value.takeIf { it.isFinite() && it > 0f } ?: 1f
                                        val expand = animExpand.value.coerceIn(0f, 1f)
                                        val vNorm = abs(velNormState).coerceIn(0f, 1f)
                                        translationX = cx - w * 0.5f
                                        if (isFrostedMode) {
                                            val e = if (navBarConfig.liquidSelection) expand else 0f
                                            scaleX = topNavLerpFloat(1f, 1.05f, e) * (1f + vNorm * 0.06f * e)
                                            scaleY = topNavLerpFloat(1f, 1.04f, e)
                                            alpha = 1f
                                        } else {
                                            scaleX = 1f + vNorm * 0.05f
                                            scaleY = 1f
                                            alpha = if (navBarConfig.liquidSelection && isLiquidLensMode) {
                                                (1f - expand * 3f).coerceIn(0f, 1f)
                                            } else {
                                                1f
                                            }
                                        }
                                    }
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            compositingStrategy = CompositingStrategy.Offscreen
                                            clip = false
                                            alpha = capsuleBaseAlpha
                                        }
                                        .drawBehind {
                                            val r = size.minDimension * 0.5f
                                            drawRoundRect(
                                                color = opaqueCapsuleFill,
                                                cornerRadius = CornerRadius(r, r)
                                            )
                                        }
                                )
                            }
                        }
                    }
                }

                // Single foreground row of 5 tabs + continuous drag/tap pointer surface
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .then(if (useEqualWidthSlots) Modifier.fillMaxWidth() else Modifier)
                        .fillMaxHeight()
                        .padding(horizontal = 4.dp)
                        .pointerInput(interactive, orderedTabs, maxPillWidth, displayMode, widthLevel) {
                            if (!interactive) return@pointerInput
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                if (!allMeasured) return@awaitEachGesture
                                down.consume()
                                isDragging = true
                                var dragged = false
                                var lastX = down.position.x
                                lastMoveUptimeMs = SystemClock.uptimeMillis()
                                velNormState = 0f
                                var lastNearest = nearestSlotIndex(lastX - innerPadPx)
                                val startedIdx = currentActiveIndex

                                var minBound = Float.MAX_VALUE
                                var maxBound = -Float.MAX_VALUE
                                for (i in 0 until 5) {
                                    val c = slotCenter(i)
                                    if (c.isFinite()) {
                                        if (c < minBound) minBound = c
                                        if (c > maxBound) maxBound = c
                                    }
                                }
                                if (!minBound.isFinite() || !maxBound.isFinite() || minBound > maxBound) {
                                    isDragging = false
                                    return@awaitEachGesture
                                }
                                val safeMaxBound = maxBound.coerceAtLeast(minBound)

                                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                    animExpand.animateTo(
                                        1f,
                                        spring(dampingRatio = 0.65f, stiffness = 560f)
                                    )
                                }

                                var released = false
                                try {
                                    while (true) {
                                        val event = awaitPointerEvent(PointerEventPass.Main)
                                        val change = event.changes.firstOrNull { it.id == down.id }
                                            ?: event.changes.firstOrNull()
                                        if (change == null || change.changedToUpIgnoreConsumed() || !change.pressed) {
                                            if (change != null) {
                                                lastX = change.position.x
                                                change.consume()
                                                released = true
                                            }
                                            break
                                        }
                                        val dx = change.position.x - lastX
                                        change.consume()
                                        lastX = change.position.x
                                        val now = SystemClock.uptimeMillis()
                                        val dtMs = (now - lastMoveUptimeMs).coerceAtLeast(1L)
                                        lastMoveUptimeMs = now
                                        val instVelNorm = ((dx / (dtMs / 1000f)) / 1800f).coerceIn(-1f, 1f)
                                        velNormState = velNormState * 0.45f + instVelNorm * 0.55f

                                        if (!dragged && abs(lastX - down.position.x) > touchSlopPx) {
                                            dragged = true
                                        }
                                        val localX = (lastX - innerPadPx).coerceIn(minBound, safeMaxBound)
                                        val w = widthAtPhysicalX(localX)
                                        val nearest = nearestSlotIndex(localX)
                                        if (nearest != lastNearest) {
                                            lastNearest = nearest
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                            animCenterX.snapTo(localX)
                                            animWidth.snapTo(w)
                                        }
                                    }
                                } catch (ce: CancellationException) {
                                    released = false
                                    throw ce
                                } finally {
                                    isDragging = false
                                    velNormState = 0f
                                    val finalLocalX = (lastX - innerPadPx).coerceIn(minBound, safeMaxBound)
                                    val targetIdx = if (released) nearestSlotIndex(finalLocalX) else currentActiveIndex
                                    if (released) {
                                        val chosenTab = currentTabs[targetIdx]
                                        if (targetIdx != startedIdx) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                        currentOnSelectTab(chosenTab.id)
                                    }
                                    val snapSpec = spring<Float>(dampingRatio = 0.72f, stiffness = 460f)
                                    scope.launch {
                                        launch { animCenterX.animateTo(slotCenter(targetIdx), snapSpec) }
                                        launch { animWidth.animateTo(slotWidths[targetIdx].coerceAtLeast(1f), snapSpec) }
                                        launch {
                                            if (released && targetIdx != startedIdx && animExpand.value < 0.75f &&
                                                isLiquidLensMode && configState.value.liquidSelection
                                            ) {
                                                animExpand.animateTo(
                                                    0.92f,
                                                    spring(dampingRatio = 0.72f, stiffness = 700f)
                                                )
                                            }
                                            animExpand.animateTo(0f, spring(dampingRatio = 0.76f, stiffness = 400f))
                                        }
                                    }
                                }
                            }
                        }
                ) {
                    orderedTabs.forEachIndexed { index, tab ->
                        val label = stringResource(appTabLabelRes(tab))

                        fun currentExpandFrac(): Float = if (isLiquidLensMode && navBarConfig.liquidSelection) {
                            animExpand.value.coerceIn(0f, 1f)
                        } else {
                            0f
                        }

                        fun tabProximity(): Float {
                            if (!hasActiveHighlight) return 0f
                            val cIdx = if (isDragging || currentExpandFrac() > 0.05f) {
                                continuousIndex(animCenterX.value)
                            } else {
                                activeIndex.toFloat()
                            }
                            return (1f - abs(cIdx - index)).coerceIn(0f, 1f)
                        }

                        val slotModifier = Modifier
                            .then(if (useEqualWidthSlots) Modifier.weight(1f) else Modifier)
                            .height(innerHeight)
                            .onGloballyPositioned { coords ->
                                val newL = coords.positionInParent().x
                                val newW = coords.size.width.toFloat()
                                if (abs(slotLefts[index] - newL) > 0.5f || abs(slotWidths[index] - newW) > 0.5f) {
                                    slotLefts[index] = newL
                                    slotWidths[index] = newW
                                    measureVersion += 1
                                }
                                measuredMask = measuredMask or (1 shl index)
                            }

                        when {
                            displayMode == NavBarDisplayMode.AUTO && tab == AppTab.SEARCH -> {
                                Box(
                                    modifier = if (useEqualWidthSlots) slotModifier else slotModifier.width(searchSlotWidth),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(scaledTopIconSize + 4.dp)
                                            .graphicsLayer {
                                                clip = false
                                                val prox = tabProximity()
                                                val magScale = topNavLerpFloat(1f, 1.07f, prox * currentExpandFrac())
                                                scaleX = magScale
                                                scaleY = magScale
                                                alpha = (1f - prox).coerceIn(0f, 1f)
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        TopNavTabIcon(
                                            tabId = tab.id,
                                            tint = inactiveTint,
                                            size = scaledTopIconSize
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(scaledTopIconSize + 4.dp)
                                            .graphicsLayer {
                                                clip = false
                                                val prox = tabProximity()
                                                val magScale = topNavLerpFloat(1f, 1.07f, prox * currentExpandFrac())
                                                scaleX = magScale
                                                scaleY = magScale
                                                alpha = prox.coerceIn(0f, 1f)
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        TopNavTabIcon(
                                            tabId = tab.id,
                                            tint = TABLET_ACTIVE_BLUE,
                                            size = scaledTopIconSize
                                        )
                                    }
                                }
                            }

                            displayMode == NavBarDisplayMode.ICONS_ONLY -> {
                                Box(
                                    modifier = slotModifier,
                                    contentAlignment = Alignment.Center
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(scaledTopIconSize + 4.dp)
                                            .graphicsLayer {
                                                clip = false
                                                val prox = tabProximity()
                                                val magScale = topNavLerpFloat(1f, 1.08f, prox * currentExpandFrac())
                                                scaleX = magScale
                                                scaleY = magScale
                                                alpha = (1f - prox).coerceIn(0f, 1f)
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        TopNavTabIcon(
                                            tabId = tab.id,
                                            tint = inactiveTint,
                                            size = scaledTopIconSize
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(scaledTopIconSize + 4.dp)
                                            .graphicsLayer {
                                                clip = false
                                                val prox = tabProximity()
                                                val magScale = topNavLerpFloat(1f, 1.08f, prox * currentExpandFrac())
                                                scaleX = magScale
                                                scaleY = magScale
                                                alpha = prox.coerceIn(0f, 1f)
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        TopNavTabIcon(
                                            tabId = tab.id,
                                            tint = TABLET_ACTIVE_BLUE,
                                            size = scaledTopIconSize
                                        )
                                    }
                                }
                            }

                            displayMode == NavBarDisplayMode.ICONS_AND_LABELS -> {
                                val iconDp = scaledTopIconSize
                                val textSp = (10.5f * widthScale).coerceIn(8.5f, 12.2f)
                                val iconLabelSpacer = (2.dp * widthScale).coerceIn(1.dp, 3.dp)
                                Box(
                                    modifier = slotModifier.padding(horizontal = 3.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    @Composable
                                    fun StackFace(tint: Color, isSelectedFace: Boolean) {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.Center,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .graphicsLayer {
                                                    val prox = tabProximity()
                                                    val magScale = topNavLerpFloat(1f, 1.06f, prox * currentExpandFrac())
                                                    alpha = if (isSelectedFace) prox.coerceIn(0f, 1f) else (1f - prox).coerceIn(0f, 1f)
                                                    scaleX = magScale
                                                    scaleY = magScale
                                                }
                                        ) {
                                            TopNavTabIcon(tabId = tab.id, tint = tint, size = iconDp)
                                            Spacer(Modifier.height(iconLabelSpacer))
                                            Text(
                                                text = label,
                                                color = tint,
                                                style = TextStyle(
                                                    fontFamily = IosFontFamily,
                                                    fontSize = textSp.sp,
                                                    lineHeight = (textSp + 2f).sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    letterSpacing = (-0.1).sp,
                                                    textAlign = TextAlign.Center
                                                ),
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    StackFace(inactiveTint, isSelectedFace = false)
                                    StackFace(TABLET_ACTIVE_BLUE, isSelectedFace = true)
                                }
                            }

                            else -> {
                                // AUTO text tab OR LABELS_ONLY (all 5 tabs including Search as text)
                                val padH = if (useEqualWidthSlots) 4.dp else slotHorizontalPadding
                                val baseFontSp = when {
                                    isCompactWidth -> 12f
                                    maxSurfaceWidth < 460.dp -> 13f
                                    else -> 14.5f
                                }
                                val fontSp = (baseFontSp * widthScale).coerceIn(10.5f, 17f)
                                Box(
                                    modifier = slotModifier.padding(horizontal = padH),
                                    contentAlignment = Alignment.Center
                                ) {
                                    @Composable
                                    fun LabelFace(tint: Color, isSelectedFace: Boolean) {
                                        Text(
                                            text = label,
                                            color = tint,
                                            style = TextStyle(
                                                fontFamily = IosFontFamily,
                                                fontSize = fontSp.sp,
                                                lineHeight = (fontSp + 2.5f).sp,
                                                fontWeight = FontWeight.SemiBold,
                                                letterSpacing = (-0.15).sp,
                                                textAlign = TextAlign.Center
                                            ),
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.graphicsLayer {
                                                val prox = tabProximity()
                                                val magScale = topNavLerpFloat(1f, 1.05f, prox * currentExpandFrac())
                                                alpha = if (isSelectedFace) prox.coerceIn(0f, 1f) else (1f - prox).coerceIn(0f, 1f)
                                                scaleX = magScale
                                                scaleY = magScale
                                            }
                                        )
                                    }
                                    LabelFace(inactiveTint, isSelectedFace = false)
                                    LabelFace(TABLET_ACTIVE_BLUE, isSelectedFace = true)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Sibling physical iOS 26 specular Edge Highlight rim OUTSIDE `tabsBackdrop`
        // (and underneath Layer 2) so the rim is never refracted inside Layer 2's droplet.
        if (navBarConfig.edgeHighlight && !isSolidMode) {
            IosLiquidGlassCapsuleHighlightOverlay(
                isDark = isDark,
                rimWidth = if (pillHeight >= 50.dp) 0.95.dp else 0.9.dp,
                sizeScale = (pillHeight / 50.dp).coerceIn(0.45f, 1.25f),
                modifier = Modifier
                    .matchParentSize()
                    .padding(horizontal = horizontalBleed, vertical = verticalBleed)
                    .then(surfaceTransformModifier)
            )
        }

        // ---- LAYER 2 (LIQUID & CLEAR + isDropletActive): Full refractive magnified droplet ----
        if (allMeasured && isDropletActive) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .padding(horizontal = horizontalBleed)
                    .padding(horizontal = 4.dp),
                contentAlignment = AbsoluteAlignment.CenterLeft
            ) {
                Box(
                    modifier = Modifier
                        .layout { measurable, _ ->
                            val expand = animExpand.value.coerceIn(0f, 1f)
                            val vAbs = abs(velNormState).coerceIn(0f, 1f)
                            val baseW = animWidth.value.takeIf { it.isFinite() && it > 0f } ?: 44f
                            val activeW = baseW + extraDropletWidthPx
                            val targetW = (topNavLerpFloat(baseW, activeW, expand) *
                                (1f + vAbs * 0.14f * expand)).roundToInt().coerceAtLeast(1)
                            val targetH = (topNavLerpFloat(idleHeightPx, activeHeightPx, expand) *
                                (1f - vAbs * 0.06f * expand)).roundToInt().coerceAtLeast(1)
                            val placeable = measurable.measure(Constraints.fixed(targetW, targetH))
                            layout(targetW, targetH) {
                                placeable.place(0, 0)
                            }
                        }
                        .graphicsLayer {
                            clip = false
                            val cx = animCenterX.value.takeIf { it.isFinite() } ?: 0f
                            val expand = animExpand.value.coerceIn(0f, 1f)
                            val vAbs = abs(velNormState).coerceIn(0f, 1f)
                            val baseW = animWidth.value.takeIf { it.isFinite() && it > 0f } ?: 44f
                            val activeW = baseW + extraDropletWidthPx
                            val curW = topNavLerpFloat(baseW, activeW, expand) *
                                (1f + vAbs * 0.14f * expand)
                            translationX = cx - curW * 0.5f
                        }
                        .drawBackdrop(
                            backdrop = tabsBackdrop,
                            shape = { CircleShape },
                            effects = {
                                val minDim = minOf(size.width, size.height)
                                if (minDim > 1f) {
                                    val defaultCfg = LiquidGlassNavBarConfig.Default
                                    val expand = animExpand.value.coerceIn(0f, 1f)
                                    if (defaultCfg.vibrancy && expand > 0.02f) {
                                        vibrancy()
                                    }
                                    val targetH = defaultCfg.refractionHeightDp.dp.toPx()
                                    val targetA = defaultCfg.refractionAmountDp.dp.toPx()
                                    val safeRefH = (targetH * expand).coerceIn(0f, (minDim * 0.34f).coerceAtLeast(0f))
                                    val safeRefA = (targetA * expand).coerceIn(0f, (minDim * 0.48f).coerceAtLeast(0f))
                                    if (safeRefH >= 0.75f && safeRefA >= 0.75f) {
                                        lens(
                                            refractionHeight = safeRefH,
                                            refractionAmount = safeRefA,
                                            depthEffect = defaultCfg.depthEffect,
                                            chromaticAberration = defaultCfg.chromaticAberration
                                        )
                                    }
                                }
                            },
                            highlight = {
                                val expand = animExpand.value.coerceIn(0f, 1f)
                                if (configState.value.edgeHighlight && expand > 0.02f) {
                                    Highlight(
                                        width = 0.75.dp,
                                        alpha = (0.90f * expand).coerceIn(0f, 1f),
                                        style = HighlightStyle.Default
                                    )
                                } else null
                            },
                            shadow = {
                                val expand = animExpand.value.coerceIn(0f, 1f)
                                if (configState.value.shadowEnabled && expand > 0.02f) {
                                    Shadow(
                                        radius = 10.dp,
                                        offset = DpOffset(0.dp, 3.dp),
                                        color = Color.Black.copy(alpha = (0.16f * expand).coerceIn(0f, 1f))
                                    )
                                } else null
                            },
                            onDrawSurface = {
                                val expand = animExpand.value.coerceIn(0f, 1f)
                                if (expand > 0.02f) {
                                    drawRect(
                                        Color.White.copy(
                                            alpha = (if (isDarkState.value) 0.10f else 0.05f) * expand
                                        )
                                    )
                                }
                            }
                        )
                )
            }
        }
    }
}

@Composable
private fun TabletFloatingSearchBarPill(
    query: String,
    isTyping: Boolean,
    focusToken: Long = 0L,
    onQueryChange: (String) -> Unit,
    onSubmit: (String) -> Unit,
    onFocusClick: () -> Unit,
    onClearClick: () -> Unit,
    onVoiceClick: () -> Unit,
    screenBackdrop: Backdrop?,
    navBarConfig: LiquidGlassNavBarConfig,
    maxPillWidth: Dp
) {
    val onSurface = MaterialTheme.colorScheme.onSurface
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    var fieldValue by remember {
        mutableStateOf(TextFieldValue(text = query, selection = TextRange(query.length)))
    }
    if (fieldValue.text != query) {
        fieldValue = TextFieldValue(text = query, selection = TextRange(query.length))
    }

    LaunchedEffect(isTyping, focusToken) {
        if (isTyping) {
            kotlinx.coroutines.yield()
            runCatching { focusRequester.requestFocus() }
            keyboardController?.show()
        } else {
            focusManager.clearFocus(force = false)
            keyboardController?.hide()
        }
    }

    TabletLiquidGlassPillSurface(
        screenBackdrop = screenBackdrop,
        navBarConfig = navBarConfig,
        modifier = Modifier
            .height(TABLET_TOP_PILL_HEIGHT)
            .width(maxPillWidth)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 15.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
                tint = muted,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(9.dp))
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .then(
                        if (!isTyping) Modifier.clickable(interactionSource = null, indication = null) { onFocusClick() }
                        else Modifier
                    ),
                contentAlignment = Alignment.CenterStart
            ) {
                if (fieldValue.text.isEmpty()) {
                    Text(
                        text = stringResource(R.string.search_placeholder),
                        color = muted,
                        fontSize = 15.sp,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (isTyping) {
                    BasicTextField(
                        value = fieldValue,
                        onValueChange = { updated ->
                            fieldValue = updated
                            onQueryChange(updated.text)
                        },
                        singleLine = true,
                        textStyle = TextStyle(
                            fontFamily = IosFontFamily,
                            color = onSurface,
                            fontSize = 15.sp,
                            textDirection = TextDirection.ContentOrLtr
                        ),
                        cursorBrush = SolidColor(TABLET_ACTIVE_BLUE),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                keyboardController?.hide()
                                focusManager.clearFocus(force = true)
                                onSubmit(fieldValue.text)
                            }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester)
                    )
                } else if (fieldValue.text.isNotEmpty()) {
                    Text(
                        text = fieldValue.text,
                        style = TextStyle(
                            fontFamily = IosFontFamily,
                            color = onSurface,
                            fontSize = 15.sp,
                            textDirection = TextDirection.ContentOrLtr
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            if (query.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClick = onClearClick),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.common_clear),
                        tint = muted,
                        modifier = Modifier.size(18.dp)
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClick = onVoiceClick),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = stringResource(R.string.search_voice_cd),
                        tint = muted,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
internal fun TabletAccountAvatarButton(
    updatesCount: Int,
    backdrop: Backdrop?,
    isActive: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    buttonSize: Dp = 40.dp,
    avatarSize: Dp = 31.dp
) {
    val isDark = LocalAppColors.current.isDark
    val buttonsStyle = LocalLiquidGlassConfig.current.buttonsAndPillsStyle
    val avatarModel = LocalUserAvatarModel.current
    val accountLabel = stringResource(R.string.settings_account)
    val canvasBackground = if (isDark) Color.Black else Color.White
    val useLiveBackdrop = backdrop != null && isActive && buttonsStyle != GlassSurfaceStyle.SOLID

    val glassSurface = if (isDark) {
        Color(0xFF1C1C1E).copy(alpha = 0.42f)
    } else {
        Color.White.copy(alpha = 0.44f)
    }
    val solidFill = if (isDark) Color(0xFF2C2C2E) else Color.White
    val solidBorder = if (isDark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.10f)

    Box(
        modifier = modifier
            .size(buttonSize)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = accountLabel
                onClick(label = accountLabel) {
                    onClick()
                    true
                }
            }
            .pressScale(0.94f)
            .clickable(interactionSource = null, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        val circleModifier = when {
            !useLiveBackdrop -> Modifier
                .matchParentSize()
                .shadow(8.dp, CircleShape, clip = false)
                .clip(CircleShape)
                .background(solidFill)
                .border(0.75.dp, solidBorder, CircleShape)
            buttonsStyle == GlassSurfaceStyle.FROSTED -> Modifier
                .matchParentSize()
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { CircleShape },
                    effects = {
                        if (minOf(size.width, size.height) > 1f) {
                            vibrancy()
                            blur(12.dp.toPx())
                        }
                    },
                    highlight = {
                        Highlight(
                            width = 0.85.dp,
                            alpha = if (isDark) 0.58f else 0.78f,
                            style = HighlightStyle.Default
                        )
                    },
                    shadow = {
                        Shadow(
                            radius = 8.dp,
                            offset = DpOffset(0.dp, 3.dp),
                            color = Color.Black.copy(alpha = if (isDark) 0.26f else 0.14f)
                        )
                    },
                    onDrawSurface = { drawRect(glassSurface) }
                )
            else -> Modifier
                .matchParentSize()
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { CircleShape },
                    effects = {
                        val minDim = minOf(size.width, size.height)
                        if (minDim > 1f) {
                            vibrancy()
                            blur(1.5.dp.toPx())
                            val safeRefH = 12.dp.toPx().coerceAtMost((minDim * 0.34f).coerceAtLeast(0f))
                            val safeRefA = 22.dp.toPx().coerceAtLeast(0f)
                            if (safeRefH >= 0.75f && safeRefA >= 0.75f) {
                                lens(
                                    refractionHeight = safeRefH,
                                    refractionAmount = safeRefA,
                                    depthEffect = true,
                                    chromaticAberration = true
                                )
                            }
                        }
                    },
                    highlight = {
                        Highlight(
                            width = 0.85.dp,
                            alpha = if (isDark) 0.85f else 0.95f,
                            style = HighlightStyle.Default
                        )
                    },
                    shadow = {
                        Shadow(
                            radius = 8.dp,
                            offset = DpOffset(0.dp, 3.dp),
                            color = Color.Black.copy(alpha = if (isDark) 0.26f else 0.14f)
                        )
                    },
                    onDrawSurface = { drawRect(glassSurface) }
                )
        }

        Box(modifier = circleModifier)
        ProfileAvatarContent(
            avatarModel = avatarModel,
            tint = TABLET_ACTIVE_BLUE,
            iconSize = (avatarSize * 0.62f),
            contentDescription = accountLabel,
            modifier = Modifier
                .size(avatarSize)
                .clip(CircleShape)
        )

        if (updatesCount > 0) {
            val badgeText = if (updatesCount > 99) "99+" else updatesCount.toString()
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 3.dp, y = (-3).dp)
                    .defaultMinSize(minWidth = 17.dp, minHeight = 17.dp)
                    .clip(CircleShape)
                    .background(TABLET_BADGE_RED)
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

@Composable
fun TabletDetailFloatingActionPill(
    appInfo: AppInfo,
    title: String,
    iconUrl: String?,
    forcedMirror: DownloadSourceId?,
    screenBackdrop: Backdrop?,
    navBarConfig: LiquidGlassNavBarConfig,
    onScrollToTop: () -> Unit,
    modifier: Modifier = Modifier
) {
    TabletLiquidGlassPillSurface(
        screenBackdrop = screenBackdrop,
        navBarConfig = navBarConfig,
        modifier = modifier
            .height(58.dp)
            .widthIn(min = 300.dp, max = 420.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 10.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .clickable(onClick = onScrollToTop)
                    .padding(end = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SquircleAppIcon(
                    url = iconUrl ?: appInfo.iconUrl,
                    name = title,
                    size = 38.dp
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = title,
                    color = MaterialTheme.colorScheme.onSurface,
                    style = TextStyle(
                        fontFamily = IosFontFamily,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        textDirection = TextDirection.ContentOrLtr
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(Modifier.width(4.dp))
            IosAppActionButton(
                app = appInfo,
                variant = IosActionButtonVariant.PRIMARY_BLUE,
                forcedMirror = forcedMirror
            )
        }
    }
}
