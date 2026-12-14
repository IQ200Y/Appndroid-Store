package com.ios27.appstore.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import coil.request.ImageRequest
import coil.size.Precision
import com.ios27.appstore.R
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.cleanDisplayName
import com.ios27.appstore.data.remote.apple.AppleGamesTabSource
import com.ios27.appstore.data.remote.apple.GamesCopySanitizer
import com.ios27.appstore.data.remote.apple.GamesEditorialDetailBlock
import com.ios27.appstore.data.remote.apple.GamesEditorialDetailData
import com.ios27.appstore.data.remote.apple.GamesTabCrossMatchResolver
import com.ios27.appstore.data.repository.AppRepository
import com.ios27.appstore.data.repository.PlayAppRepository
import com.ios27.appstore.data.repository.TranslationRepository
import com.ios27.appstore.data.settings.AppVisibilityManager
import com.ios27.appstore.data.settings.SettingsRepository
import com.ios27.appstore.ui.components.CrossfadeAsyncImage
import com.ios27.appstore.ui.components.GetButton
import com.ios27.appstore.ui.components.IosLiquidGlassCircleButton
import com.ios27.appstore.ui.components.IosProgressiveStatusBarBlur
import com.ios27.appstore.ui.components.SquircleAppIcon
import com.ios27.appstore.ui.components.appContextClickable
import com.ios27.appstore.ui.components.morphMenuAnchor
import com.ios27.appstore.ui.components.rememberIosMorphMenuAnchor
import com.ios27.appstore.ui.theme.LocalAppColors
import com.ios27.appstore.ui.theme.LocalAppWindowLayout
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

data class GamesEditorialDetailSeed(
    val id: String,
    val eyebrow: String,
    val title: String,
    val subtitle: String,
    val artworkUrl: String,
    val videoUrl: String = "",
    val bgColorArgb: Long?,
    val pageUrl: String
)

object GamesEditorialNavigationState {
    @Volatile
    var activeEditorial: GamesEditorialDetailSeed? = null
}

private val ORNAMENT_CIRCLE_BLUE = Color(0xFF2D6CE6)
private val IOS_BLUE = Color(0xFF0A84FF)

/**
 * Returns true when text contains predominantly Latin characters (so English paragraphs
 * inside an Arabic RTL UI use strict LTR direction & never flip trailing periods).
 */
private fun isPredominantlyLatin(text: String): Boolean {
    var latin = 0
    var rtl = 0
    for (ch in text) {
        when {
            ch in 'A'..'Z' || ch in 'a'..'z' -> latin++
            ch in '\u0600'..'\u06FF' || ch in '\u0750'..'\u077F' || ch in '\u0590'..'\u05FF' -> rtl++
        }
    }
    return latin > rtl && latin >= 4
}

/**
 * Dedicated standalone editorial detail screen for Apple `Games` multi-shelf editorial pages
 * (`2026 Awards`, `Arknights: Endfield`, `Play an Indie Gem`, `Discover Amazing Indies`,
 * `Explore Amazing Franchises`).
 */
