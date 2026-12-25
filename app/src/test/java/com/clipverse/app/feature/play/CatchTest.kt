package com.clipverse.app.feature.play

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.opengl.GLES20
import androidx.test.core.app.ApplicationProvider
import com.clipverse.app.feature.glam.GlPicture
import com.clipverse.app.feature.glam.RealGl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** OpenGL helpers of the tests in this package */
internal object GlTest {
    val out = File(System.getenv("GLAM_OUT") ?: "build/glam").apply { mkdirs() }
    val photos = System.getenv("PLAY_IN")?.let { File(it) }
    fun save(b: Bitmap, n: String) = File(out, "$n.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    fun load(f: File): Bitmap = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888; inScaled = false })
    fun upload(b: Bitmap): GlPicture {
        val p = GlPicture(b.width, b.height); val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        val d = ByteBuffer.allocateDirect(px.size * 4).order(ByteOrder.nativeOrder())
        for (y in b.height - 1 downTo 0) for (x in 0 until b.width) { val c = px[y * b.width + x]; d.put((c shr 16).toByte()); d.put((c shr 8).toByte()); d.put(c.toByte()); d.put(-1) }
        d.position(0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, p.tex); GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, b.width, b.height, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, d); return p
    }
    fun read(p: GlPicture): Bitmap {
        p.into(); val d = ByteBuffer.allocateDirect(p.w * p.h * 4).order(ByteOrder.nativeOrder()); GLES20.glReadPixels(0, 0, p.w, p.h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, d); val px = IntArray(p.w * p.h)
        for (y in 0 until p.h) for (x in 0 until p.w) { val o = ((p.h - 1 - y) * p.w + x) * 4; px[y * p.w + x] = (255 shl 24) or ((d.get(o).toInt() and 255) shl 16) or ((d.get(o + 1).toInt() and 255) shl 8) or (d.get(o + 2).toInt() and 255) }
        return Bitmap.createBitmap(px, p.w, p.h, Bitmap.Config.ARGB_8888)
    }
    /** small pictures next to each other */
    fun sheet(all: List<Bitmap>, cols: Int, w: Int, n: String) {
        val h = w * all[0].height / all[0].width; val rows = (all.size + cols - 1) / cols; val o = Bitmap.createBitmap(cols * w, rows * h, Bitmap.Config.ARGB_8888); val c = Canvas(o); val p = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
        all.forEachIndexed { i, b -> c.drawBitmap(Bitmap.createScaledBitmap(b, w, h, true), (i % cols) * w.toFloat(), (i / cols) * h.toFloat(), p) }; save(o, n)
    }
    /** 21 points from a text file: x y z ... and right / left */
    fun hand(f: File): Hand { val v = f.readText().trim().split(' ').map { it.toFloat() }; return Hand(FloatArray(21) { v[3 * it] }, FloatArray(21) { v[3 * it + 1] }, FloatArray(21) { v[3 * it + 2] }, v[63]) }
    /** the same hand somewhere else */
    fun move(h: Hand, dx: Float, dy: Float, k: Float = 1f): Hand { val cx = h.px; val cy = h.py; return Hand(FloatArray(21) { cx + dx + (h.x[it] - cx) * k }, FloatArray(21) { cy + dy + (h.y[it] - cy) * k }, h.z, h.side) }
}

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [RealGl.Gles::class, RealGl.Utils::class], sdk = [34])
class CatchTest {
    /** an open hand that points up; [s] = wrist to the root of the middle finger */
    private fun hand(cx: Float, cy: Float, s: Float = 130f): Hand {
        val x = FloatArray(21); val y = FloatArray(21); x[0] = cx; y[0] = cy + s * .55f
        for ((f, a) in listOf(5 to -.32f, 9 to -.05f, 13 to .20f, 17 to .45f)) for (j in 0..3) { val r = s * (1f + j * .28f); x[f + j] = x[0] + r * sin(a); y[f + j] = y[0] - r * cos(a) }
        for (j in 1..4) { x[j] = x[0] - s * .22f * j; y[j] = y[0] - s * .2f * j }
        return Hand(x, y, FloatArray(21), 1f)
    }
    private class Run(val m: CatchMind) { var t = 0f; val said = ArrayList<CatchMind.Event>(); init { m.onEvent = { said += it } } fun go(h: Hand?) { m.step(t, h); t += 1 / 30f } fun go(n: Int, h: (Int) -> Hand?) { for (i in 0 until n) go(h(i)) } }

