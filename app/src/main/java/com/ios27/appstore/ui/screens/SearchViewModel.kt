package com.ios27.appstore.ui.screens

import android.app.Application
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import coil.imageLoader
import coil.memory.MemoryCache
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.ImmutableList
import com.ios27.appstore.data.model.emptyImmutableList
import com.ios27.appstore.data.model.toImmutableList
import com.ios27.appstore.data.model.upgradePlayImageUrl
import com.ios27.appstore.data.network.NetworkMonitor
import com.ios27.appstore.data.remote.play.GooglePlayAuthManager
import com.ios27.appstore.data.repository.AppRepository
import com.ios27.appstore.data.repository.SearchRepository
import com.ios27.appstore.data.settings.SettingsRepository
import com.ios27.appstore.installer.root.InstallManager
import com.ios27.appstore.installer.root.InstallPhase
import com.ios27.appstore.installer.root.InstalledPackageMonitor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

enum class SearchMode { IdleBrowse, ActiveTyping, Searching, Results, CategoryDrillDown }
enum class SearchBrowseTileKind { ICON_3D, COLLECTION_DUAL_ICON }
enum class SearchSourceFilter { RELEVANT, ALL_SOURCES, FDROID, ARCHIVE }
enum class FossFilterLabelKind { FDROID, IZZYONDROID, FOSS }

internal fun resolveFossFilterLabelKind(
    enabledRepoIdsAndUrls: List<Pair<String, String>>
): FossFilterLabelKind {
    if (enabledRepoIdsAndUrls.isEmpty()) return FossFilterLabelKind.FDROID
    if (enabledRepoIdsAndUrls.size == 1) {
        val (id, baseUrl) = enabledRepoIdsAndUrls.first()
        if (id == com.ios27.appstore.data.repos.FdroidRepositoryManager.IZZYONDROID_URL ||
            baseUrl.contains("izzysoft.de", ignoreCase = true)
        ) {
            return FossFilterLabelKind.IZZYONDROID
        }
        if (id == com.ios27.appstore.data.repos.FdroidRepositoryManager.FDROID_OFFICIAL_URL ||
            baseUrl.contains("f-droid.org", ignoreCase = true)
        ) {
            return FossFilterLabelKind.FDROID
        }
    }
    return FossFilterLabelKind.FOSS
}

private val SEARCH_TOKEN_SPLIT_REGEX = Regex("""[^\p{L}\p{N}]+""")

private fun normalizeSearchText(raw: String): String =
    SEARCH_TOKEN_SPLIT_REGEX.replace(raw.lowercase(java.util.Locale.ROOT), " ").trim()

private fun tokenizeSearchQuery(normalizedQuery: String): List<String> {
    if (normalizedQuery.isEmpty()) return emptyList()
    val rawTokens = normalizedQuery.split(' ').filter { it.isNotEmpty() }
    val significant = rawTokens.filter { it.length >= 2 }.distinct()
    return if (significant.isNotEmpty()) significant else rawTokens.distinct()
}

private fun containsWholePhrase(normalizedText: String, normalizedPhrase: String): Boolean {
    if (normalizedPhrase.isEmpty() || normalizedText.isEmpty()) return false
    if (normalizedText == normalizedPhrase) return true
    return normalizedText.startsWith("$normalizedPhrase ") ||
        normalizedText.endsWith(" $normalizedPhrase") ||
        normalizedText.contains(" $normalizedPhrase ")
}

private fun sourcePriorityForRanking(source: String): Int = when {
    source.equals("play", ignoreCase = true) -> 3
    source.startsWith("fdroid", ignoreCase = true) ||
        source.startsWith("github", ignoreCase = true) -> 2
    source.startsWith("archive:", ignoreCase = true) -> 1
    else -> 0
}

/**
 * Pure, Unicode-safe relevance gate used on pagination pages 2+ so unrelated Play
 * filler recommendations stop loading immediately.
 */
internal fun isResultRelevantToQuery(query: String, item: SearchResultItem): Boolean {
    val normQuery = normalizeSearchText(query)
    if (normQuery.isEmpty()) return false

    val haystack = normalizeSearchText(
        buildString {
            append(item.cleanTitle)
            append(' ')
            append(item.app.name)
            append(' ')
            append(item.app.packageName.replace('.', ' ').replace('_', ' '))
            append(' ')
            append(item.developerName)
            append(' ')
            append(item.subtitle)
        }
    )
    if (haystack.isEmpty()) return false
    if (haystack.contains(normQuery)) return true

    val compactQuery = normQuery.replace(" ", "")
    if (compactQuery.length >= 3 && haystack.replace(" ", "").contains(compactQuery)) {
        return true
    }

    val tokens = tokenizeSearchQuery(normQuery)
    if (tokens.isEmpty()) return false

    val required = kotlin.math.ceil(tokens.size * 0.5).toInt().coerceAtLeast(1)
    val matched = tokens.count { haystack.contains(it) }
    return matched >= required
}

internal data class SearchRelevanceAnchor(
    val query: String,
    val normalizedQuery: String,
    val queryTokens: List<String>,
    val dominantCategories: Set<String>,
    val anchorDevelopers: Set<String>,
    val topicKeywords: Set<String>
)

private val ANCHOR_STOPWORDS = setOf(
    "app", "apps", "free", "pro", "new", "best", "game", "games",
    "the", "for", "and", "with", "your", "from", "you", "all",
    "one", "get", "top", "plus", "lite", "mobile", "android",
    "official", "online", "live", "super", "easy", "fast", "smart",
    "tools", "tool", "studio", "store", "home", "more", "now", "by",
    "تطبيق", "تطبيقات", "لعبة", "العاب", "ألعاب", "مجاني", "مجانا", "جديد", "افضل", "أفضل"
)

private val ANCHOR_SHORT_DOMAIN_TOKENS = setOf(
    "ai", "ar", "vr", "3d", "2d", "tv", "ui", "ux", "hd", "4k", "ip", "os", "qr"
)

private fun extractAnchorTokens(text: String): Set<String> {
    val norm = normalizeSearchText(text)
    if (norm.isEmpty()) return emptySet()
    val out = LinkedHashSet<String>()
    for (token in norm.split(' ')) {
        if (token.isEmpty()) continue
        if (token in ANCHOR_STOPWORDS) continue
        if (token.length >= 3 || token in ANCHOR_SHORT_DOMAIN_TOKENS) {
            out.add(token)
        }
    }
    return out
}

internal fun buildRelevanceAnchor(
    query: String,
    page1Items: List<SearchResultItem>
): SearchRelevanceAnchor {
    val normQuery = normalizeSearchText(query)
    val queryTokens = tokenizeSearchQuery(normQuery)
    val queryTokenSet = queryTokens.toSet()

    val top12 = page1Items.take(12)
    val categoryCounts = LinkedHashMap<String, Int>()
    val anchorDevelopers = LinkedHashSet<String>()

    for (item in top12) {
        val normCat = normalizeSearchText(item.app.category)
        if (normCat.isNotEmpty() && normCat != "unknown" && normCat != "apps" && normCat != "app") {
            categoryCounts[normCat] = (categoryCounts[normCat] ?: 0) + 1
        }
        val normDev = normalizeSearchText(item.developerName.ifBlank { item.app.developer })
        if (normDev.length >= 2) {
            anchorDevelopers.add(normDev)
        }
    }
    val dominantCategories = categoryCounts.entries
        .sortedByDescending { it.value }
        .take(3)
        .mapTo(LinkedHashSet()) { it.key }

    val tokenItemFrequency = LinkedHashMap<String, Int>()
    val titleTokensFallback = LinkedHashSet<String>()
    for (item in page1Items.take(15)) {
        val itemTokens = extractAnchorTokens("${item.cleanTitle} ${item.app.name} ${item.subtitle}")
        for (tok in itemTokens) {
            tokenItemFrequency[tok] = (tokenItemFrequency[tok] ?: 0) + 1
        }
        val titleTokens = extractAnchorTokens("${item.cleanTitle} ${item.app.name}")
        for (tok in titleTokens) {
            if (tok !in queryTokenSet) {
                titleTokensFallback.add(tok)
            }
        }
    }

    val repeatedTopicKeywords = tokenItemFrequency.entries
        .filter { (tok, count) -> count >= 2 && tok !in queryTokenSet }
        .sortedByDescending { it.value }
        .take(16)
        .mapTo(LinkedHashSet()) { it.key }

    val topicKeywords = if (repeatedTopicKeywords.isNotEmpty()) {
        repeatedTopicKeywords
    } else if (page1Items.size <= 6 && titleTokensFallback.isNotEmpty()) {
        titleTokensFallback.take(16).toCollection(LinkedHashSet())
    } else {
        emptySet()
    }

    return SearchRelevanceAnchor(
        query = query,
        normalizedQuery = normQuery,
        queryTokens = queryTokens,
        dominantCategories = dominantCategories,
        anchorDevelopers = anchorDevelopers,
        topicKeywords = topicKeywords
    )
}

internal fun isSimilarToQueryOrAnchor(
    anchor: SearchRelevanceAnchor,
    item: SearchResultItem,
    pageNumber: Int = 2
): Boolean {
    if (isResultRelevantToQuery(anchor.query, item)) return true

    val normDev = normalizeSearchText(item.developerName.ifBlank { item.app.developer })
    if (normDev.length >= 2 && normDev in anchor.anchorDevelopers) return true

    if (anchor.topicKeywords.isNotEmpty()) {
        val itemTokens = extractAnchorTokens(
            "${item.cleanTitle} ${item.app.name} ${item.subtitle} ${item.app.packageName.replace('.', ' ').replace('_', ' ')}"
        )
        if (anchor.topicKeywords.any { it in itemTokens }) return true
    }

    if (pageNumber <= 3 && anchor.topicKeywords.isEmpty() && anchor.dominantCategories.isNotEmpty()) {
        val normCat = normalizeSearchText(item.app.category)
        if (normCat.isNotEmpty() && normCat in anchor.dominantCategories) return true
    }

    return false
}

/**
 * Deterministic, non-random relevance ranker for `ALL_SOURCES`:
 * - Deduplicates by `packageName` (preserving Play > FOSS/GitHub > Archive).
 * - Ranks by relevance tier (Exact=4, Prefix/Whole-phrase=3, All-tokens=2, Partial=1, Indirect=0),
 *   source priority, popularity, and deterministic title/package tie-breakers.
 */
internal fun rankAllSourcesResults(
    query: String,
    items: List<SearchResultItem>
): List<SearchResultItem> {
    if (items.isEmpty()) return emptyList()

    val deduped = LinkedHashMap<String, SearchResultItem>(items.size)
    for (item in items) {
        val pkg = item.app.packageName
        val existing = deduped[pkg]
        if (existing == null) {
            deduped[pkg] = item
        } else {
            val newPrio = sourcePriorityForRanking(item.app.source)
            val oldPrio = sourcePriorityForRanking(existing.app.source)
            if (newPrio > oldPrio ||
                (newPrio == oldPrio && item.screenshots.size > existing.screenshots.size)
            ) {
                deduped[pkg] = item
            }
        }
    }

    val rawQueryLower = query.trim().lowercase(java.util.Locale.ROOT)
    val normQuery = normalizeSearchText(query)
    val compactQuery = normQuery.replace(" ", "")
    val tokens = tokenizeSearchQuery(normQuery)

    data class ScoredItem(
        val item: SearchResultItem,
        val tier: Int,
        val score: Int,
        val popularity: Int,
        val sourcePrio: Int
    )

    val scored = deduped.values.map { item ->
        val normTitle = normalizeSearchText(item.cleanTitle)
        val normName = normalizeSearchText(item.app.name)
        val pkgLower = item.app.packageName.lowercase(java.util.Locale.ROOT)
        val normPkg = normalizeSearchText(pkgLower.replace('.', ' ').replace('_', ' '))
        val normDev = normalizeSearchText(item.developerName)
        val normSub = normalizeSearchText(item.subtitle)
        val primaryHaystack = "$normTitle $normName $normPkg $normDev"
        val fullHaystack = "$primaryHaystack $normSub"

        val tier = when {
            normQuery.isNotEmpty() && (
                normTitle == normQuery ||
                    normName == normQuery ||
                    pkgLower == rawQueryLower
                ) -> 4
            normQuery.isNotEmpty() && (
                normTitle.startsWith(normQuery) ||
                    normName.startsWith(normQuery) ||
                    containsWholePhrase(normTitle, normQuery) ||
                    containsWholePhrase(normName, normQuery) ||
                    (compactQuery.length >= 3 && normTitle.replace(" ", "") == compactQuery)
                ) -> 3
            tokens.isNotEmpty() && tokens.all { primaryHaystack.contains(it) } -> 2
            normQuery.isNotEmpty() && (
                fullHaystack.contains(normQuery) ||
                    (compactQuery.length >= 3 && fullHaystack.replace(" ", "").contains(compactQuery)) ||
                    tokens.any { fullHaystack.contains(it) }
                ) -> 1
            else -> 0
        }

        val sourcePrio = sourcePriorityForRanking(item.app.source)
        val popularity = when {
            item.app.downloadCount >= 100_000_000L || item.app.ratingCount >= 1_000_000L -> 180
            item.app.downloadCount >= 10_000_000L || item.app.ratingCount >= 100_000L -> 140
            item.app.downloadCount >= 1_000_000L || item.app.ratingCount >= 10_000L -> 100
            item.app.downloadCount >= 100_000L || item.app.ratingCount >= 1_000L -> 60
            item.app.downloadCount >= 10_000L || item.app.ratingCount >= 100L -> 30
            else -> 0
        }
        val titleTokenBonus = if (tokens.isNotEmpty()) {
            val hits = tokens.count { normTitle.contains(it) || normName.contains(it) }
            (hits * 100) / tokens.size
        } else {
            0
        }
        val score = tier * 1000 + sourcePrio * 120 + popularity + titleTokenBonus

        ScoredItem(
            item = item,
            tier = tier,
            score = score,
            popularity = popularity,
            sourcePrio = sourcePrio
        )
    }

    return scored
        .sortedWith(
            compareByDescending<ScoredItem> { it.tier }
                .thenByDescending { it.score }
                .thenByDescending { it.popularity }
                .thenByDescending { it.sourcePrio }
                .thenBy { it.item.cleanTitle.lowercase(java.util.Locale.ROOT) }
                .thenBy { it.item.app.packageName.lowercase(java.util.Locale.ROOT) }
        )
        .map { it.item }
}

