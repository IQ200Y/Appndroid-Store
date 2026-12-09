package com.ios27.appstore.data.model

import androidx.compose.runtime.Immutable
import java.util.Locale
import kotlin.math.ln

/**
 * Global data model contract (v1.0) plus additive real-metadata fields from
 * CONTRACT_ADDENDUM v2. All original fields/defaults are preserved so every
 * named-arg construction site keeps compiling.
 */

enum class InstallState { GET, OPEN, UPDATE, CLOUD, DOWNLOADING, INSTALLING, ERROR }

/**
 * Immutable list wrapper marked `@Immutable` so Compose treats shelf/feed lists as
 * strongly stable across fast LazyColumn and HorizontalPager scrolling.
 */
@Immutable
class ImmutableList<out T>(
    private val items: List<T> = emptyList()
) : AbstractList<T>(), RandomAccess {
    override val size: Int get() = items.size
    override fun get(index: Int): T = items[index]
}

fun <T> emptyImmutableList(): ImmutableList<T> = ImmutableList(emptyList())

fun <T> List<T>.toImmutableList(): ImmutableList<T> =
    if (this is ImmutableList<T>) this else ImmutableList(this.toList())

/**
 * A real review. F-Droid/IzzyOnDroid expose no user reviews, so this list stays
 * empty unless a real rating source is added later. Never fabricate entries.
 */
@Immutable
data class AppReview(
    val author: String,
    val rating: Float,
    val body: String,
    val date: String,
    val source: String
)

@Immutable
data class AppInfo(
    val packageName: String,
    val name: String,
    val developer: String = "",
    val iconUrl: String? = null,
    val featuredImageUrl: String? = null,
    /** Official Google Play studio feature graphic (`headerImage` / `imageType = 2`, 1024×500). */
    val featureGraphicUrl: String? = null,
    val screenshots: List<String> = emptyList(),
    val summary: String = "",
    val description: String = "",
    val changelog: String = "",
    val versionName: String = "",
    val versionCode: Long = 0L,
    val sizeBytes: Long = 0L,
    val rating: Float = 0f,
    val ratingCount: Long = 0L,
    val category: String = "",
    val ageRating: String = "4+",
    val chartRank: Int = 0,
    val languages: String = "EN",
    val permissions: List<String> = emptyList(),
    val apkUrl: String? = null,
    val apkName: String = "",
    val source: String = "fdroid",
    val updatedAt: Long = 0L,
    val isInstalled: Boolean = false,
    val installState: InstallState = InstallState.GET,
    // ---- additive real metadata (addendum v2) ----
    val githubStars: Long = 0L,
    val githubForks: Long = 0L,
    val downloadCount: Long = 0L,
    val hasRealRatings: Boolean = false,
    val ratingHistogram: List<Int> = emptyList(),   // index 0 = 5 stars ... index 4 = 1 star
    val reviews: List<AppReview> = emptyList(),
    val metadataSource: String = "",
    // ---- real Google Play pricing (populated only from live Play data) ----
    // isFree=true + null prices is the honest default for every non-Play / unknown app.
    val isFree: Boolean = true,
    /** Play-formatted current price, e.g. "$6.99". Null when Play gave no price. */
    val formattedPrice: String? = null,
    /** Genuine Play full/base price when on sale, e.g. "$9.99". Null otherwise. */
    val originalPrice: String? = null,
    /** True when a paid app is currently 100% off (current price Free, full price shown). */
    val isFullDiscountFree: Boolean = false,
    /** Raw Play Offer price in micros (e.g., 1_500_000_000L for IQD 1,500; 0 when free/unknown). */
    val rawPriceMicros: Long = 0L,
    /** ISO-4217 currency code from Play Offer (e.g., "IQD", "USD"); null when unverified. */
    val rawCurrencyCode: String? = null,
    /** Raw Play Offer full/base price in micros when on sale; null otherwise. */
    val rawOriginalPriceMicros: Long? = null,
    // ---- honest Play monetization / ad signals (null = unverified) ----
    val containsAds: Boolean? = null,
    val offersIap: Boolean? = null,
    val isOwnedPaidApp: Boolean = false
)

private fun normalizeImageScheme(url: String): String {
    val trimmed = url.trim()
    if (trimmed.isEmpty()) return trimmed
    return when {
        trimmed.startsWith("//") -> "https:$trimmed"
        trimmed.startsWith("http://", ignoreCase = true) -> "https://${trimmed.substring(7)}"
        else -> trimmed
    }
}

private fun isPlayCdnUrl(url: String): Boolean =
    url.contains("googleusercontent.com", ignoreCase = true) ||
        url.contains("ggpht.com", ignoreCase = true)

