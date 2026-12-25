package com.ios27.appstore.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgressiveBlurScrollRevealTest {

    @Test
    fun revealAlphaForPixelsIsZeroAtTopMidwayAtHalfAndOneAtRamp() {
        val rampPx = 120f
        assertEquals(0f, ProgressiveBlurScrollMath.revealAlphaForPixels(0f, rampPx), 0.0001f)
        assertEquals(0f, ProgressiveBlurScrollMath.revealAlphaForPixels(-10f, rampPx), 0.0001f)
        assertEquals(0.5f, ProgressiveBlurScrollMath.revealAlphaForPixels(60f, rampPx), 0.0001f)
        assertEquals(1f, ProgressiveBlurScrollMath.revealAlphaForPixels(120f, rampPx), 0.0001f)
        assertEquals(1f, ProgressiveBlurScrollMath.revealAlphaForPixels(300f, rampPx), 0.0001f)
    }

    @Test
    fun revealAlphaForLazyScrollPreventsSnapAcrossShortTopItems() {
        val rampPx = 120f
        // Item 0 is a short 20px Spacer; item 1 is 40px
        val cachedHeights = intArrayOf(20, 40, 80, 100)

        // At rest (0, 0) -> strictly 0f
        assertEquals(
            0f,
            ProgressiveBlurScrollMath.revealAlphaForLazyScroll(0, 0, cachedHeights, rampPx),
            0.0001f
        )

        // Scrolling partway through short item 0 (offset = 10px) -> 10/120
        assertEquals(
            10f / 120f,
            ProgressiveBlurScrollMath.revealAlphaForLazyScroll(0, 10, cachedHeights, rampPx),
            0.0001f
        )

        // Immediately after item 0 scrolls off: index = 1, offset = 10px -> (20 + 10) / 120 = 0.25f (NO snap to 1f!)
        assertEquals(
            0.25f,
            ProgressiveBlurScrollMath.revealAlphaForLazyScroll(1, 10, cachedHeights, rampPx),
            0.0001f
        )

        // Across items 0 + 1 into item 2: index = 2, offset = 30px -> (20 + 40 + 30) / 120 = 0.75f
        assertEquals(
            0.75f,
            ProgressiveBlurScrollMath.revealAlphaForLazyScroll(2, 30, cachedHeights, rampPx),
            0.0001f
        )

        // Past ramp distance -> clamps cleanly to 1f
        assertEquals(
            1f,
            ProgressiveBlurScrollMath.revealAlphaForLazyScroll(2, 80, cachedHeights, rampPx),
            0.0001f
        )

        // Beyond tracked top items (>= 4) -> 1f
        assertEquals(
            1f,
            ProgressiveBlurScrollMath.revealAlphaForLazyScroll(4, 0, cachedHeights, rampPx),
            0.0001f
        )
    }

    @Test
    fun revealAlphaIsStrictlyMonotonicAcrossItemBoundary() {
        val rampPx = 120f
        val cachedHeights = intArrayOf(24, 36, 60, 100)
        val samples = listOf(
            ProgressiveBlurScrollMath.revealAlphaForLazyScroll(0, 0, cachedHeights, rampPx),
            ProgressiveBlurScrollMath.revealAlphaForLazyScroll(0, 12, cachedHeights, rampPx),
            ProgressiveBlurScrollMath.revealAlphaForLazyScroll(0, 23, cachedHeights, rampPx),
            ProgressiveBlurScrollMath.revealAlphaForLazyScroll(1, 0, cachedHeights, rampPx),
            ProgressiveBlurScrollMath.revealAlphaForLazyScroll(1, 18, cachedHeights, rampPx),
            ProgressiveBlurScrollMath.revealAlphaForLazyScroll(2, 0, cachedHeights, rampPx),
            ProgressiveBlurScrollMath.revealAlphaForLazyScroll(2, 60, cachedHeights, rampPx)
        )
        for (i in 1 until samples.size) {
            assertTrue(
                "Expected monotonic increase at step $i: ${samples[i - 1]} -> ${samples[i]}",
                samples[i] >= samples[i - 1]
            )
        }
        assertEquals(0f, samples.first(), 0.0001f)
        assertEquals(1f, samples.last(), 0.0001f)
    }
}
