package com.ios27.appstore.ui.screens

import android.app.Application
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import coil.imageLoader
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.BrowsePage
import com.ios27.appstore.data.model.ImmutableList
import com.ios27.appstore.data.model.InstallState
import com.ios27.appstore.data.model.canonicalFranchiseKey
import com.ios27.appstore.data.model.canonicalGameGenre
import com.ios27.appstore.data.model.deduplicateFranchiseVariants
import com.ios27.appstore.data.model.emptyImmutableList
import com.ios27.appstore.data.model.formatUniqueArcadeHeadline
import com.ios27.appstore.data.model.hasFeatureGraphic
import com.ios27.appstore.data.model.isGameOnly
import com.ios27.appstore.data.model.isGeneralArcadeEligible
import com.ios27.appstore.data.model.isShowcaseQualityGame
import com.ios27.appstore.data.model.samePlayAsset
import com.ios27.appstore.data.model.selectDiverseGenreGames
import com.ios27.appstore.data.model.showcasePopularityScore
import com.ios27.appstore.data.model.toImmutableList
import com.ios27.appstore.data.model.upgradePlayImageUrl
import com.ios27.appstore.data.network.NetworkMonitor
import com.ios27.appstore.data.remote.NetworkModule
import com.ios27.appstore.data.remote.play.GooglePlayAuthManager
import com.ios27.appstore.data.repository.AppRepository
import com.ios27.appstore.data.repository.PlayAppRepository
import com.ios27.appstore.data.repository.SearchRepository
import com.ios27.appstore.data.settings.AppLanguageManager
import com.ios27.appstore.data.settings.RegionManager
import com.ios27.appstore.data.settings.SettingsRepository
import com.ios27.appstore.installer.root.InstallManager
import com.ios27.appstore.installer.root.InstallPhase
import com.ios27.appstore.installer.root.InstalledPackageMonitor
import com.ios27.appstore.ui.components.ArcadeCollectionCardModel
import com.ios27.appstore.ui.components.ArcadeFeaturedGameModel
import com.ios27.appstore.ui.components.ArcadeHeroBanner
import com.ios27.appstore.ui.components.ArcadePopularShowcaseModel
import com.ios27.appstore.ui.components.ArtworkMediaMetrics
import com.ios27.appstore.ui.components.ArtworkPalette
import com.ios27.appstore.ui.components.cleanHonestGameSubtitle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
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
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt

@Immutable
internal data class ArcadeLiveState(
    val editorsPicks: List<AppInfo> = emptyList(),
    val topArcadeGames: List<AppInfo> = emptyList(),
    val newAndNoteworthy: List<AppInfo> = emptyList(),
    val belovedClassics: List<AppInfo> = emptyList(),
    val multiplayerGames: List<AppInfo> = emptyList(),
    val actionGames: List<AppInfo> = emptyList(),
    val puzzleGames: List<AppInfo> = emptyList(),
    val racingGames: List<AppInfo> = emptyList(),
    val strategyGames: List<AppInfo> = emptyList(),
    val cardGames: List<AppInfo> = emptyList(),
    val adventureGames: List<AppInfo> = emptyList(),
    val sportsGames: List<AppInfo> = emptyList(),
    val familyGames: List<AppInfo> = emptyList(),
    val casualGames: List<AppInfo> = emptyList(),
    val cozyGames: List<AppInfo> = emptyList(),
    val dailyChallenges: List<AppInfo> = emptyList(),
    val recentlyUpdated: List<AppInfo> = emptyList(),
    val gamesForYou: List<AppInfo> = emptyList(),
    val wordGames: List<AppInfo> = emptyList(),
    val grossingGames: List<AppInfo> = emptyList(),
    val showcasePool: List<AppInfo> = emptyList()
)

@Immutable
internal data class Wave1Pools(
    val arcadeStream: List<AppInfo> = emptyList(),
    val editorsPicks: List<AppInfo> = emptyList(),
    val topArcade: List<AppInfo> = emptyList(),
    val newFree: List<AppInfo> = emptyList(),
    val classics: List<AppInfo> = emptyList(),
    val action: List<AppInfo> = emptyList(),
    val puzzle: List<AppInfo> = emptyList(),
    val grossing: List<AppInfo> = emptyList(),
    val multiplayer: List<AppInfo> = emptyList(),
    val racing: List<AppInfo> = emptyList(),
    val strategy: List<AppInfo> = emptyList()
)

@Immutable
internal data class Wave2Pools(
    val multiplayer: List<AppInfo> = emptyList(),
    val racing: List<AppInfo> = emptyList(),
    val strategy: List<AppInfo> = emptyList(),
    val card: List<AppInfo> = emptyList(),
    val adventure: List<AppInfo> = emptyList(),
    val sports: List<AppInfo> = emptyList(),
    val family: List<AppInfo> = emptyList(),
    val casual: List<AppInfo> = emptyList(),
    val cozy: List<AppInfo> = emptyList(),
    val updated: List<AppInfo> = emptyList(),
    val word: List<AppInfo> = emptyList()
)

@Immutable
internal data class ArcadeCuratedUiState(
    val editorsApps: ImmutableList<AppInfo> = emptyImmutableList(),
    val topArcadeApps: ImmutableList<AppInfo> = emptyImmutableList(),
    val newApps: ImmutableList<AppInfo> = emptyImmutableList(),
    val classicsApps: ImmutableList<AppInfo> = emptyImmutableList(),
    val sportsApps: ImmutableList<AppInfo> = emptyImmutableList(),
    val familyApps: ImmutableList<AppInfo> = emptyImmutableList(),
    val cozyApps: ImmutableList<AppInfo> = emptyImmutableList(),
    val puzzleApps: ImmutableList<AppInfo> = emptyImmutableList(),
    val updatedApps: ImmutableList<AppInfo> = emptyImmutableList(),
    val forYouApps: ImmutableList<AppInfo> = emptyImmutableList(),
    val heroBanners: ImmutableList<ArcadeHeroBanner> = emptyImmutableList(),
    val spotlightGame: AppInfo? = null,
    val spotlightArtUrl: String? = null,
    val gameOfTheDay: AppInfo? = null,
    val gameOfTheDayBanner: String? = null,
    val featuredCarouselCards: ImmutableList<ArcadeFeaturedGameModel> = emptyImmutableList(),
    val popularShowcases: ImmutableList<ArcadePopularShowcaseModel> = emptyImmutableList(),
    val exploreCollections: ImmutableList<ArcadeCollectionCardModel> = emptyImmutableList(),
    val prewarmedByCategory: Map<String, ImmutableList<AppInfo>> = emptyMap(),
    val isRefreshing: Boolean = false
)

@Immutable
internal data class ArcadeCategoryUiState(
    val category: String = "All Games",
    val feedKey: String = "arcade",
    val apps: ImmutableList<AppInfo> = emptyImmutableList(),
    val loading: Boolean = false,
    val hasMore: Boolean = false
)

/**
 * Pure off-main curation, genre rotation, deduplication, and `hasCleanEditorialArt`
 * helpers consumed on `Dispatchers.Default` by [ArcadeViewModel].
 */
internal object ArcadeCurator {

    fun heroArtworkUrl(
        app: AppInfo,
        verifiedEditorialMap: Map<String, ArtworkMediaMetrics.VerifiedEditorialArt>,
        verifiedLandscapeMap: Map<String, List<String>>
    ): String? {
        verifiedEditorialMap[app.packageName]
            ?.takeIf { it.isFeatureGraphic && it.url.isNotBlank() && !samePlayAsset(it.url, app.iconUrl) }
            ?.url
            ?.let { return upgradePlayImageUrl(it, 1280) }
        app.featureGraphicUrl
            ?.takeIf { it.isNotBlank() && !samePlayAsset(it, app.iconUrl) }
            ?.let { return upgradePlayImageUrl(it, 1280) }
        verifiedLandscapeMap[app.packageName]?.firstOrNull()?.let { return it }
        return app.screenshots
            .firstOrNull { it.isNotBlank() && !samePlayAsset(it, app.iconUrl) }
            ?.let { upgradePlayImageUrl(it, 1280) }
    }

    fun hasHeroArtwork(
        app: AppInfo,
        verifiedEditorialMap: Map<String, ArtworkMediaMetrics.VerifiedEditorialArt>,
        verifiedLandscapeMap: Map<String, List<String>>
    ): Boolean = heroArtworkUrl(app, verifiedEditorialMap, verifiedLandscapeMap) != null

    fun cleanEditorialUrl(
        app: AppInfo,
        @Suppress("UNUSED_PARAMETER")
        verifiedEditorialMap: Map<String, ArtworkMediaMetrics.VerifiedEditorialArt>,
        verifiedLandscapeMap: Map<String, List<String>>
    ): String? =
        verifiedLandscapeMap[app.packageName]
            ?.firstOrNull { it.isNotBlank() && !samePlayAsset(it, app.iconUrl) }
            ?.let { upgradePlayImageUrl(it, 1280) }

    fun hasCleanEditorialArt(
        app: AppInfo,
        verifiedEditorialMap: Map<String, ArtworkMediaMetrics.VerifiedEditorialArt>,
        verifiedLandscapeMap: Map<String, List<String>>
    ): Boolean = cleanEditorialUrl(app, verifiedEditorialMap, verifiedLandscapeMap) != null

    fun filterCategoryGames(apps: List<AppInfo>, allowEducational: Boolean): List<AppInfo> =
        deduplicateFranchiseVariants(
            apps.filter {
                if (allowEducational) isGameOnly(it) else isGeneralArcadeEligible(it)
            }
        ).take(40)

    fun buildLiveState(w1: Wave1Pools, w2: Wave2Pools): ArcadeLiveState {
        val mergedMultiplayer = (w1.multiplayer + w2.multiplayer).distinctBy { it.packageName }
        val mergedRacing = (w1.racing + w2.racing).distinctBy { it.packageName }
        val mergedStrategy = (w1.strategy + w2.strategy).distinctBy { it.packageName }
        val allGeneral = deduplicateFranchiseVariants(
            (
                w1.grossing + w1.editorsPicks + w1.topArcade + w1.newFree + w1.arcadeStream +
                    w1.classics + w1.action + w1.puzzle +
                    mergedMultiplayer + mergedRacing + mergedStrategy +
                    w2.card + w2.adventure + w2.sports + w2.casual + w2.cozy + w2.updated + w2.word
                ).filter { isGeneralArcadeEligible(it) }.distinctBy { it.packageName }
        )

        val used = HashSet<String>()
        fun takeUnique(vararg pools: List<AppInfo>, count: Int = 12): List<AppInfo> {
            val merged = deduplicateFranchiseVariants(
                pools.flatMap { it }
                    .filter { isGeneralArcadeEligible(it) }
                    .distinctBy { it.packageName }
            )
            val fresh = merged.filterNot { it.packageName in used }.take(count)
            used.addAll(fresh.map { it.packageName })
            return if (fresh.size >= 6) fresh else merged.take(count)
        }

        val editorsSlice = takeUnique(w1.editorsPicks, w1.grossing, w1.arcadeStream, count = 12)
        val topArcadeLeadSet = editorsSlice.take(3).mapTo(HashSet()) { g -> g.packageName }
        val topArcadeSlice = deduplicateFranchiseVariants(
            (w1.topArcade + w1.arcadeStream + allGeneral)
                .filter { isGeneralArcadeEligible(it) }
                .distinctBy { it.packageName }
        )
            .filterNot { it.packageName in topArcadeLeadSet }
            .take(15)
            .ifEmpty { w1.topArcade.take(15) }
        used.addAll(topArcadeSlice.map { it.packageName })

        val newSlice = takeUnique(w1.newFree, w1.arcadeStream, count = 12)
        val classicsSlice = takeUnique(w1.classics, w1.grossing, count = 12)
        val sportsSlice = takeUnique(
            w2.sports,
            allGeneral.filter { it.category.equals("GAME_SPORTS", true) },
            count = 12
        )

        val familyMerged = deduplicateFranchiseVariants(
            (
                w2.family +
                    allGeneral.filter {
                        it.category.equals("GAME_FAMILY", true) || it.category.equals("GAME_CASUAL", true)
                    }
                ).filter { isGameOnly(it) }.distinctBy { it.packageName }
        )
        val familySlice = familyMerged.filterNot { it.packageName in used }.take(12)
            .ifEmpty { familyMerged.take(12) }

        val cozySlice = takeUnique(w2.cozy, w2.casual, count = 12)
        val puzzleSlice = takeUnique(w1.puzzle, w2.word, count = 12)
        val updatedSlice = takeUnique(w2.updated, w1.newFree, count = 12)
        val forYouSlice = takeUnique(w1.arcadeStream.reversed(), w1.grossing, allGeneral.reversed(), count = 12)

        return ArcadeLiveState(
            editorsPicks = editorsSlice,
            topArcadeGames = topArcadeSlice,
            newAndNoteworthy = newSlice,
            belovedClassics = classicsSlice,
            multiplayerGames = (w1.multiplayer + w2.multiplayer).distinctBy { it.packageName }.ifEmpty { w1.action },
            actionGames = w1.action,
            puzzleGames = w1.puzzle,
            racingGames = (w1.racing + w2.racing).distinctBy { it.packageName },
            strategyGames = (w1.strategy + w2.strategy).distinctBy { it.packageName },
            cardGames = w2.card,
            adventureGames = w2.adventure,
            sportsGames = sportsSlice,
            familyGames = familySlice,
            casualGames = w2.casual,
            cozyGames = cozySlice,
            dailyChallenges = puzzleSlice,
            recentlyUpdated = updatedSlice,
            gamesForYou = forYouSlice,
            wordGames = w2.word,
            grossingGames = deduplicateFranchiseVariants(w1.grossing.filter { isGeneralArcadeEligible(it) }),
            showcasePool = allGeneral
        )
    }