private fun isPlayParamToken(path: String, start: Int, end: Int): Boolean {
    val len = end - start
    if (len <= 0) return false
    val first = path[start]
    val lowerFirst = if (first in 'A'..'Z') (first.code + 32).toChar() else first
    // Numeric FIFE parameters: w..., h..., s..., l..., v..., b..., e..., r...
    if ((lowerFirst == 'w' || lowerFirst == 'h' || lowerFirst == 's' ||
            lowerFirst == 'l' || lowerFirst == 'v' || lowerFirst == 'b' ||
            lowerFirst == 'e' || lowerFirst == 'r') && len >= 2
    ) {
        var allDigits = true
        for (idx in (start + 1) until end) {
            if (path[idx] !in '0'..'9') {
                allDigits = false
                break
            }
        }
        if (allDigits) return true
    }
    if (len == 1) {
        return lowerFirst == 'c' || lowerFirst == 'k' || lowerFirst == 'p' ||
            lowerFirst == 'n' || lowerFirst == 'd' || lowerFirst == 'o' || lowerFirst == 'a'
    }
    if (len == 2) {
        val second = path[start + 1]
        val lowerSecond = if (second in 'A'..'Z') (second.code + 32).toChar() else second
        return when {
            lowerFirst == 'r' && (lowerSecond == 'w' || lowerSecond == 'j' || lowerSecond == 'p' || lowerSecond == 'g' || lowerSecond == 'h') -> true
            lowerFirst == 'n' && (lowerSecond == 'o' || lowerSecond == 'u' || lowerSecond == 's' || lowerSecond == 'd' || lowerSecond == 't') -> true
            lowerFirst == 'm' && (lowerSecond == 'o' || lowerSecond == 'v') -> true
            lowerFirst == 'f' && (lowerSecond == 'v' || lowerSecond == 'h' || lowerSecond == 't') -> true
            lowerFirst == 'c' && (lowerSecond == 'c' || lowerSecond == 'i') -> true
            lowerFirst == 'p' && (lowerSecond == 'p' || lowerSecond == 'f' || lowerSecond == 'd' || lowerSecond == 'a') -> true
            lowerFirst == 'i' && (lowerSecond == 'p' || lowerSecond == 'v') -> true
            lowerFirst == 's' && lowerSecond == 'm' -> true
            else -> false
        }
    }
    return false
}

private fun stripPlaySizeSuffixOnce(path: String): String {
    val lastSlash = path.lastIndexOf('/')
    val eq = path.lastIndexOf('=')
    if (eq < 0 || eq <= lastSlash || eq + 1 >= path.length) return path
    val len = path.length
    var i = eq + 1
    while (i < len) {
        val segStart = i
        while (i < len && path[i] != '-') i++
        if (!isPlayParamToken(path, segStart, i)) return path
        if (i < len && path[i] == '-') {
            i++
            if (i >= len) return path
        }
    }
    return path.substring(0, eq)
}

/**
 * Strips any Google Play CDN resize/crop/format suffix (`=w...`, `=h...`, `=s...`,
 * `=rw`, `=rj`, `-c`, `-k`, `-no`, `-p`, etc.) occurring after the last `/`
 * from [path] without allocating a `RegexMatcher`.
 */
private fun stripPlaySizeSuffix(path: String): String {
    var current = path
    while (true) {
        val stripped = stripPlaySizeSuffixOnce(current)
        if (stripped == current) return current
        current = stripped
    }
}

private fun transformPlayCdnUrl(url: String, targetSuffix: String?): String {
    val trimmed = url.trim()
    if (trimmed.isEmpty()) return trimmed
    if (!isPlayCdnUrl(trimmed)) {
        return if (trimmed.startsWith("//")) "https:$trimmed" else trimmed
    }
    val normalized = normalizeImageScheme(trimmed)
    val queryIdx = normalized.indexOf('?')
    val path = if (queryIdx >= 0) normalized.substring(0, queryIdx) else normalized
    val query = if (queryIdx >= 0) normalized.substring(queryIdx) else ""
    val base = stripPlaySizeSuffix(path)
    return if (targetSuffix != null) "$base$targetSuffix$query" else "$base$query"
}

/**
 * Upgrades Google Play CDN image URLs (`lh3.googleusercontent.com` /
 * `play-lh.googleusercontent.com`) from small thumbnails (`=w240`, `=h310`, `=s128`,
 * `=w512-h288-c-rw`, etc.) to crisp WebP parameters: `=s256-rw` for app icons
 * (`targetWidth <= 512`) and `=w1280-rw` (preserving natural aspect ratio)
 * for large banners, feature graphics, and screenshots.
 */
fun upgradePlayImageUrl(url: String, targetWidth: Int): String =
    transformPlayCdnUrl(url, if (targetWidth <= 512) "=s256-rw" else "=w1280-rw")

/**
 * Returns a non-WebP Google Play CDN image URL (`=s256` or `=w1280` without `-rw`)
 * preserving native aspect ratio as Fallback 1 if WebP decoding fails.
 */
fun nonWebpPlayImageUrl(url: String, targetWidth: Int): String =
    transformPlayCdnUrl(url, if (targetWidth <= 512) "=s256" else "=w1280")

