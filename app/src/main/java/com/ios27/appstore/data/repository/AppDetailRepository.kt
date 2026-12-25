package com.ios27.appstore.data.repository

import com.aurora.gplayapi.model.App
import com.aurora.gplayapi.model.Artwork
import com.aurora.gplayapi.model.ContentRating
import com.aurora.gplayapi.model.DataItem
import com.aurora.gplayapi.model.DataSafetyEntry
import com.aurora.gplayapi.model.DataSafetyEntryType
import com.aurora.gplayapi.model.DataSafetyReport
import com.aurora.gplayapi.model.EditorChoiceReason
import com.aurora.gplayapi.model.Review
import com.aurora.gplayapi.model.Tag
import com.ios27.appstore.AppApplication
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.StoreTextSanitizer
import com.ios27.appstore.data.model.isGameOnly
import com.ios27.appstore.data.model.nonWebpPlayImageUrl
import com.ios27.appstore.data.model.rawPlayImageUrl
import com.ios27.appstore.data.model.samePlayAsset
import com.ios27.appstore.data.model.upgradePlayImageUrl
import com.ios27.appstore.data.remote.play.GooglePlayAuthManager
import com.ios27.appstore.data.remote.play.NamedCluster
import com.ios27.appstore.data.remote.play.PlayAuthState
import com.ios27.appstore.data.remote.play.PlayDetailPayload
import com.ios27.appstore.data.remote.play.PlayReviewPage
import com.ios27.appstore.data.remote.play.WebPlaySource
import com.ios27.appstore.data.repos.PaidOwnershipState
import com.ios27.appstore.data.settings.AppLanguageManager
import com.ios27.appstore.data.settings.RegionManager
import com.ios27.appstore.data.settings.SettingsRepository
import com.ios27.appstore.notifications.UserTasteProfileStore
import com.ios27.appstore.notifications.UserTasteSignalKind
import com.ios27.appstore.ui.screens.AppDetailUiState
import com.ios27.appstore.ui.screens.DetailedReview
import com.ios27.appstore.ui.screens.GenreTag
import com.ios27.appstore.ui.screens.PrivacyCardKind
import com.ios27.appstore.ui.screens.PrivacyCategoryItem
import com.ios27.appstore.ui.screens.PrivacyIconType
import com.ios27.appstore.ui.screens.PrivacySectionData
import com.ios27.appstore.ui.screens.PromoVideoMedia
import com.ios27.appstore.ui.screens.ScreenshotMedia
import com.ios27.appstore.ui.screens.ScreenshotOrientation
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private val LEGAL_ENTITY_SUFFIXES = setOf(
    "inc", "llc", "ltd", "limited", "corp", "corporation",
    "gmbh", "co", "company", "pte", "srl", "bv", "ab", "oy",
    "sa", "ag", "plc", "lp", "llp"
)

internal fun normalizeDeveloperIdentity(raw: String): String {
    val cleaned = raw.trim()
        .lowercase(Locale.ROOT)
        .replace(Regex("""[,.\-_'"®™©]"""), " ")
        .replace(Regex("""\s+"""), " ")
        .trim()
    if (cleaned.isEmpty()) return ""
    val tokens = cleaned.split(' ').toMutableList()
    while (tokens.size > 1 && tokens.last() in LEGAL_ENTITY_SUFFIXES) {
        tokens.removeAt(tokens.lastIndex)
    }
    return tokens.joinToString(" ")
}

internal fun isSameDeveloper(expectedDeveloper: String, candidateDeveloper: String): Boolean {
    val normExpected = normalizeDeveloperIdentity(expectedDeveloper)
    val normCandidate = normalizeDeveloperIdentity(candidateDeveloper)
    if (normExpected.isEmpty() || normCandidate.isEmpty()) return false
    return normExpected == normCandidate
}

/**
 * Orchestrates full live Play product-detail hydration (metadata, screenshots with dimensions,
 * authenticated reviews, Data Safety privacy breakdown, developer & related catalogs) and
 * caches completed [AppDetailUiState] snapshots by `account + region + packageName`.
 */
object AppDetailRepository {

    data class CachedSimilarShelf(
        val apps: List<AppInfo>,
        val nextPageToken: String? = null,
        val targetDeveloper: String = "",
        val excludeSameDeveloper: Boolean = false
    )

    private const val CACHE_TTL_MS = 6L * 60L * 60L * 1000L
    private const val MAX_CACHE_ENTRIES = 120
    private const val SECONDARY_FETCH_TIMEOUT_MS = 4_500L
    private const val MAX_RELATED_ITEMS = 12

    private data class CachedDetailState(
        val state: AppDetailUiState,
        val cachedAtMs: Long = System.currentTimeMillis()
    )

    private val cache = ConcurrentHashMap<String, CachedDetailState>()
    private val similarShelfCache = ConcurrentHashMap<String, CachedSimilarShelf>()

    fun peekSimilarShelf(packageName: String): CachedSimilarShelf? {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return null
        ensureCacheFresh()
        return similarShelfCache[cacheKey(pkg)]
    }

    private fun recordSimilarShelf(
        packageName: String,
        apps: List<AppInfo>,
        nextPageToken: String?,
        targetDeveloper: String,
        excludeSameDeveloper: Boolean
    ) {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return
        if (apps.isEmpty() && nextPageToken.isNullOrBlank()) {
            similarShelfCache.remove(cacheKey(pkg))
            return
        }
        similarShelfCache[cacheKey(pkg)] = CachedSimilarShelf(
            apps = apps,
            nextPageToken = nextPageToken?.trim()?.takeIf { it.isNotBlank() },
            targetDeveloper = targetDeveloper,
            excludeSameDeveloper = excludeSameDeveloper
        )
    }

    @Volatile
    private var lastRegionChangeCounter: Int = SettingsRepository.regionChangeCounter.value

    @Volatile
    private var lastAccountChangeVersion: Long = GooglePlayAuthManager.accountChangeVersion.value

    @Volatile
    private var lastLanguageKey: String = AppLanguageManager.effectiveLanguageKey()

    private fun ensureCacheFresh() {
        val regionVer = SettingsRepository.regionChangeCounter.value
        val accountVer = GooglePlayAuthManager.accountChangeVersion.value
        val languageKey = AppLanguageManager.effectiveLanguageKey()
        if (regionVer != lastRegionChangeCounter ||
            accountVer != lastAccountChangeVersion ||
            languageKey != lastLanguageKey
        ) {
            lastRegionChangeCounter = regionVer
            lastAccountChangeVersion = accountVer
            lastLanguageKey = languageKey
            cache.clear()
            similarShelfCache.clear()
        }
    }

    internal fun cacheKey(packageName: String): String {
        val accountId = GooglePlayAuthManager.activeAccountId.value ?: "anon"
        val accountCountry = RegionManager.accountCountryCode.value
        val effectiveCountry = RegionManager.effectiveCountryCode()
        val languageKey = AppLanguageManager.effectiveLanguageKey()
        return "$accountId:$accountCountry:$effectiveCountry:$languageKey:${packageName.trim()}"
    }

    /**
     * Returns a fresh cached [AppDetailUiState] in 0ms for instant `A -> B -> A` back
     * navigation, refreshing on-device install states and [userStarRating].
     */
    fun peekCachedDetail(
        packageName: String,
        repository: AppRepository? = null,
        userStarRating: Int? = null,
        fromArchive: Boolean = false
    ): AppDetailUiState? {
        if (fromArchive) return null
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return null
        ensureCacheFresh()
        val key = cacheKey(pkg)
        val entry = cache[key] ?: return null
        if (System.currentTimeMillis() - entry.cachedAtMs >= CACHE_TTL_MS) {
            cache.remove(key)
            return null
        }
        // Self-healing guard: evict any leftover archive entry from Play's shared cache.
        if (entry.state.isArchivedSource ||
            com.ios27.appstore.data.remote.archive.ArchiveAppsClient.isArchiveSource(entry.state.appInfo.source)
        ) {
            cache.remove(key)
            return null
        }
        val playRepo = repository as? PlayAppRepository
        val cached = entry.state
        val resolvedApp = playRepo?.resolveInstallState(cached.appInfo) ?: cached.appInfo
        val resolvedMore = if (playRepo != null) {
            cached.moreByDeveloper.map(playRepo::resolveInstallState)
        } else {
            cached.moreByDeveloper
        }
        val resolvedRelated = if (playRepo != null) {
            cached.youMightAlsoLike.map(playRepo::resolveInstallState)
        } else {
            cached.youMightAlsoLike
        }
        return cached.copy(
            appInfo = resolvedApp,
            moreByDeveloper = resolvedMore,
            youMightAlsoLike = resolvedRelated,
            userStarRating = userStarRating?.coerceIn(0, 5) ?: cached.userStarRating
        )
    }

    /** Synchronizes locally persisted user star ratings into any cached snapshot. */
    fun updateCachedUserRating(packageName: String, stars: Int) {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return
        val clamped = stars.coerceIn(0, 5)
        val key = cacheKey(pkg)
        cache.computeIfPresent(key) { _, existing ->
            existing.copy(state = existing.state.copy(userStarRating = clamped))
        }
    }

    /** Updates decoded Coil screenshot pixel dimensions on any cached snapshot. */
    fun updateCachedScreenshotDimensions(packageName: String, url: String, width: Int, height: Int) {
        val pkg = packageName.trim()
        if (pkg.isEmpty() || url.isBlank() || width <= 0 || height <= 0) return
        val key = cacheKey(pkg)
        val targetRaw = rawPlayImageUrl(url)
        cache.computeIfPresent(key) { _, existing ->
            val currentShots = existing.state.screenshots
            var modified = false
            val updatedShots = currentShots.map { media ->
                val matches = media.url == url ||
                    media.fallbackUrl == url ||
                    media.nonWebpFallbackUrl == url ||
                    rawPlayImageUrl(media.url) == targetRaw
                if (matches && (media.aspectRatio == null || media.width <= 0 || media.height <= 0)) {
                    modified = true
                    media.copy(
                        width = width,
                        height = height,
                        orientation = resolveScreenshotOrientation(width, height),
                        aspectRatio = width.toFloat() / height.toFloat()
                    )
                } else {
                    media
                }
            }
            if (modified) existing.copy(state = existing.state.copy(screenshots = updatedShots)) else existing
        }
    }

    /** Updates paginated reviews and pagination cursor on any cached snapshot. */
    fun updateCachedReviews(
        packageName: String,
        reviews: List<DetailedReview>,
        nextPageToken: String?
    ) {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return
        val key = cacheKey(pkg)
        val cleanToken = nextPageToken?.trim()?.takeIf { it.isNotBlank() }
        cache.computeIfPresent(key) { _, existing ->
            existing.copy(
                state = existing.state.copy(
                    reviews = reviews,
                    reviewsNextPageToken = cleanToken,
                    isLoadingMoreReviews = false,
                    hasMoreReviews = cleanToken != null
                )
            )
        }
    }

    /** Loads the next page of authenticated Google Play reviews for [packageName]. */
    suspend fun loadMoreReviews(
        packageName: String,
        nextPageToken: String
    ): Pair<List<DetailedReview>, String?> = loadMoreReviews(packageName, nextPageToken, null)

    /** Loads the next page of authenticated Google Play reviews using [repository] or active [WebPlaySource]. */
    suspend fun loadMoreReviews(
        packageName: String,
        nextPageToken: String,
        repository: AppRepository?
    ): Pair<List<DetailedReview>, String?> = withContext(Dispatchers.IO) {
        val pkg = packageName.trim()
        val token = nextPageToken.trim()
        if (pkg.isEmpty() || token.isEmpty()) return@withContext emptyList<DetailedReview>() to null
        val source = (repository as? PlayAppRepository)?.playSource()
            ?: WebPlaySource.activeSourceOrNull()
            ?: return@withContext emptyList<DetailedReview>() to null
        val page = runCatchingCancellable { source.fetchMorePlayReviews(token) } ?: PlayReviewPage()
        val mapped = mapReviews(page.reviews)
        val next = page.nextPageUrl?.trim()?.takeIf { it.isNotBlank() && it != token }
        mapped to next
    }

    private data class BannerCacheEntry(val url: String?)
    private val bannerUrlCache = ConcurrentHashMap<String, BannerCacheEntry>()

    /** Returns the cached hero banner URL for `(packageName, locale)` if already known. */
    fun peekCachedHeroBannerUrl(packageName: String): String? {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return null
        return bannerUrlCache[cacheKey(pkg)]?.url
    }

    /** True when we already resolved this package in the current locale and confirmed no banner exists. */
    fun isBannerKnownAbsent(packageName: String): Boolean {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return false
        val entry = bannerUrlCache[cacheKey(pkg)] ?: return false
        return entry.url == null
    }

