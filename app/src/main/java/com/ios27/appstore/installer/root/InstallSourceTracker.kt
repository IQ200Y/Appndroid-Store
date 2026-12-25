package com.ios27.appstore.installer.root

import android.content.Context
import android.os.Looper
import androidx.compose.runtime.Immutable
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import com.ios27.appstore.data.settings.DownloadSourceId
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

@Immutable
data class InstallProvenance(
    val sourceLabel: String,
    val installedAtMillis: Long,
    val versionName: String = "",
    val versionCode: Long = 0L
) {
    fun formatDisplay(): String = "$sourceLabel · App Store"
}

/**
 * Persists per-package install mirror provenance (`filesDir/cache/install_provenance_v1.json`)
 * with an in-memory [ConcurrentHashMap] cache hydrated lazily off the main thread.
 */
object InstallSourceTracker {
    private const val CACHE_DIR = "cache"
    private const val FILE_NAME = "install_provenance_v1.json"
    private const val MANAGED_PREFS_NAME = "ios27_store_managed_packages_v1"
    private const val KEY_MANAGED_PACKAGES = "managed_packages"
    private const val KEY_VERSION_HISTORY_PACKAGES = "version_history_packages"
    private const val KEY_SIGNATURE_CONFLICT_PACKAGES = "signature_conflict_packages"
    private const val KEY_ARCHIVED_DELISTED_PACKAGES = "archived_delisted_packages"
    private const val KEY_REGIONAL_PACKAGES = "regional_packages"

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ioLock = Any()
    private val cache = ConcurrentHashMap<String, InstallProvenance>()
    private val managedPackagesCache = ConcurrentHashMap.newKeySet<String>()
    private val versionHistoryPackagesCache = ConcurrentHashMap.newKeySet<String>()
    private val signatureConflictPackagesCache = ConcurrentHashMap.newKeySet<String>()
    private val archivedDelistedPackagesCache = ConcurrentHashMap.newKeySet<String>()
    private val regionalPackagesCache = ConcurrentHashMap.newKeySet<String>()

    private val _versionHistoryPackages = MutableStateFlow<Set<String>>(emptySet())
    val versionHistoryPackages: StateFlow<Set<String>> = _versionHistoryPackages.asStateFlow()

    private val _archivedDelistedPackages = MutableStateFlow<Set<String>>(emptySet())
    val archivedDelistedPackages: StateFlow<Set<String>> = _archivedDelistedPackages.asStateFlow()

    private val _regionalPackages = MutableStateFlow<Set<String>>(emptySet())
    val regionalPackages: StateFlow<Set<String>> = _regionalPackages.asStateFlow()

    @Volatile
    private var cacheHydrated = false

    @Volatile
    private var managedHydrated = false

    @Volatile
    private var versionHistoryHydrated = false

    @Volatile
    private var conflictHydrated = false

    @Volatile
    private var archiveRegionalHydrated = false

    fun recordInstall(
        context: Context,
        packageName: String,
        sourceLabel: String,
        versionName: String = "",
        versionCode: Long = 0L,
        installedAtMillis: Long = System.currentTimeMillis()
    ) {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return

        val appContext = context.applicationContext
        recordStoreManagedPackage(appContext, pkg)
        val entry = InstallProvenance(
            sourceLabel = normalizeSourceLabel(sourceLabel),
            installedAtMillis = installedAtMillis,
            versionName = versionName.trim(),
            versionCode = versionCode.coerceAtLeast(0L)
        )

        if (isMainThread()) {
            cache[pkg] = entry
            ioScope.launch {
                synchronized(ioLock) {
                    ensureHydratedLocked(appContext)
                    cache[pkg] = entry
                    saveToFile(provenanceFile(appContext), cache)
                }
            }
        } else {
            synchronized(ioLock) {
                ensureHydratedLocked(appContext)
                cache[pkg] = entry
                saveToFile(provenanceFile(appContext), cache)
            }
        }
    }

    fun getProvenance(context: Context, packageName: String): InstallProvenance? {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return null
        ensureHydrated(context.applicationContext)
        return cache[pkg]
    }

    fun getAllProvenance(context: Context): Map<String, InstallProvenance> {
        ensureHydrated(context.applicationContext)
        return HashMap(cache)
    }

