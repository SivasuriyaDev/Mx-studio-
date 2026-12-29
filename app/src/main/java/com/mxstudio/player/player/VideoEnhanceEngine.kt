package com.mxstudio.player.player

import android.content.Context
import android.opengl.GLES20
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import com.mxstudio.player.model.VideoColorProfile
import com.mxstudio.player.model.VideoPictureSettings
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt

/**
 * Pure resolution helper for aspect-preserving HD upscaling of SD / low-res streams.
 */
object VideoEnhanceMath {
    fun computeOutputDimensions(
        inputWidth: Int,
        inputHeight: Int,
        upscaleTo1080p: Boolean
    ): Pair<Int, Int> {
        val safeW = inputWidth.coerceAtLeast(2)
        val safeH = inputHeight.coerceAtLeast(2)
        if (!upscaleTo1080p || safeH >= 1080 || safeW >= 1920) {
            return makeEven(safeW) to makeEven(safeH)
        }
        val scaleByH = 1080f / safeH.toFloat()
        val scaleByW = 1920f / safeW.toFloat()
        val scale = minOf(scaleByH, scaleByW).coerceAtLeast(1f)
        val targetW = makeEven((safeW * scale).roundToInt().coerceIn(safeW, 1920))
        val targetH = makeEven((safeH * scale).roundToInt().coerceIn(safeH, 1080))
        return targetW to targetH
    }

    private fun makeEven(v: Int): Int = if (v % 2 == 0) v else (v + 1).coerceAtLeast(2)
}

@UnstableApi
class HdRemasterGlEffect(
    initialSettings: VideoPictureSettings = VideoPictureSettings()
) : GlEffect {

    private val settingsRef = AtomicReference(initialSettings)

    fun updateSettings(settings: VideoPictureSettings) {
        settingsRef.set(settings)
    }

    fun currentSettings(): VideoPictureSettings = settingsRef.get()

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean {
        val s = settingsRef.get()
        return !s.needsGlPipeline
    }

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return HdRemasterShaderProgram(settingsRef)
    }
}

