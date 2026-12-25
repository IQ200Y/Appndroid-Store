package com.ios27.appstore.data.remote.apple

import android.content.Context
import android.util.Log
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.ios27.appstore.data.model.StoreTextSanitizer
import com.ios27.appstore.data.model.cleanDisplayName
import com.ios27.appstore.data.remote.NetworkModule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Editorial hero card scraped from Apple's live English iPhone Storefronts
 * (`shelf.contentType == "editorialCard"` and `shelf.contentType == "todayCard"`).
 */
data class AppleEditorialHeroItem(
    val eyebrow: String,
    val headline: String,
    val subtitle: String,
    val appName: String,
    val developerName: String,
    val iosBundleId: String = "",
    val artworkUrl: String,
    val artworkBgColorArgb: Long? = null,
    val videoUrl: String? = null
)

/**
 * Editorial In-App Event / promotion card scraped from Apple's live US iPhone Apps
 * Storefront (`shelf.contentType == "appPromotion"`).
 */
data class AppleEditorialEventItem(
    val statusEyebrow: String,
    val badge: String,
    val title: String,
    val subtitle: String,
    val appName: String,
    val developerName: String,
    val iosBundleId: String = "",
    val artworkUrl: String,
    val artworkBgColorArgb: Long? = null,
    val videoUrl: String? = null
)

/**
 * Combined Apple App Store editorial payload (hero stories + in-app events).
 */
data class AppleEditorialFeed(
    val heroes: List<AppleEditorialHeroItem> = emptyList(),
    val events: List<AppleEditorialEventItem> = emptyList(),
    val fetchedAtMs: Long = 0L
)

/**
 * Fetches, parses, and caches live Apple App Store editorial hero cards and
 * in-app events across multiple English Apple storefronts:
 * - US Apps (`https://apps.apple.com/us/iphone/apps`)
 * - US Today (`https://apps.apple.com/us/iphone/today`)
 * - UK Apps (`https://apps.apple.com/gb/iphone/apps`)
 * - AU Apps (`https://apps.apple.com/au/iphone/apps`)
 *
 * Caching strategy:
 * - Memory cache (`6h` TTL)
 * - Atomic disk cache (`apple_editorial_apps_v2.json`, `6h` fresh TTL)
 * - Offline stale disk fallback (`48h` TTL) before returning an empty feed.
 */
