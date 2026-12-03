package com.ios27.appstore.data.remote.play

import com.google.gson.JsonArray
import com.google.gson.JsonNull
import com.google.gson.JsonParser
import com.ios27.appstore.data.remote.NetworkModule
import com.ios27.appstore.data.settings.AppLanguageManager
import com.ios27.appstore.data.settings.RegionManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.URLEncoder
import java.util.Collections
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Live English & Arabic search autocomplete source backed by Google Play's web
 * `teXCtc` batchexecute RPC (`SearchSuggestionQueryBuilder`), supplemented up to
 * [limit] by Google's Firefox autocomplete endpoint (`suggestqueries.google.com`).
 */
class PlayAutocompleteSource internal constructor(
    private val httpClient: OkHttpClient = NetworkModule.fastOkHttpClient,
    private val nowMs: () -> Long = { System.currentTimeMillis() }
) {

    private data class CacheEntry(
        val suggestions: List<String>,
        val fetchedLimit: Int,
        val cachedAtMs: Long
    )

    private val cache: MutableMap<String, CacheEntry> = Collections.synchronizedMap(
        object : LinkedHashMap<String, CacheEntry>(CACHE_MAX_ENTRIES, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CacheEntry>?): Boolean =
                size > CACHE_MAX_ENTRIES
        }
    )

    suspend fun fetchSuggestions(query: String, limit: Int = 10): List<String> {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty() || limit <= 0) return emptyList()

        val queryLang = detectLanguageCode(cleanQuery)
        val hl = if (queryLang == "ar") "ar" else AppLanguageManager.effectiveLanguageKey()
        val gl = RegionManager.effectiveCountryCode()
        val cacheKey = "$hl|$gl|${cleanQuery.lowercase(Locale.ROOT)}"
        val now = nowMs()
        synchronized(cache) {
            val cached = cache[cacheKey]
            if (cached != null &&
                now - cached.cachedAtMs < CACHE_TTL_MS &&
                (cached.suggestions.size >= limit || cached.fetchedLimit >= limit)
            ) {
                return cached.suggestions.take(limit)
            }
        }

        val targetFetchLimit = maxOf(limit, DEFAULT_LIMIT)
        return withContext(Dispatchers.IO) {
            val merged = ArrayList<String>(targetFetchLimit)
            val seen = HashSet<String>(targetFetchLimit * 2)

            fun appendUnique(items: List<String>) {
                for (raw in items) {
                    if (merged.size >= targetFetchLimit) break
                    val clean = raw.trim()
                    if (clean.isNotEmpty() && seen.add(clean.lowercase(Locale.ROOT))) {
                        merged += clean
                    }
                }
            }

            val playItems = try {
                fetchPlayBatchSuggestions(cleanQuery, hl, gl)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                emptyList()
            }
            appendUnique(playItems)

            if (merged.size < targetFetchLimit) {
                val googleItems = try {
                    fetchGoogleFirefoxSuggestions(cleanQuery, hl, gl)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    emptyList()
                }
                appendUnique(googleItems)
            }

            if (merged.isNotEmpty()) {
                synchronized(cache) {
                    cache[cacheKey] = CacheEntry(
                        suggestions = merged.toList(),
                        fetchedLimit = targetFetchLimit,
                        cachedAtMs = nowMs()
                    )
                }
            }
            merged.take(limit)
        }
    }

    private suspend fun fetchPlayBatchSuggestions(query: String, hl: String, gl: String): List<String> {
        val innerPayload = JsonArray().apply {
            add(JsonNull.INSTANCE)
            add(JsonArray().apply { add(query) })
            add(JsonArray().apply { add(10) })
            add(JsonArray().apply {
                add(2)
                add(1)
            })
            add(4)
        }.toString()

        val outerPayload = JsonArray().apply {
            add(JsonArray().apply {
                add(JsonArray().apply {
                    add("teXCtc")
                    add(innerPayload)
                    add(JsonNull.INSTANCE)
                    add("SearchSuggestionQueryBuilder@$query")
                })
            })
        }.toString()

        val encodedBody = "f.req=${URLEncoder.encode(outerPayload, "UTF-8")}"
        val request = Request.Builder()
            .url("https://play.google.com/_/PlayStoreUi/data/batchexecute?rpcids=teXCtc&hl=$hl&gl=$gl")
            .post(encodedBody.toRequestBody(FORM_MEDIA_TYPE))
            .header("User-Agent", CHROME_USER_AGENT)
            .header("Accept-Language", AppLanguageManager.acceptLanguageHeader())
            .header("Origin", "https://play.google.com")
            .header("Referer", "https://play.google.com/")
            .build()

        val body = awaitBodyString(request) ?: return emptyList()
        return parsePlayBatchSuggestResponse(body)
    }

    private suspend fun fetchGoogleFirefoxSuggestions(query: String, hl: String, gl: String): List<String> {
        val encodedQuery = URLEncoder.encode(query, "UTF-8")
        val url = "https://suggestqueries.google.com/complete/search?client=firefox&hl=$hl&gl=$gl&q=$encodedQuery"
        val request = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", CHROME_USER_AGENT)
            .header("Accept-Language", AppLanguageManager.acceptLanguageHeader())
            .build()

        val body = awaitBodyString(request) ?: return emptyList()
        return parseGoogleFirefoxSuggestResponse(body)
    }

    private suspend fun awaitBodyString(request: Request): String? =
        suspendCancellableCoroutine { cont ->
            val call = httpClient.newCall(request)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use { resp ->
                        if (!resp.isSuccessful) {
                            if (cont.isActive) cont.resume(null)
                            return
                        }
                        val text = runCatching { resp.body.string() }.getOrNull()
                        if (cont.isActive) cont.resume(text)
                    }
                }
            })
        }

    companion object {
        private const val DEFAULT_LIMIT = 10
        private const val CACHE_TTL_MS = 10L * 60L * 1000L
        private const val CACHE_MAX_ENTRIES = 256
        private val FORM_MEDIA_TYPE = "application/x-www-form-urlencoded;charset=UTF-8".toMediaType()
        private const val CHROME_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

        private val defaultInstance by lazy { PlayAutocompleteSource() }

        /** Returns `"ar"` if [query] contains any Arabic script character, else `"en"`. */
        fun detectLanguageCode(query: String): String {
            for (i in 0 until query.length) {
                val ch = query[i]
                if (ch in '\u0600'..'\u06FF' ||
                    ch in '\u0750'..'\u077F' ||
                    ch in '\u08A0'..'\u08FF'
                ) {
                    return "ar"
                }
            }
            return "en"
        }

        /**
         * Parses Google Play `batchexecute?rpcids=teXCtc` responses where lines
         * starting with `[[` hold `[["wrb.fr","teXCtc", innerJsonString, ...]]`
         * and `innerJson[0]` lists `[suggestionText, ...]` entries.
         */
        fun parsePlayBatchSuggestResponse(body: String): List<String> {
            if (body.isBlank()) return emptyList()
            val results = ArrayList<String>(10)
            val seen = HashSet<String>(16)

            for (rawLine in body.lineSequence()) {
                val line = rawLine.trimStart().let {
                    if (it.startsWith(")]}'")) it.substring(4).trimStart() else it
                }
                if (!line.startsWith("[[")) continue

                val outer = runCatching { JsonParser.parseString(line) }
                    .getOrNull()
                    ?.takeIf { it.isJsonArray }
                    ?.asJsonArray
                    ?: continue

                for (i in 0 until outer.size()) {
                    val frameEl = outer[i]
                    if (!frameEl.isJsonArray) continue
                    val frame = frameEl.asJsonArray
                    if (frame.size() < 3) continue
                    val rpcKind = frame[0].takeIf { it.isJsonPrimitive }?.asString
                    val rpcId = frame[1].takeIf { it.isJsonPrimitive }?.asString
                    if (rpcKind != null && rpcKind != "wrb.fr") continue
                    if (rpcId != null && rpcId != "teXCtc") continue

                    val payloadEl = frame[2]
                    if (!payloadEl.isJsonPrimitive || !payloadEl.asJsonPrimitive.isString) continue
                    val innerStr = payloadEl.asString
                    if (innerStr.isBlank()) continue

                    val innerArray = runCatching { JsonParser.parseString(innerStr) }
                        .getOrNull()
                        ?.takeIf { it.isJsonArray }
                        ?.asJsonArray
                        ?: continue
                    if (innerArray.size() == 0 || !innerArray[0].isJsonArray) continue

                    val entries = innerArray[0].asJsonArray
                    for (j in 0 until entries.size()) {
                        val entryEl = entries[j]
                        if (!entryEl.isJsonArray) continue
                        val entry = entryEl.asJsonArray
                        if (entry.size() == 0) continue
                        val textEl = entry[0]
                        if (!textEl.isJsonPrimitive || !textEl.asJsonPrimitive.isString) continue
                        val text = textEl.asString.trim()
                        if (text.isNotEmpty() && seen.add(text.lowercase(Locale.ROOT))) {
                            results += text
                        }
                    }
                }
            }
            return results
        }

        /**
         * Parses `https://suggestqueries.google.com/complete/search?client=firefox...`
         * responses of shape `["query", ["s1", "s2", ...]]`.
         */
        fun parseGoogleFirefoxSuggestResponse(body: String): List<String> {
            if (body.isBlank()) return emptyList()
            val root = runCatching { JsonParser.parseString(body.trim()) }
                .getOrNull()
                ?.takeIf { it.isJsonArray }
                ?.asJsonArray
                ?: return emptyList()
            if (root.size() < 2 || !root[1].isJsonArray) return emptyList()

            val items = root[1].asJsonArray
            val results = ArrayList<String>(items.size())
            val seen = HashSet<String>(items.size() * 2)
            for (i in 0 until items.size()) {
                val el = items[i]
                if (!el.isJsonPrimitive || !el.asJsonPrimitive.isString) continue
                val text = el.asString.trim()
                if (text.isNotEmpty() && seen.add(text.lowercase(Locale.ROOT))) {
                    results += text
                }
            }
            return results
        }

        suspend fun fetchSuggestions(query: String, limit: Int = 10): List<String> =
            defaultInstance.fetchSuggestions(query, limit)
    }
}