@UnstableApi
private class HdRemasterShaderProgram(
    private val settingsRef: AtomicReference<VideoPictureSettings>
) : BaseGlShaderProgram(
    /* useHighPrecisionColorComponents = */ false,
    /* texturePoolCapacity = */ 1
) {
    private var glProgram: GlProgram? = null
    private var inputW: Int = 1
    private var inputH: Int = 1

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        inputW = inputWidth.coerceAtLeast(2)
        inputH = inputHeight.coerceAtLeast(2)
        val s = settingsRef.get()
        val (outW, outH) = VideoEnhanceMath.computeOutputDimensions(inputW, inputH, s.upscale1080p)
        return Size(outW, outH)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        val program = ensureProgram()
        val s = settingsRef.get()

        program.use()
        program.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
        program.setFloatsUniform(
            "uTexelStep",
            floatArrayOf(1.0f / inputW.toFloat(), 1.0f / inputH.toFloat())
        )
        program.setFloatUniform("uSharpness", s.sharpness.coerceIn(0f, 1f))
        program.setFloatUniform("uDenoise", s.denoise.coerceIn(0f, 1f))
        program.setFloatUniform("uContrast", s.contrast.coerceIn(0.6f, 1.6f))
        program.setFloatUniform("uBrightness", s.brightness.coerceIn(0.5f, 1.5f))
        program.setFloatUniform("uSaturation", s.saturation.coerceIn(0f, 1.8f))
        program.setFloatUniform("uBlackCrush", s.blackCrush.coerceIn(0f, 1f))
        program.setFloatUniform("uVibrance", s.vibrance.coerceIn(0f, 1f))
        program.setFloatUniform("uSplitCompare", if (s.splitCompare) 1.0f else 0.0f)
        val profileCode = when (s.profile) {
            VideoColorProfile.STANDARD -> 0.0f
            VideoColorProfile.CINEMA -> 1.0f
            VideoColorProfile.VIVID -> 2.0f
            VideoColorProfile.NIGHT -> 3.0f
            VideoColorProfile.NOIR -> 4.0f
        }
        program.setFloatUniform("uColorProfile", profileCode)

        program.bindAttributesAndUniforms()
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GlUtil.checkGlError()
    }

    override fun release() {
        super.release()
        runCatching { glProgram?.delete() }
        glProgram = null
    }

    private fun ensureProgram(): GlProgram {
        glProgram?.let { return it }
        val program = GlProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        program.setBufferAttribute(
            "aFramePosition",
            GlUtil.getNormalizedCoordinateBounds(),
            GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
        )
        glProgram = program
        return program
    }

    companion object {
        private const val VERTEX_SHADER = """
            attribute vec4 aFramePosition;
            varying vec2 vTexSamplingCoord;
            void main() {
                gl_Position = aFramePosition;
                vTexSamplingCoord = aFramePosition.xy * 0.5 + 0.5;
            }
        """

        private const val FRAGMENT_SHADER = """
            precision mediump float;
            uniform sampler2D uTexSampler;
            uniform vec2 uTexelStep;
            uniform float uSharpness;
            uniform float uDenoise;
            uniform float uContrast;
            uniform float uBrightness;
            uniform float uSaturation;
            uniform float uBlackCrush;
            uniform float uVibrance;
            uniform float uSplitCompare;
            uniform float uColorProfile;
            varying vec2 vTexSamplingCoord;

            float getLuma(vec3 c) {
                return dot(c, vec3(0.299, 0.587, 0.114));
            }

            void main() {
                vec2 uv = clamp(vTexSamplingCoord, vec2(0.0), vec2(1.0));
                vec3 orig = texture2D(uTexSampler, uv).rgb;

                if (uSplitCompare > 0.5 && uv.x < 0.498) {
                    gl_FragColor = vec4(orig, 1.0);
                    return;
                }
                if (uSplitCompare > 0.5 && abs(uv.x - 0.5) < 0.002) {
                    gl_FragColor = vec4(0.22, 0.74, 0.97, 1.0);
                    return;
                }

                vec2 dx = vec2(uTexelStep.x, 0.0);
                vec2 dy = vec2(0.0, uTexelStep.y);

                vec3 tc = texture2D(uTexSampler, clamp(uv - dy, vec2(0.0), vec2(1.0))).rgb;
                vec3 bc = texture2D(uTexSampler, clamp(uv + dy, vec2(0.0), vec2(1.0))).rgb;
                vec3 ml = texture2D(uTexSampler, clamp(uv - dx, vec2(0.0), vec2(1.0))).rgb;
                vec3 mr = texture2D(uTexSampler, clamp(uv + dx, vec2(0.0), vec2(1.0))).rgb;

                vec3 tl = texture2D(uTexSampler, clamp(uv - dx - dy, vec2(0.0), vec2(1.0))).rgb;
                vec3 tr = texture2D(uTexSampler, clamp(uv + dx - dy, vec2(0.0), vec2(1.0))).rgb;
                vec3 bl = texture2D(uTexSampler, clamp(uv - dx + dy, vec2(0.0), vec2(1.0))).rgb;
                vec3 br = texture2D(uTexSampler, clamp(uv + dx + dy, vec2(0.0), vec2(1.0))).rgb;

                vec3 baseColor = orig;

                // 1. Edge-preserving deblocking / compression noise smoother
                if (uDenoise > 0.01) {
                    float lc = getLuma(orig);
                    float sigma = mix(34.0, 14.0, uDenoise);
                    float w0 = 1.0;
                    float w1 = exp(-abs(getLuma(tc) - lc) * sigma);
                    float w2 = exp(-abs(getLuma(bc) - lc) * sigma);
                    float w3 = exp(-abs(getLuma(ml) - lc) * sigma);
                    float w4 = exp(-abs(getLuma(mr) - lc) * sigma);
                    float w5 = 0.7 * exp(-abs(getLuma(tl) - lc) * sigma);
                    float w6 = 0.7 * exp(-abs(getLuma(tr) - lc) * sigma);
                    float w7 = 0.7 * exp(-abs(getLuma(bl) - lc) * sigma);
                    float w8 = 0.7 * exp(-abs(getLuma(br) - lc) * sigma);
                    float wSum = w0 + w1 + w2 + w3 + w4 + w5 + w6 + w7 + w8;
                    vec3 denoised = (orig * w0 + tc * w1 + bc * w2 + ml * w3 + mr * w4 +
                                     tl * w5 + tr * w6 + bl * w7 + br * w8) / max(wSum, 0.0001);
                    baseColor = mix(orig, denoised, uDenoise * 0.88);
                }

                // 2. Contrast-Adaptive Super-Resolution Sharpening (halo-safe CAS)
                vec3 color = baseColor;
                if (uSharpness > 0.01) {
                    vec3 minCross = min(orig, min(min(tc, bc), min(ml, mr)));
                    vec3 maxCross = max(orig, max(max(tc, bc), max(ml, mr)));
                    vec3 minDiag = min(minCross, min(min(tl, tr), min(bl, br)));
                    vec3 maxDiag = max(maxCross, max(max(tl, tr), max(bl, br)));
                    vec3 minSoft = 0.5 * (minCross + minDiag);
                    vec3 maxSoft = 0.5 * (maxCross + maxDiag);

                    vec3 rcpMax = 1.0 / max(maxSoft, vec3(0.0001));
                    vec3 amp = clamp(min(minSoft, 1.0 - maxSoft) * rcpMax, vec3(0.0), vec3(1.0));
                    amp = sqrt(amp);

                    float peak = mix(-0.14, -0.42, uSharpness);
                    vec3 w = amp * peak;
                    vec3 sharp = (baseColor + (tc + bc + ml + mr) * w) / max(1.0 + 4.0 * w, vec3(0.15));

                    // Subtle micro-detail edge restore clamped cleanly to prevent ringing
                    vec3 blurCross = 0.25 * (tc + bc + ml + mr);
                    vec3 detail = baseColor - blurCross;
                    sharp = sharp + detail * (uSharpness * 0.45);
                    color = clamp(sharp, minSoft - vec3(0.05), maxSoft + vec3(0.05));
                }

                // 3. Washed-out black level crush & cinema S-curve contrast
                if (uBlackCrush > 0.01) {
                    float blackPt = uBlackCrush * 0.075;
                    color = clamp((color - vec3(blackPt)) / max(1.0 - blackPt * 1.15, 0.5), 0.0, 1.0);
                }

                color = (color - 0.5) * uContrast + 0.5;
                if (uContrast > 1.02) {
                    vec3 sCurve = color * color * (3.0 - 2.0 * clamp(color, 0.0, 1.0));
                    float sAmt = clamp((uContrast - 1.0) * 0.85, 0.0, 0.35);
                    color = mix(color, sCurve, sAmt);
                }
                color = clamp(color * uBrightness, 0.0, 1.0);

                // 4. Smart vibrance (boosts dull tones without oversaturating skin/reds) & saturation
                float maxCh = max(color.r, max(color.g, color.b));
                float minCh = min(color.r, min(color.g, color.b));
                float chSat = maxCh - minCh;
                float vibSat = 1.0 + uVibrance * (1.0 - chSat) * 0.9;
                float luma = getLuma(color);
                color = mix(vec3(luma), color, clamp(uSaturation * vibSat, 0.0, 2.0));

                // 5. Color profile finish
                if (uColorProfile > 3.5) {
                    // NOIR
                    float bw = getLuma(color);
                    bw = clamp((bw - 0.5) * 1.18 + 0.5, 0.0, 1.0);
                    color = vec3(bw);
                } else if (uColorProfile > 2.5) {
                    // NIGHT (warm comfort)
                    color *= vec3(1.05, 0.97, 0.86);
                } else if (uColorProfile > 1.5) {
                    // VIVID
                    float lv = getLuma(color);
                    color = mix(vec3(lv), color, 1.15);
                } else if (uColorProfile > 0.5) {
                    // CINEMA (subtle warm highlights, rich shadows)
                    color = mix(color, color * vec3(1.03, 1.0, 0.96), 0.6);
                }

                gl_FragColor = vec4(clamp(color, 0.0, 1.0), 1.0);
            }
        """
    }
}
