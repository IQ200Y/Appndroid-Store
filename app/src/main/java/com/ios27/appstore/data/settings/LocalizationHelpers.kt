package com.ios27.appstore.data.settings

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.ios27.appstore.R
import java.util.Locale

/**
 * Shared localization helpers for Play Store category names, Search browse tiles,
 * editorial badges, shelf headers, relative timestamps, and app-detail metadata strings.
 */
object CategoryLocalizer {

    @StringRes
    fun categoryStringResOrNull(raw: String): Int? {
        val cleaned = raw
            .trim()
            .removePrefix("GAME_")
            .removePrefix("game_")
            .removePrefix("APPLICATION_")
            .removePrefix("application_")
            .removePrefix("APP_")
            .removePrefix("app_")
            .trim()
            .lowercase(Locale.US)
            .replace('_', ' ')
            .replace('&', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()

        return when (cleaned) {
            "all games", "all" -> R.string.cat_all_games
            "action" -> R.string.cat_action
            "adventure" -> R.string.cat_adventure
            "arcade" -> R.string.cat_arcade
            "board" -> R.string.cat_board
            "card" -> R.string.cat_card
            "casino" -> R.string.cat_casino
            "casual" -> R.string.cat_casual
            "educational" -> R.string.cat_educational
            "educational games" -> R.string.cat_educational_games
            "family" -> R.string.cat_family
            "kids" -> R.string.cat_kids
            "music" -> R.string.cat_music
            "music audio", "music and audio" -> R.string.cat_music_audio
            "puzzle" -> R.string.cat_puzzle
            "racing" -> R.string.cat_racing
            "role playing", "role-playing", "rpg", "magic rpg", "magic and rpg" -> R.string.cat_role_playing
            "simulation" -> R.string.cat_simulation
            "sports" -> R.string.cat_sports
            "strategy", "strategy games" -> R.string.cat_strategy
            "trivia" -> R.string.cat_trivia
            "word" -> R.string.cat_word
            "action adventure", "action and adventure" -> R.string.cat_action_adventure
            "productivity" -> R.string.cat_productivity
            "tools" -> R.string.cat_tools
            "utilities" -> R.string.cat_utilities
            "social" -> R.string.cat_social
            "social networking" -> R.string.cat_social_networking
            "communication" -> R.string.cat_communication
            "photography" -> R.string.cat_photography
            "photo video", "photo and video" -> R.string.cat_photo_video
            "art design", "art and design" -> R.string.cat_art_design
            "entertainment" -> R.string.cat_entertainment
            "finance" -> R.string.cat_finance
            "shopping" -> R.string.cat_shopping
            "food drink", "food and drink" -> R.string.cat_food_drink
            "education" -> R.string.cat_education
            "medical" -> R.string.cat_medical
            "lifestyle" -> R.string.cat_lifestyle
            "health fitness", "health and fitness" -> R.string.cat_health_fitness
            "books reference", "books and reference" -> R.string.cat_books_reference
            "reference" -> R.string.cat_reference
            "business" -> R.string.cat_business
            "travel" -> R.string.cat_travel
            "travel local", "travel and local" -> R.string.cat_travel_local
            "maps navigation", "maps and navigation" -> R.string.cat_maps_navigation
            "navigation" -> R.string.cat_navigation
            "video players editors", "video players and editors", "video players" -> R.string.cat_video_players_editors
            "weather" -> R.string.cat_weather
            "news magazines", "news and magazines" -> R.string.cat_news_magazines
            "magazines newspapers", "magazines and newspapers" -> R.string.cat_magazines_newspapers
            "developer tools" -> R.string.cat_developer_tools
            "personalization" -> R.string.cat_personalization
            "libraries demo", "libraries and demo" -> R.string.cat_libraries_demo
            "auto vehicles", "auto and vehicles" -> R.string.cat_auto_vehicles
            "beauty" -> R.string.cat_beauty
            "comics" -> R.string.cat_comics
            "dating" -> R.string.cat_dating
            "events" -> R.string.cat_events
            "house home", "house and home" -> R.string.cat_house_home
            "parenting" -> R.string.cat_parenting
            "top free" -> R.string.cat_top_free
            "everything" -> R.string.cat_everything
            "games", "game" -> R.string.common_games
            "apps", "application" -> R.string.common_apps
            "free" -> R.string.common_free
            else -> null
        }
    }

    fun localizeCategoryName(raw: String, context: Context): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return raw
        val resId = categoryStringResOrNull(trimmed)
        return if (resId != null) context.getString(resId) else trimmed
    }

