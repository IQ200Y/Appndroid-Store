package com.ios27.appstore.data.settings

import android.content.Context
import android.util.Log
import androidx.compose.runtime.Immutable
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.ios27.appstore.data.remote.NetworkModule
import java.io.File
import java.text.NumberFormat
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

@Immutable
data class CurrencyDisplaySnapshot(
    val mode: StoreCurrencyMode = StoreCurrencyMode.GOOGLE_PLAY_DEFAULT,
    val customCurrencyCode: String = "IQD",
    val rates: CurrencyRatesState = CurrencyRatesState(emptyMap()),
    val languageTag: String = AppLanguageManager.effectiveLanguageKey()
)

/**
 * Fetches, caches (`files/cache/fx_rates_v1.json`, 24h TTL), and exposes daily
 * USD-based exchange rates for all currencies in [CurrencyCatalog].
 */
object CurrencyRepository {

    private const val TAG = "CurrencyRepository"
    private const val CACHE_DIR = "cache"
    private const val CACHE_FILE = "fx_rates_v1.json"
    private const val CACHE_TTL_MS = 24L * 60L * 60L * 1000L

    private const val PRIMARY_FX_URL = "https://open.er-api.com/v6/latest/USD"
    private const val FALLBACK_FX_URL =
        "https://cdn.jsdelivr.net/npm/@fawazahmed0/currency-api@latest/v1/currencies/usd.json"

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val initLock = Any()
    private val refreshMutex = Mutex()

    @Volatile
    private var initialized = false

    @Volatile
    private var diskHydrateJob: Job? = null

    private val _state = MutableStateFlow(
        CurrencyRatesState(usdRates = CurrencyCatalog.FALLBACK_USD_RATES)
    )
    val state: StateFlow<CurrencyRatesState> = _state.asStateFlow()

    val displaySnapshot: StateFlow<CurrencyDisplaySnapshot> = combine(
        SettingsRepository.settings
            .map { it.currencyMode to it.customCurrencyCode }
            .distinctUntilChanged(),
        state,
        AppLanguageManager.currentLanguageTagFlow
    ) { (mode, customCode), rates, langTag ->
        CurrencyDisplaySnapshot(
            mode = mode,
            customCurrencyCode = customCode,
            rates = rates,
            languageTag = AppLanguageManager.effectiveLanguageKey(languageTag = langTag)
        )
    }
        .distinctUntilChanged()
        .stateIn(
            scope = ioScope,
            started = SharingStarted.Eagerly,
            initialValue = CurrencyDisplaySnapshot(
                mode = SettingsRepository.settings.value.currencyMode,
                customCurrencyCode = SettingsRepository.settings.value.customCurrencyCode,
                rates = _state.value,
                languageTag = AppLanguageManager.effectiveLanguageKey()
            )
        )

