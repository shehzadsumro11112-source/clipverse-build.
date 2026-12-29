@file:OptIn(UnstableApi::class)

package com.clipverse.app.feature.proeditor

import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLES20
import android.opengl.GLUtils
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram

/** Same vertex shader for every effect below (a full-frame quad). */
internal const val GL_VERTEX = """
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

internal const val GL_PRECISION = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
"""

/** Base for the small full-frame GPU effects of the editor. */
/**
 * After drawing with a second picture (transition, blend mode) the first texture slot is the active one again. When the second one stayed active, a film with a cut with a
 * transition below a video layer showed pictures of the main video inside the layer (every fifth picture or more; LayerPictureTest, 29 December 2026): the streams of the
 * export take turns on one GL thread, and the next one took its new picture into the wrong slot.
 */
private fun firstSlotAgain() = GLES20.glActiveTexture(GLES20.GL_TEXTURE0)

private abstract class SimpleGlProgram(useHdr: Boolean, fragment: String) : BaseGlShaderProgram(useHdr, 1) {
    protected val program: GlProgram = try {
        GlProgram(GL_VERTEX, fragment).also { p ->
            p.setBufferAttribute("aFramePosition", GlUtil.getNormalizedCoordinateBounds(), GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE)
            p.setFloatsUniform("uTransformationMatrix", GlUtil.create4x4IdentityMatrix())
            p.setFloatsUniform("uTexTransformationMatrix", GlUtil.create4x4IdentityMatrix())
        }
    } catch (e: Exception) {
        throw VideoFrameProcessingException(e)
    }
    protected var inW = 1
    protected var inH = 1
    protected var outW = 1
    protected var outH = 1

    protected open fun outputSize(w: Int, h: Int): Size = Size(w, h)
    protected open fun beforeDraw(presentationTimeUs: Long) {}
    protected abstract fun setUniforms(presentationTimeUs: Long)

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        inW = inputWidth; inH = inputHeight
        val s = outputSize(inputWidth, inputHeight)
        outW = s.width; outH = s.height
        return s
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        try {
            beforeDraw(presentationTimeUs)
            program.use()
            program.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            setUniforms(presentationTimeUs)
            program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            firstSlotAgain()
        } catch (e: Exception) {
            throw VideoFrameProcessingException(e, presentationTimeUs)
        }
    }

    override fun release() {
        super.release()
        try { program.delete() } catch (_: Exception) {}
    }
}

// =====================================================================================================
// Blend modes: a picture / video layer is mixed into the video with Screen, Multiply, Overlay ...
// =====================================================================================================

val blendNames = listOf("Normal", "Screen", "Multiply", "Overlay", "Add", "Darken", "Lighten", "Soft light", "Difference")

/** Where a blended layer is, at one moment: centre (0..1, y down), size factor, turn (degrees, clockwise), opacity. */
data class BlendPlace(
    val x: Float, val y: Float, val k: Float, val rotation: Float, val opacity: Float,
    /** when set, the layer is this share of the frame width (the preview); else its picture size x [k] (the export) */
    val widthFrac: Float? = null
)

/** A layer that is blended into the video. [frame] is its picture now, [place] says where (null = not visible now). */
interface BlendSource {
    val mode: Int
    /** Version 22: green-screen key applied to this layer inside the blend shader (null = none) */
    val chroma: OverlayFx? get() = null
    fun frame(presentationTimeUs: Long): Bitmap?
    fun place(presentationTimeUs: Long): BlendPlace?
}

class BlendEffect(private val source: BlendSource) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram = BlendProgram(source, useHdr)
}

private const val BLEND_FRAGMENT = GL_PRECISION + """
uniform sampler2D uTexSampler;
uniform sampler2D uLayer;
varying vec2 vTexSamplingCoord;
uniform vec2 uCenter;
uniform vec2 uSize;
uniform float uAspect;
uniform float uRot;
uniform float uOpacity;
uniform float uMode;
uniform float uOn;
uniform float uChroma;
""" + CHROMA_GLSL + """

float softLight(float b, float s) {
  return s < 0.5 ? b - (1.0 - 2.0 * s) * b * (1.0 - b)
                 : b + (2.0 * s - 1.0) * (sqrt(b) - b);
}

vec3 blendFn(vec3 b, vec3 s) {
  if (uMode < 0.5) return s;                                                   // normal (used by a keyed layer)
  if (uMode < 1.5) return 1.0 - (1.0 - b) * (1.0 - s);                         // screen
  if (uMode < 2.5) return b * s;                                               // multiply
  if (uMode < 3.5) {                                                           // overlay
    return vec3(b.r < 0.5 ? 2.0 * b.r * s.r : 1.0 - 2.0 * (1.0 - b.r) * (1.0 - s.r),
                b.g < 0.5 ? 2.0 * b.g * s.g : 1.0 - 2.0 * (1.0 - b.g) * (1.0 - s.g),
                b.b < 0.5 ? 2.0 * b.b * s.b : 1.0 - 2.0 * (1.0 - b.b) * (1.0 - s.b));
  }
  if (uMode < 4.5) return min(b + s, vec3(1.0));                               // add
  if (uMode < 5.5) return min(b, s);                                           // darken
  if (uMode < 6.5) return max(b, s);                                           // lighten
  if (uMode < 7.5) return vec3(softLight(b.r, s.r), softLight(b.g, s.g), softLight(b.b, s.b));
  return abs(b - s);                                                           // difference
}

// the layer picture, straight colour + alpha (the texture holds premultiplied colour); y up like the layer coordinates
vec4 ckTex(vec2 uv) {
  vec2 u = clamp(uv, 0.0, 1.0);
  vec4 t = texture2D(uLayer, vec2(u.x, 1.0 - u.y));
  return vec4(t.a > 0.001 ? t.rgb / t.a : vec3(0.0), t.a);
}

void main() {
  vec4 base = texture2D(uTexSampler, vTexSamplingCoord);
  if (uOn < 0.5) { gl_FragColor = base; return; }
  vec2 p = vTexSamplingCoord - uCenter;
  p.x *= uAspect;                                   // both axes now in "frame heights"
  float c = cos(uRot);
  float s = sin(uRot);
  vec2 q = vec2(c * p.x - s * p.y, s * p.x + c * p.y);
  vec2 l = q / uSize + 0.5;
  if (l.x < 0.0 || l.x > 1.0 || l.y < 0.0 || l.y > 1.0) { gl_FragColor = base; return; }
  vec4 lay = texture2D(uLayer, vec2(l.x, 1.0 - l.y));
  float a = lay.a * uOpacity;
  vec3 sc = lay.a > 0.001 ? lay.rgb / lay.a : vec3(0.0);
  if (uChroma > 0.5 && lay.a > 0.001) {            // green screen: the key is applied to the layer, the main video shows through
    vec4 k = chromaKey(l, sc);
    sc = k.rgb;
    a *= k.a;
  }
  vec3 res = mix(base.rgb, blendFn(base.rgb, sc), a);
  gl_FragColor = vec4(res, base.a);
}
"""

private class BlendProgram(private val source: BlendSource, useHdr: Boolean) : SimpleGlProgram(useHdr, BLEND_FRAGMENT) {
    private var tex = 0
    private var uploaded: Bitmap? = null
    private var bmpW = 1
    private var bmpH = 1
    private var place: BlendPlace? = null

    override fun beforeDraw(presentationTimeUs: Long) {
        if (tex == 0) {
            // the layer texture must exist even while no layer is visible (the shader always has the sampler bound)
            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            tex = ids[0]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            val blank = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, blank, 0)
            blank.recycle()
        }
        place = source.place(presentationTimeUs)
        if (place == null) return
        val bmp = source.frame(presentationTimeUs)
        if (bmp == null || bmp.isRecycled) { place = null; return }
        if (uploaded !== bmp) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
            uploaded = bmp; bmpW = bmp.width; bmpH = bmp.height
        }
    }

    override fun setUniforms(presentationTimeUs: Long) {
        val pl = place
        val on = pl != null && tex != 0
        program.setSamplerTexIdUniform("uLayer", tex, 1)
        program.setFloatUniform("uOn", if (on) 1f else 0f)
        val fx = source.chroma
        val keyed = on && fx != null && fx.chroma
        program.setFloatUniform("uChroma", if (keyed) 1f else 0f)
        if (keyed && fx != null) {
            val k = fx.keys
            program.setFloatsUniform("uK0", floatArrayOf(k[0], k[1], k[2]))
            program.setFloatsUniform("uK1", floatArrayOf(k[3], k[4], k[5]))
            program.setFloatsUniform("uK2", floatArrayOf(k[6], k[7], k[8]))
            program.setFloatUniform("uKeyN", fx.keyCount.toFloat())
            program.setFloatsUniform("uP", floatArrayOf(fx.similarity, fx.smooth, fx.shadow, fx.clean))
            program.setFloatsUniform("uCkPx", floatArrayOf(bmpW.toFloat(), bmpH.toFloat()))
        }
        if (pl == null || tex == 0) return
        val frameH = inH.toFloat()
        program.setFloatsUniform("uCenter", floatArrayOf(pl.x, 1f - pl.y))
        val wf = pl.widthFrac
        if (wf != null) {
            val w = wf * inW / frameH                               // in "frame heights"
            program.setFloatsUniform("uSize", floatArrayOf(w, w * bmpH / bmpW.toFloat()))
        } else program.setFloatsUniform("uSize", floatArrayOf(bmpW * pl.k / frameH, bmpH * pl.k / frameH))
        program.setFloatUniform("uAspect", inW.toFloat() / inH.toFloat())
        program.setFloatUniform("uRot", Math.toRadians(pl.rotation.toDouble()).toFloat())
        program.setFloatUniform("uOpacity", pl.opacity.coerceIn(0f, 1f))
        program.setFloatUniform("uMode", source.mode.toFloat())
    }

    override fun release() {
        if (tex != 0) { try { GLES20.glDeleteTextures(1, intArrayOf(tex), 0) } catch (_: Exception) {}; tex = 0 }
        super.release()
    }
}

