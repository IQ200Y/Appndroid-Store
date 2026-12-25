package com.ios27.appstore.ui.components

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.group
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.ios27.appstore.R
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.remote.play.PlayAuthState
import com.ios27.appstore.data.settings.AppTab
import com.ios27.appstore.data.settings.CurrencyRepository
import com.ios27.appstore.data.settings.DeviceGlassCapabilities
import com.ios27.appstore.data.settings.EffectiveLiquidGlassConfig
import com.ios27.appstore.data.settings.GlassSurfaceStyle
import com.ios27.appstore.data.settings.LiquidGlassConfig
import com.ios27.appstore.data.settings.LiquidGlassNavBarConfig
import com.ios27.appstore.data.settings.NavBarDisplayMode
import com.ios27.appstore.data.settings.NavBarGlassStyle
import com.ios27.appstore.data.settings.NavBarPosition
import com.ios27.appstore.data.settings.PriceFormatter
import com.ios27.appstore.data.settings.PurchasesUiState
import com.ios27.appstore.data.settings.SettingsRepository
import com.ios27.appstore.data.settings.SideNavBarEdge
import com.ios27.appstore.installer.root.GeoBlockAlert
import com.ios27.appstore.ui.theme.LocalAppColors
import com.ios27.appstore.ui.theme.LocalAppWindowLayout
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/* -------------------------------------------------------------------------- *
 * Sub-Page 0: Liquid Glass & Effects Hub
 * -------------------------------------------------------------------------- */

