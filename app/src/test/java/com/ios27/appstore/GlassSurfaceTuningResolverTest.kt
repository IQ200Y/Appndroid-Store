package com.ios27.appstore

import android.content.SharedPreferences
import com.ios27.appstore.data.settings.AppSettingsState
import com.ios27.appstore.data.settings.DeviceGlassCapabilities
import com.ios27.appstore.data.settings.GlassFallbackTier
import com.ios27.appstore.data.settings.GlassSurfaceOpticalTuning
import com.ios27.appstore.data.settings.GlassSurfaceSection
import com.ios27.appstore.data.settings.GlassSurfaceStyle
import com.ios27.appstore.data.settings.LiquidGlassConfig
import com.ios27.appstore.data.settings.LiquidGlassNavBarConfig
import com.ios27.appstore.data.settings.PerformanceMode
import com.ios27.appstore.data.settings.SettingsRepository
import com.ios27.appstore.data.settings.StoreBackupManager
import com.ios27.appstore.data.settings.resolveEffectiveLiquidGlassConfig
import com.ios27.appstore.ui.components.GlassSurfaceRole
import com.ios27.appstore.ui.components.resolveRoleSurfaceTuning
import com.ios27.appstore.ui.components.resolveSurfaceTuning
import com.ios27.appstore.ui.components.resolveSyncedSurfaceTuning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassSurfaceTuningResolverTest {

    private class FakeSharedPreferences : SharedPreferences {
        private val map = LinkedHashMap<String, Any?>()

        override fun getAll(): MutableMap<String, *> = LinkedHashMap(map)
        override fun getString(key: String?, defValue: String?): String? = map[key] as? String ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            (map[key] as? Set<String>)?.toMutableSet() ?: defValues
        override fun getInt(key: String?, defValue: Int): Int = map[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = map[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = map[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = map[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = map.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = LinkedHashMap<String, Any?>()
            private val removals = HashSet<String>()
            private var clearAll = false

            override fun putString(key: String?, value: String?) = apply { if (key != null) pending[key] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = apply { if (key != null) pending[key] = values?.toSet() }
            override fun putInt(key: String?, value: Int) = apply { if (key != null) pending[key] = value }
            override fun putLong(key: String?, value: Long) = apply { if (key != null) pending[key] = value }
            override fun putFloat(key: String?, value: Float) = apply { if (key != null) pending[key] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) pending[key] = value }
            override fun remove(key: String?) = apply { if (key != null) removals.add(key) }
            override fun clear() = apply { clearAll = true }
            override fun commit(): Boolean {
                apply()
                return true
            }
            override fun apply() {
                if (clearAll) map.clear()
                removals.forEach { map.remove(it) }
                map.putAll(pending)
            }
        }
    }

    @Test
    fun settingsRepository_defaultFalse_persistsToggle_preservesAcrossPresets_resetsOnReset() {
        SettingsRepository.resetForTesting()
        val prefs = FakeSharedPreferences()
        SettingsRepository.hydrateFromPreferences(prefs)
        assertFalse(SettingsRepository.settings.value.liquidGlassConfig.applyBarTuningToAll)

        SettingsRepository.setApplyBarTuningToAllInPrefs(prefs, true)
        SettingsRepository.hydrateFromPreferences(prefs)
        assertTrue(SettingsRepository.settings.value.liquidGlassConfig.applyBarTuningToAll)

        // Switching Quick Style Presets MUST NOT disable applyBarTuningToAll
        SettingsRepository.applyGlassPresetInPrefs(prefs, GlassSurfaceStyle.FROSTED)
        SettingsRepository.hydrateFromPreferences(prefs)
        assertTrue(SettingsRepository.settings.value.liquidGlassConfig.applyBarTuningToAll)

        SettingsRepository.applyGlassPresetInPrefs(prefs, GlassSurfaceStyle.SOLID)
        SettingsRepository.hydrateFromPreferences(prefs)
        assertTrue(SettingsRepository.settings.value.liquidGlassConfig.applyBarTuningToAll)

        // Reset All Glass Defaults MUST reset applyBarTuningToAll back to false
        SettingsRepository.resetAllGlassDefaultsInPrefs(prefs)
        SettingsRepository.hydrateFromPreferences(prefs)
        assertFalse(SettingsRepository.settings.value.liquidGlassConfig.applyBarTuningToAll)
    }

    @Test
    fun backupRoundTrip_preservesApplyBarTuningToAll_andLegacyDefaultsFalse() {
        val encodedTrue = StoreBackupManager.encodeApplyBarTuningPreference(
            AppSettingsState(liquidGlassConfig = LiquidGlassConfig(applyBarTuningToAll = true))
        )
        assertTrue(StoreBackupManager.decodeApplyBarTuningPreference(encodedTrue))

        val encodedFalse = StoreBackupManager.encodeApplyBarTuningPreference(
            AppSettingsState(liquidGlassConfig = LiquidGlassConfig(applyBarTuningToAll = false))
        )
        assertFalse(StoreBackupManager.decodeApplyBarTuningPreference(encodedFalse))

        // Legacy backup without key falls back to false
        assertFalse(StoreBackupManager.decodeApplyBarTuningPreference(emptyMap()))
    }

    @Test
    fun effectiveSyncedBarTuning_isNullWhenMasterToggleOff() {
        val bar = LiquidGlassNavBarConfig(blurRadiusDp = 12f, tintOpacity = 0.25f)
        val offConfig = LiquidGlassConfig(
            advancedCustomizationEnabled = true,
            applyBarTuningToAll = false,
            syncedBarTuning = bar
        )
        assertNull(offConfig.effectiveSyncedBarTuning)

        val onConfig = LiquidGlassConfig(
            advancedCustomizationEnabled = true,
            applyBarTuningToAll = true,
            syncedBarTuning = bar
        )
        assertEquals(bar, onConfig.effectiveSyncedBarTuning)
    }

    @Test
    fun buttonOrPill_exactNavBarParity_andSafeLensClamp() {
        val bar = LiquidGlassNavBarConfig(
            blurRadiusDp = 14f,
            refractionHeightDp = 40f,
            refractionAmountDp = 50f,
            tintOpacity = 0.20f,
            vibrancy = true,
            depthEffect = true,
            chromaticAberration = false,
            edgeHighlight = true,
            glassGlow = false,
            shadowEnabled = true
        )
        val resolved = resolveSyncedSurfaceTuning(bar, GlassSurfaceStyle.LIQUID_GLASS, GlassSurfaceRole.BUTTON_OR_PILL, isDark = true)
        assertEquals(14f, resolved.blurRadiusDp, 0.001f)
        assertEquals(40f, resolved.refractionHeightDp, 0.001f)
        assertEquals(50f, resolved.refractionAmountDp, 0.001f)
        assertEquals(0.20f * 0.92f, resolved.surfaceColor.alpha, 0.001f)
        assertFalse(resolved.chromaticAberration)
        assertFalse(resolved.glassGlow)
        assertEquals(0f, resolved.agslCaScale, 0.001f)
        assertEquals(0f, resolved.agslSheenScale, 0.001f)

        // 40dp button at density 3 -> 120px minDim: maxH = 36px (0.30), maxA = 50.4px (0.42)
        val (safeH, safeA) = resolved.clampLensForSize(minDimensionPx = 120f, density = 3f)
        assertEquals(36f, safeH, 0.01f)
        assertEquals(50.4f, safeA, 0.01f)
    }

    @Test
    fun popupMenu_enforcesReadabilityTintFloorWhenBarTintIsZero() {
        val clearBar = LiquidGlassNavBarConfig(blurRadiusDp = 8f, tintOpacity = 0f)
        val darkPopup = resolveSyncedSurfaceTuning(clearBar, GlassSurfaceStyle.LIQUID_GLASS, GlassSurfaceRole.POPUP_MENU, isDark = true)
        val lightPopup = resolveSyncedSurfaceTuning(clearBar, GlassSurfaceStyle.LIQUID_GLASS, GlassSurfaceRole.POPUP_MENU, isDark = false)

        assertTrue("Dark popup must stay readable at 0% bar tint", darkPopup.surfaceColor.alpha >= 0.27f)
        assertTrue("Light popup must stay readable at 0% bar tint", lightPopup.surfaceColor.alpha >= 0.39f)
    }

    @Test
    fun controlSwitch_usesTighterCompactLensClamp() {
        val bar = LiquidGlassNavBarConfig(refractionHeightDp = 40f, refractionAmountDp = 60f)
        val resolved = resolveSyncedSurfaceTuning(bar, GlassSurfaceStyle.LIQUID_GLASS, GlassSurfaceRole.CONTROL_SWITCH, isDark = false)
        // 30dp control at density 2 -> 60px: maxH = 0.26 * 60 = 15.6px, maxA = 0.36 * 60 = 21.6px
        val (safeH, safeA) = resolved.clampLensForSize(minDimensionPx = 60f, density = 2f)
        assertEquals(15.6f, safeH, 0.01f)
        assertEquals(21.6f, safeA, 0.01f)
    }

    @Test
    fun cardOrToolbar_strictlyZeroLensAndClampedBlur() {
        val bar = LiquidGlassNavBarConfig(
            blurRadiusDp = 32f,
            refractionHeightDp = 24f,
            refractionAmountDp = 40f,
            depthEffect = true,
            chromaticAberration = true
        )
        val resolved = resolveSyncedSurfaceTuning(bar, GlassSurfaceStyle.LIQUID_GLASS, GlassSurfaceRole.CARD_OR_TOOLBAR, isDark = true)
        assertEquals(28f, resolved.blurRadiusDp, 0.001f)
        assertEquals(0f, resolved.refractionHeightDp, 0.001f)
        assertEquals(0f, resolved.refractionAmountDp, 0.001f)
        assertFalse(resolved.depthEffect)
        assertFalse(resolved.chromaticAberration)
        assertEquals(0f to 0f, resolved.clampLensForSize(200f, 3f))
    }

    @Test
    fun frostedAndSolidSections_respectStyleInvariants() {
        val bar = LiquidGlassNavBarConfig(
            blurRadiusDp = 6f,
            refractionHeightDp = 20f,
            refractionAmountDp = 32f,
            tintOpacity = 0.10f
        )
        val frosted = resolveSyncedSurfaceTuning(bar, GlassSurfaceStyle.FROSTED, GlassSurfaceRole.BUTTON_OR_PILL, isDark = false)
        assertEquals(16f, frosted.blurRadiusDp, 0.001f)
        assertEquals(0f, frosted.refractionHeightDp, 0.001f)
        assertEquals(0f, frosted.refractionAmountDp, 0.001f)
        assertTrue(frosted.surfaceColor.alpha >= 0.39f)

        val solid = resolveSyncedSurfaceTuning(bar, GlassSurfaceStyle.SOLID, GlassSurfaceRole.BUTTON_OR_PILL, isDark = true)
        assertEquals(0f, solid.blurRadiusDp, 0.001f)
        assertEquals(0f, solid.refractionHeightDp, 0.001f)
        assertEquals(0f, solid.refractionAmountDp, 0.001f)
        assertFalse(solid.vibrancy)
        assertFalse(solid.glassGlow)
    }

    @Test
    fun settingsRepository_customSurfaceTunings_persistClampPreserveAcrossPresetsAndResetToNull() {
        SettingsRepository.resetForTesting()
        val prefs = FakeSharedPreferences()
        SettingsRepository.hydrateFromPreferences(prefs)
        assertNull(SettingsRepository.settings.value.liquidGlassConfig.customButtonsTuning)

        val unclamped = GlassSurfaceOpticalTuning(
            blurRadiusDp = 99f,
            refractionHeightDp = 120f,
            refractionAmountDp = -5f,
            tintOpacity = 2.5f,
            glassGlow = false,
            edgeHighlight = false,
            chromaticAberration = false,
            depthEffect = true,
            vibrancy = false,
            shadowEnabled = true
        )
        SettingsRepository.setCustomSurfaceTuningInPrefs(prefs, GlassSurfaceSection.BUTTONS, unclamped)
        SettingsRepository.hydrateFromPreferences(prefs)
        val restored = SettingsRepository.settings.value.liquidGlassConfig.customButtonsTuning!!
        assertEquals(32f, restored.blurRadiusDp, 0.001f)
        assertEquals(48f, restored.refractionHeightDp, 0.001f)
        assertEquals(0f, restored.refractionAmountDp, 0.001f)
        assertEquals(1f, restored.tintOpacity, 0.001f)
        assertFalse(restored.glassGlow)
        assertFalse(restored.edgeHighlight)
        assertFalse(restored.chromaticAberration)
        assertFalse(restored.vibrancy)

        // Quick Style Presets MUST preserve custom per-section overrides
        SettingsRepository.applyGlassPresetInPrefs(prefs, GlassSurfaceStyle.FROSTED)
        SettingsRepository.hydrateFromPreferences(prefs)
        assertEquals(restored, SettingsRepository.settings.value.liquidGlassConfig.customButtonsTuning)

        // Reset All Glass Defaults MUST clear all 4 custom overrides back to null
        SettingsRepository.resetAllGlassDefaultsInPrefs(prefs)
        SettingsRepository.hydrateFromPreferences(prefs)
        val afterReset = SettingsRepository.settings.value.liquidGlassConfig
        assertNull(afterReset.customButtonsTuning)
        assertNull(afterReset.customPopupsTuning)
        assertNull(afterReset.customControlsTuning)
        assertNull(afterReset.customCardsTuning)
    }

    @Test
    fun backupRoundTrip_preservesCustomSurfaceTunings_andLegacyDefaultsNull() {
        val customBtn = GlassSurfaceOpticalTuning(blurRadiusDp = 11f, tintOpacity = 0.42f, glassGlow = false)
        val customCard = GlassSurfaceOpticalTuning(blurRadiusDp = 22f, tintOpacity = 0.55f, edgeHighlight = false)
        val settings = AppSettingsState(
            liquidGlassConfig = LiquidGlassConfig(
                customButtonsTuning = customBtn,
                customCardsTuning = customCard
            )
        )
        val encoded = StoreBackupManager.encodeCustomSurfaceTunings(settings)
        val decoded = StoreBackupManager.decodeCustomSurfaceTunings(encoded)
        assertEquals(customBtn, decoded.buttons)
        assertNull(decoded.popups)
        assertNull(decoded.controls)
        assertEquals(customCard, decoded.cards)

        val legacy = StoreBackupManager.decodeCustomSurfaceTunings(emptyMap())
        assertNull(legacy.buttons)
        assertNull(legacy.popups)
        assertNull(legacy.controls)
        assertNull(legacy.cards)
    }

    @Test
    fun customOverride_takesPriorityOverSyncedForThatSectionOnly_andClearingRestoresInheritance() {
        val bar = LiquidGlassNavBarConfig(blurRadiusDp = 10f, tintOpacity = 0.25f)
        val customButtons = GlassSurfaceOpticalTuning(blurRadiusDp = 24f, tintOpacity = 0.60f)

        val config = LiquidGlassConfig(
            advancedCustomizationEnabled = true,
            applyBarTuningToAll = true,
            syncedBarTuning = bar,
            customButtonsTuning = customButtons
        )
        val btnResolved = resolveRoleSurfaceTuning(config, GlassSurfaceStyle.LIQUID_GLASS, GlassSurfaceRole.BUTTON_OR_PILL, isDark = true)!!
        val popupResolved = resolveRoleSurfaceTuning(config, GlassSurfaceStyle.LIQUID_GLASS, GlassSurfaceRole.POPUP_MENU, isDark = true)!!
        assertEquals(24f, btnResolved.blurRadiusDp, 0.001f)
        assertEquals(10f, popupResolved.blurRadiusDp, 0.001f)

        // Clearing customButtonsTuning while applyBarTuningToAll == true falls back to Synced
        val resynced = config.withCustomTuning(GlassSurfaceSection.BUTTONS, null)
        val resyncedBtn = resolveRoleSurfaceTuning(resynced, GlassSurfaceStyle.LIQUID_GLASS, GlassSurfaceRole.BUTTON_OR_PILL, isDark = true)!!
        assertEquals(10f, resyncedBtn.blurRadiusDp, 0.001f)

        // Clearing customButtonsTuning while applyBarTuningToAll == false returns null (Default)
        val defaulted = resynced.copy(applyBarTuningToAll = false)
        assertNull(resolveRoleSurfaceTuning(defaulted, GlassSurfaceStyle.LIQUID_GLASS, GlassSurfaceRole.BUTTON_OR_PILL, isDark = true))
    }

    @Test
    fun customCardTuning_strictlyZeroLens_andBalancedPerformanceModeClampsCustomTuning() {
        val aggressiveCard = GlassSurfaceOpticalTuning(
            blurRadiusDp = 32f,
            refractionHeightDp = 40f,
            refractionAmountDp = 60f,
            depthEffect = true,
            chromaticAberration = true
        )
        val resolvedCard = resolveSurfaceTuning(aggressiveCard, GlassSurfaceStyle.LIQUID_GLASS, GlassSurfaceRole.CARD_OR_TOOLBAR, isDark = true)
        assertEquals(28f, resolvedCard.blurRadiusDp, 0.001f)
        assertEquals(0f, resolvedCard.refractionHeightDp, 0.001f)
        assertEquals(0f, resolvedCard.refractionAmountDp, 0.001f)
        assertFalse(resolvedCard.depthEffect)
        assertFalse(resolvedCard.chromaticAberration)

        val caps = DeviceGlassCapabilities(
            sdkInt = 35,
            isLowRamDevice = false,
            totalRamBytes = 8L * 1024L * 1024L * 1024L,
            cpuCores = 8,
            fallbackTier = GlassFallbackTier.NONE,
            reasonLabel = "Full"
        )
        val stored = LiquidGlassConfig(customButtonsTuning = aggressiveCard)
        val balanced = resolveEffectiveLiquidGlassConfig(
            stored = stored,
            navBar = LiquidGlassNavBarConfig.Default,
            capabilities = caps,
            performanceMode = PerformanceMode.BALANCED
        )
        assertEquals(18f, balanced.customButtonsTuning!!.blurRadiusDp, 0.001f)
        assertEquals(24f, balanced.customButtonsTuning!!.refractionHeightDp, 0.001f)
        assertEquals(32f, balanced.customButtonsTuning!!.refractionAmountDp, 0.001f)

        val perf = resolveEffectiveLiquidGlassConfig(
            stored = stored,
            navBar = LiquidGlassNavBarConfig.Default,
            capabilities = caps,
            performanceMode = PerformanceMode.PERFORMANCE
        )
        assertEquals(0f, perf.customButtonsTuning!!.blurRadiusDp, 0.001f)
        assertEquals(0f, perf.customButtonsTuning!!.refractionHeightDp, 0.001f)
        assertEquals(0f, perf.customButtonsTuning!!.refractionAmountDp, 0.001f)
    }

    @Test
    fun advancedGlassCustomization_defaultsFalse_persists_preservedOnReset_andGatesRuntimeWithoutDataLoss() {
        SettingsRepository.resetForTesting()
        val prefs = FakeSharedPreferences()
        SettingsRepository.hydrateFromPreferences(prefs)
        assertFalse(SettingsRepository.settings.value.advancedGlassCustomization)
        assertFalse(SettingsRepository.settings.value.liquidGlassConfig.advancedCustomizationEnabled)

        SettingsRepository.setAdvancedGlassCustomizationInPrefs(prefs, true)
        SettingsRepository.setApplyBarTuningToAllInPrefs(prefs, true)
        val customBtn = GlassSurfaceOpticalTuning(blurRadiusDp = 21f, tintOpacity = 0.48f)
        SettingsRepository.setCustomSurfaceTuningInPrefs(prefs, GlassSurfaceSection.BUTTONS, customBtn)
        SettingsRepository.hydrateFromPreferences(prefs)
        assertTrue(SettingsRepository.settings.value.advancedGlassCustomization)
        assertTrue(SettingsRepository.settings.value.liquidGlassConfig.advancedCustomizationEnabled)

        // Turning Advanced Customization OFF suspends runtime overrides WITHOUT erasing saved prefs
        SettingsRepository.setAdvancedGlassCustomizationInPrefs(prefs, false)
        SettingsRepository.hydrateFromPreferences(prefs)
        val suspended = SettingsRepository.settings.value.liquidGlassConfig.copy(
            syncedBarTuning = LiquidGlassNavBarConfig(blurRadiusDp = 15f)
        )
        assertFalse(suspended.advancedCustomizationEnabled)
        assertTrue(suspended.applyBarTuningToAll)
        assertEquals(customBtn, suspended.customButtonsTuning)
        assertNull(suspended.effectiveSyncedBarTuning)
        assertNull(suspended.effectiveOpticalTuningFor(GlassSurfaceSection.BUTTONS))
        assertNull(suspended.effectiveOpticalTuningFor(GlassSurfaceSection.POPUPS))

        // Re-enabling immediately restores saved applyBarTuningToAll & customButtonsTuning
        SettingsRepository.setAdvancedGlassCustomizationInPrefs(prefs, true)
        SettingsRepository.hydrateFromPreferences(prefs)
        val restored = SettingsRepository.settings.value.liquidGlassConfig.copy(
            syncedBarTuning = LiquidGlassNavBarConfig(blurRadiusDp = 15f)
        )
        assertEquals(customBtn, restored.effectiveOpticalTuningFor(GlassSurfaceSection.BUTTONS))
        assertEquals(15f, restored.effectiveOpticalTuningFor(GlassSurfaceSection.POPUPS)!!.blurRadiusDp, 0.001f)

        // Reset All Glass Defaults preserves advancedGlassCustomization while resetting glass defaults
        SettingsRepository.resetAllGlassDefaultsInPrefs(prefs)
        SettingsRepository.hydrateFromPreferences(prefs)
        assertTrue(SettingsRepository.settings.value.advancedGlassCustomization)
        assertTrue(SettingsRepository.settings.value.liquidGlassConfig.advancedCustomizationEnabled)
        assertFalse(SettingsRepository.settings.value.liquidGlassConfig.applyBarTuningToAll)
        assertNull(SettingsRepository.settings.value.liquidGlassConfig.customButtonsTuning)
    }

    @Test
    fun backupRoundTrip_preservesAdvancedGlassCustomization_andLegacyDefaultsFalse() {
        val encodedTrue = StoreBackupManager.encodeAdvancedGlassCustomization(
            AppSettingsState(advancedGlassCustomization = true)
        )
        assertTrue(StoreBackupManager.decodeAdvancedGlassCustomization(encodedTrue))

        val encodedFalse = StoreBackupManager.encodeAdvancedGlassCustomization(
            AppSettingsState(advancedGlassCustomization = false)
        )
        assertFalse(StoreBackupManager.decodeAdvancedGlassCustomization(encodedFalse))

        assertFalse(StoreBackupManager.decodeAdvancedGlassCustomization(emptyMap()))
    }
}
