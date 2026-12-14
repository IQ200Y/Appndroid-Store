package com.ios27.appstore.data.repository

import android.content.Context
import android.util.Log
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.isGameOnly
import com.ios27.appstore.data.remote.apple.AppleGamesTabSource
import com.ios27.appstore.data.remote.apple.GamesAppEventItem
import com.ios27.appstore.data.remote.apple.GamesAppleLockup
import com.ios27.appstore.data.remote.apple.GamesApplePageData
import com.ios27.appstore.data.remote.apple.GamesBreakoutItem
import com.ios27.appstore.data.remote.apple.GamesCategoryTileItem
import com.ios27.appstore.data.remote.apple.GamesChartType
import com.ios27.appstore.data.remote.apple.GamesCopySanitizer
import com.ios27.appstore.data.remote.apple.GamesEditorialBrickItem
import com.ios27.appstore.data.remote.apple.GamesHeroEditorialItem
import com.ios27.appstore.data.remote.apple.GamesRawShelf
import com.ios27.appstore.data.remote.apple.GamesRibbonPillItem
import com.ios27.appstore.data.remote.apple.GamesShelfKind
import com.ios27.appstore.data.remote.apple.GamesTabCrossMatchResolver
import com.ios27.appstore.data.remote.apple.PlayAppSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * In-memory lookup for dynamically resolved Apple Games editorial shelves so tapping
 * a shelf header chevron (`>`) opens `ShelfScreen` with that exact shelf's resolved
 * Android games without re-fetching.
 */
object GamesResolvedShelfCache {
    const val FEED_PREFIX = "games_live:"

    data class Entry(
        val title: String,
        val apps: List<AppInfo>
    )

    private val entries = ConcurrentHashMap<String, Entry>()

    fun feedKeyFor(shelfId: String): String = "$FEED_PREFIX$shelfId"

    fun put(shelfId: String, title: String, apps: List<AppInfo>) {
        if (shelfId.isBlank() || apps.isEmpty()) return
        entries[shelfId] = Entry(title = title, apps = apps)
    }

    fun getByFeedKey(feedKey: String): Entry? {
        if (!feedKey.startsWith(FEED_PREFIX)) return null
        val shelfId = feedKey.removePrefix(FEED_PREFIX)
        return entries[shelfId]
    }

    fun clear() {
        entries.clear()
    }
}

enum class GamesShelfLoadState {
    PENDING,
    LOADING,
    RESOLVED
}

data class GamesMatchedHeroRecord(
    val id: String,
    val caption: String,
    val title: String,
    val subtitle: String,
    val artworkUrl: String,
    val bgColorArgb: Long?,
    val textColorArgb: Long?,
    val badgeText: String,
    val pageUrl: String,
    val app: AppInfo
)

data class GamesMatchedEventRecord(
    val id: String,
    val badge: String,
    val formattedDate: String,
    val title: String,
    val subtitle: String,
    val artworkUrl: String,
    val bgColorArgb: Long?,
    val pageUrl: String,
    val app: AppInfo
)

data class GamesResolvedShelfRecord(
    val id: String,
    val title: String,
    val subtitle: String,
    val contentType: String,
    val kind: GamesShelfKind = GamesShelfKind.LOCKUPS,
    val chartType: GamesChartType = GamesChartType.NONE,
    val state: GamesShelfLoadState = GamesShelfLoadState.PENDING,
    val apps: List<AppInfo> = emptyList(),
    val events: List<GamesMatchedEventRecord> = emptyList(),
    val bricks: List<GamesEditorialBrickItem> = emptyList(),
    val breakout: GamesBreakoutItem? = null,
    val categoryTiles: List<GamesCategoryTileItem> = emptyList()
)

data class GamesTabDiskSnapshot(
    val storefront: String,
    val langCode: String,
    val ribbonPills: List<GamesRibbonPillItem> = emptyList(),
    val heroes: List<GamesMatchedHeroRecord> = emptyList(),
    val shelves: List<GamesResolvedShelfRecord> = emptyList(),
    val savedAtMs: Long = System.currentTimeMillis(),
    val fetchedAtMillis: Long = savedAtMs
)

