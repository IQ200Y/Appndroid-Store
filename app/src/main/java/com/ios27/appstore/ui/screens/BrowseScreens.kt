package com.ios27.appstore.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.EditorialStory
import com.ios27.appstore.data.model.editorialEyebrow
import com.ios27.appstore.data.repository.AppRepository
import com.ios27.appstore.ui.components.CategoryPills
import com.ios27.appstore.ui.components.EditorialShelfSection
import com.ios27.appstore.ui.components.HeroCard
import com.ios27.appstore.ui.components.IosCategorySkeletonRows
import com.ios27.appstore.ui.components.RankedAppRow
import com.ios27.appstore.ui.components.SectionHeader
import com.ios27.appstore.ui.components.ShelfSpecs
import com.ios27.appstore.ui.components.rememberEditorialShelves
import com.ios27.appstore.ui.components.rememberPagedFeed
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

private val BROWSE_CATEGORIES = listOf(
    "All", "Action", "Adventure", "Puzzle", "Strategy",
    "Productivity", "Tools", "Social", "Graphics", "Education", "Entertainment"
)

@Composable
fun GamesScreen(
    repository: AppRepository,
    catalogSize: Int = 0,
    onOpenApp: (AppInfo) -> Unit,
    onOpenAccount: () -> Unit,
    onOpenShelf: (String) -> Unit = {},
    @Suppress("UNUSED_PARAMETER") onOpenStory: (EditorialStory) -> Unit = {},
    isTabActive: Boolean = true,
    listState: androidx.compose.foundation.lazy.LazyListState = androidx.compose.foundation.lazy.rememberLazyListState()
) = GamesScreenContent(
    repository = repository,
    catalogSize = catalogSize,
    onOpenApp = onOpenApp,
    onOpenAccount = onOpenAccount,
    onOpenShelf = onOpenShelf,
    isTabActive = isTabActive,
    listState = listState
)

@Composable
fun ArcadeScreen(
    repository: AppRepository,
    catalogSize: Int = 0,
    onOpenApp: (AppInfo) -> Unit,
    onOpenAccount: () -> Unit,
    onOpenShelf: (String) -> Unit = {},
    onOpenStory: (EditorialStory) -> Unit = {},
    isTabActive: Boolean = true,
    listState: androidx.compose.foundation.lazy.LazyListState = androidx.compose.foundation.lazy.rememberLazyListState()
) = ArcadeScreenContent(
    repository = repository,
    catalogSize = catalogSize,
    onOpenApp = onOpenApp,
    onOpenAccount = onOpenAccount,
    onOpenShelf = onOpenShelf,
    onOpenStory = onOpenStory,
    isTabActive = isTabActive,
    listState = listState
)

@Composable
fun AppsScreen(
    repository: AppRepository,
    catalogSize: Int = 0,
    onOpenApp: (AppInfo) -> Unit,
    onOpenAccount: () -> Unit,
    onOpenShelf: (String) -> Unit = {},
    @Suppress("UNUSED_PARAMETER") onOpenStory: (EditorialStory) -> Unit = {},
    isTabActive: Boolean = true,
    listState: androidx.compose.foundation.lazy.LazyListState = androidx.compose.foundation.lazy.rememberLazyListState()
) = AppsScreenContent(
    repository = repository,
    catalogSize = catalogSize,
    onOpenApp = onOpenApp,
    onOpenAccount = onOpenAccount,
    onOpenShelf = onOpenShelf,
    isTabActive = isTabActive,
    listState = listState
)

/**
 * Shared implementation for Games/Apps. Curated editorial shelves come
 * from distinct real Play feeds and are deduplicated across the same screen.
 */
