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
import com.ios27.appstore.data.remote.apple.AppleArcadeTabSource
import com.ios27.appstore.data.remote.apple.ArcadeApplePageData
import com.ios27.appstore.data.remote.apple.ArcadeCategoryTileItem
import com.ios27.appstore.data.remote.apple.ArcadeCopySanitizer
import com.ios27.appstore.data.remote.apple.ArcadeFooterData
import com.ios27.appstore.data.remote.apple.ArcadePerkCardItem
import com.ios27.appstore.data.remote.apple.ArcadeRawShelf
import com.ios27.appstore.data.remote.apple.ArcadeRibbonPillItem
import com.ios27.appstore.data.remote.apple.ArcadeShelfKind
import com.ios27.appstore.data.remote.play.GooglePlayAuthManager
import com.ios27.appstore.data.repository.AppRepository
import com.ios27.appstore.data.repository.ArcadeFeedRepository
import com.ios27.appstore.data.repository.ArcadeMatchedEventRecord
import com.ios27.appstore.data.repository.ArcadeMatchedHeroRecord
import com.ios27.appstore.data.repository.ArcadeMatchedShowcaseRecord
import com.ios27.appstore.data.repository.ArcadeMatchedTrailerRecord
import com.ios27.appstore.data.repository.ArcadeResolvedShelfCache
import com.ios27.appstore.data.repository.ArcadeResolvedShelfRecord
import com.ios27.appstore.data.repository.ArcadeShelfLoadState
import com.ios27.appstore.data.repository.ArcadeTabDiskSnapshot
import com.ios27.appstore.data.repository.PlayAppRepository
import com.ios27.appstore.installer.root.InstalledPackageMonitor
import com.ios27.appstore.data.settings.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

@Immutable
data class ArcadeRibbonPillUiModel(
    val id: String,
    val title: String,
    val iconUrl: String,
    val pageUrl: String,
    val feedKey: String
)

@Immutable
data class ArcadeHeroUiModel(
    val id: String,
    val badgeText: String,
    val title: String,
    val subtitle: String,
    val videoUrl: String,
    val previewArtworkUrl: String,
    val bgColorArgb: Long?,
    val pageUrl: String,
    val app: AppInfo
)

@Immutable
data class ArcadeShowcaseUiModel(
    val id: String,
    val badge: String,
    val title: String,
    val subtitle: String,
    val ctaLabel: String,
    val videoUrl: String,
    val previewArtworkUrl: String,
    val bgColorArgb: Long?,
    val pageUrl: String,
    val app: AppInfo
)

@Immutable
data class ArcadeEventUiModel(
    val id: String,
    val badge: String,
    val formattedDate: String,
    val title: String,
    val subtitle: String,
    val artworkUrl: String,
    val bgColorArgb: Long?,
    val pageUrl: String,
    val app: AppInfo
)

@Immutable
data class ArcadeTrailerUiModel(
    val id: String,
    val videoUrl: String,
    val previewArtworkUrl: String,
    val bgColorArgb: Long?,
    val releaseLabel: String,
    val app: AppInfo
)

@Immutable
data class ArcadeCategoryTileUiModel(
    val id: String,
    val title: String,
    val artworkUrl: String,
    val bgColorArgb: Long?,
    val pageUrl: String,
    val feedKey: String
)

@Immutable
data class ArcadePerkCardUiModel(
    val id: String,
    val title: String,
    val artworkUrl: String,
    val bgColorArgb: Long?,
    val pageUrl: String
)

@Immutable
data class ArcadeFooterUiModel(
    val buttonTitle: String,
    val seeAllUrl: String,
    val iconUrls: ImmutableList<String>
)

@Immutable
data class ArcadeShelfUiModel(
    val id: String,
    val title: String,
    val subtitle: String,
    val contentType: String,
    val kind: ArcadeShelfKind,
    val loadState: ArcadeShelfLoadState = ArcadeShelfLoadState.PENDING,
    val apps: ImmutableList<AppInfo> = emptyImmutableList(),
    val events: ImmutableList<ArcadeEventUiModel> = emptyImmutableList(),
    val trailers: ImmutableList<ArcadeTrailerUiModel> = emptyImmutableList(),
    val showcase: ArcadeShowcaseUiModel? = null,
    val categoryTiles: ImmutableList<ArcadeCategoryTileUiModel> = emptyImmutableList(),
    val perkCards: ImmutableList<ArcadePerkCardUiModel> = emptyImmutableList()
)

@Immutable
data class ArcadeUiState(
    val ribbonPills: ImmutableList<ArcadeRibbonPillUiModel> = emptyImmutableList(),
    val heroItems: ImmutableList<ArcadeHeroUiModel> = emptyImmutableList(),
    val shelves: ImmutableList<ArcadeShelfUiModel> = emptyImmutableList(),
    val footer: ArcadeFooterUiModel? = null,
    val updatesCount: Int = 0,
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val hasError: Boolean = false
) {
    val hasContent: Boolean
        get() = heroItems.isNotEmpty() || shelves.any { s ->
            s.loadState == ArcadeShelfLoadState.RESOLVED && (
                s.apps.isNotEmpty() ||
                    s.events.isNotEmpty() ||
                    s.trailers.isNotEmpty() ||
                    s.showcase != null ||
                    s.categoryTiles.isNotEmpty() ||
                    s.perkCards.isNotEmpty()
                )
        }
}

