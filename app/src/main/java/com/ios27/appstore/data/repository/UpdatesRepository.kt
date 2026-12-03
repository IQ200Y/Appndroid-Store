package com.ios27.appstore.data.repository

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.compose.runtime.Immutable
import com.aurora.gplayapi.model.App
import com.aurora.gplayapi.model.ItemFields
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.InstallState
import com.ios27.appstore.data.model.upgradePlayImageUrl
import com.ios27.appstore.data.network.NetworkMonitor
import com.ios27.appstore.data.remote.play.GooglePlayAuthManager
import com.ios27.appstore.data.remote.play.PlayAuthState
import com.ios27.appstore.data.remote.play.PlayClientProvider
import com.ios27.appstore.data.remote.play.WebPlaySource
import com.ios27.appstore.data.settings.BatterySaverManager
import com.ios27.appstore.installer.root.InstallManager
import com.ios27.appstore.installer.root.InstallPhase
import com.ios27.appstore.installer.root.InstalledPackageMonitor
import com.ios27.appstore.installer.root.InstallerEngine
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

@Immutable
data class AppUpdateItem(
    val packageName: String,
    val title: String,
    val iconUrl: String?,
    val installedVersionName: String,
    val newVersionName: String,
    val whatsNew: String,
    val sizeFormatted: String,
    val playApp: AppInfo
)

/**
 * Tracks real Google Play (and optional non-Play/F-Droid catalog) app updates by
 * comparing installed package `versionCode`s against live remote versions, with
 * disk caching (`filesDir/cache/available_updates_v1.json`) and instant post-install pruning.
 */
object UpdatesRepository {
    private const val TAG = "UpdatesRepository"
    private const val CACHE_DIR = "cache"
    private const val CACHE_FILE = "available_updates_v1.json"
    private const val AUTO_CHECK_DELAY_MS = 2_500L
    private const val CHECK_THROTTLE_MS = 10L * 60L * 1000L
    private const val PLAY_BULK_CHUNK_SIZE = 35

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val started = AtomicBoolean(false)
    private val checkInFlight = AtomicBoolean(false)

    @Volatile
    private var lastCheckCompletedAtMs: Long = 0L

    @Volatile
    private var activeCheckJob: Job? = null

    @Volatile
    var onUpdatesDiscoveredListener: ((Context, List<AppUpdateItem>) -> Unit)? = null

    private val _availableUpdates = MutableStateFlow<List<AppUpdateItem>>(emptyList())
    val availableUpdates: StateFlow<List<AppUpdateItem>> = _availableUpdates.asStateFlow()

    private val _availableUpdatePackages = MutableStateFlow<Set<String>>(emptySet())
    val availableUpdatePackages: StateFlow<Set<String>> = _availableUpdatePackages.asStateFlow()

    private val _hasAvailableUpdates = MutableStateFlow(false)
    val hasAvailableUpdates: StateFlow<Boolean> = _hasAvailableUpdates.asStateFlow()

    private val _isChecking = MutableStateFlow(false)
    val isChecking: StateFlow<Boolean> = _isChecking.asStateFlow()

    private fun publishUpdates(items: List<AppUpdateItem>) {
        _availableUpdates.value = items
        _availableUpdatePackages.value = items.mapTo(HashSet(items.size)) { it.packageName }
        _hasAvailableUpdates.value = items.isNotEmpty()
    }

