package com.ios27.appstore.data.settings

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class MirrorPingServiceTest {

    private lateinit var server: HttpServer
    private lateinit var executor: ExecutorService
    private var port: Int = 0
    private val http = OkHttpClient.Builder()
        .connectTimeout(2, TimeUnit.SECONDS)
        .readTimeout(2, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()

    @Before
    fun startServer() {
        executor = Executors.newCachedThreadPool()
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = executor
        port = server.address.port
    }

    @After
    fun stopServer() {
        server.stop(0)
        executor.shutdownNow()
    }

    private suspend fun startWarmedServer() {
        server.createContext("/_warmup") { ex ->
            ex.sendResponseHeaders(200, 2)
            ex.responseBody.use { it.write("OK".toByteArray()) }
            ex.close()
        }
        server.start()
        withContext(Dispatchers.IO) {
            coroutineScope {
                List(4) {
                    async {
                        val req = Request.Builder().url("http://127.0.0.1:$port/_warmup").get().build()
                        http.newCall(req).execute().close()
                    }
                }.awaitAll()
            }
        }
    }

    @Test
    fun probesAllMirrorsConcurrentlyAndClassifiesAvailableSlowAndUnavailable() = runBlocking {
        val apkPureMethods = mutableListOf<String>()

        // Play storefront: fast 200 -> AVAILABLE
        server.createContext("/play/details") { ex ->
            if (ex.requestMethod == "HEAD") {
                ex.sendResponseHeaders(200, -1)
            } else {
                ex.sendResponseHeaders(200, 2)
                ex.responseBody.use { it.write("OK".toByteArray()) }
            }
            ex.close()
        }
        // APKPure: /APK/ returns 405 on HEAD then 206 on GET Range=bytes=0-0 (with >800ms delay => SLOW)
        server.createContext("/apkpure/b/APK/com.example.app") { ex ->
            apkPureMethods += ex.requestMethod
            if (ex.requestMethod == "HEAD") {
                ex.sendResponseHeaders(405, -1)
                ex.close()
            } else {
                Thread.sleep(850)
                ex.sendResponseHeaders(206, 1)
                ex.responseBody.use { it.write(byteArrayOf(0x50)) }
                ex.close()
            }
        }
        // Aptoide: 200 with valid file.path => AVAILABLE
        server.createContext("/aptoide/getMeta") { ex ->
            val body = """{"nodes":{"meta":{"data":{"file":{"path":"https://cdn.aptoide/app.apk"}}}}}""".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
            ex.close()
        }
        // F-Droid: primary 404, IzzyOnDroid 200 => AVAILABLE
        server.createContext("/fdroid/api/v1/packages/com.example.app") { ex ->
            ex.sendResponseHeaders(404, -1)
            ex.close()
        }
        server.createContext("/izzy/api/v1/packages/com.example.app") { ex ->
            if (ex.requestMethod == "HEAD") {
                ex.sendResponseHeaders(200, -1)
            } else {
                val body = """{"suggestedVersionCode":1}""".toByteArray()
                ex.sendResponseHeaders(200, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
            ex.close()
        }
        server.createContext("/uptodown/search/com.example.app") { ex ->
            ex.responseHeaders.add("Location", "http://127.0.0.1:$port/uptodown/download")
            ex.sendResponseHeaders(302, -1)
            ex.close()
        }
        server.createContext("/uptodown/download") { ex ->
            val body = """<button id="detail-download-button" data-file-id="12345">Download</button>""".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
            ex.close()
        }
        server.createContext("/apkcombo/downloader") { ex ->
            if (ex.requestMethod == "HEAD") {
                ex.sendResponseHeaders(403, -1)
            } else {
                ex.sendResponseHeaders(206, 1)
                ex.responseBody.use { it.write(byteArrayOf(0x3C)) }
            }
            ex.close()
        }
        server.createContext("/apkmirror/") { ex ->
            val body = """<div id="content"><div class="listWidget"><a href="/apk/example/app/app-1-0-android-apk-download/">Example</a></div></div>""".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
            ex.close()
        }
        server.createContext("/apk/example/app/app-1-0-android-apk-download/") { ex ->
            val body = """<html><body><a href="https://play.google.com/store/apps/details?id=com.example.app">Play</a></body></html>""".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
            ex.close()
        }
        startWarmedServer()

        val config = MirrorPingService.ProbeConfig(
            httpClient = http,
            playDetailsProber = null,
            playStorefrontBaseUrl = "http://127.0.0.1:$port/play/details",
            apkPureBaseUrl = "http://127.0.0.1:$port/apkpure",
            uptodownSearchBaseUrl = "http://127.0.0.1:$port/uptodown/search/",
            apkComboBaseUrl = "http://127.0.0.1:$port/apkcombo/downloader?package=",
            aptoideGetMetaBaseUrl = "http://127.0.0.1:$port/aptoide/getMeta?package_name=",
            fdroidApiBases = listOf(
                "http://127.0.0.1:$port/fdroid/api/v1/packages/" to "HTTP 200",
                "http://127.0.0.1:$port/izzy/api/v1/packages/" to "IzzyOnDroid HTTP 200"
            ),
            izzyOnDroidApiBase = "http://127.0.0.1:$port/izzy/api/v1/packages/",
            apkMirrorBaseUrl = "http://127.0.0.1:$port/apkmirror/?s=",
            timeoutMs = 2_000L
        )

        val results = MirrorPingService.probeMirrorsWithConfig("com.example.app", config)
        assertEquals(8, results.size)

        val play = results.getValue(DownloadSourceId.GOOGLE_PLAY)
        assertTrue(play.reachable)
        assertNotNull(play.pingMs)
        assertEquals(MirrorPingStatus.AVAILABLE, play.status)

        val apkPure = results.getValue(DownloadSourceId.APKPURE)
        assertTrue(apkPure.reachable)
        assertTrue((apkPure.pingMs ?: 0) >= 801)
        assertEquals(MirrorPingStatus.SLOW, apkPure.status)
        assertEquals(listOf("HEAD", "GET"), apkPureMethods)

        val aptoide = results.getValue(DownloadSourceId.APTOIDE)
        assertTrue(aptoide.reachable)
        assertEquals(MirrorPingStatus.AVAILABLE, aptoide.status)

        val fdroid = results.getValue(DownloadSourceId.FDROID)
        assertTrue(fdroid.reachable)
        assertEquals(MirrorPingStatus.AVAILABLE, fdroid.status)

        val izzy = results.getValue(DownloadSourceId.IZZYONDROID)
        assertTrue(izzy.reachable)
        val uptodown = results.getValue(DownloadSourceId.UPTODOWN)
        assertTrue(uptodown.reachable)
        val apkCombo = results.getValue(DownloadSourceId.APKCOMBO)
        assertTrue(apkCombo.reachable)
        val apkMirror = results.getValue(DownloadSourceId.APKMIRROR)
        assertTrue(apkMirror.reachable)
    }

    @Test
    fun marks404MissingAptoidePathAndTimeoutAsUnavailableAndSupportsApkPureXapkFallback() = runBlocking {
        val xapkHits = AtomicInteger(0)

        server.createContext("/play/details") { ex ->
            // Timeout simulation (exceeds 250ms test timeout)
            Thread.sleep(600)
            runCatching {
                ex.sendResponseHeaders(200, -1)
                ex.close()
            }
        }
        server.createContext("/apkpure/b/APK/com.example.bundle") { ex ->
            ex.sendResponseHeaders(404, -1)
            ex.close()
        }
        server.createContext("/apkpure/b/XAPK/com.example.bundle") { ex ->
            xapkHits.incrementAndGet()
            ex.responseHeaders.add("Location", "https://d-01.winudf.com/b/XAPK/com.example.bundle")
            ex.sendResponseHeaders(302, -1)
            ex.close()
        }
        server.createContext("/aptoide/getMeta") { ex ->
            // HTTP 200 without file/path must be treated as UNAVAILABLE
            val body = """{"nodes":{"meta":{"data":{}}}}""".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
            ex.close()
        }
        server.createContext("/fdroid/api/v1/packages/com.example.bundle") { ex ->
            ex.sendResponseHeaders(404, -1)
            ex.close()
        }
        server.createContext("/izzy/api/v1/packages/com.example.bundle") { ex ->
            ex.sendResponseHeaders(404, -1)
            ex.close()
        }
        server.createContext("/uptodown/search/com.example.bundle") { ex ->
            ex.sendResponseHeaders(404, -1)
            ex.close()
        }
        server.createContext("/apkcombo/downloader") { ex ->
            ex.sendResponseHeaders(404, -1)
            ex.close()
        }
        server.createContext("/apkmirror/") { ex ->
            ex.sendResponseHeaders(404, -1)
            ex.close()
        }
        startWarmedServer()

        val config = MirrorPingService.ProbeConfig(
            httpClient = http,
            playDetailsProber = null,
            playStorefrontBaseUrl = "http://127.0.0.1:$port/play/details",
            apkPureBaseUrl = "http://127.0.0.1:$port/apkpure",
            uptodownSearchBaseUrl = "http://127.0.0.1:$port/uptodown/search/",
            apkComboBaseUrl = "http://127.0.0.1:$port/apkcombo/downloader?package=",
            aptoideGetMetaBaseUrl = "http://127.0.0.1:$port/aptoide/getMeta?package_name=",
            fdroidApiBases = listOf("http://127.0.0.1:$port/fdroid/api/v1/packages/" to "HTTP 200"),
            izzyOnDroidApiBase = "http://127.0.0.1:$port/izzy/api/v1/packages/",
            apkMirrorBaseUrl = "http://127.0.0.1:$port/apkmirror/?s=",
            timeoutMs = 250L
        )

        val results = MirrorPingService.probeMirrorsWithConfig("com.example.bundle", config)

        val play = results.getValue(DownloadSourceId.GOOGLE_PLAY)
        assertFalse(play.reachable)
        assertNull(play.pingMs)
        assertEquals(MirrorPingStatus.UNAVAILABLE, play.status)

        val apkPure = results.getValue(DownloadSourceId.APKPURE)
        assertTrue(apkPure.reachable)
        assertEquals(1, xapkHits.get())

        val aptoide = results.getValue(DownloadSourceId.APTOIDE)
        assertFalse(aptoide.reachable)
        assertNull(aptoide.pingMs)
        assertEquals(MirrorPingStatus.UNAVAILABLE, aptoide.status)

        val fdroid = results.getValue(DownloadSourceId.FDROID)
        assertFalse(fdroid.reachable)
        assertNull(fdroid.pingMs)
        assertEquals(MirrorPingStatus.UNAVAILABLE, fdroid.status)
    }

    @Test
    fun uptodownEmptySearchMarksUnavailableAndAptoideSearchFallbackResolvesExactPackage() = runBlocking {
        server.createContext("/aptoide/getMeta") { ex ->
            ex.sendResponseHeaders(404, -1)
            ex.close()
        }
        server.createContext("/aptoide/search") { ex ->
            val body = """{"datalist":{"list":[{"package":"com.example.game","file":{"path":"https://cdn.aptoide/game.apk"}}]}}""".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
            ex.close()
        }
        server.createContext("/uptodown/search") { ex ->
            val body = """<section class="item-row" data-list-name="empty-search"><a href="https://viamaker.en.uptodown.com/android"></a></section>""".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
            ex.close()
        }
        server.createContext("/ok") { ex ->
            ex.sendResponseHeaders(404, -1)
            ex.close()
        }
        startWarmedServer()

        val config = MirrorPingService.ProbeConfig(
            httpClient = http,
            playDetailsProber = null,
            playStorefrontBaseUrl = "http://127.0.0.1:$port/ok",
            apkPureBaseUrl = "http://127.0.0.1:$port/ok",
            uptodownSearchBaseUrl = "http://127.0.0.1:$port/uptodown/search?query=",
            apkComboBaseUrl = "http://127.0.0.1:$port/ok?p=",
            aptoideGetMetaBaseUrl = "http://127.0.0.1:$port/aptoide/getMeta?package_name=",
            aptoideSearchBaseUrl = "http://127.0.0.1:$port/aptoide/search?query=",
            fdroidApiBases = listOf("http://127.0.0.1:$port/ok/" to "HTTP 200"),
            izzyOnDroidApiBase = "http://127.0.0.1:$port/ok/",
            apkMirrorBaseUrl = "http://127.0.0.1:$port/ok?s=",
            timeoutMs = 2_000L
        )

        val results = MirrorPingService.probeMirrorsWithConfig("com.example.game", config)

        val aptoide = results.getValue(DownloadSourceId.APTOIDE)
        assertTrue(aptoide.reachable)
        assertEquals(MirrorPingStatus.AVAILABLE, aptoide.status)

        val uptodown = results.getValue(DownloadSourceId.UPTODOWN)
        assertFalse(uptodown.reachable)
        assertEquals(MirrorPingStatus.UNAVAILABLE, uptodown.status)
    }
}
