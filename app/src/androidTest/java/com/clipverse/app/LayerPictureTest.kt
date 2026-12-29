package com.clipverse.app

import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.clipverse.app.feature.proeditor.Clip
import com.clipverse.app.feature.proeditor.EditorState
import com.clipverse.app.feature.proeditor.ExportManager
import com.clipverse.app.feature.proeditor.ExportQuality
import com.clipverse.app.feature.proeditor.OverlayClip
import com.clipverse.app.feature.proeditor.filterDefs
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Every single picture of a finished film with a video layer: the layer always shows its own video, never a piece of the main one.
 * (29 December 2026: on the Android 14 emulator every fifth picture was wrong once.) The lower third of the test layer is black, white and grey; the main video is grey by a filter.
 */
@RunWith(AndroidJUnit4::class)
class LayerPictureTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx = inst.targetContext
    private fun asset(name: String): Uri { val f = File(ctx.cacheDir, name); inst.context.assets.open(name).use { i -> f.outputStream().use { o -> i.copyTo(o) } }; return Uri.fromFile(f) }
    private fun say(s: String) { Log.e("EXPORTREPORT", "PICTURES $s") }

    private fun film(label: String, soft: Boolean, cut: Boolean, looks: Boolean): Int {
        val m = asset("main.mp4"); val grey = filterDefs.indexOfFirst { it.name == "Black & White" }
        fun clip(id: Long, from: Long, to: Long, tr: Int = 0, ov: Long = 0L) = Clip(id = id, uri = m, sourceDurationMs = 14_021, startMs = from, endMs = to, width = 720, height = 1624,
            filter = grey, filterAmt = 1f, transition = tr, transitionMs = 600, ovSrcMs = ov, fxLib = if (looks) "Split4" else null, fxAmount = if (looks) 1f else 0f)
        val clips = if (cut) listOf(clip(1, 0, 6_600, tr = 2), clip(3, 7_200, 14_021, ov = 600)) else listOf(clip(1, 0, 14_021))
        val layer = OverlayClip(id = 2, uri = asset("layer.mp4"), sourceDurationMs = 9_021, startMs = 0, endMs = 9_021, width = 1080, height = 1920, timelineStartMs = 2_546, scale = .5f)
        val state = EditorState(clips = clips, overlays = listOf(layer)); val em = ExportManager(ctx); em.softDecoders = soft
        val out = File(ctx.cacheDir, "pictures.mp4"); out.delete(); val t0 = System.currentTimeMillis()
        runBlocking { em.exportToFile(state, ExportQuality.P720, false, out) { } }
        val took = System.currentTimeMillis() - t0
        val r = MediaMetadataRetriever(); r.setDataSource(out.path); val n = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)!!.toInt()
        val wrong = ArrayList<Int>(); var seen = 0; var i = 80; val end = 340.coerceAtMost(n)          // 30 pictures a second: 2.7 s to 11.3 s, the layer is there from 2.55 s to 11.57 s
        val p = MediaMetadataRetriever.BitmapParams().apply { preferredConfig = Bitmap.Config.ARGB_8888 }
        while (i < end) {
            val k = minOf(6, end - i); r.getFramesAtIndex(i, k, p).forEachIndexed { j, b -> seen++; if (coloured(b) > 45) wrong += i + j; b.recycle() }; i += k
        }
        r.release(); say("$label: $n pictures in $took ms, ${em.report?.mode}, looked at $seen, wrong ${wrong.size} ${wrong.take(40)}"); return wrong.size
    }

    /** percent of strongly coloured points in the lower third of the layer (it lies in the middle: 25 to 75 % wide and high) */
    private fun coloured(b: Bitmap): Int {
        var n = 0; var c = 0
        for (y in b.height * 61 / 100 until b.height * 72 / 100 step 6) for (x in b.width * 28 / 100 until b.width * 72 / 100 step 6) { val v = b.getPixel(x, y); val r = Color.red(v); val g = Color.green(v); val l = Color.blue(v); n++; if (maxOf(r, g, l) - minOf(r, g, l) > 90) c++ }
        return 100 * c / n
    }

    @Test fun a_which() {
        val t = com.clipverse.app.feature.proeditor.GlTry; val w = ArrayList<String>()
        for ((r, e, c) in listOf(Triple(true, true, true), Triple(false, true, true), Triple(false, false, true), Triple(false, true, false), Triple(true, false, true))) {
            t.reset = r; t.endPad = e; t.canvas = c; w += "reset=$r endPad=$e canvas=$c: ${film("reset=$r endPad=$e canvas=$c", false, true, false)}"
        }
        t.reset = true; t.endPad = true; t.canvas = true; say(w.joinToString(" | ")); assertTrue(w.joinToString("\n"), w.all { it.endsWith(": 0") })
    }

    @Test fun phoneDecoders() { val w = listOf(film("phone, one clip, looks", false, false, true), film("phone, cut, looks", false, true, true), film("phone, cut, plain", false, true, false), film("phone, cut, looks again", false, true, true)); assertTrue("wrong pictures: $w", w.all { it == 0 }) }
    @Test fun softwareDecoders() { val w = listOf(film("software, one clip, looks", true, false, true), film("software, cut, looks", true, true, true), film("software, cut, looks again", true, true, true)); assertTrue("wrong pictures: $w", w.all { it == 0 }) }
}