    /**
     * Hydrates cached updates immediately off-main, observes installed package & install
     * completion events for instant pruning, and schedules a throttled background Play check.
     */
    fun ensureStarted(context: Context) {
        val appContext = context.applicationContext
        InstalledAppsRepository.ensureStarted(appContext)
        if (!started.compareAndSet(false, true)) return

        scope.launch {
            val cached = loadCacheFromDisk(appContext)
            if (cached.isNotEmpty()) {
                val liveVersions = currentLiveInstalledVersions(appContext)
                val pruned = if (liveVersions.isNotEmpty()) {
                    pruneResolvedUpdates(cached, liveVersions)
                } else {
                    cached
                }
                publishUpdates(pruned)
                if (pruned.size != cached.size) {
                    saveCacheToDisk(appContext, pruned)
                }
            }
        }

        scope.launch {
            delay(AUTO_CHECK_DELAY_MS)
            if (NetworkMonitor.isOnline.value && !BatterySaverManager.state.value.isActive) {
                checkForUpdates(appContext, force = false)
            }
        }

        scope.launch {
            NetworkMonitor.isOnline
                .drop(1)
                .distinctUntilChanged()
                .collect { online ->
                    if (online && lastCheckCompletedAtMs == 0L && !BatterySaverManager.state.value.isActive) {
                        checkForUpdates(appContext, force = false)
                    }
                }
        }

        scope.launch {
            InstalledPackageMonitor.installedVersions
                .drop(1)
                .collect { installedVersions ->
                    if (installedVersions.isEmpty() && !InstalledPackageMonitor.isLoaded) return@collect
                    val current = _availableUpdates.value
                    if (current.isEmpty()) return@collect
                    val pruned = pruneResolvedUpdates(current, installedVersions)
                    if (pruned != current) {
                        publishUpdates(pruned)
                        saveCacheToDisk(appContext, pruned)
                        if (pruned.isEmpty()) {
                            runCatching { onUpdatesDiscoveredListener?.invoke(appContext, emptyList()) }
                        }
                    }
                }
        }

        scope.launch {
            InstalledAppsRepository.installedApps.collect { apps ->
                if (apps.isEmpty() && !InstalledAppsRepository.hasCompletedInitialScan) return@collect
                val current = _availableUpdates.value
                if (current.isEmpty()) return@collect
                val installedVersions = apps.associate { it.packageName to it.versionCode }
                val pruned = pruneResolvedUpdates(current, installedVersions)
                if (pruned != current) {
                    publishUpdates(pruned)
                    saveCacheToDisk(appContext, pruned)
                    if (pruned.isEmpty()) {
                        runCatching { onUpdatesDiscoveredListener?.invoke(appContext, emptyList()) }
                    }
                }
            }
        }

        scope.launch {
            GooglePlayAuthManager.accountChangeVersion
                .drop(1)
                .collect {
                    if (GooglePlayAuthManager.authState.value is PlayAuthState.SignedIn) {
                        checkForUpdates(appContext, force = true)
                    } else {
                        val nonPlay = _availableUpdates.value.filter {
                            !it.playApp.source.equals("play", ignoreCase = true)
                        }
                        if (nonPlay != _availableUpdates.value) {
                            publishUpdates(nonPlay)
                            saveCacheToDisk(appContext, nonPlay)
                        }
                    }
                }
        }

        scope.launch {
            InstallManager.progress
                .filter { it.phase == InstallPhase.SUCCESS && it.packageName.isNotBlank() }
                .collect { prog ->
                    val installedCode = queryInstalledVersionCode(appContext, prog.packageName)
                    val current = _availableUpdates.value
                    if (current.any { it.packageName == prog.packageName }) {
                        val fullVersions = currentLiveInstalledVersions(appContext)
                        val pruned = if (fullVersions.isNotEmpty()) {
                            val merged = if (installedCode != null) {
                                fullVersions + (prog.packageName to installedCode)
                            } else {
                                fullVersions - prog.packageName
                            }
                            pruneResolvedUpdates(current, merged)
                        } else {
                            current.filterNot { item ->
                                item.packageName == prog.packageName &&
                                    (installedCode == null || !hasStrictVersionUpdate(installedCode, item.playApp.versionCode))
                            }
                        }
                        if (pruned != current) {
                            publishUpdates(pruned)
                            saveCacheToDisk(appContext, pruned)
                            if (pruned.isEmpty()) {
                                runCatching { onUpdatesDiscoveredListener?.invoke(appContext, emptyList()) }
                            }
                        }
                    }
                    InstalledAppsRepository.refreshInstalledApps(appContext)
                }
        }
    }

