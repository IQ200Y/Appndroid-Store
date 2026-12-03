@file:Suppress("unused")

package com.ios27.appstore.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ios27.appstore.R
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.repository.AppRepository
import com.ios27.appstore.data.settings.CategoryLocalizer
import com.ios27.appstore.data.settings.StoreCopyLocalizer
import com.ios27.appstore.ui.shaders.squircle
import com.ios27.appstore.ui.theme.AppTypography
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Locale

/** One real, deduplicated editorial shelf. */
@Immutable
data class EditorialShelf(
    val title: String,
    val feedKey: String,
    val apps: List<AppInfo>
)

/** Static shelf architecture for the three discovery tabs. */
object ShelfSpecs {
    val GAMES = listOf(
        "What We're Playing" to "games_shelf:what_were_playing",
        "Based on Your Recent Downloads" to "games_shelf:recent_downloads",
        "More Games You Might Like" to "games_shelf:more_you_might_like",
        "Top Free Games" to "top_free_games",
        "Blasts From the Past" to "games_shelf:blasts_from_the_past",
        "The Best of What's Hot" to "games_shelf:best_of_whats_hot",
        "The Best Games With New Updates" to "games_shelf:new_updates",
        "New Games We Love" to "games_shelf:new_games_we_love",
        "Indie Games We Love" to "games_shelf:indie_games_we_love",
        "Hot This Week" to "movers_shakers_games",
        "Play Offline" to "search:offline games",
        "Games We Love" to "search:indie games"
    )
    val APPS = listOf(
        "Essential Apps" to "apps_shelf:essential",
        "Top Free Apps" to "top_free",
        "Apps You Might Have Missed" to "apps_shelf:missed",
        "Our Latest Finds" to "apps_shelf:latest_finds",
        "Editors' Choice Apps" to "apps_shelf:editors_choice",
        "Freshly Updated Apps" to "apps_shelf:freshly_updated",
        "Popular Apps" to "apps_shelf:popular",
        "Get Started With AI Apps" to "apps_shelf:ai_apps",
        "Keep Up With Pop Culture" to "apps_shelf:pop_culture",
        "A Better Version of Your Day" to "apps_shelf:better_day",
        "Find the Right Fitness Routine" to "apps_shelf:fitness",
        "Essential Utility Apps" to "search:utility apps",
        "Create & Edit" to "search:photo editor",
        "Productivity Boosters" to "search:productivity apps"
    )
    val TODAY = listOf(
        "Dream Big" to "today_shelf:dream_big",
        "Discover Arcade" to "today_shelf:discover_arcade",
        "Powered by AI" to "today_shelf:powered_by_ai",
        "Essential Daily Picks" to "today_shelf:essential_daily",
        "Games We Love" to "movers_shakers_games",
        "Apps We Love" to "editors_choice"
    )
    val ARCADE = listOf(
        "Editor's Picks" to "editors_picks_games",
        "Top Arcade Games" to "top_arcade_games",
        "New & Noteworthy" to "new_free_games",
        "Beloved Classics" to "arcade_collection:classics",
        "Multiplayer Hits" to "arcade_collection:multiplayer",
        "Top Action & Combat" to "category:GAME:Action",
        "Brain-Teasing Puzzles" to "arcade_collection:puzzle",
        "High-Speed Racing" to "category:GAME:Racing",
        "Top Strategy & Tactics" to "category:GAME:Strategy",
        "Popular Games" to "arcade",
        "Great Sports Games" to "category:GAME:Sports",
        "Family Fun" to "category:GAME:Family",
        "Cozy & Relaxing" to "arcade_collection:cozy",
        "Daily Puzzle Challenges" to "arcade_collection:puzzle",
        "Recently Updated" to "arcade_collection:updated",
        "Games For You" to "top_free_games"
    )

