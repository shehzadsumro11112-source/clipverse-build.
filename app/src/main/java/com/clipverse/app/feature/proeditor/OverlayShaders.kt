@file:OptIn(UnstableApi::class)

package com.clipverse.app.feature.proeditor

import android.content.Context
import android.opengl.GLES20
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram

/**
 * One small GPU effect for an overlay video:
 *  - [mask]: 0 none, 1 circle / oval, 2 rounded corners  (pixels outside the shape become transparent)
 *  - [chroma]: HSV green-screen key (CapCut style): hue window + saturation / value ramps, up to 3 picked colours,
 *    spill suppression, edge clean-up (erosion / dilation + choke), blurred feather edge, shadow keep.
 * The SAME shader runs in the live preview and in the export (Media3 Transformer), so both look identical.
 */
data class OverlayFx(
    val mask: Int,
    val chroma: Boolean,
    val keys: List<Float>,        // 3 key colours as (H, S, V) triples, each 0..1 (unused picks repeat the first one)
    val keyCount: Int,            // how many of the 3 are really used (1..3)
    val similarity: Float,        // Intensity 0..1
    val smooth: Float,            // Feather edge 0..1 (blur of the matte)
    val shadow: Float,            // Shadow 0..1
    val clean: Float,             // Clean up edge 0..1 (erosion / dilation + choke)
    /** true in the PREVIEW: a TextureView blends premultiplied pictures, so the colour of a removed pixel must be 0 (else the green stays visible) */
    val premul: Boolean = false
) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram = OverlayFxProgram(this, useHdr)
}

/** RGB 0..1 -> (H, S, V) 0..1 */
private fun rgbToHsv(r: Float, g: Float, b: Float): Triple<Float, Float, Float> {
    val hsv = FloatArray(3)
    android.graphics.Color.RGBToHSV((r * 255f).toInt(), (g * 255f).toInt(), (b * 255f).toInt(), hsv)
    return Triple(hsv[0] / 360f, hsv[1], hsv[2])
}

/** The effect for an overlay, or null when it needs none. [withMask] = false leaves the mask to the caller (the preview). */
fun overlayFxFor(o: OverlayClip, withMask: Boolean, premul: Boolean = false): OverlayFx? {
    val mask = if (withMask) o.mask else 0
    if (mask == 0 && !o.chroma) return null
    // key colours: the points picked on the picture, or the Green / Blue / Red preset when nothing was picked
    val rgbs: List<Triple<Float, Float, Float>> = listOf(o.chromaC1, o.chromaC2, o.chromaC3).filter { it != 0 }.map {
        Triple(android.graphics.Color.red(it) / 255f, android.graphics.Color.green(it) / 255f, android.graphics.Color.blue(it) / 255f)
    }.ifEmpty {
        listOf(when (o.chromaKey) {
            1 -> Triple(0.05f, 0.25f, 0.95f)     // blue screen
            2 -> Triple(0.95f, 0.10f, 0.10f)     // red
            else -> Triple(0.05f, 0.80f, 0.15f)  // typical studio green
        })
    }
    val keys = ArrayList<Float>()
    for (i in 0 until 3) {
        val (r, g, b) = rgbs[if (i < rgbs.size) i else 0]
        val (h, s, v) = rgbToHsv(r, g, b)
        keys += h; keys += s; keys += v
    }
    return OverlayFx(mask, o.chroma, keys, rgbs.size.coerceIn(1, 3), o.chromaSim, o.chromaSmooth, o.chromaShadow, o.chromaClean, premul)
}

private const val VERTEX = """
attribute vec4 aFramePosition;
uniform mat4 uTransformationMatrix;
uniform mat4 uTexTransformationMatrix;
varying vec2 vTexSamplingCoord;
void main() {
  gl_Position = uTransformationMatrix * aFramePosition;
  vec4 texturePosition = vec4(aFramePosition.x * 0.5 + 0.5, aFramePosition.y * 0.5 + 0.5, 0.0, 1.0);
  vTexSamplingCoord = (uTexTransformationMatrix * texturePosition).xy;
}
"""