    /**
     * Queries Google Play (and optional non-Play/F-Droid catalog) off the main thread for
     * packages whose real remote `versionCode` exceeds the locally installed `versionCode`.
     */
    fun checkForUpdates(context: Context, force: Boolean = false) {
        val appContext = context.applicationContext
        if (!NetworkMonitor.isOnline.value) return
        if (!force && (System.currentTimeMillis() - lastCheckCompletedAtMs) < CHECK_THROTTLE_MS) {
            return
        }
        if (!checkInFlight.compareAndSet(false, true)) return
        activeCheckJob = launchUpdateCheck(appContext, force)
    }

    /**
     * Suspends until a live or already in-flight update check completes and returns the
     * resolved [AppUpdateItem] list. Used by background workers such as `UpdateNotificationWorker`.
     */
    suspend fun checkForUpdatesAndAwait(
        context: Context,
        force: Boolean = false
    ): List<AppUpdateItem> {
        val appContext = context.applicationContext
        if (!NetworkMonitor.isOnline.value) {
            return _availableUpdates.value.ifEmpty { loadCachedUpdates(appContext) }
        }
        if (!force && (System.currentTimeMillis() - lastCheckCompletedAtMs) < CHECK_THROTTLE_MS) {
            return _availableUpdates.value.ifEmpty { loadCachedUpdates(appContext) }
        }
        if (checkInFlight.compareAndSet(false, true)) {
            val job = launchUpdateCheck(appContext, force)
            activeCheckJob = job
            job.join()
        } else {
            activeCheckJob?.join()
        }
        return _availableUpdates.value
    }

    /** Loads cached updates from disk and prunes any already-updated or uninstalled packages. */
    fun loadCachedUpdates(context: Context): List<AppUpdateItem> {
        val appContext = context.applicationContext
        val cached = loadCacheFromDisk(appContext)
        if (cached.isEmpty()) return emptyList()
        val liveVersions = currentLiveInstalledVersions(appContext)
        val pruned = if (liveVersions.isNotEmpty()) {
            pruneResolvedUpdates(cached, liveVersions)
        } else {
            cached
        }
        if (pruned.size != cached.size) {
            saveCacheToDisk(appContext, pruned)
        }
        return pruned
    }

    /** Resolves an updateable [AppInfo] for [packageName] from memory or cached update metadata. */
    fun findUpdateApp(context: Context, packageName: String): AppInfo? {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return null
        _availableUpdates.value.firstOrNull { it.packageName == pkg }?.playApp?.let { return it }
        return loadCachedUpdates(context).firstOrNull { it.packageName == pkg }?.playApp
    }

    /**
     * Synchronizes a live remote [AppInfo] (e.g. from `AppDetailScreen`) into [availableUpdates]
     * and [availableUpdatePackages] immediately when its store `versionCode` exceeds the
     * locally installed version, or prunes it if already up to date / uninstalled.
     */
    fun observeRemoteAppVersion(context: Context, remoteApp: AppInfo) {
        val pkg = remoteApp.packageName.trim()
        if (pkg.isEmpty() || remoteApp.versionCode <= 0L) return
        val appContext = context.applicationContext
        val installedCode = InstalledPackageMonitor.currentInstalledVersions()?.get(pkg)
            ?: queryInstalledVersionCode(appContext, pkg)
        applyObservedRemoteAppVersion(
            remoteApp = remoteApp,
            installedVersionCode = installedCode,
            installedVersionName = queryInstalledVersionName(appContext, pkg) ?: "",
            persistContext = appContext
        )
    }