@Composable
internal fun LiquidGlassEffectsHubSubPage(
    topContentPadding: Dp,
    bottomContentPadding: Dp,
    storedConfig: LiquidGlassConfig,
    navBarConfig: LiquidGlassNavBarConfig,
    effectiveConfig: EffectiveLiquidGlassConfig,
    advancedCustomizationEnabled: Boolean = false,
    tabOrder: List<AppTab>,
    sideNavBarEdge: SideNavBarEdge = SideNavBarEdge.RIGHT,
    sideNavBarVerticalBias: Float = SettingsRepository.DEFAULT_SIDE_NAV_BAR_VERTICAL_BIAS,
    onApplyPreset: (GlassSurfaceStyle) -> Unit,
    onUpdateLiquidGlassConfig: ((LiquidGlassConfig) -> LiquidGlassConfig) -> Unit,
    onUpdateNavBarConfig: ((LiquidGlassNavBarConfig) -> LiquidGlassNavBarConfig) -> Unit,
    onSetApplyBarTuningToAll: (Boolean) -> Unit = {},
    onSetCustomSurfaceTuning: (com.ios27.appstore.data.settings.GlassSurfaceSection, com.ios27.appstore.data.settings.GlassSurfaceOpticalTuning?) -> Unit = { _, _ -> },
    onSetSideNavBarEdge: (SideNavBarEdge) -> Unit = {},
    onSetSideNavBarVerticalBias: (Float) -> Unit = {},
    onMoveTab: (Int, Int) -> Unit,
    onResetTabOrder: () -> Unit,
    scrollState: ScrollState = rememberScrollState()
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val isDark = LocalAppColors.current.isDark
    val haptics = LocalHapticFeedback.current
    val canvasBackground = if (isDark) Color(0xFF000000) else Color(0xFFF2F2F7)
    val capabilities = remember(context) {
        DeviceGlassCapabilities.detect(context)
    }

    val safeTabOrder = remember(tabOrder) {
        (tabOrder + AppTab.DefaultOrder).distinct()
    }
    val tabOrderSummary = safeTabOrder.map { tab ->
        when (tab) {
            AppTab.TODAY -> stringResource(R.string.tab_today)
            AppTab.GAMES -> stringResource(R.string.tab_games)
            AppTab.APPS -> stringResource(R.string.tab_apps)
            AppTab.ARCADE -> stringResource(R.string.tab_arcade)
            AppTab.SEARCH -> stringResource(R.string.tab_search)
        }
    }.joinToString(" · ")

    var navOrderExpanded by remember { mutableStateOf(false) }
    val navOrderChevronRotation by animateFloatAsState(
        targetValue = if (navOrderExpanded) 180f else 0f,
        label = "NavOrderChevron"
    )

    var barTuningExpanded by remember { mutableStateOf(false) }
    val chevronRotation by animateFloatAsState(
        targetValue = if (barTuningExpanded) 180f else 0f,
        label = "BarTuningChevron"
    )

    var previewSlotTopInScrollPx by remember { mutableFloatStateOf(-1f) }
    var navSectionEndInScrollPx by remember { mutableFloatStateOf(-1f) }
    var buttonsSectionTopPx by remember { mutableFloatStateOf(-1f) }

    val expandedSections = remember {
        androidx.compose.runtime.mutableStateMapOf<com.ios27.appstore.data.settings.GlassSurfaceSection, Boolean>()
    }
    LaunchedEffect(advancedCustomizationEnabled) {
        if (!advancedCustomizationEnabled) {
            expandedSections.clear()
        }
    }

    val liveSectionTunings = remember {
        androidx.compose.runtime.mutableStateMapOf<com.ios27.appstore.data.settings.GlassSurfaceSection, com.ios27.appstore.data.settings.GlassSurfaceOpticalTuning>()
    }
    val sectionPreviewTopY = remember {
        androidx.compose.runtime.mutableStateMapOf<com.ios27.appstore.data.settings.GlassSurfaceSection, Float>()
    }
    val sectionBottomY = remember {
        androidx.compose.runtime.mutableStateMapOf<com.ios27.appstore.data.settings.GlassSurfaceSection, Float>()
    }
    val sectionInViewport = remember {
        androidx.compose.runtime.mutableStateMapOf<com.ios27.appstore.data.settings.GlassSurfaceSection, Boolean>()
    }
    val windowHeightPx = with(density) { LocalConfiguration.current.screenHeightDp.dp.toPx() }
    val viewportBufferPx = with(density) { 80.dp.toPx() }

    fun resolvedPreviewTuningFor(
        section: com.ios27.appstore.data.settings.GlassSurfaceSection
    ): com.ios27.appstore.data.settings.GlassSurfaceOpticalTuning? {
        if (!advancedCustomizationEnabled) return null
        liveSectionTunings[section]?.let { return it }
        storedConfig.customTuningFor(section)?.let { return it }
        return if (storedConfig.applyBarTuningToAll) {
            com.ios27.appstore.data.settings.GlassSurfaceOpticalTuning.fromNavBar(navBarConfig)
        } else {
            null
        }
    }

    fun sectionStyleFor(section: com.ios27.appstore.data.settings.GlassSurfaceSection): GlassSurfaceStyle = when (section) {
        com.ios27.appstore.data.settings.GlassSurfaceSection.BUTTONS -> storedConfig.buttonsAndPillsStyle
        com.ios27.appstore.data.settings.GlassSurfaceSection.POPUPS -> storedConfig.popupsAndMenusStyle
        com.ios27.appstore.data.settings.GlassSurfaceSection.CONTROLS -> storedConfig.controlsStyle
        com.ios27.appstore.data.settings.GlassSurfaceSection.CARDS -> storedConfig.cardsAndToolbarsStyle
    }

    val pinTriggerOffsetPx = with(density) { 8.dp.toPx() }
    val pinReleaseMarginPx = with(density) { 140.dp.toPx() }
    val activePinnedLowerSection by remember(
        scrollState,
        advancedCustomizationEnabled,
        storedConfig.buttonsAndPillsStyle,
        storedConfig.popupsAndMenusStyle,
        storedConfig.controlsStyle,
        storedConfig.cardsAndToolbarsStyle,
        pinTriggerOffsetPx,
        pinReleaseMarginPx
    ) {
        androidx.compose.runtime.derivedStateOf {
            if (!advancedCustomizationEnabled) return@derivedStateOf null
            val scrollY = scrollState.value.toFloat()
            com.ios27.appstore.data.settings.GlassSurfaceSection.entries.firstOrNull { sec ->
                if (expandedSections[sec] != true) return@firstOrNull false
                if (sectionStyleFor(sec) == GlassSurfaceStyle.SOLID) return@firstOrNull false
                val topY = sectionPreviewTopY[sec] ?: return@firstOrNull false
                val botY = sectionBottomY[sec] ?: return@firstOrNull false
                scrollY > (topY + pinTriggerOffsetPx) && scrollY < (botY - pinReleaseMarginPx)
            }
        }
    }

    val activePreset: GlassSurfaceStyle? = when {
        storedConfig.buttonsAndPillsStyle == GlassSurfaceStyle.LIQUID_GLASS &&
            storedConfig.popupsAndMenusStyle == GlassSurfaceStyle.LIQUID_GLASS &&
            storedConfig.controlsStyle == GlassSurfaceStyle.LIQUID_GLASS &&
            storedConfig.cardsAndToolbarsStyle == GlassSurfaceStyle.LIQUID_GLASS &&
            navBarConfig.styleMode == NavBarGlassStyle.LIQUID -> GlassSurfaceStyle.LIQUID_GLASS

        storedConfig.buttonsAndPillsStyle == GlassSurfaceStyle.FROSTED &&
            storedConfig.popupsAndMenusStyle == GlassSurfaceStyle.FROSTED &&
            storedConfig.controlsStyle == GlassSurfaceStyle.FROSTED &&
            storedConfig.cardsAndToolbarsStyle == GlassSurfaceStyle.FROSTED &&
            navBarConfig.styleMode == NavBarGlassStyle.FROSTED -> GlassSurfaceStyle.FROSTED

        storedConfig.buttonsAndPillsStyle == GlassSurfaceStyle.SOLID &&
            storedConfig.popupsAndMenusStyle == GlassSurfaceStyle.SOLID &&
            storedConfig.controlsStyle == GlassSurfaceStyle.SOLID &&
            storedConfig.cardsAndToolbarsStyle == GlassSurfaceStyle.SOLID &&
            navBarConfig.styleMode == NavBarGlassStyle.SOLID -> GlassSurfaceStyle.SOLID

        else -> null
    }

    val navStyleMode = navBarConfig.styleMode
    val hasNavTuningSliders = navStyleMode != NavBarGlassStyle.SOLID
    // In-memory draft config for 120Hz Bar Tuning slider drags; persists cleanly on release
    // and syncs immediately when external resets/presets update navBarConfig.
    var liveNavBarConfig by remember { mutableStateOf(navBarConfig) }
    LaunchedEffect(navBarConfig) {
        liveNavBarConfig = navBarConfig
    }
    var liveSideVerticalBias by remember { mutableFloatStateOf(sideNavBarVerticalBias) }
    LaunchedEffect(sideNavBarVerticalBias) {
        liveSideVerticalBias = sideNavBarVerticalBias
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(canvasBackground)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(
                    top = topContentPadding + 6.dp,
                    start = 16.dp,
                    end = 16.dp,
                    bottom = bottomContentPadding
                )
        ) {
            // Performance Mode Selector (Quality / Balanced / Performance)
            val appSettings by com.ios27.appstore.data.settings.SettingsRepository.settings.collectAsState()
            val currentPerfMode = appSettings.performanceMode
            val isPerfOverride = currentPerfMode == com.ios27.appstore.data.settings.PerformanceMode.PERFORMANCE
            val checkBlue = if (isDark) Color(0xFF0A84FF) else Color(0xFF007AFF)

            IosSettingsSectionTitle(stringResource(R.string.settings_performance_section))
            IosSettingsCard {
                PerformanceModeOptionRow(
                    title = stringResource(R.string.performance_mode_quality_title),
                    subtitle = stringResource(R.string.performance_mode_quality_desc),
                    selected = currentPerfMode == com.ios27.appstore.data.settings.PerformanceMode.QUALITY,
                    checkColor = checkBlue,
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        com.ios27.appstore.data.settings.SettingsRepository.setPerformanceMode(
                            context,
                            com.ios27.appstore.data.settings.PerformanceMode.QUALITY
                        )
                    }
                )
                IosSettingsDivider()
                PerformanceModeOptionRow(
                    title = stringResource(R.string.performance_mode_balanced_title),
                    subtitle = stringResource(R.string.performance_mode_balanced_desc),
                    selected = currentPerfMode == com.ios27.appstore.data.settings.PerformanceMode.BALANCED,
                    checkColor = checkBlue,
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        com.ios27.appstore.data.settings.SettingsRepository.setPerformanceMode(
                            context,
                            com.ios27.appstore.data.settings.PerformanceMode.BALANCED
                        )
                    }
                )
                IosSettingsDivider()
                PerformanceModeOptionRow(
                    title = stringResource(R.string.performance_mode_performance_title),
                    subtitle = stringResource(R.string.performance_mode_performance_desc),
                    selected = isPerfOverride,
                    checkColor = checkBlue,
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        com.ios27.appstore.data.settings.SettingsRepository.setPerformanceMode(
                            context,
                            com.ios27.appstore.data.settings.PerformanceMode.PERFORMANCE
                        )
                    }
                )
            }
            if (isPerfOverride) {
                IosSettingsSectionFooter(stringResource(R.string.performance_mode_overrides_glass_hint))
            }

            Spacer(Modifier.height(20.dp))

            // Quick Style Presets Segmented Control (dimmed & non-interactive while Performance Mode overrides glass)
            IosSettingsSectionTitle(stringResource(R.string.glass_quick_style_presets))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { alpha = if (isPerfOverride) 0.45f else 1f }
            ) {
                GlassPresetPillBar(
                    activePreset = activePreset,
                    isDark = isDark,
                    enabled = !isPerfOverride,
                    onSelectPreset = { style ->
                        if (!isPerfOverride) {
                            onApplyPreset(style)
                        }
                    }
                )
            }

            if (effectiveConfig.isFallbackActive) {
                Spacer(Modifier.height(12.dp))
                GlassFallbackStatusBanner(
                    reason = capabilities.reasonLabel,
                    isDark = isDark
                )
            }

            if (effectiveConfig.isBatterySaverOverrideActive) {
                Spacer(Modifier.height(12.dp))
                BatterySaverGlassActiveBanner(isDark = isDark)
            }

            Spacer(Modifier.height(20.dp))

            // Group 1: Navigation Bar (reserves exact in-flow space for the single sticky live preview)
            val isPortraitOrientation = isPortraitDeviceOrientation()
            val isPortraitSidePreview = isPortraitOrientation && navBarConfig.barPosition == NavBarPosition.SIDE
            val previewSlotHeight by animateDpAsState(
                targetValue = if (isPortraitSidePreview) 326.dp else 184.dp,
                animationSpec = spring(dampingRatio = 0.82f, stiffness = 340f),
                label = "navPreviewSlotHeight"
            )
            IosSettingsSectionTitle(stringResource(R.string.glass_navigation_bar))
            Spacer(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(previewSlotHeight)
                    .onGloballyPositioned { coords ->
                        previewSlotTopInScrollPx = coords.positionInParent().y
                    }
            )
            Spacer(Modifier.height(14.dp))

            // Bar Position (Auto / Top / Bottom / Side)
            IosSettingsSectionTitle(stringResource(R.string.glass_nav_bar_position))
            NavBarPositionPillBar(
                selectedPosition = navBarConfig.barPosition,
                isDark = isDark,
                onSelectPosition = { pos ->
                    onUpdateNavBarConfig { it.copy(barPosition = pos) }
                }
            )
            AnimatedVisibility(
                visible = navBarConfig.barPosition == NavBarPosition.SIDE,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                SideNavBarOptionsBlock(
                    edge = sideNavBarEdge,
                    verticalBias = liveSideVerticalBias,
                    isDark = isDark,
                    onSelectEdge = onSetSideNavBarEdge,
                    onVerticalBiasChange = { liveSideVerticalBias = it },
                    onVerticalBiasCommit = { onSetSideNavBarVerticalBias(liveSideVerticalBias) }
                )
            }
            Spacer(Modifier.height(14.dp))

            // Tab Display (Auto / Icons & Labels / Icons Only / Labels Only + inline Navigation Bar Order)
            val isSideMode = navBarConfig.barPosition == NavBarPosition.SIDE
            IosSettingsSectionTitle(stringResource(R.string.glass_nav_tab_display))
            IosSettingsCard {
                NavBarDisplayModeRows(
                    displayMode = navBarConfig.displayMode,
                    enabled = !isSideMode,
                    onSelectDisplayMode = { mode ->
                        onUpdateNavBarConfig { it.copy(displayMode = mode) }
                    }
                )

                IosSettingsDivider()

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { navOrderExpanded = !navOrderExpanded }
                        .padding(horizontal = 16.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.settings_navigation_bar_order),
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(Modifier.height(1.dp))
                        Text(
                            text = tabOrderSummary,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = stringResource(R.string.settings_navigation_bar_order),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(22.dp)
                            .rotate(navOrderChevronRotation)
                    )
                }

                AnimatedVisibility(
                    visible = navOrderExpanded,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        IosSettingsDivider()
                        NavBarOrderInlineContent(
                            tabOrder = safeTabOrder,
                            onMoveTab = onMoveTab,
                            onResetTabOrder = onResetTabOrder
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))

            IosSettingsCard {
                NavBarStyleModeRows(
                    styleMode = navStyleMode,
                    onSelectStyle = { mode ->
                        onUpdateNavBarConfig { it.copy(styleMode = mode) }
                    }
                )

                IosSettingsDivider()

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { barTuningExpanded = !barTuningExpanded }
                        .padding(horizontal = 16.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.glass_bar_tuning_effects),
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(Modifier.height(1.dp))
                        Text(
                            text = stringResource(R.string.glass_bar_tuning_subtitle),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = if (barTuningExpanded) {
                            stringResource(R.string.glass_collapse_bar_tuning)
                        } else {
                            stringResource(R.string.glass_expand_bar_tuning)
                        },
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(22.dp)
                            .rotate(chevronRotation)
                    )
                }

                AnimatedVisibility(
                    visible = barTuningExpanded,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        if (advancedCustomizationEnabled) {
                            IosSettingsDivider()
                            GlassEffectToggleRow(
                                title = stringResource(R.string.settings_lg_apply_bar_tuning_to_all),
                                subtitle = stringResource(R.string.settings_lg_apply_bar_tuning_to_all_subtitle),
                                checked = storedConfig.applyBarTuningToAll,
                                enabled = !isPerfOverride,
                                onCheckedChange = { enabled ->
                                    onSetApplyBarTuningToAll(enabled)
                                }
                            )
                        }
                        IosSettingsDivider()
                        NavBarTuningSlidersContent(
                            navBarConfig = liveNavBarConfig,
                            onLiveNavBarConfigChange = { transform ->
                                liveNavBarConfig = transform(liveNavBarConfig)
                            },
                            onCommitNavBarConfig = {
                                val committed = liveNavBarConfig
                                onUpdateNavBarConfig {
                                    it.copy(
                                        barWidthLevel = committed.clampedBarWidthLevel,
                                        blurRadiusDp = committed.blurRadiusDp,
                                        refractionHeightDp = committed.refractionHeightDp,
                                        refractionAmountDp = committed.refractionAmountDp,
                                        tintOpacity = committed.tintOpacity
                                    )
                                }
                            }
                        )
                        IosSettingsDivider()
                        NavBarEffectsRowsContent(
                            navBarConfig = navBarConfig,
                            onUpdateNavBarConfig = onUpdateNavBarConfig
                        )
                    }
                }
            }

            // Section end marker: sticky Navigation Bar preview glides smoothly up past this point.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .onGloballyPositioned { coords ->
                        navSectionEndInScrollPx = coords.positionInParent().y
                    }
            )

            Spacer(Modifier.height(21.dp))

        // Group 2: Buttons & Floating Pills
        val buttonsSection = com.ios27.appstore.data.settings.GlassSurfaceSection.BUTTONS
        IosSettingsSectionTitle(
            text = stringResource(R.string.glass_buttons_floating_pills),
            modifier = Modifier.onGloballyPositioned { coords ->
                buttonsSectionTopPx = coords.positionInParent().y
            },
            trailing = if (advancedCustomizationEnabled) {
                sectionHeaderBadge(
                    section = buttonsSection,
                    sectionStyle = storedConfig.buttonsAndPillsStyle,
                    storedConfig = storedConfig,
                    isPerfOverride = isPerfOverride
                )
            } else {
                null
            }
        )
        GlassSectionInlinePreview(
            section = buttonsSection,
            sectionStyle = storedConfig.buttonsAndPillsStyle,
            liveTuning = resolvedPreviewTuningFor(buttonsSection),
            effectiveConfig = effectiveConfig,
            isPreviewActive = (sectionInViewport[buttonsSection] ?: true) && activePinnedLowerSection != buttonsSection,
            modifier = Modifier.onGloballyPositioned { coords ->
                sectionPreviewTopY[buttonsSection] = coords.positionInParent().y
                val bounds = coords.boundsInWindow()
                val visible = bounds.bottom > -viewportBufferPx && bounds.top < windowHeightPx + viewportBufferPx
                if (sectionInViewport[buttonsSection] != visible) {
                    sectionInViewport[buttonsSection] = visible
                }
            }
        )
        Spacer(Modifier.height(10.dp))
        GlassSurfaceStyleSelectorCard(
            selectedStyle = storedConfig.buttonsAndPillsStyle,
            enabled = !isPerfOverride,
            onSelectStyle = { style ->
                onUpdateLiquidGlassConfig { it.copy(buttonsAndPillsStyle = style) }
            },
            footerContent = if (advancedCustomizationEnabled) {
                {
                    GlassSectionTuningDisclosure(
                        section = buttonsSection,
                        sectionStyle = storedConfig.buttonsAndPillsStyle,
                        storedConfig = storedConfig,
                        navBarConfig = navBarConfig,
                        isPerfOverride = isPerfOverride,
                        expanded = expandedSections[buttonsSection] == true,
                        onExpandedChange = { expandedSections[buttonsSection] = it },
                        onLiveTuningChange = { live ->
                            if (live == null) liveSectionTunings.remove(buttonsSection)
                            else liveSectionTunings[buttonsSection] = live
                        },
                        onSetCustomSurfaceTuning = onSetCustomSurfaceTuning
                    )
                }
            } else {
                null
            }
        )
        IosSettingsSectionFooter(stringResource(R.string.glass_buttons_floating_pills_footer))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .onGloballyPositioned { coords ->
                    sectionBottomY[buttonsSection] = coords.positionInParent().y
                }
        )

        Spacer(Modifier.height(16.dp))

        // Group 3: Popups & Menus
        val popupsSection = com.ios27.appstore.data.settings.GlassSurfaceSection.POPUPS
        IosSettingsSectionTitle(
            text = stringResource(R.string.glass_popups_menus),
            trailing = if (advancedCustomizationEnabled) {
                sectionHeaderBadge(
                    section = popupsSection,
                    sectionStyle = storedConfig.popupsAndMenusStyle,
                    storedConfig = storedConfig,
                    isPerfOverride = isPerfOverride
                )
            } else {
                null
            }
        )
        GlassSectionInlinePreview(
            section = popupsSection,
            sectionStyle = storedConfig.popupsAndMenusStyle,
            liveTuning = resolvedPreviewTuningFor(popupsSection),
            effectiveConfig = effectiveConfig,
            isPreviewActive = (sectionInViewport[popupsSection] ?: true) && activePinnedLowerSection != popupsSection,
            modifier = Modifier.onGloballyPositioned { coords ->
                sectionPreviewTopY[popupsSection] = coords.positionInParent().y
                val bounds = coords.boundsInWindow()
                val visible = bounds.bottom > -viewportBufferPx && bounds.top < windowHeightPx + viewportBufferPx
                if (sectionInViewport[popupsSection] != visible) {
                    sectionInViewport[popupsSection] = visible
                }
            }
        )
        Spacer(Modifier.height(10.dp))
        GlassSurfaceStyleSelectorCard(
            selectedStyle = storedConfig.popupsAndMenusStyle,
            enabled = !isPerfOverride,
            onSelectStyle = { style ->
                onUpdateLiquidGlassConfig { it.copy(popupsAndMenusStyle = style) }
            },
            footerContent = if (advancedCustomizationEnabled) {
                {
                    GlassSectionTuningDisclosure(
                        section = popupsSection,
                        sectionStyle = storedConfig.popupsAndMenusStyle,
                        storedConfig = storedConfig,
                        navBarConfig = navBarConfig,
                        isPerfOverride = isPerfOverride,
                        expanded = expandedSections[popupsSection] == true,
                        onExpandedChange = { expandedSections[popupsSection] = it },
                        onLiveTuningChange = { live ->
                            if (live == null) liveSectionTunings.remove(popupsSection)
                            else liveSectionTunings[popupsSection] = live
                        },
                        onSetCustomSurfaceTuning = onSetCustomSurfaceTuning
                    )
                }
            } else {
                null
            }
        )
        IosSettingsSectionFooter(stringResource(R.string.glass_popups_menus_footer))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .onGloballyPositioned { coords ->
                    sectionBottomY[popupsSection] = coords.positionInParent().y
                }
        )

        Spacer(Modifier.height(16.dp))

        // Group 4: Switches, Sliders & Cards
        val controlsSection = com.ios27.appstore.data.settings.GlassSurfaceSection.CONTROLS
        IosSettingsSectionTitle(
            text = stringResource(R.string.glass_switches_sliders),
            trailing = if (advancedCustomizationEnabled) {
                sectionHeaderBadge(
                    section = controlsSection,
                    sectionStyle = storedConfig.controlsStyle,
                    storedConfig = storedConfig,
                    isPerfOverride = isPerfOverride
                )
            } else {
                null
            }
        )
        GlassSectionInlinePreview(
            section = controlsSection,
            sectionStyle = storedConfig.controlsStyle,
            liveTuning = resolvedPreviewTuningFor(controlsSection),
            effectiveConfig = effectiveConfig,
            isPreviewActive = (sectionInViewport[controlsSection] ?: true) && activePinnedLowerSection != controlsSection,
            modifier = Modifier.onGloballyPositioned { coords ->
                sectionPreviewTopY[controlsSection] = coords.positionInParent().y
                val bounds = coords.boundsInWindow()
                val visible = bounds.bottom > -viewportBufferPx && bounds.top < windowHeightPx + viewportBufferPx
                if (sectionInViewport[controlsSection] != visible) {
                    sectionInViewport[controlsSection] = visible
                }
            }
        )
        Spacer(Modifier.height(10.dp))
        GlassSurfaceStyleSelectorCard(
            selectedStyle = storedConfig.controlsStyle,
            enabled = !isPerfOverride,
            onSelectStyle = { style ->
                onUpdateLiquidGlassConfig { it.copy(controlsStyle = style) }
            },
            footerContent = if (advancedCustomizationEnabled) {
                {
                    GlassSectionTuningDisclosure(
                        section = controlsSection,
                        sectionStyle = storedConfig.controlsStyle,
                        storedConfig = storedConfig,
                        navBarConfig = navBarConfig,
                        isPerfOverride = isPerfOverride,
                        expanded = expandedSections[controlsSection] == true,
                        onExpandedChange = { expandedSections[controlsSection] = it },
                        onLiveTuningChange = { live ->
                            if (live == null) liveSectionTunings.remove(controlsSection)
                            else liveSectionTunings[controlsSection] = live
                        },
                        onSetCustomSurfaceTuning = onSetCustomSurfaceTuning
                    )
                }
            } else {
                null
            }
        )
        IosSettingsSectionFooter(stringResource(R.string.glass_switches_sliders_footer))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .onGloballyPositioned { coords ->
                    sectionBottomY[controlsSection] = coords.positionInParent().y
                }
        )

        Spacer(Modifier.height(14.dp))

        val cardsSection = com.ios27.appstore.data.settings.GlassSurfaceSection.CARDS
        IosSettingsSectionTitle(
            text = stringResource(R.string.glass_cards_sticky_bars),
            trailing = if (advancedCustomizationEnabled) {
                sectionHeaderBadge(
                    section = cardsSection,
                    sectionStyle = storedConfig.cardsAndToolbarsStyle,
                    storedConfig = storedConfig,
                    isPerfOverride = isPerfOverride
                )
            } else {
                null
            }
        )
        GlassSectionInlinePreview(
            section = cardsSection,
            sectionStyle = storedConfig.cardsAndToolbarsStyle,
            liveTuning = resolvedPreviewTuningFor(cardsSection),
            effectiveConfig = effectiveConfig,
            isPreviewActive = (sectionInViewport[cardsSection] ?: true) && activePinnedLowerSection != cardsSection,
            modifier = Modifier.onGloballyPositioned { coords ->
                sectionPreviewTopY[cardsSection] = coords.positionInParent().y
                val bounds = coords.boundsInWindow()
                val visible = bounds.bottom > -viewportBufferPx && bounds.top < windowHeightPx + viewportBufferPx
                if (sectionInViewport[cardsSection] != visible) {
                    sectionInViewport[cardsSection] = visible
                }
            }
        )
        Spacer(Modifier.height(10.dp))
        GlassSurfaceStyleSelectorCard(
            selectedStyle = storedConfig.cardsAndToolbarsStyle,
            enabled = !isPerfOverride,
            descriptionFor = { style ->
                when (style) {
                    GlassSurfaceStyle.LIQUID_GLASS -> stringResource(R.string.glass_surface_tier2_desc)
                    GlassSurfaceStyle.FROSTED -> stringResource(R.string.glass_surface_frosted_desc)
                    GlassSurfaceStyle.SOLID -> stringResource(R.string.glass_surface_solid_desc)
                }
            },
            onSelectStyle = { style ->
                onUpdateLiquidGlassConfig { it.copy(cardsAndToolbarsStyle = style) }
            },
            footerContent = if (advancedCustomizationEnabled) {
                {
                    GlassSectionTuningDisclosure(
                        section = cardsSection,
                        sectionStyle = storedConfig.cardsAndToolbarsStyle,
                        storedConfig = storedConfig,
                        navBarConfig = navBarConfig,
                        isPerfOverride = isPerfOverride,
                        expanded = expandedSections[cardsSection] == true,
                        onExpandedChange = { expandedSections[cardsSection] = it },
                        onLiveTuningChange = { live ->
                            if (live == null) liveSectionTunings.remove(cardsSection)
                            else liveSectionTunings[cardsSection] = live
                        },
                        onSetCustomSurfaceTuning = onSetCustomSurfaceTuning
                    )
                }
            } else {
                null
            }
        )
        IosSettingsSectionFooter(stringResource(R.string.glass_cards_sticky_bars_footer))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .onGloballyPositioned { coords ->
                    sectionBottomY[cardsSection] = coords.positionInParent().y
                }
        )

        Spacer(Modifier.height(16.dp))

        // Group 5: Interactive Physics & Performance
        IosSettingsSectionTitle(stringResource(R.string.glass_interactive_physics_perf))
        IosSettingsCard {
            GlassEffectToggleRow(
                title = stringResource(R.string.glass_interactive_drag_physics),
                subtitle = stringResource(R.string.glass_interactive_drag_physics_sub),
                checked = storedConfig.interactiveDragEnabled,
                onCheckedChange = { enabled ->
                    onUpdateLiquidGlassConfig { it.copy(interactiveDragEnabled = enabled) }
                }
            )
            IosSettingsDivider()

            GlassEffectToggleRow(
                title = stringResource(R.string.glass_liquid_droplet_contact),
                subtitle = stringResource(R.string.glass_liquid_droplet_contact_sub),
                checked = storedConfig.metaballContactEnabled,
                onCheckedChange = { enabled ->
                    onUpdateLiquidGlassConfig { it.copy(metaballContactEnabled = enabled) }
                }
            )
            IosSettingsDivider()

            GlassEffectToggleRow(
                title = stringResource(R.string.glass_auto_performance_fallback),
                subtitle = stringResource(R.string.glass_auto_performance_fallback_sub),
                checked = storedConfig.autoPerformanceFallback,
                onCheckedChange = { enabled ->
                    onUpdateLiquidGlassConfig { it.copy(autoPerformanceFallback = enabled) }
                }
            )
        }

        val hardwareStatusText = when {
            effectiveConfig.isFallbackActive ->
                stringResource(R.string.glass_active_fallback_fmt, capabilities.reasonLabel)
            capabilities.isWeakOrLegacyDevice && !storedConfig.autoPerformanceFallback ->
                stringResource(R.string.glass_fallback_overridden_fmt, capabilities.reasonLabel)
            else -> capabilities.reasonLabel
        }
        IosSettingsSectionFooter("${capabilities.formatHardwareSummary(context)} · $hardwareStatusText")
        }

        // Single live interactive Navigation Bar preview: isolated in its own composable scope so
        // scrollState.value reads never recompose the surrounding LiquidGlassSettingsPage.
        if (previewSlotTopInScrollPx >= 0f) {
            val previewNavBarConfig = effectiveConfig.navBarConfig.copy(
                blurRadiusDp = liveNavBarConfig.blurRadiusDp,
                refractionHeightDp = liveNavBarConfig.refractionHeightDp,
                refractionAmountDp = liveNavBarConfig.refractionAmountDp,
                tintOpacity = liveNavBarConfig.tintOpacity
            )
            PinnedNavPreviewOverlay(
                scrollState = scrollState,
                topContentPadding = topContentPadding,
                previewSlotTopInScrollPx = previewSlotTopInScrollPx,
                navSectionEndInScrollPx = navSectionEndInScrollPx,
                buttonsSectionTopPx = buttonsSectionTopPx,
                canvasBackground = canvasBackground,
                previewNavBarConfig = previewNavBarConfig,
                safeTabOrder = safeTabOrder,
                sideNavBarEdge = sideNavBarEdge,
                sideNavBarVerticalBias = liveSideVerticalBias
            )
        }

        // Single-slot top pinned preview for whichever lower section's Tuning & Effects is
        // actively expanded and scrolled past its inline preview (mutually exclusive with Nav Bar).
        AnimatedVisibility(
            visible = activePinnedLowerSection != null,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(150)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(top = topContentPadding + 2.dp)
                .zIndex(3f)
        ) {
            val pinnedSec = activePinnedLowerSection
            if (pinnedSec != null) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.matchParentSize()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .background(canvasBackground.copy(alpha = 0.96f))
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(16.dp)
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            canvasBackground.copy(alpha = 0.96f),
                                            Color.Transparent
                                        )
                                    )
                                )
                        )
                    }
                    GlassSectionInlinePreview(
                        section = pinnedSec,
                        sectionStyle = sectionStyleFor(pinnedSec),
                        liveTuning = resolvedPreviewTuningFor(pinnedSec),
                        effectiveConfig = effectiveConfig,
                        isPreviewActive = true,
                        modifier = Modifier
                            .padding(horizontal = 16.dp)
                            .padding(bottom = 10.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun PerformanceModeOptionRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    checkColor: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.5.sp,
                lineHeight = 16.5.sp
            )
        }
        if (selected) {
            Spacer(Modifier.width(10.dp))
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = checkColor,
                modifier = Modifier.size(19.dp)
            )
        }
    }
}

