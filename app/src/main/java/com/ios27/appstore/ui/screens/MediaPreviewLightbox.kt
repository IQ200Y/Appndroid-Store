package com.ios27.appstore.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.annotation.Keep
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import com.ios27.appstore.R
import com.ios27.appstore.data.model.rawPlayImageUrl
import com.ios27.appstore.data.settings.AppLanguageManager
import com.ios27.appstore.data.settings.GlassSurfaceStyle
import com.ios27.appstore.ui.components.GlassSurfaceRole
import com.ios27.appstore.ui.components.resolveRoleSurfaceTuning
import com.ios27.appstore.ui.components.IosLiquidGlassVideoSeekBar
import com.ios27.appstore.ui.components.LightboxTopControlsCluster
import com.ios27.appstore.ui.components.PromoVideoPlaybackController
import com.ios27.appstore.ui.components.PromoVideoPlayer
import com.ios27.appstore.ui.components.PromoVideoSession
import com.ios27.appstore.ui.components.PromoVideoSurfaceOwner
import com.ios27.appstore.ui.components.rememberPromoVideoPlaybackController
import com.ios27.appstore.ui.theme.IosFontFamily
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.rememberCanvasBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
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

private val LIGHTBOX_BEZEL_SHAPE = RoundedCornerShape(24.dp)
private val LIGHTBOX_MEDIA_SHAPE = RoundedCornerShape(20.dp)
private val LIGHTBOX_BEZEL_WIDTH = 4.dp
private val PORTRAIT_VIDEO_SEEKBAR_HEIGHT = 38.dp
private val PORTRAIT_VIDEO_SEEKBAR_GAP = 12.dp
private val LANDSCAPE_VIDEO_SEEKBAR_HEIGHT = 36.dp
private val YOUTUBE_ID_REGEX = Regex("^[A-Za-z0-9_-]{6,20}$")