    @Test fun handIsMeasured() {
        val h = hand(360f, 640f); assertEquals("points up", 0f, h.angle, .1f); assertTrue("open ${h.open}", h.open > .85f); assertEquals(135f, h.size, 12f); assertTrue("middle of the palm", abs(h.px - 360f) < 40 && abs(h.py - 640f) < 60)
    }

    @Test fun takenIntoTheHandAndHeld() {
        val r = Run(CatchMind(Thing.FOOTBALL)); r.go(20) { null }; assertEquals(CatchMind.Phase.FREE, r.m.phase)
        r.go(30) { hand(300f + it, 700f) }
        assertEquals(listOf(CatchMind.Event.HELD), r.said); assertEquals(CatchMind.Phase.HELD, r.m.phase)
        assertTrue("the ball is at the hand: ${r.m.x} ${r.m.y}", abs(r.m.x - 330f) < 70 && abs(r.m.y - 640f) < 130); assertEquals(135f * Thing.FOOTBALL.size, r.m.size, 30f)
        // the hand is gone for a moment (blur): it stays; gone for longer: it floats again
        r.go(8) { null }; assertEquals(CatchMind.Phase.HELD, r.m.phase); r.go(12) { null }; assertEquals(CatchMind.Phase.FREE, r.m.phase)
    }

    @Test fun slowHandsDoNotThrow() {
        val r = Run(CatchMind(Thing.ROSE)); r.m.armed = true
        r.go(150) { hand(360f + 190f * sin(it / 30f * 2 * PI.toFloat() * .5f), 700f + 60f * cos(it / 9f), 130f + 18f * sin(it / 12f)) }
        assertEquals("waving slowly is no throw", listOf(CatchMind.Event.HELD), r.said)
    }

    private fun swing(vx: Float, vy: Float, grow: Float, thing: Thing = Thing.SLIPPER, lost: Boolean = false): Run {
        val r = Run(CatchMind(thing)); r.m.armed = true; r.go(25) { hand(360f, 760f) }
        // first back a little, then quickly, then the hand stops
        r.go(5) { hand(360f - vx * .01f * it, 760f - vy * .01f * it) }; var x = 360f; var y = 760f; var s = 130f
        r.go(5) { x += vx / 30f; y += vy / 30f; s *= (1 + grow / 30f); if (lost && it > 2) null else hand(x, y, s) }
        r.go(30) { if (lost) null else hand(x, y, s) }; return r
    }

    @Test fun quickHandsThrow() {
        for ((v, way) in listOf(Triple(1900f, -150f, 0f) to Way.RIGHT, Triple(-1900f, -300f, 0f) to Way.LEFT, Triple(60f, -2000f, 0f) to Way.UP, Triple(80f, -500f, 3.4f) to Way.LENS)) for (lost in listOf(false, true)) {
            val r = swing(v.first, v.second, v.third, lost = lost)
            assertEquals("$way lost=$lost", listOf(CatchMind.Event.HELD, CatchMind.Event.THROWN, CatchMind.Event.GONE), r.said.take(3)); assertEquals("lost=$lost", way, r.m.leave!!.way)
        }
        val b = Run(CatchMind(Thing.HEART)); b.go(20) { hand(360f, 700f) }; b.m.toss(); b.go(20) { hand(360f, 700f) }; assertEquals(Way.LENS, b.m.leave!!.way); assertEquals(CatchMind.Phase.GONE, b.m.phase)
        val f = Run(CatchMind(Thing.HEART)); f.go(5) { null }; f.m.toss(900f, 20f); f.go(20) { null }; assertEquals("also without a hand", Way.RIGHT, f.m.leave!!.way)
    }

    @Test fun flightEndsWhereTheNextOneBegins() {
        // into the lens: the last picture is only colour, the first picture of the next video too
        val a = Run(CatchMind(Thing.GIFT)); a.go(20) { hand(360f, 700f) }; a.m.toss(); while (a.m.phase != CatchMind.Phase.GONE) a.go(hand(360f, 700f)); assertEquals(1f, a.m.cover, .001f)
        val b = Run(CatchMind(Thing.GIFT, a.m.leave)); b.go(10) { hand(300f, 800f) }; assertTrue(!b.m.visible); assertEquals(CatchMind.Phase.AWAY, b.m.phase); b.m.begin(); b.go(hand(300f, 800f)); assertEquals(CatchMind.Phase.COMING, b.m.phase); assertEquals(1f, b.m.cover, .001f)
        // out on the right, in from the left, at about the same height
        val c = swing(2100f, -100f, 0f); assertTrue("outside: ${c.m.x} ${c.m.size}", c.m.x - c.m.size * .5f > 720f); val d = Run(CatchMind(Thing.SLIPPER, c.m.leave)); d.m.begin(); d.go(null); assertTrue(d.m.x + d.m.size * .5f < 1f); assertEquals(c.m.y, d.m.y, 40f)
    }