@Immutable
data class SearchBrowseTile(
    val id: String,
    val title: String,
    val feedKey: String,
    val kind: SearchBrowseTileKind,
    @DrawableRes val icon3dRes: Int? = null,
    val collectionQuery: String = "",
    val collectionSeedPackages: ImmutableList<String> = emptyImmutableList(),
    val collectionIconUrls: ImmutableList<String> = emptyImmutableList(),
    val gradientStartArgb: Long,
    val gradientEndArgb: Long,
    val isRankedChart: Boolean = false
)

@Immutable
data class SearchResultItem(
    val app: AppInfo,
    val cleanTitle: String,
    val subtitle: String,
    val developerName: String,
    val rating: Float,
    val ratingCountText: String,
    val metadataTags: ImmutableList<String>,
    val screenshots: ImmutableList<String>,
    val isLandscape: Boolean,
    val inAppPurchases: Boolean,
    val priceText: String
)

@Immutable
data class SearchUiState(
    val mode: SearchMode = SearchMode.IdleBrowse,
    val query: String = "",
    val submittedQuery: String = "",
    val suggestedApps: ImmutableList<AppInfo> = emptyImmutableList(),
    val isLoadingSuggested: Boolean = false,
    val browseTiles: ImmutableList<SearchBrowseTile> = emptyImmutableList(),
    val suggestions: ImmutableList<String> = emptyImmutableList(),
    val isLoadingSuggestions: Boolean = false,
    val recentSearches: ImmutableList<String> = emptyImmutableList(),
    val results: ImmutableList<SearchResultItem> = emptyImmutableList(),
    val rawResultCount: Int = 0,
    val advancedFilters: SearchAdvancedFilters = SearchAdvancedFilters.Default,
    val isHydratingFilters: Boolean = false,
    val isSearching: Boolean = false,
    val isLoadingMore: Boolean = false,
    val hasMoreResults: Boolean = false,
    val fdroidFilterOnly: Boolean = false,
    val hasFdroidReposEnabled: Boolean = false,
    val fossFilterLabelKind: FossFilterLabelKind = FossFilterLabelKind.FDROID,
    val sourceFilter: SearchSourceFilter = SearchSourceFilter.RELEVANT,
    val archivedAppsEnabled: Boolean = true,
    val drillDownTile: SearchBrowseTile? = null,
    val drillDownApps: ImmutableList<AppInfo> = emptyImmutableList(),
    val isLoadingDrillDown: Boolean = false
)

