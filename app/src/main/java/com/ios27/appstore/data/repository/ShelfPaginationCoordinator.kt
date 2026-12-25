package com.ios27.appstore.data.repository

import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.BrowsePage
import kotlinx.coroutines.CancellationException

/**
 * Immutable pagination state for any shelf/section/chart/category screen.
 */
data class ShelfPaginationState(
    val apps: List<AppInfo> = emptyList(),
    val nextPlayToken: String? = null,
    val hasPendingAppleItems: Boolean = false,
    val seedPackages: List<String> = emptyList(),
    val consumedSeedIndex: Int = 0,
    val pageCount: Int = 0,
    val hasMore: Boolean = false,
    val isLoadingMore: Boolean = false,
    val loadMoreError: Boolean = false
)

/**
 * Pure, testable multi-stage shelf pagination coordinator:
 * - Priority 1: Google Play `nextPageToken` cursors
 * - Priority 2: Remaining Apple `seeAllAction` / shelf room lockups
 * - Priority 3: Seed-Anchored Play `"Similar"` clusters strictly gated by [ShelfRelevanceFilter]
 *
 * Guarantees single-flight safety, bounded ceiling (`maxPages = 8`, `maxItems = 120`),
 * zero-progress termination (`hasMore = false`), and honest transient network error handling
 * (`loadMoreError = true` while preserving `hasMore = true`).
 */