    /** Persists [packageName] in the local Appndroid Store managed-packages registry. */
    fun recordStoreManagedPackage(context: Context, packageName: String) {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return
        val appContext = context.applicationContext
        managedPackagesCache.add(pkg)
        val persist = {
            synchronized(ioLock) {
                ensureManagedHydratedLocked(appContext)
                managedPackagesCache.add(pkg)
                runCatching {
                    appContext.getSharedPreferences(MANAGED_PREFS_NAME, Context.MODE_PRIVATE)
                        .edit()
                        .putStringSet(KEY_MANAGED_PACKAGES, managedPackagesCache.toSet())
                        .apply()
                }
            }
        }
        if (isMainThread()) {
            ioScope.launch { persist() }
        } else {
            persist()
        }
    }

    /** Returns the persisted set of packages installed or updated via Appndroid Store. */
    fun getStoreManagedPackages(context: Context): Set<String> {
        val appContext = context.applicationContext
        ensureHydrated(appContext)
        if (!managedHydrated) {
            if (isMainThread()) {
                ioScope.launch {
                    synchronized(ioLock) { ensureManagedHydratedLocked(appContext) }
                }
            } else {
                synchronized(ioLock) { ensureManagedHydratedLocked(appContext) }
            }
        }
        val combined = HashSet<String>(managedPackagesCache.size + cache.size)
        combined.addAll(managedPackagesCache)
        combined.addAll(cache.keys)
        return combined
    }

    /** Hydrates the persisted set of packages installed via Version History. */
    fun hydrateVersionHistory(context: Context) {
        val appContext = context.applicationContext
        if (versionHistoryHydrated) return
        if (isMainThread()) {
            ioScope.launch {
                synchronized(ioLock) { ensureVersionHistoryHydratedLocked(appContext) }
            }
        } else {
            synchronized(ioLock) { ensureVersionHistoryHydratedLocked(appContext) }
        }
    }

    /**
     * Returns the persisted set of packages installed via Version History, hydrating
     * synchronously when called off the main thread.
     */
    fun getVersionHistoryPackages(context: Context): Set<String> {
        val appContext = context.applicationContext
        if (!versionHistoryHydrated) {
            if (isMainThread()) {
                ioScope.launch {
                    synchronized(ioLock) { ensureVersionHistoryHydratedLocked(appContext) }
                }
            } else {
                synchronized(ioLock) { ensureVersionHistoryHydratedLocked(appContext) }
            }
        }
        return versionHistoryPackagesCache.toSet()
    }

    /** Marks or clears [packageName] as installed via Version History. */
    fun setInstalledFromVersionHistory(
        context: Context,
        packageName: String,
        fromVersionHistory: Boolean
    ) {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return
        val appContext = context.applicationContext
        val persist = { forceWrite: Boolean ->
            synchronized(ioLock) {
                ensureVersionHistoryHydratedLocked(appContext)
                val changed = if (fromVersionHistory) {
                    versionHistoryPackagesCache.add(pkg)
                } else {
                    versionHistoryPackagesCache.remove(pkg)
                }
                if (changed || forceWrite) {
                    val snapshot = versionHistoryPackagesCache.toSet()
                    _versionHistoryPackages.value = snapshot
                    runCatching {
                        appContext.getSharedPreferences(MANAGED_PREFS_NAME, Context.MODE_PRIVATE)
                            .edit()
                            .putStringSet(KEY_VERSION_HISTORY_PACKAGES, snapshot)
                            .apply()
                    }
                }
            }
        }
        if (isMainThread()) {
            if (fromVersionHistory) {
                versionHistoryPackagesCache.add(pkg)
            } else {
                versionHistoryPackagesCache.remove(pkg)
            }
            _versionHistoryPackages.value = versionHistoryPackagesCache.toSet()
            ioScope.launch { persist(true) }
        } else {
            persist(false)
        }
    }

    /** Removes [packageName] from the Version History set (e.g. on uninstall or normal update). */
    fun clearVersionHistoryPackage(context: Context, packageName: String) {
        setInstalledFromVersionHistory(context, packageName, fromVersionHistory = false)
    }

    /** Prunes any Version History packages that are no longer installed on the device. */
    fun pruneUninstalledVersionHistoryPackages(context: Context, installedPackages: Set<String>) {
        val appContext = context.applicationContext
        val persist = {
            synchronized(ioLock) {
                ensureVersionHistoryHydratedLocked(appContext)
                val removed = versionHistoryPackagesCache.removeIf { it !in installedPackages }
                if (removed) {
                    val snapshot = versionHistoryPackagesCache.toSet()
                    _versionHistoryPackages.value = snapshot
                    runCatching {
                        appContext.getSharedPreferences(MANAGED_PREFS_NAME, Context.MODE_PRIVATE)
                            .edit()
                            .putStringSet(KEY_VERSION_HISTORY_PACKAGES, snapshot)
                            .apply()
                    }
                }
            }
        }
        if (isMainThread()) {
            ioScope.launch { persist() }
        } else {
            persist()
        }
    }

