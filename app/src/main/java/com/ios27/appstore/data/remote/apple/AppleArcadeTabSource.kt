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

enum class ArcadeShelfKind {
    VERTICAL_CHART,
    LOCKUPS,
    CATEGORY_BRICKS,
    SHOWCASE,
    EVENTS,
    TRAILER_CARDS,
    COMING_SOON,
    PERKS_BRICKS,
    FOOTER_MARQUEE
}

data class ArcadePerkCardItem(
    val id: String,
    val title: String,
    val artworkUrl: String,
    val bgColorArgb: Long?,
    val pageUrl: String
)

sealed interface ArcadePerkDetailBlock {
    val id: String
    data class Heading(override val id: String, val text: String) : ArcadePerkDetailBlock
    data class Paragraph(override val id: String, val text: String) : ArcadePerkDetailBlock
    data class GameLockupGroup(override val id: String, val heading: String, val lockups: List<ArcadeAppleLockup>) : ArcadePerkDetailBlock
    data class Divider(override val id: String) : ArcadePerkDetailBlock
}

data class ArcadePerkDetailData(
    val eyebrow: String = "",
    val title: String = "",
    val subtitle: String = "",
    val artworkUrl: String = "",
    val bgColorArgb: Long? = null,
    val blocks: List<ArcadePerkDetailBlock> = emptyList()
)

data class ArcadeRibbonPillItem(
    val id: String,
    val title: String,
    val iconUrl: String,
    val pageUrl: String,
    val categoryId: String
)

data class ArcadeAppleLockup(
    val adamId: String,
    val bundleId: String,
    val title: String,
    val subtitle: String,
    val developerName: String,
    val rating: Float,
    val iconUrl: String,
    val isPlusGame: Boolean = false,
    val canonicalSlug: String = ""
)

data class ArcadeHeroItem(
    val id: String,
    val badgeText: String,
    val title: String,
    val subtitle: String,
    val videoUrl: String,
    val previewArtworkUrl: String,
    val bgColorArgb: Long?,
    val pageUrl: String,
    val lockup: ArcadeAppleLockup
)

data class ArcadeShowcaseItem(
    val id: String,
    val badge: String,
    val title: String,
    val subtitle: String,
    val ctaLabel: String,
    val videoUrl: String,
    val previewArtworkUrl: String,
    val bgColorArgb: Long?,
    val pageUrl: String,
    val lockup: ArcadeAppleLockup
)

data class ArcadeEventItem(
    val id: String,
    val badge: String,
    val formattedDate: String,
    val title: String,
    val subtitle: String,
    val artworkUrl: String,
    val bgColorArgb: Long?,
    val pageUrl: String,
    val lockup: ArcadeAppleLockup
)

data class ArcadeTrailerItem(
    val id: String,
    val videoUrl: String,
    val previewArtworkUrl: String,
    val bgColorArgb: Long?,
    val releaseLabel: String = "",
    val lockup: ArcadeAppleLockup
)

data class ArcadeCategoryTileItem(
    val id: String,
    val title: String,
    val artworkUrl: String,
    val bgColorArgb: Long?,
    val pageUrl: String,
    val categoryId: String
)

data class ArcadeFooterData(
    val buttonTitle: String,
    val seeAllUrl: String,
    val iconUrls: List<String>
)

data class ArcadeRawShelf(
    val id: String,
    val title: String,
    val subtitle: String,
    val contentType: String,
    val kind: ArcadeShelfKind,
    val lockups: List<ArcadeAppleLockup> = emptyList(),
    val events: List<ArcadeEventItem> = emptyList(),
    val trailers: List<ArcadeTrailerItem> = emptyList(),
    val showcase: ArcadeShowcaseItem? = null,
    val categoryTiles: List<ArcadeCategoryTileItem> = emptyList(),
    val perkCards: List<ArcadePerkCardItem> = emptyList(),
    val footer: ArcadeFooterData? = null,
    val seeAllUrl: String? = null
)

data class ArcadeApplePageData(
    val storefront: String = "us",
    val langCode: String = "en",
    val ribbonPills: List<ArcadeRibbonPillItem> = emptyList(),
    val heroItems: List<ArcadeHeroItem> = emptyList(),
    val shelves: List<ArcadeRawShelf> = emptyList(),
    val footer: ArcadeFooterData? = null,
    val fetchedAtMs: Long = 0L
)

data class ArcadeSeeAllGroup(
    val id: String,
    val releaseTitle: String,
    val items: List<ArcadeTrailerItem>
)

data class ArcadeSeeAllPageData(
    val storefront: String = "us",
    val langCode: String = "en",
    val groups: List<ArcadeSeeAllGroup> = emptyList(),
    val fetchedAtMs: Long = 0L
)

/**
 * Standalone live scraper + structural parser for Apple App Store's `Arcade` tab
 * (`https://apps.apple.com/${storefront}/iphone/arcade?l=${lang}`) and
 * `See All Games` (`https://apps.apple.com/${storefront}/iphone/arcade/see-all?l=${lang}`).
 */
class AppleArcadeTabSource {

    suspend fun fetchLiveArcadePage(
        storefront: String = activeStorefront(),
        langCode: String = activeLanguageCode()
    ): ArcadeApplePageData = withContext(Dispatchers.IO) {
        val sf = storefront.lowercase(Locale.US).ifBlank { "us" }
        val lang = langCode.lowercase(Locale.US).ifBlank { "en" }
        val url = "https://apps.apple.com/$sf/iphone/arcade?l=$lang"
        val html = fetchHtml(url, lang) ?: return@withContext ArcadeApplePageData(sf, lang)
        val jsonText = extractSerializedServerData(html)
            ?: return@withContext ArcadeApplePageData(sf, lang)
        parseArcadePageJson(jsonText, sf, lang)
    }

