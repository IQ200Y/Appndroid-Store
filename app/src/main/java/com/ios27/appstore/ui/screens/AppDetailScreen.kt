package com.ios27.appstore.ui.screens

import com.ios27.appstore.data.download.DownloadEtaFormatter
import com.ios27.appstore.data.download.DownloadEtaRegistry
import com.ios27.appstore.data.settings.SettingsRepository
import com.ios27.appstore.installer.root.InstallManager
import com.ios27.appstore.installer.root.InstallPhase
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AccountBox
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.ReportProblem
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.TabletAndroid
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import coil.size.Size
import com.ios27.appstore.R
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.cleanDisplayName
import com.ios27.appstore.data.model.formatAppRowSubtitle
import com.ios27.appstore.data.model.rawPlayImageUrl
import com.ios27.appstore.data.network.NetworkMonitor
import com.ios27.appstore.data.remote.ExternalStoreLinkResolver
import com.ios27.appstore.data.repository.AppDetailRepository
import com.ios27.appstore.data.repository.AppRepository
import com.ios27.appstore.data.repository.TranslationRepository
import com.ios27.appstore.data.settings.AppLanguageManager
import com.ios27.appstore.data.settings.AppVisibilityManager
import com.ios27.appstore.data.settings.CategoryLocalizer
import com.ios27.appstore.data.settings.DownloadSourceId
import com.ios27.appstore.data.settings.ExternalStoreTarget
import com.ios27.appstore.data.settings.GlassSurfaceStyle
import com.ios27.appstore.data.settings.LocalBatterySaverState
import com.ios27.appstore.data.settings.MirrorProbeResult
import com.ios27.appstore.data.settings.StoreCopyLocalizer
import com.ios27.appstore.data.video.isDirectMediaUrl
import com.ios27.appstore.ui.components.GetButton
import com.ios27.appstore.ui.components.AppOriginWarningText
import com.ios27.appstore.ui.components.IosActionButtonVariant
import com.ios27.appstore.ui.components.IosAppActionButton
import com.ios27.appstore.ui.components.rememberAppHasPendingUpdate
import com.ios27.appstore.ui.components.rememberAppOriginWarning
import com.ios27.appstore.ui.components.IosLiquidGlassCircleButton
import com.ios27.appstore.ui.components.IosLiquidGlassMorphMenu
import com.ios27.appstore.ui.components.IosMorphMenuAnchor
import com.ios27.appstore.ui.components.IosProgressiveStatusBarBlur
import com.ios27.appstore.ui.components.IosShimmerBox
import com.ios27.appstore.ui.components.IosShimmerGroup
import com.ios27.appstore.ui.components.LocalTabletChromeState
import com.ios27.appstore.ui.components.MorphMenuAlignment
import com.ios27.appstore.ui.components.OfflineStateView
import com.ios27.appstore.ui.components.PromoVideoPlayer
import com.ios27.appstore.ui.components.PromoVideoSession
import com.ios27.appstore.ui.components.PromoVideoSurfaceOwner
import com.ios27.appstore.ui.components.SharedKeys
import com.ios27.appstore.ui.components.SquircleAppIcon
import com.ios27.appstore.ui.components.appContextClickable
import com.ios27.appstore.ui.components.formatCount
import com.ios27.appstore.ui.components.morphMenuAnchor
import com.ios27.appstore.ui.components.openPlayListing
import com.ios27.appstore.ui.components.pressScale
import com.ios27.appstore.ui.components.rememberIosMorphMenuAnchor
import com.ios27.appstore.ui.components.rememberPromoVideoSession
import com.ios27.appstore.ui.components.sharedAppElement
import com.ios27.appstore.ui.theme.IosFontFamily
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
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.highlight.HighlightStyle
import com.kyant.backdrop.shadow.Shadow
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@Immutable
internal data class DetailPalette(
    val isDark: Boolean,
    val background: Color,
    val secondarySurface: Color,
    val elevatedCardSurface: Color,
    val hairline: Color,
    val primaryText: Color,
    val secondaryText: Color,
    val tertiaryText: Color,
    val statValueText: Color,
    val blue: Color,
    val starOrange: Color
)

@Composable
internal fun rememberDetailPalette(): DetailPalette {
    val isDark = LocalAppColors.current.isDark
    return remember(isDark) {
        if (isDark) {
            DetailPalette(
                isDark = true,
                background = Color(0xFF000000),
                secondarySurface = Color(0xFF1C1C1E),
                elevatedCardSurface = Color(0xFF1C1C1E),
                hairline = Color(0xFF2C2C2E),
                primaryText = Color(0xFFFFFFFF),
                secondaryText = Color(0xFF98989D),
                tertiaryText = Color(0xFF636366),
                statValueText = Color(0xFFAEAEB2),
                blue = Color(0xFF0A84FF),
                starOrange = Color(0xFFFF9500)
            )
        } else {
            DetailPalette(
                isDark = false,
                background = Color(0xFFFFFFFF),
                secondarySurface = Color(0xFFF2F2F7),
                elevatedCardSurface = Color(0xFFFFFFFF),
                hairline = Color(0xFFE5E5EA),
                primaryText = Color(0xFF000000),
                secondaryText = Color(0xFF86868B),
                tertiaryText = Color(0xFFAEAEB2),
                statValueText = Color(0xFF6E6E73),
                blue = Color(0xFF007AFF),
                starOrange = Color(0xFFFF9500)
            )
        }
    }
}

private val HERO_ICON_SHAPE = RoundedCornerShape(26.dp)
private val STICKY_ICON_SHAPE = RoundedCornerShape(8.dp)
private val PRIVACY_CARD_SHAPE = RoundedCornerShape(18.dp)
private val TAG_CHIP_SHAPE = RoundedCornerShape(10.dp)
private val PREVIEW_CARD_SHAPE = RoundedCornerShape(20.dp)

/**
 * Full iOS 27 App Store product page replica powered by [AppDetailViewModel].
 */
