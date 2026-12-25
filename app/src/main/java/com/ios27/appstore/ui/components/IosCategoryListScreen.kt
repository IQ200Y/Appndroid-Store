package com.ios27.appstore.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.ios27.appstore.R
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.cleanDisplayName
import com.ios27.appstore.data.model.formatAppCategoryLabel
import com.ios27.appstore.data.model.formatAppRowSubtitle
import com.ios27.appstore.data.model.formatGameGenreLabel
import com.ios27.appstore.data.model.upgradePlayImageUrl
import com.ios27.appstore.data.network.NetworkMonitor
import com.ios27.appstore.data.settings.AppVisibilityManager
import com.ios27.appstore.data.settings.CategoryLocalizer
import com.ios27.appstore.data.settings.GlassSurfaceStyle
import com.ios27.appstore.data.settings.StoreCopyLocalizer
import com.ios27.appstore.ui.theme.AppTypography
import com.ios27.appstore.ui.theme.LocalAppColors
import com.ios27.appstore.ui.theme.LocalAppWindowLayout
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import com.ios27.appstore.ui.theme.TabletCenteredContainer
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

private val ROW_SQUIRCLE_SHAPE = RoundedCornerShape(14.dp)

/**
 * Unified full-bleed iOS 27 Liquid Glass category / chart / "See All" list screen
 * shared across Search drill-downs, Apps shelves/categories, Arcade collections/charts,
 * Today shelves, and Developer portfolios.
 */
