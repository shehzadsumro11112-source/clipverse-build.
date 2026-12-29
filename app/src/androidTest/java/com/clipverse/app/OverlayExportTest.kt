package com.clipverse.app

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.clipverse.app.feature.proeditor.Clip
import com.clipverse.app.feature.proeditor.EditorState
import com.clipverse.app.feature.proeditor.ExportManager
import com.clipverse.app.feature.proeditor.ExportQuality
import com.clipverse.app.feature.proeditor.OverlayClip
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Real export on the emulator: a main video + ONE green-screen video layer. The test prints the app's own export report. */
@RunWith(AndroidJUnit4::class)
class OverlayExportTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx = inst.targetContext

    private fun asset(name: String): Uri {
        val f = File(ctx.cacheDir, name)
        inst.context.assets.open(name).use { i -> f.outputStream().use { o -> i.copyTo(o) } }
        return Uri.fromFile(f)
    }

    /** When the last picture and the last piece of sound of the film begin (ms): both have to reach the end of the project, also when a layer stops earlier. */
    private fun ends(film: File): Pair<Long, Long> {
        val ex = android.media.MediaExtractor(); ex.setDataSource(film.path); var v = -1L; var a = -1L
        for (t in 0 until ex.trackCount) {
            val video = ex.getTrackFormat(t).getString(android.media.MediaFormat.KEY_MIME).orEmpty().startsWith("video/")
            ex.selectTrack(t); ex.seekTo(0L, android.media.MediaExtractor.SEEK_TO_CLOSEST_SYNC); var last = -1L
            while (ex.sampleTime >= 0L) { last = maxOf(last, ex.sampleTime / 1000L); if (!ex.advance()) break }
            ex.unselectTrack(t); if (video) v = last else a = last
        }
        ex.release(); return v to a
    }

    private fun wholeFilm(label: String, film: File, state: EditorState) {
        val (v, a) = ends(film); android.util.Log.e("EXPORTREPORT", "FILM[$label] project ${state.totalMs} ms, last picture $v ms, last sound $a ms")
        assertTrue("EXPORT [$label]: the picture stops at $v ms, the project has ${state.totalMs} ms (sound until $a ms)", v >= state.totalMs - 250L && v <= state.totalMs + 100L)
    }

    /** A layer in the middle of the film (1.5 s to 3.5 s of 6 s), with an effect on the main clip. */
    @Test fun e6_short_layer_does_not_end_the_film() {
        val main = Clip(id = 1, uri = asset("test.mp4"), sourceDurationMs = 6000, startMs = 0, endMs = 6000, width = 320, height = 240, fxLib = "Split4", fxAmount = 1f)
        val ov = OverlayClip(id = 2, uri = asset("greenscreen.mp4"), sourceDurationMs = 6000, startMs = 0, endMs = 2000, width = 480, height = 270, timelineStartMs = 1500, scale = .5f)
        val state = EditorState(clips = listOf(main), overlays = listOf(ov)); val em = ExportManager(ctx); val out = File(ctx.cacheDir, "out_short.mp4"); out.delete()
        runBlocking { em.exportToFile(state, ExportQuality.P720, false, out) { } }
        assertTrue("mode ${em.report?.mode}: ${em.report?.attempts}", em.report?.mode == "FULL"); wholeFilm("short", out, state)
        // the green of the layer (0, 177, 64) is nowhere in the main video: there while the layer runs, gone before and after it, and once in the middle although the main clip shows "4 Screens"
        val seen = listOf(800L, 2500L, 5000L).map { layerGreen(out, it) }; android.util.Log.e("EXPORTREPORT", "FILM[short] green of the layer at 0.8 / 2.5 / 5.0 s: $seen")
        assertTrue("the layer is not only there from 1.5 s to 3.5 s: $seen", seen[0].first < 1 && seen[1].first > 5 && seen[2].first < 1)
        assertTrue("the layer is not once in the middle: ${seen[1]}", seen[1].second < 2)
    }

    /** The phone's own decoder gives up (another app has it): the film is made with Android's own decoders, and the layer is in it. (Android 14 emulator, 30 December 2026: it was left out.) */
    @Test fun e8_a_busy_decoder_does_not_cost_the_layer() {
        val main = Clip(id = 1, uri = asset("test.mp4"), sourceDurationMs = 6000, startMs = 0, endMs = 6000, width = 320, height = 240)
        val ov = OverlayClip(id = 2, uri = asset("greenscreen.mp4"), sourceDurationMs = 6000, startMs = 0, endMs = 2000, width = 480, height = 270, timelineStartMs = 1500, scale = .5f)
        val state = EditorState(clips = listOf(main), overlays = listOf(ov)); val em = ExportManager(ctx); val out = File(ctx.cacheDir, "out_busy.mp4"); out.delete()
        em.failFirst = androidx.media3.transformer.ExportException.createForAssetLoader(IllegalStateException("busy"), androidx.media3.transformer.ExportException.ERROR_CODE_DECODER_INIT_FAILED)
        runBlocking { em.exportToFile(state, ExportQuality.P720, false, out) { } }
        val tries = em.report?.attempts?.map { it.label to it.ok }; android.util.Log.e("EXPORTREPORT", "BUSY mode=${em.report?.mode} $tries note=${em.note}")
        assertTrue("mode ${em.report?.mode}: $tries", em.report?.mode == "FULL" && tries == listOf("GPU compositor" to false, "GPU compositor, Android's own decoders" to true)); wholeFilm("busy", out, state)
        val seen = listOf(800L, 2500L, 5000L).map { layerGreen(out, it) }
        assertTrue("the layer is not only there from 1.5 s to 3.5 s: $seen", seen[0].first < 1 && seen[1].first > 5 && seen[2].first < 1)
    }

    /** The layer lies in the film where the preview shows it: [scale] of the frame wide, in its own shape, at its place, turned; in both ways of the export and for every size of the file. */
    @Test fun e7_layer_has_the_size_and_place_of_the_preview() {
        val main = Clip(id = 1, uri = asset("test.mp4"), sourceDurationMs = 6000, startMs = 0, endMs = 3000, width = 320, height = 240)
        fun layer(file: String, w: Int, h: Int, x: Float, y: Float, s: Float, r: Float) =
            OverlayClip(id = 2, uri = asset(file), sourceDurationMs = 6000, startMs = 0, endMs = 3000, width = w, height = h, timelineStartMs = 0, x = x, y = y, scale = s, rotation = r)
        val wrong = ArrayList<String>(); var n = 0
        for (soft in listOf(false, true)) for (o in listOf(layer("greenscreen.mp4", 480, 270, .5f, .5f, .5f, 0f), layer("greenscreen.mp4", 480, 270, .3f, .7f, .4f, 90f), layer("gsnoaudio.mp4", 360, 640, .6f, .4f, .5f, 0f))) {
            val state = EditorState(clips = listOf(main), overlays = listOf(o)); val em = ExportManager(ctx); em.forceCompat = soft
            val out = File(ctx.cacheDir, "out_place${n++}.mp4"); out.delete(); runBlocking { em.exportToFile(state, ExportQuality.P720, false, out) { } }
            val turned = o.rotation == 90f; val frame = 9f / 16f                                   // the frame of a new project: width / height
            val w = if (turned) o.scale * o.height / o.width else o.scale; val h = (if (turned) o.scale else o.scale * o.height / o.width) * frame
            val want = listOf(o.x - w / 2, o.y - h / 2, o.x + w / 2, o.y + h / 2).map { (it * 100).toInt() }
            for (ms in listOf(40L, 1500L)) {
                val got = greenBox(out, ms); val text = "${if (soft) "software" else "GPU"} ${o.width}x${o.height} at $ms ms: want $want, in the film $got"; android.util.Log.e("EXPORTREPORT", "PLACE $text")
                if (got == null || want.zip(got).any { (a, b) -> kotlin.math.abs(a - b) > 3 }) wrong += text
            }
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    /** The box around the green of the layer: left, top, right, bottom in percent of the picture. */
    private fun greenBox(film: File, ms: Long): List<Int>? {
        val r = android.media.MediaMetadataRetriever(); r.setDataSource(film.path); val b = r.getFrameAtTime(ms * 1000L, android.media.MediaMetadataRetriever.OPTION_CLOSEST)!!; r.release()
        val cols = IntArray(100); val rows = IntArray(100)
        for (y in 0 until b.height step 4) for (x in 0 until b.width step 4) if (green(b.getPixel(x, y))) { cols[x * 100 / b.width]++; rows[y * 100 / b.height]++ }
        val xs = cols.indices.filter { cols[it] > 3 }; val ys = rows.indices.filter { rows[it] > 3 }
        return if (xs.isEmpty() || ys.isEmpty()) null else listOf(xs.first(), ys.first(), xs.last() + 1, ys.last() + 1)
    }

    private fun green(c: Int) = android.graphics.Color.red(c) < 60 && android.graphics.Color.green(c) in 140..210 && android.graphics.Color.blue(c) in 30..110

    /** How much of the picture (percent) has the green of the layer, and how much of the outer tenths at the left and right side. */
    private fun layerGreen(film: File, ms: Long): Pair<Int, Int> {
        val r = android.media.MediaMetadataRetriever(); r.setDataSource(film.path); val b = r.getFrameAtTime(ms * 1000L, android.media.MediaMetadataRetriever.OPTION_CLOSEST)!!; r.release()
        var all = 0; var side = 0; var n = 0; var m = 0
        for (y in 0 until b.height step 4) for (x in 0 until b.width step 4) {
            val g = green(b.getPixel(x, y))
            n++; if (g) all++; if (x < b.width / 10 || x >= b.width * 9 / 10) { m++; if (g) side++ }
        }
        return 100 * all / n to 100 * side / m
    }

    private fun run(overlayAsset: String, chroma: Boolean, w: Int, h: Int, label: String) {
        val main = Clip(id = 1, uri = asset("test.mp4"), sourceDurationMs = 6000, startMs = 0, endMs = 6000, width = 320, height = 240)
        val ov = OverlayClip(id = 2, uri = asset(overlayAsset), sourceDurationMs = 6000, startMs = 0, endMs = 6000, width = w, height = h,
            timelineStartMs = 0, chroma = chroma, chromaKey = 0)
        val state = EditorState(clips = listOf(main), overlays = listOf(ov))
        val em = ExportManager(ctx)
        val out = File(ctx.cacheDir, "out_$label.mp4"); out.delete()
        var err: Throwable? = null
        try { runBlocking { em.exportToFile(state, ExportQuality.P720, false, out) { } } } catch (t: Throwable) { err = t }
        val r = em.report
        val text = "EXPORTREPORT[$label] mode=${r?.mode} ok=${r?.ok} size=${out.length()} err=${err?.javaClass?.simpleName}:${err?.message?.take(100)}\n" +
            (r?.attempts?.joinToString("\n") { "  - ${it.label}: ${if (it.ok) "OK" else "FAILED"} ${it.detail}" } ?: "") + "\n" +
            (r?.probe?.joinToString("\n") { "  * $it" } ?: "")
        println(text)
        android.util.Log.e("EXPORTREPORT", text)
        assertTrue("EXPORT [$label] did not keep the overlay:\n$text", err == null && r != null && r.mode == "FULL" && out.length() > 1000)
    }

    /** The user's case: 2 clips with a transition (overlap) + a video-only (no sound) portrait green-screen layer, keyed. */
    private fun runUser(label: String, soft: Boolean) {
        val m = asset("mainaudio.mp4")
        val a = Clip(id = 1, uri = m, sourceDurationMs = 6000, startMs = 0, endMs = 6000, width = 640, height = 360, transition = 1, transitionMs = 600)
        val b = Clip(id = 3, uri = m, sourceDurationMs = 6000, startMs = 1000, endMs = 6000, width = 640, height = 360, ovSrcMs = 600)
        val ov = OverlayClip(id = 2, uri = asset("gsnoaudio.mp4"), sourceDurationMs = 6000, startMs = 0, endMs = 5000, width = 360, height = 640,
            timelineStartMs = 2000, chroma = true, chromaKey = 0)
        val state = EditorState(clips = listOf(a, b), overlays = listOf(ov))
        val em = ExportManager(ctx)
        em.forceCompat = soft
        val out = File(ctx.cacheDir, "out_$label.mp4"); out.delete()
        var err: Throwable? = null
        try { runBlocking { em.exportToFile(state, ExportQuality.P720, false, out) { } } } catch (t: Throwable) { err = t }
        val r = em.report
        val text = "EXPORTREPORT[$label] mode=${r?.mode} ok=${r?.ok} size=${out.length()} err=${err?.javaClass?.simpleName}:${err?.message?.take(100)}\n" +
            (r?.attempts?.joinToString("\n") { "  - ${it.label}: ${if (it.ok) "OK" else "FAILED"} ${it.detail}" } ?: "") + "\n" +
            (r?.probe?.joinToString("\n") { "  * $it" } ?: "")
        println(text)
        android.util.Log.e("EXPORTREPORT", text)
        assertTrue("EXPORT [$label] did not keep the overlay:\n$text", err == null && r != null && r.kept == 1 && out.length() > 1000)
        wholeFilm(label, out, state)
    }

    @Test fun e4_user_transition_noaudio_layer() = runUser("user", false)
    @Test fun e5_user_transition_noaudio_layer_software() = runUser("usersoft", true)

    @Test fun e1_greenscreen_layer_keyed() = run("greenscreen.mp4", true, 480, 270, "keyed")
    @Test fun e2_plain_layer_no_key() = run("greenscreen.mp4", false, 480, 270, "plain")
    @Test fun e3_all_green_layer_keyed() = run("allgreen.mp4", true, 480, 270, "allgreen")
}
