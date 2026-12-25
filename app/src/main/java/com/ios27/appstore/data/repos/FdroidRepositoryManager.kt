package com.ios27.appstore.data.repos

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import com.ios27.appstore.data.local.AppDatabase
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.network.NetworkMonitor
import com.ios27.appstore.data.remote.NetworkModule
import com.ios27.appstore.data.remote.StreamingFdroidParser
import com.ios27.appstore.data.repository.AppUpdateItem
import com.ios27.appstore.data.repository.InstalledAppsRepository
import com.ios27.appstore.installer.root.InstallSourceTracker
import java.io.File
import java.net.URI
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray

data class FdroidUpdateResult(
    val updates: List<AppUpdateItem>,
    val fdroidOwnedPackages: Set<String>
)

/**
 * Manages built-in and custom F-Droid repositories using streaming index-v2.json
 * parsing, conditional HTTP (ETag / If-Modified-Since), Room storage, and
 * certificate-verified source-aware update checks.
 */
object FdroidRepositoryManager {
    private const val TAG = "FdroidRepoManager"

    const val FDROID_OFFICIAL_URL = "https://f-droid.org/repo"
    const val IZZYONDROID_URL = "https://apt.izzysoft.de/fdroid/repo"
    const val SOURCE_PREFIX = "fdroid_repo:"

