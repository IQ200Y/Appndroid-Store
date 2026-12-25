package com.ios27.appstore.data.repository

import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.deduplicateFranchiseVariants
import com.ios27.appstore.data.model.formatAppCategoryLabel
import com.ios27.appstore.data.model.formatGameGenreLabel
import com.ios27.appstore.data.model.isGameOnly
import com.ios27.appstore.data.model.isNonGameAppEligible
import com.ios27.appstore.data.model.isShowcaseQualityApp
import java.util.Locale

enum class ShelfDomainLock {
    GAMES_ONLY,
    APPS_ONLY,
    ANY
}

enum class ShelfPriceLock {
    PAID_ONLY,
    FREE_ONLY,
    ANY
}

/**
 * Immutable relevance specification derived from a shelf's `(feedKey, shelfTitle, isGamesOrArcade, seedApps)`
 * to guarantee every expanded or paginated item genuinely belongs to that shelf.
 */
data class ShelfRelevanceSpec(
    val feedKey: String,
    val shelfTitle: String,
    val domainLock: ShelfDomainLock,
    val priceLock: ShelfPriceLock,
    val familyFriendlyOnly: Boolean,
    val requireShowcaseQuality: Boolean,
    val explicitGenreHints: Set<String>,
    val seedCategories: Set<String>,
    val allowRetailAndUtilityOffTopic: Boolean
)

/**
 * Single reusable relevance gate for sparse shelf expansion and infinite-scroll pagination
 * across `Games`, `Arcade`, `Apps`, `Today`, Categories, and Charts.
 */
object ShelfRelevanceFilter {

    private val FAMILY_SIGNALS = listOf(
        "family", "kids", "children", "toddler", "little", "عائلة", "أطفال", "اطفال"
    )

    private val MATURE_AGE_TOKENS = listOf(
        "16+", "17+", "18+", "mature", "adults only", "ao", "pegi 16", "pegi 18", "usk 16", "usk 18"
    )

    private val NON_FAMILY_CONTENT_TOKENS = listOf(
        "shooter", "sniper", "zombie", "horror", "casino", "poker", "slots", "gambling",
        "betting", "dating", "blood", "gore", "mortal kombat", "call of duty", "pubg",
        "free fire", "dead by daylight", "hitman", "resident evil", "gta", "grand theft auto",
        "warzone", "combat master", "blackjack", "roulette", "texas holdem"
    )

    private val EXPLICIT_GENRE_KEYWORDS: Map<String, Set<String>> = mapOf(
        "puzzle" to setOf("puzzle", "game_puzzle", "board", "game_board", "word", "game_word", "trivia"),
        "strategy" to setOf("strategy", "game_strategy", "tactical", "tower defense"),
        "racing" to setOf("racing", "game_racing", "driving", "motorsport", "car"),
        "action" to setOf("action", "game_action", "adventure", "game_adventure", "fighting"),
        "rpg" to setOf("role playing", "game_role_playing", "rpg", "adventure", "game_adventure"),
        "card" to setOf("card", "game_card", "board", "game_board", "solitaire"),
        "board" to setOf("board", "game_board", "card", "game_card", "chess", "tabletop"),
        "sports" to setOf("sports", "game_sports", "football", "soccer", "basketball", "golf"),
        "simulation" to setOf("simulation", "game_simulation", "casual", "game_casual"),
        "casual" to setOf("casual", "game_casual", "arcade", "game_arcade", "puzzle", "game_puzzle"),
        "music" to setOf("music", "game_music", "music & audio", "music_and_audio", "rhythm"),
        "fitness" to setOf("health & fitness", "health_and_fitness", "fitness", "sports", "workout"),
        "photo" to setOf("photography", "photo", "video players & editors", "video_players", "art & design", "art_and_design"),
        "productivity" to setOf("productivity", "tools", "notes", "calendar", "office"),
        "education" to setOf("education", "educational", "game_educational", "learning", "books & reference"),
        "ai" to setOf("productivity", "tools", "artificial intelligence", "assistant", "art & design", "education")
    )

    private val RETAIL_AND_OFFTOPIC_APP_CATEGORIES = setOf(
        "shopping",
        "auto & vehicles",
        "auto_and_vehicles",
        "food & drink",
        "food_and_drink",
        "house & home",
        "house_and_home",
        "dating",
        "events"
    )

