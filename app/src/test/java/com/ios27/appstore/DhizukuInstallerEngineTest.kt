package com.ios27.appstore

import com.ios27.appstore.installer.root.InstallerEngine
import com.ios27.appstore.installer.root.InstallerMode
import com.ios27.appstore.installer.root.ResolvedBackend
import com.ios27.appstore.installer.root.UninstallStrategy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DhizukuInstallerEngineTest {

    @Test
    fun resolveBackend_autoPriorityIsRootThenShizukuThenDhizukuThenStandard() {
        // 1. All three available -> Root wins
        assertEquals(
            ResolvedBackend.ROOT,
            InstallerEngine.resolveBackend(
                mode = InstallerMode.AUTO,
                rootGranted = true,
                shizukuRunning = true,
                shizukuGranted = true,
                dhizukuRunning = true,
                dhizukuGranted = true
            )
        )

        // 2. Root unavailable, Shizuku + Dhizuku ready -> Shizuku wins
        assertEquals(
            ResolvedBackend.SHIZUKU,
            InstallerEngine.resolveBackend(
                mode = InstallerMode.AUTO,
                rootGranted = false,
                shizukuRunning = true,
                shizukuGranted = true,
                dhizukuRunning = true,
                dhizukuGranted = true
            )
        )

        // 3. Root & Shizuku unavailable, Dhizuku ready -> Dhizuku wins
        assertEquals(
            ResolvedBackend.DHIZUKU,
            InstallerEngine.resolveBackend(
                mode = InstallerMode.AUTO,
                rootGranted = false,
                shizukuRunning = false,
                shizukuGranted = false,
                dhizukuRunning = true,
                dhizukuGranted = true
            )
        )

        // 4. Dhizuku running without permission -> falls back to Standard
        assertEquals(
            ResolvedBackend.STANDARD,
            InstallerEngine.resolveBackend(
                mode = InstallerMode.AUTO,
                rootGranted = false,
                shizukuRunning = false,
                shizukuGranted = false,
                dhizukuRunning = true,
                dhizukuGranted = false
            )
        )

        // 5. Explicit DHIZUKU mode always resolves to DHIZUKU
        assertEquals(
            ResolvedBackend.DHIZUKU,
            InstallerEngine.resolveBackend(
                mode = InstallerMode.DHIZUKU,
                rootGranted = true,
                shizukuRunning = true,
                shizukuGranted = true,
                dhizukuRunning = false,
                dhizukuGranted = false
            )
        )

        // 6. Uninstall strategy maps DHIZUKU -> SILENT_DHIZUKU
        assertEquals(
            UninstallStrategy.SILENT_DHIZUKU,
            InstallerEngine.resolveUninstallStrategy(
                mode = InstallerMode.AUTO,
                rootGranted = false,
                shizukuRunning = false,
                shizukuGranted = false,
                dhizukuRunning = true,
                dhizukuGranted = true
            )
        )
    }

    @Test
    fun isBackendTransportFailure_recognizesDhizukuTransportAndExcludesPackageRejections() {
        assertTrue(
            InstallerEngine.isBackendTransportFailure(
                "Dhizuku Device Owner inactive (user confirmation required)"
            )
        )
        assertTrue(
            InstallerEngine.isBackendTransportFailure(
                "Could not bind Dhizuku UserService (timed out after 6000ms)"
            )
        )
        assertTrue(
            InstallerEngine.isBackendTransportFailure("Dhizuku is not active")
        )
        assertFalse(
            InstallerEngine.isBackendTransportFailure(
                "Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE]"
            )
        )
        assertFalse(
            InstallerEngine.isBackendTransportFailure(
                "Dhizuku commit failed: Failure [INSTALL_FAILED_VERSION_DOWNGRADE]"
            )
        )
    }
}