    fun titleFor(feedKey: String): String {
        val raw = feedKey.trim()
        val lower = raw.lowercase(Locale.US)
        return when {
            lower == "top_free" -> "Top Free Apps"
            lower == "top_free_games" -> "Top Free Games"
            lower == "top_paid" -> "Top Paid Apps"
            lower == "top_paid_games" -> "Top Paid Games"
            lower == "top_arcade_games" -> "Top Arcade Games"
            lower == "top_grossing" -> "Top Grossing Apps"
            lower == "top_grossing_games" -> "Top Grossing Games"
            lower == "editors_picks_games" -> "Editor's Picks"
            lower == "editors_choice" -> "Apps We Love"
            lower == "new_free_games" -> "New & Noteworthy"
            lower == "movers_shakers_games" -> "Hot This Week"
            lower == "movers_shakers" -> "Trending Apps"
            lower == "arcade" -> "Popular Games"
            lower == "today" -> "Featured Today"
            lower == "suggested" -> "Suggested"
            lower.startsWith("today_shelf:") -> {
                when (lower.removePrefix("today_shelf:").trim()) {
                    "dream_big" -> "Dream Big"
                    "discover_arcade" -> "Discover Arcade"
                    "powered_by_ai" -> "Powered by AI"
                    "essential_daily" -> "Essential Daily Picks"
                    else -> formatTitleWords(raw.substringAfter(':'))
                }
            }
            lower.startsWith("games_shelf:") -> {
                when (lower.removePrefix("games_shelf:").trim()) {
                    "what_were_playing" -> "What We're Playing"
                    "recent_downloads" -> "Based on Your Recent Downloads"
                    "more_you_might_like" -> "More Games You Might Like"
                    "blasts_from_the_past" -> "Blasts From the Past"
                    "best_of_whats_hot" -> "The Best of What's Hot"
                    "new_updates" -> "The Best Games With New Updates"
                    "new_games_we_love" -> "New Games We Love"
                    "indie_games_we_love" -> "Indie Games We Love"
                    else -> formatTitleWords(raw.substringAfter(':'))
                }
            }
            lower.startsWith("arcade_collection:") -> {
                when (lower.removePrefix("arcade_collection:").trim()) {
                    "classics" -> "Beloved Classics"
                    "multiplayer" -> "Multiplayer Hits"
                    "cozy" -> "Cozy & Relaxing"
                    "puzzle" -> "Daily Puzzle Challenges"
                    "updated" -> "Recently Updated"
                    else -> displayCategory(raw.substringAfter(':'))
                }
            }
            lower.startsWith("apps_category:") -> {
                val cat = raw.substringAfter(':').trim()
                if (cat.isBlank()) "Apps" else formatTitleWords(cat)
            }
            lower.startsWith("category:") -> {
                val parts = raw.split(":", limit = 3)
                val type = parts.getOrNull(1).orEmpty().trim()
                val cat = parts.getOrNull(2).orEmpty().trim()
                if (type.equals("GAME", ignoreCase = true)) {
                    val clean = cat.removePrefix("GAME_").removePrefix("game_")
                    when {
                        clean.isBlank() ||
                            clean.equals("all", ignoreCase = true) ||
                            clean.equals("all games", ignoreCase = true) -> "Top Games"
                        else -> "${formatTitleWords(clean)} Games"
                    }
                } else {
                    val clean = cat.removePrefix("APPLICATION_").removePrefix("APP_")
                    when {
                        clean.isBlank() ||
                            clean.equals("all", ignoreCase = true) ||
                            clean.equals("all apps", ignoreCase = true) -> "Top Apps"
                        else -> formatTitleWords(clean)
                    }
                }
            }
            lower.startsWith("chartrank:") -> {
                val payload = raw.substringAfter(':')
                val parts = payload.split(':', limit = 2)
                val type = parts.getOrNull(0).orEmpty().trim()
                val rawCat = safeUrlDecode(parts.getOrNull(1).orEmpty()).trim()
                val isGame = type.equals("GAME", ignoreCase = true) ||
                    rawCat.startsWith("GAME_", ignoreCase = true) ||
                    rawCat.equals("GAME", ignoreCase = true)
                val clean = rawCat
                    .removePrefix("GAME_").removePrefix("game_")
                    .removePrefix("APPLICATION_").removePrefix("application_")
                    .removePrefix("APP_").removePrefix("app_")
                    .trim()
                when {
                    clean.isBlank() ||
                        clean.equals("GAME", ignoreCase = true) ||
                        clean.equals("GAMES", ignoreCase = true) ||
                        (isGame && clean.equals("all", ignoreCase = true)) -> "Top Games"
                    clean.equals("APPLICATION", ignoreCase = true) ||
                        clean.equals("APPS", ignoreCase = true) ||
                        clean.equals("all", ignoreCase = true) -> "Top Apps"
                    else -> "Top ${formatTitleWords(clean.lowercase(Locale.US))}"
                }
            }
            lower.startsWith("age_rating:") -> {
                val payload = raw.substringAfter(':')
                val rawAge = safeUrlDecode(payload.substringBefore('|')).trim()
                when {
                    rawAge.isBlank() -> "Age Rated Apps & Games"
                    rawAge.equals("Everyone", ignoreCase = true) -> "Everyone"
                    rawAge.equals("Everyone 10+", ignoreCase = true) -> "10+ Apps & Games"
                    rawAge.equals("Teen", ignoreCase = true) -> "12+ Apps & Games"
                    rawAge.equals("Mature 17+", ignoreCase = true) -> "17+ Apps & Games"
                    rawAge.equals("Adults Only 18+", ignoreCase = true) -> "18+ Apps & Games"
                    else -> "$rawAge Apps & Games"
                }
            }
            lower.startsWith("lang_apps:") -> {
                val payload = raw.substringAfter(':')
                val parts = payload.split('|', limit = 4)
                val code = safeUrlDecode(parts.getOrNull(0).orEmpty()).trim()
                val summary = safeUrlDecode(parts.getOrNull(1).orEmpty()).trim()
                val type = parts.getOrNull(2).orEmpty().trim()
                val rawCat = parts.getOrNull(3).orEmpty().trim()
                val isGame = type.equals("GAME", ignoreCase = true) ||
                    rawCat.startsWith("GAME_", ignoreCase = true)
                val langDisplay = resolveLanguageDisplayName(code, summary)
                if (isGame) "Games in $langDisplay" else "Apps in $langDisplay"
            }
            lower.startsWith("game_") -> {
                val clean = raw.removePrefix("GAME_").removePrefix("game_")
                if (clean.isBlank()) "Top Games" else "${formatTitleWords(clean)} Games"
            }
            else -> (GAMES + APPS + TODAY + ARCADE)
                .firstOrNull { it.second.equals(raw, ignoreCase = true) }?.first
                ?: formatTitleWords(safeUrlDecode(raw.removePrefix("search:")))
        }
    }

