package com.ios27.appstore.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ios27.appstore.R
import com.ios27.appstore.data.settings.EffectiveLiquidGlassConfig
import com.ios27.appstore.data.settings.GlassSurfaceOpticalTuning
import com.ios27.appstore.data.settings.GlassSurfaceSection
import com.ios27.appstore.data.settings.GlassSurfaceStyle
import com.ios27.appstore.ui.shaders.frostedGlass
import com.ios27.appstore.ui.theme.LocalAppColors
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.shadow.Shadow
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

/**
 * Standalone live preview card for each of the 4 lower Liquid Glass sections (`BUTTONS`,
 * `POPUPS`, `CONTROLS`, `CARDS`), styled to match the `NAVIGATION BAR` preview card.
 *
 * When [isPreviewActive] is `false` (off-screen or superseded by the top pinned slot),
 * all backdrop capture / blur / lens shaders are skipped for 0% off-screen GPU cost.
 */
@Composable
internal fun GlassSectionInlinePreview(
    section: GlassSurfaceSection,
    sectionStyle: GlassSurfaceStyle,
    liveTuning: GlassSurfaceOpticalTuning?,
    effectiveConfig: EffectiveLiquidGlassConfig,
    modifier: Modifier = Modifier,
    isPreviewActive: Boolean = true,
    previewHeight: Dp? = null,
    cornerRadius: Dp = 22.dp
) {
    val isDark = LocalAppColors.current.isDark
    val previewShape = RoundedCornerShape(cornerRadius)
    val resolvedHeight = previewHeight ?: when (section) {
        GlassSurfaceSection.BUTTONS -> 96.dp
        GlassSurfaceSection.POPUPS -> 128.dp
        GlassSurfaceSection.CONTROLS -> 96.dp
        GlassSurfaceSection.CARDS -> 104.dp
    }
    val frameBorder = if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.08f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(resolvedHeight)
            .clip(previewShape)
            .border(0.75.dp, frameBorder, previewShape),
        contentAlignment = Alignment.Center
    ) {
        if (!isPreviewActive) {
            Image(
                painter = painterResource(id = R.drawable.navbar_preview_bg),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            return@Box
        }

        when (section) {
            GlassSurfaceSection.BUTTONS -> ButtonsInlinePreview(
                sectionStyle = sectionStyle,
                liveTuning = liveTuning,
                effectiveConfig = effectiveConfig,
                isDark = isDark
            )

            GlassSurfaceSection.POPUPS -> PopupsInlinePreview(
                sectionStyle = sectionStyle,
                liveTuning = liveTuning,
                isDark = isDark
            )

            GlassSurfaceSection.CONTROLS -> ControlsInlinePreview(
                sectionStyle = sectionStyle,
                liveTuning = liveTuning,
                effectiveConfig = effectiveConfig
            )

            GlassSurfaceSection.CARDS -> CardsInlinePreview(
                sectionStyle = sectionStyle,
                liveTuning = liveTuning,
                effectiveConfig = effectiveConfig,
                isDark = isDark
            )
        }
    }
}

@Composable
private fun ButtonsInlinePreview(
    sectionStyle: GlassSurfaceStyle,
    liveTuning: GlassSurfaceOpticalTuning?,
    effectiveConfig: EffectiveLiquidGlassConfig,
    isDark: Boolean
) {
    val backdrop = rememberLayerBackdrop()
    val previewConfig = remember(effectiveConfig, sectionStyle, liveTuning) {
        effectiveConfig.copy(
            buttonsAndPillsStyle = sectionStyle,
            advancedCustomizationEnabled = liveTuning != null,
            customButtonsTuning = liveTuning
        )
    }

    Image(
        painter = painterResource(id = R.drawable.navbar_preview_bg),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier
            .fillMaxSize()
            .layerBackdrop(backdrop)
    )

    CompositionLocalProvider(LocalLiquidGlassConfig provides previewConfig) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IosLiquidGlassCircleButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = stringResource(R.string.common_back),
                onClick = {},
                backdrop = backdrop,
                size = 44.dp,
                iconSize = 20.dp,
                iconTint = if (isDark) Color.White else Color(0xFF1C1C1E)
            )
            IosLiquidGlassCircleButton(
                icon = Icons.Rounded.IosShare,
                contentDescription = stringResource(R.string.common_share),
                onClick = {},
                backdrop = backdrop,
                size = 44.dp,
                iconSize = 20.dp,
                iconTint = if (isDark) Color.White else Color(0xFF1C1C1E)
            )
        }
    }
}

