package com.ios27.appstore.data.remote

import android.content.Context
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit

/**
 * Singleton providers for the network stack (OkHttp + Retrofit + Gson).
 *
 * Separate Retrofit instances exist because the primary catalog, the secondary
 * catalog and GitHub live on different hosts. Parsing is lenient: real indexes
 * contain occasional non-standard numeric/string values.
 */
object NetworkModule {

    val gson: Gson by lazy {
        GsonBuilder()
            .setLenient()
            .create()
    }

    /**
     * Root client owning the shared ConnectionPool and Dispatcher. All derived
     * clients use `.newBuilder()` so sockets and worker threads are reused across
     * F-Droid, GitHub, Play web, downloaders and mirrors.
     */
    val baseOkHttpClient: OkHttpClient by lazy {
        val dispatcher = Dispatcher().apply {
            maxRequests = 64
            maxRequestsPerHost = 12
        }
        OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }

    val okHttpClient: OkHttpClient by lazy {
        baseOkHttpClient.newBuilder()
            .addInterceptor { chain ->
                val original = chain.request()
                val request = if (original.header("User-Agent") == null) {
                    original.newBuilder()
                        .header("User-Agent", "iOS27AppStore/1.0 (Android; open-source catalog client)")
                        .build()
                } else {
                    original
                }
                chain.proceed(request)
            }
            .build()
    }

    /** Streaming APK/OBB download client: generous timeouts, unbounded callTimeout. */
    val downloadOkHttpClient: OkHttpClient by lazy {
        baseOkHttpClient.newBuilder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.MILLISECONDS)
            .build()
    }

    /** Short-timeout client for mirror/API resolution probes. */
    val fastOkHttpClient: OkHttpClient by lazy {
        baseOkHttpClient.newBuilder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    /** GitHub requires these headers on every request. */
    private val githubOkHttpClient: OkHttpClient by lazy {
        okHttpClient.newBuilder()
            .addInterceptor { chain ->
                val request = chain.request().newBuilder()
                    .header("Accept", "application/vnd.github+json")
                    .header("X-GitHub-Api-Version", "2022-11-28")
                    .build()
                chain.proceed(request)
            }
            .build()
    }

    private val fdroidRetrofit: Retrofit by lazy { retrofitFor(FdroidApi.BASE_URL, okHttpClient) }
    private val catalogRetrofit: Retrofit by lazy { retrofitFor(CatalogApi.BASE_URL, okHttpClient) }
    private val githubRetrofit: Retrofit by lazy { retrofitFor(GithubApi.BASE_URL, githubOkHttpClient) }

    fun fdroidApi(): FdroidApi = fdroidRetrofit.create(FdroidApi::class.java)

    fun catalogApi(): CatalogApi = catalogRetrofit.create(CatalogApi::class.java)

    /** Secondary adapter with per-URL ETag support (If-None-Match / 304). */
    fun catalogApiWithEtag(context: Context): CatalogApi = Retrofit.Builder()
        .baseUrl(CatalogApi.BASE_URL)
        .client(
            okHttpClient.newBuilder()
                .addInterceptor(EtagInterceptor(context.applicationContext))
                .build()
        )
        .addConverterFactory(GsonConverterFactory.create(gson))
        .build()
        .create(CatalogApi::class.java)

    fun githubApi(): GithubApi = githubRetrofit.create(GithubApi::class.java)

    private fun retrofitFor(baseUrl: String, client: OkHttpClient): Retrofit = Retrofit.Builder()
        .baseUrl(baseUrl)
        .client(client)
        .addConverterFactory(GsonConverterFactory.create(gson))
        .build()
}
