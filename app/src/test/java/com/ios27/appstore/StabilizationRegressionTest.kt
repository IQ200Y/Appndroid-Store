package com.ios27.appstore

import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.InstallState
import com.ios27.appstore.data.repository.AppUpdateItem
import com.ios27.appstore.data.repository.InstalledAppItem
import com.ios27.appstore.data.repository.SearchRepository
import com.ios27.appstore.data.repository.UpdatesRepository
import com.ios27.appstore.data.settings.MirrorPingService
import com.ios27.appstore.installer.root.InstalledPackageMonitor
import com.ios27.appstore.installer.root.InstallerEngine
import com.ios27.appstore.ui.components.StoreActionButtonStateHolder
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Automated regression suite covering:
 * 1. MirrorPingService honesty (APKMirror sidebar filtering + APKPure binary/3xx checks)
 * 2. InstallerEngine.isBackendTransportFailure AUTO failover classification
 * 3. UpdatesRepository version eligibility & pruneResolvedUpdatesWithNames parity
 * 4. StoreActionButtonStateHolder reactive slices (installedVersionNames, ignoredUpdates, archivedDelisted)
 */
class StabilizationRegressionTest {

    // ---- 1. MirrorPingService honesty ---------------------------------------------------------

    @Test
    fun apkMirror_noResultsWithSidebarLinks_returnsNull() {
        val html = """
            <html>
              <body>
                <div id="content">
                  <div class="listWidget">
                    <p>No results found for "com.nonexistent.app"</p>
                  </div>
                </div>
                <aside id="sidebar">
                  <h3>Latest Uploads</h3>
                  <a href="/apk/google-inc/chrome/chrome-130-android-apk-download/">Chrome</a>
                  <a href="/apk/whatsapp-inc/whatsapp/whatsapp-2-android-apk-download/">WhatsApp</a>
                </aside>
              </body>
            </html>
        """.trimIndent()

        assertNull(MirrorPingService.extractApkMirrorSearchResultPath(html))
    }

    @Test
    fun apkMirror_sidebarOnlyLinksWithoutMainResult_returnsNull() {
        val html = """
            <html>
              <body>
                <div id="content">
                  <div class="listWidget">
                    <div class="search-empty">Nothing here</div>
                  </div>
                </div>
                <div id="sidebar">
                  <h3>Popular Apps</h3>
                  <a href="/apk/meta/threads/threads-300-android-apk-download/">Threads</a>
                </div>
              </body>
            </html>
        """.trimIndent()

        assertNull(MirrorPingService.extractApkMirrorSearchResultPath(html))
    }

    @Test
    fun apkMirror_validMainResultBeforeSidebar_extractsMainPathOnly() {
        val html = """
            <html>
              <body>
                <div id="content">
                  <div class="listWidget">
                    <a href="/apk/instagram/threads/threads-360-android-apk-download/">Threads 360</a>
                  </div>
                </div>
                <div id="sidebar">
                  <h3>Latest Uploads</h3>
                  <a href="/apk/other/unrelated/unrelated-1-android-apk-download/">Unrelated</a>
                </div>
              </body>
            </html>
        """.trimIndent()

        assertEquals(
            "/apk/instagram/threads/threads-360-android-apk-download/",
            MirrorPingService.extractApkMirrorSearchResultPath(html)
        )
    }

    @Test
    fun apkPure_rejectsHtml200AndNonBinary302_acceptsWinudfRedirectAndBinary200() {
        assertFalse(
            MirrorPingService.isValidApkPureProbeResponse(
                code = 200,
                contentType = "text/html; charset=utf-8",
                location = null
            )
        )
        assertFalse(
            MirrorPingService.isValidApkPureProbeResponse(
                code = 302,
                contentType = null,
                location = "https://apkpure.com/not-found"
            )
        )
        assertFalse(
            MirrorPingService.isValidApkPureProbeResponse(
                code = 302,
                contentType = null,
                location = ""
            )
        )
        assertTrue(
            MirrorPingService.isValidApkPureProbeResponse(
                code = 302,
                contentType = null,
                location = "https://d-01.winudf.com/b/XAPK/com.example.game?version=latest"
            )
        )
        assertTrue(
            MirrorPingService.isValidApkPureProbeResponse(
                code = 200,
                contentType = "application/vnd.android.package-archive",
                location = null
            )
        )
    }