    private val BUILT_IN_REPOS = listOf(
        FdroidRepoEntity(
            id = FDROID_OFFICIAL_URL,
            name = "F-Droid Official",
            baseUrl = FDROID_OFFICIAL_URL,
            fingerprint = "43238D512C1E5EB2D6569F4A3AFBF5523418B82E0A3ED1552770ABB9A9C9CCAB",
            enabled = false,
            isBuiltIn = true
        ),
        FdroidRepoEntity(
            id = IZZYONDROID_URL,
            name = "IzzyOnDroid",
            baseUrl = IZZYONDROID_URL,
            fingerprint = "3BF0D6ABFEAE2F401707B6D966BE743BF0EEE49C2561B9BA39073711F628937A",
            enabled = false,
            isBuiltIn = true
        )
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncingSet = ConcurrentHashMap.newKeySet<String>()

    private val _syncingRepoIds = MutableStateFlow<Set<String>>(emptySet())
    val syncingRepoIds: StateFlow<Set<String>> = _syncingRepoIds.asStateFlow()

    @Volatile
    private var seeded = false

    fun ensureSeeded(context: Context) {
        if (seeded) return
        val appContext = context.applicationContext
        scope.launch {
            ensureSeededSuspend(appContext)
        }
    }

    suspend fun ensureSeededSuspend(context: Context) = withContext(Dispatchers.IO) {
        val dao = AppDatabase.get(context).fdroidRepoDao()
        for (repo in BUILT_IN_REPOS) {
            dao.insertRepoIfMissing(repo)
        }
        seeded = true
    }

    fun observeRepos(context: Context): Flow<List<FdroidRepoEntity>> {
        ensureSeeded(context)
        return AppDatabase.get(context).fdroidRepoDao().observeRepos()
    }

    suspend fun getReposSync(context: Context): List<FdroidRepoEntity> = withContext(Dispatchers.IO) {
        ensureSeededSuspend(context)
        AppDatabase.get(context).fdroidRepoDao().getReposSync()
    }

    suspend fun hasEnabledRepos(context: Context): Boolean = withContext(Dispatchers.IO) {
        ensureSeededSuspend(context)
        AppDatabase.get(context).fdroidRepoDao().getEnabledReposSync().isNotEmpty()
    }

    fun normalizeRepoUrl(rawUrl: String): String? {
        val trimmed = rawUrl.trim().trimEnd('/')
        if (trimmed.isBlank()) return null
        val withScheme = if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
            trimmed
        } else {
            "https://$trimmed"
        }
        val uri = runCatching { URI(withScheme) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
        if (scheme != "http" && scheme != "https") return null
        val host = uri.host?.trim().orEmpty()
        if (host.isBlank() || !host.contains('.')) return null
        val cleanPath = uri.rawPath.orEmpty()
            .removeSuffix("/index-v2.json")
            .removeSuffix("/index-v1.json")
            .removeSuffix("/index-v1.jar")
            .trimEnd('/')
        val portPart = if (uri.port > 0) ":${uri.port}" else ""
        return "$scheme://$host$portPart$cleanPath"
    }

    suspend fun toggleRepo(context: Context, repoId: String, enabled: Boolean) = withContext(Dispatchers.IO) {
        ensureSeededSuspend(context)
        val dao = AppDatabase.get(context).fdroidRepoDao()
        val existing = dao.getRepoById(repoId) ?: return@withContext
        dao.upsertRepo(existing.copy(enabled = enabled, lastError = null))
        if (enabled && (existing.appCount == 0 || System.currentTimeMillis() - existing.lastSyncedAtMs > 6L * 3600_000L)) {
            scope.launch { syncRepo(context, repoId, force = false) }
        }
    }

    suspend fun addCustomRepo(
        context: Context,
        rawUrl: String,
        name: String = "",
        fingerprint: String = "",
        enabled: Boolean = true
    ): Result<FdroidRepoEntity> = withContext(Dispatchers.IO) {
        ensureSeededSuspend(context)
        val normalized = normalizeRepoUrl(rawUrl)
            ?: return@withContext Result.failure(IllegalArgumentException("Invalid repository URL"))
        val host = runCatching { URI(normalized).host.orEmpty() }.getOrDefault(normalized)
        val resolvedName = name.trim().ifBlank { host }
        val dao = AppDatabase.get(context).fdroidRepoDao()
        val existing = dao.getRepoById(normalized)
        val entity = existing?.copy(
            name = resolvedName,
            fingerprint = fingerprint.trim().ifBlank { existing.fingerprint },
            enabled = enabled,
            lastError = null
        ) ?: FdroidRepoEntity(
            id = normalized,
            name = resolvedName,
            baseUrl = normalized,
            fingerprint = fingerprint.trim(),
            enabled = enabled,
            isBuiltIn = false
        )
        dao.upsertRepo(entity)
        if (enabled) {
            scope.launch { syncRepo(context, entity.id, force = true) }
        }
        Result.success(entity)
    }

    suspend fun deleteRepo(context: Context, repoId: String) = withContext(Dispatchers.IO) {
        val dao = AppDatabase.get(context).fdroidRepoDao()
        val existing = dao.getRepoById(repoId) ?: return@withContext
        if (existing.isBuiltIn) {
            dao.upsertRepo(existing.copy(enabled = false))
            return@withContext
        }
        dao.deleteAppsForRepo(repoId)
        dao.deleteRepo(repoId)
    }

    suspend fun syncAllEnabledRepos(context: Context, force: Boolean = false) = withContext(Dispatchers.IO) {
        ensureSeededSuspend(context)
        val enabled = AppDatabase.get(context).fdroidRepoDao().getEnabledReposSync()
        for (repo in enabled) {
            syncRepo(context, repo.id, force = force)
        }
    }

    suspend fun syncRepo(context: Context, repoId: String, force: Boolean = false): Result<Int> =
        withContext(Dispatchers.IO) {
            ensureSeededSuspend(context)
            val dao = AppDatabase.get(context).fdroidRepoDao()
            val repo = dao.getRepoById(repoId)
                ?: return@withContext Result.failure(IllegalArgumentException("Repository not found"))
            if (!NetworkMonitor.isOnline.value) {
                return@withContext Result.failure(IllegalStateException("Offline"))
            }
            if (!syncingSet.add(repoId)) {
                return@withContext Result.success(repo.appCount)
            }
            _syncingRepoIds.update { it + repoId }
            try {
                val base = repo.baseUrl.trimEnd('/')
                val v2Url = "$base/index-v2.json"
                val reqBuilder = Request.Builder()
                    .url(v2Url)
                    .header("User-Agent", "Appndroid-Store/2.1.0")
                    .header("Accept", "application/json")
                if (!force && repo.appCount > 0) {
                    repo.etag?.takeIf { it.isNotBlank() }?.let { reqBuilder.header("If-None-Match", it) }
                    repo.lastModified?.takeIf { it.isNotBlank() }?.let { reqBuilder.header("If-Modified-Since", it) }
                }

                NetworkModule.baseOkHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    when (resp.code) {
                        304 -> {
                            dao.upsertRepo(
                                repo.copy(
                                    lastSyncedAtMs = System.currentTimeMillis(),
                                    lastError = null
                                )
                            )
                            return@withContext Result.success(repo.appCount)
                        }
                        200 -> {
                            val newEtag = resp.header("ETag")
                            val newLastMod = resp.header("Last-Modified")
                            dao.deleteAppsForRepo(repo.id)
                            val summary = StreamingFdroidV2Parser.parse(
                                stream = resp.body.byteStream(),
                                repoId = repo.id,
                                baseUrl = base
                            ) { batch ->
                                dao.upsertApps(batch)
                            }
                            val finalCount = dao.countAppsForRepo(repo.id)
                            val updatedName = if (!repo.isBuiltIn && !summary.repoName.isNullOrBlank()) {
                                summary.repoName
                            } else {
                                repo.name
                            }
                            dao.upsertRepo(
                                repo.copy(
                                    name = updatedName,
                                    etag = newEtag,
                                    lastModified = newLastMod,
                                    lastSyncedAtMs = System.currentTimeMillis(),
                                    appCount = finalCount,
                                    lastError = null
                                )
                            )
                            return@withContext Result.success(finalCount)
                        }
                        404 -> {
                            // Fall back to streaming index-v1.json for legacy custom repos.
                            val count = syncRepoV1Fallback(dao, repo, base, force)
                            return@withContext Result.success(count)
                        }
                        else -> {
                            val err = "HTTP ${resp.code}"
                            dao.upsertRepo(repo.copy(lastError = err))
                            return@withContext Result.failure(IllegalStateException(err))
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                val msg = t.message?.take(96) ?: t::class.java.simpleName
                Log.w(TAG, "syncRepo failed for $repoId: $msg")
                runCatching { dao.upsertRepo(repo.copy(lastError = msg)) }
                return@withContext Result.failure(t)
            } finally {
                syncingSet.remove(repoId)
                _syncingRepoIds.update { it - repoId }
            }
        }

    private suspend fun syncRepoV1Fallback(
        dao: FdroidRepoDao,
        repo: FdroidRepoEntity,
        base: String,
        force: Boolean
    ): Int {
        val v1Url = "$base/index-v1.json"
        val reqBuilder = Request.Builder()
            .url(v1Url)
            .header("User-Agent", "Appndroid-Store/2.1.0")
        if (!force && repo.appCount > 0) {
            repo.etag?.takeIf { it.isNotBlank() }?.let { reqBuilder.header("If-None-Match", it) }
            repo.lastModified?.takeIf { it.isNotBlank() }?.let { reqBuilder.header("If-Modified-Since", it) }
        }
        NetworkModule.baseOkHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
            if (resp.code == 304) {
                dao.upsertRepo(repo.copy(lastSyncedAtMs = System.currentTimeMillis(), lastError = null))
                return repo.appCount
            }
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code}")
            }
            dao.deleteAppsForRepo(repo.id)
            StreamingFdroidParser.parse(resp.body, NetworkModule.gson) { batch ->
                val entities = batch.mapNotNull { parsed ->
                    val sorted = parsed.versions
                        .filter { !it.apkName.isNullOrBlank() && (it.versionCode ?: 0L) > 0L }
                        .sortedByDescending { it.versionCode ?: 0L }
                        .take(8)
                    if (sorted.isEmpty()) return@mapNotNull null
                    val versionEntries = sorted.map { v ->
                        val vc = v.versionCode ?: 0L
                        FdroidVersionEntry(
                            versionName = v.versionName.orEmpty().ifBlank { vc.toString() },
                            versionCode = vc,
                            apkUrl = "$base/${v.apkName!!.trimStart('/')}",
                            sha256 = v.hash.orEmpty(),
                            sizeBytes = v.size ?: 0L,
                            minSdk = v.minSdkVersion ?: v.sdkVersion ?: 0,
                            abis = emptyList(),
                            addedMs = v.added ?: 0L,
                            signerSha256 = ""
                        )
                    }
                    val icon = parsed.app.icon?.takeIf { it.isNotBlank() }?.let { "$base/icons-640/$it" }
                    val categoriesStr = (parsed.app.categories as? List<*>)
                        ?.mapNotNull { it?.toString()?.trim()?.takeIf { s -> s.isNotEmpty() } }
                        ?.joinToString(",")
                        .orEmpty()
                    FdroidAppEntity(
                        repoId = repo.id,
                        packageName = parsed.packageName,
                        name = parsed.app.name?.ifBlank { null }
                            ?: parsed.packageName.substringAfterLast('.'),
                        summary = parsed.app.summary.orEmpty(),
                        description = parsed.app.description.orEmpty().take(4000),
                        developer = parsed.app.authorName.orEmpty(),
                        license = parsed.app.license.orEmpty(),
                        iconUrl = icon,
                        screenshotsJson = "[]",
                        categories = categoriesStr,
                        latestVersionName = versionEntries.first().versionName,
                        latestVersionCode = versionEntries.first().versionCode,
                        latestApkUrl = versionEntries.first().apkUrl,
                        latestSha256 = versionEntries.first().sha256,
                        latestSizeBytes = versionEntries.first().sizeBytes,
                        latestMinSdk = versionEntries.first().minSdk,
                        latestSignerSha256 = versionEntries.first().signerSha256,
                        versionsJson = StreamingFdroidV2Parser.serializeVersions(versionEntries),
                        updatedAtMs = maxOf(parsed.repoTimestamp, versionEntries.first().addedMs)
                    )
                }
                if (entities.isNotEmpty()) dao.upsertApps(entities)
            }
            val count = dao.countAppsForRepo(repo.id)
            dao.upsertRepo(
                repo.copy(
                    etag = resp.header("ETag"),
                    lastModified = resp.header("Last-Modified"),
                    lastSyncedAtMs = System.currentTimeMillis(),
                    appCount = count,
                    lastError = null
                )
            )
            return count
        }
    }

