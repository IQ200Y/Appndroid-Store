package com.ios27.appstore.data.repos

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Lightweight version metadata entry recorded for a verified purchased paid app.
 * Never stores temporary Play download URLs, auth tokens, or APK files.
 */
data class RecordedPurchasedVersion(
    val packageName: String,
    val versionCode: Long,
    val versionName: String,
    val releaseDateMillis: Long? = null,
    val recordedAtMillis: Long = System.currentTimeMillis(),
    val sizeBytes: Long? = null
)

/**
 * Thread-safe, Room-free local ledger storing observed Google Play version codes
 * for verified purchased paid apps and games in `context.filesDir`.
 */
object PurchasedVersionHistoryStore {
    private const val FILE_NAME = "purchased_version_history.json"
    private const val MAX_ENTRIES_PER_PACKAGE = 30

    private val mutex = Mutex()

    @Volatile
    private var loaded = false

    private val entriesByPackage = LinkedHashMap<String, MutableList<RecordedPurchasedVersion>>()

    suspend fun recordVersion(
        context: Context,
        packageName: String,
        versionCode: Long,
        versionName: String,
        releaseDateMillis: Long? = null,
        sizeBytes: Long? = null
    ) = withContext(Dispatchers.IO) {
        val pkg = packageName.trim()
        if (pkg.isEmpty() || versionCode <= 0L) return@withContext
        val cleanName = versionName.trim().ifEmpty { versionCode.toString() }
        val cleanRelease = releaseDateMillis?.takeIf { it > 0L }
        val cleanSize = sizeBytes?.takeIf { it > 0L }
        val now = System.currentTimeMillis()
        val appContext = context.applicationContext

        mutex.withLock {
            ensureLoadedLocked(appContext)
            val list = entriesByPackage.getOrPut(pkg) { mutableListOf() }
            val existingIdx = list.indexOfFirst { it.versionCode == versionCode }
            val changed = if (existingIdx >= 0) {
                val existing = list[existingIdx]
                val merged = existing.copy(
                    versionName = if (existing.versionName.isBlank() || existing.versionName == versionCode.toString()) {
                        cleanName
                    } else {
                        existing.versionName
                    },
                    releaseDateMillis = existing.releaseDateMillis ?: cleanRelease,
                    sizeBytes = existing.sizeBytes ?: cleanSize
                )
                if (merged != existing) {
                    list[existingIdx] = merged
                    true
                } else {
                    false
                }
            } else {
                list.add(
                    RecordedPurchasedVersion(
                        packageName = pkg,
                        versionCode = versionCode,
                        versionName = cleanName,
                        releaseDateMillis = cleanRelease,
                        recordedAtMillis = now,
                        sizeBytes = cleanSize
                    )
                )
                true
            }
            if (changed) {
                list.sortByDescending { it.versionCode }
                if (list.size > MAX_ENTRIES_PER_PACKAGE) {
                    list.subList(MAX_ENTRIES_PER_PACKAGE, list.size).clear()
                }
                persistLocked(appContext)
            }
        }
    }

    suspend fun getRecordedVersions(
        context: Context,
        packageName: String
    ): List<RecordedPurchasedVersion> = withContext(Dispatchers.IO) {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return@withContext emptyList()
        val appContext = context.applicationContext
        mutex.withLock {
            ensureLoadedLocked(appContext)
            entriesByPackage[pkg]?.sortedByDescending { it.versionCode }.orEmpty()
        }
    }