    @Test fun caughtOrHit() {
        for (w in Way.entries) {
            val r = Run(CatchMind(Thing.CRICKET, Leave(w, .4f))); r.go(5) { hand(420f, 800f) }; r.m.begin(); var big = 0f
            r.go(40) { val q = r.m.x to r.m.y; val h = hand(420f + it, 800f); if (it > 2 && r.m.phase == CatchMind.Phase.HELD) big = maxOf(big, abs(r.m.x - q.first)); h }
            assertEquals("$w", listOf(CatchMind.Event.COMING, CatchMind.Event.CAUGHT), r.said); assertTrue(r.m.bits.isNotEmpty() || r.t > 1.5f); assertEquals(420f, r.m.x, 90f)
            val n = Run(CatchMind(Thing.CRICKET, Leave(w, .4f)) { .7f }); n.m.head(300f, 420f, 260f); n.m.begin(); n.go(26) { null }
            assertTrue("$w ${n.said}", CatchMind.Event.HIT in n.said); assertTrue("at the head: ${n.m.x}", abs(n.m.x - 300f) < 330f); n.go(60) { null }; assertEquals(CatchMind.Event.FELL, n.said.last()); assertTrue(!n.m.visible)
            n.go(30) { hand(360f, 800f) }; assertEquals("picked up", CatchMind.Event.PICKED, n.said.last()); assertEquals(CatchMind.Phase.HELD, n.m.phase)
        }
        // the hand comes late but in time
        val l = Run(CatchMind(Thing.CHAI, Leave(Way.LENS))); l.m.begin(); l.go(14) { null }; l.go(20) { hand(200f, 700f) }; assertEquals(CatchMind.Event.CAUGHT, l.said.last())
    }

    @Test fun nothingJumps() {
        for (w in Way.entries) {
            val r = Run(CatchMind(Thing.ROSE, Leave(w, .4f))); r.go(5) { hand(420f, 800f) }; r.m.begin(); r.go(hand(420f, 800f)); var px = r.m.x; var py = r.m.y; var most = 0f
            r.go(60) { val d = kotlin.math.hypot(r.m.x - px, r.m.y - py); if (it > 1) most = maxOf(most, d); px = r.m.x; py = r.m.y; hand(420f, 800f) }
            assertTrue("$w moved $most pixels in one picture", most < 190f)
        }
    }

    @Test fun palmsAreFound() {
        // one clear palm in the answer of the model: middle, size and the way it points
        val box = FloatArray(2016 * 18); val score = FloatArray(2016) { -9f }; val i = 2 * (10 * 24 + 7); score[i] = 4f; score[i + 1] = 3f
        for (j in listOf(i, i + 1)) { val o = 18 * j; box[o] = 6f; box[o + 1] = -4f; box[o + 2] = 40f; box[o + 3] = 40f; box[o + 4] = 0f; box[o + 5] = 20f; box[o + 8] = 0f; box[o + 9] = -20f }
        val p = HandMath.palms(box, score); assertEquals("the same palm only once", 1, p.size); assertEquals(60f + 6f, p[0].cx, .01f); assertEquals(84f - 4f, p[0].cy, .01f)
        val g = HandMath.region(p[0]); assertEquals(0f, g.angle, .001f); assertEquals(104f, g.size, .01f); assertEquals(66f, g.cx, .01f); assertEquals("towards the fingers", 60f, g.cy, .01f)
        val o = FloatArray(2); HandMath.back(HandMath.Region(300f, 500f, 224f, (PI / 2).toFloat()), 112f, 12f, o); assertEquals("up in the small picture = right in the big one", 400f, o[0], .01f); assertEquals(500f, o[1], .01f)
    }

    @Test fun marksGiveTheNextPlace() {
        val h = hand(360f, 640f); val g = HandMath.region(h.x, h.y); assertEquals(0f, g.angle, .12f); assertTrue(abs(g.cx - 360f) < 60 && abs(g.cy - 600f) < 80); assertTrue("${g.size}", g.size in 240f..520f)
        // the whole hand lies inside
        for (i in 0 until 21) assertTrue(abs(h.x[i] - g.cx) < g.size / 2 && abs(h.y[i] - g.cy) < g.size / 2)
    }