    private val fxHttpClient: OkHttpClient by lazy {
        NetworkModule.fastOkHttpClient.newBuilder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .callTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    /** Non-blocking cold-start hydration: schedules disk JSON read off the main thread. */
    fun init(context: Context) {
        if (initialized) return
        val appContext = context.applicationContext
        synchronized(initLock) {
            if (initialized) return
            initialized = true
            diskHydrateJob = ioScope.launch {
                val cached = readDiskCache(cacheFile(appContext))
                if (cached != null) {
                    _state.update { current ->
                        if (!current.isLive || cached.updatedAtMs > current.updatedAtMs) cached else current
                    }
                }
            }
        }
    }

    suspend fun refreshIfStale(context: Context, force: Boolean = false) {
        val appContext = context.applicationContext
        init(appContext)
        diskHydrateJob?.join()

        refreshMutex.withLock {
            val current = _state.value
            val now = System.currentTimeMillis()
            val isFresh = current.isLive &&
                current.updatedAtMs > 0L &&
                (now - current.updatedAtMs) < CACHE_TTL_MS
            if (!force && isFresh) return@withLock

            _state.update { it.copy(isRefreshing = true) }
            try {
                val fetched = withContext(Dispatchers.IO) {
                    fetchPrimaryRates() ?: fetchFallbackRates()
                }
                if (fetched != null && fetched.isNotEmpty()) {
                    val merged = LinkedHashMap<String, Double>(CurrencyCatalog.FALLBACK_USD_RATES)
                    merged.putAll(fetched)
                    merged["USD"] = 1.0
                    val updatedAt = System.currentTimeMillis()
                    val next = CurrencyRatesState(
                        usdRates = merged,
                        updatedAtMs = updatedAt,
                        isLive = true,
                        isRefreshing = false
                    )
                    _state.value = next
                    withContext(Dispatchers.IO) {
                        writeDiskCache(cacheFile(appContext), next)
                    }
                } else {
                    _state.update { it.copy(isRefreshing = false) }
                }
            } catch (e: CancellationException) {
                _state.update { it.copy(isRefreshing = false) }
                throw e
            } catch (t: Throwable) {
                runCatching { Log.w(TAG, "refreshIfStale failed: ${t.message}", t) }
                _state.update { it.copy(isRefreshing = false) }
            }
        }
    }

    private fun fetchPrimaryRates(): Map<String, Double>? {
        val body = executeGet(PRIMARY_FX_URL) ?: return null
        return parseOpenErApiResponse(body)
    }

    private fun fetchFallbackRates(): Map<String, Double>? {
        val body = executeGet(FALLBACK_FX_URL) ?: return null
        return parseFawazCurrencyApiResponse(body)
    }

    private fun executeGet(url: String): String? = runCatching {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "iOS27AppStore/1.0 (Android)")
            .build()
        fxHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@runCatching null
            response.body.string()
        }
    }.getOrNull()

    internal fun parseOpenErApiResponse(jsonText: String): Map<String, Double>? = runCatching {
        val root = JsonParser.parseString(jsonText).takeIf { it.isJsonObject }?.asJsonObject
            ?: return@runCatching null
        val ratesObj = root.getAsJsonObject("rates") ?: return@runCatching null
        parseRatesObject(ratesObj)
    }.getOrNull()?.takeIf { it.isNotEmpty() }

    internal fun parseFawazCurrencyApiResponse(jsonText: String): Map<String, Double>? = runCatching {
        val root = JsonParser.parseString(jsonText).takeIf { it.isJsonObject }?.asJsonObject
            ?: return@runCatching null
        val ratesObj = root.getAsJsonObject("usd") ?: return@runCatching null
        parseRatesObject(ratesObj)
    }.getOrNull()?.takeIf { it.isNotEmpty() }

    private fun parseRatesObject(ratesObj: JsonObject): Map<String, Double> {
        val out = LinkedHashMap<String, Double>(200)
        for ((rawKey, element) in ratesObj.entrySet()) {
            val code = rawKey.trim().uppercase(Locale.US)
            if (code.length != 3) continue
            if (!element.isJsonPrimitive) continue
            val value = runCatching { element.asDouble }.getOrDefault(Double.NaN)
            if (value.isFinite() && value > 0.0) {
                out[code] = value
            }
        }
        return out
    }

    private fun readDiskCache(file: File): CurrencyRatesState? = runCatching {
        if (!file.exists() || file.length() <= 0L) return@runCatching null
        val root = JsonParser.parseString(file.readText(Charsets.UTF_8))
            .takeIf { it.isJsonObject }?.asJsonObject ?: return@runCatching null
        val updatedAtMs = runCatching { root.get("updatedAtMs")?.asLong ?: 0L }.getOrDefault(0L)
        val ratesObj = root.getAsJsonObject("usdRates") ?: return@runCatching null
        val parsed = parseRatesObject(ratesObj)
        if (parsed.isEmpty()) return@runCatching null
        val merged = LinkedHashMap<String, Double>(CurrencyCatalog.FALLBACK_USD_RATES)
        merged.putAll(parsed)
        merged["USD"] = 1.0
        CurrencyRatesState(
            usdRates = merged,
            updatedAtMs = updatedAtMs,
            isLive = updatedAtMs > 0L,
            isRefreshing = false
        )
    }.getOrNull()

    private fun writeDiskCache(file: File, state: CurrencyRatesState) {
        runCatching {
            file.parentFile?.let { parent ->
                if (!parent.exists()) parent.mkdirs()
            }
            val ratesJson = JsonObject()
            for ((code, rate) in state.usdRates) {
                if (rate.isFinite() && rate > 0.0) {
                    ratesJson.addProperty(code, rate)
                }
            }
            val payload = JsonObject().apply {
                addProperty("updatedAtMs", state.updatedAtMs)
                add("usdRates", ratesJson)
            }
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(payload.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(payload.toString(), Charsets.UTF_8)
                tmp.delete()
            }
        }.onFailure { err ->
            Log.w(TAG, "Failed writing FX disk cache: ${err.message}")
        }
    }

    private fun cacheFile(context: Context): File =
        File(File(context.filesDir, CACHE_DIR), CACHE_FILE)
}