    internal fun applyObservedRemoteAppVersion(
        remoteApp: AppInfo,
        installedVersionCode: Long?,
        installedVersionName: String = "",
        persistContext: Context? = null
    ) {
        val pkg = remoteApp.packageName.trim()
        if (pkg.isEmpty() || remoteApp.versionCode <= 0L) return
        val current = _availableUpdates.value
        if (installedVersionCode == null || !hasStrictVersionUpdate(installedVersionCode, remoteApp.versionCode)) {
            val pruned = current.filterNot { it.packageName == pkg }
            if (pruned.size != current.size) {
                publishUpdates(pruned)
                persistContext?.let { saveCacheToDisk(it, pruned) }
            }
            return
        }

        val existing = current.firstOrNull { it.packageName == pkg }
        if (existing != null && existing.playApp.versionCode >= remoteApp.versionCode) {
            return
        }

        val item = AppUpdateItem(
            packageName = pkg,
            title = remoteApp.name.trim().ifBlank { existing?.title ?: pkg },
            iconUrl = remoteApp.iconUrl ?: existing?.iconUrl,
            installedVersionName = installedVersionName.ifBlank { existing?.installedVersionName ?: "" },
            newVersionName = remoteApp.versionName.trim().ifBlank { remoteApp.versionCode.toString() },
            whatsNew = remoteApp.changelog.trim().ifBlank { existing?.whatsNew ?: "" },
            sizeFormatted = if (remoteApp.sizeBytes > 0L) {
                InstalledAppsRepository.formatApkSize(remoteApp.sizeBytes)
            } else {
                existing?.sizeFormatted ?: "Varies"
            },
            playApp = remoteApp.copy(
                isInstalled = true,
                installState = InstallState.UPDATE
            )
        )
        val updated = (current.filterNot { it.packageName == pkg } + item)
            .sortedBy { it.title.lowercase(Locale.ROOT) }
        publishUpdates(updated)
        persistContext?.let { saveCacheToDisk(it, updated) }
    }

    internal fun resetForTesting() {
        activeCheckJob?.cancel()
        activeCheckJob = null
        checkInFlight.set(false)
        started.set(false)
        lastCheckCompletedAtMs = 0L
        _isChecking.value = false
        publishUpdates(emptyList())
    }

