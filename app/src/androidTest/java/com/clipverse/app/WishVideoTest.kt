package com.clipverse.app

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.clipverse.app.feature.wish.WishDesigns
import com.clipverse.app.feature.wish.WishExporter
import com.clipverse.app.feature.wish.WishInput
import com.clipverse.app.feature.wish.WishLang
import com.clipverse.app.feature.wish.WishRenderer
import com.clipverse.app.feature.wish.WishTime
import com.clipverse.app.feature.wish.WishTune
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs

/** Wish videos on a real Android: every design becomes a playable MP4 that looks like the preview; the screens work. */
@RunWith(AndroidJUnit4::class)
class WishVideoTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val ctx = ins.targetContext
    private val dir = File(ctx.filesDir, "wish-check").apply { mkdirs() }
    private fun say(s: String) { Log.i("WISHCHECK", s); println("WISHCHECK $s") }

    private fun photo(): Bitmap = Bitmap.createBitmap(640, 640, Bitmap.Config.ARGB_8888).also { b ->
        val c = Canvas(b); c.drawColor(0xFF7FB5D9.toInt()); val p = android.graphics.Paint(1)
        p.color = 0xFF35509A.toInt(); c.drawOval(120f, 430f, 520f, 900f, p); p.color = 0xFFD9A47E.toInt(); c.drawOval(200f, 130f, 440f, 450f, p); p.color = 0xFF2A1C18.toInt(); c.drawArc(190f, 100f, 450f, 380f, 180f, 180f, true, p)
    }

    private fun look(f: File, inp: WishInput, sound: Boolean) {
        val r = MediaMetadataRetriever(); r.setDataSource(f.path)
        val ms = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toInt()
        val w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)!!.toInt(); val h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)!!.toInt()
        assertTrue("length $ms", ms in 10_300..10_900); assertEquals(9f / 16f, w / h.toFloat(), .01f)
        val ex = MediaExtractor(); ex.setDataSource(f.path)
        val mimes = (0 until ex.trackCount).map { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME) }
        assertEquals("sound track", sound, mimes.any { it == "audio/mp4a-latm" })
        // the pictures of the file are the pictures of the preview, at the right time
        val same = WishRenderer(ctx, inp, w)
        for (t in listOf(0f, 1.4f, 5.0f, 8.0f, 10.4f)) {
            // a busy test phone sometimes gives nothing at the first try
            var got: Bitmap? = null; for (k in 0..3) { if (got == null) { got = if (k == 0) r.getFrameAtTime((t * 1_000_000).toLong(), MediaMetadataRetriever.OPTION_CLOSEST) else MediaMetadataRetriever().run { setDataSource(f.path); Thread.sleep(800); getFrameAtTime((t * 1_000_000).toLong(), MediaMetadataRetriever.OPTION_CLOSEST).also { release() } } } }
            assertNotNull("picture at $t", got)
            val want = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); same.draw(Canvas(want), t)
            var sum = 0L; var n = 0
            for (y in 10 until h step 23) for (x in 10 until w step 23) { val a = got!!.getPixel(x, y); val b = want.getPixel(x, y); sum += abs(Color.red(a) - Color.red(b)) + abs(Color.green(a) - Color.green(b)) + abs(Color.blue(a) - Color.blue(b)); n += 3 }
            val diff = sum / n.toFloat()
            say("${inp.design.id} t=$t difference $diff"); assertTrue("${inp.design.id} at $t looks different: $diff", diff < 16f)
        }
        r.release(); ex.release(); same.release()
    }

    @Test fun everyDesignBecomesAVideo() = runBlocking {
        val people = listOf(Triple("Ali", WishLang.EN, false), Triple("Muhammad Abdullah", WishLang.RU, true), Triple("عائشہ", WishLang.UR, false), Triple("Budi Santoso", WishLang.ID, false), Triple("राहुल", WishLang.HI, false), Triple("Zara ❤️", WishLang.EN, true))
        WishDesigns.all.forEachIndexed { i, d ->
            val (name, lang, ph) = people[i % people.size]
            val inp = WishInput(d, name, "Shehzad", d.occasion.messages(lang)[i % 3], lang, if (ph) photo() else null, true, 2027)
            val f = File(dir, "${d.id}.mp4"); val t0 = System.currentTimeMillis(); var last = 0
            WishExporter.make(ctx, inp, d.tune, f) { p -> assertTrue(p >= last); last = p }
            say("${d.id} ${lang.name} ${System.currentTimeMillis() - t0} ms ${f.length() / 1024} KB"); assertEquals(100, last)
            look(f, inp, true)
        }
        val inp = WishInput(WishDesigns.all[0], "Ali", "", "", WishLang.EN, null, false, 2027); val f = File(dir, "silent.mp4")
        WishExporter.make(ctx, inp, WishTune.NONE, f) {}; look(f, inp, false)
    }

    private val dev = UiDevice.getInstance(ins)
    private fun shot(n: String) { dev.takeScreenshot(File(dir, "ui_$n.png")) }
    private fun open(link: String) { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).setPackage(ctx.packageName).addCategory(Intent.CATEGORY_BROWSABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }

    @Test fun screens() {
        if (android.os.Build.VERSION.SDK_INT >= 33) dev.executeShellCommand("pm grant ${ctx.packageName} android.permission.POST_NOTIFICATIONS")
        ctx.startActivity(ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        Thread.sleep(16_000); shot("1_shorts")
        dev.wait(Until.findObject(By.text("Home")), 5000)?.click(); Thread.sleep(8000); shot("2_home")

        open("https://v.clipverse.click/w/neon")
        assertNotNull("the link opens the design", dev.wait(Until.findObject(By.text("Make video")), 25_000)); Thread.sleep(3500); shot("3_edit")
        dev.findObject(By.text("Make video")).click()
        assertNotNull("asks for the name", dev.wait(Until.findObject(By.text("Write the name first")), 5000))
        again { dev.findObjects(By.clazz("android.widget.EditText"))[0].text = "Hamza Ali" }; Thread.sleep(2500); shot("4_typing")
        dev.pressBack(); Thread.sleep(9500); shot("5_preview")
        dev.wait(Until.findObject(By.text("Make video")), 5000)!!.click(); Thread.sleep(1500); shot("6_making")
        var ready = false; var ad = false
        for (i in 0 until 90) {
            if (dev.hasObject(By.text("Send on WhatsApp"))) { ready = true; break }
            // an ad (test ad on an emulator) lies over the app: close it like a person
            if (dev.executeShellCommand("dumpsys activity activities").lineSequence().firstOrNull { it.contains("ResumedActivity") }?.contains("AdActivity") == true) { if (!ad) { ad = true; shot("7_ad") }; if (i > 6) dev.pressBack() }
            Thread.sleep(1000)
        }
        shot("8_done"); say("ad shown: $ad"); assertTrue("the video is ready", ready)
        Thread.sleep(2500); shot("9_done_playing")
        dev.findObject(By.text("Save")).click(); Thread.sleep(5000); shot("9b_saved")
        // asked in the gallery itself (the screen reader's view of a screen with a running video can be old)
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            val inGallery = ctx.contentResolver.query(android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI, arrayOf(android.provider.MediaStore.Video.Media.SIZE), "relative_path LIKE ?", arrayOf("Movies/ClipVerse%"), null)!!.use { c -> var n = 0; while (c.moveToNext()) if (c.getLong(0) > 1_000_000) n++; n }
            say("in the gallery: $inGallery"); assertTrue("saved in the gallery", inGallery >= 1)
        }
        val sent = File(ctx.cacheDir, "wish").listFiles()!!.maxByOrNull { it.lastModified() }!!; sent.copyTo(File(dir, "from_screen.mp4"), true)
        dev.findObject(By.text("Share")).click(); Thread.sleep(5000); shot("10_share"); dev.pressBack(); Thread.sleep(2500)
        dev.wait(Until.findObject(By.text("Make one for another friend")), 5000)!!.click(); Thread.sleep(2500)
        val left = again { dev.findObjects(By.clazz("android.widget.EditText"))[0].text }.orEmpty()
        assertTrue("the name is empty for the next friend: $left", left.isBlank() || left == "Friend's name" || left == "Ali")
        dev.pressBack(); Thread.sleep(3500)
        again { dev.findObjects(By.clazz("android.widget.EditText"))[0].text = "Ayesha" }; Thread.sleep(9000); dev.pressBack(); Thread.sleep(1500); shot("11_grid")
        say("all screens done")
    }

    /** the screen moves (previews, videos): an element can be replaced between finding and touching it */
    private fun <T> again(f: () -> T): T { repeat(6) { try { return f() } catch (e: Throwable) { Thread.sleep(700) } }; return f() }
}