@Composable
fun GamesEditorialDetailScreen(
    seed: GamesEditorialDetailSeed,
    repository: AppRepository,
    onBack: () -> Unit,
    onOpenApp: (AppInfo) -> Unit,
    onOpenNestedEditorial: (GamesEditorialDetailSeed) -> Unit
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = LocalAppColors.current
    val glassConfig = LocalLiquidGlassConfig.current
    val visibility by AppVisibilityManager.state.collectAsState()
    val listState = rememberLazyListState()
    val screenHaze = rememberHazeState()
    val surfaceBg = if (colors.isDark) Color(0xFF000000) else Color(0xFFFFFFFF)
    val closeBackdrop = rememberLayerBackdrop {
        drawRect(surfaceBg)
        drawContent()
    }
    val density = LocalDensity.current
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val blurThresholdPx = with(density) { 12.dp.toPx() }
    val showStatusBlur by remember(listState, blurThresholdPx) {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > blurThresholdPx
        }
    }
    val isHeroVisible by remember(listState) {
        derivedStateOf { listState.firstVisibleItemIndex == 0 }
    }

    val appleSource = remember { AppleGamesTabSource() }
    val crossMatcher = remember(context) { GamesTabCrossMatchResolver(context.applicationContext) }
    val activeLang = remember { AppleGamesTabSource.activeLanguageCode() }

    var detailData by remember(seed.id, seed.pageUrl) { mutableStateOf<GamesEditorialDetailData?>(null) }
    var isLoadingPage by remember(seed.id, seed.pageUrl) { mutableStateOf(seed.pageUrl.isNotBlank()) }
    var resolvedHeroApp by remember(seed.id, seed.pageUrl) { mutableStateOf<AppInfo?>(null) }
    val resolvedGamesByBlock = remember(seed.id, seed.pageUrl) { mutableStateMapOf<String, List<AppInfo>>() }
    val resolvingBlocks = remember(seed.id, seed.pageUrl) { mutableStateMapOf<String, Boolean>() }

    // Sleek Today-style Liquid Glass translation picker state (persisted via SettingsRepository)
    val favoriteTranslateLangCodes by remember {
        SettingsRepository.settings.map { it.favoriteTranslateLangCodes }.distinctUntilChanged()
    }.collectAsState(initial = SettingsRepository.settings.value.favoriteTranslateLangCodes)
    var targetLangCode by remember(seed.id, activeLang) {
        mutableStateOf(TranslationRepository.findLanguage(activeLang.ifBlank { "en" }).code)
    }
    var isTranslating by remember(seed.id, seed.pageUrl) { mutableStateOf(false) }
    var showTranslated by remember(seed.id, seed.pageUrl) { mutableStateOf(false) }
    var translateError by remember(seed.id, seed.pageUrl) { mutableStateOf(false) }
    val translatedById = remember(seed.id, seed.pageUrl) { mutableStateMapOf<String, String>() }

    LaunchedEffect(seed.id, seed.pageUrl) {
        if (seed.pageUrl.isBlank()) {
            isLoadingPage = false
            return@LaunchedEffect
        }
        isLoadingPage = true
        val fetched = try {
            withTimeoutOrNull(12_000L) {
                appleSource.fetchGamesEditorialDetail(
                    pageUrl = seed.pageUrl,
                    storefront = AppleGamesTabSource.activeStorefront(),
                    langCode = activeLang
                )
            } ?: GamesEditorialDetailData()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            GamesEditorialDetailData()
        }
        detailData = fetched
        isLoadingPage = false

        val playRepo = repository as? PlayAppRepository
        val lookupGate = Semaphore(6)

        // Resolve optional hero lockup (e.g. Arknights: Endfield top game row)
        fetched.heroLockup?.let { hLockup ->
            launch(Dispatchers.IO) {
                val app = runCatching {
                    withTimeoutOrNull(4_500L) {
                        crossMatcher.resolveSingle(
                            lockup = hLockup,
                            existingPool = emptyList(),
                            searchPlay = { q -> playRepo?.searchPlayGamesForCrossMatch(q).orEmpty() },
                            lookupPackage = { pkg ->
                                playRepo?.getPlayGameForCrossMatch(pkg)
                                    ?: playRepo?.getPlayAnyForCrossMatch(pkg)
                            },
                            allowNonGame = false
                        )
                    }
                }.getOrNull()
                if (app != null) {
                    val safeIcon = app.iconUrl?.takeIf { it.isNotBlank() } ?: hLockup.iconUrl
                    val cleanSub = GamesCopySanitizer.resolveDisplaySubtitle(
                        appleSubtitle = hLockup.subtitle,
                        playSubtitle = app.summary,
                        playCategory = app.category,
                        appLang = activeLang
                    )
                    withContext(Dispatchers.Main) {
                        resolvedHeroApp = app.copy(iconUrl = safeIcon, summary = cleanSub)
                    }
                }
            }
        }

        val lockupGroups = fetched.blocks.filterIsInstance<GamesEditorialDetailBlock.GameLockupGroup>()
        if (lockupGroups.isEmpty()) return@LaunchedEffect

        for (group in lockupGroups) {
            resolvingBlocks[group.id] = true
        }

        coroutineScope {
            lockupGroups.map { group ->
                async(Dispatchers.IO) {
                    val matched = try {
                        withTimeoutOrNull(12_000L) {
                            coroutineScope {
                                group.lockups.take(12).map { lockup ->
                                    async {
                                        lookupGate.withPermit {
                                            withTimeoutOrNull(4_500L) {
                                                val app = crossMatcher.resolveSingle(
                                                    lockup = lockup,
                                                    existingPool = emptyList(),
                                                    searchPlay = { q -> playRepo?.searchPlayGamesForCrossMatch(q).orEmpty() },
                                                    lookupPackage = { pkg ->
                                                        playRepo?.getPlayGameForCrossMatch(pkg)
                                                            ?: playRepo?.getPlayAnyForCrossMatch(pkg)
                                                    },
                                                    allowNonGame = false
                                                ) ?: return@withTimeoutOrNull null
                                                val safeIcon = app.iconUrl?.takeIf { it.isNotBlank() } ?: lockup.iconUrl
                                                val cleanSub = GamesCopySanitizer.resolveDisplaySubtitle(
                                                    appleSubtitle = lockup.subtitle,
                                                    playSubtitle = app.summary,
                                                    playCategory = app.category,
                                                    appLang = activeLang
                                                )
                                                app.copy(iconUrl = safeIcon, summary = cleanSub)
                                            }
                                        }
                                    }
                                }.awaitAll().filterNotNull().distinctBy { it.packageName }
                            }
                        }.orEmpty()
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        emptyList()
                    } finally {
                        withContext(Dispatchers.Main) {
                            resolvingBlocks[group.id] = false
                        }
                    }
                    withContext(Dispatchers.Main) {
                        resolvedGamesByBlock[group.id] = matched
                    }
                }
            }.awaitAll()
        }
    }

    val heroEyebrow = detailData?.eyebrow?.ifBlank { seed.eyebrow } ?: seed.eyebrow
    val heroTitle = detailData?.title?.ifBlank { seed.title } ?: seed.title
    val heroSubtitle = detailData?.subtitle?.ifBlank { seed.subtitle } ?: seed.subtitle
    val detailHeroArtwork = detailData?.artworkUrl?.takeIf { it.isNotBlank() && it != seed.artworkUrl }.orEmpty()
    val heroVideoUrl = detailData?.videoUrl?.ifBlank { seed.videoUrl } ?: seed.videoUrl
    val heroBgColor = remember(detailData?.bgColorArgb, seed.bgColorArgb) {
        (detailData?.bgColorArgb ?: seed.bgColorArgb)?.let { Color(it.toInt()) } ?: Color(0xFF141B29)
    }
    val heroTintColor = remember(heroBgColor) {
        Color(ColorUtils.blendARGB(heroBgColor.toArgb(), android.graphics.Color.BLACK, 0.22f))
    }
    val tintedShimmerBase = remember(heroTintColor, surfaceBg, colors.isDark) {
        Color(
            ColorUtils.blendARGB(
                surfaceBg.toArgb(),
                heroTintColor.toArgb(),
                if (colors.isDark) 0.28f else 0.18f
            )
        )
    }

    // Rock-solid empty sub-section pruning: whenever a GameLockupGroup finishes resolving with
    // 0 visible Android apps, prune the group AND all immediately preceding Heading/Paragraph
    // blocks back to the previous section boundary (eliminating dead empty headings in Play an Indie Gem).
    val rawBlocks = detailData?.blocks.orEmpty()
    val visibleBlocks = remember(rawBlocks, resolvedGamesByBlock.toMap(), resolvingBlocks.toMap(), visibility) {
        val dropIndices = HashSet<Int>()
        for (i in rawBlocks.indices) {
            val b = rawBlocks[i]
            if (b is GamesEditorialDetailBlock.GameLockupGroup) {
                val isDone = resolvingBlocks[b.id] == false
                val matchedVisible = visibility.filterDiscovery(resolvedGamesByBlock[b.id].orEmpty())
                if (isDone && matchedVisible.isEmpty()) {
                    dropIndices += i
                    // Walk backwards to prune this empty group's heading + intro paragraph(s) up to the prior section boundary
                    var back = i - 1
                    while (back >= 0) {
                        val prev = rawBlocks[back]
                        if (prev is GamesEditorialDetailBlock.Heading || prev is GamesEditorialDetailBlock.Paragraph) {
                            dropIndices += back
                            back--
                        } else {
                            break
                        }
                    }
                }
            }
        }
        val filtered = ArrayList<GamesEditorialDetailBlock>(rawBlocks.size)
        for (i in rawBlocks.indices) {
            if (i in dropIndices) continue
            val b = rawBlocks[i]
            val isSep = b is GamesEditorialDetailBlock.Divider || b is GamesEditorialDetailBlock.Ornament
            val prevIsSep = filtered.lastOrNull()
                ?.let { it is GamesEditorialDetailBlock.Divider || it is GamesEditorialDetailBlock.Ornament } == true
            if (isSep && (filtered.isEmpty() || prevIsSep)) continue
            filtered += b
        }
        filtered
    }

    val heroIconStripApps = remember(resolvedGamesByBlock.toMap(), visibility) {
        resolvedGamesByBlock.values
            .flatten()
            .let { visibility.filterDiscovery(it) }
            .distinctBy { it.packageName }
            .take(5)
    }

    val visibleHeroApp = remember(resolvedHeroApp, visibility) {
        resolvedHeroApp?.let { app -> visibility.filterDiscovery(listOf(app)).firstOrNull() }
    }

    val hasTranslatableText = remember(visibleBlocks) {
        visibleBlocks.any {
            it is GamesEditorialDetailBlock.Heading ||
                it is GamesEditorialDetailBlock.Paragraph ||
                it is GamesEditorialDetailBlock.Quote
        }
    }

    fun runTranslation(lang: String) {
        targetLangCode = lang
        scope.launch {
            isTranslating = true
            translateError = false
            try {
                val toTranslate = ArrayList<Pair<String, String>>()
                if (heroTitle.isNotBlank()) toTranslate += "__hero_title__" to heroTitle
                if (heroSubtitle.isNotBlank()) toTranslate += "__hero_subtitle__" to heroSubtitle
                for (b in visibleBlocks) {
                    when (b) {
                        is GamesEditorialDetailBlock.Heading -> toTranslate += b.id to b.text
                        is GamesEditorialDetailBlock.Paragraph -> toTranslate += b.id to b.text
                        is GamesEditorialDetailBlock.Quote -> toTranslate += b.id to b.text
                        else -> Unit
                    }
                }
                val results = withContext(Dispatchers.IO) {
                    toTranslate.map { (id, txt) ->
                        val res = TranslationRepository.translateText(txt, lang).getOrNull()
                        id to (res?.takeIf { it.isNotBlank() } ?: txt)
                    }
                }
                translatedById.clear()
                results.forEach { (k, v) -> translatedById[k] = v }
                showTranslated = true
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                translateError = true
            } finally {
                isTranslating = false
            }
        }
    }

    val layout = LocalAppWindowLayout.current
    val isTablet = layout.isTablet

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
                            .widthIn(max = layout.detailMaxContentWidth)
                            .fillMaxHeight()
                    } else {
                        Modifier.fillMaxSize()
                    }
                )
                .then(
                    if (glassConfig.cardsAndToolbarsBlurEnabled) Modifier.hazeSource(screenHaze) else Modifier
                )
                .then(
                    if (glassConfig.needsButtonsLiveBackdrop) Modifier.layerBackdrop(closeBackdrop) else Modifier
                )
                .background(surfaceBg),
            contentPadding = PaddingValues(bottom = navBarBottom + 44.dp)
        ) {
            // 1. Hero Header — Full-Width Matched-Aspect Video with Smooth Top/Bottom DstIn Feather (ZERO side margins, ZERO color seam!)
            item(key = "ed-hero") {
                var heroVideoFirstFrame by remember(heroVideoUrl) { mutableStateOf(false) }
                var heroVideoRatio by remember(heroVideoUrl) { mutableFloatStateOf(16f / 9f) }
                val heroPosterAlpha by animateFloatAsState(
                    targetValue = if (heroVideoUrl.isNotBlank() && heroVideoFirstFrame) 0f else 1f,
                    animationSpec = tween(180),
                    label = "detailHeroPosterAlpha"
                )
                val isWideStageVideo = heroVideoUrl.isNotBlank() && heroVideoRatio >= 1.4f
                val videoFeatherBrush = remember(isWideStageVideo, isTablet) {
                    if (isTablet) {
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.00f to Color.Black,
                                0.84f to Color.Black,
                                1.00f to Color.Transparent
                            )
                        )
                    } else if (isWideStageVideo) {
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.00f to Color.Transparent,
                                0.12f to Color.Black,
                                0.72f to Color.Black,
                                1.00f to Color.Transparent
                            )
                        )
                    } else {
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.00f to Color.Black,
                                0.72f to Color.Black,
                                1.00f to Color.Transparent
                            )
                        )
                    }
                }
                val scrimTone = remember(heroBgColor) {
                    if (heroBgColor.luminance() > 0.45f) Color.Black else heroBgColor
                }
                val heroMeltScrim = remember(scrimTone, surfaceBg, isTablet) {
                    if (isTablet) {
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.00f to Color.Transparent,
                                0.64f to Color.Transparent,
                                0.84f to surfaceBg.copy(alpha = 0.72f),
                                1.00f to surfaceBg
                            )
                        )
                    } else {
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.00f to Color.Transparent,
                                0.48f to Color.Transparent,
                                0.74f to scrimTone.copy(alpha = 0.65f),
                                0.92f to scrimTone.copy(alpha = 0.92f),
                                1.00f to surfaceBg
                            )
                        )
                    }
                }
                val heroContainerModifier = if (isTablet) {
                    if (isWideStageVideo) {
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .heightIn(max = 500.dp)
                    } else {
                        Modifier
                            .fillMaxWidth()
                            .height(460.dp)
                    }
                } else {
                    Modifier
                        .fillMaxWidth()
                        .height(390.dp)
                }
                Box(
                    modifier = heroContainerModifier
                        .background(heroBgColor)
                ) {
                    if (heroPosterAlpha > 0f) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .alpha(heroPosterAlpha)
                        ) {
                            // Persistent base layer: seed card artwork stays visible until detail artwork succeeds
                            if (seed.artworkUrl.isNotBlank()) {
                                CrossfadeAsyncImage(
                                    url = seed.artworkUrl,
                                    contentDescription = heroTitle,
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop,
                                    alignment = Alignment.TopCenter,
                                    showShimmer = false,
                                    filterQuality = FilterQuality.Medium
                                )
                            }
                            // Optional detail-page artwork: only fades in once loaded successfully (never blanks Hero!)
                            if (detailHeroArtwork.isNotBlank()) {
                                val detailArtReq = remember(detailHeroArtwork) {
                                    ImageRequest.Builder(context)
                                        .data(detailHeroArtwork)
                                        .precision(Precision.INEXACT)
                                        .build()
                                }
                                val detailArtPainter = rememberAsyncImagePainter(model = detailArtReq)
                                val detailReadyAlpha by animateFloatAsState(
                                    targetValue = if (detailArtPainter.state is AsyncImagePainter.State.Success) 1f else 0f,
                                    animationSpec = tween(220),
                                    label = "detailHeroReadyAlpha"
                                )
                                Image(
                                    painter = detailArtPainter,
                                    contentDescription = heroTitle,
                                    contentScale = ContentScale.Crop,
                                    alignment = Alignment.TopCenter,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .alpha(detailReadyAlpha)
                                )
                            }
                        }
                    }
                    // Full-width Hero video sized to its real aspect ratio + DstIn feather so edges dissolve seamlessly into heroBgColor
                    if (heroVideoUrl.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxWidth()
                                .then(
                                    if (!isTablet && isWideStageVideo) {
                                        Modifier
                                            .statusBarsPadding()
                                            .padding(top = 12.dp)
                                            .aspectRatio(heroVideoRatio.coerceIn(0.82f, 1.78f))
                                    } else {
                                        Modifier.fillMaxSize()
                                    }
                                )
                                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                                .drawWithContent {
                                    drawContent()
                                    drawRect(brush = videoFeatherBrush, blendMode = BlendMode.DstIn)
                                }
                        ) {
                            GamesAutoPlayVideoOverlay(
                                videoUrl = heroVideoUrl,
                                isActive = isHeroVisible,
                                onFirstFrameRendered = { heroVideoFirstFrame = true },
                                onVideoAspectRatioKnown = { r -> heroVideoRatio = r.coerceIn(0.82f, 1.78f) },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(heroMeltScrim)
                    )
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 18.dp)
                    ) {
                        if (heroEyebrow.isNotBlank()) {
                            Text(
                                text = heroEyebrow.uppercase(Locale.getDefault()),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.sp
                                ),
                                color = Color.White.copy(alpha = 0.86f),
                                maxLines = 1
                            )
                            Spacer(Modifier.height(4.dp))
                        }
                        val shownTitle = if (showTranslated) translatedById["__hero_title__"] ?: heroTitle else heroTitle
                        Text(
                            text = if (isPredominantlyLatin(shownTitle)) "\u2066$shownTitle\u2069" else shownTitle,
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontSize = 27.sp,
                                lineHeight = 32.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.sp,
                                textDirection = if (isPredominantlyLatin(shownTitle)) TextDirection.Ltr else TextDirection.Content
                            ),
                            color = Color.White,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                        val shownSub = if (showTranslated) {
                            translatedById["__hero_subtitle__"] ?: heroSubtitle
                        } else {
                            heroSubtitle
                        }
                        if (shownSub.isNotBlank()) {
                            Spacer(Modifier.height(5.dp))
                            Text(
                                text = if (isPredominantlyLatin(shownSub)) "\u2066$shownSub\u2069" else shownSub,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = 15.sp,
                                    lineHeight = 20.sp,
                                    letterSpacing = 0.sp,
                                    textDirection = if (isPredominantlyLatin(shownSub)) TextDirection.Ltr else TextDirection.Content
                                ),
                                color = Color.White.copy(alpha = 0.88f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        // Smooth fade-in 5-icon strip inside fixed 400dp hero overlay (never shifts Hero height)
                        AnimatedVisibility(
                            visible = heroIconStripApps.size >= 3,
                            enter = fadeIn(tween(220))
                        ) {
                            Row(
                                modifier = Modifier.padding(top = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                heroIconStripApps.forEach { stripApp ->
                                    Box(modifier = Modifier.clickable { onOpenApp(stripApp) }) {
                                        SquircleAppIcon(
                                            url = stripApp.iconUrl,
                                            name = cleanDisplayName(stripApp.name),
                                            size = 42.dp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 1b. Optional Top Featured Game Lockup Row directly under Hero (e.g. Arknights: Endfield)
            if (visibleHeroApp != null) {
                item(key = "ed-hero-lockup") {
                    Box(modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                        key(visibleHeroApp.packageName) {
                            GamesEditorialAppRow(app = visibleHeroApp, onOpenApp = onOpenApp)
                        }
                    }
                }
            }

            // 2. Exact Today-style Sleek Translation Row (NO blue box on Translate + working AR ▾ Liquid Glass picker)
            if (!isLoadingPage && hasTranslatableText) {
                item(key = "ed-translate-pill") {
                    val primaryText = MaterialTheme.colorScheme.onSurface
                    val secondaryText = MaterialTheme.colorScheme.onSurfaceVariant
                    val hairline = if (colors.isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.08f)
                    GamesEditorialTranslatePillRow(
                        isTranslating = isTranslating,
                        isShowingTranslated = showTranslated,
                        hasError = translateError,
                        selectedLangCode = targetLangCode,
                        favoriteLangCodes = favoriteTranslateLangCodes,
                        isDark = colors.isDark,
                        primaryText = primaryText,
                        secondaryText = secondaryText,
                        hairline = hairline,
                        blue = IOS_BLUE,
                        onToggleTranslate = {
                            if (showTranslated) {
                                showTranslated = false
                            } else {
                                runTranslation(targetLangCode)
                            }
                        },
                        onSelectLanguage = { code ->
                            SettingsRepository.setPreferredTranslateLanguage(context, code)
                            runTranslation(code)
                        },
                        onToggleFavorite = { code ->
                            SettingsRepository.toggleFavoriteTranslateLanguage(context, code)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 20.dp, top = 12.dp, bottom = 4.dp)
                    )
                }
            }

            // 3. Card-gradient-tinted Today-style Shimmer Skeleton while detail page loads
            if (isLoadingPage) {
                item(key = "ed-loading") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        TodayColorMatchedShimmerOverlay(
                            baseColor = tintedShimmerBase,
                            modifier = Modifier
                                .fillMaxWidth(0.94f)
                                .height(18.dp)
                                .clip(RoundedCornerShape(7.dp))
                        )
                        TodayColorMatchedShimmerOverlay(
                            baseColor = tintedShimmerBase,
                            modifier = Modifier
                                .fillMaxWidth(0.86f)
                                .height(18.dp)
                                .clip(RoundedCornerShape(7.dp))
                        )
                        TodayColorMatchedShimmerOverlay(
                            baseColor = tintedShimmerBase,
                            modifier = Modifier
                                .fillMaxWidth(0.70f)
                                .height(18.dp)
                                .clip(RoundedCornerShape(7.dp))
                        )
                        Spacer(Modifier.height(6.dp))
                        TodayColorMatchedShimmerOverlay(
                            baseColor = tintedShimmerBase,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp)
                                .clip(RoundedCornerShape(16.dp))
                        )
                    }
                }
            }

            // 4. Multi-Shelf Editorial Blocks
            items(items = visibleBlocks, key = { it.id }) { block ->
                when (block) {
                    is GamesEditorialDetailBlock.Heading -> {
                        val txt = if (showTranslated) translatedById[block.id] ?: block.text else block.text
                        val isLatin = isPredominantlyLatin(txt)
                        val dir = if (isLatin) LayoutDirection.Ltr else LocalLayoutDirection.current
                        CompositionLocalProvider(LocalLayoutDirection provides dir) {
                            Text(
                                text = txt,
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontSize = 21.sp,
                                    lineHeight = 26.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.sp,
                                    textDirection = if (isLatin) TextDirection.Ltr else TextDirection.Content
                                ),
                                textAlign = TextAlign.Start,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp)
                                    .padding(top = 18.dp, bottom = 6.dp)
                            )
                        }
                    }

                    is GamesEditorialDetailBlock.Paragraph -> {
                        val txt = if (showTranslated) translatedById[block.id] ?: block.text else block.text
                        val isLatin = isPredominantlyLatin(txt)
                        val dir = if (isLatin) LayoutDirection.Ltr else LocalLayoutDirection.current
                        CompositionLocalProvider(LocalLayoutDirection provides dir) {
                            Text(
                                text = txt,
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontSize = 16.sp,
                                    lineHeight = 24.sp,
                                    letterSpacing = 0.sp,
                                    textDirection = if (isLatin) TextDirection.Ltr else TextDirection.Content
                                ),
                                textAlign = TextAlign.Start,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 8.dp)
                            )
                        }
                    }

                    is GamesEditorialDetailBlock.Quote -> {
                        val txt = if (showTranslated) translatedById[block.id] ?: block.text else block.text
                        val isLatin = isPredominantlyLatin(txt)
                        val dir = if (isLatin) LayoutDirection.Ltr else LocalLayoutDirection.current
                        CompositionLocalProvider(LocalLayoutDirection provides dir) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(3.dp)
                                        .height(52.dp)
                                        .clip(CircleShape)
                                        .background(IOS_BLUE)
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = txt,
                                        style = MaterialTheme.typography.bodyLarge.copy(
                                            fontSize = 16.sp,
                                            lineHeight = 23.sp,
                                            fontStyle = FontStyle.Italic,
                                            letterSpacing = 0.sp,
                                            textDirection = if (isLatin) TextDirection.Ltr else TextDirection.Content
                                        ),
                                        textAlign = TextAlign.Start,
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.86f)
                                    )
                                    if (block.credit.isNotBlank()) {
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = block.credit,
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                letterSpacing = 0.sp
                                            ),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }

                    is GamesEditorialDetailBlock.Ornament -> {
                        // Pure native Compose transparent Apple circular divider (ZERO dark gray box!)
                        val lineColor = if (colors.isDark) {
                            Color.White.copy(alpha = 0.16f)
                        } else {
                            Color.Black.copy(alpha = 0.14f)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(0.8.dp)
                                    .background(lineColor)
                            )
                            Spacer(Modifier.width(10.dp))
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .border(1.4.dp, ORNAMENT_CIRCLE_BLUE, CircleShape)
                            )
                            Spacer(Modifier.width(10.dp))
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(0.8.dp)
                                    .background(lineColor)
                            )
                        }
                    }

                    is GamesEditorialDetailBlock.Video -> {
                        val vBg = block.bgColorArgb?.let { Color(it.toInt()) } ?: Color(0xFF141821)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 12.dp)
                        ) {
                            // Dynamic real-aspect RESIZE_MODE_ZOOM video player (0% cropping, 0% black bars!)
                            GamesInlineVideoPlayer(
                                videoUrl = block.videoUrl,
                                initialAspectRatio = block.aspectRatio,
                                posterContent = { posterModifier ->
                                    Box(
                                        modifier = posterModifier.background(vBg)
                                    ) {
                                        if (block.previewUrl.isNotBlank()) {
                                            CrossfadeAsyncImage(
                                                url = block.previewUrl,
                                                contentDescription = block.caption,
                                                modifier = Modifier.fillMaxSize(),
                                                contentScale = ContentScale.Crop,
                                                filterQuality = FilterQuality.Medium
                                            )
                                        }
                                    }
                                },
                                modifier = Modifier.clip(RoundedCornerShape(18.dp))
                            )
                            if (block.caption.isNotBlank()) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = block.caption,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontSize = 12.5.sp,
                                        letterSpacing = 0.sp,
                                        textDirection = if (isPredominantlyLatin(block.caption)) TextDirection.Ltr else TextDirection.Content
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    is GamesEditorialDetailBlock.Artwork -> {
                        val artBg = block.bgColorArgb?.let { Color(it.toInt()) } ?: Color(0xFF1C1C1E)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(16f / 9f)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(artBg)
                            ) {
                                CrossfadeAsyncImage(
                                    url = block.artworkUrl,
                                    contentDescription = block.caption,
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop,
                                    filterQuality = FilterQuality.Medium
                                )
                            }
                            if (block.caption.isNotBlank()) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = block.caption,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontSize = 12.5.sp,
                                        letterSpacing = 0.sp,
                                        textDirection = if (isPredominantlyLatin(block.caption)) TextDirection.Ltr else TextDirection.Content
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    is GamesEditorialDetailBlock.GameLockupGroup -> {
                        val rawMatched = resolvedGamesByBlock[block.id].orEmpty()
                        val matchedApps = remember(rawMatched, visibility) {
                            visibility.filterDiscovery(rawMatched)
                        }
                        val stillResolving = resolvingBlocks[block.id] == true
                        if (matchedApps.isNotEmpty()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 8.dp)
                            ) {
                                if (block.heading.isNotBlank()) {
                                    Text(
                                        text = block.heading,
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontSize = 18.sp,
                                            fontWeight = FontWeight.Bold,
                                            letterSpacing = 0.sp,
                                            textDirection = TextDirection.ContentOrLtr
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(bottom = 8.dp)
                                    )
                                }
                                matchedApps.forEachIndexed { idx, app ->
                                    key(app.packageName) {
                                        GamesEditorialAppRow(app = app, onOpenApp = onOpenApp)
                                    }
                                    if (idx < matchedApps.lastIndex) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(start = 70.dp)
                                                .height(0.5.dp)
                                                .background(
                                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                                                )
                                        )
                                    }
                                }
                            }
                        } else if (stillResolving) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                repeat(block.lockups.size.coerceIn(1, 3)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        TodayColorMatchedShimmerOverlay(
                                            baseColor = tintedShimmerBase,
                                            modifier = Modifier
                                                .size(56.dp)
                                                .clip(RoundedCornerShape(14.dp))
                                        )
                                        Spacer(Modifier.width(12.dp))
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(7.dp)
                                        ) {
                                            TodayColorMatchedShimmerOverlay(
                                                baseColor = tintedShimmerBase,
                                                modifier = Modifier
                                                    .fillMaxWidth(0.68f)
                                                    .height(15.dp)
                                                    .clip(RoundedCornerShape(6.dp))
                                            )
                                            TodayColorMatchedShimmerOverlay(
                                                baseColor = tintedShimmerBase,
                                                modifier = Modifier
                                                    .fillMaxWidth(0.46f)
                                                    .height(12.dp)
                                                    .clip(RoundedCornerShape(5.dp))
                                            )
                                        }
                                        Spacer(Modifier.width(12.dp))
                                        TodayColorMatchedShimmerOverlay(
                                            baseColor = tintedShimmerBase,
                                            modifier = Modifier
                                                .width(66.dp)
                                                .height(28.dp)
                                                .clip(CircleShape)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    is GamesEditorialDetailBlock.StoryCarousel -> {
                        val rowState = rememberLazyListState()
                        val snap = rememberSnapFlingBehavior(lazyListState = rowState)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp)
                        ) {
                            if (block.heading.isNotBlank()) {
                                Text(
                                    text = block.heading,
                                    style = MaterialTheme.typography.titleLarge.copy(
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 0.sp,
                                        textDirection = TextDirection.ContentOrLtr
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
                                )
                            }
                            LazyRow(
                                state = rowState,
                                flingBehavior = snap,
                                contentPadding = PaddingValues(horizontal = 20.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                items(items = block.cards, key = { it.id }) { card ->
                                    val cBg = card.bgColorArgb?.let { Color(it.toInt()) } ?: Color(0xFF1C1C1E)
                                    Column(
                                        modifier = Modifier
                                            .width(268.dp)
                                            .clickable(enabled = card.pageUrl.isNotBlank()) {
                                                onOpenNestedEditorial(
                                                    GamesEditorialDetailSeed(
                                                        id = card.id,
                                                        eyebrow = card.subtitle,
                                                        title = card.title,
                                                        subtitle = "",
                                                        artworkUrl = card.artworkUrl,
                                                        bgColorArgb = card.bgColorArgb,
                                                        pageUrl = card.pageUrl
                                                    )
                                                )
                                            }
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .aspectRatio(1.78f)
                                                .clip(RoundedCornerShape(16.dp))
                                                .background(cBg)
                                        ) {
                                            CrossfadeAsyncImage(
                                                url = card.artworkUrl,
                                                contentDescription = card.title,
                                                modifier = Modifier.fillMaxSize(),
                                                contentScale = ContentScale.Crop,
                                                filterQuality = FilterQuality.Medium
                                            )
                                        }
                                        if (card.subtitle.isNotBlank()) {
                                            Spacer(Modifier.height(6.dp))
                                            Text(
                                                text = card.subtitle.uppercase(Locale.getDefault()),
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontSize = 10.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    letterSpacing = 0.sp
                                                ),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1
                                            )
                                        }
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            text = card.title,
                                            style = MaterialTheme.typography.titleSmall.copy(
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                letterSpacing = 0.sp,
                                                textDirection = TextDirection.ContentOrLtr
                                            ),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }

                    is GamesEditorialDetailBlock.Divider -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 12.dp)
                                .height(0.5.dp)
                                .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                        )
                    }
                }
            }
        }

        // Top Progressive Status Bar Blur
        if (showStatusBlur) {
            IosProgressiveStatusBarBlur(
                hazeState = screenHaze,
                modifier = Modifier.align(Alignment.TopCenter),
                extraHeightBelowStatusBar = 48.dp
            )
        }

        // Floating Liquid Glass Close Button
        IosLiquidGlassCircleButton(
            icon = Icons.Rounded.Close,
            contentDescription = stringResource(R.string.common_cancel),
            onClick = onBack,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 12.dp, end = 16.dp),
            backdrop = closeBackdrop,
            size = 38.dp,
            iconSize = 20.dp,
            iconTint = Color.White,
            hazeState = screenHaze
        )
    }
}

