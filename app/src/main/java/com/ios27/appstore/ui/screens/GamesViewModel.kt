package com.ios27.appstore.ui.screens

import android.app.Application
import android.util.Log
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import coil.imageLoader
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import com.ios27.appstore.R
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.ImmutableList
import com.ios27.appstore.data.model.emptyImmutableList
import com.ios27.appstore.data.model.isGameOnly
import com.ios27.appstore.data.model.toImmutableList
import com.ios27.appstore.data.model.upgradePlayImageUrl
import com.ios27.appstore.data.network.NetworkMonitor
import com.ios27.appstore.data.remote.apple.AppleEditorialFeed
import com.ios27.appstore.data.remote.apple.MatchedAppleEditorial
import com.ios27.appstore.data.remote.play.GooglePlayAuthManager
import com.ios27.appstore.data.repository.AppRepository
import com.ios27.appstore.data.repository.GamesEventRecord
import com.ios27.appstore.data.repository.GamesFeedCurator
import com.ios27.appstore.data.repository.GamesFeedRepository
import com.ios27.appstore.data.repository.GamesHeroRecord
import com.ios27.appstore.data.repository.GamesTabSnapshot
import com.ios27.appstore.data.repository.GamesWave1Pools
import com.ios27.appstore.data.repository.GamesWave2Pools
import com.ios27.appstore.data.repository.PlayAppRepository
import com.ios27.appstore.data.repository.SearchRepository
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
data class GamesCategoryPillSpec(
    val label: String,
    @DrawableRes val iconRes: Int,
    val feedKey: String
)

val GAMES_CATEGORY_PILLS: ImmutableList<GamesCategoryPillSpec> = listOf(
    GamesCategoryPillSpec("Action", R.drawable.cat_25d_action, "category:GAME:Action"),
    GamesCategoryPillSpec("Adventure", R.drawable.cat_25d_adventure, "category:GAME:Adventure"),
    GamesCategoryPillSpec("Card", R.drawable.cat_25d_card, "category:GAME:Card"),
    GamesCategoryPillSpec("Casual", R.drawable.cat_25d_casual, "category:GAME:Casual"),
    GamesCategoryPillSpec("Family", R.drawable.cat_25d_family, "category:GAME:Family"),
    GamesCategoryPillSpec("Puzzle", R.drawable.cat_25d_puzzle, "category:GAME:Puzzle"),
    GamesCategoryPillSpec("Sports", R.drawable.cat_25d_sports, "category:GAME:Sports"),
    GamesCategoryPillSpec("Strategy", R.drawable.cat_25d_strategy, "category:GAME:Strategy")
).toImmutableList()

@Immutable
data class GamesEditorialHero(
    val app: AppInfo,
    val eyebrow: String,
    val headline: String,
    val subtitle: String,
    val artworkUrl: String,
    val artworkBgColorArgb: Long? = null,
    val isAppleEditorial: Boolean = true
)

@Immutable
data class GamesEventCard(
    val app: AppInfo,
    val statusLabel: String,
    val eventKind: String,
    val eventTitle: String,
    val eventSubtitle: String,
    val artworkUrl: String,
    val artworkBgColorArgb: Long? = null,
    val isAppleEditorial: Boolean = true
)

@Immutable
data class GamesUiState(
    val categoryPills: ImmutableList<GamesCategoryPillSpec> = GAMES_CATEGORY_PILLS,
    val heroEditorialCards: ImmutableList<GamesEditorialHero> = emptyImmutableList(),
    val whatWerePlaying: ImmutableList<AppInfo> = emptyImmutableList(),
    val greatGames: ImmutableList<AppInfo> = emptyImmutableList(),
    val basedOnRecentDownloads: ImmutableList<AppInfo> = emptyImmutableList(),
    val trendingGames: ImmutableList<AppInfo> = emptyImmutableList(),
    val arcadePicksForYou: ImmutableList<AppInfo> = emptyImmutableList(),
    val moreGamesYouMightLike: ImmutableList<AppInfo> = emptyImmutableList(),
    val topFreeGames: ImmutableList<AppInfo> = emptyImmutableList(),
    val blastsFromThePast: ImmutableList<AppInfo> = emptyImmutableList(),
    val eventsYouMightLike: ImmutableList<GamesEventCard> = emptyImmutableList(),
    val bestOfWhatsHot: ImmutableList<AppInfo> = emptyImmutableList(),
    val bestGamesWithNewUpdates: ImmutableList<AppInfo> = emptyImmutableList(),
    val newGamesWeLove: ImmutableList<AppInfo> = emptyImmutableList(),
    val indieGamesWeLove: ImmutableList<AppInfo> = emptyImmutableList(),
    val updatesCount: Int = 0,
    val isRefreshing: Boolean = false
)

/**
 * Persistent ViewModel for the iOS 27 `Games` tab:
 * - Instant 0ms hydration from memory cache or full-tab disk snapshot (`games_tab_snapshot_v1.json`)
 * - Stale-While-Revalidate live Apple Games editorial scraping + cross-matching across 5 storefronts
 * - Throttled Play shelf loading (`Semaphore(3)`), strict global deduplication, and daily/PTR rotation
 * - Off-main Coil icon warmup, [ArtworkPalette] color warming, and live install/update status tracking.
 */