class ShelfPaginationCoordinator(
    private val spec: ShelfRelevanceSpec,
    private val maxPages: Int = DEFAULT_MAX_PAGES,
    private val maxItems: Int = DEFAULT_MAX_ITEMS
) {
    fun seedInitial(
        initialApps: List<AppInfo>,
        initialNextPlayToken: String?,
        hasPendingAppleItems: Boolean = false
    ): ShelfPaginationState {
        val deduped = initialApps.distinctBy { it.packageName }
        val seeds = deduped.map { it.packageName }.take(MAX_SEED_PACKAGES)
        val canContinue = deduped.size < maxItems &&
            (initialNextPlayToken != null || hasPendingAppleItems || seeds.isNotEmpty())
        return ShelfPaginationState(
            apps = deduped,
            nextPlayToken = initialNextPlayToken,
            hasPendingAppleItems = hasPendingAppleItems,
            seedPackages = seeds,
            consumedSeedIndex = 0,
            pageCount = 1,
            hasMore = canContinue,
            isLoadingMore = false,
            loadMoreError = false
        )
    }

    suspend fun loadNextPage(
        current: ShelfPaginationState,
        fetchPlayPage: suspend (String) -> BrowsePage,
        fetchAppleBatch: (suspend () -> Pair<List<AppInfo>, Boolean>)? = null,
        fetchSimilarForSeed: suspend (String) -> List<AppInfo>
    ): ShelfPaginationState {
        if (!current.hasMore || current.pageCount >= maxPages || current.apps.size >= maxItems) {
            return current.copy(hasMore = false, isLoadingMore = false, loadMoreError = false)
        }

        val existingPkgs = current.apps.mapTo(HashSet(current.apps.size)) { it.packageName }
        var nextPlayToken = current.nextPlayToken
        var hasPendingApple = current.hasPendingAppleItems
        var consumedSeeds = current.consumedSeedIndex

        // Priority 1: Consume Google Play nextPageToken cursor
        if (nextPlayToken != null) {
            val page = try {
                fetchPlayPage(nextPlayToken)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                return current.copy(isLoadingMore = false, loadMoreError = true)
            }
            nextPlayToken = page.nextPageToken
            val filtered = ShelfRelevanceFilter.filterCandidates(
                candidates = page.apps,
                spec = spec,
                existingPackages = existingPkgs,
                isExpansionCandidate = false
            )
            if (filtered.isNotEmpty()) {
                val merged = (current.apps + filtered).take(maxItems)
                val nextPageCount = current.pageCount + 1
                val stillHasMore = merged.size < maxItems &&
                    nextPageCount < maxPages &&
                    (nextPlayToken != null || hasPendingApple || consumedSeeds < current.seedPackages.size)
                return current.copy(
                    apps = merged,
                    nextPlayToken = nextPlayToken,
                    hasPendingAppleItems = hasPendingApple,
                    consumedSeedIndex = consumedSeeds,
                    pageCount = nextPageCount,
                    hasMore = stillHasMore,
                    isLoadingMore = false,
                    loadMoreError = false
                )
            }
        }

        // Priority 2: Consume remaining Apple room / seeAllAction lockup batches
        if (hasPendingApple && fetchAppleBatch != null) {
            val (appleApps, moreAppleRemaining) = try {
                fetchAppleBatch()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                return current.copy(
                    nextPlayToken = nextPlayToken,
                    isLoadingMore = false,
                    loadMoreError = true
                )
            }
            hasPendingApple = moreAppleRemaining
            val filtered = ShelfRelevanceFilter.filterCandidates(
                candidates = appleApps,
                spec = spec,
                existingPackages = existingPkgs,
                isExpansionCandidate = true,
                fromVerifiedSimilarCluster = true
            )
            if (filtered.isNotEmpty()) {
                val merged = (current.apps + filtered).take(maxItems)
                val nextPageCount = current.pageCount + 1
                val stillHasMore = merged.size < maxItems &&
                    nextPageCount < maxPages &&
                    (nextPlayToken != null || hasPendingApple || consumedSeeds < current.seedPackages.size)
                return current.copy(
                    apps = merged,
                    nextPlayToken = nextPlayToken,
                    hasPendingAppleItems = hasPendingApple,
                    consumedSeedIndex = consumedSeeds,
                    pageCount = nextPageCount,
                    hasMore = stillHasMore,
                    isLoadingMore = false,
                    loadMoreError = false
                )
            }
        }

        // Priority 3: Consume Seed-Anchored Play "Similar" clusters (up to 2 seeds per page)
        if (consumedSeeds < current.seedPackages.size) {
            val collected = ArrayList<AppInfo>()
            var seedsTriedThisPage = 0
            var hadError = false
            while (consumedSeeds < current.seedPackages.size && seedsTriedThisPage < SEEDS_PER_PAGE) {
                val seedPkg = current.seedPackages[consumedSeeds]
                val simApps = try {
                    fetchSimilarForSeed(seedPkg)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    hadError = true
                    break
                }
                consumedSeeds++
                seedsTriedThisPage++
                val filtered = ShelfRelevanceFilter.filterCandidates(
                    candidates = simApps,
                    spec = spec,
                    existingPackages = existingPkgs,
                    isExpansionCandidate = true,
                    fromVerifiedSimilarCluster = true
                )
                for (app in filtered) {
                    if (existingPkgs.add(app.packageName)) {
                        collected += app
                    }
                }
            }
            if (collected.isNotEmpty()) {
                val merged = (current.apps + collected).take(maxItems)
                val nextPageCount = current.pageCount + 1
                val stillHasMore = merged.size < maxItems &&
                    nextPageCount < maxPages &&
                    (nextPlayToken != null || hasPendingApple || consumedSeeds < current.seedPackages.size)
                return current.copy(
                    apps = merged,
                    nextPlayToken = nextPlayToken,
                    hasPendingAppleItems = hasPendingApple,
                    consumedSeedIndex = consumedSeeds,
                    pageCount = nextPageCount,
                    hasMore = stillHasMore,
                    isLoadingMore = false,
                    loadMoreError = false
                )
            }
            if (hadError) {
                return current.copy(
                    nextPlayToken = nextPlayToken,
                    hasPendingAppleItems = hasPendingApple,
                    consumedSeedIndex = consumedSeeds,
                    isLoadingMore = false,
                    loadMoreError = true
                )
            }
        }

        // Zero-progress termination: no more relevant items available
        return current.copy(
            nextPlayToken = null,
            hasPendingAppleItems = false,
            consumedSeedIndex = consumedSeeds,
            hasMore = false,
            isLoadingMore = false,
            loadMoreError = false
        )
    }

    companion object {
        const val DEFAULT_MAX_PAGES = 8
        const val DEFAULT_MAX_ITEMS = 120
        private const val MAX_SEED_PACKAGES = 12
        private const val SEEDS_PER_PAGE = 2
    }
}