/**
 * Centered in-window Blur & Liquid Glass Popup Lightbox supporting a conditional
 * trailer page (item 0) and pinch/double-tap zoomable screenshots framed inside a
 * 4.dp refractive Liquid Glass bezel.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaPreviewLightbox(
    promoVideo: PromoVideoMedia?,
    screenshots: List<ScreenshotMedia>,
    initialIndex: Int,
    blurredBackdrop: Backdrop? = null,
    initialVideoEmbedFailed: Boolean = false,
    onVideoEmbedFailed: () -> Unit = {},
    onReportScreenshotDimensions: (url: String, width: Int, height: Int) -> Unit = { _, _, _ -> },
    onReportScreenshotFailed: (url: String) -> Unit = {},
    videoSession: PromoVideoSession? = null,
    onDismiss: () -> Unit
) {
    val hasVideo = promoVideo != null
    val totalCount = (if (hasVideo) 1 else 0) + screenshots.size
    if (totalCount == 0) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }

    BackHandler(enabled = true, onBack = onDismiss)

    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    val pagerState = rememberPagerState(
        initialPage = initialIndex.coerceIn(0, totalCount - 1),
        pageCount = { totalCount }
    )
    var isZoomed by remember { mutableStateOf(false) }
    var showChrome by remember { mutableStateOf(true) }
    var isRotated90 by remember { mutableStateOf(false) }
    var localVideoMuted by remember(promoVideo?.videoUrl) { mutableStateOf(false) }
    var isVideoScrubbing by remember { mutableStateOf(false) }
    var isVideoActivelyPlaying by remember { mutableStateOf(false) }
    var videoInteractionTick by remember { mutableIntStateOf(0) }
    var landscapeSeekBarVisible by remember { mutableStateOf(true) }
    var landscapeInteractionTick by remember { mutableIntStateOf(0) }
    val videoController = promoVideo?.let {
        if (videoSession == null) rememberPromoVideoPlaybackController(it.videoUrl) else null
    }
    LaunchedEffect(videoSession, pagerState.currentPage, promoVideo) {
        if (promoVideo != null && pagerState.currentPage == 0) {
            if (videoSession != null && !videoSession.hasStarted) {
                videoSession.setMuted(false)
            }
            videoSession?.setSurfaceOwner(PromoVideoSurfaceOwner.FULLSCREEN)
        } else {
            videoSession?.setSurfaceOwner(PromoVideoSurfaceOwner.NONE)
        }
    }
    val isVideoMuted = videoSession?.isMuted ?: localVideoMuted
    val effectiveVideoScrubbing = isVideoScrubbing ||
        (videoSession?.isUserScrubbing == true) ||
        (videoController?.isUserScrubbing == true)
    val effectiveVideoPlaying = isVideoActivelyPlaying ||
        (videoSession?.isPlaying == true) ||
        (videoController?.isPlaying == true)
    val rotationDeg by animateFloatAsState(
        targetValue = if (isRotated90) 90f else 0f,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = 420f),
        label = "lightboxRotationDeg"
    )

    LaunchedEffect(isRotated90) {
        if (isRotated90) {
            landscapeSeekBarVisible = true
            landscapeInteractionTick++
        }
    }

    LaunchedEffect(
        isRotated90,
        pagerState.currentPage,
        promoVideo,
        effectiveVideoPlaying,
        effectiveVideoScrubbing,
        landscapeSeekBarVisible,
        landscapeInteractionTick
    ) {
        if (
            isRotated90 &&
            promoVideo != null &&
            pagerState.currentPage == 0 &&
            effectiveVideoPlaying &&
            !effectiveVideoScrubbing &&
            landscapeSeekBarVisible
        ) {
            delay(2_000L)
            landscapeSeekBarVisible = false
        }
    }

    LaunchedEffect(
        pagerState.currentPage,
        promoVideo,
        effectiveVideoPlaying,
        showChrome,
        effectiveVideoScrubbing,
        videoInteractionTick,
        isRotated90
    ) {
        if (
            promoVideo != null &&
            pagerState.currentPage == 0 &&
            effectiveVideoPlaying &&
            showChrome &&
            !effectiveVideoScrubbing
        ) {
            delay(if (isRotated90) 2_000L else 2_200L)
            showChrome = false
        }
    }

    val entranceAnim = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        entranceAnim.animateTo(
            targetValue = 1f,
            animationSpec = spring(dampingRatio = 0.86f, stiffness = 430f)
        )
    }

    val dismissDragY = remember { Animatable(0f) }
    val dismissThresholdPx = with(density) { 120.dp.toPx() }
    val minUpwardRubberPx = with(density) { -28.dp.toPx() }

    val dragFraction = (dismissDragY.value.coerceAtLeast(0f) / (dismissThresholdPx * 2.2f))
        .coerceIn(0f, 0.72f)
    val effectiveScrimAlpha = (0.42f * entranceAnim.value * (1f - dragFraction)).coerceIn(0f, 0.55f)

    val buttonsStyle = LocalLiquidGlassConfig.current.buttonsAndPillsStyle
    val scrimOverlayBackdrop = rememberCanvasBackdrop {
        drawRect(Color.Black.copy(alpha = effectiveScrimAlpha))
    }
    val scrimBackdrop: Backdrop = if (blurredBackdrop != null && buttonsStyle != GlassSurfaceStyle.SOLID) {
        rememberCombinedBackdrop(blurredBackdrop, scrimOverlayBackdrop)
    } else {
        scrimOverlayBackdrop
    }

    val chromeAlpha by animateFloatAsState(
        targetValue = if (showChrome) 1f else 0f,
        animationSpec = tween(durationMillis = 180),
        label = "lightboxChromeAlpha"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = effectiveScrimAlpha))
            .pointerInput(isZoomed, effectiveVideoScrubbing, dismissThresholdPx) {
                if (isZoomed || effectiveVideoScrubbing) return@pointerInput
                detectVerticalDragGestures(
                    onVerticalDrag = { _, dragAmount ->
                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                            val next = (dismissDragY.value + dragAmount).coerceAtLeast(minUpwardRubberPx)
                            dismissDragY.snapTo(next)
                        }
                    },
                    onDragEnd = {
                        scope.launch {
                            if (dismissDragY.value > dismissThresholdPx) {
                                dismissDragY.animateTo(
                                    targetValue = dismissThresholdPx * 3.2f,
                                    animationSpec = tween(durationMillis = 180)
                                )
                                onDismiss()
                            } else {
                                dismissDragY.animateTo(
                                    targetValue = 0f,
                                    animationSpec = spring(dampingRatio = 0.84f, stiffness = 440f)
                                )
                            }
                        }
                    },
                    onDragCancel = {
                        scope.launch {
                            dismissDragY.animateTo(
                                targetValue = 0f,
                                animationSpec = spring(dampingRatio = 0.84f, stiffness = 440f)
                            )
                        }
                    }
                )
            }
    ) {
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = !isZoomed && !isRotated90 && !effectiveVideoScrubbing,
            key = { page ->
                if (promoVideo != null && page == 0) {
                    "video_${promoVideo.videoUrl}"
                } else {
                    val shotIdx = page - (if (promoVideo != null) 1 else 0)
                    screenshots.getOrNull(shotIdx)?.url ?: "shot_$page"
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val enter = entranceAnim.value
                    val dragScale = 1f - (abs(dismissDragY.value) / 2000f).coerceIn(0f, 0.12f)
                    val s = (0.92f + 0.08f * enter) * dragScale
                    scaleX = s
                    scaleY = s
                    translationY = dismissDragY.value
                    alpha = enter.coerceIn(0f, 1f)
                }
        ) { page ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = null,
                        indication = null,
                        onClick = onDismiss
                    )
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 68.dp),
                contentAlignment = Alignment.Center
            ) {
                if (promoVideo != null && page == 0) {
                    val videoAspect = videoSession?.effectiveDisplayAspectRatio(
                        fallbackAspect = promoVideo.aspectRatio,
                        forInlineCard = false
                    ) ?: promoVideo.aspectRatio
                        .takeIf { it.isFinite() && it in 0.35f..3.0f }
                        ?: (16f / 9f)
                    BoxWithConstraints(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        val availMaxW = maxWidth
                        val portraitReservedH = PORTRAIT_VIDEO_SEEKBAR_GAP + PORTRAIT_VIDEO_SEEKBAR_HEIGHT
                        val maxVideoAvailH = if (!isRotated90) {
                            (maxHeight - portraitReservedH).coerceAtLeast(160.dp)
                        } else {
                            maxHeight
                        }
                        val (animCardW, animCardH) = rememberLightboxCardSize(
                            aspectRatio = videoAspect,
                            maxAvailWidth = availMaxW,
                            maxAvailHeight = maxVideoAvailH,
                            isRotated90 = isRotated90
                        )
                        val cardOuterWidth = animCardW + LIGHTBOX_BEZEL_WIDTH * 2
                        val seekPlaying = videoSession?.isPlaying ?: videoController?.isPlaying ?: false
                        val seekPosMs = videoSession?.positionMs ?: videoController?.positionMs ?: 0L
                        val seekDurMs = videoSession?.durationMs ?: videoController?.durationMs ?: 0L
                        val seekBufMs = videoSession?.bufferedPositionMs ?: videoController?.bufferedPositionMs ?: 0L
                        val seekScrubbing = videoSession?.isUserScrubbing ?: videoController?.isUserScrubbing ?: false
                        val hasSeekOwner = videoSession != null || videoController != null

                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            LightboxGlassFramedCardBox(
                                cardW = animCardW,
                                cardH = animCardH,
                                rotationDeg = rotationDeg,
                                scrimBackdrop = scrimBackdrop,
                                overlayContent = {
                                    val effectiveLandscapeBarVisible =
                                        isRotated90 &&
                                            rotationDeg > 35f &&
                                            hasSeekOwner &&
                                            (landscapeSeekBarVisible || !seekPlaying || seekScrubbing)
                                    androidx.compose.animation.AnimatedVisibility(
                                        visible = effectiveLandscapeBarVisible,
                                        enter = fadeIn(tween(200)),
                                        exit = fadeOut(tween(200)),
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .padding(bottom = 14.dp)
                                    ) {
                                        if (hasSeekOwner) {
                                            val minLandscapeW = 180.dp.coerceAtMost(animCardW)
                                            val maxLandscapeW = (animCardW - 24.dp).coerceAtLeast(minLandscapeW)
                                            val landscapeBarWidth = (animCardW * 0.75f)
                                                .coerceIn(minLandscapeW, maxLandscapeW)
                                            IosLiquidGlassVideoSeekBar(
                                                isPlaying = seekPlaying,
                                                positionMs = seekPosMs,
                                                durationMs = seekDurMs,
                                                bufferedPositionMs = seekBufMs,
                                                isMuted = isVideoMuted,
                                                onTogglePlayPause = {
                                                    videoInteractionTick++
                                                    landscapeInteractionTick++
                                                    landscapeSeekBarVisible = true
                                                    if (videoSession != null) {
                                                        videoSession.togglePlayPause(context)
                                                    } else {
                                                        videoController?.togglePlayPause()
                                                    }
                                                },
                                                onSeekTo = { ms ->
                                                    videoInteractionTick++
                                                    landscapeInteractionTick++
                                                    landscapeSeekBarVisible = true
                                                    if (videoSession != null) {
                                                        videoSession.seekTo(ms)
                                                    } else {
                                                        videoController?.seekTo(ms)
                                                    }
                                                },
                                                onToggleMute = {
                                                    videoInteractionTick++
                                                    landscapeInteractionTick++
                                                    landscapeSeekBarVisible = true
                                                    if (videoSession != null) {
                                                        videoSession.toggleMute()
                                                    } else {
                                                        localVideoMuted = !localVideoMuted
                                                    }
                                                },
                                                backdrop = scrimBackdrop,
                                                height = LANDSCAPE_VIDEO_SEEKBAR_HEIGHT,
                                                onScrubbingChanged = { scrubbing ->
                                                    if (videoSession != null) {
                                                        videoSession.setScrubbing(scrubbing)
                                                    } else {
                                                        videoController?.setScrubbing(scrubbing)
                                                    }
                                                    isVideoScrubbing = scrubbing
                                                    if (scrubbing) {
                                                        videoInteractionTick++
                                                        landscapeInteractionTick++
                                                        landscapeSeekBarVisible = true
                                                    }
                                                },
                                                onUserInteraction = {
                                                    videoInteractionTick++
                                                    landscapeInteractionTick++
                                                    landscapeSeekBarVisible = true
                                                },
                                                modifier = Modifier.width(landscapeBarWidth)
                                            )
                                        }
                                    }
                                }
                            ) {
                                LightboxVideoPage(
                                    promoVideo = promoVideo,
                                    isActivePage = pagerState.currentPage == 0,
                                    isMuted = isVideoMuted,
                                    onToggleMute = {
                                        if (videoSession != null) {
                                            videoSession.toggleMute()
                                        } else {
                                            localVideoMuted = !localVideoMuted
                                        }
                                    },
                                    scrimBackdrop = scrimBackdrop,
                                    showChrome = showChrome,
                                    initialEmbedFailed = initialVideoEmbedFailed,
                                    onEmbedFailed = onVideoEmbedFailed,
                                    onSingleTap = {
                                        if (isRotated90) {
                                            val next = !landscapeSeekBarVisible
                                            landscapeSeekBarVisible = next
                                            showChrome = next
                                            if (next) {
                                                landscapeInteractionTick++
                                                videoInteractionTick++
                                            }
                                        } else {
                                            showChrome = !showChrome
                                            if (showChrome) videoInteractionTick++
                                        }
                                    },
                                    onUserInteraction = {
                                        videoInteractionTick++
                                        if (isRotated90) {
                                            landscapeInteractionTick++
                                            landscapeSeekBarVisible = true
                                        }
                                    },
                                    onScrubbingChanged = { isVideoScrubbing = it },
                                    onPlaybackActiveChanged = { isVideoActivelyPlaying = it },
                                    playbackController = videoController,
                                    videoSession = videoSession
                                )
                            }

                            AnimatedVisibility(
                                visible = !isRotated90 && rotationDeg < 25f && hasSeekOwner,
                                enter = fadeIn(tween(180)) + expandVertically(tween(180), expandFrom = Alignment.Top),
                                exit = fadeOut(tween(140)) + shrinkVertically(tween(160), shrinkTowards = Alignment.Top)
                            ) {
                                if (hasSeekOwner) {
                                    val seekBarWidth = cardOuterWidth.coerceAtLeast(minOf(availMaxW, 280.dp))
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Spacer(Modifier.height(PORTRAIT_VIDEO_SEEKBAR_GAP))
                                        IosLiquidGlassVideoSeekBar(
                                            isPlaying = seekPlaying,
                                            positionMs = seekPosMs,
                                            durationMs = seekDurMs,
                                            bufferedPositionMs = seekBufMs,
                                            isMuted = isVideoMuted,
                                            onTogglePlayPause = {
                                                videoInteractionTick++
                                                if (videoSession != null) {
                                                    videoSession.togglePlayPause(context)
                                                } else {
                                                    videoController?.togglePlayPause()
                                                }
                                            },
                                            onSeekTo = { ms ->
                                                videoInteractionTick++
                                                if (videoSession != null) {
                                                    videoSession.seekTo(ms)
                                                } else {
                                                    videoController?.seekTo(ms)
                                                }
                                            },
                                            onToggleMute = {
                                                videoInteractionTick++
                                                if (videoSession != null) {
                                                    videoSession.toggleMute()
                                                } else {
                                                    localVideoMuted = !localVideoMuted
                                                }
                                            },
                                            backdrop = scrimBackdrop,
                                            height = PORTRAIT_VIDEO_SEEKBAR_HEIGHT,
                                            onScrubbingChanged = { scrubbing ->
                                                if (videoSession != null) {
                                                    videoSession.setScrubbing(scrubbing)
                                                } else {
                                                    videoController?.setScrubbing(scrubbing)
                                                }
                                                isVideoScrubbing = scrubbing
                                                if (scrubbing) videoInteractionTick++
                                            },
                                            onUserInteraction = { videoInteractionTick++ },
                                            modifier = Modifier.width(seekBarWidth)
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    val shotIndex = page - (if (hasVideo) 1 else 0)
                    val media = screenshots.getOrNull(shotIndex)
                    if (media != null) {
                        var decodedRatio by remember(media.url) {
                            mutableStateOf(
                                media.aspectRatio
                                    ?: if (media.width > 0 && media.height > 0) {
                                        media.width.toFloat() / media.height.toFloat()
                                    } else {
                                        null
                                    }
                            )
                        }
                        val effectiveAspect = (decodedRatio ?: when (media.orientation) {
                            ScreenshotOrientation.LANDSCAPE -> 16f / 9f
                            ScreenshotOrientation.SQUARE -> 1f
                            else -> 9f / 16f
                        }).coerceIn(0.35f, 3.0f)

                        LightboxGlassFramedCard(
                            aspectRatio = effectiveAspect,
                            isRotated90 = isRotated90,
                            rotationDeg = rotationDeg,
                            scrimBackdrop = scrimBackdrop
                        ) {
                            LightboxScreenshotPage(
                                media = media,
                                contentDescription = stringResource(
                                    R.string.detail_screenshot_of_fmt,
                                    shotIndex + 1,
                                    screenshots.size
                                ),
                                isActivePage = pagerState.currentPage == page,
                                onZoomStateChanged = { zoomed ->
                                    if (pagerState.currentPage == page) {
                                        isZoomed = zoomed
                                    }
                                },
                                onDimensionsDecoded = { w, h ->
                                    if (w > 0 && h > 0) {
                                        decodedRatio = w.toFloat() / h.toFloat()
                                        onReportScreenshotDimensions(media.url, w, h)
                                    }
                                },
                                onAllFallbacksFailed = { onReportScreenshotFailed(media.url) },
                                onSingleTap = { showChrome = !showChrome }
                            )
                        }
                    }
                }
            }
        }

        LightboxTopControlsCluster(
            backdrop = scrimBackdrop,
            onRotate = { isRotated90 = !isRotated90 },
            onClose = onDismiss,
            isGlassActive = true,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 12.dp, end = 16.dp)
                .graphicsLayer { alpha = entranceAnim.value }
        )

        if (showChrome || chromeAlpha > 0.01f) {

            if (totalCount > 1) {
                val counterBackdropModifier = when (buttonsStyle) {
                    GlassSurfaceStyle.SOLID -> Modifier
                        .shadow(
                            elevation = 12.dp,
                            shape = CircleShape,
                            clip = false,
                            ambientColor = Color.Black.copy(alpha = 0.32f),
                            spotColor = Color.Black.copy(alpha = 0.32f)
                        )
                        .clip(CircleShape)
                        .background(Color(0xFF1C1C1E).copy(alpha = 0.92f))
                        .border(0.75.dp, Color.White.copy(alpha = 0.22f), CircleShape)

                    GlassSurfaceStyle.FROSTED -> Modifier.drawBackdrop(
                        backdrop = scrimBackdrop,
                        shape = { CircleShape },
                        effects = {
                            vibrancy()
                            blur(12.dp.toPx())
                        },
                        highlight = {
                            Highlight(
                                width = 0.85.dp,
                                alpha = 0.68f,
                                style = HighlightStyle.Default
                            )
                        },
                        shadow = {
                            Shadow(
                                radius = 16.dp,
                                offset = DpOffset(0.dp, 4.dp),
                                color = Color.Black.copy(alpha = 0.32f)
                            )
                        },
                        onDrawSurface = {
                            drawRect(Color.Black.copy(alpha = 0.44f))
                        }
                    )

                    GlassSurfaceStyle.LIQUID_GLASS -> Modifier.drawBackdrop(
                        backdrop = scrimBackdrop,
                        shape = { CircleShape },
                        effects = {
                            vibrancy()
                            blur(12.dp.toPx())
                            lens(
                                refractionHeight = 8.dp.toPx(),
                                refractionAmount = 16.dp.toPx(),
                                depthEffect = true,
                                chromaticAberration = true
                            )
                        },
                        highlight = {
                            Highlight(
                                width = 0.85.dp,
                                alpha = 0.72f,
                                style = HighlightStyle.Default
                            )
                        },
                        shadow = {
                            Shadow(
                                radius = 16.dp,
                                offset = DpOffset(0.dp, 4.dp),
                                color = Color.Black.copy(alpha = 0.32f)
                            )
                        },
                        onDrawSurface = {
                            drawRect(Color.Black.copy(alpha = 0.36f))
                        }
                    )
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 22.dp)
                        .graphicsLayer { alpha = chromeAlpha * entranceAnim.value }
                        .then(counterBackdropModifier)
                        .padding(horizontal = 15.dp, vertical = 7.dp)
                ) {
                    Text(
                        text = "${pagerState.currentPage + 1} / $totalCount",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        style = TextStyle(fontFamily = IosFontFamily, fontFeatureSettings = "tnum")
                    )
                }
            }
        }
    }
}

@Composable
private fun rememberLightboxCardSize(
    aspectRatio: Float,
    maxAvailWidth: Dp,
    maxAvailHeight: Dp,
    isRotated90: Boolean
): Pair<Dp, Dp> {
    val safeAspect = aspectRatio.coerceIn(0.35f, 3.0f)
    val availW = (maxAvailWidth - LIGHTBOX_BEZEL_WIDTH * 2).coerceAtLeast(120.dp)
    val availH = (maxAvailHeight - LIGHTBOX_BEZEL_WIDTH * 2).coerceAtLeast(120.dp)
    val effectiveMaxW = if (isRotated90) availH else availW
    val effectiveMaxH = if (isRotated90) availW else availH
    val containerAspect = effectiveMaxW / effectiveMaxH
    val (targetW, targetH) = if (safeAspect > containerAspect) {
        effectiveMaxW to (effectiveMaxW / safeAspect)
    } else {
        (effectiveMaxH * safeAspect) to effectiveMaxH
    }
    val animCardW by animateDpAsState(
        targetValue = targetW,
        animationSpec = spring(dampingRatio = 0.84f, stiffness = 420f),
        label = "lightboxCardW"
    )
    val animCardH by animateDpAsState(
        targetValue = targetH,
        animationSpec = spring(dampingRatio = 0.84f, stiffness = 420f),
        label = "lightboxCardH"
    )
    return animCardW to animCardH
}

@Composable
private fun LightboxGlassFramedCard(
    aspectRatio: Float,
    isRotated90: Boolean,
    rotationDeg: Float,
    scrimBackdrop: Backdrop,
    content: @Composable () -> Unit
) {
    BoxWithConstraints(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        val (animCardW, animCardH) = rememberLightboxCardSize(
            aspectRatio = aspectRatio,
            maxAvailWidth = maxWidth,
            maxAvailHeight = maxHeight,
            isRotated90 = isRotated90
        )
        LightboxGlassFramedCardBox(
            cardW = animCardW,
            cardH = animCardH,
            rotationDeg = rotationDeg,
            scrimBackdrop = scrimBackdrop,
            content = content
        )
    }
}

@Composable
private fun LightboxGlassFramedCardBox(
    cardW: Dp,
    cardH: Dp,
    rotationDeg: Float,
    scrimBackdrop: Backdrop,
    overlayContent: (@Composable BoxScope.() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val glassConfig = LocalLiquidGlassConfig.current
    val buttonsStyle = glassConfig.buttonsAndPillsStyle
    val density = LocalDensity.current
    val synced = resolveRoleSurfaceTuning(
        glassConfig = glassConfig,
        sectionStyle = buttonsStyle,
        role = GlassSurfaceRole.BUTTON_OR_PILL,
        isDark = true
    )
    val bezelBackdropModifier = when (buttonsStyle) {
        GlassSurfaceStyle.SOLID -> Modifier
            .shadow(
                elevation = 20.dp,
                shape = LIGHTBOX_BEZEL_SHAPE,
                clip = false,
                ambientColor = Color.Black.copy(alpha = 0.45f),
                spotColor = Color.Black.copy(alpha = 0.45f)
            )
            .clip(LIGHTBOX_BEZEL_SHAPE)
            .background(Color(0xFF222226).copy(alpha = 0.94f))
            .border(1.dp, Color.White.copy(alpha = 0.20f), LIGHTBOX_BEZEL_SHAPE)

        GlassSurfaceStyle.FROSTED -> Modifier.drawBackdrop(
            backdrop = scrimBackdrop,
            shape = { LIGHTBOX_BEZEL_SHAPE },
            effects = {
                if (synced == null || synced.vibrancy) {
                    vibrancy()
                }
                val blurPx = if (synced != null) synced.blurRadiusDp.dp.toPx() else 10.dp.toPx()
                if (blurPx > 0.5f) {
                    blur(blurPx)
                }
            },
            highlight = {
                if (synced == null || synced.edgeHighlight) {
                    Highlight(
                        width = 1.dp,
                        alpha = synced?.highlightAlpha ?: 0.80f,
                        style = HighlightStyle.Default
                    )
                } else {
                    null
                }
            },
            shadow = {
                if (synced == null || synced.dropShadow) {
                    Shadow(
                        radius = 28.dp,
                        offset = DpOffset(0.dp, 12.dp),
                        color = synced?.shadowColor ?: Color.Black.copy(alpha = 0.48f)
                    )
                } else {
                    null
                }
            },
            onDrawSurface = {
                drawRect(synced?.surfaceColor ?: Color.White.copy(alpha = 0.16f))
            }
        )

        GlassSurfaceStyle.LIQUID_GLASS -> Modifier.drawBackdrop(
            backdrop = scrimBackdrop,
            shape = { LIGHTBOX_BEZEL_SHAPE },
            effects = {
                if (synced == null || synced.vibrancy) {
                    vibrancy()
                }
                val blurPx = if (synced != null) synced.blurRadiusDp.dp.toPx() else 4.dp.toPx()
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
                        refractionHeight = 14.dp.toPx(),
                        refractionAmount = 24.dp.toPx(),
                        depthEffect = true,
                        chromaticAberration = true
                    )
                }
            },
            highlight = {
                Highlight(
                    width = 1.dp,
                    alpha = 0.90f,
                    style = HighlightStyle.Default
                )
            },
            shadow = {
                Shadow(
                    radius = 28.dp,
                    offset = DpOffset(0.dp, 12.dp),
                    color = Color.Black.copy(alpha = 0.48f)
                )
            },
            onDrawSurface = {
                drawRect(Color.White.copy(alpha = 0.14f))
            }
        )
    }

    Box(
        modifier = Modifier
            .layout { measurable, _ ->
                val wPx = (cardW + LIGHTBOX_BEZEL_WIDTH * 2).roundToPx()
                val hPx = (cardH + LIGHTBOX_BEZEL_WIDTH * 2).roundToPx()
                val placeable = measurable.measure(Constraints.fixed(wPx, hPx))
                val rotated = abs(rotationDeg) > 45f
                val lw = if (rotated) hPx else wPx
                val lh = if (rotated) wPx else hPx
                layout(lw, lh) {
                    placeable.place((lw - wPx) / 2, (lh - hPx) / 2)
                }
            }
            .graphicsLayer { rotationZ = rotationDeg }
            .clickable(interactionSource = null, indication = null) {}
            .then(bezelBackdropModifier)
            .padding(LIGHTBOX_BEZEL_WIDTH)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(LIGHTBOX_MEDIA_SHAPE)
                .background(Color(0xFF101012))
                .border(0.5.dp, Color.White.copy(alpha = 0.20f), LIGHTBOX_MEDIA_SHAPE),
            contentAlignment = Alignment.Center
        ) {
            content()
        }
        if (overlayContent != null) {
            Box(
                modifier = Modifier.fillMaxSize(),
                content = overlayContent
            )
        }
    }
}

@Composable
private fun LightboxVideoPage(
    promoVideo: PromoVideoMedia,
    isActivePage: Boolean,
    isMuted: Boolean,
    onToggleMute: () -> Unit,
    scrimBackdrop: Backdrop,
    showChrome: Boolean,
    initialEmbedFailed: Boolean,
    onEmbedFailed: () -> Unit,
    onSingleTap: () -> Unit,
    onUserInteraction: () -> Unit,
    onScrubbingChanged: (Boolean) -> Unit,
    onPlaybackActiveChanged: (Boolean) -> Unit,
    playbackController: PromoVideoPlaybackController?,
    videoSession: PromoVideoSession? = null
) {
    val fullscreenVideoBackdrop = rememberLayerBackdrop()
    PromoVideoPlayer(
        videoUrl = promoVideo.videoUrl,
        posterUrl = promoVideo.thumbnailUrl,
        isActive = isActivePage,
        isMuted = isMuted,
        onToggleMute = onToggleMute,
        backdrop = if (videoSession != null) fullscreenVideoBackdrop else scrimBackdrop,
        showSeekBar = true,
        cornerRadius = 20.dp,
        onTapVideo = onSingleTap,
        externalChromeVisible = showChrome,
        onUserInteraction = onUserInteraction,
        modifier = Modifier.fillMaxSize(),
        youtubeVideoIdHint = promoVideo.youtubeVideoId,
        autoPlay = false,
        initialEmbedFailed = initialEmbedFailed,
        onEmbedFailed = onEmbedFailed,
        onScrubbingChanged = onScrubbingChanged,
        onPlaybackActiveChanged = onPlaybackActiveChanged,
        playbackController = playbackController,
        surfaceOwner = PromoVideoSurfaceOwner.FULLSCREEN,
        session = videoSession,
        mediaBackdrop = fullscreenVideoBackdrop
    )
}

@Composable
private fun LightboxScreenshotPage(
    media: ScreenshotMedia,
    contentDescription: String,
    isActivePage: Boolean,
    onZoomStateChanged: (Boolean) -> Unit,
    onDimensionsDecoded: (Int, Int) -> Unit,
    onAllFallbacksFailed: () -> Unit,
    onSingleTap: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scaleAnim = remember { Animatable(1f) }
    val offsetXAnim = remember { Animatable(0f) }
    val offsetYAnim = remember { Animatable(0f) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }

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
    var isLoading by remember(activeUrl) { mutableStateOf(true) }

    val request = remember(context, activeUrl) {
        ImageRequest.Builder(context)
            .data(activeUrl)
            .precision(Precision.INEXACT)
            .scale(Scale.FIT)
            .crossfade(180)
            .build()
    }
    val painter = rememberAsyncImagePainter(
        model = request,
        contentScale = ContentScale.Crop,
        filterQuality = FilterQuality.High
    )
    val painterState = painter.state

    val currentOnDimensions by rememberUpdatedState(onDimensionsDecoded)
    val currentOnFailed by rememberUpdatedState(onAllFallbacksFailed)

    LaunchedEffect(painterState, fallbackAttempt) {
        when (painterState) {
            is AsyncImagePainter.State.Success -> {
                isLoading = false
                val drawable = painterState.result.drawable
                val w = drawable.intrinsicWidth.takeIf { it > 0 }
                    ?: painterState.painter.intrinsicSize.width
                        .takeIf { it.isFinite() && it > 0f }
                        ?.roundToInt()
                    ?: 0
                val h = drawable.intrinsicHeight.takeIf { it > 0 }
                    ?: painterState.painter.intrinsicSize.height
                        .takeIf { it.isFinite() && it > 0f }
                        ?.roundToInt()
                    ?: 0
                if (w > 0 && h > 0) {
                    currentOnDimensions(w, h)
                }
            }
            is AsyncImagePainter.State.Error -> {
                if (fallbackAttempt < candidateUrls.lastIndex) {
                    fallbackAttempt += 1
                } else {
                    isLoading = false
                    currentOnFailed()
                }
            }
            else -> Unit
        }
    }

    LaunchedEffect(isActivePage) {
        if (!isActivePage && scaleAnim.value > 1.01f) {
            scaleAnim.snapTo(1f)
            offsetXAnim.snapTo(0f)
            offsetYAnim.snapTo(0f)
            onZoomStateChanged(false)
        } else if (isActivePage) {
            onZoomStateChanged(scaleAnim.value > 1.02f)
        }
    }

    fun clampOffset(rawX: Float, rawY: Float, scale: Float): Offset {
        if (scale <= 1.01f || viewportSize.width <= 0 || viewportSize.height <= 0) {
            return Offset.Zero
        }
        val maxX = ((scale - 1f) * viewportSize.width) / 2f
        val maxY = ((scale - 1f) * viewportSize.height) / 2f
        return Offset(
            x = rawX.coerceIn(-maxX, maxX),
            y = rawY.coerceIn(-maxY, maxY)
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { viewportSize = it }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onSingleTap() },
                    onDoubleTap = { tapOffset ->
                        scope.launch {
                            val zoomSpring = spring<Float>(dampingRatio = 0.86f, stiffness = 440f)
                            if (scaleAnim.value > 1.05f) {
                                onZoomStateChanged(false)
                                launch { scaleAnim.animateTo(1f, zoomSpring) }
                                launch { offsetXAnim.animateTo(0f, zoomSpring) }
                                launch { offsetYAnim.animateTo(0f, zoomSpring) }
                            } else {
                                val targetScale = 2.5f
                                val cx = viewportSize.width / 2f
                                val cy = viewportSize.height / 2f
                                val desiredX = (cx - tapOffset.x) * (targetScale - 1f)
                                val desiredY = (cy - tapOffset.y) * (targetScale - 1f)
                                val clamped = clampOffset(desiredX, desiredY, targetScale)
                                onZoomStateChanged(true)
                                launch { scaleAnim.animateTo(targetScale, zoomSpring) }
                                launch { offsetXAnim.animateTo(clamped.x, zoomSpring) }
                                launch { offsetYAnim.animateTo(clamped.y, zoomSpring) }
                            }
                        }
                    }
                )
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var hadMultiTouch = false
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val pressedCount = event.changes.count { it.pressed }
                        if (pressedCount == 0) break
                        if (pressedCount >= 2) hadMultiTouch = true

                        if (pressedCount >= 2 || scaleAnim.value > 1.02f) {
                            val zoom = event.calculateZoom()
                            val pan = event.calculatePan()
                            val centroid = event.calculateCentroid(useCurrent = false)
                            if (zoom != 1f || pan != Offset.Zero) {
                                val oldScale = scaleAnim.value
                                val newScale = (oldScale * zoom).coerceIn(1f, 4f)
                                val cx = viewportSize.width / 2f
                                val cy = viewportSize.height / 2f
                                val focusShift = if (centroid != Offset.Unspecified && oldScale > 0f) {
                                    val ratio = newScale / oldScale
                                    Offset(
                                        x = offsetXAnim.value + (cx - centroid.x) * (ratio - 1f),
                                        y = offsetYAnim.value + (cy - centroid.y) * (ratio - 1f)
                                    )
                                } else {
                                    Offset(offsetXAnim.value, offsetYAnim.value)
                                }
                                val clamped = clampOffset(
                                    rawX = focusShift.x + pan.x,
                                    rawY = focusShift.y + pan.y,
                                    scale = newScale
                                )
                                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                    scaleAnim.snapTo(newScale)
                                    offsetXAnim.snapTo(clamped.x)
                                    offsetYAnim.snapTo(clamped.y)
                                }
                                onZoomStateChanged(newScale > 1.02f)
                                event.changes.forEach { it.consume() }
                            } else if (hadMultiTouch || scaleAnim.value > 1.02f) {
                                event.changes.forEach { it.consume() }
                            }
                        }
                    }
                    if (scaleAnim.value < 1.02f && scaleAnim.value != 1f) {
                        scope.launch {
                            val settle = spring<Float>(dampingRatio = 0.86f, stiffness = 460f)
                            onZoomStateChanged(false)
                            launch { scaleAnim.animateTo(1f, settle) }
                            launch { offsetXAnim.animateTo(0f, settle) }
                            launch { offsetYAnim.animateTo(0f, settle) }
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        if (isLoading) {
            CircularProgressIndicator(
                color = Color.White.copy(alpha = 0.72f),
                strokeWidth = 2.dp,
                modifier = Modifier.size(30.dp)
            )
        }
        Image(
            painter = painter,
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scaleAnim.value
                    scaleY = scaleAnim.value
                    translationX = offsetXAnim.value
                    translationY = offsetYAnim.value
                }
        )
    }
}

internal const val YOUTUBE_EMBED_BASE_URL = "https://www.youtube-nocookie.com"

internal fun sanitizeYouTubeVideoId(videoId: String?): String? {
    val trimmed = videoId?.trim().orEmpty()
    return trimmed.takeIf { YOUTUBE_ID_REGEX.matches(it) }
}

internal fun buildYouTubeEmbedHtml(
    videoId: String,
    autoplay: Boolean,
    startMuted: Boolean
): String {
    val autoVal = if (autoplay) 1 else 0
    val muteVal = if (startMuted) 1 else 0
    return """
        <!DOCTYPE html>
        <html>
        <head>
            <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
            <style>
                html, body {
                    margin: 0;
                    padding: 0;
                    width: 100%;
                    height: 100%;
                    background-color: #000000;
                    overflow: hidden;
                }
                #player, iframe {
                    width: 100%;
                    height: 100%;
                    border: 0;
                    display: block;
                }
            </style>
        </head>
        <body>
            <div id="player"></div>
            <script src="https://www.youtube.com/iframe_api" onerror="if(window.AndroidYT){AndroidYT.onError(-1);}"></script>
            <script>
                var player;
                function onYouTubeIframeAPIReady() {
                    try {
                        player = new YT.Player('player', {
                            width: '100%',
                            height: '100%',
                            host: 'https://www.youtube-nocookie.com',
                            videoId: '$videoId',
                            playerVars: {
                                autoplay: $autoVal,
                                mute: $muteVal,
                                enablejsapi: 1,
                                controls: 0,
                                playsinline: 1,
                                rel: 0,
                                modestbranding: 1,
                                iv_load_policy: 3,
                                fs: 0,
                                disablekb: 1,
                                origin: 'https://www.youtube-nocookie.com'
                            },
                            events: {
                                onReady: function(e) {
                                    if (window.AndroidYT) { AndroidYT.onReady(); }
                                },
                                onStateChange: function(e) {
                                    if (window.AndroidYT) { AndroidYT.onStateChange(e.data); }
                                },
                                onError: function(e) {
                                    if (window.AndroidYT) { AndroidYT.onError(e.data); }
                                }
                            }
                        });
                    } catch (err) {
                        if (window.AndroidYT) { AndroidYT.onError(-1); }
                    }
                }
            </script>
        </body>
        </html>
    """.trimIndent()
}

@Keep
internal class YouTubePlayerBridge(
    private val onReadyCallback: () -> Unit,
    private val onStateChangeCallback: (Int) -> Unit,
    private val onErrorCallback: (Int) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun onReady() {
        mainHandler.post { onReadyCallback() }
    }

    @JavascriptInterface
    fun onStateChange(state: Int) {
        mainHandler.post { onStateChangeCallback(state) }
    }

    @JavascriptInterface
    fun onError(errorCode: Int) {
        mainHandler.post { onErrorCallback(errorCode) }
    }
}

internal fun openVideoExternally(context: Context, rawUrl: String) {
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
            message = locCtx.getString(R.string.detail_trailer_unavailable),
            type = com.ios27.appstore.ui.components.LiquidGlassNotificationType.Error
        )
    }
}
