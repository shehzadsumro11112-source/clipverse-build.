package com.clipverse.app.feature.play

import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLES20
import androidx.test.core.app.ApplicationProvider
import com.clipverse.app.feature.glam.GlPicture
import com.clipverse.app.feature.glam.RealGl
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [RealGl.Gles::class, RealGl.Utils::class], sdk = [34])
class RoofTest {
    private fun info(say: Long = 5000, w: Float = 150f, cy: Float = 480f) = GuestInfo(FaceBox(360f, cy, w, w * 1.3f), longArrayOf(0, 3200, 3200 + say, 3200 + say + 2800))

    @Test fun everybodyHasAPlace() {
        for (n in 1..RoofPlan.MOST) {
            val s = RoofPlan.seats(n); assertEquals(n, s.size); val f = s.map { RoofPlan.faceAt(it) }
            for (i in f.indices) {
                assertTrue("$n: head $i inside", f[i].cx - f[i].w > 0 && f[i].cx + f[i].w < 720 && f[i].cy > 300)
                for (j in 0 until i) assertTrue("$n: heads $i and $j do not cover each other", hypot(f[i].cx - f[j].cx, f[i].cy - f[j].cy) > f[i].w * 1.55f)
                val p = RoofPlan.place(info(), s[i]); assertTrue("$n: the body reaches down to the table", p.y + p.h > RoofPlan.edge(s[i]) - 40f); assertTrue("looks into the room", abs(p.x + p.w * .5f - f[i].cx) < 2f)
            }
        }
    }
    @Test fun theCameraStaysInTheRoom() {
        for (n in 1..RoofPlan.MOST) {
            val t = RoofTime(List(n) { info(1000L + 900 * it) }); var was = t.cam(0f); var x = 0f
            while (x < t.total) {
                val c = t.cam(x); for (d in listOf(RoofPlan.WALL, RoofPlan.SOFA, RoofPlan.TABLE)) { val l = RoofPlan.seen(RoofPlan.LAYER, c, d); assertTrue("$n at $x: no edge of the room is seen ${l.x} ${l.y} ${l.x + l.w} ${l.y + l.h}", l.x <= .6f && l.y <= .6f && l.x + l.w >= 719.4f && l.y + l.h >= 1279.4f) }
                assertTrue("$n at $x: smooth", hypot(c.x - was.x, c.y - was.y) < 34f && abs(ln(c.zoom / was.zoom)) < .06f); was = c; x += 1 / 30f
            }
        }
    }
    @Test fun everybodySpeaksOnce() {
        val g = listOf(info(4000), info(200), info(7000)); val t = RoofTime(g); assertTrue(t.speaks(0) >= RoofTime.INTRO); assertEquals("said nothing", -1f, t.speaks(1), 0f); assertTrue(t.speaks(2) > t.speaks(0) + 4f); assertTrue(t.finale > t.speaks(2) + 7f); assertTrue(t.total > t.finale + 2.7f)
        val heard = Array(3) { LongArray(2) { -1 } }; var x = 0f
        while (x < t.total) {
            for (i in 0..2) { val d = t.act(i, x); val p = g[i].parts; assertTrue("inside its part", d.ms >= p[d.part] && d.ms <= p[d.part + 1]); if (d.part == 1) { if (heard[i][0] < 0) heard[i][0] = d.ms; heard[i][1] = d.ms }; if (d.part == 1) assertEquals("the camera is there", i, t.speaker(x)); if (x >= t.finale) assertEquals(2, d.part) }
            x += 1 / 30f
        }
        assertTrue(heard[0][0] - 3200 < 40 && 7200 - heard[0][1] < 60); assertTrue(heard[2][0] - 3200 < 40 && 10200 - heard[2][1] < 60); assertEquals(-1L, heard[1][0])
    }
    @Test fun theSoundIsWhereTheMouthMoves() {
        val g = listOf(info(3000), info(4000)); val t = RoofTime(g); val r = Pcm.RATE
        // the first one is quiet, the second one loud; each has an own tone while speaking, silence while smiling
        fun voice(i: Int, amp: Float, hz: Float) = ShortArray((g[i].parts[3] * r / 1000).toInt()) { k -> val ms = k * 1000L / r; if (ms < g[i].parts[1]) 0 else (amp * sin(k * hz * 6.2832f / r)).toInt().toShort() }
        val s = Pcm.roof(t, listOf(voice(0, 900f, 300f), voice(1, 15000f, 500f)), ShortArray(0)); assertEquals((t.total * r).toInt(), s.size)
        val a = Pcm.loud(s, ((t.speaks(0) + .2f) * r).toInt(), ((t.speaks(0) + 2.8f) * r).toInt()); val b = Pcm.loud(s, ((t.speaks(1) + .2f) * r).toInt(), ((t.speaks(1) + 3.8f) * r).toInt()); assertTrue("equally loud: $a $b", a / b in .55f..1.8f && b > 3000f); assertTrue(Pcm.loud(s, 0, (2.4f * r).toInt()) < 10f); assertTrue(Pcm.loud(s, ((t.finale + .3f) * r).toInt(), ((t.finale + 2f) * r).toInt()) > 1500f)
        // with music: it is quieter while somebody speaks and ends softly
        val m = ShortArray(r * 9) { (9000 * sin(it * 100f * 6.2832f / r)).toInt().toShort() }; val q = Pcm.roof(t, listOf(ShortArray(0), ShortArray(0)), m); assertTrue(Pcm.loud(q, r, 2 * r) > 1500f); assertTrue(Pcm.loud(q, q.size - r / 5, q.size) < 500f); assertTrue(Pcm.peak(s) < 32768)
    }
    @Test fun numbersFromAnotherPhone() {
        val i = info(); val j = GuestInfo.of(JSONObject(i.json().toString())); assertNotNull(j); assertEquals(i.face.w, j!!.face.w, .01f); assertEquals(i.say, j.say)
        assertNull("no nonsense", GuestInfo.of(JSONObject("""{"face":[1,2,3],"parts":[0,1,2,3]}"""))); assertNull(GuestInfo.of(JSONObject("""{"face":[360,400,150,200],"parts":[0,5000,3000,9000]}""")))
        val h = House("h1", Room.EID, "Eid", "Ali", listOf(Visitor("a.mp4", "Ali", "Lahore", i, "x1", "k")), 5L, "abc123", "key"); val b = RoofBox.read(JSONObject(RoofBox.write(h).toString())); assertEquals("Ali", b.people[0].name); assertEquals("key", b.key); assertEquals(5000L, b.people[0].info.say)
        assertEquals("c" to "aB3xY7k2", TogetherApi.codeOf("Catch it: https://v.clipverse.click/c/aB3xY7k2 now")); assertEquals("r" to "Zz9912", TogetherApi.codeOf("v.clipverse.click/r/Zz9912")); assertEquals(null to "aB3xY7k2", TogetherApi.codeOf(" aB3xY7k2 ")); assertNull(TogetherApi.codeOf("hello there"))
    }