    suspend fun searchEnabledApps(context: Context, query: String, limit: Int = 40): List<AppInfo> =
        withContext(Dispatchers.IO) {
            ensureSeededSuspend(context)
            val dao = AppDatabase.get(context).fdroidRepoDao()
            val reposById = dao.getEnabledReposSync().associateBy { it.id }
            if (reposById.isEmpty()) return@withContext emptyList()
            val trimmed = query.trim()
            val rows = if (trimmed.isBlank()) {
                dao.getEnabledApps(limit)
            } else {
                dao.searchEnabledApps(trimmed, limit)
            }
            rows.distinctBy { it.packageName }.map { entity ->
                entityToAppInfo(entity, reposById[entity.repoId]?.name ?: "F-Droid")
            }
        }

    suspend fun getEnabledBrowseApps(context: Context, limit: Int = 80): List<AppInfo> =
        searchEnabledApps(context, "", limit)

    data class FdroidPagedApps(
        val apps: List<AppInfo>,
        val nextOffset: Int,
        val hasMore: Boolean
    )

    internal fun <T> buildPagedSlice(
        rawRows: List<T>,
        offset: Int,
        limit: Int,
        keySelector: (T) -> String
    ): Triple<List<T>, Int, Boolean> {
        val safeOffset = offset.coerceAtLeast(0)
        if (limit <= 0) return Triple(emptyList(), safeOffset, false)
        val hasMore = rawRows.size > limit
        val pageRows = if (hasMore) rawRows.take(limit) else rawRows
        val nextOffset = safeOffset + pageRows.size
        val deduped = pageRows.distinctBy(keySelector)
        return Triple(deduped, nextOffset, hasMore)
    }