    // ---- 2. InstallerEngine.isBackendTransportFailure -----------------------------------------

    @Test
    fun installerEngine_transportFailuresTriggerAutoFailover() {
        assertTrue(InstallerEngine.isBackendTransportFailure("Root write failed: exit 1"))
        assertTrue(InstallerEngine.isBackendTransportFailure("Root commit failed: exit 1"))
        assertTrue(InstallerEngine.isBackendTransportFailure("pm uninstall failed: exit 1"))
        assertTrue(InstallerEngine.isBackendTransportFailure("Shizuku commit failed: broken pipe"))
        assertTrue(
            InstallerEngine.isBackendTransportFailure(
                "Could not bind Shizuku UserService (timed out after 6000ms)"
            )
        )
    }

    @Test
    fun installerEngine_realPackageRejectionsNeverTriggerFailover() {
        assertFalse(
            InstallerEngine.isBackendTransportFailure(
                "INSTALL_FAILED_UPDATE_INCOMPATIBLE: signatures do not match"
            )
        )
        assertFalse(
            InstallerEngine.isBackendTransportFailure("INSTALL_FAILED_VERSION_DOWNGRADE")
        )
        assertFalse(
            InstallerEngine.isBackendTransportFailure("DELETE_FAILED_DEVICE_POLICY_MANAGER")
        )
        assertFalse(
            InstallerEngine.isBackendTransportFailure("Signature mismatch")
        )
    }

    // ---- 3. UpdatesRepository eligibility & pruning -------------------------------------------

    @Test
    fun updatesRepository_sameVersionNameDifferentVersionCode_isNotEligible() {
        assertFalse(
            UpdatesRepository.isEligibleVersionUpdate(
                installedVersionCode = 500L,
                installedVersionName = "459.0.0.50.69",
                remoteVersionCode = 501L,
                remoteVersionName = "459.0.0.50.69",
                allowLowerSemVerOnHigherVersionCode = false
            )
        )
        assertFalse(
            UpdatesRepository.isEligibleVersionUpdate(
                installedVersionCode = 500L,
                installedVersionName = "459.0.0.50.69",
                remoteVersionCode = 501L,
                remoteVersionName = "459.0.0.50.69",
                allowLowerSemVerOnHigherVersionCode = true
            )
        )
    }

    @Test
    fun updatesRepository_higherPlayVersionCodeWithLowerSemVer_survivesPrune() {
        val playUpdate = AppUpdateItem(
            packageName = "com.instagram.barcelona",
            title = "Threads",
            iconUrl = null,
            installedVersionName = "360.0.0.50.109",
            newVersionName = "359.1.0.10.90",
            whatsNew = "",
            sizeFormatted = "80 MB",
            playApp = AppInfo(
                packageName = "com.instagram.barcelona",
                name = "Threads",
                versionName = "359.1.0.10.90",
                versionCode = 650_000_002L,
                source = "play",
                isInstalled = true,
                installState = InstallState.UPDATE
            )
        )

        val pruned = UpdatesRepository.pruneResolvedUpdatesWithNames(
            current = listOf(playUpdate),
            installedInfo = mapOf("com.instagram.barcelona" to (650_000_001L to "360.0.0.50.109"))
        )

        assertEquals(1, pruned.size)
        assertEquals("com.instagram.barcelona", pruned.first().packageName)
    }

    // ---- 4. StoreActionButtonStateHolder reactive slices --------------------------------------

    @Test
    fun storeActionButtonStateHolder_syncsVersionNamesIgnoredAndArchived() {
        val holder = StoreActionButtonStateHolder()

        holder.syncInstalledVersionNames(
            listOf(
                InstalledAppItem(
                    packageName = "com.instagram.barcelona",
                    appName = "Threads",
                    versionName = "459.0.0.50.69",
                    versionCode = 500L,
                    apkSizeBytes = 1_000L,
                    sizeFormatted = "1 KB",
                    isGame = false,
                    installedTimeMillis = 0L,
                    installSourceDisplay = "Google Play Store",
                    installedByThisStore = false
                )
            )
        )
        holder.syncSetDiff(holder.ignoredUpdates, setOf("com.example.ignored"))
        holder.syncSetDiff(holder.archivedDelisted, setOf("com.rovio.angrybirds"))

        assertEquals("459.0.0.50.69", holder.installedVersionNames["com.instagram.barcelona"])
        assertEquals(true, holder.ignoredUpdates["com.example.ignored"])
        assertEquals(true, holder.archivedDelisted["com.rovio.angrybirds"])

        holder.syncSetDiff(holder.ignoredUpdates, emptySet())
        assertNull(holder.ignoredUpdates["com.example.ignored"])
    }

