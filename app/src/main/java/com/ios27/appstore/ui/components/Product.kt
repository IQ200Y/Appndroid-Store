package com.ios27.appstore.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.AppReview
import com.ios27.appstore.data.model.upgradePlayImageUrl
import com.ios27.appstore.ui.shaders.GlassVariant
import com.ios27.appstore.ui.shaders.contentSurface
import com.ios27.appstore.ui.theme.AppTypography
import kotlin.math.roundToInt

private val PRODUCT_CARD_SHAPE = RoundedCornerShape(16.dp)
private val PRODUCT_BADGE_SHAPE = RoundedCornerShape(18.dp)
private val PRODUCT_LIST_CARD_SHAPE = RoundedCornerShape(14.dp)
private val PRODUCT_BAR_SHAPE = RoundedCornerShape(4.dp)
private val PRODUCT_PORTRAIT_SHOT_SHAPE = RoundedCornerShape(18.dp)

/* -------------------------------------------------------------------------- */
/* Shared product-page primitives                                              */
/* -------------------------------------------------------------------------- */

/** Section label used inside product sub-sections. Accent is reserved for actions. */
@Composable
private fun SectionHeading(text: String) {
    Text(
        text = text,
        style = AppTypography.headline,
        color = MaterialTheme.colorScheme.onSurface
    )
}

/**
 * A single, honest line of supporting copy on a glass card. Used by the
 * unavailable-reviews and unavailable-ratings states so they read as deliberate
 * empty states rather than missing data.
 */
