package com.clipverse.app

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.clipverse.app.feature.glam.Filters
import com.clipverse.app.feature.glam.Glam
import com.clipverse.app.feature.glam.GlamArt
import com.clipverse.app.feature.glam.GlamSettings
import com.clipverse.app.feature.glam.PhotoFilter
import com.clipverse.app.feature.photo.PhotoDoor
import com.clipverse.app.feature.photo.PhotoLabScreen
import com.clipverse.app.feature.photo.PhotoLabViewModel
import com.clipverse.app.feature.photofx.PhotoFxInput
import com.clipverse.app.feature.photofx.PhotoFxKind
import com.clipverse.app.feature.photofx.PhotoFxPlan
import com.clipverse.app.feature.photofx.PhotoFxRenderer
import com.clipverse.app.feature.photofx.PhotoFxSamples
import com.clipverse.app.feature.photofx.PhotoFxScreen
import com.clipverse.app.feature.photofx.PhotoFxViewModel
import com.clipverse.app.feature.style.StyleSound
import com.clipverse.app.feature.wish.WishExporter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs

/** Filters on photos, in the camera page and the photo effects on a real Android. The face is a drawing (GlamArt), nobody real. */
@RunWith(AndroidJUnit4::class)
class FilterPhoneTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val ctx = ins.targetContext
    private val dir = File(ctx.filesDir, "glam-check").apply { mkdirs() }
    private fun say(s: String) { Log.i("GLAMCHECK", s) }
    private fun save(b: Bitmap, n: String) = File(dir, "$n.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }
    private val dev = UiDevice.getInstance(ins)
    private fun shot(n: String) { Thread.sleep(700); dev.takeScreenshot(File(dir, "fx_$n.png")) }
    private fun tap(text: String) { val o = dev.wait(Until.findObject(By.text(text)), 4000) ?: dev.wait(Until.findObject(By.desc(text)), 4000); assertNotNull("\"$text\" is on the page", o); o.click(); Thread.sleep(500) }
    private fun texts() = runCatching { dev.findObjects(By.text(java.util.regex.Pattern.compile(".+"))).map { it.text } }.getOrDefault(emptyList())
    private fun show(page: @Composable () -> Unit) { PageHostActivity.page = page; ctx.startActivity(Intent(ctx, PageHostActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)); Thread.sleep(2500) }

    /** a drawn face on a blue wall, a red corner at the top left */
    private fun photo(w: Int = 1080, h: Int = 1440): Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b ->
        val c = Canvas(b); c.drawColor(0xFF6E8CA6.toInt()); c.drawRect(0f, 0f, 120f, 120f, Paint().apply { color = 0xFFD02020.toInt() }); c.drawBitmap(GlamArt.lookThumb(Glam.looks[0], 860), 110f, 320f, null)
    }

    @Test fun photosGetTheirFilter() = runBlocking<Unit> {
        val p = PhotoFilter(ctx, photo()); val t0 = System.currentTimeMillis(); val n = p.findFaces(); say("photo: $n face(s) in ${System.currentTimeMillis() - t0} ms"); assertEquals(1, n)
        val plain = p.draw(GlamSettings(smooth = 0f)); val c = plain.getPixel(60, 60); assertTrue("red stays red at the top left ${Integer.toHexString(c)}", Color.red(c) > 190 && Color.blue(c) < 60); assertEquals(1080, plain.width); assertEquals(1440, plain.height)
        for (id in listOf("porcelain", "golden", "dream", "lily", "glasses", "cocoa")) { val t = System.currentTimeMillis(); val b = p.draw(GlamSettings(filterId = id, smooth = .62f)); say("photo $id ${System.currentTimeMillis() - t} ms"); save(b, "photo_$id")
            val k = b.getPixel(60, 60); if (id != "dream") assertTrue("$id: the red corner is where it was ${Integer.toHexString(k)}", Color.red(k) > Color.blue(k) + 30) }
        val t = System.currentTimeMillis(); for (f in Filters.all) p.draw(GlamSettings(filterId = f.id, smooth = .62f), 600); say("all ${Filters.all.size} filters, small: ${System.currentTimeMillis() - t} ms"); p.close()
        // a photo without a face and a very wide one
        val e = PhotoFilter(ctx, Bitmap.createBitmap(3000, 700, Bitmap.Config.ARGB_8888).also { it.eraseColor(0xFF80A060.toInt()) }); assertEquals(0, e.findFaces()); val w = e.draw(GlamSettings(filterId = "honey", smooth = .62f)); assertEquals(2560, w.width); e.close()
    }

    private fun openCamera(filter: String? = null) {
        for (p in listOf("CAMERA", "RECORD_AUDIO")) ins.uiAutomation.executeShellCommand("pm grant ${ctx.packageName} android.permission.$p").close()
        GlamHostActivity.filter = filter; Thread.sleep(500); ctx.startActivity(Intent(ctx, GlamHostActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); assertTrue(dev.wait(Until.hasObject(By.text("Tap to record")), 20000)); Thread.sleep(3000)
    }
    private fun ring() { val o = dev.wait(Until.findObject(By.descContains(if (dev.hasObject(By.text("Tap to take a photo"))) "Take a photo" else "Record")), 8000); assertNotNull("the ring", o); o.click() }
    private fun ended(ms: Long = 40_000) { val end = System.currentTimeMillis() + ms; while (GlamHostActivity.ended == null && System.currentTimeMillis() < end) Thread.sleep(200) }

    @Test fun wheelChangesTheFilterAndRecords() {
        openCamera(); shot("cam_1"); tap("Flowers"); Thread.sleep(3500); shot("cam_2_flowers")
        // one step with the finger on the wheel
        val r = dev.findObject(By.descContains("Record")).visibleBounds; dev.swipe(r.centerX(), r.centerY(), r.centerX() - (74 * ctx.resources.displayMetrics.density).toInt(), r.centerY(), 30); Thread.sleep(3000); shot("cam_3_next")
        // one step with a swipe over the picture
        dev.swipe(dev.displayWidth * 7 / 10, dev.displayHeight * 4 / 10, dev.displayWidth * 2 / 10, dev.displayHeight * 4 / 10, 20); Thread.sleep(3000); shot("cam_4_swipe")
        tap("Beauty"); Thread.sleep(800); shot("cam_5_beauty"); 
        // the list may be drawn anew between finding the button and the tap: then it is looked for again
        for (i in 0 until 6) { val o = dev.findObject(By.desc("Close list")) ?: break; runCatching { o.click() }; Thread.sleep(900) }
        // the back camera of the Android 11 emulator cannot record at all (not even with the camera library alone)
        tap("Flip"); Thread.sleep(3500)
        ring(); assertTrue("recording starts", dev.wait(Until.hasObject(By.text("Tap to pause")), 8000)); Thread.sleep(3500); var done = dev.wait(Until.findObject(By.desc("Done")), 25_000); say("while recording: ${texts()}"); shot("cam_6_recording"); if (done == null) done = dev.wait(Until.findObject(By.desc("Done")), 30_000); assertNotNull("the tick is there while recording: ${texts()}", done); done.click(); ended(); assertEquals("done", GlamHostActivity.ended)
        val f = File(GlamHostActivity.result!!.path!!); val m = MediaMetadataRetriever(); m.setDataSource(f.path); say("recorded with a filter: ${m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)} ms, ${f.length() / 1024} KB"); m.getFrameAtTime(900_000)?.let { save(it, "fx_recorded") }; m.release()
    }

    @Test fun photoModeTakesAPhoto() {
        openCamera("porcelain"); shot("photo_1_filter"); tap("Photo"); Thread.sleep(2500); shot("photo_2_mode"); ring(); ended(25_000)
        val b = GlamHostActivity.photo; say("photo mode: ${GlamHostActivity.ended} ${b?.width}x${b?.height} filter ${GlamHostActivity.chosen?.filterId}"); assertNotNull("a photo", b); save(b!!, "fx_photo_raw"); assertEquals("porcelain", GlamHostActivity.chosen?.filterId); assertTrue("it stands upright", b.height > b.width)
        val app = ctx.applicationContext as Application; val vm = PhotoLabViewModel(app); PhotoDoor.photo = photo(); PhotoDoor.settings = GlamHostActivity.chosen; var video = false
        show { PhotoLabScreen({}, {}, { video = true }, vm) }
        val end = System.currentTimeMillis() + 25_000; while ((vm.shown == null || vm.faces < 0) && System.currentTimeMillis() < end) Thread.sleep(200)
        say("photo page: faces ${vm.faces}, problem ${vm.problem}"); assertEquals(1, vm.faces); assertEquals(null, vm.problem); Thread.sleep(1500); shot("photo_3_page")
        tap("Glasses"); Thread.sleep(2500); shot("photo_4_glasses"); tap("Glam"); Thread.sleep(2500); shot("photo_5_glam"); tap("Filters")
        tap("Save"); assertTrue("saved", dev.wait(Until.hasObject(By.text("Saved")), 15_000)); shot("photo_6_saved"); tap("Make a video"); val e2 = System.currentTimeMillis() + 10_000; while (!video && System.currentTimeMillis() < e2) Thread.sleep(200); assertTrue("goes to the photo effects", video); assertEquals(1, com.clipverse.app.feature.photofx.PhotoFxDoor.photos.size)
    }

    @Test fun everyPhotoEffectBecomesAVideo() = runBlocking<Unit> {
        for (k in PhotoFxKind.entries) {
            val inp = PhotoFxInput(k, PhotoFxSamples.get(ctx).take(if (k == PhotoFxKind.WALL) 1 else 3)); val total = PhotoFxPlan(inp).total; val f = File(dir, "photofx_$k.mp4"); val t0 = System.currentTimeMillis(); var last = 0
            WishExporter.movie(ctx, total, { d -> StyleSound.cut(ctx, k.tune, total, d) }, f, { w -> PhotoFxRenderer(ctx, inp, w).let { WishExporter.Artist(it::draw, it::release) } }) { p -> last = p }
            say("photo effect $k: $total s of video in ${System.currentTimeMillis() - t0} ms, ${f.length() / 1024} KB"); assertEquals(100, last)
            val r = MediaMetadataRetriever(); r.setDataSource(f.path); val ms = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toInt(); assertTrue("$ms / $total", abs(ms - total * 1000) < 250); assertEquals("yes", r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO))
            val w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)!!.toInt(); val h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)!!.toInt(); val same = PhotoFxRenderer(ctx, inp, w); var worst = 0f
            for (i in 0..8) {
                val t = (total - .1f) * i / 8; val got = r.getFrameAtTime((t * 1_000_000).toLong(), MediaMetadataRetriever.OPTION_CLOSEST)!!; val want = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); same.draw(Canvas(want), t); var sum = 0L; var n = 0
                for (y in 10 until h step 23) for (x in 10 until w step 23) { val a = got.getPixel(x, y); val b = want.getPixel(x, y); sum += abs(Color.red(a) - Color.red(b)) + abs(Color.green(a) - Color.green(b)) + abs(Color.blue(a) - Color.blue(b)); n += 3 }
                worst = maxOf(worst, sum / n.toFloat())
            }
            say("$k: biggest difference to the preview $worst"); assertTrue("$k looks like the preview ($worst)", worst < 26f); r.release(); same.release(); if (k != PhotoFxKind.ROSES) f.delete()
        }
    }

    @Test fun photoEffectPageWorks() {
        val vm = PhotoFxViewModel(ctx.applicationContext as Application); var posted: Uri? = null
        show { PhotoFxScreen({}, { posted = it }, vm) }; assertNotNull(dev.wait(Until.findObject(By.text("Add photos")), 15_000)); Thread.sleep(5000); shot("page_1_example")
        val files = (PhotoFxSamples.get(ctx).take(2).map { it.bitmap } + photo()).mapIndexed { i, b -> File(ctx.cacheDir, "fx$i.jpg").also { f -> f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 92, it) } }.let(Uri::fromFile) }
        ins.runOnMainSync { vm.add(files) }; var end = System.currentTimeMillis() + 15_000; while (vm.photos.size < 3 && System.currentTimeMillis() < end) Thread.sleep(200); assertEquals(3, vm.photos.size); Thread.sleep(2500); shot("page_2_photos")
        tap("Heart Cascade"); Thread.sleep(3000); shot("page_3_hearts"); tap("Filter"); Thread.sleep(2500); ins.runOnMainSync { vm.choose("lavender") }; end = System.currentTimeMillis() + 60_000; while (vm.loading && System.currentTimeMillis() < end) Thread.sleep(200); assertTrue("the filter is on all photos", !vm.loading); Thread.sleep(2500); shot("page_4_filter")
        tap("Music"); shot("page_5_music"); tap("Make video"); Thread.sleep(1500); shot("page_6_making"); assertNotNull("the video is ready (${vm.problem})", dev.wait(Until.findObject(By.text("Post on ClipVerse")), 180_000)); Thread.sleep(2500); shot("page_7_done"); tap("Post on ClipVerse"); Thread.sleep(500); assertNotNull(posted)
    }
}
