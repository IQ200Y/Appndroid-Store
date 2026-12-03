package com.ios27.appstore.data.settings

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import com.ios27.appstore.integrity.PackageSourceEngine
import com.ios27.appstore.integrity.SourcePlatform
import com.ios27.appstore.ui.components.kbpsToLinearSliderFraction
import com.ios27.appstore.ui.components.linearSliderFractionToKbps
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsModelsAndSourcesTest {

    @Test
    fun speedLimitComputedPropertiesAndSummaries() {
        val unlimited = AppSettingsState(isSpeedLimitEnabled = false, speedLimitValue = 5f)
        assertEquals(0L, unlimited.maxDownloadBytesPerSecond)
        assertEquals("Unlimited", unlimited.speedLimitSummary)

        val mbInt = AppSettingsState(
            isSpeedLimitEnabled = true,
            speedLimitValue = 2f,
            speedLimitUnit = SpeedUnit.MB_PER_SEC
        )
        assertEquals(2L * 1024L * 1024L, mbInt.maxDownloadBytesPerSecond)
        assertEquals("2 MB/s", mbInt.speedLimitSummary)

        val mbFrac = AppSettingsState(
            isSpeedLimitEnabled = true,
            speedLimitValue = 1.5f,
            speedLimitUnit = SpeedUnit.MB_PER_SEC
        )
        assertEquals((1.5f * 1024f * 1024f).toLong(), mbFrac.maxDownloadBytesPerSecond)
        assertEquals("1.5 MB/s", mbFrac.speedLimitSummary)

        val kbLimit = AppSettingsState(
            isSpeedLimitEnabled = true,
            speedLimitValue = 500f,
            speedLimitUnit = SpeedUnit.KB_PER_SEC
        )
        assertEquals(500L * 1024L, kbLimit.maxDownloadBytesPerSecond)
        assertEquals("500 KB/s", kbLimit.speedLimitSummary)

        // Coercion floors
        val tinyMb = AppSettingsState(
            isSpeedLimitEnabled = true,
            speedLimitValue = 0f,
            speedLimitUnit = SpeedUnit.MB_PER_SEC
        )
        assertEquals((0.05f * 1024f * 1024f).toLong(), tinyMb.maxDownloadBytesPerSecond)
        assertEquals("0.05 MB/s", tinyMb.speedLimitSummary)

        val tinyKb = AppSettingsState(
            isSpeedLimitEnabled = true,
            speedLimitValue = 0.2f,
            speedLimitUnit = SpeedUnit.KB_PER_SEC
        )
        assertEquals(1024L, tinyKb.maxDownloadBytesPerSecond)
        assertEquals("1 KB/s", tinyKb.speedLimitSummary)
    }

    @Test
    fun canonicalSpeedKbpsPreservesValueAcrossUnitSwitchesAndLinearSlider() {
        val asMb = AppSettingsState(
            isSpeedLimitEnabled = true,
            speedLimitUnit = SpeedUnit.MB_PER_SEC,
            speedKbps = 2_048L
        )
        assertEquals("2 MB/s", asMb.speedLimitSummary)
        assertEquals(2L * 1024L * 1024L, asMb.maxDownloadBytesPerSecond)

        val switchedToKb = asMb.copy(speedLimitUnit = SpeedUnit.KB_PER_SEC)
        assertEquals("2048 KB/s", switchedToKb.speedLimitSummary)
        assertEquals(2L * 1024L * 1024L, switchedToKb.maxDownloadBytesPerSecond)

        // Linear 1..50 MB/s scale: 15 MB/s sits at ~28.6%, 25 MB/s sits at ~49%.
        val f15 = kbpsToLinearSliderFraction(15L * 1024L, SpeedUnit.MB_PER_SEC)
        assertEquals(14f / 49f, f15, 0.001f)
        assertEquals(15L * 1024L, linearSliderFractionToKbps(f15, SpeedUnit.MB_PER_SEC))

        val f25 = kbpsToLinearSliderFraction(25L * 1024L, SpeedUnit.MB_PER_SEC)
        assertEquals(24f / 49f, f25, 0.001f)
        assertEquals(25L * 1024L, linearSliderFractionToKbps(f25, SpeedUnit.MB_PER_SEC))

        // KB/s scale: 100..4096 KB/s
        assertEquals(0f, kbpsToLinearSliderFraction(100L, SpeedUnit.KB_PER_SEC), 0.001f)
        assertEquals(1f, kbpsToLinearSliderFraction(4096L, SpeedUnit.KB_PER_SEC), 0.001f)
        assertEquals(100L, linearSliderFractionToKbps(0f, SpeedUnit.KB_PER_SEC))
        assertEquals(4096L, linearSliderFractionToKbps(1f, SpeedUnit.KB_PER_SEC))
    }

    @Test
    fun downloadSourcesSummaryReflectsAutoAndManualModes() {
        val auto = AppSettingsState(downloadSourceAutoMode = true)
        assertEquals("Auto", auto.downloadSourcesSummary)

        val manual = AppSettingsState(
            downloadSourceAutoMode = false,
            enabledDownloadSources = setOf(DownloadSourceId.GOOGLE_PLAY, DownloadSourceId.APKPURE)
        )
        assertEquals("2 Selected", manual.downloadSourcesSummary)
    }

    @Test
    fun storeCurrencySummaryReflectsAllThreeModes() {
        assertEquals(
            "Google Play",
            AppSettingsState(currencyMode = StoreCurrencyMode.GOOGLE_PLAY_DEFAULT).storeCurrencySummary
        )
        assertEquals(
            "USD ($)",
            AppSettingsState(currencyMode = StoreCurrencyMode.USD).storeCurrencySummary
        )
        assertEquals(
            "IQD",
            AppSettingsState(
                currencyMode = StoreCurrencyMode.CUSTOM,
                customCurrencyCode = "IQD"
            ).storeCurrencySummary
        )
        assertEquals(
            "SAR",
            AppSettingsState(
                currencyMode = StoreCurrencyMode.CUSTOM,
                customCurrencyCode = "SAR"
            ).storeCurrencySummary
        )
    }

    @Test
    fun toggleDownloadSourceGuardSwitchesOffAutoAndPreventsZeroSources() {
        val all = DownloadSourceId.entries.toSet()

        // Tapping a source while Auto=true disables Auto and toggles that source off.
        val (autoAfterFirst, setAfterFirst) = SettingsRepository.computeToggledSources(
            currentAutoMode = true,
            currentEnabled = all,
            target = DownloadSourceId.APTOIDE
        )
        assertFalse(autoAfterFirst)
        assertEquals(all.size - 1, setAfterFirst.size)
        assertFalse(DownloadSourceId.APTOIDE in setAfterFirst)

        // Attempting to disable the last remaining source keeps it enabled.
        val onlyPlay = setOf(DownloadSourceId.GOOGLE_PLAY)
        val (autoLast, setLast) = SettingsRepository.computeToggledSources(
            currentAutoMode = false,
            currentEnabled = onlyPlay,
            target = DownloadSourceId.GOOGLE_PLAY
        )
        assertFalse(autoLast)
        assertEquals(onlyPlay, setLast)

        // Enabling another source adds it cleanly.
        val (autoAdded, setAdded) = SettingsRepository.computeToggledSources(
            currentAutoMode = false,
            currentEnabled = onlyPlay,
            target = DownloadSourceId.FDROID
        )
        assertFalse(autoAdded)
        assertEquals(setOf(DownloadSourceId.GOOGLE_PLAY, DownloadSourceId.FDROID), setAdded)
    }

    @Test
    fun parseEnabledDownloadSourcesMigratesPrunedLegacyEnumTokensGracefully() {
        val mixed = SettingsRepository.parseEnabledDownloadSources(
            "GOOGLE_PLAY,HAPPYMOD,LITEAPKS,APKPURE,MOBILISM"
        )
        assertEquals(setOf(DownloadSourceId.GOOGLE_PLAY, DownloadSourceId.APKPURE), mixed)

        val withApkMirror = SettingsRepository.parseEnabledDownloadSources(
            "GOOGLE_PLAY,APKMIRROR,LITEAPKS,APKPURE,MOBILISM"
        )
        assertEquals(
            setOf(DownloadSourceId.GOOGLE_PLAY, DownloadSourceId.APKMIRROR, DownloadSourceId.APKPURE),
            withApkMirror
        )

        // When only removed sources were persisted, fall back cleanly to all active sources.
        val onlyDead = SettingsRepository.parseEnabledDownloadSources(
            "LITEAPKS,HAPPYMOD,MOBILISM"
        )
        assertEquals(DownloadSourceId.entries.toSet(), onlyDead)
    }

    @Test
    fun storedPlayAccountDefaultsAndEquality() {
        val account = StoredPlayAccount(
            accountId = "user@gmail.com",
            email = "user@gmail.com",
            gsfId = "123456"
        )
        assertEquals("US", account.countryCode)
        assertEquals("United States", account.countryName)
        assertNull(account.displayName)
        assertNull(account.avatarUrl)
    }

    @Test
    fun packageSourceEngineRespectsFourRealSourcesPredicate() = runBlocking {
        // When both FDROID and APTOIDE are disabled, engine returns null without network hit.
        val disabledEngine = PackageSourceEngine(
            isSourceEnabled = { false }
        )
        assertNull(disabledEngine.resolve("org.fdroid.fdroid"))

        assertEquals(
            listOf(
                DownloadSourceId.GOOGLE_PLAY,
                DownloadSourceId.APKPURE,
                DownloadSourceId.UPTODOWN,
                DownloadSourceId.APKCOMBO,
                DownloadSourceId.APTOIDE,
                DownloadSourceId.FDROID,
                DownloadSourceId.IZZYONDROID,
                DownloadSourceId.APKMIRROR
            ),
            DownloadSourceId.entries
        )
        assertEquals("Google Play", DownloadSourceId.GOOGLE_PLAY.displayName)
        assertEquals("Official Store", DownloadSourceId.GOOGLE_PLAY.subtitle)
        assertEquals("Direct CDN Mirror", DownloadSourceId.APKPURE.subtitle)
        assertEquals("Official Direct APK", DownloadSourceId.UPTODOWN.subtitle)
        assertEquals("Direct CDN Mirror", DownloadSourceId.APKCOMBO.subtitle)
        assertEquals("Mirror Repository", DownloadSourceId.APTOIDE.subtitle)
        assertEquals("Open-Source Apps", DownloadSourceId.FDROID.subtitle)
        assertEquals("F-Droid Repo", DownloadSourceId.IZZYONDROID.subtitle)
        assertEquals("Signed Official APK", DownloadSourceId.APKMIRROR.subtitle)
        assertEquals(SourcePlatform.GOOGLE_PLAY.label, DownloadSourceId.GOOGLE_PLAY.displayName)

        val idleHealth = SourceHealthResult()
        assertEquals(SourceTestStatus.IDLE, idleHealth.status)
        assertTrue(idleHealth.latencyMs == 0L)
    }

    @Test
    fun translateLanguageSettingsDefaultAndParseCleanly() {
        val defaults = AppSettingsState()
        assertEquals("ar", defaults.preferredTranslateLangCode)
        assertEquals(setOf("ar", "en"), defaults.favoriteTranslateLangCodes)

        assertEquals(
            setOf("ar", "en"),
            SettingsRepository.parseFavoriteTranslateLangCodes(null)
        )
        assertEquals(
            emptySet<String>(),
            SettingsRepository.parseFavoriteTranslateLangCodes("")
        )
        assertEquals(
            setOf("ar", "tr", "zh-CN"),
            SettingsRepository.parseFavoriteTranslateLangCodes("AR, tr, zh-cn")
        )
    }

    @Test
    fun appVisibilityTogglesDefaultTrueAndPersistThroughPreferences() {
        val defaults = AppSettingsState()
        assertTrue(defaults.showGoToPlayButton)
        assertTrue(defaults.showAppMirrorSelector)

        val prefs = InMemoryPrefs()
        SettingsRepository.resetForTesting()
        try {
            SettingsRepository.hydrateFromPreferences(prefs)
            assertTrue(SettingsRepository.settings.value.showGoToPlayButton)
            assertTrue(SettingsRepository.settings.value.showAppMirrorSelector)

            SettingsRepository.setShowGoToPlayButtonInPrefs(prefs, false)
            SettingsRepository.setShowAppMirrorSelectorInPrefs(prefs, false)
            assertFalse(SettingsRepository.settings.value.showGoToPlayButton)
            assertFalse(SettingsRepository.settings.value.showAppMirrorSelector)
            assertFalse(prefs.getBoolean("show_go_to_play_button", true))
            assertFalse(prefs.getBoolean("show_app_mirror_selector", true))

            // Re-hydrate from persisted SharedPreferences to simulate cold launch.
            SettingsRepository.resetForTesting()
            SettingsRepository.hydrateFromPreferences(prefs)
            assertFalse(SettingsRepository.settings.value.showGoToPlayButton)
            assertFalse(SettingsRepository.settings.value.showAppMirrorSelector)

            SettingsRepository.setShowGoToPlayButtonInPrefs(prefs, true)
            assertTrue(SettingsRepository.settings.value.showGoToPlayButton)
            assertTrue(prefs.getBoolean("show_go_to_play_button", false))
        } finally {
            SettingsRepository.resetForTesting()
        }
    }

    @Test
    fun notificationSettingsDefaultTruePersistThroughPreferencesAndNotifyListeners() {
        val defaults = AppSettingsState()
        assertTrue(defaults.downloadNotificationsEnabled)
        assertTrue(defaults.recommendationNotificationsEnabled)

        val prefs = InMemoryPrefs()
        SettingsRepository.resetForTesting()
        try {
            // Verify public listener hooks accept (Context, Boolean) -> Unit cleanly.
            SettingsRepository.recommendationSettingListener = { _: Context, _: Boolean -> }
            SettingsRepository.downloadNotificationSettingListener = { _: Context, _: Boolean -> }

            val recHookEvents = mutableListOf<Boolean>()
            val dlHookEvents = mutableListOf<Boolean>()
            SettingsRepository.recommendationSettingChangeHookForTest = { recHookEvents += it }
            SettingsRepository.downloadNotificationSettingChangeHookForTest = { dlHookEvents += it }

            SettingsRepository.hydrateFromPreferences(prefs)
            assertTrue(SettingsRepository.settings.value.downloadNotificationsEnabled)
            assertTrue(SettingsRepository.settings.value.recommendationNotificationsEnabled)

            SettingsRepository.setDownloadNotificationsEnabledInPrefs(prefs, false)
            SettingsRepository.setRecommendationNotificationsEnabledInPrefs(prefs, false)
            // Redundant call with unchanged value must not re-fire change hook.
            SettingsRepository.setRecommendationNotificationsEnabledInPrefs(prefs, false)

            assertFalse(SettingsRepository.settings.value.downloadNotificationsEnabled)
            assertFalse(SettingsRepository.settings.value.recommendationNotificationsEnabled)
            assertFalse(prefs.getBoolean("download_notifications_enabled", true))
            assertFalse(prefs.getBoolean("recommendation_notifications_enabled", true))
            assertEquals(listOf(false), dlHookEvents)
            assertEquals(listOf(false), recHookEvents)

            // Re-hydrate from persisted SharedPreferences to simulate cold launch.
            SettingsRepository.resetForTesting()
            SettingsRepository.hydrateFromPreferences(prefs)
            assertFalse(SettingsRepository.settings.value.downloadNotificationsEnabled)
            assertFalse(SettingsRepository.settings.value.recommendationNotificationsEnabled)

            SettingsRepository.recommendationSettingChangeHookForTest = { recHookEvents += it }
            SettingsRepository.setRecommendationNotificationsEnabledInPrefs(prefs, true)
            assertTrue(SettingsRepository.settings.value.recommendationNotificationsEnabled)
            assertTrue(prefs.getBoolean("recommendation_notifications_enabled", false))
            assertEquals(listOf(false, true), recHookEvents)
        } finally {
            SettingsRepository.resetForTesting()
        }
    }

    @Test
    fun glassSurfaceStyleParsingAndDefaultsAreSafe() {
        val defaults = LiquidGlassConfig.Default
        assertEquals(GlassSurfaceStyle.LIQUID_GLASS, defaults.buttonsAndPillsStyle)
        assertEquals(GlassSurfaceStyle.LIQUID_GLASS, defaults.popupsAndMenusStyle)
        assertEquals(GlassSurfaceStyle.LIQUID_GLASS, defaults.controlsStyle)
        assertEquals(GlassSurfaceStyle.LIQUID_GLASS, defaults.cardsAndToolbarsStyle)
        assertTrue(defaults.interactiveDragEnabled)
        assertTrue(defaults.metaballContactEnabled)
        assertTrue(defaults.autoPerformanceFallback)

        assertEquals(GlassSurfaceStyle.LIQUID_GLASS, SettingsRepository.parseGlassSurfaceStyle(null))
        assertEquals(GlassSurfaceStyle.LIQUID_GLASS, SettingsRepository.parseGlassSurfaceStyle(""))
        assertEquals(GlassSurfaceStyle.LIQUID_GLASS, SettingsRepository.parseGlassSurfaceStyle("LEGACY_UNKNOWN"))
        assertEquals(GlassSurfaceStyle.LIQUID_GLASS, SettingsRepository.parseGlassSurfaceStyle("LIQUID_GLASS"))
        assertEquals(GlassSurfaceStyle.FROSTED, SettingsRepository.parseGlassSurfaceStyle("FROSTED"))
        assertEquals(GlassSurfaceStyle.FROSTED, SettingsRepository.parseGlassSurfaceStyle(" frosted "))
        assertEquals(GlassSurfaceStyle.SOLID, SettingsRepository.parseGlassSurfaceStyle("SOLID"))
        assertEquals(GlassSurfaceStyle.SOLID, SettingsRepository.parseGlassSurfaceStyle("solid"))
    }

    @Test
    fun deviceGlassCapabilitiesThresholdsResolveCorrectFallbackTiers() {
        // Android < 12 -> SOLID_ONLY
        assertEquals(
            GlassFallbackTier.SOLID_ONLY,
            DeviceGlassCapabilities.computeFallbackTier(
                sdkInt = Build.VERSION_CODES.Q, // API 29
                isLowRamDevice = false,
                totalRamBytes = 6_000_000_000L,
                cpuCores = 8
            )
        )
        // Android 12 / 12L -> FROSTED_ONLY
        assertEquals(
            GlassFallbackTier.FROSTED_ONLY,
            DeviceGlassCapabilities.computeFallbackTier(
                sdkInt = Build.VERSION_CODES.S, // API 31
                isLowRamDevice = false,
                totalRamBytes = 6_000_000_000L,
                cpuCores = 8
            )
        )
        assertEquals(
            GlassFallbackTier.FROSTED_ONLY,
            DeviceGlassCapabilities.computeFallbackTier(
                sdkInt = Build.VERSION_CODES.S_V2, // API 32
                isLowRamDevice = false,
                totalRamBytes = 6_000_000_000L,
                cpuCores = 8
            )
        )
        // Low-RAM Android 14 -> SOLID_ONLY
        assertEquals(
            GlassFallbackTier.SOLID_ONLY,
            DeviceGlassCapabilities.computeFallbackTier(
                sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE, // API 34
                isLowRamDevice = true,
                totalRamBytes = 6_000_000_000L,
                cpuCores = 8
            )
        )
        // Sub-2.4GB RAM Android 14 -> SOLID_ONLY
        assertEquals(
            GlassFallbackTier.SOLID_ONLY,
            DeviceGlassCapabilities.computeFallbackTier(
                sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
                isLowRamDevice = false,
                totalRamBytes = 2_200_000_000L,
                cpuCores = 8
            )
        )
        // 2-core 2.8GB Android 14 -> FROSTED_ONLY
        assertEquals(
            GlassFallbackTier.FROSTED_ONLY,
            DeviceGlassCapabilities.computeFallbackTier(
                sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
                isLowRamDevice = false,
                totalRamBytes = 2_800_000_000L,
                cpuCores = 2
            )
        )
        // 4-core 4.1GB API 37 (e.g. emulator-5554) -> NONE (Full Liquid Glass Parity!)
        val capableDevice = DeviceGlassCapabilities(
            sdkInt = 37,
            isLowRamDevice = false,
            totalRamBytes = 4_100_000_000L,
            cpuCores = 4
        )
        assertEquals(GlassFallbackTier.NONE, capableDevice.fallbackTier)
        assertFalse(capableDevice.isWeakOrLegacyDevice)
        assertTrue(capableDevice.supportsAgsl)
        assertTrue(capableDevice.supportsRenderEffectBlur)
    }

    @Test
    fun resolveEffectiveLiquidGlassConfigPreservesStoredPrefsAndAppliesTierFallback() {
        val storedDefault = LiquidGlassConfig.Default
        val navDefault = LiquidGlassNavBarConfig.Default

        val capable = DeviceGlassCapabilities(
            sdkInt = 37,
            isLowRamDevice = false,
            totalRamBytes = 4_100_000_000L,
            cpuCores = 4
        )
        val capableEffective = resolveEffectiveLiquidGlassConfig(storedDefault, navDefault, capable)
        assertEquals(EffectiveLiquidGlassConfig.Default, capableEffective)
        assertFalse(capableEffective.isFallbackActive)
        assertNull(capableEffective.fallbackReason)
        assertTrue(capableEffective.needsNavBarScreenBackdrop)
        assertTrue(capableEffective.needsButtonsLiveBackdrop)
        assertTrue(capableEffective.needsPopupsLiveBackdrop)
        assertTrue(capableEffective.cardsAndToolbarsBlurEnabled)
        assertTrue(capableEffective.needsScreenHazeSource)

        // FROSTED_ONLY device with autoPerformanceFallback = true
        val frostedDevice = DeviceGlassCapabilities(
            sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
            isLowRamDevice = false,
            totalRamBytes = 2_800_000_000L,
            cpuCores = 2
        )
        val mixedStored = storedDefault.copy(
            popupsAndMenusStyle = GlassSurfaceStyle.SOLID,
            autoPerformanceFallback = true
        )
        val frostedEffective = resolveEffectiveLiquidGlassConfig(mixedStored, navDefault, frostedDevice)
        assertTrue(frostedEffective.isFallbackActive)
        assertFalse(frostedEffective.fallbackReason.isNullOrBlank())
        assertEquals(mixedStored, frostedEffective.storedConfig)
        assertEquals(GlassSurfaceStyle.FROSTED, frostedEffective.buttonsAndPillsStyle)
        assertEquals(GlassSurfaceStyle.SOLID, frostedEffective.popupsAndMenusStyle)
        assertEquals(GlassSurfaceStyle.FROSTED, frostedEffective.controlsStyle)
        assertEquals(GlassSurfaceStyle.FROSTED, frostedEffective.cardsAndToolbarsStyle)
        assertEquals(NavBarGlassStyle.FROSTED, frostedEffective.navBarConfig.styleMode)
        assertFalse(frostedEffective.navBarConfig.chromaticAberration)
        assertFalse(frostedEffective.navBarConfig.depthEffect)
        assertFalse(frostedEffective.navBarConfig.glassGlow)
        assertTrue(frostedEffective.interactiveDragEnabled)
        assertTrue(frostedEffective.metaballContactEnabled)

        // SOLID_ONLY device with autoPerformanceFallback = true
        val solidDevice = DeviceGlassCapabilities(
            sdkInt = Build.VERSION_CODES.Q,
            isLowRamDevice = true,
            totalRamBytes = 1_800_000_000L,
            cpuCores = 4
        )
        val solidEffective = resolveEffectiveLiquidGlassConfig(storedDefault, navDefault, solidDevice)
        assertTrue(solidEffective.isFallbackActive)
        assertEquals(storedDefault, solidEffective.storedConfig)
        assertEquals(GlassSurfaceStyle.SOLID, solidEffective.buttonsAndPillsStyle)
        assertEquals(GlassSurfaceStyle.SOLID, solidEffective.popupsAndMenusStyle)
        assertEquals(GlassSurfaceStyle.SOLID, solidEffective.controlsStyle)
        assertEquals(GlassSurfaceStyle.SOLID, solidEffective.cardsAndToolbarsStyle)
        assertEquals(NavBarGlassStyle.SOLID, solidEffective.navBarConfig.styleMode)
        assertFalse(solidEffective.navBarConfig.chromaticAberration)
        assertFalse(solidEffective.navBarConfig.depthEffect)
        assertFalse(solidEffective.navBarConfig.glassGlow)
        assertFalse(solidEffective.navBarConfig.liquidSelection)
        assertFalse(solidEffective.needsNavBarScreenBackdrop)
        assertFalse(solidEffective.needsButtonsLiveBackdrop)
        assertFalse(solidEffective.needsPopupsLiveBackdrop)
        assertFalse(solidEffective.cardsAndToolbarsBlurEnabled)
        assertFalse(solidEffective.needsScreenHazeSource)

        // Disabling autoPerformanceFallback restores stored defaults cleanly without mutating them
        val overrideStored = storedDefault.copy(autoPerformanceFallback = false)
        val overriddenOnSolid = resolveEffectiveLiquidGlassConfig(overrideStored, navDefault, solidDevice)
        assertFalse(overriddenOnSolid.isFallbackActive)
        assertNull(overriddenOnSolid.fallbackReason)
        assertEquals(GlassSurfaceStyle.LIQUID_GLASS, overriddenOnSolid.buttonsAndPillsStyle)
        assertEquals(GlassSurfaceStyle.LIQUID_GLASS, overriddenOnSolid.popupsAndMenusStyle)
        assertEquals(GlassSurfaceStyle.LIQUID_GLASS, overriddenOnSolid.controlsStyle)
        assertEquals(GlassSurfaceStyle.LIQUID_GLASS, overriddenOnSolid.cardsAndToolbarsStyle)
        assertEquals(navDefault, overriddenOnSolid.navBarConfig)
    }

    @Test
    fun appSettingsStateLiquidGlassSummaryMatchesPresetsAndCustomMixes() {
        val liquidState = AppSettingsState()
        assertEquals("Liquid Glass", liquidState.liquidGlassSummary)

        val frostedState = AppSettingsState(
            navBarConfig = LiquidGlassNavBarConfig.Default.copy(styleMode = NavBarGlassStyle.FROSTED),
            liquidGlassConfig = LiquidGlassConfig(
                buttonsAndPillsStyle = GlassSurfaceStyle.FROSTED,
                popupsAndMenusStyle = GlassSurfaceStyle.FROSTED,
                controlsStyle = GlassSurfaceStyle.FROSTED,
                cardsAndToolbarsStyle = GlassSurfaceStyle.FROSTED
            )
        )
        assertEquals("Frosted", frostedState.liquidGlassSummary)

        val solidState = AppSettingsState(
            navBarConfig = LiquidGlassNavBarConfig.Default.copy(styleMode = NavBarGlassStyle.SOLID),
            liquidGlassConfig = LiquidGlassConfig(
                buttonsAndPillsStyle = GlassSurfaceStyle.SOLID,
                popupsAndMenusStyle = GlassSurfaceStyle.SOLID,
                controlsStyle = GlassSurfaceStyle.SOLID,
                cardsAndToolbarsStyle = GlassSurfaceStyle.SOLID
            )
        )
        assertEquals("Solid", solidState.liquidGlassSummary)

        val navMismatch = liquidState.copy(
            navBarConfig = LiquidGlassNavBarConfig.Default.copy(styleMode = NavBarGlassStyle.CLEAR)
        )
        assertEquals("Custom", navMismatch.liquidGlassSummary)

        val surfaceMismatch = liquidState.copy(
            liquidGlassConfig = liquidState.liquidGlassConfig.copy(
                cardsAndToolbarsStyle = GlassSurfaceStyle.SOLID
            )
        )
        assertEquals("Custom", surfaceMismatch.liquidGlassSummary)
    }

    @Test
    fun liquidGlassConfigPersistsAndResetsCleanlyThroughPreferences() {
        val prefs = InMemoryPrefs()
        SettingsRepository.resetForTesting()
        try {
            SettingsRepository.hydrateFromPreferences(prefs)
            assertEquals(LiquidGlassConfig.Default, SettingsRepository.liquidGlassFlow.value)

            SettingsRepository.applyGlassPresetInPrefs(prefs, GlassSurfaceStyle.FROSTED)
            assertEquals("Frosted", SettingsRepository.settings.value.liquidGlassSummary)
            assertEquals(NavBarGlassStyle.FROSTED, SettingsRepository.glassNavBarFlow.value.styleMode)

            SettingsRepository.updateLiquidGlassConfigInPrefs(prefs) {
                it.copy(
                    buttonsAndPillsStyle = GlassSurfaceStyle.SOLID,
                    interactiveDragEnabled = false,
                    metaballContactEnabled = false,
                    autoPerformanceFallback = false
                )
            }
            assertEquals("Custom", SettingsRepository.settings.value.liquidGlassSummary)

            // Cold launch simulation
            SettingsRepository.resetForTesting()
            SettingsRepository.hydrateFromPreferences(prefs)
            val rehydrated = SettingsRepository.liquidGlassFlow.value
            assertEquals(GlassSurfaceStyle.SOLID, rehydrated.buttonsAndPillsStyle)
            assertEquals(GlassSurfaceStyle.FROSTED, rehydrated.popupsAndMenusStyle)
            assertFalse(rehydrated.interactiveDragEnabled)
            assertFalse(rehydrated.metaballContactEnabled)
            assertFalse(rehydrated.autoPerformanceFallback)
            assertEquals(NavBarGlassStyle.FROSTED, SettingsRepository.glassNavBarFlow.value.styleMode)

            // Reset all glass defaults
            SettingsRepository.resetAllGlassDefaultsInPrefs(prefs)
            assertEquals(LiquidGlassConfig.Default, SettingsRepository.liquidGlassFlow.value)
            assertEquals(LiquidGlassNavBarConfig.Default, SettingsRepository.glassNavBarFlow.value)
            assertEquals("Liquid Glass", SettingsRepository.settings.value.liquidGlassSummary)
        } finally {
            SettingsRepository.resetForTesting()
        }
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