/**
 * Parses live Google Play prices (across ISO codes, prefixed `$` variants, single
 * currency symbols, and locale separators) and formats them into the user's chosen
 * [StoreCurrencyMode] using [CurrencyRatesState].
 */
object PriceFormatter {

    private val ISO_TOKEN_REGEX = Regex("\\b([A-Z]{3})\\b")
    private val NUMBER_EXTRACT_REGEX = Regex("[0-9]+(?:[.,][0-9]+)*")

    private val PREFIXED_CODES: List<Pair<String, String>> = listOf(
        "US$" to "USD",
        "CA$" to "CAD",
        "AU$" to "AUD",
        "NZ$" to "NZD",
        "HK$" to "HKD",
        "SG$" to "SGD",
        "NT$" to "TWD",
        "MX$" to "MXN",
        "AR$" to "ARS",
        "CL$" to "CLP",
        "CO$" to "COP",
        "R$" to "BRL",
        "S$" to "SGD",
        "A$" to "AUD",
        "C$" to "CAD",
        "E£" to "EGP",
        "LE" to "EGP",
        "SR" to "SAR",
        "د.ع" to "IQD",
        "ر.س" to "SAR",
        "د.ك" to "KWD",
        "د.أ" to "JOD",
        "د.إ" to "AED",
        "ر.ق" to "QAR",
        "د.ب" to "BHD",
        "ر.ع" to "OMR",
        "ج.م" to "EGP",
        "ل.ل" to "LBP",
        "د.م" to "MAD",
        "ل.ت" to "TRY",
        "د.ج" to "DZD",
        "د.ت" to "TND"
    )

    private val SYMBOL_PREFIX_CURRENCIES: Map<String, String> = mapOf(
        "USD" to "$",
        "EUR" to "€",
        "GBP" to "£",
        "TRY" to "₺",
        "INR" to "₹",
        "JPY" to "¥",
        "CNY" to "¥",
        "KRW" to "₩",
        "UAH" to "₴",
        "RUB" to "₽",
        "ILS" to "₪",
        "VND" to "₫",
        "THB" to "฿",
        "PHP" to "₱",
        "NGN" to "₦",
        "BDT" to "৳",
        "CAD" to "CA$",
        "AUD" to "A$",
        "NZD" to "NZ$",
        "HKD" to "HK$",
        "SGD" to "S$",
        "TWD" to "NT$",
        "MXN" to "MX$",
        "BRL" to "R$",
        "ARS" to "AR$"
    )

    private val DOLLAR_COUNTRIES: Map<String, String> = mapOf(
        "US" to "USD",
        "CA" to "CAD",
        "AU" to "AUD",
        "NZ" to "NZD",
        "SG" to "SGD",
        "HK" to "HKD",
        "TW" to "TWD",
        "MX" to "MXN",
        "AR" to "ARS",
        "CL" to "CLP",
        "CO" to "COP"
    )

