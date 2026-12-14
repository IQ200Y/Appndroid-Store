package com.ios27.appstore.data.repository

import android.content.Context
import android.util.Log
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.InstallState
import com.ios27.appstore.data.model.cleanDisplayName
import com.ios27.appstore.data.model.deduplicateFranchiseVariants
import com.ios27.appstore.data.model.formatAppCategoryLabel
import com.ios27.appstore.data.model.formatAppRowSubtitle
import com.ios27.appstore.data.model.formatArcadeRowSubtitle
import com.ios27.appstore.data.model.formatGameGenreLabel
import com.ios27.appstore.data.model.hasFeatureGraphic
import com.ios27.appstore.data.model.isGameOnly
import com.ios27.appstore.data.model.isGeneralArcadeEligible
import com.ios27.appstore.data.model.isNonGameAppEligible
import com.ios27.appstore.data.model.samePlayAsset
import com.ios27.appstore.data.model.showcasePopularityScore
import com.ios27.appstore.data.model.upgradePlayImageUrl
import com.ios27.appstore.data.remote.NetworkModule
import com.ios27.appstore.data.remote.apple.AppleCopySanitizer
import com.ios27.appstore.data.remote.apple.AppleEditorialFeed
import com.ios27.appstore.data.remote.apple.AppleEditorialSource
import com.ios27.appstore.data.remote.apple.AppleGamesEditorialSource
import com.ios27.appstore.data.remote.apple.AppleTodayCardItem
import com.ios27.appstore.data.remote.apple.AppleTodayCardKind
import com.ios27.appstore.data.remote.apple.AppleTodayCollectionStory
import com.ios27.appstore.data.remote.apple.AppleTodayEditorialSource
import com.ios27.appstore.data.remote.apple.AppleTodayFeed
import com.ios27.appstore.data.remote.apple.AppleTodayGenreKind
import com.ios27.appstore.data.remote.apple.AppleTodayShelfCardRaw
import com.ios27.appstore.data.remote.apple.CrossMatchResolver
import com.ios27.appstore.data.remote.apple.TodayStoryBlock
import com.ios27.appstore.data.remote.apple.TodayStoryDetail
import com.ios27.appstore.data.remote.apple.AppleTodayShelfRaw
import com.ios27.appstore.data.remote.apple.AppleTodayStoryLockup
import com.ios27.appstore.data.remote.apple.MatchedTodayCard
import com.ios27.appstore.data.remote.apple.MatchedTodayCollectionStory
import com.ios27.appstore.data.remote.apple.MatchedTodayEditorial
import com.ios27.appstore.data.remote.apple.MatchedTodayShelf
import com.ios27.appstore.data.remote.apple.MatchedTodayShelfCard
import com.ios27.appstore.data.remote.apple.PlayAppSummary
import com.ios27.appstore.data.remote.apple.TodayCrossMatchResolver
import com.ios27.appstore.data.remote.play.GooglePlayAuthManager
import com.ios27.appstore.data.settings.AppLanguageManager
import com.ios27.appstore.data.settings.RegionManager
import com.ios27.appstore.ui.components.ArtworkMediaMetrics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.time.LocalDate
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

