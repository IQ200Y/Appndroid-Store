package com.ios27.appstore.ui.components

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IosLiquidGlassDropdownTest {

    @Test
    fun placesBelowAnchorByDefaultWhenSpaceIsSufficient() {
        val result = computeDropdownPlacement(
            anchorInHost = Rect(left = 100f, top = 200f, right = 300f, bottom = 260f),
            menuSize = IntSize(width = 400, height = 300),
            hostSize = IntSize(width = 1080, height = 2400),
            imeBottomPx = 0,
            safeTopPx = 80,
            gapPx = 12,
            marginPx = 24,
            horizontalAlignment = DropdownHorizontalAlignment.Start,
            preferAbove = false
        )

        assertFalse(result.placeAbove)
        assertEquals(IntOffset(100, 272), result.offset)
        assertEquals(0f, result.transformOrigin.pivotFractionY, 0.001f)
        assertEquals(0.25f, result.transformOrigin.pivotFractionX, 0.001f)
    }

    @Test
    fun flipsAboveAnchorNearBottomWhenAboveHasMoreSpace() {
        val result = computeDropdownPlacement(
            anchorInHost = Rect(left = 100f, top = 2100f, right = 300f, bottom = 2180f),
            menuSize = IntSize(width = 400, height = 360),
            hostSize = IntSize(width = 1080, height = 2400),
            imeBottomPx = 60,
            safeTopPx = 80,
            gapPx = 12,
            marginPx = 24,
            horizontalAlignment = DropdownHorizontalAlignment.Start,
            preferAbove = false
        )

        assertTrue(result.placeAbove)
        assertEquals(IntOffset(100, 2100 - 12 - 360), result.offset)
        assertEquals(1f, result.transformOrigin.pivotFractionY, 0.001f)
    }

    @Test
    fun flipsAboveAnchorWhenImeKeyboardOverlapsSpaceBelow() {
        val result = computeDropdownPlacement(
            anchorInHost = Rect(left = 600f, top = 1100f, right = 900f, bottom = 1160f),
            menuSize = IntSize(width = 480, height = 500),
            hostSize = IntSize(width = 1080, height = 2400),
            imeBottomPx = 980,
            safeTopPx = 80,
            gapPx = 12,
            marginPx = 24,
            horizontalAlignment = DropdownHorizontalAlignment.End,
            preferAbove = false
        )

        assertTrue(result.placeAbove)
        assertEquals(IntOffset(900 - 480, 1100 - 12 - 500), result.offset)
        assertEquals(1f, result.transformOrigin.pivotFractionY, 0.001f)
        // Anchor center = 750; menu left = 420, width = 480 -> (750 - 420) / 480 = 0.6875
        assertEquals((750f - 420f) / 480f, result.transformOrigin.pivotFractionX, 0.001f)
    }

    @Test
    fun clampsHorizontallyAtLeftAndRightViewportEdges() {
        val leftClamped = computeDropdownPlacement(
            anchorInHost = Rect(left = 4f, top = 200f, right = 44f, bottom = 240f),
            menuSize = IntSize(width = 300, height = 100),
            hostSize = IntSize(width = 1080, height = 2400),
            imeBottomPx = 0,
            safeTopPx = 80,
            gapPx = 8,
            marginPx = 24,
            horizontalAlignment = DropdownHorizontalAlignment.Center,
            preferAbove = false
        )
        assertEquals(24, leftClamped.offset.x)
        assertEquals(0f, leftClamped.transformOrigin.pivotFractionX, 0.001f)

        val rightClamped = computeDropdownPlacement(
            anchorInHost = Rect(left = 980f, top = 200f, right = 1070f, bottom = 240f),
            menuSize = IntSize(width = 300, height = 100),
            hostSize = IntSize(width = 1080, height = 2400),
            imeBottomPx = 0,
            safeTopPx = 80,
            gapPx = 8,
            marginPx = 24,
            horizontalAlignment = DropdownHorizontalAlignment.Start,
            preferAbove = false
        )
        assertEquals(1080 - 300 - 24, rightClamped.offset.x)
        assertEquals((1025f - 756f) / 300f, rightClamped.transformOrigin.pivotFractionX, 0.001f)
    }

    @Test
    fun preferAboveTooltipPlacesAboveByDefaultAndFlipsBelowNearTopSafeInset() {
        val aboveDefault = computeDropdownPlacement(
            anchorInHost = Rect(left = 400f, top = 600f, right = 460f, bottom = 660f),
            menuSize = IntSize(width = 240, height = 80),
            hostSize = IntSize(width = 1080, height = 2400),
            imeBottomPx = 0,
            safeTopPx = 100,
            gapPx = 12,
            marginPx = 24,
            horizontalAlignment = DropdownHorizontalAlignment.Center,
            preferAbove = true
        )
        assertTrue(aboveDefault.placeAbove)
        assertEquals(IntOffset(310, 600 - 12 - 80), aboveDefault.offset)
        assertEquals(TransformOrigin(0.5f, 1f), aboveDefault.transformOrigin)

        val flippedBelowAtTop = computeDropdownPlacement(
            anchorInHost = Rect(left = 400f, top = 110f, right = 460f, bottom = 160f),
            menuSize = IntSize(width = 240, height = 80),
            hostSize = IntSize(width = 1080, height = 2400),
            imeBottomPx = 0,
            safeTopPx = 100,
            gapPx = 12,
            marginPx = 24,
            horizontalAlignment = DropdownHorizontalAlignment.Center,
            preferAbove = true
        )
        assertFalse(flippedBelowAtTop.placeAbove)
        assertEquals(IntOffset(310, 160 + 12), flippedBelowAtTop.offset)
        assertEquals(TransformOrigin(0.5f, 0f), flippedBelowAtTop.transformOrigin)
    }
}