    private val numberFormatCache = ThreadLocal.withInitial { HashMap<Int, NumberFormat>(4) }

    private fun numberFormatFor(fractionDigits: Int): NumberFormat {
        val map = numberFormatCache.get()!!
        return map.getOrPut(fractionDigits) {
            NumberFormat.getNumberInstance(Locale.US).apply {
                isGroupingUsed = true
                minimumFractionDigits = fractionDigits
                maximumFractionDigits = fractionDigits
            }
        }
    }

    fun formatPrice(
        rawPrice: String?,
        settings: AppSettingsState,
        rates: CurrencyRatesState,
        fallbackSourceCountry: String = RegionManager.effectiveCountryCode(),
        rawPriceMicros: Long = 0L,
        rawCurrencyCode: String? = null
    ): String = formatPrice(
        rawPrice = rawPrice,
        snapshot = CurrencyDisplaySnapshot(
            mode = settings.currencyMode,
            customCurrencyCode = settings.customCurrencyCode,
            rates = rates,
            languageTag = AppLanguageManager.effectiveLanguageKey()
        ),
        rawPriceMicros = rawPriceMicros,
        rawCurrencyCode = rawCurrencyCode,
        fallbackSourceCountry = fallbackSourceCountry
    )

    fun formatPrice(
        rawPrice: String?,
        snapshot: CurrencyDisplaySnapshot,
        rawPriceMicros: Long = 0L,
        rawCurrencyCode: String? = null,
        fallbackSourceCountry: String = RegionManager.accountCountryCode.value
    ): String {
        val raw = rawPrice.orEmpty()
        val trimmed = raw.trim()
        if (isFreeOrZeroLabel(trimmed, rawPriceMicros)) {
            return trimmed
        }
        if (trimmed.isEmpty() && rawPriceMicros <= 0L) return ""

        val activeLang = AppLanguageManager.effectiveLanguageKey(languageTag = snapshot.languageTag)
        val normalizedRawCode = rawCurrencyCode
            ?.trim()
            ?.uppercase(Locale.US)
            ?.takeIf { it.length == 3 && CurrencyCatalog.findByCode(it) != null }

        if (snapshot.mode == StoreCurrencyMode.GOOGLE_PLAY_DEFAULT) {
            if (trimmed.isNotEmpty()) {
                reformatScriptMismatchedPrice(
                    trimmed = trimmed,
                    rawPriceMicros = rawPriceMicros,
                    normalizedRawCode = normalizedRawCode,
                    fallbackSourceCountry = fallbackSourceCountry,
                    activeLang = activeLang
                )?.let { return it }
                return raw
            }
            if (rawPriceMicros > 0L && normalizedRawCode != null) {
                return formatCurrencyAmount(rawPriceMicros.toDouble() / 1_000_000.0, normalizedRawCode)
            }
            return ""
        }

        val targetCode = when (snapshot.mode) {
            StoreCurrencyMode.GOOGLE_PLAY_DEFAULT -> return raw
            StoreCurrencyMode.USD -> "USD"
            StoreCurrencyMode.CUSTOM ->
                CurrencyCatalog.findByCode(snapshot.customCurrencyCode)?.code ?: "IQD"
        }

        val sourceCode = normalizedRawCode ?: detectSourceCurrencyCode(trimmed, fallbackSourceCountry)
        val sourceInfo = CurrencyCatalog.findByCode(sourceCode)
        val amount = if (rawPriceMicros > 0L) {
            rawPriceMicros.toDouble() / 1_000_000.0
        } else {
            parseNumericAmount(trimmed, sourceInfo?.fractionDigits ?: 2)
        }
        if (amount == null || amount <= 0.0) {
            return trimmed
        }

        // Same-currency fast path: return the authentic Play regional price without USD round-trip,
        // while reformatting stale Arabic script/digits when switched to a non-Arabic UI language.
        if (sourceCode == targetCode) {
            if (trimmed.isNotEmpty()) {
                reformatScriptMismatchedPrice(
                    trimmed = trimmed,
                    rawPriceMicros = rawPriceMicros,
                    normalizedRawCode = normalizedRawCode,
                    fallbackSourceCountry = fallbackSourceCountry,
                    activeLang = activeLang
                )?.let { return it }
                val detectedFromText = detectSourceCurrencyCode(trimmed, fallbackSourceCountry)
                if (normalizedRawCode == null || detectedFromText == targetCode) {
                    return trimmed
                }
            }
            return formatCurrencyAmount(amount, targetCode)
        }

        val usdToSource = rateFor(sourceCode, snapshot.rates) ?: return trimmed
        val usdToTarget = rateFor(targetCode, snapshot.rates) ?: return trimmed
        val converted = when {
            sourceCode == "USD" -> amount * usdToTarget
            targetCode == "USD" -> amount / usdToSource
            else -> amount * (usdToTarget / usdToSource)
        }
        return formatCurrencyAmount(converted, targetCode)
    }