    // ---- 5. InstalledPackageMonitor ordering invariant ----------------------------------------

    @Test
    fun installedPackageMonitor_updatesInstalledVersionsBeforeEmittingLaunchable() = runBlocking {
        InstalledPackageMonitor.resetForTesting()
        try {
            var observedVersionsOnLaunchableEmit: Map<String, Long>? = null
            val waiter = async {
                InstalledPackageMonitor.launchablePackages.first { "com.rovio.ab.rush" in it }
                observedVersionsOnLaunchableEmit = InstalledPackageMonitor.currentInstalledVersions()
            }
            InstalledPackageMonitor.applyPackageSnapshot(
                packageName = "com.rovio.ab.rush",
                versionCode = 1311L,
                launchable = true
            )
            waiter.await()
            assertEquals(1311L, observedVersionsOnLaunchableEmit?.get("com.rovio.ab.rush"))
        } finally {
            InstalledPackageMonitor.resetForTesting()
        }
    }

    // ---- 6. Play Search blank versionName never triggers false UPDATE -------------------------

    @Test
    fun playSearchResultWithBlankVersionName_notInUpdatesRepo_resolvesToOpen() {
        val searchApp = AppInfo(
            packageName = "com.instagram.barcelona",
            name = "Threads",
            versionCode = 999_999L,
            versionName = "",
            source = "play",
            installState = InstallState.UPDATE
        )
        val resolved = SearchRepository.resolveAppInstallState(
            app = searchApp,
            installedVersions = mapOf("com.instagram.barcelona" to 500_000L)
        )
        assertTrue(resolved.isInstalled)
        assertEquals(InstallState.OPEN, resolved.installState)

        val hasPendingUpdate = InstallerEngine.evaluateHasPendingUpdate(
            app = searchApp,
            isInstalled = true,
            isKnownUpdate = false,
            installedVersionCode = 500_000L,
            installedVersionName = "360.0.0.50.109"
        )
        assertFalse(hasPendingUpdate)
    }

    // ---- 7. Defensive pm stdout parser --------------------------------------------------------

    @Test
    fun pmOutputParser_rejectsExitZeroFailureAndAcceptsSuccess() {
        val failureOutput = "Failure [INSTALL_FAILED_NO_MATCHING_ABIS: Failed to extract native libraries]"
        assertFalse(InstallerEngine.isPmOutputSuccess(exitCode = 0, output = failureOutput))
        assertFalse(InstallerEngine.isBackendTransportFailure("Root commit failed: $failureOutput"))

        assertTrue(InstallerEngine.isPmOutputSuccess(exitCode = 0, output = "Success"))
        assertFalse(InstallerEngine.isPmOutputSuccess(exitCode = 1, output = "Success"))
        assertFalse(InstallerEngine.isPmOutputSuccess(exitCode = 0, output = ""))
    }

    // ---- 8. Signed-in Play same-versionName update + anti-loop guard --------------------------

