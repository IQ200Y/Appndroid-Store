package com.ios27.appstore.data.remote

import retrofit2.http.GET

/**
 * Primary catalog source: the IzzyOnDroid F-Droid repository index.
 *
 * The real index-v1.json structure is:
 *   {
 *     "repo":      { "name": ..., "timestamp": ..., ... },
 *     "apps":      { "<packageName>": { name, summary, description, icon,
 *                                       categories, screenshots, changelogs, ... } },
 *     "packages":  { "<packageName>": [ { versionName, versionCode, apkName,
 *                                         hash, size, permissions, ... }, ... ] }
 *   }
 *
 * All DTO fields are nullable on purpose: Gson bypasses Kotlin constructors, so
 * default values in a data class are NOT applied to missing JSON keys. The mapping
 * code in DefaultAppRepository coalesces nulls explicitly.
 */
interface FdroidApi {

    @GET("index-v1.json")
    suspend fun getIndex(): FdroidIndex

    companion object {
        const val BASE_URL = "https://apt.izzysoft.de/fdroid/repo/"
    }
}

data class FdroidIndex(
    val repo: FdroidRepo? = null,
    val apps: Map<String, FdroidApp>? = null,
    val packages: Map<String, List<FdroidPackage>>? = null
)

data class FdroidRepo(
    val name: String? = null,
    val url: String? = null,
    val timestamp: Long? = null,
    val version: Int? = null
)

data class FdroidApp(
    val packageName: String? = null,
    val name: String? = null,
    val summary: String? = null,
    val description: String? = null,
    val icon: String? = null,
    val authorName: String? = null,
    val authorEmail: String? = null,
    val license: String? = null,
    val sourceCode: String? = null,
    // Any? because some index schema versions encode these as flat string arrays
    // while others use nested objects. DefaultAppRepository.asStringList() handles both.
    val categories: Any? = null,
    val screenshots: Any? = null,
    val suggestedVersionName: String? = null,
    val suggestedVersionCode: String? = null,
    val changelogs: Map<String, String>? = null
)

data class FdroidPackage(
    val versionName: String? = null,
    val versionCode: Long? = null,
    val apkName: String? = null,
    val hash: String? = null,
    val hashType: String? = null,
    val size: Long? = null,
    val added: Long? = null,
    val permissions: Any? = null,
    val sdkVersion: Int? = null,
    val minSdkVersion: Int? = null
)
