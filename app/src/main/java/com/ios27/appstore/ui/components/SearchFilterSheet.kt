package com.ios27.appstore.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ios27.appstore.R
import com.ios27.appstore.data.settings.CurrencyRepository
import com.ios27.appstore.ui.screens.SearchAdvancedFilters
import com.ios27.appstore.ui.screens.SearchAgeFilter
import com.ios27.appstore.ui.screens.SearchAppTypeFilter
import com.ios27.appstore.ui.screens.SearchInstallStatusFilter
import com.ios27.appstore.ui.screens.SearchMinDownloadsFilter
import com.ios27.appstore.ui.screens.SearchMinRatingFilter
import com.ios27.appstore.ui.screens.SearchPriceFilter
import com.ios27.appstore.ui.screens.SearchSortOption
import com.ios27.appstore.ui.screens.SearchSourceFilter
import com.ios27.appstore.ui.screens.formatMaxSizeMbLabel
import com.ios27.appstore.ui.screens.formatUsdCeilingInActiveCurrency
import com.ios27.appstore.ui.theme.LocalAppColors
import kotlin.math.roundToInt

private enum class FilterAccordionSection {
    SOURCES,
    SORT,
    TYPE,
    PRICE,
    MIN_RATING,
    MIN_DOWNLOADS,
    AGE_RATING,
    INSTALL_STATUS
}

/**
 * Compact anchored iOS 27 Control-Centre morphing Liquid Glass filter popup matching
 * [com.ios27.appstore.ui.screens.MirrorPickerPopup] and [VersionHistoryPopup] 1:1.
 *
 * Renders in the root [LocalIosMorphMenuController] host above all floating navigation bars,
 * with unified accordion rows, native [IosLiquidGlassSlider] and [IosLiquidGlassSwitch] controls,
 * and live instant filtering.
 */