@Composable
private fun PinnedNavPreviewOverlay(
    scrollState: ScrollState,
    topContentPadding: Dp,
    previewSlotTopInScrollPx: Float,
    navSectionEndInScrollPx: Float,
    buttonsSectionTopPx: Float = -1f,
    canvasBackground: Color,
    previewNavBarConfig: com.ios27.appstore.data.settings.LiquidGlassNavBarConfig,
    safeTabOrder: List<AppTab>,
    sideNavBarEdge: SideNavBarEdge = SideNavBarEdge.RIGHT,
    sideNavBarVerticalBias: Float = SettingsRepository.DEFAULT_SIDE_NAV_BAR_VERTICAL_BIAS
) {
    val density = LocalDensity.current
    val topPadPx = with(density) { (topContentPadding + 6.dp).toPx() }
    val pinnedTopPx = with(density) { (topContentPadding + 2.dp).toPx() }
    val transitionDistPx = with(density) { 48.dp.toPx() }
    val hideLeadPx = with(density) { 120.dp.toPx() }
    val pinProgress by remember(scrollState, topPadPx, pinnedTopPx, previewSlotTopInScrollPx, transitionDistPx) {
        androidx.compose.runtime.derivedStateOf {
            val unpinnedTopPx = topPadPx + previewSlotTopInScrollPx - scrollState.value.toFloat()
            ((pinnedTopPx - unpinnedTopPx) / transitionDistPx).coerceIn(0f, 1f)
        }
    }
    val inLowerSections by remember(scrollState, buttonsSectionTopPx, hideLeadPx) {
        androidx.compose.runtime.derivedStateOf {
            buttonsSectionTopPx > 0f && scrollState.value.toFloat() >= (buttonsSectionTopPx - hideLeadPx)
        }
    }
    val overlayVisibilityAlpha by animateFloatAsState(
        targetValue = if (inLowerSections) 0f else 1f,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 420f),
        label = "pinnedNavPreviewVisibility"
    )
    if (overlayVisibilityAlpha <= 0.01f) return
    val isPortraitOrientation = isPortraitDeviceOrientation()
    val isPortraitSidePreview = isPortraitOrientation && previewNavBarConfig.barPosition == NavBarPosition.SIDE
    val unpinnedPreviewHeightDp by animateDpAsState(
        targetValue = if (isPortraitSidePreview) 298.dp else 156.dp,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = 340f),
        label = "unpinnedPreviewHeight"
    )
    val pinnedPreviewHeightDp by animateDpAsState(
        targetValue = if (isPortraitSidePreview) 188.dp else 114.dp,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = 340f),
        label = "pinnedPreviewHeight"
    )
    val previewHeightDp = lerp(unpinnedPreviewHeightDp, pinnedPreviewHeightDp, pinProgress)
    val pinnedHeightPx = with(density) { (previewHeightDp + 14.dp).toPx() }
    val captionAlpha = (1f - pinProgress * 1.45f).coerceIn(0f, 1f)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .offset {
                val scrollY = scrollState.value.toFloat()
                val unpinnedTopPx = topPadPx + previewSlotTopInScrollPx - scrollY
                val sectionEndScreenY = if (navSectionEndInScrollPx >= 0f) {
                    topPadPx + navSectionEndInScrollPx - scrollY
                } else {
                    Float.MAX_VALUE
                }
                val pushUpPx = ((pinnedTopPx + pinnedHeightPx) - sectionEndScreenY).coerceAtLeast(0f)
                val finalTopPx = maxOf(unpinnedTopPx, pinnedTopPx) - pushUpPx
                IntOffset(0, finalTopPx.roundToInt())
            }
            .graphicsLayer { alpha = overlayVisibilityAlpha }
            .zIndex(2f)
    ) {
        if (pinProgress > 0.01f && !isPortraitSidePreview) {
            Column(modifier = Modifier.matchParentSize()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .background(canvasBackground.copy(alpha = 0.96f * pinProgress))
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(16.dp)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    canvasBackground.copy(alpha = 0.96f * pinProgress),
                                    Color.Transparent
                                )
                            )
                        )
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = if (pinProgress > 0.01f && !isPortraitSidePreview) 10.dp else 0.dp)
        ) {
            RealisticLiquidGlassNavBarPreview(
                navBarConfig = previewNavBarConfig,
                tabOrder = safeTabOrder,
                sideNavBarEdge = sideNavBarEdge,
                sideNavBarVerticalBias = sideNavBarVerticalBias,
                interactive = true,
                previewHeight = previewHeightDp,
                floatingElevation = if (isPortraitSidePreview) 16.dp * pinProgress else 0.dp
            )
            if (captionAlpha > 0.01f) {
                Spacer(Modifier.height(6.dp * captionAlpha))
                Text(
                    text = stringResource(R.string.glass_tap_or_drag_try),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer { alpha = captionAlpha }
                )
            }
        }
    }
}

