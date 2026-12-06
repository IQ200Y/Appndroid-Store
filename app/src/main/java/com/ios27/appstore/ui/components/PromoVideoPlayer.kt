package com.ios27.appstore.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Matrix
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.TextureView
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.annotation.Keep
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import com.ios27.appstore.R
import com.ios27.appstore.data.settings.AppLanguageManager
import com.ios27.appstore.data.settings.GlassSurfaceStyle
import com.ios27.appstore.data.video.PromoVideoResolution
import com.ios27.appstore.data.video.PromoVideoStreamResolver
import com.ios27.appstore.data.video.extractYouTubeVideoId
import com.ios27.appstore.data.video.formatVideoTimestamp
import com.ios27.appstore.ui.theme.IosFontFamily
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.highlight.HighlightStyle
import com.kyant.backdrop.shadow.Shadow
import kotlinx.coroutines.delay
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private const val PROMO_YOUTUBE_EMBED_BASE_URL = "https://www.youtube-nocookie.com"
private val SEEKBAR_DEFAULT_HEIGHT = 38.dp
private val SEEKBAR_THUMB_WIDTH = 20.dp
private val SEEKBAR_THUMB_HEIGHT = 11.dp

enum class PromoVideoSurfaceOwner { NONE, INLINE, FULLSCREEN }

@Immutable
data class DetectedVideoCrop(
    val activeWidthFrac: Float,
    val leftBlackFrac: Float = 0f,
    val rightBlackFrac: Float = 0f,
    val confirmed: Boolean = false
)

private val videoCropCache = ConcurrentHashMap<String, DetectedVideoCrop>()

private tailrec fun Context.findVideoLifecycleOwner(): LifecycleOwner? = when (this) {
    is LifecycleOwner -> this
    is ContextWrapper -> baseContext.findVideoLifecycleOwner()
    else -> null
}

private fun applyVideoTextureTransform(
    view: TextureView,
    rawAspect: Float,
    crop: DetectedVideoCrop?
) {
    val vw = view.width.toFloat()
    val vh = view.height.toFloat()
    if (vw <= 1f || vh <= 1f) return

    val activeCrop = crop?.takeIf { it.confirmed && it.activeWidthFrac in 0.22f..0.70f }
    val effRawAspect = rawAspect.takeIf { it.isFinite() && it in 0.25f..4.0f } ?: (vw / vh)
    val activeW = activeCrop?.activeWidthFrac ?: 1f
    val contentAspect = (effRawAspect * activeW).coerceIn(0.25f, 4.0f)
    val viewAspect = vw / vh

    val overscan = if (activeW < 0.99f) 1.02f else 1f
    val sy = maxOf(1f, viewAspect / contentAspect) * overscan
    val sx = sy * (effRawAspect / viewAspect)

    val matrix = Matrix()
    matrix.setScale(sx, sy, vw * 0.5f, vh * 0.5f)
    if (activeCrop != null) {
        val dx = ((activeCrop.rightBlackFrac - activeCrop.leftBlackFrac) * 0.5f) * (vw * sx)
        if (abs(dx) > 0.25f) {
            matrix.postTranslate(dx, 0f)
        }
    }
    view.setTransform(matrix)
}

private fun detectPillarboxCrop(view: TextureView): DetectedVideoCrop? {
    if (!view.isAvailable || view.width < 16 || view.height < 16) return null
    val w = 64
    val h = 36
    val bmp = runCatching { view.getBitmap(w, h) }.getOrNull() ?: return null
    return try {
        if (bmp.width != w || bmp.height != h) return null
        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)
        val yStart = (h * 0.15f).roundToInt().coerceIn(0, h - 1)
        val yEnd = (h * 0.85f).roundToInt().coerceIn(yStart + 1, h)
        val rowCount = (yEnd - yStart).coerceAtLeast(1)

        fun isBlackCol(x: Int): Boolean {
            var blackRows = 0
            for (y in yStart until yEnd) {
                val p = pixels[y * w + x]
                val r = (p ushr 16) and 0xFF
                val g = (p ushr 8) and 0xFF
                val b = p and 0xFF
                if (maxOf(r, maxOf(g, b)) <= 16) blackRows++
            }
            return blackRows.toFloat() / rowCount.toFloat() >= 0.94f
        }

        var leftCols = 0
        while (leftCols < w / 2 && isBlackCol(leftCols)) leftCols++
        var rightCols = 0
        while (rightCols < w / 2 && isBlackCol(w - 1 - rightCols)) rightCols++

        val leftFrac = leftCols.toFloat() / w.toFloat()
        val rightFrac = rightCols.toFloat() / w.toFloat()
        val activeFrac = 1f - leftFrac - rightFrac

        val xCenterStart = leftCols.coerceIn(0, w - 1)
        val xCenterEnd = (w - rightCols).coerceIn(xCenterStart + 1, w)
        var lumaSum = 0.0
        var centerSamples = 0
        for (y in yStart until yEnd) {
            val rowOff = y * w
            for (x in xCenterStart until xCenterEnd) {
                val p = pixels[rowOff + x]
                val r = (p ushr 16) and 0xFF
                val g = (p ushr 8) and 0xFF
                val b = p and 0xFF
                lumaSum += (0.299 * r + 0.587 * g + 0.114 * b) / 255.0
                centerSamples++
            }
        }
        val centerAvgLuma = (lumaSum / centerSamples.coerceAtLeast(1)).toFloat()

        val hasBars = leftFrac >= 0.18f &&
            rightFrac >= 0.18f &&
            abs(leftFrac - rightFrac) <= 0.08f &&
            activeFrac in 0.22f..0.62f

        if (hasBars && centerAvgLuma >= 0.12f) {
            DetectedVideoCrop(
                activeWidthFrac = activeFrac,
                leftBlackFrac = leftFrac,
                rightBlackFrac = rightFrac,
                confirmed = centerAvgLuma >= 0.22f && activeFrac in 0.28f..0.42f
            )
        } else if (!hasBars && centerAvgLuma >= 0.15f) {
            DetectedVideoCrop(
                activeWidthFrac = 1.0f,
                leftBlackFrac = 0f,
                rightBlackFrac = 0f,
                confirmed = false
            )
        } else {
            null
        }
    } finally {
        bmp.recycle()
    }
}

/**
 * Single shared hoisted video session shared seamlessly between [AppDetailScreen]'s inline
 * preview card and [MediaPreviewLightbox]'s fullscreen viewer so playback timestamp, state,
 * decoded frames, and pillarbox auto-crop never reset across `INLINE <-> FULLSCREEN`.
 */
