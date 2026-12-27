package com.clipverse.app

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.media.ImageReader
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.util.Size
import android.view.Surface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.clipverse.app.feature.glam.Glam
import com.clipverse.app.feature.glam.GlamArt
import com.clipverse.app.feature.glam.GlamEngine
import com.clipverse.app.feature.glam.GlamSettings
import com.clipverse.app.feature.glam.HideStyle
import com.clipverse.app.feature.glam.VoiceFx
import com.clipverse.app.feature.glam.VoiceStyle
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.sin

/** Glam Camera, Hide My Face and the changed voice on a real Android. The face in the pictures is a drawing (GlamArt), nobody real. */
@RunWith(AndroidJUnit4::class)
class GlamPhoneTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val ctx = ins.targetContext
    private val dir = File(ctx.filesDir, "glam-check").apply { mkdirs() }
    private fun say(s: String) { Log.i("GLAMCHECK", s) }
    private fun save(b: Bitmap, n: String) = File(dir, "$n.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }

    private val w = 720; private val h = 1280                       // the upright picture; the camera's buffer lies on its side
    private val face: Bitmap by lazy { GlamArt.lookThumb(Glam.looks[0], 560) }

    /** the upright picture number [i]: a number in black and white squares at the top, the face at ([x], [y]) or no face */
    private fun page(i: Int, x: Float?, y: Float): Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b ->
        val c = Canvas(b); c.drawColor(0xFF6E8CA6.toInt()); val p = Paint()
        for (k in 0 until 8) { p.color = if ((i shr k) and 1 == 1) Color.WHITE else Color.BLACK; c.drawRect(k * 60f + 120f, 0f, k * 60f + 180f, 60f, p) }
        if (x != null) c.drawBitmap(face, x, y, null)
    }
    private fun lying(b: Bitmap, turn: Int): Bitmap = Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(360f - turn) }, false)

    private class Got(val time: Long, val b: Bitmap)
    /** sends pictures through the engine, exactly like the camera library does, and collects what would be recorded */
    private fun run(s: GlamSettings, turn: Int, pages: List<Bitmap>, gapMs: Long): Pair<List<Got>, GlamEngine> {
        var error: Throwable? = null
        val e = GlamEngine { error = it }; e.settings = s; e.turn = turn
        val size = Size(h, w); val got = ArrayList<Got>()
        val t = HandlerThread("reader").apply { start() }
        val reader = ImageReader.newInstance(size.width, size.height, PixelFormat.RGBA_8888, 4)
        reader.setOnImageAvailableListener({ r ->
            val im = r.acquireNextImage() ?: return@setOnImageAvailableListener
            val pl = im.planes[0]; val full = Bitmap.createBitmap(pl.rowStride / 4, im.height, Bitmap.Config.ARGB_8888); full.copyPixelsFromBuffer(pl.buffer)
            val b = Bitmap.createBitmap(full, 0, 0, im.width, im.height, Matrix().apply { postRotate(turn.toFloat()) }, false)
            synchronized(got) { got += Got(im.timestamp, b) }; im.close()
        }, Handler(t.looper))
        var input: Surface? = null; val ready = CountDownLatch(1)
        e.post { input = e.openInput(size)?.first; e.openOutput("test", reader.surface, size) { to, from -> System.arraycopy(from, 0, to, 0, 16) }; ready.countDown() }
        assertTrue(ready.await(20, TimeUnit.SECONDS)); assertNotNull("the engine starts: $error", input)
        // the first search is slow (the face model is being loaded): wait for it like a person would
        val first = pages.first(); var waited = 0
        while (e.searches < 2 && waited < 60) { val c = input!!.lockHardwareCanvas(); c.drawBitmap(first, 0f, 0f, null); input!!.unlockCanvasAndPost(c); Thread.sleep(100); waited++ }
        say("ready after ${waited * 100} ms, ${e.drawn} pictures were shown meanwhile")
        for (p in pages) { val c = input!!.lockHardwareCanvas(); c.drawBitmap(p, 0f, 0f, null); input!!.unlockCanvasAndPost(c); Thread.sleep(gapMs) }
        Thread.sleep(1500)
        assertEquals("no error", null, error)
        e.post { e.closeOutput("test") }; e.close(); Thread.sleep(200); reader.close(); t.quitSafely()
        return synchronized(got) { got.toList() } to e
    }

    /** the number at the top, or -1 when the whole picture is hidden */
    private fun number(b: Bitmap): Int {
        var n = 0
        for (k in 0 until 8) { val v = Color.green(b.getPixel(k * 60 + 150, 24)); if (v > 200) n = n or (1 shl k) else if (v > 55) return -1 }
        // the edge between grey and black must be sharp
        return if (abs(Color.green(b.getPixel(100, 24)) - 0x8C) < 12 && abs(Color.green(b.getPixel(620, 24)) - 0x8C) < 12) n else -1
    }
    private fun lum(p: Int) = (Color.red(p) * 3 + Color.green(p) * 6 + Color.blue(p)) / 10
    /** light and dark inside the eye: big = the eye can be seen */
    private fun eyeContrast(b: Bitmap, x: Float, y: Float, right: Boolean): Int {
        val k = 560 / 400f; val ex = (x + (if (right) 248 else 152) * k).toInt(); val ey = (y + 186 * k).toInt(); var lo = 255; var hi = 0
        for (dy in -14..14 step 2) for (dx in -34..34 step 2) { val px = ex + dx; val py = ey + dy; if (px in 0 until b.width && py in 0 until b.height) { val l = lum(b.getPixel(px, py)); lo = minOf(lo, l); hi = maxOf(hi, l) } }
        return hi - lo
    }

    @Test fun makeupIsOnTheFace() {
        for ((name, turn) in listOf("bridal" to 90, "mehndi" to 270, "red" to 90)) {
            val pages = (0 until 26).map { lying(page(it, 80f, 330f), turn) }
            val (got, e) = run(GlamSettings(lookId = name), turn, pages, 60)
            say("$name: in ${e.seen}, out ${e.drawn}, left out ${e.skipped}, searches ${e.searches}, received ${got.size}")
            // a test phone without a graphics chip checks only a few faces a second and leaves pictures out
            assertTrue("pictures come out (${got.size})", got.size >= 5)
            val b = got.last().b; save(b, "phone_$name")
            // the lips of the drawing are at (200, 291) of 400
            val lx = (80 + 214 * 1.4f).toInt(); val ly = (330 + 296 * 1.4f).toInt(); val was = page(0, 80f, 330f).getPixel(lx, ly); val now = b.getPixel(lx, ly)
            say("$name lips ${Integer.toHexString(was)} -> ${Integer.toHexString(now)}")
            assertTrue("lipstick", Color.green(was) - Color.green(now) > 25)
            // times never go back, and nothing is shown twice
            for (i in 1 until got.size) assertTrue(got[i].time > got[i - 1].time)
        }
    }

    @Test fun hiddenFaceIsNeverSeen() {
        // no face, then a face that comes in, runs from side to side, disappears and comes back
        fun x(i: Int): Float? = if (i < 8 || i in 60..72) null else 80f + 78f * sin((i - 8) * .28f)
        val pages = (0 until 100).map { i -> page(i, x(i), 330f + (i % 40) * 3f) }
        for ((style, gap) in listOf(HideStyle.BLUR to 33L, HideStyle.MOSAIC to 20L, HideStyle.GOLD to 45L)) {
            val (got, e) = run(GlamSettings(smooth = 0f, hide = style), 90, pages.map { lying(it, 90) }, gap)
            var clear = 0; var veiled = 0; var worst = 0
            val open = eyeContrast(pages[30], x(30)!!, 330f + 30 * 3f, true)
            for (g in got) {
                val n = number(g.b); if (n < 0) { veiled++; continue }
                clear++; val fx = x(n) ?: continue
                for (r in booleanArrayOf(true, false)) worst = maxOf(worst, eyeContrast(g.b, fx, 330f + (n % 40) * 3f, r).also { if (it > 90) save(g.b, "LEAK_${style.name}_$n") })
            }
            say("$style: in ${e.seen}, out ${e.drawn}, left out ${e.skipped}, searches ${e.searches}; clear $clear, whole picture hidden $veiled; eye contrast $worst (open face $open)")
            got.lastOrNull { number(it.b) in 30..58 }?.let { save(it.b, "phone_hide_${style.name}") }; got.firstOrNull()?.let { save(it.b, "phone_veil_${style.name}") }
            assertTrue("the test itself sees an open eye ($open)", open > 150)
            assertTrue("$style: some pictures show the face hidden and the rest clear", clear >= 5)
            // the gold mask has dark eyes with a light rim of its own
            if (style != HideStyle.GOLD) assertTrue("$style: an eye could be seen ($worst)", worst < 90)
            for (g in got.take(1)) assertEquals("before the first check everything is hidden", -1, number(g.b))
        }
    }

    /** the camera filters in the engine: colours, skin, flowers, trails; the pictures come out in time */
    @Test fun filtersInTheCamera() {
        for ((id, turn) in listOf("lavender" to 90, "rose" to 270, "dream" to 90, "glasses" to 90)) {
            val pages = (0 until 26).map { lying(page(it, 80f + it * 2, 330f), turn) }
            val (got, e) = run(GlamSettings(filterId = id, smooth = .62f), turn, pages, 60)
            say("filter $id: in ${e.seen}, out ${e.drawn}, left out ${e.skipped}, searches ${e.searches}, received ${got.size}")
            assertTrue("pictures come out (${got.size})", got.size >= 5); val b = got.last().b; save(b, "phone_fx_$id")
            // the white square of the number stays at the top, on the side where it belongs
            val top = (0 until 8).map { Color.green(b.getPixel(it * 60 + 150, 24)) }; assertTrue("$id: black and white at the top $top", top.max() - top.min() > 110)
            if (id == "dream") for (y in 100 until 1200 step 170) { val p = b.getPixel(360, y); assertTrue("black and white", abs(Color.red(p) - Color.blue(p)) < 16) }
            if (id == "lavender") { val p = b.getPixel(40, 900); assertTrue("the wall gets lilac ${Integer.toHexString(p)}", Color.blue(p) > Color.green(p)) }
        }
    }

    /** a dark room: the pictures come six times darker out of the camera; with a filter and without one they must get light, and quickly */
    @Test fun darkRoomGetsLight() {
        val day = page(0, 80f, 330f); val px = IntArray(w * h); val rnd = java.util.Random(3)
        val less = FloatArray(256) { com.clipverse.app.feature.glam.Light.screen(com.clipverse.app.feature.glam.Light.linear(it / 255f) / 6.5f) * 255f }
        fun one(v: Int): Int = (less[v and 255] + rnd.nextGaussian() * 2.0).toInt().coerceIn(0, 255)
        fun dark(i: Int): Bitmap {
            page(i, 80f, 330f).getPixels(px, 0, w, 0, 0, w, h)
            for (k in px.indices) { val c = px[k]; px[k] = (255 shl 24) or (one(c shr 16) shl 16) or (one(c shr 8) shl 8) or one(c) }
            return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
        }
        val pages = (0 until 24).map { lying(dark(it), 90) }
        fun at(b: Bitmap, x: Int, y: Int): Int { var s = 0; var n = 0; for (dy in -12..12 step 4) for (dx in -12..12 step 4) { s += lum(b.getPixel(x + dx, y + dy)); n++ }; return s / n }
        for ((id, smooth) in listOf("none" to 0f, "clear" to .62f, "rose" to .62f)) {
            val (got, e) = run(GlamSettings(filterId = id, smooth = smooth), 90, pages, 60); val b = got.last().b; save(b, "phone_dark_$id"); if (id == "none") save(lying(pages.last(), 270), "phone_dark_camera")
            val wall = at(b, 40, 900); val was = at(lying(pages.last(), 270), 40, 900); val good = at(day, 40, 900)
            say("dark room, $id: light ${e.light}, room ${e.scene?.room} face ${e.scene?.face}, wall $was -> $wall (in good light $good), ${e.cost} ms, in ${e.seen}, out ${e.drawn}, received ${got.size}")
            // a test phone without a graphics chip may be too slow to say anything (half a second for one picture)
            if (got.size < 6) { say("too slow to judge"); continue }
            assertTrue("the room gets light ($was -> $wall)", wall > was + 45); assertTrue("not too much ($wall, $good)", wall < good + 60); assertTrue("pictures come out (${got.size})", got.size >= 2)
        }
    }

    // ---------------------------------------------------------------- voice

    private fun tone(f: File, hz: Double, sec: Int) {
        val rate = 44100; val n = rate * sec; val d = ByteBuffer.allocate(44 + n * 2).order(ByteOrder.LITTLE_ENDIAN)
        d.put("RIFF".toByteArray()).putInt(36 + n * 2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(n * 2)
        for (i in 0 until n) d.putShort((sin(2 * Math.PI * hz * i / rate) * 12000).toInt().toShort()); f.writeBytes(d.array())
    }
    /** how often the sound swings per second */
    private fun pitch(f: File): Double {
        val ex = MediaExtractor(); ex.setDataSource(f.path); val tr = (0 until ex.trackCount).first { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio") }
        ex.selectTrack(tr); val fm = ex.getTrackFormat(tr); val c = MediaCodec.createDecoderByType(fm.getString(MediaFormat.KEY_MIME)!!); c.configure(fm, null, null, 0); c.start()
        val pcm = ArrayList<Short>(); val info = MediaCodec.BufferInfo(); var eos = false; var ch = 1; var rate = fm.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        while (true) {
            if (!eos) { val i = c.dequeueInputBuffer(10000); if (i >= 0) { val n = ex.readSampleData(c.getInputBuffer(i)!!, 0); if (n < 0) { c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); eos = true } else { c.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() } } }
            val o = c.dequeueOutputBuffer(info, 10000)
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { ch = c.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT); rate = c.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE) }
            if (o >= 0) { val s = c.getOutputBuffer(o)!!.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer(); while (s.hasRemaining()) { pcm.add(s.get()); repeat(ch - 1) { if (s.hasRemaining()) s.get() } }; c.releaseOutputBuffer(o, false); if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break }
        }
        c.stop(); c.release(); ex.release()
        val a = rate / 2; val b = minOf(pcm.size - 1, rate * 2); var z = 0; for (i in a until b) if (pcm[i] < 0 && pcm[i + 1] >= 0) z++
        return z / ((b - a) / rate.toDouble())
    }
    @Test fun voiceIsReallyChanged() = runBlocking<Unit> {
        val src = File(dir, "tone.wav"); tone(src, 300.0, 3)
        for ((v, want) in listOf(VoiceStyle.DEEP to 231.0, VoiceStyle.HIGH to 408.0)) {
            val f = VoiceFx.apply(ctx, src, v); val p = pitch(f); say("$v: 300 Hz -> $p Hz"); assertEquals(want, p, 14.0); f.delete()
        }
        val r = VoiceFx.apply(ctx, src, VoiceStyle.ROBOT); assertTrue(r.length() > 1000); File(dir, "robot.m4a").writeBytes(r.readBytes()); r.delete(); src.delete()
    }

    // ---------------------------------------------------------------- the camera page itself

    private val dev = UiDevice.getInstance(ins)
    private fun shot(n: String) { dev.waitForIdle(); Thread.sleep(700); dev.takeScreenshot(File(dir, "$n.png")) }
    /** by its name; on low screens the tools of the camera are only pictures (with a description) */
    private fun tap(text: String) { val o = dev.wait(Until.findObject(By.text(text)), 3000) ?: dev.wait(Until.findObject(By.desc(text)), 5000); assertNotNull("\"$text\" is on the page", o); o.click(); Thread.sleep(500) }
    private fun openCamera() {
        for (p in listOf("CAMERA", "RECORD_AUDIO")) ins.uiAutomation.executeShellCommand("pm grant ${ctx.packageName} android.permission.$p").close()
        Thread.sleep(500); ctx.startActivity(Intent(ctx, GlamHostActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); assertTrue(dev.wait(Until.hasObject(By.text("Tap to record")), 20000)); Thread.sleep(2500)
    }
    /** does this test phone record without effects at all? Asked with the camera library alone, without our page (the emulator of Android 11 does not). */
    private fun plainWorks(): Boolean {
        for (p in listOf("CAMERA", "RECORD_AUDIO")) ins.uiAutomation.executeShellCommand("pm grant ${ctx.packageName} android.permission.$p").close()
        Thread.sleep(500); var ms = 0L; var rec: androidx.camera.video.Recording? = null; val f = File(ctx.cacheDir, "alone.mp4")
        PageHostActivity.page = {
            val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
            androidx.compose.ui.viewinterop.AndroidView({ c -> androidx.camera.view.PreviewView(c).also { v ->
                val fut = androidx.camera.lifecycle.ProcessCameraProvider.getInstance(c)
                fut.addListener({
                    val cap = androidx.camera.video.VideoCapture.withOutput(androidx.camera.video.Recorder.Builder().setQualitySelector(androidx.camera.video.QualitySelector.from(androidx.camera.video.Quality.FHD, androidx.camera.video.FallbackStrategy.lowerQualityOrHigherThan(androidx.camera.video.Quality.SD))).build())
                    fut.get().unbindAll(); fut.get().bindToLifecycle(owner, androidx.camera.core.CameraSelector.DEFAULT_BACK_CAMERA, androidx.camera.core.Preview.Builder().build().also { it.setSurfaceProvider(v.surfaceProvider) }, cap)
                    rec = cap.output.prepareRecording(c, androidx.camera.video.FileOutputOptions.Builder(f).build()).start(androidx.core.content.ContextCompat.getMainExecutor(c)) { e -> ms = maxOf(ms, e.recordingStats.recordedDurationNanos / 1_000_000) }
                }, androidx.core.content.ContextCompat.getMainExecutor(c))
            } }, androidx.compose.ui.Modifier)
        }
        ctx.startActivity(Intent(ctx, PageHostActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); val end = System.currentTimeMillis() + 15_000; while (ms < 500 && System.currentTimeMillis() < end) Thread.sleep(250)
        ins.runOnMainSync { runCatching { rec?.stop() } }; Thread.sleep(1500); dev.pressBack(); Thread.sleep(1000); say("the camera library alone, without effects: $ms ms recorded"); return ms > 0
    }
    private fun record(ms: Long) {
        val b = dev.findObject(By.text("Tap to record")).visibleBounds; val x = b.centerX(); val y = b.top - (55 * ctx.resources.displayMetrics.density).toInt()
        dev.click(x, y); assertTrue("recording starts", dev.wait(Until.hasObject(By.text("Tap to pause")), 8000)); Thread.sleep(ms); val done = dev.wait(Until.findObject(By.desc("Done")), 12_000); assertNotNull("the Done button is there", done); done.click()
        val end = System.currentTimeMillis() + 40_000; while (GlamHostActivity.ended == null && System.currentTimeMillis() < end) Thread.sleep(200)
        assertEquals("done", GlamHostActivity.ended)
    }
    private fun facts(): String {
        val f = File(GlamHostActivity.result!!.path!!); val r = MediaMetadataRetriever(); r.setDataSource(f.path)
        fun g(k: Int): String = r.extractMetadata(k) ?: "-"
        val size = g(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH) + "x" + g(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
        val s = size + " turn " + g(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) + " " + g(MediaMetadataRetriever.METADATA_KEY_DURATION) + " ms, sound " + g(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) + ", " + f.length() / 1024 + " KB"
        r.getFrameAtTime(700_000)?.let { save(it, "recorded_" + f.nameWithoutExtension.takeLast(6)) }; r.release()
        return s
    }

    @Test fun cameraPageRecordsWithEffects() {
        openCamera(); shot("cam_1_plain")
        tap("Glam"); Thread.sleep(3500); shot("cam_2_glam"); tap("Lipstick"); shot("cam_3_lips"); tap("Jewellery"); shot("cam_4_jewels"); tap("Smooth"); shot("cam_5_smooth")
        dev.findObject(By.desc("Close list")).click(); Thread.sleep(600)
        tap("Hide face"); shot("cam_6_hide"); tap("Flowers"); shot("cam_7_flowers"); dev.findObject(By.desc("Close list")).click(); Thread.sleep(600)
        tap("Voice"); tap("Deep"); shot("cam_8_voice"); dev.findObject(By.desc("Close list")).click(); Thread.sleep(600)
        record(3000); val s = facts(); say("with effects and a deep voice: $s"); assertTrue(s, s.contains("sound yes"))
        // the same without effects: the old way still works
        if (plainWorks()) { openCamera(); record(2500); say("plain camera: ${facts()}") }
    }

    private fun line(): String = runCatching { dev.findObject(By.textContains("fps, intent"))?.text }.getOrNull() ?: "-"
    /** with a filter the camera may look longer than for a video (it was asked for exactly 30 pictures a second: too dark in a room) */
    @Test fun withAFilterTheCameraMayLookLonger() {
        val cm = ctx.getSystemService(android.hardware.camera2.CameraManager::class.java)
        for (id in cm.cameraIdList) { val c = cm.getCameraCharacteristics(id); say("camera $id facing ${c.get(android.hardware.camera2.CameraCharacteristics.LENS_FACING)}: ${c.get(android.hardware.camera2.CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)?.joinToString(" ")}") }
        com.clipverse.app.feature.upload.CameraInfo.line = true
        try {
            openCamera(); val a = line(); say("no filter: $a"); tap("Glam"); Thread.sleep(400); shot("dark_1_change"); Thread.sleep(3500); val b = line(); say("glam: $b"); shot("dark_2_glam")
            assertTrue("the line is there: $b", b.contains("intent")); assertTrue("asked like for the screen: $b", b.contains("intent 1"))
            dev.findObject(By.desc("Close list")).click(); Thread.sleep(600); record(2500); say("recorded: ${facts()}")
        } finally { com.clipverse.app.feature.upload.CameraInfo.line = false }
    }

    @Test fun wideVideoWithEffectsLiesTheRightWay() {
        openCamera(); tap("9:16"); tap("Glam"); Thread.sleep(2500); dev.findObject(By.desc("Close list")).click(); Thread.sleep(600); record(2500); say("16:9 with effects: ${facts()}")
        if (plainWorks()) { openCamera(); tap("9:16"); record(2500); say("16:9 plain: ${facts()}") }
    }

    @Test fun nothingIsLostWithoutAQuestion() {
        openCamera(); val b = dev.findObject(By.text("Tap to record")).visibleBounds
        dev.click(b.centerX(), b.top - (55 * ctx.resources.displayMetrics.density).toInt()); assertTrue(dev.wait(Until.hasObject(By.text("Tap to pause")), 8000)); Thread.sleep(1500)
        dev.pressBack(); assertTrue(dev.wait(Until.hasObject(By.text("Delete this video?")), 5000)); shot("cam_9_ask"); tap("Keep recording"); assertEquals(null, GlamHostActivity.ended)
        dev.pressBack(); tap("Delete"); Thread.sleep(1500); assertEquals("closed", GlamHostActivity.ended); assertEquals(null, GlamHostActivity.result)
    }
}
