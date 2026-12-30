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

/**
 * Multi-pass GPU Super-Resolution & Old-Movie Remaster coordinator:
 *  1. [SrcDeblockGlEffect]          – Joint luma/chroma bilateral deblocking & compression clean at native SD resolution.
 *  2. [EdgeAdaptiveUpscaleGlEffect] – 12-tap EASU (Edge-Adaptive Spatial Upsampling) synthesizing smooth curved new
 *                                     sub-pixels along detected edge tangents with strict min4/max4 anti-ringing clamping.
 *  3. [LumaDetailAndToneGlEffect]   – Halo-free Luma-only RCAS micro-detail + hue-preserving luminance tone curve +
 *                                     skin-safe natural vibrance + anti-banding ordered dither + split compare.
 */
@UnstableApi
class HdRemasterGlEffect(
    initialSettings: VideoPictureSettings = VideoPictureSettings()
) : GlEffect {

    private val settingsRef = AtomicReference(initialSettings)
    private val pass1 = SrcDeblockGlEffect(settingsRef)
    private val pass2 = EdgeAdaptiveUpscaleGlEffect(settingsRef)
    private val pass3 = LumaDetailAndToneGlEffect(settingsRef)

    fun updateSettings(settings: VideoPictureSettings) {
        settingsRef.set(settings)
    }

    fun currentSettings(): VideoPictureSettings = settingsRef.get()

    fun buildEffects(): List<GlEffect> = listOf(pass1, pass2, pass3)

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean {
        return !settingsRef.get().needsGlPipeline
    }

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return LumaDetailAndToneShaderProgram(settingsRef)
    }
}

@UnstableApi
private class SrcDeblockGlEffect(
    private val settingsRef: AtomicReference<VideoPictureSettings>
) : GlEffect {
    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean {
        return !settingsRef.get().needsGlPipeline
    }

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return SrcDeblockShaderProgram(settingsRef)
    }
}

@UnstableApi
private class EdgeAdaptiveUpscaleGlEffect(
    private val settingsRef: AtomicReference<VideoPictureSettings>
) : GlEffect {
    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean {
        val s = settingsRef.get()
        return !(s.needsGlPipeline && s.upscale1080p && inputHeight < 1080 && inputWidth < 1920)
    }

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return EdgeAdaptiveUpscaleShaderProgram(settingsRef)
    }
}

@UnstableApi
private class LumaDetailAndToneGlEffect(
    private val settingsRef: AtomicReference<VideoPictureSettings>
) : GlEffect {
    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean {
        return !settingsRef.get().needsGlPipeline
    }

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return LumaDetailAndToneShaderProgram(settingsRef)
    }
}

private const val COMMON_QUAD_VERTEX_SHADER = """
    attribute vec4 aFramePosition;
    varying vec2 vTexSamplingCoord;
    void main() {
        gl_Position = aFramePosition;
        vTexSamplingCoord = aFramePosition.xy * 0.5 + 0.5;
    }
"""

private const val FRAG_PRECISION_HEADER = """
    #ifdef GL_FRAGMENT_PRECISION_HIGH
    precision highp float;
    #else
    precision mediump float;
    #endif
"""

/**
 * Pass 1: Joint Luma+Chroma Edge-Preserving Deblocking & Compression Clean at source SD resolution.
 */
