package com.ios27.appstore.ui.screens

import android.app.Application
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.ImmutableList
import com.ios27.appstore.data.model.emptyImmutableList
import com.ios27.appstore.data.model.toImmutableList
import com.ios27.appstore.data.network.NetworkMonitor
import com.ios27.appstore.data.remote.apple.AppleGamesTabSource
import com.ios27.appstore.data.remote.apple.GamesCopySanitizer
import com.ios27.appstore.data.remote.apple.GamesBreakoutItem
import com.ios27.appstore.data.remote.apple.GamesCategoryTileItem
import com.ios27.appstore.data.remote.apple.GamesChartType
import com.ios27.appstore.data.remote.apple.GamesEditorialBrickItem
import com.ios27.appstore.data.remote.apple.GamesRawShelf
import com.ios27.appstore.data.remote.apple.GamesRibbonPillItem
import com.ios27.appstore.data.remote.apple.GamesShelfKind
import com.ios27.appstore.data.remote.play.GooglePlayAuthManager
import com.ios27.appstore.data.repository.AppRepository
import com.ios27.appstore.data.repository.GamesFeedRepository
import com.ios27.appstore.data.repository.GamesMatchedEventRecord
import com.ios27.appstore.data.repository.GamesMatchedHeroRecord
import com.ios27.appstore.data.repository.GamesResolvedShelfCache
import com.ios27.appstore.data.repository.GamesResolvedShelfRecord
import com.ios27.appstore.data.repository.GamesShelfLoadState
import com.ios27.appstore.data.repository.GamesTabDiskSnapshot
import com.ios27.appstore.data.repository.PlayAppRepository
import com.ios27.appstore.data.settings.SettingsRepository
import com.ios27.appstore.installer.root.InstalledPackageMonitor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

@Immutable
data class GamesRibbonPillUiModel(
    val id: String,
    val title: String,
    val iconUrl: String,
    val pageUrl: String,
    val feedKey: String
)

@Immutable
data class GamesEditorialHero(
    val id: String,
    val app: AppInfo,
    val eyebrow: String,
    val headline: String,
    val subtitle: String,
    val artworkUrl: String,
    val artworkBgColorArgb: Long? = null,
    val artworkTextColorArgb: Long? = null,
    val badgeText: String = "",
    val pageUrl: String = ""
)

@Immutable
data class GamesEventCard(
    val id: String,
    val app: AppInfo,
    val badge: String,
    val formattedDate: String,
    val title: String,
    val subtitle: String,
    val artworkUrl: String,
    val artworkBgColorArgb: Long? = null,
    val pageUrl: String = ""
)

@Immutable
data class GamesEditorialBrickUiModel(
    val id: String,
    val title: String,
    val subtitle: String,
    val artworkUrl: String,
    val bgColorArgb: Long?,
    val pageUrl: String
)

@Immutable
data class GamesBreakoutUiModel(
    val id: String,
    val eyebrow: String,
    val title: String,
    val subtitle: String,
    val artworkUrl: String,
    val videoUrl: String = "",
    val bgColorArgb: Long?,
    val pageUrl: String
)

@Immutable
data class GamesCategoryTileUiModel(
    val id: String,
    val title: String,
    val artworkUrl: String,
    val bgColorArgb: Long?,
    val pageUrl: String,
    val feedKey: String
)

@Immutable
data class GamesShelfUiModel(
    val id: String,
    val title: String,
    val subtitle: String,
    val contentType: String,
    val kind: GamesShelfKind = GamesShelfKind.LOCKUPS,
    val chartType: GamesChartType = GamesChartType.NONE,
    val loadState: GamesShelfLoadState = GamesShelfLoadState.PENDING,
    val apps: ImmutableList<AppInfo> = emptyImmutableList(),
    val events: ImmutableList<GamesEventCard> = emptyImmutableList(),
    val bricks: ImmutableList<GamesEditorialBrickUiModel> = emptyImmutableList(),
    val breakout: GamesBreakoutUiModel? = null,
    val categoryTiles: ImmutableList<GamesCategoryTileUiModel> = emptyImmutableList()
)

@Immutable
data class GamesUiState(
    val ribbonPills: ImmutableList<GamesRibbonPillUiModel> = emptyImmutableList(),
    val heroEditorialCards: ImmutableList<GamesEditorialHero> = emptyImmutableList(),
    val shelves: ImmutableList<GamesShelfUiModel> = emptyImmutableList(),
    val eventsYouMightLike: ImmutableList<GamesEventCard> = emptyImmutableList(),
    val updatesCount: Int = 0,
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val hasError: Boolean = false,
    val allShelvesSettled: Boolean = false
) {
    val hasContent: Boolean
        get() = heroEditorialCards.isNotEmpty() ||
            shelves.any {
                it.apps.isNotEmpty() || it.events.isNotEmpty() ||
                    it.bricks.isNotEmpty() || it.breakout != null || it.categoryTiles.isNotEmpty()
            }
}