/**
 * Strips any Google Play CDN resize suffix (`=s256-rw`, `=h310`, `=w1280-rw`, etc.)
 * to yield the raw un-suffixed Play asset URL as Fallback 2 if resized URLs fail.
 */
fun rawPlayImageUrl(url: String): String =
    transformPlayCdnUrl(url, null)

/**
 * True when [app] carries a real, non-icon official Google Play studio
 * `featureGraphicUrl` (`headerImage` / `1024×500`).
 */
fun hasFeatureGraphic(app: AppInfo): Boolean =
    !app.featureGraphicUrl.isNullOrBlank() && !samePlayAsset(app.featureGraphicUrl, app.iconUrl)

private val NON_GAME_BLOCKED_CATEGORIES = setOf(
    "VIDEO_PLAYERS",
    "VIDEO_PLAYERS_AND_EDITORS",
    "ENTERTAINMENT",
    "SPORTS",
    "NEWS_AND_MAGAZINES",
    "SHOPPING",
    "FINANCE",
    "BUSINESS",
    "PRODUCTIVITY",
    "TOOLS",
    "HEALTH_AND_FITNESS",
    "MEDICAL",
    "LIFESTYLE",
    "FOOD_AND_DRINK",
    "TRAVEL_AND_LOCAL",
    "COMMUNICATION",
    "SOCIAL",
    "PHOTOGRAPHY",
    "MUSIC_AND_AUDIO",
    "BOOKS_AND_REFERENCE",
    "WEATHER",
    "MAPS_AND_NAVIGATION",
    "AUTO_AND_VEHICLES",
    "DATING",
    "HOUSE_AND_HOME",
    "PARENTING",
    "PERSONALIZATION",
    "BEAUTY",
    "LIBRARIES_AND_DEMO",
    "EVENTS",
    "COMICS",
    "ART_AND_DESIGN",
    "EDUCATION",
    "FAMILY"
)

private val PLAY_GAME_DISPLAY_SUBCATEGORIES = setOf(
    "ARCADE",
    "ACTION",
    "ADVENTURE",
    "BOARD",
    "CARD",
    "CASINO",
    "CASUAL",
    "EDUCATIONAL GAMES",
    "PUZZLE",
    "RACING",
    "ROLE PLAYING",
    "ROLE-PLAYING",
    "SIMULATION",
    "STRATEGY",
    "TRIVIA",
    "WORD",
    "ACTION & ADVENTURE"
)

private val NON_GAME_PACKAGE_TOKENS = listOf(
    "espn",
    "dazn",
    "sofascore",
    "youtube",
    "netflix",
    "hulu",
    "disneyplus",
    "twitch.tv",
    "peacock",
    "paramount",
    "primevideo",
    "hotstar",
    "livescore",
    "flashscore",
    "fotmob",
    "bleacherreport",
    "fubo",
    "sling",
    "underdog",
    "prizepicks",
    "draftkings",
    "fanduel",
    "parlay",
    "sportsbook",
    "betmgm",
    "caesars",
    "betrivers",
    "bet365",
    "betway",
    "pointsbet",
    "82-0",
    "sleeper",
    "com.oculus",
    "oculus.twilight",
    "meta.horizon",
    "com.playstation.mobile",
    "com.microsoft.xboxone.smartglass",
    "com.valvesoftware.steamlink",
    "com.nvidia.geforcenow",
    "com.epicgames.portal",
    "taptap"
)

private val NON_GAME_NAME_TOKENS = listOf(
    "daily fantasy",
    "sportsbook",
    "sports, games & rips",
    "82-0",
    "meta horizon",
    "playstation app",
    "xbox game pass",
    "steam link",
    "geforce now",
    "vr companion"
)

private fun isGameCategoryOnly(category: String): Boolean {
    val trimmed = category.trim()
    if (trimmed.isEmpty()) return false
    if (trimmed.startsWith("GAME_", ignoreCase = true)) return true
    if (trimmed.equals("GAME", ignoreCase = true) || trimmed.equals("GAMES", ignoreCase = true)) return true
    val rawCat = trimmed.uppercase(Locale.US)
    if (rawCat in NON_GAME_BLOCKED_CATEGORIES) return false
    val normalized = rawCat.replace('_', ' ')
    if (normalized in PLAY_GAME_DISPLAY_SUBCATEGORIES) return true
    return normalized.contains("GAME")
}

/**
 * Strict Games-only gate for the Arcade showcase and live game category filters.
 * Accepts genuine Google Play game categories (`GAME_*`) or explicit game
 * classifications while rejecting video players, entertainment apps, live sports
 * streamers/scoreboards (ESPN, DAZN, Sofascore, YouTube TV/Kids), DFS wagering apps, etc.
 */