@UnstableApi
private class SrcDeblockShaderProgram(
    private val settingsRef: AtomicReference<VideoPictureSettings>
) : BaseGlShaderProgram(false, 1) {

    private var glProgram: GlProgram? = null
    private var inputW: Int = 2
    private var inputH: Int = 2

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        inputW = inputWidth.coerceAtLeast(2)
        inputH = inputHeight.coerceAtLeast(2)
        return Size(inputW, inputH)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        val program = ensureProgram()
        val s = settingsRef.get()
        val invW = 1.0f / inputW.toFloat()
        val invH = 1.0f / inputH.toFloat()

        program.use()
        program.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
        program.setFloatsUniform("uTexelStep", floatArrayOf(invW, invH))
        program.setFloatsUniform("uHalfTexel", floatArrayOf(0.5f * invW, 0.5f * invH))
        program.setFloatUniform("uDenoise", s.denoise.coerceIn(0f, 1f))
        program.setFloatUniform("uSplitCompare", if (s.splitCompare) 1.0f else 0.0f)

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
        val program = GlProgram(COMMON_QUAD_VERTEX_SHADER, FRAGMENT_SHADER)
        program.setBufferAttribute(
            "aFramePosition",
            GlUtil.getNormalizedCoordinateBounds(),
            GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
        )
        glProgram = program
        return program
    }

    companion object {
        private val FRAGMENT_SHADER = FRAG_PRECISION_HEADER + """
            uniform sampler2D uTexSampler;
            uniform vec2 uTexelStep;
            uniform vec2 uHalfTexel;
            uniform float uDenoise;
            uniform float uSplitCompare;
            varying vec2 vTexSamplingCoord;

            float colorDist(vec3 a, vec3 b) {
                vec3 d = abs(a - b);
                return dot(d, vec3(0.35, 0.55, 0.30));
            }

            void main() {
                vec2 uv = clamp(vTexSamplingCoord, uHalfTexel, 1.0 - uHalfTexel);
                vec3 orig = texture2D(uTexSampler, uv).rgb;

                if (uDenoise <= 0.01 || (uSplitCompare > 0.5 && uv.x < 0.4975)) {
                    gl_FragColor = vec4(orig, 1.0);
                    return;
                }

                vec2 dx = vec2(uTexelStep.x, 0.0);
                vec2 dy = vec2(0.0, uTexelStep.y);
                vec2 minUv = uHalfTexel;
                vec2 maxUv = 1.0 - uHalfTexel;

                vec3 cN  = texture2D(uTexSampler, clamp(uv - dy, minUv, maxUv)).rgb;
                vec3 cS  = texture2D(uTexSampler, clamp(uv + dy, minUv, maxUv)).rgb;
                vec3 cW  = texture2D(uTexSampler, clamp(uv - dx, minUv, maxUv)).rgb;
                vec3 cE  = texture2D(uTexSampler, clamp(uv + dx, minUv, maxUv)).rgb;
                vec3 cNW = texture2D(uTexSampler, clamp(uv - dx - dy, minUv, maxUv)).rgb;
                vec3 cNE = texture2D(uTexSampler, clamp(uv + dx - dy, minUv, maxUv)).rgb;
                vec3 cSW = texture2D(uTexSampler, clamp(uv - dx + dy, minUv, maxUv)).rgb;
                vec3 cSE = texture2D(uTexSampler, clamp(uv + dx + dy, minUv, maxUv)).rgb;

                // Tight range sigma removes block/mosquito noise without blurring real edges
                float sigma = mix(34.0, 14.0, uDenoise);
                float w0 = 1.0;
                float w1 = exp(-colorDist(cN,  orig) * sigma);
                float w2 = exp(-colorDist(cS,  orig) * sigma);
                float w3 = exp(-colorDist(cW,  orig) * sigma);
                float w4 = exp(-colorDist(cE,  orig) * sigma);
                float w5 = 0.65 * exp(-colorDist(cNW, orig) * sigma);
                float w6 = 0.65 * exp(-colorDist(cNE, orig) * sigma);
                float w7 = 0.65 * exp(-colorDist(cSW, orig) * sigma);
                float w8 = 0.65 * exp(-colorDist(cSE, orig) * sigma);

                float wSum = w0 + w1 + w2 + w3 + w4 + w5 + w6 + w7 + w8;
                vec3 clean = (orig * w0 + cN * w1 + cS * w2 + cW * w3 + cE * w4 +
                              cNW * w5 + cNE * w6 + cSW * w7 + cSE * w8) / max(wSum, 0.0001);

                vec3 blended = mix(orig, clean, clamp(uDenoise * 0.85, 0.0, 0.9));
                gl_FragColor = vec4(blended, 1.0);
            }
        """
    }
}

/**
 * Pass 2: 12-Tap EASU (Edge-Adaptive Spatial Upsampling) Super-Resolution.
 * Computes local gradient structure tensor around the 2x2 neighborhood and rotates an elliptical
 * negative-lobe Lanczos filter along curved edges to synthesize new 1080p sub-pixels without jaggies
 * or ringing halos (strictly clamped inside the local 4-texel envelope [min4, max4]).
 */
