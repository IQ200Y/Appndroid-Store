@file:Suppress("unused")

package com.ios27.appstore.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.ios27.appstore.R
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.network.NetworkMonitor
import com.ios27.appstore.data.repository.AppRepository
import com.ios27.appstore.ui.components.IosCategoryListScreen
import com.ios27.appstore.ui.components.ShelfSpecs
import com.ios27.appstore.ui.components.rememberPagedFeed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

private const val DEVELOPER_TIMEOUT_MS = 12_000L

/** Full "See All" / category / chart drill-down backed by the unified Liquid Glass list screen. */
@Composable
fun ShelfScreen(
    feedKey: String,
    repository: AppRepository,
    onOpenApp: (AppInfo) -> Unit,
    onBack: () -> Unit
) {
    val cachedGamesShelf = remember(feedKey) {
        com.ios27.appstore.data.repository.GamesResolvedShelfCache.getByFeedKey(feedKey)
    }
    if (cachedGamesShelf != null) {
        IosCategoryListScreen(
            title = cachedGamesShelf.title,
            apps = cachedGamesShelf.apps,
            isLoading = false,
            isRanked = false,
            hasMore = false,
            emptyMessage = stringResource(R.string.search_no_apps_category),
            isTabActive = true,
            onLoadMore = {},
            onRetry = {},
            onBack = onBack,
            onOpenApp = onOpenApp
        )
        return
    }
    val cachedArcadeShelf = remember(feedKey) {
        com.ios27.appstore.data.repository.ArcadeResolvedShelfCache.getByFeedKey(feedKey)
    }
    if (cachedArcadeShelf != null) {
        IosCategoryListScreen(
            title = cachedArcadeShelf.title,
            apps = cachedArcadeShelf.apps,
            isLoading = false,
            isRanked = false,
            hasMore = false,
            emptyMessage = stringResource(R.string.search_no_apps_category),
            isTabActive = true,
            onLoadMore = {},
            onRetry = {},
            onBack = onBack,
            onOpenApp = onOpenApp
        )
        return
    }
    val paged = rememberPagedFeed(repository, feedKey)
    IosCategoryListScreen(
        title = ShelfSpecs.localizedTitleFor(feedKey),
        apps = paged.apps,
        isLoading = paged.loading,
        isRanked = ShelfSpecs.isRankedFeed(feedKey),
        hasMore = paged.nextPageToken != null,
        emptyMessage = stringResource(R.string.search_no_apps_category),
        isTabActive = true,
        onLoadMore = paged.loadMore,
        onRetry = paged.retry,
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
        apps = fdroidApps + playApps.filterNot { it.packageName in fdroidPkgs }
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
