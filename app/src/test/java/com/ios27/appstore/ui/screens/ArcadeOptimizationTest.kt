package com.ios27.appstore.ui.screens

import com.ios27.appstore.ui.components.stackBlurPixels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArcadeOptimizationTest {

    @Test
    fun stackBlurPixels_preservesSolidColorAndSmoothsStep() {
        val w = 16
        val h = 16
        val solidColor = 0xFF336699.toInt()
        val solid = IntArray(w * h) { solidColor }
        stackBlurPixels(solid, w, h, radius = 4)
        for (px in solid) {
            assertEquals("Solid field must stay exact color with clamped edges", solidColor, px)
        }

        // Sharp black/white vertical split should smoothly blend across midpoint
        val split = IntArray(w * h) { idx ->
            val x = idx % w
            if (x < w / 2) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        }
        stackBlurPixels(split, w, h, radius = 3)
        val leftMid = (split[8 * w + (w / 2 - 1)] ushr 16) and 0xFF
        val rightMid = (split[8 * w + (w / 2)] ushr 16) and 0xFF
        assertTrue("Left midpoint should brighten from 0 ($leftMid)", leftMid in 30..200)
        assertTrue("Right midpoint should soften below 255 ($rightMid)", rightMid in 55..225)
    }

    @Test
    fun stackBlurPixels_handlesTinyInputsAndZeroRadiusSafely() {
        val single = intArrayOf(0xFF123456.toInt())
        stackBlurPixels(single, 1, 1, radius = 5)
        assertEquals(0xFF123456.toInt(), single[0])

        val pair = intArrayOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt())
        stackBlurPixels(pair, 2, 1, radius = 0)
        assertEquals(0xFF000000.toInt(), pair[0])
        assertEquals(0xFFFFFFFF.toInt(), pair[1])
    }
}
