package com.ios27.appstore.ui.screens

import android.app.Application
import android.util.Log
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
import com.ios27.appstore.data.model.cleanDisplayName
import com.ios27.appstore.data.model.emptyImmutableList
import com.ios27.appstore.data.model.hasFeatureGraphic
import com.ios27.appstore.data.model.isGameOnly
import com.ios27.appstore.data.model.isNonGameAppEligible
import com.ios27.appstore.data.model.toImmutableList
import com.ios27.appstore.data.model.upgradePlayImageUrl
import com.ios27.appstore.data.network.NetworkMonitor
import com.ios27.appstore.data.remote.apple.AppleCopySanitizer
import com.ios27.appstore.data.remote.apple.MatchedTodayEditorial
import com.ios27.appstore.data.remote.play.GooglePlayAuthManager
import com.ios27.appstore.data.repository.AppRepository
import com.ios27.appstore.data.repository.PlayAppRepository
import com.ios27.appstore.data.repository.SearchRepository
import com.ios27.appstore.data.repository.TodayCompactSpotlightRecord
import com.ios27.appstore.data.repository.TodayDreamBigRecord
import com.ios27.appstore.data.repository.TodayFeedCurator
import com.ios27.appstore.data.repository.TodayFeedRepository
import com.ios27.appstore.data.repository.TodayPlayPools
import com.ios27.appstore.data.repository.TodayRotationState
import com.ios27.appstore.data.repository.TodayTabSnapshot
import com.ios27.appstore.data.repository.TodayTallCardRecord
import com.ios27.appstore.data.settings.SettingsRepository
import com.ios27.appstore.installer.root.InstallManager
import com.ios27.appstore.installer.root.InstallPhase
import com.ios27.appstore.installer.root.InstalledPackageMonitor
import com.ios27.appstore.ui.components.ArtworkPalette
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt

@Immutable
data class TodayTallCardModel(
    val id: String,
    val app: AppInfo,
    val statusLabel: String,
    val eyebrow: String,
    val headline: String,
    val subtitle: String,
    val artworkUrl: String,
    val artworkBgColorArgb: Long? = null,
    val isAppleEditorial: Boolean = true
)

@Immutable
data class TodayCompactSpotlightModel(
    val app: AppInfo,
    val badgeLabel: String = "Featured",
    val categoryLabel: String,
    val backdropArtworkUrl: String? = null,
    val artworkBgColorArgb: Long? = null
)

@Immutable
data class TodayPopularAppsCardModel(
    val eyebrow: String = "TRENDING NOW",
    val title: String = "Try These Popular Apps",
    val apps: ImmutableList<AppInfo> = emptyImmutableList()
)

@Immutable
data class TodayDreamBigStoryModel(
    val sectionHeading: String = "Dream Big",
    val eyebrow: String = "FROM THE EDITORS",
    val headline: String,
    val subtitle: String,
    val artworkUrl: String,
    val artworkBgColorArgb: Long? = null,
    val feedKey: String = "today_shelf:dream_big",
    val curatedApps: ImmutableList<AppInfo> = emptyImmutableList()
)

@Immutable
data class TodayDiscoveryShelfModel(
    val title: String,
    val subtitle: String,
    val feedKey: String,
    val apps: ImmutableList<AppInfo> = emptyImmutableList()
)

@Immutable
data class TodayUiState(
    val leadHeroCard: TodayTallCardModel? = null,
    val compactSpotlightCard: TodayCompactSpotlightModel? = null,
    val popularAppsCard: TodayPopularAppsCardModel? = null,
    val dreamBigStoryCard: TodayDreamBigStoryModel? = null,
    val todaysTopEvents: ImmutableList<TodayTallCardModel> = emptyImmutableList(),
    val discoverArcadeShelf: TodayDiscoveryShelfModel = TodayDiscoveryShelfModel(
        title = "Discover Arcade",
        subtitle = "Curated standout games worth playing",
        feedKey = "today_shelf:discover_arcade"
    ),
    val poweredByAiShelf: TodayDiscoveryShelfModel = TodayDiscoveryShelfModel(
        title = "Powered by AI",
        subtitle = "Next-gen AI experiences across top apps",
        feedKey = "today_shelf:powered_by_ai"
    ),
    val essentialDailyShelf: TodayDiscoveryShelfModel = TodayDiscoveryShelfModel(
        title = "Essential Daily Picks",
        subtitle = "Updated tools and favorites for everyday use",
        feedKey = "today_shelf:essential_daily"
    ),
    val updatesCount: Int = 0,
    val isRefreshing: Boolean = false
)

/**
 * Persistent ViewModel for the iOS 27 `Today` magazine tab:
 * - Instant 0ms hydration from memory cache or full-tab disk snapshot (`today_tab_snapshot_v1.json`)
 * - Stale-While-Revalidate live scraping across 4 English `Today` storefronts merged with
 *   `AppleEditorialSource` & `AppleGamesEditorialSource` (bounded by a 6s timeout + Play fallback)
 * - Cross-tab anti-duplication (never repeating `Apps` #1 or `Games` #1 as `leadHeroCard`)
 * - Daily & pull-to-refresh ring-buffer rotation (`today_rotation_v1.json`)
 * - Off-main Coil icon warmup, [ArtworkPalette] color warming, and live install/update tracking.
 */