    private fun launchUpdateCheck(appContext: Context, force: Boolean): Job = scope.launch {
        _isChecking.value = true
        try {
            val installedApps = InstalledAppsRepository.installedApps.value
                .takeIf { it.isNotEmpty() || InstalledAppsRepository.hasCompletedInitialScan }
                ?: InstalledAppsRepository.scanInstalledAppsBlocking(appContext)

            if (installedApps.isEmpty()) {
                publishUpdates(emptyList())
                saveCacheToDisk(appContext, emptyList())
                lastCheckCompletedAtMs = System.currentTimeMillis()
                runCatching { onUpdatesDiscoveredListener?.invoke(appContext, emptyList()) }
                return@launch
            }

            val installedByPkg = installedApps.associateBy { it.packageName }
            val packageNames = installedApps.map { it.packageName }

            var anyPlayChunkSucceeded = false
            val playUpdatesByPkg = LinkedHashMap<String, AppUpdateItem>()
            val hasAuthSession = GooglePlayAuthManager.currentAuthenticatedSession(appContext) != null
            if (hasAuthSession || force) {
                val playClientProvider = PlayClientProvider.get(appContext)
                for (chunk in packageNames.chunked(PLAY_BULK_CHUNK_SIZE)) {
                    val remoteApps = try {
                        playClientProvider.withRetry { client ->
                            client.apps.details(chunk, ItemFields.FULL)
                        }.also {
                            anyPlayChunkSucceeded = true
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        Log.w(TAG, "Play bulk details failed for chunk (${chunk.size})", t)
                        emptyList()
                    }

                    for (remote in remoteApps) {
                        val pkg = remote.packageName.trim()
                        if (pkg.isEmpty()) continue
                        val installedItem = installedByPkg[pkg] ?: continue
                        if (!hasStrictVersionUpdate(installedItem.versionCode, remote.versionCode)) {
                            continue
                        }
                        playUpdatesByPkg[pkg] = mapPlayRemoteToUpdateItem(remote, installedItem)
                    }
                }
            }

            val localCatalogUpdates = runCatching {
                RepositoryProvider.repository(appContext).getAvailableUpdates()
            }.getOrDefault(emptyList())

            val mergedByPkg = LinkedHashMap<String, AppUpdateItem>(playUpdatesByPkg)
            for (localApp in localCatalogUpdates) {
                val pkg = localApp.packageName.trim()
                if (pkg.isEmpty() || pkg in mergedByPkg) continue
                if (localApp.source.equals("play", ignoreCase = true)) continue
                if (localApp.apkUrl.isNullOrBlank()) continue
                val installedItem = installedByPkg[pkg] ?: continue
                if (!hasStrictVersionUpdate(installedItem.versionCode, localApp.versionCode)) continue

                mergedByPkg[pkg] = AppUpdateItem(
                    packageName = pkg,
                    title = localApp.name.trim().ifBlank { installedItem.appName },
                    iconUrl = localApp.iconUrl,
                    installedVersionName = installedItem.versionName,
                    newVersionName = localApp.versionName.trim().ifBlank { localApp.versionCode.toString() },
                    whatsNew = localApp.changelog.trim(),
                    sizeFormatted = if (localApp.sizeBytes > 0L) {
                        InstalledAppsRepository.formatApkSize(localApp.sizeBytes)
                    } else {
                        "Varies"
                    },
                    playApp = localApp.copy(
                        isInstalled = true,
                        installState = InstallState.UPDATE
                    )
                )
            }

            if (anyPlayChunkSucceeded || !hasAuthSession || mergedByPkg.isNotEmpty()) {
                val sorted = mergedByPkg.values.sortedBy { it.title.lowercase(Locale.ROOT) }
                publishUpdates(sorted)
                saveCacheToDisk(appContext, sorted)
                if (anyPlayChunkSucceeded || !hasAuthSession) {
                    lastCheckCompletedAtMs = System.currentTimeMillis()
                }
                runCatching { onUpdatesDiscoveredListener?.invoke(appContext, sorted) }
            } else {
                val liveVersions = installedApps.associate { it.packageName to it.versionCode }
                val pruned = pruneResolvedUpdates(_availableUpdates.value, liveVersions)
                if (pruned != _availableUpdates.value) {
                    publishUpdates(pruned)
                    saveCacheToDisk(appContext, pruned)
                }
            }
        } finally {
            _isChecking.value = false
            checkInFlight.set(false)
        }
    }

    /** Starts downloading/updating a single [AppUpdateItem] through [InstallerEngine]. */
    fun updateApp(item: AppUpdateItem) {
        InstallerEngine.startDownload(item.playApp)
    }

    /** Queues sequential updates for all currently available updates via [InstallManager]. */
    fun updateAll() {
        val apps = _availableUpdates.value.map { it.playApp }
        if (apps.isEmpty()) return
        InstallManager.updateAll(apps)
    }

    internal fun hasStrictVersionUpdate(
        installedVersionCode: Long,
        remoteVersionCode: Long
    ): Boolean = remoteVersionCode > installedVersionCode && remoteVersionCode > 0L

    internal fun pruneResolvedUpdates(
        current: List<AppUpdateItem>,
        installedVersions: Map<String, Long>
    ): List<AppUpdateItem> {
        if (current.isEmpty()) return emptyList()
        return current.filter { item ->
            val installedCode = installedVersions[item.packageName] ?: return@filter false
            hasStrictVersionUpdate(installedCode, item.playApp.versionCode)
        }
    }

    private fun mapPlayRemoteToUpdateItem(
        remote: App,
        installedItem: InstalledAppItem
    ): AppUpdateItem {
        val pkg = remote.packageName.trim().ifEmpty { installedItem.packageName }
        val title = WebPlaySource.decodeHtmlText(remote.displayName)
            .trim()
            .ifBlank { installedItem.appName }
        val developer = WebPlaySource.decodeHtmlText(remote.developerName).trim()
        val iconUrl = remote.iconArtwork.url
            .trim()
            .takeIf { it.isNotEmpty() }
            ?.let { upgradePlayImageUrl(it, 256) }
        val newVersionName = remote.versionName
            .trim()
            .ifBlank { remote.versionCode.toString() }
        val whatsNew = WebPlaySource.decodeHtmlText(remote.changes).trim()
        val sizeBytes = remote.size.coerceAtLeast(0L)
        val sizeFormatted = if (sizeBytes > 0L) {
            InstalledAppsRepository.formatApkSize(sizeBytes)
        } else {
            "Varies"
        }
        val playApp = AppInfo(
            packageName = pkg,
            name = title,
            developer = developer,
            iconUrl = iconUrl,
            summary = WebPlaySource.decodeHtmlText(remote.shortDescription).trim(),
            description = WebPlaySource.decodeHtmlText(remote.description).trim(),
            changelog = whatsNew,
            versionName = newVersionName,
            versionCode = remote.versionCode,
            sizeBytes = sizeBytes,
            rating = remote.rating.average.coerceIn(0f, 5f),
            category = remote.categoryName,
            source = "play",
            isInstalled = true,
            installState = InstallState.UPDATE,
            hasRealRatings = remote.rating.average > 0f,
            metadataSource = "play-updates",
            isFree = remote.isFree,
            formattedPrice = remote.price.trim().takeIf { it.isNotEmpty() }
        )
        return AppUpdateItem(
            packageName = pkg,
            title = title,
            iconUrl = iconUrl,
            installedVersionName = installedItem.versionName,
            newVersionName = newVersionName,
            whatsNew = whatsNew,
            sizeFormatted = sizeFormatted,
            playApp = playApp
        )
    }

    private fun currentLiveInstalledVersions(context: Context): Map<String, Long> {
        val fromInstalledRepo = InstalledAppsRepository.installedApps.value
        if (fromInstalledRepo.isNotEmpty()) {
            return fromInstalledRepo.associate { it.packageName to it.versionCode }
        }
        InstalledPackageMonitor.currentInstalledVersions()?.takeIf { it.isNotEmpty() }?.let {
            return it
        }
        val pm = context.packageManager
        return runCatching {
            val packages = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledPackages(0)
            }
            packages.associate { info -> info.packageName to versionCodeOf(info) }
        }.getOrDefault(emptyMap())
    }

