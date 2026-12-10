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
import com.ios27.appstore.data.settings.StoreRegionMode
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

enum class AppleTodayCardKind {
    SINGLE_ARTWORK,
    MULTI_APP_LIST,
    ICON_RIVER_CHART,
    EDITORIAL_MULTI_APP_HERO,
    STREAMING_POSTER_RIVER
}

data class AppleTodayShelfCardRaw(
    val kind: AppleTodayCardKind,
    val style: String = "dark",
    val heading: String = "",
    val title: String = "",
    val subtitle: String = "",
    val eventStatusBadge: String = "",
    val artworkUrl: String = "",
    val artworkBgColorArgb: Long? = null,
    val videoUrl: String? = null,
    val isDayPick: Boolean = false,
    val posterArtworks: List<String> = emptyList(),
    val storyPageUrl: String? = null,
    val lockups: List<AppleTodayStoryLockup> = emptyList()
)

data class AppleTodayShelfRaw(
    val shelfIndex: Int,
    val title: String = "",
    val subtitle: String = "",
    val cards: List<AppleTodayShelfCardRaw> = emptyList()
)

data class MatchedTodayShelfCard(
    val raw: AppleTodayShelfCardRaw,
    val app: AppInfo? = null,
    val apps: List<AppInfo> = emptyList()
)

data class MatchedTodayShelf(
    val shelfIndex: Int,
    val title: String,
    val subtitle: String,
    val cards: List<MatchedTodayShelfCard>
)

sealed interface TodayStoryBlock {
    data class ParagraphBlock(
        val text: String,
        val isHeading: Boolean = false,
        val isSubheading: Boolean = false
    ) : TodayStoryBlock

    data class ArtworkBlock(
        val imageUrl: String,
        val aspectRatio: Float = 16f / 9f,
        val caption: String = ""
    ) : TodayStoryBlock

    data class DecorativeDividerBlock(
        val imageUrl: String,
        val aspectRatio: Float = 6f
    ) : TodayStoryBlock

    data class VideoBlock(
        val videoUrl: String,
        val previewImageUrl: String,
        val aspectRatio: Float = 16f / 9f,
        val caption: String = ""
    ) : TodayStoryBlock

    data class GalleryRowBlock(
        val imageUrls: List<String> = emptyList()
    ) : TodayStoryBlock

    data class QuoteBlock(
        val text: String,
        val attribution: String = ""
    ) : TodayStoryBlock

    data class AppLockupBlock(
        val rawLockups: List<AppleTodayStoryLockup> = emptyList(),
        val apps: List<AppInfo> = emptyList()
    ) : TodayStoryBlock

    data object DividerBlock : TodayStoryBlock
}

data class TodayStoryDetail(
    val pageUrl: String,
    val heroArtworkUrl: String? = null,
    val heroAspectRatio: Float? = null,
    val blocks: List<TodayStoryBlock> = emptyList()
)