@Composable
private fun NavBarOrderInlineContent(
    tabOrder: List<AppTab>,
    onMoveTab: (Int, Int) -> Unit,
    onResetTabOrder: () -> Unit
) {
    val isDark = LocalAppColors.current.isDark
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val defaultRowHeightPx = with(density) { 50.dp.toPx() }
    val currentOrder by rememberUpdatedState(tabOrder)
    val currentOnMove by rememberUpdatedState(onMoveTab)

    var draggedTabId by remember { mutableStateOf<Int?>(null) }
    var activeDragIndex by remember { mutableIntStateOf(-1) }
    var dragAccumulatedY by remember { mutableFloatStateOf(0f) }
    var measuredRowHeightPx by remember { mutableFloatStateOf(defaultRowHeightPx) }

    Column(modifier = Modifier.fillMaxWidth()) {
        tabOrder.forEachIndexed { index, tab ->
            key(tab.id) {
                val currentIndex by rememberUpdatedState(index)
                val isDraggingThis = draggedTabId == tab.id
                val tabLabel = when (tab) {
                    AppTab.TODAY -> stringResource(R.string.tab_today)
                    AppTab.GAMES -> stringResource(R.string.tab_games)
                    AppTab.APPS -> stringResource(R.string.tab_apps)
                    AppTab.ARCADE -> stringResource(R.string.tab_arcade)
                    AppTab.SEARCH -> stringResource(R.string.tab_search)
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .zIndex(if (isDraggingThis) 2f else 0f)
                        .graphicsLayer {
                            translationY = if (isDraggingThis) dragAccumulatedY else 0f
                            scaleX = if (isDraggingThis) 1.015f else 1f
                            scaleY = if (isDraggingThis) 1.015f else 1f
                        }
                        .background(
                            if (isDraggingThis) {
                                if (isDark) Color(0xFF2C2C2E) else Color(0xFFF2F2F7)
                            } else {
                                Color.Transparent
                            }
                        )
                        .onSizeChanged { size ->
                            if (size.height > 0) measuredRowHeightPx = size.height.toFloat()
                        }
                        .padding(start = 10.dp, end = 10.dp, top = 9.dp, bottom = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .pointerInput(tab.id) {
                                detectVerticalDragGestures(
                                    onDragStart = {
                                        draggedTabId = tab.id
                                        activeDragIndex = currentIndex
                                        dragAccumulatedY = 0f
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    },
                                    onVerticalDrag = { change, dragAmount ->
                                        change.consume()
                                        val rowH = measuredRowHeightPx.coerceAtLeast(1f)
                                        val lastIdx = currentOrder.lastIndex.coerceAtLeast(0)
                                        var curIdx = activeDragIndex.coerceIn(0, lastIdx)
                                        val minOffset = -(curIdx * rowH)
                                        val maxOffset = ((lastIdx - curIdx) * rowH).coerceAtLeast(0f)
                                        dragAccumulatedY = (dragAccumulatedY + dragAmount)
                                            .coerceIn(minOffset, maxOffset)

                                        while (dragAccumulatedY > rowH * 0.52f && curIdx < lastIdx) {
                                            currentOnMove(curIdx, curIdx + 1)
                                            curIdx += 1
                                            activeDragIndex = curIdx
                                            dragAccumulatedY = (dragAccumulatedY - rowH)
                                                .coerceIn(-(curIdx * rowH), (lastIdx - curIdx) * rowH)
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                        while (dragAccumulatedY < -rowH * 0.52f && curIdx > 0) {
                                            currentOnMove(curIdx, curIdx - 1)
                                            curIdx -= 1
                                            activeDragIndex = curIdx
                                            dragAccumulatedY = (dragAccumulatedY + rowH)
                                                .coerceIn(-(curIdx * rowH), (lastIdx - curIdx) * rowH)
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                    },
                                    onDragEnd = {
                                        draggedTabId = null
                                        activeDragIndex = -1
                                        dragAccumulatedY = 0f
                                    },
                                    onDragCancel = {
                                        draggedTabId = null
                                        activeDragIndex = -1
                                        dragAccumulatedY = 0f
                                    }
                                )
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DragHandle,
                            contentDescription = stringResource(R.string.nav_order_drag_cd, tabLabel),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(19.dp)
                        )
                    }

                    Spacer(Modifier.width(6.dp))

                    Box(
                        modifier = Modifier.size(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        val glyphModifier = Modifier.size(18.dp)
                        val glyphTint = MaterialTheme.colorScheme.onSurface
                        when (tab) {
                            AppTab.TODAY -> CalendarGlyph(glyphModifier, glyphTint)
                            AppTab.GAMES -> RocketGlyph(glyphModifier, glyphTint)
                            AppTab.APPS -> StackedDiamondsGlyph(glyphModifier, glyphTint)
                            AppTab.ARCADE -> ArcadeGlyph(glyphModifier, glyphTint)
                            AppTab.SEARCH -> SearchGlyph(glyphModifier, glyphTint)
                        }
                    }

                    Spacer(Modifier.width(12.dp))

                    Text(
                        text = tabLabel,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )

                    val canMoveUp = index > 0
                    val canMoveDown = index < tabOrder.lastIndex

                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .clickable(enabled = canMoveUp) {
                                draggedTabId = null
                                activeDragIndex = -1
                                dragAccumulatedY = 0f
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onMoveTab(index, index - 1)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowUp,
                            contentDescription = stringResource(R.string.nav_order_move_up_cd, tabLabel),
                            tint = if (canMoveUp) IosBlue
                            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f),
                            modifier = Modifier.size(21.dp)
                        )
                    }

                    Spacer(Modifier.width(2.dp))

                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .clickable(enabled = canMoveDown) {
                                draggedTabId = null
                                activeDragIndex = -1
                                dragAccumulatedY = 0f
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onMoveTab(index, index + 1)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = stringResource(R.string.nav_order_move_down_cd, tabLabel),
                            tint = if (canMoveDown) IosBlue
                            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f),
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }
                IosSettingsDivider(indented = true)
            }
        }

        val resetOrderAnchor = rememberIosMorphMenuAnchor()
        var showResetOrderConfirm by remember { mutableStateOf(false) }

        Box(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .morphMenuAnchor(resetOrderAnchor)
                    .clickable { showResetOrderConfirm = true }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = stringResource(R.string.nav_order_reset_button),
                    color = IosBlue,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            MorphConfirmMenu(
                expanded = showResetOrderConfirm,
                title = stringResource(R.string.nav_order_reset_dialog_title),
                message = stringResource(R.string.nav_order_reset_dialog_message),
                confirmLabel = stringResource(R.string.common_reset),
                destructive = true,
                anchor = resetOrderAnchor,
                anchorCornerRadiusDp = 18.dp,
                horizontalAlignment = MorphMenuAlignment.Center,
                preferAbove = true,
                onDismiss = { showResetOrderConfirm = false },
                onConfirm = {
                    showResetOrderConfirm = false
                    draggedTabId = null
                    activeDragIndex = -1
                    dragAccumulatedY = 0f
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onResetTabOrder()
                }
            )
        }
    }
}

@Composable
private fun GlassPresetPillBar(
    activePreset: GlassSurfaceStyle?,
    @Suppress("UNUSED_PARAMETER") isDark: Boolean,
    enabled: Boolean = true,
    onSelectPreset: (GlassSurfaceStyle) -> Unit
) {
    val entries = GlassSurfaceStyle.entries
    val options = entries.map { it.localizedTitle() }
    val selectedIndex = activePreset?.let { entries.indexOf(it) } ?: -1

    IosLiquidGlassSegmentedControl(
        items = options,
        selectedIndex = selectedIndex,
        onSelectIndex = { index -> onSelectPreset(entries[index]) },
        enabled = enabled,
        height = 40.dp,
        fontSize = 13.5.sp,
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun GlassFallbackStatusBanner(
    reason: String?,
    isDark: Boolean
) {
    val bannerShape = RoundedCornerShape(18.dp)
    val bannerBg = IosOrange.copy(alpha = if (isDark) 0.16f else 0.12f)
    val bannerBorder = IosOrange.copy(alpha = if (isDark) 0.36f else 0.30f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(bannerShape)
            .background(bannerBg)
            .border(0.75.dp, bannerBorder, bannerShape)
            .padding(horizontal = 14.dp, vertical = 11.dp)
    ) {
        Text(
            text = stringResource(R.string.glass_perf_fallback_active),
            color = IosOrange,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = reason ?: stringResource(R.string.glass_perf_fallback_subtitle),
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 12.5.sp,
            lineHeight = 16.5.sp
        )
    }
}

@Composable
private fun BatterySaverGlassActiveBanner(isDark: Boolean) {
    val bannerShape = RoundedCornerShape(18.dp)
    val accent = if (isDark) Color(0xFFFFD60A) else Color(0xFFFF9F0A)
    val bannerBg = accent.copy(alpha = if (isDark) 0.16f else 0.12f)
    val bannerBorder = accent.copy(alpha = if (isDark) 0.36f else 0.30f)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(bannerShape)
            .background(bannerBg)
            .border(0.75.dp, bannerBorder, bannerShape)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Rounded.BatterySaver,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = stringResource(R.string.battery_saver_glass_active_banner),
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 12.5.sp,
            lineHeight = 16.5.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun GlassSurfaceStyle.localizedTitle(): String = when (this) {
    GlassSurfaceStyle.LIQUID_GLASS -> stringResource(R.string.glass_preset_liquid_glass)
    GlassSurfaceStyle.FROSTED -> stringResource(R.string.glass_preset_frosted)
    GlassSurfaceStyle.SOLID -> stringResource(R.string.glass_preset_solid)
}

@Composable
private fun GlassSurfaceStyle.localizedDescription(): String = when (this) {
    GlassSurfaceStyle.LIQUID_GLASS -> stringResource(R.string.glass_surface_liquid_desc)
    GlassSurfaceStyle.FROSTED -> stringResource(R.string.glass_surface_frosted_short_desc)
    GlassSurfaceStyle.SOLID -> stringResource(R.string.glass_surface_solid_short_desc)
}

@Composable
private fun GlassSurfaceStyleSelectorCard(
    selectedStyle: GlassSurfaceStyle,
    enabled: Boolean = true,
    descriptionFor: @Composable (GlassSurfaceStyle) -> String = { it.localizedDescription() },
    onSelectStyle: (GlassSurfaceStyle) -> Unit,
    footerContent: (@Composable ColumnScope.() -> Unit)? = null
) {
    Box(modifier = Modifier.alpha(if (enabled) 1f else 0.45f)) {
        IosSettingsCard {
            val styles = GlassSurfaceStyle.entries
            styles.forEachIndexed { index, style ->
                IosSettingsRow(
                    title = style.localizedTitle(),
                    subtitle = descriptionFor(style),
                    showCheckmark = selectedStyle == style,
                    onClick = { if (enabled) onSelectStyle(style) }
                )
                if (index < styles.lastIndex) {
                    IosSettingsDivider()
                }
            }
            footerContent?.invoke(this)
        }
    }
}

private fun sectionHeaderBadge(
    section: com.ios27.appstore.data.settings.GlassSurfaceSection,
    sectionStyle: GlassSurfaceStyle,
    storedConfig: LiquidGlassConfig,
    isPerfOverride: Boolean
): (@Composable () -> Unit)? {
    if (isPerfOverride || sectionStyle == GlassSurfaceStyle.SOLID) return null
    val hasCustom = storedConfig.customTuningFor(section) != null
    return when {
        hasCustom -> { { GlassSectionStatusBadge(isCustom = true) } }
        storedConfig.applyBarTuningToAll -> { { GlassSectionStatusBadge(isCustom = false) } }
        else -> null
    }
}

@Composable
private fun GlassSectionStatusBadge(isCustom: Boolean) {
    val accent = if (isCustom) IosBlue else MaterialTheme.colorScheme.primary
    val label = if (isCustom) {
        stringResource(R.string.settings_lg_custom_badge)
    } else {
        stringResource(R.string.settings_lg_synced_badge)
    }
    Text(
        text = label,
        color = accent,
        fontSize = 12.5.sp,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier.padding(end = 8.dp)
    )
}

@Composable
private fun GlassSectionTuningDisclosure(
    section: com.ios27.appstore.data.settings.GlassSurfaceSection,
    sectionStyle: GlassSurfaceStyle,
    storedConfig: LiquidGlassConfig,
    navBarConfig: LiquidGlassNavBarConfig,
    isPerfOverride: Boolean,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onLiveTuningChange: (com.ios27.appstore.data.settings.GlassSurfaceOpticalTuning?) -> Unit,
    onSetCustomSurfaceTuning: (
        com.ios27.appstore.data.settings.GlassSurfaceSection,
        com.ios27.appstore.data.settings.GlassSurfaceOpticalTuning?
    ) -> Unit
) {
    val isSolid = sectionStyle == GlassSurfaceStyle.SOLID
    val isFrosted = sectionStyle == GlassSurfaceStyle.FROSTED
    val canExpand = !isSolid && !isPerfOverride
    LaunchedEffect(canExpand) {
        if (!canExpand && expanded) onExpandedChange(false)
    }
    val chevronRot by animateFloatAsState(
        targetValue = if (expanded && canExpand) 180f else 0f,
        label = "sectionTuningChevron_$section"
    )

    val customTuning = storedConfig.customTuningFor(section)
    val displayedTuning = customTuning
        ?: if (storedConfig.applyBarTuningToAll) {
            com.ios27.appstore.data.settings.GlassSurfaceOpticalTuning.fromNavBar(navBarConfig)
        } else {
            defaultSeedOpticalTuning(section)
        }
    var liveTuning by remember(section) { mutableStateOf(displayedTuning) }
    LaunchedEffect(displayedTuning) {
        liveTuning = displayedTuning
        onLiveTuningChange(null)
    }

    val statusText = when {
        customTuning != null -> stringResource(R.string.settings_lg_custom_badge)
        storedConfig.applyBarTuningToAll -> stringResource(R.string.settings_lg_synced_badge)
        else -> stringResource(R.string.settings_lg_default_badge)
    }
    val statusColor = when {
        customTuning != null -> Color(0xFF007AFF)
        storedConfig.applyBarTuningToAll -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    IosSettingsDivider()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (canExpand) 1f else 0.38f)
            .clickable(enabled = canExpand) { onExpandedChange(!expanded) }
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.settings_lg_tuning_and_effects),
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 15.5.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = statusText,
            color = statusColor,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
        Spacer(Modifier.width(6.dp))
        Icon(
            imageVector = Icons.Rounded.KeyboardArrowDown,
            contentDescription = stringResource(R.string.settings_lg_tuning_and_effects),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .size(20.dp)
                .rotate(chevronRot)
        )
    }

    AnimatedVisibility(
        visible = expanded && canExpand,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically()
    ) {
        val dpUnit = stringResource(R.string.glass_unit_dp)
        val seedDefaults = remember(section) { defaultSeedOpticalTuning(section) }
        val isCards = section == com.ios27.appstore.data.settings.GlassSurfaceSection.CARDS
        val lensEnabled = !isCards && !isFrosted

        Column(modifier = Modifier.fillMaxWidth()) {
            if (customTuning != null) {
                val actionLabel = if (storedConfig.applyBarTuningToAll) {
                    stringResource(R.string.settings_lg_sync_with_bar)
                } else {
                    stringResource(R.string.settings_lg_reset_to_default)
                }
                val actionInteraction = remember { MutableInteractionSource() }
                val actionPressed by actionInteraction.collectIsPressedAsState()
                IosSettingsDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.End
                ) {
                    Text(
                        text = actionLabel,
                        color = IosBlue.copy(alpha = if (actionPressed) 0.52f else 1f),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .clickable(
                                interactionSource = actionInteraction,
                                indication = null,
                                role = Role.Button
                            ) {
                                onLiveTuningChange(null)
                                onSetCustomSurfaceTuning(section, null)
                            }
                            .padding(horizontal = 4.dp, vertical = 6.dp)
                    )
                }
            }

            IosSettingsDivider()
            NavBarTuningSliderRow(
                label = stringResource(R.string.glass_blur_radius),
                valueText = "${String.format(Locale.US, "%.1f", liveTuning.blurRadiusDp)} $dpUnit",
                value = liveTuning.blurRadiusDp.coerceIn(0f, if (isCards) 28f else 32f),
                valueRange = if (isCards) 0f..28f else 0f..32f,
                defaultValue = seedDefaults.blurRadiusDp,
                onValueChange = { next ->
                    val updated = liveTuning.copy(blurRadiusDp = next)
                    liveTuning = updated
                    onLiveTuningChange(updated)
                },
                onValueChangeFinished = {
                    onSetCustomSurfaceTuning(section, liveTuning)
                }
            )

            if (!isCards) {
                IosSettingsDivider()
                NavBarTuningSliderRow(
                    label = stringResource(R.string.glass_refraction_height),
                    valueText = "${String.format(Locale.US, "%.1f", liveTuning.refractionHeightDp)} $dpUnit",
                    value = liveTuning.refractionHeightDp,
                    valueRange = 0f..48f,
                    defaultValue = seedDefaults.refractionHeightDp,
                    enabled = lensEnabled,
                    onValueChange = { next ->
                        val updated = liveTuning.copy(refractionHeightDp = next)
                        liveTuning = updated
                        onLiveTuningChange(updated)
                    },
                    onValueChangeFinished = {
                        onSetCustomSurfaceTuning(section, liveTuning)
                    }
                )

                IosSettingsDivider()
                NavBarTuningSliderRow(
                    label = stringResource(R.string.glass_refraction_amount),
                    valueText = "${String.format(Locale.US, "%.1f", liveTuning.refractionAmountDp)} $dpUnit",
                    value = liveTuning.refractionAmountDp,
                    valueRange = 0f..64f,
                    defaultValue = seedDefaults.refractionAmountDp,
                    enabled = lensEnabled,
                    onValueChange = { next ->
                        val updated = liveTuning.copy(refractionAmountDp = next)
                        liveTuning = updated
                        onLiveTuningChange(updated)
                    },
                    onValueChangeFinished = {
                        onSetCustomSurfaceTuning(section, liveTuning)
                    }
                )
            }

            IosSettingsDivider()
            NavBarTuningSliderRow(
                label = stringResource(R.string.glass_tint_opacity),
                valueText = "${(liveTuning.tintOpacity * 100f).roundToInt()}%",
                value = liveTuning.tintOpacity,
                valueRange = 0f..1f,
                defaultValue = seedDefaults.tintOpacity,
                onValueChange = { next ->
                    val updated = liveTuning.copy(tintOpacity = next)
                    liveTuning = updated
                    onLiveTuningChange(updated)
                },
                onValueChangeFinished = {
                    onSetCustomSurfaceTuning(section, liveTuning)
                }
            )

            if (isCards) {
                IosSettingsDivider()
                GlassEffectToggleRow(
                    title = stringResource(R.string.glass_effect_edge_highlight),
                    subtitle = stringResource(R.string.glass_effect_edge_highlight_sub),
                    checked = liveTuning.edgeHighlight,
                    onCheckedChange = { checked ->
                        val next = liveTuning.copy(edgeHighlight = checked)
                        liveTuning = next
                        onSetCustomSurfaceTuning(section, next)
                    }
                )
            } else {
                IosSettingsDivider()
                GlassEffectToggleRow(
                    title = stringResource(R.string.glass_effect_vibrancy),
                    subtitle = stringResource(R.string.glass_effect_vibrancy_sub),
                    checked = liveTuning.vibrancy,
                    onCheckedChange = { checked ->
                        val next = liveTuning.copy(vibrancy = checked)
                        liveTuning = next
                        onSetCustomSurfaceTuning(section, next)
                    }
                )
                IosSettingsDivider()
                GlassEffectToggleRow(
                    title = stringResource(R.string.glass_effect_depth),
                    subtitle = stringResource(R.string.glass_effect_depth_sub),
                    checked = liveTuning.depthEffect,
                    enabled = lensEnabled,
                    onCheckedChange = { checked ->
                        val next = liveTuning.copy(depthEffect = checked)
                        liveTuning = next
                        onSetCustomSurfaceTuning(section, next)
                    }
                )
                IosSettingsDivider()
                GlassEffectToggleRow(
                    title = stringResource(R.string.glass_effect_chromatic),
                    subtitle = stringResource(R.string.glass_effect_chromatic_sub),
                    checked = liveTuning.chromaticAberration,
                    enabled = lensEnabled,
                    onCheckedChange = { checked ->
                        val next = liveTuning.copy(chromaticAberration = checked)
                        liveTuning = next
                        onSetCustomSurfaceTuning(section, next)
                    }
                )
                IosSettingsDivider()
                GlassEffectToggleRow(
                    title = stringResource(R.string.glass_effect_edge_highlight),
                    subtitle = stringResource(R.string.glass_effect_edge_highlight_sub),
                    checked = liveTuning.edgeHighlight,
                    onCheckedChange = { checked ->
                        val next = liveTuning.copy(edgeHighlight = checked)
                        liveTuning = next
                        onSetCustomSurfaceTuning(section, next)
                    }
                )
                IosSettingsDivider()
                GlassEffectToggleRow(
                    title = stringResource(R.string.glass_effect_glow),
                    subtitle = stringResource(R.string.glass_effect_glow_sub),
                    checked = liveTuning.glassGlow,
                    onCheckedChange = { checked ->
                        val next = liveTuning.copy(glassGlow = checked)
                        liveTuning = next
                        onSetCustomSurfaceTuning(section, next)
                    }
                )
                IosSettingsDivider()
                GlassEffectToggleRow(
                    title = stringResource(R.string.glass_effect_shadow),
                    subtitle = stringResource(R.string.glass_effect_shadow_sub),
                    checked = liveTuning.shadowEnabled,
                    onCheckedChange = { checked ->
                        val next = liveTuning.copy(shadowEnabled = checked)
                        liveTuning = next
                        onSetCustomSurfaceTuning(section, next)
                    }
                )
            }
        }
    }
}

/* -------------------------------------------------------------------------- *
 * Sub-Page 1: Liquid Glass Navigation Bar Customization
 * -------------------------------------------------------------------------- */

@Composable
internal fun NavBarCustomizationSubPage(
    topContentPadding: Dp,
    bottomContentPadding: Dp,
    navBarConfig: LiquidGlassNavBarConfig,
    tabOrder: List<AppTab>,
    onUpdateNavBarConfig: ((LiquidGlassNavBarConfig) -> LiquidGlassNavBarConfig) -> Unit,
    scrollState: ScrollState = rememberScrollState()
) {
    val isDark = LocalAppColors.current.isDark
    val canvasBackground = if (isDark) Color(0xFF000000) else Color(0xFFF2F2F7)
    val styleMode = navBarConfig.styleMode
    val appSettings by SettingsRepository.settings.collectAsState()

    val showBlurSlider = styleMode != NavBarGlassStyle.CLEAR && styleMode != NavBarGlassStyle.SOLID
    val showRefractionSliders = styleMode != NavBarGlassStyle.FROSTED && styleMode != NavBarGlassStyle.SOLID
    val showTintSlider = styleMode != NavBarGlassStyle.CLEAR
    val showTuningCard = showBlurSlider || showRefractionSliders || showTintSlider
    var liveNavBarConfig by remember { mutableStateOf(navBarConfig) }
    LaunchedEffect(navBarConfig) {
        liveNavBarConfig = navBarConfig
    }
    var liveSideVerticalBias by remember { mutableFloatStateOf(appSettings.sideNavBarVerticalBias) }
    LaunchedEffect(appSettings.sideNavBarVerticalBias) {
        liveSideVerticalBias = appSettings.sideNavBarVerticalBias
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(canvasBackground)
    ) {
        Spacer(Modifier.height(topContentPadding + 4.dp))

        // Top Pinned Vibrant Preview Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            RealisticLiquidGlassNavBarPreview(
                navBarConfig = liveNavBarConfig,
                tabOrder = tabOrder,
                sideNavBarEdge = appSettings.sideNavBarEdge,
                sideNavBarVerticalBias = liveSideVerticalBias,
                interactive = true
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.glass_tap_or_drag_try),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium
            )
        }

        Spacer(Modifier.height(10.dp))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clipToBounds()
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp)
                .padding(bottom = bottomContentPadding)
        ) {
            Spacer(Modifier.height(6.dp))

            // Bar Position & Tab Display
            IosSettingsSectionTitle(stringResource(R.string.glass_nav_bar_position))
            NavBarPositionPillBar(
                selectedPosition = navBarConfig.barPosition,
                isDark = isDark,
                onSelectPosition = { pos ->
                    onUpdateNavBarConfig { it.copy(barPosition = pos) }
                }
            )

            Spacer(Modifier.height(20.dp))

            IosSettingsSectionTitle(stringResource(R.string.glass_nav_tab_display))
            IosSettingsCard {
                NavBarDisplayModeRows(
                    displayMode = navBarConfig.displayMode,
                    enabled = navBarConfig.barPosition != NavBarPosition.SIDE,
                    onSelectDisplayMode = { mode ->
                        onUpdateNavBarConfig { it.copy(displayMode = mode) }
                    }
                )
            }

            Spacer(Modifier.height(22.dp))

            // Style Mode Card
            IosSettingsSectionTitle(stringResource(R.string.glass_style_mode))
            IosSettingsCard {
                NavBarStyleModeRows(
                    styleMode = styleMode,
                    onSelectStyle = { mode ->
                        onUpdateNavBarConfig { it.copy(styleMode = mode) }
                    }
                )
            }

            Spacer(Modifier.height(22.dp))

            // Glass Tuning Card (Bar width always available across all 4 styles; optical sliders mode-aware)
            Column(modifier = Modifier.fillMaxWidth()) {
                IosSettingsSectionTitle(stringResource(R.string.glass_tuning))
                IosSettingsCard {
                    NavBarTuningSlidersContent(
                        navBarConfig = liveNavBarConfig,
                        onLiveNavBarConfigChange = { transform ->
                            liveNavBarConfig = transform(liveNavBarConfig)
                        },
                        onCommitNavBarConfig = {
                            val committed = liveNavBarConfig
                            onUpdateNavBarConfig {
                                it.copy(
                                    barWidthLevel = committed.clampedBarWidthLevel,
                                    blurRadiusDp = committed.blurRadiusDp,
                                    refractionHeightDp = committed.refractionHeightDp,
                                    refractionAmountDp = committed.refractionAmountDp,
                                    tintOpacity = committed.tintOpacity
                                )
                            }
                        }
                    )
                }
                Spacer(Modifier.height(22.dp))
            }

            // Effects Card (all 8 toggles with exact required subtitles)
            IosSettingsSectionTitle(stringResource(R.string.glass_effects))
            IosSettingsCard {
                NavBarEffectsRowsContent(
                    navBarConfig = navBarConfig,
                    onUpdateNavBarConfig = onUpdateNavBarConfig
                )
            }
        }
    }
}