// =====================================================================================================
// Video effects (glitch, VHS, blur ...) that run on a clip's time range
// =====================================================================================================

val fxNames = listOf("None", "Glitch", "VHS", "Blur", "Vignette", "Shake", "Flash", "Pixelate", "Film grain", "RGB split", "Zoom pulse")

/** Maps the time the GPU gives (microseconds) to timeline ms. Export: t / 1000. Preview: the playhead. */
typealias TimelineClock = (Long) -> Long

data class FxRange(val startMs: Long, val endMs: Long, val kind: Int)

/** The effect of each clip, as time ranges on the timeline. Empty = no clip has an effect. */
fun fxRangesOf(clips: List<Clip>): List<FxRange> {
    var acc = 0L
    val out = ArrayList<FxRange>()
    for (c in clips) {
        if (c.fx != 0) out += FxRange(acc, acc + c.timelineMs, c.fx)
        acc += c.timelineMs
    }
    return out
}

class FxEffect(private val ranges: List<FxRange>, private val clock: TimelineClock) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram = FxProgram(ranges, clock, useHdr)
}

private const val FX_FRAGMENT = GL_PRECISION + """
uniform sampler2D uTexSampler;
varying vec2 vTexSamplingCoord;
uniform vec2 uSize;
uniform float uKind;
uniform float uTime;

float rnd(vec2 v) { return fract(sin(dot(v, vec2(12.9898, 78.233))) * 43758.5453); }

vec4 tex(vec2 uv) { return texture2D(uTexSampler, clamp(uv, 0.0, 1.0)); }

void main() {
  vec2 uv = vTexSamplingCoord;
  vec4 c = tex(uv);
  float t = uTime;
  if (uKind < 0.5) {
    c = tex(uv);
  } else if (uKind < 1.5) {                                   // glitch
    float step_t = floor(t * 12.0);
    float row = floor(uv.y * 14.0);
    float band = step(0.82, rnd(vec2(row, step_t)));
    float off = band * (rnd(vec2(step_t, row)) - 0.5) * 0.12;
    float sp = 0.004 + band * 0.02;
    c = vec4(tex(uv + vec2(off + sp, 0.0)).r, tex(uv + vec2(off, 0.0)).g, tex(uv + vec2(off - sp, 0.0)).b, 1.0);
  } else if (uKind < 2.5) {                                   // VHS
    vec2 w = vec2(sin(uv.y * 40.0 + t * 8.0) * 0.0015, 0.0);
    c = vec4(tex(uv + w + vec2(0.004, 0.0)).r, tex(uv + w).g, tex(uv + w - vec2(0.004, 0.0)).b, 1.0);
    c.rgb *= 0.92 + 0.08 * sin(uv.y * uSize.y * 1.5);
    c.rgb += (rnd(uv * uSize + t) - 0.5) * 0.08;
  } else if (uKind < 3.5) {                                   // blur
    vec4 s = c;
    for (int i = 0; i < 12; i++) {
      float a = float(i) * 0.5236;
      s += tex(uv + vec2(cos(a), sin(a)) * 0.012 * vec2(uSize.y / uSize.x, 1.0));
      s += tex(uv + vec2(cos(a), sin(a)) * 0.006 * vec2(uSize.y / uSize.x, 1.0));
    }
    c = s / 25.0;
  } else if (uKind < 4.5) {                                   // vignette
    vec2 d = (uv - 0.5) * 2.0;
    c.rgb *= 1.0 - smoothstep(0.45, 1.25, length(d)) * 0.85;
  } else if (uKind < 5.5) {                                   // shake
    c = tex(uv + vec2(sin(t * 53.0), cos(t * 47.0)) * 0.012);
  } else if (uKind < 6.5) {                                   // flash
    float f = pow(abs(sin(t * 6.0)), 8.0);
    c.rgb += 0.45 * f;
  } else if (uKind < 7.5) {                                   // pixelate
    float px = max(uSize.y / 90.0, 4.0);
    vec2 g = (floor(uv * uSize / px) + 0.5) * px / uSize;
    c = tex(g);
  } else if (uKind < 8.5) {                                   // film grain
    c.rgb += (rnd(uv * uSize + floor(t * 24.0)) - 0.5) * 0.2;
  } else if (uKind < 9.5) {                                   // rgb split
    c = vec4(tex(uv + vec2(0.006, 0.0)).r, c.g, tex(uv - vec2(0.006, 0.0)).b, 1.0);
  } else {                                                    // zoom pulse
    float z = 1.0 + 0.09 * pow(abs(sin(t * 5.0)), 3.0);
    c = tex((uv - 0.5) / z + 0.5);
  }
  gl_FragColor = vec4(c.rgb, 1.0);
}
"""

private class FxProgram(private val ranges: List<FxRange>, private val clock: TimelineClock, useHdr: Boolean) : SimpleGlProgram(useHdr, FX_FRAGMENT) {
    override fun setUniforms(presentationTimeUs: Long) {
        val t = clock(presentationTimeUs)
        val r = ranges.firstOrNull { t >= it.startMs && t < it.endMs }
        program.setFloatsUniform("uSize", floatArrayOf(inW.toFloat(), inH.toFloat()))
        program.setFloatUniform("uKind", (r?.kind ?: 0).toFloat())
        program.setFloatUniform("uTime", if (r == null) 0f else (t - r.startMs) / 1000f)
    }
}

// =====================================================================================================
// Fit with a background: the whole video is shown inside the chosen shape (no cropping)
// =====================================================================================================

val fitNames = listOf("Fill (crop)", "Blur background", "Black", "White", "Dark purple")

class FitBackgroundEffect(private val aspect: Float, private val mode: Int) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram = FitProgram(aspect, mode, useHdr)
}

private const val FIT_FRAGMENT = GL_PRECISION + """
uniform sampler2D uTexSampler;
varying vec2 vTexSamplingCoord;
uniform vec2 uInScale;     // output uv -> input uv scale (>=1 when the video is smaller than the canvas)
uniform vec2 uCover;       // output uv -> input uv scale that fills the canvas
uniform float uMode;
uniform vec2 uStep;

vec4 tex(vec2 uv) { return texture2D(uTexSampler, clamp(uv, 0.0, 1.0)); }

void main() {
  vec2 uv = vTexSamplingCoord;
  vec2 vi = (uv - 0.5) * uInScale + 0.5;
  if (vi.x >= 0.0 && vi.x <= 1.0 && vi.y >= 0.0 && vi.y <= 1.0) {
    gl_FragColor = vec4(tex(vi).rgb, 1.0);
    return;
  }
  vec3 bg;
  if (uMode < 1.5) {
    vec2 cu = (uv - 0.5) * uCover + 0.5;
    vec3 s = vec3(0.0);
    for (int i = 0; i < 12; i++) {
      float a = float(i) * 0.5236;
      s += tex(cu + vec2(cos(a), sin(a)) * uStep).rgb;
      s += tex(cu + vec2(cos(a), sin(a)) * uStep * 0.5).rgb;
    }
    bg = s / 24.0 * 0.6;
  } else if (uMode < 2.5) {
    bg = vec3(0.0);
  } else if (uMode < 3.5) {
    bg = vec3(1.0);
  } else {
    bg = vec3(0.09, 0.07, 0.16);
  }
  gl_FragColor = vec4(bg, 1.0);
}
"""

private class FitProgram(private val aspect: Float, private val mode: Int, useHdr: Boolean) : SimpleGlProgram(useHdr, FIT_FRAGMENT) {
    override fun outputSize(w: Int, h: Int): Size {
        val inAspect = w.toFloat() / h
        // the canvas holds the whole video: grow the short side
        return if (aspect > inAspect) Size(((h * aspect).toInt() / 2 * 2).coerceAtLeast(2), h)
        else Size(w, ((w / aspect).toInt() / 2 * 2).coerceAtLeast(2))
    }

    override fun setUniforms(presentationTimeUs: Long) {
        val inAspect = inW.toFloat() / inH
        val outAspect = outW.toFloat() / outH
        // video drawn 1:1 in the middle: uv scale = out size / in size
        program.setFloatsUniform("uInScale", floatArrayOf(outW.toFloat() / inW, outH.toFloat() / inH))
        // cover (for the blurred background): the video fills the canvas
        val cover = if (outAspect > inAspect) floatArrayOf(1f, inAspect / outAspect) else floatArrayOf(outAspect / inAspect, 1f)
        program.setFloatsUniform("uCover", cover)
        program.setFloatUniform("uMode", mode.toFloat())
        program.setFloatsUniform("uStep", floatArrayOf(0.02f * cover[0], 0.02f * cover[1]))
    }
}

// =====================================================================================================
// Colour grade (filters): exposure, slope, gamma, S-curve contrast, fade, split-toning, vibrance, vignette, grain
// =====================================================================================================

class GradeEffect(private val look: GradeLook, private val amount: Float) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram = GradeProgram(look, amount, useHdr)
}

