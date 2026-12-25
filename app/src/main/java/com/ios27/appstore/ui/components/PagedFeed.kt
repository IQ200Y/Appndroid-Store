@file:Suppress("unused")

package com.ios27.appstore.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.BrowsePage
import com.ios27.appstore.data.network.NetworkMonitor
import com.ios27.appstore.data.repository.AppRepository
import com.ios27.appstore.data.repository.PlayAppRepository
import com.ios27.appstore.data.repository.ShelfPaginationCoordinator
import com.ios27.appstore.data.repository.ShelfPaginationState
import com.ios27.appstore.data.repository.ShelfRelevanceFilter
import com.ios27.appstore.data.settings.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Immutable snapshot of a live, paginated Play feed for the UI layer. */
@Immutable
data class PagedFeedState(
    val apps: List<AppInfo> = emptyList(),
    val nextPageToken: String? = null,
    val loading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val loadMoreError: Boolean = false,
    val hasMore: Boolean = false,
    val loadMore: () -> Unit = {},
    val retry: () -> Unit = {},
    val retryLoadMore: () -> Unit = {}
)

private const val FEED_PAGE_TIMEOUT_MS = 12_000L

/**
 * Remembers a multi-page feed backed by [ShelfPaginationCoordinator]:
 * - Priority 1: Google Play `nextPageToken` cursors
 * - Priority 3: Seed-Anchored Play `"Similar"` clusters strictly gated by [ShelfRelevanceFilter]
 *   when a single-page or short shelf exhausts Play cursors.
 */
@Composable
fun rememberPagedFeed(repository: AppRepository, feed: String): PagedFeedState {
    var paginationState by remember { mutableStateOf(ShelfPaginationState()) }
    var coordinator by remember { mutableStateOf<ShelfPaginationCoordinator?>(null) }
    var loadingInitial by remember { mutableStateOf(false) }
    var loadedFeed by remember { mutableStateOf<String?>(null) }
    var loadedRegion by remember { mutableIntStateOf(-1) }
    var retryNonce by remember { mutableIntStateOf(0) }
    var lastCompletedRetryNonce by remember { mutableIntStateOf(-1) }
    var loadMoreJob by remember { mutableStateOf<Job?>(null) }
    val regionChangeCounter by SettingsRepository.regionChangeCounter.collectAsState()
    val isOnline by NetworkMonitor.isOnline.collectAsState()
    val scope = rememberCoroutineScope()

    LaunchedEffect(repository, feed, regionChangeCounter, isOnline, retryNonce) {
        if (loadedFeed != feed || loadedRegion != regionChangeCounter) {
            loadMoreJob?.cancel()
            paginationState = ShelfPaginationState()
            coordinator = null
            loadedFeed = null
        }
        if (!isOnline) {
            loadMoreJob?.cancel()
            loadingInitial = false
            return@LaunchedEffect
        }
        if (loadedFeed == feed &&
            loadedRegion == regionChangeCounter &&
            paginationState.apps.isNotEmpty() &&
            retryNonce == lastCompletedRetryNonce
        ) {
            loadingInitial = false
            return@LaunchedEffect
        }
        loadMoreJob?.cancel()
        paginationState = ShelfPaginationState()
        coordinator = null
        loadedFeed = null
        loadingInitial = true
        try {
            val page = withTimeoutOrNull(FEED_PAGE_TIMEOUT_MS) {
                repository.browseFeed(feed, null)
            } ?: BrowsePage()
            val spec = ShelfRelevanceFilter.buildSpec(
                feedKey = feed,
                shelfTitle = ShelfSpecs.titleFor(feed),
                isGamesOrArcade = false,
                seedApps = page.apps
            )
            val coord = ShelfPaginationCoordinator(spec)
            coordinator = coord
            paginationState = coord.seedInitial(
                initialApps = page.apps,
                initialNextPlayToken = page.nextPageToken,
                hasPendingAppleItems = false
            )
            loadedFeed = feed
            loadedRegion = regionChangeCounter
            lastCompletedRetryNonce = retryNonce
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            paginationState = ShelfPaginationState()
            coordinator = null
            loadedFeed = feed
            loadedRegion = regionChangeCounter
            lastCompletedRetryNonce = retryNonce
        } finally {
            loadingInitial = false
        }
    }

    fun loadMore() {
        val activeCoord = coordinator ?: return
        val current = paginationState
        if (loadingInitial || current.isLoadingMore || !current.hasMore || loadedFeed != feed) return
        if (!NetworkMonitor.isOnline.value) {
            paginationState = current.copy(loadMoreError = true, isLoadingMore = false)
            return
        }
        val targetFeed = feed
        paginationState = current.copy(isLoadingMore = true, loadMoreError = false)
        loadMoreJob?.cancel()
        loadMoreJob = scope.launch {
            val playRepo = repository as? PlayAppRepository
            val next = try {
                activeCoord.loadNextPage(
                    current = paginationState,
                    fetchPlayPage = { token ->
                        withTimeoutOrNull(FEED_PAGE_TIMEOUT_MS) {
                            repository.browseFeed(targetFeed, token)
                        } ?: throw IllegalStateException("Feed page timed out")
                    },
                    fetchSimilarForSeed = { seedPkg ->
                        withTimeoutOrNull(FEED_PAGE_TIMEOUT_MS) {
                            playRepo?.fetchSimilarAppsForPackage(seedPkg).orEmpty()
                        } ?: throw IllegalStateException("Similar cluster timed out")
                    }
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                paginationState.copy(isLoadingMore = false, loadMoreError = true)
            }
            if (loadedFeed == targetFeed) {
                paginationState = next
            }
        }
    }

    val isReadyForFeed = loadedFeed == feed
    val activeState = if (isReadyForFeed) paginationState else ShelfPaginationState()

    return PagedFeedState(
        apps = activeState.apps,
        nextPageToken = activeState.nextPlayToken,
        loading = loadingInitial || (isOnline && !isReadyForFeed),
        isLoadingMore = isReadyForFeed && activeState.isLoadingMore,
        loadMoreError = isReadyForFeed && activeState.loadMoreError,
        hasMore = isReadyForFeed && activeState.hasMore,
        loadMore = ::loadMore,
        retry = {
            if (NetworkMonitor.refreshNow()) {
                retryNonce += 1
            }
        },
        retryLoadMore = {
            if (NetworkMonitor.refreshNow()) {
                paginationState = paginationState.copy(loadMoreError = false)
                loadMore()
            }
        }
    )
}