@Composable
private fun NavBarPositionPillBar(
    selectedPosition: NavBarPosition,
    @Suppress("UNUSED_PARAMETER") isDark: Boolean,
    onSelectPosition: (NavBarPosition) -> Unit
) {
    val layout = LocalAppWindowLayout.current
    val entries = NavBarPosition.entries
    val options = entries.map { position ->
        when (position) {
            NavBarPosition.AUTO -> stringResource(R.string.common_auto)
            NavBarPosition.TOP -> stringResource(R.string.glass_nav_position_top)
            NavBarPosition.BOTTOM -> stringResource(R.string.glass_nav_position_bottom)
            NavBarPosition.SIDE -> stringResource(R.string.settings_nav_bar_position_side)
        }
    }
    val selectedIndex = entries.indexOf(selectedPosition).coerceAtLeast(0)

    IosLiquidGlassSegmentedControl(
        items = options,
        selectedIndex = selectedIndex,
        onSelectIndex = { index -> onSelectPosition(entries[index]) },
        height = 40.dp,
        fontSize = if (layout.isTablet) 13.sp else 12.sp,
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun SideNavBarOptionsBlock(
    edge: SideNavBarEdge,
    verticalBias: Float,
    @Suppress("UNUSED_PARAMETER") isDark: Boolean,
    onSelectEdge: (SideNavBarEdge) -> Unit,
    onVerticalBiasChange: (Float) -> Unit,
    onVerticalBiasCommit: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
    ) {
        IosSettingsSectionTitle(stringResource(R.string.settings_side_bar_edge))
        IosLiquidGlassSegmentedControl(
            items = listOf(
                stringResource(R.string.settings_side_bar_left),
                stringResource(R.string.settings_side_bar_right)
            ),
            selectedIndex = if (edge == SideNavBarEdge.LEFT) 0 else 1,
            onSelectIndex = { index ->
                onSelectEdge(if (index == 0) SideNavBarEdge.LEFT else SideNavBarEdge.RIGHT)
            },
            height = 40.dp,
            fontSize = 13.5.sp,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(12.dp))

        IosSettingsCard {
            NavBarTuningSliderRow(
                label = stringResource(R.string.settings_side_bar_vertical_position),
                valueText = "${(verticalBias.coerceIn(0f, 1f) * 100f).roundToInt()}%",
                value = verticalBias.coerceIn(0f, 1f),
                valueRange = 0f..1f,
                defaultValue = SettingsRepository.DEFAULT_SIDE_NAV_BAR_VERTICAL_BIAS,
                onValueChange = onVerticalBiasChange,
                onValueChangeFinished = onVerticalBiasCommit
            )
        }
    }
}

@Composable
private fun NavBarDisplayModeRows(
    displayMode: NavBarDisplayMode,
    enabled: Boolean = true,
    onSelectDisplayMode: (NavBarDisplayMode) -> Unit
) {
    val displayOptionsAlpha by animateFloatAsState(
        targetValue = if (enabled) 1f else 0.36f,
        animationSpec = tween(durationMillis = 180),
        label = "tabDisplayDimAlpha"
    )
    val modes = NavBarDisplayMode.entries
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = displayOptionsAlpha }
    ) {
        modes.forEachIndexed { index, mode ->
            val label = when (mode) {
                NavBarDisplayMode.AUTO -> stringResource(R.string.common_auto)
                NavBarDisplayMode.ICONS_AND_LABELS -> stringResource(R.string.glass_nav_display_icons_labels)
                NavBarDisplayMode.ICONS_ONLY -> stringResource(R.string.glass_nav_display_icons_only)
                NavBarDisplayMode.LABELS_ONLY -> stringResource(R.string.glass_nav_display_labels_only)
            }
            IosSettingsRow(
                title = label,
                showCheckmark = displayMode == mode,
                onClick = if (enabled) {
                    { onSelectDisplayMode(mode) }
                } else {
                    null
                }
            )
            if (index < modes.lastIndex) {
                IosSettingsDivider()
            }
        }
    }
}

