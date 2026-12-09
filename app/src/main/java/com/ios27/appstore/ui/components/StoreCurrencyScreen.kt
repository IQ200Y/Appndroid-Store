package com.ios27.appstore.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ios27.appstore.R
import com.ios27.appstore.data.settings.CurrencyCatalog
import com.ios27.appstore.data.settings.CurrencyInfo
import com.ios27.appstore.data.settings.CurrencyRatesState
import com.ios27.appstore.data.settings.StoreCurrencyMode
import com.ios27.appstore.data.settings.StoreRegionMode
import com.ios27.appstore.ui.theme.IosFontFamily
import com.ios27.appstore.ui.theme.LocalAppColors

/**
 * Searchable iOS 27 Store Currency selection sub-page backed by 120Hz LazyColumn virtualization.
 */
@Composable
internal fun StoreCurrencyScreen(
    topContentPadding: Dp,
    bottomContentPadding: Dp,
    storeRegionMode: StoreRegionMode = StoreRegionMode.ALL_REGIONS_GLOBAL,
    accountRegionLabel: String = "",
    accountCountryName: String = "",
    onSelectRegionMode: (StoreRegionMode) -> Unit = {},
    currencyMode: StoreCurrencyMode,
    customCurrencyCode: String,
    ratesState: CurrencyRatesState,
    onSelectMode: (StoreCurrencyMode) -> Unit,
    onSelectCustomCurrency: (String) -> Unit,
    listState: LazyListState = rememberLazyListState()
) {
    val isDark = LocalAppColors.current.isDark
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant
    var query by rememberSaveable { mutableStateOf("") }

    val selectedCustom = remember(customCurrencyCode) {
        CurrencyCatalog.findByCode(customCurrencyCode)
    }

    val popularCurrencies = remember {
        CurrencyCatalog.POPULAR_CODES.mapNotNull { code ->
            CurrencyCatalog.findByCode(code)
        }
    }

    val allSortedCurrencies = remember {
        CurrencyCatalog.ALL_CURRENCIES.sortedBy { it.name }
    }

    val searchResults = remember(query) {
        if (query.isBlank()) emptyList() else CurrencyCatalog.search(query)
    }

    val footerText = when {
        ratesState.isRefreshing ->
            stringResource(R.string.settings_currency_updating)
        ratesState.isLive ->
            stringResource(R.string.settings_currency_live_active)
        else ->
            stringResource(R.string.settings_currency_offline)
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            top = topContentPadding + 6.dp,
            start = 16.dp,
            end = 16.dp,
            bottom = bottomContentPadding
        )
    ) {
        // ---- Store Region Card ----
        item(key = "store-region-section") {
            IosSettingsSectionTitle(stringResource(R.string.settings_store_region))
            IosSettingsCard {
                IosSettingsRow(
                    title = accountRegionLabel.ifBlank {
                        stringResource(R.string.settings_account_region_fmt, accountCountryName)
                    },
                    showCheckmark = storeRegionMode == StoreRegionMode.ACCOUNT_REGION,
                    onClick = { onSelectRegionMode(StoreRegionMode.ACCOUNT_REGION) }
                )
                IosSettingsDivider()
                IosSettingsRow(
                    title = stringResource(R.string.settings_all_regions),
                    showCheckmark = storeRegionMode == StoreRegionMode.ALL_REGIONS_GLOBAL,
                    onClick = { onSelectRegionMode(StoreRegionMode.ALL_REGIONS_GLOBAL) }
                )
            }
            IosSettingsSectionFooter(
                text = when (storeRegionMode) {
                    StoreRegionMode.ACCOUNT_REGION ->
                        stringResource(R.string.settings_region_footer_account, accountCountryName)
                    StoreRegionMode.ALL_REGIONS_GLOBAL ->
                        stringResource(R.string.settings_region_footer_global)
                }
            )
            Spacer(Modifier.height(18.dp))
        }

        // ---- Currency Display Mode Card ----
        item(key = "currency-mode-section") {
            IosSettingsSectionTitle(stringResource(R.string.settings_display_currency))
            IosSettingsCard {
                IosSettingsRow(
                    title = stringResource(R.string.settings_google_play_currency),
                    subtitle = stringResource(R.string.settings_store_currency_matches_region),
                    showCheckmark = currencyMode == StoreCurrencyMode.GOOGLE_PLAY_DEFAULT,
                    onClick = { onSelectMode(StoreCurrencyMode.GOOGLE_PLAY_DEFAULT) }
                )
                IosSettingsDivider()
                IosSettingsRow(
                    title = stringResource(R.string.settings_usd_currency),
                    subtitle = stringResource(R.string.settings_store_currency_always_usd),
                    showCheckmark = currencyMode == StoreCurrencyMode.USD,
                    onClick = { onSelectMode(StoreCurrencyMode.USD) }
                )
                IosSettingsDivider()
                IosSettingsRow(
                    title = stringResource(R.string.settings_custom_currency),
                    subtitle = "${selectedCustom?.name ?: customCurrencyCode} ($customCurrencyCode)",
                    showCheckmark = currencyMode == StoreCurrencyMode.CUSTOM,
                    onClick = { onSelectMode(StoreCurrencyMode.CUSTOM) }
                )
            }
            Spacer(Modifier.height(18.dp))
        }

        // ---- iOS Search Bar ----
        item(key = "currency-search-bar") {
            CurrencySearchBar(
                query = query,
                onQueryChange = { query = it },
                isDark = isDark,
                mutedColor = mutedColor
            )
            Spacer(Modifier.height(18.dp))
        }

        if (query.isBlank()) {
            // ---- Popular & Regional ----
            if (popularCurrencies.isNotEmpty()) {
                item(key = "currency-popular-header") {
                    IosSettingsSectionTitle(stringResource(R.string.settings_popular_regional))
                }
                itemsIndexed(
                    items = popularCurrencies,
                    key = { _, info -> "popular-${info.code}" },
                    contentType = { _, _ -> "currency-row" }
                ) { index, info ->
                    val isSelected = currencyMode == StoreCurrencyMode.CUSTOM &&
                        customCurrencyCode.equals(info.code, ignoreCase = true)
                    CurrencyListRow(
                        info = info,
                        isSelected = isSelected,
                        isFirst = index == 0,
                        isLast = index == popularCurrencies.lastIndex,
                        isDark = isDark,
                        mutedColor = mutedColor,
                        onClick = { onSelectCustomCurrency(info.code) }
                    )
                }
                item(key = "currency-popular-spacer") {
                    Spacer(Modifier.height(20.dp))
                }
            }

            // ---- All World Currencies ----
            item(key = "currency-all-header") {
                IosSettingsSectionTitle(stringResource(R.string.settings_all_world_currencies))
            }
            itemsIndexed(
                items = allSortedCurrencies,
                key = { _, info -> "all-${info.code}" },
                contentType = { _, _ -> "currency-row" }
            ) { index, info ->
                val isSelected = currencyMode == StoreCurrencyMode.CUSTOM &&
                    customCurrencyCode.equals(info.code, ignoreCase = true)
                CurrencyListRow(
                    info = info,
                    isSelected = isSelected,
                    isFirst = index == 0,
                    isLast = index == allSortedCurrencies.lastIndex,
                    isDark = isDark,
                    mutedColor = mutedColor,
                    onClick = { onSelectCustomCurrency(info.code) }
                )
            }
        } else {
            // ---- Matching Currencies ----
            item(key = "currency-matching-header") {
                IosSettingsSectionTitle(stringResource(R.string.settings_matching_currencies))
            }
            if (searchResults.isEmpty()) {
                item(key = "currency-empty-state") {
                    IosSettingsCard {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 28.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stringResource(R.string.settings_no_matching_currencies),
                                color = mutedColor,
                                fontSize = 15.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            } else {
                itemsIndexed(
                    items = searchResults,
                    key = { _, info -> "match-${info.code}" },
                    contentType = { _, _ -> "currency-row" }
                ) { index, info ->
                    val isSelected = currencyMode == StoreCurrencyMode.CUSTOM &&
                        customCurrencyCode.equals(info.code, ignoreCase = true)
                    CurrencyListRow(
                        info = info,
                        isSelected = isSelected,
                        isFirst = index == 0,
                        isLast = index == searchResults.lastIndex,
                        isDark = isDark,
                        mutedColor = mutedColor,
                        onClick = { onSelectCustomCurrency(info.code) }
                    )
                }
            }
        }

        // ---- Live Rate Freshness Footer ----
        item(key = "currency-rate-footer") {
            Spacer(Modifier.height(6.dp))
            IosSettingsSectionFooter(text = footerText)
        }
    }
}

@Composable
private fun CurrencySearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    isDark: Boolean,
    mutedColor: Color
) {
    val fieldBg = if (isDark) {
        Color(0xFF1C1C1E)
    } else {
        Color(0xFF767680).copy(alpha = 0.12f)
    }
    val borderColor = if (isDark) {
        Color.White.copy(alpha = 0.08f)
    } else {
        Color.Black.copy(alpha = 0.04f)
    }
    val searchShape = RoundedCornerShape(14.dp)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(searchShape)
            .background(fieldBg)
            .border(0.5.dp, borderColor, searchShape)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = mutedColor,
            modifier = Modifier.size(19.dp)
        )
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart
        ) {
            if (query.isEmpty()) {
                Text(
                    text = stringResource(R.string.settings_search_currencies_hint),
                    color = mutedColor.copy(alpha = 0.78f),
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = TextStyle(
                    fontFamily = IosFontFamily,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Normal
                ),
                cursorBrush = SolidColor(IosBlue),
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (query.isNotEmpty()) {
            Spacer(Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(mutedColor.copy(alpha = 0.28f))
                    .clickable { onQueryChange("") },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.search_clear_search_cd),
                    tint = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.size(13.dp)
                )
            }
        }
    }
}

@Composable
private fun CurrencyListRow(
    info: CurrencyInfo,
    isSelected: Boolean,
    isFirst: Boolean,
    isLast: Boolean,
    isDark: Boolean,
    mutedColor: Color,
    onClick: () -> Unit
) {
    val cardBg = if (isDark) Color(0xFF1C1C1E) else Color.White
    val shape = when {
        isFirst && isLast -> IosSettingsCardShape
        isFirst -> RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
        isLast -> RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp)
        else -> RectangleShape
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(cardBg)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = info.name,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(1.dp))
                Text(
                    text = "${info.code} · ${info.primaryCountry}",
                    color = mutedColor,
                    fontSize = 12.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text = info.symbol,
                color = mutedColor,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1
            )
            if (isSelected) {
                Spacer(Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = stringResource(R.string.common_selected),
                    tint = IosBlue,
                    modifier = Modifier.size(19.dp)
                )
            }
        }
        if (!isLast) {
            IosSettingsDivider()
        }
    }
}
