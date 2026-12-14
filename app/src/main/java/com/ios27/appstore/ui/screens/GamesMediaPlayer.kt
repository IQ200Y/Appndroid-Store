package com.ios27.appstore.ui.screens

import android.content.Context
import android.graphics.Color as AndroidColor
import android.view.Gravity
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import kotlin.math.abs
import kotlin.math.roundToInt

internal enum class GamesVideoResizeMode { FIT, ZOOM }

/**
 * Scroll-safe, aspect-accurate [FrameLayout] mirroring Media3's `AspectRatioFrameLayout`
 * (`FIT` and `ZOOM`) without requiring `media3-ui`. Because the child [TextureView] is
 * measured and centered at the video's exact native aspect ratio, the video buffer renders
 * with an identity transform (zero distortion) while the parent clips cleanly.
 */
private class AspectRatioVideoFrame(context: Context) : FrameLayout(context) {
    private var videoAspectRatio: Float = 0f
    private var resizeMode: GamesVideoResizeMode = GamesVideoResizeMode.ZOOM

    init {
        setBackgroundColor(AndroidColor.TRANSPARENT)
        clipChildren = true
        clipToPadding = true
    }

    fun setAspectRatio(ratio: Float) {
        if (ratio > 0f && abs(videoAspectRatio - ratio) > 0.001f) {
            videoAspectRatio = ratio
            requestLayout()
        }
    }

    fun setResizeMode(mode: GamesVideoResizeMode) {
        if (resizeMode != mode) {
            resizeMode = mode
            requestLayout()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val parentW = MeasureSpec.getSize(widthMeasureSpec)
        val parentH = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(parentW, parentH)
        if (childCount == 0) return

        var childW = parentW
        var childH = parentH
        if (videoAspectRatio > 0f && parentW > 0 && parentH > 0) {
            val viewRatio = parentW.toFloat() / parentH.toFloat()
            val deformation = (videoAspectRatio / viewRatio) - 1f
            if (abs(deformation) > 0.01f) {
                when (resizeMode) {
                    GamesVideoResizeMode.FIT -> {
                        if (deformation > 0f) {
                            childH = (parentW / videoAspectRatio).roundToInt().coerceAtLeast(1)
                        } else {
                            childW = (parentH * videoAspectRatio).roundToInt().coerceAtLeast(1)
                        }
                    }
                    GamesVideoResizeMode.ZOOM -> {
                        if (deformation > 0f) {
                            childW = (parentH * videoAspectRatio).roundToInt().coerceAtLeast(1)
                        } else {
                            childH = (parentW / videoAspectRatio).roundToInt().coerceAtLeast(1)
                        }
                    }
                }
            }
        }

        val childWSpec = MeasureSpec.makeMeasureSpec(childW, MeasureSpec.EXACTLY)
        val childHSpec = MeasureSpec.makeMeasureSpec(childH, MeasureSpec.EXACTLY)
        for (i in 0 until childCount) {
            getChildAt(i).measure(childWSpec, childHSpec)
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val parentW = right - left
        val parentH = bottom - top
        for (i in 0 until childCount) {
            val child: View = getChildAt(i)
            val cw = child.measuredWidth
            val ch = child.measuredHeight
            val cl = (parentW - cw) / 2
            val ct = (parentH - ch) / 2
            child.layout(cl, ct, cl + cw, ct + ch)
        }
    }
}

/**
 * Media3/ExoPlayer video overlay backed by [AspectRatioVideoFrame] + [TextureView]
 * (scroll-safe inside `LazyColumn` and supports `RoundedCornerShape` & `BlendMode.DstIn`
 * alpha feathering).
 */
@OptIn(UnstableApi::class)
@Composable
internal fun GamesAutoPlayVideoOverlay(
    videoUrl: String,
    isActive: Boolean,
    modifier: Modifier = Modifier,
    muted: Boolean = true,
    playing: Boolean = true,
    resizeMode: GamesVideoResizeMode = GamesVideoResizeMode.ZOOM,
    onFirstFrameRendered: (() -> Unit)? = null,
    onVideoAspectRatioKnown: ((Float) -> Unit)? = null
) {
    if (videoUrl.isBlank()) return
    val context = LocalContext.current
    val appCtx = remember(context) { context.applicationContext }
    val lifecycleOwner = LocalLifecycleOwner.current
    var isLifecycleResumed by remember { mutableStateOf(true) }
    var hasFirstFrame by remember(videoUrl) { mutableStateOf(false) }
    val aspectFrameRef = remember(videoUrl) { arrayOfNulls<AspectRatioVideoFrame>(1) }
    val textureViewRef = remember(videoUrl) { arrayOfNulls<TextureView>(1) }
    val latestAspectRatioRef = remember(videoUrl) { floatArrayOf(0f) }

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

    val player = remember(videoUrl) {
        val bandwidthMeter = DefaultBandwidthMeter.Builder(appCtx)
            .setInitialBitrateEstimate(12_000_000L)
            .build()
        val trackSelector = DefaultTrackSelector(appCtx).apply {
            setParameters(
                buildUponParameters()
                    .setMinVideoBitrate(1_500_000)
                    .setMinVideoSize(720, 480)
                    .setExceedVideoConstraintsIfNecessary(true)
                    .setExceedRendererCapabilitiesIfNecessary(true)
            )
        }
        ExoPlayer.Builder(appCtx)
            .setBandwidthMeter(bandwidthMeter)
            .setTrackSelector(trackSelector)
            .build()
            .apply {
                repeatMode = Player.REPEAT_MODE_ONE
                volume = if (muted) 0f else 1f
                setMediaItem(MediaItem.fromUri(videoUrl))
                prepare()
            }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                hasFirstFrame = true
                onFirstFrameRendered?.invoke()
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    val ratio = (videoSize.width.toFloat() * videoSize.pixelWidthHeightRatio) /
                        videoSize.height.toFloat()
                    if (ratio > 0f) {
                        latestAspectRatioRef[0] = ratio
                        aspectFrameRef[0]?.setAspectRatio(ratio)
                        onVideoAspectRatioKnown?.invoke(ratio)
                    }
                }
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.clearVideoTextureView(textureViewRef[0])
            player.release()
        }
    }