    @Composable
    fun localizedCategoryName(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return raw
        val resId = categoryStringResOrNull(trimmed)
        return if (resId != null) stringResource(resId) else trimmed
    }
}

object StoreCopyLocalizer {

    @StringRes
    fun browseTileTitleResOrNull(id: String): Int? = when (id.trim().lowercase(Locale.US)) {
        "top_free_apps" -> R.string.browse_tile_top_free_apps
        "top_free_games" -> R.string.browse_tile_top_free_games
        "top_paid_apps" -> R.string.browse_tile_top_paid_apps
        "top_paid_games" -> R.string.browse_tile_top_paid_games
        "media_readers" -> R.string.browse_tile_media_readers
        "productivity" -> R.string.browse_tile_productivity
        "photo_video" -> R.string.browse_tile_photo_video
        "white_noise" -> R.string.browse_tile_white_noise
        "education" -> R.string.browse_tile_education
        "business" -> R.string.browse_tile_business
        "workout_planners" -> R.string.browse_tile_workout_planners
        "sports" -> R.string.browse_tile_sports
        "walking" -> R.string.browse_tile_walking
        "lifestyle" -> R.string.browse_tile_lifestyle
        "music" -> R.string.browse_tile_music
        "tuners" -> R.string.browse_tile_tuners
        "pvp" -> R.string.browse_tile_pvp
        "strategy_games" -> R.string.browse_tile_strategy_games
        "magic_rpg" -> R.string.browse_tile_magic_rpg
        "action_games" -> R.string.browse_tile_action_games
        "search_suggested" -> R.string.search_suggested
        else -> null
    }

    @Composable
    fun localizedBrowseTileTitle(id: String, fallback: String): String {
        val resId = browseTileTitleResOrNull(id)
        return if (resId != null) stringResource(resId) else CategoryLocalizer.localizedCategoryName(fallback)
    }

