package com.ios27.appstore.data.remote.play

import com.aurora.gplayapi.model.AppFile
import com.aurora.gplayapi.model.Delivery
import com.aurora.gplayapi.model.DownloadCookie
import com.aurora.gplayapi.net.CachePolicy
import com.aurora.gplayapi.net.HttpMethod
import com.aurora.gplayapi.net.PlayRequest
import com.aurora.gplayapi.net.RequestBody
import com.ios27.appstore.installer.root.RootPackageInstaller
import com.ios27.appstore.ui.components.extractCookieValue
import com.ios27.appstore.ui.components.sanitizeEmbeddedSetupUserAgent
import java.io.File
import kotlin.io.path.createTempDirectory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GooglePlayAuthTest {

    @Test
    fun parseAuthKeyValuesExtractsAasTokenEmailAndPreservesEqualsInValue() {
        val raw = """
            SID=DQAAAGgA...=
            LSID=DQAAAGsA...==
            Token=aas_et/AKppINb_test_token_123==
            Email=secondary.account@gmail.com
            services=ac2dm,android
        """.trimIndent()

        val parsed = OkHttpPlayHttpClient.parseAuthKeyValues(raw)
        assertEquals("aas_et/AKppINb_test_token_123==", parsed["Token"])
        assertEquals("secondary.account@gmail.com", parsed["Email"])
        assertEquals("DQAAAGsA...==", parsed["LSID"])
    }

    @Test
    fun buildOkHttpRequestHandlesGetPostQueryHeadersAndCachePolicy() {
        val adapter = OkHttpPlayHttpClient()
        val getReq = adapter.buildOkHttpRequest(
            PlayRequest(
                method = HttpMethod.GET,
                url = "https://android.clients.google.com/fdfe/details",
                headers = mapOf(
                    "Authorization" to "Bearer ya29.test",
                    "Content-Type" to "application/x-protobuf"
                ),
                query = mapOf("doc" to "com.example.game"),
                cachePolicy = CachePolicy.NoCache
            )
        )
        assertEquals("GET", getReq.method)
        assertEquals("com.example.game", getReq.url.queryParameter("doc"))
        assertEquals("Bearer ya29.test", getReq.header("Authorization"))
        // Content-Type must be dropped on GET requests per gplayapi contract.
        assertNull(getReq.header("Content-Type"))
        assertTrue(getReq.cacheControl.noCache)

        val postReq = adapter.buildOkHttpRequest(
            PlayRequest(
                method = HttpMethod.POST,
                url = "https://android.clients.google.com/auth",
                headers = mapOf("app" to "com.android.vending"),
                query = mapOf("service" to "ac2dm"),
                body = RequestBody.Form(mapOf("Token" to "oauth_test"))
            )
        )
        assertEquals("POST", postReq.method)
        assertEquals("ac2dm", postReq.url.queryParameter("service"))
        assertEquals("com.android.vending", postReq.header("app"))
    }

    @Test
    fun extractCookieValueFindsOAuthTokenAndSanitizesWebViewUserAgent() {
        val cookieHeader = "GALX=abc123; oauth_token=\"oauth2_4/0AeaYSH_sample_token\"; GAPS=1:xyz"
        assertEquals(
            "oauth2_4/0AeaYSH_sample_token",
            extractCookieValue(cookieHeader, "oauth_token")
        )
        assertNull(extractCookieValue(cookieHeader, "missing_cookie"))

        val rawUa =
            "Mozilla/5.0 (Linux; Android 16; Pixel 8 Pro Build/BP22; wv) AppleWebKit/537.36 Chrome/134.0.0.0 Mobile Safari/537.36"
        val cleanUa = sanitizeEmbeddedSetupUserAgent(rawUa)
        assertTrue(!cleanUa.contains("; wv"))
        assertTrue(cleanUa.contains("Pixel 8 Pro Build/BP22)"))
    }

    @Test
    fun mapDeliveryFilesOrdersBaseThenSplitsThenObbsAndCleanupRemovesPerPackageDir() {
        val delivery = Delivery(
            versionCode = 42L,
            downloadAuthCookies = listOf(DownloadCookie("MarketDA", "cookie_123")),
            files = listOf(
                AppFile(
                    name = "main.42.com.example.game.obb",
                    url = "https://play.cdn/main.obb",
                    size = 1000L,
                    type = AppFile.Type.OBB,
                    versionCode = 42L
                ),
                AppFile(
                    name = "config.arm64_v8a.apk",
                    url = "https://play.cdn/arm64.apk",
                    size = 500L,
                    type = AppFile.Type.SPLIT
                ),
                AppFile(
                    name = "base.apk",
                    url = "https://play.cdn/base.apk",
                    size = 2000L,
                    type = AppFile.Type.BASE
                )
            )
        )

        val mapped = PlayDownloader.mapDeliveryFiles(delivery, fallbackVersionCode = 1L)
        assertEquals(3, mapped.size)
        // Base APK first, split APK second, OBB last.
        assertFalse(mapped[0].isSplit)
        assertFalse(mapped[0].isObb)
        assertTrue(mapped[1].isSplit)
        assertTrue(mapped[2].isObb)
        assertEquals("MarketDA=cookie_123", mapped[0].downloadCookie)

        val tmpRoot = createTempDirectory("play_clean_test").toFile()
        val pkgDir = File(tmpRoot, "play_downloads/com.example.game").apply { mkdirs() }
        val baseApk = File(pkgDir, "base.apk").apply { writeText("apk") }
        RootPackageInstaller.cleanup(listOf(baseApk))
        assertFalse(baseApk.exists())
        assertFalse(pkgDir.exists())
        tmpRoot.deleteRecursively()
    }
}