    LaunchedEffect(player, isActive, isLifecycleResumed, playing) {
        val shouldPlay = isActive && isLifecycleResumed && playing
        player.playWhenReady = shouldPlay
        if (shouldPlay) player.play() else player.pause()
    }

    LaunchedEffect(player, muted) {
        player.volume = if (muted) 0f else 1f
    }

    val revealAlpha by animateFloatAsState(
        targetValue = if (hasFirstFrame && isActive) 1f else 0f,
        animationSpec = tween(durationMillis = 180),
        label = "gamesVideoRevealAlpha"
    )

    AndroidView(
        factory = { ctx ->
            val aspectFrame = AspectRatioVideoFrame(ctx).apply {
                setResizeMode(resizeMode)
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
            val tv = TextureView(ctx).apply {
                isOpaque = false
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    Gravity.CENTER
                )
            }
            aspectFrame.addView(tv)
            aspectFrameRef[0] = aspectFrame
            textureViewRef[0] = tv
            val knownRatio = latestAspectRatioRef[0]
            if (knownRatio > 0f) {
                aspectFrame.setAspectRatio(knownRatio)
            } else {
                val vs = player.videoSize
                if (vs.width > 0 && vs.height > 0) {
                    val ratio = (vs.width.toFloat() * vs.pixelWidthHeightRatio) / vs.height.toFloat()
                    if (ratio > 0f) {
                        latestAspectRatioRef[0] = ratio
                        aspectFrame.setAspectRatio(ratio)
                    }
                }
            }
            player.setVideoTextureView(tv)
            aspectFrame
        },
        update = { frame ->
            frame.setResizeMode(resizeMode)
            val knownRatio = latestAspectRatioRef[0]
            if (knownRatio > 0f) {
                frame.setAspectRatio(knownRatio)
            } else {
                val vs = player.videoSize
                if (vs.width > 0 && vs.height > 0) {
                    val ratio = (vs.width.toFloat() * vs.pixelWidthHeightRatio) / vs.height.toFloat()
                    if (ratio > 0f) {
                        latestAspectRatioRef[0] = ratio
                        frame.setAspectRatio(ratio)
                    }
                }
            }
        },
        modifier = modifier.alpha(revealAlpha)
    )
}

/**
 * Dynamic real-aspect inline editorial video player using [GamesVideoResizeMode.FIT] inside a
 * container whose aspect ratio matches the video's true ratio (`onVideoSizeChanged`),
 * guaranteeing 100% visibility with ZERO left/right cropping and ZERO black bars.
 */
@OptIn(UnstableApi::class)
@Composable
internal fun GamesInlineVideoPlayer(
    videoUrl: String,
    initialAspectRatio: Float,
    posterContent: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier
) {
    var isPlaying by remember(videoUrl) { mutableStateOf(true) }
    var isMuted by remember(videoUrl) { mutableStateOf(true) }
    var firstFrameRendered by remember(videoUrl) { mutableStateOf(false) }
    var videoRatio by remember(videoUrl) {
        mutableFloatStateOf(
            initialAspectRatio.takeIf { it in 0.5f..2.4f } ?: (16f / 9f)
        )
    }
    val posterAlpha by animateFloatAsState(
        targetValue = if (firstFrameRendered) 0f else 1f,
        animationSpec = tween(durationMillis = 180),
        label = "inlinePosterFadeOut"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(videoRatio)
    ) {
        if (posterAlpha > 0f) {
            posterContent(Modifier.fillMaxSize().alpha(posterAlpha))
        }
        GamesAutoPlayVideoOverlay(
            videoUrl = videoUrl,
            isActive = true,
            muted = isMuted,
            playing = isPlaying,
            resizeMode = GamesVideoResizeMode.FIT,
            onFirstFrameRendered = { firstFrameRendered = true },
            onVideoAspectRatioKnown = { ratio -> videoRatio = ratio.coerceIn(0.55f, 2.3f) },
            modifier = Modifier.fillMaxSize()
        )
        Row(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.52f))
                    .clickable { isPlaying = !isPlaying },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.52f))
                    .clickable { isMuted = !isMuted },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isMuted) {
                        Icons.AutoMirrored.Rounded.VolumeOff
                    } else {
                        Icons.AutoMirrored.Rounded.VolumeUp
                    },
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
