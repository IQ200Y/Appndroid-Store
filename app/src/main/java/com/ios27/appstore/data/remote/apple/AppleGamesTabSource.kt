package com.ios27.appstore.data.remote.apple

import android.util.Log
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.ios27.appstore.data.remote.NetworkModule
import com.ios27.appstore.data.settings.AppLanguageManager
import com.ios27.appstore.data.settings.RegionManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.util.Locale

enum class GamesChartType {
    NONE,
    TOP_FREE,
    TOP_PAID,
    TOP_PLAYED
}

enum class GamesShelfKind {
    LOCKUPS,
    APP_EVENTS,
    CHART,
    EDITORIAL_BRICKS,
    HERO_BREAKOUT,
    CATEGORY_BRICKS
}

data class GamesRibbonPillItem(
    val id: String,
    val title: String,
    val iconUrl: String,
    val pageUrl: String,
    val categoryId: String
)

data class GamesAppleLockup(
    val adamId: String,
    val bundleId: String,
    val title: String,
    val subtitle: String,
    val developerName: String,
    val rating: Float,
    val iconUrl: String,
    val isFree: Boolean = true,
    val isArcade: Boolean = false,
    val canonicalSlug: String = ""
)

data class GamesHeroEditorialItem(
    val id: String,
    val adamId: String,
    val caption: String,
    val title: String,
    val subtitle: String,
    val artworkUrl: String,
    val bgColorArgb: Long?,
    val textColorArgb: Long?,
    val badgeText: String,
    val pageUrl: String,
    val lockup: GamesAppleLockup?
)

data class GamesAppEventItem(
    val id: String,
    val badge: String,
    val formattedDate: String,
    val title: String,
    val subtitle: String,
    val artworkUrl: String,
    val bgColorArgb: Long?,
    val pageUrl: String,
    val lockup: GamesAppleLockup
)

data class GamesEditorialBrickItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val artworkUrl: String,
    val bgColorArgb: Long?,
    val pageUrl: String
)

data class GamesBreakoutItem(
    val id: String,
    val eyebrow: String,
    val title: String,
    val subtitle: String,
    val artworkUrl: String,
    val videoUrl: String = "",
    val bgColorArgb: Long?,
    val pageUrl: String
)

data class GamesCategoryTileItem(
    val id: String,
    val title: String,
    val artworkUrl: String,
    val bgColorArgb: Long?,
    val pageUrl: String,
    val categoryId: String
)

data class GamesRawShelf(
    val id: String,
    val title: String,
    val subtitle: String,
    val contentType: String,
    val kind: GamesShelfKind = GamesShelfKind.LOCKUPS,
    val chartType: GamesChartType = GamesChartType.NONE,
    val lockups: List<GamesAppleLockup> = emptyList(),
    val events: List<GamesAppEventItem> = emptyList(),
    val bricks: List<GamesEditorialBrickItem> = emptyList(),
    val breakout: GamesBreakoutItem? = null,
    val categoryTiles: List<GamesCategoryTileItem> = emptyList(),
    val seeAllUrl: String? = null
)

data class GamesApplePageData(
    val storefront: String = "us",
    val langCode: String = "en",
    val ribbonPills: List<GamesRibbonPillItem> = emptyList(),
    val heroItems: List<GamesHeroEditorialItem> = emptyList(),
    val shelves: List<GamesRawShelf> = emptyList(),
    val fetchedAtMs: Long = 0L
)

sealed interface GamesEditorialDetailBlock {
    val id: String

    data class Heading(override val id: String, val text: String) : GamesEditorialDetailBlock
    data class Paragraph(override val id: String, val text: String) : GamesEditorialDetailBlock
    data class Quote(
        override val id: String,
        val text: String,
        val credit: String = ""
    ) : GamesEditorialDetailBlock
    data class Artwork(
        override val id: String,
        val artworkUrl: String,
        val caption: String,
        val bgColorArgb: Long?
    ) : GamesEditorialDetailBlock
    data class Ornament(
        override val id: String,
        val artworkUrl: String
    ) : GamesEditorialDetailBlock
    data class Video(
        override val id: String,
        val videoUrl: String,
        val previewUrl: String,
        val caption: String,
        val aspectRatio: Float = 1f,
        val bgColorArgb: Long?
    ) : GamesEditorialDetailBlock
    data class GameLockupGroup(
        override val id: String,
        val heading: String,
        val lockups: List<GamesAppleLockup>
    ) : GamesEditorialDetailBlock
    data class StoryCarousel(
        override val id: String,
        val heading: String,
        val cards: List<GamesEditorialBrickItem>
    ) : GamesEditorialDetailBlock
    data class Divider(override val id: String) : GamesEditorialDetailBlock
}

data class GamesEditorialDetailData(
    val eyebrow: String = "",
    val title: String = "",
    val subtitle: String = "",
    val artworkUrl: String = "",
    val videoUrl: String = "",
    val bgColorArgb: Long? = null,
    val heroLockup: GamesAppleLockup? = null,
    val blocks: List<GamesEditorialDetailBlock> = emptyList()
)

/**
 * Standalone live scraper + structural parser for Apple App Store's `Games` tab:
 * `https://apps.apple.com/${storefront}/iphone/games?l=${lang}`.
 *
 * Parses `serialized-server-data` (`data[0].data.shelves`) in exact Apple vertical order:
 * ribbon pills, hero carousel, lockup shelves, chart shelves (`Top Free`, `Top Paid`,
 * `Top Played`), `appEvent` shelves, editorial `brick` shelves (`Awards`, `Discover Amazing
 * Indies`, `Explore Amazing Franchises`), `largeHeroBreakout`/`smallBreakout` (`Play an
 * Indie Gem`), and `categoryBrick` (`Browse Categories`).
 */
class AppleGamesTabSource {

    suspend fun fetchLiveGamesPage(
        storefront: String = activeStorefront(),
        langCode: String = activeLanguageCode()
    ): GamesApplePageData = withContext(Dispatchers.IO) {
        val sf = storefront.lowercase(Locale.US).ifBlank { "us" }
        val lang = langCode.lowercase(Locale.US).ifBlank { "en" }
        val url = "https://apps.apple.com/$sf/iphone/games?l=$lang"
        val acceptLang = if (lang == "en") "en-US,en;q=0.9" else "$lang,en-US;q=0.7"

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", SAFARI_UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", acceptLang)
            .build()

