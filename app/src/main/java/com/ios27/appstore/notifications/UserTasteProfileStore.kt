package com.ios27.appstore.notifications

import android.content.Context
import android.os.Looper
import android.util.Log
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.isGameOnly
import com.ios27.appstore.data.remote.NetworkModule
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Interaction weight ranking for user taste signals (`INSTALL > DOWNLOAD > VIEW`). */
enum class UserTasteSignalKind(val weight: Double) {
    INSTALL(3.0),
    DOWNLOAD(2.0),
    VIEW(1.0)
}

/** Single recorded interaction with an app or game. */
data class UserTasteSignal(
    val packageName: String,
    val title: String,
    val category: String,
    val isGame: Boolean,
    val kind: UserTasteSignalKind,
    val timestampMs: Long
)

/** Persistent bounded taste profile plus 30-day recommendation cooldown ledger. */
data class UserTasteProfile(
    val signals: List<UserTasteSignal> = emptyList(),
    val alreadyNotifiedTimestamps: Map<String, Long> = emptyMap()
)

/**
 * Atomic JSON store (`filesDir/cache/user_taste_profile_v1.json`) capturing recent
 * app views, downloads, and installs along with recommendation cooldown timestamps.
 */
object UserTasteProfileStore {
    private const val TAG = "UserTasteProfileStore"
    private const val FILE_NAME = "user_taste_profile_v1.json"
    private const val CACHE_SUBDIR = "cache"

    const val MAX_SIGNALS = 60
    const val COOLDOWN_MILLIS = 30L * 24L * 60L * 60L * 1000L
    private const val MAX_COOLDOWN_ENTRIES = 200

    private val lock = Any()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Records a user interaction signal for [app]. Dispatches to [Dispatchers.IO] if
     * invoked from the Android main thread.
     */
    fun recordSignal(
        context: Context,
        app: AppInfo,
        kind: UserTasteSignalKind,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        if (app.packageName.isBlank()) return
        val filesDir = runCatching { context.applicationContext.filesDir }.getOrNull() ?: return
        if (isMainThread()) {
            ioScope.launch {
                recordSignal(filesDir, app, kind, nowMillis)
            }
        } else {
            recordSignal(filesDir, app, kind, nowMillis)
        }
    }

    /** Synchronously records a signal into [filesDir]; call off the main thread. */
    fun recordSignal(
        filesDir: File,
        app: AppInfo,
        kind: UserTasteSignalKind,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val pkg = app.packageName.trim()
        if (pkg.isEmpty()) return
        val isGame = isGameOnly(app) ||
            app.category.trim().startsWith("GAME_", ignoreCase = true) ||
            app.category.trim().equals("GAME", ignoreCase = true)
        val signal = UserTasteSignal(
            packageName = pkg,
            title = app.name.trim().ifBlank { pkg },
            category = app.category.trim(),
            isGame = isGame,
            kind = kind,
            timestampMs = nowMillis
        )
        synchronized(lock) {
            val current = load(filesDir)
            val updated = addSignalToProfile(current, signal, nowMillis)
            save(filesDir, updated)
        }
    }

    /** Records that [packageName] was pushed as a recommendation at [nowMillis]. */
    fun markNotified(
        filesDir: File,
        packageName: String,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return
        synchronized(lock) {
            val current = load(filesDir)
            val pruned = pruneExpiredCooldowns(current.alreadyNotifiedTimestamps, nowMillis).toMutableMap()
            pruned[pkg] = nowMillis
            val bounded = if (pruned.size > MAX_COOLDOWN_ENTRIES) {
                pruned.entries
                    .sortedByDescending { it.value }
                    .take(MAX_COOLDOWN_ENTRIES)
                    .associate { it.key to it.value }
            } else {
                pruned
            }
            save(filesDir, current.copy(alreadyNotifiedTimestamps = bounded))
        }
    }

    /** Loads the persisted [UserTasteProfile] from disk, returning empty state on miss or error. */
    fun load(filesDir: File): UserTasteProfile = synchronized(lock) {
        runCatching {
            val target = storageFile(filesDir)
            if (!target.exists() || !target.isFile) return@runCatching UserTasteProfile()
            val raw = target.readText(Charsets.UTF_8)
            if (raw.isBlank()) return@runCatching UserTasteProfile()
            parseProfileJson(raw)
        }.onFailure { err ->
            runCatching { Log.w(TAG, "Failed loading user taste profile", err) }
        }.getOrDefault(UserTasteProfile())
    }