    /**
     * Snapshots an already-installed owned paid app from PackageManager so its current
     * version is preserved before a newer Google Play update arrives.
     */
    suspend fun snapshotInstalledIfOwned(
        context: Context,
        packageName: String
    ) = withContext(Dispatchers.IO) {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return@withContext
        val appContext = context.applicationContext
        val info = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appContext.packageManager.getPackageInfo(
                    pkg,
                    PackageManager.PackageInfoFlags.of(0L)
                )
            } else {
                @Suppress("DEPRECATION")
                appContext.packageManager.getPackageInfo(pkg, 0)
            }
        } catch (_: Throwable) {
            null
        } ?: return@withContext

        val vc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
        if (vc <= 0L) return@withContext

        val vName = info.versionName.orEmpty().trim().ifEmpty { vc.toString() }
        val updatedAt = info.lastUpdateTime.takeIf { it > 0L }
        val apkSize = runCatching {
            val sourceDir = info.applicationInfo?.sourceDir
            if (!sourceDir.isNullOrBlank()) File(sourceDir).length().takeIf { it > 0L } else null
        }.getOrNull()

        recordVersion(
            context = appContext,
            packageName = pkg,
            versionCode = vc,
            versionName = vName,
            releaseDateMillis = updatedAt,
            sizeBytes = apkSize
        )
    }

    private fun ensureLoadedLocked(context: Context) {
        if (loaded) return
        loaded = true
        entriesByPackage.clear()
        val file = File(context.filesDir, FILE_NAME)
        if (!file.exists() || file.length() <= 0L) return
        runCatching {
            val raw = file.readText(Charsets.UTF_8)
            if (raw.isBlank()) return
            val root = JSONObject(raw)
            val packagesObj = root.optJSONObject("packages") ?: return
            val keys = packagesObj.keys()
            while (keys.hasNext()) {
                val pkg = keys.next().trim()
                if (pkg.isEmpty()) continue
                val arr = packagesObj.optJSONArray(pkg) ?: continue
                val parsed = mutableListOf<RecordedPurchasedVersion>()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val vc = obj.optLong("versionCode", 0L)
                    if (vc <= 0L) continue
                    val vName = obj.optString("versionName", "").trim().ifEmpty { vc.toString() }
                    val rel = if (obj.has("releaseDateMillis") && !obj.isNull("releaseDateMillis")) {
                        obj.optLong("releaseDateMillis", 0L).takeIf { it > 0L }
                    } else null
                    val rec = obj.optLong("recordedAtMillis", 0L).takeIf { it > 0L }
                        ?: System.currentTimeMillis()
                    val size = if (obj.has("sizeBytes") && !obj.isNull("sizeBytes")) {
                        obj.optLong("sizeBytes", 0L).takeIf { it > 0L }
                    } else null
                    parsed.add(
                        RecordedPurchasedVersion(
                            packageName = pkg,
                            versionCode = vc,
                            versionName = vName,
                            releaseDateMillis = rel,
                            recordedAtMillis = rec,
                            sizeBytes = size
                        )
                    )
                }
                if (parsed.isNotEmpty()) {
                    parsed.sortByDescending { it.versionCode }
                    if (parsed.size > MAX_ENTRIES_PER_PACKAGE) {
                        parsed.subList(MAX_ENTRIES_PER_PACKAGE, parsed.size).clear()
                    }
                    entriesByPackage[pkg] = parsed
                }
            }
        }
    }

    private fun persistLocked(context: Context) {
        val packagesObj = JSONObject()
        for ((pkg, list) in entriesByPackage) {
            if (list.isEmpty()) continue
            val arr = JSONArray()
            for (entry in list) {
                arr.put(
                    JSONObject().apply {
                        put("versionCode", entry.versionCode)
                        put("versionName", entry.versionName)
                        if (entry.releaseDateMillis != null) {
                            put("releaseDateMillis", entry.releaseDateMillis)
                        }
                        put("recordedAtMillis", entry.recordedAtMillis)
                        if (entry.sizeBytes != null) {
                            put("sizeBytes", entry.sizeBytes)
                        }
                    }
                )
            }
            packagesObj.put(pkg, arr)
        }
        val root = JSONObject().apply {
            put("version", 1)
            put("packages", packagesObj)
        }
        val target = File(context.filesDir, FILE_NAME)
        val tmp = File(context.filesDir, "$FILE_NAME.tmp")
        runCatching {
            tmp.writeText(root.toString(), Charsets.UTF_8)
            if (target.exists() && !target.delete()) {
                // Fallback overwrite if rename cannot replace on older filesystems.
                target.writeText(root.toString(), Charsets.UTF_8)
                tmp.delete()
            } else if (!tmp.renameTo(target)) {
                target.writeText(root.toString(), Charsets.UTF_8)
                tmp.delete()
            }
        }.onFailure {
            runCatching { if (tmp.exists()) tmp.delete() }
        }
    }
}
