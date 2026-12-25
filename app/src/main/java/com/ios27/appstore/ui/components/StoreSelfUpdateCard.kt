package com.ios27.appstore.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.ios27.appstore.BuildConfig
import com.ios27.appstore.R
import com.ios27.appstore.data.settings.GlassSurfaceStyle
import com.ios27.appstore.data.updates.StoreReleaseInfo
import com.ios27.appstore.data.updates.StoreSelfUpdateManager
import com.ios27.appstore.data.updates.StoreSelfUpdateUiState
import com.ios27.appstore.ui.shaders.LocalHazeState
import com.ios27.appstore.ui.theme.IosFontFamily
import com.ios27.appstore.ui.theme.LocalAppColors
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.shadow.Shadow
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazePerformanceMode
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import java.util.Locale

private val UPDATE_CARD_SHAPE = RoundedCornerShape(28.dp)
private val NOTES_CONTAINER_SHAPE = RoundedCornerShape(16.dp)
private val APP_ICON_SHAPE = RoundedCornerShape(14.dp)

/**
 * In-window Apple iOS 26/27 Liquid Glass Store Update card showing version transition,
 * APK size, formatted scrollable release notes, live download/verify/install controls,
 * and zero-overshoot critically-damped GPU entry/exit motion.
 */
@Composable
fun StoreSelfUpdateCardHost(
    updateState: StoreSelfUpdateUiState,
    backdrop: LayerBackdrop? = null,
    backdropLive: Boolean = true,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val visible = updateState.isCardVisible && updateState.availableRelease != null
    var renderedRelease by remember { mutableStateOf<StoreReleaseInfo?>(null) }
    val progress = remember { Animatable(0f) }

    LaunchedEffect(visible, updateState.availableRelease) {
        if (visible) {
            renderedRelease = updateState.availableRelease
            progress.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = 500f,
                    visibilityThreshold = 0.0005f
                )
            )
        } else if (renderedRelease != null) {
            progress.animateTo(
                targetValue = 0f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = 620f,
                    visibilityThreshold = 0.001f
                )
            )
            renderedRelease = null
        }
    }

    val release = updateState.availableRelease ?: renderedRelease ?: return
    if (!visible && progress.value <= 0.001f) return

    BackHandler(enabled = visible) {
        StoreSelfUpdateManager.closeUpdateCard()
    }

    val isDark = LocalAppColors.current.isDark
    val glassConfig = LocalLiquidGlassConfig.current
    val popupsStyle = glassConfig.popupsAndMenusStyle
    val synced = resolveRoleSurfaceTuning(
        glassConfig = glassConfig,
        sectionStyle = popupsStyle,
        role = GlassSurfaceRole.POPUP_MENU,
        isDark = isDark
    )
    val hazeState = LocalHazeState.current
    val density = LocalDensity.current

    val iosBlue = if (isDark) Color(0xFF0A84FF) else Color(0xFF007AFF)
    val iosRed = if (isDark) Color(0xFFFF453A) else Color(0xFFFF3B30)
    val primaryText = if (isDark) Color.White else Color(0xFF111114)
    val secondaryText = if (isDark) Color(0xFFC8C8D0) else Color(0xFF5A5A60)
    val subtleFill = if (isDark) Color.White.copy(alpha = 0.09f) else Color.Black.copy(alpha = 0.055f)
    val secondaryBtnBg = if (isDark) Color.White.copy(alpha = 0.13f) else Color.Black.copy(alpha = 0.07f)
    val shadowColor = Color.Black.copy(alpha = if (isDark) 0.48f else 0.18f)
    val scrimMaxAlpha = if (isDark) 0.42f else 0.24f

    val blurPx = with(density) { 28.dp.toPx() }
    val refHeightPx = with(density) { 5.dp.toPx() }
    val refAmountPx = with(density) { 10.dp.toPx() }

    val glassSurfaceTint = if (isDark) {
        Color(0xFF1E1E22).copy(alpha = 0.62f)
    } else {
        Color(0xFFF9F9FB).copy(alpha = 0.76f)
    }
    val frostedHazeTint = if (isDark) {
        Color(0xFF1E1E22).copy(alpha = 0.72f)
    } else {
        Color(0xFFF9F9FB).copy(alpha = 0.82f)
    }
    val solidSurfaceColor = if (isDark) Color(0xFF1F1F23) else Color.White
    val solidBorderColor = if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f)
    val topSpecularWash = remember(isDark) {
        Brush.verticalGradient(
            0.0f to Color.White.copy(alpha = if (isDark) 0.09f else 0.18f),
            0.35f to Color.White.copy(alpha = if (isDark) 0.015f else 0.03f),
            1.0f to Color.Transparent
        )
    }
    val rimBrush = remember(isDark) {
        if (isDark) {
            Brush.verticalGradient(
                0.0f to Color.White.copy(alpha = 0.28f),
                0.50f to Color.White.copy(alpha = 0.08f),
                1.0f to Color.White.copy(alpha = 0.16f)
            )
        } else {
            Brush.verticalGradient(
                0.0f to Color.White.copy(alpha = 0.76f),
                0.50f to Color.White.copy(alpha = 0.22f),
                1.0f to Color.White.copy(alpha = 0.48f)
            )
        }
    }

    val cardSurfaceModifier = when {
        popupsStyle == GlassSurfaceStyle.SOLID -> {
            Modifier
                .shadow(
                    elevation = 22.dp,
                    shape = UPDATE_CARD_SHAPE,
                    ambientColor = shadowColor,
                    spotColor = shadowColor
                )
                .clip(UPDATE_CARD_SHAPE)
                .background(solidSurfaceColor, UPDATE_CARD_SHAPE)
                .border(0.75.dp, solidBorderColor, UPDATE_CARD_SHAPE)
        }
        backdrop != null && backdropLive -> {
            val cardMod = Modifier
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { UPDATE_CARD_SHAPE },
                    effects = {
                        val minDim = minOf(size.width, size.height)
                        if (minDim.isFinite() && minDim > 2f) {
                            if (synced == null || synced.vibrancy) {
                                vibrancy()
                            }
                            val effBlurPx = if (synced != null) {
                                synced.blurRadiusDp.dp.toPx()
                            } else {
                                blurPx
                            }
                            if (effBlurPx.isFinite() && effBlurPx > 0.5f) {
                                blur(effBlurPx)
                            }
                            if (popupsStyle == GlassSurfaceStyle.LIQUID_GLASS) {
                                if (synced != null) {
                                    val (lensH, lensA) = synced.clampLensForSize(
                                        minDimensionPx = minDim,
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
                                    val safeRefH = refHeightPx.coerceAtMost(minDim * 0.38f)
                                    val safeRefA = refAmountPx.coerceAtMost(minDim * 0.45f)
                                    if (safeRefH.isFinite() && safeRefA.isFinite() &&
                                        safeRefH > 0.5f && safeRefA > 0.5f
                                    ) {
                                        lens(
                                            refractionHeight = safeRefH,
                                            refractionAmount = safeRefA,
                                            depthEffect = true,
                                            chromaticAberration = false
                                        )
                                    }
                                }
                            }
                        }
                    },
                    highlight = { null },
                    shadow = {
                        if (synced == null || synced.dropShadow) {
                            Shadow(
                                radius = 26.dp,
                                offset = DpOffset(0.dp, 12.dp),
                                color = synced?.shadowColor ?: shadowColor
                            )
                        } else {
                            null
                        }
                    },
                    onDrawSurface = {
                        drawRect(synced?.surfaceColor ?: glassSurfaceTint)
                        if (synced == null || synced.topSheen) {
                            drawRect(topSpecularWash)
                        }
                    }
                )
            if (synced == null || synced.edgeHighlight) {
                cardMod.border(0.75.dp, rimBrush, UPDATE_CARD_SHAPE)
            } else {
                cardMod
            }
        }
        hazeState != null -> {
            val hazeStyle = remember(frostedHazeTint, popupsStyle) {
                HazeBlurStyle {
                    blurRadius(if (popupsStyle == GlassSurfaceStyle.LIQUID_GLASS) 26.dp else 20.dp)
                    noiseFactor(0f)
                    colorEffects(listOf(HazeColorEffect.tint(frostedHazeTint)))
                }
            }
            Modifier
                .shadow(
                    elevation = 24.dp,
                    shape = UPDATE_CARD_SHAPE,
                    ambientColor = shadowColor,
                    spotColor = shadowColor
                )
                .clip(UPDATE_CARD_SHAPE)
                .hazeBlur(
                    input = HazeInput.Sources(hazeState),
                    style = hazeStyle,
                    performanceMode = LocalLiquidGlassConfig.current.effectiveHazePerformanceMode
                )
                .background(topSpecularWash, UPDATE_CARD_SHAPE)
                .border(0.75.dp, rimBrush, UPDATE_CARD_SHAPE)
        }
        else -> {
            val fallbackTint = if (isDark) {
                Color(0xFF1E1E22).copy(alpha = 0.92f)
            } else {
                Color(0xFFF9F9FB).copy(alpha = 0.94f)
            }
            Modifier
                .shadow(
                    elevation = 24.dp,
                    shape = UPDATE_CARD_SHAPE,
                    ambientColor = shadowColor,
                    spotColor = shadowColor
                )
                .clip(UPDATE_CARD_SHAPE)
                .background(fallbackTint, UPDATE_CARD_SHAPE)
                .background(topSpecularWash, UPDATE_CARD_SHAPE)
                .border(0.75.dp, rimBrush, UPDATE_CARD_SHAPE)
        }
    }

    val appIconBitmap = androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(
        initialValue = null,
        key1 = context
    ) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                context.packageManager.getApplicationIcon(context.packageName).toBitmap(128, 128).asImageBitmap()
            }.getOrNull()
        }
    }.value
    val formattedNotes = remember(release.releaseNotes) {
        formatGitHubReleaseNotes(release.releaseNotes)
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        // Soft dim scrim behind card; tapping closes card while keeping active downloads running.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    val alpha = scrimMaxAlpha * progress.value.coerceIn(0f, 1f)
                    if (alpha > 0.001f) {
                        drawRect(Color.Black.copy(alpha = alpha))
                    }
                }
                .pointerInput(visible) {
                    detectTapGestures {
                        if (visible) {
                            StoreSelfUpdateManager.closeUpdateCard()
                        }
                    }
                }
        )

        Box(
            modifier = Modifier
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 20.dp)
                .graphicsLayer {
                    val p = progress.value.coerceIn(0f, 1f)
                    val scale = 0.92f + 0.08f * p
                    transformOrigin = TransformOrigin.Center
                    scaleX = scale
                    scaleY = scale
                    alpha = p
                }
                .widthIn(min = 290.dp, max = 380.dp)
                .then(cardSurfaceModifier)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
                .padding(horizontal = 20.dp, vertical = 20.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Header: Appndroid Store icon + Update Available + version transition pill + size
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (appIconBitmap != null) {
                        Image(
                            bitmap = appIconBitmap,
                            contentDescription = null,
                            modifier = Modifier
                                .size(50.dp)
                                .clip(APP_ICON_SHAPE)
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(50.dp)
                                .clip(APP_ICON_SHAPE)
                                .background(iosBlue.copy(alpha = 0.18f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SystemUpdateAlt,
                                contentDescription = null,
                                tint = iosBlue,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }

                    Spacer(Modifier.width(14.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.store_update_card_title),
                            color = primaryText,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(5.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(iosBlue.copy(alpha = if (isDark) 0.20f else 0.12f))
                                    .padding(horizontal = 9.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = "v${BuildConfig.VERSION_NAME} \u2192 ${release.tagName}",
                                    color = iosBlue,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    style = TextStyle(
                                        fontFamily = IosFontFamily,
                                        textDirection = TextDirection.Ltr
                                    ),
                                    maxLines = 1
                                )
                            }
                            if (release.apkSizeBytes > 0L) {
                                Text(
                                    text = formatUpdateMegabytes(release.apkSizeBytes),
                                    color = secondaryText,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    style = TextStyle(
                                        fontFamily = IosFontFamily,
                                        textDirection = TextDirection.Ltr
                                    ),
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                // Scrollable "What's New" Release Notes
                if (formattedNotes.isNotBlank()) {
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = stringResource(R.string.store_update_whats_new),
                        color = secondaryText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp)
                    )
                    val notesScroll = rememberScrollState()
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 186.dp)
                            .clip(NOTES_CONTAINER_SHAPE)
                            .background(subtleFill)
                            .verticalScroll(notesScroll)
                            .padding(horizontal = 13.dp, vertical = 11.dp)
                    ) {
                        Text(
                            text = formattedNotes,
                            color = primaryText.copy(alpha = if (isDark) 0.90f else 0.86f),
                            fontSize = 13.5.sp,
                            lineHeight = 19.sp,
                            textAlign = TextAlign.Start
                        )
                    }
                }

                // Interactive status section (Downloading / Verifying / Installing / Error)
                if (updateState.isDownloading) {
                    Spacer(Modifier.height(16.dp))
                    val animatedProgress by animateFloatAsState(
                        targetValue = updateState.downloadProgress.coerceIn(0f, 1f),
                        animationSpec = tween(durationMillis = 120),
                        label = "storeUpdateCardProgress"
                    )
                    LinearProgressIndicator(
                        progress = { animatedProgress },
                        color = iosBlue,
                        trackColor = secondaryBtnBg,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(CircleShape)
                    )
                    Spacer(Modifier.height(7.dp))
                    val pct = (updateState.downloadProgress * 100f).toInt().coerceIn(0, 100)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.store_update_downloading_pct, pct),
                            color = secondaryText,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium
                        )
                        val total = updateState.totalBytes.takeIf { it > 0L } ?: release.apkSizeBytes
                        if (total > 0L) {
                            Text(
                                text = "${formatUpdateMegabytes(updateState.downloadedBytes)} / ${formatUpdateMegabytes(total)}",
                                color = secondaryText,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                style = TextStyle(
                                    fontFamily = IosFontFamily,
                                    fontFeatureSettings = "tnum",
                                    textDirection = TextDirection.Ltr
                                )
                            )
                        }
                    }
                } else if (updateState.isVerifying || updateState.isInstalling) {
                    Spacer(Modifier.height(16.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            color = iosBlue,
                            strokeWidth = 2.2.dp,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (updateState.isVerifying) {
                                stringResource(R.string.store_update_verifying)
                            } else {
                                stringResource(R.string.store_update_installing)
                            },
                            color = iosBlue,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                val err = updateState.errorMessage
                if (!err.isNullOrBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(iosRed.copy(alpha = if (isDark) 0.18f else 0.11f))
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = iosRed,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = err,
                            color = iosRed,
                            fontSize = 12.5.sp,
                            lineHeight = 16.5.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Spacer(Modifier.height(18.dp))

                // Primary & Secondary action buttons
                when {
                    updateState.isDownloading -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp)
                                .clip(CircleShape)
                                .background(secondaryBtnBg)
                                .clickable(role = Role.Button) {
                                    StoreSelfUpdateManager.cancelDownload(context)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stringResource(R.string.common_cancel),
                                color = primaryText,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }

                    updateState.isVerifying || updateState.isInstalling -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp)
                                .clip(CircleShape)
                                .background(iosBlue.copy(alpha = 0.45f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (updateState.isVerifying) {
                                    stringResource(R.string.store_update_verifying)
                                } else {
                                    stringResource(R.string.store_update_installing)
                                },
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }

                    else -> {
                        val isErrorState = !err.isNullOrBlank()
                        val isReadyApk = updateState.readyApkPath != null
                        val primaryLabel = when {
                            isErrorState -> stringResource(R.string.common_retry)
                            isReadyApk -> stringResource(R.string.store_update_install_now)
                            else -> stringResource(R.string.store_update_download_install)
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(45.dp)
                                .clip(CircleShape)
                                .background(iosBlue)
                                .clickable(role = Role.Button) {
                                    if (isReadyApk && !isErrorState) {
                                        StoreSelfUpdateManager.installReadyUpdate(context)
                                    } else {
                                        StoreSelfUpdateManager.downloadAndInstallUpdate(context)
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = primaryLabel,
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }

                        Spacer(Modifier.height(8.dp))

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(40.dp)
                                .clip(CircleShape)
                                .clickable(role = Role.Button) {
                                    StoreSelfUpdateManager.closeUpdateCard()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stringResource(R.string.store_update_later),
                                color = secondaryText,
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatUpdateMegabytes(bytes: Long): String {
    val mb = bytes.coerceAtLeast(0L) / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.1f MB", mb)
}

private fun formatGitHubReleaseNotes(raw: String): String {
    if (raw.isBlank()) return ""
    return raw
        .replace("\r\n", "\n")
        .lines()
        .map { line ->
            val trimmed = line.trim()
            when {
                trimmed.startsWith("### ") -> trimmed.removePrefix("### ").trim()
                trimmed.startsWith("## ") -> trimmed.removePrefix("## ").trim()
                trimmed.startsWith("# ") -> trimmed.removePrefix("# ").trim()
                trimmed.startsWith("- ") -> "\u2022 " + trimmed.removePrefix("- ").trim()
                trimmed.startsWith("* ") -> "\u2022 " + trimmed.removePrefix("* ").trim()
                else -> trimmed
            }.replace("**", "").replace("`", "")
        }
        .joinToString("\n")
        .replace(Regex("\n{3,}"), "\n\n")
        .trim()
}