@Composable
private fun NavBarStyleModeRows(
    styleMode: NavBarGlassStyle,
    onSelectStyle: (NavBarGlassStyle) -> Unit
) {
    val styles = NavBarGlassStyle.entries
    styles.forEachIndexed { index, mode ->
        val label = when (mode) {
            NavBarGlassStyle.LIQUID -> stringResource(R.string.glass_nav_style_liquid)
            NavBarGlassStyle.FROSTED -> stringResource(R.string.glass_preset_frosted)
            NavBarGlassStyle.CLEAR -> stringResource(R.string.glass_nav_style_clear)
            NavBarGlassStyle.SOLID -> stringResource(R.string.glass_preset_solid)
        }
        IosSettingsRow(
            title = label,
            showCheckmark = styleMode == mode,
            onClick = { onSelectStyle(mode) }
        )
        if (index < styles.lastIndex) {
            IosSettingsDivider()
        }
    }
}

@Composable
private fun NavBarTuningSlidersContent(
    navBarConfig: LiquidGlassNavBarConfig,
    onLiveNavBarConfigChange: ((LiquidGlassNavBarConfig) -> LiquidGlassNavBarConfig) -> Unit,
    onCommitNavBarConfig: () -> Unit
) {
    val styleMode = navBarConfig.styleMode
    val showBlurSlider = styleMode != NavBarGlassStyle.CLEAR && styleMode != NavBarGlassStyle.SOLID
    val showRefractionSliders = styleMode != NavBarGlassStyle.FROSTED && styleMode != NavBarGlassStyle.SOLID
    val showTintSlider = styleMode != NavBarGlassStyle.CLEAR && styleMode != NavBarGlassStyle.SOLID
    val dpUnit = stringResource(R.string.glass_unit_dp)
    val defaultBadge = stringResource(R.string.settings_lg_default_badge)
    val haptics = LocalHapticFeedback.current

    val widthLevel = navBarConfig.clampedBarWidthLevel
    val widthValueText = if (widthLevel == LiquidGlassNavBarConfig.DEFAULT_BAR_WIDTH_LEVEL) {
        "$widthLevel · $defaultBadge"
    } else {
        widthLevel.toString()
    }
    NavBarTuningSliderRow(
        label = stringResource(R.string.glass_bar_width),
        valueText = widthValueText,
        value = widthLevel.toFloat(),
        valueRange = LiquidGlassNavBarConfig.MIN_BAR_WIDTH_LEVEL.toFloat()..LiquidGlassNavBarConfig.MAX_BAR_WIDTH_LEVEL.toFloat(),
        defaultValue = LiquidGlassNavBarConfig.DEFAULT_BAR_WIDTH_LEVEL.toFloat(),
        onValueChange = { raw ->
            val snapped = raw.roundToInt().coerceIn(
                LiquidGlassNavBarConfig.MIN_BAR_WIDTH_LEVEL,
                LiquidGlassNavBarConfig.MAX_BAR_WIDTH_LEVEL
            )
            if (snapped != navBarConfig.clampedBarWidthLevel) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onLiveNavBarConfigChange { it.copy(barWidthLevel = snapped) }
            }
        },
        onValueChangeFinished = onCommitNavBarConfig
    )

    var hasVisibleAbove = true

    if (showBlurSlider) {
        if (hasVisibleAbove) IosSettingsDivider()
        hasVisibleAbove = true
        NavBarTuningSliderRow(
            label = stringResource(R.string.glass_blur_radius),
            valueText = "${String.format(Locale.US, "%.1f", navBarConfig.blurRadiusDp)} $dpUnit",
            value = navBarConfig.blurRadiusDp,
            valueRange = 0f..32f,
            defaultValue = LiquidGlassNavBarConfig.Default.blurRadiusDp,
            onValueChange = { next ->
                onLiveNavBarConfigChange { it.copy(blurRadiusDp = next) }
            },
            onValueChangeFinished = onCommitNavBarConfig
        )
    }

    if (showRefractionSliders) {
        if (hasVisibleAbove) IosSettingsDivider()
        hasVisibleAbove = true
        NavBarTuningSliderRow(
            label = stringResource(R.string.glass_refraction_height),
            valueText = "${String.format(Locale.US, "%.1f", navBarConfig.refractionHeightDp)} $dpUnit",
            value = navBarConfig.refractionHeightDp,
            valueRange = 0f..48f,
            defaultValue = LiquidGlassNavBarConfig.Default.refractionHeightDp,
            onValueChange = { next ->
                onLiveNavBarConfigChange { it.copy(refractionHeightDp = next) }
            },
            onValueChangeFinished = onCommitNavBarConfig
        )

        IosSettingsDivider()
        NavBarTuningSliderRow(
            label = stringResource(R.string.glass_refraction_amount),
            valueText = "${String.format(Locale.US, "%.1f", navBarConfig.refractionAmountDp)} $dpUnit",
            value = navBarConfig.refractionAmountDp,
            valueRange = 0f..64f,
            defaultValue = LiquidGlassNavBarConfig.Default.refractionAmountDp,
            onValueChange = { next ->
                onLiveNavBarConfigChange { it.copy(refractionAmountDp = next) }
            },
            onValueChangeFinished = onCommitNavBarConfig
        )
    }

    if (showTintSlider) {
        if (hasVisibleAbove) IosSettingsDivider()
        NavBarTuningSliderRow(
            label = stringResource(R.string.glass_tint_opacity),
            valueText = "${(navBarConfig.tintOpacity * 100f).roundToInt()}%",
            value = navBarConfig.tintOpacity,
            valueRange = 0f..1f,
            defaultValue = LiquidGlassNavBarConfig.Default.tintOpacity,
            onValueChange = { next ->
                onLiveNavBarConfigChange { it.copy(tintOpacity = next) }
            },
            onValueChangeFinished = onCommitNavBarConfig
        )
    }
}

@Composable
private fun NavBarEffectsRowsContent(
    navBarConfig: LiquidGlassNavBarConfig,
    onUpdateNavBarConfig: ((LiquidGlassNavBarConfig) -> LiquidGlassNavBarConfig) -> Unit
) {
    GlassEffectToggleRow(
        title = stringResource(R.string.glass_effect_glow),
        subtitle = stringResource(R.string.glass_effect_glow_sub),
        checked = navBarConfig.glassGlow,
        onCheckedChange = { checked ->
            onUpdateNavBarConfig { it.copy(glassGlow = checked) }
        }
    )
    IosSettingsDivider()

    GlassEffectToggleRow(
        title = stringResource(R.string.glass_effect_edge_highlight),
        subtitle = stringResource(R.string.glass_effect_edge_highlight_sub),
        checked = navBarConfig.edgeHighlight,
        onCheckedChange = { checked ->
            onUpdateNavBarConfig { it.copy(edgeHighlight = checked) }
        }
    )
    IosSettingsDivider()

    GlassEffectToggleRow(
        title = stringResource(R.string.glass_effect_chromatic),
        subtitle = stringResource(R.string.glass_effect_chromatic_sub),
        checked = navBarConfig.chromaticAberration,
        onCheckedChange = { checked ->
            onUpdateNavBarConfig { it.copy(chromaticAberration = checked) }
        }
    )
    IosSettingsDivider()

    GlassEffectToggleRow(
        title = stringResource(R.string.glass_effect_depth),
        subtitle = stringResource(R.string.glass_effect_depth_sub),
        checked = navBarConfig.depthEffect,
        onCheckedChange = { checked ->
            onUpdateNavBarConfig { it.copy(depthEffect = checked) }
        }
    )
    IosSettingsDivider()

    GlassEffectToggleRow(
        title = stringResource(R.string.glass_effect_vibrancy),
        subtitle = stringResource(R.string.glass_effect_vibrancy_sub),
        checked = navBarConfig.vibrancy,
        onCheckedChange = { checked ->
            onUpdateNavBarConfig { it.copy(vibrancy = checked) }
        }
    )
    IosSettingsDivider()

    GlassEffectToggleRow(
        title = stringResource(R.string.glass_effect_shadow),
        subtitle = stringResource(R.string.glass_effect_shadow_sub),
        checked = navBarConfig.shadowEnabled,
        onCheckedChange = { checked ->
            onUpdateNavBarConfig { it.copy(shadowEnabled = checked) }
        }
    )
    IosSettingsDivider()

    GlassEffectToggleRow(
        title = stringResource(R.string.glass_effect_liquid_selection),
        subtitle = stringResource(R.string.glass_effect_liquid_selection_sub),
        checked = navBarConfig.liquidSelection,
        onCheckedChange = { checked ->
            onUpdateNavBarConfig { it.copy(liquidSelection = checked) }
        }
    )
    IosSettingsDivider()

    GlassEffectToggleRow(
        title = stringResource(R.string.glass_effect_default_icon_color),
        subtitle = stringResource(R.string.glass_effect_default_icon_color_sub),
        checked = navBarConfig.defaultIconColor,
        onCheckedChange = { checked ->
            onUpdateNavBarConfig { it.copy(defaultIconColor = checked) }
        }
    )
}

@Composable
private fun NavBarTuningSliderRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    defaultValue: Float,
    enabled: Boolean = true,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit
) {
    val isDark = LocalAppColors.current.isDark
    val cardSurfaceColor = if (isDark) Color(0xFF1C1C1E) else Color.White

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.42f)
            .padding(horizontal = 16.dp, vertical = 11.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = valueText,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
        Spacer(Modifier.height(6.dp))
        IosLiquidGlassSlider(
            value = value,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = valueRange,
            defaultValue = defaultValue,
            enabled = enabled,
            surfaceColor = cardSurfaceColor,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun GlassEffectToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                clip = false
                alpha = if (enabled) 1f else 0.45f
            }
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(1.dp))
            Text(
                text = subtitle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.5.sp,
                lineHeight = 16.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(10.dp))
        IosLiquidGlassSwitch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange
        )
    }
}

/* -------------------------------------------------------------------------- *
 * Sub-Page 2: Navigation Bar Order
 * -------------------------------------------------------------------------- */

