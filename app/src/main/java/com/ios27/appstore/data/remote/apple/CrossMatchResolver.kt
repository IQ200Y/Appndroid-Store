package com.ios27.appstore.data.remote.apple

import android.content.Context
import android.util.Log
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.cleanDisplayName
import com.ios27.appstore.data.model.isNonGameAppEligible
import com.ios27.appstore.data.model.showcasePopularityScore
import com.ios27.appstore.data.model.upgradePlayImageUrl
import com.ios27.appstore.data.remote.NetworkModule
import com.ios27.appstore.data.settings.AppLanguageManager
import com.ios27.appstore.data.settings.RegionManager
import kotlinx.coroutines.CompletableDeferred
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
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

data class PlayAppSummary(
    val packageName: String,
    val name: String,
    val developer: String,
    val iconUrl: String,
    val category: String = "Apps",
    val rating: Float = 4.5f,
    val shortDescription: String = "",
    val isGame: Boolean = false,
    val downloadCount: Long = 0L,
    val ratingCount: Long = 0L,
    val chartRank: Int = 0,
    val isFree: Boolean = true,
    val formattedPrice: String? = null,
    val offersIap: Boolean? = null
) {
    fun toAppInfo(): AppInfo = AppInfo(
        packageName = packageName,
        name = name,
        developer = developer,
        iconUrl = iconUrl.takeIf { it.isNotBlank() }?.let { upgradePlayImageUrl(it, 256) },
        summary = shortDescription,
        description = shortDescription,
        rating = rating,
        ratingCount = ratingCount,
        category = category,
        ageRating = "4+",
        chartRank = chartRank,
        source = "play",
        downloadCount = downloadCount,
        hasRealRatings = ratingCount > 0L || rating > 0f,
        isFree = isFree,
        formattedPrice = formattedPrice,
        offersIap = offersIap
    )

    fun toJson(): JsonObject = JsonObject().apply {
        addProperty("packageName", packageName)
        addProperty("name", name)
        addProperty("developer", developer)
        addProperty("iconUrl", iconUrl)
        addProperty("category", category)
        addProperty("rating", rating)
        addProperty("shortDescription", shortDescription)
        addProperty("isGame", isGame)
        addProperty("downloadCount", downloadCount)
        addProperty("ratingCount", ratingCount)
        addProperty("chartRank", chartRank)
        addProperty("isFree", isFree)
        if (formattedPrice != null) addProperty("formattedPrice", formattedPrice)
        if (offersIap != null) addProperty("offersIap", offersIap)
    }

    companion object {
        fun fromJson(s: JsonObject): PlayAppSummary? {
            val sPkg = s.get("packageName")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
            val sName = s.get("name")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
            val sIcon = s.get("iconUrl")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
            if (sPkg.isBlank() || sName.isBlank() || sIcon.isBlank()) return null
            return PlayAppSummary(
                packageName = sPkg,
                name = sName,
                developer = s.get("developer")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
                iconUrl = upgradePlayImageUrl(sIcon, 256),
                category = s.get("category")?.takeIf { it.isJsonPrimitive }?.asString ?: "Apps",
                rating = s.get("rating")?.takeIf { it.isJsonPrimitive }?.asFloat ?: 4.5f,
                shortDescription = s.get("shortDescription")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
                isGame = s.get("isGame")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false,
                downloadCount = s.get("downloadCount")?.takeIf { it.isJsonPrimitive }?.asLong ?: 0L,
                ratingCount = s.get("ratingCount")?.takeIf { it.isJsonPrimitive }?.asLong ?: 0L,
                chartRank = s.get("chartRank")?.takeIf { it.isJsonPrimitive }?.asInt ?: 0,
                isFree = s.get("isFree")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: true,
                formattedPrice = s.get("formattedPrice")?.takeIf { it.isJsonPrimitive }?.asString,
                offersIap = s.get("offersIap")?.takeIf { it.isJsonPrimitive }?.asBoolean
            )
        }

        fun fromAppInfo(app: AppInfo): PlayAppSummary = PlayAppSummary(
            packageName = app.packageName,
            name = app.name,
            developer = app.developer,
            iconUrl = app.iconUrl?.takeIf { it.isNotBlank() }?.let { upgradePlayImageUrl(it, 256) }.orEmpty(),
            category = app.category.ifBlank { "Apps" },
            rating = if (app.rating > 0f) app.rating else 4.5f,
            shortDescription = app.summary.ifBlank { app.description },
            isGame = app.category.contains("game", ignoreCase = true),
            downloadCount = app.downloadCount,
            ratingCount = app.ratingCount,
            chartRank = app.chartRank,
            isFree = app.isFree,
            formattedPrice = app.formattedPrice,
            offersIap = app.offersIap
        )
    }
}

data class MatchedAppleHero(
    val apple: AppleEditorialHeroItem,
    val playApp: AppInfo
)

data class MatchedAppleEvent(
    val apple: AppleEditorialEventItem,
    val playApp: AppInfo
)

data class MatchedAppleEditorial(
    val heroes: List<MatchedAppleHero> = emptyList(),
    val events: List<MatchedAppleEvent> = emptyList()
)

/**
 * Cross-matches Apple App Store editorial items against real Google Play Android
 * packages with strict title, developer, bundle-brand, clone-rejection, and
 * Apple-first-party verification gates.
 *
 * Results (including [PlayAppSummary] metadata and `__MISS__` sentinels) are cached on
 * disk and in memory for 7 days (`apple_play_crossmatch_v3.json`) for `0ms` cold resolution
 * with zero network calls, while uncached items execute in parallel (concurrency = 6,
 * 4s per-item timeout).
 */