/**
 * The green-screen key, written ONCE and used by two shaders:
 *  - FRAGMENT below (export: an effect on the overlay clip; preview fallback)
 *  - BLEND_FRAGMENT in GlEffects.kt (preview: the overlay picture is keyed and mixed over the main video in the GPU)
 * The host shader must define  vec4 ckTex(vec2 uv)  = the picture at uv with STRAIGHT colour (rgb) and its alpha.
 * chromaKey() returns (colour after spill suppression, alpha of the pixel 0..1).
 */
internal const val CHROMA_GLSL = """
uniform vec3 uK0;       // key colours (H, S, V)
uniform vec3 uK1;
uniform vec3 uK2;
uniform float uKeyN;    // number of keys really used
uniform vec4 uP;        // intensity, feather, shadow, clean
uniform vec2 uCkPx;     // size of the keyed picture in pixels
vec4 ckTex(vec2 uv);

vec3 rgb2hsv(vec3 c) {
  vec4 K = vec4(0.0, -1.0 / 3.0, 2.0 / 3.0, -1.0);
  vec4 p = mix(vec4(c.bg, K.wz), vec4(c.gb, K.xy), step(c.b, c.g));
  vec4 q = mix(vec4(p.xyw, c.r), vec4(c.r, p.yzx), step(p.x, c.r));
  float d = q.x - min(q.w, q.y);
  float e = 1.0e-10;
  return vec3(abs(q.z + (q.w - q.y) / (6.0 * d + e)), d / (q.x + e), q.x);
}

// How much of this pixel is background for ONE key colour (0 = keep, 1 = remove).
// Hue window (circular) x saturation ramp x value ramp. A hair pixel that is part green has a lower saturation, so it
// is only PARTLY removed (soft alpha) instead of being cut hard: that keeps the hair.
float keyAmount(vec3 hsv, vec3 k) {
  float dh = abs(hsv.x - k.x);
  dh = min(dh, 1.0 - dh);
  float hTol  = 0.012 + 0.12 * uP.x;
  float hSoft = 0.020 + 0.06 * uP.x;
  float hueW = 1.0 - smoothstep(hTol, hTol + hSoft, dh);
  float sMin  = k.y * mix(0.40, 0.06, uP.x);
  float sFull = max(k.y * mix(0.85, 0.50, uP.x), sMin + 0.08);
  float satW = smoothstep(sMin, sFull, hsv.y);
  float valW = smoothstep(0.06, 0.22, hsv.z);       // near-black has no real hue: never key it
  return hueW * satW * valW;
}

// Background amount over all picked keys.
float removeAmount(vec3 rgb) {
  vec3 hsv = rgb2hsv(rgb);
  float r = keyAmount(hsv, uK0);
  if (uKeyN > 1.5) r = max(r, keyAmount(hsv, uK1));
  if (uKeyN > 2.5) r = max(r, keyAmount(hsv, uK2));
  return r;
}

// Matte at a picture position: 1 = keep, 0 = background.
float matteAt(vec2 uv) {
  return 1.0 - removeAmount(ckTex(uv).rgb);
}

// min / max / sum of the matte on a ring of 8 points (radius in pixels) = erosion / dilation / blur taps.
void ring(vec2 uv, float rPx, out float mn, out float mx, out float sm) {
  vec2 t = rPx / uCkPx;
  float a;
  mn = 1.0; mx = 0.0; sm = 0.0;
  a = matteAt(uv + vec2( 1.0,  0.0) * t); mn = min(mn, a); mx = max(mx, a); sm += a;
  a = matteAt(uv + vec2(-1.0,  0.0) * t); mn = min(mn, a); mx = max(mx, a); sm += a;
  a = matteAt(uv + vec2( 0.0,  1.0) * t); mn = min(mn, a); mx = max(mx, a); sm += a;
  a = matteAt(uv + vec2( 0.0, -1.0) * t); mn = min(mn, a); mx = max(mx, a); sm += a;
  a = matteAt(uv + vec2( 0.7071,  0.7071) * t); mn = min(mn, a); mx = max(mx, a); sm += a;
  a = matteAt(uv + vec2(-0.7071,  0.7071) * t); mn = min(mn, a); mx = max(mx, a); sm += a;
  a = matteAt(uv + vec2( 0.7071, -0.7071) * t); mn = min(mn, a); mx = max(mx, a); sm += a;
  a = matteAt(uv + vec2(-0.7071, -0.7071) * t); mn = min(mn, a); mx = max(mx, a); sm += a;
}

vec4 chromaKey(vec2 uv, vec3 rgb) {
  float scale = max(min(uCkPx.x, uCkPx.y) / 720.0, 0.5);   // same look at 540p, 720p, 1080p, 4K
  float feather = uP.y;
  float clean = uP.w;

  // 1) raw matte of this pixel
  float m0 = matteAt(uv);
  float m = m0;

  // 2) edge clean-up: erosion pulls the green fringe in and removes small green specks, a little dilation gives
  //    thin hair back; the same slider also chokes the matte (shifts the soft edge inward)
  if (clean > 0.001) {
    float mn; float mx; float sm;
    ring(uv, (1.0 + 2.0 * clean) * scale, mn, mx, sm);
    float shaped = mix(mn, mx, 0.25);
    m = mix(m0, shaped, clamp(clean * 1.5, 0.0, 1.0));
  }

  // 3) feather edge: blur of the matte (centre + 8 taps), radius grows with the slider
  if (feather > 0.001) {
    float mn; float mx; float sm;
    ring(uv, (0.5 + 7.0 * feather) * scale, mn, mx, sm);
    float blur = (m0 * 2.0 + sm) / 10.0;
    m = mix(m, blur, clamp(feather * 4.0, 0.0, 1.0));
  }
  if (clean > 0.001) {
    float k = clean * 0.25;
    m = clamp((m - k) / (1.0 - k), 0.0, 1.0);     // choke
  }

  // 4) nearest key of this pixel (for spill + shadow)
  vec3 hsv = rgb2hsv(rgb);
  vec3 kb = uK0;
  float dh = abs(hsv.x - uK0.x); dh = min(dh, 1.0 - dh);
  if (uKeyN > 1.5) { float d1 = abs(hsv.x - uK1.x); d1 = min(d1, 1.0 - d1); if (d1 < dh) { dh = d1; kb = uK1; } }
  if (uKeyN > 2.5) { float d2 = abs(hsv.x - uK2.x); d2 = min(d2, 1.0 - d2); if (d2 < dh) { dh = d2; kb = uK2; } }

  // 5) spill suppression: take the screen colour out of the kept pixels that lean towards the key hue
  //    (green / blue / red edge light on skin, hair, clothes). Pixels far from the key hue are not touched.
  float hTol = 0.012 + 0.12 * uP.x;
  float nearW = 1.0 - smoothstep(hTol * 1.5, hTol * 3.5 + 0.05, dh);
  if (nearW > 0.0 && m > 0.0) {
    vec3 oh = (kb.x > 0.1667 && kb.x < 0.5) ? vec3(0.0, 1.0, 0.0)
            : ((kb.x >= 0.5 && kb.x < 0.8333) ? vec3(0.0, 0.0, 1.0) : vec3(1.0, 0.0, 0.0));
    float dom = dot(rgb, oh);
    float other = dot(rgb, vec3(1.0) - oh) * 0.5;
    float spill = max(dom - other, 0.0);
    float amt = spill * nearW * mix(0.80, 1.0, clean);
    rgb = rgb - oh * amt + (vec3(1.0) - oh) * amt * 0.25;    // brightness is partly given back to the other channels
    rgb = clamp(rgb, 0.0, 1.0);
  }

  // 6) shadow: darker-than-screen background pixels stay as a soft black shadow
  float hueW = 1.0 - smoothstep(hTol, hTol + 0.02 + 0.06 * uP.x, dh);
  float sh = uP.z * hueW * clamp(1.0 - hsv.z / max(kb.z, 0.05), 0.0, 1.0) * 0.9;
  if (sh > m) return vec4(0.0, 0.0, 0.0, sh);
  return vec4(rgb, m);
}
"""

