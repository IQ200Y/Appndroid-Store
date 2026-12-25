package com.ios27.appstore.ui.components

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class LiquidGlassMetaballGroupTest {

    @Test
    fun sdfRoundBoxComputesExactCircleAndPillDistances() {
        // Circle: halfWidth == halfHeight == radius == 57f
        val r = 57f
        val dCenter = computeSdfRoundBox(px = 100f, py = 100f, cx = 100f, cy = 100f, halfWidth = r, halfHeight = r, radius = r)
        val dEdgeX = computeSdfRoundBox(px = 157f, py = 100f, cx = 100f, cy = 100f, halfWidth = r, halfHeight = r, radius = r)
        val dOutside = computeSdfRoundBox(px = 177f, py = 100f, cx = 100f, cy = 100f, halfWidth = r, halfHeight = r, radius = r)
        assertEquals(-57f, dCenter, 0.001f)
        assertEquals(0f, dEdgeX, 0.001f)
        assertEquals(20f, dOutside, 0.001f)

        // Pill: width = 300f (hw = 150f), height = 120f (hh = 60f), radius = 60f
        val pillCenter = computeSdfRoundBox(px = 200f, py = 100f, cx = 200f, cy = 100f, halfWidth = 150f, halfHeight = 60f, radius = 60f)
        val pillTopEdge = computeSdfRoundBox(px = 200f, py = 40f, cx = 200f, cy = 100f, halfWidth = 150f, halfHeight = 60f, radius = 60f)
        val pillRightCapEdge = computeSdfRoundBox(px = 350f, py = 100f, cx = 200f, cy = 100f, halfWidth = 150f, halfHeight = 60f, radius = 60f)
        assertEquals(-60f, pillCenter, 0.001f)
        assertEquals(0f, pillTopEdge, 0.001f)
        assertEquals(0f, pillRightCapEdge, 0.001f)
    }

    @Test
    fun mergeThresholdDefaultsToSixDp() {
        assertEquals(6f, METABALL_DEFAULT_MERGE_THRESHOLD_DP, 0.0001f)
    }

    @Test
    fun pairEdgeGapComputesExactCircleAndPillDistancesAtAnyAngle() {
        val r = 57f // 19.dp @ 3x density (38.dp droplet)
        val c0 = PackedMetaballSlot(centerX = 100f, centerY = 100f, halfWidth = r, halfHeight = r, radius = r)

        // Horizontal separation of 30px (10.dp)
        val cRight = PackedMetaballSlot(centerX = 244f, centerY = 100f, halfWidth = r, halfHeight = r, radius = r)
        assertEquals(30f, computePairEdgeGap(c0, cRight), 0.001f)

        // Vertical separation of 30px (10.dp)
        val cBelow = PackedMetaballSlot(centerX = 100f, centerY = 244f, halfWidth = r, halfHeight = r, radius = r)
        assertEquals(30f, computePairEdgeGap(c0, cBelow), 0.001f)

        // 3-4-5 diagonal: delta = (86.4, 115.2) => hypot = 144 => gap = 144 - 114 = 30px
        val cDiag = PackedMetaballSlot(centerX = 186.4f, centerY = 215.2f, halfWidth = r, halfHeight = r, radius = r)
        assertEquals(30f, computePairEdgeGap(c0, cDiag), 0.01f)

        // Overlap: center distance 100px => gap = 100 - 114 = -14px
        val cOverlap = PackedMetaballSlot(centerX = 200f, centerY = 100f, halfWidth = r, halfHeight = r, radius = r)
        assertEquals(-14f, computePairEdgeGap(c0, cOverlap), 0.001f)

        // Pill (hw = 150, hh = 66, r = 66 -> innerX = 84) + Circle (r = 66)
        val pill = PackedMetaballSlot(centerX = 200f, centerY = 100f, halfWidth = 150f, halfHeight = 66f, radius = 66f)
        // Circle at right side of pill: pill right edge is 350, circle center 446 (left edge 380) => gap = 30px
        val pillCircleRight = PackedMetaballSlot(centerX = 446f, centerY = 100f, halfWidth = 66f, halfHeight = 66f, radius = 66f)
        assertEquals(30f, computePairEdgeGap(pill, pillCircleRight), 0.001f)
        // Circle above flat segment of pill: pill top is 34, circle center -50 (bottom 16) => gap = 18px
        val pillCircleTop = PackedMetaballSlot(centerX = 230f, centerY = -50f, halfWidth = 66f, halfHeight = 66f, radius = 66f)
        assertEquals(18f, computePairEdgeGap(pill, pillCircleTop), 0.001f)
        // Circle diagonal from pill right cap center (284, 100) by (60, 80) -> dist 100, sum r = 132 => -32px overlap
        val pillCircleCapDiag = PackedMetaballSlot(centerX = 344f, centerY = 180f, halfWidth = 66f, halfHeight = 66f, radius = 66f)
        assertEquals(-32f, computePairEdgeGap(pill, pillCircleCapDiag), 0.001f)
    }

    @Test
    fun computePairMetaballKIsStrictlyZeroAtOrAboveSixDpAndRampsSmoothly() {
        val density = 3f
        val r = 19f * density // 57px
        val a = PackedMetaballSlot(centerX = 100f, centerY = 100f, halfWidth = r, halfHeight = r, radius = r)

        fun slotAtGapDp(gapDp: Float): PackedMetaballSlot =
            PackedMetaballSlot(
                centerX = 100f + 2f * r + gapDp * density,
                centerY = 100f,
                halfWidth = r,
                halfHeight = r,
                radius = r
            )

        // At rest gaps (6, 9, 10, 12 dp): strictly 0f!
        assertEquals(0f, computePairMetaballK(a, slotAtGapDp(6f), density), 0.0001f)
        assertEquals(0f, computePairMetaballK(a, slotAtGapDp(9f), density), 0.0001f)
        assertEquals(0f, computePairMetaballK(a, slotAtGapDp(10f), density), 0.0001f)
        assertEquals(0f, computePairMetaballK(a, slotAtGapDp(12f), density), 0.0001f)

        // Smooth ramp strictly between 6.dp and -8.dp up to 20.dp * density
        val k5 = computePairMetaballK(a, slotAtGapDp(5f), density)
        val k2 = computePairMetaballK(a, slotAtGapDp(2f), density)
        val k0 = computePairMetaballK(a, slotAtGapDp(0f), density)
        val kNeg4 = computePairMetaballK(a, slotAtGapDp(-4f), density)
        val kNeg8 = computePairMetaballK(a, slotAtGapDp(-8f), density)
        val kNeg12 = computePairMetaballK(a, slotAtGapDp(-12f), density)

        assertTrue(k5 > 0f)
        assertTrue(k5 < k2 && k2 < k0 && k0 < kNeg4 && kNeg4 < kNeg8)
        assertEquals(METABALL_MAX_PAIR_K_DP * density, kNeg8, 0.001f)
        assertEquals(METABALL_MAX_PAIR_K_DP * density, kNeg12, 0.001f)
    }

    @Test
    fun evalMetaballSceneSdfStaysCrispAtRestAndBridgesOnCloseContactOrOverlap() {
        val density = 3f
        val pad = 36f * density // 108px bleed
        val r = 19f * density // 57px (38.dp droplet)

        // At rest (9.dp, 10.dp, 12.dp spacing): midpoint SDF == exact 0.5 * edgeGap (zero smin pull)
        for (gapDp in listOf(9f, 10f, 12f)) {
            val gapPx = gapDp * density
            val cx0 = 100f
            val cx1 = cx0 + 2f * r + gapPx
            val packed = packMetaballUniforms(
                slots = listOf(
                    MetaballSlotInput(cx0, 100f, r, r, r),
                    MetaballSlotInput(cx1, 100f, r, r, r)
                ),
                padPx = pad
            )
            val midX = (cx0 + cx1) * 0.5f + pad
            val midSdf = evalMetaballSceneSdf(midX, 100f + pad, packed, density)
            assertEquals(gapPx * 0.5f, midSdf, 0.001f)
        }

        // Close contact (1.dp gap) & overlap (-3.dp gap): smooth liquid bridge forms (midpoint <= 0)
        for (gapDp in listOf(1f, 0f, -3f)) {
            val gapPx = gapDp * density
            val cx0 = 100f
            val cx1 = cx0 + 2f * r + gapPx
            val packed = packMetaballUniforms(
                slots = listOf(
                    MetaballSlotInput(cx0, 100f, r, r, r),
                    MetaballSlotInput(cx1, 100f, r, r, r)
                ),
                padPx = pad
            )
            val midX = (cx0 + cx1) * 0.5f + pad
            val midSdf = evalMetaballSceneSdf(midX, 100f + pad, packed, density)
            assertTrue("Expected liquid bridge at ${gapDp}dp gap, got $midSdf", midSdf < 0f)
        }
    }

    @Test
    fun selectiveMergingAcrossThreeAndFourSlotsKeepsFarSiblingsUntouched() {
        val density = 3f
        val pad = 36f * density
        val r = 19f * density // 57px (38.dp droplet)
        val restSpacing = 9f * density // 27px
        val step = 2f * r + restSpacing // 141px

        // 3-slot cluster: push slot 1 right by 8.dp (24px) toward slot 2 -> gap(1,2)=1.dp, gap(0,1)=17.dp
        val x0 = 100f
        val x1 = x0 + step + 8f * density
        val x2 = x0 + 2f * step
        val threeSlots = packMetaballUniforms(
            slots = listOf(
                MetaballSlotInput(x0, 100f, r, r, r),
                MetaballSlotInput(x1, 100f, r, r, r),
                MetaballSlotInput(x2, 100f, r, r, r)
            ),
            padPx = pad
        )
        // Slots 1 & 2 merge
        val mid12 = evalMetaballSceneSdf((x1 + x2) * 0.5f + pad, 100f + pad, threeSlots, density)
        assertTrue(mid12 < 0f)
        // Slot 0 & 1 midpoint remains exact 0.5 * 17.dp (unmerged)
        val mid01 = evalMetaballSceneSdf((x0 + x1) * 0.5f + pad, 100f + pad, threeSlots, density)
        assertEquals(0.5f * 17f * density, mid01, 0.001f)
        // Right boundary of slot 0 stays exact 0f with zero neck bulge
        assertEquals(0f, evalMetaballSceneSdf(x0 + r + pad, 100f + pad, threeSlots, density), 0.001f)

        // 4-slot cluster: (0,1) pushed to 0.dp gap, (2,3) pushed to -2.dp overlap, while (1,2) stays 10.dp apart
        val cx0 = 100f
        val cx1 = cx0 + 2f * r // 0.dp gap between 0 and 1
        val cx2 = cx1 + 2f * r + 10f * density // 10.dp gap between 1 and 2
        val cx3 = cx2 + 2f * r - 2f * density // -2.dp overlap between 2 and 3
        val fourSlots = packMetaballUniforms(
            slots = listOf(
                MetaballSlotInput(cx0, 100f, r, r, r),
                MetaballSlotInput(cx1, 100f, r, r, r),
                MetaballSlotInput(cx2, 100f, r, r, r),
                MetaballSlotInput(cx3, 100f, r, r, r)
            ),
            padPx = pad
        )
        assertTrue(evalMetaballSceneSdf((cx0 + cx1) * 0.5f + pad, 100f + pad, fourSlots, density) < 0f)
        assertEquals(0.5f * 10f * density, evalMetaballSceneSdf((cx1 + cx2) * 0.5f + pad, 100f + pad, fourSlots, density), 0.001f)
        assertTrue(evalMetaballSceneSdf((cx2 + cx3) * 0.5f + pad, 100f + pad, fourSlots, density) < 0f)
    }

    @Test
    fun packMetaballUniformsHandlesUpToFiveSlotsAndPadOffset() {
        val pad = 84f
        val packed = packMetaballUniforms(
            slots = listOf(
                MetaballSlotInput(10f, 20f, 30f, 30f, 30f),
                MetaballSlotInput(100f, 20f, 30f, 30f, 30f),
                MetaballSlotInput(190f, 20f, 80f, 30f, 99f), // radius clamped to hh = 30f
                MetaballSlotInput(300f, 20f, 30f, 30f, 30f),
                MetaballSlotInput(400f, 20f, 30f, 30f, 30f),
                MetaballSlotInput(500f, 20f, 30f, 30f, 30f)  // ignored past 5 slots
            ),
            padPx = pad
        )
        assertEquals(5, packed.count)
        assertEquals(10f + pad, packed.s0.centerX, 0.001f)
        assertEquals(20f + pad, packed.s0.centerY, 0.001f)
        assertEquals(30f, packed.s2.radius, 0.001f)
        assertEquals(300f + pad, packed.s3.centerX, 0.001f)
        assertEquals(400f + pad, packed.s4.centerX, 0.001f)

        val emptyPacked = packMetaballUniforms(emptyList(), padPx = pad)
        assertEquals(0, emptyPacked.count)
    }

    @Test
    fun fiveSlotClusterWithVerticalCapsuleAndFourCirclesFusesSmoothly() {
        val density = 3f
        val pad = 36f * density
        val pillHalfW = 23f * density
        val pillHalfH = 119f * density
        val r = 21f * density
        val railCy = 400f * density
        val railTop = railCy - pillHalfH
        val c0Cy = railTop - r // 0.dp gap to rail top -> fuses cleanly with rail!
        val c1Cy = c0Cy - 2f * r - 10f * density // 10.dp gap from c0 -> no bridge
        val c2Cy = c1Cy - 2f * r // 0.dp gap from c1 -> fuses cleanly with c1!
        val c3Cy = c2Cy - 2f * r - 12f * density // 12.dp gap from c2 -> no bridge

        val packed = packMetaballUniforms(
            slots = listOf(
                MetaballSlotInput(200f, railCy, pillHalfW, pillHalfH, pillHalfW),
                MetaballSlotInput(200f, c0Cy, r, r, r),
                MetaballSlotInput(200f, c1Cy, r, r, r),
                MetaballSlotInput(200f, c2Cy, r, r, r),
                MetaballSlotInput(200f, c3Cy, r, r, r)
            ),
            padPx = pad
        )
        assertEquals(5, packed.count)
        // Bridge between rail top and circle 0 is strictly negative (fused!)
        assertTrue(evalMetaballSceneSdf(200f + pad, railTop + pad, packed, density) < 0f)
        // Midpoint between c1 and c2 (0.dp gap) is strictly negative (fused!)
        assertTrue(evalMetaballSceneSdf(200f + pad, (c1Cy + c2Cy) * 0.5f + pad, packed, density) < 0f)
        // Midpoint between c2 and c3 (12.dp gap) stays positive (no unintended bridge!)
        assertTrue(evalMetaballSceneSdf(200f + pad, (c2Cy + c3Cy) * 0.5f + pad, packed, density) > 0f)
    }

    @Test
    fun magneticAttractionAndElasticDragFollowMonotonicFalloff() {
        // Elastic drag is strictly asymptotic below maxDisplacementPx
        val maxDisp = 60f
        val dSmall = computeElasticDragOffset(rawDx = 10f, rawDy = 0f, maxDisplacementPx = maxDisp, dragScalePx = 90f)
        val dHuge = computeElasticDragOffset(rawDx = 2000f, rawDy = 0f, maxDisplacementPx = maxDisp, dragScalePx = 90f)
        assertTrue(dSmall.x > 0f && dSmall.x < dHuge.x)
        assertTrue(dHuge.x <= maxDisp + 0.001f)
        assertEquals(Offset.Zero, computeElasticDragOffset(0.2f, 0.2f, maxDisp, 90f))

        // Magnetic pull increases as neighbor gets closer and vanishes past maxDistPx
        val own = Offset(100f, 100f)
        val pullClose = computeMagneticAttraction(
            ownCenter = own,
            neighborCenter = Offset(150f, 100f),
            neighborDragMagPx = 60f,
            maxDragPx = 60f,
            minPullPx = 6f,
            maxPullPx = 12f,
            maxDistPx = 180f
        )
        val pullFar = computeMagneticAttraction(
            ownCenter = own,
            neighborCenter = Offset(230f, 100f),
            neighborDragMagPx = 60f,
            maxDragPx = 60f,
            minPullPx = 6f,
            maxPullPx = 12f,
            maxDistPx = 180f
        )
        val pullOut = computeMagneticAttraction(
            ownCenter = own,
            neighborCenter = Offset(290f, 100f),
            neighborDragMagPx = 60f,
            maxDragPx = 60f,
            minPullPx = 6f,
            maxPullPx = 12f,
            maxDistPx = 180f
        )
        assertTrue(pullClose.x > pullFar.x && pullFar.x > 0f)
        assertEquals(0f, abs(pullClose.y), 0.001f)
        assertEquals(Offset.Zero, pullOut)
    }

    @Test
    fun evalMetaballSceneSdfSkipsMergingWhenMetaballDisabled() {
        val density = 3f
        val pad = 36f * density
        val r = 19f * density
        val cx0 = 100f
        val cx1 = cx0 + 2f * r // 0.dp gap (exact touch)
        val touching = packMetaballUniforms(
            slots = listOf(
                MetaballSlotInput(cx0, 100f, r, r, r),
                MetaballSlotInput(cx1, 100f, r, r, r)
            ),
            padPx = pad
        )
        // With metaballEnabled = false, midpoint at 0.dp touch stays crisp (0f), never negative neck bridge
        val midTouch = evalMetaballSceneSdf((cx0 + cx1) * 0.5f + pad, 100f + pad, touching, density, metaballEnabled = false)
        assertEquals(0f, midTouch, 0.001f)

        // Even with 1.dp gap (within 6.dp threshold), metaballEnabled = false yields exact min(da, db) = 0.5 * 1.dp
        val gapPx = 1f * density
        val oneDpGap = packMetaballUniforms(
            slots = listOf(
                MetaballSlotInput(cx0, 100f, r, r, r),
                MetaballSlotInput(cx0 + 2f * r + gapPx, 100f, r, r, r)
            ),
            padPx = pad
        )
        val midGap = evalMetaballSceneSdf(cx0 + r + gapPx * 0.5f + pad, 100f + pad, oneDpGap, density, metaballEnabled = false)
        assertEquals(gapPx * 0.5f, midGap, 0.001f)
    }
}
