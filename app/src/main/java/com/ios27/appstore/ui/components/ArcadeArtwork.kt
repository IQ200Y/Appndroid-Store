package com.ios27.appstore.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ios27.appstore.R
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.samePlayAsset
import com.ios27.appstore.data.model.upgradePlayImageUrl
import com.ios27.appstore.ui.theme.LocalAppColors

/** Verified 16:9 studio banner item for the panoramic Arcade hero stage. */
@Immutable
data class ArcadeHeroBanner(
    val app: AppInfo,
    val bannerUrl: String
)

private val ARCADE_ICON_SHAPE = RoundedCornerShape(percent = 22)

/**
 * Borderless iOS continuous-corner game icon (`RoundedCornerShape(percent = 22)`)
 * using normalized Play CDN images (`=s256-rw`) with sleek iOS shimmer loading
 * and automatic raw URL retry on CDN error. Zero colored letter-box placeholders.
 */
@Composable
fun ArcadeGameIcon(
    url: String?,
    name: String,
    size: Dp,
    modifier: Modifier = Modifier
) {
    val isDark = LocalAppColors.current.isDark
    val highResUrl = remember(url) { url?.let { upgradePlayImageUrl(it, 256) } }

    Box(
        modifier = modifier
            .size(size)
            .clip(ARCADE_ICON_SHAPE)
            .then(
                if (!isDark) Modifier.border(0.33.dp, Color.Black.copy(alpha = 0.08f), ARCADE_ICON_SHAPE)
                else Modifier
            ),
        contentAlignment = Alignment.Center
    ) {
        CrossfadeAsyncImage(
            url = highResUrl,
            contentDescription = name,
            contentScale = ContentScale.Crop,
            filterQuality = FilterQuality.High,
            showShimmer = true,
            targetWidth = size,
            targetHeight = size,
            modifier = Modifier.matchParentSize()
        )
    }
}

/**
 * Theatrical full-bleed 430.dp panoramic Hero stage showcasing the top 3 live
 * diverse-genre games via their real official `16:9` `featureGraphicUrl` (`=w1280-rw`)
 * key art arranged in a studio-lit fanned/layered showcase wall with Palette
 * colored ambient backlight and atmospheric floor mist.
 */
@Composable
fun ArcadePanoramicHeroStage(
    heroBanners: List<ArcadeHeroBanner>,
    modifier: Modifier = Modifier
) {
    val centerBanner = heroBanners.getOrNull(0)
    val leftBanner = heroBanners.getOrNull(1)
    val rightBanner = heroBanners.getOrNull(2)

    val leadColor = rememberStudioColor(
        centerBanner?.bannerUrl ?: centerBanner?.app?.iconUrl,
        Color(0xFF1D4ED8)
    )
    val leftGlow = rememberStudioColor(
        leftBanner?.bannerUrl ?: leftBanner?.app?.iconUrl,
        Color(0xFF7C3AED)
    )
    val rightGlow = rememberStudioColor(
        rightBanner?.bannerUrl ?: rightBanner?.app?.iconUrl,
        Color(0xFF0EA5E9)
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF07080D))
    ) {
        // Soft atmospheric ambient key-art wash (pre-blurred once in Coil pipeline)
        if (centerBanner != null) {
            val heroWidth = LocalConfiguration.current.screenWidthDp.dp
            CrossfadeAsyncImage(
                url = centerBanner.bannerUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.Medium,
                showShimmer = false,
                targetWidth = heroWidth,
                targetHeight = 448.dp,
                blurRadius = 38.dp,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(0.38f)
            )
        }

        // Studio colored stage backlight + subtle reflective stage floor glow
        Canvas(Modifier.fillMaxSize()) {
            // Center focal Palette spotlight behind fanned showcase wall
            drawRect(
                Brush.radialGradient(
                    colors = listOf(
                        leadColor.copy(alpha = 0.56f),
                        leadColor.copy(alpha = 0.18f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.50f, size.height * 0.42f),
                    radius = size.width * 0.72f
                )
            )
            // Flanking left/right ambient stage color spill
            drawRect(
                Brush.radialGradient(
                    colors = listOf(leftGlow.copy(alpha = 0.34f), Color.Transparent),
                    center = Offset(size.width * 0.14f, size.height * 0.46f),
                    radius = size.width * 0.50f
                )
            )
            drawRect(
                Brush.radialGradient(
                    colors = listOf(rightGlow.copy(alpha = 0.34f), Color.Transparent),
                    center = Offset(size.width * 0.86f, size.height * 0.46f),
                    radius = size.width * 0.50f
                )
            )
            // Top bar contrast + lower reflective stage mist
            drawRect(
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to Color(0xBA05060A),
                        0.22f to Color.Transparent,
                        0.58f to Color(0x4405060A),
                        0.82f to Color(0xE6020306),
                        1.0f to Color(0xFF000000)
                    )
                )
            )
        }

        // Fanned panoramic 3-banner 16:9 showcase wall (anchored cleanly below status bar + "Arcade" title,
        // leaving clear breathing room above the bottom "Arcade" lockup)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .padding(top = 102.dp),
            contentAlignment = Alignment.TopCenter
        ) {
            // Left angled flanking banner
            HeroFannedBannerCard(
                banner = leftBanner,
                glowColor = leftGlow,
                cardWidth = 208.dp,
                cornerRadius = 18.dp,
                isCenter = false,
                modifier = Modifier.graphicsLayer {
                    translationX = -112.dp.toPx()
                    translationY = 16.dp.toPx()
                    rotationZ = -9.5f
                    scaleX = 0.88f
                    scaleY = 0.88f
                    alpha = 0.88f
                }
            )

            // Right angled flanking banner
            HeroFannedBannerCard(
                banner = rightBanner,
                glowColor = rightGlow,
                cardWidth = 208.dp,
                cornerRadius = 18.dp,
                isCenter = false,
                modifier = Modifier.graphicsLayer {
                    translationX = 112.dp.toPx()
                    translationY = 16.dp.toPx()
                    rotationZ = 9.5f
                    scaleX = 0.88f
                    scaleY = 0.88f
                    alpha = 0.88f
                }
            )

            // Center elevated hero spotlight banner with luminous rim
            HeroFannedBannerCard(
                banner = centerBanner,
                glowColor = leadColor,
                cardWidth = 268.dp,
                cornerRadius = 20.dp,
                isCenter = true,
                modifier = Modifier.graphicsLayer {
                    translationY = 0f
                }
            )
        }

        // Smooth stage mist overlay blending bottom edges of fanned banners into the dark floor
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to Color.Transparent,
                            0.36f to Color(0xB804050A),
                            0.74f to Color(0xF2000000),
                            1.0f to Color(0xFF000000)
                        )
                    )
                )
                .padding(top = 218.dp)
        )
    }
}

