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
    val isSearching: Boolean = false,
    val fdroidFilterOnly: Boolean = false,
    val hasFdroidReposEnabled: Boolean = false,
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

    private var autocompleteJob: Job? = null
    private var searchJob: Job? = null
    private var drillDownJob: Job? = null
    private var drillDownRequestSeq: Long = 0L
    private var recentTouchedByUser = false

    init {
        if (initialSuggested.isNotEmpty()) {
            warmSuggestedIcons(initialSuggested)
        }
        viewModelScope.launch(Dispatchers.IO) {
            SettingsRepository.settings.collect { settings ->
                val enabled = settings.enableArchivedApps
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
            com.ios27.appstore.data.repos.FdroidRepositoryManager
                .observeRepos(appContext)
                .collect { repos ->
                    val anyEnabled = repos.any { it.enabled }
                    val wasFdroidOnly = _uiState.value.sourceFilter == SearchSourceFilter.FDROID
                    _uiState.update { state ->
                        val nextFilter = if (!anyEnabled && state.sourceFilter == SearchSourceFilter.FDROID) {
                            SearchSourceFilter.RELEVANT
                        } else {
                            state.sourceFilter
                        }
                        state.copy(
                            hasFdroidReposEnabled = anyEnabled,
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
        drillDownJob?.cancel()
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
        drillDownJob?.cancel()
        _uiState.update {
            it.copy(
                mode = SearchMode.IdleBrowse,
                query = "",
                submittedQuery = "",
                suggestions = emptyImmutableList(),
                isLoadingSuggestions = false,
                results = emptyImmutableList(),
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
        drillDownJob?.cancel()
        recentTouchedByUser = true

        if (!NetworkMonitor.isOnline.value) {
            searchJob = viewModelScope.launch {
                val fdroidOffline = runCatching {
                    com.ios27.appstore.data.repos.FdroidRepositoryManager.searchEnabledApps(appContext, trimmed, limit = 30)
                }.getOrDefault(emptyList())
                val mappedFdroid = mapFdroidAppsToSearchItems(fdroidOffline)
                _uiState.update {
                    it.copy(
                        mode = SearchMode.Results,
                        query = trimmed,
                        submittedQuery = trimmed,
                        suggestions = emptyImmutableList(),
                        isLoadingSuggestions = false,
                        results = mappedFdroid.toImmutableList(),
                        isSearching = false,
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
                        com.ios27.appstore.data.remote.archive.ArchiveAppsClient.search(trimmed)
                    }.getOrDefault(emptyList())
                }
            } else {
                null
            }

            val combinedResults: List<SearchResultItem> = when (activeFilter) {
                SearchSourceFilter.ARCHIVE -> {
                    val archiveApps = if (_uiState.value.archivedAppsEnabled) {
                        val rawArchiveDeferred = async(Dispatchers.IO) {
                            runCatching {
                                com.ios27.appstore.data.remote.archive.ArchiveAppsClient.search(trimmed)
                            }.getOrDefault(emptyList())
                        }
                        val livePlayHintDeferred = async(Dispatchers.IO) {
                            withTimeoutOrNull(4_000L) {
                                runCatching {
                                    searchRepository.searchPrimary(trimmed, limit = 25)
                                        .mapTo(HashSet()) { it.app.packageName }
                                }.getOrDefault(emptySet())
                            }.orEmpty()
                        }
                        val rawArchive = rawArchiveDeferred.await()
                        val livePlayHint = livePlayHintDeferred.await()
                        com.ios27.appstore.data.remote.archive.ArchiveAppsClient.filterOutLivePlayApps(
                            context = appContext,
                            candidates = rawArchive,
                            livePlayPackagesHint = livePlayHint
                        )
                    } else {
                        emptyList()
                    }
                    archiveApps.forEach {
                        com.ios27.appstore.data.remote.archive.ArchiveMetadataCache.putArchivedApp(it)
                    }
                    mapArchiveAppsToSearchItems(archiveApps)
                }
                SearchSourceFilter.FDROID -> {
                    val fdroidApps = runCatching {
                        com.ios27.appstore.data.repos.FdroidRepositoryManager.searchEnabledApps(appContext, trimmed, limit = 25)
                    }.getOrDefault(emptyList())
                    mapFdroidAppsToSearchItems(fdroidApps)
                }
                SearchSourceFilter.ALL_SOURCES -> {
                    val fdroidDeferred = if (_uiState.value.hasFdroidReposEnabled) {
                        async(Dispatchers.IO) {
                            runCatching {
                                com.ios27.appstore.data.repos.FdroidRepositoryManager.searchEnabledApps(appContext, trimmed, limit = 25)
                            }.getOrDefault(emptyList())
                        }
                    } else {
                        null
                    }
                    val githubDeferred = async(Dispatchers.IO) {
                        runCatching {
                            searchTrackedGitHubApps(trimmed)
                        }.getOrDefault(emptyList())
                    }
                    val primaryResults = try {
                        searchRepository.searchPrimary(trimmed, limit = SEARCH_RESULTS_LIMIT)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        emptyList()
                    }
                    val fdroidResults = mapFdroidAppsToSearchItems(fdroidDeferred?.await().orEmpty())
                    val githubResults = mapGitHubAppsToSearchItems(githubDeferred.await())
                    val seenPkgs = primaryResults.mapTo(HashSet(primaryResults.size + fdroidResults.size)) { it.app.packageName }
                    val merged = ArrayList<SearchResultItem>(primaryResults.size + fdroidResults.size + githubResults.size)
                    merged.addAll(primaryResults)
                    for (item in fdroidResults) {
                        if (seenPkgs.add(item.app.packageName)) merged.add(item)
                    }
                    for (item in githubResults) {
                        if (seenPkgs.add(item.app.packageName)) merged.add(item)
                    }
                    merged
                }
                SearchSourceFilter.RELEVANT -> {
                    val fdroidDeferred = async(Dispatchers.IO) {
                        runCatching {
                            com.ios27.appstore.data.repos.FdroidRepositoryManager.searchEnabledApps(appContext, trimmed, limit = 25)
                        }.getOrDefault(emptyList())
                    }
                    val primaryResults = try {
                        searchRepository.searchPrimary(trimmed, limit = SEARCH_RESULTS_LIMIT)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        emptyList()
                    }
                    val fdroidResults = mapFdroidAppsToSearchItems(fdroidDeferred.await())
                    val primaryPkgs = primaryResults.mapTo(HashSet(primaryResults.size)) { it.app.packageName }
                    primaryResults + fdroidResults.filterNot { it.app.packageName in primaryPkgs }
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

            val current = _uiState.value
            if (current.submittedQuery == trimmed &&
                (current.mode == SearchMode.Searching || current.mode == SearchMode.Results)
            ) {
                _uiState.update {
                    it.copy(
                        mode = SearchMode.Results,
                        results = resolvedPrimary.toImmutableList(),
                        isSearching = false
                    )
                }

                // Progressive non-blocking screenshot & HD icon enrichment for Archive results.
                if (activeFilter == SearchSourceFilter.ARCHIVE && resolvedPrimary.isNotEmpty()) {
                    launchArchivePreviewEnrichment(
                        scope = this,
                        items = resolvedPrimary.take(20),
                        submittedQuery = trimmed,
                        expectedFilter = SearchSourceFilter.ARCHIVE
                    )
                }

                // For unified All Sources, append non-duplicate Archive/Regional results asynchronously once ready.
                if (activeFilter == SearchSourceFilter.ALL_SOURCES && unifiedArchiveDeferred != null) {
                    launch(Dispatchers.IO) {
                        val rawArchive = runCatching { unifiedArchiveDeferred.await() }.getOrDefault(emptyList())
                        if (rawArchive.isEmpty()) return@launch
                        val existingPkgs = _uiState.value.results.mapTo(HashSet()) { it.app.packageName }
                        val filteredArchive = com.ios27.appstore.data.remote.archive.ArchiveAppsClient.filterOutLivePlayApps(
                            context = appContext,
                            candidates = rawArchive,
                            livePlayPackagesHint = existingPkgs
                        ).filterNot { it.packageName in existingPkgs }
                        if (filteredArchive.isEmpty()) return@launch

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

                        var appendedItems: List<SearchResultItem> = emptyList()
                        _uiState.update { state ->
                            if (state.submittedQuery != trimmed ||
                                state.sourceFilter != SearchSourceFilter.ALL_SOURCES ||
                                state.mode != SearchMode.Results
                            ) {
                                return@update state
                            }
                            val livePkgs = state.results.mapTo(HashSet(state.results.size)) { it.app.packageName }
                            val toAppend = archiveItems.filter { it.app.packageName !in livePkgs }
                            if (toAppend.isEmpty()) return@update state
                            appendedItems = toAppend
                            state.copy(results = (state.results + toAppend).toImmutableList())
                        }
                        if (appendedItems.isNotEmpty()) {
                            warmSearchResultIcons(appendedItems)
                            launchArchivePreviewEnrichment(
                                scope = this,
                                items = appendedItems.take(15),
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

            // Archive results use their own non-Play enrichment above; never overwrite with Play enricher!
            if (resolvedPrimary.isEmpty() || activeFilter == SearchSourceFilter.ARCHIVE) return@launch

            try {
                searchRepository.enrichSearchResults(trimmed, resolvedPrimary).collect { enrichedList ->
                    val liveState = _uiState.value
                    if (liveState.mode != SearchMode.Results || liveState.submittedQuery != trimmed) {
                        return@collect
                    }
                    val latestInstalled = InstalledPackageMonitor.currentInstalledVersions()
                    val resolvedEnriched = if (latestInstalled != null) {
                        enrichedList.map { item ->
                            item.copy(app = SearchRepository.resolveAppInstallState(item.app, latestInstalled))
                        }
                    } else {
                        enrichedList
                    }
                    _uiState.update { state ->
                        if (state.mode == SearchMode.Results && state.submittedQuery == trimmed) {
                            if (state.sourceFilter == SearchSourceFilter.ALL_SOURCES) {
                                val enrichedPkgs = resolvedEnriched.mapTo(HashSet(resolvedEnriched.size)) { it.app.packageName }
                                val preservedArchive = state.results.filter {
                                    it.app.source.startsWith("archive:", ignoreCase = true) &&
                                        it.app.packageName !in enrichedPkgs
                                }
                                state.copy(results = (resolvedEnriched + preservedArchive).toImmutableList())
                            } else {
                                state.copy(results = resolvedEnriched.toImmutableList())
                            }
                        } else {
                            state
                        }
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
        _uiState.update {
            it.copy(
                sourceFilter = effective,
                fdroidFilterOnly = effective == SearchSourceFilter.FDROID
            )
        }
        val submitted = _uiState.value.submittedQuery.trim()
        if (submitted.isNotBlank()) {
            onSubmitQuery(submitted)
        } else if (effective == SearchSourceFilter.FDROID) {
            browseFdroidCatalog()
        } else if (effective == SearchSourceFilter.ARCHIVE) {
            searchJob?.cancel()
            _uiState.update {
                it.copy(
                    mode = SearchMode.Results,
                    results = emptyImmutableList(),
                    isSearching = false
                )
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
                    _uiState.update { state ->
                        if (state.submittedQuery != submittedQuery ||
                            state.sourceFilter != expectedFilter
                        ) {
                            return@update state
                        }
                        val updatedList = state.results.map { existing ->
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
                        state.copy(results = updatedList.toImmutableList())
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
        searchJob = viewModelScope.launch {
            _uiState.update { it.copy(mode = SearchMode.Searching, isSearching = true, fdroidFilterOnly = true) }
            val apps = runCatching {
                com.ios27.appstore.data.repos.FdroidRepositoryManager.getEnabledBrowseApps(appContext, limit = 80)
            }.getOrDefault(emptyList())
            val snapshot = InstalledPackageMonitor.currentInstalledVersions()
            val mapped = mapFdroidAppsToSearchItems(apps).map { item ->
                if (snapshot != null) {
                    item.copy(app = SearchRepository.resolveAppInstallState(item.app, snapshot))
                } else {
                    item
                }
            }
            _uiState.update {
                it.copy(
                    mode = SearchMode.Results,
                    results = mapped.toImmutableList(),
                    isSearching = false,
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
        private const val SEARCH_RESULTS_LIMIT = 20
        private const val DRILL_DOWN_TIMEOUT_MS = 12_000L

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
