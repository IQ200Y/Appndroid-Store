package com.ios27.appstore.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ios27.appstore.R
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.cleanDisplayName
import com.ios27.appstore.data.remote.apple.AppleArcadeTabSource
import com.ios27.appstore.data.remote.apple.ArcadeShelfKind
import com.ios27.appstore.data.repository.AppRepository
import com.ios27.appstore.data.repository.ArcadeFeedRepository
import com.ios27.appstore.data.repository.ArcadeMatchedTrailerRecord
import com.ios27.appstore.data.repository.ArcadeSeeAllDiskSnapshot
import com.ios27.appstore.data.settings.AppVisibilityManager
import com.ios27.appstore.ui.components.CrossfadeAsyncImage
import com.ios27.appstore.ui.components.GetButton
import com.ios27.appstore.ui.components.IosLiquidGlassCircleButton
import androidx.compose.ui.graphics.graphicsLayer
import com.ios27.appstore.ui.components.IosProgressiveStatusBarBlur
import com.ios27.appstore.ui.components.rememberProgressiveBlurRevealState
import com.ios27.appstore.ui.components.IosShimmerBox
import com.ios27.appstore.ui.components.IosShimmerGroup
import com.ios27.appstore.ui.components.SquircleAppIcon
import com.ios27.appstore.ui.components.appContextClickable
import com.ios27.appstore.ui.theme.LocalAppColors
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

object ArcadeSeeAllNavigationState {
    @Volatile
    var activeSeeAllUrl: String = ""
}

private val SEE_ALL_VIDEO_SHAPE = RoundedCornerShape(16.dp)

/**
 * Dedicated `See All Games` vertical `16:9` gameplay video feed matching Apple Arcade's
 * `See All Games` screen. Auto-plays muted ONLY for the single card closest to the vertical
 * center of the viewport for silky 120Hz scrolling.
 */