    fun selectProbeCandidates(
        liveState: ArcadeLiveState,
        localCatalog: List<AppInfo> = emptyList(),
        excludedFromGamesTabPkgs: Set<String> = emptySet()
    ): List<AppInfo> {
        fun prioritizeFresh(pool: List<AppInfo>): List<AppInfo> {
            if (excludedFromGamesTabPkgs.isEmpty()) return pool
            val fresh = pool.filterNot { it.packageName in excludedFromGamesTabPkgs }
            val overlap = pool.filter { it.packageName in excludedFromGamesTabPkgs }
            return fresh + overlap
        }

        val localGeneral = localCatalog.filter {
            isShowcaseQualityGame(it) && it.name != it.packageName && !it.iconUrl.isNullOrBlank()
        }
        val sortedShowcase = prioritizeFresh(
            deduplicateFranchiseVariants(
                (
                    liveState.grossingGames + liveState.editorsPicks + liveState.belovedClassics +
                        liveState.actionGames + liveState.adventureGames + liveState.strategyGames +
                        liveState.puzzleGames + liveState.racingGames + liveState.sportsGames +
                        liveState.showcasePool + localGeneral
                    )
                    .filter { isShowcaseQualityGame(it) }
                    .distinctBy { it.packageName }
                    .sortedByDescending { showcasePopularityScore(it) }
            )
        )

        val puzzleGenres = setOf("GAME_PUZZLE", "GAME_WORD", "GAME_BOARD")
        val strategyGenres = setOf("GAME_STRATEGY", "GAME_ROLE_PLAYING")

        val multiSeeds = prioritizeFresh(
            deduplicateFranchiseVariants(liveState.multiplayerGames.filter { isShowcaseQualityGame(it) })
        ).take(4)
        val actionSeeds = prioritizeFresh(
            deduplicateFranchiseVariants(
                (liveState.actionGames + liveState.showcasePool)
                    .filter { isShowcaseQualityGame(it) && canonicalGameGenre(it) == "GAME_ACTION" }
                    .distinctBy { it.packageName }
            )
        ).take(4)
        val puzzleSeeds = prioritizeFresh(
            deduplicateFranchiseVariants(
                (liveState.puzzleGames + liveState.wordGames + liveState.showcasePool)
                    .filter { isShowcaseQualityGame(it) && canonicalGameGenre(it) in puzzleGenres }
                    .distinctBy { it.packageName }
            )
        ).take(4)
        val racingSeeds = prioritizeFresh(
            deduplicateFranchiseVariants(
                (liveState.racingGames + liveState.showcasePool)
                    .filter { isShowcaseQualityGame(it) && canonicalGameGenre(it) == "GAME_RACING" }
                    .distinctBy { it.packageName }
            )
        ).take(4)
        val strategySeeds = prioritizeFresh(
            deduplicateFranchiseVariants(
                (liveState.strategyGames + liveState.showcasePool)
                    .filter { isShowcaseQualityGame(it) && canonicalGameGenre(it) in strategyGenres }
                    .distinctBy { it.packageName }
            )
        ).take(4)

        val collectionLeads = (multiSeeds + actionSeeds + puzzleSeeds + racingSeeds + strategySeeds)
            .distinctBy { it.packageName }
        val collectionPkgSet = collectionLeads.mapTo(HashSet()) { it.packageName }
        val diverseGeneral = selectDiverseGenreGames(
            candidates = sortedShowcase.filterNot { it.packageName in collectionPkgSet },
            count = 8,
            maxPerGenre = 2
        )
        return (collectionLeads + diverseGeneral + sortedShowcase)
            .distinctBy { it.packageName }
            .take(28)
    }

