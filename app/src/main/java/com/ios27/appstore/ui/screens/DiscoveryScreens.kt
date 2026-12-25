@file:Suppress("unused")

package com.ios27.appstore.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.ios27.appstore.R
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.BrowsePage
import com.ios27.appstore.data.network.NetworkMonitor
import com.ios27.appstore.data.repository.AppRepository
import com.ios27.appstore.data.repository.ArcadeResolvedShelfCache
import com.ios27.appstore.data.repository.GamesResolvedShelfCache
import com.ios27.appstore.data.repository.PlayAppRepository
import com.ios27.appstore.data.repository.ShelfPaginationCoordinator
import com.ios27.appstore.data.repository.ShelfPaginationState
import com.ios27.appstore.data.repository.ShelfRelevanceFilter
import com.ios27.appstore.ui.components.IosCategoryListScreen
import com.ios27.appstore.ui.components.ShelfSpecs
import com.ios27.appstore.ui.components.rememberPagedFeed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val DEVELOPER_TIMEOUT_MS = 12_000L
private const val SHELF_PAGE_TIMEOUT_MS = 12_000L

/** Full "See All" / category / chart drill-down backed by the unified Liquid Glass list screen. */
@Composable
fun ShelfScreen(
    feedKey: String,
    repository: AppRepository,
    onOpenApp: (AppInfo) -> Unit,
    onBack: () -> Unit
) {
    val cachedGamesShelf = remember(feedKey) {
        GamesResolvedShelfCache.getByFeedKey(feedKey)
    }
    if (cachedGamesShelf != null) {
        CachedEditorialShelfScreen(
            feedKey = feedKey,
            title = cachedGamesShelf.title,
            initialApps = cachedGamesShelf.apps,
            isGamesOrArcade = true,
            repository = repository,
            onOpenApp = onOpenApp,
            onBack = onBack
        )
        return
    }
    val cachedArcadeShelf = remember(feedKey) {
        ArcadeResolvedShelfCache.getByFeedKey(feedKey)
    }
    if (cachedArcadeShelf != null) {
        CachedEditorialShelfScreen(
            feedKey = feedKey,
            title = cachedArcadeShelf.title,
            initialApps = cachedArcadeShelf.apps,
            isGamesOrArcade = true,
            repository = repository,
            onOpenApp = onOpenApp,
            onBack = onBack
        )
        return
    }
    val paged = rememberPagedFeed(repository, feedKey)
    val resolvedTitle = if (feedKey.startsWith("similar:", ignoreCase = true)) {
        stringResource(R.string.detail_you_might_also_like)
    } else {
        ShelfSpecs.localizedTitleFor(feedKey)
    }
    IosCategoryListScreen(
        title = resolvedTitle,
        apps = paged.apps,
        isLoading = paged.loading,
        isRanked = ShelfSpecs.isRankedFeed(feedKey),
        hasMore = paged.hasMore,
        isLoadingMore = paged.isLoadingMore,
        loadMoreError = paged.loadMoreError,
        emptyMessage = stringResource(R.string.search_no_apps_category),
        isTabActive = true,
        onLoadMore = paged.loadMore,
        onRetry = paged.retry,
        onRetryLoadMore = paged.retryLoadMore,
        onBack = onBack,
        onOpenApp = onOpenApp
    )
}

/**
 * Hydrates a cached Apple Games / Arcade shelf instantaneously at `0ms` and paginates
 * smoothly through Seed-Anchored Google Play `"Similar games"` clusters strictly gated
 * by [ShelfRelevanceFilter].
 */
