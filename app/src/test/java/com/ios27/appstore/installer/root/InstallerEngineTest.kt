package com.ios27.appstore.installer.root

import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.InstallState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InstallerEngineTest {

    @Test
    fun storedModeDefaultsToAutoAndRoundTripsAllModes() {
        assertEquals(InstallerMode.AUTO, InstallerMode.fromStored(null))
        assertEquals(InstallerMode.AUTO, InstallerMode.fromStored("UNKNOWN_MODE"))
        InstallerMode.entries.forEach { mode ->
            assertEquals(mode, InstallerMode.fromStored(mode.name))
        }
    }

    @Test
    fun autoModeRespectsRootThenShizukuThenStandardOrder() {
        assertEquals(
            ResolvedBackend.ROOT,
            InstallerEngine.resolveBackend(
                mode = InstallerMode.AUTO,
                rootGranted = true,
                shizukuRunning = true,
                shizukuGranted = true
            )
        )
        assertEquals(
            ResolvedBackend.SHIZUKU,
            InstallerEngine.resolveBackend(
                mode = InstallerMode.AUTO,
                rootGranted = false,
                shizukuRunning = true,
                shizukuGranted = true
            )
        )
        assertEquals(
            ResolvedBackend.STANDARD,
            InstallerEngine.resolveBackend(
                mode = InstallerMode.AUTO,
                rootGranted = false,
                shizukuRunning = true,
                shizukuGranted = false
            )
        )
        assertEquals(
            ResolvedBackend.STANDARD,
            InstallerEngine.resolveBackend(
                mode = InstallerMode.AUTO,
                rootGranted = false,
                shizukuRunning = false,
                shizukuGranted = true
            )
        )
    }

    @Test
    fun explicitModeOverridesEnvironment() {
        assertEquals(
            ResolvedBackend.STANDARD,
            InstallerEngine.resolveBackend(
                mode = InstallerMode.STANDARD,
                rootGranted = true,
                shizukuRunning = true,
                shizukuGranted = true
            )
        )
        assertEquals(
            ResolvedBackend.SHIZUKU,
            InstallerEngine.resolveBackend(
                mode = InstallerMode.SHIZUKU,
                rootGranted = true,
                shizukuRunning = true,
                shizukuGranted = true
            )
        )
        assertEquals(
            ResolvedBackend.ROOT,
            InstallerEngine.resolveBackend(
                mode = InstallerMode.ROOT,
                rootGranted = false,
                shizukuRunning = true,
                shizukuGranted = true
            )
        )
    }

    @Test
    fun sessionIdParsingAndCanonicalVendingCommandsMatchContract() {
        assertEquals("90041931", InstallerEngine.parseSessionId("Success: created install session [90041931]"))
        assertNull(InstallerEngine.parseSessionId("Failure [INSTALL_FAILED_INSUFFICIENT_STORAGE]"))

        assertEquals(
            "pm install-create -i com.android.vending -r",
            InstallerEngine.buildCreateSessionCommand()
        )
        assertEquals(
            "pm install-commit 90041931",
            InstallerEngine.buildCommitSessionCommand("90041931")
        )
        assertEquals(
            "pm install-abandon 90041931",
            InstallerEngine.buildAbandonSessionCommand("90041931")
        )

        val splitCmd = InstallerEngine.buildWriteSplitCommand(
            sizeBytes = 4096L,
            sessionId = "90041931",
            index = 1,
            filePath = "/data/user/0/com.ios27.appstore/cache/base '1'.apk"
        )
        assertTrue(splitCmd.startsWith("pm install-write -S 4096 90041931 1.apk - < "))
        assertTrue(splitCmd.contains("'\\''1'\\''"))
    }

    @Test
    fun resolveDownloadActionStateCoversAllLifecycleAndRedownloadTransitions() {
        val pkg = "com.example.demo"
        val app = AppInfo(packageName = pkg, name = "Demo")

        assertEquals(
            DownloadActionState.IdleGet,
            InstallerEngine.resolveDownloadActionState(
                app = app,
                isInstalled = false,
                isOwned = false,
                previouslyInstalled = emptySet(),
                activeProgress = null,
                pausedDownloads = emptyMap()
            )
        )

        // Previously installed but currently uninstalled => IdleRedownload
        assertEquals(
            DownloadActionState.IdleRedownload,
            InstallerEngine.resolveDownloadActionState(
                app = app,
                isInstalled = false,
                isOwned = false,
                previouslyInstalled = setOf(pkg),
                activeProgress = null,
                pausedDownloads = emptyMap()
            )
        )

        // Installed vs update available
        assertEquals(
            DownloadActionState.InstalledOpen,
            InstallerEngine.resolveDownloadActionState(
                app = app.copy(installState = InstallState.OPEN),
                isInstalled = true,
                previouslyInstalled = setOf(pkg),
                activeProgress = null,
                pausedDownloads = emptyMap()
            )
        )
        assertEquals(
            DownloadActionState.UpdateAvailable,
            InstallerEngine.resolveDownloadActionState(
                app = app.copy(installState = InstallState.UPDATE),
                isInstalled = true,
                previouslyInstalled = setOf(pkg),
                activeProgress = null,
                pausedDownloads = emptyMap()
            )
        )

        // Connecting, Downloading, Installing
        assertEquals(
            DownloadActionState.Connecting,
            InstallerEngine.resolveDownloadActionState(
                app = app,
                isInstalled = false,
                activeProgress = InstallProgress(pkg, InstallPhase.CONNECTING, 0f),
                pausedDownloads = emptyMap()
            )
        )
        assertEquals(
            DownloadActionState.Downloading(0.45f),
            InstallerEngine.resolveDownloadActionState(
                app = app,
                isInstalled = false,
                activeProgress = InstallProgress(pkg, InstallPhase.DOWNLOADING, 0.45f),
                pausedDownloads = emptyMap()
            )
        )
        assertEquals(
            DownloadActionState.Installing,
            InstallerEngine.resolveDownloadActionState(
                app = app,
                isInstalled = false,
                activeProgress = InstallProgress(pkg, InstallPhase.INSTALLING, 0.9f),
                pausedDownloads = emptyMap()
            )
        )

        // Paused state remains resolved even while another package becomes active
        val paused = PausedDownloadState(
            packageName = pkg,
            app = app,
            progress = 0.6f,
            partialFilePath = "/cache/demo.apk.part",
            bytesDownloaded = 600L,
            totalBytes = 1000L
        )
        assertEquals(
            DownloadActionState.Paused(0.6f, "/cache/demo.apk.part", 600L),
            InstallerEngine.resolveDownloadActionState(
                app = app,
                isInstalled = false,
                activeProgress = InstallProgress("com.other.app", InstallPhase.DOWNLOADING, 0.2f),
                pausedDownloads = mapOf(pkg to paused)
            )
        )

        // Terminal SUCCESS does not force InstalledOpen if user later uninstalled the package
        assertEquals(
            DownloadActionState.IdleRedownload,
            InstallerEngine.resolveDownloadActionState(
                app = app,
                isInstalled = false,
                previouslyInstalled = setOf(pkg),
                activeProgress = InstallProgress(pkg, InstallPhase.SUCCESS, 1f),
                pausedDownloads = emptyMap()
            )
        )
    }
}
