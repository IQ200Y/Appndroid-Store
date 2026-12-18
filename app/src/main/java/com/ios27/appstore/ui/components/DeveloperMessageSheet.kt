package com.ios27.appstore.ui.components

import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.os.Build
import android.view.Surface
import android.view.TextureView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ios27.appstore.R
import com.ios27.appstore.ui.theme.LocalAppColors
import java.util.concurrent.atomic.AtomicBoolean

private val DEV_MSG_ACCENT_BLUE = Color(0xFF0A84FF)

@Composable
internal fun DeveloperMessageSheet(
    onDismiss: () -> Unit
) {
    val isDark = LocalAppColors.current.isDark
    val screenBackground = if (isDark) Color(0xFF000000) else Color(0xFFF2F2F7)
    val cardSurface = if (isDark) Color(0xFF1C1C1E) else Color.White
    val hairlineColor = if (isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.08f)
    val closeBtnBg = if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.07f)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            dialogWindow?.setDimAmount(0f)
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(screenBackground)
                .statusBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Full-screen iOS Top Header Bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.dev_message_title),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 17.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 44.dp)
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(closeBtnBg)
                        .clickable(role = Role.Button, onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.common_close),
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }

            // Responsive Full-Screen Scrollable Body + Looping Iraqi Flag Footer
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                val viewportWidth = maxWidth
                val viewportHeight = maxHeight
                val isPhone = viewportWidth < 600.dp
                val isTabletPortrait = viewportWidth >= 600.dp && viewportHeight > viewportWidth

                val flagWidth = when {
                    isPhone -> viewportWidth
                    isTabletPortrait -> minOf(viewportWidth, 720.dp)
                    else -> minOf(viewportWidth, 600.dp)
                }
                val flagHeight = when {
                    isPhone -> (viewportWidth / 1.55f).coerceIn(240.dp, 310.dp)
                    isTabletPortrait -> (flagWidth / 1.72f).coerceIn(320.dp, 420.dp)
                    else -> (flagWidth / 1.78f).coerceIn(280.dp, 340.dp)
                }
                val applySideFade = viewportWidth >= 600.dp && viewportWidth > flagWidth

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = viewportHeight),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        // Message content block (centered max 600.dp on Tablet)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 600.dp)
                                .padding(horizontal = 20.dp)
                                .padding(top = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            // Intro Paragraph
                            Text(
                                text = stringResource(R.string.dev_message_intro),
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 15.5.sp,
                                lineHeight = 24.sp,
                                fontWeight = FontWeight.Normal
                            )

                            // Support Intro Line
                            Text(
                                text = stringResource(R.string.dev_message_support_header),
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 15.sp,
                                lineHeight = 22.sp,
                                fontWeight = FontWeight.Medium
                            )

                            // Plain Unboxed Numbered Support Points Card
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(cardSurface)
                            ) {
                                val points = listOf(
                                    stringResource(R.string.dev_message_point_1),
                                    stringResource(R.string.dev_message_point_2),
                                    stringResource(R.string.dev_message_point_3)
                                )
                                points.forEachIndexed { idx, text ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 14.dp),
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Text(
                                            text = "${idx + 1}.",
                                            color = DEV_MSG_ACCENT_BLUE,
                                            fontSize = 15.sp,
                                            lineHeight = 22.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Text(
                                            text = text,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            fontSize = 15.sp,
                                            lineHeight = 22.sp,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    if (idx < points.lastIndex) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(start = 42.dp)
                                                .height(0.5.dp)
                                                .background(hairlineColor)
                                        )
                                    }
                                }
                            }

                            // Closing Paragraph
                            Text(
                                text = stringResource(R.string.dev_message_closing),
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 15.5.sp,
                                lineHeight = 23.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }

                        Spacer(Modifier.height(16.dp))
                        Spacer(Modifier.weight(1f))

                        IraqiFlagVideoFooter(
                            screenBackground = screenBackground,
                            isPhone = isPhone,
                            flagWidth = flagWidth,
                            flagHeight = flagHeight,
                            applySideFade = applySideFade
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun IraqiFlagVideoFooter(
    screenBackground: Color,
    isPhone: Boolean,
    flagWidth: Dp,
    flagHeight: Dp,
    applySideFade: Boolean
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var isVideoVisible by remember { mutableStateOf(false) }
    val videoAlpha by animateFloatAsState(
        targetValue = if (isVideoVisible) 1f else 0f,
        animationSpec = tween(durationMillis = 240),
        label = "iraqFlagVideoAlpha"
    )

    val playerHolder = remember { IraqiFlagPlayerHolder() }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> playerHolder.pause()
                Lifecycle.Event.ON_RESUME -> playerHolder.resume()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            playerHolder.release()
        }
    }

    val containerModifier = if (isPhone) {
        Modifier
            .fillMaxWidth()
            .height(flagHeight)
    } else {
        Modifier
            .width(flagWidth)
            .height(flagHeight)
    }

    // Force LTR layout direction around the video so Arabic RTL never mirrors "الله أكبر".
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(
            modifier = containerModifier
                .clipToBounds()
                .background(screenBackground)
        ) {
            AndroidView(
                factory = { ctx ->
                    TextureView(ctx).apply {
                        isOpaque = false
                        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                            override fun onSurfaceTextureAvailable(
                                surfaceTexture: SurfaceTexture,
                                width: Int,
                                height: Int
                            ) {
                                playerHolder.attachAndPrepare(
                                    context = context.applicationContext,
                                    textureView = this@apply,
                                    surfaceTexture = surfaceTexture,
                                    viewW = width,
                                    viewH = height,
                                    isResumed = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED),
                                    onFirstFrame = { isVideoVisible = true }
                                )
                            }

                            override fun onSurfaceTextureSizeChanged(
                                surfaceTexture: SurfaceTexture,
                                width: Int,
                                height: Int
                            ) {
                                playerHolder.updateTransform(this@apply, width, height)
                            }

                            override fun onSurfaceTextureDestroyed(surfaceTexture: SurfaceTexture): Boolean {
                                playerHolder.release()
                                return true
                            }

                            override fun onSurfaceTextureUpdated(surfaceTexture: SurfaceTexture) = Unit
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(videoAlpha)
            )

            // 1. Soft diffused top blur mist band (API 31+ safe)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .fillMaxHeight(0.34f)
                        .blur(24.dp, edgeTreatment = BlurredEdgeTreatment.Unbounded)
                        .background(
                            Brush.verticalGradient(
                                0.00f to screenBackground.copy(alpha = 0.80f),
                                0.55f to screenBackground.copy(alpha = 0.32f),
                                1.00f to Color.Transparent
                            )
                        )
                )
            }

            // 2. Multi-stop vertical top gradient melting seamlessly into exact Dark/Light screenBackground
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.00f to screenBackground.copy(alpha = 1.00f),
                            0.14f to screenBackground.copy(alpha = 0.94f),
                            0.28f to screenBackground.copy(alpha = 0.68f),
                            0.42f to screenBackground.copy(alpha = 0.26f),
                            0.56f to screenBackground.copy(alpha = 0.05f),
                            0.66f to Color.Transparent
                        )
                    )
            )

            // 3. Symmetric Left & Right soft edge feathers on Tablet only
            if (applySideFade) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(
                                0.00f to screenBackground.copy(alpha = 1.00f),
                                0.07f to screenBackground.copy(alpha = 0.75f),
                                0.16f to Color.Transparent,
                                0.84f to Color.Transparent,
                                0.93f to screenBackground.copy(alpha = 0.75f),
                                1.00f to screenBackground.copy(alpha = 1.00f)
                            )
                        )
                )
            }
        }
    }
}

