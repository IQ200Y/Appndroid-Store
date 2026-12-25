package com.ios27.appstore.ui.components

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.zIndex
import com.ios27.appstore.data.settings.GlassSurfaceStyle
import com.ios27.appstore.ui.theme.LocalAppColors
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.highlight.HighlightStyle
import com.kyant.backdrop.shadow.Shadow
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.tanh

const val METABALL_DEFAULT_MERGE_THRESHOLD_DP = 6f
const val METABALL_MAX_SLOTS = 5
const val METABALL_MAX_PAIR_K_DP = 20f
const val METABALL_PAIR_OVERLAP_FULL_K_DP = 8f
internal const val METABALL_SURFACE_LIQUID = 0
internal const val METABALL_SURFACE_FROSTED = 1
internal const val METABALL_SURFACE_SOLID = 2
private val METABALL_BLEED_DP = 36.dp

/**
 * Unrolled 4-slot AGSL SDF metaball glass shader (zero dynamic array indexing for
 * Exynos Xclipse / Mali / Adreno compatibility) with per-pair edge-gap proximity
 * merging (`<= 6.dp`) and premultiplied alpha output.
 */
private const val METABALL_SDF_AGSL = """
    uniform shader content;
    uniform int count;
    uniform int anyMerging;
    uniform float4 s0;
    uniform float4 s1;
    uniform float4 s2;
    uniform float4 s3;
    uniform float4 s4;
    uniform float4 t0;
    uniform float4 t1;
    uniform float4 t2;
    uniform float4 t3;
    uniform float4 t4;
    uniform float4 rad;
    uniform float rad4;
    uniform float density;
    uniform float isDark;
    uniform float2 layerSize;
    uniform float refractionScale;
    uniform float caScale;
    uniform float rimScale;
    uniform float shadowScale;
    uniform float sheenScale;
    uniform float2 btnLensPx;
    uniform int hasRailSlot;
    uniform float highlightAlpha;
    uniform int surfaceMode;

    float sdRoundBox(float2 p, float2 b, float r) {
        float cr = min(r, min(b.x, b.y));
        float2 q = abs(p) - b + float2(cr, cr);
        return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - cr;
    }

    float smin(float a, float b, float k) {
        float safeK = max(k, 0.0001);
        float h = clamp(0.5 + 0.5 * (b - a) / safeK, 0.0, 1.0);
        return mix(b, a, h) - safeK * h * (1.0 - h);
    }

    float pairEdgeGap(float4 a, float4 b, float rA, float rB) {
        float2 innerA = max(a.zw - float2(rA), float2(0.0));
        float2 innerB = max(b.zw - float2(rB), float2(0.0));
        float2 dVec = max(abs(a.xy - b.xy) - (innerA + innerB), float2(0.0));
        return length(dVec) - (rA + rB);
    }

    float computePairK(float4 a, float4 b, float rA, float rB) {
        float edgeGap = pairEdgeGap(a, b, rA, rB);
        return (1.0 - smoothstep(-8.0 * density, 6.0 * density, edgeGap)) * (20.0 * density);
    }

    float pairBlend(float da, float db, float4 a, float4 b, float rA, float rB) {
        float k = computePairK(a, b, rA, rB);
        return k > 0.001 ? smin(da, db, k) : min(da, db);
    }

    float evalScene(float2 p) {
        if (count <= 0) return 100000.0;
        float d0 = sdRoundBox(p - s0.xy, s0.zw, rad.x);
        float d = d0;
        if (anyMerging == 0) {
            if (count >= 2) {
                d = min(d, sdRoundBox(p - s1.xy, s1.zw, rad.y));
                if (count >= 3) {
                    d = min(d, sdRoundBox(p - s2.xy, s2.zw, rad.z));
                    if (count >= 4) {
                        d = min(d, sdRoundBox(p - s3.xy, s3.zw, rad.w));
                        if (count >= 5) {
                            d = min(d, sdRoundBox(p - s4.xy, s4.zw, rad4));
                        }
                    }
                }
            }
            return d;
        }
        if (count >= 2) {
            float d1 = sdRoundBox(p - s1.xy, s1.zw, rad.y);
            d = min(d, pairBlend(d0, d1, s0, s1, rad.x, rad.y));
            if (count >= 3) {
                float d2 = sdRoundBox(p - s2.xy, s2.zw, rad.z);
                d = min(d, pairBlend(d0, d2, s0, s2, rad.x, rad.z));
                d = min(d, pairBlend(d1, d2, s1, s2, rad.y, rad.z));
                if (count >= 4) {
                    float d3 = sdRoundBox(p - s3.xy, s3.zw, rad.w);
                    d = min(d, pairBlend(d0, d3, s0, s3, rad.x, rad.w));
                    d = min(d, pairBlend(d1, d3, s1, s3, rad.y, rad.w));
                    d = min(d, pairBlend(d2, d3, s2, s3, rad.z, rad.w));
                    if (count >= 5) {
                        float d4 = sdRoundBox(p - s4.xy, s4.zw, rad4);
                        d = min(d, pairBlend(d0, d4, s0, s4, rad.x, rad4));
                        d = min(d, pairBlend(d1, d4, s1, s4, rad.y, rad4));
                        d = min(d, pairBlend(d2, d4, s2, s4, rad.z, rad4));
                        d = min(d, pairBlend(d3, d4, s3, s4, rad.w, rad4));
                    }
                }
            }
        }
        return d;
    }

    float4 evalTint(float2 p) {
        if (count <= 0) return t0;
        float k = 0.14 / max(density, 0.5);
        float d0 = sdRoundBox(p - s0.xy, s0.zw, rad.x);
        float w0 = exp(-k * max(d0, 0.0));
        float4 acc = t0 * w0;
        float sumW = w0;
        if (count >= 2) {
            float d1 = sdRoundBox(p - s1.xy, s1.zw, rad.y);
            float w1 = exp(-k * max(d1, 0.0));
            acc += t1 * w1;
            sumW += w1;
            if (count >= 3) {
                float d2 = sdRoundBox(p - s2.xy, s2.zw, rad.z);
                float w2 = exp(-k * max(d2, 0.0));
                acc += t2 * w2;
                sumW += w2;
                if (count >= 4) {
                    float d3 = sdRoundBox(p - s3.xy, s3.zw, rad.w);
                    float w3 = exp(-k * max(d3, 0.0));
                    acc += t3 * w3;
                    sumW += w3;
                    if (count >= 5) {
                        float d4 = sdRoundBox(p - s4.xy, s4.zw, rad4);
                        float w4 = exp(-k * max(d4, 0.0));
                        acc += t4 * w4;
                        sumW += w4;
                    }
                }
            }
        }
        return sumW > 0.0001 ? (acc / sumW) : t0;
    }

    float evalButtonsOnly(float2 p) {
        if (count < 2) return 100000.0;
        float d1 = sdRoundBox(p - s1.xy, s1.zw, rad.y);
        float d = d1;
        if (count >= 3) {
            float d2 = sdRoundBox(p - s2.xy, s2.zw, rad.z);
            d = min(d, pairBlend(d1, d2, s1, s2, rad.y, rad.z));
            if (count >= 4) {
                float d3 = sdRoundBox(p - s3.xy, s3.zw, rad.w);
                d = min(d, pairBlend(d1, d3, s1, s3, rad.y, rad.w));
                d = min(d, pairBlend(d2, d3, s2, s3, rad.z, rad.w));
                if (count >= 5) {
                    float d4 = sdRoundBox(p - s4.xy, s4.zw, rad4);
                    d = min(d, pairBlend(d1, d4, s1, s4, rad.y, rad4));
                    d = min(d, pairBlend(d2, d4, s2, s4, rad.z, rad4));
                    d = min(d, pairBlend(d3, d4, s3, s4, rad.w, rad4));
                }
            }
        }
        return d;
    }

    float maxRailPairK() {
        float mk = 0.0;
        if (count >= 2) mk = max(mk, computePairK(s0, s1, rad.x, rad.y));
        if (count >= 3) mk = max(mk, computePairK(s0, s2, rad.x, rad.z));
        if (count >= 4) mk = max(mk, computePairK(s0, s3, rad.x, rad.w));
        if (count >= 5) mk = max(mk, computePairK(s0, s4, rad.x, rad4));
        return mk;
    }

    half3 samplePremul(float2 uv, float2 minUv, float2 maxUv) {
        half4 c = content.eval(clamp(uv, minUv, maxUv));
        return half3(
            c.a > 0.001 ? c.r / c.a : 0.0,
            c.a > 0.001 ? c.g / c.a : 0.0,
            c.a > 0.001 ? c.b / c.a : 0.0
        );
    }

    half4 main(float2 fragCoord) {
        float d = evalScene(fragCoord);
        float shadowRadius = 8.0 * density;
        if (d > shadowRadius + 1.5 * density) {
            return half4(0.0);
        }

        // Contact-localized mask when `hasRailSlot == 1`: keep the native Side rail 100%
        // untouched underneath and emit pixels strictly for the companion button(s), liquid
        // neck, and a soft 8.dp feather into the rail cap.
        float dRail = 100000.0;
        float btnZone = 1.0;
        float contactMask = 1.0;
        float railEdgeMask = 1.0;
        if (hasRailSlot == 1) {
            dRail = sdRoundBox(fragCoord - s0.xy, s0.zw, rad.x);
            float dBtns = evalButtonsOnly(fragCoord);
            float mk = maxRailPairK();
            btnZone = 1.0 - smoothstep(mk * 0.65, mk * 1.05 + 2.0 * density, dBtns);
            if (btnZone <= 0.001) {
                return half4(0.0);
            }
            float railExteriorFade = smoothstep(-8.0 * density, 1.0 * density, dRail);
            float insideBtnCover = 1.0 - smoothstep(-2.0 * density, 2.0 * density, dBtns);
            float railBodyMask = clamp(max(railExteriorFade, insideBtnCover * 0.78), 0.0, 1.0);
            contactMask = btnZone * railBodyMask;
            railEdgeMask = btnZone * smoothstep(-1.5 * density, 2.0 * density, dRail);
        }

        float shadowAlpha = 0.0;
        if (shadowScale > 0.001 && d > -1.0) {
            float dShadow = evalScene(fragCoord - float2(0.0, 3.0 * density));
            if (dShadow < shadowRadius) {
                float u = clamp(max(dShadow, 0.0) / max(shadowRadius, 0.0001), 0.0, 1.0);
                float falloff = (1.0 - u) * (1.0 - u) * (1.0 - u);
                float shadowStrength = (surfaceMode == 2)
                    ? (isDark > 0.5 ? 0.26 : 0.12)
                    : (isDark > 0.5 ? 0.26 : 0.14);
                shadowAlpha = falloff * shadowStrength * shadowScale * railEdgeMask;
            }
        }

        if (d > 1.0) {
            return half4(0.0, 0.0, 0.0, half(shadowAlpha));
        }

        // Unrolled per-slot exponential weights for smooth tint & vertical sheen blending.
        float kW = 0.14 / max(density, 0.5);
        float w0 = count >= 1 ? exp(-kW * max(sdRoundBox(fragCoord - s0.xy, s0.zw, rad.x), 0.0)) : 0.0;
        float w1 = count >= 2 ? exp(-kW * max(sdRoundBox(fragCoord - s1.xy, s1.zw, rad.y), 0.0)) : 0.0;
        float w2 = count >= 3 ? exp(-kW * max(sdRoundBox(fragCoord - s2.xy, s2.zw, rad.z), 0.0)) : 0.0;
        float w3 = count >= 4 ? exp(-kW * max(sdRoundBox(fragCoord - s3.xy, s3.zw, rad.w), 0.0)) : 0.0;
        float w4 = count >= 5 ? exp(-kW * max(sdRoundBox(fragCoord - s4.xy, s4.zw, rad4), 0.0)) : 0.0;
        float sumW = max(w0 + w1 + w2 + w3 + w4, 0.0001);
        float4 blendedTint = (t0 * w0 + t1 * w1 + t2 * w2 + t3 * w3 + t4 * w4) / sumW;

        half3 rgb;
        if (surfaceMode == 2) {
            // SOLID: 0 backdrop texture fetches, 0 lens, 0 blur, 0 sheen, crisp 0.75.dp border.
            rgb = half3(blendedTint.rgb);
            float rimW = max(0.75 * density, 1.0);
            float rimMask = smoothstep(-rimW - 0.45, -rimW * 0.15, d) *
                (1.0 - smoothstep(-0.25, 0.45, d));
            if (hasRailSlot == 1) {
                rimMask *= btnZone * smoothstep(-1.5 * density, 1.0 * density, dRail);
            }
            if (isDark > 0.5) {
                rgb = mix(rgb, half3(1.0), half(clamp(rimMask * 0.16 * rimScale, 0.0, 0.30)));
            } else {
                rgb = mix(rgb, half3(0.0), half(clamp(rimMask * 0.10 * rimScale, 0.0, 0.25)));
            }
        } else {
            float f0 = clamp((fragCoord.y - (s0.y - s0.w)) / max(2.0 * s0.w, 1.0), 0.0, 1.0);
            float f1 = clamp((fragCoord.y - (s1.y - s1.w)) / max(2.0 * s1.w, 1.0), 0.0, 1.0);
            float f2 = clamp((fragCoord.y - (s2.y - s2.w)) / max(2.0 * s2.w, 1.0), 0.0, 1.0);
            float f3 = clamp((fragCoord.y - (s3.y - s3.w)) / max(2.0 * s3.w, 1.0), 0.0, 1.0);
            float f4 = clamp((fragCoord.y - (s4.y - s4.w)) / max(2.0 * s4.w, 1.0), 0.0, 1.0);
            float topFrac;
            if (hasRailSlot == 1) {
                float btnSumW = max(w1 + w2 + w3 + w4, 0.0001);
                topFrac = (f1 * w1 + f2 * w2 + f3 * w3 + f4 * w4) / btnSumW;
            } else {
                topFrac = (f0 * w0 + f1 * w1 + f2 * w2 + f3 * w3 + f4 * w4) / sumW;
            }

            float2 minUv = float2(1.0, 1.0);
            float2 maxUv = max(layerSize - float2(1.0, 1.0), minUv);

            if (surfaceMode == 1) {
                // FROSTED: 0 lens refraction, 0 CA, blurred frosted backdrop + soft uniform vertical rim.
                half3 refracted = samplePremul(fragCoord, minUv, maxUv);
                rgb = mix(refracted, half3(blendedTint.rgb), half(blendedTint.a));

                float sheenAmt = clamp(1.0 - topFrac, 0.0, 1.0) * (isDark > 0.5 ? 0.11 : 0.24) * sheenScale;
                rgb = mix(rgb, half3(1.0), half(sheenAmt));

                float rimW = max(0.85 * density, 1.0);
                float rimMask = smoothstep(-rimW - 0.45, -rimW * 0.15, d) *
                    (1.0 - smoothstep(-0.25, 0.45, d));
                if (hasRailSlot == 1) {
                    rimMask *= btnZone * smoothstep(-1.5 * density, 1.0 * density, dRail);
                }
                float frostedRim = isDark > 0.5
                    ? mix(0.42, 0.10, clamp(topFrac, 0.0, 1.0))
                    : mix(0.90, 0.26, clamp(topFrac, 0.0, 1.0));
                rgb = mix(rgb, half3(1.0), half(clamp(rimMask * frostedRim * rimScale, 0.0, 0.90)));
            } else {
                // LIQUID_GLASS: curved convex dome lens refraction, CA, top sheen & diagonal specular rim.
                float eps = 1.0;
                float2 grad = float2(
                    evalScene(fragCoord + float2(eps, 0.0)) - evalScene(fragCoord - float2(eps, 0.0)),
                    evalScene(fragCoord + float2(0.0, eps)) - evalScene(fragCoord - float2(0.0, eps))
                );
                float gradLen = length(grad);
                float2 n = gradLen > 0.0001 ? (grad / gradLen) : float2(0.0, -1.0);

                float refH = max(btnLensPx.x, 0.0);
                float refA = max(btnLensPx.y, 0.0);
                float2 refractedUv = fragCoord;
                float2 caOffset = float2(0.0);
                float caMag = 0.0;
                if (refractionScale > 0.001 && refH >= 0.75 && refA >= 0.75) {
                    float h = clamp(-d / max(refH, 0.0001), 0.0, 1.0);
                    float t = 1.0 - h;
                    float dome = 1.0 - sqrt(max(0.0, 1.0 - t * t));
                    float disp = dome * refA * 0.58 * refractionScale;
                    refractedUv = fragCoord - n * disp;
                    caMag = min(disp * 0.10, 2.2 * density) * caScale;
                    caOffset = n * caMag;
                }

                half3 refracted;
                if (caMag <= 0.05) {
                    refracted = samplePremul(refractedUv, minUv, maxUv);
                } else {
                    half3 cR = samplePremul(refractedUv + caOffset, minUv, maxUv);
                    half3 cG = samplePremul(refractedUv, minUv, maxUv);
                    half3 cB = samplePremul(refractedUv - caOffset, minUv, maxUv);
                    refracted = half3(cR.r, cG.g, cB.b);
                }

                rgb = mix(refracted, half3(blendedTint.rgb), half(blendedTint.a));

                float sheenAmt = clamp(1.0 - topFrac, 0.0, 1.0) * (isDark > 0.5 ? 0.11 : 0.24) * sheenScale;
                rgb = mix(rgb, half3(1.0), half(sheenAmt));

                float rimW = max(1.0 * density, 1.0);
                float rimMask = smoothstep(-rimW - 0.55, -rimW * 0.20, d) *
                    (1.0 - smoothstep(-0.30, 0.45, d)) * railEdgeMask;
                float2 keyLight = float2(-0.7071, -0.7071);
                float primarySpec = pow(clamp(dot(n, keyLight), 0.0, 1.0), 1.5);
                float secondarySpec = pow(clamp(dot(n, -keyLight), 0.0, 1.0), 1.8);
                float effectiveRimAlpha = highlightAlpha * (0.22 + 0.78 * max(primarySpec, 0.62 * secondarySpec));
                if (isDark > 0.5) {
                    rgb = mix(rgb, half3(1.0), half(clamp(rimMask * effectiveRimAlpha * rimScale, 0.0, 0.92)));
                } else {
                    rgb = mix(rgb, half3(0.84, 0.86, 0.90), half(clamp(rimMask * 0.36 * rimScale, 0.0, 1.0)));
                    rgb = mix(rgb, half3(1.0), half(clamp(rimMask * effectiveRimAlpha * rimScale, 0.0, 0.95)));
                }
            }
        }

        float alpha = (1.0 - smoothstep(-0.75, 0.75, d)) * contactMask;
        float finalAlpha = alpha + shadowAlpha * (1.0 - alpha);
        return half4(rgb * half(alpha), half(finalAlpha));
    }
"""

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal fun createMetaballSdfShader(): RuntimeShader? =
    runCatching { RuntimeShader(METABALL_SDF_AGSL) }.getOrNull()

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal fun buildMetaballRenderEffect(
    shader: RuntimeShader,
    packed: PackedMetaballUniforms,
    slotTints: FloatArray,
    density: Float,
    isDark: Boolean,
    layerWidth: Float,
    layerHeight: Float,
    metaballEnabled: Boolean = true,
    refractionScale: Float = 1f,
    caScale: Float = 1f,
    rimScale: Float = 1f,
    shadowScale: Float = 1f,
    sheenScale: Float = 1f,
    btnLensHeightPx: Float = 14f * density,
    btnLensAmountPx: Float = 26f * density,
    railLensHeightPx: Float = 0f,
    railLensAmountPx: Float = 0f,
    hasRailSlot: Boolean = false,
    highlightAlpha: Float = if (isDark) 0.85f else 0.95f,
    railHighlightTop: Float = if (isDark) 0.58f else 0.88f,
    railHighlightBottom: Float = if (isDark) 0.16f else 0.28f,
    railExtraBlurPx: Float = 0f,
    railGlowScale: Float = 0f,
    surfaceMode: Int = METABALL_SURFACE_LIQUID
): RenderEffect {
    val anyMerging = if (metaballEnabled && hasAnyMergingPair(packed, density)) 1 else 0
    shader.setIntUniform("count", packed.count)
    shader.setIntUniform("anyMerging", anyMerging)
    shader.setFloatUniform(
        "s0",
        packed.s0.centerX,
        packed.s0.centerY,
        packed.s0.halfWidth,
        packed.s0.halfHeight
    )
    shader.setFloatUniform(
        "s1",
        packed.s1.centerX,
        packed.s1.centerY,
        packed.s1.halfWidth,
        packed.s1.halfHeight
    )
    shader.setFloatUniform(
        "s2",
        packed.s2.centerX,
        packed.s2.centerY,
        packed.s2.halfWidth,
        packed.s2.halfHeight
    )
    shader.setFloatUniform(
        "s3",
        packed.s3.centerX,
        packed.s3.centerY,
        packed.s3.halfWidth,
        packed.s3.halfHeight
    )
    shader.setFloatUniform(
        "s4",
        packed.s4.centerX,
        packed.s4.centerY,
        packed.s4.halfWidth,
        packed.s4.halfHeight
    )
    shader.setFloatUniform("t0", slotTints[0], slotTints[1], slotTints[2], slotTints[3])
    shader.setFloatUniform("t1", slotTints[4], slotTints[5], slotTints[6], slotTints[7])
    shader.setFloatUniform("t2", slotTints[8], slotTints[9], slotTints[10], slotTints[11])
    shader.setFloatUniform("t3", slotTints[12], slotTints[13], slotTints[14], slotTints[15])
    if (slotTints.size >= 20) {
        shader.setFloatUniform("t4", slotTints[16], slotTints[17], slotTints[18], slotTints[19])
    } else {
        shader.setFloatUniform("t4", slotTints[0], slotTints[1], slotTints[2], slotTints[3])
    }
    shader.setFloatUniform(
        "rad",
        packed.s0.radius,
        packed.s1.radius,
        packed.s2.radius,
        packed.s3.radius
    )
    shader.setFloatUniform("rad4", packed.s4.radius)
    shader.setFloatUniform("density", density)
    shader.setFloatUniform("isDark", if (isDark) 1f else 0f)
    shader.setFloatUniform("layerSize", layerWidth, layerHeight)
    shader.setFloatUniform("refractionScale", refractionScale)
    shader.setFloatUniform("caScale", caScale)
    shader.setFloatUniform("rimScale", rimScale)
    shader.setFloatUniform("shadowScale", shadowScale)
    shader.setFloatUniform("sheenScale", sheenScale)
    shader.setFloatUniform("btnLensPx", btnLensHeightPx, btnLensAmountPx)
    shader.setIntUniform("hasRailSlot", if (hasRailSlot) 1 else 0)
    shader.setFloatUniform("highlightAlpha", highlightAlpha)
    shader.setIntUniform("surfaceMode", surfaceMode)
    return android.graphics.RenderEffect
        .createRuntimeShaderEffect(shader, "content")
        .asComposeRenderEffect()
}

