package com.ios27.appstore.ui.screens

import android.app.Application
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import coil.imageLoader
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.ImmutableList
import com.ios27.appstore.data.model.InstallState
import com.ios27.appstore.data.model.cleanDisplayName
import com.ios27.appstore.data.model.deduplicateFranchiseVariants
import com.ios27.appstore.data.model.emptyImmutableList
import com.ios27.appstore.data.model.formatAppCategoryLabel
import com.ios27.appstore.data.model.isNonGameAppEligible
import com.ios27.appstore.data.model.isShowcaseQualityApp
import com.ios27.appstore.data.model.samePlayAsset
import com.ios27.appstore.data.model.showcasePopularityScore
import com.ios27.appstore.data.model.toImmutableList
import com.ios27.appstore.data.model.upgradePlayImageUrl
import com.ios27.appstore.data.network.NetworkMonitor
import com.ios27.appstore.data.remote.NetworkModule
import com.ios27.appstore.data.remote.apple.AppleEditorialEventItem
import com.ios27.appstore.data.remote.apple.AppleEditorialFeed
import com.ios27.appstore.data.remote.apple.AppleEditorialHeroItem
import com.ios27.appstore.data.remote.apple.AppleEditorialSource
import com.ios27.appstore.data.remote.apple.CrossMatchResolver
import com.ios27.appstore.data.remote.apple.MatchedAppleEditorial
import com.ios27.appstore.data.remote.apple.MatchedAppleEvent
import com.ios27.appstore.data.remote.apple.MatchedAppleHero
import com.ios27.appstore.data.remote.apple.PlayAppSummary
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
import com.ios27.appstore.ui.components.ArtworkMediaMetrics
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
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.time.LocalDate
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt

@Immutable
internal data class AppsEditorialHero(
    val app: AppInfo,
    val eyebrow: String,
    val headline: String,
    val subtitle: String,
    val artworkUrl: String? = null,
    val artworkBgColorArgb: Long? = null,
    val isAppleEditorial: Boolean = false,
    val videoUrl: String? = null
)

@Immutable
internal data class AppsEventCard(
    val app: AppInfo,
    val eyebrow: String,
    val badge: String,
    val title: String,
    val artworkUrl: String? = null,
    val artworkBgColorArgb: Long? = null,
    val isAppleEditorial: Boolean = false,
    val subtitle: String = "",
    val videoUrl: String? = null
)

@Immutable
internal data class AppsWave1Pools(
    val essential: List<AppInfo> = emptyList(),
    val topFree: List<AppInfo> = emptyList(),
    val missed: List<AppInfo> = emptyList(),
    val latestFinds: List<AppInfo> = emptyList(),
    val editorsChoice: List<AppInfo> = emptyList(),
    val homeStream: List<AppInfo> = emptyList()
)

@Immutable
internal data class AppsWave2Pools(
    val freshlyUpdated: List<AppInfo> = emptyList(),
    val popular: List<AppInfo> = emptyList(),
    val aiApps: List<AppInfo> = emptyList(),
    val popCulture: List<AppInfo> = emptyList(),
    val betterDay: List<AppInfo> = emptyList(),
    val fitness: List<AppInfo> = emptyList()
)

@Immutable
internal data class AppsCuratedUiState(
    val heroes: ImmutableList<AppsEditorialHero> = emptyImmutableList(),
    val essentialApps: ImmutableList<AppInfo> = emptyImmutableList(),
    val topFreeApps: ImmutableList<AppInfo> = emptyImmutableList(),
    val missedApps: ImmutableList<AppInfo> = emptyImmutableList(),
    val whatsHappeningEvents: ImmutableList<AppsEventCard> = emptyImmutableList(),
    val latestFindsApps: ImmutableList<AppInfo> = emptyImmutableList(),
    val editorsChoiceApps: ImmutableList<AppInfo> = emptyImmutableList(),
    val freshlyUpdatedApps: ImmutableList<AppInfo> = emptyImmutableList(),
    val popularApps: ImmutableList<AppInfo> = emptyImmutableList(),
    val eventsYouMightLike: ImmutableList<AppsEventCard> = emptyImmutableList(),
    val aiApps: ImmutableList<AppInfo> = emptyImmutableList(),
    val popCultureApps: ImmutableList<AppInfo> = emptyImmutableList(),
    val betterDayApps: ImmutableList<AppInfo> = emptyImmutableList(),
    val fitnessApps: ImmutableList<AppInfo> = emptyImmutableList(),
    val isRefreshing: Boolean = false,
    val isHeroLoading: Boolean = true
)

/**
 * Pure off-main curation, strict cross-shelf deduplication, verified `1280px` landscape
 * media gating, and honest copy formatting for [AppsViewModel].
 */
internal object AppsCurator {

    private val HERO_EYEBROWS = listOf("NOW AVAILABLE", "NEW UPDATE", "FEATURED", "EDITORS' PICK", "APP SPOTLIGHT")
    private val EVENT_EYEBROWS_1 = listOf("HAPPENING NOW", "NEW UPDATE", "IN THE SPOTLIGHT", "LIVE NOW")
    private val EVENT_EYEBROWS_2 = listOf("NEW FEATURES", "WORTH NOTING", "EDITORS' FOCUS", "TRENDING NOW")

    private val EDITORS_CHOICE_SPAM_TOKENS = listOf(
        "2026",
        "2025",
        "pdf reader",
        "cleaner",
        "booster",
        "earn money",
        "junk clean",
        "ram boost",
        "battery saver",
        "antivirus"
    )

    fun isEditorsChoiceCleanApp(app: AppInfo): Boolean {
        if (!isNonGameAppEligible(app)) return false
        val titleLower = app.name.lowercase(Locale.US)
        val pkgLower = app.packageName.lowercase(Locale.US)
        val summaryLower = app.summary.lowercase(Locale.US)
        return EDITORS_CHOICE_SPAM_TOKENS.none { token ->
            titleLower.contains(token) || pkgLower.contains(token) || summaryLower.contains(token)
        }
    }