    @StringRes
    fun editorialBadgeResOrNull(raw: String): Int? = when (raw.trim().uppercase(Locale.US)) {
        "HAPPENING NOW" -> R.string.today_editorial_happening_now
        "NOW AVAILABLE" -> R.string.today_editorial_now_available
        "NEW UPDATE" -> R.string.editorial_new_update
        "MAJOR UPDATE" -> R.string.today_editorial_major_update
        "FEATURED" -> R.string.editorial_featured
        "FEATURED GAME" -> R.string.editorial_featured_game
        "EDITORS' PICK", "EDITOR'S PICK" -> R.string.editorial_editors_pick
        "APP SPOTLIGHT" -> R.string.today_app_spotlight
        "GAME SPOTLIGHT" -> R.string.editorial_game_spotlight
        "LIVE NOW" -> R.string.editorial_live_now
        "LIVE EVENT" -> R.string.editorial_live_event
        "NEW FEATURES" -> R.string.editorial_new_features
        "WORTH NOTING" -> R.string.editorial_worth_noting
        "EDITORS' FOCUS" -> R.string.editorial_editors_focus
        "TRENDING NOW" -> R.string.today_trending_now
        "NOW TRENDING" -> R.string.today_trending_now
        "TRY THESE POPULAR APPS" -> R.string.today_popular_apps_title
        "EVENTS YOU MIGHT LIKE" -> R.string.today_editorial_events_you_might_like
        "DREAM BIG" -> R.string.today_dream_big
        "FROM THE EDITORS" -> R.string.editorial_from_the_editors
        "SPECIAL EVENT" -> R.string.editorial_special_event
        "LIMITED TIME" -> R.string.editorial_limited_time
        "LIMITED-TIME EVENT", "LIMITED TIME EVENT" -> R.string.editorial_limited_time_event
        "NEW GAME", "NEW GAMES" -> R.string.editorial_new_game
        "NEW APP", "NEW APPS" -> R.string.editorial_new_app
        "SPECIAL OFFER", "SPECIAL OFFERS" -> R.string.editorial_special_offer
        "NEW SEASON" -> R.string.editorial_new_season
        "PREMIERE" -> R.string.editorial_premiere
        "CHALLENGE" -> R.string.editorial_challenge
        "COMPETITION" -> R.string.editorial_competition
        "PRE-ORDER", "PREORDER" -> R.string.editorial_pre_order
        "COMING SOON" -> R.string.editorial_coming_soon
        "TRY NOW" -> R.string.editorial_try_now
        "GET STARTED" -> R.string.editorial_get_started
        "EXCLUSIVE" -> R.string.editorial_exclusive
        "MUST-PLAY", "MUST PLAY" -> R.string.editorial_must_play
        "ESSENTIAL", "ESSENTIALS" -> R.string.editorial_essentials
        "NOW STREAMING" -> R.string.editorial_now_streaming
        "NEW CONTENT" -> R.string.editorial_new_content
        "IN-APP EVENT", "IN APP EVENT" -> R.string.editorial_in_app_event
        "BEHIND THE SCENES" -> R.string.editorial_behind_the_scenes
        "PRO TIP", "PRO TIPS" -> R.string.editorial_pro_tip
        "HOW TO" -> R.string.editorial_how_to
        "SPOTLIGHT" -> R.string.editorial_spotlight
        "EDITORS' CHOICE", "EDITOR'S CHOICE" -> R.string.editorial_editors_choice
        "FOR YOU" -> R.string.editorial_for_you
        "NEW & UPDATED" -> R.string.editorial_new_and_updated
        "OUR FAVORITES", "OUR FAVOURITES" -> R.string.editorial_our_favorites
        "APP OF THE DAY" -> R.string.today_editorial_app_of_the_day
        "GAME OF THE DAY" -> R.string.today_editorial_game_of_the_day
        "IN THE SPOTLIGHT" -> R.string.today_app_spotlight
        "GAMES WE LOVE" -> R.string.editorial_games_we_love
        "APPS WE LOVE" -> R.string.editorial_apps_we_love
        "WHAT WE'RE PLAYING" -> R.string.editorial_what_were_playing
        "INCREDIBLE INDIE" -> R.string.editorial_incredible_indie
        "COLLECTION" -> R.string.editorial_collection
        "AVAILABLE" -> R.string.editorial_available
        "UPDATE" -> R.string.editorial_update
        "FEATURES" -> R.string.editorial_features
        "SEASON" -> R.string.editorial_season
        "TRENDING" -> R.string.editorial_trending
        "HAPPENING" -> R.string.editorial_happening
        "GAMES" -> R.string.common_games
        "APPS" -> R.string.common_apps
        "GAME" -> R.string.common_game
        else -> null
    }

    @Composable
    fun localizedEditorialBadge(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return raw
        if (trimmed == "Featured") return stringResource(R.string.editorial_featured_cap_first)
        if (trimmed.equals("Arcade", ignoreCase = true)) return stringResource(R.string.tab_arcade)
        editorialBadgeResOrNull(trimmed)?.let { return stringResource(it) }
        CategoryLocalizer.categoryStringResOrNull(trimmed)?.let { return stringResource(it) }
        return trimmed
    }