/* -------------------------------------------------------------------------- *
 * Pure JVM-Testable SDF & Drag Physics Engine
 * -------------------------------------------------------------------------- */

enum class MetaballShapeKind {
    Circle,
    RoundedPill
}

@Immutable
data class MetaballSlotInput(
    val centerX: Float,
    val centerY: Float,
    val halfWidth: Float,
    val halfHeight: Float,
    val cornerRadius: Float
)

@Immutable
data class PackedMetaballSlot(
    val centerX: Float = 0f,
    val centerY: Float = 0f,
    val halfWidth: Float = 0f,
    val halfHeight: Float = 0f,
    val radius: Float = 0f
)

@Immutable
data class PackedMetaballUniforms(
    val count: Int,
    val s0: PackedMetaballSlot = PackedMetaballSlot(),
    val s1: PackedMetaballSlot = PackedMetaballSlot(),
    val s2: PackedMetaballSlot = PackedMetaballSlot(),
    val s3: PackedMetaballSlot = PackedMetaballSlot(),
    val s4: PackedMetaballSlot = PackedMetaballSlot()
)

/** Signed distance to an axis-aligned rounded box centered at `(cx, cy)` — mirrors AGSL `sdRoundBox`. */
fun computeSdfRoundBox(
    px: Float,
    py: Float,
    cx: Float,
    cy: Float,
    halfWidth: Float,
    halfHeight: Float,
    radius: Float
): Float {
    val hw = halfWidth.coerceAtLeast(0f)
    val hh = halfHeight.coerceAtLeast(0f)
    val cr = min(radius.coerceAtLeast(0f), min(hw, hh))
    val qx = abs(px - cx) - hw + cr
    val qy = abs(py - cy) - hh + cr
    val inner = min(max(qx, qy), 0f)
    val outer = hypot(max(qx, 0f), max(qy, 0f))
    return inner + outer - cr
}

