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
            val skipped = IgnoredUpdatesManager.skippedEntries.value
            val visibility = AppVisibilityManager.state.value
            val fdroidRepos = FdroidRepositoryManager.getReposSync(appContext)
            val trackedGitHub = GitHubReleasesRepository.trackedApps.value

            val root = JSONObject().apply {
                put("schemaVersion", SCHEMA_VERSION)
                put("exportedAtMs", System.currentTimeMillis())
                put("ignoredUpdatePackages", JSONArray(ignored))
                put(
                    "skippedUpdateVersions",
                    JSONArray().apply {
                        for (entry in skipped) {
                            put(
                                JSONObject().apply {
                                    put("packageName", entry.packageName)
                                    put("skippedVersionCode", entry.skippedVersionCode)
                                    put("skippedVersionName", entry.skippedVersionName)
                                    put("title", entry.title)
                                    if (!entry.iconUrl.isNullOrBlank()) put("iconUrl", entry.iconUrl)
                                }
                            )
                        }
                    }
                )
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
                        put("autoUpdateScope", settings.autoUpdateScope.name)
                        put(
                            "autoUpdateSelectedPackages",
                            JSONArray(settings.autoUpdateSelectedPackages.sorted())
                        )
                        put("downloadSourceAutoMode", settings.downloadSourceAutoMode)
                        put("enabledDownloadSources", JSONArray(settings.enabledDownloadSources.map { it.name }))
                        put("downloadNetworkMode", settings.downloadNetworkMode.name)
                        put("storeRegionMode", settings.storeRegionMode.name)
                        put("currencyMode", settings.currencyMode.name)
                        put("customCurrencyCode", settings.customCurrencyCode)
                        put("showGoToPlayButton", settings.showGoToPlayButton)
                        put("externalStoreTarget", settings.externalStoreTarget.storageKey)
                        put("showAppMirrorSelector", settings.showAppMirrorSelector)
                        put("showVersionsButton", settings.showVersionsButton)
                        put("mergeUpdatesWithInstalled", settings.mergeUpdatesWithInstalled)
                        put("moveInstalledAppsToSettings", settings.moveInstalledAppsToSettings)
                        put("autoFocusSearchOnTabTap", settings.autoFocusSearchOnTabTap)
                        put("showAppPageBanners", settings.showAppPageBanners)
                        put("showDownloadTimeRemaining", settings.showDownloadTimeRemaining)
                        put("advancedGlassCustomization", settings.advancedGlassCustomization)
                        put("buttonsAndPillsStyle", settings.liquidGlassConfig.buttonsAndPillsStyle.name)
                        put("popupsAndMenusStyle", settings.liquidGlassConfig.popupsAndMenusStyle.name)
                        put("controlsStyle", settings.liquidGlassConfig.controlsStyle.name)
                        put("cardsAndToolbarsStyle", settings.liquidGlassConfig.cardsAndToolbarsStyle.name)
                        put("applyBarTuningToAll", settings.liquidGlassConfig.applyBarTuningToAll)
                        settings.liquidGlassConfig.customButtonsTuning?.let {
                            put("customButtonsTuning", opticalTuningToJsonObject(it))
                        }
                        settings.liquidGlassConfig.customPopupsTuning?.let {
                            put("customPopupsTuning", opticalTuningToJsonObject(it))
                        }
                        settings.liquidGlassConfig.customControlsTuning?.let {
                            put("customControlsTuning", opticalTuningToJsonObject(it))
                        }
                        settings.liquidGlassConfig.customCardsTuning?.let {
                            put("customCardsTuning", opticalTuningToJsonObject(it))
                        }
                        put("navBarStyleMode", settings.navBarConfig.styleMode.name)
                        put("navBarPosition", settings.navBarConfig.barPosition.name)
                        put("sideNavBarEdge", settings.sideNavBarEdge.name)
                        put("sideNavBarVerticalBias", settings.sideNavBarVerticalBias.toDouble())
                    }
                )
            }

            val outputStream = appContext.contentResolver.openOutputStream(uri, "wt")
                ?: return@withContext BackupOperationResult.Error("Cannot open destination file")
            outputStream.bufferedWriter(Charsets.UTF_8).use { writer ->
                writer.write(root.toString(2))
            }
            val totalItems = ignored.size +
                skipped.size +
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

            // 1. Ignored Updates & Skipped Update Versions
            root.optJSONArray("ignoredUpdatePackages")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val pkg = arr.optString(i).trim()
                    if (pkg.isNotEmpty()) {
                        IgnoredUpdatesManager.ignore(appContext, pkg)
                        restoredCount++
                    }
                }
            }
            root.optJSONArray("skippedUpdateVersions")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val pkg = obj.optString("packageName").trim()
                    if (pkg.isEmpty()) continue
                    val verCode = obj.optLong("skippedVersionCode", 0L)
                    val verName = obj.optString("skippedVersionName").trim()
                    if (verCode <= 0L && verName.isEmpty()) continue
                    val title = obj.optString("title").trim().ifBlank { pkg }
                    val iconUrl = obj.optString("iconUrl").trim().takeIf { it.isNotEmpty() }
                    IgnoredUpdatesManager.skipVersion(
                        context = appContext,
                        packageName = pkg,
                        versionCode = verCode,
                        versionName = verName,
                        title = title,
                        iconUrl = iconUrl
                    )
                    restoredCount++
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
                if (prefs.has("autoUpdateScope")) {
                    AutoUpdateScope.entries
                        .firstOrNull { it.name == prefs.optString("autoUpdateScope") }
                        ?.let { SettingsRepository.setAutoUpdateScope(appContext, it) }
                }
                prefs.optJSONArray("autoUpdateSelectedPackages")?.let { arr ->
                    val parsedPackages = buildSet {
                        for (i in 0 until arr.length()) {
                            val pkg = arr.optString(i).trim()
                            if (pkg.isNotEmpty()) add(pkg)
                        }
                    }
                    SettingsRepository.setAutoUpdateSelectedPackages(appContext, parsedPackages)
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
                if (prefs.has("externalStoreTarget")) {
                    SettingsRepository.setExternalStoreTarget(
                        appContext,
                        ExternalStoreTarget.fromStorageKey(prefs.optString("externalStoreTarget"))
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
                if (prefs.has("mergeUpdatesWithInstalled")) {
                    SettingsRepository.setMergeUpdatesWithInstalled(
                        appContext,
                        prefs.optBoolean("mergeUpdatesWithInstalled", false)
                    )
                }
                if (prefs.has("moveInstalledAppsToSettings")) {
                    SettingsRepository.setMoveInstalledAppsToSettings(
                        appContext,
                        prefs.optBoolean("moveInstalledAppsToSettings", false)
                    )
                }
                if (prefs.has("autoFocusSearchOnTabTap")) {
                    SettingsRepository.setAutoFocusSearchOnTabTap(
                        appContext,
                        prefs.optBoolean("autoFocusSearchOnTabTap", true)
                    )
                }
                if (prefs.has("showAppPageBanners")) {
                    SettingsRepository.setShowAppPageBanners(
                        appContext,
                        prefs.optBoolean("showAppPageBanners", true)
                    )
                }
                if (prefs.has("showDownloadTimeRemaining")) {
                    SettingsRepository.setShowDownloadTimeRemaining(
                        appContext,
                        prefs.optBoolean("showDownloadTimeRemaining", false)
                    )
                }
                if (prefs.has("advancedGlassCustomization")) {
                    SettingsRepository.setAdvancedGlassCustomization(
                        appContext,
                        prefs.optBoolean("advancedGlassCustomization", false)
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
                val nextApplyBarTuning = if (prefs.has("applyBarTuningToAll")) {
                    prefs.optBoolean("applyBarTuningToAll", false)
                } else {
                    curGlass.applyBarTuningToAll
                }
                val nextCustomButtons = if (prefs.has("customButtonsTuning")) {
                    jsonObjectToOpticalTuning(prefs.optJSONObject("customButtonsTuning"))
                } else {
                    null
                }
                val nextCustomPopups = if (prefs.has("customPopupsTuning")) {
                    jsonObjectToOpticalTuning(prefs.optJSONObject("customPopupsTuning"))
                } else {
                    null
                }
                val nextCustomControls = if (prefs.has("customControlsTuning")) {
                    jsonObjectToOpticalTuning(prefs.optJSONObject("customControlsTuning"))
                } else {
                    null
                }
                val nextCustomCards = if (prefs.has("customCardsTuning")) {
                    jsonObjectToOpticalTuning(prefs.optJSONObject("customCardsTuning"))
                } else {
                    null
                }
                SettingsRepository.updateLiquidGlassConfig(appContext) {
                    it.copy(
                        buttonsAndPillsStyle = nextButtons,
                        popupsAndMenusStyle = nextPopups,
                        controlsStyle = nextControls,
                        cardsAndToolbarsStyle = nextCards,
                        applyBarTuningToAll = nextApplyBarTuning,
                        customButtonsTuning = nextCustomButtons,
                        customPopupsTuning = nextCustomPopups,
                        customControlsTuning = nextCustomControls,
                        customCardsTuning = nextCustomCards
                    )
                }
                NavBarGlassStyle.entries
                    .firstOrNull { it.name == prefs.optString("navBarStyleMode") }
                    ?.let { style ->
                        SettingsRepository.updateNavBarConfig(appContext) { it.copy(styleMode = style) }
                    }
                restoreSideNavBarPreferences(prefs) { position, edge, bias ->
                    if (position != null) {
                        SettingsRepository.updateNavBarConfig(appContext) { it.copy(barPosition = position) }
                    }
                    if (edge != null) {
                        SettingsRepository.setSideNavBarEdge(appContext, edge)
                    }
                    if (bias != null) {
                        SettingsRepository.setSideNavBarVerticalBias(appContext, bias)
                    }
                }
            }

            UpdatesRepository.reapplyFilters(appContext)
            BackupOperationResult.Success(restoredCount)
        }.getOrElse { err ->
            if (err is CancellationException) throw err
            BackupOperationResult.Error(err.message ?: "Import failed")
        }
    }

    internal fun encodeApplyBarTuningPreference(settings: AppSettingsState): Map<String, Any> =
        mapOf("applyBarTuningToAll" to settings.liquidGlassConfig.applyBarTuningToAll)

    internal fun decodeApplyBarTuningPreference(raw: Map<String, Any?>): Boolean =
        (raw["applyBarTuningToAll"] as? Boolean) ?: false

    internal fun encodeAdvancedGlassCustomization(settings: AppSettingsState): Map<String, Any> =
        mapOf("advancedGlassCustomization" to settings.advancedGlassCustomization)

    internal fun decodeAdvancedGlassCustomization(raw: Map<String, Any?>): Boolean =
        (raw["advancedGlassCustomization"] as? Boolean) ?: false

    internal data class CustomSurfaceTuningsBackup(
        val buttons: GlassSurfaceOpticalTuning? = null,
        val popups: GlassSurfaceOpticalTuning? = null,
        val controls: GlassSurfaceOpticalTuning? = null,
        val cards: GlassSurfaceOpticalTuning? = null
    )

    internal fun encodeCustomSurfaceTunings(settings: AppSettingsState): Map<String, Any?> {
        val g = settings.liquidGlassConfig
        val out = LinkedHashMap<String, Any?>()
        g.customButtonsTuning?.let { out["customButtonsTuning"] = opticalTuningToMap(it) }
        g.customPopupsTuning?.let { out["customPopupsTuning"] = opticalTuningToMap(it) }
        g.customControlsTuning?.let { out["customControlsTuning"] = opticalTuningToMap(it) }
        g.customCardsTuning?.let { out["customCardsTuning"] = opticalTuningToMap(it) }
        return out
    }

    internal fun decodeCustomSurfaceTunings(raw: Map<String, Any?>): CustomSurfaceTuningsBackup =
        CustomSurfaceTuningsBackup(
            buttons = mapToOpticalTuning(raw["customButtonsTuning"]),
            popups = mapToOpticalTuning(raw["customPopupsTuning"]),
            controls = mapToOpticalTuning(raw["customControlsTuning"]),
            cards = mapToOpticalTuning(raw["customCardsTuning"])
        )

    private fun opticalTuningToMap(tuning: GlassSurfaceOpticalTuning): Map<String, Any> {
        val c = SettingsRepository.clampOpticalTuning(tuning)
        return mapOf(
            "blurRadiusDp" to c.blurRadiusDp.toDouble(),
            "refractionHeightDp" to c.refractionHeightDp.toDouble(),
            "refractionAmountDp" to c.refractionAmountDp.toDouble(),
            "tintOpacity" to c.tintOpacity.toDouble(),
            "glassGlow" to c.glassGlow,
            "edgeHighlight" to c.edgeHighlight,
            "chromaticAberration" to c.chromaticAberration,
            "depthEffect" to c.depthEffect,
            "vibrancy" to c.vibrancy,
            "shadowEnabled" to c.shadowEnabled
        )
    }

    @Suppress("UNCHECKED_CAST")
    private fun mapToOpticalTuning(raw: Any?): GlassSurfaceOpticalTuning? {
        val m = raw as? Map<String, Any?> ?: return null
        val d = GlassSurfaceOpticalTuning.Default
        fun num(key: String, fallback: Float): Float = (m[key] as? Number)?.toFloat() ?: fallback
        fun bool(key: String, fallback: Boolean): Boolean = (m[key] as? Boolean) ?: fallback
        return SettingsRepository.clampOpticalTuning(
            GlassSurfaceOpticalTuning(
                blurRadiusDp = num("blurRadiusDp", d.blurRadiusDp),
                refractionHeightDp = num("refractionHeightDp", d.refractionHeightDp),
                refractionAmountDp = num("refractionAmountDp", d.refractionAmountDp),
                tintOpacity = num("tintOpacity", d.tintOpacity),
                glassGlow = bool("glassGlow", d.glassGlow),
                edgeHighlight = bool("edgeHighlight", d.edgeHighlight),
                chromaticAberration = bool("chromaticAberration", d.chromaticAberration),
                depthEffect = bool("depthEffect", d.depthEffect),
                vibrancy = bool("vibrancy", d.vibrancy),
                shadowEnabled = bool("shadowEnabled", d.shadowEnabled)
            )
        )
    }

    private fun opticalTuningToJsonObject(tuning: GlassSurfaceOpticalTuning): JSONObject {
        val c = SettingsRepository.clampOpticalTuning(tuning)
        return JSONObject().apply {
            put("blurRadiusDp", c.blurRadiusDp.toDouble())
            put("refractionHeightDp", c.refractionHeightDp.toDouble())
            put("refractionAmountDp", c.refractionAmountDp.toDouble())
            put("tintOpacity", c.tintOpacity.toDouble())
            put("glassGlow", c.glassGlow)
            put("edgeHighlight", c.edgeHighlight)
            put("chromaticAberration", c.chromaticAberration)
            put("depthEffect", c.depthEffect)
            put("vibrancy", c.vibrancy)
            put("shadowEnabled", c.shadowEnabled)
        }
    }

    private fun jsonObjectToOpticalTuning(obj: JSONObject?): GlassSurfaceOpticalTuning? {
        if (obj == null) return null
        val d = GlassSurfaceOpticalTuning.Default
        return SettingsRepository.clampOpticalTuning(
            GlassSurfaceOpticalTuning(
                blurRadiusDp = obj.optDouble("blurRadiusDp", d.blurRadiusDp.toDouble()).toFloat(),
                refractionHeightDp = obj.optDouble("refractionHeightDp", d.refractionHeightDp.toDouble()).toFloat(),
                refractionAmountDp = obj.optDouble("refractionAmountDp", d.refractionAmountDp.toDouble()).toFloat(),
                tintOpacity = obj.optDouble("tintOpacity", d.tintOpacity.toDouble()).toFloat(),
                glassGlow = obj.optBoolean("glassGlow", d.glassGlow),
                edgeHighlight = obj.optBoolean("edgeHighlight", d.edgeHighlight),
                chromaticAberration = obj.optBoolean("chromaticAberration", d.chromaticAberration),
                depthEffect = obj.optBoolean("depthEffect", d.depthEffect),
                vibrancy = obj.optBoolean("vibrancy", d.vibrancy),
                shadowEnabled = obj.optBoolean("shadowEnabled", d.shadowEnabled)
            )
        )
    }

    internal data class SideNavBarBackupPreferences(
        val navBarPosition: NavBarPosition,
        val sideNavBarEdge: SideNavBarEdge,
        val sideNavBarVerticalBias: Float
    )

    internal fun encodeSideNavBarPreferences(settings: AppSettingsState): Map<String, Any> =
        mapOf(
            "navBarPosition" to settings.navBarConfig.barPosition.name,
            "sideNavBarEdge" to settings.sideNavBarEdge.name,
            "sideNavBarVerticalBias" to settings.sideNavBarVerticalBias.toDouble()
        )

    internal fun decodeSideNavBarPreferences(raw: Map<String, Any?>): SideNavBarBackupPreferences {
        val pos = NavBarPosition.entries
            .firstOrNull { it.name == (raw["navBarPosition"] as? String) }
            ?: NavBarPosition.AUTO
        val edge = SideNavBarEdge.entries
            .firstOrNull { it.name == (raw["sideNavBarEdge"] as? String) }
            ?: SideNavBarEdge.RIGHT
        val rawBias = (raw["sideNavBarVerticalBias"] as? Number)?.toFloat()
        val bias = if (rawBias != null) {
            SettingsRepository.clampSideNavBarVerticalBias(rawBias)
        } else {
            SettingsRepository.DEFAULT_SIDE_NAV_BAR_VERTICAL_BIAS
        }
        return SideNavBarBackupPreferences(
            navBarPosition = pos,
            sideNavBarEdge = edge,
            sideNavBarVerticalBias = bias
        )
    }

    private inline fun restoreSideNavBarPreferences(
        prefs: JSONObject,
        apply: (NavBarPosition?, SideNavBarEdge?, Float?) -> Unit
    ) {
        val pos = if (prefs.has("navBarPosition")) {
            NavBarPosition.entries.firstOrNull { it.name == prefs.optString("navBarPosition") }
        } else {
            null
        }
        val edge = if (prefs.has("sideNavBarEdge")) {
            SideNavBarEdge.entries.firstOrNull { it.name == prefs.optString("sideNavBarEdge") }
        } else {
            null
        }
        val bias = if (prefs.has("sideNavBarVerticalBias")) {
            val raw = prefs.optDouble(
                "sideNavBarVerticalBias",
                SettingsRepository.DEFAULT_SIDE_NAV_BAR_VERTICAL_BIAS.toDouble()
            )
            SettingsRepository.clampSideNavBarVerticalBias(raw.toFloat())
        } else {
            null
        }
        apply(pos, edge, bias)
    }
}