@Composable
fun IosCategoryListScreen(
    title: String,
    apps: List<AppInfo>,
    isLoading: Boolean,
    isRanked: Boolean = false,
    hasMore: Boolean = false,
    isLoadingMore: Boolean = false,
    loadMoreError: Boolean = false,
    emptyMessage: String = stringResource(R.string.search_no_apps_category),
    isTabActive: Boolean = true,
    showBackChrome: Boolean? = null,
    onLoadMore: () -> Unit = {},
    onRetry: () -> Unit = {},
    onRetryLoadMore: () -> Unit = onLoadMore,
    onBack: () -> Unit,
    onOpenApp: (AppInfo) -> Unit,
    modifier: Modifier = Modifier
) {
    val layout = LocalAppWindowLayout.current
    val isOnline by NetworkMonitor.isOnline.collectAsState()
    val visibility by AppVisibilityManager.state.collectAsState()
    val visibleApps = remember(apps, visibility) { visibility.filterDiscovery(apps) }
    val glassConfig = LocalLiquidGlassConfig.current
    val colors = LocalAppColors.current
    val canvasBackground = if (colors.isDark) Color(0xFF000000) else Color(0xFFFFFFFF)
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val listBackdrop = rememberLayerBackdrop()
    val showLocalBackChrome = showBackChrome ?: !layout.isTablet
    val captureListBackdrop = showLocalBackChrome && isTabActive && isOnline && glassConfig.needsButtonsLiveBackdrop
    val listHaze = rememberHazeState()
    val view = LocalView.current
    val topPadding = statusBarTop + if (!showLocalBackChrome) {
        if (layout.useTopFloatingNavBar) {
            layout.activeTopNavBarClearance
        } else {
            layout.pushedScreenTopClearance
        }
    } else {
        76.dp
    }
    val bottomPadding = if (!showLocalBackChrome) {
        navBarBottom + layout.activeBottomNavBarClearance
    } else if (!layout.isTablet && !layout.useTopFloatingNavBar) {
        136.dp
    } else {
        navBarBottom + layout.activeBottomNavBarClearance
    }

    LaunchedEffect(isTabActive, colors.isDark) {
        if (!isTabActive) return@LaunchedEffect
        val window = view.context.findActivity()?.window ?: return@LaunchedEffect
        WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !colors.isDark
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(canvasBackground)
    ) {
        val listState = rememberLazyListState()
        val statusBlurReveal = rememberProgressiveBlurRevealState(listState)
        val shouldTriggerLoadMore by remember(listState, visibleApps.size, layout.isTablet, hasMore, isLoading, isLoadingMore, loadMoreError) {
            androidx.compose.runtime.derivedStateOf {
                if (!hasMore || isLoading || isLoadingMore || loadMoreError) return@derivedStateOf false
                val totalRows = if (layout.isTablet) (visibleApps.size + 1) / 2 else visibleApps.size
                if (totalRows <= 0) return@derivedStateOf false
                val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                val nearEnd = lastVisible >= (totalRows - 6).coerceAtLeast(0)
                val shortInitialList = visibleApps.size < 12
                nearEnd || shortInitialList
            }
        }
        LaunchedEffect(shouldTriggerLoadMore, isTabActive, visibleApps.size) {
            if (isTabActive && shouldTriggerLoadMore) {
                onLoadMore()
            }
        }
        if (!isOnline) {
            OfflineStateView(
                onRetry = onRetry,
                topClearance = topPadding,
                bottomClearance = bottomPadding
            )
        } else {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (isTabActive && glassConfig.cardsAndToolbarsBlurEnabled) {
                        Modifier.hazeSource(listHaze)
                    } else {
                        Modifier
                    }
                )
                .then(
                    if (captureListBackdrop) {
                        Modifier.layerBackdrop(listBackdrop)
                    } else {
                        Modifier
                    }
                )
                .background(canvasBackground),
            contentPadding = PaddingValues(
                top = topPadding,
                bottom = bottomPadding
            )
        ) {
            if (!showLocalBackChrome && title.isNotBlank()) {
                item(key = "tablet-category-title", contentType = "tablet-category-title") {
                    TabletCenteredContainer {
                        Text(
                            text = title,
                            style = AppTypography.largeTitle.copy(
                                fontSize = 28.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = layout.horizontalPadding, vertical = 10.dp)
                        )
                    }
                }
            }

            when {
                isLoading && visibleApps.isEmpty() -> {
                    item(key = "category-skeleton", contentType = "category-skeleton") {
                        TabletCenteredContainer {
                            IosCategorySkeletonRows(count = 8)
                        }
                    }
                }

                visibleApps.isEmpty() -> {
                    item(key = "category-empty", contentType = "category-empty") {
                        TabletCenteredContainer {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 32.dp, vertical = 96.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = emptyMessage,
                                    style = AppTypography.subheadline,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }

                layout.isTablet -> {
                    val rows = visibleApps.chunked(2)
                    itemsIndexed(
                        items = rows,
                        key = { rowIdx, pair -> "tablet-cat-$rowIdx-${pair.firstOrNull()?.packageName}" },
                        contentType = { _, _ -> "tablet-category-row" }
                    ) { rowIndex, pair ->
                        TabletCenteredContainer {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = layout.horizontalPadding),
                                horizontalArrangement = Arrangement.spacedBy(24.dp)
                            ) {
                                pair.forEachIndexed { colIndex, app ->
                                    Box(modifier = Modifier.weight(1f)) {
                                        IosCategoryAppRow(
                                            app = app,
                                            rank = if (isRanked) rowIndex * 2 + colIndex + 1 else null,
                                            showDivider = rowIndex < rows.lastIndex,
                                            horizontalPadding = 0.dp,
                                            onClick = { onOpenApp(app) }
                                        )
                                    }
                                }
                                if (pair.size == 1) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                    item(key = "category-footer-tablet", contentType = "category-footer") {
                        TabletCenteredContainer {
                            IosCategoryListFooter(
                                isLoading = isLoading,
                                isLoadingMore = isLoadingMore,
                                loadMoreError = loadMoreError,
                                hasMore = hasMore,
                                hasItems = visibleApps.isNotEmpty(),
                                onRetryLoadMore = onRetryLoadMore
                            )
                        }
                    }
                }

                else -> {
                    itemsIndexed(
                        items = visibleApps,
                        key = { _, app -> app.packageName },
                        contentType = { _, _ -> "category-app-row" }
                    ) { index, app ->
                        IosCategoryAppRow(
                            app = app,
                            rank = if (isRanked) index + 1 else null,
                            showDivider = index < visibleApps.lastIndex,
                            horizontalPadding = 20.dp,
                            onClick = { onOpenApp(app) }
                        )
                    }
                    item(key = "category-footer-phone", contentType = "category-footer") {
                        IosCategoryListFooter(
                            isLoading = isLoading,
                            isLoadingMore = isLoadingMore,
                            loadMoreError = loadMoreError,
                            hasMore = hasMore,
                            hasItems = visibleApps.isNotEmpty(),
                            onRetryLoadMore = onRetryLoadMore
                        )
                    }
                }
            }
        }
        }

        if (isTabActive && isOnline && statusBlurReveal.isVisible) {
            IosProgressiveStatusBarBlur(
                hazeState = listHaze,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .graphicsLayer { alpha = statusBlurReveal.alpha },
                extraHeightBelowStatusBar = if (!showLocalBackChrome && layout.useTopFloatingNavBar) {
                    layout.activeTopNavBarClearance + 10.dp
                } else {
                    80.dp
                }
            )
            if (showLocalBackChrome) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(statusBarTop + 80.dp)
                        .graphicsLayer { alpha = statusBlurReveal.alpha }
                        .background(
                            Brush.verticalGradient(
                                0.0f to canvasBackground.copy(alpha = 0.84f),
                                0.55f to canvasBackground.copy(alpha = 0.44f),
                                1.0f to Color.Transparent
                            )
                        )
                )
            }
        }

        if (showLocalBackChrome) {
            LiquidGlassMetaballGroup(
                backdrop = listBackdrop,
                isGlassActive = isTabActive && isOnline,
                spacing = 10.dp,
                blurRadius = 14.dp,
                refractionHeight = 10.dp,
                refractionAmount = 18.dp,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .widthIn(max = if (layout.isTablet) 680.dp else Dp.Unspecified)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(top = 8.dp, start = 16.dp, end = 16.dp)
            ) {
                val titleSurfaceColor = if (colors.isDark) {
                    Color(0xFF242428).copy(alpha = 0.62f)
                } else {
                    Color(0xFFF4F5F8).copy(alpha = 0.78f)
                }
                CircleMember(
                    key = "category_back",
                    size = 44.dp,
                    contentDescription = stringResource(R.string.common_back),
                    onClick = onBack,
                    blurRadius = 14.dp,
                    refractionHeight = 10.dp,
                    refractionAmount = 18.dp,
                    elevation = 10.dp
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(26.dp)
                    )
                }
                RoundedPillMember(
                    key = "category_title_pill",
                    height = 44.dp,
                    draggable = true,
                    surfaceColor = titleSurfaceColor,
                    blurRadius = 14.dp,
                    refractionHeight = 10.dp,
                    refractionAmount = 16.dp,
                    elevation = 10.dp,
                    modifier = Modifier.weight(1f, fill = false)
                ) {
                    Box(
                        modifier = Modifier
                            .height(44.dp)
                            .padding(horizontal = 18.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = title,
                            style = AppTypography.title3.copy(
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.sp
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

/** Clean iOS shimmer skeleton rows used during initial category load and bottom pagination. */
@Composable
fun IosCategorySkeletonRows(
    count: Int = 8,
    modifier: Modifier = Modifier
) {
    val layout = LocalAppWindowLayout.current
    val hPad = if (layout.isTablet) layout.horizontalPadding else 20.dp
    IosShimmerGroup {
        Column(modifier = modifier.fillMaxWidth()) {
            repeat(count) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = hPad, vertical = 8.dp),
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
                                .fillMaxWidth(0.62f)
                                .height(16.dp),
                            shape = RoundedCornerShape(6.dp)
                        )
                        Spacer(Modifier.height(6.dp))
                        IosShimmerBox(
                            modifier = Modifier
                                .fillMaxWidth(0.40f)
                                .height(12.dp),
                            shape = RoundedCornerShape(5.dp)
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
            }
        }
    }
}

/** Compact iOS App Store list row with optional tabular rank, 60.dp squircle icon, and GET pill. */
@Composable
fun IosCategoryAppRow(
    app: AppInfo,
    rank: Int? = null,
    showDivider: Boolean = true,
    horizontalPadding: Dp = 20.dp,
    iconSize: Dp = if (LocalAppWindowLayout.current.isTablet) 56.dp else 60.dp,
    onClick: () -> Unit
) {
    val isDark = LocalAppColors.current.isDark
    val dividerColor = if (isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.08f)
    val borderColor = if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f)
    val highResUrl = remember(app.iconUrl) { app.iconUrl?.let { upgradePlayImageUrl(it, 256) } }
    val displayTitle = remember(app.name) { cleanDisplayName(app.name) }
    val rawSubtitle = remember(app.packageName, app.summary, app.category) {
        val base = formatAppRowSubtitle(app)
        if (app.category.startsWith("GAME", ignoreCase = true) &&
            base == formatAppCategoryLabel(app.category)
        ) {
            formatGameGenreLabel(app.category)
        } else {
            base
        }
    }
    val fallbackCategory = remember(app.category) {
        val baseCat = formatAppCategoryLabel(app.category)
        if (app.category.startsWith("GAME", ignoreCase = true)) {
            formatGameGenreLabel(app.category)
        } else {
            baseCat
        }
    }
    val subtitle = StoreCopyLocalizer.localizedRowSubtitle(
        raw = rawSubtitle,
        fallbackCategory = fallbackCategory
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pressScale(0.97f)
            .appContextClickable(app = app, onClick = onClick)
            .padding(horizontal = horizontalPadding, vertical = 8.dp)
            .drawBehind {
                if (showDivider) {
                    val startX = if (rank != null) (iconSize + 42.dp).toPx() else (iconSize + 12.dp).toPx()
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
                .clip(ROW_SQUIRCLE_SHAPE)
                .then(
                    if (!highResUrl.isNullOrBlank()) {
                        Modifier.iosLiquidGlassIconRim(
                            shape = ROW_SQUIRCLE_SHAPE,
                            isDarkTheme = isDark,
                            strokeWidth = 0.85.dp
                        )
                    } else {
                        Modifier
                    }
                )
        ) {
            CrossfadeAsyncImage(
                url = highResUrl,
                contentDescription = displayTitle,
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.High,
                showShimmer = true,
                targetWidth = iconSize,
                targetHeight = iconSize,
                modifier = Modifier.fillMaxSize()
            )
        }

        Spacer(Modifier.width(12.dp))

        if (rank != null) {
            Text(
                text = rank.toString(),
                style = AppTypography.headline.copy(
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum"
                ),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.widthIn(min = 26.dp),
                maxLines = 1
            )
            Spacer(Modifier.width(4.dp))
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = displayTitle,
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

/** Shared Kyant0 Backdrop refractive Liquid Glass pill/circle frame with specular rim. */
@Composable
fun LiquidGlassPillFrame(
    backdrop: Backdrop,
    isTabActive: Boolean,
    surfaceColor: Color,
    refractionAmountDp: Dp,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val glassConfig = LocalLiquidGlassConfig.current
    val buttonsStyle = glassConfig.buttonsAndPillsStyle
    val isDark = LocalAppColors.current.isDark
    val density = LocalDensity.current
    val synced = resolveRoleSurfaceTuning(
        glassConfig = glassConfig,
        sectionStyle = buttonsStyle,
        role = GlassSurfaceRole.BUTTON_OR_PILL,
        isDark = isDark
    )
    val solidBase = if (isDark) Color(0xFF2C2C2E) else Color.White
    val solidSurfaceColor = surfaceColor.compositeOver(solidBase)
    val solidBorderColor = if (isDark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.10f)
    val rimBrush = remember(isDark) {
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = if (isDark) 0.34f else 0.85f),
                Color.White.copy(alpha = if (isDark) 0.08f else 0.24f)
            )
        )
    }

    Box(
        modifier = modifier
            .shadow(
                elevation = 10.dp,
                shape = CircleShape,
                clip = false,
                ambientColor = Color.Black.copy(alpha = if (isDark) 0.36f else 0.14f),
                spotColor = Color.Black.copy(alpha = if (isDark) 0.36f else 0.14f)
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
                                if (synced == null || synced.vibrancy) {
                                    vibrancy()
                                }
                                val blurPx = if (synced != null) synced.blurRadiusDp.dp.toPx() else 14.dp.toPx()
                                if (blurPx > 0.5f) {
                                    blur(blurPx)
                                }
                            },
                            onDrawSurface = { drawRect(synced?.surfaceColor ?: surfaceColor) }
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
                                if (synced == null || synced.vibrancy) {
                                    vibrancy()
                                }
                                val blurPx = if (synced != null) synced.blurRadiusDp.dp.toPx() else 14.dp.toPx()
                                if (blurPx > 0.5f) {
                                    blur(blurPx)
                                }
                                if (synced != null) {
                                    val (lensH, lensA) = synced.clampLensForSize(
                                        minDimensionPx = size.minDimension,
                                        density = density.density
                                    )
                                    if (lensH >= 0.75f && lensA >= 0.75f) {
                                        lens(
                                            refractionHeight = lensH,
                                            refractionAmount = lensA,
                                            depthEffect = synced.depthEffect,
                                            chromaticAberration = synced.chromaticAberration
                                        )
                                    }
                                } else {
                                    lens(
                                        refractionHeight = 10.dp.toPx(),
                                        refractionAmount = refractionAmountDp.toPx(),
                                        depthEffect = true,
                                        chromaticAberration = true
                                    )
                                }
                            },
                            onDrawSurface = { drawRect(synced?.surfaceColor ?: surfaceColor) }
                        )
                )
            }

            else -> {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(surfaceColor)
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
                    .border(width = 0.75.dp, brush = rimBrush, shape = CircleShape)
            )
        }
        content()
    }
}

