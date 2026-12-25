package com.ios27.appstore.data.repository

import android.content.Context
import android.content.SharedPreferences
import android.graphics.BitmapFactory
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.ios27.appstore.R
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.ImmutableList
import com.ios27.appstore.data.model.InstallState
import com.ios27.appstore.data.model.cleanDisplayName
import com.ios27.appstore.data.model.emptyImmutableList
import com.ios27.appstore.data.model.formatAppCategoryLabel
import com.ios27.appstore.data.model.formatGameGenreLabel
import com.ios27.appstore.data.model.isGameOnly
import com.ios27.appstore.data.model.rawPlayImageUrl
import com.ios27.appstore.data.model.samePlayAsset
import com.ios27.appstore.data.model.toImmutableList
import com.ios27.appstore.data.model.upgradePlayImageUrl
import com.ios27.appstore.data.remote.NetworkModule
import com.ios27.appstore.data.remote.play.GooglePlayAuthManager
import com.ios27.appstore.data.remote.play.PlayAutocompleteSource
import com.ios27.appstore.data.settings.AppLanguageManager
import com.ios27.appstore.data.settings.CurrencyRepository
import com.ios27.appstore.data.settings.PriceFormatter
import com.ios27.appstore.data.settings.RegionManager
import com.ios27.appstore.ui.screens.SearchBrowseTile
import com.ios27.appstore.ui.screens.SearchBrowseTileKind
import com.ios27.appstore.ui.screens.SearchResultItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Data coordinator for the Search tab:
 * - Curated 12 live Suggested Play apps + games (4 pages × 3 rows)
 * - 20 Browse tiles with resolved dual-icon collection thumbnails
 * - Live EN + AR autocomplete via [PlayAutocompleteSource] + Play search fallback
 * - Persistent MRU recent searches (max 8 in `SharedPreferences("search_recent_v1")`)
 * - Rich search hydration (`fetchMetadataBatch` + cached natural screenshot orientation)
 */