    fun curateUiState(
        w1: AppsWave1Pools,
        w2: AppsWave2Pools,
        localCatalog: List<AppInfo>,
        enrichedMap: Map<String, AppInfo>,
        verifiedLandscapePhotoMap: Map<String, String> = emptyMap(),
        appleEditorial: MatchedAppleEditorial = MatchedAppleEditorial(),
        daySeed: Long,
        isRefreshing: Boolean,
        isHeroLoading: Boolean = true,
        allowLocalCatalogFallback: Boolean = false
    ): AppsCuratedUiState {
        fun enrich(app: AppInfo): AppInfo = enrichedMap[app.packageName] ?: app

        fun enrichMatched(playApp: AppInfo): AppInfo {
            val enriched = enrichedMap[playApp.packageName] ?: return playApp
            return if (playApp.screenshots.isNotEmpty() && enriched.screenshots.isEmpty()) playApp else enriched
        }

        val localNonGame = if (allowLocalCatalogFallback) {
            deduplicateFranchiseVariants(
                localCatalog.filter { isNonGameAppEligible(it) }
                    .sortedByDescending { showcasePopularityScore(it) }
            )
        } else {
            emptyList()
        }

        val fallbackPool = deduplicateFranchiseVariants(
            (w1.essential + w1.topFree + w1.homeStream + w1.editorsChoice +
                w1.missed + w1.latestFinds + w2.popular + w2.aiApps +
                w2.betterDay + w2.fitness + localNonGame)
                .map(::enrich)
                .filter { isNonGameAppEligible(it) }
                .distinctBy { it.packageName }
        )

        val aiShelfPkgs = w2.aiApps.take(9).mapTo(HashSet()) { it.packageName }
        val showcasePool = deduplicateFranchiseVariants(
            (w1.editorsChoice + w1.essential + w2.popular +
                w1.missed + w2.fitness + w2.betterDay + w2.aiApps + fallbackPool)
                .map(::enrich)
                .filter { isShowcaseQualityApp(it) }
                .distinctBy { it.packageName }
                .sortedByDescending { app ->
                    val aiKeepOut = if (app.packageName in aiShelfPkgs) -45.0 else 0.0
                    aiKeepOut + showcasePopularityScore(app)
                }
        ).rotateByDay(daySeed % 4L)

        // 1. Compute Heroes (target 5), What's Happening Now (target 4), and Events You Might Like (target 4) FIRST
        val usedEditorialHeadlines = HashSet<String>()
        val heroes = ArrayList<AppsEditorialHero>(5)
        val heroPkgs = HashSet<String>()

        for (matched in appleEditorial.heroes) {
            if (heroes.size >= 5) break
            val app = enrichMatched(matched.playApp)
            val art = matched.apple.artworkUrl.trim()
            if (!isNonGameAppEligible(app) || art.isBlank()) continue
            if (!heroPkgs.add(app.packageName)) continue

            val eyebrow = matched.apple.eyebrow.trim()
                .ifBlank { HERO_EYEBROWS[heroes.size % HERO_EYEBROWS.size] }
            val headline = matched.apple.headline.trim()
                .ifBlank { cleanEditorialHeadline(app, usedEditorialHeadlines) }
            val subtitle = matched.apple.subtitle.trim()
                .ifBlank { cleanHeroEditorialSubtitle(app) }
            usedEditorialHeadlines += headline.lowercase(Locale.US)

            heroes += AppsEditorialHero(
                app = app,
                eyebrow = eyebrow,
                headline = headline,
                subtitle = subtitle,
                artworkUrl = art,
                artworkBgColorArgb = matched.apple.artworkBgColorArgb,
                isAppleEditorial = true,
                videoUrl = matched.apple.videoUrl?.trim()?.takeIf { it.isNotBlank() }
            )
        }

        if (heroes.size < 5) {
            val needed = 5 - heroes.size
            val appleEventPkgs = appleEditorial.events.mapTo(HashSet()) { it.playApp.packageName }
            val candidatesWithVerifiedArt = showcasePool.filter { app ->
                app.packageName !in heroPkgs &&
                    !verifiedLandscapePhotoMap[app.packageName]
                        ?.trim()
                        ?.takeIf { it.isNotBlank() && !samePlayAsset(it, app.iconUrl) }
                        .isNullOrBlank()
            }
            val heroFallbackCandidates = candidatesWithVerifiedArt.filterNot {
                it.packageName in appleEventPkgs
            }
            val remainingHeroApps = pickDiverseCategories(
                candidates = heroFallbackCandidates,
                count = needed
            )
            for (app in remainingHeroApps) {
                if (heroes.size >= 5) break
                // Ban empty plain-color hero boxes: only promote Play fallback apps that have verified landscape artwork.
                val cleanLandscapeUrl = verifiedLandscapePhotoMap[app.packageName]
                    ?.trim()
                    ?.takeIf { it.isNotBlank() && !samePlayAsset(it, app.iconUrl) }
                    ?: continue
                if (!heroPkgs.add(app.packageName)) continue
                val idx = heroes.size
                heroes += AppsEditorialHero(
                    app = app,
                    eyebrow = HERO_EYEBROWS[idx % HERO_EYEBROWS.size],
                    headline = cleanEditorialHeadline(app, usedEditorialHeadlines),
                    subtitle = cleanHeroEditorialSubtitle(app),
                    artworkUrl = cleanLandscapeUrl,
                    artworkBgColorArgb = null,
                    isAppleEditorial = false
                )
            }
        }

        val eligibleAppleEvents = appleEditorial.events.mapNotNull { matched ->
            val app = enrichMatched(matched.playApp)
            val art = matched.apple.artworkUrl.trim()
            if (!isNonGameAppEligible(app) || art.isBlank() || app.packageName in heroPkgs) {
                null
            } else {
                matched.copy(playApp = app)
            }
        }.distinctBy { it.playApp.packageName }

        val (happeningNowApple, otherAppleEvents) = eligibleAppleEvents.partition {
            it.apple.statusEyebrow.contains("HAPPENING NOW", ignoreCase = true)
        }
        val prioritizedAppleEvents = happeningNowApple + otherAppleEvents

        val whatsHappening = ArrayList<AppsEventCard>(4)
        val event1Pkgs = HashSet<String>()
        for (matched in prioritizedAppleEvents) {
            if (whatsHappening.size >= 4) break
            val app = matched.playApp
            if (!event1Pkgs.add(app.packageName)) continue
            val idx = whatsHappening.size
            val badge = matched.apple.badge.trim().ifBlank { "LIVE EVENT" }
            val rawEyebrow = matched.apple.statusEyebrow.trim()
            val eyebrow = if (rawEyebrow.isBlank() || rawEyebrow.equals(badge, ignoreCase = true)) {
                EVENT_EYEBROWS_1[idx % EVENT_EYEBROWS_1.size]
            } else {
                rawEyebrow
            }
            val title = matched.apple.title.trim().ifBlank { cleanEventTitle(app, usedEditorialHeadlines) }
            usedEditorialHeadlines += title.lowercase(Locale.US)

            whatsHappening += AppsEventCard(
                app = app,
                eyebrow = eyebrow,
                badge = badge,
                title = title,
                artworkUrl = matched.apple.artworkUrl.trim(),
                artworkBgColorArgb = matched.apple.artworkBgColorArgb,
                isAppleEditorial = true,
                subtitle = matched.apple.subtitle.trim(),
                videoUrl = matched.apple.videoUrl?.trim()?.takeIf { it.isNotBlank() }
            )
        }

        if (whatsHappening.size < 4) {
            val needed = 4 - whatsHappening.size
            val eventPoolPreferred = showcasePool.filterNot {
                it.packageName in heroPkgs || it.packageName in event1Pkgs
            }
            val eventPool = if (eventPoolPreferred.size >= needed) {
                eventPoolPreferred
            } else {
                showcasePool.filterNot { it.packageName in event1Pkgs }
            }
            val fallbackEvents1 = pickDiverseCategories(eventPool, count = needed)
            for (app in fallbackEvents1) {
                if (whatsHappening.size >= 4) break
                val cleanLandscapeUrl = verifiedLandscapePhotoMap[app.packageName]
                    ?.trim()
                    ?.takeIf { it.isNotBlank() && !samePlayAsset(it, app.iconUrl) }
                if (!allowLocalCatalogFallback && cleanLandscapeUrl.isNullOrBlank()) continue
                if (!event1Pkgs.add(app.packageName)) continue
                val idx = whatsHappening.size
                whatsHappening += AppsEventCard(
                    app = app,
                    eyebrow = EVENT_EYEBROWS_1[idx % EVENT_EYEBROWS_1.size],
                    badge = if (app.changelog.isNotBlank()) "MAJOR UPDATE" else "LIVE EVENT",
                    title = cleanEventTitle(app, usedEditorialHeadlines),
                    artworkUrl = cleanLandscapeUrl,
                    artworkBgColorArgb = null,
                    isAppleEditorial = false
                )
            }
        }

        val eventsYouMightLike = ArrayList<AppsEventCard>(4)
        val event2Pkgs = HashSet<String>()
        val remainingAppleEvents = eligibleAppleEvents.filterNot { it.playApp.packageName in event1Pkgs }
        for (matched in remainingAppleEvents) {
            if (eventsYouMightLike.size >= 4) break
            val app = matched.playApp
            if (!event2Pkgs.add(app.packageName)) continue
            val idx = eventsYouMightLike.size
            val badge = matched.apple.badge.trim().ifBlank { "FEATURED" }
            val rawEyebrow = matched.apple.statusEyebrow.trim()
            val eyebrow = if (rawEyebrow.isBlank() || rawEyebrow.equals(badge, ignoreCase = true)) {
                EVENT_EYEBROWS_2[idx % EVENT_EYEBROWS_2.size]
            } else {
                rawEyebrow
            }
            val title = matched.apple.title.trim().ifBlank { cleanEventTitle(app, usedEditorialHeadlines) }
            usedEditorialHeadlines += title.lowercase(Locale.US)

            eventsYouMightLike += AppsEventCard(
                app = app,
                eyebrow = eyebrow,
                badge = badge,
                title = title,
                artworkUrl = matched.apple.artworkUrl.trim(),
                artworkBgColorArgb = matched.apple.artworkBgColorArgb,
                isAppleEditorial = true,
                subtitle = matched.apple.subtitle.trim(),
                videoUrl = matched.apple.videoUrl?.trim()?.takeIf { it.isNotBlank() }
            )
        }

        if (eventsYouMightLike.size < 4) {
            val needed = 4 - eventsYouMightLike.size
            val events2Preferred = showcasePool.filterNot {
                it.packageName in heroPkgs || it.packageName in event1Pkgs || it.packageName in event2Pkgs
            }
            val events2Pool = if (events2Preferred.size >= needed) {
                events2Preferred
            } else {
                showcasePool.filterNot { it.packageName in event1Pkgs || it.packageName in event2Pkgs }
            }
            val fallbackEvents2 = pickDiverseCategories(events2Pool, count = needed)
            for (app in fallbackEvents2) {
                if (eventsYouMightLike.size >= 4) break
                val cleanLandscapeUrl = verifiedLandscapePhotoMap[app.packageName]
                    ?.trim()
                    ?.takeIf { it.isNotBlank() && !samePlayAsset(it, app.iconUrl) }
                if (!allowLocalCatalogFallback && cleanLandscapeUrl.isNullOrBlank()) continue
                if (!event2Pkgs.add(app.packageName)) continue
                val idx = eventsYouMightLike.size
                eventsYouMightLike += AppsEventCard(
                    app = app,
                    eyebrow = EVENT_EYEBROWS_2[idx % EVENT_EYEBROWS_2.size],
                    badge = if (app.changelog.isNotBlank()) "MAJOR UPDATE" else "FEATURED",
                    title = cleanEventTitle(app, usedEditorialHeadlines),
                    artworkUrl = cleanLandscapeUrl,
                    artworkBgColorArgb = null,
                    isAppleEditorial = false
                )
            }
        }

        val featuredEditorialPkgs: Set<String> = heroPkgs + event1Pkgs + event2Pkgs

        // Track adjacent shelf exclusions + minimize global repeats so adjacent shelves never duplicate
        val shelfHistory = ArrayDeque<Set<String>>(3)
        val globalUsedCount = HashMap<String, Int>()

        fun commitShelf(apps: List<AppInfo>): List<AppInfo> {
            val clean = apps.distinctBy { it.packageName }
            if (shelfHistory.size >= 2) shelfHistory.removeFirst()
            val set = clean.mapTo(HashSet()) { it.packageName }
            shelfHistory.addLast(set)
            clean.forEach { app ->
                globalUsedCount[app.packageName] = (globalUsedCount[app.packageName] ?: 0) + 1
            }
            return clean
        }

        fun pickShelf(
            primary: List<AppInfo>,
            secondary: List<AppInfo> = emptyList(),
            count: Int = 9,
            minCount: Int = 9,
            allowPaidMix: Boolean = false,
            preferCuratedOrder: Boolean = false,
            excludedPackages: Set<String> = emptySet(),
            qualityFilter: (AppInfo) -> Boolean = ::isNonGameAppEligible
        ): List<AppInfo> {
            val adjacentBlocked = HashSet<String>()
            shelfHistory.forEach { adjacentBlocked.addAll(it) }

            val merged = deduplicateFranchiseVariants(
                (primary + secondary + fallbackPool)
                    .map(::enrich)
                    .filter(qualityFilter)
                    .distinctBy { it.packageName }
            )

            val eligiblePool = if (excludedPackages.isEmpty()) {
                merged
            } else {
                merged.filterNot { it.packageName in excludedPackages }
            }

            // Tier 1: unused globally AND not in adjacent shelves
            val tier1 = eligiblePool.filter {
                it.packageName !in adjacentBlocked && (globalUsedCount[it.packageName] ?: 0) == 0
            }
            // Tier 2: not in adjacent shelves (preserves explicit curated theme lineup when far down the feed)
            val tier2 = eligiblePool.filter {
                it.packageName !in adjacentBlocked && (globalUsedCount[it.packageName] ?: 0) > 0
            }
            val notAdjacent = eligiblePool.filter { it.packageName !in adjacentBlocked }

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
            if (selected.size < minCount) addFrom(eligiblePool, count)
            if (selected.size < minCount && excludedPackages.isNotEmpty()) {
                // Graceful backfill ONLY if the non-excluded pool has fewer than minCount items
                addFrom(merged.filter { it.packageName !in adjacentBlocked }, minCount)
                if (selected.size < minCount) addFrom(merged, minCount)
            }

            // When showcasing freshly updated paid & free apps, keep any genuinely paid entries near front
            val finalOrder = if (allowPaidMix) {
                val paid = selected.filter { !it.isFree && !it.formattedPrice.isNullOrBlank() }
                val free = selected.filterNot { !it.isFree && !it.formattedPrice.isNullOrBlank() }
                val mixed = ArrayList<AppInfo>(selected.size)
                var pi = 0; var fi = 0
                while (pi < paid.size || fi < free.size) {
                    if (pi < paid.size) mixed += paid[pi++]
                    if (fi < free.size) mixed += free[fi++]
                    if (fi < free.size) mixed += free[fi++]
                }
                mixed
            } else {
                selected
            }
            return commitShelf(finalOrder)
        }

        // Section 3: Essential Apps (9-12), excluding featured Hero+Events and topFree leads
        val topFreeLead = w1.topFree.take(6).mapTo(HashSet()) { it.packageName }
        val essentialPreferred = w1.essential.filterNot {
            it.packageName in featuredEditorialPkgs || it.packageName in topFreeLead
        }
        val essential = pickShelf(
            primary = essentialPreferred,
            secondary = w1.essential + w1.homeStream,
            count = 12,
            minCount = 9,
            excludedPackages = featuredEditorialPkgs
        )

        // Section 4: Top Free Apps (live Top Free non-game chart, ranked 1..15), excluding adjacent Essential Apps & Heroes
        val essentialSet = essential.mapTo(HashSet()) { it.packageName }
        val topFreePreferred = deduplicateFranchiseVariants(
            (w1.topFree + w1.homeStream + fallbackPool)
                .map(::enrich)
                .filter { isNonGameAppEligible(it) && it.packageName !in essentialSet && it.packageName !in heroPkgs }
                .distinctBy { it.packageName }
        )
        val topFreeBase = if (topFreePreferred.size >= 9) {
            topFreePreferred.take(15)
        } else {
            val backfill = deduplicateFranchiseVariants(
                (w1.topFree + w1.homeStream + fallbackPool)
                    .map(::enrich)
                    .filter { isNonGameAppEligible(it) && it.packageName !in essentialSet }
                    .distinctBy { it.packageName }
            ).ifEmpty {
                deduplicateFranchiseVariants(
                    w1.topFree.map(::enrich).filter { isNonGameAppEligible(it) }.distinctBy { it.packageName }
                )
            }
            (topFreePreferred + backfill.filter { b -> topFreePreferred.none { it.packageName == b.packageName } })
                .take(15)
        }
        val topFree = commitShelf(topFreeBase)

        // Section 5: Apps You Might Have Missed (9)
        val missed = pickShelf(
            primary = w1.missed,
            secondary = w1.latestFinds,
            count = 9,
            minCount = 9
        )

        // Section 8: Our Latest Finds (9), excluding featured Hero+Events
        val latestFinds = pickShelf(
            primary = w1.latestFinds,
            secondary = w1.homeStream,
            count = 9,
            minCount = 9,
            excludedPackages = featuredEditorialPkgs
        )

        // Section 9: Editors' Choice Apps (6-8 iconic clean showcase apps)
        val editorsChoice = pickShelf(
            primary = w1.editorsChoice,
            secondary = w1.essential,
            count = 8,
            minCount = 6,
            qualityFilter = ::isEditorsChoiceCleanApp
        )

        // Section 10: Freshly Updated Apps (9 recently updated free + paid utility/creative apps)
        val freshlyUpdated = pickShelf(
            primary = w2.freshlyUpdated,
            secondary = w1.missed,
            count = 9,
            minCount = 9,
            allowPaidMix = true
        )

        // Section 11: Popular Apps (9 mainstream apps), excluding featured Hero+Events
        val popular = pickShelf(
            primary = w2.popular,
            secondary = w1.topFree,
            count = 9,
            minCount = 9,
            excludedPackages = featuredEditorialPkgs
        )

        // Section 13: Get Started With AI Apps (9 real AI apps, strictly excluding Heroes)
        val aiApps = pickShelf(
            primary = w2.aiApps,
            secondary = w1.essential,
            count = 9,
            minCount = 9,
            preferCuratedOrder = true,
            excludedPackages = heroPkgs
        )

        // Section 14: Keep Up With Pop Culture (9)
        val popCulture = pickShelf(
            primary = w2.popCulture,
            secondary = w2.popular,
            count = 9,
            minCount = 9
        )

        // Section 15: A Better Version of Your Day (9)
        val betterDay = pickShelf(
            primary = w2.betterDay,
            secondary = w1.missed,
            count = 9,
            minCount = 9
        )

        // Section 16: Find the Right Fitness Routine (9)
        val fitness = pickShelf(
            primary = w2.fitness,
            secondary = w1.editorsChoice,
            count = 9,
            minCount = 9
        )

        return AppsCuratedUiState(
            heroes = heroes.toImmutableList(),
            essentialApps = essential.toImmutableList(),
            topFreeApps = topFree.toImmutableList(),
            missedApps = missed.toImmutableList(),
            whatsHappeningEvents = whatsHappening.toImmutableList(),
            latestFindsApps = latestFinds.toImmutableList(),
            editorsChoiceApps = editorsChoice.toImmutableList(),
            freshlyUpdatedApps = freshlyUpdated.toImmutableList(),
            popularApps = popular.toImmutableList(),
            eventsYouMightLike = eventsYouMightLike.toImmutableList(),
            aiApps = aiApps.toImmutableList(),
            popCultureApps = popCulture.toImmutableList(),
            betterDayApps = betterDay.toImmutableList(),
            fitnessApps = fitness.toImmutableList(),
            isRefreshing = isRefreshing,
            isHeroLoading = isHeroLoading
        )
    }

    private fun pickDiverseCategories(candidates: List<AppInfo>, count: Int): List<AppInfo> {
        if (candidates.size <= count) return candidates
        val out = ArrayList<AppInfo>(count)
        val usedCats = HashSet<String>()
        val usedPkgs = HashSet<String>()
        for (app in candidates) {
            if (out.size >= count) break
            val cat = formatAppCategoryLabel(app.category)
            if (usedCats.add(cat) && usedPkgs.add(app.packageName)) {
                out += app
            }
        }
        for (app in candidates) {
            if (out.size >= count) break
            if (usedPkgs.add(app.packageName)) out += app
        }
        return out
    }

    private data class EditorialCopy(
        val headline: String,
        val subtitle: String
    )

    private val WHITESPACE_REGEX = Regex("\\s+")

    private fun String.wordCount(): Int =
        trim().split(WHITESPACE_REGEX).count { it.isNotBlank() }