    @Composable
    fun localizedTitleFor(feedKey: String): String {
        val raw = feedKey.trim()
        val lower = raw.lowercase(Locale.US)
        return when {
            lower == "top_free" -> stringResource(R.string.apps_top_free)
            lower == "top_free_games" -> stringResource(R.string.games_top_free)
            lower == "top_paid" -> stringResource(R.string.shelf_top_paid_apps)
            lower == "top_paid_games" -> stringResource(R.string.shelf_top_paid_games)
            lower == "top_arcade_games" -> stringResource(R.string.arcade_top_arcade_games)
            lower == "top_grossing" -> stringResource(R.string.shelf_top_grossing_apps)
            lower == "top_grossing_games" -> stringResource(R.string.shelf_top_grossing_games)
            lower == "editors_picks_games" || lower == "editors_picks" ->
                stringResource(R.string.arcade_editors_picks)
            lower == "editors_choice" -> stringResource(R.string.apps_we_love)
            lower == "new_free_games" || lower == "new_free" ->
                stringResource(R.string.arcade_new_noteworthy)
            lower == "movers_shakers_games" -> stringResource(R.string.games_hot_this_week)
            lower == "movers_shakers" -> stringResource(R.string.shelf_trending_apps)
            lower == "arcade" -> stringResource(R.string.arcade_popular_games)
            lower == "today" || lower == "featured_today" ->
                stringResource(R.string.shelf_featured_today)
            lower == "suggested" -> stringResource(R.string.search_suggested)
            lower.startsWith("today_shelf:") -> when (lower.removePrefix("today_shelf:").trim()) {
                "dream_big" -> stringResource(R.string.today_dream_big)
                "discover_arcade" -> stringResource(R.string.today_discover_arcade)
                "powered_by_ai" -> stringResource(R.string.today_powered_by_ai)
                "essential_daily" -> stringResource(R.string.today_essential_daily)
                else -> CategoryLocalizer.localizedCategoryName(formatTitleWords(raw.substringAfter(':')))
            }
            lower.startsWith("games_shelf:") -> when (lower.removePrefix("games_shelf:").trim()) {
                "what_were_playing" -> stringResource(R.string.games_what_were_playing)
                "recent_downloads" -> stringResource(R.string.games_recent_downloads)
                "more_you_might_like" -> stringResource(R.string.games_more_like)
                "blasts_from_the_past" -> stringResource(R.string.games_blasts_past)
                "best_of_whats_hot" -> stringResource(R.string.games_best_hot)
                "new_updates" -> stringResource(R.string.games_new_updates)
                "new_games_we_love" -> stringResource(R.string.games_new_we_love)
                "indie_games_we_love" -> stringResource(R.string.games_indie_we_love)
                else -> CategoryLocalizer.localizedCategoryName(formatTitleWords(raw.substringAfter(':')))
            }
            lower.startsWith("apps_shelf:") -> when (lower.removePrefix("apps_shelf:").trim()) {
                "essential" -> stringResource(R.string.apps_essential)
                "missed" -> stringResource(R.string.apps_missed)
                "latest_finds" -> stringResource(R.string.apps_latest_finds)
                "editors_choice" -> stringResource(R.string.apps_editors_choice)
                "freshly_updated" -> stringResource(R.string.apps_freshly_updated)
                "popular" -> stringResource(R.string.apps_popular)
                "ai_apps" -> stringResource(R.string.apps_ai)
                "pop_culture" -> stringResource(R.string.apps_pop_culture)
                "better_day" -> stringResource(R.string.apps_better_day)
                "fitness" -> stringResource(R.string.apps_fitness)
                else -> CategoryLocalizer.localizedCategoryName(formatTitleWords(raw.substringAfter(':')))
            }
            lower.startsWith("arcade_collection:") -> when (lower.removePrefix("arcade_collection:").trim()) {
                "classics" -> stringResource(R.string.arcade_beloved_classics)
                "multiplayer" -> stringResource(R.string.arcade_col_multiplayer)
                "cozy" -> stringResource(R.string.arcade_cozy_relaxing)
                "puzzle" -> stringResource(R.string.arcade_daily_puzzle)
                "updated" -> stringResource(R.string.arcade_recently_updated)
                else -> CategoryLocalizer.localizedCategoryName(displayCategory(raw.substringAfter(':')))
            }
            lower.startsWith("apps_category:") -> {
                val cat = raw.substringAfter(':').trim()
                if (cat.isBlank()) stringResource(R.string.common_apps)
                else CategoryLocalizer.localizedCategoryName(formatTitleWords(cat))
            }
            lower.startsWith("category:") -> {
                val parts = raw.split(":", limit = 3)
                val type = parts.getOrNull(1).orEmpty().trim()
                val cat = parts.getOrNull(2).orEmpty().trim()
                if (type.equals("GAME", ignoreCase = true)) {
                    val clean = cat.removePrefix("GAME_").removePrefix("game_")
                    if (clean.isBlank() ||
                        clean.equals("all", ignoreCase = true) ||
                        clean.equals("all games", ignoreCase = true)
                    ) {
                        stringResource(R.string.shelf_top_games)
                    } else {
                        stringResource(
                            R.string.shelf_cat_games_fmt,
                            CategoryLocalizer.localizedCategoryName(formatTitleWords(clean))
                        )
                    }
                } else {
                    val clean = cat.removePrefix("APPLICATION_").removePrefix("APP_")
                    if (clean.isBlank() ||
                        clean.equals("all", ignoreCase = true) ||
                        clean.equals("all apps", ignoreCase = true)
                    ) {
                        stringResource(R.string.shelf_top_apps)
                    } else {
                        CategoryLocalizer.localizedCategoryName(formatTitleWords(clean))
                    }
                }
            }
            lower.startsWith("chartrank:") -> {
                val payload = raw.substringAfter(':')
                val parts = payload.split(':', limit = 2)
                val type = parts.getOrNull(0).orEmpty().trim()
                val rawCat = safeUrlDecode(parts.getOrNull(1).orEmpty()).trim()
                val isGame = type.equals("GAME", ignoreCase = true) ||
                    rawCat.startsWith("GAME_", ignoreCase = true) ||
                    rawCat.equals("GAME", ignoreCase = true)
                val clean = rawCat
                    .removePrefix("GAME_").removePrefix("game_")
                    .removePrefix("APPLICATION_").removePrefix("application_")
                    .removePrefix("APP_").removePrefix("app_")
                    .trim()
                when {
                    clean.isBlank() ||
                        clean.equals("GAME", ignoreCase = true) ||
                        clean.equals("GAMES", ignoreCase = true) ||
                        (isGame && clean.equals("all", ignoreCase = true)) ->
                        stringResource(R.string.shelf_top_games)
                    clean.equals("APPLICATION", ignoreCase = true) ||
                        clean.equals("APPS", ignoreCase = true) ||
                        clean.equals("all", ignoreCase = true) ->
                        stringResource(R.string.shelf_top_apps)
                    else -> stringResource(
                        R.string.shelf_top_item_fmt,
                        CategoryLocalizer.localizedCategoryName(formatTitleWords(clean.lowercase(Locale.US)))
                    )
                }
            }
            lower.startsWith("age_rating:") -> {
                val payload = raw.substringAfter(':')
                val rawAge = safeUrlDecode(payload.substringBefore('|')).trim()
                when {
                    rawAge.isBlank() -> stringResource(R.string.shelf_age_rated_apps_games)
                    rawAge.equals("Everyone", ignoreCase = true) -> stringResource(R.string.detail_everyone)
                    rawAge.equals("Everyone 10+", ignoreCase = true) ->
                        stringResource(R.string.shelf_age_apps_games_fmt, "10+")
                    rawAge.equals("Teen", ignoreCase = true) ->
                        stringResource(R.string.shelf_age_apps_games_fmt, "12+")
                    rawAge.equals("Mature 17+", ignoreCase = true) ->
                        stringResource(R.string.shelf_age_apps_games_fmt, "17+")
                    rawAge.equals("Adults Only 18+", ignoreCase = true) ->
                        stringResource(R.string.shelf_age_apps_games_fmt, "18+")
                    else -> stringResource(R.string.shelf_age_apps_games_fmt, rawAge)
                }
            }
            lower.startsWith("lang_apps:") -> {
                val payload = raw.substringAfter(':')
                val parts = payload.split('|', limit = 4)
                val code = safeUrlDecode(parts.getOrNull(0).orEmpty()).trim()
                val summary = safeUrlDecode(parts.getOrNull(1).orEmpty()).trim()
                val type = parts.getOrNull(2).orEmpty().trim()
                val rawCat = parts.getOrNull(3).orEmpty().trim()
                val isGame = type.equals("GAME", ignoreCase = true) ||
                    rawCat.startsWith("GAME_", ignoreCase = true)
                val langDisplay = StoreCopyLocalizer.localizedLanguageName(
                    resolveLanguageDisplayName(code, summary)
                )
                if (isGame) stringResource(R.string.shelf_games_in_lang_fmt, langDisplay)
                else stringResource(R.string.shelf_apps_in_lang_fmt, langDisplay)
            }
            lower.startsWith("game_") -> {
                val clean = raw.removePrefix("GAME_").removePrefix("game_")
                if (clean.isBlank()) {
                    stringResource(R.string.shelf_top_games)
                } else {
                    stringResource(
                        R.string.shelf_cat_games_fmt,
                        CategoryLocalizer.localizedCategoryName(formatTitleWords(clean))
                    )
                }
            }
            lower == "search:offline games" -> stringResource(R.string.games_play_offline)
            lower == "search:indie games" -> stringResource(R.string.games_we_love)
            lower == "search:utility apps" -> stringResource(R.string.apps_essential_utility)
            lower == "search:photo editor" -> stringResource(R.string.apps_create_edit)
            lower == "search:productivity apps" -> stringResource(R.string.apps_productivity_boosters)
            lower.startsWith("search:") -> {
                val decoded = safeUrlDecode(raw.substringAfter(':')).trim()
                val formatted = formatTitleWords(decoded)
                CategoryLocalizer.localizedCategoryName(formatted)
            }
            else -> {
                val staticTitle = (GAMES + APPS + TODAY + ARCADE)
                    .firstOrNull { it.second.equals(raw, ignoreCase = true) }?.first
                if (staticTitle != null) {
                    StoreCopyLocalizer.localizedTodaySectionCopy(staticTitle)
                } else {
                    CategoryLocalizer.localizedCategoryName(formatTitleWords(safeUrlDecode(raw)))
                }
            }
        }
    }

