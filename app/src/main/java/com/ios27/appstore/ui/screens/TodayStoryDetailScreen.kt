package com.ios27.appstore.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import androidx.core.text.HtmlCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import coil.request.ImageRequest
import coil.size.Precision
import com.google.gson.JsonParser
import com.ios27.appstore.R
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.cleanDisplayName
import com.ios27.appstore.data.model.formatAppRowSubtitle
import com.ios27.appstore.data.model.rawPlayImageUrl
import com.ios27.appstore.data.model.upgradePlayImageUrl
import com.ios27.appstore.data.remote.NetworkModule
import com.ios27.appstore.data.remote.apple.AppleCopySanitizer
import com.ios27.appstore.data.remote.apple.AppleTodayEditorialSource
import com.ios27.appstore.data.remote.apple.TodayStoryBlock
import com.ios27.appstore.data.repository.AppRepository
import com.ios27.appstore.data.repository.TodayFeedRepository
import com.ios27.appstore.data.repository.TranslationRepository
import com.ios27.appstore.data.settings.SettingsRepository
import com.ios27.appstore.ui.components.AppOriginWarningText
import com.ios27.appstore.ui.components.CrossfadeAsyncImage
import com.ios27.appstore.ui.components.iosLiquidGlassIconRim
import com.ios27.appstore.ui.components.GetButton
import com.ios27.appstore.ui.components.IosLiquidGlassCircleButton
import com.ios27.appstore.ui.components.CardAmbientAnchor
import com.ios27.appstore.ui.components.IosProgressiveStatusBarBlur
import com.ios27.appstore.ui.components.iosRefinedAppCardSurface
import com.ios27.appstore.ui.components.rememberSubtleCardIconTint
import com.ios27.appstore.ui.components.rememberProgressiveBlurRevealState
import com.ios27.appstore.ui.components.morphMenuAnchor
import com.ios27.appstore.ui.components.rememberAppHasPendingUpdate
import com.ios27.appstore.ui.components.rememberAppOriginWarning
import com.ios27.appstore.ui.components.rememberIosMorphMenuAnchor
import com.ios27.appstore.ui.theme.LocalAppColors
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Lightweight in-memory holder for the currently opened Today story card so
 * `AppNavigation` can transition cleanly to `Routes.TODAY_STORY` without
 * serializing large `AppInfo` lists into navigation arguments.
 */
object TodayStoryNavigationState {
    @Volatile
    var activeCard: TodayShelfCardUiModel? = null
}

private data class TranslatedStorySnapshot(
    val title: String,
    val subtitle: String,
    val paragraphByIndex: Map<Int, String>,
    val captionByIndex: Map<Int, String>,
    val quoteByIndex: Map<Int, Pair<String, String>>
)

private object TodayStoryTranslationCache {
    private val map = ConcurrentHashMap<String, TranslatedStorySnapshot>()
    fun get(key: String): TranslatedStorySnapshot? = map[key]
    fun put(key: String, value: TranslatedStorySnapshot) {
        if (map.size > 24) map.clear()
        map[key] = value
    }
}

