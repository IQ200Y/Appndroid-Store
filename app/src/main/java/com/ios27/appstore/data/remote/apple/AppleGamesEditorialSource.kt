package com.ios27.appstore.data.remote.apple

import android.content.Context
import android.util.Log
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.StoreTextSanitizer
import com.ios27.appstore.data.model.cleanDisplayName
import com.ios27.appstore.data.model.isGameOnly
import com.ios27.appstore.data.model.showcasePopularityScore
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
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/**
 * Fetches, parses, and caches live Apple App Store **Games** editorial hero cards
 * and in-app game events across 5 live English Apple storefronts in parallel:
 * 1. US Games (`https://apps.apple.com/us/iphone/games`)
 * 2. UK Games (`https://apps.apple.com/gb/iphone/games`)
 * 3. AU Games (`https://apps.apple.com/au/iphone/games`)
 * 4. CA Games (`https://apps.apple.com/ca/iphone/games`)
 * 5. US Today (`https://apps.apple.com/us/iphone/today`, strictly game-filtered)
 *
 * Caching strategy:
 * - Memory cache (`6h` fresh TTL)
 * - Atomic disk cache (`apple_editorial_games_v1.json`, `6h` fresh TTL)
 * - Stale disk fallback (`48h` TTL) when offline.
 */