/** Polynomial smooth-minimum `smin` — mirrors AGSL `smin` (bridge forms when gap <= 0.5 * k). */
fun computeSdfSmoothMin(a: Float, b: Float, k: Float): Float {
    val safeK = max(k, 0.0001f)
    val h = (0.5f + 0.5f * (b - a) / safeK).coerceIn(0f, 1f)
    return (b + (a - b) * h) - safeK * h * (1f - h)
}

private fun computeRoundedBoxEdgeGap(
    ax: Float,
    ay: Float,
    ahw: Float,
    ahh: Float,
    ar: Float,
    bx: Float,
    by: Float,
    bhw: Float,
    bhh: Float,
    br: Float
): Float {
    val innerAx = max(ahw - ar, 0f)
    val innerAy = max(ahh - ar, 0f)
    val innerBx = max(bhw - br, 0f)
    val innerBy = max(bhh - br, 0f)
    val dx = max(abs(ax - bx) - (innerAx + innerBx), 0f)
    val dy = max(abs(ay - by) - (innerAy + innerBy), 0f)
    return hypot(dx, dy) - (ar + br)
}

/**
 * Exact rounded-box / circle-circle / pill-circle boundary edge gap between slots [a] and [b]
 * — mirrors AGSL `pairEdgeGap`. Negative values indicate boundary overlap.
 */
fun computePairEdgeGap(a: PackedMetaballSlot, b: PackedMetaballSlot): Float =
    computeRoundedBoxEdgeGap(
        ax = a.centerX,
        ay = a.centerY,
        ahw = a.halfWidth,
        ahh = a.halfHeight,
        ar = a.radius,
        bx = b.centerX,
        by = b.centerY,
        bhw = b.halfWidth,
        bhh = b.halfHeight,
        br = b.radius
    )

/**
 * Exact Euclidean edge-to-edge distance between a circle and a vertical capsule
 * (`sdVerticalCapsule(circleCenter, capsuleCenter, halfW, halfH) - circleRadius`),
 * mathematically identical to [computePairEdgeGap] when `capsule.radius == capsule.halfWidth`.
 */
internal fun computeVerticalCapsuleCircleEdgeGap(
    circleCx: Float,
    circleCy: Float,
    circleRadius: Float,
    capsuleCx: Float,
    capsuleCy: Float,
    capsuleHalfW: Float,
    capsuleHalfH: Float
): Float {
    val segHalf = max(capsuleHalfH - capsuleHalfW, 0f)
    val dx = circleCx - capsuleCx
    val dy = (circleCy - capsuleCy) - (circleCy - capsuleCy).coerceIn(-segHalf, segHalf)
    return hypot(dx, dy) - (capsuleHalfW + circleRadius)
}

/**
 * Per-pair metaball smooth-min radius `k` in pixels — strictly `0f` when `edgeGap >= 6.dp`,
 * smoothly ramping up to `20.dp` at `8.dp` overlap — mirrors AGSL `computePairK`.
 */
fun computePairMetaballK(
    a: PackedMetaballSlot,
    b: PackedMetaballSlot,
    density: Float
): Float {
    if (density <= 0f) return 0f
    val edgeGap = computePairEdgeGap(a, b)
    val lo = -METABALL_PAIR_OVERLAP_FULL_K_DP * density
    val hi = METABALL_DEFAULT_MERGE_THRESHOLD_DP * density
    val u = ((edgeGap - lo) / (hi - lo)).coerceIn(0f, 1f)
    val smooth = u * u * (3f - 2f * u)
    return (1f - smooth) * (METABALL_MAX_PAIR_K_DP * density)
}

private fun hasAnyMergingPair(packed: PackedMetaballUniforms, density: Float): Boolean {
    if (packed.count < 2 || density <= 0f) return false
    val thresholdPx = METABALL_DEFAULT_MERGE_THRESHOLD_DP * density
    if (computePairEdgeGap(packed.s0, packed.s1) <= thresholdPx) return true
    if (packed.count >= 3) {
        if (computePairEdgeGap(packed.s0, packed.s2) <= thresholdPx) return true
        if (computePairEdgeGap(packed.s1, packed.s2) <= thresholdPx) return true
    }
    if (packed.count >= 4) {
        if (computePairEdgeGap(packed.s0, packed.s3) <= thresholdPx) return true
        if (computePairEdgeGap(packed.s1, packed.s3) <= thresholdPx) return true
        if (computePairEdgeGap(packed.s2, packed.s3) <= thresholdPx) return true
    }
    if (packed.count >= 5) {
        if (computePairEdgeGap(packed.s0, packed.s4) <= thresholdPx) return true
        if (computePairEdgeGap(packed.s1, packed.s4) <= thresholdPx) return true
        if (computePairEdgeGap(packed.s2, packed.s4) <= thresholdPx) return true
        if (computePairEdgeGap(packed.s3, packed.s4) <= thresholdPx) return true
    }
    return false
}

private fun evalPairBlendSdf(
    da: Float,
    db: Float,
    a: PackedMetaballSlot,
    b: PackedMetaballSlot,
    density: Float
): Float {
    val k = computePairMetaballK(a, b, density)
    return if (k > 0.001f) computeSdfSmoothMin(da, db, k) else min(da, db)
}

/** Pure JVM mirror of AGSL `evalScene` across up to 4 unrolled SDF slots with per-pair proximity merging. */
fun evalMetaballSceneSdf(
    px: Float,
    py: Float,
    uniforms: PackedMetaballUniforms,
    density: Float,
    metaballEnabled: Boolean = true
): Float {
    if (uniforms.count <= 0) return 100000f
    val s0 = uniforms.s0
    val d0 = computeSdfRoundBox(
        px = px,
        py = py,
        cx = s0.centerX,
        cy = s0.centerY,
        halfWidth = s0.halfWidth,
        halfHeight = s0.halfHeight,
        radius = s0.radius
    )
    var d = d0
    if (!metaballEnabled || !hasAnyMergingPair(uniforms, density)) {
        if (uniforms.count >= 2) {
            val s1 = uniforms.s1
            d = min(
                d,
                computeSdfRoundBox(px, py, s1.centerX, s1.centerY, s1.halfWidth, s1.halfHeight, s1.radius)
            )
            if (uniforms.count >= 3) {
                val s2 = uniforms.s2
                d = min(
                    d,
                    computeSdfRoundBox(px, py, s2.centerX, s2.centerY, s2.halfWidth, s2.halfHeight, s2.radius)
                )
                if (uniforms.count >= 4) {
                    val s3 = uniforms.s3
                    d = min(
                        d,
                        computeSdfRoundBox(px, py, s3.centerX, s3.centerY, s3.halfWidth, s3.halfHeight, s3.radius)
                    )
                    if (uniforms.count >= 5) {
                        val s4 = uniforms.s4
                        d = min(
                            d,
                            computeSdfRoundBox(px, py, s4.centerX, s4.centerY, s4.halfWidth, s4.halfHeight, s4.radius)
                        )
                    }
                }
            }
        }
        return d
    }
    if (uniforms.count >= 2) {
        val s1 = uniforms.s1
        val d1 = computeSdfRoundBox(
            px = px,
            py = py,
            cx = s1.centerX,
            cy = s1.centerY,
            halfWidth = s1.halfWidth,
            halfHeight = s1.halfHeight,
            radius = s1.radius
        )
        d = min(d, evalPairBlendSdf(d0, d1, s0, s1, density))
        if (uniforms.count >= 3) {
            val s2 = uniforms.s2
            val d2 = computeSdfRoundBox(
                px = px,
                py = py,
                cx = s2.centerX,
                cy = s2.centerY,
                halfWidth = s2.halfWidth,
                halfHeight = s2.halfHeight,
                radius = s2.radius
            )
            d = min(d, evalPairBlendSdf(d0, d2, s0, s2, density))
            d = min(d, evalPairBlendSdf(d1, d2, s1, s2, density))
            if (uniforms.count >= 4) {
                val s3 = uniforms.s3
                val d3 = computeSdfRoundBox(
                    px = px,
                    py = py,
                    cx = s3.centerX,
                    cy = s3.centerY,
                    halfWidth = s3.halfWidth,
                    halfHeight = s3.halfHeight,
                    radius = s3.radius
                )
                d = min(d, evalPairBlendSdf(d0, d3, s0, s3, density))
                d = min(d, evalPairBlendSdf(d1, d3, s1, s3, density))
                d = min(d, evalPairBlendSdf(d2, d3, s2, s3, density))
                if (uniforms.count >= 5) {
                    val s4 = uniforms.s4
                    val d4 = computeSdfRoundBox(
                        px = px,
                        py = py,
                        cx = s4.centerX,
                        cy = s4.centerY,
                        halfWidth = s4.halfWidth,
                        halfHeight = s4.halfHeight,
                        radius = s4.radius
                    )
                    d = min(d, evalPairBlendSdf(d0, d4, s0, s4, density))
                    d = min(d, evalPairBlendSdf(d1, d4, s1, s4, density))
                    d = min(d, evalPairBlendSdf(d2, d4, s2, s4, density))
                    d = min(d, evalPairBlendSdf(d3, d4, s3, s4, density))
                }
            }
        }
    }
    return d
}

/** Packs up to 5 live member geometries into padded-layer coordinates for the AGSL uniforms. */
fun packMetaballUniforms(
    slots: List<MetaballSlotInput>,
    padPx: Float
): PackedMetaballUniforms {
    val count = slots.size.coerceIn(0, METABALL_MAX_SLOTS)
    fun slotAt(index: Int): PackedMetaballSlot {
        if (index >= count) return PackedMetaballSlot()
        val s = slots[index]
        val hw = s.halfWidth.coerceAtLeast(0.5f)
        val hh = s.halfHeight.coerceAtLeast(0.5f)
        val r = min(s.cornerRadius.coerceAtLeast(0f), min(hw, hh))
        return PackedMetaballSlot(
            centerX = s.centerX + padPx,
            centerY = s.centerY + padPx,
            halfWidth = hw,
            halfHeight = hh,
            radius = r
        )
    }
    return PackedMetaballUniforms(
        count = count,
        s0 = slotAt(0),
        s1 = slotAt(1),
        s2 = slotAt(2),
        s3 = slotAt(3),
        s4 = slotAt(4)
    )
}

/** Nonlinear asymptotic finger-tracking displacement using `tanh`. */
fun computeElasticDragOffset(
    rawDx: Float,
    rawDy: Float,
    maxDisplacementPx: Float,
    dragScalePx: Float
): Offset {
    val rawDist = hypot(rawDx, rawDy)
    if (rawDist <= 0.5f || maxDisplacementPx <= 0f || dragScalePx <= 0f) return Offset.Zero
    val displaced = maxDisplacementPx * tanh(rawDist / dragScalePx)
    return Offset((rawDx / rawDist) * displaced, (rawDy / rawDist) * displaced)
}