    fun curateUiState(
        liveState: ArcadeLiveState,
        localCatalog: List<AppInfo>,
        enrichedGamesMap: Map<String, AppInfo>,
        verifiedEditorialMap: Map<String, ArtworkMediaMetrics.VerifiedEditorialArt>,
        verifiedLandscapeMap: Map<String, List<String>>,
        daySeed: Long,
        isRefreshing: Boolean,
        excludedFromGamesTabPkgs: Set<String> = emptySet(),
        verifiedCollectionFallbackMap: Map<String, String> = emptyMap()
    ): ArcadeCuratedUiState {
        val localGeneralGames = deduplicateFranchiseVariants(
            localCatalog.filter {
                isGeneralArcadeEligible(it) &&
                    it.name != it.packageName &&
                    !it.iconUrl.isNullOrBlank()
            }.sortedByDescending { showcasePopularityScore(it) }
        )
        val localFamilyGames = deduplicateFranchiseVariants(
            localCatalog.filter {
                isGameOnly(it) &&
                    it.name != it.packageName &&
                    !it.iconUrl.isNullOrBlank()
            }
        )

        val editorsApps = liveState.editorsPicks.ifEmpty { localGeneralGames.take(12) }
        val topArcadeApps = liveState.topArcadeGames.ifEmpty { localGeneralGames.take(15) }
        val newApps = liveState.newAndNoteworthy.ifEmpty {
            localGeneralGames.drop(2).ifEmpty { localGeneralGames }.take(12)
        }
        val classicsApps = liveState.belovedClassics.ifEmpty {
            localGeneralGames.drop(3).ifEmpty { localGeneralGames }.take(12)
        }
        val sportsApps = liveState.sportsGames.ifEmpty {
            localGeneralGames.filter { it.category.contains("SPORT", true) }
                .ifEmpty { localGeneralGames.take(12) }
        }
        val familyApps = liveState.familyGames.ifEmpty {
            localFamilyGames.filter {
                it.category.contains("FAMILY", true) || it.category.contains("EDUCATIONAL", true)
            }.ifEmpty { localFamilyGames.drop(4).ifEmpty { localFamilyGames }.take(12) }
        }
        val cozyApps = liveState.cozyGames.ifEmpty {
            localGeneralGames.filter {
                it.category.contains("CASUAL", true) || it.category.contains("SIMULATION", true)
            }.ifEmpty { localGeneralGames.drop(5).ifEmpty { localGeneralGames }.take(12) }
        }
        val puzzleApps = liveState.dailyChallenges.ifEmpty {
            localGeneralGames.filter {
                it.category.contains("PUZZLE", true) || it.category.contains("WORD", true)
            }.ifEmpty { localGeneralGames.drop(6).ifEmpty { localGeneralGames }.take(12) }
        }
        val updatedApps = liveState.recentlyUpdated.ifEmpty {
            localGeneralGames.sortedByDescending { it.updatedAt }.take(12)
        }
        val forYouApps = liveState.gamesForYou.ifEmpty { localGeneralGames.reversed().take(12) }

        val mergedShowcase = deduplicateFranchiseVariants(
            (
                liveState.grossingGames + liveState.editorsPicks + liveState.belovedClassics +
                    liveState.actionGames + liveState.adventureGames + liveState.strategyGames +
                    liveState.puzzleGames + liveState.racingGames + liveState.sportsGames +
                    liveState.showcasePool + editorsApps + classicsApps + localGeneralGames
                )
                .map { app -> enrichedGamesMap[app.packageName] ?: app }
                .filter { isShowcaseQualityGame(it) }
                .distinctBy { it.packageName }
                .sortedByDescending { app ->
                    val edit = verifiedEditorialMap[app.packageName]
                    val hasLand = !verifiedLandscapeMap[app.packageName].isNullOrEmpty()
                    val artBoost = when {
                        hasLand -> 28.0
                        edit != null && !edit.isFeatureGraphic -> 24.0
                        app.screenshots.isNotEmpty() -> 10.0
                        hasFeatureGraphic(app) -> 4.0
                        else -> -25.0
                    }
                    showcasePopularityScore(app) + artBoost
                }
        )
        val topTier = mergedShowcase.take(18).rotateByDay(daySeed % 5L)
        val showcaseCandidates = (topTier + mergedShowcase.drop(18)).distinctBy { it.packageName }

        val heroCandidates = mergedShowcase
            .filter { hasHeroArtwork(it, verifiedEditorialMap, verifiedLandscapeMap) }
            .sortedByDescending { app ->
                val edit = verifiedEditorialMap[app.packageName]
                val hasLand = !verifiedLandscapeMap[app.packageName].isNullOrEmpty()
                val fgBoost = when {
                    edit?.isFeatureGraphic == true -> 30.0
                    hasFeatureGraphic(app) -> 22.0
                    hasLand -> 10.0
                    else -> 0.0
                }
                showcasePopularityScore(app) + fgBoost
            }

        val gamesTabExcludedFranchises = mergedShowcase
            .filter { it.packageName in excludedFromGamesTabPkgs }
            .mapTo(HashSet()) { canonicalFranchiseKey(it.name) }

        fun preferNonGamesTab(pool: List<AppInfo>): List<AppInfo> {
            if (excludedFromGamesTabPkgs.isEmpty()) return pool
            val fresh = pool.filterNot {
                it.packageName in excludedFromGamesTabPkgs ||
                    canonicalFranchiseKey(it.name) in gamesTabExcludedFranchises
            }
            val overlap = pool.filter {
                it.packageName in excludedFromGamesTabPkgs ||
                    canonicalFranchiseKey(it.name) in gamesTabExcludedFranchises
            }
            return fresh + overlap
        }

        val prioritizedHeroes = preferNonGamesTab(heroCandidates)
        val nonGamesTabHeroes = if (excludedFromGamesTabPkgs.isNotEmpty()) {
            prioritizedHeroes.filterNot {
                it.packageName in excludedFromGamesTabPkgs ||
                    canonicalFranchiseKey(it.name) in gamesTabExcludedFranchises
            }
        } else {
            prioritizedHeroes
        }
        val selectedHeroApps = selectDiverseGenreGames(nonGamesTabHeroes, count = 3, maxPerGenre = 1)
            .ifEmpty { selectDiverseGenreGames(prioritizedHeroes, count = 3, maxPerGenre = 1) }
            .let { base ->
                if (base.size >= 3) base
                else {
                    val usedHeroPkgs = base.mapTo(HashSet()) { it.packageName }
                    val usedHeroFranchises = base.mapTo(HashSet()) { canonicalFranchiseKey(it.name) }
                    val extra = heroCandidates.filterNot {
                        it.packageName in usedHeroPkgs || canonicalFranchiseKey(it.name) in usedHeroFranchises
                    }
                    (base + selectDiverseGenreGames(extra, count = 3 - base.size, maxPerGenre = 1))
                        .distinctBy { it.packageName }
                        .take(3)
                }
            }
        val heroBanners = selectedHeroApps.mapNotNull { app ->
            heroArtworkUrl(app, verifiedEditorialMap, verifiedLandscapeMap)
                ?.let { url -> ArcadeHeroBanner(app = app, bannerUrl = url) }
        }

        val globalUsedPkgs = HashSet<String>()
        val globalUsedFranchises = HashSet<String>()
        fun isAlreadyUsed(app: AppInfo): Boolean =
            app.packageName in globalUsedPkgs ||
                canonicalFranchiseKey(app.name) in globalUsedFranchises

        fun markUsed(app: AppInfo) {
            globalUsedPkgs += app.packageName
            globalUsedFranchises += canonicalFranchiseKey(app.name)
        }

        heroBanners.forEach { markUsed(it.app) }

        fun fallbackArtUrl(app: AppInfo): String? =
            verifiedCollectionFallbackMap[app.packageName]
                ?.takeIf { it.isNotBlank() && !samePlayAsset(it, app.iconUrl) }
                ?.let { upgradePlayImageUrl(it, 1280) }

        val cleanArtCandidates = showcaseCandidates.filter {
            hasCleanEditorialArt(it, verifiedEditorialMap, verifiedLandscapeMap)
        }
        val nonHeroClean = cleanArtCandidates
            .filterNot { isAlreadyUsed(it) }
            .ifEmpty { cleanArtCandidates.filterNot { it.packageName in globalUsedPkgs } }
        val probedNonHeroClean = nonHeroClean.filter {
            !verifiedLandscapeMap[it.packageName].isNullOrEmpty()
        }
        val prioritizedProbedNonHeroClean = preferNonGamesTab(probedNonHeroClean)
        val prioritizedNonHeroClean = preferNonGamesTab(nonHeroClean)
        val fallbackArtCandidates = showcaseCandidates.filter { fallbackArtUrl(it) != null }
        val prioritizedFallbackCandidates = preferNonGamesTab(fallbackArtCandidates)

        fun pickDiverseClean(
            probedPool: List<AppInfo>,
            fallbackPool: List<AppInfo>,
            count: Int,
            excludedPackages: Set<String>,
            excludedFranchises: Set<String>,
            excludedGenres: Set<String> = emptySet()
        ): List<AppInfo> {
            val nonGamesExcluded = if (excludedFromGamesTabPkgs.isEmpty()) {
                excludedPackages
            } else {
                excludedPackages + excludedFromGamesTabPkgs
            }
            val nonGamesExcludedFranchises = if (gamesTabExcludedFranchises.isEmpty()) {
                excludedFranchises
            } else {
                excludedFranchises + gamesTabExcludedFranchises
            }

            fun pickFromPool(
                pool: List<AppInfo>,
                exclPkgs: Set<String>,
                exclFranchises: Set<String>
            ): List<AppInfo> {
                val eligible = pool.filterNot {
                    it.packageName in exclPkgs || canonicalFranchiseKey(it.name) in exclFranchises
                }
                if (eligible.isEmpty()) return emptyList()
                val pass1 = selectDiverseGenreGames(
                    candidates = eligible,
                    count = count,
                    maxPerGenre = 1,
                    excludedPackages = exclPkgs,
                    excludedGenres = excludedGenres
                )
                if (pass1.size >= count || eligible.size <= pass1.size) return pass1
                val pass2 = selectDiverseGenreGames(
                    candidates = eligible,
                    count = count,
                    maxPerGenre = 2,
                    excludedPackages = exclPkgs,
                    excludedGenres = excludedGenres
                )
                if (pass2.size >= count || eligible.size <= pass2.size) return pass2
                return (pass2 + eligible).distinctBy { it.packageName }.take(count)
            }

            val probedFresh = pickFromPool(probedPool, nonGamesExcluded, nonGamesExcludedFranchises)
            if (probedFresh.size >= count) return probedFresh
            val probedRelaxed = if (probedPool.isNotEmpty() && excludedFromGamesTabPkgs.isNotEmpty()) {
                val usedPkgs = probedFresh.mapTo(HashSet()) { it.packageName }
                val usedFranchises = probedFresh.mapTo(HashSet()) { canonicalFranchiseKey(it.name) }
                val fill = pickFromPool(
                    probedPool,
                    excludedPackages + usedPkgs,
                    excludedFranchises + usedFranchises
                )
                (probedFresh + fill).distinctBy { it.packageName }.take(count)
            } else {
                probedFresh
            }
            if (probedRelaxed.isNotEmpty()) return probedRelaxed

            val fallbackFresh = pickFromPool(fallbackPool, nonGamesExcluded, nonGamesExcludedFranchises)
            if (fallbackFresh.size >= count || excludedFromGamesTabPkgs.isEmpty()) return fallbackFresh
            val usedPkgs = fallbackFresh.mapTo(HashSet()) { it.packageName }
            val usedFranchises = fallbackFresh.mapTo(HashSet()) { canonicalFranchiseKey(it.name) }
            val fallbackFill = pickFromPool(
                fallbackPool,
                excludedPackages + usedPkgs,
                excludedFranchises + usedFranchises
            )
            return (fallbackFresh + fallbackFill).distinctBy { it.packageName }.take(count)
        }

        val spotlightPick = prioritizedProbedNonHeroClean.firstOrNull { !isAlreadyUsed(it) }
            ?: prioritizedNonHeroClean.firstOrNull { !isAlreadyUsed(it) }
            ?: prioritizedFallbackCandidates.firstOrNull { !isAlreadyUsed(it) }
        val spotlightGame = spotlightPick?.also(::markUsed)
        val spotlightArtUrl = spotlightPick?.let {
            cleanEditorialUrl(it, verifiedEditorialMap, verifiedLandscapeMap) ?: fallbackArtUrl(it)
        }

        val excludedGotdGenres = setOfNotNull(spotlightGame?.let(::canonicalGameGenre))
        val gameOfTheDay = pickDiverseClean(
            probedPool = prioritizedProbedNonHeroClean,
            fallbackPool = prioritizedNonHeroClean,
            count = 1,
            excludedPackages = globalUsedPkgs.toSet(),
            excludedFranchises = globalUsedFranchises.toSet(),
            excludedGenres = excludedGotdGenres
        ).firstOrNull()
            ?: prioritizedProbedNonHeroClean.firstOrNull { !isAlreadyUsed(it) }
            ?: prioritizedNonHeroClean.firstOrNull { !isAlreadyUsed(it) }
            ?: prioritizedFallbackCandidates.firstOrNull { !isAlreadyUsed(it) }
            ?: preferNonGamesTab(heroCandidates).firstOrNull { !isAlreadyUsed(it) }
            ?: preferNonGamesTab(showcaseCandidates).firstOrNull { !isAlreadyUsed(it) }
        gameOfTheDay?.let(::markUsed)
        val gameOfTheDayBanner = gameOfTheDay?.let { app ->
            verifiedLandscapeMap[app.packageName]
                ?.firstOrNull { it.isNotBlank() && !samePlayAsset(it, app.iconUrl) }
                ?.let { upgradePlayImageUrl(it, 1280) }
                ?: fallbackArtUrl(app)
                ?: heroArtworkUrl(app, verifiedEditorialMap, verifiedLandscapeMap)
                ?: app.iconUrl?.takeIf { it.isNotBlank() }?.let { upgradePlayImageUrl(it, 512) }
        }

        // Allocate Explore Collections BEFORE Featured Games and Popular Games so genre slots
        // claim unique verified games first and zero showcase artwork ever duplicates.
        fun genreArtPick(
            candidates: List<AppInfo>,
            requiredGenres: Set<String>
        ): Pair<AppInfo?, String?> {
            val sourcePool = if (requiredGenres.isEmpty()) {
                candidates
            } else {
                candidates + nonHeroClean + fallbackArtCandidates
            }
            val eligible = deduplicateFranchiseVariants(
                sourcePool
                    .map { enrichedGamesMap[it.packageName] ?: it }
                    .filter { app ->
                        isShowcaseQualityGame(app) &&
                            !isAlreadyUsed(app) &&
                            (requiredGenres.isEmpty() || canonicalGameGenre(app) in requiredGenres)
                    }
                    .distinctBy { it.packageName }
            )
            fun List<AppInfo>.sortByCollectionPriority(): List<AppInfo> =
                sortedByDescending { app ->
                    val fKey = canonicalFranchiseKey(app.name)
                    val isOutsideGames = app.packageName !in excludedFromGamesTabPkgs &&
                        fKey !in gamesTabExcludedFranchises
                    val probedBonus = if (!verifiedLandscapeMap[app.packageName].isNullOrEmpty()) 140.0 else 0.0
                    val crossTabBonus = if (isOutsideGames) 200.0 else 0.0
                    crossTabBonus + probedBonus + showcasePopularityScore(app)
                }

            // Priority 1: verified clean gameplay screenshot in verifiedLandscapeMap
            val priority1Pool = eligible
                .filter { hasCleanEditorialArt(it, verifiedEditorialMap, verifiedLandscapeMap) }
                .sortByCollectionPriority()
            val bestP1 = priority1Pool.firstOrNull { app ->
                val fKey = canonicalFranchiseKey(app.name)
                app.packageName !in excludedFromGamesTabPkgs && fKey !in gamesTabExcludedFranchises
            } ?: priority1Pool.firstOrNull()

            if (bestP1 != null) {
                markUsed(bestP1)
                return bestP1 to cleanEditorialUrl(bestP1, verifiedEditorialMap, verifiedLandscapeMap)
            }

            // Priority 2: ONLY if Priority 1 has 0 hits for this genre, use verified non-plain landscape featureGraphic
            val priority2Pool = eligible
                .filter { !verifiedCollectionFallbackMap[it.packageName].isNullOrBlank() }
                .sortByCollectionPriority()
            val bestP2 = priority2Pool.firstOrNull { app ->
                val fKey = canonicalFranchiseKey(app.name)
                app.packageName !in excludedFromGamesTabPkgs && fKey !in gamesTabExcludedFranchises
            } ?: priority2Pool.firstOrNull()

            if (bestP2 != null) {
                markUsed(bestP2)
                return bestP2 to verifiedCollectionFallbackMap[bestP2.packageName]
            }

            return null to null
        }

        val (multiLead, multiArt) = genreArtPick(liveState.multiplayerGames, emptySet())
        val (actionLead, actionArt) = genreArtPick(
            liveState.actionGames + liveState.showcasePool,
            setOf("GAME_ACTION")
        )
        val (puzzleLead, puzzleArt) = genreArtPick(
            liveState.puzzleGames + liveState.wordGames + liveState.showcasePool,
            setOf("GAME_PUZZLE", "GAME_WORD", "GAME_BOARD")
        )
        val (racingLead, racingArt) = genreArtPick(
            liveState.racingGames + liveState.showcasePool,
            setOf("GAME_RACING")
        )
        val (strategyLead, strategyArt) = genreArtPick(
            liveState.strategyGames + liveState.showcasePool,
            setOf("GAME_STRATEGY", "GAME_ROLE_PLAYING")
        )

        val exploreCollections = listOf(
            ArcadeCollectionCardModel(
                title = "Multiplayer Hits",
                subtitle = "Squad up & compete",
                feedKey = "arcade_collection:multiplayer",
                leadApp = multiLead,
                artworkUrl = multiArt,
                fallbackColors = listOf(Color(0xFF1A3A7E), Color(0xFF0A142E))
            ),
            ArcadeCollectionCardModel(
                title = "Top Action & Combat",
                subtitle = "Fast reflex gameplay",
                feedKey = "category:GAME:Action",
                leadApp = actionLead,
                artworkUrl = actionArt,
                fallbackColors = listOf(Color(0xFFB3261E), Color(0xFF33090C))
            ),
            ArcadeCollectionCardModel(
                title = "Brain-Teasing Puzzles",
                subtitle = "Clever levels daily",
                feedKey = "arcade_collection:puzzle",
                leadApp = puzzleLead,
                artworkUrl = puzzleArt,
                fallbackColors = listOf(Color(0xFF532896), Color(0xFF1B0C36))
            ),
            ArcadeCollectionCardModel(
                title = "High-Speed Racing",
                subtitle = "Track & street sprints",
                feedKey = "category:GAME:Racing",
                leadApp = racingLead,
                artworkUrl = racingArt,
                fallbackColors = listOf(Color(0xFFBD4B0C), Color(0xFF331405))
            ),
            ArcadeCollectionCardModel(
                title = "Top Strategy & Tactics",
                subtitle = "Command & conquer",
                feedKey = "category:GAME:Strategy",
                leadApp = strategyLead,
                artworkUrl = strategyArt,
                fallbackColors = listOf(Color(0xFF0F6B75), Color(0xFF072326))
            )
        )

        val featuredPrimary = pickDiverseClean(
            probedPool = prioritizedProbedNonHeroClean,
            fallbackPool = prioritizedNonHeroClean,
            count = 5,
            excludedPackages = globalUsedPkgs.toSet(),
            excludedFranchises = globalUsedFranchises.toSet()
        ).mapNotNull { app ->
            val artUrl = cleanEditorialUrl(app, verifiedEditorialMap, verifiedLandscapeMap)
                ?: return@mapNotNull null
            markUsed(app)
            ArcadeFeaturedGameModel(
                app = app,
                artworkUrl = artUrl,
                subtitle = cleanHonestGameSubtitle(app)
            )
        }
        val featuredCarouselCards = if (featuredPrimary.size >= 5) {
            featuredPrimary
        } else {
            val topUp = pickDiverseClean(
                probedPool = prioritizedFallbackCandidates,
                fallbackPool = prioritizedFallbackCandidates,
                count = 5 - featuredPrimary.size,
                excludedPackages = globalUsedPkgs.toSet(),
                excludedFranchises = globalUsedFranchises.toSet()
            ).mapNotNull { app ->
                val artUrl = fallbackArtUrl(app) ?: return@mapNotNull null
                markUsed(app)
                ArcadeFeaturedGameModel(
                    app = app,
                    artworkUrl = artUrl,
                    subtitle = cleanHonestGameSubtitle(app)
                )
            }
            featuredPrimary + topUp
        }

        fun List<AppInfo>.sortedForPopular(): List<AppInfo> =
            sortedByDescending { app ->
                val gamesPenalty = if (app.packageName in excludedFromGamesTabPkgs ||
                    canonicalFranchiseKey(app.name) in gamesTabExcludedFranchises
                ) -1000.0 else 0.0
                (if (!verifiedLandscapeMap[app.packageName].isNullOrEmpty()) 120.0 else 0.0) +
                    (if (verifiedEditorialMap[app.packageName]?.let { !it.isFeatureGraphic } == true) 60.0 else 0.0) +
                    gamesPenalty +
                    showcasePopularityScore(app)
            }.rotateByDay(daySeed % 3L)

        val probedPopularPool = prioritizedProbedNonHeroClean.sortedForPopular()
        val fallbackPopularPool = prioritizedNonHeroClean.sortedForPopular()
        val usedHeadlines = HashSet<String>()
        val popularPrimary = pickDiverseClean(
            probedPool = probedPopularPool,
            fallbackPool = fallbackPopularPool,
            count = 5,
            excludedPackages = globalUsedPkgs.toSet(),
            excludedFranchises = globalUsedFranchises.toSet()
        ).mapNotNull { app ->
            val verifiedList = verifiedLandscapeMap[app.packageName].orEmpty()
            val primary = cleanEditorialUrl(app, verifiedEditorialMap, verifiedLandscapeMap)
            val media = (listOfNotNull(primary) + verifiedList).distinct()
            if (media.isEmpty()) null
            else {
                markUsed(app)
                ArcadePopularShowcaseModel(
                    headline = formatUniqueArcadeHeadline(app, usedHeadlines),
                    app = app,
                    mediaUrls = media.take(4)
                )
            }
        }
        val popularShowcases = if (popularPrimary.size >= 5) {
            popularPrimary
        } else {
            val topUpPool = prioritizedFallbackCandidates.sortedForPopular()
            val topUp = pickDiverseClean(
                probedPool = topUpPool,
                fallbackPool = topUpPool,
                count = 5 - popularPrimary.size,
                excludedPackages = globalUsedPkgs.toSet(),
                excludedFranchises = globalUsedFranchises.toSet()
            ).mapNotNull { app ->
                val artUrl = fallbackArtUrl(app) ?: return@mapNotNull null
                markUsed(app)
                ArcadePopularShowcaseModel(
                    headline = formatUniqueArcadeHeadline(app, usedHeadlines),
                    app = app,
                    mediaUrls = listOf(artUrl)
                )
            }
            popularPrimary + topUp
        }

        val prewarmedByCategory = mapOf(
            "Action" to liveState.actionGames.toImmutableList(),
            "Adventure" to liveState.adventureGames.toImmutableList(),
            "Puzzle" to liveState.puzzleGames.toImmutableList(),
            "Strategy" to liveState.strategyGames.toImmutableList(),
            "Racing" to liveState.racingGames.toImmutableList(),
            "Sports" to liveState.sportsGames.toImmutableList(),
            "Card" to liveState.cardGames.toImmutableList(),
            "Family" to liveState.familyGames.toImmutableList(),
            "Casual" to liveState.casualGames.toImmutableList(),
            "Word" to liveState.wordGames.toImmutableList()
        )

        return ArcadeCuratedUiState(
            editorsApps = editorsApps.toImmutableList(),
            topArcadeApps = topArcadeApps.toImmutableList(),
            newApps = newApps.toImmutableList(),
            classicsApps = classicsApps.toImmutableList(),
            sportsApps = sportsApps.toImmutableList(),
            familyApps = familyApps.toImmutableList(),
            cozyApps = cozyApps.toImmutableList(),
            puzzleApps = puzzleApps.toImmutableList(),
            updatedApps = updatedApps.toImmutableList(),
            forYouApps = forYouApps.toImmutableList(),
            heroBanners = heroBanners.toImmutableList(),
            spotlightGame = spotlightGame,
            spotlightArtUrl = spotlightArtUrl,
            gameOfTheDay = gameOfTheDay,
            gameOfTheDayBanner = gameOfTheDayBanner,
            featuredCarouselCards = featuredCarouselCards.toImmutableList(),
            popularShowcases = popularShowcases.toImmutableList(),
            exploreCollections = exploreCollections.toImmutableList(),
            prewarmedByCategory = prewarmedByCategory,
            isRefreshing = isRefreshing
        )
    }

