package com.ios27.appstore.ui.screens

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ios27.appstore.R
import com.ios27.appstore.data.repository.TranslationRepository
import com.ios27.appstore.data.settings.StoreCopyLocalizer
import com.ios27.appstore.ui.components.IosLiquidGlassCircleButton
import com.ios27.appstore.ui.components.IosLiquidGlassMorphMenu
import com.ios27.appstore.ui.components.IosLiquidGlassMorphMenuHost
import com.ios27.appstore.ui.components.IosMorphMenuAnchor
import com.ios27.appstore.ui.components.IosProgressiveStatusBarBlur
import com.ios27.appstore.ui.components.rememberProgressiveBlurRevealState
import com.ios27.appstore.ui.components.MorphMenuAlignment
import com.ios27.appstore.ui.components.formatCount
import com.ios27.appstore.ui.components.morphMenuAnchor
import com.ios27.appstore.ui.components.rememberIosMorphMenuAnchor
import com.ios27.appstore.ui.theme.IosFontFamily
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import java.util.Locale

internal val DETAIL_REVIEW_CARD_SHAPE = RoundedCornerShape(18.dp)

/**
 * Full-screen iOS 27 Ratings & Reviews destination with live translation,
 * automatic RTL directionality, and paginated `Load More Reviews`.
 */
