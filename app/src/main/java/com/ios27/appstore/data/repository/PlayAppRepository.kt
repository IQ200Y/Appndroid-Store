package com.ios27.appstore.data.repository

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import com.ios27.appstore.data.local.AppDao
import com.ios27.appstore.data.local.AppDatabase
import com.ios27.appstore.data.local.AppEntity
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.BrowsePage
import com.ios27.appstore.data.model.EditorialStory
import com.ios27.appstore.data.model.editorialEyebrow
import com.ios27.appstore.data.model.InstallState
import com.ios27.appstore.data.model.deduplicateFranchiseVariants
import com.ios27.appstore.data.model.hasFeatureGraphic
import com.ios27.appstore.data.model.isGameOnly
import com.ios27.appstore.data.model.isGeneralArcadeEligible
import com.ios27.appstore.data.model.isNonGameAppEligible
import com.ios27.appstore.data.model.samePlayAsset
import com.ios27.appstore.data.model.showcasePopularityScore
import com.ios27.appstore.data.model.upgradePlayImageUrl
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.ios27.appstore.data.remote.play.GooglePlayAuthManager
import com.ios27.appstore.data.remote.play.NamedCluster
import com.ios27.appstore.data.remote.play.PlayListing
import com.ios27.appstore.data.remote.play.PlayPageToken
import com.ios27.appstore.data.remote.play.PlayPaged
import com.ios27.appstore.data.remote.play.PlaySource
import com.ios27.appstore.data.remote.play.WebPlaySource
import com.ios27.appstore.data.settings.AppLanguageManager
import com.ios27.appstore.data.settings.RegionManager
import com.ios27.appstore.installer.root.InstalledPackageMonitor
import com.ios27.appstore.integrity.DownloadLinkResolver
import java.io.File
import java.io.IOException
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Play-primary [AppRepository] with the existing F-Droid/IzzyOnDroid [DefaultAppRepository]
 * as an unconditional fallback.
 *
 * Design invariants:
 *  - **Room is still the single source of truth** for [observeCatalog]. Play metadata is
 *    written into the same Room table with `source = "play"`; F-Droid rows are never deleted.
 *    The ~1400 cached open-source apps therefore keep flowing, including fully offline.
 *  - **Every Play call is best-effort.** Any failure (RequiresAccount, rate limiting,
 *    unauthorised, IOException, parse error) is swallowed and the delegate answers instead,
 *    so the UI can never go empty just because Play had a bad day.
 *  - Play rows carry only truthful web data. Because the web payload has no version code,
 *    size or download URL, those fields are inherited from the cached F-Droid row when
 *    present, which keeps install/update checks working.
 *  - `hasRealRatings` / `ratingHistogram` are set only from a real web rating; reviews stay
 *    empty (the anonymous web API has no reviews endpoint).
 */
class PlayAppRepository(context: Context) : AppRepository {

    private val appContext = context.applicationContext
    private val fallback = DefaultAppRepository(appContext)
    private val source = WebPlaySource(appContext)
    private val appDao: AppDao = AppDatabase.get(appContext).appDao()

    private data class CachedBrowse(val page: BrowsePage, val cachedAtMs: Long = System.currentTimeMillis())
    private data class CachedDetail(val app: AppInfo, val cachedAtMs: Long = System.currentTimeMillis())
    private data class CachedClusters(
        val clusters: List<Pair<String, List<AppInfo>>>,
        val cachedAtMs: Long = System.currentTimeMillis()
    )

    /** 6-hour TTL page cache keyed by `feed|token` for fast back-nav without stale freezes. */
    private val browseCache = ConcurrentHashMap<String, CachedBrowse>()
    /** 6-hour TTL detail cache so tapping a card shows rich artwork without redundant fetches. */
    private val detailCache = ConcurrentHashMap<String, CachedDetail>()
    /** Instant in-memory preview cache seeded directly from visible cards on navigation click. */
    private val previewCache = ConcurrentHashMap<String, AppInfo>()
    /** 6-hour TTL cache of named Play game category clusters. */
    private val clusterCache = ConcurrentHashMap<String, CachedClusters>()

    private data class StoredOfferSnapshot(
        val isFree: Boolean,
        val formattedPrice: String?,
        val originalPrice: String?,
        val isFullDiscountFree: Boolean,
        val rawPriceMicros: Long,
        val rawCurrencyCode: String?,
        val rawOriginalPriceMicros: Long?,
        val cachedAtMs: Long
    )

    private val repoIoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pricingMetaPrefs by lazy {
        appContext.getSharedPreferences(PRICING_META_PREFS, Context.MODE_PRIVATE)
    }
    private val offerSnapshotCache = ConcurrentHashMap<String, StoredOfferSnapshot>()
    private val offerDiskLoaded = AtomicBoolean(false)
    private val offerDiskSaveScheduled = AtomicBoolean(false)

    @Volatile
    private var lastPricingContextKey: String = ""

    @Volatile
    private var pricingContextBootstrapped = false

    @Volatile
    private var playDbRowsStale = false

    @Volatile
    private var arcadeSnapshotValue: Any? = null
    @Volatile
    private var arcadeSnapshotCachedAtMs: Long = 0L
    @Volatile
    private var appsSnapshotValue: Any? = null
    @Volatile
    private var appsSnapshotCachedAtMs: Long = 0L
    @Volatile
    private var gamesSnapshotValue: Any? = null
    @Volatile
    private var gamesSnapshotCachedAtMs: Long = 0L
    @Volatile
    private var todaySnapshotValue: Any? = null
    @Volatile
    private var todaySnapshotCachedAtMs: Long = 0L

    init {
        repoIoScope.launch {
            ensurePricingContextCurrent()
            loadOfferDiskCacheIfNeeded()
        }
    }

    private fun currentPricingContextKey(): String =
        buildPricingContextKey(
            accountId = GooglePlayAuthManager.activeAccountId.value,
            accountCountryCode = RegionManager.accountCountryCode.value,
            languageKey = AppLanguageManager.effectiveLanguageKey()
        )

    private fun invalidateIfPricingContextChanged(): Boolean {
        if (!pricingContextBootstrapped) return false
        val current = currentPricingContextKey()
        if (current != lastPricingContextKey) {
            val currentAccount = GooglePlayAuthManager.activeAccountId.value.orEmpty()
            val coldRestorePending = currentAccount.isEmpty() &&
                !lastPricingContextKey.startsWith("anon:") &&
                GooglePlayAuthManager.accountChangeVersion.value == 0L
            if (coldRestorePending) {
                return false
            }
            val prevLanguage = lastPricingContextKey.substringAfterLast(':', "")
            val currentLanguage = AppLanguageManager.effectiveLanguageKey()
            lastPricingContextKey = current
            invalidateLiveCache(clearArcadeSnapshot = true)
            offerSnapshotCache.clear()
            purgeStaleTabSnapshots(appContext.filesDir, appContext.cacheDir)
            if (!prevLanguage.equals(currentLanguage, ignoreCase = true)) {
                clearPlayRoomCacheAsync()
            }
            pricingMetaPrefs.edit()
                .putInt(KEY_SCHEMA_VERSION, PRICING_SCHEMA_VERSION)
                .putString(KEY_ACCOUNT_ID, currentAccount)
                .putString(KEY_ACCOUNT_COUNTRY, RegionManager.accountCountryCode.value)
                .putString(KEY_LANGUAGE_KEY, currentLanguage)
                .apply()
            return true
        }
        return false
    }

    private fun ensurePricingContextCurrent() {
        val currentAccount = GooglePlayAuthManager.activeAccountId.value.orEmpty()
        val currentCountry = RegionManager.accountCountryCode.value
        val currentLanguage = AppLanguageManager.effectiveLanguageKey()
        val prevVersion = pricingMetaPrefs.getInt(KEY_SCHEMA_VERSION, 0)
        val prevAccount = pricingMetaPrefs.getString(KEY_ACCOUNT_ID, null).orEmpty()
        val prevCountry = pricingMetaPrefs.getString(KEY_ACCOUNT_COUNTRY, null).orEmpty()
        val prevLanguage = pricingMetaPrefs.getString(KEY_LANGUAGE_KEY, null).orEmpty()

        // Cold startup race: if PlayAppRepository initializes before GooglePlayAuthManager
        // restores the already-persisted account from EncryptedSharedPreferences, match
        // the persisted metadata instead of wiping warm caches on restore.
        val coldRestorePending = !pricingContextBootstrapped &&
            currentAccount.isEmpty() &&
            prevAccount.isNotEmpty()
        if (coldRestorePending && prevVersion >= PRICING_SCHEMA_VERSION &&
            prevLanguage.equals(currentLanguage, ignoreCase = true)
        ) {
            lastPricingContextKey = buildPricingContextKey(
                prevAccount,
                prevCountry.ifBlank { "US" },
                prevLanguage.ifBlank { currentLanguage }
            )
            pricingContextBootstrapped = true
            return
        }

        val stale = shouldInvalidatePricingSnapshot(
            previousVersion = prevVersion,
            currentVersion = PRICING_SCHEMA_VERSION,
            previousAccountId = prevAccount,
            currentAccountId = currentAccount,
            previousCountryCode = prevCountry,
            currentCountryCode = currentCountry,
            previousLanguageKey = prevLanguage,
            currentLanguageKey = currentLanguage
        )
        if (stale) {
            purgeStaleTabSnapshots(appContext.filesDir, appContext.cacheDir)
            offerSnapshotCache.clear()
            invalidateLiveCache(clearArcadeSnapshot = true)
            if (prevLanguage.isNotBlank() && !prevLanguage.equals(currentLanguage, ignoreCase = true)) {
                clearPlayRoomCacheAsync()
            }
            pricingMetaPrefs.edit()
                .putInt(KEY_SCHEMA_VERSION, PRICING_SCHEMA_VERSION)
                .putString(KEY_ACCOUNT_ID, currentAccount)
                .putString(KEY_ACCOUNT_COUNTRY, currentCountry)
                .putString(KEY_LANGUAGE_KEY, currentLanguage)
                .apply()
        }
        lastPricingContextKey = currentPricingContextKey()
        pricingContextBootstrapped = true
    }

    private fun clearPlayRoomCacheAsync() {
        playDbRowsStale = true
        repoIoScope.launch {
            runCatching { appDao.deletePlayApps() }
            playDbRowsStale = false
        }
    }

    private suspend fun cachedRoomApp(packageName: String): AppInfo? {
        val entity = appDao.byPackage(packageName) ?: return null
        if (playDbRowsStale && entity.source.equals("play", ignoreCase = true)) {
            return null
        }
        return entityToInfo(entity)
    }

    private fun isFresh(cachedAtMs: Long): Boolean =
        System.currentTimeMillis() - cachedAtMs < CACHE_TTL_MS

    private fun regionCacheKey(rawKey: String): String =
        "${GooglePlayAuthManager.activeAccountId.value ?: "anon"}:${RegionManager.accountCountryCode.value}:${RegionManager.effectiveCountryCode()}:${AppLanguageManager.effectiveLanguageKey()}:$rawKey"

    /** Returns the cached curated Arcade state from memory if still within the 6h TTL. */
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> getCachedArcadeState(expectedClass: Class<T>): T? {
        if (invalidateIfPricingContextChanged()) return null
        val current = arcadeSnapshotValue ?: return null
        if (!isFresh(arcadeSnapshotCachedAtMs)) return null
        return if (expectedClass.isInstance(current)) current as T else null
    }

    /** Stores a freshly curated Arcade state snapshot in repository memory. */
    fun cacheArcadeState(state: Any) {
        lastPricingContextKey = currentPricingContextKey()
        arcadeSnapshotValue = state
        arcadeSnapshotCachedAtMs = System.currentTimeMillis()
    }

    /** Returns the cached curated Apps tab state from memory if still within the 6h TTL. */
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> getCachedAppsState(expectedClass: Class<T>): T? {
        if (invalidateIfPricingContextChanged()) return null
        val current = appsSnapshotValue ?: return null
        if (!isFresh(appsSnapshotCachedAtMs)) return null
        return if (expectedClass.isInstance(current)) current as T else null
    }

    /** Stores a freshly curated Apps tab state snapshot in repository memory. */
    fun cacheAppsState(state: Any) {
        lastPricingContextKey = currentPricingContextKey()
        appsSnapshotValue = state
        appsSnapshotCachedAtMs = System.currentTimeMillis()
    }

    /** Returns the cached curated Games tab state from memory if still within the 6h TTL. */
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> getCachedGamesState(expectedClass: Class<T>): T? {
        if (invalidateIfPricingContextChanged()) return null
        val current = gamesSnapshotValue ?: return null
        if (!isFresh(gamesSnapshotCachedAtMs)) return null
        return if (expectedClass.isInstance(current)) current as T else null
    }

    /** Stores a freshly curated Games tab state snapshot in repository memory. */
    fun cacheGamesState(state: Any) {
        lastPricingContextKey = currentPricingContextKey()
        gamesSnapshotValue = state
        gamesSnapshotCachedAtMs = System.currentTimeMillis()
    }

    /** Returns the cached curated Today tab state from memory if still within the 6h TTL. */
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> getCachedTodayState(expectedClass: Class<T>): T? {
        if (invalidateIfPricingContextChanged()) return null
        val current = todaySnapshotValue ?: return null
        if (!isFresh(todaySnapshotCachedAtMs)) return null
        return if (expectedClass.isInstance(current)) current as T else null
    }

    /** Stores a freshly curated Today tab state snapshot in repository memory. */
    fun cacheTodayState(state: Any) {
        lastPricingContextKey = currentPricingContextKey()
        todaySnapshotValue = state
        todaySnapshotCachedAtMs = System.currentTimeMillis()
    }

    /** Drops live Play memory caches so pull-to-refresh or manual sync pulls fresh charts. */
    fun invalidateLiveCache(clearArcadeSnapshot: Boolean = true) {
        browseCache.clear()
        detailCache.clear()
        previewCache.clear()
        clusterCache.clear()
        if (clearArcadeSnapshot) {
            arcadeSnapshotValue = null
            arcadeSnapshotCachedAtMs = 0L
            appsSnapshotValue = null
            appsSnapshotCachedAtMs = 0L
            gamesSnapshotValue = null
            gamesSnapshotCachedAtMs = 0L
            todaySnapshotValue = null
            todaySnapshotCachedAtMs = 0L
        }
        source.invalidateCaches()
    }

    /**
     * Synchronously invalidates every in-memory and on-disk store cache, offer snapshot,
     * detail cache, cross-match cache, and stale Play Room rows when switching language,
     * region, or account.
     */
    fun invalidateForStoreContextSwitch(targetLanguageKey: String? = null) {
        invalidateLiveCache(clearArcadeSnapshot = true)
        offerSnapshotCache.clear()
        WebPlaySource.invalidateCaches()
        AppDetailRepository.invalidate()
        purgeStaleTabSnapshots(appContext.filesDir, appContext.cacheDir)
        clearPlayRoomCacheAsync()
        val effectiveLang = targetLanguageKey?.takeIf { it.isNotBlank() }
            ?: AppLanguageManager.effectiveLanguageKey()
        lastPricingContextKey = buildPricingContextKey(
            accountId = GooglePlayAuthManager.activeAccountId.value,
            accountCountryCode = RegionManager.accountCountryCode.value,
            languageKey = effectiveLang
        )
        pricingMetaPrefs.edit()
            .putInt(KEY_SCHEMA_VERSION, PRICING_SCHEMA_VERSION)
            .putString(KEY_ACCOUNT_ID, GooglePlayAuthManager.activeAccountId.value.orEmpty())
            .putString(KEY_ACCOUNT_COUNTRY, RegionManager.accountCountryCode.value)
            .putString(KEY_LANGUAGE_KEY, effectiveLang)
            .apply()
    }

    // ------------------------------------------------------------------ contract

    /** Room-backed and shared with the delegate; refreshed rows (Play + F-Droid) flow here. */
    override fun observeCatalog(): Flow<List<AppInfo>> = fallback.observeCatalog()

    override fun observeCatalogNotEmpty(): Flow<Boolean> = fallback.observeCatalogNotEmpty()

    override fun observeCatalogFallbackSlice(limit: Int, gamesOnly: Boolean): Flow<List<AppInfo>> =
        fallback.observeCatalogFallbackSlice(limit, gamesOnly)

    override suspend fun refreshCatalog(): Result<Unit> = withContext(Dispatchers.IO) {
        ensurePricingContextCurrent()
        invalidateLiveCache(clearArcadeSnapshot = false)
        // Refresh the real open-source catalogs first (also re-ranks the merged cache).
        // A Play failure must never erase or block these rows.
        val fdroidResult = runCatching { fallback.refreshCatalog() }
            .getOrElse { Result.failure(it) }
        // Play is additive: upsert only, never delete. Failures here are non-fatal.
        val playResult = runCatching { refreshFromPlay() }

        when {
            fdroidResult.isSuccess || playResult.isSuccess -> Result.success(Unit)
            else -> Result.failure(
                playResult.exceptionOrNull()
                    ?: fdroidResult.exceptionOrNull()
                    ?: IOException("No catalog source returned data")
            )
        }
    }

    override fun seedPreviewCache(app: AppInfo) {
        if (app.packageName.isNotBlank()) {
            previewCache[app.packageName] = app
        }
    }

    override fun peekCachedApp(packageName: String): AppInfo? {
        if (packageName.isBlank()) return null
        if (invalidateIfPricingContextChanged()) return null
        val detailKey = regionCacheKey(packageName)
        val memDetail = detailCache[detailKey]?.takeIf { isFresh(it.cachedAtMs) }?.app
        val preview = memDetail ?: previewCache[packageName] ?: return null
        return applyCachedSale(preview)
    }

    override suspend fun getCachedApp(packageName: String): AppInfo? = withContext(Dispatchers.IO) {
        ensurePricingContextCurrent()
        loadOfferDiskCacheIfNeeded()
        val detailKey = regionCacheKey(packageName)
        val memDetail = detailCache[detailKey]?.takeIf { isFresh(it.cachedAtMs) }?.app
        val cached = memDetail
            ?: previewCache[packageName]
            ?: cachedRoomApp(packageName)
            ?: fallback.getApp(packageName)
        cached?.let { fallback.resolveInstallState(applyCachedSale(it)) }
    }