@Composable
private fun HeroFannedBannerCard(
    banner: ArcadeHeroBanner?,
    glowColor: Color,
    cardWidth: Dp,
    cornerRadius: Dp,
    isCenter: Boolean,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .width(cardWidth)
            .aspectRatio(16f / 9f)
            .shadow(
                elevation = if (isCenter) 26.dp else 14.dp,
                shape = shape,
                ambientColor = glowColor.copy(alpha = if (isCenter) 0.80f else 0.45f),
                spotColor = glowColor.copy(alpha = if (isCenter) 0.85f else 0.45f)
            )
            .clip(shape)
            .background(Color(0xFF141824))
            .border(
                width = if (isCenter) 0.8.dp else 0.5.dp,
                brush = Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = if (isCenter) 0.34f else 0.16f),
                        Color.White.copy(alpha = 0.04f)
                    )
                ),
                shape = shape
            )
    ) {
        if (banner != null) {
            CrossfadeAsyncImage(
                url = banner.bannerUrl,
                contentDescription = banner.app.name,
                contentScale = ContentScale.Crop,
                alignment = Alignment.Center,
                filterQuality = FilterQuality.High,
                showShimmer = true,
                targetWidth = cardWidth,
                targetHeight = cardWidth * (9f / 16f),
                modifier = Modifier.fillMaxSize()
            )
        } else {
            IosShimmerBox(modifier = Modifier.fillMaxSize(), shape = shape)
        }
        if (!isCenter) {
            // Soft stage depth dim on flanking cards so center spotlight commands focus
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.28f))
            )
        }
    }
}

/**
 * Full-bleed verified editorial artwork backdrop backed by extracted
 * saturated studio gradients. Never stretches a `1:1` icon into a wide frame.
 */