    private val PACKAGE_EDITORIAL_COPY: Map<String, EditorialCopy> = mapOf(
        "com.twitter.android" to EditorialCopy("Follow Breaking News Live", "Real-time posts, trends, and discussions"),
        "com.duolingo" to EditorialCopy("Learn Languages Every Day", "Bite-sized lessons and daily speaking"),
        "com.duolingo.math" to EditorialCopy("Master Everyday Math Fast", "Interactive puzzles for mental math skills"),
        "com.netflix.mediaclient" to EditorialCopy("Stream Hit Series Anywhere", "Award-winning shows, films, and originals"),
        "com.microsoft.office.excel" to EditorialCopy("Analyze Data On Mobile", "Spreadsheets, formulas, and mobile charts"),
        "com.microsoft.office.word" to EditorialCopy("Write and Edit Anywhere", "Create, format, and review rich documents"),
        "com.microsoft.office.powerpoint" to EditorialCopy("Present Polished Slides Fast", "Design and rehearse slide decks fast"),
        "com.microsoft.office.outlook" to EditorialCopy("Inbox and Calendar Unified", "Focused email, calendar, and smart search"),
        "com.microsoft.office.officehubrow" to EditorialCopy("All-In-One Office Suite", "Docs, spreadsheets, and PDFs in one"),
        "com.microsoft.teams" to EditorialCopy("Collaborate With Teams Live", "Video meetings, channels, and shared files"),
        "com.android.chrome" to EditorialCopy("Browse Fast and Securely", "Fast web browsing with synced tabs"),
        "com.einnovation.temu" to EditorialCopy("Shop Trending Everyday Deals", "Browse fashion, home goods, and gadgets"),
        "com.zhiliaoapp.musically" to EditorialCopy("Discover Short Video Trends", "Watch creators, clips, and viral sounds"),
        "com.ss.android.ugc.trill" to EditorialCopy("Discover Short Video Trends", "Watch creators, clips, and viral sounds"),
        "com.instagram.android" to EditorialCopy("Share Photos and Reels", "Stories, reels, and direct messaging daily"),
        "com.instagram.barcelona" to EditorialCopy("Join Real-Time Text Threads", "Share updates and follow lively replies"),
        "com.whatsapp" to EditorialCopy("Message Friends With Privacy", "Encrypted chats, voice notes, and calls"),
        "org.telegram.messenger" to EditorialCopy("Fast Cloud Messaging App", "Group channels, media sharing, and bots"),
        "com.snapchat.android" to EditorialCopy("Share Moments With Friends", "Instant snaps, lenses, and live stories"),
        "com.facebook.katana" to EditorialCopy("Connect Local Communities", "Groups, events, marketplace, and updates"),
        "com.facebook.orca" to EditorialCopy("Chat and Call Effortlessly", "Group chats, video calls, and reactions"),
        "com.openai.chatgpt" to EditorialCopy("Ask, Draft, and Brainstorm", "Conversational AI for writing and coding"),
        "com.anthropic.claude" to EditorialCopy("Think Deeply With Claude", "Thoughtful AI for writing and coding"),
        "com.google.android.apps.bard" to EditorialCopy("Create and Research Faster", "Multimodal Google AI for everyday tasks"),
        "ai.x.grok" to EditorialCopy("Real-Time Answers With Grok", "Live web insights and witty reasoning"),
        "com.microsoft.copilot" to EditorialCopy("Your Everyday AI Companion", "Draft, summarize, and generate images fast"),
        "ai.perplexity.app.android" to EditorialCopy("Search With Cited Answers", "Instant AI answers backed by sources"),
        "com.perplexity.app.android" to EditorialCopy("Search With Cited Answers", "Instant AI answers backed by sources"),
        "com.deepseek.chat" to EditorialCopy("Reason Through Complex Ideas", "Fast AI reasoning for coding tasks"),
        "com.spotify.music" to EditorialCopy("Music and Podcasts Anytime", "Personalized playlists, albums, and podcasts"),
        "com.google.android.youtube" to EditorialCopy("Watch Creators and Channels", "Long-form videos, shorts, and live streams"),
        "com.google.android.apps.youtube.music" to EditorialCopy("Stream Tracks and Remixes", "Official albums, live tracks, and mixes"),
        "com.shazam.android" to EditorialCopy("Identify Any Song Instantly", "Name tracks playing around you fast"),
        "com.soundcloud.android" to EditorialCopy("Explore Indie Audio Drops", "Stream indie tracks, mixes, and sets"),
        "com.canva.editor" to EditorialCopy("Design Graphics In Minutes", "Templates for posters, slides, and reels"),
        "com.lemon.lvoverseas" to EditorialCopy("Edit Crisp Videos Fast", "Cut clips, captions, and visual effects"),
        "com.niksoftware.snapseed" to EditorialCopy("Fine-Tune Every Photo", "Precision curves, RAW editing, and filters"),
        "com.adobe.lrmobile" to EditorialCopy("Pro Photo Color Grading", "Edit RAW photos with pro presets"),
        "com.vsco.cam" to EditorialCopy("Film-Inspired Photo Editing", "Classic film presets and camera controls"),
        "com.picsart.studio" to EditorialCopy("Remix Photos With AI", "Collages, cutouts, stickers, and filters"),
        "notion.id" to EditorialCopy("Organize Notes and Projects", "Docs, wikis, and tasks together cleanly"),
        "md.obsidian" to EditorialCopy("Connect Your Personal Notes", "Local markdown notes with graph links"),
        "com.todoist" to EditorialCopy("Plan Tasks Without Clutter", "Capture tasks, reminders, and daily habits"),
        "com.ticktick.task" to EditorialCopy("Master Tasks and Focus", "Checklists, calendars, and Pomodoro timers"),
        "com.dropbox.android" to EditorialCopy("Sync Files Across Devices", "Cloud backup, large transfers, and sharing"),
        "com.google.android.apps.docs" to EditorialCopy("Store and Share Files", "Secure cloud storage across every device"),
        "com.google.android.apps.docs.editors.docs" to EditorialCopy("Co-Author Docs In Real Time", "Write, comment, and edit docs together"),
        "com.google.android.apps.docs.editors.sheets" to EditorialCopy("Track Budgets and Data", "Collaborative sheets, formulas, and charts"),
        "com.google.android.apps.docs.editors.slides" to EditorialCopy("Create Polished Slide Decks", "Presentations edited and shared anywhere"),
        "com.google.android.apps.photos" to EditorialCopy("Back Up Every Memory", "Smart photo search, albums, and edits"),
        "com.google.android.apps.maps" to EditorialCopy("Navigate Cities Clearly", "Turn-by-turn routes, transit, and spots"),
        "com.discord" to EditorialCopy("Hang Out With Communities", "Voice channels, servers, and group chat"),
        "com.reddit.frontpage" to EditorialCopy("Explore Niche Communities", "Discussions, AMAs, and real user advice"),
        "com.pinterest" to EditorialCopy("Collect Visual Inspiration", "Save boards for style, decor, recipes"),
        "tv.twitch.android.app" to EditorialCopy("Watch Live Streams Together", "Interactive creator streams and live chat"),
        "com.letterboxd.letterboxd" to EditorialCopy("Log Every Film Watched", "Film diaries, reviews, and watchlists"),
        "com.strava" to EditorialCopy("Track Runs and Rides", "GPS route tracking, splits, and clubs"),
        "com.nike.ntc" to EditorialCopy("Train With Guided Workouts", "Coach-led strength, yoga, and mobility"),
        "com.nike.plusgps" to EditorialCopy("Pace Every Run Smarter", "Audio-guided runs and training milestones"),
        "com.myfitnesspal.android" to EditorialCopy("Log Meals and Macros", "Barcode calorie tracking and macro goals"),
        "com.calm.android" to EditorialCopy("Rest Deeper Every Night", "Meditation, breathing, and sleep stories"),
        "com.getsomeheadspace.android" to EditorialCopy("Build Mindful Daily Habits", "Guided meditation courses and focus audio"),
        "com.headspace.android" to EditorialCopy("Build Mindful Daily Habits", "Guided meditation courses and focus audio"),
        "com.paypal.android.p2pmobile" to EditorialCopy("Send and Checkout Safely", "Fast peer payments and purchase protection"),
        "com.revolut.revolut" to EditorialCopy("Spend Globally Without Fees", "Multi-currency cards, FX, and budgets"),
        "com.transferwise.android" to EditorialCopy("Move Money Across Borders", "Low-fee global transfers at fair rates"),
        "com.squareup.cash" to EditorialCopy("Send Cash In Seconds", "Instant peer transfers and debit card"),
        "com.ubercab" to EditorialCopy("Request Rides On Demand", "Track pickups, fares, and live arrivals"),
        "com.ubercab.eats" to EditorialCopy("Order Local Favorites Fast", "Order local dining and groceries fast"),
        "com.dd.doordash" to EditorialCopy("Meals Delivered To You", "Local dining, groceries, and fast delivery"),
        "com.amazon.mShop.android.shopping" to EditorialCopy("Shop Essentials With Ease", "Fast delivery updates, lists, and reviews"),
        "com.zzkko" to EditorialCopy("Browse Fresh Seasonal Styles", "New apparel drops and outfit inspiration"),
        "us.zoom.videomeetings" to EditorialCopy("Host Crisp Video Meetings", "HD video calls, screen share, chat"),
        "com.slack" to EditorialCopy("Keep Team Work Moving", "Team channels, huddles, and quick threads"),
        "com.linkedin.android" to EditorialCopy("Grow Your Career Network", "Job alerts, industry news, and connections"),
        "org.khanacademy.android" to EditorialCopy("Learn Math and Science", "Free math, science, and test lessons"),
        "com.quizlet.quizletandroid" to EditorialCopy("Study Smarter With Cards", "Practice tests, study sets, spaced recall"),
        "org.coursera.android" to EditorialCopy("Earn Career Certificates", "University courses, labs, and certificates"),
        "com.goodnotes.android" to EditorialCopy("Handwrite Notes Cleanly", "Digital notebooks, PDF markup, and folders"),
        "com.dayoneapp.dayone" to EditorialCopy("Capture Daily Life Memories", "Private daily journal, photos, and prompts"),
        "com.finch.finch" to EditorialCopy("Care For Daily Habits", "Gentle self-care goals with a pet"),
        "au.com.shiftyjelly.pocketcasts" to EditorialCopy("Listen To Podcasts Smarter", "Smart queues, trim silence, and chapters"),
        "cc.forestapp" to EditorialCopy("Stay Off Your Phone", "Focus timer that grows virtual trees"),
        "com.goodreads" to EditorialCopy("Track Every Book Read", "Track books, reviews, and reading goals"),
        "com.x8bit.bitwarden" to EditorialCopy("Protect Every Login Securely", "Secure password vault and passkey sync"),
        "org.mozilla.firefox" to EditorialCopy("Browse Without Trackers", "Tracker blocking, add-ons, and tab sync"),
        "net.protonvpn.android" to EditorialCopy("Browse Safely On Wi-Fi", "Encrypted VPN tunnels with strict privacy"),
        "com.trello" to EditorialCopy("Organize Projects On Boards", "Kanban boards, checklists, and team tasks"),
        "com.microsoft.todos" to EditorialCopy("Plan Every Day Clearly", "Daily planner lists synced across devices"),
        "com.google.android.keep" to EditorialCopy("Jot Quick Notes Anytime", "Color-coded notes, checklists, and memos"),
        "com.evernote" to EditorialCopy("Capture Notes and Scans", "Searchable notebooks, web clips, and tasks"),
        "se.perigee.android.seven" to EditorialCopy("Seven-Minute Daily Workouts", "Quick bodyweight workouts needing no gear"),
        "com.runtastic.android" to EditorialCopy("Log Runs and Distance", "GPS pace stats, goals, and tracking"),
        "com.alltrails.alltrails" to EditorialCopy("Explore Outdoor Trails Nearby", "Trail maps, elevation guides, and reviews"),
        "com.fitbit.FitbitMobile" to EditorialCopy("Track Sleep and Activity", "Daily steps, heart rate, and recovery"),
        "tunein.player" to EditorialCopy("Listen To Live Radio", "Live sports, news stations, and podcasts"),
        "com.clearchannel.iheartradio.controller" to EditorialCopy("Stream Radio and Podcasts", "Live stations, playlists, and artist radio"),
        "com.imdb.mobile" to EditorialCopy("Explore Movies and Casts", "Movie ratings, trailers, and watchlists"),
        "com.duckduckgo.mobile.android" to EditorialCopy("Search Without Being Tracked", "Private web search and tracker protection")
    )

    private val APP_EDITORIAL_SUBTITLE_POOLS: Map<String, String> = mapOf(
        "Social" to "Follow conversations, posts, and communities",
        "Social Networking" to "Connect with friends and communities",
        "Communication" to "Message and call contacts reliably",
        "Productivity" to "Organize tasks, notes, and schedules",
        "Entertainment" to "Stream shows, videos, and clips",
        "Photo & Video" to "Capture and edit crisp visuals",
        "Art & Design" to "Create illustrations, layouts, and graphics",
        "Music" to "Stream albums, mixes, and playlists",
        "Music & Audio" to "Stream albums, mixes, and playlists",
        "Health & Fitness" to "Track workouts, runs, and wellness",
        "Education" to "Build skills with guided lessons",
        "Finance" to "Manage budgets, cards, and transfers",
        "Shopping" to "Browse deals and track deliveries",
        "Food & Drink" to "Order meals and discover dining",
        "Medical" to "Manage health records and care",
        "Utilities" to "Fast tools for everyday tasks",
        "Tools" to "Fast tools for everyday tasks",
        "News & Magazines" to "Read breaking news and analysis",
        "Magazines & Newspapers" to "Read breaking news and analysis",
        "Business" to "Collaborate with teams and clients",
        "Travel & Local" to "Plan trips, stays, and routes",
        "Travel" to "Plan trips, stays, and routes",
        "Lifestyle" to "Personalize habits, hobbies, and routines",
        "Books & Reference" to "Read books, guides, and references",
        "Reference" to "Explore trusted guides and references",
        "Maps & Navigation" to "Navigate routes and local places",
        "Navigation" to "Navigate routes and local places",
        "Weather" to "Track live forecasts and radar",
        "Sports" to "Follow live scores and highlights"
    )

    private fun categoryLookupKeys(rawCategory: String): List<String> {
        val formattedRaw = rawCategory.trim()
            .removePrefix("APPLICATION_")
            .removePrefix("APP_")
            .replace("_AND_", " & ")
            .replace('_', ' ')
            .trim()
            .lowercase(Locale.US)
            .split(' ')
            .filter { it.isNotBlank() }
            .joinToString(" ") { w ->
                if (w == "&") "&" else w.replaceFirstChar { ch -> ch.uppercase(Locale.US) }
            }
        val displayLabel = formatAppCategoryLabel(rawCategory)
        return listOfNotNull(
            formattedRaw.takeIf { it.isNotBlank() },
            displayLabel.takeIf { it.isNotBlank() }
        ).distinct()
    }

    private fun cleanHeroEditorialSubtitle(app: AppInfo): String {
        val pkg = app.packageName.lowercase(Locale.US)
        PACKAGE_EDITORIAL_COPY[pkg]?.let { return it.subtitle }

        val raw = app.summary.trim()
            .split('.', '!', '?', '\n')
            .firstOrNull()
            ?.trim()
            .orEmpty()
        val dev = app.developer.trim()
        val hasCorpSuffix = dev.isNotBlank() && raw.contains(dev, ignoreCase = true)
        val hasCorpTokens = listOf("Inc.", "LLC", "Ltd.", "AB", "GmbH", "Corp", "Co.,", "Pte.")
            .any { raw.contains(it, ignoreCase = false) }
        val looksClean = raw.length in 14..42 &&
            raw.wordCount() in 4..6 &&
            raw.firstOrNull()?.isUpperCase() == true &&
            !raw.equals(app.name, ignoreCase = true) &&
            !raw.equals(cleanDisplayName(app.name), ignoreCase = true) &&
            !hasCorpSuffix && !hasCorpTokens &&
            !raw.contains(':') && !raw.contains('|') &&
            !raw.contains("...") && !raw.contains("…") &&
            IGNORED_HEADLINE_TOKENS.none { raw.contains(it, ignoreCase = true) }
        if (looksClean) return raw

        return categoryLookupKeys(app.category)
            .firstNotNullOfOrNull { APP_EDITORIAL_SUBTITLE_POOLS[it] }
            ?: "Essential mobile tools for daily tasks"
    }

    private val APP_EDITORIAL_HEADLINE_POOLS: Map<String, List<String>> = mapOf(
        "Social" to listOf(
            "Share Moments In Real Time",
            "Discover Communities Daily"
        ),
        "Social Networking" to listOf(
            "Stay Closer With Friends",
            "Private Chats Made Simple",
            "Keep Conversations Flowing"
        ),
        "Communication" to listOf(
            "Message and Call Clearly",
            "Stay Connected Every Day"
        ),
        "Productivity" to listOf(
            "Capture Ideas Instantly",
            "Focus Without Distractions",
            "Streamline Your Daily Work"
        ),
        "Entertainment" to listOf(
            "Stream Hit Shows & Films",
            "Cinema Magic Anywhere",
            "Shows Worth Watching Now"
        ),
        "Photo & Video" to listOf(
            "Pro Edits In Your Pocket",
            "Color Grade Every Shot",
            "Turn Clips Into Stories"
        ),
        "Art & Design" to listOf(
            "Create Bold Designs Fast",
            "Design Like A Studio Pro"
        ),
        "Music" to listOf(
            "Lossless Sound On Demand",
            "Fresh Mixes Every Morning"
        ),
        "Music & Audio" to listOf(
            "Lossless Sound On Demand",
            "Fresh Mixes Every Morning"
        ),
        "Health & Fitness" to listOf(
            "Train Smarter Every Day",
            "Guided Workouts Anywhere"
        ),
        "Education" to listOf(
            "Master New Skills Daily",
            "Bite-Sized Learning Loops"
        ),
        "Finance" to listOf(
            "Track Every Dollar Clearly",
            "Smarter Everyday Banking"
        ),
        "Shopping" to listOf(
            "Curated Finds Delivered",
            "Discover Everyday Deals"
        ),
        "Food & Drink" to listOf(
            "Order Fresh Meals Fast",
            "Discover Local Dining Gems"
        ),
        "Medical" to listOf(
            "Manage Care With Clarity",
            "Track Health Records Easily"
        ),
        "Utilities" to listOf(
            "Fast Tools For Daily Use",
            "Streamline Everyday Tasks"
        ),
        "Tools" to listOf(
            "Fast Tools For Daily Use",
            "Streamline Everyday Tasks"
        ),
        "News & Magazines" to listOf(
            "Follow Global News Live",
            "In-Depth Stories Every Day"
        ),
        "Magazines & Newspapers" to listOf(
            "Follow Global News Live",
            "In-Depth Stories Every Day"
        ),
        "Business" to listOf(
            "Move Team Projects Forward",
            "Work Smarter From Anywhere"
        ),
        "Travel & Local" to listOf(
            "Plan Trips With Confidence",
            "Explore New Places Nearby"
        ),
        "Travel" to listOf(
            "Plan Trips With Confidence",
            "Explore New Places Nearby"
        ),
        "Lifestyle" to listOf(
            "Elevate Daily Home Habits",
            "Build Calm Daily Routines"
        ),
        "Books & Reference" to listOf(
            "Read Books and Guides",
            "Trusted Answers On Demand"
        ),
        "Reference" to listOf(
            "Read Books and Guides",
            "Trusted Answers On Demand"
        )
    )

