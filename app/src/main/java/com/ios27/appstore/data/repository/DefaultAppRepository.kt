package com.ios27.appstore.data.repository

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import com.ios27.appstore.data.local.AppDao
import com.ios27.appstore.data.local.AppDatabase
import com.ios27.appstore.data.local.AppEntity
import com.ios27.appstore.data.local.AppMetadataDao
import com.ios27.appstore.data.local.AppMetadataEntity
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.EditorialStory
import com.ios27.appstore.data.model.editorialEyebrow
import com.ios27.appstore.data.model.InstallState
import com.ios27.appstore.data.model.isGameOnly
import com.ios27.appstore.data.model.upgradePlayImageUrl
import com.ios27.appstore.data.remote.CatalogApi
import com.ios27.appstore.data.remote.EtagStore
import com.ios27.appstore.data.remote.FdroidApi
import com.ios27.appstore.data.remote.FdroidApp
import com.ios27.appstore.data.remote.FdroidPackage
import com.ios27.appstore.data.remote.GithubApi
import com.ios27.appstore.data.remote.NetworkModule
import com.ios27.appstore.data.remote.StreamingFdroidParser
import com.ios27.appstore.installer.root.InstalledPackageMonitor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import retrofit2.HttpException
import java.io.IOException
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Real implementation of [AppRepository].
 *
 * - Room is the source of truth for catalog emission ([observeCatalog]).
 * - [refreshCatalog] streams the IzzyOnDroid index with a JsonReader (batched
 *   atomic Room upserts), then merges the secondary F-Droid-compatible catalog.
 *   ETags turn unchanged responses into HTTP 304, which is a no-op that leaves
 *   the cached rows untouched. Failures never crash: cached data keeps flowing.
 * - Real GitHub metadata (stars/forks/release downloads) is fetched with a 24h
 *   cache and a per-refresh request budget, and stored in Room. No ratings,
 *   reviews or histograms are ever fabricated.
 * - Installed state comes from the real PackageManager; CLOUD is only used for
 *   installed-before, currently-absent, downloadable owned apps.
 */
class DefaultAppRepository(private val context: Context) : AppRepository {

    private val database = AppDatabase.get(context)
    private val appDao: AppDao = database.appDao()
    private val metadataDao: AppMetadataDao = database.appMetadataDao()
    private val githubApi: GithubApi = NetworkModule.githubApi()
    private val pm: PackageManager = context.packageManager

    /** Budget for GitHub calls within one refresh (2 requests per repo -> <= 50/hr). */
    private val githubBudget = AtomicInteger(0)

    /**
     * Ownership signal written by the installer (W3) after a successful install:
     * SharedPreferences "ios27_appstore_owned", key "owned_packages", Set<String>.
     */
    private val ownedPrefs: SharedPreferences? by lazy {
        runCatching {
            context.getSharedPreferences("ios27_appstore_owned", Context.MODE_PRIVATE)
        }.getOrNull()
    }

    /** Non-reactive read so a fresh ownership write is seen on the next computation. */
    private fun ownedPackages(): Set<String> = runCatching {
        ownedPrefs?.getStringSet("owned_packages", mutableSetOf<String>())?.toSet() ?: emptySet()
    }.getOrDefault(emptySet())

    @Volatile
    private var installedVersions: Map<String, Long> =
        InstalledPackageMonitor.currentInstalledVersions().orEmpty()

    /** APK checksums parsed from the real index; exposed for optional integrity checks. */
    private val apkHashes = ConcurrentHashMap<String, String>()

    companion object {
        private const val METADATA_TTL_MS = 24L * 60 * 60 * 1000
        private const val MAX_GITHUB_REPOS_PER_REFRESH = 20
        private val GITHUB_REPO_REGEX =
            Regex("""https?://github\.com/([^/\s#?]+)/([^/\s#?]+)""", RegexOption.IGNORE_CASE)

        internal fun parseGithubRepo(sourceCode: String?): Pair<String, String>? {
            if (sourceCode.isNullOrBlank()) return null
            val match = GITHUB_REPO_REGEX.find(sourceCode) ?: return null
            val owner = match.groupValues[1].trim()
            val repo = match.groupValues[2].trim()
                .removeSuffix(".git")
                .trimEnd(',', '.', '/')
            return if (owner.isBlank() || repo.isBlank()) null else owner to repo
        }
    }