class SearchRepository(
    context: Context,
    private val repository: AppRepository,
    private val httpClient: OkHttpClient = NetworkModule.fastOkHttpClient
) {

    private val appContext = context.applicationContext
    private val recentStore = RecentSearchStore(
        appContext.getSharedPreferences(RECENT_PREFS_NAME, Context.MODE_PRIVATE)
    )

    private data class CachedSuggested(
        val apps: List<AppInfo>,
        val cachedAtMs: Long = System.currentTimeMillis()
    )

    private data class CachedHydrated(
        val app: AppInfo,
        val cachedAtMs: Long = System.currentTimeMillis()
    )

    @Volatile
    private var suggestedCache: CachedSuggested? = null
    private val hydratedAppCache = ConcurrentHashMap<String, CachedHydrated>()
    private val tileIconCache = ConcurrentHashMap<String, ImmutableList<String>>()
    private val orientationCache = ConcurrentHashMap<String, Boolean>()

    @Volatile
    private var lastPricingContextKey: String = currentPricingContextKey()

    private fun currentPricingContextKey(): String =
        "${GooglePlayAuthManager.activeAccountId.value.orEmpty()}:${RegionManager.accountCountryCode.value}:${RegionManager.effectiveCountryCode()}:${AppLanguageManager.effectiveLanguageKey()}"

    private fun ensurePricingContextCurrent() {
        val current = currentPricingContextKey()
        if (current != lastPricingContextKey) {
            lastPricingContextKey = current
            invalidateCaches()
        }
    }

    private fun isFresh(cachedAtMs: Long): Boolean =
        System.currentTimeMillis() - cachedAtMs < CACHE_TTL_MS

    fun getCachedSuggestedApps(): List<AppInfo>? {
        ensurePricingContextCurrent()
        return suggestedCache?.takeIf { isFresh(it.cachedAtMs) && it.apps.isNotEmpty() }?.apps
    }

    fun invalidateCaches() {
        suggestedCache = null
        hydratedAppCache.clear()
        tileIconCache.clear()
        runCatching { File(appContext.filesDir, SUGGESTED_SNAPSHOT_FILE).delete() }
    }

    suspend fun loadSuggestedDiskSnapshot(): List<AppInfo>? = withContext(Dispatchers.IO) {
        ensurePricingContextCurrent()
        val file = File(appContext.filesDir, SUGGESTED_SNAPSHOT_FILE)
        if (!file.exists() || !file.isFile) return@withContext null
        val snapshot = runCatching {
            val raw = file.readText(Charsets.UTF_8)
            if (raw.isBlank()) return@runCatching null
            val root = JsonParser.parseString(raw).asJsonObject
            val savedAtMs = root.get("savedAtMs")?.takeIf { it.isJsonPrimitive }?.asLong ?: 0L
            if (savedAtMs <= 0L || !isFresh(savedAtMs)) return@runCatching null
            val storedRegion = root.get("effectiveRegion")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
            if (!storedRegion.equals(RegionManager.effectiveCountryCode(), ignoreCase = true)) {
                return@runCatching null
            }
            val storedLanguage = root.get("effectiveLanguage")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
            if (!storedLanguage.equals(AppLanguageManager.effectiveLanguageKey(), ignoreCase = true)) {
                return@runCatching null
            }
            val storedAccountId = root.get("accountId")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
            val currentAccount = GooglePlayAuthManager.activeAccountId.value
            if (currentAccount != null && storedAccountId != currentAccount) {
                return@runCatching null
            }
            if (currentAccount == null && storedAccountId.isNotEmpty() && GooglePlayAuthManager.accountChangeVersion.value > 0L) {
                return@runCatching null
            }
            val apps = root.getAsJsonArray("suggestedApps")?.mapNotNull(::parseStoredAppInfo).orEmpty()
            if (apps.isEmpty()) return@runCatching null

            val tileIconsObj = root.getAsJsonObject("tileIcons")
            val iconsMap = LinkedHashMap<String, ImmutableList<String>>()
            tileIconsObj?.entrySet()?.forEach { (tileId, elem) ->
                if (elem.isJsonArray) {
                    val urls = elem.asJsonArray.mapNotNull { urlEl ->
                        urlEl.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.isNotBlank() }
                    }.distinct()
                    if (urls.isNotEmpty()) {
                        iconsMap[tileId] = urls.toImmutableList()
                    }
                }
            }
            Triple(savedAtMs, apps, iconsMap)
        }.getOrNull() ?: return@withContext null

        val (savedAtMs, apps, iconsMap) = snapshot
        suggestedCache = CachedSuggested(apps = apps, cachedAtMs = savedAtMs)
        apps.forEach { hydratedAppCache[it.packageName] = CachedHydrated(it, savedAtMs) }
        iconsMap.forEach { (tileId, urls) -> tileIconCache[tileId] = urls }
        apps
    }

    private fun saveSuggestedDiskSnapshot(apps: List<AppInfo>) {
        if (apps.isEmpty()) return
        runCatching {
            val dir = appContext.filesDir
            dir.mkdirs()
            val root = JsonObject().apply {
                addProperty("savedAtMs", System.currentTimeMillis())
                addProperty("effectiveRegion", RegionManager.effectiveCountryCode())
                addProperty("effectiveLanguage", AppLanguageManager.effectiveLanguageKey())
                addProperty("accountId", GooglePlayAuthManager.activeAccountId.value.orEmpty())
                add("suggestedApps", JsonArray().apply {
                    apps.forEach { add(serializeStoredAppInfo(it)) }
                })
                add("tileIcons", JsonObject().apply {
                    tileIconCache.forEach { (tileId, urls) ->
                        if (urls.isNotEmpty()) {
                            add(tileId, JsonArray().apply { urls.forEach(::add) })
                        }
                    }
                })
            }
            val target = File(dir, SUGGESTED_SNAPSHOT_FILE)
            val tmp = File(dir, "$SUGGESTED_SNAPSHOT_FILE.tmp")
            tmp.writeText(NetworkModule.gson.toJson(root), Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }
    }

    fun getRecentSearches(): List<String> = recentStore.read()

    fun addRecentSearch(term: String): List<String> = recentStore.add(term)

    fun clearRecentSearches(): List<String> = recentStore.clear()

    fun buildBaseBrowseTiles(): List<SearchBrowseTile> = BASE_BROWSE_TILES.map { tile ->
        val cachedIcons = tileIconCache[tile.id]
        if (cachedIcons != null && cachedIcons.isNotEmpty()) {
            tile.copy(collectionIconUrls = cachedIcons)
        } else {
            tile
        }
    }

    suspend fun loadSuggestedApps(forceRefresh: Boolean = false): List<AppInfo> {
        if (!forceRefresh) {
            getCachedSuggestedApps()?.let { return it }
        }
        val batch = fetchBatchHydrated(SUGGESTED_SEED_PACKAGES)
        val ordered = ArrayList<AppInfo>(SUGGESTED_COUNT)
        val seen = HashSet<String>(SUGGESTED_COUNT * 2)
        for (pkg in SUGGESTED_SEED_PACKAGES) {
            val app = batch[pkg] ?: continue
            if (seen.add(app.packageName)) {
                ordered += app
            }
        }

        if (ordered.size < SUGGESTED_COUNT) {
            val (topApps, topGames) = withContext(Dispatchers.IO) {
                coroutineScope {
                    val appsD = async { runCatching { repository.browseFeed("top_free").apps }.getOrDefault(emptyList()) }
                    val gamesD = async { runCatching { repository.browseFeed("top_free_games").apps }.getOrDefault(emptyList()) }
                    appsD.await() to gamesD.await()
                }
            }
            val maxLen = maxOf(topApps.size, topGames.size)
            for (i in 0 until maxLen) {
                if (ordered.size >= SUGGESTED_COUNT) break
                topApps.getOrNull(i)?.let { candidate ->
                    if (!candidate.iconUrl.isNullOrBlank() && seen.add(candidate.packageName)) {
                        ordered += candidate
                    }
                }
                if (ordered.size >= SUGGESTED_COUNT) break
                topGames.getOrNull(i)?.let { candidate ->
                    if (!candidate.iconUrl.isNullOrBlank() && seen.add(candidate.packageName)) {
                        ordered += candidate
                    }
                }
            }
        }

        val finalItems = ordered.take(SUGGESTED_COUNT)
        if (finalItems.isNotEmpty()) {
            suggestedCache = CachedSuggested(finalItems)
            withContext(Dispatchers.IO) {
                saveSuggestedDiskSnapshot(finalItems)
            }
        }
        return finalItems
    }

    suspend fun resolveBrowseTileIcons(tiles: List<SearchBrowseTile>): List<SearchBrowseTile> {
        val collectionTiles = tiles.filter { it.kind == SearchBrowseTileKind.COLLECTION_DUAL_ICON }
        if (collectionTiles.isEmpty()) return tiles

        val unresolvedTiles = collectionTiles.filter { tile ->
            tileIconCache[tile.id].isNullOrEmpty() && tile.collectionIconUrls.size < 2
        }
        if (unresolvedTiles.isNotEmpty()) {
            // Hydrate the first 2 seeds of each unresolved collection tile in one bounded batch.
            val primarySeeds = unresolvedTiles
                .flatMap { it.collectionSeedPackages.take(2) }
                .distinct()
            val primaryBatch = fetchBatchHydrated(primarySeeds)

            val secondarySeeds = ArrayList<String>()
            for (tile in unresolvedTiles) {
                val primaryHits = tile.collectionSeedPackages.take(2)
                    .mapNotNull { pkg -> primaryBatch[pkg]?.iconUrl?.takeIf { it.isNotBlank() } }
                if (primaryHits.size < 2) {
                    secondarySeeds += tile.collectionSeedPackages.drop(2)
                }
            }
            val secondaryBatch = if (secondarySeeds.isNotEmpty()) {
                fetchBatchHydrated(secondarySeeds.distinct())
            } else {
                emptyMap()
            }
            val combinedBatch = primaryBatch + secondaryBatch

            val gate = Semaphore(4)
            withContext(Dispatchers.IO) {
                coroutineScope {
                    unresolvedTiles.map { tile ->
                        async {
                            val iconUrls = ArrayList<String>(2)
                            val seenUrls = HashSet<String>(4)
                            for (pkg in tile.collectionSeedPackages) {
                                if (iconUrls.size >= 2) break
                                val raw = combinedBatch[pkg]?.iconUrl?.takeIf { it.isNotBlank() } ?: continue
                                val upgraded = upgradePlayImageUrl(raw, 256)
                                if (seenUrls.add(rawPlayImageUrl(upgraded))) {
                                    iconUrls += upgraded
                                }
                            }
                            if (iconUrls.size < 2 && tile.collectionQuery.isNotBlank()) {
                                val fallbackHits = gate.withPermit {
                                    runCatching { searchDirect(tile.collectionQuery, limit = 6) }
                                        .getOrDefault(emptyList())
                                }
                                for (app in fallbackHits) {
                                    if (iconUrls.size >= 2) break
                                    val raw = app.iconUrl?.takeIf { it.isNotBlank() } ?: continue
                                    val upgraded = upgradePlayImageUrl(raw, 256)
                                    if (seenUrls.add(rawPlayImageUrl(upgraded))) {
                                        iconUrls += upgraded
                                    }
                                }
                            }
                            if (iconUrls.isNotEmpty()) {
                                tileIconCache[tile.id] = iconUrls.toImmutableList()
                            }
                        }
                    }.awaitAll()
                }
                suggestedCache?.apps?.takeIf { it.isNotEmpty() }?.let { cachedSuggested ->
                    saveSuggestedDiskSnapshot(cachedSuggested)
                }
            }
        }

        return tiles.map { tile ->
            val cached = tileIconCache[tile.id]
            if (cached != null && cached.isNotEmpty()) {
                tile.copy(collectionIconUrls = cached)
            } else {
                tile
            }
        }
    }

    suspend fun fetchAutocompleteSuggestions(query: String, limit: Int = 10): List<String> {
        val trimmed = query.trim()
        if (trimmed.isEmpty() || limit <= 0) return emptyList()

        val live = PlayAutocompleteSource.fetchSuggestions(trimmed, limit)
        if (live.isNotEmpty()) return live.take(limit)

        val fallbackApps = runCatching { searchDirect(trimmed, limit) }.getOrDefault(emptyList())
        if (fallbackApps.isEmpty()) return emptyList()

        val out = ArrayList<String>(limit)
        val seen = HashSet<String>(limit * 2)
        for (app in fallbackApps) {
            if (out.size >= limit) break
            val title = cleanDisplayName(app.name).ifBlank { app.name }.trim()
            if (title.isNotEmpty() && seen.add(title.lowercase(Locale.ROOT))) {
                out += title
            }
        }
        return out
    }

    data class PagedSearchResults(
        val items: List<SearchResultItem>,
        val nextPageToken: String?
    )

    /**
     * Fast Phase 1 search: executes a single [searchDirect] query and maps cards immediately
     * using already-cached metadata and zero-I/O URL/memory orientation checks.
     */
    suspend fun searchPrimary(query: String, limit: Int = 20): List<SearchResultItem> {
        val trimmed = query.trim()
        if (trimmed.isEmpty() || limit <= 0) return emptyList()

        val baseApps = searchDirect(trimmed, limit)
        if (baseApps.isEmpty()) return emptyList()

        return mapAppsToSearchResultItems(baseApps)
    }

    /**
     * Paginated Google Play search using [AppRepository.searchLive] (`nextPageToken`),
     * falling back to [AppRepository.search] on page 0 if live search returns empty.
     */
    suspend fun searchPrimaryPaged(
        query: String,
        pageToken: String? = null,
        limit: Int = 30
    ): PagedSearchResults {
        val trimmed = query.trim()
        if (trimmed.isEmpty() || limit <= 0) return PagedSearchResults(emptyList(), null)

        val livePage = runCatching { repository.searchLive(trimmed, pageToken) }
            .getOrElse {
                if (it is CancellationException) throw it
                null
            }

        val rawApps: List<AppInfo>
        val nextToken: String?
        if (livePage != null && livePage.apps.isNotEmpty()) {
            rawApps = livePage.apps
            nextToken = livePage.nextPageToken?.takeIf { it.isNotBlank() }
        } else if (pageToken == null) {
            rawApps = runCatching { repository.search(trimmed) }
                .getOrElse {
                    if (it is CancellationException) throw it
                    emptyList()
                }
            nextToken = null
        } else {
            return PagedSearchResults(emptyList(), null)
        }

        val cleanedSeq = rawApps.asSequence()
            .filter { it.packageName.isNotBlank() }
            .distinctBy { it.packageName }
        val cleaned = if (nextToken != null) {
            cleanedSeq.toList()
        } else {
            cleanedSeq.take(limit).toList()
        }
        if (cleaned.isEmpty()) return PagedSearchResults(emptyList(), nextToken)

        return PagedSearchResults(
            items = mapAppsToSearchResultItems(cleaned),
            nextPageToken = nextToken
        )
    }

    private suspend fun mapAppsToSearchResultItems(baseApps: List<AppInfo>): List<SearchResultItem> =
        withContext(Dispatchers.Default) {
            baseApps.map { base ->
                val cachedRich = hydratedAppCache[base.packageName]?.takeIf { isFresh(it.cachedAtMs) }?.app
                    ?: repository.peekCachedApp(base.packageName)
                val mergedRaw = if (
                    cachedRich != null &&
                    (isRichApp(cachedRich) || cachedRich.screenshots.size > base.screenshots.size)
                ) {
                    mergeSearchApp(base, cachedRich)
                } else {
                    base
                }
                val resolvedIcon = mergedRaw.iconUrl?.takeIf { it.isNotBlank() }
                    ?: cachedRich?.iconUrl?.takeIf { it.isNotBlank() }
                    ?: base.iconUrl?.takeIf { it.isNotBlank() }
                val normalizedIcon = resolvedIcon?.let { upgradePlayImageUrl(it, 256) }
                val merged = if (normalizedIcon != mergedRaw.iconUrl) {
                    mergedRaw.copy(iconUrl = normalizedIcon)
                } else {
                    mergedRaw
                }
                val isLand = resolveCachedLandscape(merged) ?: false
                buildSearchResultItem(app = merged, isLandscape = isLand)
            }
        }

    /**
     * Async Phase 2 enrichment: hydrates and probes screenshot orientation for the top visible
     * search results (`take(8)`) in chunks of 4 without blocking initial results render.
     */
    fun enrichSearchResults(
        query: String,
        initialItems: List<SearchResultItem>
    ): Flow<List<SearchResultItem>> = flow {
        val trimmed = query.trim()
        if (trimmed.isEmpty() || initialItems.isEmpty()) return@flow

        val working = initialItems.toMutableList()
        val topCount = minOf(8, working.size)
        val orientationGate = Semaphore(3)

        for (chunkStart in 0 until topCount step 4) {
            val chunkEnd = minOf(chunkStart + 4, topCount)
            val indices = (chunkStart until chunkEnd).toList()

            val playIndices = indices.filter {
                working[it].app.source.equals("play", ignoreCase = true)
            }
            if (playIndices.isEmpty()) continue

            val needMetaPkgs = playIndices
                .map { working[it].app }
                .filter { !isRichApp(it) || it.screenshots.size < 2 }
                .map { it.packageName }
                .distinct()

            val hydratedMap = if (needMetaPkgs.isNotEmpty()) {
                try {
                    fetchBatchHydrated(needMetaPkgs)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    emptyMap()
                }
            } else {
                emptyMap()
            }

            val mergedChunkApps = ArrayList<Pair<Int, AppInfo>>(playIndices.size)
            for (idx in playIndices) {
                val currentApp = working[idx].app
                val rich = hydratedMap[currentApp.packageName]
                val merged = if (rich != null) mergeSearchApp(currentApp, rich) else currentApp
                mergedChunkApps += idx to merged
            }

            val orientationUpdates = withContext(Dispatchers.IO) {
                coroutineScope {
                    mergedChunkApps.map { (idx, app) ->
                        async {
                            val cached = resolveCachedLandscape(app)
                            if (cached != null) {
                                idx to cached
                            } else {
                                val upgradedFirst = extractUpgradedScreenshots(app).firstOrNull()
                                val probed = if (upgradedFirst != null) {
                                    orientationGate.withPermit {
                                        withTimeoutOrNull(1_500L) {
                                            detectScreenshotIsLandscape(upgradedFirst)
                                        }
                                    } ?: false
                                } else {
                                    false
                                }
                                idx to probed
                            }
                        }
                    }.awaitAll().toMap()
                }
            }

            var changed = false
            for ((idx, mergedApp) in mergedChunkApps) {
                val isLand = orientationUpdates[idx] ?: false
                val updatedItem = withContext(Dispatchers.Default) {
                    buildSearchResultItem(app = mergedApp, isLandscape = isLand)
                }
                if (updatedItem != working[idx]) {
                    working[idx] = updatedItem
                    changed = true
                }
            }

            if (changed) {
                emit(working.toList())
            }
        }
    }

    private fun resolveCachedLandscape(app: AppInfo): Boolean? {
        val rawFirst = app.screenshots
            .firstOrNull { it.isNotBlank() && !samePlayAsset(it, app.iconUrl) }
            ?: return false
        val upgradedFirst = extractUpgradedScreenshots(app).firstOrNull() ?: return false
        val cacheKey = rawPlayImageUrl(upgradedFirst)
        orientationCache[cacheKey]?.let { return it }
        parseDimensionsFromPlayUrl(rawFirst)?.let { (w, h) ->
            val isLand = w > h
            orientationCache[cacheKey] = isLand
            return isLand
        }
        return null
    }

    suspend fun searchRich(query: String, limit: Int = 20): List<SearchResultItem> {
        val trimmed = query.trim()
        if (trimmed.isEmpty() || limit <= 0) return emptyList()

        val baseApps = searchDirect(trimmed, limit)
        if (baseApps.isEmpty()) return emptyList()

        val topSlice = baseApps.take(HYDRATE_TOP_COUNT)
        val hydratedTop = fetchBatchHydrated(topSlice.map { it.packageName })

        val mergedApps = withContext(Dispatchers.Default) {
            baseApps.map { base ->
                val rich = hydratedTop[base.packageName]
                if (rich != null) mergeSearchApp(base, rich) else base
            }
        }

        val orientationGate = Semaphore(6)
        val landscapeFlags = withContext(Dispatchers.IO) {
            coroutineScope {
                mergedApps.map { app ->
                    async {
                        val rawFirst = app.screenshots
                            .firstOrNull { it.isNotBlank() && !samePlayAsset(it, app.iconUrl) }
                        val upgradedFirst = extractUpgradedScreenshots(app).firstOrNull()
                        if (rawFirst == null || upgradedFirst == null) {
                            app.packageName to false
                        } else {
                            val fromRawUrl = parseDimensionsFromPlayUrl(rawFirst)?.let { (w, h) ->
                                (w > h).also { orientationCache[rawPlayImageUrl(upgradedFirst)] = it }
                            }
                            val isLand = fromRawUrl ?: orientationGate.withPermit {
                                detectScreenshotIsLandscape(upgradedFirst)
                            }
                            app.packageName to isLand
                        }
                    }
                }.awaitAll().toMap()
            }
        }

        return withContext(Dispatchers.Default) {
            mergedApps.map { app ->
                buildSearchResultItem(
                    app = app,
                    isLandscape = landscapeFlags[app.packageName] == true
                )
            }
        }
    }

    suspend fun loadBrowseTileApps(tile: SearchBrowseTile): List<AppInfo> = withContext(Dispatchers.IO) {
        val feedApps = try {
            repository.browseFeed(tile.feedKey).apps
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            emptyList()
        }

        if (tile.isRankedChart) {
            return@withContext feedApps.distinctBy { it.packageName }
        }

        if (tile.kind == SearchBrowseTileKind.COLLECTION_DUAL_ICON &&
            tile.feedKey.startsWith("search:", ignoreCase = true) &&
            tile.collectionSeedPackages.isNotEmpty()
        ) {
            val seedMap = fetchBatchHydrated(tile.collectionSeedPackages)
            val orderedSeeds = tile.collectionSeedPackages.mapNotNull { seedMap[it] }
            val combined = (orderedSeeds + feedApps)
                .filter { it.packageName.isNotBlank() }
                .distinctBy { it.packageName }
            if (combined.isNotEmpty()) return@withContext combined
        }

        if (feedApps.isNotEmpty()) {
            return@withContext feedApps.distinctBy { it.packageName }
        }

        if (tile.collectionSeedPackages.isNotEmpty()) {
            val seedMap = fetchBatchHydrated(tile.collectionSeedPackages)
            val seeded = tile.collectionSeedPackages.mapNotNull { seedMap[it] }
            if (seeded.isNotEmpty()) return@withContext seeded
        }

        if (tile.collectionQuery.isNotBlank()) {
            return@withContext searchDirect(tile.collectionQuery, limit = 20)
        }

        emptyList()
    }

    private suspend fun searchDirect(query: String, limit: Int): List<AppInfo> {
        val playRepo = repository as? PlayAppRepository
        if (playRepo != null) {
            return playRepo.searchPlayDirect(query, limit)
        }
        val live = runCatching { repository.searchLive(query).apps }.getOrDefault(emptyList())
        val raw = if (live.isNotEmpty()) live else runCatching { repository.search(query) }.getOrDefault(emptyList())
        return raw.asSequence()
            .filter { it.packageName.isNotBlank() }
            .distinctBy { it.packageName }
            .take(limit)
            .toList()
    }

    private suspend fun fetchBatchHydrated(packageNames: List<String>): Map<String, AppInfo> {
        ensurePricingContextCurrent()
        val distinct = packageNames.asSequence()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .toList()
        if (distinct.isEmpty()) return emptyMap()

        val result = LinkedHashMap<String, AppInfo>(distinct.size)
        val missing = ArrayList<String>(distinct.size)
        for (pkg in distinct) {
            val cached = hydratedAppCache[pkg]?.takeIf { isFresh(it.cachedAtMs) }?.app
            if (cached != null && isRichApp(cached)) {
                result[pkg] = cached
            } else {
                missing += pkg
            }
        }
        if (missing.isEmpty()) return result

        val playRepo = repository as? PlayAppRepository
        val fetched: Map<String, AppInfo> = if (playRepo != null) {
            try {
                playRepo.fetchMetadataBatch(missing)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                emptyMap()
            }
        } else {
            val gate = Semaphore(4)
            coroutineScope {
                missing.map { pkg ->
                    async(Dispatchers.IO) {
                        val app = gate.withPermit {
                            runCatching { repository.getApp(pkg) }.getOrNull()
                        }
                        pkg to app
                    }
                }.awaitAll().mapNotNull { (pkg, app) -> app?.let { pkg to it } }.toMap()
            }
        }

        fetched.forEach { (pkg, rawApp) ->
            val normalizedIcon = rawApp.iconUrl?.takeIf { it.isNotBlank() }?.let { upgradePlayImageUrl(it, 256) }
            val app = if (normalizedIcon != rawApp.iconUrl) rawApp.copy(iconUrl = normalizedIcon) else rawApp
            hydratedAppCache[pkg] = CachedHydrated(app)
            result[pkg] = app
        }
        return result
    }

    private fun isRichApp(app: AppInfo): Boolean =
        app.developer.isNotBlank() &&
            app.category.isNotBlank() &&
            app.screenshots.isNotEmpty()

    private fun mergeSearchApp(base: AppInfo, rich: AppInfo): AppInfo = rich.copy(
        chartRank = if (rich.chartRank > 0) rich.chartRank else base.chartRank,
        apkUrl = rich.apkUrl ?: base.apkUrl,
        sizeBytes = if (rich.sizeBytes > 0L) rich.sizeBytes else base.sizeBytes,
        updatedAt = if (rich.updatedAt > 0L) rich.updatedAt else base.updatedAt,
        downloadCount = if (rich.downloadCount > 0L) rich.downloadCount else base.downloadCount,
        ageRating = rich.ageRating.ifBlank { base.ageRating },
        containsAds = rich.containsAds ?: base.containsAds,
        offersIap = rich.offersIap ?: base.offersIap,
        versionCode = if (rich.versionCode > 0L) rich.versionCode else base.versionCode,
        versionName = rich.versionName.ifBlank { base.versionName },
        rawPriceMicros = if (rich.rawPriceMicros > 0L || rich.rawCurrencyCode != null) rich.rawPriceMicros
        else if (rich.formattedPrice == base.formattedPrice) base.rawPriceMicros else 0L,
        rawCurrencyCode = rich.rawCurrencyCode
            ?: if (rich.formattedPrice == base.formattedPrice) base.rawCurrencyCode else null,
        rawOriginalPriceMicros = rich.rawOriginalPriceMicros
            ?: if (rich.formattedPrice == base.formattedPrice) base.rawOriginalPriceMicros else null
    )

    /**
     * Batch-hydrates up to 30 Play search items that are missing real `sizeBytes`,
     * `downloadCount`, `containsAds`, or `offersIap` so advanced filters and sorting
     * evaluate authentic Play metadata without blocking UI.
     */
    suspend fun hydrateItemsForFiltering(
        items: List<SearchResultItem>
    ): Map<String, SearchResultItem> = withContext(Dispatchers.IO) {
        val candidates = items.asSequence()
            .filter { item ->
                item.app.source.equals("play", ignoreCase = true) &&
                    item.app.packageName.isNotBlank() &&
                    (
                        item.app.sizeBytes <= 0L ||
                            item.app.downloadCount <= 0L ||
                            item.app.containsAds == null ||
                            item.app.offersIap == null
                        )
            }
            .distinctBy { it.app.packageName }
            .take(30)
            .toList()
        if (candidates.isEmpty()) return@withContext emptyMap()

        val hydrated = fetchBatchHydrated(candidates.map { it.app.packageName })
        if (hydrated.isEmpty()) return@withContext emptyMap()

        val out = LinkedHashMap<String, SearchResultItem>(candidates.size)
        for (item in candidates) {
            val rich = hydrated[item.app.packageName] ?: continue
            val merged = mergeSearchApp(item.app, rich)
            out[item.app.packageName] = item.copy(app = merged)
        }
        out
    }

    internal suspend fun detectScreenshotIsLandscape(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return false
        val cacheKey = rawPlayImageUrl(trimmed)
        orientationCache[cacheKey]?.let { return it }

        parseDimensionsFromPlayUrl(trimmed)?.let { (w, h) ->
            val isLand = w > h
            orientationCache[cacheKey] = isLand
            return isLand
        }

        val bytes = try {
            fetchImageHeaderBytes(trimmed)
                ?: cacheKey.takeIf { it != trimmed }?.let { fetchImageHeaderBytes(it) }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        } ?: return false

        val dims = parseImageHeaderDimensions(bytes) ?: decodeDimensionsFallback(bytes) ?: return false
        val (w, h) = dims
        if (w <= 0 || h <= 0) return false
        val isLand = w > h
        orientationCache[cacheKey] = isLand
        return isLand
    }

    private suspend fun fetchImageHeaderBytes(url: String): ByteArray? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("Range", "bytes=0-$HEADER_PROBE_END_BYTE")
            .get()
            .build()
        suspendCancellableCoroutine { cont ->
            val call = httpClient.newCall(request)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use { resp ->
                        if (!resp.isSuccessful) {
                            if (cont.isActive) cont.resume(null)
                            return
                        }
                        val bytes = runCatching {
                            resp.body.byteStream().use { stream ->
                                val buffer = ByteArray(HEADER_PROBE_MAX_BYTES)
                                var total = 0
                                while (total < buffer.size) {
                                    val read = stream.read(buffer, total, buffer.size - total)
                                    if (read <= 0) break
                                    total += read
                                }
                                buffer.copyOf(total)
                            }
                        }.getOrNull()
                        if (cont.isActive) cont.resume(bytes)
                    }
                }
            })
        }
    }

    private fun decodeDimensionsFallback(bytes: ByteArray): Pair<Int, Int>? = runCatching {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        if (opts.outWidth > 0 && opts.outHeight > 0) opts.outWidth to opts.outHeight else null
    }.getOrNull()

    /**
     * Persistent MRU store backed by `SharedPreferences("search_recent_v1")`, keeping up to 8 terms.
     */
    internal class RecentSearchStore(private val prefs: SharedPreferences) {
        fun read(): List<String> {
            val raw = prefs.getString(RECENT_LIST_KEY, null)?.trim().orEmpty()
            if (raw.isEmpty()) return emptyList()
            val arr = runCatching { JsonParser.parseString(raw) }
                .getOrNull()
                ?.takeIf { it.isJsonArray }
                ?.asJsonArray
                ?: return emptyList()
            val out = ArrayList<String>(MAX_RECENT_SEARCHES)
            val seen = HashSet<String>(MAX_RECENT_SEARCHES * 2)
            for (i in 0 until arr.size()) {
                if (out.size >= MAX_RECENT_SEARCHES) break
                val el = arr[i]
                if (!el.isJsonPrimitive || !el.asJsonPrimitive.isString) continue
                val term = el.asString.trim()
                if (term.isNotEmpty() && seen.add(term.lowercase(Locale.ROOT))) {
                    out += term
                }
            }
            return out
        }

        fun add(term: String): List<String> {
            val clean = term.trim()
            if (clean.isEmpty()) return read()
            val current = read()
            val updated = ArrayList<String>(MAX_RECENT_SEARCHES)
            updated += clean
            for (existing in current) {
                if (updated.size >= MAX_RECENT_SEARCHES) break
                if (!existing.equals(clean, ignoreCase = true)) {
                    updated += existing
                }
            }
            write(updated)
            return updated
        }

        fun clear(): List<String> {
            prefs.edit().remove(RECENT_LIST_KEY).apply()
            return emptyList()
        }

        private fun write(items: List<String>) {
            val json = NetworkModule.gson.toJson(items)
            prefs.edit().putString(RECENT_LIST_KEY, json).apply()
        }
    }

    companion object {
        const val RECENT_PREFS_NAME = "search_recent_v1"
        private const val RECENT_LIST_KEY = "recent_queries"
        const val MAX_RECENT_SEARCHES = 8

        private const val CACHE_TTL_MS = 6L * 60L * 60L * 1000L
        private const val SUGGESTED_COUNT = 12
        private const val HYDRATE_TOP_COUNT = 12
        private const val BATCH_HYDRATION_CHUNK = 4
        private const val HEADER_PROBE_END_BYTE = 32_767
        private const val HEADER_PROBE_MAX_BYTES = 32_768

        val SUGGESTED_SEED_PACKAGES: List<String> = listOf(
            "com.whatsapp",
            "com.roblox.client",
            "com.mojang.minecraftpe",
            "com.nianticlabs.pokemongo",
            "com.duolingo",
            "com.spotify.music",
            "com.scopely.monopolygo",
            "com.openai.chatgpt",
            "com.supercell.brawlstars",
            "com.zhiliaoapp.musically",
            "com.canva.editor",
            "com.supercell.clashroyale"
        )

        private val BASE_BROWSE_TILES: List<SearchBrowseTile> = listOf(
            SearchBrowseTile(
                id = "top_free_apps",
                title = "Top Free Apps",
                feedKey = "top_free",
                kind = SearchBrowseTileKind.ICON_3D,
                icon3dRes = R.drawable.search_cat_25d_top_free_apps,
                gradientStartArgb = 0xFF38BDF8L,
                gradientEndArgb = 0xFF0284C7L,
                isRankedChart = true
            ),
            SearchBrowseTile(
                id = "top_free_games",
                title = "Top Free Games",
                feedKey = "top_free_games",
                kind = SearchBrowseTileKind.ICON_3D,
                icon3dRes = R.drawable.search_cat_25d_top_free_games,
                gradientStartArgb = 0xFF6366F1L,
                gradientEndArgb = 0xFF4338CAL,
                isRankedChart = true
            ),
            SearchBrowseTile(
                id = "top_paid_apps",
                title = "Top Paid Apps",
                feedKey = "top_paid",
                kind = SearchBrowseTileKind.ICON_3D,
                icon3dRes = R.drawable.search_cat_25d_top_paid_apps,
                gradientStartArgb = 0xFF2DD4BFL,
                gradientEndArgb = 0xFF0F766EL,
                isRankedChart = true
            ),
            SearchBrowseTile(
                id = "top_paid_games",
                title = "Top Paid Games",
                feedKey = "top_paid_games",
                kind = SearchBrowseTileKind.ICON_3D,
                icon3dRes = R.drawable.search_cat_25d_top_paid_games,
                gradientStartArgb = 0xFFFB7185L,
                gradientEndArgb = 0xFFE11D48L,
                isRankedChart = true
            ),
            SearchBrowseTile(
                id = "media_readers",
                title = "Media Readers",
                feedKey = "search:ebook pdf comic reader",
                kind = SearchBrowseTileKind.COLLECTION_DUAL_ICON,
                collectionQuery = "ebook pdf comic reader",
                collectionSeedPackages = listOf(
                    "com.amazon.kindle",
                    "com.adobe.reader",
                    "com.google.android.apps.books",
                    "com.flyersoft.moonreader"
                ).toImmutableList(),
                gradientStartArgb = 0xFFD97706L,
                gradientEndArgb = 0xFF92400EL
            ),
            SearchBrowseTile(
                id = "productivity",
                title = "Productivity",
                feedKey = "category:APPLICATION:Productivity",
                kind = SearchBrowseTileKind.ICON_3D,
                icon3dRes = R.drawable.apps_cat_25d_productivity,
                gradientStartArgb = 0xFF60A5FAL,
                gradientEndArgb = 0xFF2563EBL
            ),
            SearchBrowseTile(
                id = "photo_video",
                title = "Photo & Video",
                feedKey = "category:APPLICATION:Photo & Video",
                kind = SearchBrowseTileKind.ICON_3D,
                icon3dRes = R.drawable.apps_cat_25d_photo_video,
                gradientStartArgb = 0xFFFBBF24L,
                gradientEndArgb = 0xFFEA580CL
            ),
            SearchBrowseTile(
                id = "white_noise",
                title = "White Noise",
                feedKey = "search:white noise sleep sounds",
                kind = SearchBrowseTileKind.COLLECTION_DUAL_ICON,
                collectionQuery = "white noise sleep sounds",
                collectionSeedPackages = listOf(
                    "com.calm.android",
                    "com.tmsoft.whitenoise.full",
                    "com.sleepo.relax",
                    "com.getsomeheadspace.android"
                ).toImmutableList(),
                gradientStartArgb = 0xFF475569L,
                gradientEndArgb = 0xFF1E293BL
            ),
            SearchBrowseTile(
                id = "education",
                title = "Education",
                feedKey = "category:APPLICATION:Education",
                kind = SearchBrowseTileKind.ICON_3D,
                icon3dRes = R.drawable.apps_cat_25d_education,
                gradientStartArgb = 0xFFF59E0BL,
                gradientEndArgb = 0xFFD97706L
            ),
            SearchBrowseTile(
                id = "business",
                title = "Business",
                feedKey = "category:APPLICATION:Business",
                kind = SearchBrowseTileKind.ICON_3D,
                icon3dRes = R.drawable.search_cat_25d_business,
                gradientStartArgb = 0xFF38BDF8L,
                gradientEndArgb = 0xFF1D4ED8L
            ),
            SearchBrowseTile(
                id = "workout_planners",
                title = "Workout Planners",
                feedKey = "search:workout planner fitness",
                kind = SearchBrowseTileKind.COLLECTION_DUAL_ICON,
                collectionQuery = "workout planner fitness",
                collectionSeedPackages = listOf(
                    "com.nike.ntc",
                    "se.perigee.android.seven",
                    "com.fitbod.fitbod",
                    "homeworkout.homeworkouts.noequipment"
                ).toImmutableList(),
                gradientStartArgb = 0xFFF43F5EL,
                gradientEndArgb = 0xFFBE123CL
            ),
            SearchBrowseTile(
                id = "sports",
                title = "Sports",
                feedKey = "category:GAME:Sports",
                kind = SearchBrowseTileKind.ICON_3D,
                icon3dRes = R.drawable.search_cat_25d_sports_pitch,
                gradientStartArgb = 0xFF4ADE80L,
                gradientEndArgb = 0xFF15803DL
            ),
            SearchBrowseTile(
                id = "walking",
                title = "Walking",
                feedKey = "search:step counter walking tracker",
                kind = SearchBrowseTileKind.COLLECTION_DUAL_ICON,
                collectionQuery = "step counter walking tracker",
                collectionSeedPackages = listOf(
                    "com.strava",
                    "com.alltrails.alltrails",
                    "com.google.android.apps.fitness",
                    "pedometer.steptracker.calorieburner.stepcounter"
                ).toImmutableList(),
                gradientStartArgb = 0xFF2DD4BFL,
                gradientEndArgb = 0xFF0F766EL
            ),
            SearchBrowseTile(
                id = "lifestyle",
                title = "Lifestyle",
                feedKey = "category:APPLICATION:Lifestyle",
                kind = SearchBrowseTileKind.ICON_3D,
                icon3dRes = R.drawable.search_cat_25d_lifestyle,
                gradientStartArgb = 0xFF818CF8L,
                gradientEndArgb = 0xFF4F46E5L
            ),
            SearchBrowseTile(
                id = "music",
                title = "Music",
                feedKey = "category:APPLICATION:Music",
                kind = SearchBrowseTileKind.ICON_3D,
                icon3dRes = R.drawable.apps_cat_25d_music,
                gradientStartArgb = 0xFF22D3EEL,
                gradientEndArgb = 0xFF0369A1L
            ),
            SearchBrowseTile(
                id = "tuners",
                title = "Tuners",
                feedKey = "search:guitar tuner metronome",
                kind = SearchBrowseTileKind.COLLECTION_DUAL_ICON,
                collectionQuery = "guitar tuner metronome",
                collectionSeedPackages = listOf(
                    "com.ovelin.guitartuna",
                    "com.fender.tuner",
                    "com.bandlab.bandlab",
                    "com.ultimate.guitar.tabs"
                ).toImmutableList(),
                gradientStartArgb = 0xFFA78BFAL,
                gradientEndArgb = 0xFF6D28D9L
            ),
            SearchBrowseTile(
                id = "pvp",
                title = "PvP",
                feedKey = "search:multiplayer pvp games",
                kind = SearchBrowseTileKind.COLLECTION_DUAL_ICON,
                collectionQuery = "multiplayer pvp games",
                collectionSeedPackages = listOf(
                    "com.supercell.brawlstars",
                    "com.supercell.clashroyale",
                    "com.tencent.ig",
                    "com.mobile.legends"
                ).toImmutableList(),
                gradientStartArgb = 0xFFF97316L,
                gradientEndArgb = 0xFFB91C1CL
            ),
            SearchBrowseTile(
                id = "strategy_games",
                title = "Strategy Games",
                feedKey = "category:GAME:Strategy",
                kind = SearchBrowseTileKind.ICON_3D,
                icon3dRes = R.drawable.cat_25d_strategy,
                gradientStartArgb = 0xFFC084FCL,
                gradientEndArgb = 0xFF7E22CEL
            ),
            SearchBrowseTile(
                id = "magic_rpg",
                title = "Magic & RPG",
                feedKey = "category:GAME:Role Playing",
                kind = SearchBrowseTileKind.COLLECTION_DUAL_ICON,
                collectionQuery = "role playing rpg",
                collectionSeedPackages = listOf(
                    "com.miHoYo.GenshinImpact",
                    "com.plarium.raidlegends",
                    "com.nexters.herowars",
                    "com.kurogame.wutheringwaves.global"
                ).toImmutableList(),
                gradientStartArgb = 0xFF818CF8L,
                gradientEndArgb = 0xFF4C1D95L
            ),
            SearchBrowseTile(
                id = "action_games",
                title = "Action Games",
                feedKey = "category:GAME:Action",
                kind = SearchBrowseTileKind.ICON_3D,
                icon3dRes = R.drawable.cat_25d_action,
                gradientStartArgb = 0xFFEF4444L,
                gradientEndArgb = 0xFF991B1BL
            )
        )

        private val PLAY_WH_REGEX = Regex("""=w(\d+)-h(\d+)(?:-[a-zA-Z0-9]+)?""")

        /** Formats rating counts compactly (`"901K"`, `"1.2M"`, `"58K"`, `""` if `<= 0`). */
        fun formatCompactRatingCount(count: Long): String {
            if (count <= 0L) return ""
            return when {
                count < 1_000L -> count.toString()
                count < 10_000L -> {
                    val tenths = (count / 100L).toInt()
                    val whole = tenths / 10
                    val rem = tenths % 10
                    if (rem == 0) "${whole}K" else String.format(Locale.US, "%d.%dK", whole, rem)
                }
                count < 1_000_000L -> "${count / 1_000L}K"
                count < 10_000_000L -> {
                    val tenths = (count / 100_000L).toInt()
                    val whole = tenths / 10
                    val rem = tenths % 10
                    if (rem == 0) "${whole}M" else String.format(Locale.US, "%d.%dM", whole, rem)
                }
                count < 1_000_000_000L -> "${count / 1_000_000L}M"
                else -> {
                    val tenths = (count / 100_000_000L).toInt()
                    val whole = tenths / 10
                    val rem = tenths % 10
                    if (rem == 0) "${whole}B" else String.format(Locale.US, "%d.%dB", whole, rem)
                }
            }
        }

        fun formatCompactSize(sizeBytes: Long): String {
            if (sizeBytes <= 0L) return ""
            val mb = sizeBytes / (1024.0 * 1024.0)
            return when {
                sizeBytes < 1024L * 1024L -> String.format(Locale.US, "%d KB", (sizeBytes / 1024L).coerceAtLeast(1L))
                mb < 100.0 -> String.format(Locale.US, "%.0f MB", mb.coerceAtLeast(1.0))
                sizeBytes < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.0f MB", mb)
                else -> String.format(Locale.US, "%.1f GB", sizeBytes / (1024.0 * 1024.0 * 1024.0))
            }
        }

        fun extractUpgradedScreenshots(app: AppInfo): List<String> =
            app.screenshots
                .asSequence()
                .filter { it.isNotBlank() && !samePlayAsset(it, app.iconUrl) }
                .map { upgradePlayImageUrl(it, 720) }
                .distinct()
                .take(6)
                .toList()

        fun buildSearchResultItem(app: AppInfo, isLandscape: Boolean): SearchResultItem {
            val cleanTitle = cleanDisplayName(app.name).ifBlank { app.name }
            val categoryLabel = if (isGameOnly(app) || app.category.startsWith("GAME_", ignoreCase = true)) {
                formatGameGenreLabel(app.category)
            } else {
                formatAppCategoryLabel(app.category)
            }
            val rawSummary = app.summary.trim()
                .lineSequence()
                .firstOrNull()
                ?.trim()
                .orEmpty()
            val subtitle = rawSummary.takeIf {
                it.isNotBlank() &&
                    !it.equals(app.name, ignoreCase = true) &&
                    !it.equals(cleanTitle, ignoreCase = true)
            } ?: categoryLabel

            val developerName = app.developer.trim().ifBlank { categoryLabel }
            val ageTag = app.ageRating.trim().ifBlank { "4+" }
            val sizeOrRank = when {
                app.sizeBytes > 0L -> formatCompactSize(app.sizeBytes)
                app.chartRank in 1..100 -> "#${app.chartRank}"
                app.downloadCount >= 10_000L -> "${formatCompactRatingCount(app.downloadCount)}+"
                else -> ""
            }
            val metadataTags = listOf(categoryLabel, ageTag, sizeOrRank)
                .filter { it.isNotBlank() }
                .distinct()
                .take(3)
                .toImmutableList()

            val priceText = if (!app.isFree && !app.isFullDiscountFree && !app.formattedPrice.isNullOrBlank()) {
                PriceFormatter.formatPrice(
                    rawPrice = app.formattedPrice,
                    snapshot = CurrencyRepository.displaySnapshot.value,
                    rawPriceMicros = app.rawPriceMicros,
                    rawCurrencyCode = app.rawCurrencyCode
                ).ifBlank { app.formattedPrice }
            } else {
                "Free"
            }

            return SearchResultItem(
                app = app,
                cleanTitle = cleanTitle,
                subtitle = subtitle,
                developerName = developerName,
                rating = app.rating.coerceIn(0f, 5f),
                ratingCountText = formatCompactRatingCount(app.ratingCount),
                metadataTags = metadataTags,
                screenshots = extractUpgradedScreenshots(app).toImmutableList(),
                isLandscape = isLandscape,
                inAppPurchases = app.offersIap == true,
                priceText = priceText
            )
        }

        fun parseDimensionsFromPlayUrl(url: String): Pair<Int, Int>? {
            val match = PLAY_WH_REGEX.find(url) ?: return null
            val w = match.groupValues[1].toIntOrNull() ?: return null
            val h = match.groupValues[2].toIntOrNull() ?: return null
            return if (w > 0 && h > 0) w to h else null
        }

        /**
         * Pure-Kotlin binary image header dimension parser (WebP VP8/VP8L/VP8X, PNG IHDR,
         * and JPEG SOF chunks) so orientation probing runs without full bitmap decodes or
         * Android framework stubs in JVM tests.
         */
        fun parseImageHeaderDimensions(bytes: ByteArray): Pair<Int, Int>? {
            if (bytes.size < 16) return null

            // WebP: "RIFF" <4 bytes> "WEBP"
            if (bytes[0] == 'R'.code.toByte() &&
                bytes[1] == 'I'.code.toByte() &&
                bytes[2] == 'F'.code.toByte() &&
                bytes[3] == 'F'.code.toByte() &&
                bytes[8] == 'W'.code.toByte() &&
                bytes[9] == 'E'.code.toByte() &&
                bytes[10] == 'B'.code.toByte() &&
                bytes[11] == 'P'.code.toByte()
            ) {
                val tag0 = bytes[12].toInt() and 0xFF
                val tag1 = bytes[13].toInt() and 0xFF
                val tag2 = bytes[14].toInt() and 0xFF
                val tag3 = bytes[15].toInt() and 0xFF
                // VP8X
                if (tag0 == 'V'.code && tag1 == 'P'.code && tag2 == '8'.code && tag3 == 'X'.code && bytes.size >= 30) {
                    val w = 1 + ((bytes[24].toInt() and 0xFF) or
                        ((bytes[25].toInt() and 0xFF) shl 8) or
                        ((bytes[26].toInt() and 0xFF) shl 16))
                    val h = 1 + ((bytes[27].toInt() and 0xFF) or
                        ((bytes[28].toInt() and 0xFF) shl 8) or
                        ((bytes[29].toInt() and 0xFF) shl 16))
                    if (w > 0 && h > 0) return w to h
                }
                // VP8L
                if (tag0 == 'V'.code && tag1 == 'P'.code && tag2 == '8'.code && tag3 == 'L'.code &&
                    bytes.size >= 25 && (bytes[20].toInt() and 0xFF) == 0x2F
                ) {
                    val bits = (bytes[21].toInt() and 0xFF) or
                        ((bytes[22].toInt() and 0xFF) shl 8) or
                        ((bytes[23].toInt() and 0xFF) shl 16) or
                        ((bytes[24].toInt() and 0xFF) shl 24)
                    val w = (bits and 0x3FFF) + 1
                    val h = ((bits ushr 14) and 0x3FFF) + 1
                    if (w > 0 && h > 0) return w to h
                }
                // VP8 (lossy)
                if (tag0 == 'V'.code && tag1 == 'P'.code && tag2 == '8'.code && tag3 == ' '.code &&
                    bytes.size >= 30 &&
                    (bytes[23].toInt() and 0xFF) == 0x9D &&
                    (bytes[24].toInt() and 0xFF) == 0x01 &&
                    (bytes[25].toInt() and 0xFF) == 0x2A
                ) {
                    val w = ((bytes[26].toInt() and 0xFF) or ((bytes[27].toInt() and 0xFF) shl 8)) and 0x3FFF
                    val h = ((bytes[28].toInt() and 0xFF) or ((bytes[29].toInt() and 0xFF) shl 8)) and 0x3FFF
                    if (w > 0 && h > 0) return w to h
                }
            }

            // PNG: 89 50 4E 47 0D 0A 1A 0A + IHDR
            if (bytes.size >= 24 &&
                (bytes[0].toInt() and 0xFF) == 0x89 &&
                bytes[1] == 'P'.code.toByte() &&
                bytes[2] == 'N'.code.toByte() &&
                bytes[3] == 'G'.code.toByte() &&
                bytes[12] == 'I'.code.toByte() &&
                bytes[13] == 'H'.code.toByte() &&
                bytes[14] == 'D'.code.toByte() &&
                bytes[15] == 'R'.code.toByte()
            ) {
                val w = readIntBE(bytes, 16)
                val h = readIntBE(bytes, 20)
                if (w > 0 && h > 0) return w to h
            }

            // JPEG: FF D8 ... SOF marker
            if ((bytes[0].toInt() and 0xFF) == 0xFF && (bytes[1].toInt() and 0xFF) == 0xD8) {
                var pos = 2
                while (pos + 1 < bytes.size) {
                    if ((bytes[pos].toInt() and 0xFF) != 0xFF) {
                        pos++
                        continue
                    }
                    while (pos < bytes.size && (bytes[pos].toInt() and 0xFF) == 0xFF) {
                        pos++
                    }
                    if (pos >= bytes.size) break
                    val marker = bytes[pos].toInt() and 0xFF
                    pos++
                    if (marker == 0x00 || marker == 0xD8 || marker in 0xD0..0xD7) continue
                    if (marker == 0xD9 || marker == 0xDA) break
                    if (pos + 1 >= bytes.size) break
                    val segLen = ((bytes[pos].toInt() and 0xFF) shl 8) or (bytes[pos + 1].toInt() and 0xFF)
                    if (segLen < 2) break
                    val isSof = marker in 0xC0..0xC3 ||
                        marker in 0xC5..0xC7 ||
                        marker in 0xC9..0xCB ||
                        marker in 0xCD..0xCF
                    if (isSof && pos + 6 < bytes.size) {
                        val h = ((bytes[pos + 3].toInt() and 0xFF) shl 8) or (bytes[pos + 4].toInt() and 0xFF)
                        val w = ((bytes[pos + 5].toInt() and 0xFF) shl 8) or (bytes[pos + 6].toInt() and 0xFF)
                        if (w > 0 && h > 0) return w to h
                    }
                    pos += segLen
                }
            }
            return null
        }

        private fun readIntBE(bytes: ByteArray, offset: Int): Int =
            ((bytes[offset].toInt() and 0xFF) shl 24) or
                ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
                ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
                (bytes[offset + 3].toInt() and 0xFF)

        fun resolveAppInstallState(app: AppInfo, installedVersions: Map<String, Long>?): AppInfo {
            if (installedVersions == null) return app
            val installedCode = installedVersions[app.packageName]
            if (installedCode == null) {
                if (!app.isInstalled) return app
                return app.copy(isInstalled = false, installState = InstallState.GET)
            }
            val isSuppressed = app.packageName in com.ios27.appstore.data.settings.IgnoredUpdatesManager.ignoredPackages.value ||
                app.packageName in com.ios27.appstore.installer.root.InstallSourceTracker.archivedDelistedPackages.value ||
                app.metadataSource.equals("archive-delisted", ignoreCase = true)
            val isKnownUpdate = app.packageName in UpdatesRepository.availableUpdatePackages.value
            val installedVersionName = InstalledAppsRepository.installedApps.value
                .firstOrNull { it.packageName == app.packageName }
                ?.versionName
            val isPlaySource = app.source.equals("play", ignoreCase = true)
            val isSignedInPlay = UpdatesRepository.isSignedInPlaySource(app.source)
            val hasUpdate = when {
                isSuppressed -> false
                isKnownUpdate -> true
                isPlaySource -> (isSignedInPlay ||
                    (app.versionName.isNotBlank() && !installedVersionName.isNullOrBlank())) &&
                    UpdatesRepository.isEligibleVersionUpdate(
                        installedVersionCode = installedCode,
                        installedVersionName = installedVersionName,
                        remoteVersionCode = app.versionCode,
                        remoteVersionName = app.versionName,
                        allowLowerSemVerOnHigherVersionCode = true,
                        allowSameVersionNameOnHigherVersionCode = isSignedInPlay,
                        packageName = app.packageName
                    )
                app.apkUrl != null -> UpdatesRepository.isEligibleVersionUpdate(
                    installedVersionCode = installedCode,
                    installedVersionName = installedVersionName,
                    remoteVersionCode = app.versionCode,
                    remoteVersionName = app.versionName,
                    allowLowerSemVerOnHigherVersionCode = false,
                    allowSameVersionNameOnHigherVersionCode = false,
                    packageName = app.packageName
                )
                else -> false
            }
            return app.copy(
                isInstalled = true,
                installState = if (hasUpdate) InstallState.UPDATE else InstallState.OPEN
            )
        }

        private const val SUGGESTED_SNAPSHOT_FILE = "search_suggested_v1.json"

        private fun serializeStoredAppInfo(app: AppInfo): JsonObject = JsonObject().apply {
            addProperty("packageName", app.packageName)
            addProperty("name", app.name)
            addProperty("developer", app.developer)
            if (!app.iconUrl.isNullOrBlank()) addProperty("iconUrl", upgradePlayImageUrl(app.iconUrl, 256))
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
            if (app.updatedAt > 0L) addProperty("updatedAt", app.updatedAt)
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

        private fun parseStoredAppInfo(elem: JsonElement): AppInfo? {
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
                iconUrl = str("iconUrl")?.takeIf { it.isNotBlank() }?.let { upgradePlayImageUrl(it, 256) },
                featuredImageUrl = str("featuredImageUrl"),
                featureGraphicUrl = str("featureGraphicUrl"),
                screenshots = screenshots,
                summary = str("summary").orEmpty(),
                changelog = str("changelog").orEmpty(),
                versionName = str("versionName").orEmpty(),
                versionCode = longOrNull("versionCode") ?: 0L,
                sizeBytes = longOrNull("sizeBytes") ?: 0L,
                updatedAt = longOrNull("updatedAt") ?: 0L,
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
    }
}