private const val GRADE_FRAGMENT = GL_PRECISION + """
uniform sampler2D uTexSampler;
varying vec2 vTexSamplingCoord;
uniform vec4 uA;       // exposure, contrast, saturation, vibrance
uniform vec4 uB;       // fade, vignette, grain, amount
uniform vec3 uSlope;
uniform vec3 uInvGamma;
uniform vec3 uSh;
uniform vec3 uHi;
uniform float uTime;

float rnd(vec2 v) { return fract(sin(dot(v, vec2(12.9898, 78.233))) * 43758.5453); }

void main() {
  vec4 t = texture2D(uTexSampler, vTexSamplingCoord);
  vec3 o = t.rgb;
  vec3 c = clamp(o * exp2(uA.x) * uSlope, 0.0, 1.0);
  c = pow(c, uInvGamma);
  vec3 s = c * c * (3.0 - 2.0 * c);
  c = clamp(c + (s - c) * uA.y, 0.0, 1.0);
  c = vec3(uB.x) + (1.0 - uB.x) * c;
  float l = dot(c, vec3(0.2126, 0.7152, 0.0722));
  c = clamp(c + uSh * (1.0 - l) * (1.0 - l) + uHi * l * l, 0.0, 1.0);
  l = dot(c, vec3(0.2126, 0.7152, 0.0722));
  float chroma = max(c.r, max(c.g, c.b)) - min(c.r, min(c.g, c.b));
  float sa = uA.z + uA.w * (1.0 - chroma);
  c = vec3(l) + (c - vec3(l)) * sa;
  float d = length(vTexSamplingCoord - 0.5);
  float v = smoothstep(0.3, 0.75, d);
  c *= 1.0 - uB.y * v;
  c += (rnd(vTexSamplingCoord * vec2(1280.0, 720.0) + fract(uTime) * 17.0) - 0.5) * uB.z;
  c = clamp(c, 0.0, 1.0);
  gl_FragColor = vec4(o + (c - o) * uB.w, t.a);
}
"""

/** The time for a shader that moves: it begins again every ten minutes. (The preview counts its pictures from a day earlier, see PreviewRenderers, and big numbers are rough on some GPUs.) */
private fun secondsOf(presentationTimeUs: Long): Float = Math.floorMod(presentationTimeUs, 600_000_000L) / 1_000_000f

private class GradeProgram(private val look: GradeLook, private val amount: Float, useHdr: Boolean) : SimpleGlProgram(useHdr, GRADE_FRAGMENT) {
    override fun setUniforms(presentationTimeUs: Long) {
        program.setFloatsUniform("uA", floatArrayOf(look.exposure, look.contrast, look.sat, look.vibrance))
        program.setFloatsUniform("uB", floatArrayOf(look.fade, look.vignette, look.grain, amount))
        program.setFloatsUniform("uSlope", look.slope)
        val ig = 1f / look.gamma
        program.setFloatsUniform("uInvGamma", floatArrayOf(ig, ig, ig))
        program.setFloatsUniform("uSh", look.shadowTint)
        program.setFloatsUniform("uHi", look.highlightTint)
        program.setFloatUniform("uTime", secondsOf(presentationTimeUs))
    }
}

/**
 * Version 32.1: the PREVIEW's colour look. One shared object whose look / strength change in place, read by the shader on every
 * frame: picking another filter or moving the strength slider does NOT rebuild the video effect chain and does NOT compile a new
 * shader (that is what made filters feel slow). Same shader + same maths as GradeEffect, which the export still uses.
 */
class LiveGrade {
    /** Version 33: one entry per clip that has a filter (timeline times). */
    @Volatile var ranges: List<GradeRange> = emptyList()
    /** Frame time -> timeline ms (preview: the playhead, export: presentation time). */
    @Volatile var clock: TimelineClock = { 0L }
}

/** The look of one clip on the timeline: [startMs, endMs). */
class GradeRange(val startMs: Long, val endMs: Long, val look: GradeLook, val amount: Float)

/** The per-clip filters as one effect (export: clock = presentation time in ms). Same shader as the preview. */
fun gradeRangesEffect(ranges: List<GradeRange>, clock: TimelineClock): GlEffect =
    LiveGradeEffect(LiveGrade().also { it.ranges = ranges; it.clock = clock })

class LiveGradeEffect(private val live: LiveGrade) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram = LiveGradeProgram(live, useHdr)
}

private class LiveGradeProgram(private val live: LiveGrade, useHdr: Boolean) : SimpleGlProgram(useHdr, GRADE_FRAGMENT) {
    override fun setUniforms(presentationTimeUs: Long) {
        val t = live.clock(presentationTimeUs)
        val r = live.ranges.firstOrNull { t >= it.startMs && t < it.endMs }   // the clip being drawn
        val l = r?.look                                    // null = no look: strength 0 passes the picture through unchanged
        val amt = if (r == null) 0f else r.amount
        program.setFloatsUniform("uA", if (l != null) floatArrayOf(l.exposure, l.contrast, l.sat, l.vibrance) else floatArrayOf(0f, 0f, 1f, 0f))
        program.setFloatsUniform("uB", if (l != null) floatArrayOf(l.fade, l.vignette, l.grain, amt) else floatArrayOf(0f, 0f, 0f, 0f))
        program.setFloatsUniform("uSlope", l?.slope ?: floatArrayOf(1f, 1f, 1f))
        val ig = if (l != null) 1f / l.gamma else 1f
        program.setFloatsUniform("uInvGamma", floatArrayOf(ig, ig, ig))
        program.setFloatsUniform("uSh", l?.shadowTint ?: floatArrayOf(0f, 0f, 0f))
        program.setFloatsUniform("uHi", l?.highlightTint ?: floatArrayOf(0f, 0f, 0f))
        program.setFloatUniform("uTime", secondsOf(presentationTimeUs))
    }
}


// =====================================================================================================
// Transitions (Version 19): an effect around every cut between two main clips.
// The SAME effect runs in the live preview and in the export (Media3 Transformer), on the project timeline clock.
// It works on the frames that exist: the end of the clip before the cut is pushed into the cut, the start of the clip
// after the cut comes out of it (zoom, slide, flip, fade ...). The project length does not change and no black frame
// is inserted (only "Black Fade" goes dark on purpose).
// =====================================================================================================

val transitionNames = listOf(
    "None", "Slam Merge", "Zoom Swipe", "Hi-tech Panel", "Swipe Flip", "Black Fade", "Overlapping", "Light Fade",
    "Heat Flicks", "Optic Zoom", "Slice Zoom", "Fake Zoom", "Slanted Vision", "Flash Zoom", "Slanted Shaft", "Shards Fusion"
)
const val TRANSITION_MIN_MS = 100L
const val TRANSITION_MAX_MS = 1200L
const val TRANSITION_DEFAULT_MS = 600L

/** One cut: [atMs] = timeline time of the cut, the effect runs from atMs - halfMs to atMs + halfMs. */
data class CutTransition(val atMs: Long, val halfMs: Long, val kind: Int)

/** Every cut that has a transition, as timeline times. The window is never longer than the clips next to the cut. */
fun transitionCutsOf(clips: List<Clip>): List<CutTransition> {
    var acc = 0L
    val out = ArrayList<CutTransition>()
    for (i in 0 until clips.size - 1) {
        val c = clips[i]
        acc += c.timelineMs
        if (hasTransition(c.transition)) {
            val d = if (c.transitionMs > 0L) c.transitionMs else TRANSITION_DEFAULT_MS
            val half = minOf(d / 2, (c.timelineMs * 0.45f).toLong(), (clips[i + 1].timelineMs * 0.45f).toLong())
            if (half >= 40L) out += CutTransition(acc, half, c.transition)
        }
    }
    return out
}

class TransitionEffect(private val cuts: List<CutTransition>, private val clock: TimelineClock) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram = TransitionProgram(cuts, clock, useHdr)
}