class AppleEditorialSource internal constructor(
    private val cacheDir: File,
    private val httpClient: OkHttpClient = NetworkModule.fastOkHttpClient,
    private val storefrontUrls: List<String> = STOREFRONT_URLS,
    private val nowMs: () -> Long = { System.currentTimeMillis() }
) {
    constructor(context: Context) : this(context.applicationContext.cacheDir)

    /** Backward-compatible single-URL test constructor preserving trailing `nowMs` lambda. */
    internal constructor(
        cacheDir: File,
        httpClient: OkHttpClient,
        nowMs: () -> Long
    ) : this(
        cacheDir = cacheDir,
        httpClient = httpClient,
        storefrontUrls = listOf(APPS_PAGE_URL),
        nowMs = nowMs
    )

    private val cacheFile: File get() = File(cacheDir, CACHE_FILE_NAME)
    private val fetchMutex = Mutex()

    @Volatile
    private var memoryCache: AppleEditorialFeed? = null

    /**
     * Returns the live or cached [AppleEditorialFeed]. Never throws: falls back to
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
                storefrontUrls.map { url ->
                    async(Dispatchers.IO) {
                        fetchSingleStorefront(url)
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
                        "Fetched Apple editorial (${parsedFeeds.size}/${storefrontUrls.size} storefronts): " +
                            "${merged.heroes.size} heroes, ${merged.events.size} events"
                    )
                }
                return@withLock merged
            }

            // Offline / parse fallback: prefer stale disk cache (< 48h) over blank.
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

    private fun fetchSingleStorefront(url: String): AppleEditorialFeed? = runCatching {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", DESKTOP_CHROME_USER_AGENT)
            .header("Accept", ACCEPT_HTML_HEADER)
            .header("Accept-Language", ACCEPT_LANGUAGE_HEADER)
            .get()
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                error("Apple storefront $url HTTP ${response.code}")
            }
            val html = response.body.string()
            if (html.isBlank()) error("Empty Apple storefront HTML response for $url")
            parseHtml(html, fetchedAtMs = nowMs())
        }
    }.onFailure { err ->
        runCatching { Log.w(TAG, "Apple editorial fetch failed for $url: ${err.message}") }
    }.getOrNull()

    /** Returns memory or disk cached feed if still within the 6h fresh TTL, else null. */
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

    /** Clears both in-memory and on-disk Apple editorial caches. */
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
            if (target.exists() && !tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            } else if (!target.exists() && !tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }
    }

    private fun AppleEditorialFeed.isPopulated(): Boolean =
        heroes.isNotEmpty() || events.isNotEmpty()

    companion object {
        private const val TAG = "AppleEditorial"
        private const val CACHE_FILE_NAME = "apple_editorial_apps_v3.json"

        const val APPS_PAGE_URL = "https://apps.apple.com/us/iphone/apps"
        const val TODAY_PAGE_URL = "https://apps.apple.com/us/iphone/today"
        const val GB_APPS_PAGE_URL = "https://apps.apple.com/gb/iphone/apps"
        const val AU_APPS_PAGE_URL = "https://apps.apple.com/au/iphone/apps"

        val STOREFRONT_URLS: List<String> = listOf(
            APPS_PAGE_URL,
            TODAY_PAGE_URL,
            GB_APPS_PAGE_URL,
            AU_APPS_PAGE_URL
        )

        const val CACHE_TTL_MS = 6L * 60 * 60 * 1000L
        const val STALE_FALLBACK_TTL_MS = 48L * 60 * 60 * 1000L

        private val HTML_BR_REGEX = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)

        private const val DESKTOP_CHROME_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"
        private const val ACCEPT_HTML_HEADER =
            "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
        private const val ACCEPT_LANGUAGE_HEADER = "en-US,en;q=0.9"

        private val GAME_APP_NAME_TOKENS = listOf(
            "game & play",
            "let's play",
            "lets play",
            "battle royale",
            "roleplay",
            "toca boca",
            "bluey",
            "roblox",
            "minecraft",
            "genshin",
            "honkai",
            "wuthering waves",
            "brawl stars",
            "clash royale",
            "clash of clans",
            "candy crush",
            "subway surfers",
            "monopoly go",
            "among us",
            "pokemon go",
            "pokémon go",
            "pubg",
            "free fire",
            "solitaire",
            "mahjong",
            "sudoku",
            "crossword",
            "word search",
            "royal kingdom",
            "fc mobile",
            "ea sports fc",
            "madden nfl",
            "tomb raider",
            "lara croft",
            "caravan sandwitch",
            "my singing monsters",
            "gossip harbor",
            "epic mickey",
            "replicat",
            "dogpile",
            "drop duchy",
            "winter burrow",
            "lil' guardsman",
            "wavelength",
            "nubby's number factory",
            "everlife",
            "heartopia",
            "battle cars",
            "junkyard rush"
        )

        private val GAME_SUBTITLE_TOKENS = listOf(
            "kids game",
            "mobile game",
            "puzzle game",
            "action game",
            "adventure game",
            "racing game",
            "arcade game",
            "strategy game",
            "word game",
            "party game",
            "merge game",
            "fighting game",
            "card game",
            "board game",
            "idle game",
            "roleplay",
            "role-play",
            "battle royale",
            "play with friends",
            "chess game",
            "roguelike",
            "rougelike",
            "deckbuilder",
            "match 3",
            "match-3",
            "match2",
            "match 2",
            "life sim",
            "generational sim",
            "combat arena",
            "survival crafting",
            "tower defense",
            "open-world adventure",
            "space fantasy rpg",
            "brain puzzle",
            "hidden words",
            "tomb raider",
            "8 ball",
            "billiards",
            "casino",
            "slots",
            "motorsport",
            "pvp shooter"
        )

        private val GAME_DEVELOPER_TOKENS = listOf(
            "budge studios",
            "toca boca",
            "supercell",
            "rovio",
            "king.com",
            "zynga",
            "mihoyo",
            "hoyoverse",
            "cognosphere",
            "kuro games",
            "gameloft",
            "niantic",
            "mojang",
            "electronic arts",
            "dream games",
            "feral interactive",
            "thq nordic",
            "noodlecake",
            "microfun",
            "hutch games",
            "big blue bubble",
            "severex",
            "plug in digital",
            "skystone games",
            "istom games",
            "doghowl games",
            "foot games",
            "erabit studios",
            "tiny bytes",
            "mattel163",
            "palm court",
            "mogdogblog",
            "eververse"
        )

        /**
         * Resolves an Apple `mzstatic` artwork template URL into a verified `1280x720`
         * WebP image URL using `sr` scaling (never square `cc` or thin strip `bb`).
         * Returns `null` if [template] is blank, not `https://`, or retains `{`/`}`.
         */
        fun resolveMzStaticUrl(
            template: String?,
            width: Int = 1280,
            height: Int = 720,
            crop: String = "sr",
            format: String = "webp"
        ): String? {
            val raw = template?.trim() ?: return null
            if (raw.isEmpty()) return null
            val safeCrop = crop.trim().ifEmpty { "sr" }
            val safeFormat = format.trim().ifEmpty { "webp" }
            val resolved = raw
                .replace("{w}", width.toString(), ignoreCase = true)
                .replace("{h}", height.toString(), ignoreCase = true)
                .replace("{c}", safeCrop, ignoreCase = true)
                .replace("{f}", safeFormat, ignoreCase = true)
                .trim()
            if (resolved.isEmpty() ||
                !resolved.startsWith("https://") ||
                resolved.contains('{') ||
                resolved.contains('}')
            ) {
                return null
            }
            return resolved
        }

        /**
         * Extracts the embedded `<script id="serialized-server-data" ...>` JSON
         * payload from the Apple Storefront HTML using pure `indexOf` slicing
         * (avoiding regex allocations on ~3–4 MB HTML documents).
         */
        fun extractSerializedServerDataJson(html: String): String? {
            if (html.isEmpty()) return null
            var searchFrom = 0
            while (searchFrom < html.length) {
                val doubleIdx = html.indexOf("id=\"serialized-server-data\"", searchFrom)
                val singleIdx = html.indexOf("id='serialized-server-data'", searchFrom)
                val idIdx = when {
                    doubleIdx >= 0 && singleIdx >= 0 -> minOf(doubleIdx, singleIdx)
                    doubleIdx >= 0 -> doubleIdx
                    else -> singleIdx
                }
                if (idIdx < 0) return null

                val tagOpen = html.lastIndexOf('<', idIdx)
                val tagClose = html.indexOf('>', idIdx)
                if (tagOpen < 0 || tagClose < 0) return null

                val isScriptTag = html.regionMatches(
                    thisOffset = tagOpen,
                    other = "<script",
                    otherOffset = 0,
                    length = 7,
                    ignoreCase = true
                )
                if (!isScriptTag) {
                    searchFrom = tagClose + 1
                    continue
                }

                val closeScript = html.indexOf("</script>", tagClose + 1, ignoreCase = true)
                if (closeScript < 0) return null

                val sliced = html.substring(tagClose + 1, closeScript).trim()
                if (sliced.startsWith("{") || sliced.startsWith("[")) {
                    return sliced
                }
                searchFrom = closeScript + 9
            }
            return null
        }

        /**
         * Extracts `serialized-server-data` from [html] and parses heroes & events.
         */
        fun parseHtml(
            html: String,
            fetchedAtMs: Long = System.currentTimeMillis()
        ): AppleEditorialFeed {
            val json = extractSerializedServerDataJson(html)
                ?: return AppleEditorialFeed(fetchedAtMs = fetchedAtMs)
            return parseSerializedServerData(json, fetchedAtMs)
        }

        /**
         * Parses Apple's `serialized-server-data` JSON string into non-game
         * [AppleEditorialHeroItem]s and [AppleEditorialEventItem]s.
         */
        fun parseSerializedServerData(
            json: String,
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
                            out = heroes,
                            seenHeroKeys = seenHeroKeys,
                            eventsOut = events,
                            seenEventKeys = seenEventKeys
                        )
                        "appPromotion" -> parsePromotionShelf(items, events, seenEventKeys)
                        "todayCard" -> parseTodayShelf(items, heroes, events, seenHeroKeys, seenEventKeys)
                    }
                }
            }

            return AppleEditorialFeed(
                heroes = heroes,
                events = events,
                fetchedAtMs = fetchedAtMs
            )
        }

        /**
         * Merges and deduplicates [feeds] fetched across multiple Apple English storefronts.
         */
        internal fun mergeFeeds(
            feeds: List<AppleEditorialFeed>,
            fetchedAtMs: Long
        ): AppleEditorialFeed {
            if (feeds.isEmpty()) return AppleEditorialFeed(fetchedAtMs = fetchedAtMs)
            val mergedHeroes = ArrayList<AppleEditorialHeroItem>()
            val heroIndexByKey = HashMap<String, Int>()
            val mergedEvents = ArrayList<AppleEditorialEventItem>()
            val eventIndexByAppKey = HashMap<String, Int>()
            val seenEventKeys = HashSet<String>()

            for (feed in feeds) {
                for (hero in feed.heroes) {
                    if (hero.artworkUrl.isBlank()) continue
                    val key = normalizeDedupName(cleanDisplayName(hero.appName))
                    if (key.isEmpty()) continue
                    val existingIdx = heroIndexByKey[key]
                    if (existingIdx == null) {
                        heroIndexByKey[key] = mergedHeroes.size
                        mergedHeroes += hero
                    } else if (mergedHeroes[existingIdx].videoUrl.isNullOrBlank() && !hero.videoUrl.isNullOrBlank()) {
                        mergedHeroes[existingIdx] = mergedHeroes[existingIdx].copy(videoUrl = hero.videoUrl)
                    }
                }
                for (event in feed.events) {
                    if (event.artworkUrl.isBlank()) continue
                    val appKey = normalizeDedupName(cleanDisplayName(event.appName))
                    if (appKey.isEmpty()) continue
                    val eventKey = "$appKey|${normalizeDedupName(event.title)}"
                    if (!seenEventKeys.add(eventKey)) {
                        val existingIdx = eventIndexByAppKey[appKey]
                        if (existingIdx != null &&
                            mergedEvents[existingIdx].videoUrl.isNullOrBlank() &&
                            !event.videoUrl.isNullOrBlank()
                        ) {
                            mergedEvents[existingIdx] = mergedEvents[existingIdx].copy(videoUrl = event.videoUrl)
                        }
                        continue
                    }

                    val existingIdx = eventIndexByAppKey[appKey]
                    if (existingIdx == null) {
                        eventIndexByAppKey[appKey] = mergedEvents.size
                        mergedEvents += event
                    } else if (
                        event.statusEyebrow.contains("HAPPENING NOW", ignoreCase = true) &&
                        !mergedEvents[existingIdx].statusEyebrow.contains("HAPPENING NOW", ignoreCase = true)
                    ) {
                        val preservedVideo = event.videoUrl?.takeIf { it.isNotBlank() }
                            ?: mergedEvents[existingIdx].videoUrl
                        mergedEvents[existingIdx] = event.copy(videoUrl = preservedVideo)
                    } else if (mergedEvents[existingIdx].videoUrl.isNullOrBlank() && !event.videoUrl.isNullOrBlank()) {
                        mergedEvents[existingIdx] = mergedEvents[existingIdx].copy(videoUrl = event.videoUrl)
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
            out: MutableList<AppleEditorialHeroItem>,
            seenHeroKeys: MutableSet<String>,
            eventsOut: MutableList<AppleEditorialEventItem>,
            seenEventKeys: MutableSet<String>
        ) {
            for (elem in items) {
                val item = elem.asObjOrNull() ?: continue
                // Skip story-only editorial cards that have no attached app lockup.
                val lockup = item.obj("lockup") ?: continue
                if (isArcadeOffer(lockup)) continue

                val appName = cleanAppleText(lockup.str("title"))
                val developerName = cleanAppleText(lockup.str("developerName"))
                val iosBundleId = cleanAppleText(lockup.str("bundleId"))
                val lockupSubtitle = cleanAppleText(lockup.str("subtitle"))
                val rawHeadline = cleanAppleText(item.str("title"))
                val rawItemSubtitle = cleanAppleText(item.str("subtitle"))
                val rawCaption = cleanAppleText(item.str("caption"))
                val eyebrow = rawCaption.uppercase(Locale.US).ifBlank { "FEATURED" }

                // UK/AU editorial cards often place the app name in `item.title` and the
                // editorial hook in `item.subtitle`; promote `item.subtitle` so cards never duplicate titles.
                val (headline, subtitle) = if (
                    rawItemSubtitle.isNotBlank() &&
                    cleanDisplayName(rawHeadline).equals(cleanDisplayName(appName), ignoreCase = true)
                ) {
                    rawItemSubtitle to lockupSubtitle.ifBlank { rawItemSubtitle }
                } else {
                    rawHeadline to rawItemSubtitle
                }

                if (appName.isBlank() || headline.isBlank()) continue
                if (isLikelyGame(
                        appName = appName,
                        developerName = developerName,
                        lockupSubtitle = lockupSubtitle,
                        caption = eyebrow,
                        headline = headline,
                        genres = extractGenres(lockup)
                    )
                ) {
                    continue
                }

                val videoNode = item.obj("video") ?: item.obj("moduleVideo")
                val videoUrl = extractAppleVideoUrl(videoNode)
                val artworkNode = item.obj("artwork") ?: videoNode?.obj("preview")
                val artworkUrl = resolveMzStaticUrl(artworkNode?.str("template")) ?: continue
                val artworkBgColorArgb = parseRgbColorArgb(artworkNode?.obj("backgroundColor"))

                val dedupKey = normalizeDedupName(cleanDisplayName(appName))
                if (dedupKey.isNotEmpty() && seenHeroKeys.add(dedupKey)) {
                    out += AppleEditorialHeroItem(
                        eyebrow = eyebrow,
                        headline = headline,
                        subtitle = subtitle,
                        appName = appName,
                        developerName = developerName,
                        iosBundleId = iosBundleId,
                        artworkUrl = artworkUrl,
                        artworkBgColorArgb = artworkBgColorArgb,
                        videoUrl = videoUrl
                    )
                }

                val clickPage = cleanAppleText(item.obj("clickAction")?.str("page"))
                val isEventStyle = clickPage.equals("appEventDetail", ignoreCase = true) ||
                    eyebrow.contains("EVENT") ||
                    eyebrow.contains("PREMIERE")
                if (dedupKey.isNotEmpty() && isEventStyle) {
                    val eventKey = "$dedupKey|${normalizeDedupName(headline)}"
                    if (seenEventKeys.add(eventKey)) {
                        eventsOut += AppleEditorialEventItem(
                            statusEyebrow = normalizeEditorialEventEyebrow(eyebrow),
                            badge = eyebrow,
                            title = headline,
                            subtitle = subtitle,
                            appName = appName,
                            developerName = developerName,
                            iosBundleId = iosBundleId,
                            artworkUrl = artworkUrl,
                            artworkBgColorArgb = artworkBgColorArgb,
                            videoUrl = videoUrl
                        )
                    }
                }
            }
        }

        private fun parseTodayShelf(
            items: JsonArray,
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
                if (isArcadeOffer(lockup)) continue

                val appName = cleanAppleText(lockup.str("title"))
                val developerName = cleanAppleText(lockup.str("developerName"))
                val iosBundleId = cleanAppleText(lockup.str("bundleId"))
                val lockupSubtitle = cleanAppleText(lockup.str("subtitle"))
                val rawHeading = cleanAppleText(item.str("heading")).ifBlank { cleanAppleText(item.str("caption")) }
                val rawTitle = cleanAppleText(item.str("title"))
                val inlineDesc = cleanAppleText(item.str("inlineDescription")).ifBlank { cleanAppleText(item.str("subtitle")) }

                val isAppOfDayTitle = rawTitle.equals("APP OF THE DAY", ignoreCase = true)
                val eyebrow = when {
                    rawHeading.isNotBlank() -> rawHeading.uppercase(Locale.US)
                    isAppOfDayTitle -> "APP OF THE DAY"
                    else -> "FEATURED"
                }

                if (appName.isBlank()) continue
                if (isLikelyGame(
                        appName = appName,
                        developerName = developerName,
                        lockupSubtitle = lockupSubtitle,
                        caption = rawHeading,
                        headline = "$rawTitle $inlineDesc",
                        genres = extractGenres(lockup)
                    )
                ) {
                    continue
                }

                val media = item.obj("media")
                val mediaKind = cleanAppleText(media?.str("kind"))
                val firstMediaVideo = media?.array("videos")?.firstOrNull()?.asObjOrNull()
                val videoUrl = extractAppleVideoUrl(firstMediaVideo ?: item.obj("video"))
                val artworkNode = media?.array("artworks")?.firstOrNull()?.asObjOrNull()
                    ?: firstMediaVideo?.obj("preview")
                    ?: item.obj("artwork")
                    ?: item.obj("video")?.obj("preview")
                val artworkUrl = resolveMzStaticUrl(artworkNode?.str("template")) ?: continue
                val artworkBgColorArgb = parseRgbColorArgb(artworkNode?.obj("backgroundColor"))

                val headline = when {
                    isAppOfDayTitle -> inlineDesc.ifBlank { lockupSubtitle.ifBlank { appName } }
                    cleanDisplayName(rawTitle).equals(cleanDisplayName(appName), ignoreCase = true) && inlineDesc.isNotBlank() -> inlineDesc
                    rawTitle.isNotBlank() -> rawTitle
                    else -> inlineDesc.ifBlank { appName }
                }
                val subtitle = lockupSubtitle.ifBlank { inlineDesc }

                val dedupKey = normalizeDedupName(cleanDisplayName(appName))
                if (dedupKey.isEmpty()) continue

                if (seenHeroKeys.add(dedupKey)) {
                    heroesOut += AppleEditorialHeroItem(
                        eyebrow = eyebrow,
                        headline = headline,
                        subtitle = subtitle,
                        appName = appName,
                        developerName = developerName,
                        iosBundleId = iosBundleId,
                        artworkUrl = artworkUrl,
                        artworkBgColorArgb = artworkBgColorArgb,
                        videoUrl = videoUrl
                    )
                }

                if (mediaKind.equals("appEvent", ignoreCase = true) || isEventLikeEyebrow(eyebrow)) {
                    val eventKey = "$dedupKey|${normalizeDedupName(headline)}"
                    if (seenEventKeys.add(eventKey)) {
                        eventsOut += AppleEditorialEventItem(
                            statusEyebrow = normalizeEditorialEventEyebrow(eyebrow),
                            badge = eyebrow,
                            title = headline,
                            subtitle = inlineDesc.ifBlank { lockupSubtitle },
                            appName = appName,
                            developerName = developerName,
                            iosBundleId = iosBundleId,
                            artworkUrl = artworkUrl,
                            artworkBgColorArgb = artworkBgColorArgb,
                            videoUrl = videoUrl
                        )
                    }
                }
            }
        }

        private fun parsePromotionShelf(
            items: JsonArray,
            out: MutableList<AppleEditorialEventItem>,
            seenEventKeys: MutableSet<String>
        ) {
            for (elem in items) {
                val item = elem.asObjOrNull() ?: continue
                val lockup = item.obj("lockup") ?: continue
                if (isArcadeOffer(lockup)) continue

                val appName = cleanAppleText(lockup.str("title"))
                val developerName = cleanAppleText(lockup.str("developerName"))
                val iosBundleId = cleanAppleText(lockup.str("bundleId"))
                val lockupSubtitle = cleanAppleText(lockup.str("subtitle"))
                val title = cleanAppleText(item.str("title"))
                val subtitle = cleanAppleText(item.str("subtitle"))

                if (appName.isBlank() || title.isBlank()) continue
                if (isLikelyGame(
                        appName = appName,
                        developerName = developerName,
                        lockupSubtitle = lockupSubtitle,
                        caption = "",
                        headline = title,
                        genres = extractGenres(lockup)
                    )
                ) {
                    continue
                }

                val moduleArtwork = item.obj("moduleArtwork")
                val promoVideoNode = item.obj("moduleVideo") ?: item.obj("video")
                val videoUrl = extractAppleVideoUrl(promoVideoNode)
                val videoPreview = promoVideoNode?.obj("preview")
                val primaryUrl = resolveMzStaticUrl(moduleArtwork?.str("template"))
                val (artworkUrl, chosenArtworkNode) = if (primaryUrl != null) {
                    primaryUrl to moduleArtwork
                } else {
                    val fallbackUrl = resolveMzStaticUrl(videoPreview?.str("template")) ?: continue
                    fallbackUrl to videoPreview
                }
                val artworkBgColorArgb = parseRgbColorArgb(chosenArtworkNode?.obj("backgroundColor"))

                val badgeKind = cleanAppleText(item.str("appEventBadgeKind"))
                val formattedDateTexts = extractFormattedDateTexts(item.array("formattedDates"))
                val statusEyebrow = resolveEventStatusEyebrow(badgeKind, formattedDateTexts)
                val badge = cleanAppleText(item.str("kind"))
                    .uppercase(Locale.US)
                    .ifBlank { "SPECIAL EVENT" }

                val eventDedupKey = "${normalizeDedupName(cleanDisplayName(appName))}|${normalizeDedupName(title)}"
                if (!seenEventKeys.add(eventDedupKey)) continue

                out += AppleEditorialEventItem(
                    statusEyebrow = statusEyebrow,
                    badge = badge,
                    title = title,
                    subtitle = subtitle,
                    appName = appName,
                    developerName = developerName,
                    iosBundleId = iosBundleId,
                    artworkUrl = artworkUrl,
                    artworkBgColorArgb = artworkBgColorArgb,
                    videoUrl = videoUrl
                )
            }
        }

        /**
         * Extracts a validated `https://` HLS/MP4 video stream URL from an Apple
         * `serialized-server-data` video object (`video`, `moduleVideo`, `media.videos[0]`),
         * matching the proven extractor in `AppleTodayEditorialSource` and `AppleGamesTabSource`.
         */
        private fun extractAppleVideoUrl(videoObj: JsonObject?): String? {
            if (videoObj == null) return null
            val directKeys = listOf("videoUrl", "hlsUrl", "template")
            for (key in directKeys) {
                val validated = validateAppleVideoUrl(videoObj.str(key))
                if (validated != null) return validated
            }
            val candidates = ArrayList<Pair<String, Int>>(4)
            collectFallbackVideoUrls(videoObj, keyHint = "", depth = 0, maxDepth = 4, out = candidates)
            return candidates.maxByOrNull { it.second }?.first
        }

        private fun validateAppleVideoUrl(raw: String?): String? {
            val trimmed = raw?.trim() ?: return null
            if (trimmed.isEmpty() ||
                !trimmed.startsWith("https://", ignoreCase = true) ||
                trimmed.contains('{') ||
                trimmed.contains('}')
            ) {
                return null
            }
            val pathLower = trimmed.substringBefore('?').substringBefore('#').lowercase(Locale.US)
            val isImage = pathLower.endsWith(".jpg") || pathLower.endsWith(".jpeg") ||
                pathLower.endsWith(".png") || pathLower.endsWith(".webp") || pathLower.endsWith(".gif")
            return if (isImage) null else trimmed
        }

        private fun collectFallbackVideoUrls(
            el: JsonElement?,
            keyHint: String,
            depth: Int,
            maxDepth: Int,
            out: MutableList<Pair<String, Int>>
        ) {
            if (el == null || el.isJsonNull || depth > maxDepth) return
            when {
                el.isJsonPrimitive && el.asJsonPrimitive.isString -> {
                    val valid = validateAppleVideoUrl(el.asString) ?: return
                    val pathLower = valid.substringBefore('?').substringBefore('#').lowercase(Locale.US)
                    if (pathLower.endsWith(".m3u8") || pathLower.endsWith(".mp4")) {
                        val hintLower = "$keyHint $valid".lowercase(Locale.US)
                        var score = if (pathLower.endsWith(".m3u8")) 10 else 5
                        if (hintLower.contains("landscape") || hintLower.contains("16x9")) score += 8
                        out += valid to score
                    }
                }
                el.isJsonObject -> {
                    for ((k, v) in el.asJsonObject.entrySet()) {
                        if (k.equals("preview", ignoreCase = true)) continue
                        collectFallbackVideoUrls(v, keyHint = k, depth = depth + 1, maxDepth = maxDepth, out = out)
                    }
                }
                el.isJsonArray -> {
                    val arr = el.asJsonArray
                    for (i in 0 until arr.size()) {
                        collectFallbackVideoUrls(arr[i], keyHint = keyHint, depth = depth + 1, maxDepth = maxDepth, out = out)
                    }
                }
            }
        }

        private fun isArcadeOffer(lockup: JsonObject): Boolean {
            val offerType = cleanAppleText(lockup.obj("offerDisplayProperties")?.str("offerType"))
            return offerType.equals("arcadeApp", ignoreCase = true)
        }

        private fun isEventLikeEyebrow(eyebrow: String): Boolean {
            val upper = eyebrow.uppercase(Locale.US)
            return upper.contains("EVENT") ||
                upper.contains("UPDATE") ||
                upper.contains("OFFER") ||
                upper.contains("LIMITED") ||
                upper.contains("PREMIERE") ||
                upper.contains("NOW STREAMING") ||
                upper.contains("CHALLENGE")
        }

        private fun normalizeEditorialEventEyebrow(eyebrow: String): String {
            val upper = eyebrow.uppercase(Locale.US)
            return when {
                upper.contains("HAPPENING") || upper.contains("NOW STREAMING") || upper.contains("LIMITED") -> "HAPPENING NOW"
                upper.contains("AVAILABLE") || upper.contains("UPDATE") || upper.contains("PREMIERE") -> "NOW AVAILABLE"
                upper.isNotBlank() -> upper
                else -> "FEATURED EVENT"
            }
        }

        /**
         * Identifies obvious iOS games (e.g. `"Bluey: Let's Play!"`, `"Toca Boca World: Game & Play"`)
         * while keeping non-game social/media/learning apps (e.g. Discord `"Fun & Games"`,
         * Duolingo `"Chess & Math"`, NBA `"Live Games & Scores"`).
         */
        internal fun isLikelyGame(
            appName: String,
            developerName: String = "",
            lockupSubtitle: String = "",
            caption: String = "",
            headline: String = "",
            genres: List<String> = emptyList()
        ): Boolean {
            if (genres.any { g ->
                    val low = g.lowercase(Locale.US)
                    low == "game" || low == "games" || low == "6014" || low.contains("games")
                }
            ) {
                return true
            }
            val lowerApp = appName.lowercase(Locale.US)
            val lowerDev = developerName.lowercase(Locale.US)
            val lowerSub = lockupSubtitle.lowercase(Locale.US)
            val lowerCap = caption.lowercase(Locale.US)
            val lowerHeadline = headline.lowercase(Locale.US)

            if (GAME_DEVELOPER_TOKENS.any { lowerDev.contains(it) }) return true
            if (GAME_APP_NAME_TOKENS.any { lowerApp.contains(it) }) return true
            if (GAME_SUBTITLE_TOKENS.any { lowerSub.contains(it) || lowerHeadline.contains(it) }) return true
            if (lowerCap == "game of the day" ||
                lowerCap == "apple arcade" ||
                lowerCap == "games we love" ||
                lowerCap == "what we’re playing" ||
                lowerCap == "what we're playing" ||
                lowerHeadline.contains("game of the day")
            ) {
                return true
            }
            if (lowerCap == "for kids" && (lowerApp.contains("game") || lowerSub.contains("game"))) {
                return true
            }
            return false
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
                    dateLabel?.uppercase(Locale.US) ?: "FEATURED EVENT"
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
                            if (!hero.videoUrl.isNullOrBlank()) {
                                addProperty("videoUrl", hero.videoUrl)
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
                            if (!event.videoUrl.isNullOrBlank()) {
                                addProperty("videoUrl", event.videoUrl)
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
                    artworkBgColorArgb = obj.longOrNull("artworkBgColorArgb"),
                    videoUrl = validateAppleVideoUrl(obj.str("videoUrl"))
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
                    artworkBgColorArgb = obj.longOrNull("artworkBgColorArgb"),
                    videoUrl = validateAppleVideoUrl(obj.str("videoUrl"))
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
