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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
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
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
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
import com.ios27.appstore.data.remote.apple.AppleArcadeTabSource
import com.ios27.appstore.data.remote.apple.ArcadeCopySanitizer
import com.ios27.appstore.data.remote.apple.ArcadeCrossMatchResolver
import com.ios27.appstore.data.remote.apple.ArcadePerkDetailBlock
import com.ios27.appstore.data.remote.apple.ArcadePerkDetailData
import com.ios27.appstore.data.repository.AppRepository
import com.ios27.appstore.data.repository.PlayAppRepository
import com.ios27.appstore.data.repository.TranslationRepository
import com.ios27.appstore.data.settings.AppVisibilityManager
import com.ios27.appstore.data.settings.SettingsRepository
import com.ios27.appstore.ui.components.CrossfadeAsyncImage
import com.ios27.appstore.ui.components.GetButton
import com.ios27.appstore.ui.components.IosLiquidGlassCircleButton
import androidx.compose.ui.graphics.graphicsLayer
import com.ios27.appstore.ui.components.IosProgressiveStatusBarBlur
import com.ios27.appstore.ui.components.rememberProgressiveBlurRevealState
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

data class ArcadePerkDetailSeed(
    val id: String,
    val title: String,
    val artworkUrl: String,
    val bgColorArgb: Long?,
    val pageUrl: String
)

object ArcadePerkNavigationState {
    @Volatile
    var activePerk: ArcadePerkDetailSeed? = null
}

private val ARCADE_PERK_IOS_BLUE = Color(0xFF0A84FF)

private fun perkTopicFallbackPackages(id: String, title: String, pageUrl: String): List<String> {
    val idAndUrl = "$id $pageUrl"
    val familyIds = listOf("1763283887", "1763230509")
    val noAdsIds = listOf("1763284006", "1763230507")
    val competeIds = listOf("1763284128", "1763230457")
    val controllerIds = listOf("1763284493", "1763230445")
    val overviewIds = listOf("1763283708", "1763284327", "1763228760", "1763232547")

    val familyList = listOf(
        "com.outfit7.mytalkingtomfriends",
        "com.outfit7.mytalkingangela2",
        "com.yodo1.crossyroad",
        "com.kiloo.subwaysurf",
        "com.tapblaze.pizzabusiness",
        "com.halfbrick.fruitninja",
        "com.ustwo.monumentvalley",
        "com.yodo1.rodeo.safari"
    )
    val noAdsList = listOf(
        "com.playstack.balatro.android",
        "com.playdigious.deadcells.mobile",
        "com.chucklefish.stardewvalley",
        "com.ustwo.monumentvalley",
        "com.ustwo.monumentvalley2",
        "com.humble.SlayTheSpire",
        "com.playdead.limbo.full",
        "nz.co.codepoint.minimetro",
        "com.and.games505.TerrariaPaid",
        "com.BlackSaltGames.DREDGE"
    )
    val competeList = listOf(
        "com.gameloft.android.ANMP.GloftA8HM",
        "com.sega.sonicdash",
        "air.com.midjiwan.polytopia",
        "com.amelosinteractive.snake",
        "com.ninjakiwi.bloonstd6",
        "com.kiloo.subwaysurf",
        "com.yodo1.crossyroad"
    )
    val controllerList = listOf(
        "com.ubisoft.princeofpersia.thelostcrown.mobile.action.adventure.platform",
        "com.playstack.balatro.android",
        "com.playdigious.deadcells.mobile",
        "com.chucklefish.stardewvalley",
        "com.and.games505.TerrariaPaid",
        "com.poncle.vampiresurvivors",
        "com.bandainamcoent.ultimateninjastorm",
        "com.playdead.limbo.full"
    )
    val overviewList = listOf(
        "com.block.juggle",
        "com.kiloo.subwaysurf",
        "com.playstack.balatro.android",
        "com.playdigious.deadcells.mobile",
        "com.chucklefish.stardewvalley",
        "com.ninjakiwi.bloonstd6",
        "com.ustwo.monumentvalley",
        "com.humble.SlayTheSpire"
    )

    // Language-independent Apple story ID matching first (works identically across all 12 locales)
    when {
        familyIds.any { idAndUrl.contains(it) } -> return familyList
        noAdsIds.any { idAndUrl.contains(it) } -> return noAdsList
        competeIds.any { idAndUrl.contains(it) } -> return competeList
        controllerIds.any { idAndUrl.contains(it) } -> return controllerList
        overviewIds.any { idAndUrl.contains(it) } -> return overviewList
    }

    // Secondary fallback: keyword matching if Apple ever rotates story IDs
    val hay = "$title $pageUrl".lowercase(Locale.ROOT)
    return when {
        hay.contains("family") || hay.contains("share") || hay.contains("العائل") || hay.contains("الأصدقاء") || hay.contains("شارك") -> familyList
        hay.contains("no ads") || hay.contains("in-app") || hay.contains("بدون إعلانات") || hay.contains("مشتريات") -> noAdsList
        hay.contains("compete") || hay.contains("multiplayer") || hay.contains("نافس") -> competeList
        hay.contains("controller") || hay.contains("التحكم") -> controllerList
        else -> overviewList
    }
}

