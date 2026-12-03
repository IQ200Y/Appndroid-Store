package com.ios27.appstore.data.remote

import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Streaming

/**
 * Secondary catalog adapter — clean, self-contained and extensible.
 *
 * Design: this is a generic adapter for any *F-Droid-compatible JSON index* that
 * exposes the same three top-level keys (repo / apps / packages). It is
 * intentionally declared with its OWN DTOs and its OWN Retrofit base URL so it can
 * be merged into the primary list without coupling to [FdroidApi].
 *
 * Default endpoint: the official F-Droid repository index at
 * https://f-droid.org/repo/index-v1.json — real open-source Android build
 * metadata (real package names, real APK names/hashes/sizes, real categories).
 *
 * Extending it: point BASE_URL at any other compatible repo (or replace the DTOs
 * below with a different JSON shape and adapt the mapping in
 * DefaultAppRepository.fetchSecondary()) — no other layer needs to change.
 *
 * As with [FdroidApi], DTO fields are nullable because Gson does not run Kotlin
 * constructor defaults for missing keys.
 */
interface CatalogApi {

    @GET("index-v1.json")
    suspend fun getCatalog(): CatalogIndex

    /**
     * Streaming endpoint for real `index-v1.json` indexes (where `apps` may be
     * either an array or a map and the payload is tens of MB).
     */
    @Streaming
    @GET("index-v1.json")
    suspend fun getCatalogStream(): Response<ResponseBody>

    companion object {
        const val BASE_URL = "https://f-droid.org/repo/"
    }
}

data class CatalogIndex(
    val repo: CatalogRepo? = null,
    val apps: Map<String, CatalogApp>? = null,
    val packages: Map<String, List<CatalogPackage>>? = null
)

data class CatalogRepo(
    val name: String? = null,
    val timestamp: Long? = null
)

data class CatalogApp(
    val packageName: String? = null,
    val name: String? = null,
    val summary: String? = null,
    val description: String? = null,
    val icon: String? = null,
    val authorName: String? = null,
    val license: String? = null,
    val sourceCode: String? = null,
    // Any? for the same schema-variance reason as FdroidApp.
    val categories: Any? = null,
    val screenshots: Any? = null,
    val suggestedVersionName: String? = null,
    val suggestedVersionCode: String? = null,
    val changelogs: Map<String, String>? = null
)

data class CatalogPackage(
    val versionName: String? = null,
    val versionCode: Long? = null,
    val apkName: String? = null,
    val hash: String? = null,
    val size: Long? = null,
    val added: Long? = null,
    val permissions: Any? = null
)