@Composable
private fun CachedEditorialShelfScreen(
    feedKey: String,
    title: String,
    initialApps: List<AppInfo>,
    isGamesOrArcade: Boolean,
    repository: AppRepository,
    onOpenApp: (AppInfo) -> Unit,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val coordinator = remember(feedKey, title, isGamesOrArcade) {
        val spec = ShelfRelevanceFilter.buildSpec(
            feedKey = feedKey,
            shelfTitle = title,
            isGamesOrArcade = isGamesOrArcade,
            seedApps = initialApps
        )
        ShelfPaginationCoordinator(spec)
    }
    var state by remember(feedKey) {
        mutableStateOf(
            coordinator.seedInitial(
                initialApps = initialApps,
                initialNextPlayToken = null,
                hasPendingAppleItems = false
            )
        )
    }
    var loadMoreJob by remember(feedKey) { mutableStateOf<Job?>(null) }

    fun loadMore() {
        val cur = state
        if (cur.isLoadingMore || !cur.hasMore) return
        if (!NetworkMonitor.isOnline.value) {
            state = cur.copy(isLoadingMore = false, loadMoreError = true)
            return
        }
        state = cur.copy(isLoadingMore = true, loadMoreError = false)
        loadMoreJob?.cancel()
        loadMoreJob = scope.launch {
            val playRepo = repository as? PlayAppRepository
            val next = try {
                coordinator.loadNextPage(
                    current = state,
                    fetchPlayPage = { BrowsePage() },
                    fetchSimilarForSeed = { seedPkg ->
                        withTimeoutOrNull(SHELF_PAGE_TIMEOUT_MS) {
                            playRepo?.fetchSimilarAppsForPackage(seedPkg).orEmpty()
                        } ?: throw IllegalStateException("Similar cluster timed out")
                    }
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                state.copy(isLoadingMore = false, loadMoreError = true)
            }
            state = next
        }
    }

    IosCategoryListScreen(
        title = title,
        apps = state.apps,
        isLoading = false,
        isRanked = false,
        hasMore = state.hasMore,
        isLoadingMore = state.isLoadingMore,
        loadMoreError = state.loadMoreError,
        emptyMessage = stringResource(R.string.search_no_apps_category),
        isTabActive = true,
        onLoadMore = ::loadMore,
        onRetry = ::loadMore,
        onRetryLoadMore = {
            if (NetworkMonitor.refreshNow()) {
                state = state.copy(loadMoreError = false)
                loadMore()
            }
        },
        onBack = onBack,
        onOpenApp = onOpenApp
    )
}

/** Dedicated developer portfolio backed by the unified Liquid Glass list screen. */
@Composable
fun DeveloperPortfolioScreen(
    developer: String,
    repository: AppRepository,
    onOpenApp: (AppInfo) -> Unit,
    onBack: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var apps by remember { mutableStateOf<List<AppInfo>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var loadedDeveloper by remember { mutableStateOf<String?>(null) }
    var retryNonce by remember { mutableIntStateOf(0) }
    var lastCompletedRetryNonce by remember { mutableIntStateOf(-1) }
    val isOnline by NetworkMonitor.isOnline.collectAsState()

    LaunchedEffect(repository, developer, isOnline, retryNonce) {
        if (loadedDeveloper != developer) {
            apps = emptyList()
            loadedDeveloper = null
        }
        if (loadedDeveloper == developer &&
            apps.isNotEmpty() &&
            retryNonce == lastCompletedRetryNonce
        ) {
            loading = false
            return@LaunchedEffect
        }
        loading = true
        val fdroidApps = runCatching {
            com.ios27.appstore.data.repos.FdroidRepositoryManager.getEnabledAppsByDeveloper(context, developer)
        }.getOrDefault(emptyList())
        val playApps = if (isOnline) {
            try {
                withTimeoutOrNull(DEVELOPER_TIMEOUT_MS) {
                    repository.appsByDeveloper(developer)
                }.orEmpty()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                emptyList()
            }
        } else {
            emptyList()
        }
        val fdroidPkgs = fdroidApps.mapTo(HashSet(fdroidApps.size)) { it.packageName }
        apps = (fdroidApps + playApps.filterNot { it.packageName in fdroidPkgs })
            .filter { com.ios27.appstore.data.repository.isSameDeveloper(developer, it.developer) }
        loadedDeveloper = developer
        lastCompletedRetryNonce = retryNonce
        loading = false
    }
    IosCategoryListScreen(
        title = developer,
        apps = apps,
        isLoading = loading,
        isRanked = false,
        hasMore = false,
        emptyMessage = stringResource(R.string.search_no_apps_developer),
        isTabActive = true,
        onRetry = { retryNonce += 1 },
        onBack = onBack,
        onOpenApp = onOpenApp
    )
}
