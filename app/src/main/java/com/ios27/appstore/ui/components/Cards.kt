package com.ios27.appstore.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import com.ios27.appstore.R
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.EditorialStory
import com.ios27.appstore.data.model.editorialEyebrow
import com.ios27.appstore.data.settings.StoreCopyLocalizer
import com.ios27.appstore.ui.shaders.LiquidGlassTokens
import com.ios27.appstore.ui.shaders.LocalHazeState
import com.ios27.appstore.ui.shaders.frostedGlass
import com.ios27.appstore.ui.shaders.squircle
import com.ios27.appstore.ui.theme.AppTypography
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import java.util.Locale

private val GRADIENT_SECONDARY = Color(0xFF5856D6)
private val GRADIENT_TERTIARY = Color(0xFFFF9500)
private val DOCK_CORNER = 22.dp
private val DOCK_SHAPE = RoundedCornerShape(DOCK_CORNER)
private val HERO_TOP_SCRIM_BRUSH = Brush.verticalGradient(
    listOf(
        Color.Black.copy(alpha = 0.46f),
        Color.Black.copy(alpha = 0.14f),
        Color.Transparent
    )
)

/**
 * Full-bleed editorial hero card.
 *
 * Only genuinely wide feature artwork (`aspectRatio > 1.3f`) is used as a
 * background; portrait phone screenshots and multi-app collections instead get
 * an Apple-style multi-stop gradient with a centered icon showcase. The single
 * translucent palette-sampled dock at the bottom has uniform 22.dp corners, and the
 * title/subtitle are plain Text inside one Column — never wrapped in rectangles or shadows.
 */
