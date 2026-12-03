package com.ios27.appstore.ui.components

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IosLiquidGlassMorphMenuTest {

    @Test
    fun computeMorphFrameInterpolatesBoundsAndCornerRadiusCleanly() {
        val anchor = Rect(left = 820f, top = 300f, right = 980f, bottom = 348f) // 160x48
        val target = Rect(left = 540f, top = 300f, right = 980f, bottom = 700f) // 440x400

        val atZero = computeMorphFrame(
            anchorInHost = anchor,
            targetRect = target,
            anchorCornerRadiusPx = 12f,
            targetCornerRadiusPx = 26f,
            progress = 0f,
            isClosing = false,
            horizontalAlignment = MorphMenuAlignment.End,
            placeAbove = false
        )
        assertEquals(anchor, atZero.rect)
        assertEquals(12f, atZero.cornerRadiusPx, 0.001f)
        assertEquals(0f, atZero.contentAlpha, 0.001f)
        assertEquals(0f, atZero.cardAlpha, 0.001f)
        assertEquals(0.90f, atZero.contentScale, 0.001f)

        val atMid = computeMorphFrame(
            anchorInHost = anchor,
            targetRect = target,
            anchorCornerRadiusPx = 12f,
            targetCornerRadiusPx = 26f,
            progress = 0.5f,
            isClosing = false,
            horizontalAlignment = MorphMenuAlignment.End,
            placeAbove = false
        )
        assertEquals(680f, atMid.rect.left, 0.001f)
        assertEquals(300f, atMid.rect.top, 0.001f)
        assertEquals(300f, atMid.rect.width, 0.001f)
        assertEquals(224f, atMid.rect.height, 0.001f)
        assertEquals(980f, atMid.rect.right, 0.001f)
        assertEquals(19f, atMid.cornerRadiusPx, 0.001f)
        assertEquals(1f, atMid.cardAlpha, 0.001f)
        assertEquals(0.95f, atMid.contentScale, 0.001f)

        val atOne = computeMorphFrame(
            anchorInHost = anchor,
            targetRect = target,
            anchorCornerRadiusPx = 12f,
            targetCornerRadiusPx = 26f,
            progress = 1f,
            isClosing = false,
            horizontalAlignment = MorphMenuAlignment.End,
            placeAbove = false
        )
        assertEquals(target, atOne.rect)
        assertEquals(26f, atOne.cornerRadiusPx, 0.001f)
        assertEquals(1f, atOne.contentAlpha, 0.001f)
        assertEquals(1f, atOne.cardAlpha, 0.001f)
        assertEquals(1f, atOne.contentScale, 0.001f)
        assertEquals(0f, atOne.contentTranslationX, 0.001f)
        assertEquals(0f, atOne.contentTranslationY, 0.001f)
    }

    @Test
    fun computeMorphFrameClampsCornerRadiusAndDimensionsOnSpringOvershoot() {
        val anchor = Rect(left = 100f, top = 200f, right = 136f, bottom = 236f) // 36x36 circle
        val target = Rect(left = 100f, top = 200f, right = 420f, bottom = 520f)

        val negativeOvershoot = computeMorphFrame(
            anchorInHost = anchor,
            targetRect = target,
            anchorCornerRadiusPx = 18f,
            targetCornerRadiusPx = 26f,
            progress = -0.25f,
            isClosing = true,
            horizontalAlignment = MorphMenuAlignment.Start,
            placeAbove = false
        )
        assertTrue(negativeOvershoot.rect.width >= 1f)
        assertTrue(negativeOvershoot.rect.height >= 1f)
        assertTrue(
            negativeOvershoot.cornerRadiusPx in 0f..(minOf(negativeOvershoot.rect.width, negativeOvershoot.rect.height) * 0.5f)
        )
        assertEquals(0f, negativeOvershoot.cardAlpha, 0.001f)
        assertEquals(0f, negativeOvershoot.contentAlpha, 0.001f)
        assertEquals(0.90f, negativeOvershoot.contentScale, 0.001f)

        // Small single-line pill tooltip: radius must stay clamped to half height
        val compactTooltipTarget = Rect(left = 500f, top = 300f, right = 820f, bottom = 338f) // 320x38
        val tooltipAtOne = computeMorphFrame(
            anchorInHost = Rect(left = 780f, top = 310f, right = 820f, bottom = 350f),
            targetRect = compactTooltipTarget,
            anchorCornerRadiusPx = 20f,
            targetCornerRadiusPx = 26f,
            progress = 1f
        )
        assertEquals(19f, tooltipAtOne.cornerRadiusPx, 0.001f)

        val positiveOvershoot = computeMorphFrame(
            anchorInHost = anchor,
            targetRect = target,
            anchorCornerRadiusPx = 18f,
            targetCornerRadiusPx = 26f,
            progress = 1.03f
        )
        assertEquals(1f, positiveOvershoot.contentAlpha, 0.001f)
        assertEquals(1f, positiveOvershoot.cardAlpha, 0.001f)
        assertTrue(positiveOvershoot.contentScale in 1f..1.005f)
        assertTrue(positiveOvershoot.rect.width > target.width)
    }

    @Test
    fun computeMorphFrameAlignsInnerContentEdgeToPreventTextSlicing() {
        // Start-aligned below (e.g. AvatarPicker / MirrorPicker): left edge tracks curLeft
        val startAnchor = Rect(left = 48f, top = 520f, right = 188f, bottom = 564f)
        val startTarget = Rect(left = 48f, top = 520f, right = 648f, bottom = 920f)
        val startMid = computeMorphFrame(
            anchorInHost = startAnchor,
            targetRect = startTarget,
            anchorCornerRadiusPx = 14f,
            targetCornerRadiusPx = 26f,
            progress = 0.4f,
            horizontalAlignment = MorphMenuAlignment.Start,
            placeAbove = false
        )
        assertEquals(TransformOrigin(0f, 0f), startMid.contentTransformOrigin)
        assertEquals(0f, startMid.contentTranslationX, 0.001f)
        assertEquals(0f, startMid.contentTranslationY, 0.001f)

        // End-aligned below (e.g. Store Region): right edge tracks curRight
        val endAnchor = Rect(left = 760f, top = 400f, right = 980f, bottom = 440f)
        val endTarget = Rect(left = 480f, top = 400f, right = 980f, bottom = 680f)
        val endMid = computeMorphFrame(
            anchorInHost = endAnchor,
            targetRect = endTarget,
            anchorCornerRadiusPx = 12f,
            targetCornerRadiusPx = 26f,
            progress = 0.4f,
            horizontalAlignment = MorphMenuAlignment.End,
            placeAbove = false
        )
        assertEquals(TransformOrigin(1f, 0f), endMid.contentTransformOrigin)
        assertEquals(endMid.rect.right - endTarget.width, endTarget.left + endMid.contentTranslationX, 0.001f)
        assertEquals(0f, endMid.contentTranslationY, 0.001f)

        // End-aligned above (e.g. Installed (i), Uninstall, AR ⌄ above IME): bottom-right tracks curBottom/curRight
        val aboveAnchor = Rect(left = 860f, top = 1120f, right = 980f, bottom = 1180f)
        val aboveTarget = Rect(left = 460f, top = 540f, right = 980f, bottom = 1180f)
        val aboveMid = computeMorphFrame(
            anchorInHost = aboveAnchor,
            targetRect = aboveTarget,
            anchorCornerRadiusPx = 16f,
            targetCornerRadiusPx = 26f,
            progress = 0.4f,
            horizontalAlignment = MorphMenuAlignment.End,
            placeAbove = true
        )
        assertEquals(TransformOrigin(1f, 1f), aboveMid.contentTransformOrigin)
        assertEquals(aboveMid.rect.right - aboveTarget.width, aboveTarget.left + aboveMid.contentTranslationX, 0.001f)
        assertEquals(aboveMid.rect.bottom - aboveTarget.height, aboveTarget.top + aboveMid.contentTranslationY, 0.001f)
    }

    @Test
    fun computeMorphFrameNullAnchorSynthesizesCenteredCompactOriginWithSmoothFade() {
        val target = Rect(left = 240f, top = 600f, right = 840f, bottom = 1000f) // 600x400, center (540, 800)

        val origin = computeMorphOriginRect(anchorInHost = null, targetRect = target)
        assertEquals(target.width * 0.52f, origin.width, 0.001f)
        assertEquals(target.height * 0.36f, origin.height, 0.001f)
        assertEquals(target.center.x, origin.center.x, 0.001f)
        assertEquals(target.center.y, origin.center.y, 0.001f)

        val atZero = computeMorphFrame(
            anchorInHost = null,
            targetRect = target,
            anchorCornerRadiusPx = 16f,
            targetCornerRadiusPx = 26f,
            progress = 0f,
            horizontalAlignment = MorphMenuAlignment.Start,
            placeAbove = false,
            nullAnchorCornerRadiusPx = 18f
        )
        assertEquals(origin, atZero.rect)
        assertEquals(18f, atZero.cornerRadiusPx, 0.001f)
        assertEquals(0f, atZero.cardAlpha, 0.001f)
        assertEquals(0f, atZero.contentAlpha, 0.001f)
        assertEquals(TransformOrigin.Center, atZero.contentTransformOrigin)
        assertEquals(0f, atZero.contentTranslationX, 0.001f)
        assertEquals(0f, atZero.contentTranslationY, 0.001f)

        val atQuarter = computeMorphFrame(
            anchorInHost = null,
            targetRect = target,
            anchorCornerRadiusPx = 16f,
            targetCornerRadiusPx = 26f,
            progress = 0.16f,
            nullAnchorCornerRadiusPx = 18f
        )
        assertEquals(0.5f, atQuarter.cardAlpha, 0.001f)
    }

    @Test
    fun computeMorphContentAlphaUsesAsymmetricOpeningAndEarlyCloseFadeOut() {
        // Opening: stays hidden until 0.18f, ramps linearly to 1f at 0.70f
        assertEquals(0f, computeMorphContentAlpha(progress = 0f, isClosing = false), 0.001f)
        assertEquals(0f, computeMorphContentAlpha(progress = 0.18f, isClosing = false), 0.001f)
        assertEquals(0.5f, computeMorphContentAlpha(progress = 0.44f, isClosing = false), 0.001f)
        assertEquals(1f, computeMorphContentAlpha(progress = 0.70f, isClosing = false), 0.001f)
        assertEquals(1f, computeMorphContentAlpha(progress = 1f, isClosing = false), 0.001f)

        // Closing: fades completely to 0f by p <= 0.50f while glass shell shrinks to trigger
        assertEquals(1f, computeMorphContentAlpha(progress = 1f, isClosing = true), 0.001f)
        assertEquals(1f, computeMorphContentAlpha(progress = 0.95f, isClosing = true), 0.001f)
        assertEquals(0.5f, computeMorphContentAlpha(progress = 0.725f, isClosing = true), 0.001f)
        assertEquals(0f, computeMorphContentAlpha(progress = 0.50f, isClosing = true), 0.001f)
        assertEquals(0f, computeMorphContentAlpha(progress = 0.25f, isClosing = true), 0.001f)
        assertEquals(0f, computeMorphContentAlpha(progress = 0f, isClosing = true), 0.001f)
    }

    @Test
    fun computeMorphTargetRectAlignsStoreRegionEndAndMirrorStartAndInfoButtons() {
        val host = IntSize(width = 1080, height = 2400)

        // Store Region: right-aligned "All Regions ⌄⌃" trigger expands down-and-left cleanly
        val storeRegionTrigger = Rect(left = 740f, top = 960f, right = 996f, bottom = 1020f)
        val storeRegionPlacement = computeMorphTargetRect(
            anchorInHost = storeRegionTrigger,
            menuSize = IntSize(width = 720, height = 340),
            hostSize = host,
            safeTopPx = 96,
            navBarBottomPx = 64,
            marginPx = 36,
            horizontalAlignment = MorphMenuAlignment.End,
            preferAbove = false,
            overlapAnchorEdge = true
        )
        assertFalse(storeRegionPlacement.placeAbove)
        assertEquals(996 - 720, storeRegionPlacement.offset.x)
        assertEquals(960, storeRegionPlacement.offset.y)

        // Mirror: Auto ⌄ expands down-and-right from left edge
        val mirrorTrigger = Rect(left = 60f, top = 540f, right = 340f, bottom = 624f)
        val mirrorPlacement = computeMorphTargetRect(
            anchorInHost = mirrorTrigger,
            menuSize = IntSize(width = 810, height = 780),
            hostSize = host,
            safeTopPx = 96,
            navBarBottomPx = 64,
            marginPx = 36,
            horizontalAlignment = MorphMenuAlignment.Start,
            preferAbove = false,
            overlapAnchorEdge = true
        )
        assertFalse(mirrorPlacement.placeAbove)
        assertEquals(60, mirrorPlacement.offset.x)
        assertEquals(540, mirrorPlacement.offset.y)

        // (i) button on right edge expands left and clamps cleanly inside margin
        val infoTrigger = Rect(left = 960f, top = 1600f, right = 1056f, bottom = 1696f)
        val infoPlacement = computeMorphTargetRect(
            anchorInHost = infoTrigger,
            menuSize = IntSize(width = 864, height = 620),
            hostSize = host,
            safeTopPx = 96,
            navBarBottomPx = 64,
            marginPx = 36,
            horizontalAlignment = MorphMenuAlignment.End,
            preferAbove = true,
            overlapAnchorEdge = true
        )
        assertTrue(infoPlacement.placeAbove)
        assertEquals(1080 - 36 - 864, infoPlacement.offset.x)
        assertEquals(1696 - 620, infoPlacement.offset.y)
    }

    @Test
    fun computeMorphTargetRectClampsInsideSafeScreenEdges() {
        val nearTopLeft = computeMorphTargetRect(
            anchorInHost = Rect(left = 4f, top = 40f, right = 64f, bottom = 84f),
            menuSize = IntSize(width = 420, height = 300),
            hostSize = IntSize(width = 1080, height = 2400),
            imeBottomPx = 0,
            safeTopPx = 96,
            navBarBottomPx = 64,
            gapPx = 8,
            marginPx = 24,
            horizontalAlignment = MorphMenuAlignment.Center,
            preferAbove = true,
            overlapAnchorEdge = true
        )
        assertEquals(24, nearTopLeft.offset.x)
        assertEquals(96, nearTopLeft.offset.y)

        val nearBottomRight = computeMorphTargetRect(
            anchorInHost = Rect(left = 990f, top = 2250f, right = 1072f, bottom = 2310f),
            menuSize = IntSize(width = 400, height = 300),
            hostSize = IntSize(width = 1080, height = 2400),
            imeBottomPx = 0,
            safeTopPx = 96,
            navBarBottomPx = 72,
            gapPx = 8,
            marginPx = 24,
            horizontalAlignment = MorphMenuAlignment.Start,
            preferAbove = false,
            overlapAnchorEdge = true
        )
        assertEquals(1080 - 24 - 400, nearBottomRight.offset.x)
        assertTrue(nearBottomRight.placeAbove)
        assertTrue(nearBottomRight.offset.y + nearBottomRight.size.height <= 2400 - 72 - 24)
    }

    @Test
    fun computeMorphTargetRectLiftsSmoothlyAboveImeKeyboard() {
        val imeHeight = 960
        val margin = 24
        val hostH = 2400
        val effectiveBottom = hostH - imeHeight - margin

        val lifted = computeMorphTargetRect(
            anchorInHost = Rect(left = 780f, top = 1120f, right = 980f, bottom = 1180f),
            menuSize = IntSize(width = 520, height = 640),
            hostSize = IntSize(width = 1080, height = hostH),
            imeBottomPx = imeHeight,
            safeTopPx = 90,
            navBarBottomPx = 64,
            gapPx = 8,
            marginPx = margin,
            horizontalAlignment = MorphMenuAlignment.End,
            preferAbove = false,
            overlapAnchorEdge = true
        )

        assertTrue(lifted.placeAbove)
        assertEquals(980 - 520, lifted.offset.x)
        assertTrue(lifted.offset.y >= 90)
        assertTrue(lifted.offset.y + lifted.size.height <= effectiveBottom)
        assertEquals(1180 - 640, lifted.offset.y)
    }

    @Test
    fun computeMorphTargetRectCentersCleanlyWhenAnchorNullOrOffscreenAboveIme() {
        val centeredNull = computeMorphTargetRect(
            anchorInHost = null,
            menuSize = IntSize(width = 600, height = 400),
            hostSize = IntSize(width = 1080, height = 2400),
            imeBottomPx = 800,
            safeTopPx = 100,
            navBarBottomPx = 60,
            gapPx = 8,
            marginPx = 24
        )
        assertFalse(centeredNull.placeAbove)
        assertEquals(IntOffset(240, 638), centeredNull.offset)
        assertEquals(IntSize(600, 400), centeredNull.size)

        val offscreenAnchor = computeMorphTargetRect(
            anchorInHost = Rect(left = 100f, top = 2600f, right = 200f, bottom = 2660f),
            menuSize = IntSize(width = 600, height = 400),
            hostSize = IntSize(width = 1080, height = 2400),
            imeBottomPx = 800,
            safeTopPx = 100,
            navBarBottomPx = 60,
            gapPx = 8,
            marginPx = 24
        )
        assertEquals(centeredNull, offscreenAnchor)
    }

    @Test
    fun computeMorphTargetRectNonOverlappingHonorsGapAndPreferAbove() {
        val placedAbove = computeMorphTargetRect(
            anchorInHost = Rect(left = 400f, top = 700f, right = 440f, bottom = 740f),
            menuSize = IntSize(width = 240, height = 100),
            hostSize = IntSize(width = 1080, height = 2400),
            imeBottomPx = 0,
            safeTopPx = 100,
            navBarBottomPx = 60,
            gapPx = 12,
            marginPx = 24,
            horizontalAlignment = MorphMenuAlignment.Center,
            preferAbove = true,
            overlapAnchorEdge = false
        )
        assertTrue(placedAbove.placeAbove)
        assertEquals(IntOffset(300, 700 - 12 - 100), placedAbove.offset)

        val flippedBelowNearTop = computeMorphTargetRect(
            anchorInHost = Rect(left = 400f, top = 120f, right = 440f, bottom = 160f),
            menuSize = IntSize(width = 240, height = 100),
            hostSize = IntSize(width = 1080, height = 2400),
            imeBottomPx = 0,
            safeTopPx = 100,
            navBarBottomPx = 60,
            gapPx = 12,
            marginPx = 24,
            horizontalAlignment = MorphMenuAlignment.Center,
            preferAbove = true,
            overlapAnchorEdge = false
        )
        assertFalse(flippedBelowNearTop.placeAbove)
        assertEquals(IntOffset(300, 160 + 12), flippedBelowNearTop.offset)
    }
}