private const val TRANSITION_FRAGMENT = GL_PRECISION + """
uniform sampler2D uTexSampler;
varying vec2 vTexSamplingCoord;
uniform vec2 uSize;
uniform float uKind;   // 0 = off
uniform float uK;      // strength 0..1: 0 at the start / end of the window, 1 at the cut (eased)
uniform float uSide;   // -1 = clip before the cut, +1 = clip after the cut
uniform float uP;      // progress 0..1 through the window

float rnd(vec2 v) { return fract(sin(dot(v, vec2(12.9898, 78.233))) * 43758.5453); }
vec2 mir(vec2 u) { return 1.0 - abs(1.0 - mod(u, 2.0)); }          // mirrored edges: never a black border
vec4 tex(vec2 uv) { return texture2D(uTexSampler, mir(uv)); }

// zoom into the centre with a trail (radial blur)
vec3 radial(vec2 uv, float zoom, float blur) {
  vec3 s = vec3(0.0);
  for (int i = 0; i < 8; i++) {
    float f = float(i) / 7.0;
    float z = max(zoom - blur * f, 0.6);
    s += tex((uv - 0.5) / z + 0.5).rgb;
  }
  return s / 8.0;
}

void main() {
  vec2 uv = vTexSamplingCoord;
  float t = uK;
  float s = uSide;
  vec3 c = tex(uv).rgb;
  if (uKind < 0.5) {
    c = tex(uv).rgb;
  } else if (uKind < 1.5) {                                    // Slam Merge: slides into the cut with motion blur
    float off = -s * t * 0.55;
    vec3 a = vec3(0.0);
    for (int i = 0; i < 6; i++) { float f = float(i) / 5.0 - 0.5; a += tex(uv + vec2(off + f * 0.12 * t, 0.0)).rgb; }
    c = a / 6.0;
  } else if (uKind < 2.5) {                                    // Zoom Swipe
    c = radial(uv + vec2(-s * t * 0.2, 0.0), 1.0 + t * 0.7, 0.35 * t);
  } else if (uKind < 3.5) {                                    // Hi-tech Panel: vertical panels slide
    float col = floor(uv.x * 8.0);
    float r = rnd(vec2(col, 3.0));
    c = tex(uv + vec2(0.0, (r - 0.5) * 1.6 * t * -s)).rgb;
    c += step(fract(uv.x * 8.0), 0.02) * t * 0.6;
  } else if (uKind < 4.5) {                                    // Swipe Flip: card turns around
    float sx = 1.0 - 0.85 * t;
    vec2 u2 = vec2((uv.x - 0.5) / sx + 0.5, uv.y);
    float inside = step(0.0, u2.x) * step(u2.x, 1.0);
    c = tex(u2).rgb * inside * (1.0 - 0.35 * t);
  } else if (uKind < 5.5) {                                    // Black Fade: dip to black
    c = c * (1.0 - t);
  } else if (uKind < 6.5) {                                    // Overlapping: ghost image slides over
    vec3 o = tex(uv + vec2(s * 0.28 * t, 0.0)).rgb;
    vec3 z = tex((uv - 0.5) / (1.0 + 0.15 * t) + 0.5).rgb;
    c = mix(c, 0.5 * (o + z), 0.6 * t);
  } else if (uKind < 7.5) {                                    // Light Fade: dip to white
    c = mix(c, vec3(1.0), t);
  } else if (uKind < 8.5) {                                    // Heat Flicks: heat wave + warm tint
    vec2 w = vec2(sin(uv.y * 38.0 + uP * 25.0) * 0.035 * t, cos(uv.x * 30.0 + uP * 20.0) * 0.012 * t);
    c = vec3(tex(uv + w + vec2(0.01 * t, 0.0)).r, tex(uv + w).g, tex(uv + w - vec2(0.01 * t, 0.0)).b);
    c += vec3(0.25, 0.08, -0.05) * t;
  } else if (uKind < 9.5) {                                    // Optic Zoom
    c = radial(uv, 1.0 + 0.45 * t, 0.45 * t) + 0.12 * t;
  } else if (uKind < 10.5) {                                   // Slice Zoom: diagonal slices slide
    float band = floor((uv.x + uv.y * 0.6) * 7.0);
    float d = mod(band, 2.0) * 2.0 - 1.0;
    c = tex((uv - 0.5) / (1.0 + 0.25 * t) + 0.5 + vec2(0.0, d * t * 0.3 * -s)).rgb;
  } else if (uKind < 11.5) {                                   // Fake Zoom
    c = radial(uv, 1.0 + 0.6 * t, 0.2 * t);
  } else if (uKind < 12.5) {                                   // Slanted Vision: the picture breaks on a slanted line
    float diag = uv.x - uv.y * 0.5 - 0.35;
    float region = step(0.0, diag);
    c = tex(uv + vec2(0.0, (region * 2.0 - 1.0) * t * 0.5)).rgb;
    c += (1.0 - smoothstep(0.0, 0.02, abs(diag))) * t;
  } else if (uKind < 13.5) {                                   // Flash Zoom
    c = radial(uv, 1.0 + 0.5 * t, 0.3 * t) + vec3(t * t * 0.9);
  } else if (uKind < 14.5) {                                   // Slanted Shaft: slanted bars slide, light on the edges
    float b = (uv.x + uv.y * 0.5) * 5.0;
    float bi = floor(b);
    c = tex(uv + vec2(0.0, (mod(bi, 2.0) * 2.0 - 1.0) * t * 0.25 * -s)).rgb;
    c += step(0.92, fract(b)) * t * 0.8;
  } else {                                                     // Shards Fusion: tiles fly apart and come together
    vec2 g = floor(uv * vec2(6.0, 10.0));
    vec2 r = vec2(rnd(g), rnd(g + 7.3)) - 0.5;
    c = tex(uv + r * t * 0.5 * -s).rgb;
    vec2 fr = fract(uv * vec2(6.0, 10.0));
    c += step(min(fr.x, fr.y), 0.04) * t * 0.5;
    c *= 1.0 - 0.15 * t * rnd(g);
  }
  gl_FragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
}
"""

private class TransitionProgram(private val cuts: List<CutTransition>, private val clock: TimelineClock, useHdr: Boolean) : SimpleGlProgram(useHdr, TRANSITION_FRAGMENT) {
    override fun setUniforms(presentationTimeUs: Long) {
        val t = clock(presentationTimeUs)
        val c = cuts.firstOrNull { t >= it.atMs - it.halfMs && t < it.atMs + it.halfMs }
        program.setFloatsUniform("uSize", floatArrayOf(inW.toFloat(), inH.toFloat()))
        if (c == null) {
            program.setFloatUniform("uKind", 0f); program.setFloatUniform("uK", 0f)
            program.setFloatUniform("uSide", 1f); program.setFloatUniform("uP", 0f)
        } else {
            val p = (t - (c.atMs - c.halfMs)).toFloat() / (2f * c.halfMs)
            val k = 1f - kotlin.math.abs(2f * p - 1f)
            program.setFloatUniform("uKind", c.kind.toFloat())
            program.setFloatUniform("uK", k * k * (3f - 2f * k))
            program.setFloatUniform("uSide", if (t < c.atMs) -1f else 1f)
            program.setFloatUniform("uP", p)
        }
    }
}


// =====================================================================================================
// Transitions (Version 20): REAL overlap.
// The clip after the cut starts [lenMs] BEFORE the cut ends (Clip.ovSrcMs, see normalizeOverlaps). During that window the end of
// clip 1 (the main picture) and the head of clip 2 (a second picture) are drawn together and blended by ONE shader.
// Project length = clip 1 + clip 2 - overlap. The effect only ever sees the main video, so overlays stay untouched on top.
// =====================================================================================================

/** The overlap that clip [clipId]'s head makes with the clip before it. Times are timeline ms. */
data class OverlapCut(
    val startMs: Long, val lenMs: Long, val kind: Int,
    val nextId: Long, val uri: android.net.Uri, val nextRawMs: Long, val speed: Float, val width: Int, val height: Int
) { val endMs: Long get() = startMs + lenMs }

/** How long clip [prev]'s transition wants to overlap, or 0 for none. */
fun overlapWantedMs(prev: Clip): Long =
    if (hasTransition(prev.transition))
        (if (prev.transitionMs > 0L) prev.transitionMs else TRANSITION_DEFAULT_MS).coerceIn(TRANSITION_MIN_MS, TRANSITION_MAX_MS)
    else 0L

/**
 * Makes every clip's hidden head match its transition: with a transition the clip starts [overlap] earlier than its visible start,
 * with None the head is given back. Safe to call again and again (returns the same list when nothing changes).
 * The overlap is never longer than half of either clip.
 */
fun normalizeOverlaps(clips: List<Clip>): List<Clip> {
    var changed = false
    val out = ArrayList<Clip>(clips.size)
    for (i in clips.indices) {
        val c = clips[i]
        val raw = (c.startMs - c.ovSrcMs).coerceAtLeast(0L)
        var t = 0L
        val want = if (i == 0) 0L else overlapWantedMs(out[i - 1])
        if (want > 0L) {
            val prevLen = out[i - 1].timelineMs
            val ownLen = ((c.endMs - raw) / c.speed).toLong()
            t = minOf(want, (prevLen * 0.5f).toLong(), (ownLen * 0.5f).toLong())
            if (t < 60L) t = 0L
        }
        val src = (t * c.speed).toLong()
        val ns = raw + src
        if (ns == c.startMs && src == c.ovSrcMs) out += c
        else { out += c.copy(startMs = ns, ovSrcMs = src); changed = true }
    }
    return if (changed) out else clips
}

/** Every overlap of the project, in timeline time (clips must be normalized). */
fun overlapCutsOf(clips: List<Clip>): List<OverlapCut> {
    var acc = 0L
    val out = ArrayList<OverlapCut>()
    for (i in 0 until clips.size - 1) {
        val c = clips[i]
        acc += c.timelineMs
        val n = clips[i + 1]
        if (n.ovSrcMs > 0L && hasTransition(c.transition)) {
            val len = (n.ovSrcMs / n.speed).toLong()
            if (len > 0L) out += OverlapCut(acc - len, len, c.transition, n.id, n.uri, n.startMs - n.ovSrcMs, n.speed, n.width, n.height)
        }
    }
    return out
}

/** Where the second picture (the head of the next clip) comes from. */
interface OverlapFrames {
    /** the next clip's picture for this cut at timeline time [timelineMs] (upright), or null while it is not ready */
    fun headFrame(cut: OverlapCut, timelineMs: Long): Bitmap?
}

/**
 * [itemStartMs] >= 0: the effect sits on ONE clip's item (export). Whether the item's frame times are counted from the item start or from the
 * project start is decided from its first frame, so it works either way. -1 = the clock is already the project timeline (preview).
 */
class OverlapTransitionEffect(
    private val cuts: List<OverlapCut>, private val clock: TimelineClock, private val frames: OverlapFrames?, private val itemStartMs: Long = -1L
) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram = OverlapProgram(context.applicationContext, cuts, clock, frames, itemStartMs, useHdr)
}