fun isGameOnly(app: AppInfo): Boolean {
    if (!isGameCategoryOnly(app.category)) return false
    val pkg = app.packageName.lowercase(Locale.US)
    for (i in NON_GAME_PACKAGE_TOKENS.indices) {
        if (pkg.contains(NON_GAME_PACKAGE_TOKENS[i])) return false
    }
    val titleLower = app.name.lowercase(Locale.US)
    for (i in NON_GAME_NAME_TOKENS.indices) {
        if (titleLower.contains(NON_GAME_NAME_TOKENS[i])) return false
    }
    return true
}

/**
 * Returns `true` if two Play/Googleusercontent image URLs reference the same
 * underlying asset regardless of size suffix (`=s512-rw` vs `=w1280-rw`).
 */
fun samePlayAsset(urlA: String?, urlB: String?): Boolean {
    val a = urlA?.trim().orEmpty()
    val b = urlB?.trim().orEmpty()
    if (a.isEmpty() || b.isEmpty()) return false
    val baseA = if (isPlayCdnUrl(a)) {
        rawPlayImageUrl(a).substringBefore('?').trimEnd('/')
    } else {
        normalizeImageScheme(a).substringBefore('=').trimEnd('/')
    }
    val baseB = if (isPlayCdnUrl(b)) {
        rawPlayImageUrl(b).substringBefore('?').trimEnd('/')
    } else {
        normalizeImageScheme(b).substringBefore('=').trimEnd('/')
    }
    return baseA.equals(baseB, ignoreCase = false) && baseA.isNotEmpty()
}

private val SHOVELWARE_AND_TODDLER_TOKENS = listOf(
    "baby",
    "kids 3-",
    "kids 2-",
    "kids 4-",
    "daycare",
    "donut maker",
    "twerk",
    "1000+ games",
    "games in 1",
    "in 1 games",
    "launcher",
    "prank",
    "coloring",
    "toddler",
    "preschool",
    "potty",
    "pregnant",
    "dentist",
    "hair salon",
    "nail salon",
    "ice cream maker",
    "cake maker",
    "pizza maker",
    "babybus",
    "tizi town",
    "wolfoo",
    "cocobi",
    "masha and the bear",
    "peppa"
)

/**
 * General Arcade shelf curation gate: requires [isGameOnly], excludes
 * educational/toddler apps (`GAME_EDUCATIONAL` stays exclusively inside `Family Fun`),
 * and blocks low-tier spam, launcher wrappers, and toddler-bait titles.
 */
fun isGeneralArcadeEligible(app: AppInfo): Boolean {
    if (!isGameOnly(app)) return false
    val rawCat = app.category.trim()
    if (rawCat.equals("GAME_EDUCATIONAL", ignoreCase = true) ||
        rawCat.equals("EDUCATIONAL", ignoreCase = true) ||
        rawCat.equals("EDUCATIONAL GAMES", ignoreCase = true)
    ) {
        return false
    }
    val titleLower = app.name.lowercase(Locale.US)
    val pkgLower = app.packageName.lowercase(Locale.US)
    for (i in SHOVELWARE_AND_TODDLER_TOKENS.indices) {
        val token = SHOVELWARE_AND_TODDLER_TOKENS[i]
        if (titleLower.contains(token) || pkgLower.contains(token)) return false
    }
    return true
}

/** Normalizes any game's category string into a canonical `GAME_*` genre token. */
fun canonicalGameGenre(app: AppInfo): String {
    val raw = app.category.trim().uppercase().replace(' ', '_')
    return when {
        raw.startsWith("GAME_") -> raw
        raw == "GAME" || raw == "GAMES" || raw.isBlank() -> "GAME_ARCADE"
        raw == "ROLE-PLAYING" || raw == "ROLE_PLAYING" -> "GAME_ROLE_PLAYING"
        else -> "GAME_$raw"
    }
}

/**
 * Computes a mainstream credibility & popularity score using real Google Play
 * download counts, review counts, rating quality, and live chart rank.
 */
fun showcasePopularityScore(app: AppInfo): Double {
    val installsScore = ln(app.downloadCount.coerceAtLeast(0L) + 1.0) * 1.8
    val reviewsScore = ln(app.ratingCount.coerceAtLeast(0L) + 1.0) * 1.4
    val ratingScore = when {
        app.hasRealRatings && app.rating >= 4.2f -> (app.rating - 3.8f) * 6.0
        app.hasRealRatings && app.rating < 4.0f -> -8.0
        else -> 0.0
    }
    val chartBoost = if (app.chartRank in 1..25) (26 - app.chartRank) * 0.25 else 0.0
    return installsScore + reviewsScore + ratingScore + chartBoost
}

/**
 * High-bar showcase quality gate for Hero, Game Spotlight, Featured Games,
 * Popular Games, Game of the Day, and Beloved Classics.
 */
fun isShowcaseQualityGame(app: AppInfo): Boolean {
    if (!isGeneralArcadeEligible(app)) return false
    if (app.iconUrl.isNullOrBlank()) return false
    return if (app.hasRealRatings) app.rating >= 4.2f else app.chartRank in 1..20
}

