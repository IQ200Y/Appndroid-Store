package com.ios27.appstore.data.repository

import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.remote.play.FileData
import com.ios27.appstore.data.settings.DownloadSourceId
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.net.InetSocketAddress
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class ApkDownloadRepositoryForcedSourceTest {

    private lateinit var server: HttpServer
    private var port: Int = 0
    private val http = OkHttpClient.Builder()
        .connectTimeout(2, TimeUnit.SECONDS)
        .readTimeout(2, TimeUnit.SECONDS)
        .build()

    @Before
    fun startServer() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        port = server.address.port
    }

    @After
    fun stopServer() {
        server.stop(0)
    }

    @Test
    fun forcedSourceRoutesStrictlyWithoutFallbackAcrossAllFourMirrors() = runBlocking {
        val playCalls = AtomicInteger(0)
        val apkPureCalls = AtomicInteger(0)
        val aptoideCalls = AtomicInteger(0)
        val fdroidCalls = AtomicInteger(0)

        val playShouldFail = true
        val apkPureShouldFail = false
        val aptoideShouldFail = true
        val fdroidShouldFail = true

        server.createContext("/apkpure/b/APK/com.test.strict") { ex ->
            apkPureCalls.incrementAndGet()
            if (apkPureShouldFail) {
                ex.sendResponseHeaders(404, -1)
            } else {
                ex.responseHeaders.add("Content-Type", "application/vnd.android.package-archive")
                ex.sendResponseHeaders(200, 0)
                ex.responseBody.close()
            }
        }
        server.createContext("/apkpure/b/XAPK/com.test.strict") { ex ->
            apkPureCalls.incrementAndGet()
            ex.sendResponseHeaders(404, -1)
        }
        server.createContext("/aptoide/getMeta") { ex ->
            aptoideCalls.incrementAndGet()
            if (aptoideShouldFail) {
                ex.sendResponseHeaders(404, -1)
            } else {
                val json = """{"nodes":{"meta":{"data":{"file":{"path":"http://127.0.0.1:$port/cdn/app.apk","filesize":"1024"}}}}}""".toByteArray()
                ex.sendResponseHeaders(200, json.size.toLong())
                ex.responseBody.use { it.write(json) }
            }
        }
        server.createContext("/aptoide/search") { ex ->
            aptoideCalls.incrementAndGet()
            ex.sendResponseHeaders(404, -1)
        }
        server.createContext("/fdroid/api/v1/packages/com.test.strict") { ex ->
            fdroidCalls.incrementAndGet()
            if (fdroidShouldFail) {
                ex.sendResponseHeaders(404, -1)
            } else {
                val json = """{"suggestedVersionCode":7,"versions":[{"versionCode":7,"apkName":"strict_7.apk","size":2048}]}""".toByteArray()
                ex.sendResponseHeaders(200, json.size.toLong())
                ex.responseBody.use { it.write(json) }
            }
        }
        server.start()

        val repo = ApkDownloadRepository.forTesting()
        val config = ApkDownloadRepository.ResolverConfig(
            httpClient = http,
            playResolver = { pkg ->
                playCalls.incrementAndGet()
                if (playShouldFail) throw IOException("Play offline")
                listOf(FileData(name = "base.apk", url = "http://127.0.0.1:$port/$pkg.apk"))
            },
            apkPureBaseUrl = "http://127.0.0.1:$port/apkpure",
            aptoideMirrors = listOf("http://127.0.0.1:$port/aptoide/getMeta?pkg="),
            aptoideSearchBase = "http://127.0.0.1:$port/aptoide/search?q=",
            repositories = listOf("http://127.0.0.1:$port/fdroid/api/v1/packages/" to "https://f-droid.org/repo/"),
            isSourceEnabled = { true },
            debugForceTierProvider = { null }
        )

        val appWithNonFdroidUrl = AppInfo(
            packageName = "com.test.strict",
            name = "Strict App",
            apkUrl = "https://github.com/example/app/releases/download/v1/app.apk",
            source = "fdroid"
        )

        // 1) Forced GOOGLE_PLAY fails -> must NOT fall back to APKPure even though APKPure is 200
        val playFail = repo.resolveWithConfig(appWithNonFdroidUrl, DownloadSourceId.GOOGLE_PLAY, config)
        assertTrue(playFail is ResolvedDownload.Unavailable)
        assertEquals(1, playCalls.get())
        assertEquals(0, apkPureCalls.get())
        assertEquals(0, aptoideCalls.get())
        assertEquals(0, fdroidCalls.get())

        // 2) Forced APTOIDE fails -> must NOT fall back to APKPure or F-Droid
        val aptoideFail = repo.resolveWithConfig(appWithNonFdroidUrl, DownloadSourceId.APTOIDE, config)
        assertTrue(aptoideFail is ResolvedDownload.Unavailable)
        assertEquals(1, playCalls.get())
        assertEquals(0, apkPureCalls.get())
        assertTrue(aptoideCalls.get() > 0)
        assertEquals(0, fdroidCalls.get())

        // 3) Forced FDROID with non-FDroid apkUrl skips Tier 4 and fails cleanly without hitting APKPure
        val fdroidFail = repo.resolveWithConfig(appWithNonFdroidUrl, DownloadSourceId.FDROID, config)
        assertTrue(fdroidFail is ResolvedDownload.Unavailable)
        assertEquals(1, fdroidCalls.get())
        assertEquals(0, apkPureCalls.get())

        // 4) Forced FDROID with F-Droid repo URL resolves immediately without calling Play/APKPure/Aptoide
        val fdroidApp = appWithNonFdroidUrl.copy(
            apkUrl = "https://f-droid.org/repo/com.test.strict_7.apk"
        )
        val fdroidDirect = repo.resolveWithConfig(fdroidApp, DownloadSourceId.FDROID, config)
        assertTrue(fdroidDirect is ResolvedDownload.DirectApk)
        assertEquals("F-Droid", (fdroidDirect as ResolvedDownload.DirectApk).sourcePlatform)

        // 5) Forced APKPURE succeeds even when Play is failing and never hits Play
        val playBeforeApkPure = playCalls.get()
        val apkPureOk = repo.resolveWithConfig(appWithNonFdroidUrl, DownloadSourceId.APKPURE, config)
        assertTrue(apkPureOk is ResolvedDownload.DirectApk)
        assertEquals("APKPure", (apkPureOk as ResolvedDownload.DirectApk).sourcePlatform)
        assertEquals(playBeforeApkPure, playCalls.get())

        // 6) Auto (null) still falls back from Play failure -> APKPure success
        val autoOk = repo.resolveWithConfig(appWithNonFdroidUrl, null, config)
        assertTrue(autoOk is ResolvedDownload.DirectApk)
        assertEquals(playBeforeApkPure + 1, playCalls.get())
    }
}