internal data class TodayTallCardRecord(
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

internal data class TodayCompactSpotlightRecord(
    val app: AppInfo,
    val badgeLabel: String = "Featured",
    val categoryLabel: String,
    val backdropArtworkUrl: String? = null,
    val artworkBgColorArgb: Long? = null
)

internal data class TodayDreamBigRecord(
    val sectionHeading: String = "Dream Big",
    val eyebrow: String = "FROM THE EDITORS",
    val headline: String,
    val subtitle: String,
    val artworkUrl: String,
    val artworkBgColorArgb: Long? = null,
    val feedKey: String = "today_shelf:dream_big",
    val curatedApps: List<AppInfo> = emptyList()
)

internal data class TodayPlayPools(
    val popularApps: List<AppInfo> = emptyList(),
    val dreamBigApps: List<AppInfo> = emptyList(),
    val discoverArcadeApps: List<AppInfo> = emptyList(),
    val poweredByAiApps: List<AppInfo> = emptyList(),
    val essentialDailyApps: List<AppInfo> = emptyList()
) {
    fun allApps(): List<AppInfo> =
        (popularApps + dreamBigApps + discoverArcadeApps + poweredByAiApps + essentialDailyApps)
            .distinctBy { it.packageName }

    fun isPopulated(): Boolean =
        popularApps.isNotEmpty() || discoverArcadeApps.isNotEmpty() ||
            poweredByAiApps.isNotEmpty() || essentialDailyApps.isNotEmpty()
}

internal data class TodayRotationState(
    val lastRotationDate: String = "",
    val recentlyShownLeadPackageNames: List<String> = emptyList(),
    val recentlyShownEventPackageNames: List<String> = emptyList(),
    val lastSpotlightPackageName: String = ""
)

internal data class TodayMultiShelfSnapshot(
    val savedAtMs: Long = 0L,
    val shelves: List<MatchedTodayShelf> = emptyList(),
    val updatesCount: Int = 0
)

internal data class TodayTabSnapshot(
    val savedAtMs: Long = 0L,
    val savedDate: String = "",
    val matchedEditorial: MatchedTodayEditorial = MatchedTodayEditorial(),
    val leadHeroCard: TodayTallCardRecord? = null,
    val compactSpotlightCard: TodayCompactSpotlightRecord? = null,
    val popularApps: List<AppInfo> = emptyList(),
    val dreamBigStoryCard: TodayDreamBigRecord? = null,
    val todaysTopEvents: List<TodayTallCardRecord> = emptyList(),
    val discoverArcadeApps: List<AppInfo> = emptyList(),
    val poweredByAiApps: List<AppInfo> = emptyList(),
    val essentialDailyApps: List<AppInfo> = emptyList(),
    val updatesCount: Int = 0
) {
    fun hasPopulatedContent(): Boolean =
        leadHeroCard != null && todaysTopEvents.isNotEmpty()
}

/**
 * Coordinates live Apple multi-storefront `Today` scraping (merged with unused
 * `AppleEditorialSource` & `AppleGamesEditorialSource` items), unified Apps+Games
 * cross-matching, throttled Play shelf loading (`Semaphore(3)`), daily/PTR
 * anti-duplication rotation (`today_rotation_v1.json`), and instant 0ms full-tab
 * disk caching (`today_tab_snapshot_v1.json`).
 */
internal class TodayFeedRepository(
    context: Context,
    private val repository: AppRepository
) {
    private val appContext = context.applicationContext
    private val appleTodaySource = AppleTodayEditorialSource(appContext)
    private val appleAppsSource = AppleEditorialSource(appContext)
    private val appleGamesSource = AppleGamesEditorialSource(appContext)
    private val crossMatcher = TodayCrossMatchResolver(appContext)
    private val diskStore = TodayTabDiskStore(appContext.filesDir)
    private val multiShelfDiskStore = TodayMultiShelfDiskStore(appContext.filesDir)
    private val rotationStore = TodayRotationStore(appContext.filesDir)
    private val iconUrlStore = TodayIconUrlStore(appContext.filesDir)

    fun loadMultiShelfSnapshot(): TodayMultiShelfSnapshot? = multiShelfDiskStore.load()

    suspend fun saveMultiShelfSnapshot(snapshot: TodayMultiShelfSnapshot) {
        withContext(Dispatchers.IO) {
            multiShelfDiskStore.save(snapshot)
        }
    }

    fun loadDiskSnapshot(): TodayTabSnapshot? = diskStore.load()?.also { snapshot ->
        iconUrlStore.recordSnapshotIcons(snapshot)
    }

    fun invalidateDiskSnapshot() {
        diskStore.clear()
    }

    fun invalidateAllCaches() {
        diskStore.clear()
        multiShelfDiskStore.clear()
        crossMatcher.invalidateCache()
    }

    suspend fun saveDiskSnapshot(snapshot: TodayTabSnapshot) {
        withContext(Dispatchers.IO) {
            iconUrlStore.recordSnapshotIcons(snapshot)
            iconUrlStore.persistIfDirty()
            diskStore.save(snapshot)
        }
    }

    fun loadRotationState(): TodayRotationState = rotationStore.load()

    suspend fun saveRotationState(state: TodayRotationState) {
        withContext(Dispatchers.IO) {
            rotationStore.save(state)
        }
    }

    /**
     * Reads currently #1 Hero package names from `apps_editorial_resolved_v1.json`
     * and `games_tab_snapshot_v1.json` (read-only) so `Today`'s `leadHeroCard`
     * avoids repeating the active #1 Hero of `Apps` or `Games`.
     */
    fun readCrossTabLeadPackages(): Set<String> =
        CrossTabDiskReader.readLeadHeroPackages(appContext.filesDir)

    fun readCrossTabSeedApps(): List<AppInfo> =
        CrossTabDiskReader.readVerifiedPlayPool(appContext.filesDir)

    /**
     * Fetches live Apple `Today` cards directly from Apple's `/iphone/today`
     * storefronts (US primary, GB/AU/CA supplemental) without mixing 16:9
     * `/apps` or `/games` shelf banners.
     */
    suspend fun fetchCombinedAppleFeed(
        forceRefresh: Boolean,
        storefrontCode: String = AppleTodayEditorialSource.activeStorefrontCode(),
        langCode: String = AppleTodayEditorialSource.activeLanguageCode()
    ): AppleTodayFeed = withContext(Dispatchers.IO) {
        val todayFeedRef = AtomicReference(AppleTodayFeed())
        withTimeoutOrNull(APPLE_FETCH_TIMEOUT_MS) {
            try {
                appleTodaySource.fetchFeed(forceRefresh, storefrontCode, langCode).let {
                    todayFeedRef.set(it)
                }
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Keep empty fallback for caller to handle
            }
        }
        todayFeedRef.get()
    }

    suspend fun fetchResolvedStoryDetail(
        storyPageUrl: String,
        seedApps: List<AppInfo> = emptyList(),
        langCode: String = AppleTodayEditorialSource.activeLanguageCode()
    ): TodayStoryDetail? = withContext(Dispatchers.IO) {
        val raw = appleTodaySource.fetchTodayStoryDetail(storyPageUrl, langCode) ?: return@withContext null
        val lockupBlocks = raw.blocks.filterIsInstance<TodayStoryBlock.AppLockupBlock>()
        if (lockupBlocks.isEmpty()) return@withContext raw

        val allRawLockups = lockupBlocks.flatMap { it.rawLockups }
        val syntheticShelf = AppleTodayShelfRaw(
            shelfIndex = 0,
            title = "",
            subtitle = "",
            cards = listOf(
                AppleTodayShelfCardRaw(
                    kind = AppleTodayCardKind.MULTI_APP_LIST,
                    title = "Story Lockups",
                    lockups = allRawLockups
                )
            )
        )
        val matchedPool = crossMatchShelves(
            shelves = listOf(syntheticShelf),
            existingPool = seedApps,
            listCandidateLimit = allRawLockups.size.coerceAtMost(24),
            riverCandidateLimit = 0
        ).firstOrNull()?.cards?.firstOrNull()?.apps.orEmpty()

        val allAvailable = (seedApps + matchedPool).distinctBy { it.packageName }
        val resolvedBlocks = raw.blocks.mapNotNull { block ->
            if (block !is TodayStoryBlock.AppLockupBlock) {
                block
            } else {
                val matched = block.rawLockups.mapNotNull { lk ->
                    val normTitle = CrossMatchResolver.normalizeTitle(lk.appName)
                    allAvailable.firstOrNull { app ->
                        app.packageName.equals(lk.iosBundleId, ignoreCase = true) ||
                            CrossMatchResolver.normalizeTitle(app.name) == normTitle ||
                            (normTitle.length >= 4 && CrossMatchResolver.normalizeTitle(app.name).startsWith(normTitle))
                    }
                }.distinctBy { it.packageName }
                if (matched.isEmpty()) null else block.copy(apps = matched)
            }
        }
        raw.copy(blocks = resolvedBlocks)
    }

    /**
     * Cross-matches a combined [AppleTodayFeed] against Google Play for both
     * non-game Apps and Games using [TodayCrossMatchResolver] (`apple_today_crossmatch_v1.json`).
     */
    suspend fun crossMatchEditorial(
        combinedFeed: AppleTodayFeed,
        existingPool: List<AppInfo>
    ): MatchedTodayEditorial = withContext(Dispatchers.IO) {
        if (combinedFeed.cards.isEmpty() && combinedFeed.collectionStories.isEmpty()) {
            return@withContext MatchedTodayEditorial()
        }
        val playRepo = repository as? PlayAppRepository
        val mergedPool = (existingPool + readCrossTabSeedApps())
            .asSequence()
            .filter { isGameOnly(it) || isNonGameAppEligible(it) }
            .distinctBy { it.packageName }
            .map { iconUrlStore.patchOrRecord(it) }
            .toList()

        val matched = crossMatcher.resolveAll(
            feed = combinedFeed,
            existingPool = mergedPool,
            searchPlay = { query -> playRepo?.searchPlayAnyForCrossMatch(query).orEmpty() },
            lookupPackage = { pkg -> playRepo?.getPlayAnyForCrossMatch(pkg) }
        )
        enrichMatchedEditorialIcons(matched)
    }

    /**
     * Cross-matches a list of live Apple Today [AppleTodayShelfRaw] shelves in exact order
     * using [TodayCrossMatchResolver.resolveShelves] (`apple_today_crossmatch_v2.json`).
     */
    suspend fun crossMatchShelves(
        shelves: List<AppleTodayShelfRaw>,
        existingPool: List<AppInfo>,
        listCandidateLimit: Int = 10,
        riverCandidateLimit: Int = 16
    ): List<MatchedTodayShelf> = withContext(Dispatchers.IO) {
        if (shelves.isEmpty()) return@withContext emptyList()
        val playRepo = repository as? PlayAppRepository
        val mergedPool = (existingPool + readCrossTabSeedApps())
            .asSequence()
            .filter { isGameOnly(it) || isNonGameAppEligible(it) }
            .distinctBy { it.packageName }
            .map { iconUrlStore.patchOrRecord(it) }
            .toList()

        val resolved = crossMatcher.resolveShelves(
            shelves = shelves,
            existingPool = mergedPool,
            searchPlay = { query -> playRepo?.searchPlayAnyForCrossMatch(query).orEmpty() },
            lookupPackage = { pkg -> playRepo?.getPlayAnyForCrossMatch(pkg) },
            listCandidateLimit = listCandidateLimit,
            riverCandidateLimit = riverCandidateLimit
        )
        enrichMatchedShelvesIcons(resolved)
    }

    private suspend fun enrichMatchedShelvesIcons(
        shelves: List<MatchedTodayShelf>,
        timeoutMs: Long = 1_500L
    ): List<MatchedTodayShelf> = withContext(Dispatchers.IO) {
        if (shelves.isEmpty()) return@withContext shelves
        iconUrlStore.ensureLoaded()
        val allApps = shelves.flatMap { shelf ->
            shelf.cards.flatMap { card ->
                buildList {
                    card.app?.let(::add)
                    addAll(card.apps)
                }
            }
        }
        val patchedMap = enrichMissingIconUrlsMap(allApps, timeoutMs = timeoutMs)
        iconUrlStore.persistIfDirty()
        shelves.map { shelf ->
            shelf.copy(
                cards = shelf.cards.map { card ->
                    card.copy(
                        app = card.app?.let { patchedMap[it.packageName] ?: iconUrlStore.patchOrRecord(it) },
                        apps = card.apps.map { patchedMap[it.packageName] ?: iconUrlStore.patchOrRecord(it) }
                    )
                }
            )
        }
    }

    /**
     * Patches blank or un-normalized icon URLs from the persistent memory+disk
     * `packageName -> iconUrl` cache at 0ms, and batch-resolves any still-missing
     * icon URLs in parallel before UI emission.
     */
    suspend fun enrichMatchedEditorialIcons(
        matched: MatchedTodayEditorial,
        timeoutMs: Long = 1_500L
    ): MatchedTodayEditorial = withContext(Dispatchers.IO) {
        if (matched.cards.isEmpty() && matched.collectionStories.isEmpty()) return@withContext matched
        iconUrlStore.ensureLoaded()

        val allApps = matched.cards.map { it.playApp } +
            matched.collectionStories.flatMap { it.matchedApps }
        val patchedMap = enrichMissingIconUrlsMap(allApps, timeoutMs = timeoutMs)

        val updatedCards = matched.cards.map { card ->
            val updated = patchedMap[card.playApp.packageName] ?: iconUrlStore.patchOrRecord(card.playApp)
            if (updated !== card.playApp) card.copy(playApp = updated) else card
        }
        val updatedStories = matched.collectionStories.map { story ->
            if (story.matchedApps.isEmpty()) story
            else story.copy(
                matchedApps = story.matchedApps.map { app ->
                    patchedMap[app.packageName] ?: iconUrlStore.patchOrRecord(app)
                }
            )
        }
        iconUrlStore.persistIfDirty()
        MatchedTodayEditorial(cards = updatedCards, collectionStories = updatedStories)
    }

    suspend fun enrichPlayPoolsIcons(
        pools: TodayPlayPools,
        timeoutMs: Long = 1_200L
    ): TodayPlayPools = withContext(Dispatchers.IO) {
        if (!pools.isPopulated()) return@withContext pools
        iconUrlStore.ensureLoaded()
        val patchedMap = enrichMissingIconUrlsMap(pools.allApps(), timeoutMs = timeoutMs)
        fun patchList(list: List<AppInfo>): List<AppInfo> =
            list.map { patchedMap[it.packageName] ?: iconUrlStore.patchOrRecord(it) }
        iconUrlStore.persistIfDirty()
        TodayPlayPools(
            popularApps = patchList(pools.popularApps),
            dreamBigApps = patchList(pools.dreamBigApps),
            discoverArcadeApps = patchList(pools.discoverArcadeApps),
            poweredByAiApps = patchList(pools.poweredByAiApps),
            essentialDailyApps = patchList(pools.essentialDailyApps)
        )
    }

    private suspend fun enrichMissingIconUrlsMap(
        apps: List<AppInfo>,
        timeoutMs: Long
    ): Map<String, AppInfo> {
        if (apps.isEmpty()) return emptyMap()
        val result = HashMap<String, AppInfo>(apps.size)
        val missingPkgs = ArrayList<String>()
        for (app in apps) {
            val patched = iconUrlStore.patchOrRecord(app)
            result[app.packageName] = patched
            if (patched.iconUrl.isNullOrBlank()) {
                missingPkgs += patched.packageName
            }
        }
        val distinctMissing = missingPkgs.distinct()
        val playRepo = repository as? PlayAppRepository
        if (distinctMissing.isNotEmpty() && playRepo != null) {
            val gate = Semaphore(4)
            val fetchedMap = withTimeoutOrNull(timeoutMs) {
                coroutineScope {
                    val batchD = async {
                        runCatching { playRepo.fetchMetadataBatch(distinctMissing.take(16)) }
                            .getOrDefault(emptyMap())
                    }
                    val lookupExtras = if (distinctMissing.size <= 6) {
                        distinctMissing.map { pkg ->
                            async {
                                gate.withPermit {
                                    pkg to runCatching { playRepo.getPlayAnyForCrossMatch(pkg) }.getOrNull()
                                }
                            }
                        }.awaitAll().mapNotNull { (pkg, app) -> app?.let { pkg to it } }.toMap()
                    } else {
                        emptyMap()
                    }
                    batchD.await() + lookupExtras
                }
            }.orEmpty()

            fetchedMap.forEach { (pkg, enrichedApp) ->
                val normalized = iconUrlStore.patchOrRecord(enrichedApp)
                if (!normalized.iconUrl.isNullOrBlank()) {
                    val base = result[pkg]
                    result[pkg] = if (base != null && base.iconUrl.isNullOrBlank()) {
                        base.copy(iconUrl = normalized.iconUrl)
                    } else {
                        normalized
                    }
                }
            }
        }
        return result
    }

    suspend fun fetchAndCrossMatchEditorial(
        forceRefresh: Boolean,
        existingPool: List<AppInfo>
    ): MatchedTodayEditorial = withContext(Dispatchers.IO) {
        val combinedFeed = fetchCombinedAppleFeed(forceRefresh)
        crossMatchEditorial(combinedFeed, existingPool)
    }

    /**
     * Fetches the 3 fast single-RPC Play charts (`top_free`, `arcade`, `top_grossing_games`)
     * for instant ~1-2s cold Phase 1 rendering before heavyweight composite shelves run.
     */
    suspend fun fetchFastPrimaryPools(): TodayPlayPools = withContext(Dispatchers.IO) {
        coroutineScope {
            val topFreeD = async { safeAppFeed("top_free") }
            val arcadeD = async { safeGameFeed("arcade") }
            val grossingD = async { safeGameFeed("top_grossing_games") }

            val topFree = topFreeD.await()
            val arcade = arcadeD.await()
            val grossing = grossingD.await()
            TodayPlayPools(
                popularApps = topFree,
                discoverArcadeApps = deduplicateFranchiseVariants(
                    (arcade + grossing).filter { isGeneralArcadeEligible(it) && !it.iconUrl.isNullOrBlank() }
                        .distinctBy { it.packageName }
                )
            )
        }
    }

    /**
     * Fast-path artwork resolution capped to <= 900ms for Phase 1 cold cards: prefers direct
     * `featureGraphicUrl`, falls back to existing screenshots / up to 4 metadata lookups.
     */
    suspend fun resolveFastArtworkMap(
        candidates: List<AppInfo>,
        maxCandidates: Int = 10
    ): Map<String, String> = withContext(Dispatchers.IO) {
        val distinct = candidates
            .filter { !it.iconUrl.isNullOrBlank() && (isGameOnly(it) || isNonGameAppEligible(it)) }
            .distinctBy { it.packageName }
            .take(maxCandidates)
        if (distinct.isEmpty()) return@withContext emptyMap()

        val result = HashMap<String, String>(distinct.size)
        val needMeta = ArrayList<String>()
        val needProbe = ArrayList<AppInfo>()
        for (app in distinct) {
            val directFg = (app.featureGraphicUrl ?: app.featuredImageUrl)
                ?.trim()
                ?.takeIf { it.isNotBlank() && !samePlayAsset(it, app.iconUrl) }
            if (directFg != null) {
                result[app.packageName] = directFg
            } else if (app.screenshots.any { it.isNotBlank() && !samePlayAsset(it, app.iconUrl) }) {
                needProbe += app
            } else {
                needMeta += app.packageName
            }
        }

        if (result.size >= 6) return@withContext result

        val playRepo = repository as? PlayAppRepository
        if (needProbe.size < 4 && needMeta.isNotEmpty() && playRepo != null) {
            val quickEnriched = withTimeoutOrNull(900L) {
                runCatching { playRepo.fetchMetadataBatch(needMeta.take(4)) }.getOrDefault(emptyMap())
            }.orEmpty()
            for ((pkg, app) in quickEnriched) {
                val fg = (app.featureGraphicUrl ?: app.featuredImageUrl)
                    ?.trim()
                    ?.takeIf { it.isNotBlank() && !samePlayAsset(it, app.iconUrl) }
                if (fg != null) {
                    result[pkg] = fg
                } else if (app.screenshots.any { it.isNotBlank() && !samePlayAsset(it, app.iconUrl) }) {
                    needProbe += app
                }
            }
        }

        if (result.size < 6 && needProbe.isNotEmpty()) {
            val probeList = needProbe.distinctBy { it.packageName }.take(6)
            val probed = withTimeoutOrNull(900L) {
                coroutineScope {
                    probeList.map { app ->
                        async {
                            val art = runCatching {
                                ArtworkMediaMetrics.verifyCleanEditorialArt(appContext, app)?.url
                            }.getOrNull()
                            app.packageName to art
                        }
                    }.awaitAll()
                }
            }.orEmpty()
            probed.forEach { (pkg, url) ->
                if (!url.isNullOrBlank()) result[pkg] = url
            }
        }
        result
    }

    /**
     * Fetches Play pools for `Try These Popular Apps`, `Dream Big`, and the 3 bottom
     * discovery shelves (`Discover Arcade`, `Powered by AI`, `Essential Daily Picks`)
     * throttled strictly via `Semaphore(3)`.
     */
    suspend fun fetchPlayPools(forceRefresh: Boolean): TodayPlayPools = withContext(Dispatchers.IO) {
        val gate = Semaphore(MAX_CONCURRENT_PLAY_SHELVES)
        val playRepo = repository as? PlayAppRepository
        coroutineScope {
            val popularPinnedD = async {
                if (playRepo != null) {
                    gate.withPermit {
                        runCatching { playRepo.fetchMetadataBatch(POPULAR_TRENDING_PACKAGES).values.toList() }
                            .getOrDefault(emptyList())
                            .filter { isNonGameAppEligible(it) && !it.iconUrl.isNullOrBlank() }
                    }
                } else emptyList()
            }
            val topFreeD = async { gate.withPermit { safeAppFeed("top_free") } }
            val arcadeD = async { gate.withPermit { safeGameFeed("today_shelf:discover_arcade") } }
            val aiD = async { gate.withPermit { safeAppFeed("today_shelf:powered_by_ai") } }
            val essentialD = async { gate.withPermit { safeAppFeed("today_shelf:essential_daily") } }
            val dreamBigD = async { gate.withPermit { safeAppFeed("today_shelf:dream_big") } }

            val pinnedPopular = popularPinnedD.await()
            val orderedPinned = POPULAR_TRENDING_PACKAGES.mapNotNull { pkg ->
                pinnedPopular.firstOrNull { it.packageName == pkg }
            }
            val topFree = topFreeD.await()
            val popular = deduplicateFranchiseVariants(
                (orderedPinned + topFree).filter { isNonGameAppEligible(it) && !it.iconUrl.isNullOrBlank() }
                    .distinctBy { it.packageName }
            )

            TodayPlayPools(
                popularApps = popular,
                dreamBigApps = dreamBigD.await(),
                discoverArcadeApps = arcadeD.await(),
                poweredByAiApps = aiD.await(),
                essentialDailyApps = essentialD.await()
            )
        }
    }

    /**
     * Resolves verified landscape Play Store artwork (`featureGraphicUrl` or verified
     * `1.45..2.15` landscape screenshots — never `iconUrl`) for spotlight backdrops
     * and offline/6s-timeout fallback tall cards.
     */
    suspend fun resolvePlayArtworkMap(
        candidates: List<AppInfo>,
        maxEnrich: Int = 14
    ): Map<String, String> = withContext(Dispatchers.IO) {
        val distinct = candidates
            .filter { !it.iconUrl.isNullOrBlank() && (isGameOnly(it) || isNonGameAppEligible(it)) }
            .distinctBy { it.packageName }
            .take(maxEnrich)
        if (distinct.isEmpty()) return@withContext emptyMap()

        val result = HashMap<String, String>(distinct.size)
        val needMeta = ArrayList<String>()
        for (app in distinct) {
            val directFg = (app.featureGraphicUrl ?: app.featuredImageUrl)
                ?.trim()
                ?.takeIf { it.isNotBlank() && !samePlayAsset(it, app.iconUrl) }
            if (directFg != null) {
                result[app.packageName] = directFg
            } else {
                needMeta += app.packageName
            }
        }

        val playRepo = repository as? PlayAppRepository
        val enriched = if (needMeta.isNotEmpty() && playRepo != null) {
            runCatching { playRepo.fetchMetadataBatch(needMeta) }.getOrDefault(emptyMap())
        } else {
            emptyMap()
        }

        val remainingProbe = ArrayList<AppInfo>()
        for (pkg in needMeta) {
            val app = enriched[pkg] ?: distinct.firstOrNull { it.packageName == pkg } ?: continue
            val fg = (app.featureGraphicUrl ?: app.featuredImageUrl)
                ?.trim()
                ?.takeIf { it.isNotBlank() && !samePlayAsset(it, app.iconUrl) }
            if (fg != null) {
                result[pkg] = fg
            } else if (app.screenshots.isNotEmpty()) {
                remainingProbe += app
            }
        }

        if (remainingProbe.isNotEmpty()) {
            val probed = coroutineScope {
                remainingProbe.take(8).map { app ->
                    async(Dispatchers.IO) {
                        val art = runCatching {
                            ArtworkMediaMetrics.verifyCleanEditorialArt(appContext, app)?.url
                        }.getOrNull()
                        app.packageName to art
                    }
                }.awaitAll()
            }
            probed.forEach { (pkg, url) ->
                if (!url.isNullOrBlank()) result[pkg] = url
            }
        }
        result
    }

    suspend fun fetchAvailableUpdatesCount(): Int = withContext(Dispatchers.IO) {
        runCatching { repository.getAvailableUpdates().size }.getOrDefault(0)
    }

    private suspend fun safeAppFeed(feedKey: String): List<AppInfo> {
        val raw = runCatching { repository.browseFeed(feedKey).apps }.getOrDefault(emptyList())
        return withContext(Dispatchers.Default) {
            deduplicateFranchiseVariants(
                raw.asSequence()
                    .map { iconUrlStore.patchOrRecord(it) }
                    .filter { isNonGameAppEligible(it) && !it.iconUrl.isNullOrBlank() }
                    .distinctBy { it.packageName }
                    .toList()
            )
        }
    }

    private suspend fun safeGameFeed(feedKey: String): List<AppInfo> {
        val raw = runCatching { repository.browseFeed(feedKey).apps }.getOrDefault(emptyList())
        return withContext(Dispatchers.Default) {
            deduplicateFranchiseVariants(
                raw.asSequence()
                    .map { iconUrlStore.patchOrRecord(it) }
                    .filter { isGeneralArcadeEligible(it) && !it.iconUrl.isNullOrBlank() }
                    .distinctBy { it.packageName }
                    .toList()
            )
        }
    }

    private fun AppleEditorialFeed.isPopulated(): Boolean =
        heroes.isNotEmpty() || events.isNotEmpty()

    companion object {
        private const val MAX_CONCURRENT_PLAY_SHELVES = 3
        private const val APPLE_FETCH_TIMEOUT_MS = 20_000L

        private val POPULAR_TRENDING_PACKAGES = listOf(
            "com.openai.chatgpt",
            "com.zhiliaoapp.musically",
            "com.snapchat.android",
            "com.google.android.apps.bard",
            "com.lemon.lvoverseas",
            "com.whatsapp",
            "com.instagram.android",
            "com.spotify.music",
            "com.google.android.youtube",
            "org.telegram.messenger"
        )
    }
}

/**
 * Pure off-main curator implementing:
 * - Multi-storefront Apple + Apps + Games editorial pooling & fallback Play tall cards
 * - Cross-tab anti-duplication (avoiding Apps #1 and Games #1 as `leadHeroCard`)
 * - Ring-buffer daily & PTR rotation (`today_rotation_v1.json`)
 * - Balanced Games + Apps mix for `Today's Top Events` (8-10 cards)
 * - `Dream Big` pure visual story card + `Compact Spotlight` + `Try These Popular Apps` (5 apps)
 * - 3 deduplicated bottom discovery shelves (9-12 items each)
 * - Final `AppleCopySanitizer` pass on all visible editorial strings
 */
internal object TodayFeedCurator {

    internal data class CuratedTodayResult(
        val snapshot: TodayTabSnapshot,
        val nextRotationState: TodayRotationState
    )

    private fun isCardEligibleForAndroidToday(item: MatchedTodayCard): Boolean {
        if (item.apple.artworkUrl.isBlank()) return false
        if (AppleCopySanitizer.isAppleHardwareOrArcadeExclusive(
                texts = arrayOf(
                    item.apple.appName,
                    item.apple.developerName,
                    item.apple.statusLabel,
                    item.apple.eyebrow,
                    item.apple.headline,
                    item.apple.subtitle
                )
            )
        ) {
            return false
        }
        if (AppleCopySanitizer.isKnownIosOrConsoleExclusiveTitle(
                isGameHint = item.apple.isGameHint,
                item.apple.appName,
                item.apple.headline,
                item.apple.subtitle
            )
        ) {
            return false
        }
        return TodayCrossMatchResolver.isVerifiedTodayCandidate(
            appleTitle = item.apple.appName,
            appleDeveloper = item.apple.developerName,
            iosBundleId = item.apple.iosBundleId,
            isGameHint = item.apple.isGameHint,
            genreKind = item.apple.explicitGenreKind,
            candidate = item.playApp
        )
    }

    private fun sanitizeAndFilterCollectionStory(
        item: MatchedTodayCollectionStory
    ): MatchedTodayCollectionStory? {
        val story = item.story
        if (story.artworkUrl.isBlank() || story.headline.isBlank()) return null
        if (story.lockups.size < 2 || item.matchedApps.isEmpty()) return null
        if (AppleCopySanitizer.isAppleHardwareOrArcadeExclusive(
                texts = arrayOf(story.eyebrow, story.headline, story.subtitle)
            ) || AppleCopySanitizer.isKnownIosOrConsoleExclusiveTitle(
                story.eyebrow, story.headline, story.subtitle, story.artworkUrl
            )
        ) {
            return null
        }

        val leadLockup = story.lockups.first()
        if (AppleCopySanitizer.isAppleHardwareOrArcadeExclusive(
                texts = arrayOf(leadLockup.appName, leadLockup.developerName)
            ) || AppleCopySanitizer.isKnownIosOrConsoleExclusiveTitle(
                isGameHint = leadLockup.isGameHint,
                leadLockup.appName
            )
        ) {
            return null
        }

        val hasVerifiedLead = item.matchedApps.any { app ->
            !app.iconUrl.isNullOrBlank() &&
                TodayCrossMatchResolver.isVerifiedTodayCandidate(
                    appleTitle = leadLockup.appName,
                    appleDeveloper = leadLockup.developerName,
                    iosBundleId = leadLockup.iosBundleId,
                    isGameHint = leadLockup.isGameHint,
                    genreKind = leadLockup.explicitGenreKind,
                    candidate = app
                )
        }
        if (!hasVerifiedLead) return null

        val verifiedApps = deduplicateFranchiseVariants(
            item.matchedApps
                .asSequence()
                .filter { app ->
                    !app.iconUrl.isNullOrBlank() &&
                        story.lockups.any { lk ->
                            !AppleCopySanitizer.isAppleHardwareOrArcadeExclusive(
                                texts = arrayOf(lk.appName, lk.developerName)
                            ) && !AppleCopySanitizer.isKnownIosOrConsoleExclusiveTitle(
                                isGameHint = lk.isGameHint,
                                lk.appName
                            ) && TodayCrossMatchResolver.isVerifiedTodayCandidate(
                                appleTitle = lk.appName,
                                appleDeveloper = lk.developerName,
                                iosBundleId = lk.iosBundleId,
                                isGameHint = lk.isGameHint,
                                genreKind = lk.explicitGenreKind,
                                candidate = app
                            )
                        }
                }
                .distinctBy { it.packageName }
                .toList()
        )
        if (verifiedApps.size < 2) return null

        return item.copy(matchedApps = verifiedApps)
    }

    fun mergeMatchedPools(
        fresh: MatchedTodayEditorial,
        existing: MatchedTodayEditorial
    ): MatchedTodayEditorial {
        val mergedCards = ArrayList<MatchedTodayCard>()
        val idxByPkg = HashMap<String, Int>()
        for (item in (fresh.cards + existing.cards)) {
            if (!isCardEligibleForAndroidToday(item)) continue
            val pkg = item.playApp.packageName
            val prevIdx = idxByPkg[pkg]
            if (prevIdx == null) {
                idxByPkg[pkg] = mergedCards.size
                mergedCards += item
            } else {
                val prevHappening = mergedCards[prevIdx].apple.statusLabel.contains("HAPPENING", ignoreCase = true)
                val nextHappening = item.apple.statusLabel.contains("HAPPENING", ignoreCase = true)
                if (!prevHappening && nextHappening) {
                    mergedCards[prevIdx] = item
                }
            }
        }

        val mergedStories = ArrayList<MatchedTodayCollectionStory>()
        val seenStoryKeys = HashSet<String>()
        for (rawItem in (fresh.collectionStories + existing.collectionStories)) {
            val cleanItem = sanitizeAndFilterCollectionStory(rawItem) ?: continue
            val key = cleanItem.story.headline.trim().lowercase(Locale.US)
            if (seenStoryKeys.add(key)) {
                mergedStories += cleanItem
            }
        }

        return MatchedTodayEditorial(
            cards = mergedCards,
            collectionStories = mergedStories
        )
    }

    fun curate(
        playPools: TodayPlayPools,
        localCatalog: List<AppInfo>,
        matchedPool: MatchedTodayEditorial,
        playArtworkMap: Map<String, String>,
        rotationState: TodayRotationState,
        crossTabLeadExcludes: Set<String>,
        currentLeadPkg: String?,
        currentLeadIsApple: Boolean,
        currentSpotlightPkg: String?,
        currentEventPkgs: List<String> = emptyList(),
        currentEventsAreApple: Boolean = false,
        shouldRotate: Boolean,
        todayDate: String,
        daySeed: Long,
        updatesCount: Int
    ): CuratedTodayResult {
        val sanitizedMatchedPool = MatchedTodayEditorial(
            cards = matchedPool.cards.filter(::isCardEligibleForAndroidToday),
            collectionStories = matchedPool.collectionStories.mapNotNull(::sanitizeAndFilterCollectionStory)
        )
        val appleCards = sanitizedMatchedPool.cards
            .asSequence()
            .distinctBy { it.playApp.packageName }
            .map { matched ->
                val isGame = isGameOnly(matched.playApp)
                val rawStatus = AppleCopySanitizer.sanitizeAppleCopy(matched.apple.statusLabel)
                    .ifBlank { if (matched.apple.isEvent) "HAPPENING NOW" else "FEATURED" }
                val rawEyebrow = AppleCopySanitizer.sanitizeAppleCopy(matched.apple.eyebrow)
                    .ifBlank { if (isGame) "GAME SPOTLIGHT" else "APP SPOTLIGHT" }
                val finalEyebrow = if (rawEyebrow.equals(rawStatus, ignoreCase = true)) {
                    if (matched.apple.isEvent) "LIVE EVENT" else if (isGame) "GAME SPOTLIGHT" else "APP SPOTLIGHT"
                } else {
                    rawEyebrow
                }
                val fallbackSubtitle = if (isGame) {
                    formatGameGenreLabel(matched.playApp.category)
                } else {
                    formatAppRowSubtitle(matched.playApp)
                }
                TodayTallCardRecord(
                    id = "apple-${matched.playApp.packageName}",
                    app = matched.playApp,
                    statusLabel = rawStatus,
                    eyebrow = finalEyebrow,
                    headline = AppleCopySanitizer.sanitizeAppleCopy(matched.apple.headline)
                        .ifBlank { cleanDisplayName(matched.playApp.name) },
                    subtitle = AppleCopySanitizer.sanitizeAppleCopy(matched.apple.subtitle)
                        .ifBlank { fallbackSubtitle },
                    artworkUrl = matched.apple.artworkUrl.trim(),
                    artworkBgColorArgb = matched.apple.artworkBgColorArgb,
                    isAppleEditorial = true
                )
            }
            .toList()

        val localPlayFallbackPool = deduplicateFranchiseVariants(
            (playPools.popularApps + playPools.dreamBigApps + playPools.discoverArcadeApps +
                playPools.poweredByAiApps + playPools.essentialDailyApps +
                localCatalog.filter { isGameOnly(it) || isNonGameAppEligible(it) }
                    .sortedByDescending { showcasePopularityScore(it) })
                .filter { !it.iconUrl.isNullOrBlank() && (isGameOnly(it) || isNonGameAppEligible(it)) }
                .distinctBy { it.packageName }
        )

        // Strictly real Apple Today editorial cards only (zero Google Play featureGraphic backfill).
        val tallPool = appleCards
            .filter { it.isAppleEditorial && it.artworkUrl.isNotBlank() }
            .distinctBy { it.app.packageName }

        // 1. Lead Hero Card (with cross-tab #1 exclusion + daily/PTR ring-buffer rotation)
        val leadHeroCard = selectLeadHeroCard(
            appleCards = appleCards,
            tallPool = tallPool,
            crossTabLeadExcludes = crossTabLeadExcludes,
            recentLeadHistory = rotationState.recentlyShownLeadPackageNames,
            currentLeadPkg = currentLeadPkg,
            currentLeadIsApple = currentLeadIsApple,
            shouldRotate = shouldRotate,
            daySeed = daySeed
        )
        val leadPkg = leadHeroCard?.app?.packageName

        // 2. Top Events (8-10 tall cards, mixed Games & Apps, rotated unseen first on new day/PTR)
        val eventCandidatePool = tallPool.filterNot { it.app.packageName == leadPkg }

        // 3. Icon-only spotlight card cleanly omitted (never replaced with Play screenshot fallbacks)
        val compactSpotlightCard: TodayCompactSpotlightRecord? = null
        val spotlightPkg: String? = null

        val todaysTopEvents = selectTopEvents(
            candidates = eventCandidatePool.filterNot { it.app.packageName == spotlightPkg },
            recentEventHistory = rotationState.recentlyShownEventPackageNames,
            currentEventPkgs = currentEventPkgs,
            currentEventsAreApple = currentEventsAreApple,
            shouldRotate = shouldRotate,
            daySeed = daySeed
        )

        // 4. Try These Popular Apps (5 live top trending Android apps)
        val excludedPopularPkgs = setOfNotNull(leadPkg, spotlightPkg)
        val popularEligible = deduplicateFranchiseVariants(
            (playPools.popularApps + playPools.essentialDailyApps + localPlayFallbackPool)
                .filter { isNonGameAppEligible(it) && !it.iconUrl.isNullOrBlank() }
                .distinctBy { it.packageName }
        )
        val popularPreferred = popularEligible.filterNot { it.packageName in excludedPopularPkgs }
        val rawPopularApps = (if (popularPreferred.size >= 5) popularPreferred else popularEligible)
            .take(5)
        val popularApps = if (rawPopularApps.size >= 2) rawPopularApps else emptyList()

        // 5. Dream Big Pure Visual Editorial Story Card (verified Android lead + >= 2 verified Android apps)
        val dreamBigStoryCard = buildDreamBigStory(
            collectionStories = sanitizedMatchedPool.collectionStories,
            shouldRotate = shouldRotate,
            daySeed = daySeed
        )

        // 6. Bottom 3-row Discovery Shelves (9-12 items each, cross-shelf deduplicated)
        val discoverArcadeApps = deduplicateFranchiseVariants(
            (playPools.discoverArcadeApps + localPlayFallbackPool.filter { isGeneralArcadeEligible(it) })
                .filter { isGeneralArcadeEligible(it) && !it.iconUrl.isNullOrBlank() }
                .distinctBy { it.packageName }
        ).take(12)

        val popularPkgSet = popularApps.mapTo(HashSet()) { it.packageName }
        val aiPool = deduplicateFranchiseVariants(
            (playPools.poweredByAiApps + localPlayFallbackPool.filter { isNonGameAppEligible(it) })
                .filter { isNonGameAppEligible(it) && !it.iconUrl.isNullOrBlank() }
                .distinctBy { it.packageName }
        )
        val aiPreferred = aiPool.filterNot { it.packageName in popularPkgSet }
        val poweredByAiApps = (if (aiPreferred.size >= 9) aiPreferred else aiPool).take(12)

        val aiPkgSet = poweredByAiApps.mapTo(HashSet()) { it.packageName }
        val essentialPool = deduplicateFranchiseVariants(
            (playPools.essentialDailyApps + playPools.dreamBigApps + localPlayFallbackPool.filter { isNonGameAppEligible(it) })
                .filter { isNonGameAppEligible(it) && !it.iconUrl.isNullOrBlank() }
                .distinctBy { it.packageName }
        )
        val essentialTier1 = essentialPool.filterNot { it.packageName in aiPkgSet || it.packageName in popularPkgSet }
        val essentialTier2 = essentialPool.filterNot { it.packageName in aiPkgSet }
        val essentialDailyApps = when {
            essentialTier1.size >= 9 -> essentialTier1
            essentialTier2.size >= 9 -> essentialTier2
            else -> essentialPool
        }.take(12)

        // Final sanitizer sweep on every visible editorial card
        val sanitizedLead = leadHeroCard?.let(::sanitizeTallRecord)
        val sanitizedEvents = todaysTopEvents.mapIndexed { idx, rec ->
            sanitizeTallRecord(rec).copy(id = "event-${rec.app.packageName}-$idx")
        }
        val sanitizedDreamBig = dreamBigStoryCard?.let { db ->
            db.copy(
                sectionHeading = AppleCopySanitizer.sanitizeAppleCopy(db.sectionHeading).ifBlank { "Dream Big" },
                eyebrow = AppleCopySanitizer.sanitizeAppleCopy(db.eyebrow).ifBlank { "FROM THE EDITORS" },
                headline = AppleCopySanitizer.sanitizeAppleCopy(db.headline),
                subtitle = AppleCopySanitizer.sanitizeAppleCopy(db.subtitle)
            )
        }

        val nextLeadHistory = if (sanitizedLead != null) {
            if (shouldRotate || rotationState.recentlyShownLeadPackageNames.isEmpty()) {
                appendRingBuffer(
                    existing = rotationState.recentlyShownLeadPackageNames,
                    newItem = sanitizedLead.app.packageName,
                    maxSize = LEAD_RING_BUFFER_MAX
                )
            } else {
                rotationState.recentlyShownLeadPackageNames
            }
        } else {
            rotationState.recentlyShownLeadPackageNames
        }

        val eventBatchPkgs = sanitizedEvents.map { it.app.packageName }
        val nextEventHistory = if (eventBatchPkgs.isNotEmpty()) {
            if (shouldRotate || rotationState.recentlyShownEventPackageNames.isEmpty()) {
                val prevSet = rotationState.recentlyShownEventPackageNames.toSet()
                val remainingUnshown = eventCandidatePool.count { it.app.packageName !in prevSet }
                if (remainingUnshown < minOf(4, eventCandidatePool.size)) {
                    eventBatchPkgs.takeLast(EVENT_RING_BUFFER_MAX)
                } else {
                    (rotationState.recentlyShownEventPackageNames + eventBatchPkgs)
                        .distinct()
                        .takeLast(EVENT_RING_BUFFER_MAX)
                }
            } else {
                rotationState.recentlyShownEventPackageNames
            }
        } else {
            rotationState.recentlyShownEventPackageNames
        }

        val nextRotationState = TodayRotationState(
            lastRotationDate = todayDate,
            recentlyShownLeadPackageNames = nextLeadHistory,
            recentlyShownEventPackageNames = nextEventHistory,
            lastSpotlightPackageName = compactSpotlightCard?.app?.packageName ?: rotationState.lastSpotlightPackageName
        )

        val snapshot = TodayTabSnapshot(
            savedAtMs = System.currentTimeMillis(),
            savedDate = todayDate,
            matchedEditorial = sanitizedMatchedPool,
            leadHeroCard = sanitizedLead,
            compactSpotlightCard = compactSpotlightCard,
            popularApps = popularApps,
            dreamBigStoryCard = sanitizedDreamBig,
            todaysTopEvents = sanitizedEvents,
            discoverArcadeApps = discoverArcadeApps,
            poweredByAiApps = poweredByAiApps,
            essentialDailyApps = essentialDailyApps,
            updatesCount = updatesCount
        )

        return CuratedTodayResult(snapshot = snapshot, nextRotationState = nextRotationState)
    }

    private fun selectLeadHeroCard(
        appleCards: List<TodayTallCardRecord>,
        tallPool: List<TodayTallCardRecord>,
        crossTabLeadExcludes: Set<String>,
        recentLeadHistory: List<String>,
        currentLeadPkg: String?,
        currentLeadIsApple: Boolean,
        shouldRotate: Boolean,
        daySeed: Long
    ): TodayTallCardRecord? {
        if (tallPool.isEmpty()) return null
        val preferredPool = appleCards.ifEmpty { tallPool }

        // Keep active same-day Apple lead card stable across background SWR unless it now collides with Apps/Games #1.
        if (!shouldRotate && currentLeadPkg != null && currentLeadPkg !in crossTabLeadExcludes) {
            if (!currentLeadIsApple && appleCards.isNotEmpty()) {
                // Upgrade from Play fallback to live Apple editorial immediately!
            } else {
                preferredPool.firstOrNull { it.app.packageName == currentLeadPkg }?.let { return it }
            }
        }

        val nonCrossTab = preferredPool.filterNot { it.app.packageName in crossTabLeadExcludes }
            .ifEmpty { tallPool.filterNot { it.app.packageName in crossTabLeadExcludes } }
            .ifEmpty { preferredPool }

        val recentSet = recentLeadHistory.toSet()
        val unseen = nonCrossTab.filterNot { it.app.packageName in recentSet }
        if (unseen.isNotEmpty()) {
            val shifted = unseen.rotateByDay(daySeed)
            val avoidCurrent = shifted.firstOrNull { it.app.packageName != currentLeadPkg }
            return avoidCurrent ?: shifted.first()
        }

        // Ring buffer saturated: pick the least-recently-shown candidate (oldest in ring buffer), never immediate repeat.
        val rankInHistory = recentLeadHistory.withIndex().associate { it.value to it.index }
        val candidates = nonCrossTab.filterNot { it.app.packageName == currentLeadPkg }.ifEmpty { nonCrossTab }
        return candidates.minByOrNull { rankInHistory[it.app.packageName] ?: -1 }
    }

    private fun selectTopEvents(
        candidates: List<TodayTallCardRecord>,
        recentEventHistory: List<String>,
        currentEventPkgs: List<String>,
        currentEventsAreApple: Boolean,
        shouldRotate: Boolean,
        daySeed: Long
    ): List<TodayTallCardRecord> {
        if (candidates.isEmpty()) return emptyList()
        val distinct = candidates.distinctBy { it.app.packageName }
        val (applePoolRaw, fallbackPoolRaw) = distinct.partition { it.isAppleEditorial }

        // Keep same-day event order pinned during silent SWR unless upgrading from Play fallback to Apple.
        if (!shouldRotate && currentEventPkgs.isNotEmpty() && (currentEventsAreApple || applePoolRaw.isEmpty())) {
            val byPkg = distinct.associateBy { it.app.packageName }
            val pinned = currentEventPkgs.mapNotNull { byPkg[it] }
            if (pinned.size >= minOf(8, distinct.size)) {
                val pinnedSet = pinned.mapTo(HashSet()) { it.app.packageName }
                val remainder = (applePoolRaw + fallbackPoolRaw).filterNot { it.app.packageName in pinnedSet }
                return (pinned + remainder).distinctBy { it.app.packageName }.take(10)
            }
        }

        fun orderAndBalance(pool: List<TodayTallCardRecord>): List<TodayTallCardRecord> {
            if (pool.isEmpty()) return emptyList()
            val shifted = pool.rotateByDay(daySeed)
            val recentSet = recentEventHistory.toSet()
            val ordered = if (shouldRotate && recentSet.isNotEmpty()) {
                val unseen = shifted.filterNot { it.app.packageName in recentSet }
                val seen = shifted.filter { it.app.packageName in recentSet }
                unseen + seen
            } else {
                shifted
            }
            val (eventStyled, otherStyled) = ordered.partition { card ->
                val st = card.statusLabel.uppercase(Locale.US)
                st.contains("HAPPENING") || st.contains("AVAILABLE") ||
                    st.contains("UPDATE") || st.contains("FEATURES") ||
                    st.contains("SEASON") || st.contains("TRENDING")
            }
            val combined = (eventStyled + otherStyled).distinctBy { it.app.packageName }
            val games = combined.filter { isGameOnly(it.app) }
            val apps = combined.filterNot { isGameOnly(it.app) }
            val balanced = ArrayList<TodayTallCardRecord>(combined.size)
            var gi = 0
            var ai = 0
            while (gi < games.size || ai < apps.size) {
                if (ai < apps.size) balanced += apps[ai++]
                if (gi < games.size) balanced += games[gi++]
            }
            return balanced
        }

        val orderedApple = orderAndBalance(applePoolRaw)
        if (orderedApple.isNotEmpty()) return orderedApple.take(10)
        val orderedFallback = orderAndBalance(fallbackPoolRaw)
        return orderedFallback.distinctBy { it.app.packageName }.take(10)
    }

    private fun buildDreamBigStory(
        collectionStories: List<MatchedTodayCollectionStory>,
        shouldRotate: Boolean,
        daySeed: Long
    ): TodayDreamBigRecord? {
        val eligibleStories = collectionStories.mapNotNull(::sanitizeAndFilterCollectionStory)
        val lockupListStories = eligibleStories.filter { it.story.isLockupListOverlay }
        val storyPool = lockupListStories.ifEmpty { eligibleStories }
        if (storyPool.isEmpty()) return null

        val idx = if (shouldRotate) ((daySeed + 1L) % storyPool.size).toInt().let { if (it < 0) 0 else it }
        else (daySeed % storyPool.size).toInt().let { if (it < 0) 0 else it }
        val chosenStory = storyPool[idx]

        val storyApps = deduplicateFranchiseVariants(
            chosenStory.matchedApps
                .filter { (isNonGameAppEligible(it) || isGameOnly(it)) && !it.iconUrl.isNullOrBlank() }
                .distinctBy { it.packageName }
        ).take(10)
        if (storyApps.size < 2) return null

        val headline = AppleCopySanitizer.sanitizeAppleCopy(chosenStory.story.headline)
            .ifBlank { return null }
        val subtitle = AppleCopySanitizer.sanitizeAppleCopy(chosenStory.story.subtitle)
        val eyebrow = AppleCopySanitizer.sanitizeAppleCopy(chosenStory.story.eyebrow)
            .ifBlank { "FROM THE EDITORS" }
        return TodayDreamBigRecord(
            sectionHeading = "Dream Big",
            eyebrow = eyebrow,
            headline = headline,
            subtitle = subtitle,
            artworkUrl = chosenStory.story.artworkUrl,
            artworkBgColorArgb = chosenStory.story.artworkBgColorArgb,
            feedKey = "today_shelf:dream_big",
            curatedApps = storyApps
        )
    }

    private fun buildPlayFallbackTallCards(
        candidates: List<AppInfo>,
        playArtworkMap: Map<String, String>,
        excludedPkgs: Set<String>,
        daySeed: Long
    ): List<TodayTallCardRecord> {
        val statusPool = listOf("FEATURED", "HAPPENING NOW", "NOW AVAILABLE", "NEW FEATURES", "MAJOR UPDATE", "TRENDING NOW")
        val withArt = candidates.mapNotNull { app ->
            if (app.packageName in excludedPkgs) return@mapNotNull null
            val art = playArtworkMap[app.packageName]
                ?: (app.featureGraphicUrl ?: app.featuredImageUrl)?.takeIf {
                    it.isNotBlank() && !samePlayAsset(it, app.iconUrl)
                }
                ?: return@mapNotNull null
            app to art
        }.rotateByDay(daySeed % 5L)

        val games = withArt.filter { isGameOnly(it.first) }
        val apps = withArt.filterNot { isGameOnly(it.first) }
        val interleaved = ArrayList<Pair<AppInfo, String>>(withArt.size)
        var ai = 0
        var gi = 0
        while (ai < apps.size || gi < games.size) {
            if (ai < apps.size) interleaved += apps[ai++]
            if (gi < games.size) interleaved += games[gi++]
        }

        return interleaved.take(14).mapIndexed { idx, (app, artUrl) ->
            val isGame = isGameOnly(app)
            val status = when {
                app.changelog.isNotBlank() && idx % 2 == 0 -> "MAJOR UPDATE"
                else -> statusPool[idx % statusPool.size]
            }
            val eyebrow = if (isGame) "GAME SPOTLIGHT" else "APP SPOTLIGHT"
            val headline = cleanFallbackHeadline(app)
            val subtitle = if (isGame) formatArcadeRowSubtitle(app) else formatAppRowSubtitle(app)
            TodayTallCardRecord(
                id = "play-${app.packageName}-$idx",
                app = app,
                statusLabel = status,
                eyebrow = eyebrow,
                headline = headline,
                subtitle = subtitle,
                artworkUrl = artUrl,
                artworkBgColorArgb = null,
                isAppleEditorial = false
            )
        }
    }

    private fun cleanFallbackHeadline(app: AppInfo): String {
        val firstClause = app.summary.trim()
            .split('.', '!', '?', '\n', '|', '—')
            .firstOrNull()
            ?.trim()
            .orEmpty()
        val words = firstClause.split(' ').count { it.isNotBlank() }
        val cleanSummary = firstClause.takeIf {
            it.length in 10..38 &&
                words in 2..6 &&
                !it.equals(app.name, ignoreCase = true) &&
                !it.contains("...") &&
                !it.contains("…")
        }
        return AppleCopySanitizer.sanitizeAppleCopy(cleanSummary ?: cleanDisplayName(app.name))
    }

    private fun sanitizeTallRecord(record: TodayTallCardRecord): TodayTallCardRecord {
        val status = AppleCopySanitizer.sanitizeAppleCopy(record.statusLabel).ifBlank { "FEATURED" }
        val rawEyebrow = AppleCopySanitizer.sanitizeAppleCopy(record.eyebrow).ifBlank { "FEATURED" }
        val eyebrow = if (rawEyebrow.equals(status, ignoreCase = true)) {
            if (isGameOnly(record.app)) "GAME SPOTLIGHT" else "APP SPOTLIGHT"
        } else {
            rawEyebrow
        }
        val headline = AppleCopySanitizer.sanitizeAppleCopy(record.headline)
            .ifBlank { cleanDisplayName(record.app.name) }
        val subtitle = AppleCopySanitizer.sanitizeAppleCopy(record.subtitle)
        return record.copy(
            statusLabel = status,
            eyebrow = eyebrow,
            headline = headline,
            subtitle = subtitle
        )
    }

    private fun appendRingBuffer(existing: List<String>, newItem: String, maxSize: Int): List<String> {
        if (newItem.isBlank()) return existing.takeLast(maxSize)
        return (existing.filterNot { it == newItem } + newItem).takeLast(maxSize)
    }

    private fun <T> List<T>.rotateByDay(shiftRaw: Long): List<T> {
        if (size <= 1) return this
        val shift = ((shiftRaw % size) + size).toInt() % size
        return if (shift == 0) this else drop(shift) + take(shift)
    }

    private const val LEAD_RING_BUFFER_MAX = 8
    private const val EVENT_RING_BUFFER_MAX = 24
}

/**
 * Atomic disk persistence (`today_rotation_v1.json`) for daily & PTR rotation
 * ring buffers (`lastRotationDate`, `recentlyShownLeadPackageNames`,
 * `recentlyShownEventPackageNames`, `lastSpotlightPackageName`).
 */
internal class TodayRotationStore(
    private val storageDir: File
) {
    private val storeFile: File get() = File(storageDir, FILE_NAME)

    fun load(): TodayRotationState = runCatching {
        val file = storeFile
        if (!file.exists() || !file.isFile) return TodayRotationState()
        val raw = file.readText(Charsets.UTF_8)
        if (raw.isBlank()) return TodayRotationState()
        val root = JsonParser.parseString(raw).asJsonObject
        TodayRotationState(
            lastRotationDate = root.get("lastRotationDate")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
            recentlyShownLeadPackageNames = root.getAsJsonArray("recentlyShownLeadPackageNames")
                ?.mapNotNull { it.takeIf { el -> el.isJsonPrimitive }?.asString?.takeIf(String::isNotBlank) }
                ?.takeLast(8)
                .orEmpty(),
            recentlyShownEventPackageNames = root.getAsJsonArray("recentlyShownEventPackageNames")
                ?.mapNotNull { it.takeIf { el -> el.isJsonPrimitive }?.asString?.takeIf(String::isNotBlank) }
                ?.takeLast(24)
                .orEmpty(),
            lastSpotlightPackageName = root.get("lastSpotlightPackageName")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
        )
    }.getOrDefault(TodayRotationState())

    fun save(state: TodayRotationState) {
        runCatching {
            storageDir.mkdirs()
            val root = JsonObject().apply {
                addProperty("lastRotationDate", state.lastRotationDate)
                add("recentlyShownLeadPackageNames", JsonArray().apply {
                    state.recentlyShownLeadPackageNames.takeLast(8).forEach(::add)
                })
                add("recentlyShownEventPackageNames", JsonArray().apply {
                    state.recentlyShownEventPackageNames.takeLast(24).forEach(::add)
                })
                addProperty("lastSpotlightPackageName", state.lastSpotlightPackageName)
            }
            val tmp = File(storageDir, "${FILE_NAME}.tmp")
            tmp.writeText(NetworkModule.gson.toJson(root), Charsets.UTF_8)
            val target = storeFile
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }
    }

    companion object {
        private const val FILE_NAME = "today_rotation_v1.json"
    }
}

/**
 * Read-only inspector for `apps_editorial_resolved_v1.json` and `games_tab_snapshot_v1.json`
 * so `Today` never duplicates the active #1 Hero of `Apps` or `Games` and can reuse
 * already-verified Play cross-matches in 0ms.
 */
internal object CrossTabDiskReader {
    private const val APPS_DISK_FILE = "apps_editorial_resolved_v1.json"
    private const val GAMES_DISK_FILE = "games_tab_snapshot_v1.json"

    fun readLeadHeroPackages(storageDir: File): Set<String> {
        val out = HashSet<String>(2)
        runCatching {
            val appsFile = File(storageDir, APPS_DISK_FILE)
            if (appsFile.exists() && appsFile.isFile) {
                val root = JsonParser.parseString(appsFile.readText(Charsets.UTF_8)).asJsonObject
                val firstHeroPkg = root.getAsJsonArray("heroes")
                    ?.firstOrNull()
                    ?.takeIf { it.isJsonObject }
                    ?.asJsonObject
                    ?.getAsJsonObject("playApp")
                    ?.get("packageName")
                    ?.takeIf { it.isJsonPrimitive }
                    ?.asString
                    ?.trim()
                if (!firstHeroPkg.isNullOrBlank()) out += firstHeroPkg
            }
        }
        runCatching {
            val gamesFile = File(storageDir, GAMES_DISK_FILE)
            if (gamesFile.exists() && gamesFile.isFile) {
                val root = JsonParser.parseString(gamesFile.readText(Charsets.UTF_8)).asJsonObject
                val firstHeroPkg = root.getAsJsonArray("heroEditorialCards")
                    ?.firstOrNull()
                    ?.takeIf { it.isJsonObject }
                    ?.asJsonObject
                    ?.getAsJsonObject("playApp")
                    ?.get("packageName")
                    ?.takeIf { it.isJsonPrimitive }
                    ?.asString
                    ?.trim()
                if (!firstHeroPkg.isNullOrBlank()) out += firstHeroPkg
            }
        }
        return out
    }

    fun readVerifiedPlayPool(storageDir: File): List<AppInfo> {
        val currentLang = AppLanguageManager.effectiveLanguageKey()
        val currentRegion = RegionManager.effectiveCountryCode()
        val out = ArrayList<AppInfo>()
        runCatching {
            val appsFile = File(storageDir, APPS_DISK_FILE)
            if (appsFile.exists() && appsFile.isFile) {
                val root = JsonParser.parseString(appsFile.readText(Charsets.UTF_8)).asJsonObject
                val storedRegion = root.get("effectiveRegion")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                val storedLang = root.get("effectiveLanguage")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                if (storedRegion.equals(currentRegion, ignoreCase = true) &&
                    storedLang.equals(currentLang, ignoreCase = true)
                ) {
                    listOf("matchedHeroes", "matchedEvents").forEach { key ->
                        root.getAsJsonArray(key)?.forEach { el ->
                            val playObj = el.takeIf { it.isJsonObject }?.asJsonObject?.getAsJsonObject("playApp")
                                ?: return@forEach
                            PlayAppSummary.fromJson(playObj)?.toAppInfo()?.let { out += it }
                        }
                    }
                }
            }
        }
        runCatching {
            val gamesFile = File(storageDir, GAMES_DISK_FILE)
            if (gamesFile.exists() && gamesFile.isFile) {
                val root = JsonParser.parseString(gamesFile.readText(Charsets.UTF_8)).asJsonObject
                val storedRegion = root.get("effectiveRegion")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                val storedLang = root.get("effectiveLanguage")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                if (storedRegion.equals(currentRegion, ignoreCase = true) &&
                    storedLang.equals(currentLang, ignoreCase = true)
                ) {
                    listOf("matchedHeroes", "matchedEvents").forEach { key ->
                        root.getAsJsonArray(key)?.forEach { el ->
                            val playObj = el.takeIf { it.isJsonObject }?.asJsonObject?.getAsJsonObject("playApp")
                                ?: return@forEach
                            TodayTabDiskStore.parseAppInfoPublic(playObj)?.let { out += it }
                        }
                    }
                }
            }
        }
        return out.distinctBy { it.packageName }
    }
}

/**
 * Atomic full-tab disk persistence (`today_tab_snapshot_v1.json`) enabling 0ms cold start
 * of the entire `Today` tab with zero blank/empty boxes.
 */
internal class TodayTabDiskStore(
    private val storageDir: File
) {
    private val storeFile: File get() = File(storageDir, FILE_NAME)

    fun clear() {
        runCatching { storeFile.delete() }
    }

    fun load(): TodayTabSnapshot? = runCatching {
        val file = storeFile
        if (!file.exists() || !file.isFile) return null
        val raw = file.readText(Charsets.UTF_8)
        if (raw.isBlank()) return null
        val root = JsonParser.parseString(raw).asJsonObject
        val schemaVersion = root.intOrNull("schemaVersion") ?: 1
        if (schemaVersion != SCHEMA_VERSION) {
            return null
        }

        val storedRegion = root.str("effectiveRegion").orEmpty()
        if (!storedRegion.equals(RegionManager.effectiveCountryCode(), ignoreCase = true)) {
            return null
        }
        val storedLanguage = root.str("effectiveLanguage").orEmpty()
        if (!storedLanguage.equals(AppLanguageManager.effectiveLanguageKey(), ignoreCase = true)) {
            return null
        }
        val storedAccountId = root.str("accountId").orEmpty()
        val currentAccount = GooglePlayAuthManager.activeAccountId.value
        if (currentAccount != null && storedAccountId != currentAccount) {
            return null
        }
        if (currentAccount == null && storedAccountId.isNotEmpty() && GooglePlayAuthManager.accountChangeVersion.value > 0L) {
            return null
        }

        val savedAtMs = root.longOrNull("savedAtMs") ?: 0L
        val savedDate = root.str("savedDate").orEmpty()
        val updatesCount = root.intOrNull("updatesCount") ?: 0

        val matchedCards = root.getAsJsonArray("matchedCards")?.mapNotNull(::parseMatchedCard).orEmpty()
        val matchedStories = root.getAsJsonArray("matchedStories")?.mapNotNull(::parseMatchedStory).orEmpty()

        val leadHeroCard = root.get("leadHeroCard")?.let(::parseTallCard)
            ?.takeIf { it.isAppleEditorial && it.artworkUrl.isNotBlank() }
        val compactSpotlightCard = root.get("compactSpotlightCard")?.let(::parseCompactSpotlight)
        val popularApps = root.appList("popularApps")
        val dreamBigStoryCard = root.get("dreamBigStoryCard")?.let(::parseDreamBig)
        val todaysTopEvents = root.getAsJsonArray("todaysTopEvents")
            ?.mapNotNull(::parseTallCard)
            ?.filter { it.isAppleEditorial && it.artworkUrl.isNotBlank() }
            .orEmpty()
        val discoverArcadeApps = root.appList("discoverArcadeApps")
        val poweredByAiApps = root.appList("poweredByAiApps")
        val essentialDailyApps = root.appList("essentialDailyApps")

        if (leadHeroCard == null && todaysTopEvents.isEmpty()) return null

        TodayTabSnapshot(
            savedAtMs = savedAtMs,
            savedDate = savedDate,
            matchedEditorial = MatchedTodayEditorial(cards = matchedCards, collectionStories = matchedStories),
            leadHeroCard = leadHeroCard,
            compactSpotlightCard = compactSpotlightCard,
            popularApps = popularApps,
            dreamBigStoryCard = dreamBigStoryCard,
            todaysTopEvents = todaysTopEvents,
            discoverArcadeApps = discoverArcadeApps,
            poweredByAiApps = poweredByAiApps,
            essentialDailyApps = essentialDailyApps,
            updatesCount = updatesCount
        )
    }.onFailure { err ->
        Log.w(TAG, "Failed loading today disk snapshot: ${err.message}")
    }.getOrNull()

    fun save(snapshot: TodayTabSnapshot) {
        if (!snapshot.hasPopulatedContent()) return
        runCatching {
            storageDir.mkdirs()
            val root = JsonObject().apply {
                addProperty("schemaVersion", SCHEMA_VERSION)
                addProperty("savedAtMs", snapshot.savedAtMs)
                addProperty("savedDate", snapshot.savedDate)
                addProperty("effectiveRegion", RegionManager.effectiveCountryCode())
                addProperty("effectiveLanguage", AppLanguageManager.effectiveLanguageKey())
                addProperty("accountId", GooglePlayAuthManager.activeAccountId.value.orEmpty())
                addProperty("updatesCount", snapshot.updatesCount)
                add("matchedCards", JsonArray().apply {
                    snapshot.matchedEditorial.cards.forEach { add(serializeMatchedCard(it)) }
                })
                add("matchedStories", JsonArray().apply {
                    snapshot.matchedEditorial.collectionStories.forEach { add(serializeMatchedStory(it)) }
                })
                snapshot.leadHeroCard?.let { add("leadHeroCard", serializeTallCard(it)) }
                snapshot.compactSpotlightCard?.let { add("compactSpotlightCard", serializeCompactSpotlight(it)) }
                add("popularApps", serializeAppList(snapshot.popularApps))
                snapshot.dreamBigStoryCard?.let { add("dreamBigStoryCard", serializeDreamBig(it)) }
                add("todaysTopEvents", JsonArray().apply {
                    snapshot.todaysTopEvents.filter { it.artworkUrl.isNotBlank() }
                        .forEach { add(serializeTallCard(it)) }
                })
                add("discoverArcadeApps", serializeAppList(snapshot.discoverArcadeApps))
                add("poweredByAiApps", serializeAppList(snapshot.poweredByAiApps))
                add("essentialDailyApps", serializeAppList(snapshot.essentialDailyApps))
            }
            val tmp = File(storageDir, "${FILE_NAME}.tmp")
            tmp.writeText(NetworkModule.gson.toJson(root), Charsets.UTF_8)
            val target = storeFile
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }.onFailure { err ->
            Log.w(TAG, "Failed saving today disk snapshot: ${err.message}")
        }
    }

    private fun serializeAppList(apps: List<AppInfo>): JsonArray = JsonArray().apply {
        apps.forEach { add(serializeAppInfo(it)) }
    }

    private fun serializeAppInfo(app: AppInfo): JsonObject = JsonObject().apply {
        addProperty("packageName", app.packageName)
        addProperty("name", app.name)
        addProperty("developer", app.developer)
        if (!app.iconUrl.isNullOrBlank()) addProperty("iconUrl", app.iconUrl)
        if (!app.featuredImageUrl.isNullOrBlank()) addProperty("featuredImageUrl", app.featuredImageUrl)
        if (!app.featureGraphicUrl.isNullOrBlank()) addProperty("featureGraphicUrl", app.featureGraphicUrl)
        if (app.screenshots.isNotEmpty()) {
            add("screenshots", JsonArray().apply { app.screenshots.take(4).forEach(::add) })
        }
        if (app.summary.isNotBlank()) addProperty("summary", app.summary)
        if (app.changelog.isNotBlank()) addProperty("changelog", app.changelog)
        if (app.versionName.isNotBlank()) addProperty("versionName", app.versionName)
        if (app.versionCode > 0L) addProperty("versionCode", app.versionCode)
        if (app.sizeBytes > 0L) addProperty("sizeBytes", app.sizeBytes)
        addProperty("rating", app.rating)
        addProperty("ratingCount", app.ratingCount)
        addProperty("category", app.category)
        addProperty("ageRating", app.ageRating)
        addProperty("chartRank", app.chartRank)
        if (!app.apkUrl.isNullOrBlank()) addProperty("apkUrl", app.apkUrl)
        addProperty("source", app.source)
        addProperty("downloadCount", app.downloadCount)
        addProperty("hasRealRatings", app.hasRealRatings)
        addProperty("isFree", app.isFree)
        if (!app.formattedPrice.isNullOrBlank()) addProperty("formattedPrice", app.formattedPrice)
        addProperty("rawPriceMicros", app.rawPriceMicros)
        if (!app.rawCurrencyCode.isNullOrBlank()) addProperty("rawCurrencyCode", app.rawCurrencyCode)
        if (!app.originalPrice.isNullOrBlank()) addProperty("originalPrice", app.originalPrice)
        app.rawOriginalPriceMicros?.let { addProperty("rawOriginalPriceMicros", it) }
        addProperty("isFullDiscountFree", app.isFullDiscountFree)
        app.containsAds?.let { addProperty("containsAds", it) }
        app.offersIap?.let { addProperty("offersIap", it) }
        addProperty("isInstalled", app.isInstalled)
        addProperty("installState", app.installState.name)
    }

    private fun serializeTallCard(card: TodayTallCardRecord): JsonObject = JsonObject().apply {
        addProperty("id", card.id)
        add("playApp", serializeAppInfo(card.app))
        addProperty("statusLabel", card.statusLabel)
        addProperty("eyebrow", card.eyebrow)
        addProperty("headline", card.headline)
        addProperty("subtitle", card.subtitle)
        addProperty("artworkUrl", card.artworkUrl)
        if (card.artworkBgColorArgb != null) addProperty("artworkBgColorArgb", card.artworkBgColorArgb)
        addProperty("isAppleEditorial", card.isAppleEditorial)
    }

    private fun parseTallCard(elem: JsonElement): TodayTallCardRecord? {
        if (!elem.isJsonObject) return null
        val obj = elem.asJsonObject
        val artworkUrl = obj.str("artworkUrl")?.takeIf { it.isNotBlank() } ?: return null
        val play = parseAppInfoPublic(obj.get("playApp") ?: return null) ?: return null
        return TodayTallCardRecord(
            id = obj.str("id").orEmpty().ifBlank { "card-${play.packageName}" },
            app = play,
            statusLabel = AppleCopySanitizer.sanitizeAppleCopy(obj.str("statusLabel").orEmpty()).ifBlank { "FEATURED" },
            eyebrow = AppleCopySanitizer.sanitizeAppleCopy(obj.str("eyebrow").orEmpty()).ifBlank { "FEATURED" },
            headline = AppleCopySanitizer.sanitizeAppleCopy(obj.str("headline").orEmpty()),
            subtitle = AppleCopySanitizer.sanitizeAppleCopy(obj.str("subtitle").orEmpty()),
            artworkUrl = artworkUrl,
            artworkBgColorArgb = obj.longOrNull("artworkBgColorArgb"),
            isAppleEditorial = obj.boolOrNull("isAppleEditorial") ?: true
        )
    }

    private fun serializeCompactSpotlight(card: TodayCompactSpotlightRecord): JsonObject = JsonObject().apply {
        add("playApp", serializeAppInfo(card.app))
        addProperty("badgeLabel", card.badgeLabel)
        addProperty("categoryLabel", card.categoryLabel)
        if (!card.backdropArtworkUrl.isNullOrBlank()) addProperty("backdropArtworkUrl", card.backdropArtworkUrl)
        if (card.artworkBgColorArgb != null) addProperty("artworkBgColorArgb", card.artworkBgColorArgb)
    }

    private fun parseCompactSpotlight(elem: JsonElement): TodayCompactSpotlightRecord? = null

    private fun serializeDreamBig(card: TodayDreamBigRecord): JsonObject = JsonObject().apply {
        addProperty("sectionHeading", card.sectionHeading)
        addProperty("eyebrow", card.eyebrow)
        addProperty("headline", card.headline)
        addProperty("subtitle", card.subtitle)
        addProperty("artworkUrl", card.artworkUrl)
        if (card.artworkBgColorArgb != null) addProperty("artworkBgColorArgb", card.artworkBgColorArgb)
        addProperty("feedKey", card.feedKey)
        add("curatedApps", serializeAppList(card.curatedApps))
    }

    private fun parseDreamBig(elem: JsonElement): TodayDreamBigRecord? {
        if (!elem.isJsonObject) return null
        val obj = elem.asJsonObject
        val artworkUrl = obj.str("artworkUrl")?.takeIf { it.isNotBlank() } ?: return null
        val headline = AppleCopySanitizer.sanitizeAppleCopy(obj.str("headline").orEmpty())
            .ifBlank { "Create, Learn, and Inspire Daily" }
        return TodayDreamBigRecord(
            sectionHeading = AppleCopySanitizer.sanitizeAppleCopy(obj.str("sectionHeading").orEmpty()).ifBlank { "Dream Big" },
            eyebrow = AppleCopySanitizer.sanitizeAppleCopy(obj.str("eyebrow").orEmpty()).ifBlank { "FROM THE EDITORS" },
            headline = headline,
            subtitle = AppleCopySanitizer.sanitizeAppleCopy(obj.str("subtitle").orEmpty()),
            artworkUrl = artworkUrl,
            artworkBgColorArgb = obj.longOrNull("artworkBgColorArgb"),
            feedKey = obj.str("feedKey").orEmpty().ifBlank { "today_shelf:dream_big" },
            curatedApps = obj.appList("curatedApps")
        )
    }

    private fun serializeMatchedCard(item: MatchedTodayCard): JsonObject = JsonObject().apply {
        add("apple", JsonObject().apply {
            addProperty("statusLabel", item.apple.statusLabel)
            addProperty("eyebrow", item.apple.eyebrow)
            addProperty("headline", item.apple.headline)
            addProperty("subtitle", item.apple.subtitle)
            addProperty("appName", item.apple.appName)
            addProperty("developerName", item.apple.developerName)
            addProperty("iosBundleId", item.apple.iosBundleId)
            addProperty("artworkUrl", item.apple.artworkUrl)
            if (item.apple.artworkBgColorArgb != null) addProperty("artworkBgColorArgb", item.apple.artworkBgColorArgb)
            addProperty("isEvent", item.apple.isEvent)
            addProperty("isGameHint", item.apple.isGameHint)
            addProperty("explicitGenreKind", item.apple.explicitGenreKind.name)
        })
        add("playApp", serializeAppInfo(item.playApp))
    }

    private fun parseMatchedCard(elem: JsonElement): MatchedTodayCard? {
        if (!elem.isJsonObject) return null
        val obj = elem.asJsonObject
        val aObj = obj.getAsJsonObject("apple") ?: return null
        val artworkUrl = aObj.str("artworkUrl")?.takeIf { it.isNotBlank() } ?: return null
        val appName = aObj.str("appName")?.takeIf { it.isNotBlank() } ?: return null
        val play = parseAppInfoPublic(obj.get("playApp") ?: return null) ?: return null
        val genreKind = aObj.str("explicitGenreKind")
            ?.let { runCatching { AppleTodayGenreKind.valueOf(it) }.getOrNull() }
            ?: AppleTodayGenreKind.UNKNOWN
        val apple = AppleTodayCardItem(
            statusLabel = AppleCopySanitizer.sanitizeAppleCopy(aObj.str("statusLabel").orEmpty()),
            eyebrow = AppleCopySanitizer.sanitizeAppleCopy(aObj.str("eyebrow").orEmpty()),
            headline = AppleCopySanitizer.sanitizeAppleCopy(aObj.str("headline").orEmpty()),
            subtitle = AppleCopySanitizer.sanitizeAppleCopy(aObj.str("subtitle").orEmpty()),
            appName = appName,
            developerName = aObj.str("developerName").orEmpty(),
            iosBundleId = aObj.str("iosBundleId").orEmpty(),
            artworkUrl = artworkUrl,
            artworkBgColorArgb = aObj.longOrNull("artworkBgColorArgb"),
            isEvent = aObj.boolOrNull("isEvent") ?: false,
            isGameHint = aObj.boolOrNull("isGameHint") ?: false,
            explicitGenreKind = genreKind
        )
        return MatchedTodayCard(apple, play)
    }

    private fun serializeMatchedStory(item: MatchedTodayCollectionStory): JsonObject = JsonObject().apply {
        add("story", JsonObject().apply {
            addProperty("eyebrow", item.story.eyebrow)
            addProperty("headline", item.story.headline)
            addProperty("subtitle", item.story.subtitle)
            addProperty("artworkUrl", item.story.artworkUrl)
            if (item.story.artworkBgColorArgb != null) addProperty("artworkBgColorArgb", item.story.artworkBgColorArgb)
            addProperty("isLockupListOverlay", item.story.isLockupListOverlay)
            add("lockups", JsonArray().apply {
                item.story.lockups.forEach { lk ->
                    add(JsonObject().apply {
                        addProperty("appName", lk.appName)
                        addProperty("developerName", lk.developerName)
                        addProperty("iosBundleId", lk.iosBundleId)
                        addProperty("isGameHint", lk.isGameHint)
                        addProperty("explicitGenreKind", lk.explicitGenreKind.name)
                    })
                }
            })
        })
        add("matchedApps", serializeAppList(item.matchedApps))
    }

    private fun parseMatchedStory(elem: JsonElement): MatchedTodayCollectionStory? {
        if (!elem.isJsonObject) return null
        val obj = elem.asJsonObject
        val sObj = obj.getAsJsonObject("story") ?: return null
        val artworkUrl = sObj.str("artworkUrl")?.takeIf { it.isNotBlank() } ?: return null
        val headline = AppleCopySanitizer.sanitizeAppleCopy(sObj.str("headline").orEmpty())
        if (headline.isBlank()) return null
        val lockups = sObj.getAsJsonArray("lockups")?.mapNotNull { lkEl ->
            val lkObj = lkEl.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val appName = lkObj.str("appName")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val genreKind = lkObj.str("explicitGenreKind")
                ?.let { runCatching { AppleTodayGenreKind.valueOf(it) }.getOrNull() }
                ?: AppleTodayGenreKind.UNKNOWN
            AppleTodayStoryLockup(
                appName = appName,
                developerName = lkObj.str("developerName").orEmpty(),
                iosBundleId = lkObj.str("iosBundleId").orEmpty(),
                isGameHint = lkObj.boolOrNull("isGameHint") ?: false,
                explicitGenreKind = genreKind
            )
        }.orEmpty()
        return MatchedTodayCollectionStory(
            story = AppleTodayCollectionStory(
                eyebrow = AppleCopySanitizer.sanitizeAppleCopy(sObj.str("eyebrow").orEmpty()),
                headline = headline,
                subtitle = AppleCopySanitizer.sanitizeAppleCopy(sObj.str("subtitle").orEmpty()),
                artworkUrl = artworkUrl,
                artworkBgColorArgb = sObj.longOrNull("artworkBgColorArgb"),
                lockups = lockups,
                isLockupListOverlay = sObj.boolOrNull("isLockupListOverlay") ?: false
            ),
            matchedApps = obj.appList("matchedApps")
        )
    }

    private fun JsonObject.appList(key: String): List<AppInfo> =
        getAsJsonArray(key)?.mapNotNull { parseAppInfoPublic(it) }
            ?.filter { !it.iconUrl.isNullOrBlank() && (isGameOnly(it) || isNonGameAppEligible(it)) }
            .orEmpty()

    companion object {
        private const val TAG = "TodayDiskStore"
        private const val FILE_NAME = "today_tab_snapshot_v1.json"
        private const val SCHEMA_VERSION = 3

        fun parseAppInfoPublic(elem: JsonElement): AppInfo? {
            if (!elem.isJsonObject) return null
            val obj = elem.asJsonObject
            val pkg = obj.str("packageName")?.takeIf { it.isNotBlank() } ?: return null
            val name = obj.str("name")?.takeIf { it.isNotBlank() } ?: return null
            val stateName = obj.str("installState")
            val state = stateName?.let { runCatching { InstallState.valueOf(it) }.getOrNull() } ?: InstallState.GET
            return AppInfo(
                packageName = pkg,
                name = name,
                developer = obj.str("developer").orEmpty(),
                iconUrl = obj.str("iconUrl")?.takeIf { it.isNotBlank() }?.let { upgradePlayImageUrl(it, 256) },
                featuredImageUrl = obj.str("featuredImageUrl"),
                featureGraphicUrl = obj.str("featureGraphicUrl"),
                screenshots = obj.stringList("screenshots"),
                summary = obj.str("summary").orEmpty(),
                changelog = obj.str("changelog").orEmpty(),
                versionName = obj.str("versionName").orEmpty(),
                versionCode = obj.longOrNull("versionCode") ?: 0L,
                sizeBytes = obj.longOrNull("sizeBytes") ?: 0L,
                rating = obj.floatOrNull("rating") ?: 0f,
                ratingCount = obj.longOrNull("ratingCount") ?: 0L,
                category = obj.str("category").orEmpty(),
                ageRating = obj.str("ageRating") ?: "4+",
                chartRank = obj.intOrNull("chartRank") ?: 0,
                apkUrl = obj.str("apkUrl"),
                source = obj.str("source") ?: "play",
                isInstalled = obj.boolOrNull("isInstalled") ?: false,
                installState = state,
                downloadCount = obj.longOrNull("downloadCount") ?: 0L,
                hasRealRatings = obj.boolOrNull("hasRealRatings") ?: false,
                isFree = obj.boolOrNull("isFree") ?: true,
                formattedPrice = obj.str("formattedPrice"),
                rawPriceMicros = obj.longOrNull("rawPriceMicros") ?: 0L,
                rawCurrencyCode = obj.str("rawCurrencyCode"),
                originalPrice = obj.str("originalPrice"),
                rawOriginalPriceMicros = obj.longOrNull("rawOriginalPriceMicros"),
                isFullDiscountFree = obj.boolOrNull("isFullDiscountFree") ?: false,
                containsAds = obj.boolOrNull("containsAds"),
                offersIap = obj.boolOrNull("offersIap")
            )
        }

        private fun JsonObject.stringList(key: String): List<String> =
            getAsJsonArray(key)?.mapNotNull {
                it.takeIf { el -> el.isJsonPrimitive }?.asString?.takeIf(String::isNotBlank)
            }.orEmpty()

        private fun JsonObject.str(key: String): String? {
            val el = get(key) ?: return null
            return if (el.isJsonPrimitive && el.asJsonPrimitive.isString) el.asString else null
        }

        private fun JsonObject.longOrNull(key: String): Long? {
            val el = get(key) ?: return null
            return if (el.isJsonPrimitive && el.asJsonPrimitive.isNumber) {
                runCatching { el.asLong }.getOrNull()
            } else null
        }

        private fun JsonObject.intOrNull(key: String): Int? {
            val el = get(key) ?: return null
            return if (el.isJsonPrimitive && el.asJsonPrimitive.isNumber) {
                runCatching { el.asInt }.getOrNull()
            } else null
        }

        private fun JsonObject.floatOrNull(key: String): Float? {
            val el = get(key) ?: return null
            return if (el.isJsonPrimitive && el.asJsonPrimitive.isNumber) {
                runCatching { el.asFloat }.getOrNull()
            } else null
        }

        private fun JsonObject.boolOrNull(key: String): Boolean? {
            val el = get(key) ?: return null
            return if (el.isJsonPrimitive && el.asJsonPrimitive.isBoolean) {
                runCatching { el.asBoolean }.getOrNull()
            } else null
        }
    }
}

/**
 * Atomic JSON disk store for the resolved multi-shelf Apple Today feed
 * (`apple_editorial_today_v3.json`, 4h fresh TTL, 48h stale fallback).
 */
private class TodayMultiShelfDiskStore(private val storageDir: File) {
    private fun storeFileFor(storefront: String, langCode: String): File {
        val sf = storefront.trim().lowercase(Locale.US).ifBlank { "us" }
        val lang = langCode.trim().lowercase(Locale.US).ifBlank { "en" }
        return File(storageDir, "apple_editorial_today_v6_${sf}_${lang}.json")
    }

    fun clear() {
        runCatching {
            storageDir.listFiles()?.forEach { file ->
                if (file.name.startsWith("apple_editorial_today_v6_") && file.name.endsWith(".json")) {
                    file.delete()
                }
            }
        }
    }

    fun load(
        nowMs: Long = System.currentTimeMillis(),
        storefront: String = AppleTodayEditorialSource.activeStorefrontCode(),
        langCode: String = AppleTodayEditorialSource.activeLanguageCode()
    ): TodayMultiShelfSnapshot? = runCatching {
        val file = storeFileFor(storefront, langCode)
        if (!file.exists() || !file.isFile) return null
        val root = JsonParser.parseString(file.readText(Charsets.UTF_8))?.takeIf { it.isJsonObject }?.asJsonObject
            ?: return null
        val schema = root.get("schemaVersion")?.takeIf { it.isJsonPrimitive }?.asInt ?: 0
        if (schema != SCHEMA_VERSION) return null
        val savedAtMs = root.get("savedAtMs")?.takeIf { it.isJsonPrimitive }?.asLong ?: 0L
        if (savedAtMs <= 0L) return null
        val ageMs = (nowMs - savedAtMs).coerceAtLeast(0L)
        if (ageMs > STALE_TTL_MS) return null
        val savedRegion = root.get("effectiveRegion")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
        if (savedRegion.isNotBlank() && !savedRegion.equals(storefront, ignoreCase = true)) {
            return null
        }
        val savedLang = root.get("effectiveLang")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
        if (savedLang.isNotBlank() && !savedLang.equals(langCode, ignoreCase = true)) {
            return null
        }
        val savedAccount = root.get("accountId")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
        val currentAccount = GooglePlayAuthManager.activeAccountId.value
        if (currentAccount != null && savedAccount.isNotBlank() && savedAccount != currentAccount) {
            return null
        }
        val updatesCount = root.get("updatesCount")?.takeIf { it.isJsonPrimitive }?.asInt ?: 0
        val shelvesArr = root.getAsJsonArray("shelves") ?: return null
        val shelves = shelvesArr.mapNotNull { el ->
            val obj = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val shelfIndex = obj.get("shelfIndex")?.takeIf { it.isJsonPrimitive }?.asInt ?: 0
            val title = obj.get("title")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
            val subtitle = obj.get("subtitle")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
            val cards = obj.getAsJsonArray("cards")?.mapNotNull { cEl ->
                val cObj = cEl.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                val kindName = cObj.get("kind")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                val kind = runCatching { AppleTodayCardKind.valueOf(kindName) }.getOrNull() ?: return@mapNotNull null
                val posterArtworks = cObj.getAsJsonArray("posterArtworks")?.mapNotNull { pEl ->
                    pEl.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.isNotBlank() }
                }.orEmpty()
                val raw = AppleTodayShelfCardRaw(
                    kind = kind,
                    style = cObj.get("style")?.takeIf { it.isJsonPrimitive }?.asString ?: "dark",
                    heading = cObj.get("heading")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
                    title = cObj.get("title")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
                    subtitle = cObj.get("subtitle")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
                    eventStatusBadge = cObj.get("eventStatusBadge")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
                    artworkUrl = cObj.get("artworkUrl")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
                    artworkBgColorArgb = cObj.get("artworkBgColorArgb")?.takeIf { it.isJsonPrimitive }?.asLong,
                    videoUrl = cObj.get("videoUrl")?.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.isNotBlank() },
                    isDayPick = cObj.get("isDayPick")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false,
                    posterArtworks = posterArtworks,
                    storyPageUrl = cObj.get("storyPageUrl")?.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.isNotBlank() }
                )
                val app = cObj.get("app")?.takeIf { it.isJsonObject }?.asJsonObject?.let(::parseMiniApp)
                val apps = cObj.getAsJsonArray("apps")?.mapNotNull { aEl ->
                    aEl.takeIf { it.isJsonObject }?.asJsonObject?.let(::parseMiniApp)
                }.orEmpty()
                when (kind) {
                    AppleTodayCardKind.SINGLE_ARTWORK -> if (app == null || raw.artworkUrl.isBlank()) null else MatchedTodayShelfCard(raw, app, emptyList())
                    AppleTodayCardKind.MULTI_APP_LIST -> if (apps.size < 3) null else MatchedTodayShelfCard(raw, null, apps)
                    AppleTodayCardKind.ICON_RIVER_CHART -> if (apps.size < 6) null else MatchedTodayShelfCard(raw, null, apps)
                    AppleTodayCardKind.EDITORIAL_MULTI_APP_HERO -> if (apps.size < 2 || raw.artworkUrl.isBlank()) null else MatchedTodayShelfCard(raw, null, apps)
                    AppleTodayCardKind.STREAMING_POSTER_RIVER -> if (app == null || raw.posterArtworks.size < 4) null else MatchedTodayShelfCard(raw, app, emptyList())
                }
            }.orEmpty()
            if (cards.isEmpty()) null else MatchedTodayShelf(shelfIndex, title, subtitle, cards)
        }
        if (shelves.isEmpty()) null else TodayMultiShelfSnapshot(savedAtMs, shelves, updatesCount)
    }.getOrNull()

    fun save(
        snapshot: TodayMultiShelfSnapshot,
        storefront: String = AppleTodayEditorialSource.activeStorefrontCode(),
        langCode: String = AppleTodayEditorialSource.activeLanguageCode()
    ) {
        if (snapshot.shelves.isEmpty()) return
        runCatching {
            storageDir.mkdirs()
            val target = storeFileFor(storefront, langCode)
            val root = JsonObject().apply {
                addProperty("schemaVersion", SCHEMA_VERSION)
                addProperty("savedAtMs", snapshot.savedAtMs)
                addProperty("effectiveRegion", storefront.trim().lowercase(Locale.US).ifBlank { "us" })
                addProperty("effectiveLang", langCode.trim().lowercase(Locale.US).ifBlank { "en" })
                GooglePlayAuthManager.activeAccountId.value?.takeIf { it.isNotBlank() }?.let {
                    addProperty("accountId", it)
                }
                addProperty("updatesCount", snapshot.updatesCount)
                add("shelves", JsonArray().apply {
                    for (shelf in snapshot.shelves) {
                        add(JsonObject().apply {
                            addProperty("shelfIndex", shelf.shelfIndex)
                            addProperty("title", shelf.title)
                            addProperty("subtitle", shelf.subtitle)
                            add("cards", JsonArray().apply {
                                for (card in shelf.cards) {
                                    add(JsonObject().apply {
                                        addProperty("kind", card.raw.kind.name)
                                        addProperty("style", card.raw.style)
                                        addProperty("heading", card.raw.heading)
                                        addProperty("title", card.raw.title)
                                        addProperty("subtitle", card.raw.subtitle)
                                        addProperty("eventStatusBadge", card.raw.eventStatusBadge)
                                        addProperty("artworkUrl", card.raw.artworkUrl)
                                        card.raw.artworkBgColorArgb?.let { addProperty("artworkBgColorArgb", it) }
                                        card.raw.videoUrl?.let { addProperty("videoUrl", it) }
                                        if (card.raw.isDayPick) addProperty("isDayPick", true)
                                        if (card.raw.posterArtworks.isNotEmpty()) {
                                            add("posterArtworks", JsonArray().apply {
                                                card.raw.posterArtworks.forEach { add(it) }
                                            })
                                        }
                                        card.raw.storyPageUrl?.let { addProperty("storyPageUrl", it) }
                                        card.app?.let { add("app", serializeMiniApp(it)) }
                                        if (card.apps.isNotEmpty()) {
                                            add("apps", JsonArray().apply {
                                                card.apps.forEach { add(serializeMiniApp(it)) }
                                            })
                                        }
                                    })
                                }
                            })
                        })
                    }
                })
            }
            val tmp = File(storageDir, "${target.name}.tmp")
            tmp.writeText(NetworkModule.gson.toJson(root), Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }
    }

    private fun serializeMiniApp(app: AppInfo): JsonObject = JsonObject().apply {
        addProperty("packageName", app.packageName)
        addProperty("name", app.name)
        addProperty("developer", app.developer)
        app.iconUrl?.let { addProperty("iconUrl", it) }
        addProperty("summary", app.summary)
        addProperty("category", app.category)
        addProperty("rating", app.rating)
        addProperty("ratingCount", app.ratingCount)
        addProperty("versionCode", app.versionCode)
        addProperty("versionName", app.versionName)
        addProperty("source", app.source)
        addProperty("isFree", app.isFree)
        app.formattedPrice?.let { addProperty("formattedPrice", it) }
        app.offersIap?.let { addProperty("offersIap", it) }
    }

    private fun parseMiniApp(obj: JsonObject): AppInfo? {
        val pkg = obj.get("packageName")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
        val name = obj.get("name")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
        if (pkg.isBlank() || name.isBlank()) return null
        return AppInfo(
            packageName = pkg,
            name = name,
            developer = obj.get("developer")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
            iconUrl = obj.get("iconUrl")?.takeIf { it.isJsonPrimitive }?.asString,
            summary = obj.get("summary")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
            category = obj.get("category")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
            rating = obj.get("rating")?.takeIf { it.isJsonPrimitive }?.asFloat ?: 0f,
            ratingCount = obj.get("ratingCount")?.takeIf { it.isJsonPrimitive }?.asLong ?: 0L,
            versionCode = obj.get("versionCode")?.takeIf { it.isJsonPrimitive }?.asLong ?: 0L,
            versionName = obj.get("versionName")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
            source = obj.get("source")?.takeIf { it.isJsonPrimitive }?.asString ?: "play",
            isFree = obj.get("isFree")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: true,
            formattedPrice = obj.get("formattedPrice")?.takeIf { it.isJsonPrimitive }?.asString,
            offersIap = obj.get("offersIap")?.takeIf { it.isJsonPrimitive }?.asBoolean
        )
    }

    companion object {
        private const val SCHEMA_VERSION = 4
        const val FRESH_TTL_MS = 4L * 60L * 60L * 1000L
        const val STALE_TTL_MS = 48L * 60L * 60L * 1000L
    }
}

