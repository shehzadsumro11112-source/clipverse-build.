package com.clipverse.app

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Shader
import android.media.ImageReader
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.util.Size
import android.view.Surface
import androidx.compose.runtime.Composable
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.clipverse.app.feature.play.CatchMind
import com.clipverse.app.feature.play.CatchScene
import com.clipverse.app.feature.play.CatchScreen
import com.clipverse.app.feature.play.CatchViewModel
import com.clipverse.app.feature.play.ClipLabel
import com.clipverse.app.feature.play.FilmJoin
import com.clipverse.app.feature.play.HandFinder
import com.clipverse.app.feature.play.Leave
import com.clipverse.app.feature.play.PlayEngine
import com.clipverse.app.feature.play.PlayRecorder
import com.clipverse.app.feature.play.Thing
import com.clipverse.app.feature.play.Way
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Catch It, One Roof and Living Shadow on a real Android. The pictures of hands are MediaPipe's own test pictures (Apache 2.0); the test
 * server's script fetches them (assets/hands), they are not part of this project.
 */
@RunWith(AndroidJUnit4::class)
class PlayPhoneTest {
    private val ins = InstrumentationRegistry.getInstrumentation(); private val ctx = ins.targetContext
    private val dir = File(ctx.filesDir, "glam-check").apply { mkdirs() }
    private fun say(s: String) { Log.i("GLAMCHECK", s) }
    private fun save(b: Bitmap, n: String) = File(dir, "play_$n.jpg").outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }
    private fun photo(n: String): Bitmap { val a = ins.context.assets; assumeTrue("the pictures of hands are here", a.list("hands")?.contains(n) == true); return a.open("hands/$n").use { BitmapFactory.decodeStream(it) } }

    /** a wall with a hand; everything can be moved */
    private class View(b: Bitmap) {
        private val s = BitmapShader(b, Shader.TileMode.MIRROR, Shader.TileMode.CLAMP); private val p = Paint(Paint.FILTER_BITMAP_FLAG).apply { shader = s }; private val k = 720f / b.width; private val top = (1280f - b.height * k) / 2
        fun draw(c: Canvas, dx: Float, dy: Float) { s.setLocalMatrix(Matrix().apply { setScale(k, k); postTranslate(dx, top + dy) }); c.drawRect(0f, 0f, 720f, 1280f, p) }
    }

    private class Eng(val e: PlayEngine<*>, val input: Surface, val shown: () -> Bitmap?, val close: () -> Unit)
    private fun engine(scene: com.clipverse.app.feature.play.PlayScene<*>, onError: (Throwable) -> Unit): Eng {
        val e = PlayEngine(scene, onError); val size = Size(720, 1280); var last: Bitmap? = null; val t = HandlerThread("reader").apply { start() }; val reader = ImageReader.newInstance(720, 1280, PixelFormat.RGBA_8888, 3)
        reader.setOnImageAvailableListener({ r -> val im = r.acquireLatestImage() ?: return@setOnImageAvailableListener; val pl = im.planes[0]; val full = Bitmap.createBitmap(pl.rowStride / 4, im.height, Bitmap.Config.ARGB_8888); full.copyPixelsFromBuffer(pl.buffer); last = Bitmap.createBitmap(full, 0, 0, im.width, im.height); im.close() }, Handler(t.looper))
        var input: Surface? = null; val ready = CountDownLatch(1)
        e.post { input = e.openInput(size)?.first; e.openOutput("test", reader.surface, size) { to, from -> System.arraycopy(from, 0, to, 0, 16) }; ready.countDown() }
        assertTrue(ready.await(20, TimeUnit.SECONDS)); assertNotNull("the engine starts", input)
        return Eng(e, input!!, { last }) { e.post { e.closeOutput("test") }; e.close(); Thread.sleep(300); reader.close(); t.quitSafely() }
    }

    private fun facts(f: File): Triple<Long, Boolean, Int> {
        val ex = MediaExtractor(); ex.setDataSource(f.path); var ms = 0L; var sound = false; var n = 0
        for (i in 0 until ex.trackCount) { val fm = ex.getTrackFormat(i); val mime = fm.getString(MediaFormat.KEY_MIME)!!; if (mime.startsWith("audio")) sound = true else { ms = fm.getLong(MediaFormat.KEY_DURATION) / 1000; ex.selectTrack(i); while (ex.sampleTime >= 0) { n++; ex.advance() }; ex.unselectTrack(i) } }
        ex.release(); return Triple(ms, sound, n)
    }
    private fun frame(f: File, ms: Long): Bitmap? = MediaMetadataRetriever().run { setDataSource(f.path); getFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST).also { release() } }

    /** one clip: the hand takes the thing (or catches it), and throws it */
    private fun clip(thing: Thing, entry: Leave?, picture: String, name: String, n: Int, swing: Float): Pair<File, Leave?> {
        val view = View(photo(picture)); var error: Throwable? = null; val finder = HandFinder(ctx); val scene = CatchScene(ctx, thing, entry, ClipLabel(name, if (n == 1) "Karachi" else "Lahore", n), finder); val said = ArrayList<String>()
        val eng = engine(scene) { error = it }; scene.post = { b -> eng.e.post(b) }; val done = CountDownLatch(1); var ok = false; var ms = 0L; val f = File(dir, "play_clip$n.mp4"); f.delete()
        val sound = ShortArray(8000) { (12000 * kotlin.math.sin(it * .12)).toInt().toShort() }; var rec: PlayRecorder? = null; var costs = 0L; var looks = 0
        scene.onEvent = { e, t -> said += e.name; if (e == CatchMind.Event.THROWN || e == CatchMind.Event.CAUGHT) rec?.sound(sound, eng.e.clock(t)); if (e == CatchMind.Event.GONE) eng.e.endRecord() }
        fun push(dx: Float, dy: Float) { val c = eng.input.lockHardwareCanvas(); view.draw(c, dx, dy); eng.input.unlockCanvasAndPost(c); Thread.sleep(45); if (finder.cost > 0) { costs += finder.cost; looks++ } }
        var i = 0; while (i++ < 60 && scene.mind.phase != CatchMind.Phase.HELD && !(entry != null && i > 25)) push(0f, 0f)
        say("$name: ${if (entry == null) "held after $i pictures" else "ready"}; came ${eng.e.came} drawn ${eng.e.drawn} left out ${eng.e.skipped} looks ${eng.e.looks}, a look costs ${if (looks > 0) costs / looks else -1} ms (${finder.problem})")
        rec = PlayRecorder(f, 720, 1280, false) { o, m -> ok = o; ms = m; done.countDown() }; scene.on = true; eng.e.record(rec!!)
        if (entry != null) { scene.mind.begin(); i = 0; while (i++ < 60 && scene.mind.phase != CatchMind.Phase.HELD) push(0f, 0f) }
        repeat(22) { push(6f * kotlin.math.sin(it * .5f), 0f) }; eng.shown()?.let { save(it, "held_$n") }
        // the swing: a little back, then quickly to the side
        scene.mind.armed = true; repeat(4) { push(-12f * it, 0f) }; for (k in 1..5) push(-40f + swing * k, -14f * k); repeat(12) { push(-40f + swing * 5, -70f) }
        val byHand = "THROWN" in said; if (!byHand) { scene.mind.toss(if (n == 1) 900f else 0f, 0f); repeat(25) { push(0f, 0f) } }
        assertTrue("the clip is finished: $said $error", done.await(20, TimeUnit.SECONDS)); assertEquals(null, error); assertTrue("recorder: $said", ok)
        val (len, audio, frames) = facts(f); say("$name: $said by hand: $byHand; ${scene.mind.leave?.way}; file ${f.length() / 1024} KB, $len ms (told $ms), $frames pictures, sound $audio"); assertTrue(audio); assertTrue("$len ms", len in 700..15000)
        frame(f, 0)?.let { save(it, "clip${n}_first") }; frame(f, len - 20)?.let { save(it, "clip${n}_last") }; frame(f, len / 2)?.let { save(it, "clip${n}_mid") }
        eng.close(); finder.close(); return f to scene.mind.leave
    }

    @Test fun thrownCaughtAndJoined() = runBlocking<Unit> {
        val (a, leave) = clip(Thing.SLIPPER, null, "fist.jpg", "Shehzad", 1, 105f); assertNotNull(leave); val (b, _) = clip(Thing.SLIPPER, leave, "thumb_up.jpg", "Ali", 2, 0f)
        val out = File(dir, "play_film.mp4"); val card = Bitmap.createBitmap(720, 1280, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF3C1173.toInt()) }; var p = 0; val t0 = System.currentTimeMillis()
        FilmJoin.make(ctx, listOf(a, b), card, 2000, out) { p = it }; val (la, _, _) = facts(a); val (lb, _, _) = facts(b); val (l, sound, n) = facts(out)
        say("film: $l ms of $la + $lb + 2000, $n pictures, sound $sound, made in ${System.currentTimeMillis() - t0} ms, last progress $p"); assertTrue(sound); assertTrue("film $l", kotlin.math.abs(l - la - lb - 2000) < 1200)
        for ((i, t) in listOf(la - 60, la + 40, la + 300, la + lb / 2, l - 400).withIndex()) frame(out, t)?.let { save(it, "film_$i") }
    }

    // ---------------------------------------------------------------- Living Shadow

    @Test fun shadowIsRecorded() {
        val view = View(photo("business-person.png")); var error: Throwable? = null; val scene = com.clipverse.app.feature.play.ShadowScene(); val eng = engine(scene) { error = it }; scene.post = { b -> eng.e.post(b) }; var seen = -1; scene.onSeen = { seen = it }
        fun push(n: Int, gap: Long = 60) { repeat(n) { val c = eng.input.lockHardwareCanvas(); view.draw(c, 4f * kotlin.math.sin(it * .3f), 130f); eng.input.unlockCanvasAndPost(c); Thread.sleep(gap) } }
        scene.move = com.clipverse.app.feature.play.ShadowMove.BHANGRA; push(40, 90); eng.shown()?.let { save(it, "shadow_bhangra") }
        say("shadow: seen $seen, came ${eng.e.came} drawn ${eng.e.drawn} left out ${eng.e.skipped} looks ${eng.e.looks}, a look costs ${scene.finder.cost} ms (${scene.finder.problem}) $error"); assertEquals(null, error); assertEquals("a person is seen", 1, seen)
        val f = File(dir, "play_shadow.mp4"); f.delete(); val done = CountDownLatch(1); var ok = false; val r = PlayRecorder(f, 720, 1280, true) { o, _ -> ok = o; done.countDown() }; scene.move = com.clipverse.app.feature.play.ShadowMove.CREW; scene.wall = com.clipverse.app.feature.play.ShadowWall.TEAL; scene.on = true; eng.e.record(r); scene.restart(.2f); push(70)
        eng.shown()?.let { save(it, "shadow_crew") }; eng.e.endRecord(); assertTrue(done.await(20, TimeUnit.SECONDS)); assertTrue(ok); val (l, s, n) = facts(f); say("shadow film: $l ms, $n pictures, sound $s, ${f.length() / 1024} KB"); assertTrue(s && n > 5); eng.close()
    }
    @Test fun shadowPagesWork() {
        val vm = com.clipverse.app.feature.play.ShadowViewModel(ctx.applicationContext as Application); show { com.clipverse.app.feature.play.ShadowScreen({}, {}, vm) }; assertNotNull(find("Bhangra")); Thread.sleep(4000); shot("q1_look")
        dev.findObject(By.desc("Wall colour"))?.click(); Thread.sleep(1200); shot("q2_walls"); assertTrue(press("My moves")); Thread.sleep(800); shot("q3_mine"); assertTrue(press("Dance crew"))
        val rec = dev.wait(Until.findObject(By.desc("Record")), 3000); say("record button by name: ${rec != null}"); if (rec != null) rec.click() else dev.click(dev.displayWidth / 2, dev.displayHeight - (105 * ctx.resources.displayMetrics.density).toInt()); Thread.sleep(1200); shot("q4_count"); Thread.sleep(5500); shot("q5_rec")
        dev.findObject(By.desc("Stop"))?.click(); assertNotNull("the video is there", find("Send on WhatsApp", 20_000)); Thread.sleep(2500); shot("q6_done"); val (l, s, n) = facts(vm.film!!); say("shadow page film: $l ms, $n pictures, sound $s")
    }

    // ---------------------------------------------------------------- One Roof

    private fun guest(n: Int, dy: Float): Pair<File, com.clipverse.app.feature.play.GuestInfo> {
        val view = View(photo("business-person.png")); var error: Throwable? = null; val scene = com.clipverse.app.feature.play.RoofScene(ctx, com.clipverse.app.feature.play.Room.EID, "Eid Mubarak", com.clipverse.app.feature.play.Seat(0f, true)); val eng = engine(scene) { error = it }; scene.post = { b -> eng.e.post(b) }; var seen = -1; scene.onSeen = { seen = it }; var still: Bitmap? = null; scene.onStill = { still = it }
        var k = 0; fun push(c0: Int, gap: Long = 70) { repeat(c0) { val c = eng.input.lockHardwareCanvas(); view.draw(c, 5f * kotlin.math.sin(k++ * .3f), 150f + dy); eng.input.unlockCanvasAndPost(c); Thread.sleep(gap) } }
        push(35, 90); eng.shown()?.let { save(it, "roof_live_$n") }; val f = File(dir, "play_guest$n.mp4"); f.delete(); val done = CountDownLatch(1); var ok = false; val r = PlayRecorder(f, com.clipverse.app.feature.play.RoofPainter.PW, com.clipverse.app.feature.play.RoofPainter.PH, true, 2_900_000) { o, _ -> ok = o; done.countDown() }
        scene.on = true; eng.e.record(r); push(34); r.sync(); scene.mark(); push(30); r.sync(); scene.mark(); push(30); eng.e.endRecord(); assertTrue(done.await(20, TimeUnit.SECONDS)); assertTrue("recorder $error", ok); assertEquals(null, error)
        var info: com.clipverse.app.feature.play.GuestInfo? = null; val got = CountDownLatch(1); eng.e.post { info = scene.info(); got.countDown() }; got.await(5, TimeUnit.SECONDS); val (l, s, c) = facts(f)
        say("guest $n: seen $seen, face ${info?.face?.w} at ${info?.face?.cx} ${info?.face?.cy}, parts ${info?.parts?.toList()}, light ${info?.light?.toList()}; file $l ms, $c pictures, sound $s, ${f.length() / 1024} KB; still ${still?.width}; looks cost ${scene.finder.cost} ms"); assertNotNull(info); still?.let { save(Bitmap.createBitmap(it.width, it.height, Bitmap.Config.ARGB_8888).also { b -> val q = Canvas(b); q.drawColor(0xFF3A7A6A.toInt()); q.drawBitmap(it, 0f, 0f, null) }, "roof_still_$n") }
        frame(f, l / 2)?.let { save(it, "roof_pack_$n") }; eng.close(); return f to info!!
    }
    @Test fun familySitsTogether() = runBlocking<Unit> {
        val a = guest(1, 0f); val b = guest(2, 40f); val g = listOf(a, b, a, b, a).mapIndexed { i, x -> com.clipverse.app.feature.play.RoofFilm.Guest(x.first, x.second, listOf("Ammi", "Ali", "Sara", "Abbu", "Hina")[i], listOf("Karachi", "Lahore", "Dubai", "Karachi", "London")[i]) }
        com.clipverse.app.feature.play.RoofFilm.sizes = listOf(540 to 960); val out = File(dir, "play_roof.mp4"); val t0 = System.currentTimeMillis(); var p = 0; com.clipverse.app.feature.play.RoofFilm.make(ctx, com.clipverse.app.feature.play.Room.EID, "Eid Mubarak", g, true, out) { p = it }
        val time = com.clipverse.app.feature.play.RoofTime(g.map { it.info }); val (l, s, c) = facts(out); say("roof film: $l ms of ${(time.total * 1000).toInt()} + 2000, $c pictures, sound $s, ${out.length() / 1024} KB, made in ${System.currentTimeMillis() - t0} ms, progress $p"); assertTrue(s); assertTrue(kotlin.math.abs(l - time.total * 1000 - 2000) < 300)
        for ((i, t) in listOf(100L, 2400L, (time.speaks(1) * 1000 + 900).toLong(), (time.speaks(3) * 1000 + 900).toLong(), (time.finale * 1000 + 1500).toLong(), l - 300).withIndex()) frame(out, t)?.let { save(it, "roof_film_$i") }
        // the pages with these people
        val vm = com.clipverse.app.feature.play.RoofViewModel(ctx.applicationContext as Application); show { com.clipverse.app.feature.play.RoofScreen(null, {}, {}, vm) }; assertNotNull(find("Take my seat")); Thread.sleep(2500); shot("r1_home")
        ins.runOnMainSync { vm.name("Shehzad"); vm.place("Karachi"); vm.open() }; Thread.sleep(6000); shot("r2_camera")
        for ((i, x) in listOf(a, b).withIndex()) { val f = vm.newFile(); x.first.copyTo(f, true); ins.runOnMainSync { if (i > 0) { vm.sit(true); vm.otherName = "Ammi"; vm.otherPlace = "Lahore" }; vm.taken(f, x.second, null) }; Thread.sleep(3500) }
        assertNotNull(find("Invite the family")); shot("r3_table"); assertTrue(press("Add someone here")); Thread.sleep(3500); shot("r4_who"); assertTrue(press("Take a seat")); Thread.sleep(2500); shot("r5_second"); dev.pressBack(); assertTrue(press("Make the film")); Thread.sleep(1500); shot("r6_making"); assertNotNull("${vm.problem}", find("Send on WhatsApp", 400_000)); Thread.sleep(2500); shot("r7_film")
    }

    // ---------------------------------------------------------------- the pages

    private val dev = UiDevice.getInstance(ins)
    private fun shot(n: String) { Thread.sleep(400); dev.takeScreenshot(File(dir, "play_$n.png")) }
    private fun show(page: @Composable () -> Unit) { ctx.getSharedPreferences("play", 0).edit().putInt("films", 0).commit(); PageHostActivity.page = page; ctx.startActivity(Intent(ctx, PageHostActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)); Thread.sleep(2500) }
    private fun find(t: String, ms: Long = 12_000) = dev.wait(Until.findObject(By.textContains(t)), ms)
    private fun tap(t: String, ms: Long = 12_000) { val o = find(t, ms); if (o == null) { shot("missing_${t.take(8).replace(' ', '_')}"); say("not on the page: $t; there is ${runCatching { dev.findObjects(By.text(java.util.regex.Pattern.compile(".+"))).map { it.text } }.getOrNull()}") }; assertNotNull(t, o); o!!.click() }
    /** a button: the whole text must be the same */
    private fun press(t: String, ms: Long = 12_000): Boolean { val o = dev.wait(Until.findObject(By.text(t)), ms) ?: return false; o.click(); return true }

    @Test fun catchPagesWork() {
        val vm = CatchViewModel(ctx.applicationContext as Application); var posted: Uri? = null
        show { CatchScreen(null, {}, { posted = it }, vm) }; assertNotNull(find("Throw it")); Thread.sleep(1500); shot("p1_home"); ins.runOnMainSync { vm.name("Shehzad"); vm.city("Karachi"); vm.choose(Thing.ROSE) }; Thread.sleep(1200); shot("p2_rose")
        assertTrue(press("Throw it")); Thread.sleep(6000); shot("p3_camera"); val rec = dev.wait(Until.findObject(By.desc("Record")), 3000); if (rec != null) rec.click() else dev.click(dev.displayWidth / 2, dev.displayHeight - (90 * ctx.resources.displayMetrics.density).toInt()); Thread.sleep(3000); shot("p4_recording")
        say("throw button: ${press("Throw", 4000)}"); assertNotNull("the clip is there", find("Send it to a friend", 25_000)); Thread.sleep(1500); shot("p5_thrown"); assertEquals(1, vm.chain!!.clips.size); assertEquals(Way.LENS, vm.chain!!.last!!.leave!!.way)
        tap("Pass the phone"); assertNotNull(find("I am ready")); ins.runOnMainSync { vm.guestName = "Ali"; vm.guestCity = "Lahore" }; Thread.sleep(1200); shot("p6_who"); tap("I am ready"); Thread.sleep(1200); shot("p7_count"); Thread.sleep(4600); shot("p8_coming"); Thread.sleep(500); shot("p9_hit"); Thread.sleep(2500); shot("p10_after")
        say("second throw: ${press("Throw", 8000)}"); assertNotNull("the second clip is there", find("See the film", 25_000)); Thread.sleep(1200); shot("p11_two"); assertEquals(2, vm.chain!!.clips.size); assertEquals("Ali", vm.chain!!.last!!.name)
        tap("See the film"); Thread.sleep(800); shot("p12_making"); assertNotNull("the film is ready ${vm.problem}", find("Send on WhatsApp", 120_000)); Thread.sleep(2500); shot("p13_film"); vm.film!!.copyTo(File(dir, "play_pages_film.mp4"), true); val (l, s, n) = facts(vm.film!!); say("film of the pages: $l ms, $n pictures, sound $s")
        press("Post"); Thread.sleep(500); assertNotNull(posted); dev.pressBack(); Thread.sleep(800); dev.pressBack(); assertNotNull("the first page", find("Throw it")); if (find("My throws", 2000) == null) dev.swipe(dev.displayWidth / 2, dev.displayHeight * 3 / 4, dev.displayWidth / 2, dev.displayHeight / 4, 25); assertNotNull("My throws", find("My throws")); shot("p14_list")
    }
}
