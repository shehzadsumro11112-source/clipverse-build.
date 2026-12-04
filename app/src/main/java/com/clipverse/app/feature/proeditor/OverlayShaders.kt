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
    val keyCb: Float,
    val keyCr: Float,
    val similarity: Float,
    val smooth: Float
) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram = OverlayFxProgram(this, useHdr)
}

/** The effect for an overlay, or null when it needs none. [withMask] = false leaves the mask to the caller (the preview). */
fun overlayFxFor(o: OverlayClip, withMask: Boolean): OverlayFx? {
    val mask = if (withMask) o.mask else 0
    if (mask == 0 && !o.chroma) return null
    // key colour as (Cb, Cr) in YCbCr: only the colour matters, not how bright it is
    val (r, g, b) = when (o.chromaKey) {
        1 -> Triple(0f, 0f, 1f)      // blue
        2 -> Triple(1f, 0f, 0f)      // red
        else -> Triple(0f, 1f, 0f)   // green
    }
    val cb = -0.168736f * r - 0.331264f * g + 0.5f * b
    val cr = 0.5f * r - 0.418688f * g - 0.081312f * b
    return OverlayFx(mask, o.chroma, cb, cr, o.chromaSim, o.chromaSmooth)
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
uniform vec2 uKey;
uniform vec2 uRange;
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
  if (uChroma > 0.5) {
    float cb = -0.168736 * c.r - 0.331264 * c.g + 0.5 * c.b;
    float cr = 0.5 * c.r - 0.418688 * c.g - 0.081312 * c.b;
    float dist = distance(vec2(cb, cr), uKey);
    a *= smoothstep(uRange.x, uRange.x + uRange.y, dist);
  }
  gl_FragColor = vec4(c.rgb, a);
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
            program.setFloatsUniform("uKey", floatArrayOf(fx.keyCb, fx.keyCr))
            program.setFloatsUniform("uRange", floatArrayOf(fx.similarity, fx.smooth))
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