@Composable
fun ArcadeRealArtworkBackdrop(
    artworkUrl: String?,
    iconUrl: String?,
    fallbackGradient: List<Color> = listOf(Color(0xFF142240), Color(0xFF0A0F1D)),
    modifier: Modifier = Modifier,
    targetWidth: Dp = 360.dp,
    targetHeight: Dp = 240.dp,
    alignment: Alignment = Alignment.Center
) {
    val cleanArt = remember(artworkUrl, iconUrl) {
        artworkUrl
            ?.takeIf { it.isNotBlank() && !samePlayAsset(it, iconUrl) }
            ?.let { upgradePlayImageUrl(it, 1280) }
    }
    val studio = rememberStudioColor(cleanArt ?: iconUrl, fallbackGradient.first())
    val fallbackBrush = remember(studio) {
        Brush.linearGradient(
            listOf(
                lerp(studio, Color.White, 0.08f),
                lerp(studio, Color(0xFF090D18), 0.48f)
            )
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(fallbackBrush)
    ) {
        if (!cleanArt.isNullOrBlank()) {
            CrossfadeAsyncImage(
                url = cleanArt,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = alignment,
                filterQuality = FilterQuality.High,
                showShimmer = true,
                targetWidth = targetWidth,
                targetHeight = targetHeight,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

/**
 * Jewel-like studio backdrop for "Game of the Day": renders the daily #1 game's
 * verified `featureGraphicUrl` as a richly lit, softly blurred (`18.dp`)
 * atmospheric backdrop tinted with its Palette vibrant/dark-vibrant gradient
 * plus a subtle radial spotlight behind the focal icon.
 */
@Composable
fun ArcadeGameOfTheDayBackdrop(
    app: AppInfo,
    featureGraphicUrl: String?,
    modifier: Modifier = Modifier
) {
    val cleanBanner = remember(featureGraphicUrl, app.featureGraphicUrl, app.iconUrl) {
        (featureGraphicUrl ?: app.featureGraphicUrl)
            ?.takeIf { it.isNotBlank() && !samePlayAsset(it, app.iconUrl) }
            ?.let { upgradePlayImageUrl(it, 1280) }
    }
    val cardWidthDp = (LocalConfiguration.current.screenWidthDp - 32).coerceAtLeast(240).dp
    val vibrant = rememberStudioColor(cleanBanner ?: app.iconUrl, Color(0xFF1E4AD8))
    val deepTone = remember(vibrant) { lerp(vibrant, Color(0xFF070A16), 0.68f) }
    val warmHighlight = remember(vibrant) { lerp(vibrant, Color.White, 0.24f) }
    val baseGradient = remember(vibrant, deepTone) {
        Brush.linearGradient(
            listOf(lerp(vibrant, Color(0xFF10182E), 0.25f), deepTone)
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(baseGradient)
    ) {
        // Softly blurred official featureGraphicUrl studio backdrop (pre-blurred once in Coil pipeline)
        if (!cleanBanner.isNullOrBlank()) {
            CrossfadeAsyncImage(
                url = cleanBanner,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.Center,
                filterQuality = FilterQuality.Medium,
                showShimmer = false,
                targetWidth = cardWidthDp,
                targetHeight = 300.dp,
                blurRadius = 18.dp,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(0.76f)
            )
        }

        // Rich Palette vibrant-to-dark studio glaze + focal radial spotlight
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(
                brush = Brush.linearGradient(
                    colorStops = arrayOf(
                        0.0f to vibrant.copy(alpha = 0.42f),
                        0.48f to deepTone.copy(alpha = 0.56f),
                        1.0f to Color(0xE605070E)
                    ),
                    start = Offset(0f, 0f),
                    end = Offset(size.width * 0.80f, size.height)
                )
            )
            // Subtle focal radial spotlight behind the floating 88.dp icon
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        warmHighlight.copy(alpha = 0.36f),
                        vibrant.copy(alpha = 0.14f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.26f, size.height * 0.54f),
                    radius = size.width * 0.56f
                ),
                radius = size.width * 0.56f,
                center = Offset(size.width * 0.26f, size.height * 0.54f)
            )
            // Top contrast wash behind "GAME OF THE DAY" eyebrow & title
            drawRect(
                brush = Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to Color.Black.copy(alpha = 0.42f),
                        0.32f to Color.Transparent,
                        0.68f to Color.Black.copy(alpha = 0.28f),
                        1.0f to Color.Black.copy(alpha = 0.68f)
                    )
                )
            )
        }
    }
}

@DrawableRes
fun arcadeCategory25DDrawable(category: String): Int = when {
    category.contains("action", ignoreCase = true) -> R.drawable.cat_25d_action
    category.contains("strategy", ignoreCase = true) -> R.drawable.cat_25d_strategy
    category.contains("card", ignoreCase = true) -> R.drawable.cat_25d_card
    category.contains("puzzle", ignoreCase = true) -> R.drawable.cat_25d_puzzle
    category.contains("sport", ignoreCase = true) -> R.drawable.cat_25d_sports
    category.contains("casual", ignoreCase = true) -> R.drawable.cat_25d_casual
    category.contains("adventure", ignoreCase = true) -> R.drawable.cat_25d_adventure
    else -> R.drawable.cat_25d_family
}

/**
 * Rich, glossy multi-color 2.5D/3D category illustration asset for the `2×2`
 * `Categories` tiles (`72.dp`–`78.dp`), slightly angled with soft ambient glow.
 */
@Composable
fun ArcadeCategory25DIllustration(
    category: String,
    rotationDeg: Float = 0f,
    modifier: Modifier = Modifier
) {
    val drawableRes = remember(category) { arcadeCategory25DDrawable(category) }
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        // Subtle warm studio radial glow behind the 2.5D object
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.28f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.5f, size.height * 0.5f),
                    radius = size.minDimension * 0.56f
                ),
                radius = size.minDimension * 0.56f,
                center = Offset(size.width * 0.5f, size.height * 0.5f)
            )
        }
        Image(
            painter = painterResource(id = drawableRes),
            contentDescription = "$category illustration",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { rotationZ = rotationDeg }
        )
    }
}
