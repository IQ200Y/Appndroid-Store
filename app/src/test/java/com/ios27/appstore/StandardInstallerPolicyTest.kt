package com.ios27.appstore

import com.ios27.appstore.data.repos.FdroidRepositoryManager
import com.ios27.appstore.data.repos.GitHubReleasesRepository
import com.ios27.appstore.installer.root.InstallManager
import com.ios27.appstore.installer.root.RootPackageInstaller
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StandardInstallerPolicyTest {

    @Test
    fun shouldRequestUpdateOwnership_trueForFdroidIzzyGitHubAndHistory_falseForPlay() {
        assertTrue(
            InstallManager.shouldRequestUpdateOwnership(
                fromHistory = false,
                appSource = "${FdroidRepositoryManager.SOURCE_PREFIX}org.fdroid.fdroid",
                normalizedSource = "Mirror"
            )
        )
        assertTrue(
            InstallManager.shouldRequestUpdateOwnership(
                fromHistory = false,
                appSource = "play",
                normalizedSource = "F-Droid"
            )
        )
        assertTrue(
            InstallManager.shouldRequestUpdateOwnership(
                fromHistory = false,
                appSource = "play",
                normalizedSource = "IzzyOnDroid"
            )
        )
        assertTrue(
            InstallManager.shouldRequestUpdateOwnership(
                fromHistory = false,
                appSource = "${GitHubReleasesRepository.SOURCE_PREFIX}owner/repo",
                normalizedSource = "Mirror"
            )
        )
        assertTrue(
            InstallManager.shouldRequestUpdateOwnership(
                fromHistory = false,
                appSource = "play",
                normalizedSource = "GitHub Releases"
            )
        )
        assertTrue(
            InstallManager.shouldRequestUpdateOwnership(
                fromHistory = true,
                appSource = "play",
                normalizedSource = "Google Play"
            )
        )

        // Standard Google Play & mirror installs must NOT claim update ownership
        assertFalse(
            InstallManager.shouldRequestUpdateOwnership(
                fromHistory = false,
                appSource = "play",
                normalizedSource = "Google Play"
            )
        )
        assertFalse(
            InstallManager.shouldRequestUpdateOwnership(
                fromHistory = false,
                appSource = "play",
                normalizedSource = "APKPure"
            )
        )
    }

    @Test
    fun userActionNotRequired_onlyAppliesToUpdatesOnApi31Plus() {
        // API 30 -> never
        assertFalse(RootPackageInstaller.shouldUseUserActionNotRequired(apiLevel = 30, isUpdate = false))
        assertFalse(RootPackageInstaller.shouldUseUserActionNotRequired(apiLevel = 30, isUpdate = true))

        // API 31+ fresh install -> never
        assertFalse(RootPackageInstaller.shouldUseUserActionNotRequired(apiLevel = 31, isUpdate = false))
        assertFalse(RootPackageInstaller.shouldUseUserActionNotRequired(apiLevel = 35, isUpdate = false))

        // API 31+ update -> true
        assertTrue(RootPackageInstaller.shouldUseUserActionNotRequired(apiLevel = 31, isUpdate = true))
        assertTrue(RootPackageInstaller.shouldUseUserActionNotRequired(apiLevel = 34, isUpdate = true))
        assertTrue(RootPackageInstaller.shouldUseUserActionNotRequired(apiLevel = 35, isUpdate = true))
    }

    @Test
    fun gentleUpdateConstraints_onlyAppliesToSilentBackgroundUpdatesOnApi34Plus() {
        // Manual updates -> NEVER delayed by GENTLE_UPDATE
        assertFalse(
            RootPackageInstaller.shouldUseGentleUpdateConstraints(
                apiLevel = 34,
                isUpdate = true,
                isSilentBackgroundAutoUpdate = false
            )
        )
        assertFalse(
            RootPackageInstaller.shouldUseGentleUpdateConstraints(
                apiLevel = 35,
                isUpdate = true,
                isSilentBackgroundAutoUpdate = false
            )
        )

        // Fresh installs -> NEVER
        assertFalse(
            RootPackageInstaller.shouldUseGentleUpdateConstraints(
                apiLevel = 34,
                isUpdate = false,
                isSilentBackgroundAutoUpdate = true
            )
        )

        // Pre-API 34 -> NEVER
        assertFalse(
            RootPackageInstaller.shouldUseGentleUpdateConstraints(
                apiLevel = 33,
                isUpdate = true,
                isSilentBackgroundAutoUpdate = true
            )
        )

        // Silent background auto-update updates on API 34+ -> true
        assertTrue(
            RootPackageInstaller.shouldUseGentleUpdateConstraints(
                apiLevel = 34,
                isUpdate = true,
                isSilentBackgroundAutoUpdate = true
            )
        )
        assertTrue(
            RootPackageInstaller.shouldUseGentleUpdateConstraints(
                apiLevel = 35,
                isUpdate = true,
                isSilentBackgroundAutoUpdate = true
            )
        )
    }
}
