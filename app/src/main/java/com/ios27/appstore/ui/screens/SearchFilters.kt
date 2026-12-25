package com.ios27.appstore.ui.screens

import androidx.compose.runtime.Immutable
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.isGameOnly
import com.ios27.appstore.data.settings.CurrencyCatalog
import com.ios27.appstore.data.settings.CurrencyDisplaySnapshot
import com.ios27.appstore.data.settings.CurrencyRatesState
import com.ios27.appstore.data.settings.PriceFormatter
import com.ios27.appstore.installer.root.ApkCompatibilityValidator
import java.util.Locale

enum class SearchSortOption {
    BEST_MATCH,
    TOP_RATED,
    MOST_POPULAR,
    SMALLEST_SIZE,
    LOWEST_PRICE
}

enum class SearchAppTypeFilter {
    ALL,
    APPS_ONLY,
    GAMES_ONLY
}

enum class SearchPriceFilter {
    ANY,
    FREE,
    PAID
}

enum class SearchMinRatingFilter(val minStars: Float) {
    ANY(0f),
    STAR_3_5(3.5f),
    STAR_4_0(4.0f),
    STAR_4_5(4.5f)
}

enum class SearchMinDownloadsFilter(val minCount: Long) {
    ANY(0L),
    K_100(100_000L),
    M_1(1_000_000L),
    M_10(10_000_000L),
    M_100(100_000_000L)
}

enum class SearchAgeFilter {
    ANY,
    EVERYONE,
    TEEN_12_AND_UNDER
}

enum class SearchInstallStatusFilter {
    ANY,
    NOT_INSTALLED,
    INSTALLED
}

