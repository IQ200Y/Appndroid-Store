package com.ios27.appstore.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ios27.appstore.R
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.settings.CategoryLocalizer
import com.ios27.appstore.ui.shaders.squircle
import com.ios27.appstore.ui.theme.AppTypography

/** Apple's chart ink: a 0.5.dp hairline that starts beneath the text column. */
val AppleDividerColor: Color = Color(0xFFC6C6C8).copy(alpha = 0.55f)
const val APPLE_DIVIDER_START_DP = 74f

/** Draws an indented hairline at the bottom of a 56.dp-icon app row. */
internal fun Modifier.appleRowDivider(show: Boolean = true): Modifier = if (!show) this else this.drawBehind {
    drawLine(
        color = AppleDividerColor,
        start = Offset(APPLE_DIVIDER_START_DP.dp.toPx(), size.height),
        end = Offset(size.width, size.height),
        strokeWidth = 0.5.dp.toPx()
    )
}

/**
 * Authentic App Store ranked chart: a header followed by a horizontally
 * snapping grid with three rows. Each cell is a full Apple chart row — a
 * 56.dp squircle icon, bold rank, two-line title, single-line subtitle and a
 * flat gray GET pill — separated by an indented 0.5.dp hairline.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChartRow(
    title: String,
    apps: List<AppInfo>,
    onAppClick: (AppInfo) -> Unit,
    onSeeAll: (() -> Unit)? = null
) {
    Column {
        SectionHeader(
            title = title,
            actionLabel = stringResource(R.string.common_see_all),
            onAction = onSeeAll ?: {}
        )
        if (apps.isNotEmpty()) {
            val gridState = rememberLazyGridState()
            LazyHorizontalGrid(
                rows = GridCells.Fixed(3),
                modifier = Modifier.height(288.dp),
                state = gridState,
                flingBehavior = rememberSnapFlingBehavior(lazyGridState = gridState),
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(0.dp)
            ) {
                itemsIndexed(
                    items = apps.take(18),
                    key = { _, app -> app.packageName },
                    contentType = { _, _ -> "chart-row" }
                ) { index, app ->
                    RankedAppRow(rank = index + 1, app = app, onAppClick = onAppClick)
                }
            }
        }
    }
}

/** One classic Apple chart row. [showDivider] hides the last row's hairline. */
@Composable
fun RankedAppRow(
    rank: Int,
    app: AppInfo,
    onAppClick: (AppInfo) -> Unit,
    showDivider: Boolean = true,
    enableSharedTransition: Boolean = true
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .appContextClickable(app = app) { onAppClick(app) }
            // Symmetric 16.dp margins: the 56.dp icon never touches the edge.
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .appleRowDivider(showDivider),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 56.dp squircle icon with a 14.dp continuous corner.
        Box(
            Modifier
                .size(56.dp)
                .clip(squircle(14.dp))
                .then(
                    if (enableSharedTransition) Modifier.sharedAppElement(SharedKeys.appIcon(app.packageName))
                    else Modifier
                )
        ) {
            SquircleAppIcon(url = app.iconUrl, name = app.name, size = 56.dp)
        }
        Spacer(Modifier.width(12.dp))

        // Bold rank + two-line title + single-line subtitle.
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = rank.toString(),
                    style = AppTypography.headline,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = app.name,
                    style = AppTypography.subheadline,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .then(
                            if (enableSharedTransition) Modifier.sharedAppElement(SharedKeys.appTitle(app.packageName))
                            else Modifier
                        )
                )
            }
            Spacer(Modifier.height(2.dp))
            val fallbackCat = CategoryLocalizer.categoryStringResOrNull(app.category)
                ?.let { stringResource(it) }
                ?: displayCategory(app.category)
            Text(
                text = app.summary.ifBlank { fallbackCat },
                style = AppTypography.footnote,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(8.dp))

        Box(
            if (enableSharedTransition) Modifier.sharedAppElement(SharedKeys.appGet(app.packageName))
            else Modifier
        ) {
            GetButton(app = app)
        }
    }
}