class ArcadeViewModel(
    application: Application,
    private val repository: AppRepository
) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val arcadeFeedRepository = ArcadeFeedRepository(appContext, repository)

    private var activeFeedKey: Pair<String, String>? = null
    private var lastFetchedAtMillis: Long = 0L
    private var isActiveSnapshotComplete: Boolean = false
    private var loadJob: Job? = null
    private var prefetchCoordinatorJob: Job? = null

    private val queueLock = Any()
    private val pendingPriorityQueue = ArrayDeque<String>()
    private val claimedShelfIds = HashSet<String>()
    private val tailEnrichmentQueue = ArrayDeque<String>()
    private val claimedTailShelfIds = HashSet<String>()
    private val fastResolvedById = ConcurrentHashMap<String, List<AppInfo>>()
    private val hadTransientFailure = AtomicBoolean(false)

    private var rawShelvesById: Map<String, ArcadeRawShelf> = emptyMap()
    private var shelfOrderById: Map<String, Int> = emptyMap()
    private var priorResolvedById: Map<String, ArcadeShelfUiModel> = emptyMap()
    private var currentBypassNegativeCache: Boolean = false
    private var knownPlayPool: List<AppInfo> = emptyList()

    private val _uiState = MutableStateFlow(initInitialState())
    val uiState: StateFlow<ArcadeUiState> = _uiState.asStateFlow()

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
            if (s.loadState == ArcadeShelfLoadState.PENDING &&
                s.kind != ArcadeShelfKind.CATEGORY_BRICKS &&
                s.kind != ArcadeShelfKind.PERKS_BRICKS
            ) {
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

    private fun initInitialState(): ArcadeUiState {
        val cached = (repository as? PlayAppRepository)
            ?.getCachedArcadeState(ArcadeUiState::class.java)
        if (cached != null && cached.hasContent) {
            val installed = InstalledPackageMonitor.currentInstalledVersions()
            return if (installed != null) cached.withInstallSnapshot(installed) else cached
        }
        return ArcadeUiState()
    }

    private fun startLoading(forceRefresh: Boolean) {
        val storefront = AppleArcadeTabSource.activeStorefront()
        val langCode = AppleArcadeTabSource.activeLanguageCode()
        val newKey = storefront to langCode

        if (!forceRefresh && newKey == activeFeedKey) {
            if (loadJob?.isActive == true) return
            val isFreshInMemory = lastFetchedAtMillis > 0L &&
                (System.currentTimeMillis() - lastFetchedAtMillis) < ArcadeFeedRepository.STALE_REFRESH_INTERVAL_MS
            if (_uiState.value.hasContent && isActiveSnapshotComplete && isFreshInMemory) {
                return
            }
        }

        val localeChanged = activeFeedKey != null && activeFeedKey != newKey
        activeFeedKey = newKey

        loadJob?.cancel()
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
            ArcadeResolvedShelfCache.clear()
            _uiState.value = ArcadeUiState(isLoading = true)
        } else if (forceRefresh) {
            _uiState.update { it.copy(isRefreshing = true, hasError = false) }
        }

        loadJob = viewModelScope.launch {
            try {
                var diskSnapshot: ArcadeTabDiskSnapshot? = null
                if (!forceRefresh && !_uiState.value.hasContent) {
                    diskSnapshot = withContext(Dispatchers.IO) {
                        arcadeFeedRepository.loadTabSnapshot(storefront, langCode)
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
                    arcadeFeedRepository.isTabSnapshotFreshAndComplete(diskSnapshot)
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
                        .filter { it.loadState == ArcadeShelfLoadState.RESOLVED && hasShelfContent(it) }
                        .associateBy { it.id }
                } else {
                    emptyMap()
                }

                if (!NetworkMonitor.isOnline.value) {
                    _uiState.update {
                        it.copy(isLoading = false, isRefreshing = false, hasError = !it.hasContent)
                    }
                    return@launch
                }

                // Wave 0: Fetch live Apple Arcade page + Play GAME_ARCADE pool in parallel
                val (applePage, playPool, updatesCount) = coroutineScope {
                    val appleD = async { arcadeFeedRepository.fetchLiveArcadePage(storefront, langCode) }
                    val poolD = async { arcadeFeedRepository.fetchPlayArcadeGamesPool(langCode) }
                    val updD = async { arcadeFeedRepository.fetchAvailableUpdatesCount() }
                    Wave0Fetch(appleD.await(), poolD.await(), updD.await())
                }

                knownPlayPool = playPool
                rawShelvesById = applePage.shelves.associateBy { it.id }
                shelfOrderById = applePage.shelves.withIndex().associate { (i, s) -> s.id to i }

                if (applePage.heroItems.isEmpty() && applePage.shelves.isEmpty() && playPool.isEmpty()) {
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

                val topChartShelf = applePage.shelves.firstOrNull { it.kind == ArcadeShelfKind.VERTICAL_CHART }
                val firstLockupShelf = applePage.shelves.firstOrNull {
                    it.kind == ArcadeShelfKind.LOCKUPS && it.lockups.isNotEmpty()
                }
                val fallbackTrailers = applePage.shelves
                    .filter { it.kind == ArcadeShelfKind.TRAILER_CARDS }
                    .flatMap { it.trailers }

                // Wave 0 cross-match: Hero Carousel + Top Arcade Games + New Games in parallel
                val (resolvedHeroes, topChartApps, firstShelfApps) = coroutineScope {
                    val heroD = async {
                        arcadeFeedRepository.resolveHeroes(
                            rawHeroes = applePage.heroItems,
                            fallbackTrailers = fallbackTrailers,
                            existingPool = playPool,
                            langCode = langCode,
                            bypassNegativeCache = bypassNeg
                        )
                    }
                    val topD = async {
                        val matched = if (topChartShelf != null) {
                            arcadeFeedRepository.resolveLockups(
                                topChartShelf.lockups,
                                playPool,
                                langCode,
                                maxItems = 15,
                                bypassNegativeCache = bypassNeg
                            )
                        } else emptyList()
                        topUpVerticalChart(matched, playPool)
                    }
                    val firstD = async {
                        if (firstLockupShelf != null) {
                            arcadeFeedRepository.resolveLockups(
                                firstLockupShelf.lockups.take(12),
                                playPool,
                                langCode,
                                maxItems = 12,
                                bypassNegativeCache = bypassNeg
                            )
                        } else emptyList()
                    }
                    Triple(heroD.await(), topD.await(), firstD.await())
                }

                val ribbonUi = applePage.ribbonPills.map { it.toUiModel() }.toImmutableList()
                val heroUi = resolvedHeroes.map { it.toUiModel() }.toImmutableList()

                val initialShelves = ArrayList<ArcadeShelfUiModel>(applePage.shelves.size)
                val pendingToQueue = ArrayList<String>()

                for (raw in applePage.shelves) {
                    when {
                        raw.kind == ArcadeShelfKind.CATEGORY_BRICKS && raw.categoryTiles.isNotEmpty() -> {
                            initialShelves += ArcadeShelfUiModel(
                                id = raw.id,
                                title = raw.title,
                                subtitle = raw.subtitle,
                                contentType = raw.contentType,
                                kind = ArcadeShelfKind.CATEGORY_BRICKS,
                                loadState = ArcadeShelfLoadState.RESOLVED,
                                categoryTiles = raw.categoryTiles.map { it.toUiModel() }.toImmutableList()
                            )
                        }
                        raw.kind == ArcadeShelfKind.PERKS_BRICKS && raw.perkCards.isNotEmpty() -> {
                            initialShelves += ArcadeShelfUiModel(
                                id = raw.id,
                                title = raw.title,
                                subtitle = raw.subtitle,
                                contentType = raw.contentType,
                                kind = ArcadeShelfKind.PERKS_BRICKS,
                                loadState = ArcadeShelfLoadState.RESOLVED,
                                perkCards = raw.perkCards.map { it.toUiModel() }.toImmutableList()
                            )
                        }
                        topChartShelf != null && raw.id == topChartShelf.id -> {
                            if (topChartApps.isNotEmpty()) {
                                ArcadeResolvedShelfCache.put(raw.id, raw.title, topChartApps)
                                initialShelves += ArcadeShelfUiModel(
                                    id = raw.id,
                                    title = raw.title,
                                    subtitle = raw.subtitle,
                                    contentType = raw.contentType,
                                    kind = ArcadeShelfKind.VERTICAL_CHART,
                                    loadState = ArcadeShelfLoadState.RESOLVED,
                                    apps = topChartApps.toImmutableList()
                                )
                            } else {
                                priorResolvedById[raw.id]?.let { initialShelves += it }
                            }
                        }
                        firstLockupShelf != null && raw.id == firstLockupShelf.id -> {
                            if (firstShelfApps.size >= MIN_LOCKUP_GAMES) {
                                ArcadeResolvedShelfCache.put(raw.id, raw.title, firstShelfApps)
                                initialShelves += ArcadeShelfUiModel(
                                    id = raw.id,
                                    title = raw.title,
                                    subtitle = raw.subtitle,
                                    contentType = raw.contentType,
                                    kind = ArcadeShelfKind.LOCKUPS,
                                    loadState = ArcadeShelfLoadState.RESOLVED,
                                    apps = firstShelfApps.toImmutableList()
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
                            } else if (raw.kind != ArcadeShelfKind.COMING_SOON &&
                                raw.kind != ArcadeShelfKind.SHOWCASE
                            ) {
                                // Do not mount unverified COMING_SOON / SHOWCASE shelves as empty skeletons
                                initialShelves += ArcadeShelfUiModel(
                                    id = raw.id,
                                    title = raw.title,
                                    subtitle = raw.subtitle,
                                    contentType = raw.contentType,
                                    kind = raw.kind,
                                    loadState = ArcadeShelfLoadState.PENDING
                                )
                            }
                            pendingToQueue += raw.id
                        }
                    }
                }

                val matchedIcons = (resolvedHeroes.map { it.app } + topChartApps + firstShelfApps)
                    .mapNotNull { it.iconUrl?.takeIf { u -> u.isNotBlank() } }
                    .distinct()
                val footerUi = buildFooterUi(applePage.footer, matchedIcons, storefront, langCode)

                if (heroUi.isEmpty() && initialShelves.isEmpty() && pendingToQueue.isEmpty()) {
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

                val nextState = ArcadeUiState(
                    ribbonPills = if (ribbonUi.isNotEmpty()) ribbonUi else _uiState.value.ribbonPills,
                    heroItems = if (heroUi.isNotEmpty()) heroUi else _uiState.value.heroItems,
                    shelves = initialShelves.toImmutableList(),
                    footer = footerUi,
                    updatesCount = updatesCount,
                    isLoading = false,
                    isRefreshing = false,
                    hasError = false
                ).withCurrentInstallSnapshot()

                if (isSilentDiskOnlyRefresh) {
                    // Stale >4h complete cache already displayed: keep _uiState frozen and quietly
                    // resolve ALL remaining shelves offscreen, then atomically save the COMPLETE snapshot.
                    val offscreenGate = kotlinx.coroutines.sync.Semaphore(MAX_CONCURRENT_SHELVES)
                    val resolvedOffscreen = coroutineScope {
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
                    if (activeFeedKey != newKey) return@launch
                    val mergedById = LinkedHashMap<String, ArcadeShelfUiModel>()
                    initialShelves.filter { it.loadState == ArcadeShelfLoadState.RESOLVED }
                        .forEach { mergedById[it.id] = it }
                    resolvedOffscreen.forEach { mergedById[it.id] = it }
                    val orderedComplete = mergedById.values.sortedBy { shelfOrderById[it.id] ?: Int.MAX_VALUE }
                    val completeIcons = (resolvedHeroes.map { it.app } +
                        orderedComplete.flatMap { it.apps } +
                        orderedComplete.flatMap { it.trailers.map { t -> t.app } })
                        .mapNotNull { it.iconUrl?.takeIf { u -> u.isNotBlank() } }
                        .distinct()
                    val completeState = nextState.copy(
                        shelves = orderedComplete.toImmutableList(),
                        footer = buildFooterUi(applePage.footer, completeIcons, storefront, langCode)
                    )
                    lastFetchedAtMillis = System.currentTimeMillis()
                    isActiveSnapshotComplete = true
                    persistCurrentState(storefront, langCode, completeState, isComplete = true)
                    return@launch
                }

                _uiState.value = nextState
                cacheInPlayRepo(nextState)
                val allDoneAlready = pendingToQueue.isEmpty()
                if (allDoneAlready) {
                    lastFetchedAtMillis = System.currentTimeMillis()
                    isActiveSnapshotComplete = true
                }
                persistCurrentState(storefront, langCode, nextState, isComplete = allDoneAlready)

                if (!allDoneAlready) {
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
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.w(TAG, "Arcade load failed: ${t.message}")
                _uiState.update {
                    it.copy(isLoading = false, isRefreshing = false, hasError = !it.hasContent)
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
                                val c = pendingPriorityQueue.removeFirst()
                                if (claimedShelfIds.add(c)) {
                                    pass1Id = c
                                    break
                                }
                            }
                            if (pass1Id == null) {
                                while (tailEnrichmentQueue.isNotEmpty()) {
                                    val c = tailEnrichmentQueue.removeFirst()
                                    if (claimedTailShelfIds.add(c)) {
                                        pass2Id = c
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
            workers.forEach { it.join() }
            if (activeFeedKey == keySnapshot) {
                val complete = !hadTransientFailure.get()
                lastFetchedAtMillis = System.currentTimeMillis()
                isActiveSnapshotComplete = complete
                persistCurrentState(keySnapshot.first, keySnapshot.second, _uiState.value, isComplete = complete)
            }
        }
    }

    private suspend fun resolveShelfOffscreen(
        shelfId: String,
        langCode: String,
        bypassNegativeCache: Boolean
    ): ArcadeShelfUiModel? {
        val raw = rawShelvesById[shelfId] ?: return null
        return try {
            when (raw.kind) {
                ArcadeShelfKind.SHOWCASE -> {
                    val sc = raw.showcase?.let {
                        arcadeFeedRepository.resolveShowcase(it, knownPlayPool, langCode, bypassNegativeCache)
                    } ?: return null
                    ArcadeShelfUiModel(
                        id = raw.id, title = raw.title, subtitle = raw.subtitle,
                        contentType = raw.contentType, kind = raw.kind,
                        loadState = ArcadeShelfLoadState.RESOLVED, showcase = sc.toUiModel()
                    )
                }
                ArcadeShelfKind.EVENTS -> {
                    val evs = arcadeFeedRepository.resolveEvents(raw.events, knownPlayPool, langCode, bypassNegativeCache)
                    if (evs.size < MIN_MEDIA_SHELF_ITEMS) return null
                    ArcadeShelfUiModel(
                        id = raw.id, title = raw.title, subtitle = raw.subtitle,
                        contentType = raw.contentType, kind = raw.kind,
                        loadState = ArcadeShelfLoadState.RESOLVED,
                        events = evs.map { it.toUiModel() }.toImmutableList()
                    )
                }
                ArcadeShelfKind.TRAILER_CARDS -> {
                    val trs = arcadeFeedRepository.resolveTrailers(raw.trailers, knownPlayPool, langCode, bypassNegativeCache)
                    if (trs.size < MIN_MEDIA_SHELF_ITEMS) return null
                    ArcadeShelfUiModel(
                        id = raw.id, title = raw.title, subtitle = raw.subtitle,
                        contentType = raw.contentType, kind = raw.kind,
                        loadState = ArcadeShelfLoadState.RESOLVED,
                        trailers = trs.map { it.toUiModel() }.toImmutableList()
                    )
                }
                ArcadeShelfKind.COMING_SOON -> {
                    val apps = arcadeFeedRepository.resolveLockups(
                        raw.lockups, knownPlayPool, langCode, maxItems = 12, bypassNegativeCache = bypassNegativeCache
                    )
                    if (apps.size < MIN_MEDIA_SHELF_ITEMS) return null
                    ArcadeShelfUiModel(
                        id = raw.id, title = raw.title, subtitle = raw.subtitle,
                        contentType = raw.contentType, kind = raw.kind,
                        loadState = ArcadeShelfLoadState.RESOLVED, apps = apps.toImmutableList()
                    )
                }
                ArcadeShelfKind.LOCKUPS, ArcadeShelfKind.VERTICAL_CHART -> {
                    val apps = arcadeFeedRepository.resolveLockups(
                        raw.lockups, knownPlayPool, langCode, maxItems = MAX_SHELF_GAMES, bypassNegativeCache = bypassNegativeCache
                    )
                    if (apps.size < MIN_LOCKUP_GAMES) return null
                    ArcadeShelfUiModel(
                        id = raw.id, title = raw.title, subtitle = raw.subtitle,
                        contentType = raw.contentType, kind = raw.kind,
                        loadState = ArcadeShelfLoadState.RESOLVED, apps = apps.toImmutableList()
                    )
                }
                else -> null
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    private suspend fun resolveShelfPass1(shelfId: String, keySnapshot: Pair<String, String>) {
        val raw = rawShelvesById[shelfId]
        if (raw == null) {
            removeShelfOrKeepPrior(shelfId)
            return
        }
        val (_, langCode) = keySnapshot
        val bypassNeg = currentBypassNegativeCache
        if (priorResolvedById[shelfId] == null) {
            markShelfLoading(shelfId)
        }

        try {
            when (raw.kind) {
                ArcadeShelfKind.SHOWCASE -> {
                    val sc = raw.showcase?.let {
                        arcadeFeedRepository.resolveShowcase(it, knownPlayPool, langCode, bypassNeg)
                    }
                    if (activeFeedKey != keySnapshot) return
                    if (sc != null) {
                        upsertResolvedShelfInOrder(
                            ArcadeShelfUiModel(
                                id = raw.id, title = raw.title, subtitle = raw.subtitle,
                                contentType = raw.contentType, kind = raw.kind,
                                loadState = ArcadeShelfLoadState.RESOLVED, showcase = sc.toUiModel()
                            )
                        )
                    } else {
                        removeShelfOrKeepPrior(shelfId)
                    }
                }
                ArcadeShelfKind.EVENTS -> {
                    val evs = arcadeFeedRepository.resolveEvents(raw.events, knownPlayPool, langCode, bypassNeg)
                    if (activeFeedKey != keySnapshot) return
                    if (evs.size >= MIN_MEDIA_SHELF_ITEMS) {
                        updateShelf(shelfId) {
                            it.copy(
                                loadState = ArcadeShelfLoadState.RESOLVED,
                                events = evs.map { e -> e.toUiModel() }.toImmutableList()
                            )
                        }
                    } else {
                        removeShelfOrKeepPrior(shelfId)
                    }
                }
                ArcadeShelfKind.TRAILER_CARDS -> {
                    val trs = arcadeFeedRepository.resolveTrailers(raw.trailers, knownPlayPool, langCode, bypassNeg)
                    if (activeFeedKey != keySnapshot) return
                    if (trs.size >= MIN_MEDIA_SHELF_ITEMS) {
                        ArcadeResolvedShelfCache.put(raw.id, raw.title, trs.map { it.app })
                        updateShelf(shelfId) {
                            it.copy(
                                loadState = ArcadeShelfLoadState.RESOLVED,
                                trailers = trs.map { t -> t.toUiModel() }.toImmutableList()
                            )
                        }
                    } else {
                        removeShelfOrKeepPrior(shelfId)
                    }
                }
                ArcadeShelfKind.COMING_SOON -> {
                    val apps = arcadeFeedRepository.resolveLockups(
                        raw.lockups, knownPlayPool, langCode, maxItems = 12, bypassNegativeCache = bypassNeg
                    )
                    if (activeFeedKey != keySnapshot) return
                    if (apps.size >= MIN_MEDIA_SHELF_ITEMS) {
                        ArcadeResolvedShelfCache.put(raw.id, raw.title, apps)
                        upsertResolvedShelfInOrder(
                            ArcadeShelfUiModel(
                                id = raw.id, title = raw.title, subtitle = raw.subtitle,
                                contentType = raw.contentType, kind = raw.kind,
                                loadState = ArcadeShelfLoadState.RESOLVED, apps = apps.toImmutableList()
                            )
                        )
                    } else {
                        removeShelfOrKeepPrior(shelfId)
                    }
                }
                ArcadeShelfKind.LOCKUPS, ArcadeShelfKind.VERTICAL_CHART -> {
                    val fastBatch = arcadeFeedRepository.resolveLockups(
                        raw.lockups.take(FAST_BATCH_SIZE),
                        knownPlayPool,
                        langCode,
                        maxItems = FAST_BATCH_SIZE,
                        bypassNegativeCache = bypassNeg
                    )
                    if (activeFeedKey != keySnapshot) return
                    val needsTail = raw.lockups.size > FAST_BATCH_SIZE || fastBatch.size in 1 until 9
                    if (fastBatch.size >= MIN_LOCKUP_GAMES) {
                        ArcadeResolvedShelfCache.put(
                            shelfId = raw.id,
                            title = raw.title,
                            apps = fastBatch,
                            seeAllUrl = raw.seeAllUrl,
                            remainingLockups = if (!needsTail) raw.lockups.drop(MAX_SHELF_GAMES) else emptyList(),
                            langCode = langCode
                        )
                        updateShelf(shelfId) {
                            it.copy(loadState = ArcadeShelfLoadState.RESOLVED, apps = fastBatch.toImmutableList())
                        }
                    } else if (!needsTail) {
                        removeShelfOrKeepPrior(shelfId)
                    }

                    if (needsTail) {
                        fastResolvedById[shelfId] = fastBatch
                        synchronized(queueLock) {
                            if (shelfId !in claimedTailShelfIds) {
                                tailEnrichmentQueue.addLast(shelfId)
                            }
                        }
                    }
                }
                else -> Unit
            }

            if (activeFeedKey == keySnapshot) {
                refreshFooterIconsFromState()
                cacheInPlayRepo(_uiState.value)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            hadTransientFailure.set(true)
            Log.w(TAG, "Error resolving arcade shelf pass 1 '$shelfId': ${t.message}")
            removeShelfOrKeepPrior(shelfId)
        }
    }

    private suspend fun resolveShelfPass2(shelfId: String, keySnapshot: Pair<String, String>) {
        val raw = rawShelvesById[shelfId] ?: return
        val (_, langCode) = keySnapshot
        val bypassNeg = currentBypassNegativeCache
        val fastBatch = fastResolvedById.remove(shelfId).orEmpty()
        try {
            val tailRaw = raw.lockups.drop(FAST_BATCH_SIZE)
            val combined = if (tailRaw.isNotEmpty() && fastBatch.size < MAX_SHELF_GAMES) {
                val tailApps = arcadeFeedRepository.resolveLockups(
                    tailRaw,
                    knownPlayPool,
                    langCode,
                    maxItems = MAX_SHELF_GAMES - fastBatch.size,
                    bypassNegativeCache = bypassNeg
                )
                if (activeFeedKey != keySnapshot) return
                (fastBatch + tailApps).distinctBy { it.packageName }.take(MAX_SHELF_GAMES)
            } else {
                fastBatch
            }
            val expanded = if (combined.size in 1 until 9) {
                arcadeFeedRepository.expandSparseShelfIfNeeded(
                    shelfId = raw.id,
                    title = raw.title,
                    currentApps = combined,
                    seeAllUrl = raw.seeAllUrl,
                    existingPool = knownPlayPool,
                    langCode = langCode,
                    targetCount = 12
                )
            } else {
                combined
            }
            if (activeFeedKey != keySnapshot) return
            if (expanded.size >= MIN_LOCKUP_GAMES) {
                ArcadeResolvedShelfCache.put(
                    shelfId = raw.id,
                    title = raw.title,
                    apps = expanded,
                    seeAllUrl = raw.seeAllUrl,
                    remainingLockups = raw.lockups.drop(MAX_SHELF_GAMES),
                    langCode = langCode
                )
                updateShelf(shelfId) {
                    it.copy(loadState = ArcadeShelfLoadState.RESOLVED, apps = expanded.toImmutableList())
                }
            } else {
                removeShelfOrKeepPrior(shelfId)
            }
            if (activeFeedKey == keySnapshot) {
                refreshFooterIconsFromState()
                cacheInPlayRepo(_uiState.value)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            hadTransientFailure.set(true)
            Log.w(TAG, "Error resolving arcade shelf pass 2 '$shelfId': ${t.message}")
            if (fastBatch.size < MIN_LOCKUP_GAMES) {
                removeShelfOrKeepPrior(shelfId)
            }
        }
    }

    private fun hasShelfContent(s: ArcadeShelfUiModel): Boolean =
        s.apps.isNotEmpty() ||
            s.events.isNotEmpty() ||
            s.trailers.isNotEmpty() ||
            s.showcase != null ||
            s.categoryTiles.isNotEmpty() ||
            s.perkCards.isNotEmpty()

    private fun upsertResolvedShelfInOrder(resolved: ArcadeShelfUiModel) {
        _uiState.update { cur ->
            val exists = cur.shelves.any { it.id == resolved.id }
            val nextShelves = if (exists) {
                cur.shelves.map { if (it.id == resolved.id) resolved else it }
            } else {
                val targetOrder = shelfOrderById[resolved.id] ?: Int.MAX_VALUE
                val mutable = cur.shelves.toMutableList()
                val insertAt = mutable.indexOfFirst { (shelfOrderById[it.id] ?: Int.MAX_VALUE) > targetOrder }
                if (insertAt >= 0) mutable.add(insertAt, resolved) else mutable.add(resolved)
                mutable
            }
            cur.copy(shelves = nextShelves.toImmutableList()).withCurrentInstallSnapshot()
        }
    }

    private fun removeShelfOrKeepPrior(shelfId: String) {
        val prior = priorResolvedById[shelfId]
        if (prior != null) {
            upsertResolvedShelfInOrder(prior)
        } else {
            removeShelf(shelfId)
        }
    }

    private fun topUpVerticalChart(matched: List<AppInfo>, playPool: List<AppInfo>): List<AppInfo> {
        val combined = (matched + playPool).distinctBy { it.packageName }.take(15)
        return combined.mapIndexed { idx, app -> app.copy(chartRank = idx + 1) }
    }

    private fun buildFooterUi(
        rawFooter: ArcadeFooterData?,
        matchedIcons: List<String>,
        storefront: String,
        langCode: String
    ): ArcadeFooterUiModel {
        val defaultTitle = com.ios27.appstore.data.remote.apple.StoreLocaleCopyMaps.seeAllGamesLabel(langCode)
        val defaultUrl = "https://apps.apple.com/$storefront/iphone/arcade/see-all?l=$langCode"
        val icons = if (matchedIcons.size >= 10) {
            matchedIcons.take(20)
        } else {
            (matchedIcons + rawFooter?.iconUrls.orEmpty()).distinct().take(20)
        }
        return ArcadeFooterUiModel(
            buttonTitle = rawFooter?.buttonTitle?.ifBlank { defaultTitle } ?: defaultTitle,
            seeAllUrl = rawFooter?.seeAllUrl?.ifBlank { defaultUrl } ?: defaultUrl,
            iconUrls = icons.toImmutableList()
        )
    }

    private fun refreshFooterIconsFromState() {
        val cur = _uiState.value
        val footer = cur.footer ?: return
        val matchedIcons = (
            cur.heroItems.map { it.app } +
                cur.shelves.flatMap { it.apps } +
                cur.shelves.flatMap { it.trailers.map { t -> t.app } }
            ).mapNotNull { it.iconUrl?.takeIf { u -> u.isNotBlank() } }.distinct().take(20)
        if (matchedIcons.size >= 10) {
            _uiState.update { it.copy(footer = footer.copy(iconUrls = matchedIcons.toImmutableList())) }
        }
    }

    private fun markShelfLoading(shelfId: String) {
        updateShelf(shelfId) { it.copy(loadState = ArcadeShelfLoadState.LOADING) }
    }

    private fun updateShelf(shelfId: String, transform: (ArcadeShelfUiModel) -> ArcadeShelfUiModel) {
        _uiState.update { cur ->
            val updated = cur.shelves.map { s -> if (s.id == shelfId) transform(s) else s }
            cur.copy(shelves = updated.toImmutableList()).withCurrentInstallSnapshot()
        }
    }

    private fun removeShelf(shelfId: String) {
        _uiState.update { cur ->
            cur.copy(shelves = cur.shelves.filterNot { it.id == shelfId }.toImmutableList())
        }
    }

    private fun applyDiskSnapshot(snapshot: ArcadeTabDiskSnapshot) {
        val shelvesUi = snapshot.shelves.map { s ->
            if (s.apps.isNotEmpty()) ArcadeResolvedShelfCache.put(s.id, s.title, s.apps)
            ArcadeShelfUiModel(
                id = s.id,
                title = s.title,
                subtitle = s.subtitle,
                contentType = s.contentType,
                kind = s.kind,
                loadState = ArcadeShelfLoadState.RESOLVED,
                apps = s.apps.toImmutableList(),
                events = s.events.map { it.toUiModel() }.toImmutableList(),
                trailers = s.trailers.map { it.toUiModel() }.toImmutableList(),
                showcase = s.showcase?.toUiModel(),
                categoryTiles = s.categoryTiles.map { it.toUiModel() }.toImmutableList(),
                perkCards = s.perkCards.map { it.toUiModel() }.toImmutableList()
            )
        }
        val state = ArcadeUiState(
            ribbonPills = snapshot.ribbonPills.map { it.toUiModel() }.toImmutableList(),
            heroItems = snapshot.heroes.map { it.toUiModel() }.toImmutableList(),
            shelves = shelvesUi.toImmutableList(),
            footer = snapshot.footer?.let {
                ArcadeFooterUiModel(it.buttonTitle, it.seeAllUrl, it.iconUrls.toImmutableList())
            },
            isLoading = false,
            isRefreshing = false,
            hasError = false
        ).withCurrentInstallSnapshot()
        _uiState.value = state
        cacheInPlayRepo(state)
    }

    private fun persistCurrentState(
        storefront: String,
        langCode: String,
        state: ArcadeUiState,
        isComplete: Boolean
    ) {
        if (!state.hasContent) return
        val snapshot = ArcadeTabDiskSnapshot(
            storefront = storefront,
            langCode = langCode,
            ribbonPills = state.ribbonPills.map {
                ArcadeRibbonPillItem(it.id, it.title, it.iconUrl, it.pageUrl, it.id)
            },
            heroes = state.heroItems.map {
                ArcadeMatchedHeroRecord(
                    it.id, it.badgeText, it.title, it.subtitle, it.videoUrl,
                    it.previewArtworkUrl, it.bgColorArgb, it.pageUrl, it.app
                )
            },
            shelves = state.shelves.filter { it.loadState == ArcadeShelfLoadState.RESOLVED }.map { s ->
                ArcadeResolvedShelfRecord(
                    id = s.id,
                    title = s.title,
                    subtitle = s.subtitle,
                    contentType = s.contentType,
                    kind = s.kind,
                    state = s.loadState,
                    apps = s.apps,
                    events = s.events.map { e ->
                        ArcadeMatchedEventRecord(
                            e.id, e.badge, e.formattedDate, e.title, e.subtitle,
                            e.artworkUrl, e.bgColorArgb, e.pageUrl, e.app
                        )
                    },
                    trailers = s.trailers.map { t ->
                        ArcadeMatchedTrailerRecord(
                            t.id, t.videoUrl, t.previewArtworkUrl, t.bgColorArgb, t.releaseLabel, t.app
                        )
                    },
                    showcase = s.showcase?.let { sc ->
                        ArcadeMatchedShowcaseRecord(
                            sc.id, sc.badge, sc.title, sc.subtitle, sc.ctaLabel,
                            sc.videoUrl, sc.previewArtworkUrl, sc.bgColorArgb, sc.pageUrl, sc.app
                        )
                    },
                    categoryTiles = s.categoryTiles.map { c ->
                        ArcadeCategoryTileItem(c.id, c.title, c.artworkUrl, c.bgColorArgb, c.pageUrl, c.id)
                    },
                    perkCards = s.perkCards.map { p ->
                        ArcadePerkCardItem(p.id, p.title, p.artworkUrl, p.bgColorArgb, p.pageUrl)
                    }
                )
            },
            footer = state.footer?.let { ArcadeFooterData(it.buttonTitle, it.seeAllUrl, it.iconUrls) },
            fetchedAtMillis = lastFetchedAtMillis.takeIf { it > 0L } ?: System.currentTimeMillis(),
            isComplete = isComplete
        )
        viewModelScope.launch(Dispatchers.IO) { arcadeFeedRepository.saveTabSnapshot(snapshot) }
    }

    private fun cacheInPlayRepo(state: ArcadeUiState) {
        (repository as? PlayAppRepository)?.cacheArcadeState(state)
    }

    private fun observeInstallEvents() {
        viewModelScope.launch {
            InstalledPackageMonitor.installedVersions.drop(1).collect { versions ->
                _uiState.update { it.withInstallSnapshot(versions) }
            }
        }
    }

    private fun observeNetworkChanges() {
        viewModelScope.launch {
            NetworkMonitor.isOnline.drop(1).collect { online ->
                if (online && !_uiState.value.hasContent) startLoading(forceRefresh = false)
            }
        }
    }

    private fun observeAccountChanges() {
        viewModelScope.launch {
            GooglePlayAuthManager.accountChangeVersion.drop(1).collect {
                (repository as? PlayAppRepository)?.invalidateLiveCache(clearArcadeSnapshot = true)
                arcadeFeedRepository.invalidateSnapshotsKeepPackageMappings()
                activeFeedKey = null
                lastFetchedAtMillis = 0L
                isActiveSnapshotComplete = false
                startLoading(forceRefresh = true)
            }
        }
    }

    private fun observeRegionChanges() {
        viewModelScope.launch {
            SettingsRepository.regionChangeCounter.drop(1).collect {
                val newKey = AppleArcadeTabSource.activeStorefront() to AppleArcadeTabSource.activeLanguageCode()
                if (newKey != activeFeedKey) startLoading(forceRefresh = false)
            }
        }
    }

    private fun ArcadeUiState.withCurrentInstallSnapshot(): ArcadeUiState {
        val versions = InstalledPackageMonitor.currentInstalledVersions()
        return if (versions != null) withInstallSnapshot(versions) else this
    }

    private fun ArcadeUiState.withInstallSnapshot(versions: Map<String, Long>): ArcadeUiState {
        fun AppInfo.applyInstalled(): AppInfo {
            val now = versions.containsKey(packageName)
            return if (isInstalled == now) this else copy(isInstalled = now)
        }
        return copy(
            heroItems = heroItems.map { it.copy(app = it.app.applyInstalled()) }.toImmutableList(),
            shelves = shelves.map { s ->
                s.copy(
                    apps = s.apps.map { it.applyInstalled() }.toImmutableList(),
                    events = s.events.map { it.copy(app = it.app.applyInstalled()) }.toImmutableList(),
                    trailers = s.trailers.map { it.copy(app = it.app.applyInstalled()) }.toImmutableList(),
                    showcase = s.showcase?.copy(app = s.showcase.app.applyInstalled())
                )
            }.toImmutableList()
        )
    }

    private fun ArcadeRibbonPillItem.toUiModel() = ArcadeRibbonPillUiModel(
        id = id,
        title = title,
        iconUrl = iconUrl,
        pageUrl = pageUrl,
        feedKey = mapCategoryToPlayFeedKey(categoryId, pageUrl, title)
    )

    private fun ArcadeCategoryTileItem.toUiModel() = ArcadeCategoryTileUiModel(
        id = id,
        title = title,
        artworkUrl = artworkUrl,
        bgColorArgb = bgColorArgb,
        pageUrl = pageUrl,
        feedKey = mapCategoryToPlayFeedKey(categoryId, pageUrl, title)
    )

    private fun ArcadePerkCardItem.toUiModel() = ArcadePerkCardUiModel(
        id = id,
        title = title,
        artworkUrl = artworkUrl,
        bgColorArgb = bgColorArgb,
        pageUrl = pageUrl
    )

    private fun ArcadeMatchedHeroRecord.toUiModel() = ArcadeHeroUiModel(
        id, badgeText, title, subtitle, videoUrl, previewArtworkUrl, bgColorArgb, pageUrl, app
    )

    private fun ArcadeMatchedShowcaseRecord.toUiModel() = ArcadeShowcaseUiModel(
        id, badge, title, subtitle, ctaLabel, videoUrl, previewArtworkUrl, bgColorArgb, pageUrl, app
    )

    private fun ArcadeMatchedEventRecord.toUiModel() = ArcadeEventUiModel(
        id, badge, formattedDate, title, subtitle, artworkUrl, bgColorArgb, pageUrl, app
    )

    private fun ArcadeMatchedTrailerRecord.toUiModel() = ArcadeTrailerUiModel(
        id, videoUrl, previewArtworkUrl, bgColorArgb, releaseLabel, app
    )

    private data class Wave0Fetch(
        val applePage: ArcadeApplePageData,
        val playPool: List<AppInfo>,
        val updatesCount: Int
    )

    companion object {
        private const val TAG = "ArcadeViewModel"
        private const val FAST_BATCH_SIZE = 6
        private const val MIN_LOCKUP_GAMES = 2
        private const val MIN_MEDIA_SHELF_ITEMS = 1
        private const val MAX_SHELF_GAMES = 15
        private const val MAX_CONCURRENT_SHELVES = 3
        private const val LOOKAHEAD_SHELVES = 4

        private val APPLE_CATEGORY_ID_TO_PLAY: Map<String, String> = mapOf(
            // Standard Apple Genre IDs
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
            "7019" to "GAME_WORD",
            // Verified Apple Arcade categoryBrick Story/Grouping IDs (locale-independent!)
            "1540359877" to "GAME_STRATEGY",
            "1540349322" to "GAME_PUZZLE",
            "1540196612" to "GAME_ACTION",
            "1616558478" to "GAME_CARD",
            "1540197217" to "GAME_CASUAL",
            "1540197064" to "FAMILY",
            "1540350730" to "GAME_SPORTS",
            "1540196066" to "GAME_ADVENTURE",
            "1620979670" to "GAME_WORD",
            "1581657405" to "GAME_BOARD",
            "1540351416" to "GAME_RACING",
            "1620272916" to "GAME_SIMULATION",
            "1540350008" to "GAME_ROLE_PLAYING"
        )

        private val PAGE_URL_GENRE_ID_REGEX = Regex("""(?:genre|grouping|id)/?(\d{4,12})""")

        private fun normalizeArabic(raw: String): String =
            ArcadeCopySanitizer.stripArabicDiacritics(raw)
                .lowercase()
                .replace('إ', 'ا')
                .replace('أ', 'ا')
                .replace('آ', 'ا')
                .replace('ى', 'ي')
                .replace('ة', 'ه')
                .trim()

        private fun mapCategoryToPlayFeedKey(categoryId: String, pageUrl: String, rawTitle: String): String {
            APPLE_CATEGORY_ID_TO_PLAY[categoryId.trim()]?.let { return "category:GAME:$it" }
            PAGE_URL_GENRE_ID_REGEX.find(pageUrl)?.groupValues?.getOrNull(1)?.let { id ->
                APPLE_CATEGORY_ID_TO_PLAY[id]?.let { return "category:GAME:$it" }
            }
            val lower = normalizeArabic(rawTitle)
            val mapped = when {
                lower.contains("role") || lower.contains("rpg") || lower.contains("ادوار") -> "GAME_ROLE_PLAYING"
                lower.contains("strategy") || lower.contains("استراتيج") || lower.contains("ستراتيج") -> "GAME_STRATEGY"
                lower.contains("card") || lower.contains("بطاق") || lower.contains("ورق") -> "GAME_CARD"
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
                lower.contains("trivia") || lower.contains("معلومات") -> "GAME_TRIVIA"
                lower.contains("word") || lower.contains("كلمات") -> "GAME_WORD"
                else -> "GAME_ARCADE"
            }
            return "category:GAME:$mapped"
        }

        fun factory(application: Application, repository: AppRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return ArcadeViewModel(application, repository) as T
                }
            }
    }
}
