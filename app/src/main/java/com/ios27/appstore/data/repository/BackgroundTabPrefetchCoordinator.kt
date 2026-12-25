package com.ios27.appstore.data.repository

import android.content.Context
import android.util.Log
import coil.imageLoader
import coil.request.ImageRequest
import coil.size.Precision
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.network.NetworkMonitor
import com.ios27.appstore.data.remote.apple.AppleArcadeTabSource
import com.ios27.appstore.data.remote.apple.AppleEditorialSource
import com.ios27.appstore.data.remote.apple.AppleGamesTabSource
import com.ios27.appstore.data.remote.apple.ArcadeShelfKind
import com.ios27.appstore.data.remote.apple.CrossMatchResolver
import com.ios27.appstore.data.remote.apple.GamesChartType
import com.ios27.appstore.data.remote.apple.GamesShelfKind
import com.ios27.appstore.data.remote.play.GooglePlayAuthManager
import com.ios27.appstore.ui.screens.AppsEditorialDiskStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Pure data-layer staged background prefetcher for unvisited tabs (`Games` -> `Apps` -> `Arcade`).
 *
 * Strict invariants:
 * - Zero Compose UI mounting or ViewModel instantiation (preserves `mountedTabsMask` laziness).
 * - Never starts until `Today` has emitted its first 3 cards + a 600ms breather.
 * - Strictly sequential (one tab at a time) with `Semaphore(2)` max Play lookup concurrency.
 * - Skips any tab whose disk snapshot is already fresh (`< 4h`) or already visited by the user.
 * - Yields when the user enters `Search` (`tab == 4`) so search stays instant.
 * - Warms ONLY top 3–4 static artwork URLs per tab into the shared singleton Coil `ImageLoader`
 *   (NEVER preloads `.m3u8`/`.mp4` or ExoPlayer instances).
 * - Silently aborts remaining queue for the session on HTTP 429 / rate-limit errors.
 */
object BackgroundTabPrefetchCoordinator {

    private const val TAG = "BgTabPrefetch"
    private const val STARTUP_BREATHER_MS = 4_500L
    private const val INTER_TAB_BREATHER_MS = 1_200L
    private const val MAX_BG_PLAY_CONCURRENCY = 1
    private const val MAX_COIL_IMAGES_PER_TAB = 2
    private const val SEARCH_YIELD_STEP_MS = 250L
    private const val SEARCH_YIELD_MAX_STEPS = 40 // 10s max pause
    private val APPS_FRESH_TTL_MS = TimeUnit.HOURS.toMillis(4)

    private const val TAB_TODAY = 0
    private const val TAB_GAMES = 1
    private const val TAB_APPS = 2
    private const val TAB_ARCADE = 3
    private const val TAB_SEARCH = 4

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeTabRef = AtomicInteger(TAB_TODAY)
    private val visitedTabs = ConcurrentHashMap.newKeySet<Int>().apply { add(TAB_TODAY) }
    private val rateLimitedForSession = AtomicBoolean(false)

    @Volatile
    private var activeContextKey: String = ""

    @Volatile
    private var completedContextKey: String = ""

    @Volatile
    private var prefetchJob: Job? = null

    fun currentContextKey(storefront: String, langCode: String): String {
        val account = GooglePlayAuthManager.activeAccountId.value.orEmpty()
        return "${storefront.lowercase(Locale.US)}|${langCode.lowercase(Locale.US)}|$account"
    }

    /** Called lightly from `AppNavigation` whenever the user switches tabs. */
    fun onActiveTabChanged(tabIndex: Int) {
        activeTabRef.set(tabIndex)
        visitedTabs.add(tabIndex)
    }

    /** Cancels any in-flight prefetch when account, region, or language changes. */
    fun invalidateContext() {
        prefetchJob?.cancel()
        prefetchJob = null
        activeContextKey = ""
        completedContextKey = ""
        visitedTabs.clear()
        visitedTabs.add(activeTabRef.get())
    }

