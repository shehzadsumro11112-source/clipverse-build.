package com.clipverse.app

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.clipverse.app.feature.style.StyleInput
import com.clipverse.app.feature.style.StyleKind
import com.clipverse.app.feature.style.StylePhoto
import com.clipverse.app.feature.style.StylePlan
import com.clipverse.app.feature.style.StyleRenderer
import com.clipverse.app.feature.style.StyleSamples
import com.clipverse.app.feature.style.StyleScreen
import com.clipverse.app.feature.style.StyleSound
import com.clipverse.app.feature.style.StyleTune
import com.clipverse.app.feature.style.StyleViewModel
import com.clipverse.app.feature.wish.WishExporter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs
import kotlin.math.sqrt

/** Style videos, the create cards and Safe Mode's page on a real Android. All pictures in it are drawings. */
@RunWith(AndroidJUnit4::class)
class HerPhoneTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val ctx = ins.targetContext
    private val dir = File(ctx.filesDir, "glam-check").apply { mkdirs() }
    private fun say(s: String) { Log.i("GLAMCHECK", s) }

    private class Sound(val seconds: Float, val rate: Int, val loud: FloatArray)    // loud = strength of every tenth of a second
    private fun sound(f: File): Sound {
        val ex = MediaExtractor(); ex.setDataSource(f.path); val tr = (0 until ex.trackCount).first { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio") }
        ex.selectTrack(tr); val fm = ex.getTrackFormat(tr); val c = MediaCodec.createDecoderByType(fm.getString(MediaFormat.KEY_MIME)!!); c.configure(fm, null, null, 0); c.start()
        val info = MediaCodec.BufferInfo(); var eos = false; var ch = fm.getInteger(MediaFormat.KEY_CHANNEL_COUNT); var rate = fm.getInteger(MediaFormat.KEY_SAMPLE_RATE); val out = ArrayList<Float>(); var sum = 0.0; var n = 0; var total = 0L
        while (true) {
            if (!eos) { val i = c.dequeueInputBuffer(10000); if (i >= 0) { val k = ex.readSampleData(c.getInputBuffer(i)!!, 0); if (k < 0) { c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); eos = true } else { c.queueInputBuffer(i, 0, k, ex.sampleTime, 0); ex.advance() } } }
            val o = c.dequeueOutputBuffer(info, 10000)
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { ch = c.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT); rate = c.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE) }
            if (o >= 0) { val s = c.getOutputBuffer(o)!!.order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer(); while (s.hasRemaining()) { val v = s.get().toDouble(); sum += v * v; if (++n == rate * ch / 10) { out += sqrt(sum / n).toFloat(); sum = 0.0; n = 0 }; total++ }; c.releaseOutputBuffer(o, false); if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break }
        }
        c.stop(); c.release(); ex.release(); return Sound(total / ch / rate.toFloat(), rate, out.toFloatArray())
    }

    private fun check(f: File, inp: StyleInput, music: Boolean) {
        val r = MediaMetadataRetriever(); r.setDataSource(f.path); fun g(k: Int) = r.extractMetadata(k)
        val total = StylePlan(inp).total; val ms = g(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toInt(); val w = g(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)!!.toInt(); val h = g(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)!!.toInt()
        assertTrue("${inp.kind}: length $ms of ${total * 1000}", abs(ms - total * 1000) < 250); assertEquals(9f / 16f, w / h.toFloat(), .01f)
        if (music) {
            val s = sound(f); val body = s.loud.copyOfRange(5, (total * 10).toInt() - 16); val end = s.loud.takeLast(3).average()
            say("${inp.kind} sound ${s.seconds} s, middle ${body.average().toInt()} quietest tenth ${body.min().toInt()}, end ${end.toInt()}")
            assertTrue("sound as long as the video: ${s.seconds} / $total", abs(s.seconds - total) < .2f); assertTrue("no hole in the music", body.min() > body.average() * .08f); assertTrue("it gets quiet at the end", end < body.average() * .5f)
        } else assertEquals("no sound", null, g(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO))
        val same = StyleRenderer(ctx, inp, w); var worst = 0f
        for (k in 0..8) {
            val t = (total - .1f) * k / 8; val got = r.getFrameAtTime((t * 1_000_000).toLong(), MediaMetadataRetriever.OPTION_CLOSEST); assertNotNull("picture at $t", got)
            val want = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); same.draw(Canvas(want), t); var sum = 0L; var n = 0
            for (y in 10 until h step 23) for (x in 10 until w step 23) { val a = got!!.getPixel(x, y); val b = want.getPixel(x, y); sum += abs(Color.red(a) - Color.red(b)) + abs(Color.green(a) - Color.green(b)) + abs(Color.blue(a) - Color.blue(b)); n += 3 }
            worst = maxOf(worst, sum / n.toFloat())
        }
        say("${inp.kind} ${w}x$h ${f.length() / 1024} KB, biggest difference to the preview $worst"); assertTrue("${inp.kind} looks like the preview ($worst)", worst < 22f)
        r.release(); same.release()
    }

    @Test fun everyStyleBecomesAVideo() = runBlocking<Unit> {
        for (k in StyleKind.entries) {
            val inp = StyleInput(k, 1, by = "@sara.designs", time = "45 min", serves = "4 people", ingredients = StyleSamples.ingredients, photos = StyleSamples.of(k)); make(inp, k.tune, "style_$k")
        }
        // ten photos: longer than the tune, the middle part is played again
        val s = StyleSamples.of(StyleKind.OUTFIT); val ten = StyleInput(StyleKind.OUTFIT, 0, photos = (0 until 10).map { StylePhoto(it.toLong(), s[it % 4].bitmap, "Look number ${it + 1}") }); make(ten, StyleTune.CHIC, "style_ten")
        make(StyleInput(StyleKind.MEHNDI, 2, photos = StyleSamples.of(StyleKind.MEHNDI).take(1)), StyleTune.NONE, "style_silent")
    }
    private suspend fun make(inp: StyleInput, tune: StyleTune, name: String) {
        val f = File(dir, "$name.mp4"); val total = StylePlan(inp).total; val t0 = System.currentTimeMillis(); var last = 0
        WishExporter.movie(ctx, total, { d -> StyleSound.cut(ctx, tune, total, d) }, f, { w -> StyleRenderer(ctx, inp, w).let { WishExporter.Artist(it::draw, it::release) } }) { p -> assertTrue(p >= last); last = p }
        say("$name: $total s of video in ${System.currentTimeMillis() - t0} ms"); assertEquals(100, last); check(f, inp, tune != StyleTune.NONE)
    }

    private val dev = UiDevice.getInstance(ins)
    private fun shot(n: String) { Thread.sleep(500); dev.takeScreenshot(File(dir, "her_$n.png")) }
    /** finds a text; what the system remembers of the page is thrown away first (Android 14 sometimes keeps the page from before a swipe) */
    private fun look(text: String) = run { dev.waitForIdle(900); if (android.os.Build.VERSION.SDK_INT >= 34) runCatching { ins.uiAutomation.clearCache() }; dev.findObject(By.textContains(text)) }
    private fun texts() = runCatching { dev.findObjects(By.text(java.util.regex.Pattern.compile(".+"))).map { it.text } }.getOrDefault(emptyList())
    private fun <T> again(f: () -> T): T { repeat(6) { try { return f() } catch (e: Throwable) { Thread.sleep(700) } }; return f() }
    private fun show(page: @Composable () -> Unit) { PageHostActivity.page = page; ctx.startActivity(Intent(ctx, PageHostActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)); Thread.sleep(2500) }

    @Test fun stylePagesWork() {
        val vm = StyleViewModel(ctx.applicationContext as Application); var posted: Uri? = null
        show { StyleScreen(null, {}, { posted = it }, vm) }
        assertNotNull(dev.wait(Until.findObject(By.text("Mehndi Designs")), 15_000)); Thread.sleep(3000); shot("1_pick")
        var n = 0; while (look("Before & After") == null && n++ < 6) { dev.swipe(dev.displayWidth / 2, dev.displayHeight * 7 / 10, dev.displayWidth / 2, dev.displayHeight * 4 / 10, 20); Thread.sleep(1000) }
        val card = look("Before & After"); if (card == null) { shot("1b_not_found"); say("on the page: ${texts()}") }; assertNotNull("the card", card); card!!.click(); assertNotNull(dev.wait(Until.findObject(By.text("Make video")), 8000)); Thread.sleep(3000); shot("2_example")
        val files = StyleSamples.of(StyleKind.GLOW).mapIndexed { i, p -> File(ctx.cacheDir, "test$i.jpg").also { f -> f.outputStream().use { p.bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) } }.let(Uri::fromFile) }
        ins.runOnMainSync { vm.add(files) }; val until = System.currentTimeMillis() + 15_000; while (vm.photos.size < 2 && System.currentTimeMillis() < until) Thread.sleep(200)
        assertEquals("the photos are in the list (${vm.problem})", 2, vm.photos.size); assertNotNull(dev.wait(Until.findObject(By.text("Before")), 5000)); Thread.sleep(3000); shot("3_photos")
        // on low screens the second photo lies further down
        var m = 0; while (dev.findObject(By.clazz("android.widget.EditText")) == null && m++ < 4) { dev.swipe(dev.displayWidth / 2, dev.displayHeight * 78 / 100, dev.displayWidth / 2, dev.displayHeight * 64 / 100, 20); Thread.sleep(900) }
        again { dev.findObjects(By.clazz("android.widget.EditText"))[0].text = "Bridal makeup" }; Thread.sleep(1500); shot("4_typing")
        dev.wait(Until.findObject(By.text("Make video")), 5000)!!.click(); Thread.sleep(1200); shot("5_making")
        assertNotNull("the video is ready (${vm.problem})", dev.wait(Until.findObject(By.text("Post on ClipVerse")), 150_000)); Thread.sleep(2500); shot("6_done")
        dev.findObject(By.text("Post on ClipVerse")).click(); Thread.sleep(800); assertNotNull("goes to the post page", posted); assertTrue(ctx.contentResolver.openInputStream(posted!!)!!.use { it.read() } >= 0)
        dev.pressBack(); assertNotNull("back to the edit page with everything still there", dev.wait(Until.findObject(By.text("Make video")), 5000)); assertEquals(2, vm.photos.size); Thread.sleep(800); dev.pressBack(); assertNotNull(dev.wait(Until.findObject(By.text("Style videos")), 5000)); shot("7_back")
    }

    /** The real first page with its ad (an emulator gets a test ad): pictures to look at. The line lies right above the ad, the ad does not touch the menu. */
    @Test fun feedWithTheAd() {
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)); Thread.sleep(28_000); shot("feed_ad_1"); Thread.sleep(8000); shot("feed_ad_2")
        dev.findObject(By.text("Home"))?.click(); Thread.sleep(12_000); shot("feed_ad_3_home"); dev.pressHome()
    }

    @Test fun createCardsAndSafeMode() {
        val went = ArrayList<String>()
        show { Column(Modifier.padding(top = 60.dp)) { com.clipverse.app.feature.home.CreateRow({ went += "wish" }, { went += "style" }, { went += it.name }) } }
        Thread.sleep(2500); shot("8_cards")
        val y = (180 * ctx.resources.displayMetrics.density).toInt()
        assertTrue(dev.wait(Until.hasObject(By.textContains("Catch It")), 8000))
        for (t in listOf("Photo effects", "Glam Camera", "Style videos", "Hide My Face")) {
            var n = 0
            while (n++ < 12) {
                // the card must stand in the picture, not only look out at the side
                val o = runCatching { look(t)?.takeIf { it.visibleBounds.width() > dev.displayWidth / 5 } }.getOrNull()
                if (o != null) { Thread.sleep(700); if (runCatching { look(t)!!.click() }.isSuccess) break }
                if (n == 1 || n == 6) say("looking for $t: ${texts()}")
                dev.swipe(dev.displayWidth * 8 / 10, y, dev.displayWidth * 2 / 10, y, 24); Thread.sleep(1100)
            }
            Thread.sleep(500)
        }
        shot("8b_cards_end"); assertEquals(listOf("GLAM", "style", "HIDE"), went); assertEquals("photofx", com.clipverse.app.feature.home.CreateDoor.route); com.clipverse.app.feature.home.CreateDoor.route = null
        // the page of Safe Mode without a login: it opens, and says so when it cannot save
        show { com.clipverse.app.feature.safe.SafeModeScreen("nobody", false, {}, {}, {}) }; assertNotNull(dev.wait(Until.findObject(By.text("Turn on Safe Mode")), 8000)); shot("9_safe")
        dev.findObject(By.text("Turn on Safe Mode")).click(); Thread.sleep(6000); shot("9b_safe_tapped")
        dev.findObject(By.scrollable(true))?.fling(Direction.DOWN); shot("9c_safe_end")
    }
}