@Composable
fun AppDetailScreen(
    packageName: String,
    repository: AppRepository,
    onBack: () -> Unit,
    onOpenDeveloper: (String) -> Unit = {},
    onOpenApp: (AppInfo) -> Unit = {},
    onOpenShelf: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val view = LocalView.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val palette = rememberDetailPalette()

    val viewModel: AppDetailViewModel = viewModel(
        key = "detail:$packageName",
        factory = remember(packageName, repository, context) {
            AppDetailViewModel.provideFactory(packageName, repository, context)
        }
    )
    val uiState by viewModel.uiState.collectAsState()
    val isOnline by NetworkMonitor.isOnline.collectAsState()
    val visibility by AppVisibilityManager.state.collectAsState()
    val failedScreenshotUrls by viewModel.failedScreenshotUrls.collectAsState()
    val reviewTranslations by viewModel.reviewTranslations.collectAsState()
    val preferredTranslateLangCode by viewModel.preferredTranslateLangCode.collectAsState()
    val favoriteTranslateLangCodes by viewModel.favoriteTranslateLangCodes.collectAsState()
    val showGoToPlayButton by viewModel.showGoToPlayButton.collectAsState()
    val externalStoreTarget by viewModel.externalStoreTarget.collectAsState()
    val isAuroraInstalled by produceState(
        initialValue = true,
        context,
        externalStoreTarget
    ) {
        value = if (externalStoreTarget == ExternalStoreTarget.AURORA_STORE) {
            withContext(Dispatchers.IO) {
                ExternalStoreLinkResolver.findInstalledAuroraPackage(context) != null
            }
        } else {
            true
        }
    }
    val showAppMirrorSelector by viewModel.showAppMirrorSelector.collectAsState()
    val showVersionsButton by viewModel.showVersionsButton.collectAsState()
    val selectedMirrorOverride by viewModel.selectedMirrorOverride.collectAsState()
    val mirrorProbes by viewModel.mirrorProbes.collectAsState()
    val isProbingMirrors by viewModel.isProbingMirrors.collectAsState()
    var showArchiveWarningPopup by remember(packageName) { mutableStateOf(false) }

    val visibleScreenshots = remember(uiState.screenshots, failedScreenshotUrls) {
        uiState.screenshots
            .filterNot { it.url in failedScreenshotUrls }
            .distinctBy { it.url }
    }
    val hasPromoVideo = uiState.promoVideo != null
    val showPreviewSection = !uiState.screenshotsLoaded || visibleScreenshots.isNotEmpty() || hasPromoVideo

    val layout = LocalAppWindowLayout.current
    val tabletChromeState = LocalTabletChromeState.current
    val glassConfig = LocalLiquidGlassConfig.current
    val listState = key(packageName) { rememberLazyListState() }
    val detailBackdrop = rememberLayerBackdrop()
    val detailHaze = rememberHazeState()

    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val heroThresholdPx = with(density) { (statusBarTop + 56.dp).toPx() }
    var lightboxInitialIndex by remember { mutableStateOf<Int?>(null) }
    var showAllReviews by remember { mutableStateOf(false) }
    var showPrivacyModal by remember { mutableStateOf(false) }
    var showMirrorPicker by remember(packageName) { mutableStateOf(false) }
    var showVersionsPopup by remember(packageName) { mutableStateOf(false) }
    var inlineVideoEmbedFailed by remember(packageName) { mutableStateOf(false) }
    val disableVideoAutoplayForSession = LocalBatterySaverState.current.shouldDisableVideoAutoplay
    val videoSession = uiState.promoVideo?.let { promo ->
        rememberPromoVideoSession(
            videoUrl = promo.videoUrl,
            youtubeVideoIdHint = sanitizeYouTubeVideoId(promo.youtubeVideoId)
        )
    }

    val isLightboxOpen = lightboxInitialIndex != null
    val isFullScreenDetailOverlayOpen = showAllReviews || isLightboxOpen

    val showAppPageBanners by viewModel.showAppPageBanners.collectAsState()
    val configuration = LocalConfiguration.current
    val isCompactPhoneLandscape = !layout.isTablet &&
        configuration.screenWidthDp > configuration.screenHeightDp &&
        configuration.screenHeightDp < 500
    val heroBannerUrl = remember(showAppPageBanners, isCompactPhoneLandscape, uiState.heroBannerUrl, packageName) {
        if (!showAppPageBanners || isCompactPhoneLandscape) {
            null
        } else {
            uiState.heroBannerUrl?.trim()?.takeIf { it.isNotBlank() }
                ?: AppDetailRepository.peekCachedHeroBannerUrl(packageName)
        }
    }
    val hadBannerUrlOnEntry = remember(packageName, showAppPageBanners, isCompactPhoneLandscape) {
        !heroBannerUrl.isNullOrBlank()
    }
    var bannerValidated by remember(heroBannerUrl) { mutableStateOf(false) }
    var bannerRejected by remember(heroBannerUrl) { mutableStateOf(false) }
    var bannerDecodedAspect by remember(heroBannerUrl) { androidx.compose.runtime.mutableFloatStateOf(2.048f) }
    var allowColdBannerReveal by remember(packageName) { mutableStateOf(false) }
    val bannerPainter = if (heroBannerUrl != null && !bannerRejected) {
        rememberAsyncImagePainter(
            model = remember(heroBannerUrl, context) {
                ImageRequest.Builder(context)
                    .data(heroBannerUrl)
                    .size(1440, 810)
                    .scale(coil.size.Scale.FIT)
                    .precision(coil.size.Precision.INEXACT)
                    .crossfade(220)
                    .build()
            }
        )
    } else {
        null
    }
    val bannerPainterState = bannerPainter?.state
    LaunchedEffect(heroBannerUrl, bannerPainterState) {
        when (bannerPainterState) {
            is AsyncImagePainter.State.Success -> {
                val d = bannerPainterState.result.drawable
                val w = d.intrinsicWidth
                val h = d.intrinsicHeight
                if (w >= 600 && h > 0 && w.toFloat() > h.toFloat() * 1.3f) {
                    bannerDecodedAspect = (w.toFloat() / h.toFloat()).coerceIn(1.35f, 2.4f)
                    bannerValidated = true
                    if (!hadBannerUrlOnEntry &&
                        listState.firstVisibleItemIndex == 0 &&
                        listState.firstVisibleItemScrollOffset < 40
                    ) {
                        allowColdBannerReveal = true
                    }
                } else {
                    bannerRejected = true
                }
            }
            is AsyncImagePainter.State.Error -> {
                bannerRejected = true
            }
            else -> Unit
        }
    }
    // Instant slot reservation when bannerUrl is already known on entry (zero layout jump);
    // graceful AnimatedVisibility reveal when cold-discovered while still at the top of the page.
    val showHeroBanner = heroBannerUrl != null &&
        !bannerRejected &&
        !uiState.isNotFound &&
        (hadBannerUrlOnEntry || (bannerValidated && allowColdBannerReveal))
    val isEdgeToEdgeBanner = showHeroBanner && !layout.isTablet
    val showStickyMiniHeader by remember(listState, heroThresholdPx, packageName) {
        derivedStateOf {
            val layoutInfo = listState.layoutInfo
            val visibleItems = layoutInfo.visibleItemsInfo
            if (visibleItems.isEmpty() || layoutInfo.totalItemsCount == 0) {
                false
            } else if (listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0) {
                false
            } else {
                val headerItem = visibleItems.firstOrNull { it.key == "detail-hero" }
                when {
                    listState.firstVisibleItemIndex > 1 -> true
                    headerItem != null -> (headerItem.offset + headerItem.size) <= heroThresholdPx
                    else -> false
                }
            }
        }
    }

    LaunchedEffect(
        tabletChromeState,
        layout.isTablet,
        layout.isDualTabPane,
        packageName,
        uiState.appInfo,
        uiState.title,
        uiState.iconUrl,
        selectedMirrorOverride,
        showStickyMiniHeader,
        isFullScreenDetailOverlayOpen,
        showAllReviews
    ) {
        if (tabletChromeState == null || layout.isDualTabPane) return@LaunchedEffect
        tabletChromeState.detailPackageName = packageName
        tabletChromeState.detailIsOverlayActive = isFullScreenDetailOverlayOpen
        tabletChromeState.onDetailShare = {
            shareAppListing(
                context = context,
                packageName = packageName,
                appTitle = uiState.title.ifBlank { uiState.appInfo.name }
            )
        }
        tabletChromeState.onDetailBackOverride = if (showAllReviews) {
            { showAllReviews = false }
        } else {
            null
        }
        if (layout.isTablet) {
            tabletChromeState.detailAppInfo = uiState.appInfo
            tabletChromeState.detailTitle = uiState.title.ifBlank { uiState.appInfo.name }
            tabletChromeState.detailIconUrl = uiState.iconUrl ?: uiState.appInfo.iconUrl
            tabletChromeState.detailForcedMirror = selectedMirrorOverride
            tabletChromeState.detailHeaderScrolledOut = showStickyMiniHeader
            tabletChromeState.onDetailScrollToTop = {
                scope.launch { listState.animateScrollToItem(0) }
            }
        }
    }
    DisposableEffect(tabletChromeState, packageName, layout.isDualTabPane) {
        onDispose {
            if (!layout.isDualTabPane) {
                tabletChromeState?.clearDetailBinding(packageName)
            }
        }
    }

    val hasWhatsNew = uiState.whatsNewChangelog.isNotBlank()
    val hasEditorsNote = !uiState.editorialNote.isNullOrBlank()
    val hasRealStatsStrip = (uiState.rating > 0f && uiState.ratingCount > 0L) ||
        uiState.ageRating.isNotBlank() ||
        uiState.chartRank in 1..100 ||
        uiState.downloadsFormatted.isNotBlank() ||
        uiState.developerName.isNotBlank() ||
        uiState.primaryLanguageCode.isNotBlank() ||
        uiState.sizeBytes > 0L
    val showRatingsSection = uiState.isGooglePlaySource ||
        uiState.reviews.isNotEmpty() ||
        uiState.ratingCount > 0L ||
        !uiState.developerWebsiteUrl.isNullOrBlank() ||
        !uiState.developerEmail.isNullOrBlank()
    val hasRealPrivacy = uiState.privacySections.isNotEmpty() || !uiState.privacyPolicyUrl.isNullOrBlank()
    val requiredMinApi = remember(uiState.minSdkVersion, uiState.minAndroidVersion) {
        uiState.minSdkVersion?.takeIf { it > 0 }
            ?: if (uiState.minAndroidVersion.isNotBlank()) {
                com.ios27.appstore.installer.root.ApkCompatibilityValidator.parseMinAndroidApiFromText(
                    "Android ${uiState.minAndroidVersion}"
                )
            } else {
                null
            }
    }
    val isIncompatibleAndroid = uiState.compatibilityState == AppCompatibilityState.INCOMPATIBLE ||
        (requiredMinApi != null && requiredMinApi > Build.VERSION.SDK_INT)
    val ratingsItemIndex = 1 +
        1 +
        (if (hasRealStatsStrip) 1 else 0) +
        (if (isIncompatibleAndroid) 1 else 0) +
        (if (hasWhatsNew) 1 else 0) +
        (if (showPreviewSection) 1 else 0) +
        1 +
        (if (hasEditorsNote) 1 else 0)
    val infoItemIndex = ratingsItemIndex +
        (if (showRatingsSection) 1 else 0) +
        (if (hasRealPrivacy) 1 else 0)

    val isPreviewSectionVisible by remember(listState, isLightboxOpen, showAllReviews) {
        derivedStateOf {
            !isLightboxOpen && !showAllReviews &&
                listState.layoutInfo.visibleItemsInfo.any { it.key == "detail-preview" }
        }
    }

    LaunchedEffect(palette.isDark) {
        val window = view.context.findDetailActivity()?.window ?: return@LaunchedEffect
        WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !palette.isDark
    }

    val detailContent: @Composable () -> Unit = {
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize()
        ) {
        val contentPaneWidth = maxWidth
        val contentPaneHeight = maxHeight
        val isBottomNavVisible = !layout.useTopFloatingNavBar && !layout.useSideFloatingNavBar
        val detailBottomPad = if (isBottomNavVisible) {
            navBarBottom + 104.dp
        } else {
            navBarBottom + 24.dp
        }
        val standardTopPad = statusBarTop + if (layout.isTablet) layout.pushedScreenTopClearance + 12.dp else 60.dp

        // Trigger offscreen pre-validation of the candidate banner without reserving empty space
        // until intrinsic dimensions pass the landscape & resolution gate (width >= 600, w > h * 1.3f).
        if (bannerPainter != null && !showHeroBanner && !bannerRejected) {
            Image(
                painter = bannerPainter,
                contentDescription = null,
                modifier = Modifier
                    .size(1.dp)
                    .graphicsLayer { alpha = 0f }
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (isLightboxOpen) {
                        Modifier
                            .then(
                                if (!layout.isTablet && glassConfig.needsButtonsLiveBackdrop) {
                                    Modifier.layerBackdrop(detailBackdrop)
                                } else {
                                    Modifier
                                }
                            )
                            .blur(22.dp)
                    } else {
                        Modifier
                    }
                )
        ) {
            if (!isOnline) {
                OfflineStateView(
                    onRetry = { viewModel.refresh(clearStaleContent = true) },
                    topClearance = standardTopPad,
                    bottomClearance = detailBottomPad,
                    modifier = Modifier.background(palette.background)
                )
            } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (!showAllReviews && glassConfig.cardsAndToolbarsBlurEnabled) {
                            Modifier.hazeSource(detailHaze)
                        } else {
                            Modifier
                        }
                    )
                    .then(
                        if (!layout.isTablet &&
                            !showAllReviews &&
                            !isLightboxOpen &&
                            glassConfig.needsButtonsLiveBackdrop
                        ) {
                            Modifier.layerBackdrop(detailBackdrop)
                        } else {
                            Modifier
                        }
                    )
                    .background(palette.background),
                contentPadding = PaddingValues(
                    top = 0.dp,
                    bottom = detailBottomPad
                )
            ) {
                when {
                    uiState.isInitialLoading && uiState.title.isBlank() -> {
                        item(key = "detail-skeleton", contentType = "detail-skeleton") {
                            TabletCenteredContainer(maxWidth = layout.detailMaxContentWidth) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Spacer(modifier = Modifier.height(standardTopPad))
                                    DetailLoadingSkeleton(palette = palette)
                                }
                            }
                        }
                    }

                    uiState.isNotFound -> {
                        item(key = "detail-not-found", contentType = "detail-not-found") {
                            TabletCenteredContainer(maxWidth = layout.detailMaxContentWidth) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Spacer(modifier = Modifier.height(standardTopPad))
                                    DetailNotFoundState(
                                        packageName = packageName,
                                        palette = palette,
                                        onRetry = { viewModel.refresh() },
                                        onOpenPlay = { openPlayListing(context, packageName) }
                                    )
                                }
                            }
                        }
                    }

                    else -> {
                        // 1b. Permanent non-zero index-0 anchor slot — prevents Compose scroll-anchor
                        // jump when heroBannerUrl resolves asynchronously while sitting at y = 0.
                        item(key = "detail-hero-top-slot", contentType = "detail-hero-top-slot") {
                            when {
                                showHeroBanner && bannerPainter != null && !layout.isTablet -> {
                                    DetailHeroBanner(
                                        painter = bannerPainter,
                                        isDecodedValid = bannerValidated,
                                        decodedAspect = bannerDecodedAspect,
                                        contentDescription = uiState.title.ifBlank { uiState.appInfo.name },
                                        contentWidth = contentPaneWidth,
                                        maxViewportHeight = contentPaneHeight,
                                        statusBarTop = statusBarTop,
                                        isTablet = false,
                                        tabletMaxContentWidth = layout.detailMaxContentWidth,
                                        listState = listState,
                                        palette = palette
                                    )
                                }
                                showHeroBanner && bannerPainter != null && layout.isTablet -> {
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        Spacer(modifier = Modifier.height(standardTopPad))
                                        DetailHeroBanner(
                                            painter = bannerPainter,
                                            isDecodedValid = bannerValidated,
                                            decodedAspect = bannerDecodedAspect,
                                            contentDescription = uiState.title.ifBlank { uiState.appInfo.name },
                                            contentWidth = contentPaneWidth,
                                            maxViewportHeight = contentPaneHeight,
                                            statusBarTop = statusBarTop,
                                            isTablet = true,
                                            tabletMaxContentWidth = layout.detailMaxContentWidth,
                                            listState = listState,
                                            palette = palette
                                        )
                                    }
                                }
                                else -> {
                                    Spacer(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(standardTopPad)
                                    )
                                }
                            }
                        }

                        // 2. Hero Header
                        item(key = "detail-hero", contentType = "detail-hero") {
                            TabletCenteredContainer(maxWidth = layout.detailMaxContentWidth) {
                                DetailHeroHeader(
                                    uiState = uiState,
                                    palette = palette,
                                    selectedMirrorOverride = selectedMirrorOverride,
                                    showAppMirrorSelector = showAppMirrorSelector,
                                    showGoToPlayButton = showGoToPlayButton,
                                    externalStoreTarget = externalStoreTarget,
                                    isAuroraInstalled = isAuroraInstalled,
                                    showVersionsButton = showVersionsButton,
                                    showMirrorPicker = showMirrorPicker,
                                    mirrorProbes = mirrorProbes,
                                    isProbingMirrors = isProbingMirrors,
                                    onOpenMirrorPicker = {
                                        showMirrorPicker = true
                                        viewModel.probeMirrors()
                                    },
                                    onSelectMirror = viewModel::selectMirror,
                                    onRefreshMirrorProbes = { viewModel.probeMirrors(forceRefresh = true) },
                                    onDismissMirrorPicker = { showMirrorPicker = false },
                                    onOpenPlayStore = {
                                        scope.launch {
                                            ExternalStoreLinkResolver.resolveAndLaunch(
                                                context = context,
                                                target = externalStoreTarget,
                                                packageName = packageName,
                                                appName = uiState.title.ifBlank { uiState.appInfo.name },
                                                cachedApkUrl = uiState.appInfo.apkUrl
                                            )
                                        }
                                    },
                                    onShare = {
                                        shareAppListing(
                                            context = context,
                                            packageName = packageName,
                                            appTitle = uiState.title.ifBlank { uiState.appInfo.name }
                                        )
                                    },
                                    showArchiveWarningPopup = showArchiveWarningPopup,
                                    onRequestArchiveDownload = {
                                        showArchiveWarningPopup = true
                                    },
                                    onDismissArchiveWarning = {
                                        showArchiveWarningPopup = false
                                    },
                                    onConfirmArchiveDownload = {
                                        showArchiveWarningPopup = false
                                        com.ios27.appstore.installer.root.InstallerEngine.startDownload(
                                            uiState.appInfo,
                                            forcedSource = selectedMirrorOverride
                                        )
                                    },
                                    hasHeroBannerAbove = isEdgeToEdgeBanner,
                                    showVersionsPopup = showVersionsPopup,
                                    onVersionsPopupChanged = { showVersionsPopup = it }
                                )
                            }
                        }

                        // 2b. Non-intrusive Android compatibility warning banner
                        if (isIncompatibleAndroid && requiredMinApi != null) {
                            item(key = "detail-incompat-banner", contentType = "detail-incompat-banner") {
                                TabletCenteredContainer(maxWidth = layout.detailMaxContentWidth) {
                                    val requiredVer = com.ios27.appstore.installer.root.ApkCompatibilityValidator
                                        .apiLevelToAndroidVersion(requiredMinApi)
                                    val currentVer = Build.VERSION.RELEASE?.takeIf { it.isNotBlank() }
                                        ?: com.ios27.appstore.installer.root.ApkCompatibilityValidator
                                            .apiLevelToAndroidVersion(Build.VERSION.SDK_INT)
                                    val bannerBg = if (palette.isDark) {
                                        Color(0xFF3A2412)
                                    } else {
                                        Color(0xFFFFF4E5)
                                    }
                                    val bannerTint = if (palette.isDark) {
                                        Color(0xFFFFB74D)
                                    } else {
                                        Color(0xFFB45309)
                                    }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 20.dp, vertical = 6.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(bannerBg)
                                            .border(
                                                width = 0.75.dp,
                                                color = bannerTint.copy(alpha = 0.35f),
                                                shape = RoundedCornerShape(14.dp)
                                            )
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.ReportProblem,
                                            contentDescription = null,
                                            tint = bannerTint,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = stringResource(
                                                R.string.detail_incompatible_android_banner_fmt,
                                                requiredVer,
                                                currentVer
                                            ),
                                            color = bannerTint,
                                            fontSize = 13.sp,
                                            lineHeight = 18.sp,
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                        }

                        // 3. Horizontal Scrollable Metadata Stats Strip (only when real stats exist)
                        if (hasRealStatsStrip) {
                            item(key = "detail-stats", contentType = "detail-stats") {
                                TabletCenteredContainer(maxWidth = layout.detailMaxContentWidth) {
                                    DetailMetadataStatsStrip(
                                        uiState = uiState,
                                        palette = palette,
                                        onRatingsClick = {
                                            if (showRatingsSection) {
                                                scope.launch { listState.animateScrollToItem(ratingsItemIndex) }
                                            }
                                        },
                                        onSizeClick = {
                                            scope.launch { listState.animateScrollToItem(infoItemIndex) }
                                        },
                                        onOpenDeveloper = onOpenDeveloper,
                                        onOpenShelf = onOpenShelf
                                    )
                                }
                            }
                        }

                        // 4. What's New (only when changelog is non-blank)
                        if (hasWhatsNew) {
                            item(key = "detail-whats-new", contentType = "detail-whats-new") {
                                TabletCenteredContainer(maxWidth = layout.detailMaxContentWidth) {
                                    DetailWhatsNewSection(
                                        uiState = uiState,
                                        preferredLangCode = preferredTranslateLangCode,
                                        favoriteLangCodes = favoriteTranslateLangCodes,
                                        onSelectLanguage = { code ->
                                            viewModel.selectPreferredTranslateLanguage(
                                                code = code,
                                                translateReviewNow = null
                                            )
                                        },
                                        onToggleFavoriteLanguage = viewModel::toggleFavoriteTranslateLanguage,
                                        palette = palette
                                    )
                                }
                            }
                        }

                        // 5. Preview Video & Screenshot Gallery
                        if (showPreviewSection) {
                            item(key = "detail-preview", contentType = "detail-preview") {
                                TabletCenteredContainer(maxWidth = layout.detailMaxContentWidth) {
                                    DetailPreviewGallerySection(
                                        packageName = packageName,
                                        promoVideo = uiState.promoVideo,
                                        videoSession = videoSession,
                                        screenshots = visibleScreenshots,
                                        screenshotsLoaded = uiState.screenshotsLoaded,
                                        fallbackThumbnailUrl = uiState.videoThumbnailUrl,
                                        isPreviewVisible = isPreviewSectionVisible,
                                        isLightboxOpen = isLightboxOpen,
                                        inlineVideoEmbedFailed = inlineVideoEmbedFailed,
                                        onInlineVideoEmbedFailed = { inlineVideoEmbedFailed = true },
                                        onReportDimensions = viewModel::reportScreenshotDimensions,
                                        onReportFailed = viewModel::reportScreenshotFailed,
                                        onOpenMediaAt = { idx ->
                                            if (idx == 0) {
                                                videoSession?.setSurfaceOwner(PromoVideoSurfaceOwner.FULLSCREEN)
                                            } else {
                                                videoSession?.setSurfaceOwner(PromoVideoSurfaceOwner.NONE)
                                            }
                                            lightboxInitialIndex = idx
                                        },
                                        palette = palette
                                    )
                                }
                            }
                        }

                        // 6. Description + Developer Row + Genre Chips
                        item(key = "detail-description", contentType = "detail-description") {
                            TabletCenteredContainer(maxWidth = layout.detailMaxContentWidth) {
                                DetailDescriptionAndDeveloperSection(
                                    uiState = uiState,
                                    preferredLangCode = preferredTranslateLangCode,
                                    favoriteLangCodes = favoriteTranslateLangCodes,
                                    onSelectLanguage = { code ->
                                        viewModel.selectPreferredTranslateLanguage(
                                            code = code,
                                            translateReviewNow = null
                                        )
                                    },
                                    onToggleFavoriteLanguage = viewModel::toggleFavoriteTranslateLanguage,
                                    palette = palette,
                                    onOpenDeveloper = onOpenDeveloper,
                                    onOpenShelf = onOpenShelf
                                )
                            }
                        }

                        // 7. Editors' Notes (only when non-blank)
                        if (hasEditorsNote) {
                            item(key = "detail-editors-notes", contentType = "detail-editors-notes") {
                                TabletCenteredContainer(maxWidth = layout.detailMaxContentWidth) {
                                    DetailEditorsNotesSection(
                                        note = uiState.editorialNote.orEmpty(),
                                        palette = palette
                                    )
                                }
                            }
                        }

                        // 8. Ratings & Reviews
                        if (showRatingsSection) {
                            item(key = "detail-ratings", contentType = "detail-ratings") {
                                TabletCenteredContainer(maxWidth = layout.detailMaxContentWidth) {
                                    DetailRatingsAndReviewsSection(
                                        uiState = uiState,
                                        reviewTranslations = reviewTranslations,
                                        preferredLangCode = preferredTranslateLangCode,
                                        favoriteLangCodes = favoriteTranslateLangCodes,
                                        palette = palette,
                                        onOpenAllReviews = { showAllReviews = true },
                                        onSetUserRating = { stars -> viewModel.setUserRating(stars) },
                                        onWriteReview = { openPlayListing(context, packageName) },
                                        onTranslateReview = viewModel::toggleReviewTranslation,
                                        onSelectLanguage = { review, code ->
                                            viewModel.selectPreferredTranslateLanguage(
                                                code = code,
                                                translateReviewNow = review
                                            )
                                        },
                                        onToggleFavoriteLanguage = viewModel::toggleFavoriteTranslateLanguage,
                                        onAppSupport = {
                                            openAppSupport(
                                                context = context,
                                                packageName = packageName,
                                                websiteUrl = uiState.developerWebsiteUrl,
                                                email = uiState.developerEmail
                                            )
                                        }
                                    )
                                }
                            }
                        }

                        // 9. App Privacy (ONLY when real Data Safety entries or real Privacy Policy URL exist)
                        if (hasRealPrivacy) {
                            item(key = "detail-privacy", contentType = "detail-privacy") {
                                TabletCenteredContainer(maxWidth = layout.detailMaxContentWidth) {
                                    DetailPrivacyAndAccessibilitySection(
                                        uiState = uiState,
                                        palette = palette,
                                        onOpenPrivacyModal = { showPrivacyModal = true },
                                        onOpenPrivacyPolicy = {
                                            val policyUrl = uiState.privacyPolicyUrl
                                            if (!policyUrl.isNullOrBlank()) {
                                                openExternalUrl(context, policyUrl)
                                            } else {
                                                showPrivacyModal = true
                                            }
                                        }
                                    )
                                }
                            }
                        }

                        // 10. Information Table
                        item(key = "detail-info", contentType = "detail-info") {
                            TabletCenteredContainer(maxWidth = layout.detailMaxContentWidth) {
                                DetailInformationSection(
                                    uiState = uiState,
                                    palette = palette,
                                    onOpenDeveloper = onOpenDeveloper,
                                    onOpenShelf = onOpenShelf,
                                    onOpenWebsite = { url -> openExternalUrl(context, url) },
                                    onOpenPrivacyPolicy = { url -> openExternalUrl(context, url) },
                                    onReportProblem = { openPlayListing(context, packageName) }
                                )
                            }
                        }

                        // 11a. More by <Developer>
                        val visibleMoreByDeveloper = visibility.filterDiscovery(uiState.moreByDeveloper)
                        if (visibleMoreByDeveloper.isNotEmpty()) {
                            item(key = "detail-more-dev", contentType = "detail-related-shelf") {
                                TabletCenteredContainer(maxWidth = layout.detailMaxContentWidth) {
                                    val devName = uiState.developerName.ifBlank { stringResource(R.string.detail_developer) }
                                    DetailRelatedAppsShelf(
                                        title = stringResource(R.string.detail_more_by, devName),
                                        apps = visibleMoreByDeveloper,
                                        adaptiveRowCount = when {
                                            visibleMoreByDeveloper.size <= 2 -> visibleMoreByDeveloper.size
                                            visibleMoreByDeveloper.size <= 4 -> 2
                                            else -> 3
                                        },
                                        showChevron = uiState.developerName.isNotBlank(),
                                        palette = palette,
                                        onHeaderClick = {
                                            if (uiState.developerName.isNotBlank()) {
                                                onOpenDeveloper(uiState.developerName)
                                            }
                                        },
                                        onAppClick = onOpenApp
                                    )
                                }
                            }
                        }

                        // 11b. You Might Also Like
                        val visibleYouMightAlsoLike = visibility.filterDiscovery(uiState.youMightAlsoLike)
                        if (visibleYouMightAlsoLike.isNotEmpty()) {
                            item(key = "detail-also-like", contentType = "detail-related-shelf") {
                                TabletCenteredContainer(maxWidth = layout.detailMaxContentWidth) {
                                    val seeAllFeedKey = uiState.youMightAlsoLikeFeedKey
                                        ?.takeIf { it.isNotBlank() }
                                    DetailRelatedAppsShelf(
                                        title = stringResource(R.string.detail_you_might_also_like),
                                        apps = visibleYouMightAlsoLike,
                                        adaptiveRowCount = 3,
                                        showChevron = seeAllFeedKey != null,
                                        palette = palette,
                                        onHeaderClick = {
                                            if (seeAllFeedKey != null) onOpenShelf(seeAllFeedKey)
                                        },
                                        onAppClick = onOpenApp
                                    )
                                }
                            }
                        }
                    }
                }
            }
            }

            val blurExtraHeight = if (layout.isTablet) 78.dp else 44.dp
            val blurBandHeightPx = with(density) { (statusBarTop + blurExtraHeight).toPx() }
            val computeBlurProgress: () -> Float = {
                if (!isEdgeToEdgeBanner) {
                    1f
                } else if (listState.firstVisibleItemIndex >= 1) {
                    1f
                } else {
                    val bannerItem = listState.layoutInfo.visibleItemsInfo
                        .firstOrNull { it.key == "detail-hero-top-slot" }
                    if (bannerItem == null) {
                        0f
                    } else {
                        val bannerBottomPx = (bannerItem.offset + bannerItem.size).toFloat()
                        ((blurBandHeightPx - bannerBottomPx) / blurBandHeightPx.coerceAtLeast(1f))
                            .coerceIn(0f, 1f)
                    }
                }
            }
            val showProgressiveBlur by remember(listState, isEdgeToEdgeBanner, blurBandHeightPx) {
                derivedStateOf { !isEdgeToEdgeBanner || computeBlurProgress() > 0.005f }
            }
            if (!showAllReviews && showProgressiveBlur) {
                // Progressive status-bar Haze blur directly behind the sticky floating top bar
                IosProgressiveStatusBarBlur(
                    hazeState = detailHaze,
                    extraHeightBelowStatusBar = blurExtraHeight,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .graphicsLayer {
                            alpha = if (!isEdgeToEdgeBanner) 1f else computeBlurProgress()
                        }
                )
            }

            // 1. Sticky Floating Top Bar (phone only — tablet uses top floating Liquid Glass bar)
            if (!layout.isTablet) {
                key(packageName) {
                    StickyDetailTopBar(
                        uiState = uiState,
                        showStickyMiniHeader = showStickyMiniHeader,
                        forcedMirror = selectedMirrorOverride,
                        backdrop = detailBackdrop,
                        isBackdropActive = !showAllReviews && !isLightboxOpen,
                        palette = palette,
                        contentWidth = contentPaneWidth,
                        onBack = onBack,
                        onShare = {
                            shareAppListing(
                                context = context,
                                packageName = packageName,
                                appTitle = uiState.title.ifBlank { uiState.appInfo.name }
                            )
                        },
                        onScrollToTop = {
                            scope.launch { listState.animateScrollToItem(0) }
                        },
                        modifier = Modifier.align(Alignment.TopCenter)
                    )
                }
            }
        }

        val reviewsBackdrop = if (showAllReviews) rememberLayerBackdrop() else null
        if (showAllReviews && reviewsBackdrop != null) {
            RatingsReviewsScreen(
                uiState = uiState,
                reviewTranslations = reviewTranslations,
                preferredLangCode = preferredTranslateLangCode,
                favoriteLangCodes = favoriteTranslateLangCodes,
                palette = palette,
                onBack = { showAllReviews = false },
                onWriteReview = {
                    showAllReviews = false
                    openPlayListing(context, packageName)
                },
                onLoadMoreReviews = viewModel::loadMoreReviews,
                onTranslateReview = viewModel::toggleReviewTranslation,
                onSelectLanguage = { review, code ->
                    viewModel.selectPreferredTranslateLanguage(
                        code = code,
                        translateReviewNow = review
                    )
                },
                onToggleFavoriteLanguage = viewModel::toggleFavoriteTranslateLanguage,
                backdrop = reviewsBackdrop
            )
        }

        lightboxInitialIndex?.let { initialIndex ->
            MediaPreviewLightbox(
                promoVideo = uiState.promoVideo,
                screenshots = visibleScreenshots,
                initialIndex = initialIndex,
                blurredBackdrop = if (layout.isTablet) null else detailBackdrop,
                initialVideoEmbedFailed = inlineVideoEmbedFailed,
                onVideoEmbedFailed = { inlineVideoEmbedFailed = true },
                onReportScreenshotDimensions = viewModel::reportScreenshotDimensions,
                onReportScreenshotFailed = viewModel::reportScreenshotFailed,
                videoSession = videoSession,
                onDismiss = {
                    if (!disableVideoAutoplayForSession) {
                        videoSession?.setSurfaceOwner(PromoVideoSurfaceOwner.INLINE)
                    } else {
                        videoSession?.setSurfaceOwner(PromoVideoSurfaceOwner.NONE)
                    }
                    lightboxInitialIndex = null
                }
            )
        }

        PrivacyDetailsModalSheet(
            expanded = showPrivacyModal,
            uiState = uiState,
            palette = palette,
            onDismiss = { showPrivacyModal = false },
            onOpenPolicy = { url ->
                showPrivacyModal = false
                openExternalUrl(context, url)
            }
        )
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
    ) {
        detailContent()
    }
}