private val SHOWCASE_BROAD_BUCKETS: List<Set<String>> = listOf(
    setOf("GAME_ACTION"),
    setOf("GAME_ADVENTURE"),
    setOf("GAME_STRATEGY", "GAME_ROLE_PLAYING"),
    setOf("GAME_ARCADE", "GAME_PUZZLE"),
    setOf("GAME_RACING", "GAME_SPORTS")
)

/**
 * Selects up to [count] high-quality games with strict genre diversity so no single
 * genre (e.g. `GAME_RACING`) can monopolize any showcase carousel or stage.
 */
fun selectDiverseGenreGames(
    candidates: List<AppInfo>,
    count: Int,
    maxPerGenre: Int = 1,
    excludedPackages: Set<String> = emptySet(),
    excludedGenres: Set<String> = emptySet()
): List<AppInfo> {
    if (count <= 0) return emptyList()
    val pool = candidates
        .filter { it.packageName !in excludedPackages }
        .distinctBy { it.packageName }
    if (pool.isEmpty()) return emptyList()

    val selected = ArrayList<AppInfo>(count)
    val selectedPkgs = HashSet<String>(excludedPackages)
    val genreCounts = HashMap<String, Int>()
    excludedGenres.forEach { genreCounts[it] = maxPerGenre }

    fun canPick(app: AppInfo): Boolean {
        if (app.packageName in selectedPkgs) return false
        val genre = canonicalGameGenre(app)
        return (genreCounts[genre] ?: 0) < maxPerGenre
    }

    fun pick(app: AppInfo) {
        selected += app
        selectedPkgs += app.packageName
        val genre = canonicalGameGenre(app)
        genreCounts[genre] = (genreCounts[genre] ?: 0) + 1
    }

    // Pass 1: rotate across the 5 broad editorial genre families (1 per family)
    for (bucket in SHOWCASE_BROAD_BUCKETS) {
        if (selected.size >= count) break
        val match = pool.firstOrNull { app ->
            canonicalGameGenre(app) in bucket && canPick(app)
        }
        if (match != null) pick(match)
    }

    // Pass 2: fill any remaining slots from unused canonical genres strictly honoring maxPerGenre
    for (app in pool) {
        if (selected.size >= count) break
        if (canPick(app)) pick(app)
    }

    return selected
}

private val BOILERPLATE_SUMMARY_PREFIXES = listOf(
    "join ", "millions of", "play the", "welcome to", "download ", "experience ", "best ", "new ", "#1", "get "
)

/** Formats a canonical `GAME_*` genre into a clean human label (`Action`, `Role Playing`). */
fun formatGameGenreLabel(rawCategory: String): String {
    val clean = rawCategory.trim()
        .removePrefix("GAME_")
        .removePrefix("game_")
        .replace('_', ' ')
        .trim()
    if (clean.isBlank() || clean.equals("game", true) || clean.equals("games", true)) return "Games"
    return clean.lowercase(Locale.US)
        .split(' ')
        .filter { it.isNotBlank() }
        .joinToString(" ") { word ->
            word.replaceFirstChar { ch -> ch.uppercase(Locale.US) }
        }
}

/**
 * Clean 1-line shelf row subtitle (`Genre • ★ 4.7` or ultra-concise <=28-char tagline),
 * eliminating truncated multi-line marketing blurbs.
 */
fun formatArcadeRowSubtitle(app: AppInfo): String {
    val genre = formatGameGenreLabel(app.category)
    val rawSummary = app.summary.trim()
    val conciseSummary = rawSummary.takeIf { s ->
        s.length in 6..28 &&
            !s.equals(app.name, ignoreCase = true) &&
            !s.contains("...") &&
            !s.contains("…") &&
            BOILERPLATE_SUMMARY_PREFIXES.none { p -> s.startsWith(p, ignoreCase = true) }
    }
    if (conciseSummary != null) return conciseSummary

    val ratingSuffix = if (app.hasRealRatings && app.rating >= 3.5f) {
        " • ★ ${String.format(Locale.US, "%.1f", app.rating)}"
    } else ""
    val adFreeTag = if (
        app.source.equals("play", ignoreCase = true) &&
        app.sizeBytes > 0L &&
        app.containsAds == false &&
        app.offersIap == false
    ) {
        " • Ad-Free"
    } else ""
    return "$genre$ratingSuffix$adFreeTag"
}

private val FRANCHISE_VARIANT_WORDS = arrayOf(
    "max", "lite", "hd", "global", "mini", "plus", "pro", "beta", "classic", "india", "kr", "vn", "tw", "sea"
)

private fun isAsciiWordChar(c: Char): Boolean =
    c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '_'

private fun isFranchiseVariantWord(s: String, start: Int, end: Int): Boolean {
    val len = end - start
    if (len < 2 || len > 7) return false
    for (token in FRANCHISE_VARIANT_WORDS) {
        if (token.length == len && s.regionMatches(start, token, 0, len, ignoreCase = true)) {
            return true
        }
    }
    return false
}