    /** Records a package that previously hit a signing-certificate conflict during update. */
    fun recordSignatureConflict(context: Context, packageName: String) {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return
        val appContext = context.applicationContext
        signatureConflictPackagesCache.add(pkg)
        val persist = {
            synchronized(ioLock) {
                ensureConflictHydratedLocked(appContext)
                signatureConflictPackagesCache.add(pkg)
                runCatching {
                    appContext.getSharedPreferences(MANAGED_PREFS_NAME, Context.MODE_PRIVATE)
                        .edit()
                        .putStringSet(KEY_SIGNATURE_CONFLICT_PACKAGES, signatureConflictPackagesCache.toSet())
                        .apply()
                }
            }
        }
        if (isMainThread()) {
            ioScope.launch { persist() }
        } else {
            persist()
        }
    }

    /** Returns packages that previously triggered a signature conflict in this store. */
    fun getSignatureConflictPackages(context: Context): Set<String> {
        val appContext = context.applicationContext
        if (!conflictHydrated) {
            if (isMainThread()) {
                ioScope.launch {
                    synchronized(ioLock) { ensureConflictHydratedLocked(appContext) }
                }
            } else {
                synchronized(ioLock) { ensureConflictHydratedLocked(appContext) }
            }
        }
        return signatureConflictPackagesCache.toSet()
    }

    /** Hydrates the persisted archived/delisted and regional package sets off the main thread. */
    fun hydrateArchivedAndRegional(context: Context) {
        val appContext = context.applicationContext
        if (archiveRegionalHydrated) return
        if (isMainThread()) {
            ioScope.launch {
                synchronized(ioLock) { ensureArchiveRegionalHydratedLocked(appContext) }
            }
        } else {
            synchronized(ioLock) { ensureArchiveRegionalHydratedLocked(appContext) }
        }
    }

    /**
     * Persists whether [packageName] is an Archived/Delisted app (excluded from Updates & Versions)
     * or a Regional app (tracked for continuous third-party mirror updates).
     * Marking a package as archived/delisted or regional also migrates it out of `version_history_packages`.
     */
    fun markPackageArchiveClassification(
        context: Context,
        packageName: String,
        isArchivedDelisted: Boolean
    ) {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return
        val appContext = context.applicationContext
        val persist = {
            synchronized(ioLock) {
                ensureArchiveRegionalHydratedLocked(appContext)
                ensureVersionHistoryHydratedLocked(appContext)
                val vhChanged = versionHistoryPackagesCache.remove(pkg)
                if (isArchivedDelisted) {
                    archivedDelistedPackagesCache.add(pkg)
                    regionalPackagesCache.remove(pkg)
                } else {
                    regionalPackagesCache.add(pkg)
                    archivedDelistedPackagesCache.remove(pkg)
                }
                val archivedSnap = archivedDelistedPackagesCache.toSet()
                val regionalSnap = regionalPackagesCache.toSet()
                _archivedDelistedPackages.value = archivedSnap
                _regionalPackages.value = regionalSnap
                if (vhChanged) {
                    _versionHistoryPackages.value = versionHistoryPackagesCache.toSet()
                }
                runCatching {
                    appContext.getSharedPreferences(MANAGED_PREFS_NAME, Context.MODE_PRIVATE)
                        .edit()
                        .putStringSet(KEY_ARCHIVED_DELISTED_PACKAGES, archivedSnap)
                        .putStringSet(KEY_REGIONAL_PACKAGES, regionalSnap)
                        .apply {
                            if (vhChanged) {
                                putStringSet(KEY_VERSION_HISTORY_PACKAGES, versionHistoryPackagesCache.toSet())
                            }
                        }
                        .apply()
                }
            }
        }
        if (isMainThread()) {
            if (isArchivedDelisted) {
                archivedDelistedPackagesCache.add(pkg)
                regionalPackagesCache.remove(pkg)
            } else {
                regionalPackagesCache.add(pkg)
                archivedDelistedPackagesCache.remove(pkg)
            }
            if (versionHistoryPackagesCache.remove(pkg)) {
                _versionHistoryPackages.value = versionHistoryPackagesCache.toSet()
            }
            _archivedDelistedPackages.value = archivedDelistedPackagesCache.toSet()
            _regionalPackages.value = regionalPackagesCache.toSet()
            ioScope.launch { persist() }
        } else {
            persist()
        }
    }

