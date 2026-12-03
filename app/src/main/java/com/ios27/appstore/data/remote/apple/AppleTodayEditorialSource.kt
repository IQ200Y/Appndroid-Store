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
import com.ios27.appstore.data.model.isNonGameAppEligible
import com.ios27.appstore.data.model.showcasePopularityScore
import com.ios27.appstore.data.model.upgradePlayImageUrl
import com.ios27.appstore.data.remote.NetworkModule
import com.ios27.appstore.data.settings.AppLanguageManager
import com.ios27.appstore.data.settings.RegionManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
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
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/**
 * Single-app or event editorial card scraped from Apple's live English `Today`
 * storefronts (`todayCard`, `editorialCard`, `appPromotion`).
 */
data class AppleTodayCardItem(
    val statusLabel: String,
    val eyebrow: String,
    val headline: String,
    val subtitle: String,
    val appName: String,
    val developerName: String,
    val iosBundleId: String = "",
    val artworkUrl: String,
    val artworkBgColorArgb: Long? = null,
    val isEvent: Boolean = false,
    val isGameHint: Boolean = false,
    val explicitGenreKind: AppleTodayGenreKind = AppleTodayGenreKind.UNKNOWN
)

enum class AppleTodayGenreKind {
    UNKNOWN,
    GAME,
    NON_GAME_APP
}

data class AppleTodayStoryLockup(
    val appName: String,
    val developerName: String,
    val iosBundleId: String = "",
    val isGameHint: Boolean = false,
    val explicitGenreKind: AppleTodayGenreKind = AppleTodayGenreKind.UNKNOWN
)

/**
 * Multi-app editorial story card (e.g., `TodayCardLockupListOverlay` or story
 * feature without a single lockup, such as Dream Big / From The Editors).
 */
data class AppleTodayCollectionStory(
    val eyebrow: String,
    val headline: String,
    val subtitle: String,
    val artworkUrl: String,
    val artworkBgColorArgb: Long? = null,
    val lockups: List<AppleTodayStoryLockup> = emptyList(),
    val isLockupListOverlay: Boolean = false
)

data class AppleTodayFeed(
    val cards: List<AppleTodayCardItem> = emptyList(),
    val collectionStories: List<AppleTodayCollectionStory> = emptyList(),
    val fetchedAtMs: Long = 0L
)

data class MatchedTodayCard(
    val apple: AppleTodayCardItem,
    val playApp: AppInfo
)

data class MatchedTodayCollectionStory(
    val story: AppleTodayCollectionStory,
    val matchedApps: List<AppInfo> = emptyList()
)

data class MatchedTodayEditorial(
    val cards: List<MatchedTodayCard> = emptyList(),
    val collectionStories: List<MatchedTodayCollectionStory> = emptyList()
)

/**
 * Filters out hardware- or platform-exclusive Apple stories (watchOS, Apple Watch,
 * Apple Arcade, Vision Pro, Mac-only) and sanitizes all visible editorial copy so
 * iOS/Apple-specific branding never leaks into Android UI cards.
 */
object AppleCopySanitizer {

    private val EXCLUSIVE_ARCADE_REGEX = Regex("""\bapple\s+arcade\b""", RegexOption.IGNORE_CASE)
    private val EXCLUSIVE_WATCH_REGEX = Regex(
        """\b(watch\s*os|apple\s+watch|watch\s+faces|watch\s+app)\b""",
        RegexOption.IGNORE_CASE
    )
    private val EXCLUSIVE_VISION_REGEX = Regex(
        """\b(vision\s+pro|vision\s*os|apple\s+vision)\b""",
        RegexOption.IGNORE_CASE
    )
    private val EXCLUSIVE_MAC_REGEX = Regex(
        """\b(mac\s*os|macbook|imac|mac\s+studio|mac\s+mini|mac\s+pro|on\s+(?:the\s+|your\s+)?mac|for\s+(?:the\s+|your\s+)?mac|mac\s+app|exclusively\s+on\s+mac)\b""",
        RegexOption.IGNORE_CASE
    )
    private val EXCLUSIVE_APPLE_ONLY_REGEX = Regex(
        """\b(only\s+on\s+iphone|exclusively\s+on\s+iphone|iphone\s+only|only\s+on\s+ipad|exclusively\s+on\s+ipad|ipad\s+only|ipad-only)\b""",
        RegexOption.IGNORE_CASE
    )
    private val KNOWN_IOS_OR_CONSOLE_ONLY_REGEX = Regex(
        """\b(no\s+man'?s\s+sky|no\s+mans\s+sky|death\s+stranding|assassin'?s\s+creed\s+mirage|assassins\s+creed\s+mirage|resident\s+evil\s+(?:4|village|7|2)|sneaky\s+sasquatch|fantasian|hello\s+kitty\s+island\s+adventure|oceanhorn\s+2|sonic\s+dream\s+team|tamagotchi\s+adventure\s+kingdom|puyo\s+puyo\s+puzzle\s+pop|tmnt\s+splintered\s+fate|what\s+the\s+(?:car|golf|clash)|wylde\s+flowers|outlanders|disney\s+dreamlight\s+valley|sniper\s+elite\s+4|control\s+ultimate\s+edition|cyberpunk\s+2077|frostpunk\s+2|palworld|infinity\s+blade|nba\s+2k2[45]\s+arcade|nfl\s+retro\s+bowl\s*25|mini\s+motorways|grindstone|skate\s+city|balatro\+|stardew\s+valley\+|slay\s+the\s+spire\+|dead\s+cells\+|vampire\s+survivors\+|bloons\s+td\s+6\+|fruit\s+ninja\s+classic\+|monument\s+valley\+|mini\s+metro\+|reigns\+)\b""",
        RegexOption.IGNORE_CASE
    )
    private val ARCADE_PLUS_GAME_SUFFIX_REGEX = Regex("""^[A-Za-z0-9][A-Za-z0-9\s:'!&.-]{2,}\+$""")

    private val FORBIDDEN_APPLE_COPY_REGEX = Regex(
        """\b(iphone|ipad|ipados|watchos|apple\s+watch|apple\s+intelligence|apple\s+arcade|ios|app\s+store)\b""",
        RegexOption.IGNORE_CASE
    )

    private val REPLACEMENTS: List<Pair<Regex, String>> = listOf(
        Regex("""\bon\s+the\s+app\s+store\b""", RegexOption.IGNORE_CASE) to "on the Store",
        Regex("""\bin\s+the\s+app\s+store\b""", RegexOption.IGNORE_CASE) to "in the Store",
        Regex("""\bapp\s+store\s+awards?\b""", RegexOption.IGNORE_CASE) to "Store Awards",
        Regex("""\bapp\s+store\b""", RegexOption.IGNORE_CASE) to "Store",
        Regex("""\bapple\s+design\s+awards?\b""", RegexOption.IGNORE_CASE) to "Design Awards",
        Regex("""\bapple\s+intelligence\b""", RegexOption.IGNORE_CASE) to "AI",
        Regex("""\bapple\s+arcade\b""", RegexOption.IGNORE_CASE) to "Arcade",
        Regex("""\bapple\s+watch\b""", RegexOption.IGNORE_CASE) to "smartwatch",
        Regex("""\bwatch\s*os\b""", RegexOption.IGNORE_CASE) to "wearables",
        Regex("""\bapple\s+vision\s+pro\b""", RegexOption.IGNORE_CASE) to "headset",
        Regex("""\bvision\s+pro\b""", RegexOption.IGNORE_CASE) to "headset",
        Regex("""\bvision\s*os\b""", RegexOption.IGNORE_CASE) to "spatial",
        Regex("""\bipados\b""", RegexOption.IGNORE_CASE) to "tablet",
        Regex("""\bmacos\b""", RegexOption.IGNORE_CASE) to "desktop",
        Regex("""\bon\s+(?:your\s+)?(?:iphone|ipad)\s+(?:and|or|&)\s+(?:ipad|iphone)\b""", RegexOption.IGNORE_CASE) to "on Android",
        Regex("""\bfor\s+(?:your\s+)?(?:iphone|ipad)\s+(?:and|or|&)\s+(?:ipad|iphone)\b""", RegexOption.IGNORE_CASE) to "for Android",
        Regex("""\b(?:iphone|ipad)\s+(?:and|or|&)\s+(?:ipad|iphone)\b""", RegexOption.IGNORE_CASE) to "mobile and tablet",
        Regex("""\bon\s+your\s+iphone\b""", RegexOption.IGNORE_CASE) to "on your phone",
        Regex("""\bfor\s+your\s+iphone\b""", RegexOption.IGNORE_CASE) to "for your phone",
        Regex("""\bfrom\s+your\s+iphone\b""", RegexOption.IGNORE_CASE) to "from your phone",
        Regex("""\byour\s+iphone\b""", RegexOption.IGNORE_CASE) to "your phone",
        Regex("""\bon\s+iphone\b""", RegexOption.IGNORE_CASE) to "on Android",
        Regex("""\bfor\s+iphone\b""", RegexOption.IGNORE_CASE) to "for Android",
        Regex("""\bon\s+your\s+ipad\b""", RegexOption.IGNORE_CASE) to "on your tablet",
        Regex("""\bfor\s+your\s+ipad\b""", RegexOption.IGNORE_CASE) to "for your tablet",
        Regex("""\bfrom\s+your\s+ipad\b""", RegexOption.IGNORE_CASE) to "from your tablet",
        Regex("""\byour\s+ipad\b""", RegexOption.IGNORE_CASE) to "your tablet",
        Regex("""\bon\s+ipad\b""", RegexOption.IGNORE_CASE) to "on tablet",
        Regex("""\bfor\s+ipad\b""", RegexOption.IGNORE_CASE) to "for tablet",
        Regex("""\biphones\b""", RegexOption.IGNORE_CASE) to "phones",
        Regex("""\biphone\b""", RegexOption.IGNORE_CASE) to "mobile",
        Regex("""\bipads\b""", RegexOption.IGNORE_CASE) to "tablets",
        Regex("""\bipad\b""", RegexOption.IGNORE_CASE) to "tablet",
        Regex("""\bios(?:\s*\d+(?:\.\d+)?)?\b""", RegexOption.IGNORE_CASE) to "Android",
        Regex("""\bapple\s+pencil\b""", RegexOption.IGNORE_CASE) to "stylus",
        Regex("""\bimessage\b""", RegexOption.IGNORE_CASE) to "Messaging",
        Regex("""\bfacetime\b""", RegexOption.IGNORE_CASE) to "video chat",
        Regex("""\bsiri\b""", RegexOption.IGNORE_CASE) to "Voice Assistant",
        Regex("""\bairdrop\b""", RegexOption.IGNORE_CASE) to "quick share",
        Regex("""\bicloud\b""", RegexOption.IGNORE_CASE) to "cloud",
        Regex("""\bmagsafe\b""", RegexOption.IGNORE_CASE) to "magnetic",
        Regex("""\bdynamic\s+island\b""", RegexOption.IGNORE_CASE) to "live banner"
    )