    private fun recordBannerCache(packageName: String, bannerUrl: String?) {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return
        bannerUrlCache[cacheKey(pkg)] = BannerCacheEntry(bannerUrl?.trim()?.takeIf { it.isNotBlank() })
    }

    /** Drops cached detail entries for [packageName], or all entries when null. */
    fun invalidate(packageName: String? = null) {
        if (packageName.isNullOrBlank()) {
            cache.clear()
            bannerUrlCache.clear()
            similarShelfCache.clear()
            return
        }
        val suffix = ":${packageName.trim()}"
        cache.keys.filter { it.endsWith(suffix) }.forEach { cache.remove(it) }
        bannerUrlCache.keys.filter { it.endsWith(suffix) }.forEach { bannerUrlCache.remove(it) }
        similarShelfCache.keys.filter { it.endsWith(suffix) }.forEach { similarShelfCache.remove(it) }
    }

    /**
     * Loads and progressively emits [AppDetailUiState] updates on [Dispatchers.IO]:
     * 1. Restores from in-memory cache immediately if fresh and [forceRefresh] is false.
     * 2. Seeds from [AppRepository.getCachedApp] if no preview was available synchronously.
     * 3. Launches Wave 1 (full Play metadata, Data Safety, screenshots, offer pricing) and
     *    Wave 2 (Play reviews, `relatedClusters` / developer & similar catalogs) in parallel.
     */
    suspend fun loadFullProductDetail(
        packageName: String,
        repository: AppRepository,
        userStarRating: Int = 0,
        forceRefresh: Boolean = false,
        hasSeededState: Boolean = false,
        fromArchive: Boolean = false,
        onStateUpdate: suspend (AppDetailUiState) -> Unit
    ): AppDetailUiState = withContext(Dispatchers.IO) {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) {
            return@withContext AppDetailUiState(
                packageName = pkg,
                isInitialLoading = false,
                isEnriching = false,
                isNotFound = true,
                screenshotsLoaded = true,
                reviewsLoaded = true,
                userStarRating = userStarRating.coerceIn(0, 5)
            ).also { onStateUpdate(it) }
        }

        // Strictly isolated Archive pipeline — ONLY when explicitly opened from Search -> Archive.
        // NEVER reads or writes Google Play's shared detail cache.
        if (fromArchive) {
            val archiveSeed = com.ios27.appstore.data.remote.archive.ArchiveMetadataCache.getArchivedApp(pkg)
            if (archiveSeed != null) {
                if (!hasSeededState) {
                    onStateUpdate(
                        buildSeedState(
                            packageName = pkg,
                            app = archiveSeed,
                            userStarRating = userStarRating,
                            isInitialLoading = false,
                            isEnriching = true
                        ).copy(
                            isArchivedSource = true,
                            isArchivedDelisted = true
                        )
                    )
                }
                return@withContext coroutineScope {
                    val enrichedDeferred = async {
                        runCatchingCancellable {
                            com.ios27.appstore.data.remote.archive.ArchiveAppsClient
                                .fetchFullArchiveDetails(archiveSeed)
                        }
                    }
                    val playCheckDeferred = async {
                        val playRepoCheck = repository as? PlayAppRepository ?: return@async null
                        withTimeoutOrNull(4_000L) {
                            runCatchingCancellable { playRepoCheck.playSource().fetchDetailPayload(pkg) }
                        }
                    }
                    val enriched = enrichedDeferred.await() ?: archiveSeed
                    val playPayload = playCheckDeferred.await()
                    val isDelisted = playPayload?.listing == null &&
                        playPayload?.webApp == null &&
                        playPayload?.itemApp == null
                    val resolvedApp = ((repository as? PlayAppRepository)?.resolveInstallState(enriched) ?: enriched)
                        .copy(metadataSource = if (isDelisted) "archive-delisted" else "archive-regional")
                    val archiveHeroBanner = resolveHeroBannerUrl(
                        appInfo = resolvedApp,
                        webApp = playPayload?.webApp,
                        itemApp = playPayload?.itemApp,
                        iconUrl = resolvedApp.iconUrl
                    )
                    recordBannerCache(pkg, archiveHeroBanner)
                    val finalState = buildSeedState(
                        packageName = pkg,
                        app = resolvedApp,
                        userStarRating = userStarRating,
                        isInitialLoading = false,
                        isEnriching = false
                    ).copy(
                        heroBannerUrl = archiveHeroBanner,
                        screenshotsLoaded = true,
                        reviewsLoaded = true,
                        isArchivedSource = true,
                        isArchivedDelisted = isDelisted
                    )
                    // Intentionally do NOT call storeCache(pkg, finalState) so Play's cache stays 100% isolated.
                    onStateUpdate(finalState)
                    finalState
                }
            }
        }

        ensureCacheFresh()
        if (!forceRefresh) {
            peekCachedDetail(pkg, repository, userStarRating, fromArchive = false)?.let { cached ->
                recordDetailViewSignal(cached)
                onStateUpdate(cached)
                return@withContext cached
            }
        }

        currentCoroutineContext().ensureActive()

        var seedApp: AppInfo? = if (hasSeededState) {
            repository.peekCachedApp(pkg)
                ?.takeUnless { com.ios27.appstore.data.remote.archive.ArchiveAppsClient.isArchiveSource(it.source) }
        } else {
            null
        }
        if (!hasSeededState) {
            seedApp = runCatchingCancellable { repository.getCachedApp(pkg) }
                ?.takeUnless { com.ios27.appstore.data.remote.archive.ArchiveAppsClient.isArchiveSource(it.source) }
            currentCoroutineContext().ensureActive()
            if (seedApp != null) {
                onStateUpdate(
                    buildSeedState(
                        packageName = pkg,
                        app = seedApp,
                        userStarRating = userStarRating,
                        isInitialLoading = false,
                        isEnriching = true
                    )
                )
            }
        }

        val playRepo = repository as? PlayAppRepository
        if (playRepo == null) {
            return@withContext loadViaGenericRepository(
                packageName = pkg,
                repository = repository,
                seedApp = seedApp,
                userStarRating = userStarRating,
                onStateUpdate = onStateUpdate
            )
        }

