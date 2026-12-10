package com.ios27.appstore.data.settings

import android.content.Context
import android.telephony.TelephonyManager
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Tracks the active Store Region preference ([StoreRegionMode.ACCOUNT_REGION] vs
 * [StoreRegionMode.ALL_REGIONS_GLOBAL]) and resolves the effective Play web locale
 * (`hl`/`gl`) used by [com.ios27.appstore.data.remote.play.WebPlaySource].
 */
object RegionManager {

    private val _mode = MutableStateFlow(StoreRegionMode.ACCOUNT_REGION)
    val mode: StateFlow<StoreRegionMode> = _mode.asStateFlow()

    private val _accountCountryCode = MutableStateFlow("US")
    val accountCountryCode: StateFlow<String> = _accountCountryCode.asStateFlow()

    private val _accountCountryName = MutableStateFlow("United States")
    val accountCountryName: StateFlow<String> = _accountCountryName.asStateFlow()

    @Volatile
    private var currentMode: StoreRegionMode = StoreRegionMode.ACCOUNT_REGION

    @Volatile
    private var accountLocale: Locale? = null

    @Volatile
    private var explicitAccountCountry: Boolean = false

    fun setMode(mode: StoreRegionMode) {
        currentMode = mode
        _mode.value = mode
    }

    fun initDeviceFallback(context: Context) {
        if (explicitAccountCountry) return
        val code = resolveFallbackCountryCode(context, sessionLocale = null)
        val name = resolveCountryName(code)
        accountLocale = buildLocale("en", code)
        _accountCountryCode.value = code
        _accountCountryName.value = name
    }

    fun setAccountCountry(countryCode: String?, countryName: String? = null) {
        val normalized = normalizeCountryCode(countryCode) ?: return
        val resolvedName = countryName?.trim()?.takeIf { it.isNotEmpty() } ?: resolveCountryName(normalized)
        explicitAccountCountry = true
        accountLocale = buildLocale("en", normalized)
        _accountCountryCode.value = normalized
        _accountCountryName.value = resolvedName
    }

    fun clearAccountCountry(context: Context? = null) {
        explicitAccountCountry = false
        accountLocale = null
        if (context != null) {
            initDeviceFallback(context)
        } else {
            val code = resolveFallbackCountryCode(context = null, sessionLocale = null)
            accountLocale = buildLocale("en", code)
            _accountCountryCode.value = code
            _accountCountryName.value = resolveCountryName(code)
        }
    }

    fun updateAccountLocale(locale: Locale?) {
        val normalized = normalizeCountryCode(locale?.country) ?: return
        accountLocale = locale ?: buildLocale("en", normalized)
        _accountCountryCode.value = normalized
        _accountCountryName.value = resolveCountryName(normalized)
    }

    fun isAllRegionsGlobal(): Boolean = currentMode == StoreRegionMode.ALL_REGIONS_GLOBAL

    /**
     * Resolves the Play web locale (`hl` + `gl`).
     *
     * In [StoreRegionMode.ALL_REGIONS_GLOBAL], always returns [Locale.US].
     * In [StoreRegionMode.ACCOUNT_REGION], uses the signed-in Google Play country or
     * device fallback while normalizing language to `en` so Play web cluster,
     * category, and pricing parsing stays consistent.
     */
    fun effectiveWebLocale(): Locale {
        if (isAllRegionsGlobal()) return Locale.US
        val country = effectiveCountryCode()
        return if (country == "US") Locale.US else buildLocale("en", country)
    }

    /** Returns the two-letter Play `gl` country code for the active region mode. */
    fun effectiveCountryCode(): String {
        if (isAllRegionsGlobal()) return "US"
        val candidate = _accountCountryCode.value
            .ifBlank { accountLocale?.country.orEmpty() }
            .ifBlank { Locale.getDefault().country }
        return normalizeCountryCode(candidate) ?: "US"
    }

    fun resolveCountryName(countryCode: String): String {
        val normalized = normalizeCountryCode(countryCode) ?: return "United States"
        return Locale.Builder().setRegion(normalized).build()
            .getDisplayCountry(Locale.ENGLISH)
            .trim()
            .takeIf { it.isNotEmpty() }
            ?: normalized
    }

    private fun buildLocale(language: String, region: String): Locale =
        Locale.Builder().setLanguage(language).setRegion(region).build()

    fun normalizeCountryCode(raw: String?): String? {
        val code = raw?.trim()?.uppercase(Locale.US).orEmpty()
        return code.takeIf { it.length == 2 && it.all { ch -> ch in 'A'..'Z' } }
    }

