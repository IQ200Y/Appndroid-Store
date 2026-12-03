package com.ios27.appstore.data.repository

import android.content.Context
import android.util.Log
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.InstallState
import com.ios27.appstore.data.model.canonicalFranchiseKey
import com.ios27.appstore.data.model.cleanDisplayName
import com.ios27.appstore.data.model.deduplicateFranchiseVariants
import com.ios27.appstore.data.model.formatGameGenreLabel
import com.ios27.appstore.data.model.hasFeatureGraphic
import com.ios27.appstore.data.model.isGameOnly
import com.ios27.appstore.data.model.isGeneralArcadeEligible
import com.ios27.appstore.data.model.samePlayAsset
import com.ios27.appstore.data.model.showcasePopularityScore
import com.ios27.appstore.data.model.upgradePlayImageUrl
import com.ios27.appstore.data.remote.NetworkModule
import com.ios27.appstore.data.remote.apple.AppleEditorialEventItem
import com.ios27.appstore.data.remote.apple.AppleEditorialFeed
import com.ios27.appstore.data.remote.apple.AppleEditorialHeroItem
import com.ios27.appstore.data.remote.apple.AppleGamesEditorialSource
import com.ios27.appstore.data.remote.apple.GameCrossMatchResolver
import com.ios27.appstore.data.remote.apple.MatchedAppleEditorial
import com.ios27.appstore.data.remote.apple.MatchedAppleEvent
import com.ios27.appstore.data.remote.apple.MatchedAppleHero
import com.ios27.appstore.data.remote.play.GooglePlayAuthManager
import com.ios27.appstore.data.settings.AppLanguageManager
import com.ios27.appstore.data.settings.RegionManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

internal data class GamesHeroRecord(
    val app: AppInfo,
    val eyebrow: String,
    val headline: String,
    val subtitle: String,
    val artworkUrl: String,
    val artworkBgColorArgb: Long? = null,
    val isAppleEditorial: Boolean = true
)

internal data class GamesEventRecord(
    val app: AppInfo,
    val statusLabel: String,
    val eventKind: String,
    val eventTitle: String,
    val eventSubtitle: String,
    val artworkUrl: String,
    val artworkBgColorArgb: Long? = null,
    val isAppleEditorial: Boolean = true
)

internal data class GamesWave1Pools(
    val whatWerePlaying: List<AppInfo> = emptyList(),
    val greatGames: List<AppInfo> = emptyList(),
    val basedOnRecentDownloads: List<AppInfo> = emptyList(),
    val trendingGames: List<AppInfo> = emptyList(),
    val topFreeGames: List<AppInfo> = emptyList()
)

internal data class GamesWave2Pools(
    val arcadePicksForYou: List<AppInfo> = emptyList(),
    val moreGamesYouMightLike: List<AppInfo> = emptyList(),
    val blastsFromThePast: List<AppInfo> = emptyList(),
    val bestOfWhatsHot: List<AppInfo> = emptyList(),
    val bestGamesWithNewUpdates: List<AppInfo> = emptyList(),
    val newGamesWeLove: List<AppInfo> = emptyList(),
    val indieGamesWeLove: List<AppInfo> = emptyList()
)

internal data class GamesTabSnapshot(
    val savedAtMs: Long = 0L,
    val lastDaySeed: Long = 0L,
    val shownHeroPkgs: List<String> = emptyList(),
    val shownEventPkgs: List<String> = emptyList(),
    val matchedEditorial: MatchedAppleEditorial = MatchedAppleEditorial(),
    val heroEditorialCards: List<GamesHeroRecord> = emptyList(),
    val whatWerePlaying: List<AppInfo> = emptyList(),
    val greatGames: List<AppInfo> = emptyList(),
    val basedOnRecentDownloads: List<AppInfo> = emptyList(),
    val trendingGames: List<AppInfo> = emptyList(),
    val arcadePicksForYou: List<AppInfo> = emptyList(),
    val moreGamesYouMightLike: List<AppInfo> = emptyList(),
    val topFreeGames: List<AppInfo> = emptyList(),
    val blastsFromThePast: List<AppInfo> = emptyList(),
    val eventsYouMightLike: List<GamesEventRecord> = emptyList(),
    val bestOfWhatsHot: List<AppInfo> = emptyList(),
    val bestGamesWithNewUpdates: List<AppInfo> = emptyList(),
    val newGamesWeLove: List<AppInfo> = emptyList(),
    val indieGamesWeLove: List<AppInfo> = emptyList(),
    val updatesCount: Int = 0
) {
    fun hasPopulatedContent(): Boolean =
        whatWerePlaying.isNotEmpty() || topFreeGames.isNotEmpty()
}

/**
 * Coordinates live Apple Games editorial scraping/cross-matching, throttled Google Play
 * game shelf fetching (`Semaphore(3)`), strict cross-shelf deduplication, and atomic full-tab
 * disk caching (`games_tab_snapshot_v1.json`) for instant 0ms cold launch.
 */