    /**
     * Triggered by `TodayViewModel` as soon as Today's first 3 cards are visible
     * (either via Frame-1 disk SWR or cold-start Wave 0A).
     */
    fun onTodayFirstCardsReady(
        context: Context,
        repository: AppRepository,
        contextKey: String
    ) {
        if (rateLimitedForSession.get()) return
        if (!NetworkMonitor.isOnline.value) return
        if (contextKey.isBlank()) return

        synchronized(this) {
            if (completedContextKey == contextKey) return
            if (activeContextKey == contextKey && prefetchJob?.isActive == true) return
            prefetchJob?.cancel()
            activeContextKey = contextKey
            val appCtx = context.applicationContext
            prefetchJob = scope.launch {
                try {
                    // 1. Breather so Today's first 3 card images & auth finish cleanly with zero contention
                    delay(STARTUP_BREATHER_MS)
                    if (!canContinue(contextKey)) return@launch

                    // 2. Sequential staggered prefetch: Games -> Apps -> Arcade
                    if (shouldPrefetchTab(TAB_GAMES, contextKey)) {
                        waitWhileInSearch(contextKey)
                        if (!canContinue(contextKey)) return@launch
                        prefetchGamesWave0(appCtx, repository, contextKey)
                        delay(INTER_TAB_BREATHER_MS)
                    }

                    if (shouldPrefetchTab(TAB_APPS, contextKey)) {
                        waitWhileInSearch(contextKey)
                        if (!canContinue(contextKey)) return@launch
                        prefetchAppsWave0(appCtx, repository, contextKey)
                        delay(INTER_TAB_BREATHER_MS)
                    }

                    if (shouldPrefetchTab(TAB_ARCADE, contextKey)) {
                        waitWhileInSearch(contextKey)
                        if (!canContinue(contextKey)) return@launch
                        prefetchArcadeWave0(appCtx, repository, contextKey)
                    }

                    if (activeContextKey == contextKey && !rateLimitedForSession.get()) {
                        completedContextKey = contextKey
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    if (isRateLimitError(t)) {
                        rateLimitedForSession.set(true)
                        Log.w(TAG, "Rate-limited during background prefetch; backing off silently for session")
                    }
                }
            }
        }
    }

    private fun canContinue(contextKey: String): Boolean =
        activeContextKey == contextKey &&
            !rateLimitedForSession.get() &&
            NetworkMonitor.isOnline.value

    private fun shouldPrefetchTab(tabIndex: Int, contextKey: String): Boolean =
        canContinue(contextKey) && tabIndex !in visitedTabs && activeTabRef.get() != tabIndex

    private suspend fun waitWhileInSearch(contextKey: String) {
        var steps = 0
        while (activeTabRef.get() == TAB_SEARCH && steps < SEARCH_YIELD_MAX_STEPS && canContinue(contextKey)) {
            delay(SEARCH_YIELD_STEP_MS)
            steps++
        }
    }

    private suspend fun prefetchGamesWave0(
        appCtx: Context,
        repository: AppRepository,
        contextKey: String
    ) {
        val storefront = AppleGamesTabSource.activeStorefront()
        val langCode = AppleGamesTabSource.activeLanguageCode()
        val gamesRepo = GamesFeedRepository(appCtx, repository)

        // Check existing fresh & complete disk snapshot first
        val existing = gamesRepo.loadDiskSnapshot(storefront, langCode)
        if (existing != null &&
            (existing.heroes.isNotEmpty() || existing.shelves.isNotEmpty()) &&
            gamesRepo.isSnapshotFreshAndComplete(existing)
        ) {
            warmCoilArtworks(appCtx, existing.heroes.map { it.artworkUrl })
            return
        }
        val hasCompleteStaleSnapshot = existing != null && existing.isComplete
        if (!shouldPrefetchTab(TAB_GAMES, contextKey)) return

        val gate = Semaphore(MAX_BG_PLAY_CONCURRENCY)
        val applePage = withTimeoutOrNull(10_000L) {
            gamesRepo.fetchLiveApplePage(storefront, langCode)
        } ?: return
        if (applePage.heroItems.isEmpty() && applePage.shelves.isEmpty()) return
        if (!shouldPrefetchTab(TAB_GAMES, contextKey)) return

        val topFree = gate.withPermit {
            withTimeoutOrNull(8_000L) { gamesRepo.fetchTopFreeGames(langCode) }.orEmpty()
        }
        if (!shouldPrefetchTab(TAB_GAMES, contextKey)) return
        val topPaid = gate.withPermit {
            withTimeoutOrNull(8_000L) { gamesRepo.fetchTopPaidGames(langCode) }.orEmpty()
        }
        if (!shouldPrefetchTab(TAB_GAMES, contextKey)) return

        val combinedPool = (topFree + topPaid).distinctBy { it.packageName }
        // Resolve up to 6 hero items with <=2 concurrency
        val resolvedHeroes = coroutineScope {
            applePage.heroItems.take(6).map { hero ->
                async {
                    gate.withPermit {
                        if (!shouldPrefetchTab(TAB_GAMES, contextKey)) return@withPermit null
                        withTimeoutOrNull(6_000L) {
                            gamesRepo.resolveHeroBatch(listOf(hero), combinedPool, langCode).firstOrNull()
                        }
                    }
                }
            }.awaitAll().filterNotNull()
        }
        if (!shouldPrefetchTab(TAB_GAMES, contextKey)) return

        val firstEditorialShelf = applePage.shelves.firstOrNull {
            it.kind == GamesShelfKind.LOCKUPS && it.lockups.isNotEmpty()
        }
        val firstEditorialApps = if (firstEditorialShelf != null) {
            gate.withPermit {
                withTimeoutOrNull(10_000L) {
                    gamesRepo.resolveLockupBatch(
                        lockups = firstEditorialShelf.lockups.take(8),
                        existingPool = combinedPool,
                        langCode = langCode,
                        maxItems = 8
                    )
                }.orEmpty()
            }
        } else {
            emptyList()
        }
        if (!shouldPrefetchTab(TAB_GAMES, contextKey)) return

        val resolvedShelves = ArrayList<GamesResolvedShelfRecord>()
        for (raw in applePage.shelves) {
            when {
                raw.kind == GamesShelfKind.EDITORIAL_BRICKS && raw.bricks.isNotEmpty() -> {
                    resolvedShelves += GamesResolvedShelfRecord(
                        id = raw.id, title = raw.title, subtitle = raw.subtitle,
                        contentType = raw.contentType, kind = GamesShelfKind.EDITORIAL_BRICKS,
                        state = GamesShelfLoadState.RESOLVED, bricks = raw.bricks
                    )
                }
                raw.kind == GamesShelfKind.HERO_BREAKOUT && raw.breakout != null -> {
                    resolvedShelves += GamesResolvedShelfRecord(
                        id = raw.id, title = raw.title, subtitle = raw.subtitle,
                        contentType = raw.contentType, kind = GamesShelfKind.HERO_BREAKOUT,
                        state = GamesShelfLoadState.RESOLVED, breakout = raw.breakout
                    )
                }
                raw.kind == GamesShelfKind.CATEGORY_BRICKS && raw.categoryTiles.isNotEmpty() -> {
                    resolvedShelves += GamesResolvedShelfRecord(
                        id = raw.id, title = raw.title, subtitle = raw.subtitle,
                        contentType = raw.contentType, kind = GamesShelfKind.CATEGORY_BRICKS,
                        state = GamesShelfLoadState.RESOLVED, categoryTiles = raw.categoryTiles
                    )
                }
                raw.chartType == GamesChartType.TOP_FREE && topFree.isNotEmpty() -> {
                    resolvedShelves += GamesResolvedShelfRecord(
                        id = raw.id, title = raw.title, subtitle = raw.subtitle,
                        contentType = raw.contentType, kind = GamesShelfKind.CHART,
                        chartType = GamesChartType.TOP_FREE, state = GamesShelfLoadState.RESOLVED,
                        apps = topFree
                    )
                }
                raw.chartType == GamesChartType.TOP_PAID && topPaid.isNotEmpty() -> {
                    resolvedShelves += GamesResolvedShelfRecord(
                        id = raw.id, title = raw.title, subtitle = raw.subtitle,
                        contentType = raw.contentType, kind = GamesShelfKind.CHART,
                        chartType = GamesChartType.TOP_PAID, state = GamesShelfLoadState.RESOLVED,
                        apps = topPaid
                    )
                }
                firstEditorialShelf != null && raw.id == firstEditorialShelf.id && firstEditorialApps.isNotEmpty() -> {
                    resolvedShelves += GamesResolvedShelfRecord(
                        id = raw.id, title = raw.title, subtitle = raw.subtitle,
                        contentType = raw.contentType, kind = GamesShelfKind.LOCKUPS,
                        state = GamesShelfLoadState.RESOLVED, apps = firstEditorialApps
                    )
                }
            }
        }

        if (resolvedHeroes.isNotEmpty() || resolvedShelves.isNotEmpty()) {
            warmCoilArtworks(appCtx, resolvedHeroes.map { it.artworkUrl })
            // NEVER overwrite a complete (even stale) disk snapshot with a partial Wave-0 snapshot;
            // only save partial Wave-0 when no complete snapshot exists yet (cold first launch).
            if (!hasCompleteStaleSnapshot) {
                val now = System.currentTimeMillis()
                gamesRepo.saveDiskSnapshot(
                    GamesTabDiskSnapshot(
                        storefront = storefront,
                        langCode = langCode,
                        ribbonPills = applePage.ribbonPills,
                        heroes = resolvedHeroes,
                        shelves = resolvedShelves,
                        savedAtMs = now,
                        fetchedAtMillis = now,
                        isComplete = false
                    )
                )
            }
        }
    }

    private suspend fun prefetchAppsWave0(
        appCtx: Context,
        repository: AppRepository,
        contextKey: String
    ) {
        val diskStore = AppsEditorialDiskStore(appCtx.filesDir)
        val existing = diskStore.load()
        if (existing != null && existing.heroes.isNotEmpty()) {
            val ageMs = (System.currentTimeMillis() - existing.savedAtMs).coerceAtLeast(0L)
            if (ageMs < APPS_FRESH_TTL_MS) {
                warmCoilArtworks(appCtx, existing.heroes.mapNotNull { it.artworkUrl })
                return
            }
        }
        if (!shouldPrefetchTab(TAB_APPS, contextKey)) return

        // Warm Apple Apps editorial JSON + top free Play apps + CrossMatch disk cache with <=2 concurrency
        val playRepo = repository as? PlayAppRepository ?: return
        val appleAppsSource = AppleEditorialSource(appCtx)
        val crossMatcher = CrossMatchResolver(appCtx)
        val gate = Semaphore(MAX_BG_PLAY_CONCURRENCY)

        val feed = withTimeoutOrNull(10_000L) {
            runCatching { appleAppsSource.fetchFeed(forceRefresh = false) }.getOrNull()
        } ?: return
        if (!shouldPrefetchTab(TAB_APPS, contextKey)) return

        val topFreeApps: List<AppInfo> = gate.withPermit {
            withTimeoutOrNull(8_000L) {
                runCatching { playRepo.browseFeed("apps_top_free", null).apps }.getOrDefault(emptyList())
            }.orEmpty()
        }
        if (!shouldPrefetchTab(TAB_APPS, contextKey)) return

        val topHeroCards = feed.heroes.take(6)
        if (topHeroCards.isNotEmpty()) {
            val crossMatchResult = runCatching {
                crossMatcher.resolveAll(
                    feed = feed.copy(heroes = topHeroCards, events = emptyList()),
                    existingPool = topFreeApps,
                    searchPlay = { q -> gate.withPermit { playRepo.searchPlayAppsForCrossMatch(q) } },
                    lookupPackage = { pkg -> gate.withPermit { playRepo.getPlayAppForCrossMatch(pkg) } }
                )
            }
            crossMatchResult.exceptionOrNull()?.let { err ->
                if (isRateLimitError(err)) throw err
            }
            warmCoilArtworks(appCtx, topHeroCards.map { it.artworkUrl })
        }
    }

    private suspend fun prefetchArcadeWave0(
        appCtx: Context,
        repository: AppRepository,
        contextKey: String
    ) {
        val storefront = AppleArcadeTabSource.activeStorefront()
        val langCode = AppleArcadeTabSource.activeLanguageCode()
        val arcadeRepo = ArcadeFeedRepository(appCtx, repository)

        val existing = arcadeRepo.loadTabSnapshot(storefront, langCode)
        if (existing != null &&
            (existing.heroes.isNotEmpty() || existing.shelves.isNotEmpty()) &&
            arcadeRepo.isTabSnapshotFreshAndComplete(existing)
        ) {
            warmCoilArtworks(appCtx, existing.heroes.map { it.previewArtworkUrl })
            return
        }
        val hasCompleteStaleSnapshot = existing != null && existing.isComplete
        if (!shouldPrefetchTab(TAB_ARCADE, contextKey)) return

        val gate = Semaphore(MAX_BG_PLAY_CONCURRENCY)
        val applePage = withTimeoutOrNull(10_000L) {
            arcadeRepo.fetchLiveArcadePage(storefront, langCode)
        } ?: return
        if (applePage.heroItems.isEmpty() && applePage.shelves.isEmpty()) return
        if (!shouldPrefetchTab(TAB_ARCADE, contextKey)) return

        val playPool = gate.withPermit {
            withTimeoutOrNull(8_000L) { arcadeRepo.fetchPlayArcadeGamesPool(langCode) }.orEmpty()
        }
        if (!shouldPrefetchTab(TAB_ARCADE, contextKey)) return

        val resolvedHeroes: List<ArcadeMatchedHeroRecord> = coroutineScope {
            applePage.heroItems.take(6).map { hero ->
                async {
                    gate.withPermit {
                        if (!shouldPrefetchTab(TAB_ARCADE, contextKey)) return@withPermit null
                        withTimeoutOrNull(6_000L) {
                            arcadeRepo.resolveHeroes(listOf(hero), emptyList(), playPool, langCode).firstOrNull()
                        }
                    }
                }
            }.awaitAll().filterNotNull()
        }
        if (!shouldPrefetchTab(TAB_ARCADE, contextKey)) return

        val topChartShelf = applePage.shelves.firstOrNull { it.kind == ArcadeShelfKind.VERTICAL_CHART }
        val topChartApps: List<AppInfo> = if (topChartShelf != null) {
            val matched: List<AppInfo> = gate.withPermit {
                withTimeoutOrNull(10_000L) {
                    arcadeRepo.resolveLockups(topChartShelf.lockups.take(10), playPool, langCode, maxItems = 10)
                }.orEmpty()
            }
            (matched + playPool).distinctBy { it.packageName }.take(15).mapIndexed { i, app -> app.copy(chartRank = i + 1) }
        } else {
            emptyList()
        }
        if (!shouldPrefetchTab(TAB_ARCADE, contextKey)) return

        val resolvedShelves = ArrayList<ArcadeResolvedShelfRecord>()
        for (raw in applePage.shelves) {
            when {
                raw.kind == ArcadeShelfKind.VERTICAL_CHART && topChartApps.isNotEmpty() -> {
                    resolvedShelves += ArcadeResolvedShelfRecord(
                        id = raw.id, title = raw.title, subtitle = raw.subtitle,
                        contentType = raw.contentType, kind = ArcadeShelfKind.VERTICAL_CHART,
                        state = ArcadeShelfLoadState.RESOLVED, apps = topChartApps
                    )
                }
                raw.kind == ArcadeShelfKind.CATEGORY_BRICKS && raw.categoryTiles.isNotEmpty() -> {
                    resolvedShelves += ArcadeResolvedShelfRecord(
                        id = raw.id, title = raw.title, subtitle = raw.subtitle,
                        contentType = raw.contentType, kind = ArcadeShelfKind.CATEGORY_BRICKS,
                        state = ArcadeShelfLoadState.RESOLVED, categoryTiles = raw.categoryTiles
                    )
                }
                raw.kind == ArcadeShelfKind.PERKS_BRICKS && raw.perkCards.isNotEmpty() -> {
                    resolvedShelves += ArcadeResolvedShelfRecord(
                        id = raw.id, title = raw.title, subtitle = raw.subtitle,
                        contentType = raw.contentType, kind = ArcadeShelfKind.PERKS_BRICKS,
                        state = ArcadeShelfLoadState.RESOLVED, perkCards = raw.perkCards
                    )
                }
            }
        }

        if (resolvedHeroes.isNotEmpty() || resolvedShelves.isNotEmpty()) {
            warmCoilArtworks(appCtx, resolvedHeroes.map { it.previewArtworkUrl })
            // NEVER overwrite a complete (even stale) disk snapshot with a partial Wave-0 snapshot;
            // only save partial Wave-0 when no complete snapshot exists yet (cold first launch).
            if (!hasCompleteStaleSnapshot) {
                arcadeRepo.saveTabSnapshot(
                    ArcadeTabDiskSnapshot(
                        storefront = storefront,
                        langCode = langCode,
                        ribbonPills = applePage.ribbonPills,
                        heroes = resolvedHeroes,
                        shelves = resolvedShelves,
                        footer = applePage.footer,
                        fetchedAtMillis = System.currentTimeMillis(),
                        isComplete = false
                    )
                )
            }
        }
    }

    /**
     * Enqueues ONLY static artwork image URLs (max 4 per tab) into the shared singleton
     * Coil `ImageLoader`. Strictly ignores `.m3u8`/`.mp4` video streams.
     */
    private fun warmCoilArtworks(appCtx: Context, urls: List<String>) {
        val loader = appCtx.imageLoader
        urls.asSequence()
            .map { it.trim() }
            .filter { url ->
                url.startsWith("https://", ignoreCase = true) &&
                    !url.substringBefore('?').endsWith(".m3u8", ignoreCase = true) &&
                    !url.substringBefore('?').endsWith(".mp4", ignoreCase = true)
            }
            .distinct()
            .take(MAX_COIL_IMAGES_PER_TAB)
            .forEach { url ->
                runCatching {
                    loader.enqueue(
                        ImageRequest.Builder(appCtx)
                            .data(url)
                            .size(640, 640)
                            .precision(Precision.INEXACT)
                            .build()
                    )
                }
            }
    }

    private fun isRateLimitError(t: Throwable): Boolean {
        var cur: Throwable? = t
        while (cur != null) {
            val msg = cur.message.orEmpty()
            if (msg.contains("429") ||
                msg.contains("Too Many Requests", ignoreCase = true) ||
                msg.contains("rate limit", ignoreCase = true)
            ) {
                return true
            }
            cur = cur.cause
        }
        return false
    }
}