@Composable
internal fun RatingsReviewsScreen(
    uiState: AppDetailUiState,
    reviewTranslations: Map<String, ReviewTranslationState>,
    preferredLangCode: String,
    palette: DetailPalette,
    onBack: () -> Unit,
    onWriteReview: () -> Unit,
    onLoadMoreReviews: () -> Unit,
    onTranslateReview: (DetailedReview) -> Unit,
    onOpenLanguagePicker: (DetailedReview) -> Unit = {},
    favoriteLangCodes: Set<String> = emptySet(),
    onSelectLanguage: ((DetailedReview, String) -> Unit)? = null,
    onToggleFavoriteLanguage: ((String) -> Unit)? = null,
    backdrop: LayerBackdrop = rememberLayerBackdrop()
) {
    BackHandler(enabled = true, onBack = onBack)

    val glassConfig = LocalLiquidGlassConfig.current
    val reviewsHaze = rememberHazeState()
    val listState = rememberLazyListState()
    val statusBlurReveal = rememberProgressiveBlurRevealState(listState)
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val hasRating = uiState.ratingCount > 0L || uiState.rating > 0f

    IosLiquidGlassMorphMenuHost(
        backdrop = backdrop,
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
    ) {
        Box(
            modifier = Modifier.fillMaxSize()
        ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (glassConfig.cardsAndToolbarsBlurEnabled) Modifier.hazeSource(reviewsHaze)
                    else Modifier
                )
                .then(
                    if (glassConfig.needsButtonsLiveBackdrop || glassConfig.needsPopupsLiveBackdrop) {
                        Modifier.layerBackdrop(backdrop)
                    } else {
                        Modifier
                    }
                )
                .background(palette.background),
            contentPadding = PaddingValues(
                top = statusBarTop + 64.dp,
                start = 20.dp,
                end = 20.dp,
                bottom = navBarBottom + 36.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (hasRating) {
                item(key = "reviews-summary-row", contentType = "reviews-summary") {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(
                                    text = String.format(Locale.US, "%.1f", uiState.rating.coerceIn(0f, 5f)),
                                    fontSize = 44.sp,
                                    lineHeight = 48.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = (-1.2).sp,
                                    color = palette.primaryText,
                                    style = TextStyle(fontFamily = IosFontFamily, fontFeatureSettings = "tnum")
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.detail_out_of_5),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = palette.secondaryText,
                                    modifier = Modifier.padding(bottom = 6.dp)
                                )
                            }

                            Column(horizontalAlignment = Alignment.End) {
                                StarRatingRow(
                                    rating = uiState.rating,
                                    starSize = 16.dp,
                                    filledColor = palette.primaryText,
                                    emptyColor = palette.primaryText.copy(alpha = 0.20f)
                                )
                                Spacer(Modifier.height(4.dp))
                                val countText = when {
                                    uiState.ratingCountFormatted.isNotBlank() ->
                                        stringResource(
                                            R.string.detail_ratings_count_fmt,
                                            StoreCopyLocalizer.localizedCompactNumber(uiState.ratingCountFormatted)
                                        )
                                    uiState.ratingCount > 0L ->
                                        stringResource(
                                            R.string.detail_ratings_count_fmt,
                                            StoreCopyLocalizer.localizedCompactNumber(formatCount(uiState.ratingCount))
                                        )
                                    else -> stringResource(R.string.detail_user_ratings)
                                }
                                Text(
                                    text = countText,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = palette.secondaryText
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(0.5.dp)
                                .background(palette.hairline)
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                }
            }

            if (uiState.reviews.isEmpty() && uiState.reviewsLoaded) {
                item(key = "reviews-empty", contentType = "reviews-empty") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 64.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.detail_no_reviews_yet),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.secondaryText
                        )
                    }
                }
            } else {
                items(
                    items = uiState.reviews,
                    key = { it.id },
                    contentType = { "all-review-card" }
                ) { review ->
                    DetailReviewCard(
                        review = review,
                        translationState = reviewTranslations[review.id],
                        preferredLangCode = preferredLangCode,
                        palette = palette,
                        onTranslateClick = { onTranslateReview(review) },
                        onOpenLanguagePicker = { onOpenLanguagePicker(review) },
                        favoriteLangCodes = favoriteLangCodes,
                        onSelectLanguage = onSelectLanguage?.let { cb -> { code -> cb(review, code) } },
                        onToggleFavoriteLanguage = onToggleFavoriteLanguage,
                        modifier = Modifier.fillMaxWidth(),
                        collapsedMaxLines = Int.MAX_VALUE,
                        collapsedReplyMaxLines = Int.MAX_VALUE
                    )
                }
            }

            if (uiState.hasMoreReviews) {
                item(key = "load-more-reviews", contentType = "load-more-reviews") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp, bottom = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            modifier = Modifier
                                .height(44.dp)
                                .clip(CircleShape)
                                .background(palette.secondarySurface)
                                .border(0.5.dp, palette.hairline, CircleShape)
                                .clickable(
                                    enabled = !uiState.isLoadingMoreReviews,
                                    role = Role.Button,
                                    onClickLabel = stringResource(R.string.detail_load_more_reviews),
                                    onClick = onLoadMoreReviews
                                )
                                .padding(horizontal = 24.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            if (uiState.isLoadingMoreReviews) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = palette.blue
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.detail_loading_reviews),
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.secondaryText
                                )
                            } else {
                                Text(
                                    text = stringResource(R.string.detail_load_more_reviews),
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.blue
                                )
                            }
                        }
                    }
                }
            }
        }

        if (statusBlurReveal.isVisible) {
            IosProgressiveStatusBarBlur(
                hazeState = reviewsHaze,
                extraHeightBelowStatusBar = 48.dp,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .graphicsLayer { alpha = statusBlurReveal.alpha }
            )
        }

        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(top = 8.dp, start = 16.dp, end = 16.dp)
                .height(44.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val backButtonSurfaceColor = if (palette.isDark) {
                Color(0xFF1C1C1E).copy(alpha = 0.34f)
            } else {
                Color.White.copy(alpha = 0.28f)
            }
            IosLiquidGlassCircleButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = stringResource(R.string.common_back),
                onClick = onBack,
                backdrop = backdrop,
                isActive = true,
                size = 40.dp,
                iconSize = 20.dp,
                iconTint = palette.primaryText,
                surfaceColor = backButtonSurfaceColor
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = stringResource(R.string.detail_ratings_reviews),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = if (LocalLayoutDirection.current == LayoutDirection.Rtl) 0.sp else (-0.3).sp,
                color = palette.primaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.detail_write_review),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.blue,
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(role = Role.Button, onClick = onWriteReview)
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            )
        }
        }
    }
}