internal class GamesFeedRepository(
    context: Context,
    private val repository: AppRepository
) {
    private val appContext = context.applicationContext
    private val appleSource = AppleGamesEditorialSource(appContext)
    private val crossMatcher = GameCrossMatchResolver(appContext)
    private val diskStore = GamesTabDiskStore(appContext.filesDir)

    fun loadDiskSnapshot(): GamesTabSnapshot? = diskStore.load()

    fun invalidateDiskSnapshot() {
        diskStore.clear()
    }

    fun invalidateAllCaches() {
        diskStore.clear()
        crossMatcher.invalidateCache()
        appleSource.invalidateCache()
    }

    suspend fun saveDiskSnapshot(snapshot: GamesTabSnapshot) {
        withContext(Dispatchers.IO) {
            diskStore.save(snapshot)
        }
    }

    suspend fun fetchRawAppleEditorial(forceRefresh: Boolean): AppleEditorialFeed =
        withContext(Dispatchers.IO) {
            try {
                appleSource.fetchFeed(forceRefresh)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                AppleEditorialFeed()
            }
        }

    suspend fun crossMatchEditorial(
        fetchedFeed: AppleEditorialFeed,
        existingPool: List<AppInfo>
    ): MatchedAppleEditorial = withContext(Dispatchers.IO) {
        if (fetchedFeed.heroes.isEmpty() && fetchedFeed.events.isEmpty()) {
            return@withContext MatchedAppleEditorial()
        }
        val playRepo = repository as? PlayAppRepository
        val gamePool = existingPool
            .asSequence()
            .filter { isGameOnly(it) }
            .distinctBy { it.packageName }
            .toList()
        crossMatcher.resolveAll(
            feed = fetchedFeed,
            existingPool = gamePool,
            searchPlay = { query -> playRepo?.searchPlayGamesForCrossMatch(query).orEmpty() },
            lookupPackage = { pkg -> playRepo?.getPlayGameForCrossMatch(pkg) }
        )
    }

    suspend fun fetchAndCrossMatchEditorial(
        forceRefresh: Boolean,
        existingPool: List<AppInfo>
    ): Pair<AppleEditorialFeed, MatchedAppleEditorial> = withContext(Dispatchers.IO) {
        val fetchedFeed = fetchRawAppleEditorial(forceRefresh)
        val matched = crossMatchEditorial(fetchedFeed, existingPool)
        fetchedFeed to matched
    }

    /**
     * Fetches the 3 fast single-RPC Play game charts first so cold launches paint real
     * shelves and fallback hero cards in ~1-2s without queueing behind 12-item hydration.
     */
    suspend fun fetchPrimaryFastPools(): GamesWave1Pools = withContext(Dispatchers.IO) {
        coroutineScope {
            val topFreeD = async { safeGameFeed("top_free_games") }
            val greatD = async { safeGameFeed("top_grossing_games") }
            val trendingD = async { safeGameFeed("movers_shakers_games") }

            GamesWave1Pools(
                greatGames = greatD.await(),
                trendingGames = trendingD.await(),
                topFreeGames = topFreeD.await()
            )
        }
    }

    /**
     * Fetches the curated composite Wave 1 shelves (`what_were_playing`, `recent_downloads`)
     * and merges them over [fastPools].
     */
    suspend fun fetchSecondaryWave1Pools(fastPools: GamesWave1Pools): GamesWave1Pools =
        withContext(Dispatchers.IO) {
            val gate = Semaphore(2)
            coroutineScope {
                val whatD = async { gate.withPermit { safeGameFeed("games_shelf:what_were_playing") } }
                val recentD = async { gate.withPermit { safeGameFeed("games_shelf:recent_downloads") } }

                fastPools.copy(
                    whatWerePlaying = whatD.await().ifEmpty { fastPools.whatWerePlaying },
                    basedOnRecentDownloads = recentD.await().ifEmpty { fastPools.basedOnRecentDownloads }
                )
            }
        }

    /**
     * Fetches Wave 1 top-of-screen game shelves throttled to at most 3 concurrent
     * `gplayapi` requests.
     */
    suspend fun fetchWave1(): GamesWave1Pools = withContext(Dispatchers.IO) {
        val gate = Semaphore(MAX_CONCURRENT_PLAY_SHELVES)
        coroutineScope {
            val whatD = async { gate.withPermit { safeGameFeed("games_shelf:what_were_playing") } }
            val topFreeD = async { gate.withPermit { safeGameFeed("top_free_games") } }
            val greatD = async { gate.withPermit { safeGameFeed("top_grossing_games") } }
            val recentD = async { gate.withPermit { safeGameFeed("games_shelf:recent_downloads") } }
            val trendingD = async { gate.withPermit { safeGameFeed("movers_shakers_games") } }

            GamesWave1Pools(
                whatWerePlaying = whatD.await(),
                greatGames = greatD.await(),
                basedOnRecentDownloads = recentD.await(),
                trendingGames = trendingD.await(),
                topFreeGames = topFreeD.await()
            )
        }
    }

    /**
     * Fetches Wave 2 lower-scroll game shelves throttled to at most 3 concurrent
     * `gplayapi` requests.
     */
    suspend fun fetchWave2(): GamesWave2Pools = withContext(Dispatchers.IO) {
        val gate = Semaphore(MAX_CONCURRENT_PLAY_SHELVES)
        val playRepo = repository as? PlayAppRepository
        coroutineScope {
            val arcadeStreamD = async { gate.withPermit { safeGameFeed("arcade") } }
            val arcadeCuratedD = async {
                if (playRepo != null) {
                    gate.withPermit {
                        runCatching { playRepo.fetchMetadataBatch(ARCADE_STYLE_PACKAGES).values.toList() }
                            .getOrDefault(emptyList())
                            .filter { isGeneralArcadeEligible(it) && !it.iconUrl.isNullOrBlank() }
                    }
                } else {
                    emptyList()
                }
            }
            val moreD = async { gate.withPermit { safeGameFeed("games_shelf:more_you_might_like") } }
            val blastsD = async { gate.withPermit { safeGameFeed("games_shelf:blasts_from_the_past") } }
            val hotD = async { gate.withPermit { safeGameFeed("games_shelf:best_of_whats_hot") } }
            val updatesD = async { gate.withPermit { safeGameFeed("games_shelf:new_updates") } }
            val newLoveD = async { gate.withPermit { safeGameFeed("games_shelf:new_games_we_love") } }
            val indieD = async { gate.withPermit { safeGameFeed("games_shelf:indie_games_we_love") } }

            val curatedArcade = arcadeCuratedD.await()
            val streamArcade = arcadeStreamD.await()
            val indieList = indieD.await()
            val combinedArcade = deduplicateFranchiseVariants(
                (curatedArcade + indieList.take(4) + streamArcade).distinctBy { it.packageName }
            )

            GamesWave2Pools(
                arcadePicksForYou = combinedArcade,
                moreGamesYouMightLike = moreD.await(),
                blastsFromThePast = blastsD.await(),
                bestOfWhatsHot = hotD.await(),
                bestGamesWithNewUpdates = updatesD.await(),
                newGamesWeLove = newLoveD.await(),
                indieGamesWeLove = indieList
            )
        }
    }

    suspend fun fetchAvailableUpdatesCount(): Int = withContext(Dispatchers.IO) {
        runCatching { repository.getAvailableUpdates().size }.getOrDefault(0)
    }

    private suspend fun safeGameFeed(feedKey: String): List<AppInfo> {
        val raw = runCatching { repository.browseFeed(feedKey).apps }.getOrDefault(emptyList())
        return withContext(Dispatchers.Default) {
            deduplicateFranchiseVariants(
                raw.filter { isGeneralArcadeEligible(it) && !it.iconUrl.isNullOrBlank() }
                    .distinctBy { it.packageName }
            )
        }
    }

    companion object {
        private const val MAX_CONCURRENT_PLAY_SHELVES = 3

        private val ARCADE_STYLE_PACKAGES = listOf(
            "com.poncle.vampiresurvivors",
            "com.noodlecake.altosodyssey",
            "com.Playdigious.DeadCells.Mobile",
            "com.chucklefish.stardewvalley",
            "com.ustwo.monumentvalley2",
            "nz.co.codepoint.minimetro",
            "com.playstack.balatro.android",
            "com.Ironhidegames.android.kingdomrush",
            "com.devolverdigital.reigns",
            "com.bscotch.crashlands",
            "com.playdead.limbo.full",
            "com.frogmind.badland",
            "midjiwan.ao.aok",
            "com.tgc.sky.android"
        )
    }
}