@Composable
fun SearchFilterSheet(
    expanded: Boolean,
    filters: SearchAdvancedFilters,
    sourceFilter: SearchSourceFilter,
    hasFoss: Boolean,
    fossLabel: String,
    hasArchive: Boolean,
    archiveLabel: String,
    matchedResultCount: Int,
    isHydratingFilters: Boolean,
    onUpdateFilters: (SearchAdvancedFilters) -> Unit,
    onResetFilters: () -> Unit,
    onDismiss: () -> Unit,
    anchor: IosMorphMenuAnchor? = null
) {
    val isDark = LocalAppColors.current.isDark
    val primaryText = if (isDark) Color.White else Color(0xFF000000)
    val secondaryText = if (isDark) Color.White.copy(alpha = 0.72f) else Color(0xFF5A5A60)
    val hairline = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.08f)
    val accentBlue = Color(0xFF007AFF)
    val selectedRowTint = if (isDark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.08f)

    val currencySnapshot by CurrencyRepository.displaySnapshot.collectAsState()
    val haptic = LocalHapticFeedback.current
    val activeCount = filters.activeFilterCount(
        sourceFilter = sourceFilter,
        hasFoss = hasFoss,
        hasArchive = hasArchive
    )

    var expandedSection by remember(expanded) { mutableStateOf<FilterAccordionSection?>(null) }

    fun toggleSection(section: FilterAccordionSection) {
        expandedSection = if (expandedSection == section) null else section
    }

    IosLiquidGlassMorphMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        anchor = anchor,
        anchorCornerRadiusDp = 19.dp,
        targetCornerRadiusDp = 22.dp,
        horizontalAlignment = MorphMenuAlignment.End,
        hideAnchorWhenOpen = false
    ) { maxHeightDp ->
        val cappedMaxHeight = minOf((maxHeightDp - 10.dp).coerceAtLeast(240.dp), 460.dp)
        Column(
            modifier = Modifier
                .width(304.dp)
                .heightIn(max = cappedMaxHeight)
                .animateContentSize(
                    animationSpec = spring(dampingRatio = 0.90f, stiffness = 420f)
                )
        ) {
            // Compact sticky header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = stringResource(R.string.search_filters_title),
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = primaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "· $matchedResultCount",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = secondaryText,
                        maxLines = 1
                    )
                    if (isHydratingFilters) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(12.dp),
                            strokeWidth = 1.6.dp,
                            color = accentBlue
                        )
                    }
                }

                if (activeCount > 0) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(accentBlue)
                            .clickable(role = Role.Button) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onResetFilters()
                            }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.search_filters_reset),
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1
                        )
                    }
                }
            }

            PopupHairline(hairline)

            // Scrollable unified accordion + slider + toggle body
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
            ) {
                // 1. Sources (ONLY when ALL_SOURCES and secondary sources exist)
                if (sourceFilter == SearchSourceFilter.ALL_SOURCES && (hasFoss || hasArchive)) {
                    val playLabel = stringResource(R.string.search_filters_source_play)
                    val allLabel = stringResource(R.string.search_filters_type_all)
                    val enabledSources = buildList {
                        if (filters.includePlayInAll) add("Play")
                        if (hasFoss && filters.includeFossInAll) add(fossLabel)
                        if (hasArchive && filters.includeArchiveInAll) add(archiveLabel)
                    }
                    val totalAvailable = 1 + (if (hasFoss) 1 else 0) + (if (hasArchive) 1 else 0)
                    val sourcesSummary = if (enabledSources.size >= totalAvailable) {
                        allLabel
                    } else {
                        enabledSources.joinToString(", ")
                    }
                    val isCustomSources = filters.hasCustomSourceSelectionInAll(hasFoss, hasArchive)

                    FilterAccordionHeaderRow(
                        title = stringResource(R.string.search_filters_sources_section),
                        valueLabel = sourcesSummary,
                        isNonDefault = isCustomSources,
                        expanded = expandedSection == FilterAccordionSection.SOURCES,
                        primaryText = primaryText,
                        secondaryText = secondaryText,
                        accentBlue = accentBlue,
                        onClick = { toggleSection(FilterAccordionSection.SOURCES) }
                    )

                    AnimatedVisibility(
                        visible = expandedSection == FilterAccordionSection.SOURCES,
                        enter = expandVertically(spring(dampingRatio = 0.90f, stiffness = 420f)) + fadeIn(tween(160)),
                        exit = shrinkVertically(spring(dampingRatio = 0.92f, stiffness = 440f)) + fadeOut(tween(120))
                    ) {
                        val enabledCount = enabledSources.size
                        Column(modifier = Modifier.fillMaxWidth()) {
                            FilterAccordionOptionRow(
                                label = playLabel,
                                selected = filters.includePlayInAll,
                                enabled = !(filters.includePlayInAll && enabledCount <= 1),
                                primaryText = primaryText,
                                accentBlue = accentBlue,
                                selectedRowTint = selectedRowTint,
                                isDark = isDark,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onUpdateFilters(filters.copy(includePlayInAll = !filters.includePlayInAll))
                                }
                            )
                            if (hasFoss) {
                                FilterAccordionOptionRow(
                                    label = fossLabel,
                                    selected = filters.includeFossInAll,
                                    enabled = !(filters.includeFossInAll && enabledCount <= 1),
                                    primaryText = primaryText,
                                    accentBlue = accentBlue,
                                    selectedRowTint = selectedRowTint,
                                    isDark = isDark,
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onUpdateFilters(filters.copy(includeFossInAll = !filters.includeFossInAll))
                                    }
                                )
                            }
                            if (hasArchive) {
                                FilterAccordionOptionRow(
                                    label = archiveLabel,
                                    selected = filters.includeArchiveInAll,
                                    enabled = !(filters.includeArchiveInAll && enabledCount <= 1),
                                    primaryText = primaryText,
                                    accentBlue = accentBlue,
                                    selectedRowTint = selectedRowTint,
                                    isDark = isDark,
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onUpdateFilters(filters.copy(includeArchiveInAll = !filters.includeArchiveInAll))
                                    }
                                )
                            }
                        }
                    }

                    PopupHairline(hairline)
                }

                // 2. Sort By
                val sortOptions = listOf(
                    SearchSortOption.BEST_MATCH to stringResource(R.string.search_filters_sort_best_match),
                    SearchSortOption.TOP_RATED to stringResource(R.string.search_filters_sort_top_rated),
                    SearchSortOption.MOST_POPULAR to stringResource(R.string.search_filters_sort_most_popular),
                    SearchSortOption.SMALLEST_SIZE to stringResource(R.string.search_filters_sort_smallest),
                    SearchSortOption.LOWEST_PRICE to stringResource(R.string.search_filters_sort_lowest_price)
                )
                val currentSortLabel = sortOptions.firstOrNull { it.first == filters.sortBy }?.second.orEmpty()
                FilterAccordionHeaderRow(
                    title = stringResource(R.string.search_filters_sort_by),
                    valueLabel = currentSortLabel,
                    isNonDefault = filters.sortBy != SearchSortOption.BEST_MATCH,
                    expanded = expandedSection == FilterAccordionSection.SORT,
                    primaryText = primaryText,
                    secondaryText = secondaryText,
                    accentBlue = accentBlue,
                    onClick = { toggleSection(FilterAccordionSection.SORT) }
                )
                AnimatedVisibility(
                    visible = expandedSection == FilterAccordionSection.SORT,
                    enter = expandVertically(spring(dampingRatio = 0.90f, stiffness = 420f)) + fadeIn(tween(160)),
                    exit = shrinkVertically(spring(dampingRatio = 0.92f, stiffness = 440f)) + fadeOut(tween(120))
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        sortOptions.forEach { (option, label) ->
                            FilterAccordionOptionRow(
                                label = label,
                                selected = filters.sortBy == option,
                                primaryText = primaryText,
                                accentBlue = accentBlue,
                                selectedRowTint = selectedRowTint,
                                isDark = isDark,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onUpdateFilters(filters.copy(sortBy = option))
                                }
                            )
                        }
                    }
                }

                PopupHairline(hairline)

                // 3. Type
                val typeOptions = listOf(
                    SearchAppTypeFilter.ALL to stringResource(R.string.search_filters_type_all),
                    SearchAppTypeFilter.APPS_ONLY to stringResource(R.string.search_filters_type_apps),
                    SearchAppTypeFilter.GAMES_ONLY to stringResource(R.string.search_filters_type_games)
                )
                val currentTypeLabel = typeOptions.firstOrNull { it.first == filters.appType }?.second.orEmpty()
                FilterAccordionHeaderRow(
                    title = stringResource(R.string.search_filters_type_label),
                    valueLabel = currentTypeLabel,
                    isNonDefault = filters.appType != SearchAppTypeFilter.ALL,
                    expanded = expandedSection == FilterAccordionSection.TYPE,
                    primaryText = primaryText,
                    secondaryText = secondaryText,
                    accentBlue = accentBlue,
                    onClick = { toggleSection(FilterAccordionSection.TYPE) }
                )
                AnimatedVisibility(
                    visible = expandedSection == FilterAccordionSection.TYPE,
                    enter = expandVertically(spring(dampingRatio = 0.90f, stiffness = 420f)) + fadeIn(tween(160)),
                    exit = shrinkVertically(spring(dampingRatio = 0.92f, stiffness = 440f)) + fadeOut(tween(120))
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        typeOptions.forEach { (option, label) ->
                            FilterAccordionOptionRow(
                                label = label,
                                selected = filters.appType == option,
                                primaryText = primaryText,
                                accentBlue = accentBlue,
                                selectedRowTint = selectedRowTint,
                                isDark = isDark,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onUpdateFilters(filters.copy(appType = option))
                                }
                            )
                        }
                    }
                }

                PopupHairline(hairline)

                // 4. Price
                val priceOptions = listOf(
                    SearchPriceFilter.ANY to stringResource(R.string.search_filters_any),
                    SearchPriceFilter.FREE to stringResource(R.string.search_filters_free),
                    SearchPriceFilter.PAID to stringResource(R.string.search_filters_paid)
                )
                val currentPriceLabel = priceOptions.firstOrNull { it.first == filters.priceFilter }?.second.orEmpty()
                FilterAccordionHeaderRow(
                    title = stringResource(R.string.search_filters_price_section),
                    valueLabel = currentPriceLabel,
                    isNonDefault = filters.priceFilter != SearchPriceFilter.ANY,
                    expanded = expandedSection == FilterAccordionSection.PRICE,
                    primaryText = primaryText,
                    secondaryText = secondaryText,
                    accentBlue = accentBlue,
                    onClick = { toggleSection(FilterAccordionSection.PRICE) }
                )
                AnimatedVisibility(
                    visible = expandedSection == FilterAccordionSection.PRICE,
                    enter = expandVertically(spring(dampingRatio = 0.90f, stiffness = 420f)) + fadeIn(tween(160)),
                    exit = shrinkVertically(spring(dampingRatio = 0.92f, stiffness = 440f)) + fadeOut(tween(120))
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        priceOptions.forEach { (option, label) ->
                            FilterAccordionOptionRow(
                                label = label,
                                selected = filters.priceFilter == option,
                                primaryText = primaryText,
                                accentBlue = accentBlue,
                                selectedRowTint = selectedRowTint,
                                isDark = isDark,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onUpdateFilters(
                                        filters.copy(
                                            priceFilter = option,
                                            maxPriceStep = if (option == SearchPriceFilter.FREE) 0 else filters.maxPriceStep
                                        )
                                    )
                                }
                            )
                        }
                    }
                }

                // 5. Max Price Slider Row
                AnimatedVisibility(
                    visible = filters.priceFilter != SearchPriceFilter.FREE,
                    enter = expandVertically(spring(dampingRatio = 0.90f, stiffness = 420f)) + fadeIn(tween(160)),
                    exit = shrinkVertically(spring(dampingRatio = 0.92f, stiffness = 440f)) + fadeOut(tween(120))
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        PopupHairline(hairline)
                        val maxPriceLabel = filters.maxPriceUsd?.let { usd ->
                            "≤ ${formatUsdCeilingInActiveCurrency(usd, currencySnapshot)}"
                        } ?: stringResource(R.string.search_filters_any)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.search_filters_max_price),
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = primaryText
                                )
                                FilterValueReadout(
                                    label = maxPriceLabel,
                                    isActive = filters.maxPriceStep > 0,
                                    accentBlue = accentBlue,
                                    secondaryText = secondaryText
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            IosLiquidGlassSlider(
                                value = filters.maxPriceStep.toFloat(),
                                onValueChange = { raw ->
                                    val snapped = raw.roundToInt().coerceIn(
                                        0,
                                        SearchAdvancedFilters.MAX_PRICE_USD_STEPS.lastIndex
                                    )
                                    if (snapped != filters.maxPriceStep) {
                                        onUpdateFilters(filters.copy(maxPriceStep = snapped))
                                    }
                                },
                                valueRange = 0f..SearchAdvancedFilters.MAX_PRICE_USD_STEPS.lastIndex.toFloat(),
                                defaultValue = 0f,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                PopupHairline(hairline)

                // 6. Max Size Slider Row
                val maxSizeLabel = filters.maxSizeMb?.let { mb ->
                    "≤ ${formatMaxSizeMbLabel(mb)}"
                } ?: stringResource(R.string.search_filters_any)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.search_filters_max_size),
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = primaryText
                        )
                        FilterValueReadout(
                            label = maxSizeLabel,
                            isActive = filters.maxSizeStep > 0,
                            accentBlue = accentBlue,
                            secondaryText = secondaryText
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    IosLiquidGlassSlider(
                        value = filters.maxSizeStep.toFloat(),
                        onValueChange = { raw ->
                            val snapped = raw.roundToInt().coerceIn(
                                0,
                                SearchAdvancedFilters.MAX_SIZE_MB_STEPS.lastIndex
                            )
                            if (snapped != filters.maxSizeStep) {
                                onUpdateFilters(filters.copy(maxSizeStep = snapped))
                            }
                        },
                        valueRange = 0f..SearchAdvancedFilters.MAX_SIZE_MB_STEPS.lastIndex.toFloat(),
                        defaultValue = 0f,
                        modifier = Modifier.fillMaxWidth()
                    )
                    AnimatedVisibility(visible = filters.maxSizeStep > 0) {
                        Text(
                            text = stringResource(R.string.search_filters_size_unknown_note),
                            fontSize = 11.5.sp,
                            color = secondaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }

                PopupHairline(hairline)

                // 7. Minimum Rating
                val ratingOptions = listOf(
                    SearchMinRatingFilter.ANY to stringResource(R.string.search_filters_any),
                    SearchMinRatingFilter.STAR_3_5 to "3.5+ ★",
                    SearchMinRatingFilter.STAR_4_0 to "4.0+ ★",
                    SearchMinRatingFilter.STAR_4_5 to "4.5+ ★"
                )
                val currentRatingLabel = ratingOptions.firstOrNull { it.first == filters.minRating }?.second.orEmpty()
                FilterAccordionHeaderRow(
                    title = stringResource(R.string.search_filters_min_rating),
                    valueLabel = currentRatingLabel,
                    isNonDefault = filters.minRating != SearchMinRatingFilter.ANY,
                    expanded = expandedSection == FilterAccordionSection.MIN_RATING,
                    primaryText = primaryText,
                    secondaryText = secondaryText,
                    accentBlue = accentBlue,
                    onClick = { toggleSection(FilterAccordionSection.MIN_RATING) }
                )
                AnimatedVisibility(
                    visible = expandedSection == FilterAccordionSection.MIN_RATING,
                    enter = expandVertically(spring(dampingRatio = 0.90f, stiffness = 420f)) + fadeIn(tween(160)),
                    exit = shrinkVertically(spring(dampingRatio = 0.92f, stiffness = 440f)) + fadeOut(tween(120))
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        ratingOptions.forEach { (option, label) ->
                            FilterAccordionOptionRow(
                                label = label,
                                selected = filters.minRating == option,
                                primaryText = primaryText,
                                accentBlue = accentBlue,
                                selectedRowTint = selectedRowTint,
                                isDark = isDark,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onUpdateFilters(filters.copy(minRating = option))
                                }
                            )
                        }
                    }
                }

                PopupHairline(hairline)

                // 8. Minimum Downloads
                val downloadOptions = listOf(
                    SearchMinDownloadsFilter.ANY to stringResource(R.string.search_filters_any),
                    SearchMinDownloadsFilter.K_100 to "100K+",
                    SearchMinDownloadsFilter.M_1 to "1M+",
                    SearchMinDownloadsFilter.M_10 to "10M+",
                    SearchMinDownloadsFilter.M_100 to "100M+"
                )
                val currentDownloadLabel = downloadOptions.firstOrNull { it.first == filters.minDownloads }?.second.orEmpty()
                FilterAccordionHeaderRow(
                    title = stringResource(R.string.search_filters_min_downloads),
                    valueLabel = currentDownloadLabel,
                    isNonDefault = filters.minDownloads != SearchMinDownloadsFilter.ANY,
                    expanded = expandedSection == FilterAccordionSection.MIN_DOWNLOADS,
                    primaryText = primaryText,
                    secondaryText = secondaryText,
                    accentBlue = accentBlue,
                    onClick = { toggleSection(FilterAccordionSection.MIN_DOWNLOADS) }
                )
                AnimatedVisibility(
                    visible = expandedSection == FilterAccordionSection.MIN_DOWNLOADS,
                    enter = expandVertically(spring(dampingRatio = 0.90f, stiffness = 420f)) + fadeIn(tween(160)),
                    exit = shrinkVertically(spring(dampingRatio = 0.92f, stiffness = 440f)) + fadeOut(tween(120))
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        downloadOptions.forEach { (option, label) ->
                            FilterAccordionOptionRow(
                                label = label,
                                selected = filters.minDownloads == option,
                                primaryText = primaryText,
                                accentBlue = accentBlue,
                                selectedRowTint = selectedRowTint,
                                isDark = isDark,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onUpdateFilters(filters.copy(minDownloads = option))
                                }
                            )
                        }
                    }
                }

                PopupHairline(hairline)

                // 9. Age Rating
                val ageOptions = listOf(
                    SearchAgeFilter.ANY to stringResource(R.string.search_filters_any),
                    SearchAgeFilter.EVERYONE to stringResource(R.string.search_filters_age_everyone),
                    SearchAgeFilter.TEEN_12_AND_UNDER to stringResource(R.string.search_filters_age_12_under)
                )
                val currentAgeLabel = ageOptions.firstOrNull { it.first == filters.ageFilter }?.second.orEmpty()
                FilterAccordionHeaderRow(
                    title = stringResource(R.string.search_filters_age_rating),
                    valueLabel = currentAgeLabel,
                    isNonDefault = filters.ageFilter != SearchAgeFilter.ANY,
                    expanded = expandedSection == FilterAccordionSection.AGE_RATING,
                    primaryText = primaryText,
                    secondaryText = secondaryText,
                    accentBlue = accentBlue,
                    onClick = { toggleSection(FilterAccordionSection.AGE_RATING) }
                )
                AnimatedVisibility(
                    visible = expandedSection == FilterAccordionSection.AGE_RATING,
                    enter = expandVertically(spring(dampingRatio = 0.90f, stiffness = 420f)) + fadeIn(tween(160)),
                    exit = shrinkVertically(spring(dampingRatio = 0.92f, stiffness = 440f)) + fadeOut(tween(120))
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        ageOptions.forEach { (option, label) ->
                            FilterAccordionOptionRow(
                                label = label,
                                selected = filters.ageFilter == option,
                                primaryText = primaryText,
                                accentBlue = accentBlue,
                                selectedRowTint = selectedRowTint,
                                isDark = isDark,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onUpdateFilters(filters.copy(ageFilter = option))
                                }
                            )
                        }
                    }
                }

                PopupHairline(hairline)

                // 10. Install Status
                val installOptions = listOf(
                    SearchInstallStatusFilter.ANY to stringResource(R.string.search_filters_any),
                    SearchInstallStatusFilter.NOT_INSTALLED to stringResource(R.string.search_filters_not_installed),
                    SearchInstallStatusFilter.INSTALLED to stringResource(R.string.search_filters_installed)
                )
                val currentInstallLabel = installOptions.firstOrNull { it.first == filters.installStatus }?.second.orEmpty()
                FilterAccordionHeaderRow(
                    title = stringResource(R.string.search_filters_install_status),
                    valueLabel = currentInstallLabel,
                    isNonDefault = filters.installStatus != SearchInstallStatusFilter.ANY,
                    expanded = expandedSection == FilterAccordionSection.INSTALL_STATUS,
                    primaryText = primaryText,
                    secondaryText = secondaryText,
                    accentBlue = accentBlue,
                    onClick = { toggleSection(FilterAccordionSection.INSTALL_STATUS) }
                )
                AnimatedVisibility(
                    visible = expandedSection == FilterAccordionSection.INSTALL_STATUS,
                    enter = expandVertically(spring(dampingRatio = 0.90f, stiffness = 420f)) + fadeIn(tween(160)),
                    exit = shrinkVertically(spring(dampingRatio = 0.92f, stiffness = 440f)) + fadeOut(tween(120))
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        installOptions.forEach { (option, label) ->
                            FilterAccordionOptionRow(
                                label = label,
                                selected = filters.installStatus == option,
                                primaryText = primaryText,
                                accentBlue = accentBlue,
                                selectedRowTint = selectedRowTint,
                                isDark = isDark,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onUpdateFilters(filters.copy(installStatus = option))
                                }
                            )
                        }
                    }
                }

                PopupHairline(hairline)

                // 11. Four clean toggle rows
                PopupFilterToggleRow(
                    title = stringResource(R.string.search_filters_on_sale_only),
                    subtitle = null,
                    checked = filters.onSaleOnly,
                    primaryText = primaryText,
                    secondaryText = secondaryText,
                    onCheckedChange = { checked ->
                        onUpdateFilters(filters.copy(onSaleOnly = checked))
                    }
                )
                PopupHairline(hairline)
                PopupFilterToggleRow(
                    title = stringResource(R.string.search_filters_no_iap),
                    subtitle = null,
                    checked = filters.noInAppPurchases,
                    primaryText = primaryText,
                    secondaryText = secondaryText,
                    onCheckedChange = { checked ->
                        onUpdateFilters(filters.copy(noInAppPurchases = checked))
                    }
                )
                PopupHairline(hairline)
                PopupFilterToggleRow(
                    title = stringResource(R.string.search_filters_no_ads),
                    subtitle = null,
                    checked = filters.noAds,
                    primaryText = primaryText,
                    secondaryText = secondaryText,
                    onCheckedChange = { checked ->
                        onUpdateFilters(filters.copy(noAds = checked))
                    }
                )
                PopupHairline(hairline)
                PopupFilterToggleRow(
                    title = stringResource(R.string.search_filters_compatible_only),
                    subtitle = stringResource(R.string.search_filters_compatible_subtitle),
                    checked = filters.compatibleOnly,
                    primaryText = primaryText,
                    secondaryText = secondaryText,
                    onCheckedChange = { checked ->
                        onUpdateFilters(filters.copy(compatibleOnly = checked))
                    }
                )
                Spacer(Modifier.height(4.dp))
            }
        }
    }
}