@Immutable
data class SearchAdvancedFilters(
    // Sorting
    val sortBy: SearchSortOption = SearchSortOption.BEST_MATCH,
    // Type
    val appType: SearchAppTypeFilter = SearchAppTypeFilter.ALL,
    // Sources (applies ONLY when sourceFilter == SearchSourceFilter.ALL_SOURCES)
    val includePlayInAll: Boolean = true,
    val includeFossInAll: Boolean = true,
    val includeArchiveInAll: Boolean = true,
    // Price & Monetization
    val priceFilter: SearchPriceFilter = SearchPriceFilter.ANY,
    val onSaleOnly: Boolean = false,
    val maxPriceStep: Int = 0, // 0 = Any, 1..6 = [1.0, 2.0, 5.0, 10.0, 20.0, 50.0] USD-equivalent
    val noInAppPurchases: Boolean = false,
    val noAds: Boolean = false,
    // Quality & Popularity
    val minRating: SearchMinRatingFilter = SearchMinRatingFilter.ANY,
    val minDownloads: SearchMinDownloadsFilter = SearchMinDownloadsFilter.ANY,
    val ageFilter: SearchAgeFilter = SearchAgeFilter.ANY,
    // Size & Device
    val maxSizeStep: Int = 0, // 0 = Any, 1..7 = [25, 50, 100, 250, 500, 1024, 2048] MB
    val installStatus: SearchInstallStatusFilter = SearchInstallStatusFilter.ANY,
    val compatibleOnly: Boolean = false
) {
    val maxPriceUsd: Double?
        get() = MAX_PRICE_USD_STEPS.getOrNull(maxPriceStep)

    val maxSizeMb: Long?
        get() = MAX_SIZE_MB_STEPS.getOrNull(maxSizeStep)

    val isDefault: Boolean
        get() = this == Default

    fun hasCustomSourceSelectionInAll(hasFoss: Boolean, hasArchive: Boolean): Boolean =
        !includePlayInAll || (hasFoss && !includeFossInAll) || (hasArchive && !includeArchiveInAll)

    fun activeFilterCount(
        sourceFilter: SearchSourceFilter,
        hasFoss: Boolean,
        hasArchive: Boolean
    ): Int {
        var count = 0
        if (sortBy != SearchSortOption.BEST_MATCH) count++
        if (appType != SearchAppTypeFilter.ALL) count++
        if (sourceFilter == SearchSourceFilter.ALL_SOURCES &&
            hasCustomSourceSelectionInAll(hasFoss = hasFoss, hasArchive = hasArchive)
        ) {
            count++
        }
        if (priceFilter != SearchPriceFilter.ANY) count++
        if (onSaleOnly) count++
        if (maxPriceStep > 0 && priceFilter != SearchPriceFilter.FREE) count++
        if (noInAppPurchases) count++
        if (noAds) count++
        if (minRating != SearchMinRatingFilter.ANY) count++
        if (minDownloads != SearchMinDownloadsFilter.ANY) count++
        if (ageFilter != SearchAgeFilter.ANY) count++
        if (maxSizeStep > 0) count++
        if (installStatus != SearchInstallStatusFilter.ANY) count++
        if (compatibleOnly) count++
        return count
    }

    fun needsFullMetadataHydration(): Boolean =
        maxSizeStep > 0 ||
            sortBy == SearchSortOption.SMALLEST_SIZE ||
            sortBy == SearchSortOption.MOST_POPULAR ||
            minDownloads != SearchMinDownloadsFilter.ANY ||
            noAds ||
            noInAppPurchases ||
            compatibleOnly ||
            onSaleOnly ||
            (priceFilter != SearchPriceFilter.FREE && maxPriceStep > 0)

    /**
     * Guarantees at least one available source remains enabled inside `ALL_SOURCES`.
     * If a proposed update would uncheck every available source, the previous source flags are kept.
     */
    fun coerceValidSourcesInAll(
        previous: SearchAdvancedFilters,
        hasFoss: Boolean,
        hasArchive: Boolean
    ): SearchAdvancedFilters {
        val anySelected = includePlayInAll ||
            (hasFoss && includeFossInAll) ||
            (hasArchive && includeArchiveInAll)
        return if (anySelected) {
            this
        } else {
            copy(
                includePlayInAll = previous.includePlayInAll,
                includeFossInAll = previous.includeFossInAll,
                includeArchiveInAll = previous.includeArchiveInAll
            )
        }
    }

    companion object {
        val Default = SearchAdvancedFilters()

        /** `0 = Any`, `1..6` -> USD ceiling steps ($1, $2, $5, $10, $20, $50). */
        val MAX_PRICE_USD_STEPS: List<Double?> = listOf(null, 1.0, 2.0, 5.0, 10.0, 20.0, 50.0)

        /** `0 = Any`, `1..7` -> MB ceiling steps (25 MB .. 2 GB). */
        val MAX_SIZE_MB_STEPS: List<Long?> = listOf(null, 25L, 50L, 100L, 250L, 500L, 1024L, 2048L)
    }
}

private fun ratePerUsd(currencyCode: String, ratesState: CurrencyRatesState): Double? {
    val code = currencyCode.trim().uppercase(Locale.US)
    if (code == "USD") return 1.0
    return ratesState.usdRates[code]?.takeIf { it > 0.0 }
        ?: CurrencyCatalog.FALLBACK_USD_RATES[code]?.takeIf { it > 0.0 }
}

/**
 * Converts a USD ceiling step (e.g. `5.0`) into a clean display label in the user's active currency.
 */
fun formatUsdCeilingInActiveCurrency(
    usdAmount: Double,
    displaySnapshot: CurrencyDisplaySnapshot
): String {
    val micros = kotlin.math.round(usdAmount * 1_000_000.0).toLong()
    val rawUsd = if (kotlin.math.abs(usdAmount - kotlin.math.round(usdAmount)) < 0.005) {
        "$${usdAmount.toInt()}"
    } else {
        String.format(Locale.US, "$%.2f", usdAmount)
    }
    val formatted = PriceFormatter.formatPrice(
        rawPrice = rawUsd,
        snapshot = displaySnapshot,
        rawPriceMicros = micros,
        rawCurrencyCode = "USD"
    )
    return formatted.ifBlank { rawUsd }
}

/**
 * Formats a MB size ceiling step (`25L..2048L`) into a compact label (`25 MB`, `1 GB`, `2 GB`).
 */