/**
 * Pure off-main curator enforcing Hero Pool Guarantee (4-6 crisp cards), 6-10+ Event cards,
 * daily + pull-to-refresh rotation, strict adjacent & global cross-shelf deduplication,
 * franchise deduplication, paid+free interleaving, and 15+ ranked Top Free Games.
 */
internal object GamesFeedCurator {

    internal data class EditorialRotationResult(
        val rotatedEditorial: MatchedAppleEditorial,
        val nextShownHeroPkgs: List<String>,
        val nextShownEventPkgs: List<String>
    )

    fun mergeMatchedPools(
        fresh: MatchedAppleEditorial,
        existing: MatchedAppleEditorial
    ): MatchedAppleEditorial {
        val mergedHeroes = (fresh.heroes + existing.heroes)
            .filter { it.apple.artworkUrl.isNotBlank() && isGameOnly(it.playApp) }
            .distinctBy { it.playApp.packageName }

        val mergedEvents = ArrayList<MatchedAppleEvent>()
        val eventIndexByPkg = HashMap<String, Int>()
        for (item in (fresh.events + existing.events)) {
            if (item.apple.artworkUrl.isBlank() || !isGameOnly(item.playApp)) continue
            val pkg = item.playApp.packageName
            val prevIdx = eventIndexByPkg[pkg]
            if (prevIdx == null) {
                eventIndexByPkg[pkg] = mergedEvents.size
                mergedEvents += item
            } else {
                val prevHappening = mergedEvents[prevIdx].apple.statusEyebrow.contains("HAPPENING", ignoreCase = true)
                val nextHappening = item.apple.statusEyebrow.contains("HAPPENING", ignoreCase = true)
                if (!prevHappening && nextHappening) {
                    mergedEvents[prevIdx] = item
                }
            }
        }
        return MatchedAppleEditorial(heroes = mergedHeroes, events = mergedEvents)
    }

    fun rotateAppleEditorialPool(
        pool: MatchedAppleEditorial,
        daySeed: Long,
        forceRotateUnshown: Boolean,
        previousShownHeroPkgs: List<String>,
        previousShownEventPkgs: List<String>
    ): EditorialRotationResult {
        val dailyHeroes = pool.heroes
            .filter { it.apple.artworkUrl.isNotBlank() && isGameOnly(it.playApp) }
            .distinctBy { it.playApp.packageName }
            .rotateByDay(daySeed)
        val dailyEvents = pool.events
            .filter { it.apple.artworkUrl.isNotBlank() && isGameOnly(it.playApp) }
            .distinctBy { it.playApp.packageName }
            .rotateByDay(daySeed * 3L + 1L)

        if (dailyHeroes.isEmpty() && dailyEvents.isEmpty()) {
            return EditorialRotationResult(
                rotatedEditorial = MatchedAppleEditorial(),
                nextShownHeroPkgs = emptyList(),
                nextShownEventPkgs = emptyList()
            )
        }

        val heroBatchTarget = 6
        val (orderedHeroes, nextHeroHistory) = if (forceRotateUnshown && dailyHeroes.size > 1) {
            val prevSet = previousShownHeroPkgs.toSet()
            val lastBatch = previousShownHeroPkgs.takeLast(heroBatchTarget).toSet()
            val unshown = dailyHeroes.filter { it.playApp.packageName !in prevSet }
            val ordered = if (unshown.size >= minOf(4, dailyHeroes.size)) {
                unshown + dailyHeroes.filter { it.playApp.packageName in prevSet }
            } else {
                val notLastBatch = dailyHeroes.filter { it.playApp.packageName !in lastBatch }
                (unshown + notLastBatch + dailyHeroes.filter { it.playApp.packageName in lastBatch })
                    .distinctBy { it.playApp.packageName }
            }
            val batchPkgs = ordered.take(heroBatchTarget).map { it.playApp.packageName }
            val resetHistory = unshown.size < minOf(4, dailyHeroes.size)
            val updatedHistory = if (resetHistory) {
                batchPkgs
            } else {
                (previousShownHeroPkgs + batchPkgs).distinct().takeLast(24)
            }
            ordered to updatedHistory
        } else {
            val ordered = if (previousShownHeroPkgs.isNotEmpty()) {
                val lastBatch = previousShownHeroPkgs.takeLast(heroBatchTarget)
                val byPkg = dailyHeroes.associateBy { it.playApp.packageName }
                val pinned = lastBatch.mapNotNull { byPkg[it] }
                val pinnedSet = pinned.mapTo(HashSet()) { it.playApp.packageName }
                pinned + dailyHeroes.filterNot { it.playApp.packageName in pinnedSet }
            } else {
                dailyHeroes
            }
            val initialHistory = previousShownHeroPkgs.ifEmpty {
                ordered.take(heroBatchTarget).map { it.playApp.packageName }
            }
            ordered to initialHistory
        }

        val leadingHeroPkgs = orderedHeroes.take(heroBatchTarget).mapTo(HashSet()) { it.playApp.packageName }
        val nonHeroEvents = dailyEvents.filterNot { it.playApp.packageName in leadingHeroPkgs }

        val eventBatchTarget = 10
        val (orderedEvents, nextEventHistory) = if (forceRotateUnshown && nonHeroEvents.size > 1) {
            val (happeningPool, otherPool) = nonHeroEvents.partition {
                it.apple.statusEyebrow.contains("HAPPENING NOW", ignoreCase = true)
            }
            val rotatedHappening = prioritizeUnshownBucket(happeningPool, previousShownEventPkgs, 5) { it.playApp.packageName }
            val rotatedOther = prioritizeUnshownBucket(otherPool, previousShownEventPkgs, 5) { it.playApp.packageName }
            val combined = (rotatedHappening + rotatedOther).distinctBy { it.playApp.packageName }
            val batchPkgs = combined.take(eventBatchTarget).map { it.playApp.packageName }
            val prevSet = previousShownEventPkgs.toSet()
            val remainingUnshown = nonHeroEvents.count { it.playApp.packageName !in prevSet }
            val updatedHistory = if (remainingUnshown < minOf(6, nonHeroEvents.size)) {
                batchPkgs
            } else {
                (previousShownEventPkgs + batchPkgs).distinct().takeLast(32)
            }
            combined to updatedHistory
        } else {
            val (happeningPool, otherPool) = nonHeroEvents.partition {
                it.apple.statusEyebrow.contains("HAPPENING NOW", ignoreCase = true)
            }
            val combined = (happeningPool + otherPool).distinctBy { it.playApp.packageName }
            val initialHistory = previousShownEventPkgs.ifEmpty {
                combined.take(eventBatchTarget).map { it.playApp.packageName }
            }
            combined to initialHistory
        }

        return EditorialRotationResult(
            rotatedEditorial = MatchedAppleEditorial(
                heroes = orderedHeroes,
                events = orderedEvents
            ),
            nextShownHeroPkgs = nextHeroHistory,
            nextShownEventPkgs = nextEventHistory
        )
    }