/**
 * Normalizes a game title to its base franchise key so regional/MAX/Lite
 * duplicates (e.g. `Free Fire: Storm Arena` and `Free Fire MAX: Storm Arena`)
 * collapse cleanly while distinct games (`Clash of Clans` vs `Clash Royale`) remain separate.
 */
fun canonicalFranchiseKey(name: String): String {
    val head = name.substringBefore(':')
        .substringBefore(" - ")
        .substringBefore(" – ")
        .substringBefore(" — ")
        .trim()
        .removePrefix("Garena ")
        .removePrefix("garena ")
    val sb = StringBuilder(head.length)
    var needSpace = false
    var i = 0
    val len = head.length
    while (i < len) {
        val c = head[i]
        if (isAsciiWordChar(c)) {
            val start = i
            while (i < len && isAsciiWordChar(head[i])) i++
            if (isFranchiseVariantWord(head, start, i)) {
                if (sb.isNotEmpty()) needSpace = true
            } else {
                for (j in start until i) {
                    val ch = head[j]
                    val low = when {
                        ch in 'A'..'Z' -> (ch.code + 32).toChar()
                        ch in 'a'..'z' || ch in '0'..'9' -> ch
                        else -> {
                            if (sb.isNotEmpty()) needSpace = true
                            continue
                        }
                    }
                    if (needSpace && sb.isNotEmpty()) {
                        sb.append(' ')
                    }
                    needSpace = false
                    sb.append(low)
                }
            }
        } else {
            if (sb.isNotEmpty()) needSpace = true
            i++
        }
    }
    return if (sb.length >= 4) sb.toString() else name.trim().lowercase(Locale.US)
}

private fun isVariantEditionTitle(name: String): Boolean {
    val head = name.substringBefore(':')
    var i = 0
    val len = head.length
    while (i < len) {
        if (isAsciiWordChar(head[i])) {
            val start = i
            while (i < len && isAsciiWordChar(head[i])) i++
            if (isFranchiseVariantWord(head, start, i)) return true
        } else {
            i++
        }
    }
    return false
}

/**
 * Deduplicates near-identical franchise/regional variants (e.g. `Free Fire` +
 * `Free Fire MAX`) within a shelf, keeping the primary highest-rated entry in
 * original shelf order.
 */
fun deduplicateFranchiseVariants(apps: List<AppInfo>): List<AppInfo> {
    if (apps.size <= 1) return apps
    val result = ArrayList<AppInfo>(apps.size)
    val indexByKey = HashMap<String, Int>(apps.size)
    for (app in apps) {
        val key = canonicalFranchiseKey(app.name)
        val existingIdx = indexByKey[key]
        if (existingIdx == null) {
            indexByKey[key] = result.size
            result += app
        } else {
            val current = result[existingIdx]
            val currentIsVariant = isVariantEditionTitle(current.name)
            val candidateIsVariant = isVariantEditionTitle(app.name)
            val preferCandidate = when {
                currentIsVariant && !candidateIsVariant -> true
                !currentIsVariant && candidateIsVariant -> false
                else -> app.rating > current.rating + 0.15f ||
                    (app.rating >= current.rating - 0.05f &&
                        showcasePopularityScore(app) > showcasePopularityScore(current) + 2.0)
            }
            if (preferCandidate) {
                result[existingIdx] = app
            }
        }
    }
    return result
}

private val GENRE_HEADLINE_POOLS: Map<String, List<String>> = mapOf(
    "GAME_ACTION" to listOf(
        "Fast-paced action & combat",
        "High-stakes squad showdowns",
        "Jump straight into battle",
        "Tactical firefights on the go"
    ),
    "GAME_ADVENTURE" to listOf(
        "Explore vast new worlds",
        "Chart your own adventure",
        "Epic journeys await inside",
        "Discover realms with friends"
    ),
    "GAME_RACING" to listOf(
        "High-speed arcade racing",
        "Drift through iconic tracks",
        "Push turbo limits every lap"
    ),
    "GAME_SPORTS" to listOf(
        "Compete at the top level",
        "Build your championship squad",
        "Master every match & shot"
    ),
    "GAME_STRATEGY" to listOf(
        "Build, battle, and conquer",
        "Outsmart rivals in real time",
        "Command your ultimate empire"
    ),
    "GAME_ROLE_PLAYING" to listOf(
        "Epic quests & hero strategy",
        "Forge legends across realms",
        "Assemble an unstoppable party"
    ),
    "GAME_PUZZLE" to listOf(
        "Clever puzzles to master",
        "Sharp logic, satisfying clears",
        "Relaxing brainteasers daily"
    ),
    "GAME_WORD" to listOf(
        "Sharp word challenges daily",
        "Expand your vocabulary fast"
    ),
    "GAME_CARD" to listOf(
        "Classic strategy in every hand",
        "Outplay rivals card by card"
    ),
    "GAME_BOARD" to listOf(
        "Timeless tabletop strategy",
        "Roll, trade, and win big"
    ),
    "GAME_SIMULATION" to listOf(
        "Craft and run your own world",
        "Design, build, and thrive"
    ),
    "GAME_CASUAL" to listOf(
        "Instant pick-up-and-play fun",
        "Pure arcade charm in seconds",
        "Quick runs, endless thrills"
    ),
    "GAME_ARCADE" to listOf(
        "Non-stop arcade thrills",
        "Beat your best high score",
        "Pure reflex arcade action"
    )
)