    suspend fun searchEnabledAppsPaged(
        context: Context,
        query: String,
        limit: Int = 25,
        offset: Int = 0
    ): FdroidPagedApps = withContext(Dispatchers.IO) {
        ensureSeededSuspend(context)
        val safeOffset = offset.coerceAtLeast(0)
        val dao = AppDatabase.get(context).fdroidRepoDao()
        val reposById = dao.getEnabledReposSync().associateBy { it.id }
        if (reposById.isEmpty() || limit <= 0) {
            return@withContext FdroidPagedApps(emptyList(), nextOffset = safeOffset, hasMore = false)
        }
        val trimmed = query.trim()
        val raw = if (trimmed.isBlank()) {
            dao.getEnabledAppsPaged(limit = limit + 1, offset = safeOffset)
        } else {
            dao.searchEnabledAppsPaged(query = trimmed, limit = limit + 1, offset = safeOffset)
        }
        val (dedupedRows, nextOffset, hasMore) = buildPagedSlice(
            rawRows = raw,
            offset = safeOffset,
            limit = limit,
            keySelector = { it.packageName }
        )
        val apps = dedupedRows.map { entity ->
            entityToAppInfo(entity, reposById[entity.repoId]?.name ?: "F-Droid")
        }
        FdroidPagedApps(apps = apps, nextOffset = nextOffset, hasMore = hasMore)
    }

