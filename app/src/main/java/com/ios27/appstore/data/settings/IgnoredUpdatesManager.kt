package com.ios27.appstore.data.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Immutable
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

@Immutable
data class IgnoredUpdateEntry(
    val packageName: String,
    val title: String,
    val iconUrl: String? = null,
    val timestampMs: Long = 0L
)

/**
 * Persistent per-app update blacklist (`ios27_ignored_updates_v1`), completely independent
 * from [AppVisibilityManager] discovery filters: ignored apps remain visible across Today,
 * Games, Apps, Arcade, and Search, but are excluded from Available Updates, badge counts,
 * Update All, and background Auto-Update.
 */
object IgnoredUpdatesManager {
    private const val PREFS_NAME = "ios27_ignored_updates_v1"
    private const val KEY_IGNORED_ENTRIES = "ignored_update_entries_json"
    private const val MAX_ENTRIES = 500

    private val gson = Gson()
    private val listType = object : TypeToken<List<IgnoredUpdateEntry>>() {}.type
    private val lock = Any()

    @Volatile
    private var initialized = false

    private val _entries = MutableStateFlow<List<IgnoredUpdateEntry>>(emptyList())
    val entries: StateFlow<List<IgnoredUpdateEntry>> = _entries.asStateFlow()

    private val _ignoredPackages = MutableStateFlow<Set<String>>(emptySet())
    val ignoredPackages: StateFlow<Set<String>> = _ignoredPackages.asStateFlow()

    fun init(context: Context) {
        if (initialized) return
        synchronized(lock) {
            if (initialized) return
            hydrateFromPreferences(prefs(context.applicationContext))
            initialized = true
        }
    }

    fun isIgnored(packageName: String): Boolean {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return false
        return pkg in _ignoredPackages.value
    }

    fun ignore(
        context: Context,
        packageName: String,
        title: String = packageName,
        iconUrl: String? = null
    ) {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return
        val appContext = context.applicationContext
        init(appContext)
        ignoreInPrefs(prefs(appContext), pkg, title, iconUrl)
    }

    fun unignore(context: Context, packageName: String) {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return
        val appContext = context.applicationContext
        init(appContext)
        unignoreInPrefs(prefs(appContext), pkg)
    }

    fun clearAll(context: Context) {
        val appContext = context.applicationContext
        init(appContext)
        synchronized(lock) {
            if (_entries.value.isEmpty()) return
            commitState(prefs(appContext), emptyList())
        }
    }

    internal fun hydrateFromPreferences(prefs: SharedPreferences) {
        synchronized(lock) {
            val loaded = decodeEntries(prefs.getString(KEY_IGNORED_ENTRIES, null))
            publishLocked(loaded)
        }
    }

    internal fun ignoreInPrefs(
        prefs: SharedPreferences,
        packageName: String,
        title: String,
        iconUrl: String? = null,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return
        val entry = IgnoredUpdateEntry(
            packageName = pkg,
            title = title.trim().ifBlank { pkg },
            iconUrl = iconUrl?.trim()?.takeIf { it.isNotEmpty() },
            timestampMs = nowMs
        )
        synchronized(lock) {
            val updated = (listOf(entry) + _entries.value.filterNot { it.packageName == pkg })
                .take(MAX_ENTRIES)
            commitState(prefs, updated)
        }
    }

    internal fun unignoreInPrefs(prefs: SharedPreferences, packageName: String) {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return
        synchronized(lock) {
            val current = _entries.value
            val updated = current.filterNot { it.packageName == pkg }
            if (updated.size == current.size) return
            commitState(prefs, updated)
        }
    }

    internal fun resetForTesting() {
        synchronized(lock) {
            initialized = false
            publishLocked(emptyList())
        }
    }

    private fun commitState(prefs: SharedPreferences, next: List<IgnoredUpdateEntry>) {
        publishLocked(next)
        if (next.isEmpty()) {
            prefs.edit().remove(KEY_IGNORED_ENTRIES).apply()
        } else {
            prefs.edit().putString(KEY_IGNORED_ENTRIES, gson.toJson(next)).apply()
        }
    }

    private fun publishLocked(next: List<IgnoredUpdateEntry>) {
        _entries.value = next
        _ignoredPackages.value = next.mapTo(HashSet(next.size)) { it.packageName }
    }

    private fun decodeEntries(raw: String?): List<IgnoredUpdateEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val parsed: List<IgnoredUpdateEntry> = gson.fromJson(raw, listType) ?: emptyList()
            val seen = HashSet<String>(parsed.size)
            parsed.mapNotNull { entry ->
                val pkg = entry.packageName.trim()
                if (pkg.isEmpty() || !seen.add(pkg)) {
                    null
                } else {
                    entry.copy(
                        packageName = pkg,
                        title = entry.title.trim().ifBlank { pkg },
                        iconUrl = entry.iconUrl?.trim()?.takeIf { it.isNotEmpty() }
                    )
                }
            }.take(MAX_ENTRIES)
        }.getOrDefault(emptyList())
    }

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