    private val RETAIL_BRAND_BLOCK_TOKENS = listOf(
        "publix", "mychevrolet", "chevrolet", "michaels stores", "great clips", "sheetz",
        "walmart", "target", "costco", "kroger", "safeway", "walgreens", "cvs pharmacy",
        "home depot", "lowe's", "best buy", "starbucks", "mcdonald", "burger king",
        "wendy's", "taco bell", "chick-fil-a", "domino's", "pizza hut", "panera",
        "dunkin", "chipotle", "subway", "sam's club", "dollar general", "aldi", "lidl"
    )

    fun buildSpec(
        feedKey: String,
        shelfTitle: String,
        isGamesOrArcade: Boolean,
        seedApps: List<AppInfo>
    ): ShelfRelevanceSpec {
        val keyLower = feedKey.trim().lowercase(Locale.US)
        val titleLower = shelfTitle.trim().lowercase(Locale.US)
        val combined = "$keyLower $titleLower"

        val domainLock = when {
            isGamesOrArcade ||
                keyLower.startsWith("games_live:") ||
                keyLower.startsWith("arcade_live:") ||
                keyLower.startsWith("games_shelf:") ||
                keyLower.startsWith("arcade_collection:") ||
                keyLower.startsWith("category:game:") ||
                keyLower.startsWith("game_") ||
                keyLower.contains("_games") ||
                keyLower == "arcade" -> ShelfDomainLock.GAMES_ONLY

            keyLower.startsWith("apps_shelf:") ||
                keyLower.startsWith("category:application:") ||
                keyLower == "top_free" ||
                keyLower == "top_paid" ||
                keyLower == "top_grossing" ||
                keyLower == "editors_choice" -> ShelfDomainLock.APPS_ONLY

            else -> ShelfDomainLock.ANY
        }

        val priceLock = when {
            keyLower.contains("paid") ||
                titleLower.contains("paid") ||
                titleLower.contains("مدفوعة") -> ShelfPriceLock.PAID_ONLY

            keyLower.contains("top_free") ||
                keyLower == "new_free_games" ||
                titleLower.contains("top free") ||
                titleLower.contains("مجانية") -> ShelfPriceLock.FREE_ONLY

            else -> ShelfPriceLock.ANY
        }

        val familyFriendlyOnly = FAMILY_SIGNALS.any { combined.contains(it) }

        val explicitHints = LinkedHashSet<String>()
        for ((keyword, mapped) in EXPLICIT_GENRE_KEYWORDS) {
            if (Regex("\\b${Regex.escape(keyword)}\\b").containsMatchIn(combined)) {
                explicitHints.addAll(mapped)
            }
        }

        val seedCats = LinkedHashSet<String>()
        for (seed in seedApps) {
            normalizedCategoryKeys(seed).forEach { seedCats.add(it) }
        }

        val allowRetail = combined.contains("shop") ||
            combined.contains("food") ||
            combined.contains("drink") ||
            combined.contains("auto") ||
            combined.contains("car") ||
            combined.contains("travel") ||
            combined.contains("lifestyle") ||
            keyLower == "top_free" ||
            keyLower == "top_paid" ||
            keyLower == "top_grossing"

        val requireShowcase = domainLock == ShelfDomainLock.APPS_ONLY &&
            (keyLower.startsWith("apps_shelf:") || keyLower == "editors_choice")

        return ShelfRelevanceSpec(
            feedKey = feedKey,
            shelfTitle = shelfTitle,
            domainLock = domainLock,
            priceLock = priceLock,
            familyFriendlyOnly = familyFriendlyOnly,
            requireShowcaseQuality = requireShowcase,
            explicitGenreHints = explicitHints,
            seedCategories = seedCats,
            allowRetailAndUtilityOffTopic = allowRetail
        )
    }