    fun curateSnapshot(
        w1: GamesWave1Pools,
        w2: GamesWave2Pools,
        localCatalog: List<AppInfo>,
        activeEditorial: MatchedAppleEditorial,
        matchedPool: MatchedAppleEditorial,
        shownHeroPkgs: List<String>,
        shownEventPkgs: List<String>,
        updatesCount: Int,
        daySeed: Long
    ): GamesTabSnapshot {
        val localGames = deduplicateFranchiseVariants(
            localCatalog.filter { isGeneralArcadeEligible(it) && !it.iconUrl.isNullOrBlank() }
                .sortedByDescending { showcasePopularityScore(it) }
        )

        val fallbackPool = deduplicateFranchiseVariants(
            (w1.whatWerePlaying + w1.greatGames + w1.topFreeGames + w1.trendingGames +
                w1.basedOnRecentDownloads + w2.moreGamesYouMightLike + w2.bestOfWhatsHot +
                w2.newGamesWeLove + w2.indieGamesWeLove + w2.arcadePicksForYou +
                w2.bestGamesWithNewUpdates + w2.blastsFromThePast + localGames)
                .filter { isGeneralArcadeEligible(it) && !it.iconUrl.isNullOrBlank() }
                .distinctBy { it.packageName }
        )

        // 1. Hero Editorial Carousel (target 4-6 crisp full-bleed cards; Hero Pool Guarantee)
        val heroes = ArrayList<GamesHeroRecord>(6)
        val heroPkgs = HashSet<String>()
        val heroFranchises = HashSet<String>()

        for (matched in activeEditorial.heroes) {
            if (heroes.size >= 6) break
            val art = matched.apple.artworkUrl.trim()
            if (art.isBlank() || !isGameOnly(matched.playApp)) continue
            if (!heroPkgs.add(matched.playApp.packageName)) continue
            heroFranchises += canonicalFranchiseKey(matched.playApp.name)
            heroes += GamesHeroRecord(
                app = matched.playApp,
                eyebrow = matched.apple.eyebrow.trim().ifBlank { "FEATURED" },
                headline = matched.apple.headline.trim().ifBlank { cleanDisplayName(matched.playApp.name) },
                subtitle = matched.apple.subtitle.trim().ifBlank { formatGameGenreLabel(matched.playApp.category) },
                artworkUrl = art,
                artworkBgColorArgb = matched.apple.artworkBgColorArgb,
                isAppleEditorial = true
            )
        }

        // Hero Pool Guarantee: if fewer than 4 Android-matched Hero cards remain, promote extra unused
        // Android-matched Apple Game Event artworks into Hero cards before any Play fallback.
        if (heroes.size < 4) {
            val allEventCandidates = (activeEditorial.events + matchedPool.events)
                .distinctBy { it.playApp.packageName }
            for (event in allEventCandidates) {
                if (heroes.size >= 4) break
                val art = event.apple.artworkUrl.trim()
                if (art.isBlank() || !isGameOnly(event.playApp)) continue
                if (!heroPkgs.add(event.playApp.packageName)) continue
                heroFranchises += canonicalFranchiseKey(event.playApp.name)
                heroes += GamesHeroRecord(
                    app = event.playApp,
                    eyebrow = event.apple.statusEyebrow.trim().ifBlank { event.apple.badge.trim() }.ifBlank { "HAPPENING NOW" },
                    headline = event.apple.title.trim().ifBlank { cleanDisplayName(event.playApp.name) },
                    subtitle = event.apple.subtitle.trim().ifBlank { formatGameGenreLabel(event.playApp.category) },
                    artworkUrl = art,
                    artworkBgColorArgb = event.apple.artworkBgColorArgb,
                    isAppleEditorial = true
                )
            }
        }

        // Offline/no-Apple fallback: promote only Play games with verified non-icon featureGraphicUrl
        if (heroes.size < 4) {
            val playHeroCandidates = fallbackPool
                .filter { hasFeatureGraphic(it) && it.packageName !in heroPkgs }
                .sortedByDescending { showcasePopularityScore(it) }
                .rotateByDay(daySeed % 4L)
            for (app in playHeroCandidates) {
                if (heroes.size >= 4) break
                val art = app.featureGraphicUrl?.trim()?.takeIf { it.isNotBlank() && !samePlayAsset(it, app.iconUrl) }
                    ?: continue
                if (!heroPkgs.add(app.packageName)) continue
                heroFranchises += canonicalFranchiseKey(app.name)
                heroes += GamesHeroRecord(
                    app = app,
                    eyebrow = if (app.changelog.isNotBlank()) "NEW UPDATE" else "FEATURED GAME",
                    headline = cleanDisplayName(app.name),
                    subtitle = app.summary.takeIf { it.length in 8..44 } ?: formatGameGenreLabel(app.category),
                    artworkUrl = art,
                    artworkBgColorArgb = null,
                    isAppleEditorial = false
                )
            }
        }

        // Fast Play screenshot fallback so Phase 1 paints rich hero cards even before Apple/detail graphics land.
        if (heroes.size < 4) {
            val screenshotHeroCandidates = fallbackPool
                .filter { app ->
                    app.packageName !in heroPkgs &&
                        app.screenshots.any { it.isNotBlank() && !samePlayAsset(it, app.iconUrl) }
                }
                .sortedByDescending { showcasePopularityScore(it) }
                .rotateByDay(daySeed % 4L)
            for (app in screenshotHeroCandidates) {
                if (heroes.size >= 4) break
                val rawShot = app.screenshots.firstOrNull { it.isNotBlank() && !samePlayAsset(it, app.iconUrl) }
                    ?: continue
                val art = upgradePlayImageUrl(rawShot, 1080)
                if (!heroPkgs.add(app.packageName)) continue
                heroFranchises += canonicalFranchiseKey(app.name)
                heroes += GamesHeroRecord(
                    app = app,
                    eyebrow = if (app.changelog.isNotBlank()) "NEW UPDATE" else "FEATURED GAME",
                    headline = cleanDisplayName(app.name),
                    subtitle = app.summary.takeIf { it.length in 8..44 } ?: formatGameGenreLabel(app.category),
                    artworkUrl = art,
                    artworkBgColorArgb = null,
                    isAppleEditorial = false
                )
            }
        }

        // 2. Events You Might Like (target 6-10+, excluding games already shown in Hero carousel)
        val events = ArrayList<GamesEventRecord>(10)
        val eventPkgs = HashSet<String>()
        val eventSources = (activeEditorial.events + matchedPool.events).distinctBy { it.playApp.packageName }
        for (matched in eventSources) {
            if (events.size >= 10) break
            val art = matched.apple.artworkUrl.trim()
            if (art.isBlank() || !isGameOnly(matched.playApp)) continue
            if (matched.playApp.packageName in heroPkgs) continue
            if (!eventPkgs.add(matched.playApp.packageName)) continue
            val kind = matched.apple.badge.trim().ifBlank { "SPECIAL EVENT" }
            val rawStatus = matched.apple.statusEyebrow.trim().ifBlank { "HAPPENING NOW" }
            val status = if (rawStatus.equals(kind, ignoreCase = true)) "HAPPENING NOW" else rawStatus
            events += GamesEventRecord(
                app = matched.playApp,
                statusLabel = status,
                eventKind = kind,
                eventTitle = matched.apple.title.trim().ifBlank { cleanDisplayName(matched.playApp.name) },
                eventSubtitle = matched.apple.subtitle.trim().ifBlank { formatGameGenreLabel(matched.playApp.category) },
                artworkUrl = art,
                artworkBgColorArgb = matched.apple.artworkBgColorArgb,
                isAppleEditorial = true
            )
        }

        if (events.size < 6) {
            val fallbackEventPool = (w2.bestGamesWithNewUpdates + w2.bestOfWhatsHot + fallbackPool)
                .filter { hasFeatureGraphic(it) && it.packageName !in heroPkgs && it.packageName !in eventPkgs }
                .distinctBy { it.packageName }
            for (app in fallbackEventPool) {
                if (events.size >= 6) break
                val art = app.featureGraphicUrl?.trim()?.takeIf { it.isNotBlank() && !samePlayAsset(it, app.iconUrl) }
                    ?: continue
                if (!eventPkgs.add(app.packageName)) continue
                events += GamesEventRecord(
                    app = app,
                    statusLabel = if (app.changelog.isNotBlank()) "NOW AVAILABLE" else "HAPPENING NOW",
                    eventKind = if (app.changelog.isNotBlank()) "MAJOR UPDATE" else "SPECIAL EVENT",
                    eventTitle = cleanDisplayName(app.name),
                    eventSubtitle = app.summary.takeIf { it.length in 8..48 } ?: formatGameGenreLabel(app.category),
                    artworkUrl = art,
                    artworkBgColorArgb = null,
                    isAppleEditorial = false
                )
            }
        }

        // Fast Play screenshot fallback so Phase 1 paints rich hero cards even before Apple/detail graphics land.
        if (heroes.size < 4) {
            val screenshotHeroCandidates = fallbackPool
                .filter { app ->
                    app.packageName !in heroPkgs &&
                        app.screenshots.any { it.isNotBlank() && !samePlayAsset(it, app.iconUrl) }
                }
                .sortedByDescending { showcasePopularityScore(it) }
                .rotateByDay(daySeed % 4L)
            for (app in screenshotHeroCandidates) {
                if (heroes.size >= 4) break
                val rawShot = app.screenshots.firstOrNull { it.isNotBlank() && !samePlayAsset(it, app.iconUrl) }
                    ?: continue
                val art = upgradePlayImageUrl(rawShot, 1080)
                if (!heroPkgs.add(app.packageName)) continue
                heroFranchises += canonicalFranchiseKey(app.name)
                heroes += GamesHeroRecord(
                    app = app,
                    eyebrow = if (app.changelog.isNotBlank()) "NEW UPDATE" else "FEATURED GAME",
                    headline = cleanDisplayName(app.name),
                    subtitle = app.summary.takeIf { it.length in 8..44 } ?: formatGameGenreLabel(app.category),
                    artworkUrl = art,
                    artworkBgColorArgb = null,
                    isAppleEditorial = false
                )
            }
        }

        // 3. Deduplicated 12 Game Shelves (9-12 per shelf, 15+ ranked Top Free Games)
        val shelfHistory = ArrayDeque<Set<String>>(3)
        val globalUsedCount = HashMap<String, Int>()

        fun commitShelf(apps: List<AppInfo>): List<AppInfo> {
            val clean = apps.distinctBy { it.packageName }
            if (shelfHistory.size >= 2) shelfHistory.removeFirst()
            shelfHistory.addLast(clean.mapTo(HashSet()) { it.packageName })
            clean.forEach { app ->
                globalUsedCount[app.packageName] = (globalUsedCount[app.packageName] ?: 0) + 1
            }
            return clean
        }

        fun pickShelf(
            primary: List<AppInfo>,
            secondary: List<AppInfo> = emptyList(),
            count: Int = 12,
            minCount: Int = 9,
            preferCuratedOrder: Boolean = false,
            allowPaidMix: Boolean = false,
            excludedPackages: Set<String> = emptySet(),
            filter: (AppInfo) -> Boolean = { isGeneralArcadeEligible(it) && !it.iconUrl.isNullOrBlank() }
        ): List<AppInfo> {
            val adjacentBlocked = HashSet<String>()
            shelfHistory.forEach { adjacentBlocked.addAll(it) }

            val merged = deduplicateFranchiseVariants(
                (primary + secondary + fallbackPool)
                    .filter(filter)
                    .distinctBy { it.packageName }
            )
            val eligible = if (excludedPackages.isEmpty()) merged else merged.filterNot { it.packageName in excludedPackages }

            val tier1 = eligible.filter { it.packageName !in adjacentBlocked && (globalUsedCount[it.packageName] ?: 0) == 0 }
            val tier2 = eligible.filter { it.packageName !in adjacentBlocked && (globalUsedCount[it.packageName] ?: 0) > 0 }
            val notAdjacent = eligible.filter { it.packageName !in adjacentBlocked }

            val selected = ArrayList<AppInfo>(count)
            val pickedPkgs = HashSet<String>()
            fun addFrom(source: List<AppInfo>, limit: Int = count) {
                for (app in source) {
                    if (selected.size >= limit) break
                    if (pickedPkgs.add(app.packageName)) selected += app
                }
            }

            if (preferCuratedOrder) {
                addFrom(notAdjacent, count)
            } else {
                addFrom(tier1, count)
                if (selected.size < minCount) addFrom(tier2, count)
            }
            if (selected.size < minCount) addFrom(eligible, count)
            if (selected.size < minCount && excludedPackages.isNotEmpty()) {
                addFrom(merged.filter { it.packageName !in adjacentBlocked }, minCount)
                if (selected.size < minCount) addFrom(merged, minCount)
            }

            val ordered = if (allowPaidMix) {
                val paid = selected.filter { !it.isFree && !it.formattedPrice.isNullOrBlank() }
                val free = selected.filterNot { !it.isFree && !it.formattedPrice.isNullOrBlank() }
                val mixed = ArrayList<AppInfo>(selected.size)
                var pi = 0
                var fi = 0
                while (pi < paid.size || fi < free.size) {
                    if (fi < free.size) mixed += free[fi++]
                    if (pi < paid.size) mixed += paid[pi++]
                    if (fi < free.size) mixed += free[fi++]
                }
                mixed
            } else {
                selected
            }
            return commitShelf(ordered)
        }

        val whatWerePlaying = pickShelf(
            primary = w1.whatWerePlaying,
            secondary = w1.greatGames,
            count = 12,
            minCount = 9,
            excludedPackages = heroPkgs
        )

        val greatGames = pickShelf(
            primary = w1.greatGames.filter { !it.hasRealRatings || it.rating >= 4.1f },
            secondary = w1.whatWerePlaying,
            count = 12,
            minCount = 9,
            excludedPackages = heroPkgs
        )

        val basedOnRecentDownloads = pickShelf(
            primary = w1.basedOnRecentDownloads,
            secondary = w1.greatGames,
            count = 12,
            minCount = 9,
            preferCuratedOrder = true
        )

        val trendingGames = pickShelf(
            primary = w1.trendingGames,
            secondary = w1.topFreeGames,
            count = 12,
            minCount = 9
        )

        val arcadePicksForYou = pickShelf(
            primary = w2.arcadePicksForYou,
            secondary = w2.indieGamesWeLove,
            count = 12,
            minCount = 9,
            preferCuratedOrder = true
        )

        val moreGamesYouMightLike = pickShelf(
            primary = w2.moreGamesYouMightLike,
            secondary = w1.greatGames,
            count = 12,
            minCount = 9
        )

        // Top Free Games: 15+ strictly free games with sequential chartRank = 1..N
        val freeFilter: (AppInfo) -> Boolean = { app ->
            isGeneralArcadeEligible(app) &&
                !app.iconUrl.isNullOrBlank() &&
                (app.isFree || app.formattedPrice.isNullOrBlank() || app.formattedPrice.equals("Free", ignoreCase = true))
        }
        val topFreePicked = pickShelf(
            primary = w1.topFreeGames,
            secondary = w1.trendingGames + fallbackPool,
            count = 18,
            minCount = 15,
            preferCuratedOrder = true,
            filter = freeFilter
        ).mapIndexed { index, app -> app.copy(chartRank = index + 1) }

        val blastsFromThePast = pickShelf(
            primary = w2.blastsFromThePast,
            secondary = w1.greatGames,
            count = 12,
            minCount = 9,
            preferCuratedOrder = true
        )

        val bestOfWhatsHot = pickShelf(
            primary = w2.bestOfWhatsHot,
            secondary = w1.trendingGames,
            count = 12,
            minCount = 9
        )

        val bestGamesWithNewUpdates = pickShelf(
            primary = w2.bestGamesWithNewUpdates,
            secondary = w1.whatWerePlaying,
            count = 12,
            minCount = 9,
            excludedPackages = eventPkgs
        )

        val newGamesWeLove = pickShelf(
            primary = w2.newGamesWeLove,
            secondary = w2.indieGamesWeLove,
            count = 12,
            minCount = 9,
            allowPaidMix = true
        )

        val indieGamesWeLove = pickShelf(
            primary = w2.indieGamesWeLove,
            secondary = w2.arcadePicksForYou,
            count = 12,
            minCount = 9,
            preferCuratedOrder = true
        )

        return GamesTabSnapshot(
            savedAtMs = System.currentTimeMillis(),
            lastDaySeed = daySeed,
            shownHeroPkgs = shownHeroPkgs,
            shownEventPkgs = shownEventPkgs,
            matchedEditorial = matchedPool,
            heroEditorialCards = heroes,
            whatWerePlaying = whatWerePlaying,
            greatGames = greatGames,
            basedOnRecentDownloads = basedOnRecentDownloads,
            trendingGames = trendingGames,
            arcadePicksForYou = arcadePicksForYou,
            moreGamesYouMightLike = moreGamesYouMightLike,
            topFreeGames = topFreePicked,
            blastsFromThePast = blastsFromThePast,
            eventsYouMightLike = events,
            bestOfWhatsHot = bestOfWhatsHot,
            bestGamesWithNewUpdates = bestGamesWithNewUpdates,
            newGamesWeLove = newGamesWeLove,
            indieGamesWeLove = indieGamesWeLove,
            updatesCount = updatesCount
        )
    }