    @Test
    fun signedInPlay_sameVersionNameWithHigherVersionCode_isEligibleAndSurvivesPruneUntilInstalled() {
        UpdatesRepository.clearAntiLoopForPackage("com.instagram.barcelona")
        try {
            // Signed-in Play allows same versionName when versionCode strictly increases.
            assertTrue(
                UpdatesRepository.isEligibleVersionUpdate(
                    installedVersionCode = 500L,
                    installedVersionName = "459.0.0.50.69",
                    remoteVersionCode = 501L,
                    remoteVersionName = "459.0.0.50.69",
                    allowLowerSemVerOnHigherVersionCode = true,
                    allowSameVersionNameOnHigherVersionCode = true,
                    packageName = "com.instagram.barcelona"
                )
            )

            val playUpdate = AppUpdateItem(
                packageName = "com.instagram.barcelona",
                title = "Threads",
                iconUrl = null,
                installedVersionName = "459.0.0.50.69",
                newVersionName = "459.0.0.50.69",
                whatsNew = "",
                sizeFormatted = "80 MB",
                playApp = AppInfo(
                    packageName = "com.instagram.barcelona",
                    name = "Threads",
                    versionName = "459.0.0.50.69",
                    versionCode = 501L,
                    source = "play",
                    isInstalled = true,
                    installState = InstallState.UPDATE
                )
            )

            // Survives prune when signed in and installedVersionCode < remoteVersionCode.
            val beforeInstall = UpdatesRepository.pruneResolvedUpdatesWithNames(
                current = listOf(playUpdate),
                installedInfo = mapOf("com.instagram.barcelona" to (500L to "459.0.0.50.69")),
                allowSameVersionNameForPlay = true
            )
            assertEquals(1, beforeInstall.size)

            // Once installed (installedVersionCode == remoteVersionCode), resolves to OPEN (pruned).
            assertFalse(
                UpdatesRepository.isEligibleVersionUpdate(
                    installedVersionCode = 501L,
                    installedVersionName = "459.0.0.50.69",
                    remoteVersionCode = 501L,
                    remoteVersionName = "459.0.0.50.69",
                    allowLowerSemVerOnHigherVersionCode = true,
                    allowSameVersionNameOnHigherVersionCode = true,
                    packageName = "com.instagram.barcelona"
                )
            )
            val afterInstall = UpdatesRepository.pruneResolvedUpdatesWithNames(
                current = listOf(playUpdate),
                installedInfo = mapOf("com.instagram.barcelona" to (501L to "459.0.0.50.69")),
                allowSameVersionNameForPlay = true
            )
            assertTrue(afterInstall.isEmpty())
        } finally {
            UpdatesRepository.clearAntiLoopForPackage("com.instagram.barcelona")
        }
    }

    @Test
    fun anonymousPlayAndMirrors_sameVersionNameWithHigherVersionCode_returnsFalse() {
        assertFalse(
            UpdatesRepository.isEligibleVersionUpdate(
                installedVersionCode = 500L,
                installedVersionName = "459.0.0.50.69",
                remoteVersionCode = 501L,
                remoteVersionName = "459.0.0.50.69",
                allowLowerSemVerOnHigherVersionCode = true,
                allowSameVersionNameOnHigherVersionCode = false,
                packageName = "com.instagram.barcelona"
            )
        )
        assertFalse(
            UpdatesRepository.isEligibleVersionUpdate(
                installedVersionCode = 500L,
                installedVersionName = "459.0.0.50.69",
                remoteVersionCode = 501L,
                remoteVersionName = "459.0.0.50.69",
                allowLowerSemVerOnHigherVersionCode = false,
                allowSameVersionNameOnHigherVersionCode = false,
                packageName = "com.instagram.barcelona"
            )
        )
    }

    @Test
    fun antiLoopGuard_suppressesNonAdvancingVersionCodeAndAllowsStrictlyNewer() {
        val pkg = "com.instagram.barcelona"
        UpdatesRepository.clearAntiLoopForPackage(pkg)
        try {
            UpdatesRepository.recordNonAdvancingPlayInstall(pkg, expectedRemoteVersionCode = 501L)
            assertTrue(UpdatesRepository.isSuppressedByAntiLoop(pkg, 501L))
            assertFalse(
                UpdatesRepository.isEligibleVersionUpdate(
                    installedVersionCode = 500L,
                    installedVersionName = "459.0.0.50.69",
                    remoteVersionCode = 501L,
                    remoteVersionName = "459.0.0.50.69",
                    allowLowerSemVerOnHigherVersionCode = true,
                    allowSameVersionNameOnHigherVersionCode = true,
                    packageName = pkg
                )
            )
            // Strictly newer versionCode (502L) clears suppression and is eligible again.
            assertFalse(UpdatesRepository.isSuppressedByAntiLoop(pkg, 502L))
            assertTrue(
                UpdatesRepository.isEligibleVersionUpdate(
                    installedVersionCode = 500L,
                    installedVersionName = "459.0.0.50.69",
                    remoteVersionCode = 502L,
                    remoteVersionName = "459.0.0.50.69",
                    allowLowerSemVerOnHigherVersionCode = true,
                    allowSameVersionNameOnHigherVersionCode = true,
                    packageName = pkg
                )
            )
        } finally {
            UpdatesRepository.clearAntiLoopForPackage(pkg)
        }
    }
}