    private val ARTICLE_A_ANDROID_REGEX = Regex("""\b([Aa])\s+(Android|AI)\b""")
    private val ARTICLE_AN_MOBILE_REGEX = Regex("""\b([Aa])n\s+(mobile|tablet|phone|smartwatch)\b""")
    private val WHITESPACE_REGEX = Regex("""\s+""")

    fun isKnownIosOrConsoleExclusiveTitle(
        isGameHint: Boolean = false,
        vararg texts: String
    ): Boolean {
        for (raw in texts) {
            if (raw.isBlank()) continue
            val normalized = raw
                .replace('\u00A0', ' ')
                .replace('’', '\'')
                .replace('-', ' ')
                .replace('_', ' ')
            if (KNOWN_IOS_OR_CONSOLE_ONLY_REGEX.containsMatchIn(normalized)) return true
            if (isGameHint && ARCADE_PLUS_GAME_SUFFIX_REGEX.matches(raw.trim())) {
                return true
            }
        }
        return false
    }

    fun isKnownIosOrConsoleExclusiveTitle(vararg texts: String): Boolean =
        isKnownIosOrConsoleExclusiveTitle(isGameHint = false, *texts)

    fun isAppleHardwareOrArcadeExclusive(
        offerType: String = "",
        genres: List<String> = emptyList(),
        vararg texts: String
    ): Boolean {
        if (offerType.equals("arcadeApp", ignoreCase = true)) return true
        val combined = texts.joinToString(" ")
        if (combined.isBlank()) return false
        if (EXCLUSIVE_ARCADE_REGEX.containsMatchIn(combined)) return true
        if (EXCLUSIVE_WATCH_REGEX.containsMatchIn(combined)) return true
        if (EXCLUSIVE_VISION_REGEX.containsMatchIn(combined)) return true
        if (EXCLUSIVE_MAC_REGEX.containsMatchIn(combined)) return true
        if (EXCLUSIVE_APPLE_ONLY_REGEX.containsMatchIn(combined)) return true
        val hasArcadeGenre = genres.any { it.contains("arcade", ignoreCase = true) && it.contains("apple", ignoreCase = true) }
        return hasArcadeGenre
    }

    fun containsForbiddenAppleCopy(text: String): Boolean =
        text.isNotBlank() && FORBIDDEN_APPLE_COPY_REGEX.containsMatchIn(text)

    fun sanitizeAppleCopy(raw: String): String {
        val cleaned = StoreTextSanitizer.sanitizeSingleLine(raw)
            .replace(WHITESPACE_REGEX, " ")
            .trim()
        if (cleaned.isEmpty()) return ""

        val hasLetters = cleaned.any { it.isLetter() }
        val wasAllCaps = hasLetters && cleaned.none { it.isLowerCase() }

        var result = cleaned
        for ((pattern, replacement) in REPLACEMENTS) {
            result = pattern.replace(result, replacement)
        }

        result = ARTICLE_A_ANDROID_REGEX.replace(result) { match ->
            val a = match.groupValues[1]
            val next = match.groupValues[2]
            val an = if (a == "A") "An" else "an"
            "$an $next"
        }
        result = ARTICLE_AN_MOBILE_REGEX.replace(result) { match ->
            val a = match.groupValues[1]
            val next = match.groupValues[2]
            "$a $next"
        }

        result = result.replace(WHITESPACE_REGEX, " ").trim()
        if (wasAllCaps) {
            result = result.uppercase(Locale.US)
        } else if (result.isNotEmpty() && result[0].isLowerCase()) {
            result = result.replaceFirstChar { it.uppercase(Locale.US) }
        }
        return result
    }
}

/**
 * Fetches, parses, sanitizes, and caches live Apple App Store `Today` editorial
 * cards, in-app events, and multi-app collection stories across 4 live English
 * Apple storefronts in parallel:
 * 1. US Today (`https://apps.apple.com/us/iphone/today`)
 * 2. UK Today (`https://apps.apple.com/gb/iphone/today`)
 * 3. AU Today (`https://apps.apple.com/au/iphone/today`)
 * 4. CA Today (`https://apps.apple.com/ca/iphone/today`)
 *
 * Caching strategy:
 * - Memory cache (`6h` TTL)
 * - Atomic disk cache (`apple_today_editorial_v1.json`, `6h` fresh TTL)
 * - Stale disk fallback (`48h` TTL) when offline / timed out
 * - Live storefront fetch strictly bounded by `withTimeoutOrNull(6_000L)`
 */
