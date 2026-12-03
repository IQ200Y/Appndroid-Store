package com.ios27.appstore.data.remote.play

/**
 * Thin, transport-agnostic contract for the Google Play catalog surface used by this app.
 *
 * This abstraction deliberately knows nothing about `gplayapi` model types (`App`, `Review`,
 * `AppFile`) or the app's domain [com.ios27.appstore.data.model.AppInfo]. Cell 4/5 own the
 * concrete implementation that maps gplayapi responses into the DTOs below, and a later layer
 * maps these DTOs into `AppInfo`. Keeping the two mappings separate means the domain model is
 * never forced to carry Play-only fields.
 *
 * Every method is a `suspend` call that may throw; callers normally invoke them through
 * [PlayAuthManager.withRetry] so a 401/429 transparently re-mints the anonymous session.
 * An implementation may return an empty list when an endpoint is unavailable to anonymous
 * sessions — see the capability note on `PlayClient.supports`: only app details and delivery
 * are reachable without a signed-in account.
 */
interface PlaySource {

    /** Top-chart apps. [category] is a Play `ContentType.value` or a subcategory id; [type]
     * is a `TopChartType` wire value such as `apps_topselling_free`. */
    suspend fun charts(category: String, type: String): List<AppData>

    /** Apps from one of Play's navigation streams. [type] is a `StreamType.value` (for example
     * `getHomeStream`), [contentType] a `ContentType.value` or blank for all content. */
    suspend fun stream(type: String, contentType: String): List<AppData>

    /** Apps from Play's "Editor's Choice" stream. [contentType] is a `ContentType.value` or
     * blank for every category. */
    suspend fun editorsChoice(contentType: String): List<AppData>

    /** Category names for a `ContentType.value` (for example `APPLICATION` / `GAME`). */
    suspend fun categories(contentType: String): List<String>

    /** First page of search results for a free-text [query]. */
    suspend fun search(query: String): List<AppData>

    /** Search-box autocomplete strings for a partial [query]. */
    suspend fun suggestions(query: String): List<String>

    /** Full details for one package, or `null` when Play does not know it. */
    suspend fun details(packageName: String): AppData?

    /** User reviews for one package. */
    suspend fun reviews(packageName: String): List<ReviewData>

    /** Installable files for one version. [offerType] is Play's `ot` value (`1` for a normal
     * free or owned-paid app). */
    suspend fun delivery(packageName: String, versionCode: Long, offerType: Int): List<FileData>

    companion object {
        const val CONTENT_TYPE_APPLICATION = "APPLICATION"
        const val CONTENT_TYPE_GAME = "GAME"
        const val CONTENT_TYPE_FAMILY = "FAMILY"

        const val CHART_TOP_SELLING_FREE = "apps_topselling_free"
        const val CHART_TOP_SELLING_PAID = "apps_topselling_paid"
        const val CHART_TOP_GROSSING = "apps_topgrossing"
        const val CHART_MOVERS_SHAKERS = "apps_movers_shakers"

        const val STREAM_HOME = "getHomeStream"
        const val STREAM_EDITOR_CHOICE = "getAppsEditorsChoiceStream"
        const val STREAM_TOP_CHART = "topChartsStream"
        const val STREAM_PREMIUM_GAMES = "getAppsPremiumGameStream"

        const val OFFER_TYPE_NORMAL = 1
    }
}

/** Play app metadata in a form free of gplayapi and domain types. */
data class AppData(
    val packageName: String = "",
    val name: String = "",
    val developer: String = "",
    val iconUrl: String? = null,
    val featuredImageUrl: String? = null,
    val featureGraphicUrl: String? = null,
    val screenshots: List<String> = emptyList(),
    val summary: String = "",
    val description: String = "",
    val changelog: String = "",
    val versionName: String = "",
    val versionCode: Long = 0L,
    val sizeBytes: Long = 0L,
    val rating: Float = 0f,
    val ratingCount: Long = 0L,
    val category: String = "",
    val ageRating: String = "",
    val installs: String = "",
    val free: Boolean = true,
    val price: String = "",
    val containsAds: Boolean = false,
    val offersIap: Boolean = false,
    val updatedAt: Long = 0L,
    val chartRank: Int = 0
)

/**
 * One page of mapped Play listings plus the opaque cursor for the next page.
 * [nextPageToken] encodes a gplayapi BundleCursor / ClusterCursor as
 * `kind\u0001id\u0001nextPageUrl` via [PlayPageToken].
 */
data class PlayPaged(
    val listings: List<PlayListing> = emptyList(),
    val nextPageToken: String? = null
)

/** Opaque cursor codec — keeps pagination tokens free of gplayapi types. */
object PlayPageToken {
    private const val SEP = "\u0001"

    fun encode(kind: String, id: String, url: String): String =
        listOf(kind, id, url).joinToString(SEP)

    fun decode(raw: String?): Triple<String, String, String>? {
        if (raw.isNullOrBlank()) return null
        val parts = raw.split(SEP, limit = 3)
        if (parts.size != 3 || parts[2].isBlank()) return null
        return Triple(parts[0], parts[1], parts[2])
    }
}

/** One user review, mapped from a gplayapi `Review`. */
data class ReviewData(
    val id: String = "",
    val author: String = "",
    val authorImageUrl: String? = null,
    val rating: Float = 0f,
    val title: String = "",
    val body: String = "",
    val date: String = "",
    val helpfulCount: Int = 0,
    val developerReply: String? = null
)

/**
 * One file from a gplayapi delivery: an installable APK/split, or an OBB
 * expansion file.
 *
 * [obbType] distinguishes them without changing the transport-agnostic shape of
 * this DTO: `-1` = APK (base or split, the existing behaviour), `0` = main OBB,
 * `1` = patch OBB. gplayapi's `DeliveryMapper` maps
 * `AndroidAppDeliveryData.getAdditionalFileList()` entries into
 * `AppFile.Type.OBB` / `AppFile.Type.PATCH` with their own `versionCode` and
 * `sha1`, so the exact values reported by the delivery are preserved here.
 */
data class FileData(
    val name: String = "",
    val url: String = "",
    val sizeBytes: Long = 0L,
    val versionCode: Long = 0L,
    val sha1: String = "",
    val sha256: String = "",
    val isSplit: Boolean = false,
    val splitName: String? = null,
    val downloadCookie: String? = null,
    val obbType: Int = -1
) {
    /** True for a main/patch OBB expansion file (never fed to PackageInstaller). */
    val isObb: Boolean get() = obbType >= 0
}
