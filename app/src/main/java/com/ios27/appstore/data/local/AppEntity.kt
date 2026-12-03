package com.ios27.appstore.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Room representation of [com.ios27.appstore.data.model.AppInfo].
 *
 * Every AppInfo field is persisted. JSON-array fields use [Converters];
 * installState is stored by enum name and mapped back defensively in the
 * repository. Additive metadata fields default so old construction sites remain
 * source-compatible.
 */
@Entity(tableName = "apps")
data class AppEntity(
    @PrimaryKey val packageName: String,
    val name: String,
    val developer: String,
    val iconUrl: String?,
    val featuredImageUrl: String?,
    val featureGraphicUrl: String? = null,
    val screenshots: List<String>,
    val summary: String,
    val description: String,
    val changelog: String,
    val versionName: String,
    val versionCode: Long,
    val sizeBytes: Long,
    val rating: Float,
    val ratingCount: Long,
    val category: String,
    val ageRating: String,
    val chartRank: Int,
    val languages: String,
    val permissions: List<String>,
    val apkUrl: String?,
    val apkName: String,
    val source: String,
    val updatedAt: Long,
    val isInstalled: Boolean,
    val installState: String,
    // ---- additive real metadata (addendum v2) ----
    val githubStars: Long = 0L,
    val githubForks: Long = 0L,
    val downloadCount: Long = 0L,
    val hasRealRatings: Boolean = false,
    val ratingHistogram: List<Int> = emptyList(),
    val reviews: List<com.ios27.appstore.data.model.AppReview> = emptyList(),
    val metadataSource: String = "",
    // ---- real Google Play pricing (additive, defaulted) ----
    val isFree: Boolean = true,
    val formattedPrice: String? = null,
    val originalPrice: String? = null,
    val containsAds: Boolean? = null,
    val offersIap: Boolean? = null
)