    // ------------------------------------------------------------------ contract

    private val catalogScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    init {
        if (!InstalledPackageMonitor.isLoaded) {
            catalogScope.launch(Dispatchers.IO) {
                installedVersions = readInstalledVersions()
            }
        }
    }

    private val sharedCatalogFlow: Flow<List<AppInfo>> = appDao.observeAll()
        .map { entities ->
            entities.map { entity -> applyInstallState(entity.toAppInfo()) }
        }
        .flowOn(Dispatchers.Default)
        .shareIn(
            scope = catalogScope,
            started = SharingStarted.WhileSubscribed(stopTimeoutMillis = 0L),
            replay = 1
        )

    override fun observeCatalog(): Flow<List<AppInfo>> = sharedCatalogFlow

    override fun observeCatalogNotEmpty(): Flow<Boolean> =
        appDao.observeHasAny().distinctUntilChanged()

    override fun observeCatalogFallbackSlice(limit: Int, gamesOnly: Boolean): Flow<List<AppInfo>> =
        (if (gamesOnly) appDao.observeTopGames(limit) else appDao.observeTopApps(limit))
            .map { entities -> entities.map { entity -> applyInstallState(entity.toAppInfo()) } }
            .flowOn(Dispatchers.Default)

    override suspend fun refreshCatalog(): Result<Unit> = withContext(Dispatchers.IO) {
        githubBudget.set(0)
        var anySuccess = false
        var firstError: Throwable? = null

        val primary = runCatching { streamPrimary() }
        if (primary.isSuccess) {
            anySuccess = true
        } else {
            firstError = primary.exceptionOrNull()
        }

        val secondary = runCatching { fetchAndUpsertSecondary() }
        if (secondary.isSuccess) {
            anySuccess = true
        } else if (firstError == null) {
            firstError = secondary.exceptionOrNull()
        }

        if (!anySuccess) {
            return@withContext Result.failure(
                firstError ?: IOException("No catalog source returned data")
            )
        }

        // Both sources may have written rows with placeholder ranks; recompute a
        // stable global order over the fully merged cache. A pure 304/304 result
        // is a true no-op: cached rows (and their ranks) are left untouched.
        val bothNotModified = primary.getOrDefault(false) && secondary.getOrDefault(false)
        if (!bothNotModified) rerankCatalog()
        installedVersions = readInstalledVersions()
        Result.success(Unit)
    }

    override suspend fun getApp(packageName: String): AppInfo? = withContext(Dispatchers.IO) {
        val entity = appDao.byPackage(packageName) ?: return@withContext null
        val liveCode = InstalledPackageMonitor.currentInstalledVersions()?.get(packageName)
            ?: querySingleInstalledVersion(packageName)
        applyInstallState(entity.toAppInfo(), liveCodeOverride = liveCode)
    }