    /**
     * Atomically migrates a legacy package out of `version_history_packages` and records it in
     * either `archived_delisted_packages` (if [isArchivedDelisted]) or `regional_packages`.
     */
    fun reclassifyLegacyVersionHistoryPackage(
        context: Context,
        packageName: String,
        isArchivedDelisted: Boolean
    ) {
        markPackageArchiveClassification(
            context = context,
            packageName = packageName,
            isArchivedDelisted = isArchivedDelisted
        )
    }

    /** Clears archived/regional classification for [packageName] (e.g. on uninstall). */
    fun clearArchiveClassification(context: Context, packageName: String) {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return
        val appContext = context.applicationContext
        val persist = {
            synchronized(ioLock) {
                ensureArchiveRegionalHydratedLocked(appContext)
                val changedA = archivedDelistedPackagesCache.remove(pkg)
                val changedR = regionalPackagesCache.remove(pkg)
                if (changedA || changedR) {
                    val archivedSnap = archivedDelistedPackagesCache.toSet()
                    val regionalSnap = regionalPackagesCache.toSet()
                    _archivedDelistedPackages.value = archivedSnap
                    _regionalPackages.value = regionalSnap
                    runCatching {
                        appContext.getSharedPreferences(MANAGED_PREFS_NAME, Context.MODE_PRIVATE)
                            .edit()
                            .putStringSet(KEY_ARCHIVED_DELISTED_PACKAGES, archivedSnap)
                            .putStringSet(KEY_REGIONAL_PACKAGES, regionalSnap)
                            .apply()
                    }
                }
            }
        }
        if (isMainThread()) {
            archivedDelistedPackagesCache.remove(pkg)
            regionalPackagesCache.remove(pkg)
            _archivedDelistedPackages.value = archivedDelistedPackagesCache.toSet()
            _regionalPackages.value = regionalPackagesCache.toSet()
            ioScope.launch { persist() }
        } else {
            persist()
        }
    }

    /** Prunes uninstalled packages from archived/delisted and regional sets. */
    fun pruneUninstalledArchiveClassifications(context: Context, installedPackages: Set<String>) {
        val appContext = context.applicationContext
        val persist = {
            synchronized(ioLock) {
                ensureArchiveRegionalHydratedLocked(appContext)
                val removedA = archivedDelistedPackagesCache.removeIf { it !in installedPackages }
                val removedR = regionalPackagesCache.removeIf { it !in installedPackages }
                if (removedA || removedR) {
                    val archivedSnap = archivedDelistedPackagesCache.toSet()
                    val regionalSnap = regionalPackagesCache.toSet()
                    _archivedDelistedPackages.value = archivedSnap
                    _regionalPackages.value = regionalSnap
                    runCatching {
                        appContext.getSharedPreferences(MANAGED_PREFS_NAME, Context.MODE_PRIVATE)
                            .edit()
                            .putStringSet(KEY_ARCHIVED_DELISTED_PACKAGES, archivedSnap)
                            .putStringSet(KEY_REGIONAL_PACKAGES, regionalSnap)
                            .apply()
                    }
                }
            }
        }
        if (isMainThread()) {
            ioScope.launch { persist() }
        } else {
            persist()
        }
    }

    fun getArchivedDelistedPackages(context: Context): Set<String> {
        val appContext = context.applicationContext
        if (!archiveRegionalHydrated) {
            if (isMainThread()) {
                ioScope.launch {
                    synchronized(ioLock) { ensureArchiveRegionalHydratedLocked(appContext) }
                }
            } else {
                synchronized(ioLock) { ensureArchiveRegionalHydratedLocked(appContext) }
            }
        }
        return archivedDelistedPackagesCache.toSet()
    }

    fun getRegionalPackages(context: Context): Set<String> {
        val appContext = context.applicationContext
        if (!archiveRegionalHydrated) {
            if (isMainThread()) {
                ioScope.launch {
                    synchronized(ioLock) { ensureArchiveRegionalHydratedLocked(appContext) }
                }
            } else {
                synchronized(ioLock) { ensureArchiveRegionalHydratedLocked(appContext) }
            }
        }
        return regionalPackagesCache.toSet()
    }