/**
 * Natural, concise iOS-style editorial headline (max 5–6 words) for wide `16:9`
 * showcase cards—never robotic `"Jump into X on Google Play"` template copy.
 */
fun formatArcadeHeadline(app: AppInfo): String =
    formatUniqueArcadeHeadline(app, HashSet())

/**
 * Guarantees every card in a carousel receives a distinct 3–5 word editorial
 * headline (never repeating `"Choice of Over 1 Billion Players"` across cards).
 */
fun formatUniqueArcadeHeadline(app: AppInfo, usedHeadlines: MutableSet<String>): String {
    val firstClause = app.summary
        .trim()
        .split('.', '!', '?', '—', '|', '\n')
        .firstOrNull()
        ?.trim()
        .orEmpty()
    var wordCount = 0
    var inWord = false
    for (ch in firstClause) {
        if (ch.isWhitespace()) {
            inWord = false
        } else if (!inWord) {
            wordCount++
            inWord = true
        }
    }
    val cleanSummaryOk = firstClause.length in 10..40 &&
        wordCount in 2..6 &&
        !firstClause.equals(app.name, ignoreCase = true) &&
        !firstClause.contains("billion", ignoreCase = true) &&
        !firstClause.contains("million", ignoreCase = true) &&
        BOILERPLATE_SUMMARY_PREFIXES.none { firstClause.startsWith(it, ignoreCase = true) }

    if (cleanSummaryOk && usedHeadlines.add(firstClause.lowercase(Locale.US))) {
        return firstClause
    }

    val pool = GENRE_HEADLINE_POOLS[canonicalGameGenre(app)]
        ?: listOf("Top-rated arcade favorite", "Standout play right now", "Fan-favorite mobile hit")
    for (candidate in pool) {
        if (usedHeadlines.add(candidate.lowercase(Locale.US))) {
            return candidate
        }
    }
    val fallback = "Spotlight on ${formatGameGenreLabel(app.category)}"
    usedHeadlines.add(fallback.lowercase(Locale.US))
    return fallback
}

/**
 * Strict Non-Game eligibility gate for the `Apps` tab:
 *  - Rejects all `GAME_*` / game categories and known gaming apps (`isGameOnly`).
 *  - Rejects toddler/shovelware/spam clones and unnamed/iconless entries.
 */
fun isNonGameAppEligible(app: AppInfo, allowKids: Boolean = false): Boolean {
    if (isGameOnly(app)) return false
    val rawCat = app.category.trim()
    if (rawCat.startsWith("GAME_", ignoreCase = true) ||
        rawCat.equals("GAME", ignoreCase = true) ||
        rawCat.equals("GAMES", ignoreCase = true)
    ) {
        return false
    }
    if (app.name.isBlank() || app.name.equals(app.packageName, ignoreCase = true)) return false
    if (app.iconUrl.isNullOrBlank()) return false
    if (app.hasRealRatings && app.rating in 0.1f..3.1f) return false

    val titleLower = app.name.lowercase(Locale.US)
    val pkgLower = app.packageName.lowercase(Locale.US)
    val summaryLower = app.summary.lowercase(Locale.US)
    if (!allowKids) {
        for (i in SHOVELWARE_AND_TODDLER_TOKENS.indices) {
            val token = SHOVELWARE_AND_TODDLER_TOKENS[i]
            if (titleLower.contains(token) || pkgLower.contains(token)) return false
        }
    }
    for (i in NON_GAME_SPAM_TOKENS.indices) {
        val token = NON_GAME_SPAM_TOKENS[i]
        if (titleLower.contains(token) || pkgLower.contains(token) || summaryLower.contains(token)) {
            return false
        }
    }
    return true
}

private val NON_GAME_SPAM_TOKENS = listOf(
    "free diamonds",
    "mod menu",
    "cheat code",
    "skin tool",
    "guide for ",
    "walkthrough for ",
    "prank call",
    "fake call",
    "fart sound",
    "earn money",
    "get paid",
    "get healthy get paid",
    "voice chat room",
    "live streaming",
    "video chat",
    "cash reward",
    "coin identifier",
    "coinscope",
    "coinsnap",
    "coin scanner",
    "ai identifier",
    "make money",
    "real money",
    "paid survey",
    "lucky spin",
    "step counter reward",
    "yoho",
    "mico",
    "bigo live",
    "likee",
    "gem space",
    "tango live",
    "chamet",
    "hago",
    "poppo",
    "livu",
    "ahealth"
)