    /**
     * Maps unambiguous Google Play billing currency codes/symbols to ISO-3166-1 alpha-2
     * country codes. Returns `null` for shared currencies (`USD`, `EUR`, `€`, plain `$`)
     * or free/blank prices so callers can fall back to device telephony/timezone signals.
     */
    fun countryCodeFromPrice(rawPrice: String?): String? {
        val price = rawPrice?.trim().orEmpty()
        if (price.isEmpty() || price.equals("Free", ignoreCase = true)) return null

        val upper = price.uppercase(Locale.US)
        // Explicit multi-country / shared currencies (including "US$") must not match sub-prefixes like "S$".
        if (SHARED_CURRENCY_REGEX.containsMatchIn(upper) || US_DOLLAR_PREFIX_REGEX.containsMatchIn(upper)) {
            return null
        }
        if (price.contains('€')) return null

        for ((regex, country) in ISO_CURRENCY_TO_COUNTRY) {
            if (regex.containsMatchIn(upper)) return country
        }

        for ((regex, country) in PREFIX_TO_COUNTRY) {
            if (regex.containsMatchIn(upper)) return country
        }

        // Single-char currency symbols (checked after multi-char prefixes like E£, CA$, R$, MX$, A$)
        return when {
            price.contains('£') -> "GB"
            price.contains('₺') -> "TR"
            price.contains('₹') -> "IN"
            price.contains('¥') || price.contains('￥') -> "JP"
            price.contains('₩') -> "KR"
            price.contains('₴') -> "UA"
            price.contains('₽') -> "RU"
            price.contains('₪') -> "IL"
            price.contains('₫') -> "VN"
            price.contains('฿') -> "TH"
            price.contains('₱') -> "PH"
            price.contains('₦') -> "NG"
            price.contains('৳') -> "BD"
            price.contains("zł", ignoreCase = true) -> "PL"
            price.contains("Kč", ignoreCase = true) -> "CZ"
            else -> null
        }
    }

    fun countryCodeFromTimeZone(timeZoneId: String?): String? {
        val id = timeZoneId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return TIMEZONE_TO_COUNTRY[id]
    }

    fun resolveFallbackCountryCode(
        context: Context?,
        sessionLocale: Locale? = null,
        timeZoneId: String? = TimeZone.getDefault().id,
        defaultLocale: Locale = Locale.getDefault()
    ): String {
        if (context != null) {
            runCatching {
                val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
                normalizeCountryCode(tm?.simCountryIso)?.let { return it }
                normalizeCountryCode(tm?.networkCountryIso)?.let { return it }
            }
        }
        countryCodeFromTimeZone(timeZoneId)?.let { return it }
        normalizeCountryCode(sessionLocale?.country)?.let { return it }
        normalizeCountryCode(defaultLocale.country)?.let { return it }
        return "US"
    }

    private val SHARED_CURRENCY_REGEX = Regex("\\b(USD|EUR|XOF|XAF|XCD)\\b")
    private val US_DOLLAR_PREFIX_REGEX = Regex("(?<![A-Z])US\\$")

    private val ISO_CURRENCY_TO_COUNTRY: List<Pair<Regex, String>> = listOf(
        "IQD" to "IQ",
        "GBP" to "GB",
        "TRY" to "TR",
        "SAR" to "SA",
        "AED" to "AE",
        "KWD" to "KW",
        "QAR" to "QA",
        "EGP" to "EG",
        "INR" to "IN",
        "JPY" to "JP",
        "KRW" to "KR",
        "BRL" to "BR",
        "CAD" to "CA",
        "AUD" to "AU",
        "MXN" to "MX",
        "PLN" to "PL",
        "RUB" to "RU",
        "UAH" to "UA",
        "IDR" to "ID",
        "MYR" to "MY",
        "THB" to "TH",
        "VND" to "VN",
        "PHP" to "PH",
        "SGD" to "SG",
        "HKD" to "HK",
        "TWD" to "TW",
        "ZAR" to "ZA",
        "NGN" to "NG",
        "ILS" to "IL",
        "CHF" to "CH",
        "SEK" to "SE",
        "NOK" to "NO",
        "DKK" to "DK",
        "CZK" to "CZ",
        "HUF" to "HU",
        "RON" to "RO",
        "PKR" to "PK",
        "BDT" to "BD",
        "JOD" to "JO",
        "OMR" to "OM",
        "BHD" to "BH",
        "MAD" to "MA",
        "DZD" to "DZ",
        "TND" to "TN",
        "NZD" to "NZ",
        "COP" to "CO",
        "CLP" to "CL",
        "PEN" to "PE",
        "ARS" to "AR",
        "LBP" to "LB",
        "KZT" to "KZ",
        "GEL" to "GE",
        "BGN" to "BG",
        "RSD" to "RS",
        "ISK" to "IS"
    ).map { (code, country) -> Regex("\\b$code\\b") to country }

