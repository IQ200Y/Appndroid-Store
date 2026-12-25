package com.ios27.appstore.data.remote.apple

import android.content.Context
import android.util.Log
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.isGameOnly
import com.ios27.appstore.data.model.showcasePopularityScore
import com.ios27.appstore.data.model.upgradePlayImageUrl
import com.ios27.appstore.data.settings.AppLanguageManager
import com.ios27.appstore.data.settings.RegionManager
import kotlinx.coroutines.CancellationException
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
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Dedicated Google Play cross-matcher for the rebuilt `Games` tab.
 *
 * Maintains its own persistent 7-day disk cache (`apple_games_crossmatch_v1.json`)
 * storing both verified [PlayAppSummary] matches and `NOT_FOUND` sentinels so iOS/console
 * exclusives (e.g. Resident Evil 4, Assassin's Creed Mirage) are never re-searched on
 * subsequent launches. Enforces strict game-only + title/developer verification to reject
 * knockoffs, guide apps, and unrelated Android lookalikes.
 */
class GamesTabCrossMatchResolver internal constructor(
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
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<AppInfo?>>()
    private val netSemaphore = Semaphore(MAX_CONCURRENT_LOOKUPS)

    @Volatile
    private var cacheLoaded = false

    @Volatile
    private var loadedLocaleContext: String = ""

    private fun currentLocaleContext(): String =
        "${RegionManager.effectiveCountryCode()}:${AppLanguageManager.effectiveLanguageKey()}"

    fun invalidateCache() {
        memoryCache.clear()
        loadedLocaleContext = ""
        cacheLoaded = false
        runCatching { cacheFile.delete() }
    }

    /**
     * Clears cached Play summaries and negative misses while preserving verified
     * Apple -> Android `packageName` mappings so account/region switches refresh
     * localized titles & prices via a single `bulkDetails` batch.
     */
    fun invalidateSummariesKeepPackages() {
        val keys = memoryCache.keys.toList()
        for (k in keys) {
            val entry = memoryCache[k] ?: continue
            if (entry.packageName == NOT_FOUND_SENTINEL) {
                memoryCache.remove(k)
            } else if (entry.summary != null) {
                memoryCache[k] = entry.copy(summary = null)
            }
        }
        loadedLocaleContext = currentLocaleContext()
    }

    fun cacheKeyFor(lockup: GamesAppleLockup): String = buildCacheKey(lockup)

    suspend fun resolveLockups(
        lockups: List<GamesAppleLockup>,
        existingPool: List<AppInfo>,
        searchPlay: suspend (String) -> List<AppInfo>,
        lookupPackage: suspend (String) -> AppInfo?,
        maxResults: Int = 15,
        batchLookupPackages: (suspend (List<String>) -> Map<String, AppInfo>)? = null,
        allowNonGame: Boolean = false,
        bypassNegativeCache: Boolean = false
    ): List<AppInfo> {
        if (lockups.isEmpty()) return emptyList()
        val slice = lockups.take(maxResults + 4)
        val byKey = resolveBatchMap(
            lockups = slice,
            existingPool = existingPool,
            searchPlay = searchPlay,
            lookupPackage = lookupPackage,
            batchLookupPackages = batchLookupPackages,
            allowNonGame = allowNonGame,
            bypassNegativeCache = bypassNegativeCache
        )
        return slice.asSequence()
            .mapNotNull { byKey[buildCacheKey(it)] }
            .distinctBy { it.packageName }
            .take(maxResults)
            .toList()
    }

    suspend fun resolveBatchMap(
        lockups: List<GamesAppleLockup>,
        existingPool: List<AppInfo>,
        searchPlay: suspend (String) -> List<AppInfo>,
        lookupPackage: suspend (String) -> AppInfo?,
        batchLookupPackages: (suspend (List<String>) -> Map<String, AppInfo>)? = null,
        allowNonGame: Boolean = false,
        bypassNegativeCache: Boolean = false
    ): Map<String, AppInfo> = withContext(Dispatchers.IO) {
        if (lockups.isEmpty()) return@withContext emptyMap()
        ensureCacheLoaded()

        val poolByPkg = ConcurrentHashMap<String, AppInfo>(existingPool.size.coerceAtLeast(16)).apply {
            existingPool
                .asSequence()
                .filter { (allowNonGame || isGameOnly(it)) && !it.iconUrl.isNullOrBlank() }
                .distinctBy { it.packageName }
                .forEach { put(it.packageName, it) }
        }
        val cacheMutated = AtomicBoolean(false)

        // Fast Pre-Batch Phase: 1 bulkDetails RPC (chunks of 25) for all flagship aliases + summary-less cached packages.
        if (batchLookupPackages != null) {
            val nowBatch = nowMs()
            val pkgsToBatch = LinkedHashSet<String>()
            val lockupByPkg = HashMap<String, GamesAppleLockup>()
            for (lockup in lockups) {
                if (lockup.isArcade || lockup.title.isBlank()) continue
                if (isAppleFirstParty(lockup.developerName)) continue
                if (isKnownIosOrConsoleExclusive(lockup.title) ||
                    (lockup.canonicalSlug.isNotBlank() && isKnownIosOrConsoleExclusive(lockup.canonicalSlug))
                ) continue
                val key = buildCacheKey(lockup)
                val cached = memoryCache[key]
                val cachedPkg = if (cached != null &&
                    cached.packageName != NOT_FOUND_SENTINEL &&
                    (nowBatch - cached.cachedAtMs) in 0..HIT_TTL_MS &&
                    cached.summary == null
                ) {
                    cached.packageName
                } else {
                    null
                }
                val aliasPkg = resolveFlagshipPackageAlias(lockup.title, lockup.bundleId, lockup.canonicalSlug)
                val targetPkg = cachedPkg ?: aliasPkg
                if (targetPkg != null && !poolByPkg.containsKey(targetPkg)) {
                    // Skip if memoryCache already has a fresh summary for this key
                    val hasFreshSummary = cached != null &&
                        cached.packageName == targetPkg &&
                        cached.summary != null &&
                        (nowBatch - cached.cachedAtMs) in 0..HIT_TTL_MS
                    if (!hasFreshSummary) {
                        pkgsToBatch += targetPkg
                        lockupByPkg.putIfAbsent(targetPkg, lockup)
                    }
                }
            }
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
                        val lockup = lockupByPkg[pkg]
                        val clean = normalizeIcon(app, lockup?.iconUrl.orEmpty())
                        if ((allowNonGame || isGameOnly(clean)) && !clean.iconUrl.isNullOrBlank()) {
                            poolByPkg[pkg] = clean
                        }
                    }
                    for (lockup in lockups) {
                        val key = buildCacheKey(lockup)
                        val cachedPkg = memoryCache[key]?.packageName?.takeIf { it != NOT_FOUND_SENTINEL }
                        val aliasPkg = resolveFlagshipPackageAlias(lockup.title, lockup.bundleId, lockup.canonicalSlug)
                        val targetPkg = cachedPkg ?: aliasPkg ?: continue
                        val freshApp = poolByPkg[targetPkg] ?: continue
                        val clean = normalizeIcon(freshApp, lockup.iconUrl)
                        memoryCache[key] = CacheEntry(clean.packageName, ts, PlayAppSummary.fromAppInfo(clean))
                        cacheMutated.set(true)
                    }
                }
            }
        }

        val poolList = poolByPkg.values.toList()
        val pairs = coroutineScope {
            lockups.map { lockup ->
                async {
                    val matched = resolveSingleLockup(
                        lockup = lockup,
                        poolList = poolList,
                        poolByPkg = poolByPkg,
                        searchPlay = searchPlay,
                        lookupPackage = lookupPackage,
                        cacheMutated = cacheMutated,
                        allowNonGame = allowNonGame,
                        bypassNegativeCache = bypassNegativeCache
                    )
                    if (matched != null) buildCacheKey(lockup) to matched else null
                }
            }.awaitAll()
        }

        if (cacheMutated.get()) {
            persistCache()
        }

        val out = LinkedHashMap<String, AppInfo>(pairs.size)
        for (pair in pairs) {
            if (pair != null) out[pair.first] = pair.second
        }
        out
    }

    suspend fun resolveSingle(
        lockup: GamesAppleLockup,
        existingPool: List<AppInfo>,
        searchPlay: suspend (String) -> List<AppInfo>,
        lookupPackage: suspend (String) -> AppInfo?,
        allowNonGame: Boolean = false,
        bypassNegativeCache: Boolean = false
    ): AppInfo? = withContext(Dispatchers.IO) {
        ensureCacheLoaded()
        val poolByPkg = existingPool
            .asSequence()
            .filter { (allowNonGame || isGameOnly(it)) && !it.iconUrl.isNullOrBlank() }
            .distinctBy { it.packageName }
            .associateBy { it.packageName }
        val cacheMutated = AtomicBoolean(false)
        val result = resolveSingleLockup(
            lockup = lockup,
            poolList = poolByPkg.values.toList(),
            poolByPkg = poolByPkg,
            searchPlay = searchPlay,
            lookupPackage = lookupPackage,
            cacheMutated = cacheMutated,
            allowNonGame = allowNonGame,
            bypassNegativeCache = bypassNegativeCache
        )
        if (cacheMutated.get()) {
            persistCache()
        }
        result
    }

    private suspend fun resolveSingleLockup(
        lockup: GamesAppleLockup,
        poolList: List<AppInfo>,
        poolByPkg: Map<String, AppInfo>,
        searchPlay: suspend (String) -> List<AppInfo>,
        lookupPackage: suspend (String) -> AppInfo?,
        cacheMutated: AtomicBoolean,
        allowNonGame: Boolean = false,
        bypassNegativeCache: Boolean = false
    ): AppInfo? {
        if (lockup.isArcade || lockup.title.isBlank()) return null
        if (isAppleFirstParty(lockup.developerName)) return null
        if (isKnownIosOrConsoleExclusive(lockup.title) ||
            (lockup.canonicalSlug.isNotBlank() && isKnownIosOrConsoleExclusive(lockup.canonicalSlug))
        ) return null

        val key = buildCacheKey(lockup)
        val now = nowMs()
        val flagshipAliasPkg = resolveFlagshipPackageAlias(lockup.title, lockup.bundleId, lockup.canonicalSlug)

        // 1. Check persistent cache first — NEVER honor stale NOT_FOUND when a verified flagship alias exists or bypassing negative cache
        memoryCache[key]?.let { entry ->
            val age = now - entry.cachedAtMs
            val ttl = if (entry.packageName == NOT_FOUND_SENTINEL) MISS_TTL_MS else HIT_TTL_MS
            if (age in 0..ttl) {
                if (entry.packageName == NOT_FOUND_SENTINEL) {
                    if (flagshipAliasPkg == null && !bypassNegativeCache) return null
                } else {
                    poolByPkg[entry.packageName]?.let { return normalizeIcon(it, lockup.iconUrl) }
                    entry.summary?.toAppInfo()?.let { return normalizeIcon(it, lockup.iconUrl) }
                }
            }
        }

        // 2. Check existing in-memory Play pool (0ms, no network)
        if (flagshipAliasPkg != null) {
            poolByPkg[flagshipAliasPkg]?.let { matched ->
                val clean = normalizeIcon(matched, lockup.iconUrl)
                memoryCache[key] = CacheEntry(clean.packageName, now, PlayAppSummary.fromAppInfo(clean))
                cacheMutated.set(true)
                return clean
            }
        }
        findBestVerifiedMatch(lockup, poolList, allowNonGame)?.let { matched ->
            val clean = normalizeIcon(matched, lockup.iconUrl)
            memoryCache[key] = CacheEntry(clean.packageName, now, PlayAppSummary.fromAppInfo(clean))
            cacheMutated.set(true)
            return clean
        }

        // 3. Coalesce concurrent lookups for the same key
        val newDeferred = CompletableDeferred<AppInfo?>()
        val existingDeferred = inFlight.putIfAbsent(key, newDeferred)
        if (existingDeferred != null) {
            return existingDeferred.await()
        }

        try {
            val outcome = netSemaphore.withPermit {
                withTimeoutOrNull(PER_ITEM_TIMEOUT_MS) {
                    performNetworkMatch(lockup, flagshipAliasPkg, allowNonGame, searchPlay, lookupPackage)
                }
            }
            val matched = outcome?.app

            if (matched != null) {
                val clean = normalizeIcon(matched, lockup.iconUrl)
                memoryCache[key] = CacheEntry(clean.packageName, nowMs(), PlayAppSummary.fromAppInfo(clean))
                cacheMutated.set(true)
                newDeferred.complete(clean)
                return clean
            } else {
                // ONLY cache NOT_FOUND on a confirmed clean miss (never on timeout or transient error).
                if (outcome != null && outcome.confirmedMiss) {
                    memoryCache[key] = CacheEntry(NOT_FOUND_SENTINEL, nowMs(), null)
                    cacheMutated.set(true)
                }
                newDeferred.complete(null)
                return null
            }
        } catch (ce: CancellationException) {
            newDeferred.cancel(ce)
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "Cross-match failed for '${lockup.title}': ${t.message}")
            newDeferred.complete(null)
            return null
        } finally {
            inFlight.remove(key, newDeferred)
        }
    }

    private data class NetworkMatchOutcome(
        val app: AppInfo?,
        val confirmedMiss: Boolean
    )

    private suspend fun performNetworkMatch(
        lockup: GamesAppleLockup,
        flagshipAliasPkg: String?,
        allowNonGame: Boolean,
        searchPlay: suspend (String) -> List<AppInfo>,
        lookupPackage: suspend (String) -> AppInfo?
    ): NetworkMatchOutcome {
        // 0. Flagship cross-platform game fast-path (1 direct lookup, 100% accuracy)
        if (flagshipAliasPkg != null) {
            val directAlias = runCatching { lookupPackage(flagshipAliasPkg) }.getOrNull()
            if (directAlias != null && (!directAlias.iconUrl.isNullOrBlank() || lockup.iconUrl.isNotBlank())) {
                return NetworkMatchOutcome(directAlias, confirmedMiss = false)
            }
        }

        // 1. Direct package lookup if iOS bundleId resembles an Android package name
        if (lockup.bundleId.count { it == '.' } >= 2 &&
            !lockup.bundleId.startsWith("com.apple.", ignoreCase = true)
        ) {
            val direct = runCatching { lookupPackage(lockup.bundleId) }.getOrNull()
            if (direct != null && isVerifiedGameMatch(lockup, direct, allowNonGame)) {
                return NetworkMatchOutcome(direct, confirmedMiss = false)
            }
        }

        val queries = buildQueries(lockup)
        var hadCleanSearchSuccess = false
        for (query in queries) {
            val searchResult = runCatching { searchPlay(query) }
            val err = searchResult.exceptionOrNull()
            if (err is CancellationException) throw err
            if (searchResult.isSuccess) {
                hadCleanSearchSuccess = true
                val candidates = searchResult.getOrDefault(emptyList())
                val best = findBestVerifiedMatch(lockup, candidates, allowNonGame)
                if (best != null) return NetworkMatchOutcome(best, confirmedMiss = false)
            }
        }
        return NetworkMatchOutcome(app = null, confirmedMiss = hadCleanSearchSuccess)
    }

    private fun buildQueries(lockup: GamesAppleLockup): List<String> {
        val raw = lockup.title.replace('\u00A0', ' ')
            .replace("®", "").replace("™", "").replace("©", "").trim()
        val beforeDelimiter = raw.split(Regex("[:|\\-–—]"), limit = 2)
            .firstOrNull()?.trim().orEmpty()
        val queries = ArrayList<String>(3)
        if (raw.isNotBlank()) queries += raw
        if (beforeDelimiter.length >= 3 && !beforeDelimiter.equals(raw, ignoreCase = true)) {
            queries += beforeDelimiter
        }
        val devToken = normalizeDeveloperTokens(lockup.developerName).firstOrNull()
        if (!devToken.isNullOrBlank() && devToken.length >= 3) {
            val base = beforeDelimiter.takeIf { it.length >= 3 } ?: raw
            if (!base.lowercase(Locale.US).contains(devToken)) {
                queries += "$base $devToken"
            }
        }
        val slugClean = lockup.canonicalSlug.trim()
        if (slugClean.length >= 3 && !slugClean.equals(normalizeTitle(raw), ignoreCase = true)) {
            queries += slugClean
        }
        return queries.distinct().take(3)
    }

    private fun findBestVerifiedMatch(
        lockup: GamesAppleLockup,
        candidates: List<AppInfo>,
        allowNonGame: Boolean = false
    ): AppInfo? {
        var best: AppInfo? = null
        var bestScore = Double.NEGATIVE_INFINITY
        for (c in candidates) {
            if (!isVerifiedGameMatch(lockup, c, allowNonGame)) continue
            val score = scoreCandidate(lockup, c)
            if (score > bestScore) {
                bestScore = score
                best = c
            }
        }
        return best
    }

    internal fun isVerifiedGameMatch(
        lockup: GamesAppleLockup,
        candidate: AppInfo,
        allowNonGame: Boolean = false
    ): Boolean {
        if (!allowNonGame && !isGameOnly(candidate)) return false
        if (candidate.iconUrl.isNullOrBlank() && lockup.iconUrl.isBlank()) return false
        if (isRejectedKnockoff(lockup.title, candidate)) return false

        // Exact package match
        if (lockup.bundleId.isNotBlank() &&
            lockup.bundleId.equals(candidate.packageName, ignoreCase = true)
        ) {
            return true
        }

        val appleNorm = normalizeTitle(lockup.title)
        val slugNorm = normalizeTitle(lockup.canonicalSlug)
        val playNorm = normalizeTitle(candidate.name)
        if ((appleNorm.isEmpty() && slugNorm.isEmpty()) || playNorm.isEmpty()) return false
        if (appleNorm.isNotEmpty() && appleNorm == playNorm) return true
        if (slugNorm.isNotEmpty() && slugNorm == playNorm) return true

        val playCore = coreTokens(playNorm)
        if (playCore.isEmpty()) return false

        // Enforce strict edition/sequel preservation on canonical English slug when Play title is Latin
        if (slugNorm.isNotEmpty() && playNorm.any { it in 'a'..'z' }) {
            val slugCore = coreTokens(slugNorm)
            if (slugCore.isNotEmpty() && hasMissingDistinguishingToken(lockup.canonicalSlug, slugCore, playCore)) {
                return false
            }
        }

        val devMatch = shareDeveloper(lockup.developerName, candidate.developer, lockup.bundleId, candidate.packageName)
        val hasLegitimacy = candidate.downloadCount >= 10_000L || candidate.ratingCount >= 200L

        val appleCore = coreTokens(appleNorm)
        if (appleCore.isNotEmpty()) {
            if (appleCore == playCore) return true
            if (hasMissingDistinguishingToken(lockup.title, appleCore, playCore)) {
                return false
            }
            val overlap = jaccard(appleCore, playCore)
            if (devMatch && overlap >= 0.55) return true
            if (overlap >= 0.80 && appleCore.firstOrNull() == playCore.firstOrNull() && hasLegitimacy) {
                return true
            }
        }

        // Non-Latin localized title fallback: match canonical English slug against Play title
        if (slugNorm.isNotEmpty() && slugNorm != appleNorm) {
            val slugCore = coreTokens(slugNorm)
            if (slugCore.isNotEmpty()) {
                if (slugCore == playCore) return true
                if (!hasMissingDistinguishingToken(lockup.canonicalSlug, slugCore, playCore)) {
                    val overlap = jaccard(slugCore, playCore)
                    if (devMatch && overlap >= 0.55) return true
                    if (overlap >= 0.80 && slugCore.firstOrNull() == playCore.firstOrNull() && hasLegitimacy) {
                        return true
                    }
                }
            }
        }
        return false
    }

    private fun isRejectedKnockoff(appleTitle: String, candidate: AppInfo): Boolean {
        val appleLower = stripDiacritics(appleTitle).lowercase(Locale.US)
        val playLower = stripDiacritics(candidate.name).lowercase(Locale.US)
        val pkgLower = candidate.packageName.lowercase(Locale.US)
        for (tok in KNOCKOFF_TOKENS) {
            if (!appleLower.contains(tok) && (playLower.contains(tok) || pkgLower.contains(tok))) {
                return true
            }
        }
        if (!appleLower.contains(" for ") && playLower.contains(" for ")) return true
        return false
    }

    private fun scoreCandidate(lockup: GamesAppleLockup, candidate: AppInfo): Double {
        var score = showcasePopularityScore(candidate)
        val appleNorm = normalizeTitle(lockup.title)
        val playNorm = normalizeTitle(candidate.name)
        if (appleNorm == playNorm) score += 10_000.0
        if (lockup.bundleId.isNotBlank() && lockup.bundleId.equals(candidate.packageName, ignoreCase = true)) {
            score += 5_000.0
        }
        if (shareDeveloper(lockup.developerName, candidate.developer, lockup.bundleId, candidate.packageName)) {
            score += 2_000.0
        }
        score += jaccard(coreTokens(appleNorm), coreTokens(playNorm)) * 1_000.0
        return score
    }

    private fun shareDeveloper(
        appleDev: String,
        playDev: String,
        iosBundleId: String,
        androidPkg: String
    ): Boolean {
        val aTokens = normalizeDeveloperTokens(appleDev)
        val pTokens = normalizeDeveloperTokens(playDev)
        if (aTokens.isNotEmpty() && pTokens.isNotEmpty() && aTokens.intersect(pTokens).isNotEmpty()) {
            return true
        }
        val iosSegs = brandSegments(iosBundleId)
        val andSegs = brandSegments(androidPkg)
        return iosSegs.isNotEmpty() && iosSegs.intersect(andSegs).isNotEmpty()
    }

    private fun normalizeIcon(app: AppInfo, fallbackIconUrl: String = ""): AppInfo {
        val raw = app.iconUrl?.trim().orEmpty()
        if (raw.isBlank()) {
            val fb = fallbackIconUrl.trim()
            return if (fb.isNotBlank()) app.copy(iconUrl = fb) else app
        }
        val upgraded = upgradePlayImageUrl(raw, 256)
        return if (upgraded != app.iconUrl) app.copy(iconUrl = upgraded) else app
    }

    private suspend fun ensureCacheLoaded() {
        val localeCtx = currentLocaleContext()
        if (cacheLoaded && loadedLocaleContext == localeCtx) return
        cacheMutex.withLock {
            if (cacheLoaded && loadedLocaleContext == localeCtx) return
            if (loadedLocaleContext.isNotEmpty() && loadedLocaleContext != localeCtx) {
                invalidateSummariesKeepPackages()
            }
            loadedLocaleContext = localeCtx
            cacheLoaded = true
            val file = cacheFile
            if (!file.exists()) return
            runCatching {
                val root = JsonParser.parseString(file.readText()).asJsonObject
                val savedLocale = root.get("locale")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                val sameLocale = savedLocale == localeCtx
                val entries = root.getAsJsonObject("entries") ?: return
                val now = nowMs()
                for ((k, v) in entries.entrySet()) {
                    val obj = v.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                    val pkg = obj.get("pkg")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                    val ts = obj.get("ts")?.takeIf { it.isJsonPrimitive }?.asLong ?: 0L
                    if (pkg.isBlank()) continue
                    val isMiss = pkg == NOT_FOUND_SENTINEL
                    val ttl = if (isMiss) MISS_TTL_MS else HIT_TTL_MS
                    if (now - ts > ttl) continue
                    if (!sameLocale) {
                        if (!isMiss) {
                            memoryCache.putIfAbsent(k, CacheEntry(pkg, ts, null))
                        }
                    } else {
                        val summary = obj.getAsJsonObject("summary")?.let(PlayAppSummary::fromJson)
                        memoryCache[k] = CacheEntry(pkg, ts, summary)
                    }
                }
            }.onFailure { err ->
                Log.w(TAG, "Ignoring corrupt cache file: ${err.message}")
            }
        }
    }

    private suspend fun persistCache() {
        cacheMutex.withLock {
            runCatching {
                val root = JsonObject().apply {
                    addProperty("locale", currentLocaleContext())
                    val entriesObj = JsonObject()
                    for ((k, entry) in memoryCache) {
                        val eo = JsonObject().apply {
                            addProperty("pkg", entry.packageName)
                            addProperty("ts", entry.cachedAtMs)
                            entry.summary?.let { add("summary", it.toJson()) }
                        }
                        entriesObj.add(k, eo)
                    }
                    add("entries", entriesObj)
                }
                cacheDir.mkdirs()
                val tmp = File(cacheDir, "$CACHE_FILE_NAME.tmp")
                tmp.writeText(root.toString())
                if (!tmp.renameTo(cacheFile)) {
                    cacheFile.writeText(root.toString())
                    tmp.delete()
                }
            }.onFailure { err ->
                Log.w(TAG, "Failed persisting games crossmatch cache: ${err.message}")
            }
        }
    }

    private fun buildCacheKey(lockup: GamesAppleLockup): String =
        if (lockup.bundleId.isNotBlank()) {
            "b:${lockup.bundleId.lowercase(Locale.US)}"
        } else {
            "t:${normalizeTitle(lockup.title)}|${normalizeDeveloperTokens(lockup.developerName).sorted().joinToString(" ")}"
        }

    companion object {
        private const val TAG = "GamesTabCrossMatch"
        private const val CACHE_FILE_NAME = "apple_games_crossmatch_v5.json"
        private const val NOT_FOUND_SENTINEL = "NOT_FOUND"
        private val HIT_TTL_MS = TimeUnit.DAYS.toMillis(7)
        private val MISS_TTL_MS = TimeUnit.HOURS.toMillis(6)
        private const val MAX_CONCURRENT_LOOKUPS = 8
        private const val PER_ITEM_TIMEOUT_MS = 5_000L

        private val KNOWN_EXCLUSIVES: Set<String> = setOf(
            "sifu",
            "little kitty big city",
            "yes your grace 2",
            "yes your grace 2 snowfall",
            "no man s sky",
            "no mans sky",
            "assassin s creed mirage",
            "assassins creed mirage",
            "resident evil 4",
            "resident evil village",
            "resident evil 2",
            "death stranding",
            "sonic dream team",
            "not boring camera",
            "mockup",
            "hearing buddy",
            "unedo",
            "setlog",
            "consume me",
            "bevel"
        )

        private fun isKnownIosOrConsoleExclusive(rawTitle: String): Boolean {
            val norm = normalizeTitle(rawTitle)
            if (norm.isEmpty()) return false
            return norm in KNOWN_EXCLUSIVES || KNOWN_EXCLUSIVES.any { norm.startsWith("$it ") }
        }

        private val FLAGSHIP_PACKAGE_ALIASES: Map<String, String> = mapOf(
            "roblox" to "com.roblox.client",
            "minecraft" to "com.mojang.minecraftpe",
            "call of duty mobile" to "com.activision.callofduty.shooter",
            "call of duty" to "com.activision.callofduty.shooter",
            "monopoly go" to "com.scopely.monopolygo",
            "genshin impact" to "com.miHoYo.GenshinImpact",
            "honkai star rail" to "com.HoYoverse.hkrpgoversea",
            "clash royale" to "com.supercell.clashroyale",
            "clash of clans" to "com.supercell.clashofclans",
            "brawl stars" to "com.supercell.brawlstars",
            "pubg mobile" to "com.tencent.ig",
            "free fire" to "com.dts.freefireth",
            "subway surfers" to "com.kiloo.subwaysurf",
            "subwaysurfers" to "com.kiloo.subwaysurf",
            "geometry dash" to "com.robtopx.geometryjump",
            "bloons td 6" to "com.ninjakiwi.bloonstd6",
            "stardew valley" to "com.chucklefish.stardewvalley",
            "balatro" to "com.playstack.balatro.android",
            "plague inc" to "com.miniclip.plagueinc",
            "terraria" to "com.and.games505.TerrariaPaid",
            "diablo immortal" to "com.blizzard.diablo.immortal",
            "dead cells" to "com.playdigious.deadcells.mobile",
            "royal match" to "com.dreamgames.royalmatch",
            "royal kingdom" to "com.dreamgames.royalkingdom",
            "marvel snap" to "com.nvsgames.snap",
            "8 ball pool" to "com.miniclip.eightballpool",
            "township" to "com.playrix.township",
            "arknights endfield" to "com.gryphline.endfield.gp",
            "among us" to "com.innersloth.spacemafia",
            "slay the spire" to "com.humble.SlayTheSpire",
            "papers please" to "com.dukope.papersplease",
            "enter the gungeon" to "com.devolverdigital.enterthegungeon",
            "scourgebringer" to "com.pid.scourgebringer",
            "super cat tales 2" to "com.neutronized.supercattales2",
            "super phantom cat 2" to "com.veewo.superphantomcat2",
            "cat quest" to "com.thegentlebros.catquest",
            "sonic dash" to "com.sega.sonicdash",
            "sonic forces" to "com.sega.sprint",
            "sonic the hedgehog classic" to "com.sega.sonic1px",
            "sonic the hedgehog 2 classic" to "com.sega.sonic2.runner",
            "sonic cd classic" to "com.sega.soniccd.classic",
            "sonic mania plus" to "com.netflix.NGP.SonicMania",
            "final fantasy" to "com.square_enix.android_googleplay.FFPR1",
            "final fantasy ii" to "com.square_enix.android_googleplay.FFPR2",
            "final fantasy iii" to "com.square_enix.android_googleplay.FFPR3",
            "final fantasy iv" to "com.square_enix.android_googleplay.FFPR4",
            "final fantasy v" to "com.square_enix.android_googleplay.FFPR5",
            "final fantasy vi" to "com.square_enix.android_googleplay.FFPR6",
            "final fantasy vii" to "com.square_enix.android_googleplay.FFVII",
            "final fantasy viii remastered" to "com.square_enix.android_googleplay.FFVIII",
            "final fantasy ix" to "com.square_enix.FFIXww.android_googleplay",
            "final fantasy tactics" to "com.square_enix.android_googleplay.FFT_en2",
            // Five Nights at Freddy's
            "five nights at freddy s" to "com.scottgames.fivenightsatfreddys",
            "five nights at freddy s 2" to "com.scottgames.fnaf2",
            "five nights at freddy s 3" to "com.scottgames.fnaf3",
            "five nights at freddy s 4" to "com.scottgames.fnaf4",
            "fnaf sister location" to "com.scottgames.fnafsl",
            "five nights at freddy s sl" to "com.scottgames.fnafsl",
            "fnaf 6 pizzeria simulator" to "com.clickteam.freddyfazbearspizzeriasimulator",
            "ultimate custom night" to "com.clickteam.ultimatecustomnight",
            // Kingdom Rush
            "kingdom rush" to "com.ironhidegames.android.kingdomrush",
            "kingdom rush frontiers" to "com.ironhidegames.android.kingdomrushfrontiers",
            "kingdom rush origins" to "com.ironhidegames.android.kingdomrushorigins",
            "kingdom rush vengeance" to "com.ironhidegames.android.kingdomrush4",
            "kingdom rush 5 alliance" to "com.ironhidegames.android.kingdomrush.alliance",
            "kingdom rush alliance" to "com.ironhidegames.android.kingdomrush.alliance",
            // Rusty Lake
            "cube escape collection" to "air.com.RustyLake.CubeEscapeCollection",
            "rusty lake hotel" to "air.com.RustyLake.RustyLakeHotel",
            "rusty lake roots" to "air.com.RustyLake.RustyLakeRoots",
            "rusty lake paradise" to "air.com.RustyLake.RustyLakeParadise",
            "the white door" to "air.com.RustyLake.WhiteDoor",
            "samsara room" to "com.RustyLake.SamsaraRoom",
            "the past within" to "com.RustyLake.ThePastWithin",
            "underground blossom" to "com.RustyLake.UndergroundBlossom",
            // Hello Neighbor
            "hello neighbor" to "com.tinybuildgames.helloneighbor",
            "hello neighbor diaries" to "com.tinybuildgames.helloneighbordiaries",
            "hello neighbor nicky s diaries" to "com.tinybuildgames.helloneighbordiaries",
            // Cut the Rope
            "cut the rope" to "com.zeptolab.ctr.ads",
            "cut the rope 2" to "com.zeptolab.ctr2.f2p.google",
            "cut the rope time travel" to "com.zeptolab.timetravel.free.google",
            "cut the rope magic" to "com.zeptolab.ctrm.free.google",
            // Pokémon (diacritics stripped by normalizeTitle)
            "pokemon go" to "com.nianticlabs.pokemongo",
            "pokemon tcg pocket" to "jp.pokemon.pokemontcgp",
            "pokemon unite" to "jp.pokemon.pokemonunite",
            "pokemon sleep" to "jp.pokemon.pokemonsleep",
            "pokemon masters ex" to "com.dena.a12026418",
            "pokemon home" to "jp.pokemon.pokemonhome",
            "pokemon quest" to "jp.pokemon.pokemonquest",
            "pokemon cafe remix" to "jp.pokemon.pokemoncafemix",
            "tiktok" to "com.zhiliaoapp.musically",
            "tiktok videos shop live" to "com.zhiliaoapp.musically",
            "تيك توك" to "com.zhiliaoapp.musically",
            "تيك توك tiktok" to "com.zhiliaoapp.musically"
        )

        private val FLAGSHIP_BUNDLE_ALIASES: Map<String, String> = mapOf(
            "com.zhiliaoapp.musically" to "com.zhiliaoapp.musically",
            "com.roblox.robloxmobile" to "com.roblox.client",
            "com.supercell.magic" to "com.supercell.clashofclans",
            "com.playrix.township" to "com.playrix.township"
        )

        private fun resolveFlagshipPackageAlias(
            rawTitle: String,
            bundleId: String = "",
            canonicalSlug: String = ""
        ): String? {
            if (bundleId.isNotBlank()) {
                FLAGSHIP_BUNDLE_ALIASES[bundleId.lowercase(Locale.US)]?.let { return it }
            }
            val norm = normalizeTitle(rawTitle)
            if (norm.isNotEmpty()) {
                FLAGSHIP_PACKAGE_ALIASES[norm]?.let { return it }
                val parts = rawTitle.split(Regex("[:|\\-–—]"), limit = 2)
                val beforeDelimiter = normalizeTitle(parts.firstOrNull().orEmpty())
                val afterDelimiter = normalizeTitle(parts.getOrNull(1).orEmpty())
                // Only fall back to beforeDelimiter when afterDelimiter is empty or generic marketing copy
                // (never map "Arknights: Endfield" -> "Arknights" or "Kingdom Rush: Origins" -> "Kingdom Rush"!)
                if (beforeDelimiter.isNotEmpty() && (afterDelimiter.isEmpty() || isGenericSubtitle(afterDelimiter))) {
                    FLAGSHIP_PACKAGE_ALIASES[beforeDelimiter]?.let { return it }
                }
                if (afterDelimiter.isNotEmpty()) {
                    FLAGSHIP_PACKAGE_ALIASES[afterDelimiter]?.let { return it }
                }
            }
            // Non-Latin localized title fallback: strict exact normalized match on canonical English slug
            val slugNorm = normalizeTitle(canonicalSlug)
            if (slugNorm.isNotEmpty() && slugNorm != norm) {
                FLAGSHIP_PACKAGE_ALIASES[slugNorm]?.let { return it }
            }
            return null
        }

        private val SEQUEL_OR_EDITION_TOKENS = setOf(
            "2", "3", "4", "5", "6", "7", "8", "9",
            "ii", "iii", "iv", "v", "vi", "vii", "viii", "ix", "x",
            "endfield", "origins", "frontiers", "vengeance", "alliance",
            "pocket", "unite", "sleep", "quest", "masters", "home", "cafe",
            "tactics", "remastered", "diaries", "magic", "hotel", "roots", "paradise",
            "sl", "location", "pizzeria", "simulator", "mania", "forces", "dash", "cd"
        )

        private fun isGenericSubtitle(normSub: String): Boolean {
            val tokens = normSub.split(' ').filter { it.isNotEmpty() }
            if (tokens.isEmpty()) return true
            return tokens.all { it in GENERIC_WORDS || it == "td" || it == "tower" || it == "defense" }
        }

        private fun hasMissingDistinguishingToken(
            rawAppleTitle: String,
            appleCore: List<String>,
            playCore: List<String>
        ): Boolean {
            val playSet = playCore.toSet()
            // Any sequel number or known spin-off word present in Apple's title MUST exist in Play's title
            for (tok in appleCore) {
                if (tok in SEQUEL_OR_EDITION_TOKENS && tok !in playSet) {
                    return true
                }
            }
            // If Apple's title has a concise colon-subtitle (1-2 non-generic words like "Arknights: Endfield"),
            // require at least one word from that subtitle to appear in Play's title.
            val colonIdx = rawAppleTitle.indexOf(':')
            if (colonIdx > 0 && colonIdx < rawAppleTitle.lastIndex) {
                val subTokens = coreTokens(normalizeTitle(rawAppleTitle.substring(colonIdx + 1)))
                if (subTokens.size in 1..2 && subTokens.none { it in playSet }) {
                    return true
                }
            }
            return false
        }

        private val COMBINING_DIACRITICS = Regex("\\p{InCombiningDiacriticalMarks}+")
        private val GENERIC_WORDS = setOf(
            "game", "games", "mobile", "edition", "official", "free", "play",
            "the", "of", "and", "in", "to", "a", "an", "for", "hd", "3d", "2d"
        )
        private val DEV_STOP_WORDS = setOf(
            "inc", "llc", "ltd", "corp", "corporation", "games", "game", "studio",
            "studios", "entertainment", "interactive", "mobile", "limited", "co", "gmbh", "sa"
        )
        private val GENERIC_PKG_SEGMENTS = setOf(
            "com", "net", "org", "app", "apps", "game", "games", "mobile", "android", "ios", "co", "io"
        )
        private val KNOCKOFF_TOKENS = listOf(
            "guide", "walkthrough", "cheats", "cheat", "wiki", "helper", "companion",
            "wallpaper", "wallpapers", "ringtone", "mod menu", "tips for", "tracker for",
            "calculator for", "fake call", "prank", "tips", "clone", "fan made"
        )

        private fun isAppleFirstParty(dev: String): Boolean {
            val d = dev.trim()
            return d.equals("Apple", ignoreCase = true) ||
                d.equals("Apple Inc.", ignoreCase = true) ||
                d.equals("Apple Inc", ignoreCase = true)
        }

        private fun stripDiacritics(input: String): String =
            COMBINING_DIACRITICS.replace(Normalizer.normalize(input, Normalizer.Form.NFD), "")

        private fun normalizeTitle(raw: String): String {
            val plain = stripDiacritics(raw.replace('\u00A0', ' '))
                .lowercase(Locale.US)
                .replace("®", "")
                .replace("™", "")
                .replace("©", "")
            val sb = StringBuilder(plain.length)
            var prevSpace = true
            for (ch in plain) {
                if (ch.isLetterOrDigit()) {
                    sb.append(ch)
                    prevSpace = false
                } else if (!prevSpace) {
                    sb.append(' ')
                    prevSpace = true
                }
            }
            return sb.toString().trim()
        }

        private fun coreTokens(normTitle: String): List<String> {
            val all = normTitle.split(' ').filter { it.isNotEmpty() }
            val filtered = all.filter { it !in GENERIC_WORDS }
            return filtered.ifEmpty { all }
        }

        private fun normalizeDeveloperTokens(dev: String): Set<String> =
            normalizeTitle(dev)
                .split(' ')
                .asSequence()
                .filter { it.length >= 3 && it !in DEV_STOP_WORDS }
                .toSet()

        private fun brandSegments(pkg: String): Set<String> =
            pkg.lowercase(Locale.US)
                .split('.', '-', '_')
                .asSequence()
                .map { it.trim() }
                .filter { it.length >= 4 && it !in GENERIC_PKG_SEGMENTS }
                .toSet()

        private fun jaccard(a: List<String>, b: List<String>): Double {
            if (a.isEmpty() || b.isEmpty()) return 0.0
            val sa = a.toSet()
            val sb = b.toSet()
            val inter = sa.count { it in sb }
            if (inter == 0) return 0.0
            return inter.toDouble() / (sa.size + sb.size - inter).toDouble()
        }
    }
}