    private fun <T> prioritizeUnshownBucket(
        items: List<T>,
        shownHistory: List<String>,
        desiredCount: Int,
        pkgOf: (T) -> String
    ): List<T> {
        if (items.size <= 1) return items
        val prevSet = shownHistory.toSet()
        val lastBatch = shownHistory.takeLast(desiredCount * 2).toSet()
        val unshown = items.filter { pkgOf(it) !in prevSet }
        if (unshown.size >= minOf(desiredCount, items.size)) {
            return unshown + items.filter { pkgOf(it) in prevSet }
        }
        val notLastBatch = items.filter { pkgOf(it) !in lastBatch }
        return (unshown + notLastBatch + items.filter { pkgOf(it) in lastBatch })
            .distinctBy(pkgOf)
    }

    private fun <T> List<T>.rotateByDay(shiftRaw: Long): List<T> {
        if (size <= 1) return this
        val shift = ((shiftRaw % size) + size).toInt() % size
        return if (shift == 0) this else drop(shift) + take(shift)
    }
}

/**
 * Atomic on-disk persistence store (`games_tab_snapshot_v1.json`) for the ENTIRE
 * Games tab state (Heroes + Events + all 12 shelves + matched Apple pool + rotation history)
 * so cold-starting `Games` renders immediately in 0ms with ZERO empty boxes.
 */