@OptIn(UnstableApi::class)
@Stable
class PromoVideoSession(
    val videoUrl: String,
    val youtubeVideoIdHint: String?
) {
    val resolvedVideoId: String? =
        extractYouTubeVideoId(videoUrl) ?: extractYouTubeVideoId(youtubeVideoIdHint)

    var resolution by mutableStateOf<PromoVideoResolution?>(null)
        internal set
    var nativeFailed by mutableStateOf(false)
        internal set
    var embedFailed by mutableStateOf(false)
        internal set
    var isResolving by mutableStateOf(false)
        internal set

    var isPlaying by mutableStateOf(false)
        internal set
    var isBuffering by mutableStateOf(false)
        internal set
    var isEnded by mutableStateOf(false)
        internal set
    var hasStarted by mutableStateOf(false)
        internal set
    var hasRenderedFirstFrame by mutableStateOf(false)
        internal set
    var wantsPlay by mutableStateOf(false)
        internal set
    var isMuted by mutableStateOf(true)
        internal set
    var positionMs by mutableLongStateOf(0L)
        internal set
    var durationMs by mutableLongStateOf(0L)
        internal set
    var bufferedPositionMs by mutableLongStateOf(0L)
        internal set
    var isUserScrubbing by mutableStateOf(false)
        internal set
    var activeSurfaceOwner by mutableStateOf(PromoVideoSurfaceOwner.NONE)
        internal set
    var rawVideoAspectRatio by mutableFloatStateOf(0f)
        internal set
    var detectedCrop by mutableStateOf<DetectedVideoCrop?>(videoCropCache[videoUrl])
        internal set

    internal var exoPlayer by mutableStateOf<ExoPlayer?>(null)
        private set
    internal var attachedTextureView by mutableStateOf<TextureView?>(null)
        private set

    private var attachedOwner: PromoVideoSurfaceOwner = PromoVideoSurfaceOwner.NONE
    private var preparedStreamKey: String? = null
    private var forceSoftwareDecoder = false
    private var playerListener: Player.Listener? = null
    private var seekGraceUntilUptimeMs: Long = 0L
    private var webToggleAction: (() -> Unit)? = null
    private var webSeekAction: ((Long) -> Unit)? = null
    private var webReplayAction: (() -> Unit)? = null

    fun effectiveDisplayAspectRatio(fallbackAspect: Float, forInlineCard: Boolean): Float {
        val raw = rawVideoAspectRatio.takeIf { it.isFinite() && it in 0.25f..4.0f }
        if (raw != null && raw < 0.95f) {
            return if (forInlineCard) raw.coerceIn(0.46f, 0.72f) else raw.coerceIn(0.35f, 0.95f)
        }
        val baseRaw = raw ?: fallbackAspect.takeIf { it.isFinite() && it in 0.35f..3.0f } ?: (16f / 9f)
        val crop = detectedCrop?.takeIf { it.confirmed && it.activeWidthFrac in 0.22f..0.70f }
        if (crop != null) {
            val cropped = baseRaw * crop.activeWidthFrac
            return if (forInlineCard) cropped.coerceIn(0.46f, 0.72f) else cropped.coerceIn(0.40f, 0.85f)
        }
        return baseRaw.coerceIn(0.35f, 3.0f)
    }

    internal fun ensureExoPlayer(context: Context, media: PromoVideoResolution.DirectMedia): ExoPlayer {
        val streamKey = "${media.streamUrl}|${media.audioUrl.orEmpty()}|$forceSoftwareDecoder"
        val existing = exoPlayer
        if (existing != null && preparedStreamKey == streamKey) {
            return existing
        }
        val resumePosMs = existing?.currentPosition?.coerceAtLeast(0L) ?: positionMs
        val resumePlay = wantsPlay || (existing?.let { it.playWhenReady && it.isPlaying } ?: false)
        if (existing != null) {
            releaseExoPlayerInternal(preserveState = true)
        }

        val appCtx = context.applicationContext
        val httpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(8_000)
            .setReadTimeoutMs(8_000)
            .apply {
                if (!media.userAgent.isNullOrBlank()) {
                    setUserAgent(media.userAgent)
                }
            }
        val renderersFactory = DefaultRenderersFactory(appCtx)
            .setEnableDecoderFallback(true)
            .apply {
                if (forceSoftwareDecoder) {
                    setMediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
                        MediaCodecUtil.getDecoderInfos(
                            mimeType,
                            requiresSecureDecoder,
                            requiresTunnelingDecoder
                        )
                            .filterNot { it.name.contains("goldfish", ignoreCase = true) }
                            .sortedBy { if (it.softwareOnly) 0 else 1 }
                    }
                }
            }
        val mediaSourceFactory = DefaultMediaSourceFactory(httpFactory)
        val player = ExoPlayer.Builder(appCtx, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .build()
        val itemBuilder = MediaItem.Builder().setUri(media.streamUrl)
        if (media.isHls) {
            itemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
        } else if (!media.mimeType.isNullOrBlank()) {
            itemBuilder.setMimeType(MimeTypes.VIDEO_MP4)
        }
        val videoSource = mediaSourceFactory.createMediaSource(itemBuilder.build())
        val pairedAudioUrl = media.audioUrl
        if (!pairedAudioUrl.isNullOrBlank()) {
            val audioItem = MediaItem.Builder()
                .setUri(pairedAudioUrl)
                .setMimeType(MimeTypes.AUDIO_MP4)
                .build()
            val audioSource = mediaSourceFactory.createMediaSource(audioItem)
            player.setMediaSource(MergingMediaSource(videoSource, audioSource))
        } else {
            player.setMediaSource(videoSource)
        }
        player.repeatMode = Player.REPEAT_MODE_OFF
        player.volume = if (isMuted) 0f else 1f
        if (resumePosMs > 0L) {
            player.seekTo(resumePosMs)
        }
        player.playWhenReady = resumePlay

        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                hasRenderedFirstFrame = true
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    val rotated90 = (videoSize.unappliedRotationDegrees % 180) != 0
                    val effW = if (rotated90) videoSize.height.toFloat() else (videoSize.width.toFloat() * videoSize.pixelWidthHeightRatio)
                    val effH = if (rotated90) (videoSize.width.toFloat() * videoSize.pixelWidthHeightRatio) else videoSize.height.toFloat()
                    val ratio = effW / effH.coerceAtLeast(1f)
                    if (ratio.isFinite() && ratio in 0.25f..4.0f) {
                        rawVideoAspectRatio = ratio
                        attachedTextureView?.let { tv ->
                            applyVideoTextureTransform(tv, ratio, detectedCrop)
                        }
                    }
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                val dur = player.duration.takeIf { it > 0L } ?: durationMs
                durationMs = dur
                if (!isUserScrubbing && SystemClock.uptimeMillis() >= seekGraceUntilUptimeMs) {
                    positionMs = player.currentPosition.coerceAtLeast(0L)
                }
                bufferedPositionMs = player.bufferedPosition.coerceAtLeast(0L)
                isBuffering = playbackState == Player.STATE_BUFFERING && wantsPlay
                isEnded = playbackState == Player.STATE_ENDED
                if (isEnded) {
                    wantsPlay = false
                    isPlaying = false
                    if (!isUserScrubbing && dur > 0L) positionMs = dur
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (playing) {
                    hasStarted = true
                    isEnded = false
                    isBuffering = false
                }
                val dur = player.duration.takeIf { it > 0L } ?: durationMs
                durationMs = dur
                if (!isUserScrubbing && SystemClock.uptimeMillis() >= seekGraceUntilUptimeMs) {
                    positionMs = player.currentPosition.coerceAtLeast(0L)
                }
                bufferedPositionMs = player.bufferedPosition.coerceAtLeast(0L)
            }

            override fun onPlayerError(error: PlaybackException) {
                val isDecoderError = error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ||
                    error.cause?.javaClass?.simpleName?.contains("Decoder", ignoreCase = true) == true
                if (!forceSoftwareDecoder && isDecoderError) {
                    isBuffering = wantsPlay
                    forceSoftwareDecoder = true
                    ensureExoPlayer(appCtx, media)
                    return
                }
                isPlaying = false
                isBuffering = false
                wantsPlay = false
                PromoVideoStreamResolver.invalidate(videoUrl)
                nativeFailed = true
                if (resolvedVideoId == null) {
                    embedFailed = true
                }
                releaseExoPlayerInternal(preserveState = true)
            }
        }
        player.addListener(listener)
        playerListener = listener
        preparedStreamKey = streamKey
        exoPlayer = player
        attachedTextureView?.let { tv ->
            player.setVideoTextureView(tv)
            applyVideoTextureTransform(tv, rawVideoAspectRatio, detectedCrop)
        }
        player.prepare()
        return player
    }

    fun attachTextureView(owner: PromoVideoSurfaceOwner, view: TextureView) {
        if (owner != activeSurfaceOwner) return
        if (attachedTextureView !== view) {
            attachedOwner = owner
            attachedTextureView = view
            exoPlayer?.let { player ->
                player.setVideoTextureView(view)
                if (hasRenderedFirstFrame && !player.isPlaying && player.playbackState == Player.STATE_READY) {
                    seekGraceUntilUptimeMs = SystemClock.uptimeMillis() + 300L
                    player.seekTo(player.currentPosition.coerceAtLeast(0L))
                }
            }
        }
        applyVideoTextureTransform(view, rawVideoAspectRatio, detectedCrop)
    }

    fun detachTextureView(owner: PromoVideoSurfaceOwner, view: TextureView) {
        if (attachedTextureView === view && attachedOwner == owner) {
            exoPlayer?.clearVideoTextureView(view)
            attachedTextureView = null
            attachedOwner = PromoVideoSurfaceOwner.NONE
        }
    }

    fun setSurfaceOwner(owner: PromoVideoSurfaceOwner) {
        if (activeSurfaceOwner == owner) return
        activeSurfaceOwner = owner
        if (owner == PromoVideoSurfaceOwner.NONE) {
            pause()
        }
    }

    fun setMuted(muted: Boolean) {
        isMuted = muted
        exoPlayer?.volume = if (muted) 0f else 1f
    }

    fun toggleMute() {
        setMuted(!isMuted)
    }

    fun play(context: Context) {
        hasStarted = true
        wantsPlay = true
        if (resolution is PromoVideoResolution.DirectMedia && !nativeFailed) {
            val player = ensureExoPlayer(context, resolution as PromoVideoResolution.DirectMedia)
            if (player.playbackState == Player.STATE_ENDED) {
                seekGraceUntilUptimeMs = SystemClock.uptimeMillis() + 450L
                player.seekTo(0L)
                positionMs = 0L
                isEnded = false
            }
            isBuffering = player.playbackState != Player.STATE_READY
            player.playWhenReady = true
            player.play()
        } else if (nativeFailed || resolution is PromoVideoResolution.FallbackEmbed) {
            isBuffering = true
            webToggleAction?.invoke()
        } else {
            isBuffering = true
        }
    }

    fun pause() {
        wantsPlay = false
        isBuffering = false
        exoPlayer?.let { player ->
            player.playWhenReady = false
            player.pause()
            if (!isUserScrubbing && SystemClock.uptimeMillis() >= seekGraceUntilUptimeMs) {
                positionMs = player.currentPosition.coerceAtLeast(0L)
            }
        }
        isPlaying = false
    }

    fun togglePlayPause(context: Context) {
        if (nativeFailed || resolution is PromoVideoResolution.FallbackEmbed) {
            webToggleAction?.invoke()
            return
        }
        val player = exoPlayer
        if (player == null) {
            if (wantsPlay) pause() else play(context)
            return
        }
        if (player.isPlaying || (wantsPlay && player.playbackState == Player.STATE_BUFFERING)) {
            pause()
        } else {
            play(context)
        }
    }

    fun seekTo(ms: Long) {
        val clamped = if (durationMs > 0L) ms.coerceIn(0L, durationMs) else ms.coerceAtLeast(0L)
        seekGraceUntilUptimeMs = SystemClock.uptimeMillis() + 450L
        positionMs = clamped
        if (isEnded && (durationMs <= 0L || clamped < durationMs)) {
            isEnded = false
        }
        exoPlayer?.seekTo(clamped)
        webSeekAction?.invoke(clamped)
    }

    fun replay(context: Context) {
        if (nativeFailed || resolution is PromoVideoResolution.FallbackEmbed) {
            webReplayAction?.invoke()
            return
        }
        hasStarted = true
        seekGraceUntilUptimeMs = SystemClock.uptimeMillis() + 450L
        positionMs = 0L
        isEnded = false
        val player = exoPlayer
        if (player != null) {
            player.seekTo(0L)
            wantsPlay = true
            isBuffering = player.playbackState != Player.STATE_READY
            player.playWhenReady = true
            player.play()
        } else {
            play(context)
        }
    }

    fun setScrubbing(scrubbing: Boolean) {
        isUserScrubbing = scrubbing
    }

    fun pauseForLifecycle() {
        if (isPlaying || wantsPlay) {
            pause()
        }
    }

    internal fun bindWebActions(
        onTogglePlayPause: () -> Unit,
        onSeekTo: (Long) -> Unit,
        onReplay: () -> Unit
    ) {
        webToggleAction = onTogglePlayPause
        webSeekAction = onSeekTo
        webReplayAction = onReplay
    }

    internal fun clearWebActions() {
        webToggleAction = null
        webSeekAction = null
        webReplayAction = null
    }

    internal fun pollExoProgress() {
        val player = exoPlayer ?: return
        val dur = player.duration.takeIf { it > 0L } ?: durationMs
        durationMs = dur
        if (!isUserScrubbing && SystemClock.uptimeMillis() >= seekGraceUntilUptimeMs) {
            positionMs = player.currentPosition.coerceAtLeast(0L)
        }
        bufferedPositionMs = player.bufferedPosition.coerceAtLeast(0L)
    }

    private fun releaseExoPlayerInternal(preserveState: Boolean) {
        val player = exoPlayer
        if (player != null) {
            if (preserveState) {
                positionMs = if (player.playbackState == Player.STATE_ENDED) {
                    durationMs.coerceAtLeast(0L)
                } else {
                    player.currentPosition.coerceAtLeast(0L)
                }
            }
            playerListener?.let { player.removeListener(it) }
            runCatching {
                player.pause()
                player.stop()
                player.clearVideoSurface()
                player.release()
            }
        }
        playerListener = null
        exoPlayer = null
        preparedStreamKey = null
        attachedTextureView = null
        attachedOwner = PromoVideoSurfaceOwner.NONE
        if (!preserveState) {
            hasRenderedFirstFrame = false
            isPlaying = false
            isBuffering = false
            wantsPlay = false
        }
    }

    fun release() {
        clearWebActions()
        releaseExoPlayerInternal(preserveState = false)
    }
}

@Composable
fun rememberPromoVideoSession(
    videoUrl: String,
    youtubeVideoIdHint: String? = null
): PromoVideoSession {
    val context = LocalContext.current
    val session = remember(videoUrl, youtubeVideoIdHint) {
        PromoVideoSession(videoUrl = videoUrl, youtubeVideoIdHint = youtubeVideoIdHint)
    }

    LaunchedEffect(session, session.activeSurfaceOwner, session.wantsPlay, session.hasStarted) {
        if (session.activeSurfaceOwner == PromoVideoSurfaceOwner.NONE && !session.wantsPlay && !session.hasStarted) {
            return@LaunchedEffect
        }
        if (session.resolution == null && !session.isResolving) {
            session.isResolving = true
            val resolved = runCatching {
                PromoVideoStreamResolver.resolve(
                    videoUrl = session.videoUrl,
                    youtubeVideoIdHint = session.youtubeVideoIdHint
                )
            }.getOrNull()
            session.resolution = resolved
            session.isResolving = false
            if (resolved is PromoVideoResolution.FallbackEmbed && session.resolvedVideoId == null) {
                session.embedFailed = true
            }
        }
        val activeRes = session.resolution
        if (activeRes is PromoVideoResolution.DirectMedia &&
            !session.nativeFailed &&
            (session.wantsPlay || session.hasStarted) &&
            session.exoPlayer == null
        ) {
            session.ensureExoPlayer(context, activeRes)
        }
    }

    LaunchedEffect(session, session.isPlaying, session.isUserScrubbing) {
        while (session.isPlaying && !session.isUserScrubbing) {
            session.pollExoProgress()
            delay(200L)
        }
    }

    LaunchedEffect(
        session,
        session.hasRenderedFirstFrame,
        session.isPlaying,
        session.attachedTextureView,
        session.rawVideoAspectRatio
    ) {
        val existingCrop = session.detectedCrop
        if (existingCrop?.confirmed == true) return@LaunchedEffect
        if (!session.hasRenderedFirstFrame || session.rawVideoAspectRatio < 1.25f) return@LaunchedEffect
        val view = session.attachedTextureView ?: return@LaunchedEffect

        var prevCandidate: DetectedVideoCrop? = existingCrop
        var nonBarCount = 0
        val sampleDelays = longArrayOf(80L, 400L, 600L)
        for (waitMs in sampleDelays) {
            delay(waitMs)
            val tv = session.attachedTextureView ?: break
            if (!session.hasRenderedFirstFrame || session.detectedCrop?.confirmed == true) break
            val sample = detectPillarboxCrop(tv) ?: continue
            if (sample.activeWidthFrac >= 0.99f) {
                nonBarCount++
                if (nonBarCount >= 2) {
                    val cleanLandscape = DetectedVideoCrop(
                        activeWidthFrac = 1.0f,
                        leftBlackFrac = 0f,
                        rightBlackFrac = 0f,
                        confirmed = true
                    )
                    videoCropCache[session.videoUrl] = cleanLandscape
                    session.detectedCrop = cleanLandscape
                    break
                }
            } else {
                val shouldConfirm = sample.confirmed ||
                    (prevCandidate != null &&
                        prevCandidate.activeWidthFrac < 0.70f &&
                        abs(prevCandidate.activeWidthFrac - sample.activeWidthFrac) <= 0.08f)
                if (shouldConfirm) {
                    val confirmedCrop = sample.copy(confirmed = true)
                    videoCropCache[session.videoUrl] = confirmedCrop
                    session.detectedCrop = confirmedCrop
                    applyVideoTextureTransform(tv, session.rawVideoAspectRatio, confirmedCrop)
                    break
                } else {
                    prevCandidate = sample
                    session.detectedCrop = sample
                }
            }
        }
    }

    val lifecycleOwner = remember(context) { context.findVideoLifecycleOwner() }
    DisposableEffect(lifecycleOwner, session) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                session.pauseForLifecycle()
            }
        }
        lifecycleOwner?.lifecycle?.addObserver(observer)
        onDispose {
            lifecycleOwner?.lifecycle?.removeObserver(observer)
        }
    }

    DisposableEffect(session) {
        onDispose {
            session.release()
        }
    }

    return session
}