@Composable
private fun EmptyStateCard(title: String, detail: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(PRODUCT_CARD_SHAPE)
            .contentSurface(cornerRadius = 16.dp)
            .padding(horizontal = 16.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(PRODUCT_BADGE_SHAPE)
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)),
            contentAlignment = Alignment.Center
        ) {
            StarGlyph(
                modifier = Modifier.width(18.dp).height(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = title,
            style = AppTypography.headline,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = detail,
            style = AppTypography.footnote,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

/* -------------------------------------------------------------------------- */
/* MetricsBar                                                                 */
/* -------------------------------------------------------------------------- */

/** One compact metric. [showStar] renders a star ahead of a real rating value. */
private data class Metric(val value: String, val label: String, val showStar: Boolean = false)

@Composable
fun MetricsBar(app: AppInfo) {
    // Assemble only cells backed by real data. Missing size / version / rank
    // values are omitted entirely rather than rendered as "0 MB" / "—".
    val metrics = buildList {
        if (app.hasRealRatings || app.rating > 0f) {
            add(
                Metric(
                    value = String.format("%.1f", app.rating.coerceIn(0f, 5f)),
                    // A real rating is never labelled "Not rated": show its count when
                    // the source published one, otherwise just call it what it is.
                    label = if (app.ratingCount > 0L) {
                        "${formatCount(app.ratingCount)} ratings"
                    } else {
                        "Rating"
                    },
                    showStar = true
                )
            )
        }
        if (app.downloadCount > 0L) {
            add(Metric(value = formatCount(app.downloadCount), label = "Downloads"))
        }
        // Age is rendered once, in the detail metadata strip — no duplicate here.
        if (app.chartRank > 0) add(Metric(value = "#${app.chartRank}", label = "Chart"))
        if (app.languages.isNotBlank()) add(Metric(value = app.languages, label = "Languages"))
        // Size is shown once, in the detail metadata strip — no duplicate here.
    }
    if (metrics.isEmpty()) return

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        metrics.forEach { metric ->
            MetricCell(metric = metric)
        }
    }
}

@Composable
private fun MetricCell(metric: Metric) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (metric.showStar) {
                StarGlyph(
                    modifier = Modifier.width(12.dp).height(12.dp),
                    tint = ComponentTokens.Star
                )
                Spacer(Modifier.width(4.dp))
            }
            Text(
                text = metric.value,
                color = MaterialTheme.colorScheme.onSurface,
                style = AppTypography.tabularFigures.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    textAlign = TextAlign.Center
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = metric.label,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = AppTypography.caption2,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

/* -------------------------------------------------------------------------- */
/* ScreenshotCarousel                                                         */
/* -------------------------------------------------------------------------- */

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ScreenshotCarousel(screenshots: List<String>) {
    if (screenshots.isEmpty()) return

    val context = LocalContext.current
    val density = LocalDensity.current
    val widthPx = with(density) { 360.dp.roundToPx() }.coerceAtLeast(1)
    val heightPx = with(density) { 300.dp.roundToPx() }.coerceAtLeast(1)
    val listState = rememberLazyListState()
    val snapping = rememberSnapFlingBehavior(lazyListState = listState)

    LazyRow(
        state = listState,
        flingBehavior = snapping,
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        itemsIndexed(
            items = screenshots,
            key = { idx, url -> "$idx|$url" },
            contentType = { _, _ -> "product-screenshot" }
        ) { index, rawUrl ->
            val url = remember(rawUrl) { upgradePlayImageUrl(rawUrl, 1280) }
            val request = remember(context, url, widthPx, heightPx) {
                ImageRequest.Builder(context)
                    .data(url)
                    .size(widthPx, heightPx)
                    .precision(Precision.INEXACT)
                    .scale(Scale.FILL)
                    .build()
            }
            val painter = rememberAsyncImagePainter(model = request)
            // Detect the real orientation from the loaded bitmap. Landscape
            // screenshots (e.g. PUBG Mobile) get a wide 16:9 frame; portrait
            // screenshots get a tall 9:19.5 frame. Nothing is cropped.
            val isLandscape = when (val state = painter.state) {
                is AsyncImagePainter.State.Success ->
                    state.painter.intrinsicSize.width > state.painter.intrinsicSize.height
                else -> false
            }
            val frameHeight = if (isLandscape) 200.dp else 300.dp
            val frameRatio = if (isLandscape) 16f / 9f else 9f / 19.5f
            val frameShape = if (isLandscape) PRODUCT_CARD_SHAPE else PRODUCT_PORTRAIT_SHOT_SHAPE
            Box(
                modifier = Modifier
                    .height(frameHeight)
                    .aspectRatio(frameRatio)
                    .clip(frameShape)
                    .background(ComponentTokens.placeholderFor(url))
            ) {
                Image(
                    painter = painter,
                    contentDescription = "Screenshot ${index + 1}",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

/* -------------------------------------------------------------------------- */
/* RatingsSection                                                             */
/* -------------------------------------------------------------------------- */

@Composable
fun RatingsSection(app: AppInfo) {
    // A real rating is shown whenever the source supplied one. The five-bar histogram
    // is an extra, optional breakdown: the anonymous Play API returns an average and a
    // rating count but no per-star distribution, so in that case the section must show
    // the honest rating summary without an empty / invented chart.
    val hasRating = app.hasRealRatings && app.rating > 0f
    val histogram = app.ratingHistogram.take(5)
    val hasHistogram = histogram.isNotEmpty() && histogram.any { it > 0 }

    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        if (hasRating) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = String.format("%.1f", app.rating.coerceIn(0f, 5f)),
                    color = MaterialTheme.colorScheme.onSurface,
                    style = AppTypography.largeTitle.copy(fontSize = 52.sp, lineHeight = 56.sp)
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.padding(bottom = 8.dp)) {
                    val filled = app.rating.roundToInt().coerceIn(0, 5)
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        repeat(5) { i ->
                            StarGlyph(
                                modifier = Modifier.width(14.dp).height(14.dp),
                                tint = if (i < filled) ComponentTokens.Star
                                else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    val countLabel = if (app.ratingCount > 0L) {
                        "${formatCount(app.ratingCount)} ratings"
                    } else {
                        "User ratings"
                    }
                    Text(text = countLabel, style = AppTypography.footnote,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            // Only draw the distribution when the source actually published one.
            if (hasHistogram) {
                Spacer(Modifier.height(16.dp))
                val peak = histogram.maxOrNull()?.coerceAtLeast(1) ?: 1
                histogram.forEachIndexed { index, count ->
                    DistributionBar(stars = 5 - index, count = count, peak = peak)
                    if (index < histogram.size - 1) Spacer(Modifier.height(6.dp))
                }
            }
        } else {
            EmptyStateCard(
                title = "Ratings aren't available",
                detail = "This app's source does not publish user ratings."
            )
        }

        // Honest, source-backed metadata is shown regardless of rating presence.
        Spacer(Modifier.height(16.dp))
        RepositoryMetadata(app)

        // Real reviews only. When no text reviews exist the whole section is
        // omitted — no empty placeholder box is ever shown.
        if (app.reviews.isNotEmpty()) {
            Spacer(Modifier.height(24.dp))
            SectionHeading(text = "Ratings & Reviews")
            Spacer(Modifier.height(12.dp))
            app.reviews.forEachIndexed { index, review ->
                ReviewCard(review = review)
                if (index < app.reviews.size - 1) Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun RepositoryMetadata(app: AppInfo) {
    val rows = buildList {
        if (app.githubStars > 0L) add("GitHub stars" to formatCount(app.githubStars))
        if (app.githubForks > 0L) add("GitHub forks" to formatCount(app.githubForks))
        if (app.downloadCount > 0L) add("Verified downloads" to formatCount(app.downloadCount))
        if (app.versionName.isNotBlank()) add("Latest release" to app.versionName)
    }
    if (rows.isNotEmpty()) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(PRODUCT_LIST_CARD_SHAPE)
                .contentSurface(cornerRadius = 14.dp)
                .padding(horizontal = 16.dp)
        ) {
            rows.forEachIndexed { index, (label, value) ->
                if (index > 0) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f))
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = label,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = AppTypography.footnote,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = value,
                        color = MaterialTheme.colorScheme.onSurface,
                        style = AppTypography.subheadline,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
    if (app.metadataSource.isNotBlank()) {
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Metadata source: ${app.metadataSource}",
            style = AppTypography.caption2,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun DistributionBar(stars: Int, count: Int, peak: Int) {
    val fraction = if (peak > 0) (count.toFloat() / peak.toFloat()).coerceIn(0f, 1f) else 0f
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = stars.toString(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = AppTypography.footnote,
            modifier = Modifier.width(14.dp),
            textAlign = TextAlign.End
        )
        Spacer(Modifier.width(4.dp))
        StarGlyph(Modifier.width(12.dp).height(12.dp), ComponentTokens.Star)
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier
                .weight(1f)
                .height(8.dp)
                .clip(PRODUCT_BAR_SHAPE)
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f))
        ) {
            Box(
                Modifier
                    .fillMaxWidth(fraction)
                    .fillMaxHeight()
                    .clip(PRODUCT_BAR_SHAPE)
                    .background(ComponentTokens.Star)
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = formatCount(count.toLong()),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = AppTypography.footnote,
            modifier = Modifier.width(40.dp),
            textAlign = TextAlign.End
        )
    }
}

@Composable
private fun ReviewCard(review: AppReview) {
    Column(
        Modifier
            .fillMaxWidth()
            .contentSurface(cornerRadius = 14.dp)
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = review.author.ifBlank { "Reviewer" },
                color = MaterialTheme.colorScheme.onSurface,
                style = AppTypography.subheadline,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            if (review.date.isNotBlank()) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = review.date,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = AppTypography.caption2
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            val filled = review.rating.coerceIn(0f, 5f).roundToInt()
            repeat(5) { i ->
                StarGlyph(
                    modifier = Modifier.width(14.dp).height(14.dp),
                    tint = if (i < filled) ComponentTokens.Star
                    else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)
                )
            }
        }
        if (review.body.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = review.body,
                color = MaterialTheme.colorScheme.onSurface,
                style = AppTypography.footnote
            )
        }
        if (review.source.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = review.source,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = AppTypography.caption2
            )
        }
    }
}

/* -------------------------------------------------------------------------- */
/* InfoTable                                                                  */
/* -------------------------------------------------------------------------- */

@Composable
fun InfoTable(app: AppInfo) {
    // Only rows with a real value are emitted, so unavailable size / version /
    // permissions never render as "0 MB" or an empty string.
    val rows = buildList {
        add("Provider" to app.developer.ifBlank { app.source.ifBlank { "Unknown" } })
        if (app.versionName.isNotBlank()) add("Version" to app.versionName)
        if (app.sizeBytes > 0L) add("Size" to formatBytes(app.sizeBytes))
        if (app.category.isNotBlank()) add("Category" to app.category)
        add("Compatibility" to "Works on Android 17 / One UI 9")
        if (app.languages.isNotBlank()) add("Languages" to app.languages)
        if (app.permissions.isNotEmpty()) {
            add("Permissions" to app.permissions.joinToString(", "))
        }
        val sourceLabel = app.metadataSource.ifBlank { app.source }
        if (sourceLabel.isNotBlank()) add("Source" to sourceLabel)
    }
    if (rows.isEmpty()) return

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .clip(PRODUCT_CARD_SHAPE)
            .contentSurface(cornerRadius = 16.dp)
            .padding(horizontal = 16.dp)
    ) {
        rows.forEachIndexed { index, (label, value) ->
            InfoRow(
                label = label,
                value = value,
                first = index == 0,
                last = index == rows.lastIndex
            )
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String, first: Boolean = false, last: Boolean = false) {
    Column {
        if (!first) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f))
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = AppTypography.subheadline,
                modifier = Modifier.width(110.dp)
            )
            Text(
                text = value,
                color = MaterialTheme.colorScheme.onSurface,
                style = AppTypography.subheadline,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(1f)
            )
        }
        if (last) Spacer(Modifier.height(0.dp))
    }
}