/**
 * Permanent memory + atomic disk cache (`today_icon_urls_v1.json`) mapping
 * `packageName -> normalized =s256-rw iconUrl` so previously seen Today apps
 * always resolve their small app icons at 0ms across refreshes and restarts.
 */
internal class TodayIconUrlStore(
    private val storageDir: File
) {
    private val map = ConcurrentHashMap<String, String>()
    private val ioMutex = Mutex()

    @Volatile
    private var loaded = false

    @Volatile
    private var dirty = false

    fun ensureLoadedSync() {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            loadFromDisk()
            loaded = true
        }
    }

    suspend fun ensureLoaded() {
        if (loaded) return
        ioMutex.withLock {
            if (loaded) return
            loadFromDisk()
            loaded = true
        }
    }

    private fun loadFromDisk() {
        runCatching {
            val file = File(storageDir, FILE_NAME)
            if (!file.exists() || !file.isFile) return
            val raw = file.readText(Charsets.UTF_8)
            if (raw.isBlank()) return
            val obj = JsonParser.parseString(raw).asJsonObject
            for ((pkg, value) in obj.entrySet()) {
                val url = value.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
                    ?.asString?.trim().orEmpty()
                if (pkg.isNotBlank() && url.isNotBlank()) {
                    map[pkg] = upgradePlayImageUrl(url, 256)
                }
            }
        }
    }

    fun patchOrRecord(app: AppInfo): AppInfo {
        ensureLoadedSync()
        val raw = app.iconUrl?.trim().orEmpty()
        if (raw.isNotEmpty()) {
            val normalized = upgradePlayImageUrl(raw, 256)
            val prev = map.put(app.packageName, normalized)
            if (prev != normalized) dirty = true
            return if (normalized != app.iconUrl) app.copy(iconUrl = normalized) else app
        }
        val cached = map[app.packageName]
        return if (!cached.isNullOrBlank()) app.copy(iconUrl = cached) else app
    }

    fun recordSnapshotIcons(snapshot: TodayTabSnapshot) {
        ensureLoadedSync()
        snapshot.leadHeroCard?.app?.let(::patchOrRecord)
        snapshot.compactSpotlightCard?.app?.let(::patchOrRecord)
        snapshot.popularApps.forEach(::patchOrRecord)
        snapshot.dreamBigStoryCard?.curatedApps?.forEach(::patchOrRecord)
        snapshot.todaysTopEvents.forEach { patchOrRecord(it.app) }
        snapshot.discoverArcadeApps.forEach(::patchOrRecord)
        snapshot.poweredByAiApps.forEach(::patchOrRecord)
        snapshot.essentialDailyApps.forEach(::patchOrRecord)
        snapshot.matchedEditorial.cards.forEach { patchOrRecord(it.playApp) }
        snapshot.matchedEditorial.collectionStories.forEach { st -> st.matchedApps.forEach(::patchOrRecord) }
    }

    suspend fun persistIfDirty() {
        if (!dirty || map.isEmpty()) return
        ioMutex.withLock {
            if (!dirty || map.isEmpty()) return
            runCatching {
                storageDir.mkdirs()
                val root = JsonObject()
                val entries = map.entries.take(MAX_ENTRIES)
                for ((pkg, url) in entries) {
                    root.addProperty(pkg, url)
                }
                val tmp = File(storageDir, "${FILE_NAME}.tmp")
                tmp.writeText(NetworkModule.gson.toJson(root), Charsets.UTF_8)
                val target = File(storageDir, FILE_NAME)
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
                dirty = false
            }
        }
    }

    companion object {
        private const val FILE_NAME = "today_icon_urls_v1.json"
        private const val MAX_ENTRIES = 600
    }
}