    private fun ensureArchiveRegionalHydratedLocked(appContext: Context) {
        if (archiveRegionalHydrated) return
        val prefs = runCatching {
            appContext.getSharedPreferences(MANAGED_PREFS_NAME, Context.MODE_PRIVATE)
        }.getOrNull()
        val storedArchived = prefs?.getStringSet(KEY_ARCHIVED_DELISTED_PACKAGES, emptySet())?.toSet().orEmpty()
        val storedRegional = prefs?.getStringSet(KEY_REGIONAL_PACKAGES, emptySet())?.toSet().orEmpty()
        archivedDelistedPackagesCache.addAll(storedArchived)
        regionalPackagesCache.addAll(storedRegional - storedArchived)
        _archivedDelistedPackages.value = archivedDelistedPackagesCache.toSet()
        _regionalPackages.value = regionalPackagesCache.toSet()
        archiveRegionalHydrated = true
    }

    private fun ensureConflictHydratedLocked(appContext: Context) {
        if (conflictHydrated) return
        val stored = runCatching {
            appContext.getSharedPreferences(MANAGED_PREFS_NAME, Context.MODE_PRIVATE)
                .getStringSet(KEY_SIGNATURE_CONFLICT_PACKAGES, emptySet())
                ?.toSet()
        }.getOrNull().orEmpty()
        signatureConflictPackagesCache.addAll(stored)
        conflictHydrated = true
    }

    private fun ensureVersionHistoryHydratedLocked(appContext: Context) {
        if (versionHistoryHydrated) return
        val stored = runCatching {
            appContext.getSharedPreferences(MANAGED_PREFS_NAME, Context.MODE_PRIVATE)
                .getStringSet(KEY_VERSION_HISTORY_PACKAGES, emptySet())
                ?.toSet()
        }.getOrNull().orEmpty()
        versionHistoryPackagesCache.addAll(stored)
        _versionHistoryPackages.value = versionHistoryPackagesCache.toSet()
        versionHistoryHydrated = true
    }

    private fun ensureManagedHydratedLocked(appContext: Context) {
        if (managedHydrated) return
        val stored = runCatching {
            appContext.getSharedPreferences(MANAGED_PREFS_NAME, Context.MODE_PRIVATE)
                .getStringSet(KEY_MANAGED_PACKAGES, emptySet())
                ?.toSet()
        }.getOrNull().orEmpty()
        managedPackagesCache.addAll(stored)
        managedHydrated = true
    }

    private fun ensureHydrated(appContext: Context) {
        if (cacheHydrated) return
        if (isMainThread()) {
            ioScope.launch {
                synchronized(ioLock) {
                    ensureHydratedLocked(appContext)
                }
            }
            return
        }
        synchronized(ioLock) {
            ensureHydratedLocked(appContext)
        }
    }

    private fun ensureHydratedLocked(appContext: Context) {
        if (cacheHydrated) return
        val loaded = loadFromFile(provenanceFile(appContext))
        loaded.forEach { (pkg, provenance) ->
            cache.putIfAbsent(pkg, provenance)
        }
        cacheHydrated = true
    }

    private fun provenanceFile(appContext: Context): File =
        File(File(appContext.filesDir, CACHE_DIR), FILE_NAME)

    private fun isMainThread(): Boolean = runCatching {
        Looper.myLooper() == Looper.getMainLooper()
    }.getOrDefault(false)

    internal fun normalizeSourceLabel(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return "Mirror"
        return when (trimmed.lowercase(Locale.ROOT)) {
            "play",
            "google play",
            "google_play",
            "googleplay",
            "com.android.vending",
            "play-updates" -> "Google Play"
            "apkpure",
            "apk pure",
            "apk_pure",
            "winudf" -> "APKPure"
            "aptoide" -> "Aptoide"
            "uptodown" -> "Uptodown"
            "apkcombo",
            "apk combo",
            "apk_combo" -> "APKCombo"
            "apkmirror",
            "apk mirror",
            "apk_mirror" -> "APKMirror"
            "izzyondroid",
            "izzysoft" -> "IzzyOnDroid"
            "fdroid",
            "f-droid" -> "F-Droid"
            "github",
            "github releases",
            "github_releases" -> "GitHub"
            "mirror" -> "Mirror"
            else -> trimmed
        }
    }