    // ---------------------------------------------------------------- with real OpenGL and photos of hands

    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    @Test fun drawnInTheHand() {
        assumeTrue(GlTest.photos != null && RealGl.start()); val f = HandFinder(ctx); val all = ArrayList<Bitmap>(); val names = (System.getenv("PLAY_NAMES") ?: "fist,thumb_up,victory,woman_hands,pointing_up").split(',')
        for (thing in Thing.entries) for (n in names) {
            val gl = PlayGl(); val s = CatchScene(ctx, thing, null, ClipLabel("Shehzad", "Karachi", 1), f); s.open(gl)
            val pic = GlTest.upload(GlTest.load(File(GlTest.photos, "$n.png"))); val h = GlTest.hand(File(GlTest.photos, "$n.txt")); val o = GlPicture(pic.w, pic.h)
            for (i in 0..14) s.draw(gl, pic, h, 1_000_000_000L + i * 33_000_000L, o)
            assertEquals("no OpenGL error", 0, GLES20.glGetError()); all += GlTest.read(o); s.close(); gl.release(); pic.release(); o.release()
        }
        GlTest.sheet(all, names.size, 300, "catch_held"); f.close()
    }

    @Test fun drawnInTheAir() {
        assumeTrue(GlTest.photos != null && RealGl.start()); val f = HandFinder(ctx); val h = GlTest.hand(File(GlTest.photos, "fist.txt"))
        for (thing in (System.getenv("PLAY_THINGS") ?: "SLIPPER").split(',').map { Thing.valueOf(it) }) for (w in Way.entries) {
            val gl = PlayGl(); val s = CatchScene(ctx, thing, null, ClipLabel("Shehzad", "Karachi", 1), f); s.open(gl); val pic = GlTest.upload(GlTest.load(File(GlTest.photos, "fist.png"))); val o = GlPicture(pic.w, pic.h); val all = ArrayList<Bitmap>(); var t = 1_000_000_000L
            fun d(s: CatchScene, h: Hand?, keep: Boolean) { s.draw(gl, pic, h, t, o); t += 33_333_333L; if (keep) all += GlTest.read(o) }
            repeat(14) { d(s, h, it == 13) }; when (w) { Way.LENS -> s.mind.toss(); Way.LEFT -> s.mind.toss(-900f, -100f); Way.RIGHT -> s.mind.toss(900f, -100f); Way.UP -> s.mind.toss(10f, -900f) }
            repeat(13) { if (s.mind.phase != CatchMind.Phase.GONE) d(s, h, true) }; assertNotNull(s.mind.leave)
            val c = CatchScene(ctx, thing, s.mind.leave, ClipLabel("Ali", "Lahore", 2), f); c.open(gl); val pic2 = GlTest.upload(GlTest.load(File(GlTest.photos, "thumb_up.png"))); val h2 = GlTest.hand(File(GlTest.photos, "thumb_up.txt")); val first = all.size
            fun e(h: Hand?, keep: Boolean) { c.draw(gl, pic2, h, t, o); t += 33_333_333L; if (keep) all += GlTest.read(o) }
            e(h2, false); c.mind.begin(); repeat(30) { e(h2, true) }; assertEquals(CatchMind.Phase.HELD, c.mind.phase)
            assertEquals("no OpenGL error", 0, GLES20.glGetError()); println("SHOT ${thing.id}_${w.id}: thrown in $first pictures")
            GlTest.sheet(all, 9, 200, "catch_air_${thing.id}_${w.id}"); gl.release(); pic.release(); pic2.release(); o.release()
        }
        // nobody catches it
        val gl = PlayGl(); val s = CatchScene(ctx, Thing.SLIPPER, Leave(Way.LENS), ClipLabel("Ali", "Lahore", 2), f); s.open(gl); val pic = GlTest.upload(GlTest.load(File(GlTest.photos, "woman_hands.png"))); val o = GlPicture(pic.w, pic.h); val all = ArrayList<Bitmap>(); var t = 1_000_000_000L
        s.draw(gl, pic, null, t, o); s.mind.head(380f, 300f, 300f); s.mind.begin(); repeat(54) { t += 33_333_333L; s.draw(gl, pic, null, t, o); if (it % 2 == 0) all += GlTest.read(o) }; GlTest.sheet(all, 9, 200, "catch_hit"); f.close()
    }
}
