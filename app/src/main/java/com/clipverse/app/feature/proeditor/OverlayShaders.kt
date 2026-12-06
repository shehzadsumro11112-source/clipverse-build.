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
 *  - [chroma]: pixels close to the key colour become transparent (green screen)
 * It only changes the alpha channel; the colour of the picture is left as it is.
 * Used by the export, and by the live preview for the green-screen part.
 */
data class OverlayFx(
    val mask: Int,
    val chroma: Boolean,
    val keys: List<Float>,        // up to 3 key colours as (Cb, Cr) pairs
    val keyLuma: Float,
    val similarity: Float,        // intensity
    val smooth: Float,            // feather edge
    val shadow: Float,
    val clean: Float
) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram = OverlayFxProgram(this, useHdr)
}

/** The effect for an overlay, or null when it needs none. [withMask] = false leaves the mask to the caller (the preview). */
fun overlayFxFor(o: OverlayClip, withMask: Boolean): OverlayFx? {
    val mask = if (withMask) o.mask else 0
    if (mask == 0 && !o.chroma) return null
    // key colours as (Cb, Cr) in YCbCr: only the colour matters, not how bright it is
    val rgbs: List<Triple<Float, Float, Float>> = listOf(o.chromaC1, o.chromaC2, o.chromaC3).filter { it != 0 }.map {
        Triple(android.graphics.Color.red(it) / 255f, android.graphics.Color.green(it) / 255f, android.graphics.Color.blue(it) / 255f)
    }.ifEmpty {
        listOf(when (o.chromaKey) {
            1 -> Triple(0f, 0f, 1f)      // blue
            2 -> Triple(1f, 0f, 0f)      // red
            else -> Triple(0f, 1f, 0f)   // green
        })
    }
    val keys = ArrayList<Float>()
    var luma = 0f
    for ((r, g, b) in rgbs) {
        keys += -0.168736f * r - 0.331264f * g + 0.5f * b
        keys += 0.5f * r - 0.418688f * g - 0.081312f * b
        luma += 0.299f * r + 0.587f * g + 0.114f * b
    }
    return OverlayFx(mask, o.chroma, keys, luma / rgbs.size, o.chromaSim, o.chromaSmooth, o.chromaShadow, o.chromaClean)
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

private const val FRAGMENT = """
precision mediump float;
uniform sampler2D uTexSampler;
varying vec2 vTexSamplingCoord;
uniform vec2 uSize;
uniform int uMask;
uniform float uChroma;
uniform vec2 uK0;
uniform vec2 uK1;
uniform vec2 uK2;
uniform vec4 uP;        // intensity, feather, shadow, clean
uniform float uKeyLuma;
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
    float y = 0.299 * rgb.r + 0.587 * rgb.g + 0.114 * rgb.b;
    vec2 p = vec2(-0.168736 * rgb.r - 0.331264 * rgb.g + 0.5 * rgb.b, 0.5 * rgb.r - 0.418688 * rgb.g - 0.081312 * rgb.b);
    // distance to the nearest key colour
    vec2 k = uK0;
    float d = distance(p, uK0);
    float d1 = distance(p, uK1);
    if (d1 < d) { d = d1; k = uK1; }
    float d2 = distance(p, uK2);
    if (d2 < d) { d = d2; k = uK2; }
    // intensity + feather (clean up pulls the edge in a little)
    float lo = uP.x + uP.w * 0.08;
    float a0 = smoothstep(lo, lo + uP.y, d);
    // clean up edge: take the key colour out of the pixels near it (colour spill)
    float kl = length(k);
    if (uP.w > 0.0 && kl > 0.02) {
      vec2 kn = k / kl;
      float w = uP.w * (1.0 - smoothstep(uP.x, uP.x + 0.3, d));
      p -= kn * max(0.0, dot(p, kn)) * w;
      rgb = clamp(vec3(y + 1.402 * p.y, y - 0.344136 * p.x - 0.714136 * p.y, y + 1.772 * p.x), 0.0, 1.0);
    }
    // shadow: darker-than-screen pixels near the key stay as a soft black shadow
    float sh = uP.z * clamp(1.0 - y / max(uKeyLuma, 0.05), 0.0, 1.0) * (1.0 - smoothstep(uP.x, uP.x + 0.25, d)) * (1.0 - a0);
    if (sh > a0) { rgb = vec3(0.0); a *= sh; } else { a *= a0; }
  }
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
            program.use()
            program.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            program.setFloatsUniform("uSize", floatArrayOf(width, height))
            program.setIntUniform("uMask", fx.mask)
            program.setFloatUniform("uChroma", if (fx.chroma) 1f else 0f)
            val k = fx.keys
            program.setFloatsUniform("uK0", floatArrayOf(k[0], k[1]))
            program.setFloatsUniform("uK1", floatArrayOf(k[if (k.size > 2) 2 else 0], k[if (k.size > 2) 3 else 1]))
            program.setFloatsUniform("uK2", floatArrayOf(k[if (k.size > 4) 4 else 0], k[if (k.size > 4) 5 else 1]))
            program.setFloatsUniform("uP", floatArrayOf(fx.similarity, fx.smooth, fx.shadow, fx.clean))
            program.setFloatUniform("uKeyLuma", fx.keyLuma)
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