    // ---------------------------------------------------------------- with real OpenGL

    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private fun mask(n: String): PersonMask {
        val b = GlTest.load(File(GlTest.photos, "${n}_mask.png")); val d = ByteArray(b.width * b.height); for (y in 0 until b.height) for (x in 0 until b.width) d[y * b.width + x] = (b.getPixel(x, y) and 255).toByte()
        val f = File(GlTest.photos, "${n}_face.txt").readText().trim().split(' ').map { it.toFloat() }; return PersonMask(b.width, b.height, d, FaceBox(f[0], f[1], f[2], f[3]))
    }
    private fun flip(b: Bitmap) = Bitmap.createBitmap(b, 0, 0, b.width, b.height, android.graphics.Matrix().apply { preScale(-1f, 1f) }, false)

    @Test fun peopleSitInTheRoom() {
        assumeTrue(GlTest.photos != null && RealGl.start() && runCatching { ctx.assets.open("play/room_eid_table.webp").close(); true }.getOrDefault(false)); val names = (System.getenv("PLAY_NAMES") ?: "lady,man").split(',')
        for (room in Room.entries.filter { r -> System.getenv("PLAY_ROOMS")?.split(',')?.contains(r.id) ?: true }) {
            val gl = PlayGl(); val packs = ArrayList<Pair<GlPicture, GuestInfo>>(); val live = ArrayList<Bitmap>()
            for ((i, n) in names.withIndex()) {
                val pic = GlTest.upload(GlTest.load(File(GlTest.photos, "$n.png"))); val m = mask(n); val s = RoofScene(ctx, room, room.title, RoofPlan.seats(3)[i % 3]); s.post = { it() }; s.open(gl); val o = GlPicture(720, 1280); var t = 1_000_000_000L; s.on = true; val pack = GlPicture(RoofPainter.PW, RoofPainter.PH)
                for (k in 0..80) { if (k == 40 || k == 60) s.mark(); s.draw(gl, pic, m, t, o); s.prepare(gl, pic, m, t); pack.into(); assertTrue(s.record(gl, pic, m, t, pack.w, pack.h)); t += 50_000_000L }
                assertEquals("no OpenGL error", 0, GLES20.glGetError()); val info = s.info(); assertNotNull(info); assertEquals(2000f, info!!.parts[1].toFloat(), 60f); live += GlTest.read(o); packs += pack to info; if (room == Room.entries.first()) GlTest.save(GlTest.read(pack), "roof_pack_$n"); s.close(); pic.release(); o.release()
            }
            GlTest.sheet(live, live.size, 480, "roof_live_${room.id}")
            val paint = RoofPainter(ctx, gl, room, room.title); val o = GlPicture(1080, 1920); val all = ArrayList<Bitmap>()
            for (n in listOf(2, 3, 5, 7)) {
                val infos = List(n) { packs[it % packs.size].second }; val time = RoofTime(infos); val seats = time.seats
                for (at in (if (n == 5) listOf(.1f, 2.4f, time.speaks(0) + 2f, time.speaks(3) + 1.2f, time.finale + 2f) else listOf(2.4f))) {
                    paint.draw(time.cam(at), infos.indices.map { i -> val p = packs[i % packs.size].first; RoofPainter.Guest(PersonTex(p.tex, RoofPainter.PACK_COLOR, p.tex, RoofPainter.PACK_MASK), infos[i], seats[i], RoofPainter.gain(infos[i], room)) }, at) { o.into() }
                    assertEquals("no OpenGL error", 0, GLES20.glGetError()); all += GlTest.read(o)
                }
            }
            GlTest.sheet(all, 4, 480, "roof_film_${room.id}"); GlTest.save(all[1], "roof_one_${room.id}"); gl.release(); o.release()
        }
        GlTest.save(RoofFilm.card(ctx, Room.EID, listOf("Karachi", "Lahore", "Dubai").map { RoofFilm.Guest(File("x"), info(), "Ali", it) }, true), "roof_card"); GlTest.save(RoofFilm.tag(ctx, "Ammi", "Karachi"), "roof_tag")
    }
}