/* ========================================================================== *
 * 1. Sticky Floating Top Bar
 * ========================================================================== */

@Composable
private fun DetailHeroBanner(
    painter: AsyncImagePainter,
    isDecodedValid: Boolean,
    decodedAspect: Float = 2.048f,
    contentDescription: String,
    contentWidth: Dp,
    maxViewportHeight: Dp,
    statusBarTop: Dp,
    isTablet: Boolean,
    tabletMaxContentWidth: Dp,
    listState: androidx.compose.foundation.lazy.LazyListState,
    palette: DetailPalette
) {
    if (isTablet) {
        val hPad = detailHorizontalPadding()
        val resolvedAspect = decodedAspect.coerceIn(1.9f, 2.25f)
        val cardShape = RoundedCornerShape(22.dp)
        TabletCenteredContainer(maxWidth = tabletMaxContentWidth) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = hPad, end = hPad, top = 6.dp, bottom = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                val cardWidth = maxWidth.coerceAtMost(720.dp)
                val cardHeight = (cardWidth / resolvedAspect).coerceAtMost(310.dp)
                Box(
                    modifier = Modifier
                        .width(cardWidth)
                        .height(cardHeight)
                        .clip(cardShape)
                        .background(if (isDecodedValid) palette.background else palette.secondarySurface)
                        .border(0.5.dp, palette.hairline, cardShape)
                ) {
                    Image(
                        painter = painter,
                        contentDescription = contentDescription,
                        contentScale = ContentScale.Crop,
                        alignment = Alignment.Center,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
        return
    }

    val naturalHeight = contentWidth / decodedAspect
    val rawHeight = naturalHeight.coerceIn(statusBarTop + 135.dp, statusBarTop + 195.dp)
    val viewportCap = maxViewportHeight * 0.40f
    val bannerHeight = minOf(rawHeight, viewportCap).coerceAtLeast(statusBarTop + 120.dp)

    val statusScrimBrush = remember {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0f to Color.Black.copy(alpha = 0.34f),
                1f to Color.Transparent
            )
        )
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(bannerHeight)
            .clip(RoundedCornerShape(0.dp))
            .background(if (isDecodedValid) palette.background else palette.secondarySurface)
    ) {
        // 120Hz GPU-only parallax inside graphicsLayer (zero per-frame recomposition).
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val scrollOffset = if (listState.firstVisibleItemIndex == 0) {
                        listState.firstVisibleItemScrollOffset.toFloat()
                    } else {
                        0f
                    }
                    translationY = scrollOffset * 0.35f
                }
        ) {
            Image(
                painter = painter,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                alignment = Alignment.Center,
                modifier = Modifier.fillMaxSize()
            )
        }

        // Top status-bar legibility scrim ONLY across statusBarTop + 28.dp.
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(statusBarTop + 28.dp)
                .background(statusScrimBrush)
        )
    }
}

@Composable
private fun StickyDetailTopBar(
    uiState: AppDetailUiState,
    showStickyMiniHeader: Boolean,
    forcedMirror: DownloadSourceId?,
    backdrop: Backdrop,
    isBackdropActive: Boolean,
    palette: DetailPalette,
    contentWidth: Dp,
    onBack: () -> Unit,
    onShare: () -> Unit,
    onScrollToTop: () -> Unit,
    modifier: Modifier = Modifier
) {
    val miniAlpha by animateFloatAsState(
        targetValue = if (showStickyMiniHeader) 1f else 0f,
        animationSpec = tween(durationMillis = 180),
        label = "detailMiniAlpha"
    )
    val miniScale by animateFloatAsState(
        targetValue = if (showStickyMiniHeader) 1f else 0.88f,
        animationSpec = spring(dampingRatio = 0.84f, stiffness = 500f),
        label = "detailMiniScale"
    )
    val shareAlpha = (1f - miniAlpha).coerceIn(0f, 1f)
    val horizontalPad = if (contentWidth >= 600.dp) 24.dp else 16.dp
    val glassCircleSurfaceColor = if (palette.isDark) {
        Color(0xFF1C1C1E).copy(alpha = 0.34f)
    } else {
        Color.White.copy(alpha = 0.28f)
    }

    val layout = LocalAppWindowLayout.current
    val useSideNavBar = layout.useSideFloatingNavBar
    val hideTopChromeForSideBar = useSideNavBar && !layout.isDualTabPane
    val isRtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    val isSideRailOnThisPane = !layout.isDualTabPane || layout.dualTabPaneSide == layout.sideNavBarEdge
    val startSideClearedForTopSideRail = useSideNavBar &&
        isSideRailOnThisPane &&
        layout.isDualTabPane &&
        layout.sideNavBarVerticalBias < 0.30f &&
        ((!isRtl && layout.sideNavBarEdge == com.ios27.appstore.data.settings.SideNavBarEdge.LEFT) ||
            (isRtl && layout.sideNavBarEdge == com.ios27.appstore.data.settings.SideNavBarEdge.RIGHT))
    val endSideClearedForTopSideRail = useSideNavBar &&
        isSideRailOnThisPane &&
        layout.sideNavBarVerticalBias < 0.30f &&
        ((!isRtl && layout.sideNavBarEdge == com.ios27.appstore.data.settings.SideNavBarEdge.RIGHT) ||
            (isRtl && layout.sideNavBarEdge == com.ios27.appstore.data.settings.SideNavBarEdge.LEFT))

    Box(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
            .padding(top = 8.dp, start = horizontalPad, end = horizontalPad)
            .height(44.dp)
    ) {
        if (!hideTopChromeForSideBar) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = if (startSideClearedForTopSideRail) 58.dp else 0.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                IosLiquidGlassCircleButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.common_back),
                    onClick = onBack,
                    backdrop = backdrop,
                    isActive = isBackdropActive,
                    size = 40.dp,
                    iconSize = 20.dp,
                    iconTint = palette.primaryText,
                    surfaceColor = glassCircleSurfaceColor
                )
            }
        }

        Box(
            modifier = Modifier.align(Alignment.Center),
            contentAlignment = Alignment.Center
        ) {
            if (showStickyMiniHeader || miniAlpha > 0.01f) {
                val iconUrl = uiState.iconUrl ?: uiState.appInfo.iconUrl
                val appTitle = uiState.title.ifBlank { uiState.appInfo.name }
                Box(
                    modifier = Modifier
                        .graphicsLayer {
                            alpha = miniAlpha
                            scaleX = miniScale
                            scaleY = miniScale
                        }
                        .clickable(enabled = showStickyMiniHeader, onClick = onScrollToTop)
                        .size(30.dp)
                        .clip(STICKY_ICON_SHAPE)
                ) {
                    SquircleAppIcon(
                        url = iconUrl,
                        name = appTitle,
                        size = 30.dp
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = if (endSideClearedForTopSideRail) 58.dp else 0.dp),
            contentAlignment = Alignment.CenterEnd
        ) {
            if (!hideTopChromeForSideBar && shareAlpha > 0.01f) {
                Box(
                    modifier = Modifier.graphicsLayer {
                        alpha = shareAlpha
                        val s = 0.88f + 0.12f * shareAlpha
                        scaleX = s
                        scaleY = s
                    }
                ) {
                    IosLiquidGlassCircleButton(
                        icon = Icons.Rounded.IosShare,
                        contentDescription = stringResource(R.string.common_share),
                        onClick = { if (!showStickyMiniHeader) onShare() },
                        backdrop = backdrop,
                        isActive = isBackdropActive && !showStickyMiniHeader,
                        size = 40.dp,
                        iconSize = 20.dp,
                        iconTint = palette.primaryText,
                        surfaceColor = glassCircleSurfaceColor
                    )
                }
            }

            if ((showStickyMiniHeader || miniAlpha > 0.01f) &&
                uiState.packageName.isNotBlank() &&
                !uiState.isNotFound
            ) {
                Box(
                    modifier = Modifier.graphicsLayer {
                        alpha = miniAlpha
                        scaleX = miniScale
                        scaleY = miniScale
                    }
                ) {
                    IosAppActionButton(
                        app = uiState.appInfo,
                        variant = IosActionButtonVariant.PRIMARY_BLUE,
                        forcedMirror = forcedMirror
                    )
                }
            }
        }
    }
}

/* ========================================================================== *
 * Loading & Not-Found States
 * ========================================================================== */

@Composable
private fun DetailLoadingSkeleton(palette: DetailPalette) {
    IosShimmerGroup {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                IosShimmerBox(
                    modifier = Modifier.size(114.dp),
                    shape = HERO_ICON_SHAPE
                )
                Spacer(Modifier.width(16.dp))
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 114.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        IosShimmerBox(
                            modifier = Modifier
                                .fillMaxWidth(0.75f)
                                .height(22.dp),
                            shape = RoundedCornerShape(6.dp)
                        )
                        Spacer(Modifier.height(8.dp))
                        IosShimmerBox(
                            modifier = Modifier
                                .fillMaxWidth(0.52f)
                                .height(15.dp),
                            shape = RoundedCornerShape(5.dp)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IosShimmerBox(
                            modifier = Modifier
                                .width(84.dp)
                                .height(32.dp),
                            shape = CircleShape
                        )
                        IosShimmerBox(
                            modifier = Modifier.size(28.dp),
                            shape = CircleShape
                        )
                    }
                }
            }

            Spacer(Modifier.height(22.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(palette.hairline)
            )
            Spacer(Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                repeat(4) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        IosShimmerBox(Modifier.width(48.dp).height(10.dp), RoundedCornerShape(4.dp))
                        Spacer(Modifier.height(6.dp))
                        IosShimmerBox(Modifier.width(36.dp).height(20.dp), RoundedCornerShape(5.dp))
                        Spacer(Modifier.height(6.dp))
                        IosShimmerBox(Modifier.width(44.dp).height(10.dp), RoundedCornerShape(4.dp))
                    }
                }
            }

            Spacer(Modifier.height(22.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(palette.hairline)
            )
            Spacer(Modifier.height(18.dp))

            IosShimmerBox(Modifier.width(90.dp).height(20.dp), RoundedCornerShape(6.dp))
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IosShimmerBox(Modifier.width(216.dp).height(384.dp), RoundedCornerShape(22.dp))
                IosShimmerBox(Modifier.width(216.dp).height(384.dp), RoundedCornerShape(22.dp))
            }
        }
    }
}

@Composable
private fun DetailNotFoundState(
    packageName: String,
    palette: DetailPalette,
    onRetry: () -> Unit,
    onOpenPlay: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 96.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = stringResource(R.string.detail_app_unavailable),
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = palette.primaryText,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.detail_could_not_load_fmt, packageName),
            fontSize = 15.sp,
            lineHeight = 20.sp,
            color = palette.secondaryText,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(palette.blue)
                    .clickable(onClick = onRetry)
                    .padding(horizontal = 20.dp, vertical = 10.dp)
            ) {
                Text(
                    text = stringResource(R.string.detail_try_again),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
            }
            if (packageName.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(palette.secondarySurface)
                        .clickable(onClick = onOpenPlay)
                        .padding(horizontal = 20.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = stringResource(R.string.detail_open_in_play),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.blue
                    )
                }
            }
        }
    }
}

