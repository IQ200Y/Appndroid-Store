package com.ios27.appstore

import com.ios27.appstore.data.repository.AppDetailRepository
import com.ios27.appstore.ui.screens.AppCompatibilityState
import com.ios27.appstore.ui.screens.AppDetailUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthenticAppMetadataTest {

    @Test
    fun compatibilityEvaluator_archiveWithUnknownAbis_staysUnknownAndNeverClaimsWorks() {
        val result = AppDetailRepository.evaluateCompatibility(
            minAndroidVersionRaw = "4.1",
            minSdkVersion = 16,
            supportedAbis = emptyList(),
            isPlayAvailable = null,
            playRestrictionLabel = null,
            deviceSdk = 35,
            deviceAbis = listOf("arm64-v8a")
        )
        assertEquals(AppCompatibilityState.UNKNOWN, result.state)
        assertEquals("4.1", result.minAndroidVersion)
        assertEquals(16, result.minSdkVersion)
        assertTrue(result.supportedAbis.isEmpty())
    }

    @Test
    fun compatibilityEvaluator_disjointAbis_isIncompatible() {
        val result = AppDetailRepository.evaluateCompatibility(
            minAndroidVersionRaw = "5.0",
            minSdkVersion = 21,
            supportedAbis = listOf("armeabi-v7a", "x86"),
            isPlayAvailable = null,
            playRestrictionLabel = null,
            deviceSdk = 35,
            deviceAbis = listOf("arm64-v8a")
        )
        assertEquals(AppCompatibilityState.INCOMPATIBLE, result.state)
        assertEquals(listOf("armeabi-v7a", "x86"), result.supportedAbis)
    }

    @Test
    fun compatibilityEvaluator_higherMinSdk_isIncompatible() {
        val result = AppDetailRepository.evaluateCompatibility(
            minAndroidVersionRaw = null,
            minSdkVersion = 36,
            supportedAbis = listOf("arm64-v8a"),
            isPlayAvailable = true,
            playRestrictionLabel = null,
            deviceSdk = 35,
            deviceAbis = listOf("arm64-v8a")
        )
        assertEquals(AppCompatibilityState.INCOMPATIBLE, result.state)
        assertEquals("16", result.minAndroidVersion)
    }

    @Test
    fun compatibilityEvaluator_noMetadataAndUnknownPlayRestriction_isUnknownEmpty() {
        val result = AppDetailRepository.evaluateCompatibility(
            minAndroidVersionRaw = null,
            minSdkVersion = null,
            supportedAbis = emptyList(),
            isPlayAvailable = null,
            playRestrictionLabel = null,
            deviceSdk = 35,
            deviceAbis = listOf("arm64-v8a")
        )
        assertEquals(AppCompatibilityState.UNKNOWN, result.state)
        assertEquals("", result.minAndroidVersion)
        assertNull(result.minSdkVersion)
        assertTrue(result.supportedAbis.isEmpty())
    }

    @Test
    fun metadataSanitization_neverProducesSyntheticFallbacks() {
        // Blank age rating stays blank (never "4+")
        assertEquals("", AppDetailRepository.formatAgeRating(""))
        assertEquals("", AppDetailRepository.formatAgeRating(null))

        // Blank languages stay blank (never "EN" / "English")
        val lang = AppDetailRepository.resolveLanguageBreakdown("")
        assertEquals("", lang.primaryCode)
        assertEquals("", lang.summary)
        assertEquals("", lang.expanded)

        // Zero size stays blank (never "Varies with device")
        val size = AppDetailRepository.formatSizeBreakdown(0L)
        assertEquals("", size.formatted)
        assertEquals("", size.numberOnly)
        assertEquals("", size.unitOnly)

        // Placeholder developer names become blank
        assertEquals("", AppDetailRepository.sanitizeDeveloperName("Unknown"))
        assertEquals("", AppDetailRepository.sanitizeDeveloperName("غير معروف"))
        assertEquals("", AppDetailRepository.sanitizeDeveloperName("   "))
        assertEquals("Big Duck Games", AppDetailRepository.sanitizeDeveloperName("Big Duck Games"))

        // Default AppDetailUiState contains zero fake values
        val emptyState = AppDetailUiState()
        assertEquals("", emptyState.ageRating)
        assertEquals("", emptyState.primaryLanguageCode)
        assertEquals("", emptyState.languagesSummary)
        assertEquals("", emptyState.sizeFormatted)
        assertEquals("", emptyState.minAndroidVersion)
        assertNull(emptyState.offersIap)
        assertEquals(AppCompatibilityState.UNKNOWN, emptyState.compatibilityState)

        // mapDataSafetyToPrivacySections with null report returns empty list (no fake card)
        assertTrue(AppDetailRepository.mapDataSafetyToPrivacySections(null, emptyList()).isEmpty())
    }
}