    private val DEFAULT_EDITORIAL_HEADLINES = listOf(
        "Built For Everyday Flow",
        "Standout Speed and Craft",
        "Elevate Your Daily Routine",
        "Smart Tools Simplified",
        "Work Smarter On Mobile",
        "Designed For Daily Clarity",
        "Smooth Everyday Essentials",
        "Fresh Tools Worth Trying"
    )

    private val IGNORED_HEADLINE_TOKENS = listOf(
        "shop on", "save on", "download", "%", "off ", "deal", "earn", "free ", "#1", "bug fix",
        "stability", "performance", "hope you", "thank you", "thanks for", "minor", "various", "what's new"
    )

    private fun cleanEditorialHeadline(app: AppInfo, usedHeadlines: MutableSet<String>): String {
        val pkg = app.packageName.lowercase(Locale.US)
        PACKAGE_EDITORIAL_COPY[pkg]?.headline?.let { mapped ->
            if (usedHeadlines.add(mapped.lowercase(Locale.US))) return mapped
        }

        val shortName = cleanDisplayName(app.name)
        val rawCandidate = app.summary.trim()
            .split('.', '!', '?', '\n', '—', '|')
            .firstOrNull()
            ?.trim()
            .orEmpty()
        val firstCharUpper = rawCandidate.firstOrNull()?.isUpperCase() == true
        val looksNatural = firstCharUpper &&
            rawCandidate.length in 10..30 &&
            rawCandidate.wordCount() in 3..5 &&
            !rawCandidate.equals(app.name, ignoreCase = true) &&
            !rawCandidate.equals(shortName, ignoreCase = true) &&
            !rawCandidate.contains(':') &&
            !rawCandidate.contains("...") &&
            !rawCandidate.contains("…") &&
            IGNORED_HEADLINE_TOKENS.none { tok -> rawCandidate.contains(tok, ignoreCase = true) }

        if (looksNatural && usedHeadlines.add(rawCandidate.lowercase(Locale.US))) {
            return rawCandidate
        }

        val pool = categoryLookupKeys(app.category)
            .flatMap { APP_EDITORIAL_HEADLINE_POOLS[it].orEmpty() } + DEFAULT_EDITORIAL_HEADLINES
        for (candidate in pool) {
            if (usedHeadlines.add(candidate.lowercase(Locale.US))) return candidate
        }
        val named = "Explore $shortName Today"
        return if (named.length <= 30 && named.wordCount() <= 5 && !named.contains(": ")) named
        else "Standout Tools For Mobile"
    }

    private fun cleanEventTitle(app: AppInfo, usedTitles: MutableSet<String>): String {
        val pkg = app.packageName.lowercase(Locale.US)
        PACKAGE_EDITORIAL_COPY[pkg]?.headline?.let { mapped ->
            if (mapped.length <= 30 && mapped.wordCount() <= 5 && usedTitles.add(mapped.lowercase(Locale.US))) {
                return mapped
            }
        }

        val chg = app.changelog.lineSequence()
            .map { it.trim().trimStart('-', '•', '*', '★').trim() }
            .firstOrNull { line ->
                line.firstOrNull()?.isUpperCase() == true &&
                    line.length in 10..30 &&
                    line.wordCount() in 2..5 &&
                    !line.endsWith("?") &&
                    !line.contains(':') &&
                    !line.contains("...") &&
                    !line.contains("…") &&
                    !line.contains("version", ignoreCase = true) &&
                    IGNORED_HEADLINE_TOKENS.none { tok -> line.contains(tok, ignoreCase = true) }
            }
        if (chg != null && usedTitles.add(chg.lowercase(Locale.US))) return chg

        val pool = (categoryLookupKeys(app.category)
            .flatMap { APP_EDITORIAL_HEADLINE_POOLS[it].orEmpty() } + DEFAULT_EDITORIAL_HEADLINES)
            .filter { it.length <= 30 && it.wordCount() <= 5 }
        for (candidate in pool) {
            if (usedTitles.add(candidate.lowercase(Locale.US))) return candidate
        }

        val shortName = cleanDisplayName(app.name)
        val fallback = "New In $shortName"
        return if (fallback.length <= 30 && fallback.wordCount() <= 5 && !fallback.contains(": ")) fallback
        else "Featured App Highlights"
    }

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
            .filter { it.apple.artworkUrl.isNotBlank() && isNonGameAppEligible(it.playApp) }
            .distinctBy { it.playApp.packageName }