@UnstableApi
private class EdgeAdaptiveUpscaleShaderProgram(
    private val settingsRef: AtomicReference<VideoPictureSettings>
) : BaseGlShaderProgram(false, 1) {

    private var glProgram: GlProgram? = null
    private var inputW: Int = 2
    private var inputH: Int = 2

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
        val invW = 1.0f / inputW.toFloat()
        val invH = 1.0f / inputH.toFloat()

        program.use()
        program.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
        program.setFloatsUniform("uInputSize", floatArrayOf(inputW.toFloat(), inputH.toFloat()))
        program.setFloatsUniform("uInvInputSize", floatArrayOf(invW, invH))
        program.setFloatsUniform("uHalfTexel", floatArrayOf(0.5f * invW, 0.5f * invH))
        program.setFloatUniform("uSplitCompare", if (s.splitCompare) 1.0f else 0.0f)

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
        val program = GlProgram(COMMON_QUAD_VERTEX_SHADER, FRAGMENT_SHADER)
        program.setBufferAttribute(
            "aFramePosition",
            GlUtil.getNormalizedCoordinateBounds(),
            GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
        )
        glProgram = program
        return program
    }

    companion object {
        private val FRAGMENT_SHADER = FRAG_PRECISION_HEADER + """
            uniform sampler2D uTexSampler;
            uniform vec2 uInputSize;
            uniform vec2 uInvInputSize;
            uniform vec2 uHalfTexel;
            uniform float uSplitCompare;
            varying vec2 vTexSamplingCoord;

            float getLuma(vec3 c) {
                return dot(c, vec3(0.299, 0.587, 0.114));
            }

            vec3 fetchTexel(vec2 ip, vec2 off) {
                vec2 coord = clamp((ip + off + 0.5) * uInvInputSize, uHalfTexel, 1.0 - uHalfTexel);
                return texture2D(uTexSampler, coord).rgb;
            }

            float easuWeight(vec2 off, vec2 pp, vec2 gradDir, vec2 tanDir, float scaleG, float scaleT) {
                vec2 d = off - pp;
                float dg = dot(d, gradDir) * scaleG;
                float dt = dot(d, tanDir) * scaleT;
                float d2 = min(dg * dg + dt * dt, 4.0);
                // FSR 1.0 clipped Lanczos-2 rational polynomial: w(0)=1, w(1)=0, gentle neg lobe, w(4)=0
                float a = 0.4 * d2 - 1.0;
                float b = 0.25 * d2 - 1.0;
                return (1.5625 * a * a - 0.5625) * (b * b);
            }

            void accumulateTensor(
                float gx, float gy, float w,
                inout vec2 tensor, inout float energy
            ) {
                // Double-angle structure tensor avoids 180-deg sign cancellation on thin lines
                float g2 = gx * gx + gy * gy;
                tensor.x += (gx * gx - gy * gy) * w;
                tensor.y += (2.0 * gx * gy) * w;
                energy += g2 * w;
            }

            void main() {
                vec2 uv = clamp(vTexSamplingCoord, vec2(0.0), vec2(1.0));
                if (uSplitCompare > 0.5 && uv.x < 0.4975) {
                    vec3 rawBilinear = texture2D(uTexSampler, clamp(uv, uHalfTexel, 1.0 - uHalfTexel)).rgb;
                    gl_FragColor = vec4(rawBilinear, 1.0);
                    return;
                }

                vec2 p = uv * uInputSize - 0.5;
                vec2 fp = floor(p);
                vec2 pp = p - fp;

                // 12-tap neighborhood centered on 2x2 cell (f, g, j, k)
                vec3 b = fetchTexel(fp, vec2( 0.0, -1.0));
                vec3 c = fetchTexel(fp, vec2( 1.0, -1.0));
                vec3 e = fetchTexel(fp, vec2(-1.0,  0.0));
                vec3 f = fetchTexel(fp, vec2( 0.0,  0.0));
                vec3 g = fetchTexel(fp, vec2( 1.0,  0.0));
                vec3 h = fetchTexel(fp, vec2( 2.0,  0.0));
                vec3 i = fetchTexel(fp, vec2(-1.0,  1.0));
                vec3 j = fetchTexel(fp, vec2( 0.0,  1.0));
                vec3 k = fetchTexel(fp, vec2( 1.0,  1.0));
                vec3 l = fetchTexel(fp, vec2( 2.0,  1.0));
                vec3 n = fetchTexel(fp, vec2( 0.0,  2.0));
                vec3 o = fetchTexel(fp, vec2( 1.0,  2.0));

                float lb = getLuma(b);
                float lc = getLuma(c);
                float le = getLuma(e);
                float lf = getLuma(f);
                float lg = getLuma(g);
                float lh = getLuma(h);
                float li = getLuma(i);
                float lj = getLuma(j);
                float lk = getLuma(k);
                float ll = getLuma(l);
                float ln = getLuma(n);
                float lo = getLuma(o);

                vec2 tensor = vec2(0.0);
                float energy = 0.0;
                float wf = (1.0 - pp.x) * (1.0 - pp.y);
                float wg = pp.x * (1.0 - pp.y);
                float wj = (1.0 - pp.x) * pp.y;
                float wk = pp.x * pp.y;

                accumulateTensor(0.5 * (lg - le), 0.5 * (lj - lb), wf, tensor, energy);
                accumulateTensor(0.5 * (lh - lf), 0.5 * (lk - lc), wg, tensor, energy);
                accumulateTensor(0.5 * (lk - li), 0.5 * (ln - lf), wj, tensor, energy);
                accumulateTensor(0.5 * (ll - lj), 0.5 * (lo - lg), wk, tensor, energy);

                float tLen = sqrt(dot(tensor, tensor));
                vec2 gradDir = vec2(1.0, 0.0);
                if (tLen > 0.00001) {
                    float cos2 = clamp(tensor.x / tLen, -1.0, 1.0);
                    gradDir.x = sqrt(max(0.5 * (1.0 + cos2), 0.0));
                    gradDir.y = sqrt(max(0.5 * (1.0 - cos2), 0.0)) * (tensor.y >= 0.0 ? 1.0 : -1.0);
                }
                vec2 tanDir = vec2(-gradDir.y, gradDir.x);

                float coherence = clamp(tLen / max(energy, 0.0001), 0.0, 1.0);
                float edgeMask = smoothstep(0.015, 0.12, sqrt(energy));
                float aniso = coherence * edgeMask;

                // Narrow across edge (prevent blur), stretch along edge (interpolate smooth curves)
                float scaleG = mix(1.0, 1.65, aniso);
                float scaleT = mix(1.0, 0.58, aniso);

                vec3 accum = vec3(0.0);
                float wSum = 0.0;
                float wt;

                wt = easuWeight(vec2( 0.0, -1.0), pp, gradDir, tanDir, scaleG, scaleT); accum += b * wt; wSum += wt;
                wt = easuWeight(vec2( 1.0, -1.0), pp, gradDir, tanDir, scaleG, scaleT); accum += c * wt; wSum += wt;
                wt = easuWeight(vec2(-1.0,  0.0), pp, gradDir, tanDir, scaleG, scaleT); accum += e * wt; wSum += wt;
                wt = easuWeight(vec2( 0.0,  0.0), pp, gradDir, tanDir, scaleG, scaleT); accum += f * wt; wSum += wt;
                wt = easuWeight(vec2( 1.0,  0.0), pp, gradDir, tanDir, scaleG, scaleT); accum += g * wt; wSum += wt;
                wt = easuWeight(vec2( 2.0,  0.0), pp, gradDir, tanDir, scaleG, scaleT); accum += h * wt; wSum += wt;
                wt = easuWeight(vec2(-1.0,  1.0), pp, gradDir, tanDir, scaleG, scaleT); accum += i * wt; wSum += wt;
                wt = easuWeight(vec2( 0.0,  1.0), pp, gradDir, tanDir, scaleG, scaleT); accum += j * wt; wSum += wt;
                wt = easuWeight(vec2( 1.0,  1.0), pp, gradDir, tanDir, scaleG, scaleT); accum += k * wt; wSum += wt;
                wt = easuWeight(vec2( 2.0,  1.0), pp, gradDir, tanDir, scaleG, scaleT); accum += l * wt; wSum += wt;
                wt = easuWeight(vec2( 0.0,  2.0), pp, gradDir, tanDir, scaleG, scaleT); accum += n * wt; wSum += wt;
                wt = easuWeight(vec2( 1.0,  2.0), pp, gradDir, tanDir, scaleG, scaleT); accum += o * wt; wSum += wt;

                // STRICT anti-ringing clamp to local 2x2 texel bounds -> ZERO edge halos or dark lines!
                vec3 min4 = min(min(f, g), min(j, k));
                vec3 max4 = max(max(f, g), max(j, k));
                vec3 result = clamp(accum / max(wSum, 0.0001), min4, max4);

                gl_FragColor = vec4(result, 1.0);
            }
        """
    }
}

