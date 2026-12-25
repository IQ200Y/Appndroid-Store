package com.ios27.appstore.data.repos

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.network.NetworkMonitor
import com.ios27.appstore.data.remote.NetworkModule
import com.ios27.appstore.data.repository.AppUpdateItem
import com.ios27.appstore.data.repository.InstalledAppItem
import com.ios27.appstore.data.repository.InstalledAppsRepository
import com.ios27.appstore.installer.root.InstallSourceTracker
import java.io.File
import java.net.URI
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

@Immutable
data class GitHubApkAsset(
    val name: String,
    val downloadUrl: String,
    val sizeBytes: Long = 0L,
    val abiHint: String = "universal"
)

@Immutable
data class GitHubReleaseRecord(
    val tagName: String,
    val versionName: String,
    val releaseName: String,
    val body: String,
    val publishedAt: String,
    val assets: List<GitHubApkAsset>
)

@Immutable
data class TrackedGitHubApp(
    val repoSlug: String,
    val packageName: String = "",
    val displayName: String = "",
    val iconUrl: String = "",
    val latestTag: String = "",
    val latestVersionName: String = "",
    val releaseNotes: String = "",
    val publishedAt: String = "",
    val assets: List<GitHubApkAsset> = emptyList(),
    val lastCheckedAtMs: Long = 0L,
    val lastError: String? = null
)

data class GitHubUpdateResult(
    val updates: List<AppUpdateItem>,
    val githubOwnedPackages: Set<String>
)

enum class GitHubFetchError {
    OFFLINE,
    RATE_LIMITED,
    NOT_FOUND,
    NO_APK_ASSETS,
    NETWORK_ERROR
}

sealed interface GitHubFetchResult {
    data class Success(val app: TrackedGitHubApp) : GitHubFetchResult
    data class Error(val kind: GitHubFetchError, val detail: String = "") : GitHubFetchResult
}

/**
 * Tracks public GitHub repositories for APK releases, performs ABI-aware asset
 * selection, stores optional Personal Access Tokens in encrypted preferences
 * (never exported in backups), and provides source-isolated update checks.
 */
object GitHubReleasesRepository {
    private const val TAG = "GitHubReleasesRepo"
    private const val PREFS_NAME = "github_tracked_repos_v1"
    private const val KEY_TRACKED_JSON = "tracked_apps_json"
    private const val SECURE_PREFS_NAME = "github_pat_secure_v1"
    private const val KEY_GITHUB_PAT = "github_personal_access_token"
    private const val USER_AGENT = "Appndroid-Store"
    const val SOURCE_PREFIX = "github_release:"

    private val SLUG_REGEX = Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")
    private val lock = Any()

    @Volatile
    private var initialized = false

    private val _trackedApps = MutableStateFlow<List<TrackedGitHubApp>>(emptyList())
    val trackedApps: StateFlow<List<TrackedGitHubApp>> = _trackedApps.asStateFlow()

    private val _hasPersonalAccessToken = MutableStateFlow(false)
    val hasPersonalAccessToken: StateFlow<Boolean> = _hasPersonalAccessToken.asStateFlow()

    fun init(context: Context) {
        if (initialized) return
        val appContext = context.applicationContext
        synchronized(lock) {
            if (initialized) return
            val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            _trackedApps.value = decodeTrackedList(prefs.getString(KEY_TRACKED_JSON, null))
            _hasPersonalAccessToken.value = !getPersonalAccessToken(appContext).isNullOrBlank()
            initialized = true
        }
    }