internal class GamesViewModel(
    application: Application,
    private val repository: AppRepository
) : AndroidViewModel(application) {

    private val daySeed: Long = LocalDate.now().toEpochDay()
    private val appContext = application.applicationContext
    private val icon60Px: Int = (60f * application.resources.displayMetrics.density).roundToInt().coerceAtLeast(1)
    private val gamesFeedRepository = GamesFeedRepository(appContext, repository)

    private var wave1 = GamesWave1Pools()
    private var wave2 = GamesWave2Pools()
    private var localCatalog: List<AppInfo> = emptyList()
    private var appleFeed = AppleEditorialFeed()
    private var matchedApplePool = MatchedAppleEditorial()
    private var activeAppleEditorial = MatchedAppleEditorial()
    private var shownHeroPkgs: List<String> = emptyList()
    private var shownEventPkgs: List<String> = emptyList()
    private var lastDiskDaySeed: Long = daySeed
    private var lastDiskSavedAtMs: Long = 0L
    private var updatesCountCache: Int = 0
    private var hydratedFromMemory = false

    private val _uiState = MutableStateFlow(initInitialState())
    val uiState: StateFlow<GamesUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null
    private var enrichJob: Job? = null
    private var paletteJob: Job? = null
    private var activeFetchJob: Job? = null
    private var activeLoadId: Long = 0L

    init {
        val current = _uiState.value
        if (current.heroEditorialCards.isNotEmpty() || current.whatWerePlaying.isNotEmpty()) {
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
                        if (cur.whatWerePlaying.isEmpty() && cur.heroEditorialCards.isEmpty()) {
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
        wave1 = GamesWave1Pools()
        wave2 = GamesWave2Pools()
        localCatalog = emptyList()
        appleFeed = AppleEditorialFeed()
        matchedApplePool = MatchedAppleEditorial()
        activeAppleEditorial = MatchedAppleEditorial()
        gamesFeedRepository.invalidateAllCaches()
        _uiState.value = GamesUiState()
        startLoading(forceRefresh = false)
    }

    private fun initInitialState(): GamesUiState {
        val memCached = (repository as? PlayAppRepository)
            ?.getCachedGamesState(GamesUiState::class.java)
        if (memCached != null && memCached.whatWerePlaying.isNotEmpty()) {
            hydratedFromMemory = true
            updatesCountCache = memCached.updatesCount
            val installed = InstalledPackageMonitor.currentInstalledVersions()
            return if (installed != null) memCached.withInstallSnapshot(installed) else memCached
        }
        return GamesUiState()
    }

    private fun observeCatalogFallback() {
        viewModelScope.launch {
            @Suppress("OPT_IN_USAGE")
            repository.observeCatalogFallbackSlice(limit = 200, gamesOnly = true)
                .distinctUntilChanged()
                .debounce(300L)
                .collect { catalog ->
                    localCatalog = catalog
                    if (loadJob?.isActive != true &&
                        _uiState.value.whatWerePlaying.isEmpty() &&
                        _uiState.value.topFreeGames.isEmpty()
                    ) {
                        val hasLocalGames = withContext(Dispatchers.Default) {
                            catalog.any { isGameOnly(it) && !it.iconUrl.isNullOrBlank() }
                        }
                        if (hasLocalGames) {
                            emitCuratedSnapshot(isRefreshing = _uiState.value.isRefreshing, persist = false)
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
        _uiState.update { state ->
            fun mapApps(list: ImmutableList<AppInfo>): ImmutableList<AppInfo> =
                list.map { SearchRepository.resolveAppInstallState(it, snapshot) }.toImmutableList()

            state.copy(
                heroEditorialCards = state.heroEditorialCards.map { hero ->
                    hero.copy(app = SearchRepository.resolveAppInstallState(hero.app, snapshot))
                }.toImmutableList(),
                eventsYouMightLike = state.eventsYouMightLike.map { event ->
                    event.copy(app = SearchRepository.resolveAppInstallState(event.app, snapshot))
                }.toImmutableList(),
                whatWerePlaying = mapApps(state.whatWerePlaying),
                greatGames = mapApps(state.greatGames),
                basedOnRecentDownloads = mapApps(state.basedOnRecentDownloads),
                trendingGames = mapApps(state.trendingGames),
                arcadePicksForYou = mapApps(state.arcadePicksForYou),
                moreGamesYouMightLike = mapApps(state.moreGamesYouMightLike),
                topFreeGames = mapApps(state.topFreeGames),
                blastsFromThePast = mapApps(state.blastsFromThePast),
                bestOfWhatsHot = mapApps(state.bestOfWhatsHot),
                bestGamesWithNewUpdates = mapApps(state.bestGamesWithNewUpdates),
                newGamesWeLove = mapApps(state.newGamesWeLove),
                indieGamesWeLove = mapApps(state.indieGamesWeLove)
            )
        }
    }

    private fun refreshUpdatesCountOnly() {
        viewModelScope.launch {
            val count = gamesFeedRepository.fetchAvailableUpdatesCount()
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
                if (!forceRefresh && _uiState.value.whatWerePlaying.isEmpty()) {
                    val snapshot = withContext(Dispatchers.IO) { gamesFeedRepository.loadDiskSnapshot() }
                    if (snapshot != null) {
                        lastDiskSavedAtMs = snapshot.savedAtMs
                        val hydratedUi = withContext(Dispatchers.Default) {
                            wave1 = GamesWave1Pools(
                                whatWerePlaying = snapshot.whatWerePlaying,
                                greatGames = snapshot.greatGames,
                                basedOnRecentDownloads = snapshot.basedOnRecentDownloads,
                                trendingGames = snapshot.trendingGames,
                                topFreeGames = snapshot.topFreeGames
                            )
                            wave2 = GamesWave2Pools(
                                arcadePicksForYou = snapshot.arcadePicksForYou,
                                moreGamesYouMightLike = snapshot.moreGamesYouMightLike,
                                blastsFromThePast = snapshot.blastsFromThePast,
                                bestOfWhatsHot = snapshot.bestOfWhatsHot,
                                bestGamesWithNewUpdates = snapshot.bestGamesWithNewUpdates,
                                newGamesWeLove = snapshot.newGamesWeLove,
                                indieGamesWeLove = snapshot.indieGamesWeLove
                            )
                            matchedApplePool = snapshot.matchedEditorial
                            lastDiskDaySeed = snapshot.lastDaySeed
                            shownHeroPkgs = snapshot.shownHeroPkgs
                            shownEventPkgs = snapshot.shownEventPkgs
                            updatesCountCache = snapshot.updatesCount

                            val effectiveSnapshot = if (snapshot.lastDaySeed != daySeed && snapshot.matchedEditorial.heroes.isNotEmpty()) {
                                val rotated = GamesFeedCurator.rotateAppleEditorialPool(
                                    pool = snapshot.matchedEditorial,
                                    daySeed = daySeed,
                                    forceRotateUnshown = true,
                                    previousShownHeroPkgs = snapshot.shownHeroPkgs,
                                    previousShownEventPkgs = snapshot.shownEventPkgs
                                )
                                activeAppleEditorial = rotated.rotatedEditorial
                                shownHeroPkgs = rotated.nextShownHeroPkgs
                                shownEventPkgs = rotated.nextShownEventPkgs
                                lastDiskDaySeed = daySeed
                                val reCurated = GamesFeedCurator.curateSnapshot(
                                    w1 = wave1,
                                    w2 = wave2,
                                    localCatalog = emptyList(),
                                    activeEditorial = activeAppleEditorial,
                                    matchedPool = matchedApplePool,
                                    shownHeroPkgs = shownHeroPkgs,
                                    shownEventPkgs = shownEventPkgs,
                                    updatesCount = updatesCountCache,
                                    daySeed = daySeed
                                )
                                reCurated.copy(
                                    heroEditorialCards = reCurated.heroEditorialCards.ifEmpty { snapshot.heroEditorialCards },
                                    eventsYouMightLike = reCurated.eventsYouMightLike.ifEmpty { snapshot.eventsYouMightLike }
                                )
                            } else {
                                activeAppleEditorial = snapshot.matchedEditorial
                                snapshot
                            }
                            val resolvedSnapshot = effectiveSnapshot.toUiState(isRefreshing = false)
                            val installed = InstalledPackageMonitor.currentInstalledVersions()
                            if (installed != null) resolvedSnapshot.withInstallSnapshot(installed) else resolvedSnapshot
                        }
                        _uiState.value = hydratedUi
                        (repository as? PlayAppRepository)?.cacheGamesState(hydratedUi)
                        warmVisibleIcons(hydratedUi)
                        launchPaletteWarmup(hydratedUi)
                    }
                }
                if (!NetworkMonitor.isOnline.value) {
                    _uiState.update { it.copy(isRefreshing = false) }
                    return@launch
                }
                if (forceRefresh) {
                    (repository as? PlayAppRepository)?.invalidateLiveCache(clearArcadeSnapshot = false)
                    // Keep currently visible cards intact until refresh completes (never wipe to empty).
                    _uiState.update { it.copy(isRefreshing = true) }

                    val existingVisibleState = _uiState.value
                    val hasFullVisibleCache = existingVisibleState.whatWerePlaying.isNotEmpty() &&
                        existingVisibleState.blastsFromThePast.isNotEmpty()

                    val fetchSupervisor = SupervisorJob(viewModelScope.coroutineContext[Job])
                    activeFetchJob = fetchSupervisor
                    val fetchScope = CoroutineScope(viewModelScope.coroutineContext + fetchSupervisor)

                    val fetchedUpdates = AtomicReference<Int?>(null)
                    val fetchedW1 = AtomicReference<GamesWave1Pools?>(null)
                    val fetchedEditorial = AtomicReference<Pair<AppleEditorialFeed, MatchedAppleEditorial>?>(null)

                    val updatesD = fetchScope.async(Dispatchers.IO) {
                        gamesFeedRepository.fetchAvailableUpdatesCount().also { fetchedUpdates.set(it) }
                    }
                    val w1D = fetchScope.async(Dispatchers.IO) {
                        gamesFeedRepository.fetchWave1().also {
                            if (it != GamesWave1Pools()) fetchedW1.set(it)
                        }
                    }
                    val editorialD = fetchScope.async(Dispatchers.IO) {
                        val poolSnapshot = (wave1.whatWerePlaying + wave1.greatGames + wave1.topFreeGames +
                            wave1.trendingGames + wave1.basedOnRecentDownloads +
                            wave2.arcadePicksForYou + wave2.moreGamesYouMightLike +
                            wave2.blastsFromThePast + wave2.bestOfWhatsHot +
                            wave2.bestGamesWithNewUpdates + wave2.newGamesWeLove +
                            wave2.indieGamesWeLove + localCatalog)
                            .filter { isGameOnly(it) }
                            .distinctBy { it.packageName }
                        gamesFeedRepository.fetchAndCrossMatchEditorial(
                            forceRefresh = true,
                            existingPool = poolSnapshot
                        ).also { fetchedEditorial.set(it) }
                    }

                    // Strictly bound pull-to-refresh wait under 3.8s; Deferreds run on fetchScope so
                    // withTimeoutOrNull returns immediately even if blocking network sockets are slow.
                    withTimeoutOrNull(REFRESH_BUDGET_MS) {
                        coroutineScope {
                            launch { updatesD.await() }
                            launch { w1D.await() }
                            launch { editorialD.await() }
                        }
                    }

                    fetchedUpdates.get()?.let { updatesCountCache = it }
                    fetchedW1.get()?.let { wave1 = it }

                    var rotatedDuringPtr = false
                    val editorialResult = fetchedEditorial.get()
                    if (editorialResult != null) {
                        val (fetchedFeed, freshMatched) = editorialResult
                        appleFeed = fetchedFeed
                        if (freshMatched.heroes.isNotEmpty() || freshMatched.events.isNotEmpty()) {
                            val mergedPool = GamesFeedCurator.mergeMatchedPools(freshMatched, matchedApplePool)
                            matchedApplePool = mergedPool
                            val rotated = GamesFeedCurator.rotateAppleEditorialPool(
                                pool = mergedPool,
                                daySeed = daySeed,
                                forceRotateUnshown = true,
                                previousShownHeroPkgs = shownHeroPkgs,
                                previousShownEventPkgs = shownEventPkgs
                            )
                            activeAppleEditorial = rotated.rotatedEditorial
                            shownHeroPkgs = rotated.nextShownHeroPkgs
                            shownEventPkgs = rotated.nextShownEventPkgs
                            lastDiskDaySeed = daySeed
                            rotatedDuringPtr = true
                        }
                    } else if (matchedApplePool.heroes.isNotEmpty() || matchedApplePool.events.isNotEmpty()) {
                        val rotated = GamesFeedCurator.rotateAppleEditorialPool(
                            pool = matchedApplePool,
                            daySeed = daySeed,
                            forceRotateUnshown = true,
                            previousShownHeroPkgs = shownHeroPkgs,
                            previousShownEventPkgs = shownEventPkgs
                        )
                        activeAppleEditorial = rotated.rotatedEditorial
                        shownHeroPkgs = rotated.nextShownHeroPkgs
                        shownEventPkgs = rotated.nextShownEventPkgs
                        lastDiskDaySeed = daySeed
                        rotatedDuringPtr = true
                    }

                    val hasLiveUpdate = fetchedW1.get() != null || rotatedDuringPtr
                    val finalUi = if (hasLiveUpdate || !hasFullVisibleCache) {
                        emitCuratedSnapshot(isRefreshing = false, persist = true)
                    } else {
                        _uiState.value.copy(
                            updatesCount = updatesCountCache,
                            isRefreshing = false
                        ).also { _uiState.value = it }
                    }
                    hydratedFromMemory = true
                    warmVisibleIcons(finalUi)
                    launchPaletteWarmup(finalUi)

                    Log.d(
                        TAG,
                        "GamesViewModel PTR ready (<=3.8s): matched=${finalUi.heroEditorialCards.size} heroes, " +
                            "${finalUi.eventsYouMightLike.size} events, topFree=${finalUi.topFreeGames.size}"
                    )

                    // Wave 2 + any slow Wave 1/Editorial + Palette warmup in background AFTER isRefreshing = false
                    enrichJob = viewModelScope.launch {
                        var changed = false
                        if (fetchedW1.get() == null) {
                            val bgW1 = runCatching { w1D.await() }.getOrNull()
                            ensureActive()
                            if (bgW1 != null && bgW1 != GamesWave1Pools()) {
                                wave1 = bgW1
                                changed = true
                            }
                        }
                        if (fetchedEditorial.get() == null) {
                            val bgEd = runCatching { editorialD.await() }.getOrNull()
                            ensureActive()
                            if (bgEd != null) {
                                val (bgFeed, bgMatched) = bgEd
                                appleFeed = bgFeed
                                if (bgMatched.heroes.isNotEmpty() || bgMatched.events.isNotEmpty()) {
                                    val mergedPool = GamesFeedCurator.mergeMatchedPools(bgMatched, matchedApplePool)
                                    matchedApplePool = mergedPool
                                    val rotated = GamesFeedCurator.rotateAppleEditorialPool(
                                        pool = mergedPool,
                                        daySeed = daySeed,
                                        forceRotateUnshown = !rotatedDuringPtr,
                                        previousShownHeroPkgs = shownHeroPkgs,
                                        previousShownEventPkgs = shownEventPkgs
                                    )
                                    activeAppleEditorial = rotated.rotatedEditorial
                                    shownHeroPkgs = rotated.nextShownHeroPkgs
                                    shownEventPkgs = rotated.nextShownEventPkgs
                                    lastDiskDaySeed = daySeed
                                    changed = true
                                }
                            }
                        }
                        val w2Result = runCatching { gamesFeedRepository.fetchWave2() }.getOrNull()
                        ensureActive()
                        if (w2Result != null && w2Result != GamesWave2Pools()) {
                            wave2 = w2Result
                            changed = true
                        }
                        val bgUpdates = runCatching { updatesD.await() }.getOrNull()
                        ensureActive()
                        if (bgUpdates != null && fetchedUpdates.get() == null) {
                            updatesCountCache = bgUpdates
                            changed = true
                        }
                        if (changed) {
                            val updatedUi = emitCuratedSnapshot(isRefreshing = false, persist = true)
                            warmVisibleIcons(updatedUi)
                            launchPaletteWarmup(updatedUi)
                        }
                    }
                    return@launch
                }

                val existingVisibleState = _uiState.value
                val hasVisibleGamesContent = existingVisibleState.whatWerePlaying.isNotEmpty() &&
                    existingVisibleState.heroEditorialCards.isNotEmpty()
                val cacheAgeMs = if (lastDiskSavedAtMs > 0L) {
                    (System.currentTimeMillis() - lastDiskSavedAtMs).coerceAtLeast(0L)
                } else {
                    Long.MAX_VALUE
                }

                // Fresh cache (< 30 min) or in-memory hit: keep visible feed 100% calm (zero rug-pull).
                if (hasVisibleGamesContent && (hydratedFromMemory || cacheAgeMs < FEED_CACHE_TTL_MS)) {
                    refreshUpdatesCountOnly()
                    warmVisibleIcons(existingVisibleState)
                    return@launch
                }

                val updatesJob = async { gamesFeedRepository.fetchAvailableUpdatesCount() }

                if (!hasVisibleGamesContent) {
                    // Cold launch with empty shimmer: single-flight parallel Wave 1 + Apple editorial
                    // bounded by 4.5s so Games renders cleanly in a single pass.
                    val fetchSupervisor = SupervisorJob(viewModelScope.coroutineContext[Job])
                    activeFetchJob = fetchSupervisor
                    val fetchScope = CoroutineScope(viewModelScope.coroutineContext + fetchSupervisor)

                    val fetchedW1 = AtomicReference<GamesWave1Pools?>(null)
                    val fetchedEditorial = AtomicReference<Pair<AppleEditorialFeed, MatchedAppleEditorial>?>(null)

                    val w1D = fetchScope.async(Dispatchers.IO) {
                        runCatching { gamesFeedRepository.fetchWave1() }
                            .getOrDefault(GamesWave1Pools())
                            .also { if (it != GamesWave1Pools()) fetchedW1.set(it) }
                    }
                    val fastD = fetchScope.async(Dispatchers.IO) {
                        runCatching { gamesFeedRepository.fetchPrimaryFastPools() }
                            .getOrDefault(GamesWave1Pools())
                    }
                    val editorialD = fetchScope.async(Dispatchers.IO) {
                        withTimeoutOrNull(900L) { fastD.await() }
                        val poolSeed = (fetchedW1.get() ?: runCatching { fastD.getCompleted() }.getOrNull() ?: wave1)
                        val poolSnapshot = (poolSeed.whatWerePlaying + poolSeed.greatGames + poolSeed.topFreeGames +
                            poolSeed.trendingGames + poolSeed.basedOnRecentDownloads + localCatalog)
                            .filter { isGameOnly(it) }
                            .distinctBy { it.packageName }
                        runCatching {
                            gamesFeedRepository.fetchAndCrossMatchEditorial(
                                forceRefresh = false,
                                existingPool = poolSnapshot
                            )
                        }.getOrNull()?.also { fetchedEditorial.set(it) }
                    }

                    withTimeoutOrNull(COLD_LOAD_BUDGET_MS) {
                        coroutineScope {
                            launch { w1D.await() }
                            launch { editorialD.await() }
                        }
                    }

                    val bestW1 = fetchedW1.get()
                        ?: withTimeoutOrNull(1_000L) { fastD.await() }?.takeIf { it != GamesWave1Pools() }
                    if (bestW1 != null && bestW1 != GamesWave1Pools()) {
                        wave1 = bestW1
                    }
                    fetchedEditorial.get()?.let { (fetchedFeed, freshMatched) ->
                        appleFeed = fetchedFeed
                        if (freshMatched.heroes.isNotEmpty() || freshMatched.events.isNotEmpty()) {
                            val mergedPool = GamesFeedCurator.mergeMatchedPools(freshMatched, matchedApplePool)
                            matchedApplePool = mergedPool
                            val rotated = GamesFeedCurator.rotateAppleEditorialPool(
                                pool = mergedPool,
                                daySeed = daySeed,
                                forceRotateUnshown = lastDiskDaySeed != daySeed,
                                previousShownHeroPkgs = shownHeroPkgs,
                                previousShownEventPkgs = shownEventPkgs
                            )
                            activeAppleEditorial = rotated.rotatedEditorial
                            shownHeroPkgs = rotated.nextShownHeroPkgs
                            shownEventPkgs = rotated.nextShownEventPkgs
                            lastDiskDaySeed = daySeed
                        }
                    }

                    updatesCountCache = withTimeoutOrNull(600L) { updatesJob.await() } ?: updatesCountCache

                    val initialUi = emitCuratedSnapshot(isRefreshing = false, persist = true)
                    hydratedFromMemory = true
                    warmVisibleIcons(initialUi)
                    launchPaletteWarmup(initialUi)

                    // Quietly finish Wave 2 / any slow fetches to disk cache (only filling empty Wave 2
                    // lower shelves; never overwriting visible Hero or What We're Playing).
                    enrichJob = viewModelScope.launch {
                        val bgW1 = if (fetchedW1.get() == null) runCatching { w1D.await() }.getOrNull() else null
                        ensureActive()
                        if (bgW1 != null && bgW1 != GamesWave1Pools()) {
                            wave1 = bgW1
                        }
                        if (fetchedEditorial.get() == null) {
                            val bgEd = runCatching { editorialD.await() }.getOrNull()
                            ensureActive()
                            if (bgEd != null) {
                                val (bgFeed, bgMatched) = bgEd
                                appleFeed = bgFeed
                                if (bgMatched.heroes.isNotEmpty() || bgMatched.events.isNotEmpty()) {
                                    val mergedPool = GamesFeedCurator.mergeMatchedPools(bgMatched, matchedApplePool)
                                    matchedApplePool = mergedPool
                                    activeAppleEditorial = mergedPool
                                }
                            }
                        }
                        val w2Result = runCatching { gamesFeedRepository.fetchWave2() }.getOrNull()
                        ensureActive()
                        if (w2Result != null && w2Result != GamesWave2Pools()) {
                            wave2 = w2Result
                        }
                        emitCuratedSnapshot(isRefreshing = false, persist = true, emitToUi = false)
                    }
                    return@launch
                } else {
                    // Stale visible cache (>= 30 min): keep visible cards untouched and refresh
                    // quietly into disk cache for next launch or explicit pull-to-refresh.
                    refreshUpdatesCountOnly()
                    enrichJob = viewModelScope.launch {
                        val editorialJob = async(Dispatchers.IO) {
                            val poolSnapshot = (wave1.whatWerePlaying + wave1.greatGames + wave1.topFreeGames +
                                wave1.trendingGames + wave1.basedOnRecentDownloads +
                                wave2.arcadePicksForYou + wave2.moreGamesYouMightLike +
                                wave2.blastsFromThePast + wave2.bestOfWhatsHot +
                                wave2.bestGamesWithNewUpdates + wave2.newGamesWeLove +
                                wave2.indieGamesWeLove + localCatalog)
                                .filter { isGameOnly(it) }
                                .distinctBy { it.packageName }
                            runCatching {
                                gamesFeedRepository.fetchAndCrossMatchEditorial(
                                    forceRefresh = false,
                                    existingPool = poolSnapshot
                                )
                            }.getOrNull()
                        }
                        val w1Result = runCatching { gamesFeedRepository.fetchWave1() }.getOrDefault(GamesWave1Pools())
                        ensureActive()
                        if (w1Result != GamesWave1Pools()) {
                            wave1 = w1Result
                        }
                        val edRes = editorialJob.await()
                        ensureActive()
                        if (edRes != null) {
                            val (fetchedFeed, freshMatched) = edRes
                            appleFeed = fetchedFeed
                            if (freshMatched.heroes.isNotEmpty() || freshMatched.events.isNotEmpty()) {
                                val mergedPool = GamesFeedCurator.mergeMatchedPools(freshMatched, matchedApplePool)
                                matchedApplePool = mergedPool
                                val rotated = GamesFeedCurator.rotateAppleEditorialPool(
                                    pool = mergedPool,
                                    daySeed = daySeed,
                                    forceRotateUnshown = lastDiskDaySeed != daySeed,
                                    previousShownHeroPkgs = shownHeroPkgs,
                                    previousShownEventPkgs = shownEventPkgs
                                )
                                activeAppleEditorial = rotated.rotatedEditorial
                                shownHeroPkgs = rotated.nextShownHeroPkgs
                                shownEventPkgs = rotated.nextShownEventPkgs
                                lastDiskDaySeed = daySeed
                            }
                        }
                        val w2Result = runCatching { gamesFeedRepository.fetchWave2() }.getOrDefault(GamesWave2Pools())
                        ensureActive()
                        if (w2Result != GamesWave2Pools()) {
                            wave2 = w2Result
                        }
                        emitCuratedSnapshot(isRefreshing = false, persist = true, emitToUi = false)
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

    private suspend fun emitCuratedSnapshot(
        isRefreshing: Boolean,
        persist: Boolean,
        emitToUi: Boolean = true
    ): GamesUiState {
        val prevState = _uiState.value
        val snapshot = withContext(Dispatchers.Default) {
            GamesFeedCurator.curateSnapshot(
                w1 = wave1,
                w2 = wave2,
                localCatalog = localCatalog,
                activeEditorial = activeAppleEditorial,
                matchedPool = matchedApplePool,
                shownHeroPkgs = shownHeroPkgs,
                shownEventPkgs = shownEventPkgs,
                updatesCount = updatesCountCache,
                daySeed = daySeed
            )
        }
        val candidateUi = snapshot.toUiState(isRefreshing = isRefreshing)
        val installedSnapshot = InstalledPackageMonitor.currentInstalledVersions()

        val mergedUi = candidateUi.copy(
            heroEditorialCards = candidateUi.heroEditorialCards.ifEmpty { prevState.heroEditorialCards },
            whatWerePlaying = candidateUi.whatWerePlaying.ifEmpty { prevState.whatWerePlaying },
            greatGames = candidateUi.greatGames.ifEmpty { prevState.greatGames },
            basedOnRecentDownloads = candidateUi.basedOnRecentDownloads.ifEmpty { prevState.basedOnRecentDownloads },
            trendingGames = candidateUi.trendingGames.ifEmpty { prevState.trendingGames },
            arcadePicksForYou = candidateUi.arcadePicksForYou.ifEmpty { prevState.arcadePicksForYou },
            moreGamesYouMightLike = candidateUi.moreGamesYouMightLike.ifEmpty { prevState.moreGamesYouMightLike },
            topFreeGames = candidateUi.topFreeGames.ifEmpty { prevState.topFreeGames },
            blastsFromThePast = candidateUi.blastsFromThePast.ifEmpty { prevState.blastsFromThePast },
            eventsYouMightLike = candidateUi.eventsYouMightLike.ifEmpty { prevState.eventsYouMightLike },
            bestOfWhatsHot = candidateUi.bestOfWhatsHot.ifEmpty { prevState.bestOfWhatsHot },
            bestGamesWithNewUpdates = candidateUi.bestGamesWithNewUpdates.ifEmpty { prevState.bestGamesWithNewUpdates },
            newGamesWeLove = candidateUi.newGamesWeLove.ifEmpty { prevState.newGamesWeLove },
            indieGamesWeLove = candidateUi.indieGamesWeLove.ifEmpty { prevState.indieGamesWeLove }
        ).let { ui ->
            if (installedSnapshot != null) ui.withInstallSnapshot(installedSnapshot) else ui
        }

        if (emitToUi) {
            _uiState.value = mergedUi
            if (!isRefreshing && mergedUi.whatWerePlaying.isNotEmpty()) {
                (repository as? PlayAppRepository)?.cacheGamesState(mergedUi)
            }
        }
        if (persist && snapshot.hasPopulatedContent()) {
            val nowMs = System.currentTimeMillis()
            lastDiskSavedAtMs = nowMs
            gamesFeedRepository.saveDiskSnapshot(
                snapshot.copy(
                    savedAtMs = nowMs,
                    heroEditorialCards = mergedUi.heroEditorialCards.map { it.toRecord() },
                    eventsYouMightLike = mergedUi.eventsYouMightLike.map { it.toRecord() },
                    whatWerePlaying = mergedUi.whatWerePlaying.toList(),
                    greatGames = mergedUi.greatGames.toList(),
                    basedOnRecentDownloads = mergedUi.basedOnRecentDownloads.toList(),
                    trendingGames = mergedUi.trendingGames.toList(),
                    arcadePicksForYou = mergedUi.arcadePicksForYou.toList(),
                    moreGamesYouMightLike = mergedUi.moreGamesYouMightLike.toList(),
                    topFreeGames = mergedUi.topFreeGames.toList(),
                    blastsFromThePast = mergedUi.blastsFromThePast.toList(),
                    bestOfWhatsHot = mergedUi.bestOfWhatsHot.toList(),
                    bestGamesWithNewUpdates = mergedUi.bestGamesWithNewUpdates.toList(),
                    newGamesWeLove = mergedUi.newGamesWeLove.toList(),
                    indieGamesWeLove = mergedUi.indieGamesWeLove.toList()
                )
            )
        }
        return mergedUi
    }

    private fun GamesUiState.withInstallSnapshot(versions: Map<String, Long>): GamesUiState {
        fun mapApps(list: ImmutableList<AppInfo>): ImmutableList<AppInfo> =
            list.map { SearchRepository.resolveAppInstallState(it, versions) }.toImmutableList()

        return copy(
            heroEditorialCards = heroEditorialCards.map { it.copy(app = SearchRepository.resolveAppInstallState(it.app, versions)) }.toImmutableList(),
            eventsYouMightLike = eventsYouMightLike.map { it.copy(app = SearchRepository.resolveAppInstallState(it.app, versions)) }.toImmutableList(),
            whatWerePlaying = mapApps(whatWerePlaying),
            greatGames = mapApps(greatGames),
            basedOnRecentDownloads = mapApps(basedOnRecentDownloads),
            trendingGames = mapApps(trendingGames),
            arcadePicksForYou = mapApps(arcadePicksForYou),
            moreGamesYouMightLike = mapApps(moreGamesYouMightLike),
            topFreeGames = mapApps(topFreeGames),
            blastsFromThePast = mapApps(blastsFromThePast),
            bestOfWhatsHot = mapApps(bestOfWhatsHot),
            bestGamesWithNewUpdates = mapApps(bestGamesWithNewUpdates),
            newGamesWeLove = mapApps(newGamesWeLove),
            indieGamesWeLove = mapApps(indieGamesWeLove)
        )
    }

    private fun warmVisibleIcons(state: GamesUiState) {
        val urls = (
            state.whatWerePlaying.take(6) +
                state.greatGames.take(6) +
                state.basedOnRecentDownloads.take(4) +
                state.topFreeGames.take(6)
            )
            .mapNotNull { it.iconUrl?.let { u -> upgradePlayImageUrl(u, 256) } }
            .distinct()
        val loader = appContext.imageLoader
        urls.forEach { url ->
            loader.enqueue(
                ImageRequest.Builder(appContext)
                    .data(url)
                    .size(icon60Px, icon60Px)
                    .precision(Precision.INEXACT)
                    .scale(Scale.FILL)
                    .memoryCacheKey("$url|${icon60Px}x${icon60Px}")
                    .build()
            )
        }
    }

    private fun launchPaletteWarmup(state: GamesUiState) {
        paletteJob?.cancel()
        paletteJob = viewModelScope.launch {
            val studioUrls = ArrayList<String>(24)
            val bottomUrls = ArrayList<String>(20)

            fun collectCard(iconUrl: String?, artworkUrl: String?) {
                iconUrl?.takeIf { it.isNotBlank() }?.let { raw ->
                    studioUrls += raw
                }
                artworkUrl.takeIf { !it.isNullOrBlank() }?.let { url ->
                    studioUrls += url
                    bottomUrls += url
                }
            }

            state.heroEditorialCards.forEach { collectCard(it.app.iconUrl, it.artworkUrl) }
            state.eventsYouMightLike.forEach { collectCard(it.app.iconUrl, it.artworkUrl) }

            ArtworkPalette.warmColors(
                context = appContext,
                studioUrls = studioUrls,
                bottomEdgeUrls = bottomUrls
            )
        }
    }

    private fun GamesTabSnapshot.toUiState(isRefreshing: Boolean): GamesUiState = GamesUiState(
        categoryPills = GAMES_CATEGORY_PILLS,
        heroEditorialCards = heroEditorialCards.map { it.toHeroUi() }.toImmutableList(),
        whatWerePlaying = whatWerePlaying.toImmutableList(),
        greatGames = greatGames.toImmutableList(),
        basedOnRecentDownloads = basedOnRecentDownloads.toImmutableList(),
        trendingGames = trendingGames.toImmutableList(),
        arcadePicksForYou = arcadePicksForYou.toImmutableList(),
        moreGamesYouMightLike = moreGamesYouMightLike.toImmutableList(),
        topFreeGames = topFreeGames.toImmutableList(),
        blastsFromThePast = blastsFromThePast.toImmutableList(),
        eventsYouMightLike = eventsYouMightLike.map { it.toEventUi() }.toImmutableList(),
        bestOfWhatsHot = bestOfWhatsHot.toImmutableList(),
        bestGamesWithNewUpdates = bestGamesWithNewUpdates.toImmutableList(),
        newGamesWeLove = newGamesWeLove.toImmutableList(),
        indieGamesWeLove = indieGamesWeLove.toImmutableList(),
        updatesCount = updatesCount,
        isRefreshing = isRefreshing
    )

    private fun GamesHeroRecord.toHeroUi(): GamesEditorialHero = GamesEditorialHero(
        app = app,
        eyebrow = eyebrow,
        headline = headline,
        subtitle = subtitle,
        artworkUrl = artworkUrl,
        artworkBgColorArgb = artworkBgColorArgb,
        isAppleEditorial = isAppleEditorial
    )

    private fun GamesEditorialHero.toRecord(): GamesHeroRecord = GamesHeroRecord(
        app = app,
        eyebrow = eyebrow,
        headline = headline,
        subtitle = subtitle,
        artworkUrl = artworkUrl,
        artworkBgColorArgb = artworkBgColorArgb,
        isAppleEditorial = isAppleEditorial
    )

    private fun GamesEventRecord.toEventUi(): GamesEventCard = GamesEventCard(
        app = app,
        statusLabel = statusLabel,
        eventKind = eventKind,
        eventTitle = eventTitle,
        eventSubtitle = eventSubtitle,
        artworkUrl = artworkUrl,
        artworkBgColorArgb = artworkBgColorArgb,
        isAppleEditorial = isAppleEditorial
    )

    private fun GamesEventCard.toRecord(): GamesEventRecord = GamesEventRecord(
        app = app,
        statusLabel = statusLabel,
        eventKind = eventKind,
        eventTitle = eventTitle,
        eventSubtitle = eventSubtitle,
        artworkUrl = artworkUrl,
        artworkBgColorArgb = artworkBgColorArgb,
        isAppleEditorial = isAppleEditorial
    )

    companion object {
        private const val TAG = "GamesViewModel"
        private const val REFRESH_BUDGET_MS = 3_800L
        private const val COLD_LOAD_BUDGET_MS = 4_500L
        private const val FEED_CACHE_TTL_MS = 30L * 60L * 1000L

        fun factory(
            application: Application,
            repository: AppRepository
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return GamesViewModel(application, repository) as T
            }
        }
    }
}