internal class GamesTabDiskStore(
    private val storageDir: File
) {
    private val storeFile: File get() = File(storageDir, FILE_NAME)

    fun clear() {
        runCatching { storeFile.delete() }
    }

    fun load(): GamesTabSnapshot? = runCatching {
        val file = storeFile
        if (!file.exists() || !file.isFile) return null
        val raw = file.readText(Charsets.UTF_8)
        if (raw.isBlank()) return null
        val root = JsonParser.parseString(raw).asJsonObject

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
        val lastDaySeed = root.longOrNull("lastDaySeed") ?: 0L
        val updatesCount = root.intOrNull("updatesCount") ?: 0
        val shownHeroPkgs = root.stringList("shownHeroPkgs")
        val shownEventPkgs = root.stringList("shownEventPkgs")

        val matchedHeroes = root.getAsJsonArray("matchedHeroes")?.mapNotNull(::parseMatchedHero).orEmpty()
        val matchedEvents = root.getAsJsonArray("matchedEvents")?.mapNotNull(::parseMatchedEvent).orEmpty()

        val heroes = root.getAsJsonArray("heroEditorialCards")?.mapNotNull(::parseHeroCard)
            ?.filter { it.artworkUrl.isNotBlank() && isGameOnly(it.app) }
            .orEmpty()
        val events = root.getAsJsonArray("eventsYouMightLike")?.mapNotNull(::parseEventCard)
            ?.filter { it.artworkUrl.isNotBlank() && isGameOnly(it.app) }
            .orEmpty()

        val whatWerePlaying = root.appList("whatWerePlaying")
        val greatGames = root.appList("greatGames")
        val basedOnRecentDownloads = root.appList("basedOnRecentDownloads")
        val trendingGames = root.appList("trendingGames")
        val arcadePicksForYou = root.appList("arcadePicksForYou")
        val moreGamesYouMightLike = root.appList("moreGamesYouMightLike")
        val topFreeGames = root.appList("topFreeGames")
        val blastsFromThePast = root.appList("blastsFromThePast")
        val bestOfWhatsHot = root.appList("bestOfWhatsHot")
        val bestGamesWithNewUpdates = root.appList("bestGamesWithNewUpdates")
        val newGamesWeLove = root.appList("newGamesWeLove")
        val indieGamesWeLove = root.appList("indieGamesWeLove")

        if (heroes.isEmpty() && whatWerePlaying.isEmpty() && topFreeGames.isEmpty()) {
            return null
        }

        GamesTabSnapshot(
            savedAtMs = savedAtMs,
            lastDaySeed = lastDaySeed,
            shownHeroPkgs = shownHeroPkgs,
            shownEventPkgs = shownEventPkgs,
            matchedEditorial = MatchedAppleEditorial(heroes = matchedHeroes, events = matchedEvents),
            heroEditorialCards = heroes,
            whatWerePlaying = whatWerePlaying,
            greatGames = greatGames,
            basedOnRecentDownloads = basedOnRecentDownloads,
            trendingGames = trendingGames,
            arcadePicksForYou = arcadePicksForYou,
            moreGamesYouMightLike = moreGamesYouMightLike,
            topFreeGames = topFreeGames,
            blastsFromThePast = blastsFromThePast,
            eventsYouMightLike = events,
            bestOfWhatsHot = bestOfWhatsHot,
            bestGamesWithNewUpdates = bestGamesWithNewUpdates,
            newGamesWeLove = newGamesWeLove,
            indieGamesWeLove = indieGamesWeLove,
            updatesCount = updatesCount
        )
    }.onFailure { err ->
        Log.w(TAG, "Failed loading games disk snapshot: ${err.message}")
    }.getOrNull()

    fun save(snapshot: GamesTabSnapshot) {
        if (!snapshot.hasPopulatedContent()) return
        runCatching {
            storageDir.mkdirs()
            val root = JsonObject().apply {
                addProperty("savedAtMs", snapshot.savedAtMs)
                addProperty("lastDaySeed", snapshot.lastDaySeed)
                addProperty("effectiveRegion", RegionManager.effectiveCountryCode())
                addProperty("effectiveLanguage", AppLanguageManager.effectiveLanguageKey())
                addProperty("accountId", GooglePlayAuthManager.activeAccountId.value.orEmpty())
                addProperty("updatesCount", snapshot.updatesCount)
                add("shownHeroPkgs", JsonArray().apply { snapshot.shownHeroPkgs.forEach(::add) })
                add("shownEventPkgs", JsonArray().apply { snapshot.shownEventPkgs.forEach(::add) })
                add("matchedHeroes", JsonArray().apply {
                    snapshot.matchedEditorial.heroes.forEach { add(serializeMatchedHero(it)) }
                })
                add("matchedEvents", JsonArray().apply {
                    snapshot.matchedEditorial.events.forEach { add(serializeMatchedEvent(it)) }
                })
                add("heroEditorialCards", JsonArray().apply {
                    snapshot.heroEditorialCards.filter { it.artworkUrl.isNotBlank() }
                        .forEach { add(serializeHeroCard(it)) }
                })
                add("eventsYouMightLike", JsonArray().apply {
                    snapshot.eventsYouMightLike.filter { it.artworkUrl.isNotBlank() }
                        .forEach { add(serializeEventCard(it)) }
                })
                add("whatWerePlaying", serializeAppList(snapshot.whatWerePlaying))
                add("greatGames", serializeAppList(snapshot.greatGames))
                add("basedOnRecentDownloads", serializeAppList(snapshot.basedOnRecentDownloads))
                add("trendingGames", serializeAppList(snapshot.trendingGames))
                add("arcadePicksForYou", serializeAppList(snapshot.arcadePicksForYou))
                add("moreGamesYouMightLike", serializeAppList(snapshot.moreGamesYouMightLike))
                add("topFreeGames", serializeAppList(snapshot.topFreeGames))
                add("blastsFromThePast", serializeAppList(snapshot.blastsFromThePast))
                add("bestOfWhatsHot", serializeAppList(snapshot.bestOfWhatsHot))
                add("bestGamesWithNewUpdates", serializeAppList(snapshot.bestGamesWithNewUpdates))
                add("newGamesWeLove", serializeAppList(snapshot.newGamesWeLove))
                add("indieGamesWeLove", serializeAppList(snapshot.indieGamesWeLove))
            }
            val tmp = File(storageDir, "${FILE_NAME}.tmp")
            tmp.writeText(NetworkModule.gson.toJson(root), Charsets.UTF_8)
            val target = storeFile
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }.onFailure { err ->
            Log.w(TAG, "Failed saving games disk snapshot: ${err.message}")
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

    private fun parseAppInfo(elem: JsonElement): AppInfo? {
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
            iconUrl = obj.str("iconUrl"),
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

    private fun serializeMatchedHero(item: MatchedAppleHero): JsonObject = JsonObject().apply {
        add("apple", serializeAppleHero(item.apple))
        add("playApp", serializeAppInfo(item.playApp))
    }

    private fun parseMatchedHero(elem: JsonElement): MatchedAppleHero? {
        if (!elem.isJsonObject) return null
        val obj = elem.asJsonObject
        val apple = parseAppleHero(obj.getAsJsonObject("apple") ?: return null) ?: return null
        val play = parseAppInfo(obj.get("playApp") ?: return null) ?: return null
        return MatchedAppleHero(apple, play)
    }

    private fun serializeMatchedEvent(item: MatchedAppleEvent): JsonObject = JsonObject().apply {
        add("apple", serializeAppleEvent(item.apple))
        add("playApp", serializeAppInfo(item.playApp))
    }

    private fun parseMatchedEvent(elem: JsonElement): MatchedAppleEvent? {
        if (!elem.isJsonObject) return null
        val obj = elem.asJsonObject
        val apple = parseAppleEvent(obj.getAsJsonObject("apple") ?: return null) ?: return null
        val play = parseAppInfo(obj.get("playApp") ?: return null) ?: return null
        return MatchedAppleEvent(apple, play)
    }

    private fun serializeHeroCard(card: GamesHeroRecord): JsonObject = JsonObject().apply {
        add("playApp", serializeAppInfo(card.app))
        addProperty("eyebrow", card.eyebrow)
        addProperty("headline", card.headline)
        addProperty("subtitle", card.subtitle)
        addProperty("artworkUrl", card.artworkUrl)
        if (card.artworkBgColorArgb != null) addProperty("artworkBgColorArgb", card.artworkBgColorArgb)
        addProperty("isAppleEditorial", card.isAppleEditorial)
    }

    private fun parseHeroCard(elem: JsonElement): GamesHeroRecord? {
        if (!elem.isJsonObject) return null
        val obj = elem.asJsonObject
        val artworkUrl = obj.str("artworkUrl")?.takeIf { it.isNotBlank() } ?: return null
        val play = parseAppInfo(obj.get("playApp") ?: return null) ?: return null
        return GamesHeroRecord(
            app = play,
            eyebrow = obj.str("eyebrow").orEmpty(),
            headline = obj.str("headline").orEmpty(),
            subtitle = obj.str("subtitle").orEmpty(),
            artworkUrl = artworkUrl,
            artworkBgColorArgb = obj.longOrNull("artworkBgColorArgb"),
            isAppleEditorial = obj.boolOrNull("isAppleEditorial") ?: true
        )
    }

    private fun serializeEventCard(card: GamesEventRecord): JsonObject = JsonObject().apply {
        add("playApp", serializeAppInfo(card.app))
        addProperty("statusLabel", card.statusLabel)
        addProperty("eventKind", card.eventKind)
        addProperty("eventTitle", card.eventTitle)
        addProperty("eventSubtitle", card.eventSubtitle)
        addProperty("artworkUrl", card.artworkUrl)
        if (card.artworkBgColorArgb != null) addProperty("artworkBgColorArgb", card.artworkBgColorArgb)
        addProperty("isAppleEditorial", card.isAppleEditorial)
    }

    private fun parseEventCard(elem: JsonElement): GamesEventRecord? {
        if (!elem.isJsonObject) return null
        val obj = elem.asJsonObject
        val artworkUrl = obj.str("artworkUrl")?.takeIf { it.isNotBlank() } ?: return null
        val play = parseAppInfo(obj.get("playApp") ?: return null) ?: return null
        return GamesEventRecord(
            app = play,
            statusLabel = obj.str("statusLabel").orEmpty(),
            eventKind = obj.str("eventKind").orEmpty(),
            eventTitle = obj.str("eventTitle").orEmpty(),
            eventSubtitle = obj.str("eventSubtitle").orEmpty(),
            artworkUrl = artworkUrl,
            artworkBgColorArgb = obj.longOrNull("artworkBgColorArgb"),
            isAppleEditorial = obj.boolOrNull("isAppleEditorial") ?: true
        )
    }

    private fun serializeAppleHero(item: AppleEditorialHeroItem): JsonObject = JsonObject().apply {
        addProperty("eyebrow", item.eyebrow)
        addProperty("headline", item.headline)
        addProperty("subtitle", item.subtitle)
        addProperty("appName", item.appName)
        addProperty("developerName", item.developerName)
        addProperty("iosBundleId", item.iosBundleId)
        addProperty("artworkUrl", item.artworkUrl)
        if (item.artworkBgColorArgb != null) addProperty("artworkBgColorArgb", item.artworkBgColorArgb)
    }

    private fun parseAppleHero(obj: JsonObject): AppleEditorialHeroItem? {
        val artworkUrl = obj.str("artworkUrl")?.takeIf { it.isNotBlank() } ?: return null
        val appName = obj.str("appName")?.takeIf { it.isNotBlank() } ?: return null
        return AppleEditorialHeroItem(
            eyebrow = obj.str("eyebrow").orEmpty(),
            headline = obj.str("headline").orEmpty(),
            subtitle = obj.str("subtitle").orEmpty(),
            appName = appName,
            developerName = obj.str("developerName").orEmpty(),
            iosBundleId = obj.str("iosBundleId").orEmpty(),
            artworkUrl = artworkUrl,
            artworkBgColorArgb = obj.longOrNull("artworkBgColorArgb")
        )
    }

    private fun serializeAppleEvent(item: AppleEditorialEventItem): JsonObject = JsonObject().apply {
        addProperty("statusEyebrow", item.statusEyebrow)
        addProperty("badge", item.badge)
        addProperty("title", item.title)
        addProperty("subtitle", item.subtitle)
        addProperty("appName", item.appName)
        addProperty("developerName", item.developerName)
        addProperty("iosBundleId", item.iosBundleId)
        addProperty("artworkUrl", item.artworkUrl)
        if (item.artworkBgColorArgb != null) addProperty("artworkBgColorArgb", item.artworkBgColorArgb)
    }

    private fun parseAppleEvent(obj: JsonObject): AppleEditorialEventItem? {
        val artworkUrl = obj.str("artworkUrl")?.takeIf { it.isNotBlank() } ?: return null
        val appName = obj.str("appName")?.takeIf { it.isNotBlank() } ?: return null
        return AppleEditorialEventItem(
            statusEyebrow = obj.str("statusEyebrow").orEmpty(),
            badge = obj.str("badge").orEmpty(),
            title = obj.str("title").orEmpty(),
            subtitle = obj.str("subtitle").orEmpty(),
            appName = appName,
            developerName = obj.str("developerName").orEmpty(),
            iosBundleId = obj.str("iosBundleId").orEmpty(),
            artworkUrl = artworkUrl,
            artworkBgColorArgb = obj.longOrNull("artworkBgColorArgb")
        )
    }

    private fun JsonObject.appList(key: String): List<AppInfo> =
        getAsJsonArray(key)?.mapNotNull(::parseAppInfo)
            ?.filter { isGameOnly(it) && !it.iconUrl.isNullOrBlank() }
            .orEmpty()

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

    companion object {
        private const val TAG = "GamesDiskStore"
        private const val FILE_NAME = "games_tab_snapshot_v1.json"
    }
}