    fun parseRepoSlug(input: String): String? {
        val trimmed = input.trim()
        if (trimmed.isBlank()) return null
        val candidate = if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
            val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
            val host = uri.host?.lowercase(Locale.ROOT).orEmpty()
            if (host != "github.com" && host != "www.github.com") return null
            val segments = uri.path.orEmpty().split('/').filter { it.isNotBlank() }
            if (segments.size < 2) return null
            "${segments[0]}/${segments[1].removeSuffix(".git")}"
        } else {
            trimmed.removePrefix("github.com/").removePrefix("www.github.com/").removeSuffix(".git").trim('/')
        }
        return candidate.takeIf { SLUG_REGEX.matches(it) }
    }

    fun setPersonalAccessToken(context: Context, token: String?) {
        val appContext = context.applicationContext
        val clean = token?.trim().orEmpty()
        val securePrefs = openSecurePrefs(appContext)
        securePrefs.edit().apply {
            if (clean.isBlank()) remove(KEY_GITHUB_PAT) else putString(KEY_GITHUB_PAT, clean)
        }.apply()
        _hasPersonalAccessToken.value = clean.isNotBlank()
    }

    fun getPersonalAccessToken(context: Context): String? {
        val appContext = context.applicationContext
        return runCatching {
            openSecurePrefs(appContext).getString(KEY_GITHUB_PAT, null)?.trim()?.takeIf { it.isNotEmpty() }
        }.getOrNull()
    }

    private fun openSecurePrefs(context: Context): SharedPreferences {
        return runCatching {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                SECURE_PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }.getOrElse {
            context.getSharedPreferences(SECURE_PREFS_NAME, Context.MODE_PRIVATE)
        }
    }

    suspend fun addAndRefreshRepo(
        context: Context,
        rawInput: String,
        linkedPackageName: String = ""
    ): GitHubFetchResult = withContext(Dispatchers.IO) {
        init(context)
        val slug = parseRepoSlug(rawInput)
            ?: return@withContext GitHubFetchResult.Error(GitHubFetchError.NOT_FOUND, "Invalid repo")
        refreshRepo(context, slug, linkedPackageName = linkedPackageName)
    }

    fun removeRepo(context: Context, repoSlug: String) {
        init(context)
        synchronized(lock) {
            val next = _trackedApps.value.filterNot { it.repoSlug.equals(repoSlug, ignoreCase = true) }
            persistLocked(context, next)
        }
    }

    fun linkPackageName(context: Context, repoSlug: String, packageName: String) {
        if (packageName.isBlank()) return
        init(context)
        synchronized(lock) {
            val next = _trackedApps.value.map { item ->
                if (item.repoSlug.equals(repoSlug, ignoreCase = true)) {
                    item.copy(packageName = packageName.trim())
                } else {
                    item
                }
            }
            persistLocked(context, next)
        }
    }

    fun restoreTrackedSlugs(context: Context, entries: List<Pair<String, String>>) {
        init(context)
        synchronized(lock) {
            val existingBySlug = _trackedApps.value.associateBy { it.repoSlug.lowercase(Locale.ROOT) }.toMutableMap()
            for ((rawSlug, pkg) in entries) {
                val slug = parseRepoSlug(rawSlug) ?: continue
                val key = slug.lowercase(Locale.ROOT)
                val cur = existingBySlug[key]
                existingBySlug[key] = cur?.copy(
                    packageName = pkg.ifBlank { cur.packageName }
                ) ?: TrackedGitHubApp(
                    repoSlug = slug,
                    packageName = pkg.trim(),
                    displayName = slug.substringAfter('/')
                )
            }
            persistLocked(context, existingBySlug.values.sortedBy { it.displayName.lowercase(Locale.ROOT) })
        }
    }

    suspend fun refreshRepo(
        context: Context,
        repoSlug: String,
        linkedPackageName: String = ""
    ): GitHubFetchResult = withContext(Dispatchers.IO) {
        init(context)
        if (!NetworkMonitor.isOnline.value) {
            return@withContext GitHubFetchResult.Error(GitHubFetchError.OFFLINE)
        }
        val slug = parseRepoSlug(repoSlug)
            ?: return@withContext GitHubFetchResult.Error(GitHubFetchError.NOT_FOUND)
        val url = "https://api.github.com/repos/$slug/releases/latest"
        val reqBuilder = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", USER_AGENT)
        getPersonalAccessToken(context)?.let { pat ->
            reqBuilder.header("Authorization", "Bearer $pat")
        }

        try {
            NetworkModule.baseOkHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (resp.code == 403 || resp.code == 429) {
                    return@withContext GitHubFetchResult.Error(
                        GitHubFetchError.RATE_LIMITED,
                        "HTTP ${resp.code}"
                    )
                }
                if (resp.code == 404) {
                    return@withContext GitHubFetchResult.Error(GitHubFetchError.NOT_FOUND)
                }
                if (!resp.isSuccessful) {
                    return@withContext GitHubFetchResult.Error(
                        GitHubFetchError.NETWORK_ERROR,
                        "HTTP ${resp.code}"
                    )
                }
                val bodyStr = resp.body.string()
                val json = JSONObject(bodyStr)
                if (json.optBoolean("draft", false) || json.optBoolean("prerelease", false)) {
                    return@withContext GitHubFetchResult.Error(GitHubFetchError.NO_APK_ASSETS)
                }
                val release = parseReleaseObject(json)
                if (release.assets.isEmpty()) {
                    return@withContext GitHubFetchResult.Error(GitHubFetchError.NO_APK_ASSETS)
                }

                val existing = _trackedApps.value.firstOrNull { it.repoSlug.equals(slug, ignoreCase = true) }
                val resolvedPkg = linkedPackageName.ifBlank { existing?.packageName.orEmpty() }
                val resolvedIconUrl = existing?.iconUrl?.trim()?.takeIf { it.isNotBlank() }
                    ?: resolveRepoAppIconUrl(context, slug, resolvedPkg)
                val updated = TrackedGitHubApp(
                    repoSlug = slug,
                    packageName = resolvedPkg,
                    displayName = existing?.displayName?.ifBlank { null }
                        ?: slug.substringAfter('/'),
                    iconUrl = resolvedIconUrl,
                    latestTag = release.tagName,
                    latestVersionName = release.versionName,
                    releaseNotes = release.body.take(1600),
                    publishedAt = release.publishedAt,
                    assets = release.assets,
                    lastCheckedAtMs = System.currentTimeMillis(),
                    lastError = null
                )
                synchronized(lock) {
                    val next = _trackedApps.value
                        .filterNot { it.repoSlug.equals(slug, ignoreCase = true) } + updated
                    persistLocked(context, next.sortedBy { it.displayName.lowercase(Locale.ROOT) })
                }
                return@withContext GitHubFetchResult.Success(updated)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "refreshRepo failed for $slug: ${t.message}")
            return@withContext GitHubFetchResult.Error(
                GitHubFetchError.NETWORK_ERROR,
                t.message.orEmpty()
            )
        }
    }

    suspend fun fetchReleaseHistory(
        context: Context,
        repoSlug: String,
        limit: Int = 10
    ): List<GitHubReleaseRecord> = withContext(Dispatchers.IO) {
        if (!NetworkMonitor.isOnline.value) return@withContext emptyList()
        val slug = parseRepoSlug(repoSlug) ?: return@withContext emptyList()
        val url = "https://api.github.com/repos/$slug/releases?per_page=$limit"
        val reqBuilder = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", USER_AGENT)
        getPersonalAccessToken(context)?.let { pat ->
            reqBuilder.header("Authorization", "Bearer $pat")
        }
        runCatching {
            NetworkModule.baseOkHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val arr = JSONArray(resp.body.string())
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        if (obj.optBoolean("draft", false)) continue
                        val rec = parseReleaseObject(obj)
                        if (rec.assets.isNotEmpty()) add(rec)
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    fun findTrackedByPackage(packageName: String): TrackedGitHubApp? =
        _trackedApps.value.firstOrNull {
            it.packageName.isNotBlank() && it.packageName.equals(packageName, ignoreCase = true)
        }

    fun selectBestApkAsset(
        assets: List<GitHubApkAsset>,
        supportedAbis: Array<String> = Build.SUPPORTED_ABIS ?: emptyArray()
    ): GitHubApkAsset? {
        if (assets.isEmpty()) return null
        if (assets.size == 1) return assets.first()
        val primary = supportedAbis.firstOrNull()?.lowercase(Locale.ROOT).orEmpty()
        val supportedLower = supportedAbis.map { it.lowercase(Locale.ROOT) }

        fun score(asset: GitHubApkAsset): Int {
            val lower = asset.name.lowercase(Locale.ROOT)
            val abi = asset.abiHint.lowercase(Locale.ROOT)
            return when {
                primary.isNotBlank() && (abi == primary || lower.contains(primary)) -> 100
                abi == "universal" || lower.contains("universal") || lower.contains("all") -> 85
                abi in supportedLower -> 70
                abi == "unknown" -> 60
                else -> 10
            }
        }
        return assets.maxByOrNull { score(it) }
    }

    suspend fun checkUpdatesForInstalledApps(context: Context): GitHubUpdateResult = withContext(Dispatchers.IO) {
        init(context)
        val tracked = _trackedApps.value
        if (tracked.isEmpty()) return@withContext GitHubUpdateResult(emptyList(), emptySet())

        val pm = context.packageManager
        val ownedPackages = HashSet<String>()
        val updates = ArrayList<AppUpdateItem>()

        for (item in tracked) {
            val refreshed = if (NetworkMonitor.isOnline.value &&
                System.currentTimeMillis() - item.lastCheckedAtMs > 15L * 60_000L
            ) {
                (refreshRepo(context, item.repoSlug, item.packageName) as? GitHubFetchResult.Success)?.app ?: item
            } else {
                item
            }
            val pkg = refreshed.packageName.trim()
            if (pkg.isBlank()) continue

            val pkgInfo = runCatching { pm.getPackageInfo(pkg, 0) }.getOrNull() ?: continue
            ownedPackages += pkg

            val installedVersion = pkgInfo.versionName.orEmpty().trim()
            val remoteVersion = refreshed.latestVersionName.trim()
            if (remoteVersion.isBlank()) continue
            if (compareSemVer(remoteVersion, installedVersion) <= 0) continue

            val bestAsset = selectBestApkAsset(refreshed.assets) ?: continue
            val appInfo = buildAppInfoForAsset(refreshed, bestAsset)
            updates += AppUpdateItem(
                packageName = pkg,
                title = refreshed.displayName.ifBlank { refreshed.repoSlug.substringAfter('/') },
                iconUrl = refreshed.iconUrl.ifBlank { null },
                installedVersionName = installedVersion.ifBlank { "?" },
                newVersionName = remoteVersion,
                whatsNew = refreshed.releaseNotes,
                sizeFormatted = if (bestAsset.sizeBytes > 0L) {
                    InstalledAppsRepository.formatApkSize(bestAsset.sizeBytes)
                } else {
                    ""
                },
                playApp = appInfo
            )
        }
        GitHubUpdateResult(updates, ownedPackages)
    }

    fun buildAppInfoForAsset(item: TrackedGitHubApp, asset: GitHubApkAsset): AppInfo {
        val pkg = item.packageName.ifBlank {
            "github.${item.repoSlug.replace('/', '.').lowercase(Locale.ROOT)}"
        }
        return AppInfo(
            packageName = pkg,
            name = item.displayName.ifBlank { item.repoSlug.substringAfter('/') },
            developer = item.repoSlug.substringBefore('/'),
            iconUrl = item.iconUrl.ifBlank { null },
            summary = "GitHub · ${item.repoSlug}",
            description = item.releaseNotes,
            changelog = item.releaseNotes,
            versionName = item.latestVersionName,
            sizeBytes = asset.sizeBytes,
            apkUrl = asset.downloadUrl,
            apkName = asset.name,
            source = "$SOURCE_PREFIX${item.repoSlug}",
            metadataSource = "GitHub Releases"
        )
    }

    /**
     * Resolves an installed app entry for a tracked GitHub repo, checking linked packageName first
     * (including via PackageManager for the store's own package) and falling back to strict
     * normalized-name matching so already-installed apps show their real icon and Installed status.
     */
    fun resolveInstalledPackageForTrackedRepo(
        context: Context,
        ghApp: TrackedGitHubApp,
        installedApps: List<InstalledAppItem>
    ): InstalledAppItem? {
        val pm = context.packageManager
        val pkg = ghApp.packageName.trim()
        if (pkg.isNotEmpty()) {
            installedApps.firstOrNull { it.packageName.equals(pkg, ignoreCase = true) }?.let { return it }
            buildInstalledItemFromPackageManager(pm, pkg)?.let { return it }
        }

        val targetNames = buildSet {
            normalizeAppMatchName(ghApp.displayName).takeIf { it.length >= 3 }?.let { add(it) }
            normalizeAppMatchName(ghApp.repoSlug.substringAfter('/')).takeIf { it.length >= 3 }?.let { add(it) }
        }
        if (targetNames.isEmpty()) return null

        installedApps.firstOrNull { normalizeAppMatchName(it.appName) in targetNames }?.let { return it }

        val selfLabel = runCatching {
            context.applicationInfo.loadLabel(pm)?.toString().orEmpty()
        }.getOrDefault("")
        if (normalizeAppMatchName(selfLabel) in targetNames) {
            buildInstalledItemFromPackageManager(pm, context.packageName)?.let { return it }
        }
        return null
    }

    private fun buildInstalledItemFromPackageManager(
        pm: android.content.pm.PackageManager,
        packageName: String
    ): InstalledAppItem? = runCatching {
        val pkgInfo = pm.getPackageInfo(packageName, 0)
        val appInfo = pkgInfo.applicationInfo ?: return@runCatching null
        val label = appInfo.loadLabel(pm)?.toString()?.trim().orEmpty().ifBlank { packageName }
        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkgInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            pkgInfo.versionCode.toLong()
        }
        val sizeBytes = appInfo.publicSourceDir?.let { path ->
            runCatching { File(path).length().coerceAtLeast(0L) }.getOrDefault(0L)
        } ?: 0L
        InstalledAppItem(
            packageName = packageName,
            appName = label,
            versionName = pkgInfo.versionName.orEmpty(),
            versionCode = versionCode,
            apkSizeBytes = sizeBytes,
            sizeFormatted = if (sizeBytes > 0L) InstalledAppsRepository.formatApkSize(sizeBytes) else "",
            installedTimeMillis = pkgInfo.lastUpdateTime,
            isGame = false
        )
    }.getOrNull()

    private fun normalizeAppMatchName(raw: String): String =
        raw.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }

    private suspend fun resolveRepoAppIconUrl(
        context: Context,
        slug: String,
        linkedPkg: String
    ): String {
        return withTimeoutOrNull(2_500L) {
            if (linkedPkg.isNotBlank()) {
                val fdroidIcon = runCatching {
                    FdroidRepositoryManager.findPreferredApp(context, linkedPkg)?.first?.iconUrl?.trim()
                }.getOrNull()
                if (!fdroidIcon.isNullOrBlank()) return@withTimeoutOrNull fdroidIcon
            }
            val candidatePaths = listOf(
                "fastlane/metadata/android/en-US/images/icon.png",
                "metadata/en-US/images/icon.png",
                "app/src/main/ic_launcher-playstore.png",
                "app/src/main/res/mipmap-xxxhdpi/ic_launcher.png",
                "app/src/main/res/mipmap-xxxhdpi/ic_launcher_round.png"
            )
            for (branch in listOf("main", "master")) {
                for (path in candidatePaths) {
                    val candidateUrl = "https://raw.githubusercontent.com/$slug/$branch/$path"
                    val isValidImage = runCatching {
                        val req = Request.Builder()
                            .url(candidateUrl)
                            .head()
                            .header("User-Agent", USER_AGENT)
                            .build()
                        NetworkModule.baseOkHttpClient.newCall(req).execute().use { resp ->
                            val ct = resp.header("Content-Type").orEmpty()
                            resp.code == 200 && ct.startsWith("image/", ignoreCase = true)
                        }
                    }.getOrDefault(false)
                    if (isValidImage) return@withTimeoutOrNull candidateUrl
                }
            }
            ""
        }.orEmpty()
    }

    /** Normalized Semantic Versioning comparator (handles leading `v`, pre-release suffixes, numeric segments). */
    fun compareSemVer(remote: String, installed: String): Int {
        val r = normalizeSemVer(remote)
        val l = normalizeSemVer(installed)
        if (r.isEmpty() || l.isEmpty()) return 0
        val maxLen = maxOf(r.size, l.size)
        for (i in 0 until maxLen) {
            val rv = r.getOrElse(i) { 0L }
            val lv = l.getOrElse(i) { 0L }
            if (rv != lv) return rv.compareTo(lv)
        }
        return 0
    }

    private fun normalizeSemVer(raw: String): List<Long> {
        val cleaned = raw.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('-')
            .substringBefore('+')
            .trim()
        return Regex("\\d+").findAll(cleaned).mapNotNull { it.value.toLongOrNull() }.toList()
    }

    private fun parseReleaseObject(json: JSONObject): GitHubReleaseRecord {
        val tag = json.optString("tag_name").trim()
        val versionName = tag.removePrefix("v").removePrefix("V").ifBlank { tag }
        val name = json.optString("name").trim().ifBlank { tag }
        val body = json.optString("body").trim()
        val publishedAt = json.optString("published_at").trim()
        val assetsArr = json.optJSONArray("assets")
        val apkAssets = buildList {
            if (assetsArr != null) {
                for (i in 0 until assetsArr.length()) {
                    val obj = assetsArr.optJSONObject(i) ?: continue
                    val assetName = obj.optString("name").trim()
                    val dlUrl = obj.optString("browser_download_url").trim()
                    if (!assetName.endsWith(".apk", ignoreCase = true) || dlUrl.isBlank()) continue
                    add(
                        GitHubApkAsset(
                            name = assetName,
                            downloadUrl = dlUrl,
                            sizeBytes = obj.optLong("size", 0L),
                            abiHint = detectAbiHint(assetName)
                        )
                    )
                }
            }
        }
        return GitHubReleaseRecord(
            tagName = tag,
            versionName = versionName,
            releaseName = name,
            body = body,
            publishedAt = publishedAt,
            assets = apkAssets
        )
    }

    private fun detectAbiHint(fileName: String): String {
        val lower = fileName.lowercase(Locale.ROOT)
        return when {
            lower.contains("arm64-v8a") || lower.contains("arm64") || lower.contains("aarch64") -> "arm64-v8a"
            lower.contains("armeabi-v7a") || lower.contains("armeabi") || lower.contains("armv7") -> "armeabi-v7a"
            lower.contains("x86_64") || lower.contains("x64") -> "x86_64"
            lower.contains("x86") -> "x86"
            lower.contains("universal") || lower.contains("all") -> "universal"
            else -> "unknown"
        }
    }

    private fun persistLocked(context: Context, list: List<TrackedGitHubApp>) {
        _trackedApps.value = list
        val arr = JSONArray()
        for (item in list) {
            val assetsArr = JSONArray()
            for (a in item.assets) {
                assetsArr.put(
                    JSONObject().apply {
                        put("n", a.name)
                        put("u", a.downloadUrl)
                        put("s", a.sizeBytes)
                        put("abi", a.abiHint)
                    }
                )
            }
            arr.put(
                JSONObject().apply {
                    put("slug", item.repoSlug)
                    put("pkg", item.packageName)
                    put("dn", item.displayName)
                    put("icon", item.iconUrl)
                    put("tag", item.latestTag)
                    put("vn", item.latestVersionName)
                    put("notes", item.releaseNotes)
                    put("pub", item.publishedAt)
                    put("ts", item.lastCheckedAtMs)
                    put("assets", assetsArr)
                }
            )
        }
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_TRACKED_JSON, arr.toString())
            .apply()
    }

    private fun decodeTrackedList(raw: String?): List<TrackedGitHubApp> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val slug = obj.optString("slug").trim()
                    if (slug.isBlank()) continue
                    val assetsArr = obj.optJSONArray("assets")
                    val assets = buildList {
                        if (assetsArr != null) {
                            for (j in 0 until assetsArr.length()) {
                                val a = assetsArr.optJSONObject(j) ?: continue
                                val u = a.optString("u").trim()
                                if (u.isBlank()) continue
                                add(
                                    GitHubApkAsset(
                                        name = a.optString("n"),
                                        downloadUrl = u,
                                        sizeBytes = a.optLong("s"),
                                        abiHint = a.optString("abi", "unknown")
                                    )
                                )
                            }
                        }
                    }
                    add(
                        TrackedGitHubApp(
                            repoSlug = slug,
                            packageName = obj.optString("pkg"),
                            displayName = obj.optString("dn"),
                            iconUrl = obj.optString("icon"),
                            latestTag = obj.optString("tag"),
                            latestVersionName = obj.optString("vn"),
                            releaseNotes = obj.optString("notes"),
                            publishedAt = obj.optString("pub"),
                            assets = assets,
                            lastCheckedAtMs = obj.optLong("ts")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}