/**
 * Strips verbose Google Play SEO subtitles after `:`, ` - `, ` — `, ` – `, or ` | `
 * for tight editorial cards & badges (e.g. `"Todoist: To Do List & Calendar"` -> `"Todoist"`).
 */
fun cleanDisplayName(rawName: String): String {
    val trimmed = rawName.trim()
    if (trimmed.isEmpty()) return trimmed
    val head = trimmed
        .substringBefore(':')
        .substringBefore(" - ")
        .substringBefore(" — ")
        .substringBefore(" – ")
        .substringBefore(" | ")
        .trim()
    return if (head.length >= 3 && !head.all { it.isDigit() }) head else trimmed
}

/**
 * High-bar showcase quality gate for Apps Hero Editorial, In-App Event cards,
 * and Editors' Choice Squircle Gallery.
 */
fun isShowcaseQualityApp(app: AppInfo): Boolean {
    if (!isNonGameAppEligible(app)) return false
    return if (app.hasRealRatings) app.rating >= 4.0f else true
}

/** Formats a raw Google Play app category into a clean iOS App Store category label. */
fun formatAppCategoryLabel(rawCategory: String): String {
    val clean = rawCategory.trim()
        .removePrefix("APPLICATION_")
        .removePrefix("APP_")
        .replace("_AND_", " & ")
        .replace('_', ' ')
        .trim()
    if (clean.isBlank() || clean.equals("application", true) || clean.equals("apps", true)) {
        return "Productivity"
    }
    return when (clean.uppercase(Locale.US)) {
        "VIDEO PLAYERS", "VIDEO PLAYERS & EDITORS" -> "Entertainment"
        "PHOTOGRAPHY" -> "Photo & Video"
        "MUSIC & AUDIO" -> "Music"
        "TOOLS" -> "Utilities"
        "COMMUNICATION" -> "Social Networking"
        "BOOKS & REFERENCE" -> "Reference"
        "MAPS & NAVIGATION" -> "Navigation"
        "TRAVEL & LOCAL" -> "Travel"
        "NEWS & MAGAZINES" -> "Magazines & Newspapers"
        else -> clean.lowercase(Locale.US)
            .split(' ')
            .filter { it.isNotBlank() }
            .joinToString(" ") { word ->
                if (word == "&") "&"
                else word.replaceFirstChar { ch -> ch.uppercase(Locale.US) }
            }
            .replace("Socialnetworking", "Social Networking")
    }
}

/**
 * Clean 1-line subtitle for `Apps` 3-row shelves: uses a concise real tagline
 * (`<= 32` chars) when available, otherwise the clean formatted category name.
 */
fun formatAppRowSubtitle(app: AppInfo): String {
    val rawSummary = app.summary.trim()
    val conciseSummary = rawSummary.takeIf { s ->
        s.length in 6..32 &&
            !s.equals(app.name, ignoreCase = true) &&
            !s.contains("...") &&
            !s.contains("…") &&
            BOILERPLATE_SUMMARY_PREFIXES.none { p -> s.startsWith(p, ignoreCase = true) }
    }
    if (conciseSummary != null) return conciseSummary
    return formatAppCategoryLabel(app.category)
}

/**
 * Contextual Apple-style editorial eyebrow for a hero card. Deterministic per
 * story index so a shelf never shows the same tag twice in a row.
 */
fun editorialEyebrow(label: String, app: AppInfo, index: Int = 0): String {
    val upper = label.uppercase()
    return when {
        "UPDATE" in upper -> "MAJOR UPDATE"
        "APP OF THE DAY" in upper && app.changelog.isNotBlank() -> "MAJOR UPDATE"
        "GAME" in upper || app.category.contains("GAME", ignoreCase = true) -> listOf(
            "GAMES WE LOVE", "WHAT WE'RE PLAYING", "INCREDIBLE INDIE"
        )[index % 3]
        "COLLECTION" in upper -> listOf("NOW TRENDING", "HAPPENING NOW")[index % 2]
        else -> listOf("NOW TRENDING", "HAPPENING NOW", "INCREDIBLE INDIE")[index % 3]
    }
}

/**
 * One page of a live, paged catalog feed. [nextPageToken] is null when Play
 * has no further page; callers pass it back to request the next slice.
 */
@Immutable
data class BrowsePage(
    val apps: List<AppInfo> = emptyList(),
    val nextPageToken: String? = null
)

@Immutable
data class EditorialStory(
    val id: String,
    val label: String,            // legacy fallback; [eyebrow] is the visible tag
    val title: String,
    val subtitle: String,
    val backgroundImageUrl: String? = null,
    val app: AppInfo,
    val body: String = "",
    /** Contextual uppercase eyebrow rendered on the hero card. */
    val eyebrow: String = "",
    /** Additional real apps embedded as download strips in the story reader. */
    val relatedApps: List<AppInfo> = emptyList()
)
