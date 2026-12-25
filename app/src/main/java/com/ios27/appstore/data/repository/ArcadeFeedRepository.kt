package com.ios27.appstore.data.repository

import android.content.Context
import android.util.Log
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.isGameOnly
import com.ios27.appstore.data.remote.apple.AppleArcadeTabSource
import com.ios27.appstore.data.remote.apple.ArcadeAppleLockup
import com.ios27.appstore.data.remote.apple.ArcadeApplePageData
import com.ios27.appstore.data.remote.apple.ArcadeCategoryTileItem
import com.ios27.appstore.data.remote.apple.ArcadeCopySanitizer
import com.ios27.appstore.data.remote.apple.ArcadeCrossMatchResolver
import com.ios27.appstore.data.remote.apple.ArcadeEventItem
import com.ios27.appstore.data.remote.apple.ArcadeFooterData
import com.ios27.appstore.data.remote.apple.ArcadeHeroItem
import com.ios27.appstore.data.remote.apple.ArcadePerkCardItem
import com.ios27.appstore.data.remote.apple.ArcadeRibbonPillItem
import com.ios27.appstore.data.remote.apple.ArcadeSeeAllPageData
import com.ios27.appstore.data.remote.apple.ArcadeShelfKind
import com.ios27.appstore.data.remote.apple.ArcadeShowcaseItem
import com.ios27.appstore.data.remote.apple.ArcadeTrailerItem
import com.ios27.appstore.data.remote.apple.PlayAppSummary
import com.ios27.appstore.data.remote.play.GooglePlayAuthManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * In-memory lookup for dynamically resolved Arcade shelves so tapping a shelf chevron (`>`)
 * opens `ShelfScreen` with that exact shelf's matched Android games.
 */
object ArcadeResolvedShelfCache {
    const val FEED_PREFIX = "arcade_live:"

    data class Entry(
        val title: String,
        val apps: List<AppInfo>,
        val seeAllUrl: String? = null,
        val remainingLockups: List<ArcadeAppleLockup> = emptyList(),
        val langCode: String = "en"
    )

    private val entries = ConcurrentHashMap<String, Entry>()

    fun feedKeyFor(shelfId: String): String = "$FEED_PREFIX$shelfId"

    fun put(
        shelfId: String,
        title: String,
        apps: List<AppInfo>,
        seeAllUrl: String? = null,
        remainingLockups: List<ArcadeAppleLockup> = emptyList(),
        langCode: String = "en"
    ) {
        if (shelfId.isBlank() || apps.isEmpty()) return
        entries[shelfId] = Entry(
            title = title,
            apps = apps,
            seeAllUrl = seeAllUrl,
            remainingLockups = remainingLockups,
            langCode = langCode
        )
    }

    fun getByFeedKey(feedKey: String): Entry? {
        if (!feedKey.startsWith(FEED_PREFIX)) return null
        return entries[feedKey.removePrefix(FEED_PREFIX)]
    }

    fun clear() {
        entries.clear()
    }
}

enum class ArcadeShelfLoadState {
    PENDING,
    LOADING,
    RESOLVED
}