    private fun <T> List<T>.rotateByDay(daySeed: Long): List<T> {
        if (size <= 1) return this
        val shift = ((daySeed % size) + size).toInt() % size
        if (shift == 0) return this
        return drop(shift) + take(shift)
    }
}

internal class ArcadeTabDiskStore(
    private val storageDir: File
) {
    private val storeFile: File get() = File(storageDir, FILE_NAME)

    private fun deleteLegacySnapshots() {
        LEGACY_FILE_NAMES.forEach { legacyName ->
            runCatching { File(storageDir, legacyName).delete() }
        }
    }

    fun clear() {
        runCatching { storeFile.delete() }
        deleteLegacySnapshots()
    }

    fun snapshotAgeMs(): Long = runCatching {
        val file = storeFile
        if (!file.exists() || !file.isFile) return Long.MAX_VALUE
        val raw = file.readText(Charsets.UTF_8)
        if (raw.isBlank()) return Long.MAX_VALUE
        val root = JsonParser.parseString(raw).asJsonObject
        val savedAt = root.get("savedAtMs")?.takeIf { it.isJsonPrimitive }?.asLong ?: 0L
        if (savedAt <= 0L) Long.MAX_VALUE else (System.currentTimeMillis() - savedAt).coerceAtLeast(0L)
    }.getOrDefault(Long.MAX_VALUE)

    fun load(): ArcadeCuratedUiState? = runCatching {
        deleteLegacySnapshots()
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

        val editorsApps = root.appList("editorsApps")
        val topArcadeApps = root.appList("topArcadeApps")
        val heroBanners = root.getAsJsonArray("heroBanners")?.mapNotNull(::parseHeroBanner).orEmpty()
        val spotlightGame = root.get("spotlightGame")?.let(::parseAppInfo)
        val featuredCarouselCards = root.getAsJsonArray("featuredCarouselCards")?.mapNotNull(::parseFeaturedCard).orEmpty()
        val popularShowcases = root.getAsJsonArray("popularShowcases")?.mapNotNull(::parsePopularShowcase).orEmpty()
        if (editorsApps.isEmpty() && topArcadeApps.isEmpty() && heroBanners.isEmpty()) {
            return null
        }
        if (spotlightGame == null || featuredCarouselCards.isEmpty() || popularShowcases.isEmpty()) {
            return null
        }

        val prewarmedMap = LinkedHashMap<String, ImmutableList<AppInfo>>()
        root.getAsJsonObject("prewarmedByCategory")?.entrySet()?.forEach { (cat, arrEl) ->
            if (arrEl.isJsonArray) {
                val list = arrEl.asJsonArray.mapNotNull(::parseAppInfo)
                    .filter { isGameOnly(it) && !it.iconUrl.isNullOrBlank() }
                if (list.isNotEmpty()) {
                    prewarmedMap[cat] = list.toImmutableList()
                }
            }
        }

        ArcadeCuratedUiState(
            editorsApps = editorsApps.toImmutableList(),
            topArcadeApps = topArcadeApps.toImmutableList(),
            newApps = root.appList("newApps").toImmutableList(),
            classicsApps = root.appList("classicsApps").toImmutableList(),
            sportsApps = root.appList("sportsApps").toImmutableList(),
            familyApps = root.appList("familyApps").toImmutableList(),
            cozyApps = root.appList("cozyApps").toImmutableList(),
            puzzleApps = root.appList("puzzleApps").toImmutableList(),
            updatedApps = root.appList("updatedApps").toImmutableList(),
            forYouApps = root.appList("forYouApps").toImmutableList(),
            heroBanners = heroBanners.toImmutableList(),
            spotlightGame = spotlightGame,
            spotlightArtUrl = root.str("spotlightArtUrl"),
            gameOfTheDay = root.get("gameOfTheDay")?.let(::parseAppInfo),
            gameOfTheDayBanner = root.str("gameOfTheDayBanner"),
            featuredCarouselCards = featuredCarouselCards.toImmutableList(),
            popularShowcases = popularShowcases.toImmutableList(),
            exploreCollections = root.getAsJsonArray("exploreCollections")?.mapNotNull(::parseCollectionCard).orEmpty().toImmutableList(),
            prewarmedByCategory = prewarmedMap,
            isRefreshing = false
        )
    }.getOrNull()

    fun save(state: ArcadeCuratedUiState, daySeed: Long) {
        deleteLegacySnapshots()
        if (state.editorsApps.isEmpty() && state.topArcadeApps.isEmpty() && state.heroBanners.isEmpty()) return
        if (state.spotlightGame == null || state.featuredCarouselCards.isEmpty() || state.popularShowcases.isEmpty()) return
        runCatching {
            storageDir.mkdirs()
            val root = JsonObject().apply {
                addProperty("savedAtMs", System.currentTimeMillis())
                addProperty("lastDaySeed", daySeed)
                addProperty("effectiveRegion", RegionManager.effectiveCountryCode())
                addProperty("effectiveLanguage", AppLanguageManager.effectiveLanguageKey())
                addProperty("accountId", GooglePlayAuthManager.activeAccountId.value.orEmpty())
                add("editorsApps", serializeAppList(state.editorsApps))
                add("topArcadeApps", serializeAppList(state.topArcadeApps))
                add("newApps", serializeAppList(state.newApps))
                add("classicsApps", serializeAppList(state.classicsApps))
                add("sportsApps", serializeAppList(state.sportsApps))
                add("familyApps", serializeAppList(state.familyApps))
                add("cozyApps", serializeAppList(state.cozyApps))
                add("puzzleApps", serializeAppList(state.puzzleApps))
                add("updatedApps", serializeAppList(state.updatedApps))
                add("forYouApps", serializeAppList(state.forYouApps))
                add("heroBanners", JsonArray().apply {
                    state.heroBanners.forEach { banner ->
                        add(JsonObject().apply {
                            add("app", serializeAppInfo(banner.app))
                            addProperty("bannerUrl", banner.bannerUrl)
                        })
                    }
                })
                state.spotlightGame?.let { add("spotlightGame", serializeAppInfo(it)) }
                if (!state.spotlightArtUrl.isNullOrBlank()) addProperty("spotlightArtUrl", state.spotlightArtUrl)
                state.gameOfTheDay?.let { add("gameOfTheDay", serializeAppInfo(it)) }
                if (!state.gameOfTheDayBanner.isNullOrBlank()) addProperty("gameOfTheDayBanner", state.gameOfTheDayBanner)
                add("featuredCarouselCards", JsonArray().apply {
                    state.featuredCarouselCards.forEach { card ->
                        add(JsonObject().apply {
                            add("app", serializeAppInfo(card.app))
                            addProperty("artworkUrl", card.artworkUrl)
                            addProperty("subtitle", card.subtitle)
                        })
                    }
                })
                add("popularShowcases", JsonArray().apply {
                    state.popularShowcases.forEach { sc ->
                        add(JsonObject().apply {
                            addProperty("headline", sc.headline)
                            add("app", serializeAppInfo(sc.app))
                            add("mediaUrls", JsonArray().apply { sc.mediaUrls.forEach(::add) })
                        })
                    }
                })
                add("exploreCollections", JsonArray().apply {
                    state.exploreCollections.forEach { col ->
                        add(JsonObject().apply {
                            addProperty("title", col.title)
                            addProperty("subtitle", col.subtitle)
                            addProperty("feedKey", col.feedKey)
                            col.leadApp?.let { add("leadApp", serializeAppInfo(it)) }
                            if (!col.artworkUrl.isNullOrBlank()) addProperty("artworkUrl", col.artworkUrl)
                            add("fallbackColors", JsonArray().apply {
                                col.fallbackColors.forEach { c -> add(c.toArgb()) }
                            })
                        })
                    }
                })
                add("prewarmedByCategory", JsonObject().apply {
                    state.prewarmedByCategory.forEach { (cat, apps) ->
                        add(cat, serializeAppList(apps))
                    }
                })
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

    private fun parseHeroBanner(elem: JsonElement): ArcadeHeroBanner? {
        if (!elem.isJsonObject) return null
        val obj = elem.asJsonObject
        val app = obj.get("app")?.let(::parseAppInfo) ?: return null
        val bannerUrl = obj.str("bannerUrl")?.takeIf { it.isNotBlank() } ?: return null
        return ArcadeHeroBanner(app = app, bannerUrl = bannerUrl)
    }

    private fun parseFeaturedCard(elem: JsonElement): ArcadeFeaturedGameModel? {
        if (!elem.isJsonObject) return null
        val obj = elem.asJsonObject
        val app = obj.get("app")?.let(::parseAppInfo) ?: return null
        val artworkUrl = obj.str("artworkUrl")?.takeIf { it.isNotBlank() } ?: return null
        return ArcadeFeaturedGameModel(
            app = app,
            artworkUrl = artworkUrl,
            subtitle = obj.str("subtitle").orEmpty()
        )
    }

    private fun parsePopularShowcase(elem: JsonElement): ArcadePopularShowcaseModel? {
        if (!elem.isJsonObject) return null
        val obj = elem.asJsonObject
        val app = obj.get("app")?.let(::parseAppInfo) ?: return null
        return ArcadePopularShowcaseModel(
            headline = obj.str("headline").orEmpty(),
            app = app,
            mediaUrls = obj.stringList("mediaUrls")
        )
    }

    private fun parseCollectionCard(elem: JsonElement): ArcadeCollectionCardModel? {
        if (!elem.isJsonObject) return null
        val obj = elem.asJsonObject
        val title = obj.str("title")?.takeIf { it.isNotBlank() } ?: return null
        val feedKey = obj.str("feedKey")?.takeIf { it.isNotBlank() } ?: return null
        val colors = obj.getAsJsonArray("fallbackColors")?.mapNotNull { el ->
            el.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.let {
                runCatching { Color(it.asInt) }.getOrNull()
            }
        }.orEmpty()
        return ArcadeCollectionCardModel(
            title = title,
            subtitle = obj.str("subtitle").orEmpty(),
            feedKey = feedKey,
            leadApp = obj.get("leadApp")?.let(::parseAppInfo),
            artworkUrl = obj.str("artworkUrl"),
            fallbackColors = colors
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
        private const val FILE_NAME = "arcade_tab_snapshot_v6.json"
        private val LEGACY_FILE_NAMES = listOf(
            "arcade_tab_snapshot_v1.json",
            "arcade_tab_snapshot_v2.json",
            "arcade_tab_snapshot_v3.json",
            "arcade_tab_snapshot_v4.json",
            "arcade_tab_snapshot_v5.json"
        )
    }
}

/**
 * Persistent ViewModel owning all Arcade feed loading, off-main curation, deduplication,
 * category filtering, Coil icon/palette pre-warming, and cached UI state so tab switches
 * back into Arcade render in 0ms without re-filtering or blocking the UI thread.
 */
internal class ArcadeViewModel(
    application: Application,
    private val repository: AppRepository
) : AndroidViewModel(application) {

    private val daySeed: Long = LocalDate.now().toEpochDay()
    private val appContext = application.applicationContext
    private val icon62Px: Int = (62f * application.resources.displayMetrics.density).roundToInt().coerceAtLeast(1)
    private val diskStore = ArcadeTabDiskStore(appContext.filesDir)

    private var liveState = ArcadeLiveState()
    private var lastWave1 = Wave1Pools()
    private var lastWave2 = Wave2Pools()
    private var localCatalog = emptyList<AppInfo>()
    private var enrichedGamesMap = emptyMap<String, AppInfo>()
    private var verifiedEditorialMap = emptyMap<String, ArtworkMediaMetrics.VerifiedEditorialArt>()
    private var verifiedLandscapeMap = emptyMap<String, List<String>>()
    private var verifiedCollectionFallbackMap = emptyMap<String, String>()
    private var hydratedFromMemory = false

    private val _selectedCategory = MutableStateFlow("All Games")
    val selectedCategory: StateFlow<String> = _selectedCategory.asStateFlow()

    private val _uiState = MutableStateFlow(initInitialState())
    val uiState: StateFlow<ArcadeCuratedUiState> = _uiState.asStateFlow()

    private val _categoryState = MutableStateFlow(ArcadeCategoryUiState())
    val categoryState: StateFlow<ArcadeCategoryUiState> = _categoryState.asStateFlow()

    private var loadJob: Job? = null
    private var enrichJob: Job? = null
    private var activeFetchJob: Job? = null
    private var activeLoadId: Long = 0L
    private var categoryJob: Job? = null
    private var categoryNextToken: String? = null
    private var categoryRawApps: List<AppInfo> = emptyList()
    private var categoryLoadingMore = false

    init {
        val initial = _uiState.value
        if (initial.editorsApps.isNotEmpty() || initial.heroBanners.isNotEmpty()) {
            warmVisibleIcons(initial)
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
                        if (cur.editorsApps.isEmpty() && cur.heroBanners.isEmpty()) {
                            startLoading(forceRefresh = false)
                        }
                    } else {
                        activeFetchJob?.cancel()
                        _uiState.update { it.copy(isRefreshing = false) }
                    }
                }
        }
    }

    private fun initInitialState(): ArcadeCuratedUiState {
        val memCached = (repository as? PlayAppRepository)
            ?.getCachedArcadeState(ArcadeCuratedUiState::class.java)
        if (memCached != null && memCached.editorsApps.isNotEmpty() && memCached.heroBanners.isNotEmpty()) {
            hydratedFromMemory = true
            val installed = InstalledPackageMonitor.currentInstalledVersions()
            return if (installed != null) memCached.withInstallSnapshot(installed) else memCached
        }
        return ArcadeCuratedUiState()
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
        activeFetchJob?.cancel()
        categoryJob?.cancel()
        hydratedFromMemory = false
        liveState = ArcadeLiveState()
        lastWave1 = Wave1Pools()
        lastWave2 = Wave2Pools()
        localCatalog = emptyList()
        enrichedGamesMap = emptyMap()
        verifiedEditorialMap = emptyMap()
        verifiedLandscapeMap = emptyMap()
        verifiedCollectionFallbackMap = emptyMap()
        diskStore.clear()
        _uiState.value = ArcadeCuratedUiState()
        startLoading(forceRefresh = false)
        val currentCat = _selectedCategory.value
        if (currentCat != "All Games") {
            loadCategoryFeed(currentCat)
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
                }
        }
    }

    private fun applyInstallVersionsToState(versions: Map<String, Long>?) {
        val snapshot = versions ?: InstalledPackageMonitor.currentInstalledVersions() ?: return
        _uiState.update { it.withInstallSnapshot(snapshot) }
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
                        (liveState.editorsPicks.isEmpty() || _uiState.value.heroBanners.isEmpty())
                    ) {
                        recomputeAndEmit(isRefreshing = _uiState.value.isRefreshing)
                    }
                }
        }
    }

    fun refresh() {
        startLoading(forceRefresh = true)
    }

    fun selectCategory(category: String) {
        if (_selectedCategory.value == category) return
        _selectedCategory.value = category
        loadCategoryFeed(category)
    }

    fun loadMoreCategory() {
        val current = _categoryState.value
        val token = categoryNextToken ?: return
        if (categoryLoadingMore || current.category == "All Games") return
        categoryLoadingMore = true
        val feedKey = current.feedKey
        val allowEdu = current.category.equals("Family", ignoreCase = true)
        viewModelScope.launch {
            val page = withContext(Dispatchers.IO) {
                runCatching { repository.browseFeed(feedKey, token) }.getOrDefault(BrowsePage())
            }
            if (_selectedCategory.value == current.category) {
                val mergedAndFiltered = withContext(Dispatchers.Default) {
                    val existing = categoryRawApps.mapTo(HashSet()) { it.packageName }
                    val merged = categoryRawApps + page.apps.filterNot { it.packageName in existing }
                    val filtered = ArcadeCurator.filterCategoryGames(merged, allowEdu)
                    merged to filtered
                }
                categoryRawApps = mergedAndFiltered.first
                categoryNextToken = page.nextPageToken
                _categoryState.value = _categoryState.value.copy(
                    apps = mergedAndFiltered.second.toImmutableList(),
                    loading = false,
                    hasMore = page.nextPageToken != null && mergedAndFiltered.second.size < 40
                )
            }
            categoryLoadingMore = false
        }
    }

    private fun loadCategoryFeed(category: String) {
        categoryJob?.cancel()
        categoryLoadingMore = false
        categoryNextToken = null
        categoryRawApps = emptyList()
        if (category == "All Games") {
            _categoryState.value = ArcadeCategoryUiState()
            return
        }
        val feedKey = "category:GAME:$category"
        val allowEdu = category.equals("Family", ignoreCase = true)
        val prewarmed = _uiState.value.prewarmedByCategory[category].orEmpty()

        categoryJob = viewModelScope.launch {
            val prewarmedFiltered = withContext(Dispatchers.Default) {
                ArcadeCurator.filterCategoryGames(prewarmed, allowEdu)
            }
            _categoryState.value = ArcadeCategoryUiState(
                category = category,
                feedKey = feedKey,
                apps = prewarmedFiltered.toImmutableList(),
                loading = prewarmedFiltered.isEmpty(),
                hasMore = false
            )
            val page = withContext(Dispatchers.IO) {
                runCatching { repository.browseFeed(feedKey, null) }.getOrDefault(BrowsePage())
            }
            val source = page.apps.ifEmpty { prewarmed }
            val filtered = withContext(Dispatchers.Default) {
                ArcadeCurator.filterCategoryGames(source, allowEdu)
            }
            categoryRawApps = source
            categoryNextToken = page.nextPageToken
            _categoryState.value = ArcadeCategoryUiState(
                category = category,
                feedKey = feedKey,
                apps = filtered.toImmutableList(),
                loading = false,
                hasMore = page.nextPageToken != null && filtered.size < 40
            )
        }
    }

    private fun startLoading(forceRefresh: Boolean) {
        loadJob?.cancel()
        enrichJob?.cancel()
        activeFetchJob?.cancel()
        val loadId = ++activeLoadId
        loadJob = viewModelScope.launch {
            try {
                // Always hydrate valid disk cache FIRST (even before NetworkMonitor settles or offline).
                if (!forceRefresh && _uiState.value.editorsApps.isEmpty()) {
                    val disk = withContext(Dispatchers.IO) { diskStore.load() }
                    if (disk != null) {
                        val installed = InstalledPackageMonitor.currentInstalledVersions()
                        val resolvedDisk = if (installed != null) disk.withInstallSnapshot(installed) else disk
                        _uiState.value = resolvedDisk
                        (repository as? PlayAppRepository)?.cacheArcadeState(resolvedDisk)
                        warmVisibleIcons(resolvedDisk)
                    }
                }
                if (!NetworkMonitor.isOnline.value) {
                    _uiState.update { it.copy(isRefreshing = false) }
                    return@launch
                }
                if (forceRefresh) {
                    (repository as? PlayAppRepository)?.invalidateLiveCache(clearArcadeSnapshot = false)
                    // Keep visible banners, showcases & shelves intact until refresh finishes.
                    _uiState.update { it.copy(isRefreshing = true) }

                    val fetchSupervisor = SupervisorJob(viewModelScope.coroutineContext[Job])
                    activeFetchJob = fetchSupervisor
                    val fetchScope = CoroutineScope(viewModelScope.coroutineContext + fetchSupervisor)

                    val streamRef = AtomicReference<List<AppInfo>?>(null)
                    val editorsRef = AtomicReference<List<AppInfo>?>(null)
                    val topArcadeRef = AtomicReference<List<AppInfo>?>(null)
                    val newFreeRef = AtomicReference<List<AppInfo>?>(null)
                    val classicsRef = AtomicReference<List<AppInfo>?>(null)
                    val actionRef = AtomicReference<List<AppInfo>?>(null)
                    val puzzleRef = AtomicReference<List<AppInfo>?>(null)
                    val grossingRef = AtomicReference<List<AppInfo>?>(null)
                    val multiRef = AtomicReference<List<AppInfo>?>(null)
                    val racingRef = AtomicReference<List<AppInfo>?>(null)
                    val strategyRef = AtomicReference<List<AppInfo>?>(null)

                    val wave1Gate = Semaphore(4)
                    val streamD = fetchScope.async(Dispatchers.IO) {
                        wave1Gate.withPermit { safeGameFeed("arcade") }.also { if (it.isNotEmpty()) streamRef.set(it) }
                    }
                    val editorsD = fetchScope.async(Dispatchers.IO) {
                        wave1Gate.withPermit { safeGameFeed("editors_picks_games") }.also { if (it.isNotEmpty()) editorsRef.set(it) }
                    }
                    val topArcadeD = fetchScope.async(Dispatchers.IO) {
                        wave1Gate.withPermit { safeGameFeed("top_arcade_games") }.also { if (it.isNotEmpty()) topArcadeRef.set(it) }
                    }
                    val newFreeD = fetchScope.async(Dispatchers.IO) {
                        wave1Gate.withPermit { safeGameFeed("new_free_games") }.also { if (it.isNotEmpty()) newFreeRef.set(it) }
                    }
                    val classicsD = fetchScope.async(Dispatchers.IO) {
                        wave1Gate.withPermit { safeGameFeed("arcade_collection:classics") }.also { if (it.isNotEmpty()) classicsRef.set(it) }
                    }
                    val actionD = fetchScope.async(Dispatchers.IO) {
                        wave1Gate.withPermit { safeGameFeed("category:GAME:Action") }.also { if (it.isNotEmpty()) actionRef.set(it) }
                    }
                    val puzzleD = fetchScope.async(Dispatchers.IO) {
                        wave1Gate.withPermit { safeGameFeed("arcade_collection:puzzle") }.also { if (it.isNotEmpty()) puzzleRef.set(it) }
                    }
                    val grossingD = fetchScope.async(Dispatchers.IO) {
                        wave1Gate.withPermit { safeGameFeed("top_grossing_games") }.also { if (it.isNotEmpty()) grossingRef.set(it) }
                    }
                    val multiD = fetchScope.async(Dispatchers.IO) {
                        wave1Gate.withPermit { safeGameFeed("arcade_collection:multiplayer") }.also { if (it.isNotEmpty()) multiRef.set(it) }
                    }
                    val racingD = fetchScope.async(Dispatchers.IO) {
                        wave1Gate.withPermit { safeGameFeed("category:GAME:Racing") }.also { if (it.isNotEmpty()) racingRef.set(it) }
                    }
                    val strategyD = fetchScope.async(Dispatchers.IO) {
                        wave1Gate.withPermit { safeGameFeed("category:GAME:Strategy") }.also { if (it.isNotEmpty()) strategyRef.set(it) }
                    }

                    // Strictly bound pull-to-refresh wait under 3.8s; Deferreds run on fetchScope so
                    // withTimeoutOrNull returns immediately even if blocking sockets are still in flight.
                    withTimeoutOrNull(REFRESH_BUDGET_MS) {
                        coroutineScope {
                            launch { streamD.await() }
                            launch { editorsD.await() }
                            launch { topArcadeD.await() }
                            launch { newFreeD.await() }
                            launch { classicsD.await() }
                            launch { actionD.await() }
                            launch { puzzleD.await() }
                            launch { grossingD.await() }
                            launch { multiD.await() }
                            launch { racingD.await() }
                            launch { strategyD.await() }
                        }
                    }

                    val updatedWave1 = Wave1Pools(
                        arcadeStream = streamRef.get() ?: lastWave1.arcadeStream,
                        editorsPicks = editorsRef.get() ?: lastWave1.editorsPicks,
                        topArcade = topArcadeRef.get() ?: lastWave1.topArcade,
                        newFree = newFreeRef.get() ?: lastWave1.newFree,
                        classics = classicsRef.get() ?: lastWave1.classics,
                        action = actionRef.get() ?: lastWave1.action,
                        puzzle = puzzleRef.get() ?: lastWave1.puzzle,
                        grossing = grossingRef.get() ?: lastWave1.grossing,
                        multiplayer = multiRef.get() ?: lastWave1.multiplayer,
                        racing = racingRef.get() ?: lastWave1.racing,
                        strategy = strategyRef.get() ?: lastWave1.strategy
                    )
                    lastWave1 = updatedWave1
                    val wave1Curated = if (updatedWave1 != Wave1Pools()) {
                        liveState = withContext(Dispatchers.Default) {
                            ArcadeCurator.buildLiveState(updatedWave1, lastWave2)
                        }
                        recomputeAndEmit(isRefreshing = false).also { warmVisibleIcons(it) }
                    } else {
                        _uiState.value.copy(isRefreshing = false).also { _uiState.value = it }
                    }

                    // Run lightweight 64x64 probing -> emit curated state ONCE -> then fetch Wave 2 gently at Semaphore(3)
                    enrichJob = viewModelScope.launch {
                        val bgWave1 = Wave1Pools(
                            arcadeStream = streamRef.get() ?: runCatching { streamD.await() }.getOrNull()?.takeIf { it.isNotEmpty() } ?: lastWave1.arcadeStream,
                            editorsPicks = editorsRef.get() ?: runCatching { editorsD.await() }.getOrNull()?.takeIf { it.isNotEmpty() } ?: lastWave1.editorsPicks,
                            topArcade = topArcadeRef.get() ?: runCatching { topArcadeD.await() }.getOrNull()?.takeIf { it.isNotEmpty() } ?: lastWave1.topArcade,
                            newFree = newFreeRef.get() ?: runCatching { newFreeD.await() }.getOrNull()?.takeIf { it.isNotEmpty() } ?: lastWave1.newFree,
                            classics = classicsRef.get() ?: runCatching { classicsD.await() }.getOrNull()?.takeIf { it.isNotEmpty() } ?: lastWave1.classics,
                            action = actionRef.get() ?: runCatching { actionD.await() }.getOrNull()?.takeIf { it.isNotEmpty() } ?: lastWave1.action,
                            puzzle = puzzleRef.get() ?: runCatching { puzzleD.await() }.getOrNull()?.takeIf { it.isNotEmpty() } ?: lastWave1.puzzle,
                            grossing = grossingRef.get() ?: runCatching { grossingD.await() }.getOrNull()?.takeIf { it.isNotEmpty() } ?: lastWave1.grossing,
                            multiplayer = multiRef.get() ?: runCatching { multiD.await() }.getOrNull()?.takeIf { it.isNotEmpty() } ?: lastWave1.multiplayer,
                            racing = racingRef.get() ?: runCatching { racingD.await() }.getOrNull()?.takeIf { it.isNotEmpty() } ?: lastWave1.racing,
                            strategy = strategyRef.get() ?: runCatching { strategyD.await() }.getOrNull()?.takeIf { it.isNotEmpty() } ?: lastWave1.strategy
                        )
                        ensureActive()
                        lastWave1 = bgWave1
                        liveState = withContext(Dispatchers.Default) {
                            ArcadeCurator.buildLiveState(lastWave1, lastWave2)
                        }

                        runEnrichmentAndPaletteWarmup(liveState, wave1Curated, emitEvenIfNoNewProbes = true)

                        val wave2Gate = Semaphore(3)
                        val wave2 = withContext(Dispatchers.IO) {
                            coroutineScope {
                                val cardD = async { wave2Gate.withPermit { safeGameFeed("category:GAME:Card") } }
                                val adventureD = async { wave2Gate.withPermit { safeGameFeed("category:GAME:Adventure") } }
                                val sportsD = async { wave2Gate.withPermit { safeGameFeed("category:GAME:Sports") } }
                                val familyD = async { wave2Gate.withPermit { safeGameFeed("category:GAME:Family", allowEducational = true) } }
                                val casualD = async { wave2Gate.withPermit { safeGameFeed("category:GAME:Casual") } }
                                val cozyD = async { wave2Gate.withPermit { safeGameFeed("arcade_collection:cozy") } }
                                val updatedD = async { wave2Gate.withPermit { safeGameFeed("arcade_collection:updated") } }
                                val wordD = async { wave2Gate.withPermit { safeGameFeed("category:GAME:Word") } }

                                Wave2Pools(
                                    card = cardD.await().ifEmpty { lastWave2.card },
                                    adventure = adventureD.await().ifEmpty { lastWave2.adventure },
                                    sports = sportsD.await().ifEmpty { lastWave2.sports },
                                    family = familyD.await().ifEmpty { lastWave2.family },
                                    casual = casualD.await().ifEmpty { lastWave2.casual },
                                    cozy = cozyD.await().ifEmpty { lastWave2.cozy },
                                    updated = updatedD.await().ifEmpty { lastWave2.updated },
                                    word = wordD.await().ifEmpty { lastWave2.word }
                                )
                            }
                        }
                        lastWave2 = wave2
                        liveState = withContext(Dispatchers.Default) {
                            ArcadeCurator.buildLiveState(lastWave1, lastWave2)
                        }
                        if (lastWave1 != Wave1Pools() || lastWave2 != Wave2Pools()) {
                            recomputeAndEmit(isRefreshing = false, persistIfVerified = true)
                        }
                    }
                    return@launch
                }

                val hasVisibleArcadeCache = _uiState.value.editorsApps.isNotEmpty() &&
                    _uiState.value.heroBanners.isNotEmpty()
                val diskAgeMs = withContext(Dispatchers.IO) { diskStore.snapshotAgeMs() }

                // Fresh cache (< 30 min) or in-memory hit: keep visible Arcade feed 100% calm.
                if (hasVisibleArcadeCache && (hydratedFromMemory || diskAgeMs < 30L * 60L * 1000L)) {
                    warmVisibleIcons(_uiState.value)
                    return@launch
                }

                if (!hasVisibleArcadeCache) {
                    // Cold launch with empty shimmer: single-flight Wave 1 bounded by 4.5s
                    // so Arcade renders ONCE cleanly without premature partial swaps.
                    val remainingW1Gate = Semaphore(4)
                    val fetchedW1 = withTimeoutOrNull(4_500L) {
                        withContext(Dispatchers.IO) {
                            coroutineScope {
                                val streamD = async { remainingW1Gate.withPermit { safeGameFeed("arcade") } }
                                val editorsD = async { remainingW1Gate.withPermit { safeGameFeed("editors_picks_games") } }
                                val topArcadeD = async { remainingW1Gate.withPermit { safeGameFeed("top_arcade_games") } }
                                val newFreeD = async { remainingW1Gate.withPermit { safeGameFeed("new_free_games") } }
                                val classicsD = async { remainingW1Gate.withPermit { safeGameFeed("arcade_collection:classics") } }
                                val actionD = async { remainingW1Gate.withPermit { safeGameFeed("category:GAME:Action") } }
                                val puzzleD = async { remainingW1Gate.withPermit { safeGameFeed("arcade_collection:puzzle") } }
                                val grossingD = async { remainingW1Gate.withPermit { safeGameFeed("top_grossing_games") } }
                                val multiD = async { remainingW1Gate.withPermit { safeGameFeed("arcade_collection:multiplayer") } }
                                val racingD = async { remainingW1Gate.withPermit { safeGameFeed("category:GAME:Racing") } }
                                val strategyD = async { remainingW1Gate.withPermit { safeGameFeed("category:GAME:Strategy") } }

                                Wave1Pools(
                                    arcadeStream = streamD.await(),
                                    editorsPicks = editorsD.await(),
                                    topArcade = topArcadeD.await(),
                                    newFree = newFreeD.await(),
                                    classics = classicsD.await(),
                                    action = actionD.await(),
                                    puzzle = puzzleD.await(),
                                    grossing = grossingD.await(),
                                    multiplayer = multiD.await(),
                                    racing = racingD.await(),
                                    strategy = strategyD.await()
                                )
                            }
                        }
                    } ?: withContext(Dispatchers.IO) {
                        coroutineScope {
                            val grossingD = async { safeGameFeed("top_grossing_games") }
                            val streamD = async { safeGameFeed("arcade") }
                            val topFreeD = async { safeGameFeed("top_free_games") }
                            val topFree = topFreeD.await()
                            Wave1Pools(
                                arcadeStream = streamD.await(),
                                editorsPicks = topFree,
                                topArcade = topFree,
                                grossing = grossingD.await()
                            )
                        }
                    }
                    lastWave1 = fetchedW1
                    liveState = withContext(Dispatchers.Default) {
                        ArcadeCurator.buildLiveState(lastWave1, lastWave2)
                    }
                    val initialCurated = recomputeAndEmit(isRefreshing = false, persistIfVerified = true)
                    hydratedFromMemory = true
                    warmVisibleIcons(initialCurated)

                    // Quietly warm Wave 2 & palettes in background without yanking visible heroes.
                    enrichJob = viewModelScope.launch {
                        val wave2Gate = Semaphore(3)
                        val wave2 = withContext(Dispatchers.IO) {
                            coroutineScope {
                                val cardD = async { wave2Gate.withPermit { safeGameFeed("category:GAME:Card") } }
                                val adventureD = async { wave2Gate.withPermit { safeGameFeed("category:GAME:Adventure") } }
                                val sportsD = async { wave2Gate.withPermit { safeGameFeed("category:GAME:Sports") } }
                                val familyD = async { wave2Gate.withPermit { safeGameFeed("category:GAME:Family", allowEducational = true) } }
                                val casualD = async { wave2Gate.withPermit { safeGameFeed("category:GAME:Casual") } }
                                val cozyD = async { wave2Gate.withPermit { safeGameFeed("arcade_collection:cozy") } }
                                val updatedD = async { wave2Gate.withPermit { safeGameFeed("arcade_collection:updated") } }
                                val wordD = async { wave2Gate.withPermit { safeGameFeed("category:GAME:Word") } }

                                Wave2Pools(
                                    card = cardD.await(),
                                    adventure = adventureD.await(),
                                    sports = sportsD.await(),
                                    family = familyD.await(),
                                    casual = casualD.await(),
                                    cozy = cozyD.await(),
                                    updated = updatedD.await(),
                                    word = wordD.await()
                                )
                            }
                        }
                        ensureActive()
                        lastWave2 = wave2
                        liveState = withContext(Dispatchers.Default) {
                            ArcadeCurator.buildLiveState(lastWave1, lastWave2)
                        }
                        recomputeAndEmit(isRefreshing = false, persistIfVerified = true, emitToUi = false)
                    }
                    return@launch
                } else {
                    // Stale visible cache (>= 30 min): keep visible Arcade cards untouched and refresh
                    // quietly into disk cache for next launch or explicit pull-to-refresh.
                    enrichJob = viewModelScope.launch {
                        val wave1Gate = Semaphore(4)
                        val wave1 = withContext(Dispatchers.IO) {
                            coroutineScope {
                                val streamD = async { wave1Gate.withPermit { safeGameFeed("arcade") } }
                                val editorsD = async { wave1Gate.withPermit { safeGameFeed("editors_picks_games") } }
                                val topArcadeD = async { wave1Gate.withPermit { safeGameFeed("top_arcade_games") } }
                                val newFreeD = async { wave1Gate.withPermit { safeGameFeed("new_free_games") } }
                                val classicsD = async { wave1Gate.withPermit { safeGameFeed("arcade_collection:classics") } }
                                val actionD = async { wave1Gate.withPermit { safeGameFeed("category:GAME:Action") } }
                                val puzzleD = async { wave1Gate.withPermit { safeGameFeed("arcade_collection:puzzle") } }
                                val grossingD = async { wave1Gate.withPermit { safeGameFeed("top_grossing_games") } }
                                val multiD = async { wave1Gate.withPermit { safeGameFeed("arcade_collection:multiplayer") } }
                                val racingD = async { wave1Gate.withPermit { safeGameFeed("category:GAME:Racing") } }
                                val strategyD = async { wave1Gate.withPermit { safeGameFeed("category:GAME:Strategy") } }

                                Wave1Pools(
                                    arcadeStream = streamD.await(),
                                    editorsPicks = editorsD.await(),
                                    topArcade = topArcadeD.await(),
                                    newFree = newFreeD.await(),
                                    classics = classicsD.await(),
                                    action = actionD.await(),
                                    puzzle = puzzleD.await(),
                                    grossing = grossingD.await(),
                                    multiplayer = multiD.await(),
                                    racing = racingD.await(),
                                    strategy = strategyD.await()
                                )
                            }
                        }
                        ensureActive()
                        if (wave1 != Wave1Pools()) lastWave1 = wave1
                        val wave2Gate = Semaphore(3)
                        val wave2 = withContext(Dispatchers.IO) {
                            coroutineScope {
                                val cardD = async { wave2Gate.withPermit { safeGameFeed("category:GAME:Card") } }
                                val adventureD = async { wave2Gate.withPermit { safeGameFeed("category:GAME:Adventure") } }
                                val sportsD = async { wave2Gate.withPermit { safeGameFeed("category:GAME:Sports") } }
                                val familyD = async { wave2Gate.withPermit { safeGameFeed("category:GAME:Family", allowEducational = true) } }
                                val casualD = async { wave2Gate.withPermit { safeGameFeed("category:GAME:Casual") } }
                                val cozyD = async { wave2Gate.withPermit { safeGameFeed("arcade_collection:cozy") } }
                                val updatedD = async { wave2Gate.withPermit { safeGameFeed("arcade_collection:updated") } }
                                val wordD = async { wave2Gate.withPermit { safeGameFeed("category:GAME:Word") } }

                                Wave2Pools(
                                    card = cardD.await(),
                                    adventure = adventureD.await(),
                                    sports = sportsD.await(),
                                    family = familyD.await(),
                                    casual = casualD.await(),
                                    cozy = cozyD.await(),
                                    updated = updatedD.await(),
                                    word = wordD.await()
                                )
                            }
                        }
                        ensureActive()
                        if (wave2 != Wave2Pools()) lastWave2 = wave2
                        liveState = withContext(Dispatchers.Default) {
                            ArcadeCurator.buildLiveState(lastWave1, lastWave2)
                        }
                        recomputeAndEmit(isRefreshing = false, persistIfVerified = true, emitToUi = false)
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

    private fun currentGamesTabShowcasePackages(): Set<String> {
        val gamesState = (repository as? PlayAppRepository)
            ?.getCachedGamesState(GamesUiState::class.java)
            ?: return emptySet()
        return buildSet {
            gamesState.heroEditorialCards.forEach { add(it.app.packageName) }
            gamesState.eventsYouMightLike.forEach { add(it.app.packageName) }
        }
    }

    private suspend fun probeAppsInBatches(apps: List<AppInfo>) {
        if (apps.isEmpty()) return
        val probeGate = Semaphore(3)
        val results = withContext(Dispatchers.IO) {
            coroutineScope {
                apps.map { app ->
                    async {
                        probeGate.withPermit {
                            val urls = ArtworkMediaMetrics.findVerifiedLandscapeUrls(
                                context = appContext,
                                app = app,
                                minAspect = ArtworkMediaMetrics.MIN_LANDSCAPE_ASPECT,
                                maxAspect = ArtworkMediaMetrics.MAX_LANDSCAPE_ASPECT,
                                maxCount = 1,
                                rejectBrightOrPlain = true
                            )
                            val fallbackFg = if (urls.isEmpty() && !verifiedCollectionFallbackMap.containsKey(app.packageName)) {
                                ArtworkMediaMetrics.findFallbackLandscapeFeatureGraphic(
                                    context = appContext,
                                    app = app
                                )
                            } else null
                            Triple(app.packageName, urls, fallbackFg)
                        }
                    }
                }.awaitAll()
            }
        }
        val landscapes = results.associate { it.first to it.second }
        if (landscapes.isNotEmpty()) verifiedLandscapeMap = verifiedLandscapeMap + landscapes
        val fallbacks = results.mapNotNull { (pkg, _, fg) -> fg?.let { pkg to it } }.toMap()
        if (fallbacks.isNotEmpty()) verifiedCollectionFallbackMap = verifiedCollectionFallbackMap + fallbacks
    }

    private suspend fun runEnrichmentAndPaletteWarmup(
        targetLive: ArcadeLiveState,
        baselineState: ArcadeCuratedUiState,
        emitEvenIfNoNewProbes: Boolean = false
    ) {
        val gamesTabExcluded = currentGamesTabShowcasePackages()
        val probeCandidates = withContext(Dispatchers.Default) {
            ArcadeCurator.selectProbeCandidates(
                liveState = targetLive,
                localCatalog = localCatalog,
                excludedFromGamesTabPkgs = gamesTabExcluded
            ).filterNot { verifiedLandscapeMap.containsKey(it.packageName) }
        }
        var currentCurated = baselineState
        if (probeCandidates.isNotEmpty()) {
            val needEnrich = withContext(Dispatchers.Default) {
                probeCandidates.filter {
                    it.screenshots.isEmpty() && it.featureGraphicUrl.isNullOrBlank()
                }.take(8)
            }
            if (needEnrich.isNotEmpty()) {
                val enriched = (repository as? PlayAppRepository)
                    ?.enrichShowcaseGames(needEnrich, maxFetch = 8)
                    .orEmpty()
                if (enriched.isNotEmpty()) {
                    enrichedGamesMap = enrichedGamesMap + enriched
                }
            }

            val resolvedList = withContext(Dispatchers.Default) {
                probeCandidates.map { enrichedGamesMap[it.packageName] ?: it }
            }
            probeAppsInBatches(resolvedList)
        }

        // Check in-memory before emitting whether any Explore Collections genre still has 0 clean hits
        val preFallbackCurated = withContext(Dispatchers.Default) {
            ArcadeCurator.curateUiState(
                liveState = liveState,
                localCatalog = localCatalog,
                enrichedGamesMap = enrichedGamesMap,
                verifiedEditorialMap = verifiedEditorialMap,
                verifiedLandscapeMap = verifiedLandscapeMap,
                daySeed = daySeed,
                isRefreshing = false,
                excludedFromGamesTabPkgs = gamesTabExcluded,
                verifiedCollectionFallbackMap = verifiedCollectionFallbackMap
            )
        }
        val missingFeedKeys = preFallbackCurated.exploreCollections
            .filter { it.artworkUrl.isNullOrBlank() }
            .mapTo(HashSet()) { it.feedKey }

        if (missingFeedKeys.isNotEmpty()) {
            val alreadyCheckedFallbacks = verifiedCollectionFallbackMap.keys
            val currentLive = liveState
            val fallbackCandidates = withContext(Dispatchers.Default) {
                val puzzleGenres = setOf("GAME_PUZZLE", "GAME_WORD", "GAME_BOARD")
                val strategyGenres = setOf("GAME_STRATEGY", "GAME_ROLE_PLAYING")
                fun collectGenreFallbacks(
                    pool: List<AppInfo>,
                    genreFilter: ((AppInfo) -> Boolean)? = null
                ): List<AppInfo> =
                    deduplicateFranchiseVariants(
                        pool.map { enrichedGamesMap[it.packageName] ?: it }
                            .filter { app ->
                                isShowcaseQualityGame(app) &&
                                    app.packageName !in alreadyCheckedFallbacks &&
                                    (genreFilter == null || genreFilter(app))
                            }
                            .distinctBy { it.packageName }
                    ).let { eligible ->
                        val fresh = eligible.filterNot { it.packageName in gamesTabExcluded }
                        val overlap = eligible.filter { it.packageName in gamesTabExcluded }
                        (fresh + overlap).take(6)
                    }

                buildList {
                    if ("arcade_collection:multiplayer" in missingFeedKeys) {
                        addAll(collectGenreFallbacks(currentLive.multiplayerGames))
                    }
                    if ("category:GAME:Action" in missingFeedKeys) {
                        addAll(
                            collectGenreFallbacks(currentLive.actionGames + currentLive.showcasePool) {
                                canonicalGameGenre(it) == "GAME_ACTION"
                            }
                        )
                    }
                    if ("arcade_collection:puzzle" in missingFeedKeys) {
                        addAll(
                            collectGenreFallbacks(currentLive.puzzleGames + currentLive.wordGames + currentLive.showcasePool) {
                                canonicalGameGenre(it) in puzzleGenres
                            }
                        )
                    }
                    if ("category:GAME:Racing" in missingFeedKeys) {
                        addAll(
                            collectGenreFallbacks(currentLive.racingGames + currentLive.showcasePool) {
                                canonicalGameGenre(it) == "GAME_RACING"
                            }
                        )
                    }
                    if ("category:GAME:Strategy" in missingFeedKeys) {
                        addAll(
                            collectGenreFallbacks(currentLive.strategyGames + currentLive.showcasePool) {
                                canonicalGameGenre(it) in strategyGenres
                            }
                        )
                    }
                }.distinctBy { it.packageName }
            }

            if (fallbackCandidates.isNotEmpty()) {
                val needFgEnrich = withContext(Dispatchers.Default) {
                    fallbackCandidates.filter {
                        it.screenshots.isEmpty() &&
                            it.featureGraphicUrl.isNullOrBlank() &&
                            it.featuredImageUrl.isNullOrBlank()
                    }.take(4)
                }
                if (needFgEnrich.isNotEmpty()) {
                    val fgEnriched = (repository as? PlayAppRepository)
                        ?.enrichShowcaseGames(needFgEnrich, maxFetch = 4)
                        .orEmpty()
                    if (fgEnriched.isNotEmpty()) {
                        enrichedGamesMap = enrichedGamesMap + fgEnriched
                    }
                }

                val resolvedFallbacks = withContext(Dispatchers.Default) {
                    fallbackCandidates.map { enrichedGamesMap[it.packageName] ?: it }
                }
                val fallbackGate = Semaphore(3)
                val fallbackHits = withContext(Dispatchers.IO) {
                    coroutineScope {
                        resolvedFallbacks.map { app ->
                            async {
                                fallbackGate.withPermit {
                                    ArtworkMediaMetrics.findFallbackLandscapeFeatureGraphic(
                                        context = appContext,
                                        app = app
                                    )?.let { url -> app.packageName to url }
                                }
                            }
                        }.awaitAll().filterNotNull().toMap()
                    }
                }
                if (fallbackHits.isNotEmpty()) {
                    verifiedCollectionFallbackMap = verifiedCollectionFallbackMap + fallbackHits
                }
            }
        }

        if (probeCandidates.isNotEmpty() || missingFeedKeys.isNotEmpty() || emitEvenIfNoNewProbes) {
            currentCurated = recomputeAndEmit(isRefreshing = false, persistIfVerified = true)
        }
        warmPaletteFor(currentCurated)
    }

    private suspend fun safeGameFeed(
        feedKey: String,
        allowEducational: Boolean = false
    ): List<AppInfo> {
        val raw = runCatching { repository.browseFeed(feedKey).apps }.getOrDefault(emptyList())
        return withContext(Dispatchers.Default) {
            deduplicateFranchiseVariants(
                raw.filter { app ->
                    val ok = if (allowEducational) isGameOnly(app) else isGeneralArcadeEligible(app)
                    ok && app.name.isNotBlank() && !app.iconUrl.isNullOrBlank()
                }.distinctBy { it.packageName }
            )
        }
    }

    private suspend fun recomputeAndEmit(
        isRefreshing: Boolean,
        persistIfVerified: Boolean = false,
        emitToUi: Boolean = true
    ): ArcadeCuratedUiState {
        val prevState = _uiState.value
        val gamesTabExcluded = currentGamesTabShowcasePackages()
        val curatedRaw = withContext(Dispatchers.Default) {
            ArcadeCurator.curateUiState(
                liveState = liveState,
                localCatalog = localCatalog,
                enrichedGamesMap = enrichedGamesMap,
                verifiedEditorialMap = verifiedEditorialMap,
                verifiedLandscapeMap = verifiedLandscapeMap,
                daySeed = daySeed,
                isRefreshing = isRefreshing,
                excludedFromGamesTabPkgs = gamesTabExcluded,
                verifiedCollectionFallbackMap = verifiedCollectionFallbackMap
            )
        }
        val wave1Empty = lastWave1 == Wave1Pools()
        val wave2Empty = lastWave2 == Wave2Pools()
        val hasVerifiedLandscapes = verifiedLandscapeMap.isNotEmpty() || verifiedCollectionFallbackMap.isNotEmpty()
        val curated = if (wave1Empty && prevState.editorsApps.isNotEmpty()) {
            prevState.copy(isRefreshing = isRefreshing)
        } else if (wave2Empty && prevState.sportsApps.isNotEmpty()) {
            curatedRaw.copy(
                sportsApps = prevState.sportsApps,
                familyApps = prevState.familyApps.ifEmpty { curatedRaw.familyApps },
                cozyApps = prevState.cozyApps.ifEmpty { curatedRaw.cozyApps },
                updatedApps = prevState.updatedApps.ifEmpty { curatedRaw.updatedApps },
                exploreCollections = if (hasVerifiedLandscapes) {
                    curatedRaw.exploreCollections
                } else {
                    prevState.exploreCollections.ifEmpty { curatedRaw.exploreCollections }
                },
                prewarmedByCategory = curatedRaw.prewarmedByCategory.mapValues { (key, value) ->
                    value.ifEmpty { prevState.prewarmedByCategory[key] ?: value }
                },
                heroBanners = curatedRaw.heroBanners.ifEmpty { prevState.heroBanners },
                spotlightGame = if (hasVerifiedLandscapes) curatedRaw.spotlightGame else (curatedRaw.spotlightGame ?: prevState.spotlightGame),
                spotlightArtUrl = if (hasVerifiedLandscapes) curatedRaw.spotlightArtUrl else (curatedRaw.spotlightArtUrl ?: prevState.spotlightArtUrl),
                gameOfTheDay = curatedRaw.gameOfTheDay ?: prevState.gameOfTheDay,
                gameOfTheDayBanner = curatedRaw.gameOfTheDayBanner ?: prevState.gameOfTheDayBanner,
                featuredCarouselCards = if (hasVerifiedLandscapes) curatedRaw.featuredCarouselCards else curatedRaw.featuredCarouselCards.ifEmpty { prevState.featuredCarouselCards },
                popularShowcases = if (hasVerifiedLandscapes) curatedRaw.popularShowcases else curatedRaw.popularShowcases.ifEmpty { prevState.popularShowcases }
            )
        } else {
            curatedRaw.copy(
                editorsApps = curatedRaw.editorsApps.ifEmpty { prevState.editorsApps },
                topArcadeApps = curatedRaw.topArcadeApps.ifEmpty { prevState.topArcadeApps },
                newApps = curatedRaw.newApps.ifEmpty { prevState.newApps },
                classicsApps = curatedRaw.classicsApps.ifEmpty { prevState.classicsApps },
                heroBanners = curatedRaw.heroBanners.ifEmpty { prevState.heroBanners },
                spotlightGame = if (hasVerifiedLandscapes) curatedRaw.spotlightGame else (curatedRaw.spotlightGame ?: prevState.spotlightGame),
                spotlightArtUrl = if (hasVerifiedLandscapes) curatedRaw.spotlightArtUrl else (curatedRaw.spotlightArtUrl ?: prevState.spotlightArtUrl),
                gameOfTheDay = curatedRaw.gameOfTheDay ?: prevState.gameOfTheDay,
                gameOfTheDayBanner = curatedRaw.gameOfTheDayBanner ?: prevState.gameOfTheDayBanner,
                featuredCarouselCards = if (hasVerifiedLandscapes) curatedRaw.featuredCarouselCards else curatedRaw.featuredCarouselCards.ifEmpty { prevState.featuredCarouselCards },
                popularShowcases = if (hasVerifiedLandscapes) curatedRaw.popularShowcases else curatedRaw.popularShowcases.ifEmpty { prevState.popularShowcases }
            )
        }
        val installed = InstalledPackageMonitor.currentInstalledVersions()
        val resolvedCurated = if (installed != null) curated.withInstallSnapshot(installed) else curated
        if (emitToUi) {
            _uiState.value = resolvedCurated
        }
        if (!isRefreshing &&
            resolvedCurated.editorsApps.isNotEmpty() &&
            resolvedCurated.spotlightGame != null &&
            resolvedCurated.featuredCarouselCards.isNotEmpty() &&
            resolvedCurated.popularShowcases.isNotEmpty()
        ) {
            if (emitToUi) {
                (repository as? PlayAppRepository)?.cacheArcadeState(resolvedCurated)
            }
            val allCollectionsHaveArt = resolvedCurated.exploreCollections.isNotEmpty() &&
                resolvedCurated.exploreCollections.all { !it.artworkUrl.isNullOrBlank() }
            if (lastWave1 != Wave1Pools() &&
                (allCollectionsHaveArt || (persistIfVerified && (verifiedLandscapeMap.isNotEmpty() || verifiedCollectionFallbackMap.isNotEmpty())) || verifiedLandscapeMap.values.any { it.isNotEmpty() })
            ) {
                withContext(Dispatchers.IO) {
                    diskStore.save(resolvedCurated, daySeed)
                }
            }
        }
        return resolvedCurated
    }

    private fun ArcadeCuratedUiState.withInstallSnapshot(versions: Map<String, Long>): ArcadeCuratedUiState {
        fun mapApps(list: ImmutableList<AppInfo>): ImmutableList<AppInfo> =
            list.map { SearchRepository.resolveAppInstallState(it, versions) }.toImmutableList()

        return copy(
            editorsApps = mapApps(editorsApps),
            topArcadeApps = mapApps(topArcadeApps),
            newApps = mapApps(newApps),
            classicsApps = mapApps(classicsApps),
            sportsApps = mapApps(sportsApps),
            familyApps = mapApps(familyApps),
            cozyApps = mapApps(cozyApps),
            puzzleApps = mapApps(puzzleApps),
            updatedApps = mapApps(updatedApps),
            forYouApps = mapApps(forYouApps),
            heroBanners = heroBanners.map { it.copy(app = SearchRepository.resolveAppInstallState(it.app, versions)) }.toImmutableList(),
            spotlightGame = spotlightGame?.let { SearchRepository.resolveAppInstallState(it, versions) },
            gameOfTheDay = gameOfTheDay?.let { SearchRepository.resolveAppInstallState(it, versions) },
            featuredCarouselCards = featuredCarouselCards.map { it.copy(app = SearchRepository.resolveAppInstallState(it.app, versions)) }.toImmutableList(),
            popularShowcases = popularShowcases.map { it.copy(app = SearchRepository.resolveAppInstallState(it.app, versions)) }.toImmutableList(),
            exploreCollections = exploreCollections.map { col ->
                col.copy(leadApp = col.leadApp?.let { SearchRepository.resolveAppInstallState(it, versions) })
            }.toImmutableList(),
            prewarmedByCategory = prewarmedByCategory.mapValues { (_, list) -> mapApps(list) }
        )
    }

    private fun warmVisibleIcons(state: ArcadeCuratedUiState) {
        val visibleIcons = (
            state.editorsApps.take(6) +
                state.topArcadeApps.take(6)
            )
            .mapNotNull { it.iconUrl?.let { u -> upgradePlayImageUrl(u, 256) } }
            .distinct()
        val loader = appContext.imageLoader
        visibleIcons.forEach { url ->
            loader.enqueue(
                ImageRequest.Builder(appContext)
                    .data(url)
                    .size(icon62Px, icon62Px)
                    .precision(Precision.INEXACT)
                    .scale(Scale.FILL)
                    .memoryCacheKey("$url|${icon62Px}x${icon62Px}")
                    .build()
            )
        }
    }

    private suspend fun warmPaletteFor(state: ArcadeCuratedUiState) {
        val studioUrls = ArrayList<String>(16)
        val bottomUrls = ArrayList<String>(12)
        state.heroBanners.forEach { banner ->
            studioUrls += banner.bannerUrl
        }
        state.spotlightArtUrl?.let { studioUrls += it }
        (state.gameOfTheDayBanner ?: state.gameOfTheDay?.iconUrl)?.let { studioUrls += it }
        state.exploreCollections.forEach { col ->
            val u = col.artworkUrl ?: col.leadApp?.iconUrl
            if (!u.isNullOrBlank()) {
                bottomUrls += u
                studioUrls += u
            }
        }
        state.featuredCarouselCards.forEach { card ->
            bottomUrls += card.artworkUrl
            studioUrls += card.artworkUrl
        }
        state.popularShowcases.forEach { card ->
            card.mediaUrls.firstOrNull()?.let { studioUrls += it }
        }
        ArtworkPalette.warmColors(
            context = appContext,
            studioUrls = studioUrls,
            bottomEdgeUrls = bottomUrls
        )
    }

    companion object {
        private const val REFRESH_BUDGET_MS = 3_800L

        fun factory(
            application: Application,
            repository: AppRepository
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return ArcadeViewModel(application, repository) as T
            }
        }
    }
}
