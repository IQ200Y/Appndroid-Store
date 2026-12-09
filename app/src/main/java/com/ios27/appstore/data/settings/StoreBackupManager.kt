package com.ios27.appstore.data.settings

import android.content.Context
import android.net.Uri
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.repos.FdroidRepositoryManager
import com.ios27.appstore.data.repos.GitHubReleasesRepository
import com.ios27.appstore.data.repository.UpdatesRepository
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

sealed interface BackupOperationResult {
    data class Success(val itemsCount: Int = 0) : BackupOperationResult
    data class Error(val reason: String) : BackupOperationResult
}

/**
 * Exports and restores non-sensitive store preferences, lists, F-Droid repo URLs,
 * and tracked GitHub repositories as versioned JSON via Android's Storage Access Framework.
 *
 * Security invariant: never exports Google credentials, auth tokens, cookies,
 * GitHub personal access tokens, or device identifiers.
 */
object StoreBackupManager {
    const val SCHEMA_VERSION = 1
    private const val MAX_IMPORT_BYTES = 2 * 1024 * 1024 // 2 MB defensive cap

    suspend fun exportToUri(context: Context, uri: Uri): BackupOperationResult = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        runCatching {
            SettingsRepository.init(appContext)
            IgnoredUpdatesManager.init(appContext)
            AppVisibilityManager.init(appContext)
            GitHubReleasesRepository.init(appContext)

            val settings = SettingsRepository.settings.value
            val ignored = IgnoredUpdatesManager.ignoredPackages.value.sorted()
            val visibility = AppVisibilityManager.state.value
            val fdroidRepos = FdroidRepositoryManager.getReposSync(appContext)
            val trackedGitHub = GitHubReleasesRepository.trackedApps.value

            val root = JSONObject().apply {
                put("schemaVersion", SCHEMA_VERSION)
                put("exportedAtMs", System.currentTimeMillis())
                put("ignoredUpdatePackages", JSONArray(ignored))
                put("hiddenPackages", JSONArray(visibility.hiddenPackages.sorted()))
                put("mutedPackages", JSONArray(visibility.mutedPackages.sorted()))
                put(
                    "fdroidRepos",
                    JSONArray().apply {
                        for (repo in fdroidRepos) {
                            put(
                                JSONObject().apply {
                                    put("url", repo.baseUrl)
                                    put("name", repo.name)
                                    put("fingerprint", repo.fingerprint)
                                    put("enabled", repo.enabled)
                                    put("isBuiltIn", repo.isBuiltIn)
                                }
                            )
                        }
                    }
                )
                put(
                    "trackedGitHubApps",
                    JSONArray().apply {
                        for (gh in trackedGitHub) {
                            put(
                                JSONObject().apply {
                                    put("repoSlug", gh.repoSlug)
                                    if (gh.packageName.isNotBlank()) put("packageName", gh.packageName)
                                }
                            )
                        }
                    }
                )
                put(
                    "preferences",
                    JSONObject().apply {
                        put("isDarkMode", settings.isDarkMode)
                        put("autoDeleteApksAfterInstall", settings.autoDeleteApksAfterInstall)
                        put("maxConcurrentDownloads", settings.maxConcurrentDownloads)
                        put("includeSideloadedUpdates", settings.includeSideloadedUpdates)
                        put("autoUpdateAppsEnabled", settings.autoUpdateAppsEnabled)
                        put("downloadSourceAutoMode", settings.downloadSourceAutoMode)
                        put("enabledDownloadSources", JSONArray(settings.enabledDownloadSources.map { it.name }))
                        put("downloadNetworkMode", settings.downloadNetworkMode.name)
                        put("storeRegionMode", settings.storeRegionMode.name)
                        put("currencyMode", settings.currencyMode.name)
                        put("customCurrencyCode", settings.customCurrencyCode)
                        put("showGoToPlayButton", settings.showGoToPlayButton)
                        put("showAppMirrorSelector", settings.showAppMirrorSelector)
                        put("showVersionsButton", settings.showVersionsButton)
                        put("buttonsAndPillsStyle", settings.liquidGlassConfig.buttonsAndPillsStyle.name)
                        put("popupsAndMenusStyle", settings.liquidGlassConfig.popupsAndMenusStyle.name)
                        put("controlsStyle", settings.liquidGlassConfig.controlsStyle.name)
                        put("cardsAndToolbarsStyle", settings.liquidGlassConfig.cardsAndToolbarsStyle.name)
                        put("navBarStyleMode", settings.navBarConfig.styleMode.name)
                    }
                )
            }

            val outputStream = appContext.contentResolver.openOutputStream(uri, "wt")
                ?: return@withContext BackupOperationResult.Error("Cannot open destination file")
            outputStream.bufferedWriter(Charsets.UTF_8).use { writer ->
                writer.write(root.toString(2))
            }
            val totalItems = ignored.size +
                visibility.hiddenPackages.size +
                visibility.mutedPackages.size +
                fdroidRepos.size +
                trackedGitHub.size
            BackupOperationResult.Success(totalItems)
        }.getOrElse { err ->
            if (err is CancellationException) throw err
            BackupOperationResult.Error(err.message ?: "Export failed")
        }
    }

    suspend fun importFromUri(context: Context, uri: Uri): BackupOperationResult = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        runCatching {
            val inputStream = appContext.contentResolver.openInputStream(uri)
                ?: return@withContext BackupOperationResult.Error("Cannot open backup file")
            val rawBytes = inputStream.use { stream ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var totalRead = 0
                while (true) {
                    val read = stream.read(buf)
                    if (read == -1) break
                    totalRead += read
                    if (totalRead > MAX_IMPORT_BYTES) {
                        return@withContext BackupOperationResult.Error("Backup file too large")
                    }
                    out.write(buf, 0, read)
                }
                out.toByteArray()
            }
            val text = rawBytes.toString(Charsets.UTF_8).trim()
            if (!text.startsWith("{")) {
                return@withContext BackupOperationResult.Error("Invalid JSON format")
            }
            val root = JSONObject(text)
            val version = root.optInt("schemaVersion", -1)
            if (version != SCHEMA_VERSION) {
                return@withContext BackupOperationResult.Error("Unsupported backup schema version: $version")
            }

            SettingsRepository.init(appContext)
            IgnoredUpdatesManager.init(appContext)
            AppVisibilityManager.init(appContext)
            GitHubReleasesRepository.init(appContext)
            FdroidRepositoryManager.ensureSeededSuspend(appContext)

            var restoredCount = 0

            // 1. Ignored Updates
            root.optJSONArray("ignoredUpdatePackages")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val pkg = arr.optString(i).trim()
                    if (pkg.isNotEmpty()) {
                        IgnoredUpdatesManager.ignore(appContext, pkg)
                        restoredCount++
                    }
                }
            }

            // 2. Hidden & Not Recommended lists
            root.optJSONArray("hiddenPackages")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val pkg = arr.optString(i).trim()
                    if (pkg.isNotEmpty()) {
                        AppVisibilityManager.hideApp(appContext, AppInfo(packageName = pkg, name = pkg))
                        restoredCount++
                    }
                }
            }
            root.optJSONArray("mutedPackages")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val pkg = arr.optString(i).trim()
                    if (pkg.isNotEmpty()) {
                        AppVisibilityManager.muteApp(appContext, AppInfo(packageName = pkg, name = pkg))
                        restoredCount++
                    }
                }
            }

            // 3. F-Droid repositories
            root.optJSONArray("fdroidRepos")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val url = obj.optString("url").trim()
                    val name = obj.optString("name").trim()
                    val fp = obj.optString("fingerprint").trim()
                    val enabled = obj.optBoolean("enabled", false)
                    val isBuiltIn = obj.optBoolean("isBuiltIn", false)
                    val norm = FdroidRepositoryManager.normalizeRepoUrl(url) ?: continue
                    if (isBuiltIn) {
                        FdroidRepositoryManager.toggleRepo(appContext, norm, enabled)
                    } else {
                        FdroidRepositoryManager.addCustomRepo(appContext, norm, name, fp, enabled = enabled)
                    }
                    restoredCount++
                }
            }

            // 4. Tracked GitHub apps (slugs only; never PAT)
            root.optJSONArray("trackedGitHubApps")?.let { arr ->
                val pairs = buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val slug = obj.optString("repoSlug").trim()
                        val pkg = obj.optString("packageName").trim()
                        if (slug.isNotEmpty()) add(slug to pkg)
                    }
                }
                if (pairs.isNotEmpty()) {
                    GitHubReleasesRepository.restoreTrackedSlugs(appContext, pairs)
                    restoredCount += pairs.size
                }
            }

            // 5. Non-sensitive preferences
            root.optJSONObject("preferences")?.let { prefs ->
                if (prefs.has("isDarkMode")) {
                    SettingsRepository.setDarkMode(appContext, prefs.optBoolean("isDarkMode"))
                }
                if (prefs.has("autoDeleteApksAfterInstall")) {
                    SettingsRepository.setAutoDeleteApksAfterInstall(
                        appContext,
                        prefs.optBoolean("autoDeleteApksAfterInstall", true)
                    )
                }
                if (prefs.has("maxConcurrentDownloads")) {
                    SettingsRepository.setMaxConcurrentDownloads(
                        appContext,
                        prefs.optInt("maxConcurrentDownloads", 3)
                    )
                }
                if (prefs.has("includeSideloadedUpdates")) {
                    SettingsRepository.setIncludeSideloadedUpdates(
                        appContext,
                        prefs.optBoolean("includeSideloadedUpdates", false)
                    )
                }
                if (prefs.has("autoUpdateAppsEnabled")) {
                    SettingsRepository.setAutoUpdateAppsEnabled(
                        appContext,
                        prefs.optBoolean("autoUpdateAppsEnabled", false)
                    )
                }
                if (prefs.has("downloadSourceAutoMode")) {
                    SettingsRepository.setDownloadSourceAutoMode(
                        appContext,
                        prefs.optBoolean("downloadSourceAutoMode", true)
                    )
                }
                prefs.optJSONArray("enabledDownloadSources")?.let { arr ->
                    val parsedSources = buildSet {
                        for (i in 0 until arr.length()) {
                            val name = arr.optString(i).trim()
                            DownloadSourceId.entries.firstOrNull { it.name == name }?.let { add(it) }
                        }
                    }
                    if (parsedSources.isNotEmpty()) {
                        SettingsRepository.setEnabledDownloadSources(appContext, parsedSources)
                    }
                }
                if (prefs.has("downloadNetworkMode")) {
                    DownloadNetworkMode.entries
                        .firstOrNull { it.name == prefs.optString("downloadNetworkMode") }
                        ?.let { SettingsRepository.setDownloadNetworkMode(appContext, it) }
                }
                if (prefs.has("storeRegionMode")) {
                    StoreRegionMode.entries
                        .firstOrNull { it.name == prefs.optString("storeRegionMode") }
                        ?.let { SettingsRepository.setStoreRegionMode(appContext, it) }
                }
                if (prefs.has("currencyMode")) {
                    StoreCurrencyMode.entries
                        .firstOrNull { it.name == prefs.optString("currencyMode") }
                        ?.let { SettingsRepository.setCurrencyMode(appContext, it) }
                }
                val customCurrency = prefs.optString("customCurrencyCode").trim()
                if (customCurrency.isNotEmpty()) {
                    SettingsRepository.setCustomCurrencyCode(appContext, customCurrency)
                }
                if (prefs.has("showGoToPlayButton")) {
                    SettingsRepository.setShowGoToPlayButton(
                        appContext,
                        prefs.optBoolean("showGoToPlayButton", true)
                    )
                }
                if (prefs.has("showAppMirrorSelector")) {
                    SettingsRepository.setShowAppMirrorSelector(
                        appContext,
                        prefs.optBoolean("showAppMirrorSelector", true)
                    )
                }
                if (prefs.has("showVersionsButton")) {
                    SettingsRepository.setShowVersionsButton(
                        appContext,
                        prefs.optBoolean("showVersionsButton", true)
                    )
                }
                val curGlass = SettingsRepository.settings.value.liquidGlassConfig
                val nextButtons = GlassSurfaceStyle.entries
                    .firstOrNull { it.name == prefs.optString("buttonsAndPillsStyle") }
                    ?: curGlass.buttonsAndPillsStyle
                val nextPopups = GlassSurfaceStyle.entries
                    .firstOrNull { it.name == prefs.optString("popupsAndMenusStyle") }
                    ?: curGlass.popupsAndMenusStyle
                val nextControls = GlassSurfaceStyle.entries
                    .firstOrNull { it.name == prefs.optString("controlsStyle") }
                    ?: curGlass.controlsStyle
                val nextCards = GlassSurfaceStyle.entries
                    .firstOrNull { it.name == prefs.optString("cardsAndToolbarsStyle") }
                    ?: curGlass.cardsAndToolbarsStyle
                SettingsRepository.updateLiquidGlassConfig(appContext) {
                    it.copy(
                        buttonsAndPillsStyle = nextButtons,
                        popupsAndMenusStyle = nextPopups,
                        controlsStyle = nextControls,
                        cardsAndToolbarsStyle = nextCards
                    )
                }
                NavBarGlassStyle.entries
                    .firstOrNull { it.name == prefs.optString("navBarStyleMode") }
                    ?.let { style ->
                        SettingsRepository.updateNavBarConfig(appContext) { it.copy(styleMode = style) }
                    }
            }

            UpdatesRepository.reapplyFilters(appContext)
            BackupOperationResult.Success(restoredCount)
        }.getOrElse { err ->
            if (err is CancellationException) throw err
            BackupOperationResult.Error(err.message ?: "Import failed")
        }
    }
}