    private fun isFreeOrZeroLabel(trimmed: String, rawPriceMicros: Long): Boolean {
        if (trimmed == "0" && rawPriceMicros <= 0L) return true
        return when (trimmed.lowercase(Locale.ROOT)) {
            "free", "gratuit", "gratis", "kostenlos", "ücretsiz",
            "бесплатно", "無料", "무료", "免费", "مجاني", "مجانًا", "مجانا" -> true
            else -> false
        }
    }

    private fun containsArabicScript(input: String): Boolean {
        for (ch in input) {
            if (ch in '\u0600'..'\u06FF' ||
                ch in '\u0660'..'\u0669' ||
                ch in '\u06F0'..'\u06F9'
            ) {
                return true
            }
        }
        return false
    }

    private fun reformatScriptMismatchedPrice(
        trimmed: String,
        rawPriceMicros: Long,
        normalizedRawCode: String?,
        fallbackSourceCountry: String,
        activeLang: String
    ): String? {
        if (activeLang.equals("ar", ignoreCase = true) || !containsArabicScript(trimmed)) {
            return null
        }
        val code = normalizedRawCode ?: detectSourceCurrencyCode(trimmed, fallbackSourceCountry)
        val info = CurrencyCatalog.findByCode(code)
        val amount = if (rawPriceMicros > 0L) {
            rawPriceMicros.toDouble() / 1_000_000.0
        } else {
            parseNumericAmount(trimmed, info?.fractionDigits ?: 2)
        }
        if (amount == null || amount <= 0.0) return null
        return formatCurrencyAmount(amount, code)
    }

    private fun formatCurrencyAmount(amount: Double, targetCode: String): String {
        val targetInfo = CurrencyCatalog.findByCode(targetCode)
        val fractionDigits = targetInfo?.fractionDigits ?: 2
        val formattedNumber = numberFormatFor(fractionDigits).format(amount)
        val prefixSymbol = SYMBOL_PREFIX_CURRENCIES[targetCode]
        return if (prefixSymbol != null) {
            "$prefixSymbol$formattedNumber"
        } else {
            "$formattedNumber $targetCode"
        }
    }

    private fun rateFor(code: String, rates: CurrencyRatesState): Double? {
        if (code == "USD") return 1.0
        return rates.usdRates[code]?.takeIf { it.isFinite() && it > 0.0 }
            ?: CurrencyCatalog.FALLBACK_USD_RATES[code]?.takeIf { it.isFinite() && it > 0.0 }
    }