/** Smooth neighbor magnetic yield toward a dragged sibling, tapering over [maxDistPx]. */
fun computeMagneticAttraction(
    ownCenter: Offset,
    neighborCenter: Offset,
    neighborDragMagPx: Float,
    maxDragPx: Float,
    minPullPx: Float,
    maxPullPx: Float,
    maxDistPx: Float
): Offset {
    if (neighborDragMagPx <= 0.5f || maxDragPx <= 0f || maxDistPx <= 0f) return Offset.Zero
    val dx = neighborCenter.x - ownCenter.x
    val dy = neighborCenter.y - ownCenter.y
    val dist = hypot(dx, dy)
    if (dist <= 1f || dist >= maxDistPx) return Offset.Zero
    val pullNorm = (neighborDragMagPx / maxDragPx).coerceIn(0f, 1f)
    val distFactor = ((maxDistPx - dist) / maxDistPx).coerceIn(0f, 1f)
    val tug = (minPullPx + (maxPullPx - minPullPx) * distFactor) * pullNorm
    return Offset((dx / dist) * tug, (dy / dist) * tug)
}

private fun computeRectEdgeGap(aRect: Rect, bRect: Rect): Float {
    val aHw = aRect.width * 0.5f
    val aHh = aRect.height * 0.5f
    val aR = min(aHw, aHh)
    val bHw = bRect.width * 0.5f
    val bHh = bRect.height * 0.5f
    val bR = min(bHw, bHh)
    return computeRoundedBoxEdgeGap(
        ax = aRect.center.x,
        ay = aRect.center.y,
        ahw = aHw,
        ahh = aHh,
        ar = aR,
        bx = bRect.center.x,
        by = bRect.center.y,
        bhw = bHw,
        bhh = bHh,
        br = bR
    )
}

/* -------------------------------------------------------------------------- *
 * Live Animated Cluster State & Component Grouping
 * -------------------------------------------------------------------------- */

@Immutable
data class ComputedMemberPose(
    val tx: Float,
    val ty: Float,
    val sx: Float,
    val sy: Float,
    val liveRect: Rect,
    val cornerRadius: Float
)

@Stable
internal class MetaballMemberState(val key: String) {
    val offsetX: Animatable<Float, AnimationVector1D> = Animatable(0f)
    val offsetY: Animatable<Float, AnimationVector1D> = Animatable(0f)
    val pressScale: Animatable<Float, AnimationVector1D> = Animatable(1f)
    var isPressed by mutableStateOf(false)
    var restBoundsInGroup by mutableStateOf(Rect.Zero)
    var shapeKind by mutableStateOf(MetaballShapeKind.Circle)
    var surfaceColorOverride by mutableStateOf<Color?>(null)
    var blurRadiusOverride: Dp? = null
    var refractionHeightOverride: Dp? = null
    var refractionAmountOverride: Dp? = null
    var elevationOverride: Dp = 8.dp
    var activeAnimJob: Job? = null
    var memberCoordinates: LayoutCoordinates? = null
}

@Stable
internal class LiquidGlassMetaballGroupState {
    private val membersByKey = mutableStateMapOf<String, MetaballMemberState>()
    val orderedKeys = mutableStateListOf<String>()
    var groupCoordinates: LayoutCoordinates? = null
    @Volatile
    var overlayOpen: Boolean = false

    fun ensureMember(
        key: String,
        shapeKind: MetaballShapeKind,
        surfaceColorOverride: Color?
    ): MetaballMemberState {
        val existing = membersByKey[key]
        if (existing != null) {
            if (existing.shapeKind != shapeKind) existing.shapeKind = shapeKind
            if (existing.surfaceColorOverride != surfaceColorOverride) {
                existing.surfaceColorOverride = surfaceColorOverride
            }
            if (!orderedKeys.contains(key)) orderedKeys.add(key)
            return existing
        }
        val created = MetaballMemberState(key).apply {
            this.shapeKind = shapeKind
            this.surfaceColorOverride = surfaceColorOverride
        }
        membersByKey[key] = created
        orderedKeys.add(key)
        return created
    }

    fun unregister(key: String) {
        orderedKeys.remove(key)
        membersByKey.remove(key)?.let { m ->
            m.activeAnimJob?.cancel()
            m.activeAnimJob = null
            m.memberCoordinates = null
        }
    }

    fun updateGroupCoordinates(coords: LayoutCoordinates) {
        groupCoordinates = coords
        for (i in orderedKeys.indices) {
            recomputeMemberBounds(membersByKey[orderedKeys[i]])
        }
    }

    fun updateMemberBounds(key: String, memberCoords: LayoutCoordinates) {
        val member = membersByKey[key] ?: return
        member.memberCoordinates = memberCoords
        recomputeMemberBounds(member)
    }

    private fun recomputeMemberBounds(member: MetaballMemberState?) {
        member ?: return
        val group = groupCoordinates ?: return
        val memberCoords = member.memberCoordinates ?: return
        if (!group.isAttached || !memberCoords.isAttached) return
        val topLeft = group.localPositionOf(memberCoords, Offset.Zero)
        val nextRect = Rect(
            left = topLeft.x,
            top = topLeft.y,
            right = topLeft.x + memberCoords.size.width.toFloat(),
            bottom = topLeft.y + memberCoords.size.height.toFloat()
        )
        if (member.restBoundsInGroup != nextRect) {
            member.restBoundsInGroup = nextRect
        }
    }

    fun orderedActiveMembers(): List<MetaballMemberState> {
        return orderedKeys.mapNotNull { key ->
            val m = membersByKey[key]
            if (m != null && m.restBoundsInGroup.width > 1f && m.restBoundsInGroup.height > 1f) m else null
        }.sortedBy { it.restBoundsInGroup.left }.take(METABALL_MAX_SLOTS)
    }

    fun isAnyMemberActive(): Boolean {
        for (i in orderedKeys.indices) {
            val m = membersByKey[orderedKeys[i]] ?: continue
            if (m.isPressed) return true
            if (m.offsetX.isRunning || m.offsetY.isRunning || m.pressScale.isRunning) return true
            if (abs(m.offsetX.value) > 0.25f ||
                abs(m.offsetY.value) > 0.25f ||
                abs(m.pressScale.value - 1f) > 0.002f
            ) {
                return true
            }
        }
        return false
    }

    fun isAnyMemberDragging(): Boolean {
        for (i in orderedKeys.indices) {
            val m = membersByKey[orderedKeys[i]] ?: continue
            if (m.offsetX.isRunning || m.offsetY.isRunning) return true
            if (abs(m.offsetX.value) > 0.5f || abs(m.offsetY.value) > 0.5f) {
                return true
            }
        }
        return false
    }

    suspend fun snapAllToRest() {
        val snapshot = orderedKeys.mapNotNull { membersByKey[it] }
        for (i in snapshot.indices) {
            val m = snapshot[i]
            m.isPressed = false
            m.activeAnimJob?.cancel()
            m.activeAnimJob = null
            m.offsetX.snapTo(0f)
            m.offsetY.snapTo(0f)
            m.pressScale.snapTo(1f)
        }
    }

