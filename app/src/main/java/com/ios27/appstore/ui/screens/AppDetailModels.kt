package com.ios27.appstore.ui.screens

import androidx.compose.runtime.Immutable
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.repos.PaidOwnershipState

enum class ScreenshotOrientation { PORTRAIT, LANDSCAPE, SQUARE, UNKNOWN }

enum class AppCompatibilityState {
    COMPATIBLE,
    INCOMPATIBLE,
    UNKNOWN
}

@Immutable
data class ScreenshotMedia(
    val url: String,
    val fallbackUrl: String = url,
    val nonWebpFallbackUrl: String = fallbackUrl,
    val width: Int = 0,
    val height: Int = 0,
    val orientation: ScreenshotOrientation = ScreenshotOrientation.UNKNOWN,
    val aspectRatio: Float? = if (width > 0 && height > 0) width.toFloat() / height.toFloat() else null
)

@Immutable
data class PromoVideoMedia(
    val videoUrl: String,
    val youtubeVideoId: String? = null,
    val thumbnailUrl: String? = null,
    val aspectRatio: Float = 16f / 9f
)

@Immutable
data class TranslateLanguage(
    val code: String,
    val name: String,
    val nativeName: String,
    val isRtl: Boolean = false
)

@Immutable
data class ReviewTranslationState(
    val reviewId: String,
    val targetLangCode: String,
    val targetLangName: String,
    val isTranslating: Boolean = false,
    val showTranslated: Boolean = true,
    val translatedTitle: String? = null,
    val translatedComment: String? = null,
    val translatedDeveloperReply: String? = null,
    val isRtl: Boolean = false,
    val errorMessage: String? = null
)

@Immutable
data class DetailedReview(
    val id: String,
    val title: String,
    val rating: Int,
    val dateFormatted: String,
    val authorName: String,
    val comment: String,
    val appVersion: String = "",
    val developerReplyText: String? = null,
    val developerReplyDate: String? = null,
    val sourceLabel: String = "Google Play"
)

enum class PrivacyIconType {
    PURCHASES,
    LOCATION,
    CONTACT_INFO,
    USER_CONTENT,
    IDENTIFIERS,
    USAGE_DATA,
    DIAGNOSTICS,
    FINANCIAL_INFO,
    HEALTH_FITNESS,
    SENSITIVE_INFO,
    SECURITY_SHIELD,
    GENERAL_DATA
}

@Immutable
data class PrivacyCategoryItem(
    val label: String,
    val iconType: PrivacyIconType
)

enum class PrivacyCardKind { TRACKING, LINKED, SAFETY_SUMMARY }

@Immutable
data class PrivacySectionData(
    val kind: PrivacyCardKind,
    val title: String,
    val subtitle: String,
    val items: List<PrivacyCategoryItem> = emptyList()
)

@Immutable
data class GenreTag(
    val label: String,
    val feedKey: String
)

@Immutable
data class AppDetailUiState(
    val packageName: String = "",
    val appInfo: AppInfo = AppInfo(packageName = "", name = ""),
    val isInitialLoading: Boolean = true,
    val isEnriching: Boolean = false,
    val isNotFound: Boolean = false,
    val title: String = "",
    val subtitle: String = "",
    val developerName: String = "",
    val developerId: String = "",
    val iconUrl: String? = null,
    val heroBannerUrl: String? = null,
    val hasInAppPurchases: Boolean = false,
    val offersIap: Boolean? = null,
    val iapRangeText: String? = null,
    val rating: Float = 0f,
    val ratingCount: Long = 0L,
    val ratingCountFormatted: String = "",
    val ageRating: String = "",
    val ageRatingDetail: String = "",
    val downloadsFormatted: String = "",
    val chartRank: Int = 0,
    val categoryName: String = "",
    val categoryFeedKey: String? = null,
    val ageRatingFeedKey: String? = null,
    val chartRankFeedKey: String? = null,
    val languageFeedKey: String? = null,
    val sizeBytes: Long = 0L,
    val sizeFormatted: String = "",
    val sizeNumberOnly: String = "",
    val sizeUnitOnly: String = "",
    val primaryLanguageCode: String = "",
    val additionalLanguagesCount: Int = 0,
    val languagesSummary: String = "",
    val languagesExpanded: String = "",
    val minAndroidVersion: String = "",
    val minSdkVersion: Int? = null,
    val supportedAbis: List<String> = emptyList(),
    val compatibilityState: AppCompatibilityState = AppCompatibilityState.UNKNOWN,
    val compatibilityReason: String? = null,
    val compatibilityExpanded: String = "",
    val versionName: String = "",
    val updatedDate: String = "",
    val updatedRelative: String = "",
    val whatsNewChangelog: String = "",
    val screenshots: List<ScreenshotMedia> = emptyList(),
    val screenshotsLoaded: Boolean = false,
    val trailerUrl: String? = null,
    val videoThumbnailUrl: String? = null,
    val promoVideo: PromoVideoMedia? = null,
    val description: String = "",
    val editorialNote: String? = null,
    val tags: List<GenreTag> = emptyList(),
    val reviews: List<DetailedReview> = emptyList(),
    val reviewsLoaded: Boolean = false,
    val reviewsNextPageToken: String? = null,
    val isLoadingMoreReviews: Boolean = false,
    val hasMoreReviews: Boolean = false,
    val userStarRating: Int = 0,
    val privacySections: List<PrivacySectionData> = emptyList(),
    val developerWebsiteUrl: String? = null,
    val privacyPolicyUrl: String? = null,
    val developerEmail: String? = null,
    val copyrightText: String = "",
    val moreByDeveloper: List<AppInfo> = emptyList(),
    val youMightAlsoLike: List<AppInfo> = emptyList(),
    val youMightAlsoLikeFeedKey: String? = null,
    val paidOwnershipState: PaidOwnershipState = PaidOwnershipState.FREE,
    val isGooglePlaySource: Boolean = true,
    val isArchivedSource: Boolean = false,
    val isArchivedDelisted: Boolean = false
)
