package com.ios27.appstore.data.repository

import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.InstallState
import com.ios27.appstore.data.remote.play.FileData
import com.ios27.appstore.data.settings.DownloadSourceId
import com.ios27.appstore.installer.root.InstallManager
import com.ios27.appstore.installer.root.InstallPhase
import com.ios27.appstore.installer.root.InstallProvenance
import com.ios27.appstore.installer.root.InstallSourceTracker
import com.ios27.appstore.installer.root.InstallerEngine
import com.ios27.appstore.installer.root.InstallerMode
import com.ios27.appstore.installer.root.UninstallStrategy
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class InstalledAppsAndUpdatesTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun isUserVisibleAppFiltersSystemOwnAndNonLaunchableUpdatedSystemApps() {
        assertFalse(
            InstalledAppsRepository.isUserVisibleApp(
                isSystemApp = false,
                isUpdatedSystemApp = false,
                hasLaunchIntent = true,
                isOwnPackage = true
            )
        )
        assertTrue(
            InstalledAppsRepository.isUserVisibleApp(
                isSystemApp = false,
                isUpdatedSystemApp = false,
                hasLaunchIntent = true,
                isOwnPackage = false
            )
        )
        assertTrue(
            InstalledAppsRepository.isUserVisibleApp(
                isSystemApp = false,
                isUpdatedSystemApp = false,
                hasLaunchIntent = false,
                isOwnPackage = false
            )
        )
        assertFalse(
            InstalledAppsRepository.isUserVisibleApp(
                isSystemApp = true,
                isUpdatedSystemApp = false,
                hasLaunchIntent = true,
                isOwnPackage = false
            )
        )
        assertTrue(
            InstalledAppsRepository.isUserVisibleApp(
                isSystemApp = true,
                isUpdatedSystemApp = true,
                hasLaunchIntent = true,
                isOwnPackage = false
            )
        )
        assertFalse(
            InstalledAppsRepository.isUserVisibleApp(
                isSystemApp = true,
                isUpdatedSystemApp = true,
                hasLaunchIntent = false,
                isOwnPackage = false
            )
        )
    }

    @Test
    fun formatApkSizeFormatsBytesKilobytesMegabytesAndGigabytes() {
        assertEquals("0 B", InstalledAppsRepository.formatApkSize(0L))
        assertEquals("512 B", InstalledAppsRepository.formatApkSize(512L))
        assertEquals("48.5 MB", InstalledAppsRepository.formatApkSize((48.5 * 1024 * 1024).toLong()))
        assertEquals("142 MB", InstalledAppsRepository.formatApkSize(142L * 1024L * 1024L))
        assertEquals("1.2 GB", InstalledAppsRepository.formatApkSize((1.2 * 1024 * 1024 * 1024).toLong()))
    }

    @Test
    fun hasStrictVersionUpdateRequiresStrictlyHigherPositiveVersionCode() {
        assertTrue(UpdatesRepository.hasStrictVersionUpdate(installedVersionCode = 100L, remoteVersionCode = 101L))
        assertTrue(UpdatesRepository.hasStrictVersionUpdate(installedVersionCode = 0L, remoteVersionCode = 1L))
        assertFalse(UpdatesRepository.hasStrictVersionUpdate(installedVersionCode = 100L, remoteVersionCode = 100L))
        assertFalse(UpdatesRepository.hasStrictVersionUpdate(installedVersionCode = 105L, remoteVersionCode = 100L))
        assertFalse(UpdatesRepository.hasStrictVersionUpdate(installedVersionCode = 0L, remoteVersionCode = 0L))
        assertFalse(UpdatesRepository.hasStrictVersionUpdate(installedVersionCode = 10L, remoteVersionCode = -1L))
    }

    @Test
    fun pruneResolvedUpdatesRemovesUpdatedAndUninstalledAppsOnly() {
        val updateStay = sampleUpdateItem("com.example.outdated", remoteVersionCode = 200L)
        val updateSameVersion = sampleUpdateItem("com.example.updated", remoteVersionCode = 150L)
        val updateHigherInstalled = sampleUpdateItem("com.example.newer", remoteVersionCode = 120L)
        val updateUninstalled = sampleUpdateItem("com.example.removed", remoteVersionCode = 300L)

        val pruned = UpdatesRepository.pruneResolvedUpdates(
            current = listOf(updateStay, updateSameVersion, updateHigherInstalled, updateUninstalled),
            installedVersions = mapOf(
                "com.example.outdated" to 199L,
                "com.example.updated" to 150L,
                "com.example.newer" to 125L
            )
        )

        assertEquals(listOf("com.example.outdated"), pruned.map { it.packageName })
    }

    @Test
    fun resolveUninstallStrategyHonorsModeAndAutoFallbackOrder() {
        assertEquals(
            UninstallStrategy.SILENT_ROOT,
            InstallerEngine.resolveUninstallStrategy(
                mode = InstallerMode.ROOT,
                rootGranted = false,
                shizukuRunning = true,
                shizukuGranted = true
            )
        )
        assertEquals(
            UninstallStrategy.SILENT_SHIZUKU,
            InstallerEngine.resolveUninstallStrategy(
                mode = InstallerMode.SHIZUKU,
                rootGranted = true,
                shizukuRunning = false,
                shizukuGranted = false
            )
        )
        assertEquals(
            UninstallStrategy.STANDARD_INTENT,
            InstallerEngine.resolveUninstallStrategy(
                mode = InstallerMode.STANDARD,
                rootGranted = true,
                shizukuRunning = true,
                shizukuGranted = true
            )
        )
        assertEquals(
            UninstallStrategy.SILENT_ROOT,
            InstallerEngine.resolveUninstallStrategy(
                mode = InstallerMode.AUTO,
                rootGranted = true,
                shizukuRunning = true,
                shizukuGranted = true
            )
        )
        assertEquals(
            UninstallStrategy.SILENT_SHIZUKU,
            InstallerEngine.resolveUninstallStrategy(
                mode = InstallerMode.AUTO,
                rootGranted = false,
                shizukuRunning = true,
                shizukuGranted = true
            )
        )
        assertEquals(
            UninstallStrategy.STANDARD_INTENT,
            InstallerEngine.resolveUninstallStrategy(
                mode = InstallerMode.AUTO,
                rootGranted = false,
                shizukuRunning = true,
                shizukuGranted = false
            )
        )
        assertEquals(
            UninstallStrategy.STANDARD_INTENT,
            InstallerEngine.resolveUninstallStrategy(
                mode = InstallerMode.AUTO,
                rootGranted = false,
                shizukuRunning = false,
                shizukuGranted = false
            )
        )
    }

    @Test
    fun forcedMirrorNeverFallsBackAndAutoUsesPriorityFallback() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        val playCalls = AtomicInteger(0)
        val apkPureCalls = AtomicInteger(0)

        server.createContext("/apkpure/b/APK/com.test.mirror") { ex ->
            apkPureCalls.incrementAndGet()
            ex.sendResponseHeaders(404, -1)
            ex.close()
        }
        server.createContext("/apkpure/b/XAPK/com.test.mirror") { ex ->
            apkPureCalls.incrementAndGet()
            ex.sendResponseHeaders(404, -1)
            ex.close()
        }
        server.createContext("/aptoide/getMeta") { ex ->
            val json = """{"nodes":{"meta":{"data":{"file":{"path":"http://127.0.0.1:$port/cdn/app.apk","filesize":"1024"}}}}}""".toByteArray()
            ex.sendResponseHeaders(200, json.size.toLong())
            ex.responseBody.use { it.write(json) }
            ex.close()
        }
        server.start()

        try {
            val http = OkHttpClient.Builder()
                .connectTimeout(2, TimeUnit.SECONDS)
                .readTimeout(2, TimeUnit.SECONDS)
                .build()
            val repo = ApkDownloadRepository.forTesting()
            val config = ApkDownloadRepository.ResolverConfig(
                httpClient = http,
                playResolver = { pkg ->
                    playCalls.incrementAndGet()
                    listOf(FileData(name = "base.apk", url = "http://127.0.0.1:$port/$pkg.apk"))
                },
                apkPureBaseUrl = "http://127.0.0.1:$port/apkpure",
                aptoideMirrors = listOf("http://127.0.0.1:$port/aptoide/getMeta?pkg="),
                aptoideSearchBase = "http://127.0.0.1:$port/aptoide/search?q=",
                repositories = emptyList(),
                isSourceEnabled = { true },
                debugForceTierProvider = { null }
            )
            val app = AppInfo(packageName = "com.test.mirror", name = "Mirror Test")

            // Forced APKPure returns 404 -> must fail with clear message and NEVER touch Google Play
            val strictResult = repo.resolveWithConfig(app, DownloadSourceId.APKPURE, config)
            assertTrue(strictResult is ResolvedDownload.Unavailable)
            assertEquals("Not available on APKPure", (strictResult as ResolvedDownload.Unavailable).reason)
            assertEquals(0, playCalls.get())
            assertEquals(2, apkPureCalls.get())

            // Auto (null) tries Play first (succeeds) and maps sourcePlatform cleanly
            val autoPlayResult = repo.resolveWithConfig(app, null, config)
            assertTrue(autoPlayResult is ResolvedDownload.PlayFiles)
            assertEquals("Google Play", (autoPlayResult as ResolvedDownload.PlayFiles).sourcePlatform)
            assertEquals(1, playCalls.get())

            // Auto (null) when Play returns empty falls through APKPure (404) -> Aptoide (200)
            val fallbackConfig = config.copy(playResolver = { emptyList() })
            val autoAptoideResult = repo.resolveWithConfig(app, null, fallbackConfig)
            assertTrue(autoAptoideResult is ResolvedDownload.DirectApk)
            assertEquals("Aptoide", (autoAptoideResult as ResolvedDownload.DirectApk).sourcePlatform)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun installSourceTrackerPersistsReloadsAndMatchesVersionProvenance() {
        val file = File(tempFolder.newFolder("provenance"), "install_provenance_v1.json")
        val initial = mapOf(
            "com.example.apkpure" to InstallProvenance(
                sourceLabel = InstallSourceTracker.normalizeSourceLabel("apkpure"),
                installedAtMillis = 1_700_000_000_000L,
                versionName = "3.4.1",
                versionCode = 341L
            ),
            "com.example.play" to InstallProvenance(
                sourceLabel = InstallSourceTracker.normalizeSourceLabel("play"),
                installedAtMillis = 1_700_000_001_000L,
                versionName = "1.0.0",
                versionCode = 10L
            ),
            "com.example.fdroid" to InstallProvenance(
                sourceLabel = InstallSourceTracker.normalizeSourceLabel("f-droid"),
                installedAtMillis = 1_700_000_002_000L
            ),
            "com.example.aptoide" to InstallProvenance(
                sourceLabel = InstallSourceTracker.normalizeSourceLabel("aptoide"),
                installedAtMillis = 1_700_000_003_000L,
                versionName = "2.1.0",
                versionCode = 0L
            )
        )

        InstallSourceTracker.saveToFile(file, initial)
        val reloaded = InstallSourceTracker.loadFromFile(file)
        assertEquals(initial, reloaded)
        assertEquals("APKPure · App Store", reloaded.getValue("com.example.apkpure").formatDisplay())
        assertEquals("Google Play · App Store", reloaded.getValue("com.example.play").formatDisplay())
        assertEquals("F-Droid · App Store", reloaded.getValue("com.example.fdroid").formatDisplay())
        assertEquals("Aptoide · App Store", reloaded.getValue("com.example.aptoide").formatDisplay())

        val tracked = reloaded.getValue("com.example.apkpure")
        assertTrue(
            InstallSourceTracker.doesProvenanceMatchInstalled(
                provenance = tracked,
                installedVersionCode = 341L,
                installedVersionName = "3.4.1"
            )
        )
        assertFalse(
            InstallSourceTracker.doesProvenanceMatchInstalled(
                provenance = tracked,
                installedVersionCode = 342L,
                installedVersionName = "3.4.1"
            )
        )

        val nameOnly = reloaded.getValue("com.example.aptoide")
        assertTrue(
            InstallSourceTracker.doesProvenanceMatchInstalled(
                provenance = nameOnly,
                installedVersionCode = 99L,
                installedVersionName = "2.1.0"
            )
        )
        assertFalse(
            InstallSourceTracker.doesProvenanceMatchInstalled(
                provenance = nameOnly,
                installedVersionCode = 99L,
                installedVersionName = "2.2.0"
            )
        )

        val unversioned = reloaded.getValue("com.example.fdroid")
        assertTrue(
            InstallSourceTracker.doesProvenanceMatchInstalled(
                provenance = unversioned,
                installedVersionCode = 42L,
                installedVersionName = "4.2"
            )
        )
    }

    @Test
    fun resolveSystemInstallerDisplayMapsAllInstallersCleanly() {
        val ownPkg = "com.ios27.appstore"

        val own = InstalledAppsRepository.resolveSystemInstallerDisplay(ownPkg, ownPkg)
        assertEquals("App Store (Installed earlier)", own.display)
        assertTrue(own.installedByThisStore)

        val play = InstalledAppsRepository.resolveSystemInstallerDisplay("com.android.vending", ownPkg)
        assertEquals("Google Play Store", play.display)
        assertFalse(play.installedByThisStore)

        val samsung = InstalledAppsRepository.resolveSystemInstallerDisplay("com.sec.android.app.samsungapps", ownPkg)
        assertEquals("Samsung Galaxy Store", samsung.display)
        assertFalse(samsung.installedByThisStore)

        val googlePkgInstaller = InstalledAppsRepository.resolveSystemInstallerDisplay(
            "com.google.android.packageinstaller",
            ownPkg
        )
        assertEquals("Manual APK (Package Installer)", googlePkgInstaller.display)
        assertFalse(googlePkgInstaller.installedByThisStore)

        val aospPkgInstaller = InstalledAppsRepository.resolveSystemInstallerDisplay(
            "com.android.packageinstaller",
            ownPkg
        )
        assertEquals("Manual APK (Package Installer)", aospPkgInstaller.display)
        assertFalse(aospPkgInstaller.installedByThisStore)

        val apkPure = InstalledAppsRepository.resolveSystemInstallerDisplay("com.apkpure.aegon", ownPkg)
        assertEquals("APKPure App", apkPure.display)
        assertFalse(apkPure.installedByThisStore)

        val fdroid = InstalledAppsRepository.resolveSystemInstallerDisplay("org.fdroid.fdroid", ownPkg)
        assertEquals("F-Droid", fdroid.display)
        assertFalse(fdroid.installedByThisStore)

        val fdroidBasic = InstalledAppsRepository.resolveSystemInstallerDisplay("org.fdroid.basic", ownPkg)
        assertEquals("F-Droid", fdroidBasic.display)
        assertFalse(fdroidBasic.installedByThisStore)

        val aptoide = InstalledAppsRepository.resolveSystemInstallerDisplay("cm.aptoide.pt", ownPkg)
        assertEquals("Aptoide", aptoide.display)
        assertFalse(aptoide.installedByThisStore)

        val systemNull = InstalledAppsRepository.resolveSystemInstallerDisplay(null, ownPkg)
        assertEquals("System / Pre-installed", systemNull.display)
        assertFalse(systemNull.installedByThisStore)

        val systemBlank = InstalledAppsRepository.resolveSystemInstallerDisplay("  ", ownPkg)
        assertEquals("System / Pre-installed", systemBlank.display)
        assertFalse(systemBlank.installedByThisStore)

        val customLabeled = InstalledAppsRepository.resolveSystemInstallerDisplay(
            installerPackage = "com.aurora.store",
            ownPackage = ownPkg,
            labelResolver = { pkg -> if (pkg == "com.aurora.store") "Aurora Store" else null }
        )
        assertEquals("Aurora Store", customLabeled.display)
        assertFalse(customLabeled.installedByThisStore)

        val customFallback = InstalledAppsRepository.resolveSystemInstallerDisplay(
            installerPackage = "com.custom.sideloader",
            ownPackage = ownPkg,
            labelResolver = { null }
        )
        assertEquals("com.custom.sideloader", customFallback.display)
        assertFalse(customFallback.installedByThisStore)
    }

    @Test
    fun resumeWithForcedMirrorOverridesAutoPausedDownloadAndTracksResolvedSource() {
        InstallManager.resetForTesting()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        val payload = ByteArray(48 * 1024) { ((it * 7) % 251).toByte() }
        val apkPureHits = AtomicInteger(0)
        val aptoideApkHits = AtomicInteger(0)

        server.createContext("/apkpure/b/APK/com.test.switchmirror") { ex ->
            apkPureHits.incrementAndGet()
            ex.responseHeaders.add("Content-Type", "application/vnd.android.package-archive")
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
        server.createContext("/aptoide/getMeta") { ex ->
            val json = """{"nodes":{"meta":{"data":{"file":{"path":"http://127.0.0.1:$port/aptoide/app.apk","filesize":"${payload.size}"}}}}}""".toByteArray()
            ex.sendResponseHeaders(200, json.size.toLong())
            ex.responseBody.use { it.write(json) }
            ex.close()
        }
        server.createContext("/aptoide/app.apk") { ex ->
            aptoideApkHits.incrementAndGet()
            ex.sendResponseHeaders(200, payload.size.toLong())
            ex.responseBody.use { it.write(payload) }
            ex.close()
        }
        server.start()

        try {
            val http = OkHttpClient.Builder()
                .connectTimeout(2, TimeUnit.SECONDS)
                .readTimeout(2, TimeUnit.SECONDS)
                .build()
            InstallManager.testCacheDirOverride = tempFolder.newFolder("switch_cache")
            InstallManager.testIntegrityCheckerOverride = { _, _ -> true }
            InstallManager.testInstallerOverride = { _, _ -> true to "Installed" }
            InstallManager.testResolverConfigOverride = ApkDownloadRepository.ResolverConfig(
                httpClient = http,
                playResolver = { emptyList() },
                apkPureBaseUrl = "http://127.0.0.1:$port/apkpure",
                aptoideMirrors = listOf("http://127.0.0.1:$port/aptoide/getMeta?pkg="),
                aptoideSearchBase = "http://127.0.0.1:$port/aptoide/search?q=",
                repositories = emptyList(),
                isSourceEnabled = { true },
                debugForceTierProvider = { null }
            )

            val app = AppInfo(packageName = "com.test.switchmirror", name = "Switch Mirror")
            InstallManager.installSmart(app, forcedSource = null)

            val startedDeadline = System.currentTimeMillis() + 3_000L
            while (System.currentTimeMillis() < startedDeadline &&
                !(InstallManager.progress.value.phase == InstallPhase.DOWNLOADING &&
                    InstallManager.progress.value.bytesDownloaded >= 8192)
            ) {
                Thread.sleep(15)
            }
            assertEquals(InstallPhase.DOWNLOADING, InstallManager.progress.value.phase)

            InstallManager.pause(app.packageName)
            val pausedDeadline = System.currentTimeMillis() + 2_000L
            while (System.currentTimeMillis() < pausedDeadline &&
                InstallManager.pausedDownloads.value[app.packageName] == null
            ) {
                Thread.sleep(15)
            }
            assertEquals(null, InstallManager.pausedDownloads.value.getValue(app.packageName).forcedSource)

            // Resuming with explicit Aptoide mirror must discard Auto (APKPure) .part and install from Aptoide
            InstallManager.resume(app, forcedSource = DownloadSourceId.APTOIDE)
            val doneDeadline = System.currentTimeMillis() + 4_000L
            while (System.currentTimeMillis() < doneDeadline &&
                InstallManager.progress.value.phase != InstallPhase.SUCCESS
            ) {
                Thread.sleep(15)
            }
            assertEquals(InstallPhase.SUCCESS, InstallManager.progress.value.phase)
            // 1 resolve probe + 1 initial download stream before pause; resume under Aptoide never re-hits APKPure
            assertEquals(2, apkPureHits.get())
            assertEquals(1, aptoideApkHits.get())
            assertEquals(app.packageName to "Aptoide", InstallManager.lastResolvedSourceForTest)
        } finally {
            InstallManager.resetForTesting()
            server.stop(0)
        }
    }

    private fun sampleUpdateItem(packageName: String, remoteVersionCode: Long): AppUpdateItem =
        AppUpdateItem(
            packageName = packageName,
            title = packageName,
            iconUrl = null,
            installedVersionName = "1.0.0",
            newVersionName = "2.0.0",
            whatsNew = "Bug fixes",
            sizeFormatted = "24 MB",
            playApp = AppInfo(
                packageName = packageName,
                name = packageName,
                versionName = "2.0.0",
                versionCode = remoteVersionCode,
                source = "play",
                isInstalled = true,
                installState = InstallState.UPDATE
            )
        )
}