    fun localizeEditorialBadge(raw: String, context: Context): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return raw
        if (trimmed == "Featured") return context.getString(R.string.editorial_featured_cap_first)
        if (trimmed.equals("Arcade", ignoreCase = true)) return context.getString(R.string.tab_arcade)
        editorialBadgeResOrNull(trimmed)?.let { return context.getString(it) }
        CategoryLocalizer.categoryStringResOrNull(trimmed)?.let { return context.getString(it) }
        return trimmed
    }

    @Composable
    fun localizedTodaySectionCopy(raw: String): String = when (raw.trim()) {
        "Discover Arcade" -> stringResource(R.string.today_discover_arcade)
        "Curated standout games worth playing" -> stringResource(R.string.today_discover_arcade_subtitle)
        "Powered by AI" -> stringResource(R.string.today_powered_by_ai)
        "Next-gen AI experiences across top apps" -> stringResource(R.string.today_powered_by_ai_subtitle)
        "Essential Daily Picks" -> stringResource(R.string.today_essential_daily)
        "Updated tools and favorites for everyday use" -> stringResource(R.string.today_essential_daily_subtitle)
        "Dream Big" -> stringResource(R.string.today_dream_big)
        "FROM THE EDITORS" -> stringResource(R.string.editorial_from_the_editors)
        "Create, Learn, and Inspire Daily" -> stringResource(R.string.today_dream_big_subtitle)
        "TRENDING NOW" -> stringResource(R.string.today_trending_now)
        "Try These Popular Apps" -> stringResource(R.string.today_popular_apps_title)
        "Featured" -> stringResource(R.string.editorial_featured_cap_first)
        else -> localizedEditorialBadge(raw)
    }

    fun formatRelativeTime(timestampMillis: Long, context: Context): String {
        if (timestampMillis <= 0L) return context.getString(R.string.time_recently)
        val delta = System.currentTimeMillis() - timestampMillis
        if (delta < 0L) return context.getString(R.string.time_recently)
        val minutes = (delta / 60_000L).toInt()
        val hours = (delta / 3_600_000L).toInt()
        val days = (delta / 86_400_000L).toInt()
        return when {
            minutes < 1 -> context.getString(R.string.time_just_now)
            minutes < 60 -> context.getString(R.string.time_min_ago, minutes)
            hours < 24 -> context.getString(R.string.time_hr_ago, hours)
            days == 1 -> context.getString(R.string.time_yesterday)
            days < 7 -> context.getString(R.string.time_days_ago, days)
            days < 30 -> context.getString(R.string.time_wk_ago, (days / 7).coerceAtLeast(1))
            days < 365 -> context.getString(R.string.time_mo_ago, (days / 30).coerceAtLeast(1))
            else -> context.getString(R.string.time_yr_ago, (days / 365).coerceAtLeast(1))
        }
    }

    @Composable
    fun localizedPrivacyTitle(raw: String): String = when (raw.trim()) {
        "Data Shared for Advertising" -> stringResource(R.string.detail_privacy_shared_ad_title)
        "Data Shared With Third Parties" -> stringResource(R.string.detail_privacy_shared_title)
        "No Data Shared With Third Parties" -> stringResource(R.string.detail_privacy_no_shared_title)
        "Data Collected by App" -> stringResource(R.string.detail_privacy_collected_title)
        "No Data Collected" -> stringResource(R.string.detail_privacy_no_collected_title)
        "Security Practices" -> stringResource(R.string.detail_privacy_security_title)
        "Data Safety" -> stringResource(R.string.detail_privacy_data_safety_title)
        "Privacy Details" -> stringResource(R.string.detail_privacy_details_title)
        "Location" -> stringResource(R.string.perm_location)
        "Camera" -> stringResource(R.string.perm_camera)
        "Microphone" -> stringResource(R.string.perm_microphone)
        "Contacts" -> stringResource(R.string.perm_contacts)
        "Calendar" -> stringResource(R.string.perm_calendar)
        "Photos & Files" -> stringResource(R.string.perm_storage)
        "Phone & Identifiers" -> stringResource(R.string.perm_phone_ids)
        "Health & Fitness" -> stringResource(R.string.cat_health_fitness)
        "Purchases" -> stringResource(R.string.perm_purchases)
        "Network Access" -> stringResource(R.string.perm_network_access)
        "Notifications" -> stringResource(R.string.perm_notifications)
        else -> raw
    }

    @Composable
    fun localizedPrivacyDescription(raw: String): String = when (raw.trim()) {
        "The developer declares these data types may be shared with third parties for advertising, marketing, or analytics." ->
            stringResource(R.string.detail_privacy_shared_ad_desc)
        "The developer declares these data types may be shared with other companies or organizations." ->
            stringResource(R.string.detail_privacy_shared_desc)
        "The developer says this app doesn't share user data with other companies or organizations." ->
            stringResource(R.string.detail_privacy_no_shared_desc)
        "The developer declares this app may collect the following data types:" ->
            stringResource(R.string.detail_privacy_collected_desc)
        "The developer says this app doesn't collect user data." ->
            stringResource(R.string.detail_privacy_no_collected_desc)
        "Security practices declared by the developer on Google Play." ->
            stringResource(R.string.detail_privacy_security_desc)
        "Data safety summary provided by the developer on Google Play." ->
            stringResource(R.string.detail_privacy_data_safety_desc)
        "Review the developer's privacy policy and Google Play permissions before installing." ->
            stringResource(R.string.detail_privacy_details_desc)
        else -> raw
    }

    @Composable
    fun localizedUpdatedDateText(raw: String): String = when (raw.trim()) {
        "Today" -> stringResource(R.string.time_today)
        "Yesterday" -> stringResource(R.string.time_yesterday)
        else -> raw
    }

    @Composable
    fun localizedMinVersionText(raw: String): String {
        val trimmed = raw.trim()
        return when {
            trimmed.equals("Android 8.0 or later", ignoreCase = true) ->
                stringResource(R.string.detail_android_8_or_later)
            trimmed.equals("Varies with device", ignoreCase = true) ->
                stringResource(R.string.detail_varies_with_device)
            trimmed.startsWith("Android ", ignoreCase = true) &&
                trimmed.endsWith(" or later", ignoreCase = true) -> {
                val ver = trimmed.removePrefix("Android ").removeSuffix(" or later").trim()
                stringResource(R.string.detail_android_version_or_later_fmt, ver)
            }
            else -> trimmed
        }
    }

    @Composable
    fun localizedCompatibilityText(raw: String): String {
        val trimmed = raw.trim()
        return when {
            trimmed.startsWith("Works on this Android device · Requires ", ignoreCase = true) -> {
                val minVer = trimmed.substringAfter("· Requires ").trim()
                stringResource(
                    R.string.detail_works_on_android_requires_fmt,
                    localizedMinVersionText(minVer)
                )
            }
            trimmed.startsWith("Works on this Android device (", ignoreCase = true) && trimmed.endsWith(")") -> {
                val surfaces = trimmed.removePrefix("Works on this Android device (").removeSuffix(")")
                stringResource(R.string.detail_works_on_android_surfaces_fmt, surfaces)
            }
            else -> trimmed
        }
    }

    @Composable
    fun localizedLanguageName(raw: String): String = when (raw.trim()) {
        "English" -> stringResource(R.string.detail_english)
        else -> raw
    }

    private val COMPACT_NUMBER_REGEX = Regex("""^([^\d+-]*[+-]?\d+(?:[.,]\d+)?)\s*([KMBkmb])(\+?)$""")

    @Composable
    fun localizedCompactNumber(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return raw
        val match = COMPACT_NUMBER_REGEX.matchEntire(trimmed) ?: return raw
        val numPart = match.groupValues[1]
        val suffixRes = when (match.groupValues[2].uppercase(Locale.US)) {
            "K" -> R.string.compact_suffix_k
            "M" -> R.string.compact_suffix_m
            "B" -> R.string.compact_suffix_b
            else -> return raw
        }
        val plusPart = match.groupValues[3]
        return numPart + stringResource(suffixRes) + plusPart
    }

    fun localizedCompactNumber(raw: String, context: Context): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return raw
        val match = COMPACT_NUMBER_REGEX.matchEntire(trimmed) ?: return raw
        val numPart = match.groupValues[1]
        val suffixRes = when (match.groupValues[2].uppercase(Locale.US)) {
            "K" -> R.string.compact_suffix_k
            "M" -> R.string.compact_suffix_m
            "B" -> R.string.compact_suffix_b
            else -> return raw
        }
        val plusPart = match.groupValues[3]
        return numPart + context.getString(suffixRes) + plusPart
    }

    @Composable
    fun localizedRowSubtitle(raw: String, fallbackCategory: String): String {
        val hasAdFree = raw.endsWith(" • Ad-Free")
        val withoutAdFree = if (hasAdFree) raw.removeSuffix(" • Ad-Free") else raw
        val localizedBase = when {
            withoutAdFree == fallbackCategory -> CategoryLocalizer.localizedCategoryName(fallbackCategory)
            withoutAdFree.startsWith("$fallbackCategory • ") ->
                CategoryLocalizer.localizedCategoryName(fallbackCategory) + withoutAdFree.removePrefix(fallbackCategory)
            else -> withoutAdFree
        }
        return if (hasAdFree) "$localizedBase • ${stringResource(R.string.common_ad_free)}" else localizedBase
    }

    private val ARCADE_HEADLINE_RES_MAP: Map<String, Int> = mapOf(
        "fast-paced action & combat" to R.string.arcade_hl_action_1,
        "high-stakes squad showdowns" to R.string.arcade_hl_action_2,
        "jump straight into battle" to R.string.arcade_hl_action_3,
        "tactical firefights on the go" to R.string.arcade_hl_action_4,
        "explore vast new worlds" to R.string.arcade_hl_adventure_1,
        "chart your own adventure" to R.string.arcade_hl_adventure_2,
        "epic journeys await inside" to R.string.arcade_hl_adventure_3,
        "discover realms with friends" to R.string.arcade_hl_adventure_4,
        "high-speed arcade racing" to R.string.arcade_hl_racing_1,
        "drift through iconic tracks" to R.string.arcade_hl_racing_2,
        "push turbo limits every lap" to R.string.arcade_hl_racing_3,
        "compete at the top level" to R.string.arcade_hl_sports_1,
        "build your championship squad" to R.string.arcade_hl_sports_2,
        "master every match & shot" to R.string.arcade_hl_sports_3,
        "build, battle, and conquer" to R.string.arcade_hl_strategy_1,
        "outsmart rivals in real time" to R.string.arcade_hl_strategy_2,
        "command your ultimate empire" to R.string.arcade_hl_strategy_3,
        "epic quests & hero strategy" to R.string.arcade_hl_rpg_1,
        "forge legends across realms" to R.string.arcade_hl_rpg_2,
        "assemble an unstoppable party" to R.string.arcade_hl_rpg_3,
        "clever puzzles to master" to R.string.arcade_hl_puzzle_1,
        "sharp logic, satisfying clears" to R.string.arcade_hl_puzzle_2,
        "relaxing brainteasers daily" to R.string.arcade_hl_puzzle_3,
        "sharp word challenges daily" to R.string.arcade_hl_word_1,
        "expand your vocabulary fast" to R.string.arcade_hl_word_2,
        "classic strategy in every hand" to R.string.arcade_hl_card_1,
        "outplay rivals card by card" to R.string.arcade_hl_card_2,
        "timeless tabletop strategy" to R.string.arcade_hl_board_1,
        "roll, trade, and win big" to R.string.arcade_hl_board_2,
        "craft and run your own world" to R.string.arcade_hl_sim_1,
        "design, build, and thrive" to R.string.arcade_hl_sim_2,
        "instant pick-up-and-play fun" to R.string.arcade_hl_casual_1,
        "pure arcade charm in seconds" to R.string.arcade_hl_casual_2,
        "quick runs, endless thrills" to R.string.arcade_hl_casual_3,
        "non-stop arcade thrills" to R.string.arcade_hl_arcade_1,
        "beat your best high score" to R.string.arcade_hl_arcade_2,
        "pure reflex arcade action" to R.string.arcade_hl_arcade_3,
        "top-rated arcade favorite" to R.string.arcade_hl_default_1,
        "standout play right now" to R.string.arcade_hl_default_2,
        "fan-favorite mobile hit" to R.string.arcade_hl_default_3
    )

    @Composable
    fun localizedArcadeHeadline(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return raw
        ARCADE_HEADLINE_RES_MAP[trimmed.lowercase(Locale.US)]?.let { return stringResource(it) }
        if (trimmed.startsWith("Spotlight on ", ignoreCase = true)) {
            val rawGenre = trimmed.substringAfter("Spotlight on ").trim()
            return stringResource(
                R.string.arcade_headline_spotlight_fmt,
                CategoryLocalizer.localizedCategoryName(rawGenre)
            )
        }
        return raw
    }
}