/**
 * Hoisted reactive playback state & control surface for [PromoVideoPlayer] so external
 * Liquid Glass SeekBars (Portrait below-card & Landscape bottom-edge) stay synchronized
 * without overlaying or obstructing the video surface.
 */
@Stable
class PromoVideoPlaybackController {
    var isPlaying by mutableStateOf(false)
        internal set
    var isBuffering by mutableStateOf(false)
        internal set
    var isEnded by mutableStateOf(false)
        internal set
    var hasStarted by mutableStateOf(false)
        internal set
    var positionMs by mutableLongStateOf(0L)
        internal set
    var durationMs by mutableLongStateOf(0L)
        internal set
    var bufferedPositionMs by mutableLongStateOf(0L)
        internal set
    var isUserScrubbing by mutableStateOf(false)
        internal set
    var isVideoSurfaceReady by mutableStateOf(false)
        internal set

    private var onTogglePlayPauseAction: (() -> Unit)? = null
    private var onSeekToAction: ((Long) -> Unit)? = null
    private var onReplayAction: (() -> Unit)? = null

    fun togglePlayPause() {
        onTogglePlayPauseAction?.invoke()
    }

    fun seekTo(ms: Long) {
        val clamped = if (durationMs > 0L) {
            ms.coerceIn(0L, durationMs)
        } else {
            ms.coerceAtLeast(0L)
        }
        positionMs = clamped
        if (isEnded && (durationMs <= 0L || clamped < durationMs)) {
            isEnded = false
        }
        onSeekToAction?.invoke(clamped)
    }

    fun replay() {
        onReplayAction?.invoke()
    }

    fun setScrubbing(scrubbing: Boolean) {
        isUserScrubbing = scrubbing
    }

    internal fun bindActions(
        onTogglePlayPause: () -> Unit,
        onSeekTo: (Long) -> Unit,
        onReplay: () -> Unit
    ) {
        onTogglePlayPauseAction = onTogglePlayPause
        onSeekToAction = onSeekTo
        onReplayAction = onReplay
    }

    internal fun clearActions() {
        onTogglePlayPauseAction = null
        onSeekToAction = null
        onReplayAction = null
    }

    internal fun syncState(
        isPlaying: Boolean,
        isBuffering: Boolean,
        isEnded: Boolean,
        hasStarted: Boolean,
        positionMs: Long,
        durationMs: Long,
        bufferedPositionMs: Long,
        isVideoSurfaceReady: Boolean
    ) {
        this.isPlaying = isPlaying
        this.isBuffering = isBuffering
        this.isEnded = isEnded
        this.hasStarted = hasStarted
        if (!isUserScrubbing) {
            this.positionMs = positionMs
        }
        this.durationMs = durationMs
        this.bufferedPositionMs = bufferedPositionMs
        this.isVideoSurfaceReady = isVideoSurfaceReady
    }
}

@Composable
fun rememberPromoVideoPlaybackController(videoUrl: String): PromoVideoPlaybackController {
    return remember(videoUrl) { PromoVideoPlaybackController() }
}

/**
 * Reusable zero-YouTube-overlay promo video player supporting both native Media3 ExoPlayer
 * (`TextureView`, compatible with `RoundedCornerShape`, `Rotate 90°`, and `Backdrop` Liquid Glass)
 * and a clean IFrame WebView fallback driven by an optional external [PromoVideoPlaybackController].
 */
@Composable
fun PromoVideoPlayer(
    videoUrl: String,
    posterUrl: String?,
    isActive: Boolean,
    isMuted: Boolean,
    onToggleMute: () -> Unit,
    backdrop: Backdrop? = null,
    showSeekBar: Boolean = true,
    cornerRadius: Dp = 20.dp,
    onTapVideo: (() -> Unit)? = null,
    externalChromeVisible: Boolean = true,
    onUserInteraction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    youtubeVideoIdHint: String? = null,
    autoPlay: Boolean = false,
    initialEmbedFailed: Boolean = false,
    onEmbedFailed: (() -> Unit)? = null,
    onScrubbingChanged: ((Boolean) -> Unit)? = null,
    onPlaybackActiveChanged: ((Boolean) -> Unit)? = null,
    playbackController: PromoVideoPlaybackController? = null,
    surfaceOwner: PromoVideoSurfaceOwner = PromoVideoSurfaceOwner.INLINE,
    session: PromoVideoSession? = null,
    mediaBackdrop: LayerBackdrop? = null
) {
    val context = LocalContext.current
    val resolvedVideoId = remember(videoUrl, youtubeVideoIdHint) {
        extractYouTubeVideoId(videoUrl) ?: extractYouTubeVideoId(youtubeVideoIdHint)
    }
    val effectivePosterUrl = remember(posterUrl, resolvedVideoId) {
        posterUrl?.takeIf { it.isNotBlank() }
            ?: resolvedVideoId?.let { "https://img.youtube.com/vi/$it/hqdefault.jpg" }
    }

    if (session != null) {
        SharedSessionPromoPlayer(
            session = session,
            surfaceOwner = surfaceOwner,
            posterUrl = effectivePosterUrl,
            isActive = isActive,
            isMuted = isMuted,
            onToggleMute = onToggleMute,
            backdrop = backdrop,
            mediaBackdrop = mediaBackdrop,
            showSeekBar = showSeekBar,
            cornerRadius = cornerRadius,
            onTapVideo = onTapVideo,
            externalChromeVisible = externalChromeVisible,
            onUserInteraction = onUserInteraction,
            initialEmbedFailed = initialEmbedFailed,
            onEmbedFailed = onEmbedFailed,
            onScrubbingChanged = onScrubbingChanged,
            onPlaybackActiveChanged = onPlaybackActiveChanged,
            playbackController = playbackController,
            modifier = modifier
        )
        return
    }

    var resolution by remember(videoUrl, youtubeVideoIdHint) {
        mutableStateOf<PromoVideoResolution?>(null)
    }
    var nativeFailed by remember(videoUrl, youtubeVideoIdHint) { mutableStateOf(false) }
    var embedFailed by remember(videoUrl, initialEmbedFailed) {
        mutableStateOf(initialEmbedFailed)
    }

    var isPlaying by remember(videoUrl) { mutableStateOf(false) }
    var isBuffering by remember(videoUrl) { mutableStateOf(false) }
    var isEnded by remember(videoUrl) { mutableStateOf(false) }
    var hasStartedOnce by remember(videoUrl) { mutableStateOf(false) }
    var positionMs by remember(videoUrl) { mutableLongStateOf(0L) }
    var durationMs by remember(videoUrl) { mutableLongStateOf(0L) }
    var bufferedPositionMs by remember(videoUrl) { mutableLongStateOf(0L) }
    var isScrubbing by remember(videoUrl) { mutableStateOf(false) }

    var internalHudVisible by remember(videoUrl) { mutableStateOf(true) }
    var hudInteractionTick by remember(videoUrl) { mutableLongStateOf(0L) }

    val currentOnPlaybackActiveChanged by rememberUpdatedState(onPlaybackActiveChanged)
    val currentOnEmbedFailed by rememberUpdatedState(onEmbedFailed)
    val currentOnScrubbingChanged by rememberUpdatedState(onScrubbingChanged)
    val currentOnUserInteraction by rememberUpdatedState(onUserInteraction)

    LaunchedEffect(playbackController?.isUserScrubbing) {
        val scrubbing = playbackController?.isUserScrubbing ?: return@LaunchedEffect
        isScrubbing = scrubbing
        currentOnScrubbingChanged?.invoke(scrubbing)
    }

    LaunchedEffect(isPlaying) {
        currentOnPlaybackActiveChanged?.invoke(isPlaying)
    }

    LaunchedEffect(videoUrl, youtubeVideoIdHint, isActive) {
        if (!isActive && resolution == null) return@LaunchedEffect
        if (resolution == null) {
            resolution = PromoVideoStreamResolver.resolve(
                videoUrl = videoUrl,
                youtubeVideoIdHint = youtubeVideoIdHint
            )
        }
    }

    LaunchedEffect(isActive) {
        if (!isActive) {
            isPlaying = false
            isBuffering = false
            internalHudVisible = true
            playbackController?.setScrubbing(false)
            playbackController?.syncState(
                isPlaying = false,
                isBuffering = false,
                isEnded = isEnded,
                hasStarted = hasStartedOnce,
                positionMs = positionMs,
                durationMs = durationMs,
                bufferedPositionMs = bufferedPositionMs,
                isVideoSurfaceReady = false
            )
        }
    }

    DisposableEffect(playbackController) {
        onDispose {
            playbackController?.setScrubbing(false)
            playbackController?.clearActions()
        }
    }

    // Standalone auto-hide after 2.2s when external chrome callback is not managing visibility.
    LaunchedEffect(
        onTapVideo,
        isActive,
        isPlaying,
        internalHudVisible,
        isScrubbing,
        hudInteractionTick
    ) {
        if (onTapVideo == null && isActive && isPlaying && internalHudVisible && !isScrubbing) {
            delay(2_200L)
            internalHudVisible = false
        }
    }

    val effectiveChromeVisible = if (onTapVideo != null) {
        externalChromeVisible
    } else {
        internalHudVisible || !isPlaying
    }

    val clipShape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val posterBackdrop = rememberLayerBackdrop()

    fun notifyInteraction() {
        hudInteractionTick++
        internalHudVisible = true
        currentOnUserInteraction?.invoke()
    }

    fun handleVideoSurfaceTap() {
        if (embedFailed) {
            openPromoVideoExternally(context, videoUrl)
            return
        }
        if (onTapVideo != null) {
            onTapVideo()
        } else {
            internalHudVisible = !internalHudVisible
            if (internalHudVisible) hudInteractionTick++
        }
    }

    var userRequestedAutoPlay by remember(videoUrl) { mutableStateOf(autoPlay) }
    val activeResolution = resolution
    if (!nativeFailed && activeResolution is PromoVideoResolution.DirectMedia) {
        NativeExoPromoPlayer(
            media = activeResolution,
            posterUrl = effectivePosterUrl,
            posterBackdrop = posterBackdrop,
            clipShape = clipShape,
            isActive = isActive,
            isMuted = isMuted,
            autoPlay = userRequestedAutoPlay || autoPlay,
            showSeekBar = showSeekBar,
            chromeVisible = effectiveChromeVisible,
            backdrop = backdrop,
            playbackController = playbackController,
            onToggleMute = {
                notifyInteraction()
                onToggleMute()
            },
            onTapVideo = ::handleVideoSurfaceTap,
            onUserInteraction = ::notifyInteraction,
            onStateUpdate = { playing, buffering, ended, started, pos, dur, buf, surfaceReady ->
                isPlaying = playing
                isBuffering = buffering
                isEnded = ended
                hasStartedOnce = started
                positionMs = pos
                durationMs = dur
                bufferedPositionMs = buf
                playbackController?.syncState(
                    isPlaying = playing,
                    isBuffering = buffering,
                    isEnded = ended,
                    hasStarted = started,
                    positionMs = pos,
                    durationMs = dur,
                    bufferedPositionMs = buf,
                    isVideoSurfaceReady = surfaceReady
                )
            },
            onPlaybackFailed = {
                PromoVideoStreamResolver.invalidate(videoUrl)
                nativeFailed = true
                if (resolvedVideoId == null) {
                    embedFailed = true
                    currentOnEmbedFailed?.invoke()
                }
            },
            modifier = modifier
        )
    } else if (activeResolution == null && !embedFailed && !nativeFailed) {
        LaunchedEffect(playbackController, userRequestedAutoPlay) {
            playbackController?.bindActions(
                onTogglePlayPause = {
                    notifyInteraction()
                    userRequestedAutoPlay = !userRequestedAutoPlay
                },
                onSeekTo = {},
                onReplay = {
                    notifyInteraction()
                    userRequestedAutoPlay = true
                }
            )
            playbackController?.syncState(
                isPlaying = false,
                isBuffering = userRequestedAutoPlay,
                isEnded = false,
                hasStarted = false,
                positionMs = 0L,
                durationMs = 0L,
                bufferedPositionMs = 0L,
                isVideoSurfaceReady = false
            )
        }
        // While PromoVideoStreamResolver resolves the stream off-main-thread (<1-2s), display the
        // clean poster frame without prematurely inflating Chromium WebView.
        Box(
            modifier = modifier
                .clip(clipShape)
                .background(Color.Black)
                .clickable(
                    interactionSource = null,
                    indication = null,
                    onClick = ::handleVideoSurfaceTap
                ),
            contentAlignment = Alignment.Center
        ) {
            PromoPosterLayer(
                posterUrl = effectivePosterUrl,
                posterBackdrop = posterBackdrop
            )
            if (!userRequestedAutoPlay) {
                IosLiquidGlassCircleButton(
                    icon = Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(R.string.detail_play_trailer_cd),
                    onClick = {
                        notifyInteraction()
                        userRequestedAutoPlay = true
                    },
                    backdrop = posterBackdrop,
                    isActive = true,
                    size = 58.dp,
                    iconSize = 30.dp,
                    iconTint = Color.White,
                    surfaceColor = Color.Black.copy(alpha = 0.42f)
                )
            } else {
                CircularProgressIndicator(
                    color = Color.White.copy(alpha = 0.88f),
                    strokeWidth = 2.5.dp,
                    modifier = Modifier.size(44.dp)
                )
            }
        }
    } else {
        WebViewFallbackPromoPlayer(
            videoUrl = videoUrl,
            videoId = resolvedVideoId,
            posterUrl = effectivePosterUrl,
            posterBackdrop = posterBackdrop,
            clipShape = clipShape,
            isActive = isActive,
            isMuted = isMuted,
            autoPlay = userRequestedAutoPlay || autoPlay,
            showSeekBar = showSeekBar,
            chromeVisible = effectiveChromeVisible,
            embedFailed = embedFailed || (activeResolution != null && resolvedVideoId == null),
            backdrop = backdrop,
            playbackController = playbackController,
            onToggleMute = {
                notifyInteraction()
                onToggleMute()
            },
            onTapVideo = ::handleVideoSurfaceTap,
            onUserInteraction = ::notifyInteraction,
            onStateUpdate = { playing, buffering, ended, started, pos, dur, buf, surfaceReady ->
                isPlaying = playing
                isBuffering = buffering
                isEnded = ended
                hasStartedOnce = started
                positionMs = pos
                durationMs = dur
                bufferedPositionMs = buf
                playbackController?.syncState(
                    isPlaying = playing,
                    isBuffering = buffering,
                    isEnded = ended,
                    hasStarted = started,
                    positionMs = pos,
                    durationMs = dur,
                    bufferedPositionMs = buf,
                    isVideoSurfaceReady = surfaceReady
                )
            },
            onEmbedFailed = {
                embedFailed = true
                currentOnEmbedFailed?.invoke()
            },
            modifier = modifier
        )
    }
}