    private val PREFIX_TO_COUNTRY: List<Pair<Regex, String>> = listOf(
        "CA$" to "CA",
        "AU$" to "AU",
        "MX$" to "MX",
        "NZ$" to "NZ",
        "SG$" to "SG",
        "HK$" to "HK",
        "NT$" to "TW",
        "A$" to "AU",
        "R$" to "BR",
        "S$" to "SG",
        "E£" to "EG"
    ).map { (prefix, country) -> Regex("(?<![A-Z])${Regex.escape(prefix)}") to country }

    private val TIMEZONE_TO_COUNTRY: Map<String, String> = mapOf(
        "Asia/Baghdad" to "IQ",
        "Europe/London" to "GB",
        "Europe/Belfast" to "GB",
        "Europe/Istanbul" to "TR",
        "Asia/Istanbul" to "TR",
        "Asia/Riyadh" to "SA",
        "Asia/Dubai" to "AE",
        "Asia/Kuwait" to "KW",
        "Asia/Qatar" to "QA",
        "Africa/Cairo" to "EG",
        "Asia/Kolkata" to "IN",
        "Asia/Calcutta" to "IN",
        "Asia/Tokyo" to "JP",
        "Asia/Seoul" to "KR",
        "America/Sao_Paulo" to "BR",
        "America/Fortaleza" to "BR",
        "America/Recife" to "BR",
        "America/Manaus" to "BR",
        "America/Toronto" to "CA",
        "America/Vancouver" to "CA",
        "America/Montreal" to "CA",
        "America/Edmonton" to "CA",
        "America/Winnipeg" to "CA",
        "America/Halifax" to "CA",
        "Australia/Sydney" to "AU",
        "Australia/Melbourne" to "AU",
        "Australia/Brisbane" to "AU",
        "Australia/Perth" to "AU",
        "Australia/Adelaide" to "AU",
        "America/Mexico_City" to "MX",
        "America/Monterrey" to "MX",
        "America/Tijuana" to "MX",
        "Europe/Warsaw" to "PL",
        "Europe/Moscow" to "RU",
        "Europe/Kyiv" to "UA",
        "Europe/Kiev" to "UA",
        "Asia/Jakarta" to "ID",
        "Asia/Makassar" to "ID",
        "Asia/Jayapura" to "ID",
        "Asia/Kuala_Lumpur" to "MY",
        "Asia/Bangkok" to "TH",
        "Asia/Ho_Chi_Minh" to "VN",
        "Asia/Saigon" to "VN",
        "Asia/Manila" to "PH",
        "Asia/Singapore" to "SG",
        "Asia/Hong_Kong" to "HK",
        "Asia/Taipei" to "TW",
        "Africa/Johannesburg" to "ZA",
        "Africa/Lagos" to "NG",
        "Asia/Jerusalem" to "IL",
        "Asia/Tel_Aviv" to "IL",
        "Europe/Zurich" to "CH",
        "Europe/Stockholm" to "SE",
        "Europe/Oslo" to "NO",
        "Europe/Copenhagen" to "DK",
        "Europe/Prague" to "CZ",
        "Europe/Budapest" to "HU",
        "Europe/Bucharest" to "RO",
        "Asia/Karachi" to "PK",
        "Asia/Dhaka" to "BD",
        "Asia/Amman" to "JO",
        "Asia/Muscat" to "OM",
        "Asia/Bahrain" to "BH",
        "Africa/Casablanca" to "MA",
        "Africa/Algiers" to "DZ",
        "Africa/Tunis" to "TN",
        "Pacific/Auckland" to "NZ",
        "Europe/Berlin" to "DE",
        "Europe/Paris" to "FR",
        "Europe/Madrid" to "ES",
        "Europe/Rome" to "IT",
        "Europe/Amsterdam" to "NL",
        "Europe/Brussels" to "BE",
        "Europe/Vienna" to "AT",
        "Europe/Lisbon" to "PT",
        "Europe/Dublin" to "IE",
        "Europe/Athens" to "GR",
        "Europe/Helsinki" to "FI",
        "America/New_York" to "US",
        "America/Chicago" to "US",
        "America/Denver" to "US",
        "America/Los_Angeles" to "US",
        "America/Phoenix" to "US",
        "America/Anchorage" to "US",
        "Pacific/Honolulu" to "US"
    )
}