class AppleGamesEditorialSource internal constructor(
    private val cacheDir: File,
    private val httpClient: OkHttpClient = NetworkModule.fastOkHttpClient,
    private val storefrontSpecs: List<StorefrontSpec> = STOREFRONT_SPECS,
    private val nowMs: () -> Long = { System.currentTimeMillis() }
) {
    constructor(context: Context) : this(context.applicationContext.cacheDir)

    internal data class StorefrontSpec(
        val url: String,
        val isGamesStorefront: Boolean
    )

    private val cacheFile: File get() = File(cacheDir, CACHE_FILE_NAME)
    private val fetchMutex = Mutex()

    @Volatile
    private var memoryCache: AppleEditorialFeed? = null

    /**
     * Returns the live or cached game [AppleEditorialFeed]. Never throws: falls back to
     * stale disk cache (< 48h) or an empty [AppleEditorialFeed] when offline.
     */
    suspend fun fetchFeed(forceRefresh: Boolean = false): AppleEditorialFeed = withContext(Dispatchers.IO) {
        fetchMutex.withLock {
            val currentMs = nowMs()
            if (!forceRefresh) {
                memoryCache
                    ?.takeIf { it.isPopulated() && isWithinTtl(it.fetchedAtMs, currentMs, CACHE_TTL_MS) }
                    ?.let { return@withLock it }

                readDiskCache()
                    ?.takeIf { it.isPopulated() && isWithinTtl(it.fetchedAtMs, currentMs, CACHE_TTL_MS) }
                    ?.let { disk ->
                        memoryCache = disk
                        return@withLock disk
                    }
            }

            val parsedFeeds = coroutineScope {
                storefrontSpecs.map { spec ->
                    async(Dispatchers.IO) {
                        fetchSingleStorefront(spec)
                    }
                }.awaitAll().filterNotNull()
            }

            val merged = mergeFeeds(parsedFeeds, fetchedAtMs = nowMs())
            if (merged.isPopulated()) {
                memoryCache = merged
                writeDiskCacheAtomically(merged)
                runCatching {
                    Log.d(
                        TAG,
                        "Fetched Apple Games editorial (${parsedFeeds.size}/${storefrontSpecs.size} storefronts): " +
                            "${merged.heroes.size} heroes, ${merged.events.size} events"
                    )
                }
                return@withLock merged
            }

            val staleDisk = readDiskCache()
                ?.takeIf { it.isPopulated() && isWithinTtl(it.fetchedAtMs, nowMs(), STALE_FALLBACK_TTL_MS) }
            if (staleDisk != null) {
                memoryCache = staleDisk
                return@withLock staleDisk
            }

            val staleMemory = memoryCache
                ?.takeIf { it.isPopulated() && isWithinTtl(it.fetchedAtMs, nowMs(), STALE_FALLBACK_TTL_MS) }
            staleMemory ?: AppleEditorialFeed()
        }
    }

    private fun fetchSingleStorefront(spec: StorefrontSpec): AppleEditorialFeed? = runCatching {
        val request = Request.Builder()
            .url(spec.url)
            .header("User-Agent", DESKTOP_CHROME_USER_AGENT)
            .header("Accept", ACCEPT_HTML_HEADER)
            .header("Accept-Language", ACCEPT_LANGUAGE_HEADER)
            .get()
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                error("Apple storefront ${spec.url} HTTP ${response.code}")
            }
            val html = response.body.string()
            if (html.isBlank()) error("Empty Apple storefront HTML response for ${spec.url}")
            parseHtml(
                html = html,
                isGamesStorefront = spec.isGamesStorefront,
                fetchedAtMs = nowMs()
            )
        }
    }.onFailure { err ->
        runCatching { Log.w(TAG, "Apple Games editorial fetch failed for ${spec.url}: ${err.message}") }
    }.getOrNull()

    fun getCachedFeedOrNull(): AppleEditorialFeed? {
        val currentMs = nowMs()
        memoryCache
            ?.takeIf { it.isPopulated() && isWithinTtl(it.fetchedAtMs, currentMs, CACHE_TTL_MS) }
            ?.let { return it }

        val disk = readDiskCache()
            ?.takeIf { it.isPopulated() && isWithinTtl(it.fetchedAtMs, currentMs, CACHE_TTL_MS) }
            ?: return null
        memoryCache = disk
        return disk
    }

    fun invalidateCache() {
        memoryCache = null
        runCatching {
            if (cacheFile.exists()) {
                cacheFile.delete()
            }
        }
    }

    private fun readDiskCache(): AppleEditorialFeed? = runCatching {
        val file = cacheFile
        if (!file.exists() || !file.isFile) return null
        val raw = file.readText(Charsets.UTF_8)
        if (raw.isBlank()) return null
        deserializeFeed(raw)
    }.getOrNull()

    private fun writeDiskCacheAtomically(feed: AppleEditorialFeed) {
        runCatching {
            cacheDir.mkdirs()
            val target = cacheFile
            val tmp = File(cacheDir, "${CACHE_FILE_NAME}.tmp")
            tmp.writeText(serializeFeed(feed), Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }
    }

    private fun AppleEditorialFeed.isPopulated(): Boolean =
        heroes.isNotEmpty() || events.isNotEmpty()

    companion object {
        private const val TAG = "AppleGamesEditorial"
        private const val CACHE_FILE_NAME = "apple_editorial_games_v1.json"

        const val US_GAMES_URL = "https://apps.apple.com/us/iphone/games"
        const val GB_GAMES_URL = "https://apps.apple.com/gb/iphone/games"
        const val AU_GAMES_URL = "https://apps.apple.com/au/iphone/games"
        const val CA_GAMES_URL = "https://apps.apple.com/ca/iphone/games"
        const val US_TODAY_URL = "https://apps.apple.com/us/iphone/today"

        internal val STOREFRONT_SPECS: List<StorefrontSpec> = listOf(
            StorefrontSpec(US_GAMES_URL, isGamesStorefront = true),
            StorefrontSpec(GB_GAMES_URL, isGamesStorefront = true),
            StorefrontSpec(AU_GAMES_URL, isGamesStorefront = true),
            StorefrontSpec(CA_GAMES_URL, isGamesStorefront = true),
            StorefrontSpec(US_TODAY_URL, isGamesStorefront = false)
        )

        const val CACHE_TTL_MS = AppleEditorialSource.CACHE_TTL_MS
        const val STALE_FALLBACK_TTL_MS = AppleEditorialSource.STALE_FALLBACK_TTL_MS

        private val HTML_BR_REGEX = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
        private val WHITESPACE_REGEX = Regex("\\s+")

        private const val DESKTOP_CHROME_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"
        private const val ACCEPT_HTML_HEADER =
            "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
        private const val ACCEPT_LANGUAGE_HEADER = "en-US,en;q=0.9"

        private val EXTRA_TODAY_GAME_DEV_TOKENS = listOf(
            "scopely", "pikpok", "hello games", "playdigious", "rusty lake",
            "deck13", "bart bonte", "moya labs", "mantita games", "doborog",
            "ironhide", "red bull", "tactile games", "playrix", "kabam",
            "asantee", "activision", "tencent", "devolver", "raw fury",
            "klei", "supergiant", "chucklef", "poncle", "ustwo", "ninjakiwi",
            "imangi", "halfbrick", "kiloo", "nekki", "zeptolab", "fingersoft",
            "miniclip", "robtop", "playstack", "2k"
        )

        private val EXTRA_TODAY_GAME_TOKENS = listOf(
            "walking game", "tower defense", "survival crafting", "elevator sim",
            "city builder", "card battler", "arpg", "roguelite", "roguelike",
            "tomb raider", "pokemon", "pokémon", "pikmin", "clash of clans",
            "clash royale", "brawl stars", "call of duty", "roblox", "minecraft",
            "honkai", "genshin", "zenless", "star wars", "disney magic",
            "magic rampage", "contest of champions", "no man's sky", "don't starve",
            "barbie", "gossip harbor", "singing monsters", "kingdom rush",
            "township", "jurassic world", "dirt bike", "golf clash",
            "toca boca", "wwe supercard", "ea sports fc"
        )

        private val NON_GAME_EXPLICIT_GENRES = setOf(
            "utilities", "productivity", "finance", "health & fitness", "medical",
            "shopping", "food & drink", "photo & video", "social networking",
            "navigation", "travel", "news", "weather", "business", "developer tools",
            "reference", "books", "music", "lifestyle", "entertainment"
        )

        private val NON_GAME_TODAY_EXCLUDES = listOf(
            "youtube", "apple tv", "peacock", "flighty", "tripsy", "mimo",
            "hypelist", "mela", "netflix", "spotify", "instagram", "whatsapp",
            "tiktok", "duolingo", "lightroom", "canva", "chatgpt", "claude"
        )

        fun parseHtml(
            html: String,
            isGamesStorefront: Boolean = true,
            fetchedAtMs: Long = System.currentTimeMillis()
        ): AppleEditorialFeed {
            val json = AppleEditorialSource.extractSerializedServerDataJson(html)
                ?: return AppleEditorialFeed(fetchedAtMs = fetchedAtMs)
            return parseSerializedServerData(json, isGamesStorefront, fetchedAtMs)
        }

        fun parseSerializedServerData(
            json: String,
            isGamesStorefront: Boolean = true,
            fetchedAtMs: Long = System.currentTimeMillis()
        ): AppleEditorialFeed {
            if (json.isBlank()) return AppleEditorialFeed(fetchedAtMs = fetchedAtMs)
            val root = runCatching { JsonParser.parseString(json) }.getOrNull()
                ?: return AppleEditorialFeed(fetchedAtMs = fetchedAtMs)

            val topEntries: List<JsonObject> = when {
                root.isJsonObject -> {
                    val obj = root.asJsonObject
                    val dataArray = obj.array("data")
                    when {
                        dataArray != null -> dataArray.mapNotNull { it.asObjOrNull() }
                        obj.has("shelves") -> listOf(obj)
                        else -> emptyList()
                    }
                }
                root.isJsonArray -> root.asJsonArray.mapNotNull { it.asObjOrNull() }
                else -> emptyList()
            }

            val heroes = ArrayList<AppleEditorialHeroItem>()
            val events = ArrayList<AppleEditorialEventItem>()
            val seenHeroKeys = HashSet<String>()
            val seenEventKeys = HashSet<String>()

            for (entry in topEntries) {
                val shelves = entry.obj("data")?.array("shelves") ?: entry.array("shelves") ?: continue
                for (shelfElem in shelves) {
                    val shelf = shelfElem.asObjOrNull() ?: continue
                    val contentType = shelf.str("contentType")
                    val items = shelf.array("items") ?: continue
                    when (contentType) {
                        "editorialCard" -> parseEditorialShelf(
                            items = items,
                            isGamesStorefront = isGamesStorefront,
                            heroesOut = heroes,
                            eventsOut = events,
                            seenHeroKeys = seenHeroKeys,
                            seenEventKeys = seenEventKeys
                        )
                        "appPromotion" -> parsePromotionShelf(
                            items = items,
                            isGamesStorefront = isGamesStorefront,
                            out = events,
                            seenEventKeys = seenEventKeys
                        )
                        "todayCard" -> parseTodayShelf(
                            items = items,
                            isGamesStorefront = isGamesStorefront,
                            heroesOut = heroes,
                            eventsOut = events,
                            seenHeroKeys = seenHeroKeys,
                            seenEventKeys = seenEventKeys
                        )
                    }
                }
            }

            return AppleEditorialFeed(
                heroes = heroes,
                events = events,
                fetchedAtMs = fetchedAtMs
            )
        }

        internal fun mergeFeeds(
            feeds: List<AppleEditorialFeed>,
            fetchedAtMs: Long
        ): AppleEditorialFeed {
            if (feeds.isEmpty()) return AppleEditorialFeed(fetchedAtMs = fetchedAtMs)
            val mergedHeroes = ArrayList<AppleEditorialHeroItem>()
            val seenHeroKeys = HashSet<String>()
            val mergedEvents = ArrayList<AppleEditorialEventItem>()
            val eventIndexByAppKey = HashMap<String, Int>()
            val seenEventKeys = HashSet<String>()

            for (feed in feeds) {
                for (hero in feed.heroes) {
                    if (hero.artworkUrl.isBlank()) continue
                    val key = normalizeDedupName(cleanDisplayName(hero.appName))
                    if (key.isEmpty() || !seenHeroKeys.add(key)) continue
                    mergedHeroes += hero
                }
                for (event in feed.events) {
                    if (event.artworkUrl.isBlank()) continue
                    val appKey = normalizeDedupName(cleanDisplayName(event.appName))
                    if (appKey.isEmpty()) continue
                    val eventKey = "$appKey|${normalizeDedupName(event.title)}"
                    if (!seenEventKeys.add(eventKey)) continue

                    val existingIdx = eventIndexByAppKey[appKey]
                    if (existingIdx == null) {
                        eventIndexByAppKey[appKey] = mergedEvents.size
                        mergedEvents += event
                    } else if (
                        event.statusEyebrow.contains("HAPPENING NOW", ignoreCase = true) &&
                        !mergedEvents[existingIdx].statusEyebrow.contains("HAPPENING NOW", ignoreCase = true)
                    ) {
                        mergedEvents[existingIdx] = event
                    }
                }
            }

            return AppleEditorialFeed(
                heroes = mergedHeroes,
                events = mergedEvents,
                fetchedAtMs = fetchedAtMs
            )
        }

        private fun parseEditorialShelf(
            items: JsonArray,
            isGamesStorefront: Boolean,
            heroesOut: MutableList<AppleEditorialHeroItem>,
            eventsOut: MutableList<AppleEditorialEventItem>,
            seenHeroKeys: MutableSet<String>,
            seenEventKeys: MutableSet<String>
        ) {
            for (elem in items) {
                val item = elem.asObjOrNull() ?: continue
                val lockup = item.obj("lockup") ?: continue
                if (isArcadeExclusive(lockup, cleanAppleText(item.str("caption")))) continue

                val appName = cleanAppleText(lockup.str("title"))
                val developerName = cleanAppleText(lockup.str("developerName"))
                val iosBundleId = cleanAppleText(lockup.str("bundleId"))
                val lockupSubtitle = cleanAppleText(lockup.str("subtitle"))
                val rawHeadline = cleanAppleText(item.str("title"))
                val rawItemSubtitle = cleanAppleText(item.str("subtitle"))
                val rawCaption = cleanAppleText(item.str("caption"))
                val eyebrow = rawCaption.uppercase(Locale.US).ifBlank { "FEATURED" }
                val genres = extractGenres(lockup)

                val (headline, subtitle) = if (
                    rawItemSubtitle.isNotBlank() &&
                    cleanDisplayName(rawHeadline).equals(cleanDisplayName(appName), ignoreCase = true)
                ) {
                    rawItemSubtitle to lockupSubtitle.ifBlank { rawItemSubtitle }
                } else {
                    rawHeadline to rawItemSubtitle.ifBlank { lockupSubtitle }
                }

                if (appName.isBlank() || headline.isBlank()) continue
                if (!isGameCardEligible(
                        isGamesStorefront = isGamesStorefront,
                        appName = appName,
                        developerName = developerName,
                        lockupSubtitle = lockupSubtitle,
                        caption = eyebrow,
                        headline = "$headline $subtitle",
                        genres = genres
                    )
                ) {
                    continue
                }

                val artworkNode = item.obj("artwork") ?: item.obj("video")?.obj("preview")
                val artworkUrl = AppleEditorialSource.resolveMzStaticUrl(
                    template = artworkNode?.str("template"),
                    width = 1280,
                    height = 720,
                    crop = "sr",
                    format = "webp"
                ) ?: continue
                val artworkBgColorArgb = parseRgbColorArgb(artworkNode?.obj("backgroundColor"))

                val clickPage = cleanAppleText(item.obj("clickAction")?.str("page"))
                val isEventCard = clickPage.equals("appEventDetail", ignoreCase = true) ||
                    isStrictEventEyebrow(eyebrow)

                val dedupKey = normalizeDedupName(cleanDisplayName(appName))
                if (dedupKey.isEmpty()) continue

                if (isEventCard) {
                    val eventKey = "$dedupKey|${normalizeDedupName(headline)}"
                    if (seenEventKeys.add(eventKey)) {
                        val (statusLabel, eventKind) = resolveEventLabels(rawCaption = eyebrow)
                        eventsOut += AppleEditorialEventItem(
                            statusEyebrow = statusLabel,
                            badge = eventKind,
                            title = headline,
                            subtitle = subtitle,
                            appName = appName,
                            developerName = developerName,
                            iosBundleId = iosBundleId,
                            artworkUrl = artworkUrl,
                            artworkBgColorArgb = artworkBgColorArgb
                        )
                    }
                } else if (seenHeroKeys.add(dedupKey)) {
                    heroesOut += AppleEditorialHeroItem(
                        eyebrow = eyebrow,
                        headline = headline,
                        subtitle = subtitle,
                        appName = appName,
                        developerName = developerName,
                        iosBundleId = iosBundleId,
                        artworkUrl = artworkUrl,
                        artworkBgColorArgb = artworkBgColorArgb
                    )
                }
            }
        }

        private fun parseTodayShelf(
            items: JsonArray,
            isGamesStorefront: Boolean,
            heroesOut: MutableList<AppleEditorialHeroItem>,
            eventsOut: MutableList<AppleEditorialEventItem>,
            seenHeroKeys: MutableSet<String>,
            seenEventKeys: MutableSet<String>
        ) {
            for (elem in items) {
                val item = elem.asObjOrNull() ?: continue
                val overlay = item.obj("overlay")
                val overlayKind = cleanAppleText(overlay?.str("\$kind"))
                if (overlayKind.equals("TodayCardLockupListOverlay", ignoreCase = true)) continue

                val lockup = overlay?.obj("lockup") ?: item.obj("lockup") ?: continue
                val rawHeading = cleanAppleText(item.str("heading")).ifBlank { cleanAppleText(item.str("caption")) }
                if (isArcadeExclusive(lockup, rawHeading)) continue

                val appName = cleanAppleText(lockup.str("title"))
                val developerName = cleanAppleText(lockup.str("developerName"))
                val iosBundleId = cleanAppleText(lockup.str("bundleId"))
                val lockupSubtitle = cleanAppleText(lockup.str("subtitle"))
                val rawTitle = cleanAppleText(item.str("title"))
                val inlineDesc = cleanAppleText(item.str("inlineDescription")).ifBlank { cleanAppleText(item.str("subtitle")) }
                val genres = extractGenres(lockup)

                val isGameOfDayTitle = rawTitle.equals("GAME OF THE DAY", ignoreCase = true)
                val isAppOfDayTitle = rawTitle.equals("APP OF THE DAY", ignoreCase = true)
                if (isAppOfDayTitle) continue

                val eyebrow = when {
                    rawHeading.isNotBlank() -> rawHeading.uppercase(Locale.US)
                    isGameOfDayTitle -> "GAME OF THE DAY"
                    else -> "FEATURED"
                }

                if (appName.isBlank()) continue
                if (!isGameCardEligible(
                        isGamesStorefront = isGamesStorefront,
                        appName = appName,
                        developerName = developerName,
                        lockupSubtitle = lockupSubtitle,
                        caption = eyebrow,
                        headline = "$rawTitle $inlineDesc",
                        genres = genres
                    )
                ) {
                    continue
                }

                val media = item.obj("media")
                val mediaKind = cleanAppleText(media?.str("kind"))
                val artworkNode = media?.array("artworks")?.firstOrNull()?.asObjOrNull()
                    ?: media?.array("videos")?.firstOrNull()?.asObjOrNull()?.obj("preview")
                    ?: item.obj("artwork")
                    ?: item.obj("video")?.obj("preview")
                val artworkUrl = AppleEditorialSource.resolveMzStaticUrl(
                    template = artworkNode?.str("template"),
                    width = 1280,
                    height = 720,
                    crop = "sr",
                    format = "webp"
                ) ?: continue
                val artworkBgColorArgb = parseRgbColorArgb(artworkNode?.obj("backgroundColor"))

                val headline = when {
                    isGameOfDayTitle -> inlineDesc.ifBlank { lockupSubtitle.ifBlank { appName } }
                    cleanDisplayName(rawTitle).equals(cleanDisplayName(appName), ignoreCase = true) && inlineDesc.isNotBlank() -> inlineDesc
                    rawTitle.isNotBlank() -> rawTitle
                    else -> inlineDesc.ifBlank { appName }
                }
                val subtitle = inlineDesc.ifBlank { lockupSubtitle }

                val dedupKey = normalizeDedupName(cleanDisplayName(appName))
                if (dedupKey.isEmpty()) continue

                val isEventCard = mediaKind.equals("appEvent", ignoreCase = true) ||
                    isStrictEventEyebrow(eyebrow)

                if (isEventCard) {
                    val eventKey = "$dedupKey|${normalizeDedupName(headline)}"
                    if (seenEventKeys.add(eventKey)) {
                        val (statusLabel, eventKind) = resolveEventLabels(rawCaption = eyebrow)
                        eventsOut += AppleEditorialEventItem(
                            statusEyebrow = statusLabel,
                            badge = eventKind,
                            title = headline,
                            subtitle = subtitle.ifBlank { lockupSubtitle },
                            appName = appName,
                            developerName = developerName,
                            iosBundleId = iosBundleId,
                            artworkUrl = artworkUrl,
                            artworkBgColorArgb = artworkBgColorArgb
                        )
                    }
                } else if (seenHeroKeys.add(dedupKey)) {
                    heroesOut += AppleEditorialHeroItem(
                        eyebrow = eyebrow,
                        headline = headline,
                        subtitle = lockupSubtitle.ifBlank { inlineDesc },
                        appName = appName,
                        developerName = developerName,
                        iosBundleId = iosBundleId,
                        artworkUrl = artworkUrl,
                        artworkBgColorArgb = artworkBgColorArgb
                    )
                }
            }
        }

        private fun parsePromotionShelf(
            items: JsonArray,
            isGamesStorefront: Boolean,
            out: MutableList<AppleEditorialEventItem>,
            seenEventKeys: MutableSet<String>
        ) {
            for (elem in items) {
                val item = elem.asObjOrNull() ?: continue
                val lockup = item.obj("lockup") ?: continue
                if (isArcadeExclusive(lockup, cleanAppleText(item.str("kind")))) continue

                val appName = cleanAppleText(lockup.str("title"))
                val developerName = cleanAppleText(lockup.str("developerName"))
                val iosBundleId = cleanAppleText(lockup.str("bundleId"))
                val lockupSubtitle = cleanAppleText(lockup.str("subtitle"))
                val title = cleanAppleText(item.str("title"))
                val subtitle = cleanAppleText(item.str("subtitle")).ifBlank { lockupSubtitle }
                val genres = extractGenres(lockup)

                if (appName.isBlank() || title.isBlank()) continue
                if (!isGameCardEligible(
                        isGamesStorefront = isGamesStorefront,
                        appName = appName,
                        developerName = developerName,
                        lockupSubtitle = lockupSubtitle,
                        caption = "",
                        headline = title,
                        genres = genres
                    )
                ) {
                    continue
                }

                val moduleArtwork = item.obj("moduleArtwork")
                val videoPreview = item.obj("moduleVideo")?.obj("preview")
                val primaryUrl = AppleEditorialSource.resolveMzStaticUrl(moduleArtwork?.str("template"))
                val (artworkUrl, chosenNode) = if (primaryUrl != null) {
                    primaryUrl to moduleArtwork
                } else {
                    val fallbackUrl = AppleEditorialSource.resolveMzStaticUrl(videoPreview?.str("template"))
                        ?: continue
                    fallbackUrl to videoPreview
                }
                val artworkBgColorArgb = parseRgbColorArgb(chosenNode?.obj("backgroundColor"))

                val badgeKind = cleanAppleText(item.str("appEventBadgeKind"))
                val formattedDateTexts = extractFormattedDateTexts(item.array("formattedDates"))
                val rawKind = cleanAppleText(item.str("kind")).uppercase(Locale.US)
                val rawStatus = resolveEventStatusEyebrow(badgeKind, formattedDateTexts)
                val eventKind = normalizeEventKind(rawKind.ifBlank { "SPECIAL EVENT" })
                val statusLabel = if (rawStatus.equals(eventKind, ignoreCase = true)) {
                    "HAPPENING NOW"
                } else {
                    rawStatus
                }

                val eventDedupKey = "${normalizeDedupName(cleanDisplayName(appName))}|${normalizeDedupName(title)}"
                if (!seenEventKeys.add(eventDedupKey)) continue

                out += AppleEditorialEventItem(
                    statusEyebrow = statusLabel,
                    badge = eventKind,
                    title = title,
                    subtitle = subtitle,
                    appName = appName,
                    developerName = developerName,
                    iosBundleId = iosBundleId,
                    artworkUrl = artworkUrl,
                    artworkBgColorArgb = artworkBgColorArgb
                )
            }
        }

        private fun isArcadeExclusive(lockup: JsonObject, caption: String): Boolean {
            val offerType = cleanAppleText(lockup.obj("offerDisplayProperties")?.str("offerType"))
            if (offerType.equals("arcadeApp", ignoreCase = true)) return true
            val upperCaption = caption.uppercase(Locale.US)
            if (upperCaption.contains("APPLE ARCADE")) return true
            val title = cleanAppleText(lockup.str("title"))
            return title.endsWith("+") && upperCaption.contains("ARCADE")
        }

        private fun isGameCardEligible(
            isGamesStorefront: Boolean,
            appName: String,
            developerName: String,
            lockupSubtitle: String,
            caption: String,
            headline: String,
            genres: List<String>
        ): Boolean {
            val lowerApp = appName.lowercase(Locale.US)
            if (NON_GAME_TODAY_EXCLUDES.any { lowerApp.contains(it) }) return false

            if (genres.isNotEmpty()) {
                val hasGameGenre = genres.any { g ->
                    val low = g.lowercase(Locale.US)
                    low == "game" || low == "games" || low == "6014" || low.contains("games")
                }
                if (hasGameGenre) return true
                val hasExplicitNonGameGenre = genres.all { g -> g.lowercase(Locale.US) in NON_GAME_EXPLICIT_GENRES }
                if (hasExplicitNonGameGenre) return false
            }

            if (isGamesStorefront) {
                return true
            }

            // `/us/iphone/today` carries mixed apps & games: strictly require a strong game signal.
            if (AppleEditorialSource.isLikelyGame(
                    appName = appName,
                    developerName = developerName,
                    lockupSubtitle = lockupSubtitle,
                    caption = caption,
                    headline = headline,
                    genres = genres
                )
            ) {
                return true
            }

            val lowerCap = caption.lowercase(Locale.US)
            if (lowerCap == "incredible indie" || lowerCap == "game of the day" || lowerCap == "games we love") {
                return true
            }
            val lowerDev = developerName.lowercase(Locale.US)
            if (EXTRA_TODAY_GAME_DEV_TOKENS.any { lowerDev.contains(it) }) return true

            val combined = "$lowerApp ${lockupSubtitle.lowercase(Locale.US)} ${headline.lowercase(Locale.US)}"
            return EXTRA_TODAY_GAME_TOKENS.any { combined.contains(it) }
        }

        private fun isStrictEventEyebrow(eyebrow: String): Boolean {
            val upper = eyebrow.uppercase(Locale.US)
            return upper.contains("EVENT") ||
                upper.contains("LIMITED") ||
                upper.contains("SEASON") ||
                upper.contains("COMPETITION") ||
                upper.contains("TOURNAMENT") ||
                upper.contains("CHALLENGE") ||
                upper.contains("PREMIERE")
        }

        private fun resolveEventLabels(rawCaption: String): Pair<String, String> {
            val upper = rawCaption.uppercase(Locale.US)
            val eventKind = normalizeEventKind(upper)
            val statusLabel = when {
                upper.contains("SEASON") && !eventKind.equals("NEW SEASON", ignoreCase = true) -> "NEW SEASON"
                upper.contains("NEW FEATURES") || upper.contains("MAJOR UPDATE") || upper.contains("UPDATE") ||
                    upper.contains("AVAILABLE") -> "NOW AVAILABLE"
                else -> "HAPPENING NOW"
            }
            val finalStatus = if (statusLabel.equals(eventKind, ignoreCase = true)) "HAPPENING NOW" else statusLabel
            return finalStatus to eventKind
        }

        private fun normalizeEventKind(rawKind: String): String {
            val upper = rawKind.uppercase(Locale.US)
            return when {
                upper.contains("MAJOR UPDATE") || upper == "NEW UPDATE" || upper == "NEW FEATURES" -> "MAJOR UPDATE"
                upper.contains("SEASON") -> "NEW SEASON"
                upper.contains("COMPETITION") || upper.contains("TOURNAMENT") -> "COMPETITION"
                upper.contains("ANNIVERSARY") -> "SPECIAL EVENT"
                upper.contains("LIMITED") || upper.contains("SPECIAL") || upper.contains("IN-GAME") -> "SPECIAL EVENT"
                upper.contains("LIVE") -> "LIVE EVENT"
                upper.isNotBlank() && upper != "FEATURED" && upper != "GAMES WE LOVE" -> upper
                else -> "LIVE EVENT"
            }
        }

        private fun resolveEventStatusEyebrow(
            badgeKind: String,
            formattedDateTexts: List<String>
        ): String {
            return when (badgeKind.lowercase(Locale.US)) {
                "happening" -> "HAPPENING NOW"
                "available" -> "NOW AVAILABLE"
                else -> {
                    val liveLabel = formattedDateTexts.firstOrNull { text ->
                        text.equals("HAPPENING NOW", ignoreCase = true) ||
                            text.equals("NOW AVAILABLE", ignoreCase = true)
                    }
                    val dateLabel = liveLabel ?: formattedDateTexts.firstOrNull { text ->
                        text.isNotBlank() && !text.equals("EVENT ENDED", ignoreCase = true)
                    }
                    dateLabel?.uppercase(Locale.US) ?: "HAPPENING NOW"
                }
            }
        }

        private fun extractFormattedDateTexts(arr: JsonArray?): List<String> {
            if (arr == null) return emptyList()
            val out = ArrayList<String>(arr.size())
            for (elem in arr) {
                val obj = elem.asObjOrNull() ?: continue
                val text = cleanAppleText(obj.str("displayText"))
                if (text.isNotEmpty()) out += text
            }
            return out
        }

        private fun extractGenres(lockup: JsonObject): List<String> {
            val arr = lockup.array("genres") ?: return emptyList()
            val out = ArrayList<String>(arr.size())
            for (elem in arr) {
                when {
                    elem.isJsonPrimitive && elem.asJsonPrimitive.isString -> {
                        val s = cleanAppleText(elem.asString)
                        if (s.isNotEmpty()) out += s
                    }
                    elem.isJsonObject -> {
                        val obj = elem.asJsonObject
                        val name = cleanAppleText(obj.str("name"))
                        val id = cleanAppleText(obj.str("genreId"))
                        if (name.isNotEmpty()) out += name
                        if (id.isNotEmpty()) out += id
                    }
                }
            }
            return out
        }

        private fun parseRgbColorArgb(obj: JsonObject?): Long? {
            if (obj == null) return null
            val r = obj.doubleOrNull("red") ?: return null
            val g = obj.doubleOrNull("green") ?: return null
            val b = obj.doubleOrNull("blue") ?: return null
            val a = obj.doubleOrNull("alpha") ?: 1.0
            val ai = (a.coerceIn(0.0, 1.0) * 255.0).roundToInt().toLong() and 0xFFL
            val ri = (r.coerceIn(0.0, 1.0) * 255.0).roundToInt().toLong() and 0xFFL
            val gi = (g.coerceIn(0.0, 1.0) * 255.0).roundToInt().toLong() and 0xFFL
            val bi = (b.coerceIn(0.0, 1.0) * 255.0).roundToInt().toLong() and 0xFFL
            return (ai shl 24) or (ri shl 16) or (gi shl 8) or bi
        }

        private fun cleanAppleText(raw: String?): String =
            if (raw.isNullOrEmpty()) "" else StoreTextSanitizer.sanitizeSingleLine(raw)

        private fun normalizeDedupName(name: String): String {
            val cleaned = cleanAppleText(name).lowercase(Locale.US)
            val sb = StringBuilder(cleaned.length)
            for (ch in cleaned) {
                if (ch in 'a'..'z' || ch in '0'..'9') sb.append(ch)
            }
            return sb.toString()
        }

        private fun isWithinTtl(cachedAtMs: Long, nowMs: Long, ttlMs: Long): Boolean =
            cachedAtMs > 0L && nowMs >= cachedAtMs && (nowMs - cachedAtMs) < ttlMs

        private fun serializeFeed(feed: AppleEditorialFeed): String {
            val root = JsonObject().apply {
                addProperty("fetchedAtMs", feed.fetchedAtMs)
                add("heroes", JsonArray().apply {
                    for (hero in feed.heroes) {
                        add(JsonObject().apply {
                            addProperty("eyebrow", hero.eyebrow)
                            addProperty("headline", hero.headline)
                            addProperty("subtitle", hero.subtitle)
                            addProperty("appName", hero.appName)
                            addProperty("developerName", hero.developerName)
                            addProperty("iosBundleId", hero.iosBundleId)
                            addProperty("artworkUrl", hero.artworkUrl)
                            if (hero.artworkBgColorArgb != null) {
                                addProperty("artworkBgColorArgb", hero.artworkBgColorArgb)
                            }
                        })
                    }
                })
                add("events", JsonArray().apply {
                    for (event in feed.events) {
                        add(JsonObject().apply {
                            addProperty("statusEyebrow", event.statusEyebrow)
                            addProperty("badge", event.badge)
                            addProperty("title", event.title)
                            addProperty("subtitle", event.subtitle)
                            addProperty("appName", event.appName)
                            addProperty("developerName", event.developerName)
                            addProperty("iosBundleId", event.iosBundleId)
                            addProperty("artworkUrl", event.artworkUrl)
                            if (event.artworkBgColorArgb != null) {
                                addProperty("artworkBgColorArgb", event.artworkBgColorArgb)
                            }
                        })
                    }
                })
            }
            return NetworkModule.gson.toJson(root)
        }

        private fun deserializeFeed(raw: String): AppleEditorialFeed? {
            val root = runCatching { JsonParser.parseString(raw) }.getOrNull()?.asObjOrNull()
                ?: return null
            val fetchedAtMs = root.longOrNull("fetchedAtMs") ?: 0L
            val heroes = root.array("heroes")?.mapNotNull { elem ->
                val obj = elem.asObjOrNull() ?: return@mapNotNull null
                val artworkUrl = obj.str("artworkUrl")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val appName = StoreTextSanitizer.sanitizeSingleLine(
                    obj.str("appName")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                ).takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val headline = StoreTextSanitizer.sanitizeSingleLine(
                    obj.str("headline")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                ).takeIf { it.isNotBlank() } ?: return@mapNotNull null
                AppleEditorialHeroItem(
                    eyebrow = StoreTextSanitizer.sanitizeSingleLine(obj.str("eyebrow").orEmpty()),
                    headline = headline,
                    subtitle = StoreTextSanitizer.sanitizeSingleLine(obj.str("subtitle").orEmpty()),
                    appName = appName,
                    developerName = StoreTextSanitizer.sanitizeSingleLine(obj.str("developerName").orEmpty()),
                    iosBundleId = obj.str("iosBundleId").orEmpty(),
                    artworkUrl = artworkUrl,
                    artworkBgColorArgb = obj.longOrNull("artworkBgColorArgb")
                )
            }.orEmpty()
            val events = root.array("events")?.mapNotNull { elem ->
                val obj = elem.asObjOrNull() ?: return@mapNotNull null
                val artworkUrl = obj.str("artworkUrl")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val appName = StoreTextSanitizer.sanitizeSingleLine(
                    obj.str("appName")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                ).takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val title = StoreTextSanitizer.sanitizeSingleLine(
                    obj.str("title")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                ).takeIf { it.isNotBlank() } ?: return@mapNotNull null
                AppleEditorialEventItem(
                    statusEyebrow = StoreTextSanitizer.sanitizeSingleLine(obj.str("statusEyebrow").orEmpty()),
                    badge = StoreTextSanitizer.sanitizeSingleLine(obj.str("badge").orEmpty()),
                    title = title,
                    subtitle = StoreTextSanitizer.sanitizeSingleLine(obj.str("subtitle").orEmpty()),
                    appName = appName,
                    developerName = StoreTextSanitizer.sanitizeSingleLine(obj.str("developerName").orEmpty()),
                    iosBundleId = obj.str("iosBundleId").orEmpty(),
                    artworkUrl = artworkUrl,
                    artworkBgColorArgb = obj.longOrNull("artworkBgColorArgb")
                )
            }.orEmpty()
            return AppleEditorialFeed(heroes = heroes, events = events, fetchedAtMs = fetchedAtMs)
        }

        private fun JsonElement?.asObjOrNull(): JsonObject? =
            if (this != null && this.isJsonObject) this.asJsonObject else null

        private fun JsonObject.obj(key: String): JsonObject? {
            val el = get(key) ?: return null
            return if (el.isJsonObject) el.asJsonObject else null
        }

        private fun JsonObject.array(key: String): JsonArray? {
            val el = get(key) ?: return null
            return if (el.isJsonArray) el.asJsonArray else null
        }

        private fun JsonObject.str(key: String): String? {
            val el = get(key) ?: return null
            return if (el.isJsonPrimitive && el.asJsonPrimitive.isString) el.asString else null
        }

        private fun JsonObject.doubleOrNull(key: String): Double? {
            val el = get(key) ?: return null
            return if (el.isJsonPrimitive && el.asJsonPrimitive.isNumber) {
                runCatching { el.asDouble }.getOrNull()
            } else null
        }

        private fun JsonObject.longOrNull(key: String): Long? {
            val el = get(key) ?: return null
            return if (el.isJsonPrimitive && el.asJsonPrimitive.isNumber) {
                runCatching { el.asLong }.getOrNull()
            } else null
        }
    }
}