fun formatMaxSizeMbLabel(maxMb: Long): String {
    return if (maxMb >= 1024L && maxMb % 1024L == 0L) {
        "${maxMb / 1024L} GB"
    } else {
        "$maxMb MB"
    }
}

/**
 * Extracts an app's real price in USD using `rawPriceMicros` + `rawCurrencyCode` first,
 * falling back to parsing `formattedPrice`. Returns `null` if unknown.
 */
internal fun extractAppPriceUsd(
    app: AppInfo,
    ratesState: CurrencyRatesState
): Double? {
    if (app.isFree || app.isFullDiscountFree) return 0.0

    if (app.rawPriceMicros > 0L) {
        val rawAmount = app.rawPriceMicros.toDouble() / 1_000_000.0
        val code = app.rawCurrencyCode?.trim()?.uppercase(Locale.US) ?: "USD"
        val rate = ratePerUsd(code, ratesState) ?: return null
        return rawAmount / rate
    }

    val formatted = app.formattedPrice?.trim().orEmpty()
    if (formatted.isEmpty()) return null
    val detectedCode = app.rawCurrencyCode?.trim()?.takeIf { it.isNotEmpty() }?.uppercase(Locale.US)
        ?: PriceFormatter.detectSourceCurrencyCode(formatted, "US").uppercase(Locale.US)
    val fractionDigits = CurrencyCatalog.findByCode(detectedCode)?.fractionDigits ?: 2
    val amount = PriceFormatter.parseNumericAmount(formatted, fractionDigits) ?: return null
    if (amount <= 0.0) return 0.0
    val rate = ratePerUsd(detectedCode, ratesState) ?: return null
    return amount / rate
}

private fun isFossOrGitHubSource(source: String): Boolean {
    val norm = source.trim().lowercase(Locale.ROOT)
    return norm == "fdroid" ||
        norm.startsWith("fdroid:") ||
        norm == "izzyondroid" ||
        norm == "github" ||
        norm.startsWith("github:")
}

private fun isArchiveSource(source: String): Boolean =
    source.trim().startsWith("archive:", ignoreCase = true)

private fun isPlaySource(source: String): Boolean =
    source.trim().equals("play", ignoreCase = true)

private fun isAppGame(app: AppInfo): Boolean =
    isGameOnly(app) || app.category.trim().startsWith("GAME_", ignoreCase = true)

private val MATURE_AGE_TOKENS = listOf(
    "16+", "17+", "18+", "mature", "pegi 16", "pegi 18", "adults", "ao", "rated for 16+", "rated for 18+"
)

private val EVERYONE_AGE_TOKENS = setOf(
    "", "everyone", "3+", "4+", "7+", "pegi 3", "pegi 7", "e", "rated for 3+", "rated for 7+", "all ages"
)

private val TEEN_12_UNDER_EXTRA_TOKENS = setOf(
    "9+", "10+", "12+", "pegi 12", "everyone 10+", "e10+", "teen", "t", "rated for 12+"
)

internal fun matchesAgeRating(rawAgeRating: String?, filter: SearchAgeFilter): Boolean {
    if (filter == SearchAgeFilter.ANY) return true
    val norm = rawAgeRating?.trim()?.lowercase(Locale.ROOT).orEmpty()
    if (norm.isEmpty()) return true // default "4+" / Everyone
    if (MATURE_AGE_TOKENS.any { norm == it || norm.contains(it) }) return false
    if (norm == "m") return false
    return when (filter) {
        SearchAgeFilter.ANY -> true
        SearchAgeFilter.EVERYONE -> {
            norm in EVERYONE_AGE_TOKENS ||
                (norm.contains("everyone") && !norm.contains("10+"))
        }
        SearchAgeFilter.TEEN_12_AND_UNDER -> {
            norm in EVERYONE_AGE_TOKENS ||
                norm in TEEN_12_UNDER_EXTRA_TOKENS ||
                norm.contains("everyone") ||
                norm.contains("teen") ||
                norm.contains("12+")
        }
    }
}