    fun isRankedFeed(feedKey: String): Boolean {
        val lower = feedKey.trim().lowercase(Locale.US)
        return lower == "top_free" ||
            lower == "top_free_games" ||
            lower == "top_paid" ||
            lower == "top_paid_games" ||
            lower == "top_arcade_games" ||
            lower == "top_grossing" ||
            lower == "top_grossing_games" ||
            lower == "arcade" ||
            lower == "editors_picks_games" ||
            lower.startsWith("category:game:") ||
            lower.startsWith("chartrank:")
    }

    private val LANG_SUMMARY_MORE_REGEX = Regex("\\s+and\\s+\\d+\\s+more$", RegexOption.IGNORE_CASE)

    internal fun safeUrlDecode(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        if (!trimmed.contains('%') && !trimmed.contains('+')) return trimmed
        if (!trimmed.contains('%') && trimmed.endsWith("+") && trimmed.count { it == '+' } == 1) {
            return trimmed
        }
        return runCatching {
            URLDecoder.decode(trimmed, StandardCharsets.UTF_8.name())
        }.getOrDefault(trimmed).trim()
    }

    private fun resolveLanguageDisplayName(code: String, summary: String): String {
        val summaryHead = summary.replace(LANG_SUMMARY_MORE_REGEX, "").trim()
        if (summaryHead.isNotBlank() && !summaryHead.equals(code, ignoreCase = true) && !summaryHead.contains('|')) {
            return summaryHead
        }
        if (code.isNotBlank()) {
            val display = Locale.forLanguageTag(code.lowercase(Locale.US))
                .getDisplayLanguage(Locale.ENGLISH)
                .trim()
            if (display.isNotBlank() && !display.equals(code, ignoreCase = true)) {
                return display
            }
        }
        return "English"
    }