/** Floating 44.dp circular Liquid Glass icon button (Back, Close, etc.). */
@Composable
fun LiquidGlassCircleButton(
    icon: ImageVector,
    contentDescription: String,
    backdrop: Backdrop,
    isTabActive: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    IosLiquidGlassCircleButton(
        icon = icon,
        contentDescription = contentDescription,
        onClick = onClick,
        modifier = modifier,
        backdrop = backdrop,
        isActive = isTabActive,
        size = 44.dp,
        iconSize = 20.dp,
        surfaceColor = null,
        refractionAmountDp = 26.dp,
        elevation = 8.dp
    )
}

/** Floating 44.dp Liquid Glass title capsule paired with [LiquidGlassCircleButton]. */
@Composable
fun LiquidGlassTitlePill(
    title: String,
    backdrop: Backdrop,
    isTabActive: Boolean,
    modifier: Modifier = Modifier
) {
    val isDark = LocalAppColors.current.isDark
    val surfaceColor = if (isDark) {
        Color(0xFF1C1C1E).copy(alpha = 0.54f)
    } else {
        Color.White.copy(alpha = 0.66f)
    }

    LiquidGlassPillFrame(
        backdrop = backdrop,
        isTabActive = isTabActive,
        surfaceColor = surfaceColor,
        refractionAmountDp = 16.dp,
        modifier = modifier.height(44.dp)
    ) {
        Box(
            modifier = Modifier
                .height(44.dp)
                .padding(horizontal = 18.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = title,
                style = AppTypography.title3.copy(
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun IosCategoryListFooter(
    isLoading: Boolean,
    isLoadingMore: Boolean,
    loadMoreError: Boolean,
    hasMore: Boolean,
    hasItems: Boolean,
    onRetryLoadMore: () -> Unit
) {
    when {
        isLoadingMore -> {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 18.dp, bottom = 28.dp),
                contentAlignment = Alignment.Center
            ) {
                androidx.compose.material3.CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                )
            }
        }
        loadMoreError && hasItems -> {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 14.dp, bottom = 28.dp, start = 24.dp, end = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.offline_error_subtitle),
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                    textAlign = TextAlign.Center
                )
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(LocalAppColors.current.blue.copy(alpha = 0.14f))
                        .clickable(onClick = onRetryLoadMore)
                        .padding(horizontal = 16.dp, vertical = 7.dp)
                ) {
                    Text(
                        text = stringResource(R.string.common_retry),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = LocalAppColors.current.blue
                    )
                }
            }
        }
        !isLoading && !hasMore && hasItems -> {
            Text(
                text = stringResource(R.string.shelf_no_more_to_show),
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.62f),
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 18.dp, bottom = 28.dp, start = 24.dp, end = 24.dp)
            )
        }
    }
}