    suspend fun getEnabledBrowseAppsPaged(
        context: Context,
        limit: Int = 25,
        offset: Int = 0
    ): FdroidPagedApps = searchEnabledAppsPaged(context, "", limit, offset)

    suspend fun findPreferredApp(context: Context, packageName: String): Pair<FdroidAppEntity, FdroidRepoEntity>? =
        withContext(Dispatchers.IO) {
            findAllEnabledMatchesForPackage(context, packageName).firstOrNull()
        }

    suspend fun findAllEnabledMatchesForPackage(
        context: Context,
        packageName: String
    ): List<Pair<FdroidAppEntity, FdroidRepoEntity>> = withContext(Dispatchers.IO) {
        ensureSeededSuspend(context)
        val dao = AppDatabase.get(context).fdroidRepoDao()
        val matches = dao.getEnabledAppsByPackage(packageName)
        if (matches.isEmpty()) return@withContext emptyList()
        val reposById = dao.getEnabledReposSync().associateBy { it.id }
        matches.sortedByDescending { it.latestVersionCode }.mapNotNull { entity ->
            val repo = reposById[entity.repoId] ?: return@mapNotNull null
            entity to repo
        }
    }

    suspend fun getEnabledAppsByDeveloper(
        context: Context,
        developer: String,
        limit: Int = 60
    ): List<AppInfo> = withContext(Dispatchers.IO) {
        val clean = developer.trim()
        if (clean.isBlank()) return@withContext emptyList()
        ensureSeededSuspend(context)
        val dao = AppDatabase.get(context).fdroidRepoDao()
        val reposById = dao.getEnabledReposSync().associateBy { it.id }
        if (reposById.isEmpty()) return@withContext emptyList()
        dao.getEnabledAppsByDeveloper(clean, limit)
            .filter { com.ios27.appstore.data.repository.isSameDeveloper(clean, it.developer) }
            .distinctBy { it.packageName }
            .map { entity -> entityToAppInfo(entity, reposById[entity.repoId]?.name ?: "F-Droid") }
    }

    suspend fun getVersionHistory(context: Context, packageName: String): List<Pair<String, FdroidVersionEntry>> =
        withContext(Dispatchers.IO) {
            ensureSeededSuspend(context)
            val dao = AppDatabase.get(context).fdroidRepoDao()
            val reposById = dao.getEnabledReposSync().associateBy { it.id }
            if (reposById.isEmpty()) return@withContext emptyList()
            val matches = dao.getEnabledAppsByPackage(packageName)
            buildList {
                for (entity in matches) {
                    val repoName = reposById[entity.repoId]?.name ?: "F-Droid"
                    StreamingFdroidV2Parser.deserializeVersions(entity.versionsJson).forEach { v ->
                        add(repoName to v)
                    }
                }
            }.distinctBy { it.second.versionCode to it.second.apkUrl }
                .sortedByDescending { it.second.versionCode }
        }