private class IraqiFlagPlayerHolder {
    private val released = AtomicBoolean(false)
    private var mediaPlayer: MediaPlayer? = null
    private var surface: Surface? = null
    private var isPrepared: Boolean = false
    private var videoWidth: Int = 0
    private var videoHeight: Int = 0

    fun attachAndPrepare(
        context: android.content.Context,
        textureView: TextureView,
        surfaceTexture: SurfaceTexture,
        viewW: Int,
        viewH: Int,
        isResumed: Boolean,
        onFirstFrame: () -> Unit
    ) {
        release()
        released.set(false)
        isPrepared = false

        val createdSurface = Surface(surfaceTexture)
        surface = createdSurface

        val mp = MediaPlayer()
        mediaPlayer = mp

        runCatching {
            context.resources.openRawResourceFd(R.raw.iraq_flag_loop).use { afd ->
                mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            }
            mp.isLooping = true
            mp.setVolume(0f, 0f)
            mp.setSurface(createdSurface)
            mp.setOnVideoSizeChangedListener { _, vw, vh ->
                if (vw > 0 && vh > 0) {
                    videoWidth = vw
                    videoHeight = vh
                    updateTransform(textureView, textureView.width.coerceAtLeast(viewW), textureView.height.coerceAtLeast(viewH))
                }
            }
            mp.setOnInfoListener { _, what, _ ->
                if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                    onFirstFrame()
                }
                false
            }
            mp.setOnPreparedListener { preparedPlayer ->
                if (released.get()) {
                    runCatching { preparedPlayer.release() }
                    return@setOnPreparedListener
                }
                isPrepared = true
                if (preparedPlayer.videoWidth > 0 && preparedPlayer.videoHeight > 0) {
                    videoWidth = preparedPlayer.videoWidth
                    videoHeight = preparedPlayer.videoHeight
                    updateTransform(textureView, textureView.width.coerceAtLeast(viewW), textureView.height.coerceAtLeast(viewH))
                }
                preparedPlayer.setVolume(0f, 0f)
                if (isResumed) {
                    runCatching { preparedPlayer.start() }
                }
                // Safe fallback in case an OEM omits MEDIA_INFO_VIDEO_RENDERING_START
                textureView.postDelayed({
                    if (!released.get()) onFirstFrame()
                }, 180L)
            }
            mp.prepareAsync()
        }.onFailure {
            release()
        }
    }

    fun updateTransform(textureView: TextureView, viewW: Int, viewH: Int) {
        if (viewW <= 0 || viewH <= 0 || videoWidth <= 0 || videoHeight <= 0) return
        val vw = viewW.toFloat()
        val vh = viewH.toFloat()
        val viewRatio = vw / vh
        val videoRatio = videoWidth.toFloat() / videoHeight.toFloat()

        val scaleX: Float
        val scaleY: Float
        if (videoRatio > viewRatio) {
            scaleX = videoRatio / viewRatio
            scaleY = 1f
        } else {
            scaleX = 1f
            scaleY = viewRatio / videoRatio
        }
        val scaledW = vw * scaleX
        val scaledH = vh * scaleY
        val dx = (vw - scaledW) * 0.5f
        val dy = (vh - scaledH) * 0.55f

        val matrix = Matrix().apply {
            setScale(scaleX, scaleY)
            postTranslate(dx, dy)
        }
        textureView.setTransform(matrix)
    }

    fun pause() {
        if (released.get() || !isPrepared) return
        runCatching {
            val mp = mediaPlayer ?: return
            if (mp.isPlaying) mp.pause()
        }
    }

    fun resume() {
        if (released.get() || !isPrepared) return
        runCatching {
            val mp = mediaPlayer ?: return
            if (!mp.isPlaying) mp.start()
        }
    }

    fun release() {
        if (!released.compareAndSet(false, true)) return
        isPrepared = false
        val mp = mediaPlayer
        mediaPlayer = null
        val s = surface
        surface = null
        runCatching { mp?.stop() }
        runCatching { mp?.setSurface(null) }
        runCatching { mp?.release() }
        runCatching { s?.release() }
    }
}
