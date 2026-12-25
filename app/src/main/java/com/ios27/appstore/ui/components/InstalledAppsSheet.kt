package com.ios27.appstore.ui.components

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ios27.appstore.R
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.InstallState
import com.ios27.appstore.data.repository.AppUpdateItem
import com.ios27.appstore.data.repository.InstalledAppItem
import com.ios27.appstore.data.repository.UpdateOriginWarning
import com.ios27.appstore.data.repository.InstalledAppsRepository
import com.ios27.appstore.data.repository.UpdatesRepository
import com.ios27.appstore.data.settings.GlassSurfaceStyle
import com.ios27.appstore.data.settings.SettingsRepository
import com.ios27.appstore.installer.root.InstallerEngine
import com.ios27.appstore.ui.theme.IosFontFamily
import com.ios27.appstore.ui.theme.LocalAppColors
import com.ios27.appstore.ui.theme.LocalAppWindowLayout
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.highlight.HighlightStyle
import com.kyant.backdrop.shadow.Shadow
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

enum class InstalledAppsFilter(val labelRes: Int) {
    ALL(R.string.installed_filter_all),
    APPS(R.string.installed_filter_apps),
    GAMES(R.string.installed_filter_games),
    UPDATES(R.string.settings_updates)
}

/**
 * In-window expandable iOS 27 sheet showing user-installed apps and games
 * with instant search, 3-way (or 4-way when merged with Updates) segmented filter,
 * asynchronous PackageManager icons, and silent/standard uninstall flows.
 */
@Composable
fun InstalledAppsSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    onExitAnimationFinished: () -> Unit,
    onOpenApp: (AppInfo) -> Unit,
    modifier: Modifier = Modifier,
    initialFilter: InstalledAppsFilter? = null
) {
    val context = LocalContext.current
    val settingsState by SettingsRepository.settings.collectAsState()
    val mergeUpdatesEnabled = settingsState.mergeUpdatesWithInstalled
    val listState = rememberLazyListState()
    var activeFilter by remember { mutableStateOf(InstalledAppsFilter.ALL) }
    val updatesData = rememberAvailableUpdatesUiData(active = visible && mergeUpdatesEnabled)
    val blurReveal = rememberProgressiveBlurRevealState(listState)

    IosExpandableSheetOverlay(
        visible = visible,
        title = stringResource(
            if (mergeUpdatesEnabled) R.string.settings_installed_and_updates
            else R.string.settings_installed
        ),
        onDismiss = onDismiss,
        onExitAnimationFinished = onExitAnimationFinished,
        modifier = modifier,
        scrollReveal = blurReveal,
        onBackPress = onDismiss,
        leadingAction = if (mergeUpdatesEnabled && activeFilter == InstalledAppsFilter.UPDATES) {
            { backdrop ->
                IosSheetGlassCircleButton(
                    icon = Icons.Rounded.Refresh,
                    contentDescription = stringResource(R.string.updates_check_button),
                    backdrop = backdrop,
                    isActive = visible,
                    onClick = {
                        triggerUpdatesRefresh(
                            context = context,
                            isChecking = updatesData.isChecking,
                            updates = updatesData.updates,
                            versionHistoryPackages = updatesData.versionHistoryPackages
                        )
                    }
                )
            }
        } else {
            null
        }
    ) { topContentPadding, bottomContentPadding ->
        InstalledAppsContent(
            active = visible,
            mergeUpdatesEnabled = mergeUpdatesEnabled,
            initialFilter = initialFilter,
            showInlineRefreshButton = false,
            topContentPadding = topContentPadding,
            bottomContentPadding = bottomContentPadding,
            listState = listState,
            onDismiss = onDismiss,
            onOpenApp = onOpenApp,
            onFilterChanged = { activeFilter = it }
        )
    }
}