        val mergedEvents = ArrayList<MatchedAppleEvent>()
        val eventIndexByPkg = HashMap<String, Int>()
        for (item in (fresh.events + existing.events)) {
            if (item.apple.artworkUrl.isBlank() || !isNonGameAppEligible(item.playApp)) continue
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

    /**
     * Rotates a multi-storefront [MatchedAppleEditorial] pool deterministically by [daySeed]
     * and, when [forceRotateUnshown] is true (e.g. pull-to-refresh or new calendar day),
     * promotes previously unshown apps to the front of Hero Editorial, What's Happening Now,
     * and Events You Might Like so every refresh surfaces fresh live cards and artwork.
     */
    fun rotateAppleEditorialPool(
        pool: MatchedAppleEditorial,
        daySeed: Long,
        forceRotateUnshown: Boolean,
        previousShownHeroPkgs: List<String>,
        previousShownEventPkgs: List<String>
    ): EditorialRotationResult {
        val dailyHeroes = pool.heroes
            .filter { it.apple.artworkUrl.isNotBlank() && isNonGameAppEligible(it.playApp) }
            .distinctBy { it.playApp.packageName }
            .rotateByDay(daySeed)
        val dailyEvents = pool.events
            .filter { it.apple.artworkUrl.isNotBlank() && isNonGameAppEligible(it.playApp) }
            .distinctBy { it.playApp.packageName }
            .rotateByDay(daySeed * 3L + 1L)

        if (dailyHeroes.isEmpty() && dailyEvents.isEmpty()) {
            return EditorialRotationResult(
                rotatedEditorial = MatchedAppleEditorial(),
                nextShownHeroPkgs = emptyList(),
                nextShownEventPkgs = emptyList()
            )
        }

        val (orderedHeroes, nextHeroHistory) = if (forceRotateUnshown && dailyHeroes.size > 1) {
            val prevSet = previousShownHeroPkgs.toSet()
            val lastBatch = previousShownHeroPkgs.takeLast(5).toSet()
            val unshown = dailyHeroes.filter { it.playApp.packageName !in prevSet }
            val ordered = if (unshown.size >= minOf(5, dailyHeroes.size)) {
                unshown + dailyHeroes.filter { it.playApp.packageName in prevSet }
            } else {
                val notLastBatch = dailyHeroes.filter { it.playApp.packageName !in lastBatch }
                (unshown + notLastBatch + dailyHeroes.filter { it.playApp.packageName in lastBatch })
                    .distinctBy { it.playApp.packageName }
            }
            val batchPkgs = ordered.take(5).map { it.playApp.packageName }
            val resetHistory = unshown.size < minOf(5, dailyHeroes.size)
            val updatedHistory = if (resetHistory) {
                batchPkgs
            } else {
                (previousShownHeroPkgs + batchPkgs).distinct().takeLast(24)
            }
            ordered to updatedHistory
        } else {
            // Preserve the user's active same-day rotation across silent background revalidation
            // so the Hero Carousel never jumps visually 4s after 0ms disk-cache hydration.
            val ordered = if (previousShownHeroPkgs.isNotEmpty()) {
                val lastBatch = previousShownHeroPkgs.takeLast(5)
                val byPkg = dailyHeroes.associateBy { it.playApp.packageName }
                val pinned = lastBatch.mapNotNull { byPkg[it] }
                val pinnedSet = pinned.mapTo(HashSet()) { it.playApp.packageName }
                pinned + dailyHeroes.filterNot { it.playApp.packageName in pinnedSet }
            } else {
                dailyHeroes
            }
            val initialHistory = previousShownHeroPkgs.ifEmpty {
                ordered.take(5).map { it.playApp.packageName }
            }
            ordered to initialHistory
        }

        val leadingHeroPkgs = orderedHeroes.take(5).mapTo(HashSet()) { it.playApp.packageName }
        val nonHeroEvents = dailyEvents.filterNot { it.playApp.packageName in leadingHeroPkgs }

        val (orderedEvents, nextEventHistory) = if (forceRotateUnshown && nonHeroEvents.size > 1) {
            val (happeningPool, otherPool) = nonHeroEvents.partition {
                it.apple.statusEyebrow.contains("HAPPENING NOW", ignoreCase = true)
            }
            val rotatedHappening = prioritizeUnshownBucket(
                items = happeningPool,
                shownHistory = previousShownEventPkgs,
                desiredCount = 4,
                pkgOf = { it.playApp.packageName }
            )
            val rotatedOther = prioritizeUnshownBucket(
                items = otherPool,
                shownHistory = previousShownEventPkgs,
                desiredCount = 4,
                pkgOf = { it.playApp.packageName }
            )
            val combined = (rotatedHappening + rotatedOther).distinctBy { it.playApp.packageName }
            val batchPkgs = (rotatedHappening.take(4) + rotatedOther.take(4))
                .ifEmpty { combined.take(8) }
                .take(8)
                .map { it.playApp.packageName }
            val prevSet = previousShownEventPkgs.toSet()
            val remainingUnshownCount = nonHeroEvents.count { it.playApp.packageName !in prevSet }
            val updatedHistory = if (remainingUnshownCount < minOf(8, nonHeroEvents.size)) {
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
                (happeningPool.take(4) + otherPool.take(4))
                    .ifEmpty { combined.take(8) }
                    .distinctBy { it.playApp.packageName }
                    .take(8)
                    .map { it.playApp.packageName }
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
 * Atomic on-disk persistence store (`apps_editorial_resolved_v1.json`) for resolved
 * Apple editorial cards, Play match metadata ([PlayAppSummary]), and rotation history.
 * Enables `0ms` cold-start rendering of real full-bleed editorial cards.
 */
internal class AppsEditorialDiskStore(
    private val storageDir: File
) {
    data class Snapshot(
        val savedAtMs: Long,
        val lastDaySeed: Long,
        val shownHeroPkgs: List<String>,
        val shownEventPkgs: List<String>,
        val matchedEditorial: MatchedAppleEditorial,
        val heroes: List<AppsEditorialHero>,
        val whatsHappeningEvents: List<AppsEventCard>,
        val eventsYouMightLike: List<AppsEventCard>,
        val essentialApps: List<AppInfo> = emptyList(),
        val topFreeApps: List<AppInfo> = emptyList(),
        val missedApps: List<AppInfo> = emptyList(),
        val latestFindsApps: List<AppInfo> = emptyList(),
        val editorsChoiceApps: List<AppInfo> = emptyList(),
        val freshlyUpdatedApps: List<AppInfo> = emptyList(),
        val popularApps: List<AppInfo> = emptyList(),
        val aiApps: List<AppInfo> = emptyList(),
        val popCultureApps: List<AppInfo> = emptyList(),
        val betterDayApps: List<AppInfo> = emptyList(),
        val fitnessApps: List<AppInfo> = emptyList(),
        val mediaSchemaVersion: Int = 1
    )

    private val storeFile: File get() = File(storageDir, FILE_NAME)

    fun clear() {
        runCatching { storeFile.delete() }
    }

    fun load(): Snapshot? = runCatching {
        val file = storeFile
        if (!file.exists() || !file.isFile) return null
        val raw = file.readText(Charsets.UTF_8)
        if (raw.isBlank()) return null
        val root = JsonParser.parseString(raw).asJsonObject
        val storedRegion = root.get("effectiveRegion")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
        if (!storedRegion.equals(RegionManager.effectiveCountryCode(), ignoreCase = true)) {
            return null
        }
        val storedLanguage = root.get("effectiveLanguage")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
        if (!storedLanguage.equals(AppLanguageManager.effectiveLanguageKey(), ignoreCase = true)) {
            return null
        }
        val storedAccountId = root.get("accountId")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
        val currentAccount = GooglePlayAuthManager.activeAccountId.value
        if (currentAccount != null && storedAccountId != currentAccount) {
            return null
        }
        if (currentAccount == null && storedAccountId.isNotEmpty() && GooglePlayAuthManager.accountChangeVersion.value > 0L) {
            return null
        }

        val savedAtMs = root.get("savedAtMs")?.takeIf { it.isJsonPrimitive }?.asLong ?: 0L
        val lastDaySeed = root.get("lastDaySeed")?.takeIf { it.isJsonPrimitive }?.asLong ?: 0L
        val mediaSchemaVersion = root.get("mediaSchemaVersion")?.takeIf { it.isJsonPrimitive }?.asInt ?: 1
        val shownHeroPkgs = root.getAsJsonArray("shownHeroPkgs")?.mapNotNull {
            it.takeIf { p -> p.isJsonPrimitive }?.asString?.takeIf(String::isNotBlank)
        }.orEmpty()
        val shownEventPkgs = root.getAsJsonArray("shownEventPkgs")?.mapNotNull {
            it.takeIf { p -> p.isJsonPrimitive }?.asString?.takeIf(String::isNotBlank)
        }.orEmpty()

        val matchedHeroes = root.getAsJsonArray("matchedHeroes")?.mapNotNull(::parseMatchedHero).orEmpty()
        val matchedEvents = root.getAsJsonArray("matchedEvents")?.mapNotNull(::parseMatchedEvent).orEmpty()
        val heroes = root.getAsJsonArray("heroes")?.mapNotNull(::parseHeroCard)
            ?.filter { !it.artworkUrl.isNullOrBlank() && isNonGameAppEligible(it.app) }
            .orEmpty()
        val whatsHappening = root.getAsJsonArray("whatsHappeningEvents")?.mapNotNull(::parseEventCard)
            ?.filter { isNonGameAppEligible(it.app) }
            .orEmpty()
        val eventsYouMightLike = root.getAsJsonArray("eventsYouMightLike")?.mapNotNull(::parseEventCard)
            ?.filter { isNonGameAppEligible(it.app) }
            .orEmpty()

        fun appList(key: String): List<AppInfo> =
            root.getAsJsonArray(key)?.mapNotNull(::parseFullAppInfo)
                ?.filter { isNonGameAppEligible(it) && !it.iconUrl.isNullOrBlank() }
                .orEmpty()

        val essentialApps = appList("essentialApps")
        val topFreeApps = appList("topFreeApps")
        val missedApps = appList("missedApps")
        val latestFindsApps = appList("latestFindsApps")
        val editorsChoiceApps = appList("editorsChoiceApps")
        val freshlyUpdatedApps = appList("freshlyUpdatedApps")
        val popularApps = appList("popularApps")
        val aiApps = appList("aiApps")
        val popCultureApps = appList("popCultureApps")
        val betterDayApps = appList("betterDayApps")
        val fitnessApps = appList("fitnessApps")

        if (heroes.isEmpty() && matchedHeroes.isEmpty() && essentialApps.isEmpty() && topFreeApps.isEmpty()) {
            return null
        }
        Snapshot(
            savedAtMs = savedAtMs,
            lastDaySeed = lastDaySeed,
            shownHeroPkgs = shownHeroPkgs,
            shownEventPkgs = shownEventPkgs,
            matchedEditorial = MatchedAppleEditorial(heroes = matchedHeroes, events = matchedEvents),
            heroes = heroes,
            whatsHappeningEvents = whatsHappening,
            eventsYouMightLike = eventsYouMightLike,
            essentialApps = essentialApps,
            topFreeApps = topFreeApps,
            missedApps = missedApps,
            latestFindsApps = latestFindsApps,
            editorsChoiceApps = editorsChoiceApps,
            freshlyUpdatedApps = freshlyUpdatedApps,
            popularApps = popularApps,
            aiApps = aiApps,
            popCultureApps = popCultureApps,
            betterDayApps = betterDayApps,
            fitnessApps = fitnessApps,
            mediaSchemaVersion = mediaSchemaVersion
        )
    }.getOrNull()

    fun save(snapshot: Snapshot) {
        if (snapshot.heroes.isEmpty() &&
            snapshot.matchedEditorial.heroes.isEmpty() &&
            snapshot.essentialApps.isEmpty() &&
            snapshot.topFreeApps.isEmpty()
        ) {
            return
        }
        runCatching {
            storageDir.mkdirs()
            fun serializeAppList(apps: List<AppInfo>): JsonArray = JsonArray().apply {
                apps.forEach { add(serializeFullAppInfo(it)) }
            }
            val root = JsonObject().apply {
                addProperty("savedAtMs", snapshot.savedAtMs)
                addProperty("lastDaySeed", snapshot.lastDaySeed)
                addProperty("mediaSchemaVersion", CURRENT_MEDIA_SCHEMA_VERSION)
                addProperty("effectiveRegion", RegionManager.effectiveCountryCode())
                addProperty("effectiveLanguage", AppLanguageManager.effectiveLanguageKey())
                addProperty("accountId", GooglePlayAuthManager.activeAccountId.value.orEmpty())
                add("shownHeroPkgs", JsonArray().apply { snapshot.shownHeroPkgs.forEach(::add) })
                add("shownEventPkgs", JsonArray().apply { snapshot.shownEventPkgs.forEach(::add) })
                add("matchedHeroes", JsonArray().apply {
                    snapshot.matchedEditorial.heroes.forEach { add(serializeMatchedHero(it)) }
                })
                add("matchedEvents", JsonArray().apply {
                    snapshot.matchedEditorial.events.forEach { add(serializeMatchedEvent(it)) }
                })
                add("heroes", JsonArray().apply {
                    snapshot.heroes.filter { !it.artworkUrl.isNullOrBlank() }
                        .forEach { add(serializeHeroCard(it)) }
                })
                add("whatsHappeningEvents", JsonArray().apply {
                    snapshot.whatsHappeningEvents.forEach { add(serializeEventCard(it)) }
                })
                add("eventsYouMightLike", JsonArray().apply {
                    snapshot.eventsYouMightLike.forEach { add(serializeEventCard(it)) }
                })
                add("essentialApps", serializeAppList(snapshot.essentialApps))
                add("topFreeApps", serializeAppList(snapshot.topFreeApps))
                add("missedApps", serializeAppList(snapshot.missedApps))
                add("latestFindsApps", serializeAppList(snapshot.latestFindsApps))
                add("editorsChoiceApps", serializeAppList(snapshot.editorsChoiceApps))
                add("freshlyUpdatedApps", serializeAppList(snapshot.freshlyUpdatedApps))
                add("popularApps", serializeAppList(snapshot.popularApps))
                add("aiApps", serializeAppList(snapshot.aiApps))
                add("popCultureApps", serializeAppList(snapshot.popCultureApps))
                add("betterDayApps", serializeAppList(snapshot.betterDayApps))
                add("fitnessApps", serializeAppList(snapshot.fitnessApps))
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

    private fun serializeFullAppInfo(app: AppInfo): JsonObject = JsonObject().apply {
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
    }

    private fun parseFullAppInfo(elem: com.google.gson.JsonElement): AppInfo? {
        if (!elem.isJsonObject) return null
        val obj = elem.asJsonObject
        val pkg = obj.get("packageName")?.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.isNotBlank() }
            ?: return null
        val name = obj.get("name")?.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.isNotBlank() }
            ?: return null
        fun str(k: String): String? =
            obj.get(k)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
        fun longOrNull(k: String): Long? =
            obj.get(k)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asLong
        fun intOrNull(k: String): Int? =
            obj.get(k)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asInt
        fun floatOrNull(k: String): Float? =
            obj.get(k)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asFloat
        fun boolOrNull(k: String): Boolean? =
            obj.get(k)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean
        val screenshots = obj.getAsJsonArray("screenshots")?.mapNotNull { el ->
            el.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.isNotBlank() }
        }.orEmpty()
        return AppInfo(
            packageName = pkg,
            name = name,
            developer = str("developer").orEmpty(),
            iconUrl = str("iconUrl"),
            featuredImageUrl = str("featuredImageUrl"),
            featureGraphicUrl = str("featureGraphicUrl"),
            screenshots = screenshots,
            summary = str("summary").orEmpty(),
            changelog = str("changelog").orEmpty(),
            versionName = str("versionName").orEmpty(),
            versionCode = longOrNull("versionCode") ?: 0L,
            sizeBytes = longOrNull("sizeBytes") ?: 0L,
            rating = floatOrNull("rating") ?: 0f,
            ratingCount = longOrNull("ratingCount") ?: 0L,
            category = str("category").orEmpty(),
            ageRating = str("ageRating") ?: "4+",
            chartRank = intOrNull("chartRank") ?: 0,
            apkUrl = str("apkUrl"),
            source = str("source") ?: "play",
            downloadCount = longOrNull("downloadCount") ?: 0L,
            hasRealRatings = boolOrNull("hasRealRatings") ?: false,
            isFree = boolOrNull("isFree") ?: true,
            formattedPrice = str("formattedPrice"),
            rawPriceMicros = longOrNull("rawPriceMicros") ?: 0L,
            rawCurrencyCode = str("rawCurrencyCode"),
            originalPrice = str("originalPrice"),
            rawOriginalPriceMicros = longOrNull("rawOriginalPriceMicros"),
            isFullDiscountFree = boolOrNull("isFullDiscountFree") ?: false,
            containsAds = boolOrNull("containsAds"),
            offersIap = boolOrNull("offersIap")
        )
    }

    private fun serializeMatchedHero(item: MatchedAppleHero): JsonObject = JsonObject().apply {
        add("apple", serializeAppleHero(item.apple))
        add("playApp", PlayAppSummary.fromAppInfo(item.playApp).toJson())
    }

    private fun parseMatchedHero(elem: com.google.gson.JsonElement): MatchedAppleHero? {
        if (!elem.isJsonObject) return null
        val obj = elem.asJsonObject
        val apple = parseAppleHero(obj.getAsJsonObject("apple") ?: return null) ?: return null
        val play = PlayAppSummary.fromJson(obj.getAsJsonObject("playApp") ?: return null)?.toAppInfo() ?: return null
        return MatchedAppleHero(apple, play)
    }

    private fun serializeMatchedEvent(item: MatchedAppleEvent): JsonObject = JsonObject().apply {
        add("apple", serializeAppleEvent(item.apple))
        add("playApp", PlayAppSummary.fromAppInfo(item.playApp).toJson())
    }

    private fun parseMatchedEvent(elem: com.google.gson.JsonElement): MatchedAppleEvent? {
        if (!elem.isJsonObject) return null
        val obj = elem.asJsonObject
        val apple = parseAppleEvent(obj.getAsJsonObject("apple") ?: return null) ?: return null
        val play = PlayAppSummary.fromJson(obj.getAsJsonObject("playApp") ?: return null)?.toAppInfo() ?: return null
        return MatchedAppleEvent(apple, play)
    }

    private fun serializeHeroCard(card: AppsEditorialHero): JsonObject = JsonObject().apply {
        add("playApp", PlayAppSummary.fromAppInfo(card.app).toJson())
        addProperty("eyebrow", card.eyebrow)
        addProperty("headline", card.headline)
        addProperty("subtitle", card.subtitle)
        addProperty("artworkUrl", card.artworkUrl.orEmpty())
        if (card.artworkBgColorArgb != null) addProperty("artworkBgColorArgb", card.artworkBgColorArgb)
        addProperty("isAppleEditorial", card.isAppleEditorial)
        if (!card.videoUrl.isNullOrBlank()) addProperty("videoUrl", card.videoUrl)
    }

    private fun parseHeroCard(elem: com.google.gson.JsonElement): AppsEditorialHero? {
        if (!elem.isJsonObject) return null
        val obj = elem.asJsonObject
        val artworkUrl = obj.get("artworkUrl")?.takeIf { it.isJsonPrimitive }?.asString?.takeIf(String::isNotBlank)
            ?: return null
        val play = PlayAppSummary.fromJson(obj.getAsJsonObject("playApp") ?: return null)?.toAppInfo() ?: return null
        return AppsEditorialHero(
            app = play,
            eyebrow = obj.get("eyebrow")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
            headline = obj.get("headline")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
            subtitle = obj.get("subtitle")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
            artworkUrl = artworkUrl,
            artworkBgColorArgb = obj.get("artworkBgColorArgb")?.takeIf { it.isJsonPrimitive }?.asLong,
            isAppleEditorial = obj.get("isAppleEditorial")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: true,
            videoUrl = obj.get("videoUrl")?.takeIf { it.isJsonPrimitive }?.asString?.takeIf(String::isNotBlank)
        )
    }

    private fun serializeEventCard(card: AppsEventCard): JsonObject = JsonObject().apply {
        add("playApp", PlayAppSummary.fromAppInfo(card.app).toJson())
        addProperty("eyebrow", card.eyebrow)
        addProperty("badge", card.badge)
        addProperty("title", card.title)
        if (card.subtitle.isNotBlank()) addProperty("subtitle", card.subtitle)
        if (!card.artworkUrl.isNullOrBlank()) addProperty("artworkUrl", card.artworkUrl)
        if (card.artworkBgColorArgb != null) addProperty("artworkBgColorArgb", card.artworkBgColorArgb)
        addProperty("isAppleEditorial", card.isAppleEditorial)
        if (!card.videoUrl.isNullOrBlank()) addProperty("videoUrl", card.videoUrl)
    }

    private fun parseEventCard(elem: com.google.gson.JsonElement): AppsEventCard? {
        if (!elem.isJsonObject) return null
        val obj = elem.asJsonObject
        val play = PlayAppSummary.fromJson(obj.getAsJsonObject("playApp") ?: return null)?.toAppInfo() ?: return null
        return AppsEventCard(
            app = play,
            eyebrow = obj.get("eyebrow")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
            badge = obj.get("badge")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
            title = obj.get("title")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
            artworkUrl = obj.get("artworkUrl")?.takeIf { it.isJsonPrimitive }?.asString?.takeIf(String::isNotBlank),
            artworkBgColorArgb = obj.get("artworkBgColorArgb")?.takeIf { it.isJsonPrimitive }?.asLong,
            isAppleEditorial = obj.get("isAppleEditorial")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: true,
            subtitle = obj.get("subtitle")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
            videoUrl = obj.get("videoUrl")?.takeIf { it.isJsonPrimitive }?.asString?.takeIf(String::isNotBlank)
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
        if (!item.videoUrl.isNullOrBlank()) addProperty("videoUrl", item.videoUrl)
    }

    private fun parseAppleHero(obj: JsonObject): AppleEditorialHeroItem? {
        val artworkUrl = obj.get("artworkUrl")?.takeIf { it.isJsonPrimitive }?.asString?.takeIf(String::isNotBlank)
            ?: return null
        val appName = obj.get("appName")?.takeIf { it.isJsonPrimitive }?.asString?.takeIf(String::isNotBlank)
            ?: return null
        return AppleEditorialHeroItem(
            eyebrow = obj.get("eyebrow")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
            headline = obj.get("headline")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
            subtitle = obj.get("subtitle")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
            appName = appName,
            developerName = obj.get("developerName")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
            iosBundleId = obj.get("iosBundleId")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
            artworkUrl = artworkUrl,
            artworkBgColorArgb = obj.get("artworkBgColorArgb")?.takeIf { it.isJsonPrimitive }?.asLong,
            videoUrl = obj.get("videoUrl")?.takeIf { it.isJsonPrimitive }?.asString?.takeIf(String::isNotBlank)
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
        if (!item.videoUrl.isNullOrBlank()) addProperty("videoUrl", item.videoUrl)
    }

    private fun parseAppleEvent(obj: JsonObject): AppleEditorialEventItem? {
        val artworkUrl = obj.get("artworkUrl")?.takeIf { it.isJsonPrimitive }?.asString?.takeIf(String::isNotBlank)
            ?: return null
        val appName = obj.get("appName")?.takeIf { it.isJsonPrimitive }?.asString?.takeIf(String::isNotBlank)
            ?: return null
        return AppleEditorialEventItem(
            statusEyebrow = obj.get("statusEyebrow")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
            badge = obj.get("badge")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
            title = obj.get("title")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
            subtitle = obj.get("subtitle")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
            appName = appName,
            developerName = obj.get("developerName")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
            iosBundleId = obj.get("iosBundleId")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
            artworkUrl = artworkUrl,
            artworkBgColorArgb = obj.get("artworkBgColorArgb")?.takeIf { it.isJsonPrimitive }?.asLong,
            videoUrl = obj.get("videoUrl")?.takeIf { it.isJsonPrimitive }?.asString?.takeIf(String::isNotBlank)
        )
    }

    companion object {
        private const val FILE_NAME = "apps_editorial_resolved_v1.json"
        const val CURRENT_MEDIA_SCHEMA_VERSION = 2
    }
}

/**
 * Persistent ViewModel for the `Apps` tab: loads live non-game Play feeds in
 * two bounded waves, curates/deduplicates strictly off-main, persists resolved
 * Apple editorial payloads on disk (`0ms` cold-start), rotates daily/pull-to-refresh
 * cards from a multi-storefront pool, and retains state across tab switches.
 */
internal class AppsViewModel(
    application: Application,
    private val repository: AppRepository
) : AndroidViewModel(application) {

    private val daySeed: Long = LocalDate.now().toEpochDay()
    private val appContext = application.applicationContext
    private val icon60Px: Int = (60f * application.resources.displayMetrics.density).roundToInt().coerceAtLeast(1)
    private val appleSource = AppleEditorialSource(appContext)
    private val crossMatcher = CrossMatchResolver(appContext)
    private val diskStore = AppsEditorialDiskStore(appContext.filesDir)

    private var wave1 = AppsWave1Pools()
    private var wave2 = AppsWave2Pools()
    private var localCatalog: List<AppInfo> = emptyList()
    private var enrichedMap: Map<String, AppInfo> = emptyMap()
    private var verifiedLandscapePhotoMap: Map<String, String> = emptyMap()
    private var appleFeed = AppleEditorialFeed()
    private var matchedApplePool = MatchedAppleEditorial()
    private var activeAppleEditorial = MatchedAppleEditorial()
    private var shownHeroPkgs: List<String> = emptyList()
    private var shownEventPkgs: List<String> = emptyList()
    private var lastDiskDaySeed: Long = daySeed
    private var lastDiskSavedAtMs: Long = 0L
    private var lastDiskMediaSchemaVersion: Int = AppsEditorialDiskStore.CURRENT_MEDIA_SCHEMA_VERSION
    private var hydratedFromMemory: Boolean = false

    private val _uiState = MutableStateFlow(initInitialState())
    val uiState: StateFlow<AppsCuratedUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null
    private var enrichJob: Job? = null
    private var activeFetchJob: Job? = null
    private var activeLoadId: Long = 0L

    init {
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
                        if (cur.essentialApps.isEmpty() && cur.heroes.isEmpty()) {
                            startLoading(forceRefresh = false)
                        }
                    } else {
                        activeFetchJob?.cancel()
                        _uiState.update { it.copy(isRefreshing = false, isHeroLoading = false) }
                    }
                }
        }
    }

    private fun initInitialState(): AppsCuratedUiState {
        val memCached = (repository as? PlayAppRepository)
            ?.getCachedAppsState(AppsCuratedUiState::class.java)
        if (memCached != null && memCached.essentialApps.isNotEmpty()) {
            hydratedFromMemory = true
            val installed = InstalledPackageMonitor.currentInstalledVersions()
            return if (installed != null) memCached.withInstallSnapshot(installed) else memCached
        }
        return AppsCuratedUiState()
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
        (repository as? PlayAppRepository)?.invalidateLiveCache(clearArcadeSnapshot = false)
        hydratedFromMemory = false
        lastDiskSavedAtMs = 0L
        wave1 = AppsWave1Pools()
        wave2 = AppsWave2Pools()
        localCatalog = emptyList()
        enrichedMap = emptyMap()
        verifiedLandscapePhotoMap = emptyMap()
        appleFeed = AppleEditorialFeed()
        matchedApplePool = MatchedAppleEditorial()
        activeAppleEditorial = MatchedAppleEditorial()
        diskStore.clear()
        crossMatcher.invalidateSummariesKeepPackages()
        _uiState.value = AppsCuratedUiState(isHeroLoading = true)
        startLoading(forceRefresh = false)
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

    private suspend fun hydrateEditorialFromDiskCache() {
        val loaded = withContext(Dispatchers.IO) { diskStore.load() } ?: return
        lastDiskSavedAtMs = loaded.savedAtMs
        lastDiskMediaSchemaVersion = loaded.mediaSchemaVersion
        matchedApplePool = loaded.matchedEditorial
        lastDiskDaySeed = loaded.lastDaySeed
        shownHeroPkgs = loaded.shownHeroPkgs
        shownEventPkgs = loaded.shownEventPkgs

        if (loaded.essentialApps.isNotEmpty() || loaded.topFreeApps.isNotEmpty()) {
            wave1 = AppsWave1Pools(
                essential = loaded.essentialApps,
                topFree = loaded.topFreeApps,
                missed = loaded.missedApps,
                latestFinds = loaded.latestFindsApps,
                editorsChoice = loaded.editorsChoiceApps
            )
            wave2 = AppsWave2Pools(
                freshlyUpdated = loaded.freshlyUpdatedApps,
                popular = loaded.popularApps,
                aiApps = loaded.aiApps,
                popCulture = loaded.popCultureApps,
                betterDay = loaded.betterDayApps,
                fitness = loaded.fitnessApps
            )
        }

        if (loaded.lastDaySeed != daySeed && loaded.matchedEditorial.heroes.isNotEmpty()) {
            val rotated = AppsCurator.rotateAppleEditorialPool(
                pool = loaded.matchedEditorial,
                daySeed = daySeed,
                forceRotateUnshown = true,
                previousShownHeroPkgs = loaded.shownHeroPkgs,
                previousShownEventPkgs = loaded.shownEventPkgs
            )
            activeAppleEditorial = rotated.rotatedEditorial
            shownHeroPkgs = rotated.nextShownHeroPkgs
            shownEventPkgs = rotated.nextShownEventPkgs
        } else {
            activeAppleEditorial = loaded.matchedEditorial
        }

        val current = _uiState.value
        val validHeroes = loaded.heroes.filter { !it.artworkUrl.isNullOrBlank() }
        val hasAnyDiskContent = validHeroes.isNotEmpty() || loaded.essentialApps.isNotEmpty() || loaded.topFreeApps.isNotEmpty()
        if (hasAnyDiskContent) {
            val resolvedHeroes = current.heroes.ifEmpty { validHeroes.toImmutableList() }
            val hydratedRaw = current.copy(
                heroes = resolvedHeroes,
                isHeroLoading = resolvedHeroes.none { !it.artworkUrl.isNullOrBlank() },
                whatsHappeningEvents = current.whatsHappeningEvents.ifEmpty {
                    loaded.whatsHappeningEvents.toImmutableList()
                },
                eventsYouMightLike = current.eventsYouMightLike.ifEmpty {
                    loaded.eventsYouMightLike.toImmutableList()
                },
                essentialApps = current.essentialApps.ifEmpty { loaded.essentialApps.toImmutableList() },
                topFreeApps = current.topFreeApps.ifEmpty { loaded.topFreeApps.toImmutableList() },
                missedApps = current.missedApps.ifEmpty { loaded.missedApps.toImmutableList() },
                latestFindsApps = current.latestFindsApps.ifEmpty { loaded.latestFindsApps.toImmutableList() },
                editorsChoiceApps = current.editorsChoiceApps.ifEmpty { loaded.editorsChoiceApps.toImmutableList() },
                freshlyUpdatedApps = current.freshlyUpdatedApps.ifEmpty { loaded.freshlyUpdatedApps.toImmutableList() },
                popularApps = current.popularApps.ifEmpty { loaded.popularApps.toImmutableList() },
                aiApps = current.aiApps.ifEmpty { loaded.aiApps.toImmutableList() },
                popCultureApps = current.popCultureApps.ifEmpty { loaded.popCultureApps.toImmutableList() },
                betterDayApps = current.betterDayApps.ifEmpty { loaded.betterDayApps.toImmutableList() },
                fitnessApps = current.fitnessApps.ifEmpty { loaded.fitnessApps.toImmutableList() }
            )
            val installed = InstalledPackageMonitor.currentInstalledVersions()
            val resolved = if (installed != null) hydratedRaw.withInstallSnapshot(installed) else hydratedRaw
            _uiState.value = resolved
            if (resolved.essentialApps.isNotEmpty()) {
                (repository as? PlayAppRepository)?.cacheAppsState(resolved)
            }
            warmVisibleIcons(resolved)
            Log.d(
                "AppleEditorial",
                "0ms disk cache hydrated ${validHeroes.size} heroes, ${resolved.essentialApps.size} essential, " +
                    "${loaded.matchedEditorial.heroes.size + loaded.matchedEditorial.events.size} pooled cards"
            )
        }
    }

    private fun observeCatalogFallback() {
        viewModelScope.launch {
            @Suppress("OPT_IN_USAGE")
            repository.observeCatalogFallbackSlice(limit = 200, gamesOnly = false)
                .distinctUntilChanged()
                .debounce(300L)
                .collect { catalog ->
                    localCatalog = catalog
                    if (!NetworkMonitor.isOnline.value && loadJob?.isActive != true && _uiState.value.essentialApps.isEmpty()) {
                        recomputeAndEmit(isRefreshing = _uiState.value.isRefreshing)
                    }
                }
        }
    }

    fun refresh() {
        startLoading(forceRefresh = true)
    }

    private fun startLoading(forceRefresh: Boolean) {
        loadJob?.cancel()
        enrichJob?.cancel()
        activeFetchJob?.cancel()
        val loadId = ++activeLoadId
        loadJob = viewModelScope.launch {
            try {
                // Always hydrate valid disk cache FIRST (even before NetworkMonitor settles or offline).
                if (!forceRefresh && (_uiState.value.heroes.isEmpty() || _uiState.value.essentialApps.isEmpty())) {
                    hydrateEditorialFromDiskCache()
                }
                if (!NetworkMonitor.isOnline.value) {
                    _uiState.update { it.copy(isRefreshing = false, isHeroLoading = false) }
                    return@launch
                }
                if (forceRefresh) {
                    (repository as? PlayAppRepository)?.invalidateLiveCache(clearArcadeSnapshot = false)
                    // Keep currently displayed Hero, Event & Shelf cards intact while refreshing!
                    _uiState.update { it.copy(isRefreshing = true) }

                    val playRepo = repository as? PlayAppRepository
                    val fetchSupervisor = SupervisorJob(viewModelScope.coroutineContext[Job])
                    activeFetchJob = fetchSupervisor
                    val fetchScope = CoroutineScope(viewModelScope.coroutineContext + fetchSupervisor)

                    val essentialRef = AtomicReference<List<AppInfo>?>(null)
                    val topFreeRef = AtomicReference<List<AppInfo>?>(null)
                    val missedRef = AtomicReference<List<AppInfo>?>(null)
                    val latestRef = AtomicReference<List<AppInfo>?>(null)
                    val editorsRef = AtomicReference<List<AppInfo>?>(null)
                    val homeRef = AtomicReference<List<AppInfo>?>(null)
                    val freshMatchedRef = AtomicReference<MatchedAppleEditorial?>(null)

                    val editorialD = fetchScope.async(Dispatchers.IO) {
                        val fetchedFeed = runCatching { appleSource.fetchFeed(true) }
                            .getOrDefault(AppleEditorialFeed())
                        appleFeed = fetchedFeed
                        if (!fetchedFeed.heroes.isEmpty() || !fetchedFeed.events.isEmpty()) {
                            val poolSnapshot = (wave1.essential + wave1.topFree + wave1.missed +
                                wave1.latestFinds + wave1.editorsChoice + wave1.homeStream +
                                wave2.freshlyUpdated + wave2.popular + wave2.aiApps +
                                wave2.popCulture + wave2.betterDay + wave2.fitness + localCatalog)
                                .filter { isNonGameAppEligible(it) }
                                .distinctBy { it.packageName }
                            crossMatcher.resolveAll(
                                feed = fetchedFeed,
                                existingPool = poolSnapshot,
                                searchPlay = { query -> playRepo?.searchPlayAppsForCrossMatch(query).orEmpty() },
                                lookupPackage = { pkg -> playRepo?.getPlayAppForCrossMatch(pkg) },
                                batchLookupPackages = { pkgs -> playRepo?.fetchMetadataBatch(pkgs).orEmpty() }
                            ).also { freshMatchedRef.set(it) }
                        } else {
                            MatchedAppleEditorial().also { freshMatchedRef.set(it) }
                        }
                    }

                    val wave1Gate = Semaphore(6)
                    val essentialD = fetchScope.async(Dispatchers.IO) {
                        wave1Gate.withPermit { safeAppFeed("apps_shelf:essential") }.also {
                            if (it.isNotEmpty()) essentialRef.set(it)
                        }
                    }
                    val topFreeD = fetchScope.async(Dispatchers.IO) {
                        wave1Gate.withPermit { safeAppFeed("top_free") }.also {
                            if (it.isNotEmpty()) topFreeRef.set(it)
                        }
                    }
                    val missedD = fetchScope.async(Dispatchers.IO) {
                        wave1Gate.withPermit { safeAppFeed("apps_shelf:missed") }.also {
                            if (it.isNotEmpty()) missedRef.set(it)
                        }
                    }
                    val latestD = fetchScope.async(Dispatchers.IO) {
                        wave1Gate.withPermit { safeAppFeed("apps_shelf:latest_finds") }.also {
                            if (it.isNotEmpty()) latestRef.set(it)
                        }
                    }
                    val editorsD = fetchScope.async(Dispatchers.IO) {
                        wave1Gate.withPermit { safeAppFeed("apps_shelf:editors_choice") }.also {
                            if (it.isNotEmpty()) editorsRef.set(it)
                        }
                    }
                    val homeD = fetchScope.async(Dispatchers.IO) {
                        wave1Gate.withPermit { safeAppFeed("today") }.also {
                            if (it.isNotEmpty()) homeRef.set(it)
                        }
                    }

                    // Strictly bound pull-to-refresh wait under 3.8s; Deferreds run on fetchScope so
                    // withTimeoutOrNull returns immediately even if blocking sockets are still in flight.
                    withTimeoutOrNull(REFRESH_BUDGET_MS) {
                        coroutineScope {
                            launch { essentialD.await() }
                            launch { topFreeD.await() }
                            launch { missedD.await() }
                            launch { latestD.await() }
                            launch { editorsD.await() }
                            launch { homeD.await() }
                            launch { editorialD.await() }
                        }
                    }

                    wave1 = AppsWave1Pools(
                        essential = essentialRef.get() ?: wave1.essential,
                        topFree = topFreeRef.get() ?: wave1.topFree,
                        missed = missedRef.get() ?: wave1.missed,
                        latestFinds = latestRef.get() ?: wave1.latestFinds,
                        editorsChoice = editorsRef.get() ?: wave1.editorsChoice,
                        homeStream = homeRef.get() ?: wave1.homeStream
                    )

                    var rotatedDuringPtr = false
                    val freshMatched = freshMatchedRef.get()
                    if (freshMatched != null && (freshMatched.heroes.isNotEmpty() || freshMatched.events.isNotEmpty())) {
                        val mergedPool = AppsCurator.mergeMatchedPools(freshMatched, matchedApplePool)
                        matchedApplePool = mergedPool
                        val rotated = AppsCurator.rotateAppleEditorialPool(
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
                    } else if (matchedApplePool.heroes.isNotEmpty() || matchedApplePool.events.isNotEmpty()) {
                        val rotated = AppsCurator.rotateAppleEditorialPool(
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

                    val ptrCurated = recomputeAndEmit(isRefreshing = false)
                    warmVisibleIcons(ptrCurated)
                    if (rotatedDuringPtr) {
                        persistEditorialSnapshot(ptrCurated)
                    }

                    Log.d(
                        "AppleEditorial",
                        "AppsViewModel PTR ready (<=3.8s): heroes=${ptrCurated.heroes.size}, " +
                            "essential=${ptrCurated.essentialApps.size}, rotated=$rotatedDuringPtr"
                    )

                    // Wave 2 + any slow Wave 1/Editorial + Palette/Fallback warmup in background AFTER isRefreshing = false
                    enrichJob = viewModelScope.launch {
                        val bgEssential = if (essentialRef.get() == null) runCatching { essentialD.await() }.getOrNull() else null
                        val bgTopFree = if (topFreeRef.get() == null) runCatching { topFreeD.await() }.getOrNull() else null
                        val bgMissed = if (missedRef.get() == null) runCatching { missedD.await() }.getOrNull() else null
                        val bgLatest = if (latestRef.get() == null) runCatching { latestD.await() }.getOrNull() else null
                        val bgEditors = if (editorsRef.get() == null) runCatching { editorsD.await() }.getOrNull() else null
                        val bgHome = if (homeRef.get() == null) runCatching { homeD.await() }.getOrNull() else null
                        ensureActive()

                        wave1 = AppsWave1Pools(
                            essential = bgEssential?.takeIf { it.isNotEmpty() } ?: wave1.essential,
                            topFree = bgTopFree?.takeIf { it.isNotEmpty() } ?: wave1.topFree,
                            missed = bgMissed?.takeIf { it.isNotEmpty() } ?: wave1.missed,
                            latestFinds = bgLatest?.takeIf { it.isNotEmpty() } ?: wave1.latestFinds,
                            editorsChoice = bgEditors?.takeIf { it.isNotEmpty() } ?: wave1.editorsChoice,
                            homeStream = bgHome?.takeIf { it.isNotEmpty() } ?: wave1.homeStream
                        )

                        if (freshMatchedRef.get() == null) {
                            val bgMatched = runCatching { editorialD.await() }.getOrNull()
                            ensureActive()
                            if (bgMatched != null && (bgMatched.heroes.isNotEmpty() || bgMatched.events.isNotEmpty())) {
                                val mergedPool = AppsCurator.mergeMatchedPools(bgMatched, matchedApplePool)
                                matchedApplePool = mergedPool
                                val rotated = AppsCurator.rotateAppleEditorialPool(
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
                            }
                        }

                        val wave2Gate = Semaphore(6)
                        val freshW2 = withContext(Dispatchers.IO) {
                            coroutineScope {
                                val freshD = async { wave2Gate.withPermit { safeAppFeed("apps_shelf:freshly_updated") } }
                                val popD = async { wave2Gate.withPermit { safeAppFeed("apps_shelf:popular") } }
                                val aiD = async { wave2Gate.withPermit { safeAppFeed("apps_shelf:ai_apps") } }
                                val cultD = async { wave2Gate.withPermit { safeAppFeed("apps_shelf:pop_culture") } }
                                val dayD = async { wave2Gate.withPermit { safeAppFeed("apps_shelf:better_day") } }
                                val fitD = async { wave2Gate.withPermit { safeAppFeed("apps_shelf:fitness") } }

                                AppsWave2Pools(
                                    freshlyUpdated = freshD.await().ifEmpty { wave2.freshlyUpdated },
                                    popular = popD.await().ifEmpty { wave2.popular },
                                    aiApps = aiD.await().ifEmpty { wave2.aiApps },
                                    popCulture = cultD.await().ifEmpty { wave2.popCulture },
                                    betterDay = dayD.await().ifEmpty { wave2.betterDay },
                                    fitness = fitD.await().ifEmpty { wave2.fitness }
                                )
                            }
                        }
                        wave2 = freshW2

                        val finalCurated = recomputeAndEmit(isRefreshing = false, isHeroLoading = false)
                        warmVisibleIcons(finalCurated)
                        persistEditorialSnapshot(finalCurated)
                        runPaletteAndFallbackWarmup(finalCurated)
                    }
                    return@launch
                }

                val existingVisibleState = _uiState.value
                val hasVisibleAppsContent = existingVisibleState.essentialApps.isNotEmpty() &&
                    existingVisibleState.heroes.isNotEmpty()
                val cacheAgeMs = if (lastDiskSavedAtMs > 0L) {
                    (System.currentTimeMillis() - lastDiskSavedAtMs).coerceAtLeast(0L)
                } else {
                    Long.MAX_VALUE
                }

                // Fresh cache (< 30 min) or in-memory hit: keep visible feed 100% calm (zero rug-pull),
                // EXCEPT when an older media schema (< 2) is hydrated on upgrade — run a single quiet
                // background editorial media upgrade so live video URLs and event subtitles arrive immediately.
                if (hasVisibleAppsContent && (hydratedFromMemory || cacheAgeMs < FEED_CACHE_TTL_MS)) {
                    warmVisibleIcons(existingVisibleState)
                    if (lastDiskMediaSchemaVersion < AppsEditorialDiskStore.CURRENT_MEDIA_SCHEMA_VERSION) {
                        val playRepo = repository as? PlayAppRepository
                        enrichJob = viewModelScope.launch {
                            val freshMatched = withContext(Dispatchers.IO) {
                                val fetchedFeed = runCatching { appleSource.fetchFeed(forceRefresh = true) }
                                    .getOrDefault(AppleEditorialFeed())
                                appleFeed = fetchedFeed
                                if (fetchedFeed.heroes.isEmpty() && fetchedFeed.events.isEmpty()) {
                                    null
                                } else {
                                    val poolSnapshot = (wave1.essential + wave1.topFree + wave1.missed +
                                        wave1.latestFinds + wave1.editorsChoice + wave1.homeStream +
                                        wave2.freshlyUpdated + wave2.popular + wave2.aiApps +
                                        wave2.popCulture + wave2.betterDay + wave2.fitness + localCatalog)
                                        .filter { isNonGameAppEligible(it) }
                                        .distinctBy { it.packageName }
                                    runCatching {
                                        crossMatcher.resolveAll(
                                            feed = fetchedFeed,
                                            existingPool = poolSnapshot,
                                            searchPlay = { q -> playRepo?.searchPlayAppsForCrossMatch(q).orEmpty() },
                                            lookupPackage = { pkg -> playRepo?.getPlayAppForCrossMatch(pkg) },
                                            batchLookupPackages = { pkgs -> playRepo?.fetchMetadataBatch(pkgs).orEmpty() }
                                        )
                                    }.getOrNull()
                                }
                            }
                            ensureActive()
                            lastDiskMediaSchemaVersion = AppsEditorialDiskStore.CURRENT_MEDIA_SCHEMA_VERSION
                            if (freshMatched != null && (freshMatched.heroes.isNotEmpty() || freshMatched.events.isNotEmpty())) {
                                val mergedPool = AppsCurator.mergeMatchedPools(freshMatched, matchedApplePool)
                                matchedApplePool = mergedPool
                                activeAppleEditorial = mergedPool
                                val upgraded = recomputeAndEmit(isRefreshing = false, isHeroLoading = false)
                                persistEditorialSnapshot(upgraded)
                            } else {
                                persistEditorialSnapshot(_uiState.value)
                            }
                        }
                    }
                    return@launch
                }

                val playRepo = repository as? PlayAppRepository

                if (!hasVisibleAppsContent) {
                    // Cold launch with empty shimmer: single-flight parallel Wave 1 + Apple editorial
                    // bounded by 4.5s so Apps renders cleanly in a single pass.
                    val fetchSupervisor = SupervisorJob(viewModelScope.coroutineContext[Job])
                    activeFetchJob = fetchSupervisor
                    val fetchScope = CoroutineScope(viewModelScope.coroutineContext + fetchSupervisor)

                    val essentialRef = AtomicReference<List<AppInfo>?>(null)
                    val topFreeRef = AtomicReference<List<AppInfo>?>(null)
                    val missedRef = AtomicReference<List<AppInfo>?>(null)
                    val latestRef = AtomicReference<List<AppInfo>?>(null)
                    val editorsRef = AtomicReference<List<AppInfo>?>(null)
                    val homeRef = AtomicReference<List<AppInfo>?>(null)
                    val freshMatchedRef = AtomicReference<MatchedAppleEditorial?>(null)

                    val wave1Gate = Semaphore(6)
                    val essentialD = fetchScope.async(Dispatchers.IO) {
                        wave1Gate.withPermit { safeAppFeed("apps_shelf:essential") }.also { if (it.isNotEmpty()) essentialRef.set(it) }
                    }
                    val topFreeD = fetchScope.async(Dispatchers.IO) {
                        wave1Gate.withPermit { safeAppFeed("top_free") }.also { if (it.isNotEmpty()) topFreeRef.set(it) }
                    }
                    val missedD = fetchScope.async(Dispatchers.IO) {
                        wave1Gate.withPermit { safeAppFeed("apps_shelf:missed") }.also { if (it.isNotEmpty()) missedRef.set(it) }
                    }
                    val latestD = fetchScope.async(Dispatchers.IO) {
                        wave1Gate.withPermit { safeAppFeed("apps_shelf:latest_finds") }.also { if (it.isNotEmpty()) latestRef.set(it) }
                    }
                    val editorsD = fetchScope.async(Dispatchers.IO) {
                        wave1Gate.withPermit { safeAppFeed("apps_shelf:editors_choice") }.also { if (it.isNotEmpty()) editorsRef.set(it) }
                    }
                    val homeD = fetchScope.async(Dispatchers.IO) {
                        wave1Gate.withPermit { safeAppFeed("today") }.also { if (it.isNotEmpty()) homeRef.set(it) }
                    }
                    val editorialD = fetchScope.async(Dispatchers.IO) {
                        val fetchedFeed = runCatching { appleSource.fetchFeed(false) }
                            .getOrDefault(AppleEditorialFeed())
                        appleFeed = fetchedFeed
                        if (!fetchedFeed.heroes.isEmpty() || !fetchedFeed.events.isEmpty()) {
                            withTimeoutOrNull(900L) { topFreeD.await() }
                            val poolSnapshot = (
                                essentialRef.get().orEmpty() + topFreeRef.get().orEmpty() +
                                    homeRef.get().orEmpty() + editorsRef.get().orEmpty() + localCatalog
                                )
                                .filter { isNonGameAppEligible(it) }
                                .distinctBy { it.packageName }
                            runCatching {
                                crossMatcher.resolveAll(
                                    feed = fetchedFeed,
                                    existingPool = poolSnapshot,
                                    searchPlay = { query -> playRepo?.searchPlayAppsForCrossMatch(query).orEmpty() },
                                    lookupPackage = { pkg -> playRepo?.getPlayAppForCrossMatch(pkg) },
                                    batchLookupPackages = { pkgs -> playRepo?.fetchMetadataBatch(pkgs).orEmpty() }
                                )
                            }.getOrDefault(MatchedAppleEditorial()).also { freshMatchedRef.set(it) }
                        } else {
                            MatchedAppleEditorial().also { freshMatchedRef.set(it) }
                        }
                    }

                    withTimeoutOrNull(COLD_LOAD_BUDGET_MS) {
                        coroutineScope {
                            launch { essentialD.await() }
                            launch { topFreeD.await() }
                            launch { missedD.await() }
                            launch { latestD.await() }
                            launch { editorsD.await() }
                            launch { homeD.await() }
                            launch { editorialD.await() }
                        }
                    }

                    wave1 = AppsWave1Pools(
                        essential = essentialRef.get() ?: wave1.essential,
                        topFree = topFreeRef.get() ?: wave1.topFree,
                        missed = missedRef.get() ?: wave1.missed,
                        latestFinds = latestRef.get() ?: wave1.latestFinds,
                        editorsChoice = editorsRef.get() ?: wave1.editorsChoice,
                        homeStream = homeRef.get() ?: wave1.homeStream
                    )

                    val freshMatched = freshMatchedRef.get()
                    if (freshMatched != null && (freshMatched.heroes.isNotEmpty() || freshMatched.events.isNotEmpty())) {
                        val mergedPool = AppsCurator.mergeMatchedPools(freshMatched, matchedApplePool)
                        matchedApplePool = mergedPool
                        val rotated = AppsCurator.rotateAppleEditorialPool(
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

                    val initialCurated = recomputeAndEmit(isRefreshing = false, isHeroLoading = false)
                    hydratedFromMemory = true
                    warmVisibleIcons(initialCurated)
                    if (initialCurated.essentialApps.any { it.source.equals("play", ignoreCase = true) }) {
                        persistEditorialSnapshot(initialCurated)
                    }

                    // Quietly finish Wave 2 / any slow Wave 1 fetches. Emit to UI if cold load timed out early
                    // or Wave 2 just arrived so the screen never stays frozen on empty/partial state.
                    enrichJob = viewModelScope.launch {
                        val bgEssential = if (essentialRef.get() == null) runCatching { essentialD.await() }.getOrNull() else null
                        val bgTopFree = if (topFreeRef.get() == null) runCatching { topFreeD.await() }.getOrNull() else null
                        val bgMissed = if (missedRef.get() == null) runCatching { missedD.await() }.getOrNull() else null
                        val bgLatest = if (latestRef.get() == null) runCatching { latestD.await() }.getOrNull() else null
                        val bgEditors = if (editorsRef.get() == null) runCatching { editorsD.await() }.getOrNull() else null
                        val bgHome = if (homeRef.get() == null) runCatching { homeD.await() }.getOrNull() else null
                        ensureActive()

                        wave1 = AppsWave1Pools(
                            essential = bgEssential?.takeIf { it.isNotEmpty() } ?: wave1.essential,
                            topFree = bgTopFree?.takeIf { it.isNotEmpty() } ?: wave1.topFree,
                            missed = bgMissed?.takeIf { it.isNotEmpty() } ?: wave1.missed,
                            latestFinds = bgLatest?.takeIf { it.isNotEmpty() } ?: wave1.latestFinds,
                            editorsChoice = bgEditors?.takeIf { it.isNotEmpty() } ?: wave1.editorsChoice,
                            homeStream = bgHome?.takeIf { it.isNotEmpty() } ?: wave1.homeStream
                        )
                        if (freshMatchedRef.get() == null) {
                            val bgMatched = runCatching { editorialD.await() }.getOrNull()
                            ensureActive()
                            if (bgMatched != null && (bgMatched.heroes.isNotEmpty() || bgMatched.events.isNotEmpty())) {
                                val mergedPool = AppsCurator.mergeMatchedPools(bgMatched, matchedApplePool)
                                matchedApplePool = mergedPool
                                activeAppleEditorial = mergedPool
                            }
                        }

                        val wave2Gate = Semaphore(4)
                        wave2 = withContext(Dispatchers.IO) {
                            coroutineScope {
                                val freshD = async { wave2Gate.withPermit { safeAppFeed("apps_shelf:freshly_updated") } }
                                val popD = async { wave2Gate.withPermit { safeAppFeed("apps_shelf:popular") } }
                                val aiD = async { wave2Gate.withPermit { safeAppFeed("apps_shelf:ai_apps") } }
                                val cultD = async { wave2Gate.withPermit { safeAppFeed("apps_shelf:pop_culture") } }
                                val dayD = async { wave2Gate.withPermit { safeAppFeed("apps_shelf:better_day") } }
                                val fitD = async { wave2Gate.withPermit { safeAppFeed("apps_shelf:fitness") } }

                                AppsWave2Pools(
                                    freshlyUpdated = freshD.await().ifEmpty { wave2.freshlyUpdated },
                                    popular = popD.await().ifEmpty { wave2.popular },
                                    aiApps = aiD.await().ifEmpty { wave2.aiApps },
                                    popCulture = cultD.await().ifEmpty { wave2.popCulture },
                                    betterDay = dayD.await().ifEmpty { wave2.betterDay },
                                    fitness = fitD.await().ifEmpty { wave2.fitness }
                                )
                            }
                        }
                        val shouldEmitUpdate = initialCurated.heroes.isEmpty() ||
                            initialCurated.essentialApps.isEmpty() ||
                            initialCurated.freshlyUpdatedApps.isEmpty()
                        val quietCurated = recomputeAndEmit(
                            isRefreshing = false,
                            isHeroLoading = false,
                            emitToUi = shouldEmitUpdate
                        )
                        if (shouldEmitUpdate) {
                            warmVisibleIcons(quietCurated)
                        }
                        if (quietCurated.essentialApps.any { it.source.equals("play", ignoreCase = true) }) {
                            persistEditorialSnapshot(quietCurated)
                        }
                        warmPaletteFor(if (shouldEmitUpdate) quietCurated else initialCurated)
                    }
                    return@launch
                } else {
                    // Stale visible cache (>= 30 min): keep visible cards untouched and refresh
                    // quietly into disk cache for next launch or explicit pull-to-refresh.
                    enrichJob = viewModelScope.launch {
                        val editorialJob = async(Dispatchers.IO) {
                            val fetchedFeed = runCatching { appleSource.fetchFeed(false) }
                                .getOrDefault(AppleEditorialFeed())
                            appleFeed = fetchedFeed
                            if (!fetchedFeed.heroes.isEmpty() || !fetchedFeed.events.isEmpty()) {
                                val poolSnapshot = (wave1.essential + wave1.topFree + wave1.missed +
                                    wave1.latestFinds + wave1.editorsChoice + wave1.homeStream +
                                    wave2.freshlyUpdated + wave2.popular + wave2.aiApps +
                                    wave2.popCulture + wave2.betterDay + wave2.fitness + localCatalog)
                                    .filter { isNonGameAppEligible(it) }
                                    .distinctBy { it.packageName }
                                runCatching {
                                    crossMatcher.resolveAll(
                                        feed = fetchedFeed,
                                        existingPool = poolSnapshot,
                                        searchPlay = { query -> playRepo?.searchPlayAppsForCrossMatch(query).orEmpty() },
                                        lookupPackage = { pkg -> playRepo?.getPlayAppForCrossMatch(pkg) },
                                        batchLookupPackages = { pkgs -> playRepo?.fetchMetadataBatch(pkgs).orEmpty() }
                                    )
                                }.getOrDefault(MatchedAppleEditorial())
                            } else {
                                MatchedAppleEditorial()
                            }
                        }

                        val wave1Gate = Semaphore(6)
                        val w1Result = withContext(Dispatchers.IO) {
                            coroutineScope {
                                val essentialD = async { wave1Gate.withPermit { safeAppFeed("apps_shelf:essential") } }
                                val topFreeD = async { wave1Gate.withPermit { safeAppFeed("top_free") } }
                                val missedD = async { wave1Gate.withPermit { safeAppFeed("apps_shelf:missed") } }
                                val latestD = async { wave1Gate.withPermit { safeAppFeed("apps_shelf:latest_finds") } }
                                val editorsD = async { wave1Gate.withPermit { safeAppFeed("apps_shelf:editors_choice") } }
                                val homeD = async { wave1Gate.withPermit { safeAppFeed("today") } }

                                AppsWave1Pools(
                                    essential = essentialD.await(),
                                    topFree = topFreeD.await(),
                                    missed = missedD.await(),
                                    latestFinds = latestD.await(),
                                    editorsChoice = editorsD.await(),
                                    homeStream = homeD.await()
                                )
                            }
                        }
                        ensureActive()
                        if (w1Result != AppsWave1Pools()) {
                            wave1 = w1Result
                        }
                        val freshMatched = editorialJob.await()
                        ensureActive()
                        if (freshMatched.heroes.isNotEmpty() || freshMatched.events.isNotEmpty()) {
                            val mergedPool = AppsCurator.mergeMatchedPools(freshMatched, matchedApplePool)
                            matchedApplePool = mergedPool
                            val rotated = AppsCurator.rotateAppleEditorialPool(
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
                        val wave2Gate = Semaphore(4)
                        wave2 = withContext(Dispatchers.IO) {
                            coroutineScope {
                                val freshD = async { wave2Gate.withPermit { safeAppFeed("apps_shelf:freshly_updated") } }
                                val popD = async { wave2Gate.withPermit { safeAppFeed("apps_shelf:popular") } }
                                val aiD = async { wave2Gate.withPermit { safeAppFeed("apps_shelf:ai_apps") } }
                                val cultD = async { wave2Gate.withPermit { safeAppFeed("apps_shelf:pop_culture") } }
                                val dayD = async { wave2Gate.withPermit { safeAppFeed("apps_shelf:better_day") } }
                                val fitD = async { wave2Gate.withPermit { safeAppFeed("apps_shelf:fitness") } }

                                AppsWave2Pools(
                                    freshlyUpdated = freshD.await().ifEmpty { wave2.freshlyUpdated },
                                    popular = popD.await().ifEmpty { wave2.popular },
                                    aiApps = aiD.await().ifEmpty { wave2.aiApps },
                                    popCulture = cultD.await().ifEmpty { wave2.popCulture },
                                    betterDay = dayD.await().ifEmpty { wave2.betterDay },
                                    fitness = fitD.await().ifEmpty { wave2.fitness }
                                )
                            }
                        }
                        val quietCurated = recomputeAndEmit(isRefreshing = false, isHeroLoading = false, emitToUi = false)
                        persistEditorialSnapshot(quietCurated)
                    }
                    return@launch
                }
            } finally {
                if (loadId == activeLoadId) {
                    _uiState.update { state ->
                        if (state.isRefreshing || state.isHeroLoading) {
                            state.copy(isRefreshing = false, isHeroLoading = false)
                        } else {
                            state
                        }
                    }
                }
            }
        }
    }

    private fun launchPaletteAndFallbackWarmup(baseline: AppsCuratedUiState) {
        enrichJob?.cancel()
        enrichJob = viewModelScope.launch {
            runPaletteAndFallbackWarmup(baseline)
        }
    }

    private suspend fun runPaletteAndFallbackWarmup(baseline: AppsCuratedUiState) {
        warmPaletteFor(baseline)

        val playRepo = repository as? PlayAppRepository
        val fallbackEditorialApps = withContext(Dispatchers.Default) {
            val existingHeroPkgs = baseline.heroes.mapTo(HashSet()) { it.app.packageName }
            val heroFallbackPool = if (baseline.heroes.size < 5) {
                (wave1.editorsChoice + wave1.essential + wave1.topFree + wave2.popular)
                    .filter { isNonGameAppEligible(it) && it.packageName !in existingHeroPkgs && it.packageName !in verifiedLandscapePhotoMap }
                    .take(8)
            } else {
                emptyList()
            }
            (heroFallbackPool +
                baseline.whatsHappeningEvents.filter { it.artworkUrl.isNullOrBlank() }.map { it.app } +
                baseline.eventsYouMightLike.filter { it.artworkUrl.isNullOrBlank() }.map { it.app })
                .distinctBy { it.packageName }
        }
        if (fallbackEditorialApps.isEmpty() || playRepo == null) return

        val needDetails = fallbackEditorialApps.filter { it.screenshots.isEmpty() }
        val fetched = if (needDetails.isNotEmpty()) {
            playRepo.enrichShowcaseApps(needDetails, maxFetch = 12)
        } else {
            emptyMap()
        }
        if (fetched.isNotEmpty()) {
            enrichedMap = enrichedMap + fetched
        }

        val probeCandidates = fallbackEditorialApps
            .map { fetched[it.packageName] ?: enrichedMap[it.packageName] ?: it }
            .filter {
                !it.featureGraphicUrl.isNullOrBlank() ||
                    !it.featuredImageUrl.isNullOrBlank() ||
                    it.screenshots.isNotEmpty()
            }
        if (probeCandidates.isEmpty()) return

        var gainedLandscapePhoto = false
        for (batch in probeCandidates.chunked(3)) {
            val results = withContext(Dispatchers.IO) {
                coroutineScope {
                    batch.map { app ->
                        async {
                            val cleanUrl = ArtworkMediaMetrics.verifyCleanEditorialArt(
                                context = appContext,
                                app = app
                            )?.url
                            app.packageName to cleanUrl
                        }
                    }.awaitAll()
                }
            }
            val patch = results.mapNotNull { (pkg, url) -> url?.let { pkg to it } }.toMap()
            if (patch.isNotEmpty()) {
                verifiedLandscapePhotoMap = verifiedLandscapePhotoMap + patch
                gainedLandscapePhoto = true
            }
            delay(60L)
        }

        if (gainedLandscapePhoto) {
            val finalCurated = recomputeAndEmit(isRefreshing = false)
            persistEditorialSnapshot(finalCurated)
            warmPaletteFor(finalCurated)
        }
    }

    private suspend fun persistEditorialSnapshot(curated: AppsCuratedUiState) {
        val validHeroes = curated.heroes.filter { !it.artworkUrl.isNullOrBlank() }
        if (validHeroes.isEmpty() &&
            matchedApplePool.heroes.isEmpty() &&
            curated.essentialApps.isEmpty() &&
            curated.topFreeApps.isEmpty()
        ) {
            return
        }
        val nowMs = System.currentTimeMillis()
        lastDiskSavedAtMs = nowMs
        withContext(Dispatchers.IO) {
            diskStore.save(
                AppsEditorialDiskStore.Snapshot(
                    savedAtMs = nowMs,
                    lastDaySeed = daySeed,
                    shownHeroPkgs = shownHeroPkgs,
                    shownEventPkgs = shownEventPkgs,
                    matchedEditorial = matchedApplePool,
                    heroes = validHeroes,
                    whatsHappeningEvents = curated.whatsHappeningEvents.toList(),
                    eventsYouMightLike = curated.eventsYouMightLike.toList(),
                    essentialApps = curated.essentialApps.toList(),
                    topFreeApps = curated.topFreeApps.toList(),
                    missedApps = curated.missedApps.toList(),
                    latestFindsApps = curated.latestFindsApps.toList(),
                    editorsChoiceApps = curated.editorsChoiceApps.toList(),
                    freshlyUpdatedApps = curated.freshlyUpdatedApps.toList(),
                    popularApps = curated.popularApps.toList(),
                    aiApps = curated.aiApps.toList(),
                    popCultureApps = curated.popCultureApps.toList(),
                    betterDayApps = curated.betterDayApps.toList(),
                    fitnessApps = curated.fitnessApps.toList()
                )
            )
        }
    }

    private suspend fun safeAppFeed(feedKey: String): List<AppInfo> {
        val raw = runCatching { repository.browseFeed(feedKey).apps }.getOrDefault(emptyList())
        return withContext(Dispatchers.Default) {
            deduplicateFranchiseVariants(
                raw.filter { isNonGameAppEligible(it) }.distinctBy { it.packageName }
            )
        }
    }

    private suspend fun recomputeAndEmit(
        isRefreshing: Boolean,
        isHeroLoading: Boolean = _uiState.value.isHeroLoading,
        emitToUi: Boolean = true
    ): AppsCuratedUiState {
        val prevState = _uiState.value
        val curatedRaw = withContext(Dispatchers.Default) {
            AppsCurator.curateUiState(
                w1 = wave1,
                w2 = wave2,
                localCatalog = localCatalog,
                enrichedMap = enrichedMap,
                verifiedLandscapePhotoMap = verifiedLandscapePhotoMap,
                appleEditorial = activeAppleEditorial,
                daySeed = daySeed,
                isRefreshing = isRefreshing,
                isHeroLoading = isHeroLoading,
                allowLocalCatalogFallback = !NetworkMonitor.isOnline.value
            )
        }
        val wave1Empty = wave1 == AppsWave1Pools()
        val wave2Empty = wave2 == AppsWave2Pools()
        var curated = curatedRaw
        if (curated.heroes.isEmpty() && prevState.heroes.isNotEmpty()) {
            curated = curated.copy(
                heroes = prevState.heroes,
                whatsHappeningEvents = curated.whatsHappeningEvents.ifEmpty { prevState.whatsHappeningEvents },
                eventsYouMightLike = curated.eventsYouMightLike.ifEmpty { prevState.eventsYouMightLike }
            )
        } else if (isRefreshing && prevState.whatsHappeningEvents.isNotEmpty() && curated.whatsHappeningEvents.none { it.isAppleEditorial }) {
            curated = curated.copy(
                whatsHappeningEvents = prevState.whatsHappeningEvents,
                eventsYouMightLike = prevState.eventsYouMightLike.ifEmpty { curated.eventsYouMightLike }
            )
        }
        if (wave1Empty && prevState.essentialApps.isNotEmpty()) {
            curated = curated.copy(
                essentialApps = prevState.essentialApps,
                topFreeApps = prevState.topFreeApps.ifEmpty { curated.topFreeApps },
                missedApps = prevState.missedApps.ifEmpty { curated.missedApps },
                latestFindsApps = prevState.latestFindsApps.ifEmpty { curated.latestFindsApps },
                editorsChoiceApps = prevState.editorsChoiceApps.ifEmpty { curated.editorsChoiceApps }
            )
        }
        if (wave2Empty && prevState.freshlyUpdatedApps.isNotEmpty()) {
            curated = curated.copy(
                freshlyUpdatedApps = prevState.freshlyUpdatedApps,
                popularApps = prevState.popularApps.ifEmpty { curated.popularApps },
                aiApps = prevState.aiApps.ifEmpty { curated.aiApps },
                popCultureApps = prevState.popCultureApps.ifEmpty { curated.popCultureApps },
                betterDayApps = prevState.betterDayApps.ifEmpty { curated.betterDayApps },
                fitnessApps = prevState.fitnessApps.ifEmpty { curated.fitnessApps }
            )
        }
        val installed = InstalledPackageMonitor.currentInstalledVersions()
        if (installed != null) {
            curated = curated.withInstallSnapshot(installed)
        }
        if (emitToUi) {
            _uiState.value = curated
            if (!isRefreshing && curated.essentialApps.isNotEmpty()) {
                (repository as? PlayAppRepository)?.cacheAppsState(curated)
            }
        }
        return curated
    }

    private fun AppsCuratedUiState.withInstallSnapshot(versions: Map<String, Long>): AppsCuratedUiState {
        fun mapApps(list: ImmutableList<AppInfo>): ImmutableList<AppInfo> =
            list.map { SearchRepository.resolveAppInstallState(it, versions) }.toImmutableList()

        return copy(
            heroes = heroes.map { it.copy(app = SearchRepository.resolveAppInstallState(it.app, versions)) }.toImmutableList(),
            whatsHappeningEvents = whatsHappeningEvents.map { it.copy(app = SearchRepository.resolveAppInstallState(it.app, versions)) }.toImmutableList(),
            eventsYouMightLike = eventsYouMightLike.map { it.copy(app = SearchRepository.resolveAppInstallState(it.app, versions)) }.toImmutableList(),
            essentialApps = mapApps(essentialApps),
            topFreeApps = mapApps(topFreeApps),
            missedApps = mapApps(missedApps),
            latestFindsApps = mapApps(latestFindsApps),
            editorsChoiceApps = mapApps(editorsChoiceApps),
            freshlyUpdatedApps = mapApps(freshlyUpdatedApps),
            popularApps = mapApps(popularApps),
            aiApps = mapApps(aiApps),
            popCultureApps = mapApps(popCultureApps),
            betterDayApps = mapApps(betterDayApps),
            fitnessApps = mapApps(fitnessApps)
        )
    }

    private fun warmVisibleIcons(state: AppsCuratedUiState) {
        val urls = (
            state.essentialApps.take(6) +
                state.topFreeApps.take(6) +
                state.editorsChoiceApps.take(4)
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

    private suspend fun warmPaletteFor(state: AppsCuratedUiState) {
        val studioUrls = ArrayList<String>(24)
        val bottomUrls = ArrayList<String>(16)

        fun collectShowcaseCard(
            iconUrl: String?,
            artworkUrl: String?
        ) {
            iconUrl?.takeIf { it.isNotBlank() }?.let { raw ->
                studioUrls += raw
            }
            artworkUrl?.takeIf { it.isNotBlank() }?.let { url ->
                studioUrls += url
                bottomUrls += url
            }
        }

        state.heroes.forEach { h ->
            collectShowcaseCard(h.app.iconUrl, h.artworkUrl)
        }
        state.whatsHappeningEvents.forEach { e ->
            collectShowcaseCard(e.app.iconUrl, e.artworkUrl)
        }
        state.eventsYouMightLike.forEach { e ->
            collectShowcaseCard(e.app.iconUrl, e.artworkUrl)
        }

        ArtworkPalette.warmColors(
            context = appContext,
            studioUrls = studioUrls,
            bottomEdgeUrls = bottomUrls
        )
    }

    companion object {
        private const val REFRESH_BUDGET_MS = 3_800L
        private const val COLD_LOAD_BUDGET_MS = 7_500L
        private const val FEED_CACHE_TTL_MS = 30L * 60L * 1000L

        fun factory(
            application: Application,
            repository: AppRepository
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return AppsViewModel(application, repository) as T
            }
        }
    }
}