@Composable
internal fun TabOrderSubPage(
    topContentPadding: Dp,
    bottomContentPadding: Dp,
    navBarConfig: LiquidGlassNavBarConfig,
    tabOrder: List<AppTab>,
    onMoveTab: (Int, Int) -> Unit,
    onResetTabOrder: () -> Unit,
    scrollState: ScrollState = rememberScrollState()
) {
    val isDark = LocalAppColors.current.isDark
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val defaultRowHeightPx = with(density) { 54.dp.toPx() }

    val safeTabOrder = remember(tabOrder) {
        (tabOrder + AppTab.DefaultOrder).distinct()
    }
    val currentOrder by rememberUpdatedState(safeTabOrder)
    val currentOnMove by rememberUpdatedState(onMoveTab)

    var draggedTabId by remember { mutableStateOf<Int?>(null) }
    var activeDragIndex by remember { mutableIntStateOf(-1) }
    var dragAccumulatedY by remember { mutableFloatStateOf(0f) }
    var measuredRowHeightPx by remember { mutableFloatStateOf(defaultRowHeightPx) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(
                top = topContentPadding + 6.dp,
                start = 16.dp,
                end = 16.dp,
                bottom = bottomContentPadding
            )
    ) {
        RealisticLiquidGlassNavBarPreview(
            navBarConfig = navBarConfig,
            tabOrder = safeTabOrder,
            interactive = true
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.nav_order_live_preview_note),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.5.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(18.dp))

        IosSettingsSectionTitle(stringResource(R.string.nav_order_tabs))
        IosSettingsCard {
            safeTabOrder.forEachIndexed { index, tab ->
                key(tab.id) {
                    val currentIndex by rememberUpdatedState(index)
                    val isDraggingThis = draggedTabId == tab.id
                    val tabLabel = when (tab) {
                        AppTab.TODAY -> stringResource(R.string.tab_today)
                        AppTab.GAMES -> stringResource(R.string.tab_games)
                        AppTab.APPS -> stringResource(R.string.tab_apps)
                        AppTab.ARCADE -> stringResource(R.string.tab_arcade)
                        AppTab.SEARCH -> stringResource(R.string.tab_search)
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .zIndex(if (isDraggingThis) 2f else 0f)
                            .graphicsLayer {
                                translationY = if (isDraggingThis) dragAccumulatedY else 0f
                                scaleX = if (isDraggingThis) 1.015f else 1f
                                scaleY = if (isDraggingThis) 1.015f else 1f
                            }
                            .background(
                                if (isDraggingThis) {
                                    if (isDark) Color(0xFF2C2C2E) else Color(0xFFF2F2F7)
                                } else {
                                    Color.Transparent
                                }
                            )
                            .onSizeChanged { size ->
                                if (size.height > 0) measuredRowHeightPx = size.height.toFloat()
                            }
                            .padding(start = 10.dp, end = 10.dp, top = 11.dp, bottom = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Drag handle ≡
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .pointerInput(tab.id) {
                                    detectVerticalDragGestures(
                                        onDragStart = {
                                            draggedTabId = tab.id
                                            activeDragIndex = currentIndex
                                            dragAccumulatedY = 0f
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        },
                                        onVerticalDrag = { change, dragAmount ->
                                            change.consume()
                                            val rowH = measuredRowHeightPx.coerceAtLeast(1f)
                                            val lastIdx = currentOrder.lastIndex.coerceAtLeast(0)
                                            var curIdx = activeDragIndex.coerceIn(0, lastIdx)
                                            val minOffset = -(curIdx * rowH)
                                            val maxOffset = ((lastIdx - curIdx) * rowH).coerceAtLeast(0f)
                                            dragAccumulatedY = (dragAccumulatedY + dragAmount)
                                                .coerceIn(minOffset, maxOffset)

                                            while (dragAccumulatedY > rowH * 0.52f && curIdx < lastIdx) {
                                                currentOnMove(curIdx, curIdx + 1)
                                                curIdx += 1
                                                activeDragIndex = curIdx
                                                dragAccumulatedY = (dragAccumulatedY - rowH)
                                                    .coerceIn(-(curIdx * rowH), (lastIdx - curIdx) * rowH)
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                            while (dragAccumulatedY < -rowH * 0.52f && curIdx > 0) {
                                                currentOnMove(curIdx, curIdx - 1)
                                                curIdx -= 1
                                                activeDragIndex = curIdx
                                                dragAccumulatedY = (dragAccumulatedY + rowH)
                                                    .coerceIn(-(curIdx * rowH), (lastIdx - curIdx) * rowH)
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                        },
                                        onDragEnd = {
                                            draggedTabId = null
                                            activeDragIndex = -1
                                            dragAccumulatedY = 0f
                                        },
                                        onDragCancel = {
                                            draggedTabId = null
                                            activeDragIndex = -1
                                            dragAccumulatedY = 0f
                                        }
                                    )
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DragHandle,
                                contentDescription = stringResource(R.string.nav_order_drag_cd, tabLabel),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        Spacer(Modifier.width(6.dp))

                        // Clean monochrome/tinted tab glyph without square gradient boxes
                        Box(
                            modifier = Modifier.size(26.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            val glyphModifier = Modifier.size(19.dp)
                            val glyphTint = MaterialTheme.colorScheme.onSurface
                            when (tab) {
                                AppTab.TODAY -> CalendarGlyph(glyphModifier, glyphTint)
                                AppTab.GAMES -> RocketGlyph(glyphModifier, glyphTint)
                                AppTab.APPS -> StackedDiamondsGlyph(glyphModifier, glyphTint)
                                AppTab.ARCADE -> ArcadeGlyph(glyphModifier, glyphTint)
                                AppTab.SEARCH -> SearchGlyph(glyphModifier, glyphTint)
                            }
                        }

                        Spacer(Modifier.width(12.dp))

                        Text(
                            text = tabLabel,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )

                        val canMoveUp = index > 0
                        val canMoveDown = index < safeTabOrder.lastIndex

                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .clickable(enabled = canMoveUp) {
                                    draggedTabId = null
                                    activeDragIndex = -1
                                    dragAccumulatedY = 0f
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onMoveTab(index, index - 1)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowUp,
                                contentDescription = stringResource(R.string.nav_order_move_up_cd, tabLabel),
                                tint = if (canMoveUp) IosBlue
                                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f),
                                modifier = Modifier.size(21.dp)
                            )
                        }

                        Spacer(Modifier.width(2.dp))

                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .clickable(enabled = canMoveDown) {
                                    draggedTabId = null
                                    activeDragIndex = -1
                                    dragAccumulatedY = 0f
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onMoveTab(index, index + 1)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = stringResource(R.string.nav_order_move_down_cd, tabLabel),
                                tint = if (canMoveDown) IosBlue
                                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f),
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }
                    if (index < safeTabOrder.lastIndex) {
                        IosSettingsDivider(indented = true)
                    }
                }
            }
        }

        IosSettingsSectionFooter(stringResource(R.string.nav_order_footer))

        Spacer(Modifier.height(14.dp))

        val resetOrderAnchor = rememberIosMorphMenuAnchor()
        var showResetOrderConfirm by remember { mutableStateOf(false) }

        Box(modifier = Modifier.fillMaxWidth()) {
            IosSettingsCard(modifier = Modifier.morphMenuAnchor(resetOrderAnchor)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showResetOrderConfirm = true }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = stringResource(R.string.nav_order_reset_button),
                        color = IosBlue,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            MorphConfirmMenu(
                expanded = showResetOrderConfirm,
                title = stringResource(R.string.nav_order_reset_dialog_title),
                message = stringResource(R.string.nav_order_reset_dialog_message),
                confirmLabel = stringResource(R.string.common_reset),
                destructive = true,
                anchor = resetOrderAnchor,
                anchorCornerRadiusDp = 22.dp,
                horizontalAlignment = MorphMenuAlignment.Center,
                preferAbove = true,
                onDismiss = { showResetOrderConfirm = false },
                onConfirm = {
                    showResetOrderConfirm = false
                    draggedTabId = null
                    activeDragIndex = -1
                    dragAccumulatedY = 0f
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onResetTabOrder()
                }
            )
        }
    }
}

/* -------------------------------------------------------------------------- *
 * Sub-Page 3: Purchased Apps & Games
 * -------------------------------------------------------------------------- */

@Composable
internal fun PurchasedAppsSubPage(
    topContentPadding: Dp,
    bottomContentPadding: Dp,
    purchasesState: PurchasesUiState,
    authState: PlayAuthState,
    onSyncPurchases: () -> Unit,
    onSignInClick: () -> Unit,
    onOpenApp: (AppInfo) -> Unit,
    listState: LazyListState = rememberLazyListState()
) {
    val isDark = LocalAppColors.current.isDark
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant
    val settingsState by SettingsRepository.settings.collectAsState()
    val ratesState by CurrencyRepository.state.collectAsState()
    val lastSyncedDate = remember(purchasesState.lastSyncedAtMs) {
        if (purchasesState.lastSyncedAtMs > 0L) {
            DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                .format(Date(purchasesState.lastSyncedAtMs))
        } else null
    }
    val lastSyncedLabel = lastSyncedDate?.let {
        stringResource(R.string.purchases_last_synced, it)
    }

    if (authState is PlayAuthState.SignedIn && purchasesState.items.isEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    top = topContentPadding + 6.dp,
                    start = 16.dp,
                    end = 16.dp,
                    bottom = bottomContentPadding
                )
        ) {
            SyncPurchasesCard(
                purchasesState = purchasesState,
                lastSyncedLabel = lastSyncedLabel,
                mutedColor = mutedColor,
                onSyncPurchases = onSyncPurchases
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                if (purchasesState.isSyncing) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 24.dp)
                    ) {
                        CircularProgressIndicator(
                            color = IosBlue,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(26.dp)
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = stringResource(R.string.settings_syncing_purchases),
                            color = mutedColor,
                            fontSize = 15.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    Text(
                        text = stringResource(R.string.purchases_empty),
                        color = mutedColor,
                        fontSize = 15.sp,
                        lineHeight = 20.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 24.dp)
                    )
                }
            }
        }
        return
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            top = topContentPadding + 6.dp,
            start = 16.dp,
            end = 16.dp,
            bottom = bottomContentPadding
        )
    ) {
        item(key = "purchased-sync-header") {
            SyncPurchasesCard(
                purchasesState = purchasesState,
                lastSyncedLabel = lastSyncedLabel,
                mutedColor = mutedColor,
                onSyncPurchases = onSyncPurchases
            )
            Spacer(Modifier.height(20.dp))
        }

        if (authState !is PlayAuthState.SignedIn) {
            item(key = "purchased-signed-out") {
                IosSettingsCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = stringResource(R.string.purchases_sign_in_title),
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.purchases_sign_in_subtitle),
                            color = mutedColor,
                            fontSize = 13.5.sp,
                            lineHeight = 18.sp,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(16.dp))
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(IosBlue)
                                .pressScale()
                                .clickable { onSignInClick() }
                                .padding(horizontal = 22.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.settings_sign_in),
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        } else {
            item(key = "purchased-list-title") {
                IosSettingsSectionTitle(stringResource(R.string.purchases_owned_fmt, purchasesState.items.size))
            }
            item(key = "purchased-items-card") {
                IosSettingsCard {
                    purchasesState.items.forEachIndexed { index, item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenApp(item.appInfo) }
                                .padding(horizontal = 15.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SquircleAppIcon(
                                url = item.iconUrl ?: item.appInfo.iconUrl,
                                name = item.title,
                                size = 48.dp
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = 15.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (item.developer.isNotBlank()) {
                                    Text(
                                        text = item.developer,
                                        color = mutedColor,
                                        fontSize = 12.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                val formattedPrice = remember(item.price, settingsState, ratesState) {
                                    item.price.takeIf { it.isNotBlank() }?.let { raw ->
                                        PriceFormatter.formatPrice(raw, settingsState, ratesState)
                                    }
                                }
                                val meta = item.purchaseDate?.takeIf { it.isNotBlank() }
                                    ?: formattedPrice?.takeIf { it.isNotBlank() }
                                    ?: stringResource(R.string.purchases_status_purchased)
                                Text(
                                    text = meta,
                                    color = IosGreen,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            GetButton(app = item.appInfo, compact = true)
                        }
                        if (index < purchasesState.items.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 75.dp),
                                thickness = 0.5.dp,
                                color = if (isDark) Color.White.copy(alpha = 0.12f)
                                else Color.Black.copy(alpha = 0.10f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SyncPurchasesCard(
    purchasesState: PurchasesUiState,
    lastSyncedLabel: String?,
    mutedColor: Color,
    onSyncPurchases: () -> Unit
) {
    IosSettingsCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = !purchasesState.isSyncing) { onSyncPurchases() }
                .padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (purchasesState.isSyncing) {
                        stringResource(R.string.settings_syncing_purchases)
                    } else {
                        stringResource(R.string.settings_sync_purchases)
                    },
                    color = IosBlue,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
                val sub = purchasesState.statusMessage ?: lastSyncedLabel
                if (!sub.isNullOrBlank()) {
                    Spacer(Modifier.height(1.dp))
                    Text(
                        text = sub,
                        color = mutedColor,
                        fontSize = 12.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (purchasesState.isSyncing) {
                Spacer(Modifier.width(10.dp))
                CircularProgressIndicator(
                    color = IosBlue,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }

    if (!purchasesState.errorMessage.isNullOrBlank()) {
        Spacer(Modifier.height(6.dp))
        Text(
            text = purchasesState.errorMessage,
            color = IosRed,
            fontSize = 12.5.sp,
            lineHeight = 16.sp,
            modifier = Modifier.padding(horizontal = 12.dp)
        )
    }
}

/* -------------------------------------------------------------------------- *
 * Sub-Page 4: Credits
 * -------------------------------------------------------------------------- */

@Composable
internal fun CreditsSubPage(
    topContentPadding: Dp,
    bottomContentPadding: Dp,
    scrollState: ScrollState = rememberScrollState()
) {
    val context = LocalContext.current
    val isDark = LocalAppColors.current.isDark
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant
    val authState by com.ios27.appstore.data.remote.play.GooglePlayAuthManager.authState.collectAsState()
    val signedInEmail = (authState as? com.ios27.appstore.data.remote.play.PlayAuthState.SignedIn)
        ?.email
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
    var showSupportComposer by remember { mutableStateOf(false) }
    var showDeveloperMessage by remember { mutableStateOf(false) }

    fun openExternalUrl(url: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        runCatching { context.startActivity(intent) }.onFailure {
            LiquidGlassNotificationManager.show(
                message = context.getString(R.string.common_unable_open_link),
                type = LiquidGlassNotificationType.Error
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(
                top = topContentPadding + 8.dp,
                start = 16.dp,
                end = 16.dp,
                bottom = bottomContentPadding
            )
    ) {
        // Clean centered iOS Developer Profile Header
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val rimColor = if (isDark) {
                Color.White.copy(alpha = 0.14f)
            } else {
                Color.Black.copy(alpha = 0.10f)
            }

            Image(
                painter = painterResource(R.drawable.credits_dev_portrait),
                contentDescription = "Yuns Farqed",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(92.dp)
                    .clip(CircleShape)
                    .border(1.dp, rimColor, CircleShape)
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = "Yuns Farqed",
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "IQ200Y · Appndroid Store Developer",
                color = mutedColor,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center
            )
        }

        Spacer(Modifier.height(24.dp))

        IosSettingsSectionTitle(stringResource(R.string.settings_community_social))
        IosSettingsCard {
            // GitHub Repository Link
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { openExternalUrl("https://github.com/IQ200Y/Appndroid-Store") }
                    .padding(horizontal = 16.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier.size(28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_github_mark),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.credits_source_github),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "\u2066github.com/IQ200Y/Appndroid-Store\u2069",
                        color = mutedColor,
                        fontSize = 12.5.sp,
                        style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr)
                    )
                }
                Spacer(Modifier.width(8.dp))
                IosSettingsChevron()
            }

            IosSettingsDivider(indented = true)

            // Instagram Link
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { openExternalUrl("https://www.instagram.com/qi10y") }
                    .padding(horizontal = 16.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                InstagramBrandIcon(modifier = Modifier.size(28.dp))
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.credits_follow_instagram),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "\u2066@qi10y\u2069",
                        color = mutedColor,
                        fontSize = 12.5.sp,
                        style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr)
                    )
                }
                Spacer(Modifier.width(8.dp))
                IosSettingsChevron()
            }

            IosSettingsDivider(indented = true)

            // Telegram Link
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { openExternalUrl("https://t.me/appndroidstore") }
                    .padding(horizontal = 16.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TelegramBrandIcon(modifier = Modifier.size(28.dp))
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.credits_join_telegram),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 15.5.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "\u2066t.me/appndroidstore\u2069",
                        color = mutedColor,
                        fontSize = 12.5.sp,
                        style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr)
                    )
                }
                Spacer(Modifier.width(8.dp))
                IosSettingsChevron()
            }
        }

        Spacer(Modifier.height(22.dp))

        IosSettingsSectionTitle(stringResource(R.string.settings_support_feedback))
        IosSettingsCard {
            // Row 1: Email Support
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        if (!signedInEmail.isNullOrBlank()) {
                            showSupportComposer = true
                        } else {
                            val subject = "[Appndroid Store v${com.ios27.appstore.BuildConfig.VERSION_NAME}] Support / Feedback"
                            val body = "\n\n${buildSupportDiagnosticsBlock()}"
                            launchSupportEmailIntent(
                                context = context,
                                subject = subject,
                                body = body
                            )
                        }
                    }
                    .padding(horizontal = 16.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier.size(28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_gmail_support),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(25.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.credits_email_support),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "\u2066$SUPPORT_EMAIL_ADDRESS\u2069",
                        color = mutedColor,
                        fontSize = 12.5.sp,
                        style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr)
                    )
                }
                Spacer(Modifier.width(8.dp))
                IosSettingsChevron()
            }

            IosSettingsDivider(indented = true)

            // Row 2: GitHub Issues
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { openExternalUrl("https://github.com/IQ200Y/Appndroid-Store/issues") }
                    .padding(horizontal = 16.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier.size(28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = StandaloneOctocatIcon,
                        contentDescription = null,
                        tint = if (isDark) Color.White else Color(0xFF181717),
                        modifier = Modifier.size(24.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.credits_github_issues),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "\u2066github.com/IQ200Y/Appndroid-Store/issues\u2069",
                        color = mutedColor,
                        fontSize = 12.5.sp,
                        style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr)
                    )
                }
                Spacer(Modifier.width(8.dp))
                IosSettingsChevron()
            }
        }

        Spacer(Modifier.height(24.dp))

        val devPillBg = if (isDark) Color(0xFF1C1C1E) else Color.White
        val devPillBorder = if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.08f)
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(devPillBg)
                    .border(0.5.dp, devPillBorder, CircleShape)
                    .clickable(role = Role.Button) { showDeveloperMessage = true }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.ChatBubbleOutline,
                    contentDescription = null,
                    tint = Color(0xFF0A84FF),
                    modifier = Modifier.size(15.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.dev_message_button),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(Modifier.height(24.dp))
    }

    if (showSupportComposer && !signedInEmail.isNullOrBlank()) {
        SupportEmailComposerSheet(
            signedInEmail = signedInEmail,
            onDismiss = { showSupportComposer = false }
        )
    }

    if (showDeveloperMessage) {
        DeveloperMessageSheet(
            onDismiss = { showDeveloperMessage = false }
        )
    }
}