/* ========================================================================== *
 * 2. Hero Header
 * ========================================================================== */

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun DetailHeroHeader(
    uiState: AppDetailUiState,
    palette: DetailPalette,
    selectedMirrorOverride: DownloadSourceId?,
    showAppMirrorSelector: Boolean,
    showGoToPlayButton: Boolean,
    externalStoreTarget: ExternalStoreTarget = ExternalStoreTarget.GOOGLE_PLAY,
    isAuroraInstalled: Boolean = true,
    showVersionsButton: Boolean,
    showMirrorPicker: Boolean,
    mirrorProbes: Map<DownloadSourceId, MirrorProbeResult>,
    isProbingMirrors: Boolean,
    onOpenMirrorPicker: () -> Unit,
    onSelectMirror: (DownloadSourceId?) -> Unit,
    onRefreshMirrorProbes: () -> Unit,
    onDismissMirrorPicker: () -> Unit,
    onOpenPlayStore: () -> Unit,
    onShare: () -> Unit,
    showArchiveWarningPopup: Boolean = false,
    onRequestArchiveDownload: () -> Unit = {},
    onDismissArchiveWarning: () -> Unit = {},
    onConfirmArchiveDownload: () -> Unit = {},
    hasHeroBannerAbove: Boolean = false,
    showVersionsPopup: Boolean = false,
    onVersionsPopupChanged: (Boolean) -> Unit = {}
) {
    val isTablet = LocalAppWindowLayout.current.isTablet
    val hPad = detailHorizontalPadding()
    val iconSize = if (isTablet) 116.dp else 114.dp
    val displayTitle = uiState.title.ifBlank { uiState.appInfo.name }
    val subtitleText = uiState.subtitle.ifBlank { uiState.developerName }
    val iconUrl = uiState.iconUrl ?: uiState.appInfo.iconUrl
    val packageName = uiState.packageName

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = hPad)
            .padding(top = if (hasHeroBannerAbove) 14.dp else 6.dp, bottom = 18.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .size(iconSize)
                    .sharedAppElement(SharedKeys.appIcon(packageName))
                    .then(
                        if (!palette.isDark) {
                            Modifier.shadow(
                                elevation = 10.dp,
                                shape = HERO_ICON_SHAPE,
                                clip = false,
                                ambientColor = Color.Black.copy(alpha = 0.12f),
                                spotColor = Color.Black.copy(alpha = 0.12f)
                            )
                        } else {
                            Modifier
                        }
                    )
                    .clip(HERO_ICON_SHAPE)
            ) {
                SquircleAppIcon(
                    url = iconUrl,
                    name = displayTitle,
                    size = iconSize
                )
            }

            Spacer(Modifier.width(if (isTablet) 20.dp else 16.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = iconSize),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = displayTitle,
                        fontSize = if (isTablet) 26.sp else 22.sp,
                        lineHeight = if (isTablet) 31.sp else 26.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = if (isTablet) (-0.5).sp else (-0.4).sp,
                        color = palette.primaryText,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(fontFamily = IosFontFamily, textDirection = TextDirection.ContentOrLtr),
                        modifier = Modifier.sharedAppElement(SharedKeys.appTitle(packageName))
                    )
                    if (subtitleText.isNotBlank()) {
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = subtitleText,
                            fontSize = 15.sp,
                            lineHeight = 19.sp,
                            color = palette.secondaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(fontFamily = IosFontFamily, textDirection = TextDirection.ContentOrLtr)
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val sharedActionState = com.ios27.appstore.ui.components.LocalStoreActionButtonState.current
                        val isInstalledLive = if (sharedActionState != null) {
                            sharedActionState.launchable[packageName] == true ||
                                sharedActionState.installedVersions[packageName] != null ||
                                uiState.appInfo.isInstalled
                        } else {
                            val liveVersions by com.ios27.appstore.installer.root.InstalledPackageMonitor.installedVersions
                                .collectAsState()
                            val liveLaunchable by com.ios27.appstore.installer.root.InstalledPackageMonitor.launchablePackages
                                .collectAsState()
                            packageName in liveLaunchable ||
                                packageName in liveVersions ||
                                uiState.appInfo.isInstalled
                        }

                        val archiveGetAnchor = rememberIosMorphMenuAnchor()
                        Box(
                            modifier = Modifier
                                .sharedAppElement(SharedKeys.appGet(packageName))
                                .morphMenuAnchor(archiveGetAnchor)
                        ) {
                            IosAppActionButton(
                                app = uiState.appInfo,
                                variant = IosActionButtonVariant.PRIMARY_BLUE,
                                forcedMirror = selectedMirrorOverride,
                                enableMicroDrag = true,
                                onInterceptStartClick = if (uiState.isArchivedSource && !isInstalledLive) {
                                    onRequestArchiveDownload
                                } else {
                                    null
                                }
                            )

                            // Anchored Mirror-style Liquid Glass morph popover for Archived GET notice.
                            if (uiState.isArchivedSource) {
                                val isDarkPopup = LocalAppColors.current.isDark
                                val popupPrimaryText = if (isDarkPopup) Color.White else Color(0xFF000000)
                                val popupSecondaryText = if (isDarkPopup) Color(0xFFB4B4BC) else Color(0xFF6E6E73)
                                val popupHairline = if (isDarkPopup) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.08f)
                                val archiveMeta = remember(packageName, showArchiveWarningPopup) {
                                    com.ios27.appstore.data.remote.archive.ArchiveMetadataCache.get(packageName)
                                }
                                val installerStatus by com.ios27.appstore.installer.root.InstallerEngine.status.collectAsState()
                                val mirrorLabel = archiveMeta?.mirrorName
                                    ?: if (uiState.appInfo.source.contains("uptodown", ignoreCase = true)) "Uptodown" else "Aptoide"
                                val warningBase = stringResource(R.string.archive_warning_delisted_base, mirrorLabel)
                                val warning64Bit = if (Build.SUPPORTED_32_BIT_ABIS.isEmpty() &&
                                    (archiveMeta?.supportedAbis.isNullOrEmpty() ||
                                        archiveMeta.supportedAbis.none { it.contains("64") })
                                ) {
                                    stringResource(R.string.archive_warning_64bit_only)
                                } else {
                                    null
                                }
                                val isLegacyTarget = Build.VERSION.SDK_INT >= 34 &&
                                    (archiveMeta?.targetSdk == null || archiveMeta.targetSdk < 23)
                                val isPrivilegedInstaller = installerStatus.activeBackend ==
                                    com.ios27.appstore.installer.root.ResolvedBackend.ROOT ||
                                    installerStatus.activeBackend ==
                                    com.ios27.appstore.installer.root.ResolvedBackend.SHIZUKU
                                val warningAndroid14 = if (isLegacyTarget) {
                                    if (isPrivilegedInstaller) {
                                        stringResource(R.string.archive_warning_android14_auto_bypass)
                                    } else {
                                        stringResource(R.string.archive_warning_android14_standard)
                                    }
                                } else {
                                    null
                                }
                                val warningBody = listOfNotNull(warningBase, warning64Bit, warningAndroid14)
                                    .joinToString("\n\n")

                                IosLiquidGlassMorphMenu(
                                    expanded = showArchiveWarningPopup,
                                    onDismissRequest = onDismissArchiveWarning,
                                    anchor = archiveGetAnchor,
                                    anchorCornerRadiusDp = 16.dp,
                                    targetCornerRadiusDp = 22.dp,
                                    horizontalAlignment = MorphMenuAlignment.Start
                                ) { maxHeightDp ->
                                    val cappedMaxHeight = minOf((maxHeightDp - 4.dp).coerceAtLeast(180.dp), 360.dp)
                                    Column(
                                        modifier = Modifier
                                            .width(296.dp)
                                            .heightIn(max = cappedMaxHeight)
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .weight(1f, fill = false)
                                                .verticalScroll(rememberScrollState())
                                                .padding(horizontal = 16.dp, vertical = 14.dp)
                                        ) {
                                            Text(
                                                text = stringResource(R.string.archive_warning_title),
                                                color = popupPrimaryText,
                                                fontSize = 15.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 2
                                            )
                                            Spacer(Modifier.height(6.dp))
                                            Text(
                                                text = warningBody,
                                                color = popupSecondaryText,
                                                fontSize = 13.sp,
                                                lineHeight = 18.sp
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(0.5.dp)
                                                .background(popupHairline)
                                        )
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable(role = Role.Button, onClick = onConfirmArchiveDownload)
                                                .padding(horizontal = 16.dp, vertical = 12.dp),
                                            contentAlignment = Alignment.CenterStart
                                        ) {
                                            Text(
                                                text = stringResource(R.string.archive_warning_download),
                                                color = Color(0xFF0A84FF),
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(0.5.dp)
                                                .background(popupHairline)
                                        )
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable(role = Role.Button, onClick = onDismissArchiveWarning)
                                                .padding(horizontal = 16.dp, vertical = 12.dp),
                                            contentAlignment = Alignment.CenterStart
                                        ) {
                                            Text(
                                                text = stringResource(R.string.archive_warning_cancel),
                                                color = popupSecondaryText,
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        HeroHeaderInlineEtaOrIap(
                            packageName = uiState.packageName,
                            hasInAppPurchases = uiState.hasInAppPurchases,
                            secondaryText = palette.secondaryText
                        )
                    }
                }
            }
        }

        val hasPendingUpdate = rememberAppHasPendingUpdate(uiState.appInfo)
        val originWarning = rememberAppOriginWarning(
            packageName = uiState.packageName,
            isUpdateAvailable = hasPendingUpdate
        )
        AppOriginWarningText(
            warning = originWarning,
            maxLines = 3,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            modifier = Modifier.padding(top = 10.dp)
        )

        if (uiState.appInfo.isFullDiscountFree) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.detail_on_sale_100_off),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.4.sp,
                color = Color(0xFF248A52),
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0xFF248A52).copy(alpha = 0.12f))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }

        val headerContext = LocalContext.current
        var fdroidMatches by remember(uiState.packageName) {
            mutableStateOf<List<Pair<com.ios27.appstore.data.repos.FdroidAppEntity, com.ios27.appstore.data.repos.FdroidRepoEntity>>>(emptyList())
        }
        var selectedFdroidIdx by remember(uiState.packageName) { mutableIntStateOf(0) }
        LaunchedEffect(uiState.packageName, uiState.appInfo.source) {
            fdroidMatches = runCatching {
                com.ios27.appstore.data.repos.FdroidRepositoryManager
                    .findAllEnabledMatchesForPackage(headerContext, uiState.packageName)
            }.getOrDefault(emptyList())
            val matchingIdx = fdroidMatches.indexOfFirst { (entity, _) ->
                uiState.appInfo.source.equals(
                    "${com.ios27.appstore.data.repos.FdroidRepositoryManager.SOURCE_PREFIX}${entity.repoId}",
                    ignoreCase = true
                )
            }
            selectedFdroidIdx = if (matchingIdx >= 0) matchingIdx else 0
        }
        val isFdroidSourceApp = uiState.appInfo.source.startsWith(
            com.ios27.appstore.data.repos.FdroidRepositoryManager.SOURCE_PREFIX,
            ignoreCase = true
        ) || (fdroidMatches.isNotEmpty() && !uiState.appInfo.source.equals("play", ignoreCase = true))

        val pillBg = if (palette.isDark) Color(0xFF2C2C2E) else Color(0xFFE5E5EA)
        val pillFg = if (palette.isDark) Color.White.copy(alpha = 0.88f) else Color(0xFF1C1C1E)
        val versionsAnchor = rememberIosMorphMenuAnchor()
        LaunchedEffect(showVersionsButton) {
            if (!showVersionsButton) onVersionsPopupChanged(false)
        }
        LaunchedEffect(uiState.packageName, uiState.paidOwnershipState) {
            if (uiState.paidOwnershipState == com.ios27.appstore.data.repos.PaidOwnershipState.PAID_PURCHASED) {
                com.ios27.appstore.data.repos.PurchasedVersionHistoryStore.snapshotInstalledIfOwned(
                    context = headerContext,
                    packageName = uiState.packageName
                )
            }
        }

        @Composable
        fun VersionsHeaderPill() {
            Box {
                Row(
                    modifier = Modifier
                        .height(28.dp)
                        .morphMenuAnchor(versionsAnchor)
                        .clip(CircleShape)
                        .background(pillBg)
                        .clickable(
                            role = Role.Button,
                            onClickLabel = stringResource(R.string.version_history_pill_label),
                            onClick = { onVersionsPopupChanged(true) }
                        )
                        .padding(horizontal = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = null,
                        tint = pillFg,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = stringResource(R.string.version_history_pill_label),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = pillFg,
                        maxLines = 1
                    )
                }

                val ownedPackages by com.ios27.appstore.data.settings.PurchasesRepository.ownedPackages.collectAsState()
                val authState by com.ios27.appstore.data.remote.play.GooglePlayAuthManager.authState.collectAsState()
                val effectiveOwnershipState = remember(
                    uiState.paidOwnershipState,
                    uiState.appInfo.packageName,
                    uiState.appInfo.isFree,
                    uiState.appInfo.rawPriceMicros,
                    uiState.appInfo.isOwnedPaidApp,
                    ownedPackages,
                    authState
                ) {
                    val isRealAccount = authState is com.ios27.appstore.data.remote.play.PlayAuthState.SignedIn
                    val isPaid = !uiState.appInfo.isFree ||
                        uiState.appInfo.rawPriceMicros > 0L ||
                        uiState.appInfo.isOwnedPaidApp ||
                        uiState.paidOwnershipState == com.ios27.appstore.data.repos.PaidOwnershipState.PAID_UNPURCHASED ||
                        uiState.paidOwnershipState == com.ios27.appstore.data.repos.PaidOwnershipState.PAID_PURCHASED
                    if (isRealAccount && isPaid &&
                        (uiState.appInfo.packageName in ownedPackages ||
                            uiState.appInfo.isOwnedPaidApp ||
                            uiState.paidOwnershipState == com.ios27.appstore.data.repos.PaidOwnershipState.PAID_PURCHASED)
                    ) {
                        com.ios27.appstore.data.repos.PaidOwnershipState.PAID_PURCHASED
                    } else {
                        uiState.paidOwnershipState
                    }
                }

                com.ios27.appstore.ui.components.VersionHistoryPopup(
                    expanded = showVersionsPopup,
                    app = uiState.appInfo,
                    ownershipState = effectiveOwnershipState,
                    onSelectMirror = onSelectMirror,
                    onDismissRequest = { onVersionsPopupChanged(false) },
                    anchor = versionsAnchor
                )
            }
        }

        if (isFdroidSourceApp && fdroidMatches.isNotEmpty()) {
            val activePair = fdroidMatches[selectedFdroidIdx.coerceIn(0, fdroidMatches.lastIndex)]
            val activeEntity = activePair.first
            val activeRepo = activePair.second
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .height(28.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF007AFF).copy(alpha = 0.14f))
                        .then(
                            if (fdroidMatches.size > 1) {
                                Modifier.clickable(role = Role.Button) {
                                    selectedFdroidIdx = (selectedFdroidIdx + 1) % fdroidMatches.size
                                }
                            } else Modifier
                        )
                        .padding(horizontal = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = activeRepo.name,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF007AFF),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (fdroidMatches.size > 1) {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = null,
                            tint = Color(0xFF007AFF),
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
                if (activeEntity.license.isNotBlank()) {
                    Row(
                        modifier = Modifier
                            .height(28.dp)
                            .clip(CircleShape)
                            .background(pillBg)
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = activeEntity.license,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = pillFg,
                            maxLines = 1
                        )
                    }
                }
                val externalUrl = if (activeRepo.baseUrl.contains("f-droid.org", ignoreCase = true)) {
                    "https://f-droid.org/packages/${uiState.packageName}/"
                } else {
                    activeRepo.baseUrl.removeSuffix("/repo")
                }
                Row(
                    modifier = Modifier
                        .height(28.dp)
                        .clip(CircleShape)
                        .background(pillBg)
                        .clickable(role = Role.Button) {
                            runCatching {
                                headerContext.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(externalUrl))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                        }
                        .padding(horizontal = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = if (activeRepo.baseUrl.contains("f-droid.org", ignoreCase = true)) {
                            "F-Droid"
                        } else {
                            stringResource(R.string.detail_source_link)
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = pillFg,
                        maxLines = 1
                    )
                    ArrowOutwardGlyph(
                        tint = pillFg,
                        modifier = Modifier.size(12.dp)
                    )
                }
                if (showVersionsButton) {
                    VersionsHeaderPill()
                }
            }
        } else if (showAppMirrorSelector || showGoToPlayButton || showVersionsButton) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (showAppMirrorSelector) {
                    val mirrorAnchor = rememberIosMorphMenuAnchor()
                    Box {
                        Row(
                            modifier = Modifier
                                .height(28.dp)
                                .morphMenuAnchor(mirrorAnchor)
                                .clip(CircleShape)
                                .background(pillBg)
                                .clickable(
                                    role = Role.Button,
                                    onClickLabel = stringResource(R.string.detail_select_download_mirror_cd),
                                    onClick = onOpenMirrorPicker
                                )
                                .padding(horizontal = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.mirror_pill_fmt,
                                    selectedMirrorOverride?.displayName ?: stringResource(R.string.common_auto)
                                ),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = pillFg,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = null,
                                tint = pillFg,
                                modifier = Modifier.size(14.dp)
                            )
                        }

                        MirrorPickerPopup(
                            expanded = showMirrorPicker,
                            selectedMirror = selectedMirrorOverride,
                            probes = mirrorProbes,
                            isProbing = isProbingMirrors,
                            onSelectMirror = onSelectMirror,
                            onRefreshProbes = onRefreshMirrorProbes,
                            onDismissRequest = onDismissMirrorPicker,
                            anchor = mirrorAnchor
                        )
                    }
                }
                if (showGoToPlayButton) {
                    val isGooglePlayUnavailable = uiState.isArchivedSource && uiState.isArchivedDelisted
                    val isExternalStoreDimmed = ExternalStoreLinkResolver.isTargetDimmed(
                        target = externalStoreTarget,
                        isGooglePlayUnavailable = isGooglePlayUnavailable,
                        isAuroraInstalled = isAuroraInstalled
                    )
                    Row(
                        modifier = Modifier
                            .height(28.dp)
                            .graphicsLayer { alpha = if (isExternalStoreDimmed) 0.36f else 1f }
                            .clip(CircleShape)
                            .background(pillBg)
                            .then(
                                if (!isExternalStoreDimmed) {
                                    Modifier.clickable(
                                        role = Role.Button,
                                        onClickLabel = externalStoreTarget.displayName,
                                        onClick = onOpenPlayStore
                                    )
                                } else {
                                    Modifier
                                }
                            )
                            .padding(horizontal = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = externalStoreTarget.displayName,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = pillFg,
                            maxLines = 1
                        )
                        ArrowOutwardGlyph(
                            tint = pillFg,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }
                if (showVersionsButton) {
                    VersionsHeaderPill()
                }
            }
        }
    }
}

@Composable
private fun ArrowOutwardGlyph(
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val stroke = 1.45.dp.toPx()
        val pad = size.minDimension * 0.20f
        val left = pad
        val bottom = size.height - pad
        val right = size.width - pad
        val top = pad
        drawLine(
            color = tint,
            start = Offset(left, bottom),
            end = Offset(right, top),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
        val arm = (right - left) * 0.56f
        drawLine(
            color = tint,
            start = Offset(right - arm, top),
            end = Offset(right, top),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(right, top),
            end = Offset(right, top + arm),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
    }
}

/* ========================================================================== *
 * 3. Horizontal Scrollable Metadata Stats Strip
 * ========================================================================== */

@Composable
private fun DetailMetadataStatsStrip(
    uiState: AppDetailUiState,
    palette: DetailPalette,
    onRatingsClick: () -> Unit,
    onSizeClick: () -> Unit,
    onOpenDeveloper: (String) -> Unit,
    onOpenShelf: (String) -> Unit
) {
    val isTablet = LocalAppWindowLayout.current.isTablet
    val hPad = detailHorizontalPadding()
    val hasRatings = uiState.rating > 0f && uiState.ratingCount > 0L
    val showAge = uiState.ageRating.isNotBlank()
    val showChart = uiState.chartRank in 1..100
    val showDownloads = !showChart && uiState.downloadsFormatted.isNotBlank()
    val showDeveloper = uiState.developerName.isNotBlank()
    val showLanguage = uiState.primaryLanguageCode.isNotBlank()
    val showSize = uiState.sizeBytes > 0L && uiState.sizeFormatted.isNotBlank()

    val slots = buildList {
        if (hasRatings) add("ratings")
        if (showAge) add("age")
        if (showChart) add("chart") else if (showDownloads) add("downloads")
        if (showDeveloper) add("developer")
        if (showLanguage) add("language")
        if (showSize) add("size")
    }
    if (slots.isEmpty()) return

    Column(modifier = Modifier.fillMaxWidth()) {
        SectionHairline(palette)

        if (isTablet) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = (hPad - 8.dp).coerceAtLeast(12.dp)),
                verticalAlignment = Alignment.CenterVertically
            ) {
                slots.forEachIndexed { index, slot ->
                    if (index > 0) {
                        Box(
                            modifier = Modifier
                                .width(0.5.dp)
                                .height(28.dp)
                                .background(palette.hairline)
                        )
                    }
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        DetailMetadataStatSlotCell(
                            slot = slot,
                            hasRatings = hasRatings,
                            uiState = uiState,
                            palette = palette,
                            onRatingsClick = onRatingsClick,
                            onSizeClick = onSizeClick,
                            onOpenDeveloper = onOpenDeveloper,
                            onOpenShelf = onOpenShelf
                        )
                    }
                }
            }
        } else {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                itemsIndexed(
                    items = slots,
                    key = { _, id -> id },
                    contentType = { _, _ -> "detail-stat-slot" }
                ) { index, slot ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (index > 0) {
                            Box(
                                modifier = Modifier
                                    .width(0.5.dp)
                                    .height(28.dp)
                                    .background(palette.hairline)
                            )
                        }
                        DetailMetadataStatSlotCell(
                            slot = slot,
                            hasRatings = hasRatings,
                            uiState = uiState,
                            palette = palette,
                            onRatingsClick = onRatingsClick,
                            onSizeClick = onSizeClick,
                            onOpenDeveloper = onOpenDeveloper,
                            onOpenShelf = onOpenShelf
                        )
                    }
                }
            }
        }

        SectionHairline(palette)
    }
}

@Composable
private fun DetailMetadataStatSlotCell(
    slot: String,
    hasRatings: Boolean,
    uiState: AppDetailUiState,
    palette: DetailPalette,
    onRatingsClick: () -> Unit,
    onSizeClick: () -> Unit,
    onOpenDeveloper: (String) -> Unit,
    onOpenShelf: (String) -> Unit
) {
    when (slot) {
                        "ratings" -> {
                            val topLabel = if (hasRatings) {
                                if (uiState.ratingCount > 0L) {
                                    val rawCount = uiState.ratingCountFormatted
                                        .ifBlank { formatCount(uiState.ratingCount) }
                                    val countText = StoreCopyLocalizer.localizedCompactNumber(rawCount)
                                    stringResource(
                                        R.string.detail_ratings_upper_fmt,
                                        countText.uppercase(Locale.getDefault())
                                    )
                                } else {
                                    stringResource(R.string.detail_rating_upper)
                                }
                            } else {
                                stringResource(R.string.detail_no_ratings_upper)
                            }
                            val midValue = if (hasRatings) {
                                String.format(Locale.US, "%.1f", uiState.rating.coerceIn(0f, 5f))
                            } else {
                                "—"
                            }
                            StatColumnCell(
                                topLabel = topLabel,
                                palette = palette,
                                onClick = onRatingsClick,
                                middleContent = {
                                    Text(
                                        text = midValue,
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = palette.statValueText,
                                        style = TextStyle(fontFamily = IosFontFamily, fontFeatureSettings = "tnum"),
                                        maxLines = 1
                                    )
                                },
                                bottomContent = {
                                    if (hasRatings) {
                                        StarRatingRow(
                                            rating = uiState.rating,
                                            starSize = 10.dp,
                                            filledColor = palette.statValueText,
                                            emptyColor = palette.statValueText.copy(alpha = 0.25f)
                                        )
                                    } else {
                                        StatBottomCaption(
                                            text = stringResource(R.string.detail_not_rated),
                                            palette = palette
                                        )
                                    }
                                }
                            )
                        }

                        "age" -> {
                            val isNonNumeric = uiState.ageRating.equals("Everyone", ignoreCase = true) ||
                                !uiState.ageRating.any { it.isDigit() }
                            val ageValue = if (uiState.ageRating.equals("Everyone", ignoreCase = true)) {
                                stringResource(R.string.detail_everyone)
                            } else if (uiState.ageRating.isBlank()) {
                                "4+"
                            } else {
                                uiState.ageRating
                            }
                            val ageCaption = if (isNonNumeric) {
                                stringResource(R.string.detail_all_ages)
                            } else {
                                stringResource(R.string.detail_years_old)
                            }
                            val ageFeed = uiState.ageRatingFeedKey?.takeIf { it.isNotBlank() }
                            StatColumnCell(
                                topLabel = stringResource(R.string.detail_age_upper),
                                palette = palette,
                                onClick = ageFeed?.let { key -> { onOpenShelf(key) } },
                                middleContent = {
                                    Text(
                                        text = ageValue,
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = palette.statValueText,
                                        style = TextStyle(fontFamily = IosFontFamily, fontFeatureSettings = "tnum"),
                                        maxLines = 1
                                    )
                                },
                                bottomContent = {
                                    StatBottomCaption(text = ageCaption, palette = palette)
                                }
                            )
                        }

                        "chart" -> {
                            StatColumnCell(
                                topLabel = stringResource(R.string.detail_chart_upper),
                                palette = palette,
                                onClick = null,
                                middleContent = {
                                    Text(
                                        text = "#${uiState.chartRank}",
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = palette.statValueText,
                                        style = TextStyle(fontFamily = IosFontFamily, fontFeatureSettings = "tnum"),
                                        maxLines = 1
                                    )
                                },
                                bottomContent = {
                                    val chartCat = if (uiState.categoryName.isNotBlank()) {
                                        CategoryLocalizer.localizedCategoryName(uiState.categoryName)
                                    } else {
                                        stringResource(R.string.detail_top_charts)
                                    }
                                    StatBottomCaption(
                                        text = chartCat,
                                        palette = palette
                                    )
                                }
                            )
                        }

                        "downloads" -> {
                            val downloadsFeed = uiState.categoryFeedKey?.takeIf { it.isNotBlank() }
                                ?: uiState.chartRankFeedKey?.takeIf { it.isNotBlank() }
                            StatColumnCell(
                                topLabel = stringResource(R.string.detail_downloads_upper),
                                palette = palette,
                                onClick = downloadsFeed?.let { key -> { onOpenShelf(key) } },
                                middleContent = {
                                    Text(
                                        text = StoreCopyLocalizer.localizedCompactNumber(uiState.downloadsFormatted),
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = palette.statValueText,
                                        style = TextStyle(fontFamily = IosFontFamily, fontFeatureSettings = "tnum"),
                                        maxLines = 1
                                    )
                                },
                                bottomContent = {
                                    val dlCat = if (uiState.categoryName.isNotBlank()) {
                                        CategoryLocalizer.localizedCategoryName(uiState.categoryName)
                                    } else {
                                        stringResource(R.string.detail_installs)
                                    }
                                    StatBottomCaption(
                                        text = dlCat,
                                        palette = palette
                                    )
                                }
                            )
                        }

                        "developer" -> {
                            StatColumnCell(
                                topLabel = stringResource(R.string.detail_developer_upper),
                                palette = palette,
                                onClick = { onOpenDeveloper(uiState.developerName) },
                                middleContent = {
                                    Icon(
                                        imageVector = Icons.Outlined.AccountBox,
                                        contentDescription = null,
                                        tint = palette.statValueText,
                                        modifier = Modifier.size(22.dp)
                                    )
                                },
                                bottomContent = {
                                    StatBottomCaption(text = uiState.developerName, palette = palette)
                                }
                            )
                        }

                        "language" -> {
                            val langCode = uiState.primaryLanguageCode.ifBlank { "EN" }
                            val langSub = if (uiState.additionalLanguagesCount > 0) {
                                stringResource(
                                    R.string.detail_more_languages_fmt,
                                    uiState.additionalLanguagesCount
                                )
                            } else if (uiState.languagesSummary.isNotBlank()) {
                                StoreCopyLocalizer.localizedLanguageName(uiState.languagesSummary)
                            } else {
                                stringResource(R.string.detail_english)
                            }
                            val langFeed = uiState.languageFeedKey?.takeIf { it.isNotBlank() }
                            StatColumnCell(
                                topLabel = stringResource(R.string.detail_language_upper),
                                palette = palette,
                                onClick = langFeed?.let { key -> { onOpenShelf(key) } },
                                middleContent = {
                                    Text(
                                        text = langCode,
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = palette.statValueText,
                                        maxLines = 1
                                    )
                                },
                                bottomContent = {
                                    StatBottomCaption(text = langSub, palette = palette)
                                }
                            )
                        }

                        "size" -> {
                            val isVaries = uiState.sizeNumberOnly.isBlank() &&
                                uiState.sizeFormatted.contains("Varies", ignoreCase = true)
                            val sizeMain = when {
                                uiState.sizeNumberOnly.isNotBlank() -> uiState.sizeNumberOnly
                                isVaries -> stringResource(R.string.detail_varies)
                                else -> uiState.sizeFormatted
                            }
                            val sizeSub = when {
                                uiState.sizeUnitOnly.isNotBlank() -> uiState.sizeUnitOnly
                                isVaries -> stringResource(R.string.detail_with_device)
                                else -> stringResource(R.string.detail_size)
                            }
                            StatColumnCell(
                                topLabel = stringResource(R.string.detail_size_upper),
                                palette = palette,
                                onClick = onSizeClick,
                                middleContent = {
                                    Text(
                                        text = sizeMain,
                                        fontSize = if (sizeMain.length > 5) 17.sp else 20.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = palette.statValueText,
                                        style = TextStyle(fontFamily = IosFontFamily, fontFeatureSettings = "tnum"),
                                        maxLines = 1
                                    )
                                },
                                bottomContent = {
                                    StatBottomCaption(text = sizeSub, palette = palette)
                                }
                            )
                        }
                    }
}

