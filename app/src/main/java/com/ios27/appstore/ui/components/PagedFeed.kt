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
    val loadMore: () -> Unit = {},
    val retry: () -> Unit = {}
)

private const val FEED_PAGE_TIMEOUT_MS = 12_000L

/**
 * Remembers a paged Play feed. The first page is loaded once per [feed]; later
 * pages are appended when [PagedFeedState.loadMore] is called (typically from
 * a LazyColumn trigger item). Pages are also cached inside the repository, so
 * revisiting a tab is instant.
 */
@Composable
fun rememberPagedFeed(repository: AppRepository, feed: String): PagedFeedState {
    var apps by remember { mutableStateOf<List<AppInfo>>(emptyList()) }
    var token by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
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
            apps = emptyList()
            token = null
            loadedFeed = null
        }
        if (!isOnline) {
            loadMoreJob?.cancel()
            loading = false
            return@LaunchedEffect
        }
        if (loadedFeed == feed &&
            loadedRegion == regionChangeCounter &&
            apps.isNotEmpty() &&
            retryNonce == lastCompletedRetryNonce
        ) {
            loading = false
            return@LaunchedEffect
        }
        loadMoreJob?.cancel()
        apps = emptyList()
        token = null
        loadedFeed = null
        loading = true
        try {
            val page = withTimeoutOrNull(FEED_PAGE_TIMEOUT_MS) {
                repository.browseFeed(feed, null)
            } ?: BrowsePage()
            apps = page.apps
            token = page.nextPageToken
            loadedFeed = feed
            loadedRegion = regionChangeCounter
            lastCompletedRetryNonce = retryNonce
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            apps = emptyList()
            token = null
            loadedFeed = feed
            loadedRegion = regionChangeCounter
            lastCompletedRetryNonce = retryNonce
        } finally {
            loading = false
        }
    }

    fun loadMore() {
        if (!NetworkMonitor.isOnline.value || loading || token == null || loadedFeed != feed) return
        val currentToken = token ?: return
        val targetFeed = feed
        loading = true
        loadMoreJob = scope.launch {
            try {
                val page = withTimeoutOrNull(FEED_PAGE_TIMEOUT_MS) {
                    repository.browseFeed(targetFeed, currentToken)
                } ?: BrowsePage()
                if (loadedFeed != targetFeed) return@launch
                val existing = apps.map { it.packageName }.toHashSet()
                val newApps = page.apps.filterNot { it.packageName in existing }
                apps = apps + newApps
                token = if (newApps.isEmpty()) null else page.nextPageToken
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                token = null
            } finally {
                loading = false
            }
        }
    }

    return PagedFeedState(
        apps = if (loadedFeed == feed) apps else emptyList(),
        nextPageToken = if (loadedFeed == feed) token else null,
        loading = loading || (isOnline && loadedFeed != feed),
        loadMore = ::loadMore,
        retry = {
            if (NetworkMonitor.refreshNow()) {
                retryNonce += 1
            }
        }
    )
}
