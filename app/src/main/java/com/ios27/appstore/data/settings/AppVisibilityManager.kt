package com.ios27.appstore.data.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Immutable
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.cleanDisplayName
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

@Immutable
data class FilteredAppEntry(
    val packageName: String,
    val title: String,
    val iconUrl: String? = null,
    val timestampMs: Long = 0L
)

@Immutable
data class AppVisibilityState(
    val hiddenApps: List<FilteredAppEntry> = emptyList(),
    val mutedApps: List<FilteredAppEntry> = emptyList()
) {
    val hiddenPackages: Set<String> = hiddenApps.mapTo(HashSet(hiddenApps.size)) { it.packageName }
    val mutedPackages: Set<String> = mutedApps.mapTo(HashSet(mutedApps.size)) { it.packageName }
    val totalCount: Int get() = hiddenApps.size + mutedApps.size

    fun isHidden(packageName: String): Boolean = packageName in hiddenPackages

    fun isMuted(packageName: String): Boolean = packageName in mutedPackages

    fun isExcludedFromDiscovery(packageName: String): Boolean =
        packageName in hiddenPackages || packageName in mutedPackages

    fun filterDiscovery(apps: List<AppInfo>): List<AppInfo> {
        if (hiddenPackages.isEmpty() && mutedPackages.isEmpty()) return apps
        return apps.filterNot { isExcludedFromDiscovery(it.packageName) }
    }

    inline fun <T> filterDiscoveryBy(
        items: List<T>,
        crossinline appSelector: (T) -> AppInfo
    ): List<T> {
        if (hiddenPackages.isEmpty() && mutedPackages.isEmpty()) return items
        return items.filterNot { isExcludedFromDiscovery(appSelector(it).packageName) }
    }

    fun filterSearchResults(apps: List<AppInfo>): List<AppInfo> {
        if (hiddenPackages.isEmpty()) return apps
        return apps.filterNot { isHidden(it.packageName) }
    }
}

/**
 * Persistent reactive store for user-hidden (`hiddenApps`) and muted (`mutedApps`)
 * store entries, backed by SharedPreferences JSON with offline metadata.
 */
object AppVisibilityManager {
    private const val PREFS_NAME = "ios27_app_visibility_v1"
    private const val KEY_HIDDEN_APPS = "hidden_apps_json"
    private const val KEY_MUTED_APPS = "muted_apps_json"
    private const val MAX_ENTRIES = 500

    private val gson = Gson()
    private val listType = object : TypeToken<List<FilteredAppEntry>>() {}.type
    private val lock = Any()
    @Volatile
    private var initialized = false

    private val _state = MutableStateFlow(AppVisibilityState())
    val state: StateFlow<AppVisibilityState> = _state.asStateFlow()

    fun init(context: Context) {
        if (initialized) return
        synchronized(lock) {
            if (initialized) return
            hydrateFromPreferences(prefs(context.applicationContext))
            initialized = true
        }
    }

    internal fun hydrateFromPreferences(prefs: SharedPreferences) {
        synchronized(lock) {
            val hidden = decodeEntries(prefs.getString(KEY_HIDDEN_APPS, null))
            val muted = decodeEntries(prefs.getString(KEY_MUTED_APPS, null))
                .filterNot { entry -> hidden.any { it.packageName == entry.packageName } }
            _state.value = AppVisibilityState(hiddenApps = hidden, mutedApps = muted)
        }
    }

    fun hideApp(context: Context, app: AppInfo) {
        val appContext = context.applicationContext
        init(appContext)
        hideAppInPrefs(prefs(appContext), app)
    }

    internal fun hideAppInPrefs(
        prefs: SharedPreferences,
        app: AppInfo,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val pkg = app.packageName.trim()
        if (pkg.isEmpty()) return
        val entry = FilteredAppEntry(
            packageName = pkg,
            title = cleanDisplayName(app.name).ifBlank { pkg },
            iconUrl = app.iconUrl,
            timestampMs = nowMs
        )
        synchronized(lock) {
            val current = _state.value
            val updatedHidden = (listOf(entry) + current.hiddenApps.filterNot { it.packageName == pkg })
                .take(MAX_ENTRIES)
            val updatedMuted = current.mutedApps.filterNot { it.packageName == pkg }
            commitState(prefs, AppVisibilityState(hiddenApps = updatedHidden, mutedApps = updatedMuted))
        }
    }