internal const val OVERLAP_FRAGMENT = GL_PRECISION + """
uniform sampler2D uTexSampler;   // clip 1 (the end of it)
uniform sampler2D uNext;         // clip 2 (the head of it)
varying vec2 vTexSamplingCoord;
uniform vec2 uCover;             // cover-fit of picture 2 into the frame
uniform float uKind;
uniform float uP;                // 0..1 through the overlap
uniform float uOn;

const float PI = 3.14159265;
float rnd(vec2 v) { return fract(sin(dot(v, vec2(12.9898, 78.233))) * 43758.5453); }
vec2 mir(vec2 u) { return 1.0 - abs(1.0 - mod(u, 2.0)); }
vec3 A(vec2 uv) { return texture2D(uTexSampler, mir(uv)).rgb; }
vec3 B(vec2 uv) {
  vec2 q = (mir(uv) - 0.5) * uCover + 0.5;
  return texture2D(uNext, vec2(q.x, 1.0 - q.y)).rgb;
}
// zoom with a trail (radial blur)
vec3 radA(vec2 uv, float zoom, float blur) {
  vec3 s = vec3(0.0);
  for (int i = 0; i < 8; i++) { float f = float(i) / 7.0; float z = max(zoom - blur * f, 0.3); s += A((uv - 0.5) / z + 0.5); }
  return s / 8.0;
}
vec3 radB(vec2 uv, float zoom, float blur) {
  vec3 s = vec3(0.0);
  for (int i = 0; i < 8; i++) { float f = float(i) / 7.0; float z = max(zoom + blur * f, 0.3); s += B((uv - 0.5) / z + 0.5); }
  return s / 8.0;
}
// picture 1 slides out (up / down), picture 2 slides in behind it
vec3 slideV(vec2 uv, float l, float dir) {
  vec2 ua = uv - vec2(0.0, dir * l);
  if (ua.y >= 0.0 && ua.y <= 1.0) return A(ua);
  return B(uv + vec2(0.0, dir * (1.0 - l)));
}

void main() {
  vec2 uv = vTexSamplingCoord;
  float p = clamp(uP, 0.0, 1.0);
  float e = p * p * (3.0 - 2.0 * p);
  float k = sin(p * PI);
  vec3 c;
  if (uOn < 0.5) {
    c = A(uv);
  } else if (uKind < 1.5) {                                    // Slam Merge: picture 2 slams in and pushes picture 1
    float s = 1.0 - pow(1.0 - p, 3.0);
    float edge = 1.0 - s;
    float bl = (1.0 - s) * 0.07;
    vec3 acc = vec3(0.0);
    for (int i = 0; i < 5; i++) {
      float f = float(i) / 4.0 - 0.5;
      vec2 u = uv + vec2(f * bl, 0.0);
      float d = u.x - edge;
      acc += d >= 0.0 ? B(vec2(d, u.y)) : A(u + vec2(s * 0.35, 0.0));
    }
    c = acc / 5.0;
    float d0 = uv.x - edge;
    c *= 1.0 - 0.45 * (1.0 - smoothstep(0.0, 0.12, abs(d0))) * (1.0 - s * 0.5);
  } else if (uKind < 2.5) {                                    // Zoom Swipe: picture 1 zooms out, picture 2 zooms in
    vec3 a = radA(uv + vec2(-e * 0.12, 0.0), 1.0 - 0.45 * e, 0.25 * e);
    vec3 b = radB(uv + vec2((1.0 - e) * 0.12, 0.0), 1.0 + 0.8 * (1.0 - e), 0.3 * (1.0 - e));
    c = mix(a, b, smoothstep(0.25, 0.75, p));
  } else if (uKind < 3.5) {                                    // Hi-tech Panel: vertical panels slide
    float col = floor(uv.x * 8.0);
    float r = rnd(vec2(col, 3.0));
    float l = clamp((p - r * 0.45) / 0.55, 0.0, 1.0);
    l = l * l * (3.0 - 2.0 * l);
    float dir = mod(col, 2.0) * 2.0 - 1.0;
    c = slideV(uv, l, dir);
    c += step(fract(uv.x * 8.0), 0.015) * 0.5 * k;
  } else if (uKind < 4.5) {                                    // Swipe Flip: picture 1 flips away, picture 2 flips in
    float side = p < 0.5 ? 0.0 : 1.0;
    float kk = side < 0.5 ? 1.0 - p * 2.0 : (p - 0.5) * 2.0;     // 1 = face on, 0 = edge on
    float sx = max(kk * kk * (3.0 - 2.0 * kk), 0.03);
    vec2 u2 = vec2((uv.x - 0.5) / sx + 0.5, (uv.y - 0.5) / (0.72 + 0.28 * sx) + 0.5);
    float inside = step(0.0, u2.x) * step(u2.x, 1.0) * step(0.0, u2.y) * step(u2.y, 1.0);
    vec3 face = side < 0.5 ? A(u2) : B(u2);
    c = face * inside * (0.35 + 0.65 * sx);
  } else if (uKind < 5.5) {                                    // Black Fade: both go through black
    c = p < 0.5 ? A(uv) * (1.0 - smoothstep(0.0, 0.5, p)) : B(uv) * smoothstep(0.5, 1.0, p);
  } else if (uKind < 6.5) {                                    // Overlapping: 50-50, then the second becomes full
    float w = p < 0.4 ? 0.5 * smoothstep(0.0, 0.4, p) : (p < 0.6 ? 0.5 : 0.5 + 0.5 * smoothstep(0.6, 1.0, p));
    c = mix(A(uv), B(uv), w);
  } else if (uKind < 7.5) {                                    // Light Fade: both go through white
    vec3 w = vec3(1.0);
    c = p < 0.5 ? mix(A(uv), w, smoothstep(0.0, 0.5, p)) : mix(w, B(uv), smoothstep(0.5, 1.0, p));
  } else if (uKind < 8.5) {                                    // Heat Flicks: heat wave on both, warm tint
    vec2 w = vec2(sin(uv.y * 38.0 + p * 25.0) * 0.035 * k, cos(uv.x * 30.0 + p * 20.0) * 0.012 * k);
    float m = smoothstep(0.3, 0.7, p);
    vec3 a = vec3(A(uv + w + vec2(0.01 * k, 0.0)).r, A(uv + w).g, A(uv + w - vec2(0.01 * k, 0.0)).b);
    vec3 b = vec3(B(uv + w + vec2(0.01 * k, 0.0)).r, B(uv + w).g, B(uv + w - vec2(0.01 * k, 0.0)).b);
    c = mix(a, b, m) + vec3(0.25, 0.08, -0.05) * k;
  } else if (uKind < 9.5) {                                    // Optic Zoom: picture 1 zooms in, picture 2 settles out of a zoom
    c = mix(radA(uv, 1.0 + 0.6 * e, 0.45 * e), radB(uv, 1.0 + 0.5 * (1.0 - e), 0.4 * (1.0 - e)), smoothstep(0.35, 0.65, p)) + 0.12 * k;
  } else if (uKind < 10.5) {                                   // Slice Zoom: diagonal slices slide, picture 2 comes in behind
    float band = floor((uv.x + uv.y * 0.6) * 7.0);
    float l = clamp((p - rnd(vec2(band, 1.0)) * 0.4) / 0.6, 0.0, 1.0);
    l = l * l * (3.0 - 2.0 * l);
    float d = mod(band, 2.0) * 2.0 - 1.0;
    vec2 uz = (uv - 0.5) / (1.0 + 0.2 * sin(l * PI)) + 0.5;
    c = slideV(uz, l, d);
  } else if (uKind < 11.5) {                                   // Fake Zoom: dive into picture 1, come out of picture 2
    c = mix(radA(uv, 1.0 + 1.2 * e, 0.25 * e), radB(uv, 1.0 + 0.8 * (1.0 - e), 0.25 * (1.0 - e)), smoothstep(0.4, 0.6, p));
  } else if (uKind < 12.5) {                                   // Slanted Vision: a slanted line sweeps picture 2 in
    float diag = uv.x - uv.y * 0.5;
    float thr = mix(-0.55, 1.1, e);
    c = diag < thr ? B(uv + vec2((thr - diag) * 0.05, 0.0)) : A(uv - vec2(0.06 * e, 0.0));
    c += (1.0 - smoothstep(0.0, 0.03, abs(diag - thr))) * 0.8;
  } else if (uKind < 13.5) {                                   // Flash Zoom: zoom + a white flash in the middle
    c = mix(radA(uv, 1.0 + 0.6 * e, 0.3 * e), radB(uv, 1.0 + 0.5 * (1.0 - e), 0.3 * (1.0 - e)), smoothstep(0.42, 0.58, p)) + vec3(k * k * 0.9);
  } else if (uKind < 14.5) {                                   // Slanted Shaft: slanted bars slide, light on their edges
    float bpos = (uv.x + uv.y * 0.5) * 5.0;
    float bi = floor(bpos);
    float l = clamp((p - rnd(vec2(bi, 5.0)) * 0.4) / 0.6, 0.0, 1.0);
    l = l * l * (3.0 - 2.0 * l);
    c = slideV(uv, l, mod(bi, 2.0) * 2.0 - 1.0);
    c += step(0.92, fract(bpos)) * k * 0.8;
  } else {                                                     // Shards Fusion: tiles of picture 1 fly apart, tiles of picture 2 come together
    vec2 g = floor(uv * vec2(6.0, 10.0));
    vec2 r = vec2(rnd(g), rnd(g + 7.3)) - 0.5;
    float l = clamp((p - rnd(g + 1.7) * 0.4) / 0.6, 0.0, 1.0);
    if (l < 0.5) c = A(uv + r * (l * 2.0) * 0.5);
    else c = B(uv + r * ((1.0 - l) * 2.0) * 0.5);
    vec2 fr = fract(uv * vec2(6.0, 10.0));
    c += step(min(fr.x, fr.y), 0.04) * sin(l * PI) * 0.5;
  }
  gl_FragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
}
"""