    /** Maps a normalized [InstallProvenance.sourceLabel] back to its [DownloadSourceId], if any. */
    fun toDownloadSourceId(sourceLabel: String?): DownloadSourceId? {
        val normalized = normalizeSourceLabel(sourceLabel.orEmpty())
        return when (normalized) {
            "Google Play" -> DownloadSourceId.GOOGLE_PLAY
            "APKPure" -> DownloadSourceId.APKPURE
            "Aptoide" -> DownloadSourceId.APTOIDE
            "Uptodown" -> DownloadSourceId.UPTODOWN
            "APKCombo" -> DownloadSourceId.APKCOMBO
            "F-Droid" -> DownloadSourceId.FDROID
            "IzzyOnDroid" -> DownloadSourceId.IZZYONDROID
            "APKMirror" -> DownloadSourceId.APKMIRROR
            else -> null
        }
    }

    internal fun doesProvenanceMatchInstalled(
        provenance: InstallProvenance,
        installedVersionCode: Long,
        installedVersionName: String
    ): Boolean = when {
        provenance.versionCode > 0L && installedVersionCode > 0L ->
            provenance.versionCode == installedVersionCode
        provenance.versionName.isNotBlank() && installedVersionName.isNotBlank() ->
            provenance.versionName == installedVersionName
        else -> true
    }

    internal fun saveToFile(file: File, map: Map<String, InstallProvenance>) {
        runCatching {
            file.parentFile?.mkdirs()
            val items = JsonObject()
            for ((pkg, provenance) in map) {
                if (pkg.isBlank()) continue
                val obj = JsonObject().apply {
                    addProperty("sourceLabel", normalizeSourceLabel(provenance.sourceLabel))
                    addProperty("installedAtMillis", provenance.installedAtMillis)
                    addProperty("versionName", provenance.versionName)
                    addProperty("versionCode", provenance.versionCode)
                }
                items.add(pkg, obj)
            }
            val root = JsonObject().apply {
                add("version", JsonPrimitive(1))
                add("items", items)
            }
            val payload = root.toString()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(payload, Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(payload, Charsets.UTF_8)
                runCatching { tmp.delete() }
            }
        }
    }

    internal fun loadFromFile(file: File): Map<String, InstallProvenance> {
        if (!file.exists() || !file.isFile) return emptyMap()
        return runCatching {
            val parsed = JsonParser.parseString(file.readText(Charsets.UTF_8))
            if (!parsed.isJsonObject) return@runCatching emptyMap()
            val root = parsed.asJsonObject
            val items = root.getAsJsonObject("items") ?: root
            val out = LinkedHashMap<String, InstallProvenance>()
            for ((pkg, element) in items.entrySet()) {
                if (pkg == "version" || !element.isJsonObject) continue
                val obj = element.asJsonObject
                val sourceLabel = obj.get("sourceLabel")
                    ?.takeIf { it.isJsonPrimitive }
                    ?.asString
                    .orEmpty()
                val installedAtMillis = obj.get("installedAtMillis")
                    ?.takeIf { it.isJsonPrimitive }
                    ?.runCatching { asLong }
                    ?.getOrDefault(0L)
                    ?: 0L
                val versionName = obj.get("versionName")
                    ?.takeIf { it.isJsonPrimitive }
                    ?.asString
                    .orEmpty()
                val versionCode = obj.get("versionCode")
                    ?.takeIf { it.isJsonPrimitive }
                    ?.runCatching { asLong }
                    ?.getOrDefault(0L)
                    ?: 0L
                if (pkg.isNotBlank() && sourceLabel.isNotBlank()) {
                    out[pkg] = InstallProvenance(
                        sourceLabel = normalizeSourceLabel(sourceLabel),
                        installedAtMillis = installedAtMillis,
                        versionName = versionName,
                        versionCode = versionCode
                    )
                }
            }
            out
        }.getOrDefault(emptyMap())
    }

    internal fun resetForTesting() {
        synchronized(ioLock) {
            cache.clear()
            managedPackagesCache.clear()
            versionHistoryPackagesCache.clear()
            signatureConflictPackagesCache.clear()
            archivedDelistedPackagesCache.clear()
            regionalPackagesCache.clear()
            _versionHistoryPackages.value = emptySet()
            _archivedDelistedPackages.value = emptySet()
            _regionalPackages.value = emptySet()
            cacheHydrated = false
            managedHydrated = false
            versionHistoryHydrated = false
            conflictHydrated = false
            archiveRegionalHydrated = false
        }
    }
}