private const val FRAGMENT = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
uniform sampler2D uTexSampler;
varying vec2 vTexSamplingCoord;
uniform vec2 uSize;
uniform int uMask;
uniform float uChroma;
uniform float uPremul;  // 1 = write premultiplied colour (preview fallback)
""" + CHROMA_GLSL + """
vec4 ckTex(vec2 uv) { return texture2D(uTexSampler, uv); }

void main() {
  vec4 c = texture2D(uTexSampler, vTexSamplingCoord);
  float a = c.a;
  if (uMask == 1) {
    vec2 q = (vTexSamplingCoord - 0.5) * 2.0;
    a *= 1.0 - smoothstep(0.985, 1.0, length(q));
  } else if (uMask == 2) {
    vec2 hs = 0.5 * uSize;
    float r = 0.2 * min(uSize.x, uSize.y);
    vec2 p = abs((vTexSamplingCoord - 0.5) * uSize) - (hs - vec2(r));
    float d = length(max(p, vec2(0.0))) + min(max(p.x, p.y), 0.0) - r;
    a *= 1.0 - smoothstep(-1.0, 0.5, d);
  }
  vec3 rgb = c.rgb;
  if (uChroma > 0.5) {
    vec4 k = chromaKey(vTexSamplingCoord, rgb);
    rgb = k.rgb;
    a *= k.a;
  }
  if (uPremul > 0.5) rgb *= a;
  gl_FragColor = vec4(rgb, a);
}
"""

private class OverlayFxProgram(private val fx: OverlayFx, useHdr: Boolean) : BaseGlShaderProgram(useHdr, 1) {

    private val program: GlProgram = try {
        GlProgram(VERTEX, FRAGMENT).also { p ->
            p.setBufferAttribute("aFramePosition", GlUtil.getNormalizedCoordinateBounds(), GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE)
            p.setFloatsUniform("uTransformationMatrix", GlUtil.create4x4IdentityMatrix())
            p.setFloatsUniform("uTexTransformationMatrix", GlUtil.create4x4IdentityMatrix())
        }
    } catch (e: Exception) {
        throw VideoFrameProcessingException(e)
    }
    private var width = 1f
    private var height = 1f

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        width = inputWidth.toFloat()
        height = inputHeight.toFloat()
        return Size(inputWidth, inputHeight)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        try {
            if (fx.chroma && !fx.premul) ExportProbe.fxFrames.incrementAndGet()
            program.use()
            program.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            program.setFloatsUniform("uSize", floatArrayOf(width, height))
            program.setFloatsUniform("uCkPx", floatArrayOf(width, height))
            program.setIntUniform("uMask", fx.mask)
            program.setFloatUniform("uChroma", if (fx.chroma) 1f else 0f)
            val k = fx.keys
            program.setFloatsUniform("uK0", floatArrayOf(k[0], k[1], k[2]))
            program.setFloatsUniform("uK1", floatArrayOf(k[3], k[4], k[5]))
            program.setFloatsUniform("uK2", floatArrayOf(k[6], k[7], k[8]))
            program.setFloatUniform("uKeyN", fx.keyCount.toFloat())
            program.setFloatsUniform("uP", floatArrayOf(fx.similarity, fx.smooth, fx.shadow, fx.clean))
            program.setFloatUniform("uPremul", if (fx.premul) 1f else 0f)
            program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        } catch (e: Exception) {
            throw VideoFrameProcessingException(e, presentationTimeUs)
        }
    }

    override fun release() {
        super.release()
        try { program.delete() } catch (_: Exception) {}
    }
}
