package com.ios27.appstore.ui.screens

import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.emptyImmutableList
import com.ios27.appstore.data.settings.CurrencyRatesState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchFiltersTest {

    private fun makeItem(
        pkg: String = "com.example.app",
        source: String = "play",
        category: String = "Tools",
        isFree: Boolean = true,
        formattedPrice: String? = null,
        originalPrice: String? = null,
        isFullDiscountFree: Boolean = false,
        rawPriceMicros: Long = 0L,
        rawCurrencyCode: String? = null,
        rawOriginalPriceMicros: Long? = null,
        offersIap: Boolean? = null,
        containsAds: Boolean? = null,
        rating: Float = 4.5f,
        ratingCount: Long = 1_000L,
        downloadCount: Long = 500_000L,
        ageRating: String = "4+",
        sizeBytes: Long = 0L,
        isInstalled: Boolean = false,
        versionName: String = "1.0.0",
        apkName: String = ""
    ): SearchResultItem = SearchResultItem(
        app = AppInfo(
            packageName = pkg,
            name = "Test App",
            developer = "Test Dev",
            category = category,
            source = source,
            isFree = isFree,
            formattedPrice = formattedPrice,
            originalPrice = originalPrice,
            isFullDiscountFree = isFullDiscountFree,
            rawPriceMicros = rawPriceMicros,
            rawCurrencyCode = rawCurrencyCode,
            rawOriginalPriceMicros = rawOriginalPriceMicros,
            offersIap = offersIap,
            containsAds = containsAds,
            rating = rating,
            ratingCount = ratingCount,
            downloadCount = downloadCount,
            ageRating = ageRating,
            sizeBytes = sizeBytes,
            isInstalled = isInstalled,
            versionName = versionName,
            apkName = apkName
        ),
        cleanTitle = "Test App",
        subtitle = "Test Subtitle",
        developerName = "Test Dev",
        rating = rating,
        ratingCountText = "1K",
        metadataTags = emptyImmutableList(),
        screenshots = emptyImmutableList(),
        isLandscape = false,
        inAppPurchases = offersIap == true,
        priceText = formattedPrice.orEmpty()
    )

    @Test
    fun sortingOrdersResultsDeterministicallyAcrossAllModes() {
        val rates = CurrencyRatesState(usdRates = mapOf("USD" to 1.0, "EUR" to 0.92))
        val a = makeItem(
            pkg = "com.a",
            rating = 4.2f,
            ratingCount = 100L,
            downloadCount = 50_000L,
            sizeBytes = 80_000_000L,
            isFree = false,
            rawPriceMicros = 4_990_000L,
            rawCurrencyCode = "USD"
        )
        val b = makeItem(
            pkg = "com.b",
            rating = 4.9f,
            ratingCount = 200L,
            downloadCount = 10_000_000L,
            sizeBytes = 0L,
            isFree = true
        )
        val c = makeItem(
            pkg = "com.c",
            rating = 4.9f,
            ratingCount = 5_000L,
            downloadCount = 2_000_000L,
            sizeBytes = 20_000_000L,
            isFree = false,
            rawPriceMicros = 1_990_000L,
            rawCurrencyCode = "USD"
        )
        val input = listOf(a, b, c)

        assertEquals(listOf("com.a", "com.b", "com.c"), sortSearchResults(input, SearchSortOption.BEST_MATCH, rates).map { it.app.packageName })
        assertEquals(listOf("com.c", "com.b", "com.a"), sortSearchResults(input, SearchSortOption.TOP_RATED, rates).map { it.app.packageName })
        assertEquals(listOf("com.b", "com.c", "com.a"), sortSearchResults(input, SearchSortOption.MOST_POPULAR, rates).map { it.app.packageName })
        assertEquals(listOf("com.c", "com.a", "com.b"), sortSearchResults(input, SearchSortOption.SMALLEST_SIZE, rates).map { it.app.packageName })
        assertEquals(listOf("com.b", "com.c", "com.a"), sortSearchResults(input, SearchSortOption.LOWEST_PRICE, rates).map { it.app.packageName })
    }

    @Test
    fun appTypeFiltersAppsVsGamesAccurately() {
        val toolApp = makeItem(pkg = "com.tool", category = "Productivity")
        val actionGame = makeItem(pkg = "com.game", category = "GAME_ACTION")
        val puzzleGame = makeItem(pkg = "com.puzzle", category = "Puzzle")

        val gamesOnly = SearchAdvancedFilters(appType = SearchAppTypeFilter.GAMES_ONLY)
        assertFalse(matchesSearchAdvancedFilters(toolApp, gamesOnly, SearchSourceFilter.RELEVANT))
        assertTrue(matchesSearchAdvancedFilters(actionGame, gamesOnly, SearchSourceFilter.RELEVANT))
        assertTrue(matchesSearchAdvancedFilters(puzzleGame, gamesOnly, SearchSourceFilter.RELEVANT))

        val appsOnly = SearchAdvancedFilters(appType = SearchAppTypeFilter.APPS_ONLY)
        assertTrue(matchesSearchAdvancedFilters(toolApp, appsOnly, SearchSourceFilter.RELEVANT))
        assertFalse(matchesSearchAdvancedFilters(actionGame, appsOnly, SearchSourceFilter.RELEVANT))
        assertFalse(matchesSearchAdvancedFilters(puzzleGame, appsOnly, SearchSourceFilter.RELEVANT))
    }

    @Test
    fun noIapAndNoAdsEnforceRealFlagsAndAllowFoss() {
        val playClean = makeItem(pkg = "com.clean", source = "play", offersIap = false, containsAds = false)
        val playMonetized = makeItem(pkg = "com.ads", source = "play", offersIap = true, containsAds = true)
        val playUnknown = makeItem(pkg = "com.unknown", source = "play", offersIap = null, containsAds = null)
        val fossApp = makeItem(pkg = "org.foss", source = "fdroid", offersIap = null, containsAds = null)

        val noIap = SearchAdvancedFilters(noInAppPurchases = true)
        assertTrue(matchesSearchAdvancedFilters(playClean, noIap, SearchSourceFilter.ALL_SOURCES))
        assertFalse(matchesSearchAdvancedFilters(playMonetized, noIap, SearchSourceFilter.ALL_SOURCES))
        assertFalse(matchesSearchAdvancedFilters(playUnknown, noIap, SearchSourceFilter.ALL_SOURCES))
        assertTrue(matchesSearchAdvancedFilters(fossApp, noIap, SearchSourceFilter.ALL_SOURCES))

        val noAds = SearchAdvancedFilters(noAds = true)
        assertTrue(matchesSearchAdvancedFilters(playClean, noAds, SearchSourceFilter.ALL_SOURCES))
        assertFalse(matchesSearchAdvancedFilters(playMonetized, noAds, SearchSourceFilter.ALL_SOURCES))
        assertFalse(matchesSearchAdvancedFilters(playUnknown, noAds, SearchSourceFilter.ALL_SOURCES))
        assertTrue(matchesSearchAdvancedFilters(fossApp, noAds, SearchSourceFilter.ALL_SOURCES))
    }

    @Test
    fun qualityPopularityAndAgeFiltersWorkAccurately() {
        val highRated = makeItem(pkg = "com.hi", rating = 4.6f, downloadCount = 50_000_000L, ageRating = "Everyone")
        val midRated = makeItem(pkg = "com.mid", rating = 3.8f, downloadCount = 500_000L, ageRating = "Teen")
        val matureApp = makeItem(pkg = "com.mature", rating = 4.7f, downloadCount = 200_000_000L, ageRating = "Mature 17+")

        val min4 = SearchAdvancedFilters(minRating = SearchMinRatingFilter.STAR_4_0)
        assertTrue(matchesSearchAdvancedFilters(highRated, min4, SearchSourceFilter.RELEVANT))
        assertFalse(matchesSearchAdvancedFilters(midRated, min4, SearchSourceFilter.RELEVANT))

        val min10M = SearchAdvancedFilters(minDownloads = SearchMinDownloadsFilter.M_10)
        assertTrue(matchesSearchAdvancedFilters(highRated, min10M, SearchSourceFilter.RELEVANT))
        assertFalse(matchesSearchAdvancedFilters(midRated, min10M, SearchSourceFilter.RELEVANT))

        val everyoneOnly = SearchAdvancedFilters(ageFilter = SearchAgeFilter.EVERYONE)
        assertTrue(matchesSearchAdvancedFilters(highRated, everyoneOnly, SearchSourceFilter.RELEVANT))
        assertFalse(matchesSearchAdvancedFilters(midRated, everyoneOnly, SearchSourceFilter.RELEVANT))
        assertFalse(matchesSearchAdvancedFilters(matureApp, everyoneOnly, SearchSourceFilter.RELEVANT))

        val teen12Under = SearchAdvancedFilters(ageFilter = SearchAgeFilter.TEEN_12_AND_UNDER)
        assertTrue(matchesSearchAdvancedFilters(highRated, teen12Under, SearchSourceFilter.RELEVANT))
        assertTrue(matchesSearchAdvancedFilters(midRated, teen12Under, SearchSourceFilter.RELEVANT))
        assertFalse(matchesSearchAdvancedFilters(matureApp, teen12Under, SearchSourceFilter.RELEVANT))
    }

    @Test
    fun installStatusFilterSeparatesInstalledAndNotInstalled() {
        val installed = makeItem(pkg = "com.inst", isInstalled = true)
        val notInstalled = makeItem(pkg = "com.not", isInstalled = false)

        val onlyInstalled = SearchAdvancedFilters(installStatus = SearchInstallStatusFilter.INSTALLED)
        assertTrue(matchesSearchAdvancedFilters(installed, onlyInstalled, SearchSourceFilter.RELEVANT))
        assertFalse(matchesSearchAdvancedFilters(notInstalled, onlyInstalled, SearchSourceFilter.RELEVANT))

        val onlyNotInstalled = SearchAdvancedFilters(installStatus = SearchInstallStatusFilter.NOT_INSTALLED)
        assertFalse(matchesSearchAdvancedFilters(installed, onlyNotInstalled, SearchSourceFilter.RELEVANT))
        assertTrue(matchesSearchAdvancedFilters(notInstalled, onlyNotInstalled, SearchSourceFilter.RELEVANT))
    }

    @Test
    fun sourceCheckboxesFilterOnlyInAllSourcesAndPreventUncheckingLast() {
        val playItem = makeItem(pkg = "com.play", source = "play")
        val fossItem = makeItem(pkg = "org.foss", source = "fdroid")
        val ghItem = makeItem(pkg = "io.gh", source = "github")
        val archiveItem = makeItem(pkg = "com.arch", source = "archive:uptodown")

        val onlyPlay = SearchAdvancedFilters(
            includePlayInAll = true,
            includeFossInAll = false,
            includeArchiveInAll = false
        )
        assertTrue(matchesSearchAdvancedFilters(playItem, onlyPlay, SearchSourceFilter.ALL_SOURCES))
        assertFalse(matchesSearchAdvancedFilters(fossItem, onlyPlay, SearchSourceFilter.ALL_SOURCES))
        assertFalse(matchesSearchAdvancedFilters(ghItem, onlyPlay, SearchSourceFilter.ALL_SOURCES))
        assertFalse(matchesSearchAdvancedFilters(archiveItem, onlyPlay, SearchSourceFilter.ALL_SOURCES))
        assertTrue(matchesSearchAdvancedFilters(fossItem, onlyPlay, SearchSourceFilter.FDROID))

        val coerced = onlyPlay.copy(includePlayInAll = false).coerceValidSourcesInAll(
            previous = onlyPlay,
            hasFoss = true,
            hasArchive = true
        )
        assertTrue(coerced.includePlayInAll)
    }

    @Test
    fun priceFreePaidOnSaleAndMaxPriceUsdConversionWorkAccurately() {
        val rates = CurrencyRatesState(usdRates = mapOf("USD" to 1.0, "EUR" to 0.92, "SAR" to 3.75))
        val freeApp = makeItem(pkg = "com.free", isFree = true)
        val paidCheapUsd = makeItem(
            pkg = "com.cheap",
            isFree = false,
            formattedPrice = "$2.99",
            rawPriceMicros = 2_990_000L,
            rawCurrencyCode = "USD"
        )
        val paidExpensiveEur = makeItem(
            pkg = "com.eur",
            isFree = false,
            formattedPrice = "€18.40",
            rawPriceMicros = 18_400_000L,
            rawCurrencyCode = "EUR"
        )
        val onSaleFree = makeItem(
            pkg = "com.salefree",
            isFree = true,
            originalPrice = "$4.99",
            isFullDiscountFree = true
        )

        assertTrue(matchesSearchAdvancedFilters(freeApp, SearchAdvancedFilters(priceFilter = SearchPriceFilter.FREE), SearchSourceFilter.RELEVANT, currencyRates = rates))
        assertFalse(matchesSearchAdvancedFilters(paidCheapUsd, SearchAdvancedFilters(priceFilter = SearchPriceFilter.FREE), SearchSourceFilter.RELEVANT, currencyRates = rates))
        assertTrue(matchesSearchAdvancedFilters(paidCheapUsd, SearchAdvancedFilters(priceFilter = SearchPriceFilter.PAID), SearchSourceFilter.RELEVANT, currencyRates = rates))
        assertTrue(matchesSearchAdvancedFilters(onSaleFree, SearchAdvancedFilters(onSaleOnly = true), SearchSourceFilter.RELEVANT, currencyRates = rates))
        assertFalse(matchesSearchAdvancedFilters(paidExpensiveEur, SearchAdvancedFilters(maxPriceStep = 3), SearchSourceFilter.RELEVANT, currencyRates = rates))
        assertTrue(matchesSearchAdvancedFilters(paidExpensiveEur, SearchAdvancedFilters(maxPriceStep = 5), SearchSourceFilter.RELEVANT, currencyRates = rates))
    }

    @Test
    fun maxSizeAndCompatibleOnlyWorkAccurately() {
        val unknownSize = makeItem(pkg = "com.unknown", sizeBytes = 0L)
        val smallApp = makeItem(pkg = "com.small", sizeBytes = 50L * 1024L * 1024L)
        val hugeApp = makeItem(pkg = "com.huge", sizeBytes = 250L * 1024L * 1024L)

        val max100Mb = SearchAdvancedFilters(maxSizeStep = 3)
        assertFalse(matchesSearchAdvancedFilters(unknownSize, max100Mb, SearchSourceFilter.RELEVANT))
        assertTrue(matchesSearchAdvancedFilters(smallApp, max100Mb, SearchSourceFilter.RELEVANT))
        assertFalse(matchesSearchAdvancedFilters(hugeApp, max100Mb, SearchSourceFilter.RELEVANT))

        val arm64App = makeItem(pkg = "com.arm64", versionName = "2.1.0-arm64-v8a")
        val armv7App = makeItem(pkg = "com.armv7", versionName = "2.1.0-armeabi-v7a")
        val compatFilter = SearchAdvancedFilters(compatibleOnly = true)
        assertFalse(matchesSearchAdvancedFilters(arm64App, compatFilter, SearchSourceFilter.RELEVANT, supportedAbis = listOf("armeabi-v7a"), hostSdkInt = 30))
        assertTrue(matchesSearchAdvancedFilters(armv7App, compatFilter, SearchSourceFilter.RELEVANT, supportedAbis = listOf("armeabi-v7a"), hostSdkInt = 30))
    }

    @Test
    fun activeFilterCountAndHydrationFlagIncludeSortAndExpandedFilters() {
        assertEquals(0, SearchAdvancedFilters.Default.activeFilterCount(SearchSourceFilter.ALL_SOURCES, hasFoss = true, hasArchive = true))
        assertFalse(SearchAdvancedFilters.Default.needsFullMetadataHydration())

        val combined = SearchAdvancedFilters(
            sortBy = SearchSortOption.TOP_RATED,
            appType = SearchAppTypeFilter.GAMES_ONLY,
            includeArchiveInAll = false,
            priceFilter = SearchPriceFilter.PAID,
            onSaleOnly = true,
            maxPriceStep = 3,
            noInAppPurchases = true,
            noAds = true,
            minRating = SearchMinRatingFilter.STAR_4_0,
            minDownloads = SearchMinDownloadsFilter.M_1,
            ageFilter = SearchAgeFilter.EVERYONE,
            maxSizeStep = 2,
            installStatus = SearchInstallStatusFilter.NOT_INSTALLED,
            compatibleOnly = true
        )
        assertEquals(14, combined.activeFilterCount(SearchSourceFilter.ALL_SOURCES, hasFoss = true, hasArchive = true))
        assertEquals(13, combined.activeFilterCount(SearchSourceFilter.RELEVANT, hasFoss = true, hasArchive = true))
        assertTrue(combined.needsFullMetadataHydration())
    }
}