    fun computePose(
        member: MetaballMemberState,
        allMembers: List<MetaballMemberState>,
        maxDisplacementPx: Float,
        minMagneticPullPx: Float,
        maxMagneticPullPx: Float,
        mergeThresholdPx: Float,
        metaballEnabled: Boolean = true
    ): ComputedMemberPose {
        val rest = member.restBoundsInGroup
        val ownDx = member.offsetX.value
        val ownDy = member.offsetY.value

        var magX = 0f
        var magY = 0f
        if (metaballEnabled && rest.width > 1f && rest.height > 1f) {
            val ownCenter = Offset(rest.center.x + ownDx, rest.center.y + ownDy)
            val ownLiveRect = rest.translate(ownDx, ownDy)
            for (i in allMembers.indices) {
                val neighbor = allMembers[i]
                if (neighbor === member) continue
                val nRest = neighbor.restBoundsInGroup
                if (nRest.width <= 1f || nRest.height <= 1f) continue
                val nDx = neighbor.offsetX.value
                val nDy = neighbor.offsetY.value
                val nMag = hypot(nDx, nDy)
                if (nMag <= 0.5f) continue

                val nCenter = Offset(nRest.center.x + nDx, nRest.center.y + nDy)
                val edgeGap = computeRectEdgeGap(ownLiveRect, nRest.translate(nDx, nDy))
                if (edgeGap < mergeThresholdPx) {
                    val pullNorm = (nMag / maxDisplacementPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
                    val distFactor =
                        ((mergeThresholdPx - edgeGap) / mergeThresholdPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
                    val tug = (minMagneticPullPx + (maxMagneticPullPx - minMagneticPullPx) * distFactor) * pullNorm
                    val vx = nCenter.x - ownCenter.x
                    val vy = nCenter.y - ownCenter.y
                    val vLen = hypot(vx, vy).coerceAtLeast(1f)
                    magX += (vx / vLen) * tug
                    magY += (vy / vLen) * tug
                }
            }
        }

        val tx = ownDx + magX
        val ty = ownDy + magY
        val baseScale = member.pressScale.value
        val totalDist = hypot(tx, ty)
        val pullNorm = if (maxDisplacementPx > 0f) (totalDist / maxDisplacementPx).coerceIn(0f, 1f) else 0f
        val (sx, sy) = if (totalDist > 0.25f && pullNorm > 0f && member.shapeKind == MetaballShapeKind.Circle) {
            val ux = abs(tx) / totalDist
            val uy = abs(ty) / totalDist
            val axisBias = ux * ux - uy * uy
            val stretch = pullNorm * 0.08f
            (baseScale * (1f + stretch * axisBias)) to (baseScale * (1f - stretch * axisBias))
        } else {
            baseScale to baseScale
        }

        val cx = rest.center.x + tx
        val cy = rest.center.y + ty
        val halfW = rest.width * 0.5f * sx
        val halfH = rest.height * 0.5f * sy
        val liveRect = Rect(cx - halfW, cy - halfH, cx + halfW, cy + halfH)
        val cornerRadius = min(halfW, halfH)
        return ComputedMemberPose(
            tx = tx,
            ty = ty,
            sx = sx,
            sy = sy,
            liveRect = liveRect,
            cornerRadius = cornerRadius
        )
    }
}

/* -------------------------------------------------------------------------- *
 * Public Composable Scope & LiquidGlassMetaballGroup Container
 * -------------------------------------------------------------------------- */

val LocalMetaballOverlayOpen = staticCompositionLocalOf { false }

interface LiquidGlassMetaballScope : RowScope {
    @Composable
    fun CircleMember(
        key: String,
        size: Dp,
        contentDescription: String,
        onClick: () -> Unit,
        modifier: Modifier = Modifier,
        draggable: Boolean = true,
        surfaceColor: Color? = null,
        blurRadius: Dp? = null,
        refractionHeight: Dp? = null,
        refractionAmount: Dp? = null,
        elevation: Dp = 8.dp,
        overlayBadge: (@Composable BoxScope.() -> Unit)? = null,
        content: @Composable BoxScope.() -> Unit
    )

    @Composable
    fun RoundedPillMember(
        key: String,
        modifier: Modifier = Modifier,
        height: Dp = 44.dp,
        draggable: Boolean = false,
        surfaceColor: Color? = null,
        blurRadius: Dp? = null,
        refractionHeight: Dp? = null,
        refractionAmount: Dp? = null,
        elevation: Dp = 10.dp,
        content: @Composable BoxScope.() -> Unit
    )
}

@Composable
fun LiquidGlassMetaballGroup(
    backdrop: Backdrop?,
    isGlassActive: Boolean = true,
    modifier: Modifier = Modifier,
    mergeThreshold: Dp = METABALL_DEFAULT_MERGE_THRESHOLD_DP.dp,
    maxDragDisplacement: Dp = 20.dp,
    dragScale: Dp = 30.dp,
    pressInflation: Float = 1.12f,
    minMagneticPull: Dp = 2.dp,
    maxMagneticPull: Dp = 4.dp,
    spacing: Dp = 10.dp,
    blurRadius: Dp = 1.5.dp,
    refractionHeight: Dp = 14.dp,
    refractionAmount: Dp = 26.dp,
    surfaceColor: Color? = null,
    highlightAlpha: Float? = null,
    shadowColor: Color? = null,
    isDarkGlass: Boolean? = null,
    isOverlayOpen: Boolean = LocalMetaballOverlayOpen.current,
    content: @Composable LiquidGlassMetaballScope.() -> Unit
) {
    val glassConfig = LocalLiquidGlassConfig.current
    val buttonsStyle = glassConfig.buttonsAndPillsStyle
    val interactiveDrag = glassConfig.interactiveDragEnabled
    val metaballContact = glassConfig.metaballContactEnabled
    val resolvedIsDark = isDarkGlass ?: LocalAppColors.current.isDark
    val density = LocalDensity.current
    val synced = resolveRoleSurfaceTuning(
        glassConfig = glassConfig,
        sectionStyle = buttonsStyle,
        role = GlassSurfaceRole.BUTTON_OR_PILL,
        isDark = resolvedIsDark
    )
    val mergeThresholdPx = with(density) { mergeThreshold.toPx() }
    val maxDisplacementPx = with(density) { maxDragDisplacement.toPx() }
    val dragScalePx = with(density) { dragScale.toPx() }
    val minPullPx = with(density) { minMagneticPull.toPx() }
    val maxPullPx = with(density) { maxMagneticPull.toPx() }

    val resolvedSurfaceColor = surfaceColor ?: if (resolvedIsDark) {
        Color.White.copy(alpha = 0.08f)
    } else {
        Color.White.copy(alpha = 0.18f)
    }
    val topSheenBrush = remember(resolvedIsDark) {
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = if (resolvedIsDark) 0.11f else 0.24f),
                Color.Transparent
            )
        )
    }
    val rimBrush = remember(resolvedIsDark) {
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = if (resolvedIsDark) 0.42f else 0.90f),
                Color.White.copy(alpha = if (resolvedIsDark) 0.10f else 0.26f)
            )
        )
    }

    val groupState = remember { LiquidGlassMetaballGroupState() }
    val parentLayoutDirection = LocalLayoutDirection.current
    groupState.overlayOpen = isOverlayOpen
    LaunchedEffect(isOverlayOpen) {
        groupState.overlayOpen = isOverlayOpen
        if (isOverlayOpen) {
            groupState.snapAllToRest()
        }
    }
    val useLiveBackdrop = backdrop != null && isGlassActive && buttonsStyle != GlassSurfaceStyle.SOLID

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(
            modifier = modifier
                .graphicsLayer { clip = false }
                .onPlaced { coords ->
                    groupState.updateGroupCoordinates(coords)
                }
        ) {
            // Layer 1: Unified single-pass glass layer expanded by 36.dp bleed on all 4 sides
            UnifiedMetaballGlassLayer(
                groupState = groupState,
                backdrop = backdrop,
                useLiveBackdrop = useLiveBackdrop,
                isOverlayOpen = isOverlayOpen,
                buttonsStyle = buttonsStyle,
                metaballEnabled = metaballContact,
                isDark = resolvedIsDark,
                maxDisplacementPx = maxDisplacementPx,
                minPullPx = minPullPx,
                maxPullPx = maxPullPx,
                mergeThresholdPx = mergeThresholdPx,
                blurRadius = blurRadius,
                refractionHeight = refractionHeight,
                refractionAmount = refractionAmount,
                highlightAlphaOverride = highlightAlpha,
                shadowColorOverride = shadowColor,
                defaultSurfaceColor = resolvedSurfaceColor,
                topSheenBrush = topSheenBrush,
                rimBrush = rimBrush,
                synced = synced,
                modifier = Modifier.matchParentSize()
            )

            // Layer 2: Unclipped foreground content layer (zero individual glass/borders/shadows)
            Row(
                modifier = Modifier.graphicsLayer { clip = false },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing)
            ) {
                val scope = remember(
                    this,
                    groupState,
                    maxDisplacementPx,
                    dragScalePx,
                    pressInflation,
                    resolvedIsDark,
                    minPullPx,
                    maxPullPx,
                    mergeThresholdPx,
                    interactiveDrag,
                    metaballContact,
                    isOverlayOpen,
                    parentLayoutDirection
                ) {
                    LiquidGlassMetaballScopeImpl(
                        rowScope = this,
                        groupState = groupState,
                        isDark = resolvedIsDark,
                        maxDisplacementPx = maxDisplacementPx,
                        dragScalePx = dragScalePx,
                        pressInflation = pressInflation,
                        minPullPx = minPullPx,
                        maxPullPx = maxPullPx,
                        mergeThresholdPx = mergeThresholdPx,
                        interactiveDrag = interactiveDrag,
                        metaballEnabled = metaballContact,
                        isOverlayOpen = isOverlayOpen,
                        contentLayoutDirection = parentLayoutDirection
                    )
                }
                scope.content()
            }
        }
    }
}

