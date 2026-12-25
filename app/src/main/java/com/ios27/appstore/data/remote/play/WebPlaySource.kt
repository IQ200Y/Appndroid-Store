package com.ios27.appstore.data.remote.play

import android.content.Context
import com.aurora.gplayapi.PlayClient
import com.aurora.gplayapi.PlayException
import com.aurora.gplayapi.api.TopChartType
import com.aurora.gplayapi.engine.OkHttpEngine
import com.aurora.gplayapi.model.App
import com.aurora.gplayapi.model.AppFile
import com.aurora.gplayapi.model.BundleCursor
import com.aurora.gplayapi.model.ClusterCursor
import com.aurora.gplayapi.model.ContentType
import com.aurora.gplayapi.model.AppField
import com.aurora.gplayapi.model.DataSafetyReport
import com.aurora.gplayapi.model.ItemFields
import com.aurora.gplayapi.model.Review
import com.aurora.gplayapi.model.ReviewCluster
import com.aurora.gplayapi.model.StreamBundle
import com.aurora.gplayapi.web.PlayFormFactor
import com.aurora.gplayapi.web.WebPlayClient
import com.ios27.appstore.data.model.StoreTextSanitizer
import com.ios27.appstore.data.model.samePlayAsset
import com.ios27.appstore.data.model.upgradePlayImageUrl
import com.ios27.appstore.data.remote.NetworkModule
import com.ios27.appstore.data.settings.AppLanguageManager
import com.ios27.appstore.data.settings.RegionManager
import com.ios27.appstore.data.settings.SettingsRepository
import java.lang.ref.WeakReference
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * An [AppData] row together with the **real** five-bar rating histogram derived from
 * Google Play's per-star counts.
 *
 * The foundation [AppData] DTO in `PlaySource.kt` is intentionally kept untouched; this
 * separate carrier lets the mapping layer hand the histogram to the repository without
 * fabricating a field on the transport contract. [ratingHistogram] is index 0 = 5 stars
 * through index 4 = 1 star, matching `AppInfo.ratingHistogram`. It is empty whenever the
 * web payload carried no star counts (never a synthesised distribution). Live web
 * payloads were verified to carry no per-star counts at all, so this stays empty.
 */
data class PlayListing(
    val data: AppData,
    val ratingHistogram: List<Int> = emptyList(),
    /** Genuine Play full/base price when on sale; carried here like the histogram so the
     * base [AppData] transport contract stays untouched. Null when not available. */
    val originalPrice: String? = null,
    /** True when Play shows a full price crossed out and the current price is Free. */
    val isFullDiscountFree: Boolean = false,
    /** Raw Offer price in micros (`0` when free/unverified). */
    val rawPriceMicros: Long = 0L,
    /** Raw Offer ISO-4217 currency code (`"IQD"`, `"USD"`, etc.). */
    val rawCurrencyCode: String? = null,
    /** Raw Offer full/base price in micros when on sale. */
    val rawOriginalPriceMicros: Long? = null,
    val isOwnedInPlay: Boolean = false,
    val hasPaidOrigin: Boolean = false
)

/**
 * Genuine pricing/size carried by the public Play web listing page. Every value is
 * parsed from Play's own HTML/embedded JSON — nothing is synthesised. A sale is only
 * reported when Play itself exposes two distinct prices (discounted + full); otherwise
 * [originalPrice] stays null.
 */
data class WebPricing(
    val sizeBytes: Long = 0L,
    val formattedPrice: String? = null,
    val originalPrice: String? = null,
    val isFullDiscountFree: Boolean = false,
    val rawPriceMicros: Long = 0L,
    val rawCurrencyCode: String? = null,
    val rawOriginalPriceMicros: Long? = null,
    val trailerUrl: String? = null
)

/** One real Play price tuple: `[micros, currency, formattedPrice]`. */
private data class PriceTuple(val micros: Long, val currencyCode: String, val formatted: String)

/** A named cluster returned by Google Play's category/home browse streams. */
data class NamedCluster(
    val id: String,
    val title: String,
    val listings: List<PlayListing>,
    val nextPageToken: String? = null
)

/**
 * Full raw Play detail payload combining `WebPlayClient.apps.details`, `/fdfe/getItems`
 * (`ItemFields.FULL`), `WebPlayClient.dataSafety.fetch`, and the pricing-hydrated [PlayListing].
 */
data class PlayDetailPayload(
    val packageName: String,
    val webApp: App? = null,
    val itemApp: App? = null,
    val dataSafety: DataSafetyReport? = null,
    val listing: PlayListing? = null
)

/** One page of authenticated Google Play user reviews plus an optional pagination cursor URL. */
data class PlayReviewPage(
    val reviews: List<Review> = emptyList(),
    val nextPageUrl: String? = null
)

/**
 * [PlaySource] backed by gplayapi's anonymous [WebPlayClient].
 *
 * The web client needs no Google account and no session minting: every call in this class
 * is a direct, truly anonymous HTTP request. Consequently the metadata endpoints
 * (charts, streams, categories, search, details) are used verbatim and mapped into the
 * transport-agnostic [AppData] DTOs. Two capabilities are deliberately limited:
 *
 *  - **Reviews**: the web API has no reviews endpoint and anonymous `PlayClient.reviews`
 *    throws `RequiresAccount`, so [reviews] returns an empty list. No review is invented.
 *  - **Delivery**: the web API has no delivery endpoint. [delivery] resolves through the
 *    shared [PlayAuthManager] client (the same path Cell 5's `PlayDownloader` uses) and
 *    maps the real [AppFile]s. It is provided for contract completeness; the repository
 *    itself never calls it.
 *
 * Values the web mapper does not fill (`versionCode`, `size`, files, reviews) are left at
 * their honest defaults — nothing is guessed here. Verified against live payloads
 * (2026-11-17): the anonymous web API returns a real `rating.average` and a real,
 * comma-formatted review count in `rating.label`, but **never** populates the five
 * per-star counts or `rating.count`. Therefore the five-bar histogram is intentionally
 * left empty (fabricating a distribution from the average would be dishonest), while
 * `ratingCount` is recovered from `rating.label` — real payload data, not an estimate.
 */
class WebPlaySource(context: Context) : PlaySource {

    private val appContext = context.applicationContext

    /** Bounds concurrent Play web HTTP + RpcFrames parsing while avoiding head-of-line chart starvation. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val playIo = Dispatchers.IO.limitedParallelism(10)

    private val webEngine: OkHttpEngine by lazy {
        OkHttpEngine(
            NetworkModule.baseOkHttpClient.newBuilder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .addInterceptor { chain ->
                    val req = chain.request()
                    val localizedReq = if (req.header("Accept-Language").isNullOrBlank()) {
                        req.newBuilder()
                            .header(
                                "Accept-Language",
                                AppLanguageManager.acceptLanguageHeader(RegionManager.effectiveWebLocale())
                            )
                            .build()
                    } else {
                        req
                    }
                    chain.proceed(localizedReq)
                }
                .build()
        )
    }

    private val web: WebPlayClient by lazy {
        WebPlayClient(
            webEngine,
            { AppLanguageManager.effectivePlayLocale(RegionManager.effectiveWebLocale()) },
            { PlayFormFactor.PHONE }
        )
    }

    private val webUkFallback: WebPlayClient by lazy {
        WebPlayClient(
            webEngine,
            { AppLanguageManager.effectivePlayLocale(Locale.UK) },
            { PlayFormFactor.PHONE }
        )
    }

    private val webJpFallback: WebPlayClient by lazy {
        WebPlayClient(
            webEngine,
            { AppLanguageManager.effectivePlayLocale(Locale("en", "JP")) },
            { PlayFormFactor.PHONE }
        )
    }

    @Volatile
    private var lastRegionChangeCounter: Int = SettingsRepository.regionChangeCounter.value

    @Volatile
    private var lastAccountChangeVersion: Long = GooglePlayAuthManager.accountChangeVersion.value

    @Volatile
    private var lastLanguageKey: String = AppLanguageManager.effectiveLanguageKey()

    init {
        registerInstance(this)
    }

    private val manager: PlayAuthManager by lazy { PlayClientProvider.get(appContext) }

    /** Dedicated client for the raw store page that carries the real size + pricing. */
    private val sizeHttp: OkHttpClient by lazy {
        NetworkModule.baseOkHttpClient.newBuilder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .build()
    }
    /** F-DFE-reported sizes, cached per package (never guessed). */
    private val sizeCache = ConcurrentHashMap<String, Long>()
    /** Real web-listing size + pricing, cached per package. */
    private val webPricingCache = ConcurrentHashMap<String, WebPricing>()
    /** Authenticated F-DFE regional Offer pricing cache keyed by `accountId:country:packageName`. */
    private val authOfferCache = ConcurrentHashMap<String, TimedEntry<PlayOfferInfo>>()

    private data class TimedEntry<T>(val value: T, val cachedAtMs: Long = System.currentTimeMillis())

    private val categoryClusterCache = ConcurrentHashMap<String, TimedEntry<List<NamedCluster>>>()
    private val chartFirstPageCache = ConcurrentHashMap<String, TimedEntry<PlayPaged>>()
    private val streamFirstPageCache = ConcurrentHashMap<String, TimedEntry<PlayPaged>>()
    private val metadataListingCache = ConcurrentHashMap<String, TimedEntry<PlayListing>>()
    private val requestLocks = ConcurrentHashMap<String, Mutex>()

    private fun lockFor(key: String): Mutex = requestLocks.getOrPut(key) { Mutex() }