/**
 * Pass 3: Luma-Only Halo-Free RCAS Micro-Detail + Hue-Preserving Luminance Contrast +
 *         Skin-Safe Natural Vibrance + Ordered Dither + Split-Compare Divider.
 */
@UnstableApi
private class LumaDetailAndToneShaderProgram(
    private val settingsRef: AtomicReference<VideoPictureSettings>
) : BaseGlShaderProgram(false, 1) {

    private var glProgram: GlProgram? = null
    private var curW: Int = 2
    private var curH: Int = 2

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        curW = inputWidth.coerceAtLeast(2)
        curH = inputHeight.coerceAtLeast(2)
        return Size(curW, curH)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        val program = ensureProgram()
        val s = settingsRef.get()
        val invW = 1.0f / curW.toFloat()
        val invH = 1.0f / curH.toFloat()

        program.use()
        program.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
        program.setFloatsUniform("uTexelStep", floatArrayOf(invW, invH))
        program.setFloatsUniform("uHalfTexel", floatArrayOf(0.5f * invW, 0.5f * invH))
        program.setFloatsUniform("uOutSize", floatArrayOf(curW.toFloat(), curH.toFloat()))
        program.setFloatUniform("uSharpness", s.sharpness.coerceIn(0f, 1f))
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
        val program = GlProgram(COMMON_QUAD_VERTEX_SHADER, FRAGMENT_SHADER)
        program.setBufferAttribute(
            "aFramePosition",
            GlUtil.getNormalizedCoordinateBounds(),
            GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
        )
        glProgram = program
        return program
    }

    companion object {
        private val FRAGMENT_SHADER = FRAG_PRECISION_HEADER + """
            uniform sampler2D uTexSampler;
            uniform vec2 uTexelStep;
            uniform vec2 uHalfTexel;
            uniform vec2 uOutSize;
            uniform float uSharpness;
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
                vec2 uv = clamp(vTexSamplingCoord, uHalfTexel, 1.0 - uHalfTexel);
                vec3 orig = texture2D(uTexSampler, uv).rgb;

                if (uSplitCompare > 0.5) {
                    if (uv.x < 0.4975) {
                        gl_FragColor = vec4(orig, 1.0);
                        return;
                    }
                    if (abs(uv.x - 0.5) <= 0.0022) {
                        gl_FragColor = vec4(0.22, 0.74, 0.97, 1.0);
                        return;
                    }
                }

                vec3 color = orig;

                // 1. Luma-Only Halo-Free RCAS Micro-Detail (zero colored fringe lines)
                if (uSharpness > 0.01) {
                    vec2 dx = vec2(uTexelStep.x * 1.35, 0.0);
                    vec2 dy = vec2(0.0, uTexelStep.y * 1.35);
                    vec2 minUv = uHalfTexel;
                    vec2 maxUv = 1.0 - uHalfTexel;

                    float y0 = getLuma(orig);
                    float yN = getLuma(texture2D(uTexSampler, clamp(uv - dy, minUv, maxUv)).rgb);
                    float yS = getLuma(texture2D(uTexSampler, clamp(uv + dy, minUv, maxUv)).rgb);
                    float yW = getLuma(texture2D(uTexSampler, clamp(uv - dx, minUv, maxUv)).rgb);
                    float yE = getLuma(texture2D(uTexSampler, clamp(uv + dx, minUv, maxUv)).rgb);

                    float minY = min(y0, min(min(yN, yS), min(yW, yE)));
                    float maxY = max(y0, max(max(yN, yS), max(yW, yE)));

                    float yBlur = 0.25 * (yN + yS + yW + yE);
                    float detail = y0 - yBlur;
                    // Ignore tiny micro-grain (< 0.008), pop genuine texture & detail edges
                    float cleanEdge = smoothstep(0.007, 0.04, abs(detail));
                    float ySharp = clamp(y0 + detail * (uSharpness * 0.65) * cleanEdge, minY, maxY);

                    if (y0 > 0.04) {
                        color = clamp(color * clamp(ySharp / y0, 0.78, 1.28), 0.0, 1.0);
                    } else {
                        color = clamp(color + vec3(ySharp - y0), 0.0, 1.0);
                    }
                }

                // 2. Hue-Preserving Shadow Dehaze & Filmic Luminance Curve (preserves exact skin hue!)
                float luma = getLuma(color);
                float hazePt = uBlackCrush * 0.032;
                float lumaDehazed = clamp((luma - hazePt) / max(1.0 - hazePt, 0.65), 0.0, 1.0);

                float lumaContrasted = clamp((lumaDehazed - 0.5) * mix(1.0, uContrast, 0.85) + 0.5, 0.0, 1.0);
                if (uContrast > 1.01) {
                    float sCurve = lumaDehazed * lumaDehazed * (3.0 - 2.0 * lumaDehazed);
                    float sMix = clamp((uContrast - 1.0) * 0.9, 0.0, 0.24);
                    lumaContrasted = mix(lumaContrasted, sCurve, sMix);
                }
                lumaContrasted = clamp(lumaContrasted * uBrightness, 0.0, 1.0);

                if (luma > 0.008) {
                    float lumaScale = clamp(lumaContrasted / luma, 0.0, 1.85);
                    color = clamp(color * lumaScale, 0.0, 1.0);
                } else {
                    color = clamp(color * uBrightness, 0.0, 1.0);
                }

                // 3. Skin-Protected Natural Vibrance & Saturation (no oversaturated orange/red faces)
                float maxCh = max(color.r, max(color.g, color.b));
                float minCh = min(color.r, min(color.g, color.b));
                float chSat = maxCh - minCh;

                float isSkin = smoothstep(0.0, 0.12, color.r - color.b) *
                               smoothstep(0.0, 0.06, color.r - color.g) *
                               (1.0 - smoothstep(0.16, 0.38, abs(color.g - mix(color.b, color.r, 0.48))));
                float skinDampen = mix(1.0, 0.35, clamp(isSkin, 0.0, 1.0));

                float effSat = 1.0 + (uSaturation - 1.0) * skinDampen;
                float vibSat = 1.0 + uVibrance * (1.0 - chSat) * 0.65 * skinDampen;
                float curLuma = getLuma(color);
                color = mix(vec3(curLuma), color, clamp(effSat * vibSat, 0.0, 1.55));
                color = clamp(color, 0.0, 1.0);

                // 4. Color Profile Finish
                if (uColorProfile > 3.5) {
                    // NOIR
                    float bw = getLuma(color);
                    bw = clamp((bw - 0.5) * 1.15 + 0.5, 0.0, 1.0);
                    color = vec3(bw);
                } else if (uColorProfile > 2.5) {
                    // NIGHT
                    color *= vec3(1.04, 0.97, 0.88);
                } else if (uColorProfile > 1.5) {
                    // VIVID
                    float lv = getLuma(color);
                    color = mix(vec3(lv), color, 1.12);
                } else if (uColorProfile > 0.5) {
                    // CINEMA
                    color = mix(color, color * vec3(1.02, 1.0, 0.97), 0.5);
                }

                // 5. Subtle 4x4 ordered dither to suppress 8-bit compression contour banding
                vec2 px = uv * uOutSize;
                float dither = fract(sin(dot(floor(px), vec2(12.9898, 78.233))) * 43758.5453) - 0.5;
                color = clamp(color + dither * (0.75 / 255.0), 0.0, 1.0);

                gl_FragColor = vec4(color, 1.0);
            }
        """
    }
}