@Composable
private fun UnifiedMetaballGlassLayer(
    groupState: LiquidGlassMetaballGroupState,
    backdrop: Backdrop?,
    useLiveBackdrop: Boolean,
    isOverlayOpen: Boolean,
    buttonsStyle: GlassSurfaceStyle,
    metaballEnabled: Boolean,
    isDark: Boolean,
    maxDisplacementPx: Float,
    minPullPx: Float,
    maxPullPx: Float,
    mergeThresholdPx: Float,
    blurRadius: Dp,
    refractionHeight: Dp,
    refractionAmount: Dp,
    highlightAlphaOverride: Float?,
    shadowColorOverride: Color?,
    defaultSurfaceColor: Color,
    topSheenBrush: Brush,
    rimBrush: Brush,
    synced: ResolvedGlassSurfaceTuning? = null,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val bleedPxInt = with(density) { METABALL_BLEED_DP.toPx() }.roundToInt()

    // Expand glass layer symmetrically by 36.dp bleed on all 4 sides while reporting
    // unchanged Row layout bounds so dragged blobs, liquid necks, and shadows never clip.
    val expandedLayoutModifier = modifier.layout { measurable, constraints ->
        val extra = bleedPxInt * 2
        val w = (constraints.maxWidth + extra).coerceAtLeast(1)
        val h = (constraints.maxHeight + extra).coerceAtLeast(1)
        val placeable = measurable.measure(
            constraints.copy(minWidth = w, maxWidth = w, minHeight = h, maxHeight = h)
        )
        layout(constraints.maxWidth, constraints.maxHeight) {
            placeable.place(-bleedPxInt, -bleedPxInt)
        }
    }

    val canUseApi33UnifiedSdf = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        (buttonsStyle == GlassSurfaceStyle.SOLID || (useLiveBackdrop && backdrop != null))

    if (canUseApi33UnifiedSdf) {
        val shader = remember { createMetaballSdfShader() }
        if (shader != null) {
            val fallbackBackdropColor = if (isDark) Color.Black else Color.White
            val densityScale = density.density
            val padPx = bleedPxInt.toFloat()
            val slotsBuffer = remember { ArrayList<MetaballSlotInput>(METABALL_MAX_SLOTS) }
            val tintsBuffer = remember { FloatArray(METABALL_MAX_SLOTS * 4) }

            val idleTintColor = synced?.surfaceColor ?: defaultSurfaceColor
            val idleHighlightAlpha = highlightAlphaOverride ?: synced?.highlightAlpha ?: if (isDark) 0.85f else 0.95f
            val idleShadowColor = shadowColorOverride ?: synced?.shadowColor ?: Color.Black.copy(alpha = if (isDark) 0.26f else 0.14f)

            val frostedBaseTint = synced?.surfaceColor ?: if (isDark) {
                Color(0xFF262629).copy(alpha = 0.56f)
            } else {
                Color(0xFFF5F7FA).copy(alpha = 0.68f)
            }
            val solidBaseColor = synced?.surfaceColor ?: if (isDark) Color(0xFF2C2C2E) else Color.White
            val solidBorderColor = if (isDark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.10f)
            val solidShadowColor = synced?.shadowColor ?: Color.Black.copy(alpha = if (isDark) 0.30f else 0.13f)

            fun resolveFrostedTint(member: MetaballMemberState): Color {
                if (synced != null) return frostedBaseTint
                val ov = member.surfaceColorOverride
                return if (ov != null && ov.alpha >= 0.40f) ov else frostedBaseTint
            }

            fun resolveSolidFill(member: MetaballMemberState): Color {
                if (synced != null) return solidBaseColor.copy(alpha = 1f)
                return (member.surfaceColorOverride?.compositeOver(solidBaseColor) ?: solidBaseColor).copy(alpha = 1f)
            }

            // Per-member proximity merge gate across ALL 3 modes (`LIQUID_GLASS`, `FROSTED`,
            // `SOLID`): AGSL RuntimeShader mounts ONLY for members currently within
            // `mergeThreshold` (`6.dp`) of another member. Rest & free drag stay 100% native!
            val mergingKeys by remember(
                groupState,
                metaballEnabled,
                isOverlayOpen,
                maxDisplacementPx,
                minPullPx,
                maxPullPx,
                mergeThresholdPx
            ) {
                derivedStateOf {
                    if (!metaballEnabled || isOverlayOpen || !groupState.isAnyMemberDragging()) {
                        return@derivedStateOf emptySet<String>()
                    }
                    val allMembers = groupState.orderedActiveMembers()
                    if (allMembers.size < 2) return@derivedStateOf emptySet<String>()
                    val liveSlots = ArrayList<PackedMetaballSlot>(allMembers.size)
                    for (i in allMembers.indices) {
                        val pose = groupState.computePose(
                            member = allMembers[i],
                            allMembers = allMembers,
                            maxDisplacementPx = maxDisplacementPx,
                            minMagneticPullPx = minPullPx,
                            maxMagneticPullPx = maxPullPx,
                            mergeThresholdPx = mergeThresholdPx,
                            metaballEnabled = true
                        )
                        liveSlots.add(
                            PackedMetaballSlot(
                                centerX = pose.liveRect.center.x,
                                centerY = pose.liveRect.center.y,
                                halfWidth = pose.liveRect.width * 0.5f,
                                halfHeight = pose.liveRect.height * 0.5f,
                                radius = pose.cornerRadius
                            )
                        )
                    }
                    val merged = HashSet<String>(allMembers.size)
                    for (i in liveSlots.indices) {
                        for (j in i + 1 until liveSlots.size) {
                            if (computePairEdgeGap(liveSlots[i], liveSlots[j]) <= mergeThresholdPx) {
                                merged.add(allMembers[i].key)
                                merged.add(allMembers[j].key)
                            }
                        }
                    }
                    merged
                }
            }

            val members = groupState.orderedActiveMembers()
            val nonMergingMembers = if (mergingKeys.isEmpty()) {
                members
            } else {
                members.filter { it.key !in mergingKeys }
            }

            // 1. Native layer for all resting & free-dragging (non-merging) members.
            if (nonMergingMembers.isNotEmpty()) {
                Layout(
                    modifier = modifier.graphicsLayer { clip = false },
                    content = {
                        for (i in nonMergingMembers.indices) {
                            val member = nonMergingMembers[i]
                            val memberElevation = member.elevationOverride
                            key(member.key) {
                                val poseMod = Modifier.graphicsLayer {
                                    clip = false
                                    if (isOverlayOpen || !groupState.isAnyMemberActive()) {
                                        translationX = 0f
                                        translationY = 0f
                                        scaleX = 1f
                                        scaleY = 1f
                                        return@graphicsLayer
                                    }
                                    val allMembers = groupState.orderedActiveMembers()
                                    val pose = groupState.computePose(
                                        member = member,
                                        allMembers = allMembers,
                                        maxDisplacementPx = maxDisplacementPx,
                                        minMagneticPullPx = minPullPx,
                                        maxMagneticPullPx = maxPullPx,
                                        mergeThresholdPx = mergeThresholdPx,
                                        metaballEnabled = metaballEnabled
                                    )
                                    translationX = pose.tx
                                    translationY = pose.ty
                                    scaleX = pose.sx
                                    scaleY = pose.sy
                                }
                                when (buttonsStyle) {
                                    GlassSurfaceStyle.SOLID -> {
                                        val memberFill = resolveSolidFill(member)
                                        Box(
                                            modifier = poseMod
                                                .then(
                                                    if (synced == null || synced.dropShadow) {
                                                        Modifier.shadow(
                                                            elevation = memberElevation,
                                                            shape = CircleShape,
                                                            clip = false,
                                                            ambientColor = solidShadowColor,
                                                            spotColor = solidShadowColor
                                                        )
                                                    } else {
                                                        Modifier
                                                    }
                                                )
                                                .clip(CircleShape)
                                                .background(memberFill)
                                                .then(
                                                    if (synced == null || synced.edgeHighlight) {
                                                        Modifier.border(0.75.dp, solidBorderColor, CircleShape)
                                                    } else {
                                                        Modifier
                                                    }
                                                )
                                        )
                                    }
                                    GlassSurfaceStyle.FROSTED -> {
                                        val memberBlurPx = with(density) {
                                            if (synced != null) {
                                                synced.blurRadiusDp.dp.toPx()
                                            } else {
                                                max(member.blurRadiusOverride ?: blurRadius, 12.dp).toPx()
                                            }
                                        }
                                        val memberFrostedTint = resolveFrostedTint(member)
                                        val frostedBoxMod = poseMod.drawBackdrop(
                                            backdrop = backdrop!!,
                                            shape = { CircleShape },
                                            effects = {
                                                if (synced == null || synced.vibrancy) {
                                                    vibrancy()
                                                }
                                                if (memberBlurPx > 0.5f) {
                                                    blur(memberBlurPx)
                                                }
                                            },
                                            highlight = { null },
                                            shadow = {
                                                if (synced == null || synced.dropShadow) {
                                                    Shadow(
                                                        radius = memberElevation,
                                                        offset = DpOffset(0.dp, 3.dp),
                                                        color = idleShadowColor
                                                    )
                                                } else {
                                                    null
                                                }
                                            },
                                            onDrawBackdrop = { drawBackdrop ->
                                                drawRect(fallbackBackdropColor)
                                                drawBackdrop()
                                            },
                                            onDrawSurface = {
                                                drawRect(memberFrostedTint)
                                                if (synced == null || synced.topSheen) {
                                                    drawRect(topSheenBrush)
                                                }
                                            }
                                        )
                                        Box(
                                            modifier = if (synced == null || synced.edgeHighlight) {
                                                frostedBoxMod.border(0.75.dp, rimBrush, CircleShape)
                                            } else {
                                                frostedBoxMod
                                            }
                                        )
                                    }
                                    GlassSurfaceStyle.LIQUID_GLASS -> {
                                        val memberBlurPx = with(density) {
                                            if (synced != null) {
                                                synced.blurRadiusDp.dp.toPx()
                                            } else {
                                                (member.blurRadiusOverride ?: blurRadius).toPx()
                                            }
                                        }
                                        val rawRefHeightPx = with(density) {
                                            (member.refractionHeightOverride ?: refractionHeight).toPx()
                                        }
                                        val rawRefAmountPx = with(density) {
                                            (member.refractionAmountOverride ?: refractionAmount).toPx()
                                        }
                                        Box(
                                            modifier = poseMod.drawBackdrop(
                                                backdrop = backdrop!!,
                                                shape = { CircleShape },
                                                effects = {
                                                    if (synced == null || synced.vibrancy) {
                                                        vibrancy()
                                                    }
                                                    if (memberBlurPx > 0.5f) {
                                                        blur(memberBlurPx)
                                                    }
                                                    if (synced != null) {
                                                        val (lensH, lensA) = synced.clampLensForSize(
                                                            minDimensionPx = size.minDimension,
                                                            density = densityScale
                                                        )
                                                        if (lensH >= 0.75f && lensA >= 0.75f) {
                                                            lens(
                                                                refractionHeight = lensH,
                                                                refractionAmount = lensA,
                                                                depthEffect = synced.depthEffect,
                                                                chromaticAberration = synced.chromaticAberration
                                                            )
                                                        }
                                                    } else {
                                                        val minDim = size.minDimension
                                                        val safeH = rawRefHeightPx.coerceAtMost(minDim * 0.32f)
                                                        val safeA = rawRefAmountPx.coerceAtMost(minDim * 0.56f)
                                                        if (safeH >= 0.75f && safeA >= 0.75f) {
                                                            lens(
                                                                refractionHeight = safeH,
                                                                refractionAmount = safeA,
                                                                depthEffect = true,
                                                                chromaticAberration = true
                                                            )
                                                        }
                                                    }
                                                },
                                                highlight = {
                                                    if (synced == null || synced.edgeHighlight) {
                                                        Highlight(
                                                            width = 0.85.dp,
                                                            alpha = idleHighlightAlpha,
                                                            style = HighlightStyle.Default
                                                        )
                                                    } else {
                                                        null
                                                    }
                                                },
                                                shadow = {
                                                    if (synced == null || synced.dropShadow) {
                                                        Shadow(
                                                            radius = memberElevation,
                                                            offset = DpOffset(0.dp, 3.dp),
                                                            color = idleShadowColor
                                                        )
                                                    } else {
                                                        null
                                                    }
                                                },
                                                onDrawBackdrop = { drawBackdrop ->
                                                    drawRect(fallbackBackdropColor)
                                                    drawBackdrop()
                                                },
                                                onDrawSurface = {
                                                    drawRect(if (synced != null) idleTintColor else (member.surfaceColorOverride ?: idleTintColor))
                                                    if (synced == null || synced.topSheen) {
                                                        drawRect(topSheenBrush)
                                                    }
                                                }
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }
                ) { measurables, constraints ->
                    val placed = ArrayList<Pair<Placeable, Rect>>(measurables.size)
                    for (i in measurables.indices) {
                        val member = nonMergingMembers.getOrNull(i) ?: continue
                        val r = member.restBoundsInGroup
                        val w = r.width.roundToInt().coerceAtLeast(1)
                        val h = r.height.roundToInt().coerceAtLeast(1)
                        val p = measurables[i].measure(Constraints.fixed(w, h))
                        if (r.width > 1f && r.height > 1f) {
                            placed.add(p to r)
                        }
                    }
                    val layoutW = if (constraints.hasBoundedWidth) constraints.maxWidth.coerceAtLeast(1) else 1
                    val layoutH = if (constraints.hasBoundedHeight) constraints.maxHeight.coerceAtLeast(1) else 1
                    layout(layoutW, layoutH) {
                        for (i in placed.indices) {
                            val (p, r) = placed[i]
                            p.place(r.left.roundToInt(), r.top.roundToInt())
                        }
                    }
                }
            }

            // 2. Unified AGSL SDF metaball layer ONLY for actively merging members (`>= 2`)
            // across ALL 3 modes (`LIQUID_GLASS`, `FROSTED`, `SOLID`), with ZERO GPU blur in `SOLID`.
            if (mergingKeys.size >= 2 && !isOverlayOpen) {
                val activeSurfaceMode = when (buttonsStyle) {
                    GlassSurfaceStyle.SOLID -> METABALL_SURFACE_SOLID
                    GlassSurfaceStyle.FROSTED -> METABALL_SURFACE_FROSTED
                    GlassSurfaceStyle.LIQUID_GLASS -> METABALL_SURFACE_LIQUID
                }
                val mergingMembers = members.filter { it.key in mergingKeys }
                val mergeBlurPx = when (buttonsStyle) {
                    GlassSurfaceStyle.SOLID -> 0f
                    GlassSurfaceStyle.FROSTED -> with(density) {
                        if (synced != null) {
                            synced.blurRadiusDp.dp.toPx()
                        } else {
                            max(mergingMembers.firstNotNullOfOrNull { it.blurRadiusOverride } ?: blurRadius, 12.dp).toPx()
                        }
                    }
                    GlassSurfaceStyle.LIQUID_GLASS -> with(density) {
                        if (synced != null) {
                            synced.blurRadiusDp.dp.toPx()
                        } else {
                            (mergingMembers.firstNotNullOfOrNull { it.blurRadiusOverride } ?: blurRadius).toPx()
                        }
                    }
                }
                val mergeRawRefHPx = with(density) {
                    (mergingMembers.firstNotNullOfOrNull { it.refractionHeightOverride } ?: refractionHeight).toPx()
                }
                val mergeRawRefAPx = with(density) {
                    (mergingMembers.firstNotNullOfOrNull { it.refractionAmountOverride } ?: refractionAmount).toPx()
                }
                val fallbackSlotTint = when (buttonsStyle) {
                    GlassSurfaceStyle.SOLID -> solidBaseColor.copy(alpha = 1f)
                    GlassSurfaceStyle.FROSTED -> frostedBaseTint
                    GlassSurfaceStyle.LIQUID_GLASS -> idleTintColor
                }
                Box(
                    modifier = expandedLayoutModifier.graphicsLayer {
                        clip = false
                        val allMembers = groupState.orderedActiveMembers()
                        val activeMerging = allMembers.filter { it.key in mergingKeys }
                        if (activeMerging.size < 2 || size.width <= 1f || size.height <= 1f) {
                            alpha = 0f
                            renderEffect = null
                            return@graphicsLayer
                        }
                        alpha = 1f
                        slotsBuffer.clear()
                        var minMemberDim = Float.MAX_VALUE
                        val slotLimit = minOf(activeMerging.size, METABALL_MAX_SLOTS)
                        for (i in 0 until METABALL_MAX_SLOTS) {
                            val baseIdx = i * 4
                            if (i < slotLimit) {
                                val member = activeMerging[i]
                                val pose = groupState.computePose(
                                    member = member,
                                    allMembers = allMembers,
                                    maxDisplacementPx = maxDisplacementPx,
                                    minMagneticPullPx = minPullPx,
                                    maxMagneticPullPx = maxPullPx,
                                    mergeThresholdPx = mergeThresholdPx,
                                    metaballEnabled = true
                                )
                                minMemberDim = minOf(minMemberDim, minOf(pose.liveRect.width, pose.liveRect.height))
                                slotsBuffer.add(
                                    MetaballSlotInput(
                                        centerX = pose.liveRect.center.x,
                                        centerY = pose.liveRect.center.y,
                                        halfWidth = pose.liveRect.width * 0.5f,
                                        halfHeight = pose.liveRect.height * 0.5f,
                                        cornerRadius = pose.cornerRadius
                                    )
                                )
                                val effectiveTint = when (buttonsStyle) {
                                    GlassSurfaceStyle.SOLID -> resolveSolidFill(member)
                                    GlassSurfaceStyle.FROSTED -> resolveFrostedTint(member)
                                    GlassSurfaceStyle.LIQUID_GLASS ->
                                        if (synced != null) idleTintColor else (member.surfaceColorOverride ?: idleTintColor)
                                }
                                tintsBuffer[baseIdx] = effectiveTint.red
                                tintsBuffer[baseIdx + 1] = effectiveTint.green
                                tintsBuffer[baseIdx + 2] = effectiveTint.blue
                                tintsBuffer[baseIdx + 3] = effectiveTint.alpha
                            } else {
                                tintsBuffer[baseIdx] = fallbackSlotTint.red
                                tintsBuffer[baseIdx + 1] = fallbackSlotTint.green
                                tintsBuffer[baseIdx + 2] = fallbackSlotTint.blue
                                tintsBuffer[baseIdx + 3] = fallbackSlotTint.alpha
                            }
                        }
                        val safeMinDim = if (minMemberDim < Float.MAX_VALUE) minMemberDim else 38f * densityScale
                        val (btnLensH, btnLensA) = if (activeSurfaceMode == METABALL_SURFACE_LIQUID) {
                            if (synced != null) {
                                synced.clampLensForSize(safeMinDim, densityScale)
                            } else {
                                mergeRawRefHPx.coerceAtMost(safeMinDim * 0.32f) to
                                    mergeRawRefAPx.coerceAtMost(safeMinDim * 0.56f)
                            }
                        } else {
                            0f to 0f
                        }
                        val packed = packMetaballUniforms(slotsBuffer, padPx)
                        renderEffect = buildMetaballRenderEffect(
                            shader = shader,
                            packed = packed,
                            slotTints = tintsBuffer,
                            density = densityScale,
                            isDark = isDark,
                            layerWidth = size.width,
                            layerHeight = size.height,
                            metaballEnabled = true,
                            refractionScale = if (activeSurfaceMode == METABALL_SURFACE_LIQUID && btnLensH >= 0.75f && btnLensA >= 0.75f) 1f else 0f,
                            caScale = if (activeSurfaceMode == METABALL_SURFACE_LIQUID) (synced?.agslCaScale ?: 1f) else 0f,
                            rimScale = synced?.agslRimScale ?: 1f,
                            shadowScale = synced?.agslShadowScale ?: 1f,
                            sheenScale = if (activeSurfaceMode == METABALL_SURFACE_SOLID) 0f else (synced?.agslSheenScale ?: 1f),
                            btnLensHeightPx = btnLensH,
                            btnLensAmountPx = btnLensA,
                            hasRailSlot = false,
                            highlightAlpha = idleHighlightAlpha,
                            surfaceMode = activeSurfaceMode
                        )
                    }
                ) {
                    if (activeSurfaceMode == METABALL_SURFACE_SOLID) {
                        // ZERO drawBackdrop, ZERO backdrop copy, ZERO GPU blur in SOLID mode;
                        // non-empty RenderNode draw guarantees RuntimeShaderEffect executes cleanly.
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .drawBehind { drawRect(Color.Black) }
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .drawBackdrop(
                                    backdrop = backdrop!!,
                                    shape = { RectangleShape },
                                    effects = {
                                        if (synced == null || synced.vibrancy) {
                                            vibrancy()
                                        }
                                        if (mergeBlurPx > 0.5f) {
                                            blur(mergeBlurPx)
                                        }
                                    },
                                    highlight = { null },
                                    shadow = { null },
                                    onDrawBackdrop = { drawBackdrop ->
                                        drawRect(fallbackBackdropColor)
                                        drawBackdrop()
                                    }
                                )
                        )
                    }
                }
            }
            return
        }
    }

    // Clean API < 33 / non-glass / SOLID fallback without RuntimeShader or backdrop copy
    val fallbackPath = remember { Path() }
    val memberPath = remember { Path() }
    val isSolid = buttonsStyle == GlassSurfaceStyle.SOLID
    val solidBorderColor = if (isDark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.10f)
    val frostedFallbackFill = if (isDark) {
        Color(0xFF262629).copy(alpha = 0.88f)
    } else {
        Color(0xFFF5F7FA).copy(alpha = 0.94f)
    }
    val solidShadowColor = Color.Black.copy(alpha = if (isDark) 0.22f else 0.08f)
    val glassFallbackShadowColor = Color.Black.copy(alpha = if (isDark) 0.30f else 0.12f)
    Canvas(modifier = expandedLayoutModifier) {
        val members = groupState.orderedActiveMembers()
        if (members.isEmpty()) return@Canvas

        val padOffset = bleedPxInt.toFloat()
        val poses = ArrayList<ComputedMemberPose>(members.size)
        for (i in members.indices) {
            poses.add(
                groupState.computePose(
                    member = members[i],
                    allMembers = members,
                    maxDisplacementPx = maxDisplacementPx,
                    minMagneticPullPx = minPullPx,
                    maxMagneticPullPx = maxPullPx,
                    mergeThresholdPx = mergeThresholdPx,
                    metaballEnabled = metaballEnabled
                )
            )
        }

        val overrideColor = members.firstNotNullOfOrNull { it.surfaceColorOverride }
        val fillColor = if (isSolid) {
            val solidBase = if (isDark) Color(0xFF2C2C2E) else Color.White
            overrideColor?.compositeOver(solidBase) ?: solidBase
        } else {
            overrideColor?.compositeOver(frostedFallbackFill) ?: frostedFallbackFill
        }

        fallbackPath.reset()
        for (i in poses.indices) {
            val rect = poses[i].liveRect.translate(padOffset, padOffset)
            val r = poses[i].cornerRadius
            val rr = RoundRect(rect, CornerRadius(r, r))
            var hasCloseSibling = false
            if (metaballEnabled) {
                for (j in 0 until i) {
                    if (computeRectEdgeGap(poses[i].liveRect, poses[j].liveRect) <= mergeThresholdPx) {
                        hasCloseSibling = true
                        break
                    }
                }
            }
            if (i == 0 || !hasCloseSibling) {
                fallbackPath.addRoundRect(rr)
            } else {
                memberPath.reset()
                memberPath.addRoundRect(rr)
                fallbackPath.op(fallbackPath, memberPath, PathOperation.Union)
            }
        }

        if (isSolid) {
            translate(left = 0f, top = 1.5.dp.toPx()) {
                drawPath(path = fallbackPath, color = solidShadowColor)
            }
            drawPath(path = fallbackPath, color = fillColor)
            drawPath(
                path = fallbackPath,
                color = solidBorderColor,
                style = Stroke(width = 0.75.dp.toPx())
            )
        } else {
            translate(left = 0f, top = 2.dp.toPx()) {
                drawPath(path = fallbackPath, color = glassFallbackShadowColor)
            }
            drawPath(path = fallbackPath, color = fillColor)
            drawPath(path = fallbackPath, brush = topSheenBrush)
            drawPath(
                path = fallbackPath,
                brush = rimBrush,
                style = Stroke(width = 1.dp.toPx())
            )
        }
    }
}

private class LiquidGlassMetaballScopeImpl(
    private val rowScope: RowScope,
    private val groupState: LiquidGlassMetaballGroupState,
    private val isDark: Boolean,
    private val maxDisplacementPx: Float,
    private val dragScalePx: Float,
    private val pressInflation: Float,
    private val minPullPx: Float,
    private val maxPullPx: Float,
    private val mergeThresholdPx: Float,
    private val interactiveDrag: Boolean,
    private val metaballEnabled: Boolean,
    private val isOverlayOpen: Boolean,
    private val contentLayoutDirection: LayoutDirection
) : LiquidGlassMetaballScope, RowScope by rowScope {

    @Composable
    override fun CircleMember(
        key: String,
        size: Dp,
        contentDescription: String,
        onClick: () -> Unit,
        modifier: Modifier,
        draggable: Boolean,
        surfaceColor: Color?,
        blurRadius: Dp?,
        refractionHeight: Dp?,
        refractionAmount: Dp?,
        elevation: Dp,
        overlayBadge: (@Composable BoxScope.() -> Unit)?,
        content: @Composable BoxScope.() -> Unit
    ) {
        MetaballCircleMemberBody(
            groupState = this.groupState,
            isDark = this.isDark,
            maxDisplacementPx = this.maxDisplacementPx,
            dragScalePx = this.dragScalePx,
            pressInflation = this.pressInflation,
            minPullPx = this.minPullPx,
            maxPullPx = this.maxPullPx,
            mergeThresholdPx = this.mergeThresholdPx,
            metaballEnabled = this.metaballEnabled,
            isOverlayOpen = this.isOverlayOpen,
            contentLayoutDirection = this.contentLayoutDirection,
            key = key,
            size = size,
            contentDescription = contentDescription,
            onClick = onClick,
            modifier = modifier,
            draggable = draggable && this.interactiveDrag,
            surfaceColor = surfaceColor,
            blurRadius = blurRadius,
            refractionHeight = refractionHeight,
            refractionAmount = refractionAmount,
            elevation = elevation,
            overlayBadge = overlayBadge,
            content = content
        )
    }

    @Composable
    override fun RoundedPillMember(
        key: String,
        modifier: Modifier,
        height: Dp,
        draggable: Boolean,
        surfaceColor: Color?,
        blurRadius: Dp?,
        refractionHeight: Dp?,
        refractionAmount: Dp?,
        elevation: Dp,
        content: @Composable BoxScope.() -> Unit
    ) {
        MetaballRoundedPillMemberBody(
            groupState = this.groupState,
            maxDisplacementPx = this.maxDisplacementPx,
            dragScalePx = this.dragScalePx,
            minPullPx = this.minPullPx,
            maxPullPx = this.maxPullPx,
            mergeThresholdPx = this.mergeThresholdPx,
            metaballEnabled = this.metaballEnabled,
            isOverlayOpen = this.isOverlayOpen,
            contentLayoutDirection = this.contentLayoutDirection,
            key = key,
            modifier = modifier,
            height = height,
            draggable = draggable && this.interactiveDrag,
            surfaceColor = surfaceColor,
            blurRadius = blurRadius,
            refractionHeight = refractionHeight,
            refractionAmount = refractionAmount,
            elevation = elevation,
            content = content
        )
    }
}

@Composable
private fun MetaballCircleMemberBody(
    groupState: LiquidGlassMetaballGroupState,
    isDark: Boolean,
    maxDisplacementPx: Float,
    dragScalePx: Float,
    pressInflation: Float,
    minPullPx: Float,
    maxPullPx: Float,
    mergeThresholdPx: Float,
    metaballEnabled: Boolean,
    isOverlayOpen: Boolean,
    contentLayoutDirection: LayoutDirection,
    key: String,
    size: Dp,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier,
    draggable: Boolean,
    surfaceColor: Color?,
    blurRadius: Dp?,
    refractionHeight: Dp?,
    refractionAmount: Dp?,
    elevation: Dp,
    overlayBadge: (@Composable BoxScope.() -> Unit)?,
    content: @Composable BoxScope.() -> Unit
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val currentOnClick by rememberUpdatedState(onClick)
    val currentOverlayOpen by rememberUpdatedState(isOverlayOpen)

    val member = remember(key) {
        groupState.ensureMember(key, MetaballShapeKind.Circle, surfaceColor)
    }
    member.shapeKind = MetaballShapeKind.Circle
    member.surfaceColorOverride = surfaceColor
    member.blurRadiusOverride = blurRadius
    member.refractionHeightOverride = refractionHeight
    member.refractionAmountOverride = refractionAmount
    member.elevationOverride = elevation
    DisposableEffect(key) {
        onDispose { groupState.unregister(key) }
    }
    LaunchedEffect(draggable, member) {
        if (!draggable) {
            member.offsetX.snapTo(0f)
            member.offsetY.snapTo(0f)
        }
    }

    val sizePx = with(density) { size.toPx() }
    val hitSlopPx = with(density) { 18.dp.toPx() }
    val maxClickDragPx = with(density) { 20.dp.toPx() }

    val gestureModifier = if (draggable) {
        Modifier.pointerInput(member, sizePx, maxDisplacementPx, dragScalePx) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                down.consume()
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                member.isPressed = true
                member.activeAnimJob?.cancel()
                member.activeAnimJob = scope.launch {
                    member.pressScale.animateTo(
                        targetValue = pressInflation,
                        animationSpec = spring(dampingRatio = 0.58f, stiffness = 540f)
                    )
                }

                var lastPos = down.position
                var releasedCleanly = false
                var isDragging = false
                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val change = event.changes.firstOrNull { it.id == down.id }
                            ?: event.changes.firstOrNull()
                        if (change == null || !change.pressed) {
                            if (change != null) {
                                lastPos = change.position
                                change.consume()
                                releasedCleanly = true
                            }
                            break
                        }
                        change.consume()

                        lastPos = change.position
                        val rawDx = lastPos.x - down.position.x
                        val rawDy = lastPos.y - down.position.y
                        val rawDist = hypot(rawDx, rawDy)

                        if (!isDragging && rawDist > viewConfiguration.touchSlop) {
                            isDragging = true
                        }
                        if (isDragging) {
                            val excess = (rawDist - viewConfiguration.touchSlop).coerceAtLeast(0f)
                            val invDist = if (rawDist > 0.001f) 1f / rawDist else 0f
                            val target = computeElasticDragOffset(
                                rawDx = rawDx * invDist * excess,
                                rawDy = rawDy * invDist * excess,
                                maxDisplacementPx = maxDisplacementPx,
                                dragScalePx = dragScalePx
                            )
                            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                member.offsetX.snapTo(target.x)
                                member.offsetY.snapTo(target.y)
                            }
                        }
                    }
                } finally {
                    member.isPressed = false
                    member.activeAnimJob?.cancel()
                    member.activeAnimJob = null
                    if (!releasedCleanly || currentOverlayOpen || groupState.overlayOpen) {
                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                            member.pressScale.snapTo(1f)
                            member.offsetX.snapTo(0f)
                            member.offsetY.snapTo(0f)
                        }
                    } else {
                        member.activeAnimJob = scope.launch {
                            val releaseSpring = spring<Float>(
                                dampingRatio = 0.58f,
                                stiffness = 360f
                            )
                            launch { member.pressScale.animateTo(1f, releaseSpring) }
                            launch { member.offsetX.animateTo(0f, releaseSpring) }
                            launch { member.offsetY.animateTo(0f, releaseSpring) }
                        }
                    }
                }

                if (releasedCleanly) {
                    val withinBounds = lastPos.x >= -hitSlopPx &&
                        lastPos.x <= sizePx + hitSlopPx &&
                        lastPos.y >= -hitSlopPx &&
                        lastPos.y <= sizePx + hitSlopPx
                    val dragDist = hypot(lastPos.x - down.position.x, lastPos.y - down.position.y)
                    if (withinBounds && dragDist <= maxClickDragPx) {
                        currentOnClick()
                    }
                }
            }
        }
    } else {
        Modifier.pointerInput(member, sizePx) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                down.consume()
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                member.isPressed = true
                member.activeAnimJob?.cancel()
                member.activeAnimJob = scope.launch {
                    member.pressScale.animateTo(
                        targetValue = 0.94f,
                        animationSpec = spring(dampingRatio = 0.62f, stiffness = 540f)
                    )
                }

                var lastPos = down.position
                var releasedCleanly = false
                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val change = event.changes.firstOrNull { it.id == down.id }
                            ?: event.changes.firstOrNull()
                        if (change == null || !change.pressed) {
                            if (change != null) {
                                lastPos = change.position
                                change.consume()
                                releasedCleanly = true
                            }
                            break
                        }
                        change.consume()
                        lastPos = change.position
                    }
                } finally {
                    member.isPressed = false
                    member.activeAnimJob?.cancel()
                    member.activeAnimJob = null
                    if (!releasedCleanly || currentOverlayOpen || groupState.overlayOpen) {
                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                            member.pressScale.snapTo(1f)
                            member.offsetX.snapTo(0f)
                            member.offsetY.snapTo(0f)
                        }
                    } else {
                        member.activeAnimJob = scope.launch {
                            member.pressScale.animateTo(
                                targetValue = 1f,
                                animationSpec = spring(dampingRatio = 0.62f, stiffness = 420f)
                            )
                        }
                    }
                }

                if (releasedCleanly) {
                    val withinBounds = lastPos.x >= -hitSlopPx &&
                        lastPos.x <= sizePx + hitSlopPx &&
                        lastPos.y >= -hitSlopPx &&
                        lastPos.y <= sizePx + hitSlopPx
                    val dragDist = hypot(lastPos.x - down.position.x, lastPos.y - down.position.y)
                    if (withinBounds && dragDist <= viewConfiguration.touchSlop) {
                        currentOnClick()
                    }
                }
            }
        }
    }

    Box(
        modifier = modifier
            .size(size)
            .zIndex(if (member.isPressed) 1f else 0f)
            .graphicsLayer { clip = false }
            .onPlaced { coords ->
                groupState.updateMemberBounds(key, coords)
            }
            .semantics(mergeDescendants = true) {
                role = Role.Button
                this.contentDescription = contentDescription
                onClick(label = contentDescription) {
                    currentOnClick()
                    true
                }
            }
            .then(gestureModifier),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer {
                    clip = false
                    if (currentOverlayOpen || !groupState.isAnyMemberActive()) {
                        translationX = 0f
                        translationY = 0f
                        scaleX = 1f
                        scaleY = 1f
                        return@graphicsLayer
                    }
                    val members = groupState.orderedActiveMembers()
                    val pose = groupState.computePose(
                        member = member,
                        allMembers = members,
                        maxDisplacementPx = maxDisplacementPx,
                        minMagneticPullPx = minPullPx,
                        maxMagneticPullPx = maxPullPx,
                        mergeThresholdPx = mergeThresholdPx,
                        metaballEnabled = metaballEnabled
                    )
                    translationX = pose.tx
                    translationY = pose.ty
                    scaleX = pose.sx
                    scaleY = pose.sy
                }
        ) {
            CompositionLocalProvider(LocalLayoutDirection provides contentLayoutDirection) {
                content()
                if (overlayBadge != null) {
                    overlayBadge()
                }
            }
        }
    }
}