    private fun isFresh(cachedAtMs: Long): Boolean =
        System.currentTimeMillis() - cachedAtMs < RAW_CACHE_TTL_MS

    private fun ensureRegionCachesFresh() {
        val current = SettingsRepository.regionChangeCounter.value
        val currentAccVer = GooglePlayAuthManager.accountChangeVersion.value
        val currentLang = AppLanguageManager.effectiveLanguageKey()
        if (current != lastRegionChangeCounter ||
            currentAccVer != lastAccountChangeVersion ||
            currentLang != lastLanguageKey
        ) {
            lastRegionChangeCounter = current
            lastAccountChangeVersion = currentAccVer
            lastLanguageKey = currentLang
            invalidateCaches()
        }
    }

    /** Clears live Play caches (for pull-to-refresh or region changes). Keeps static F-DFE size cache. */
    fun invalidateCaches() {
        lastRegionChangeCounter = SettingsRepository.regionChangeCounter.value
        lastAccountChangeVersion = GooglePlayAuthManager.accountChangeVersion.value
        lastLanguageKey = AppLanguageManager.effectiveLanguageKey()
        categoryClusterCache.clear()
        chartFirstPageCache.clear()
        streamFirstPageCache.clear()
        metadataListingCache.clear()
        webPricingCache.clear()
        authOfferCache.clear()
    }

    // ------------------------------------------------------------------ PlaySource contract

    override suspend fun charts(category: String, type: String): List<AppData> =
        chartListings(category, type).map { it.data }

    override suspend fun stream(type: String, contentType: String): List<AppData> =
        streamListings(type, contentType).map { it.data }

    /**
     * The anonymous web API has no dedicated "Editor's Choice" endpoint. The closest real
     * data is the content-type home stream, which Play itself curates, so that is returned
     * rather than an empty or fabricated list.
     */
    override suspend fun editorsChoice(contentType: String): List<AppData> =
        streamListings(PlaySource.STREAM_EDITOR_CHOICE, contentType).map { it.data }

    override suspend fun categories(contentType: String): List<String> = withContext(playIo) {
        ensureRegionCachesFresh()
        val type = parseContentType(contentType) ?: ContentType.APPLICATION
        web.categories.all(type).map { it.title }
    }

    override suspend fun search(query: String): List<AppData> =
        searchListings(query).map { it.data }

    override suspend fun suggestions(query: String): List<String> = withContext(playIo) {
        web.search.suggestions(query).map { it.title }
    }

    override suspend fun details(packageName: String): AppData? =
        detailsListing(packageName)?.data

    override suspend fun reviews(packageName: String): List<ReviewData> = emptyList()

    override suspend fun delivery(
        packageName: String,
        versionCode: Long,
        offerType: Int
    ): List<FileData> = withContext(Dispatchers.IO) {
        val result = manager.withRetry { client ->
            client.delivery.resolveDelivery(packageName, versionCode, offerType)
        }
        val cookieHeader = result.downloadAuthCookies
            .filter { it.name.isNotBlank() }
            .joinToString("; ") { "${it.name}=${it.value}" }
            .ifBlank { null }
        val effectiveVersion = result.versionCode.takeIf { it > 0L } ?: versionCode
        result.files
            .mapNotNull { mapFile(it, effectiveVersion, cookieHeader) }
            .sortedWith(compareBy { it.isSplit }) // base first, then splits
    }

    // ------------------------------------------------------- rich (histogram-carrying) calls

    suspend fun chartListings(category: String, type: String): List<PlayListing> =
        withContext(playIo) {
            ensureRegionCachesFresh()
            val chartType = when (type) {
                PlaySource.CHART_TOP_SELLING_PAID -> TopChartType.TOP_SELLING_PAID
                PlaySource.CHART_TOP_GROSSING -> TopChartType.TOP_GROSSING
                PlaySource.CHART_MOVERS_SHAKERS -> TopChartType.MOVERS_SHAKERS
                else -> TopChartType.TOP_SELLING_FREE
            }
            val raw = web.charts.cluster(category, chartType)
                .apps
                .mapIndexed { index, app -> app.toListing(index + 1) }
            hydrateAuthenticatedOffers(raw)
        }

    suspend fun streamListings(type: String, contentType: String): List<PlayListing> =
        withContext(playIo) {
            ensureRegionCachesFresh()
            val inferred = if (contentType.isBlank() && type == PlaySource.STREAM_PREMIUM_GAMES) {
                ContentType.GAME
            } else {
                parseContentType(contentType)
            }
            val bundle = if (inferred == null) web.streams.categoryStream() else web.streams.categoryStream(inferred)
            val raw = bundle.clusters
                .flatMap { it.apps }
                .mapIndexed { index, app -> app.toListing(index + 1) }
            hydrateAuthenticatedOffers(raw)
        }

    suspend fun searchListings(query: String): List<PlayListing> = withContext(playIo) {
        ensureRegionCachesFresh()
        executeInitialSearch(query).listings
    }

    private suspend fun fetchWebDetailsWithRegionFallback(packageName: String): App? {
        val primary = runCatching { web.apps.details(packageName) }
            .getOrNull()
            ?.takeIf { it.packageName.isNotBlank() }
        if (primary != null || !RegionManager.isAllRegionsGlobal()) {
            return primary
        }
        val uk = withTimeoutOrNull(GLOBAL_DETAILS_FALLBACK_TIMEOUT_MS) {
            runCatching { webUkFallback.apps.details(packageName) }
                .getOrNull()
                ?.takeIf { it.packageName.isNotBlank() }
        }
        if (uk != null) return uk
        return withTimeoutOrNull(GLOBAL_DETAILS_FALLBACK_TIMEOUT_MS) {
            runCatching { webJpFallback.apps.details(packageName) }
                .getOrNull()
                ?.takeIf { it.packageName.isNotBlank() }
        }
    }

    private fun authOfferScopeKey(): String? {
        val activeId = GooglePlayAuthManager.activeAccountId.value ?: return null
        return "$activeId:${RegionManager.accountCountryCode.value}:${AppLanguageManager.effectiveLanguageKey()}"
    }

    private fun regionKey(key: String): String {
        val accountId = GooglePlayAuthManager.activeAccountId.value ?: "anon"
        val accountCountry = RegionManager.accountCountryCode.value
        val effectiveCountry = RegionManager.effectiveCountryCode()
        val languageKey = AppLanguageManager.effectiveLanguageKey()
        return "$accountId:$accountCountry:$effectiveCountry:$languageKey:$key"
    }

    /**
     * Pre-warms authenticated F-DFE regional [PlayOfferInfo] entries in bulk (single POST per 50
     * packages) so subsequent [webMetadataListing] / feed calls get real regional prices in 0ms.
     */
    suspend fun warmAuthenticatedOffers(packageNames: List<String>) {
        if (packageNames.isEmpty()) return
        ensureRegionCachesFresh()
        val session = GooglePlayAuthManager.currentAuthenticatedSession(appContext) ?: return
        val scopeKey = authOfferScopeKey()
            ?: "${GooglePlayAuthManager.computeAccountId(session.email, session.gsfId)}:${RegionManager.accountCountryCode.value}"
        val missing = packageNames.asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .filter { pkg ->
                val cached = authOfferCache["$scopeKey:$pkg"]
                cached == null || !isFresh(cached.cachedAtMs)
            }
            .toList()
        if (missing.isEmpty()) return
        val fetched = GooglePlayAuthManager.fetchAuthenticatedBulkOffers(appContext, missing)
        fetched.forEach { (pkg, offer) ->
            authOfferCache["$scopeKey:$pkg"] = TimedEntry(offer)
        }
    }

