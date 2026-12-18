package com.ios27.appstore.data.availability

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

enum class WatchStatus {
    WAITING,
    AVAILABLE
}

@Immutable
data class WatchedAppEntry(
    val packageName: String,
    val appName: String,
    val developer: String,
    val iconUrl: String,
    val addedAtMs: Long,
    val lastCheckedAtMs: Long = 0L,
    val initialVersionCode: Long = 0L,
    val status: WatchStatus = WatchStatus.WAITING,
    val notifiedAtMs: Long? = null
)

/**
 * Isolated persistent local store for watched unreleased/unavailable apps.
 * Uses dedicated SharedPreferences (`app_availability_watchlist`) serialized as JSON.
 */
object AppAvailabilityWatchlistStore {

    private const val PREFS_NAME = "app_availability_watchlist"
    private const val KEY_ENTRIES_JSON = "entries_json"
    private const val KEY_BG_CHECKS_ENABLED = "background_checks_enabled"

    private val lock = Any()
    @Volatile
    private var initialized = false
    @Volatile
    private var prefs: SharedPreferences? = null

    private val _entries = MutableStateFlow<List<WatchedAppEntry>>(emptyList())
    val entries: StateFlow<List<WatchedAppEntry>> = _entries.asStateFlow()

    private val _backgroundChecksEnabled = MutableStateFlow(true)
    val backgroundChecksEnabled: StateFlow<Boolean> = _backgroundChecksEnabled.asStateFlow()

    fun init(context: Context) {
        if (initialized) return
        synchronized(lock) {
            if (initialized) return
            val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs = sp
            _backgroundChecksEnabled.value = sp.getBoolean(KEY_BG_CHECKS_ENABLED, true)
            _entries.value = deserializeEntries(sp.getString(KEY_ENTRIES_JSON, null))
            initialized = true
        }
    }

    private fun ensurePrefs(context: Context): SharedPreferences {
        init(context)
        return prefs ?: context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun addOrUpdate(context: Context, entry: WatchedAppEntry) {
        val pkg = entry.packageName.trim()
        if (pkg.isEmpty()) return
        synchronized(lock) {
            val sp = ensurePrefs(context)
            val current = _entries.value.toMutableList()
            val idx = current.indexOfFirst { it.packageName == pkg }
            if (idx >= 0) {
                val prev = current[idx]
                current[idx] = prev.copy(
                    appName = entry.appName.ifBlank { prev.appName },
                    developer = entry.developer.ifBlank { prev.developer },
                    iconUrl = entry.iconUrl.ifBlank { prev.iconUrl }
                )
            } else {
                current.add(entry.copy(packageName = pkg))
            }
            persistLocked(sp, current)
        }
        AppAvailabilityScheduler.sync(context)
    }

    fun remove(context: Context, packageName: String) {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return
        synchronized(lock) {
            val sp = ensurePrefs(context)
            val current = _entries.value.filterNot { it.packageName == pkg }
            if (current.size != _entries.value.size) {
                persistLocked(sp, current)
            }
        }
        AppAvailabilityScheduler.sync(context)
    }

    fun isWatched(context: Context, packageName: String): Boolean {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return false
        init(context)
        return _entries.value.any { it.packageName == pkg }
    }

    fun markChecked(
        context: Context,
        packageName: String,
        nowMs: Long,
        isAvailable: Boolean
    ): WatchedAppEntry? {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return null
        var updated: WatchedAppEntry? = null
        synchronized(lock) {
            val sp = ensurePrefs(context)
            val current = _entries.value.toMutableList()
            val idx = current.indexOfFirst { it.packageName == pkg }
            if (idx >= 0) {
                val prev = current[idx]
                val nextStatus = if (isAvailable) WatchStatus.AVAILABLE else prev.status
                val next = prev.copy(
                    lastCheckedAtMs = nowMs,
                    status = nextStatus
                )
                current[idx] = next
                updated = next
                persistLocked(sp, current)
            }
        }
        return updated
    }

    fun markNotified(context: Context, packageName: String, nowMs: Long) {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return
        synchronized(lock) {
            val sp = ensurePrefs(context)
            val current = _entries.value.toMutableList()
            val idx = current.indexOfFirst { it.packageName == pkg }
            if (idx >= 0) {
                current[idx] = current[idx].copy(notifiedAtMs = nowMs)
                persistLocked(sp, current)
            }
        }
    }

    fun setBackgroundChecksEnabled(context: Context, enabled: Boolean) {
        synchronized(lock) {
            val sp = ensurePrefs(context)
            _backgroundChecksEnabled.value = enabled
            sp.edit().putBoolean(KEY_BG_CHECKS_ENABLED, enabled).apply()
        }
        AppAvailabilityScheduler.sync(context)
    }

    private fun persistLocked(sp: SharedPreferences, list: List<WatchedAppEntry>) {
        _entries.value = list
        sp.edit().putString(KEY_ENTRIES_JSON, serializeEntries(list)).apply()
    }

    private fun serializeEntries(list: List<WatchedAppEntry>): String {
        val arr = JSONArray()
        for (entry in list) {
            val obj = JSONObject()
            obj.put("packageName", entry.packageName)
            obj.put("appName", entry.appName)
            obj.put("developer", entry.developer)
            obj.put("iconUrl", entry.iconUrl)
            obj.put("addedAtMs", entry.addedAtMs)
            obj.put("lastCheckedAtMs", entry.lastCheckedAtMs)
            obj.put("initialVersionCode", entry.initialVersionCode)
            obj.put("status", entry.status.name)
            if (entry.notifiedAtMs != null) {
                obj.put("notifiedAtMs", entry.notifiedAtMs)
            }
            arr.put(obj)
        }
        return arr.toString()
    }

    private fun deserializeEntries(raw: String?): List<WatchedAppEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val out = ArrayList<WatchedAppEntry>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val pkg = obj.optString("packageName").trim()
                if (pkg.isEmpty()) continue
                val statusName = obj.optString("status", WatchStatus.WAITING.name)
                val status = runCatching { WatchStatus.valueOf(statusName) }
                    .getOrDefault(WatchStatus.WAITING)
                val notifiedAtMs = if (obj.has("notifiedAtMs") && !obj.isNull("notifiedAtMs")) {
                    obj.optLong("notifiedAtMs", -1L).takeIf { it > 0L }
                } else {
                    null
                }
                out.add(
                    WatchedAppEntry(
                        packageName = pkg,
                        appName = obj.optString("appName", pkg).ifBlank { pkg },
                        developer = obj.optString("developer", ""),
                        iconUrl = obj.optString("iconUrl", ""),
                        addedAtMs = obj.optLong("addedAtMs", 0L),
                        lastCheckedAtMs = obj.optLong("lastCheckedAtMs", 0L),
                        initialVersionCode = obj.optLong("initialVersionCode", 0L),
                        status = status,
                        notifiedAtMs = notifiedAtMs
                    )
                )
            }
            out
        }.getOrDefault(emptyList())
    }
}
