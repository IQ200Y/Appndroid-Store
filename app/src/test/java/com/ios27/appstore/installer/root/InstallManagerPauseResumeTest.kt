package com.ios27.appstore.installer.root

import android.content.SharedPreferences
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.repository.ApkDownloadRepository
import com.ios27.appstore.data.settings.DownloadSourceId
import com.sun.net.httpserver.HttpServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class InstallManagerPauseResumeTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: HttpServer
    private lateinit var executor: ExecutorService
    private var port: Int = 0
    private val http = OkHttpClient.Builder()
        .connectTimeout(2, TimeUnit.SECONDS)
        .readTimeout(2, TimeUnit.SECONDS)
        .build()

    @Before
    fun setup() {
        InstallManager.resetForTesting()
        executor = Executors.newCachedThreadPool()
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = executor
        port = server.address.port
    }

    @After
    fun teardown() {
        InstallManager.resetForTesting()
        server.stop(0)
        executor.shutdownNow()
    }

    @Test
    fun pausePreservesPartAndResumeHandlesHttp206AndRecordsOwnership() {
        val payload = ByteArray(128 * 1024) { ((it * 17) % 251).toByte() }
        val rangeHeadersSeen = mutableListOf<String?>()

        // APKPure /APK/ resolver returns 200 archive content-type and supports HTTP Range 206 resume
        server.createContext("/apkpure/b/APK/com.test.pauseapp") { ex ->
            ex.responseHeaders.add("Content-Type", "application/vnd.android.package-archive")
            val range = ex.requestHeaders.getFirst("Range")
            rangeHeadersSeen += range
            if (range != null && range.startsWith("bytes=")) {
                val start = range.removePrefix("bytes=").substringBefore('-').toInt()
                val slice = payload.copyOfRange(start, payload.size)
                ex.responseHeaders.add("Content-Range", "bytes $start-${payload.size - 1}/${payload.size}")
                ex.sendResponseHeaders(206, slice.size.toLong())
                ex.responseBody.use { it.write(slice) }
            } else {
                ex.sendResponseHeaders(200, payload.size.toLong())
                ex.responseBody.use { out ->
                    var offset = 0
                    val step = 16 * 1024
                    while (offset < payload.size) {
                        val end = minOf(payload.size, offset + step)
                        runCatching {
                            out.write(payload, offset, end - offset)
                            out.flush()
                            Thread.sleep(25)
                        }
                        offset = end
                    }
                }
            }
            ex.close()
        }
        server.start()

        val cacheDir = tempFolder.newFolder("mgr_cache")
        val prefs = InMemoryPrefs()
        var installedBytes: ByteArray? = null

        InstallManager.testCacheDirOverride = cacheDir
        InstallManager.testPrefsOverride = prefs
        InstallManager.testIntegrityCheckerOverride = { _, _ -> true }
        InstallManager.testInstallerOverride = { _, apks ->
            installedBytes = apks.first().readBytes()
            true to "Installed OK"
        }
        InstallManager.testResolverConfigOverride = ApkDownloadRepository.ResolverConfig(
            httpClient = http,
            playResolver = { emptyList() },
            apkPureBaseUrl = "http://127.0.0.1:$port/apkpure",
            aptoideMirrors = emptyList(),
            aptoideSearchBase = "http://127.0.0.1:$port/aptoide/search?q=",
            repositories = emptyList(),
            isSourceEnabled = { true },
            debugForceTierProvider = { null }
        )

        val app = AppInfo(packageName = "com.test.pauseapp", name = "Pause Test App")
        InstallManager.installSmart(app, forcedSource = DownloadSourceId.APKPURE)

        assertTrue(waitUntil(3_000) {
            InstallManager.progress.value.phase == InstallPhase.DOWNLOADING &&
                InstallManager.progress.value.bytesDownloaded >= 32 * 1024
        })

        InstallManager.pause(app.packageName)

        assertTrue(waitUntil(2_000) {
            val p = InstallManager.pausedDownloads.value[app.packageName]
            InstallManager.progress.value.phase == InstallPhase.PAUSED &&
                p != null &&
                p.bytesDownloaded >= 32 * 1024 &&
                File(p.partialFilePath).exists()
        })

        val pausedState = InstallManager.pausedDownloads.value.getValue(app.packageName)
        assertEquals(DownloadSourceId.APKPURE, pausedState.forcedSource)

        InstallManager.resume(app, forcedSource = null)
        assertTrue(waitUntil(4_000) {
            InstallManager.progress.value.phase == InstallPhase.SUCCESS
        })

        assertTrue(rangeSeenOnRangeRequest(rangeHeadersSeen))
        assertArrayEquals(payload, installedBytes)
        assertTrue(InstallManager.pausedDownloads.value.isEmpty())
        assertTrue(app.packageName in InstallManager.previouslyInstalledPackages.value)
        assertTrue(waitUntil(1_500) {
            prefs.getStringSet(InstallManager.OWNED_PACKAGES_KEY, null)
                ?.contains(app.packageName) == true
        })
        // Verify no .part files remain anywhere in cacheDir
        val leftoverParts = cacheDir.walkTopDown().filter { it.isFile && it.name.endsWith(".part") }.toList()
        assertTrue("Expected zero leftover .part files, got $leftoverParts", leftoverParts.isEmpty())
    }

    private fun rangeSeenOnRangeRequest(headers: List<String?>): Boolean =
        headers.any { it != null && it.startsWith("bytes=") }

    @Test
    fun resumeOn403RefreshesUrlAndResumes206AndCancelDeletesPartFiles() {
        val payload = ByteArray(64 * 1024) { ((it * 5) % 251).toByte() }
        val expiredHits = AtomicInteger(0)
        val freshRangeHeaders = mutableListOf<String?>()

        server.createContext("/expired.apk") { ex ->
            expiredHits.incrementAndGet()
            ex.sendResponseHeaders(403, -1)
            ex.close()
        }
        server.createContext("/fdroid/api/v1/packages/com.test.refresh403") { ex ->
            val json = """{"suggestedVersionCode":2,"versions":[{"versionCode":2,"apkName":"fresh.apk","size":${payload.size}}]}""".toByteArray()
            ex.sendResponseHeaders(200, json.size.toLong())
            ex.responseBody.use { it.write(json) }
            ex.close()
        }
        server.createContext("/fdroid/repo/fresh.apk") { ex ->
            val range = ex.requestHeaders.getFirst("Range")
            freshRangeHeaders += range
            if (range != null && range.startsWith("bytes=")) {
                val start = range.removePrefix("bytes=").substringBefore('-').toInt()
                val slice = payload.copyOfRange(start, payload.size)
                ex.responseHeaders.add("Content-Range", "bytes $start-${payload.size - 1}/${payload.size}")
                ex.sendResponseHeaders(206, slice.size.toLong())
                ex.responseBody.use { it.write(slice) }
            } else {
                ex.sendResponseHeaders(200, payload.size.toLong())
                ex.responseBody.use { it.write(payload) }
            }
            ex.close()
        }
        server.start()

        val cacheDir = tempFolder.newFolder("mgr_403_cache")
        val prefs = InMemoryPrefs()
        val resumablePkgDir = File(cacheDir, "installer_resumable/com.test.refresh403").apply { mkdirs() }
        val partFile = File(resumablePkgDir, "com.test.refresh403.apk.part").apply {
            writeBytes(payload.copyOfRange(0, 20 * 1024))
        }

        // Verify cold hydration of previouslyInstalledPackages from prefs
        prefs.edit().putStringSet(InstallManager.OWNED_PACKAGES_KEY, mutableSetOf("com.old.owned")).apply()
        InstallManager.hydratePreviouslyInstalledFromPrefs(prefs)
        assertTrue("com.old.owned" in InstallManager.previouslyInstalledPackages.value)

        var installedBytes: ByteArray? = null
        InstallManager.testCacheDirOverride = cacheDir
        InstallManager.testPrefsOverride = prefs
        InstallManager.testIntegrityCheckerOverride = { _, _ -> true }
        InstallManager.testInstallerOverride = { _, apks ->
            installedBytes = apks.first().readBytes()
            true to "Installed OK"
        }
        InstallManager.testResolverConfigOverride = ApkDownloadRepository.ResolverConfig(
            httpClient = http,
            playResolver = { emptyList() },
            apkPureBaseUrl = "http://127.0.0.1:$port/apkpure",
            aptoideMirrors = emptyList(),
            aptoideSearchBase = "http://127.0.0.1:$port/aptoide/search?q=",
            repositories = listOf(
                "http://127.0.0.1:$port/fdroid/api/v1/packages/" to
                    "http://127.0.0.1:$port/fdroid/repo/"
            ),
            isSourceEnabled = { true },
            debugForceTierProvider = { null }
        )

        val app = AppInfo(packageName = "com.test.refresh403", name = "Refresh 403 App")
        // Seed pausedDownloads via direct pause on another test flow? Wait: let's test cancel cleanup first,
        // and use package-level reflection-free approach: start a quick pause on /expired_pause or test cancel!
        // Actually we can simulate paused download via a /pause_then_403 endpoint!
        server.createContext("/fdroid/api/v1/packages/com.test.cancelpkg") { ex ->
            val json = """{"suggestedVersionCode":1,"versions":[{"versionCode":1,"apkName":"slow_cancel.apk","size":${payload.size}}]}""".toByteArray()
            ex.sendResponseHeaders(200, json.size.toLong())
            ex.responseBody.use { it.write(json) }
            ex.close()
        }
        server.createContext("/fdroid/repo/slow_cancel.apk") { ex ->
            ex.sendResponseHeaders(200, payload.size.toLong())
            ex.responseBody.use { out ->
                var off = 0
                while (off < payload.size) {
                    val end = minOf(payload.size, off + 8192)
                    runCatching {
                        out.write(payload, off, end - off)
                        out.flush()
                        Thread.sleep(25)
                    }
                    off = end
                }
            }
            ex.close()
        }

        // First test pause -> cancel deletes .part off-main
        val cancelApp = AppInfo(packageName = "com.test.cancelpkg", name = "Cancel Pkg")
        InstallManager.installSmart(cancelApp, forcedSource = DownloadSourceId.FDROID)
        assertTrue(waitUntil(3_000) {
            InstallManager.progress.value.phase == InstallPhase.DOWNLOADING &&
                InstallManager.progress.value.bytesDownloaded >= 8192
        })
        InstallManager.pause(cancelApp.packageName)
        assertTrue(waitUntil(2_000) {
            InstallManager.pausedDownloads.value.containsKey(cancelApp.packageName)
        })
        val cancelPartPath = InstallManager.pausedDownloads.value.getValue(cancelApp.packageName).partialFilePath
        assertTrue(File(cancelPartPath).exists())

        InstallManager.cancel(cancelApp.packageName)
        assertEquals(InstallPhase.CANCELLED, InstallManager.progress.value.phase)
        assertFalse(InstallManager.pausedDownloads.value.containsKey(cancelApp.packageName))
        assertTrue(waitUntil(2_000) { !File(cancelPartPath).exists() })

        InstallManager.clearDownloadError(cancelApp.packageName)
        assertEquals(InstallPhase.IDLE, InstallManager.progress.value.phase)

        // Now test 403 on resume -> fresh URL -> HTTP 206 resume using a slow first download whose URL expires on 2nd hit
        val firstPass = AtomicInteger(0)
        server.createContext("/fdroid/api/v1/packages/com.test.403flow") { ex ->
            val pass = firstPass.incrementAndGet()
            val apkName = if (pass == 1) "old_expiring.apk" else "fresh.apk"
            val json = """{"suggestedVersionCode":2,"versions":[{"versionCode":2,"apkName":"$apkName","size":${payload.size}}]}""".toByteArray()
            ex.sendResponseHeaders(200, json.size.toLong())
            ex.responseBody.use { it.write(json) }
            ex.close()
        }
        server.createContext("/fdroid/repo/old_expiring.apk") { ex ->
            val range = ex.requestHeaders.getFirst("Range")
            if (range != null) {
                expiredHits.incrementAndGet()
                ex.sendResponseHeaders(403, -1)
            } else {
                ex.sendResponseHeaders(200, payload.size.toLong())
                ex.responseBody.use { out ->
                    var off = 0
                    while (off < payload.size) {
                        val end = minOf(payload.size, off + 8192)
                        runCatching {
                            out.write(payload, off, end - off)
                            out.flush()
                            Thread.sleep(20)
                        }
                        off = end
                    }
                }
            }
            ex.close()
        }

        val refreshApp = AppInfo(packageName = "com.test.403flow", name = "Refresh 403 Flow")
        InstallManager.installSmart(refreshApp, forcedSource = DownloadSourceId.FDROID)
        assertTrue(waitUntil(3_000) {
            InstallManager.progress.value.phase == InstallPhase.DOWNLOADING &&
                InstallManager.progress.value.bytesDownloaded >= 16 * 1024
        })
        InstallManager.pause(refreshApp.packageName)
        assertTrue(waitUntil(2_000) {
            val p = InstallManager.pausedDownloads.value[refreshApp.packageName]
            p != null && p.bytesDownloaded >= 16 * 1024 && File(p.partialFilePath).exists()
        })

        // Clean unused manual partFile before resume test
        partFile.delete()
        InstallManager.resume(refreshApp)

        assertTrue(waitUntil(4_000) {
            InstallManager.progress.value.phase == InstallPhase.SUCCESS
        })
        assertTrue("Expected old expiring URL to return 403 once", expiredHits.get() >= 1)
        assertTrue(
            "Expected fresh URL to receive Range header for HTTP 206 resume",
            freshRangeHeaders.any { it?.startsWith("bytes=") == true }
        )
        assertArrayEquals(payload, installedBytes)
        assertTrue(refreshApp.packageName in InstallManager.previouslyInstalledPackages.value)

        // Also test HTTP 416 fallback: cleans stale .part and restarts fresh from byte 0 (HTTP 200)
        val pass416 = AtomicInteger(0)
        val range416Hits = AtomicInteger(0)
        server.createContext("/fdroid/api/v1/packages/com.test.416flow") { ex ->
            val p = pass416.incrementAndGet()
            val apkName = if (p == 1) "stale_416.apk" else "fresh_200.apk"
            val json = """{"suggestedVersionCode":3,"versions":[{"versionCode":3,"apkName":"$apkName","size":${payload.size}}]}""".toByteArray()
            ex.sendResponseHeaders(200, json.size.toLong())
            ex.responseBody.use { it.write(json) }
            ex.close()
        }
        server.createContext("/fdroid/repo/stale_416.apk") { ex ->
            val range = ex.requestHeaders.getFirst("Range")
            if (range != null) {
                range416Hits.incrementAndGet()
                ex.sendResponseHeaders(416, -1)
            } else {
                ex.sendResponseHeaders(200, payload.size.toLong())
                ex.responseBody.use { out ->
                    var off = 0
                    while (off < payload.size) {
                        val end = minOf(payload.size, off + 8192)
                        runCatching {
                            out.write(payload, off, end - off)
                            out.flush()
                            Thread.sleep(20)
                        }
                        off = end
                    }
                }
            }
            ex.close()
        }
        server.createContext("/fdroid/repo/fresh_200.apk") { ex ->
            ex.sendResponseHeaders(200, payload.size.toLong())
            ex.responseBody.use { it.write(payload) }
            ex.close()
        }

        val app416 = AppInfo(packageName = "com.test.416flow", name = "Range 416 Flow")
        InstallManager.installSmart(app416, forcedSource = DownloadSourceId.FDROID)
        assertTrue(waitUntil(3_000) {
            InstallManager.progress.value.phase == InstallPhase.DOWNLOADING &&
                InstallManager.progress.value.bytesDownloaded >= 16 * 1024
        })
        InstallManager.pause(app416.packageName)
        assertTrue(waitUntil(2_000) {
            InstallManager.pausedDownloads.value[app416.packageName] != null
        })
        installedBytes = null
        InstallManager.resume(app416)
        assertTrue(waitUntil(4_000) {
            InstallManager.progress.value.phase == InstallPhase.SUCCESS
        })
        assertTrue(range416Hits.get() >= 1)
        assertArrayEquals(payload, installedBytes)
    }

    private fun waitUntil(timeoutMs: Long, predicate: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (predicate()) return true
            Thread.sleep(15)
        }
        return predicate()
    }

    private class InMemoryPrefs : SharedPreferences {
        private val map = LinkedHashMap<String, Any?>()

        override fun getAll(): MutableMap<String, *> = HashMap(map)
        override fun getString(key: String?, defValue: String?): String? =
            (map[key] as? String) ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            (map[key] as? Set<String>)?.toMutableSet() ?: defValues
        override fun getInt(key: String?, defValue: Int): Int = (map[key] as? Int) ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = (map[key] as? Long) ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = (map[key] as? Float) ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean =
            (map[key] as? Boolean) ?: defValue
        override fun contains(key: String?): Boolean = map.containsKey(key)
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = LinkedHashMap<String, Any?>()
            private var clearAll = false
            override fun putString(key: String?, value: String?) = apply { if (key != null) pending[key] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = apply {
                if (key != null) pending[key] = values?.toSet()
            }
            override fun putInt(key: String?, value: Int) = apply { if (key != null) pending[key] = value }
            override fun putLong(key: String?, value: Long) = apply { if (key != null) pending[key] = value }
            override fun putFloat(key: String?, value: Float) = apply { if (key != null) pending[key] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) pending[key] = value }
            override fun remove(key: String?) = apply { if (key != null) pending[key] = REMOVE_SENTINEL }
            override fun clear() = apply { clearAll = true }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() {
                if (clearAll) map.clear()
                pending.forEach { (k, v) -> if (v === REMOVE_SENTINEL) map.remove(k) else map[k] = v }
            }
        }
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        private companion object { val REMOVE_SENTINEL = Any() }
    }
}