@Composable
private fun BrowseScreen(
    repository: AppRepository,
    catalogSize: Int,
    games: Boolean,
    title: String,
    onOpenApp: (AppInfo) -> Unit,
    onOpenAccount: () -> Unit,
    onOpenShelf: (String) -> Unit,
    onOpenStory: (EditorialStory) -> Unit,
    isTabActive: Boolean = true
) {
    var selected by remember { mutableStateOf("All") }
    val feedKey = when {
        selected != "All" -> "category:${if (games) "GAME" else "APPLICATION"}:$selected"
        games -> "top_free_games"
        else -> "top_free"
    }
    val paged = rememberPagedFeed(repository, feedKey)
    val shelfSpecs = when (title) {
        "Games" -> ShelfSpecs.GAMES
        "Apps" -> ShelfSpecs.APPS
        else -> ShelfSpecs.GAMES
    }
    val shelves = rememberEditorialShelves(repository, shelfSpecs)
    val listState = rememberLazyListState()
    val screenHaze = rememberHazeState()

    val collapseProgress: () -> Float = remember(listState) {
        {
            ((listState.firstVisibleItemScrollOffset + listState.firstVisibleItemIndex * 180) / 420f)
                .coerceIn(0f, 1f)
        }
    }
    val showStickyHeader by remember(listState) {
        derivedStateOf {
            ((listState.firstVisibleItemScrollOffset + listState.firstVisibleItemIndex * 180) / 420f) > 0.1f
        }
    }

    // A single editorial hero per tab, with a contextual eyebrow.
    val hero = remember(paged.apps) { paged.apps.firstOrNull() }
    val heroStory = remember(hero) {
        hero?.let { app ->
            EditorialStory(
                id = "browse-${title.lowercase()}-${app.packageName}",
                label = "FEATURED",
                eyebrow = editorialEyebrow(
                    if (games) "GAME OF THE DAY" else "APP OF THE DAY", app, 0
                ),
                title = app.name,
                subtitle = app.summary.ifBlank { app.developer },
                backgroundImageUrl = app.featuredImageUrl ?: app.screenshots.firstOrNull(),
                app = app,
                body = app.description,
                relatedApps = emptyList()
            )
        }
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (isTabActive && LocalLiquidGlassConfig.current.cardsAndToolbarsBlurEnabled) {
                        Modifier.hazeSource(screenHaze)
                    } else {
                        Modifier
                    }
                ),
            contentPadding = PaddingValues(bottom = 110.dp)
        ) {
            item(key = "browse-header") {
                CollapsibleTitleHeader(title, null, collapseProgress, onOpenAccount)
                Spacer(Modifier.height(16.dp))
                CategoryPills(
                    categories = BROWSE_CATEGORIES,
                    selected = selected,
                    onSelect = { selected = it }
                )
                Spacer(Modifier.height(22.dp))
            }

            if (heroStory != null) {
                item {
                    SectionHeader(title = "Featured")
                    Spacer(Modifier.height(8.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        item {
                            Box(Modifier.width(320.dp)) {
                                HeroCard(
                                    story = heroStory,
                                    onClick = { onOpenStory(heroStory) }
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(22.dp))
                }
            }

            shelves.forEach { shelf ->
                item(key = "shelf-${shelf.feedKey}", contentType = "editorial-shelf") {
                    EditorialShelfSection(
                        shelf = shelf,
                        onAppClick = onOpenApp,
                        onSeeAll = onOpenShelf
                    )
                }
            }

            item(key = "browse-top-free-header", contentType = "section-header") {
                SectionHeader(
                    title = if (games) "Top Free Games" else "Top Free Apps",
                    actionLabel = "See All",
                    onAction = { onOpenShelf(feedKey) }
                )
            }

            items(
                items = paged.apps,
                key = { it.packageName },
                contentType = { "ranked-row" }
            ) { app ->
                RankedAppRow(rank = app.chartRank.coerceAtLeast(1), app = app, onAppClick = onOpenApp)
                Spacer(Modifier.height(2.dp))
            }

            item {
                if (paged.nextPageToken != null && isTabActive) {
                    LaunchedEffect(paged.apps.size) { paged.loadMore() }
                    IosCategorySkeletonRows(count = 2)
                } else if (paged.apps.isEmpty() && !paged.loading) {
                    EmptyState("No apps found in this category.")
                }
            }
        }

        if (isTabActive && showStickyHeader) {
            GlassStickyHeader(title = title, progress = collapseProgress, hazeState = screenHaze)
        }
    }
}