@Composable
fun ArcadeSeeAllScreen(
    seeAllUrl: String,
    repository: AppRepository,
    onBack: () -> Unit,
    onOpenApp: (AppInfo) -> Unit
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val colors = LocalAppColors.current
    val glassConfig = LocalLiquidGlassConfig.current
    val visibility by AppVisibilityManager.state.collectAsState()
    val listState = rememberLazyListState()
    val screenHaze = rememberHazeState()
    val surfaceBg = if (colors.isDark) Color(0xFF000000) else Color(0xFFFFFFFF)
    val navBackdrop = rememberLayerBackdrop {
        drawRect(surfaceBg)
        drawContent()
    }
    val density = LocalDensity.current
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val statusBlurReveal = rememberProgressiveBlurRevealState(listState)

    val arcadeRepo = remember(context, repository) { ArcadeFeedRepository(context.applicationContext, repository) }
    val storefront = remember { AppleArcadeTabSource.activeStorefront() }
    val langCode = remember { AppleArcadeTabSource.activeLanguageCode() }

    var items by remember(storefront, langCode) { mutableStateOf<List<ArcadeMatchedTrailerRecord>>(emptyList()) }
    var isLoading by remember(storefront, langCode) { mutableStateOf(true) }

    LaunchedEffect(seeAllUrl, storefront, langCode) {
        val cached = withContext(Dispatchers.IO) { arcadeRepo.loadSeeAllSnapshot(storefront, langCode) }
        if (cached != null && cached.items.isNotEmpty()) {
            items = cached.items
            isLoading = false
            if (!arcadeRepo.isSeeAllSnapshotStale(cached)) return@LaunchedEffect
        }

        try {
            val pool = arcadeRepo.fetchPlayArcadeGamesPool(langCode)
            val liveSeeAll = arcadeRepo.fetchLiveSeeAllPage(seeAllUrl, storefront, langCode)
            val allRaw = liveSeeAll.groups.flatMap { it.items }

            // Wave 0: resolve first 10 items immediately
            val wave0 = arcadeRepo.resolveTrailers(allRaw.take(10), pool, langCode)
            if (wave0.isNotEmpty()) {
                items = wave0
                isLoading = false
            }

            // Remaining see-all items + main Arcade page trailer shelves (Finish in a Weekend, Game With Fame)
            val tailRaw = allRaw.drop(10)
            val tailResolved = if (tailRaw.isNotEmpty()) {
                arcadeRepo.resolveTrailers(tailRaw, pool, langCode)
            } else emptyList()

            val mainPage = arcadeRepo.fetchLiveArcadePage(storefront, langCode)
            val extraRaw = mainPage.shelves
                .filter { it.kind == ArcadeShelfKind.TRAILER_CARDS }
                .flatMap { it.trailers }
            val extraResolved = if (extraRaw.isNotEmpty()) {
                arcadeRepo.resolveTrailers(extraRaw, pool, langCode)
            } else emptyList()

            val merged = (wave0 + tailResolved + extraResolved).distinctBy { it.app.packageName }
            if (merged.isNotEmpty()) {
                items = merged
                arcadeRepo.saveSeeAllSnapshot(
                    ArcadeSeeAllDiskSnapshot(
                        storefront = storefront,
                        langCode = langCode,
                        items = merged,
                        fetchedAtMillis = System.currentTimeMillis()
                    )
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            // Preserve cached items silently
        } finally {
            isLoading = false
        }
    }

    val visibleItems = remember(items, visibility) {
        visibility.filterDiscoveryBy(items) { it.app }
    }

    val layout = com.ios27.appstore.ui.theme.LocalAppWindowLayout.current
    val isTablet = layout.isTablet

    // Track ONLY the single item/row closest to the vertical center of the viewport for auto-play
    val activeVideoIndex by remember(listState, isTablet) {
        derivedStateOf {
            val info = listState.layoutInfo
            val vpCenter = (info.viewportStartOffset + info.viewportEndOffset) / 2
            val prefix = if (isTablet) "see-all-row-" else "see-all-card-"
            info.visibleItemsInfo
                .filter { it.key.toString().startsWith(prefix) }
                .minByOrNull { abs((it.offset + it.size / 2) - vpCenter) }
                ?.index ?: -1
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(surfaceBg)
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .then(
                    if (isTablet) {
                        Modifier
                            .align(Alignment.TopCenter)
                            .widthIn(max = layout.maxContentWidth)
                            .fillMaxHeight()
                    } else {
                        Modifier.fillMaxSize()
                    }
                )
                .then(if (glassConfig.cardsAndToolbarsBlurEnabled) Modifier.hazeSource(screenHaze) else Modifier)
                .then(if (glassConfig.needsButtonsLiveBackdrop) Modifier.layerBackdrop(navBackdrop) else Modifier)
                .background(surfaceBg),
            contentPadding = PaddingValues(bottom = navBarBottom + 36.dp)
        ) {
            item(key = "see-all-header") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(top = 60.dp, start = 20.dp, end = 20.dp, bottom = 10.dp)
                ) {
                    Text(
                        text = stringResource(R.string.arcade_see_all_games),
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontSize = 30.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.4).sp
                        ),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            if (isLoading && visibleItems.isEmpty()) {
                item(key = "see-all-skeleton") {
                    IosShimmerGroup {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(20.dp)
                        ) {
                            repeat(3) {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    IosShimmerBox(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(16f / 9f),
                                        shape = SEE_ALL_VIDEO_SHAPE
                                    )
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IosShimmerBox(modifier = Modifier.size(52.dp), shape = RoundedCornerShape(12.dp))
                                        Spacer(Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            IosShimmerBox(modifier = Modifier.fillMaxWidth(0.55f).height(15.dp), shape = RoundedCornerShape(6.dp))
                                            IosShimmerBox(modifier = Modifier.fillMaxWidth(0.35f).height(12.dp), shape = RoundedCornerShape(6.dp))
                                        }
                                        IosShimmerBox(modifier = Modifier.width(66.dp).height(28.dp), shape = CircleShape)
                                    }
                                }
                            }
                        }
                    }
                }
            } else if (isTablet) {
                val rows = visibleItems.chunked(2)
                itemsIndexed(
                    items = rows,
                    key = { rowIdx, pair -> "see-all-row-$rowIdx-${pair.first().app.packageName}" }
                ) { rowIdx, pair ->
                    // Header occupies index 0 in LazyColumn
                    val isRowActive = (rowIdx + 1) == activeVideoIndex
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = layout.horizontalPadding, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        pair.forEachIndexed { colIdx, item ->
                            Box(modifier = Modifier.weight(1f)) {
                                ArcadeSeeAllCardItem(
                                    item = item,
                                    isPlaying = isRowActive && colIdx == 0,
                                    showDivider = false,
                                    onOpenApp = onOpenApp,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                        if (pair.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            } else {
                itemsIndexed(
                    items = visibleItems,
                    key = { _, item -> "see-all-card-${item.app.packageName}" }
                ) { listOffset, item ->
                    // Header occupies index 0 in LazyColumn
                    val isPlaying = (listOffset + 1) == activeVideoIndex
                    ArcadeSeeAllCardItem(
                        item = item,
                        isPlaying = isPlaying,
                        showDivider = listOffset < visibleItems.lastIndex,
                        onOpenApp = onOpenApp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 10.dp)
                    )
                }
            }
        }

        if (statusBlurReveal.isVisible) {
            IosProgressiveStatusBarBlur(
                hazeState = screenHaze,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .graphicsLayer { alpha = statusBlurReveal.alpha },
                extraHeightBelowStatusBar = 48.dp
            )
        }

        IosLiquidGlassCircleButton(
            icon = Icons.AutoMirrored.Rounded.ArrowBack,
            contentDescription = stringResource(R.string.common_back),
            onClick = onBack,
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(top = 12.dp, start = 16.dp),
            backdrop = navBackdrop,
            size = 38.dp,
            iconSize = 20.dp,
            iconTint = MaterialTheme.colorScheme.onSurface,
            hazeState = screenHaze
        )
    }
}

@Composable
private fun ArcadeSeeAllCardItem(
    item: ArcadeMatchedTrailerRecord,
    isPlaying: Boolean,
    showDivider: Boolean,
    onOpenApp: (AppInfo) -> Unit,
    modifier: Modifier = Modifier
) {
    val bg = item.bgColorArgb?.let { Color(it.toInt()) } ?: Color(0xFF1C1C1E)
    var firstFrame by remember(item.videoUrl) { mutableStateOf(false) }
    // Reset firstFrame whenever playback stops so remounted ExoPlayer keeps poster opaque until real first frame renders (zero dark scroll flash!)
    LaunchedEffect(isPlaying, item.videoUrl) {
        if (!isPlaying) firstFrame = false
    }
    val posterAlpha by animateFloatAsState(
        targetValue = if (item.videoUrl.isNotBlank() && firstFrame && isPlaying) 0f else 1f,
        animationSpec = tween(180),
        label = "seeAllPosterAlpha"
    )

    Column(
        modifier = modifier
            .appContextClickable(app = item.app, onClick = { onOpenApp(item.app) })
    ) {
        if (item.releaseLabel.isNotBlank()) {
            Text(
                text = item.releaseLabel,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(bottom = 6.dp)
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(SEE_ALL_VIDEO_SHAPE)
                .clipToBounds()
                .background(bg)
        ) {
            if (item.previewArtworkUrl.isNotBlank() && posterAlpha > 0f) {
                CrossfadeAsyncImage(
                    url = item.previewArtworkUrl,
                    contentDescription = cleanDisplayName(item.app.name),
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(posterAlpha),
                    contentScale = ContentScale.Crop,
                    showShimmer = false,
                    filterQuality = FilterQuality.Medium
                )
            }
            if (item.videoUrl.isNotBlank() && isPlaying) {
                ArcadeAutoPlayVideoOverlay(
                    videoUrl = item.videoUrl,
                    isActive = true,
                    resizeMode = ArcadeVideoResizeMode.ZOOM,
                    onFirstFrameRendered = { firstFrame = true },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SquircleAppIcon(
                url = item.app.iconUrl,
                name = cleanDisplayName(item.app.name),
                size = 52.dp
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = cleanDisplayName(item.app.name),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.sp,
                        textDirection = TextDirection.ContentOrLtr
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = item.app.summary,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 12.5.sp,
                        letterSpacing = 0.sp,
                        textDirection = TextDirection.Content
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(10.dp))
            key(item.app.packageName, item.app.isFree, item.app.formattedPrice) {
                GetButton(app = item.app, compact = true)
            }
        }

        if (showDivider) {
            Spacer(Modifier.height(14.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            )
        }
    }
}