    fun muteApp(context: Context, app: AppInfo) {
        val appContext = context.applicationContext
        init(appContext)
        muteAppInPrefs(prefs(appContext), app)
    }

    internal fun muteAppInPrefs(
        prefs: SharedPreferences,
        app: AppInfo,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val pkg = app.packageName.trim()
        if (pkg.isEmpty()) return
        val entry = FilteredAppEntry(
            packageName = pkg,
            title = cleanDisplayName(app.name).ifBlank { pkg },
            iconUrl = app.iconUrl,
            timestampMs = nowMs
        )
        synchronized(lock) {
            val current = _state.value
            val updatedMuted = (listOf(entry) + current.mutedApps.filterNot { it.packageName == pkg })
                .take(MAX_ENTRIES)
            val updatedHidden = current.hiddenApps.filterNot { it.packageName == pkg }
            commitState(prefs, AppVisibilityState(hiddenApps = updatedHidden, mutedApps = updatedMuted))
        }
    }

    fun restoreHidden(context: Context, packageName: String) {
        val appContext = context.applicationContext
        init(appContext)
        restoreHiddenInPrefs(prefs(appContext), packageName)
    }

    internal fun restoreHiddenInPrefs(prefs: SharedPreferences, packageName: String) {
        synchronized(lock) {
            val current = _state.value
            val next = current.hiddenApps.filterNot { it.packageName == packageName }
            if (next.size == current.hiddenApps.size) return
            commitState(prefs, current.copy(hiddenApps = next))
        }
    }

    fun restoreMuted(context: Context, packageName: String) {
        val appContext = context.applicationContext
        init(appContext)
        restoreMutedInPrefs(prefs(appContext), packageName)
    }

    internal fun restoreMutedInPrefs(prefs: SharedPreferences, packageName: String) {
        synchronized(lock) {
            val current = _state.value
            val next = current.mutedApps.filterNot { it.packageName == packageName }
            if (next.size == current.mutedApps.size) return
            commitState(prefs, current.copy(mutedApps = next))
        }
    }

    fun clearAllHidden(context: Context) {
        val appContext = context.applicationContext
        init(appContext)
        clearAllHiddenInPrefs(prefs(appContext))
    }

    internal fun clearAllHiddenInPrefs(prefs: SharedPreferences) {
        synchronized(lock) {
            val current = _state.value
            if (current.hiddenApps.isEmpty()) return
            commitState(prefs, current.copy(hiddenApps = emptyList()))
        }
    }

    fun clearAllMuted(context: Context) {
        val appContext = context.applicationContext
        init(appContext)
        clearAllMutedInPrefs(prefs(appContext))
    }

    internal fun clearAllMutedInPrefs(prefs: SharedPreferences) {
        synchronized(lock) {
            val current = _state.value
            if (current.mutedApps.isEmpty()) return
            commitState(prefs, current.copy(mutedApps = emptyList()))
        }
    }

    internal fun resetForTesting() {
        synchronized(lock) {
            initialized = false
            _state.value = AppVisibilityState()
        }
    }

    private fun commitState(prefs: SharedPreferences, next: AppVisibilityState) {
        _state.value = next
        prefs.edit()
            .putString(KEY_HIDDEN_APPS, gson.toJson(next.hiddenApps))
            .putString(KEY_MUTED_APPS, gson.toJson(next.mutedApps))
            .apply()
    }

    private fun decodeEntries(json: String?): List<FilteredAppEntry> {
        if (json.isNullOrBlank()) return emptyList()
        return runCatching {
            val parsed: List<FilteredAppEntry>? = gson.fromJson(json, listType)
            parsed?.filter { it.packageName.isNotBlank() }.orEmpty()
        }.getOrDefault(emptyList())
    }

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