    /**
     * Overlays the signed-in Google Play account's authentic regional Offer (`formattedPrice`,
     * `rawPriceMicros`, `rawCurrencyCode`, sale `originalPrice` / `rawOriginalPriceMicros`) onto
     * [listings], EVEN when `Store Region` is set to `All Regions` (`ALL_REGIONS_GLOBAL`).
     * When signed out, returns [listings] untouched so anonymous `WebPlayClient` pricing applies.
     */
    suspend fun hydrateAuthenticatedOffers(listings: List<PlayListing>): List<PlayListing> {
        if (listings.isEmpty()) return listings
        val session = GooglePlayAuthManager.currentAuthenticatedSession(appContext) ?: return listings
        val scopeKey = authOfferScopeKey()
            ?: "${GooglePlayAuthManager.computeAccountId(session.email, session.gsfId)}:${RegionManager.accountCountryCode.value}"
        val missing = listings.asSequence()
            .map { it.data.packageName.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .filter { pkg ->
                val cached = authOfferCache["$scopeKey:$pkg"]
                cached == null || !isFresh(cached.cachedAtMs)
            }
            .toList()
        if (missing.isNotEmpty()) {
            val fetched = try {
                withTimeoutOrNull(3_500L) {
                    GooglePlayAuthManager.fetchAuthenticatedBulkOffers(appContext, missing)
                }.orEmpty()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                emptyMap()
            }
            fetched.forEach { (pkg, offer) ->
                authOfferCache["$scopeKey:$pkg"] = TimedEntry(offer)
            }
        }
        return listings.map { listing ->
            val pkg = listing.data.packageName.trim()
            val offer = authOfferCache["$scopeKey:$pkg"]?.takeIf { isFresh(it.cachedAtMs) }?.value
            if (offer != null) listing.withOffer(offer) else listing
        }
    }

    private fun PlayListing.withOffer(offer: PlayOfferInfo): PlayListing {
        val priorPaid = hasPaidOrigin || !data.free || rawPriceMicros > 0L || (rawOriginalPriceMicros ?: 0L) > 0L
        val offerPaid = !offer.isFree || offer.rawPriceMicros > 0L || (offer.rawOriginalPriceMicros ?: 0L) > 0L || offer.checkoutFlowRequired == true
        val owned = isOwnedInPlay || offer.isOwnedInLibrary || ((priorPaid || offerPaid) && offer.checkoutFlowRequired == false)
        val effectivePrice = when {
            offer.isFullDiscountFree -> "Free"
            offer.isFree -> "Free"
            !offer.formattedPrice.isNullOrBlank() -> offer.formattedPrice
            else -> data.price
        }
        return copy(
            data = data.copy(
                free = offer.isFree,
                price = effectivePrice,
                sizeBytes = data.sizeBytes.takeIf { it > 0L } ?: offer.sizeBytes,
                versionCode = data.versionCode.takeIf { it > 0L } ?: offer.versionCode,
                versionName = data.versionName.ifBlank { offer.versionName }
            ),
            originalPrice = offer.originalPrice ?: originalPrice,
            isFullDiscountFree = offer.isFullDiscountFree || isFullDiscountFree,
            rawPriceMicros = offer.rawPriceMicros,
            rawCurrencyCode = offer.rawCurrencyCode,
            rawOriginalPriceMicros = offer.rawOriginalPriceMicros,
            isOwnedInPlay = owned,
            hasPaidOrigin = priorPaid || offerPaid
        )
    }

    /**
     * Fast Play metadata lookup (official `coverArtwork` `1024×500` feature graphic,
     * `screenshots`, ratings, install count) hydrated with authentic signed-in regional
     * Offer pricing whenever an account is signed in.
     */
    suspend fun webMetadataListing(packageName: String): PlayListing? = withContext(playIo) {
        if (packageName.isBlank()) return@withContext null
        ensureRegionCachesFresh()
        val cacheKey = regionKey(packageName)
        metadataListingCache[cacheKey]?.takeIf { isFresh(it.cachedAtMs) }?.value?.let {
            return@withContext it
        }
        lockFor("meta:$cacheKey").withLock {
            metadataListingCache[cacheKey]?.takeIf { isFresh(it.cachedAtMs) }?.value?.let {
                return@withLock it
            }
            val app = fetchWebDetailsWithRegionFallback(packageName) ?: return@withLock null
            val base = app.toListing(0)
            val hydrated = hydrateAuthenticatedOffers(listOf(base)).firstOrNull() ?: base
            hydrated.also { metadataListingCache[cacheKey] = TimedEntry(it) }
        }
    }

    suspend fun detailsListing(packageName: String): PlayListing? = withContext(playIo) {
        ensureRegionCachesFresh()
        val authSession = GooglePlayAuthManager.currentAuthenticatedSession(appContext)
        coroutineScope {
            val webDeferred = async { fetchWebDetailsWithRegionFallback(packageName) }
            val authOfferDeferred = if (authSession != null) {
                async { resolveCachedOrFetchAuthOffer(packageName) }
            } else {
                null
            }

            val webApp = webDeferred.await()
            val authOffer = authOfferDeferred?.await()
            val app = webApp ?: fetchFdfeFallbackDetails(packageName, authSession != null)
                ?: return@coroutineScope null
            buildHydratedListing(packageName, app, authOffer, itemApp = null)
        }
    }

    /**
     * Fetches the complete live Play detail payload (web metadata + `/fdfe/getItems` full
     * fields + Data Safety report + regional offer pricing) in parallel without blocking on
     * any slow optional endpoint.
     */
    suspend fun fetchDetailPayload(packageName: String): PlayDetailPayload? = withContext(playIo) {
        if (packageName.isBlank()) return@withContext null
        ensureRegionCachesFresh()
        val authSession = GooglePlayAuthManager.currentAuthenticatedSession(appContext)
        coroutineScope {
            val webDeferred = async { fetchWebDetailsWithRegionFallback(packageName) }
            val itemDeferred = async {
                withTimeoutOrNull(DETAIL_FULL_ITEMS_TIMEOUT_MS) { fetchItemFullApp(packageName) }
            }
            val dataSafetyDeferred = async {
                withTimeoutOrNull(DETAIL_DATA_SAFETY_TIMEOUT_MS) { fetchWebDataSafety(packageName) }
            }
            val authOfferDeferred = if (authSession != null) {
                async { resolveCachedOrFetchAuthOffer(packageName) }
            } else {
                null
            }

            val webAppRaw = webDeferred.await()
            val itemApp = itemDeferred.await()
            val authOffer = authOfferDeferred?.await()
            val webSafety = dataSafetyDeferred.await()
            if (!isActive) return@coroutineScope null

            val webAppPreHydrate = if (
                webAppRaw != null &&
                webAppRaw.trailerUrl.isBlank() &&
                itemApp?.trailerUrl.isNullOrBlank() &&
                (webAppRaw.videoArtwork.url.isNotBlank() || itemApp?.videoArtwork?.url?.isNotBlank() == true)
            ) {
                val htmlTrailer = cachedPricing(packageName)?.trailerUrl?.takeIf { it.isNotBlank() }
                    ?: withTimeoutOrNull(2_500L) { fetchWebTrailerFallback(packageName) }
                if (!htmlTrailer.isNullOrBlank()) webAppRaw.copy(trailerUrl = htmlTrailer) else webAppRaw
            } else {
                webAppRaw
            }

            val baseApp = webAppPreHydrate ?: itemApp ?: fetchFdfeFallbackDetails(packageName, authSession != null)
            val listing = baseApp?.let { buildHydratedListing(packageName, it, authOffer, itemApp) }
            val mergedSafety = selectBestDataSafety(itemApp?.dataSafety, webSafety)

            val pricingTrailer = if (itemApp?.trailerUrl.isNullOrBlank() && webAppPreHydrate?.trailerUrl.isNullOrBlank()) {
                cachedPricing(packageName)?.trailerUrl?.takeIf { it.isNotBlank() }
            } else {
                null
            }
            val finalWebApp = if (webAppPreHydrate != null && !pricingTrailer.isNullOrBlank()) {
                webAppPreHydrate.copy(trailerUrl = pricingTrailer)
            } else {
                webAppPreHydrate
            }
            val finalItemApp = if (finalWebApp == null && itemApp != null && itemApp.trailerUrl.isBlank() && !pricingTrailer.isNullOrBlank()) {
                itemApp.copy(trailerUrl = pricingTrailer)
            } else {
                itemApp
            }

            if (finalWebApp == null && finalItemApp == null && listing == null && mergedSafety == null) {
                return@coroutineScope null
            }
            PlayDetailPayload(
                packageName = packageName,
                webApp = finalWebApp,
                itemApp = finalItemApp,
                dataSafety = mergedSafety,
                listing = listing
            )
        }
    }

    private suspend fun executeSignedInReviewCall(
        block: suspend (PlayClient) -> ReviewCluster
    ): PlayReviewPage = withContext(Dispatchers.IO) {
        val client = GooglePlayAuthManager.currentAuthenticatedPlayClient(appContext)
            ?: return@withContext PlayReviewPage()
        try {
            val cluster = block(client)
            PlayReviewPage(
                reviews = cluster.reviews,
                nextPageUrl = cluster.nextPageUrl.takeIf { cluster.hasNext() && it.isNotBlank() }
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: PlayException) {
            val retryable = e is PlayException.Unauthorized ||
                (e is PlayException.AppNotPurchased && e.code == 403)
            if (!retryable) return@withContext PlayReviewPage()
            val refreshed = GooglePlayAuthManager.refreshSessionIfNeeded(appContext, force = true)
                .getOrNull() ?: return@withContext PlayReviewPage()
            val retryClient = GooglePlayAuthManager.currentAuthenticatedPlayClient(appContext)
                ?: return@withContext PlayReviewPage()
            try {
                if (!isActive || refreshed.authToken.isBlank()) return@withContext PlayReviewPage()
                val cluster = block(retryClient)
                PlayReviewPage(
                    reviews = cluster.reviews,
                    nextPageUrl = cluster.nextPageUrl.takeIf { cluster.hasNext() && it.isNotBlank() }
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                PlayReviewPage()
            }
        } catch (_: Throwable) {
            PlayReviewPage()
        }
    }

    /**
     * Fetches a page of up to [count] user reviews via signed-in [PlayClient.reviews],
     * preserving [PlayReviewPage.nextPageUrl] for incremental pagination.
     */
    suspend fun fetchPlayReviewsPage(packageName: String, count: Int = 20): PlayReviewPage {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return PlayReviewPage()
        return executeSignedInReviewCall { client ->
            client.reviews.reviews(pkg, Review.Filter.ALL, count)
        }
    }

    /**
     * Fetches the next page of authenticated user reviews using [nextPageUrl] from a prior
     * [PlayReviewPage].
     */
    suspend fun fetchMorePlayReviews(nextPageUrl: String): PlayReviewPage {
        val url = nextPageUrl.trim()
        if (url.isEmpty()) return PlayReviewPage()
        return executeSignedInReviewCall { client ->
            client.reviews.next(url)
        }
    }

    /**
     * Fetches up to [count] user reviews via the signed-in [PlayClient.reviews]. Returns empty
     * immediately when signed out (anonymous Play clients throw `RequiresAccount`).
     */
    suspend fun fetchPlayReviews(packageName: String, count: Int = 20): List<Review> =
        fetchPlayReviewsPage(packageName, count).reviews

    /**
     * Fetches Google Play's related clusters ("More by Developer", "Similar apps") from
     * `web.apps.relatedClusters` and batch-hydrates regional offers across all items.
     */
    suspend fun fetchRelatedClusters(packageName: String): List<NamedCluster> =
        withContext(playIo) {
            val pkg = packageName.trim()
            if (pkg.isEmpty()) return@withContext emptyList()
            ensureRegionCachesFresh()
            val clusters = try {
                web.apps.relatedClusters(pkg)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                emptyList()
            }
            if (clusters.isEmpty()) return@withContext emptyList()
            val rawListings = clusters.flatMap { cluster ->
                cluster.apps.mapIndexed { index, app -> app.toListing(index + 1) }
            }
            val hydratedByPkg = hydrateAuthenticatedOffers(rawListings)
                .associateBy { it.data.packageName }
            clusters.mapNotNull { cluster ->
                val listings = cluster.apps.mapIndexed { index, app ->
                    val base = app.toListing(index + 1)
                    val hydrated = hydratedByPkg[app.packageName]
                    if (hydrated != null) {
                        hydrated.copy(data = hydrated.data.copy(chartRank = index + 1))
                    } else {
                        base
                    }
                }
                if (listings.isEmpty()) null else NamedCluster(
                    id = cluster.id,
                    title = cluster.title,
                    listings = listings,
                    nextPageToken = cluster.next
                        ?.takeIf { it.nextPageUrl.isNotBlank() }
                        ?.let { PlayPageToken.encode("cluster", it.clusterId, it.nextPageUrl) }
                )
            }
        }

    private suspend fun resolveCachedOrFetchAuthOffer(packageName: String): PlayOfferInfo? {
        val scopeKey = authOfferScopeKey()
        val cached = scopeKey?.let { authOfferCache["$it:$packageName"] }
            ?.takeIf { isFresh(it.cachedAtMs) }
            ?.value
        return cached ?: GooglePlayAuthManager.fetchAuthenticatedOfferDetails(appContext, packageName)
            ?.also { offer ->
                scopeKey?.let { authOfferCache["$it:$packageName"] = TimedEntry(offer) }
            }
    }

    private suspend fun fetchFdfeFallbackDetails(packageName: String, hasAuthSession: Boolean): App? {
        if (!hasAuthSession) return null
        return try {
            GooglePlayAuthManager.currentAuthenticatedPlayClient(appContext)
                ?.apps?.fdfeDetails(packageName)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    private suspend fun fetchItemFullApp(packageName: String): App? = withContext(Dispatchers.IO) {
        try {
            manager.withRetry { client ->
                client.apps.details(packageName, ItemFields.FULL)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    private suspend fun fetchWebDataSafety(packageName: String): DataSafetyReport? =
        withContext(playIo) {
            try {
                web.dataSafety.fetch(packageName)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }
        }

    private fun selectBestDataSafety(
        itemSafety: DataSafetyReport?,
        webSafety: DataSafetyReport?
    ): DataSafetyReport? {
        fun hasContent(report: DataSafetyReport?): Boolean {
            if (report == null) return false
            if (report.summary.isNotEmpty()) return true
            return report.entries.any { entry ->
                entry.subEntries.isNotEmpty() || entry.data.isNotEmpty() ||
                    entry.name.isNotBlank() || entry.description.isNotBlank()
            }
        }
        val itemHasGranular = itemSafety?.entries?.any {
            it.subEntries.isNotEmpty() || it.data.isNotEmpty()
        } == true
        val webHasGranular = webSafety?.entries?.any {
            it.subEntries.isNotEmpty() || it.data.isNotEmpty()
        } == true
        return when {
            itemHasGranular -> {
                val webPrivacyUrl = webSafety?.privacyUrl.orEmpty()
                if (itemSafety.privacyUrl.isBlank() && webPrivacyUrl.isNotBlank()) {
                    itemSafety.copy(privacyUrl = webPrivacyUrl)
                } else {
                    itemSafety
                }
            }
            webHasGranular -> webSafety
            hasContent(itemSafety) -> itemSafety
            hasContent(webSafety) -> webSafety
            else -> itemSafety ?: webSafety
        }
    }

    private suspend fun buildHydratedListing(
        packageName: String,
        app: App,
        authOffer: PlayOfferInfo?,
        itemApp: App?
    ): PlayListing = coroutineScope {
        var listing = app.toListing(0)
        if (itemApp != null) {
            if (itemApp.size > 0L) sizeCache[packageName] = itemApp.size
            listing = listing.copy(
                data = listing.data.copy(
                    sizeBytes = listing.data.sizeBytes.takeIf { it > 0L } ?: itemApp.size,
                    versionCode = listing.data.versionCode.takeIf { it > 0L } ?: itemApp.versionCode,
                    versionName = listing.data.versionName.ifBlank { itemApp.versionName },
                    offersIap = listing.data.offersIap || itemApp.inAppPurchases.isNotBlank()
                )
            )
        }

        if (authOffer != null) {
            // Signed-in Play account is authoritative for regional pricing (e.g. IQD 1,500)
            // even when Store Region is All Regions (ALL_REGIONS_GLOBAL).
            listing = listing.withOffer(authOffer)
            if (listing.data.sizeBytes <= 0L || listing.data.versionCode <= 0L) {
                val fdfe = fdfeDetails(packageName)
                if (fdfe != null) {
                    listing = listing.copy(
                        data = listing.data.copy(
                            sizeBytes = listing.data.sizeBytes.takeIf { it > 0L } ?: fdfe.sizeBytes,
                            versionCode = listing.data.versionCode.takeIf { it > 0L } ?: fdfe.versionCode,
                            versionName = listing.data.versionName.ifBlank { fdfe.versionName }
                        )
                    )
                }
            }
            if (listing.data.sizeBytes <= 0L) {
                val footerSize = parseSizeFromHtml(app.footerHtml)
                val size = if (footerSize > 0L) footerSize else fetchWebPricing(packageName).sizeBytes
                if (size > 0L) listing = listing.copy(data = listing.data.copy(sizeBytes = size))
            }
            return@coroutineScope listing
        }

        // Signed-out fallback: fetch missing size/version via F-DFE and pricing via Play HTML in parallel.
        val needFdfe = listing.data.sizeBytes <= 0L || listing.data.versionCode <= 0L
        val fdfeDeferred = if (needFdfe) async { fdfeDetails(packageName) } else null
        val pricingDeferred = async { fetchWebPricing(packageName) }
        val fdfe = fdfeDeferred?.await()
        val pricing = pricingDeferred.await()
        if (fdfe != null) {
            listing = listing.copy(
                data = listing.data.copy(
                    sizeBytes = listing.data.sizeBytes.takeIf { it > 0L } ?: fdfe.sizeBytes,
                    versionCode = listing.data.versionCode.takeIf { it > 0L } ?: fdfe.versionCode,
                    versionName = listing.data.versionName.ifBlank { fdfe.versionName }
                )
            )
        }
        val fullPrice = pricing.originalPrice?.takeIf { it.isNotBlank() }
        val currentPrice = listing.data.price.ifBlank { pricing.formattedPrice.orEmpty() }
        val isFreeNow = app.isFree || currentPrice.equals("Free", true) || currentPrice == "0"
        val fullFree = pricing.isFullDiscountFree ||
            (isFreeNow && fullPrice != null && fullPrice != currentPrice)
        listing = listing.copy(
            data = listing.data.copy(
                price = if (fullFree) "Free" else currentPrice
            ),
            originalPrice = fullPrice,
            isFullDiscountFree = fullFree,
            rawPriceMicros = pricing.rawPriceMicros.takeIf { it > 0L } ?: listing.rawPriceMicros,
            rawCurrencyCode = pricing.rawCurrencyCode ?: listing.rawCurrencyCode,
            rawOriginalPriceMicros = pricing.rawOriginalPriceMicros ?: listing.rawOriginalPriceMicros
        )
        if (listing.data.sizeBytes <= 0L) {
            val footerSize = parseSizeFromHtml(app.footerHtml)
            val size = if (footerSize > 0L) footerSize else pricing.sizeBytes
            if (size > 0L) listing = listing.copy(data = listing.data.copy(sizeBytes = size))
        }
        listing
    }

    /** Real size + version fields returned by the authenticated F-DFE details lane. */
    private data class FdfeInfo(
        val sizeBytes: Long,
        val versionCode: Long,
        val versionName: String
    )

    /**
     * The anonymous F-DFE `/details` lane fills [com.aurora.gplayapi.model.App.size]
     * and the real version fields when [AppField.SIZE]/[AppField.VERSION] are
     * requested — exactly what the Play Store itself reports.
     */
    private suspend fun fdfeDetails(packageName: String): FdfeInfo? = withContext(Dispatchers.IO) {
        runCatching {
            manager.withRetry { client ->
                client.apps.details(packageName, ItemFields.of(AppField.SIZE, AppField.VERSION))
            }
        }.getOrNull()?.let { app ->
            val size = app.size.takeIf { it > 0L } ?: sizeCache[packageName] ?: 0L
            if (size > 0L) sizeCache[packageName] = size
            FdfeInfo(
                sizeBytes = size,
                versionCode = app.versionCode,
                versionName = app.versionName.orEmpty()
            )
        }
    }

    /** Cached real pricing for feed rows (same page parse used by details). */
    suspend fun pricingFor(packageName: String): WebPricing = fetchWebPricing(packageName)

    /** Non-suspending read of the cached page parse, for list composition. */
    fun cachedPricing(packageName: String): WebPricing? =
        webPricingCache[regionKey(packageName)]

    /** Real file size parsed from Play's public listing page (0 when unavailable). */
    suspend fun appSizeBytes(packageName: String): Long =
        fetchWebPricing(packageName).sizeBytes

    private suspend fun fetchPlayDetailsHtml(packageName: String): String? = withContext(Dispatchers.IO) {
        if (packageName.isBlank()) return@withContext null
        val signedIn = GooglePlayAuthManager.currentAuthenticatedSession(appContext) != null
        val country = if (signedIn) {
            RegionManager.accountCountryCode.value.ifBlank { RegionManager.effectiveCountryCode() }
        } else {
            RegionManager.effectiveCountryCode()
        }
        val hl = AppLanguageManager.effectiveLanguageKey()
        val url = "https://play.google.com/store/apps/details?id=$packageName&hl=$hl&gl=$country"
        runCatching {
            val request = Request.Builder()
                .url(url)
                .header(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 " +
                        "(KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"
                )
                .header("Accept-Language", AppLanguageManager.acceptLanguageHeader())
                .build()
            sizeHttp.newCall(request).execute().use { response ->
                if (response.isSuccessful) response.body.string() else null
            }
        }.getOrNull()
    }

    private suspend fun fetchWebTrailerFallback(packageName: String): String? =
        fetchWebPricing(packageName).trailerUrl

    /**
     * One cached fetch of the public Play listing page, yielding the real size and
     * real price data. Every value is read from Play's own HTML/embedded JSON —
     * nothing is guessed. Cached per package; an unreachable page yields an empty
     * [WebPricing] (all null/zero) rather than invented values.
     */
    private suspend fun fetchWebPricing(packageName: String): WebPricing = withContext(Dispatchers.IO) {
        if (packageName.isBlank()) return@withContext WebPricing()
        ensureRegionCachesFresh()
        val cacheKey = regionKey(packageName)
        webPricingCache[cacheKey]?.let { return@withContext it }
        val html = fetchPlayDetailsHtml(packageName)
        val pricing = parseWebPricing(html.orEmpty(), packageName)
        if (pricing.sizeBytes > 0L ||
            pricing.formattedPrice != null ||
            pricing.originalPrice != null ||
            pricing.trailerUrl != null
        ) {
            webPricingCache[cacheKey] = pricing
        }
        pricing
    }

    /**
     * Parses genuine size + price values strictly out of the target app's own
     * primary `ds:5` / header offer container (never scanning `"Similar Apps"`
     * in `ds:8` or IAP `"per item"` tuples). A sale is reported ONLY when Play
     * embeds two distinct prices inside the same target-app offer array.
     */
    internal fun parseWebPricing(html: String, packageName: String = ""): WebPricing =
        parsePricingFromHtml(html, packageName)

    // ------------------------------------------------------------------ paged catalog

    /** One page of a top-chart cluster, following [PlayPageToken] on later pages. */
    suspend fun chartPage(category: String, type: String, token: String?): PlayPaged =
        withContext(playIo) {
            ensureRegionCachesFresh()
            val chartType = when (type) {
                PlaySource.CHART_TOP_SELLING_PAID -> TopChartType.TOP_SELLING_PAID
                PlaySource.CHART_TOP_GROSSING -> TopChartType.TOP_GROSSING
                PlaySource.CHART_MOVERS_SHAKERS -> TopChartType.MOVERS_SHAKERS
                else -> TopChartType.TOP_SELLING_FREE
            }
            val cursor = PlayPageToken.decode(token)?.let { ClusterCursor(it.second, it.third) }
            if (cursor == null) {
                val cacheKey = regionKey("chart:$category|$chartType")
                chartFirstPageCache[cacheKey]?.takeIf { isFresh(it.cachedAtMs) }?.value?.let {
                    return@withContext it
                }
                return@withContext lockFor(cacheKey).withLock {
                    chartFirstPageCache[cacheKey]?.takeIf { isFresh(it.cachedAtMs) }?.value?.let {
                        return@withLock it
                    }
                    val cluster = web.charts.cluster(category, chartType)
                    val hydrated = hydrateAuthenticatedOffers(
                        cluster.apps.mapIndexed { i, app -> app.toListing(i + 1) }
                    )
                    PlayPaged(
                        listings = hydrated,
                        nextPageToken = cluster.next
                            ?.takeIf { it.nextPageUrl.isNotBlank() }
                            ?.let { PlayPageToken.encode("cluster", it.clusterId, it.nextPageUrl) }
                    ).also { if (it.listings.isNotEmpty()) chartFirstPageCache[cacheKey] = TimedEntry(it) }
                }
            }
            val cluster = web.streams.next(cursor)
            val hydrated = hydrateAuthenticatedOffers(
                cluster.apps.mapIndexed { i, app -> app.toListing(i + 1) }
            )
            PlayPaged(
                listings = hydrated,
                nextPageToken = cluster.next
                    ?.takeIf { it.nextPageUrl.isNotBlank() }
                    ?.let { PlayPageToken.encode("cluster", it.clusterId, it.nextPageUrl) }
            )
        }

    /** One page of a browse stream / category cluster bundle. */
    suspend fun streamPage(type: String, contentType: String, token: String?): PlayPaged =
        withContext(playIo) {
            ensureRegionCachesFresh()
            val inferred = if (contentType.isBlank() && type == PlaySource.STREAM_PREMIUM_GAMES) {
                ContentType.GAME
            } else {
                parseContentType(contentType)
            }
            val cursor = PlayPageToken.decode(token)?.let { BundleCursor(it.second, it.third) }
            if (cursor == null) {
                val cacheKey = regionKey("stream:${inferred?.value ?: "ALL"}")
                streamFirstPageCache[cacheKey]?.takeIf { isFresh(it.cachedAtMs) }?.value?.let {
                    return@withContext it
                }
                return@withContext lockFor(cacheKey).withLock {
                    streamFirstPageCache[cacheKey]?.takeIf { isFresh(it.cachedAtMs) }?.value?.let {
                        return@withLock it
                    }
                    val bundle = if (inferred == null) web.streams.categoryStream() else web.streams.categoryStream(inferred)
                    val hydrated = hydrateAuthenticatedOffers(
                        bundle.clusters.flatMap { it.apps }.mapIndexed { i, app -> app.toListing(i + 1) }
                    )
                    PlayPaged(
                        listings = hydrated,
                        nextPageToken = bundle.next
                            ?.takeIf { it.nextPageUrl.isNotBlank() }
                            ?.let { PlayPageToken.encode("bundle", it.bundleId, it.nextPageUrl) }
                    ).also { if (it.listings.isNotEmpty()) streamFirstPageCache[cacheKey] = TimedEntry(it) }
                }
            }
            val bundle = web.streams.next(cursor)
            val hydrated = hydrateAuthenticatedOffers(
                bundle.clusters.flatMap { it.apps }.mapIndexed { i, app -> app.toListing(i + 1) }
            )
            PlayPaged(
                listings = hydrated,
                nextPageToken = bundle.next
                    ?.takeIf { it.nextPageUrl.isNotBlank() }
                    ?.let { PlayPageToken.encode("bundle", it.bundleId, it.nextPageUrl) }
            )
        }

    /**
     * Fetches Play's live curated category stream bundles with cluster titles
     * preserved (e.g. `"Newly launched games"`, `"Editors' Choice games"`,
     * `"Offline games"`, `"Multiplayer games"`).
     *
     * Concurrent requests for the same [categoryId] coalesce onto a single network
     * round-trip and share a 6-hour cache so composite shelves never hammer Play.
     */
    suspend fun categoryStreamClusters(categoryId: String): List<NamedCluster> =
        withContext(playIo) {
            ensureRegionCachesFresh()
            val norm = categoryId.trim().uppercase(Locale.US).ifBlank { PlaySource.CONTENT_TYPE_GAME }
            val cacheKey = regionKey("clusters:$norm")
            categoryClusterCache[cacheKey]?.takeIf { isFresh(it.cachedAtMs) }?.value?.let {
                return@withContext it
            }
            lockFor(cacheKey).withLock {
                categoryClusterCache[cacheKey]?.takeIf { isFresh(it.cachedAtMs) }?.value?.let {
                    return@withLock it
                }
                val bundle = if (norm.equals(PlaySource.CONTENT_TYPE_GAME, ignoreCase = true)) {
                    web.streams.categoryStream(ContentType.GAME)
                } else {
                    web.categories.stream(norm)
                }
                val next = bundle.next
                    ?.takeIf { it.nextPageUrl.isNotBlank() }
                    ?.let { PlayPageToken.encode("bundle", it.bundleId, it.nextPageUrl) }
                val rawListings = bundle.clusters.flatMap { cluster ->
                    cluster.apps.mapIndexed { i, app -> app.toListing(i + 1) }
                }
                val hydratedByPkg = hydrateAuthenticatedOffers(rawListings)
                    .associateBy { it.data.packageName }
                bundle.clusters.map { cluster ->
                    NamedCluster(
                        id = cluster.id,
                        title = cluster.title,
                        listings = cluster.apps.mapIndexed { i, app ->
                            val base = app.toListing(i + 1)
                            val hydrated = hydratedByPkg[app.packageName]
                            if (hydrated != null) {
                                hydrated.copy(data = hydrated.data.copy(chartRank = i + 1))
                            } else {
                                base
                            }
                        },
                        nextPageToken = next
                    )
                }.also { if (it.isNotEmpty()) categoryClusterCache[cacheKey] = TimedEntry(it) }
            }
        }

    /** One page of a specific Play category stream (e.g. `GAME_ACTION`, `GAME_PUZZLE`). */
    suspend fun categoryStreamPage(categoryId: String, token: String?): PlayPaged =
        withContext(Dispatchers.IO) {
            val cursor = PlayPageToken.decode(token)?.let { BundleCursor(it.second, it.third) }
            if (cursor == null) {
                // Reuse the exact coalesced cluster fetch so categoryStreamPage and
                // categoryStreamClusters never issue duplicate HTTP calls for the same category.
                val clusters = categoryStreamClusters(categoryId)
                return@withContext PlayPaged(
                    listings = clusters
                        .flatMap { it.listings }
                        .distinctBy { it.data.packageName }
                        .mapIndexed { i, listing -> listing.copy(data = listing.data.copy(chartRank = i + 1)) },
                    nextPageToken = clusters.firstOrNull()?.nextPageToken
                )
            }
            val bundle = web.streams.next(cursor)
            val hydrated = hydrateAuthenticatedOffers(
                bundle.clusters
                    .flatMap { it.apps }
                    .distinctBy { it.packageName }
                    .mapIndexed { i, app -> app.toListing(i + 1) }
            )
            PlayPaged(
                listings = hydrated,
                nextPageToken = bundle.next
                    ?.takeIf { it.nextPageUrl.isNotBlank() }
                    ?.let { PlayPageToken.encode("bundle", it.bundleId, it.nextPageUrl) }
            )
        }

    /** One page of live Play search results for [query]. */
    suspend fun searchPage(query: String, token: String?): PlayPaged = withContext(playIo) {
        ensureRegionCachesFresh()
        val decoded = PlayPageToken.decode(token)
        if (decoded == null) {
            return@withContext executeInitialSearch(query)
        }
        val (kind, id, nextPageUrl) = decoded
        val cursor = BundleCursor(id, nextPageUrl)
        val (effectiveKind, bundle) = when (kind) {
            SEARCH_TOKEN_AUTH -> {
                val authClient = GooglePlayAuthManager.currentAuthenticatedPlayClient(appContext)
                if (authClient != null) {
                    SEARCH_TOKEN_AUTH to authClient.search.next(query, cursor)
                } else {
                    SEARCH_TOKEN_WEB to web.search.next(query, cursor)
                }
            }
            SEARCH_TOKEN_UK -> SEARCH_TOKEN_UK to webUkFallback.search.next(query, cursor)
            else -> SEARCH_TOKEN_WEB to web.search.next(query, cursor)
        }
        val hydrated = hydrateAuthenticatedOffers(
            bundle.clusters.flatMap { it.apps }.map { it.toListing(0) }
        )
        PlayPaged(
            listings = hydrated,
            nextPageToken = extractNextSearchToken(
                bundle = bundle,
                originKind = effectiveKind,
                previousPageUrl = nextPageUrl
            )
        )
    }

    private suspend fun executeInitialSearch(query: String): PlayPaged = coroutineScope {
        val authClient = GooglePlayAuthManager.currentAuthenticatedPlayClient(appContext)
        if (!RegionManager.isAllRegionsGlobal()) {
            val authBundle = if (authClient != null) {
                withTimeoutOrNull(GLOBAL_SEARCH_FALLBACK_TIMEOUT_MS * 2) {
                    runCatching { authClient.search.results(query) }.getOrNull()
                }
            } else {
                null
            }
            val webBundle = if (authBundle == null || authBundle.clusters.flatMap { it.apps }.isEmpty()) {
                runCatching { web.search.results(query) }.getOrNull()
            } else {
                null
            }
            val combined = LinkedHashMap<String, PlayListing>()
            fun appendBundle(bundle: StreamBundle?) {
                bundle?.clusters?.flatMap { it.apps }?.forEach { app ->
                    val pkg = app.packageName
                    if (pkg.isNotBlank() && !combined.containsKey(pkg)) {
                        combined[pkg] = app.toListing(0)
                    }
                }
            }
            appendBundle(authBundle)
            appendBundle(webBundle)
            val hydrated = hydrateAuthenticatedOffers(combined.values.toList())
            val nextToken = extractNextSearchToken(authBundle, SEARCH_TOKEN_AUTH)
                ?: extractNextSearchToken(webBundle, SEARCH_TOKEN_WEB)
            return@coroutineScope PlayPaged(
                listings = hydrated,
                nextPageToken = nextToken
            )
        }

        val authDeferred = if (authClient != null) {
            async {
                withTimeoutOrNull(GLOBAL_SEARCH_FALLBACK_TIMEOUT_MS) {
                    try {
                        authClient.search.results(query)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        null
                    }
                }
            }
        } else {
            null
        }
        val primaryDeferred = async { web.search.results(query) }
        val ukDeferred = async {
            withTimeoutOrNull(GLOBAL_SEARCH_FALLBACK_TIMEOUT_MS) {
                try {
                    webUkFallback.search.results(query)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    null
                }
            }
        }
        var primaryFromUk = false
        val primary = try {
            primaryDeferred.await()
        } catch (err: Throwable) {
            if (err is kotlinx.coroutines.CancellationException) throw err
            val uk = ukDeferred.await()
            primaryFromUk = true
            uk ?: throw err
        }

        val combined = LinkedHashMap<String, PlayListing>()
        fun appendBundle(bundle: StreamBundle?) {
            bundle?.clusters?.flatMap { it.apps }?.forEach { app ->
                val pkg = app.packageName
                if (pkg.isNotBlank() && !combined.containsKey(pkg)) {
                    combined[pkg] = app.toListing(0)
                }
            }
        }

        var resolvedAuthBundle: StreamBundle? = null
        var resolvedUkBundle: StreamBundle? = if (primaryFromUk) primary else null

        appendBundle(primary)
        // Collect any already-completed fallbacks without waiting, then short-circuit if >= 8 unique hits.
        if (authDeferred != null && authDeferred.isCompleted && !authDeferred.isCancelled) {
            val completedAuth = try {
                authDeferred.await()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
            resolvedAuthBundle = completedAuth
            appendBundle(completedAuth)
        }
        if (!primaryFromUk && ukDeferred.isCompleted && !ukDeferred.isCancelled) {
            val completedUk = try {
                ukDeferred.await()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
            resolvedUkBundle = completedUk
            appendBundle(completedUk)
        }

        if (combined.size >= 8) {
            if (ukDeferred.isActive) ukDeferred.cancel()
            if (authDeferred?.isActive == true) authDeferred.cancel()
        } else {
            val authBundle = if (authDeferred != null && !authDeferred.isCompleted) {
                authDeferred.await()
            } else {
                null
            }
            if (authBundle != null) resolvedAuthBundle = authBundle
            val ukBundle = if (!primaryFromUk && !ukDeferred.isCompleted) {
                ukDeferred.await()
            } else {
                null
            }
            if (ukBundle != null) resolvedUkBundle = ukBundle
            appendBundle(authBundle)
            appendBundle(ukBundle)
            if (combined.size < GLOBAL_SEARCH_SPARSE_THRESHOLD) {
                val jpBundle = withTimeoutOrNull(GLOBAL_SEARCH_FALLBACK_TIMEOUT_MS) {
                    try {
                        webJpFallback.search.results(query)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        null
                    }
                }
                appendBundle(jpBundle)
            }
        }

        val hydrated = hydrateAuthenticatedOffers(combined.values.toList())
        val nextToken = extractNextSearchToken(resolvedAuthBundle, SEARCH_TOKEN_AUTH)
            ?: (if (!primaryFromUk) extractNextSearchToken(primary, SEARCH_TOKEN_WEB) else null)
            ?: extractNextSearchToken(resolvedUkBundle, SEARCH_TOKEN_UK)
        PlayPaged(
            listings = hydrated,
            nextPageToken = nextToken
        )
    }

    // --------------------------------------------------------------------------- mapping

    private fun App.toListing(chartRank: Int): PlayListing {
        val rating = this.rating
        val starSum = rating.oneStar + rating.twoStar + rating.threeStar +
            rating.fourStar + rating.fiveStar
        // Live web payloads carry the real review count as a formatted string in `label`
        // (e.g. "7,131,940" for Discord) while leaving numeric `count` and all per-star
        // counts at 0. Prefer the payload's own numeric count, then that label, then the
        // per-star sum as a last resort. A missing count stays 0 — never an estimate.
        val labelCount = parseCountLabel(rating.label)
        val effectiveCount = when {
            rating.count > 0L -> rating.count
            labelCount > 0L -> labelCount
            else -> starSum
        }
        // Five-bar histogram, index 0 = 5 stars ... index 4 = 1 star. Only real counts.
        // The anonymous web API does not expose any per-star counts, so this is empty in
        // practice; it is deliberately never synthesised from the average rating.
        val histogram = if (starSum > 0L) {
            listOf(rating.fiveStar, rating.fourStar, rating.threeStar, rating.twoStar, rating.oneStar)
                .map { it.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt() }
        } else {
            emptyList()
        }

        // Preserve/resolve canonical GAME_* category when tags carry an official /category/GAME_* URL.
        val gameTagCategory = tags.asSequence()
            .mapNotNull { it.url }
            .firstOrNull { it.contains("/category/GAME_", ignoreCase = true) }
            ?.substringAfter("/category/")
            ?.substringBefore('?')
            ?.trim()
            ?.uppercase(Locale.US)
        val resolvedCategory = when {
            categoryName.startsWith("GAME_", ignoreCase = true) -> categoryName.uppercase(Locale.US)
            !gameTagCategory.isNullOrBlank() -> gameTagCategory
            else -> categoryName
        }

        val upgradedIcon = iconArtwork.url.takeIf { it.isNotBlank() }
            ?.let { upgradePlayImageUrl(it, 256) }
        val rawFeatureGraphic = coverArtwork.url.takeIf { it.isNotBlank() && !samePlayAsset(it, iconArtwork.url) }
            ?: videoArtwork.url.takeIf { it.isNotBlank() && !samePlayAsset(it, iconArtwork.url) }
        val upgradedFeatureGraphic = rawFeatureGraphic?.let { upgradePlayImageUrl(it, 1280) }
        val upgradedShots = screenshots.mapNotNull { shot ->
            shot.url.takeIf { u -> u.isNotBlank() && !samePlayAsset(u, iconArtwork.url) }
                ?.let { u -> upgradePlayImageUrl(u, 1280) }
        }.distinct()

        val effectiveInstalls = when {
            installsExact > 0L -> installsExact
            installs > 0L -> installs
            else -> parseCountLabel(downloadString)
        }

        val data = AppData(
            packageName = packageName,
            name = StoreTextSanitizer.sanitizeSingleLine(displayName).ifBlank { packageName },
            developer = StoreTextSanitizer.sanitizeSingleLine(developerName),
            iconUrl = upgradedIcon,
            featuredImageUrl = upgradedFeatureGraphic,
            featureGraphicUrl = upgradedFeatureGraphic,
            screenshots = upgradedShots,
            summary = StoreTextSanitizer.sanitizeSingleLine(shortDescription),
            description = StoreTextSanitizer.sanitizeMultiLine(description),
            changelog = StoreTextSanitizer.sanitizeMultiLine(changes),
            versionName = versionName,
            versionCode = versionCode, // web mapper leaves 0 — never fabricate
            sizeBytes = size,           // web mapper leaves 0 — never fabricate
            rating = rating.average,
            ratingCount = effectiveCount,
            category = resolvedCategory,
            ageRating = contentRating.title.takeIf { it.isNotBlank() }.orEmpty(),
            installs = if (effectiveInstalls > 0L) effectiveInstalls.toString() else "",
            free = isFree,
            price = price,
            containsAds = containsAds,
            offersIap = !inAppPurchases.isNullOrBlank(),
            updatedAt = parseUpdatedOn(updatedOn),
            chartRank = chartRank
        )
        return PlayListing(data, histogram)
    }

    /**
     * Parses the human-formatted review count that the web payload puts in `Rating.label`
     * (e.g. "7,131,940" for Discord, "19" for a small app, "1.2M" when abbreviated).
     * Returns 0 when the token is absent or not a number — never a guess.
     */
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

    /**
     * Decodes the HTML fragments that Google Play embeds in its text fields: `<br>` line
     * breaks become newlines, other simple tags are stripped, and named/numeric entities
     * (`&amp;`, `&lt;`, `&#39;`, `&nbsp;`, …) are turned back into characters. Deterministic
     * and dependency-free so the same output is produced on device and in JVM probes.
     * `&amp;` is decoded last so doubly-encoded text such as `&amp;lt;` stays literal.
     */
    private fun decodeHtml(raw: String?): String = Companion.decodeHtmlText(raw)

    internal companion object {
        private const val RAW_CACHE_TTL_MS = 6L * 60L * 60L * 1000L
        private const val GLOBAL_SEARCH_FALLBACK_TIMEOUT_MS = 2_200L
        private const val GLOBAL_DETAILS_FALLBACK_TIMEOUT_MS = 2_500L
        private const val GLOBAL_SEARCH_SPARSE_THRESHOLD = 10
        private const val DETAIL_FULL_ITEMS_TIMEOUT_MS = 3_800L
        private const val DETAIL_DATA_SAFETY_TIMEOUT_MS = 3_500L

        private val activeInstances = CopyOnWriteArrayList<WeakReference<WebPlaySource>>()

        private fun registerInstance(instance: WebPlaySource) {
            for (ref in activeInstances) {
                if (ref.get() == null) activeInstances.remove(ref)
            }
            activeInstances.add(WeakReference(instance))
        }

        fun invalidateCaches() {
            for (ref in activeInstances) {
                val instance = ref.get()
                if (instance == null) {
                    activeInstances.remove(ref)
                } else {
                    instance.invalidateCaches()
                }
            }
        }

        internal fun activeSourceOrNull(): WebPlaySource? {
            for (ref in activeInstances) {
                val instance = ref.get()
                if (instance == null) {
                    activeInstances.remove(ref)
                } else {
                    return instance
                }
            }
            return null
        }

        internal fun parseTrailerUrlFromHtml(html: String): String? {
            if (html.isBlank()) return null
            val rawMatch = DATA_TRAILER_URL_REGEX.find(html)?.groupValues?.getOrNull(1)
                ?.let { decodeHtmlText(it).trim() }
                ?.takeIf { it.isNotBlank() }
                ?: return null
            val normalized = when {
                rawMatch.startsWith("//") -> "https:$rawMatch"
                rawMatch.startsWith("http://", ignoreCase = true) -> "https://${rawMatch.substring(7)}"
                else -> rawMatch
            }
            val lavaYoutubeId = YT_MOVIE_REGEX.find(normalized)?.groupValues?.getOrNull(1)
            if (!lavaYoutubeId.isNullOrBlank()) {
                return "https://www.youtube.com/watch?v=$lavaYoutubeId"
            }
            val lower = normalized.lowercase(Locale.US)
            val isVideo = lower.contains("youtube.com/") ||
                lower.contains("youtu.be/") ||
                lower.contains("youtube-nocookie.com/") ||
                lower.substringBefore('?').let { path ->
                    path.endsWith(".mp4") || path.endsWith(".m3u8") || path.endsWith(".webm")
                }
            return normalized.takeIf { isVideo }
        }

        internal const val SEARCH_TOKEN_AUTH = "search_auth"
        internal const val SEARCH_TOKEN_WEB = "search_web"
        internal const val SEARCH_TOKEN_UK = "search_uk"

        internal fun encodeSearchToken(
            originKind: String,
            cursorId: String,
            nextPageUrl: String,
            previousPageUrl: String? = null
        ): String? {
            val trimmedUrl = nextPageUrl.trim()
            if (trimmedUrl.isEmpty()) return null
            if (!previousPageUrl.isNullOrBlank() && trimmedUrl == previousPageUrl.trim()) return null
            return PlayPageToken.encode(originKind, cursorId, trimmedUrl)
        }

        internal fun extractNextSearchToken(
            bundle: StreamBundle?,
            originKind: String,
            previousPageUrl: String? = null
        ): String? {
            if (bundle == null) return null
            bundle.next?.takeIf { it.nextPageUrl.isNotBlank() }?.let { next ->
                return encodeSearchToken(originKind, next.bundleId, next.nextPageUrl, previousPageUrl)
            }
            val clusterNext = bundle.clusters.firstNotNullOfOrNull { cluster ->
                cluster.next?.takeIf { it.nextPageUrl.isNotBlank() }
            }
            if (clusterNext != null) {
                return encodeSearchToken(
                    originKind,
                    clusterNext.clusterId,
                    clusterNext.nextPageUrl,
                    previousPageUrl
                )
            }
            return null
        }

        internal fun decodeHtmlText(raw: String?): String =
            if (raw.isNullOrEmpty()) "" else StoreTextSanitizer.sanitizeMultiLine(raw)
        /**
         * Pure-HTML pricing parser isolated from `"Similar Apps"` (`ds:8`) and IAP ranges
         * (`"$0.99 - $99.99 per item"`). Exposed internally for deterministic JVM unit tests.
         */
        internal fun parsePricingFromHtml(html: String, packageName: String = ""): WebPricing {
            if (html.isBlank()) return WebPricing()
            val trailerUrl = parseTrailerUrlFromHtml(html)
            val size = parseSizeFromHtml(html)

            val jsonLdRaw = JSON_LD_REGEX.find(html)?.value.orEmpty()
            val jsonLdZero = JSON_LD_FREE_REGEX.containsMatchIn(jsonLdRaw)

            val rawPrimary = extractPrimaryAppBlock(html, packageName)
            if (rawPrimary.isBlank()) {
                return if (jsonLdZero) {
                    WebPricing(size, "Free", null, false, trailerUrl = trailerUrl)
                } else {
                    WebPricing(size, trailerUrl = trailerUrl)
                }
            }

            val primary = rawPrimary
                .replace("\\\"", "\"")
                .replace("\\u003c", "<")
                .replace("\\u003e", ">")
                .replace(IAP_RANGE_REGEX, "")

            val buyRegion = BUY_OFFER_BLOCK_REGEX.find(primary)?.groupValues?.getOrNull(1).orEmpty()
            val searchScope = buyRegion.ifBlank { primary }

            val saleGroup = SALE_PRICE_GROUP_REGEX.find(searchScope)
            val saleTuples = if (saleGroup != null) {
                OFFER_TUPLE_REGEX.findAll(saleGroup.value)
                    .map { m ->
                        PriceTuple(
                            micros = m.groupValues[1].toLongOrNull() ?: 0L,
                            currencyCode = m.groupValues[2].trim().uppercase(Locale.US),
                            formatted = m.groupValues[3]
                        )
                    }
                    .distinctBy { it.micros to it.formatted }
                    .toList()
            } else {
                emptyList()
            }
            if (saleTuples.size >= 2) {
                val minOffer = saleTuples.minByOrNull { it.micros }
                val maxOffer = saleTuples.maxByOrNull { it.micros }
                if (minOffer != null && maxOffer != null && maxOffer.micros > minOffer.micros && maxOffer.micros > 0L) {
                    val code = (minOffer.currencyCode.takeIf { it.length == 3 }
                        ?: maxOffer.currencyCode.takeIf { it.length == 3 })
                    if (minOffer.micros == 0L) {
                        return WebPricing(
                            sizeBytes = size,
                            formattedPrice = "Free",
                            originalPrice = maxOffer.formatted,
                            isFullDiscountFree = true,
                            rawPriceMicros = 0L,
                            rawCurrencyCode = code,
                            rawOriginalPriceMicros = maxOffer.micros,
                            trailerUrl = trailerUrl
                        )
                    }
                    return WebPricing(
                        sizeBytes = size,
                        formattedPrice = minOffer.formatted,
                        originalPrice = maxOffer.formatted,
                        isFullDiscountFree = false,
                        rawPriceMicros = minOffer.micros,
                        rawCurrencyCode = code,
                        rawOriginalPriceMicros = maxOffer.micros,
                        trailerUrl = trailerUrl
                    )
                }
            }

            val singleTuples = OFFER_TUPLE_REGEX.findAll(searchScope)
                .map { m ->
                    PriceTuple(
                        micros = m.groupValues[1].toLongOrNull() ?: 0L,
                        currencyCode = m.groupValues[2].trim().uppercase(Locale.US),
                        formatted = m.groupValues[3]
                    )
                }
                .toList()
            val zeroOffer = singleTuples.any { it.micros == 0L } || jsonLdZero
            val paidOffer = singleTuples.firstOrNull { it.micros > 0L && it.formatted.isNotBlank() }

            return when {
                zeroOffer && paidOffer == null -> WebPricing(size, "Free", null, false, trailerUrl = trailerUrl)
                paidOffer != null && !jsonLdZero -> WebPricing(
                    sizeBytes = size,
                    formattedPrice = paidOffer.formatted,
                    originalPrice = null,
                    isFullDiscountFree = false,
                    rawPriceMicros = paidOffer.micros,
                    rawCurrencyCode = paidOffer.currencyCode.takeIf { it.length == 3 },
                    trailerUrl = trailerUrl
                )
                zeroOffer -> WebPricing(size, "Free", null, false, trailerUrl = trailerUrl)
                else -> WebPricing(size, trailerUrl = trailerUrl)
            }
        }

        private fun extractPrimaryAppBlock(html: String, packageName: String): String {
            val blocks = AF_INIT_BLOCK_REGEX.findAll(html).toList()
            blocks.firstOrNull { match ->
                val key = match.groupValues[1]
                key == "ds:5" && !match.groupValues[2].contains("similar_apps", ignoreCase = true)
            }?.let { return it.groupValues[2] }

            if (packageName.isNotBlank()) {
                blocks.firstOrNull { match ->
                    val body = match.groupValues[2]
                    body.contains(packageName, ignoreCase = true) &&
                        body.contains("\"Buy\"", ignoreCase = false) &&
                        !body.contains("similar_apps", ignoreCase = true)
                }?.let { return it.groupValues[2] }
            }
            return ""
        }

        internal fun parseSizeFromHtml(html: String): Long {
            if (html.isBlank()) return 0L
            val normalized = html
                .replace("\\\"", "\"")
                .replace("\\u003c", "<")
                .replace("\\u003e", ">")
                .replace("\\n", " ")
            val patterns = listOf(
                Regex("\"[Ss]ize\"\\s*,\\s*\"\\s*([0-9]+(?:\\.[0-9]+)?)\\s*(B|KB|MB|GB)\\s*\""),
                Regex("\"[Ss]ize\"\\s*:\\s*\"\\s*([0-9]+(?:\\.[0-9]+)?)\\s*(B|KB|MB|GB)\\s*\""),
                Regex("(?i)size[^0-9]{0,40}([0-9]+(?:\\.[0-9]+)?)\\s*(GB|MB|KB|B)\\b")
            )
            for (pattern in patterns) {
                val match = pattern.find(normalized) ?: continue
                val value = match.groupValues[1].toDoubleOrNull() ?: continue
                val multiplier = when (match.groupValues[2].uppercase(Locale.US)) {
                    "GB" -> 1024.0 * 1024.0 * 1024.0
                    "MB" -> 1024.0 * 1024.0
                    "KB" -> 1024.0
                    else -> 1.0
                }
                val bytes = (value * multiplier).toLong()
                if (bytes > 0L) return bytes
            }
            return 0L
        }

        private val COUNT_LABEL_REGEX = Regex("^([0-9]+(?:\\.[0-9]+)?)([KMB]?)", RegexOption.IGNORE_CASE)
        private val AF_INIT_BLOCK_REGEX = Regex("""AF_initDataCallback\(\{key:\s*'([^']+)'([\s\S]*?)\}\);""")
        private val JSON_LD_REGEX = Regex(
            """<script[^>]+type="application/ld\+json"[^>]*>[\s\S]*?</script>""",
            RegexOption.IGNORE_CASE
        )
        private val JSON_LD_FREE_REGEX = Regex(
            """"@type"\s*:\s*"Offer"[^}]*"price"\s*:\s*"0(?:\.0+)?"\s*,""",
            RegexOption.IGNORE_CASE
        )
        private val IAP_RANGE_REGEX = Regex(""""[^"]*per item"""", RegexOption.IGNORE_CASE)
        /** One Play price tuple in embedded JSON: `[micros,"CUR","formatted"]` (including `0`). */
        private val OFFER_TUPLE_REGEX = Regex("""\[([0-9]+),"([A-Z]{3})","([^"]*)"\]""")
        /** Extracts the primary offer array immediately paired with `["Buy"]` inside `ds:5`. */
        private val BUY_OFFER_BLOCK_REGEX = Regex(
            """\[\[\[\[\[null,(\[[\s\S]{5,260}?\]),null,\[null,"Buy"\]"""
        )
        /** Two or more price tuples in a single bracket group — the genuine sale+full case. */
        private val SALE_PRICE_GROUP_REGEX = Regex(
            """\[(\[[0-9]+,"[A-Z]{3}","[^"]*"\](?:,(?:null,)?\[[0-9]+,"[A-Z]{3}","[^"]*"\])+)\]"""
        )
        private val DATA_TRAILER_URL_REGEX = Regex(
            """data-trailer-url\s*=\s*"([^"]+)"""",
            RegexOption.IGNORE_CASE
        )
        private val YT_MOVIE_REGEX = Regex(
            """yt(?::|%3A)movie(?::|%3A)([A-Za-z0-9_-]{6,20})""",
            RegexOption.IGNORE_CASE
        )
        val BR_TAG_REGEX = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
        val SIMPLE_TAG_REGEX = Regex("</?[A-Za-z][A-Za-z0-9]*(?:\\s[^<>]*)?/?>")
        val NUMERIC_ENTITY_REGEX = Regex("&#(x[0-9a-fA-F]+|[0-9]+);")
        // `&amp;` is intentionally last — see decodeHtml's KDoc.
        val NAMED_ENTITIES = listOf(
            "&lt;" to "<",
            "&gt;" to ">",
            "&quot;" to "\"",
            "&apos;" to "'",
            "&nbsp;" to " ",
            "&hellip;" to "…",
            "&mdash;" to "—",
            "&ndash;" to "–",
            "&rsquo;" to "’",
            "&lsquo;" to "‘",
            "&rdquo;" to "”",
            "&ldquo;" to "“",
            "&bull;" to "•",
            "&trade;" to "™",
            "&reg;" to "®",
            "&copy;" to "©",
            "&times;" to "×",
            "&divide;" to "÷",
            "&amp;" to "&"
        )
    }

    private fun mapFile(file: AppFile, versionCode: Long, cookieHeader: String?): FileData? {
        if (file.type != AppFile.Type.BASE && file.type != AppFile.Type.SPLIT) return null
        if (file.url.isBlank()) return null
        val isSplit = file.type == AppFile.Type.SPLIT
        return FileData(
            name = file.name.ifBlank { "base.apk" },
            url = file.url,
            sizeBytes = file.size,
            versionCode = versionCode,
            sha1 = file.sha1,
            sha256 = file.sha256,
            isSplit = isSplit,
            splitName = if (isSplit) file.name.removeSuffix(".apk") else null,
            downloadCookie = cookieHeader
        )
    }

    private fun parseContentType(value: String): ContentType? = when {
        value.equals(ContentType.APPLICATION.value, ignoreCase = true) -> ContentType.APPLICATION
        value.equals(ContentType.GAME.value, ignoreCase = true) -> ContentType.GAME
        value.equals(ContentType.FAMILY.value, ignoreCase = true) -> ContentType.FAMILY
        else -> null
    }

    /** `updatedOn` is a human string in web payloads; parse the real formats, else 0. */
    private fun parseUpdatedOn(value: String?): Long {
        if (value.isNullOrBlank()) return 0L
        runCatching { Instant.parse(value).toEpochMilli() }
            .getOrNull()
            ?.let { return it }
        val humanFormat = runCatching {
            DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)
        }.getOrNull() ?: return 0L
        return runCatching {
            LocalDate.parse(value, humanFormat)
                .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }.getOrDefault(0L)
    }
}