    private fun formatTitleWords(raw: String): String {
        val normalized = raw.trim()
            .replace(Regex("_AND_", RegexOption.IGNORE_CASE), " & ")
            .replace('_', ' ')
            .trim()
        if (normalized.isEmpty()) return ""
        return normalized
            .split(Regex("\\s+"))
            .joinToString(" ") { word ->
                when {
                    word == "&" -> "&"
                    word.length >= 3 && word.all { !it.isLetter() || it.isUpperCase() } ->
                        word.lowercase(Locale.US).replaceFirstChar { ch -> ch.uppercase(Locale.US) }
                    else -> word.replaceFirstChar { ch -> ch.uppercase(Locale.US) }
                }
            }
    }
}

/**
 * Loads several distinct live Play feeds in parallel and removes every app
 * already shown by an earlier shelf, so a screen never repeats a single app.
 */
@Composable
fun rememberEditorialShelves(
    repository: AppRepository,
    specs: List<Pair<String, String>>
): List<EditorialShelf> {
    var shelves by remember { mutableStateOf<List<EditorialShelf>>(emptyList()) }
    val specKey = specs.joinToString("|") { it.second }
    LaunchedEffect(repository, specKey) {
        val loaded: List<Triple<String, String, List<AppInfo>>> = withContext(Dispatchers.IO) {
            coroutineScope {
                specs.map { (title, key) ->
                    async { Triple(title, key, runCatching { repository.browseFeed(key).apps }.getOrDefault(emptyList())) }
                }.awaitAll()
            }
        }
        val built = withContext(Dispatchers.Default) {
            val used = HashSet<String>()
            val out = ArrayList<EditorialShelf>(loaded.size)
            loaded.forEach { triple ->
                val title = triple.first
                val key = triple.second
                val apps = triple.third
                val unique = apps.filterNot { it.packageName in used }.take(12)
                used.addAll(unique.map { it.packageName })
                if (unique.isNotEmpty()) out += EditorialShelf(title, key, unique)
            }
            out
        }
        shelves = built
    }
    return shelves
}

