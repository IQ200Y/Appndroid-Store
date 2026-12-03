package com.ios27.appstore.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class IosLiquidGlassSwitchTest {

    @Test
    fun restingMetricsMatchExactBoundsAndOpaqueWhitePill() {
        val rest = computeSwitchVisualMetrics(morphProgress = 0f, velNorm = 0f)

        assertEquals(58f, rest.trackWidthDp, 0.001f)
        assertEquals(25f, rest.trackHeightDp, 0.001f)
        assertEquals(34f, rest.thumbWidthDp, 0.001f)
        assertEquals(21f, rest.thumbHeightDp, 0.001f)
        assertEquals(0f, rest.verticalOverflowDp, 0.001f)
        assertEquals(1f, rest.solidWhiteAlpha, 0.001f)
        assertEquals(1f, rest.scaleX, 0.001f)
        assertEquals(1f, rest.scaleY, 0.001f)
        assertEquals(0f, rest.refractionHeightDp, 0.001f)
        assertEquals(0f, rest.refractionAmountDp, 0.001f)
        assertEquals(0f, rest.blurRadiusDp, 0.001f)
    }

    @Test
    fun morphedMetricsExpandWithFiveAndHalfDpOverflowAndCrystalOptics() {
        val morphed = computeSwitchVisualMetrics(morphProgress = 1f, velNorm = 0f)

        assertEquals(58f, morphed.trackWidthDp, 0.001f)
        assertEquals(25f, morphed.trackHeightDp, 0.001f)
        assertEquals(44f, morphed.thumbWidthDp, 0.001f)
        assertEquals(36f, morphed.thumbHeightDp, 0.001f)
        assertEquals(5.5f, morphed.verticalOverflowDp, 0.001f)
        assertEquals(0f, morphed.solidWhiteAlpha, 0.001f)
        assertEquals(9f, morphed.refractionHeightDp, 0.001f)
        assertEquals(16f, morphed.refractionAmountDp, 0.001f)
        assertEquals(0.6f, morphed.blurRadiusDp, 0.001f)
    }

    @Test
    fun midMorphInterpolatesThumbDimensionsOpticsAndRapidWhiteFadeOut() {
        val quarter = computeSwitchVisualMetrics(morphProgress = 0.25f, velNorm = 0f)
        assertEquals(0.5f, quarter.solidWhiteAlpha, 0.001f)

        val mid = computeSwitchVisualMetrics(morphProgress = 0.5f, velNorm = 0f)
        assertEquals(39f, mid.thumbWidthDp, 0.001f)
        assertEquals(28.5f, mid.thumbHeightDp, 0.001f)
        assertEquals(1.75f, mid.verticalOverflowDp, 0.001f)
        assertEquals(0f, mid.solidWhiteAlpha, 0.001f)
        assertEquals(4.5f, mid.refractionHeightDp, 0.001f)
        assertEquals(8f, mid.refractionAmountDp, 0.001f)
        assertEquals(0.3f, mid.blurRadiusDp, 0.001f)
    }

    @Test
    fun velocityStretchRespectsSymmetricCapsAndZeroMorphSuppression() {
        val posMax = computeSwitchVisualMetrics(morphProgress = 1f, velNorm = 4.5f)
        assertEquals(1.06f, posMax.scaleX, 0.001f)
        assertEquals(0.97f, posMax.scaleY, 0.001f)

        val negMax = computeSwitchVisualMetrics(morphProgress = 1f, velNorm = -4.5f)
        assertEquals(1.06f, negMax.scaleX, 0.001f)
        assertEquals(0.97f, negMax.scaleY, 0.001f)

        val atRest = computeSwitchVisualMetrics(morphProgress = 0f, velNorm = 1f)
        assertEquals(1f, atRest.scaleX, 0.001f)
        assertEquals(1f, atRest.scaleY, 0.001f)

        val clampedInputs = computeSwitchVisualMetrics(morphProgress = 2f, velNorm = Float.NaN)
        assertEquals(44f, clampedInputs.thumbWidthDp, 0.001f)
        assertEquals(36f, clampedInputs.thumbHeightDp, 0.001f)
        assertEquals(1f, clampedInputs.scaleX, 0.001f)
        assertEquals(1f, clampedInputs.scaleY, 0.001f)
    }

    @Test
    fun trackColorFractionClampsSafelyBetweenZeroAndOne() {
        assertEquals(0f, computeSwitchTrackColorFraction(-0.4f), 0.001f)
        assertEquals(0f, computeSwitchTrackColorFraction(0f), 0.001f)
        assertEquals(0.37f, computeSwitchTrackColorFraction(0.37f), 0.001f)
        assertEquals(1f, computeSwitchTrackColorFraction(1f), 0.001f)
        assertEquals(1f, computeSwitchTrackColorFraction(1.8f), 0.001f)
        assertEquals(0f, computeSwitchTrackColorFraction(Float.NaN), 0.001f)
    }
}