data class AppleTodayFeed(
    val cards: List<AppleTodayCardItem> = emptyList(),
    val collectionStories: List<AppleTodayCollectionStory> = emptyList(),
    val shelves: List<AppleTodayShelfRaw> = emptyList(),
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
        """(\b(mac\s*os|macbook|imac|mac\s+studio|mac\s+mini|mac\s+pro|on\s+(?:the\s+|your\s+)?mac|for\s+(?:the\s+|your\s+)?mac|mac\s+app|mac\s+game|exclusively\s+on\s+mac|jeu\s+mac|app\s+mac|mac-spiel|mac-app|juego\s+para\s+mac|игра\s+для\s+mac)\b|على\s+(?:جهاز\s+)?mac|لجهاز\s+mac|تطبيقات\s+mac|ألعاب\s+mac)""",
        RegexOption.IGNORE_CASE
    )
    private val EXCLUSIVE_TV_REGEX = Regex(
        """(\b(apple\s+tv|tv\s*os)\b|على\s+apple\s+tv)""",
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
        if (EXCLUSIVE_TV_REGEX.containsMatchIn(combined)) return true
        if (EXCLUSIVE_APPLE_ONLY_REGEX.containsMatchIn(combined)) return true
        val hasArcadeGenre = genres.any { it.contains("arcade", ignoreCase = true) && it.contains("apple", ignoreCase = true) }
        return hasArcadeGenre
    }

    fun containsForbiddenAppleCopy(text: String): Boolean =
        text.isNotBlank() && FORBIDDEN_APPLE_COPY_REGEX.containsMatchIn(text)

    private val ARABIC_STRUCTURAL_TODAY_COPY: Map<String, String> = mapOf(
        "the biggest apps and games" to "أكبر التطبيقات والألعاب",
        "the year's biggest apps and games" to "أبرز تطبيقات وألعاب العام",
        "today's in-app events" to "أهم فعاليات اليوم",
        "today's biggest events" to "أبرز فعاليات اليوم",
        "today's highlights" to "أبرز محطات اليوم",
        "indie games we love" to "ألعاب مستقلة نحبها",
        "editors' favorites" to "مفضّلات المحررين",
        "editors' favourites" to "مفضّلات المحررين",
        "store editors' favorites" to "مفضّلات المحررين",
        "store editors' favourites" to "مفضّلات المحررين",
        "hot this week" to "الرائج هذا الأسبوع",
        "what everyone's watching" to "ما يشاهده الجميع",
        "the best of 2026" to "الأفضل في 2026",
        "make the most of ai" to "استفد إلى أقصى حد من الذكاء الاصطناعي",
        "level up your socials" to "ارتقِ بحساباتك الاجتماعية",
        "essential games" to "ألعاب أساسية",
        "popular apps" to "تطبيقات شائعة",
        "must-play games" to "ألعاب لا تفوّت",
        "top apps this week" to "أبرز تطبيقات هذا الأسبوع",
        "game of the day" to "لعبة\nاليوم",
        "app of the day" to "تطبيق\nاليوم",
        "charts" to "القوائم",
        "try now" to "جرّب الآن",
        "what to watch" to "ماذا تشاهد",
        "limited time" to "لفترة محدودة",
        "let's play" to "هيا نلعب",
        "indie gems" to "جواهر مستقلة",
        "incredible indie" to "لعبة مستقلة رائعة",
        "store awards" to "جوائز المتجر",
        "awards" to "جوائز",
        "our favorites" to "مفضّلاتنا",
        "our favourites" to "مفضّلاتنا",
        "now trending" to "رائج الآن",
        "from the editors" to "من المحررين",
        "games we love" to "ألعاب نحبها",
        "happening now" to "يحدث الآن",
        "now available" to "متوفر الآن",
        "coming soon" to "قريباً",
        "major update" to "تحديث رئيسي",
        "live event" to "حدث مباشر",
        "special event" to "حدث خاص",
        "limited-time event" to "لفترة محدودة",
        "new season" to "موسم جديد",
        "world premiere" to "عرض أول عالمي",
        "premiere" to "عرض أول",
        "catch what's trending" to "اكتشف الرائج الآن",
        "new games we love" to "ألعاب جديدة نحبها",
        "new apps we love" to "تطبيقات جديدة نحبها",
        "play together" to "العبوا معاً",
        "المفضلة لمحرري store" to "مفضّلات المحررين",
        "المفضلة لمحرري app store" to "مفضّلات المحررين"
    )

    private val AR_BEST_OF_YEAR_REGEX = Regex("""^the\s+best\s+of\s+(\d{4})$""", RegexOption.IGNORE_CASE)
    private val AR_TOP_GAMES_YEAR_REGEX = Regex("""^get\s+.*top\s+games\s+of\s+(\d{4})$""", RegexOption.IGNORE_CASE)
    private val AR_TOP_APPS_YEAR_REGEX = Regex("""^get\s+.*top\s+apps\s+of\s+(\d{4})$""", RegexOption.IGNORE_CASE)

    fun localizeTodayStructuralCopyIfArabic(text: String): String {
        if (text.isBlank()) return text
        val isArabic = AppLanguageManager.effectiveLocale().language.equals("ar", ignoreCase = true)
        if (!isArabic) return text
        val normalizedKey = text
            .replace('\u00A0', ' ')
            .replace('’', '\'')
            .replace("\n", " ")
            .replace(WHITESPACE_REGEX, " ")
            .trim()
            .lowercase(Locale.US)
        ARABIC_STRUCTURAL_TODAY_COPY[normalizedKey]?.let { return it }
        AR_BEST_OF_YEAR_REGEX.matchEntire(normalizedKey)?.let { m ->
            return "الأفضل في ${m.groupValues[1]}"
        }
        AR_TOP_GAMES_YEAR_REGEX.matchEntire(normalizedKey)?.let { m ->
            return "أبرز ألعاب ${m.groupValues[1]}"
        }
        AR_TOP_APPS_YEAR_REGEX.matchEntire(normalizedKey)?.let { m ->
            return "أبرز تطبيقات ${m.groupValues[1]}"
        }
        return text
            .replace(Regex("""\bالمفضلة لمحرري\s+(?:App\s+)?Store\b""", RegexOption.IGNORE_CASE), "مفضّلات المحررين")
            .replace(Regex("""\s*\bApp\s+Store\b\s*""", RegexOption.IGNORE_CASE), " ")
            .replace(WHITESPACE_REGEX, " ")
            .trim()
    }

    /**
     * Cleanly sanitizes Apple Today shelf headers, headings, titles, and subtitles
     * into natural Android-friendly phrasing without leaving awkward hardware copy.
     */
    fun sanitizeTodayShelfCopy(raw: String): String {
        val trimmed = StoreTextSanitizer.sanitizeSingleLine(raw)
            .replace('\u00A0', ' ')
            .replace(WHITESPACE_REGEX, " ")
            .trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.equals("NOW ON IPAD", ignoreCase = true) ||
            trimmed.equals("ONLY ON IPAD", ignoreCase = true)
        ) {
            return localizeTodayStructuralCopyIfArabic("FEATURED")
        }
        val out = trimmed
            .replace(Regex("""جرّب\s+تطبيقات\s+iPhone\s+الشهيرة\s+هذه""", RegexOption.IGNORE_CASE), "جرّب هذه التطبيقات الشهيرة")
            .replace(Regex("""جرّب\s+تطبيقات\s+الشهيرة\s+هذه""", RegexOption.IGNORE_CASE), "جرّب هذه التطبيقات الشهيرة")
            .replace(Regex("""\bEssential\s+iPhone\s+Games\b""", RegexOption.IGNORE_CASE), "Essential Games")
            .replace(Regex("""\bPopular\s+iPhone\s+Apps\b""", RegexOption.IGNORE_CASE), "Popular Apps")
            .replace(Regex("""\bCatch\s+what['’]s\s+trending\s+on\s+the\s+App\s+Store\b""", RegexOption.IGNORE_CASE), "Catch what's trending")
            .replace(Regex("""\s*\bon\s+the\s+App\s+Store\b""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*\bin\s+the\s+App\s+Store\b""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\bApp\s+Store\s+Editors['’]\s+Favorites\b""", RegexOption.IGNORE_CASE), "Editors' Favorites")
            .replace(Regex("""\biPhone\s+""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+on\s+iPad\b""", RegexOption.IGNORE_CASE), "")
            .replace(WHITESPACE_REGEX, " ")
            .trim()
        if (out.isEmpty()) return ""
        return localizeTodayStructuralCopyIfArabic(sanitizeAppleCopy(out))
    }

    fun sanitizeAppleCopy(raw: String): String {
        val cleaned = StoreTextSanitizer.sanitizeSingleLine(raw)
            .replace(WHITESPACE_REGEX, " ")
            .trim()
        if (cleaned.isEmpty()) return ""

        val hasNonLatinScript = cleaned.any { ch ->
            ch.isLetter() && ch !in 'A'..'Z' && ch !in 'a'..'z' && ch.code > 0x024F
        }
        val activeLang = AppLanguageManager.effectiveLocale().language.lowercase(Locale.US)
        if (hasNonLatinScript || (activeLang.isNotBlank() && activeLang != "en")) {
            // Never inject literal English "Store" into non-English localized copy.
            val stripped = cleaned
                .replace(Regex("""\bالمفضلة لمحرري\s+(?:App\s+)?Store\b""", RegexOption.IGNORE_CASE), "مفضّلات المحررين")
                .replace(Regex("""\s*\b(?:on|in)\s+the\s+App\s+Store\b""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""\s*\bApp\s+Store\b""", RegexOption.IGNORE_CASE), "")
                .replace(WHITESPACE_REGEX, " ")
                .trim()
            return if (activeLang == "ar") localizeTodayStructuralCopyIfArabic(stripped) else stripped
        }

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

    private val fetchMutex = Mutex()
    private val storyCacheLock = Any()
    private val storyLruCache = object : LinkedHashMap<String, TodayStoryDetail>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, TodayStoryDetail>?): Boolean = size > 15
    }

    @Volatile
    private var memoryCache: AppleTodayFeed? = null

    @Volatile
    private var memoryCacheKey: String = ""

    private fun cacheFileFor(storefront: String, langCode: String): File =
        File(
            cacheDir,
            "apple_editorial_today_v2_${storefront.lowercase(Locale.US)}_${langCode.lowercase(Locale.US)}.json"
        )

    private fun buildTodayUrl(storefront: String, langCode: String): String {
        val base = "https://apps.apple.com/$storefront/iphone/today"
        val cleanLang = langCode.trim().lowercase(Locale.US)
        return if (cleanLang.isNotBlank() && cleanLang != "en" && cleanLang != "en-us") {
            "$base?l=$cleanLang"
        } else {
            base
        }
    }

    private fun acceptLanguageFor(langCode: String): String {
        val clean = langCode.trim().lowercase(Locale.US)
        return when {
            clean.startsWith("ar") -> "ar,en-US;q=0.8"
            clean.isBlank() || clean == "en" || clean == "en-us" -> ACCEPT_LANGUAGE_HEADER
            else -> "$clean,en-US;q=0.8"
        }
    }

    suspend fun fetchFeed(
        forceRefresh: Boolean = false,
        storefrontCode: String = activeStorefrontCode(),
        langCode: String = activeLanguageCode()
    ): AppleTodayFeed = withContext(Dispatchers.IO) {
        fetchMutex.withLock {
            val sf = storefrontCode.trim().lowercase(Locale.US).ifBlank { "us" }
            val lang = langCode.trim().lowercase(Locale.US).ifBlank { "en" }
            val cacheKey = "$sf|$lang"
            val currentMs = nowMs()
            if (!forceRefresh) {
                memoryCache
                    ?.takeIf { memoryCacheKey == cacheKey && it.isPopulated() && isWithinTtl(it.fetchedAtMs, currentMs, CACHE_TTL_MS) }
                    ?.let { return@withLock it }

                readDiskCache(sf, lang)
                    ?.takeIf { it.isPopulated() && isWithinTtl(it.fetchedAtMs, currentMs, CACHE_TTL_MS) }
                    ?.let { disk ->
                        memoryCache = disk
                        memoryCacheKey = cacheKey
                        return@withLock disk
                    }
            }

            // Fetch active regional storefront + language first; fall back to US automatically if regional fails or yields < 4 cards.
            val primaryUrl = buildTodayUrl(sf, lang)
            val orderedFeeds = ArrayList<AppleTodayFeed>(2)
            val primaryFeed = withTimeoutOrNull(PER_STOREFRONT_TIMEOUT_MS) {
                fetchSingleStorefront(primaryUrl, acceptLanguageFor(lang))
            }
            if (primaryFeed != null && primaryFeed.isPopulated()) {
                orderedFeeds += primaryFeed
            }
            val primaryShelfCardCount = orderedFeeds.sumOf { f -> f.shelves.sumOf { it.cards.size } }
            if (primaryShelfCardCount < 4 && sf != "us") {
                val usFeed = withTimeoutOrNull(PER_STOREFRONT_TIMEOUT_MS) {
                    fetchSingleStorefront(buildTodayUrl("us", lang), acceptLanguageFor(lang))
                }
                if (usFeed != null && usFeed.isPopulated()) {
                    orderedFeeds.clear()
                    orderedFeeds += usFeed
                }
            }

            val merged = mergeFeeds(orderedFeeds, fetchedAtMs = nowMs())
            if (merged.isPopulated()) {
                memoryCache = merged
                memoryCacheKey = cacheKey
                writeDiskCacheAtomically(merged, sf, lang)
                runCatching {
                    Log.d(
                        TAG,
                        "Fetched Apple Today ($sf, $lang): ${merged.shelves.size} shelves, ${merged.cards.size} cards"
                    )
                }
                return@withLock merged
            }

            val staleDisk = readDiskCache(sf, lang)
                ?.takeIf { it.isPopulated() && isWithinTtl(it.fetchedAtMs, nowMs(), STALE_FALLBACK_TTL_MS) }
            if (staleDisk != null) {
                memoryCache = staleDisk
                memoryCacheKey = cacheKey
                return@withLock staleDisk
            }

            val staleMemory = memoryCache
                ?.takeIf { memoryCacheKey == cacheKey && it.isPopulated() && isWithinTtl(it.fetchedAtMs, nowMs(), STALE_FALLBACK_TTL_MS) }
            staleMemory ?: AppleTodayFeed()
        }
    }

    suspend fun fetchTodayStoryDetail(
        storyPageUrl: String,
        langCode: String = activeLanguageCode()
    ): TodayStoryDetail? = withContext(Dispatchers.IO) {
        val cleanUrl = storyPageUrl.trim()
        if (!cleanUrl.startsWith("http", ignoreCase = true)) return@withContext null
        val lang = langCode.trim().lowercase(Locale.US).ifBlank { "en" }
        val cacheKey = "$cleanUrl|$lang"
        synchronized(storyCacheLock) {
            storyLruCache[cacheKey]?.let { return@withContext it }
        }
        val requestUrl = if (lang != "en" && lang != "en-us" && !cleanUrl.contains("l=", ignoreCase = true)) {
            if (cleanUrl.contains('?')) "$cleanUrl&l=$lang" else "$cleanUrl?l=$lang"
        } else {
            cleanUrl
        }
        val html = withTimeoutOrNull(PER_STOREFRONT_TIMEOUT_MS) {
            try {
                val request = Request.Builder()
                    .url(requestUrl)
                    .header("User-Agent", DESKTOP_CHROME_USER_AGENT)
                    .header("Accept", ACCEPT_HTML_HEADER)
                    .header("Accept-Language", acceptLanguageFor(lang))
                    .get()
                    .build()
                executeCancellableString(httpClient.newCall(request))
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }
        } ?: return@withContext null

        val parsed = parseStoryDetailHtml(html, cleanUrl) ?: return@withContext null
        synchronized(storyCacheLock) {
            storyLruCache[cacheKey] = parsed
        }
        parsed
    }

    private suspend fun fetchSingleStorefront(
        url: String,
        acceptLanguage: String = ACCEPT_LANGUAGE_HEADER
    ): AppleTodayFeed? = runCatching {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", DESKTOP_CHROME_USER_AGENT)
            .header("Accept", ACCEPT_HTML_HEADER)
            .header("Accept-Language", acceptLanguage)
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
        memoryCacheKey = ""
        runCatching {
            cacheDir.listFiles()?.forEach { file ->
                if (file.name.startsWith("apple_editorial_today_v2") && file.name.endsWith(".json")) {
                    file.delete()
                }
            }
        }
    }

    private fun readDiskCache(
        storefront: String = activeStorefrontCode(),
        langCode: String = activeLanguageCode()
    ): AppleTodayFeed? = runCatching {
        val file = cacheFileFor(storefront, langCode)
        if (!file.exists() || !file.isFile) return null
        val raw = file.readText(Charsets.UTF_8)
        if (raw.isBlank()) return null
        deserializeFeed(raw)
    }.getOrNull()

    private fun writeDiskCacheAtomically(
        feed: AppleTodayFeed,
        storefront: String = activeStorefrontCode(),
        langCode: String = activeLanguageCode()
    ) {
        runCatching {
            cacheDir.mkdirs()
            val target = cacheFileFor(storefront, langCode)
            val tmp = File(cacheDir, "${target.name}.tmp")
            tmp.writeText(serializeFeed(feed), Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }
    }

    private fun AppleTodayFeed.isPopulated(): Boolean =
        shelves.any { it.cards.isNotEmpty() } || cards.isNotEmpty() || collectionStories.isNotEmpty()

    companion object {
        private const val TAG = "AppleTodayEditorial"
        private const val CACHE_FILE_NAME = "apple_editorial_today_v2.json"
        private const val CACHE_SCHEMA_VERSION = 4

        const val US_TODAY_URL = "https://apps.apple.com/us/iphone/today"
        const val GB_TODAY_URL = "https://apps.apple.com/gb/iphone/today"
        const val AU_TODAY_URL = "https://apps.apple.com/au/iphone/today"
        const val CA_TODAY_URL = "https://apps.apple.com/ca/iphone/today"

        fun activeStorefrontCode(): String {
            return if (RegionManager.mode.value == StoreRegionMode.ACCOUNT_REGION) {
                RegionManager.effectiveCountryCode().trim().lowercase(Locale.US).ifBlank { "us" }
            } else {
                "us"
            }
        }

        fun activeLanguageCode(): String {
            val locale = AppLanguageManager.effectiveLocale()
            val lang = locale.language.trim().lowercase(Locale.US)
            return when {
                lang.isBlank() -> "en"
                lang == "zh" -> locale.toLanguageTag().lowercase(Locale.US).ifBlank { "zh-cn" }
                else -> lang
            }
        }

        private val RESILIENT_SERIALIZED_DATA_REGEX = Regex(
            """<script\b[^>]*\bid\s*=\s*["']serialized-server-data["'][^>]*>(.*?)</script>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )

        private fun extractSerializedDataResilient(html: String): String? {
            return AppleEditorialSource.extractSerializedServerDataJson(html)
                ?: RESILIENT_SERIALIZED_DATA_REGEX.find(html)?.groupValues?.getOrNull(1)?.trim()
                    ?.takeIf { it.startsWith("{") || it.startsWith("[") }
        }

        private val RESTRICTION_DISCLAIMER_REGEX = Regex(
            """(some\s+titles\s+may\s+not\s+(?:appear|be\s+available)|app\s+restrictions|age\s+ratings|قيود\s+التطبيقات|التصنيفات\s+العمرية|restrictions\s+d['’]apps|altersfreigaben|restricciones\s+de\s+apps|возрастных\s+ограничений|アプリ制限|年齢制限|uygulama\s+kısıtlamaları|restrições\s+de\s+apps|restrizioni\s+delle\s+app|앱\s+제한)""",
            RegexOption.IGNORE_CASE
        )

        private fun isAppleRestrictionDisclaimer(rawText: String, style: String = ""): Boolean {
            if (style.contains("footnote") || style.contains("disclaimer") || style.contains("legal")) return true
            if (rawText.isBlank()) return false
            return RESTRICTION_DISCLAIMER_REGEX.containsMatchIn(rawText)
        }

        private fun isExclusivePlatformUrl(url: String?): Boolean {
            if (url.isNullOrBlank()) return false
            val low = url.lowercase(Locale.US)
            return low.contains("/mac/") ||
                low.contains("/tv/") ||
                low.contains("/watch/") ||
                low.contains("/vision/") ||
                low.contains("/arcade")
        }

        fun parseStoryDetailHtml(html: String, pageUrl: String): TodayStoryDetail? {
            val json = extractSerializedDataResilient(html) ?: return null
            val root = runCatching { JsonParser.parseString(json) }.getOrNull() ?: return null
            val blocks = ArrayList<TodayStoryBlock>()
            var heroArtworkUrl: String? = null
            var heroAspectRatio: Float? = null

            fun resolveArtNode(node: JsonObject?, maxLongEdge: Int = 1440): Triple<String, Float, Int>? {
                if (node == null) return null
                val template = node.str("template").orEmpty().trim()
                if (template.isBlank()) return null
                val w = node.get("width")?.takeIf { it.isJsonPrimitive }?.asInt?.takeIf { it > 0 } ?: 1600
                val h = node.get("height")?.takeIf { it.isJsonPrimitive }?.asInt?.takeIf { it > 0 } ?: 900
                val ratio = (w.toFloat() / h.toFloat()).coerceIn(0.45f, 12f)
                val (targetW, targetH) = if (w >= h) {
                    val tw = minOf(w, maxLongEdge).coerceAtLeast(720)
                    tw to (tw / ratio).toInt().coerceAtLeast(48)
                } else {
                    val th = minOf(h, maxLongEdge).coerceAtLeast(720)
                    (th * ratio).toInt().coerceAtLeast(48) to th
                }
                val url = AppleEditorialSource.resolveMzStaticUrl(
                    template = template,
                    width = targetW,
                    height = targetH,
                    crop = node.str("crop").orEmpty().ifBlank { "sr" },
                    format = "webp"
                ) ?: return null
                return Triple(url, ratio, h)
            }

            fun walk(el: JsonElement?) {
                if (el == null) return
                when {
                    el.isJsonObject -> {
                        val obj = el.asJsonObject
                        // Capture higher-res top hero artwork if exposed on story header
                        if (heroArtworkUrl == null) {
                            val heroNode = obj.obj("heroMedia")?.array("artworks")?.firstOrNull()?.asObjOrNull()
                                ?: obj.obj("heroMedia")?.obj("artwork")
                                ?: obj.obj("heroArtwork")
                            val resolvedHero = resolveArtNode(heroNode, maxLongEdge = 1920)
                            if (resolvedHero != null && resolvedHero.second < 3.0f) {
                                heroArtworkUrl = resolvedHero.first
                                heroAspectRatio = resolvedHero.second
                            }
                        }

                        val shelves = obj.array("shelves")
                        if (shelves != null) {
                            for (shEl in shelves) {
                                runCatching {
                                    val sh = shEl.asObjOrNull() ?: return@runCatching
                                    val ct = sh.str("contentType").orEmpty()
                                    val shTitle = cleanAppleText(sh.str("title"))
                                    val items = sh.array("items") ?: return@runCatching

                                    if (ct == "horizontalRule") {
                                        val firstRuleArt = items.firstOrNull()?.asObjOrNull()?.obj("artwork")
                                        val resolvedRule = resolveArtNode(firstRuleArt, maxLongEdge = 1080)
                                        if (resolvedRule != null) {
                                            blocks += TodayStoryBlock.DecorativeDividerBlock(
                                                imageUrl = resolvedRule.first,
                                                aspectRatio = resolvedRule.second.coerceAtLeast(3.2f)
                                            )
                                        } else {
                                            blocks += TodayStoryBlock.DividerBlock
                                        }
                                        return@runCatching
                                    }

                                    if (ct == "smallLockup" || ct == "lockup" || ct == "mediumLockup") {
                                        val lockups = parseLockupList(items).take(12)
                                        if (lockups.isNotEmpty()) {
                                            blocks += TodayStoryBlock.AppLockupBlock(rawLockups = lockups)
                                        }
                                        return@runCatching
                                    }

                                    if (shTitle.isNotBlank() && (ct == "paragraph" || ct == "editorialNotes")) {
                                        blocks += TodayStoryBlock.ParagraphBlock(
                                            text = AppleCopySanitizer.sanitizeAppleCopy(shTitle),
                                            isHeading = true
                                        )
                                    }

                                    for (itEl in items) {
                                        runCatching {
                                            val itObj = itEl.asObjOrNull() ?: return@runCatching

                                            // 1) Embedded VideoBlock (videos[0].videoUrl or video.videoUrl)
                                            val vidObj = itObj.array("videos")?.firstOrNull()?.asObjOrNull()
                                                ?: itObj.obj("video")
                                                ?: itObj.obj("media")?.array("videos")?.firstOrNull()?.asObjOrNull()
                                                ?: itObj.obj("media")?.obj("video")
                                            val vidUrl = vidObj?.str("videoUrl")?.trim()
                                                ?.takeIf { it.startsWith("http", ignoreCase = true) }
                                            if (vidUrl != null) {
                                                val previewNode = vidObj.obj("preview")
                                                    ?: vidObj.obj("artwork")
                                                    ?: itObj.obj("previewArtwork")
                                                    ?: itObj.obj("media")?.obj("artwork")
                                                    ?: itObj.obj("media")?.array("artworks")?.firstOrNull()?.asObjOrNull()
                                                    ?: itObj.obj("artwork")
                                                    ?: itObj.obj("image")
                                                val prevArt = resolveArtNode(previewNode, maxLongEdge = 1440)
                                                blocks += TodayStoryBlock.VideoBlock(
                                                    videoUrl = vidUrl,
                                                    previewImageUrl = prevArt?.first.orEmpty(),
                                                    aspectRatio = (prevArt?.second ?: (16f / 9f)).coerceIn(0.6f, 2.2f),
                                                    caption = AppleCopySanitizer.sanitizeAppleCopy(cleanAppleText(itObj.str("caption")))
                                                )
                                                return@runCatching
                                            }

                                            // 2) GalleryRowBlock (artworks array size >= 2)
                                            val multiArts = itObj.array("artworks") ?: itObj.obj("media")?.array("artworks")
                                            if (multiArts != null && multiArts.size() >= 2) {
                                                val urls = multiArts.mapNotNull { a ->
                                                    resolveArtNode(a.asObjOrNull(), maxLongEdge = 960)?.first
                                                }.distinct()
                                                if (urls.size >= 2) {
                                                    blocks += TodayStoryBlock.GalleryRowBlock(imageUrls = urls)
                                                    return@runCatching
                                                }
                                            }

                                            // 3) QuoteBlock (quote / attribution)
                                            val quoteText = itObj.str("quote")?.trim().orEmpty()
                                            if (quoteText.isNotBlank()) {
                                                blocks += TodayStoryBlock.QuoteBlock(
                                                    text = AppleCopySanitizer.sanitizeAppleCopy(quoteText),
                                                    attribution = AppleCopySanitizer.sanitizeAppleCopy(cleanAppleText(itObj.str("attribution")))
                                                )
                                                return@runCatching
                                            }

                                            // 4) Single Artwork or DecorativeDividerBlock
                                            val artNode = itObj.obj("artwork") ?: itObj.obj("image")
                                                ?: itObj.obj("media")?.obj("artwork")
                                                ?: multiArts?.firstOrNull()?.asObjOrNull()
                                            if (artNode != null && !artNode.str("template").isNullOrBlank()) {
                                                val resolved = resolveArtNode(artNode, maxLongEdge = 1440)
                                                if (resolved != null) {
                                                    val (url, ratio, naturalH) = resolved
                                                    if (ratio >= 3.2f || naturalH <= 140) {
                                                        blocks += TodayStoryBlock.DecorativeDividerBlock(
                                                            imageUrl = url,
                                                            aspectRatio = ratio
                                                        )
                                                    } else {
                                                        blocks += TodayStoryBlock.ArtworkBlock(
                                                            imageUrl = url,
                                                            aspectRatio = ratio.coerceIn(0.6f, 2.4f),
                                                            caption = AppleCopySanitizer.sanitizeAppleCopy(cleanAppleText(itObj.str("caption")))
                                                        )
                                                    }
                                                    return@runCatching
                                                }
                                            }

                                            // 5) Embedded lockups inside item
                                            val itemLockupsArr = itObj.array("lockups")
                                            val singleItemLockup = itObj.obj("lockup")
                                            if (itemLockupsArr != null && itemLockupsArr.size() > 0) {
                                                val parsedLks = parseLockupList(itemLockupsArr).take(12)
                                                if (parsedLks.isNotEmpty()) {
                                                    blocks += TodayStoryBlock.AppLockupBlock(rawLockups = parsedLks)
                                                    return@runCatching
                                                }
                                            } else if (singleItemLockup != null) {
                                                val arr = JsonArray().apply { add(singleItemLockup) }
                                                val parsedLks = parseLockupList(arr)
                                                if (parsedLks.isNotEmpty()) {
                                                    blocks += TodayStoryBlock.AppLockupBlock(rawLockups = parsedLks)
                                                    return@runCatching
                                                }
                                            }

                                            // 6) Paragraph / text / body / description / eventDates
                                            val rawText = itObj.str("text")
                                                ?: itObj.str("body")
                                                ?: itObj.str("description")
                                                ?: itObj.str("editorialNotes")
                                                ?: itObj.str("formattedDates")
                                            if (!rawText.isNullOrBlank()) {
                                                val style = itObj.str("style").orEmpty().lowercase(Locale.US)
                                                if (!isAppleRestrictionDisclaimer(rawText, style)) {
                                                    blocks += TodayStoryBlock.ParagraphBlock(
                                                        text = AppleCopySanitizer.sanitizeAppleCopy(rawText.trim()),
                                                        isHeading = style.contains("header") || style.contains("title"),
                                                        isSubheading = style.contains("subhead")
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        for ((_, value) in obj.entrySet()) {
                            walk(value)
                        }
                    }
                    el.isJsonArray -> {
                        for (child in el.asJsonArray) walk(child)
                    }
                }
            }

            walk(root)
            return TodayStoryDetail(
                pageUrl = pageUrl,
                heroArtworkUrl = heroArtworkUrl,
                heroAspectRatio = heroAspectRatio,
                blocks = blocks
            )
        }

        val STOREFRONT_URLS: List<String> = listOf(
            US_TODAY_URL,
            GB_TODAY_URL,
            AU_TODAY_URL,
            CA_TODAY_URL
        )

        const val CACHE_TTL_MS = 3L * 60L * 60L * 1000L
        const val STALE_FALLBACK_TTL_MS = AppleEditorialSource.STALE_FALLBACK_TTL_MS
        const val LIVE_FETCH_TIMEOUT_MS = 22_000L
        private const val PER_STOREFRONT_TIMEOUT_MS = 18_000L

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
            val json = extractSerializedDataResilient(html)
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
            val parsedShelves = ArrayList<AppleTodayShelfRaw>()
            val seenCardKeys = HashSet<String>()
            val seenStoryKeys = HashSet<String>()
            var shelfCounter = 0

            for (entry in topEntries) {
                val shelves = entry.obj("data")?.array("shelves") ?: entry.array("shelves") ?: continue
                for (shelfElem in shelves) {
                    val shelf = shelfElem.asObjOrNull() ?: continue
                    val contentType = shelf.str("contentType")
                    val items = shelf.array("items") ?: continue
                    val isCardLikeShelf = contentType == "todayCard" || items.any { el ->
                        val o = el.asObjOrNull() ?: return@any false
                        (o.obj("media") != null || o.obj("heroMedia") != null) &&
                            (!o.str("title").isNullOrBlank() || !o.str("heading").isNullOrBlank() || o.obj("overlay") != null)
                    }
                    when {
                        isCardLikeShelf -> {
                            if (contentType == "todayCard") {
                                parseTodayShelf(items, cards, stories, seenCardKeys, seenStoryKeys)
                            }
                            val rawShelfTitle = cleanAppleText(shelf.str("title"))
                                .ifBlank { cleanAppleText(shelf.obj("header")?.str("title")) }
                            val rawShelfSub = cleanAppleText(shelf.str("subtitle"))
                                .ifBlank { cleanAppleText(shelf.obj("header")?.str("subtitle")) }
                            val shelfCards = parseTodayShelfCardsRaw(items)
                            if (shelfCards.isNotEmpty()) {
                                parsedShelves += AppleTodayShelfRaw(
                                    shelfIndex = shelfCounter++,
                                    title = AppleCopySanitizer.sanitizeTodayShelfCopy(rawShelfTitle),
                                    subtitle = AppleCopySanitizer.sanitizeTodayShelfCopy(rawShelfSub),
                                    cards = shelfCards
                                )
                            }
                        }
                        contentType == "editorialCard" -> parseEditorialShelf(items, cards, stories, seenCardKeys, seenStoryKeys)
                        contentType == "appPromotion" -> parsePromotionShelf(items, cards, seenCardKeys)
                    }
                }
            }

            return AppleTodayFeed(
                cards = cards,
                collectionStories = stories,
                shelves = parsedShelves,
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

            val mergedShelves = feeds.firstOrNull { it.shelves.isNotEmpty() }?.shelves.orEmpty()
            return AppleTodayFeed(
                cards = mergedCards,
                collectionStories = mergedStories,
                shelves = mergedShelves,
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

        private fun extractStoryPageUrl(item: JsonObject): String? {
            val clickAction = item.obj("clickAction") ?: return null
            val pageUrl = clickAction.str("pageUrl")?.trim()?.takeIf { it.startsWith("http", ignoreCase = true) }
            if (pageUrl != null) return pageUrl
            val url = clickAction.str("url")?.trim()?.takeIf { it.startsWith("http", ignoreCase = true) }
            if (url != null && (url.contains("/story/", ignoreCase = true) ||
                    url.contains("/event/", ignoreCase = true) ||
                    url.contains("/id", ignoreCase = true))
            ) {
                return url
            }
            return null
        }

        private fun parseTodayShelfCardsRaw(items: JsonArray): List<AppleTodayShelfCardRaw> {
            val out = ArrayList<AppleTodayShelfCardRaw>(items.size())
            for (elem in items) {
                val item = elem.asObjOrNull() ?: continue
                runCatching {
                    parseSingleTodayShelfCardRaw(item)?.let { out += it }
                }
            }
            return out
        }

        private fun parseSingleTodayShelfCardRaw(item: JsonObject): AppleTodayShelfCardRaw? {
            val overlay = item.obj("overlay")
            val storyPageUrl = extractStoryPageUrl(item)
            if (isExclusivePlatformUrl(storyPageUrl)) return null
            val style = cleanAppleText(item.str("style")).ifBlank { "dark" }.lowercase(Locale.US)
            val rawHeading = cleanAppleText(item.str("heading"))
                .ifBlank { cleanAppleText(item.str("caption")) }
                .ifBlank { cleanAppleText(overlay?.str("heading")) }
            val rawTitleRawHtml = item.str("title").orEmpty()
                .ifBlank { overlay?.str("title").orEmpty() }
                .trim()
            val rawTitle = cleanAppleText(rawTitleRawHtml)
            val rawSubtitle = cleanAppleText(item.str("inlineDescription"))
                .ifBlank { cleanAppleText(item.str("subtitle")) }
                .ifBlank { cleanAppleText(overlay?.str("subtitle")) }

            val media = item.obj("media") ?: item.obj("heroMedia")
            val mediaKind = cleanAppleText(media?.str("kind"))
            val mediaDollarKind = cleanAppleText(media?.str("\$kind"))
            val overlayDollarKind = cleanAppleText(overlay?.str("\$kind"))

            // Extract optional HLS video URL + preview artwork fallback for video-backed cards.
            val firstVideoObj = media?.array("videos")?.firstOrNull()?.asObjOrNull()
                ?: media?.obj("video")
            val extractedVideoUrl = firstVideoObj?.str("videoUrl")
                ?.trim()
                ?.takeIf { it.startsWith("http", ignoreCase = true) }
            val videoPreviewArtworkNode = firstVideoObj?.obj("preview")

            // 1) MultiAppList (TodayCardMediaList) — does NOT require poster artwork
            if (mediaKind.equals("list", ignoreCase = true) ||
                mediaDollarKind.equals("TodayCardMediaList", ignoreCase = true)
            ) {
                if (AppleCopySanitizer.isAppleHardwareOrArcadeExclusive(texts = arrayOf(rawHeading, rawTitle, rawSubtitle))) {
                    return null
                }
                val rawLockups = media?.array("lockups") ?: overlay?.array("lockups") ?: item.array("lockups")
                val parsedLockups = parseLockupList(rawLockups).take(16)
                if (parsedLockups.size < 3) return null
                val cleanTitle = AppleCopySanitizer.sanitizeTodayShelfCopy(rawTitle)
                if (cleanTitle.isBlank()) return null
                val cleanHeading = AppleCopySanitizer.sanitizeTodayShelfCopy(rawHeading).uppercase(Locale.US)
                return AppleTodayShelfCardRaw(
                    kind = AppleTodayCardKind.MULTI_APP_LIST,
                    style = style,
                    heading = cleanHeading,
                    title = cleanTitle,
                    subtitle = AppleCopySanitizer.sanitizeTodayShelfCopy(rawSubtitle),
                    artworkBgColorArgb = parseRgbColorArgb(media?.obj("tintColor")),
                    storyPageUrl = storyPageUrl,
                    lockups = parsedLockups
                )
            }

            // 2) IconRiverChart (TodayCardMediaRiver) — does NOT require poster artwork
            if (mediaKind.equals("river", ignoreCase = true) ||
                mediaDollarKind.equals("TodayCardMediaRiver", ignoreCase = true)
            ) {
                if (AppleCopySanitizer.isAppleHardwareOrArcadeExclusive(texts = arrayOf(rawHeading, rawTitle, rawSubtitle))) {
                    return null
                }
                val rawLockups = media?.array("lockups") ?: overlay?.array("lockups") ?: item.array("lockups")
                val parsedLockups = parseLockupList(rawLockups).take(20)
                if (parsedLockups.size < 6) return null
                val cleanTitle = AppleCopySanitizer.sanitizeTodayShelfCopy(rawTitle)
                if (cleanTitle.isBlank()) return null
                val cleanHeading = AppleCopySanitizer.sanitizeTodayShelfCopy(rawHeading).uppercase(Locale.US)
                    .ifBlank { "CHARTS" }
                return AppleTodayShelfCardRaw(
                    kind = AppleTodayCardKind.ICON_RIVER_CHART,
                    style = style,
                    heading = cleanHeading,
                    title = cleanTitle,
                    subtitle = AppleCopySanitizer.sanitizeTodayShelfCopy(rawSubtitle),
                    artworkBgColorArgb = parseRgbColorArgb(media?.obj("tintColor")),
                    storyPageUrl = storyPageUrl,
                    lockups = parsedLockups
                )
            }

            // 3) StreamingPosterRiver (TodayCardMediaMediaRiver — e.g. Peacock/Crunchyroll/Criterion)
            val mediaArtworksArr = media?.array("artworks")
            val singleLockupNode = overlay?.obj("lockup") ?: item.obj("lockup")
            if (mediaKind.equals("mediaRiver", ignoreCase = true) ||
                mediaDollarKind.equals("TodayCardMediaMediaRiver", ignoreCase = true) ||
                (mediaArtworksArr != null && mediaArtworksArr.size() >= 4 && singleLockupNode != null)
            ) {
                val lockup = singleLockupNode ?: return null
                val offerType = cleanAppleText(lockup.obj("offerDisplayProperties")?.str("offerType"))
                val genres = extractGenres(lockup)
                val appName = cleanAppleText(lockup.str("title"))
                val developerName = cleanAppleText(lockup.str("developerName"))
                val iosBundleId = cleanAppleText(lockup.str("bundleId"))
                val lockupSubtitle = cleanAppleText(lockup.str("subtitle"))
                if (appName.isBlank()) return null
                if (AppleCopySanitizer.isAppleHardwareOrArcadeExclusive(
                        offerType = offerType,
                        genres = genres,
                        appName, developerName, lockupSubtitle, rawHeading, rawTitle, rawSubtitle
                    )
                ) {
                    return null
                }
                val posterUrls = mediaArtworksArr
                    ?.mapNotNull { el ->
                        val node = el.asObjOrNull() ?: return@mapNotNull null
                        val template = node.str("template").orEmpty().trim()
                        if (template.isBlank()) return@mapNotNull null
                        val w = node.get("width")?.takeIf { it.isJsonPrimitive }?.asInt?.takeIf { it > 0 } ?: 600
                        val h = node.get("height")?.takeIf { it.isJsonPrimitive }?.asInt?.takeIf { it > 0 } ?: 900
                        val targetW = 480
                        val targetH = ((targetW.toFloat() * h.toFloat()) / w.toFloat()).toInt().coerceIn(270, 720)
                        AppleEditorialSource.resolveMzStaticUrl(
                            template = template,
                            width = targetW,
                            height = targetH,
                            crop = node.str("crop").orEmpty().ifBlank { "sr" },
                            format = "webp"
                        )
                    }
                    ?.distinct()
                    ?.take(16)
                    .orEmpty()
                if (posterUrls.size < 4) return null
                val bgColor = parseRgbColorArgb(media?.obj("tintColor"))
                    ?: parseRgbColorArgb(mediaArtworksArr?.firstOrNull()?.asObjOrNull()?.obj("backgroundColor"))
                return AppleTodayShelfCardRaw(
                    kind = AppleTodayCardKind.STREAMING_POSTER_RIVER,
                    style = style,
                    heading = AppleCopySanitizer.sanitizeTodayShelfCopy(rawHeading).uppercase(Locale.US),
                    title = AppleCopySanitizer.sanitizeTodayShelfCopy(rawTitle).ifBlank { appName },
                    subtitle = AppleCopySanitizer.sanitizeTodayShelfCopy(rawSubtitle),
                    artworkUrl = posterUrls.first(),
                    artworkBgColorArgb = bgColor,
                    posterArtworks = posterUrls,
                    storyPageUrl = storyPageUrl,
                    lockups = listOf(
                        AppleTodayStoryLockup(
                            appName = appName,
                            developerName = developerName,
                            iosBundleId = iosBundleId,
                            isGameHint = false,
                            explicitGenreKind = classifyGenreKind(genres)
                        )
                    )
                )
            }

            // 4) EditorialMultiAppHero (TodayCardLockupListOverlay — e.g. "The Year AI Dominated the Charts")
            val multiLockupsArray = overlay?.array("lockups") ?: media?.array("lockups") ?: item.array("lockups")
            val staticArtworkNode = mediaArtworksArr?.firstOrNull()?.asObjOrNull()
                ?: media?.obj("artwork")
                ?: item.obj("artwork")
                ?: videoPreviewArtworkNode
            val resolvedArtworkUrl = resolveTodayPosterUrl(staticArtworkNode)

            if (overlayDollarKind.equals("TodayCardLockupListOverlay", ignoreCase = true) ||
                (multiLockupsArray != null && multiLockupsArray.size() >= 2 && singleLockupNode == null && resolvedArtworkUrl != null)
            ) {
                if (AppleCopySanitizer.isAppleHardwareOrArcadeExclusive(texts = arrayOf(rawHeading, rawTitle, rawSubtitle))) {
                    return null
                }
                val artworkUrl = resolvedArtworkUrl ?: return null
                val parsedLockups = parseLockupList(multiLockupsArray).take(10)
                if (parsedLockups.size < 2) return null
                val cleanTitle = AppleCopySanitizer.sanitizeTodayShelfCopy(rawTitle)
                if (cleanTitle.isBlank()) return null
                val cleanHeading = AppleCopySanitizer.sanitizeTodayShelfCopy(rawHeading).uppercase(Locale.US)
                    .ifBlank { "FROM THE EDITORS" }
                val bgColor = parseRgbColorArgb(staticArtworkNode?.obj("backgroundColor"))
                    ?: parseRgbColorArgb(videoPreviewArtworkNode?.obj("backgroundColor"))
                    ?: parseRgbColorArgb(media?.obj("tintColor"))
                return AppleTodayShelfCardRaw(
                    kind = AppleTodayCardKind.EDITORIAL_MULTI_APP_HERO,
                    style = style,
                    heading = cleanHeading,
                    title = cleanTitle,
                    subtitle = AppleCopySanitizer.sanitizeTodayShelfCopy(rawSubtitle),
                    artworkUrl = artworkUrl,
                    artworkBgColorArgb = bgColor,
                    videoUrl = extractedVideoUrl,
                    storyPageUrl = storyPageUrl,
                    lockups = parsedLockups
                )
            }

            // Structural duck-typing fallback for future unknown cards with NO artwork/video but multiple lockups
            if (resolvedArtworkUrl == null && multiLockupsArray != null && multiLockupsArray.size() >= 2) {
                if (AppleCopySanitizer.isAppleHardwareOrArcadeExclusive(texts = arrayOf(rawHeading, rawTitle, rawSubtitle))) {
                    return null
                }
                val parsedLockups = parseLockupList(multiLockupsArray).take(20)
                val cleanTitle = AppleCopySanitizer.sanitizeTodayShelfCopy(rawTitle)
                if (cleanTitle.isBlank() || parsedLockups.size < 2) return null
                val cleanHeading = AppleCopySanitizer.sanitizeTodayShelfCopy(rawHeading).uppercase(Locale.US)
                val kind = if (parsedLockups.size >= 8) AppleTodayCardKind.ICON_RIVER_CHART else AppleTodayCardKind.MULTI_APP_LIST
                return AppleTodayShelfCardRaw(
                    kind = kind,
                    style = style,
                    heading = cleanHeading,
                    title = cleanTitle,
                    subtitle = AppleCopySanitizer.sanitizeTodayShelfCopy(rawSubtitle),
                    artworkBgColorArgb = parseRgbColorArgb(media?.obj("tintColor")),
                    storyPageUrl = storyPageUrl,
                    lockups = if (kind == AppleTodayCardKind.MULTI_APP_LIST) parsedLockups.take(16) else parsedLockups
                )
            }

            // 5) SingleArtwork / AppEvent / BrandedSingleApp — supports static artwork OR videos[0].preview + HLS videoUrl
            val artworkUrl = resolvedArtworkUrl ?: return null
            val artworkBgColorArgb = parseRgbColorArgb(staticArtworkNode?.obj("backgroundColor"))
                ?: parseRgbColorArgb(videoPreviewArtworkNode?.obj("backgroundColor"))
                ?: parseRgbColorArgb(media?.obj("tintColor"))

            val lockup = singleLockupNode ?: return null
            val offerType = cleanAppleText(lockup.obj("offerDisplayProperties")?.str("offerType"))
            val genres = extractGenres(lockup)
            val appName = cleanAppleText(lockup.str("title"))
            val developerName = cleanAppleText(lockup.str("developerName"))
            val iosBundleId = cleanAppleText(lockup.str("bundleId"))
            val lockupSubtitle = cleanAppleText(lockup.str("subtitle"))
            if (appName.isBlank()) return null

            if (AppleCopySanitizer.isAppleHardwareOrArcadeExclusive(
                    offerType = offerType,
                    genres = genres,
                    appName, developerName, lockupSubtitle, rawHeading, rawTitle, rawSubtitle
                )
            ) {
                return null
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
                    headline = "$rawTitle $rawSubtitle",
                    genres = genres
                )
            if (AppleCopySanitizer.isKnownIosOrConsoleExclusiveTitle(
                    isGameHint = isGameHint,
                    appName, rawTitle, rawHeading, rawSubtitle
                )
            ) {
                return null
            }
            val effectiveGenreKind = if (genreKind == AppleTodayGenreKind.UNKNOWN && rawTitle.equals("GAME OF THE DAY", true)) {
                AppleTodayGenreKind.GAME
            } else {
                genreKind
            }

            val isDayPick = (media?.get("otdTextStyle")?.takeIf { it.isJsonPrimitive }?.asBoolean == true) ||
                rawTitle.equals("APP OF THE DAY", ignoreCase = true) ||
                rawTitle.equals("GAME OF THE DAY", ignoreCase = true)
            val isAppEvent = mediaKind.equals("appEvent", ignoreCase = true) ||
                mediaDollarKind.equals("TodayCardMediaAppEvent", ignoreCase = true)
            val rawEventBadge = cleanAppleText(media?.str("appEventBadgeKind"))
                .takeIf { it.isNotBlank() }
                ?.let { kind ->
                    when (kind.lowercase(Locale.US)) {
                        "happening" -> "HAPPENING NOW"
                        "available" -> "NOW AVAILABLE"
                        "upcoming" -> "COMING SOON"
                        "live", "liveevent" -> "LIVE EVENT"
                        "majorupdate" -> "MAJOR UPDATE"
                        "challenge" -> "CHALLENGE"
                        "competition" -> "COMPETITION"
                        "newseason" -> "NEW SEASON"
                        "premiere" -> "PREMIERE"
                        "specialevent" -> "SPECIAL EVENT"
                        else -> ""
                    }
                }.orEmpty()

            val formattedDayPickTitle = if (isDayPick) {
                val withBreaks = HTML_BR_REGEX.replace(rawTitleRawHtml, "\n")
                    .replace('\u00A0', ' ')
                    .lines()
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .joinToString("\n")
                    .uppercase(Locale.US)
                val baseTitle = when {
                    withBreaks.contains("\n") -> withBreaks
                    rawTitle.equals("GAME OF THE DAY", ignoreCase = true) -> "GAME\nOF THE\nDAY"
                    rawTitle.equals("APP OF THE DAY", ignoreCase = true) -> "APP\nOF THE\nDAY"
                    else -> rawTitle.uppercase(Locale.US)
                }
                AppleCopySanitizer.localizeTodayStructuralCopyIfArabic(baseTitle)
            } else {
                ""
            }

            val cleanHeading = when {
                isDayPick -> ""
                rawHeading.isNotBlank() -> AppleCopySanitizer.sanitizeTodayShelfCopy(rawHeading).uppercase(Locale.US)
                isAppEvent -> rawEventBadge
                else -> ""
            }
            val cleanTitle = when {
                isDayPick -> formattedDayPickTitle
                rawTitle.isNotBlank() -> AppleCopySanitizer.sanitizeTodayShelfCopy(rawTitle)
                else -> AppleCopySanitizer.sanitizeTodayShelfCopy(rawSubtitle.ifBlank { appName })
            }
            val cleanSubtitle = when {
                isDayPick -> AppleCopySanitizer.sanitizeTodayShelfCopy(rawSubtitle)
                else -> AppleCopySanitizer.sanitizeTodayShelfCopy(
                    rawSubtitle.takeIf { it.isNotBlank() && !it.equals(cleanTitle, ignoreCase = true) }
                        ?: lockupSubtitle.takeIf { it.isNotBlank() && !it.equals(cleanTitle, ignoreCase = true) }
                        ?: ""
                )
            }

            // Separate eventStatusBadge ONLY when genuine from appEventBadgeKind AND distinct from heading.
            val eventStatusBadge = if (
                isAppEvent &&
                rawEventBadge.isNotBlank() &&
                !rawEventBadge.equals(cleanHeading, ignoreCase = true)
            ) {
                AppleCopySanitizer.localizeTodayStructuralCopyIfArabic(rawEventBadge)
            } else {
                ""
            }

            return AppleTodayShelfCardRaw(
                kind = AppleTodayCardKind.SINGLE_ARTWORK,
                style = style,
                heading = cleanHeading,
                title = cleanTitle,
                subtitle = cleanSubtitle,
                eventStatusBadge = eventStatusBadge,
                artworkUrl = artworkUrl,
                artworkBgColorArgb = artworkBgColorArgb,
                videoUrl = extractedVideoUrl,
                isDayPick = isDayPick,
                storyPageUrl = storyPageUrl,
                lockups = listOf(
                    AppleTodayStoryLockup(
                        appName = appName,
                        developerName = developerName,
                        iosBundleId = iosBundleId,
                        isGameHint = isGameHint,
                        explicitGenreKind = effectiveGenreKind
                    )
                )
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
                val artworkNode = selectTodayPosterArtworkNode(item = item, media = media)
                val artworkUrl = resolveTodayPosterUrl(artworkNode) ?: continue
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
                val artworkNode = selectTodayPosterArtworkNode(item = item, media = item.obj("media"))
                val artworkUrl = resolveTodayPosterUrl(artworkNode) ?: continue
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

        private fun selectTodayPosterArtworkNode(
            item: JsonObject,
            media: JsonObject?
        ): JsonObject? {
            val candidates = ArrayList<JsonObject>(6)
            media?.array("artworks")?.forEach { elem ->
                elem.asObjOrNull()?.let { candidates += it }
            }
            media?.obj("artwork")?.let { candidates += it }
            item.obj("artwork")?.let { candidates += it }
            media?.array("videos")?.forEach { elem ->
                elem.asObjOrNull()?.obj("preview")?.let { candidates += it }
            }
            item.obj("video")?.obj("preview")?.let { candidates += it }

            val valid = candidates.filter { !it.str("template").isNullOrBlank() }
            if (valid.isEmpty()) return null

            // Prefer portrait (height > width) or square/near-square Today posters over wide 16:9 crops.
            return valid.minByOrNull { node ->
                val w = node.intOrNull("width") ?: 0
                val h = node.intOrNull("height") ?: 0
                when {
                    w > 0 && h > 0 && h > w -> 0
                    w > 0 && h > 0 && w.toFloat() / h.toFloat() <= 1.20f -> 1
                    w > 0 && h > 0 -> 2
                    else -> 1
                }
            }
        }

        internal fun resolveTodayPosterUrl(artworkNode: JsonObject?): String? {
            val template = artworkNode?.str("template") ?: return null
            val nativeW = artworkNode.intOrNull("width")?.takeIf { it > 0 } ?: 1920
            val nativeH = artworkNode.intOrNull("height")?.takeIf { it > 0 } ?: 1080
            val ratio = (nativeW.toFloat() / nativeH.toFloat()).coerceIn(0.6f, 2.2f)
            val (targetW, targetH) = if (nativeW >= nativeH) {
                1920 to (1920f / ratio).toInt().coerceIn(720, 1920)
            } else {
                (1920f * ratio).toInt().coerceIn(720, 1920) to 1920
            }
            return AppleEditorialSource.resolveMzStaticUrl(
                template = template,
                width = targetW,
                height = targetH,
                crop = "sr",
                format = "webp"
            )
        }

        private fun JsonObject.intOrNull(key: String): Int? =
            get(key)?.takeIf { it.isJsonPrimitive }?.runCatching { asInt }?.getOrNull()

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
                val cached = memoryCache[cacheKey]?.takeIf { isCacheFresh(it.cachedAtMs, current, isMiss = it.packageName == MISS_SENTINEL) }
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
                var timedOut = false

                netSemaphore.withPermit {
                    val finished = withTimeoutOrNull(PER_ITEM_TIMEOUT_MS) {
                        val aliasedPkg = IOS_TO_ANDROID_PACKAGE_ALIASES[iosBundleId]
                        if (aliasedPkg != null) {
                            val aliasRes = runCatching { lookupPackage(aliasedPkg) }
                            if (aliasRes.isSuccess) anyNetworkSuccess = true
                            val aliasApp = aliasRes.getOrNull()
                            if (aliasApp != null) {
                                resolved = aliasApp
                                return@withTimeoutOrNull
                            }
                        } else if (iosBundleId.contains('.')) {
                            val directRes = withTimeoutOrNull(2_500L) {
                                runCatching { lookupPackage(iosBundleId) }
                            }
                            if (directRes != null && directRes.isSuccess) anyNetworkSuccess = true
                            val directApp = directRes?.getOrNull()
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
                    if (finished == null) {
                        timedOut = true
                    }
                }

                val finishedAtMs = nowMs()
                val matched = resolved?.let(::withNormalizedIcon)
                if (matched != null) {
                    putVerifiedCacheEntry(cacheKey, titleKey, matched, finishedAtMs)
                } else if (anyNetworkSuccess && !timedOut) {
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

    /**
     * Cross-matches a list of live [AppleTodayShelfRaw] shelves in exact Apple order:
     * - Deduplicates unique lockups across all cards so shared apps (e.g., ChatGPT, Roblox)
     *   are queried only once via `apple_today_crossmatch_v2.json` + `Semaphore(6)`.
     * - Single-app cards require 1 verified Android match + non-blank artwork URL.
     * - `MULTI_APP_LIST` cards require >= 3 verified Android matches with icons.
     * - `ICON_RIVER_CHART` cards require >= 6 verified Android matches with icons.
     * - Drops any shelf that ends up with 0 resolved cards.
     */
    suspend fun resolveShelves(
        shelves: List<AppleTodayShelfRaw>,
        existingPool: List<AppInfo>,
        searchPlay: suspend (String) -> List<AppInfo>,
        lookupPackage: suspend (String) -> AppInfo?,
        listCandidateLimit: Int = 10,
        riverCandidateLimit: Int = 16
    ): List<MatchedTodayShelf> = withContext(Dispatchers.IO) {
        if (shelves.isEmpty()) return@withContext emptyList()

        fun lockupKey(lk: AppleTodayStoryLockup): String = buildCacheKey(lk.appName, lk.developerName)

        // Collect all unique lockups across all shelves (single cards first for priority).
        val uniqueLockups = LinkedHashMap<String, AppleTodayStoryLockup>()
        for (shelf in shelves) {
            for (card in shelf.cards) {
                if (card.kind == AppleTodayCardKind.SINGLE_ARTWORK ||
                    card.kind == AppleTodayCardKind.STREAMING_POSTER_RIVER
                ) {
                    card.lockups.firstOrNull()?.let { lk ->
                        uniqueLockups.putIfAbsent(lockupKey(lk), lk)
                    }
                }
            }
        }
        for (shelf in shelves) {
            for (card in shelf.cards) {
                val limit = when (card.kind) {
                    AppleTodayCardKind.MULTI_APP_LIST -> listCandidateLimit
                    AppleTodayCardKind.ICON_RIVER_CHART -> riverCandidateLimit
                    AppleTodayCardKind.EDITORIAL_MULTI_APP_HERO -> 10
                    AppleTodayCardKind.SINGLE_ARTWORK,
                    AppleTodayCardKind.STREAMING_POSTER_RIVER -> 0
                }
                if (limit > 0) {
                    card.lockups.take(limit).forEach { lk ->
                        uniqueLockups.putIfAbsent(lockupKey(lk), lk)
                    }
                }
            }
        }
        if (uniqueLockups.isEmpty()) return@withContext emptyList()

        val syntheticCards = uniqueLockups.entries.map { (key, lk) ->
            AppleTodayCardItem(
                statusLabel = "",
                eyebrow = "",
                headline = key,
                subtitle = "",
                appName = lk.appName,
                developerName = lk.developerName,
                iosBundleId = lk.iosBundleId,
                artworkUrl = "https://placeholder.local/shelf",
                isGameHint = lk.isGameHint,
                explicitGenreKind = lk.explicitGenreKind
            )
        }

        val resolvedBatch = resolveAll(
            feed = AppleTodayFeed(cards = syntheticCards),
            existingPool = existingPool,
            searchPlay = searchPlay,
            lookupPackage = lookupPackage,
            maxCards = syntheticCards.size,
            maxStories = 0
        )

        val resolvedByKey = HashMap<String, AppInfo>(resolvedBatch.cards.size)
        val resolvedByNormTitle = HashMap<String, AppInfo>(resolvedBatch.cards.size)
        for (matched in resolvedBatch.cards) {
            resolvedByKey[matched.apple.headline] = matched.playApp
            val normT = CrossMatchResolver.normalizeTitle(matched.apple.appName)
            if (normT.isNotEmpty()) {
                resolvedByNormTitle.putIfAbsent(normT, matched.playApp)
            }
        }

        fun lookupResolved(lk: AppleTodayStoryLockup): AppInfo? {
            return resolvedByKey[lockupKey(lk)]
                ?: resolvedByNormTitle[CrossMatchResolver.normalizeTitle(lk.appName)]
        }

        val seenSingleKeys = HashSet<String>()
        val resultShelves = ArrayList<MatchedTodayShelf>(shelves.size)
        for (shelf in shelves) {
            val resolvedCards = ArrayList<MatchedTodayShelfCard>(shelf.cards.size)
            for (card in shelf.cards) {
                when (card.kind) {
                    AppleTodayCardKind.SINGLE_ARTWORK -> {
                        if (card.artworkUrl.isBlank()) continue
                        val lk = card.lockups.firstOrNull() ?: continue
                        val app = lookupResolved(lk) ?: continue
                        val dedupKey = "${app.packageName}|${card.title.trim().lowercase(Locale.US)}"
                        if (!seenSingleKeys.add(dedupKey)) continue
                        resolvedCards += MatchedTodayShelfCard(
                            raw = card,
                            app = app,
                            apps = emptyList()
                        )
                    }
                    AppleTodayCardKind.MULTI_APP_LIST -> {
                        val matchedApps = card.lockups
                            .take(listCandidateLimit)
                            .mapNotNull(::lookupResolved)
                            .filter { !it.iconUrl.isNullOrBlank() }
                            .distinctBy { it.packageName }
                        if (matchedApps.size < 3) continue
                        resolvedCards += MatchedTodayShelfCard(
                            raw = card,
                            app = null,
                            apps = matchedApps
                        )
                    }
                    AppleTodayCardKind.ICON_RIVER_CHART -> {
                        val matchedApps = card.lockups
                            .take(riverCandidateLimit)
                            .mapNotNull(::lookupResolved)
                            .filter { !it.iconUrl.isNullOrBlank() }
                            .distinctBy { it.packageName }
                        if (matchedApps.size < 6) continue
                        resolvedCards += MatchedTodayShelfCard(
                            raw = card,
                            app = null,
                            apps = matchedApps
                        )
                    }
                    AppleTodayCardKind.EDITORIAL_MULTI_APP_HERO -> {
                        if (card.artworkUrl.isBlank()) continue
                        val matchedApps = card.lockups
                            .take(10)
                            .mapNotNull(::lookupResolved)
                            .filter { !it.iconUrl.isNullOrBlank() }
                            .distinctBy { it.packageName }
                        if (matchedApps.size < 2) continue
                        resolvedCards += MatchedTodayShelfCard(
                            raw = card,
                            app = null,
                            apps = matchedApps
                        )
                    }
                    AppleTodayCardKind.STREAMING_POSTER_RIVER -> {
                        if (card.posterArtworks.size < 4) continue
                        val lk = card.lockups.firstOrNull() ?: continue
                        val app = lookupResolved(lk) ?: continue
                        val dedupKey = "${app.packageName}|${card.title.trim().lowercase(Locale.US)}"
                        if (!seenSingleKeys.add(dedupKey)) continue
                        resolvedCards += MatchedTodayShelfCard(
                            raw = card,
                            app = app,
                            apps = emptyList()
                        )
                    }
                }
            }
            if (resolvedCards.isNotEmpty()) {
                resultShelves += MatchedTodayShelf(
                    shelfIndex = shelf.shelfIndex,
                    title = shelf.title,
                    subtitle = shelf.subtitle,
                    cards = resolvedCards
                )
            }
        }
        resultShelves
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
                            if (pkg.isNotBlank() && isCacheFresh(ts, currentMs, isMiss = pkg == MISS_SENTINEL)) {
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
                    if (!isCacheFresh(entry.cachedAtMs, currentMs, isMiss = entry.packageName == MISS_SENTINEL)) continue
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

    private fun isCacheFresh(cachedAtMs: Long, currentMs: Long, isMiss: Boolean = false): Boolean {
        val ttl = if (isMiss) MISS_TTL_MS else CACHE_TTL_MS
        return cachedAtMs > 0L && currentMs >= cachedAtMs && (currentMs - cachedAtMs) < ttl
    }

    companion object {
        private const val TAG = "AppleTodayEditorial"
        private const val META_SCHEMA_KEY = "__schemaVersion"
        private const val CACHE_SCHEMA_VERSION = 3
        private const val META_LOCALE_KEY = "__localeContext"
        private const val CACHE_FILE_NAME = "apple_today_crossmatch_v3.json"
        const val CACHE_TTL_MS = 7L * 24L * 60L * 60L * 1000L
        const val MISS_TTL_MS = 6L * 60L * 60L * 1000L
        const val MISS_SENTINEL = "__MISS__"
        private const val MAX_CONCURRENT_SEARCHES = 6
        private const val PER_ITEM_TIMEOUT_MS = 8_000L
        private const val BATCH_RESOLVE_TIMEOUT_MS = 24_000L

        private val IOS_TO_ANDROID_PACKAGE_ALIASES: Map<String, String> = mapOf(
            "com.openai.chat" to "com.openai.chatgpt",
            "com.burbn.instagram" to "com.instagram.android",
            "com.atebits.Tweetie2" to "com.twitter.android",
            "com.toyopagroup.picaboo" to "com.snapchat.android",
            "com.google.ios.youtube" to "com.google.android.youtube",
            "com.google.Gemini" to "com.google.android.apps.bard",
            "com.facebook.Facebook" to "com.facebook.katana",
            "net.whatsapp.WhatsApp" to "com.whatsapp",
            "com.spotify.client" to "com.spotify.music",
            "com.roblox.robloxmobile" to "com.roblox.client",
            "com.duolingo.DuolingoMobile" to "com.duolingo",
            "com.linkedin.LinkedIn" to "com.linkedin.android"
        )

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
            val isExactTitle = isExactNormalizedOrBaseTitleMatch(appleTitle, candidate.name)
            return when {
                candidateIsGame -> {
                    if (genreKind == AppleTodayGenreKind.NON_GAME_APP && !isGameHint) {
                        false
                    } else if (isExactTitle) {
                        true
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
                    } else if (isExactTitle) {
                        true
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

        private fun normalizeForExactCompare(raw: String): String =
            raw.replace('\u00A0', ' ')
                .replace("®", "")
                .replace("™", "")
                .replace("©", "")
                .replace('’', '\'')
                .lowercase(Locale.US)
                .replace(Regex("[^\\p{L}\\p{N}\\s]+"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()

        private fun baseTitleForCompare(raw: String): String {
            val cleaned = raw.replace('\u00A0', ' ')
                .replace("®", "")
                .replace("™", "")
                .replace("©", "")
            val head = cleaned.split(Regex("[:|\\-–—,]"), limit = 2).firstOrNull().orEmpty()
            return normalizeForExactCompare(head)
        }

        private fun isExactNormalizedOrBaseTitleMatch(appleTitle: String, playTitle: String): Boolean {
            val aFull = normalizeForExactCompare(appleTitle)
            val pFull = normalizeForExactCompare(playTitle)
            if (aFull.isBlank() || pFull.isBlank()) return false
            if (aFull == pFull) return true
            val aBase = baseTitleForCompare(appleTitle)
            val pBase = baseTitleForCompare(playTitle)
            if (aBase.length >= 3 && pBase.length >= 3 && aBase == pBase) return true
            if (aBase.length >= 4 && aBase == pFull) return true
            if (pBase.length >= 4 && pBase == aFull) return true
            return false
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

            val exactVerifiedFallback = verified
                .filter { isExactNormalizedOrBaseTitleMatch(appleTitle, it.name) }
                .maxByOrNull { showcasePopularityScore(it) }

            return when {
                genreKind == AppleTodayGenreKind.GAME || (isGameHint && gamePool.isNotEmpty()) ->
                    GameCrossMatchResolver.findBestMatch(appleTitle, appleDeveloper, iosBundleId, gamePool)
                        ?: gamePool.filter { isExactNormalizedOrBaseTitleMatch(appleTitle, it.name) }
                            .maxByOrNull { showcasePopularityScore(it) }
                        ?: CrossMatchResolver.findBestMatch(appleTitle, appleDeveloper, iosBundleId, appPool)
                        ?: exactVerifiedFallback
                genreKind == AppleTodayGenreKind.NON_GAME_APP ->
                    CrossMatchResolver.findBestMatch(appleTitle, appleDeveloper, iosBundleId, appPool)
                        ?: exactVerifiedFallback
                else -> {
                    val bestApp = CrossMatchResolver.findBestMatch(appleTitle, appleDeveloper, iosBundleId, appPool)
                    val bestGame = GameCrossMatchResolver.findBestMatch(appleTitle, appleDeveloper, iosBundleId, gamePool)
                    when {
                        bestApp != null && bestGame != null ->
                            if (showcasePopularityScore(bestGame) > showcasePopularityScore(bestApp)) bestGame else bestApp
                        bestApp != null -> bestApp
                        bestGame != null -> bestGame
                        else -> exactVerifiedFallback
                    }
                }
            }
        }

        private fun normalizeAppleSearchTitle(raw: String): String {
            return raw
                .replace('\u00A0', ' ')
                .replace("®", "")
                .replace("™", "")
                .replace("©", "")
                .replace(Regex("[:|\\-–—•]+"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
        }

        private fun buildSearchQueries(
            appName: String,
            developerName: String
        ): List<String> {
            val fullNormalized = normalizeAppleSearchTitle(appName)
            val baseBeforeDelimiter = appName
                .replace("®", "")
                .replace("™", "")
                .replace("©", "")
                .split(Regex("[:|\\-–—]"), limit = 2)
                .firstOrNull()
                ?.replace(Regex("\\s+"), " ")
                ?.trim()
                .orEmpty()
            val shortTitle = normalizeAppleSearchTitle(cleanDisplayName(appName)).ifBlank { fullNormalized }

            val queries = ArrayList<String>(4)
            if (fullNormalized.isNotBlank()) queries += fullNormalized
            if (shortTitle.isNotBlank() && !shortTitle.equals(fullNormalized, ignoreCase = true)) {
                queries += shortTitle
            }
            if (baseBeforeDelimiter.length >= 3 &&
                !baseBeforeDelimiter.equals(fullNormalized, ignoreCase = true) &&
                !baseBeforeDelimiter.equals(shortTitle, ignoreCase = true)
            ) {
                queries += baseBeforeDelimiter
            }
            val devBrand = extractDisplayDevBrand(developerName)
            val primaryForDev = baseBeforeDelimiter.takeIf { it.length >= 3 } ?: shortTitle
            if (devBrand != null && devBrand.length >= 3 && primaryForDev.isNotBlank()) {
                if (!primaryForDev.lowercase(Locale.US).contains(devBrand.lowercase(Locale.US))) {
                    queries += "$devBrand $primaryForDev"
                }
            }
            return queries.distinct().take(4)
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
