package com.ios27.appstore.data.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CurrencyRepositoryAndPriceFormatterTest {

    private val testRates = CurrencyRatesState(
        usdRates = mapOf(
            "USD" to 1.0,
            "IQD" to 1310.0,
            "SAR" to 3.75,
            "KWD" to 0.308,
            "JOD" to 0.71,
            "AED" to 3.6725,
            "EGP" to 49.5,
            "EUR" to 0.92,
            "GBP" to 0.79,
            "TRY" to 34.4,
            "CAD" to 1.40,
            "JPY" to 154.0
        ),
        updatedAtMs = 1_700_000_000_000L,
        isLive = true,
        isRefreshing = false
    )

    @Test
    fun catalogHasFullWorldCurrenciesAndPopularCodes() {
        assertTrue(
            "Expected >= 155 ISO 4217 currencies, got ${CurrencyCatalog.ALL_CURRENCIES.size}",
            CurrencyCatalog.ALL_CURRENCIES.size >= 155
        )
        assertEquals(
            listOf("IQD", "SAR", "KWD", "JOD", "AED", "EGP", "EUR", "GBP", "TRY", "USD"),
            CurrencyCatalog.POPULAR_CODES
        )
        assertEquals(0, CurrencyCatalog.findByCode("IQD")?.fractionDigits)
        assertEquals(0, CurrencyCatalog.findByCode("JPY")?.fractionDigits)
        assertEquals(3, CurrencyCatalog.findByCode("KWD")?.fractionDigits)
        assertEquals(3, CurrencyCatalog.findByCode("JOD")?.fractionDigits)
        assertEquals(3, CurrencyCatalog.findByCode("BHD")?.fractionDigits)
        assertEquals(2, CurrencyCatalog.findByCode("SAR")?.fractionDigits)
        assertEquals(2, CurrencyCatalog.findByCode("USD")?.fractionDigits)
    }

    @Test
    fun catalogSearchSupportsEnglishAndArabicQueries() {
        assertEquals("IQD", CurrencyCatalog.search("Iraq").firstOrNull()?.code)
        assertEquals("IQD", CurrencyCatalog.search("العراق").firstOrNull()?.code)
        assertEquals("SAR", CurrencyCatalog.search("Saudi Arabia").firstOrNull()?.code)
        assertEquals("SAR", CurrencyCatalog.search("السعودية").firstOrNull()?.code)
        assertEquals("KWD", CurrencyCatalog.search("Kuwait").firstOrNull()?.code)
        assertEquals("KWD", CurrencyCatalog.search("الكويت").firstOrNull()?.code)
        assertEquals("JOD", CurrencyCatalog.search("الأردن").firstOrNull()?.code)
        assertEquals("AED", CurrencyCatalog.search("الإمارات").firstOrNull()?.code)
        assertEquals("EGP", CurrencyCatalog.search("مصر").firstOrNull()?.code)
        assertEquals("IQD", CurrencyCatalog.search("iqd").firstOrNull()?.code)
    }

    @Test
    fun currencyRepositoryParsesPrimaryAndFallbackJsonPayloads() {
        val openErJson = """
            {
              "result": "success",
              "base_code": "USD",
              "rates": {
                "USD": 1,
                "IQD": 1310.5,
                "SAR": 3.75,
                "KWD": 0.308,
                "JOD": 0.709
              }
            }
        """.trimIndent()
        val primaryParsed = CurrencyRepository.parseOpenErApiResponse(openErJson)
        assertNotNull(primaryParsed)
        assertEquals(1310.5, primaryParsed!!["IQD"]!!, 0.001)
        assertEquals(3.75, primaryParsed["SAR"]!!, 0.001)

        val fawazJson = """
            {
              "date": "2026-11-24",
              "usd": {
                "usd": 1,
                "iqd": 1308.0,
                "sar": 3.751,
                "eur": 0.918
              }
            }
        """.trimIndent()
        val fallbackParsed = CurrencyRepository.parseFawazCurrencyApiResponse(fawazJson)
        assertNotNull(fallbackParsed)
        assertEquals(1308.0, fallbackParsed!!["IQD"]!!, 0.001)
        assertEquals(0.918, fallbackParsed["EUR"]!!, 0.001)
    }

    @Test
    fun googlePlayDefaultModeReturnsRawPriceUntouched() {
        val settings = AppSettingsState(currencyMode = StoreCurrencyMode.GOOGLE_PLAY_DEFAULT)
        assertEquals("$4.99", PriceFormatter.formatPrice("$4.99", settings, testRates))
        assertEquals("6,500 IQD", PriceFormatter.formatPrice("6,500 IQD", settings, testRates))
        assertEquals("Free", PriceFormatter.formatPrice("Free", settings, testRates))
    }

    @Test
    fun usdAndCustomConversionsFormatAccurately() {
        // $4.9618 -> 6,500 IQD (exact 1310 rate check on round amount $5.00 -> 6,550 IQD)
        val iqdSettings = AppSettingsState(
            currencyMode = StoreCurrencyMode.CUSTOM,
            customCurrencyCode = "IQD"
        )
        assertEquals("6,550 IQD", PriceFormatter.formatPrice("$5.00", iqdSettings, testRates))
        assertEquals("6,537 IQD", PriceFormatter.formatPrice("$4.99", iqdSettings, testRates))

        // SAR (2 decimals): $5.00 * 3.75 = 18.75 SAR
        val sarSettings = AppSettingsState(
            currencyMode = StoreCurrencyMode.CUSTOM,
            customCurrencyCode = "SAR"
        )
        assertEquals("18.75 SAR", PriceFormatter.formatPrice("$5.00", sarSettings, testRates))

        // KWD (3 decimals): $5.00 * 0.308 = 1.540 KWD
        val kwdSettings = AppSettingsState(
            currencyMode = StoreCurrencyMode.CUSTOM,
            customCurrencyCode = "KWD"
        )
        assertEquals("1.540 KWD", PriceFormatter.formatPrice("$5.00", kwdSettings, testRates))

        // JOD (3 decimals): $5.00 * 0.71 = 3.550 JOD
        val jodSettings = AppSettingsState(
            currencyMode = StoreCurrencyMode.CUSTOM,
            customCurrencyCode = "JOD"
        )
        assertEquals("3.550 JOD", PriceFormatter.formatPrice("$5.00", jodSettings, testRates))

        // EUR (2 decimals, symbol prefix): $4.99 * 0.92 = €4.59
        val eurSettings = AppSettingsState(
            currencyMode = StoreCurrencyMode.CUSTOM,
            customCurrencyCode = "EUR"
        )
        assertEquals("€4.59", PriceFormatter.formatPrice("$4.99", eurSettings, testRates))

        // Converting back from IQD / EUR / CA$ to USD
        val usdSettings = AppSettingsState(currencyMode = StoreCurrencyMode.USD)
        assertEquals("$5.00", PriceFormatter.formatPrice("IQD 6,550", usdSettings, testRates))
        assertEquals("$4.99", PriceFormatter.formatPrice("4,59 €", usdSettings, testRates))
        assertEquals("$5.00", PriceFormatter.formatPrice("CA$7.00", usdSettings, testRates))
        // Ambiguous "$" with CA fallback country resolves as CAD
        assertEquals(
            "$5.00",
            PriceFormatter.formatPrice("$7.00", usdSettings, testRates, fallbackSourceCountry = "CA")
        )
    }

    @Test
    fun freeAppsZeroPricesAndSalePairsFormatCleanly() {
        val iqdSettings = AppSettingsState(
            currencyMode = StoreCurrencyMode.CUSTOM,
            customCurrencyCode = "IQD"
        )
        // Free / zero prices remain untouched
        assertEquals("", PriceFormatter.formatPrice("", iqdSettings, testRates))
        assertEquals("", PriceFormatter.formatPrice(null, iqdSettings, testRates))
        assertEquals("Free", PriceFormatter.formatPrice("Free", iqdSettings, testRates))
        assertEquals("0", PriceFormatter.formatPrice("0", iqdSettings, testRates))
        assertEquals("$0.00", PriceFormatter.formatPrice("$0.00", iqdSettings, testRates))

        // Active discount pair: both discounted & original price convert cleanly
        val salePrice = PriceFormatter.formatPrice("$1.99", iqdSettings, testRates)
        val originalPrice = PriceFormatter.formatPrice("$4.99", iqdSettings, testRates)
        assertEquals("2,607 IQD", salePrice)
        assertEquals("6,537 IQD", originalPrice)

        // 100%-off temporary free sale: current stays "Free", strike-through original converts
        val hundredOffCurrent = PriceFormatter.formatPrice("Free", iqdSettings, testRates)
        val hundredOffOriginal = PriceFormatter.formatPrice("$6.99", iqdSettings, testRates)
        assertEquals("Free", hundredOffCurrent)
        assertEquals("9,157 IQD", hundredOffOriginal)
    }

    @Test
    fun displaySnapshotSameCurrencyFastPathAndMicrosConversion() {
        val iqdSnapshot = CurrencyDisplaySnapshot(
            mode = StoreCurrencyMode.CUSTOM,
            customCurrencyCode = "IQD",
            rates = testRates
        )
        val usdSnapshot = CurrencyDisplaySnapshot(
            mode = StoreCurrencyMode.USD,
            customCurrencyCode = "IQD",
            rates = testRates
        )
        val defaultSnapshot = CurrencyDisplaySnapshot(
            mode = StoreCurrencyMode.GOOGLE_PLAY_DEFAULT,
            customCurrencyCode = "IQD",
            rates = testRates
        )

        // Same-currency fast path: IQD 1,500 returned cleanly without USD round-trip
        assertEquals(
            "IQD 1,500",
            PriceFormatter.formatPrice(
                rawPrice = "IQD 1,500",
                snapshot = iqdSnapshot,
                rawPriceMicros = 1_500_000_000L,
                rawCurrencyCode = "IQD",
                fallbackSourceCountry = "IQ"
            )
        )
        assertEquals(
            "IQD 1,500",
            PriceFormatter.formatPrice(
                rawPrice = "IQD 1,500",
                snapshot = defaultSnapshot,
                rawPriceMicros = 1_500_000_000L,
                rawCurrencyCode = "IQD",
                fallbackSourceCountry = "IQ"
            )
        )

        // Cross-currency IQD -> USD using rawPriceMicros (1500 / 1310 = $1.145 -> $1.15)
        assertEquals(
            "$1.15",
            PriceFormatter.formatPrice(
                rawPrice = "IQD 1,500",
                snapshot = usdSnapshot,
                rawPriceMicros = 1_500_000_000L,
                rawCurrencyCode = "IQD",
                fallbackSourceCountry = "IQ"
            )
        )

        // Cross-currency USD -> IQD using rawPriceMicros ($6.99 * 1310 = 9,157 IQD)
        assertEquals(
            "9,157 IQD",
            PriceFormatter.formatPrice(
                rawPrice = "$6.99",
                snapshot = iqdSnapshot,
                rawPriceMicros = 6_990_000L,
                rawCurrencyCode = "USD",
                fallbackSourceCountry = "US"
            )
        )

        // 100%-off temporary free sale preserves Free verbatim, while full price converts cleanly
        assertEquals(
            "Free",
            PriceFormatter.formatPrice(
                rawPrice = "Free",
                snapshot = iqdSnapshot,
                rawPriceMicros = 0L,
                rawCurrencyCode = "IQD",
                fallbackSourceCountry = "IQ"
            )
        )
        assertEquals(
            "$1.15",
            PriceFormatter.formatPrice(
                rawPrice = "IQD 1,500",
                snapshot = usdSnapshot,
                rawPriceMicros = 1_500_000_000L,
                rawCurrencyCode = "IQD",
                fallbackSourceCountry = "IQ"
            )
        )
    }

    @Test
    fun threadLocalNumberFormatCachePreservesFractionDigitsAcrossCurrencies() {
        val kwdSnapshot = CurrencyDisplaySnapshot(StoreCurrencyMode.CUSTOM, "KWD", testRates)
        val iqdSnapshot = CurrencyDisplaySnapshot(StoreCurrencyMode.CUSTOM, "IQD", testRates)
        val sarSnapshot = CurrencyDisplaySnapshot(StoreCurrencyMode.CUSTOM, "SAR", testRates)
        val eurSnapshot = CurrencyDisplaySnapshot(StoreCurrencyMode.CUSTOM, "EUR", testRates)

        repeat(10) {
            assertEquals("1.540 KWD", PriceFormatter.formatPrice("$5.00", kwdSnapshot, 5_000_000L, "USD"))
            assertEquals("6,550 IQD", PriceFormatter.formatPrice("$5.00", iqdSnapshot, 5_000_000L, "USD"))
            assertEquals("18.75 SAR", PriceFormatter.formatPrice("$5.00", sarSnapshot, 5_000_000L, "USD"))
            assertEquals("€4.59", PriceFormatter.formatPrice("$4.99", eurSnapshot, 4_990_000L, "USD"))
        }
    }

    @Test
    fun staleArabicPriceReformatsDynamicallyWhenLanguageSwitchesToEnglish() {
        val enDefault = CurrencyDisplaySnapshot(
            mode = StoreCurrencyMode.GOOGLE_PLAY_DEFAULT,
            customCurrencyCode = "IQD",
            rates = testRates,
            languageTag = "en"
        )
        val enIqd = CurrencyDisplaySnapshot(
            mode = StoreCurrencyMode.CUSTOM,
            customCurrencyCode = "IQD",
            rates = testRates,
            languageTag = "en"
        )
        val arDefault = CurrencyDisplaySnapshot(
            mode = StoreCurrencyMode.GOOGLE_PLAY_DEFAULT,
            customCurrencyCode = "IQD",
            rates = testRates,
            languageTag = "ar"
        )

        assertEquals(
            "10,450 IQD",
            PriceFormatter.formatPrice(
                rawPrice = "١٠٬٤٥٠ د.ع.",
                snapshot = enDefault,
                rawPriceMicros = 10_450_000_000L,
                rawCurrencyCode = "IQD",
                fallbackSourceCountry = "IQ"
            )
        )
        assertEquals(
            "10,450 IQD",
            PriceFormatter.formatPrice(
                rawPrice = "١٠٬٤٥٠ د.ع.",
                snapshot = enIqd,
                rawPriceMicros = 10_450_000_000L,
                rawCurrencyCode = "IQD",
                fallbackSourceCountry = "IQ"
            )
        )
        assertEquals(
            "١٠٬٤٥٠ د.ع.",
            PriceFormatter.formatPrice(
                rawPrice = "١٠٬٤٥٠ د.ع.",
                snapshot = arDefault,
                rawPriceMicros = 10_450_000_000L,
                rawCurrencyCode = "IQD",
                fallbackSourceCountry = "IQ"
            )
        )
    }
}