    /**
     * Checks installed apps against enabled F-Droid repos with strict signing-cert
     * and source-provenance isolation so Play/mirror apps are never cross-updated
     * and F-Droid apps never fall back to Play/mirrors.
     */
    suspend fun checkUpdatesForInstalledApps(context: Context): FdroidUpdateResult = withContext(Dispatchers.IO) {
        ensureSeededSuspend(context)
        val dao = AppDatabase.get(context).fdroidRepoDao()
        val reposById = dao.getEnabledReposSync().associateBy { it.id }
        if (reposById.isEmpty()) return@withContext FdroidUpdateResult(emptyList(), emptySet())

        val pm = context.packageManager
        val installed = runCatching { pm.getInstalledPackages(0) }.getOrDefault(emptyList())
        if (installed.isEmpty()) return@withContext FdroidUpdateResult(emptyList(), emptySet())

        val installedMap = installed.associateBy { it.packageName }
        val allCandidates = installedMap.keys.chunked(250).flatMap { chunk ->
            dao.getEnabledAppsForPackages(chunk)
        }
        if (allCandidates.isEmpty()) return@withContext FdroidUpdateResult(emptyList(), emptySet())

        val grouped = allCandidates.groupBy { it.packageName }
        val ownedPackages = HashSet<String>()
        val updates = ArrayList<AppUpdateItem>()

        for ((pkg, repoEntries) in grouped) {
            val pkgInfo = installedMap[pkg] ?: continue
            val trackedSource = InstallSourceTracker.getProvenance(context, pkg)?.sourceLabel.orEmpty()
            val installedFromFdroid = trackedSource.equals("F-Droid", true) ||
                trackedSource.equals("IzzyOnDroid", true) ||
                trackedSource.startsWith(SOURCE_PREFIX, true)
            val installedSigner = readInstalledSignerSha256(pm, pkg)
            val appInfoFlags = pkgInfo.applicationInfo?.flags ?: 0
            val isSystemOrUpdatedSystem = (appInfoFlags and
                (android.content.pm.ApplicationInfo.FLAG_SYSTEM or
                    android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
            val installerPkg = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    pm.getInstallSourceInfo(pkg).installingPackageName
                } else {
                    @Suppress("DEPRECATION")
                    pm.getInstallerPackageName(pkg)
                }
            }.getOrNull().orEmpty()
            val isPlayOrSystem = isSystemOrUpdatedSystem || installerPkg == "com.android.vending"

            // Reject any repo entry whose known signer hash disagrees with the installed APK.
            val signerCompatibleEntries = repoEntries.filter { entry ->
                if (installedSigner != null && entry.latestSignerSha256.isNotBlank()) {
                    entry.latestSignerSha256.equals(installedSigner, ignoreCase = true)
                } else {
                    true
                }
            }
            if (signerCompatibleEntries.isEmpty()) continue

            val matchingEntry = signerCompatibleEntries.firstOrNull { entry ->
                val certMatch = installedSigner != null &&
                    entry.latestSignerSha256.isNotBlank() &&
                    entry.latestSignerSha256.equals(installedSigner, ignoreCase = true)
                val repoMatch = trackedSource.equals("$SOURCE_PREFIX${entry.repoId}", true)
                certMatch || repoMatch
            } ?: if (installedFromFdroid && (!isPlayOrSystem || trackedSource.isNotBlank())) {
                signerCompatibleEntries.maxByOrNull { it.latestVersionCode }
            } else {
                null
            }

            if (matchingEntry == null) continue
            if (matchingEntry.latestSignerSha256.isBlank() && isPlayOrSystem && !installedFromFdroid) {
                continue
            }
            ownedPackages += pkg

            val installedVc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pkgInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                pkgInfo.versionCode.toLong()
            }
            val installedVn = pkgInfo.versionName.orEmpty().trim()
            val remoteVn = matchingEntry.latestVersionName.trim()
            if (matchingEntry.latestVersionCode <= installedVc) continue
            if (installedVn.isNotBlank() && remoteVn.isNotBlank() && installedVn.equals(remoteVn, ignoreCase = true)) {
                continue
            }

            val repoName = reposById[matchingEntry.repoId]?.name ?: "F-Droid"
            val appInfo = entityToAppInfo(matchingEntry, repoName)
            val localLabel = runCatching {
                pkgInfo.applicationInfo?.loadLabel(pm)?.toString()?.trim()
            }.getOrNull()?.takeIf { it.isNotBlank() }
            updates += AppUpdateItem(
                packageName = pkg,
                title = localLabel ?: matchingEntry.name,
                iconUrl = matchingEntry.iconUrl,
                installedVersionName = installedVn.ifBlank { installedVc.toString() },
                newVersionName = remoteVn.ifBlank { matchingEntry.latestVersionCode.toString() },
                whatsNew = matchingEntry.summary,
                sizeFormatted = if (matchingEntry.latestSizeBytes > 0L) {
                    InstalledAppsRepository.formatApkSize(matchingEntry.latestSizeBytes)
                } else {
                    ""
                },
                playApp = appInfo
            )
        }
        FdroidUpdateResult(updates, ownedPackages)
    }

    fun entityToAppInfo(entity: FdroidAppEntity, repoName: String): AppInfo {
        val screenshots = runCatching {
            val arr = JSONArray(entity.screenshotsJson)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    arr.optString(i).takeIf { it.isNotBlank() }?.let { add(it) }
                }
            }
        }.getOrDefault(emptyList())
        val firstCategory = entity.categories.split(',').firstOrNull()?.trim().orEmpty()
        val licenseSuffix = entity.license.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
        return AppInfo(
            packageName = entity.packageName,
            name = entity.name,
            developer = entity.developer.ifBlank { repoName },
            iconUrl = entity.iconUrl,
            screenshots = screenshots,
            summary = entity.summary.ifBlank { "$repoName$licenseSuffix" },
            description = entity.description.ifBlank { entity.summary },
            versionName = entity.latestVersionName,
            versionCode = entity.latestVersionCode,
            sizeBytes = entity.latestSizeBytes,
            category = firstCategory.ifBlank { "Open Source" },
            apkUrl = entity.latestApkUrl,
            apkName = "${entity.packageName}_${entity.latestVersionCode}.apk",
            source = "$SOURCE_PREFIX${entity.repoId}",
            updatedAt = entity.updatedAtMs,
            metadataSource = "$repoName$licenseSuffix"
        )
    }

    fun verifySha256(file: File, expectedHex: String): Boolean {
        val expected = expectedHex.trim().lowercase(Locale.ROOT)
        if (expected.isBlank()) return true
        return runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(32 * 1024)
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    digest.update(buf, 0, read)
                }
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            actual.equals(expected, ignoreCase = true)
        }.getOrDefault(false)
    }

    private fun readInstalledSignerSha256(pm: PackageManager, packageName: String): String? {
        return runCatching {
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                @Suppress("DEPRECATION")
                PackageManager.GET_SIGNATURES
            }
            @Suppress("DEPRECATION")
            val info: PackageInfo = pm.getPackageInfo(packageName, flags)
            val sigBytes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()
                    ?: info.signingInfo?.signingCertificateHistory?.firstOrNull()?.toByteArray()
            } else {
                @Suppress("DEPRECATION")
                info.signatures?.firstOrNull()?.toByteArray()
            } ?: return null
            MessageDigest.getInstance("SHA-256").digest(sigBytes).joinToString("") { "%02x".format(it) }
        }.getOrNull()
    }
}