    internal fun detectSourceCurrencyCode(raw: String, fallbackSourceCountry: String): String {
        val upper = raw.uppercase(Locale.US)

        for ((prefix, code) in PREFIXED_CODES) {
            if (upper.contains(prefix.uppercase(Locale.US))) {
                return code
            }
        }

        for (match in ISO_TOKEN_REGEX.findAll(upper)) {
            val token = match.groupValues[1]
            if (CurrencyCatalog.findByCode(token) != null) {
                return token
            }
        }

        when {
            raw.contains('€') -> return "EUR"
            raw.contains('£') -> return "GBP"
            raw.contains('₺') -> return "TRY"
            raw.contains('₹') -> return "INR"
            raw.contains('¥') || raw.contains('￥') -> {
                return if (fallbackSourceCountry.equals("CN", ignoreCase = true)) "CNY" else "JPY"
            }
            raw.contains('₩') -> return "KRW"
            raw.contains('₴') -> return "UAH"
            raw.contains('₽') -> return "RUB"
            raw.contains('₪') -> return "ILS"
            raw.contains('₫') -> return "VND"
            raw.contains('฿') -> return "THB"
            raw.contains('₱') -> return "PHP"
            raw.contains('₦') -> return "NGN"
            raw.contains('৳') -> return "BDT"
            raw.contains("zł", ignoreCase = true) -> return "PLN"
            raw.contains("Kč", ignoreCase = true) -> return "CZK"
            raw.contains("Fr.", ignoreCase = true) -> return "CHF"
            raw.contains("kr", ignoreCase = true) -> {
                return when (fallbackSourceCountry.uppercase(Locale.US)) {
                    "NO" -> "NOK"
                    "DK" -> "DKK"
                    "IS" -> "ISK"
                    else -> "SEK"
                }
            }
            raw.contains('$') -> {
                val countryUpper = fallbackSourceCountry.trim().uppercase(Locale.US)
                return DOLLAR_COUNTRIES[countryUpper] ?: "USD"
            }
        }

        return CurrencyCatalog.currencyCodeForCountry(fallbackSourceCountry)
    }

    internal fun parseNumericAmount(raw: String, sourceFractionDigits: Int = 2): Double? {
        val normalizedDigits = normalizeDigits(raw)
        val match = NUMBER_EXTRACT_REGEX.find(normalizedDigits) ?: return null
        val token = match.value
        val dotCount = token.count { it == '.' }
        val commaCount = token.count { it == ',' }

        val clean = when {
            dotCount > 0 && commaCount > 0 -> {
                val lastDot = token.lastIndexOf('.')
                val lastComma = token.lastIndexOf(',')
                if (lastComma > lastDot) {
                    token.replace(".", "").replace(',', '.')
                } else {
                    token.replace(",", "")
                }
            }
            commaCount > 1 -> token.replace(",", "")
            commaCount == 1 -> {
                val afterComma = token.substringAfter(',')
                if (afterComma.length == 3 && sourceFractionDigits == 0) {
                    token.replace(",", "")
                } else if (afterComma.length == 3 && token.substringBefore(',').isNotEmpty()) {
                    // e.g. "6,500" or "1,299"
                    token.replace(",", "")
                } else {
                    token.replace(',', '.')
                }
            }
            dotCount > 1 -> token.replace(".", "")
            dotCount == 1 -> {
                val afterDot = token.substringAfter('.')
                if (afterDot.length == 3 && sourceFractionDigits == 0) {
                    token.replace(".", "")
                } else {
                    token
                }
            }
            else -> token
        }
        return clean.toDoubleOrNull()
    }

    private fun normalizeDigits(input: String): String = buildString(input.length) {
        for (ch in input) {
            when (ch) {
                in '\u0660'..'\u0669' -> append(('0'.code + (ch.code - 0x0660)).toChar())
                in '\u06F0'..'\u06F9' -> append(('0'.code + (ch.code - 0x06F0)).toChar())
                '٫' -> append('.')
                '٬', '،' -> append(',')
                '\u061C', '\u200E', '\u200F', '\u202A', '\u202B', '\u202C', '\u202D', '\u202E' -> Unit
                '\u00A0' -> append(' ')
                else -> append(ch)
            }
        }
    }
}