    fun isCandidateAllowed(
        candidate: AppInfo,
        spec: ShelfRelevanceSpec,
        isExpansionCandidate: Boolean = false,
        fromVerifiedSimilarCluster: Boolean = false
    ): Boolean {
        if (candidate.packageName.isBlank() || candidate.iconUrl.isNullOrBlank()) return false

        // 1. Hard Domain Lock
        when (spec.domainLock) {
            ShelfDomainLock.GAMES_ONLY -> if (!isGameOnly(candidate)) return false
            ShelfDomainLock.APPS_ONLY -> if (!isNonGameAppEligible(candidate, allowKids = spec.familyFriendlyOnly)) return false
            ShelfDomainLock.ANY -> Unit
        }

        // 2. Hard Price Tier Lock
        when (spec.priceLock) {
            ShelfPriceLock.PAID_ONLY -> if (!isPaidApp(candidate)) return false
            ShelfPriceLock.FREE_ONLY -> if (!candidate.isFree) return false
            ShelfPriceLock.ANY -> Unit
        }

        // 3. Hard Family / Kids Audience Lock
        if (spec.familyFriendlyOnly && !isFamilySafe(candidate)) {
            return false
        }

        // 4. Showcase quality & off-topic retail/brand guard for curated Apps shelves
        if (spec.domainLock == ShelfDomainLock.APPS_ONLY && !spec.allowRetailAndUtilityOffTopic) {
            val candCats = normalizedCategoryKeys(candidate)
            if (candCats.any { it in RETAIL_AND_OFFTOPIC_APP_CATEGORIES }) {
                if (spec.seedCategories.none { it in RETAIL_AND_OFFTOPIC_APP_CATEGORIES }) {
                    return false
                }
            }
            val titleLower = candidate.name.lowercase(Locale.US)
            if (RETAIL_BRAND_BLOCK_TOKENS.any { titleLower.contains(it) }) {
                return false
            }
        }

        if (isExpansionCandidate && spec.requireShowcaseQuality && !isShowcaseQualityApp(candidate)) {
            return false
        }

        // 5. Genre / Topic / Seed-Affinity Lock for expansion candidates
        if (isExpansionCandidate) {
            val candCats = normalizedCategoryKeys(candidate)
            if (spec.explicitGenreHints.isNotEmpty()) {
                val matchesExplicit = candCats.any { it in spec.explicitGenreHints } ||
                    spec.explicitGenreHints.any { hint ->
                        candidate.name.contains(hint, ignoreCase = true) ||
                            candidate.summary.contains(hint, ignoreCase = true)
                    }
                if (!matchesExplicit && !fromVerifiedSimilarCluster) return false
            } else if (!fromVerifiedSimilarCluster && spec.seedCategories.isNotEmpty()) {
                val sharesSeedCategory = candCats.any { it in spec.seedCategories }
                if (!sharesSeedCategory) return false
            }
        }

        return true
    }

    fun filterCandidates(
        candidates: List<AppInfo>,
        spec: ShelfRelevanceSpec,
        existingPackages: Set<String> = emptySet(),
        isExpansionCandidate: Boolean = false,
        fromVerifiedSimilarCluster: Boolean = false
    ): List<AppInfo> {
        if (candidates.isEmpty()) return emptyList()
        val allowed = candidates.filter { app ->
            app.packageName !in existingPackages &&
                isCandidateAllowed(
                    candidate = app,
                    spec = spec,
                    isExpansionCandidate = isExpansionCandidate,
                    fromVerifiedSimilarCluster = fromVerifiedSimilarCluster
                )
        }
        return deduplicateFranchiseVariants(allowed).distinctBy { it.packageName }
    }

    private fun isPaidApp(app: AppInfo): Boolean {
        if (!app.isFree) return true
        if (app.rawPriceMicros > 0L) return true
        val price = app.formattedPrice?.trim().orEmpty()
        return price.isNotEmpty() && !price.equals("Free", ignoreCase = true) && price != "0"
    }

    private fun isFamilySafe(app: AppInfo): Boolean {
        val ageLower = app.ageRating.trim().lowercase(Locale.US)
        if (MATURE_AGE_TOKENS.any { ageLower.contains(it) }) return false
        val hay = "${app.name} ${app.category} ${app.summary}".lowercase(Locale.US)
        if (NON_FAMILY_CONTENT_TOKENS.any { hay.contains(it) }) return false
        return true
    }

    private fun normalizedCategoryKeys(app: AppInfo): Set<String> {
        val out = LinkedHashSet<String>(3)
        val raw = app.category.trim().lowercase(Locale.US)
        if (raw.isNotEmpty()) out += raw
        val formattedApp = formatAppCategoryLabel(app.category).trim().lowercase(Locale.US)
        if (formattedApp.isNotEmpty()) out += formattedApp
        if (isGameOnly(app)) {
            val formattedGame = formatGameGenreLabel(app.category).trim().lowercase(Locale.US)
            if (formattedGame.isNotEmpty()) out += formattedGame
        }
        return out
    }
}