    /** Atomically writes [profile] to `filesDir/cache/user_taste_profile_v1.json`. */
    fun save(filesDir: File, profile: UserTasteProfile) {
        synchronized(lock) {
            runCatching {
                val cacheDir = File(filesDir, CACHE_SUBDIR).apply { mkdirs() }
                val target = File(cacheDir, FILE_NAME)
                val tmp = File(cacheDir, "$FILE_NAME.tmp")
                tmp.writeText(serializeProfileJson(profile), Charsets.UTF_8)
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
            }.onFailure { err ->
                runCatching { Log.w(TAG, "Failed saving user taste profile", err) }
            }
        }
    }

    /** Merges [signal] into [profile], keeping up to [maxSignals] sorted by recency & weight. */
    internal fun addSignalToProfile(
        profile: UserTasteProfile,
        signal: UserTasteSignal,
        nowMillis: Long = signal.timestampMs,
        maxSignals: Int = MAX_SIGNALS
    ): UserTasteProfile {
        val byPkg = LinkedHashMap<String, UserTasteSignal>(profile.signals.size + 1)
        profile.signals.forEach { existing ->
            if (existing.packageName.isNotBlank()) {
                byPkg[existing.packageName] = existing
            }
        }
        val prev = byPkg[signal.packageName]
        val merged = if (prev == null) {
            signal
        } else {
            val strongerKind = if (signal.kind.weight >= prev.kind.weight) signal.kind else prev.kind
            UserTasteSignal(
                packageName = signal.packageName,
                title = signal.title.ifBlank { prev.title },
                category = signal.category.ifBlank { prev.category },
                isGame = signal.isGame || prev.isGame,
                kind = strongerKind,
                timestampMs = maxOf(signal.timestampMs, prev.timestampMs)
            )
        }
        byPkg[signal.packageName] = merged

        val sorted = byPkg.values
            .sortedWith(
                compareByDescending<UserTasteSignal> { signalRankScore(it, nowMillis) }
                    .thenByDescending { it.timestampMs }
                    .thenByDescending { it.kind.weight }
            )
            .take(maxSignals.coerceAtLeast(1))

        val prunedCooldowns = pruneExpiredCooldowns(profile.alreadyNotifiedTimestamps, nowMillis)
        return UserTasteProfile(
            signals = sorted,
            alreadyNotifiedTimestamps = prunedCooldowns
        )
    }

    /** Returns true when [packageName] was notified within [cooldownMillis] prior to [nowMillis]. */
    internal fun isInCooldown(
        packageName: String,
        alreadyNotifiedTimestamps: Map<String, Long>,
        nowMillis: Long,
        cooldownMillis: Long = COOLDOWN_MILLIS
    ): Boolean {
        val notifiedAt = alreadyNotifiedTimestamps[packageName] ?: return false
        if (notifiedAt <= 0L) return false
        val elapsed = nowMillis - notifiedAt
        return elapsed in 0L until cooldownMillis
    }

    /** Removes entries older than [cooldownMillis] from [alreadyNotifiedTimestamps]. */
    internal fun pruneExpiredCooldowns(
        alreadyNotifiedTimestamps: Map<String, Long>,
        nowMillis: Long,
        cooldownMillis: Long = COOLDOWN_MILLIS
    ): Map<String, Long> = alreadyNotifiedTimestamps.filter { (_, ts) ->
        ts > 0L && (nowMillis - ts) in 0L until cooldownMillis
    }

    /** Infers top normalized categories ordered by weighted user affinity. */
    internal fun preferredCategories(profile: UserTasteProfile, limit: Int = 5): List<String> {
        if (profile.signals.isEmpty() || limit <= 0) return emptyList()
        val scores = HashMap<String, Double>()
        for (sig in profile.signals) {
            val cat = sig.category.trim().uppercase(Locale.US)
            if (cat.isNotEmpty()) {
                scores[cat] = (scores[cat] ?: 0.0) + sig.kind.weight
            }
        }
        return scores.entries
            .sortedByDescending { it.value }
            .take(limit)
            .map { it.key }
    }