@Composable
fun TodayStoryDetailScreen(
    card: TodayShelfCardUiModel,
    repository: AppRepository,
    onBack: () -> Unit,
    onOpenApp: (AppInfo) -> Unit
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = LocalAppColors.current
    val glassConfig = LocalLiquidGlassConfig.current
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

    val surfaceBg = if (colors.isDark) Color(0xFF000000) else Color(0xFFFFFFFF)
    val cardSurface = if (colors.isDark) Color(0xFF1C1C1E) else Color(0xFFF2F2F7)
    val borderColor = if (colors.isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.08f)
    val dividerColor = if (colors.isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f)
    val primaryText = MaterialTheme.colorScheme.onSurface
    val secondaryText = MaterialTheme.colorScheme.onSurfaceVariant
    val iosBlue = Color(0xFF0A84FF)

    val baseHeroMeta = remember(card) { extractStoryHeroMeta(card) }
    val heroTintColor = remember(baseHeroMeta.bgColorArgb) {
        val raw = baseHeroMeta.bgColorArgb?.let { Color(it.toInt()) } ?: Color(0xFF182236)
        Color(ColorUtils.blendARGB(raw.toArgb(), android.graphics.Color.BLACK, 0.22f))
    }
    val seedApps = remember(card) { extractCardApps(card) }
    val primarySingleApp = remember(card) {
        when (card) {
            is TodaySingleCardUiModel -> card.app
            is TodayStreamingPosterRiverCardUiModel -> card.app
            else -> null
        }
    }

    var isLoadingBlocks by remember(card.id) { mutableStateOf(!card.storyPageUrl.isNullOrBlank()) }
    var rawStoryBlocks by remember(card.id) { mutableStateOf<List<TodayStoryBlock>>(emptyList()) }
    var upgradedHeroUrl by remember(card.id) { mutableStateOf<String?>(null) }
    var upgradedHeroAspect by remember(card.id) { mutableStateOf<Float?>(null) }

    val activeAppLang = remember { AppleTodayEditorialSource.activeLanguageCode() }
    val favoriteTranslateLangCodes by remember {
        SettingsRepository.settings.map { it.favoriteTranslateLangCodes }.distinctUntilChanged()
    }.collectAsState(initial = SettingsRepository.settings.value.favoriteTranslateLangCodes)

    var selectedTranslateLang by remember(card.id, activeAppLang) {
        mutableStateOf(TranslationRepository.findLanguage(activeAppLang).code)
    }
    val translationCacheKey = remember(card.id, card.storyPageUrl, selectedTranslateLang) {
        "${card.storyPageUrl ?: card.id}|$selectedTranslateLang"
    }
    var translatedSnapshot by remember(translationCacheKey) {
        mutableStateOf(TodayStoryTranslationCache.get(translationCacheKey))
    }
    var showTranslated by remember(card.id) { mutableStateOf(false) }
    var isTranslating by remember(card.id) { mutableStateOf(false) }
    var translateError by remember(card.id) { mutableStateOf(false) }

    val contentDirStyle = LocalTextStyle.current.copy(
        textDirection = if (showTranslated && translatedSnapshot != null) {
            if (TranslationRepository.isRtlLanguage(selectedTranslateLang)) TextDirection.Rtl else TextDirection.Ltr
        } else {
            TextDirection.Content
        }
    )

    LaunchedEffect(card.id, card.storyPageUrl) {
        val pageUrl = card.storyPageUrl?.trim().orEmpty()
        if (pageUrl.isBlank()) {
            isLoadingBlocks = false
            rawStoryBlocks = emptyList()
            return@LaunchedEffect
        }
        isLoadingBlocks = true
        val fetched = withContext(Dispatchers.IO) {
            try {
                val repo = TodayFeedRepository(context.applicationContext, repository)
                repo.fetchResolvedStoryDetail(
                    storyPageUrl = pageUrl,
                    seedApps = seedApps,
                    langCode = activeAppLang
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }
        }
        upgradedHeroUrl = fetched?.heroArtworkUrl?.takeIf { it.isNotBlank() }
        upgradedHeroAspect = fetched?.heroAspectRatio
        rawStoryBlocks = fetched?.blocks.orEmpty()
        isLoadingBlocks = false
    }

    // Deduplicate ANY AppLockupBlock for single-app stories so the app is suggested ONLY ONCE at the bottom
    val storyBlocks = remember(rawStoryBlocks, primarySingleApp) {
        deduplicateAllPrimaryAppBlocks(rawStoryBlocks, primarySingleApp?.packageName)
    }

    val isChartOrListCard = card is TodayIconRiverChartCardUiModel || card is TodayMultiAppListCardUiModel
    val hasTranslatableText = remember(storyBlocks, baseHeroMeta, isChartOrListCard) {
        val hasBlockText = storyBlocks.any { block ->
            when (block) {
                is TodayStoryBlock.ParagraphBlock -> block.text.isNotBlank()
                is TodayStoryBlock.QuoteBlock -> block.text.isNotBlank()
                is TodayStoryBlock.ArtworkBlock -> block.caption.isNotBlank()
                is TodayStoryBlock.VideoBlock -> block.caption.isNotBlank()
                else -> false
            }
        }
        hasBlockText || (!isChartOrListCard && baseHeroMeta.subtitle.isNotBlank())
    }

    fun triggerStoryTranslation(targetLang: String) {
        if (!hasTranslatableText) {
            Toast.makeText(context, R.string.today_story_no_text_to_translate, Toast.LENGTH_SHORT).show()
            translateError = false
            return
        }
        selectedTranslateLang = targetLang
        val key = "${card.storyPageUrl ?: card.id}|$targetLang"
        val cached = TodayStoryTranslationCache.get(key)
        if (cached != null) {
            translatedSnapshot = cached
            showTranslated = true
            translateError = false
            return
        }
        isTranslating = true
        translateError = false
        scope.launch {
            val result = translateStoryContent(
                title = baseHeroMeta.title,
                subtitle = baseHeroMeta.subtitle,
                blocks = storyBlocks,
                targetLang = targetLang
            )
            isTranslating = false
            when (result) {
                is StoryTranslateOutcome.Success -> {
                    TodayStoryTranslationCache.put(key, result.snapshot)
                    translatedSnapshot = result.snapshot
                    showTranslated = true
                    translateError = false
                }
                StoryTranslateOutcome.NoText -> {
                    translateError = false
                    Toast.makeText(context, R.string.today_story_no_text_to_translate, Toast.LENGTH_SHORT).show()
                }
                StoryTranslateOutcome.Failed -> {
                    translateError = true
                }
            }
        }
    }

    val displayedHeroMeta = remember(baseHeroMeta, upgradedHeroUrl, upgradedHeroAspect, showTranslated, translatedSnapshot) {
        val base = baseHeroMeta.copy(
            artworkUrl = upgradedHeroUrl ?: baseHeroMeta.artworkUrl,
            heroAspectRatio = upgradedHeroAspect ?: baseHeroMeta.heroAspectRatio
        )
        val tr = translatedSnapshot
        if (showTranslated && tr != null) {
            base.copy(
                title = tr.title.ifBlank { base.title },
                subtitle = tr.subtitle.ifBlank { base.subtitle }
            )
        } else {
            base
        }
    }

    val listState = rememberLazyListState()
    val density = LocalDensity.current
    val storyBackdrop = rememberLayerBackdrop {
        drawRect(surfaceBg)
        drawContent()
    }
    val storyHaze = rememberHazeState()
    val statusBlurReveal = rememberProgressiveBlurRevealState(listState)
    val isScrolledPastHero by remember(listState) {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 140
        }
    }

    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val canPlayHeroVideo = isLifecycleResumed && !glassConfig.isBatterySaverOverrideActive

    val layout = com.ios27.appstore.ui.theme.LocalAppWindowLayout.current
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
                    if (glassConfig.cardsAndToolbarsBlurEnabled) {
                        Modifier.hazeSource(storyHaze)
                    } else {
                        Modifier
                    }
                )
                .then(
                    if (glassConfig.needsButtonsLiveBackdrop) {
                        Modifier.layerBackdrop(storyBackdrop)
                    } else {
                        Modifier
                    }
                )
                .background(surfaceBg),
            contentPadding = PaddingValues(bottom = navBarBottom + 36.dp)
        ) {
            item(key = "story-hero") {
                TodayStoryHeroHeader(
                    meta = displayedHeroMeta,
                    surfaceBg = surfaceBg,
                    canPlayVideo = canPlayHeroVideo,
                    onOpenApp = onOpenApp
                )
            }

            if (!isLoadingBlocks && hasTranslatableText) {
                item(key = "story-translate-bar") {
                    TodayStoryTranslatePillRow(
                        isTranslating = isTranslating,
                        isShowingTranslated = showTranslated,
                        hasError = translateError,
                        selectedLangCode = selectedTranslateLang,
                        favoriteLangCodes = favoriteTranslateLangCodes,
                        isDark = colors.isDark,
                        primaryText = primaryText,
                        secondaryText = secondaryText,
                        hairline = borderColor,
                        blue = iosBlue,
                        onToggleTranslate = {
                            if (showTranslated) {
                                showTranslated = false
                            } else {
                                triggerStoryTranslation(selectedTranslateLang)
                            }
                        },
                        onSelectLanguage = { code ->
                            SettingsRepository.setPreferredTranslateLanguage(context, code)
                            triggerStoryTranslation(code)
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

            if (isLoadingBlocks) {
                item(key = "story-loading-shimmer") {
                    val tintedBarBase = remember(heroTintColor, surfaceBg, colors.isDark) {
                        Color(
                            ColorUtils.blendARGB(
                                surfaceBg.toArgb(),
                                heroTintColor.toArgb(),
                                if (colors.isDark) 0.28f else 0.18f
                            )
                        )
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        TodayColorMatchedShimmerOverlay(
                            baseColor = tintedBarBase,
                            modifier = Modifier
                                .fillMaxWidth(0.94f)
                                .height(18.dp)
                                .clip(RoundedCornerShape(7.dp))
                        )
                        TodayColorMatchedShimmerOverlay(
                            baseColor = tintedBarBase,
                            modifier = Modifier
                                .fillMaxWidth(0.86f)
                                .height(18.dp)
                                .clip(RoundedCornerShape(7.dp))
                        )
                        TodayColorMatchedShimmerOverlay(
                            baseColor = tintedBarBase,
                            modifier = Modifier
                                .fillMaxWidth(0.70f)
                                .height(18.dp)
                                .clip(RoundedCornerShape(7.dp))
                        )
                        Spacer(Modifier.height(6.dp))
                        TodayColorMatchedShimmerOverlay(
                            baseColor = tintedBarBase,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp)
                                .clip(RoundedCornerShape(16.dp))
                        )
                    }
                }
            } else if (storyBlocks.isNotEmpty()) {
                item(key = "story-top-spacer") { Spacer(Modifier.height(10.dp)) }

                itemsIndexed(
                    items = storyBlocks,
                    key = { idx, _ -> "story-block-$idx" }
                ) { idx, block ->
                    when (block) {
                        is TodayStoryBlock.ParagraphBlock -> {
                            val rawText = if (showTranslated) {
                                translatedSnapshot?.paragraphByIndex?.get(idx) ?: block.text
                            } else {
                                block.text
                            }
                            val formatted = remember(rawText) { parseStoryRichText(rawText) }
                            when {
                                block.isHeading -> {
                                    Text(
                                        text = formatted,
                                        color = primaryText,
                                        fontSize = 22.sp,
                                        lineHeight = 27.sp,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = (-0.3).sp,
                                        style = contentDirStyle,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 20.dp, vertical = 10.dp)
                                    )
                                }
                                block.isSubheading -> {
                                    Text(
                                        text = formatted,
                                        color = primaryText,
                                        fontSize = 18.sp,
                                        lineHeight = 24.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        style = contentDirStyle,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 20.dp, vertical = 8.dp)
                                    )
                                }
                                else -> {
                                    Text(
                                        text = formatted,
                                        color = primaryText.copy(alpha = 0.88f),
                                        fontSize = 17.sp,
                                        lineHeight = 26.sp,
                                        style = contentDirStyle,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 20.dp, vertical = 8.dp)
                                    )
                                }
                            }
                        }

                        is TodayStoryBlock.DecorativeDividerBlock -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 8.dp)
                                    .height(34.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CrossfadeAsyncImage(
                                    url = block.imageUrl,
                                    contentDescription = null,
                                    contentScale = ContentScale.Fit,
                                    showShimmer = false,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }

                        is TodayStoryBlock.ArtworkBlock -> {
                            val captionText = if (showTranslated) {
                                translatedSnapshot?.captionByIndex?.get(idx) ?: block.caption
                            } else {
                                block.caption
                            }
                            val artReq = remember(block.imageUrl) {
                                ImageRequest.Builder(context)
                                    .data(block.imageUrl)
                                    .crossfade(220)
                                    .precision(Precision.INEXACT)
                                    .build()
                            }
                            val artPainter = rememberAsyncImagePainter(model = artReq)
                            val artFailed = block.imageUrl.isBlank() || artPainter.state is AsyncImagePainter.State.Error
                            if (!artFailed || captionText.isNotBlank()) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp, vertical = 12.dp)
                                ) {
                                    if (!artFailed) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .aspectRatio(block.aspectRatio)
                                                .clip(RoundedCornerShape(16.dp))
                                        ) {
                                            Image(
                                                painter = artPainter,
                                                contentDescription = captionText.ifBlank { displayedHeroMeta.title },
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                            if (artPainter.state is AsyncImagePainter.State.Loading) {
                                                TodayColorMatchedShimmerOverlay(
                                                    baseColor = heroTintColor,
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                            }
                                        }
                                    }
                                    if (captionText.isNotBlank()) {
                                        if (!artFailed) Spacer(Modifier.height(6.dp))
                                        Text(
                                            text = captionText,
                                            color = secondaryText,
                                            fontSize = 13.sp,
                                            lineHeight = 18.sp,
                                            style = contentDirStyle
                                        )
                                    }
                                }
                            }
                        }

                        is TodayStoryBlock.VideoBlock -> {
                            val captionText = if (showTranslated) {
                                translatedSnapshot?.captionByIndex?.get(idx) ?: block.caption
                            } else {
                                block.caption
                            }
                            val hasPlayableMedia = block.videoUrl.isNotBlank() || block.previewImageUrl.isNotBlank()
                            if (hasPlayableMedia || captionText.isNotBlank()) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp, vertical = 12.dp)
                                ) {
                                    if (hasPlayableMedia) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .aspectRatio(block.aspectRatio)
                                                .clip(RoundedCornerShape(16.dp))
                                                .background(heroTintColor)
                                        ) {
                                            if (block.previewImageUrl.isNotBlank()) {
                                                CrossfadeAsyncImage(
                                                    url = block.previewImageUrl,
                                                    contentDescription = captionText.ifBlank { displayedHeroMeta.title },
                                                    contentScale = ContentScale.Crop,
                                                    showShimmer = false,
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                            }
                                            if (block.videoUrl.isNotBlank()) {
                                                TodayCardVideoOverlay(
                                                    videoUrl = block.videoUrl,
                                                    isActive = canPlayHeroVideo,
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                            }
                                        }
                                    }
                                    if (captionText.isNotBlank()) {
                                        if (hasPlayableMedia) Spacer(Modifier.height(6.dp))
                                        Text(
                                            text = captionText,
                                            color = secondaryText,
                                            fontSize = 13.sp,
                                            lineHeight = 18.sp,
                                            style = contentDirStyle
                                        )
                                    }
                                }
                            }
                        }

                        is TodayStoryBlock.GalleryRowBlock -> {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 20.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp)
                            ) {
                                items(block.imageUrls) { url ->
                                    CrossfadeAsyncImage(
                                        url = url,
                                        contentDescription = displayedHeroMeta.title,
                                        contentScale = ContentScale.Crop,
                                        showShimmer = true,
                                        modifier = Modifier
                                            .width(240.dp)
                                            .height(156.dp)
                                            .clip(RoundedCornerShape(16.dp))
                                    )
                                }
                            }
                        }

                        is TodayStoryBlock.QuoteBlock -> {
                            val translatedQuote = if (showTranslated) translatedSnapshot?.quoteByIndex?.get(idx) else null
                            val qText = translatedQuote?.first ?: block.text
                            val qAttr = translatedQuote?.second ?: block.attribution
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(3.dp)
                                        .heightIn(min = 44.dp)
                                        .clip(CircleShape)
                                        .background(iosBlue)
                                )
                                Spacer(Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = parseStoryRichText(qText),
                                        color = primaryText,
                                        fontSize = 18.sp,
                                        lineHeight = 25.sp,
                                        fontStyle = FontStyle.Italic,
                                        style = contentDirStyle
                                    )
                                    if (qAttr.isNotBlank()) {
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = "— $qAttr",
                                            color = secondaryText,
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.Medium,
                                            style = contentDirStyle
                                        )
                                    }
                                }
                            }
                        }

                        is TodayStoryBlock.AppLockupBlock -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 8.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(cardSurface)
                                    .border(0.5.dp, borderColor, RoundedCornerShape(18.dp))
                                    .padding(horizontal = 14.dp, vertical = 6.dp)
                            ) {
                                block.apps.forEachIndexed { appIdx, app ->
                                    TodayStoryAppRow(
                                        app = app,
                                        borderColor = borderColor,
                                        onOpenApp = onOpenApp
                                    )
                                    if (appIdx < block.apps.lastIndex) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(start = 66.dp)
                                                .height(0.5.dp)
                                                .background(dividerColor)
                                        )
                                    }
                                }
                            }
                        }

                        TodayStoryBlock.DividerBlock -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 14.dp)
                                    .height(0.5.dp)
                                    .background(dividerColor)
                            )
                        }
                    }
                }
            } else {
                // Guaranteed Rich Fallback (never blank / never error screen)
                if (displayedHeroMeta.subtitle.isNotBlank()) {
                    item(key = "story-fallback-desc") {
                        Text(
                            text = displayedHeroMeta.subtitle,
                            color = primaryText.copy(alpha = 0.88f),
                            fontSize = 17.sp,
                            lineHeight = 26.sp,
                            style = contentDirStyle,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 18.dp)
                        )
                    }
                } else {
                    item(key = "story-fallback-spacer") { Spacer(Modifier.height(16.dp)) }
                }

                if (seedApps.size > 1) {
                    item(key = "story-fallback-apps-list") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 6.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(cardSurface)
                                .border(0.5.dp, borderColor, RoundedCornerShape(18.dp))
                                .padding(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            seedApps.forEachIndexed { idx, app ->
                                TodayStoryAppRow(
                                    app = app,
                                    borderColor = borderColor,
                                    onOpenApp = onOpenApp
                                )
                                if (idx < seedApps.lastIndex) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 66.dp)
                                            .height(0.5.dp)
                                            .background(dividerColor)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Bottom Featured App Summary Card for Single-App Stories (shown ONLY ONCE)
            if (primarySingleApp != null) {
                item(key = "story-featured-app-summary") {
                    Spacer(Modifier.height(22.dp))
                    TodayStoryFeaturedAppCard(
                        app = primarySingleApp,
                        cardSurface = cardSurface,
                        borderColor = borderColor,
                        onOpenApp = onOpenApp,
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                }
            }
        }

        // Real hardware-accelerated progressive status-bar blur matching TodayScreen & AppDetailScreen
        if (statusBlurReveal.isVisible) {
            IosProgressiveStatusBarBlur(
                hazeState = storyHaze,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .graphicsLayer { alpha = statusBlurReveal.alpha },
                extraHeightBelowStatusBar = 48.dp
            )
        }

        // Live Liquid Glass circular Close button (✕) matching AppDetailScreen's top navigation glass button
        IosLiquidGlassCircleButton(
            icon = Icons.Rounded.Close,
            contentDescription = stringResource(R.string.common_back),
            onClick = onBack,
            backdrop = storyBackdrop,
            isActive = glassConfig.needsButtonsLiveBackdrop,
            size = 40.dp,
            iconSize = 20.dp,
            iconTint = if (isScrolledPastHero) primaryText else Color.White,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 12.dp, end = 16.dp)
        )
    }
}