/**
 * Clean standalone repository for the rebuilt `Games` tab.
 *
 * Combines live Apple `Games` editorial structure ([AppleGamesTabSource]), dedicated
 * Google Play cross-matching ([GamesTabCrossMatchResolver] -> `apple_games_crossmatch_v2.json`),
 * real Google Play `top_free_games` / `top_paid_games` charts, and per-locale disk caching
 * (`apple_games_tab_v2_${storefront}_${lang}.json`).
 */
internal class GamesFeedRepository(
    context: Context,
    private val repository: AppRepository
) {
    private val appContext = context.applicationContext
    private val appleSource = AppleGamesTabSource()
    private val crossMatcher = GamesTabCrossMatchResolver(appContext)
    private val diskStore = GamesTabSnapshotStore(appContext.cacheDir)

    fun loadDiskSnapshot(storefront: String, langCode: String): GamesTabDiskSnapshot? =
        diskStore.load(storefront, langCode)

    fun isSnapshotStale(
        snapshot: GamesTabDiskSnapshot,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val ts = snapshot.fetchedAtMillis
        if (ts <= 0L) return true
        return (nowMs - ts) >= STALE_REFRESH_INTERVAL_MS
    }

    suspend fun saveDiskSnapshot(snapshot: GamesTabDiskSnapshot) {
        withContext(Dispatchers.IO) {
            diskStore.save(snapshot)
        }
    }

    fun invalidateAllCaches() {
        diskStore.clearAll()
        crossMatcher.invalidateCache()
        GamesResolvedShelfCache.clear()
    }

    suspend fun fetchLiveApplePage(
        storefront: String,
        langCode: String
    ): GamesApplePageData = withContext(Dispatchers.IO) {
        try {
            appleSource.fetchLiveGamesPage(storefront, langCode)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "fetchLiveApplePage failed: ${t.message}")
            GamesApplePageData(storefront = storefront, langCode = langCode)
        }
    }

    suspend fun fetchTopFreeGames(langCode: String): List<AppInfo> = withContext(Dispatchers.IO) {
        val raw = try {
            repository.browseFeed("top_free_games").apps
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            emptyList()
        }
        raw.asSequence()
            .filter { isGameOnly(it) && it.isFree && !it.iconUrl.isNullOrBlank() }
            .distinctBy { it.packageName }
            .take(15)
            .mapIndexed { idx, app ->
                enrichDisplayFields(app.copy(chartRank = idx + 1), appleSubtitle = null, langCode = langCode)
            }
            .toList()
    }

    suspend fun fetchTopPaidGames(langCode: String): List<AppInfo> = withContext(Dispatchers.IO) {
        val raw = try {
            repository.browseFeed("top_paid_games").apps
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            emptyList()
        }
        raw.asSequence()
            .filter { isGameOnly(it) && !it.iconUrl.isNullOrBlank() }
            .distinctBy { it.packageName }
            .take(15)
            .mapIndexed { idx, app ->
                enrichDisplayFields(app.copy(chartRank = idx + 1), appleSubtitle = null, langCode = langCode)
            }
            .toList()
    }

    suspend fun fetchAvailableUpdatesCount(): Int = withContext(Dispatchers.IO) {
        runCatching { repository.getAvailableUpdates().size }.getOrDefault(0)
    }

    /**
     * Resolves Hero Carousel items allowing non-game apps (e.g. `TikTok` for `The Game Awards 2026`)
     * via `searchPlayAnyForCrossMatch` / `getPlayAnyForCrossMatch`, preserving Apple's exact order
     * and editorial title/subtitle.
     */
    suspend fun resolveHeroBatch(
        rawHeroes: List<GamesHeroEditorialItem>,
        existingPool: List<AppInfo>,
        langCode: String
    ): List<GamesMatchedHeroRecord> = withContext(Dispatchers.IO) {
        if (rawHeroes.isEmpty()) return@withContext emptyList()
        val playRepo = repository as? PlayAppRepository
        val resolved = coroutineScope {
            rawHeroes.map { hero ->
                async {
                    val lockup = hero.lockup ?: GamesAppleLockup(
                        adamId = hero.adamId,
                        bundleId = "",
                        title = hero.title,
                        subtitle = hero.subtitle,
                        developerName = "",
                        rating = 0f,
                        iconUrl = ""
                    )
                    val matchedApp = crossMatcher.resolveSingle(
                        lockup = lockup,
                        existingPool = existingPool,
                        searchPlay = { q -> playRepo?.searchPlayAnyForCrossMatch(q).orEmpty() },
                        lookupPackage = { pkg -> playRepo?.getPlayAnyForCrossMatch(pkg) },
                        allowNonGame = true
                    ) ?: return@async null

                    val enrichedApp = enrichDisplayFields(
                        app = matchedApp,
                        appleSubtitle = hero.lockup?.subtitle,
                        langCode = langCode
                    )

                    GamesMatchedHeroRecord(
                        id = hero.id,
                        caption = hero.caption,
                        title = hero.title,
                        subtitle = hero.subtitle,
                        artworkUrl = hero.artworkUrl,
                        bgColorArgb = hero.bgColorArgb,
                        textColorArgb = hero.textColorArgb,
                        badgeText = hero.badgeText,
                        pageUrl = hero.pageUrl,
                        app = enrichedApp
                    )
                }
            }.awaitAll()
        }
        resolved.filterNotNull().distinctBy { it.app.packageName }
    }

    suspend fun resolveLockupBatch(
        lockups: List<GamesAppleLockup>,
        existingPool: List<AppInfo>,
        langCode: String,
        maxItems: Int = 15
    ): List<AppInfo> = withContext(Dispatchers.IO) {
        if (lockups.isEmpty()) return@withContext emptyList()
        val playRepo = repository as? PlayAppRepository
        val resolvedPairs = coroutineScope {
            lockups.take(maxItems + 4).map { lockup ->
                async {
                    val matched = crossMatcher.resolveSingle(
                        lockup = lockup,
                        existingPool = existingPool,
                        searchPlay = { q -> playRepo?.searchPlayGamesForCrossMatch(q).orEmpty() },
                        lookupPackage = { pkg ->
                            playRepo?.getPlayGameForCrossMatch(pkg) ?: playRepo?.getPlayAnyForCrossMatch(pkg)
                        },
                        allowNonGame = false
                    ) ?: return@async null
                    enrichDisplayFields(matched, appleSubtitle = lockup.subtitle, langCode = langCode)
                }
            }.awaitAll()
        }
        resolvedPairs
            .asSequence()
            .filterNotNull()
            .distinctBy { it.packageName }
            .take(maxItems)
            .toList()
    }

    suspend fun resolveEventShelf(
        rawEvents: List<GamesAppEventItem>,
        existingPool: List<AppInfo>,
        langCode: String
    ): List<GamesMatchedEventRecord> = withContext(Dispatchers.IO) {
        if (rawEvents.isEmpty()) return@withContext emptyList()
        val playRepo = repository as? PlayAppRepository
        val resolved = coroutineScope {
            rawEvents.take(12).map { ev ->
                async {
                    val matchedApp = crossMatcher.resolveSingle(
                        lockup = ev.lockup,
                        existingPool = existingPool,
                        searchPlay = { q -> playRepo?.searchPlayGamesForCrossMatch(q).orEmpty() },
                        lookupPackage = { pkg -> playRepo?.getPlayGameForCrossMatch(pkg) },
                        allowNonGame = false
                    ) ?: return@async null

                    GamesMatchedEventRecord(
                        id = ev.id,
                        badge = ev.badge,
                        formattedDate = ev.formattedDate,
                        title = ev.title,
                        subtitle = ev.subtitle,
                        artworkUrl = ev.artworkUrl,
                        bgColorArgb = ev.bgColorArgb,
                        pageUrl = ev.pageUrl,
                        app = enrichDisplayFields(matchedApp, appleSubtitle = ev.lockup.subtitle, langCode = langCode)
                    )
                }
            }.awaitAll()
        }
        resolved.filterNotNull().distinctBy { it.app.packageName }
    }

    private fun enrichDisplayFields(
        app: AppInfo,
        appleSubtitle: String?,
        langCode: String
    ): AppInfo {
        val cleanSubtitle = GamesCopySanitizer.resolveDisplaySubtitle(
            appleSubtitle = appleSubtitle,
            playSubtitle = app.summary,
            playCategory = app.category,
            appLang = langCode
        )
        // Preserve dual/sale formattedPrice completely untouched
        return app.copy(summary = cleanSubtitle)
    }

    companion object {
        private const val TAG = "GamesFeedRepository"
        val STALE_REFRESH_INTERVAL_MS: Long = TimeUnit.HOURS.toMillis(4)
    }
}