@Composable
fun HeroCard(
    story: EditorialStory,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onAppClick: ((AppInfo) -> Unit)? = null
) {
    val cardHaze = rememberHazeState()
    val cardShape = squircle(LiquidGlassTokens.CardRadius)

    // Load the cover once sized to the card dimensions using an inexact downsampled decode.
    val coverContext = LocalContext.current
    val coverDensity = LocalDensity.current
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val coverRequest = remember(
        coverContext, story.backgroundImageUrl, screenWidthDp
    ) {
        val wPx = with(coverDensity) { screenWidthDp.dp.roundToPx().coerceAtLeast(1) }
        val hPx = with(coverDensity) { 252.dp.roundToPx().coerceAtLeast(1) }
        ImageRequest.Builder(coverContext)
            .data(story.backgroundImageUrl)
            .size(wPx, hPx)
            .precision(Precision.INEXACT)
            .scale(Scale.FILL)
            .build()
    }
    val coverPainter = rememberAsyncImagePainter(model = coverRequest)
    val isWideArtwork = when (val state = coverPainter.state) {
        is AsyncImagePainter.State.Success -> {
            val size = state.painter.intrinsicSize
            size.height > 0f && size.width / size.height > 1.3f
        }
        else -> false
    }
    val collectionLabel = stringResource(R.string.editorial_collection)
    val topFreeLabel = stringResource(R.string.cat_top_free)
    val isCollection = story.label.equals("COLLECTION", ignoreCase = true) ||
        story.label.equals(collectionLabel, ignoreCase = true) ||
        story.title.contains("Top Free", ignoreCase = true) ||
        story.title.contains(topFreeLabel, ignoreCase = true)
    val useArtwork = isWideArtwork && !isCollection && !story.backgroundImageUrl.isNullOrBlank()

    // Gradient stops come from the real icons of the featured apps.
    val c0 = rememberDominantColor(story.app.iconUrl, ComponentTokens.Accent)
    val c1 = rememberDominantColor(
        story.relatedApps.getOrNull(0)?.iconUrl ?: story.app.iconUrl,
        GRADIENT_SECONDARY
    )
    val c2 = rememberDominantColor(
        story.relatedApps.getOrNull(1)?.iconUrl ?: story.app.iconUrl,
        GRADIENT_TERTIARY
    )
    val canvasGradient = remember(c0, c1, c2) {
        Brush.linearGradient(
            colors = listOf(
                lerp(Color(0xFFF5F5F7), c0, 0.30f),
                lerp(Color.White, c0, 0.50f),
                lerp(Color.White, c1, 0.42f),
                lerp(c2, Color.White, 0.55f)
            )
        )
    }
    val footerTint = lerp(Color.White, c0, 0.30f).copy(alpha = 0.30f)
    val eyebrow = StoreCopyLocalizer.localizedEditorialBadge(
        story.eyebrow.ifBlank { editorialEyebrow(story.label, story.app) }
    )

    val isTabActive = LocalTabActive.current
    val blurEnabled = LocalLiquidGlassConfig.current.cardsAndToolbarsBlurEnabled
    CompositionLocalProvider(LocalHazeState provides cardHaze) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(252.dp)
                .pressScale()
                .clip(cardShape)
                .clickable { onClick() }
        ) {
            // 1. Background — landscape featureGraphic or Apple gradient canvas.
            if (useArtwork) {
                Image(
                    painter = coverPainter,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (isTabActive && blurEnabled) Modifier.hazeSource(cardHaze) else Modifier)
                        .sharedHero(SharedKeys.storyHero(story.id))
                )
            } else {
                Box(
                    Modifier
                        .fillMaxSize()
                        .then(if (isTabActive && blurEnabled) Modifier.hazeSource(cardHaze) else Modifier)
                        .sharedHero(SharedKeys.storyHero(story.id))
                        .background(canvasGradient)
                )
                // Crisp, centered showcase of squircle app icons in the upper area.
                val showcase: List<AppInfo> = remember(story.app, story.relatedApps, isCollection) {
                    (listOf(story.app) + story.relatedApps)
                        .distinctBy { it.packageName }
                        .take(if (isCollection) 3 else 1)
                }
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 52.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    showcase.forEachIndexed { index, app ->
                        if (index > 0) Spacer(Modifier.width(14.dp))
                        val iconSize = if (showcase.size == 1) 76.dp else 58.dp
                        Box(
                            Modifier
                                .size(iconSize)
                                .clip(squircle(16.dp))
                        ) {
                            SquircleAppIcon(url = app.iconUrl, name = app.name, size = iconSize)
                        }
                    }
                }
            }

            // 2. Subtle top dark scrim behind the uppercase eyebrow tag.
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(104.dp)
                    .align(Alignment.TopCenter)
                    .background(HERO_TOP_SCRIM_BRUSH)
            )

            Text(
                text = eyebrow.uppercase(Locale.getDefault()),
                style = AppTypography.eyebrow,
                color = Color.White.copy(alpha = 0.92f),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(20.dp)
            )

            // 3. One unified glass dock — uniform 22.dp corners, 12.dp inset.
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(12.dp)
                    .clip(DOCK_SHAPE)
                    .then(
                        if (isTabActive) {
                            Modifier.frostedGlass(
                                cornerRadius = DOCK_CORNER,
                                tint = footerTint,
                                blurRadius = 14.dp
                            )
                        } else {
                            Modifier
                        }
                    )
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.Black.copy(alpha = 0.48f),
                                Color.Black.copy(alpha = 0.30f)
                            )
                        ),
                        DOCK_SHAPE
                    )
                    .then(
                        if (onAppClick != null) Modifier.clickable { onAppClick(story.app) }
                        else Modifier
                    )
            ) {
                Column {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SquircleAppIcon(url = story.app.iconUrl, name = story.app.name, size = 52.dp)
                        Spacer(Modifier.width(12.dp))
                        // Plain Text directly inside the single Column — no boxes,
                        // borders, shadows or placeholder wrappers.
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = story.title,
                                style = AppTypography.headline,
                                color = Color.White,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.sharedHero(SharedKeys.storyTitle(story.id))
                            )
                            Text(
                                text = story.subtitle,
                                style = AppTypography.footnote,
                                color = Color.White.copy(alpha = 0.82f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        GetButton(app = story.app, hero = true)
                    }
                }
            }
        }
    }
}
