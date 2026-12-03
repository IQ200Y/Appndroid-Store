package com.ios27.appstore.data.remote.play

import com.aurora.gplayapi.net.CachePolicy
import com.aurora.gplayapi.net.HttpEngine
import com.aurora.gplayapi.net.HttpMethod
import com.aurora.gplayapi.net.HttpResponse
import com.aurora.gplayapi.net.PlayRequest
import com.aurora.gplayapi.net.RequestBody as PlayRequestBody
import com.ios27.appstore.data.remote.NetworkModule
import com.ios27.appstore.data.settings.AppLanguageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.CacheControl
import okhttp3.Call
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * OkHttp-backed [HttpEngine] adapter for Aurora `gplayapi`.
 *
 * Supports GET/POST requests, query parameters, custom DFE/Auth headers, raw protobuf
 * and form payloads, cache policies, coroutine cancellation, and Play HTTP status codes.
 */
class OkHttpPlayHttpClient(
    private val client: OkHttpClient = NetworkModule.baseOkHttpClient
) : HttpEngine {

    override suspend fun execute(request: PlayRequest): HttpResponse {
        val call = client.newCall(buildOkHttpRequest(request))
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            Dispatchers.IO.asExecutor().execute {
                continuation.resumeWith(runCatching { call.readResponse() })
            }
        }
    }

    /** Convenience GET wrapper returning a `gplayapi` [HttpResponse]. */
    suspend fun get(
        url: String,
        headers: Map<String, String> = emptyMap(),
        query: Map<String, String> = emptyMap()
    ): HttpResponse = execute(
        PlayRequest(
            method = HttpMethod.GET,
            url = url,
            headers = headers,
            query = query
        )
    )

    /** Convenience POST wrapper returning a `gplayapi` [HttpResponse]. */
    suspend fun post(
        url: String,
        headers: Map<String, String> = emptyMap(),
        query: Map<String, String> = emptyMap(),
        body: PlayRequestBody? = null
    ): HttpResponse = execute(
        PlayRequest(
            method = HttpMethod.POST,
            url = url,
            headers = headers,
            query = query,
            body = body
        )
    )

    private fun Call.readResponse(): HttpResponse = execute().use { response ->
        HttpResponse(
            code = response.code,
            body = response.body?.bytes() ?: ByteArray(0),
            headers = response.headers.toMultimap().mapValues { it.value.joinToString(",") },
            message = response.message
        )
    }

    internal fun buildOkHttpRequest(request: PlayRequest): Request {
        val httpUrl = request.url
            .toHttpUrl()
            .newBuilder()
            .apply {
                request.query.forEach { (key, value) ->
                    addQueryParameter(key, value)
                }
            }
            .build()

        val builder = Request.Builder().url(httpUrl)
        val dropExplicitContentType =
            request.method == HttpMethod.GET || request.body is PlayRequestBody.Bytes

        request.headers.forEach { (name, value) ->
            if (dropExplicitContentType && name.equals("Content-Type", ignoreCase = true)) {
                return@forEach
            }
            builder.header(name, value)
        }
        if (request.headers.keys.none { it.equals("Accept-Language", ignoreCase = true) }) {
            builder.header("Accept-Language", AppLanguageManager.acceptLanguageHeader())
        }

        when (request.method) {
            HttpMethod.GET -> builder.get()
            HttpMethod.POST -> builder.post(toOkHttpBody(request.body))
        }

        when (request.cachePolicy) {
            CachePolicy.Default -> Unit
            CachePolicy.NoCache -> builder.cacheControl(CacheControl.FORCE_NETWORK)
            CachePolicy.CacheOnly -> builder.cacheControl(CacheControl.FORCE_CACHE)
        }

        return builder.build()
    }

    private fun toOkHttpBody(body: PlayRequestBody?): okhttp3.RequestBody = when (body) {
        is PlayRequestBody.Bytes ->
            body.bytes.toRequestBody(body.contentType.toMediaTypeOrNull())
        is PlayRequestBody.Form ->
            FormBody.Builder().apply {
                body.fields.forEach { (key, value) -> add(key, value) }
            }.build()
        null -> ByteArray(0).toRequestBody(null)
    }

    companion object {
        /**
         * Parses Google `/auth` `key=value` line responses into a lookup map.
         * Values may themselves contain `=`, so only the first `=` on each line is split.
         */
        internal fun parseAuthKeyValues(raw: String): Map<String, String> =
            raw.lineSequence()
                .mapNotNull { line ->
                    val trimmed = line.trim()
                    if (trimmed.isEmpty()) return@mapNotNull null
                    val sep = trimmed.indexOf('=')
                    if (sep <= 0) return@mapNotNull null
                    trimmed.substring(0, sep).trim() to trimmed.substring(sep + 1).trim()
                }
                .toMap()
    }
}