/**
 * Pure, deterministic filter predicate used by `SearchViewModel` to project `rawResults` -> `results`.
 * Every rule evaluates strictly real metadata (zero fabricated/guessed values).
 */
fun matchesSearchAdvancedFilters(
    item: SearchResultItem,
    filters: SearchAdvancedFilters,
    sourceFilter: SearchSourceFilter,
    supportedAbis: List<String> = emptyList(),
    hostSdkInt: Int = 34,
    currencyRates: CurrencyRatesState = CurrencyRatesState(usdRates = CurrencyCatalog.FALLBACK_USD_RATES),
    archiveMinSdkLookup: (String) -> Int? = { null },
    archiveAbisLookup: (String) -> List<String> = { emptyList() }
): Boolean {
    val app = item.app
    val isFoss = isFossOrGitHubSource(app.source)

    // 1. App Type (Apps vs Games)
    when (filters.appType) {
        SearchAppTypeFilter.ALL -> Unit
        SearchAppTypeFilter.GAMES_ONLY -> if (!isAppGame(app)) return false
        SearchAppTypeFilter.APPS_ONLY -> if (isAppGame(app)) return false
    }

    // 2. Source checkboxes inside ALL_SOURCES
    if (sourceFilter == SearchSourceFilter.ALL_SOURCES) {
        when {
            isPlaySource(app.source) -> if (!filters.includePlayInAll) return false
            isFoss -> if (!filters.includeFossInAll) return false
            isArchiveSource(app.source) -> if (!filters.includeArchiveInAll) return false
        }
    }

    // 3. Price & Monetization
    val effectivelyFree = app.isFree || app.isFullDiscountFree
    when (filters.priceFilter) {
        SearchPriceFilter.ANY -> Unit
        SearchPriceFilter.FREE -> if (!effectivelyFree) return false
        SearchPriceFilter.PAID -> if (effectivelyFree) return false
    }

    if (filters.onSaleOnly) {
        val hasDiscountedMicros = (app.rawOriginalPriceMicros ?: 0L) > app.rawPriceMicros &&
            app.rawPriceMicros >= 0L
        val isOnSale = !app.originalPrice.isNullOrBlank() ||
            app.isFullDiscountFree ||
            hasDiscountedMicros
        if (!isOnSale) return false
    }

    val maxPriceUsd = filters.maxPriceUsd
    if (maxPriceUsd != null && filters.priceFilter != SearchPriceFilter.FREE) {
        if (!effectivelyFree) {
            val appUsd = extractAppPriceUsd(app, currencyRates) ?: return false
            if (appUsd > maxPriceUsd + 0.005) return false
        }
    }

    if (filters.noInAppPurchases) {
        if (!isFoss && app.offersIap != false) return false
    }

    if (filters.noAds) {
        if (!isFoss && app.containsAds != false) return false
    }

    // 4. Quality & Popularity
    if (filters.minRating != SearchMinRatingFilter.ANY) {
        val effectiveRating = if (item.rating > 0f) item.rating else app.rating
        if (effectiveRating <= 0f || effectiveRating < filters.minRating.minStars) return false
    }

    if (filters.minDownloads != SearchMinDownloadsFilter.ANY) {
        if (app.downloadCount < filters.minDownloads.minCount) return false
    }

    if (filters.ageFilter != SearchAgeFilter.ANY) {
        if (!matchesAgeRating(app.ageRating, filters.ageFilter)) return false
    }

    // 5. Size & Device
    val maxSizeMb = filters.maxSizeMb
    if (maxSizeMb != null) {
        val maxBytes = maxSizeMb * 1024L * 1024L
        if (app.sizeBytes <= 0L || app.sizeBytes > maxBytes) return false
    }

    when (filters.installStatus) {
        SearchInstallStatusFilter.ANY -> Unit
        SearchInstallStatusFilter.INSTALLED -> if (!app.isInstalled) return false
        SearchInstallStatusFilter.NOT_INSTALLED -> if (app.isInstalled) return false
    }

    if (filters.compatibleOnly) {
        if (supportedAbis.isNotEmpty()) {
            val abiOk = ApkCompatibilityValidator.isRemoteVersionAbiCompatible(
                versionName = app.versionName,
                apkName = app.apkName.ifBlank { null },
                supportedAbis = supportedAbis
            )
            if (!abiOk) return false
        }

        val parsedMinApi = ApkCompatibilityValidator.parseMinAndroidApiFromText(app.versionName)
        if (parsedMinApi != null && parsedMinApi > hostSdkInt) return false

        val archiveMinSdk = archiveMinSdkLookup(app.packageName)
        if (archiveMinSdk != null && archiveMinSdk > hostSdkInt) return false

        val archiveAbis = archiveAbisLookup(app.packageName)
        if (archiveAbis.isNotEmpty() && supportedAbis.isNotEmpty()) {
            val deviceNormalized = supportedAbis.mapTo(HashSet(supportedAbis.size)) {
                it.trim().lowercase(Locale.ROOT)
            }
            val hasMatchingAbi = archiveAbis.any { rawAbi ->
                val norm = rawAbi.trim().lowercase(Locale.ROOT)
                norm == "universal" || norm == "noarch" || norm in deviceNormalized
            }
            if (!hasMatchingAbi) return false
        }
    }

    return true
}