/**
 * Cross-matches Apple Games editorial items against real Google Play Android
 * game packages with strict title, subtitle-installment, developer, bundle-brand,
 * and clone-rejection gates.
 *
 * Results (including [PlayAppSummary] metadata and `__MISS__` sentinels) are persisted on
 * disk for 7 days (`apple_games_crossmatch_v1.json`) for instant 0ms resolution, while
 * uncached items execute concurrently with `Semaphore(6)` and a 4s per-item timeout.
 */
class GameCrossMatchResolver internal constructor(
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
        maxHeroes: Int = 30,
        maxEvents: Int = 30
    ): MatchedAppleEditorial = withContext(Dispatchers.IO) {
        if (feed.heroes.isEmpty() && feed.events.isEmpty()) {
            return@withContext MatchedAppleEditorial()
        }

        ensureCacheLoaded()

        val eligiblePool = existingPool
            .asSequence()
            .filter { isGameOnly(it) }
            .distinctBy { it.packageName }
            .toList()
        val eligiblePoolByPkg = eligiblePool.associateBy { it.packageName }

        val netSemaphore = Semaphore(MAX_CONCURRENT_SEARCHES)
        val inFlight = ConcurrentHashMap<String, CompletableDeferred<AppInfo?>>()
        val cacheMutated = AtomicBoolean(false)

        fun putVerifiedCacheEntry(
            cacheKey: String,
            titleKey: String,
            app: AppInfo,
            timestampMs: Long
        ) {
            val summary = PlayAppSummary.fromAppInfo(app).copy(isGame = isGameOnly(app))
            val entry = CacheEntry(app.packageName, timestampMs, summary)
            memoryCache[cacheKey] = entry
            if (titleKey.isNotEmpty()) {
                memoryCache[titleKey] = entry
            }
            cacheMutated.set(true)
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

                // 2. 7-day memory/disk cache lookup
                val current = nowMs()
                val cached = memoryCache[cacheKey]?.takeIf { isCacheFresh(it.cachedAtMs, current) }
                    ?: titleKey.takeIf { it.isNotEmpty() }
                        ?.let { memoryCache[it] }
                        ?.takeIf { it.packageName != MISS_SENTINEL && isCacheFresh(it.cachedAtMs, current) }

                if (cached != null) {
                    if (cached.packageName == MISS_SENTINEL) {
                        newDeferred.complete(null)
                        return null
                    }
                    eligiblePoolByPkg[cached.packageName]
                        ?.takeIf { isVerifiedAndroidGameMatch(appName, developerName, iosBundleId, it) }
                        ?.let { fromPool ->
                            if (cached.summary == null) {
                                putVerifiedCacheEntry(cacheKey, titleKey, fromPool, current)
                            }
                            newDeferred.complete(fromPool)
                            return fromPool
                        }

                    cached.summary
                        ?.takeIf { it.iconUrl.isNotBlank() }
                        ?.toAppInfo()
                        ?.takeIf { isVerifiedAndroidGameMatch(appName, developerName, iosBundleId, it) }
                        ?.let { fromDiskSummary ->
                            newDeferred.complete(fromDiskSummary)
                            return fromDiskSummary
                        }

                    val lookedUp = netSemaphore.withPermit {
                        withTimeoutOrNull(PER_ITEM_TIMEOUT_MS) {
                            runCatching { lookupPackage(cached.packageName) }.getOrNull()
                        }
                    }
                    if (lookedUp != null && isVerifiedAndroidGameMatch(appName, developerName, iosBundleId, lookedUp)) {
                        putVerifiedCacheEntry(cacheKey, titleKey, lookedUp, nowMs())
                        newDeferred.complete(lookedUp)
                        return lookedUp
                    }
                    if (lookedUp == null) {
                        newDeferred.complete(null)
                        return null
                    }
                }

                // 3. Parallel bounded live Google Play lookup (with direct iosBundleId probe + search)
                val queries = buildSearchQueries(appName, developerName)
                var resolved: AppInfo? = null
                var anyNetworkSuccess = false

                netSemaphore.withPermit {
                    withTimeoutOrNull(PER_ITEM_TIMEOUT_MS) {
                        // Direct package match optimization when Android & iOS share identical bundleId
                        if (iosBundleId.contains('.')) {
                            val directPkgRes = runCatching { lookupPackage(iosBundleId) }
                            if (directPkgRes.isSuccess) {
                                anyNetworkSuccess = true
                            }
                            val directPkgApp = directPkgRes.getOrNull()
                            if (directPkgApp != null &&
                                isVerifiedAndroidGameMatch(appName, developerName, iosBundleId, directPkgApp)
                            ) {
                                resolved = directPkgApp
                                return@withTimeoutOrNull
                            }
                        }

                        for (query in queries) {
                            val searchRes = runCatching { searchPlay(query) }
                            if (searchRes.isSuccess) {
                                anyNetworkSuccess = true
                            }
                            val candidates = searchRes.getOrDefault(emptyList())
                            if (candidates.isEmpty()) continue

                            val direct = findBestMatch(appName, developerName, iosBundleId, candidates)
                            if (direct != null) {
                                resolved = if (!direct.iconUrl.isNullOrBlank() && direct.category.isNotBlank()) {
                                    direct
                                } else {
                                    enrichIfIncomplete(
                                        candidate = direct,
                                        appleTitle = appName,
                                        appleDeveloper = developerName,
                                        iosBundleId = iosBundleId,
                                        lookupPackage = lookupPackage
                                    ) ?: direct
                                }
                                break
                            }

                            val probed = probeIncompleteCandidates(
                                candidates = candidates,
                                appleTitle = appName,
                                appleDeveloper = developerName,
                                iosBundleId = iosBundleId,
                                lookupPackage = lookupPackage
                            )
                            if (probed != null) {
                                resolved = probed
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
            } catch (_: Throwable) {
                newDeferred.complete(null)
                return null
            }
        }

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
                val existingHappening = matchedEvents[existingIdx].apple.statusEyebrow
                    .contains("HAPPENING", ignoreCase = true)
                val incomingHappening = match.apple.statusEyebrow
                    .contains("HAPPENING", ignoreCase = true)
                if (!existingHappening && incomingHappening) {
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
                "Matched Apple Games editorial: ${matchedHeroes.size}/${feed.heroes.size} heroes " +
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

    fun invalidateCache() {
        memoryCache.clear()
        loadedLocaleContext = ""
        cacheLoaded = false
        runCatching {
            if (cacheFile.exists()) cacheFile.delete()
        }
    }

    private suspend fun enrichIfIncomplete(
        candidate: AppInfo,
        appleTitle: String,
        appleDeveloper: String,
        iosBundleId: String,
        lookupPackage: suspend (String) -> AppInfo?
    ): AppInfo? {
        if (candidate.category.isNotBlank() && candidate.developer.isNotBlank()) {
            return candidate
        }
        val enriched = runCatching { lookupPackage(candidate.packageName) }.getOrNull()
            ?: return candidate
        return if (isVerifiedAndroidGameMatch(appleTitle, appleDeveloper, iosBundleId, enriched)) {
            enriched
        } else {
            null
        }
    }

    private suspend fun probeIncompleteCandidates(
        candidates: List<AppInfo>,
        appleTitle: String,
        appleDeveloper: String,
        iosBundleId: String,
        lookupPackage: suspend (String) -> AppInfo?
    ): AppInfo? {
        val incomplete = candidates
            .asSequence()
            .filter { c ->
                isGameOnly(c) &&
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
                memoryCache.clear()
            }
            val currentMs = nowMs()
            runCatching {
                val file = cacheFile
                if (file.exists() && file.isFile) {
                    val raw = file.readText(Charsets.UTF_8)
                    val root = JsonParser.parseString(raw).asJsonObject
                    val storedCtx = root.get(META_LOCALE_KEY)
                        ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
                        ?.asString
                        .orEmpty()
                    if (!storedCtx.equals(targetCtx, ignoreCase = true)) {
                        runCatching { file.delete() }
                    } else {
                        for ((key, value) in root.entrySet()) {
                            if (!value.isJsonObject) continue
                            val obj = value.asJsonObject
                            val pkg = obj.get("packageName")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                            val ts = obj.get("cachedAtMs")?.takeIf { it.isJsonPrimitive }?.asLong ?: 0L
                            if (pkg.isNotBlank() && isCacheFresh(ts, currentMs)) {
                                val summary = obj.get("summary")?.takeIf { it.isJsonObject }?.asJsonObject
                                    ?.let { PlayAppSummary.fromJson(it) }
                                memoryCache[key] = CacheEntry(pkg, ts, summary)
                            }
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
                    if (!isCacheFresh(entry.cachedAtMs, currentMs)) continue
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

    private fun isCacheFresh(cachedAtMs: Long, currentMs: Long): Boolean =
        cachedAtMs > 0L && currentMs >= cachedAtMs && (currentMs - cachedAtMs) < CACHE_TTL_MS

    companion object {
        private const val TAG = "AppleGamesEditorial"
        private const val META_LOCALE_KEY = "__localeContext"
        private const val CACHE_FILE_NAME = "apple_games_crossmatch_v1.json"
        const val CACHE_TTL_MS = 7L * 24L * 60L * 60L * 1000L
        const val MISS_SENTINEL = "__MISS__"
        private const val MAX_CONCURRENT_SEARCHES = 6
        private const val PER_ITEM_TIMEOUT_MS = 4_000L

        private val GENERIC_CORPORATE_TOKENS = setOf(
            "inc", "llc", "ltd", "limited", "corp", "corporation", "co", "company",
            "gmbh", "ag", "sa", "sas", "sarl", "bv", "nv", "ab", "oy", "as", "kg",
            "plc", "pty", "pte", "pvt", "srl", "spa", "kk", "bhd", "sdn", "oyj", "aps",
            "sl", "kft", "sociedad", "limitada", "holdings", "holding", "group",
            "international", "global", "labs", "lab", "studios", "studio",
            "technologies", "technology", "tech", "software", "solutions", "systems",
            "interactive", "entertainment", "media", "digital", "mobile", "games", "game",
            "publishing", "explore", "ventures", "venture", "networks", "network",
            "services", "service", "official", "the", "and", "of", "for",
            "android", "ios", "us", "usa", "uk", "eu", "europe", "americas", "hk"
        )

        private val GENERIC_BUNDLE_SEGMENTS = setOf(
            "com", "org", "net", "edu", "gov", "io", "app", "apps", "ios", "iphone",
            "ipad", "android", "mobile", "universal", "client", "free", "lite", "pro",
            "paid", "global", "main", "store", "official", "release", "prod", "phone",
            "game", "games", "googleplay", "gp", "row", "oversea", "ww"
        )

        private val GENERIC_GAME_DESCRIPTORS = setOf(
            "game", "games", "the", "and", "for", "with", "your", "new", "play",
            "mobile", "hd", "edition", "sim", "simulator", "builder", "adventure",
            "action", "puzzle", "puzzles", "rpg", "arpg", "td", "strategy", "racing",
            "soccer", "football", "walking", "life", "world", "story", "merge",
            "card", "battler", "golfing", "online", "offline", "free", "cozy",
            "2025", "2026", "2027", "26", "27"
        )

        private val CLONE_BLOCK_TOKENS = listOf(
            "guide", "tips", "walkthrough", "tutorial", "cheats", "handbook",
            "wiki", "companion", "helper", "calculator", "tracker", "planner",
            "mod menu", "mods for", "skins for", "wallpaper", "wallpapers",
            "ringtone", "ringtones", "unofficial", "fan made", "fan-made",
            "replica", "prank", "quiz for"
        )

        private val COMBINING_DIACRITICS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")
        private val TRADEMARK_REGEX = Regex("[®™©]")

        fun findBestMatch(
            appleTitle: String,
            appleDeveloper: String,
            iosBundleId: String = "",
            candidates: List<AppInfo>
        ): AppInfo? {
            if (candidates.isEmpty()) return null
            var best: AppInfo? = null
            var bestScore = Double.NEGATIVE_INFINITY
            for (candidate in candidates) {
                if (!isVerifiedAndroidGameMatch(appleTitle, appleDeveloper, iosBundleId, candidate)) continue
                val score = scoreVerifiedCandidate(appleTitle, appleDeveloper, iosBundleId, candidate)
                if (best == null || score > bestScore) {
                    best = candidate
                    bestScore = score
                }
            }
            return best
        }

        /**
         * Strict accuracy gate ensuring:
         * 1. Candidate passes [isGameOnly].
         * 2. Guide/tips/wallpaper/mod/unofficial/companion wrappers are rejected.
         * 3. Subtitle installments never cross-match siblings (e.g. `Honkai: Star Rail` != `Honkai Impact 3rd`).
         * 4. Strong normalized title/core overlap (`>= 0.50` or exact core match).
         * 5. Corroboration via normalized developer overlap, bundle/package segment match,
         *    or mainstream exact title match (`>= 1M` downloads / `50K+` ratings / top 40 rank).
         */
        fun isVerifiedAndroidGameMatch(
            appleTitle: String,
            appleDeveloper: String,
            iosBundleId: String = "",
            candidate: AppInfo
        ): Boolean {
            if (!isGameOnly(candidate)) return false
            if (candidate.iconUrl.isNullOrBlank()) return false
            if (isRejectedCloneOrVariant(appleTitle, candidate)) return false
            if (hasConflictingSubtitleInstallment(appleTitle, candidate.name)) return false
            if (!passesTitleMatchGate(appleTitle, appleDeveloper, candidate)) return false

            val appleHeadNorm = normalizeTitle(appleTitle)
            val playHeadNorm = normalizeTitle(candidate.name)
            val appleFullNorm = normalizeFullTitle(appleTitle)
            val playFullNorm = normalizeFullTitle(candidate.name)
            val appleDevTokens = normalizeDeveloperTokens(appleDeveloper)
            val playDevTokens = normalizeDeveloperTokens(candidate.developer)
            val combinedDevTokens = appleDevTokens + playDevTokens
            val appleCore = coreBrandTokens(appleFullNorm, combinedDevTokens)
            val playCore = coreBrandTokens(playFullNorm, combinedDevTokens)

            val exactNormMatch = (appleFullNorm.isNotEmpty() && appleFullNorm == playFullNorm) ||
                (appleHeadNorm.isNotEmpty() && appleHeadNorm == playHeadNorm)
            val exactCoreMatch = appleCore.isNotEmpty() && appleCore == playCore

            val iosSegments = extractBrandSegments(iosBundleId)
            val playSegments = extractBrandSegments(candidate.packageName)

            val appleFullVocab = normalizePlainWords(appleTitle).toSet() + appleDevTokens + iosSegments
            val playFullVocab = normalizePlainWords(candidate.name).toSet() + playDevTokens + playSegments

            if (!exactNormMatch) {
                val appleCoreHead = coreBrandTokens(appleHeadNorm, combinedDevTokens)
                val playCoreHead = coreBrandTokens(playHeadNorm, combinedDevTokens)
                val headExact = appleCoreHead.isNotEmpty() && appleCoreHead == playCoreHead
                if (!headExact && playCore.any { it !in appleFullVocab } && appleCore.any { it !in playFullVocab }) {
                    return false
                }
            }

            val sharedDevToken = appleDevTokens.intersect(playDevTokens).isNotEmpty() &&
                (playDevTokens.all { it in appleFullVocab } || exactCoreMatch || exactNormMatch)

            val bundleOrDevBrandMatch =
                iosSegments.any { seg -> seg in playSegments || seg in playDevTokens } ||
                    appleDevTokens.any { tok -> tok.length >= 4 && tok in playSegments } ||
                    (iosBundleId.isNotBlank() && iosBundleId.equals(candidate.packageName, ignoreCase = true))

            val coreJoinedLength = maxOf(
                appleCore.joinToString("").length,
                appleHeadNorm.replace(" ", "").length
            )
            val mainstreamSignal = candidate.downloadCount >= 1_000_000L ||
                candidate.ratingCount >= 50_000L ||
                candidate.chartRank in 1..40
            val mainstreamExactBrand =
                (exactNormMatch || exactCoreMatch) && coreJoinedLength >= 4 && mainstreamSignal

            return sharedDevToken || bundleOrDevBrandMatch || mainstreamExactBrand
        }

        fun normalizeTitle(rawTitle: String): String {
            val clean = cleanDisplayName(rawTitle.replace('\u00A0', ' ').replace(TRADEMARK_REGEX, ""))
            return normalizePlainWords(clean).joinToString(" ")
        }

        private fun normalizeFullTitle(rawTitle: String): String {
            val clean = rawTitle.replace('\u00A0', ' ').replace(TRADEMARK_REGEX, "")
            return normalizePlainWords(clean).joinToString(" ")
        }

        fun normalizeDeveloperTokens(rawDeveloper: String): Set<String> {
            val words = normalizePlainWords(rawDeveloper)
            if (words.isEmpty()) return emptySet()
            val filtered = words.filterTo(LinkedHashSet()) { word ->
                word !in GENERIC_CORPORATE_TOKENS && word.length >= 2
            }
            if (filtered.isNotEmpty()) return filtered
            return words.filterTo(LinkedHashSet()) { it !in GENERIC_CORPORATE_TOKENS }
        }

        /**
         * Prevents sequel/spin-off mismatches when both titles have distinct proper subtitles
         * (e.g. `Lara Croft: Temple of Osiris` vs `Lara Croft: Relic Run`, or
         * `Honkai: Star Rail` vs `Honkai Impact 3rd`).
         */
        private fun hasConflictingSubtitleInstallment(appleTitle: String, playTitle: String): Boolean {
            val appleSub = extractSubtitlePart(appleTitle)
            val playSub = extractSubtitlePart(playTitle)
            if (appleSub.isNullOrBlank() || playSub.isNullOrBlank()) return false

            val appleTokens = normalizePlainWords(appleSub).filterNot { it in GENERIC_GAME_DESCRIPTORS }
            val playTokens = normalizePlainWords(playSub).filterNot { it in GENERIC_GAME_DESCRIPTORS }
            if (appleTokens.isEmpty() || playTokens.isEmpty()) return false

            return appleTokens.none { it in playTokens }
        }

        private fun extractSubtitlePart(rawTitle: String): String? {
            val clean = rawTitle.replace('\u00A0', ' ').replace(TRADEMARK_REGEX, "").trim()
            val delims = listOf(":", " - ", " — ", " – ", " | ")
            for (d in delims) {
                val idx = clean.indexOf(d)
                if (idx > 1) {
                    return clean.substring(idx + d.length).trim().takeIf { it.isNotBlank() }
                }
            }
            return null
        }

        private fun passesTitleMatchGate(
            appleTitle: String,
            appleDeveloper: String,
            candidate: AppInfo
        ): Boolean {
            val appleHead = normalizeTitle(appleTitle)
            val playHead = normalizeTitle(candidate.name)
            val appleFull = normalizeFullTitle(appleTitle)
            val playFull = normalizeFullTitle(candidate.name)
            if (appleFull.isEmpty() || playFull.isEmpty()) return false
            if (appleFull == playFull || (appleHead.isNotEmpty() && appleHead == playHead)) return true

            val devTokens = normalizeDeveloperTokens(appleDeveloper) +
                normalizeDeveloperTokens(candidate.developer)
            val appleCoreFull = coreBrandTokens(appleFull, devTokens)
            val playCoreFull = coreBrandTokens(playFull, devTokens)
            val appleCoreHead = coreBrandTokens(appleHead, devTokens)
            val playCoreHead = coreBrandTokens(playHead, devTokens)

            if (appleCoreFull.isNotEmpty() && appleCoreFull == playCoreFull) return true
            if (appleCoreHead.isNotEmpty() && appleCoreHead == playCoreHead) return true

            val fullCoreOverlap = jaccardOverlap(appleCoreFull, playCoreFull)
            if (fullCoreOverlap >= 0.50) return true

            val headCoreOverlap = jaccardOverlap(appleCoreHead, playCoreHead)
            if (headCoreOverlap >= 0.50) return true

            val appleTokens = appleFull.split(' ').filter { it.isNotEmpty() }
            val playTokens = playFull.split(' ').filter { it.isNotEmpty() }
            val wordOverlap = jaccardOverlap(appleTokens, playTokens)
            return wordOverlap >= 0.50 && (fullCoreOverlap > 0.0 || headCoreOverlap > 0.0)
        }

        private fun isRejectedCloneOrVariant(appleTitle: String, candidate: AppInfo): Boolean {
            val appleLower = stripDiacritics(appleTitle.replace('\u00A0', ' ')).lowercase(Locale.US)
            val playLower = stripDiacritics(candidate.name.replace('\u00A0', ' ')).lowercase(Locale.US)
            val pkgLower = candidate.packageName.lowercase(Locale.US)

            for (token in CLONE_BLOCK_TOKENS) {
                if (!appleLower.contains(token) && (playLower.contains(token) || pkgLower.contains(token))) {
                    return true
                }
            }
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
            val appleFull = normalizeFullTitle(appleTitle)
            val playFull = normalizeFullTitle(candidate.name)
            val appleHead = normalizeTitle(appleTitle)
            val playHead = normalizeTitle(candidate.name)
            val devTokens = normalizeDeveloperTokens(appleDeveloper) +
                normalizeDeveloperTokens(candidate.developer)
            val appleCore = coreBrandTokens(appleFull, devTokens)
            val playCore = coreBrandTokens(playFull, devTokens)

            var score = showcasePopularityScore(candidate)
            if (appleFull == playFull) score += 12_000.0
            else if (appleHead == playHead) score += 8_000.0
            if (appleCore.isNotEmpty() && appleCore == playCore) score += 5_000.0
            if (iosBundleId.isNotBlank() && iosBundleId.equals(candidate.packageName, ignoreCase = true)) {
                score += 4_000.0
            }
            val sharedDev = normalizeDeveloperTokens(appleDeveloper)
                .intersect(normalizeDeveloperTokens(candidate.developer))
            if (sharedDev.isNotEmpty()) score += 1_500.0
            score += jaccardOverlap(
                appleFull.split(' ').filter { it.isNotEmpty() },
                playFull.split(' ').filter { it.isNotEmpty() }
            ) * 600.0
            return score
        }

        private fun buildSearchQueries(
            rawTitle: String,
            developerName: String
        ): List<String> {
            val cleanFull = rawTitle.replace('\u00A0', ' ').replace(TRADEMARK_REGEX, "").trim()
            val shortHead = cleanDisplayName(cleanFull).ifBlank { cleanFull }
            val queries = ArrayList<String>(4)
            if (cleanFull.isNotBlank()) queries += cleanFull
            if (shortHead.isNotBlank() && !shortHead.equals(cleanFull, ignoreCase = true)) {
                queries += shortHead
            }
            val devBrand = extractDisplayDevBrand(developerName)
            if (devBrand != null && devBrand.length >= 3 && shortHead.isNotBlank()) {
                if (!shortHead.lowercase(Locale.US).contains(devBrand.lowercase(Locale.US))) {
                    queries += "$devBrand $shortHead"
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
            val normFull = normalizeFullTitle(appName)
            return if (normFull.isNotEmpty()) "gtitle:$normFull" else ""
        }

        private fun buildCacheKey(appName: String, developerName: String): String {
            val normTitle = normalizeFullTitle(appName)
            val normDev = normalizeDeveloperTokens(developerName)
                .sorted()
                .joinToString(" ")
                .ifBlank { developerName.replace('\u00A0', ' ').trim().lowercase(Locale.US) }
            return "$normTitle|$normDev"
        }

        private fun coreBrandTokens(normalizedTitle: String, devTokens: Set<String>): List<String> {
            val words = normalizedTitle.split(' ').filter { it.isNotEmpty() }
            if (words.isEmpty()) return emptyList()
            val stripped = words.filter { word ->
                word !in GENERIC_GAME_DESCRIPTORS && (word !in devTokens || words.size == 1)
            }
            return if (stripped.isNotEmpty()) stripped else words.filter { it !in GENERIC_GAME_DESCRIPTORS }.ifEmpty { words }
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