class SearchViewModel(
    application: Application,
    private val repository: AppRepository
) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val density = application.resources.displayMetrics.density
    private val icon60Px: Int = (60f * density).roundToInt().coerceAtLeast(1)
    private val icon40Px: Int = (40f * density).roundToInt().coerceAtLeast(1)
    private val icon64Px: Int = (64f * density).roundToInt().coerceAtLeast(1)
    private val searchRepository = SearchRepository(appContext, repository)

    private val baseTiles: List<SearchBrowseTile> = searchRepository.buildBaseBrowseTiles()
    private val initialSuggested: List<AppInfo> = searchRepository.getCachedSuggestedApps().orEmpty()

    private val _uiState = MutableStateFlow(
        SearchUiState(
            suggestedApps = initialSuggested.toImmutableList(),
            isLoadingSuggested = initialSuggested.isEmpty() && NetworkMonitor.isOnline.value,
            browseTiles = baseTiles.toImmutableList()
        )
    )
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    private data class CachedFilterPageState(
        val items: List<SearchResultItem>,
        val playNextToken: String? = null,
        val playAnchor: SearchRelevanceAnchor? = null,
        val fdroidOffset: Int = 0,
        val fdroidHasMore: Boolean = false,
        val archiveOffset: Int = 0,
        val archiveHasMore: Boolean = false,
        val pagesLoaded: Int = 1,
        val hasMore: Boolean = false
    )

    private var autocompleteJob: Job? = null
    private var searchJob: Job? = null
    private var loadMoreJob: Job? = null
    private var drillDownJob: Job? = null
    private var filterHydrationJob: Job? = null
    @Volatile
    private var currentRawResults: List<SearchResultItem> = emptyList()
    private var drillDownRequestSeq: Long = 0L
    private var recentTouchedByUser = false
    @Volatile
    private var hasUserScrolledResults = false
    private val filterResultsCacheLock = Any()
    private val filterResultsCache =
        LinkedHashMap<Pair<String, SearchSourceFilter>, CachedFilterPageState>(10, 0.75f, true)
    private var cachedFilterQueryNorm: String? = null

    fun setResultsScrolled(scrolled: Boolean) {
        hasUserScrolledResults = scrolled
    }

    private fun applyAdvancedFilters(
        raw: List<SearchResultItem>,
        filters: SearchAdvancedFilters = _uiState.value.advancedFilters,
        sourceFilter: SearchSourceFilter = _uiState.value.sourceFilter
    ): List<SearchResultItem> {
        if (filters.isDefault) return raw
        val supportedAbis = android.os.Build.SUPPORTED_ABIS?.toList().orEmpty()
        val hostSdkInt = android.os.Build.VERSION.SDK_INT
        val currencyRates = com.ios27.appstore.data.settings.CurrencyRepository.state.value
        return applySearchFiltersAndSort(
            raw = raw,
            filters = filters,
            sourceFilter = sourceFilter,
            supportedAbis = supportedAbis,
            hostSdkInt = hostSdkInt,
            currencyRates = currencyRates,
            archiveMinSdkLookup = { pkg ->
                com.ios27.appstore.data.remote.archive.ArchiveMetadataCache.get(pkg)?.minSdk
            },
            archiveAbisLookup = { pkg ->
                com.ios27.appstore.data.remote.archive.ArchiveMetadataCache.get(pkg)?.supportedAbis.orEmpty()
            }
        )
    }

    fun updateAdvancedFilters(nextFilters: SearchAdvancedFilters) {
        val state = _uiState.value
        val coerced = nextFilters.coerceValidSourcesInAll(
            previous = state.advancedFilters,
            hasFoss = state.hasFdroidReposEnabled,
            hasArchive = state.archivedAppsEnabled
        )
        if (coerced == state.advancedFilters) return
        val raw = currentRawResults
        val filtered = applyAdvancedFilters(raw, coerced, state.sourceFilter)
        _uiState.update {
            it.copy(
                advancedFilters = coerced,
                results = filtered.toImmutableList(),
                rawResultCount = raw.size
            )
        }
        if (coerced.needsFullMetadataHydration()) {
            maybeLaunchFilterHydration(state.submittedQuery.trim(), state.sourceFilter)
        } else {
            filterHydrationJob?.cancel()
            _uiState.update { it.copy(isHydratingFilters = false) }
        }
    }

    fun resetAdvancedFilters() {
        updateAdvancedFilters(SearchAdvancedFilters.Default)
    }

    private fun maybeLaunchFilterHydration(query: String, filter: SearchSourceFilter) {
        val state = _uiState.value
        if (!state.advancedFilters.needsFullMetadataHydration()) return
        if (state.mode != SearchMode.Results || !NetworkMonitor.isOnline.value) return
        val rawSnapshot = currentRawResults
        val needsPlayHydration = rawSnapshot.any { item ->
            item.app.source.equals("play", ignoreCase = true) &&
                (
                    item.app.sizeBytes <= 0L ||
                        item.app.downloadCount <= 0L ||
                        item.app.containsAds == null ||
                        item.app.offersIap == null
                    )
        }
        if (!needsPlayHydration) {
            _uiState.update { it.copy(isHydratingFilters = false) }
            return
        }
        filterHydrationJob?.cancel()
        _uiState.update { it.copy(isHydratingFilters = true) }
        filterHydrationJob = viewModelScope.launch {
            try {
                val hydratedMap = searchRepository.hydrateItemsForFiltering(rawSnapshot)
                if (hydratedMap.isNotEmpty()) {
                    val live = _uiState.value
                    if (live.mode == SearchMode.Results &&
                        live.submittedQuery.trim() == query &&
                        live.sourceFilter == filter
                    ) {
                        val latestInstalled = InstalledPackageMonitor.currentInstalledVersions()
                        val updatedRaw = currentRawResults.map { existing ->
                            val hydrated = hydratedMap[existing.app.packageName]
                            if (hydrated != null && existing.app.source.equals("play", ignoreCase = true)) {
                                if (latestInstalled != null) {
                                    hydrated.copy(app = SearchRepository.resolveAppInstallState(hydrated.app, latestInstalled))
                                } else {
                                    hydrated
                                }
                            } else {
                                existing
                            }
                        }
                        currentRawResults = updatedRaw
                        updateCachedItems(query, filter, updatedRaw)
                        _uiState.update { cur ->
                            if (cur.mode == SearchMode.Results &&
                                cur.submittedQuery.trim() == query &&
                                cur.sourceFilter == filter
                            ) {
                                cur.copy(
                                    results = applyAdvancedFilters(updatedRaw, cur.advancedFilters, filter).toImmutableList(),
                                    rawResultCount = updatedRaw.size
                                )
                            } else {
                                cur
                            }
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Non-fatal filter metadata hydration failure.
            } finally {
                _uiState.update { it.copy(isHydratingFilters = false) }
            }
        }
    }

    private fun clearFilterResultsCache() {
        synchronized(filterResultsCacheLock) {
            filterResultsCache.clear()
            cachedFilterQueryNorm = null
        }
    }

    private fun putFilterPageState(
        query: String,
        filter: SearchSourceFilter,
        state: CachedFilterPageState
    ) {
        val norm = query.trim().lowercase(java.util.Locale.ROOT)
        synchronized(filterResultsCacheLock) {
            if (cachedFilterQueryNorm != null && cachedFilterQueryNorm != norm) {
                filterResultsCache.clear()
            }
            cachedFilterQueryNorm = norm
            filterResultsCache[norm to filter] = state
            while (filterResultsCache.size > MAX_FILTER_CACHE_ENTRIES) {
                val eldestKey = filterResultsCache.entries.firstOrNull()?.key ?: break
                filterResultsCache.remove(eldestKey)
            }
        }
    }

    private fun updateCachedItems(
        query: String,
        filter: SearchSourceFilter,
        items: List<SearchResultItem>
    ) {
        val norm = query.trim().lowercase(java.util.Locale.ROOT)
        synchronized(filterResultsCacheLock) {
            val existing = filterResultsCache[norm to filter]
            if (existing != null) {
                filterResultsCache[norm to filter] = existing.copy(items = items)
            } else {
                filterResultsCache[norm to filter] = CachedFilterPageState(items = items)
            }
        }
    }

    private fun getFilterPageState(
        query: String,
        filter: SearchSourceFilter
    ): CachedFilterPageState? {
        val norm = query.trim().lowercase(java.util.Locale.ROOT)
        return synchronized(filterResultsCacheLock) {
            filterResultsCache[norm to filter]
        }
    }

    private fun filterPlayNextPageWithAnchor(
        anchor: SearchRelevanceAnchor,
        existingPkgs: Set<String>,
        rawNextPage: List<SearchResultItem>,
        pageNumber: Int
    ): List<SearchResultItem> {
        val deduped = rawNextPage.filter { it.app.packageName !in existingPkgs }
        if (deduped.isEmpty()) return emptyList()
        return deduped.filter { isSimilarToQueryOrAnchor(anchor, it, pageNumber) }
    }

    init {
        if (initialSuggested.isNotEmpty()) {
            warmSuggestedIcons(initialSuggested)
        }
        viewModelScope.launch(Dispatchers.IO) {
            SettingsRepository.settings.collect { settings ->
                val enabled = settings.enableArchivedApps
                val prevEnabled = _uiState.value.archivedAppsEnabled
                if (prevEnabled != enabled) {
                    clearFilterResultsCache()
                }
                val wasArchive = _uiState.value.sourceFilter == SearchSourceFilter.ARCHIVE
                _uiState.update { state ->
                    val nextFilter = if (!enabled && state.sourceFilter == SearchSourceFilter.ARCHIVE) {
                        SearchSourceFilter.RELEVANT
                    } else {
                        state.sourceFilter
                    }
                    state.copy(
                        archivedAppsEnabled = enabled,
                        sourceFilter = nextFilter,
                        fdroidFilterOnly = nextFilter == SearchSourceFilter.FDROID
                    )
                }
                if (!enabled && wasArchive) {
                    val submitted = _uiState.value.submittedQuery.trim()
                    if (submitted.isNotBlank()) {
                        onSubmitQuery(submitted)
                    } else {
                        _uiState.update {
                            it.copy(
                                mode = SearchMode.IdleBrowse,
                                results = emptyImmutableList(),
                                isSearching = false
                            )
                        }
                    }
                }
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            var lastEnabledRepoIds: Set<String>? = null
            com.ios27.appstore.data.repos.FdroidRepositoryManager
                .observeRepos(appContext)
                .collect { repos ->
                    val enabledRepos = repos.filter { it.enabled }
                    val enabledIds = enabledRepos.mapTo(HashSet(enabledRepos.size)) { it.id }
                    if (lastEnabledRepoIds != null && lastEnabledRepoIds != enabledIds) {
                        clearFilterResultsCache()
                    }
                    lastEnabledRepoIds = enabledIds
                    val anyEnabled = enabledRepos.isNotEmpty()
                    val labelKind = resolveFossFilterLabelKind(
                        enabledRepos.map { it.id to it.baseUrl }
                    )
                    val wasFdroidOnly = _uiState.value.sourceFilter == SearchSourceFilter.FDROID
                    _uiState.update { state ->
                        val nextFilter = if (!anyEnabled && state.sourceFilter == SearchSourceFilter.FDROID) {
                            SearchSourceFilter.RELEVANT
                        } else {
                            state.sourceFilter
                        }
                        state.copy(
                            hasFdroidReposEnabled = anyEnabled,
                            fossFilterLabelKind = labelKind,
                            sourceFilter = nextFilter,
                            fdroidFilterOnly = nextFilter == SearchSourceFilter.FDROID
                        )
                    }
                    if (!anyEnabled && wasFdroidOnly) {
                        val submitted = _uiState.value.submittedQuery.trim()
                        if (submitted.isNotBlank()) {
                            onSubmitQuery(submitted)
                        } else {
                            _uiState.update {
                                it.copy(
                                    mode = SearchMode.IdleBrowse,
                                    results = emptyImmutableList(),
                                    isSearching = false
                                )
                            }
                        }
                    }
                }
        }
        warmBrowseTileIcons(baseTiles)
        loadInitialData()
        observeInstallStateChanges()
        observeRegionChanges()
        observeAccountChanges()
        observeConnectivityRecovery()
    }

    private fun observeConnectivityRecovery() {
        viewModelScope.launch {
            NetworkMonitor.isOnline
                .drop(1)
                .distinctUntilChanged()
                .collect { online ->
                    if (online) {
                        val state = _uiState.value
                        if (state.suggestedApps.isEmpty()) {
                            loadInitialData(forceRefresh = false)
                        }
                        when (state.mode) {
                            SearchMode.Results,
                            SearchMode.Searching -> {
                                if (state.results.isEmpty() && state.submittedQuery.isNotBlank()) {
                                    onSubmitQuery(state.submittedQuery)
                                }
                            }
                            SearchMode.CategoryDrillDown -> {
                                val tile = state.drillDownTile
                                if (tile != null && state.drillDownApps.isEmpty()) {
                                    if (tile.id == "search_suggested") onOpenSuggested()
                                    else onOpenBrowseTile(tile)
                                }
                            }
                            SearchMode.ActiveTyping -> {
                                if (state.query.isNotBlank() && state.suggestions.isEmpty()) {
                                    triggerAutocomplete(state.query, debounceMs = 0L)
                                }
                            }
                            SearchMode.IdleBrowse -> Unit
                        }
                    } else {
                        autocompleteJob?.cancel()
                        searchJob?.cancel()
                        drillDownJob?.cancel()
                        _uiState.update {
                            it.copy(
                                isLoadingSuggested = false,
                                isLoadingSuggestions = false,
                                isSearching = false,
                                isLoadingDrillDown = false
                            )
                        }
                    }
                }
        }
    }

    fun retryInitialLoad() {
        loadInitialData(forceRefresh = true)
    }

    fun retryActiveRequest() {
        val state = _uiState.value
        when (state.mode) {
            SearchMode.Results,
            SearchMode.Searching -> {
                val query = state.submittedQuery.ifBlank { state.query }
                if (query.isNotBlank()) onSubmitQuery(query)
            }
            SearchMode.CategoryDrillDown -> {
                val tile = state.drillDownTile
                if (tile?.id == "search_suggested") onOpenSuggested()
                else if (tile != null) onOpenBrowseTile(tile)
            }
            else -> loadInitialData(forceRefresh = true)
        }
    }

    private fun observeAccountChanges() {
        viewModelScope.launch {
            GooglePlayAuthManager.accountChangeVersion
                .drop(1)
                .collect {
                    handleStoreContextChanged()
                }
        }
    }

    private fun observeRegionChanges() {
        viewModelScope.launch {
            SettingsRepository.regionChangeCounter
                .drop(1)
                .collect {
                    handleStoreContextChanged()
                }
        }
    }

    private fun handleStoreContextChanged() {
        autocompleteJob?.cancel()
        searchJob?.cancel()
        loadMoreJob?.cancel()
        drillDownJob?.cancel()
        clearFilterResultsCache()
        searchRepository.invalidateCaches()
        val refreshedTiles = searchRepository.buildBaseBrowseTiles()
        _uiState.update { cur ->
            cur.copy(
                suggestedApps = emptyImmutableList(),
                isLoadingSuggested = true,
                browseTiles = refreshedTiles.toImmutableList(),
                suggestions = emptyImmutableList(),
                results = emptyImmutableList(),
                drillDownApps = emptyImmutableList()
            )
        }
        val state = _uiState.value
        if (state.mode == SearchMode.CategoryDrillDown && state.drillDownTile != null) {
            if (state.drillDownTile.id == "search_suggested") {
                onOpenSuggested()
            } else {
                onOpenBrowseTile(state.drillDownTile)
            }
        } else if (state.mode == SearchMode.Results && state.submittedQuery.isNotBlank()) {
            onSubmitQuery(state.submittedQuery)
        }
        loadInitialData(forceRefresh = true)
    }

    private fun loadInitialData(forceRefresh: Boolean = false) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { InstalledPackageMonitor.ensureStarted(appContext) }
            }
            val recents = withContext(Dispatchers.IO) {
                searchRepository.getRecentSearches()
            }
            if (!recentTouchedByUser) {
                _uiState.update { it.copy(recentSearches = recents.toImmutableList()) }
            }

            // Always hydrate valid disk snapshot FIRST (even before NetworkMonitor settles or offline).
            if (!forceRefresh && _uiState.value.suggestedApps.isEmpty()) {
                val diskSuggested = runCatching { searchRepository.loadSuggestedDiskSnapshot() }
                    .getOrNull()
                if (!diskSuggested.isNullOrEmpty()) {
                    val resolvedDisk = applyInstalledSnapshot(diskSuggested)
                    val diskTiles = searchRepository.buildBaseBrowseTiles()
                    _uiState.update {
                        it.copy(
                            suggestedApps = resolvedDisk.toImmutableList(),
                            isLoadingSuggested = false,
                            browseTiles = diskTiles.toImmutableList()
                        )
                    }
                    warmSuggestedIcons(resolvedDisk)
                    warmBrowseTileIcons(diskTiles)
                }
            }

            if (!NetworkMonitor.isOnline.value) {
                _uiState.update { it.copy(isLoadingSuggested = false) }
                return@launch
            }

            val hasVisibleSuggested = _uiState.value.suggestedApps.isNotEmpty()
            val currentTiles = _uiState.value.browseTiles
            val needsTileIcons = forceRefresh || currentTiles.any {
                it.kind == SearchBrowseTileKind.COLLECTION_DUAL_ICON && it.collectionIconUrls.size < 2
            }

            // If Suggested apps are already hydrated from cache and this isn't an explicit refresh,
            // keep visible Suggested list calm (only fill missing tile icons if needed).
            val shouldFetchSuggested = forceRefresh || !hasVisibleSuggested
            val suggestedDeferred = if (shouldFetchSuggested) {
                async {
                    try {
                        searchRepository.loadSuggestedApps(forceRefresh = forceRefresh)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        emptyList()
                    }
                }
            } else {
                null
            }
            val tilesDeferred = if (needsTileIcons) {
                async {
                    try {
                        searchRepository.resolveBrowseTileIcons(currentTiles)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        currentTiles
                    }
                }
            } else {
                null
            }

            if (suggestedDeferred != null) {
                val suggested = suggestedDeferred.await()
                if (suggested.isNotEmpty() || _uiState.value.suggestedApps.isEmpty()) {
                    val resolved = applyInstalledSnapshot(suggested)
                    _uiState.update {
                        it.copy(
                            suggestedApps = resolved.toImmutableList(),
                            isLoadingSuggested = false
                        )
                    }
                    warmSuggestedIcons(resolved)
                } else {
                    _uiState.update { it.copy(isLoadingSuggested = false) }
                }
            } else {
                _uiState.update { it.copy(isLoadingSuggested = false) }
            }

            if (tilesDeferred != null) {
                val hydratedTiles = tilesDeferred.await()
                _uiState.update { it.copy(browseTiles = hydratedTiles.toImmutableList()) }
                warmBrowseTileIcons(hydratedTiles)
            }
        }
    }

    private fun observeInstallStateChanges() {
        viewModelScope.launch {
            @Suppress("OPT_IN_USAGE")
            InstalledPackageMonitor.installedVersions
                .drop(1)
                .distinctUntilChanged()
                .debounce(120L)
                .collect { versions ->
                    refreshInstallStates(versions)
                }
        }
        viewModelScope.launch {
            InstallManager.progress
                .filter { it.phase == InstallPhase.SUCCESS }
                .collect {
                    withContext(Dispatchers.IO) {
                        runCatching { InstalledPackageMonitor.refreshPackageSync(appContext, it.packageName) }
                    }
                    refreshInstallStates(InstalledPackageMonitor.currentInstalledVersions())
                }
        }
    }

    private fun refreshInstallStates(versions: Map<String, Long>?) {
        val snapshot = versions ?: InstalledPackageMonitor.currentInstalledVersions() ?: return
        _uiState.update { state ->
            state.copy(
                suggestedApps = state.suggestedApps
                    .map { SearchRepository.resolveAppInstallState(it, snapshot) }
                    .toImmutableList(),
                results = state.results
                    .map { item -> item.copy(app = SearchRepository.resolveAppInstallState(item.app, snapshot)) }
                    .toImmutableList(),
                drillDownApps = state.drillDownApps
                    .map { SearchRepository.resolveAppInstallState(it, snapshot) }
                    .toImmutableList()
            )
        }
    }

    private fun applyInstalledSnapshot(apps: List<AppInfo>): List<AppInfo> {
        val snapshot = InstalledPackageMonitor.currentInstalledVersions() ?: return apps
        return apps.map { SearchRepository.resolveAppInstallState(it, snapshot) }
    }

    private var lastHandledAutoFocusToken: Long = 0L
    private var lastHandledDeepLinkQueryVersion: Long = 0L

    /**
     * Consumes a Search-tab auto-focus token exactly once across `NavHost` push/pop
     * transitions (such as opening `AppDetailScreen` from Search Results and pressing Back).
     * Never hijacks active `Results`, `Searching`, or `CategoryDrillDown` states back into
     * `ActiveTyping`.
     */
    fun consumeAutoFocusToken(token: Long, autoFocusEnabled: Boolean): Boolean {
        val decision = evaluateAutoFocusToken(
            token = token,
            lastHandledToken = lastHandledAutoFocusToken,
            autoFocusEnabled = autoFocusEnabled,
            currentMode = _uiState.value.mode
        )
        if (decision.markHandled) {
            lastHandledAutoFocusToken = token
        }
        if (decision.shouldFocusSearchBar) {
            onSearchBarFocused()
            return true
        }
        return false
    }

    fun consumeDeepLinkQueryVersion(version: Long): Boolean {
        if (version <= 0L || version == lastHandledDeepLinkQueryVersion) return false
        lastHandledDeepLinkQueryVersion = version
        return true
    }

    fun onSearchBarFocused() {
        drillDownJob?.cancel()
        val currentQuery = _uiState.value.query
        _uiState.update {
            it.copy(
                mode = SearchMode.ActiveTyping,
                drillDownTile = null,
                drillDownApps = emptyImmutableList(),
                isLoadingDrillDown = false
            )
        }
        if (currentQuery.isNotBlank() && _uiState.value.suggestions.isEmpty()) {
            triggerAutocomplete(currentQuery, debounceMs = 0L)
        }
    }

    fun onQueryChange(newQuery: String) {
        autocompleteJob?.cancel()
        searchJob?.cancel()
        if (newQuery.isBlank()) {
            _uiState.update {
                it.copy(
                    mode = SearchMode.ActiveTyping,
                    query = newQuery,
                    suggestions = emptyImmutableList(),
                    isLoadingSuggestions = false,
                    isSearching = false
                )
            }
            return
        }
        _uiState.update {
            it.copy(
                mode = SearchMode.ActiveTyping,
                query = newQuery,
                isLoadingSuggestions = true,
                isSearching = false
            )
        }
        triggerAutocomplete(newQuery, debounceMs = AUTOCOMPLETE_DEBOUNCE_MS)
    }

    private fun triggerAutocomplete(querySnapshot: String, debounceMs: Long) {
        autocompleteJob?.cancel()
        if (!NetworkMonitor.isOnline.value) {
            _uiState.update { it.copy(isLoadingSuggestions = false) }
            return
        }
        autocompleteJob = viewModelScope.launch {
            if (debounceMs > 0L) delay(debounceMs)
            val fetched = runCatching {
                searchRepository.fetchAutocompleteSuggestions(querySnapshot, limit = AUTOCOMPLETE_LIMIT)
            }.getOrDefault(emptyList())
            val state = _uiState.value
            if (state.mode == SearchMode.ActiveTyping && state.query == querySnapshot) {
                _uiState.update {
                    it.copy(
                        suggestions = fetched.toImmutableList(),
                        isLoadingSuggestions = false
                    )
                }
            }
        }
    }

    fun onClearQuery() {
        autocompleteJob?.cancel()
        searchJob?.cancel()
        _uiState.update {
            it.copy(
                mode = SearchMode.ActiveTyping,
                query = "",
                suggestions = emptyImmutableList(),
                isLoadingSuggestions = false,
                isSearching = false
            )
        }
    }

    fun onCancelSearch() {
        autocompleteJob?.cancel()
        searchJob?.cancel()
        loadMoreJob?.cancel()
        drillDownJob?.cancel()
        filterHydrationJob?.cancel()
        currentRawResults = emptyList()
        _uiState.update {
            it.copy(
                mode = SearchMode.IdleBrowse,
                query = "",
                submittedQuery = "",
                suggestions = emptyImmutableList(),
                isLoadingSuggestions = false,
                results = emptyImmutableList(),
                rawResultCount = 0,
                advancedFilters = SearchAdvancedFilters.Default,
                isHydratingFilters = false,
                isSearching = false,
                drillDownTile = null,
                drillDownApps = emptyImmutableList(),
                isLoadingDrillDown = false
            )
        }
    }

    fun onSubmitQuery(queryToRun: String = uiState.value.query) {
        val trimmed = queryToRun.trim()
        if (trimmed.isEmpty()) return

        autocompleteJob?.cancel()
        searchJob?.cancel()
        loadMoreJob?.cancel()
        drillDownJob?.cancel()
        hasUserScrolledResults = false
        recentTouchedByUser = true
        val normQuery = trimmed.lowercase(java.util.Locale.ROOT)
        synchronized(filterResultsCacheLock) {
            if (cachedFilterQueryNorm != null && cachedFilterQueryNorm != normQuery) {
                filterResultsCache.clear()
                cachedFilterQueryNorm = null
            }
        }

        if (!NetworkMonitor.isOnline.value) {
            searchJob = viewModelScope.launch {
                val fdroidPage = runCatching {
                    com.ios27.appstore.data.repos.FdroidRepositoryManager.searchEnabledAppsPaged(
                        context = appContext,
                        query = trimmed,
                        limit = FDROID_PAGE_SIZE,
                        offset = 0
                    )
                }.getOrDefault(
                    com.ios27.appstore.data.repos.FdroidRepositoryManager.FdroidPagedApps(
                        apps = emptyList(),
                        nextOffset = 0,
                        hasMore = false
                    )
                )
                val mappedFdroid = mapFdroidAppsToSearchItems(fdroidPage.apps)
                val activeFilter = _uiState.value.sourceFilter
                currentRawResults = mappedFdroid
                putFilterPageState(
                    query = trimmed,
                    filter = activeFilter,
                    state = CachedFilterPageState(
                        items = mappedFdroid,
                        fdroidOffset = fdroidPage.nextOffset,
                        fdroidHasMore = fdroidPage.hasMore,
                        pagesLoaded = 1,
                        hasMore = fdroidPage.hasMore
                    )
                )
                _uiState.update {
                    it.copy(
                        mode = SearchMode.Results,
                        query = trimmed,
                        submittedQuery = trimmed,
                        suggestions = emptyImmutableList(),
                        isLoadingSuggestions = false,
                        results = applyAdvancedFilters(mappedFdroid, it.advancedFilters, activeFilter).toImmutableList(),
                        rawResultCount = mappedFdroid.size,
                        isSearching = false,
                        isLoadingMore = false,
                        hasMoreResults = fdroidPage.hasMore,
                        hasFdroidReposEnabled = it.hasFdroidReposEnabled || mappedFdroid.isNotEmpty(),
                        drillDownTile = null,
                        drillDownApps = emptyImmutableList(),
                        isLoadingDrillDown = false
                    )
                }
            }
            return
        }

        _uiState.update {
            it.copy(
                mode = SearchMode.Searching,
                query = trimmed,
                submittedQuery = trimmed,
                suggestions = emptyImmutableList(),
                isLoadingSuggestions = false,
                results = emptyImmutableList(),
                isSearching = true,
                isLoadingMore = false,
                hasMoreResults = false,
                drillDownTile = null,
                drillDownApps = emptyImmutableList(),
                isLoadingDrillDown = false
            )
        }

        searchJob = viewModelScope.launch {
            launch(Dispatchers.IO) {
                val updatedRecents = runCatching { searchRepository.addRecentSearch(trimmed) }
                    .getOrNull()
                if (updatedRecents != null) {
                    _uiState.update { it.copy(recentSearches = updatedRecents.toImmutableList()) }
                }
            }

            val activeFilter = _uiState.value.sourceFilter
            val unifiedArchiveDeferred = if (activeFilter == SearchSourceFilter.ALL_SOURCES && _uiState.value.archivedAppsEnabled) {
                async(Dispatchers.IO) {
                    runCatching {
                        com.ios27.appstore.data.remote.archive.ArchiveAppsClient.searchPage(
                            query = trimmed,
                            aptoideOffset = 0
                        )
                    }.getOrDefault(
                        com.ios27.appstore.data.remote.archive.ArchiveAppsClient.ArchiveSearchPage(
                            apps = emptyList(),
                            nextAptoideOffset = 0,
                            hasMore = false
                        )
                    )
                }
            } else {
                null
            }

            var playNextToken: String? = null
            var playAnchor: SearchRelevanceAnchor? = null
            var fdroidOffset = 0
            var fdroidHasMore = false
            var archiveOffset = 0
            var archiveHasMore = false

            val combinedResults: List<SearchResultItem> = when (activeFilter) {
                SearchSourceFilter.ARCHIVE -> {
                    val archiveApps = if (_uiState.value.archivedAppsEnabled) {
                        val rawArchiveDeferred = async(Dispatchers.IO) {
                            runCatching {
                                com.ios27.appstore.data.remote.archive.ArchiveAppsClient.searchPage(
                                    query = trimmed,
                                    aptoideOffset = 0
                                )
                            }.getOrDefault(
                                com.ios27.appstore.data.remote.archive.ArchiveAppsClient.ArchiveSearchPage(
                                    apps = emptyList(),
                                    nextAptoideOffset = 0,
                                    hasMore = false
                                )
                            )
                        }
                        val livePlayHintDeferred = async(Dispatchers.IO) {
                            withTimeoutOrNull(4_000L) {
                                runCatching {
                                    searchRepository.searchPrimary(trimmed, limit = 25)
                                        .mapTo(HashSet()) { it.app.packageName }
                                }.getOrDefault(emptySet())
                            }.orEmpty()
                        }
                        val archivePage = rawArchiveDeferred.await()
                        val livePlayHint = livePlayHintDeferred.await()
                        archiveOffset = archivePage.nextAptoideOffset
                        val filtered = com.ios27.appstore.data.remote.archive.ArchiveAppsClient.filterOutLivePlayApps(
                            context = appContext,
                            candidates = archivePage.apps,
                            livePlayPackagesHint = livePlayHint
                        )
                        archiveHasMore = archivePage.hasMore && archiveOffset > 0
                        filtered
                    } else {
                        emptyList()
                    }
                    archiveApps.forEach {
                        com.ios27.appstore.data.remote.archive.ArchiveMetadataCache.putArchivedApp(it)
                    }
                    mapArchiveAppsToSearchItems(archiveApps)
                }
                SearchSourceFilter.FDROID -> {
                    val fdroidPage = runCatching {
                        com.ios27.appstore.data.repos.FdroidRepositoryManager.searchEnabledAppsPaged(
                            context = appContext,
                            query = trimmed,
                            limit = FDROID_PAGE_SIZE,
                            offset = 0
                        )
                    }.getOrDefault(
                        com.ios27.appstore.data.repos.FdroidRepositoryManager.FdroidPagedApps(
                            apps = emptyList(),
                            nextOffset = 0,
                            hasMore = false
                        )
                    )
                    fdroidOffset = fdroidPage.nextOffset
                    fdroidHasMore = fdroidPage.hasMore
                    mapFdroidAppsToSearchItems(fdroidPage.apps)
                }
                SearchSourceFilter.ALL_SOURCES -> {
                    val fdroidDeferred = if (_uiState.value.hasFdroidReposEnabled) {
                        async(Dispatchers.IO) {
                            runCatching {
                                com.ios27.appstore.data.repos.FdroidRepositoryManager.searchEnabledAppsPaged(
                                    context = appContext,
                                    query = trimmed,
                                    limit = FDROID_PAGE_SIZE,
                                    offset = 0
                                )
                            }.getOrDefault(
                                com.ios27.appstore.data.repos.FdroidRepositoryManager.FdroidPagedApps(
                                    apps = emptyList(),
                                    nextOffset = 0,
                                    hasMore = false
                                )
                            )
                        }
                    } else {
                        null
                    }
                    val githubDeferred = async(Dispatchers.IO) {
                        runCatching {
                            searchTrackedGitHubApps(trimmed)
                        }.getOrDefault(emptyList())
                    }
                    val playPage = try {
                        searchRepository.searchPrimaryPaged(
                            query = trimmed,
                            pageToken = null,
                            limit = SEARCH_RESULTS_LIMIT
                        )
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        SearchRepository.PagedSearchResults(emptyList(), null)
                    }
                    playNextToken = playPage.nextPageToken
                    playAnchor = buildRelevanceAnchor(trimmed, playPage.items)
                    val fdroidPage = fdroidDeferred?.await()
                        ?: com.ios27.appstore.data.repos.FdroidRepositoryManager.FdroidPagedApps(
                            apps = emptyList(),
                            nextOffset = 0,
                            hasMore = false
                        )
                    fdroidOffset = fdroidPage.nextOffset
                    fdroidHasMore = fdroidPage.hasMore
                    val fdroidResults = mapFdroidAppsToSearchItems(fdroidPage.apps)
                    val githubResults = mapGitHubAppsToSearchItems(githubDeferred.await())
                    rankAllSourcesResults(
                        query = trimmed,
                        items = playPage.items + fdroidResults + githubResults
                    )
                }
                SearchSourceFilter.RELEVANT -> {
                    // Pure Google Play ONLY (zero F-Droid/FOSS, zero Archive, zero GitHub).
                    val playPage = try {
                        searchRepository.searchPrimaryPaged(
                            query = trimmed,
                            pageToken = null,
                            limit = SEARCH_RESULTS_LIMIT
                        )
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        SearchRepository.PagedSearchResults(emptyList(), null)
                    }
                    playNextToken = playPage.nextPageToken
                    playAnchor = buildRelevanceAnchor(trimmed, playPage.items)
                    playPage.items
                }
            }

            val snapshot = InstalledPackageMonitor.currentInstalledVersions()
            val resolvedPrimary = if (snapshot != null) {
                combinedResults.map { item ->
                    item.copy(app = SearchRepository.resolveAppInstallState(item.app, snapshot))
                }
            } else {
                combinedResults
            }

            val initialHasMore = when (activeFilter) {
                SearchSourceFilter.RELEVANT -> playNextToken != null && resolvedPrimary.isNotEmpty()
                SearchSourceFilter.FDROID -> fdroidHasMore
                SearchSourceFilter.ARCHIVE -> archiveHasMore
                SearchSourceFilter.ALL_SOURCES -> playNextToken != null || fdroidHasMore || archiveHasMore
            }

            val current = _uiState.value
            if (current.submittedQuery == trimmed &&
                (current.mode == SearchMode.Searching || current.mode == SearchMode.Results)
            ) {
                currentRawResults = resolvedPrimary
                putFilterPageState(
                    query = trimmed,
                    filter = activeFilter,
                    state = CachedFilterPageState(
                        items = resolvedPrimary,
                        playNextToken = playNextToken,
                        playAnchor = playAnchor,
                        fdroidOffset = fdroidOffset,
                        fdroidHasMore = fdroidHasMore,
                        archiveOffset = archiveOffset,
                        archiveHasMore = archiveHasMore,
                        pagesLoaded = 1,
                        hasMore = initialHasMore
                    )
                )
                _uiState.update {
                    it.copy(
                        mode = SearchMode.Results,
                        results = applyAdvancedFilters(resolvedPrimary, it.advancedFilters, activeFilter).toImmutableList(),
                        rawResultCount = resolvedPrimary.size,
                        isSearching = false,
                        isLoadingMore = false,
                        hasMoreResults = initialHasMore
                    )
                }
                maybeLaunchFilterHydration(trimmed, activeFilter)

                // Progressive non-blocking screenshot & HD icon enrichment for Archive results.
                if (activeFilter == SearchSourceFilter.ARCHIVE && resolvedPrimary.isNotEmpty()) {
                    launchArchivePreviewEnrichment(
                        scope = this,
                        items = resolvedPrimary.take(20),
                        submittedQuery = trimmed,
                        expectedFilter = SearchSourceFilter.ARCHIVE
                    )
                }

                // For unified All Sources, merge Archive/Regional results deterministically once ready.
                if (activeFilter == SearchSourceFilter.ALL_SOURCES && unifiedArchiveDeferred != null) {
                    launch(Dispatchers.IO) {
                        val archivePage = runCatching { unifiedArchiveDeferred.await() }
                            .getOrDefault(
                                com.ios27.appstore.data.remote.archive.ArchiveAppsClient.ArchiveSearchPage(
                                    apps = emptyList(),
                                    nextAptoideOffset = 0,
                                    hasMore = false
                                )
                            )
                        val existingPlayPkgs = currentRawResults
                            .filter { it.app.source.equals("play", ignoreCase = true) }
                            .mapTo(HashSet()) { it.app.packageName }
                        val filteredArchive = if (archivePage.apps.isNotEmpty()) {
                            com.ios27.appstore.data.remote.archive.ArchiveAppsClient.filterOutLivePlayApps(
                                context = appContext,
                                candidates = archivePage.apps,
                                livePlayPackagesHint = existingPlayPkgs
                            )
                        } else {
                            emptyList()
                        }
                        val nextArchOffset = archivePage.nextAptoideOffset
                        val nextArchHasMore = archivePage.hasMore && filteredArchive.isNotEmpty()

                        if (filteredArchive.isEmpty()) {
                            val existingCache = getFilterPageState(trimmed, SearchSourceFilter.ALL_SOURCES)
                            if (existingCache != null) {
                                val updatedHasMore = (existingCache.playNextToken != null ||
                                    existingCache.fdroidHasMore ||
                                    nextArchHasMore) && existingCache.pagesLoaded < MAX_PAGINATION_PAGES
                                putFilterPageState(
                                    query = trimmed,
                                    filter = SearchSourceFilter.ALL_SOURCES,
                                    state = existingCache.copy(
                                        archiveOffset = nextArchOffset,
                                        archiveHasMore = nextArchHasMore,
                                        hasMore = updatedHasMore
                                    )
                                )
                            }
                            return@launch
                        }

                        filteredArchive.forEach {
                            com.ios27.appstore.data.remote.archive.ArchiveMetadataCache.putArchivedApp(it)
                        }
                        val latestSnap = InstalledPackageMonitor.currentInstalledVersions()
                        val archiveItems = mapArchiveAppsToSearchItems(filteredArchive).map { item ->
                            if (latestSnap != null) {
                                item.copy(app = SearchRepository.resolveAppInstallState(item.app, latestSnap))
                            } else {
                                item
                            }
                        }

                        var mergedArchiveAdded: List<SearchResultItem> = emptyList()
                        var mergedAllSourcesSnapshot: List<SearchResultItem>? = null
                        _uiState.update { state ->
                            if (state.submittedQuery != trimmed ||
                                state.sourceFilter != SearchSourceFilter.ALL_SOURCES ||
                                state.mode != SearchMode.Results
                            ) {
                                return@update state
                            }
                            val baseRaw = currentRawResults
                            val livePkgs = baseRaw.mapTo(HashSet(baseRaw.size)) { it.app.packageName }
                            val toAppend = archiveItems.filter { it.app.packageName !in livePkgs }
                            if (toAppend.isEmpty()) return@update state
                            mergedArchiveAdded = toAppend
                            val nextRaw = if (!hasUserScrolledResults) {
                                rankAllSourcesResults(trimmed, baseRaw + toAppend)
                            } else {
                                baseRaw + rankAllSourcesResults(trimmed, toAppend)
                            }
                            currentRawResults = nextRaw
                            mergedAllSourcesSnapshot = nextRaw
                            val existingCache = getFilterPageState(trimmed, SearchSourceFilter.ALL_SOURCES)
                            val updatedHasMore = ((existingCache?.playNextToken != null) ||
                                (existingCache?.fdroidHasMore == true) ||
                                nextArchHasMore) && (existingCache?.pagesLoaded ?: 1) < MAX_PAGINATION_PAGES
                            state.copy(
                                results = applyAdvancedFilters(nextRaw, state.advancedFilters, SearchSourceFilter.ALL_SOURCES).toImmutableList(),
                                rawResultCount = nextRaw.size,
                                hasMoreResults = updatedHasMore
                            )
                        }
                        mergedAllSourcesSnapshot?.let { snapshotList ->
                            val existingCache = getFilterPageState(trimmed, SearchSourceFilter.ALL_SOURCES)
                            val updatedHasMore = ((existingCache?.playNextToken != null) ||
                                (existingCache?.fdroidHasMore == true) ||
                                nextArchHasMore) && (existingCache?.pagesLoaded ?: 1) < MAX_PAGINATION_PAGES
                            putFilterPageState(
                                query = trimmed,
                                filter = SearchSourceFilter.ALL_SOURCES,
                                state = (existingCache ?: CachedFilterPageState(items = snapshotList)).copy(
                                    items = snapshotList,
                                    archiveOffset = nextArchOffset,
                                    archiveHasMore = nextArchHasMore,
                                    hasMore = updatedHasMore
                                )
                            )
                        }
                        if (mergedArchiveAdded.isNotEmpty()) {
                            warmSearchResultIcons(mergedArchiveAdded)
                            launchArchivePreviewEnrichment(
                                scope = this,
                                items = mergedArchiveAdded.take(15),
                                submittedQuery = trimmed,
                                expectedFilter = SearchSourceFilter.ALL_SOURCES
                            )
                        }
                    }
                }
                warmSearchResultIcons(resolvedPrimary)
            } else {
                return@launch
            }

            // Archive & F-Droid results use their own metadata; never overwrite with Play enricher!
            if (resolvedPrimary.isEmpty() ||
                activeFilter == SearchSourceFilter.ARCHIVE ||
                activeFilter == SearchSourceFilter.FDROID
            ) {
                return@launch
            }

            try {
                searchRepository.enrichSearchResults(trimmed, resolvedPrimary).collect { enrichedList ->
                    val liveState = _uiState.value
                    if (liveState.mode != SearchMode.Results ||
                        liveState.submittedQuery != trimmed ||
                        liveState.sourceFilter != activeFilter
                    ) {
                        return@collect
                    }
                    val latestInstalled = InstalledPackageMonitor.currentInstalledVersions()
                    val enrichedByPkg = enrichedList.associate { item ->
                        val resolved = if (latestInstalled != null) {
                            item.copy(app = SearchRepository.resolveAppInstallState(item.app, latestInstalled))
                        } else {
                            item
                        }
                        resolved.app.packageName to resolved
                    }
                    var updatedEnrichedSnapshot: List<SearchResultItem>? = null
                    _uiState.update { state ->
                        if (state.mode == SearchMode.Results &&
                            state.submittedQuery == trimmed &&
                            state.sourceFilter == activeFilter
                        ) {
                            val nextRaw = currentRawResults.map { existing ->
                                if (existing.app.source.equals("play", ignoreCase = true)) {
                                    enrichedByPkg[existing.app.packageName] ?: existing
                                } else {
                                    existing
                                }
                            }
                            currentRawResults = nextRaw
                            updatedEnrichedSnapshot = nextRaw
                            state.copy(
                                results = applyAdvancedFilters(nextRaw, state.advancedFilters, activeFilter).toImmutableList(),
                                rawResultCount = nextRaw.size
                            )
                        } else {
                            state
                        }
                    }
                    updatedEnrichedSnapshot?.let { snapshotList ->
                        updateCachedItems(trimmed, activeFilter, snapshotList)
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Keep Phase 1 primary results intact on non-fatal background enrichment failures.
            }
        }
    }

    fun onVoiceResult(spokenText: String) {
        val trimmed = spokenText.trim()
        if (trimmed.isNotEmpty()) {
            onSubmitQuery(trimmed)
        }
    }

    fun onSelectRecentSearch(term: String) {
        val trimmed = term.trim()
        if (trimmed.isNotEmpty()) {
            onSubmitQuery(trimmed)
        }
    }

    fun onClearRecentSearches() {
        recentTouchedByUser = true
        _uiState.update { it.copy(recentSearches = emptyImmutableList()) }
        viewModelScope.launch(Dispatchers.IO) {
            searchRepository.clearRecentSearches()
        }
    }

    fun onOpenSuggested() {
        autocompleteJob?.cancel()
        searchJob?.cancel()
        drillDownJob?.cancel()

        val suggestedTile = SearchBrowseTile(
            id = "search_suggested",
            title = "Suggested",
            feedKey = "suggested",
            kind = SearchBrowseTileKind.ICON_3D,
            gradientStartArgb = 0xFF007AFFL,
            gradientEndArgb = 0xFF0051D5L,
            isRankedChart = false
        )
        val current = _uiState.value
        if (current.suggestedApps.isNotEmpty()) {
            val resolved = applyInstalledSnapshot(current.suggestedApps)
            _uiState.update {
                it.copy(
                    mode = SearchMode.CategoryDrillDown,
                    drillDownTile = suggestedTile,
                    drillDownApps = resolved.toImmutableList(),
                    isLoadingDrillDown = false
                )
            }
            return
        }

        if (!NetworkMonitor.isOnline.value) {
            _uiState.update {
                it.copy(
                    mode = SearchMode.CategoryDrillDown,
                    drillDownTile = suggestedTile,
                    drillDownApps = emptyImmutableList(),
                    isLoadingDrillDown = false
                )
            }
            return
        }

        val requestSeq = ++drillDownRequestSeq
        _uiState.update {
            it.copy(
                mode = SearchMode.CategoryDrillDown,
                drillDownTile = suggestedTile,
                drillDownApps = emptyImmutableList(),
                isLoadingDrillDown = true
            )
        }

        drillDownJob = viewModelScope.launch {
            var resolvedApps: List<AppInfo> = emptyList()
            try {
                val apps = withTimeoutOrNull(DRILL_DOWN_TIMEOUT_MS) {
                    searchRepository.loadSuggestedApps(forceRefresh = true)
                }.orEmpty()
                resolvedApps = applyInstalledSnapshot(apps)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                resolvedApps = emptyList()
            } finally {
                if (drillDownRequestSeq == requestSeq) {
                    val latest = _uiState.value
                    if (latest.mode == SearchMode.CategoryDrillDown &&
                        latest.drillDownTile?.id == suggestedTile.id
                    ) {
                        _uiState.update {
                            it.copy(
                                drillDownApps = resolvedApps.toImmutableList(),
                                isLoadingDrillDown = false
                            )
                        }
                    } else {
                        _uiState.update { it.copy(isLoadingDrillDown = false) }
                    }
                }
            }
        }
    }

    fun onOpenBrowseTile(tile: SearchBrowseTile) {
        autocompleteJob?.cancel()
        searchJob?.cancel()
        drillDownJob?.cancel()

        if (!NetworkMonitor.isOnline.value) {
            _uiState.update {
                it.copy(
                    mode = SearchMode.CategoryDrillDown,
                    drillDownTile = tile,
                    drillDownApps = emptyImmutableList(),
                    isLoadingDrillDown = false
                )
            }
            return
        }

        val requestSeq = ++drillDownRequestSeq
        _uiState.update {
            it.copy(
                mode = SearchMode.CategoryDrillDown,
                drillDownTile = tile,
                drillDownApps = emptyImmutableList(),
                isLoadingDrillDown = true
            )
        }

        drillDownJob = viewModelScope.launch {
            var resolvedApps: List<AppInfo> = emptyList()
            try {
                val apps = withTimeoutOrNull(DRILL_DOWN_TIMEOUT_MS) {
                    searchRepository.loadBrowseTileApps(tile)
                }.orEmpty()
                resolvedApps = applyInstalledSnapshot(apps)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                resolvedApps = emptyList()
            } finally {
                if (drillDownRequestSeq == requestSeq) {
                    val current = _uiState.value
                    if (current.mode == SearchMode.CategoryDrillDown &&
                        current.drillDownTile?.id == tile.id
                    ) {
                        _uiState.update {
                            it.copy(
                                drillDownApps = resolvedApps.toImmutableList(),
                                isLoadingDrillDown = false
                            )
                        }
                    } else {
                        _uiState.update { it.copy(isLoadingDrillDown = false) }
                    }
                }
            }
        }
    }

    fun onBackFromDrillDown() {
        drillDownJob?.cancel()
        _uiState.update {
            it.copy(
                mode = SearchMode.IdleBrowse,
                drillDownTile = null,
                drillDownApps = emptyImmutableList(),
                isLoadingDrillDown = false
            )
        }
    }

    private fun warmSuggestedIcons(apps: List<AppInfo>) {
        if (apps.isEmpty()) return
        enqueueIconWarmup(
            urls = apps.take(12).mapNotNull { it.iconUrl },
            px = icon60Px,
            precision = Precision.EXACT
        )
    }

    private fun warmBrowseTileIcons(tiles: List<SearchBrowseTile>) {
        if (tiles.isEmpty()) return
        val urls = tiles.flatMap { it.collectionIconUrls }
        enqueueIconWarmup(
            urls = urls,
            px = icon40Px,
            precision = Precision.INEXACT
        )
    }

    private fun warmSearchResultIcons(items: List<SearchResultItem>) {
        if (items.isEmpty()) return
        enqueueIconWarmup(
            urls = items.take(10).mapNotNull { it.app.iconUrl },
            px = icon64Px,
            precision = Precision.INEXACT
        )
    }

    private fun enqueueIconWarmup(
        urls: List<String>,
        px: Int,
        precision: Precision
    ) {
        val loader = appContext.imageLoader
        urls.asSequence()
            .filter { it.isNotBlank() }
            .map { upgradePlayImageUrl(it, 256) }
            .distinct()
            .forEach { url ->
                val key = "$url|${px}x${px}"
                if (loader.memoryCache?.get(MemoryCache.Key(key)) != null) return@forEach
                loader.enqueue(
                    ImageRequest.Builder(appContext)
                        .data(url)
                        .size(px, px)
                        .precision(precision)
                        .scale(Scale.FILL)
                        .memoryCacheKey(key)
                        .memoryCachePolicy(CachePolicy.ENABLED)
                        .diskCachePolicy(CachePolicy.ENABLED)
                        .build()
                )
            }
    }

    fun setFdroidFilterOnly(onlyFdroid: Boolean) {
        setSourceFilter(if (onlyFdroid) SearchSourceFilter.FDROID else SearchSourceFilter.RELEVANT)
    }

    fun setSourceFilter(filter: SearchSourceFilter) {
        val effective = when (filter) {
            SearchSourceFilter.ARCHIVE -> if (_uiState.value.archivedAppsEnabled) filter else SearchSourceFilter.RELEVANT
            SearchSourceFilter.FDROID -> if (_uiState.value.hasFdroidReposEnabled) filter else SearchSourceFilter.RELEVANT
            SearchSourceFilter.ALL_SOURCES -> SearchSourceFilter.ALL_SOURCES
            SearchSourceFilter.RELEVANT -> SearchSourceFilter.RELEVANT
        }
        if (_uiState.value.sourceFilter == effective) return
        loadMoreJob?.cancel()
        filterHydrationJob?.cancel()
        hasUserScrolledResults = false
        _uiState.update {
            it.copy(
                sourceFilter = effective,
                fdroidFilterOnly = effective == SearchSourceFilter.FDROID,
                isLoadingMore = false,
                isHydratingFilters = false
            )
        }
        val submitted = _uiState.value.submittedQuery.trim()
        if (submitted.isNotBlank()) {
            val cachedState = getFilterPageState(submitted, effective)
            if (cachedState != null) {
                searchJob?.cancel()
                val snapshot = InstalledPackageMonitor.currentInstalledVersions()
                val resolvedCached = if (snapshot != null) {
                    cachedState.items.map { item ->
                        item.copy(app = SearchRepository.resolveAppInstallState(item.app, snapshot))
                    }
                } else {
                    cachedState.items
                }
                currentRawResults = resolvedCached
                _uiState.update {
                    it.copy(
                        mode = SearchMode.Results,
                        results = applyAdvancedFilters(resolvedCached, it.advancedFilters, effective).toImmutableList(),
                        rawResultCount = resolvedCached.size,
                        isSearching = false,
                        isLoadingMore = false,
                        hasMoreResults = cachedState.hasMore
                    )
                }
                maybeLaunchFilterHydration(submitted, effective)
            } else {
                onSubmitQuery(submitted)
            }
        } else if (effective == SearchSourceFilter.FDROID) {
            browseFdroidCatalog()
        } else if (effective == SearchSourceFilter.ARCHIVE) {
            searchJob?.cancel()
            currentRawResults = emptyList()
            _uiState.update {
                it.copy(
                    mode = SearchMode.Results,
                    results = emptyImmutableList(),
                    rawResultCount = 0,
                    isSearching = false,
                    isLoadingMore = false,
                    hasMoreResults = false
                )
            }
        }
    }

    fun loadMoreResults() {
        val state = _uiState.value
        if (loadMoreJob?.isActive == true ||
            state.isSearching ||
            state.isLoadingMore ||
            !state.hasMoreResults ||
            state.mode != SearchMode.Results
        ) {
            return
        }
        val query = state.submittedQuery.trim()
        val activeFilter = state.sourceFilter
        val pageState = getFilterPageState(query, activeFilter) ?: return
        if (!pageState.hasMore || pageState.pagesLoaded >= MAX_PAGINATION_PAGES) {
            _uiState.update { it.copy(hasMoreResults = false, isLoadingMore = false) }
            return
        }

        _uiState.update { it.copy(isLoadingMore = true) }

        loadMoreJob = viewModelScope.launch {
            try {
                val existingPkgs = currentRawResults.mapTo(HashSet()) { it.app.packageName }
                val snapshot = InstalledPackageMonitor.currentInstalledVersions()

                when (activeFilter) {
                    SearchSourceFilter.RELEVANT -> {
                        var currentToken = pageState.playNextToken
                        var currentPagesLoaded = pageState.pagesLoaded
                        if (currentToken.isNullOrBlank() || !NetworkMonitor.isOnline.value) {
                            finalizePaginationState(
                                query,
                                activeFilter,
                                pageState.copy(playNextToken = null, hasMore = false),
                                emptyList()
                            )
                            return@launch
                        }
                        val anchor = pageState.playAnchor
                            ?: buildRelevanceAnchor(query, _uiState.value.results)
                        var matchedItems: List<SearchResultItem> = emptyList()
                        var attempts = 0
                        while (attempts < 2 &&
                            !currentToken.isNullOrBlank() &&
                            currentPagesLoaded < MAX_PAGINATION_PAGES
                        ) {
                            attempts++
                            val nextPage = runCatching {
                                searchRepository.searchPrimaryPaged(
                                    query = query,
                                    pageToken = currentToken,
                                    limit = SEARCH_RESULTS_LIMIT
                                )
                            }.getOrDefault(SearchRepository.PagedSearchResults(emptyList(), null))
                            currentPagesLoaded++
                            if (nextPage.items.isEmpty()) {
                                currentToken = null
                                break
                            }
                            val filtered = filterPlayNextPageWithAnchor(
                                anchor = anchor,
                                existingPkgs = existingPkgs,
                                rawNextPage = nextPage.items,
                                pageNumber = currentPagesLoaded
                            )
                            currentToken = nextPage.nextPageToken
                            if (filtered.isNotEmpty()) {
                                matchedItems = filtered
                                break
                            }
                        }
                        val resolvedNew = if (snapshot != null) {
                            matchedItems.map { it.copy(app = SearchRepository.resolveAppInstallState(it.app, snapshot)) }
                        } else {
                            matchedItems
                        }
                        val nextHasMore = resolvedNew.isNotEmpty() &&
                            currentToken != null &&
                            currentPagesLoaded < MAX_PAGINATION_PAGES
                        finalizePaginationState(
                            query = query,
                            filter = activeFilter,
                            nextPageState = pageState.copy(
                                playNextToken = if (nextHasMore) currentToken else null,
                                playAnchor = anchor,
                                pagesLoaded = currentPagesLoaded,
                                hasMore = nextHasMore
                            ),
                            appended = resolvedNew
                        )
                        if (resolvedNew.isNotEmpty()) {
                            warmSearchResultIcons(resolvedNew)
                            enrichAppendedPlayItems(query, activeFilter, resolvedNew)
                        }
                    }

                    SearchSourceFilter.FDROID -> {
                        var currentOffset = pageState.fdroidOffset
                        var currentHasMore = pageState.fdroidHasMore
                        var currentPagesLoaded = pageState.pagesLoaded
                        var mappedNew: List<SearchResultItem> = emptyList()
                        var attempts = 0
                        while (attempts < 2 &&
                            currentHasMore &&
                            currentPagesLoaded < MAX_PAGINATION_PAGES
                        ) {
                            attempts++
                            val fdroidPage = runCatching {
                                if (query.isBlank()) {
                                    com.ios27.appstore.data.repos.FdroidRepositoryManager.getEnabledBrowseAppsPaged(
                                        context = appContext,
                                        limit = FDROID_PAGE_SIZE,
                                        offset = currentOffset
                                    )
                                } else {
                                    com.ios27.appstore.data.repos.FdroidRepositoryManager.searchEnabledAppsPaged(
                                        context = appContext,
                                        query = query,
                                        limit = FDROID_PAGE_SIZE,
                                        offset = currentOffset
                                    )
                                }
                            }.getOrDefault(
                                com.ios27.appstore.data.repos.FdroidRepositoryManager.FdroidPagedApps(
                                    apps = emptyList(),
                                    nextOffset = currentOffset,
                                    hasMore = false
                                )
                            )
                            currentPagesLoaded++
                            val progressed = fdroidPage.nextOffset > currentOffset
                            currentOffset = fdroidPage.nextOffset
                            currentHasMore = fdroidPage.hasMore && progressed
                            val mapped = mapFdroidAppsToSearchItems(fdroidPage.apps)
                                .filter { it.app.packageName !in existingPkgs }
                                .map { item ->
                                    if (snapshot != null) {
                                        item.copy(app = SearchRepository.resolveAppInstallState(item.app, snapshot))
                                    } else {
                                        item
                                    }
                                }
                            if (mapped.isNotEmpty()) {
                                mappedNew = mapped
                                break
                            }
                            if (!progressed) break
                        }
                        val nextHasMore = mappedNew.isNotEmpty() &&
                            currentHasMore &&
                            currentPagesLoaded < MAX_PAGINATION_PAGES
                        finalizePaginationState(
                            query = query,
                            filter = activeFilter,
                            nextPageState = pageState.copy(
                                fdroidOffset = currentOffset,
                                fdroidHasMore = nextHasMore,
                                pagesLoaded = currentPagesLoaded,
                                hasMore = nextHasMore
                            ),
                            appended = mappedNew
                        )
                        if (mappedNew.isNotEmpty()) warmSearchResultIcons(mappedNew)
                    }

                    SearchSourceFilter.ARCHIVE -> {
                        if (!pageState.archiveHasMore || pageState.archiveOffset <= 0 || !NetworkMonitor.isOnline.value) {
                            finalizePaginationState(
                                query,
                                activeFilter,
                                pageState.copy(archiveHasMore = false, hasMore = false),
                                emptyList()
                            )
                            return@launch
                        }
                        var currentOffset = pageState.archiveOffset
                        var currentHasMore = pageState.archiveHasMore
                        var currentPagesLoaded = pageState.pagesLoaded
                        var mappedNew: List<SearchResultItem> = emptyList()
                        var attempts = 0
                        while (attempts < 2 &&
                            currentHasMore &&
                            currentOffset > 0 &&
                            currentPagesLoaded < MAX_PAGINATION_PAGES
                        ) {
                            attempts++
                            val nextArchivePage = runCatching {
                                com.ios27.appstore.data.remote.archive.ArchiveAppsClient.searchPage(
                                    query = query,
                                    aptoideOffset = currentOffset
                                )
                            }.getOrDefault(
                                com.ios27.appstore.data.remote.archive.ArchiveAppsClient.ArchiveSearchPage(
                                    apps = emptyList(),
                                    nextAptoideOffset = 0,
                                    hasMore = false
                                )
                            )
                            currentPagesLoaded++
                            val progressed = nextArchivePage.nextAptoideOffset > currentOffset
                            currentOffset = nextArchivePage.nextAptoideOffset
                            currentHasMore = nextArchivePage.hasMore && progressed
                            val filtered = if (nextArchivePage.apps.isNotEmpty()) {
                                com.ios27.appstore.data.remote.archive.ArchiveAppsClient.filterOutLivePlayApps(
                                    context = appContext,
                                    candidates = nextArchivePage.apps,
                                    livePlayPackagesHint = existingPkgs
                                ).filterNot { it.packageName in existingPkgs }
                            } else {
                                emptyList()
                            }
                            if (filtered.isNotEmpty()) {
                                filtered.forEach {
                                    com.ios27.appstore.data.remote.archive.ArchiveMetadataCache.putArchivedApp(it)
                                }
                                mappedNew = mapArchiveAppsToSearchItems(filtered).map { item ->
                                    if (snapshot != null) {
                                        item.copy(app = SearchRepository.resolveAppInstallState(item.app, snapshot))
                                    } else {
                                        item
                                    }
                                }
                                break
                            }
                            if (!progressed) break
                        }
                        val nextHasMore = mappedNew.isNotEmpty() &&
                            currentHasMore &&
                            currentPagesLoaded < MAX_PAGINATION_PAGES
                        finalizePaginationState(
                            query = query,
                            filter = activeFilter,
                            nextPageState = pageState.copy(
                                archiveOffset = currentOffset,
                                archiveHasMore = nextHasMore,
                                pagesLoaded = currentPagesLoaded,
                                hasMore = nextHasMore
                            ),
                            appended = mappedNew
                        )
                        if (mappedNew.isNotEmpty()) {
                            warmSearchResultIcons(mappedNew)
                            launchArchivePreviewEnrichment(
                                scope = this,
                                items = mappedNew.take(15),
                                submittedQuery = query,
                                expectedFilter = SearchSourceFilter.ARCHIVE
                            )
                        }
                    }

                    SearchSourceFilter.ALL_SOURCES -> {
                        val anchor = pageState.playAnchor
                            ?: buildRelevanceAnchor(
                                query,
                                _uiState.value.results.filter { it.app.source.equals("play", ignoreCase = true) }
                            )
                        val nextPageNumber = pageState.pagesLoaded + 1

                        val playDeferred = if (!pageState.playNextToken.isNullOrBlank() && NetworkMonitor.isOnline.value) {
                            async(Dispatchers.IO) {
                                runCatching {
                                    searchRepository.searchPrimaryPaged(
                                        query = query,
                                        pageToken = pageState.playNextToken,
                                        limit = SEARCH_RESULTS_LIMIT
                                    )
                                }.getOrDefault(SearchRepository.PagedSearchResults(emptyList(), null))
                            }
                        } else null

                        val fdroidDeferred = if (pageState.fdroidHasMore && _uiState.value.hasFdroidReposEnabled) {
                            async(Dispatchers.IO) {
                                runCatching {
                                    com.ios27.appstore.data.repos.FdroidRepositoryManager.searchEnabledAppsPaged(
                                        context = appContext,
                                        query = query,
                                        limit = FDROID_PAGE_SIZE,
                                        offset = pageState.fdroidOffset
                                    )
                                }.getOrDefault(
                                    com.ios27.appstore.data.repos.FdroidRepositoryManager.FdroidPagedApps(
                                        apps = emptyList(),
                                        nextOffset = pageState.fdroidOffset,
                                        hasMore = false
                                    )
                                )
                            }
                        } else null

                        val archiveDeferred = if (pageState.archiveHasMore &&
                            pageState.archiveOffset > 0 &&
                            _uiState.value.archivedAppsEnabled &&
                            NetworkMonitor.isOnline.value
                        ) {
                            async(Dispatchers.IO) {
                                runCatching {
                                    com.ios27.appstore.data.remote.archive.ArchiveAppsClient.searchPage(
                                        query = query,
                                        aptoideOffset = pageState.archiveOffset
                                    )
                                }.getOrDefault(
                                    com.ios27.appstore.data.remote.archive.ArchiveAppsClient.ArchiveSearchPage(
                                        apps = emptyList(),
                                        nextAptoideOffset = 0,
                                        hasMore = false
                                    )
                                )
                            }
                        } else null

                        val playPage = playDeferred?.await()
                        val playNew = if (playPage != null && playPage.items.isNotEmpty()) {
                            filterPlayNextPageWithAnchor(
                                anchor = anchor,
                                existingPkgs = existingPkgs,
                                rawNextPage = playPage.items,
                                pageNumber = nextPageNumber
                            )
                        } else {
                            emptyList()
                        }
                        val nextPlayToken = if (playPage != null && playNew.isNotEmpty()) {
                            playPage.nextPageToken
                        } else if (playDeferred == null) {
                            pageState.playNextToken
                        } else {
                            null
                        }

                        val fdroidPage = fdroidDeferred?.await()
                        val fdroidNew = mapFdroidAppsToSearchItems(fdroidPage?.apps.orEmpty())
                            .filter { it.app.packageName !in existingPkgs }
                        val nextFdroidOffset = fdroidPage?.nextOffset ?: pageState.fdroidOffset
                        val nextFdroidHasMore = if (fdroidPage != null) {
                            fdroidPage.hasMore && fdroidPage.nextOffset > pageState.fdroidOffset && fdroidNew.isNotEmpty()
                        } else {
                            pageState.fdroidHasMore
                        }

                        val archivePage = archiveDeferred?.await()
                        val playNewPkgs = playNew.mapTo(HashSet(existingPkgs)) { it.app.packageName }
                        val archiveFiltered = if (archivePage != null && archivePage.apps.isNotEmpty()) {
                            com.ios27.appstore.data.remote.archive.ArchiveAppsClient.filterOutLivePlayApps(
                                context = appContext,
                                candidates = archivePage.apps,
                                livePlayPackagesHint = playNewPkgs
                            ).filterNot { it.packageName in playNewPkgs }
                        } else {
                            emptyList()
                        }
                        archiveFiltered.forEach {
                            com.ios27.appstore.data.remote.archive.ArchiveMetadataCache.putArchivedApp(it)
                        }
                        val archiveNew = mapArchiveAppsToSearchItems(archiveFiltered)
                        val nextArchiveOffset = archivePage?.nextAptoideOffset ?: pageState.archiveOffset
                        val nextArchiveHasMore = if (archivePage != null) {
                            archivePage.hasMore && archivePage.nextAptoideOffset > pageState.archiveOffset && archiveNew.isNotEmpty()
                        } else {
                            pageState.archiveHasMore
                        }

                        val rankedBatch = rankAllSourcesResults(
                            query = query,
                            items = playNew + fdroidNew + archiveNew
                        ).filter { it.app.packageName !in existingPkgs }.map { item ->
                            if (snapshot != null) {
                                item.copy(app = SearchRepository.resolveAppInstallState(item.app, snapshot))
                            } else {
                                item
                            }
                        }

                        val nextHasMore = (nextPlayToken != null || nextFdroidHasMore || nextArchiveHasMore) &&
                            rankedBatch.isNotEmpty() &&
                            nextPageNumber < MAX_PAGINATION_PAGES

                        finalizePaginationState(
                            query = query,
                            filter = activeFilter,
                            nextPageState = pageState.copy(
                                playNextToken = if (nextHasMore) nextPlayToken else null,
                                playAnchor = anchor,
                                fdroidOffset = nextFdroidOffset,
                                fdroidHasMore = nextFdroidHasMore && nextHasMore,
                                archiveOffset = nextArchiveOffset,
                                archiveHasMore = nextArchiveHasMore && nextHasMore,
                                pagesLoaded = nextPageNumber,
                                hasMore = nextHasMore
                            ),
                            appended = rankedBatch
                        )
                        if (rankedBatch.isNotEmpty()) {
                            warmSearchResultIcons(rankedBatch)
                            val newPlayItems = rankedBatch.filter { it.app.source.equals("play", ignoreCase = true) }
                            if (newPlayItems.isNotEmpty()) {
                                enrichAppendedPlayItems(query, activeFilter, newPlayItems)
                            }
                            val newArchiveItems = rankedBatch.filter {
                                it.app.source.startsWith("archive:", ignoreCase = true)
                            }
                            if (newArchiveItems.isNotEmpty()) {
                                launchArchivePreviewEnrichment(
                                    scope = this,
                                    items = newArchiveItems.take(15),
                                    submittedQuery = query,
                                    expectedFilter = SearchSourceFilter.ALL_SOURCES
                                )
                            }
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                _uiState.update { it.copy(isLoadingMore = false) }
            }
        }
    }

    private fun finalizePaginationState(
        query: String,
        filter: SearchSourceFilter,
        nextPageState: CachedFilterPageState,
        appended: List<SearchResultItem>
    ) {
        var combinedSnapshot: List<SearchResultItem>? = null
        _uiState.update { cur ->
            if (cur.submittedQuery.trim() != query ||
                cur.sourceFilter != filter ||
                cur.mode != SearchMode.Results
            ) {
                return@update cur.copy(isLoadingMore = false)
            }
            val baseRaw = currentRawResults
            val existingPkgs = baseRaw.mapTo(HashSet(baseRaw.size)) { it.app.packageName }
            val uniqueAppended = appended.filter { it.app.packageName !in existingPkgs }
            val nextRaw = if (uniqueAppended.isNotEmpty()) baseRaw + uniqueAppended else baseRaw
            currentRawResults = nextRaw
            combinedSnapshot = nextRaw
            cur.copy(
                results = applyAdvancedFilters(nextRaw, cur.advancedFilters, filter).toImmutableList(),
                rawResultCount = nextRaw.size,
                isLoadingMore = false,
                hasMoreResults = nextPageState.hasMore
            )
        }
        val persistedItems = combinedSnapshot ?: nextPageState.items
        putFilterPageState(
            query = query,
            filter = filter,
            state = nextPageState.copy(items = persistedItems)
        )
        if (appended.isNotEmpty()) {
            maybeLaunchFilterHydration(query, filter)
        }
    }

    private fun enrichAppendedPlayItems(
        query: String,
        filter: SearchSourceFilter,
        newPlayItems: List<SearchResultItem>
    ) {
        if (newPlayItems.isEmpty()) return
        viewModelScope.launch {
            try {
                searchRepository.enrichSearchResults(query, newPlayItems).collect { enrichedList ->
                    val live = _uiState.value
                    if (live.mode != SearchMode.Results ||
                        live.submittedQuery.trim() != query ||
                        live.sourceFilter != filter
                    ) {
                        return@collect
                    }
                    val latestInstalled = InstalledPackageMonitor.currentInstalledVersions()
                    val byPkg = enrichedList.associate { item ->
                        val resolved = if (latestInstalled != null) {
                            item.copy(app = SearchRepository.resolveAppInstallState(item.app, latestInstalled))
                        } else {
                            item
                        }
                        resolved.app.packageName to resolved
                    }
                    var updatedList: List<SearchResultItem>? = null
                    _uiState.update { cur ->
                        if (cur.mode == SearchMode.Results &&
                            cur.submittedQuery.trim() == query &&
                            cur.sourceFilter == filter
                        ) {
                            val nextRaw = currentRawResults.map { existing ->
                                if (existing.app.source.equals("play", ignoreCase = true)) {
                                    byPkg[existing.app.packageName] ?: existing
                                } else {
                                    existing
                                }
                            }
                            currentRawResults = nextRaw
                            updatedList = nextRaw
                            cur.copy(
                                results = applyAdvancedFilters(nextRaw, cur.advancedFilters, filter).toImmutableList(),
                                rawResultCount = nextRaw.size
                            )
                        } else {
                            cur
                        }
                    }
                    updatedList?.let { updateCachedItems(query, filter, it) }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Non-fatal background enrichment
            }
        }
    }

    private fun launchArchivePreviewEnrichment(
        scope: kotlinx.coroutines.CoroutineScope,
        items: List<SearchResultItem>,
        submittedQuery: String,
        expectedFilter: SearchSourceFilter
    ) {
        val semaphore = kotlinx.coroutines.sync.Semaphore(4)
        items.forEach { item ->
            scope.launch(Dispatchers.IO) {
                semaphore.acquire()
                val preview = try {
                    com.ios27.appstore.data.remote.archive.ArchiveAppsClient
                        .fetchPreviewMedia(item.app)
                } finally {
                    semaphore.release()
                }
                if (preview != null) {
                    val updatedApp = item.app.copy(
                        iconUrl = preview.iconUrl ?: item.app.iconUrl,
                        screenshots = preview.screenshots.ifEmpty { item.app.screenshots },
                        category = preview.category.ifBlank { item.app.category },
                        summary = preview.shortDescription.ifBlank { item.app.summary },
                        developer = preview.developer.ifBlank { item.app.developer },
                        apkUrl = preview.apkUrl ?: item.app.apkUrl
                    )
                    com.ios27.appstore.data.remote.archive.ArchiveMetadataCache.putArchivedApp(updatedApp)
                    var enrichedArchiveSnapshot: List<SearchResultItem>? = null
                    _uiState.update { state ->
                        if (state.submittedQuery != submittedQuery ||
                            state.sourceFilter != expectedFilter
                        ) {
                            return@update state
                        }
                        val updatedRaw = currentRawResults.map { existing ->
                            if (existing.app.packageName != updatedApp.packageName ||
                                !existing.app.source.startsWith("archive:", ignoreCase = true)
                            ) {
                                existing
                            } else {
                                val preservedShots = updatedApp.screenshots.ifEmpty { existing.app.screenshots }
                                val mergedApp = existing.app.copy(
                                    iconUrl = updatedApp.iconUrl ?: existing.app.iconUrl,
                                    screenshots = preservedShots,
                                    category = updatedApp.category.ifBlank { existing.app.category },
                                    summary = updatedApp.summary.ifBlank { existing.app.summary },
                                    developer = updatedApp.developer.ifBlank { existing.app.developer },
                                    apkUrl = updatedApp.apkUrl ?: existing.app.apkUrl
                                )
                                com.ios27.appstore.data.remote.archive.ArchiveMetadataCache.putArchivedApp(mergedApp)
                                val newTags = buildList {
                                    if (mergedApp.category.isNotBlank()) add(mergedApp.category)
                                    add(mergedApp.metadataSource.ifBlank { "Archive" })
                                    if (mergedApp.versionName.isNotBlank()) add("v${mergedApp.versionName}")
                                }
                                existing.copy(
                                    app = mergedApp,
                                    subtitle = mergedApp.summary.ifBlank { mergedApp.developer },
                                    developerName = mergedApp.developer,
                                    metadataTags = newTags.toImmutableList(),
                                    screenshots = preservedShots.take(3).toImmutableList()
                                )
                            }
                        }
                        currentRawResults = updatedRaw
                        enrichedArchiveSnapshot = updatedRaw
                        state.copy(
                            results = applyAdvancedFilters(updatedRaw, state.advancedFilters, expectedFilter).toImmutableList(),
                            rawResultCount = updatedRaw.size
                        )
                    }
                    enrichedArchiveSnapshot?.let { snapshotList ->
                        updateCachedItems(submittedQuery, expectedFilter, snapshotList)
                    }
                }
            }
        }
    }

    private fun searchTrackedGitHubApps(query: String): List<AppInfo> {
        val norm = query.trim().lowercase(java.util.Locale.ROOT)
        if (norm.length < 2) return emptyList()
        val tracked = com.ios27.appstore.data.repos.GitHubReleasesRepository.trackedApps.value
        if (tracked.isEmpty()) return emptyList()
        return tracked.mapNotNull { repo ->
            val matches = repo.displayName.lowercase(java.util.Locale.ROOT).contains(norm) ||
                repo.repoSlug.lowercase(java.util.Locale.ROOT).contains(norm) ||
                repo.packageName.lowercase(java.util.Locale.ROOT).contains(norm)
            if (!matches) return@mapNotNull null
            val asset = com.ios27.appstore.data.repos.GitHubReleasesRepository.selectBestApkAsset(repo.assets)
                ?: return@mapNotNull null
            com.ios27.appstore.data.repos.GitHubReleasesRepository.buildAppInfoForAsset(repo, asset)
        }
    }

    private fun mapGitHubAppsToSearchItems(apps: List<AppInfo>): List<SearchResultItem> {
        return apps.map { app ->
            val tags = buildList {
                add("GitHub")
                if (app.versionName.isNotBlank()) add("v${app.versionName}")
            }
            SearchResultItem(
                app = app,
                cleanTitle = app.name,
                subtitle = app.summary.ifBlank { app.developer.ifBlank { "GitHub" } },
                developerName = app.developer,
                rating = 0f,
                ratingCountText = "",
                metadataTags = tags.toImmutableList(),
                screenshots = app.screenshots.toImmutableList(),
                isLandscape = false,
                inAppPurchases = false,
                priceText = ""
            )
        }
    }

    private fun mapArchiveAppsToSearchItems(apps: List<AppInfo>): List<SearchResultItem> {
        return apps.map { app ->
            val tags = buildList {
                if (app.category.isNotBlank()) add(app.category)
                add(app.metadataSource.ifBlank { "Archive" })
                if (app.versionName.isNotBlank()) add("v${app.versionName}")
            }
            SearchResultItem(
                app = app,
                cleanTitle = app.name,
                subtitle = app.summary.ifBlank { app.developer },
                developerName = app.developer,
                rating = app.rating.coerceIn(0f, 5f),
                ratingCountText = if (app.ratingCount > 0L) app.ratingCount.toString() else "",
                metadataTags = tags.toImmutableList(),
                screenshots = app.screenshots.take(3).toImmutableList(),
                isLandscape = false,
                inAppPurchases = false,
                priceText = ""
            )
        }
    }

    fun browseFdroidCatalog() {
        searchJob?.cancel()
        loadMoreJob?.cancel()
        searchJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    mode = SearchMode.Searching,
                    isSearching = true,
                    isLoadingMore = false,
                    hasMoreResults = false,
                    fdroidFilterOnly = true
                )
            }
            val fdroidPage = runCatching {
                com.ios27.appstore.data.repos.FdroidRepositoryManager.getEnabledBrowseAppsPaged(
                    context = appContext,
                    limit = FDROID_PAGE_SIZE,
                    offset = 0
                )
            }.getOrDefault(
                com.ios27.appstore.data.repos.FdroidRepositoryManager.FdroidPagedApps(
                    apps = emptyList(),
                    nextOffset = 0,
                    hasMore = false
                )
            )
            val snapshot = InstalledPackageMonitor.currentInstalledVersions()
            val mapped = mapFdroidAppsToSearchItems(fdroidPage.apps).map { item ->
                if (snapshot != null) {
                    item.copy(app = SearchRepository.resolveAppInstallState(item.app, snapshot))
                } else {
                    item
                }
            }
            currentRawResults = mapped
            putFilterPageState(
                query = "",
                filter = SearchSourceFilter.FDROID,
                state = CachedFilterPageState(
                    items = mapped,
                    fdroidOffset = fdroidPage.nextOffset,
                    fdroidHasMore = fdroidPage.hasMore,
                    pagesLoaded = 1,
                    hasMore = fdroidPage.hasMore
                )
            )
            _uiState.update {
                it.copy(
                    mode = SearchMode.Results,
                    results = applyAdvancedFilters(mapped, it.advancedFilters, SearchSourceFilter.FDROID).toImmutableList(),
                    rawResultCount = mapped.size,
                    isSearching = false,
                    isLoadingMore = false,
                    hasMoreResults = fdroidPage.hasMore,
                    hasFdroidReposEnabled = it.hasFdroidReposEnabled || mapped.isNotEmpty()
                )
            }
        }
    }

    private fun mapFdroidAppsToSearchItems(apps: List<AppInfo>): List<SearchResultItem> {
        return apps.map { app ->
            val tags = buildList {
                add(app.metadataSource.ifBlank { "F-Droid" })
                if (app.versionName.isNotBlank()) add("v${app.versionName}")
            }
            SearchResultItem(
                app = app,
                cleanTitle = app.name,
                subtitle = app.summary.ifBlank { app.metadataSource.ifBlank { "F-Droid" } },
                developerName = app.developer,
                rating = 0f,
                ratingCountText = "",
                metadataTags = tags.toImmutableList(),
                screenshots = app.screenshots.toImmutableList(),
                isLandscape = false,
                inAppPurchases = false,
                priceText = ""
            )
        }
    }

    companion object {
        private const val AUTOCOMPLETE_DEBOUNCE_MS = 180L
        private const val AUTOCOMPLETE_LIMIT = 10
        private const val SEARCH_RESULTS_LIMIT = 30
        private const val FDROID_PAGE_SIZE = 25
        private const val DRILL_DOWN_TIMEOUT_MS = 12_000L
        private const val MAX_FILTER_CACHE_ENTRIES = 8
        private const val MAX_PAGINATION_PAGES = 6

        fun factory(
            application: Application,
            repository: AppRepository
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return SearchViewModel(application, repository) as T
            }
        }
    }
}

internal data class AutoFocusTokenDecision(
    val markHandled: Boolean,
    val shouldFocusSearchBar: Boolean
)

/**
 * Pure decision rule for Search-tab auto-focus tokens:
 * - Already-handled or non-positive tokens are ignored.
 * - New tokens are always marked handled, and ONLY focus the search bar when auto-focus is
 *   enabled AND the user is not already viewing `Results`, `Searching`, or `CategoryDrillDown`.
 */
internal fun evaluateAutoFocusToken(
    token: Long,
    lastHandledToken: Long,
    autoFocusEnabled: Boolean,
    currentMode: SearchMode
): AutoFocusTokenDecision {
    if (token <= 0L || token == lastHandledToken) {
        return AutoFocusTokenDecision(markHandled = false, shouldFocusSearchBar = false)
    }
    if (!autoFocusEnabled) {
        return AutoFocusTokenDecision(markHandled = true, shouldFocusSearchBar = false)
    }
    val canAutoFocus = currentMode == SearchMode.IdleBrowse || currentMode == SearchMode.ActiveTyping
    return AutoFocusTokenDecision(markHandled = true, shouldFocusSearchBar = canAutoFocus)
}