        val html = try {
            NetworkModule.okHttpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    Log.w(TAG, "HTTP ${resp.code} fetching $url")
                    return@withContext GamesApplePageData(storefront = sf, langCode = lang)
                }
                resp.body.string()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "Network error fetching $url: ${t.message}")
            return@withContext GamesApplePageData(storefront = sf, langCode = lang)
        }

        if (html.isBlank()) {
            return@withContext GamesApplePageData(storefront = sf, langCode = lang)
        }

        val jsonText = extractSerializedServerData(html)
        if (jsonText.isNullOrBlank()) {
            Log.w(TAG, "No serialized-server-data script in $url (len=${html.length})")
            return@withContext GamesApplePageData(storefront = sf, langCode = lang)
        }

        parseSerializedServerData(jsonText, sf, lang)
    }

    internal fun parseSerializedServerData(
        jsonText: String,
        storefront: String,
        langCode: String
    ): GamesApplePageData {
        val root = runCatching { JsonParser.parseString(jsonText).asJsonObject }.getOrNull()
            ?: return GamesApplePageData(storefront = storefront, langCode = langCode)

        val pageData = root.getAsJsonArray("data")
            ?.firstOrNull()
            ?.takeIf { it.isJsonObject }
            ?.asJsonObject
            ?.getAsJsonObject("data")
            ?: root

        val shelvesJson = pageData.getAsJsonArray("shelves")
            ?: return GamesApplePageData(storefront = storefront, langCode = langCode)

        val ribbonPills = ArrayList<GamesRibbonPillItem>()
        val heroItems = ArrayList<GamesHeroEditorialItem>()
        val shelves = ArrayList<GamesRawShelf>()
        val seenShelfIds = HashSet<String>()
        var addedTopFree = false
        var addedTopPaid = false

        for (index in 0 until shelvesJson.size()) {
            val shelfObj = shelvesJson[index].takeIf { it.isJsonObject }?.asJsonObject ?: continue
            runCatching {
                val contentType = shelfObj.str("contentType")
                    .ifBlank { shelfObj.str("\$kind") }
                val headerObj = shelfObj.obj("header")
                val rawTitle = headerObj?.str("title").orEmpty().ifBlank { shelfObj.str("title") }
                val rawSubtitle = headerObj?.str("subtitle").orEmpty().ifBlank { shelfObj.str("subtitle") }
                val rawShelfId = shelfObj.str("id")
                val items = shelfObj.arr("items") ?: JsonArray()

                // 1. Top Category Pills (ribbonBar)
                if (contentType.equals("ribbonBar", ignoreCase = true)) {
                    parseRibbonBar(items, ribbonPills)
                    return@runCatching
                }

                // 2. Top Hero Carousel (editorialCard)
                if (contentType.equals("editorialCard", ignoreCase = true) && heroItems.isEmpty()) {
                    parseHeroCarousel(items, langCode, heroItems)
                    return@runCatching
                }

                // 3. Skip empty shelves & Quick Links
                if (items.size() == 0) return@runCatching
                if (contentType.equals("action", ignoreCase = true)) return@runCatching

                // 4. Skip Apple-exclusive hardware/Arcade shelves & Friends Are Playing
                if (GamesCopySanitizer.isExcludedHardwareOrArcadeShelf(rawTitle, rawSubtitle, rawShelfId)) {
                    return@runCatching
                }
                if (rawTitle.equals("Friends Are Playing", ignoreCase = true)) {
                    return@runCatching
                }

                val cleanTitle = GamesCopySanitizer.sanitizeTitle(rawTitle, langCode)
                val cleanSubtitle = GamesCopySanitizer.sanitizeSubtitle(rawSubtitle, langCode)
                if (GamesCopySanitizer.isExcludedHardwareOrArcadeShelf(cleanTitle, cleanSubtitle, rawShelfId)) {
                    return@runCatching
                }

                // 5. Full-width Editorial Breakout (Play an Indie Gem — largeHeroBreakout / smallBreakout)
                if (contentType.equals("largeHeroBreakout", ignoreCase = true) ||
                    contentType.equals("smallBreakout", ignoreCase = true)
                ) {
                    val breakout = parseBreakoutItem(items, storefront, langCode, index)
                    if (breakout != null) {
                        val shelfId = uniqueShelfId(rawShelfId.ifBlank { "breakout_$index" }, seenShelfIds)
                        shelves += GamesRawShelf(
                            id = shelfId,
                            title = breakout.title,
                            subtitle = breakout.subtitle,
                            contentType = contentType,
                            kind = GamesShelfKind.HERO_BREAKOUT,
                            breakout = breakout
                        )
                    }
                    return@runCatching
                }

                if (cleanTitle.isBlank()) return@runCatching

                // 6. Editorial Brick Shelves (2026 App Store Awards, Discover Amazing Indies, Explore Amazing Franchises)
                if (contentType.equals("brick", ignoreCase = true)) {
                    val bricks = parseEditorialBricks(items, storefront, langCode)
                    if (bricks.isNotEmpty()) {
                        val shelfId = uniqueShelfId(
                            rawShelfId.ifBlank { "bricks_${index}_${slug(cleanTitle)}" },
                            seenShelfIds
                        )
                        shelves += GamesRawShelf(
                            id = shelfId,
                            title = cleanTitle,
                            subtitle = cleanSubtitle,
                            contentType = "brick",
                            kind = GamesShelfKind.EDITORIAL_BRICKS,
                            bricks = bricks
                        )
                    }
                    return@runCatching
                }

                // 7. Browse Categories (categoryBrick)
                if (contentType.equals("categoryBrick", ignoreCase = true)) {
                    val tiles = parseCategoryBricks(items)
                    if (tiles.isNotEmpty()) {
                        val shelfId = uniqueShelfId(rawShelfId.ifBlank { "browse_categories_$index" }, seenShelfIds)
                        shelves += GamesRawShelf(
                            id = shelfId,
                            title = cleanTitle,
                            subtitle = cleanSubtitle,
                            contentType = "categoryBrick",
                            kind = GamesShelfKind.CATEGORY_BRICKS,
                            categoryTiles = tiles
                        )
                    }
                    return@runCatching
                }

                // 8. Recognize Apple's Top Free Games, Top Paid Games, and Top Played Games chart shelves
                val chartType = detectChartType(shelfObj, rawTitle)
                if (chartType == GamesChartType.TOP_FREE) {
                    if (!addedTopFree) {
                        addedTopFree = true
                        shelves += GamesRawShelf(
                            id = "chart_top_free_games",
                            title = cleanTitle,
                            subtitle = cleanSubtitle,
                            contentType = contentType,
                            kind = GamesShelfKind.CHART,
                            chartType = GamesChartType.TOP_FREE
                        )
                    }
                    return@runCatching
                }
                if (chartType == GamesChartType.TOP_PAID) {
                    if (!addedTopPaid) {
                        addedTopPaid = true
                        shelves += GamesRawShelf(
                            id = "chart_top_paid_games",
                            title = cleanTitle,
                            subtitle = cleanSubtitle,
                            contentType = contentType,
                            kind = GamesShelfKind.CHART,
                            chartType = GamesChartType.TOP_PAID
                        )
                    }
                    return@runCatching
                }
                if (chartType == GamesChartType.TOP_PLAYED) {
                    val lockups = parseLockups(items)
                    if (lockups.size >= 3) {
                        val shelfId = uniqueShelfId(rawShelfId.ifBlank { "chart_top_played_games" }, seenShelfIds)
                        shelves += GamesRawShelf(
                            id = shelfId,
                            title = cleanTitle,
                            subtitle = cleanSubtitle,
                            contentType = contentType,
                            kind = GamesShelfKind.CHART,
                            chartType = GamesChartType.TOP_PLAYED,
                            lockups = lockups
                        )
                    }
                    return@runCatching
                }

                // 9. Real App Events shelf (appEvent)
                if (contentType.equals("appEvent", ignoreCase = true)) {
                    val events = parseAppEvents(items, langCode)
                    if (events.isNotEmpty()) {
                        val shelfId = uniqueShelfId(rawShelfId.ifBlank { "events_$index" }, seenShelfIds)
                        shelves += GamesRawShelf(
                            id = shelfId,
                            title = cleanTitle,
                            subtitle = cleanSubtitle,
                            contentType = "appEvent",
                            kind = GamesShelfKind.APP_EVENTS,
                            events = events
                        )
                    }
                    return@runCatching
                }

                // 10. Standard game lockup shelves (smallLockup / mediumLockup / largeLockup)
                if (contentType.equals("smallLockup", ignoreCase = true) ||
                    contentType.equals("mediumLockup", ignoreCase = true) ||
                    contentType.equals("largeLockup", ignoreCase = true)
                ) {
                    val lockups = parseLockups(items)
                    if (lockups.size >= 3) {
                        val baseId = rawShelfId.ifBlank { "shelf_${index}_${slug(cleanTitle)}" }
                        val shelfId = uniqueShelfId(baseId, seenShelfIds)
                        val seeAllUrl = extractShelfSeeAllUrl(shelfObj, headerObj)
                        shelves += GamesRawShelf(
                            id = shelfId,
                            title = cleanTitle,
                            subtitle = cleanSubtitle,
                            contentType = contentType,
                            kind = GamesShelfKind.LOCKUPS,
                            lockups = lockups,
                            seeAllUrl = seeAllUrl
                        )
                    }
                }
            }.onFailure { err ->
                Log.w(TAG, "Skipping malformed shelf[$index]: ${err.message}")
            }
        }

        if (!addedTopFree) {
            val insertAt = shelves.indexOfFirst { it.kind == GamesShelfKind.LOCKUPS }
                .let { if (it >= 0) (it + 2).coerceAtMost(shelves.size) else shelves.size }
            shelves.add(
                insertAt,
                GamesRawShelf(
                    id = "chart_top_free_games",
                    title = "",
                    subtitle = "",
                    contentType = "smallLockup",
                    kind = GamesShelfKind.CHART,
                    chartType = GamesChartType.TOP_FREE
                )
            )
        }
        if (!addedTopPaid) {
            val freeIdx = shelves.indexOfFirst { it.chartType == GamesChartType.TOP_FREE }
            val insertAt = if (freeIdx >= 0) (freeIdx + 1).coerceAtMost(shelves.size) else shelves.size
            shelves.add(
                insertAt,
                GamesRawShelf(
                    id = "chart_top_paid_games",
                    title = "",
                    subtitle = "",
                    contentType = "smallLockup",
                    kind = GamesShelfKind.CHART,
                    chartType = GamesChartType.TOP_PAID
                )
            )
        }

        return GamesApplePageData(
            storefront = storefront,
            langCode = langCode,
            ribbonPills = ribbonPills,
            heroItems = heroItems,
            shelves = shelves,
            fetchedAtMs = System.currentTimeMillis()
        )
    }

    private fun parseRibbonBar(items: JsonArray, out: MutableList<GamesRibbonPillItem>) {
        val innerItems = items.firstOrNull()
            ?.takeIf { it.isJsonObject }
            ?.asJsonObject
            ?.arr("items")
            ?: items

        val seenIds = HashSet<String>()
        val seenTitles = HashSet<String>()
        for (i in 0 until innerItems.size()) {
            val itemObj = innerItems[i].takeIf { it.isJsonObject }?.asJsonObject ?: continue
            runCatching {
                // Keep exact Apple category title verbatim (no slicing/regex truncation)
                val title = GamesCopySanitizer.decodeHtmlEntities(itemObj.str("title"))
                    .replace('\u00A0', ' ').trim()
                if (title.isBlank()) return@runCatching
                val clickAction = itemObj.obj("clickAction")
                val pageUrl = clickAction?.str("pageUrl").orEmpty()
                val destId = clickAction?.obj("destination")?.str("id").orEmpty()
                val id = destId.ifBlank { title.lowercase(Locale.ROOT) }
                val normTitle = title.lowercase(Locale.ROOT)
                if (!seenIds.add(id) || !seenTitles.add(normTitle)) return@runCatching
                val iconUrl = resolveArtworkUrl(itemObj.obj("artwork"), width = 96, height = 96, format = "png")
                out += GamesRibbonPillItem(
                    id = id,
                    title = title,
                    iconUrl = iconUrl,
                    pageUrl = pageUrl,
                    categoryId = destId
                )
            }
        }
    }

    private fun parseHeroCarousel(
        items: JsonArray,
        langCode: String,
        out: MutableList<GamesHeroEditorialItem>
    ) {
        val seenIds = HashSet<String>()
        for (i in 0 until items.size()) {
            val obj = items[i].takeIf { it.isJsonObject }?.asJsonObject ?: continue
            runCatching {
                val lockupObj = obj.obj("lockup")
                val lockup = lockupObj?.let(::parseSingleLockup)
                if (lockup != null && lockup.isArcade) return@runCatching

                // Always read the editorial card's own caption/title/subtitle (NEVER overwrite with Play metadata)
                val rawCaption = obj.str("caption").ifBlank { obj.str("heading") }
                val rawTitle = obj.str("title").ifBlank { lockup?.title.orEmpty() }
                val rawSubtitle = obj.str("subtitle").ifBlank { lockup?.subtitle.orEmpty() }
                if (rawTitle.isBlank()) return@runCatching
                if (GamesCopySanitizer.isExcludedHardwareOrArcadeShelf(rawTitle, "$rawCaption $rawSubtitle")) {
                    return@runCatching
                }

                val artworkObj = obj.obj("portraitArtwork")
                    ?: obj.obj("editorialArtwork")
                    ?: obj.obj("artwork")
                val artworkUrl = resolveHeroArtworkUrl(artworkObj)
                if (artworkUrl.isBlank()) return@runCatching

                val bgColor = parseRgbColor(artworkObj?.obj("backgroundColor"))
                val textColor = parseRgbColor(artworkObj?.obj("textColor"))
                    ?: parseRgbColor(artworkObj?.obj("textColor1"))

                val pageUrl = obj.obj("clickAction")?.str("pageUrl").orEmpty()
                val adamId = obj.str("adamId").ifBlank { lockup?.adamId.orEmpty() }
                val id = adamId.ifBlank { "hero_$i" }
                if (!seenIds.add(id)) return@runCatching

                out += GamesHeroEditorialItem(
                    id = id,
                    adamId = adamId,
                    caption = GamesCopySanitizer.sanitizeBadge(rawCaption, langCode),
                    title = GamesCopySanitizer.sanitizeTitle(rawTitle, langCode),
                    subtitle = GamesCopySanitizer.sanitizeSubtitle(rawSubtitle, langCode),
                    artworkUrl = artworkUrl,
                    bgColorArgb = bgColor,
                    textColorArgb = textColor,
                    badgeText = "",
                    pageUrl = pageUrl,
                    lockup = lockup
                )
            }
        }
    }

    private fun parseEditorialBricks(
        items: JsonArray,
        storefront: String,
        langCode: String
    ): List<GamesEditorialBrickItem> {
        val out = ArrayList<GamesEditorialBrickItem>(items.size())
        for (i in 0 until items.size()) {
            val obj = items[i].takeIf { it.isJsonObject }?.asJsonObject ?: continue
            runCatching {
                val clickAction = obj.obj("clickAction")
                val rawTitle = obj.str("shortEditorialDescription")
                    .ifBlank { clickAction?.str("title").orEmpty() }
                    .ifBlank { obj.str("accessibilityLabel") }
                    .replace('\u00A0', ' ')
                    .trim()
                if (rawTitle.isBlank()) return@runCatching
                if (GamesCopySanitizer.isExcludedAwardOrEditorialCard(rawTitle)) return@runCatching

                val artworkObj = obj.arr("artworks")?.firstOrNull()
                    ?.takeIf { it.isJsonObject }?.asJsonObject
                    ?: obj.obj("artwork")
                val artworkUrl = resolveWideBannerArtworkUrl(artworkObj)
                if (artworkUrl.isBlank()) return@runCatching

                val bgColor = parseRgbColor(artworkObj?.obj("backgroundColor"))
                val pageUrl = resolveActionStoryUrl(clickAction, storefront, langCode)
                val destId = clickAction?.obj("destination")?.str("id").orEmpty()
                val id = destId.ifBlank { "brick_${i}_${slug(rawTitle)}" }

                out += GamesEditorialBrickItem(
                    id = id,
                    title = GamesCopySanitizer.sanitizeTitle(rawTitle, langCode),
                    subtitle = "",
                    artworkUrl = artworkUrl,
                    bgColorArgb = bgColor,
                    pageUrl = pageUrl
                )
            }
        }
        return out
    }

    private fun parseBreakoutItem(
        items: JsonArray,
        storefront: String,
        langCode: String,
        index: Int
    ): GamesBreakoutItem? {
        val obj = items.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
        val details = obj.obj("details")
        val rawEyebrow = details?.str("badge").orEmpty().ifBlank { obj.str("badge") }
        val rawTitle = details?.str("title").orEmpty().ifBlank { obj.str("title") }
        val rawSubtitle = details?.str("description").orEmpty().ifBlank { obj.str("subtitle") }
        if (rawTitle.isBlank()) return null

        val portraitVideoObj = obj.obj("portraitVideo") ?: obj.obj("video")
        val primaryVideoUrl = portraitVideoObj?.str("videoUrl").orEmpty()
        val videoUrl = primaryVideoUrl.ifBlank { extractFallbackVideoUrl(obj) }
        val artworkObj = obj.obj("artwork") ?: portraitVideoObj?.obj("preview")
        val artworkUrl = resolveArtworkUrl(artworkObj, width = 1080, height = 1080, format = "jpg")
        if (artworkUrl.isBlank() && videoUrl.isBlank()) return null

        val bgColor = parseRgbColor(obj.obj("backgroundColor"))
            ?: parseRgbColor(artworkObj?.obj("backgroundColor"))
        val clickAction = obj.obj("clickAction") ?: details?.obj("callToActionButtonAction")
        val pageUrl = resolveActionStoryUrl(clickAction, storefront, langCode)

        return GamesBreakoutItem(
            id = "breakout_$index",
            eyebrow = GamesCopySanitizer.sanitizeBadge(rawEyebrow, langCode),
            title = GamesCopySanitizer.sanitizeTitle(rawTitle, langCode),
            subtitle = GamesCopySanitizer.sanitizeSubtitle(rawSubtitle, langCode),
            artworkUrl = artworkUrl,
            videoUrl = videoUrl,
            bgColorArgb = bgColor,
            pageUrl = pageUrl
        )
    }

    private fun parseCategoryBricks(items: JsonArray): List<GamesCategoryTileItem> {
        val out = ArrayList<GamesCategoryTileItem>(items.size())
        val seen = HashSet<String>()
        for (i in 0 until items.size()) {
            val obj = items[i].takeIf { it.isJsonObject }?.asJsonObject ?: continue
            runCatching {
                val clickAction = obj.obj("clickAction")
                val title = GamesCopySanitizer.decodeHtmlEntities(
                    obj.str("shortEditorialDescription")
                        .ifBlank { clickAction?.str("title").orEmpty() }
                        .ifBlank { obj.str("accessibilityLabel") }
                )
                    .replace('\u00A0', ' ')
                    .trim()
                if (title.isBlank()) return@runCatching
                val destId = clickAction?.obj("destination")?.str("id").orEmpty()
                val id = destId.ifBlank { title.lowercase(Locale.ROOT) }
                if (!seen.add(id)) return@runCatching

                val artworkObj = obj.arr("artworks")?.firstOrNull()
                    ?.takeIf { it.isJsonObject }?.asJsonObject
                    ?: obj.obj("artwork")
                val artworkUrl = resolveCategoryTileArtworkUrl(artworkObj)
                val bgColor = parseRgbColor(artworkObj?.obj("backgroundColor"))
                val pageUrl = clickAction?.str("pageUrl").orEmpty()

                out += GamesCategoryTileItem(
                    id = id,
                    title = title,
                    artworkUrl = artworkUrl,
                    bgColorArgb = bgColor,
                    pageUrl = pageUrl,
                    categoryId = destId
                )
            }
        }
        return out
    }

    private fun resolveActionStoryUrl(
        clickAction: JsonObject?,
        storefront: String,
        langCode: String
    ): String {
        if (clickAction == null) return ""
        val direct = clickAction.str("pageUrl").ifBlank { clickAction.str("url") }
        if (direct.isNotBlank()) return direct
        val dest = clickAction.obj("destination") ?: return ""
        val destKind = dest.str("\$kind")
        val destId = dest.str("id")
        if (destId.isNotBlank() && destKind.contains("Article", ignoreCase = true)) {
            return "https://apps.apple.com/$storefront/iphone/story/id$destId?l=$langCode"
        }
        return ""
    }

    private fun parseAppEvents(items: JsonArray, langCode: String): List<GamesAppEventItem> {
        val out = ArrayList<GamesAppEventItem>()
        for (i in 0 until items.size()) {
            val obj = items[i].takeIf { it.isJsonObject }?.asJsonObject ?: continue
            runCatching {
                val lockupObj = obj.obj("lockup") ?: return@runCatching
                val lockup = parseSingleLockup(lockupObj) ?: return@runCatching
                if (lockup.isArcade) return@runCatching

                val rawTitle = obj.str("title").ifBlank { lockup.title }
                val rawSubtitle = obj.str("subtitle").ifBlank { lockup.subtitle }
                val rawBadge = obj.str("badge")
                    .ifBlank { obj.obj("badge")?.str("displayText").orEmpty() }
                    .ifBlank { obj.str("caption") }

                val artworkObj = obj.obj("moduleArtwork") ?: obj.obj("artwork")
                val artworkUrl = resolveArtworkUrl(artworkObj, width = 960, height = 540, format = "jpg")
                if (artworkUrl.isBlank()) return@runCatching

                val formattedDate = extractFormattedDate(obj)
                val pageUrl = obj.obj("clickAction")?.str("pageUrl").orEmpty()
                val id = obj.str("id").ifBlank { obj.str("adamId").ifBlank { "event_${lockup.adamId}_$i" } }

                out += GamesAppEventItem(
                    id = id,
                    badge = GamesCopySanitizer.sanitizeBadge(rawBadge, langCode),
                    formattedDate = formattedDate,
                    title = GamesCopySanitizer.sanitizeTitle(rawTitle, langCode),
                    subtitle = GamesCopySanitizer.sanitizeSubtitle(rawSubtitle, langCode),
                    artworkUrl = artworkUrl,
                    bgColorArgb = parseRgbColor(artworkObj?.obj("backgroundColor")),
                    pageUrl = pageUrl,
                    lockup = lockup
                )
            }
        }
        return out
    }

    private fun parseLockups(items: JsonArray): List<GamesAppleLockup> {
        val out = ArrayList<GamesAppleLockup>(items.size())
        val seen = HashSet<String>()
        for (i in 0 until items.size()) {
            val obj = items[i].takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val lockup = runCatching { parseSingleLockup(obj) }.getOrNull() ?: continue
            if (lockup.isArcade) continue
            val dedupeKey = lockup.bundleId.ifBlank { lockup.adamId.ifBlank { lockup.title.lowercase(Locale.US) } }
            if (seen.add(dedupeKey)) {
                out += lockup
            }
        }
        return out
    }

    private fun parseSingleLockup(obj: JsonObject): GamesAppleLockup? {
        val title = GamesCopySanitizer.decodeHtmlEntities(obj.str("title")).trim()
        if (title.isBlank()) return null

        val adamId = obj.str("adamId").trim()
        val bundleId = obj.str("bundleId").trim()
        val subtitle = GamesCopySanitizer.decodeHtmlEntities(
            obj.str("subtitle").ifBlank { obj.str("developerTagline") }
        ).trim()
        val developer = obj.str("developerName")
            .ifBlank { obj.obj("buttonAction")?.obj("purchaseConfiguration")?.str("vendor").orEmpty() }
            .trim()
        val rating = obj.get("rating")?.takeIf { it.isJsonPrimitive }?.asFloat ?: 0f
        val iconUrl = resolveArtworkUrl(obj.obj("icon"), width = 256, height = 256, format = "jpg")

        val offerProps = obj.obj("offerDisplayProperties")
        val purchaseConfig = obj.obj("buttonAction")?.obj("purchaseConfiguration")
        val isArcade = offerProps?.bool("isArcadeApp") == true ||
            purchaseConfig?.bool("isArcadeApp") == true ||
            title.endsWith("+") ||
            bundleId.contains("arcade", ignoreCase = true)

        val isFree = offerProps?.bool("isFree") ?: true
        val lockupPageUrl = obj.obj("clickAction")?.str("pageUrl").orEmpty()
            .ifBlank { obj.str("canonicalURL") }
            .ifBlank { obj.str("url") }
        val canonicalSlug = extractCanonicalSlugFromUrl(lockupPageUrl)

        return GamesAppleLockup(
            adamId = adamId,
            bundleId = bundleId,
            title = title,
            subtitle = subtitle,
            developerName = developer,
            rating = rating,
            iconUrl = iconUrl,
            isFree = isFree,
            isArcade = isArcade,
            canonicalSlug = canonicalSlug
        )
    }

    private fun extractCanonicalSlugFromUrl(pageUrl: String): String {
        if (pageUrl.isBlank()) return ""
        val match = APP_SLUG_REGEX.find(pageUrl) ?: return ""
        val raw = match.groupValues.getOrNull(1)?.trim().orEmpty()
        if (raw.isBlank() || (raw.startsWith("id", ignoreCase = true) && raw.drop(2).all { it.isDigit() })) {
            return ""
        }
        val decoded = runCatching { java.net.URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
        val cleaned = decoded
            .replace('-', ' ')
            .replace('_', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()
            .lowercase(Locale.US)
        return if (cleaned.any { it in 'a'..'z' }) cleaned else ""
    }

    private fun detectChartType(shelfObj: JsonObject, rawTitle: String): GamesChartType {
        val lower = GamesCopySanitizer.stripArabicDiacritics(rawTitle)
            .replace('\u00A0', ' ')
            .lowercase(Locale.ROOT)
            .trim()
        if (YEAR_PREFIX_REGEX.containsMatchIn(lower)) return GamesChartType.NONE

        val seeAllUrl = shelfObj.obj("header")?.obj("seeAllAction")?.str("pageUrl").orEmpty()
            .ifBlank { shelfObj.obj("seeAllAction")?.str("pageUrl").orEmpty() }
            .lowercase(Locale.US)

        if (seeAllUrl.contains("top-free") || seeAllUrl.contains("top_free")) return GamesChartType.TOP_FREE
        if (seeAllUrl.contains("top-paid") || seeAllUrl.contains("top_paid")) return GamesChartType.TOP_PAID

        if (TOP_FREE_TITLES.any { lower == it || lower.startsWith(it) }) return GamesChartType.TOP_FREE
        if (TOP_PAID_TITLES.any { lower == it || lower.startsWith(it) }) return GamesChartType.TOP_PAID
        if (TOP_PLAYED_TITLES.any { lower == it || lower.startsWith(it) }) return GamesChartType.TOP_PLAYED
        return GamesChartType.NONE
    }

    private fun extractFormattedDate(obj: JsonObject): String {
        val dates = obj.arr("appEventFormattedDates") ?: obj.arr("formattedDates") ?: return ""
        val first = dates.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject ?: return ""
        return first.str("displayText").trim()
    }

    private fun resolveHeroArtworkUrl(artworkObj: JsonObject?): String {
        if (artworkObj == null) return ""
        val template = artworkObj.str("template")
        if (template.isBlank()) return ""
        val rawCrop = artworkObj.str("crop").ifBlank { "sr" }
        val nativeW = artworkObj.int("width", 1080)
        val nativeH = artworkObj.int("height", 1080)
        // Request natural 1:1 mobile framing (1080x1080) matching Apple's compact ~0.92f hero card (zero 2x zoom!)
        val effectiveCrop = if (rawCrop.equals("sr", ignoreCase = true) && nativeW > nativeH * 2) {
            "cc"
        } else {
            rawCrop
        }
        return template
            .replace("{w}", "1600")
            .replace("{h}", "1600")
            .replace("{c}", effectiveCrop)
            .replace("{f}", "jpg")
    }

    private fun resolveWideBannerArtworkUrl(artworkObj: JsonObject?): String {
        if (artworkObj == null) return ""
        val template = artworkObj.str("template")
        if (template.isBlank()) return ""
        // Keep Apple's native crop ("sr" / "bb") at 16:9 (1600x900) so wide editorial banners stay crisp on tablets
        val crop = artworkObj.str("crop").ifBlank { "sr" }
        return template
            .replace("{w}", "1600")
            .replace("{h}", "900")
            .replace("{c}", crop)
            .replace("{f}", "jpg")
    }

    private fun resolveCategoryTileArtworkUrl(artworkObj: JsonObject?): String {
        if (artworkObj == null) return ""
        val template = artworkObj.str("template")
        if (template.isBlank()) return ""
        // Apple's categoryBrick uses native 1191x670 SCB.ApSCBL01 full-bleed landscape artwork
        val crop = artworkObj.str("crop").ifBlank { "SCB.ApSCBL01" }
        return template
            .replace("{w}", "900")
            .replace("{h}", "510")
            .replace("{c}", crop)
            .replace("{f}", "jpg")
    }

    private fun resolveArtworkUrl(
        artworkObj: JsonObject?,
        width: Int,
        height: Int,
        format: String
    ): String {
        if (artworkObj == null) return ""
        val template = artworkObj.str("template")
        if (template.isBlank()) return ""
        val crop = artworkObj.str("crop").ifBlank { "bb" }
        return template
            .replace("{w}", width.toString())
            .replace("{h}", height.toString())
            .replace("{c}", crop)
            .replace("{f}", format)
    }

    private fun parseRgbColor(obj: JsonObject?): Long? {
        if (obj == null) return null
        val r = obj.get("red")?.takeIf { it.isJsonPrimitive }?.asDouble ?: return null
        val g = obj.get("green")?.takeIf { it.isJsonPrimitive }?.asDouble ?: return null
        val b = obj.get("blue")?.takeIf { it.isJsonPrimitive }?.asDouble ?: return null
        val ri = (r.coerceIn(0.0, 1.0) * 255.0).toInt()
        val gi = (g.coerceIn(0.0, 1.0) * 255.0).toInt()
        val bi = (b.coerceIn(0.0, 1.0) * 255.0).toInt()
        return (0xFFL shl 24) or (ri.toLong() shl 16) or (gi.toLong() shl 8) or bi.toLong()
    }

    suspend fun fetchGamesEditorialDetail(
        pageUrl: String,
        storefront: String = activeStorefront(),
        langCode: String = activeLanguageCode()
    ): GamesEditorialDetailData = withContext(Dispatchers.IO) {
        val sf = storefront.lowercase(Locale.US).ifBlank { "us" }
        val lang = langCode.lowercase(Locale.US).ifBlank { "en" }
        val targetUrl = if (pageUrl.contains("l=")) {
            pageUrl
        } else {
            val sep = if (pageUrl.contains("?")) "&" else "?"
            "$pageUrl${sep}l=$lang"
        }
        val acceptLang = if (lang == "en") "en-US,en;q=0.9" else "$lang,en-US;q=0.7"
        val request = Request.Builder()
            .url(targetUrl)
            .header("User-Agent", SAFARI_UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", acceptLang)
            .build()

        val html = try {
            NetworkModule.okHttpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext GamesEditorialDetailData()
                resp.body.string()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            return@withContext GamesEditorialDetailData()
        }

        val jsonText = extractSerializedServerData(html)
            ?: return@withContext GamesEditorialDetailData()
        parseEditorialDetailJson(jsonText, sf, lang)
    }

    private fun parseEditorialDetailJson(
        jsonText: String,
        storefront: String,
        langCode: String
    ): GamesEditorialDetailData {
        val root = runCatching { JsonParser.parseString(jsonText).asJsonObject }.getOrNull()
            ?: return GamesEditorialDetailData()
        val pageData = root.getAsJsonArray("data")
            ?.firstOrNull()
            ?.takeIf { it.isJsonObject }
            ?.asJsonObject
            ?.getAsJsonObject("data")
            ?: root

        val cardObj = pageData.obj("card") ?: pageData.obj("editorialStoryCard")
        val heroHeading = GamesCopySanitizer.sanitizeBadge(
            cardObj?.str("heading").orEmpty(),
            langCode
        )
        val heroTitle = GamesCopySanitizer.sanitizeTitle(
            cardObj?.str("title").orEmpty().ifBlank { pageData.str("title") },
            langCode
        )
        val heroSubtitle = GamesCopySanitizer.sanitizeSubtitle(
            cardObj?.str("subtitle").orEmpty().ifBlank { pageData.str("subtitle") },
            langCode
        )
        val mediaObj = cardObj?.obj("media")
        val heroVideoObj = mediaObj?.arr("videos")?.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject
            ?: mediaObj?.obj("video")
        val primaryHeroVideoUrl = heroVideoObj?.str("videoUrl").orEmpty()
        val heroVideoUrl = primaryHeroVideoUrl.ifBlank { extractFallbackVideoUrl(cardObj) }
        val heroArtworkObj = mediaObj?.arr("artworks")?.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject
            ?: mediaObj?.obj("artwork")
            ?: heroVideoObj?.obj("preview")
            ?: cardObj?.obj("artwork")
        val heroArtworkUrl = resolveArtworkUrl(heroArtworkObj, width = 1080, height = 1080, format = "jpg")
        val heroBgColor = parseRgbColor(heroVideoObj?.obj("preview")?.obj("backgroundColor"))
            ?: parseRgbColor(heroArtworkObj?.obj("backgroundColor"))
            ?: parseRgbColor(cardObj?.obj("backgroundColor"))
        val heroLockup = (cardObj?.obj("overlay")?.obj("lockup")
            ?: cardObj?.obj("lockup")
            ?: pageData.obj("lockup"))?.let { runCatching { parseSingleLockup(it) }.getOrNull() }

        val shelvesJson = pageData.arr("shelves") ?: JsonArray()
        val blocks = ArrayList<GamesEditorialDetailBlock>()
        var skipUntilNextSection = false

        for (i in 0 until shelvesJson.size()) {
            val sh = shelvesJson[i].takeIf { it.isJsonObject }?.asJsonObject ?: continue
            runCatching {
                val ct = sh.str("contentType").ifBlank { sh.str("\$kind") }
                val headerObj = sh.obj("header")
                val rawHeading = headerObj?.str("title").orEmpty().ifBlank { sh.str("title") }
                val items = sh.arr("items") ?: JsonArray()

                // Filter out Mac / Apple TV / Apple Watch / Vision Pro / Apple Arcade award sections
                if (rawHeading.isNotBlank()) {
                    if (GamesCopySanitizer.isExcludedHardwareOrArcadeShelf(rawHeading) ||
                        GamesCopySanitizer.isExcludedAwardOrEditorialCard(rawHeading)
                    ) {
                        skipUntilNextSection = true
                        return@runCatching
                    } else {
                        skipUntilNextSection = false
                    }
                }
                if (ct.equals("horizontalRule", ignoreCase = true)) {
                    skipUntilNextSection = false
                    val last = blocks.lastOrNull()
                    if (last != null &&
                        last !is GamesEditorialDetailBlock.Divider &&
                        last !is GamesEditorialDetailBlock.Ornament
                    ) {
                        blocks += GamesEditorialDetailBlock.Divider("div_$i")
                    }
                    return@runCatching
                }
                if (skipUntilNextSection) return@runCatching

                when {
                    ct.equals("quote", ignoreCase = true) -> {
                        val first = items.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject
                        val rawQuote = stripHtmlTags(first?.str("text").orEmpty().ifBlank { first?.str("quote").orEmpty() })
                        val cleanQuote = GamesCopySanitizer.sanitizeSubtitle(rawQuote, langCode)
                        val cleanCredit = GamesCopySanitizer.sanitizeTitle(first?.str("credit").orEmpty(), langCode)
                        if (cleanQuote.isNotBlank()) {
                            blocks += GamesEditorialDetailBlock.Quote("qt_$i", cleanQuote, cleanCredit)
                        }
                    }

                    ct.equals("paragraph", ignoreCase = true) -> {
                        val cleanHeading = GamesCopySanitizer.sanitizeTitle(rawHeading, langCode)
                        if (cleanHeading.isNotBlank()) {
                            blocks += GamesEditorialDetailBlock.Heading("hd_$i", cleanHeading)
                        }
                        val first = items.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject
                        val rawText = first?.str("text").orEmpty()
                        val plainText = stripHtmlTags(rawText)
                        val cleanText = GamesCopySanitizer.sanitizeSubtitle(plainText, langCode)
                        if (cleanText.isNotBlank()) {
                            val style = first?.str("style").orEmpty()
                            if (style.contains("quote", ignoreCase = true)) {
                                blocks += GamesEditorialDetailBlock.Quote("qt_$i", cleanText)
                            } else {
                                blocks += GamesEditorialDetailBlock.Paragraph("pg_$i", cleanText)
                            }
                        }
                    }

                    ct.equals("framedArtwork", ignoreCase = true) -> {
                        val first = items.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject
                        val art = first?.obj("artwork")
                        val nativeW = art?.int("width", 1080) ?: 1080
                        val nativeH = art?.int("height", 608) ?: 608
                        val hasRounded = first?.bool("hasRoundedCorners") ?: true
                        val isOrnament = !hasRounded && nativeH > 0 && nativeW > nativeH * 3
                        if (isOrnament) {
                            val last = blocks.lastOrNull()
                            if (last !is GamesEditorialDetailBlock.Ornament &&
                                last !is GamesEditorialDetailBlock.Divider
                            ) {
                                blocks += GamesEditorialDetailBlock.Ornament("orn_$i", "")
                            }
                        } else {
                            val url = resolveWideBannerArtworkUrl(art)
                            if (url.isNotBlank()) {
                                blocks += GamesEditorialDetailBlock.Artwork(
                                    id = "art_$i",
                                    artworkUrl = url,
                                    caption = GamesCopySanitizer.sanitizeSubtitle(first?.str("caption").orEmpty(), langCode),
                                    bgColorArgb = parseRgbColor(art?.obj("backgroundColor"))
                                )
                            }
                        }
                    }

                    ct.equals("framedVideo", ignoreCase = true) -> {
                        val first = items.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject
                        val videoObj = first?.obj("video")
                        val primaryVUrl = videoObj?.str("videoUrl").orEmpty()
                        val vUrl = primaryVUrl.ifBlank { extractFallbackVideoUrl(first) }
                        val preview = videoObj?.obj("preview")
                        val pw = preview?.int("width", 1080) ?: 1080
                        val ph = preview?.int("height", 1080) ?: 1080
                        val initialAspect = if (pw > 0 && ph > 0) (pw.toFloat() / ph.toFloat()).coerceIn(0.6f, 2.2f) else 1f
                        val pUrl = resolveArtworkUrl(preview, width = 1080, height = (1080f / initialAspect).toInt().coerceIn(500, 1800), format = "jpg")
                        val cap = GamesCopySanitizer.sanitizeSubtitle(first?.str("caption").orEmpty(), langCode)
                        if (vUrl.isNotBlank()) {
                            blocks += GamesEditorialDetailBlock.Video(
                                id = "vid_$i",
                                videoUrl = vUrl,
                                previewUrl = pUrl,
                                caption = cap,
                                aspectRatio = initialAspect,
                                bgColorArgb = parseRgbColor(preview?.obj("backgroundColor"))
                            )
                        } else if (pUrl.isNotBlank()) {
                            blocks += GamesEditorialDetailBlock.Artwork(
                                id = "vidart_$i",
                                artworkUrl = pUrl,
                                caption = cap,
                                bgColorArgb = parseRgbColor(preview?.obj("backgroundColor"))
                            )
                        }
                    }

                    ct.equals("smallLockup", ignoreCase = true) ||
                        ct.equals("mediumLockup", ignoreCase = true) ||
                        ct.equals("largeLockup", ignoreCase = true) -> {
                        val lockups = parseLockups(items)
                        if (lockups.isNotEmpty()) {
                            blocks += GamesEditorialDetailBlock.GameLockupGroup(
                                id = "lockups_$i",
                                heading = GamesCopySanitizer.sanitizeTitle(rawHeading, langCode),
                                lockups = lockups
                            )
                        }
                    }

                    ct.equals("smallStoryCard", ignoreCase = true) ||
                        ct.equals("brick", ignoreCase = true) -> {
                        val cards = ArrayList<GamesEditorialBrickItem>()
                        for (j in 0 until items.size()) {
                            val cObj = items[j].takeIf { it.isJsonObject }?.asJsonObject ?: continue
                            val cTitle = GamesCopySanitizer.sanitizeTitle(
                                cObj.str("title")
                                    .ifBlank { cObj.str("shortTitle") }
                                    .ifBlank { cObj.str("shortEditorialDescription") }
                                    .ifBlank { cObj.obj("clickAction")?.str("title").orEmpty() },
                                langCode
                            )
                            val cHeading = GamesCopySanitizer.sanitizeBadge(cObj.str("heading"), langCode)
                            if (cTitle.isBlank() || GamesCopySanitizer.isExcludedAwardOrEditorialCard("$cHeading $cTitle")) {
                                continue
                            }
                            val mediaArt = cObj.obj("media")?.arr("artworks")?.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject
                                ?: cObj.obj("media")?.obj("artwork")
                                ?: cObj.arr("artworks")?.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject
                                ?: cObj.obj("artwork")
                            // Clamp to native width/height (e.g. 800x450 SCS.ApDPCS01 -> HTTP 200, never upscaled!)
                            val nativeW = mediaArt?.int("width", 800)?.coerceAtMost(800) ?: 800
                            val nativeH = mediaArt?.int("height", 450)?.coerceAtMost(450) ?: 450
                            val cUrl = resolveArtworkUrl(mediaArt, width = nativeW, height = nativeH, format = "jpg")
                            if (cUrl.isBlank()) continue
                            val cPageUrl = resolveActionStoryUrl(cObj.obj("clickAction"), storefront, langCode)
                            cards += GamesEditorialBrickItem(
                                id = "sc_${i}_$j",
                                title = cTitle,
                                subtitle = cHeading,
                                artworkUrl = cUrl,
                                bgColorArgb = parseRgbColor(mediaArt?.obj("backgroundColor")),
                                pageUrl = cPageUrl
                            )
                        }
                        if (cards.isNotEmpty()) {
                            blocks += GamesEditorialDetailBlock.StoryCarousel(
                                id = "carousel_$i",
                                heading = GamesCopySanitizer.sanitizeTitle(rawHeading, langCode),
                                cards = cards
                            )
                        }
                    }
                }
            }
        }

        return GamesEditorialDetailData(
            eyebrow = heroHeading,
            title = heroTitle,
            subtitle = heroSubtitle,
            artworkUrl = heroArtworkUrl,
            videoUrl = heroVideoUrl,
            bgColorArgb = heroBgColor,
            heroLockup = heroLockup,
            blocks = blocks
        )
    }

    private fun stripHtmlTags(raw: String): String {
        if (raw.isBlank()) return ""
        val withoutTags = raw
            .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("</p>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("<[^>]+>"), "")
        return GamesCopySanitizer.decodeHtmlEntities(withoutTags)
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }

    /**
     * Secondary fallback-only `.m3u8` / `.mp4` extractor used ONLY when primary video key
     * lookup returns blank. Recursively scans nested JSON objects/arrays up to [maxDepth]
     * (default 5), ignoring static image URLs and preferring mobile/portrait/square hints
     * when multiple streams are present.
     */
    private fun extractFallbackVideoUrl(root: JsonElement?, maxDepth: Int = 5): String {
        if (root == null || root.isJsonNull) return ""
        val candidates = ArrayList<Pair<String, Int>>(4)
        collectFallbackVideoUrls(root, keyHint = "", depth = 0, maxDepth = maxDepth, out = candidates)
        return candidates.maxByOrNull { it.second }?.first.orEmpty()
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
                val raw = el.asString.trim()
                if (raw.startsWith("https://", ignoreCase = true)) {
                    val pathLower = raw.substringBefore('?').substringBefore('#').lowercase(Locale.US)
                    val isImage = pathLower.endsWith(".jpg") || pathLower.endsWith(".jpeg") ||
                        pathLower.endsWith(".png") || pathLower.endsWith(".webp") || pathLower.endsWith(".gif")
                    if (!isImage && (pathLower.endsWith(".m3u8") || pathLower.endsWith(".mp4"))) {
                        val hintLower = "$keyHint $raw".lowercase(Locale.US)
                        var score = if (pathLower.endsWith(".m3u8")) 10 else 5
                        if (hintLower.contains("portrait") || hintLower.contains("mobile") ||
                            hintLower.contains("square") || hintLower.contains("vertical")
                        ) {
                            score += 20
                        }
                        out += raw to score
                    }
                }
            }
            el.isJsonObject -> {
                for ((k, v) in el.asJsonObject.entrySet()) {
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

    private val roomLockupsCache = java.util.concurrent.ConcurrentHashMap<String, List<GamesAppleLockup>>()

    /** Fetches full curated lockup items from an Apple Games `seeAllAction` room URL (cached in memory). */
    fun fetchRoomLockups(seeAllUrl: String, langCode: String): List<GamesAppleLockup> {
        val cleanUrl = seeAllUrl.trim().takeIf { it.startsWith("https://", ignoreCase = true) } ?: return emptyList()
        roomLockupsCache[cleanUrl]?.let { return it }
        val acceptLang = if (langCode == "en") "en-US,en;q=0.9" else "$langCode,en-US;q=0.7"
        val html = runCatching {
            val req = Request.Builder()
                .url(cleanUrl)
                .header("User-Agent", SAFARI_UA)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", acceptLang)
                .build()
            NetworkModule.okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) null else resp.body.string().takeIf { it.isNotBlank() }
            }
        }.getOrNull() ?: return emptyList()
        val jsonText = extractSerializedServerData(html) ?: return emptyList()
        val root = runCatching { JsonParser.parseString(jsonText).asJsonObject }.getOrNull() ?: return emptyList()
        val pageData = root.getAsJsonArray("data")
            ?.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject
            ?.getAsJsonObject("data")
            ?: root
        val shelvesJson = pageData.getAsJsonArray("shelves") ?: return emptyList()
        val collected = ArrayList<GamesAppleLockup>()
        for (i in 0 until shelvesJson.size()) {
            val sh = shelvesJson[i].takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val items = sh.arr("items") ?: continue
            collected.addAll(parseLockups(items))
        }
        val deduped = collected.distinctBy { it.adamId.ifBlank { it.title.lowercase(Locale.US) } }
        if (deduped.isNotEmpty()) {
            roomLockupsCache[cleanUrl] = deduped
        }
        return deduped
    }

    private fun extractShelfSeeAllUrl(shelfObj: JsonObject, headerObj: JsonObject?): String? {
        val candidates = listOf(
            shelfObj.obj("seeAllAction")?.str("pageUrl"),
            shelfObj.obj("seeAllAction")?.str("actionUrl"),
            shelfObj.obj("seeAllAction")?.str("url"),
            headerObj?.obj("titleAction")?.str("pageUrl"),
            headerObj?.obj("seeAllAction")?.str("pageUrl"),
            headerObj?.obj("action")?.str("pageUrl")
        )
        return candidates.firstOrNull { !it.isNullOrBlank() && it.startsWith("https://", ignoreCase = true) }
    }

    private fun extractSerializedServerData(html: String): String? {
        val markerIdx = html.indexOf("id=\"serialized-server-data\"")
            .takeIf { it >= 0 }
            ?: html.indexOf("id='serialized-server-data'")
        if (markerIdx < 0) return null
        val startTagEnd = html.indexOf('>', markerIdx)
        if (startTagEnd < 0) return null
        val closeTagStart = html.indexOf("</script>", startTagEnd + 1)
        if (closeTagStart < 0) return null
        return html.substring(startTagEnd + 1, closeTagStart).trim()
    }

    private fun slug(title: String): String =
        title.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "_").take(24)

    private fun uniqueShelfId(base: String, seen: MutableSet<String>): String {
        var candidate = base
        var suffix = 2
        while (!seen.add(candidate)) {
            candidate = "${base}_$suffix"
            suffix++
        }
        return candidate
    }

    private fun JsonObject.str(key: String): String =
        get(key)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()

    private fun JsonObject.bool(key: String): Boolean? =
        get(key)?.takeIf { it.isJsonPrimitive }?.asBoolean

    private fun JsonObject.int(key: String, default: Int): Int =
        get(key)?.takeIf { it.isJsonPrimitive }?.asInt ?: default

    private fun JsonObject.obj(key: String): JsonObject? =
        get(key)?.takeIf { it.isJsonObject }?.asJsonObject

    private fun JsonObject.arr(key: String): JsonArray? =
        get(key)?.takeIf { it.isJsonArray }?.asJsonArray

    private fun JsonArray.firstOrNull(): JsonElement? =
        if (size() > 0) get(0) else null

    companion object {
        private const val TAG = "AppleGamesTabSource"
        private val APP_SLUG_REGEX = Regex("""/app/([^/?#]+)/id\d+""", RegexOption.IGNORE_CASE)
        private const val SAFARI_UA =
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 " +
                "(KHTML, like Gecko) Version/17.5 Safari/605.1.15"

        private val YEAR_PREFIX_REGEX = Regex("""^\d{4}\b""")

        private val TOP_FREE_TITLES = listOf(
            "top free games",
            "أفضل الألعاب المجانية",
            "أكثر الألعاب المجانية",
            "top-gratis-spiele",
            "top gratis-spiele",
            "juegos gratis más populares",
            "top jeux gratuits",
            "giochi gratuiti più scaricati",
            "無料ゲームランキング",
            "인기 무료 게임",
            "jogos grátis mais baixados",
            "топ бесплатных игр",
            "en popüler ücretsiz oyunlar",
            "免费游戏排行"
        )

        private val TOP_PAID_TITLES = listOf(
            "top paid games",
            "أفضل الألعاب المدفوعة",
            "أكثر الألعاب المدفوعة",
            "top-kauf-spiele",
            "juegos de pago más populares",
            "top jeux payants",
            "giochi a pagamento più scaricati",
            "有料ゲームランキング",
            "인기 유료 게임",
            "jogos pagos mais baixados",
            "топ платных игр",
            "en popüler ücretli oyunlar",
            "付费游戏排行"
        )

        private val TOP_PLAYED_TITLES = listOf(
            "top played games",
            "أكثر الألعاب لعباً",
            "أكثر الألعاب لعبا",
            "الألعاب الأكثر لعباً",
            "الألعاب الأكثر لعبا",
            "meistgespielte spiele",
            "juegos más jugados",
            "jeux les plus joués",
            "giochi più giocati",
            "最もプレイされたゲーム",
            "가장 많이 플레이한 게임",
            "jogos mais jogados",
            "самые популярные игры",
            "en çok oynanan oyunlar",
            "热门常玩游戏"
        )

        fun activeStorefront(): String =
            RegionManager.effectiveCountryCode().lowercase(Locale.US).ifBlank { "us" }

        fun activeLanguageCode(): String {
            val key = AppLanguageManager.effectiveLanguageKey()
            return when {
                key.startsWith("zh", ignoreCase = true) -> "zh-Hans"
                key.contains('-') -> key.substringBefore('-').lowercase(Locale.US)
                key.contains('_') -> key.substringBefore('_').lowercase(Locale.US)
                key.isBlank() || key.equals("system", ignoreCase = true) ->
                    Locale.getDefault().language.lowercase(Locale.US).ifBlank { "en" }
                else -> key.lowercase(Locale.US)
            }
        }
    }
}
