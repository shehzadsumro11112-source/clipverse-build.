package com.clipverse.app

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.util.Log
import androidx.media3.common.util.GlProgram
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.clipverse.app.feature.proeditor.ClipAnims
import com.clipverse.app.feature.proeditor.Clip
import com.clipverse.app.feature.proeditor.EditorState
import com.clipverse.app.feature.proeditor.ExportManager
import com.clipverse.app.feature.proeditor.ExportQuality
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Clip animations on a real Android GPU: every shader compiles, and an exported clip really opens from / closes to black. */
@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class ClipAnimTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx = inst.targetContext
    private fun say(s: String) { println(s); Log.e("ANIMTEST", s) }

    private fun asset(name: String): Uri {
        val f = File(ctx.cacheDir, name)
        inst.context.assets.open(name).use { i -> f.outputStream().use { o -> i.copyTo(o) } }
        return Uri.fromFile(f)
    }

    @Test fun a_allShadersCompile() {
        val dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        EGL14.eglInitialize(dpy, IntArray(1), 0, IntArray(1), 0)
        val cfgs = arrayOfNulls<EGLConfig>(1); val n = IntArray(1)
        EGL14.eglChooseConfig(dpy, intArrayOf(EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_NONE), 0, cfgs, 0, 1, n, 0)
        val ectx = EGL14.eglCreateContext(dpy, cfgs[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        val surf = EGL14.eglCreatePbufferSurface(dpy, cfgs[0], intArrayOf(EGL14.EGL_WIDTH, 16, EGL14.EGL_HEIGHT, 16, EGL14.EGL_NONE), 0)
        EGL14.eglMakeCurrent(dpy, surf, surf, ectx)
        val vs = """
attribute vec4 aFramePosition;
uniform mat4 uTransformationMatrix;
uniform mat4 uTexTransformationMatrix;
varying vec2 vTexSamplingCoord;
void main() { gl_Position = uTransformationMatrix * aFramePosition; vTexSamplingCoord = (uTexTransformationMatrix * vec4(aFramePosition.xy * 0.5 + 0.5, 0.0, 1.0)).xy; }
"""
        fun a(n: String) = ctx.assets.open("anim/$n").bufferedReader().use { it.readText() }
        val failed = ArrayList<String>()
        for (id in ClipAnims.all) {
            try { GlProgram(vs, a("HEAD.glsl") + ctx.assets.open("trans/$id.glsl").bufferedReader().use { it.readText() } + a("TAIL.glsl")).delete() }
            catch (e: Throwable) { failed += "$id: ${e.message?.take(200)}" }
        }
        say("ANIM SHADERS: ${ClipAnims.all.size - failed.size}/${ClipAnims.all.size} compiled" + (if (failed.isEmpty()) "" else "\n" + failed.joinToString("\n")))
        // the 480 GL transitions (two pictures)
        fun t(n: String) = ctx.assets.open("trans/$n").bufferedReader().use { it.readText() }
        val tFailed = ArrayList<String>()
        for (id in com.clipverse.app.feature.proeditor.GlTransitions.ids) {
            try { GlProgram(vs, t("HEAD.glsl") + t("$id.glsl") + t("TAIL.glsl")).delete() }
            catch (e: Throwable) { tFailed += "$id: ${e.message?.take(200)}" }
        }
        say("TRANSITION SHADERS: ${com.clipverse.app.feature.proeditor.GlTransitions.ids.size - tFailed.size}/${com.clipverse.app.feature.proeditor.GlTransitions.ids.size} compiled" + (if (tFailed.isEmpty()) "" else "\n" + tFailed.joinToString("\n")))
        failed.addAll(tFailed)
        // the 107 library effects
        fun e(n: String) = ctx.assets.open("fx/$n").bufferedReader().use { it.readText() }
        val eFailed = ArrayList<String>()
        for (id in com.clipverse.app.feature.proeditor.FxLibrary.all) {
            try { GlProgram(vs, e("HEAD.glsl") + e("$id.glsl") + e("TAIL.glsl")).delete() }
            catch (x: Throwable) { eFailed += "$id: ${x.message?.take(200)}" }
        }
        say("EFFECT SHADERS: ${com.clipverse.app.feature.proeditor.FxLibrary.all.size - eFailed.size}/${com.clipverse.app.feature.proeditor.FxLibrary.all.size} compiled" + (if (eFailed.isEmpty()) "" else "\n" + eFailed.joinToString("\n")))
        failed.addAll(eFailed)
        EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(dpy, surf); EGL14.eglDestroyContext(dpy, ectx)
        assertTrue("shaders failed:\n" + failed.joinToString("\n"), failed.isEmpty())
    }

    private fun luma(b: Bitmap): Double {
        val s = Bitmap.createScaledBitmap(b, 32, 32, true); var sum = 0.0
        for (y in 0 until 32) for (x in 0 until 32) { val p = s.getPixel(x, y); sum += ((p shr 16 and 255) + (p shr 8 and 255) + (p and 255)) / 3.0 }
        return sum / 1024.0
    }

    private fun exportCheck(inId: String, outId: String) {
        val m = asset("mainaudio.mp4")
        val clip = Clip(id = 1, uri = m, sourceDurationMs = 6000, startMs = 0, endMs = 6000, width = 640, height = 360,
            animIn = inId, animInMs = 1000, animOut = outId, animOutMs = 1000)
        val out = File(ctx.cacheDir, "anim_$inId.mp4"); out.delete()
        val em = ExportManager(ctx)
        var err: Throwable? = null
        try { runBlocking { em.exportToFile(EditorState(clips = listOf(clip)), ExportQuality.P720, false, out) { } } } catch (t: Throwable) { err = t }
        val r = MediaMetadataRetriever().apply { setDataSource(out.absolutePath) }
        fun at(ms: Long) = r.getFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST)?.let { luma(it) } ?: -1.0
        val first = at(30); val inMid = at(500); val mid = at(3000); val outMid = at(5500); val last = at(5960)
        r.release()
        say("ANIM EXPORT $inId/$outId err=$err size=${out.length()} first=%.1f inMid=%.1f mid=%.1f outMid=%.1f last=%.1f mode=${em.report?.mode}".format(first, inMid, mid, outMid, last))
        assertTrue("export failed: $err", err == null && out.length() > 1000)
        assertTrue("start is not dark ($first vs $mid)", first >= 0 && first < mid * 0.35)
        assertTrue("end is not dark ($last vs $mid)", last >= 0 && last < mid * 0.35)
        assertTrue("middle of the In animation not between ($inMid)", inMid > first && inMid < mid * 1.05)
    }

    private fun rgb(b: Bitmap): DoubleArray {
        val s = Bitmap.createScaledBitmap(b, 32, 32, true); val m = DoubleArray(3)
        for (y in 0 until 32) for (x in 0 until 32) { val p = s.getPixel(x, y); m[0] += (p shr 16 and 255); m[1] += (p shr 8 and 255); m[2] += (p and 255) }
        return m.map { it / 1024.0 }.toDoubleArray()
    }

    /** A GL transition between two different clips is really in the exported file (the middle of the cut is neither clip alone). */
    private fun transitionCheck(id: String) {
        val kind = com.clipverse.app.feature.proeditor.GlTransitions.kindOf(id)
        val a = Clip(id = 1, uri = asset("mainaudio.mp4"), sourceDurationMs = 6000, startMs = 0, endMs = 4000, width = 640, height = 360, transition = kind, transitionMs = 1000)
        val b = Clip(id = 2, uri = asset("gsnoaudio.mp4"), sourceDurationMs = 6000, startMs = 0, endMs = 4000, width = 360, height = 640)
        val clips = com.clipverse.app.feature.proeditor.normalizeOverlaps(listOf(a, b))
        val cut = com.clipverse.app.feature.proeditor.overlapCutsOf(clips).firstOrNull()
        val out = File(ctx.cacheDir, "tr_$id.mp4"); out.delete()
        val em = ExportManager(ctx)
        var err: Throwable? = null
        try { runBlocking { em.exportToFile(EditorState(clips = clips), ExportQuality.P720, false, out) { } } } catch (t: Throwable) { err = t }
        val r = MediaMetadataRetriever().apply { setDataSource(out.absolutePath) }
        fun at(ms: Long) = r.getFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST)?.let { rgb(it) }
        val c = cut!!
        val fa = at(c.startMs - 400); val fm = at(c.startMs + c.lenMs / 2); val fb = at(c.endMs + 400)
        r.release()
        fun d(x: DoubleArray?, y: DoubleArray?) = if (x == null || y == null) -1.0 else (0..2).sumOf { kotlin.math.abs(x[it] - y[it]) } / 3.0
        say("TRANSITION EXPORT $id kind=$kind cut=${c.startMs}+${c.lenMs} err=$err size=${out.length()} mid-vs-A=%.1f mid-vs-B=%.1f A-vs-B=%.1f mode=${em.report?.mode}".format(d(fm, fa), d(fm, fb), d(fa, fb)))
        assertTrue("export failed: $err", err == null && out.length() > 1000)
        assertTrue("the middle of the cut looks like one clip alone", d(fm, fa) > 4.0 && d(fm, fb) > 4.0)
    }

    @Test fun e_transitionCube() = transitionCheck("Cube")
    @Test fun f_transitionCrossZoom() = transitionCheck("CrossZoom")

    @Test fun b_exportFade() = exportCheck("Fade", "Fade")
    @Test fun c_exportCircleOpenFilmBurn() = exportCheck("CircleOpen", "FilmBurn")
    @Test fun d_exportCubeGlitch() = exportCheck("Cube", "GlitchMemories")
}