    /** Returns weighted ratio of game interactions (`0f..1f`), defaulting to `0.5f` when empty. */
    internal fun gameAffinityRatio(profile: UserTasteProfile): Float {
        if (profile.signals.isEmpty()) return 0.5f
        var gameWeight = 0.0
        var totalWeight = 0.0
        for (sig in profile.signals) {
            totalWeight += sig.kind.weight
            if (sig.isGame) gameWeight += sig.kind.weight
        }
        return if (totalWeight <= 0.0) 0.5f else (gameWeight / totalWeight).toFloat().coerceIn(0f, 1f)
    }

    internal fun serializeProfileJson(profile: UserTasteProfile): String {
        val root = JsonObject().apply {
            add(
                "signals",
                JsonArray().apply {
                    profile.signals.forEach { sig ->
                        add(
                            JsonObject().apply {
                                addProperty("packageName", sig.packageName)
                                addProperty("title", sig.title)
                                addProperty("category", sig.category)
                                addProperty("isGame", sig.isGame)
                                addProperty("kind", sig.kind.name)
                                addProperty("timestampMs", sig.timestampMs)
                            }
                        )
                    }
                }
            )
            add(
                "alreadyNotifiedTimestamps",
                JsonObject().apply {
                    profile.alreadyNotifiedTimestamps.forEach { (pkg, ts) ->
                        addProperty(pkg, ts)
                    }
                }
            )
        }
        return NetworkModule.gson.toJson(root)
    }

    internal fun parseProfileJson(raw: String): UserTasteProfile {
        val root = JsonParser.parseString(raw).asJsonObject
        val signals = root.getAsJsonArray("signals")
            ?.mapNotNull(::parseSignal)
            .orEmpty()
        val cooldowns = LinkedHashMap<String, Long>()
        root.getAsJsonObject("alreadyNotifiedTimestamps")?.entrySet()?.forEach { (pkg, el) ->
            val ts = el.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }
                ?.let { runCatching { it.asLong }.getOrNull() }
            if (pkg.isNotBlank() && ts != null && ts > 0L) {
                cooldowns[pkg] = ts
            }
        }
        return UserTasteProfile(
            signals = signals.take(MAX_SIGNALS),
            alreadyNotifiedTimestamps = cooldowns
        )
    }

    private fun parseSignal(elem: JsonElement): UserTasteSignal? {
        if (!elem.isJsonObject) return null
        val obj = elem.asJsonObject
        val pkg = obj.str("packageName")?.takeIf { it.isNotBlank() } ?: return null
        val kind = obj.str("kind")
            ?.let { raw -> runCatching { UserTasteSignalKind.valueOf(raw) }.getOrNull() }
            ?: UserTasteSignalKind.VIEW
        return UserTasteSignal(
            packageName = pkg,
            title = obj.str("title").orEmpty().ifBlank { pkg },
            category = obj.str("category").orEmpty(),
            isGame = obj.boolOrNull("isGame") ?: false,
            kind = kind,
            timestampMs = obj.longOrNull("timestampMs") ?: 0L
        )
    }

    private fun signalRankScore(signal: UserTasteSignal, nowMillis: Long): Double {
        val ageHours = ((nowMillis - signal.timestampMs).coerceAtLeast(0L)) / 3_600_000.0
        val recencyScore = 240.0 / (1.0 + (ageHours / 24.0))
        return signal.kind.weight * 100.0 + recencyScore
    }

    private fun storageFile(filesDir: File): File = File(File(filesDir, CACHE_SUBDIR), FILE_NAME)

    private fun isMainThread(): Boolean = runCatching {
        val main = Looper.getMainLooper()
        main != null && Looper.myLooper() == main
    }.getOrDefault(false)

    private fun JsonObject.str(key: String): String? {
        val el = get(key) ?: return null
        return if (el.isJsonPrimitive && el.asJsonPrimitive.isString) el.asString else null
    }

    private fun JsonObject.longOrNull(key: String): Long? {
        val el = get(key) ?: return null
        return if (el.isJsonPrimitive && el.asJsonPrimitive.isNumber) {
            runCatching { el.asLong }.getOrNull()
        } else null
    }

    private fun JsonObject.boolOrNull(key: String): Boolean? {
        val el = get(key) ?: return null
        return if (el.isJsonPrimitive && el.asJsonPrimitive.isBoolean) {
            runCatching { el.asBoolean }.getOrNull()
        } else null
    }
}