private class OverlapProgram(
    private val context: Context,
    private val cuts: List<OverlapCut>, private val clock: TimelineClock, private val frames: OverlapFrames?, private val itemStartMs: Long, useHdr: Boolean
) : SimpleGlProgram(useHdr, OVERLAP_FRAGMENT) {
    private var tex = 0
    private var uploaded: Bitmap? = null
    private var bmpW = 1
    private var bmpH = 1
    private var cut: OverlapCut? = null
    private var p = 0f
    private var haveB = false
    private var off = Long.MIN_VALUE

    override fun beforeDraw(presentationTimeUs: Long) {
        if (skipBefore) { skipBefore = false; return }
        if (tex == 0) {
            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            tex = ids[0]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            val blank = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, blank, 0)
            blank.recycle()
        }
        var t = clock(presentationTimeUs)
        if (itemStartMs > 0L) {
            if (off == Long.MIN_VALUE) off = if (t < itemStartMs / 2) itemStartMs else 0L
            t += off
        }
        val c = cuts.firstOrNull { t >= it.startMs && t < it.endMs }
        cut = c
        haveB = false
        if (c == null) return
        p = ((t - c.startMs).toFloat() / c.lenMs.toFloat()).coerceIn(0f, 1f)
        val bmp = frames?.headFrame(c, t) ?: return
        if (bmp.isRecycled) return
        if (uploaded !== bmp) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
            uploaded = bmp; bmpW = bmp.width; bmpH = bmp.height
        }
        haveB = uploaded != null
    }

    // ---- GL Transitions (kind >= GlTransitions.BASE): one small program each, compiled the first time it is needed
    private val glProgs = HashMap<Int, GlProgram?>()
    private fun glProgram(kind: Int): GlProgram? = glProgs.getOrPut(kind) {
        val id = GlTransitions.idOf(kind) ?: return@getOrPut null
        try {
            fun a(n: String) = context.assets.open("trans/$n").bufferedReader().use { it.readText() }
            GlProgram(GL_VERTEX, a("HEAD.glsl") + a("$id.glsl") + a("TAIL.glsl")).also { p ->
                p.setBufferAttribute("aFramePosition", GlUtil.getNormalizedCoordinateBounds(), GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE)
                p.setFloatsUniform("uTransformationMatrix", GlUtil.create4x4IdentityMatrix())
                p.setFloatsUniform("uTexTransformationMatrix", GlUtil.create4x4IdentityMatrix())
            }
        } catch (e: Throwable) {
            com.clipverse.app.core.util.CrashReport.crumb("transition shader FAILED $id: ${e.message?.take(160)}")
            null
        }
    }

    private fun cover(): FloatArray {
        val fa = inW.toFloat() / inH.toFloat().coerceAtLeast(1f)
        val ba = bmpW.toFloat() / bmpH.toFloat().coerceAtLeast(1f)
        return if (ba > fa) floatArrayOf(fa / ba, 1f) else floatArrayOf(1f, ba / fa)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        // the cut of THIS frame is only known after beforeDraw (the base drawFrame then skips its own call)
        beforeDraw(presentationTimeUs)
        val cc = cut
        val gp = if (cc != null && haveB && tex != 0 && GlTransitions.isGl(cc.kind)) glProgram(cc.kind) else null
        if (gp == null) { skipBefore = true; super.drawFrame(inputTexId, presentationTimeUs); return }
        try {
            gp.use()
            gp.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            runCatching { gp.setSamplerTexIdUniform("uNext", tex, 1) }
            runCatching { gp.setFloatUniform("progress", p) }
            runCatching { gp.setFloatUniform("ratio", inW.toFloat() / inH.toFloat().coerceAtLeast(1f)) }
            runCatching { gp.setFloatsUniform("uCover", cover()) }
            gp.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            firstSlotAgain()
        } catch (e: Exception) {
            throw VideoFrameProcessingException(e, presentationTimeUs)
        }
    }

    private var skipBefore = false

    override fun release() {
        super.release()
        glProgs.values.forEach { p -> try { p?.delete() } catch (_: Exception) {} }
    }

    override fun setUniforms(presentationTimeUs: Long) {
        program.setSamplerTexIdUniform("uNext", tex, 1)
        val on = cut != null && haveB && tex != 0 && cut!!.kind in 1..transitionNames.lastIndex
        program.setFloatUniform("uOn", if (on) 1f else 0f)
        program.setFloatUniform("uKind", (cut?.kind ?: 0).toFloat())
        program.setFloatUniform("uP", p)
        val fa = inW.toFloat() / inH.toFloat().coerceAtLeast(1f)
        val ba = bmpW.toFloat() / bmpH.toFloat().coerceAtLeast(1f)
        program.setFloatsUniform("uCover", if (ba > fa) floatArrayOf(fa / ba, 1f) else floatArrayOf(1f, ba / fa))
    }
}

/**
 * Export: picture 2 of every overlap is read from the file (MediaMetadataRetriever), about 30 pictures per second, only inside
 * the overlap windows. Call [close] when the export is done.
 */
class ExportHeadFrames(private val context: Context) : OverlapFrames, java.io.Closeable {
    private val retrievers = HashMap<Long, android.media.MediaMetadataRetriever>()
    private val dims = HashMap<Long, IntArray>()
    private var lastKey = ""
    private var last: Bitmap? = null
    /** Pictures read BEFORE the export starts (one decoder at a time), so no extra video decoder runs while exporting. */
    private val pre = HashMap<Long, List<java.io.File?>>()
    private var preDir: java.io.File? = null

    /**
     * Reads picture 2 of every overlap into small JPEG files (20 per second) before the export starts. While exporting, the
     * phone then needs no third video decoder (main video + video layer + this one was too much: the export stopped with
     * MUXING_TIMEOUT). Returns how many pictures were read.
     */
    fun prefetch(cuts: List<OverlapCut>): Int {
        val dir = java.io.File(context.cacheDir, "export_heads").apply { deleteRecursively(); mkdirs() }
        preDir = dir
        var n = 0
        cuts.forEach { cut ->
            val files = ArrayList<java.io.File?>()
            var t = cut.startMs
            var i = 0
            while (t <= cut.endMs) {
                val bmp = grab(cut, t)
                files += if (bmp != null) {
                    val f = java.io.File(dir, "${cut.nextId}_$i.jpg")
                    runCatching { f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }; f }.getOrNull().also { bmp.recycle(); if (it != null) n++ }
                } else null
                t += PRE_STEP_MS; i++
            }
            if (files.any { it != null }) pre[cut.nextId] = files
        }
        // the decoders are not needed any more while exporting
        retrievers.values.forEach { runCatching { it.release() } }
        retrievers.clear()
        return n
    }

    override fun headFrame(cut: OverlapCut, timelineMs: Long): Bitmap? {
        val list = pre[cut.nextId]
        if (list != null) {
            var idx = ((timelineMs - cut.startMs).coerceAtLeast(0L) / PRE_STEP_MS).toInt().coerceIn(0, list.lastIndex)
            while (idx > 0 && list[idx] == null) idx--
            var f = list[idx]
            if (f == null) f = list.firstOrNull { it != null }
            f ?: return last
            val key = "p:${cut.nextId}:$idx"
            if (key == lastKey) return last
            val bmp = runCatching { android.graphics.BitmapFactory.decodeFile(f.absolutePath) }.getOrNull()
            if (bmp != null) { lastKey = key; last = bmp }
            return bmp ?: last
        }
        val srcMs = cut.nextRawMs + ((timelineMs - cut.startMs).coerceAtLeast(0L) * cut.speed).toLong()
        val key = "${cut.nextId}:${srcMs / 33L}"
        if (key == lastKey) return last
        val bmp = grab(cut, timelineMs)
        if (bmp != null) { lastKey = key; last = bmp }
        return bmp ?: last
    }

    private fun grab(cut: OverlapCut, timelineMs: Long): Bitmap? {
        val srcMs = cut.nextRawMs + ((timelineMs - cut.startMs).coerceAtLeast(0L) * cut.speed).toLong()
        val r = retrievers.getOrPut(cut.nextId) {
            android.media.MediaMetadataRetriever().also { runCatching { it.setDataSource(context, cut.uri) } }
        }
        val d = dims.getOrPut(cut.nextId) {
            val w = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: cut.width
            val h = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: cut.height
            val rot = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            var dw = if (rot == 90 || rot == 270) h else w
            var dh = if (rot == 90 || rot == 270) w else h
            val big = maxOf(dw, dh)
            if (big > 1080) { val f = 1080f / big; dw = (dw * f).toInt(); dh = (dh * f).toInt() }
            intArrayOf(dw.coerceAtLeast(16), dh.coerceAtLeast(16))
        }
        return runCatching {
            val us = srcMs * 1000L
            if (android.os.Build.VERSION.SDK_INT >= 27)
                r.getScaledFrameAtTime(us, android.media.MediaMetadataRetriever.OPTION_CLOSEST, d[0], d[1])
            else r.getFrameAtTime(us, android.media.MediaMetadataRetriever.OPTION_CLOSEST)
        }.getOrNull()
    }

    override fun close() {
        retrievers.values.forEach { runCatching { it.release() } }
        retrievers.clear(); last = null; lastKey = ""
        pre.clear()
        preDir?.let { runCatching { it.deleteRecursively() } }
        preDir = null
    }

    private companion object { const val PRE_STEP_MS = 50L }
}

// =====================================================================================================
// Clip animations (In / Out / Combo): one gl-transition per animation, the other side is black (see ClipAnims.kt)
// =====================================================================================================