@Composable
internal fun InstalledAppsContent(
    active: Boolean,
    mergeUpdatesEnabled: Boolean,
    topContentPadding: Dp,
    bottomContentPadding: Dp,
    listState: LazyListState,
    onDismiss: () -> Unit,
    onOpenApp: (AppInfo) -> Unit,
    modifier: Modifier = Modifier,
    initialFilter: InstalledAppsFilter? = null,
    showInlineRefreshButton: Boolean = false,
    onFilterChanged: (InstalledAppsFilter) -> Unit = {}
) {
    val context = LocalContext.current
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant

    val installedApps by InstalledAppsRepository.installedApps.collectAsState()
    val isLoading by InstalledAppsRepository.isLoading.collectAsState()
    val availableUpdates by UpdatesRepository.availableUpdates.collectAsState()
    val updatesByPackage = remember(availableUpdates) {
        availableUpdates.associateBy { it.packageName }
    }

    var searchQuery by remember { mutableStateOf("") }
    var filterMode by remember {
        mutableStateOf(
            if (mergeUpdatesEnabled) {
                initialFilter ?: if (UpdatesRepository.availableUpdates.value.isNotEmpty()) {
                    InstalledAppsFilter.UPDATES
                } else {
                    InstalledAppsFilter.ALL
                }
            } else {
                InstalledAppsFilter.ALL
            }
        )
    }
    var pendingUninstallPackage by remember { mutableStateOf<String?>(null) }
    var activeSourcePackage by remember { mutableStateOf<String?>(null) }

    val updatesData = rememberAvailableUpdatesUiData(
        active = active && mergeUpdatesEnabled,
        searchQuery = searchQuery
    )

    LaunchedEffect(active, initialFilter) {
        if (active) {
            InstalledAppsRepository.ensureStarted(context)
            InstalledAppsRepository.refreshInstalledApps(context)
            filterMode = if (mergeUpdatesEnabled) {
                initialFilter ?: if (UpdatesRepository.availableUpdates.value.isNotEmpty()) {
                    InstalledAppsFilter.UPDATES
                } else {
                    InstalledAppsFilter.ALL
                }
            } else {
                InstalledAppsFilter.ALL
            }
        } else {
            pendingUninstallPackage = null
            activeSourcePackage = null
            searchQuery = ""
            filterMode = InstalledAppsFilter.ALL
        }
    }

    LaunchedEffect(mergeUpdatesEnabled) {
        if (!mergeUpdatesEnabled && filterMode == InstalledAppsFilter.UPDATES) {
            filterMode = InstalledAppsFilter.ALL
        }
    }

    LaunchedEffect(filterMode) {
        onFilterChanged(filterMode)
    }

    LaunchedEffect(filterMode, searchQuery) {
        activeSourcePackage = null
        pendingUninstallPackage = null
    }

    val filtered = remember(installedApps, searchQuery, filterMode) {
        val q = searchQuery.trim()
        installedApps
            .filter { item ->
                val matchesFilter = when (filterMode) {
                    InstalledAppsFilter.ALL -> true
                    InstalledAppsFilter.APPS -> !item.isGame
                    InstalledAppsFilter.GAMES -> item.isGame
                    InstalledAppsFilter.UPDATES -> false
                }
                val matchesQuery = q.isBlank() ||
                    item.appName.contains(q, ignoreCase = true) ||
                    item.packageName.contains(q, ignoreCase = true)
                matchesFilter && matchesQuery
            }
            .distinctBy { it.packageName }
    }

    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) {
            if (activeSourcePackage != null) activeSourcePackage = null
            if (pendingUninstallPackage != null) pendingUninstallPackage = null
        }
    }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            top = topContentPadding + 4.dp,
            start = 16.dp,
            end = 16.dp,
            bottom = bottomContentPadding
        )
    ) {
        item(key = "installed-controls", contentType = "installed-controls") {
            Column(modifier = Modifier.fillMaxWidth()) {
                val countLabel = when (filterMode) {
                    InstalledAppsFilter.ALL -> stringResource(R.string.installed_count_all, filtered.size)
                    InstalledAppsFilter.APPS -> stringResource(R.string.installed_count_apps, filtered.size)
                    InstalledAppsFilter.GAMES -> stringResource(R.string.installed_count_games, filtered.size)
                    InstalledAppsFilter.UPDATES -> stringResource(
                        R.string.updates_available_count,
                        updatesData.regularUpdates.size
                    )
                }
                Text(
                    text = countLabel,
                    color = mutedColor,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                Spacer(Modifier.height(10.dp))

                InstalledSearchBar(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it }
                )
                Spacer(Modifier.height(10.dp))

                InstalledSegmentedFilter(
                    selected = filterMode,
                    mergeUpdatesEnabled = mergeUpdatesEnabled,
                    updatesCount = availableUpdates.size,
                    onSelect = { filterMode = it }
                )
                Spacer(Modifier.height(14.dp))
            }
        }

        if (mergeUpdatesEnabled && filterMode == InstalledAppsFilter.UPDATES) {
            availableUpdatesListItems(
                data = updatesData,
                context = context,
                searchQuery = searchQuery,
                showInlineRefreshButton = showInlineRefreshButton,
                embeddedInScrollList = true,
                onDismiss = onDismiss,
                onOpenApp = onOpenApp
            )
        } else {
            when {
                isLoading && installedApps.isEmpty() -> {
                    item(key = "installed-loading", contentType = "installed-loading") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 56.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                color = IosBlue,
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                }

                filtered.isEmpty() -> {
                    item(key = "installed-empty", contentType = "installed-empty") {
                        IosSettingsCard {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = if (searchQuery.isNotBlank()) {
                                        stringResource(R.string.installed_no_matching)
                                    } else {
                                        stringResource(R.string.installed_none)
                                    },
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = if (searchQuery.isNotBlank()) {
                                        stringResource(R.string.installed_no_matching_desc)
                                    } else {
                                        stringResource(R.string.installed_none_desc)
                                    },
                                    color = mutedColor,
                                    fontSize = 13.5.sp,
                                    lineHeight = 18.sp,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }

                else -> {
                    itemsIndexed(
                        items = filtered,
                        key = { _, item -> item.packageName },
                        contentType = { _, _ -> "installed-app-row" }
                    ) { index, item ->
                        IosGroupedCardRow(
                            index = index,
                            totalCount = filtered.size,
                            dividerStartPadding = 76.dp
                        ) {
                            InstalledAppRow(
                                item = item,
                                updateItem = updatesByPackage[item.packageName],
                                showSourceTooltip = activeSourcePackage == item.packageName,
                                showUninstallConfirm = pendingUninstallPackage == item.packageName,
                                onToggleSourceTooltip = {
                                    pendingUninstallPackage = null
                                    activeSourcePackage = if (activeSourcePackage == item.packageName) {
                                        null
                                    } else {
                                        item.packageName
                                    }
                                },
                                onDismissSourceTooltip = {
                                    if (activeSourcePackage == item.packageName) {
                                        activeSourcePackage = null
                                    }
                                },
                                onOpen = {
                                    runCatching {
                                        activeSourcePackage = null
                                        pendingUninstallPackage = null
                                        onDismiss()
                                        onOpenApp(
                                            AppInfo(
                                                packageName = item.packageName,
                                                name = item.appName,
                                                versionName = item.versionName,
                                                versionCode = item.versionCode,
                                                sizeBytes = item.apkSizeBytes,
                                                isInstalled = true,
                                                installState = InstallState.OPEN
                                            )
                                        )
                                    }
                                },
                                onUninstallClick = {
                                    runCatching {
                                        activeSourcePackage = null
                                        if (InstallerEngine.isSilentUninstallActive(context)) {
                                            pendingUninstallPackage = item.packageName
                                        } else {
                                            pendingUninstallPackage = null
                                            InstallerEngine.uninstallApp(context, item.packageName)
                                        }
                                    }
                                },
                                onDismissUninstallConfirm = {
                                    if (pendingUninstallPackage == item.packageName) {
                                        pendingUninstallPackage = null
                                    }
                                },
                                onConfirmUninstall = {
                                    pendingUninstallPackage = null
                                    InstallerEngine.uninstallApp(context, item.packageName)
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InstalledSearchBar(
    query: String,
    onQueryChange: (String) -> Unit
) {
    val isDark = LocalAppColors.current.isDark
    val fill = if (isDark) Color(0xFF1C1C1E) else Color(0xFFE5E5EA).copy(alpha = 0.72f)
    val textColor = MaterialTheme.colorScheme.onSurface
    val placeholderColor = MaterialTheme.colorScheme.onSurfaceVariant

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp)
            .clip(CircleShape)
            .background(fill)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = placeholderColor,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(8.dp))
        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.weight(1f),
            singleLine = true,
            cursorBrush = SolidColor(IosBlue),
            textStyle = TextStyle(
                fontFamily = IosFontFamily,
                color = textColor,
                fontSize = 15.sp,
                fontWeight = FontWeight.Normal
            ),
            decorationBox = { inner ->
                if (query.isEmpty()) {
                    Text(
                        text = stringResource(R.string.installed_search_hint),
                        color = placeholderColor,
                        fontSize = 15.sp,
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
                    .background(placeholderColor.copy(alpha = 0.28f))
                    .clickable(role = Role.Button) { onQueryChange("") },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.search_clear_search_cd),
                    tint = textColor,
                    modifier = Modifier.size(13.dp)
                )
            }
        }
    }
}

internal fun logicalToPhysicalSegmentIndex(logicalIndex: Int, count: Int, isRtl: Boolean): Int {
    val maxIndex = (count - 1).coerceAtLeast(0)
    val clamped = logicalIndex.coerceIn(0, maxIndex)
    return if (isRtl) maxIndex - clamped else clamped
}

internal fun physicalToLogicalSegmentIndex(physicalIndex: Int, count: Int, isRtl: Boolean): Int {
    val maxIndex = (count - 1).coerceAtLeast(0)
    val clamped = physicalIndex.coerceIn(0, maxIndex)
    return if (isRtl) maxIndex - clamped else clamped
}

@Composable
private fun InstalledSegmentedFilter(
    selected: InstalledAppsFilter,
    mergeUpdatesEnabled: Boolean,
    updatesCount: Int,
    onSelect: (InstalledAppsFilter) -> Unit
) {
    val controlsStyle = LocalLiquidGlassConfig.current.controlsStyle
    val controlsStyleState = rememberUpdatedState(controlsStyle)
    val isDark = LocalAppColors.current.isDark
    val isTablet = LocalAppWindowLayout.current.isTablet
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val currentIsRtl by rememberUpdatedState(isRtl)
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val segBackdrop = rememberLayerBackdrop()

    val trackColor = if (isDark) Color(0xFF1C1C1E) else Color(0xFFE5E5EA)
    val borderColor = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.05f)
    val options = remember(mergeUpdatesEnabled) {
        if (mergeUpdatesEnabled) {
            listOf(
                InstalledAppsFilter.ALL,
                InstalledAppsFilter.APPS,
                InstalledAppsFilter.GAMES,
                InstalledAppsFilter.UPDATES
            )
        } else {
            listOf(
                InstalledAppsFilter.ALL,
                InstalledAppsFilter.APPS,
                InstalledAppsFilter.GAMES
            )
        }
    }
    val maxIndex = (options.size - 1).coerceAtLeast(1)
    val selectedIndex = options.indexOf(selected).coerceIn(0, maxIndex)
    val targetPhysicalIndex = logicalToPhysicalSegmentIndex(selectedIndex, options.size, isRtl)

    // Strictly tracked in physical Left-to-Right slot coordinates [0f .. maxIndex] so LTR and RTL
    // pointer coordinates never double-mirror or jump off-track.
    val dropletPosition = remember { Animatable(targetPhysicalIndex.toFloat()) }
    var isPressed by remember { mutableStateOf(false) }
    var isDragging by remember { mutableStateOf(false) }
    var velocityX by remember { mutableFloatStateOf(0f) }
    var lastDragUptimeMs by remember { mutableLongStateOf(0L) }
    var lastHapticSegment by remember { mutableStateOf(targetPhysicalIndex) }

    val springSpec = remember { spring<Float>(dampingRatio = 0.78f, stiffness = 460f) }
    val currentSelected by rememberUpdatedState(selected)
    val currentOnSelect by rememberUpdatedState(onSelect)

    LaunchedEffect(isRtl, options.size) {
        val snapPhysical = logicalToPhysicalSegmentIndex(
            options.indexOf(currentSelected).coerceIn(0, maxIndex),
            options.size,
            isRtl
        )
        lastHapticSegment = snapPhysical
        dropletPosition.snapTo(snapPhysical.toFloat())
    }

    LaunchedEffect(targetPhysicalIndex, isDragging) {
        if (!isDragging) {
            lastHapticSegment = targetPhysicalIndex
            dropletPosition.animateTo(
                targetValue = targetPhysicalIndex.toFloat(),
                animationSpec = springSpec
            )
        }
    }

    LaunchedEffect(isDragging) {
        if (!isDragging) {
            velocityX = 0f
            return@LaunchedEffect
        }
        while (isDragging) {
            delay(16)
            if (SystemClock.uptimeMillis() - lastDragUptimeMs > 24L && abs(velocityX) > 10f) {
                velocityX *= 0.72f
                if (abs(velocityX) <= 10f) velocityX = 0f
            }
        }
    }

    val morphProgress by animateFloatAsState(
        targetValue = if (isPressed || isDragging) 1f else 0f,
        animationSpec = springSpec,
        label = "installedSegMorph"
    )
    val animatedVelNorm by animateFloatAsState(
        targetValue = (velocityX / 1200f).coerceIn(-1f, 1f),
        animationSpec = springSpec,
        label = "installedSegVelNorm"
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(38.dp)
    ) {
        val inset = 3.dp
        val segmentWidth = (maxWidth - inset * 2) / options.size
        val pillHeight = maxHeight - inset * 2
        val insetPx = with(density) { inset.toPx() }
        val segmentWidthPx = with(density) { segmentWidth.toPx() }
        val pos = dropletPosition.value.coerceIn(0f, maxIndex.toFloat())
        val isLiquidGlass = controlsStyle == GlassSurfaceStyle.LIQUID_GLASS
        val isFrosted = controlsStyle == GlassSurfaceStyle.FROSTED
        val captureBackdrop = morphProgress > 0.01f && isLiquidGlass

        // Layer 1: Track + labels captured into local segBackdrop ONLY during active press/drag in Liquid Glass mode.
        Box(
            modifier = Modifier
                .matchParentSize()
                .clip(CircleShape)
                .then(
                    if (captureBackdrop) Modifier.layerBackdrop(segBackdrop) else Modifier
                )
                .background(trackColor)
                .border(0.5.dp, borderColor, CircleShape)
        ) {
            if (!captureBackdrop) {
                val pillFillColor = if (isFrosted) {
                    Color.White.copy(alpha = if (isDark) 0.20f else 0.85f)
                } else {
                    if (isDark) Color(0xFF3A3A3C) else Color.White
                }
                val pillRimColor = Color.White.copy(alpha = if (isDark) 0.28f else 0.95f)
                Box(
                    modifier = Modifier
                        .align(AbsoluteAlignment.TopLeft)
                        .graphicsLayer {
                            val stretch = abs(animatedVelNorm) * 0.03f * morphProgress
                            translationX = insetPx + segmentWidthPx * pos
                            translationY = insetPx
                            if (controlsStyleState.value != GlassSurfaceStyle.LIQUID_GLASS && morphProgress > 0.01f) {
                                scaleX = (1f + 0.04f * morphProgress + stretch).coerceIn(1f, 1.07f)
                                scaleY = (1f - stretch * 1.4f).coerceIn(0.95f, 1.0f)
                            }
                        }
                        .width(segmentWidth)
                        .height(pillHeight)
                        .shadow(
                            elevation = if (isDark) 0.dp else 2.dp,
                            shape = CircleShape,
                            clip = false,
                            ambientColor = Color.Black.copy(alpha = if (isDark) 0.30f else 0.14f),
                            spotColor = Color.Black.copy(alpha = if (isDark) 0.30f else 0.14f)
                        )
                        .clip(CircleShape)
                        .background(
                            color = pillFillColor,
                            shape = CircleShape
                        )
                        .then(
                            if (isFrosted) {
                                Modifier.border(0.75.dp, pillRimColor, CircleShape)
                            } else {
                                Modifier
                            }
                        )
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(inset),
                verticalAlignment = Alignment.CenterVertically
            ) {
                options.forEachIndexed { idx, option ->
                    val physicalSlotIdx = logicalToPhysicalSegmentIndex(idx, options.size, isRtl)
                    val isActiveSegment = pos.roundToInt().coerceIn(0, maxIndex) == physicalSlotIdx
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .semantics {
                                role = Role.Tab
                                this.selected = option == selected
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        val isFourWay = options.size == 4
                        val labelFontSize = when {
                            !isFourWay -> 13.5.sp
                            isTablet -> 13.sp
                            else -> 12.sp
                        }
                        Row(
                            modifier = Modifier.padding(horizontal = if (isFourWay) 4.dp else 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)
                        ) {
                            Text(
                                text = stringResource(option.labelRes),
                                color = if (isActiveSegment) MaterialTheme.colorScheme.onSurface
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = labelFontSize,
                                fontWeight = if (isActiveSegment) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (option == InstalledAppsFilter.UPDATES && updatesCount > 0) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFFFF3B30))
                                )
                            }
                        }
                    }
                }
            }
        }

        // Layer 2: Crystal-clear refractive Liquid Glass capsule overlaid on press/drag.
        if (captureBackdrop) {
            Box(
                modifier = Modifier
                    .align(AbsoluteAlignment.TopLeft)
                    .graphicsLayer {
                        val stretch = abs(animatedVelNorm) * 0.03f * morphProgress
                        translationX = insetPx + segmentWidthPx * pos
                        translationY = insetPx
                        scaleX = (1f + 0.04f * morphProgress + stretch).coerceIn(1f, 1.07f)
                        scaleY = (1f - stretch * 1.4f).coerceIn(0.95f, 1.0f)
                    }
                    .width(segmentWidth)
                    .height(pillHeight)
                    .drawBackdrop(
                        backdrop = segBackdrop,
                        shape = { CircleShape },
                        effects = {
                            val minDim = minOf(size.width, size.height)
                            if (minDim > 1f) {
                                vibrancy()
                                if (controlsStyleState.value == GlassSurfaceStyle.FROSTED) {
                                    blur(8.dp.toPx())
                                } else {
                                    val safeRefH = (10.dp.toPx() * morphProgress)
                                        .coerceIn(0f, (minDim * 0.34f).coerceAtLeast(0f))
                                    val safeRefA = (16.dp.toPx() * morphProgress).coerceAtLeast(0f)
                                    if (safeRefH >= 0.75f && safeRefA >= 0.75f) {
                                        lens(
                                            refractionHeight = safeRefH,
                                            refractionAmount = safeRefA,
                                            depthEffect = true,
                                            chromaticAberration = true
                                        )
                                    }
                                }
                            }
                        },
                        highlight = {
                            Highlight(
                                width = 0.75.dp,
                                alpha = 0.90f,
                                style = HighlightStyle.Default
                            )
                        },
                        shadow = {
                            Shadow(
                                radius = 6.dp,
                                offset = DpOffset(0.dp, 2.dp),
                                color = Color.Black.copy(alpha = if (isDark) 0.28f else 0.15f)
                            )
                        },
                        onDrawSurface = {
                            val surfaceAlpha = if (controlsStyleState.value == GlassSurfaceStyle.FROSTED) {
                                (if (isDark) 0.24f else 0.56f) * morphProgress
                            } else {
                                (if (isDark) 0.10f else 0.18f) * morphProgress
                            }
                            drawRect(Color.White.copy(alpha = surfaceAlpha))
                        }
                    )
            )
        }

        // Unified gesture overlay strictly locking parent scroll/sheet gestures during tap or drag.
        Box(
            modifier = Modifier
                .matchParentSize()
                .pointerInput(options.size, segmentWidthPx, insetPx, isRtl) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        isPressed = true
                        val downPos = down.position
                        var lastPos = downPos
                        var lastMoveX = downPos.x
                        var hasDragged = false
                        var releasedCleanly = false
                        velocityX = 0f
                        lastDragUptimeMs = SystemClock.uptimeMillis()
                        val initialLogical = options.indexOf(currentSelected).coerceIn(0, maxIndex)
                        lastHapticSegment = logicalToPhysicalSegmentIndex(initialLogical, options.size, currentIsRtl)

                        val dragSlop = viewConfiguration.touchSlop * 0.4f
                        val safeSegWidth = segmentWidthPx.coerceAtLeast(1f)
                        val startNorm = ((downPos.x - insetPx - safeSegWidth * 0.5f) / safeSegWidth)
                            .coerceIn(0f, maxIndex.toFloat())

                        try {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Main)
                                val change = event.changes.firstOrNull { it.id == down.id }
                                    ?: event.changes.firstOrNull()
                                if (change == null || !change.pressed) {
                                    if (change != null) {
                                        lastPos = change.position
                                        change.consume()
                                        releasedCleanly = true
                                    }
                                    break
                                }
                                change.consume()
                                lastPos = change.position

                                val totalDx = lastPos.x - downPos.x
                                if (!hasDragged && abs(totalDx) > dragSlop) {
                                    hasDragged = true
                                    isDragging = true
                                    velocityX = 0f
                                    lastDragUptimeMs = SystemClock.uptimeMillis()
                                    lastMoveX = lastPos.x
                                    val initPos = (startNorm + totalDx / safeSegWidth)
                                        .coerceIn(0f, maxIndex.toFloat())
                                    val snapped = initPos.roundToInt().coerceIn(0, maxIndex)
                                    if (snapped != lastHapticSegment) {
                                        lastHapticSegment = snapped
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                        dropletPosition.snapTo(initPos)
                                    }
                                } else if (hasDragged) {
                                    val dragDeltaX = lastPos.x - lastMoveX
                                    lastMoveX = lastPos.x
                                    val now = SystemClock.uptimeMillis()
                                    val dtMs = (now - lastDragUptimeMs).coerceAtLeast(1L)
                                    val instantVx = dragDeltaX / (dtMs / 1000f)
                                    velocityX = velocityX * 0.35f + instantVx * 0.65f
                                    lastDragUptimeMs = now

                                    val nextPos = (dropletPosition.value + dragDeltaX / safeSegWidth)
                                        .coerceIn(0f, maxIndex.toFloat())
                                    val hovered = nextPos.roundToInt().coerceIn(0, maxIndex)
                                    if (hovered != lastHapticSegment) {
                                        lastHapticSegment = hovered
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                        dropletPosition.snapTo(nextPos)
                                    }
                                }
                            }
                        } finally {
                            isDragging = false
                            isPressed = false
                            velocityX = 0f
                            if (!releasedCleanly) {
                                val revertLogical = options.indexOf(currentSelected).coerceIn(0, maxIndex)
                                val revertPhysical = logicalToPhysicalSegmentIndex(revertLogical, options.size, currentIsRtl)
                                scope.launch { dropletPosition.animateTo(revertPhysical.toFloat(), springSpec) }
                            }
                        }

                        if (releasedCleanly) {
                            if (!hasDragged) {
                                val tappedPhysical = ((lastPos.x - insetPx) / safeSegWidth)
                                    .toInt()
                                    .coerceIn(0, maxIndex)
                                val tappedLogical = physicalToLogicalSegmentIndex(tappedPhysical, options.size, currentIsRtl)
                                val tappedOption = options[tappedLogical]
                                scope.launch { dropletPosition.animateTo(tappedPhysical.toFloat(), springSpec) }
                                if (tappedOption != currentSelected) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    currentOnSelect(tappedOption)
                                }
                            } else {
                                val targetPhysical = dropletPosition.value.roundToInt().coerceIn(0, maxIndex)
                                val targetLogical = physicalToLogicalSegmentIndex(targetPhysical, options.size, currentIsRtl)
                                val target = options[targetLogical]
                                scope.launch { dropletPosition.animateTo(targetPhysical.toFloat(), springSpec) }
                                if (target != currentSelected) {
                                    currentOnSelect(target)
                                }
                            }
                        }
                    }
                }
        )
    }
}