/**
 * Pure, deterministic sort applied AFTER filtering. Keeps `BEST_MATCH` in original ranked order.
 */
fun sortSearchResults(
    items: List<SearchResultItem>,
    sortBy: SearchSortOption,
    currencyRates: CurrencyRatesState = CurrencyRatesState(usdRates = CurrencyCatalog.FALLBACK_USD_RATES)
): List<SearchResultItem> {
    if (items.size <= 1 || sortBy == SearchSortOption.BEST_MATCH) return items
    return when (sortBy) {
        SearchSortOption.BEST_MATCH -> items
        SearchSortOption.TOP_RATED -> items.sortedWith(
            compareByDescending<SearchResultItem> { if (it.rating > 0f) it.rating else it.app.rating }
                .thenByDescending { it.app.ratingCount }
        )
        SearchSortOption.MOST_POPULAR -> items.sortedWith(
            compareByDescending<SearchResultItem> { it.app.downloadCount }
                .thenByDescending { it.app.ratingCount }
        )
        SearchSortOption.SMALLEST_SIZE -> items.sortedWith(
            compareBy<SearchResultItem> { if (it.app.sizeBytes > 0L) 0 else 1 }
                .thenBy { if (it.app.sizeBytes > 0L) it.app.sizeBytes else Long.MAX_VALUE }
        )
        SearchSortOption.LOWEST_PRICE -> items.sortedWith(
            compareBy<SearchResultItem> { item ->
                val app = item.app
                if (app.isFree || app.isFullDiscountFree) {
                    0.0
                } else {
                    extractAppPriceUsd(app, currencyRates) ?: Double.MAX_VALUE
                }
            }
        )
    }
}

/**
 * Convenience pipeline combining filter predicate + sort option in one pure pass.
 */
fun applySearchFiltersAndSort(
    raw: List<SearchResultItem>,
    filters: SearchAdvancedFilters,
    sourceFilter: SearchSourceFilter,
    supportedAbis: List<String> = emptyList(),
    hostSdkInt: Int = 34,
    currencyRates: CurrencyRatesState = CurrencyRatesState(usdRates = CurrencyCatalog.FALLBACK_USD_RATES),
    archiveMinSdkLookup: (String) -> Int? = { null },
    archiveAbisLookup: (String) -> List<String> = { emptyList() }
): List<SearchResultItem> {
    if (filters.isDefault) return raw
    val filtered = raw.filter { item ->
        matchesSearchAdvancedFilters(
            item = item,
            filters = filters,
            sourceFilter = sourceFilter,
            supportedAbis = supportedAbis,
            hostSdkInt = hostSdkInt,
            currencyRates = currencyRates,
            archiveMinSdkLookup = archiveMinSdkLookup,
            archiveAbisLookup = archiveAbisLookup
        )
    }
    return sortSearchResults(filtered, filters.sortBy, currencyRates)
}