@Composable
private fun PopupHairline(color: Color) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(0.5.dp)
            .background(color)
    )
}

@Composable
private fun FilterAccordionHeaderRow(
    title: String,
    valueLabel: String,
    isNonDefault: Boolean,
    expanded: Boolean,
    primaryText: Color,
    secondaryText: Color,
    accentBlue: Color,
    onClick: () -> Unit
) {
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(180),
        label = "filterAccordionChevron"
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            fontSize = 14.5.sp,
            fontWeight = FontWeight.Medium,
            color = primaryText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(8.dp))
        FilterValueReadout(
            label = valueLabel,
            isActive = isNonDefault,
            accentBlue = accentBlue,
            secondaryText = secondaryText
        )
        Spacer(Modifier.width(4.dp))
        Icon(
            imageVector = Icons.Rounded.KeyboardArrowDown,
            contentDescription = null,
            tint = secondaryText,
            modifier = Modifier
                .size(18.dp)
                .graphicsLayer { rotationZ = chevronRotation }
        )
    }
}

@Composable
private fun FilterValueReadout(
    label: String,
    isActive: Boolean,
    accentBlue: Color,
    secondaryText: Color
) {
    if (isActive) {
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(accentBlue)
                .padding(horizontal = 8.dp, vertical = 2.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    } else {
        Text(
            text = label,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Medium,
            color = secondaryText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun FilterAccordionOptionRow(
    label: String,
    selected: Boolean,
    primaryText: Color,
    accentBlue: Color,
    selectedRowTint: Color,
    isDark: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val rowBg = when {
        pressed -> if (isDark) Color.White.copy(alpha = 0.22f) else Color.Black.copy(alpha = 0.12f)
        selected -> selectedRowTint
        else -> Color.Transparent
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .heightIn(min = 38.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(RoundedCornerShape(10.dp))
            .background(rowBg)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick
            )
            .padding(start = 16.dp, end = 10.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = primaryText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier.size(20.dp),
            contentAlignment = Alignment.Center
        ) {
            if (selected) {
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(accentBlue),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = stringResource(R.string.common_selected),
                        tint = Color.White,
                        modifier = Modifier.size(13.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun PopupFilterToggleRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    primaryText: Color,
    secondaryText: Color,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clickable(role = Role.Switch) { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Medium,
                color = primaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(1.dp))
                Text(
                    text = subtitle,
                    fontSize = 11.5.sp,
                    lineHeight = 14.sp,
                    color = secondaryText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        IosLiquidGlassSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}