@Composable
private fun SharedSessionPromoPlayer(
    session: PromoVideoSession,
    surfaceOwner: PromoVideoSurfaceOwner,
    posterUrl: String?,
    isActive: Boolean,
    isMuted: Boolean,
    onToggleMute: () -> Unit,
    backdrop: Backdrop?,
    mediaBackdrop: LayerBackdrop?,
    showSeekBar: Boolean,
    cornerRadius: Dp,
    onTapVideo: (() -> Unit)?,
    externalChromeVisible: Boolean,
    onUserInteraction: (() -> Unit)?,
    initialEmbedFailed: Boolean,
    onEmbedFailed: (() -> Unit)?,
    onScrubbingChanged: ((Boolean) -> Unit)?,
    onPlaybackActiveChanged: ((Boolean) -> Unit)?,
    playbackController: PromoVideoPlaybackController?,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var internalHudVisible by remember(session) { mutableStateOf(true) }
    var hudInteractionTick by remember(session) { mutableLongStateOf(0L) }

    val currentOnPlaybackActiveChanged by rememberUpdatedState(onPlaybackActiveChanged)
    val currentOnEmbedFailed by rememberUpdatedState(onEmbedFailed)
    val currentOnScrubbingChanged by rememberUpdatedState(onScrubbingChanged)
    val currentOnUserInteraction by rememberUpdatedState(onUserInteraction)

    val isSurfaceOwner = isActive && session.activeSurfaceOwner == surfaceOwner

    LaunchedEffect(session.isMuted, isMuted) {
        if (session.isMuted != isMuted) {
            session.setMuted(isMuted)
        }
    }

    LaunchedEffect(initialEmbedFailed) {
        if (initialEmbedFailed) {
            session.embedFailed = true
        }
    }

    LaunchedEffect(session.embedFailed) {
        if (session.embedFailed) {
            currentOnEmbedFailed?.invoke()
        }
    }

    LaunchedEffect(playbackController?.isUserScrubbing) {
        val scrubbing = playbackController?.isUserScrubbing ?: return@LaunchedEffect
        session.setScrubbing(scrubbing)
        currentOnScrubbingChanged?.invoke(scrubbing)
    }

    LaunchedEffect(session.isPlaying) {
        currentOnPlaybackActiveChanged?.invoke(session.isPlaying)
    }

    LaunchedEffect(
        session,
        isSurfaceOwner,
        session.isPlaying,
        session.isBuffering,
        session.isEnded,
        session.hasStarted,
        session.positionMs,
        session.durationMs,
        session.bufferedPositionMs,
        session.hasRenderedFirstFrame
    ) {
        playbackController?.syncState(
            isPlaying = session.isPlaying,
            isBuffering = session.isBuffering,
            isEnded = session.isEnded,
            hasStarted = session.hasStarted,
            positionMs = session.positionMs,
            durationMs = session.durationMs,
            bufferedPositionMs = session.bufferedPositionMs,
            isVideoSurfaceReady = session.hasRenderedFirstFrame && isSurfaceOwner
        )
    }

    fun notifyInteraction() {
        hudInteractionTick++
        internalHudVisible = true
        currentOnUserInteraction?.invoke()
    }

    DisposableEffect(playbackController, session, context) {
        playbackController?.bindActions(
            onTogglePlayPause = {
                notifyInteraction()
                session.togglePlayPause(context)
            },
            onSeekTo = { ms ->
                notifyInteraction()
                session.seekTo(ms)
            },
            onReplay = {
                notifyInteraction()
                session.replay(context)
            }
        )
        onDispose {
            playbackController?.setScrubbing(false)
            playbackController?.clearActions()
        }
    }

    LaunchedEffect(
        onTapVideo,
        isSurfaceOwner,
        session.isPlaying,
        internalHudVisible,
        session.isUserScrubbing,
        hudInteractionTick
    ) {
        if (onTapVideo == null && isSurfaceOwner && session.isPlaying && internalHudVisible && !session.isUserScrubbing) {
            delay(2_200L)
            internalHudVisible = false
        }
    }

    val effectiveChromeVisible = if (onTapVideo != null) {
        externalChromeVisible
    } else {
        internalHudVisible || !session.isPlaying
    }

    val clipShape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val ownedBackdrop = rememberLayerBackdrop()
    val effectiveMediaBackdrop = mediaBackdrop ?: ownedBackdrop
    val activeGlassBackdrop = backdrop ?: effectiveMediaBackdrop
    val needsLiveBackdrop = LocalLiquidGlassConfig.current.needsButtonsLiveBackdrop

    fun handleVideoSurfaceTap() {
        if (session.embedFailed) {
            openPromoVideoExternally(context, session.videoUrl)
            return
        }
        if (onTapVideo != null) {
            onTapVideo()
        } else {
            internalHudVisible = !internalHudVisible
            if (internalHudVisible) hudInteractionTick++
        }
    }

    val isWebFallback = (session.nativeFailed || session.resolution is PromoVideoResolution.FallbackEmbed) &&
        session.resolution != null
    if (isWebFallback) {
        WebViewFallbackPromoPlayer(
            videoUrl = session.videoUrl,
            videoId = session.resolvedVideoId,
            posterUrl = posterUrl,
            posterBackdrop = effectiveMediaBackdrop,
            clipShape = clipShape,
            isActive = isSurfaceOwner,
            isMuted = isMuted,
            autoPlay = session.wantsPlay,
            showSeekBar = showSeekBar,
            chromeVisible = effectiveChromeVisible,
            embedFailed = session.embedFailed || session.resolvedVideoId == null,
            backdrop = activeGlassBackdrop,
            playbackController = playbackController,
            onToggleMute = {
                notifyInteraction()
                onToggleMute()
            },
            onTapVideo = ::handleVideoSurfaceTap,
            onUserInteraction = ::notifyInteraction,
            onStateUpdate = { playing, buffering, ended, started, pos, dur, buf, surfaceReady ->
                session.isPlaying = playing
                session.isBuffering = buffering
                session.isEnded = ended
                if (started) session.hasStarted = true
                if (!session.isUserScrubbing && pos > 0L) session.positionMs = pos
                if (dur > 0L) session.durationMs = dur
                session.bufferedPositionMs = buf
                playbackController?.syncState(
                    isPlaying = playing,
                    isBuffering = buffering,
                    isEnded = ended,
                    hasStarted = session.hasStarted,
                    positionMs = pos,
                    durationMs = dur,
                    bufferedPositionMs = buf,
                    isVideoSurfaceReady = surfaceReady
                )
            },
            onEmbedFailed = {
                session.embedFailed = true
                currentOnEmbedFailed?.invoke()
            },
            session = session,
            modifier = modifier
        )
        return
    }

    Box(
        modifier = modifier
            .clip(clipShape)
            .background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        // Underlay captured ONCE by layerBackdrop over BOTH thumbnail and live TextureView video frames.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (needsLiveBackdrop) Modifier.layerBackdrop(effectiveMediaBackdrop) else Modifier)
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            val shouldMountTexture = isSurfaceOwner &&
                !session.nativeFailed &&
                (session.hasStarted || session.wantsPlay)
            if (shouldMountTexture) {
                val rawAspect = session.rawVideoAspectRatio
                val confirmedCrop = session.detectedCrop?.takeIf { it.confirmed }
                AndroidView(
                    factory = { ctx ->
                        TextureView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            isOpaque = false
                            addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                                applyVideoTextureTransform(
                                    v as TextureView,
                                    session.rawVideoAspectRatio,
                                    session.detectedCrop
                                )
                            }
                            session.attachTextureView(surfaceOwner, this)
                        }
                    },
                    update = { view ->
                        session.attachTextureView(surfaceOwner, view)
                        applyVideoTextureTransform(view, rawAspect, confirmedCrop)
                    },
                    onRelease = { view ->
                        session.detachTextureView(surfaceOwner, view)
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }

            val showPoster = !(session.hasStarted && session.hasRenderedFirstFrame) || !isSurfaceOwner
            if (showPoster) {
                PromoPosterImage(posterUrl = posterUrl)
            }
        }

        // Full-surface tap barrier above TextureView (below circular glass buttons)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = null,
                    indication = null,
                    onClick = ::handleVideoSurfaceTap
                )
        )

        if (isSurfaceOwner && session.isBuffering && !session.isPlaying) {
            CircularProgressIndicator(
                color = Color.White.copy(alpha = 0.90f),
                strokeWidth = 2.5.dp,
                modifier = Modifier.size(44.dp)
            )
        }

        val showCenterOverlay =
            (!session.isPlaying && !session.isBuffering && (effectiveChromeVisible || !session.hasStarted || session.isEnded)) ||
                (!showSeekBar && session.isPlaying && effectiveChromeVisible && !session.isBuffering)
        AnimatedVisibility(
            visible = showCenterOverlay,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(150)),
            modifier = Modifier.align(Alignment.Center)
        ) {
            val centerIcon = when {
                session.isPlaying -> Icons.Rounded.Pause
                session.isEnded -> Icons.Rounded.Replay
                else -> Icons.Rounded.PlayArrow
            }
            val centerDesc = when {
                session.isPlaying -> stringResource(R.string.detail_pause_trailer_cd)
                session.isEnded -> stringResource(R.string.detail_replay_trailer_cd)
                else -> stringResource(R.string.detail_play_trailer_cd)
            }
            IosLiquidGlassCircleButton(
                icon = centerIcon,
                contentDescription = centerDesc,
                onClick = {
                    notifyInteraction()
                    if (session.isEnded) session.replay(context) else session.togglePlayPause(context)
                },
                backdrop = effectiveMediaBackdrop,
                isActive = true,
                size = 58.dp,
                iconSize = 30.dp,
                iconTint = Color.White,
                surfaceColor = Color.Black.copy(alpha = 0.34f)
            )
        }

        if (!showSeekBar && isSurfaceOwner && session.hasStarted) {
            val compactHudAlpha by animateFloatAsState(
                targetValue = if (effectiveChromeVisible || !session.isPlaying) 1f else 0f,
                animationSpec = tween(180),
                label = "compactMuteAlpha"
            )
            if (compactHudAlpha > 0.01f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                        .graphicsLayer { alpha = compactHudAlpha }
                ) {
                    IosLiquidGlassCircleButton(
                        icon = if (isMuted) {
                            Icons.AutoMirrored.Rounded.VolumeOff
                        } else {
                            Icons.AutoMirrored.Rounded.VolumeUp
                        },
                        contentDescription = stringResource(
                            if (isMuted) R.string.detail_unmute_trailer_cd else R.string.detail_mute_trailer_cd
                        ),
                        onClick = {
                            notifyInteraction()
                            onToggleMute()
                        },
                        backdrop = effectiveMediaBackdrop,
                        isActive = effectiveChromeVisible || !session.isPlaying,
                        size = 34.dp,
                        iconSize = 16.dp,
                        iconTint = Color.White,
                        surfaceColor = Color.Black.copy(alpha = 0.36f)
                    )
                }
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun NativeExoPromoPlayer(
    media: PromoVideoResolution.DirectMedia,
    posterUrl: String?,
    posterBackdrop: com.kyant.backdrop.backdrops.LayerBackdrop,
    clipShape: RoundedCornerShape,
    isActive: Boolean,
    isMuted: Boolean,
    autoPlay: Boolean,
    showSeekBar: Boolean,
    chromeVisible: Boolean,
    backdrop: Backdrop?,
    playbackController: PromoVideoPlaybackController?,
    onToggleMute: () -> Unit,
    onTapVideo: () -> Unit,
    onUserInteraction: () -> Unit,
    onStateUpdate: (
        playing: Boolean,
        buffering: Boolean,
        ended: Boolean,
        started: Boolean,
        posMs: Long,
        durMs: Long,
        bufMs: Long,
        surfaceReady: Boolean
    ) -> Unit,
    onPlaybackFailed: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var savedPositionMs by remember(media.streamUrl) { mutableLongStateOf(0L) }
    var wantsPlay by remember(media.streamUrl, autoPlay) { mutableStateOf(autoPlay) }
    var hasRenderedFirstFrame by remember(media.streamUrl) { mutableStateOf(false) }
    var hasStartedPlayback by remember(media.streamUrl) { mutableStateOf(false) }
    var isPlaying by remember(media.streamUrl) { mutableStateOf(false) }
    var isBuffering by remember(media.streamUrl) { mutableStateOf(false) }
    var isEnded by remember(media.streamUrl) { mutableStateOf(false) }
    var positionMs by remember(media.streamUrl) { mutableLongStateOf(0L) }
    var durationMs by remember(media.streamUrl) { mutableLongStateOf(0L) }
    var bufferedPositionMs by remember(media.streamUrl) { mutableLongStateOf(0L) }
    var videoAspectRatio by remember(media.streamUrl) { mutableFloatStateOf(0f) }
    var seekGraceUntilUptimeMs by remember(media.streamUrl) { mutableLongStateOf(0L) }

    val isUserScrubbing = playbackController?.isUserScrubbing == true
    val currentIsUserScrubbing by rememberUpdatedState(isUserScrubbing)
    val currentOnStateUpdate by rememberUpdatedState(onStateUpdate)
    val currentOnPlaybackFailed by rememberUpdatedState(onPlaybackFailed)

    fun publishState() {
        currentOnStateUpdate(
            isPlaying,
            isBuffering,
            isEnded,
            hasStartedPlayback,
            positionMs,
            durationMs,
            bufferedPositionMs,
            hasRenderedFirstFrame && isActive
        )
    }

    Box(
        modifier = modifier
            .clip(clipShape)
            .background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        var activePlayer by remember { mutableStateOf<ExoPlayer?>(null) }
        var isPlayerReleased by remember { mutableStateOf(false) }
        var forceSoftwareDecoder by remember(media.streamUrl, media.audioUrl) { mutableStateOf(false) }
        var isRetryingDecoder by remember(media.streamUrl, media.audioUrl) { mutableStateOf(false) }

        fun togglePlayPause() {
            val player = activePlayer
            onUserInteraction()
            if (player == null) {
                wantsPlay = !wantsPlay
                isBuffering = wantsPlay
                publishState()
                return
            }
            if (player.isPlaying) {
                wantsPlay = false
                player.playWhenReady = false
                player.pause()
            } else {
                if (player.playbackState == Player.STATE_ENDED) {
                    seekGraceUntilUptimeMs = SystemClock.uptimeMillis() + 450L
                    player.seekTo(0L)
                    positionMs = 0L
                    savedPositionMs = 0L
                    isEnded = false
                }
                wantsPlay = true
                isBuffering = player.playbackState != Player.STATE_READY
                player.playWhenReady = true
                player.play()
            }
            publishState()
        }

        fun seekToPosition(targetMs: Long) {
            onUserInteraction()
            val clamped = if (durationMs > 0L) targetMs.coerceIn(0L, durationMs) else targetMs.coerceAtLeast(0L)
            seekGraceUntilUptimeMs = SystemClock.uptimeMillis() + 450L
            positionMs = clamped
            savedPositionMs = clamped
            activePlayer?.seekTo(clamped)
            if (isEnded && (durationMs <= 0L || clamped < durationMs)) {
                isEnded = false
            }
            publishState()
        }

        fun replayFromStart() {
            onUserInteraction()
            seekGraceUntilUptimeMs = SystemClock.uptimeMillis() + 450L
            positionMs = 0L
            savedPositionMs = 0L
            isEnded = false
            val player = activePlayer
            if (player == null) {
                wantsPlay = true
                isBuffering = true
                publishState()
                return
            }
            player.seekTo(0L)
            wantsPlay = true
            isBuffering = player.playbackState != Player.STATE_READY
            player.playWhenReady = true
            player.play()
            publishState()
        }

        DisposableEffect(playbackController, media.streamUrl, activePlayer) {
            playbackController?.bindActions(
                onTogglePlayPause = { togglePlayPause() },
                onSeekTo = { ms -> seekToPosition(ms) },
                onReplay = { replayFromStart() }
            )
            publishState()
            onDispose {
                playbackController?.clearActions()
            }
        }

        if (isActive) {
            val exoPlayer = remember(media.streamUrl, media.audioUrl, forceSoftwareDecoder) {
                isPlayerReleased = false
                isRetryingDecoder = false
                val httpFactory = DefaultHttpDataSource.Factory()
                    .setAllowCrossProtocolRedirects(true)
                    .setConnectTimeoutMs(8_000)
                    .setReadTimeoutMs(8_000)
                    .apply {
                        if (!media.userAgent.isNullOrBlank()) {
                            setUserAgent(media.userAgent)
                        }
                    }
                val renderersFactory = DefaultRenderersFactory(context)
                    .setEnableDecoderFallback(true)
                    .apply {
                        if (forceSoftwareDecoder) {
                            setMediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
                                MediaCodecUtil.getDecoderInfos(
                                    mimeType,
                                    requiresSecureDecoder,
                                    requiresTunnelingDecoder
                                )
                                    .filterNot { it.name.contains("goldfish", ignoreCase = true) }
                                    .sortedBy { if (it.softwareOnly) 0 else 1 }
                            }
                        }
                    }
                val mediaSourceFactory = DefaultMediaSourceFactory(httpFactory)
                val player = ExoPlayer.Builder(context, renderersFactory)
                    .setMediaSourceFactory(mediaSourceFactory)
                    .build()
                val itemBuilder = MediaItem.Builder().setUri(media.streamUrl)
                if (media.isHls) {
                    itemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
                } else if (!media.mimeType.isNullOrBlank()) {
                    itemBuilder.setMimeType(MimeTypes.VIDEO_MP4)
                }
                val videoSource = mediaSourceFactory.createMediaSource(itemBuilder.build())
                val pairedAudioUrl = media.audioUrl
                if (!pairedAudioUrl.isNullOrBlank()) {
                    val audioItem = MediaItem.Builder()
                        .setUri(pairedAudioUrl)
                        .setMimeType(MimeTypes.AUDIO_MP4)
                        .build()
                    val audioSource = mediaSourceFactory.createMediaSource(audioItem)
                    player.setMediaSource(MergingMediaSource(videoSource, audioSource))
                } else {
                    player.setMediaSource(videoSource)
                }
                player.repeatMode = Player.REPEAT_MODE_OFF
                player.volume = if (isMuted) 0f else 1f
                if (savedPositionMs > 0L) {
                    player.seekTo(savedPositionMs)
                }
                player.playWhenReady = wantsPlay
                player.prepare()
                player
            }

            DisposableEffect(exoPlayer) {
                activePlayer = exoPlayer
                val listener = object : Player.Listener {
                    override fun onRenderedFirstFrame() {
                        hasRenderedFirstFrame = true
                        publishState()
                    }

                    override fun onVideoSizeChanged(videoSize: VideoSize) {
                        if (videoSize.width > 0 && videoSize.height > 0) {
                            val ratio = (videoSize.width.toFloat() * videoSize.pixelWidthHeightRatio) /
                                videoSize.height.toFloat()
                            if (ratio.isFinite() && ratio in 0.25f..4.0f) {
                                videoAspectRatio = ratio
                            }
                        }
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        val dur = exoPlayer.duration.takeIf { it > 0L } ?: durationMs
                        durationMs = dur
                        if (!currentIsUserScrubbing && SystemClock.uptimeMillis() >= seekGraceUntilUptimeMs) {
                            positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                        }
                        bufferedPositionMs = exoPlayer.bufferedPosition.coerceAtLeast(0L)
                        isBuffering = playbackState == Player.STATE_BUFFERING && wantsPlay
                        isEnded = playbackState == Player.STATE_ENDED
                        if (isEnded) {
                            wantsPlay = false
                            isPlaying = false
                            if (!currentIsUserScrubbing && dur > 0L) positionMs = dur
                        }
                        publishState()
                    }

                    override fun onIsPlayingChanged(playing: Boolean) {
                        isPlaying = playing
                        if (playing) {
                            hasStartedPlayback = true
                            isEnded = false
                            isBuffering = false
                        }
                        val dur = exoPlayer.duration.takeIf { it > 0L } ?: durationMs
                        durationMs = dur
                        if (!currentIsUserScrubbing && SystemClock.uptimeMillis() >= seekGraceUntilUptimeMs) {
                            positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                        }
                        bufferedPositionMs = exoPlayer.bufferedPosition.coerceAtLeast(0L)
                        publishState()
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        val isDecoderError = error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
                            error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ||
                            error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ||
                            error.cause?.javaClass?.simpleName?.contains("Decoder", ignoreCase = true) == true
                        if (!forceSoftwareDecoder && isDecoderError) {
                            isRetryingDecoder = true
                            isBuffering = wantsPlay
                            forceSoftwareDecoder = true
                            publishState()
                            return
                        }
                        isPlaying = false
                        isBuffering = false
                        wantsPlay = false
                        publishState()
                        currentOnPlaybackFailed()
                    }
                }
                exoPlayer.addListener(listener)

                onDispose {
                    savedPositionMs = if (exoPlayer.playbackState == Player.STATE_ENDED) {
                        0L
                    } else {
                        exoPlayer.currentPosition.coerceAtLeast(0L)
                    }
                    if (!isRetryingDecoder) {
                        wantsPlay = exoPlayer.playWhenReady && exoPlayer.isPlaying
                    }
                    isPlayerReleased = true
                    exoPlayer.removeListener(listener)
                    exoPlayer.pause()
                    exoPlayer.stop()
                    exoPlayer.clearVideoSurface()
                    exoPlayer.release()
                    activePlayer = null
                    hasRenderedFirstFrame = false
                    isPlaying = false
                    isBuffering = false
                    publishState()
                }
            }

            LaunchedEffect(exoPlayer, isMuted) {
                exoPlayer.volume = if (isMuted) 0f else 1f
            }

            LaunchedEffect(exoPlayer, isPlaying, isUserScrubbing) {
                while (isPlaying && !currentIsUserScrubbing) {
                    val dur = exoPlayer.duration.takeIf { it > 0L } ?: durationMs
                    durationMs = dur
                    if (!currentIsUserScrubbing && SystemClock.uptimeMillis() >= seekGraceUntilUptimeMs) {
                        positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                    }
                    bufferedPositionMs = exoPlayer.bufferedPosition.coerceAtLeast(0L)
                    publishState()
                    delay(200L)
                }
            }

            val videoBoxModifier = if (videoAspectRatio > 0f) {
                Modifier.aspectRatio(videoAspectRatio)
            } else {
                Modifier.fillMaxSize()
            }

            Box(
                modifier = videoBoxModifier,
                contentAlignment = Alignment.Center
            ) {
                AndroidView(
                    factory = { ctx ->
                        TextureView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            isOpaque = false
                            exoPlayer.setVideoTextureView(this)
                        }
                    },
                    update = { view ->
                        if (!isPlayerReleased) {
                            exoPlayer.setVideoTextureView(view)
                        }
                    },
                    onRelease = { view ->
                        if (!isPlayerReleased) {
                            exoPlayer.clearVideoTextureView(view)
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // Smooth poster overlay until first rendered video frame after starting playback
        val showPoster = !(hasStartedPlayback && hasRenderedFirstFrame && isActive)
        if (showPoster) {
            PromoPosterLayer(
                posterUrl = posterUrl,
                posterBackdrop = posterBackdrop
            )
        }

        // Full-surface tap target so tapping anywhere toggles HUD/SeekBar cleanly
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = null,
                    indication = null,
                    onClick = onTapVideo
                )
        )

        // Subtle buffering spinner only when genuinely stalling
        if (isActive && isBuffering && !isPlaying) {
            CircularProgressIndicator(
                color = Color.White.copy(alpha = 0.90f),
                strokeWidth = 2.5.dp,
                modifier = Modifier.size(44.dp)
            )
        }

        // Single crisp center Play/Replay overlay (and Pause ONLY in inline compact mode without external SeekBar)
        val showCenterOverlay =
            (!isPlaying && !isBuffering && (chromeVisible || !hasStartedPlayback || isEnded)) ||
                (!showSeekBar && playbackController == null && isPlaying && chromeVisible && !isBuffering)
        AnimatedVisibility(
            visible = showCenterOverlay,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(150)),
            modifier = Modifier.align(Alignment.Center)
        ) {
            val usePosterGlass = showPoster
            val centerIcon = when {
                isPlaying -> Icons.Rounded.Pause
                isEnded -> Icons.Rounded.Replay
                else -> Icons.Rounded.PlayArrow
            }
            val centerDesc = when {
                isPlaying -> stringResource(R.string.detail_pause_trailer_cd)
                isEnded -> stringResource(R.string.detail_replay_trailer_cd)
                else -> stringResource(R.string.detail_play_trailer_cd)
            }
            IosLiquidGlassCircleButton(
                icon = centerIcon,
                contentDescription = centerDesc,
                onClick = { if (isEnded) replayFromStart() else togglePlayPause() },
                backdrop = if (usePosterGlass) posterBackdrop else backdrop,
                isActive = true,
                size = 58.dp,
                iconSize = 30.dp,
                iconTint = Color.White,
                surfaceColor = Color.Black.copy(alpha = 0.42f)
            )
        }

        // Compact inline mute pill ONLY when SeekBar is disabled and no external controller is attached (PreviewPromoVideoCard mode)
        if (!showSeekBar && playbackController == null && isActive && hasStartedPlayback) {
            val compactHudAlpha by animateFloatAsState(
                targetValue = if (chromeVisible || !isPlaying) 1f else 0f,
                animationSpec = tween(180),
                label = "compactMuteAlpha"
            )
            if (compactHudAlpha > 0.01f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                        .graphicsLayer { alpha = compactHudAlpha }
                ) {
                    IosLiquidGlassCircleButton(
                        icon = if (isMuted) {
                            Icons.AutoMirrored.Rounded.VolumeOff
                        } else {
                            Icons.AutoMirrored.Rounded.VolumeUp
                        },
                        contentDescription = stringResource(
                            if (isMuted) R.string.detail_unmute_trailer_cd else R.string.detail_mute_trailer_cd
                        ),
                        onClick = onToggleMute,
                        backdrop = backdrop,
                        isActive = chromeVisible || !isPlaying,
                        size = 34.dp,
                        iconSize = 16.dp,
                        iconTint = Color.White,
                        surfaceColor = Color.Black.copy(alpha = 0.44f)
                    )
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun WebViewFallbackPromoPlayer(
    videoUrl: String,
    videoId: String?,
    posterUrl: String?,
    posterBackdrop: com.kyant.backdrop.backdrops.LayerBackdrop,
    clipShape: RoundedCornerShape,
    isActive: Boolean,
    isMuted: Boolean,
    autoPlay: Boolean,
    showSeekBar: Boolean,
    chromeVisible: Boolean,
    embedFailed: Boolean,
    backdrop: Backdrop?,
    playbackController: PromoVideoPlaybackController?,
    onToggleMute: () -> Unit,
    onTapVideo: () -> Unit,
    onUserInteraction: () -> Unit,
    onStateUpdate: (
        playing: Boolean,
        buffering: Boolean,
        ended: Boolean,
        started: Boolean,
        posMs: Long,
        durMs: Long,
        bufMs: Long,
        surfaceReady: Boolean
    ) -> Unit,
    onEmbedFailed: () -> Unit,
    session: PromoVideoSession? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var isPlayerReady by remember(videoId) { mutableStateOf(false) }
    var isPlaying by remember(videoId) { mutableStateOf(false) }
    var isBuffering by remember(videoId) { mutableStateOf(false) }
    var isEnded by remember(videoId) { mutableStateOf(false) }
    var hasStartedVideo by remember(videoId) { mutableStateOf(false) }
    var pendingPlay by remember(videoId, autoPlay) { mutableStateOf(autoPlay) }
    var positionMs by remember(videoId) { mutableLongStateOf(session?.positionMs ?: 0L) }
    var durationMs by remember(videoId) { mutableLongStateOf(session?.durationMs ?: 0L) }
    var bufferedPositionMs by remember(videoId) { mutableLongStateOf(0L) }
    var seekGraceUntilUptimeMs by remember(videoId) { mutableLongStateOf(0L) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    val isUserScrubbing = playbackController?.isUserScrubbing == true
    val currentIsUserScrubbing by rememberUpdatedState(isUserScrubbing)
    val currentOnEmbedFailed by rememberUpdatedState(onEmbedFailed)
    val currentOnStateUpdate by rememberUpdatedState(onStateUpdate)

    fun publishState() {
        currentOnStateUpdate(
            isPlaying,
            isBuffering,
            isEnded,
            hasStartedVideo,
            positionMs,
            durationMs,
            bufferedPositionMs,
            isPlayerReady && hasStartedVideo && isActive
        )
    }

    fun evaluatePlayerJs(command: String) {
        webViewRef?.evaluateJavascript(
            "(function(){try{if(window.player){$command}}catch(e){}})();",
            null
        )
    }

    LaunchedEffect(isActive) {
        if (!isActive) {
            isPlaying = false
            isBuffering = false
            pendingPlay = false
            hasStartedVideo = false
            isPlayerReady = false
            publishState()
        }
    }

    // 7s readiness watchdog if WebView embed never initializes when Play is requested
    LaunchedEffect(isActive, isPlayerReady, pendingPlay, isBuffering, embedFailed) {
        if (isActive && !embedFailed && !isPlayerReady && (pendingPlay || isBuffering)) {
            delay(7_000L)
            if (!isPlayerReady && !embedFailed) {
                isBuffering = false
                isPlaying = false
                pendingPlay = false
                publishState()
                currentOnEmbedFailed()
            }
        }
    }

    // Sync mute changes live to the active WebView player
    LaunchedEffect(isMuted, isPlayerReady, isActive) {
        if (isActive && isPlayerReady) {
            if (isMuted) evaluatePlayerJs("player.mute();")
            else evaluatePlayerJs("player.unMute();")
        }
    }

    // Poll getCurrentTime(), getDuration(), and getVideoLoadedFraction() while active and not scrubbing
    LaunchedEffect(isActive, isPlayerReady, isPlaying, isUserScrubbing, embedFailed) {
        while (isActive && isPlayerReady && !embedFailed && (isPlaying || durationMs <= 0L)) {
            if (!currentIsUserScrubbing) {
                evaluatePlayerJs(
                    "if(typeof player.getCurrentTime==='function'&&window.AndroidYT&&AndroidYT.onProgress){" +
                        "AndroidYT.onProgress(player.getCurrentTime()||0," +
                        "(typeof player.getDuration==='function'?player.getDuration():0)||0," +
                        "(typeof player.getVideoLoadedFraction==='function'?player.getVideoLoadedFraction():0)||0);" +
                        "}"
                )
            }
            delay(250L)
        }
    }

    fun startOrResumeWebView() {
        onUserInteraction()
        if (isEnded) {
            seekGraceUntilUptimeMs = SystemClock.uptimeMillis() + 600L
            isEnded = false
            positionMs = 0L
            evaluatePlayerJs("player.seekTo(0, true);")
        }
        if (isPlayerReady) {
            if (isMuted) evaluatePlayerJs("player.mute();")
            else evaluatePlayerJs("player.unMute();")
            isBuffering = true
            evaluatePlayerJs("player.playVideo();")
        } else {
            isBuffering = true
            pendingPlay = true
        }
        publishState()
    }

    fun togglePlayPauseWebView() {
        onUserInteraction()
        if (isPlaying) {
            pendingPlay = false
            isPlaying = false
            evaluatePlayerJs("player.pauseVideo();")
            publishState()
        } else {
            startOrResumeWebView()
        }
    }

    fun seekToWebView(targetMs: Long) {
        onUserInteraction()
        val clamped = if (durationMs > 0L) targetMs.coerceIn(0L, durationMs) else targetMs.coerceAtLeast(0L)
        seekGraceUntilUptimeMs = SystemClock.uptimeMillis() + 600L
        positionMs = clamped
        if (isEnded && (durationMs <= 0L || clamped < durationMs)) {
            isEnded = false
        }
        evaluatePlayerJs("player.seekTo(${clamped / 1000.0}, true);")
        publishState()
    }

    fun replayWebView() {
        onUserInteraction()
        seekGraceUntilUptimeMs = SystemClock.uptimeMillis() + 600L
        isEnded = false
        positionMs = 0L
        evaluatePlayerJs("player.seekTo(0, true);")
        startOrResumeWebView()
    }

    DisposableEffect(playbackController, session, videoId, webViewRef) {
        val toggle: () -> Unit = { togglePlayPauseWebView() }
        val seek: (Long) -> Unit = { ms -> seekToWebView(ms) }
        val replay: () -> Unit = { replayWebView() }
        playbackController?.bindActions(
            onTogglePlayPause = toggle,
            onSeekTo = seek,
            onReplay = replay
        )
        session?.bindWebActions(
            onTogglePlayPause = toggle,
            onSeekTo = seek,
            onReplay = replay
        )
        publishState()
        onDispose {
            playbackController?.clearActions()
            session?.clearWebActions()
        }
    }

    Box(
        modifier = modifier
            .clip(clipShape)
            .background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        if (isActive && !embedFailed && videoId != null) {
            val html = remember(videoId) {
                buildCleanYouTubeEmbedHtml(
                    videoId = videoId,
                    autoplay = false,
                    startMuted = false
                )
            }
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        setBackgroundColor(android.graphics.Color.BLACK)
                        setLayerType(android.view.View.LAYER_TYPE_HARDWARE, null)
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            mediaPlaybackRequiresUserGesture = false
                            loadsImagesAutomatically = true
                            useWideViewPort = true
                            loadWithOverviewMode = true
                            cacheMode = WebSettings.LOAD_DEFAULT
                        }
                        webChromeClient = WebChromeClient()
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean = true
                        }
                        addJavascriptInterface(
                            PromoYouTubePlayerBridge(
                                onReadyCallback = {
                                    isPlayerReady = true
                                    if (isMuted) evaluatePlayerJs("player.mute();")
                                    else evaluatePlayerJs("player.unMute();")
                                    if (pendingPlay) {
                                        pendingPlay = false
                                        evaluatePlayerJs("player.playVideo();")
                                    }
                                    publishState()
                                },
                                onStateChangeCallback = { state ->
                                    when (state) {
                                        1 -> {
                                            hasStartedVideo = true
                                            isEnded = false
                                            isBuffering = false
                                            isPlaying = true
                                        }
                                        3 -> {
                                            isBuffering = true
                                        }
                                        2 -> {
                                            isBuffering = false
                                            isPlaying = false
                                        }
                                        0 -> {
                                            isBuffering = false
                                            isPlaying = false
                                            isEnded = true
                                            if (!currentIsUserScrubbing && durationMs > 0L) positionMs = durationMs
                                        }
                                    }
                                    publishState()
                                },
                                onErrorCallback = { _ ->
                                    isBuffering = false
                                    isPlaying = false
                                    pendingPlay = false
                                    publishState()
                                    currentOnEmbedFailed()
                                },
                                onProgressCallback = { currentSec, durationSec, loadedFraction ->
                                    if (!currentIsUserScrubbing) {
                                        if (durationSec.isFinite() && durationSec > 0.0) {
                                            durationMs = (durationSec * 1000.0).roundToLong()
                                        }
                                        if (
                                            currentSec.isFinite() &&
                                            currentSec >= 0.0 &&
                                            SystemClock.uptimeMillis() >= seekGraceUntilUptimeMs
                                        ) {
                                            positionMs = (currentSec * 1000.0).roundToLong()
                                        }
                                        if (loadedFraction.isFinite() && durationMs > 0L) {
                                            bufferedPositionMs = (durationMs * loadedFraction.coerceIn(0.0, 1.0)).roundToLong()
                                        }
                                        publishState()
                                    }
                                }
                            ),
                            "AndroidYT"
                        )
                        loadDataWithBaseURL(
                            PROMO_YOUTUBE_EMBED_BASE_URL,
                            html,
                            "text/html",
                            "utf-8",
                            null
                        )
                        webViewRef = this
                    }
                },
                modifier = Modifier.fillMaxSize()
            )

            DisposableEffect(videoId) {
                onDispose {
                    runCatching {
                        webViewRef?.evaluateJavascript(
                            "try{if(window.player&&player.pauseVideo)player.pauseVideo();}catch(e){}",
                            null
                        )
                        webViewRef?.onPause()
                        webViewRef?.loadUrl("about:blank")
                        webViewRef?.removeJavascriptInterface("AndroidYT")
                        webViewRef?.destroy()
                    }
                    webViewRef = null
                    isPlayerReady = false
                    isPlaying = false
                    isBuffering = false
                    hasStartedVideo = false
                    publishState()
                }
            }
        }

        // Cover unstarted, ended, or failed states cleanly with poster frame
        val showPoster = !hasStartedVideo || isEnded || embedFailed || !isActive
        if (showPoster) {
            PromoPosterLayer(
                posterUrl = posterUrl,
                posterBackdrop = posterBackdrop
            )
        }

        // Transparent tap barrier above WebView so YouTube iframe chrome never steals touches
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = null,
                    indication = null,
                    onClick = {
                        if (!showSeekBar && playbackController == null && hasStartedVideo && !isEnded && !embedFailed) {
                            togglePlayPauseWebView()
                        } else {
                            onTapVideo()
                        }
                    }
                )
        )

        if (embedFailed) {
            val buttonsStyle = LocalLiquidGlassConfig.current.buttonsAndPillsStyle
            val watchTrailerSurface = when (buttonsStyle) {
                GlassSurfaceStyle.SOLID -> Modifier
                    .shadow(
                        elevation = 12.dp,
                        shape = CircleShape,
                        clip = false,
                        ambientColor = Color.Black.copy(alpha = 0.35f),
                        spotColor = Color.Black.copy(alpha = 0.35f)
                    )
                    .clip(CircleShape)
                    .background(Color(0xFF1C1C1E).copy(alpha = 0.94f))
                    .border(0.75.dp, Color.White.copy(alpha = 0.22f), CircleShape)

                GlassSurfaceStyle.FROSTED -> Modifier.drawBackdrop(
                    backdrop = posterBackdrop,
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
                            radius = 14.dp,
                            offset = DpOffset(0.dp, 4.dp),
                            color = Color.Black.copy(alpha = 0.35f)
                        )
                    },
                    onDrawSurface = {
                        drawRect(Color.Black.copy(alpha = 0.48f))
                    }
                )

                GlassSurfaceStyle.LIQUID_GLASS -> Modifier.drawBackdrop(
                    backdrop = posterBackdrop,
                    shape = { CircleShape },
                    effects = {
                        vibrancy()
                        blur(10.dp.toPx())
                        lens(
                            refractionHeight = 10.dp.toPx(),
                            refractionAmount = 20.dp.toPx(),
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
                            radius = 14.dp,
                            offset = DpOffset(0.dp, 4.dp),
                            color = Color.Black.copy(alpha = 0.35f)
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
                    .then(watchTrailerSurface)
                    .clickable(
                        role = Role.Button,
                        onClickLabel = stringResource(R.string.detail_watch_trailer)
                    ) { openPromoVideoExternally(context, videoUrl) }
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.detail_watch_trailer),
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        } else if (!hasStartedVideo || isEnded) {
            // Single crisp Play/Replay button ONLY over poster when unstarted or ended;
            // NEVER render a second center Play/Pause glyph over active/paused WebView!
            Box(
                modifier = Modifier.align(Alignment.Center),
                contentAlignment = Alignment.Center
            ) {
                IosLiquidGlassCircleButton(
                    icon = if (isEnded) Icons.Rounded.Replay else Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(
                        if (isEnded) R.string.detail_replay_trailer_cd else R.string.detail_play_trailer_cd
                    ),
                    onClick = { if (isEnded) replayWebView() else startOrResumeWebView() },
                    backdrop = posterBackdrop,
                    isActive = true,
                    size = 58.dp,
                    iconSize = 30.dp,
                    iconTint = Color.White,
                    surfaceColor = Color.Black.copy(alpha = 0.40f)
                )
                if (isBuffering) {
                    CircularProgressIndicator(
                        color = Color.White.copy(alpha = 0.88f),
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(58.dp)
                    )
                }
            }
        } else if (!showSeekBar && playbackController == null) {
            // Compact inline mode: expose Mute toggle without adding a center Pause icon
            val compactAlpha by animateFloatAsState(
                targetValue = if (chromeVisible || !isPlaying) 1f else 0f,
                animationSpec = tween(180),
                label = "webInlineMuteAlpha"
            )
            if (compactAlpha > 0.01f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                        .graphicsLayer { alpha = compactAlpha }
                ) {
                    IosLiquidGlassCircleButton(
                        icon = if (isMuted) {
                            Icons.AutoMirrored.Rounded.VolumeOff
                        } else {
                            Icons.AutoMirrored.Rounded.VolumeUp
                        },
                        contentDescription = stringResource(
                            if (isMuted) R.string.detail_unmute_trailer_cd else R.string.detail_mute_trailer_cd
                        ),
                        onClick = onToggleMute,
                        backdrop = backdrop,
                        isActive = chromeVisible || !isPlaying,
                        size = 34.dp,
                        iconSize = 16.dp,
                        iconTint = Color.White,
                        surfaceColor = Color.Black.copy(alpha = 0.44f)
                    )
                }
            }
        }
    }
}