    override suspend fun getFeatured(): List<EditorialStory> = withContext(Dispatchers.Default) {
        // Read only the rows we actually feature. Mapping the whole catalog on
        // every sync batch made first paint take tens of seconds.
        val apps = appDao.topApps(60).map { applyInstallState(it.toAppInfo()) }
        if (apps.isEmpty()) return@withContext emptyList<EditorialStory>()

        val ranked = apps.sortedBy { it.chartRank }
        val stories = ArrayList<EditorialStory>(3)

        ranked.firstOrNull()?.let { app ->
            stories += EditorialStory(
                id = "app-of-the-day-${app.packageName}",
                label = "APP OF THE DAY",
                eyebrow = editorialEyebrow("APP OF THE DAY", app, 0),
                title = app.name,
                subtitle = app.summary.ifBlank { "Featured open-source app" },
                backgroundImageUrl = app.featuredImageUrl ?: app.screenshots.firstOrNull() ?: app.iconUrl,
                app = app,
                body = app.description,
                relatedApps = ranked.filterNot { it.packageName == app.packageName }.take(2)
            )
        }

        ranked.firstOrNull { isGame(it) }?.let { app ->
            stories += EditorialStory(
                id = "game-of-the-day-${app.packageName}",
                label = "GAME OF THE DAY",
                eyebrow = editorialEyebrow("GAME OF THE DAY", app, 1),
                title = app.name,
                subtitle = app.summary.ifBlank { "Featured open-source game" },
                backgroundImageUrl = app.featuredImageUrl ?: app.screenshots.firstOrNull() ?: app.iconUrl,
                app = app,
                body = app.description,
                relatedApps = ranked.filterNot { it.packageName == app.packageName }.take(2)
            )
        }

        val collectionAnchor = ranked.firstOrNull { it.screenshots.isNotEmpty() } ?: ranked.first()
        val names = ranked.take(5).map { it.name }
        stories += EditorialStory(
            id = "collection-open-source-favorites",
            label = "COLLECTION",
            eyebrow = editorialEyebrow("COLLECTION", collectionAnchor, 3),
            title = "Open Source Favorites",
            subtitle = names.take(3).joinToString(", "),
            backgroundImageUrl = collectionAnchor.screenshots.firstOrNull() ?: collectionAnchor.iconUrl,
            app = collectionAnchor,
            body = "Hand-picked from ${apps.size} real open-source apps: ${names.joinToString(", ")}.",
            relatedApps = ranked.filterNot { it.packageName == collectionAnchor.packageName }.take(4)
        )

        stories
    }

    override suspend fun getTopFree(category: String, games: Boolean): List<AppInfo> =
        withContext(Dispatchers.Default) {
            var apps = if (games) {
                appDao.topGames(250).map { it.toAppInfo() }.filter { isGameOnly(it) }
            } else {
                appDao.topApps(250).map { it.toAppInfo() }
            }
            if (category.isNotBlank() &&
                !category.equals("All", ignoreCase = true) &&
                !category.equals("All Games", ignoreCase = true) &&
                !category.equals("Top Free", ignoreCase = true)
            ) {
                val needle = category.removePrefix("GAME_").removePrefix("game_").replace('_', ' ')
                apps = apps.filter {
                    it.category.equals(category, ignoreCase = true) ||
                        it.category.contains(needle, ignoreCase = true)
                }
            }
            apps.sortedBy { it.chartRank }
                .take(25)
                .mapIndexed { index, app -> applyInstallState(app.copy(chartRank = index + 1)) }
        }

