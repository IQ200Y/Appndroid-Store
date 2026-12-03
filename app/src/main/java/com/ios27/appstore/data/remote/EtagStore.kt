package com.ios27.appstore.data.remote

import android.content.Context
import okhttp3.Interceptor
import okhttp3.Response

/** Per-URL ETag persistence. Missing preferences/corrupt values are never fatal. */
object EtagStore {
    private const val PREFS = "ios27_appstore_etags"

    fun get(context: Context, url: String): String? = try {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(url, null)
            ?.takeIf { it.isNotBlank() }
    } catch (t: Throwable) {
        null
    }

    fun put(context: Context, url: String, etag: String) {
        if (etag.isBlank()) return
        try {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(url, etag)
                .apply()
        } catch (t: Throwable) {
            // ETag caching is an optimization; losing it is harmless.
        }
    }
}

/**
 * OkHttp interceptor that attaches If-None-Match for GET requests and records
 * freshly returned ETags. Retrofit surfaces a 304 as an HttpException, which the
 * repository treats as "success without refresh" (cached rows are left intact).
 */
class EtagInterceptor(private val context: Context) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val url = request.url.toString()
        val cached = if (request.method == "GET") EtagStore.get(context, url) else null
        val requestWithEtag = if (cached != null) {
            request.newBuilder().header("If-None-Match", cached).build()
        } else {
            request
        }
        val response = chain.proceed(requestWithEtag)
        val etag = response.header("ETag")
        if (response.isSuccessful && !etag.isNullOrBlank()) {
            EtagStore.put(context, url, etag)
        }
        return response
    }
}