/** A shelf header with a working Apple-blue See All link and a horizontal row. */
@Composable
fun EditorialShelfSection(
    shelf: EditorialShelf,
    onAppClick: (AppInfo) -> Unit,
    onSeeAll: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (shelf.apps.isEmpty()) return
    Column(modifier) {
        SectionHeader(
            title = ShelfSpecs.localizedTitleFor(shelf.feedKey),
            actionLabel = stringResource(R.string.common_see_all),
            onAction = { onSeeAll(shelf.feedKey) }
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(
                items = shelf.apps,
                key = { it.packageName },
                contentType = { "compact-app-card" }
            ) { app ->
                CompactAppCard(app = app, onClick = { onAppClick(app) })
            }
        }
        Spacer(Modifier.height(22.dp))
    }
}

/** Clean, glass-free Apple card used inside editorial shelves. */
@Composable
fun CompactAppCard(app: AppInfo, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .width(168.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(androidx.compose.material3.MaterialTheme.colorScheme.surface)
            .border(0.5.dp, AppleDividerColor, RoundedCornerShape(16.dp))
            .pressScale()
            .clickable { onClick() }
            .padding(12.dp),
        horizontalAlignment = Alignment.Start
    ) {
        Box(Modifier.size(56.dp).clip(squircle(14.dp))) {
            SquircleAppIcon(url = app.iconUrl, name = app.name, size = 56.dp)
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = app.name,
            style = AppTypography.subheadline,
            color = androidx.compose.material3.MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = app.summary.ifBlank { CategoryLocalizer.localizedCategoryName(displayCategory(app.category)) },
            style = AppTypography.footnote,
            color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(10.dp))
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            GetButton(app = app)
            Spacer(Modifier.weight(1f))
            Text(
                text = "›",
                style = AppTypography.title2,
                color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