@Composable
private fun PopupsInlinePreview(
    sectionStyle: GlassSurfaceStyle,
    liveTuning: GlassSurfaceOpticalTuning?,
    isDark: Boolean
) {
    val backdrop = rememberLayerBackdrop()
    val density = LocalDensity.current
    val resolved = liveTuning?.let { optical ->
        resolveSurfaceTuning(
            optical = optical,
            sectionStyle = sectionStyle,
            role = GlassSurfaceRole.POPUP_MENU,
            isDark = isDark
        )
    }
    val popupShape = RoundedCornerShape(18.dp)
    val textColor = if (isDark) Color.White else Color(0xFF111114)
    val accent = MaterialTheme.colorScheme.primary
    val defaultSurfaceColor = when {
        sectionStyle == GlassSurfaceStyle.FROSTED && isDark -> Color(0xFF1C1C1E).copy(alpha = 0.68f)
        sectionStyle == GlassSurfaceStyle.FROSTED -> Color(0xFFF9F9FB).copy(alpha = 0.78f)
        isDark -> Color(0xFF1C1C1E).copy(alpha = 0.56f)
        else -> Color(0xFFF9F9FB).copy(alpha = 0.72f)
    }
    val topSheenBrush = remember(isDark) {
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = if (isDark) 0.10f else 0.22f),
                Color.Transparent
            )
        )
    }
    val rimBrush = remember(isDark) {
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = if (isDark) 0.34f else 0.85f),
                Color.White.copy(alpha = if (isDark) 0.10f else 0.26f)
            )
        )
    }

    Image(
        painter = painterResource(id = R.drawable.navbar_preview_bg),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier
            .fillMaxSize()
            .layerBackdrop(backdrop)
    )

    val popupModifier = if (sectionStyle == GlassSurfaceStyle.SOLID) {
        Modifier
            .width(190.dp)
            .clip(popupShape)
            .background(if (isDark) Color(0xFF1C1C1E) else Color.White)
            .border(
                0.75.dp,
                if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.08f),
                popupShape
            )
    } else {
        val baseMod = Modifier
            .width(190.dp)
            .drawBackdrop(
                backdrop = backdrop,
                shape = { popupShape },
                effects = {
                    val minDim = minOf(size.width, size.height)
                    if (minDim.isFinite() && minDim > 2f) {
                        if (resolved == null || resolved.vibrancy) vibrancy()
                        val blurPx = if (resolved != null) {
                            resolved.blurRadiusDp.dp.toPx()
                        } else {
                            20.dp.toPx()
                        }
                        if (blurPx > 0.5f) {
                            blur(blurPx, edgeTreatment = TileMode.Clamp)
                        }
                        if (sectionStyle == GlassSurfaceStyle.LIQUID_GLASS) {
                            if (resolved != null) {
                                val (lensH, lensA) = resolved.clampLensForSize(minDim, density.density)
                                if (lensH >= 0.75f && lensA >= 0.75f) {
                                    lens(
                                        refractionHeight = lensH,
                                        refractionAmount = lensA,
                                        depthEffect = resolved.depthEffect,
                                        chromaticAberration = resolved.chromaticAberration
                                    )
                                }
                            } else {
                                val safeH = 6.dp.toPx().coerceAtMost(minDim * 0.30f)
                                val safeA = 12.dp.toPx().coerceAtMost(minDim * 0.42f)
                                if (safeH >= 0.75f && safeA >= 0.75f) {
                                    lens(
                                        refractionHeight = safeH,
                                        refractionAmount = safeA,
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
                    if (resolved == null || resolved.dropShadow) {
                        Shadow(
                            radius = 16.dp,
                            offset = DpOffset(0.dp, 6.dp),
                            color = resolved?.shadowColor ?: Color.Black.copy(alpha = if (isDark) 0.34f else 0.14f)
                        )
                    } else {
                        null
                    }
                },
                onDrawSurface = {
                    drawRect(resolved?.surfaceColor ?: defaultSurfaceColor)
                    if (resolved == null || resolved.topSheen) {
                        drawRect(topSheenBrush)
                    }
                }
            )
        if (resolved == null || resolved.edgeHighlight) {
            baseMod.border(0.75.dp, rimBrush, popupShape)
        } else {
            baseMod
        }
    }

    Column(
        modifier = popupModifier.padding(vertical = 5.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.Star,
                contentDescription = null,
                tint = textColor,
                modifier = Modifier.size(15.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.settings_lg_preview_option_one),
                color = textColor,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(15.dp)
            )
        }
        HorizontalDivider(
            thickness = 0.5.dp,
            color = if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.08f)
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.Tune,
                contentDescription = null,
                tint = textColor.copy(alpha = 0.8f),
                modifier = Modifier.size(15.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.settings_lg_preview_option_two),
                color = textColor.copy(alpha = 0.85f),
                fontSize = 13.sp,
                fontWeight = FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ControlsInlinePreview(
    sectionStyle: GlassSurfaceStyle,
    liveTuning: GlassSurfaceOpticalTuning?,
    effectiveConfig: EffectiveLiquidGlassConfig
) {
    var switchChecked by remember { mutableStateOf(true) }
    var selectedSegment by remember { mutableIntStateOf(0) }
    val previewConfig = remember(effectiveConfig, sectionStyle, liveTuning) {
        effectiveConfig.copy(
            controlsStyle = sectionStyle,
            advancedCustomizationEnabled = liveTuning != null,
            customControlsTuning = liveTuning
        )
    }
    val optOne = stringResource(R.string.settings_lg_preview_option_one)
    val optTwo = stringResource(R.string.settings_lg_preview_option_two)
    val items = remember(optOne, optTwo) { listOf(optOne, optTwo) }

    Image(
        painter = painterResource(id = R.drawable.navbar_preview_bg),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier.fillMaxSize()
    )

    CompositionLocalProvider(LocalLiquidGlassConfig provides previewConfig) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IosLiquidGlassSwitch(
                checked = switchChecked,
                onCheckedChange = { switchChecked = it }
            )
            IosLiquidGlassSegmentedControl(
                items = items,
                selectedIndex = selectedSegment,
                onSelectIndex = { selectedSegment = it },
                height = 32.dp,
                fontSize = 12.sp,
                modifier = Modifier.width(156.dp)
            )
        }
    }
}

@Composable
private fun CardsInlinePreview(
    sectionStyle: GlassSurfaceStyle,
    liveTuning: GlassSurfaceOpticalTuning?,
    effectiveConfig: EffectiveLiquidGlassConfig,
    isDark: Boolean
) {
    val previewHaze = rememberHazeState()
    val previewConfig = remember(effectiveConfig, sectionStyle, liveTuning) {
        effectiveConfig.copy(
            cardsAndToolbarsStyle = sectionStyle,
            advancedCustomizationEnabled = liveTuning != null,
            customCardsTuning = liveTuning
        )
    }
    val titleColor = if (isDark) Color.White else Color(0xFF111114)
    val subtitleColor = if (isDark) Color.White.copy(alpha = 0.74f) else Color(0xFF111114).copy(alpha = 0.68f)

    Image(
        painter = painterResource(id = R.drawable.navbar_preview_bg),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier
            .fillMaxSize()
            .hazeSource(previewHaze)
    )

    CompositionLocalProvider(LocalLiquidGlassConfig provides previewConfig) {
        Column(
            modifier = Modifier
                .width(224.dp)
                .frostedGlass(
                    cornerRadius = 18.dp,
                    hazeStateOverride = previewHaze
                )
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Text(
                text = stringResource(R.string.settings_lg_preview_card_title),
                color = titleColor,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = stringResource(R.string.settings_lg_preview_card_subtitle),
                color = subtitleColor,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