private fun isPerkTextPredominantlyLatin(text: String): Boolean {
    var latin = 0
    var rtl = 0
    for (ch in text) {
        when {
            ch in 'A'..'Z' || ch in 'a'..'z' -> latin++
            ch in '\u0600'..'\u06FF' || ch in '\u0750'..'\u077F' -> rtl++
        }
    }
    return latin > rtl && latin >= 4
}

/**
 * Standalone detail screen for Apple Arcade's live `"Discover the Perks of Arcade"` cards.
 * Fetches live Apple story JSON, sanitizes Apple-only copy, resolves Android-only games via
 * [ArcadeCrossMatchResolver], and matches our store's card-gradient shimmer & borderless
 * `Today`-style Liquid Glass translation picker.
 */
@Composable
fun ArcadePerkDetailScreen(
    seed: ArcadePerkDetailSeed,
    repository: AppRepository,
    onBack: () -> Unit,
    onOpenApp: (AppInfo) -> Unit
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
    val statusBlurReveal = rememberProgressiveBlurRevealState(listState)

    val appleSource = remember { AppleArcadeTabSource() }
    val crossMatcher = remember(context) { ArcadeCrossMatchResolver(context.applicationContext) }
    val activeLang = remember { AppleArcadeTabSource.activeLanguageCode() }

    var detailData by remember(seed.id, seed.pageUrl) { mutableStateOf<ArcadePerkDetailData?>(null) }
    var isLoadingPage by remember(seed.id, seed.pageUrl) { mutableStateOf(seed.pageUrl.isNotBlank()) }
    val resolvedGamesByBlock = remember(seed.id, seed.pageUrl) { mutableStateMapOf<String, List<AppInfo>>() }
    val resolvingBlocks = remember(seed.id, seed.pageUrl) { mutableStateMapOf<String, Boolean>() }

    // Today-style translation picker state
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
                appleSource.fetchArcadePerkDetail(
                    pageUrl = seed.pageUrl,
                    storefront = AppleArcadeTabSource.activeStorefront(),
                    langCode = activeLang
                )
            } ?: ArcadePerkDetailData()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            ArcadePerkDetailData()
        }
        detailData = fetched
        isLoadingPage = false

        val playRepo = repository as? PlayAppRepository
        val lockupGroups = fetched.blocks.filterIsInstance<ArcadePerkDetailBlock.GameLockupGroup>()
        val gate = Semaphore(6)

        if (lockupGroups.isNotEmpty()) {
            for (g in lockupGroups) resolvingBlocks[g.id] = true
            coroutineScope {
                lockupGroups.map { group ->
                    async(Dispatchers.IO) {
                        val matched = try {
                            withTimeoutOrNull(12_000L) {
                                coroutineScope {
                                    group.lockups.take(15).map { lk ->
                                        async {
                                            gate.withPermit {
                                                withTimeoutOrNull(4_500L) {
                                                    val app = crossMatcher.resolveSingle(
                                                        lockup = lk,
                                                        existingPool = emptyList(),
                                                        searchPlay = { q -> playRepo?.searchPlayGamesForCrossMatch(q).orEmpty() },
                                                        lookupPackage = { pkg ->
                                                            playRepo?.getPlayGameForCrossMatch(pkg)
                                                                ?: playRepo?.getPlayAnyForCrossMatch(pkg)
                                                        }
                                                    ) ?: return@withTimeoutOrNull null
                                                    val safeIcon = app.iconUrl?.takeIf { it.isNotBlank() } ?: lk.iconUrl
                                                    val cleanSub = ArcadeCopySanitizer.resolveDisplaySubtitle(
                                                        appleSubtitle = lk.subtitle,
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
                            withContext(Dispatchers.Main) { resolvingBlocks[group.id] = false }
                        }
                        withContext(Dispatchers.Main) { resolvedGamesByBlock[group.id] = matched }
                    }
                }.awaitAll()
            }
        }

        // Topic-matched Android supplementation: if the Perks detail page has fewer than 6 matched
        // Android games after resolving Apple lockups, top up cleanly to 6-8 genuine Android games.
        val targetGroupId = lockupGroups.firstOrNull()?.id
        if (targetGroupId != null && playRepo != null) {
            val existingAll = resolvedGamesByBlock.values.flatten().distinctBy { it.packageName }
            if (existingAll.size < 6) {
                val existingPkgs = existingAll.mapTo(HashSet()) { it.packageName }
                val fallbackPkgs = perkTopicFallbackPackages(
                    id = seed.id,
                    title = fetched.title.ifBlank { seed.title },
                    pageUrl = seed.pageUrl
                ).filterNot { it in existingPkgs }
                val extras = withContext(Dispatchers.IO) {
                    withTimeoutOrNull(10_000L) {
                        coroutineScope {
                            fallbackPkgs.take(8).map { pkg ->
                                async {
                                    gate.withPermit {
                                        withTimeoutOrNull(4_000L) {
                                            val app = playRepo.getPlayGameForCrossMatch(pkg)
                                                ?: playRepo.getPlayAnyForCrossMatch(pkg)
                                                ?: return@withTimeoutOrNull null
                                            if (app.iconUrl.isNullOrBlank()) return@withTimeoutOrNull null
                                            val cleanSub = ArcadeCopySanitizer.resolveDisplaySubtitle(
                                                appleSubtitle = null,
                                                playSubtitle = app.summary,
                                                playCategory = app.category,
                                                appLang = activeLang
                                            )
                                            app.copy(summary = cleanSub)
                                        }
                                    }
                                }
                            }.awaitAll().filterNotNull()
                        }
                    }.orEmpty()
                }
                if (extras.isNotEmpty()) {
                    val current = resolvedGamesByBlock[targetGroupId].orEmpty()
                    val merged = (current + extras).distinctBy { it.packageName }.take(8)
                    withContext(Dispatchers.Main) {
                        resolvedGamesByBlock[targetGroupId] = merged
                    }
                }
            }
        }
    }

    val defaultArcadeEyebrow = stringResource(R.string.tab_arcade).uppercase(Locale.getDefault())
    val heroEyebrow = detailData?.eyebrow?.ifBlank { defaultArcadeEyebrow } ?: defaultArcadeEyebrow
    val heroTitle = detailData?.title?.ifBlank { seed.title } ?: seed.title
    val resolvedHeroArtwork = if (!isLoadingPage) {
        detailData?.artworkUrl?.takeIf { it.isNotBlank() } ?: seed.artworkUrl
    } else {
        ""
    }
    val heroBgColor = remember(detailData?.bgColorArgb, seed.bgColorArgb) {
        (detailData?.bgColorArgb ?: seed.bgColorArgb)?.let { Color(it.toInt()) } ?: Color(0xFFFF5A36)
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

    val rawBlocks = detailData?.blocks.orEmpty()
    val visibleBlocks = remember(rawBlocks, resolvedGamesByBlock.toMap(), resolvingBlocks.toMap(), visibility) {
        val drop = HashSet<Int>()
        for (i in rawBlocks.indices) {
            val b = rawBlocks[i]
            if (b is ArcadePerkDetailBlock.GameLockupGroup) {
                val done = resolvingBlocks[b.id] == false
                val visibleApps = visibility.filterDiscovery(resolvedGamesByBlock[b.id].orEmpty())
                if (done && visibleApps.isEmpty()) {
                    drop += i
                    var back = i - 1
                    while (back >= 0 && (rawBlocks[back] is ArcadePerkDetailBlock.Heading || rawBlocks[back] is ArcadePerkDetailBlock.Paragraph)) {
                        drop += back
                        back--
                    }
                }
            }
        }
        val out = ArrayList<ArcadePerkDetailBlock>(rawBlocks.size)
        for (i in rawBlocks.indices) {
            if (i in drop) continue
            val b = rawBlocks[i]
            if (b is ArcadePerkDetailBlock.Divider && (out.isEmpty() || out.last() is ArcadePerkDetailBlock.Divider)) continue
            out += b
        }
        out
    }

    val heroIconStripApps = remember(resolvedGamesByBlock.toMap(), visibility) {
        resolvedGamesByBlock.values
            .flatten()
            .let { visibility.filterDiscovery(it) }
            .distinctBy { it.packageName }
            .take(5)
    }

    val hasTranslatableText = remember(visibleBlocks) {
        visibleBlocks.any { it is ArcadePerkDetailBlock.Heading || it is ArcadePerkDetailBlock.Paragraph }
    }

    fun runTranslation(lang: String) {
        targetLangCode = lang
        scope.launch {
            isTranslating = true
            translateError = false
            try {
                val pairs = ArrayList<Pair<String, String>>()
                if (heroTitle.isNotBlank()) pairs += "__hero_title__" to heroTitle
                for (b in visibleBlocks) {
                    when (b) {
                        is ArcadePerkDetailBlock.Heading -> pairs += b.id to b.text
                        is ArcadePerkDetailBlock.Paragraph -> pairs += b.id to b.text
                        else -> Unit
                    }
                }
                val translated = withContext(Dispatchers.IO) {
                    pairs.map { (id, txt) ->
                        val res = TranslationRepository.translateText(txt, lang).getOrNull()
                        id to (res?.takeIf { it.isNotBlank() } ?: txt)
                    }
                }
                translatedById.clear()
                translated.forEach { (k, v) -> translatedById[k] = v }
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
                .then(if (glassConfig.cardsAndToolbarsBlurEnabled) Modifier.hazeSource(screenHaze) else Modifier)
                .then(if (glassConfig.needsButtonsLiveBackdrop) Modifier.layerBackdrop(closeBackdrop) else Modifier)
                .background(surfaceBg),
            contentPadding = PaddingValues(bottom = navBarBottom + 44.dp)
        ) {
            // 1. Seamless Colored Hero with Persistent Initial Artwork Fallback + Matched Android Icon Strip
            item(key = "perk-hero") {
                val heroMelt = remember(heroBgColor, surfaceBg, isTablet) {
                    if (isTablet) {
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.00f to Color.Transparent,
                                0.64f to Color.Transparent,
                                0.86f to surfaceBg.copy(alpha = 0.78f),
                                1.00f to surfaceBg
                            )
                        )
                    } else {
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.00f to Color.Transparent,
                                0.48f to Color.Transparent,
                                0.76f to heroBgColor.copy(alpha = 0.72f),
                                0.94f to heroBgColor.copy(alpha = 0.94f),
                                1.00f to surfaceBg
                            )
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (isTablet) 430.dp else 360.dp)
                        .background(heroBgColor)
                ) {
                    // Zero image-swap jump: while detail JSON loads, render smooth bgColor shimmer glow
                    // (do NOT flash the feed card's cropped banner!). Once detail JSON arrives, fadeIn ONCE.
                    if (isLoadingPage || resolvedHeroArtwork.isBlank()) {
                        TodayColorMatchedShimmerOverlay(
                            baseColor = heroTintColor,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    if (resolvedHeroArtwork.isNotBlank()) {
                        val req = remember(resolvedHeroArtwork) {
                            ImageRequest.Builder(context)
                                .data(resolvedHeroArtwork)
                                .precision(Precision.INEXACT)
                                .build()
                        }
                        val painter = rememberAsyncImagePainter(model = req)
                        val readyAlpha by animateFloatAsState(
                            targetValue = if (painter.state is AsyncImagePainter.State.Success) 1f else 0f,
                            animationSpec = tween(240),
                            label = "perkHeroArtReady"
                        )
                        if (painter.state !is AsyncImagePainter.State.Success) {
                            TodayColorMatchedShimmerOverlay(
                                baseColor = heroTintColor,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        Image(
                            painter = painter,
                            contentDescription = heroTitle,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .alpha(readyAlpha)
                        )
                    }
                    Box(modifier = Modifier.fillMaxSize().background(heroMelt))
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 20.dp)
                    ) {
                        Text(
                            text = heroEyebrow.uppercase(),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.5.sp
                            ),
                            color = Color.White.copy(alpha = 0.86f),
                            maxLines = 1
                        )
                        Spacer(Modifier.height(4.dp))
                        val shownTitle = if (showTranslated) translatedById["__hero_title__"] ?: heroTitle else heroTitle
                        Text(
                            text = shownTitle,
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontSize = 28.sp,
                                lineHeight = 33.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.sp,
                                textDirection = if (isPerkTextPredominantlyLatin(shownTitle)) TextDirection.Ltr else TextDirection.Content
                            ),
                            color = Color.White,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                        AnimatedVisibility(
                            visible = heroIconStripApps.size >= 3,
                            enter = fadeIn(tween(220))
                        ) {
                            Row(
                                modifier = Modifier.padding(top = 14.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                heroIconStripApps.forEach { app ->
                                    Box(modifier = Modifier.clickable { onOpenApp(app) }) {
                                        SquircleAppIcon(
                                            url = app.iconUrl,
                                            name = cleanDisplayName(app.name),
                                            size = 42.dp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 2. Today-style Borderless Translate + Working AR ▾ Liquid Glass Picker
            if (!isLoadingPage && hasTranslatableText) {
                item(key = "perk-translate") {
                    val primaryText = MaterialTheme.colorScheme.onSurface
                    val secondaryText = MaterialTheme.colorScheme.onSurfaceVariant
                    val hairline = if (colors.isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.08f)
                    ArcadePerkTranslatePillRow(
                        isTranslating = isTranslating,
                        isShowingTranslated = showTranslated,
                        hasError = translateError,
                        selectedLangCode = targetLangCode,
                        favoriteLangCodes = favoriteTranslateLangCodes,
                        isDark = colors.isDark,
                        primaryText = primaryText,
                        secondaryText = secondaryText,
                        hairline = hairline,
                        blue = ARCADE_PERK_IOS_BLUE,
                        onToggleTranslate = {
                            if (showTranslated) showTranslated = false else runTranslation(targetLangCode)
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

            // 3. Card-Gradient-Tinted Shimmer while Loading
            if (isLoadingPage) {
                item(key = "perk-loading") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        TodayColorMatchedShimmerOverlay(
                            baseColor = tintedShimmerBase,
                            modifier = Modifier.fillMaxWidth(0.94f).height(18.dp).clip(RoundedCornerShape(7.dp))
                        )
                        TodayColorMatchedShimmerOverlay(
                            baseColor = tintedShimmerBase,
                            modifier = Modifier.fillMaxWidth(0.86f).height(18.dp).clip(RoundedCornerShape(7.dp))
                        )
                        TodayColorMatchedShimmerOverlay(
                            baseColor = tintedShimmerBase,
                            modifier = Modifier.fillMaxWidth(0.70f).height(18.dp).clip(RoundedCornerShape(7.dp))
                        )
                        Spacer(Modifier.height(6.dp))
                        TodayColorMatchedShimmerOverlay(
                            baseColor = tintedShimmerBase,
                            modifier = Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(16.dp))
                        )
                    }
                }
            }

            // 4. Editorial Blocks + Android-Only Game Lockups
            items(items = visibleBlocks, key = { it.id }) { block ->
                when (block) {
                    is ArcadePerkDetailBlock.Heading -> {
                        val txt = if (showTranslated) translatedById[block.id] ?: block.text else block.text
                        val isLatin = isPerkTextPredominantlyLatin(txt)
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

                    is ArcadePerkDetailBlock.Paragraph -> {
                        val txt = if (showTranslated) translatedById[block.id] ?: block.text else block.text
                        val isLatin = isPerkTextPredominantlyLatin(txt)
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

                    is ArcadePerkDetailBlock.GameLockupGroup -> {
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
                                            letterSpacing = 0.sp
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(bottom = 8.dp)
                                    )
                                }
                                matchedApps.forEachIndexed { idx, app ->
                                    key(app.packageName) {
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
                                                    text = app.summary,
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
                                    if (idx < matchedApps.lastIndex) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(start = 68.dp)
                                                .height(0.5.dp)
                                                .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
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
                                            modifier = Modifier.size(56.dp).clip(RoundedCornerShape(14.dp))
                                        )
                                        Spacer(Modifier.width(12.dp))
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(7.dp)
                                        ) {
                                            TodayColorMatchedShimmerOverlay(
                                                baseColor = tintedShimmerBase,
                                                modifier = Modifier.fillMaxWidth(0.65f).height(15.dp).clip(RoundedCornerShape(6.dp))
                                            )
                                            TodayColorMatchedShimmerOverlay(
                                                baseColor = tintedShimmerBase,
                                                modifier = Modifier.fillMaxWidth(0.42f).height(12.dp).clip(RoundedCornerShape(5.dp))
                                            )
                                        }
                                        Spacer(Modifier.width(12.dp))
                                        TodayColorMatchedShimmerOverlay(
                                            baseColor = tintedShimmerBase,
                                            modifier = Modifier.width(66.dp).height(28.dp).clip(CircleShape)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    is ArcadePerkDetailBlock.Divider -> {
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
private fun ArcadePerkTranslatePillRow(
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
    val targetLang = remember(selectedLangCode) { TranslationRepository.findLanguage(selectedLangCode) }
    val targetCodeBadge = targetLang.code.uppercase(Locale.US)

    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Row(
            modifier = Modifier
                .wrapContentWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable(enabled = !isTranslating, role = Role.Button, onClick = onToggleTranslate)
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (isTranslating) {
                CircularProgressIndicator(color = blue, strokeWidth = 1.6.dp, modifier = Modifier.size(13.dp))
                Text(
                    text = stringResource(R.string.detail_translating),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = blue,
                    maxLines = 1,
                    softWrap = false
                )
            } else {
                Icon(imageVector = Icons.Rounded.Translate, contentDescription = null, tint = blue, modifier = Modifier.size(15.dp))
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
                    softWrap = false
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