class ClipAnimEffect(private val ranges: List<AnimRange>, private val clock: TimelineClock) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram = ClipAnimProgram(context.applicationContext, ranges, clock, useHdr)
}

private const val PASS_FRAGMENT = GL_PRECISION + """
uniform sampler2D uTexSampler;
varying vec2 vTexSamplingCoord;
void main() { gl_FragColor = texture2D(uTexSampler, vTexSamplingCoord); }
"""

private class ClipAnimProgram(
    private val context: Context, private val ranges: List<AnimRange>, private val clock: TimelineClock, useHdr: Boolean
) : BaseGlShaderProgram(useHdr, 1) {
    private val programs = HashMap<String, GlProgram?>()     // null = did not compile on this phone (then the clip just shows)
    private var pass: GlProgram? = null
    private var w = 1
    private var h = 1
    private var ready = false

    override fun configure(inputWidth: Int, inputHeight: Int): Size { w = inputWidth; h = inputHeight; return Size(inputWidth, inputHeight) }

    private fun asset(name: String): String = context.assets.open("anim/$name").bufferedReader().use { it.readText() }

    private fun build(fragment: String): GlProgram = GlProgram(GL_VERTEX, fragment).also { p ->
        p.setBufferAttribute("aFramePosition", GlUtil.getNormalizedCoordinateBounds(), GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE)
        p.setFloatsUniform("uTransformationMatrix", GlUtil.create4x4IdentityMatrix())
        p.setFloatsUniform("uTexTransformationMatrix", GlUtil.create4x4IdentityMatrix())
    }

    private fun programOf(id: String): GlProgram? = programs.getOrPut(id) {
        try {
            val p = build(asset("HEAD.glsl") + context.assets.open("trans/$id.glsl").bufferedReader().use { it.readText() } + asset("TAIL.glsl"))
            com.clipverse.app.core.util.CrashReport.crumb("anim shader ok: $id")
            p
        } catch (e: Throwable) {
            com.clipverse.app.core.util.CrashReport.crumb("anim shader FAILED $id: ${e.message?.take(160)}")
            null
        }
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        try {
            if (!ready) {   // compile everything this video uses once, before the first frame (no hitch in the middle)
                ready = true
                pass = build(PASS_FRAGMENT)
                ranges.forEach { r -> r.inId?.let { programOf(it) }; r.outId?.let { programOf(it) } }
            }
            val t = clock(presentationTimeUs)
            val r = ranges.firstOrNull { t >= it.startMs && t < it.endMs }
            var prog: GlProgram? = null
            var progress = 0f
            var dir = 0f
            if (r != null) {
                if (r.inId != null && t - r.startMs < r.inMs) {
                    prog = programOf(r.inId); progress = ((t - r.startMs).toFloat() / r.inMs).coerceIn(0f, 1f); dir = 0f
                } else if (r.outId != null && r.endMs - t <= r.outMs) {
                    prog = programOf(r.outId); progress = (1f - (r.endMs - t).toFloat() / r.outMs).coerceIn(0f, 1f); dir = 1f
                }
            }
            val p = prog ?: pass!!
            p.use()
            p.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            if (prog != null) {   // a uniform the animation does not use is removed by the compiler: setting it would throw
                runCatching { p.setFloatUniform("progress", progress) }
                runCatching { p.setFloatUniform("ratio", w.toFloat() / h.toFloat().coerceAtLeast(1f)) }
                runCatching { p.setFloatUniform("uDir", dir) }
            }
            p.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        } catch (e: Exception) {
            throw VideoFrameProcessingException(e, presentationTimeUs)
        }
    }

    override fun release() {
        super.release()
        try { pass?.delete() } catch (_: Exception) {}
        programs.values.forEach { p -> try { p?.delete() } catch (_: Exception) {} }
    }
}

// =====================================================================================================
// Clip masks (CapCut "Mask"): the clip is only seen inside a shape (or outside it, inverted); the rest is black
// =====================================================================================================

val maskNames = listOf("None", "Split", "Filmstrip", "Circle", "Rectangle", "Heart", "Star")

data class MaskRange(val startMs: Long, val endMs: Long, val kind: Int, val x: Float, val y: Float, val size: Float, val rot: Float, val feather: Float, val invert: Boolean)

/** Every clip's mask as a time range on the timeline (same sums as the clip effects). Empty = no mask anywhere. */
fun maskRangesOf(clips: List<Clip>): List<MaskRange> {
    var acc = 0L
    val out = ArrayList<MaskRange>()
    for (c in clips) {
        if (c.maskKind in 1..maskNames.lastIndex) {
            // an old save reads missing numbers as 0: give them sensible values
            val size = if (c.maskSize > 0f) c.maskSize else 0.6f
            val x = if (c.maskX == 0f && c.maskY == 0f) 0.5f else c.maskX
            val y = if (c.maskX == 0f && c.maskY == 0f) 0.5f else c.maskY
            out += MaskRange(acc, acc + c.timelineMs, c.maskKind, x, y, size, c.maskRot, c.maskFeather.coerceIn(0f, 1f), c.maskInvert)
        }
        acc += c.timelineMs
    }
    return out
}

class ClipMaskEffect(private val ranges: List<MaskRange>, private val clock: TimelineClock) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram = MaskProgram(ranges, clock, useHdr)
}

private const val MASK_FRAGMENT = GL_PRECISION + """
uniform sampler2D uTexSampler;
varying vec2 vTexSamplingCoord;
uniform float uKind;
uniform vec2 uCenter;
uniform float uSize;
uniform float uRot;
uniform float uFeather;
uniform float uInvert;
uniform float uRatio;

float sdBox(vec2 p, vec2 b) { vec2 d = abs(p) - b; return length(max(d, 0.0)) + min(max(d.x, d.y), 0.0); }
float dot2(vec2 v) { return dot(v, v); }
float sdHeart(vec2 p) {
  p.x = abs(p.x);
  if (p.y + p.x > 1.0) return sqrt(dot2(p - vec2(0.25, 0.75))) - sqrt(2.0) / 4.0;
  return sqrt(min(dot2(p - vec2(0.0, 1.0)), dot2(p - 0.5 * max(p.x + p.y, 0.0)))) * sign(p.x - p.y);
}
float sdStar5(vec2 p, float r, float rf) {
  const vec2 k1 = vec2(0.809016994375, -0.587785252292);
  const vec2 k2 = vec2(-k1.x, k1.y);
  p.x = abs(p.x);
  p -= 2.0 * max(dot(k1, p), 0.0) * k1;
  p -= 2.0 * max(dot(k2, p), 0.0) * k2;
  p.x = abs(p.x);
  p.y -= r;
  vec2 ba = rf * vec2(-k1.y, k1.x) - vec2(0.0, 1.0);
  float h = clamp(dot(p, ba) / dot(ba, ba), 0.0, r);
  return length(p - ba * h) * sign(p.y * ba.x - p.x * ba.y);
}

void main() {
  vec2 uv = vTexSamplingCoord;
  vec4 c = texture2D(uTexSampler, uv);
  if (uKind < 0.5) { gl_FragColor = c; return; }
  // shape space: centred, square pixels (height = 1), rotated
  vec2 p = uv - uCenter;
  p.x *= uRatio;
  float a = radians(uRot);
  p = mat2(cos(a), sin(a), -sin(a), cos(a)) * p;
  float r = uSize * 0.5;
  float d;
  if (uKind < 1.5) d = p.y;                                        // Split: one side of a line
  else if (uKind < 2.5) d = abs(p.y) - r * 0.6;                    // Filmstrip: a band
  else if (uKind < 3.5) d = length(p) - r;                         // Circle
  else if (uKind < 4.5) d = sdBox(p, vec2(r * 1.0, r * 0.7));      // Rectangle
  else if (uKind < 5.5) d = sdHeart(p / (r * 1.6) + vec2(0.0, 0.5)) * r * 1.6;   // Heart
  else d = sdStar5(p, r, 0.45);                                    // Star
  float f = 0.002 + uFeather * 0.18;
  float inside = 1.0 - smoothstep(-f, f, d);
  if (uInvert > 0.5) inside = 1.0 - inside;
  gl_FragColor = vec4(c.rgb * inside, 1.0);
}
"""

private class MaskProgram(private val ranges: List<MaskRange>, private val clock: TimelineClock, useHdr: Boolean) : SimpleGlProgram(useHdr, MASK_FRAGMENT) {
    override fun setUniforms(presentationTimeUs: Long) {
        val t = clock(presentationTimeUs)
        val r = ranges.firstOrNull { t >= it.startMs && t < it.endMs }
        program.setFloatUniform("uKind", (r?.kind ?: 0).toFloat())
        program.setFloatsUniform("uCenter", floatArrayOf(r?.x ?: 0.5f, 1f - (r?.y ?: 0.5f)))     // y on screen goes down, in GL up
        program.setFloatUniform("uSize", r?.size ?: 0.6f)
        program.setFloatUniform("uRot", r?.rot ?: 0f)
        program.setFloatUniform("uFeather", r?.feather ?: 0f)
        program.setFloatUniform("uInvert", if (r?.invert == true) 1f else 0f)
        program.setFloatUniform("uRatio", inW.toFloat() / inH.toFloat().coerceAtLeast(1f))
    }
}

// =====================================================================================================
// Adjust extras (CapCut): Sharpen, Highlights, Shadows, Fade, Vignette, Grain - one shader for all of them
// =====================================================================================================

class AdjustExtraEffect(
    private val sharpen: Float, private val highlights: Float, private val shadows: Float,
    private val fade: Float, private val vignette: Float, private val grain: Float
) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram =
        AdjustExtraProgram(floatArrayOf(sharpen, highlights, shadows, fade, vignette, grain), useHdr)
}

