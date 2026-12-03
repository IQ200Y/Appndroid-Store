package com.ios27.appstore.data.settings

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

class RegionManagerTest {

    @After
    fun resetRegionManager() {
        RegionManager.setMode(StoreRegionMode.ACCOUNT_REGION)
        RegionManager.clearAccountCountry(null)
    }

    @Test
    fun mapsUnambiguousPlayCurrenciesToCountryCodes() {
        val expected = mapOf(
            "IQD 9,500" to "IQ",
            "£5.99" to "GB",
            "GBP 4.99" to "GB",
            "₺149,99" to "TR",
            "TRY 89.99" to "TR",
            "SAR 25.00" to "SA",
            "AED 24.99" to "AE",
            "KWD 2.250" to "KW",
            "QAR 25.00" to "QA",
            "EGP 199.99" to "EG",
            "₹599.00" to "IN",
            "INR 499" to "IN",
            "¥980" to "JP",
            "JPY 800" to "JP",
            "₩9,900" to "KR",
            "KRW 8500" to "KR",
            "R$ 29,90" to "BR",
            "BRL 19.99" to "BR",
            "CA$9.99" to "CA",
            "CAD 7.99" to "CA",
            "A$10.99" to "AU",
            "AUD 9.99" to "AU",
            "MX$139.00" to "MX",
            "MXN 129" to "MX",
            "29,99 zł" to "PL",
            "PLN 24.99" to "PL",
            "599,00 ₽" to "RU",
            "RUB 499" to "RU",
            "₴199.00" to "UA",
            "UAH 249" to "UA",
            "IDR 109.000" to "ID",
            "MYR 29.90" to "MY",
            "THB 249.00" to "TH",
            "₫159,000" to "VN",
            "PHP 349.00" to "PH",
            "SGD 9.98" to "SG",
            "HK$58.00" to "HK",
            "NT$230" to "TW",
            "ZAR 119.99" to "ZA",
            "NGN 4,500" to "NG",
            "₪24.90" to "IL",
            "CHF 7.00" to "CH",
            "SEK 79.00" to "SE",
            "NOK 79.00" to "NO",
            "DKK 59.00" to "DK",
            "179,00 Kč" to "CZ",
            "HUF 2,990" to "HU",
            "RON 34.99" to "RO",
            "PKR 1,950" to "PK",
            "BDT 850" to "BD",
            "JOD 4.99" to "JO",
            "OMR 2.900" to "OM",
            "BHD 2.900" to "BH",
            "MAD 69.00" to "MA",
            "DZD 950" to "DZ",
            "TND 22.00" to "TN"
        )

        expected.forEach { (price, country) ->
            assertEquals("Failed for price '$price'", country, RegionManager.countryCodeFromPrice(price))
        }
    }

    @Test
    fun returnsNullForSharedCurrenciesAndFreeOrBlankPrices() {
        assertNull(RegionManager.countryCodeFromPrice(null))
        assertNull(RegionManager.countryCodeFromPrice(""))
        assertNull(RegionManager.countryCodeFromPrice("Free"))
        assertNull(RegionManager.countryCodeFromPrice("$6.99"))
        assertNull(RegionManager.countryCodeFromPrice("USD 6.99"))
        assertNull(RegionManager.countryCodeFromPrice("€7,99"))
        assertNull(RegionManager.countryCodeFromPrice("EUR 7.99"))
    }

    @Test
    fun resolvesTimezoneAndFallbackOrderAndCountryNames() {
        assertEquals("IQ", RegionManager.countryCodeFromTimeZone("Asia/Baghdad"))
        assertEquals("GB", RegionManager.countryCodeFromTimeZone("Europe/London"))
        assertEquals("JP", RegionManager.countryCodeFromTimeZone("Asia/Tokyo"))

        assertEquals(
            "IQ",
            RegionManager.resolveFallbackCountryCode(
                context = null,
                sessionLocale = Locale.US,
                timeZoneId = "Asia/Baghdad",
                defaultLocale = Locale.US
            )
        )
        assertEquals(
            "CA",
            RegionManager.resolveFallbackCountryCode(
                context = null,
                sessionLocale = Locale.CANADA,
                timeZoneId = "Unknown/Zone",
                defaultLocale = Locale.US
            )
        )
        assertEquals(
            "US",
            RegionManager.resolveFallbackCountryCode(
                context = null,
                sessionLocale = Locale("en", ""),
                timeZoneId = "Unknown/Zone",
                defaultLocale = Locale("en", "")
            )
        )

        assertEquals("Iraq", RegionManager.resolveCountryName("iq"))
        assertEquals("United Kingdom", RegionManager.resolveCountryName("GB"))
        assertEquals("United States", RegionManager.resolveCountryName("US"))
    }

    @Test
    fun regionModeControlsEffectiveCountryAndLocale() {
        RegionManager.setAccountCountry("IQ")
        RegionManager.setMode(StoreRegionMode.ACCOUNT_REGION)
        assertEquals("IQ", RegionManager.accountCountryCode.value)
        assertEquals("Iraq", RegionManager.accountCountryName.value)
        assertEquals("IQ", RegionManager.effectiveCountryCode())
        assertEquals(Locale("en", "IQ"), RegionManager.effectiveWebLocale())

        RegionManager.setMode(StoreRegionMode.ALL_REGIONS_GLOBAL)
        assertEquals("US", RegionManager.effectiveCountryCode())
        assertEquals(Locale.US, RegionManager.effectiveWebLocale())
        // Account country itself remains intact when switching back.
        assertEquals("IQ", RegionManager.accountCountryCode.value)
    }
}