class AppleTodayEditorialSource internal constructor(
    private val cacheDir: File,
    private val httpClient: OkHttpClient = NetworkModule.fastOkHttpClient,
    private val storefrontUrls: List<String> = STOREFRONT_URLS,
    private val nowMs: () -> Long = { System.currentTimeMillis() }
) {
    constructor(context: Context) : this(context.applicationContext.cacheDir)

    private val cacheFile: File get() = File(cacheDir, CACHE_FILE_NAME)
    private val fetchMutex = Mutex()

    @Volatile
    private var memoryCache: AppleTodayFeed? = null

    suspend fun fetchFeed(forceRefresh: Boolean = false): AppleTodayFeed = withContext(Dispatchers.IO) {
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

            // Collect completed storefront results even if one storefront stalls past the 6s budget.
            val completedByIndex = ConcurrentHashMap<Int, AppleTodayFeed>()
            withTimeoutOrNull(LIVE_FETCH_TIMEOUT_MS) {
                coroutineScope {
                    storefrontUrls.mapIndexed { idx, url ->
                        async(Dispatchers.IO) {
                            withTimeoutOrNull(PER_STOREFRONT_TIMEOUT_MS) {
                                fetchSingleStorefront(url)
                            }?.let { parsed ->
                                completedByIndex[idx] = parsed
                            }
                        }
                    }.awaitAll()
                }
            }

            val orderedFeeds = storefrontUrls.indices.mapNotNull { completedByIndex[it] }
            val merged = mergeFeeds(orderedFeeds, fetchedAtMs = nowMs())
            if (merged.isPopulated()) {
                memoryCache = merged
                writeDiskCacheAtomically(merged)
                runCatching {
                    Log.d(
                        TAG,
                        "Fetched Apple Today (${orderedFeeds.size}/${storefrontUrls.size} storefronts): " +
                            "${merged.cards.size} cards, ${merged.collectionStories.size} stories"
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
            staleMemory ?: AppleTodayFeed()
        }
    }

    private suspend fun fetchSingleStorefront(url: String): AppleTodayFeed? = runCatching {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", DESKTOP_CHROME_USER_AGENT)
            .header("Accept", ACCEPT_HTML_HEADER)
            .header("Accept-Language", ACCEPT_LANGUAGE_HEADER)
            .get()
            .build()

        val html = executeCancellableString(httpClient.newCall(request))
        if (html.isNullOrBlank()) error("Empty Apple Today HTML response for $url")
        parseHtml(html, fetchedAtMs = nowMs())
    }.onFailure { err ->
        if (err is CancellationException) throw err
        runCatching { Log.w(TAG, "Apple Today fetch failed for $url: ${err.message}") }
    }.getOrNull()

    private suspend fun executeCancellableString(call: Call): String? =
        suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation {
                runCatching { call.cancel() }
            }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resume(null)
                }

                override fun onResponse(call: Call, response: Response) {
                    val bodyStr = response.use { res ->
                        if (!res.isSuccessful) null else runCatching { res.body.string() }.getOrNull()
                    }
                    if (cont.isActive) cont.resume(bodyStr)
                }
            })
        }

    fun getCachedFeedOrNull(): AppleTodayFeed? {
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
            if (cacheFile.exists()) cacheFile.delete()
        }
    }

    private fun readDiskCache(): AppleTodayFeed? = runCatching {
        val file = cacheFile
        if (!file.exists() || !file.isFile) return null
        val raw = file.readText(Charsets.UTF_8)
        if (raw.isBlank()) return null
        deserializeFeed(raw)
    }.getOrNull()

    private fun writeDiskCacheAtomically(feed: AppleTodayFeed) {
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

    private fun AppleTodayFeed.isPopulated(): Boolean =
        cards.isNotEmpty() || collectionStories.isNotEmpty()

    companion object {
        private const val TAG = "AppleTodayEditorial"
        private const val CACHE_FILE_NAME = "apple_today_editorial_v1.json"
        private const val CACHE_SCHEMA_VERSION = 2

        const val US_TODAY_URL = "https://apps.apple.com/us/iphone/today"
        const val GB_TODAY_URL = "https://apps.apple.com/gb/iphone/today"
        const val AU_TODAY_URL = "https://apps.apple.com/au/iphone/today"
        const val CA_TODAY_URL = "https://apps.apple.com/ca/iphone/today"

        val STOREFRONT_URLS: List<String> = listOf(
            US_TODAY_URL,
            GB_TODAY_URL,
            AU_TODAY_URL,
            CA_TODAY_URL
        )

        const val CACHE_TTL_MS = AppleEditorialSource.CACHE_TTL_MS
        const val STALE_FALLBACK_TTL_MS = AppleEditorialSource.STALE_FALLBACK_TTL_MS
        const val LIVE_FETCH_TIMEOUT_MS = 6_000L
        private const val PER_STOREFRONT_TIMEOUT_MS = 4_800L

        private val HTML_BR_REGEX = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
        private val WHITESPACE_REGEX = Regex("\\s+")

        private const val DESKTOP_CHROME_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"
        private const val ACCEPT_HTML_HEADER =
            "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
        private const val ACCEPT_LANGUAGE_HEADER = "en-US,en;q=0.9"

        private val EXPLICIT_NON_GAME_GENRES = setOf(
            "utilities", "productivity", "finance", "health & fitness", "medical",
            "shopping", "food & drink", "photo & video", "social networking",
            "navigation", "travel", "news", "weather", "business", "developer tools",
            "reference", "books", "music", "lifestyle", "entertainment", "education"
        )

        fun parseHtml(
            html: String,
            fetchedAtMs: Long = System.currentTimeMillis()
        ): AppleTodayFeed {
            val json = AppleEditorialSource.extractSerializedServerDataJson(html)
                ?: return AppleTodayFeed(fetchedAtMs = fetchedAtMs)
            return parseSerializedServerData(json, fetchedAtMs)
        }

        fun parseSerializedServerData(
            json: String,
            fetchedAtMs: Long = System.currentTimeMillis()
        ): AppleTodayFeed {
            if (json.isBlank()) return AppleTodayFeed(fetchedAtMs = fetchedAtMs)
            val root = runCatching { JsonParser.parseString(json) }.getOrNull()
                ?: return AppleTodayFeed(fetchedAtMs = fetchedAtMs)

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

            val cards = ArrayList<AppleTodayCardItem>()
            val stories = ArrayList<AppleTodayCollectionStory>()
            val seenCardKeys = HashSet<String>()
            val seenStoryKeys = HashSet<String>()

            for (entry in topEntries) {
                val shelves = entry.obj("data")?.array("shelves") ?: entry.array("shelves") ?: continue
                for (shelfElem in shelves) {
                    val shelf = shelfElem.asObjOrNull() ?: continue
                    val contentType = shelf.str("contentType")
                    val items = shelf.array("items") ?: continue
                    when (contentType) {
                        "todayCard" -> parseTodayShelf(items, cards, stories, seenCardKeys, seenStoryKeys)
                        "editorialCard" -> parseEditorialShelf(items, cards, stories, seenCardKeys, seenStoryKeys)
                        "appPromotion" -> parsePromotionShelf(items, cards, seenCardKeys)
                    }
                }
            }

            return AppleTodayFeed(
                cards = cards,
                collectionStories = stories,
                fetchedAtMs = fetchedAtMs
            )
        }

        internal fun mergeFeeds(
            feeds: List<AppleTodayFeed>,
            fetchedAtMs: Long
        ): AppleTodayFeed {
            if (feeds.isEmpty()) return AppleTodayFeed(fetchedAtMs = fetchedAtMs)
            val mergedCards = ArrayList<AppleTodayCardItem>()
            val cardIndexByAppKey = HashMap<String, Int>()
            val mergedStories = ArrayList<AppleTodayCollectionStory>()
            val seenStoryKeys = HashSet<String>()

            for (feed in feeds) {
                for (card in feed.cards) {
                    if (card.artworkUrl.isBlank()) continue
                    if (AppleCopySanitizer.isAppleHardwareOrArcadeExclusive(
                            texts = arrayOf(card.appName, card.developerName, card.statusLabel, card.eyebrow, card.headline, card.subtitle)
                        )
                    ) {
                        continue
                    }
                    val sanitized = sanitizeCard(card)
                    val appKey = normalizeDedupName(cleanDisplayName(sanitized.appName))
                    if (appKey.isEmpty()) continue
                    val prevIdx = cardIndexByAppKey[appKey]
                    if (prevIdx == null) {
                        cardIndexByAppKey[appKey] = mergedCards.size
                        mergedCards += sanitized
                    } else if (shouldReplaceCard(mergedCards[prevIdx], sanitized)) {
                        mergedCards[prevIdx] = sanitized
                    }
                }
                for (story in feed.collectionStories) {
                    if (story.artworkUrl.isBlank() || story.headline.isBlank()) continue
                    if (story.lockups.size < 2) continue
                    val leadLockup = story.lockups.first()
                    if (AppleCopySanitizer.isAppleHardwareOrArcadeExclusive(
                            texts = arrayOf(
                                story.eyebrow,
                                story.headline,
                                story.subtitle,
                                leadLockup.appName,
                                leadLockup.developerName
                            )
                        ) || AppleCopySanitizer.isKnownIosOrConsoleExclusiveTitle(
                            story.eyebrow,
                            story.headline,
                            story.subtitle,
                            story.artworkUrl,
                            leadLockup.appName
                        ) || AppleCopySanitizer.isKnownIosOrConsoleExclusiveTitle(
                            isGameHint = leadLockup.isGameHint,
                            leadLockup.appName
                        )
                    ) {
                        continue
                    }
                    val sanitizedStory = story.copy(
                        eyebrow = AppleCopySanitizer.sanitizeAppleCopy(story.eyebrow).ifBlank { "FROM THE EDITORS" },
                        headline = AppleCopySanitizer.sanitizeAppleCopy(story.headline),
                        subtitle = AppleCopySanitizer.sanitizeAppleCopy(story.subtitle)
                    )
                    val key = normalizeDedupName(sanitizedStory.headline)
                    if (key.isNotEmpty() && seenStoryKeys.add(key)) {
                        mergedStories += sanitizedStory
                    }
                }
            }

            return AppleTodayFeed(
                cards = mergedCards,
                collectionStories = mergedStories,
                fetchedAtMs = fetchedAtMs
            )
        }

        /**
         * Combines verified cards from the 4 live `Today` storefronts with unused sanitized
         * editorial & event cards from [appsFeed] (`AppleEditorialSource`) and [gamesFeed]
         * (`AppleGamesEditorialSource`) so `Today` always maintains a rich 12-20+ card pool.
         */
        fun mergeWithAppsAndGames(
            todayFeed: AppleTodayFeed,
            appsFeed: AppleEditorialFeed,
            gamesFeed: AppleEditorialFeed,
            fetchedAtMs: Long = System.currentTimeMillis()
        ): AppleTodayFeed {
            val combined = ArrayList<AppleTodayCardItem>(
                todayFeed.cards.size + appsFeed.heroes.size + appsFeed.events.size +
                    gamesFeed.heroes.size + gamesFeed.events.size
            )
            val indexByAppKey = HashMap<String, Int>()

            fun addOrUpgrade(rawCard: AppleTodayCardItem) {
                if (rawCard.artworkUrl.isBlank() || rawCard.appName.isBlank()) return
                if (AppleCopySanitizer.isAppleHardwareOrArcadeExclusive(
                        texts = arrayOf(
                            rawCard.appName,
                            rawCard.developerName,
                            rawCard.statusLabel,
                            rawCard.eyebrow,
                            rawCard.headline,
                            rawCard.subtitle
                        )
                    ) || AppleCopySanitizer.isKnownIosOrConsoleExclusiveTitle(
                        isGameHint = rawCard.isGameHint,
                        rawCard.appName,
                        rawCard.headline,
                        rawCard.subtitle
                    )
                ) {
                    return
                }
                val card = sanitizeCard(rawCard)
                val appKey = normalizeDedupName(cleanDisplayName(card.appName))
                if (appKey.isEmpty()) return
                val prevIdx = indexByAppKey[appKey]
                if (prevIdx == null) {
                    indexByAppKey[appKey] = combined.size
                    combined += card
                } else if (shouldReplaceCard(combined[prevIdx], card)) {
                    combined[prevIdx] = card
                }
            }

            todayFeed.cards.forEach(::addOrUpgrade)

            val appCards = ArrayList<AppleTodayCardItem>(appsFeed.events.size + appsFeed.heroes.size)
            appsFeed.events.forEach { ev -> appCards += fromEditorialEvent(ev, isGameHint = false) }
            appsFeed.heroes.forEach { hero -> appCards += fromEditorialHero(hero, isGameHint = false) }

            val gameCards = ArrayList<AppleTodayCardItem>(gamesFeed.events.size + gamesFeed.heroes.size)
            gamesFeed.events.forEach { ev -> gameCards += fromEditorialEvent(ev, isGameHint = true) }
            gamesFeed.heroes.forEach { hero -> gameCards += fromEditorialHero(hero, isGameHint = true) }

            val maxLen = maxOf(appCards.size, gameCards.size)
            for (i in 0 until maxLen) {
                if (i < appCards.size) addOrUpgrade(appCards[i])
                if (i < gameCards.size) addOrUpgrade(gameCards[i])
            }

            return AppleTodayFeed(
                cards = combined,
                collectionStories = todayFeed.collectionStories,
                fetchedAtMs = maxOf(todayFeed.fetchedAtMs, fetchedAtMs)
            )
        }

        private fun fromEditorialHero(
            hero: AppleEditorialHeroItem,
            isGameHint: Boolean
        ): AppleTodayCardItem {
            val rawEyebrow = hero.eyebrow.trim().uppercase(Locale.US).ifBlank { "FEATURED" }
            val statusLabel = normalizeStatusLabel(rawEyebrow, isEvent = false, isGameHint = isGameHint)
            val eyebrow = if (rawEyebrow.equals(statusLabel, ignoreCase = true)) {
                if (isGameHint) "GAME SPOTLIGHT" else "APP SPOTLIGHT"
            } else {
                rawEyebrow
            }
            return AppleTodayCardItem(
                statusLabel = statusLabel,
                eyebrow = eyebrow,
                headline = hero.headline.trim().ifBlank { cleanDisplayName(hero.appName) },
                subtitle = hero.subtitle.trim(),
                appName = hero.appName.trim(),
                developerName = hero.developerName.trim(),
                iosBundleId = hero.iosBundleId.trim(),
                artworkUrl = hero.artworkUrl.trim(),
                artworkBgColorArgb = hero.artworkBgColorArgb,
                isEvent = false,
                isGameHint = isGameHint,
                explicitGenreKind = if (isGameHint) AppleTodayGenreKind.GAME else AppleTodayGenreKind.NON_GAME_APP
            )
        }

        private fun fromEditorialEvent(
            event: AppleEditorialEventItem,
            isGameHint: Boolean
        ): AppleTodayCardItem {
            val statusLabel = normalizeStatusLabel(
                raw = event.statusEyebrow.trim().ifBlank { event.badge.trim() },
                isEvent = true,
                isGameHint = isGameHint
            )
            val rawBadge = event.badge.trim().uppercase(Locale.US).ifBlank { "LIVE EVENT" }
            val eyebrow = if (rawBadge.equals(statusLabel, ignoreCase = true)) {
                if (isGameHint) "LIVE GAME EVENT" else "LIVE EVENT"
            } else {
                rawBadge
            }
            return AppleTodayCardItem(
                statusLabel = statusLabel,
                eyebrow = eyebrow,
                headline = event.title.trim().ifBlank { cleanDisplayName(event.appName) },
                subtitle = event.subtitle.trim(),
                appName = event.appName.trim(),
                developerName = event.developerName.trim(),
                iosBundleId = event.iosBundleId.trim(),
                artworkUrl = event.artworkUrl.trim(),
                artworkBgColorArgb = event.artworkBgColorArgb,
                isEvent = true,
                isGameHint = isGameHint,
                explicitGenreKind = if (isGameHint) AppleTodayGenreKind.GAME else AppleTodayGenreKind.NON_GAME_APP
            )
        }

        private fun parseTodayShelf(
            items: JsonArray,
            cardsOut: MutableList<AppleTodayCardItem>,
            storiesOut: MutableList<AppleTodayCollectionStory>,
            seenCardKeys: MutableSet<String>,
            seenStoryKeys: MutableSet<String>
        ) {
            for (elem in items) {
                val item = elem.asObjOrNull() ?: continue
                val overlay = item.obj("overlay")
                val overlayKind = cleanAppleText(overlay?.str("\$kind"))
                val rawHeading = cleanAppleText(item.str("heading"))
                    .ifBlank { cleanAppleText(item.str("caption")) }
                    .ifBlank { cleanAppleText(overlay?.str("heading")) }
                val rawTitle = cleanAppleText(item.str("title"))
                    .ifBlank { cleanAppleText(overlay?.str("title")) }
                val inlineDesc = cleanAppleText(item.str("inlineDescription"))
                    .ifBlank { cleanAppleText(item.str("subtitle")) }
                    .ifBlank { cleanAppleText(overlay?.str("subtitle")) }

                val media = item.obj("media") ?: item.obj("heroMedia")
                val mediaKind = cleanAppleText(media?.str("kind"))
                val artworkNode = media?.array("artworks")?.firstOrNull()?.asObjOrNull()
                    ?: media?.obj("artwork")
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

                val multiLockupsArray = overlay?.array("lockups") ?: item.array("lockups")
                val isLockupList = overlayKind.equals("TodayCardLockupListOverlay", ignoreCase = true) ||
                    (multiLockupsArray != null && multiLockupsArray.size() > 0)

                if (isLockupList) {
                    if (AppleCopySanitizer.isAppleHardwareOrArcadeExclusive(
                            texts = arrayOf(rawHeading, rawTitle, inlineDesc)
                        ) || AppleCopySanitizer.isKnownIosOrConsoleExclusiveTitle(
                            rawHeading, rawTitle, inlineDesc, artworkUrl
                        )
                    ) {
                        continue
                    }
                    val rawLeadLockup = multiLockupsArray?.firstOrNull()?.asObjOrNull() ?: continue
                    val leadOfferType = cleanAppleText(rawLeadLockup.obj("offerDisplayProperties")?.str("offerType"))
                    val leadGenres = extractGenres(rawLeadLockup)
                    val leadTitle = cleanAppleText(rawLeadLockup.str("title"))
                    val leadDeveloper = cleanAppleText(rawLeadLockup.str("developerName"))
                    val leadSubtitle = cleanAppleText(rawLeadLockup.str("subtitle"))
                    val leadGenreKind = classifyGenreKind(leadGenres)
                    val leadIsGameHint = leadGenreKind == AppleTodayGenreKind.GAME ||
                        AppleEditorialSource.isLikelyGame(
                            appName = leadTitle,
                            developerName = leadDeveloper,
                            lockupSubtitle = leadSubtitle,
                            genres = leadGenres
                        )
                    if (leadTitle.isBlank() ||
                        AppleCopySanitizer.isAppleHardwareOrArcadeExclusive(
                            offerType = leadOfferType,
                            genres = leadGenres,
                            leadTitle, leadDeveloper, leadSubtitle
                        ) || AppleCopySanitizer.isKnownIosOrConsoleExclusiveTitle(
                            isGameHint = leadIsGameHint,
                            leadTitle
                        )
                    ) {
                        continue
                    }
                    val parsedLockups = parseLockupList(multiLockupsArray)
                    val firstParsedName = parsedLockups.firstOrNull()?.appName.orEmpty()
                    if (parsedLockups.size < 2 ||
                        !cleanDisplayName(firstParsedName).equals(cleanDisplayName(leadTitle), ignoreCase = true)
                    ) {
                        continue
                    }
                    val headline = AppleCopySanitizer.sanitizeAppleCopy(
                        rawTitle.ifBlank { inlineDesc }
                    )
                    if (headline.isBlank()) continue
                    val eyebrow = AppleCopySanitizer.sanitizeAppleCopy(
                        rawHeading.uppercase(Locale.US).ifBlank { "FROM THE EDITORS" }
                    )
                    val subtitle = AppleCopySanitizer.sanitizeAppleCopy(
                        inlineDesc.takeIf { it.isNotBlank() && !it.equals(rawTitle, true) }
                            ?: parsedLockups.take(3).joinToString(", ") { cleanDisplayName(it.appName) }
                    )
                    val storyKey = normalizeDedupName(headline)
                    if (storyKey.isNotEmpty() && seenStoryKeys.add(storyKey)) {
                        storiesOut += AppleTodayCollectionStory(
                            eyebrow = eyebrow,
                            headline = headline,
                            subtitle = subtitle,
                            artworkUrl = artworkUrl,
                            artworkBgColorArgb = artworkBgColorArgb,
                            lockups = parsedLockups,
                            isLockupListOverlay = true
                        )
                    }
                    continue
                }

                val lockup = overlay?.obj("lockup") ?: item.obj("lockup")
                if (lockup == null) {
                    // Omit lockup-less editorial stories whose cover-subject app cannot be verified on Google Play.
                    continue
                }

                val offerType = cleanAppleText(lockup.obj("offerDisplayProperties")?.str("offerType"))
                val genres = extractGenres(lockup)
                val appName = cleanAppleText(lockup.str("title"))
                val developerName = cleanAppleText(lockup.str("developerName"))
                val iosBundleId = cleanAppleText(lockup.str("bundleId"))
                val lockupSubtitle = cleanAppleText(lockup.str("subtitle"))
                if (appName.isBlank()) continue

                if (AppleCopySanitizer.isAppleHardwareOrArcadeExclusive(
                        offerType = offerType,
                        genres = genres,
                        appName, developerName, lockupSubtitle, rawHeading, rawTitle, inlineDesc
                    )
                ) {
                    continue
                }

                val genreKind = classifyGenreKind(genres)
                val isGameHint = genreKind == AppleTodayGenreKind.GAME ||
                    rawTitle.equals("GAME OF THE DAY", ignoreCase = true) ||
                    rawHeading.equals("GAME OF THE DAY", ignoreCase = true) ||
                    AppleEditorialSource.isLikelyGame(
                        appName = appName,
                        developerName = developerName,
                        lockupSubtitle = lockupSubtitle,
                        caption = rawHeading,
                        headline = "$rawTitle $inlineDesc",
                        genres = genres
                    )
                if (AppleCopySanitizer.isKnownIosOrConsoleExclusiveTitle(
                        isGameHint = isGameHint,
                        appName, rawTitle, rawHeading, inlineDesc
                    )
                ) {
                    continue
                }
                val effectiveGenreKind = if (genreKind == AppleTodayGenreKind.UNKNOWN && rawTitle.equals("GAME OF THE DAY", true)) {
                    AppleTodayGenreKind.GAME
                } else {
                    genreKind
                }

                val isDayPick = rawTitle.equals("APP OF THE DAY", ignoreCase = true) ||
                    rawTitle.equals("GAME OF THE DAY", ignoreCase = true)
                val isEvent = mediaKind.equals("appEvent", ignoreCase = true) ||
                    isEventLikeLabel(rawHeading) ||
                    isEventLikeLabel(rawTitle)

                val statusRaw = when {
                    isDayPick -> rawTitle.uppercase(Locale.US)
                    rawHeading.isNotBlank() -> rawHeading.uppercase(Locale.US)
                    isEvent -> "HAPPENING NOW"
                    else -> "FEATURED"
                }
                val statusLabel = normalizeStatusLabel(statusRaw, isEvent = isEvent, isGameHint = isGameHint)
                val eyebrow = when {
                    isDayPick && rawHeading.isNotBlank() && !rawHeading.equals(rawTitle, ignoreCase = true) ->
                        rawHeading.uppercase(Locale.US)
                    isDayPick -> if (isGameHint) "DAILY GAME PICK" else "DAILY APP PICK"
                    rawHeading.isNotBlank() && !rawHeading.equals(statusLabel, ignoreCase = true) ->
                        rawHeading.uppercase(Locale.US)
                    isEvent -> if (isGameHint) "LIVE GAME EVENT" else "LIVE EVENT"
                    else -> if (isGameHint) "GAME SPOTLIGHT" else "APP SPOTLIGHT"
                }
                val headline = when {
                    isDayPick -> inlineDesc.ifBlank { lockupSubtitle.ifBlank { appName } }
                    cleanDisplayName(rawTitle).equals(cleanDisplayName(appName), ignoreCase = true) && inlineDesc.isNotBlank() ->
                        inlineDesc
                    rawTitle.isNotBlank() -> rawTitle
                    else -> inlineDesc.ifBlank { lockupSubtitle.ifBlank { appName } }
                }
                val subtitle = inlineDesc
                    .takeIf { it.isNotBlank() && !it.equals(headline, ignoreCase = true) }
                    ?: lockupSubtitle.takeIf { it.isNotBlank() && !it.equals(headline, ignoreCase = true) }
                    ?: ""

                val dedupKey = normalizeDedupName(cleanDisplayName(appName))
                if (dedupKey.isEmpty() || !seenCardKeys.add(dedupKey)) continue

                cardsOut += sanitizeCard(
                    AppleTodayCardItem(
                        statusLabel = statusLabel,
                        eyebrow = eyebrow,
                        headline = headline,
                        subtitle = subtitle,
                        appName = appName,
                        developerName = developerName,
                        iosBundleId = iosBundleId,
                        artworkUrl = artworkUrl,
                        artworkBgColorArgb = artworkBgColorArgb,
                        isEvent = isEvent,
                        isGameHint = isGameHint,
                        explicitGenreKind = effectiveGenreKind
                    )
                )
            }
        }

        private fun parseEditorialShelf(
            items: JsonArray,
            cardsOut: MutableList<AppleTodayCardItem>,
            storiesOut: MutableList<AppleTodayCollectionStory>,
            seenCardKeys: MutableSet<String>,
            seenStoryKeys: MutableSet<String>
        ) {
            for (elem in items) {
                val item = elem.asObjOrNull() ?: continue
                val artworkNode = item.obj("artwork") ?: item.obj("video")?.obj("preview")
                val artworkUrl = AppleEditorialSource.resolveMzStaticUrl(artworkNode?.str("template")) ?: continue
                val artworkBgColorArgb = parseRgbColorArgb(artworkNode?.obj("backgroundColor"))

                val rawHeadline = cleanAppleText(item.str("title"))
                val rawItemSubtitle = cleanAppleText(item.str("subtitle"))
                val rawCaption = cleanAppleText(item.str("caption"))

                val lockup = item.obj("lockup")
                if (lockup == null) {
                    // Omit lockup-less editorial stories whose cover-subject app cannot be verified on Google Play.
                    continue
                }

                val offerType = cleanAppleText(lockup.obj("offerDisplayProperties")?.str("offerType"))
                val genres = extractGenres(lockup)
                val appName = cleanAppleText(lockup.str("title"))
                val developerName = cleanAppleText(lockup.str("developerName"))
                val iosBundleId = cleanAppleText(lockup.str("bundleId"))
                val lockupSubtitle = cleanAppleText(lockup.str("subtitle"))
                if (appName.isBlank()) continue

                if (AppleCopySanitizer.isAppleHardwareOrArcadeExclusive(
                        offerType = offerType,
                        genres = genres,
                        appName, developerName, lockupSubtitle, rawCaption, rawHeadline, rawItemSubtitle
                    )
                ) {
                    continue
                }

                val (headline, subtitle) = if (
                    rawItemSubtitle.isNotBlank() &&
                    cleanDisplayName(rawHeadline).equals(cleanDisplayName(appName), ignoreCase = true)
                ) {
                    rawItemSubtitle to lockupSubtitle.ifBlank { rawItemSubtitle }
                } else {
                    rawHeadline.ifBlank { lockupSubtitle.ifBlank { appName } } to rawItemSubtitle.ifBlank { lockupSubtitle }
                }

                val genreKind = classifyGenreKind(genres)
                val isGameHint = genreKind == AppleTodayGenreKind.GAME ||
                    AppleEditorialSource.isLikelyGame(
                        appName = appName,
                        developerName = developerName,
                        lockupSubtitle = lockupSubtitle,
                        caption = rawCaption,
                        headline = "$headline $subtitle",
                        genres = genres
                    )
                if (AppleCopySanitizer.isKnownIosOrConsoleExclusiveTitle(
                        isGameHint = isGameHint,
                        appName, rawHeadline, rawCaption, rawItemSubtitle
                    )
                ) {
                    continue
                }
                val clickPage = cleanAppleText(item.obj("clickAction")?.str("page"))
                val upperCap = rawCaption.uppercase(Locale.US).ifBlank { "FEATURED" }
                val isEvent = clickPage.equals("appEventDetail", ignoreCase = true) || isEventLikeLabel(upperCap)
                val statusLabel = normalizeStatusLabel(upperCap, isEvent = isEvent, isGameHint = isGameHint)
                val eyebrow = if (upperCap.equals(statusLabel, ignoreCase = true)) {
                    if (isEvent) "LIVE EVENT" else if (isGameHint) "GAME SPOTLIGHT" else "APP SPOTLIGHT"
                } else {
                    upperCap
                }

                val dedupKey = normalizeDedupName(cleanDisplayName(appName))
                if (dedupKey.isEmpty() || !seenCardKeys.add(dedupKey)) continue

                cardsOut += sanitizeCard(
                    AppleTodayCardItem(
                        statusLabel = statusLabel,
                        eyebrow = eyebrow,
                        headline = headline,
                        subtitle = if (subtitle.equals(headline, ignoreCase = true)) lockupSubtitle else subtitle,
                        appName = appName,
                        developerName = developerName,
                        iosBundleId = iosBundleId,
                        artworkUrl = artworkUrl,
                        artworkBgColorArgb = artworkBgColorArgb,
                        isEvent = isEvent,
                        isGameHint = isGameHint,
                        explicitGenreKind = genreKind
                    )
                )
            }
        }

        private fun parsePromotionShelf(
            items: JsonArray,
            cardsOut: MutableList<AppleTodayCardItem>,
            seenCardKeys: MutableSet<String>
        ) {
            for (elem in items) {
                val item = elem.asObjOrNull() ?: continue
                val lockup = item.obj("lockup") ?: continue
                val offerType = cleanAppleText(lockup.obj("offerDisplayProperties")?.str("offerType"))
                val genres = extractGenres(lockup)

                val appName = cleanAppleText(lockup.str("title"))
                val developerName = cleanAppleText(lockup.str("developerName"))
                val iosBundleId = cleanAppleText(lockup.str("bundleId"))
                val lockupSubtitle = cleanAppleText(lockup.str("subtitle"))
                val title = cleanAppleText(item.str("title"))
                val subtitle = cleanAppleText(item.str("subtitle")).ifBlank { lockupSubtitle }
                if (appName.isBlank() || title.isBlank()) continue

                if (AppleCopySanitizer.isAppleHardwareOrArcadeExclusive(
                        offerType = offerType,
                        genres = genres,
                        appName, developerName, lockupSubtitle, title, subtitle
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
                    val fallbackUrl = AppleEditorialSource.resolveMzStaticUrl(videoPreview?.str("template")) ?: continue
                    fallbackUrl to videoPreview
                }
                val artworkBgColorArgb = parseRgbColorArgb(chosenNode?.obj("backgroundColor"))

                val badgeKind = cleanAppleText(item.str("appEventBadgeKind"))
                val formattedDates = extractFormattedDateTexts(item.array("formattedDates"))
                val statusLabel = resolveEventStatusLabel(badgeKind, formattedDates)
                val rawKind = cleanAppleText(item.str("kind")).uppercase(Locale.US).ifBlank { "SPECIAL EVENT" }
                val eyebrow = if (rawKind.equals(statusLabel, ignoreCase = true)) "LIVE EVENT" else rawKind

                val genreKind = classifyGenreKind(genres)
                val isGameHint = genreKind == AppleTodayGenreKind.GAME ||
                    AppleEditorialSource.isLikelyGame(
                        appName = appName,
                        developerName = developerName,
                        lockupSubtitle = lockupSubtitle,
                        caption = rawKind,
                        headline = title,
                        genres = genres
                    )
                if (AppleCopySanitizer.isKnownIosOrConsoleExclusiveTitle(
                        isGameHint = isGameHint,
                        appName, title, subtitle
                    )
                ) {
                    continue
                }

                val dedupKey = normalizeDedupName(cleanDisplayName(appName))
                if (dedupKey.isEmpty() || !seenCardKeys.add(dedupKey)) continue

                cardsOut += sanitizeCard(
                    AppleTodayCardItem(
                        statusLabel = statusLabel,
                        eyebrow = eyebrow,
                        headline = title,
                        subtitle = subtitle,
                        appName = appName,
                        developerName = developerName,
                        iosBundleId = iosBundleId,
                        artworkUrl = artworkUrl,
                        artworkBgColorArgb = artworkBgColorArgb,
                        isEvent = true,
                        isGameHint = isGameHint,
                        explicitGenreKind = genreKind
                    )
                )
            }
        }

        private fun parseLockupList(arr: JsonArray?): List<AppleTodayStoryLockup> {
            if (arr == null || arr.size() == 0) return emptyList()
            val out = ArrayList<AppleTodayStoryLockup>(arr.size())
            val seen = HashSet<String>()
            for (elem in arr) {
                val lockup = elem.asObjOrNull() ?: continue
                val offerType = cleanAppleText(lockup.obj("offerDisplayProperties")?.str("offerType"))
                val genres = extractGenres(lockup)
                val appName = cleanAppleText(lockup.str("title"))
                val developerName = cleanAppleText(lockup.str("developerName"))
                val iosBundleId = cleanAppleText(lockup.str("bundleId"))
                val subtitle = cleanAppleText(lockup.str("subtitle"))
                if (appName.isBlank()) continue
                if (AppleCopySanitizer.isAppleHardwareOrArcadeExclusive(
                        offerType = offerType,
                        genres = genres,
                        appName, developerName, subtitle
                    )
                ) {
                    continue
                }
                val genreKind = classifyGenreKind(genres)
                val isGameHint = genreKind == AppleTodayGenreKind.GAME ||
                    AppleEditorialSource.isLikelyGame(
                        appName = appName,
                        developerName = developerName,
                        lockupSubtitle = subtitle,
                        genres = genres
                    )
                if (AppleCopySanitizer.isKnownIosOrConsoleExclusiveTitle(
                        isGameHint = isGameHint,
                        appName
                    )
                ) {
                    continue
                }
                val key = normalizeDedupName(cleanDisplayName(appName))
                if (key.isEmpty() || !seen.add(key)) continue
                out += AppleTodayStoryLockup(
                    appName = appName,
                    developerName = developerName,
                    iosBundleId = iosBundleId,
                    isGameHint = isGameHint,
                    explicitGenreKind = genreKind
                )
            }
            return out
        }

        private fun sanitizeCard(card: AppleTodayCardItem): AppleTodayCardItem = card.copy(
            statusLabel = AppleCopySanitizer.sanitizeAppleCopy(card.statusLabel).ifBlank { "FEATURED" },
            eyebrow = AppleCopySanitizer.sanitizeAppleCopy(card.eyebrow).ifBlank { "FEATURED" },
            headline = AppleCopySanitizer.sanitizeAppleCopy(card.headline).ifBlank { cleanDisplayName(card.appName) },
            subtitle = AppleCopySanitizer.sanitizeAppleCopy(card.subtitle)
        )

        private fun shouldReplaceCard(existing: AppleTodayCardItem, incoming: AppleTodayCardItem): Boolean {
            val existingHappening = existing.statusLabel.contains("HAPPENING NOW", ignoreCase = true)
            val incomingHappening = incoming.statusLabel.contains("HAPPENING NOW", ignoreCase = true)
            if (!existingHappening && incomingHappening) return true
            if (!existing.isEvent && incoming.isEvent) return true
            return false
        }

        private fun classifyGenreKind(genres: List<String>): AppleTodayGenreKind {
            if (genres.isEmpty()) return AppleTodayGenreKind.UNKNOWN
            val hasGame = genres.any { g ->
                val low = g.lowercase(Locale.US)
                low == "game" || low == "games" || low == "6014" || low.contains("games")
            }
            if (hasGame) return AppleTodayGenreKind.GAME
            val hasNonGame = genres.any { it.lowercase(Locale.US) in EXPLICIT_NON_GAME_GENRES }
            return if (hasNonGame) AppleTodayGenreKind.NON_GAME_APP else AppleTodayGenreKind.UNKNOWN
        }

        private fun isEventLikeLabel(label: String): Boolean {
            val upper = label.uppercase(Locale.US)
            return upper.contains("EVENT") ||
                upper.contains("HAPPENING") ||
                upper.contains("AVAILABLE") ||
                upper.contains("UPDATE") ||
                upper.contains("LIMITED") ||
                upper.contains("SEASON") ||
                upper.contains("PREMIERE") ||
                upper.contains("CHALLENGE") ||
                upper.contains("COMPETITION") ||
                upper.contains("NEW FEATURES")
        }

        private fun normalizeStatusLabel(
            raw: String,
            isEvent: Boolean,
            isGameHint: Boolean
        ): String {
            val upper = raw.uppercase(Locale.US).trim()
            return when {
                upper.contains("HAPPENING") || upper.contains("NOW STREAMING") -> "HAPPENING NOW"
                upper.contains("NOW AVAILABLE") || upper == "AVAILABLE" -> "NOW AVAILABLE"
                upper.contains("NEW FEATURES") -> "NEW FEATURES"
                upper.contains("MAJOR UPDATE") || upper.contains("NEW UPDATE") -> "MAJOR UPDATE"
                upper.contains("TRENDING") -> "TRENDING NOW"
                upper.contains("GAME OF THE DAY") -> "GAME OF THE DAY"
                upper.contains("APP OF THE DAY") -> "APP OF THE DAY"
                upper.contains("PREMIERE") -> "NOW AVAILABLE"
                upper.contains("LIMITED") -> "HAPPENING NOW"
                upper.contains("SEASON") -> "NEW SEASON"
                upper.isNotBlank() && upper.length <= 24 -> upper
                isEvent -> "HAPPENING NOW"
                isGameHint -> "GAMES WE LOVE"
                else -> "FEATURED"
            }
        }

        private fun resolveEventStatusLabel(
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
                    val fallback = liveLabel ?: formattedDateTexts.firstOrNull { text ->
                        text.isNotBlank() && !text.equals("EVENT ENDED", ignoreCase = true)
                    }
                    fallback?.uppercase(Locale.US) ?: "HAPPENING NOW"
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

        private fun serializeFeed(feed: AppleTodayFeed): String {
            val root = JsonObject().apply {
                addProperty("schemaVersion", CACHE_SCHEMA_VERSION)
                addProperty("fetchedAtMs", feed.fetchedAtMs)
                add("cards", JsonArray().apply {
                    for (card in feed.cards) {
                        add(JsonObject().apply {
                            addProperty("statusLabel", card.statusLabel)
                            addProperty("eyebrow", card.eyebrow)
                            addProperty("headline", card.headline)
                            addProperty("subtitle", card.subtitle)
                            addProperty("appName", card.appName)
                            addProperty("developerName", card.developerName)
                            addProperty("iosBundleId", card.iosBundleId)
                            addProperty("artworkUrl", card.artworkUrl)
                            if (card.artworkBgColorArgb != null) addProperty("artworkBgColorArgb", card.artworkBgColorArgb)
                            addProperty("isEvent", card.isEvent)
                            addProperty("isGameHint", card.isGameHint)
                            addProperty("explicitGenreKind", card.explicitGenreKind.name)
                        })
                    }
                })
                add("collectionStories", JsonArray().apply {
                    for (story in feed.collectionStories) {
                        add(JsonObject().apply {
                            addProperty("eyebrow", story.eyebrow)
                            addProperty("headline", story.headline)
                            addProperty("subtitle", story.subtitle)
                            addProperty("artworkUrl", story.artworkUrl)
                            if (story.artworkBgColorArgb != null) addProperty("artworkBgColorArgb", story.artworkBgColorArgb)
                            addProperty("isLockupListOverlay", story.isLockupListOverlay)
                            add("lockups", JsonArray().apply {
                                for (lk in story.lockups) {
                                    add(JsonObject().apply {
                                        addProperty("appName", lk.appName)
                                        addProperty("developerName", lk.developerName)
                                        addProperty("iosBundleId", lk.iosBundleId)
                                        addProperty("isGameHint", lk.isGameHint)
                                        addProperty("explicitGenreKind", lk.explicitGenreKind.name)
                                    })
                                }
                            })
                        })
                    }
                })
            }
            return NetworkModule.gson.toJson(root)
        }

        private fun deserializeFeed(raw: String): AppleTodayFeed? {
            val root = runCatching { JsonParser.parseString(raw) }.getOrNull()?.asObjOrNull() ?: return null
            val schemaVersion = root.longOrNull("schemaVersion")?.toInt() ?: 1
            if (schemaVersion != CACHE_SCHEMA_VERSION) return null
            val fetchedAtMs = root.longOrNull("fetchedAtMs") ?: 0L
            val cards = root.array("cards")?.mapNotNull { elem ->
                val obj = elem.asObjOrNull() ?: return@mapNotNull null
                val artworkUrl = obj.str("artworkUrl")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val appName = StoreTextSanitizer.sanitizeSingleLine(
                    obj.str("appName")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                ).takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val headline = StoreTextSanitizer.sanitizeSingleLine(
                    obj.str("headline")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                ).takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val genreKind = obj.str("explicitGenreKind")
                    ?.let { runCatching { AppleTodayGenreKind.valueOf(it) }.getOrNull() }
                    ?: AppleTodayGenreKind.UNKNOWN
                AppleTodayCardItem(
                    statusLabel = StoreTextSanitizer.sanitizeSingleLine(obj.str("statusLabel").orEmpty()),
                    eyebrow = StoreTextSanitizer.sanitizeSingleLine(obj.str("eyebrow").orEmpty()),
                    headline = headline,
                    subtitle = StoreTextSanitizer.sanitizeSingleLine(obj.str("subtitle").orEmpty()),
                    appName = appName,
                    developerName = StoreTextSanitizer.sanitizeSingleLine(obj.str("developerName").orEmpty()),
                    iosBundleId = obj.str("iosBundleId").orEmpty(),
                    artworkUrl = artworkUrl,
                    artworkBgColorArgb = obj.longOrNull("artworkBgColorArgb"),
                    isEvent = obj.boolOrNull("isEvent") ?: false,
                    isGameHint = obj.boolOrNull("isGameHint") ?: false,
                    explicitGenreKind = genreKind
                )
            }.orEmpty()
            val stories = root.array("collectionStories")?.mapNotNull { elem ->
                val obj = elem.asObjOrNull() ?: return@mapNotNull null
                val artworkUrl = obj.str("artworkUrl")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val headline = StoreTextSanitizer.sanitizeSingleLine(
                    obj.str("headline")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                ).takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val lockups = obj.array("lockups")?.mapNotNull { lkEl ->
                    val lkObj = lkEl.asObjOrNull() ?: return@mapNotNull null
                    val appName = StoreTextSanitizer.sanitizeSingleLine(
                        lkObj.str("appName")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    ).takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    val genreKind = lkObj.str("explicitGenreKind")
                        ?.let { runCatching { AppleTodayGenreKind.valueOf(it) }.getOrNull() }
                        ?: AppleTodayGenreKind.UNKNOWN
                    AppleTodayStoryLockup(
                        appName = appName,
                        developerName = StoreTextSanitizer.sanitizeSingleLine(lkObj.str("developerName").orEmpty()),
                        iosBundleId = lkObj.str("iosBundleId").orEmpty(),
                        isGameHint = lkObj.boolOrNull("isGameHint") ?: false,
                        explicitGenreKind = genreKind
                    )
                }.orEmpty()
                AppleTodayCollectionStory(
                    eyebrow = StoreTextSanitizer.sanitizeSingleLine(obj.str("eyebrow").orEmpty()),
                    headline = headline,
                    subtitle = StoreTextSanitizer.sanitizeSingleLine(obj.str("subtitle").orEmpty()),
                    artworkUrl = artworkUrl,
                    artworkBgColorArgb = obj.longOrNull("artworkBgColorArgb"),
                    lockups = lockups,
                    isLockupListOverlay = obj.boolOrNull("isLockupListOverlay") ?: false
                )
            }.orEmpty()
            return AppleTodayFeed(cards = cards, collectionStories = stories, fetchedAtMs = fetchedAtMs)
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

        private fun JsonObject.boolOrNull(key: String): Boolean? {
            val el = get(key) ?: return null
            return if (el.isJsonPrimitive && el.asJsonPrimitive.isBoolean) {
                runCatching { el.asBoolean }.getOrNull()
            } else null
        }
    }
}

/**
 * Unified Android cross-matcher for the `Today` tab supporting BOTH non-game Apps
 * ([CrossMatchResolver.isVerifiedAndroidMatchOrBrand]) and Games
 * ([GameCrossMatchResolver.isVerifiedAndroidGameMatch]).
 *
 * Results (including [PlayAppSummary] metadata and `__MISS__` sentinels) are cached on
 * disk for 7 days (`apple_today_crossmatch_v1.json`) for instant 0ms resolution, while
 * uncached items execute concurrently with `Semaphore(6)` and a 4s per-item timeout.
 */
class TodayCrossMatchResolver internal constructor(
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
    private val iconUrlByPkg = ConcurrentHashMap<String, String>()

    @Volatile
    private var cacheLoaded = false

    @Volatile
    private var loadedLocaleContext: String = ""

    private fun currentLocaleContext(): String =
        "${RegionManager.effectiveCountryCode()}:${AppLanguageManager.effectiveLanguageKey()}"

    private fun withNormalizedIcon(app: AppInfo): AppInfo {
        val raw = app.iconUrl?.trim().orEmpty()
        if (raw.isNotEmpty()) {
            val normalized = upgradePlayImageUrl(raw, 256)
            iconUrlByPkg[app.packageName] = normalized
            return if (normalized != app.iconUrl) app.copy(iconUrl = normalized) else app
        }
        val cachedIcon = iconUrlByPkg[app.packageName]
        return if (!cachedIcon.isNullOrBlank()) app.copy(iconUrl = cachedIcon) else app
    }

    suspend fun resolveAll(
        feed: AppleTodayFeed,
        existingPool: List<AppInfo>,
        searchPlay: suspend (String) -> List<AppInfo>,
        lookupPackage: suspend (String) -> AppInfo?,
        maxCards: Int = 36,
        maxStories: Int = 4
    ): MatchedTodayEditorial = withContext(Dispatchers.IO) {
        if (feed.cards.isEmpty() && feed.collectionStories.isEmpty()) {
            return@withContext MatchedTodayEditorial()
        }

        ensureCacheLoaded()

        val eligiblePool = existingPool
            .asSequence()
            .filter { isGameOnly(it) || isNonGameAppEligible(it) }
            .distinctBy { it.packageName }
            .map(::withNormalizedIcon)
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
        ): AppInfo {
            val normalizedApp = withNormalizedIcon(app)
            val summary = PlayAppSummary.fromAppInfo(normalizedApp).copy(isGame = isGameOnly(normalizedApp))
            val entry = CacheEntry(normalizedApp.packageName, timestampMs, summary)
            memoryCache[cacheKey] = entry
            if (titleKey.isNotEmpty()) {
                memoryCache[titleKey] = entry
            }
            cacheMutated.set(true)
            return normalizedApp
        }

        suspend fun resolveItem(
            appName: String,
            developerName: String,
            iosBundleId: String,
            isGameHint: Boolean,
            genreKind: AppleTodayGenreKind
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
                findBestTodayMatch(appName, developerName, iosBundleId, isGameHint, genreKind, eligiblePool)?.let { poolMatch ->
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
                        ?.takeIf { isVerifiedTodayCandidate(appName, developerName, iosBundleId, isGameHint, genreKind, it) }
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
                        ?.takeIf { isVerifiedTodayCandidate(appName, developerName, iosBundleId, isGameHint, genreKind, it) }
                        ?.let { fromDiskSummary ->
                            newDeferred.complete(fromDiskSummary)
                            return fromDiskSummary
                        }

                    val lookedUp = netSemaphore.withPermit {
                        withTimeoutOrNull(PER_ITEM_TIMEOUT_MS) {
                            runCatching { lookupPackage(cached.packageName) }.getOrNull()
                        }
                    }
                    if (lookedUp != null && isVerifiedTodayCandidate(appName, developerName, iosBundleId, isGameHint, genreKind, lookedUp)) {
                        val saved = putVerifiedCacheEntry(cacheKey, titleKey, lookedUp, nowMs())
                        newDeferred.complete(saved)
                        return saved
                    }
                    if (lookedUp == null) {
                        newDeferred.complete(null)
                        return null
                    }
                }

                // 3. Parallel bounded live Google Play lookup (direct bundleId probe + normalized title queries)
                val queries = buildSearchQueries(appName, developerName)
                var resolved: AppInfo? = null
                var anyNetworkSuccess = false

                netSemaphore.withPermit {
                    withTimeoutOrNull(PER_ITEM_TIMEOUT_MS) {
                        if (iosBundleId.contains('.')) {
                            val directRes = runCatching { lookupPackage(iosBundleId) }
                            if (directRes.isSuccess) anyNetworkSuccess = true
                            val directApp = directRes.getOrNull()
                            if (directApp != null &&
                                isVerifiedTodayCandidate(appName, developerName, iosBundleId, isGameHint, genreKind, directApp)
                            ) {
                                resolved = directApp
                                return@withTimeoutOrNull
                            }
                        }

                        for (query in queries) {
                            val searchRes = runCatching { searchPlay(query) }
                            if (searchRes.isSuccess) anyNetworkSuccess = true
                            val candidates = searchRes.getOrDefault(emptyList())
                            if (candidates.isEmpty()) continue

                            val direct = findBestTodayMatch(
                                appleTitle = appName,
                                appleDeveloper = developerName,
                                iosBundleId = iosBundleId,
                                isGameHint = isGameHint,
                                genreKind = genreKind,
                                candidates = candidates
                            )
                            if (direct != null) {
                                val normalizedDirect = withNormalizedIcon(direct)
                                resolved = if (!normalizedDirect.iconUrl.isNullOrBlank() && normalizedDirect.category.isNotBlank()) {
                                    normalizedDirect
                                } else {
                                    enrichIfIncomplete(
                                        candidate = normalizedDirect,
                                        appleTitle = appName,
                                        appleDeveloper = developerName,
                                        iosBundleId = iosBundleId,
                                        isGameHint = isGameHint,
                                        genreKind = genreKind,
                                        lookupPackage = lookupPackage
                                    ) ?: normalizedDirect
                                }
                                break
                            }

                            val probed = probeIncompleteCandidates(
                                candidates = candidates,
                                appleTitle = appName,
                                appleDeveloper = developerName,
                                iosBundleId = iosBundleId,
                                isGameHint = isGameHint,
                                genreKind = genreKind,
                                lookupPackage = lookupPackage
                            )
                            if (probed != null) {
                                resolved = withNormalizedIcon(probed)
                                break
                            }
                        }
                    }
                }

                val finishedAtMs = nowMs()
                val matched = resolved?.let(::withNormalizedIcon)
                if (matched != null) {
                    putVerifiedCacheEntry(cacheKey, titleKey, matched, finishedAtMs)
                } else if (anyNetworkSuccess) {
                    memoryCache[cacheKey] = CacheEntry(MISS_SENTINEL, finishedAtMs, null)
                    cacheMutated.set(true)
                }

                newDeferred.complete(matched)
                return matched
            } catch (ce: CancellationException) {
                newDeferred.complete(null)
                throw ce
            } catch (_: Throwable) {
                newDeferred.complete(null)
                return null
            }
        }

        val cardTarget = maxCards.coerceAtLeast(0)
        val completedCards = ConcurrentHashMap<Int, MatchedTodayCard>()
        val storiesToResolve = feed.collectionStories.take(maxStories.coerceAtLeast(0))
        val completedStoryApps = ConcurrentHashMap<Int, List<AppInfo>>()

        // Bound overall batch resolution so slow tail queries never block or discard early matches.
        // Prioritize primary editorial cards before multi-app collection stories so Today icons & cards never queue behind 40 story lockups.
        withTimeoutOrNull(BATCH_RESOLVE_TIMEOUT_MS) {
            if (cardTarget > 0) {
                coroutineScope {
                    feed.cards.mapIndexed { idx, card ->
                        async(Dispatchers.IO) {
                            resolveItem(
                                appName = card.appName,
                                developerName = card.developerName,
                                iosBundleId = card.iosBundleId,
                                isGameHint = card.isGameHint,
                                genreKind = card.explicitGenreKind
                            )?.let { playApp ->
                                completedCards[idx] = MatchedTodayCard(card, playApp)
                            }
                        }
                    }.awaitAll()
                }
            }

            if (storiesToResolve.isNotEmpty()) {
                coroutineScope {
                    storiesToResolve.mapIndexed { storyIdx, story ->
                        async(Dispatchers.IO) {
                            if (story.lockups.size < 2) return@async
                            if (AppleCopySanitizer.isAppleHardwareOrArcadeExclusive(
                                    texts = arrayOf(story.eyebrow, story.headline, story.subtitle)
                                ) || AppleCopySanitizer.isKnownIosOrConsoleExclusiveTitle(
                                    story.eyebrow, story.headline, story.subtitle, story.artworkUrl
                                )
                            ) {
                                return@async
                            }
                            val leadLockup = story.lockups.first()
                            if (AppleCopySanitizer.isAppleHardwareOrArcadeExclusive(
                                    texts = arrayOf(leadLockup.appName, leadLockup.developerName)
                                ) || AppleCopySanitizer.isKnownIosOrConsoleExclusiveTitle(
                                    isGameHint = leadLockup.isGameHint,
                                    leadLockup.appName
                                )
                            ) {
                                return@async
                            }
                            val resolvedByIndex = story.lockups.take(10).map { lk ->
                                async(Dispatchers.IO) {
                                    resolveItem(
                                        appName = lk.appName,
                                        developerName = lk.developerName,
                                        iosBundleId = lk.iosBundleId,
                                        isGameHint = lk.isGameHint,
                                        genreKind = lk.explicitGenreKind
                                    )
                                }
                            }.awaitAll()
                            // If the lead/cover-subject game is not verified on Google Play, omit the whole story.
                            if (resolvedByIndex.firstOrNull() == null) return@async
                            val verifiedApps = resolvedByIndex.filterNotNull().distinctBy { it.packageName }
                            if (verifiedApps.size < 2) return@async
                            completedStoryApps[storyIdx] = verifiedApps
                        }
                    }.awaitAll()
                }
            }
        }

        val matchedCards = ArrayList<MatchedTodayCard>(cardTarget.coerceAtMost(feed.cards.size))
        val seenPkgs = HashSet<String>()
        for (idx in feed.cards.indices) {
            val match = completedCards[idx] ?: continue
            if (matchedCards.size >= cardTarget) break
            if (seenPkgs.add(match.playApp.packageName)) {
                matchedCards += match
            }
        }

        val matchedStories = storiesToResolve.mapIndexedNotNull { storyIdx, story ->
            val verifiedApps = completedStoryApps[storyIdx]
            if (verifiedApps == null || verifiedApps.size < 2) {
                null
            } else {
                MatchedTodayCollectionStory(
                    story = story,
                    matchedApps = verifiedApps
                )
            }
        }

        if (cacheMutated.get()) {
            persistCache()
        }

        runCatching {
            Log.d(
                TAG,
                "Matched Apple Today: ${matchedCards.size}/${feed.cards.size} cards, " +
                    "${matchedStories.size} stories"
            )
        }

        MatchedTodayEditorial(
            cards = matchedCards,
            collectionStories = matchedStories
        )
    }

    fun invalidateCache() {
        memoryCache.clear()
        iconUrlByPkg.clear()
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
        isGameHint: Boolean,
        genreKind: AppleTodayGenreKind,
        lookupPackage: suspend (String) -> AppInfo?
    ): AppInfo? {
        if (!candidate.iconUrl.isNullOrBlank() &&
            candidate.category.isNotBlank() &&
            candidate.developer.isNotBlank()
        ) {
            return candidate
        }
        val enriched = runCatching { lookupPackage(candidate.packageName) }.getOrNull() ?: return candidate
        return if (isVerifiedTodayCandidate(appleTitle, appleDeveloper, iosBundleId, isGameHint, genreKind, enriched)) {
            withNormalizedIcon(enriched)
        } else {
            null
        }
    }

    private suspend fun probeIncompleteCandidates(
        candidates: List<AppInfo>,
        appleTitle: String,
        appleDeveloper: String,
        iosBundleId: String,
        isGameHint: Boolean,
        genreKind: AppleTodayGenreKind,
        lookupPackage: suspend (String) -> AppInfo?
    ): AppInfo? {
        val incomplete = candidates
            .asSequence()
            .filter { c ->
                (isGameOnly(c) || isNonGameAppEligible(c)) &&
                    (c.developer.isBlank() || (c.downloadCount == 0L && c.ratingCount == 0L && c.chartRank !in 1..40))
            }
            .take(2)
            .toList()
        if (incomplete.isEmpty()) return null

        val enrichedList = coroutineScope {
            incomplete.map { c ->
                async { runCatching { lookupPackage(c.packageName) }.getOrNull() }
            }.awaitAll().filterNotNull()
        }
        return findBestTodayMatch(appleTitle, appleDeveloper, iosBundleId, isGameHint, genreKind, enrichedList)
    }

    private suspend fun ensureCacheLoaded() {
        val targetCtx = currentLocaleContext()
        if (cacheLoaded && loadedLocaleContext.equals(targetCtx, ignoreCase = true)) return
        cacheMutex.withLock {
            if (cacheLoaded && loadedLocaleContext.equals(targetCtx, ignoreCase = true)) return
            if (loadedLocaleContext.isNotEmpty() && !loadedLocaleContext.equals(targetCtx, ignoreCase = true)) {
                memoryCache.clear()
                iconUrlByPkg.clear()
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
                    val storedSchema = root.get(META_SCHEMA_KEY)
                        ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }
                        ?.let { runCatching { it.asInt }.getOrNull() }
                        ?: 1
                    if (storedSchema != CACHE_SCHEMA_VERSION || !storedCtx.equals(targetCtx, ignoreCase = true)) {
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
                                if (summary != null && summary.iconUrl.isNotBlank()) {
                                    iconUrlByPkg[summary.packageName] = upgradePlayImageUrl(summary.iconUrl, 256)
                                }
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
                obj.addProperty(META_SCHEMA_KEY, CACHE_SCHEMA_VERSION)
                obj.addProperty(META_LOCALE_KEY, ctx)
                for ((key, entry) in memoryCache.entries) {
                    if (!isCacheFresh(entry.cachedAtMs, currentMs)) continue
                    obj.add(key, JsonObject().apply {
                        addProperty("packageName", entry.packageName)
                        addProperty("cachedAtMs", entry.cachedAtMs)
                        entry.summary?.let { s -> add("summary", s.toJson()) }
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
        private const val TAG = "AppleTodayEditorial"
        private const val META_SCHEMA_KEY = "__schemaVersion"
        private const val CACHE_SCHEMA_VERSION = 2
        private const val META_LOCALE_KEY = "__localeContext"
        private const val CACHE_FILE_NAME = "apple_today_crossmatch_v1.json"
        const val CACHE_TTL_MS = 7L * 24L * 60L * 60L * 1000L
        const val MISS_SENTINEL = "__MISS__"
        private const val MAX_CONCURRENT_SEARCHES = 6
        private const val PER_ITEM_TIMEOUT_MS = 4_000L
        private const val BATCH_RESOLVE_TIMEOUT_MS = 8_500L

        private val REJECTED_CLONE_PHRASES = listOf(
            "guide for",
            "tips for",
            "wiki",
            "walkthrough",
            "cheats",
            "wallpaper",
            "wallpapers",
            "mod for",
            "mods for",
            "assistant for",
            "companion for",
            "companion",
            "tracker for",
            "helper for",
            "guide",
            "tips",
            "handbook",
            "tutorial",
            "unofficial",
            "fan made",
            "fan-made",
            "prank"
        )

        private val REJECTED_CLONE_REGEXES = REJECTED_CLONE_PHRASES.map { phrase ->
            phrase to Regex("""\b${Regex.escape(phrase)}\b""", RegexOption.IGNORE_CASE)
        }

        private fun isRejectedThirdPartyCloneOrCompanion(
            appleTitle: String,
            candidateName: String
        ): Boolean {
            val cleanApple = appleTitle.replace('\u00A0', ' ').replace('’', '\'')
            val cleanCandidate = candidateName.replace('\u00A0', ' ').replace('’', '\'')
            if (cleanCandidate.isBlank()) return true
            for ((_, regex) in REJECTED_CLONE_REGEXES) {
                if (regex.containsMatchIn(cleanCandidate) && !regex.containsMatchIn(cleanApple)) {
                    return true
                }
            }
            return false
        }

        fun isVerifiedTodayCandidate(
            appleTitle: String,
            appleDeveloper: String,
            iosBundleId: String,
            isGameHint: Boolean,
            genreKind: AppleTodayGenreKind,
            candidate: AppInfo
        ): Boolean {
            if (AppleCopySanitizer.isKnownIosOrConsoleExclusiveTitle(isGameHint = isGameHint, appleTitle)) {
                return false
            }
            if (isRejectedThirdPartyCloneOrCompanion(appleTitle, candidate.name)) {
                return false
            }
            val candidateIsGame = isGameOnly(candidate)
            return when {
                candidateIsGame -> {
                    if (genreKind == AppleTodayGenreKind.NON_GAME_APP && !isGameHint) {
                        false
                    } else {
                        GameCrossMatchResolver.isVerifiedAndroidGameMatch(
                            appleTitle = appleTitle,
                            appleDeveloper = appleDeveloper,
                            iosBundleId = iosBundleId,
                            candidate = candidate
                        )
                    }
                }
                isNonGameAppEligible(candidate) -> {
                    if (genreKind == AppleTodayGenreKind.GAME) {
                        false
                    } else {
                        CrossMatchResolver.isVerifiedAndroidMatchOrBrand(
                            appleTitle = appleTitle,
                            appleDeveloper = appleDeveloper,
                            iosBundleId = iosBundleId,
                            candidate = candidate
                        )
                    }
                }
                else -> false
            }
        }

        fun findBestTodayMatch(
            appleTitle: String,
            appleDeveloper: String,
            iosBundleId: String,
            isGameHint: Boolean,
            genreKind: AppleTodayGenreKind,
            candidates: List<AppInfo>
        ): AppInfo? {
            if (candidates.isEmpty()) return null
            val verified = candidates.filter {
                isVerifiedTodayCandidate(appleTitle, appleDeveloper, iosBundleId, isGameHint, genreKind, it)
            }
            if (verified.isEmpty()) return null

            val gamePool = verified.filter { isGameOnly(it) }
            val appPool = verified.filterNot { isGameOnly(it) }

            return when {
                genreKind == AppleTodayGenreKind.GAME || (isGameHint && gamePool.isNotEmpty()) ->
                    GameCrossMatchResolver.findBestMatch(appleTitle, appleDeveloper, iosBundleId, gamePool)
                        ?: CrossMatchResolver.findBestMatch(appleTitle, appleDeveloper, iosBundleId, appPool)
                genreKind == AppleTodayGenreKind.NON_GAME_APP ->
                    CrossMatchResolver.findBestMatch(appleTitle, appleDeveloper, iosBundleId, appPool)
                else -> {
                    val bestApp = CrossMatchResolver.findBestMatch(appleTitle, appleDeveloper, iosBundleId, appPool)
                    val bestGame = GameCrossMatchResolver.findBestMatch(appleTitle, appleDeveloper, iosBundleId, gamePool)
                    when {
                        bestApp != null && bestGame != null ->
                            if (showcasePopularityScore(bestGame) > showcasePopularityScore(bestApp)) bestGame else bestApp
                        bestApp != null -> bestApp
                        else -> bestGame
                    }
                }
            }
        }

        private fun buildSearchQueries(
            appName: String,
            developerName: String
        ): List<String> {
            val shortTitle = cleanDisplayName(appName).ifBlank { appName.trim() }
            val queries = ArrayList<String>(4)
            if (shortTitle.isNotBlank()) queries += shortTitle
            val fullClean = appName.replace('\u00A0', ' ').trim()
            if (fullClean.isNotBlank() && !fullClean.equals(shortTitle, ignoreCase = true)) {
                queries += fullClean
            }
            val devBrand = extractDisplayDevBrand(developerName)
            if (devBrand != null && devBrand.length >= 3 && shortTitle.isNotBlank()) {
                if (!shortTitle.lowercase(Locale.US).contains(devBrand.lowercase(Locale.US))) {
                    queries += "$devBrand $shortTitle"
                }
            }
            return queries.distinct().take(3)
        }

        private fun extractDisplayDevBrand(developerName: String): String? {
            val normSet = CrossMatchResolver.normalizeDeveloperTokens(developerName) +
                GameCrossMatchResolver.normalizeDeveloperTokens(developerName)
            val firstNorm = normSet.firstOrNull() ?: return null
            val rawTokens = developerName
                .replace('\u00A0', ' ')
                .split(Regex("[^A-Za-z0-9+']+"))
                .filter { it.isNotBlank() }
            return rawTokens.firstOrNull { it.lowercase(Locale.US) == firstNorm } ?: firstNorm
        }

        private fun normalizeTitleKey(appName: String): String {
            val normTitle = CrossMatchResolver.normalizeTitle(appName)
            return if (normTitle.isNotEmpty()) "title:$normTitle" else ""
        }

        private fun buildCacheKey(appName: String, developerName: String): String {
            val normTitle = CrossMatchResolver.normalizeTitle(appName)
            val devTokens = (CrossMatchResolver.normalizeDeveloperTokens(developerName) +
                GameCrossMatchResolver.normalizeDeveloperTokens(developerName))
            val normDev = devTokens
                .sorted()
                .joinToString(" ")
                .ifBlank { developerName.replace('\u00A0', ' ').trim().lowercase(Locale.US) }
            return "$normTitle|$normDev"
        }
    }
}