private const val ADJUST_FRAGMENT = GL_PRECISION + """
uniform sampler2D uTexSampler;
varying vec2 vTexSamplingCoord;
uniform vec2 uPx;                 // one pixel
uniform float uSharpen;
uniform float uHighlights;
uniform float uShadows;
uniform float uFade;
uniform float uVignette;
uniform float uGrain;
uniform float uTime;
float rnd(vec2 v) { return fract(sin(dot(v, vec2(12.9898, 78.233))) * 43758.5453); }
void main() {
  vec2 uv = vTexSamplingCoord;
  vec3 c = texture2D(uTexSampler, uv).rgb;
  if (uSharpen > 0.0) {                                        // unsharp mask
    vec3 b = (texture2D(uTexSampler, uv + vec2(uPx.x, 0.0)).rgb + texture2D(uTexSampler, uv - vec2(uPx.x, 0.0)).rgb
            + texture2D(uTexSampler, uv + vec2(0.0, uPx.y)).rgb + texture2D(uTexSampler, uv - vec2(0.0, uPx.y)).rgb) * 0.25;
    c = c + (c - b) * uSharpen * 2.5;
  }
  float l = dot(c, vec3(0.299, 0.587, 0.114));
  c += uHighlights * 0.35 * smoothstep(0.45, 1.0, l);          // brighter / darker bright parts
  c += uShadows * 0.35 * (1.0 - smoothstep(0.0, 0.55, l));     // brighter / darker dark parts
  c = mix(c, vec3(0.5) + (c - 0.5) * 0.75 + 0.06, uFade * 0.7); // matte, washed-out look
  vec2 d = uv - 0.5;
  c *= 1.0 - uVignette * smoothstep(0.25, 0.85, length(d) * 1.25);
  c += (rnd(uv * 731.0 + uTime) - 0.5) * uGrain * 0.22;
  gl_FragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
}
"""

private class AdjustExtraProgram(private val v: FloatArray, useHdr: Boolean) : SimpleGlProgram(useHdr, ADJUST_FRAGMENT) {
    override fun setUniforms(presentationTimeUs: Long) {
        program.setFloatsUniform("uPx", floatArrayOf(1f / inW.coerceAtLeast(1), 1f / inH.coerceAtLeast(1)))
        program.setFloatUniform("uSharpen", v[0])
        program.setFloatUniform("uHighlights", v[1])
        program.setFloatUniform("uShadows", v[2])
        program.setFloatUniform("uFade", v[3])
        program.setFloatUniform("uVignette", v[4])
        program.setFloatUniform("uGrain", v[5])
        program.setFloatUniform("uTime", Math.floorMod(presentationTimeUs / 41_666L, 4096L).toFloat() * 0.37f)   // grain moves ~24 times a second (small numbers: some GPUs count roughly)
    }
}

// =====================================================================================================
// Effects library (CapCut "Effects"): one small program per effect, compiled when first needed (see FxLibrary.kt)
// =====================================================================================================

class FxLibEffect(private val ranges: List<FxLibRange>, private val clock: TimelineClock) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram = FxLibProgram(context.applicationContext, ranges, clock, useHdr)
}

private class FxLibProgram(
    private val context: Context, private val ranges: List<FxLibRange>, private val clock: TimelineClock, useHdr: Boolean
) : BaseGlShaderProgram(useHdr, 1) {
    private val programs = HashMap<String, GlProgram?>()
    private var pass: GlProgram? = null
    private var w = 1
    private var h = 1
    private var ready = false

    override fun configure(inputWidth: Int, inputHeight: Int): Size { w = inputWidth; h = inputHeight; return Size(inputWidth, inputHeight) }

    private fun asset(n: String) = context.assets.open("fx/$n").bufferedReader().use { it.readText() }

    private fun build(fragment: String): GlProgram = GlProgram(GL_VERTEX, fragment).also { p ->
        p.setBufferAttribute("aFramePosition", GlUtil.getNormalizedCoordinateBounds(), GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE)
        p.setFloatsUniform("uTransformationMatrix", GlUtil.create4x4IdentityMatrix())
        p.setFloatsUniform("uTexTransformationMatrix", GlUtil.create4x4IdentityMatrix())
    }

    private fun programOf(id: String): GlProgram? = programs.getOrPut(id) {
        try { build(asset("HEAD.glsl") + asset("$id.glsl") + asset("TAIL.glsl")) }
        catch (e: Throwable) { com.clipverse.app.core.util.CrashReport.crumb("effect shader FAILED $id: ${e.message?.take(160)}"); null }
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        try {
            if (!ready) { ready = true; pass = build(PASS_FRAGMENT); ranges.forEach { programOf(it.id) } }
            val t = clock(presentationTimeUs)
            val r = ranges.firstOrNull { t >= it.startMs && t < it.endMs }
            val prog = r?.let { programOf(it.id) }
            val p = prog ?: pass!!
            p.use()
            p.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            if (prog != null && r != null) {   // uniforms an effect does not use are removed by the compiler
                runCatching { p.setFloatUniform("time", (t - r.startMs) / 1000f) }
                runCatching { p.setFloatUniform("ratio", w.toFloat() / h.toFloat().coerceAtLeast(1f)) }
                runCatching { p.setFloatsUniform("px", floatArrayOf(1f / w.coerceAtLeast(1), 1f / h.coerceAtLeast(1))) }
                runCatching { p.setFloatUniform("amount", r.amount) }
            }
            p.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        } catch (e: Exception) {
            throw VideoFrameProcessingException(e, presentationTimeUs)
        }
    }

    override fun release() {
        super.release()
        try { pass?.delete() } catch (_: Exception) {}
        programs.values.forEach { p -> try { p?.delete() } catch (_: Exception) {} }
    }
}

// =====================================================================================================
// Retouch (beauty): skin is found by its colour (YCbCr), then smoothed with an edge-keeping blur, brightened and warmed
// =====================================================================================================

data class BeautyRange(val startMs: Long, val endMs: Long, val smooth: Float, val bright: Float, val rosy: Float)

fun beautyRangesOf(clips: List<Clip>): List<BeautyRange> {
    var acc = 0L
    val out = ArrayList<BeautyRange>()
    for (c in clips) {
        if (c.beautySmooth > 0f || c.beautyBright > 0f || c.beautyRosy > 0f)
            out += BeautyRange(acc, acc + c.timelineMs, c.beautySmooth.coerceIn(0f, 1f), c.beautyBright.coerceIn(0f, 1f), c.beautyRosy.coerceIn(0f, 1f))
        acc += c.timelineMs
    }
    return out
}

class BeautyEffect(private val ranges: List<BeautyRange>, private val clock: TimelineClock) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram = BeautyProgram(ranges, clock, useHdr)
}

private const val BEAUTY_FRAGMENT = GL_PRECISION + """
uniform sampler2D uTexSampler;
varying vec2 vTexSamplingCoord;
uniform vec2 uPx;
uniform float uSmooth;
uniform float uBright;
uniform float uRosy;
float skinOf(vec3 c) {
  float cb = -0.168736 * c.r - 0.331264 * c.g + 0.5 * c.b + 0.5;
  float cr = 0.5 * c.r - 0.418688 * c.g - 0.081312 * c.b + 0.5;
  float a = smoothstep(0.26, 0.31, cb) * (1.0 - smoothstep(0.50, 0.55, cb));
  float b = smoothstep(0.51, 0.55, cr) * (1.0 - smoothstep(0.69, 0.74, cr));
  return a * b * smoothstep(0.12, 0.25, dot(c, vec3(0.299, 0.587, 0.114)));
}
void main() {
  vec2 uv = vTexSamplingCoord;
  vec3 c = texture2D(uTexSampler, uv).rgb;
  if (uSmooth + uBright + uRosy <= 0.0) { gl_FragColor = vec4(c, 1.0); return; }
  float m = skinOf(c);
  if (uSmooth > 0.0 && m > 0.01) {
    vec3 sum = c; float ws = 1.0;
    for (int i = 0; i < 16; i++) {
      float a = float(i) * 0.3927;
      float r = mod(float(i), 2.0) < 0.5 ? 6.0 : 3.0;
      vec3 s = texture2D(uTexSampler, uv + vec2(cos(a), sin(a)) * uPx * r * (0.5 + uSmooth)).rgb;
      float w = exp(-dot(s - c, s - c) * 60.0);         // keeps edges (eyes, lips, hair) sharp
      sum += s * w; ws += w;
    }
    c = mix(c, sum / ws, uSmooth * m);
  }
  c += uBright * 0.14 * m * (1.0 - c);
  c += vec3(0.07, -0.015, 0.0) * uRosy * m;
  gl_FragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
}
"""

private class BeautyProgram(private val ranges: List<BeautyRange>, private val clock: TimelineClock, useHdr: Boolean) : SimpleGlProgram(useHdr, BEAUTY_FRAGMENT) {
    override fun setUniforms(presentationTimeUs: Long) {
        val t = clock(presentationTimeUs)
        val r = ranges.firstOrNull { t >= it.startMs && t < it.endMs }
        program.setFloatsUniform("uPx", floatArrayOf(1f / inW.coerceAtLeast(1), 1f / inH.coerceAtLeast(1)))
        program.setFloatUniform("uSmooth", r?.smooth ?: 0f)
        program.setFloatUniform("uBright", r?.bright ?: 0f)
        program.setFloatUniform("uRosy", r?.rosy ?: 0f)
    }
}
