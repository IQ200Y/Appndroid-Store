package com.ios27.appstore.ui.screens

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import com.ios27.appstore.R
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.EditorialStory
import com.ios27.appstore.data.model.editorialEyebrow
import com.ios27.appstore.data.settings.CategoryLocalizer
import com.ios27.appstore.data.settings.StoreCopyLocalizer
import com.ios27.appstore.ui.components.AppleDividerColor
import com.ios27.appstore.ui.components.displayCategory
import com.ios27.appstore.ui.components.GetButton
import com.ios27.appstore.ui.components.SharedKeys
import com.ios27.appstore.ui.components.SquircleAppIcon
import com.ios27.appstore.ui.components.pressScale
import com.ios27.appstore.ui.components.sharedHero
import com.ios27.appstore.ui.shaders.frostedGlass
import com.ios27.appstore.ui.theme.AppTypography
import com.ios27.appstore.ui.theme.LocalAppWindowLayout
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import java.util.Locale

/** A clean, glass-free download strip embedded between editorial paragraphs. */
@Composable
private fun EmbeddedAppStrip(app: AppInfo, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(0.5.dp, AppleDividerColor, RoundedCornerShape(16.dp))
            .pressScale()
            .clickable { onClick() }
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SquircleAppIcon(url = app.iconUrl, name = app.name, size = 52.dp)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = app.name,
                style = AppTypography.headline,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            val catSubtitle = CategoryLocalizer.categoryStringResOrNull(app.category)
                ?.let { stringResource(it) }
                ?: displayCategory(app.category)
            Text(
                text = catSubtitle.ifBlank { app.developer },
                style = AppTypography.footnote,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
        Spacer(Modifier.width(8.dp))
        GetButton(app = app)
    }
}

/**
 * Full-screen multi-app editorial story reader. The hero expands from the
 * Today card via shared elements, paragraphs are interleaved with embedded
 * download strips, and a Tier-2 glass dock stays pinned at the bottom.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun ArticleScreen(
    story: EditorialStory,
    onClose: () -> Unit,
    onOpenApp: (AppInfo) -> Unit
) {
    val eyebrow = StoreCopyLocalizer.localizedEditorialBadge(
        story.eyebrow.ifBlank { editorialEyebrow(story.label, story.app) }
    )
    val paragraphs = (story.body.ifBlank { story.app.description })
        .split(Regex("\\n\\s*\\n"))
        .map { it.trim() }
        .filter { it.isNotBlank() }
    val stripApps = (listOf(story.app) + story.relatedApps)
        .distinctBy { it.packageName }
    val layout = LocalAppWindowLayout.current
    val glassConfig = LocalLiquidGlassConfig.current
    val screenHaze = rememberHazeState()
    val screenBackdrop = rememberLayerBackdrop()
    val bgColor = MaterialTheme.colorScheme.background
    val context = LocalContext.current
    val density = LocalDensity.current
    val config = LocalConfiguration.current
    val heroWidthPx = with(density) { config.screenWidthDp.dp.roundToPx() }.coerceAtLeast(1)
    val heroHeightPx = with(density) { 340.dp.roundToPx() }.coerceAtLeast(1)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (glassConfig.cardsAndToolbarsBlurEnabled) Modifier.hazeSource(screenHaze)
                    else Modifier
                )
                .then(
                    if (!layout.isTablet && glassConfig.needsButtonsLiveBackdrop) Modifier.layerBackdrop(screenBackdrop)
                    else Modifier
                )
                .background(bgColor)
                .verticalScroll(rememberScrollState())
                .then(
                    if (layout.isTablet) {
                        Modifier
                            .statusBarsPadding()
                            .padding(top = layout.pushedScreenTopClearance + 8.dp)
                    } else {
                        Modifier
                    }
                )
                .padding(bottom = 110.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (layout.isTablet) {
                            Modifier
                                .widthIn(max = layout.detailMaxContentWidth)
                                .padding(horizontal = layout.horizontalPadding)
                                .clip(RoundedCornerShape(24.dp))
                        } else {
                            Modifier
                        }
                    )
                    .height(340.dp)
                    .sharedHero(SharedKeys.storyHero(story.id))
            ) {
                val imageUrl = story.backgroundImageUrl
                if (!imageUrl.isNullOrBlank()) {
                    val heroRequest = remember(context, imageUrl, heroWidthPx, heroHeightPx) {
                        ImageRequest.Builder(context)
                            .data(imageUrl)
                            .size(heroWidthPx, heroHeightPx)
                            .precision(Precision.INEXACT)
                            .scale(Scale.FILL)
                            .build()
                    }
                    AsyncImage(
                        model = heroRequest,
                        contentDescription = story.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (layout.isTablet) Modifier.widthIn(max = layout.detailMaxContentWidth)
                        else Modifier
                    )
                    .padding(horizontal = if (layout.isTablet) layout.horizontalPadding else 24.dp, vertical = 22.dp)
            ) {
                Text(
                    text = eyebrow.uppercase(Locale.getDefault()),
                    style = AppTypography.eyebrow,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = story.title,
                    style = AppTypography.title1.copy(fontSize = 30.sp, lineHeight = 36.sp),
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.sharedHero(SharedKeys.storyTitle(story.id))
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = story.subtitle,
                    style = AppTypography.title3,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(22.dp))

                paragraphs.forEachIndexed { index, paragraph ->
                    Text(
                        text = paragraph,
                        style = AppTypography.body.copy(lineHeight = 28.sp),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    val strip = stripApps.getOrNull(index)
                    if (strip != null) {
                        Spacer(Modifier.height(22.dp))
                        EmbeddedAppStrip(app = strip, onClick = { onOpenApp(strip) })
                    }
                    Spacer(Modifier.height(18.dp))
                }
                Spacer(Modifier.height(22.dp))
            }
        }

        // Floating circular Haze-glass close button on phone (tablet uses top bar Back button).
        if (!layout.isTablet) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(20.dp)
            ) {
                GlassIconButton(
                    icon = Icons.Filled.Close,
                    description = stringResource(R.string.common_close),
                    onClick = onClose,
                    hazeState = if (glassConfig.cardsAndToolbarsBlurEnabled) screenHaze else null,
                    backdrop = if (glassConfig.needsButtonsLiveBackdrop) screenBackdrop else null
                )
            }
        }

        // Sticky Tier-2 Liquid Glass download dock.
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .then(
                    if (layout.isTablet) Modifier.widthIn(max = layout.detailMaxContentWidth)
                    else Modifier
                )
                .padding(horizontal = if (layout.isTablet) layout.horizontalPadding else 12.dp, vertical = 12.dp)
                .navigationBarsPadding()
                .frostedGlass(
                    cornerRadius = 28.dp,
                    blurRadius = 18.dp,
                    hazeStateOverride = screenHaze
                )
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .pressScale()
                    .clickable { onOpenApp(story.app) },
                verticalAlignment = Alignment.CenterVertically
            ) {
                SquircleAppIcon(url = story.app.iconUrl, name = story.app.name, size = 44.dp)
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = story.app.name,
                        style = AppTypography.headline,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1
                    )
                    Text(
                        text = story.app.developer.ifBlank { story.app.source },
                        style = AppTypography.footnote,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            GetButton(app = story.app)
        }
    }
}