    override suspend fun getApp(packageName: String): AppInfo? = withContext(Dispatchers.IO) {
        ensurePricingContextCurrent()
        loadOfferDiskCacheIfNeeded()
        val detailKey = regionCacheKey(packageName)
        // Map the Room row through THIS repository's mapper so the real Play pricing
        // columns survive the cache round-trip (the F-Droid delegate does not know them).
        val memDetail = detailCache[detailKey]?.takeIf { isFresh(it.cachedAtMs) }?.app
        val cached = memDetail
            ?: previewCache[packageName]
            ?: cachedRoomApp(packageName)
            ?: fallback.getApp(packageName)
        val playSourced = cached != null &&
            (cached.source.equals("play", ignoreCase = true) ||
                cached.metadataSource.contains("play", ignoreCase = true))
        // Non-Play apps or Play apps already hydrated in detailCache with size, version,
        // and description return in 0ms without blocking navigation/Share on another network fetch.
        val hasCompleteMemDetail = memDetail != null &&
            memDetail.sizeBytes > 0L &&
            memDetail.versionName.isNotBlank() &&
            memDetail.description.isNotBlank()
        if ((hasCompleteMemDetail) ||
            (cached != null && cached.sizeBytes > 0L && cached.versionName.isNotBlank() && !playSourced)
        ) {
            return@withContext fallback.resolveInstallState(applyCachedSale(cached!!))
        }
        val live = try {
            if (cached != null) {
                withTimeoutOrNull(4_500L) { source.detailsListing(packageName) }
            } else {
                source.detailsListing(packageName)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
        val result = if (live == null) {
            cached
        } else {
            val play = toAppInfo(live, cached?.chartRank ?: 0)
            if (cached == null) play else overlay(cached, play)
        }
        if (result != null) {
            detailCache[detailKey] = CachedDetail(result)
            return@withContext fallback.resolveInstallState(applyCachedSale(result))
        }
        null
    }

    /** Exposes the underlying [WebPlaySource] for full product-detail orchestration. */
    internal fun playSource(): WebPlaySource = source

    /** Resolves current on-device install/update state for [app]. */
    fun resolveInstallState(app: AppInfo): AppInfo = fallback.resolveInstallState(app)

    /**
     * Converts a live [PlayListing] into an offer- and install-state-hydrated [AppInfo],
     * preserving existing F-Droid/Play cache fields and updating [detailCache].
     */
    internal suspend fun hydrateDetailListing(
        packageName: String,
        listing: PlayListing,
        permissions: List<String> = emptyList(),
        chartRank: Int = 0
    ): AppInfo = withContext(Dispatchers.IO) {
        ensurePricingContextCurrent()
        loadOfferDiskCacheIfNeeded()
        val detailKey = regionCacheKey(packageName)
        val memDetail = detailCache[detailKey]?.takeIf { isFresh(it.cachedAtMs) }?.app
        val cached = memDetail
            ?: previewCache[packageName]
            ?: cachedRoomApp(packageName)
            ?: fallback.getApp(packageName)
        val playBase = toAppInfo(listing, cached?.chartRank ?: chartRank)
        val play = if (permissions.isNotEmpty() && playBase.permissions.isEmpty()) {
            playBase.copy(permissions = permissions)
        } else {
            playBase
        }
        val merged = if (cached == null) play else overlay(cached, play)
        detailCache[detailKey] = CachedDetail(merged)
        fallback.resolveInstallState(applyCachedSale(merged))
    }

    /** Maps a batch of related [PlayListing]s into hydrated, install-state-resolved [AppInfo]s. */
    internal suspend fun mapRelatedListings(listings: List<PlayListing>): List<AppInfo> {
        if (listings.isEmpty()) return emptyList()
        withContext(Dispatchers.IO) {
            ensurePricingContextCurrent()
            loadOfferDiskCacheIfNeeded()
        }
        val cached = cachedInfoMapFor(listings.map { it.data.packageName })
        return withContext(Dispatchers.Default) {
            listings.mapIndexed { index, listing ->
                val play = toAppInfo(listing, index + 1)
                val base = cached[play.packageName]
                val merged = if (base == null) play else overlay(base, play)
                detailCache[regionCacheKey(merged.packageName)] = CachedDetail(merged)
                fallback.resolveInstallState(applyCachedSale(merged))
            }
        }
    }

    // Cache-first: the background sync already writes Play rows into Room, so
    // reading the Room-backed delegate is instant and never blocks first paint.
    override suspend fun getFeatured(): List<EditorialStory> {
        // The live Play home stream supplies genuinely diverse editorial rows
        // with real feature graphics; Room stays the offline fallback.
        val play = browseFeed("today", null)
        if (play.apps.isNotEmpty()) {
            return withContext(Dispatchers.Default) { buildStories(play.apps) }
        }
        return withContext(Dispatchers.IO) { fallback.getFeatured() }
    }

    override suspend fun getTopFree(category: String, games: Boolean): List<AppInfo> =
        fallback.getTopFree(category, games)

    override suspend fun search(query: String): List<AppInfo> = withContext(Dispatchers.Default) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()

        // The delegate searches the cached Room catalog and never throws on a normal miss.
        val cachedResults = runCatching { fallback.search(trimmed) }.getOrDefault(emptyList())
        val playResults = runCatching { source.searchListings(trimmed) }
            .getOrDefault(emptyList())
            .map { toAppInfo(it, 0) }

        if (playResults.isEmpty()) return@withContext cachedResults

        val cached = cachedInfoMapFor(playResults.map { it.packageName }) +
            cachedResults.associateBy { it.packageName }
        val merged = playResults.map { play -> overlay(cached[play.packageName] ?: play, play) }
        val seen = merged.map { it.packageName }.toHashSet()
        // Keep F-Droid matches Play did not return so search results stay rich and non-empty.
        val combined = merged + cachedResults.filter { it.packageName !in seen }
        repoIoScope.launch {
            runCatching { DownloadLinkResolver.warm(appContext, combined, limit = 4) }
        }
        val linked = combined.map { app ->
            if (app.apkUrl.isNullOrBlank()) {
                DownloadLinkResolver.cached(app.packageName)?.let { app.copy(apkUrl = it) } ?: app
            } else app
        }
        linked.map { fallback.resolveInstallState(applyCachedSale(it)) }
    }

    /**
     * Play-only search helper for Apple-to-Play editorial cross-matching
     * (strictly non-game eligible Play listings; never falls back to F-Droid).
     */
    suspend fun searchPlayAppsForCrossMatch(query: String): List<AppInfo> = withContext(Dispatchers.Default) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()
        val playResults = runCatching { source.searchListings(trimmed) }
            .getOrDefault(emptyList())
            .filter { it.data.packageName.isNotBlank() }
            .distinctBy { it.data.packageName }
            .map { toAppInfo(it, 0) }
        if (playResults.isEmpty()) return@withContext emptyList()

        val cached = cachedInfoMapFor(playResults.map { it.packageName })
        playResults
            .map { play ->
                val merged = overlay(cached[play.packageName] ?: play, play)
                if (merged.developer.isNotBlank() && merged.category.isNotBlank()) {
                    detailCache[regionCacheKey(merged.packageName)] = CachedDetail(merged)
                }
                merged
            }
            .filter { isNonGameAppEligible(it) }
            .map { fallback.resolveInstallState(applyCachedSale(it)) }
    }

    /**
     * Play-only package lookup helper for cached Apple-to-Play cross-match
     * resolution and lightweight search card enrichment.
     */
    suspend fun getPlayAppForCrossMatch(packageName: String): AppInfo? = withContext(Dispatchers.IO) {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return@withContext null
        val detailKey = regionCacheKey(pkg)

        detailCache[detailKey]?.takeIf { isFresh(it.cachedAtMs) }?.app?.let { cached ->
            if (cached.source.equals("play", ignoreCase = true) &&
                cached.developer.isNotBlank() &&
                cached.category.isNotBlank()
            ) {
                return@withContext cached
                    .takeIf { isNonGameAppEligible(it) }
                    ?.let { fallback.resolveInstallState(applyCachedSale(it)) }
            }
        }

        val base = cachedRoomApp(pkg)
            ?.takeIf { it.source.equals("play", ignoreCase = true) }
        val live = runCatching { source.webMetadataListing(pkg) }.getOrNull()
        val resolved = if (live != null) {
            val play = toAppInfo(live, base?.chartRank ?: 0)
            overlay(base ?: play, play).also { detailCache[detailKey] = CachedDetail(it) }
        } else {
            base
        } ?: return@withContext null

        resolved
            .takeIf { isNonGameAppEligible(it) }
            ?.let { fallback.resolveInstallState(applyCachedSale(it)) }
    }

    /**
     * Play-only search helper for Apple-to-Play Games editorial cross-matching
     * (strictly [isGameOnly] Play listings; never falls back to F-Droid).
     */
    suspend fun searchPlayGamesForCrossMatch(query: String): List<AppInfo> = withContext(Dispatchers.Default) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()
        val playResults = runCatching { source.searchListings(trimmed) }
            .getOrDefault(emptyList())
            .filter { it.data.packageName.isNotBlank() }
            .distinctBy { it.data.packageName }
            .map { toAppInfo(it, 0) }
        if (playResults.isEmpty()) return@withContext emptyList()