data class ArcadeMatchedHeroRecord(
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

data class ArcadeMatchedShowcaseRecord(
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

data class ArcadeMatchedEventRecord(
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

data class ArcadeMatchedTrailerRecord(
    val id: String,
    val videoUrl: String,
    val previewArtworkUrl: String,
    val bgColorArgb: Long?,
    val releaseLabel: String,
    val app: AppInfo
)

data class ArcadeResolvedShelfRecord(
    val id: String,
    val title: String,
    val subtitle: String,
    val contentType: String,
    val kind: ArcadeShelfKind,
    val state: ArcadeShelfLoadState = ArcadeShelfLoadState.PENDING,
    val apps: List<AppInfo> = emptyList(),
    val events: List<ArcadeMatchedEventRecord> = emptyList(),
    val trailers: List<ArcadeMatchedTrailerRecord> = emptyList(),
    val showcase: ArcadeMatchedShowcaseRecord? = null,
    val categoryTiles: List<ArcadeCategoryTileItem> = emptyList(),
    val perkCards: List<ArcadePerkCardItem> = emptyList()
)

data class ArcadeTabDiskSnapshot(
    val storefront: String,
    val langCode: String,
    val ribbonPills: List<ArcadeRibbonPillItem> = emptyList(),
    val heroes: List<ArcadeMatchedHeroRecord> = emptyList(),
    val shelves: List<ArcadeResolvedShelfRecord> = emptyList(),
    val footer: ArcadeFooterData? = null,
    val fetchedAtMillis: Long = System.currentTimeMillis(),
    val isComplete: Boolean = false
)

data class ArcadeSeeAllDiskSnapshot(
    val storefront: String,
    val langCode: String,
    val items: List<ArcadeMatchedTrailerRecord> = emptyList(),
    val fetchedAtMillis: Long = System.currentTimeMillis()
)

/**
 * Standalone repository for the rebuilt `Arcade` tab and `See All Games` screen.
 * Strictly zero Play-banner hacks — every visual/video card pairs Apple's real artwork/video
 * ONLY with a genuinely matched Android game.
 */
internal class ArcadeFeedRepository(
    context: Context,
    private val repository: AppRepository
) {
    private val appContext = context.applicationContext
    private val appleSource = AppleArcadeTabSource()
    private val crossMatcher = ArcadeCrossMatchResolver(appContext)
    private val tabStore = ArcadeTabSnapshotStore(appContext.cacheDir)
    private val seeAllStore = ArcadeSeeAllSnapshotStore(appContext.cacheDir)

    fun loadTabSnapshot(storefront: String, langCode: String): ArcadeTabDiskSnapshot? =
        tabStore.load(storefront, langCode)

    fun isTabSnapshotStale(snapshot: ArcadeTabDiskSnapshot, nowMs: Long = System.currentTimeMillis()): Boolean =
        snapshot.fetchedAtMillis <= 0L || (nowMs - snapshot.fetchedAtMillis) >= STALE_REFRESH_INTERVAL_MS

    fun isTabSnapshotFreshAndComplete(
        snapshot: ArcadeTabDiskSnapshot,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean = snapshot.isComplete && !isTabSnapshotStale(snapshot, nowMs)

    suspend fun saveTabSnapshot(snapshot: ArcadeTabDiskSnapshot) {
        withContext(Dispatchers.IO) { tabStore.save(snapshot) }
    }

    fun loadSeeAllSnapshot(storefront: String, langCode: String): ArcadeSeeAllDiskSnapshot? =
        seeAllStore.load(storefront, langCode)

    fun isSeeAllSnapshotStale(snapshot: ArcadeSeeAllDiskSnapshot, nowMs: Long = System.currentTimeMillis()): Boolean =
        snapshot.fetchedAtMillis <= 0L || (nowMs - snapshot.fetchedAtMillis) >= STALE_REFRESH_INTERVAL_MS

    suspend fun saveSeeAllSnapshot(snapshot: ArcadeSeeAllDiskSnapshot) {
        withContext(Dispatchers.IO) { seeAllStore.save(snapshot) }
    }

    fun invalidateAllCaches() {
        tabStore.clearAll()
        seeAllStore.clearAll()
        crossMatcher.invalidateCache()
        ArcadeResolvedShelfCache.clear()
    }

    fun invalidateSnapshotsKeepPackageMappings() {
        tabStore.clearAll()
        seeAllStore.clearAll()
        ArcadeResolvedShelfCache.clear()
        crossMatcher.invalidateSummariesKeepPackages()
    }

    suspend fun fetchLiveArcadePage(storefront: String, langCode: String): ArcadeApplePageData =
        withContext(Dispatchers.IO) {
            try {
                appleSource.fetchLiveArcadePage(storefront, langCode)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.w(TAG, "fetchLiveArcadePage failed: ${t.message}")
                ArcadeApplePageData(storefront, langCode)
            }
        }

    suspend fun fetchLiveSeeAllPage(
        seeAllUrl: String,
        storefront: String,
        langCode: String
    ): ArcadeSeeAllPageData = withContext(Dispatchers.IO) {
        try {
            appleSource.fetchSeeAllPage(seeAllUrl, storefront, langCode)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "fetchLiveSeeAllPage failed: ${t.message}")
            ArcadeSeeAllPageData(storefront, langCode)
        }
    }

    suspend fun fetchPlayArcadeGamesPool(langCode: String): List<AppInfo> = withContext(Dispatchers.IO) {
        val raw = try {
            repository.browseFeed("category:GAME:GAME_ARCADE").apps
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            emptyList()
        }
        raw.asSequence()
            .filter { isGameOnly(it) && !it.iconUrl.isNullOrBlank() }
            .distinctBy { it.packageName }
            .take(20)
            .map { enrichDisplayFields(it, appleSubtitle = null, langCode = langCode) }
            .toList()
    }

    suspend fun fetchAvailableUpdatesCount(): Int = withContext(Dispatchers.IO) {
        runCatching { repository.getAvailableUpdates().size }.getOrDefault(0)
    }

    /**
     * Bounded on-topic expansion for sparse Arcade shelves (`< 9` resolved Android games):
     * 1) Cross-matches additional lockups from the shelf's Apple `seeAllAction` room URL (if available),
     * 2) Expands via Seed-Anchored Google Play `"Similar games"` clusters strictly gated by
     *    [ShelfRelevanceFilter] (domain, price, family/kids, and genre affinity).
     */
    suspend fun expandSparseShelfIfNeeded(
        shelfId: String,
        title: String,
        currentApps: List<AppInfo>,
        seeAllUrl: String?,
        existingPool: List<AppInfo>,
        langCode: String,
        targetCount: Int = 12
    ): List<AppInfo> = withContext(Dispatchers.IO) {
        if (currentApps.size >= 9 || currentApps.isEmpty()) return@withContext currentApps
        val spec = ShelfRelevanceFilter.buildSpec(
            feedKey = ArcadeResolvedShelfCache.feedKeyFor(shelfId),
            shelfTitle = title,
            isGamesOrArcade = true,
            seedApps = currentApps
        )
        val merged = ArrayList<AppInfo>(currentApps)
        val seenPkgs = merged.mapTo(HashSet()) { it.packageName }

        if (!seeAllUrl.isNullOrBlank() && merged.size < targetCount) {
            val roomLockups = runCatching { appleSource.fetchRoomLockups(seeAllUrl, langCode) }
                .getOrDefault(emptyList())
            if (roomLockups.isNotEmpty()) {
                val extraFromRoom = resolveLockups(
                    lockups = roomLockups.take(24),
                    existingPool = existingPool,
                    langCode = langCode,
                    maxItems = (targetCount - merged.size).coerceAtLeast(1)
                )
                val cleanRoom = ShelfRelevanceFilter.filterCandidates(
                    candidates = extraFromRoom,
                    spec = spec,
                    existingPackages = seenPkgs,
                    isExpansionCandidate = true,
                    fromVerifiedSimilarCluster = true
                )
                for (app in cleanRoom) {
                    if (merged.size >= targetCount) break
                    if (seenPkgs.add(app.packageName)) merged += app
                }
            }
        }

        val playRepo = repository as? PlayAppRepository
        if (playRepo != null && merged.size < targetCount) {
            for (seed in currentApps.take(3)) {
                if (merged.size >= targetCount) break
                val simApps = runCatching { playRepo.fetchSimilarAppsForPackage(seed.packageName) }
                    .getOrDefault(emptyList())
                val cleanSim = ShelfRelevanceFilter.filterCandidates(
                    candidates = simApps,
                    spec = spec,
                    existingPackages = seenPkgs,
                    isExpansionCandidate = true,
                    fromVerifiedSimilarCluster = true
                )
                for (app in cleanSim) {
                    if (merged.size >= targetCount) break
                    if (seenPkgs.add(app.packageName)) {
                        merged += enrichDisplayFields(app, appleSubtitle = null, langCode = langCode)
                    }
                }
            }
        }
        merged
    }

    suspend fun resolveHeroes(
        rawHeroes: List<ArcadeHeroItem>,
        fallbackTrailers: List<ArcadeTrailerItem>,
        existingPool: List<AppInfo>,
        langCode: String,
        bypassNegativeCache: Boolean = false
    ): List<ArcadeMatchedHeroRecord> = withContext(Dispatchers.IO) {
        val playRepo = repository as? PlayAppRepository
        val matchedByKey = if (rawHeroes.isNotEmpty()) {
            crossMatcher.resolveBatch(
                lockups = rawHeroes.map { it.lockup },
                existingPool = existingPool,
                searchPlay = { q -> playRepo?.searchPlayGamesForCrossMatch(q).orEmpty() },
                lookupPackage = { pkg ->
                    playRepo?.getPlayGameForCrossMatch(pkg) ?: playRepo?.getPlayAnyForCrossMatch(pkg)
                },
                batchLookupPackages = { pkgs -> playRepo?.fetchMetadataBatch(pkgs).orEmpty() },
                bypassNegativeCache = bypassNegativeCache
            )
        } else {
            emptyMap()
        }
        val primary = rawHeroes.mapNotNull { h ->
            val app = matchedByKey[crossMatcher.cacheKeyFor(h.lockup)] ?: return@mapNotNull null
            ArcadeMatchedHeroRecord(
                id = h.id,
                badgeText = h.badgeText,
                title = h.title,
                subtitle = h.subtitle,
                videoUrl = h.videoUrl,
                previewArtworkUrl = h.previewArtworkUrl,
                bgColorArgb = h.bgColorArgb,
                pageUrl = h.pageUrl,
                app = enrichDisplayFields(app, h.lockup.subtitle, langCode)
            )
        }
        val out = ArrayList(primary)
        val usedPkgs = out.mapTo(HashSet()) { it.app.packageName }

        // If Apple's heroCarousel had mostly iOS-only Arcade exclusives, supplement ONLY with
        // Apple's own real video trailers from the same Arcade page (ZERO Play-banner hacks!).
        if (out.size < 4 && fallbackTrailers.isNotEmpty()) {
            val extras = resolveTrailers(
                rawTrailers = fallbackTrailers.take(10),
                existingPool = existingPool,
                langCode = langCode,
                bypassNegativeCache = bypassNegativeCache
            )
            for (tr in extras) {
                if (out.size >= 5) break
                if (usedPkgs.add(tr.app.packageName)) {
                    out += ArcadeMatchedHeroRecord(
                        id = "hero_tr_${tr.id}",
                        badgeText = ArcadeCopySanitizer.sanitizeBadge("FEATURED", langCode),
                        title = ArcadeCopySanitizer.stripArcadePlus(tr.app.name),
                        subtitle = tr.app.summary,
                        videoUrl = tr.videoUrl,
                        previewArtworkUrl = tr.previewArtworkUrl,
                        bgColorArgb = tr.bgColorArgb,
                        pageUrl = "",
                        app = tr.app
                    )
                }
            }
        }
        out.distinctBy { it.app.packageName }
    }

    suspend fun resolveShowcase(
        raw: ArcadeShowcaseItem,
        existingPool: List<AppInfo>,
        langCode: String,
        bypassNegativeCache: Boolean = false
    ): ArcadeMatchedShowcaseRecord? = withContext(Dispatchers.IO) {
        val playRepo = repository as? PlayAppRepository
        val app = crossMatcher.resolveSingle(
            lockup = raw.lockup,
            existingPool = existingPool,
            searchPlay = { q -> playRepo?.searchPlayGamesForCrossMatch(q).orEmpty() },
            lookupPackage = { pkg ->
                playRepo?.getPlayGameForCrossMatch(pkg) ?: playRepo?.getPlayAnyForCrossMatch(pkg)
            },
            bypassNegativeCache = bypassNegativeCache
        ) ?: return@withContext null
        ArcadeMatchedShowcaseRecord(
            id = raw.id,
            badge = raw.badge,
            title = raw.title,
            subtitle = raw.subtitle,
            ctaLabel = raw.ctaLabel,
            videoUrl = raw.videoUrl,
            previewArtworkUrl = raw.previewArtworkUrl,
            bgColorArgb = raw.bgColorArgb,
            pageUrl = raw.pageUrl,
            app = enrichDisplayFields(app, raw.lockup.subtitle, langCode)
        )
    }

    suspend fun resolveLockups(
        lockups: List<ArcadeAppleLockup>,
        existingPool: List<AppInfo>,
        langCode: String,
        maxItems: Int = 15,
        bypassNegativeCache: Boolean = false
    ): List<AppInfo> = withContext(Dispatchers.IO) {
        if (lockups.isEmpty()) return@withContext emptyList()
        val playRepo = repository as? PlayAppRepository
        val slice = lockups.take(maxItems + 4)
        val matchedByKey = crossMatcher.resolveBatch(
            lockups = slice,
            existingPool = existingPool,
            searchPlay = { q -> playRepo?.searchPlayGamesForCrossMatch(q).orEmpty() },
            lookupPackage = { pkg ->
                playRepo?.getPlayGameForCrossMatch(pkg) ?: playRepo?.getPlayAnyForCrossMatch(pkg)
            },
            batchLookupPackages = { pkgs -> playRepo?.fetchMetadataBatch(pkgs).orEmpty() },
            bypassNegativeCache = bypassNegativeCache
        )
        slice.asSequence()
            .mapNotNull { lk ->
                val matched = matchedByKey[crossMatcher.cacheKeyFor(lk)] ?: return@mapNotNull null
                enrichDisplayFields(matched, lk.subtitle, langCode)
            }
            .distinctBy { it.packageName }
            .take(maxItems)
            .toList()
    }

    suspend fun resolveEvents(
        rawEvents: List<ArcadeEventItem>,
        existingPool: List<AppInfo>,
        langCode: String,
        bypassNegativeCache: Boolean = false
    ): List<ArcadeMatchedEventRecord> = withContext(Dispatchers.IO) {
        if (rawEvents.isEmpty()) return@withContext emptyList()
        val playRepo = repository as? PlayAppRepository
        val slice = rawEvents.take(12)
        val matchedByKey = crossMatcher.resolveBatch(
            lockups = slice.map { it.lockup },
            existingPool = existingPool,
            searchPlay = { q -> playRepo?.searchPlayGamesForCrossMatch(q).orEmpty() },
            lookupPackage = { pkg ->
                playRepo?.getPlayGameForCrossMatch(pkg) ?: playRepo?.getPlayAnyForCrossMatch(pkg)
            },
            batchLookupPackages = { pkgs -> playRepo?.fetchMetadataBatch(pkgs).orEmpty() },
            bypassNegativeCache = bypassNegativeCache
        )
        slice.mapNotNull { ev ->
            val app = matchedByKey[crossMatcher.cacheKeyFor(ev.lockup)] ?: return@mapNotNull null
            ArcadeMatchedEventRecord(
                id = ev.id,
                badge = ev.badge,
                formattedDate = ev.formattedDate,
                title = ev.title,
                subtitle = ev.subtitle,
                artworkUrl = ev.artworkUrl,
                bgColorArgb = ev.bgColorArgb,
                pageUrl = ev.pageUrl,
                app = enrichDisplayFields(app, ev.lockup.subtitle, langCode)
            )
        }.distinctBy { it.app.packageName }
    }

    suspend fun resolveTrailers(
        rawTrailers: List<ArcadeTrailerItem>,
        existingPool: List<AppInfo>,
        langCode: String,
        bypassNegativeCache: Boolean = false
    ): List<ArcadeMatchedTrailerRecord> = withContext(Dispatchers.IO) {
        if (rawTrailers.isEmpty()) return@withContext emptyList()
        val playRepo = repository as? PlayAppRepository
        val matchedByKey = crossMatcher.resolveBatch(
            lockups = rawTrailers.map { it.lockup },
            existingPool = existingPool,
            searchPlay = { q -> playRepo?.searchPlayGamesForCrossMatch(q).orEmpty() },
            lookupPackage = { pkg ->
                playRepo?.getPlayGameForCrossMatch(pkg) ?: playRepo?.getPlayAnyForCrossMatch(pkg)
            },
            batchLookupPackages = { pkgs -> playRepo?.fetchMetadataBatch(pkgs).orEmpty() },
            bypassNegativeCache = bypassNegativeCache
        )
        rawTrailers.mapNotNull { tr ->
            val app = matchedByKey[crossMatcher.cacheKeyFor(tr.lockup)] ?: return@mapNotNull null
            ArcadeMatchedTrailerRecord(
                id = tr.id,
                videoUrl = tr.videoUrl,
                previewArtworkUrl = tr.previewArtworkUrl,
                bgColorArgb = tr.bgColorArgb,
                releaseLabel = tr.releaseLabel,
                app = enrichDisplayFields(app, tr.lockup.subtitle, langCode)
            )
        }.distinctBy { it.app.packageName }
    }

    private fun enrichDisplayFields(app: AppInfo, appleSubtitle: String?, langCode: String): AppInfo {
        val cleanSub = ArcadeCopySanitizer.resolveDisplaySubtitle(
            appleSubtitle = appleSubtitle,
            playSubtitle = app.summary,
            playCategory = app.category,
            appLang = langCode
        )
        return if (cleanSub != app.summary) app.copy(summary = cleanSub) else app
    }

    companion object {
        private const val TAG = "ArcadeFeedRepository"
        val STALE_REFRESH_INTERVAL_MS: Long = TimeUnit.HOURS.toMillis(4)
    }
}

internal class ArcadeTabSnapshotStore(private val cacheDir: File) {
    private val ioMutex = Mutex()

    private fun fileFor(sf: String, lang: String): File {
        val s = sf.lowercase(Locale.US).replace(Regex("[^a-z0-9_-]"), "")
        val l = lang.lowercase(Locale.US).replace(Regex("[^a-z0-9_-]"), "")
        return File(cacheDir, "apple_arcade_tab_v3_${s}_${l}.json")
    }

    fun load(storefront: String, langCode: String): ArcadeTabDiskSnapshot? = runCatching {
        val file = fileFor(storefront, langCode)
        if (!file.exists()) return null
        val root = JsonParser.parseString(file.readText()).asJsonObject
        val storedAccountId = root.get("accountId")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
        val currentAccount = GooglePlayAuthManager.activeAccountId.value
        if (currentAccount != null && storedAccountId != currentAccount) {
            return null
        }
        if (currentAccount == null && storedAccountId.isNotEmpty() && GooglePlayAuthManager.accountChangeVersion.value > 0L) {
            return null
        }
        val fetchedAt = root.get("fetchedAtMillis")?.takeIf { it.isJsonPrimitive }?.asLong ?: 0L
        val isComplete = root.get("isComplete")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false

        val pills = ArrayList<ArcadeRibbonPillItem>()
        root.getAsJsonArray("ribbonPills")?.forEach { el ->
            val o = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
            val t = o.str("title")
            if (t.isBlank()) return@forEach
            pills += ArcadeRibbonPillItem(o.str("id"), t, o.str("iconUrl"), o.str("pageUrl"), o.str("categoryId"))
        }

        val heroes = ArrayList<ArcadeMatchedHeroRecord>()
        root.getAsJsonArray("heroes")?.forEach { el ->
            val o = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
            val app = o.getAsJsonObject("app")?.let(PlayAppSummary::fromJson)?.toAppInfo() ?: return@forEach
            heroes += ArcadeMatchedHeroRecord(
                id = o.str("id"),
                badgeText = o.str("badgeText"),
                title = o.str("title"),
                subtitle = o.str("subtitle"),
                videoUrl = o.str("videoUrl"),
                previewArtworkUrl = o.str("previewArtworkUrl"),
                bgColorArgb = o.nullableLong("bgColorArgb"),
                pageUrl = o.str("pageUrl"),
                app = app
            )
        }

        val shelves = ArrayList<ArcadeResolvedShelfRecord>()
        root.getAsJsonArray("shelves")?.forEach { el ->
            val o = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
            val id = o.str("id")
            if (id.isBlank()) return@forEach
            val kind = runCatching { ArcadeShelfKind.valueOf(o.str("kind")) }.getOrDefault(ArcadeShelfKind.LOCKUPS)
            val apps = ArrayList<AppInfo>()
            o.getAsJsonArray("apps")?.forEach { aEl ->
                aEl.takeIf { it.isJsonObject }?.asJsonObject?.let(PlayAppSummary::fromJson)?.toAppInfo()?.let { apps += it }
            }
            val events = ArrayList<ArcadeMatchedEventRecord>()
            o.getAsJsonArray("events")?.forEach { eEl ->
                val eo = eEl.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
                val app = eo.getAsJsonObject("app")?.let(PlayAppSummary::fromJson)?.toAppInfo() ?: return@forEach
                events += ArcadeMatchedEventRecord(
                    eo.str("id"), eo.str("badge"), eo.str("formattedDate"),
                    eo.str("title"), eo.str("subtitle"), eo.str("artworkUrl"),
                    eo.nullableLong("bgColorArgb"), eo.str("pageUrl"), app
                )
            }
            val trailers = ArrayList<ArcadeMatchedTrailerRecord>()
            o.getAsJsonArray("trailers")?.forEach { tEl ->
                val to = tEl.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
                val app = to.getAsJsonObject("app")?.let(PlayAppSummary::fromJson)?.toAppInfo() ?: return@forEach
                trailers += ArcadeMatchedTrailerRecord(
                    to.str("id"), to.str("videoUrl"), to.str("previewArtworkUrl"),
                    to.nullableLong("bgColorArgb"), to.str("releaseLabel"), app
                )
            }
            val showcase = o.getAsJsonObject("showcase")?.let { so ->
                val app = so.getAsJsonObject("app")?.let(PlayAppSummary::fromJson)?.toAppInfo()
                if (app != null) {
                    ArcadeMatchedShowcaseRecord(
                        so.str("id"), so.str("badge"), so.str("title"), so.str("subtitle"),
                        so.str("ctaLabel"), so.str("videoUrl"), so.str("previewArtworkUrl"),
                        so.nullableLong("bgColorArgb"), so.str("pageUrl"), app
                    )
                } else null
            }
            val tiles = ArrayList<ArcadeCategoryTileItem>()
            o.getAsJsonArray("categoryTiles")?.forEach { cEl ->
                val co = cEl.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
                tiles += ArcadeCategoryTileItem(
                    co.str("id"), co.str("title"), co.str("artworkUrl"),
                    co.nullableLong("bgColorArgb"), co.str("pageUrl"), co.str("categoryId")
                )
            }
            val perks = ArrayList<ArcadePerkCardItem>()
            o.getAsJsonArray("perkCards")?.forEach { pEl ->
                val po = pEl.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
                perks += ArcadePerkCardItem(
                    po.str("id"), po.str("title"), po.str("artworkUrl"),
                    po.nullableLong("bgColorArgb"), po.str("pageUrl")
                )
            }
            shelves += ArcadeResolvedShelfRecord(
                id = id,
                title = o.str("title"),
                subtitle = o.str("subtitle"),
                contentType = o.str("contentType"),
                kind = kind,
                state = ArcadeShelfLoadState.RESOLVED,
                apps = apps,
                events = events,
                trailers = trailers,
                showcase = showcase,
                categoryTiles = tiles,
                perkCards = perks
            )
        }

        val footer = root.getAsJsonObject("footer")?.let { fo ->
            val icons = ArrayList<String>()
            fo.getAsJsonArray("iconUrls")?.forEach { iEl ->
                iEl.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.isNotBlank() }?.let { icons += it }
            }
            ArcadeFooterData(fo.str("buttonTitle"), fo.str("seeAllUrl"), icons)
        }

        if (heroes.isEmpty() && shelves.isEmpty()) return null
        ArcadeTabDiskSnapshot(storefront, langCode, pills, heroes, shelves, footer, fetchedAt, isComplete)
    }.getOrNull()

    suspend fun save(snapshot: ArcadeTabDiskSnapshot) {
        ioMutex.withLock {
            runCatching {
                val target = fileFor(snapshot.storefront, snapshot.langCode)
                val resolvedShelves = snapshot.shelves.filter { it.state == ArcadeShelfLoadState.RESOLVED }
                // Hard anti-truncation guard: NEVER overwrite a complete or richer disk snapshot
                // with an incomplete partial Wave-0 snapshot.
                if (!snapshot.isComplete && target.exists()) {
                    val existingRoot = runCatching { JsonParser.parseString(target.readText()).asJsonObject }.getOrNull()
                    if (existingRoot != null) {
                        val existingComplete = existingRoot.get("isComplete")
                            ?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false
                        val existingShelfCount = existingRoot.getAsJsonArray("shelves")?.size() ?: 0
                        if (existingComplete || existingShelfCount > resolvedShelves.size) {
                            return@runCatching
                        }
                    }
                }
                val root = JsonObject().apply {
                    addProperty("storefront", snapshot.storefront)
                    addProperty("langCode", snapshot.langCode)
                    addProperty("accountId", GooglePlayAuthManager.activeAccountId.value.orEmpty())
                    addProperty("fetchedAtMillis", snapshot.fetchedAtMillis)
                    addProperty("isComplete", snapshot.isComplete)

                    val pillsArr = JsonArray()
                    snapshot.ribbonPills.forEach { p ->
                        pillsArr.add(JsonObject().apply {
                            addProperty("id", p.id)
                            addProperty("title", p.title)
                            addProperty("iconUrl", p.iconUrl)
                            addProperty("pageUrl", p.pageUrl)
                            addProperty("categoryId", p.categoryId)
                        })
                    }
                    add("ribbonPills", pillsArr)

                    val heroesArr = JsonArray()
                    snapshot.heroes.forEach { h ->
                        heroesArr.add(JsonObject().apply {
                            addProperty("id", h.id)
                            addProperty("badgeText", h.badgeText)
                            addProperty("title", h.title)
                            addProperty("subtitle", h.subtitle)
                            addProperty("videoUrl", h.videoUrl)
                            addProperty("previewArtworkUrl", h.previewArtworkUrl)
                            h.bgColorArgb?.let { addProperty("bgColorArgb", it) }
                            addProperty("pageUrl", h.pageUrl)
                            add("app", PlayAppSummary.fromAppInfo(h.app).toJson())
                        })
                    }
                    add("heroes", heroesArr)

                    val shelvesArr = JsonArray()
                    snapshot.shelves.filter { it.state == ArcadeShelfLoadState.RESOLVED }.forEach { s ->
                        shelvesArr.add(JsonObject().apply {
                            addProperty("id", s.id)
                            addProperty("title", s.title)
                            addProperty("subtitle", s.subtitle)
                            addProperty("contentType", s.contentType)
                            addProperty("kind", s.kind.name)

                            val appsArr = JsonArray()
                            s.apps.forEach { appsArr.add(PlayAppSummary.fromAppInfo(it).toJson()) }
                            add("apps", appsArr)

                            val eventsArr = JsonArray()
                            s.events.forEach { ev ->
                                eventsArr.add(JsonObject().apply {
                                    addProperty("id", ev.id)
                                    addProperty("badge", ev.badge)
                                    addProperty("formattedDate", ev.formattedDate)
                                    addProperty("title", ev.title)
                                    addProperty("subtitle", ev.subtitle)
                                    addProperty("artworkUrl", ev.artworkUrl)
                                    ev.bgColorArgb?.let { addProperty("bgColorArgb", it) }
                                    addProperty("pageUrl", ev.pageUrl)
                                    add("app", PlayAppSummary.fromAppInfo(ev.app).toJson())
                                })
                            }
                            add("events", eventsArr)

                            val trailersArr = JsonArray()
                            s.trailers.forEach { tr ->
                                trailersArr.add(JsonObject().apply {
                                    addProperty("id", tr.id)
                                    addProperty("videoUrl", tr.videoUrl)
                                    addProperty("previewArtworkUrl", tr.previewArtworkUrl)
                                    tr.bgColorArgb?.let { addProperty("bgColorArgb", it) }
                                    addProperty("releaseLabel", tr.releaseLabel)
                                    add("app", PlayAppSummary.fromAppInfo(tr.app).toJson())
                                })
                            }
                            add("trailers", trailersArr)

                            s.showcase?.let { sc ->
                                add("showcase", JsonObject().apply {
                                    addProperty("id", sc.id)
                                    addProperty("badge", sc.badge)
                                    addProperty("title", sc.title)
                                    addProperty("subtitle", sc.subtitle)
                                    addProperty("ctaLabel", sc.ctaLabel)
                                    addProperty("videoUrl", sc.videoUrl)
                                    addProperty("previewArtworkUrl", sc.previewArtworkUrl)
                                    sc.bgColorArgb?.let { addProperty("bgColorArgb", it) }
                                    addProperty("pageUrl", sc.pageUrl)
                                    add("app", PlayAppSummary.fromAppInfo(sc.app).toJson())
                                })
                            }

                            val tilesArr = JsonArray()
                            s.categoryTiles.forEach { t ->
                                tilesArr.add(JsonObject().apply {
                                    addProperty("id", t.id)
                                    addProperty("title", t.title)
                                    addProperty("artworkUrl", t.artworkUrl)
                                    t.bgColorArgb?.let { addProperty("bgColorArgb", it) }
                                    addProperty("pageUrl", t.pageUrl)
                                    addProperty("categoryId", t.categoryId)
                                })
                            }
                            add("categoryTiles", tilesArr)

                            val perksArr = JsonArray()
                            s.perkCards.forEach { p ->
                                perksArr.add(JsonObject().apply {
                                    addProperty("id", p.id)
                                    addProperty("title", p.title)
                                    addProperty("artworkUrl", p.artworkUrl)
                                    p.bgColorArgb?.let { addProperty("bgColorArgb", it) }
                                    addProperty("pageUrl", p.pageUrl)
                                })
                            }
                            add("perkCards", perksArr)
                        })
                    }
                    add("shelves", shelvesArr)

                    snapshot.footer?.let { fo ->
                        add("footer", JsonObject().apply {
                            addProperty("buttonTitle", fo.buttonTitle)
                            addProperty("seeAllUrl", fo.seeAllUrl)
                            val iconsArr = JsonArray()
                            fo.iconUrls.forEach { iconsArr.add(it) }
                            add("iconUrls", iconsArr)
                        })
                    }
                }
                cacheDir.mkdirs()
                val tmp = File(cacheDir, "${target.name}.tmp")
                tmp.writeText(root.toString())
                if (!tmp.renameTo(target)) {
                    target.writeText(root.toString())
                    tmp.delete()
                }
            }.onFailure { Log.w("ArcadeTabSnapshotStore", "Save failed: ${it.message}") }
        }
    }

    fun clearAll() {
        runCatching {
            cacheDir.listFiles { f -> f.name.startsWith("apple_arcade_tab_v") }?.forEach { it.delete() }
        }
    }

    private fun JsonObject.str(key: String): String =
        get(key)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()

    private fun JsonObject.nullableLong(key: String): Long? =
        get(key)?.takeIf { it.isJsonPrimitive }?.asLong
}

private class ArcadeSeeAllSnapshotStore(private val cacheDir: File) {
    private val ioMutex = Mutex()

    private fun fileFor(sf: String, lang: String): File {
        val s = sf.lowercase(Locale.US).replace(Regex("[^a-z0-9_-]"), "")
        val l = lang.lowercase(Locale.US).replace(Regex("[^a-z0-9_-]"), "")
        return File(cacheDir, "apple_arcade_see_all_v3_${s}_${l}.json")
    }

    fun load(storefront: String, langCode: String): ArcadeSeeAllDiskSnapshot? = runCatching {
        val file = fileFor(storefront, langCode)
        if (!file.exists()) return null
        val root = JsonParser.parseString(file.readText()).asJsonObject
        val storedAccountId = root.get("accountId")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
        val currentAccount = GooglePlayAuthManager.activeAccountId.value
        if (currentAccount != null && storedAccountId != currentAccount) {
            return null
        }
        if (currentAccount == null && storedAccountId.isNotEmpty() && GooglePlayAuthManager.accountChangeVersion.value > 0L) {
            return null
        }
        val fetchedAt = root.get("fetchedAtMillis")?.takeIf { it.isJsonPrimitive }?.asLong ?: 0L
        val items = ArrayList<ArcadeMatchedTrailerRecord>()
        root.getAsJsonArray("items")?.forEach { el ->
            val o = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
            val app = o.getAsJsonObject("app")?.let(PlayAppSummary::fromJson)?.toAppInfo() ?: return@forEach
            items += ArcadeMatchedTrailerRecord(
                id = o.str("id"),
                videoUrl = o.str("videoUrl"),
                previewArtworkUrl = o.str("previewArtworkUrl"),
                bgColorArgb = o.nullableLong("bgColorArgb"),
                releaseLabel = o.str("releaseLabel"),
                app = app
            )
        }
        if (items.isEmpty()) return null
        ArcadeSeeAllDiskSnapshot(storefront, langCode, items, fetchedAt)
    }.getOrNull()

    suspend fun save(snapshot: ArcadeSeeAllDiskSnapshot) {
        ioMutex.withLock {
            runCatching {
                val root = JsonObject().apply {
                    addProperty("storefront", snapshot.storefront)
                    addProperty("langCode", snapshot.langCode)
                    addProperty("accountId", GooglePlayAuthManager.activeAccountId.value.orEmpty())
                    addProperty("fetchedAtMillis", snapshot.fetchedAtMillis)
                    val arr = JsonArray()
                    snapshot.items.forEach { tr ->
                        arr.add(JsonObject().apply {
                            addProperty("id", tr.id)
                            addProperty("videoUrl", tr.videoUrl)
                            addProperty("previewArtworkUrl", tr.previewArtworkUrl)
                            tr.bgColorArgb?.let { addProperty("bgColorArgb", it) }
                            addProperty("releaseLabel", tr.releaseLabel)
                            add("app", PlayAppSummary.fromAppInfo(tr.app).toJson())
                        })
                    }
                    add("items", arr)
                }
                cacheDir.mkdirs()
                val target = fileFor(snapshot.storefront, snapshot.langCode)
                val tmp = File(cacheDir, "${target.name}.tmp")
                tmp.writeText(root.toString())
                if (!tmp.renameTo(target)) {
                    target.writeText(root.toString())
                    tmp.delete()
                }
            }.onFailure { Log.w("ArcadeSeeAllSnapshotStore", "Save failed: ${it.message}") }
        }
    }

    fun clearAll() {
        runCatching {
            cacheDir.listFiles { f -> f.name.startsWith("apple_arcade_see_all_v") }?.forEach { it.delete() }
        }
    }

    private fun JsonObject.str(key: String): String =
        get(key)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()

    private fun JsonObject.nullableLong(key: String): Long? =
        get(key)?.takeIf { it.isJsonPrimitive }?.asLong
}