    private fun queryInstalledVersionCode(context: Context, packageName: String): Long? =
        runCatching {
            val pm = context.packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, 0)
            }
            versionCodeOf(info)
        }.getOrNull()

    private fun queryInstalledVersionName(context: Context, packageName: String): String? =
        runCatching {
            val pm = context.packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, 0)
            }
            info.versionName?.trim()?.takeIf { it.isNotEmpty() }
        }.getOrNull()

    private fun versionCodeOf(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }

    private fun cacheFile(context: Context): File =
        File(File(context.filesDir, CACHE_DIR), CACHE_FILE)

    private fun loadCacheFromDisk(context: Context): List<AppUpdateItem> {
        val file = cacheFile(context)
        if (!file.exists()) return emptyList()
        return runCatching {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val arr = root.optJSONArray("items") ?: return@runCatching emptyList()
            val out = ArrayList<AppUpdateItem>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                parseUpdateItem(obj)?.let { out += it }
            }
            out
        }.getOrDefault(emptyList())
    }

    private fun saveCacheToDisk(context: Context, items: List<AppUpdateItem>) {
        runCatching {
            val file = cacheFile(context)
            file.parentFile?.mkdirs()
            val arr = JSONArray()
            items.forEach { arr.put(serializeUpdateItem(it)) }
            val root = JSONObject().apply {
                put("savedAtMs", System.currentTimeMillis())
                put("items", arr)
            }
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(root.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(root.toString(), Charsets.UTF_8)
                runCatching { tmp.delete() }
            }
        }.onFailure { error ->
            Log.w(TAG, "Failed saving updates cache", error)
        }
    }

    private fun serializeUpdateItem(item: AppUpdateItem): JSONObject {
        val info = item.playApp
        return JSONObject().apply {
            put("packageName", item.packageName)
            put("title", item.title)
            if (item.iconUrl != null) put("iconUrl", item.iconUrl)
            put("installedVersionName", item.installedVersionName)
            put("newVersionName", item.newVersionName)
            put("whatsNew", item.whatsNew)
            put("sizeFormatted", item.sizeFormatted)
            put("playApp", JSONObject().apply {
                put("packageName", info.packageName)
                put("name", info.name)
                put("developer", info.developer)
                if (info.iconUrl != null) put("iconUrl", info.iconUrl)
                put("summary", info.summary)
                put("description", info.description)
                put("changelog", info.changelog)
                put("versionName", info.versionName)
                put("versionCode", info.versionCode)
                put("sizeBytes", info.sizeBytes)
                put("rating", info.rating.toDouble())
                put("category", info.category)
                if (info.apkUrl != null) put("apkUrl", info.apkUrl)
                put("apkName", info.apkName)
                put("source", info.source)
                put("hasRealRatings", info.hasRealRatings)
                put("metadataSource", info.metadataSource)
                put("isFree", info.isFree)
                if (info.formattedPrice != null) put("formattedPrice", info.formattedPrice)
            })
        }
    }

    private fun parseUpdateItem(obj: JSONObject): AppUpdateItem? {
        val pkg = obj.optString("packageName").trim()
        if (pkg.isEmpty()) return null
        val title = obj.optString("title").trim().ifBlank { pkg }
        val iconUrl = obj.optString("iconUrl").takeIf { it.isNotBlank() }
        val installedVersionName = obj.optString("installedVersionName")
        val newVersionName = obj.optString("newVersionName")
        val whatsNew = obj.optString("whatsNew")
        val sizeFormatted = obj.optString("sizeFormatted").ifBlank { "Varies" }
        val appObj = obj.optJSONObject("playApp")
        val playApp = if (appObj != null) {
            AppInfo(
                packageName = appObj.optString("packageName").ifBlank { pkg },
                name = appObj.optString("name").ifBlank { title },
                developer = appObj.optString("developer"),
                iconUrl = appObj.optString("iconUrl").takeIf { it.isNotBlank() } ?: iconUrl,
                summary = appObj.optString("summary"),
                description = appObj.optString("description"),
                changelog = appObj.optString("changelog").ifBlank { whatsNew },
                versionName = appObj.optString("versionName").ifBlank { newVersionName },
                versionCode = appObj.optLong("versionCode", 0L),
                sizeBytes = appObj.optLong("sizeBytes", 0L),
                rating = appObj.optDouble("rating", 0.0).toFloat(),
                category = appObj.optString("category"),
                apkUrl = appObj.optString("apkUrl").takeIf { it.isNotBlank() },
                apkName = appObj.optString("apkName"),
                source = appObj.optString("source").ifBlank { "play" },
                isInstalled = true,
                installState = InstallState.UPDATE,
                hasRealRatings = appObj.optBoolean("hasRealRatings", false),
                metadataSource = appObj.optString("metadataSource").ifBlank { "play-updates" },
                isFree = appObj.optBoolean("isFree", true),
                formattedPrice = appObj.optString("formattedPrice").takeIf { it.isNotBlank() }
            )
        } else {
            AppInfo(
                packageName = pkg,
                name = title,
                iconUrl = iconUrl,
                changelog = whatsNew,
                versionName = newVersionName,
                source = "play",
                isInstalled = true,
                installState = InstallState.UPDATE
            )
        }
        if (playApp.versionCode <= 0L) return null
        return AppUpdateItem(
            packageName = pkg,
            title = title,
            iconUrl = iconUrl,
            installedVersionName = installedVersionName,
            newVersionName = newVersionName,
            whatsNew = whatsNew,
            sizeFormatted = sizeFormatted,
            playApp = playApp
        )
    }
}