@Composable
private fun StatBottomCaption(
    text: String,
    palette: DetailPalette
) {
    Text(
        text = text,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        color = palette.secondaryText,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.widthIn(max = 96.dp)
    )
}

@Composable
private fun StatColumnCell(
    topLabel: String,
    palette: DetailPalette,
    onClick: (() -> Unit)? = null,
    middleContent: @Composable () -> Unit,
    bottomContent: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .widthIn(min = 86.dp)
            .clip(RoundedCornerShape(10.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = topLabel,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.3.sp,
            color = palette.secondaryText,
            maxLines = 1
        )
        Spacer(Modifier.height(5.dp))
        Box(
            modifier = Modifier.heightIn(min = 26.dp),
            contentAlignment = Alignment.Center
        ) {
            middleContent()
        }
        Spacer(Modifier.height(4.dp))
        Box(
            modifier = Modifier.heightIn(min = 18.dp),
            contentAlignment = Alignment.Center
        ) {
            bottomContent()
        }
    }
}

/* ========================================================================== *
 * 4. What's New
 * ========================================================================== */

@Composable
private fun DetailWhatsNewSection(
    uiState: AppDetailUiState,
    preferredLangCode: String,
    favoriteLangCodes: Set<String>,
    onSelectLanguage: (String) -> Unit,
    onToggleFavoriteLanguage: (String) -> Unit,
    palette: DetailPalette
) {
    val hPad = detailHorizontalPadding()
    val scope = rememberCoroutineScope()
    var activeLangCode by remember(uiState.packageName, preferredLangCode) {
        mutableStateOf(TranslationRepository.findLanguage(preferredLangCode).code)
    }
    var translatedText by remember(uiState.packageName, uiState.whatsNewChangelog, activeLangCode) {
        mutableStateOf(
            TranslationRepository.peekCachedSectionTranslation(
                packageName = uiState.packageName,
                sectionKey = "whats_new",
                targetLangCode = activeLangCode
            )
        )
    }
    var showingTranslated by remember(uiState.packageName) { mutableStateOf(false) }
    var isTranslating by remember(uiState.packageName) { mutableStateOf(false) }
    var translateError by remember(uiState.packageName) { mutableStateOf(false) }

    fun triggerTranslation(targetLang: String) {
        activeLangCode = targetLang
        val cached = TranslationRepository.peekCachedSectionTranslation(
            packageName = uiState.packageName,
            sectionKey = "whats_new",
            targetLangCode = targetLang
        )
        if (!cached.isNullOrBlank()) {
            translatedText = cached
            showingTranslated = true
            translateError = false
            return
        }
        isTranslating = true
        translateError = false
        scope.launch {
            val result = TranslationRepository.translateLongText(
                packageName = uiState.packageName,
                sectionKey = "whats_new",
                text = uiState.whatsNewChangelog,
                targetLangCode = targetLang
            )
            isTranslating = false
            val text = result.getOrNull()
            if (!text.isNullOrBlank()) {
                translatedText = text
                showingTranslated = true
                translateError = false
            } else {
                translateError = true
            }
        }
    }

    val displayedText = if (showingTranslated && !translatedText.isNullOrBlank()) {
        translatedText!!
    } else {
        uiState.whatsNewChangelog
    }
    val textDirOverride = if (showingTranslated && !translatedText.isNullOrBlank()) {
        if (TranslationRepository.isRtlLanguage(activeLangCode)) TextDirection.Rtl else TextDirection.Ltr
    } else {
        null
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 18.dp)
    ) {
        Text(
            text = stringResource(R.string.detail_whats_new),
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.3).sp,
            color = palette.primaryText,
            modifier = Modifier.padding(horizontal = hPad)
        )

        if (uiState.versionName.isNotBlank() || uiState.updatedRelative.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = hPad),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (uiState.versionName.isNotBlank()) {
                        stringResource(R.string.detail_version_fmt, uiState.versionName)
                    } else {
                        ""
                    },
                    fontSize = 14.sp,
                    color = palette.secondaryText,
                    style = TextStyle(fontFamily = IosFontFamily, fontFeatureSettings = "tnum")
                )
                if (uiState.updatedRelative.isNotBlank()) {
                    Text(
                        text = StoreCopyLocalizer.localizedUpdatedDateText(uiState.updatedRelative),
                        fontSize = 14.sp,
                        color = palette.secondaryText
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        ExpandableInlineFadeText(
            text = displayedText,
            maxLines = 3,
            palette = palette,
            stateKey = "whatsnew:${uiState.packageName}:${if (showingTranslated) activeLangCode else "orig"}",
            textDirectionOverride = textDirOverride,
            modifier = Modifier.padding(horizontal = hPad)
        )

        if (uiState.whatsNewChangelog.isNotBlank()) {
            DetailSectionTranslateRow(
                isTranslating = isTranslating,
                isShowingTranslated = showingTranslated && !translatedText.isNullOrBlank(),
                hasError = translateError,
                selectedLangCode = activeLangCode,
                favoriteLangCodes = favoriteLangCodes,
                palette = palette,
                onToggleTranslate = {
                    if (isTranslating) return@DetailSectionTranslateRow
                    if (showingTranslated && !translatedText.isNullOrBlank()) {
                        showingTranslated = false
                    } else {
                        triggerTranslation(activeLangCode)
                    }
                },
                onSelectLanguage = { code ->
                    onSelectLanguage(code)
                    triggerTranslation(code)
                },
                onToggleFavorite = onToggleFavoriteLanguage,
                modifier = Modifier.padding(horizontal = hPad, vertical = 8.dp)
            )
        }

        Spacer(Modifier.height(14.dp))
        SectionHairline(palette)
    }
}

