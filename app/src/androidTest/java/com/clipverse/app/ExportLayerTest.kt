package com.clipverse.app

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.clipverse.app.feature.proeditor.Clip
import com.clipverse.app.feature.proeditor.EditorState
import com.clipverse.app.feature.proeditor.ExportManager
import com.clipverse.app.feature.proeditor.ExportQuality
import com.clipverse.app.feature.proeditor.OverlayClip
import com.clipverse.app.feature.proeditor.normalizeOverlaps
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Like the phone report: main clips (with sound) + a transition + ONE green-screen layer from a file WITHOUT sound. */
@RunWith(AndroidJUnit4::class)
class ExportLayerTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx = inst.targetContext

    private fun asset(name: String): Uri {
        val f = File(ctx.cacheDir, name)
        inst.context.assets.open(name).use { i -> f.outputStream().use { o -> i.copyTo(o) } }
        return Uri.fromFile(f)
    }

    private fun run(label: String, transition: Boolean, compat: Boolean) {
        val m = asset("greenscreen.mp4")
        val c1 = Clip(id = 1, uri = m, sourceDurationMs = 6000, startMs = 0, endMs = 6000, width = 480, height = 270, transition = if (transition) 1 else 0, transitionMs = 600)
        val c2 = Clip(id = 3, uri = m, sourceDurationMs = 6000, startMs = 0, endMs = 6000, width = 480, height = 270)
        val clips = normalizeOverlaps(listOf(c1, c2))
        val ov = OverlayClip(id = 2, uri = asset("test.mp4"), sourceDurationMs = 6000, startMs = 0, endMs = 6000, width = 320, height = 240,
            timelineStartMs = 1000, chroma = true, chromaKey = 0)
        val state = EditorState(clips = clips, overlays = listOf(ov))
        val em = ExportManager(ctx)
        em.forceCompat = compat
        val out = File(ctx.cacheDir, "out_$label.mp4"); out.delete()
        var err: Throwable? = null
        val t0 = System.currentTimeMillis()
        try { runBlocking { em.exportToFile(state, ExportQuality.P720, false, out) { } } } catch (t: Throwable) { err = t }
        val r = em.report
        val text = "EXPORTREPORT[$label] ${System.currentTimeMillis() - t0}ms mode=${r?.mode} kept=${r?.kept}/${r?.expected} size=${out.length()} err=${err?.javaClass?.simpleName}:${err?.message?.take(100)}\n" +
            (r?.attempts?.joinToString("\n") { "  - ${it.label}: ${if (it.ok) "OK" else "FAILED"} ${it.detail}" } ?: "") + "\n" +
            (r?.probe?.joinToString("\n") { "  * $it" } ?: "")
        println(text)
        android.util.Log.e("EXPORTREPORT", text)
        assertTrue("EXPORT [$label] lost the layer:\n$text", err == null && r != null && r.kept == 1 && out.length() > 1000)
    }

    @Test fun x1_soundless_layer_transition_gpu() = run("gpu_tr", transition = true, compat = false)
    @Test fun x2_soundless_layer_transition_software() = run("sw_tr", transition = true, compat = true)
    @Test fun x3_soundless_layer_no_transition_software() = run("sw", transition = false, compat = true)
}