    override suspend fun search(query: String): List<AppInfo> = withContext(Dispatchers.Default) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()
        appDao.search(trimmed).map { applyInstallState(it.toAppInfo()) }
    }

    override suspend fun getInstalledApps(): List<AppInfo> = withContext(Dispatchers.IO) {
        val installedList = safeInstalledPackages()
        val catalog = loadCatalogMapFor(installedList.mapNotNull { it.packageName })

        installedList.mapNotNull { info ->
            val pkg = info.packageName ?: return@mapNotNull null
            if (pkg.isBlank()) return@mapNotNull null
            val installedCode = versionCodeOf(info)
            val label = info.applicationInfo?.loadLabel(pm)?.toString()?.takeIf { it.isNotBlank() }

            val catalogApp = catalog[pkg]
            if (catalogApp != null) {
                val hasUpdate = isCatalogUpdateEligible(
                    app = catalogApp,
                    installedCode = installedCode,
                    installedVersionName = info.versionName
                )
                val state = if (hasUpdate) InstallState.UPDATE else InstallState.OPEN
                catalogApp.copy(
                    name = label ?: catalogApp.name,
                    versionName = info.versionName ?: catalogApp.versionName,
                    versionCode = installedCode,
                    isInstalled = true,
                    installState = state
                )
            } else {
                // Installed but not in any catalog. OPEN if launchable, else GET.
                val launchable = pm.getLaunchIntentForPackage(pkg) != null
                AppInfo(
                    packageName = pkg,
                    name = label ?: pkg,
                    versionName = info.versionName ?: "",
                    versionCode = installedCode,
                    isInstalled = true,
                    installState = if (launchable) InstallState.OPEN else InstallState.GET,
                    source = "installed",
                    updatedAt = info.lastUpdateTime
                )
            }
        }
    }

    override suspend fun getAvailableUpdates(): List<AppInfo> = withContext(Dispatchers.IO) {
        val installed = safeInstalledPackages().associate { info ->
            info.packageName to versionCodeOf(info)
        }
        if (installed.isEmpty()) return@withContext emptyList()
        val catalog = loadCatalogMapFor(installed.keys)
        catalog.values.mapNotNull { app ->
            val installedCode = installed[app.packageName] ?: return@mapNotNull null
            if (app.apkUrl != null && app.versionCode > installedCode) {
                app.copy(isInstalled = true, installState = InstallState.UPDATE)
            } else {
                null
            }
        }
    }

    private suspend fun loadCatalogMapFor(packageNames: Collection<String>): Map<String, AppInfo> {
        val distinct = packageNames.filter { it.isNotBlank() }.distinct()
        if (distinct.isEmpty()) return emptyMap()
        return distinct.chunked(500)
            .flatMap { chunk -> appDao.byPackages(chunk) }
            .associate { entity -> entity.packageName to entity.toAppInfo() }
    }

    /** Extra (non-contract) accessor for the checksum parsed from the real index. */
    fun apkHash(packageName: String): String? = apkHashes[packageName]

    // ------------------------------------------------------------------ fetching

    /**
     * Streams the primary index. Returns true when the server answered 304 (the
     * cached rows are left untouched), false when fresh data was written.
     */
    private suspend fun streamPrimary(): Boolean =
        streamCatalogIndex(
            url = FdroidApi.BASE_URL + "index-v1.json",
            base = FdroidApi.BASE_URL,
            sourceName = "fdroid",
            skipPackages = emptySet()
        )

    /** Returns true when the secondary source answered 304 (no refresh needed). */
    private suspend fun fetchAndUpsertSecondary(): Boolean {
        // Primary entries always win; skip packages already owned by the primary source.
        val primaryPackages = appDao.primaryPackageNames().toHashSet()
        return streamCatalogIndex(
            url = CatalogApi.BASE_URL + "index-v1.json",
            base = CatalogApi.BASE_URL,
            sourceName = "catalog",
            skipPackages = primaryPackages
        )
    }

    private suspend fun streamCatalogIndex(
        url: String,
        base: String,
        sourceName: String,
        skipPackages: Set<String>
    ): Boolean {
        val builder = Request.Builder().url(url)
        EtagStore.get(context, url)?.let { builder.header("If-None-Match", it) }

        val pendingGithub = LinkedHashMap<Pair<String, String>, MutableList<String>>()
        val response = NetworkModule.okHttpClient.newCall(builder.build()).execute()
        val notModified = response.use { resp ->
            if (resp.code == 304) {
                true
            } else {
                if (!resp.isSuccessful) throw IOException("Catalog HTTP ${resp.code} ($url)")
                val etag = resp.header("ETag")
                val body = resp.body
                body.use { responseBody ->
                    StreamingFdroidParser.parse(responseBody, NetworkModule.gson) { parsedBatch ->
                        val filtered = if (skipPackages.isEmpty()) parsedBatch
                        else parsedBatch.filterNot { it.packageName in skipPackages }
                        if (filtered.isEmpty()) return@parse

                        val infos = filtered.map { entry ->
                            val raw = mapFdroidApp(
                                pkg = entry.packageName,
                                app = entry.app,
                                versions = entry.versions,
                                base = base,
                                repoTimestamp = entry.repoTimestamp,
                                sourceName = sourceName
                            )
                            val (enriched, staleRepo) = applyCachedMetadata(raw, entry.app.sourceCode)
                            if (staleRepo != null &&
                                pendingGithub.size < MAX_GITHUB_REPOS_PER_REFRESH
                            ) {
                                pendingGithub.getOrPut(staleRepo) { ArrayList(2) }
                                    .add(enriched.packageName)
                            }
                            enriched
                        }
                        upsertPreservingPlayMetadata(infos)
                    }
                }
                if (!etag.isNullOrBlank()) EtagStore.put(context, url, etag)
                false
            }
        }
        // Enrich stale GitHub metadata AFTER the primary HTTP stream has closed
        // so slow/rate-limited GitHub calls never stall or time out catalog streaming.
        if (!notModified && pendingGithub.isNotEmpty()) {
            enrichStaleGithubMetadata(pendingGithub)
        }
        return notModified
    }

    /**
     * Upserts F-Droid/catalog rows while preserving richer Google Play display/pricing
     * fields whenever Room already holds a `source == "play"` entry for that package.
     */
    private suspend fun upsertPreservingPlayMetadata(infos: List<AppInfo>) {
        if (infos.isEmpty()) return
        val existing = appDao.byPackages(infos.map { it.packageName })
            .associateBy { it.packageName }
        val merged = infos.map { fresh ->
            val current = existing[fresh.packageName]
            if (current != null && current.source.equals("play", ignoreCase = true)) {
                current.copy(
                    apkUrl = fresh.apkUrl ?: current.apkUrl,
                    apkName = fresh.apkName.ifBlank { current.apkName },
                    versionName = current.versionName.ifBlank { fresh.versionName },
                    versionCode = maxOf(current.versionCode, fresh.versionCode),
                    sizeBytes = if (current.sizeBytes > 0L) current.sizeBytes else fresh.sizeBytes,
                    permissions = current.permissions.ifEmpty { fresh.permissions },
                    githubStars = if (fresh.githubStars > 0L) fresh.githubStars else current.githubStars,
                    githubForks = if (fresh.githubForks > 0L) fresh.githubForks else current.githubForks,
                    downloadCount = maxOf(current.downloadCount, fresh.downloadCount)
                )
            } else {
                fresh.toEntity()
            }
        }
        appDao.upsertBatch(merged)
    }

    private suspend fun rerankCatalog() {
        val candidates = appDao.rankCandidates()
        if (candidates.isEmpty()) return
        val ranked = candidates.sortedWith(
            compareByDescending<AppDao.RankCandidate> { richnessScore(it) }
                .thenBy { it.name }
        )
        val changed = ArrayList<Pair<String, Int>>(ranked.size)
        ranked.forEachIndexed { index, candidate ->
            val newRank = index + 1
            if (candidate.chartRank != newRank) {
                changed += candidate.packageName to newRank
            }
        }
        if (changed.isNotEmpty()) appDao.updateRanks(changed)
    }

    private fun mapFdroidApp(
        pkg: String,
        app: FdroidApp,
        versions: List<FdroidPackage>,
        base: String,
        repoTimestamp: Long,
        sourceName: String = "fdroid"
    ): AppInfo {
        val version = versions
            .filter { !it.apkName.isNullOrBlank() }
            .maxByOrNull { it.versionCode ?: 0L }

        version?.hash?.takeIf { it.isNotBlank() }?.let { apkHashes[pkg] = it }

        val screenshots = asStringList(app.screenshots)
            .mapNotNull { resolveScreenshot(base, pkg, it) }
        val iconUrl = app.icon?.let { resolveIcon(base, it) }
        val versionCode = version?.versionCode
            ?: app.suggestedVersionCode?.toLongOrNull()
            ?: 0L

        return AppInfo(
            packageName = app.packageName?.takeIf { it.isNotBlank() } ?: pkg,
            name = app.name?.takeIf { it.isNotBlank() } ?: pkg,
            developer = app.authorName?.takeIf { it.isNotBlank() }
                ?: app.license?.takeIf { it.isNotBlank() }
                ?: "",
            iconUrl = iconUrl,
            featuredImageUrl = screenshots.firstOrNull(),
            screenshots = screenshots,
            summary = app.summary ?: "",
            description = app.description ?: "",
            changelog = changelogFor(app.changelogs, version?.versionCode),
            versionName = version?.versionName ?: app.suggestedVersionName ?: "",
            versionCode = versionCode,
            sizeBytes = version?.size ?: 0L,
            category = asStringList(app.categories).firstOrNull() ?: "",
            permissions = asStringList(version?.permissions),
            apkUrl = version?.apkName?.let { base + it.trimStart('/') },
            apkName = version?.apkName ?: "",
            source = sourceName,
            updatedAt = version?.added ?: repoTimestamp
        )
    }

    // --------------------------------------------------------- real GitHub metadata

    private suspend fun applyCachedMetadata(
        app: AppInfo,
        sourceCode: String?
    ): Pair<AppInfo, Pair<String, String>?> {
        val repoPair = parseGithubRepo(sourceCode) ?: return app to null
        val (owner, repo) = repoPair
        val cached = runCatching { metadataDao.byRepo(owner, repo) }.getOrNull()
        val now = System.currentTimeMillis()
        val isFresh = cached != null && now - cached.fetchedAt < METADATA_TTL_MS
        val updated = if (cached != null) {
            val published = parseIso8601(cached.publishedAt)
            app.copy(
                githubStars = cached.stars,
                githubForks = cached.forks,
                downloadCount = cached.releaseDownloadCount,
                metadataSource = "github:$owner/$repo",
                updatedAt = maxOf(app.updatedAt, published)
            )
        } else {
            app
        }
        return updated to (if (isFresh) null else repoPair)
    }

    private suspend fun enrichStaleGithubMetadata(
        pending: Map<Pair<String, String>, List<String>>
    ) {
        val updates = ArrayList<AppEntity>()
        for ((repoPair, packages) in pending) {
            if (githubBudget.get() >= MAX_GITHUB_REPOS_PER_REFRESH) break
            val (owner, repo) = repoPair
            val meta = fetchAndCacheGithubMetadata(owner, repo) ?: continue
            val published = parseIso8601(meta.publishedAt)
            val entities = packages.distinct().chunked(500).flatMap { appDao.byPackages(it) }
            entities.forEach { entity ->
                updates += entity.copy(
                    githubStars = meta.stars,
                    githubForks = meta.forks,
                    downloadCount = maxOf(entity.downloadCount, meta.releaseDownloadCount),
                    metadataSource = if (entity.source.equals("play", ignoreCase = true)) {
                        entity.metadataSource
                    } else {
                        "github:$owner/$repo"
                    },
                    updatedAt = maxOf(entity.updatedAt, published)
                )
            }
        }
        if (updates.isNotEmpty()) appDao.upsertBatch(updates)
    }

    private suspend fun fetchAndCacheGithubMetadata(owner: String, repo: String): AppMetadataEntity? {
        if (githubBudget.get() >= MAX_GITHUB_REPOS_PER_REFRESH) return null
        githubBudget.incrementAndGet()
        val fresh = try {
            val repoDto = githubApi.getRepo(owner, repo)
            val releases = runCatching { githubApi.getReleases(owner, repo) }
                .getOrDefault(emptyList())
            AppMetadataEntity(
                owner = owner,
                repo = repo,
                stars = repoDto.stars,
                forks = repoDto.forks,
                publishedAt = releases.firstOrNull()?.publishedAt.orEmpty(),
                releaseDownloadCount = releases.sumOf { release ->
                    release.assets.orEmpty().sumOf { it.downloadCount }
                },
                fetchedAt = System.currentTimeMillis()
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (http: HttpException) {
            // Unauthenticated GitHub rate limit (403/429): halt remaining fetches this sync.
            if (http.code() == 403 || http.code() == 429) {
                githubBudget.set(MAX_GITHUB_REPOS_PER_REFRESH)
            }
            null
        } catch (_: Throwable) {
            null
        }
        if (fresh != null) runCatching { metadataDao.upsert(fresh) }
        return fresh
    }

    private fun parseIso8601(value: String): Long = try {
        if (value.isBlank()) 0L else Instant.parse(value).toEpochMilli()
    } catch (t: Throwable) {
        0L
    }

    // --------------------------------------------------------------- install state

    /** Public-to-repository helper so PlayAppRepository shares the exact install-state mapping. */
    internal fun resolveInstallState(app: AppInfo): AppInfo = applyInstallState(app)

    /**
     * Overlay the real install state on a catalog app.
     * - Installed: OPEN, or UPDATE with a strictly newer downloadable version.
     * - Absent but owned + downloadable: CLOUD (real re-download).
     * - Otherwise GET.
     */
    private fun applyInstallState(app: AppInfo, liveCodeOverride: Long? = null): AppInfo {
        val versions = InstalledPackageMonitor.currentInstalledVersions() ?: installedVersions
        val installedCode = liveCodeOverride ?: versions[app.packageName]
        if (installedCode == null) {
            if (app.isInstalled && !InstalledPackageMonitor.isLoaded && versions.isEmpty()) return app
            val canReDownload = app.apkUrl != null && ownedPackages().contains(app.packageName)
            return app.copy(
                isInstalled = false,
                installState = if (canReDownload) InstallState.CLOUD else InstallState.GET
            )
        }
        val installedVersionName = InstalledAppsRepository.installedApps.value
            .firstOrNull { it.packageName == app.packageName }
            ?.versionName
        val hasUpdate = isCatalogUpdateEligible(
            app = app,
            installedCode = installedCode,
            installedVersionName = installedVersionName
        )
        return app.copy(
            isInstalled = true,
            installState = if (hasUpdate) InstallState.UPDATE else InstallState.OPEN
        )
    }

    private fun isCatalogUpdateEligible(
        app: AppInfo,
        installedCode: Long,
        installedVersionName: String?
    ): Boolean {
        val pkg = app.packageName
        val isSuppressed = pkg in com.ios27.appstore.data.settings.IgnoredUpdatesManager.ignoredPackages.value ||
            pkg in com.ios27.appstore.installer.root.InstallSourceTracker.archivedDelistedPackages.value ||
            app.metadataSource.equals("archive-delisted", ignoreCase = true)
        if (isSuppressed) return false
        if (pkg in UpdatesRepository.availableUpdatePackages.value) return true
        val isPlaySource = app.source.equals("play", ignoreCase = true)
        val isSignedInPlay = UpdatesRepository.isSignedInPlaySource(app.source)
        return when {
            isPlaySource -> (isSignedInPlay ||
                (app.versionName.isNotBlank() && !installedVersionName.isNullOrBlank())) &&
                UpdatesRepository.isEligibleVersionUpdate(
                    installedVersionCode = installedCode,
                    installedVersionName = installedVersionName,
                    remoteVersionCode = app.versionCode,
                    remoteVersionName = app.versionName,
                    allowLowerSemVerOnHigherVersionCode = true,
                    allowSameVersionNameOnHigherVersionCode = isSignedInPlay,
                    packageName = pkg
                )
            app.apkUrl != null -> UpdatesRepository.isEligibleVersionUpdate(
                installedVersionCode = installedCode,
                installedVersionName = installedVersionName,
                remoteVersionCode = app.versionCode,
                remoteVersionName = app.versionName,
                allowLowerSemVerOnHigherVersionCode = false,
                allowSameVersionNameOnHigherVersionCode = false,
                packageName = pkg
            )
            else -> false
        }
    }

    private fun querySingleInstalledVersion(packageName: String): Long? = try {
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(packageName, 0)
        }
        versionCodeOf(info)
    } catch (_: Throwable) {
        null
    }

    private fun readInstalledVersions(): Map<String, Long> = try {
        safeInstalledPackages().associate { info ->
            info.packageName to versionCodeOf(info)
        }
    } catch (t: Throwable) {
        emptyMap()
    }

    private fun safeInstalledPackages(): List<PackageInfo> = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.getInstalledPackages(0)
        }
    } catch (t: Throwable) {
        emptyList()
    }

    private fun versionCodeOf(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }

    // ------------------------------------------------------------------ URL helpers

    private fun richnessScore(c: AppDao.RankCandidate): Int =
        (if (c.source.equals("play", ignoreCase = true)) 6 else 0) +
            (if (c.hasIcon != 0) 4 else 0) +
            (if (c.hasScreenshots != 0) 3 else 0) +
            (if (c.summary.isNotBlank()) 2 else 0) +
            (if (c.descriptionLen > 0) 2 else 0) +
            (c.descriptionLen / 200).coerceAtMost(5) +
            (c.versionCode / 100_000L).coerceAtMost(5L).toInt()

    private fun asStringList(value: Any?): List<String> = when (value) {
        null -> emptyList()
        is String -> listOf(value)
        is List<*> -> value.mapNotNull { it?.toString() }
        is Map<*, *> -> value.values.flatMap { nested ->
            when (nested) {
                null -> emptyList()
                is List<*> -> nested.mapNotNull { it?.toString() }
                else -> listOf(nested.toString())
            }
        }
        else -> listOf(value.toString())
    }

    private fun resolveIcon(base: String, icon: String): String? {
        val value = icon.trim().trimStart('/')
        if (value.isEmpty()) return null
        return when {
            value.startsWith("http://") || value.startsWith("https://") -> value
            value.startsWith("icons/") -> base + value
            else -> base + "icons/" + value
        }
    }

    private fun resolveScreenshot(base: String, pkg: String, shot: String): String? {
        val value = shot.trim().trimStart('/')
        if (value.isEmpty()) return null
        return when {
            value.startsWith("http://") || value.startsWith("https://") -> value
            value.startsWith("screenshots/") -> base + value
            value.contains("/") -> base + "screenshots/" + value
            else -> base + "screenshots/" + pkg + "/" + value
        }
    }

    private fun changelogFor(changelogs: Map<String, String>?, versionCode: Long?): String {
        if (changelogs.isNullOrEmpty()) return ""
        val keyed = versionCode?.let { changelogs[it.toString()] }
        return keyed?.takeIf { it.isNotBlank() }
            ?: changelogs.values.firstOrNull { it.isNotBlank() }
            ?: ""
    }

    private fun isGame(app: AppInfo): Boolean =
        app.category.contains("game", ignoreCase = true)

    // ------------------------------------------------------------- entity mapping

    private fun AppInfo.toEntity(): AppEntity = AppEntity(
        packageName = packageName,
        name = name,
        developer = developer,
        iconUrl = iconUrl,
        featuredImageUrl = featuredImageUrl,
        featureGraphicUrl = featureGraphicUrl,
        screenshots = screenshots,
        summary = summary,
        description = description,
        changelog = changelog,
        versionName = versionName,
        versionCode = versionCode,
        sizeBytes = sizeBytes,
        rating = rating,
        ratingCount = ratingCount,
        category = category,
        ageRating = ageRating,
        chartRank = chartRank,
        languages = languages,
        permissions = permissions,
        apkUrl = apkUrl,
        apkName = apkName,
        source = source,
        updatedAt = updatedAt,
        isInstalled = isInstalled,
        installState = installState.name,
        githubStars = githubStars,
        githubForks = githubForks,
        downloadCount = downloadCount,
        hasRealRatings = hasRealRatings,
        ratingHistogram = ratingHistogram,
        reviews = reviews,
        metadataSource = metadataSource,
        isFree = isFree,
        formattedPrice = formattedPrice,
        originalPrice = originalPrice,
        containsAds = containsAds,
        offersIap = offersIap
    )

    private fun AppEntity.toAppInfo(): AppInfo {
        val state = try {
            InstallState.valueOf(installState)
        } catch (t: Throwable) {
            InstallState.GET
        }
        return AppInfo(
            packageName = packageName,
            name = name,
            developer = developer,
            iconUrl = iconUrl?.let { upgradePlayImageUrl(it, 256) },
            featuredImageUrl = featuredImageUrl?.let { upgradePlayImageUrl(it, 1280) },
            featureGraphicUrl = featureGraphicUrl?.let { upgradePlayImageUrl(it, 1280) },
            screenshots = screenshots.map { upgradePlayImageUrl(it, 1280) },
            summary = summary,
            description = description,
            changelog = changelog,
            versionName = versionName,
            versionCode = versionCode,
            sizeBytes = sizeBytes,
            rating = rating,
            ratingCount = ratingCount,
            category = category,
            ageRating = ageRating,
            chartRank = chartRank,
            languages = languages,
            permissions = permissions,
            apkUrl = apkUrl,
            apkName = apkName,
            source = source,
            updatedAt = updatedAt,
            isInstalled = isInstalled,
            installState = state,
            githubStars = githubStars,
            githubForks = githubForks,
            downloadCount = downloadCount,
            hasRealRatings = hasRealRatings,
            ratingHistogram = ratingHistogram,
            reviews = reviews,
            metadataSource = metadataSource,
            isFree = isFree,
            formattedPrice = formattedPrice,
            originalPrice = originalPrice,
            containsAds = containsAds,
            offersIap = offersIap
        )
    }
}