internal class TodayViewModel(
    application: Application,
    private val repository: AppRepository
) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val density = application.resources.displayMetrics.density
    private val icon46Px: Int = (46f * density).roundToInt().coerceAtLeast(1)
    private val icon64Px: Int = (64f * density).roundToInt().coerceAtLeast(1)
    private val icon60Px: Int = (60f * density).roundToInt().coerceAtLeast(1)
    private val icon50Px: Int = (50f * density).roundToInt().coerceAtLeast(1)
    private val todayFeedRepository = TodayFeedRepository(appContext, repository)

    private var playPools = TodayPlayPools()
    private var localCatalog: List<AppInfo> = emptyList()
    private var matchedApplePool = MatchedTodayEditorial()
    private var playArtworkMap: Map<String, String> = emptyMap()
    private var rotationState = TodayRotationState()
    private var updatesCountCache: Int = 0
    private var hydratedFromMemory = false
    private var lastDiskSavedAtMs: Long = 0L

    private val _uiState = MutableStateFlow(initInitialState())
    val uiState: StateFlow<TodayUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null
    private var enrichJob: Job? = null
    private var paletteJob: Job? = null
    private var activeFetchJob: Job? = null
    private var activeLoadId: Long = 0L

    init {
        val current = _uiState.value
        if (current.leadHeroCard != null || current.todaysTopEvents.isNotEmpty()) {
            warmVisibleIcons(current)
            launchPaletteWarmup(current)
        }
        observeCatalogFallback()
        observeInstallStateChanges()
        observeRegionChanges()
        observeAccountChanges()
        observeConnectivityRecovery()
        startLoading(forceRefresh = false)
    }

    private fun observeConnectivityRecovery() {
        viewModelScope.launch {
            NetworkMonitor.isOnline
                .drop(1)
                .distinctUntilChanged()
                .collect { online ->
                    if (online) {
                        val cur = _uiState.value
                        if (cur.leadHeroCard == null && cur.todaysTopEvents.isEmpty()) {
                            startLoading(forceRefresh = false)
                        }
                    } else {
                        activeFetchJob?.cancel()
                        _uiState.update { it.copy(isRefreshing = false) }
                    }
                }
        }
    }

    private fun observeAccountChanges() {
        viewModelScope.launch {
            GooglePlayAuthManager.accountChangeVersion
                .drop(1)
                .collect {
                    resetAndReloadForContextChange()
                }
        }
    }

    private fun observeRegionChanges() {
        viewModelScope.launch {
            SettingsRepository.regionChangeCounter
                .drop(1)
                .collect {
                    resetAndReloadForContextChange()
                }
        }
    }

    private fun resetAndReloadForContextChange() {
        loadJob?.cancel()
        enrichJob?.cancel()
        paletteJob?.cancel()
        activeFetchJob?.cancel()
        hydratedFromMemory = false
        lastDiskSavedAtMs = 0L
        playPools = TodayPlayPools()
        matchedApplePool = MatchedTodayEditorial()
        playArtworkMap = emptyMap()
        localCatalog = emptyList()
        todayFeedRepository.invalidateAllCaches()
        _uiState.value = TodayUiState()
        startLoading(forceRefresh = false)
    }

    private fun initInitialState(): TodayUiState {
        val installedSnapshot = InstalledPackageMonitor.currentInstalledVersions()
        val memCached = (repository as? PlayAppRepository)
            ?.getCachedTodayState(TodayUiState::class.java)
        if (memCached != null && memCached.leadHeroCard != null && memCached.todaysTopEvents.isNotEmpty()) {
            hydratedFromMemory = true
            updatesCountCache = memCached.updatesCount
            return if (installedSnapshot != null) memCached.withInstallSnapshot(installedSnapshot) else memCached
        }
        return TodayUiState()
    }

    private fun observeCatalogFallback() {
        viewModelScope.launch {
            @Suppress("OPT_IN_USAGE")
            repository.observeCatalogFallbackSlice(limit = 200, gamesOnly = false)
                .distinctUntilChanged()
                .debounce(300L)
                .collect { catalog ->
                    localCatalog = catalog
                    val state = _uiState.value
                    if (loadJob?.isActive != true &&
                        state.leadHeroCard == null &&
                        state.todaysTopEvents.isEmpty()
                    ) {
                        val hasRichLocal = withContext(Dispatchers.Default) {
                            catalog.any {
                                (isGameOnly(it) || isNonGameAppEligible(it)) &&
                                    !it.iconUrl.isNullOrBlank() &&
                                    hasFeatureGraphic(it)
                            }
                        }
                        if (hasRichLocal) {
                            curateAndEmit(
                                shouldRotate = false,
                                isRefreshing = state.isRefreshing,
                                persist = false
                            )
                        }
                    }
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
                    applyInstallVersionsToState(versions)
                    refreshUpdatesCountOnly()
                }
        }
        viewModelScope.launch {
            InstallManager.progress
                .filter { it.phase == InstallPhase.SUCCESS }
                .collect { event ->
                    withContext(Dispatchers.IO) {
                        runCatching { InstalledPackageMonitor.refreshPackageSync(appContext, event.packageName) }
                    }
                    applyInstallVersionsToState(InstalledPackageMonitor.currentInstalledVersions())
                    refreshUpdatesCountOnly()
                }
        }
    }

    private fun applyInstallVersionsToState(versions: Map<String, Long>?) {
        val snapshot = versions ?: InstalledPackageMonitor.currentInstalledVersions() ?: return
        _uiState.update { state -> state.withInstallSnapshot(snapshot) }
    }

    private fun refreshUpdatesCountOnly() {
        viewModelScope.launch {
            val count = todayFeedRepository.fetchAvailableUpdatesCount()
            updatesCountCache = count
            _uiState.update { it.copy(updatesCount = count) }
        }
    }

    fun refresh() {
        startLoading(forceRefresh = true)
    }

    private fun startLoading(forceRefresh: Boolean) {
        loadJob?.cancel()
        enrichJob?.cancel()
        paletteJob?.cancel()
        activeFetchJob?.cancel()
        val loadId = ++activeLoadId
        loadJob = viewModelScope.launch {
            try {
                // Always hydrate valid disk cache FIRST (even before NetworkMonitor settles or offline).
                if (!forceRefresh && _uiState.value.leadHeroCard == null) {
                    val disk = withContext(Dispatchers.IO) { todayFeedRepository.loadDiskSnapshot() }
                    if (disk != null) {
                        matchedApplePool = disk.matchedEditorial
                        playPools = TodayPlayPools(
                            popularApps = disk.popularApps,
                            dreamBigApps = disk.dreamBigStoryCard?.curatedApps.orEmpty(),
                            discoverArcadeApps = disk.discoverArcadeApps,
                            poweredByAiApps = disk.poweredByAiApps,
                            essentialDailyApps = disk.essentialDailyApps
                        )
                        updatesCountCache = disk.updatesCount
                        lastDiskSavedAtMs = disk.savedAtMs
                        val installedSnapshot = InstalledPackageMonitor.currentInstalledVersions()
                        val hydratedUi = disk.toUiState(isRefreshing = false).let { ui ->
                            if (installedSnapshot != null) ui.withInstallSnapshot(installedSnapshot) else ui
                        }
                        _uiState.value = hydratedUi
                        (repository as? PlayAppRepository)?.cacheTodayState(hydratedUi)
                        warmVisibleIcons(hydratedUi)
                        launchPaletteWarmup(hydratedUi)
                    }
                }
                if (!NetworkMonitor.isOnline.value) {
                    _uiState.update { it.copy(isRefreshing = false) }
                    return@launch
                }
                val todayDate = LocalDate.now().toString()
                val latestRotation = withContext(Dispatchers.IO) { todayFeedRepository.loadRotationState() }
                rotationState = latestRotation
                val isDateChanged = latestRotation.lastRotationDate != todayDate
                val shouldRotate = forceRefresh || isDateChanged

                val crossTabExcludes = withContext(Dispatchers.IO) {
                    todayFeedRepository.readCrossTabLeadPackages()
                }
                val currentLeadPkg = _uiState.value.leadHeroCard?.app?.packageName
                val leadCollidesCrossTab = currentLeadPkg != null && currentLeadPkg in crossTabExcludes

                if (forceRefresh) {
                    (repository as? PlayAppRepository)?.invalidateLiveCache(clearArcadeSnapshot = false)
                    // Keep currently visible cards intact until refresh completes (never wipe to empty).
                    _uiState.update { it.copy(isRefreshing = true) }

                    val fetchSupervisor = SupervisorJob(viewModelScope.coroutineContext[Job])
                    activeFetchJob = fetchSupervisor
                    val fetchScope = CoroutineScope(viewModelScope.coroutineContext + fetchSupervisor)

                    val fetchedUpdates = AtomicReference<Int?>(null)
                    val fetchedPlayPools = AtomicReference<TodayPlayPools?>(null)
                    val freshMatchedInBudget = AtomicReference<MatchedTodayEditorial?>(null)
                    val resolvedArtInBudget = AtomicReference<Map<String, String>?>(null)

                    val updatesD = fetchScope.async(Dispatchers.IO) {
                        todayFeedRepository.fetchAvailableUpdatesCount().also { fetchedUpdates.set(it) }
                    }
                    val playPoolsD = fetchScope.async(Dispatchers.IO) {
                        todayFeedRepository.fetchPlayPools(forceRefresh = true).also {
                            if (it.isPopulated()) fetchedPlayPools.set(it)
                        }
                    }
                    val appleRawD = fetchScope.async(Dispatchers.IO) {
                        todayFeedRepository.fetchCombinedAppleFeed(forceRefresh = true)
                    }
                    val crossMatchD = fetchScope.async(Dispatchers.IO) {
                        val raw = appleRawD.await()
                        if (raw.cards.isEmpty() && raw.collectionStories.isEmpty()) {
                            return@async MatchedTodayEditorial()
                        }
                        withTimeoutOrNull(700L) { playPoolsD.await() }
                        val poolForCrossMatch = ((fetchedPlayPools.get() ?: playPools).allApps() + localCatalog)
                            .distinctBy { it.packageName }
                        todayFeedRepository.crossMatchEditorial(
                            combinedFeed = raw,
                            existingPool = poolForCrossMatch
                        ).also { freshMatchedInBudget.set(it) }
                    }
                    val playArtD = fetchScope.async(Dispatchers.IO) {
                        withTimeoutOrNull(900L) { crossMatchD.await() }
                        withTimeoutOrNull(900L) { playPoolsD.await() }
                        val matchedSize = (freshMatchedInBudget.get()?.cards?.size ?: 0) + matchedApplePool.cards.size
                        val poolsForArt = fetchedPlayPools.get() ?: playPools
                        val candidates = (poolsForArt.popularApps.take(5) +
                            poolsForArt.dreamBigApps.take(5) +
                            poolsForArt.essentialDailyApps.take(5) +
                            poolsForArt.discoverArcadeApps.take(5))
                            .distinctBy { it.packageName }
                        if (candidates.isEmpty()) emptyMap()
                        else todayFeedRepository.resolvePlayArtworkMap(
                            candidates = candidates,
                            maxEnrich = if (matchedSize < 11) 12 else 6
                        ).also { resolvedArtInBudget.set(it) }
                    }

                    // Strictly bound pull-to-refresh wait under 3.8s; Deferreds run on fetchScope so
                    // withTimeoutOrNull returns immediately even if blocking OkHttp calls are still in flight.
                    withTimeoutOrNull(REFRESH_BUDGET_MS) {
                        coroutineScope {
                            launch { updatesD.await() }
                            launch { playPoolsD.await() }
                            launch { crossMatchD.await() }
                            launch { playArtD.await() }
                        }
                    }

                    fetchedPlayPools.get()?.let { playPools = it }
                    freshMatchedInBudget.get()
                        ?.takeIf { it.cards.isNotEmpty() || it.collectionStories.isNotEmpty() }
                        ?.let { fresh ->
                            matchedApplePool = TodayFeedCurator.mergeMatchedPools(
                                fresh = fresh,
                                existing = matchedApplePool
                            )
                        }
                    resolvedArtInBudget.get()?.takeIf { it.isNotEmpty() }?.let { art ->
                        playArtworkMap = playArtworkMap + art
                    }
                    fetchedUpdates.get()?.let { updatesCountCache = it }

                    val finalUi = curateAndEmit(
                        shouldRotate = shouldRotate || leadCollidesCrossTab,
                        isRefreshing = false,
                        persist = true,
                        prewarmBeforeEmit = true
                    )
                    hydratedFromMemory = true
                    warmVisibleIcons(finalUi)
                    launchPaletteWarmup(finalUi)

                    Log.d(
                        TAG,
                        "TodayViewModel PTR ready (<=3.8s): matchedPool=${matchedApplePool.cards.size}c/${matchedApplePool.collectionStories.size}s, " +
                            "lead=${finalUi.leadHeroCard?.app?.packageName} (apple=${finalUi.leadHeroCard?.isAppleEditorial}), " +
                            "events=${finalUi.todaysTopEvents.size}, updates=${finalUi.updatesCount}"
                    )

                    if (!updatesD.isCompleted || !playPoolsD.isCompleted || !crossMatchD.isCompleted || !playArtD.isCompleted) {
                        enrichJob = viewModelScope.launch {
                            val bgUpdates = runCatching { updatesD.await() }.getOrNull()
                            ensureActive()
                            val bgPools = runCatching { playPoolsD.await() }.getOrNull()
                            ensureActive()
                            val bgMatched = runCatching { crossMatchD.await() }.getOrNull()
                            ensureActive()
                            val bgArt = runCatching { playArtD.await() }.getOrNull()
                            ensureActive()

                            var changed = false
                            if (bgPools != null && bgPools.isPopulated() && fetchedPlayPools.get() == null) {
                                playPools = bgPools
                                changed = true
                            }
                            if (bgMatched != null &&
                                (bgMatched.cards.isNotEmpty() || bgMatched.collectionStories.isNotEmpty()) &&
                                freshMatchedInBudget.get() == null
                            ) {
                                matchedApplePool = TodayFeedCurator.mergeMatchedPools(
                                    fresh = bgMatched,
                                    existing = matchedApplePool
                                )
                                changed = true
                            }
                            if (!bgArt.isNullOrEmpty() && resolvedArtInBudget.get() == null) {
                                playArtworkMap = playArtworkMap + bgArt
                                changed = true
                            }
                            if (bgUpdates != null && fetchedUpdates.get() == null) {
                                updatesCountCache = bgUpdates
                                changed = true
                            }
                            if (changed) {
                                val upgradedUi = curateAndEmit(
                                    shouldRotate = false,
                                    isRefreshing = false,
                                    persist = true,
                                    prewarmBeforeEmit = true
                                )
                                warmVisibleIcons(upgradedUi)
                                launchPaletteWarmup(upgradedUi)
                            }
                        }
                    }
                    return@launch
                }

                val hasVisibleTodayContent = _uiState.value.leadHeroCard != null &&
                    _uiState.value.todaysTopEvents.isNotEmpty()
                val cacheAgeMs = if (lastDiskSavedAtMs > 0L) {
                    (System.currentTimeMillis() - lastDiskSavedAtMs).coerceAtLeast(0L)
                } else {
                    Long.MAX_VALUE
                }

                // Fresh cache (< 30 min) or in-memory hit: keep feed 100% calm (zero rug-pull).
                if (hasVisibleTodayContent && !isDateChanged && (hydratedFromMemory || cacheAgeMs < FEED_CACHE_TTL_MS)) {
                    refreshUpdatesCountOnly()
                    warmVisibleIcons(_uiState.value)
                    launchPaletteWarmup(_uiState.value)
                    return@launch
                }

                val updatesJob = async { todayFeedRepository.fetchAvailableUpdatesCount() }

                if (!hasVisibleTodayContent) {
                    // Cold launch with empty shimmer: single-flight parallel fetch strictly bounded
                    // so Today doesn't hang on shimmer waiting for slow Apple storefronts.
                    val fetchSupervisor = SupervisorJob(viewModelScope.coroutineContext[Job])
                    activeFetchJob = fetchSupervisor
                    val fetchScope = CoroutineScope(viewModelScope.coroutineContext + fetchSupervisor)

                    val fetchedPlayPools = AtomicReference<TodayPlayPools?>(null)
                    val fetchedMatched = AtomicReference<MatchedTodayEditorial?>(null)

                    val playPoolsD = fetchScope.async(Dispatchers.IO) {
                        runCatching { todayFeedRepository.fetchPlayPools(forceRefresh = false) }
                            .getOrDefault(TodayPlayPools())
                            .also { if (it.isPopulated()) fetchedPlayPools.set(it) }
                    }
                    val fastPoolsD = fetchScope.async(Dispatchers.IO) {
                        runCatching { todayFeedRepository.fetchFastPrimaryPools() }
                            .getOrDefault(TodayPlayPools())
                    }
                    val appleRawD = fetchScope.async(Dispatchers.IO) {
                        runCatching { todayFeedRepository.fetchCombinedAppleFeed(forceRefresh = false) }
                            .getOrNull()
                    }
                    val crossMatchD = fetchScope.async(Dispatchers.IO) {
                        val raw = appleRawD.await() ?: return@async MatchedTodayEditorial()
                        if (raw.cards.isEmpty() && raw.collectionStories.isEmpty()) {
                            return@async MatchedTodayEditorial()
                        }
                        withTimeoutOrNull(800L) { fastPoolsD.await() }
                        val poolForCrossMatch = (
                            (fetchedPlayPools.get() ?: runCatching { fastPoolsD.getCompleted() }.getOrNull() ?: playPools).allApps() +
                                localCatalog
                            ).distinctBy { it.packageName }
                        runCatching {
                            todayFeedRepository.crossMatchEditorial(
                                combinedFeed = raw,
                                existingPool = poolForCrossMatch
                            )
                        }.getOrDefault(MatchedTodayEditorial()).also {
                            if (it.cards.isNotEmpty() || it.collectionStories.isNotEmpty()) {
                                fetchedMatched.set(it)
                            }
                        }
                    }

                    withTimeoutOrNull(COLD_LOAD_BUDGET_MS) {
                        coroutineScope {
                            launch { playPoolsD.await() }
                            launch { crossMatchD.await() }
                        }
                    }

                    val bestPlayPools = fetchedPlayPools.get()
                        ?: withTimeoutOrNull(1_200L) { fastPoolsD.await() }?.takeIf { it.isPopulated() }
                    if (bestPlayPools != null && bestPlayPools.isPopulated()) {
                        playPools = bestPlayPools
                    }
                    fetchedMatched.get()?.let { fresh ->
                        matchedApplePool = TodayFeedCurator.mergeMatchedPools(fresh, matchedApplePool)
                    }

                    // If Apple editorial didn't arrive within budget, resolve Play artwork quickly so
                    // Today renders rich cards immediately instead of staying stuck on shimmer.
                    if (matchedApplePool.cards.isEmpty() && playPools.isPopulated()) {
                        val artworkCandidates = (playPools.popularApps.take(5) +
                            playPools.dreamBigApps.take(5) +
                            playPools.essentialDailyApps.take(5) +
                            playPools.discoverArcadeApps.take(5))
                            .distinctBy { it.packageName }
                        val resolvedPlayArt = withTimeoutOrNull(1_200L) {
                            todayFeedRepository.resolvePlayArtworkMap(
                                candidates = artworkCandidates,
                                maxEnrich = 12
                            )
                        }.orEmpty()
                        if (resolvedPlayArt.isNotEmpty()) {
                            playArtworkMap = playArtworkMap + resolvedPlayArt
                        }
                    }

                    updatesCountCache = withTimeoutOrNull(600L) { updatesJob.await() } ?: updatesCountCache

                    val finalUi = curateAndEmit(
                        shouldRotate = shouldRotate || leadCollidesCrossTab,
                        isRefreshing = false,
                        persist = true
                    )
                    hydratedFromMemory = true
                    warmVisibleIcons(finalUi)
                    launchPaletteWarmup(finalUi)

                    // If slower fetches finish after initial emission, save quietly to disk cache ONLY
                    // (never yank the visible cards out from under the user).
                    if (!playPoolsD.isCompleted || !crossMatchD.isCompleted) {
                        enrichJob = viewModelScope.launch {
                            val bgPools = runCatching { playPoolsD.await() }.getOrNull()
                            ensureActive()
                            val bgMatched = runCatching { crossMatchD.await() }.getOrNull()
                            ensureActive()
                            var changed = false
                            if (bgPools != null && bgPools.isPopulated() && fetchedPlayPools.get() == null) {
                                playPools = bgPools
                                changed = true
                            }
                            if (bgMatched != null &&
                                (bgMatched.cards.isNotEmpty() || bgMatched.collectionStories.isNotEmpty()) &&
                                fetchedMatched.get() == null
                            ) {
                                matchedApplePool = TodayFeedCurator.mergeMatchedPools(bgMatched, matchedApplePool)
                                changed = true
                            }
                            if (changed) {
                                val stillEmpty = _uiState.value.leadHeroCard == null
                                curateAndEmit(
                                    shouldRotate = false,
                                    isRefreshing = false,
                                    persist = true,
                                    emitToUi = stillEmpty
                                )
                            }
                        }
                    }
                    return@launch
                } else {
                    // Stale visible cache (>= 30 min): keep visible cards untouched and refresh
                    // quietly into disk cache for next launch or explicit pull-to-refresh.
                    refreshUpdatesCountOnly()
                    enrichJob = viewModelScope.launch {
                        val appleRawJob = async(Dispatchers.IO) {
                            runCatching { todayFeedRepository.fetchCombinedAppleFeed(forceRefresh = false) }.getOrNull()
                        }
                        val playPoolsJob = async(Dispatchers.IO) {
                            runCatching { todayFeedRepository.fetchPlayPools(forceRefresh = false) }.getOrDefault(TodayPlayPools())
                        }
                        val fetchedPlayPools = playPoolsJob.await()
                        ensureActive()
                        if (fetchedPlayPools.isPopulated()) {
                            playPools = fetchedPlayPools
                        }
                        val rawAppleFeed = appleRawJob.await()
                        ensureActive()
                        if (rawAppleFeed != null && (rawAppleFeed.cards.isNotEmpty() || rawAppleFeed.collectionStories.isNotEmpty())) {
                            val poolForCrossMatch = (playPools.allApps() + localCatalog)
                                .distinctBy { it.packageName }
                            val freshMatched = runCatching {
                                todayFeedRepository.crossMatchEditorial(
                                    combinedFeed = rawAppleFeed,
                                    existingPool = poolForCrossMatch
                                )
                            }.getOrDefault(MatchedTodayEditorial())
                            ensureActive()
                            if (freshMatched.cards.isNotEmpty() || freshMatched.collectionStories.isNotEmpty()) {
                                matchedApplePool = TodayFeedCurator.mergeMatchedPools(freshMatched, matchedApplePool)
                            }
                        }
                        curateAndEmit(
                            shouldRotate = shouldRotate || leadCollidesCrossTab,
                            isRefreshing = false,
                            persist = true,
                            emitToUi = false
                        )
                    }
                    return@launch
                }
            } finally {
                if (loadId == activeLoadId) {
                    _uiState.update { state ->
                        if (state.isRefreshing) state.copy(isRefreshing = false) else state
                    }
                }
            }
        }
    }

    private suspend fun curateAndEmit(
        shouldRotate: Boolean,
        isRefreshing: Boolean,
        persist: Boolean,
        prewarmBeforeEmit: Boolean = false,
        emitToUi: Boolean = true
    ): TodayUiState {
        val prevState = _uiState.value
        val todayDate = LocalDate.now().toString()
        val daySeed = LocalDate.now().toEpochDay()
        val crossTabExcludes = withContext(Dispatchers.IO) {
            todayFeedRepository.readCrossTabLeadPackages()
        }
        if (matchedApplePool.cards.any { it.playApp.iconUrl.isNullOrBlank() }) {
            matchedApplePool = todayFeedRepository.enrichMatchedEditorialIcons(matchedApplePool, timeoutMs = 900L)
        }

        val curated = withContext(Dispatchers.Default) {
            TodayFeedCurator.curate(
                playPools = playPools,
                localCatalog = localCatalog,
                matchedPool = matchedApplePool,
                playArtworkMap = playArtworkMap,
                rotationState = rotationState,
                crossTabLeadExcludes = crossTabExcludes,
                currentLeadPkg = prevState.leadHeroCard?.app?.packageName,
                currentLeadIsApple = prevState.leadHeroCard?.isAppleEditorial ?: false,
                currentSpotlightPkg = prevState.compactSpotlightCard?.app?.packageName,
                currentEventPkgs = prevState.todaysTopEvents.map { it.app.packageName },
                currentEventsAreApple = prevState.todaysTopEvents.any { it.isAppleEditorial },
                shouldRotate = shouldRotate,
                todayDate = todayDate,
                daySeed = daySeed,
                updatesCount = updatesCountCache
            )
        }

        val candidateUi = curated.snapshot.toUiState(isRefreshing = isRefreshing)
        val installedSnapshot = InstalledPackageMonitor.currentInstalledVersions()

        val mergedUi = candidateUi.copy(
            leadHeroCard = candidateUi.leadHeroCard ?: prevState.leadHeroCard,
            compactSpotlightCard = candidateUi.compactSpotlightCard ?: prevState.compactSpotlightCard,
            popularAppsCard = candidateUi.popularAppsCard?.takeIf { it.apps.isNotEmpty() }
                ?: prevState.popularAppsCard,
            dreamBigStoryCard = candidateUi.dreamBigStoryCard ?: prevState.dreamBigStoryCard,
            todaysTopEvents = candidateUi.todaysTopEvents.ifEmpty { prevState.todaysTopEvents },
            discoverArcadeShelf = if (candidateUi.discoverArcadeShelf.apps.isNotEmpty()) {
                candidateUi.discoverArcadeShelf
            } else {
                prevState.discoverArcadeShelf
            },
            poweredByAiShelf = if (candidateUi.poweredByAiShelf.apps.isNotEmpty()) {
                candidateUi.poweredByAiShelf
            } else {
                prevState.poweredByAiShelf
            },
            essentialDailyShelf = if (candidateUi.essentialDailyShelf.apps.isNotEmpty()) {
                candidateUi.essentialDailyShelf
            } else {
                prevState.essentialDailyShelf
            }
        ).let { ui ->
            if (installedSnapshot != null) ui.withInstallSnapshot(installedSnapshot) else ui
        }

        if (emitToUi) {
            if (prewarmBeforeEmit) {
                prewarmPriorityIcons(mergedUi, timeoutMs = 450L)
            }
            _uiState.value = mergedUi
            if (!isRefreshing && mergedUi.leadHeroCard != null && mergedUi.todaysTopEvents.isNotEmpty()) {
                (repository as? PlayAppRepository)?.cacheTodayState(mergedUi)
            }
        }

        if (persist && curated.snapshot.hasPopulatedContent()) {
            val nowMs = System.currentTimeMillis()
            lastDiskSavedAtMs = nowMs
            rotationState = curated.nextRotationState
            todayFeedRepository.saveRotationState(curated.nextRotationState)
            todayFeedRepository.saveDiskSnapshot(
                curated.snapshot.copy(
                    savedAtMs = nowMs,
                    leadHeroCard = mergedUi.leadHeroCard?.toRecord(),
                    compactSpotlightCard = mergedUi.compactSpotlightCard?.toRecord(),
                    popularApps = mergedUi.popularAppsCard?.apps?.toList().orEmpty(),
                    dreamBigStoryCard = mergedUi.dreamBigStoryCard?.toRecord(),
                    todaysTopEvents = mergedUi.todaysTopEvents.map { it.toRecord() },
                    discoverArcadeApps = mergedUi.discoverArcadeShelf.apps.toList(),
                    poweredByAiApps = mergedUi.poweredByAiShelf.apps.toList(),
                    essentialDailyApps = mergedUi.essentialDailyShelf.apps.toList(),
                    updatesCount = mergedUi.updatesCount
                )
            )
        }

        return mergedUi
    }

    private fun TodayUiState.withInstallSnapshot(versions: Map<String, Long>): TodayUiState {
        fun mapApps(list: ImmutableList<AppInfo>): ImmutableList<AppInfo> =
            list.map { SearchRepository.resolveAppInstallState(it, versions) }.toImmutableList()

        return copy(
            leadHeroCard = leadHeroCard?.let {
                it.copy(app = SearchRepository.resolveAppInstallState(it.app, versions))
            },
            compactSpotlightCard = compactSpotlightCard?.let {
                it.copy(app = SearchRepository.resolveAppInstallState(it.app, versions))
            },
            popularAppsCard = popularAppsCard?.let {
                it.copy(apps = mapApps(it.apps))
            },
            dreamBigStoryCard = dreamBigStoryCard?.let {
                it.copy(curatedApps = mapApps(it.curatedApps))
            },
            todaysTopEvents = todaysTopEvents.map { card ->
                card.copy(app = SearchRepository.resolveAppInstallState(card.app, versions))
            }.toImmutableList(),
            discoverArcadeShelf = discoverArcadeShelf.copy(apps = mapApps(discoverArcadeShelf.apps)),
            poweredByAiShelf = poweredByAiShelf.copy(apps = mapApps(poweredByAiShelf.apps)),
            essentialDailyShelf = essentialDailyShelf.copy(apps = mapApps(essentialDailyShelf.apps))
        )
    }

    private suspend fun prewarmPriorityIcons(state: TodayUiState, timeoutMs: Long = 450L) {
        val loader = appContext.imageLoader
        val targets = buildList {
            state.leadHeroCard?.app?.iconUrl?.let { add(it to icon46Px) }
            state.compactSpotlightCard?.app?.iconUrl?.let { add(it to icon64Px) }
            state.popularAppsCard?.apps?.take(5)?.forEach { app ->
                app.iconUrl?.let { add(it to icon50Px) }
            }
            state.todaysTopEvents.take(3).forEach { card ->
                card.app.iconUrl?.let { add(it to icon46Px) }
            }
        }
            .mapNotNull { (raw, px) ->
                raw.takeIf { it.isNotBlank() }?.let { upgradePlayImageUrl(it, 256) to px }
            }
            .distinct()
            .filter { (url, px) ->
                loader.memoryCache?.get(MemoryCache.Key("$url|${px}x${px}")) == null
            }

        if (targets.isEmpty()) return

        withTimeoutOrNull(timeoutMs) {
            withContext(Dispatchers.IO) {
                coroutineScope {
                    targets.map { (url, px) ->
                        async {
                            runCatching {
                                loader.execute(
                                    ImageRequest.Builder(appContext)
                                        .data(url)
                                        .size(px, px)
                                        .precision(Precision.INEXACT)
                                        .scale(Scale.FILL)
                                        .memoryCacheKey("$url|${px}x${px}")
                                        .memoryCachePolicy(CachePolicy.ENABLED)
                                        .diskCachePolicy(CachePolicy.ENABLED)
                                        .build()
                                )
                            }
                        }
                    }.awaitAll()
                }
            }
        }
    }

    private fun warmVisibleIcons(state: TodayUiState) {
        val loader = appContext.imageLoader
        val seen = HashSet<Pair<String, Int>>(48)

        fun enqueueIcon(rawUrl: String?, px: Int) {
            val url = rawUrl?.takeIf { it.isNotBlank() }?.let { upgradePlayImageUrl(it, 256) } ?: return
            if (!seen.add(url to px)) return
            val key = "$url|${px}x${px}"
            if (loader.memoryCache?.get(MemoryCache.Key(key)) != null) return
            loader.enqueue(
                ImageRequest.Builder(appContext)
                    .data(url)
                    .size(px, px)
                    .precision(Precision.INEXACT)
                    .scale(Scale.FILL)
                    .memoryCacheKey(key)
                    .memoryCachePolicy(CachePolicy.ENABLED)
                    .diskCachePolicy(CachePolicy.ENABLED)
                    .build()
            )
        }

        // Priority 1: Above-the-fold Today icons matching exact TodayScreen CrossfadeAsyncImage keys.
        enqueueIcon(state.leadHeroCard?.app?.iconUrl, icon46Px)
        enqueueIcon(state.compactSpotlightCard?.app?.iconUrl, icon64Px)
        state.popularAppsCard?.apps?.forEach { enqueueIcon(it.iconUrl, icon50Px) }
        state.todaysTopEvents.take(4).forEach { enqueueIcon(it.app.iconUrl, icon46Px) }

        // Priority 2: Below-the-fold events & 3-row discovery shelves.
        state.todaysTopEvents.drop(4).forEach { enqueueIcon(it.app.iconUrl, icon46Px) }
        state.discoverArcadeShelf.apps.take(9).forEach { enqueueIcon(it.iconUrl, icon60Px) }
        state.poweredByAiShelf.apps.take(9).forEach { enqueueIcon(it.iconUrl, icon60Px) }
        state.essentialDailyShelf.apps.take(9).forEach { enqueueIcon(it.iconUrl, icon60Px) }
    }

    private fun launchPaletteWarmup(state: TodayUiState) {
        paletteJob?.cancel()
        paletteJob = viewModelScope.launch {
            val priorityStudioUrls = ArrayList<String>(12)
            val priorityBottomUrls = ArrayList<String>(8)
            val deferredStudioUrls = ArrayList<String>(24)
            val deferredBottomUrls = ArrayList<String>(16)

            fun collectCard(
                iconUrl: String?,
                artworkUrl: String?,
                studioOut: MutableList<String>,
                bottomOut: MutableList<String>
            ) {
                iconUrl?.takeIf { it.isNotBlank() }?.let { raw ->
                    studioOut += upgradePlayImageUrl(raw, 256)
                }
                artworkUrl?.takeIf { it.isNotBlank() }?.let { url ->
                    studioOut += url
                    bottomOut += url
                }
            }

            state.leadHeroCard?.let {
                collectCard(it.app.iconUrl, it.artworkUrl, priorityStudioUrls, priorityBottomUrls)
            }
            state.compactSpotlightCard?.let {
                collectCard(it.app.iconUrl, it.backdropArtworkUrl, priorityStudioUrls, priorityBottomUrls)
            }
            state.dreamBigStoryCard?.let {
                collectCard(null, it.artworkUrl, priorityStudioUrls, priorityBottomUrls)
            }
            state.todaysTopEvents.take(2).forEach {
                collectCard(it.app.iconUrl, it.artworkUrl, priorityStudioUrls, priorityBottomUrls)
            }
            state.todaysTopEvents.drop(2).forEach {
                collectCard(it.app.iconUrl, it.artworkUrl, deferredStudioUrls, deferredBottomUrls)
            }

            ArtworkPalette.warmColors(
                context = appContext,
                studioUrls = priorityStudioUrls.distinct(),
                bottomEdgeUrls = priorityBottomUrls.distinct()
            )
            if (deferredStudioUrls.isNotEmpty() || deferredBottomUrls.isNotEmpty()) {
                // Yield briefly so visible UI icons never wait behind offscreen palette probes.
                delay(220L)
                ArtworkPalette.warmColors(
                    context = appContext,
                    studioUrls = deferredStudioUrls.distinct(),
                    bottomEdgeUrls = deferredBottomUrls.distinct()
                )
            }
        }
    }

    private fun TodayTabSnapshot.toUiState(isRefreshing: Boolean): TodayUiState = TodayUiState(
        leadHeroCard = leadHeroCard?.toTallCardUi(),
        compactSpotlightCard = compactSpotlightCard?.toSpotlightUi(),
        popularAppsCard = if (popularApps.isNotEmpty()) {
            TodayPopularAppsCardModel(
                eyebrow = "TRENDING NOW",
                title = "Try These Popular Apps",
                apps = popularApps.take(5).toImmutableList()
            )
        } else null,
        dreamBigStoryCard = dreamBigStoryCard?.toDreamBigUi(),
        todaysTopEvents = todaysTopEvents.map { it.toTallCardUi() }.toImmutableList(),
        discoverArcadeShelf = TodayDiscoveryShelfModel(
            title = "Discover Arcade",
            subtitle = "Curated standout games worth playing",
            feedKey = "today_shelf:discover_arcade",
            apps = discoverArcadeApps.toImmutableList()
        ),
        poweredByAiShelf = TodayDiscoveryShelfModel(
            title = "Powered by AI",
            subtitle = "Next-gen AI experiences across top apps",
            feedKey = "today_shelf:powered_by_ai",
            apps = poweredByAiApps.toImmutableList()
        ),
        essentialDailyShelf = TodayDiscoveryShelfModel(
            title = "Essential Daily Picks",
            subtitle = "Updated tools and favorites for everyday use",
            feedKey = "today_shelf:essential_daily",
            apps = essentialDailyApps.toImmutableList()
        ),
        updatesCount = updatesCount,
        isRefreshing = isRefreshing
    )

    private fun TodayTallCardRecord.toTallCardUi(): TodayTallCardModel {
        val cleanStatus = AppleCopySanitizer.sanitizeAppleCopy(statusLabel).ifBlank { "FEATURED" }
        val rawEyebrow = AppleCopySanitizer.sanitizeAppleCopy(eyebrow).ifBlank { "FEATURED" }
        val cleanEyebrow = if (rawEyebrow.equals(cleanStatus, ignoreCase = true)) {
            if (isGameOnly(app)) "GAME SPOTLIGHT" else "APP SPOTLIGHT"
        } else {
            rawEyebrow
        }
        return TodayTallCardModel(
            id = id,
            app = app,
            statusLabel = cleanStatus,
            eyebrow = cleanEyebrow,
            headline = AppleCopySanitizer.sanitizeAppleCopy(headline).ifBlank { cleanDisplayName(app.name) },
            subtitle = AppleCopySanitizer.sanitizeAppleCopy(subtitle),
            artworkUrl = artworkUrl,
            artworkBgColorArgb = artworkBgColorArgb,
            isAppleEditorial = isAppleEditorial
        )
    }

    private fun TodayTallCardModel.toRecord(): TodayTallCardRecord = TodayTallCardRecord(
        id = id,
        app = app,
        statusLabel = statusLabel,
        eyebrow = eyebrow,
        headline = headline,
        subtitle = subtitle,
        artworkUrl = artworkUrl,
        artworkBgColorArgb = artworkBgColorArgb,
        isAppleEditorial = isAppleEditorial
    )

    private fun TodayCompactSpotlightRecord.toSpotlightUi(): TodayCompactSpotlightModel =
        TodayCompactSpotlightModel(
            app = app,
            badgeLabel = badgeLabel,
            categoryLabel = categoryLabel,
            backdropArtworkUrl = backdropArtworkUrl,
            artworkBgColorArgb = artworkBgColorArgb
        )

    private fun TodayCompactSpotlightModel.toRecord(): TodayCompactSpotlightRecord =
        TodayCompactSpotlightRecord(
            app = app,
            badgeLabel = badgeLabel,
            categoryLabel = categoryLabel,
            backdropArtworkUrl = backdropArtworkUrl,
            artworkBgColorArgb = artworkBgColorArgb
        )

    private fun TodayDreamBigRecord.toDreamBigUi(): TodayDreamBigStoryModel =
        TodayDreamBigStoryModel(
            sectionHeading = AppleCopySanitizer.sanitizeAppleCopy(sectionHeading).ifBlank { "Dream Big" },
            eyebrow = AppleCopySanitizer.sanitizeAppleCopy(eyebrow).ifBlank { "FROM THE EDITORS" },
            headline = AppleCopySanitizer.sanitizeAppleCopy(headline).ifBlank { "Create, Learn, and Inspire Daily" },
            subtitle = AppleCopySanitizer.sanitizeAppleCopy(subtitle),
            artworkUrl = artworkUrl,
            artworkBgColorArgb = artworkBgColorArgb,
            feedKey = feedKey,
            curatedApps = curatedApps.toImmutableList()
        )

    private fun TodayDreamBigStoryModel.toRecord(): TodayDreamBigRecord =
        TodayDreamBigRecord(
            sectionHeading = sectionHeading,
            eyebrow = eyebrow,
            headline = headline,
            subtitle = subtitle,
            artworkUrl = artworkUrl,
            artworkBgColorArgb = artworkBgColorArgb,
            feedKey = feedKey,
            curatedApps = curatedApps.toList()
        )

    companion object {
        private const val TAG = "TodayViewModel"
        private const val REFRESH_BUDGET_MS = 3_800L
        private const val COLD_LOAD_BUDGET_MS = 4_500L
        private const val FEED_CACHE_TTL_MS = 30L * 60L * 1000L

        fun factory(
            application: Application,
            repository: AppRepository
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return TodayViewModel(application, repository) as T
            }
        }
    }
}