    suspend fun fetchSeeAllPage(
        seeAllUrl: String = "",
        storefront: String = activeStorefront(),
        langCode: String = activeLanguageCode()
    ): ArcadeSeeAllPageData = withContext(Dispatchers.IO) {
        val sf = storefront.lowercase(Locale.US).ifBlank { "us" }
        val lang = langCode.lowercase(Locale.US).ifBlank { "en" }
        val url = if (seeAllUrl.isNotBlank()) {
            if (seeAllUrl.contains("l=")) seeAllUrl else "$seeAllUrl${if (seeAllUrl.contains("?")) "&" else "?"}l=$lang"
        } else {
            "https://apps.apple.com/$sf/iphone/arcade/see-all?l=$lang"
        }
        val html = fetchHtml(url, lang) ?: return@withContext ArcadeSeeAllPageData(sf, lang)
        val jsonText = extractSerializedServerData(html)
            ?: return@withContext ArcadeSeeAllPageData(sf, lang)
        parseSeeAllPageJson(jsonText, sf, lang)
    }

    private val roomLockupsCache = java.util.concurrent.ConcurrentHashMap<String, List<ArcadeAppleLockup>>()

    /** Fetches full curated lockup items from an Apple Arcade `seeAllAction` room URL (cached in memory). */
    fun fetchRoomLockups(seeAllUrl: String, langCode: String): List<ArcadeAppleLockup> {
        val cleanUrl = seeAllUrl.trim().takeIf { it.startsWith("https://", ignoreCase = true) } ?: return emptyList()
        roomLockupsCache[cleanUrl]?.let { return it }
        val html = fetchHtml(cleanUrl, langCode) ?: return emptyList()
        val jsonText = extractSerializedServerData(html) ?: return emptyList()
        val root = runCatching { JsonParser.parseString(jsonText).asJsonObject }.getOrNull() ?: return emptyList()
        val pageData = root.getAsJsonArray("data")
            ?.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject
            ?.getAsJsonObject("data")
            ?: root
        val shelvesJson = pageData.arr("shelves") ?: return emptyList()
        val collected = ArrayList<ArcadeAppleLockup>()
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

    private fun fetchHtml(url: String, lang: String): String? {
        val acceptLang = if (lang == "en") "en-US,en;q=0.9" else "$lang,en-US;q=0.7"
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", SAFARI_UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", acceptLang)
            .build()
        return try {
            NetworkModule.okHttpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    Log.w(TAG, "HTTP ${resp.code} fetching $url")
                    return null
                }
                resp.body.string().takeIf { it.isNotBlank() }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "Network error fetching $url: ${t.message}")
            null
        }
    }

    internal fun parseArcadePageJson(
        jsonText: String,
        storefront: String,
        langCode: String
    ): ArcadeApplePageData {
        val root = runCatching { JsonParser.parseString(jsonText).asJsonObject }.getOrNull()
            ?: return ArcadeApplePageData(storefront, langCode)
        val pageData = root.getAsJsonArray("data")
            ?.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject
            ?.getAsJsonObject("data")
            ?: root
        val shelvesJson = pageData.arr("shelves")
            ?: return ArcadeApplePageData(storefront, langCode)

        val ribbonPills = ArrayList<ArcadeRibbonPillItem>()
        val heroItems = ArrayList<ArcadeHeroItem>()
        val shelves = ArrayList<ArcadeRawShelf>()
        val seenIds = HashSet<String>()
        var footerData: ArcadeFooterData? = null
        var markedTopChart = false

        for (index in 0 until shelvesJson.size()) {
            val sh = shelvesJson[index].takeIf { it.isJsonObject }?.asJsonObject ?: continue
            runCatching {
                val ct = sh.str("contentType").ifBlank { sh.str("\$kind") }
                val header = sh.obj("header")
                val rawTitle = header?.str("title").orEmpty().ifBlank { sh.str("title") }
                val rawSubtitle = header?.str("subtitle").orEmpty().ifBlank { sh.str("subtitle") }
                val rawId = sh.str("id")
                val items = sh.arr("items") ?: JsonArray()

                // 1. Top Full-Bleed Hero Carousel (shelves[0])
                if (ct.equals("heroCarousel", ignoreCase = true)) {
                    parseHeroCarousel(items, langCode, heroItems)
                    return@runCatching
                }

                // 2. Top Category Ribbon Pills (shelves[1])
                if (ct.equals("ribbonBar", ignoreCase = true)) {
                    parseRibbonBar(items, ribbonPills)
                    return@runCatching
                }

                // 3. Bottom Icon Marquee & See All Games Footer (shelves[22])
                if (ct.equals("arcadeFooter", ignoreCase = true)) {
                    footerData = parseArcadeFooter(items, storefront, langCode)
                    return@runCatching
                }

                if (items.size() == 0) return@runCatching
                if (ct.equals("action", ignoreCase = true)) {
                    return@runCatching
                }
                if (ArcadeCopySanitizer.isExcludedArcadeShelf(rawTitle, rawSubtitle)) {
                    return@runCatching
                }

                val cleanTitle = ArcadeCopySanitizer.sanitizeTitle(rawTitle, langCode)
                val cleanSubtitle = ArcadeCopySanitizer.sanitizeSubtitle(rawSubtitle, langCode)

                // 3b. Live "Discover the Perks of Arcade" orange/red editorial cards (shelves[20] brick)
                if (ct.equals("brick", ignoreCase = true)) {
                    val perks = parsePerkBricks(items, storefront, langCode)
                    if (perks.isNotEmpty()) {
                        val id = uniqueId(rawId.ifBlank { "arcade_perks_$index" }, seenIds)
                        val fallbackTitle = StoreLocaleCopyMaps.discoverPerksTitle(langCode)
                        shelves += ArcadeRawShelf(
                            id = id,
                            title = cleanTitle.ifBlank { fallbackTitle },
                            subtitle = cleanSubtitle,
                            contentType = ct,
                            kind = ArcadeShelfKind.PERKS_BRICKS,
                            perkCards = perks
                        )
                    }
                    return@runCatching
                }

                // 4. Full-Width Showcase Cards (shelves[7], shelves[17])
                if (ct.equals("largeHeroBreakout", ignoreCase = true) ||
                    ct.equals("smallBreakout", ignoreCase = true)
                ) {
                    val showcase = parseShowcaseItem(items, langCode, index)
                    if (showcase != null) {
                        val id = uniqueId(rawId.ifBlank { "showcase_$index" }, seenIds)
                        shelves += ArcadeRawShelf(
                            id = id,
                            title = showcase.title,
                            subtitle = showcase.subtitle,
                            contentType = ct,
                            kind = ArcadeShelfKind.SHOWCASE,
                            showcase = showcase
                        )
                    }
                    return@runCatching
                }

                // 5. 2.5D Illustrated Categories (shelves[5])
                if (ct.equals("categoryBrick", ignoreCase = true)) {
                    val tiles = parseCategoryBricks(items)
                    if (tiles.isNotEmpty()) {
                        val id = uniqueId(rawId.ifBlank { "arcade_categories_$index" }, seenIds)
                        shelves += ArcadeRawShelf(
                            id = id,
                            title = cleanTitle.ifBlank { StoreLocaleCopyMaps.categoriesTitle(langCode) },
                            subtitle = cleanSubtitle,
                            contentType = ct,
                            kind = ArcadeShelfKind.CATEGORY_BRICKS,
                            categoryTiles = tiles
                        )
                    }
                    return@runCatching
                }

                // 6. Events (shelves[12] appPromotion)
                if (ct.equals("appPromotion", ignoreCase = true) || ct.equals("appEvent", ignoreCase = true)) {
                    val events = parseAppEvents(items, langCode)
                    if (events.isNotEmpty()) {
                        val id = uniqueId(rawId.ifBlank { "arcade_events_$index" }, seenIds)
                        shelves += ArcadeRawShelf(
                            id = id,
                            title = cleanTitle,
                            subtitle = cleanSubtitle,
                            contentType = ct,
                            kind = ArcadeShelfKind.EVENTS,
                            events = events
                        )
                    }
                    return@runCatching
                }

                // 7. 16:9 Gameplay Trailer Shelves (Finish in a Weekend, Game With Fame)
                if (ct.equals("appTrailerLockup", ignoreCase = true)) {
                    val trailers = parseTrailerLockups(items, releaseLabel = "")
                    if (trailers.isNotEmpty()) {
                        val id = uniqueId(rawId.ifBlank { "arcade_trailers_$index" }, seenIds)
                        shelves += ArcadeRawShelf(
                            id = id,
                            title = cleanTitle,
                            subtitle = cleanSubtitle,
                            contentType = ct,
                            kind = ArcadeShelfKind.TRAILER_CARDS,
                            trailers = trailers
                        )
                    }
                    return@runCatching
                }

                // 8. Coming Soon (posterLockup)
                if (ct.equals("posterLockup", ignoreCase = true)) {
                    val lockups = parseLockups(items)
                    if (lockups.isNotEmpty()) {
                        val id = uniqueId(rawId.ifBlank { "arcade_coming_soon_$index" }, seenIds)
                        shelves += ArcadeRawShelf(
                            id = id,
                            title = cleanTitle,
                            subtitle = cleanSubtitle,
                            contentType = ct,
                            kind = ArcadeShelfKind.COMING_SOON,
                            lockups = lockups,
                            seeAllUrl = extractShelfSeeAllUrl(sh, header)
                        )
                    }
                    return@runCatching
                }

                // 9. Standard smallLockup / mediumLockup / largeLockup shelves (including Top Arcade Games)
                if (ct.equals("smallLockup", ignoreCase = true) ||
                    ct.equals("mediumLockup", ignoreCase = true) ||
                    ct.equals("largeLockup", ignoreCase = true)
                ) {
                    val lockups = parseLockups(items)
                    if (lockups.isEmpty()) return@runCatching
                    val isTopChart = !markedTopChart && isTopArcadeChartTitle(rawTitle)
                    if (isTopChart) markedTopChart = true
                    val id = uniqueId(rawId.ifBlank { "arcade_shelf_${index}_${slug(cleanTitle)}" }, seenIds)
                    shelves += ArcadeRawShelf(
                        id = id,
                        title = cleanTitle,
                        subtitle = cleanSubtitle,
                        contentType = ct,
                        kind = if (isTopChart) ArcadeShelfKind.VERTICAL_CHART else ArcadeShelfKind.LOCKUPS,
                        lockups = lockups,
                        seeAllUrl = extractShelfSeeAllUrl(sh, header)
                    )
                }
            }
        }

        return ArcadeApplePageData(
            storefront = storefront,
            langCode = langCode,
            ribbonPills = ribbonPills,
            heroItems = heroItems,
            shelves = shelves,
            footer = footerData,
            fetchedAtMs = System.currentTimeMillis()
        )
    }

    internal fun parseSeeAllPageJson(
        jsonText: String,
        storefront: String,
        langCode: String
    ): ArcadeSeeAllPageData {
        val root = runCatching { JsonParser.parseString(jsonText).asJsonObject }.getOrNull()
            ?: return ArcadeSeeAllPageData(storefront, langCode)
        val pageData = root.getAsJsonArray("data")
            ?.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject
            ?.getAsJsonObject("data")
            ?: root
        val shelvesJson = pageData.arr("shelves")
            ?: return ArcadeSeeAllPageData(storefront, langCode)

        val groups = ArrayList<ArcadeSeeAllGroup>()
        for (i in 0 until shelvesJson.size()) {
            val sh = shelvesJson[i].takeIf { it.isJsonObject }?.asJsonObject ?: continue
            runCatching {
                val hdr = sh.obj("header")
                val rawTitle = hdr?.str("title").orEmpty().ifBlank { sh.str("title") }
                val cleanTitle = ArcadeCopySanitizer.sanitizeTitle(rawTitle, langCode)
                val items = sh.arr("items") ?: JsonArray()
                val trailers = parseTrailerLockups(items, releaseLabel = cleanTitle)
                if (trailers.isNotEmpty()) {
                    groups += ArcadeSeeAllGroup(
                        id = "see_all_$i",
                        releaseTitle = cleanTitle,
                        items = trailers
                    )
                }
            }
        }
        return ArcadeSeeAllPageData(
            storefront = storefront,
            langCode = langCode,
            groups = groups,
            fetchedAtMs = System.currentTimeMillis()
        )
    }

    private fun parseHeroCarousel(
        items: JsonArray,
        langCode: String,
        out: MutableList<ArcadeHeroItem>
    ) {
        val innerItems = items.firstOrNull()
            ?.takeIf { it.isJsonObject }?.asJsonObject
            ?.arr("items")
            ?: items

        val seen = HashSet<String>()
        for (i in 0 until innerItems.size()) {
            val obj = innerItems[i].takeIf { it.isJsonObject }?.asJsonObject ?: continue
            runCatching {
                val overlay = obj.obj("overlay")
                val lockupObj = overlay?.obj("lockup") ?: obj.obj("lockup") ?: return@runCatching
                val lockup = parseSingleLockup(lockupObj) ?: return@runCatching

                val portraitVideo = obj.obj("portraitVideo")
                val landscapeVideo = obj.obj("video")
                val primaryVideoUrl = portraitVideo?.str("videoUrl").orEmpty()
                    .ifBlank { landscapeVideo?.str("videoUrl").orEmpty() }
                val videoUrl = primaryVideoUrl.ifBlank { extractFallbackVideoUrl(obj) }

                val previewObj = portraitVideo?.obj("preview")
                    ?: landscapeVideo?.obj("preview")
                    ?: obj.obj("artwork")
                val previewUrl = resolveArtworkUrl(previewObj, width = 1440, height = 2560, format = "jpg")
                if (videoUrl.isBlank() && previewUrl.isBlank()) return@runCatching

                val bgColor = parseRgbColor(obj.obj("backgroundColor"))
                    ?: parseRgbColor(previewObj?.obj("backgroundColor"))

                val rawBadge = overlay?.str("badgeText").orEmpty()
                val rawTitle = overlay?.str("titleText").orEmpty().ifBlank { lockup.title }
                val rawSub = overlay?.str("descriptionText").orEmpty().ifBlank { lockup.subtitle }
                val pageUrl = obj.obj("clickAction")?.str("pageUrl").orEmpty()
                    .ifBlank { overlay?.obj("clickAction")?.str("pageUrl").orEmpty() }

                val id = lockup.adamId.ifBlank { "arcade_hero_$i" }
                if (!seen.add(id)) return@runCatching

                out += ArcadeHeroItem(
                    id = id,
                    badgeText = ArcadeCopySanitizer.sanitizeBadge(rawBadge, langCode),
                    title = ArcadeCopySanitizer.stripArcadePlus(ArcadeCopySanitizer.sanitizeTitle(rawTitle, langCode)),
                    subtitle = ArcadeCopySanitizer.sanitizeSubtitle(rawSub, langCode),
                    videoUrl = videoUrl,
                    previewArtworkUrl = previewUrl,
                    bgColorArgb = bgColor,
                    pageUrl = pageUrl,
                    lockup = lockup
                )
            }
        }
    }

    private fun parseRibbonBar(items: JsonArray, out: MutableList<ArcadeRibbonPillItem>) {
        val innerItems = items.firstOrNull()
            ?.takeIf { it.isJsonObject }?.asJsonObject
            ?.arr("items")
            ?: items
        val seenIds = HashSet<String>()
        val seenTitles = HashSet<String>()
        for (i in 0 until innerItems.size()) {
            val obj = innerItems[i].takeIf { it.isJsonObject }?.asJsonObject ?: continue
            runCatching {
                val title = ArcadeCopySanitizer.decodeHtmlEntities(obj.str("title"))
                    .replace('\u00A0', ' ').trim()
                if (title.isBlank()) return@runCatching
                val clickAction = obj.obj("clickAction")
                val pageUrl = clickAction?.str("pageUrl").orEmpty()
                val destId = clickAction?.obj("destination")?.str("id").orEmpty()
                val id = destId.ifBlank { title.lowercase(Locale.ROOT) }
                if (!seenIds.add(id) || !seenTitles.add(title.lowercase(Locale.ROOT))) return@runCatching
                val iconUrl = resolveArtworkUrl(obj.obj("artwork"), width = 96, height = 96, format = "png")
                out += ArcadeRibbonPillItem(
                    id = id,
                    title = title,
                    iconUrl = iconUrl,
                    pageUrl = pageUrl,
                    categoryId = destId
                )
            }
        }
    }

    private fun parseShowcaseItem(
        items: JsonArray,
        langCode: String,
        index: Int
    ): ArcadeShowcaseItem? {
        val obj = items.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
        val details = obj.obj("details")
        val rawTitle = details?.str("title").orEmpty().ifBlank { obj.str("title") }
        if (rawTitle.isBlank()) return null
        val rawBadge = details?.str("badge").orEmpty().ifBlank { obj.str("heading") }
        val rawSub = details?.str("description").orEmpty().ifBlank { obj.str("subtitle") }
        val clickAction = obj.obj("clickAction") ?: details?.obj("callToActionButtonAction")
        val pageUrl = clickAction?.str("pageUrl").orEmpty()
        val destId = clickAction?.obj("destination")?.str("id").orEmpty()

        val portraitVideo = obj.obj("portraitVideo")
        val landscapeVideo = obj.obj("video")
        val primaryVideoUrl = portraitVideo?.str("videoUrl").orEmpty()
            .ifBlank { landscapeVideo?.str("videoUrl").orEmpty() }
        val videoUrl = primaryVideoUrl.ifBlank { extractFallbackVideoUrl(obj) }
        val previewObj = portraitVideo?.obj("preview")
            ?: landscapeVideo?.obj("preview")
            ?: obj.obj("artwork")
        val previewUrl = resolveArtworkUrl(previewObj, width = 1440, height = 2560, format = "jpg")
        if (videoUrl.isBlank() && previewUrl.isBlank()) return null

        val cleanTitle = ArcadeCopySanitizer.stripArcadePlus(ArcadeCopySanitizer.sanitizeTitle(rawTitle, langCode))
        val lockup = ArcadeAppleLockup(
            adamId = destId,
            bundleId = "",
            title = cleanTitle,
            subtitle = ArcadeCopySanitizer.sanitizeSubtitle(rawSub, langCode),
            developerName = "",
            rating = 0f,
            iconUrl = previewUrl,
            isPlusGame = rawTitle.trim().endsWith("+"),
            canonicalSlug = extractCanonicalSlugFromUrl(pageUrl)
        )
        return ArcadeShowcaseItem(
            id = "showcase_$index",
            badge = ArcadeCopySanitizer.sanitizeBadge(rawBadge, langCode),
            title = cleanTitle,
            subtitle = ArcadeCopySanitizer.sanitizeSubtitle(rawSub, langCode),
            ctaLabel = StoreLocaleCopyMaps.viewGameCta(langCode),
            videoUrl = videoUrl,
            previewArtworkUrl = previewUrl,
            bgColorArgb = parseRgbColor(obj.obj("backgroundColor"))
                ?: parseRgbColor(previewObj?.obj("backgroundColor")),
            pageUrl = pageUrl,
            lockup = lockup
        )
    }

    private fun parseCategoryBricks(items: JsonArray): List<ArcadeCategoryTileItem> {
        val out = ArrayList<ArcadeCategoryTileItem>(items.size())
        val seen = HashSet<String>()
        for (i in 0 until items.size()) {
            val obj = items[i].takeIf { it.isJsonObject }?.asJsonObject ?: continue
            runCatching {
                val clickAction = obj.obj("clickAction")
                val title = ArcadeCopySanitizer.decodeHtmlEntities(
                    obj.str("shortEditorialDescription")
                        .ifBlank { clickAction?.str("title").orEmpty() }
                        .ifBlank { obj.str("accessibilityLabel") }
                ).replace('\u00A0', ' ').trim()
                if (title.isBlank()) return@runCatching
                val destId = clickAction?.obj("destination")?.str("id").orEmpty()
                val id = destId.ifBlank { title.lowercase(Locale.ROOT) }
                if (!seen.add(id)) return@runCatching
                val artObj = obj.arr("artworks")?.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject
                    ?: obj.obj("artwork")
                val crop = artObj?.str("crop").orEmpty().ifBlank { "SCB.ApSCBL01" }
                val artUrl = artObj?.str("template").orEmpty()
                    .replace("{w}", "900")
                    .replace("{h}", "510")
                    .replace("{c}", crop)
                    .replace("{f}", "jpg")
                out += ArcadeCategoryTileItem(
                    id = id,
                    title = title,
                    artworkUrl = artUrl,
                    bgColorArgb = parseRgbColor(artObj?.obj("backgroundColor")),
                    pageUrl = clickAction?.str("pageUrl").orEmpty(),
                    categoryId = destId
                )
            }
        }
        return out
    }

    private fun parseAppEvents(items: JsonArray, langCode: String): List<ArcadeEventItem> {
        val out = ArrayList<ArcadeEventItem>()
        for (i in 0 until items.size()) {
            val obj = items[i].takeIf { it.isJsonObject }?.asJsonObject ?: continue
            runCatching {
                val lockupObj = obj.obj("lockup") ?: return@runCatching
                val lockup = parseSingleLockup(lockupObj) ?: return@runCatching
                val artObj = obj.obj("moduleArtwork") ?: obj.obj("artwork")
                val artUrl = resolveArtworkUrl(artObj, width = 960, height = 540, format = "jpg")
                if (artUrl.isBlank()) return@runCatching
                val rawTitle = obj.str("title").ifBlank { lockup.title }
                val rawSub = obj.str("subtitle").ifBlank { lockup.subtitle }
                val rawBadge = obj.str("badge")
                    .ifBlank { obj.obj("badge")?.str("displayText").orEmpty() }
                    .ifBlank { obj.str("caption") }
                val dates = obj.arr("appEventFormattedDates") ?: obj.arr("formattedDates")
                val fmtDate = dates?.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject
                    ?.str("displayText").orEmpty().trim()
                out += ArcadeEventItem(
                    id = obj.str("appEventId").ifBlank { "ev_${lockup.adamId}_$i" },
                    badge = ArcadeCopySanitizer.sanitizeBadge(rawBadge, langCode),
                    formattedDate = fmtDate,
                    title = ArcadeCopySanitizer.sanitizeTitle(rawTitle, langCode),
                    subtitle = ArcadeCopySanitizer.sanitizeSubtitle(rawSub, langCode),
                    artworkUrl = artUrl,
                    bgColorArgb = parseRgbColor(artObj?.obj("backgroundColor")),
                    pageUrl = obj.obj("clickAction")?.str("pageUrl").orEmpty(),
                    lockup = lockup
                )
            }
        }
        return out
    }

    private fun parseTrailerLockups(items: JsonArray, releaseLabel: String): List<ArcadeTrailerItem> {
        val out = ArrayList<ArcadeTrailerItem>(items.size())
        val seen = HashSet<String>()
        for (i in 0 until items.size()) {
            val obj = items[i].takeIf { it.isJsonObject }?.asJsonObject ?: continue
            runCatching {
                val lockup = parseSingleLockup(obj) ?: return@runCatching
                val dedupeKey = lockup.bundleId.ifBlank { lockup.adamId.ifBlank { lockup.title.lowercase(Locale.US) } }
                if (!seen.add(dedupeKey)) return@runCatching

                // Handle BOTH object (`trailers.videos[0]`) and array (`trailers[0].videos[0]`)
                val trailersEl = obj.get("trailers")
                val firstTrailerObj: JsonObject? = when {
                    trailersEl == null || trailersEl.isJsonNull -> null
                    trailersEl.isJsonObject -> trailersEl.asJsonObject
                    trailersEl.isJsonArray && trailersEl.asJsonArray.size() > 0 ->
                        trailersEl.asJsonArray[0].takeIf { it.isJsonObject }?.asJsonObject
                    else -> null
                }
                val firstVideoObj = firstTrailerObj?.arr("videos")
                    ?.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject
                val primaryVUrl = firstVideoObj?.str("videoUrl").orEmpty()
                val videoUrl = primaryVUrl.ifBlank { extractFallbackVideoUrl(obj) }

                val previewObj = firstVideoObj?.obj("preview")
                    ?: obj.arr("screenshots")?.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject
                        ?.arr("artwork")?.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject
                    ?: obj.obj("artwork")
                val previewUrl = resolveWideArtworkUrl(previewObj)
                if (videoUrl.isBlank() && previewUrl.isBlank()) return@runCatching

                out += ArcadeTrailerItem(
                    id = lockup.adamId.ifBlank { "tr_$i" },
                    videoUrl = videoUrl,
                    previewArtworkUrl = previewUrl,
                    bgColorArgb = parseRgbColor(previewObj?.obj("backgroundColor")),
                    releaseLabel = releaseLabel,
                    lockup = lockup
                )
            }
        }
        return out
    }

    private fun parseArcadeFooter(
        items: JsonArray,
        storefront: String,
        langCode: String
    ): ArcadeFooterData? {
        val obj = items.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
        val btn = obj.obj("buttonAction")
        val btnTitle = ArcadeCopySanitizer.sanitizeTitle(
            btn?.str("title").orEmpty().ifBlank { "See All Games" },
            langCode
        )
        val seeAllUrl = btn?.str("pageUrl").orEmpty()
            .ifBlank { "https://apps.apple.com/$storefront/iphone/arcade/see-all?l=$langCode" }
        val iconsArr = obj.arr("icons") ?: JsonArray()
        val iconUrls = ArrayList<String>(iconsArr.size())
        for (i in 0 until iconsArr.size()) {
            val iconWrapper = iconsArr[i].takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val art = iconWrapper.obj("art") ?: iconWrapper.obj("artwork") ?: iconWrapper
            val url = resolveArtworkUrl(art, width = 160, height = 160, format = "jpg")
            if (url.isNotBlank()) iconUrls += url
        }
        return ArcadeFooterData(
            buttonTitle = btnTitle,
            seeAllUrl = seeAllUrl,
            iconUrls = iconUrls
        )
    }

    private fun parseLockups(items: JsonArray): List<ArcadeAppleLockup> {
        val out = ArrayList<ArcadeAppleLockup>(items.size())
        val seen = HashSet<String>()
        for (i in 0 until items.size()) {
            val obj = items[i].takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val lockup = runCatching { parseSingleLockup(obj) }.getOrNull() ?: continue
            val key = lockup.bundleId.ifBlank { lockup.adamId.ifBlank { lockup.title.lowercase(Locale.US) } }
            if (seen.add(key)) out += lockup
        }
        return out
    }

    private fun parseSingleLockup(obj: JsonObject): ArcadeAppleLockup? {
        val rawTitle = ArcadeCopySanitizer.decodeHtmlEntities(obj.str("title")).trim()
        if (rawTitle.isBlank()) return null
        val isPlus = rawTitle.endsWith("+")
        val cleanTitle = ArcadeCopySanitizer.stripArcadePlus(rawTitle)
        val adamId = obj.str("adamId").trim()
        val bundleId = obj.str("bundleId").trim()
        val subtitle = ArcadeCopySanitizer.decodeHtmlEntities(
            obj.str("subtitle").ifBlank { obj.str("developerTagline") }
        ).trim()
        val developer = obj.str("developerName")
            .ifBlank { obj.obj("buttonAction")?.obj("purchaseConfiguration")?.str("vendor").orEmpty() }
            .trim()
        val rating = obj.get("rating")?.takeIf { it.isJsonPrimitive }?.asFloat ?: 0f
        val iconUrl = resolveArtworkUrl(obj.obj("icon"), width = 256, height = 256, format = "jpg")
        val lockupPageUrl = obj.obj("clickAction")?.str("pageUrl").orEmpty()
            .ifBlank { obj.str("canonicalURL") }
            .ifBlank { obj.str("url") }
        val canonicalSlug = extractCanonicalSlugFromUrl(lockupPageUrl)
        return ArcadeAppleLockup(
            adamId = adamId,
            bundleId = bundleId,
            title = cleanTitle,
            subtitle = subtitle,
            developerName = developer,
            rating = rating,
            iconUrl = iconUrl,
            isPlusGame = isPlus,
            canonicalSlug = canonicalSlug
        )
    }

    private fun isTopArcadeChartTitle(rawTitle: String): Boolean {
        val lower = ArcadeCopySanitizer.stripArabicDiacritics(rawTitle).lowercase(Locale.ROOT).trim()
        return lower.startsWith("top arcade") ||
            lower.contains("أفضل ألعاب") ||
            lower.contains("أكثر ألعاب") ||
            lower.contains("top-arcade") ||
            lower.contains("meilleurs jeux") ||
            lower.contains("top juegos") ||
            lower.contains("mejores juegos") ||
            lower.contains("giochi arcade") ||
            lower.contains("principais jogos") ||
            lower.contains("топ игр") ||
            lower.contains("en iyi arcade") ||
            lower.contains("人気") ||
            lower.contains("인기") ||
            lower.contains("热门")
    }

    private fun resolveWideArtworkUrl(artObj: JsonObject?): String {
        if (artObj == null) return ""
        val template = artObj.str("template")
        if (template.isBlank()) return ""
        val crop = artObj.str("crop").ifBlank { "sr" }
        return template
            .replace("{w}", "1280")
            .replace("{h}", "720")
            .replace("{c}", crop)
            .replace("{f}", "jpg")
    }

    private fun parsePerkBricks(
        items: JsonArray,
        storefront: String,
        langCode: String
    ): List<ArcadePerkCardItem> {
        val out = ArrayList<ArcadePerkCardItem>(items.size())
        for (i in 0 until items.size()) {
            val obj = items[i].takeIf { it.isJsonObject }?.asJsonObject ?: continue
            runCatching {
                val ca = obj.obj("clickAction")
                val rawTitle = obj.str("shortEditorialDescription")
                    .ifBlank { ca?.str("title").orEmpty() }
                    .ifBlank { obj.str("accessibilityLabel") }
                val title = ArcadeCopySanitizer.sanitizeTitle(rawTitle, langCode)
                if (title.isBlank()) return@runCatching

                val artObj = obj.arr("artworks")?.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject
                    ?: obj.obj("artwork")
                val crop = artObj?.str("crop").orEmpty().ifBlank { "sr" }
                val artUrl = artObj?.str("template").orEmpty()
                    .replace("{w}", "1600")
                    .replace("{h}", "990")
                    .replace("{c}", crop)
                    .replace("{f}", "jpg")
                if (artUrl.isBlank()) return@runCatching

                val destId = ca?.obj("destination")?.str("id").orEmpty()
                val directUrl = ca?.str("pageUrl").orEmpty()
                val pageUrl = directUrl.ifBlank {
                    if (destId.isNotBlank()) "https://apps.apple.com/$storefront/iphone/story/id$destId?l=$langCode" else ""
                }
                out += ArcadePerkCardItem(
                    id = destId.ifBlank { "perk_$i" },
                    title = title,
                    artworkUrl = artUrl,
                    bgColorArgb = parseRgbColor(artObj?.obj("backgroundColor")),
                    pageUrl = pageUrl
                )
            }
        }
        return out
    }

    suspend fun fetchArcadePerkDetail(
        pageUrl: String,
        storefront: String = activeStorefront(),
        langCode: String = activeLanguageCode()
    ): ArcadePerkDetailData = withContext(Dispatchers.IO) {
        if (pageUrl.isBlank()) return@withContext ArcadePerkDetailData()
        val lang = langCode.lowercase(Locale.US).ifBlank { "en" }
        val url = if (pageUrl.contains("l=")) {
            pageUrl
        } else {
            "$pageUrl${if (pageUrl.contains("?")) "&" else "?"}l=$lang"
        }
        val html = fetchHtml(url, lang) ?: return@withContext ArcadePerkDetailData()
        val jsonText = extractSerializedServerData(html) ?: return@withContext ArcadePerkDetailData()
        parsePerkDetailJson(jsonText, lang)
    }

    private fun parsePerkDetailJson(jsonText: String, langCode: String): ArcadePerkDetailData {
        val root = runCatching { JsonParser.parseString(jsonText).asJsonObject }.getOrNull()
            ?: return ArcadePerkDetailData()
        val pageData = root.getAsJsonArray("data")
            ?.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject
            ?.getAsJsonObject("data")
            ?: root
        val cardObj = pageData.obj("card")
        val eyebrow = ArcadeCopySanitizer.sanitizeBadge(cardObj?.str("heading").orEmpty(), langCode)
        val title = ArcadeCopySanitizer.sanitizeTitle(
            cardObj?.str("title").orEmpty().ifBlank { pageData.str("title") },
            langCode
        )
        val subtitle = ArcadeCopySanitizer.sanitizeSubtitle(cardObj?.str("subtitle").orEmpty(), langCode)
        val mediaArt = cardObj?.obj("media")?.arr("artworks")?.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject
            ?: cardObj?.obj("artwork")
        val artUrl = resolveArtworkUrl(mediaArt, width = 1080, height = 1080, format = "jpg")
        val bgColor = parseRgbColor(mediaArt?.obj("backgroundColor"))
            ?: parseRgbColor(cardObj?.obj("backgroundColor"))

        val shelvesJson = pageData.arr("shelves") ?: JsonArray()
        val blocks = ArrayList<ArcadePerkDetailBlock>()
        for (i in 0 until shelvesJson.size()) {
            val sh = shelvesJson[i].takeIf { it.isJsonObject }?.asJsonObject ?: continue
            runCatching {
                val ct = sh.str("contentType").ifBlank { sh.str("\$kind") }
                // Skip Apple-only external support link rows (e.g. support.apple.com)
                if (ct.equals("editorialLink", ignoreCase = true) || ct.equals("action", ignoreCase = true)) {
                    return@runCatching
                }
                if (ct.equals("horizontalRule", ignoreCase = true)) {
                    if (blocks.isNotEmpty() && blocks.last() !is ArcadePerkDetailBlock.Divider) {
                        blocks += ArcadePerkDetailBlock.Divider("pdiv_$i")
                    }
                    return@runCatching
                }
                val rawHeading = sh.obj("header")?.str("title").orEmpty().ifBlank { sh.str("title") }
                val items = sh.arr("items") ?: JsonArray()
                when {
                    ct.equals("paragraph", ignoreCase = true) -> {
                        val cleanHead = ArcadeCopySanitizer.sanitizeTitle(rawHeading, langCode)
                        if (cleanHead.isNotBlank()) {
                            blocks += ArcadePerkDetailBlock.Heading("phd_$i", cleanHead)
                        }
                        val first = items.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject
                        val plain = stripHtmlTags(first?.str("text").orEmpty())
                        val cleanText = ArcadeCopySanitizer.sanitizeSubtitle(plain, langCode)
                        if (cleanText.isNotBlank() && !cleanText.contains("support.apple.com", ignoreCase = true)) {
                            val style = first?.str("style").orEmpty()
                            if (style.contains("heading", ignoreCase = true) || style.contains("title", ignoreCase = true)) {
                                blocks += ArcadePerkDetailBlock.Heading("pht_$i", cleanText)
                            } else {
                                blocks += ArcadePerkDetailBlock.Paragraph("ppg_$i", cleanText)
                            }
                        }
                    }
                    ct.equals("smallLockup", ignoreCase = true) ||
                        ct.equals("mediumLockup", ignoreCase = true) ||
                        ct.equals("largeLockup", ignoreCase = true) -> {
                        val lockups = parseLockups(items)
                        if (lockups.isNotEmpty()) {
                            blocks += ArcadePerkDetailBlock.GameLockupGroup(
                                id = "plk_$i",
                                heading = ArcadeCopySanitizer.sanitizeTitle(rawHeading, langCode),
                                lockups = lockups
                            )
                        }
                    }
                }
            }
        }
        return ArcadePerkDetailData(eyebrow, title, subtitle, artUrl, bgColor, blocks)
    }

    private fun stripHtmlTags(raw: String): String {
        if (raw.isBlank()) return ""
        val noTags = raw
            .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("</p>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("<[^>]+>"), "")
        return ArcadeCopySanitizer.decodeHtmlEntities(noTags)
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }

    private fun resolveArtworkUrl(artObj: JsonObject?, width: Int, height: Int, format: String): String {
        if (artObj == null) return ""
        val template = artObj.str("template")
        if (template.isBlank()) return ""
        val crop = artObj.str("crop").ifBlank { "bb" }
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
                    val isImg = pathLower.endsWith(".jpg") || pathLower.endsWith(".jpeg") ||
                        pathLower.endsWith(".png") || pathLower.endsWith(".webp") || pathLower.endsWith(".gif")
                    if (!isImg && (pathLower.endsWith(".m3u8") || pathLower.endsWith(".mp4"))) {
                        val hint = "$keyHint $raw".lowercase(Locale.US)
                        var score = if (pathLower.endsWith(".m3u8")) 10 else 5
                        if (hint.contains("portrait") || hint.contains("mobile") || hint.contains("square")) {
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

    /**
     * Extracts the canonical English slug from an Apple App Store URL such as
     * `https://apps.apple.com/us/app/plants-vs-zombies-replanted/id123456`
     * -> `"plants vs zombies replanted"`.
     * Returns empty string if no `/app/<slug>/id` segment exists or if the slug is non-Latin.
     */
    private fun extractCanonicalSlugFromUrl(pageUrl: String): String {
        if (pageUrl.isBlank()) return ""
        val match = APP_SLUG_REGEX.find(pageUrl) ?: return ""
        val raw = match.groupValues.getOrNull(1)?.trim().orEmpty()
        if (raw.isBlank() || raw.startsWith("id", ignoreCase = true) && raw.drop(2).all { it.isDigit() }) {
            return ""
        }
        val decoded = runCatching { java.net.URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
        val cleaned = decoded
            .replace('-', ' ')
            .replace('_', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()
            .lowercase(Locale.US)
        // Only treat as canonical Latin slug if it contains ASCII letters
        return if (cleaned.any { it in 'a'..'z' }) cleaned else ""
    }

    private fun uniqueId(base: String, seen: MutableSet<String>): String {
        var c = base
        var n = 2
        while (!seen.add(c)) {
            c = "${base}_$n"
            n++
        }
        return c
    }

    private fun JsonObject.str(key: String): String =
        get(key)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()

    private fun JsonObject.obj(key: String): JsonObject? =
        get(key)?.takeIf { it.isJsonObject }?.asJsonObject

    private fun JsonObject.arr(key: String): JsonArray? =
        get(key)?.takeIf { it.isJsonArray }?.asJsonArray

    private fun JsonArray.firstOrNull(): JsonElement? =
        if (size() > 0) get(0) else null

    companion object {
        private const val TAG = "AppleArcadeTabSource"
        private val APP_SLUG_REGEX = Regex("""/app/([^/?#]+)/id\d+""", RegexOption.IGNORE_CASE)
        private const val SAFARI_UA =
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 " +
                "(KHTML, like Gecko) Version/17.5 Safari/605.1.15"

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