/**
 * Atomic per-locale disk snapshot store (`apple_games_tab_v2_${storefront}_${lang}.json`)
 * persisting ribbon pills, heroes, resolved lockup/chart/event shelves, and all 5 visual
 * editorial/category shelves (`Awards`, `Indies`, `Breakout`, `Franchises`, `Browse Categories`).
 */
private class GamesTabSnapshotStore(private val cacheDir: File) {
    private val ioMutex = Mutex()

    private fun fileFor(storefront: String, langCode: String): File {
        val sf = storefront.lowercase(Locale.US).replace(Regex("[^a-z0-9_-]"), "")
        val lg = langCode.lowercase(Locale.US).replace(Regex("[^a-z0-9_-]"), "")
        return File(cacheDir, "apple_games_tab_v6_${sf}_${lg}.json")
    }

    fun load(storefront: String, langCode: String): GamesTabDiskSnapshot? = runCatching {
        val file = fileFor(storefront, langCode)
        if (!file.exists()) return null
        val root = JsonParser.parseString(file.readText()).asJsonObject
        val savedAt = root.get("savedAtMs")?.takeIf { it.isJsonPrimitive }?.asLong ?: 0L
        val fetchedAt = root.get("fetchedAtMillis")?.takeIf { it.isJsonPrimitive }?.asLong ?: savedAt

        val pills = ArrayList<GamesRibbonPillItem>()
        root.getAsJsonArray("ribbonPills")?.forEach { el ->
            val o = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
            val title = o.str("title")
            if (title.isBlank()) return@forEach
            pills += GamesRibbonPillItem(
                id = o.str("id").ifBlank { title.lowercase(Locale.ROOT) },
                title = title,
                iconUrl = o.str("iconUrl"),
                pageUrl = o.str("pageUrl"),
                categoryId = o.str("categoryId")
            )
        }

        val heroes = ArrayList<GamesMatchedHeroRecord>()
        root.getAsJsonArray("heroes")?.forEach { el ->
            val o = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
            val app = o.getAsJsonObject("app")?.let(PlayAppSummary::fromJson)?.toAppInfo() ?: return@forEach
            heroes += GamesMatchedHeroRecord(
                id = o.str("id"),
                caption = o.str("caption"),
                title = o.str("title"),
                subtitle = o.str("subtitle"),
                artworkUrl = o.str("artworkUrl"),
                bgColorArgb = o.nullableLong("bgColorArgb"),
                textColorArgb = o.nullableLong("textColorArgb"),
                badgeText = o.str("badgeText"),
                pageUrl = o.str("pageUrl"),
                app = app
            )
        }

        val shelves = ArrayList<GamesResolvedShelfRecord>()
        root.getAsJsonArray("shelves")?.forEach { el ->
            val o = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
            val id = o.str("id")
            if (id.isBlank()) return@forEach
            val kind = runCatching { GamesShelfKind.valueOf(o.str("kind")) }
                .getOrDefault(GamesShelfKind.LOCKUPS)
            val chartType = runCatching { GamesChartType.valueOf(o.str("chartType")) }
                .getOrDefault(GamesChartType.NONE)

            val apps = ArrayList<AppInfo>()
            o.getAsJsonArray("apps")?.forEach { aEl ->
                aEl.takeIf { it.isJsonObject }?.asJsonObject
                    ?.let(PlayAppSummary::fromJson)
                    ?.toAppInfo()
                    ?.let { apps += it }
            }

            val events = ArrayList<GamesMatchedEventRecord>()
            o.getAsJsonArray("events")?.forEach { eEl ->
                val eo = eEl.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
                val app = eo.getAsJsonObject("app")?.let(PlayAppSummary::fromJson)?.toAppInfo()
                    ?: return@forEach
                events += GamesMatchedEventRecord(
                    id = eo.str("id"),
                    badge = eo.str("badge"),
                    formattedDate = eo.str("formattedDate"),
                    title = eo.str("title"),
                    subtitle = eo.str("subtitle"),
                    artworkUrl = eo.str("artworkUrl"),
                    bgColorArgb = eo.nullableLong("bgColorArgb"),
                    pageUrl = eo.str("pageUrl"),
                    app = app
                )
            }

            val bricks = ArrayList<GamesEditorialBrickItem>()
            o.getAsJsonArray("bricks")?.forEach { bEl ->
                val bo = bEl.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
                bricks += GamesEditorialBrickItem(
                    id = bo.str("id"),
                    title = bo.str("title"),
                    subtitle = bo.str("subtitle"),
                    artworkUrl = bo.str("artworkUrl"),
                    bgColorArgb = bo.nullableLong("bgColorArgb"),
                    pageUrl = bo.str("pageUrl")
                )
            }

            val breakout = o.getAsJsonObject("breakout")?.let { br ->
                GamesBreakoutItem(
                    id = br.str("id"),
                    eyebrow = br.str("eyebrow"),
                    title = br.str("title"),
                    subtitle = br.str("subtitle"),
                    artworkUrl = br.str("artworkUrl"),
                    videoUrl = br.str("videoUrl"),
                    bgColorArgb = br.nullableLong("bgColorArgb"),
                    pageUrl = br.str("pageUrl")
                )
            }

            val categoryTiles = ArrayList<GamesCategoryTileItem>()
            o.getAsJsonArray("categoryTiles")?.forEach { cEl ->
                val co = cEl.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
                categoryTiles += GamesCategoryTileItem(
                    id = co.str("id"),
                    title = co.str("title"),
                    artworkUrl = co.str("artworkUrl"),
                    bgColorArgb = co.nullableLong("bgColorArgb"),
                    pageUrl = co.str("pageUrl"),
                    categoryId = co.str("categoryId")
                )
            }

            val hasData = apps.isNotEmpty() || events.isNotEmpty() || bricks.isNotEmpty() ||
                breakout != null || categoryTiles.isNotEmpty()
            if (hasData) {
                shelves += GamesResolvedShelfRecord(
                    id = id,
                    title = o.str("title"),
                    subtitle = o.str("subtitle"),
                    contentType = o.str("contentType"),
                    kind = kind,
                    chartType = chartType,
                    state = GamesShelfLoadState.RESOLVED,
                    apps = apps,
                    events = events,
                    bricks = bricks,
                    breakout = breakout,
                    categoryTiles = categoryTiles
                )
            }
        }

        if (heroes.isEmpty() && shelves.isEmpty()) return null
        GamesTabDiskSnapshot(
            storefront = storefront,
            langCode = langCode,
            ribbonPills = pills,
            heroes = heroes,
            shelves = shelves,
            savedAtMs = savedAt,
            fetchedAtMillis = fetchedAt
        )
    }.getOrNull()