@Composable
private fun MetaballRoundedPillMemberBody(
    groupState: LiquidGlassMetaballGroupState,
    maxDisplacementPx: Float,
    dragScalePx: Float,
    minPullPx: Float,
    maxPullPx: Float,
    mergeThresholdPx: Float,
    metaballEnabled: Boolean,
    isOverlayOpen: Boolean,
    contentLayoutDirection: LayoutDirection,
    key: String,
    modifier: Modifier,
    height: Dp,
    draggable: Boolean,
    surfaceColor: Color?,
    blurRadius: Dp?,
    refractionHeight: Dp?,
    refractionAmount: Dp?,
    elevation: Dp,
    content: @Composable BoxScope.() -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val currentOverlayOpen by rememberUpdatedState(isOverlayOpen)

    val member = remember(key) {
        groupState.ensureMember(key, MetaballShapeKind.RoundedPill, surfaceColor)
    }
    member.shapeKind = MetaballShapeKind.RoundedPill
    member.surfaceColorOverride = surfaceColor
    member.blurRadiusOverride = blurRadius
    member.refractionHeightOverride = refractionHeight
    member.refractionAmountOverride = refractionAmount
    member.elevationOverride = elevation
    DisposableEffect(key) {
        onDispose { groupState.unregister(key) }
    }
    LaunchedEffect(draggable, member) {
        if (!draggable) {
            member.offsetX.snapTo(0f)
            member.offsetY.snapTo(0f)
        }
    }

    val gestureModifier = if (draggable) {
        Modifier.pointerInput(member, maxDisplacementPx, dragScalePx) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                down.consume()
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                member.isPressed = true
                member.activeAnimJob?.cancel()
                member.activeAnimJob = scope.launch {
                    member.pressScale.animateTo(
                        targetValue = 1.03f,
                        animationSpec = spring(dampingRatio = 0.62f, stiffness = 520f)
                    )
                }
                var releasedCleanly = false
                var isDragging = false
                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val change = event.changes.firstOrNull { it.id == down.id }
                            ?: event.changes.firstOrNull()
                        if (change == null || !change.pressed) {
                            if (change != null) {
                                change.consume()
                                releasedCleanly = true
                            }
                            break
                        }
                        change.consume()
                        val rawDx = change.position.x - down.position.x
                        val rawDy = change.position.y - down.position.y
                        val rawDist = hypot(rawDx, rawDy)
                        if (!isDragging && rawDist > viewConfiguration.touchSlop) {
                            isDragging = true
                        }
                        if (isDragging) {
                            val excess = (rawDist - viewConfiguration.touchSlop).coerceAtLeast(0f)
                            val invDist = if (rawDist > 0.001f) 1f / rawDist else 0f
                            val target = computeElasticDragOffset(
                                rawDx = rawDx * invDist * excess,
                                rawDy = rawDy * invDist * excess,
                                maxDisplacementPx = maxDisplacementPx * 0.7f,
                                dragScalePx = dragScalePx
                            )
                            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                member.offsetX.snapTo(target.x)
                                member.offsetY.snapTo(target.y)
                            }
                        }
                    }
                } finally {
                    member.isPressed = false
                    member.activeAnimJob?.cancel()
                    member.activeAnimJob = null
                    if (!releasedCleanly || currentOverlayOpen || groupState.overlayOpen) {
                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                            member.pressScale.snapTo(1f)
                            member.offsetX.snapTo(0f)
                            member.offsetY.snapTo(0f)
                        }
                    } else {
                        member.activeAnimJob = scope.launch {
                            val releaseSpring = spring<Float>(
                                dampingRatio = 0.58f,
                                stiffness = 360f
                            )
                            launch { member.pressScale.animateTo(1f, releaseSpring) }
                            launch { member.offsetX.animateTo(0f, releaseSpring) }
                            launch { member.offsetY.animateTo(0f, releaseSpring) }
                        }
                    }
                }
            }
        }
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .height(height)
            .graphicsLayer { clip = false }
            .onPlaced { coords ->
                groupState.updateMemberBounds(key, coords)
            }
            .then(gestureModifier),
        propagateMinConstraints = true
    ) {
        Box(
            modifier = Modifier
                .height(height)
                .graphicsLayer {
                    clip = false
                    if (currentOverlayOpen || !groupState.isAnyMemberActive()) {
                        translationX = 0f
                        translationY = 0f
                        scaleX = 1f
                        scaleY = 1f
                        return@graphicsLayer
                    }
                    val members = groupState.orderedActiveMembers()
                    val pose = groupState.computePose(
                        member = member,
                        allMembers = members,
                        maxDisplacementPx = maxDisplacementPx,
                        minMagneticPullPx = minPullPx,
                        maxMagneticPullPx = maxPullPx,
                        mergeThresholdPx = mergeThresholdPx,
                        metaballEnabled = metaballEnabled
                    )
                    translationX = pose.tx
                    translationY = pose.ty
                    scaleX = pose.sx
                    scaleY = pose.sy
                }
                .clip(CircleShape),
            propagateMinConstraints = true
        ) {
            CompositionLocalProvider(LocalLayoutDirection provides contentLayoutDirection) {
                content()
            }
        }
    }
}

