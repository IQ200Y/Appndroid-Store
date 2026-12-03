package com.ios27.appstore

import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.repository.ApkDownloadRepository
import com.ios27.appstore.data.repository.TranslationRepository
import com.ios27.appstore.data.settings.AppVisibilityState
import com.ios27.appstore.data.settings.BatterySaverActivationReason
import com.ios27.appstore.data.settings.BatterySaverSettings
import com.ios27.appstore.data.settings.DeviceGlassCapabilities
import com.ios27.appstore.data.settings.FilteredAppEntry
import com.ios27.appstore.data.settings.GlassFallbackTier
import com.ios27.appstore.data.settings.GlassSurfaceStyle
import com.ios27.appstore.data.settings.LiquidGlassConfig
import com.ios27.appstore.data.settings.LiquidGlassNavBarConfig
import com.ios27.appstore.data.settings.NavBarGlassStyle
import com.ios27.appstore.data.settings.computeBatterySaverRuntimeState
import com.ios27.appstore.data.settings.resolveEffectiveLiquidGlassConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempFile

class FourFeatureUpgradeTest {

    @Test
    fun visibilityStateFiltersMutedFromDiscoveryButKeepsMutedInSearch() {
        val appA = AppInfo(packageName = "com.example.hidden", name = "Hidden App")
        val appB = AppInfo(packageName = "com.example.muted", name = "Muted App")
        val appC = AppInfo(packageName = "com.example.visible", name = "Visible App")

        val state = AppVisibilityState(
            hiddenApps = listOf(FilteredAppEntry(packageName = appA.packageName, title = appA.name)),
            mutedApps = listOf(FilteredAppEntry(packageName = appB.packageName, title = appB.name))
        )

        val discovery = state.filterDiscovery(listOf(appA, appB, appC))
        assertEquals(listOf("com.example.visible"), discovery.map { it.packageName })

        val search = state.filterSearchResults(listOf(appA, appB, appC))
        assertEquals(
            listOf("com.example.muted", "com.example.visible"),
            search.map { it.packageName }
        )

        val restoredAll = AppVisibilityState()
        assertEquals(3, restoredAll.filterDiscovery(listOf(appA, appB, appC)).size)
        assertEquals(3, restoredAll.filterSearchResults(listOf(appA, appB, appC)).size)
    }

    @Test
    fun apkMagicByteVerificationAcceptsZipApkHeaderAndRejectsHtmlOrShortPayloads() {
        val validHeader = byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x14, 0x00)
        val htmlPayload = "<!DOCTYPE html><html>error</html>".toByteArray()
        val shortPayload = byteArrayOf(0x50, 0x4B, 0x03)

        assertTrue(ApkDownloadRepository.hasZipApkMagic(validHeader))
        assertFalse(ApkDownloadRepository.hasZipApkMagic(htmlPayload))
        assertFalse(ApkDownloadRepository.hasZipApkMagic(shortPayload))
        assertFalse(ApkDownloadRepository.hasZipApkMagic(ByteArray(0)))

        val tmpZip: File = createTempFile(prefix = "magic-ok", suffix = ".apk").toFile()
        val tmpHtml: File = createTempFile(prefix = "magic-bad", suffix = ".apk").toFile()
        try {
            tmpZip.writeBytes(validHeader)
            tmpHtml.writeBytes(htmlPayload)
            assertTrue(ApkDownloadRepository.hasZipApkMagicHeader(tmpZip))
            assertFalse(ApkDownloadRepository.hasZipApkMagicHeader(tmpHtml))
        } finally {
            tmpZip.delete()
            tmpHtml.delete()
        }
    }

    @Test
    fun batterySaverRuntimeTriggersAndNonDestructiveGlassOverrideWorkCorrectly() {
        val settings = BatterySaverSettings(
            manualEnabled = false,
            autoEnabled = true,
            thresholdPercent = 22, // snaps to 20
            followSystemBatterySaver = true,
            disableLiquidGlassBlur = true,
            disableDropletAndChromaticEffects = true
        )

        // Charging at 15% does NOT trigger auto low-battery mode
        val chargingState = computeBatterySaverRuntimeState(
            batteryPercent = 15,
            isCharging = true,
            isSystemPowerSaveMode = false,
            settings = settings
        )
        assertFalse(chargingState.isActive)
        assertEquals(20, chargingState.settings.thresholdPercent)

        // Unplugged at 20% triggers LOW_BATTERY
        val lowBatteryState = computeBatterySaverRuntimeState(
            batteryPercent = 20,
            isCharging = false,
            isSystemPowerSaveMode = false,
            settings = settings
        )
        assertTrue(lowBatteryState.isActive)
        assertEquals(BatterySaverActivationReason.LOW_BATTERY, lowBatteryState.activationReason)
        assertTrue(lowBatteryState.shouldDisableLiquidGlassBlur)
        assertTrue(lowBatteryState.shouldLimitConcurrentDownloadsToOne)
        assertTrue(lowBatteryState.shouldPauseBackgroundChecks)

        // Non-destructive Glass config override & automatic restoration when charging/standby
        val capabilities = DeviceGlassCapabilities(
            sdkInt = 35,
            isLowRamDevice = false,
            totalRamBytes = 8_000_000_000L,
            cpuCores = 8,
            fallbackTier = GlassFallbackTier.NONE,
            reasonLabel = "Full"
        )
        val storedGlass = LiquidGlassConfig.Default
        val storedNav = LiquidGlassNavBarConfig.Default

        val overridden = resolveEffectiveLiquidGlassConfig(
            stored = storedGlass,
            navBar = storedNav,
            capabilities = capabilities,
            batterySaverState = lowBatteryState
        )
        assertTrue(overridden.isBatterySaverOverrideActive)
        assertEquals(GlassSurfaceStyle.SOLID, overridden.buttonsAndPillsStyle)
        assertEquals(NavBarGlassStyle.SOLID, overridden.navBarConfig.styleMode)
        assertFalse(overridden.interactiveDragEnabled)

        val restored = resolveEffectiveLiquidGlassConfig(
            stored = storedGlass,
            navBar = storedNav,
            capabilities = capabilities,
            batterySaverState = chargingState
        )
        assertFalse(restored.isBatterySaverOverrideActive)
        assertEquals(GlassSurfaceStyle.LIQUID_GLASS, restored.buttonsAndPillsStyle)
        assertEquals(NavBarGlassStyle.LIQUID, restored.navBarConfig.styleMode)
        assertTrue(restored.interactiveDragEnabled)
    }

    @Test
    fun translationLongTextChunkerPreservesParagraphsAndSplitsAtSentenceBoundaries() {
        val p1 = "First short paragraph."
        val longSentence = "This is a clear sentence ending cleanly. "
        val p2 = buildString {
            repeat(25) { append(longSentence) }
        }.trim()
        val full = "$p1\n\n$p2"

        val chunks = TranslationRepository.splitParagraphsIntoChunks(full, maxChunkChars = 300)
        assertEquals(p1, chunks.first())
        assertTrue(chunks.size >= 4)
        assertTrue(chunks.all { it.length <= 300 && it.isNotBlank() })
        assertTrue(chunks.drop(1).all { it.endsWith(".") })
    }
}