@Composable
private fun GamesEditorialTranslatePillRow(
    isTranslating: Boolean,
    isShowingTranslated: Boolean,
    hasError: Boolean,
    selectedLangCode: String,
    favoriteLangCodes: Set<String>,
    isDark: Boolean,
    primaryText: Color,
    secondaryText: Color,
    hairline: Color,
    blue: Color,
    onToggleTranslate: () -> Unit,
    onSelectLanguage: (String) -> Unit,
    onToggleFavorite: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val langAnchor = rememberIosMorphMenuAnchor()
    var showLangDropdown by remember { mutableStateOf(false) }
    val targetLang = remember(selectedLangCode) {
        TranslationRepository.findLanguage(selectedLangCode)
    }
    val targetCodeBadge = targetLang.code.uppercase(Locale.US)

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Exact TodayStoryTranslatePillRow style: borderless, NO blue background box
        Row(
            modifier = Modifier
                .wrapContentWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable(
                    enabled = !isTranslating,
                    role = Role.Button,
                    onClick = onToggleTranslate
                )
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (isTranslating) {
                CircularProgressIndicator(
                    color = blue,
                    strokeWidth = 1.6.dp,
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = stringResource(R.string.detail_translating),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = blue,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Translate,
                    contentDescription = null,
                    tint = blue,
                    modifier = Modifier.size(15.dp)
                )
                val label = when {
                    isShowingTranslated -> stringResource(R.string.detail_see_original)
                    hasError -> stringResource(R.string.translate_retry)
                    else -> stringResource(R.string.detail_translate)
                }
                Text(
                    text = label,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = blue,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(Modifier.width(8.dp))

        Box {
            Row(
                modifier = Modifier
                    .morphMenuAnchor(langAnchor)
                    .clip(RoundedCornerShape(8.dp))
                    .background(primaryText.copy(alpha = if (isDark) 0.08f else 0.055f))
                    .border(0.5.dp, hairline, RoundedCornerShape(8.dp))
                    .clickable(
                        role = Role.Button,
                        onClickLabel = stringResource(R.string.ratings_choose_language_cd),
                        onClick = { showLangDropdown = !showLangDropdown }
                    )
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = targetCodeBadge,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = primaryText.copy(alpha = 0.85f),
                    maxLines = 1
                )
                Spacer(Modifier.width(2.dp))
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = stringResource(R.string.ratings_select_language_cd),
                    tint = secondaryText,
                    modifier = Modifier.size(14.dp)
                )
            }

            TranslateLanguagePopup(
                expanded = showLangDropdown,
                selectedLangCode = targetLang.code,
                favoriteLangCodes = favoriteLangCodes,
                onSelectLanguage = { code ->
                    showLangDropdown = false
                    onSelectLanguage(code)
                },
                onToggleFavorite = onToggleFavorite,
                onDismissRequest = { showLangDropdown = false },
                anchor = langAnchor
            )
        }
    }
}

@Composable
private fun GamesEditorialAppRow(
    app: AppInfo,
    onOpenApp: (AppInfo) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .appContextClickable(app = app, onClick = { onOpenApp(app) })
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SquircleAppIcon(
            url = app.iconUrl,
            name = cleanDisplayName(app.name),
            size = 56.dp
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = cleanDisplayName(app.name),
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
                text = app.summary.ifBlank {
                    GamesCopySanitizer.resolveDisplaySubtitle(
                        appleSubtitle = null,
                        playSubtitle = app.summary,
                        playCategory = app.category,
                        appLang = AppleGamesTabSource.activeLanguageCode()
                    )
                },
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
        key(app.packageName, app.isFree, app.formattedPrice) {
            GetButton(app = app, compact = true)
        }
    }
}