@Composable
private fun TodayStoryTranslatePillRow(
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

private fun deduplicateAllPrimaryAppBlocks(
    blocks: List<TodayStoryBlock>,
    primaryPackageName: String?
): List<TodayStoryBlock> {
    if (primaryPackageName.isNullOrBlank() || blocks.isEmpty()) return blocks
    val filtered = ArrayList<TodayStoryBlock>(blocks.size)
    for (block in blocks) {
        if (block is TodayStoryBlock.AppLockupBlock &&
            block.apps.isNotEmpty() &&
            block.apps.all { it.packageName.equals(primaryPackageName, ignoreCase = true) }
        ) {
            continue
        }
        val isDivider = block is TodayStoryBlock.DividerBlock || block is TodayStoryBlock.DecorativeDividerBlock
        val prevIsDivider = filtered.lastOrNull()?.let {
            it is TodayStoryBlock.DividerBlock || it is TodayStoryBlock.DecorativeDividerBlock
        } == true
        if (isDivider && (filtered.isEmpty() || prevIsDivider)) {
            continue
        }
        filtered += block
    }
    while (filtered.isNotEmpty() &&
        (filtered.last() is TodayStoryBlock.DividerBlock || filtered.last() is TodayStoryBlock.DecorativeDividerBlock)
    ) {
        filtered.removeAt(filtered.lastIndex)
    }
    return filtered
}

private data class StoryHeroMeta(
    val badge: String,
    val eyebrow: String,
    val title: String,
    val subtitle: String,
    val artworkUrl: String,
    val videoUrl: String?,
    val bgColorArgb: Long?,
    val isDayPick: Boolean,
    val heroAspectRatio: Float? = null,
    val heroDockApps: List<AppInfo> = emptyList()
)

private fun extractStoryHeroMeta(card: TodayShelfCardUiModel): StoryHeroMeta = when (card) {
    is TodaySingleCardUiModel -> StoryHeroMeta(
        badge = AppleCopySanitizer.localizeTodayStructuralCopyIfArabic(card.eventStatusBadge),
        eyebrow = AppleCopySanitizer.localizeTodayStructuralCopyIfArabic(card.heading),
        title = card.title,
        subtitle = card.subtitle,
        artworkUrl = card.artworkUrl,
        videoUrl = card.videoUrl,
        bgColorArgb = card.artworkBgColorArgb,
        isDayPick = card.isDayPick
    )
    is TodayEditorialMultiAppHeroCardUiModel -> StoryHeroMeta(
        badge = "",
        eyebrow = AppleCopySanitizer.localizeTodayStructuralCopyIfArabic(card.heading),
        title = card.title,
        subtitle = card.subtitle,
        artworkUrl = card.artworkUrl,
        videoUrl = card.videoUrl,
        bgColorArgb = card.artworkBgColorArgb,
        isDayPick = false,
        heroDockApps = card.apps.take(6)
    )
    is TodayMultiAppListCardUiModel -> StoryHeroMeta(
        badge = "",
        eyebrow = AppleCopySanitizer.localizeTodayStructuralCopyIfArabic(card.heading),
        title = card.title,
        subtitle = card.subtitle,
        artworkUrl = "",
        videoUrl = null,
        bgColorArgb = card.artworkBgColorArgb,
        isDayPick = false
    )
    is TodayIconRiverChartCardUiModel -> StoryHeroMeta(
        badge = "",
        eyebrow = AppleCopySanitizer.localizeTodayStructuralCopyIfArabic(card.heading),
        title = card.title,
        subtitle = card.subtitle,
        artworkUrl = "",
        videoUrl = null,
        bgColorArgb = card.artworkBgColorArgb,
        isDayPick = false
    )
    is TodayStreamingPosterRiverCardUiModel -> StoryHeroMeta(
        badge = "",
        eyebrow = AppleCopySanitizer.localizeTodayStructuralCopyIfArabic(card.heading),
        title = card.title,
        subtitle = card.subtitle,
        artworkUrl = card.posterArtworks.firstOrNull().orEmpty(),
        videoUrl = null,
        bgColorArgb = card.artworkBgColorArgb,
        isDayPick = false
    )
}

private fun extractCardApps(card: TodayShelfCardUiModel): List<AppInfo> = when (card) {
    is TodaySingleCardUiModel -> listOf(card.app)
    is TodayMultiAppListCardUiModel -> card.apps.toList()
    is TodayIconRiverChartCardUiModel -> card.apps.toList()
    is TodayEditorialMultiAppHeroCardUiModel -> card.apps.toList()
    is TodayStreamingPosterRiverCardUiModel -> listOf(card.app)
}

@Composable
private fun TodayStoryHeroHeader(
    meta: StoryHeroMeta,
    surfaceBg: Color,
    canPlayVideo: Boolean,
    onOpenApp: (AppInfo) -> Unit
) {
    val baseColor = remember(meta.bgColorArgb) {
        val raw = meta.bgColorArgb?.let { Color(it.toInt()) } ?: Color(0xFF182236)
        Color(ColorUtils.blendARGB(raw.toArgb(), android.graphics.Color.BLACK, 0.22f))
    }
    val contentDirStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Content)
    val videoUrl = meta.videoUrl
    val hasVideo = !videoUrl.isNullOrBlank()
    val hasStaticArtwork = !hasVideo && meta.artworkUrl.isNotBlank()

    // Borderless event status + eyebrow line (ZERO gray pill box!)
    val combinedEyebrow = remember(meta.badge, meta.eyebrow) {
        when {
            meta.eyebrow.isNotBlank() -> meta.eyebrow
            meta.badge.isNotBlank() -> meta.badge
            else -> ""
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.00f to baseColor,
                        0.92f to baseColor,
                        1.00f to surfaceBg
                    )
                )
            )
    ) {
        if (hasStaticArtwork) {
            val naturalAspect = (meta.heroAspectRatio ?: (16f / 9f)).coerceIn(1.1f, 1.85f)
            val staticFeather = remember(baseColor) {
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.00f to Color.Black.copy(alpha = 0.24f),
                        0.30f to Color.Transparent,
                        0.72f to baseColor.copy(alpha = 0.65f),
                        1.00f to baseColor
                    )
                )
            }
            val isTabletHero = com.ios27.appstore.ui.theme.LocalAppWindowLayout.current.isTablet
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(naturalAspect)
                    .then(
                        if (isTabletHero) {
                            Modifier.heightIn(min = 250.dp, max = 560.dp)
                        } else {
                            Modifier.heightIn(min = 250.dp)
                        }
                    )
            ) {
                val ctx = LocalContext.current
                val req = remember(meta.artworkUrl) {
                    ImageRequest.Builder(ctx)
                        .data(meta.artworkUrl)
                        .crossfade(240)
                        .precision(Precision.INEXACT)
                        .build()
                }
                val painter = rememberAsyncImagePainter(model = req)
                Image(
                    painter = painter,
                    contentDescription = meta.title,
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.Center,
                    modifier = Modifier.fillMaxSize()
                )
                if (painter.state is AsyncImagePainter.State.Loading) {
                    TodayColorMatchedShimmerOverlay(
                        baseColor = baseColor,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(staticFeather)
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 26.dp)
            ) {
                if (!meta.isDayPick && combinedEyebrow.isNotBlank()) {
                    Text(
                        text = combinedEyebrow.uppercase(),
                        color = Color.White.copy(alpha = 0.80f),
                        fontSize = 12.sp,
                        lineHeight = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.5.sp,
                        style = contentDirStyle
                    )
                    Spacer(Modifier.height(6.dp))
                }
                Text(
                    text = meta.title,
                    color = Color.White,
                    fontSize = if (meta.isDayPick) 34.sp else 28.sp,
                    lineHeight = if (meta.isDayPick) 40.sp else 33.sp,
                    fontWeight = if (meta.isDayPick) FontWeight.Black else FontWeight.Bold,
                    letterSpacing = if (meta.isDayPick) (-0.6).sp else (-0.4).sp,
                    style = contentDirStyle,
                    softWrap = true,
                    maxLines = if (meta.isDayPick) 3 else 4,
                    modifier = Modifier.fillMaxWidth()
                )
                if (meta.subtitle.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = meta.subtitle,
                        color = Color.White.copy(alpha = 0.86f),
                        fontSize = 15.sp,
                        lineHeight = 20.sp,
                        style = contentDirStyle
                    )
                }
                if (meta.heroDockApps.isNotEmpty()) {
                    Spacer(Modifier.height(16.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        meta.heroDockApps.forEach { app ->
                            val iconUrl = remember(app.iconUrl) {
                                upgradePlayImageUrl(app.iconUrl.orEmpty(), 192)
                                    .ifBlank { rawPlayImageUrl(app.iconUrl.orEmpty()) }
                            }
                            val dockIconShape = RoundedCornerShape(11.dp)
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(dockIconShape)
                                    .then(
                                        if (iconUrl.isNotBlank()) {
                                            Modifier.iosLiquidGlassIconRim(
                                                shape = dockIconShape,
                                                isDarkTheme = true,
                                                strokeWidth = 0.85.dp
                                            )
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .clickable { onOpenApp(app) }
                            ) {
                                CrossfadeAsyncImage(
                                    url = iconUrl,
                                    contentDescription = cleanDisplayName(app.name),
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    }
                }
            }
        } else {
            val isTabletVideoHero = com.ios27.appstore.ui.theme.LocalAppWindowLayout.current.isTablet
            val featherBrush = remember(baseColor, surfaceBg, isTabletVideoHero) {
                if (isTabletVideoHero) {
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.00f to Color.Black.copy(alpha = 0.18f),
                            0.42f to Color.Transparent,
                            0.72f to baseColor.copy(alpha = 0.68f),
                            0.90f to baseColor.copy(alpha = 0.94f),
                            0.97f to surfaceBg,
                            1.00f to surfaceBg
                        )
                    )
                } else {
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.00f to Color.Black.copy(alpha = 0.22f),
                            0.35f to Color.Transparent,
                            0.68f to baseColor.copy(alpha = 0.72f),
                            0.92f to baseColor.copy(alpha = 0.96f),
                            1.00f to surfaceBg
                        )
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(
                        if (hasVideo) {
                            if (isTabletVideoHero) 460.dp else 410.dp
                        } else {
                            250.dp
                        }
                    )
                    .clipToBounds()
                    .background(baseColor)
            ) {
                if (meta.artworkUrl.isNotBlank()) {
                    CrossfadeAsyncImage(
                        url = meta.artworkUrl,
                        contentDescription = meta.title,
                        contentScale = ContentScale.Crop,
                        showShimmer = false,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                if (hasVideo && videoUrl != null) {
                    TodayCardVideoOverlay(
                        videoUrl = videoUrl,
                        isActive = canPlayVideo,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(featherBrush)
                )

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 24.dp)
                ) {
                    if (!meta.isDayPick && combinedEyebrow.isNotBlank()) {
                        Text(
                            text = combinedEyebrow.uppercase(),
                            color = Color.White.copy(alpha = 0.80f),
                            fontSize = 12.sp,
                            lineHeight = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.5.sp,
                            style = contentDirStyle
                        )
                        Spacer(Modifier.height(6.dp))
                    }
                    Text(
                        text = meta.title,
                        color = Color.White,
                        fontSize = if (meta.isDayPick) 34.sp else 28.sp,
                        lineHeight = if (meta.isDayPick) 40.sp else 33.sp,
                        fontWeight = if (meta.isDayPick) FontWeight.Black else FontWeight.Bold,
                        letterSpacing = if (meta.isDayPick) (-0.6).sp else (-0.4).sp,
                        style = contentDirStyle,
                        softWrap = true,
                        maxLines = if (meta.isDayPick) 3 else 4,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (meta.subtitle.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = meta.subtitle,
                            color = Color.White.copy(alpha = 0.86f),
                            fontSize = 15.sp,
                            lineHeight = 20.sp,
                            style = contentDirStyle
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TodayStoryAppRow(
    app: AppInfo,
    borderColor: Color,
    onOpenApp: (AppInfo) -> Unit
) {
    val displayName = remember(app.name) { cleanDisplayName(app.name) }
    val subtitle = remember(app.packageName, app.summary, app.category) { formatAppRowSubtitle(app) }
    val iconUrl = remember(app.iconUrl) {
        upgradePlayImageUrl(app.iconUrl.orEmpty(), 192).ifBlank { rawPlayImageUrl(app.iconUrl.orEmpty()) }
    }
    val hasPendingUpdate = rememberAppHasPendingUpdate(app)
    val originWarning = rememberAppOriginWarning(app.packageName, hasPendingUpdate)
    val contentDirStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Content)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpenApp(app) }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val rowIconShape = RoundedCornerShape(13.dp)
        val isDark = LocalAppColors.current.isDark
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(rowIconShape)
                .then(
                    if (iconUrl.isNotBlank()) {
                        Modifier.iosLiquidGlassIconRim(
                            shape = rowIconShape,
                            isDarkTheme = isDark,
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
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = displayName,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 15.5.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.SemiBold,
                style = contentDirStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.5.sp,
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
        GetButton(app = app, compact = true)
    }
}

@Composable
private fun TodayStoryFeaturedAppCard(
    app: AppInfo,
    @Suppress("UNUSED_PARAMETER") cardSurface: Color,
    @Suppress("UNUSED_PARAMETER") borderColor: Color,
    onOpenApp: (AppInfo) -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = LocalAppColors.current.isDark
    val displayName = remember(app.name) { cleanDisplayName(app.name) }
    val subtitle = remember(app.packageName, app.summary, app.category) { formatAppRowSubtitle(app) }
    val iconUrl = remember(app.iconUrl) {
        upgradePlayImageUrl(app.iconUrl.orEmpty(), 256).ifBlank { rawPlayImageUrl(app.iconUrl.orEmpty()) }
    }
    val iconTint = rememberSubtleCardIconTint(iconUrl = iconUrl.ifBlank { app.iconUrl }, isDark = isDark)
    val shape = RoundedCornerShape(22.dp)
    val contentDirStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Content)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .iosRefinedAppCardSurface(
                shape = shape,
                isDark = isDark,
                ambientTint = iconTint,
                ambientAnchor = CardAmbientAnchor.CENTER_UPPER,
                ambientStrength = 1.15f
            )
            .clickable { onOpenApp(app) }
            .padding(horizontal = 24.dp, vertical = 26.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        val featuredIconShape = RoundedCornerShape(20.dp)
        Box(
            modifier = Modifier
                .size(88.dp)
                .shadow(8.dp, featuredIconShape, clip = false)
                .clip(featuredIconShape)
                .then(
                    if (iconUrl.isNotBlank()) {
                        Modifier.iosLiquidGlassIconRim(
                            shape = featuredIconShape,
                            isDarkTheme = isDark,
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
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        Spacer(Modifier.height(14.dp))
        Text(
            text = displayName,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            style = contentDirStyle,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (subtitle.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = subtitle,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.82f),
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
                style = contentDirStyle,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(16.dp))
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .border(
                    width = 0.5.dp,
                    color = if (isDark) Color.White.copy(alpha = 0.11f) else Color.Black.copy(alpha = 0.06f),
                    shape = CircleShape
                )
        ) {
            GetButton(app = app, compact = false)
        }
    }
}

private sealed interface StoryTranslateOutcome {
    data class Success(val snapshot: TranslatedStorySnapshot) : StoryTranslateOutcome
    data object NoText : StoryTranslateOutcome
    data object Failed : StoryTranslateOutcome
}

private suspend fun translateStoryContent(
    title: String,
    subtitle: String,
    blocks: List<TodayStoryBlock>,
    targetLang: String
): StoryTranslateOutcome = withContext(Dispatchers.IO) {
    try {
        var attemptedAny = false
        var anyNetworkSuccess = false
        val translatedTitle = if (title.isNotBlank()) {
            attemptedAny = true
            translateChunk(title, targetLang)?.also { anyNetworkSuccess = true } ?: title
        } else ""
        val translatedSubtitle = if (subtitle.isNotBlank()) {
            attemptedAny = true
            translateChunk(subtitle, targetLang)?.also { anyNetworkSuccess = true } ?: subtitle
        } else ""
        val paragraphMap = HashMap<Int, String>()
        val captionMap = HashMap<Int, String>()
        val quoteMap = HashMap<Int, Pair<String, String>>()

        blocks.forEachIndexed { idx, block ->
            when (block) {
                is TodayStoryBlock.ParagraphBlock -> {
                    val plain = HtmlCompat.fromHtml(block.text, HtmlCompat.FROM_HTML_MODE_COMPACT).toString().trim()
                    if (plain.isNotBlank()) {
                        attemptedAny = true
                        val tr = translateLongText(plain, targetLang)
                        if (!tr.isNullOrBlank()) {
                            paragraphMap[idx] = tr
                            anyNetworkSuccess = true
                        }
                    }
                }
                is TodayStoryBlock.ArtworkBlock -> {
                    if (block.caption.isNotBlank()) {
                        attemptedAny = true
                        val tr = translateLongText(block.caption, targetLang)
                        if (!tr.isNullOrBlank()) {
                            captionMap[idx] = tr
                            anyNetworkSuccess = true
                        }
                    }
                }
                is TodayStoryBlock.VideoBlock -> {
                    if (block.caption.isNotBlank()) {
                        attemptedAny = true
                        val tr = translateLongText(block.caption, targetLang)
                        if (!tr.isNullOrBlank()) {
                            captionMap[idx] = tr
                            anyNetworkSuccess = true
                        }
                    }
                }
                is TodayStoryBlock.QuoteBlock -> {
                    val plainQ = HtmlCompat.fromHtml(block.text, HtmlCompat.FROM_HTML_MODE_COMPACT).toString().trim()
                    if (plainQ.isNotBlank()) {
                        attemptedAny = true
                        val trQ = translateLongText(plainQ, targetLang)?.also { anyNetworkSuccess = true } ?: plainQ
                        val trAttr = if (block.attribution.isNotBlank()) {
                            translateChunk(block.attribution, targetLang)?.also { anyNetworkSuccess = true } ?: block.attribution
                        } else ""
                        quoteMap[idx] = trQ to trAttr
                    }
                }
                else -> Unit
            }
        }
        when {
            !attemptedAny -> StoryTranslateOutcome.NoText
            !anyNetworkSuccess -> StoryTranslateOutcome.Failed
            else -> StoryTranslateOutcome.Success(
                TranslatedStorySnapshot(translatedTitle, translatedSubtitle, paragraphMap, captionMap, quoteMap)
            )
        }
    } catch (ce: CancellationException) {
        throw ce
    } catch (_: Throwable) {
        StoryTranslateOutcome.Failed
    }
}

private fun translateLongText(text: String, targetLang: String): String? {
    if (text.length <= 1200) return translateChunk(text, targetLang)
    val chunks = ArrayList<String>()
    var start = 0
    while (start < text.length) {
        val end = (start + 1150).coerceAtMost(text.length)
        val splitAt = if (end < text.length) {
            text.lastIndexOf(' ', end).takeIf { it > start + 400 } ?: end
        } else {
            end
        }
        chunks += text.substring(start, splitAt).trim()
        start = splitAt
    }
    val translated = chunks.mapNotNull { chunk ->
        if (chunk.isBlank()) "" else translateChunk(chunk, targetLang)
    }
    return if (translated.size == chunks.size) translated.joinToString(" ") else null
}

private fun translateChunk(text: String, targetLang: String): String? {
    return runCatching {
        val encoded = URLEncoder.encode(text, "UTF-8")
        val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=${targetLang}&dt=t&q=$encoded"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36")
            .get()
            .build()
        NetworkModule.fastOkHttpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body.string()
            if (body.isBlank()) return null
            val root = JsonParser.parseString(body).asJsonArray
            val sentences = root.get(0)?.asJsonArray ?: return null
            buildString {
                for (el in sentences) {
                    val part = el.asJsonArray.get(0)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                    append(part)
                }
            }.trim().takeIf { it.isNotBlank() }
        }
    }.getOrNull()
}

private fun parseStoryRichText(rawHtml: String): AnnotatedString {
    val spanned = HtmlCompat.fromHtml(rawHtml, HtmlCompat.FROM_HTML_MODE_COMPACT)
    val plain = spanned.toString().trim()
    return buildAnnotatedString {
        append(plain)
        val styleSpans = spanned.getSpans(0, spanned.length, android.text.style.StyleSpan::class.java)
        for (span in styleSpans) {
            val start = spanned.getSpanStart(span).coerceIn(0, plain.length)
            val end = spanned.getSpanEnd(span).coerceIn(start, plain.length)
            if (start < end) {
                when (span.style) {
                    android.graphics.Typeface.BOLD -> addStyle(SpanStyle(fontWeight = FontWeight.Bold), start, end)
                    android.graphics.Typeface.ITALIC -> addStyle(SpanStyle(fontStyle = FontStyle.Italic), start, end)
                    android.graphics.Typeface.BOLD_ITALIC -> addStyle(
                        SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic),
                        start,
                        end
                    )
                }
            }
        }
    }
}