class CrossMatchResolver internal constructor(
    private val cacheDir: File,
    private val nowMs: () -> Long = { System.currentTimeMillis() }
) {
    constructor(context: Context) : this(context.applicationContext.cacheDir)

    private data class CacheEntry(
        val packageName: String,
        val cachedAtMs: Long,
        val summary: PlayAppSummary? = null
    )

    private val cacheFile: File get() = File(cacheDir, CACHE_FILE_NAME)
    private val cacheMutex = Mutex()
    private val memoryCache = ConcurrentHashMap<String, CacheEntry>()

    @Volatile
    private var cacheLoaded = false

    @Volatile
    private var loadedLocaleContext: String = ""

    private fun currentLocaleContext(): String =
        "${RegionManager.effectiveCountryCode()}:${AppLanguageManager.effectiveLanguageKey()}"

    suspend fun resolveAll(
        feed: AppleEditorialFeed,
        existingPool: List<AppInfo>,
        searchPlay: suspend (String) -> List<AppInfo>,
        lookupPackage: suspend (String) -> AppInfo?,
        maxHeroes: Int = 24,
        maxEvents: Int = 24,
        batchLookupPackages: (suspend (List<String>) -> Map<String, AppInfo>)? = null
    ): MatchedAppleEditorial = withContext(Dispatchers.IO) {
        if (feed.heroes.isEmpty() && feed.events.isEmpty()) {
            return@withContext MatchedAppleEditorial()
        }

        ensureCacheLoaded()

        val eligiblePool = existingPool
            .asSequence()
            .filter { isNonGameAppEligible(it) }
            .distinctBy { it.packageName }
            .toList()
        val eligiblePoolByPkg = ConcurrentHashMap<String, AppInfo>(eligiblePool.size.coerceAtLeast(16)).apply {
            eligiblePool.forEach { put(it.packageName, it) }
        }

        val netSemaphore = Semaphore(MAX_CONCURRENT_SEARCHES)
        val inFlight = ConcurrentHashMap<String, CompletableDeferred<AppInfo?>>()
        val cacheMutated = AtomicBoolean(false)

        fun putVerifiedCacheEntry(
            cacheKey: String,
            titleKey: String,
            app: AppInfo,
            timestampMs: Long
        ) {
            val summary = PlayAppSummary.fromAppInfo(app)
            val entry = CacheEntry(app.packageName, timestampMs, summary)
            memoryCache[cacheKey] = entry
            if (titleKey.isNotEmpty()) {
                memoryCache[titleKey] = entry
            }
            cacheMutated.set(true)
        }

        // Fast pre-batch phase: refresh all cached positive packageNames whose summary is null in ONE RPC (chunks of 25).
        if (batchLookupPackages != null) {
            val nowBatch = nowMs()
            val pkgsToBatch = LinkedHashSet<String>()
            fun collectCachedPkg(appName: String, developerName: String) {
                val ck = buildCacheKey(appName, developerName)
                val tk = normalizeTitleKey(appName)
                val entry = memoryCache[ck]?.takeIf { isCacheFresh(it.cachedAtMs, nowBatch, it.packageName == MISS_SENTINEL) }
                    ?: tk.takeIf { it.isNotEmpty() }?.let { memoryCache[it] }
                        ?.takeIf { it.packageName != MISS_SENTINEL && isCacheFresh(it.cachedAtMs, nowBatch, false) }
                if (entry != null && entry.packageName != MISS_SENTINEL && entry.summary == null && !eligiblePoolByPkg.containsKey(entry.packageName)) {
                    pkgsToBatch += entry.packageName
                }
            }
            feed.heroes.forEach { collectCachedPkg(it.appName, it.developerName) }
            feed.events.forEach { collectCachedPkg(it.appName, it.developerName) }
            if (pkgsToBatch.isNotEmpty()) {
                val fetched = HashMap<String, AppInfo>(pkgsToBatch.size)
                for (chunk in pkgsToBatch.chunked(25)) {
                    val res = withTimeoutOrNull(8_000L) {
                        runCatching { batchLookupPackages(chunk) }.getOrNull()
                    }
                    if (res != null) fetched.putAll(res)
                }
                if (fetched.isNotEmpty()) {
                    val ts = nowMs()
                    for ((pkg, app) in fetched) {
                        if (isNonGameAppEligible(app)) {
                            eligiblePoolByPkg[pkg] = app
                        }
                    }
                    fun hydrateEntry(appName: String, developerName: String) {
                        val ck = buildCacheKey(appName, developerName)
                        val tk = normalizeTitleKey(appName)
                        val existing = memoryCache[ck] ?: tk.takeIf { it.isNotEmpty() }?.let { memoryCache[it] }
                        val pkg = existing?.packageName ?: return
                        val freshApp = fetched[pkg] ?: return
                        if (isNonGameAppEligible(freshApp)) {
                            putVerifiedCacheEntry(ck, tk, freshApp, ts)
                        }
                    }
                    feed.heroes.forEach { hydrateEntry(it.appName, it.developerName) }
                    feed.events.forEach { hydrateEntry(it.appName, it.developerName) }
                }
            }
        }

        suspend fun resolveItem(
            appName: String,
            developerName: String,
            iosBundleId: String
        ): AppInfo? {
            val cacheKey = buildCacheKey(appName, developerName)
            val titleKey = normalizeTitleKey(appName)
            val existingDeferred = inFlight[cacheKey]
            if (existingDeferred != null) {
                return existingDeferred.await()
            }
            val newDeferred = CompletableDeferred<AppInfo?>()
            val raced = inFlight.putIfAbsent(cacheKey, newDeferred)
            if (raced != null) {
                return raced.await()
            }

            try {
                // 1. 0ms local pool match
                findBestMatch(appName, developerName, iosBundleId, eligiblePool)?.let { poolMatch ->
                    val current = nowMs()
                    val prev = memoryCache[cacheKey]
                    if (prev == null || prev.packageName != poolMatch.packageName || prev.summary == null) {
                        putVerifiedCacheEntry(cacheKey, titleKey, poolMatch, current)
                    }
                    newDeferred.complete(poolMatch)
                    return poolMatch
                }

                // 2. 7-day memory/disk cache lookup (0ms from PlayAppSummary with zero network calls)
                val current = nowMs()
                val cached = memoryCache[cacheKey]?.takeIf {
                    isCacheFresh(it.cachedAtMs, current, isMiss = it.packageName == MISS_SENTINEL)
                } ?: titleKey.takeIf { it.isNotEmpty() }
                    ?.let { memoryCache[it] }
                    ?.takeIf { it.packageName != MISS_SENTINEL && isCacheFresh(it.cachedAtMs, current, isMiss = false) }

                if (cached != null) {
                    if (cached.packageName == MISS_SENTINEL) {
                        newDeferred.complete(null)
                        return null
                    }
                    eligiblePoolByPkg[cached.packageName]
                        ?.takeIf { isVerifiedAndroidMatchOrBrand(appName, developerName, iosBundleId, it) }
                        ?.let { fromPool ->
                            if (cached.summary == null) {
                                putVerifiedCacheEntry(cacheKey, titleKey, fromPool, current)
                            }
                            newDeferred.complete(fromPool)
                            return fromPool
                        }

                    cached.summary
                        ?.takeIf { it.iconUrl.isNotBlank() && !it.isGame }
                        ?.toAppInfo()
                        ?.takeIf { isVerifiedAndroidMatchOrBrand(appName, developerName, iosBundleId, it) }
                        ?.let { fromDiskSummary ->
                            newDeferred.complete(fromDiskSummary)
                            return fromDiskSummary
                        }

                    // Legacy entry without summary: single timed lookupPackage fallback.
                    val lookedUp = netSemaphore.withPermit {
                        withTimeoutOrNull(PER_ITEM_TIMEOUT_MS) {
                            runCatching { lookupPackage(cached.packageName) }.getOrNull()
                        }
                    }
                    if (lookedUp != null && isVerifiedAndroidMatchOrBrand(appName, developerName, iosBundleId, lookedUp)) {
                        putVerifiedCacheEntry(cacheKey, titleKey, lookedUp, nowMs())
                        newDeferred.complete(lookedUp)
                        return lookedUp
                    }
                    if (lookedUp == null) {
                        newDeferred.complete(null)
                        return null
                    }
                }

                // 3. Parallel bounded live Google Play search with 4s active execution timeout
                val shortTitle = cleanDisplayName(appName).ifBlank { appName.trim() }
                val queries = buildSearchQueries(shortTitle, developerName, trailingBrandSegment(appName))

                var resolved: AppInfo? = null
                var anyNetworkSuccess = false

                netSemaphore.withPermit {
                    withTimeoutOrNull(PER_ITEM_TIMEOUT_MS) {
                        for (query in queries) {
                            val searchRes = runCatching { searchPlay(query) }
                            if (searchRes.isSuccess) {
                                anyNetworkSuccess = true
                            }
                            val candidates = searchRes.getOrDefault(emptyList())
                            if (candidates.isEmpty()) continue

                            val direct = findBestMatch(appName, developerName, iosBundleId, candidates)
                            if (direct != null) {
                                resolved = if (!direct.iconUrl.isNullOrBlank()) {
                                    direct
                                } else {
                                    enrichIfLightweightSearchCard(
                                        candidate = direct,
                                        appleTitle = appName,
                                        appleDeveloper = developerName,
                                        iosBundleId = iosBundleId,
                                        lookupPackage = lookupPackage
                                    ) ?: direct
                                }
                                break
                            }

                            // Search summary cards sometimes omit developerName/installs until details are fetched.
                            val fallbackVerified = probeIncompleteTitleCandidates(
                                candidates = candidates,
                                appleTitle = appName,
                                appleDeveloper = developerName,
                                iosBundleId = iosBundleId,
                                lookupPackage = lookupPackage
                            )
                            if (fallbackVerified != null) {
                                resolved = fallbackVerified
                                break
                            }
                        }
                    }
                }

                val finishedAtMs = nowMs()
                val matched = resolved
                if (matched != null) {
                    putVerifiedCacheEntry(cacheKey, titleKey, matched, finishedAtMs)
                } else if (anyNetworkSuccess) {
                    memoryCache[cacheKey] = CacheEntry(MISS_SENTINEL, finishedAtMs, null)
                    cacheMutated.set(true)
                }

                newDeferred.complete(matched)
                return matched
            } catch (t: Throwable) {
                newDeferred.complete(null)
                return null
            }
        }

        // Resolve all Heroes and Events concurrently on Dispatchers.IO (bounded by Semaphore(6)).
        val heroTarget = maxHeroes.coerceAtLeast(0)
        val eventTarget = maxEvents.coerceAtLeast(0)
        val (rawHeroMatches, rawEventMatches) = coroutineScope {
            val heroJobs = if (heroTarget > 0) {
                feed.heroes.map { hero ->
                    async(Dispatchers.IO) {
                        resolveItem(hero.appName, hero.developerName, hero.iosBundleId)
                            ?.let { MatchedAppleHero(hero, it) }
                    }
                }
            } else {
                emptyList()
            }
            val eventJobs = if (eventTarget > 0) {
                feed.events.map { event ->
                    async(Dispatchers.IO) {
                        resolveItem(event.appName, event.developerName, event.iosBundleId)
                            ?.let { MatchedAppleEvent(event, it) }
                    }
                }
            } else {
                emptyList()
            }
            heroJobs.awaitAll() to eventJobs.awaitAll()
        }

        val matchedHeroes = ArrayList<MatchedAppleHero>(heroTarget.coerceAtMost(rawHeroMatches.size))
        val seenHeroPkgs = HashSet<String>()
        for (match in rawHeroMatches) {
            if (match != null && matchedHeroes.size < heroTarget && seenHeroPkgs.add(match.playApp.packageName)) {
                matchedHeroes += match
            }
        }

        // If the same app has multiple events (e.g. Adobe Lightroom), upgrade to "HAPPENING NOW".
        val matchedEvents = ArrayList<MatchedAppleEvent>(eventTarget.coerceAtMost(rawEventMatches.size))
        val eventIndexByPkg = HashMap<String, Int>()
        for (match in rawEventMatches) {
            if (match == null) continue
            val pkg = match.playApp.packageName
            val existingIdx = eventIndexByPkg[pkg]
            if (existingIdx == null) {
                if (matchedEvents.size < eventTarget) {
                    eventIndexByPkg[pkg] = matchedEvents.size
                    matchedEvents += match
                }
            } else {
                val existingIsHappening = matchedEvents[existingIdx].apple.statusEyebrow
                    .contains("HAPPENING", ignoreCase = true)
                val incomingIsHappening = match.apple.statusEyebrow
                    .contains("HAPPENING", ignoreCase = true)
                if (!existingIsHappening && incomingIsHappening) {
                    matchedEvents[existingIdx] = match
                }
            }
        }

        if (cacheMutated.get()) {
            persistCache()
        }

        runCatching {
            Log.d(
                TAG,
                "Matched Apple editorial: ${matchedHeroes.size}/${feed.heroes.size} heroes " +
                    "[${matchedHeroes.joinToString { it.playApp.packageName }}], " +
                    "${matchedEvents.size}/${feed.events.size} events " +
                    "[${matchedEvents.joinToString { it.playApp.packageName }}]"
            )
        }

        MatchedAppleEditorial(
            heroes = matchedHeroes,
            events = matchedEvents
        )
    }

    /** Clears both in-memory and on-disk 24h cross-match caches. */
    fun invalidateCache() {
        memoryCache.clear()
        loadedLocaleContext = ""
        cacheLoaded = false
        runCatching {
            if (cacheFile.exists()) cacheFile.delete()
        }
    }

    /**
     * Drops cached Play metadata summaries and negative misses while keeping verified
     * Apple -> Android `packageName` mappings intact so account/region switches refresh
     * prices and localized titles via a single `bulkDetails` batch instead of re-searching.
     */
    fun invalidateSummariesKeepPackages() {
        val keys = memoryCache.keys.toList()
        for (key in keys) {
            val entry = memoryCache[key] ?: continue
            if (entry.packageName == MISS_SENTINEL) {
                memoryCache.remove(key)
            } else if (entry.summary != null) {
                memoryCache[key] = entry.copy(summary = null)
            }
        }
        loadedLocaleContext = currentLocaleContext()
    }

    private suspend fun enrichIfLightweightSearchCard(
        candidate: AppInfo,
        appleTitle: String,
        appleDeveloper: String,
        iosBundleId: String,
        lookupPackage: suspend (String) -> AppInfo?
    ): AppInfo? {
        if (!candidate.iconUrl.isNullOrBlank() &&
            candidate.category.isNotBlank() &&
            candidate.developer.isNotBlank()
        ) {
            return candidate
        }
        val enriched = runCatching { lookupPackage(candidate.packageName) }.getOrNull()
            ?: return candidate
        return if (isVerifiedAndroidMatch(appleTitle, appleDeveloper, iosBundleId, enriched)) {
            enriched
        } else {
            null
        }
    }

    private suspend fun probeIncompleteTitleCandidates(
        candidates: List<AppInfo>,
        appleTitle: String,
        appleDeveloper: String,
        iosBundleId: String,
        lookupPackage: suspend (String) -> AppInfo?
    ): AppInfo? {
        val incomplete = candidates
            .asSequence()
            .filter { c ->
                isNonGameAppEligible(c) &&
                    (c.developer.isBlank() || (c.downloadCount == 0L && c.ratingCount == 0L && c.chartRank !in 1..40)) &&
                    !isRejectedCloneOrVariant(appleTitle, c) &&
                    passesTitleMatchGate(appleTitle, appleDeveloper, c)
            }
            .take(2)
            .toList()
        if (incomplete.isEmpty()) return null

        val enrichedList = coroutineScope {
            incomplete.map { c ->
                async {
                    runCatching { lookupPackage(c.packageName) }.getOrNull()
                }
            }.awaitAll().filterNotNull()
        }
        return findBestMatch(appleTitle, appleDeveloper, iosBundleId, enrichedList)
    }

    private suspend fun ensureCacheLoaded() {
        val targetCtx = currentLocaleContext()
        if (cacheLoaded && loadedLocaleContext.equals(targetCtx, ignoreCase = true)) return
        cacheMutex.withLock {
            if (cacheLoaded && loadedLocaleContext.equals(targetCtx, ignoreCase = true)) return
            if (loadedLocaleContext.isNotEmpty() && !loadedLocaleContext.equals(targetCtx, ignoreCase = true)) {
                invalidateSummariesKeepPackages()
            }
            val currentMs = nowMs()
            runCatching {
                for (legacyName in LEGACY_CACHE_FILE_NAMES) {
                    val legacyFile = File(cacheDir, legacyName)
                    if (legacyFile.exists()) legacyFile.delete()
                }
                val file = cacheFile
                if (file.exists() && file.isFile) {
                    val raw = file.readText(Charsets.UTF_8)
                    val root = JsonParser.parseString(raw).asJsonObject
                    val storedCtx = root.get(META_LOCALE_KEY)
                        ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
                        ?.asString
                        .orEmpty()
                    val sameLocale = storedCtx.equals(targetCtx, ignoreCase = true)
                    for ((key, value) in root.entrySet()) {
                        if (!value.isJsonObject) continue
                        val obj = value.asJsonObject
                        val pkg = obj.get("packageName")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                        val ts = obj.get("cachedAtMs")?.takeIf { it.isJsonPrimitive }?.asLong ?: 0L
                        val isMiss = pkg == MISS_SENTINEL
                        if (pkg.isBlank() || !isCacheFresh(ts, currentMs, isMiss)) continue
                        if (!sameLocale) {
                            if (!isMiss) {
                                memoryCache.putIfAbsent(key, CacheEntry(pkg, ts, null))
                            }
                        } else {
                            val summary = obj.get("summary")?.takeIf { it.isJsonObject }?.asJsonObject
                                ?.let { PlayAppSummary.fromJson(it) }
                            memoryCache[key] = CacheEntry(pkg, ts, summary)
                        }
                    }
                }
            }
            loadedLocaleContext = targetCtx
            cacheLoaded = true
        }
    }

    private suspend fun persistCache() {
        cacheMutex.withLock {
            val currentMs = nowMs()
            val ctx = loadedLocaleContext.ifBlank { currentLocaleContext() }
            runCatching {
                cacheDir.mkdirs()
                val obj = JsonObject()
                obj.addProperty(META_LOCALE_KEY, ctx)
                for ((key, entry) in memoryCache.entries) {
                    if (!isCacheFresh(entry.cachedAtMs, currentMs, entry.packageName == MISS_SENTINEL)) continue
                    obj.add(key, JsonObject().apply {
                        addProperty("packageName", entry.packageName)
                        addProperty("cachedAtMs", entry.cachedAtMs)
                        entry.summary?.let { s ->
                            add("summary", s.toJson())
                        }
                    })
                }
                val tmp = File(cacheDir, "${CACHE_FILE_NAME}.tmp")
                tmp.writeText(NetworkModule.gson.toJson(obj), Charsets.UTF_8)
                val target = cacheFile
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
            }
        }
    }

    private fun isCacheFresh(cachedAtMs: Long, currentMs: Long, isMiss: Boolean = false): Boolean {
        val ttl = if (isMiss) MISS_TTL_MS else CACHE_TTL_MS
        return cachedAtMs > 0L && currentMs >= cachedAtMs && (currentMs - cachedAtMs) < ttl
    }

    companion object {
        private const val TAG = "AppleEditorial"
        private const val META_LOCALE_KEY = "__localeContext"
        private val LEGACY_CACHE_FILE_NAMES = listOf(
            "apple_play_crossmatch_v1.json",
            "apple_play_crossmatch_v2.json"
        )
        private const val CACHE_FILE_NAME = "apple_play_crossmatch_v3.json"
        const val CACHE_TTL_MS = 7L * 24L * 60L * 60L * 1000L
        const val MISS_TTL_MS = 6L * 60L * 60L * 1000L
        const val MISS_SENTINEL = "__MISS__"
        private const val MAX_CONCURRENT_SEARCHES = 6
        private const val PER_ITEM_TIMEOUT_MS = 4_000L

        private val GENERIC_CORPORATE_TOKENS = setOf(
            "inc", "llc", "ltd", "limited", "corp", "corporation", "co", "company",
            "gmbh", "ag", "sa", "sas", "sarl", "bv", "nv", "ab", "oy", "as", "kg",
            "plc", "pty", "pte", "pvt", "srl", "spa", "kk", "bhd", "sdn", "oyj", "aps",
            "holdings", "holding", "group", "international", "global", "labs", "lab",
            "studios", "studio", "technologies", "technology", "tech", "software",
            "solutions", "systems", "interactive", "entertainment", "media", "digital",
            "mobile", "apps", "app", "ventures", "venture", "networks", "network",
            "services", "service", "official", "the", "and", "of", "for",
            "android", "ios", "us", "usa", "uk", "eu", "europe", "americas"
        )

        private val GENERIC_BUNDLE_SEGMENTS = setOf(
            "com", "org", "net", "edu", "gov", "io", "app", "apps", "ios", "iphone",
            "ipad", "android", "mobile", "universal", "client", "free", "lite", "pro",
            "paid", "global", "main", "store", "official", "release", "prod", "phone"
        )

        private val GENERIC_TITLE_DESCRIPTORS = setOf(
            "app", "apps", "the", "and", "for", "with", "your", "new", "ai", "pro",
            "plus", "free", "mobile", "hd", "photo", "video", "editor", "dating",
            "live", "streaming", "stream", "workout", "tracker", "learn", "languages",
            "marketplace", "games", "scores", "watch", "read", "shop", "create",
            "anything", "draw", "paint", "pdf", "talk", "play", "hang", "out",
            "match", "date", "run", "bike", "walk", "pre", "loved", "best"
        )

        private val CLONE_BLOCK_TOKENS = listOf(
            "guide",
            "tips",
            "walkthrough",
            "tutorial",
            "cheats",
            "handbook",
            "downloader",
            "video saver",
            "story saver",
            "status saver",
            "repost",
            "unofficial",
            "fan made",
            "fan-made",
            "replica",
            "wallpaper",
            "wallpapers",
            "ringtone",
            "ringtones",
            "icon pack",
            "prank"
        )

        private val COMPANION_ROLE_SUFFIXES = setOf(
            "studio", "kids", "seller", "merchant", "business", "manager",
            "driver", "courier", "partner", "admin", "console", "creator",
            "lite", "beta"
        )

        private val COMBINING_DIACRITICS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")

        /**
         * Selects the best verified Google Play match from [candidates], or `null`
         * if no candidate clears [isVerifiedAndroidMatch].
         */
        fun findBestMatch(
            appleTitle: String,
            appleDeveloper: String,
            iosBundleId: String = "",
            candidates: List<AppInfo>
        ): AppInfo? {
            if (candidates.isEmpty()) return null
            val trailingBrand = trailingBrandSegment(appleTitle)
            var best: AppInfo? = null
            var bestScore = Double.NEGATIVE_INFINITY
            for (candidate in candidates) {
                val effectiveTitle = when {
                    isVerifiedAndroidMatch(appleTitle, appleDeveloper, iosBundleId, candidate) -> appleTitle
                    trailingBrand != null && isVerifiedAndroidMatch(trailingBrand, appleDeveloper, iosBundleId, candidate) -> trailingBrand
                    else -> continue
                }
                val score = scoreVerifiedCandidate(effectiveTitle, appleDeveloper, iosBundleId, candidate)
                if (best == null || score > bestScore) {
                    best = candidate
                    bestScore = score
                }
            }
            return best
        }

        internal fun isVerifiedAndroidMatchOrBrand(
            appleTitle: String,
            appleDeveloper: String,
            iosBundleId: String = "",
            candidate: AppInfo
        ): Boolean {
            if (isVerifiedAndroidMatch(appleTitle, appleDeveloper, iosBundleId, candidate)) return true
            val trailing = trailingBrandSegment(appleTitle) ?: return false
            return isVerifiedAndroidMatch(trailing, appleDeveloper, iosBundleId, candidate)
        }

        /**
         * Strict verification gate checking:
         * 1. [isNonGameAppEligible]
         * 2. Rejection of guide/tips/downloader/unofficial/wallpaper clones & companion roles
         * 3. Apple-first-party guard (`Apple Music` / `Apple TV` allowed; `Apple News` blocked)
         * 4. Strong normalized title / core-brand match (`>= 0.50` overlap or exact core match)
         * 5. Corroboration via shared non-generic developer token, bundle/developer brand segment
         *    (`len >= 4`), or mainstream exact core brand (`len >= 4` with high downloads/ratings/rank).
         */
        fun isVerifiedAndroidMatch(
            appleTitle: String,
            appleDeveloper: String,
            iosBundleId: String = "",
            candidate: AppInfo
        ): Boolean {
            if (!isNonGameAppEligible(candidate)) return false
            if (isRejectedCloneOrVariant(appleTitle, candidate)) return false

            val isAppleFirstParty = isAppleDeveloper(appleDeveloper)
            if (isAppleFirstParty) {
                val playDevTokens = normalizeDeveloperTokens(candidate.developer)
                if ("apple" !in playDevTokens) return false
            }

            if (!passesTitleMatchGate(appleTitle, appleDeveloper, candidate)) {
                return false
            }

            val appleNorm = normalizeTitle(appleTitle)
            val playNorm = normalizeTitle(candidate.name)
            val appleDevTokens = normalizeDeveloperTokens(appleDeveloper)
            val playDevTokens = normalizeDeveloperTokens(candidate.developer)
            val iosSegments = extractBrandSegments(iosBundleId)
            val playSegments = extractBrandSegments(candidate.packageName)

            val appleFullVocab = normalizePlainWords(appleTitle).toSet() + appleDevTokens + iosSegments
            val playFullVocab = normalizePlainWords(candidate.name).toSet() + playDevTokens + playSegments

            // Reject when Play's developer introduces an unshared non-generic company/product word
            // (e.g. "Hinge Health, Inc." vs "Hinge, Inc.") unless already present in Apple's title/dev/bundle.
            val sharedDevToken = appleDevTokens.intersect(playDevTokens).isNotEmpty() &&
                playDevTokens.all { it in appleFullVocab }

            val bundleOrDevBrandMatch =
                iosSegments.any { seg -> seg in playSegments || seg in playDevTokens } ||
                    appleDevTokens.any { tok -> tok.length >= 4 && tok in playSegments }

            val sameDeveloper = sharedDevToken || bundleOrDevBrandMatch
            // Only strip Play's developer tokens from Play's title when the developer matches Apple's;
            // never strip a foreign brand like "Google" from "Google Flow" when Apple's dev is "Big Duck Games".
            val appleCore = coreBrandTokens(appleNorm, appleDevTokens)
            val playCore = if (sameDeveloper) {
                coreBrandTokens(playNorm, appleDevTokens + playDevTokens)
            } else {
                coreBrandTokens(playNorm, appleDevTokens)
            }

            val exactNormMatch = appleNorm.isNotEmpty() && appleNorm == playNorm
            val exactCoreMatch = appleCore.isNotEmpty() && appleCore == playCore

            if (isAppleFirstParty) {
                // Apple first-party apps require exact core product match (e.g. Music vs News).
                val appleNoApple = appleCore.filterNot { it == "apple" }
                val playNoApple = playCore.filterNot { it == "apple" }
                if (appleNoApple.isEmpty() || playNoApple.isEmpty()) return false
                return appleNoApple == playNoApple
            }

            // Reject candidates whose core title introduces unshared non-generic product words
            // (e.g. "Hinge Health" vs "Hinge Dating App", or "TikTok Notes" vs "TikTok").
            if (!exactNormMatch) {
                if (playCore.any { it !in appleFullVocab }) return false
                if (appleCore.any { it !in playFullVocab }) return false
            }

            val coreJoinedLength = maxOf(
                appleCore.joinToString("").length,
                if (exactNormMatch) appleNorm.replace(" ", "").length else 0
            )
            val mainstreamSignal = candidate.downloadCount >= 1_000_000L ||
                candidate.ratingCount >= 50_000L ||
                candidate.chartRank in 1..40
            val missingDistinguishingSubtitle = !exactNormMatch && run {
                val sepIdx = appleTitle.indexOfAny(charArrayOf(':', '–', '—'))
                if (sepIdx > 0 && sepIdx < appleTitle.lastIndex) {
                    val subTokens = normalizePlainWords(appleTitle.substring(sepIdx + 1))
                        .filter { it !in GENERIC_TITLE_DESCRIPTORS && it.length >= 2 }
                    subTokens.size in 1..3 && subTokens.none { it in playFullVocab }
                } else {
                    false
                }
            }
            val collapsedSingleShortWord = !exactNormMatch &&
                appleCore.size == 1 &&
                coreJoinedLength < 6 &&
                normalizePlainWords(appleTitle).count { it.length >= 2 } >= 2
            val mainstreamExactBrand =
                (exactNormMatch || exactCoreMatch) &&
                    coreJoinedLength >= 4 &&
                    mainstreamSignal &&
                    !missingDistinguishingSubtitle &&
                    !collapsedSingleShortWord

            return sameDeveloper || mainstreamExactBrand
        }

        /**
         * Normalizes an app title by removing SEO subtitles via [cleanDisplayName],
         * normalizing NBSP and diacritics, and keeping lowercase alphanumeric words.
         */
        fun normalizeTitle(rawTitle: String): String {
            val clean = cleanDisplayName(rawTitle.replace('\u00A0', ' '))
            return normalizePlainWords(clean).joinToString(" ")
        }

        /**
         * Extracts non-generic lowercase developer tokens from [rawDeveloper]
         * (dropping corporate suffixes like `Inc.`, `LLC`, `Ltd.`, `Interactive`).
         */
        fun normalizeDeveloperTokens(rawDeveloper: String): Set<String> {
            val words = normalizePlainWords(rawDeveloper)
            if (words.isEmpty()) return emptySet()
            val filtered = words.filterTo(LinkedHashSet()) { word ->
                word !in GENERIC_CORPORATE_TOKENS && word.length >= 2
            }
            if (filtered.isNotEmpty()) return filtered
            // Preserve single-character iconic developer names such as "X Corp." -> "x".
            return words.filterTo(LinkedHashSet()) { it !in GENERIC_CORPORATE_TOKENS }
        }

        private fun passesTitleMatchGate(
            appleTitle: String,
            appleDeveloper: String,
            candidate: AppInfo
        ): Boolean {
            val appleNorm = normalizeTitle(appleTitle)
            val playNorm = normalizeTitle(candidate.name)
            if (appleNorm.isEmpty() || playNorm.isEmpty()) return false
            if (appleNorm == playNorm) return true

            val appleDevTokens = normalizeDeveloperTokens(appleDeveloper)
            val playDevTokens = normalizeDeveloperTokens(candidate.developer)
            val playStripTokens = if (appleDevTokens.intersect(playDevTokens).isNotEmpty()) {
                appleDevTokens + playDevTokens
            } else {
                appleDevTokens
            }
            val appleCore = coreBrandTokens(appleNorm, appleDevTokens)
            val playCore = coreBrandTokens(playNorm, playStripTokens)
            if (appleCore.isEmpty() || playCore.isEmpty()) return false
            if (appleCore == playCore) return true

            val coreOverlap = jaccardOverlap(appleCore, playCore)
            if (coreOverlap >= 0.50) return true

            val appleTokens = appleNorm.split(' ').filter { it.isNotEmpty() }
            val playTokens = playNorm.split(' ').filter { it.isNotEmpty() }
            val wordOverlap = jaccardOverlap(appleTokens, playTokens)
            return wordOverlap >= 0.50 && coreOverlap > 0.0
        }

        private fun isRejectedCloneOrVariant(appleTitle: String, candidate: AppInfo): Boolean {
            val appleLower = stripDiacritics(appleTitle.replace('\u00A0', ' ')).lowercase(Locale.US)
            val playLower = stripDiacritics(candidate.name.replace('\u00A0', ' ')).lowercase(Locale.US)
            val pkgLower = candidate.packageName.lowercase(Locale.US)

            val playWords = normalizePlainWords(candidate.name).toSet()
            val appleWords = normalizePlainWords(appleTitle).toSet()

            for (token in CLONE_BLOCK_TOKENS) {
                if (!appleLower.contains(token) && (playLower.contains(token) || pkgLower.contains(token))) {
                    return true
                }
            }
            // Reject companion-only apps ("YouTube Studio", "YouTube Kids", "TikTok Lite", "Twitch Studio")
            // unless the Apple item itself carries that role suffix.
            for (role in COMPANION_ROLE_SUFFIXES) {
                if (role in playWords && role !in appleWords) {
                    return true
                }
            }
            // Reject "X for <AppName>" third-party utility wrappers when Apple title doesn't use "for".
            if (!appleLower.contains(" for ") && playLower.contains(" for ")) {
                val appleCore = coreBrandTokens(normalizeTitle(appleTitle), emptySet())
                val afterFor = playLower.substringAfter(" for ")
                if (appleCore.any { core -> core.length >= 3 && afterFor.contains(core) }) {
                    return true
                }
            }
            return false
        }

        private fun scoreVerifiedCandidate(
            appleTitle: String,
            appleDeveloper: String,
            iosBundleId: String,
            candidate: AppInfo
        ): Double {
            val appleNorm = normalizeTitle(appleTitle)
            val playNorm = normalizeTitle(candidate.name)
            val appleTokens = appleNorm.split(' ').filter { it.isNotEmpty() }
            val playTokens = playNorm.split(' ').filter { it.isNotEmpty() }
            val appleDevTokens = normalizeDeveloperTokens(appleDeveloper)
            val playDevTokens = normalizeDeveloperTokens(candidate.developer)
            val playStripTokens = if (appleDevTokens.intersect(playDevTokens).isNotEmpty()) {
                appleDevTokens + playDevTokens
            } else {
                appleDevTokens
            }
            val appleCore = coreBrandTokens(appleNorm, appleDevTokens)
            val playCore = coreBrandTokens(playNorm, playStripTokens)

            var score = showcasePopularityScore(candidate)
            if (appleNorm == playNorm) score += 10_000.0
            if (appleCore.isNotEmpty() && appleCore == playCore) score += 5_000.0
            if (normalizePlainWords(appleTitle) == normalizePlainWords(candidate.name)) score += 2_000.0
            if (iosBundleId.isNotBlank() && iosBundleId.equals(candidate.packageName, ignoreCase = true)) {
                score += 3_000.0
            }
            val sharedDev = normalizeDeveloperTokens(appleDeveloper)
                .intersect(normalizeDeveloperTokens(candidate.developer))
            if (sharedDev.isNotEmpty()) score += 1_000.0
            score += jaccardOverlap(appleTokens, playTokens) * 500.0
            return score
        }

        private fun trailingBrandSegment(appName: String): String? {
            val plain = appName.replace('\u00A0', ' ').trim()
            val afterColon = plain.substringAfterLast(':', missingDelimiterValue = "").trim()
            val afterDash = plain.substringAfterLast(" - ", missingDelimiterValue = "").trim()
            val candidate = when {
                afterColon.isNotBlank() && afterColon != plain -> afterColon
                afterDash.isNotBlank() && afterDash != plain -> afterDash
                else -> return null
            }
            val words = normalizePlainWords(candidate)
            if (words.isEmpty() || words.size > 2) return null
            val nonGeneric = words.filter { it !in GENERIC_TITLE_DESCRIPTORS }
            if (nonGeneric.isEmpty()) return null
            if (nonGeneric.joinToString("").length < 4 && !candidate.all { it.isUpperCase() }) {
                return null
            }
            return candidate
        }

        private fun normalizeSearchQuery(raw: String): String =
            raw.replace('\u00A0', ' ')
                .replace("®", "")
                .replace("™", "")
                .replace("©", "")
                .replace(Regex("[:|\\-–—•]+"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()

        private fun buildSearchQueries(
            shortTitle: String,
            developerName: String,
            trailingBrand: String? = null
        ): List<String> {
            val normalizedShort = normalizeSearchQuery(shortTitle).ifBlank { shortTitle.trim() }
            val baseBeforeDelimiter = shortTitle
                .replace("®", "")
                .replace("™", "")
                .replace("©", "")
                .split(Regex("[:|\\-–—]"), limit = 2)
                .firstOrNull()
                ?.replace(Regex("\\s+"), " ")
                ?.trim()
                .orEmpty()
            val queries = ArrayList<String>(5)
            if (normalizedShort.isNotBlank()) queries += normalizedShort
            if (baseBeforeDelimiter.length >= 3 && !baseBeforeDelimiter.equals(normalizedShort, ignoreCase = true)) {
                queries += baseBeforeDelimiter
            }
            val devBrand = extractDisplayDevBrand(developerName)
            if (devBrand != null && devBrand.length >= 3) {
                val targetTitle = baseBeforeDelimiter.takeIf { it.length >= 3 } ?: normalizedShort
                val lowerTitle = targetTitle.lowercase(Locale.US)
                if (!lowerTitle.contains(devBrand.lowercase(Locale.US))) {
                    queries += "$devBrand $targetTitle"
                }
            }
            val cleanTrailing = trailingBrand?.let(::normalizeSearchQuery).orEmpty()
            if (cleanTrailing.isNotBlank() && !cleanTrailing.equals(normalizedShort, ignoreCase = true)) {
                queries += cleanTrailing
                if (devBrand != null && devBrand.length >= 3 && !cleanTrailing.lowercase(Locale.US).contains(devBrand.lowercase(Locale.US))) {
                    queries += "$devBrand $cleanTrailing"
                }
            }
            return queries.distinct()
        }

        private fun extractDisplayDevBrand(developerName: String): String? {
            val firstNormToken = normalizeDeveloperTokens(developerName).firstOrNull() ?: return null
            val rawTokens = developerName
                .replace('\u00A0', ' ')
                .split(Regex("[^A-Za-z0-9+']+"))
                .filter { it.isNotBlank() }
            return rawTokens.firstOrNull { stripDiacritics(it).lowercase(Locale.US) == firstNormToken }
                ?: firstNormToken
        }

        private fun normalizeTitleKey(appName: String): String {
            val normTitle = normalizeTitle(appName)
            return if (normTitle.isNotEmpty()) "title:$normTitle" else ""
        }

        private fun buildCacheKey(appName: String, developerName: String): String {
            val normTitle = normalizeTitle(appName)
            val normDev = normalizeDeveloperTokens(developerName)
                .sorted()
                .joinToString(" ")
                .ifBlank { developerName.replace('\u00A0', ' ').trim().lowercase(Locale.US) }
            return "$normTitle|$normDev"
        }

        private fun isAppleDeveloper(developer: String): Boolean {
            val trimmed = developer.replace('\u00A0', ' ').trim()
            return trimmed.equals("Apple", ignoreCase = true) ||
                trimmed.equals("Apple Inc.", ignoreCase = true) ||
                trimmed.equals("Apple Inc", ignoreCase = true)
        }

        private fun coreBrandTokens(normalizedTitle: String, devTokens: Set<String>): List<String> {
            val words = normalizedTitle.split(' ').filter { it.isNotEmpty() }
            if (words.isEmpty()) return emptyList()
            val stripped = words.filter { word ->
                word !in GENERIC_TITLE_DESCRIPTORS && (word !in devTokens || words.size == 1)
            }
            return if (stripped.isNotEmpty()) stripped else words.filter { it !in GENERIC_TITLE_DESCRIPTORS }.ifEmpty { words }
        }

        private fun extractBrandSegments(bundleOrPkg: String): Set<String> {
            if (bundleOrPkg.isBlank()) return emptySet()
            return bundleOrPkg
                .lowercase(Locale.US)
                .split('.', '-', '_')
                .asSequence()
                .map { it.trim() }
                .filter { it.length >= 4 && it !in GENERIC_BUNDLE_SEGMENTS }
                .toSet()
        }

        private fun jaccardOverlap(a: Collection<String>, b: Collection<String>): Double {
            if (a.isEmpty() || b.isEmpty()) return 0.0
            val setA = a.toSet()
            val setB = b.toSet()
            val inter = setA.count { it in setB }
            if (inter == 0) return 0.0
            val union = setA.size + setB.size - inter
            return inter.toDouble() / union.toDouble()
        }

        private fun normalizePlainWords(raw: String): List<String> {
            val plain = stripDiacritics(raw.replace('\u00A0', ' ')).lowercase(Locale.US)
            val out = ArrayList<String>()
            val sb = StringBuilder()
            for (ch in plain) {
                if (ch in 'a'..'z' || ch in '0'..'9') {
                    sb.append(ch)
                } else if (sb.isNotEmpty()) {
                    out += sb.toString()
                    sb.setLength(0)
                }
            }
            if (sb.isNotEmpty()) out += sb.toString()
            return out
        }

        private fun stripDiacritics(input: String): String {
            val normalized = Normalizer.normalize(input, Normalizer.Form.NFD)
            return COMBINING_DIACRITICS_REGEX.replace(normalized, "")
        }
    }
}