/* -------------------------------------------------------------------------- *
 * Exported Lightbox Top-Right Liquid Glass Metaball Cluster
 * -------------------------------------------------------------------------- */

/**
 * Top-right Liquid Glass control cluster (`Rotate` + `Close`) for `MediaPreviewLightbox`,
 * powered by [LiquidGlassMetaballGroup] so dragging either button melts both into one
 * unified refractive glass capsule.
 */
@Composable
fun LightboxTopControlsCluster(
    backdrop: Backdrop?,
    onRotate: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    isGlassActive: Boolean = true,
    iconTint: Color = Color.White,
    surfaceColor: Color = Color.White.copy(alpha = 0.14f)
) {
    val isDarkLightbox = iconTint.luminance() > 0.5f
    LiquidGlassMetaballGroup(
        backdrop = backdrop,
        isGlassActive = isGlassActive,
        spacing = 12.dp,
        surfaceColor = surfaceColor,
        isDarkGlass = isDarkLightbox,
        modifier = modifier
    ) {
        CircleMember(
            key = "lightbox_rotate",
            size = 40.dp,
            contentDescription = "Rotate",
            onClick = onRotate
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.RotateRight,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(20.dp)
            )
        }
        CircleMember(
            key = "lightbox_close",
            size = 40.dp,
            contentDescription = "Close",
            onClick = onClose
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(20.dp)
            )
        }
    }
}