        val cached = cachedInfoMapFor(playResults.map { it.packageName })
        playResults
            .map { play ->
                val merged = overlay(cached[play.packageName] ?: play, play)
                if (merged.developer.isNotBlank() && merged.category.isNotBlank()) {
                    detailCache[regionCacheKey(merged.packageName)] = CachedDetail(merged)
                }
                merged
            }
            .filter { isGameOnly(it) }
            .map { fallback.resolveInstallState(applyCachedSale(it)) }
    }

    /**
     * Play-only package lookup helper for cached Apple-to-Play Games cross-match
     * resolution and lightweight game search enrichment.
     */
    suspend fun getPlayGameForCrossMatch(packageName: String): AppInfo? = withContext(Dispatchers.IO) {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return@withContext null
        val detailKey = regionCacheKey(pkg)

        detailCache[detailKey]?.takeIf { isFresh(it.cachedAtMs) }?.app?.let { cached ->
            if (cached.source.equals("play", ignoreCase = true) &&
                cached.developer.isNotBlank() &&
                cached.category.isNotBlank()
            ) {
                return@withContext cached
                    .takeIf { isGameOnly(it) }
                    ?.let { fallback.resolveInstallState(applyCachedSale(it)) }
            }
        }

        val base = cachedRoomApp(pkg)
            ?.takeIf { it.source.equals("play", ignoreCase = true) }
        val live = runCatching { source.webMetadataListing(pkg) }.getOrNull()
        val resolved = if (live != null) {
            val play = toAppInfo(live, base?.chartRank ?: 0)
            overlay(base ?: play, play).also { detailCache[detailKey] = CachedDetail(it) }
        } else {
            base
        } ?: return@withContext null

        resolved
            .takeIf { isGameOnly(it) }
            ?.let { fallback.resolveInstallState(applyCachedSale(it)) }
    }

    /**
     * Play-only search helper for Apple-to-Play Today editorial cross-matching
     * supporting BOTH eligible non-game Apps and Games (never falls back to F-Droid).
     */
    suspend fun searchPlayAnyForCrossMatch(query: String): List<AppInfo> = withContext(Dispatchers.Default) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()
        val playResults = runCatching { source.searchListings(trimmed) }
            .getOrDefault(emptyList())
            .filter { it.data.packageName.isNotBlank() }
            .distinctBy { it.data.packageName }
            .map { toAppInfo(it, 0) }
        if (playResults.isEmpty()) return@withContext emptyList()

        val cached = cachedInfoMapFor(playResults.map { it.packageName })
        playResults
            .map { play ->
                val merged = overlay(cached[play.packageName] ?: play, play)
                if (merged.developer.isNotBlank() && merged.category.isNotBlank()) {
                    detailCache[regionCacheKey(merged.packageName)] = CachedDetail(merged)
                }
                merged
            }
            .filter { isGameOnly(it) || isNonGameAppEligible(it) }
            .map { fallback.resolveInstallState(applyCachedSale(it)) }
    }

    /**
     * Play-only package lookup helper for cached Apple-to-Play Today cross-match
     * resolution supporting BOTH non-game Apps and Games.
     */
    suspend fun getPlayAnyForCrossMatch(packageName: String): AppInfo? = withContext(Dispatchers.IO) {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return@withContext null
        val detailKey = regionCacheKey(pkg)

        detailCache[detailKey]?.takeIf { isFresh(it.cachedAtMs) }?.app?.let { cached ->
            if (cached.source.equals("play", ignoreCase = true) &&
                cached.developer.isNotBlank() &&
                cached.category.isNotBlank()
            ) {
                return@withContext cached
                    .takeIf { isGameOnly(it) || isNonGameAppEligible(it) }
                    ?.let { fallback.resolveInstallState(applyCachedSale(it)) }
            }
        }

        val base = cachedRoomApp(pkg)
            ?.takeIf { it.source.equals("play", ignoreCase = true) }
        val live = runCatching { source.webMetadataListing(pkg) }.getOrNull()
        val resolved = if (live != null) {
            val play = toAppInfo(live, base?.chartRank ?: 0)
            overlay(base ?: play, play).also { detailCache[detailKey] = CachedDetail(it) }
        } else {
            base
        } ?: return@withContext null

        resolved
            .takeIf { isGameOnly(it) || isNonGameAppEligible(it) }
            ?.let { fallback.resolveInstallState(applyCachedSale(it)) }
    }

    /**
     * Fetches lightweight Play metadata (`screenshots`, `developer`, `category`,
     * `ratingCount`, `downloadCount`, IAP/pricing) in parallel bounded by `Semaphore(4)`
     * for both Apps and Games, backed by [detailCache] and Room fallback.
     */
    suspend fun fetchMetadataBatch(packageNames: List<String>): Map<String, AppInfo> =
        coroutineScope {
            withContext(Dispatchers.IO) {
                ensurePricingContextCurrent()
                loadOfferDiskCacheIfNeeded()
            }
            val distinct = packageNames.asSequence()
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .distinct()
                .toList()
            if (distinct.isEmpty()) return@coroutineScope emptyMap()

            runCatching { source.warmAuthenticatedOffers(distinct) }
            val roomCached = cachedInfoMapFor(distinct)
            val netSemaphore = Semaphore(4)
            val resolvedPairs = distinct.map { pkg ->
                async(Dispatchers.IO) {
                    val detailKey = regionCacheKey(pkg)
                    val memCached = detailCache[detailKey]?.takeIf { isFresh(it.cachedAtMs) }?.app
                    val hasRichDetail = memCached != null &&
                        memCached.source.equals("play", ignoreCase = true) &&
                        memCached.developer.isNotBlank() &&
                        memCached.category.isNotBlank() &&
                        memCached.screenshots.isNotEmpty() &&
                        (memCached.ratingCount > 0L || memCached.downloadCount > 0L)
                    val resolved = if (hasRichDetail) {
                        memCached
                    } else {
                        val base = memCached ?: roomCached[pkg]
                        val live = netSemaphore.withPermit {
                            runCatching { source.webMetadataListing(pkg) }.getOrNull()
                        }
                        if (live != null) {
                            val play = toAppInfo(live, base?.chartRank ?: 0)
                            overlay(base ?: play, play).also { detailCache[detailKey] = CachedDetail(it) }
                        } else {
                            base
                        }
                    }
                    pkg to resolved
                }
            }.awaitAll()

            withContext(Dispatchers.Default) {
                val out = LinkedHashMap<String, AppInfo>(resolvedPairs.size)
                resolvedPairs.forEach { (pkg, info) ->
                    if (info != null) {
                        out[pkg] = fallback.resolveInstallState(applyCachedSale(info))
                    }
                }
                out
            }
        }

    /**
     * Applies an already-cached Play page parse to a feed row. Pure and instant —
     * no network here, so list composition and startup never block.
     */
    private fun applyCachedSale(app: AppInfo): AppInfo {
        if (!app.source.equals("play", ignoreCase = true)) return app
        val pricing = source.cachedPricing(app.packageName) ?: return app
        if (app.rawCurrencyCode != null && pricing.rawCurrencyCode != null &&
            !app.rawCurrencyCode.equals(pricing.rawCurrencyCode, ignoreCase = true)
        ) {
            return app
        }
        val full = pricing.originalPrice?.takeIf { it.isNotBlank() } ?: return app
        val fullFree = pricing.isFullDiscountFree ||
            (app.isFree && (pricing.formattedPrice?.equals("Free", true) == true ||
                pricing.formattedPrice == "0"))
        return app.copy(
            isFree = app.isFree || fullFree,
            formattedPrice = if (fullFree) "Free"
            else (app.formattedPrice?.takeIf { it.isNotBlank() } ?: pricing.formattedPrice),
            originalPrice = full,
            isFullDiscountFree = fullFree,
            rawPriceMicros = if (app.rawPriceMicros > 0L) app.rawPriceMicros else pricing.rawPriceMicros,
            rawCurrencyCode = app.rawCurrencyCode ?: pricing.rawCurrencyCode,
            rawOriginalPriceMicros = app.rawOriginalPriceMicros ?: pricing.rawOriginalPriceMicros
        )
    }

    // ------------------------------------------------------------ live paged browse

    /**
     * Fetches real per-app Google Play `"Similar apps/games"` cluster items for [packageName]
     * (excluding developer clusters), reusing the exact recommendation pipeline from `AppDetailRepository`.
     */
    suspend fun fetchSimilarAppsForPackage(packageName: String): List<AppInfo> {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return emptyList()
        val cachedShelf = AppDetailRepository.peekSimilarShelf(pkg)
        if (cachedShelf != null && cachedShelf.apps.isNotEmpty()) {
            return withContext(Dispatchers.Default) {
                cachedShelf.apps.map(fallback::resolveInstallState)
            }
        }
        val clusters = runCatching {
            withContext(Dispatchers.IO) { source.fetchRelatedClusters(pkg) }
        }.getOrDefault(emptyList())
        if (clusters.isEmpty()) return emptyList()
        val appMeta = runCatching { getCachedApp(pkg) }.getOrNull()
        val targetDev = appMeta?.developer.orEmpty()
        val allListings = clusters.flatMap { it.listings }.distinctBy { it.data.packageName }
        val mappedByPkg = mapRelatedListings(allListings).associateBy { it.packageName }
        val devApps = ArrayList<AppInfo>()
        val simApps = ArrayList<AppInfo>()
        for (cluster in clusters) {
            val clusterApps = cluster.listings.mapNotNull { mappedByPkg[it.data.packageName] }
            if (clusterApps.isEmpty()) continue
            if (AppDetailRepository.isDeveloperCluster(cluster.title, clusterApps, targetDev)) {
                devApps.addAll(clusterApps)
            } else {
                simApps.addAll(clusterApps)
            }
        }
        val (_, cleanSim) = AppDetailRepository.cleanRecommendationCatalogs(
            currentPackage = pkg,
            targetDeveloper = targetDev,
            moreByDeveloper = devApps,
            youMightAlsoLike = simApps,
            strictDeveloperCheck = false
        )
        return withContext(Dispatchers.Default) {
            cleanSim.map(fallback::resolveInstallState)
        }
    }

    override suspend fun browseFeed(feed: String, pageToken: String?): BrowsePage {
        withContext(Dispatchers.IO) {
            ensurePricingContextCurrent()
            loadOfferDiskCacheIfNeeded()
        }
        val key = regionCacheKey("$feed|$pageToken")
        browseCache[key]?.takeIf { isFresh(it.cachedAtMs) }?.let { cached ->
            return withContext(Dispatchers.Default) {
                cached.page.copy(apps = cached.page.apps.map(fallback::resolveInstallState))
            }
        }

        val requiresGameOnly = isGameFeed(feed)
        val requiresAppOnly = !requiresGameOnly && isNonGameAppFeed(feed)

        // Per-app "You Might Also Like" See All shelf — never falls back to generic category charts.
        if (feed.startsWith("similar:", ignoreCase = true)) {
            val pkg = feed.substringAfter("similar:").trim()
            if (pkg.isEmpty()) return BrowsePage(emptyList(), null)
            val cachedShelf = AppDetailRepository.peekSimilarShelf(pkg)
            if (pageToken == null) {
                if (cachedShelf != null && cachedShelf.apps.isNotEmpty()) {
                    return withContext(Dispatchers.Default) {
                        BrowsePage(
                            apps = cachedShelf.apps.map(fallback::resolveInstallState),
                            nextPageToken = cachedShelf.nextPageToken
                        )
                    }
                }
                val clusters = runCatching { source.fetchRelatedClusters(pkg) }.getOrDefault(emptyList())
                val appMeta = runCatching { getCachedApp(pkg) }.getOrNull()
                val targetDev = appMeta?.developer.orEmpty()
                val allListings = clusters.flatMap { it.listings }.distinctBy { it.data.packageName }
                val mappedByPkg = mapRelatedListings(allListings).associateBy { it.packageName }
                val devApps = ArrayList<AppInfo>()
                val simApps = ArrayList<AppInfo>()
                var simNextToken: String? = null
                for (cluster in clusters) {
                    val clusterApps = cluster.listings.mapNotNull { mappedByPkg[it.data.packageName] }
                    if (clusterApps.isEmpty()) continue
                    if (AppDetailRepository.isDeveloperCluster(cluster.title, clusterApps, targetDev)) {
                        devApps.addAll(clusterApps)
                    } else {
                        simApps.addAll(clusterApps)
                        if (simNextToken == null && !cluster.nextPageToken.isNullOrBlank()) {
                            simNextToken = cluster.nextPageToken
                        }
                    }
                }
                val (_, cleanSim) = AppDetailRepository.cleanRecommendationCatalogs(
                    currentPackage = pkg,
                    targetDeveloper = targetDev,
                    moreByDeveloper = devApps,
                    youMightAlsoLike = simApps,
                    strictDeveloperCheck = false
                )
                return withContext(Dispatchers.Default) {
                    BrowsePage(
                        apps = cleanSim.map(fallback::resolveInstallState),
                        nextPageToken = simNextToken
                    )
                }
            } else {
                val paged = runCatching {
                    source.chartPage(
                        PlaySource.CONTENT_TYPE_APPLICATION,
                        PlaySource.CHART_TOP_SELLING_FREE,
                        pageToken
                    )
                }.getOrNull() ?: return BrowsePage(emptyList(), null)
                val mapped = mapRelatedListings(paged.listings)
                val targetDev = cachedShelf?.targetDeveloper.orEmpty()
                val excludeDev = cachedShelf?.excludeSameDeveloper == true && targetDev.isNotBlank()
                val filtered = mapped.filter { candidate ->
                    candidate.packageName != pkg &&
                        (!excludeDev || !isSameDeveloper(targetDev, candidate.developer))
                }
                return withContext(Dispatchers.Default) {
                    BrowsePage(
                        apps = filtered.map(fallback::resolveInstallState),
                        nextPageToken = paged.nextPageToken
                    )
                }
            }
        }

        // Special composite game-only editorial & collection feeds with 6h TTL
        if (pageToken == null && feed.startsWith("arcade_collection:", ignoreCase = true) ||
            (pageToken == null && (feed == "editors_picks_games" || feed == "new_free_games" || feed == "top_arcade_games"))
        ) {
            val composite = runCatching { buildCompositeGameFeed(feed) }.getOrNull()
            if (composite != null && composite.apps.isNotEmpty()) {
                browseCache[key] = CachedBrowse(composite)
                return withContext(Dispatchers.Default) {
                    composite.copy(apps = composite.apps.map(fallback::resolveInstallState))
                }
            }
        }

        // Special composite non-game Apps tab feeds with 6h TTL
        if (pageToken == null && feed.startsWith("apps_shelf:", ignoreCase = true)) {
            val composite = runCatching { buildCompositeAppsFeed(feed) }.getOrNull()
            if (composite != null && composite.apps.isNotEmpty()) {
                browseCache[key] = CachedBrowse(composite)
                return withContext(Dispatchers.Default) {
                    composite.copy(apps = composite.apps.map(fallback::resolveInstallState))
                }
            }
        }

        // Special composite Games tab feeds with 6h TTL
        if (pageToken == null && feed.startsWith("games_shelf:", ignoreCase = true)) {
            val composite = runCatching { buildCompositeGamesFeed(feed) }.getOrNull()
            if (composite != null && composite.apps.isNotEmpty()) {
                browseCache[key] = CachedBrowse(composite)
                return withContext(Dispatchers.Default) {
                    composite.copy(apps = composite.apps.map(fallback::resolveInstallState))
                }
            }
        }

        // Special composite Today tab feeds with 6h TTL
        if (pageToken == null && feed.startsWith("today_shelf:", ignoreCase = true)) {
            val composite = runCatching { buildCompositeTodayFeed(feed) }.getOrNull()
            if (composite != null && composite.apps.isNotEmpty()) {
                browseCache[key] = CachedBrowse(composite)
                return withContext(Dispatchers.Default) {
                    composite.copy(apps = composite.apps.map(fallback::resolveInstallState))
                }
            }
        }

        // Metadata drill-down feeds (age rating & language) never query literal "12+" or "EN".
        if (feed.startsWith("age_rating:", ignoreCase = true) ||
            feed.startsWith("lang_apps:", ignoreCase = true)
        ) {
            val metadataPage = runCatching {
                buildMetadataScopedFeed(
                    feed = feed,
                    pageToken = pageToken,
                    requiresGameOnly = requiresGameOnly,
                    requiresAppOnly = requiresAppOnly
                )
            }.getOrNull()
            if (metadataPage != null && metadataPage.apps.isNotEmpty()) {
                browseCache[key] = CachedBrowse(metadataPage)
                return withContext(Dispatchers.Default) {
                    metadataPage.copy(apps = metadataPage.apps.map(fallback::resolveInstallState))
                }
            }
        }

        val paged: PlayPaged? = try {
            withContext(Dispatchers.IO) {
                when {
                    feed == "today" -> source.streamPage(
                        PlaySource.STREAM_HOME, PlaySource.CONTENT_TYPE_APPLICATION, pageToken
                    )
                    feed == "arcade" -> source.streamPage(
                        PlaySource.STREAM_PREMIUM_GAMES, PlaySource.CONTENT_TYPE_GAME, pageToken
                    )
                    feed == "editors_choice" -> source.streamPage(
                        PlaySource.STREAM_EDITOR_CHOICE, PlaySource.CONTENT_TYPE_APPLICATION, pageToken
                    )
                    feed.startsWith("search:") -> source.searchPage(
                        feed.removePrefix("search:"), pageToken
                    )
                    feed.startsWith("category:") -> {
                        val parts = feed.split(":", limit = 3)
                        val contentType = parts.getOrNull(1)?.takeIf { it.isNotBlank() }
                            ?: PlaySource.CONTENT_TYPE_APPLICATION
                        val categoryId = parts.getOrNull(2).orEmpty()
                        val mappedId = mapPlayCategoryId(contentType, categoryId)
                        if (pageToken == null && contentType.equals(PlaySource.CONTENT_TYPE_GAME, ignoreCase = true)) {
                            fetchGameCategoryInitialPage(mappedId)
                        } else if (pageToken == null && categoryId.equals("Developer Tools", ignoreCase = true)) {
                            val toolsChart = runCatching {
                                source.chartPage("TOOLS", PlaySource.CHART_TOP_SELLING_FREE, null)
                            }.getOrNull()
                            val devSearch = runCatching {
                                source.searchPage("developer tools code ide git", null)
                            }.getOrNull()
                            PlayPaged(
                                listings = (devSearch?.listings.orEmpty() + toolsChart?.listings.orEmpty())
                                    .distinctBy { it.data.packageName },
                                nextPageToken = toolsChart?.nextPageToken
                            )
                        } else if (pageToken == null && categoryId.equals("Kids", ignoreCase = true)) {
                            val kidsSearch = runCatching {
                                source.searchPage("kids learning apps", null)
                            }.getOrNull()
                            val famStream = runCatching {
                                source.categoryStreamPage("FAMILY", null)
                            }.getOrNull()
                            val eduChart = runCatching {
                                source.chartPage("EDUCATION", PlaySource.CHART_TOP_SELLING_FREE, null)
                            }.getOrNull()
                            PlayPaged(
                                listings = (kidsSearch?.listings.orEmpty() +
                                    famStream?.listings.orEmpty() +
                                    eduChart?.listings.orEmpty()).distinctBy { it.data.packageName },
                                nextPageToken = eduChart?.nextPageToken ?: famStream?.nextPageToken
                            )
                        } else {
                            val chart = runCatching {
                                source.chartPage(mappedId, PlaySource.CHART_TOP_SELLING_FREE, pageToken)
                            }.getOrNull()?.takeIf { it.listings.isNotEmpty() }
                            chart ?: runCatching {
                                source.categoryStreamPage(mappedId, pageToken)
                            }.getOrNull()
                        }
                    }
                    feed.startsWith("chartrank:", ignoreCase = true) -> {
                        val parts = feed.split(":", limit = 3)
                        val contentType = parts.getOrNull(1)?.takeIf { it.isNotBlank() }
                            ?: PlaySource.CONTENT_TYPE_APPLICATION
                        val rawCat = decodeFeedToken(parts.getOrNull(2).orEmpty())
                        val topLevelCat = if (contentType.equals(PlaySource.CONTENT_TYPE_GAME, ignoreCase = true)) {
                            PlaySource.CONTENT_TYPE_GAME
                        } else {
                            PlaySource.CONTENT_TYPE_APPLICATION
                        }
                        val mappedId = mapPlayCategoryId(topLevelCat, rawCat)
                        val catChart = runCatching {
                            source.chartPage(mappedId, PlaySource.CHART_TOP_SELLING_FREE, pageToken)
                        }.getOrNull()?.takeIf { it.listings.isNotEmpty() }
                        catChart ?: if (mappedId != topLevelCat) {
                            runCatching {
                                source.chartPage(topLevelCat, PlaySource.CHART_TOP_SELLING_FREE, pageToken)
                            }.getOrNull()
                        } else {
                            null
                        }
                    }
                    feed.startsWith("GAME_", ignoreCase = true) -> {
                        val mappedId = feed.trim().uppercase(Locale.US)
                        if (pageToken == null) fetchGameCategoryInitialPage(mappedId)
                        else source.chartPage(mappedId, PlaySource.CHART_TOP_SELLING_FREE, pageToken)
                    }
                    else -> {
                        val isGame = requiresGameOnly || feed.contains("game", ignoreCase = true)
                        val type = when {
                            feed.contains("paid", ignoreCase = true) -> PlaySource.CHART_TOP_SELLING_PAID
                            feed.contains("grossing", ignoreCase = true) -> PlaySource.CHART_TOP_GROSSING
                            feed.contains("movers", ignoreCase = true) -> PlaySource.CHART_MOVERS_SHAKERS
                            else -> PlaySource.CHART_TOP_SELLING_FREE
                        }
                        val primary = source.chartPage(
                            if (isGame) PlaySource.CONTENT_TYPE_GAME else PlaySource.CONTENT_TYPE_APPLICATION,
                            type,
                            pageToken
                        )
                        if (pageToken == null &&
                            isGame &&
                            type == PlaySource.CHART_TOP_SELLING_PAID &&
                            primary.listings.size < 15
                        ) {
                            val combinedPaid = ArrayList<PlayListing>(primary.listings)
                            val seen = combinedPaid.mapTo(HashSet()) { it.data.packageName }
                            val supplementLists = coroutineScope {
                                val subCats = listOf(
                                    "GAME_ACTION",
                                    "GAME_ADVENTURE",
                                    "GAME_ROLE_PLAYING",
                                    "GAME_STRATEGY",
                                    "GAME_PUZZLE",
                                    "GAME_SIMULATION"
                                )
                                val jobs = subCats.map { sub ->
                                    async {
                                        runCatching {
                                            source.chartPage(sub, PlaySource.CHART_TOP_SELLING_PAID, null).listings
                                        }.getOrDefault(emptyList())
                                    }
                                } + async {
                                    runCatching {
                                        source.streamPage(
                                            PlaySource.STREAM_PREMIUM_GAMES,
                                            PlaySource.CONTENT_TYPE_GAME,
                                            null
                                        ).listings
                                    }.getOrDefault(emptyList())
                                }
                                jobs.awaitAll().flatten()
                            }
                            for (item in supplementLists) {
                                val isPaidItem = !item.data.free ||
                                    item.rawPriceMicros > 0L ||
                                    (item.data.price.isNotBlank() && !item.data.price.equals("Free", ignoreCase = true))
                                if (isPaidItem && seen.add(item.data.packageName)) {
                                    combinedPaid += item
                                }
                            }
                            PlayPaged(listings = combinedPaid, nextPageToken = primary.nextPageToken)
                        } else {
                            primary
                        }
                    }
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }

        if (paged == null || paged.listings.isEmpty()) {
            // Offline / endpoint miss: keep the cached Room feed visible.
            if (pageToken == null) {
                val categoryFilter = when {
                    feed.startsWith("category:", ignoreCase = true) ->
                        feed.split(":", limit = 3).getOrNull(2).orEmpty()
                    feed.startsWith("chartrank:", ignoreCase = true) ->
                        decodeFeedToken(feed.split(":", limit = 3).getOrNull(2).orEmpty())
                    feed.startsWith("age_rating:", ignoreCase = true) ->
                        decodeFeedToken(feed.substringAfter(':').split('|', limit = 3).getOrNull(2).orEmpty())
                    feed.startsWith("lang_apps:", ignoreCase = true) ->
                        decodeFeedToken(feed.substringAfter(':').split('|', limit = 4).getOrNull(3).orEmpty())
                    else -> ""
                }
                val rawOffline = fallback.getTopFree(categoryFilter, requiresGameOnly)
                val filteredOffline = if (requiresAppOnly) {
                    rawOffline.filter { isNonGameAppEligible(it, allowKids = feed.contains("kids", true)) }
                } else rawOffline
                val offline = BrowsePage(filteredOffline)
                browseCache[key] = CachedBrowse(offline)
                return offline
            }
            return BrowsePage()
        }

        val cached = cachedInfoMapFor(paged.listings.map { it.data.packageName })
        return withContext(Dispatchers.Default) {
            val mapped = paged.listings.mapIndexed { index, listing ->
                val play = toAppInfo(listing, index + 1)
                val base = cached[play.packageName]
                overlay(base ?: play, play).also { detailCache[regionCacheKey(it.packageName)] = CachedDetail(it) }
            }
            val filtered = (when {
                requiresGameOnly && feed.contains("paid", ignoreCase = true) -> {
                    val paidSpec = ShelfRelevanceFilter.buildSpec(
                        feedKey = feed,
                        shelfTitle = "Top Paid Games",
                        isGamesOrArcade = true,
                        seedApps = emptyList()
                    )
                    ShelfRelevanceFilter.filterCandidates(mapped, paidSpec)
                }
                requiresGameOnly && isFamilyFeed(feed) ->
                    deduplicateFranchiseVariants(mapped.filter { isGameOnly(it) })
                requiresGameOnly ->
                    deduplicateFranchiseVariants(mapped.filter { isGeneralArcadeEligible(it) })
                requiresAppOnly -> {
                    val appSpec = ShelfRelevanceFilter.buildSpec(
                        feedKey = feed,
                        shelfTitle = "",
                        isGamesOrArcade = false,
                        seedApps = emptyList()
                    )
                    ShelfRelevanceFilter.filterCandidates(mapped, appSpec)
                }
                else -> mapped
            }).distinctBy { it.packageName }
            val page = BrowsePage(filtered.map(::applyCachedSale), paged.nextPageToken)
            browseCache[key] = CachedBrowse(page)
            page.copy(apps = page.apps.map(fallback::resolveInstallState))
        }
    }

    /**
     * Fetches lightweight Play metadata (official `featureGraphicUrl`, landscape
     * `screenshots`, `ratingCount`, `downloadCount`) using [WebPlaySource.webMetadataListing]
     * bounded by `Semaphore(4)` so visible Hero and shelf icons never experience HTTP starvation.
     */
    suspend fun enrichShowcaseGames(
        apps: List<AppInfo>,
        maxFetch: Int = 24
    ): Map<String, AppInfo> = coroutineScope {
        val candidates = withContext(Dispatchers.Default) {
            apps.filter { isGeneralArcadeEligible(it) }
                .distinctBy { it.packageName }
                .filter { app ->
                    val needsFeatureGraphic = !hasFeatureGraphic(app)
                    val needsProof = app.ratingCount == 0L && app.downloadCount == 0L
                    needsFeatureGraphic || needsProof
                }
                .take(maxFetch)
        }
        if (candidates.isEmpty()) return@coroutineScope emptyMap()

        val netSemaphore = Semaphore(permits = 4)
        val result = HashMap<String, AppInfo>(candidates.size)
        val deferreds = candidates.map { candidate ->
            async(Dispatchers.IO) {
                val detailKey = regionCacheKey(candidate.packageName)
                val cachedDetail = detailCache[detailKey]?.takeIf { isFresh(it.cachedAtMs) }?.app
                val cacheHasFeature = cachedDetail != null && hasFeatureGraphic(cachedDetail)
                val cacheHasProof = cachedDetail != null &&
                    (cachedDetail.ratingCount > 0L || cachedDetail.downloadCount > 0L)
                val resolved = if (cacheHasFeature && cacheHasProof) {
                    cachedDetail
                } else {
                    netSemaphore.withPermit {
                        val live = runCatching { source.webMetadataListing(candidate.packageName) }.getOrNull()
                        if (live != null) {
                            val play = toAppInfo(live, candidate.chartRank)
                            overlay(candidate, play).also { detailCache[detailKey] = CachedDetail(it) }
                        } else null
                    }
                }
                candidate.packageName to resolved
            }
        }
        val completed = deferreds.awaitAll()
        withContext(Dispatchers.Default) {
            completed.forEach { (pkg, enriched) ->
                if (enriched != null && isGeneralArcadeEligible(enriched)) {
                    result[pkg] = enriched
                }
            }
            result
        }
    }

    /**
     * Fetches lightweight Play metadata (`featureGraphicUrl` 1280px, `screenshots`,
     * `ratingCount`, `downloadCount`) for non-game Apps tab showcases using `Semaphore(4)`.
     */
    suspend fun enrichShowcaseApps(
        apps: List<AppInfo>,
        maxFetch: Int = 28
    ): Map<String, AppInfo> = coroutineScope {
        val candidates = withContext(Dispatchers.Default) {
            apps.filter { isNonGameAppEligible(it) }
                .distinctBy { it.packageName }
                .filter { app ->
                    val needsFeatureGraphic = !hasFeatureGraphic(app)
                    val needsProof = app.ratingCount == 0L && app.downloadCount == 0L
                    val needsScreenshots = app.screenshots.size < 2
                    needsFeatureGraphic || needsProof || needsScreenshots
                }
                .take(maxFetch)
        }
        if (candidates.isEmpty()) return@coroutineScope emptyMap()

        val netSemaphore = Semaphore(permits = 4)
        val result = HashMap<String, AppInfo>(candidates.size)
        val deferreds = candidates.map { candidate ->
            async(Dispatchers.IO) {
                val detailKey = regionCacheKey(candidate.packageName)
                val cachedDetail = detailCache[detailKey]?.takeIf { isFresh(it.cachedAtMs) }?.app
                val cacheHasFeature = cachedDetail != null && hasFeatureGraphic(cachedDetail)
                val cacheHasProof = cachedDetail != null &&
                    (cachedDetail.ratingCount > 0L || cachedDetail.downloadCount > 0L)
                val cacheHasScreenshots = cachedDetail != null && cachedDetail.screenshots.size >= 2
                val resolved = if (cacheHasFeature && cacheHasProof && cacheHasScreenshots) {
                    cachedDetail
                } else {
                    netSemaphore.withPermit {
                        val live = runCatching { source.webMetadataListing(candidate.packageName) }.getOrNull()
                        if (live != null) {
                            val play = toAppInfo(live, candidate.chartRank)
                            overlay(candidate, play).also { detailCache[detailKey] = CachedDetail(it) }
                        } else null
                    }
                }
                candidate.packageName to resolved
            }
        }
        val completed = deferreds.awaitAll()
        withContext(Dispatchers.Default) {
            completed.forEach { (pkg, enriched) ->
                if (enriched != null && isNonGameAppEligible(enriched)) {
                    result[pkg] = enriched
                }
            }
            result
        }
    }

    /**
     * Fetches live Google Play package details in parallel (bounded by `Semaphore(4)`)
     * for iconic non-game flagship apps omitted by anonymous top charts.
     */
    private suspend fun fetchLiveListingsBatch(packageNames: List<String>): List<PlayListing> = coroutineScope {
        val distinct = packageNames.distinct()
        runCatching { source.warmAuthenticatedOffers(distinct) }
        val gate = Semaphore(4)
        distinct.map { pkg ->
            async(Dispatchers.IO) {
                gate.withPermit {
                    runCatching { source.webMetadataListing(pkg) }.getOrNull()
                }
            }
        }.awaitAll().filterNotNull()
    }

    /**
     * Loads Google Play's live curated clusters (title + strictly game-filtered apps)
     * for [categoryId] (e.g. `"GAME"`, `"GAME_ACTION"`, `"FAMILY"`), cached for 6 hours.
     */
    suspend fun getNamedGameClusters(categoryId: String): List<Pair<String, List<AppInfo>>> {
        withContext(Dispatchers.IO) {
            ensurePricingContextCurrent()
            loadOfferDiskCacheIfNeeded()
        }
        val norm = categoryId.trim().uppercase(Locale.US).ifBlank { PlaySource.CONTENT_TYPE_GAME }
        val clusterKey = regionCacheKey(norm)
        clusterCache[clusterKey]?.takeIf { isFresh(it.cachedAtMs) }?.let { cached ->
            return withContext(Dispatchers.Default) {
                cached.clusters.map { (t, list) -> t to list.map(fallback::resolveInstallState) }
            }
        }
        val rawClusters: List<NamedCluster> = runCatching {
            withContext(Dispatchers.IO) { source.categoryStreamClusters(norm) }
        }.getOrDefault(emptyList())
        if (rawClusters.isEmpty()) return emptyList()
        val allPkgs = withContext(Dispatchers.Default) {
            rawClusters.flatMap { c -> c.listings.map { it.data.packageName } }.distinct()
        }
        val cached = cachedInfoMapFor(allPkgs)
        return withContext(Dispatchers.Default) {
            val built = rawClusters.mapNotNull { cluster ->
                val apps = cluster.listings.mapIndexed { idx, listing ->
                    val play = toAppInfo(listing, idx + 1)
                    overlay(cached[play.packageName] ?: play, play)
                        .also { detailCache[regionCacheKey(it.packageName)] = CachedDetail(it) }
                }.filter { isGameOnly(it) }.distinctBy { it.packageName }.map(::applyCachedSale)
                if (apps.isEmpty()) null else cluster.title to apps
            }
            if (built.isNotEmpty()) clusterCache[clusterKey] = CachedClusters(built)
            built.map { (t, list) -> t to list.map(fallback::resolveInstallState) }
        }
    }

    private suspend fun fetchGameCategoryInitialPage(mappedId: String): PlayPaged = coroutineScope {
        if (mappedId == "FAMILY" || mappedId == "GAME_FAMILY") {
            val famChart = async {
                runCatching { source.chartPage("FAMILY", PlaySource.CHART_TOP_SELLING_FREE, null) }.getOrNull()
            }
            val famStream = async {
                runCatching { source.categoryStreamPage("FAMILY", null) }.getOrNull()
            }
            val eduChart = async {
                runCatching { source.chartPage("GAME_EDUCATIONAL", PlaySource.CHART_TOP_SELLING_FREE, null) }.getOrNull()
            }
            val a = famChart.await()
            val b = famStream.await()
            val c = eduChart.await()
            val combined = (
                (a?.listings.orEmpty()) +
                    (b?.listings.orEmpty()) +
                    (c?.listings.orEmpty())
                ).distinctBy { it.data.packageName }
            return@coroutineScope PlayPaged(
                listings = combined,
                nextPageToken = a?.nextPageToken ?: c?.nextPageToken ?: b?.nextPageToken
            )
        }
        val chartDeferred = async {
            runCatching { source.chartPage(mappedId, PlaySource.CHART_TOP_SELLING_FREE, null) }.getOrNull()
        }
        val streamDeferred = async {
            runCatching { source.categoryStreamPage(mappedId, null) }.getOrNull()
        }
        val chart = chartDeferred.await()
        val stream = streamDeferred.await()
        val combined = if (mappedId == "GAME_SPORTS") {
            (stream?.listings.orEmpty() + chart?.listings.orEmpty()).distinctBy { it.data.packageName }
        } else {
            (chart?.listings.orEmpty() + stream?.listings.orEmpty()).distinctBy { it.data.packageName }
        }
        PlayPaged(
            listings = combined,
            nextPageToken = if (mappedId == "GAME_SPORTS") {
                stream?.nextPageToken ?: chart?.nextPageToken
            } else {
                chart?.nextPageToken ?: stream?.nextPageToken
            }
        )
    }

    private suspend fun buildCompositeGameFeed(feed: String): BrowsePage = coroutineScope {
        val rawListings: List<PlayListing>
        var nextToken: String? = null
        when (feed) {
            "top_arcade_games" -> {
                val d1 = async { runCatching { source.chartPage("GAME_ARCADE", PlaySource.CHART_TOP_SELLING_FREE, null) }.getOrNull() }
                val d2 = async { runCatching { source.chartPage("GAME_ACTION", PlaySource.CHART_TOP_SELLING_FREE, null) }.getOrNull() }
                val d3 = async { runCatching { source.chartPage("GAME", PlaySource.CHART_TOP_SELLING_FREE, null) }.getOrNull() }
                val r1 = d1.await(); val r2 = d2.await(); val r3 = d3.await()
                rawListings = (r1?.listings.orEmpty() + r2?.listings.orEmpty() + r3?.listings.orEmpty())
                nextToken = r1?.nextPageToken ?: r3?.nextPageToken
            }
            "editors_picks_games" -> {
                val streams = listOf("GAME_ARCADE", "GAME_ACTION", "GAME_CASUAL", "GAME_SPORTS")
                    .map { cat -> async { runCatching { source.categoryStreamClusters(cat) }.getOrDefault(emptyList()) } }
                    .awaitAll()
                    .flatten()
                val editors = streams.filter { it.title.contains("Editor", ignoreCase = true) }
                    .flatMap { it.listings }
                val topFree = runCatching {
                    source.chartPage("GAME", PlaySource.CHART_TOP_SELLING_FREE, null).listings
                }.getOrDefault(emptyList()).filter { it.data.rating >= 4.4f }
                rawListings = editors + topFree
            }
            "new_free_games" -> {
                val cats = listOf("GAME", "GAME_ACTION", "GAME_PUZZLE", "GAME_CASUAL", "GAME_STRATEGY", "GAME_SIMULATION")
                val clusters = cats.map { cat ->
                    async { runCatching { source.categoryStreamClusters(cat) }.getOrDefault(emptyList()) }
                }.awaitAll().flatten()
                val newOnes = clusters.filter { cl ->
                    cl.title.contains("New", ignoreCase = true) ||
                        cl.title.contains("first to play", ignoreCase = true) ||
                        cl.title.contains("Fresh", ignoreCase = true)
                }.flatMap { it.listings }
                val movers = async {
                    runCatching { source.chartPage("GAME", PlaySource.CHART_MOVERS_SHAKERS, null) }.getOrNull()
                }.await()
                rawListings = newOnes + movers?.listings.orEmpty()
                nextToken = movers?.nextPageToken
            }
            "arcade_collection:multiplayer" -> {
                val clusters = listOf("GAME_ACTION", "GAME_ARCADE", "GAME_RACING", "GAME_SPORTS", "GAME_STRATEGY")
                    .map { async { runCatching { source.categoryStreamClusters(it) }.getOrDefault(emptyList()) } }
                    .awaitAll().flatten()
                rawListings = clusters.filter { it.title.contains("Multiplayer", ignoreCase = true) }
                    .flatMap { it.listings }
            }
            "arcade_collection:puzzle" -> {
                val d1 = async { runCatching { source.chartPage("GAME_PUZZLE", PlaySource.CHART_TOP_SELLING_FREE, null) }.getOrNull() }
                val d2 = async { runCatching { source.chartPage("GAME_WORD", PlaySource.CHART_TOP_SELLING_FREE, null) }.getOrNull() }
                val r1 = d1.await(); val r2 = d2.await()
                rawListings = r1?.listings.orEmpty() + r2?.listings.orEmpty()
                nextToken = r1?.nextPageToken
            }
            "arcade_collection:cozy" -> {
                val d1 = async { runCatching { source.categoryStreamClusters("GAME_CASUAL") }.getOrDefault(emptyList()) }
                val d2 = async { runCatching { source.categoryStreamClusters("GAME_SIMULATION") }.getOrDefault(emptyList()) }
                val d3 = async { runCatching { source.chartPage("GAME_CASUAL", PlaySource.CHART_TOP_SELLING_FREE, null).listings }.getOrDefault(emptyList()) }
                val cl = d1.await() + d2.await()
                val relaxing = cl.filter {
                    it.title.contains("Animal", true) ||
                        it.title.contains("Offline", true) ||
                        it.title.contains("Simulation", true) ||
                        it.title.contains("Management", true)
                }.flatMap { it.listings }
                rawListings = relaxing + d3.await()
            }
            "arcade_collection:classics" -> {
                val genres = listOf("GAME", "GAME_ACTION", "GAME_ARCADE", "GAME_PUZZLE", "GAME_STRATEGY")
                val grossingPages = genres.map { cat ->
                    async {
                        runCatching {
                            source.chartPage(cat, PlaySource.CHART_TOP_GROSSING, null)
                        }.getOrNull()
                    }
                }.awaitAll()
                val primary = grossingPages.firstOrNull()
                nextToken = primary?.nextPageToken
                // Round-robin interleave across grossing genres so classics mix action, arcade, puzzle, and strategy
                val lists = grossingPages.map { it?.listings.orEmpty() }
                val interleaved = ArrayList<PlayListing>(80)
                val maxLen = lists.maxOfOrNull { it.size } ?: 0
                for (i in 0 until maxLen) {
                    lists.forEach { list -> if (i < list.size) interleaved += list[i] }
                }
                rawListings = interleaved.filter { it.data.rating >= 4.2f || it.data.rating == 0f }
            }
            "arcade_collection:updated" -> {
                val gameCats = listOf("GAME", "GAME_ACTION", "GAME_ADVENTURE", "GAME_STRATEGY", "GAME_PUZZLE")
                val clusters = gameCats.map { cat ->
                    async { runCatching { source.categoryStreamClusters(cat) }.getOrDefault(emptyList()) }
                }.awaitAll().flatten()
                val updated = clusters.filter {
                    it.title.contains("updated", true) ||
                        it.title.contains("Events", true) ||
                        it.title.contains("New", true)
                }.flatMap { it.listings }
                val m = async { runCatching { source.chartPage("GAME", PlaySource.CHART_MOVERS_SHAKERS, null) }.getOrNull() }.await()
                rawListings = updated + m?.listings.orEmpty()
                nextToken = m?.nextPageToken
            }
            else -> rawListings = emptyList()
        }
        val distinct = withContext(Dispatchers.Default) {
            rawListings.filter { it.data.packageName.isNotBlank() }.distinctBy { it.data.packageName }
        }
        val cached = cachedInfoMapFor(distinct.map { it.data.packageName })
        withContext(Dispatchers.Default) {
            val mappedApps = deduplicateFranchiseVariants(
                distinct.mapIndexed { idx, listing ->
                    val play = toAppInfo(listing, idx + 1)
                    overlay(cached[play.packageName] ?: play, play)
                        .also { detailCache[regionCacheKey(it.packageName)] = CachedDetail(it) }
                }.filter { isGeneralArcadeEligible(it) }
            ).map(::applyCachedSale)
            val apps = if (feed == "arcade_collection:classics") {
                mappedApps.sortedByDescending { showcasePopularityScore(it) }
            } else {
                mappedApps
            }
            BrowsePage(apps, nextToken)
        }
    }

    private fun isNonGameAppFeed(feed: String): Boolean {
        val lower = feed.lowercase(Locale.US)
        return lower == "top_free" ||
            lower == "top_paid" ||
            lower == "top_grossing" ||
            lower == "movers_shakers" ||
            lower.startsWith("apps_shelf:") ||
            lower == "today_shelf:dream_big" ||
            lower == "today_shelf:powered_by_ai" ||
            lower == "today_shelf:essential_daily" ||
            lower.startsWith("category:application:") ||
            lower.startsWith("chartrank:application:") ||
            ((lower.startsWith("age_rating:") || lower.startsWith("lang_apps:")) && !isGameTypedMetadataFeed(lower))
    }

    private suspend fun buildMetadataScopedFeed(
        feed: String,
        pageToken: String?,
        requiresGameOnly: Boolean,
        requiresAppOnly: Boolean
    ): BrowsePage = coroutineScope {
        val isAgeRating = feed.startsWith("age_rating:", ignoreCase = true)
        val payload = feed.substringAfter(':')
        val parts = payload.split('|')
        val requestedPrimary = decodeFeedToken(parts.getOrNull(0).orEmpty())
        val typeRaw = if (isAgeRating) parts.getOrNull(1).orEmpty() else parts.getOrNull(2).orEmpty()
        val rawCategory = decodeFeedToken(if (isAgeRating) parts.getOrNull(2).orEmpty() else parts.getOrNull(3).orEmpty())
        val isGame = requiresGameOnly ||
            typeRaw.equals(PlaySource.CONTENT_TYPE_GAME, ignoreCase = true) ||
            rawCategory.startsWith("GAME_", ignoreCase = true)
        val topLevelCat = if (isGame) PlaySource.CONTENT_TYPE_GAME else PlaySource.CONTENT_TYPE_APPLICATION
        val mappedCatId = mapPlayCategoryId(topLevelCat, rawCategory)

        val (rawListings, nextToken) = withContext(Dispatchers.IO) {
            if (pageToken != null) {
                val decodedToken = PlayPageToken.decode(pageToken)
                val paged = if (decodedToken?.first == "bundle") {
                    runCatching { source.categoryStreamPage(mappedCatId, pageToken) }.getOrNull()
                } else {
                    runCatching {
                        source.chartPage(topLevelCat, PlaySource.CHART_TOP_SELLING_FREE, pageToken)
                    }.getOrNull()
                }
                (paged?.listings.orEmpty() to paged?.nextPageToken)
            } else {
                val catChartDef = if (mappedCatId.isNotBlank() && !mappedCatId.equals(topLevelCat, ignoreCase = true)) {
                    async {
                        runCatching {
                            source.chartPage(mappedCatId, PlaySource.CHART_TOP_SELLING_FREE, null)
                        }.getOrNull()
                    }
                } else {
                    null
                }
                val catStreamDef = if (mappedCatId.isNotBlank() && !mappedCatId.equals(topLevelCat, ignoreCase = true)) {
                    async {
                        runCatching {
                            source.categoryStreamPage(mappedCatId, null)
                        }.getOrNull()
                    }
                } else {
                    null
                }
                val topChartDef = async {
                    runCatching {
                        source.chartPage(topLevelCat, PlaySource.CHART_TOP_SELLING_FREE, null)
                    }.getOrNull()
                }
                val catChart = catChartDef?.await()
                val catStream = catStreamDef?.await()
                val topChart = topChartDef.await()
                val combined = (
                    catChart?.listings.orEmpty() +
                        catStream?.listings.orEmpty() +
                        topChart?.listings.orEmpty()
                    ).distinctBy { it.data.packageName }
                val next = topChart?.nextPageToken ?: catChart?.nextPageToken ?: catStream?.nextPageToken
                combined to next
            }
        }

        if (rawListings.isEmpty()) return@coroutineScope BrowsePage()
        val cached = cachedInfoMapFor(rawListings.map { it.data.packageName })
        withContext(Dispatchers.Default) {
            val mapped = rawListings.mapIndexed { idx, listing ->
                val play = toAppInfo(listing, idx + 1)
                val base = cached[play.packageName]
                overlay(base ?: play, play).also { detailCache[regionCacheKey(it.packageName)] = CachedDetail(it) }
            }
            val allowKids = isAgeRating && normalizeAgeRatingTier(requestedPrimary) == "LOW"
            val eligible = when {
                requiresGameOnly && isFamilyFeed(feed) ->
                    deduplicateFranchiseVariants(mapped.filter { isGameOnly(it) })
                requiresGameOnly ->
                    deduplicateFranchiseVariants(mapped.filter { isGeneralArcadeEligible(it) })
                requiresAppOnly ->
                    deduplicateFranchiseVariants(
                        mapped.filter { isNonGameAppEligible(it, allowKids = allowKids) }
                    )
                else -> mapped
            }.distinctBy { it.packageName }

            val prioritized = if (isAgeRating) {
                prioritizeByAgeRatingTier(eligible, requestedPrimary)
            } else {
                prioritizeByLanguageCode(eligible, requestedPrimary)
            }
            BrowsePage(prioritized.map(::applyCachedSale), nextToken)
        }
    }

    private suspend fun buildCompositeAppsFeed(feed: String): BrowsePage = coroutineScope {
        val rawListings: List<PlayListing>
        var nextToken: String? = null
        when (feed.lowercase(Locale.US)) {
            "apps_shelf:essential" -> {
                val pinnedD = async {
                    fetchLiveListingsBatch(
                        listOf(
                            "com.zhiliaoapp.musically",
                            "com.openai.chatgpt",
                            "com.anthropic.claude",
                            "com.google.android.youtube",
                            "com.duolingo",
                            "com.lemon.lvoverseas",
                            "com.spotify.music",
                            "notion.id",
                            "com.whatsapp",
                            "com.google.android.apps.maps",
                            "org.telegram.messenger",
                            "com.pinterest"
                        )
                    )
                }
                val streamD = async {
                    runCatching { source.streamPage(PlaySource.STREAM_HOME, PlaySource.CONTENT_TYPE_APPLICATION, null) }.getOrNull()
                }
                val stream = streamD.await()
                rawListings = pinnedD.await() + stream?.listings.orEmpty()
                nextToken = stream?.nextPageToken
            }
            "apps_shelf:missed" -> {
                val pinnedD = async {
                    fetchLiveListingsBatch(
                        listOf(
                            "com.letterboxd.letterboxd",
                            "com.adobe.lrmobile",
                            "com.vsco.cam",
                            "com.niksoftware.snapseed",
                            "com.dayoneapp.dayone",
                            "com.finch.finch",
                            "md.obsidian",
                            "au.com.shiftyjelly.pocketcasts",
                            "cc.forestapp",
                            "com.goodreads"
                        )
                    )
                }
                val artD = async { runCatching { source.chartPage("ART_AND_DESIGN", PlaySource.CHART_TOP_SELLING_FREE, null) }.getOrNull() }
                val photoD = async { runCatching { source.chartPage("PHOTOGRAPHY", PlaySource.CHART_TOP_SELLING_FREE, null) }.getOrNull() }
                val prodD = async { runCatching { source.chartPage("PRODUCTIVITY", PlaySource.CHART_TOP_SELLING_FREE, null) }.getOrNull() }
                rawListings = pinnedD.await() +
                    artD.await()?.listings.orEmpty() +
                    photoD.await()?.listings.orEmpty() +
                    prodD.await()?.listings.orEmpty()
                nextToken = artD.await()?.nextPageToken ?: photoD.await()?.nextPageToken ?: prodD.await()?.nextPageToken
            }
            "apps_shelf:latest_finds" -> {
                val pinnedD = async {
                    fetchLiveListingsBatch(
                        listOf(
                            "com.shazam.android",
                            "com.x8bit.bitwarden",
                            "org.mozilla.firefox",
                            "net.protonvpn.android",
                            "com.duolingo.math",
                            "com.niksoftware.snapseed",
                            "com.goodnotes.android",
                            "com.perplexity.app.android",
                            "ai.perplexity.app.android",
                            "notion.id"
                        )
                    )
                }
                val moversD = async { runCatching { source.chartPage(PlaySource.CONTENT_TYPE_APPLICATION, PlaySource.CHART_MOVERS_SHAKERS, null) }.getOrNull() }
                val homeD = async { runCatching { source.categoryStreamClusters(PlaySource.CONTENT_TYPE_APPLICATION) }.getOrDefault(emptyList()) }
                val newClusters = homeD.await().filter { cl ->
                    cl.title.contains("New", true) || cl.title.contains("Fresh", true) || cl.title.contains("Trending", true)
                }.flatMap { it.listings }
                val movers = moversD.await()
                rawListings = pinnedD.await() + newClusters + movers?.listings.orEmpty()
                nextToken = movers?.nextPageToken
            }
            "apps_shelf:editors_choice" -> {
                val pinnedD = async {
                    fetchLiveListingsBatch(
                        listOf(
                            "com.duolingo",
                            "com.canva.editor",
                            "com.spotify.music",
                            "com.adobe.lrmobile",
                            "notion.id",
                            "com.letterboxd.letterboxd",
                            "com.headspace.android",
                            "com.strava",
                            "com.calm.android",
                            "com.todoist"
                        )
                    )
                }
                val ecD = async { runCatching { source.streamPage(PlaySource.STREAM_EDITOR_CHOICE, PlaySource.CONTENT_TYPE_APPLICATION, null) }.getOrNull() }
                rawListings = pinnedD.await() + ecD.await()?.listings.orEmpty()
                nextToken = ecD.await()?.nextPageToken
            }
            "apps_shelf:freshly_updated" -> {
                val paidD = async { runCatching { source.chartPage(PlaySource.CONTENT_TYPE_APPLICATION, PlaySource.CHART_TOP_SELLING_PAID, null) }.getOrNull() }
                val toolsD = async { runCatching { source.chartPage("TOOLS", PlaySource.CHART_TOP_SELLING_FREE, null) }.getOrNull() }
                val photoD = async { runCatching { source.chartPage("PHOTOGRAPHY", PlaySource.CHART_TOP_SELLING_FREE, null) }.getOrNull() }
                val paid = paidD.await()?.listings.orEmpty()
                val tools = toolsD.await()?.listings.orEmpty()
                val photo = photoD.await()?.listings.orEmpty()
                // Interleave real Play paid apps (showing real prices like $4.99) with recently updated utilities/creative tools
                val interleaved = ArrayList<PlayListing>(36)
                val maxLen = maxOf(paid.size, tools.size, photo.size)
                for (i in 0 until maxLen) {
                    if (i < paid.size) interleaved += paid[i]
                    if (i < photo.size) interleaved += photo[i]
                    if (i < tools.size) interleaved += tools[i]
                }
                rawListings = interleaved
                nextToken = paidD.await()?.nextPageToken ?: toolsD.await()?.nextPageToken
            }
            "apps_shelf:popular" -> {
                val pinnedD = async {
                    fetchLiveListingsBatch(
                        listOf(
                            "com.instagram.android",
                            "com.microsoft.office.outlook",
                            "com.facebook.katana",
                            "com.reddit.frontpage",
                            "com.instagram.barcelona",
                            "com.snapchat.android",
                            "com.twitter.android",
                            "com.linkedin.android",
                            "us.zoom.videomeetings"
                        )
                    )
                }
                val socialD = async { runCatching { source.chartPage("SOCIAL", PlaySource.CHART_TOP_SELLING_FREE, null) }.getOrNull() }
                val commD = async { runCatching { source.chartPage("COMMUNICATION", PlaySource.CHART_TOP_SELLING_FREE, null) }.getOrNull() }
                rawListings = pinnedD.await() + socialD.await()?.listings.orEmpty() + commD.await()?.listings.orEmpty()
                nextToken = socialD.await()?.nextPageToken
            }
            "apps_shelf:ai_apps" -> {
                val pinnedD = async {
                    fetchLiveListingsBatch(
                        listOf(
                            "com.google.android.apps.bard",
                            "com.openai.chatgpt",
                            "com.anthropic.claude",
                            "ai.x.grok",
                            "com.microsoft.copilot",
                            "ai.perplexity.app.android",
                            "com.picsart.studio",
                            "com.canva.editor",
                            "com.goodnotes.android"
                        )
                    )
                }
                val searchD = async { runCatching { source.searchPage("AI assistant chat", null) }.getOrNull() }
                rawListings = pinnedD.await() + searchD.await()?.listings.orEmpty()
                nextToken = searchD.await()?.nextPageToken
            }
            "apps_shelf:pop_culture" -> {
                val pinnedD = async {
                    fetchLiveListingsBatch(
                        listOf(
                            "com.discord",
                            "com.google.android.youtube",
                            "com.pinterest",
                            "com.letterboxd.letterboxd",
                            "tv.twitch.android.app",
                            "tunein.player",
                            "com.clearchannel.iheartradio.controller",
                            "com.netflix.mediaclient",
                            "com.imdb.mobile"
                        )
                    )
                }
                val entD = async { runCatching { source.chartPage("ENTERTAINMENT", PlaySource.CHART_TOP_SELLING_FREE, null) }.getOrNull() }
                val musicD = async { runCatching { source.chartPage("MUSIC_AND_AUDIO", PlaySource.CHART_TOP_SELLING_FREE, null) }.getOrNull() }
                rawListings = pinnedD.await() + entD.await()?.listings.orEmpty() + musicD.await()?.listings.orEmpty()
                nextToken = entD.await()?.nextPageToken
            }
            "apps_shelf:better_day" -> {
                val pinnedD = async {
                    fetchLiveListingsBatch(
                        listOf(
                            "com.dropbox.android",
                            "notion.id",
                            "com.todoist",
                            "com.ticktick.task",
                            "md.obsidian",
                            "com.trello",
                            "com.microsoft.todos",
                            "com.google.android.keep",
                            "com.evernote"
                        )
                    )
                }
                val prodD = async { runCatching { source.chartPage("PRODUCTIVITY", PlaySource.CHART_TOP_SELLING_FREE, null) }.getOrNull() }
                rawListings = pinnedD.await() + prodD.await()?.listings.orEmpty()
                nextToken = prodD.await()?.nextPageToken
            }
            "apps_shelf:fitness" -> {
                val pinnedD = async {
                    fetchLiveListingsBatch(
                        listOf(
                            "com.strava",
                            "se.perigee.android.seven",
                            "com.nike.ntc",
                            "com.myfitnesspal.android",
                            "com.calm.android",
                            "com.getsomeheadspace.android",
                            "com.runtastic.android",
                            "com.alltrails.alltrails",
                            "com.fitbit.FitbitMobile"
                        )
                    )
                }
                val healthD = async { runCatching { source.chartPage("HEALTH_AND_FITNESS", PlaySource.CHART_TOP_SELLING_FREE, null) }.getOrNull() }
                rawListings = pinnedD.await() + healthD.await()?.listings.orEmpty()
                nextToken = healthD.await()?.nextPageToken
            }
            else -> rawListings = emptyList()
        }
        val distinct = withContext(Dispatchers.Default) {
            rawListings.filter { it.data.packageName.isNotBlank() }.distinctBy { it.data.packageName }
        }
        val cached = cachedInfoMapFor(distinct.map { it.data.packageName })
        withContext(Dispatchers.Default) {
            val mappedApps = deduplicateFranchiseVariants(
                distinct.mapIndexed { idx, listing ->
                    val play = toAppInfo(listing, idx + 1)
                    overlay(cached[play.packageName] ?: play, play)
                        .also { detailCache[regionCacheKey(it.packageName)] = CachedDetail(it) }
                }.filter { isNonGameAppEligible(it) }
            ).map(::applyCachedSale)
            BrowsePage(mappedApps, nextToken)
        }
    }

    /**
     * Fetches live Play game listings in parallel bounded by `Semaphore(3)` so Games
     * shelves never burst `gplayapi`.
     */
    private suspend fun fetchGameListingsBatch(packageNames: List<String>): List<PlayListing> = coroutineScope {
        val distinct = packageNames.distinct()
        runCatching { source.warmAuthenticatedOffers(distinct) }
        val gate = Semaphore(3)
        distinct.map { pkg ->
            async(Dispatchers.IO) {
                gate.withPermit {
                    runCatching { source.webMetadataListing(pkg) }.getOrNull()
                }
            }
        }.awaitAll().filterNotNull()
    }

    private data class InstalledGameSeed(
        val packageName: String,
        val label: String,
        val category: String
    )

    /**
     * Safely queries launchable game packages installed on the device via [PackageManager],
     * [InstalledPackageMonitor], and Room without throwing on any OEM / sandbox restriction.
     */
    private suspend fun discoverInstalledGameSeeds(): List<InstalledGameSeed> = withContext(Dispatchers.IO) {
        val pm = appContext.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolvedActivities = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(launcherIntent, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(launcherIntent, 0)
            }
        }.getOrDefault(emptyList())

        val launchableFromMonitor = InstalledPackageMonitor.launchablePackages.value
        val candidatePkgs = LinkedHashMap<String, String>()
        val flaggedGames = ArrayList<InstalledGameSeed>()

        for (ri in resolvedActivities) {
            val actInfo = ri.activityInfo ?: continue
            val pkg = actInfo.packageName?.takeIf { it.isNotBlank() && it != appContext.packageName } ?: continue
            val appInfo = actInfo.applicationInfo
            val label = runCatching { ri.loadLabel(pm).toString() }.getOrNull()?.trim().orEmpty()
            candidatePkgs.putIfAbsent(pkg, label)
            if (appInfo != null) {
                @Suppress("DEPRECATION")
                val isGameFlag = (appInfo.flags and ApplicationInfo.FLAG_IS_GAME) != 0
                val isGameCat = appInfo.category == ApplicationInfo.CATEGORY_GAME
                if (isGameCat || isGameFlag) {
                    flaggedGames += InstalledGameSeed(
                        packageName = pkg,
                        label = label.ifBlank { pkg.substringAfterLast('.') },
                        category = ""
                    )
                }
            }
        }

        for (pkg in launchableFromMonitor) {
            if (pkg.isNotBlank() && pkg != appContext.packageName) {
                candidatePkgs.putIfAbsent(pkg, "")
            }
        }

        val allPkgs = candidatePkgs.keys.toList()
        val roomGames = if (allPkgs.isNotEmpty()) {
            allPkgs.chunked(500)
                .flatMap { chunk -> runCatching { appDao.byPackages(chunk) }.getOrDefault(emptyList()) }
                .map { entityToInfo(it) }
                .filter { isGameOnly(it) }
                .associateBy { it.packageName }
        } else {
            emptyMap()
        }

        val merged = LinkedHashMap<String, InstalledGameSeed>()
        for ((pkg, game) in roomGames) {
            merged[pkg] = InstalledGameSeed(
                packageName = pkg,
                label = game.name.ifBlank { candidatePkgs[pkg].orEmpty() },
                category = game.category
            )
        }
        for (flagged in flaggedGames) {
            merged.putIfAbsent(flagged.packageName, flagged)
        }
        merged.values.take(4)
    }

    private suspend fun buildCompositeGamesFeed(feed: String): BrowsePage = coroutineScope {
        val gate = Semaphore(3)
        val rawListings: List<PlayListing>
        var nextToken: String? = null
        var excludeSeedPackages: Set<String> = emptySet()

        when (feed.lowercase(Locale.US)) {
            "games_shelf:what_were_playing" -> {
                val pinnedD = async {
                    fetchGameListingsBatch(
                        listOf(
                            "com.supercell.brawlstars",
                            "com.HoYoverse.Nap",
                            "com.miHoYo.GenshinImpact",
                            "com.innersloth.spacemafia",
                            "com.roblox.robloxmobile",
                            "com.kurogame.wutheringwaves",
                            "com.supercell.clashroyale",
                            "com.ea.gp.fifamobile",
                            "com.nianticlabs.pokemongo",
                            "com.activision.callofduty.shooter",
                            "com.riotgames.league.wildrift",
                            "com.levelinfinite.sgameGlobal"
                        )
                    )
                }
                val clustersD = async {
                    gate.withPermit {
                        runCatching { source.categoryStreamClusters(PlaySource.CONTENT_TYPE_GAME) }
                            .getOrDefault(emptyList())
                    }
                }
                val chartD = async {
                    gate.withPermit {
                        runCatching {
                            source.chartPage(PlaySource.CONTENT_TYPE_GAME, PlaySource.CHART_TOP_GROSSING, null)
                        }.getOrNull()
                    }
                }
                val streamListings = clustersD.await()
                    .filter { cl ->
                        cl.title.contains("Editor", ignoreCase = true) ||
                            cl.title.contains("Play", ignoreCase = true) ||
                            cl.title.contains("Popular", ignoreCase = true) ||
                            cl.title.contains("Featured", ignoreCase = true)
                    }
                    .flatMap { it.listings }
                    .ifEmpty { clustersD.await().flatMap { it.listings } }
                val chart = chartD.await()
                rawListings = pinnedD.await() + streamListings + chart?.listings.orEmpty()
                nextToken = chart?.nextPageToken
            }

            "games_shelf:recent_downloads" -> {
                val installedSeeds = discoverInstalledGameSeeds()
                if (installedSeeds.isNotEmpty()) {
                    excludeSeedPackages = installedSeeds.mapTo(HashSet()) { it.packageName }
                    val seedResults = installedSeeds.take(2).map { seed ->
                        async(Dispatchers.IO) {
                            val resolvedCat = seed.category.takeIf { it.isNotBlank() } ?: gate.withPermit {
                                runCatching { source.webMetadataListing(seed.packageName)?.data?.category }
                                    .getOrNull()
                                    .orEmpty()
                            }
                            val catListings = if (resolvedCat.isNotBlank()) {
                                gate.withPermit {
                                    runCatching { source.categoryStreamPage(resolvedCat, null).listings }
                                        .getOrDefault(emptyList())
                                }
                            } else {
                                emptyList()
                            }
                            val searchListings = if (seed.label.isNotBlank()) {
                                gate.withPermit {
                                    runCatching { source.searchPage("${seed.label} games", null).listings }
                                        .getOrDefault(emptyList())
                                }
                            } else {
                                emptyList()
                            }
                            catListings + searchListings
                        }
                    }.awaitAll().flatten()

                    val fallbackChart = if (seedResults.size < 12) {
                        gate.withPermit {
                            runCatching {
                                source.chartPage(PlaySource.CONTENT_TYPE_GAME, PlaySource.CHART_TOP_GROSSING, null)
                            }.getOrNull()
                        }
                    } else null
                    rawListings = seedResults + fallbackChart?.listings.orEmpty()
                    nextToken = fallbackChart?.nextPageToken
                } else {
                    val pinnedD = async {
                        fetchGameListingsBatch(
                            listOf(
                                "com.kiloo.subwaysurf",
                                "com.supercell.clashofclans",
                                "com.scopely.monopolygo",
                                "com.dreamgames.royalmatch",
                                "com.king.candycrushsaga",
                                "com.tencent.ig",
                                "com.dts.freefireth",
                                "com.roblox.robloxmobile",
                                "com.gameloft.android.ANMP.GloftA9HM",
                                "com.supercell.brawlstars",
                                "com.robtopx.geometryjumplite",
                                "com.firsttouchgames.dls7"
                            )
                        )
                    }
                    val grossingD = async {
                        gate.withPermit {
                            runCatching {
                                source.chartPage(PlaySource.CONTENT_TYPE_GAME, PlaySource.CHART_TOP_GROSSING, null)
                            }.getOrNull()
                        }
                    }
                    val grossing = grossingD.await()
                    rawListings = pinnedD.await() + grossing?.listings.orEmpty()
                    nextToken = grossing?.nextPageToken
                }
            }

            "games_shelf:more_you_might_like" -> {
                val pinnedD = async {
                    fetchGameListingsBatch(
                        listOf(
                            "com.HoYoverse.hkrpgoversea",
                            "com.supercell.squad",
                            "com.devsisters.ck",
                            "com.bandainamcoent.dblegends_ww",
                            "com.playrix.gardenscapes",
                            "com.playrix.township",
                            "com.miniclip.eightballpool",
                            "com.gof.global",
                            "com.lilithgames.afk2.gp",
                            "com.netmarble.sololv",
                            "com.igg.android.lordsmobile",
                            "com.plarium.raidlegends"
                        )
                    )
                }
                val rpgD = async {
                    gate.withPermit {
                        runCatching { source.categoryStreamPage("GAME_ROLE_PLAYING", null) }.getOrNull()
                    }
                }
                val advD = async {
                    gate.withPermit {
                        runCatching { source.categoryStreamPage("GAME_ADVENTURE", null) }.getOrNull()
                    }
                }
                val simD = async {
                    gate.withPermit {
                        runCatching { source.chartPage("GAME_SIMULATION", PlaySource.CHART_TOP_SELLING_FREE, null) }.getOrNull()
                    }
                }
                val rpg = rpgD.await()
                val adv = advD.await()
                val sim = simD.await()
                rawListings = pinnedD.await() + rpg?.listings.orEmpty() + adv?.listings.orEmpty() + sim?.listings.orEmpty()
                nextToken = rpg?.nextPageToken ?: adv?.nextPageToken
            }

            "games_shelf:blasts_from_the_past" -> {
                val classicsD = async {
                    fetchGameListingsBatch(
                        listOf(
                            "com.fingersoft.hillclimb",
                            "com.pikpok.dr2.play",
                            "com.sidheinteractive.sif.DR",
                            "com.imangi.templerun",
                            "com.imangi.templerun2",
                            "com.kiloo.subwaysurf",
                            "com.ea.game.pvzfree_row",
                            "com.ea.game.pvzfree_na",
                            "com.halfbrick.fruitninjafree",
                            "com.halfbrick.jetpackjoyride",
                            "com.nekki.shadowfight",
                            "com.zeptolab.ctr.ads",
                            "com.zeptolab.ctr2.f2p.google",
                            "com.rovio.baba",
                            "com.robtopx.geometryjumplite",
                            "com.ea.games.r3_row",
                            "com.supercell.clashofclans",
                            "com.miniclip.eightballpool"
                        )
                    )
                }
                val arcadeFallbackD = async {
                    gate.withPermit {
                        runCatching { source.chartPage("GAME_ARCADE", PlaySource.CHART_TOP_GROSSING, null) }.getOrNull()
                    }
                }
                val fallback = arcadeFallbackD.await()
                rawListings = classicsD.await() + fallback?.listings.orEmpty()
                nextToken = fallback?.nextPageToken
            }

            "games_shelf:best_of_whats_hot" -> {
                val moversD = async {
                    gate.withPermit {
                        runCatching { source.chartPage(PlaySource.CONTENT_TYPE_GAME, PlaySource.CHART_MOVERS_SHAKERS, null) }.getOrNull()
                    }
                }
                val grossingD = async {
                    gate.withPermit {
                        runCatching { source.chartPage(PlaySource.CONTENT_TYPE_GAME, PlaySource.CHART_TOP_GROSSING, null) }.getOrNull()
                    }
                }
                val clustersD = async {
                    gate.withPermit {
                        runCatching { source.categoryStreamClusters(PlaySource.CONTENT_TYPE_GAME) }.getOrDefault(emptyList())
                    }
                }
                val movers = moversD.await()
                val grossing = grossingD.await()
                val hotClusters = clustersD.await()
                    .filter { cl ->
                        cl.title.contains("Trending", true) ||
                            cl.title.contains("Hot", true) ||
                            cl.title.contains("Popular", true)
                    }
                    .flatMap { it.listings }
                rawListings = movers?.listings.orEmpty() + hotClusters + grossing?.listings.orEmpty()
                nextToken = movers?.nextPageToken ?: grossing?.nextPageToken
            }

            "games_shelf:new_updates" -> {
                val gameCats = listOf("GAME", "GAME_ACTION", "GAME_STRATEGY", "GAME_ROLE_PLAYING")
                val clusters = gameCats.map { cat ->
                    async {
                        gate.withPermit {
                            runCatching { source.categoryStreamClusters(cat) }.getOrDefault(emptyList())
                        }
                    }
                }.awaitAll().flatten()
                val updatedClusters = clusters.filter { cl ->
                    cl.title.contains("updated", ignoreCase = true) ||
                        cl.title.contains("Events", ignoreCase = true) ||
                        cl.title.contains("Update", ignoreCase = true) ||
                        cl.title.contains("Season", ignoreCase = true) ||
                        cl.title.contains("New", ignoreCase = true)
                }.flatMap { it.listings }
                val movers = gate.withPermit {
                    runCatching { source.chartPage(PlaySource.CONTENT_TYPE_GAME, PlaySource.CHART_MOVERS_SHAKERS, null) }.getOrNull()
                }
                rawListings = updatedClusters + movers?.listings.orEmpty()
                nextToken = movers?.nextPageToken
            }

            "games_shelf:new_games_we_love" -> {
                val paidD = async {
                    gate.withPermit {
                        runCatching {
                            source.chartPage(PlaySource.CONTENT_TYPE_GAME, PlaySource.CHART_TOP_SELLING_PAID, null)
                        }.getOrNull()
                    }
                }
                val paidAndFreshSeedsD = async {
                    fetchGameListingsBatch(
                        listOf(
                            "com.playstack.balatro.android",
                            "com.mojang.minecraftpe",
                            "com.chucklefish.stardewvalley",
                            "com.ninjakiwi.bloonstd6",
                            "com.Playdigious.DeadCells.Mobile",
                            "com.supercell.squad",
                            "com.lilithgames.afk2.gp",
                            "com.netmarble.sololv",
                            "com.kurogame.wutheringwaves",
                            "com.HoYoverse.Nap"
                        )
                    )
                }
                val clustersD = async {
                    gate.withPermit {
                        runCatching { source.categoryStreamClusters(PlaySource.CONTENT_TYPE_GAME) }.getOrDefault(emptyList())
                    }
                }
                val moversD = async {
                    gate.withPermit {
                        runCatching { source.chartPage(PlaySource.CONTENT_TYPE_GAME, PlaySource.CHART_MOVERS_SHAKERS, null) }.getOrNull()
                    }
                }

                val paidChart = paidD.await()
                val seedListings = paidAndFreshSeedsD.await()
                val newClusters = clustersD.await()
                    .filter { cl ->
                        cl.title.contains("New", true) ||
                            cl.title.contains("first to play", true) ||
                            cl.title.contains("Fresh", true) ||
                            cl.title.contains("Indie", true)
                    }
                    .flatMap { it.listings }
                val movers = moversD.await()

                val allPaid = (paidChart?.listings.orEmpty() + seedListings.filter { !it.data.free && it.data.price.isNotBlank() })
                    .distinctBy { it.data.packageName }
                val allFreshFree = (newClusters + seedListings.filter { it.data.free } + movers?.listings.orEmpty())
                    .distinctBy { it.data.packageName }

                val interleaved = ArrayList<PlayListing>(allPaid.size + allFreshFree.size)
                var pi = 0
                var fi = 0
                while (pi < allPaid.size || fi < allFreshFree.size) {
                    if (fi < allFreshFree.size) interleaved += allFreshFree[fi++]
                    if (pi < allPaid.size) interleaved += allPaid[pi++]
                    if (fi < allFreshFree.size) interleaved += allFreshFree[fi++]
                }
                rawListings = interleaved
                nextToken = paidChart?.nextPageToken ?: movers?.nextPageToken
            }

            "games_shelf:indie_games_we_love" -> {
                val indieSeedsD = async {
                    fetchGameListingsBatch(
                        listOf(
                            "com.poncle.vampiresurvivors",
                            "com.noodlecake.altosodyssey",
                            "com.noodlecake.altosadventure",
                            "com.playstack.balatro.android",
                            "com.chucklefish.stardewvalley",
                            "com.Playdigious.DeadCells.Mobile",
                            "com.ustwo.monumentvalley2",
                            "nz.co.codepoint.minimetro",
                            "com.Ironhidegames.android.kingdomrush",
                            "com.kleientertainment.doNotStarvePocket",
                            "com.devolverdigital.reigns",
                            "com.bscotch.crashlands",
                            "com.playdead.limbo.full",
                            "com.frogmind.badland",
                            "midjiwan.ao.aok",
                            "com.tgc.sky.android"
                        )
                    )
                }
                val indieSearchD = async {
                    gate.withPermit {
                        runCatching { source.searchPage("indie games", null) }.getOrNull()
                    }
                }
                val search = indieSearchD.await()
                rawListings = indieSeedsD.await() + search?.listings.orEmpty()
                nextToken = search?.nextPageToken
            }

            else -> rawListings = emptyList()
        }

        val distinct = withContext(Dispatchers.Default) {
            rawListings.filter { it.data.packageName.isNotBlank() }.distinctBy { it.data.packageName }
        }
        val cached = cachedInfoMapFor(distinct.map { it.data.packageName })
        withContext(Dispatchers.Default) {
            val mappedApps = deduplicateFranchiseVariants(
                distinct.mapIndexed { idx, listing ->
                    val play = toAppInfo(listing, idx + 1)
                    overlay(cached[play.packageName] ?: play, play)
                        .also { detailCache[regionCacheKey(it.packageName)] = CachedDetail(it) }
                }.filter { isGeneralArcadeEligible(it) }
            ).map(::applyCachedSale)

            val filtered = if (excludeSeedPackages.isNotEmpty()) {
                val nonInstalled = mappedApps.filterNot { it.packageName in excludeSeedPackages }
                if (nonInstalled.size >= 9) nonInstalled else mappedApps
            } else {
                mappedApps
            }
            BrowsePage(filtered, nextToken)
        }
    }

    private suspend fun fetchTodayListingsBatch(
        gate: Semaphore,
        packageNames: List<String>
    ): List<PlayListing> = coroutineScope {
        val distinct = packageNames.distinct()
        runCatching { source.warmAuthenticatedOffers(distinct) }
        distinct.map { pkg ->
            async(Dispatchers.IO) {
                gate.withPermit {
                    runCatching { source.webMetadataListing(pkg) }.getOrNull()
                }
            }
        }.awaitAll().filterNotNull()
    }

    private suspend fun buildCompositeTodayFeed(feed: String): BrowsePage = coroutineScope {
        val gate = Semaphore(3)
        val rawListings: List<PlayListing>
        var nextToken: String? = null
        val isArcade = feed.equals("today_shelf:discover_arcade", ignoreCase = true)

        when (feed.lowercase(Locale.US)) {
            "today_shelf:dream_big" -> {
                val pinnedD = async {
                    fetchTodayListingsBatch(
                        gate,
                        listOf(
                            "com.canva.editor",
                            "com.adobe.lrmobile",
                            "notion.id",
                            "com.lemon.lvoverseas",
                            "com.duolingo",
                            "md.obsidian",
                            "com.goodnotes.android",
                            "com.spotify.music",
                            "com.calm.android",
                            "com.getsomeheadspace.android",
                            "com.dayoneapp.dayone",
                            "com.finch.finch",
                            "com.todoist",
                            "com.bandlab.bandlab",
                            "org.khanacademy.android",
                            "com.adsk.sketchbook"
                        )
                    )
                }
                val artD = async {
                    gate.withPermit {
                        runCatching { source.chartPage("ART_AND_DESIGN", PlaySource.CHART_TOP_SELLING_FREE, null) }.getOrNull()
                    }
                }
                val prodD = async {
                    gate.withPermit {
                        runCatching { source.chartPage("PRODUCTIVITY", PlaySource.CHART_TOP_SELLING_FREE, null) }.getOrNull()
                    }
                }
                val artChart = artD.await()
                val prodChart = prodD.await()
                rawListings = pinnedD.await() + artChart?.listings.orEmpty() + prodChart?.listings.orEmpty()
                nextToken = artChart?.nextPageToken ?: prodChart?.nextPageToken
            }

            "today_shelf:discover_arcade" -> {
                val pinnedD = async {
                    fetchTodayListingsBatch(
                        gate,
                        listOf(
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
                            "com.tgc.sky.android",
                            "com.noodlecake.altosadventure",
                            "com.kleientertainment.doNotStarvePocket"
                        )
                    )
                }
                val arcadeChartD = async {
                    gate.withPermit {
                        runCatching { source.chartPage("GAME_ARCADE", PlaySource.CHART_TOP_SELLING_FREE, null) }.getOrNull()
                    }
                }
                val streamD = async {
                    gate.withPermit {
                        runCatching { source.streamPage(PlaySource.STREAM_PREMIUM_GAMES, PlaySource.CONTENT_TYPE_GAME, null) }.getOrNull()
                    }
                }
                val arcadeChart = arcadeChartD.await()
                rawListings = pinnedD.await() + arcadeChart?.listings.orEmpty() + streamD.await()?.listings.orEmpty()
                nextToken = arcadeChart?.nextPageToken
            }

            "today_shelf:powered_by_ai" -> {
                val pinnedD = async {
                    fetchTodayListingsBatch(
                        gate,
                        listOf(
                            "com.openai.chatgpt",
                            "com.google.android.apps.bard",
                            "ai.perplexity.app.android",
                            "com.perplexity.app.android",
                            "com.anthropic.claude",
                            "com.microsoft.copilot",
                            "ai.x.grok",
                            "com.deepseek.chat",
                            "com.canva.editor",
                            "com.picsart.studio",
                            "com.lemon.lvoverseas",
                            "notion.id",
                            "com.duolingo",
                            "com.adobe.lrmobile",
                            "com.grammarly.android.keyboard"
                        )
                    )
                }
                val searchD = async {
                    gate.withPermit {
                        runCatching { source.searchPage("AI assistant chat", null) }.getOrNull()
                    }
                }
                val prodD = async {
                    gate.withPermit {
                        runCatching { source.chartPage("PRODUCTIVITY", PlaySource.CHART_TOP_SELLING_FREE, null) }.getOrNull()
                    }
                }
                val prodChart = prodD.await()
                rawListings = pinnedD.await() + searchD.await()?.listings.orEmpty() + prodChart?.listings.orEmpty()
                nextToken = prodChart?.nextPageToken
            }

            "today_shelf:essential_daily" -> {
                val pinnedD = async {
                    fetchTodayListingsBatch(
                        gate,
                        listOf(
                            "com.strava",
                            "com.calm.android",
                            "com.todoist",
                            "com.ticktick.task",
                            "com.google.android.apps.maps",
                            "com.spotify.music",
                            "com.shazam.android",
                            "com.alltrails.alltrails",
                            "com.myfitnesspal.android",
                            "com.dayoneapp.dayone",
                            "com.finch.finch",
                            "com.x8bit.bitwarden",
                            "org.mozilla.firefox",
                            "com.dropbox.android",
                            "com.whatsapp",
                            "com.getsomeheadspace.android"
                        )
                    )
                }
                val toolsD = async {
                    gate.withPermit {
                        runCatching { source.chartPage("TOOLS", PlaySource.CHART_TOP_SELLING_FREE, null) }.getOrNull()
                    }
                }
                val healthD = async {
                    gate.withPermit {
                        runCatching { source.chartPage("HEALTH_AND_FITNESS", PlaySource.CHART_TOP_SELLING_FREE, null) }.getOrNull()
                    }
                }
                val toolsChart = toolsD.await()
                rawListings = pinnedD.await() + toolsChart?.listings.orEmpty() + healthD.await()?.listings.orEmpty()
                nextToken = toolsChart?.nextPageToken
            }

            else -> rawListings = emptyList()
        }

        val distinct = withContext(Dispatchers.Default) {
            rawListings.filter { it.data.packageName.isNotBlank() }.distinctBy { it.data.packageName }
        }
        val cached = cachedInfoMapFor(distinct.map { it.data.packageName })
        withContext(Dispatchers.Default) {
            val mappedApps = deduplicateFranchiseVariants(
                distinct.mapIndexed { idx, listing ->
                    val play = toAppInfo(listing, idx + 1)
                    overlay(cached[play.packageName] ?: play, play)
                        .also { detailCache[regionCacheKey(it.packageName)] = CachedDetail(it) }
                }.filter { app ->
                    if (isArcade) isGeneralArcadeEligible(app) else isNonGameAppEligible(app)
                }
            ).map(::applyCachedSale)
            BrowsePage(mappedApps, nextToken)
        }
    }

    private fun isFamilyFeed(feed: String): Boolean {
        val lower = feed.lowercase(Locale.US)
        return lower.contains("family") || lower.contains("educational")
    }

    private fun isGameFeed(feed: String): Boolean {
        val lower = feed.lowercase(Locale.US)
        return lower == "arcade" ||
            lower == "top_free_games" ||
            lower == "top_paid_games" ||
            lower == "top_arcade_games" ||
            lower == "top_grossing_games" ||
            lower == "movers_shakers_games" ||
            lower == "new_free_games" ||
            lower == "editors_picks_games" ||
            lower.startsWith("arcade_collection:") ||
            lower.startsWith("games_shelf:") ||
            lower == "today_shelf:discover_arcade" ||
            lower.startsWith("category:game:") ||
            lower.startsWith("chartrank:game:") ||
            ((lower.startsWith("age_rating:") || lower.startsWith("lang_apps:")) && isGameTypedMetadataFeed(lower)) ||
            lower.startsWith("game_")
    }

    private fun isGameTypedMetadataFeed(lowerFeed: String): Boolean {
        val payload = lowerFeed.substringAfter(':')
        val parts = payload.split('|')
        val typeToken = if (lowerFeed.startsWith("age_rating:")) {
            parts.getOrNull(1).orEmpty().trim()
        } else {
            parts.getOrNull(2).orEmpty().trim()
        }
        val catToken = if (lowerFeed.startsWith("age_rating:")) {
            parts.getOrNull(2).orEmpty().trim()
        } else {
            parts.getOrNull(3).orEmpty().trim()
        }
        return typeToken == "game" || catToken == "game" || catToken.startsWith("game_")
    }

    /**
     * Live Play search helper for the Search tab: tries [searchLive] first and
     * falls back to [search], returning deduplicated, install-state resolved rows.
     */
    suspend fun searchPlayDirect(query: String, limit: Int = 20): List<AppInfo> {
        val trimmed = query.trim()
        if (trimmed.isEmpty() || limit <= 0) return emptyList()
        val live = runCatching { searchLive(trimmed).apps }.getOrDefault(emptyList())
        val raw = if (live.isNotEmpty()) live else runCatching { search(trimmed) }.getOrDefault(emptyList())
        return withContext(Dispatchers.Default) {
            raw.asSequence()
                .filter { it.packageName.isNotBlank() }
                .distinctBy { it.packageName }
                .take(limit)
                .map { fallback.resolveInstallState(applyCachedSale(it)) }
                .toList()
        }
    }

    override suspend fun searchLive(query: String, pageToken: String?): BrowsePage {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return BrowsePage()
        withContext(Dispatchers.IO) {
            ensurePricingContextCurrent()
            loadOfferDiskCacheIfNeeded()
        }
        val key = regionCacheKey("search:$trimmed|$pageToken")
        browseCache[key]?.takeIf { isFresh(it.cachedAtMs) }?.let { cached ->
            return withContext(Dispatchers.Default) {
                cached.page.copy(apps = cached.page.apps.map(fallback::resolveInstallState))
            }
        }

        val paged = runCatching {
            withContext(Dispatchers.IO) { source.searchPage(trimmed, pageToken) }
        }.getOrNull()
        if (paged == null || paged.listings.isEmpty()) {
            return if (pageToken == null) BrowsePage(fallback.search(trimmed)) else BrowsePage()
        }

        val cached = cachedInfoMapFor(paged.listings.map { it.data.packageName })
        val apps = withContext(Dispatchers.Default) {
            paged.listings.map { listing ->
                val play = toAppInfo(listing, 0)
                overlay(cached[play.packageName] ?: play, play)
                    .also { detailCache[regionCacheKey(it.packageName)] = CachedDetail(it) }
            }
        }
        // Populate direct download links asynchronously without blocking first search paint;
        // attach any already-cached links synchronously.
        repoIoScope.launch {
            runCatching { DownloadLinkResolver.warm(appContext, apps, limit = 4) }
        }
        return withContext(Dispatchers.Default) {
            val enriched = apps.map { app ->
                if (app.apkUrl.isNullOrBlank()) {
                    DownloadLinkResolver.cached(app.packageName)?.let { app.copy(apkUrl = it) }
                        ?: app
                } else app
            }
            val page = BrowsePage(enriched.map(::applyCachedSale), paged.nextPageToken)
            browseCache[key] = CachedBrowse(page)
            page.copy(apps = page.apps.map(fallback::resolveInstallState))
        }
    }

    override suspend fun appsByDeveloper(developer: String): List<AppInfo> {
        val cleanDev = developer.trim()
        if (cleanDev.isBlank()) return emptyList()
        val key = regionCacheKey("developer:$cleanDev")
        browseCache[key]?.takeIf { isFresh(it.cachedAtMs) }?.let { cached ->
            return withContext(Dispatchers.Default) {
                cached.page.apps
                    .filter { isSameDeveloper(cleanDev, it.developer) }
                    .map(fallback::resolveInstallState)
            }
        }
        val pubQueryResults = runCatching { searchLive("pub:\"$cleanDev\"").apps }
            .getOrDefault(emptyList())
        val fallbackSearchResults = if (pubQueryResults.count { isSameDeveloper(cleanDev, it.developer) } < 4) {
            runCatching { searchLive(cleanDev).apps }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val localResults = runCatching { fallback.search(cleanDev) }.getOrDefault(emptyList())
        val results = pubQueryResults + fallbackSearchResults + localResults
        return withContext(Dispatchers.Default) {
            val owned = results
                .filter { isSameDeveloper(cleanDev, it.developer) }
                .distinctBy { it.packageName }
            browseCache[key] = CachedBrowse(BrowsePage(owned))
            owned.map(fallback::resolveInstallState)
        }
    }

    override suspend fun relatedApps(app: AppInfo): List<AppInfo> {
        val pkg = app.packageName.trim()
        if (pkg.isEmpty()) return emptyList()
        val key = regionCacheKey("related:$pkg")
        browseCache[key]?.takeIf { isFresh(it.cachedAtMs) }?.let { cached ->
            return withContext(Dispatchers.Default) {
                cached.page.apps.map(fallback::resolveInstallState)
            }
        }
        val clusters = runCatching { source.fetchRelatedClusters(pkg) }.getOrDefault(emptyList())
        if (clusters.isEmpty()) return emptyList()
        val allListings = clusters.flatMap { it.listings }.distinctBy { it.data.packageName }
        val mappedByPkg = mapRelatedListings(allListings).associateBy { it.packageName }
        val devApps = ArrayList<AppInfo>()
        val simApps = ArrayList<AppInfo>()
        for (cluster in clusters) {
            val clusterApps = cluster.listings.mapNotNull { mappedByPkg[it.data.packageName] }
            if (clusterApps.isEmpty()) continue
            if (AppDetailRepository.isDeveloperCluster(cluster.title, clusterApps, app.developer)) {
                devApps.addAll(clusterApps)
            } else {
                simApps.addAll(clusterApps)
            }
        }
        val (_, related) = AppDetailRepository.cleanRecommendationCatalogs(
            currentPackage = pkg,
            targetDeveloper = app.developer,
            moreByDeveloper = devApps,
            youMightAlsoLike = simApps,
            strictDeveloperCheck = false
        )
        browseCache[key] = CachedBrowse(BrowsePage(related))
        return withContext(Dispatchers.Default) {
            related.map(fallback::resolveInstallState)
        }
    }

    override suspend fun getInstalledApps(): List<AppInfo> = withContext(Dispatchers.IO) {
        fallback.getInstalledApps()
    }

    override suspend fun getAvailableUpdates(): List<AppInfo> = withContext(Dispatchers.IO) {
        fallback.getAvailableUpdates()
    }

    // ------------------------------------------------------------------ Play refresh

    /** Fetches a real Play catalog slice and upserts it into Room. Never deletes a row. */
    private suspend fun refreshFromPlay() {
        val listings = LinkedHashMap<String, PlayListing>()
        val addAll: (List<PlayListing>) -> Unit = { batch ->
            batch.forEach { listing ->
                if (listing.data.packageName.isNotBlank()) {
                    listings.putIfAbsent(listing.data.packageName, listing)
                }
            }
        }
        listOf(PlaySource.CONTENT_TYPE_APPLICATION, PlaySource.CONTENT_TYPE_GAME)
            .forEach { contentType ->
                addAll(runCatching {
                    source.chartListings(contentType, PlaySource.CHART_TOP_SELLING_FREE)
                }.getOrDefault(emptyList()))
                addAll(runCatching {
                    source.streamListings(PlaySource.STREAM_HOME, contentType)
                }.getOrDefault(emptyList()))
            }
        // Charts and home streams omit some household names (Spotify was entirely absent).
        // A small curated set of real web searches/details fills that gap, best-effort.
        addCuratedMainstream(addAll)
        if (listings.isEmpty()) throw IOException("Play returned no catalog rows")

        val hydratedListings = runCatching {
            source.hydrateAuthenticatedOffers(listings.values.toList())
        }.getOrDefault(listings.values.toList())
        val cached = cachedInfoMapFor(hydratedListings.map { it.data.packageName })
        val entities = hydratedListings.mapIndexed { index, listing ->
            val info = toAppInfo(listing, index + 1)
            overlay(cached[info.packageName] ?: info, info).toEntity()
        }
        appDao.upsertBatch(entities)
    }

    /**
     * Charts and home streams do not include every household-name app (Spotify was absent
     * from the whole catalog). These are real WebPlayClient queries — no rows are invented.
     * Work is chunked with a short pause and every call is independently guarded, so one
     * failing query cannot abort the sync and the anonymous endpoint is not hammered.
     */
    private suspend fun addCuratedMainstream(addAll: (List<PlayListing>) -> Unit) {
        CURATED_MAINSTREAMS.chunked(CURATED_CHUNK_SIZE).forEachIndexed { chunkIndex, chunk ->
            if (chunkIndex > 0) delay(CURATED_CHUNK_DELAY_MS)
            chunk.forEach { (query, packageName) ->
                // Canonical details first so the pinned package wins putIfAbsent and gets
                // the richest payload (description, screenshots, changelog).
                val detail = runCatching { source.detailsListing(packageName) }.getOrNull()
                if (detail != null) addAll(listOf(detail))
                // The search itself is also real catalog data and broadens coverage with
                // adjacent results; when details failed it is the canonical row's only source.
                val results = runCatching { source.searchListings(query) }
                    .getOrDefault(emptyList())
                addAll(results.take(CURATED_SEARCH_RESULTS))
            }
        }
    }

    internal companion object {
        private data class CuratedApp(val query: String, val packageName: String)

        private val CURATED_MAINSTREAMS = listOf(
            CuratedApp("spotify", "com.spotify.music"),
            CuratedApp("discord", "com.discord"),
            CuratedApp("facebook", "com.facebook.katana"),
            CuratedApp("instagram", "com.instagram.android"),
            CuratedApp("whatsapp", "com.whatsapp"),
            CuratedApp("telegram", "org.telegram.messenger"),
            CuratedApp("netflix", "com.netflix.mediaclient"),
            CuratedApp("youtube", "com.google.android.youtube"),
            CuratedApp("chrome", "com.android.chrome"),
            CuratedApp("gmail", "com.google.android.gm")
        )
        const val CACHE_TTL_MS = 6L * 60L * 60L * 1000L
        const val CURATED_CHUNK_SIZE = 5
        const val CURATED_CHUNK_DELAY_MS = 250L
        const val CURATED_SEARCH_RESULTS = 3

        internal const val PRICING_SCHEMA_VERSION = 3
        private const val PRICING_META_PREFS = "play_pricing_snapshot_meta_v2"
        private const val KEY_SCHEMA_VERSION = "schema_version"
        private const val KEY_ACCOUNT_ID = "account_id"
        private const val KEY_ACCOUNT_COUNTRY = "account_country"
        private const val KEY_LANGUAGE_KEY = "language_key"
        private const val OFFER_SNAPSHOT_FILE = "play_pricing_snapshot_v2.json"
        private const val MAX_OFFER_SNAPSHOTS = 1500

        internal val STALE_TAB_SNAPSHOT_FILES = listOf(
            "games_tab_snapshot_v1.json",
            "today_tab_snapshot_v1.json",
            "apps_tab_snapshot_v1.json",
            "apps_editorial_resolved_v1.json",
            "arcade_tab_snapshot_v1.json",
            "search_suggested_v1.json"
        )

        internal val CROSSMATCH_CACHE_FILES = listOf(
            "apple_today_crossmatch_v1.json",
            "apple_play_crossmatch_v3.json",
            "apple_games_crossmatch_v1.json"
        )

        internal fun buildPricingContextKey(
            accountId: String?,
            accountCountryCode: String,
            languageKey: String = AppLanguageManager.effectiveLanguageKey()
        ): String {
            val acct = accountId.orEmpty().trim().ifEmpty { "anon" }
            val country = accountCountryCode.trim().uppercase(Locale.US).ifEmpty { "US" }
            val lang = languageKey.trim().lowercase(Locale.ROOT).ifEmpty { "en" }
            return "$acct:$country:$lang"
        }

        internal fun shouldInvalidatePricingSnapshot(
            previousVersion: Int,
            currentVersion: Int,
            previousAccountId: String?,
            currentAccountId: String?,
            previousCountryCode: String?,
            currentCountryCode: String?,
            previousLanguageKey: String? = null,
            currentLanguageKey: String? = null
        ): Boolean {
            if (previousVersion < currentVersion) return true
            val prevAcct = previousAccountId.orEmpty().trim()
            val currAcct = currentAccountId.orEmpty().trim()
            if (prevAcct != currAcct) return true
            val prevCountry = previousCountryCode.orEmpty().trim().uppercase(Locale.US)
            val currCountry = currentCountryCode.orEmpty().trim().uppercase(Locale.US)
            if (prevCountry != currCountry) return true
            if (previousLanguageKey != null || currentLanguageKey != null) {
                val prevLang = previousLanguageKey.orEmpty().trim().lowercase(Locale.ROOT)
                val currLang = currentLanguageKey.orEmpty().trim().lowercase(Locale.ROOT)
                if (prevLang != currLang) return true
            }
            return false
        }

        internal fun decodeFeedToken(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return ""
            if (!trimmed.contains('%') && !trimmed.contains('+')) return trimmed
            if (!trimmed.contains('%') && trimmed.endsWith("+") && trimmed.count { it == '+' } == 1) {
                return trimmed
            }
            return runCatching {
                URLDecoder.decode(trimmed, StandardCharsets.UTF_8.name())
            }.getOrDefault(trimmed).trim()
        }

        internal fun normalizeAgeRatingTier(rawAgeRating: String): String {
            val clean = rawAgeRating.trim().lowercase(Locale.US)
            return when {
                clean.isEmpty() ||
                    clean == "everyone" ||
                    clean == "e" ||
                    clean == "all ages" ||
                    clean.contains("3+") ||
                    clean.contains("4+") ||
                    clean.contains("7+") ||
                    clean.contains("pegi 3") ||
                    clean.contains("pegi 7") -> "LOW"
                clean == "everyone 10+" ||
                    clean == "e10+" ||
                    clean == "teen" ||
                    clean == "t" ||
                    clean.contains("10+") ||
                    clean.contains("12+") ||
                    clean.contains("13+") ||
                    clean.contains("pegi 12") -> "MID"
                clean.contains("16+") ||
                    clean.contains("17+") ||
                    clean.contains("18+") ||
                    clean.contains("mature") ||
                    clean.contains("adults only") ||
                    clean == "m" ||
                    clean == "ao" ||
                    clean.contains("pegi 16") ||
                    clean.contains("pegi 18") -> "HIGH"
                else -> {
                    val num = Regex("(\\d+)").find(clean)?.groupValues?.getOrNull(1)?.toIntOrNull()
                    when {
                        num == null -> "LOW"
                        num <= 9 -> "LOW"
                        num <= 15 -> "MID"
                        else -> "HIGH"
                    }
                }
            }
        }

        internal fun prioritizeByAgeRatingTier(
            apps: List<AppInfo>,
            requestedAgeRating: String
        ): List<AppInfo> {
            if (apps.isEmpty()) return apps
            val normalizedTarget = requestedAgeRating.trim().lowercase(Locale.US)
            val targetTier = normalizeAgeRatingTier(requestedAgeRating)
            val exactMatches = ArrayList<AppInfo>()
            val tierMatches = ArrayList<AppInfo>()
            val others = ArrayList<AppInfo>()
            for (app in apps) {
                val appAge = app.ageRating.trim().lowercase(Locale.US)
                val appTier = normalizeAgeRatingTier(app.ageRating)
                when {
                    normalizedTarget.isNotEmpty() && appAge == normalizedTarget -> exactMatches += app
                    appTier == targetTier -> tierMatches += app
                    else -> others += app
                }
            }
            return (exactMatches + tierMatches + others).distinctBy { it.packageName }
        }

        internal fun prioritizeByLanguageCode(
            apps: List<AppInfo>,
            requestedCode: String
        ): List<AppInfo> {
            if (apps.isEmpty()) return apps
            val targetBase = requestedCode.trim()
                .lowercase(Locale.US)
                .substringBefore('-')
                .substringBefore('_')
                .ifBlank { "en" }
            val matches = ArrayList<AppInfo>()
            val others = ArrayList<AppInfo>()
            for (app in apps) {
                val tokens = app.languages.split(',', ';', '|')
                    .map { it.trim().lowercase(Locale.US).substringBefore('-').substringBefore('_') }
                    .filter { it.isNotEmpty() }
                if (targetBase in tokens) {
                    matches += app
                } else {
                    others += app
                }
            }
            return (matches + others).distinctBy { it.packageName }
        }

        internal fun purgeStaleTabSnapshots(filesDir: File, cacheDir: File? = null) {
            val nestedCacheDir = File(filesDir, "cache")
            STALE_TAB_SNAPSHOT_FILES.forEach { fileName ->
                runCatching { File(filesDir, fileName).delete() }
                runCatching { File(nestedCacheDir, fileName).delete() }
            }
            runCatching { File(nestedCacheDir, OFFER_SNAPSHOT_FILE).delete() }
            runCatching { File(filesDir, OFFER_SNAPSHOT_FILE).delete() }
            if (cacheDir != null) {
                CROSSMATCH_CACHE_FILES.forEach { fileName ->
                    runCatching { File(cacheDir, fileName).delete() }
                }
            }
        }
    }

    // ------------------------------------------------------------------ mapping helpers

    private fun toAppInfo(listing: PlayListing, chartRank: Int): AppInfo {
        val data = listing.data
        val cleanIcon = data.iconUrl?.let { upgradePlayImageUrl(it, 256) }
        val cleanFeatureGraphic = (data.featureGraphicUrl ?: data.featuredImageUrl)
            ?.takeIf { it.isNotBlank() && !samePlayAsset(it, cleanIcon) }
            ?.let { upgradePlayImageUrl(it, 1280) }
        val cleanShots = data.screenshots
            .filter { it.isNotBlank() && !samePlayAsset(it, cleanIcon) }
            .map { upgradePlayImageUrl(it, 1280) }
            .distinct()
        val parsedDownloads = data.installs
            .replace(",", "")
            .replace("+", "")
            .trim()
            .toLongOrNull() ?: 0L
        return AppInfo(
            packageName = data.packageName,
            name = data.name.ifBlank { data.packageName },
            developer = data.developer,
            iconUrl = cleanIcon,
            featuredImageUrl = cleanFeatureGraphic,
            featureGraphicUrl = cleanFeatureGraphic,
            screenshots = cleanShots,
            summary = data.summary,
            description = data.description,
            changelog = data.changelog,
            versionName = data.versionName,
            versionCode = data.versionCode,
            sizeBytes = data.sizeBytes,
            rating = data.rating,
            ratingCount = data.ratingCount,
            category = data.category,
            ageRating = data.ageRating.ifBlank { "4+" },
            chartRank = chartRank,
            source = "play",
            updatedAt = data.updatedAt,
            downloadCount = parsedDownloads,
            hasRealRatings = data.rating > 0f || data.ratingCount > 0L,
            ratingHistogram = listing.ratingHistogram,
            metadataSource = "play-web",
            // Only real Play data populates these; blank/missing stays null.
            isFree = data.free || listing.isFullDiscountFree,
            formattedPrice = data.price.takeIf { it.isNotBlank() },
            originalPrice = listing.originalPrice?.takeIf { it.isNotBlank() },
            isFullDiscountFree = listing.isFullDiscountFree,
            rawPriceMicros = listing.rawPriceMicros,
            rawCurrencyCode = listing.rawCurrencyCode,
            rawOriginalPriceMicros = listing.rawOriginalPriceMicros,
            containsAds = data.containsAds,
            offersIap = data.offersIap
        ).also(::recordOfferSnapshot)
    }

    /**
     * Play is primary for descriptive metadata; the cached F-Droid row supplies the fields
     * the anonymous web payload cannot provide. Reviews are never copied in — the web has
     * none, and F-Droid has none either.
     */
    private fun overlay(base: AppInfo, play: AppInfo): AppInfo = play.copy(
        featuredImageUrl = play.featuredImageUrl
            ?: base.featuredImageUrl?.takeIf {
                !samePlayAsset(it, play.iconUrl) &&
                    !samePlayAsset(it, base.screenshots.firstOrNull())
            },
        featureGraphicUrl = play.featureGraphicUrl
            ?: base.featureGraphicUrl?.takeIf { !samePlayAsset(it, play.iconUrl) },
        screenshots = play.screenshots.ifEmpty {
            base.screenshots.filter { !samePlayAsset(it, play.iconUrl) }
        },
        versionName = play.versionName.ifBlank { base.versionName },
        versionCode = if (play.versionCode > 0L) play.versionCode else base.versionCode,
        sizeBytes = if (play.sizeBytes > 0L) play.sizeBytes else base.sizeBytes,
        updatedAt = if (play.updatedAt > 0L) play.updatedAt else base.updatedAt,
        apkUrl = play.apkUrl ?: base.apkUrl,
        apkName = play.apkName.ifBlank { base.apkName },
        permissions = play.permissions.ifEmpty { base.permissions },
        isInstalled = base.isInstalled,
        installState = base.installState,
        githubStars = base.githubStars,
        githubForks = base.githubForks,
        downloadCount = if (play.downloadCount > 0L) play.downloadCount else base.downloadCount,
        reviews = emptyList(),
        rawPriceMicros = if (play.rawPriceMicros > 0L || play.rawCurrencyCode != null) play.rawPriceMicros
        else if (play.formattedPrice == base.formattedPrice) base.rawPriceMicros else 0L,
        rawCurrencyCode = play.rawCurrencyCode
            ?: if (play.formattedPrice == base.formattedPrice) base.rawCurrencyCode else null,
        rawOriginalPriceMicros = play.rawOriginalPriceMicros
            ?: if (play.formattedPrice == base.formattedPrice) base.rawOriginalPriceMicros else null,
        containsAds = play.containsAds ?: base.containsAds,
        offersIap = play.offersIap ?: base.offersIap
    )

    private fun mapPlayCategoryId(contentType: String, categoryId: String): String {
        val clean = categoryId.trim()
        if (clean.startsWith("GAME_", ignoreCase = true) || clean.equals("FAMILY", ignoreCase = true)) {
            return clean.uppercase()
        }
        if (contentType.equals(PlaySource.CONTENT_TYPE_GAME, ignoreCase = true)) {
            return when (clean.lowercase()) {
                "all", "all games" -> PlaySource.CONTENT_TYPE_GAME
                "action" -> "GAME_ACTION"
                "adventure" -> "GAME_ADVENTURE"
                "arcade" -> "GAME_ARCADE"
                "board" -> "GAME_BOARD"
                "card" -> "GAME_CARD"
                "casino" -> "GAME_CASINO"
                "casual" -> "GAME_CASUAL"
                "educational" -> "GAME_EDUCATIONAL"
                "family" -> "FAMILY"
                "music" -> "GAME_MUSIC"
                "puzzle" -> "GAME_PUZZLE"
                "racing" -> "GAME_RACING"
                "role playing", "rpg" -> "GAME_ROLE_PLAYING"
                "simulation" -> "GAME_SIMULATION"
                "sports" -> "GAME_SPORTS"
                "strategy" -> "GAME_STRATEGY"
                "trivia" -> "GAME_TRIVIA"
                "word" -> "GAME_WORD"
                else -> clean.uppercase().replace(' ', '_')
            }
        }
        if (!contentType.equals(PlaySource.CONTENT_TYPE_GAME, ignoreCase = true)) {
            return when (clean.lowercase(Locale.US)) {
                "all", "all apps" -> PlaySource.CONTENT_TYPE_APPLICATION
                "education" -> "EDUCATION"
                "medical" -> "MEDICAL"
                "utilities", "tools", "developer tools" -> "TOOLS"
                "productivity" -> "PRODUCTIVITY"
                "kids", "family" -> "FAMILY"
                "photo & video", "photo and video", "photography" -> "PHOTOGRAPHY"
                "music", "music & audio" -> "MUSIC_AND_AUDIO"
                "entertainment" -> "ENTERTAINMENT"
                "finance" -> "FINANCE"
                "food & drink", "food and drink" -> "FOOD_AND_DRINK"
                "health & fitness", "health and fitness" -> "HEALTH_AND_FITNESS"
                "graphics", "art & design" -> "ART_AND_DESIGN"
                else -> clean.uppercase(Locale.US).replace("&", "AND").replace(' ', '_')
            }
        }
        return clean.uppercase().replace(' ', '_')
    }

    /**
     * Targeted Room lookup for only the packages in the current page/batch.
     * Chunked at 500 to stay well under SQLite's 999 bind-variable limit and
     * avoid deserializing the entire 1,600+ row catalog on every browse/search.
     */
    private suspend fun cachedInfoMapFor(packageNames: Collection<String>): Map<String, AppInfo> {
        val distinct = packageNames.filter { it.isNotBlank() }.distinct()
        if (distinct.isEmpty()) return emptyMap()
        return withContext(Dispatchers.IO) {
            distinct.chunked(500)
                .flatMap { chunk -> appDao.byPackages(chunk) }
                .filterNot { playDbRowsStale && it.source.equals("play", ignoreCase = true) }
                .associateBy({ it.packageName }) { entityToInfo(it) }
        }
    }

    private fun buildStories(apps: List<AppInfo>): List<EditorialStory> {
        if (apps.isEmpty()) return emptyList()
        val stories = ArrayList<EditorialStory>(3)
        val distinct = apps.distinctBy { it.packageName }
        val primary = distinct.first()
        val others = distinct.filterNot { it.packageName == primary.packageName }
        val game = others.firstOrNull { isGame(it) } ?: distinct.firstOrNull { isGame(it) }
        val collectionPool = others.filterNot { it.packageName == game?.packageName }
        val anchor = collectionPool.firstOrNull { it.screenshots.isNotEmpty() }
            ?: collectionPool.firstOrNull()
            ?: others.firstOrNull()
            ?: primary
        val collectionApps = (listOf(anchor) + collectionPool.filterNot { it.packageName == anchor.packageName })
            .ifEmpty { distinct }
        val names = collectionApps.take(5).map { it.name }

        fun cover(app: AppInfo) =
            app.featuredImageUrl ?: app.screenshots.firstOrNull() ?: app.iconUrl

        fun paragraphs(app: AppInfo, intro: String): String = buildString {
            append(intro).append("\n\n")
            if (app.summary.isNotBlank()) append(app.summary).append("\n\n")
            if (app.description.isNotBlank()) {
                append(app.description.take(1400)).append("\n\n")
            }
            val publisher = app.developer.ifBlank { "its developer" }
            append("From $publisher, ${app.name} is part of what people are downloading on Google Play right now.")
        }

        val appLabel = "APP OF THE DAY"
        stories += EditorialStory(
            id = "play-app-of-the-day-${primary.packageName}",
            label = appLabel,
            eyebrow = editorialEyebrow(appLabel, primary, 0),
            title = primary.name,
            subtitle = primary.summary.ifBlank { "Featured on Google Play" },
            backgroundImageUrl = cover(primary),
            app = primary,
            body = paragraphs(primary, "A standout pick from the Google Play charts."),
            relatedApps = others.take(2)
        )

        if (game != null && game.packageName != primary.packageName) {
            val gameLabel = "GAME OF THE DAY"
            stories += EditorialStory(
                id = "play-game-of-the-day-${game.packageName}",
                label = gameLabel,
                eyebrow = editorialEyebrow(gameLabel, game, 1),
                title = game.name,
                subtitle = game.summary.ifBlank { "Featured game on Google Play" },
                backgroundImageUrl = cover(game),
                app = game,
                body = paragraphs(game, "A game worth your time this week."),
                relatedApps = others.filterNot { it.packageName == game.packageName }.take(2)
            )
        }

        val collectionLabel = "COLLECTION"
        stories += EditorialStory(
            id = "play-top-free-collection",
            label = collectionLabel,
            eyebrow = editorialEyebrow(collectionLabel, anchor, 3),
            title = "Top Free on Google Play",
            subtitle = names.take(3).joinToString(", "),
            backgroundImageUrl = anchor.screenshots.firstOrNull() ?: anchor.iconUrl,
            app = anchor,
            body = buildString {
                append("The apps and games people are downloading right now. ").append("\n\n")
                append(names.joinToString(", ")).append(".\n\n")
                if (anchor.description.isNotBlank()) append(anchor.description.take(1200))
            },
            relatedApps = collectionApps.filterNot { it.packageName == anchor.packageName }.take(4)
        )
        return stories
    }

    private fun isGame(app: AppInfo): Boolean =
        app.category.contains("game", ignoreCase = true)

    // ------------------------------------------------------------------ local Room mapping

    private fun AppInfo.toEntity(): AppEntity = AppEntity(
        packageName = packageName,
        name = name,
        developer = developer,
        iconUrl = iconUrl,
        featuredImageUrl = featuredImageUrl,
        featureGraphicUrl = featureGraphicUrl,
        screenshots = screenshots,
        summary = summary,
        description = description,
        changelog = changelog,
        versionName = versionName,
        versionCode = versionCode,
        sizeBytes = sizeBytes,
        rating = rating,
        ratingCount = ratingCount,
        category = category,
        ageRating = ageRating,
        chartRank = chartRank,
        languages = languages,
        permissions = permissions,
        apkUrl = apkUrl,
        apkName = apkName,
        source = source,
        updatedAt = updatedAt,
        isInstalled = isInstalled,
        installState = installState.name,
        githubStars = githubStars,
        githubForks = githubForks,
        downloadCount = downloadCount,
        hasRealRatings = hasRealRatings,
        ratingHistogram = ratingHistogram,
        reviews = reviews,
        metadataSource = metadataSource,
        isFree = isFree,
        formattedPrice = formattedPrice,
        originalPrice = originalPrice,
        containsAds = containsAds,
        offersIap = offersIap
    )

    private fun entityToInfo(entity: AppEntity): AppInfo {
        val state = runCatching { InstallState.valueOf(entity.installState) }
            .getOrDefault(InstallState.GET)
        val snap = offerSnapshotCache[entity.packageName]?.takeIf { isFresh(it.cachedAtMs) }
        return AppInfo(
            packageName = entity.packageName,
            name = entity.name,
            developer = entity.developer,
            iconUrl = entity.iconUrl?.let { upgradePlayImageUrl(it, 256) },
            featuredImageUrl = entity.featuredImageUrl?.let { upgradePlayImageUrl(it, 1280) },
            featureGraphicUrl = entity.featureGraphicUrl?.let { upgradePlayImageUrl(it, 1280) },
            screenshots = entity.screenshots.map { upgradePlayImageUrl(it, 1280) },
            summary = entity.summary,
            description = entity.description,
            changelog = entity.changelog,
            versionName = entity.versionName,
            versionCode = entity.versionCode,
            sizeBytes = entity.sizeBytes,
            rating = entity.rating,
            ratingCount = entity.ratingCount,
            category = entity.category,
            ageRating = entity.ageRating,
            chartRank = entity.chartRank,
            languages = entity.languages,
            permissions = entity.permissions,
            apkUrl = entity.apkUrl,
            apkName = entity.apkName,
            source = entity.source,
            updatedAt = entity.updatedAt,
            isInstalled = entity.isInstalled,
            installState = state,
            githubStars = entity.githubStars,
            githubForks = entity.githubForks,
            downloadCount = entity.downloadCount,
            hasRealRatings = entity.hasRealRatings,
            ratingHistogram = entity.ratingHistogram,
            reviews = entity.reviews,
            metadataSource = entity.metadataSource,
            isFree = snap?.isFree ?: entity.isFree,
            formattedPrice = snap?.formattedPrice ?: entity.formattedPrice,
            originalPrice = snap?.originalPrice ?: entity.originalPrice,
            isFullDiscountFree = snap?.isFullDiscountFree ?: false,
            rawPriceMicros = snap?.rawPriceMicros ?: 0L,
            rawCurrencyCode = snap?.rawCurrencyCode,
            rawOriginalPriceMicros = snap?.rawOriginalPriceMicros,
            containsAds = entity.containsAds,
            offersIap = entity.offersIap
        )
    }

    private fun loadOfferDiskCacheIfNeeded() {
        if (!offerDiskLoaded.compareAndSet(false, true)) return
        runCatching {
            val file = File(File(appContext.filesDir, "cache"), OFFER_SNAPSHOT_FILE)
            if (!file.exists()) return
            val root = JsonParser.parseString(file.readText()).asJsonObject
            val schema = root.get("schemaVersion")?.asInt ?: 0
            val ctxKey = root.get("contextKey")?.asString.orEmpty()
            if (schema != PRICING_SCHEMA_VERSION || ctxKey != currentPricingContextKey()) {
                runCatching { file.delete() }
                return
            }
            val entries = root.getAsJsonArray("entries") ?: return
            val now = System.currentTimeMillis()
            for (elem in entries) {
                val obj = elem.asJsonObject
                val pkg = obj.get("packageName")?.asString?.takeIf { it.isNotBlank() } ?: continue
                val cachedAtMs = obj.get("cachedAtMs")?.asLong ?: 0L
                if (now - cachedAtMs >= CACHE_TTL_MS) continue
                offerSnapshotCache[pkg] = StoredOfferSnapshot(
                    isFree = obj.get("isFree")?.asBoolean ?: true,
                    formattedPrice = obj.get("formattedPrice")?.takeIf { !it.isJsonNull }?.asString,
                    originalPrice = obj.get("originalPrice")?.takeIf { !it.isJsonNull }?.asString,
                    isFullDiscountFree = obj.get("isFullDiscountFree")?.asBoolean ?: false,
                    rawPriceMicros = obj.get("rawPriceMicros")?.asLong ?: 0L,
                    rawCurrencyCode = obj.get("rawCurrencyCode")?.takeIf { !it.isJsonNull }?.asString,
                    rawOriginalPriceMicros = obj.get("rawOriginalPriceMicros")?.takeIf { !it.isJsonNull }?.asLong,
                    cachedAtMs = cachedAtMs
                )
            }
        }
    }

    private fun recordOfferSnapshot(info: AppInfo) {
        if (info.packageName.isBlank()) return
        val hasOffer = info.rawPriceMicros > 0L ||
            !info.rawCurrencyCode.isNullOrBlank() ||
            !info.formattedPrice.isNullOrBlank() ||
            info.isFullDiscountFree
        if (!hasOffer) return
        offerSnapshotCache[info.packageName] = StoredOfferSnapshot(
            isFree = info.isFree,
            formattedPrice = info.formattedPrice,
            originalPrice = info.originalPrice,
            isFullDiscountFree = info.isFullDiscountFree,
            rawPriceMicros = info.rawPriceMicros,
            rawCurrencyCode = info.rawCurrencyCode,
            rawOriginalPriceMicros = info.rawOriginalPriceMicros,
            cachedAtMs = System.currentTimeMillis()
        )
        scheduleOfferDiskPersist()
    }

    private fun scheduleOfferDiskPersist() {
        if (!offerDiskSaveScheduled.compareAndSet(false, true)) return
        repoIoScope.launch {
            delay(400L)
            offerDiskSaveScheduled.set(false)
            persistOfferDiskCache()
        }
    }

    private fun persistOfferDiskCache() {
        runCatching {
            val cacheDir = File(appContext.filesDir, "cache").apply { mkdirs() }
            val target = File(cacheDir, OFFER_SNAPSHOT_FILE)
            val tmp = File(cacheDir, "$OFFER_SNAPSHOT_FILE.tmp")
            val now = System.currentTimeMillis()
            val freshEntries = offerSnapshotCache.entries
                .asSequence()
                .filter { now - it.value.cachedAtMs < CACHE_TTL_MS }
                .sortedByDescending { it.value.cachedAtMs }
                .take(MAX_OFFER_SNAPSHOTS)
                .toList()
            val array = JsonArray()
            freshEntries.forEach { (pkg, snap) ->
                val obj = JsonObject().apply {
                    addProperty("packageName", pkg)
                    addProperty("isFree", snap.isFree)
                    if (snap.formattedPrice != null) addProperty("formattedPrice", snap.formattedPrice)
                    if (snap.originalPrice != null) addProperty("originalPrice", snap.originalPrice)
                    addProperty("isFullDiscountFree", snap.isFullDiscountFree)
                    addProperty("rawPriceMicros", snap.rawPriceMicros)
                    if (snap.rawCurrencyCode != null) addProperty("rawCurrencyCode", snap.rawCurrencyCode)
                    if (snap.rawOriginalPriceMicros != null) {
                        addProperty("rawOriginalPriceMicros", snap.rawOriginalPriceMicros)
                    }
                    addProperty("cachedAtMs", snap.cachedAtMs)
                }
                array.add(obj)
            }
            val root = JsonObject().apply {
                addProperty("schemaVersion", PRICING_SCHEMA_VERSION)
                addProperty("contextKey", currentPricingContextKey())
                add("entries", array)
            }
            tmp.writeText(root.toString())
            if (!tmp.renameTo(target)) {
                target.writeText(root.toString())
                tmp.delete()
            }
        }
    }
}