/* ========================================================================== *
 * 5. Preview Video & Screenshot Gallery
 * ========================================================================== */

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DetailPreviewGallerySection(
    packageName: String,
    promoVideo: PromoVideoMedia?,
    videoSession: PromoVideoSession?,
    screenshots: List<ScreenshotMedia>,
    screenshotsLoaded: Boolean,
    fallbackThumbnailUrl: String?,
    isPreviewVisible: Boolean,
    isLightboxOpen: Boolean,
    inlineVideoEmbedFailed: Boolean,
    onInlineVideoEmbedFailed: () -> Unit,
    onReportDimensions: (url: String, width: Int, height: Int) -> Unit,
    onReportFailed: (url: String) -> Unit,
    onOpenMediaAt: (Int) -> Unit,
    palette: DetailPalette
) {
    val galleryState = rememberLazyListState()
    val snapping = rememberSnapFlingBehavior(lazyListState = galleryState)
    val detectedRatios = remember(packageName) { mutableStateMapOf<String, Float>() }
    var userScrolledGallery by remember(packageName) { mutableStateOf(false) }
    LaunchedEffect(galleryState) {
        androidx.compose.runtime.snapshotFlow { galleryState.isScrollInProgress }
            .collect { scrolling ->
                if (scrolling) userScrolledGallery = true
            }
    }
    val leadingKey = promoVideo?.videoUrl ?: screenshots.firstOrNull()?.url
    LaunchedEffect(leadingKey, galleryState) {
        if (leadingKey == null) return@LaunchedEffect
        androidx.compose.runtime.snapshotFlow {
            !userScrolledGallery &&
                !galleryState.isScrollInProgress &&
                (galleryState.firstVisibleItemIndex != 0 || galleryState.firstVisibleItemScrollOffset != 0)
        }.collect { shouldReset ->
            if (shouldReset) {
                galleryState.scrollToItem(0)
            }
        }
    }

    var portraitCount = 0
    var landscapeCount = 0
    for (shot in screenshots) {
        val ratio = detectedRatios[shot.url]
            ?: shot.aspectRatio
            ?: if (shot.width > 0 && shot.height > 0) shot.width.toFloat() / shot.height.toFloat() else null
        when {
            ratio != null && ratio > 1.12f -> landscapeCount += 1
            ratio != null && ratio < 0.92f -> portraitCount += 1
            shot.orientation == ScreenshotOrientation.LANDSCAPE -> landscapeCount += 1
            shot.orientation == ScreenshotOrientation.PORTRAIT -> portraitCount += 1
        }
    }
    val isLandscapeDominant = when {
        landscapeCount > portraitCount -> true
        portraitCount > 0 -> false
        promoVideo != null -> promoVideo.aspectRatio > 1.12f
        else -> false
    }
    val isPureLandscapeGallery = portraitCount == 0 && (
        landscapeCount > 0 ||
            (screenshots.isEmpty() && promoVideo != null && promoVideo.aspectRatio > 1.12f)
        )
    val isTablet = LocalAppWindowLayout.current.isTablet
    val hPad = detailHorizontalPadding()
    val previewSpacing = if (isTablet) 16.dp else 12.dp
    val targetGalleryHeight = if (isTablet) {
        if (isPureLandscapeGallery) 244.dp else 276.dp
    } else {
        if (isPureLandscapeGallery) 196.dp else 330.dp
    }
    val galleryHeight by animateDpAsState(
        targetValue = targetGalleryHeight,
        animationSpec = spring(dampingRatio = 0.88f, stiffness = 380f),
        label = "previewGalleryHeight"
    )
    val videoOffset = if (promoVideo != null) 1 else 0

    val isVideoCardVisible by remember(galleryState, promoVideo) {
        derivedStateOf {
            promoVideo != null &&
                galleryState.layoutInfo.visibleItemsInfo.any { it.key == "promo-video-card" }
        }
    }
    val disableVideoAutoplay = LocalBatterySaverState.current.shouldDisableVideoAutoplay
    val allowInlineVideo = !disableVideoAutoplay && isPreviewVisible && isVideoCardVisible && !isLightboxOpen

    LaunchedEffect(videoSession, allowInlineVideo, isLightboxOpen) {
        if (!isLightboxOpen) {
            videoSession?.setSurfaceOwner(
                if (allowInlineVideo) PromoVideoSurfaceOwner.INLINE else PromoVideoSurfaceOwner.NONE
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 18.dp)
    ) {
        Text(
            text = stringResource(R.string.detail_preview),
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.3).sp,
            color = palette.primaryText,
            modifier = Modifier.padding(horizontal = hPad)
        )

        Spacer(Modifier.height(14.dp))

        if (!screenshotsLoaded && screenshots.isEmpty() && promoVideo == null) {
            IosShimmerGroup {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = hPad),
                    horizontalArrangement = Arrangement.spacedBy(previewSpacing),
                    userScrollEnabled = false
                ) {
                    items(
                        count = 2,
                        key = { "shot-skel-$it" },
                        contentType = { "shot-skel" }
                    ) {
                        IosShimmerBox(
                            modifier = Modifier
                                .width(if (isTablet) 240.dp else 196.dp)
                                .height(if (isTablet) 276.dp else 330.dp),
                            shape = if (isTablet) RoundedCornerShape(16.dp) else PREVIEW_CARD_SHAPE
                        )
                    }
                }
            }
        } else {
            LazyRow(
                state = galleryState,
                flingBehavior = snapping,
                contentPadding = PaddingValues(horizontal = hPad),
                horizontalArrangement = Arrangement.spacedBy(previewSpacing),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (promoVideo != null) {
                    item(
                        key = "promo-video-card",
                        contentType = "detail-promo-video"
                    ) {
                        PreviewPromoVideoCard(
                            promoVideo = promoVideo,
                            videoSession = videoSession,
                            fallbackThumbnailUrl = fallbackThumbnailUrl,
                            galleryHeight = galleryHeight,
                            allowInlineVideo = allowInlineVideo,
                            embedFailed = inlineVideoEmbedFailed,
                            onEmbedFailed = onInlineVideoEmbedFailed,
                            onOpenLightbox = { onOpenMediaAt(0) },
                            palette = palette
                        )
                    }
                }

                itemsIndexed(
                    items = screenshots,
                    key = { _, item -> item.url },
                    contentType = { _, _ -> "detail-screenshot" }
                ) { index, item ->
                    PreviewScreenshotCard(
                        media = item,
                        galleryHeight = galleryHeight,
                        isLandscapeDominant = isLandscapeDominant,
                        palette = palette,
                        index = index,
                        onDimensionsDecoded = { w, h ->
                            if (w > 0 && h > 0) {
                                detectedRatios[item.url] = w.toFloat() / h.toFloat()
                                onReportDimensions(item.url, w, h)
                            }
                        },
                        onAllFallbacksFailed = { onReportFailed(item.url) },
                        onClick = { onOpenMediaAt(videoOffset + index) }
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        SectionHairline(palette)
    }
}

@Composable
private fun PreviewPromoVideoCard(
    promoVideo: PromoVideoMedia,
    videoSession: PromoVideoSession?,
    fallbackThumbnailUrl: String?,
    galleryHeight: Dp,
    allowInlineVideo: Boolean,
    embedFailed: Boolean,
    onEmbedFailed: () -> Unit,
    onOpenLightbox: () -> Unit,
    palette: DetailPalette
) {
    val context = LocalContext.current
    val sanitizedVideoId = remember(promoVideo.youtubeVideoId) {
        sanitizeYouTubeVideoId(promoVideo.youtubeVideoId)
    }
    val hasPlayableSource = remember(promoVideo.videoUrl, sanitizedVideoId) {
        isDirectMediaUrl(promoVideo.videoUrl) || sanitizedVideoId != null
    }
    val posterUrl = remember(promoVideo.thumbnailUrl, fallbackThumbnailUrl, sanitizedVideoId) {
        promoVideo.thumbnailUrl?.takeIf { it.isNotBlank() }
            ?: fallbackThumbnailUrl?.takeIf { it.isNotBlank() }
            ?: sanitizedVideoId?.let { "https://img.youtube.com/vi/$it/hqdefault.jpg" }
    }

    val isTablet = LocalAppWindowLayout.current.isTablet
    val cardShape = if (isTablet) RoundedCornerShape(16.dp) else PREVIEW_CARD_SHAPE
    val targetAspect = videoSession?.effectiveDisplayAspectRatio(
        fallbackAspect = promoVideo.aspectRatio,
        forInlineCard = true
    ) ?: (promoVideo.aspectRatio.takeIf { it.isFinite() && it in 0.35f..3.0f } ?: (16f / 9f))
    val maxCardWidth = if (isTablet) 440.dp else 360.dp
    val rawWidth = galleryHeight * targetAspect
    val (targetWidth, targetHeight) = if (rawWidth > maxCardWidth) {
        maxCardWidth to (maxCardWidth / targetAspect).coerceAtMost(galleryHeight)
    } else {
        rawWidth to galleryHeight
    }
    val cardWidth by animateDpAsState(
        targetValue = targetWidth,
        animationSpec = spring(dampingRatio = 0.84f, stiffness = 420f),
        label = "promoCardW"
    )
    val cardHeight by animateDpAsState(
        targetValue = targetHeight,
        animationSpec = spring(dampingRatio = 0.84f, stiffness = 420f),
        label = "promoCardH"
    )

    val glassConfig = LocalLiquidGlassConfig.current
    val buttonsStyle = glassConfig.buttonsAndPillsStyle
    val inlineVideoBackdrop = rememberLayerBackdrop()
    val effectiveBackdrop = inlineVideoBackdrop
    val sessionStarted = videoSession?.hasStarted == true

    Box(
        modifier = Modifier.height(galleryHeight),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(width = cardWidth, height = cardHeight)
                .clip(cardShape)
                .background(if (sessionStarted) Color.Black else palette.secondarySurface)
                .border(0.5.dp, palette.hairline, cardShape)
                .clickable(
                    enabled = !sessionStarted,
                    role = Role.Button,
                    onClickLabel = stringResource(R.string.detail_open_trailer_preview_cd)
                ) {
                    onOpenLightbox()
                },
            contentAlignment = Alignment.Center
        ) {
            if (videoSession != null && !embedFailed && hasPlayableSource) {
                PromoVideoPlayer(
                    videoUrl = promoVideo.videoUrl,
                    posterUrl = posterUrl,
                    isActive = allowInlineVideo,
                    isMuted = videoSession.isMuted,
                    onToggleMute = { videoSession.toggleMute() },
                    backdrop = inlineVideoBackdrop,
                    mediaBackdrop = inlineVideoBackdrop,
                    showSeekBar = false,
                    cornerRadius = if (isTablet) 16.dp else 20.dp,
                    onTapVideo = if (!sessionStarted) onOpenLightbox else null,
                    youtubeVideoIdHint = sanitizedVideoId,
                    autoPlay = false,
                    initialEmbedFailed = embedFailed,
                    onEmbedFailed = {
                        onEmbedFailed()
                        onOpenLightbox()
                    },
                    surfaceOwner = PromoVideoSurfaceOwner.INLINE,
                    session = videoSession,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(
                            if (glassConfig.needsButtonsLiveBackdrop) {
                                Modifier.layerBackdrop(inlineVideoBackdrop)
                            } else {
                                Modifier
                            }
                        )
                        .background(palette.secondarySurface)
                ) {
                    if (!posterUrl.isNullOrBlank()) {
                        val density = LocalDensity.current
                        val cardWPx = with(density) { targetWidth.roundToPx() }.coerceAtLeast(1)
                        val cardHPx = with(density) { targetHeight.roundToPx() }.coerceAtLeast(1)
                        val request = remember(context, posterUrl, cardWPx, cardHPx) {
                            ImageRequest.Builder(context)
                                .data(posterUrl)
                                .size(cardWPx, cardHPx)
                                .precision(Precision.INEXACT)
                                .scale(Scale.FILL)
                                .crossfade(200)
                                .build()
                        }
                        val painter = rememberAsyncImagePainter(
                            model = request,
                            contentScale = ContentScale.Crop,
                            filterQuality = FilterQuality.Low
                        )
                        if (painter.state !is AsyncImagePainter.State.Success) {
                            IosShimmerBox(modifier = Modifier.fillMaxSize(), shape = cardShape)
                        }
                        Image(
                            painter = painter,
                            contentDescription = stringResource(R.string.detail_app_preview_video_cd),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                val solidPillModifier = Modifier
                    .shadow(
                        elevation = 10.dp,
                        shape = CircleShape,
                        clip = false,
                        ambientColor = Color.Black.copy(alpha = 0.30f),
                        spotColor = Color.Black.copy(alpha = 0.30f)
                    )
                    .clip(CircleShape)
                    .background(Color(0xFF1C1C1E).copy(alpha = 0.94f))
                    .border(0.75.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                val watchTrailerSurfaceModifier = when {
                    buttonsStyle == GlassSurfaceStyle.SOLID -> solidPillModifier
                    buttonsStyle == GlassSurfaceStyle.FROSTED -> Modifier.drawBackdrop(
                        backdrop = effectiveBackdrop,
                        shape = { CircleShape },
                        effects = {
                            vibrancy()
                            blur(10.dp.toPx())
                        },
                        highlight = {
                            Highlight(
                                width = 0.85.dp,
                                alpha = 0.75f,
                                style = HighlightStyle.Default
                            )
                        },
                        shadow = {
                            Shadow(
                                radius = 12.dp,
                                offset = DpOffset(0.dp, 4.dp),
                                color = Color.Black.copy(alpha = 0.30f)
                            )
                        },
                        onDrawSurface = {
                            drawRect(Color.Black.copy(alpha = 0.48f))
                        }
                    )
                    else -> Modifier.drawBackdrop(
                        backdrop = effectiveBackdrop,
                        shape = { CircleShape },
                        effects = {
                            vibrancy()
                            blur(10.dp.toPx())
                            lens(
                                refractionHeight = 10.dp.toPx(),
                                refractionAmount = 18.dp.toPx(),
                                depthEffect = true,
                                chromaticAberration = true
                            )
                        },
                        highlight = {
                            Highlight(
                                width = 0.85.dp,
                                alpha = 0.85f,
                                style = HighlightStyle.Default
                            )
                        },
                        shadow = {
                            Shadow(
                                radius = 12.dp,
                                offset = DpOffset(0.dp, 4.dp),
                                color = Color.Black.copy(alpha = 0.30f)
                            )
                        },
                        onDrawSurface = {
                            drawRect(Color.Black.copy(alpha = 0.42f))
                        }
                    )
                }
                Row(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .then(watchTrailerSurfaceModifier)
                        .clickable(
                            role = Role.Button,
                            onClickLabel = stringResource(R.string.detail_watch_trailer)
                        ) {
                            if (embedFailed) {
                                openVideoExternally(context, promoVideo.videoUrl)
                            } else {
                                onOpenLightbox()
                            }
                        }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = stringResource(R.string.detail_watch_trailer),
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // Corner Expand button to open Lightbox Item 0 — keeps live video backdrop refraction
            IosLiquidGlassCircleButton(
                icon = Icons.Rounded.OpenInFull,
                contentDescription = stringResource(R.string.detail_expand_trailer_cd),
                onClick = { onOpenLightbox() },
                backdrop = inlineVideoBackdrop,
                isActive = true,
                size = 32.dp,
                iconSize = 15.dp,
                iconTint = Color.White,
                surfaceColor = Color.Black.copy(alpha = 0.34f),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
            )
        }
    }
}

@Composable
private fun PreviewScreenshotCard(
    media: ScreenshotMedia,
    galleryHeight: Dp,
    isLandscapeDominant: Boolean,
    palette: DetailPalette,
    index: Int,
    onDimensionsDecoded: (Int, Int) -> Unit,
    onAllFallbacksFailed: () -> Unit,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val candidateUrls = remember(media.url, media.nonWebpFallbackUrl, media.fallbackUrl) {
        listOf(
            media.url,
            media.nonWebpFallbackUrl,
            media.fallbackUrl,
            rawPlayImageUrl(media.url)
        ).map { it.trim() }.filter { it.isNotBlank() }.distinct()
    }
    var fallbackAttempt by remember(media.url) { mutableIntStateOf(0) }
    val activeUrl = candidateUrls.getOrNull(fallbackAttempt) ?: media.url

    val isTablet = LocalAppWindowLayout.current.isTablet
    val density = LocalDensity.current
    val maxDecodeW = if (isTablet) 440.dp else 360.dp
    val maxDecodeH = if (isTablet) 276.dp else 330.dp
    val maxShotWidthPx = with(density) { maxDecodeW.roundToPx() }.coerceAtLeast(1)
    val maxShotHeightPx = with(density) { maxDecodeH.roundToPx() }.coerceAtLeast(1)
    val request = remember(context, activeUrl, maxShotWidthPx, maxShotHeightPx) {
        ImageRequest.Builder(context)
            .data(activeUrl)
            .size(maxShotWidthPx, maxShotHeightPx)
            .precision(Precision.INEXACT)
            .scale(Scale.FIT)
            .crossfade(220)
            .build()
    }
    val painter = rememberAsyncImagePainter(
        model = request,
        contentScale = ContentScale.Crop,
        filterQuality = FilterQuality.High
    )
    val state = painter.state

    var decodedAspectRatio by remember(media.url) {
        mutableStateOf(
            media.aspectRatio
                ?: if (media.width > 0 && media.height > 0) {
                    media.width.toFloat() / media.height.toFloat()
                } else {
                    null
                }
        )
    }

    val currentOnDimensions by rememberUpdatedState(onDimensionsDecoded)
    val currentOnFailed by rememberUpdatedState(onAllFallbacksFailed)

    LaunchedEffect(state, fallbackAttempt) {
        when (state) {
            is AsyncImagePainter.State.Success -> {
                val drawable = state.result.drawable
                val w = drawable.intrinsicWidth.takeIf { it > 0 }
                    ?: state.painter.intrinsicSize.width
                        .takeIf { it.isFinite() && it > 0f }
                        ?.roundToInt()
                    ?: 0
                val h = drawable.intrinsicHeight.takeIf { it > 0 }
                    ?: state.painter.intrinsicSize.height
                        .takeIf { it.isFinite() && it > 0f }
                        ?.roundToInt()
                    ?: 0
                if (w > 0 && h > 0) {
                    decodedAspectRatio = w.toFloat() / h.toFloat()
                    currentOnDimensions(w, h)
                }
            }
            is AsyncImagePainter.State.Error -> {
                if (fallbackAttempt < candidateUrls.lastIndex) {
                    fallbackAttempt += 1
                } else {
                    currentOnFailed()
                }
            }
            else -> Unit
        }
    }

    val resolvedAspectRatio = (
        decodedAspectRatio ?: when (media.orientation) {
            ScreenshotOrientation.LANDSCAPE -> 16f / 9f
            ScreenshotOrientation.SQUARE -> 1f
            ScreenshotOrientation.PORTRAIT -> 9f / 16f
            ScreenshotOrientation.UNKNOWN -> if (isLandscapeDominant) 16f / 9f else 9f / 16f
        }
        ).coerceIn(0.35f, 3.0f)

    val cardShape = if (isTablet) RoundedCornerShape(16.dp) else PREVIEW_CARD_SHAPE
    val maxCardWidth = if (isTablet) 440.dp else 360.dp
    val rawWidth = galleryHeight * resolvedAspectRatio
    val (cardWidth, cardHeight) = if (rawWidth > maxCardWidth) {
        maxCardWidth to (maxCardWidth / resolvedAspectRatio).coerceAtMost(galleryHeight)
    } else {
        rawWidth to galleryHeight
    }

    Box(
        modifier = Modifier.height(galleryHeight),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(width = cardWidth, height = cardHeight)
                .clip(cardShape)
                .background(palette.secondarySurface)
                .border(0.5.dp, palette.hairline, cardShape)
                .clickable(
                    role = Role.Image,
                    onClickLabel = stringResource(R.string.detail_view_screenshot_cd, index + 1),
                    onClick = onClick
                ),
            contentAlignment = Alignment.Center
        ) {
            if (state !is AsyncImagePainter.State.Success && state !is AsyncImagePainter.State.Error) {
                IosShimmerBox(modifier = Modifier.fillMaxSize(), shape = cardShape)
            }
            Image(
                painter = painter,
                contentDescription = stringResource(R.string.detail_screenshot_cd, index + 1),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

/* ========================================================================== *
 * 6. Description + Developer Row + Genre Chips
 * ========================================================================== */

@Composable
private fun DetailDescriptionAndDeveloperSection(
    uiState: AppDetailUiState,
    preferredLangCode: String,
    favoriteLangCodes: Set<String>,
    onSelectLanguage: (String) -> Unit,
    onToggleFavoriteLanguage: (String) -> Unit,
    palette: DetailPalette,
    onOpenDeveloper: (String) -> Unit,
    onOpenShelf: (String) -> Unit
) {
    val hPad = detailHorizontalPadding()
    val scope = rememberCoroutineScope()
    var activeLangCode by remember(uiState.packageName, preferredLangCode) {
        mutableStateOf(TranslationRepository.findLanguage(preferredLangCode).code)
    }
    var translatedDesc by remember(uiState.packageName, uiState.description, activeLangCode) {
        mutableStateOf(
            TranslationRepository.peekCachedSectionTranslation(
                packageName = uiState.packageName,
                sectionKey = "description",
                targetLangCode = activeLangCode
            )
        )
    }
    var showingTranslated by remember(uiState.packageName) { mutableStateOf(false) }
    var isTranslating by remember(uiState.packageName) { mutableStateOf(false) }
    var translateError by remember(uiState.packageName) { mutableStateOf(false) }

    fun triggerTranslation(targetLang: String) {
        activeLangCode = targetLang
        val cached = TranslationRepository.peekCachedSectionTranslation(
            packageName = uiState.packageName,
            sectionKey = "description",
            targetLangCode = targetLang
        )
        if (!cached.isNullOrBlank()) {
            translatedDesc = cached
            showingTranslated = true
            translateError = false
            return
        }
        isTranslating = true
        translateError = false
        scope.launch {
            val result = TranslationRepository.translateLongText(
                packageName = uiState.packageName,
                sectionKey = "description",
                text = uiState.description,
                targetLangCode = targetLang
            )
            isTranslating = false
            val text = result.getOrNull()
            if (!text.isNullOrBlank()) {
                translatedDesc = text
                showingTranslated = true
                translateError = false
            } else {
                translateError = true
            }
        }
    }

    val displayedDescription = if (showingTranslated && !translatedDesc.isNullOrBlank()) {
        translatedDesc!!
    } else {
        uiState.description
    }
    val textDirOverride = if (showingTranslated && !translatedDesc.isNullOrBlank()) {
        if (TranslationRepository.isRtlLanguage(activeLangCode)) TextDirection.Rtl else TextDirection.Ltr
    } else {
        null
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 18.dp, bottom = 18.dp)
    ) {
        if (uiState.description.isNotBlank()) {
            ExpandableInlineFadeText(
                text = displayedDescription,
                maxLines = 3,
                palette = palette,
                stateKey = "desc:${uiState.packageName}:${if (showingTranslated) activeLangCode else "orig"}",
                textDirectionOverride = textDirOverride,
                modifier = Modifier.padding(horizontal = hPad)
            )
            DetailSectionTranslateRow(
                isTranslating = isTranslating,
                isShowingTranslated = showingTranslated && !translatedDesc.isNullOrBlank(),
                hasError = translateError,
                selectedLangCode = activeLangCode,
                favoriteLangCodes = favoriteLangCodes,
                palette = palette,
                onToggleTranslate = {
                    if (isTranslating) return@DetailSectionTranslateRow
                    if (showingTranslated && !translatedDesc.isNullOrBlank()) {
                        showingTranslated = false
                    } else {
                        triggerTranslation(activeLangCode)
                    }
                },
                onSelectLanguage = { code ->
                    onSelectLanguage(code)
                    triggerTranslation(code)
                },
                onToggleFavorite = onToggleFavoriteLanguage,
                modifier = Modifier
                    .padding(horizontal = hPad)
                    .padding(top = 8.dp)
            )
        }

        if (uiState.developerName.isNotBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = if (uiState.description.isNotBlank()) 18.dp else 0.dp)
                    .padding(horizontal = hPad)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onOpenDeveloper(uiState.developerName) }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = uiState.developerName,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.blue,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.detail_developer),
                        fontSize = 13.sp,
                        color = palette.secondaryText
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = stringResource(R.string.detail_view_developer_apps_cd),
                    tint = palette.tertiaryText,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        if (uiState.tags.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            LazyRow(
                contentPadding = PaddingValues(horizontal = hPad),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(
                    items = uiState.tags,
                    key = { "${it.label}_${it.feedKey}" },
                    contentType = { "detail-tag-chip" }
                ) { tag ->
                    Box(
                        modifier = Modifier
                            .clip(TAG_CHIP_SHAPE)
                            .border(1.dp, palette.hairline, TAG_CHIP_SHAPE)
                            .background(palette.background)
                            .clickable(enabled = tag.feedKey.isNotBlank()) {
                                onOpenShelf(tag.feedKey)
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = CategoryLocalizer.localizedCategoryName(tag.label),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.primaryText,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

/* ========================================================================== *
 * 7. Editors' Notes
 * ========================================================================== */

@Composable
private fun DetailEditorsNotesSection(
    note: String,
    palette: DetailPalette
) {
    val hPad = detailHorizontalPadding()
    Column(modifier = Modifier.fillMaxWidth()) {
        SectionHairline(palette)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = hPad, vertical = 18.dp)
        ) {
            Text(
                text = stringResource(R.string.detail_editors_notes),
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.3).sp,
                color = palette.primaryText
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = note,
                fontSize = 15.sp,
                lineHeight = 21.sp,
                color = palette.primaryText,
                style = TextStyle(fontFamily = IosFontFamily, textDirection = TextDirection.ContentOrLtr)
            )
        }
    }
}

/* ========================================================================== *
 * 8. Ratings & Reviews
 * ========================================================================== */

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DetailRatingsAndReviewsSection(
    uiState: AppDetailUiState,
    reviewTranslations: Map<String, ReviewTranslationState>,
    preferredLangCode: String,
    favoriteLangCodes: Set<String>,
    palette: DetailPalette,
    onOpenAllReviews: () -> Unit,
    onSetUserRating: (Int) -> Unit,
    onWriteReview: () -> Unit,
    onTranslateReview: (DetailedReview) -> Unit,
    onSelectLanguage: (DetailedReview, String) -> Unit,
    onToggleFavoriteLanguage: (String) -> Unit,
    onAppSupport: () -> Unit
) {
    val isTablet = LocalAppWindowLayout.current.isTablet
    val hPad = detailHorizontalPadding()
    val haptic = LocalHapticFeedback.current
    val hasRating = uiState.ratingCount > 0L || uiState.rating > 0f

    Column(modifier = Modifier.fillMaxWidth()) {
        SectionHairline(palette)

        Spacer(Modifier.height(18.dp))

        SectionTitleWithChevron(
            title = stringResource(R.string.detail_ratings_reviews),
            showChevron = uiState.reviews.isNotEmpty(),
            palette = palette,
            onClick = { if (uiState.reviews.isNotEmpty()) onOpenAllReviews() }
        )

        Spacer(Modifier.height(10.dp))

        // Exact iOS 27 Rating Summary Row (NO 5-bar histogram)
        if (hasRating) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = hPad),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = String.format(Locale.US, "%.1f", uiState.rating.coerceIn(0f, 5f)),
                    fontSize = 56.sp,
                    lineHeight = 60.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-1.5).sp,
                    color = palette.primaryText,
                    style = TextStyle(fontFamily = IosFontFamily, fontFeatureSettings = "tnum")
                )

                Column(horizontalAlignment = Alignment.End) {
                    StarRatingRow(
                        rating = uiState.rating,
                        starSize = 18.dp,
                        filledColor = palette.primaryText,
                        emptyColor = palette.primaryText.copy(alpha = 0.20f)
                    )
                    Spacer(Modifier.height(4.dp))
                    val countText = when {
                        uiState.ratingCountFormatted.isNotBlank() ->
                            stringResource(
                                R.string.detail_ratings_count_fmt,
                                StoreCopyLocalizer.localizedCompactNumber(uiState.ratingCountFormatted)
                            )
                        uiState.ratingCount > 0L ->
                            stringResource(
                                R.string.detail_ratings_count_fmt,
                                StoreCopyLocalizer.localizedCompactNumber(formatCount(uiState.ratingCount))
                            )
                        else -> stringResource(R.string.detail_user_ratings)
                    }
                    Text(
                        text = countText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.secondaryText
                    )
                }
            }
        } else {
            Text(
                text = stringResource(R.string.detail_not_enough_ratings),
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = palette.secondaryText,
                modifier = Modifier.padding(horizontal = hPad, vertical = 4.dp)
            )
        }

        if (uiState.reviews.isNotEmpty()) {
            Spacer(Modifier.height(18.dp))
            Text(
                text = stringResource(R.string.detail_most_helpful_reviews),
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.primaryText,
                modifier = Modifier.padding(horizontal = hPad)
            )
            Spacer(Modifier.height(10.dp))

            val reviewsListState = rememberLazyListState()
            val snapping = rememberSnapFlingBehavior(lazyListState = reviewsListState)

            LazyRow(
                state = reviewsListState,
                flingBehavior = snapping,
                contentPadding = PaddingValues(horizontal = hPad),
                horizontalArrangement = Arrangement.spacedBy(if (isTablet) 14.dp else 12.dp)
            ) {
                items(
                    items = uiState.reviews,
                    key = { it.id },
                    contentType = { "detail-review-card" }
                ) { review ->
                    DetailReviewCard(
                        review = review,
                        translationState = reviewTranslations[review.id],
                        preferredLangCode = preferredLangCode,
                        favoriteLangCodes = favoriteLangCodes,
                        palette = palette,
                        onTranslateClick = { onTranslateReview(review) },
                        onSelectLanguage = { code -> onSelectLanguage(review, code) },
                        onToggleFavoriteLanguage = onToggleFavoriteLanguage,
                        modifier = Modifier.width(if (isTablet) 380.dp else 324.dp),
                        collapsedMaxLines = 4,
                        collapsedReplyMaxLines = 3,
                        fixedCollapsedHeight = 212.dp
                    )
                }
            }
        }

        if (uiState.isGooglePlaySource) {
            Spacer(Modifier.height(22.dp))

            // Centered "Tap to Rate" + 5 interactive 28.dp blue stars
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = hPad),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = stringResource(R.string.detail_tap_to_rate),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.secondaryText
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (star in 1..5) {
                        val selected = star <= uiState.userStarRating
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .clickable(
                                    role = Role.Button,
                                    onClickLabel = stringResource(R.string.detail_rate_stars_cd, star)
                                ) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSetUserRating(star)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (selected) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                contentDescription = stringResource(R.string.detail_rate_star_short_cd, star),
                                tint = palette.blue,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                }
            }
        }

        val hasRealSupportContact = !uiState.developerWebsiteUrl.isNullOrBlank() || !uiState.developerEmail.isNullOrBlank()
        val showWriteReviewBtn = uiState.isGooglePlaySource
        val showAppSupportBtn = uiState.isGooglePlaySource || hasRealSupportContact
        if (showWriteReviewBtn || showAppSupportBtn) {
            Spacer(Modifier.height(16.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = hPad),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (showWriteReviewBtn) {
                    DetailActionChipButton(
                        icon = Icons.Outlined.Edit,
                        label = stringResource(R.string.detail_write_review),
                        palette = palette,
                        onClick = onWriteReview,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (showAppSupportBtn) {
                    DetailActionChipButton(
                        icon = Icons.AutoMirrored.Outlined.HelpOutline,
                        label = stringResource(R.string.detail_app_support),
                        palette = palette,
                        onClick = onAppSupport,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun DetailActionChipButton(
    icon: ImageVector,
    label: String,
    palette: DetailPalette,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .height(42.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(palette.secondarySurface)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = palette.blue,
            modifier = Modifier.size(17.dp)
        )
        Spacer(Modifier.width(7.dp))
        Text(
            text = label,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = palette.blue,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/* ========================================================================== *
 * 9. App Privacy & Accessibility
 * ========================================================================== */

@Composable
private fun DetailPrivacyAndAccessibilitySection(
    uiState: AppDetailUiState,
    palette: DetailPalette,
    onOpenPrivacyModal: () -> Unit,
    onOpenPrivacyPolicy: () -> Unit
) {
    val layout = LocalAppWindowLayout.current
    val hPad = detailHorizontalPadding()
    Column(modifier = Modifier.fillMaxWidth()) {
        SectionHairline(palette)

        Spacer(Modifier.height(18.dp))

        SectionTitleWithChevron(
            title = stringResource(R.string.detail_app_privacy),
            showChevron = true,
            palette = palette,
            onClick = onOpenPrivacyModal
        )

        Spacer(Modifier.height(8.dp))

        val developerDisplay = uiState.developerName.ifBlank { stringResource(R.string.detail_the_developer) }
        val privacyIntroPrefix = stringResource(R.string.detail_privacy_intro_fmt, developerDisplay)
        val privacyPolicyWord = stringResource(R.string.detail_privacy_policy_link)
        val privacyIntro = remember(privacyIntroPrefix, privacyPolicyWord, palette.blue) {
            buildAnnotatedString {
                append(privacyIntroPrefix)
                withLink(
                    LinkAnnotation.Clickable(
                        tag = "privacy_policy",
                        styles = TextLinkStyles(style = SpanStyle(color = palette.blue)),
                        linkInteractionListener = { onOpenPrivacyPolicy() }
                    )
                ) {
                    append(privacyPolicyWord)
                }
                append(".")
            }
        }
        Text(
            text = privacyIntro,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            color = palette.secondaryText,
            modifier = Modifier.padding(horizontal = hPad)
        )

        if (uiState.privacySections.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            if (layout.detailPrivacyColumns > 1) {
                val rows = remember(uiState.privacySections, layout.detailPrivacyColumns) {
                    uiState.privacySections.chunked(layout.detailPrivacyColumns)
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = hPad),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    rows.forEach { rowSections ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            rowSections.forEach { section ->
                                PrivacyCard(
                                    section = section,
                                    palette = palette,
                                    onClick = onOpenPrivacyModal,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 168.dp)
                                )
                            }
                            repeat((layout.detailPrivacyColumns - rowSections.size).coerceAtLeast(0)) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = hPad),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    uiState.privacySections.forEach { section ->
                        PrivacyCard(
                            section = section,
                            palette = palette,
                            onClick = onOpenPrivacyModal
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        val privacyFooterPrefix = stringResource(R.string.detail_privacy_footer_prefix)
        val learnMoreLabel = stringResource(R.string.detail_learn_more)
        val learnMoreText = remember(privacyFooterPrefix, learnMoreLabel, palette.blue) {
            buildAnnotatedString {
                append(privacyFooterPrefix)
                withLink(
                    LinkAnnotation.Clickable(
                        tag = "privacy_learn_more",
                        styles = TextLinkStyles(style = SpanStyle(color = palette.blue)),
                        linkInteractionListener = { onOpenPrivacyModal() }
                    )
                ) {
                    append(learnMoreLabel)
                }
            }
        }
        Text(
            text = learnMoreText,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            color = palette.secondaryText,
            modifier = Modifier.padding(horizontal = hPad)
        )

        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun PrivacyCard(
    section: PrivacySectionData,
    palette: DetailPalette,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cardIcon = when (section.kind) {
        PrivacyCardKind.TRACKING -> Icons.Rounded.Share
        PrivacyCardKind.LINKED -> Icons.Rounded.Person
        PrivacyCardKind.SAFETY_SUMMARY -> Icons.Rounded.VerifiedUser
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (!palette.isDark) {
                    Modifier.shadow(
                        elevation = 8.dp,
                        shape = PRIVACY_CARD_SHAPE,
                        clip = false,
                        ambientColor = Color.Black.copy(alpha = 0.08f),
                        spotColor = Color.Black.copy(alpha = 0.08f)
                    )
                } else {
                    Modifier
                }
            )
            .clip(PRIVACY_CARD_SHAPE)
            .background(palette.elevatedCardSurface)
            .border(0.5.dp, palette.hairline, PRIVACY_CARD_SHAPE)
            .clickable(onClick = onClick)
            .padding(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(palette.blue),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = cardIcon,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(18.dp)
            )
        }

        Spacer(Modifier.height(10.dp))

        Text(
            text = StoreCopyLocalizer.localizedPrivacyTitle(section.title),
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = palette.primaryText,
            textAlign = TextAlign.Center
        )

        Spacer(Modifier.height(4.dp))

        Text(
            text = StoreCopyLocalizer.localizedPrivacyDescription(section.subtitle),
            fontSize = 13.sp,
            lineHeight = 18.sp,
            color = palette.secondaryText,
            textAlign = TextAlign.Center
        )

        if (section.items.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            val rows = remember(section.items) { section.items.chunked(2) }
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                rows.forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PrivacyCategoryCell(
                            item = pair[0],
                            palette = palette,
                            modifier = Modifier.weight(1f)
                        )
                        if (pair.size > 1) {
                            PrivacyCategoryCell(
                                item = pair[1],
                                palette = palette,
                                modifier = Modifier.weight(1f)
                            )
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
private fun PrivacyCategoryCell(
    item: PrivacyCategoryItem,
    palette: DetailPalette,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = privacyIconFor(item.iconType),
            contentDescription = null,
            tint = palette.primaryText.copy(alpha = 0.78f),
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(7.dp))
        Text(
            text = StoreCopyLocalizer.localizedPrivacyTitle(item.label),
            fontSize = 13.sp,
            lineHeight = 16.sp,
            color = palette.primaryText,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun privacyIconFor(type: PrivacyIconType): ImageVector = when (type) {
    PrivacyIconType.PURCHASES -> Icons.Outlined.ShoppingBag
    PrivacyIconType.LOCATION -> Icons.Outlined.LocationOn
    PrivacyIconType.CONTACT_INFO -> Icons.Outlined.Contacts
    PrivacyIconType.USER_CONTENT -> Icons.Outlined.PhotoLibrary
    PrivacyIconType.IDENTIFIERS -> Icons.Outlined.Badge
    PrivacyIconType.USAGE_DATA -> Icons.Outlined.BarChart
    PrivacyIconType.DIAGNOSTICS -> Icons.Outlined.Settings
    PrivacyIconType.FINANCIAL_INFO -> Icons.Outlined.CreditCard
    PrivacyIconType.HEALTH_FITNESS -> Icons.Outlined.FavoriteBorder
    PrivacyIconType.SENSITIVE_INFO -> Icons.Outlined.Lock
    PrivacyIconType.SECURITY_SHIELD -> Icons.Outlined.VerifiedUser
    PrivacyIconType.GENERAL_DATA -> Icons.Outlined.Description
}

/* ========================================================================== *
 * 10. Information Table
 * ========================================================================== */

@Composable
private fun DetailInformationSection(
    uiState: AppDetailUiState,
    palette: DetailPalette,
    onOpenDeveloper: (String) -> Unit,
    onOpenShelf: (String) -> Unit,
    onOpenWebsite: (String) -> Unit,
    onOpenPrivacyPolicy: (String) -> Unit,
    onReportProblem: () -> Unit
) {
    val layout = LocalAppWindowLayout.current
    val hPad = detailHorizontalPadding()
    val useTwoColumns = layout.detailInfoColumns > 1
    val cellHPad = if (useTwoColumns) 0.dp else hPad
    var compatibilityExpanded by remember(uiState.packageName) { mutableStateOf(false) }
    var languagesExpanded by remember(uiState.packageName) { mutableStateOf(false) }
    var ageExpanded by remember(uiState.packageName) { mutableStateOf(false) }
    var iapExpanded by remember(uiState.packageName) { mutableStateOf(false) }

    val sellerClick = uiState.developerName
        .takeIf { it.isNotBlank() }
        ?.let { dev -> { onOpenDeveloper(dev) } }
    val requiresAndroidLine = if (uiState.minAndroidVersion.isNotBlank()) {
        stringResource(R.string.detail_compat_requires_android_fmt, uiState.minAndroidVersion)
    } else {
        ""
    }
    val supportedAbisLine = if (uiState.supportedAbis.isNotEmpty()) {
        stringResource(
            R.string.detail_compat_supported_abis_fmt,
            uiState.supportedAbis.joinToString(", ")
        )
    } else {
        ""
    }
    val compatExpandedLines = buildList {
        if (requiresAndroidLine.isNotBlank()) add(requiresAndroidLine)
        if (supportedAbisLine.isNotBlank()) add(supportedAbisLine)
        val reason = uiState.compatibilityReason?.trim().orEmpty()
        if (reason.isNotBlank() &&
            none { it.contains(reason, ignoreCase = true) }
        ) {
            add(reason)
        }
    }.joinToString("\n")
    val showCompatibilityRow = uiState.compatibilityState != AppCompatibilityState.UNKNOWN ||
        uiState.minAndroidVersion.isNotBlank() ||
        uiState.supportedAbis.isNotEmpty()
    val compatibilityRowValue = when (uiState.compatibilityState) {
        AppCompatibilityState.INCOMPATIBLE -> stringResource(R.string.detail_compat_incompatible)
        AppCompatibilityState.COMPATIBLE -> stringResource(R.string.detail_works_on_device)
        AppCompatibilityState.UNKNOWN -> requiresAndroidLine.ifBlank { supportedAbisLine }
    }
    val canExpandCompatibility = when (uiState.compatibilityState) {
        AppCompatibilityState.INCOMPATIBLE -> compatExpandedLines.isNotBlank()
        AppCompatibilityState.COMPATIBLE -> compatExpandedLines.isNotBlank()
        AppCompatibilityState.UNKNOWN ->
            requiresAndroidLine.isNotBlank() && supportedAbisLine.isNotBlank()
    }
    val compatibilityExpandedText = if (uiState.compatibilityState == AppCompatibilityState.UNKNOWN) {
        supportedAbisLine
    } else {
        compatExpandedLines
    }
    val localizedPrimaryLang = if (uiState.languagesSummary.isNotBlank()) {
        StoreCopyLocalizer.localizedLanguageName(uiState.languagesSummary)
    } else {
        ""
    }
    val languagesSummaryValue = if (uiState.additionalLanguagesCount > 0 && localizedPrimaryLang.isNotBlank()) {
        stringResource(
            R.string.detail_and_more_languages_fmt,
            localizedPrimaryLang,
            uiState.additionalLanguagesCount
        )
    } else {
        localizedPrimaryLang
    }
    val langFeedKey = uiState.languageFeedKey?.takeIf { it.isNotBlank() }
    val canExpandLanguages = uiState.additionalLanguagesCount > 0 && uiState.languagesExpanded.isNotBlank()
    val ageValue = when {
        uiState.ageRating.isBlank() -> ""
        uiState.ageRating.equals("Everyone", ignoreCase = true) -> stringResource(R.string.detail_everyone)
        else -> uiState.ageRating
    }
    val ageFeedKey = uiState.ageRatingFeedKey?.takeIf { it.isNotBlank() }
    val canExpandAge = uiState.ageRatingDetail.isNotBlank()
    val offersIap = uiState.offersIap
    val iapValue = when (offersIap) {
        true -> stringResource(R.string.detail_yes)
        false -> stringResource(R.string.detail_no)
        null -> ""
    }
    val iapDetail = uiState.iapRangeText.orEmpty()
    val websiteUrl = uiState.developerWebsiteUrl
    val policyUrl = uiState.privacyPolicyUrl
    val reportProblemAnchor = rememberIosMorphMenuAnchor()
    var showReportConfirm by remember(uiState.packageName) { mutableStateOf(false) }

    val cells = buildList<@Composable () -> Unit> {
        if (uiState.developerName.isNotBlank()) {
            add {
                InfoKeyValueRow(
                    label = stringResource(R.string.detail_seller),
                    value = uiState.developerName,
                    palette = palette,
                    onClick = sellerClick,
                    horizontalPadding = cellHPad
                )
            }
        }
        if (uiState.sizeBytes > 0L && uiState.sizeFormatted.isNotBlank()) {
            add {
                InfoKeyValueRow(
                    label = stringResource(R.string.detail_size),
                    value = uiState.sizeFormatted,
                    palette = palette,
                    horizontalPadding = cellHPad
                )
            }
        }
        if (uiState.categoryName.isNotBlank()) {
            val categoryClick = uiState.categoryFeedKey
                ?.takeIf { it.isNotBlank() }
                ?.let { feedKey -> { onOpenShelf(feedKey) } }
            add {
                InfoKeyValueRow(
                    label = stringResource(R.string.detail_category),
                    value = CategoryLocalizer.localizedCategoryName(uiState.categoryName),
                    palette = palette,
                    onClick = categoryClick,
                    horizontalPadding = cellHPad
                )
            }
        }
        if (showCompatibilityRow && compatibilityRowValue.isNotBlank()) {
            add {
                InfoExpandableRow(
                    label = stringResource(R.string.detail_compatibility),
                    value = compatibilityRowValue,
                    valueColor = if (uiState.compatibilityState == AppCompatibilityState.INCOMPATIBLE) {
                        Color(0xFFFF3B30)
                    } else {
                        null
                    },
                    expandedContent = compatibilityExpandedText,
                    canExpand = canExpandCompatibility,
                    expanded = compatibilityExpanded,
                    onToggle = { compatibilityExpanded = !compatibilityExpanded },
                    palette = palette,
                    horizontalPadding = cellHPad
                )
            }
        }
        if (languagesSummaryValue.isNotBlank()) {
            add {
                InfoExpandableRow(
                    label = stringResource(R.string.detail_languages),
                    value = languagesSummaryValue,
                    expandedContent = StoreCopyLocalizer.localizedLanguageName(uiState.languagesExpanded),
                    canExpand = canExpandLanguages,
                    expanded = languagesExpanded,
                    onToggle = {
                        if (canExpandLanguages) {
                            languagesExpanded = !languagesExpanded
                        } else if (langFeedKey != null) {
                            onOpenShelf(langFeedKey)
                        }
                    },
                    onNavigateFallback = if (!canExpandLanguages && langFeedKey != null) {
                        { onOpenShelf(langFeedKey) }
                    } else {
                        null
                    },
                    actionLinkLabel = if (langFeedKey != null && localizedPrimaryLang.isNotBlank()) {
                        stringResource(
                            R.string.detail_explore_apps_in_fmt,
                            localizedPrimaryLang
                        )
                    } else {
                        null
                    },
                    onActionLinkClick = langFeedKey?.let { key -> { onOpenShelf(key) } },
                    palette = palette,
                    horizontalPadding = cellHPad
                )
            }
        }
        if (ageValue.isNotBlank()) {
            add {
                InfoExpandableRow(
                    label = stringResource(R.string.detail_age_rating),
                    value = ageValue,
                    expandedContent = uiState.ageRatingDetail,
                    canExpand = canExpandAge,
                    expanded = ageExpanded,
                    onToggle = {
                        if (canExpandAge) {
                            ageExpanded = !ageExpanded
                        } else if (ageFeedKey != null) {
                            onOpenShelf(ageFeedKey)
                        }
                    },
                    onNavigateFallback = if (!canExpandAge && ageFeedKey != null) {
                        { onOpenShelf(ageFeedKey) }
                    } else {
                        null
                    },
                    actionLinkLabel = if (ageFeedKey != null) {
                        stringResource(R.string.detail_browse_age_apps_fmt, ageValue)
                    } else {
                        null
                    },
                    onActionLinkClick = ageFeedKey?.let { key -> { onOpenShelf(key) } },
                    palette = palette,
                    horizontalPadding = cellHPad
                )
            }
        }
        if (offersIap != null) {
            add {
                InfoExpandableRow(
                    label = stringResource(R.string.detail_in_app_purchases),
                    value = iapValue,
                    expandedContent = iapDetail,
                    canExpand = offersIap && iapDetail.isNotBlank(),
                    expanded = iapExpanded,
                    onToggle = { iapExpanded = !iapExpanded },
                    palette = palette,
                    horizontalPadding = cellHPad
                )
            }
        }
        if (uiState.copyrightText.isNotBlank()) {
            add {
                InfoKeyValueRow(
                    label = stringResource(R.string.detail_copyright),
                    value = uiState.copyrightText,
                    palette = palette,
                    horizontalPadding = cellHPad
                )
            }
        }
        if (!websiteUrl.isNullOrBlank()) {
            add {
                InfoActionLinkRow(
                    label = stringResource(R.string.detail_developer_website),
                    icon = Icons.Outlined.Language,
                    palette = palette,
                    horizontalPadding = cellHPad,
                    onClick = { onOpenWebsite(websiteUrl) }
                )
            }
        }
        if (!policyUrl.isNullOrBlank()) {
            add {
                InfoActionLinkRow(
                    label = stringResource(R.string.detail_privacy_policy),
                    icon = Icons.Outlined.PrivacyTip,
                    palette = palette,
                    horizontalPadding = cellHPad,
                    onClick = { onOpenPrivacyPolicy(policyUrl) }
                )
            }
        }
        if (uiState.isGooglePlaySource) {
            add {
                Box(modifier = Modifier.fillMaxWidth()) {
                    InfoActionLinkRow(
                        label = stringResource(R.string.detail_report_problem),
                        icon = Icons.Outlined.ReportProblem,
                        palette = palette,
                        modifier = Modifier.morphMenuAnchor(reportProblemAnchor),
                        horizontalPadding = cellHPad,
                        onClick = { showReportConfirm = true }
                    )

                    ReportProblemMorphMenu(
                        expanded = showReportConfirm,
                        palette = palette,
                        anchor = reportProblemAnchor,
                        onDismiss = { showReportConfirm = false },
                        onConfirm = {
                            showReportConfirm = false
                            onReportProblem()
                        }
                    )
                }
            }
        }
    }
    if (cells.isEmpty()) return

    Column(modifier = Modifier.fillMaxWidth()) {
        SectionHairline(palette)

        Spacer(Modifier.height(18.dp))

        Text(
            text = stringResource(R.string.detail_information),
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.3).sp,
            color = palette.primaryText,
            modifier = Modifier.padding(horizontal = hPad)
        )

        Spacer(Modifier.height(6.dp))

        if (useTwoColumns) {
            val pairedRows = cells.chunked(2)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = hPad)
            ) {
                pairedRows.forEachIndexed { rowIdx, rowCells ->
                    val isLastRow = rowIdx == pairedRows.lastIndex
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(28.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        rowCells.forEach { renderCell ->
                            Column(modifier = Modifier.weight(1f)) {
                                renderCell()
                                if (!isLastRow) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(0.5.dp)
                                            .background(palette.hairline)
                                    )
                                }
                            }
                        }
                        if (rowCells.size == 1) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        } else {
            cells.forEachIndexed { index, renderCell ->
                if (index > 0) {
                    SectionHairline(palette)
                }
                renderCell()
            }
        }

        Spacer(Modifier.height(10.dp))
    }
}

@Composable
private fun InfoKeyValueRow(
    label: String,
    value: String,
    palette: DetailPalette,
    onClick: (() -> Unit)? = null,
    horizontalPadding: Dp = detailHorizontalPadding()
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) {
                    Modifier.clickable(role = Role.Button, onClick = onClick)
                } else {
                    Modifier
                }
            )
            .padding(horizontal = horizontalPadding, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 15.sp,
            color = palette.secondaryText,
            modifier = Modifier.widthIn(min = 104.dp)
        )
        Spacer(Modifier.width(12.dp))
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = value,
                fontSize = 15.sp,
                color = if (onClick != null) palette.blue else palette.primaryText,
                textAlign = TextAlign.End,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (onClick != null) {
                Spacer(Modifier.width(3.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = stringResource(R.string.common_open_item, label),
                    tint = palette.tertiaryText,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun InfoExpandableRow(
    label: String,
    value: String,
    expandedContent: String,
    canExpand: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    palette: DetailPalette,
    valueColor: Color? = null,
    onNavigateFallback: (() -> Unit)? = null,
    actionLinkLabel: String? = null,
    onActionLinkClick: (() -> Unit)? = null,
    horizontalPadding: Dp = detailHorizontalPadding()
) {
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(durationMillis = 180),
        label = "infoRowChevron"
    )
    val isClickable = canExpand || onNavigateFallback != null

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                enabled = isClickable,
                role = Role.Button,
                onClick = {
                    if (canExpand) onToggle() else onNavigateFallback?.invoke()
                }
            )
            .padding(horizontal = horizontalPadding, vertical = 13.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                fontSize = 15.sp,
                color = palette.secondaryText
            )
            Spacer(Modifier.width(12.dp))
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = value,
                    fontSize = 15.sp,
                    color = valueColor ?: if (!canExpand && onNavigateFallback != null) {
                        palette.blue
                    } else {
                        palette.primaryText
                    },
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (canExpand) {
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = stringResource(
                            if (expanded) R.string.common_collapse_item else R.string.common_expand_item,
                            label
                        ),
                        tint = palette.secondaryText,
                        modifier = Modifier
                            .size(18.dp)
                            .graphicsLayer { rotationZ = chevronRotation }
                    )
                } else if (onNavigateFallback != null) {
                    Spacer(Modifier.width(3.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = stringResource(R.string.common_open_item, label),
                        tint = palette.tertiaryText,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = canExpand && expanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Column(modifier = Modifier.padding(top = 8.dp)) {
                Text(
                    text = expandedContent,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    color = palette.secondaryText
                )
                if (!actionLinkLabel.isNullOrBlank() && onActionLinkClick != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = actionLinkLabel,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.blue,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(role = Role.Button, onClick = onActionLinkClick)
                            .padding(vertical = 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun InfoActionLinkRow(
    label: String,
    icon: ImageVector,
    palette: DetailPalette,
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = detailHorizontalPadding(),
    onClick: () -> Unit
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = horizontalPadding, vertical = 13.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 15.sp,
            color = palette.blue
        )
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = palette.blue,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun ReportProblemMorphMenu(
    expanded: Boolean,
    palette: DetailPalette,
    anchor: IosMorphMenuAnchor,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val primaryText = if (palette.isDark) Color.White else Color(0xFF000000)
    val secondaryText = if (palette.isDark) Color(0xFFB4B4BC) else Color(0xFF6E6E73)
    val cancelBg = if (palette.isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.08f)

    IosLiquidGlassMorphMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        anchor = anchor,
        anchorCornerRadiusDp = 16.dp,
        targetCornerRadiusDp = 22.dp,
        horizontalAlignment = MorphMenuAlignment.Center,
        preferAbove = true,
        hideAnchorWhenOpen = false
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 228.dp, max = 284.dp)
                .padding(15.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = stringResource(R.string.detail_report_problem),
                color = primaryText,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(5.dp))
            Text(
                text = stringResource(R.string.detail_report_dialog_message),
                color = secondaryText,
                fontSize = 12.5.sp,
                lineHeight = 17.sp,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(13.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .clip(CircleShape)
                        .background(cancelBg)
                        .pressScale(0.96f)
                        .clickable(role = Role.Button, onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.action_cancel),
                        color = primaryText,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1.2f)
                        .height(38.dp)
                        .clip(CircleShape)
                        .background(palette.blue)
                        .pressScale(0.96f)
                        .clickable(role = Role.Button, onClick = onConfirm),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.detail_open_google_play),
                        color = Color.White,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/* ========================================================================== *
 * 11. More by <Developer> & You Might Also Like
 * ========================================================================== */

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DetailRelatedAppsShelf(
    title: String,
    apps: List<AppInfo>,
    adaptiveRowCount: Int,
    showChevron: Boolean,
    palette: DetailPalette,
    onHeaderClick: () -> Unit,
    onAppClick: (AppInfo) -> Unit
) {
    val layout = LocalAppWindowLayout.current
    val hPad = detailHorizontalPadding()
    val rowsPerColumn = adaptiveRowCount.coerceIn(1, 3)
    val columns = remember(apps, rowsPerColumn) { apps.chunked(rowsPerColumn) }
    val rowListState = rememberLazyListState()
    val snapping = rememberSnapFlingBehavior(lazyListState = rowListState)

    Column(modifier = Modifier.fillMaxWidth()) {
        SectionHairline(palette)
        Spacer(Modifier.height(18.dp))

        SectionTitleWithChevron(
            title = title,
            showChevron = showChevron,
            palette = palette,
            onClick = onHeaderClick
        )

        Spacer(Modifier.height(8.dp))

        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val spacing = if (layout.isTablet) 18.dp else 16.dp
            val columnWidth = if (layout.isTablet) {
                computeTabletShelfColumnWidth(
                    availableWidth = maxWidth,
                    horizontalPadding = hPad,
                    spacing = spacing,
                    visibleColumns = layout.appListVisibleColumns,
                    totalColumns = columns.size
                )
            } else {
                312.dp
            }
            val iconSize = if (layout.isTablet) 56.dp else 60.dp

            LazyRow(
                state = rowListState,
                flingBehavior = snapping,
                contentPadding = PaddingValues(horizontal = hPad),
                horizontalArrangement = Arrangement.spacedBy(spacing)
            ) {
                itemsIndexed(
                    items = columns,
                    key = { pageIdx, col ->
                        col.joinToString("|") { it.packageName }.ifBlank { "col-$pageIdx" }
                    },
                    contentType = { _, _ -> "detail-shelf-col" }
                ) { _, columnApps ->
                    Column(modifier = Modifier.width(columnWidth)) {
                        columnApps.forEachIndexed { rowIdx, item ->
                            RelatedShelfAppRow(
                                app = item,
                                iconSize = iconSize,
                                showDivider = rowIdx < columnApps.lastIndex,
                                palette = palette,
                                onClick = { onAppClick(item) }
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))
    }
}

@Composable
private fun RelatedShelfAppRow(
    app: AppInfo,
    iconSize: Dp = 60.dp,
    showDivider: Boolean,
    palette: DetailPalette,
    onClick: () -> Unit
) {
    val displayTitle = remember(app.name) { cleanDisplayName(app.name) }
    val rawSubtitle = remember(app.packageName, app.summary, app.category) {
        formatAppRowSubtitle(app)
    }
    val subtitle = CategoryLocalizer.localizedCategoryName(rawSubtitle)

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .appContextClickable(app = app, onClick = onClick)
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SquircleAppIcon(
                url = app.iconUrl,
                name = displayTitle,
                size = iconSize
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = displayTitle,
                    fontSize = 15.sp,
                    lineHeight = 19.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.primaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    fontSize = 13.sp,
                    lineHeight = 17.sp,
                    color = palette.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                GetButton(app = app, compact = true)
                if (app.offersIap == true) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.detail_in_app_purchases),
                        fontSize = 8.5.sp,
                        lineHeight = 10.sp,
                        color = palette.secondaryText,
                        maxLines = 1
                    )
                }
            }
        }

        if (showDivider) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 72.dp)
                    .height(0.5.dp)
                    .background(palette.hairline)
            )
        }
    }
}

/* ========================================================================== *
 * Modals: App Privacy Details (In-Window Smoked Control-Centre Glass)
 * ========================================================================== */

@Composable
private fun PrivacyDetailsModalSheet(
    expanded: Boolean,
    uiState: AppDetailUiState,
    palette: DetailPalette,
    onDismiss: () -> Unit,
    onOpenPolicy: (String) -> Unit
) {
    val primaryText = if (palette.isDark) Color.White else Color(0xFF000000)
    val secondaryText = if (palette.isDark) Color(0xFFB4B4BC) else Color(0xFF6E6E73)
    val hairline = if (palette.isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.08f)
    val closeBtnBg = if (palette.isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.08f)
    val glassCardPalette = remember(palette, hairline, primaryText, secondaryText) {
        palette.copy(
            elevatedCardSurface = if (palette.isDark) {
                Color.White.copy(alpha = 0.08f)
            } else {
                Color.White.copy(alpha = 0.72f)
            },
            hairline = hairline,
            primaryText = primaryText,
            secondaryText = secondaryText
        )
    }

    IosLiquidGlassMorphMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        anchor = null,
        targetCornerRadiusDp = 22.dp
    ) { maxHeightDp ->
        val cappedMaxHeight = (maxHeightDp - 8.dp).coerceAtLeast(220.dp)
        Column(
            modifier = Modifier
                .widthIn(min = 300.dp, max = 380.dp)
                .heightIn(max = cappedMaxHeight)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 16.dp, top = 16.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.detail_app_privacy),
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = primaryText,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(closeBtnBg)
                        .pressScale(0.94f)
                        .clickable(role = Role.Button, onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.common_close),
                        tint = primaryText,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            Text(
                text = stringResource(
                    R.string.detail_privacy_modal_subtitle_fmt,
                    uiState.title.ifBlank { uiState.appInfo.name }
                ),
                fontSize = 13.5.sp,
                lineHeight = 19.sp,
                color = secondaryText,
                modifier = Modifier.padding(horizontal = 20.dp)
            )

            Spacer(Modifier.height(12.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(hairline)
            )

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(
                    items = uiState.privacySections,
                    key = { "${it.kind}_${it.title}" },
                    contentType = { "detail-privacy-card" }
                ) { section ->
                    PrivacyCard(
                        section = section,
                        palette = glassCardPalette,
                        onClick = {}
                    )
                }

                val policyUrl = uiState.privacyPolicyUrl
                if (!policyUrl.isNullOrBlank()) {
                    item(key = "privacy-modal-policy") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp)
                                .clip(CircleShape)
                                .background(palette.blue)
                                .pressScale(0.97f)
                                .clickable(role = Role.Button) { onOpenPolicy(policyUrl) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stringResource(R.string.detail_open_developer_privacy_policy),
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White
                            )
                        }
                    }
                }
            }
        }
    }
}

/* ========================================================================== *
 * Shared UI Primitives & Intent Helpers
 * ========================================================================== */

@Composable
private fun detailHorizontalPadding(): Dp =
    if (LocalAppWindowLayout.current.isTablet) 32.dp else 20.dp

@Composable
private fun SectionHairline(palette: DetailPalette) {
    val hPad = detailHorizontalPadding()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = hPad)
            .height(0.5.dp)
            .background(palette.hairline)
    )
}

@Composable
private fun SectionTitleWithChevron(
    title: String,
    showChevron: Boolean,
    palette: DetailPalette,
    onClick: () -> Unit
) {
    val hPad = detailHorizontalPadding()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (showChevron) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = hPad, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.3).sp,
            color = palette.primaryText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
        if (showChevron) {
            Spacer(Modifier.width(2.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = stringResource(R.string.common_see_all_item, title),
                tint = palette.tertiaryText,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

/**
 * Authentic iOS expandable copy block: clips collapsed text at [maxLines] and
 * overlays an inline horizontal gradient fade into a clickable blue "more" label
 * only when [onTextLayout] reports visual overflow.
 */
@Composable
private fun ExpandableInlineFadeText(
    text: String,
    maxLines: Int,
    palette: DetailPalette,
    stateKey: String,
    modifier: Modifier = Modifier,
    textDirectionOverride: TextDirection? = null
) {
    var expanded by remember(stateKey) { mutableStateOf(false) }
    var isTruncated by remember(stateKey, text) { mutableStateOf(false) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(spring(dampingRatio = 0.90f, stiffness = 440f))
            .then(
                if (!expanded && isTruncated) {
                    Modifier.clickable(
                        interactionSource = null,
                        indication = null
                    ) { expanded = true }
                } else {
                    Modifier
                }
            )
    ) {
        Text(
            text = text,
            fontSize = 15.sp,
            lineHeight = 21.sp,
            color = palette.primaryText,
            maxLines = if (expanded) Int.MAX_VALUE else maxLines,
            overflow = TextOverflow.Clip,
            onTextLayout = { result ->
                if (!expanded) {
                    isTruncated = result.hasVisualOverflow
                }
            },
            style = LocalTextStyle.current.copy(
                textDirection = textDirectionOverride ?: TextDirection.ContentOrLtr
            )
        )

        if (!expanded && isTruncated) {
            val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
            val fadeBrush = remember(palette.background, isRtl) {
                if (isRtl) {
                    Brush.horizontalGradient(
                        colorStops = arrayOf(
                            0.00f to palette.background,
                            0.62f to palette.background,
                            1.00f to palette.background.copy(alpha = 0f)
                        )
                    )
                } else {
                    Brush.horizontalGradient(
                        colorStops = arrayOf(
                            0.00f to palette.background.copy(alpha = 0f),
                            0.38f to palette.background,
                            1.00f to palette.background
                        )
                    )
                }
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .height(21.dp)
                    .background(fadeBrush)
                    .padding(start = 36.dp),
                contentAlignment = Alignment.BottomEnd
            ) {
                Text(
                    text = stringResource(R.string.detail_more),
                    fontSize = 15.sp,
                    lineHeight = 21.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.blue
                )
            }
        }
    }
}

@Composable
private fun DetailSectionTranslateRow(
    isTranslating: Boolean,
    isShowingTranslated: Boolean,
    hasError: Boolean,
    selectedLangCode: String,
    favoriteLangCodes: Set<String>,
    palette: DetailPalette,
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
                .clip(RoundedCornerShape(8.dp))
                .clickable(
                    enabled = !isTranslating,
                    role = Role.Button,
                    onClick = onToggleTranslate
                )
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isTranslating) {
                CircularProgressIndicator(
                    color = palette.blue,
                    strokeWidth = 1.6.dp,
                    modifier = Modifier.size(12.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.detail_translating),
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.blue,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Translate,
                    contentDescription = null,
                    tint = palette.blue,
                    modifier = Modifier.size(13.5.dp)
                )
                Spacer(Modifier.width(5.dp))
                val label = when {
                    isShowingTranslated -> stringResource(R.string.detail_see_original)
                    hasError -> stringResource(R.string.translate_retry)
                    else -> stringResource(R.string.detail_translate)
                }
                Text(
                    text = label,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.blue,
                    maxLines = 1,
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
                    .background(palette.primaryText.copy(alpha = if (palette.isDark) 0.08f else 0.055f))
                    .border(0.5.dp, palette.hairline, RoundedCornerShape(8.dp))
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
                    color = palette.primaryText.copy(alpha = 0.85f),
                    maxLines = 1
                )
                Spacer(Modifier.width(2.dp))
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = stringResource(R.string.ratings_select_language_cd),
                    tint = palette.secondaryText,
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
internal fun StarRatingRow(
    rating: Float,
    starSize: Dp,
    filledColor: Color,
    emptyColor: Color,
    spacing: Dp = 2.dp
) {
    val halfSteps = (rating.coerceIn(0f, 5f) * 2f).roundToInt()
    Row(
        horizontalArrangement = Arrangement.spacedBy(spacing),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (i in 0 until 5) {
            val fillFraction = ((halfSteps - i * 2).coerceIn(0, 2)) / 2f
            FractionalStarGlyph(
                fillFraction = fillFraction,
                size = starSize,
                filledColor = filledColor,
                emptyColor = emptyColor
            )
        }
    }
}

@Composable
private fun FractionalStarGlyph(
    fillFraction: Float,
    size: Dp,
    filledColor: Color,
    emptyColor: Color
) {
    val clamped = fillFraction.coerceIn(0f, 1f)
    Canvas(modifier = Modifier.size(size)) {
        val path = buildStarPath(this.size.width, this.size.height)
        drawPath(path = path, color = emptyColor)
        if (clamped > 0f) {
            clipRect(
                right = this.size.width * clamped
            ) {
                drawPath(path = path, color = filledColor)
            }
        }
    }
}

private fun buildStarPath(width: Float, height: Float): Path {
    val cx = width / 2f
    val cy = height / 2f
    val outer = minOf(width, height) * 0.46f
    val inner = outer * 0.45f
    return Path().apply {
        for (i in 0 until 10) {
            val angle = (-Math.PI / 2.0 + i * Math.PI / 5.0).toFloat()
            val radius = if (i % 2 == 0) outer else inner
            val x = cx + cos(angle) * radius
            val y = cy + sin(angle) * radius
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }
}

private fun shareAppListing(context: Context, packageName: String, appTitle: String) {
    val label = appTitle.ifBlank { packageName }
    val url = "https://play.google.com/store/apps/details?id=${Uri.encode(packageName)}"
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, label)
        putExtra(Intent.EXTRA_TEXT, "$label\n$url")
    }
    val locCtx = AppLanguageManager.createLocalizedContext(context)
    try {
        context.startActivity(Intent.createChooser(intent, locCtx.getString(R.string.detail_share_item_cd, label)))
    } catch (_: Throwable) {
        com.ios27.appstore.ui.components.LiquidGlassNotificationManager.show(
            message = locCtx.getString(R.string.common_unable_to_share),
            type = com.ios27.appstore.ui.components.LiquidGlassNotificationType.Error
        )
    }
}

private fun openAppSupport(
    context: Context,
    packageName: String,
    websiteUrl: String?,
    email: String?
) {
    when {
        !websiteUrl.isNullOrBlank() -> openExternalUrl(context, websiteUrl)
        !email.isNullOrBlank() -> {
            val mailIntent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$email"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(mailIntent)
            } catch (_: Throwable) {
                openPlayListing(context, packageName)
            }
        }
        else -> openPlayListing(context, packageName)
    }
}

private fun openExternalUrl(context: Context, rawUrl: String) {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty()) return
    val normalized = if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
        trimmed
    } else {
        "https://$trimmed"
    }
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(normalized))
        .addCategory(Intent.CATEGORY_BROWSABLE)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (_: Throwable) {
        val locCtx = AppLanguageManager.createLocalizedContext(context)
        com.ios27.appstore.ui.components.LiquidGlassNotificationManager.show(
            message = locCtx.getString(R.string.common_no_browser_link),
            type = com.ios27.appstore.ui.components.LiquidGlassNotificationType.Error
        )
    }
}

private tailrec fun Context.findDetailActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findDetailActivity()
    else -> null
}

@Composable
private fun RowScope.HeroHeaderInlineEtaOrIap(
    packageName: String,
    hasInAppPurchases: Boolean,
    secondaryText: Color
) {
    val context = LocalContext.current
    val settingsState by SettingsRepository.settings.collectAsState()
    val showEta = settingsState.showDownloadTimeRemaining
    val progressMap by InstallManager.progressByPackage.collectAsState()
    val etaMap by DownloadEtaRegistry.etaByPackage.collectAsState()

    LaunchedEffect(showEta) {
        if (showEta) {
            DownloadEtaRegistry.ensureStarted()
        }
    }

    val isDownloading = progressMap[packageName]?.phase == InstallPhase.DOWNLOADING
    val etaSeconds = if (showEta && isDownloading) etaMap[packageName] else null

    if (etaSeconds != null && etaSeconds > 0L) {
        Spacer(Modifier.width(2.dp))
        Text(
            text = DownloadEtaFormatter.formatDetailed(context, etaSeconds),
            fontSize = 13.sp,
            fontWeight = FontWeight.Normal,
            color = secondaryText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
    } else if (hasInAppPurchases) {
        Spacer(Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.detail_in_app_purchases_two_line),
            fontSize = 10.sp,
            lineHeight = 11.5.sp,
            color = secondaryText,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
    }
}
