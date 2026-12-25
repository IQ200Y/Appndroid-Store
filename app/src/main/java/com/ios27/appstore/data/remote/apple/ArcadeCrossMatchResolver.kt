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
 * Dedicated Google Play cross-matcher for the rebuilt `Arcade` tab and `See All Games` screen.
 *
 * - Preloads verified Android Play package IDs for 50+ genuine `+` ("App Store Greats") games.
 * - Strictly rejects Apple Arcade-only exclusives (zero knockoffs, zero Play-banner hacks).
 * - Persistent disk cache (`apple_arcade_crossmatch_v1.json`) with `7d` hit TTL & `24h` `NOT_FOUND` TTL.
 * - Automatically falls back to Apple's crisp `lockup.iconUrl` if Play's `iconUrl` is blank.
 */
class ArcadeCrossMatchResolver internal constructor(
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
     * Drops cached Play metadata summaries and negative misses while preserving verified
     * Apple -> Android `packageName` mappings so account/region switches refresh
     * prices & titles via a single `bulkDetails` batch.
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

    fun cacheKeyFor(lockup: ArcadeAppleLockup): String =
        buildCacheKey(lockup, ArcadeCopySanitizer.stripArcadePlus(lockup.title))

    suspend fun resolveBatch(
        lockups: List<ArcadeAppleLockup>,
        existingPool: List<AppInfo>,
        searchPlay: suspend (String) -> List<AppInfo>,
        lookupPackage: suspend (String) -> AppInfo?,
        batchLookupPackages: (suspend (List<String>) -> Map<String, AppInfo>)? = null,
        bypassNegativeCache: Boolean = false
    ): Map<String, AppInfo> = withContext(Dispatchers.IO) {
        if (lockups.isEmpty()) return@withContext emptyMap()
        ensureCacheLoaded()

        val poolByPkg = ConcurrentHashMap<String, AppInfo>(existingPool.size.coerceAtLeast(16)).apply {
            existingPool
                .asSequence()
                .filter { isGameOnly(it) }
                .distinctBy { it.packageName }
                .forEach { put(it.packageName, it) }
        }
        val cacheMutated = AtomicBoolean(false)

        // Fast Pre-Batch Phase: 1 bulkDetails RPC (chunks of 25) for all VERIFIED_ANDROID_ALIASES + summary-less cached packages.
        if (batchLookupPackages != null) {
            val nowBatch = nowMs()
            val pkgsToBatch = LinkedHashSet<String>()
            val lockupByPkg = HashMap<String, ArcadeAppleLockup>()
            for (lockup in lockups) {
                val cleanTitle = ArcadeCopySanitizer.stripArcadePlus(lockup.title)
                if (cleanTitle.isBlank()) continue
                if (isAppleFirstParty(lockup.developerName)) continue
                if (isKnownArcadeExclusive(cleanTitle) ||
                    (lockup.canonicalSlug.isNotBlank() && isKnownArcadeExclusive(lockup.canonicalSlug))
                ) continue
                val key = buildCacheKey(lockup, cleanTitle)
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
                val aliasPkg = resolveVerifiedAlias(cleanTitle, lockup.bundleId, lockup.canonicalSlug)
                val targetPkg = cachedPkg ?: aliasPkg
                if (targetPkg != null && !poolByPkg.containsKey(targetPkg)) {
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
                        if (isGameOnly(clean)) {
                            poolByPkg[pkg] = clean
                        }
                    }
                    for (lockup in lockups) {
                        val cleanTitle = ArcadeCopySanitizer.stripArcadePlus(lockup.title)
                        if (cleanTitle.isBlank()) continue
                        val key = buildCacheKey(lockup, cleanTitle)
                        val cachedPkg = memoryCache[key]?.packageName?.takeIf { it != NOT_FOUND_SENTINEL }
                        val aliasPkg = resolveVerifiedAlias(cleanTitle, lockup.bundleId, lockup.canonicalSlug)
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
                    val matched = resolveSingleInternal(
                        lockup = lockup,
                        poolList = poolList,
                        poolByPkg = poolByPkg,
                        searchPlay = searchPlay,
                        lookupPackage = lookupPackage,
                        cacheMutated = cacheMutated,
                        bypassNegativeCache = bypassNegativeCache
                    )
                    if (matched != null) cacheKeyFor(lockup) to matched else null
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
        lockup: ArcadeAppleLockup,
        existingPool: List<AppInfo>,
        searchPlay: suspend (String) -> List<AppInfo>,
        lookupPackage: suspend (String) -> AppInfo?,
        bypassNegativeCache: Boolean = false
    ): AppInfo? = withContext(Dispatchers.IO) {
        ensureCacheLoaded()
        val poolByPkg = existingPool
            .asSequence()
            .filter { isGameOnly(it) }
            .distinctBy { it.packageName }
            .associateBy { it.packageName }
        val cacheMutated = AtomicBoolean(false)
        val result = resolveSingleInternal(
            lockup = lockup,
            poolList = poolByPkg.values.toList(),
            poolByPkg = poolByPkg,
            searchPlay = searchPlay,
            lookupPackage = lookupPackage,
            cacheMutated = cacheMutated,
            bypassNegativeCache = bypassNegativeCache
        )
        if (cacheMutated.get()) {
            persistCache()
        }
        result
    }

    private suspend fun resolveSingleInternal(
        lockup: ArcadeAppleLockup,
        poolList: List<AppInfo>,
        poolByPkg: Map<String, AppInfo>,
        searchPlay: suspend (String) -> List<AppInfo>,
        lookupPackage: suspend (String) -> AppInfo?,
        cacheMutated: AtomicBoolean,
        bypassNegativeCache: Boolean = false
    ): AppInfo? {
        val cleanTitle = ArcadeCopySanitizer.stripArcadePlus(lockup.title)
        if (cleanTitle.isBlank()) return null
        if (isAppleFirstParty(lockup.developerName)) return null
        if (isKnownArcadeExclusive(cleanTitle) ||
            (lockup.canonicalSlug.isNotBlank() && isKnownArcadeExclusive(lockup.canonicalSlug))
        ) return null

        val key = buildCacheKey(lockup, cleanTitle)
        val now = nowMs()
        val aliasPkg = resolveVerifiedAlias(cleanTitle, lockup.bundleId, lockup.canonicalSlug)

        // 1. Check persistent cache (never honor stale NOT_FOUND when a verified alias exists or bypassing negative cache)
        memoryCache[key]?.let { entry ->
            val age = now - entry.cachedAtMs
            val ttl = if (entry.packageName == NOT_FOUND_SENTINEL) MISS_TTL_MS else HIT_TTL_MS
            if (age in 0..ttl) {
                if (entry.packageName == NOT_FOUND_SENTINEL) {
                    if (aliasPkg == null && !bypassNegativeCache) return null
                } else {
                    poolByPkg[entry.packageName]?.let { return normalizeIcon(it, lockup.iconUrl) }
                    entry.summary?.toAppInfo()?.let { return normalizeIcon(it, lockup.iconUrl) }
                }
            }
        }

        // 2. Check existing in-memory Play pool
        if (aliasPkg != null) {
            poolByPkg[aliasPkg]?.let { matched ->
                val clean = normalizeIcon(matched, lockup.iconUrl)
                memoryCache[key] = CacheEntry(clean.packageName, now, PlayAppSummary.fromAppInfo(clean))
                cacheMutated.set(true)
                return clean
            }
        }
        findBestVerifiedMatch(cleanTitle, lockup, poolList)?.let { matched ->
            val clean = normalizeIcon(matched, lockup.iconUrl)
            memoryCache[key] = CacheEntry(clean.packageName, now, PlayAppSummary.fromAppInfo(clean))
            cacheMutated.set(true)
            return clean
        }

        // 3. Coalesce concurrent network lookups
        val newDeferred = CompletableDeferred<AppInfo?>()
        val existingDeferred = inFlight.putIfAbsent(key, newDeferred)
        if (existingDeferred != null) {
            return existingDeferred.await()
        }

        try {
            val outcome = netSemaphore.withPermit {
                withTimeoutOrNull(PER_ITEM_TIMEOUT_MS) {
                    performNetworkMatch(cleanTitle, lockup, aliasPkg, searchPlay, lookupPackage)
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
            Log.w(TAG, "Arcade cross-match failed for '$cleanTitle': ${t.message}")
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
        cleanTitle: String,
        lockup: ArcadeAppleLockup,
        aliasPkg: String?,
        searchPlay: suspend (String) -> List<AppInfo>,
        lookupPackage: suspend (String) -> AppInfo?
    ): NetworkMatchOutcome {
        if (aliasPkg != null) {
            val direct = runCatching { lookupPackage(aliasPkg) }.getOrNull()
            if (direct != null && (!direct.iconUrl.isNullOrBlank() || lockup.iconUrl.isNotBlank())) {
                return NetworkMatchOutcome(direct, confirmedMiss = false)
            }
        }
        if (lockup.bundleId.count { it == '.' } >= 2 &&
            !lockup.bundleId.startsWith("com.apple.", ignoreCase = true) &&
            !lockup.bundleId.contains("arcade", ignoreCase = true)
        ) {
            val strippedBundle = lockup.bundleId.removeSuffix(".plus").removeSuffix("plus")
            val direct = runCatching { lookupPackage(strippedBundle) }.getOrNull()
            if (direct != null && isVerifiedMatch(cleanTitle, lockup, direct)) {
                return NetworkMatchOutcome(direct, confirmedMiss = false)
            }
        }
        val queries = buildQueries(cleanTitle, lockup.canonicalSlug)
        var hadCleanSearchSuccess = false
        for (q in queries) {
            val searchResult = runCatching { searchPlay(q) }
            val err = searchResult.exceptionOrNull()
            if (err is CancellationException) throw err
            if (searchResult.isSuccess) {
                hadCleanSearchSuccess = true
                val candidates = searchResult.getOrDefault(emptyList())
                val best = findBestVerifiedMatch(cleanTitle, lockup, candidates)
                if (best != null) return NetworkMatchOutcome(best, confirmedMiss = false)
            }
        }
        return NetworkMatchOutcome(app = null, confirmedMiss = hadCleanSearchSuccess)
    }

    private fun buildQueries(cleanTitle: String, canonicalSlug: String): List<String> {
        val raw = cleanTitle.replace("®", "").replace("™", "").replace("©", "").trim()
        val beforeColon = raw.split(Regex("[:|\\-–—]"), limit = 2).firstOrNull()?.trim().orEmpty()
        val out = ArrayList<String>(3)
        if (raw.isNotBlank()) out += raw
        if (beforeColon.length >= 4 && !beforeColon.equals(raw, ignoreCase = true)) {
            out += beforeColon
        }
        val slugClean = canonicalSlug.trim()
        if (slugClean.length >= 3 && !slugClean.equals(normalizeTitle(raw), ignoreCase = true)) {
            out += slugClean
        }
        return out.distinct().take(3)
    }

    private fun findBestVerifiedMatch(
        cleanTitle: String,
        lockup: ArcadeAppleLockup,
        candidates: List<AppInfo>
    ): AppInfo? {
        var best: AppInfo? = null
        var bestScore = Double.NEGATIVE_INFINITY
        for (c in candidates) {
            if (!isVerifiedMatch(cleanTitle, lockup, c)) continue
            val score = scoreCandidate(cleanTitle, c)
            if (score > bestScore) {
                bestScore = score
                best = c
            }
        }
        return best
    }

    private fun isVerifiedMatch(
        cleanTitle: String,
        lockup: ArcadeAppleLockup,
        candidate: AppInfo
    ): Boolean {
        if (!isGameOnly(candidate)) return false
        if (candidate.iconUrl.isNullOrBlank() && lockup.iconUrl.isBlank()) return false
        if (isRejectedKnockoff(cleanTitle, candidate)) return false

        val appleNorm = normalizeTitle(cleanTitle)
        val slugNorm = normalizeTitle(lockup.canonicalSlug)
        val playNorm = normalizeTitle(candidate.name)
        if ((appleNorm.isEmpty() && slugNorm.isEmpty()) || playNorm.isEmpty()) return false
        if (appleNorm.isNotEmpty() && appleNorm == playNorm) return true
        if (slugNorm.isNotEmpty() && slugNorm == playNorm) return true

        val playCore = coreTokens(playNorm)
        if (playCore.isEmpty()) return false

        // Enforce strict edition/sequel token preservation on canonical English slug when Play title is Latin
        if (slugNorm.isNotEmpty() && playNorm.any { it in 'a'..'z' }) {
            val slugCore = coreTokens(slugNorm)
            if (slugCore.isNotEmpty() && hasMissingEditionOrSubtitleToken(lockup.canonicalSlug, slugCore, playCore)) {
                return false
            }
        }

        val appleCore = coreTokens(appleNorm)
        if (appleCore.isNotEmpty()) {
            if (appleCore == playCore) return true
            if (hasMissingEditionOrSubtitleToken(cleanTitle, appleCore, playCore)) return false
            val overlap = jaccard(appleCore, playCore)
            val hasLegitimacy = candidate.downloadCount >= 10_000L || candidate.ratingCount >= 200L
            if (overlap >= 0.80 && appleCore.firstOrNull() == playCore.firstOrNull() && hasLegitimacy) {
                return true
            }
        }

        // Non-Latin localized title fallback: match canonical English slug against Play title
        if (slugNorm.isNotEmpty() && slugNorm != appleNorm) {
            val slugCore = coreTokens(slugNorm)
            if (slugCore.isNotEmpty()) {
                if (slugCore == playCore) return true
                if (!hasMissingEditionOrSubtitleToken(lockup.canonicalSlug, slugCore, playCore)) {
                    val overlap = jaccard(slugCore, playCore)
                    val hasLegitimacy = candidate.downloadCount >= 10_000L || candidate.ratingCount >= 200L
                    if (overlap >= 0.80 && slugCore.firstOrNull() == playCore.firstOrNull() && hasLegitimacy) {
                        return true
                    }
                }
            }
        }
        return false
    }

    private fun scoreCandidate(cleanTitle: String, candidate: AppInfo): Double {
        var score = showcasePopularityScore(candidate)
        val a = normalizeTitle(cleanTitle)
        val p = normalizeTitle(candidate.name)
        if (a == p) score += 10_000.0
        score += jaccard(coreTokens(a), coreTokens(p)) * 1_000.0
        return score
    }

    private fun normalizeIcon(app: AppInfo, fallbackIconUrl: String): AppInfo {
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
                Log.w(TAG, "Ignoring corrupt arcade crossmatch cache: ${err.message}")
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
                Log.w(TAG, "Failed persisting arcade crossmatch cache: ${err.message}")
            }
        }
    }

    private fun buildCacheKey(lockup: ArcadeAppleLockup, cleanTitle: String): String =
        if (lockup.bundleId.isNotBlank()) {
            "b:${lockup.bundleId.lowercase(Locale.US)}"
        } else {
            "t:${normalizeTitle(cleanTitle)}"
        }

    companion object {
        private const val TAG = "ArcadeCrossMatch"
        private const val CACHE_FILE_NAME = "apple_arcade_crossmatch_v3.json"
        private const val NOT_FOUND_SENTINEL = "NOT_FOUND"
        private val HIT_TTL_MS = TimeUnit.DAYS.toMillis(7)
        private val MISS_TTL_MS = TimeUnit.HOURS.toMillis(6)
        private const val MAX_CONCURRENT_LOOKUPS = 8
        private const val PER_ITEM_TIMEOUT_MS = 5_000L

        private val KNOWN_ARCADE_EXCLUSIVES: Set<String> = setOf(
            "sneaky sasquatch",
            "hello kitty island adventure",
            "sonic dream team",
            "what the car",
            "what the golf",
            "what the clash",
            "nba 2k27 arcade edition",
            "nba 2k26 arcade edition",
            "nba 2k25 arcade edition",
            "angry birds reloaded",
            "spongebob patty pursuit",
            "spongebob patty pursuit 2",
            "katamari damacy rolling live",
            "solitaire ish",
            "solitaireish",
            "powerwash simulator",
            "nfl retro bowl 26",
            "nfl retro bowl 25",
            "outlanders",
            "outlanders 2",
            "fantasian",
            "tamagotchi adventure kingdom",
            "disney dreamlight valley arcade edition",
            "pga tour pro golf",
            "pusheen s place",
            "crossy road rush",
            "plants vs zombies replanted"
        )

        private val VERIFIED_ANDROID_ALIASES: Map<String, String> = mapOf(
            "4 pics 1 word" to "de.lotumapps.vibe",
            "asphalt 8 airborne" to "com.gameloft.android.ANMP.GloftA8HM",
            "balatro" to "com.playstack.balatro.android",
            "block blast" to "com.block.juggle",
            "bloons td 6" to "com.ninjakiwi.bloonstd6",
            "creatures of the deep" to "pl.idreams.cotd",
            "crossy road" to "com.yodo1.crossyroad",
            "dead cells" to "com.playdigious.deadcells.mobile",
            "doraemon dorayaki shop story" to "net.kairosoft.android.dorayaki",
            "dredge" to "com.BlackSaltGames.DREDGE",
            "flow free" to "com.bigduckgames.flow",
            "food stylist design game" to "com.zeste.foodstylist",
            "fruit ninja classic" to "com.halfbrick.fruitninja",
            "getting over it" to "com.noodlecake.gettingoverit",
            "goat simulator" to "com.coffeestainstudios.goatsimulator",
            "good pizza great pizza" to "com.tapblaze.pizzabusiness",
            "grand mountain adventure" to "com.toppluva.grandmountain",
            "gris" to "com.devolver.grispaid",
            "hill climb racing" to "com.fingersoft.hillclimb",
            "jetpack joyride" to "com.halfbrick.jetpackjoyride",
            "kami 2" to "com.stateofplaygames.kami2",
            "lego duplo world" to "com.storytoys.legoduploworld.free.android.googleplay",
            "limbo" to "com.playdead.limbo.full",
            "lost in play" to "com.snapbreak.lip",
            "mini metro" to "nz.co.codepoint.minimetro",
            "monument valley" to "com.ustwo.monumentvalley",
            "monument valley 2" to "com.ustwo.monumentvalley2",
            "my talking angela 2" to "com.outfit7.mytalkingangela2",
            "my talking tom friends" to "com.outfit7.mytalkingtomfriends",
            "naruto ultimate ninja storm" to "com.bandainamcoent.ultimateninjastorm",
            "pac man 256" to "eu.bandainamcoent.pacman256",
            "plants vs zombies" to "com.ea.game.pvzfree_row",
            "pocket city 2" to "com.codebrewgames.pocketcity2",
            "potion punch 2" to "com.monstronauts.potionpunch2",
            "prince of persia lost crown" to "com.ubisoft.princeofpersia.thelostcrown.mobile.action.adventure.platform",
            "retro bowl" to "com.newstargames.retrobowl",
            "retro goal" to "com.newstargames.retrogoal",
            "rodeo stampede" to "com.yodo1.rodeo.safari",
            "slay the spire" to "com.humble.SlayTheSpire",
            "snake io" to "com.amelosinteractive.snake",
            "sniper 3d" to "com.fungames.sniper3d",
            "solitaire by mobilityware" to "com.mobilityware.solitaire",
            "sonic dash" to "com.sega.sonicdash",
            "stardew valley" to "com.chucklefish.stardewvalley",
            "subway surfers" to "com.kiloo.subwaysurf",
            "sudoku by mobilityware" to "com.mobilityware.sudoku",
            "temple run" to "com.imangi.templerun",
            "terraria" to "com.and.games505.TerrariaPaid",
            "the battle of polytopia" to "air.com.midjiwan.polytopia",
            "threes" to "vo.threes.exclaim",
            "tomb of the mask" to "com.playgendary.tom",
            "touchgrind bmx 2" to "se.illusionlabs.bmx2",
            "true skate" to "com.trueaxis.trueskate",
            "vampire survivors" to "com.poncle.vampiresurvivors",
            "water sort puzzle get color" to "com.gma.water.sort.puzzle",
            "zen koi pro" to "air.com.landsharkgames.zenkoipro"
        )

        private val COMBINING_DIACRITICS = Regex("\\p{InCombiningDiacriticalMarks}+")
        private val GENERIC_WORDS = setOf(
            "game", "games", "mobile", "edition", "official", "free", "play",
            "the", "of", "and", "in", "to", "a", "an", "for", "hd", "3d", "2d", "arcade"
        )
        private val EDITION_AND_SEQUEL_TOKENS = setOf(
            "2", "3", "4", "5", "6", "ii", "iii", "iv", "v", "vi",
            "replanted", "reloaded", "remastered", "definitive", "directors", "cut",
            "origins", "endfield", "frontiers", "vengeance", "alliance",
            "dream", "patty", "pursuit", "rush", "playtime", "ultimate"
        )
        private val KNOCKOFF_TOKENS = listOf(
            "guide", "walkthrough", "cheats", "cheat", "wiki", "helper", "companion",
            "wallpaper", "wallpapers", "ringtone", "mod menu", "tips for", "tracker for",
            "fake call", "prank", "tips", "clone", "fan made"
        )

        private fun isAppleFirstParty(dev: String): Boolean {
            val d = dev.trim()
            return d.equals("Apple", ignoreCase = true) ||
                d.equals("Apple Inc.", ignoreCase = true) ||
                d.equals("Apple Inc", ignoreCase = true)
        }

        private fun isKnownArcadeExclusive(cleanTitle: String): Boolean {
            val norm = normalizeTitle(cleanTitle)
            if (norm.isEmpty()) return false
            return norm in KNOWN_ARCADE_EXCLUSIVES || KNOWN_ARCADE_EXCLUSIVES.any { norm.startsWith("$it ") }
        }

        private fun resolveVerifiedAlias(
            cleanTitle: String,
            bundleId: String,
            canonicalSlug: String = ""
        ): String? {
            // Strict exact normalized match ONLY — never strip distinguishing edition/subtitle words
            // (e.g. "plants vs zombies replanted" must NEVER fall back to "plants vs zombies"!)
            val norm = normalizeTitle(cleanTitle)
            if (norm.isNotEmpty()) {
                VERIFIED_ANDROID_ALIASES[norm]?.let { return it }
            }
            val slugNorm = normalizeTitle(canonicalSlug)
            if (slugNorm.isNotEmpty() && slugNorm != norm) {
                VERIFIED_ANDROID_ALIASES[slugNorm]?.let { return it }
            }
            return null
        }

        private fun isRejectedKnockoff(appleTitle: String, candidate: AppInfo): Boolean {
            val a = stripDiacritics(appleTitle).lowercase(Locale.US)
            val p = stripDiacritics(candidate.name).lowercase(Locale.US)
            val pkg = candidate.packageName.lowercase(Locale.US)
            for (tok in KNOCKOFF_TOKENS) {
                if (!a.contains(tok) && (p.contains(tok) || pkg.contains(tok))) return true
            }
            if (!a.contains(" for ") && p.contains(" for ")) return true
            return false
        }

        private fun hasMissingEditionOrSubtitleToken(
            rawAppleTitle: String,
            appleCore: List<String>,
            playCore: List<String>
        ): Boolean {
            val playSet = playCore.toSet()
            // 1. Any edition/remake/sequel token in Apple's title MUST exist in Play's title
            if (appleCore.any { it in EDITION_AND_SEQUEL_TOKENS && it !in playSet }) {
                return true
            }
            // 2. Any distinguishing subtitle after ':' or '–'/'—' (1..3 non-generic words) MUST appear in Play's title
            val sepIdx = rawAppleTitle.indexOfAny(charArrayOf(':', '–', '—'))
            if (sepIdx > 0 && sepIdx < rawAppleTitle.lastIndex) {
                val subTokens = coreTokens(normalizeTitle(rawAppleTitle.substring(sepIdx + 1)))
                if (subTokens.size in 1..3 && subTokens.none { it in playSet }) {
                    return true
                }
            }
            return false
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