@Composable
private fun PromoPosterImage(
    posterUrl: String?
) {
    val context = LocalContext.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF141416)),
        contentAlignment = Alignment.Center
    ) {
        if (!posterUrl.isNullOrBlank()) {
            val request = remember(context, posterUrl) {
                ImageRequest.Builder(context)
                    .data(posterUrl)
                    .precision(Precision.INEXACT)
                    .scale(Scale.FILL)
                    .crossfade(120)
                    .build()
            }
            val painter = rememberAsyncImagePainter(
                model = request,
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.Low
            )
            if (painter.state !is AsyncImagePainter.State.Success) {
                IosShimmerBox(modifier = Modifier.fillMaxSize())
            }
            Image(
                painter = painter,
                contentDescription = stringResource(R.string.detail_trailer_thumbnail_cd),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
private fun PromoPosterLayer(
    posterUrl: String?,
    posterBackdrop: LayerBackdrop
) {
    val needsBackdrop = LocalLiquidGlassConfig.current.needsButtonsLiveBackdrop
    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(if (needsBackdrop) Modifier.layerBackdrop(posterBackdrop) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        PromoPosterImage(posterUrl = posterUrl)
    }
}

/**
 * Ultra-slim iOS 27 Liquid Glass external video SeekBar pill:
 * `[ Play/Pause | 0:12 | ===(===)=== | 1:08 | Mute ]`
 *
 * Uses tabular numerals (`fontFeatureSettings = "tnum"`), buffered progress, `4.dp` track,
 * and a morphing capsule thumb (solid white pill at rest -> translucent refracting Liquid Glass
 * droplet while scrubbing with haptic feedback) compatible with both Portrait (`38.dp` below video)
 * and `Rotate 90°` Landscape (`36.dp` bottom edge inside rotated coordinate container).
 */
@Composable
fun IosLiquidGlassVideoSeekBar(
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    bufferedPositionMs: Long,
    isMuted: Boolean,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleMute: () -> Unit,
    modifier: Modifier = Modifier,
    backdrop: Backdrop? = null,
    height: Dp = SEEKBAR_DEFAULT_HEIGHT,
    onScrubbingChanged: ((Boolean) -> Unit)? = null,
    onUserInteraction: (() -> Unit)? = null
) {
    val buttonsStyle = LocalLiquidGlassConfig.current.buttonsAndPillsStyle
    val buttonsStyleState = rememberUpdatedState(buttonsStyle)
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val currentIsRtl by rememberUpdatedState(isRtl)
    val morphSpring = remember { spring<Float>(dampingRatio = 0.62f, stiffness = 420f) }
    val barShape = remember(height) { RoundedCornerShape(height / 2) }

    var isDragging by remember { mutableStateOf(false) }
    var isPressed by remember { mutableStateOf(false) }
    var scrubNorm by remember { mutableFloatStateOf(0f) }
    var velocityX by remember { mutableFloatStateOf(0f) }
    var lastDragUptimeMs by remember { mutableLongStateOf(0L) }
    var trackWidthPx by remember { mutableFloatStateOf(0f) }
    var lastHapticEdgeNorm by remember { mutableFloatStateOf(0f) }

    val safeDurationMs = durationMs.coerceAtLeast(0L)
    val canSeek = safeDurationMs > 0L
    val liveNorm = if (canSeek) {
        (positionMs.coerceIn(0L, safeDurationMs).toFloat() / safeDurationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val bufferedNorm = if (canSeek) {
        (bufferedPositionMs.coerceIn(0L, safeDurationMs).toFloat() / safeDurationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val displayNorm = if (isDragging) scrubNorm else liveNorm
    val displayPosMs = if (isDragging && canSeek) {
        (scrubNorm * safeDurationMs).roundToLong().coerceIn(0L, safeDurationMs)
    } else {
        positionMs.coerceAtLeast(0L)
    }

    val currentCanSeek by rememberUpdatedState(canSeek)
    val currentSafeDuration by rememberUpdatedState(safeDurationMs)
    val currentLiveNorm by rememberUpdatedState(liveNorm)
    val currentOnSeekTo by rememberUpdatedState(onSeekTo)
    val currentOnScrubbingChanged by rememberUpdatedState(onScrubbingChanged)
    val currentOnUserInteraction by rememberUpdatedState(onUserInteraction)

    LaunchedEffect(isDragging) {
        if (!isDragging) {
            velocityX = 0f
            return@LaunchedEffect
        }
        while (isDragging) {
            delay(16L)
            if (SystemClock.uptimeMillis() - lastDragUptimeMs > 24L && abs(velocityX) > 10f) {
                velocityX *= 0.72f
                if (abs(velocityX) <= 10f) velocityX = 0f
            }
        }
    }

    val morphProgress by animateFloatAsState(
        targetValue = if ((isPressed || isDragging) && canSeek) 1f else 0f,
        animationSpec = morphSpring,
        label = "videoSeekMorph"
    )
    val animatedVelNorm by animateFloatAsState(
        targetValue = (velocityX / 1400f).coerceIn(-1f, 1f),
        animationSpec = morphSpring,
        label = "videoSeekVel"
    )
    val trackHeightDp by animateDpAsState(
        targetValue = if (isPressed || isDragging) 6.dp else 4.dp,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 460f),
        label = "videoSeekTrackH"
    )

    val thumbWidthPx = with(density) { SEEKBAR_THUMB_WIDTH.toPx() }
    val thumbHalfPx = thumbWidthPx / 2f
    val usableWidthPx = (trackWidthPx - thumbWidthPx).coerceAtLeast(1f)

    fun normForPointerX(xPx: Float): Float {
        if (trackWidthPx <= thumbWidthPx) return 0f
        val raw = ((xPx - thumbHalfPx) / usableWidthPx).coerceIn(0f, 1f)
        return if (currentIsRtl) 1f - raw else raw
    }

    fun checkEdgeHaptic(nextNorm: Float) {
        val hitStart = lastHapticEdgeNorm > 0.004f && nextNorm <= 0.004f
        val hitEnd = lastHapticEdgeNorm < 0.996f && nextNorm >= 0.996f
        if (hitStart || hitEnd) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
        lastHapticEdgeNorm = nextNorm
    }

    val pillModifier = when {
        backdrop != null && buttonsStyle == GlassSurfaceStyle.LIQUID_GLASS -> {
            Modifier
                .fillMaxWidth()
                .height(height)
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { barShape },
                    effects = {
                        vibrancy()
                        blur(14.dp.toPx())
                        lens(
                            refractionHeight = 9.dp.toPx(),
                            refractionAmount = 18.dp.toPx(),
                            depthEffect = true,
                            chromaticAberration = true
                        )
                    },
                    highlight = {
                        Highlight(
                            width = 0.85.dp,
                            alpha = 0.78f,
                            style = HighlightStyle.Default
                        )
                    },
                    shadow = {
                        Shadow(
                            radius = 16.dp,
                            offset = DpOffset(0.dp, 6.dp),
                            color = Color.Black.copy(alpha = 0.36f)
                        )
                    },
                    onDrawSurface = {
                        drawRect(Color.Black.copy(alpha = 0.34f))
                    }
                )
        }

        backdrop != null && buttonsStyle == GlassSurfaceStyle.FROSTED -> {
            Modifier
                .fillMaxWidth()
                .height(height)
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { barShape },
                    effects = {
                        vibrancy()
                        blur(14.dp.toPx())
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
                            offset = DpOffset(0.dp, 6.dp),
                            color = Color.Black.copy(alpha = 0.36f)
                        )
                    },
                    onDrawSurface = {
                        drawRect(Color.Black.copy(alpha = 0.42f))
                    }
                )
        }

        else -> {
            val solidAlpha = if (buttonsStyle == GlassSurfaceStyle.SOLID) 0.94f else 0.78f
            Modifier
                .fillMaxWidth()
                .height(height)
                .shadow(
                    elevation = 12.dp,
                    shape = barShape,
                    clip = false,
                    ambientColor = Color.Black.copy(alpha = 0.36f),
                    spotColor = Color.Black.copy(alpha = 0.36f)
                )
                .clip(barShape)
                .background(Color(0xFF16161A).copy(alpha = solidAlpha))
                .border(0.75.dp, Color.White.copy(alpha = 0.24f), barShape)
        }
    }

    Row(
        modifier = modifier
            .then(pillModifier)
            .clickable(interactionSource = null, indication = null) { /* Consume taps inside pill */ }
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        // Play / Pause control
        val playPauseLabel = stringResource(if (isPlaying) R.string.detail_pause else R.string.detail_play)
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .clickable(
                    role = Role.Button,
                    onClickLabel = playPauseLabel
                ) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    currentOnUserInteraction?.invoke()
                    onTogglePlayPause()
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = playPauseLabel,
                tint = Color.White,
                modifier = Modifier.size(18.dp)
            )
        }

        // Current timestamp (tabular numerals)
        Text(
            text = formatVideoTimestamp(displayPosMs),
            color = Color.White.copy(alpha = 0.92f),
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            softWrap = false,
            maxLines = 1,
            style = TextStyle(fontFamily = IosFontFamily, fontFeatureSettings = "tnum")
        )

        // Scrubbable track + morphing Liquid Glass capsule thumb
        Box(
            modifier = Modifier
                .weight(1f)
                .height(34.dp)
                .graphicsLayer { clip = false }
                .onSizeChanged { size ->
                    if (size.width > 0) trackWidthPx = size.width.toFloat()
                }
                .pointerInput(canSeek, isRtl) {
                    if (!canSeek) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragStart = { startOffset ->
                            isDragging = true
                            isPressed = true
                            velocityX = 0f
                            lastDragUptimeMs = SystemClock.uptimeMillis()
                            currentOnScrubbingChanged?.invoke(true)
                            currentOnUserInteraction?.invoke()
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            val initial = normForPointerX(startOffset.x)
                            lastHapticEdgeNorm = currentLiveNorm
                            scrubNorm = initial
                            checkEdgeHaptic(initial)
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            val now = SystemClock.uptimeMillis()
                            val dtMs = (now - lastDragUptimeMs).coerceAtLeast(1L)
                            val instantVx = dragAmount / (dtMs / 1000f)
                            velocityX = velocityX * 0.35f + instantVx * 0.65f
                            lastDragUptimeMs = now

                            val effectiveDeltaX = if (currentIsRtl) -dragAmount else dragAmount
                            val next = (scrubNorm + effectiveDeltaX / usableWidthPx).coerceIn(0f, 1f)
                            scrubNorm = next
                            checkEdgeHaptic(next)
                            currentOnUserInteraction?.invoke()
                        },
                        onDragEnd = {
                            val targetMs = (scrubNorm * currentSafeDuration).roundToLong()
                                .coerceIn(0L, currentSafeDuration)
                            // Commit position before releasing scrub lock so thumb never jumps back
                            currentOnSeekTo(targetMs)
                            isDragging = false
                            isPressed = false
                            velocityX = 0f
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            currentOnScrubbingChanged?.invoke(false)
                        },
                        onDragCancel = {
                            isDragging = false
                            isPressed = false
                            velocityX = 0f
                            currentOnScrubbingChanged?.invoke(false)
                        }
                    )
                }
                .pointerInput(canSeek, isRtl) {
                    if (!canSeek) return@pointerInput
                    detectTapGestures(
                        onPress = {
                            isPressed = true
                            tryAwaitRelease()
                            isPressed = false
                        },
                        onTap = { offset ->
                            if (!currentCanSeek) return@detectTapGestures
                            val nextNorm = normForPointerX(offset.x)
                            val targetMs = (nextNorm * currentSafeDuration).roundToLong()
                                .coerceIn(0L, currentSafeDuration)
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            currentOnUserInteraction?.invoke()
                            currentOnScrubbingChanged?.invoke(true)
                            currentOnSeekTo(targetMs)
                            currentOnScrubbingChanged?.invoke(false)
                        }
                    )
                },
            contentAlignment = Alignment.CenterStart
        ) {
            // Track background + buffered + played fill
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(trackHeightDp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.22f))
            ) {
                if (trackWidthPx > 0f && bufferedNorm > 0f) {
                    val bufferedWidthDp = with(density) {
                        (thumbHalfPx + usableWidthPx * bufferedNorm)
                            .coerceIn(0f, trackWidthPx)
                            .toDp()
                    }
                    Box(
                        modifier = Modifier
                            .width(bufferedWidthDp)
                            .fillMaxHeight()
                            .background(Color.White.copy(alpha = 0.34f), CircleShape)
                    )
                }

                if (trackWidthPx > 0f && displayNorm > 0f) {
                    val activeWidthDp = with(density) {
                        (thumbHalfPx + usableWidthPx * displayNorm)
                            .coerceIn(0f, trackWidthPx)
                            .toDp()
                    }
                    Box(
                        modifier = Modifier
                            .width(activeWidthDp)
                            .fillMaxHeight()
                            .background(Color.White.copy(alpha = 0.94f), CircleShape)
                    )
                }
            }

            // Morphing pill thumb: solid white pill at rest -> refracting Liquid Glass droplet while scrubbing
            if (trackWidthPx > 0f) {
                val thumbLeftDp = with(density) { (usableWidthPx * displayNorm).toDp() }
                val thumbModifier = Modifier
                    .offset(x = thumbLeftDp)
                    .width(SEEKBAR_THUMB_WIDTH)
                    .height(SEEKBAR_THUMB_HEIGHT)
                    .graphicsLayer {
                        val stretch = abs(animatedVelNorm) * 0.16f * morphProgress
                        scaleX = 1f + 0.28f * morphProgress + stretch
                        scaleY = 1f + 0.28f * morphProgress - stretch * 0.45f
                        rotationZ = animatedVelNorm * 2.4f * morphProgress
                    }

                if (morphProgress > 0.02f && backdrop != null && buttonsStyle != GlassSurfaceStyle.SOLID) {
                    Box(
                        modifier = thumbModifier.drawBackdrop(
                            backdrop = backdrop,
                            shape = { CircleShape },
                            effects = {
                                vibrancy()
                                if (buttonsStyleState.value == GlassSurfaceStyle.FROSTED) {
                                    blur(8.dp.toPx())
                                } else {
                                    lens(
                                        refractionHeight = 10.dp.toPx() * morphProgress,
                                        refractionAmount = 18.dp.toPx() * morphProgress,
                                        depthEffect = true,
                                        chromaticAberration = true
                                    )
                                }
                            },
                            highlight = {
                                Highlight(
                                    width = 0.85.dp,
                                    alpha = 0.94f,
                                    style = HighlightStyle.Default
                                )
                            },
                            shadow = {
                                Shadow(
                                    radius = (3f + 5f * morphProgress).dp,
                                    offset = DpOffset(0.dp, 2.dp),
                                    color = Color.Black.copy(alpha = 0.24f)
                                )
                            },
                            onDrawSurface = {
                                val fadeFactor = if (buttonsStyleState.value == GlassSurfaceStyle.FROSTED) 0.55f else 0.80f
                                drawRect(Color.White.copy(alpha = 1f - fadeFactor * morphProgress))
                            }
                        )
                    )
                } else {
                    val restAlpha = if (buttonsStyle == GlassSurfaceStyle.SOLID) 1f else 1f - 0.66f * morphProgress
                    Box(
                        modifier = thumbModifier
                            .shadow(
                                elevation = (3f + 4f * morphProgress).dp,
                                shape = CircleShape,
                                clip = false,
                                ambientColor = Color.Black.copy(alpha = 0.24f),
                                spotColor = Color.Black.copy(alpha = 0.24f)
                            )
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = restAlpha))
                            .then(
                                if (morphProgress > 0.02f && buttonsStyle != GlassSurfaceStyle.SOLID) {
                                    Modifier.border(
                                        0.85.dp,
                                        Color.White.copy(alpha = 0.92f),
                                        CircleShape
                                    )
                                } else {
                                    Modifier
                                }
                            )
                    )
                }
            }
        }

        // Total duration timestamp (tabular numerals)
        Text(
            text = formatVideoTimestamp(safeDurationMs),
            color = Color.White.copy(alpha = 0.72f),
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            softWrap = false,
            maxLines = 1,
            style = TextStyle(fontFamily = IosFontFamily, fontFeatureSettings = "tnum")
        )

        // Mute / Unmute control
        val muteLabel = stringResource(if (isMuted) R.string.detail_unmute else R.string.detail_mute)
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .clickable(
                    role = Role.Button,
                    onClickLabel = muteLabel
                ) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    currentOnUserInteraction?.invoke()
                    onToggleMute()
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isMuted) {
                    Icons.AutoMirrored.Rounded.VolumeOff
                } else {
                    Icons.AutoMirrored.Rounded.VolumeUp
                },
                contentDescription = muteLabel,
                tint = Color.White,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

private fun buildCleanYouTubeEmbedHtml(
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
private class PromoYouTubePlayerBridge(
    private val onReadyCallback: () -> Unit,
    private val onStateChangeCallback: (Int) -> Unit,
    private val onErrorCallback: (Int) -> Unit,
    private val onProgressCallback: (Double, Double, Double) -> Unit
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

    @JavascriptInterface
    fun onProgress(currentTimeSec: Double, durationSec: Double, loadedFraction: Double) {
        mainHandler.post { onProgressCallback(currentTimeSec, durationSec, loadedFraction) }
    }
}

private fun openPromoVideoExternally(context: Context, rawUrl: String) {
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
        LiquidGlassNotificationManager.show(
            message = locCtx.getString(R.string.detail_trailer_unavailable),
            type = LiquidGlassNotificationType.Error
        )
    }
}