        val source = playRepo.playSource()
        coroutineScope {
            val payloadDeferred = async {
                runCatchingCancellable { source.fetchDetailPayload(pkg) }
            }
            val reviewsDeferred = async {
                withTimeoutOrNull(SECONDARY_FETCH_TIMEOUT_MS) {
                    runCatchingCancellable { source.fetchPlayReviewsPage(pkg, 20) }
                } ?: PlayReviewPage()
            }
            val clustersDeferred = async {
                withTimeoutOrNull(SECONDARY_FETCH_TIMEOUT_MS) {
                    runCatchingCancellable { source.fetchRelatedClusters(pkg) }
                }.orEmpty()
            }

            val payload = payloadDeferred.await()
            currentCoroutineContext().ensureActive()

            val fallbackLiveApp = if (payload?.listing == null) {
                runCatchingCancellable { playRepo.getApp(pkg) }
            } else {
                null
            }
            currentCoroutineContext().ensureActive()

            val baseAppInfo = when {
                payload?.listing != null -> playRepo.hydrateDetailListing(
                    packageName = pkg,
                    listing = payload.listing,
                    permissions = payload.itemApp?.permissions.orEmpty()
                )
                fallbackLiveApp != null -> fallbackLiveApp
                else -> seedApp
            }

            if (baseAppInfo == null && payload?.webApp == null && payload?.itemApp == null) {
                val notFound = AppDetailUiState(
                    packageName = pkg,
                    isInitialLoading = false,
                    isEnriching = false,
                    isNotFound = true,
                    screenshotsLoaded = true,
                    reviewsLoaded = true,
                    userStarRating = userStarRating.coerceIn(0, 5)
                )
                onStateUpdate(notFound)
                return@coroutineScope notFound
            }

            val effectiveAppInfo = baseAppInfo ?: AppInfo(packageName = pkg, name = pkg)
            val featuredReviews = payload?.itemApp?.featuredReviews.orEmpty()
            val isRealGoogleAccount = GooglePlayAuthManager.authState.value is PlayAuthState.SignedIn
            val isPaidSignal = !effectiveAppInfo.isFree ||
                effectiveAppInfo.rawPriceMicros > 0L ||
                (effectiveAppInfo.rawOriginalPriceMicros ?: 0L) > 0L ||
                (payload?.listing?.hasPaidOrigin == true) ||
                (seedApp != null && (!seedApp.isFree || seedApp.rawPriceMicros > 0L || (seedApp.rawOriginalPriceMicros ?: 0L) > 0L)) ||
                (payload?.webApp != null && !payload.webApp.isFree)
            val isOwnedSignal = isRealGoogleAccount && (payload?.listing?.isOwnedInPlay == true)
            val paidOwnershipState = when {
                !isPaidSignal -> PaidOwnershipState.FREE
                isOwnedSignal -> PaidOwnershipState.PAID_PURCHASED
                else -> PaidOwnershipState.PAID_UNPURCHASED
            }

            val wave1State = buildDetailUiState(
                packageName = pkg,
                appInfo = effectiveAppInfo,
                webApp = payload?.webApp,
                itemApp = payload?.itemApp,
                dataSafety = payload?.dataSafety,
                reviews = featuredReviews,
                moreByDeveloper = emptyList(),
                youMightAlsoLike = emptyList(),
                userStarRating = userStarRating,
                isEnriching = true,
                reviewsLoaded = false,
                paidOwnershipState = paidOwnershipState
            )
            onStateUpdate(wave1State)

            val playReviewsPage = reviewsDeferred.await()
            val rawClusters = clustersDeferred.await()
            currentCoroutineContext().ensureActive()

            val combinedRawReviews = playReviewsPage.reviews + featuredReviews
            val partitioned = partitionAndMapClusters(
                clusters = rawClusters,
                developerName = wave1State.developerName,
                playRepo = playRepo
            )

            val devFallbackNeeded = partitioned.moreByDeveloper.isEmpty() && wave1State.developerName.isNotBlank()
            val fallbackDev = if (devFallbackNeeded) {
                withTimeoutOrNull(SECONDARY_FETCH_TIMEOUT_MS) {
                    runCatchingCancellable { playRepo.appsByDeveloper(wave1State.developerName) }
                }.orEmpty().filter { isSameDeveloper(wave1State.developerName, it.developer) }
            } else {
                emptyList()
            }

            currentCoroutineContext().ensureActive()

            val (dedupedDev, dedupedSim) = cleanRecommendationCatalogs(
                currentPackage = pkg,
                targetDeveloper = wave1State.developerName,
                moreByDeveloper = (partitioned.moreByDeveloper + fallbackDev).map(playRepo::resolveInstallState),
                youMightAlsoLike = partitioned.similarApps.map(playRepo::resolveInstallState),
                strictDeveloperCheck = false
            )
            val similarSeeAllToken = partitioned.similarClusterNextToken?.takeIf { it.isNotBlank() }
            recordSimilarShelf(
                packageName = pkg,
                apps = dedupedSim,
                nextPageToken = similarSeeAllToken,
                targetDeveloper = wave1State.developerName,
                excludeSameDeveloper = dedupedDev.isNotEmpty()
            )
            val similarFeedKey = if (dedupedSim.size > 3 || similarSeeAllToken != null) {
                "similar:$pkg"
            } else {
                null
            }

            val finalState = buildDetailUiState(
                packageName = pkg,
                appInfo = playRepo.resolveInstallState(effectiveAppInfo),
                webApp = payload?.webApp,
                itemApp = payload?.itemApp,
                dataSafety = payload?.dataSafety,
                reviews = combinedRawReviews,
                moreByDeveloper = dedupedDev,
                youMightAlsoLike = dedupedSim,
                youMightAlsoLikeFeedKeyOverride = similarFeedKey,
                userStarRating = userStarRating,
                isEnriching = false,
                reviewsLoaded = true,
                reviewsNextPageToken = playReviewsPage.nextPageUrl,
                paidOwnershipState = paidOwnershipState
            )

            storeCache(pkg, finalState)
            recordDetailViewSignal(finalState)
            onStateUpdate(finalState)
            finalState
        }
    }

    private suspend fun loadViaGenericRepository(
        packageName: String,
        repository: AppRepository,
        seedApp: AppInfo?,
        userStarRating: Int,
        onStateUpdate: suspend (AppDetailUiState) -> Unit
    ): AppDetailUiState = coroutineScope {
        val fullApp = runCatchingCancellable { repository.getApp(packageName) } ?: seedApp
        currentCoroutineContext().ensureActive()
        if (fullApp == null) {
            return@coroutineScope AppDetailUiState(
                packageName = packageName,
                isInitialLoading = false,
                isEnriching = false,
                isNotFound = true,
                screenshotsLoaded = true,
                reviewsLoaded = true,
                userStarRating = userStarRating.coerceIn(0, 5)
            ).also { onStateUpdate(it) }
        }

        val wave1 = buildSeedState(
            packageName = packageName,
            app = fullApp,
            userStarRating = userStarRating,
            isInitialLoading = false,
            isEnriching = true
        ).copy(screenshotsLoaded = true)
        onStateUpdate(wave1)

        val devDef = if (fullApp.developer.isNotBlank()) {
            async {
                withTimeoutOrNull(SECONDARY_FETCH_TIMEOUT_MS) {
                    runCatchingCancellable { repository.appsByDeveloper(fullApp.developer) }
                }.orEmpty()
            }
        } else {
            null
        }
        val relatedDef = async {
            withTimeoutOrNull(SECONDARY_FETCH_TIMEOUT_MS) {
                runCatchingCancellable { repository.relatedApps(fullApp) }
            }.orEmpty()
        }

        val rawDev = devDef?.await().orEmpty()
        val rawSim = relatedDef.await()
        currentCoroutineContext().ensureActive()

        val (dedupedDev, dedupedSim) = cleanRecommendationCatalogs(
            currentPackage = packageName,
            targetDeveloper = fullApp.developer,
            moreByDeveloper = rawDev,
            youMightAlsoLike = rawSim,
            strictDeveloperCheck = true
        )
        val finalState = wave1.copy(
            isEnriching = false,
            reviewsLoaded = true,
            privacySections = mapDataSafetyToPrivacySections(null, fullApp.permissions),
            moreByDeveloper = dedupedDev,
            youMightAlsoLike = dedupedSim,
            youMightAlsoLikeFeedKey = if (dedupedSim.size > 3) "similar:$packageName" else null
        )
        storeCache(packageName, finalState)
        recordDetailViewSignal(finalState)
        onStateUpdate(finalState)
        finalState
    }

    private fun recordDetailViewSignal(state: AppDetailUiState) {
        if (state.isNotFound) return
        runCatching {
            AppApplication.appContext()?.let { ctx ->
                UserTasteProfileStore.recordSignal(ctx, state.appInfo, UserTasteSignalKind.VIEW)
            }
        }
    }

    private fun storeCache(packageName: String, state: AppDetailUiState) {
        if (cache.size >= MAX_CACHE_ENTRIES) {
            val now = System.currentTimeMillis()
            cache.entries.removeIf { now - it.value.cachedAtMs >= CACHE_TTL_MS }
            if (cache.size >= MAX_CACHE_ENTRIES) {
                cache.entries.minByOrNull { it.value.cachedAtMs }?.key?.let { cache.remove(it) }
            }
        }
        cache[cacheKey(packageName)] = CachedDetailState(state)
    }

    private data class PartitionedClusters(
        val moreByDeveloper: List<AppInfo>,
        val similarApps: List<AppInfo>,
        val similarClusterNextToken: String?
    )

    private suspend fun partitionAndMapClusters(
        clusters: List<NamedCluster>,
        developerName: String,
        playRepo: PlayAppRepository
    ): PartitionedClusters {
        if (clusters.isEmpty()) {
            return PartitionedClusters(emptyList(), emptyList(), null)
        }
        val allListings = clusters.flatMap { it.listings }.distinctBy { it.data.packageName }
        val mappedByPkg = playRepo.mapRelatedListings(allListings).associateBy { it.packageName }
        val devList = ArrayList<AppInfo>()
        val simList = ArrayList<AppInfo>()
        var simNextToken: String? = null
        for (cluster in clusters) {
            val apps = cluster.listings.mapNotNull { mappedByPkg[it.data.packageName] }
            if (apps.isEmpty()) continue
            if (isDeveloperCluster(cluster.title, apps, developerName)) {
                val verified = apps.filter { candidate ->
                    if (developerName.isBlank()) {
                        true
                    } else if (candidate.developer.isBlank()) {
                        // Official Play developer cluster item with omitted developer text
                        true
                    } else {
                        isSameDeveloper(developerName, candidate.developer)
                    }
                }
                devList.addAll(verified)
            } else {
                simList.addAll(apps)
                if (simNextToken == null && !cluster.nextPageToken.isNullOrBlank()) {
                    simNextToken = cluster.nextPageToken
                }
            }
        }
        return PartitionedClusters(
            moreByDeveloper = devList,
            similarApps = simList,
            similarClusterNextToken = simNextToken
        )
    }

    internal fun isDeveloperCluster(
        clusterTitle: String,
        apps: List<AppInfo>,
        developerName: String
    ): Boolean {
        val cleanTitle = clusterTitle.trim().lowercase(Locale.US)
        if (cleanTitle.startsWith("more by") ||
            cleanTitle.startsWith("more from") ||
            cleanTitle.contains("more by ") ||
            cleanTitle.contains("more from ")
        ) {
            return true
        }
        val normDev = normalizeDeveloperIdentity(developerName)
        if (normDev.length >= 3 && normalizeDeveloperIdentity(clusterTitle).contains(normDev)) {
            return true
        }
        if (normDev.isNotEmpty() && apps.isNotEmpty()) {
            val matching = apps.count { isSameDeveloper(developerName, it.developer) }
            if (matching == apps.size || (apps.size >= 2 && matching * 10 >= apps.size * 7)) {
                return true
            }
        }
        return false
    }

    // ------------------------------------------------------------------ Pure mapping helpers

    internal fun buildSeedState(
        packageName: String,
        app: AppInfo,
        userStarRating: Int = 0,
        isInitialLoading: Boolean = false,
        isEnriching: Boolean = true
    ): AppDetailUiState {
        val cleanTitle = StoreTextSanitizer.sanitizeSingleLine(app.name).ifBlank { packageName }
        val cleanSub = cleanSingleLine(StoreTextSanitizer.sanitizeSingleLine(app.summary))
        val cleanDev = sanitizeDeveloperName(StoreTextSanitizer.sanitizeSingleLine(app.developer))
        val isPlaySource = isGooglePlaySourceApp(app)
        val archiveMeta = if (!isPlaySource) {
            com.ios27.appstore.data.remote.archive.ArchiveMetadataCache.get(packageName)
        } else {
            null
        }
        val compat = evaluateCompatibility(
            minAndroidVersionRaw = null,
            minSdkVersion = archiveMeta?.minSdk,
            supportedAbis = archiveMeta?.supportedAbis.orEmpty(),
            isPlayAvailable = null,
            playRestrictionLabel = null,
            deviceSdk = android.os.Build.VERSION.SDK_INT,
            deviceAbis = android.os.Build.SUPPORTED_ABIS?.toList().orEmpty()
        )
        val rawCategory = app.category.trim()
        val isGame = isGameOnly(app) || rawCategory.startsWith("GAME_", ignoreCase = true)
        val catDisplay = formatDisplayCategory(rawCategory)
        val catFeed = buildCategoryFeedKey(rawCategory, isGame)
        val chartRank = app.chartRank.coerceAtLeast(0)
        val ageRating = formatAgeRating(app.ageRating)
        val sizeInfo = formatSizeBreakdown(app.sizeBytes)
        val langInfo = resolveLanguageBreakdown(app.languages)
        val metadataFeedKeys = buildMetadataFeedKeys(
            rawCategory = rawCategory,
            isGame = isGame,
            chartRank = chartRank,
            ageRating = ageRating,
            primaryLanguageCode = langInfo.primaryCode,
            languagesSummary = langInfo.summary
        )
        val (updatedDate, updatedRel) = resolveUpdatedDates(
            rawWebUpdated = null,
            rawItemUpdated = null,
            rawAppInfoUpdated = null,
            updatedAtMillis = app.updatedAt
        )
        val shots = mapScreenshots(emptyList(), app.screenshots, app.iconUrl)
        val downloads = formatDownloadsCount(app.downloadCount)
        val tags = buildGenreTags(emptyList(), catDisplay, catFeed, isGame)

        return AppDetailUiState(
            packageName = packageName,
            appInfo = app,
            isInitialLoading = isInitialLoading,
            isEnriching = isEnriching,
            isNotFound = false,
            title = cleanTitle,
            subtitle = cleanSub,
            developerName = cleanDev,
            developerId = "",
            iconUrl = app.iconUrl,
            heroBannerUrl = resolveHeroBannerUrl(
                appInfo = app,
                webApp = null,
                itemApp = null,
                iconUrl = app.iconUrl
            ),
            hasInAppPurchases = app.offersIap == true,
            offersIap = app.offersIap,
            iapRangeText = null,
            rating = app.rating.coerceIn(0f, 5f),
            ratingCount = app.ratingCount.coerceAtLeast(0L),
            ratingCountFormatted = formatRatingCount(app.ratingCount),
            ageRating = ageRating,
            ageRatingDetail = "",
            downloadsFormatted = downloads,
            chartRank = chartRank,
            categoryName = catDisplay,
            categoryFeedKey = catFeed,
            ageRatingFeedKey = metadataFeedKeys.ageRatingFeedKey,
            chartRankFeedKey = metadataFeedKeys.chartRankFeedKey,
            languageFeedKey = metadataFeedKeys.languageFeedKey,
            sizeBytes = app.sizeBytes.coerceAtLeast(0L),
            sizeFormatted = sizeInfo.formatted,
            sizeNumberOnly = sizeInfo.numberOnly,
            sizeUnitOnly = sizeInfo.unitOnly,
            primaryLanguageCode = langInfo.primaryCode,
            additionalLanguagesCount = langInfo.additionalCount,
            languagesSummary = langInfo.summary,
            languagesExpanded = langInfo.expanded,
            minAndroidVersion = compat.minAndroidVersion,
            minSdkVersion = compat.minSdkVersion,
            supportedAbis = compat.supportedAbis,
            compatibilityState = compat.state,
            compatibilityReason = compat.reason,
            compatibilityExpanded = "",
            versionName = app.versionName,
            updatedDate = updatedDate,
            updatedRelative = updatedRel,
            whatsNewChangelog = StoreTextSanitizer.sanitizeMultiLine(app.changelog),
            screenshots = shots,
            screenshotsLoaded = shots.isNotEmpty(),
            trailerUrl = null,
            videoThumbnailUrl = null,
            description = StoreTextSanitizer.sanitizeMultiLine(app.description),
            editorialNote = null,
            tags = tags,
            reviews = emptyList(),
            reviewsLoaded = false,
            userStarRating = userStarRating.coerceIn(0, 5),
            privacySections = emptyList(),
            developerWebsiteUrl = null,
            privacyPolicyUrl = null,
            developerEmail = null,
            copyrightText = if (cleanDev.isNotBlank()) "© $cleanDev" else "",
            moreByDeveloper = emptyList(),
            youMightAlsoLike = emptyList(),
            isGooglePlaySource = isPlaySource,
            youMightAlsoLikeFeedKey = null,
            paidOwnershipState = when {
                app.isOwnedPaidApp && GooglePlayAuthManager.authState.value is PlayAuthState.SignedIn ->
                    PaidOwnershipState.PAID_PURCHASED
                !app.isFree || app.rawPriceMicros > 0L || (app.rawOriginalPriceMicros ?: 0L) > 0L ->
                    PaidOwnershipState.PAID_UNPURCHASED
                else -> PaidOwnershipState.FREE
            }
        )
    }

    internal fun buildDetailUiState(
        packageName: String,
        appInfo: AppInfo,
        webApp: App?,
        itemApp: App?,
        dataSafety: DataSafetyReport?,
        reviews: List<Review>,
        moreByDeveloper: List<AppInfo>,
        youMightAlsoLike: List<AppInfo>,
        youMightAlsoLikeFeedKeyOverride: String? = null,
        userStarRating: Int,
        isEnriching: Boolean,
        reviewsLoaded: Boolean,
        reviewsNextPageToken: String? = null,
        paidOwnershipState: PaidOwnershipState = PaidOwnershipState.FREE
    ): AppDetailUiState {
        val title = StoreTextSanitizer.sanitizeSingleLine(
            webApp?.displayName?.takeIf { it.isNotBlank() }
                ?: itemApp?.displayName?.takeIf { it.isNotBlank() }
                ?: appInfo.name
        ).ifBlank { packageName }

        val subtitle = cleanSingleLine(
            StoreTextSanitizer.sanitizeSingleLine(
                itemApp?.tagline?.takeIf { it.isNotBlank() }
                    ?: webApp?.shortDescription?.takeIf { it.isNotBlank() }
                    ?: itemApp?.shortDescription?.takeIf { it.isNotBlank() }
                    ?: appInfo.summary
            )
        )

        val developerName = sanitizeDeveloperName(
            StoreTextSanitizer.sanitizeSingleLine(
                webApp?.developerName?.takeIf { it.isNotBlank() }
                    ?: itemApp?.developerName?.takeIf { it.isNotBlank() }
                    ?: dataSafety?.developerInfo?.name?.takeIf { it.isNotBlank() }
                    ?: appInfo.developer
            )
        )

        val developerId = itemApp?.developerId?.trim()?.takeIf { it.isNotBlank() }
            ?: dataSafety?.developerInfo?.devId?.trim()?.takeIf { it.isNotBlank() && it != "unknown" }
            ?: ""

        val iconUrl = appInfo.iconUrl
            ?: webApp?.iconArtwork?.url?.takeIf { it.isNotBlank() }?.let { upgradePlayImageUrl(it, 256) }
            ?: itemApp?.iconArtwork?.url?.takeIf { it.isNotBlank() }?.let { upgradePlayImageUrl(it, 256) }

        val iapRangeText = itemApp?.inAppPurchases?.trim()?.takeIf { it.isNotBlank() }
        val isPlaySource = isGooglePlaySourceApp(appInfo) || itemApp != null || webApp != null
        val offersIapResolved: Boolean? = when {
            iapRangeText != null || appInfo.offersIap == true -> true
            itemApp != null || webApp != null -> false
            else -> appInfo.offersIap
        }
        val hasIap = offersIapResolved == true

        val rating = (
            itemApp?.rating?.average?.takeIf { it > 0f }
                ?: webApp?.rating?.average?.takeIf { it > 0f }
                ?: appInfo.rating
            ).coerceIn(0f, 5f)

        val ratingCount = resolveBestRatingCount(webApp, itemApp, appInfo.ratingCount)
        val ratingCountFormatted = formatRatingCount(ratingCount)

        val rawAgeTitle = itemApp?.contentRating?.title?.takeIf { it.isNotBlank() }
            ?: webApp?.contentRating?.title?.takeIf { it.isNotBlank() }
            ?: appInfo.ageRating
        val ageRating = formatAgeRating(rawAgeTitle)
        val ageRatingDetail = buildAgeRatingDetail(webApp?.contentRating, itemApp?.contentRating)

        val downloadsFormatted = webApp?.downloadString?.trim()?.takeIf { it.isNotBlank() }
            ?: itemApp?.downloadString?.trim()?.takeIf { it.isNotBlank() }
            ?: formatDownloadsCount(
                maxOf(
                    itemApp?.installsExact ?: 0L,
                    itemApp?.installs ?: 0L,
                    webApp?.installs ?: 0L,
                    appInfo.downloadCount
                )
            )

        val chartRank = itemApp?.topChart?.rank?.takeIf { it > 0 } ?: appInfo.chartRank.coerceAtLeast(0)

        val rawCategory = webApp?.categoryName?.takeIf { it.isNotBlank() }
            ?: itemApp?.categoryName?.takeIf { it.isNotBlank() }
            ?: appInfo.category
        val isGame = isGameOnly(appInfo) || rawCategory.startsWith("GAME_", ignoreCase = true)
        val categoryName = formatDisplayCategory(rawCategory)
        val categoryFeedKey = buildCategoryFeedKey(rawCategory, isGame)

        val sizeBytes = appInfo.sizeBytes.takeIf { it > 0L }
            ?: itemApp?.size?.takeIf { it > 0L }
            ?: 0L
        val sizeInfo = formatSizeBreakdown(sizeBytes)
        val langInfo = resolveLanguageBreakdown(appInfo.languages)
        val compat = resolveCompatibility(itemApp)

        val isSignedInAccount = GooglePlayAuthManager.authState.value is PlayAuthState.SignedIn
        val hasAuthoritativeSignedInVersion = isSignedInAccount && appInfo.versionCode > 0L
        val versionName = if (hasAuthoritativeSignedInVersion) {
            appInfo.versionName.trim().takeIf { it.isNotBlank() }
                ?: itemApp?.versionName?.trim()?.takeIf { it.isNotBlank() }
                ?: webApp?.versionName?.trim()?.takeIf { it.isNotBlank() }
                ?: appInfo.versionName
        } else {
            itemApp?.versionName?.trim()?.takeIf { it.isNotBlank() }
                ?: webApp?.versionName?.trim()?.takeIf { it.isNotBlank() }
                ?: appInfo.versionName
        }

        val (updatedDate, updatedRelative) = resolveUpdatedDates(
            rawWebUpdated = webApp?.updatedOn,
            rawItemUpdated = itemApp?.updatedOn,
            rawAppInfoUpdated = itemApp?.appInfo?.appInfoMap?.get("UPDATED_ON"),
            updatedAtMillis = appInfo.updatedAt
        )

        val changelog = StoreTextSanitizer.sanitizeMultiLine(
            webApp?.changes?.takeIf { it.isNotBlank() }
                ?: itemApp?.changes?.takeIf { it.isNotBlank() }
                ?: appInfo.changelog
        )

        val screenshots = mapScreenshots(
            rawArtworks = webApp?.screenshots.orEmpty(),
            fallbackUrls = appInfo.screenshots,
            iconUrl = iconUrl,
            extraArtworks = itemApp?.screenshots.orEmpty()
        )

        val promoMedia = resolvePromoVideo(itemApp = itemApp, webApp = webApp, iconUrl = iconUrl)
        val trailerUrl = promoMedia.trailerUrl
        val videoThumbnailUrl = promoMedia.videoThumbnailUrl
        val promoVideo = promoMedia.promoVideo

        val metadataFeedKeys = buildMetadataFeedKeys(
            rawCategory = rawCategory,
            isGame = isGame,
            chartRank = chartRank,
            ageRating = ageRating,
            primaryLanguageCode = langInfo.primaryCode,
            languagesSummary = langInfo.summary
        )

        val description = StoreTextSanitizer.sanitizeMultiLine(
            webApp?.description?.takeIf { it.isNotBlank() }
                ?: itemApp?.description?.takeIf { it.isNotBlank() }
                ?: appInfo.description
        )

        val editorialNote = resolveEditorialNote(itemApp?.editorReason)

        val combinedTags = (webApp?.tags.orEmpty() + itemApp?.tags.orEmpty())
        val tags = buildGenreTags(combinedTags, categoryName, categoryFeedKey, isGame)

        val mappedReviews = mapReviews(reviews)

        val effectivePermissions = itemApp?.permissions?.takeIf { it.isNotEmpty() } ?: appInfo.permissions
        val privacySections = mapDataSafetyToPrivacySections(dataSafety, effectivePermissions)

        val developerWebsiteUrl = sanitizeHttpUrl(
            webApp?.developerWebsite?.takeIf { it.isNotBlank() }
                ?: itemApp?.developerWebsite?.takeIf { it.isNotBlank() }
                ?: dataSafety?.developerInfo?.website
        )
        val privacyPolicyUrl = sanitizeHttpUrl(
            dataSafety?.privacyUrl?.takeIf { it.isNotBlank() }
                ?: itemApp?.privacyPolicyUrl
        )
        val developerEmail = sanitizeEmail(
            webApp?.developerEmail?.takeIf { it.isNotBlank() }
                ?: itemApp?.developerEmail?.takeIf { it.isNotBlank() }
                ?: itemApp?.support?.developerEmail?.takeIf { it.isNotBlank() }
                ?: dataSafety?.developerInfo?.email
        )
        val copyrightText = if (developerName.isNotBlank()) "© $developerName" else ""

        val resolvedVersionCode = if (hasAuthoritativeSignedInVersion) {
            appInfo.versionCode
        } else {
            maxOf(
                itemApp?.versionCode ?: 0L,
                webApp?.versionCode ?: 0L,
                appInfo.versionCode
            )
        }
        val heroBannerUrl = resolveHeroBannerUrl(
            appInfo = appInfo,
            webApp = webApp,
            itemApp = itemApp,
            iconUrl = iconUrl
        )
        recordBannerCache(packageName, heroBannerUrl)
        val enrichedAppInfo = appInfo.copy(
            name = title,
            developer = developerName,
            iconUrl = iconUrl,
            summary = subtitle.ifBlank { appInfo.summary },
            description = description.ifBlank { appInfo.description },
            changelog = changelog.ifBlank { appInfo.changelog },
            versionName = versionName.ifBlank { appInfo.versionName },
            versionCode = resolvedVersionCode,
            sizeBytes = sizeBytes,
            rating = rating,
            ratingCount = ratingCount,
            hasRealRatings = rating > 0f || ratingCount > 0L,
            category = rawCategory.ifBlank { appInfo.category },
            ageRating = ageRating,
            chartRank = chartRank,
            permissions = effectivePermissions,
            offersIap = hasIap || appInfo.offersIap == true,
            isOwnedPaidApp = paidOwnershipState == PaidOwnershipState.PAID_PURCHASED
        )

        val (dedupedDev, dedupedSim) = cleanRecommendationCatalogs(
            currentPackage = packageName,
            targetDeveloper = developerName,
            moreByDeveloper = moreByDeveloper,
            youMightAlsoLike = youMightAlsoLike,
            strictDeveloperCheck = false
        )

        return AppDetailUiState(
            packageName = packageName,
            appInfo = enrichedAppInfo,
            isInitialLoading = false,
            isEnriching = isEnriching,
            isNotFound = false,
            title = title,
            subtitle = subtitle,
            developerName = developerName,
            developerId = developerId,
            iconUrl = iconUrl,
            heroBannerUrl = heroBannerUrl,
            hasInAppPurchases = hasIap,
            offersIap = offersIapResolved,
            iapRangeText = iapRangeText,
            rating = rating,
            ratingCount = ratingCount,
            ratingCountFormatted = ratingCountFormatted,
            ageRating = ageRating,
            ageRatingDetail = ageRatingDetail,
            downloadsFormatted = downloadsFormatted,
            chartRank = chartRank,
            categoryName = categoryName,
            categoryFeedKey = categoryFeedKey,
            ageRatingFeedKey = metadataFeedKeys.ageRatingFeedKey,
            chartRankFeedKey = metadataFeedKeys.chartRankFeedKey,
            languageFeedKey = metadataFeedKeys.languageFeedKey,
            sizeBytes = sizeBytes,
            sizeFormatted = sizeInfo.formatted,
            sizeNumberOnly = sizeInfo.numberOnly,
            sizeUnitOnly = sizeInfo.unitOnly,
            primaryLanguageCode = langInfo.primaryCode,
            additionalLanguagesCount = langInfo.additionalCount,
            languagesSummary = langInfo.summary,
            languagesExpanded = langInfo.expanded,
            minAndroidVersion = compat.minAndroidVersion,
            minSdkVersion = compat.minSdkVersion,
            supportedAbis = compat.supportedAbis,
            compatibilityState = compat.state,
            compatibilityReason = compat.reason,
            compatibilityExpanded = "",
            versionName = versionName,
            updatedDate = updatedDate,
            updatedRelative = updatedRelative,
            whatsNewChangelog = changelog,
            screenshots = screenshots,
            screenshotsLoaded = true,
            trailerUrl = trailerUrl,
            videoThumbnailUrl = videoThumbnailUrl,
            promoVideo = promoVideo,
            description = description,
            editorialNote = editorialNote,
            tags = tags,
            reviews = mappedReviews,
            reviewsLoaded = reviewsLoaded,
            reviewsNextPageToken = reviewsNextPageToken?.trim()?.takeIf { it.isNotBlank() },
            isLoadingMoreReviews = false,
            hasMoreReviews = !reviewsNextPageToken.isNullOrBlank(),
            userStarRating = userStarRating.coerceIn(0, 5),
            privacySections = privacySections,
            developerWebsiteUrl = developerWebsiteUrl,
            privacyPolicyUrl = privacyPolicyUrl,
            developerEmail = developerEmail,
            copyrightText = copyrightText,
            moreByDeveloper = dedupedDev,
            youMightAlsoLike = dedupedSim,
            youMightAlsoLikeFeedKey = youMightAlsoLikeFeedKeyOverride
                ?: if (dedupedSim.size > 3) "similar:$packageName" else null,
            paidOwnershipState = paidOwnershipState,
            isGooglePlaySource = isPlaySource
        )
    }

    internal fun resolveScreenshotOrientation(width: Int, height: Int): ScreenshotOrientation = when {
        width <= 0 || height <= 0 -> ScreenshotOrientation.UNKNOWN
        width > height -> ScreenshotOrientation.LANDSCAPE
        height > width -> ScreenshotOrientation.PORTRAIT
        else -> ScreenshotOrientation.SQUARE
    }

    /**
     * Resolves an authentic landscape hero banner URL strictly for Google Play and
     * Archive/Regional apps (explicitly excluding F-Droid, IzzyOnDroid, and GitHub Releases):
     * 1. Pre-seeded editorial/hero artwork or Archive/Aptoide `graphic` (`featuredImageUrl` / `featureGraphicUrl`),
     * 2. Official Google Play Feature Graphic (`coverArtwork`, imageType = 2, 1024x500),
     * 3. Shared locale-keyed in-memory banner cache.
     * Never falls back to app icons, portrait screenshots, or low-resolution thumbnails.
     */
    private fun resolveHeroBannerUrl(
        appInfo: AppInfo,
        webApp: App?,
        itemApp: App?,
        iconUrl: String?
    ): String? {
        val src = appInfo.source.trim().lowercase(Locale.ROOT)
        if (src.startsWith("fdroid_repo:") ||
            src == "fdroid" ||
            src == "izzyondroid" ||
            src.startsWith("github_releases:") ||
            src == "github"
        ) {
            return null
        }
        fun validCandidate(raw: String?, upgradePlayWidth: Int? = null): String? {
            val clean = raw?.trim()?.takeIf {
                it.startsWith("http://", ignoreCase = true) ||
                    it.startsWith("https://", ignoreCase = true)
            } ?: return null
            if (!iconUrl.isNullOrBlank() && samePlayAsset(clean, iconUrl)) return null
            return if (upgradePlayWidth != null &&
                (clean.contains("googleusercontent.com", ignoreCase = true) ||
                    clean.contains("ggpht.com", ignoreCase = true))
            ) {
                upgradePlayImageUrl(clean, upgradePlayWidth)
            } else {
                clean
            }
        }
        return validCandidate(appInfo.featuredImageUrl, 1280)
            ?: validCandidate(appInfo.featureGraphicUrl, 1280)
            ?: validCandidate(webApp?.coverArtwork?.url, 1280)
            ?: validCandidate(itemApp?.coverArtwork?.url, 1280)
            ?: validCandidate(peekCachedHeroBannerUrl(appInfo.packageName), 1280)
    }

    internal fun mapScreenshots(
        rawArtworks: List<Artwork>,
        fallbackUrls: List<String>,
        iconUrl: String?,
        extraArtworks: List<Artwork> = emptyList()
    ): List<ScreenshotMedia> {
        val dimsByRawKey = HashMap<String, Pair<Int, Int>>()
        fun indexDimensions(art: Artwork) {
            val w = art.width
            val h = art.height
            if (w <= 0 || h <= 0) return
            val url = art.url.trim()
            if (url.isNotBlank()) {
                dimsByRawKey.putIfAbsent(rawPlayImageUrl(url), w to h)
            }
            val alt = art.urlAlt.trim()
            if (alt.isNotBlank()) {
                dimsByRawKey.putIfAbsent(rawPlayImageUrl(alt), w to h)
            }
        }
        rawArtworks.forEach(::indexDimensions)
        extraArtworks.forEach(::indexDimensions)

        val seenRaw = HashSet<String>()
        val result = ArrayList<ScreenshotMedia>()

        for (art in rawArtworks + extraArtworks) {
            val rawUrl = art.url.trim()
            if (rawUrl.isBlank() || samePlayAsset(rawUrl, iconUrl)) continue
            val dedupKey = rawPlayImageUrl(rawUrl)
            if (!seenRaw.add(dedupKey)) continue
            val upgraded = upgradePlayImageUrl(rawUrl, 1280)
            val nonWebp = nonWebpPlayImageUrl(rawUrl, 1280)
            val fallback = art.urlAlt.trim()
                .takeIf { it.isNotBlank() }
                ?.let { rawPlayImageUrl(it) }
                ?: dedupKey
            val (width, height) = if (art.width > 0 && art.height > 0) {
                art.width to art.height
            } else {
                dimsByRawKey[dedupKey] ?: (0 to 0)
            }
            result += ScreenshotMedia(
                url = upgraded,
                fallbackUrl = fallback,
                nonWebpFallbackUrl = nonWebp,
                width = width,
                height = height,
                orientation = resolveScreenshotOrientation(width, height)
            )
        }

        if (result.isEmpty()) {
            for (rawUrl in fallbackUrls) {
                val trimmed = rawUrl.trim()
                if (trimmed.isBlank() || samePlayAsset(trimmed, iconUrl)) continue
                val dedupKey = rawPlayImageUrl(trimmed)
                if (!seenRaw.add(dedupKey)) continue
                result += ScreenshotMedia(
                    url = upgradePlayImageUrl(trimmed, 1280),
                    fallbackUrl = dedupKey,
                    nonWebpFallbackUrl = nonWebpPlayImageUrl(trimmed, 1280),
                    width = 0,
                    height = 0,
                    orientation = ScreenshotOrientation.UNKNOWN
                )
            }
        }
        return result
    }

    internal data class MetadataFeedKeys(
        val ageRatingFeedKey: String?,
        val chartRankFeedKey: String?,
        val languageFeedKey: String?
    )

    internal fun buildMetadataFeedKeys(
        rawCategory: String,
        isGame: Boolean,
        chartRank: Int,
        ageRating: String,
        primaryLanguageCode: String,
        languagesSummary: String
    ): MetadataFeedKeys {
        val typeToken = if (isGame) "GAME" else "APPLICATION"
        val cleanCategory = rawCategory.trim()
        val effectiveCategory = cleanCategory.ifBlank { typeToken }
        // Disabled: chartRank cannot guarantee a 1:1 match against PlayAppRepository's
        // CHART_TOP_SELLING_FREE stream across all paid/grossing/category charts.
        val chartRankKey: String? = null
        val cleanAge = ageRating.trim()
        val ageKey = if (cleanAge.isNotEmpty()) {
            "age_rating:${urlEncode(cleanAge)}|$typeToken|$effectiveCategory"
        } else {
            null
        }
        val cleanLangCode = primaryLanguageCode.trim()
        val cleanLangSummary = languagesSummary.trim()
        val langKey = if (cleanLangCode.isNotEmpty() && cleanLangSummary.isNotEmpty()) {
            "lang_apps:$cleanLangCode|${urlEncode(cleanLangSummary)}|$typeToken|$effectiveCategory"
        } else {
            null
        }
        return MetadataFeedKeys(
            ageRatingFeedKey = ageKey,
            chartRankFeedKey = chartRankKey,
            languageFeedKey = langKey
        )
    }

    internal data class ResolvedPromoMedia(
        val trailerUrl: String?,
        val videoThumbnailUrl: String?,
        val promoVideo: PromoVideoMedia?
    )

    internal fun resolvePromoVideo(
        itemApp: App?,
        webApp: App?,
        iconUrl: String?
    ): ResolvedPromoMedia {
        val itemTrailer = itemApp?.trailerUrl?.trim()?.takeIf { it.isNotBlank() }
        val webTrailer = webApp?.trailerUrl?.trim()?.takeIf { it.isNotBlank() }
        val itemArtworkVideo = itemApp?.videoArtwork?.url?.trim()?.takeIf { isRealVideoUrl(it) }
        val webArtworkVideo = webApp?.videoArtwork?.url?.trim()?.takeIf { isRealVideoUrl(it) }

        val rawVideoUrl = (itemTrailer ?: webTrailer ?: itemArtworkVideo ?: webArtworkVideo)
            ?.let(::normalizeExternalUrl)
            ?.takeIf { it.isNotBlank() }

        val youtubeId = rawVideoUrl?.let(::extractYoutubeVideoId)
        val videoUrl = if (
            rawVideoUrl != null &&
            youtubeId != null &&
            (rawVideoUrl.contains("/video/lava/", ignoreCase = true) ||
                rawVideoUrl.contains("yt:movie:", ignoreCase = true) ||
                rawVideoUrl.contains("yt%3Amovie%3A", ignoreCase = true))
        ) {
            "https://www.youtube.com/watch?v=$youtubeId"
        } else {
            rawVideoUrl
        }

        val rawThumb = itemApp?.videoArtwork?.url?.trim()?.takeIf { it.isNotBlank() && !isRealVideoUrl(it) }
            ?: webApp?.videoArtwork?.url?.trim()?.takeIf { it.isNotBlank() && !isRealVideoUrl(it) }
        val resolvedThumb = rawThumb
            ?.takeIf { !samePlayAsset(it, iconUrl) }
            ?.let { upgradePlayImageUrl(it, 1280) }
            ?: youtubeId?.let { "https://img.youtube.com/vi/$it/hqdefault.jpg" }

        val promoVideo = if (!videoUrl.isNullOrBlank()) {
            val aspect = listOfNotNull(itemApp?.videoArtwork, webApp?.videoArtwork)
                .firstOrNull { it.width > 0 && it.height > 0 }
                ?.let { it.width.toFloat() / it.height.toFloat() }
                ?: (16f / 9f)
            PromoVideoMedia(
                videoUrl = videoUrl,
                youtubeVideoId = youtubeId,
                thumbnailUrl = resolvedThumb,
                aspectRatio = aspect
            )
        } else {
            null
        }

        return ResolvedPromoMedia(
            trailerUrl = videoUrl,
            videoThumbnailUrl = resolvedThumb,
            promoVideo = promoVideo
        )
    }

    internal fun extractYoutubeVideoId(rawUrl: String?): String? {
        val normalized = normalizeExternalUrl(rawUrl ?: return null) ?: return null
        YT_MOVIE_REGEX.find(normalized)
            ?.groupValues
            ?.getOrNull(1)
            ?.trim()
            ?.takeIf { YOUTUBE_ID_REGEX.matches(it) }
            ?.let { return it }
        val uri = runCatching { URI(normalized) }.getOrNull() ?: return null
        val host = uri.host?.lowercase(Locale.US)
            ?.removePrefix("www.")
            ?.removePrefix("m.")
            ?.removePrefix("music.")
            ?: return null
        val pathSegments = uri.path.orEmpty().split('/').filter { it.isNotBlank() }
        val candidate: String? = when (host) {
            "youtu.be" -> pathSegments.firstOrNull()
            "youtube.com", "youtube-nocookie.com" -> {
                val first = pathSegments.firstOrNull()?.lowercase(Locale.US)
                when {
                    first == "watch" || first == null -> extractQueryParam(uri.rawQuery, "v")
                    first == "embed" || first == "shorts" || first == "live" || first == "v" ->
                        pathSegments.getOrNull(1)
                    else -> extractQueryParam(uri.rawQuery, "v")
                }
            }
            else -> null
        }
        val clean = candidate?.trim()?.takeIf { YOUTUBE_ID_REGEX.matches(it) }
        return clean
    }

    internal fun isRealVideoUrl(rawUrl: String?): Boolean {
        val normalized = normalizeExternalUrl(rawUrl ?: return false) ?: return false
        if (extractYoutubeVideoId(normalized) != null) return true
        val path = normalized.substringBefore('?').substringBefore('#').lowercase(Locale.US)
        return path.endsWith(".mp4") ||
            path.endsWith(".m3u8") ||
            path.endsWith(".webm") ||
            path.endsWith(".mov")
    }

    private fun normalizeExternalUrl(raw: String): String? {
        val decoded = WebPlaySource.decodeHtmlText(raw).trim()
        if (decoded.isEmpty()) return null
        return when {
            decoded.startsWith("//") -> "https:$decoded"
            decoded.startsWith("http://", ignoreCase = true) -> "https://${decoded.substring(7)}"
            decoded.startsWith("https://", ignoreCase = true) -> decoded
            else -> null
        }
    }

    private fun extractQueryParam(rawQuery: String?, name: String): String? {
        if (rawQuery.isNullOrBlank()) return null
        for (pair in rawQuery.split('&')) {
            val eqIdx = pair.indexOf('=')
            val key = if (eqIdx >= 0) pair.substring(0, eqIdx) else pair
            if (key == name && eqIdx >= 0 && eqIdx + 1 < pair.length) {
                return runCatching {
                    URLDecoder.decode(pair.substring(eqIdx + 1), StandardCharsets.UTF_8.name())
                }.getOrDefault(pair.substring(eqIdx + 1))
            }
        }
        return null
    }

    private fun urlEncode(value: String): String = runCatching {
        URLEncoder.encode(value, StandardCharsets.UTF_8.name())
    }.getOrDefault(value)

    internal fun mergePlayReviews(
        primary: List<Review>,
        featured: List<Review>
    ): List<DetailedReview> = mapReviews(primary + featured)

    internal fun mapReviews(reviews: List<Review>): List<DetailedReview> {
        if (reviews.isEmpty()) return emptyList()
        val seenKeys = HashSet<String>()
        val result = ArrayList<DetailedReview>(reviews.size)

        reviews.forEachIndexed { index, review ->
            val comment = StoreTextSanitizer.sanitizeMultiLine(review.comment)
            val title = StoreTextSanitizer.sanitizeSingleLine(review.title)
            if (comment.isBlank() && title.isBlank()) return@forEachIndexed

            val author = StoreTextSanitizer.sanitizeSingleLine(review.userName)
                .ifBlank { "Google Play User" }
            val dedupKey = review.commentId.trim().takeIf { it.isNotBlank() }
                ?: "${author.lowercase(Locale.US)}|${review.timeStamp}|${comment.take(48)}"
            if (!seenKeys.add(dedupKey)) return@forEachIndexed

            val id = review.commentId.trim().takeIf { it.isNotBlank() }
                ?: "rev_${index}_${dedupKey.hashCode()}"
            val replyText = StoreTextSanitizer.sanitizeMultiLine(review.replyText)
                .takeIf { it.isNotBlank() }
            val replyDate = if (replyText != null && review.replyTimeStamp > 0L) {
                formatEpochDate(review.replyTimeStamp)
            } else {
                null
            }

            result += DetailedReview(
                id = id,
                title = title,
                rating = review.rating.coerceIn(1, 5),
                dateFormatted = if (review.timeStamp > 0L) formatEpochDate(review.timeStamp) else "",
                authorName = author,
                comment = comment,
                appVersion = review.appVersion.trim(),
                developerReplyText = replyText,
                developerReplyDate = replyDate,
                sourceLabel = "Google Play"
            )
        }
        return result
    }

    internal fun mapDataSafetyToPrivacySections(
        report: DataSafetyReport?,
        permissions: List<String> = emptyList()
    ): List<PrivacySectionData> {
        val sections = ArrayList<PrivacySectionData>()

        if (report != null) {
            val sharedEntry = report.entries.firstOrNull { it.type == DataSafetyEntryType.DATA_SHARED }
            val collectedEntry = report.entries.firstOrNull { it.type == DataSafetyEntryType.DATA_COLLECTED }
            val securityEntry = report.entries.firstOrNull { it.type == DataSafetyEntryType.SECURITY_PRACTICES }

            if (sharedEntry != null && hasAnyEntryContent(sharedEntry)) {
                val items = extractPrivacyItems(sharedEntry)
                val isNoShared = items.isEmpty() &&
                    sharedEntry.name.contains("no data shared", ignoreCase = true)
                when {
                    items.isNotEmpty() && hasTrackingOrAdvertisingPurpose(sharedEntry) -> {
                        sections += PrivacySectionData(
                            kind = PrivacyCardKind.TRACKING,
                            title = "Data Shared for Advertising",
                            subtitle = cleanPrivacySubtitle(sharedEntry.description).ifBlank {
                                "The developer declares these data types may be shared with third parties for advertising, marketing, or analytics."
                            },
                            items = items
                        )
                    }
                    items.isNotEmpty() -> {
                        sections += PrivacySectionData(
                            kind = PrivacyCardKind.SAFETY_SUMMARY,
                            title = cleanPrivacyHeading(sharedEntry.name, "Data Shared With Third Parties"),
                            subtitle = cleanPrivacySubtitle(sharedEntry.description).ifBlank {
                                "The developer declares these data types may be shared with other companies or organizations."
                            },
                            items = items
                        )
                    }
                    isNoShared -> {
                        sections += PrivacySectionData(
                            kind = PrivacyCardKind.SAFETY_SUMMARY,
                            title = cleanPrivacyHeading(sharedEntry.name, "No Data Shared With Third Parties"),
                            subtitle = cleanPrivacySubtitle(sharedEntry.description).ifBlank {
                                "The developer says this app doesn't share user data with other companies or organizations."
                            },
                            items = emptyList()
                        )
                    }
                }
            }

            if (collectedEntry != null && hasAnyEntryContent(collectedEntry)) {
                val items = extractPrivacyItems(collectedEntry)
                val isNoCollected = items.isEmpty() &&
                    collectedEntry.name.contains("no data collected", ignoreCase = true)
                if (items.isNotEmpty()) {
                    sections += PrivacySectionData(
                        kind = PrivacyCardKind.LINKED,
                        title = cleanPrivacyHeading(collectedEntry.name, "Data Collected by App"),
                        subtitle = cleanPrivacySubtitle(collectedEntry.description).ifBlank {
                            "The developer declares this app may collect the following data types:"
                        },
                        items = items
                    )
                } else if (isNoCollected) {
                    sections += PrivacySectionData(
                        kind = PrivacyCardKind.SAFETY_SUMMARY,
                        title = cleanPrivacyHeading(collectedEntry.name, "No Data Collected"),
                        subtitle = cleanPrivacySubtitle(collectedEntry.description).ifBlank {
                            "The developer says this app doesn't collect user data."
                        },
                        items = emptyList()
                    )
                }
            }

            if (securityEntry != null && hasAnyEntryContent(securityEntry)) {
                val securityItems = securityEntry.subEntries.mapNotNull { sub ->
                    val label = WebPlaySource.decodeHtmlText(sub.name).trim()
                    if (label.isBlank()) null
                    else PrivacyCategoryItem(label = label, iconType = PrivacyIconType.SECURITY_SHIELD)
                }.distinctBy { it.label }

                val summaryCopy = securityEntry.subEntries.mapNotNull { sub ->
                    cleanPrivacySubtitle(sub.description).takeIf { it.isNotBlank() }
                }.distinct().take(2).joinToString(" ")

                if (securityItems.isNotEmpty() || securityEntry.name.isNotBlank()) {
                    sections += PrivacySectionData(
                        kind = PrivacyCardKind.SAFETY_SUMMARY,
                        title = cleanPrivacyHeading(securityEntry.name, "Security Practices"),
                        subtitle = summaryCopy.ifBlank {
                            "Security practices declared by the developer on Google Play."
                        },
                        items = securityItems
                    )
                }
            }

            if (sections.isEmpty() && report.summary.isNotEmpty()) {
                val summaryItems = report.summary.mapNotNull { row ->
                    val label = WebPlaySource.decodeHtmlText(row.name).trim()
                    if (label.isBlank()) null
                    else PrivacyCategoryItem(label = label, iconType = mapPrivacyIconType(label))
                }.distinctBy { it.label }
                if (summaryItems.isNotEmpty()) {
                    sections += PrivacySectionData(
                        kind = PrivacyCardKind.SAFETY_SUMMARY,
                        title = "Data Safety",
                        subtitle = "Data safety summary provided by the developer on Google Play.",
                        items = summaryItems
                    )
                }
            }
        }

        return sections
    }

    private fun hasAnyEntryContent(entry: DataSafetyEntry): Boolean =
        entry.name.isNotBlank() ||
            entry.description.isNotBlank() ||
            entry.subEntries.isNotEmpty() ||
            entry.data.isNotEmpty()

    private fun extractPrivacyItems(entry: DataSafetyEntry): List<PrivacyCategoryItem> {
        val seen = HashSet<String>()
        val items = ArrayList<PrivacyCategoryItem>()

        fun addItem(rawLabel: String, contextText: String = "") {
            val label = WebPlaySource.decodeHtmlText(rawLabel).trim()
            if (label.isBlank()) return
            val key = label.lowercase(Locale.US)
            if (seen.add(key)) {
                val primaryIcon = mapPrivacyIconType(label)
                val resolvedIcon = if (primaryIcon != PrivacyIconType.GENERAL_DATA) {
                    primaryIcon
                } else {
                    mapPrivacyIconType(contextText)
                }
                items += PrivacyCategoryItem(
                    label = label,
                    iconType = resolvedIcon
                )
            }
        }

        for (sub in entry.subEntries) {
            val subName = WebPlaySource.decodeHtmlText(sub.name).trim()
            val dataContext = sub.data.joinToString(" ") { it.name }
            if (subName.isNotBlank()) {
                addItem(subName, dataContext)
            } else {
                for (point in sub.data) {
                    addItem(point.name, point.reason)
                }
            }
        }
        if (items.isEmpty()) {
            for (point in entry.data) {
                addItem(point.name, point.reason)
            }
        }
        return items
    }

    private fun hasTrackingOrAdvertisingPurpose(entry: DataSafetyEntry): Boolean {
        val corpus = buildString {
            append(entry.purpose).append(' ')
            append(entry.description).append(' ')
            entry.subEntries.forEach { sub ->
                append(sub.purpose).append(' ').append(sub.description).append(' ')
                sub.data.forEach { d -> append(d.reason).append(' ') }
            }
            entry.data.forEach { d -> append(d.reason).append(' ') }
        }.lowercase(Locale.US)
        return TRACKING_PURPOSE_TOKENS.any { corpus.contains(it) }
    }

    internal fun mapPrivacyIconType(rawText: String): PrivacyIconType {
        val text = rawText.lowercase(Locale.US)
        return when {
            text.contains("purchase") || text.contains("billing") || text.contains("subscription") ->
                PrivacyIconType.PURCHASES
            text.contains("location") || text.contains("gps") ->
                PrivacyIconType.LOCATION
            text.contains("financial") || text.contains("payment") || text.contains("credit") ||
                text.contains("bank") || text.contains("card") ->
                PrivacyIconType.FINANCIAL_INFO
            text.contains("health") || text.contains("fitness") || text.contains("activity_recognition") ||
                text.contains("body_sensors") ->
                PrivacyIconType.HEALTH_FITNESS
            text.contains("sensitive") || text.contains("race") || text.contains("ethnic") ||
                text.contains("political") || text.contains("religious") || text.contains("biometric") ->
                PrivacyIconType.SENSITIVE_INFO
            text.contains("personal info") || text.contains("contact") || text.contains("email") ||
                text.contains("phone") || text.contains("address") || text.contains("accounts") ->
                PrivacyIconType.CONTACT_INFO
            text.contains("photo") || text.contains("video") || text.contains("audio") ||
                text.contains("file") || text.contains("doc") || text.contains("message") ||
                text.contains("calendar") || text.contains("camera") || text.contains("microphone") ||
                text.contains("record_audio") || text.contains("media") || text.contains("storage") ->
                PrivacyIconType.USER_CONTENT
            text.contains("device or other id") || text.contains("identifier") ||
                text.contains("advertising id") || text.contains("phone_state") ->
                PrivacyIconType.IDENTIFIERS
            text.contains("app activity") || text.contains("interaction") ||
                text.contains("browsing") || text.contains("search") || text.contains("installed apps") ->
                PrivacyIconType.USAGE_DATA
            text.contains("app info") || text.contains("performance") ||
                text.contains("crash") || text.contains("diagnostic") ->
                PrivacyIconType.DIAGNOSTICS
            text.contains("encrypt") || text.contains("security") || text.contains("delet") ->
                PrivacyIconType.SECURITY_SHIELD
            else -> PrivacyIconType.GENERAL_DATA
        }
    }

    internal fun mapPermissionsToPrivacyItems(permissions: List<String>): List<PrivacyCategoryItem> {
        if (permissions.isEmpty()) return emptyList()
        val seen = HashSet<String>()
        val out = ArrayList<PrivacyCategoryItem>()
        for (rawPerm in permissions) {
            val shortName = rawPerm.substringAfterLast('.').trim().uppercase(Locale.US)
            if (shortName.isBlank()) continue
            val mapped: Pair<String, PrivacyIconType>? = when {
                shortName.contains("LOCATION") -> "Location" to PrivacyIconType.LOCATION
                shortName.contains("CAMERA") -> "Camera" to PrivacyIconType.USER_CONTENT
                shortName.contains("RECORD_AUDIO") || shortName.contains("MICROPHONE") ->
                    "Microphone" to PrivacyIconType.USER_CONTENT
                shortName.contains("CONTACTS") -> "Contacts" to PrivacyIconType.CONTACT_INFO
                shortName.contains("CALENDAR") -> "Calendar" to PrivacyIconType.USER_CONTENT
                shortName.contains("STORAGE") || shortName.contains("READ_MEDIA") ->
                    "Photos & Files" to PrivacyIconType.USER_CONTENT
                shortName.contains("READ_PHONE") || shortName.contains("CALL") ->
                    "Phone & Identifiers" to PrivacyIconType.IDENTIFIERS
                shortName.contains("BODY_SENSORS") || shortName.contains("ACTIVITY_RECOGNITION") ->
                    "Health & Fitness" to PrivacyIconType.HEALTH_FITNESS
                shortName.contains("BILLING") -> "Purchases" to PrivacyIconType.PURCHASES
                shortName == "INTERNET" || shortName.contains("NETWORK") || shortName.contains("WIFI") ->
                    "Network Access" to PrivacyIconType.GENERAL_DATA
                shortName.contains("POST_NOTIFICATIONS") ->
                    "Notifications" to PrivacyIconType.GENERAL_DATA
                else -> null
            }
            if (mapped != null && seen.add(mapped.first)) {
                out += PrivacyCategoryItem(label = mapped.first, iconType = mapped.second)
                if (out.size >= 8) break
            }
        }
        return out
    }

    internal fun cleanRecommendationCatalogs(
        currentPackage: String,
        targetDeveloper: String,
        moreByDeveloper: List<AppInfo>,
        youMightAlsoLike: List<AppInfo>,
        strictDeveloperCheck: Boolean = true
    ): Pair<List<AppInfo>, List<AppInfo>> {
        val cleanCurrent = currentPackage.trim()
        val devSeen = HashSet<String>().apply { if (cleanCurrent.isNotEmpty()) add(cleanCurrent) }
        val cleanDev = ArrayList<AppInfo>(MAX_RELATED_ITEMS)
        for (item in moreByDeveloper) {
            val pkg = item.packageName.trim()
            if (pkg.isEmpty()) continue
            if (strictDeveloperCheck && targetDeveloper.isNotBlank() &&
                !isSameDeveloper(targetDeveloper, item.developer)
            ) {
                continue
            }
            if (devSeen.add(pkg)) {
                cleanDev += item
                if (cleanDev.size >= MAX_RELATED_ITEMS) break
            }
        }

        val simSeen = HashSet<String>(devSeen)
        val cleanSim = ArrayList<AppInfo>(MAX_RELATED_ITEMS)
        val excludeSameDeveloper = targetDeveloper.isNotBlank() && cleanDev.isNotEmpty()
        for (item in youMightAlsoLike) {
            val pkg = item.packageName.trim()
            if (pkg.isEmpty()) continue
            if (excludeSameDeveloper && isSameDeveloper(targetDeveloper, item.developer)) {
                continue
            }
            if (simSeen.add(pkg)) {
                cleanSim += item
                if (cleanSim.size >= MAX_RELATED_ITEMS) break
            }
        }
        return cleanDev to cleanSim
    }

    internal fun deduplicateRelatedCatalogs(
        currentPackage: String,
        moreByDeveloper: List<AppInfo>,
        youMightAlsoLike: List<AppInfo>
    ): Pair<List<AppInfo>, List<AppInfo>> = cleanRecommendationCatalogs(
        currentPackage = currentPackage,
        targetDeveloper = "",
        moreByDeveloper = moreByDeveloper,
        youMightAlsoLike = youMightAlsoLike,
        strictDeveloperCheck = false
    )

    internal fun buildGenreTags(
        rawTags: List<Tag>,
        categoryName: String,
        categoryFeedKey: String?,
        isGameApp: Boolean
    ): List<GenreTag> {
        val seenLabels = HashSet<String>()
        val out = ArrayList<GenreTag>()

        for (tag in rawTags) {
            val label = WebPlaySource.decodeHtmlText(tag.name).trim()
            if (label.isBlank()) continue
            if (!seenLabels.add(label.lowercase(Locale.US))) continue
            val feedKey = resolveTagFeedKey(label, tag.url, isGameApp)
            out += GenreTag(label = label, feedKey = feedKey)
            if (out.size >= 8) break
        }

        if (out.isEmpty() && categoryName.isNotBlank() && !categoryFeedKey.isNullOrBlank()) {
            out += GenreTag(label = categoryName, feedKey = categoryFeedKey)
        }
        return out
    }

    internal fun resolveTagFeedKey(
        label: String,
        url: String?,
        isGameApp: Boolean
    ): String {
        val cleanUrl = url?.trim().orEmpty()
        if (cleanUrl.contains("/category/", ignoreCase = true)) {
            val catId = cleanUrl.substringAfter("/category/")
                .substringBefore('?')
                .substringBefore('/')
                .trim()
                .uppercase(Locale.US)
            if (catId.isNotEmpty()) {
                val type = if (catId.startsWith("GAME_") || catId == "GAME" || catId == "FAMILY") {
                    "GAME"
                } else {
                    "APPLICATION"
                }
                return "category:$type:$catId"
            }
        }
        if (cleanUrl.contains("q=", ignoreCase = true)) {
            val rawQuery = cleanUrl.substringAfter("q=").substringBefore('&')
            val decoded = runCatching {
                URLDecoder.decode(rawQuery, StandardCharsets.UTF_8.name())
            }.getOrDefault(rawQuery).trim()
            if (decoded.isNotEmpty()) return "search:$decoded"
        }
        if (label.equals(categoryDisplayForToken(label), ignoreCase = true) && isKnownPlayCategory(label, isGameApp)) {
            val type = if (isGameApp) "GAME" else "APPLICATION"
            return "category:$type:$label"
        }
        return "search:$label"
    }

    private fun categoryDisplayForToken(raw: String): String = raw.trim()

    private fun isKnownPlayCategory(label: String, isGameApp: Boolean): Boolean {
        val upper = label.trim().uppercase(Locale.US).replace("&", "AND").replace(' ', '_')
        return if (isGameApp) {
            upper in KNOWN_GAME_CATEGORIES || upper.startsWith("GAME_")
        } else {
            upper in KNOWN_APP_CATEGORIES
        }
    }

    internal fun resolveEditorialNote(reason: EditorChoiceReason?): String? {
        if (reason == null) return null
        val parts = ArrayList<String>()
        val seen = HashSet<String>()
        fun addText(raw: String) {
            val clean = WebPlaySource.decodeHtmlText(raw).trim()
            if (clean.isNotBlank() && seen.add(clean.lowercase(Locale.US))) {
                parts += clean
            }
        }
        addText(reason.title)
        addText(reason.subtitle)
        addText(reason.description)
        val bullets = reason.bulletins
            .map { WebPlaySource.decodeHtmlText(it).trim() }
            .filter { it.isNotBlank() && seen.add(it.lowercase(Locale.US)) }
        if (bullets.isNotEmpty()) {
            parts += bullets.joinToString("\n") { "• $it" }
        }
        return parts.joinToString("\n\n").takeIf { it.isNotBlank() }
    }

    internal fun isPlaceholderDeveloper(name: String?): Boolean {
        val clean = name?.trim().orEmpty()
        if (clean.isEmpty()) return true
        val lower = clean.lowercase(Locale.US)
        return lower == "unknown" ||
            lower == "unknown developer" ||
            lower == "n/a" ||
            lower == "none" ||
            clean == "غير معروف"
    }

    internal fun sanitizeDeveloperName(raw: String?): String {
        val clean = raw?.trim().orEmpty()
        return if (isPlaceholderDeveloper(clean)) "" else clean
    }

    private fun isGooglePlaySourceApp(app: AppInfo): Boolean {
        val src = app.source.trim()
        if (com.ios27.appstore.data.remote.archive.ArchiveAppsClient.isArchiveSource(src)) return false
        if (src.startsWith(com.ios27.appstore.data.repos.FdroidRepositoryManager.SOURCE_PREFIX, ignoreCase = true)) return false
        if (src.startsWith(com.ios27.appstore.data.repos.GitHubReleasesRepository.SOURCE_PREFIX, ignoreCase = true)) return false
        if (src.equals("fdroid", ignoreCase = true) || src.equals("github", ignoreCase = true)) return false
        return true
    }

    internal fun formatAgeRating(raw: String?): String {
        val clean = raw?.trim().orEmpty()
        if (clean.isEmpty()) return ""
        val lower = clean.lowercase(Locale.US)
        return when {
            lower == "everyone" || lower == "e" || lower == "all ages" -> "Everyone"
            lower == "everyone 10+" || lower == "e10+" -> "10+"
            lower == "teen" || lower == "t" -> "12+"
            lower == "mature 17+" || lower == "m" -> "17+"
            lower == "adults only 18+" || lower == "ao" -> "18+"
            else -> {
                val plusMatch = AGE_PLUS_REGEX.find(clean)?.groupValues?.getOrNull(1)
                if (plusMatch != null) return "${plusMatch}+"
                val numMatch = AGE_NUMBER_REGEX.find(clean)?.groupValues?.getOrNull(1)
                if (numMatch != null) "${numMatch}+" else clean
            }
        }
    }

    private fun buildAgeRatingDetail(webRating: ContentRating?, itemRating: ContentRating?): String {
        val candidates = listOfNotNull(
            itemRating?.description,
            webRating?.description,
            itemRating?.recommendation,
            webRating?.recommendation
        )
        val seen = HashSet<String>()
        val lines = ArrayList<String>()
        for (raw in candidates) {
            val decoded = WebPlaySource.decodeHtmlText(raw).trim()
            if (decoded.isNotBlank() && seen.add(decoded.lowercase(Locale.US))) {
                lines += decoded
            }
        }
        return lines.joinToString("\n")
    }

    internal fun formatRatingCount(count: Long): String = when {
        count <= 0L -> ""
        count < 1_000L -> NumberFormat.getIntegerInstance(Locale.US).format(count)
        count < 1_000_000L -> formatCompactUnit(count / 1_000.0, "K")
        count < 1_000_000_000L -> formatCompactUnit(count / 1_000_000.0, "M")
        else -> formatCompactUnit(count / 1_000_000_000.0, "B")
    }

    private fun formatCompactUnit(value: Double, suffix: String): String {
        val formatted = if (value >= 100.0) {
            String.format(Locale.US, "%.0f", value)
        } else {
            String.format(Locale.US, "%.1f", value).removeSuffix(".0")
        }
        return "$formatted$suffix"
    }

    internal fun formatDownloadsCount(count: Long): String = when {
        count <= 0L -> ""
        count >= 1_000_000_000L -> "${count / 1_000_000_000L}B+"
        count >= 1_000_000L -> "${count / 1_000_000L}M+"
        count >= 1_000L -> "${count / 1_000L}K+"
        else -> "$count+"
    }

    internal data class SizeBreakdown(
        val formatted: String,
        val numberOnly: String,
        val unitOnly: String
    )

    internal fun formatSizeBreakdown(sizeBytes: Long): SizeBreakdown {
        if (sizeBytes <= 0L) {
            return SizeBreakdown(
                formatted = "",
                numberOnly = "",
                unitOnly = ""
            )
        }
        return when {
            sizeBytes < 1024L -> SizeBreakdown("$sizeBytes B", "$sizeBytes", "B")
            sizeBytes < 1024L * 1024L -> {
                val kb = sizeBytes / 1024.0
                val num = if (kb >= 100.0) String.format(Locale.US, "%.0f", kb)
                else String.format(Locale.US, "%.1f", kb).removeSuffix(".0")
                SizeBreakdown("$num KB", num, "KB")
            }
            sizeBytes < 1024L * 1024L * 1024L -> {
                val mb = sizeBytes / (1024.0 * 1024.0)
                val num = if (mb >= 100.0) String.format(Locale.US, "%.0f", mb)
                else String.format(Locale.US, "%.1f", mb).removeSuffix(".0")
                SizeBreakdown("$num MB", num, "MB")
            }
            else -> {
                val gb = sizeBytes / (1024.0 * 1024.0 * 1024.0)
                val num = String.format(Locale.US, "%.2f", gb)
                    .removeSuffix("0")
                    .removeSuffix("0")
                    .removeSuffix(".")
                SizeBreakdown("$num GB", num, "GB")
            }
        }
    }

    internal data class LanguageBreakdown(
        val primaryCode: String,
        val additionalCount: Int,
        val summary: String,
        val expanded: String
    )

    internal fun resolveLanguageBreakdown(rawLanguages: String): LanguageBreakdown {
        val tokens = rawLanguages.split(',', ';', '|')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.uppercase(Locale.US) }
        if (tokens.isEmpty()) {
            return LanguageBreakdown("", 0, "", "")
        }
        val primaryCode = tokens.first().uppercase(Locale.US).take(3)
        val displayNames = tokens.map { code ->
            if (code.equals("EN", ignoreCase = true)) {
                "English"
            } else {
                val name = Locale.forLanguageTag(code).getDisplayLanguage(Locale.ENGLISH).trim()
                if (name.isNotBlank() && !name.equals(code, ignoreCase = true)) name else code.uppercase(Locale.US)
            }
        }
        val extra = (displayNames.size - 1).coerceAtLeast(0)
        val summary = if (extra > 0) "${displayNames.first()} and $extra more" else displayNames.first()
        return LanguageBreakdown(
            primaryCode = primaryCode,
            additionalCount = extra,
            summary = summary,
            expanded = displayNames.joinToString(", ")
        )
    }

    internal data class EvaluatedCompatibility(
        val minAndroidVersion: String,
        val minSdkVersion: Int?,
        val supportedAbis: List<String>,
        val state: com.ios27.appstore.ui.screens.AppCompatibilityState,
        val reason: String? = null
    )

    internal fun sdkToAndroidVersionLabel(sdk: Int): String? = when (sdk) {
        14, 15 -> "4.0"
        16 -> "4.1"
        17 -> "4.2"
        18 -> "4.3"
        19, 20 -> "4.4"
        21 -> "5.0"
        22 -> "5.1"
        23 -> "6.0"
        24 -> "7.0"
        25 -> "7.1"
        26 -> "8.0"
        27 -> "8.1"
        28 -> "9"
        29 -> "10"
        30 -> "11"
        31 -> "12"
        32 -> "12L"
        33 -> "13"
        34 -> "14"
        35 -> "15"
        36 -> "16"
        else -> if (sdk > 36) (sdk - 20).toString() else null
    }

    internal fun evaluateCompatibility(
        minAndroidVersionRaw: String?,
        minSdkVersion: Int?,
        supportedAbis: List<String>,
        isPlayAvailable: Boolean?,
        playRestrictionLabel: String?,
        deviceSdk: Int,
        deviceAbis: List<String>
    ): EvaluatedCompatibility {
        val cleanedAbis = supportedAbis.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val rawOs = minAndroidVersionRaw?.trim().orEmpty()
        val parsedOsVersion = if (rawOs.isBlank() || rawOs.equals("Varies with device", ignoreCase = true)) {
            ""
        } else {
            rawOs
                .replace(Regex("(?i)^requires\\s+"), "")
                .replace(Regex("(?i)^android\\s+"), "")
                .replace(Regex("(?i)\\s+(and up|or later|\\+)$"), "")
                .trim()
        }
        val parsedMinSdk = minSdkVersion?.takeIf { it > 0 }
            ?: if (parsedOsVersion.isNotEmpty()) {
                com.ios27.appstore.installer.root.ApkCompatibilityValidator
                    .parseMinAndroidApiFromText("Android $parsedOsVersion")
            } else {
                null
            }
        val resolvedMinAndroid = parsedOsVersion.ifBlank {
            parsedMinSdk?.let(::sdkToAndroidVersionLabel).orEmpty()
        }

        val sdkIncompatible = parsedMinSdk != null && parsedMinSdk > deviceSdk
        val abiIncompatible = cleanedAbis.isNotEmpty() &&
            deviceAbis.isNotEmpty() &&
            cleanedAbis.none { abi -> deviceAbis.any { it.equals(abi, ignoreCase = true) } }

        val state = when {
            sdkIncompatible || abiIncompatible || isPlayAvailable == false ->
                com.ios27.appstore.ui.screens.AppCompatibilityState.INCOMPATIBLE
            isPlayAvailable == true ->
                com.ios27.appstore.ui.screens.AppCompatibilityState.COMPATIBLE
            cleanedAbis.isNotEmpty() && parsedMinSdk != null ->
                com.ios27.appstore.ui.screens.AppCompatibilityState.COMPATIBLE
            else ->
                com.ios27.appstore.ui.screens.AppCompatibilityState.UNKNOWN
        }
        val reason = when {
            sdkIncompatible && resolvedMinAndroid.isNotEmpty() -> "Requires Android $resolvedMinAndroid+"
            abiIncompatible -> cleanedAbis.joinToString(", ")
            isPlayAvailable == false -> playRestrictionLabel?.takeIf { it.isNotBlank() }
            else -> null
        }
        return EvaluatedCompatibility(
            minAndroidVersion = resolvedMinAndroid,
            minSdkVersion = parsedMinSdk,
            supportedAbis = cleanedAbis,
            state = state,
            reason = reason
        )
    }

    private fun resolveCompatibility(itemApp: App?): EvaluatedCompatibility {
        val requiresRaw = itemApp?.appInfo?.appInfoMap?.get("REQUIRES")?.trim().orEmpty()
        val activeDevices = itemApp?.compatibility.orEmpty()
        val fallbackOs = activeDevices.firstOrNull { it.requiredOS.isNotBlank() }?.requiredOS?.trim().orEmpty()
        val osToken = requiresRaw.ifBlank { fallbackOs }
        val restriction = itemApp?.restriction
        val isPlayAvailable = when {
            restriction == null -> null
            restriction.name.equals("AVAILABLE", ignoreCase = true) ||
                restriction.name.equals("NOT_RESTRICTED", ignoreCase = true) -> true
            restriction.name.contains("INCOMPATIBLE", ignoreCase = true) ||
                restriction.name.contains("NOT_COMPATIBLE", ignoreCase = true) ||
                restriction.name.contains("DEVICE", ignoreCase = true) -> false
            else -> null
        }
        val restrictionLabel = if (isPlayAvailable == false) restriction?.name else null
        return evaluateCompatibility(
            minAndroidVersionRaw = osToken,
            minSdkVersion = null,
            supportedAbis = emptyList(),
            isPlayAvailable = isPlayAvailable,
            playRestrictionLabel = restrictionLabel,
            deviceSdk = android.os.Build.VERSION.SDK_INT,
            deviceAbis = android.os.Build.SUPPORTED_ABIS?.toList().orEmpty()
        )
    }

    private fun resolveUpdatedDates(
        rawWebUpdated: String?,
        rawItemUpdated: String?,
        rawAppInfoUpdated: String?,
        updatedAtMillis: Long
    ): Pair<String, String> {
        val rawStr = rawWebUpdated?.trim()?.takeIf { it.isNotBlank() }
            ?: rawItemUpdated?.trim()?.takeIf { it.isNotBlank() }
            ?: rawAppInfoUpdated?.trim()?.takeIf { it.isNotBlank() }
            ?: ""
        val parsedMillis = parsePlayDateMillis(rawStr).takeIf { it > 0L } ?: updatedAtMillis
        val formattedDate = when {
            rawStr.isNotBlank() -> rawStr
            parsedMillis > 0L -> formatEpochDate(parsedMillis)
            else -> ""
        }
        val relative = when {
            parsedMillis > 0L -> formatRelativeDays(parsedMillis)
            formattedDate.isNotBlank() -> formattedDate
            else -> ""
        }
        return formattedDate to relative
    }

    private fun parsePlayDateMillis(raw: String): Long {
        if (raw.isBlank()) return 0L
        runCatching { Instant.parse(raw).toEpochMilli() }.getOrNull()?.let { return it }
        for (formatter in PLAY_DATE_PARSERS) {
            val parsed = runCatching {
                LocalDate.parse(raw, formatter).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            }.getOrNull()
            if (parsed != null) return parsed
        }
        return 0L
    }

    private fun formatEpochDate(millis: Long): String = runCatching {
        Instant.ofEpochMilli(millis)
            .atZone(ZoneId.systemDefault())
            .toLocalDate()
            .format(DISPLAY_DATE_FORMATTER)
    }.getOrDefault("")

    private fun formatRelativeDays(timestampMillis: Long): String {
        if (timestampMillis <= 0L) return ""
        val delta = System.currentTimeMillis() - timestampMillis
        if (delta < 0L) return "Today"
        val days = delta / (24L * 60L * 60L * 1000L)
        return when {
            days <= 0L -> "Today"
            days == 1L -> "Yesterday"
            days < 7L -> "$days days ago"
            days < 30L -> "${days / 7L} wk ago"
            days < 365L -> "${days / 30L} mo ago"
            else -> "${days / 365L} yr ago"
        }
    }

    private fun resolveBestRatingCount(webApp: App?, itemApp: App?, fallbackCount: Long): Long {
        val itemRating = itemApp?.rating
        val webRating = webApp?.rating
        val itemStarSum = if (itemRating != null) {
            itemRating.oneStar + itemRating.twoStar + itemRating.threeStar +
                itemRating.fourStar + itemRating.fiveStar
        } else 0L
        val webStarSum = if (webRating != null) {
            webRating.oneStar + webRating.twoStar + webRating.threeStar +
                webRating.fourStar + webRating.fiveStar
        } else 0L
        val candidates = listOf(
            itemRating?.count ?: 0L,
            parseCountLabel(itemRating?.label),
            parseCountLabel(itemRating?.countLabel),
            parseCountLabel(webRating?.label),
            parseCountLabel(webRating?.countLabel),
            itemStarSum,
            webStarSum,
            fallbackCount
        )
        return candidates.maxOrNull()?.coerceAtLeast(0L) ?: 0L
    }

    private fun parseCountLabel(raw: String?): Long {
        if (raw.isNullOrBlank()) return 0L
        val cleaned = raw.trim().replace(",", "").replace(" ", "").replace("+", "")
        val match = COUNT_LABEL_REGEX.find(cleaned) ?: return 0L
        val value = match.groupValues[1].toDoubleOrNull() ?: return 0L
        val multiplier = when (match.groupValues[2].uppercase(Locale.US)) {
            "K" -> 1_000.0
            "M" -> 1_000_000.0
            "B" -> 1_000_000_000.0
            else -> 1.0
        }
        return (value * multiplier).toLong()
    }

    internal fun formatDisplayCategory(rawCategory: String): String {
        val clean = rawCategory.trim()
        if (clean.isEmpty()) return ""
        val withoutPrefix = when {
            clean.startsWith("GAME_", ignoreCase = true) -> clean.substring(5)
            clean.startsWith("APPLICATION_", ignoreCase = true) -> clean.substring(12)
            else -> clean
        }
        if (withoutPrefix.equals("GAME", ignoreCase = true)) return "Games"
        if (withoutPrefix.equals("APPLICATION", ignoreCase = true)) return "Apps"
        return withoutPrefix
            .lowercase(Locale.US)
            .replace("_and_", " & ")
            .replace('_', ' ')
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
            .joinToString(" ") { word ->
                if (word == "&") "&" else word.replaceFirstChar { it.uppercase(Locale.US) }
            }
    }

    internal fun buildCategoryFeedKey(rawCategory: String, isGame: Boolean): String? {
        val clean = rawCategory.trim()
        if (clean.isEmpty()) return null
        val type = if (isGame || clean.startsWith("GAME_", ignoreCase = true) ||
            clean.equals("GAME", ignoreCase = true) || clean.equals("FAMILY", ignoreCase = true)
        ) {
            "GAME"
        } else {
            "APPLICATION"
        }
        return "category:$type:$clean"
    }

    private fun cleanSingleLine(raw: String): String =
        raw.replace('\n', ' ').replace('\r', ' ').replace(MULTI_SPACE_REGEX, " ").trim()

    private fun cleanPrivacyHeading(raw: String, fallback: String): String =
        WebPlaySource.decodeHtmlText(raw).trim().ifBlank { fallback }

    private fun cleanPrivacySubtitle(raw: String): String =
        WebPlaySource.decodeHtmlText(raw)
            .replace(LEARN_MORE_REGEX, "")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()

    private fun sanitizeHttpUrl(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        return if (trimmed.startsWith("https://", ignoreCase = true) ||
            trimmed.startsWith("http://", ignoreCase = true)
        ) {
            trimmed
        } else {
            null
        }
    }

    private fun sanitizeEmail(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        return trimmed.takeIf { it.contains('@') && it.contains('.') }
    }

    private suspend inline fun <T> runCatchingCancellable(crossinline block: suspend () -> T): T? = try {
        block()
    } catch (ce: CancellationException) {
        throw ce
    } catch (_: Throwable) {
        null
    }

    private val DISPLAY_DATE_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)

    private val PLAY_DATE_PARSERS: List<DateTimeFormatter> = listOf(
        DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US),
        DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.US),
        DateTimeFormatter.ofPattern("d MMM yyyy", Locale.US),
        DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.US),
        DateTimeFormatter.ISO_LOCAL_DATE
    )

    private val COUNT_LABEL_REGEX = Regex("^([0-9]+(?:\\.[0-9]+)?)([KMB]?)", RegexOption.IGNORE_CASE)
    private val YOUTUBE_ID_REGEX = Regex("^[A-Za-z0-9_-]{6,32}$")
    private val YT_MOVIE_REGEX = Regex("yt(?::|%3A)movie(?::|%3A)([A-Za-z0-9_-]{6,20})", RegexOption.IGNORE_CASE)
    private val AGE_PLUS_REGEX = Regex("(\\d+)\\+")
    private val AGE_NUMBER_REGEX = Regex("\\b(\\d+)\\b")
    private val MULTI_SPACE_REGEX = Regex("\\s+")
    private val LEARN_MORE_REGEX = Regex("\\s*Learn\\s+more\\.?\\s*$", RegexOption.IGNORE_CASE)

    private val TRACKING_PURPOSE_TOKENS = listOf(
        "advertising",
        "marketing",
        "tracking",
        "personalization",
        "personalisation",
        "analytics"
    )

    private val KNOWN_GAME_CATEGORIES = setOf(
        "ACTION", "ADVENTURE", "ARCADE", "BOARD", "CARD", "CASINO", "CASUAL",
        "EDUCATIONAL", "FAMILY", "MUSIC", "PUZZLE", "RACING", "ROLE_PLAYING",
        "SIMULATION", "SPORTS", "STRATEGY", "TRIVIA", "WORD"
    )

    private val KNOWN_APP_CATEGORIES = setOf(
        "ART_AND_DESIGN", "AUTO_AND_VEHICLES", "BEAUTY", "BOOKS_AND_REFERENCE",
        "BUSINESS", "COMICS", "COMMUNICATION", "DATING", "EDUCATION",
        "ENTERTAINMENT", "EVENTS", "FINANCE", "FOOD_AND_DRINK", "HEALTH_AND_FITNESS",
        "HOUSE_AND_HOME", "LIFESTYLE", "MAPS_AND_NAVIGATION", "MEDICAL",
        "MUSIC_AND_AUDIO", "NEWS_AND_MAGAZINES", "PARENTING", "PERSONALIZATION",
        "PHOTOGRAPHY", "PRODUCTIVITY", "SHOPPING", "SOCIAL", "SPORTS", "TOOLS",
        "TRAVEL_AND_LOCAL", "VIDEO_PLAYERS", "WEATHER"
    )
}