private val StandaloneOctocatIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "StandaloneOctocat",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 20f,
        viewportHeight = 20f
    ).apply {
        group(translationX = -1.4f, translationY = -4.1f) {
            addPath(
                pathData = PathParser().parsePathString(
                    "M9.025,23.105 L9.01,21.065 " +
                        "c-3.338,0.724 -4.042,-1.61 -4.042,-1.61 " +
                        "C4.422,18.07 3.633,17.7 3.633,17.7 " +
                        "c-1.087,-0.744 0.084,-0.729 0.084,-0.729 " +
                        "c1.205,0.084 1.838,1.236 1.838,1.236 " +
                        "c1.07,1.835 2.809,1.305 3.495,0.998 " +
                        "c0.108,-0.776 0.417,-1.305 0.76,-1.605 " +
                        "c-2.665,-0.3 -5.466,-1.332 -5.466,-5.93 " +
                        "c0,-1.31 0.465,-2.38 1.235,-3.22 " +
                        "c-0.135,-0.303 -0.54,-1.523 0.105,-3.176 " +
                        "c0,0 1.005,-0.322 3.3,1.23 " +
                        "c0.96,-0.267 1.98,-0.399 3,-0.405 " +
                        "c1.02,0.006 2.04,0.138 3,0.405 " +
                        "c2.28,-1.552 3.285,-1.23 3.285,-1.23 " +
                        "c0.645,1.653 0.24,2.873 0.12,3.176 " +
                        "c0.765,0.84 1.23,1.91 1.23,3.22 " +
                        "c0,4.61 -2.805,5.625 -5.475,5.92 " +
                        "c0.42,0.36 0.81,1.096 0.81,2.22 " +
                        "c0,1.606 -0.015,2.896 -0.015,3.286 Z"
                ).toNodes(),
                fill = SolidColor(Color.White)
            )
        }
    }.build()
}

/* -------------------------------------------------------------------------- *
 * GeoBlock Alert Card (In-Window Smoked Liquid Glass)
 * -------------------------------------------------------------------------- */

@Composable
fun GeoBlockAlertDialog(
    alert: GeoBlockAlert,
    onDismiss: () -> Unit
) {
    Ios26LiquidGlassAlert(
        expanded = true,
        title = stringResource(R.string.settings_region_restricted),
        message = alert.message,
        actions = listOf(
            Ios26AlertAction(
                label = stringResource(R.string.common_ok),
                role = Ios26AlertActionRole.DEFAULT,
                onClick = onDismiss
            )
        ),
        onDismissRequest = onDismiss
    )
}

/* -------------------------------------------------------------------------- *
 * Realistic Mini Appndroid Store Navigation Bar Preview
 * -------------------------------------------------------------------------- */

@Composable
private fun isPortraitDeviceOrientation(): Boolean {
    val configuration = LocalConfiguration.current
    return configuration.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT ||
        configuration.screenHeightDp >= configuration.screenWidthDp
}

@Composable
private fun RealisticLiquidGlassNavBarPreview(
    navBarConfig: LiquidGlassNavBarConfig,
    tabOrder: List<AppTab> = AppTab.DefaultOrder,
    modifier: Modifier = Modifier,
    sideNavBarEdge: SideNavBarEdge = SideNavBarEdge.RIGHT,
    sideNavBarVerticalBias: Float = SettingsRepository.DEFAULT_SIDE_NAV_BAR_VERTICAL_BIAS,
    initialSelectedTabId: Int = AppTab.TODAY.id,
    interactive: Boolean = true,
    previewHeight: Dp = 156.dp,
    floatingElevation: Dp = 0.dp
) {
    val isDark = LocalAppColors.current.isDark
    val previewBackdrop = rememberLayerBackdrop()
    var selectedTabId by rememberSaveable(initialSelectedTabId) {
        mutableIntStateOf(initialSelectedTabId.coerceIn(0, 4))
    }

    val layout = LocalAppWindowLayout.current
    val isPortraitOrientation = isPortraitDeviceOrientation()
    val isSidePreview = navBarConfig.barPosition == NavBarPosition.SIDE
    val isPortraitSidePreview = isPortraitOrientation && isSidePreview

    val animatedCornerRadius by animateDpAsState(
        targetValue = if (isPortraitSidePreview) 26.dp else 24.dp,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = 340f),
        label = "previewCardCornerRadius"
    )
    val cardShape = RoundedCornerShape(animatedCornerRadius)
    val rimColor = if (isDark) {
        Color.White.copy(alpha = 0.14f)
    } else {
        Color.Black.copy(alpha = if (isPortraitSidePreview) 0.10f else 0.08f)
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer { clip = false },
        contentAlignment = Alignment.Center
    ) {
        val portraitScale = ((previewHeight - 188.dp) / (298.dp - 188.dp)).coerceIn(0f, 1f)
        val targetCardWidth = if (isPortraitSidePreview) {
            lerp(118.dp, 174.dp, portraitScale).coerceAtMost(maxWidth)
        } else {
            maxWidth
        }
        val animatedCardWidth by animateDpAsState(
            targetValue = targetCardWidth,
            animationSpec = spring(dampingRatio = 0.82f, stiffness = 340f),
            label = "previewCardWidth"
        )

        val cardShadowModifier = if (floatingElevation > 0.5.dp) {
            Modifier.shadow(
                elevation = floatingElevation,
                shape = cardShape,
                clip = false,
                ambientColor = Color.Black.copy(alpha = if (isDark) 0.65f else 0.22f),
                spotColor = Color.Black.copy(alpha = if (isDark) 0.65f else 0.22f)
            )
        } else {
            Modifier
        }

        Box(
            modifier = Modifier
                .width(animatedCardWidth)
                .height(previewHeight)
                .then(cardShadowModifier)
                .graphicsLayer { clip = false }
        ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .clip(cardShape)
                .layerBackdrop(previewBackdrop)
        ) {
            Image(
                painter = painterResource(R.drawable.navbar_preview_bg),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        Box(
            modifier = Modifier
                .matchParentSize()
                .border(0.75.dp, rimColor, cardShape)
        )

        val effectivePreviewIsTop = navBarConfig.barPosition == NavBarPosition.TOP ||
            (navBarConfig.barPosition == NavBarPosition.AUTO && layout.isTablet)
        val previewDisplayMode = when (navBarConfig.displayMode) {
            NavBarDisplayMode.AUTO ->
                if (layout.isTablet && effectivePreviewIsTop) NavBarDisplayMode.AUTO
                else NavBarDisplayMode.ICONS_AND_LABELS
            else -> navBarConfig.displayMode
        }

        val targetVerticalBias = if (effectivePreviewIsTop) -1f else 1f
        val animatedVerticalBias by animateFloatAsState(
            targetValue = targetVerticalBias,
            animationSpec = spring(
                dampingRatio = 0.78f,
                stiffness = 320f
            ),
            label = "previewNavBarVerticalGlide"
        )

        val targetSideHorizontalBias = if (sideNavBarEdge == SideNavBarEdge.LEFT) -1f else 1f
        val animatedSideHorizontalBias by animateFloatAsState(
            targetValue = targetSideHorizontalBias,
            animationSpec = spring(dampingRatio = 0.80f, stiffness = 340f),
            label = "previewSideHorizontalBias"
        )
        val targetSideVerticalBias = (-1f + 2f * sideNavBarVerticalBias.coerceIn(0f, 1f)).coerceIn(-1f, 1f)
        val animatedSideVerticalBias by animateFloatAsState(
            targetValue = targetSideVerticalBias,
            animationSpec = spring(dampingRatio = 0.80f, stiffness = 340f),
            label = "previewSideVerticalBias"
        )

        Crossfade(
            targetState = isSidePreview,
            animationSpec = tween(durationMillis = 180),
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { clip = false },
            label = "previewOrientationCrossfade"
        ) { showSide ->
            if (showSide) {
                val outerLayoutDirection = LocalLayoutDirection.current
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { clip = false }
                ) {
                    val previewSlotH: Dp
                    val previewPillW: Dp
                    val previewIconSz: Dp
                    val previewVertPad: Dp
                    val previewBleed: Dp
                    val previewSidePadH: Dp
                    val previewSidePadV: Dp
                    val previewWidthScale = navBarConfig.barWidthScale
                    if (isPortraitSidePreview) {
                        // Keep mini vertical slotHeight fixed while scaling only horizontal pillWidth
                        previewSlotH = lerp(16.dp, 23.dp, portraitScale)
                        previewPillW = (lerp(22.dp, 29.dp, portraitScale) * previewWidthScale).coerceIn(18.dp, 34.dp)
                        previewIconSz = (lerp(10.5.dp, 12.5.dp, portraitScale) * previewWidthScale).coerceIn(8.5.dp, 15.dp)
                        previewVertPad = 3.dp
                        previewBleed = 2.dp
                        previewSidePadH = 8.dp
                        previewSidePadV = 12.dp
                    } else {
                        val innerPreviewHeight = (maxHeight - 16.dp).coerceAtLeast(80.dp)
                        val miniVerticalPadding = 2.dp
                        val targetMiniRailHeight = (innerPreviewHeight * 0.46f).coerceIn(58.dp, 86.dp)
                        previewSlotH = ((targetMiniRailHeight - miniVerticalPadding * 2) / 5f).coerceIn(11.dp, 16.5.dp)
                        previewPillW = ((previewSlotH + 4.dp) * previewWidthScale).coerceIn(13.dp, 25.dp)
                        previewIconSz = (previewSlotH * 0.60f * previewWidthScale).coerceIn(6.5.dp, 12.dp)
                        previewVertPad = miniVerticalPadding
                        previewBleed = 6.dp
                        previewSidePadH = 10.dp
                        previewSidePadV = 8.dp
                    }
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = previewSidePadH, vertical = previewSidePadV)
                                .graphicsLayer { clip = false }
                        ) {
                            Box(
                                modifier = Modifier
                                    .align(
                                        BiasAlignment(
                                            horizontalBias = animatedSideHorizontalBias,
                                            verticalBias = animatedSideVerticalBias
                                        )
                                    )
                                    .graphicsLayer { clip = false }
                            ) {
                                CompositionLocalProvider(LocalLayoutDirection provides outerLayoutDirection) {
                                    SideLiquidGlassNavigationBar(
                                        selectedTab = selectedTabId,
                                        onTab = { tappedId ->
                                            if (interactive) {
                                                selectedTabId = tappedId
                                            }
                                        },
                                        screenBackdrop = previewBackdrop,
                                        navBarConfig = navBarConfig,
                                        tabOrder = tabOrder,
                                        pillWidth = previewPillW,
                                        slotHeight = previewSlotH,
                                        verticalPadding = previewVertPad,
                                        iconSize = previewIconSz,
                                        bleed = previewBleed,
                                        interactive = interactive
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                // Single continuously mounted vertical-glide slot using real layout coordinates
                // (BiasAlignment) so LayerBackdrop refraction/blur stays 100% aligned mid-flight.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = 8.dp, bottom = 6.dp)
                        .graphicsLayer { clip = false }
                ) {
                    Box(
                        modifier = Modifier
                            .align(BiasAlignment(horizontalBias = 0f, verticalBias = animatedVerticalBias))
                            .fillMaxWidth()
                            .graphicsLayer { clip = false },
                        contentAlignment = Alignment.Center
                    ) {
                        Crossfade(
                            targetState = effectivePreviewIsTop,
                            animationSpec = tween(durationMillis = 140),
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer { clip = false },
                            label = "previewNavBarStyleCrossfade"
                        ) { isTop ->
                            if (isTop) {
                                BoxWithConstraints(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp)
                                        .graphicsLayer { clip = false },
                                    contentAlignment = Alignment.Center
                                ) {
                                    TabletFloatingTabPill(
                                        activeTabId = selectedTabId,
                                        hasActiveHighlight = true,
                                        onSelectTab = { tappedId ->
                                            if (interactive) {
                                                selectedTabId = tappedId
                                            }
                                        },
                                        screenBackdrop = previewBackdrop,
                                        navBarConfig = navBarConfig,
                                        tabOrder = tabOrder,
                                        maxPillWidth = maxWidth,
                                        displayMode = previewDisplayMode,
                                        isCompactWidth = !layout.isTablet,
                                        interactive = interactive
                                    )
                                }
                            } else {
                                LiquidGlassNavigationBar(
                                    selectedTab = selectedTabId,
                                    searchActive = selectedTabId == AppTab.SEARCH.id,
                                    onTab = { tappedId ->
                                        if (interactive) {
                                            selectedTabId = tappedId
                                        }
                                    },
                                    collapsed = false,
                                    screenBackdrop = previewBackdrop,
                                    navBarConfig = navBarConfig,
                                    tabOrder = tabOrder
                                )
                            }
                        }
                    }
                }
            }
        }
        }
    }
}