/**
 * Reusable iOS 27 review card shared between `AppDetailScreen`'s `Most Helpful Reviews`
 * carousel and the full-screen `RatingsReviewsScreen`.
 */
@Composable
internal fun DetailReviewCard(
    review: DetailedReview,
    translationState: ReviewTranslationState?,
    preferredLangCode: String,
    palette: DetailPalette,
    onTranslateClick: () -> Unit,
    onOpenLanguagePicker: () -> Unit = {},
    favoriteLangCodes: Set<String> = emptySet(),
    onSelectLanguage: ((String) -> Unit)? = null,
    onToggleFavoriteLanguage: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
    collapsedMaxLines: Int = 4,
    collapsedReplyMaxLines: Int = 3,
    fixedCollapsedHeight: androidx.compose.ui.unit.Dp? = null
) {
    var expanded by remember(review.id) { mutableStateOf(false) }
    var showSourceTooltip by remember(review.id) { mutableStateOf(false) }
    var lastTooltipDismissMs by remember(review.id) { mutableLongStateOf(0L) }
    var showLangDropdown by remember(review.id) { mutableStateOf(false) }
    val sourceAnchor = rememberIosMorphMenuAnchor()
    val langAnchor = rememberIosMorphMenuAnchor()

    val nonNullTranslation = translationState
    val hasTranslatedContent = nonNullTranslation != null && (
        !nonNullTranslation.translatedComment.isNullOrBlank() ||
            !nonNullTranslation.translatedTitle.isNullOrBlank() ||
            !nonNullTranslation.translatedDeveloperReply.isNullOrBlank()
        )
    val isTranslating = nonNullTranslation != null && nonNullTranslation.isTranslating
    val activeTranslation = if (
        nonNullTranslation != null &&
        nonNullTranslation.showTranslated &&
        hasTranslatedContent
    ) {
        nonNullTranslation
    } else {
        null
    }
    val isRtl = activeTranslation != null && (
        activeTranslation.isRtl ||
            TranslationRepository.isRtlLanguage(activeTranslation.targetLangCode)
        )

    val activeTitle = activeTranslation?.translatedTitle?.takeIf { it.isNotBlank() } ?: review.title
    val activeComment = activeTranslation?.translatedComment?.takeIf { it.isNotBlank() } ?: review.comment
    val activeReply = activeTranslation?.translatedDeveloperReply?.takeIf { it.isNotBlank() }
        ?: review.developerReplyText

    val inheritedLayoutDirection = LocalLayoutDirection.current
    val contentLayoutDirection = if (isRtl) LayoutDirection.Rtl else inheritedLayoutDirection
    val contentTextDirection = if (isRtl) TextDirection.Rtl else TextDirection.ContentOrLtr

    val canExpandCard = collapsedMaxLines != Int.MAX_VALUE || collapsedReplyMaxLines != Int.MAX_VALUE

    val useUniformCollapsedHeight = fixedCollapsedHeight != null && !expanded

    Column(
        modifier = modifier
            .then(
                if (useUniformCollapsedHeight && fixedCollapsedHeight != null) {
                    Modifier.height(fixedCollapsedHeight)
                } else {
                    Modifier
                }
            )
            .clip(DETAIL_REVIEW_CARD_SHAPE)
            .background(palette.secondarySurface)
            .then(
                if (canExpandCard) {
                    Modifier.clickable { expanded = !expanded }
                } else {
                    Modifier
                }
            )
            .animateContentSize(spring(dampingRatio = 0.88f, stiffness = 420f))
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CompositionLocalProvider(LocalLayoutDirection provides contentLayoutDirection) {
                Text(
                    text = activeTitle.ifBlank {
                        review.authorName.ifBlank { stringResource(R.string.ratings_review_cd) }
                    },
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.primaryText,
                    maxLines = if (expanded || !canExpandCard) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Start,
                    style = TextStyle(fontFamily = IosFontFamily, textDirection = contentTextDirection),
                    modifier = Modifier.weight(1f)
                )
            }
            if (review.dateFormatted.isNotBlank()) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = review.dateFormatted,
                    fontSize = 13.sp,
                    color = palette.secondaryText,
                    maxLines = 1
                )
            }
            Spacer(Modifier.width(if (review.dateFormatted.isNotBlank()) 6.dp else 8.dp))
            Box(contentAlignment = Alignment.Center) {
                val infoAlpha by animateFloatAsState(
                    targetValue = if (showSourceTooltip) 0.85f else 0.28f,
                    animationSpec = tween(durationMillis = 150),
                    label = "reviewSourceInfoAlpha"
                )
                val reviewSourceLabel = stringResource(R.string.ratings_review_source)
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .morphMenuAnchor(sourceAnchor)
                        .clip(CircleShape)
                        .clickable(
                            role = Role.Button,
                            onClickLabel = reviewSourceLabel,
                            onClick = {
                                if (SystemClock.uptimeMillis() - lastTooltipDismissMs > 250L) {
                                    showSourceTooltip = !showSourceTooltip
                                }
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = reviewSourceLabel,
                        tint = (if (showSourceTooltip) palette.primaryText else palette.secondaryText)
                            .copy(alpha = infoAlpha),
                        modifier = Modifier.size(15.dp)
                    )
                }

                ReviewSourceTooltipPopup(
                    expanded = showSourceTooltip,
                    sourceLabel = review.sourceLabel.ifBlank { "Google Play" },
                    palette = palette,
                    anchor = sourceAnchor,
                    onDismiss = {
                        lastTooltipDismissMs = SystemClock.uptimeMillis()
                        showSourceTooltip = false
                    }
                )
            }
        }

        Spacer(Modifier.height(4.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StarRatingRow(
                rating = review.rating.toFloat(),
                starSize = 12.dp,
                filledColor = palette.starOrange,
                emptyColor = palette.secondaryText.copy(alpha = 0.25f)
            )
            val metaText = buildString {
                if (review.title.isNotBlank() && review.authorName.isNotBlank()) {
                    append(review.authorName)
                }
                if (review.appVersion.isNotBlank()) {
                    if (isNotEmpty()) append(" · ")
                    append("v${review.appVersion}")
                }
            }
            if (metaText.isNotBlank()) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = metaText,
                    fontSize = 13.sp,
                    color = palette.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Column(
            modifier = if (useUniformCollapsedHeight) {
                Modifier.fillMaxWidth().weight(1f)
            } else {
                Modifier.fillMaxWidth()
            }
        ) {
            if (activeComment.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                CompositionLocalProvider(LocalLayoutDirection provides contentLayoutDirection) {
                    Text(
                        text = activeComment,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        color = palette.primaryText,
                        textAlign = TextAlign.Start,
                        maxLines = if (expanded) Int.MAX_VALUE else collapsedMaxLines,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(fontFamily = IosFontFamily, textDirection = contentTextDirection),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            if (!activeReply.isNullOrBlank() && (!useUniformCollapsedHeight || activeComment.isBlank())) {
                Spacer(Modifier.height(12.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(0.5.dp)
                        .background(palette.hairline)
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.ratings_developer_response),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.primaryText
                    )
                    if (!review.developerReplyDate.isNullOrBlank()) {
                        Text(
                            text = review.developerReplyDate.orEmpty(),
                            fontSize = 12.sp,
                            color = palette.secondaryText
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                CompositionLocalProvider(LocalLayoutDirection provides contentLayoutDirection) {
                    Text(
                        text = activeReply,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        color = palette.secondaryText,
                        textAlign = TextAlign.Start,
                        maxLines = if (expanded) Int.MAX_VALUE else collapsedReplyMaxLines,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(fontFamily = IosFontFamily, textDirection = contentTextDirection),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // Understated iOS Translate Footer + Compact Target Language Pill (pinned to bottom on uniform carousel cards)
        Spacer(Modifier.height(if (useUniformCollapsedHeight) 8.dp else 12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(
                        enabled = !isTranslating,
                        role = Role.Button,
                        onClickLabel = if (activeTranslation != null) {
                            stringResource(R.string.translate_show_original)
                        } else {
                            stringResource(R.string.translate_action)
                        },
                        onClick = onTranslateClick
                    )
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (nonNullTranslation != null && nonNullTranslation.isTranslating) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(12.dp),
                        strokeWidth = 1.6.dp,
                        color = palette.blue
                    )
                    Spacer(Modifier.width(6.dp))
                    val targetName = nonNullTranslation.targetLangName
                        .takeIf { it.isNotBlank() }
                        ?: TranslationRepository.findLanguage(preferredLangCode).name
                    Text(
                        text = stringResource(R.string.translate_translating_to, targetName),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.blue,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                } else if (activeTranslation != null) {
                    Icon(
                        imageVector = Icons.Rounded.Translate,
                        contentDescription = null,
                        tint = palette.blue,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = stringResource(
                            R.string.translate_translated_show_original,
                            activeTranslation.targetLangName
                        ),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.blue,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Translate,
                        contentDescription = null,
                        tint = palette.blue,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    val label = if (nonNullTranslation?.errorMessage != null) {
                        stringResource(R.string.translate_retry)
                    } else {
                        stringResource(R.string.translate_action)
                    }
                    Text(
                        text = label,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.blue,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(Modifier.width(8.dp))

            val activeLangCode = (activeTranslation?.targetLangCode ?: preferredLangCode)
                .ifBlank { "AR" }
                .uppercase(Locale.US)

            Box {
                Row(
                    modifier = Modifier
                        .morphMenuAnchor(langAnchor)
                        .clip(RoundedCornerShape(8.dp))
                        .background(palette.primaryText.copy(alpha = if (palette.isDark) 0.08f else 0.055f))
                        .border(0.5.dp, palette.hairline, RoundedCornerShape(8.dp))
                        .clickable(
                            role = Role.Button,
                            onClickLabel = stringResource(R.string.ratings_choose_language_cd),
                            onClick = {
                                if (onSelectLanguage != null) {
                                    showLangDropdown = !showLangDropdown
                                } else {
                                    onOpenLanguagePicker()
                                }
                            }
                        )
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = activeLangCode,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.primaryText.copy(alpha = 0.85f),
                        maxLines = 1
                    )
                    Spacer(Modifier.width(2.dp))
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = stringResource(R.string.ratings_select_language_cd),
                        tint = palette.secondaryText,
                        modifier = Modifier.size(14.dp)
                    )
                }

                if (onSelectLanguage != null) {
                    TranslateLanguagePopup(
                        expanded = showLangDropdown,
                        selectedLangCode = activeTranslation?.targetLangCode ?: preferredLangCode,
                        favoriteLangCodes = favoriteLangCodes,
                        onSelectLanguage = { code ->
                            showLangDropdown = false
                            onSelectLanguage(code)
                        },
                        onToggleFavorite = { code -> onToggleFavoriteLanguage?.invoke(code) },
                        onDismissRequest = { showLangDropdown = false },
                        anchor = langAnchor
                    )
                }
            }
        }
    }
}

@Composable
private fun ReviewSourceTooltipPopup(
    expanded: Boolean,
    sourceLabel: String,
    palette: DetailPalette,
    anchor: IosMorphMenuAnchor,
    onDismiss: () -> Unit
) {
    val textColor = if (palette.isDark) Color.White else Color(0xFF000000)

    IosLiquidGlassMorphMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        anchor = anchor,
        anchorCornerRadiusDp = 14.dp,
        targetCornerRadiusDp = 22.dp,
        preferAbove = true,
        horizontalAlignment = MorphMenuAlignment.End
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp)
        ) {
            Text(
                text = stringResource(R.string.ratings_source_fmt, sourceLabel),
                fontSize = 12.5.sp,
                lineHeight = 15.sp,
                fontWeight = FontWeight.Medium,
                color = textColor,
                maxLines = 1
            )
        }
    }
}