@Composable
private fun InstalledAppRow(
    item: InstalledAppItem,
    updateItem: AppUpdateItem?,
    showSourceTooltip: Boolean,
    showUninstallConfirm: Boolean,
    onToggleSourceTooltip: () -> Unit,
    onDismissSourceTooltip: () -> Unit,
    onOpen: () -> Unit,
    onUninstallClick: () -> Unit,
    onDismissUninstallConfirm: () -> Unit,
    onConfirmUninstall: () -> Unit
) {
    val isDark = LocalAppColors.current.isDark
    val isTablet = LocalAppWindowLayout.current.isTablet
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant
    var lastTooltipDismissMs by remember(item.packageName) { mutableLongStateOf(0L) }
    val sourceAnchor = rememberIosMorphMenuAnchor()
    val uninstallAnchor = rememberIosMorphMenuAnchor()
    val versionLabel = if (item.versionName.isNotBlank()) {
        "v${item.versionName}"
    } else {
        stringResource(R.string.installed_state_installed)
    }
    val subtitle = if (item.sizeFormatted.isNotBlank()) {
        "$versionLabel · ${item.sizeFormatted}"
    } else {
        versionLabel
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 15.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(
                        role = Role.Button,
                        onClickLabel = stringResource(R.string.common_open_item, item.appName),
                        onClick = onOpen
                    )
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                InstalledAppIcon(
                    packageName = item.packageName,
                    appName = item.appName
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.appName,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        color = mutedColor,
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (isTablet && updateItem != null) {
                Spacer(Modifier.width(8.dp))
                IosAppActionButton(
                    app = updateItem.playApp,
                    compact = true,
                    variant = IosActionButtonVariant.SECONDARY_PILL
                )
            }
            Spacer(Modifier.width(4.dp))
            Box(contentAlignment = Alignment.Center) {
                val infoAlpha by animateFloatAsState(
                    targetValue = if (showSourceTooltip) 0.88f else 0.42f,
                    animationSpec = tween(durationMillis = 150),
                    label = "installedSourceInfoAlpha"
                )
                val installSourceLabel = stringResource(R.string.installed_source_title)
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .morphMenuAnchor(sourceAnchor)
                        .clip(CircleShape)
                        .clickable(
                            role = Role.Button,
                            onClickLabel = installSourceLabel,
                            onClick = {
                                if (showSourceTooltip) {
                                    onDismissSourceTooltip()
                                } else if (SystemClock.uptimeMillis() - lastTooltipDismissMs > 160L) {
                                    onToggleSourceTooltip()
                                }
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = installSourceLabel,
                        tint = (if (showSourceTooltip) MaterialTheme.colorScheme.onSurface else mutedColor)
                            .copy(alpha = infoAlpha),
                        modifier = Modifier.size(18.dp)
                    )
                }

                InstalledSourceMorphPopover(
                    expanded = showSourceTooltip,
                    sourceDisplay = item.installSourceDisplay,
                    isDark = isDark,
                    anchor = sourceAnchor,
                    onDismiss = {
                        lastTooltipDismissMs = SystemClock.uptimeMillis()
                        onDismissSourceTooltip()
                    }
                )
            }
            Spacer(Modifier.width(6.dp))
            Box(contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .morphMenuAnchor(uninstallAnchor)
                        .height(32.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFFF3B30))
                        .pressScale(0.94f)
                        .clickable(role = Role.Button, onClick = onUninstallClick)
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.installed_uninstall),
                        color = Color.White,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false
                    )
                }

                UninstallConfirmMorphPopover(
                    expanded = showUninstallConfirm,
                    appName = item.appName,
                    isDark = isDark,
                    anchor = uninstallAnchor,
                    onCancel = onDismissUninstallConfirm,
                    onConfirm = onConfirmUninstall
                )
            }
        }
        if (updateItem != null) {
            val classifiedWarning = rememberAppOriginWarning(
                packageName = item.packageName,
                isUpdateAvailable = true
            )
            val originWarning = if (updateItem.originWarning != UpdateOriginWarning.NONE) {
                updateItem.originWarning
            } else {
                classifiedWarning
            }
            if (!isTablet) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 60.dp, top = 4.dp, bottom = 4.dp)
                ) {
                    IosAppActionButton(
                        app = updateItem.playApp,
                        compact = true,
                        variant = IosActionButtonVariant.SECONDARY_PILL
                    )
                    AppOriginWarningText(
                        warning = originWarning,
                        maxLines = 3,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            } else if (originWarning != UpdateOriginWarning.NONE) {
                AppOriginWarningText(
                    warning = originWarning,
                    maxLines = 3,
                    modifier = Modifier.padding(start = 60.dp, top = 2.dp, bottom = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun InstalledSourceMorphPopover(
    expanded: Boolean,
    sourceDisplay: String,
    isDark: Boolean,
    anchor: IosMorphMenuAnchor,
    onDismiss: () -> Unit
) {
    val primaryText = if (isDark) Color.White else Color(0xFF000000)

    IosLiquidGlassMorphMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        anchor = anchor,
        anchorCornerRadiusDp = 18.dp,
        targetCornerRadiusDp = 20.dp,
        preferAbove = true,
        horizontalAlignment = MorphMenuAlignment.End
    ) {
        Box(
            modifier = Modifier
                .widthIn(min = 164.dp, max = 276.dp)
                .padding(horizontal = 15.dp, vertical = 11.dp)
        ) {
            Text(
                text = stringResource(R.string.installed_source_fmt, sourceDisplay),
                fontSize = 13.5.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.Medium,
                color = primaryText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun UninstallConfirmMorphPopover(
    expanded: Boolean,
    appName: String,
    isDark: Boolean,
    anchor: IosMorphMenuAnchor,
    onCancel: () -> Unit,
    onConfirm: () -> Unit
) {
    val primaryText = if (isDark) Color.White else Color(0xFF000000)
    val secondaryText = if (isDark) Color(0xFFB4B4BC) else Color(0xFF6E6E73)
    val cancelBg = if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.08f)
    val destructiveRed = if (isDark) Color(0xFFFF453A) else Color(0xFFFF3B30)

    IosLiquidGlassMorphMenu(
        expanded = expanded,
        onDismissRequest = onCancel,
        anchor = anchor,
        anchorCornerRadiusDp = 16.dp,
        targetCornerRadiusDp = 26.dp,
        preferAbove = true,
        horizontalAlignment = MorphMenuAlignment.End
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 248.dp, max = 308.dp)
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = stringResource(R.string.installed_uninstall_confirm_title, appName),
                color = primaryText,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.installed_uninstall_confirm_message),
                color = secondaryText,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                        .clip(CircleShape)
                        .background(cancelBg)
                        .pressScale(0.96f)
                        .clickable(role = Role.Button, onClick = onCancel),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.action_cancel),
                        color = primaryText,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                        .clip(CircleShape)
                        .background(destructiveRed)
                        .pressScale(0.96f)
                        .clickable(role = Role.Button, onClick = onConfirm),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.installed_uninstall),
                        color = Color.White,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun InstalledAppIcon(
    packageName: String,
    appName: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isDark = LocalAppColors.current.isDark
    val iconSize = 48.dp
    val iosIconShape = remember { RoundedCornerShape(iconSize * 0.225f) }
    val placeholderBg = if (isDark) Color(0xFF2C2C2E) else Color(0xFFE5E5EA)

    var resolvedIcon by remember(packageName) {
        mutableStateOf(InstalledAppIconLoader.peekCached(packageName))
    }

    LaunchedEffect(packageName) {
        if (resolvedIcon == null) {
            resolvedIcon = InstalledAppIconLoader.load(context, packageName)
        }
    }

    val resolved = resolvedIcon
    if (resolved == null) {
        Box(
            modifier = modifier
                .size(iconSize)
                .clip(iosIconShape)
                .background(placeholderBg),
            contentAlignment = Alignment.Center
        ) {
            IosShimmerBox(modifier = Modifier.fillMaxSize())
        }
    } else if (resolved.isFullBleed) {
        Box(
            modifier = modifier
                .size(iconSize)
                .clip(iosIconShape)
                .iosLiquidGlassIconRim(
                    shape = iosIconShape,
                    isDarkTheme = isDark,
                    strokeWidth = 0.85.dp
                ),
            contentAlignment = Alignment.Center
        ) {
            Image(
                bitmap = resolved.imageBitmap,
                contentDescription = appName,
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.High,
                modifier = Modifier.fillMaxSize()
            )
        }
    } else {
        Box(
            modifier = modifier
                .size(iconSize)
                .clip(iosIconShape)
                .background(if (isDark) Color(0xFF1C1C1E) else Color.White)
                .iosLiquidGlassIconRim(
                    shape = iosIconShape,
                    isDarkTheme = isDark,
                    strokeWidth = 0.85.dp
                ),
            contentAlignment = Alignment.Center
        ) {
            Image(
                bitmap = resolved.imageBitmap,
                contentDescription = appName,
                contentScale = ContentScale.Fit,
                filterQuality = FilterQuality.High,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(4.dp)
            )
        }
    }
}