internal class GamesViewModel(
    application: Application,
    private val repository: AppRepository
) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val gamesFeedRepository = GamesFeedRepository(appContext, repository)

    private var activeFeedKey: Pair<String, String>? = null
    private var lastFetchedAtMillis: Long = 0L
    private var isActiveSnapshotComplete: Boolean = false
    private var loadJob: Job? = null
    private var heroTailJob: Job? = null
    private var prefetchCoordinatorJob: Job? = null

    private val queueLock = Any()
    private val pendingPriorityQueue = ArrayDeque<String>()
    private val claimedShelfIds = HashSet<String>()
    private val tailEnrichmentQueue = ArrayDeque<String>()
    private val claimedTailShelfIds = HashSet<String>()
    private val fastResolvedById = ConcurrentHashMap<String, List<AppInfo>>()
    private val hadTransientFailure = AtomicBoolean(false)

    private var rawShelvesById: Map<String, GamesRawShelf> = emptyMap()
    private var shelfOrderById: Map<String, Int> = emptyMap()
    private var priorResolvedById: Map<String, GamesShelfUiModel> = emptyMap()
    private var currentBypassNegativeCache: Boolean = false
    private var knownPlayPool: List<AppInfo> = emptyList()

    private val _uiState = MutableStateFlow(initInitialState())
    val uiState: StateFlow<GamesUiState> = _uiState.asStateFlow()

    init {
        observeInstallEvents()
        observeNetworkChanges()
        observeAccountChanges()
        observeRegionChanges()
        startLoading(forceRefresh = false)
    }

    fun refresh() {
        if (!NetworkMonitor.isOnline.value) {
            _uiState.update { it.copy(isRefreshing = false) }
            return
        }
        startLoading(forceRefresh = true)
    }

    fun retry() {
        startLoading(forceRefresh = true)
    }

    fun onShelfApproachingViewport(shelfId: String) {
        val currentShelves = _uiState.value.shelves
        val idx = currentShelves.indexOfFirst { it.id == shelfId }
        if (idx < 0) return

        val endIdx = (idx + LOOKAHEAD_SHELVES).coerceAtMost(currentShelves.lastIndex)
        val priorityIds = ArrayList<String>(LOOKAHEAD_SHELVES + 1)
        for (i in idx..endIdx) {
            val s = currentShelves[i]
            if (s.loadState == GamesShelfLoadState.PENDING && needsCrossMatch(s)) {
                priorityIds += s.id
            }
        }
        if (priorityIds.isEmpty()) return

        synchronized(queueLock) {
            for (i in priorityIds.lastIndex downTo 0) {
                val id = priorityIds[i]
                if (id !in claimedShelfIds) {
                    pendingPriorityQueue.remove(id)
                    pendingPriorityQueue.addFirst(id)
                }
            }
        }
        ensurePrefetchWorkersRunning()
    }

    private fun needsCrossMatch(shelf: GamesShelfUiModel): Boolean =
        shelf.kind == GamesShelfKind.LOCKUPS ||
            shelf.kind == GamesShelfKind.APP_EVENTS ||
            shelf.chartType == GamesChartType.TOP_PLAYED

    private fun initInitialState(): GamesUiState {
        val cached = (repository as? PlayAppRepository)
            ?.getCachedGamesState(GamesUiState::class.java)
        if (cached != null && cached.hasContent) {
            val installed = InstalledPackageMonitor.currentInstalledVersions()
            return if (installed != null) cached.withInstallSnapshot(installed) else cached
        }
        return GamesUiState()
    }

    private fun startLoading(forceRefresh: Boolean) {
        val storefront = AppleGamesTabSource.activeStorefront()
        val langCode = AppleGamesTabSource.activeLanguageCode()
        val newKey = storefront to langCode

        if (!forceRefresh && newKey == activeFeedKey) {
            if (loadJob?.isActive == true) return
            val isFreshInMemory = lastFetchedAtMillis > 0L &&
                (System.currentTimeMillis() - lastFetchedAtMillis) < GamesFeedRepository.STALE_REFRESH_INTERVAL_MS
            if (_uiState.value.hasContent && isActiveSnapshotComplete && isFreshInMemory) {
                return
            }
        }

        val localeChanged = activeFeedKey != null && activeFeedKey != newKey
        activeFeedKey = newKey

        loadJob?.cancel()
        heroTailJob?.cancel()
        prefetchCoordinatorJob?.cancel()
        synchronized(queueLock) {
            pendingPriorityQueue.clear()
            claimedShelfIds.clear()
            tailEnrichmentQueue.clear()
            claimedTailShelfIds.clear()
        }
        fastResolvedById.clear()
        hadTransientFailure.set(false)

        if (localeChanged) {
            rawShelvesById = emptyMap()
            shelfOrderById = emptyMap()
            priorResolvedById = emptyMap()
            lastFetchedAtMillis = 0L
            isActiveSnapshotComplete = false
            GamesResolvedShelfCache.clear()
            _uiState.value = GamesUiState(isLoading = true)
        } else if (forceRefresh) {
            _uiState.update { it.copy(isRefreshing = true, hasError = false) }
        }

        loadJob = viewModelScope.launch {
            try {
                var diskSnapshot: GamesTabDiskSnapshot? = null
                if (!forceRefresh && !_uiState.value.hasContent) {
                    diskSnapshot = withContext(Dispatchers.IO) {
                        gamesFeedRepository.loadDiskSnapshot(storefront, langCode)
                    }
                    if (diskSnapshot != null && (diskSnapshot.heroes.isNotEmpty() || diskSnapshot.shelves.isNotEmpty())) {
                        applyDiskSnapshot(diskSnapshot)
                        lastFetchedAtMillis = diskSnapshot.fetchedAtMillis
                        isActiveSnapshotComplete = diskSnapshot.isComplete
                    }
                }

                // ONLY stop early when disk snapshot is BOTH fresh (< 4h) AND complete (isComplete == true).
                if (!forceRefresh &&
                    diskSnapshot != null &&
                    _uiState.value.hasContent &&
                    gamesFeedRepository.isSnapshotFreshAndComplete(diskSnapshot)
                ) {
                    return@launch
                }

                // Stale complete disk cache already displayed (> 4h): freeze visible UI and resolve ALL shelves offscreen.
                val isSilentDiskOnlyRefresh = !forceRefresh &&
                    !localeChanged &&
                    _uiState.value.hasContent &&
                    (diskSnapshot?.isComplete != false)

                val bypassNeg = forceRefresh
                currentBypassNegativeCache = bypassNeg
                priorResolvedById = if (!localeChanged && (forceRefresh || diskSnapshot?.isComplete == false)) {
                    _uiState.value.shelves
                        .filter { it.loadState == GamesShelfLoadState.RESOLVED && hasShelfContent(it) }
                        .associateBy { it.id }
                } else {
                    emptyMap()
                }

                if (!NetworkMonitor.isOnline.value) {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isRefreshing = false,
                            hasError = !it.hasContent
                        )
                    }
                    return@launch
                }

                // Wave 0: Fetch live Apple Games page + Google Play Top Free & Top Paid charts IN PARALLEL
                val (applePage, topFreeGames, topPaidGames, updatesCount) = coroutineScope {
                    val appleD = async { gamesFeedRepository.fetchLiveApplePage(storefront, langCode) }
                    val freeD = async { gamesFeedRepository.fetchTopFreeGames(langCode) }
                    val paidD = async { gamesFeedRepository.fetchTopPaidGames(langCode) }
                    val updatesD = async { gamesFeedRepository.fetchAvailableUpdatesCount() }
                    Wave0Fetch(appleD.await(), freeD.await(), paidD.await(), updatesD.await())
                }

                val combinedPool = (topFreeGames + topPaidGames).distinctBy { it.packageName }
                knownPlayPool = combinedPool
                rawShelvesById = applePage.shelves.associateBy { it.id }
                shelfOrderById = applePage.shelves.withIndex().associate { (i, s) -> s.id to i }

                if (applePage.heroItems.isEmpty() && applePage.shelves.isEmpty() && combinedPool.isEmpty()) {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isRefreshing = false,
                            hasError = !it.hasContent,
                            updatesCount = updatesCount
                        )
                    }
                    return@launch
                }

                // Wave 0 Cross-Match: First 8 Hero items + First editorial lockup shelf
                val firstEditorialShelf = applePage.shelves.firstOrNull {
                    it.kind == GamesShelfKind.LOCKUPS && it.lockups.isNotEmpty()
                }
                val firstHeroBatchRaw = applePage.heroItems.take(WAVE0_HERO_COUNT)
                val remainingHeroesRaw = applePage.heroItems.drop(WAVE0_HERO_COUNT)

                val (firstHeroes, firstEditorialApps) = coroutineScope {
                    val heroD = async {
                        gamesFeedRepository.resolveHeroBatch(
                            firstHeroBatchRaw,
                            combinedPool,
                            langCode,
                            bypassNegativeCache = bypassNeg
                        )
                    }
                    val firstShelfD = async {
                        if (firstEditorialShelf != null) {
                            gamesFeedRepository.resolveLockupBatch(
                                lockups = firstEditorialShelf.lockups.take(12),
                                existingPool = combinedPool,
                                langCode = langCode,
                                maxItems = 12,
                                bypassNegativeCache = bypassNeg
                            )
                        } else {
                            emptyList()
                        }
                    }
                    heroD.await() to firstShelfD.await()
                }

                val ribbonUi = applePage.ribbonPills.map { it.toUiModel() }.toImmutableList()
                val heroUi = firstHeroes.map { it.toHeroUi() }.toImmutableList()

                // Build initial shelf list preserving Apple's exact vertical order.
                // Editorial Bricks, Hero Breakout, and Browse Categories render INSTANTLY (zero cross-match!).
                val initialShelves = ArrayList<GamesShelfUiModel>(applePage.shelves.size)
                val pendingToQueue = ArrayList<String>()

                for (raw in applePage.shelves) {
                    when {
                        raw.kind == GamesShelfKind.EDITORIAL_BRICKS && raw.bricks.isNotEmpty() -> {
                            initialShelves += GamesShelfUiModel(
                                id = raw.id,
                                title = raw.title,
                                subtitle = raw.subtitle,
                                contentType = raw.contentType,
                                kind = GamesShelfKind.EDITORIAL_BRICKS,
                                loadState = GamesShelfLoadState.RESOLVED,
                                bricks = raw.bricks.map { it.toUiModel() }.toImmutableList()
                            )
                        }
                        raw.kind == GamesShelfKind.HERO_BREAKOUT && raw.breakout != null -> {
                            initialShelves += GamesShelfUiModel(
                                id = raw.id,
                                title = raw.title,
                                subtitle = raw.subtitle,
                                contentType = raw.contentType,
                                kind = GamesShelfKind.HERO_BREAKOUT,
                                loadState = GamesShelfLoadState.RESOLVED,
                                breakout = raw.breakout.toUiModel()
                            )
                        }
                        raw.kind == GamesShelfKind.CATEGORY_BRICKS && raw.categoryTiles.isNotEmpty() -> {
                            initialShelves += GamesShelfUiModel(
                                id = raw.id,
                                title = raw.title,
                                subtitle = raw.subtitle,
                                contentType = raw.contentType,
                                kind = GamesShelfKind.CATEGORY_BRICKS,
                                loadState = GamesShelfLoadState.RESOLVED,
                                categoryTiles = raw.categoryTiles.map { it.toUiModel() }.toImmutableList()
                            )
                        }
                        raw.chartType == GamesChartType.TOP_FREE -> {
                            if (topFreeGames.isNotEmpty()) {
                                initialShelves += GamesShelfUiModel(
                                    id = raw.id,
                                    title = raw.title,
                                    subtitle = raw.subtitle,
                                    contentType = raw.contentType,
                                    kind = GamesShelfKind.CHART,
                                    chartType = GamesChartType.TOP_FREE,
                                    loadState = GamesShelfLoadState.RESOLVED,
                                    apps = topFreeGames.toImmutableList()
                                )
                            } else {
                                priorResolvedById[raw.id]?.let { initialShelves += it }
                            }
                        }
                        raw.chartType == GamesChartType.TOP_PAID -> {
                            if (topPaidGames.isNotEmpty()) {
                                initialShelves += GamesShelfUiModel(
                                    id = raw.id,
                                    title = raw.title,
                                    subtitle = raw.subtitle,
                                    contentType = raw.contentType,
                                    kind = GamesShelfKind.CHART,
                                    chartType = GamesChartType.TOP_PAID,
                                    loadState = GamesShelfLoadState.RESOLVED,
                                    apps = topPaidGames.toImmutableList()
                                )
                            } else {
                                priorResolvedById[raw.id]?.let { initialShelves += it }
                            }
                        }
                        firstEditorialShelf != null && raw.id == firstEditorialShelf.id -> {
                            if (firstEditorialApps.size >= MIN_SHELF_GAMES) {
                                GamesResolvedShelfCache.put(raw.id, raw.title, firstEditorialApps)
                                initialShelves += GamesShelfUiModel(
                                    id = raw.id,
                                    title = raw.title,
                                    subtitle = raw.subtitle,
                                    contentType = raw.contentType,
                                    kind = GamesShelfKind.LOCKUPS,
                                    loadState = GamesShelfLoadState.RESOLVED,
                                    apps = firstEditorialApps.toImmutableList()
                                )
                            } else {
                                priorResolvedById[raw.id]?.let { initialShelves += it }
                            }
                        }
                        else -> {
                            val prior = priorResolvedById[raw.id]
                            if (prior != null) {
                                // Keep already-resolved shelf visible while refreshing in-place (zero skeleton flash!)
                                initialShelves += prior
                            } else {
                                initialShelves += GamesShelfUiModel(
                                    id = raw.id,
                                    title = raw.title,
                                    subtitle = raw.subtitle,
                                    contentType = raw.contentType,
                                    kind = raw.kind,
                                    chartType = raw.chartType,
                                    loadState = GamesShelfLoadState.PENDING
                                )
                            }
                            pendingToQueue += raw.id
                        }
                    }
                }

                val finalPills = if (ribbonUi.isNotEmpty()) ribbonUi else _uiState.value.ribbonPills
                val finalHeroes = if (heroUi.isNotEmpty()) heroUi else _uiState.value.heroEditorialCards

                if (finalHeroes.isEmpty() && initialShelves.isEmpty() && pendingToQueue.isEmpty()) {
                    // Preserve existing cached content silently without overwriting or flashing error
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isRefreshing = false,
                            hasError = !it.hasContent,
                            updatesCount = updatesCount
                        )
                    }
                    return@launch
                }

                val nextState = GamesUiState(
                    ribbonPills = finalPills,
                    heroEditorialCards = finalHeroes,
                    shelves = initialShelves.toImmutableList(),
                    eventsYouMightLike = extractAllEvents(initialShelves),
                    updatesCount = updatesCount,
                    isLoading = false,
                    isRefreshing = false,
                    hasError = false,
                    allShelvesSettled = pendingToQueue.isEmpty()
                ).withCurrentInstallSnapshot()

                if (isSilentDiskOnlyRefresh) {
                    // Stale >4h complete cache already displayed: keep _uiState frozen and quietly
                    // resolve ALL remaining shelves + remaining heroes offscreen, then atomically save COMPLETE snapshot.
                    val offscreenGate = kotlinx.coroutines.sync.Semaphore(MAX_CONCURRENT_SHELVES)
                    val (resolvedOffscreen, tailHeroes) = coroutineScope {
                        val shelvesD = async {
                            pendingToQueue.map { shelfId ->
                                async {
                                    offscreenGate.acquire()
                                    try {
                                        if (activeFeedKey != newKey) null
                                        else resolveShelfOffscreen(shelfId, langCode, bypassNeg)
                                    } finally {
                                        offscreenGate.release()
                                    }
                                }
                            }.mapNotNull { it.await() }
                        }
                        val tailHeroesD = async {
                            if (remainingHeroesRaw.isNotEmpty()) {
                                runCatching {
                                    gamesFeedRepository.resolveHeroBatch(
                                        remainingHeroesRaw,
                                        knownPlayPool,
                                        langCode,
                                        bypassNegativeCache = bypassNeg
                                    )
                                }.getOrDefault(emptyList())
                            } else {
                                emptyList()
                            }
                        }
                        shelvesD.await() to tailHeroesD.await()
                    }
                    if (activeFeedKey != newKey) return@launch
                    val mergedById = LinkedHashMap<String, GamesShelfUiModel>()
                    initialShelves.filter { it.loadState == GamesShelfLoadState.RESOLVED }
                        .forEach { mergedById[it.id] = it }
                    resolvedOffscreen.forEach { mergedById[it.id] = it }
                    val orderedComplete = mergedById.values.sortedBy { shelfOrderById[it.id] ?: Int.MAX_VALUE }
                    val mergedHeroes = (finalHeroes + tailHeroes.map { it.toHeroUi() })
                        .distinctBy { it.app.packageName }
                        .toImmutableList()
                    val completeState = nextState.copy(
                        heroEditorialCards = mergedHeroes,
                        shelves = orderedComplete.toImmutableList(),
                        eventsYouMightLike = extractAllEvents(orderedComplete),
                        allShelvesSettled = true
                    )
                    lastFetchedAtMillis = System.currentTimeMillis()
                    isActiveSnapshotComplete = true
                    persistCurrentState(storefront, langCode, completeState, isComplete = true)
                    return@launch
                }

                _uiState.value = nextState
                cacheInPlayRepo(nextState)
                val allDoneAlready = pendingToQueue.isEmpty() && remainingHeroesRaw.isEmpty()
                if (allDoneAlready) {
                    lastFetchedAtMillis = System.currentTimeMillis()
                    isActiveSnapshotComplete = true
                }
                persistCurrentState(storefront, langCode, nextState, isComplete = allDoneAlready)

                if (pendingToQueue.isNotEmpty()) {
                    synchronized(queueLock) {
                        pendingPriorityQueue.clear()
                        claimedShelfIds.clear()
                        tailEnrichmentQueue.clear()
                        claimedTailShelfIds.clear()
                        pendingToQueue.forEach { pendingPriorityQueue.addLast(it) }
                    }
                    fastResolvedById.clear()
                    hadTransientFailure.set(false)
                    ensurePrefetchWorkersRunning()
                }

                if (remainingHeroesRaw.isNotEmpty()) {
                    heroTailJob = viewModelScope.launch {
                        try {
                            val tailMatched = gamesFeedRepository.resolveHeroBatch(
                                remainingHeroesRaw,
                                knownPlayPool,
                                langCode,
                                bypassNegativeCache = bypassNeg
                            )
                            if (tailMatched.isNotEmpty() && activeFeedKey == newKey) {
                                val mergedHeroes = (_uiState.value.heroEditorialCards + tailMatched.map { it.toHeroUi() })
                                    .distinctBy { it.app.packageName }
                                    .toImmutableList()
                                _uiState.update { cur ->
                                    cur.copy(heroEditorialCards = mergedHeroes).withCurrentInstallSnapshot()
                                }
                                cacheInPlayRepo(_uiState.value)
                                if (prefetchCoordinatorJob?.isActive != true && isActiveSnapshotComplete) {
                                    persistCurrentState(storefront, langCode, _uiState.value, isComplete = true)
                                }
                            }
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (t: Throwable) {
                            Log.w(TAG, "Hero tail match error: ${t.message}")
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.w(TAG, "Games load failed: ${t.message}")
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        hasError = !it.hasContent
                    )
                }
            }
        }
    }

    private fun ensurePrefetchWorkersRunning() {
        if (prefetchCoordinatorJob?.isActive == true) return
        val keySnapshot = activeFeedKey ?: return

        prefetchCoordinatorJob = viewModelScope.launch {
            val workers = List(MAX_CONCURRENT_SHELVES) {
                launch {
                    while (true) {
                        var pass1Id: String? = null
                        var pass2Id: String? = null
                        synchronized(queueLock) {
                            while (pendingPriorityQueue.isNotEmpty()) {
                                val candidate = pendingPriorityQueue.removeFirst()
                                if (claimedShelfIds.add(candidate)) {
                                    pass1Id = candidate
                                    break
                                }
                            }
                            if (pass1Id == null) {
                                while (tailEnrichmentQueue.isNotEmpty()) {
                                    val candidate = tailEnrichmentQueue.removeFirst()
                                    if (claimedTailShelfIds.add(candidate)) {
                                        pass2Id = candidate
                                        break
                                    }
                                }
                            }
                        }

                        if (activeFeedKey != keySnapshot) break
                        val p1 = pass1Id
                        val p2 = pass2Id
                        when {
                            p1 != null -> resolveShelfPass1(p1, keySnapshot)
                            p2 != null -> resolveShelfPass2(p2, keySnapshot)
                            else -> break
                        }
                    }
                }
            }
            workers.joinAll()

            if (activeFeedKey == keySnapshot) {
                val complete = !hadTransientFailure.get()
                lastFetchedAtMillis = System.currentTimeMillis()
                isActiveSnapshotComplete = complete
                _uiState.update { cur ->
                    cur.copy(
                        allShelvesSettled = cur.shelves.none { it.loadState != GamesShelfLoadState.RESOLVED }
                    )
                }
                persistCurrentState(keySnapshot.first, keySnapshot.second, _uiState.value, isComplete = complete)
            }
        }
    }

    private suspend fun resolveShelfOffscreen(
        shelfId: String,
        langCode: String,
        bypassNegativeCache: Boolean
    ): GamesShelfUiModel? {
        val rawShelf = rawShelvesById[shelfId] ?: return null
        return try {
            if (rawShelf.kind == GamesShelfKind.APP_EVENTS) {
                val events = gamesFeedRepository.resolveEventShelf(
                    rawShelf.events,
                    knownPlayPool,
                    langCode,
                    bypassNegativeCache = bypassNegativeCache
                )
                if (events.isEmpty()) return null
                return GamesShelfUiModel(
                    id = rawShelf.id,
                    title = rawShelf.title,
                    subtitle = rawShelf.subtitle,
                    contentType = rawShelf.contentType,
                    kind = rawShelf.kind,
                    chartType = rawShelf.chartType,
                    loadState = GamesShelfLoadState.RESOLVED,
                    events = events.map { it.toEventUi() }.toImmutableList()
                )
            }
            val apps = gamesFeedRepository.resolveLockupBatch(
                lockups = rawShelf.lockups,
                existingPool = knownPlayPool,
                langCode = langCode,
                maxItems = MAX_SHELF_GAMES,
                bypassNegativeCache = bypassNegativeCache
            )
            if (apps.size < MIN_SHELF_GAMES) return null
            GamesShelfUiModel(
                id = rawShelf.id,
                title = rawShelf.title,
                subtitle = rawShelf.subtitle,
                contentType = rawShelf.contentType,
                kind = rawShelf.kind,
                chartType = rawShelf.chartType,
                loadState = GamesShelfLoadState.RESOLVED,
                apps = apps.toImmutableList()
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    private fun hasShelfContent(s: GamesShelfUiModel): Boolean =
        s.apps.isNotEmpty() || s.events.isNotEmpty() ||
            s.bricks.isNotEmpty() || s.breakout != null || s.categoryTiles.isNotEmpty()

    private suspend fun resolveShelfPass1(
        shelfId: String,
        keySnapshot: Pair<String, String>
    ) {
        val rawShelf = rawShelvesById[shelfId] ?: return
        val langCode = keySnapshot.second
        val bypassNeg = currentBypassNegativeCache
        val hasPrior = priorResolvedById[shelfId] != null
        try {
            if (!hasPrior) {
                _uiState.update { cur ->
                    val updated = cur.shelves.map { s ->
                        if (s.id == shelfId && s.loadState == GamesShelfLoadState.PENDING) {
                            s.copy(loadState = GamesShelfLoadState.LOADING)
                        } else {
                            s
                        }
                    }
                    cur.copy(shelves = updated.toImmutableList())
                }
            }

            if (rawShelf.kind == GamesShelfKind.APP_EVENTS) {
                val events = gamesFeedRepository.resolveEventShelf(
                    rawShelf.events,
                    knownPlayPool,
                    langCode,
                    bypassNegativeCache = bypassNeg
                )
                if (activeFeedKey != keySnapshot) return
                applyResolvedEventShelf(shelfId, events)
                cacheInPlayRepo(_uiState.value)
                return
            }

            val firstBatch = rawShelf.lockups.take(FAST_BATCH_SIZE)
            val firstResolved = gamesFeedRepository.resolveLockupBatch(
                lockups = firstBatch,
                existingPool = knownPlayPool,
                langCode = langCode,
                maxItems = FAST_BATCH_SIZE,
                bypassNegativeCache = bypassNeg
            )
            if (activeFeedKey != keySnapshot) return

            val needsTail = rawShelf.lockups.size > FAST_BATCH_SIZE || firstResolved.size in 1 until 9
            if (firstResolved.size >= MIN_SHELF_GAMES) {
                applyResolvedLockupShelf(
                    shelfId = shelfId,
                    title = rawShelf.title,
                    apps = firstResolved,
                    finalStage = !needsTail,
                    seeAllUrl = rawShelf.seeAllUrl,
                    remainingLockups = if (!needsTail) rawShelf.lockups.drop(MAX_SHELF_GAMES) else emptyList(),
                    langCode = langCode
                )
                cacheInPlayRepo(_uiState.value)
            } else if (!needsTail) {
                applyResolvedLockupShelf(
                    shelfId = shelfId,
                    title = rawShelf.title,
                    apps = firstResolved,
                    finalStage = true,
                    seeAllUrl = rawShelf.seeAllUrl,
                    langCode = langCode
                )
                cacheInPlayRepo(_uiState.value)
            }

            if (needsTail) {
                fastResolvedById[shelfId] = firstResolved
                synchronized(queueLock) {
                    if (shelfId !in claimedTailShelfIds) {
                        tailEnrichmentQueue.addLast(shelfId)
                    }
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            hadTransientFailure.set(true)
            Log.w(TAG, "Pass-1 resolve failed for shelf=$shelfId: ${t.message}")
            if (priorResolvedById[shelfId] == null) {
                _uiState.update { cur ->
                    val filtered = cur.shelves.filterNot { it.id == shelfId }
                    cur.copy(
                        shelves = filtered.toImmutableList(),
                        allShelvesSettled = filtered.none { it.loadState != GamesShelfLoadState.RESOLVED }
                    )
                }
            }
        }
    }

    private suspend fun resolveShelfPass2(
        shelfId: String,
        keySnapshot: Pair<String, String>
    ) {
        val rawShelf = rawShelvesById[shelfId] ?: return
        val langCode = keySnapshot.second
        val bypassNeg = currentBypassNegativeCache
        val firstResolved = fastResolvedById.remove(shelfId).orEmpty()
        try {
            val tailBatch = rawShelf.lockups.drop(FAST_BATCH_SIZE)
            val resolvedCombined = if (tailBatch.isNotEmpty() && firstResolved.size < MAX_SHELF_GAMES) {
                val tailResolved = gamesFeedRepository.resolveLockupBatch(
                    lockups = tailBatch,
                    existingPool = knownPlayPool,
                    langCode = langCode,
                    maxItems = MAX_SHELF_GAMES,
                    bypassNegativeCache = bypassNeg
                )
                if (activeFeedKey != keySnapshot) return
                (firstResolved + tailResolved)
                    .distinctBy { it.packageName }
                    .take(MAX_SHELF_GAMES)
            } else {
                firstResolved
            }

            val expanded = if (resolvedCombined.size in 1 until 9) {
                gamesFeedRepository.expandSparseShelfIfNeeded(
                    shelfId = shelfId,
                    title = rawShelf.title,
                    currentApps = resolvedCombined,
                    seeAllUrl = rawShelf.seeAllUrl,
                    existingPool = knownPlayPool,
                    langCode = langCode,
                    targetCount = 12
                )
            } else {
                resolvedCombined
            }
            if (activeFeedKey != keySnapshot) return

            applyResolvedLockupShelf(
                shelfId = shelfId,
                title = rawShelf.title,
                apps = expanded,
                finalStage = true,
                seeAllUrl = rawShelf.seeAllUrl,
                remainingLockups = rawShelf.lockups.drop(MAX_SHELF_GAMES),
                langCode = langCode
            )
            cacheInPlayRepo(_uiState.value)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            hadTransientFailure.set(true)
            Log.w(TAG, "Pass-2 tail resolve failed for shelf=$shelfId: ${t.message}")
            if (firstResolved.size < MIN_SHELF_GAMES && priorResolvedById[shelfId] == null) {
                _uiState.update { cur ->
                    val filtered = cur.shelves.filterNot { it.id == shelfId }
                    cur.copy(
                        shelves = filtered.toImmutableList(),
                        allShelvesSettled = filtered.none { it.loadState != GamesShelfLoadState.RESOLVED }
                    )
                }
            }
        }
    }

    private fun applyResolvedLockupShelf(
        shelfId: String,
        title: String,
        apps: List<AppInfo>,
        finalStage: Boolean,
        seeAllUrl: String? = null,
        remainingLockups: List<com.ios27.appstore.data.remote.apple.GamesAppleLockup> = emptyList(),
        langCode: String = "en"
    ) {
        val installedVersions = InstalledPackageMonitor.currentInstalledVersions()
        val prior = priorResolvedById[shelfId]
        _uiState.update { cur ->
            val updated = ArrayList<GamesShelfUiModel>(cur.shelves.size)
            for (s in cur.shelves) {
                if (s.id != shelfId) {
                    updated += s
                    continue
                }
                if (apps.size >= MIN_SHELF_GAMES) {
                    GamesResolvedShelfCache.put(
                        shelfId = s.id,
                        title = title.ifBlank { s.title },
                        apps = apps,
                        seeAllUrl = seeAllUrl,
                        remainingLockups = remainingLockups,
                        langCode = langCode
                    )
                    updated += s.copy(
                        loadState = GamesShelfLoadState.RESOLVED,
                        apps = apps.toImmutableList()
                    )
                } else if (!finalStage) {
                    updated += s
                } else if (prior != null) {
                    updated += prior
                }
            }
            val next = cur.copy(
                shelves = updated.toImmutableList(),
                allShelvesSettled = updated.none { it.loadState != GamesShelfLoadState.RESOLVED }
            )
            if (installedVersions != null) next.withInstallSnapshot(installedVersions) else next
        }
    }

    private fun applyResolvedEventShelf(
        shelfId: String,
        events: List<GamesMatchedEventRecord>
    ) {
        val installedVersions = InstalledPackageMonitor.currentInstalledVersions()
        val prior = priorResolvedById[shelfId]
        _uiState.update { cur ->
            val updated = ArrayList<GamesShelfUiModel>(cur.shelves.size)
            for (s in cur.shelves) {
                if (s.id != shelfId) {
                    updated += s
                    continue
                }
                if (events.isNotEmpty()) {
                    updated += s.copy(
                        loadState = GamesShelfLoadState.RESOLVED,
                        events = events.map { it.toEventUi() }.toImmutableList()
                    )
                } else if (prior != null) {
                    updated += prior
                }
            }
            val next = cur.copy(
                shelves = updated.toImmutableList(),
                eventsYouMightLike = extractAllEvents(updated),
                allShelvesSettled = updated.none { it.loadState != GamesShelfLoadState.RESOLVED }
            )
            if (installedVersions != null) next.withInstallSnapshot(installedVersions) else next
        }
    }

    private fun applyDiskSnapshot(snapshot: GamesTabDiskSnapshot) {
        val shelvesUi = snapshot.shelves.map { s ->
            if (s.chartType != GamesChartType.TOP_FREE && s.chartType != GamesChartType.TOP_PAID && s.apps.isNotEmpty()) {
                GamesResolvedShelfCache.put(s.id, s.title, s.apps)
            }
            GamesShelfUiModel(
                id = s.id,
                title = s.title,
                subtitle = s.subtitle,
                contentType = s.contentType,
                kind = s.kind,
                chartType = s.chartType,
                loadState = GamesShelfLoadState.RESOLVED,
                apps = s.apps.toImmutableList(),
                events = s.events.map { it.toEventUi() }.toImmutableList(),
                bricks = s.bricks.map { it.toUiModel() }.toImmutableList(),
                breakout = s.breakout?.toUiModel(),
                categoryTiles = s.categoryTiles.map { it.toUiModel() }.toImmutableList()
            )
        }
        val state = GamesUiState(
            ribbonPills = snapshot.ribbonPills.map { it.toUiModel() }.toImmutableList(),
            heroEditorialCards = snapshot.heroes.map { it.toHeroUi() }.toImmutableList(),
            shelves = shelvesUi.toImmutableList(),
            eventsYouMightLike = extractAllEvents(shelvesUi),
            isLoading = false,
            isRefreshing = false,
            hasError = false,
            allShelvesSettled = false
        ).withCurrentInstallSnapshot()
        _uiState.value = state
        cacheInPlayRepo(state)
    }

    private fun persistCurrentState(
        storefront: String,
        langCode: String,
        state: GamesUiState,
        isComplete: Boolean
    ) {
        if (!state.hasContent) return
        val snapshot = GamesTabDiskSnapshot(
            storefront = storefront,
            langCode = langCode,
            ribbonPills = state.ribbonPills.map {
                GamesRibbonPillItem(
                    id = it.id,
                    title = it.title,
                    iconUrl = it.iconUrl,
                    pageUrl = it.pageUrl,
                    categoryId = it.id
                )
            },
            heroes = state.heroEditorialCards.map {
                GamesMatchedHeroRecord(
                    id = it.id,
                    caption = it.eyebrow,
                    title = it.headline,
                    subtitle = it.subtitle,
                    artworkUrl = it.artworkUrl,
                    bgColorArgb = it.artworkBgColorArgb,
                    textColorArgb = it.artworkTextColorArgb,
                    badgeText = it.badgeText,
                    pageUrl = it.pageUrl,
                    app = it.app
                )
            },
            shelves = state.shelves
                .filter { it.loadState == GamesShelfLoadState.RESOLVED }
                .map { s ->
                    GamesResolvedShelfRecord(
                        id = s.id,
                        title = s.title,
                        subtitle = s.subtitle,
                        contentType = s.contentType,
                        kind = s.kind,
                        chartType = s.chartType,
                        state = s.loadState,
                        apps = s.apps,
                        events = s.events.map { ev ->
                            GamesMatchedEventRecord(
                                id = ev.id,
                                badge = ev.badge,
                                formattedDate = ev.formattedDate,
                                title = ev.title,
                                subtitle = ev.subtitle,
                                artworkUrl = ev.artworkUrl,
                                bgColorArgb = ev.artworkBgColorArgb,
                                pageUrl = ev.pageUrl,
                                app = ev.app
                            )
                        },
                        bricks = s.bricks.map { b ->
                            GamesEditorialBrickItem(
                                id = b.id,
                                title = b.title,
                                subtitle = b.subtitle,
                                artworkUrl = b.artworkUrl,
                                bgColorArgb = b.bgColorArgb,
                                pageUrl = b.pageUrl
                            )
                        },
                        breakout = s.breakout?.let { br ->
                            GamesBreakoutItem(
                                id = br.id,
                                eyebrow = br.eyebrow,
                                title = br.title,
                                subtitle = br.subtitle,
                                artworkUrl = br.artworkUrl,
                                videoUrl = br.videoUrl,
                                bgColorArgb = br.bgColorArgb,
                                pageUrl = br.pageUrl
                            )
                        },
                        categoryTiles = s.categoryTiles.map { t ->
                            GamesCategoryTileItem(
                                id = t.id,
                                title = t.title,
                                artworkUrl = t.artworkUrl,
                                bgColorArgb = t.bgColorArgb,
                                pageUrl = t.pageUrl,
                                categoryId = t.id
                            )
                        }
                    )
                },
            savedAtMs = System.currentTimeMillis(),
            fetchedAtMillis = lastFetchedAtMillis.takeIf { it > 0L } ?: System.currentTimeMillis(),
            isComplete = isComplete
        )
        viewModelScope.launch(Dispatchers.IO) {
            gamesFeedRepository.saveDiskSnapshot(snapshot)
        }
    }

    private fun cacheInPlayRepo(state: GamesUiState) {
        (repository as? PlayAppRepository)?.cacheGamesState(state)
    }

    private fun observeInstallEvents() {
        viewModelScope.launch {
            InstalledPackageMonitor.installedVersions
                .drop(1)
                .collect { versions ->
                    if (versions != null) {
                        _uiState.update { it.withInstallSnapshot(versions) }
                    }
                }
        }
    }

    private fun observeNetworkChanges() {
        viewModelScope.launch {
            NetworkMonitor.isOnline
                .drop(1)
                .distinctUntilChanged()
                .collect { online ->
                    if (online && !_uiState.value.hasContent) {
                        startLoading(forceRefresh = false)
                    } else if (!online) {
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
                    (repository as? PlayAppRepository)?.invalidateLiveCache(clearArcadeSnapshot = false)
                    gamesFeedRepository.invalidateSnapshotsKeepPackageMappings()
                    activeFeedKey = null
                    lastFetchedAtMillis = 0L
                    isActiveSnapshotComplete = false
                    startLoading(forceRefresh = true)
                }
        }
    }

    private fun observeRegionChanges() {
        viewModelScope.launch {
            SettingsRepository.regionChangeCounter
                .drop(1)
                .collect {
                    val newKey = AppleGamesTabSource.activeStorefront() to AppleGamesTabSource.activeLanguageCode()
                    if (newKey != activeFeedKey) {
                        startLoading(forceRefresh = false)
                    }
                }
        }
    }

    private fun GamesUiState.withCurrentInstallSnapshot(): GamesUiState {
        val versions = InstalledPackageMonitor.currentInstalledVersions()
        return if (versions != null) withInstallSnapshot(versions) else this
    }

    private fun GamesUiState.withInstallSnapshot(versions: Map<String, Long>): GamesUiState {
        fun AppInfo.applyInstalled(): AppInfo {
            val nowInstalled = versions.containsKey(packageName)
            return if (isInstalled == nowInstalled) this else copy(isInstalled = nowInstalled)
        }
        return copy(
            heroEditorialCards = heroEditorialCards.map { it.copy(app = it.app.applyInstalled()) }.toImmutableList(),
            shelves = shelves.map { s ->
                s.copy(
                    apps = s.apps.map { it.applyInstalled() }.toImmutableList(),
                    events = s.events.map { it.copy(app = it.app.applyInstalled()) }.toImmutableList()
                )
            }.toImmutableList(),
            eventsYouMightLike = eventsYouMightLike.map { it.copy(app = it.app.applyInstalled()) }.toImmutableList()
        )
    }

    private fun extractAllEvents(shelves: List<GamesShelfUiModel>): ImmutableList<GamesEventCard> =
        shelves.flatMap { it.events }.distinctBy { it.app.packageName }.toImmutableList()

    private fun GamesRibbonPillItem.toUiModel(): GamesRibbonPillUiModel = GamesRibbonPillUiModel(
        id = id,
        title = title,
        iconUrl = iconUrl,
        pageUrl = pageUrl,
        feedKey = mapCategoryToPlayFeedKey(categoryId = categoryId, pageUrl = pageUrl, rawTitle = title)
    )

    private fun GamesEditorialBrickItem.toUiModel(): GamesEditorialBrickUiModel = GamesEditorialBrickUiModel(
        id = id,
        title = title,
        subtitle = subtitle,
        artworkUrl = artworkUrl,
        bgColorArgb = bgColorArgb,
        pageUrl = pageUrl
    )

    private fun GamesBreakoutItem.toUiModel(): GamesBreakoutUiModel = GamesBreakoutUiModel(
        id = id,
        eyebrow = eyebrow,
        title = title,
        subtitle = subtitle,
        artworkUrl = artworkUrl,
        videoUrl = videoUrl,
        bgColorArgb = bgColorArgb,
        pageUrl = pageUrl
    )

    private fun GamesCategoryTileItem.toUiModel(): GamesCategoryTileUiModel = GamesCategoryTileUiModel(
        id = id,
        title = title,
        artworkUrl = artworkUrl,
        bgColorArgb = bgColorArgb,
        pageUrl = pageUrl,
        feedKey = mapCategoryToPlayFeedKey(categoryId = categoryId, pageUrl = pageUrl, rawTitle = title)
    )

    private fun GamesMatchedHeroRecord.toHeroUi(): GamesEditorialHero = GamesEditorialHero(
        id = id,
        app = app,
        eyebrow = caption,
        headline = title,
        subtitle = subtitle,
        artworkUrl = artworkUrl,
        artworkBgColorArgb = bgColorArgb,
        artworkTextColorArgb = textColorArgb,
        badgeText = badgeText,
        pageUrl = pageUrl
    )

    private fun GamesMatchedEventRecord.toEventUi(): GamesEventCard = GamesEventCard(
        id = id,
        app = app,
        badge = badge,
        formattedDate = formattedDate,
        title = title,
        subtitle = subtitle,
        artworkUrl = artworkUrl,
        artworkBgColorArgb = bgColorArgb,
        pageUrl = pageUrl
    )

    private data class Wave0Fetch(
        val applePage: com.ios27.appstore.data.remote.apple.GamesApplePageData,
        val topFree: List<AppInfo>,
        val topPaid: List<AppInfo>,
        val updatesCount: Int
    )

    companion object {
        private const val TAG = "GamesViewModel"
        private const val WAVE0_HERO_COUNT = 8
        private const val FAST_BATCH_SIZE = 6
        private const val MIN_SHELF_GAMES = 2
        private const val MAX_SHELF_GAMES = 15
        private const val MAX_CONCURRENT_SHELVES = 3
        private const val LOOKAHEAD_SHELVES = 4

        // Stable Apple genre / grouping IDs mapped directly to Google Play game categories
        private val APPLE_CATEGORY_ID_TO_PLAY: Map<String, String> = mapOf(
            "7001" to "GAME_ACTION",
            "7002" to "GAME_ADVENTURE",
            "7003" to "GAME_ARCADE",
            "7004" to "GAME_BOARD",
            "7005" to "GAME_CARD",
            "7006" to "GAME_CASINO",
            "7009" to "FAMILY",
            "7011" to "GAME_MUSIC",
            "7012" to "GAME_PUZZLE",
            "7013" to "GAME_RACING",
            "7014" to "GAME_ROLE_PLAYING",
            "7015" to "GAME_SIMULATION",
            "7016" to "GAME_SPORTS",
            "7017" to "GAME_STRATEGY",
            "7018" to "GAME_TRIVIA",
            "7019" to "GAME_WORD"
        )

        private val PAGE_URL_GENRE_ID_REGEX = Regex("""(?:genre|grouping|id)/?(\d{4,6})""")

        private fun normalizeArabicForCategory(raw: String): String =
            GamesCopySanitizer.stripArabicDiacritics(raw)
                .lowercase()
                .replace('إ', 'ا')
                .replace('أ', 'ا')
                .replace('آ', 'ا')
                .replace('ى', 'ي')
                .replace('ة', 'ه')
                .trim()

        private fun mapCategoryToPlayFeedKey(
            categoryId: String,
            pageUrl: String,
            rawTitle: String
        ): String {
            // 1. Check Apple's stable numeric genre/category ID first (locale-independent)
            val cleanId = categoryId.trim()
            APPLE_CATEGORY_ID_TO_PLAY[cleanId]?.let { return "category:GAME:$it" }
            PAGE_URL_GENRE_ID_REGEX.find(pageUrl)?.groupValues?.getOrNull(1)?.let { urlId ->
                APPLE_CATEGORY_ID_TO_PLAY[urlId]?.let { return "category:GAME:$it" }
            }

            // 2. Normalized multi-language text fallback (handles Arabic hamza/diacritics & all locales)
            val lower = normalizeArabicForCategory(rawTitle)
            val mapped = when {
                lower.contains("role") || lower.contains("rpg") || lower.contains("ادوار") -> "GAME_ROLE_PLAYING"
                lower.contains("strategy") || lower.contains("استراتيج") || lower.contains("ستراتيج") -> "GAME_STRATEGY"
                lower.contains("card") || lower.contains("بطاق") || lower.contains("ورق") || lower.contains("كروت") -> "GAME_CARD"
                lower.contains("action") || lower.contains("اكشن") || lower.contains("حركه") -> "GAME_ACTION"
                lower.contains("adventure") || lower.contains("مغامر") -> "GAME_ADVENTURE"
                lower.contains("arcade") || lower.contains("اركيد") -> "GAME_ARCADE"
                lower.contains("board") || lower.contains("لوح") || lower.contains("طاوله") -> "GAME_BOARD"
                lower.contains("casino") || lower.contains("كازينو") -> "GAME_CASINO"
                lower.contains("casual") || lower.contains("خفيف") || lower.contains("تسال") -> "GAME_CASUAL"
                lower.contains("educat") || lower.contains("تعليم") -> "GAME_EDUCATIONAL"
                lower.contains("family") || lower.contains("عائل") -> "FAMILY"
                lower.contains("music") || lower.contains("موسيق") -> "GAME_MUSIC"
                lower.contains("puzzle") || lower.contains("الغاز") -> "GAME_PUZZLE"
                lower.contains("racing") || lower.contains("سباق") -> "GAME_RACING"
                lower.contains("simulation") || lower.contains("محاك") -> "GAME_SIMULATION"
                lower.contains("sport") || lower.contains("رياض") -> "GAME_SPORTS"
                lower.contains("trivia") || lower.contains("معلومات") || lower.contains("تريفيا") -> "GAME_TRIVIA"
                lower.contains("word") || lower.contains("كلمات") -> "GAME_WORD"
                else -> "GAME_ACTION"
            }
            return "category:GAME:$mapped"
        }

        fun factory(application: Application, repository: AppRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return GamesViewModel(application, repository) as T
                }
            }
    }
}