    suspend fun save(snapshot: GamesTabDiskSnapshot) {
        ioMutex.withLock {
            runCatching {
                val root = JsonObject().apply {
                    addProperty("storefront", snapshot.storefront)
                    addProperty("langCode", snapshot.langCode)
                    addProperty("savedAtMs", snapshot.savedAtMs)
                    addProperty("fetchedAtMillis", snapshot.fetchedAtMillis)

                    val pillsArr = JsonArray()
                    snapshot.ribbonPills.forEach { p ->
                        pillsArr.add(JsonObject().apply {
                            addProperty("id", p.id)
                            addProperty("title", p.title)
                            addProperty("iconUrl", p.iconUrl)
                            addProperty("pageUrl", p.pageUrl)
                            addProperty("categoryId", p.categoryId)
                        })
                    }
                    add("ribbonPills", pillsArr)

                    val heroesArr = JsonArray()
                    snapshot.heroes.forEach { h ->
                        heroesArr.add(JsonObject().apply {
                            addProperty("id", h.id)
                            addProperty("caption", h.caption)
                            addProperty("title", h.title)
                            addProperty("subtitle", h.subtitle)
                            addProperty("artworkUrl", h.artworkUrl)
                            h.bgColorArgb?.let { addProperty("bgColorArgb", it) }
                            h.textColorArgb?.let { addProperty("textColorArgb", it) }
                            addProperty("badgeText", h.badgeText)
                            addProperty("pageUrl", h.pageUrl)
                            add("app", PlayAppSummary.fromAppInfo(h.app).toJson())
                        })
                    }
                    add("heroes", heroesArr)

                    val shelvesArr = JsonArray()
                    snapshot.shelves
                        .filter { it.state == GamesShelfLoadState.RESOLVED }
                        .forEach { s ->
                            shelvesArr.add(JsonObject().apply {
                                addProperty("id", s.id)
                                addProperty("title", s.title)
                                addProperty("subtitle", s.subtitle)
                                addProperty("contentType", s.contentType)
                                addProperty("kind", s.kind.name)
                                addProperty("chartType", s.chartType.name)

                                val appsArr = JsonArray()
                                s.apps.forEach { a -> appsArr.add(PlayAppSummary.fromAppInfo(a).toJson()) }
                                add("apps", appsArr)

                                val eventsArr = JsonArray()
                                s.events.forEach { ev ->
                                    eventsArr.add(JsonObject().apply {
                                        addProperty("id", ev.id)
                                        addProperty("badge", ev.badge)
                                        addProperty("formattedDate", ev.formattedDate)
                                        addProperty("title", ev.title)
                                        addProperty("subtitle", ev.subtitle)
                                        addProperty("artworkUrl", ev.artworkUrl)
                                        ev.bgColorArgb?.let { addProperty("bgColorArgb", it) }
                                        addProperty("pageUrl", ev.pageUrl)
                                        add("app", PlayAppSummary.fromAppInfo(ev.app).toJson())
                                    })
                                }
                                add("events", eventsArr)

                                val bricksArr = JsonArray()
                                s.bricks.forEach { b ->
                                    bricksArr.add(JsonObject().apply {
                                        addProperty("id", b.id)
                                        addProperty("title", b.title)
                                        addProperty("subtitle", b.subtitle)
                                        addProperty("artworkUrl", b.artworkUrl)
                                        b.bgColorArgb?.let { addProperty("bgColorArgb", it) }
                                        addProperty("pageUrl", b.pageUrl)
                                    })
                                }
                                add("bricks", bricksArr)

                                s.breakout?.let { br ->
                                    add("breakout", JsonObject().apply {
                                        addProperty("id", br.id)
                                        addProperty("eyebrow", br.eyebrow)
                                        addProperty("title", br.title)
                                        addProperty("subtitle", br.subtitle)
                                        addProperty("artworkUrl", br.artworkUrl)
                                        addProperty("videoUrl", br.videoUrl)
                                        br.bgColorArgb?.let { addProperty("bgColorArgb", it) }
                                        addProperty("pageUrl", br.pageUrl)
                                    })
                                }

                                val tilesArr = JsonArray()
                                s.categoryTiles.forEach { t ->
                                    tilesArr.add(JsonObject().apply {
                                        addProperty("id", t.id)
                                        addProperty("title", t.title)
                                        addProperty("artworkUrl", t.artworkUrl)
                                        t.bgColorArgb?.let { addProperty("bgColorArgb", it) }
                                        addProperty("pageUrl", t.pageUrl)
                                        addProperty("categoryId", t.categoryId)
                                    })
                                }
                                add("categoryTiles", tilesArr)
                            })
                        }
                    add("shelves", shelvesArr)
                }

                cacheDir.mkdirs()
                val target = fileFor(snapshot.storefront, snapshot.langCode)
                val tmp = File(cacheDir, "${target.name}.tmp")
                tmp.writeText(root.toString())
                if (!tmp.renameTo(target)) {
                    target.writeText(root.toString())
                    tmp.delete()
                }
            }.onFailure { err ->
                Log.w("GamesTabSnapshotStore", "Failed saving snapshot: ${err.message}")
            }
        }
    }

    fun clearAll() {
        runCatching {
            cacheDir.listFiles { f -> f.name.startsWith("apple_games_tab_v") }
                ?.forEach { it.delete() }
        }
    }

    private fun JsonObject.str(key: String): String =
        get(key)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()

    private fun JsonObject.nullableLong(key: String): Long? =
        get(key)?.takeIf { it.isJsonPrimitive }?.asLong

    companion object {
        private const val SNAPSHOT_TTL_MS = 24L * 60L * 60L * 1000L
    }
}
