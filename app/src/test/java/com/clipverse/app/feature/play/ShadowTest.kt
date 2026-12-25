package com.clipverse.app.feature.play

import android.graphics.Bitmap
import android.opengl.GLES20
import com.clipverse.app.feature.glam.GlPicture
import com.clipverse.app.feature.glam.RealGl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.PI
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [RealGl.Gles::class, RealGl.Utils::class], sdk = [34])
class ShadowTest {
    @Test fun dancesHaveNoJumps() {
        for (m in ShadowMove.entries) {
            var was = ShadowMind.poses(m, 0f); var t = 0f
            while (t < 30f) {
                t += 1 / 30f; val p = ShadowMind.poses(m, t); assertEquals(was.size, p.size)
                for (i in p.indices) {
                    val a = was[i]; val b = p[i]; assertTrue("$m at $t: ${a.dx} -> ${b.dx}", abs(a.dx - b.dx) < .8f); assertTrue(abs(a.scale - b.scale) < .1f && abs(a.sway - b.sway) < .25f && abs(a.dip - b.dip) < .1f)
                    for ((x, y) in listOf(a.left to b.left, a.right to b.right)) if (x != null && y != null) { assertTrue("$m at $t: arm ${x.lift} -> ${y.lift}", abs(x.lift - y.lift) < .55f); assertTrue("$m at $t: bend ${x.bend} -> ${y.bend}", abs(x.bend - y.bend) < .6f) }
                    assertTrue(b.dark in 0f..0.9f && b.scale in .5f..2.5f && b.thin in .3f..1f)
                }
                was = p
            }
        }
    }
    @Test fun armsHangOnTheShoulders() {
        val p = ShadowPose(0f, 0f, 1f, .6f); val up = ShadowMind.arm(p, ArmPose(PI.toFloat(), 0f, 0f), 1); val down = ShadowMind.arm(p, ArmPose(.05f, 0f, 0f), -1)
        fun ys(a: FloatArray) = (0 until a.size / 6).flatMap { listOf(a[6 * it + 1], a[6 * it + 3]) }
        val top = ys(up).min(); val low = ys(down).max()
        assertTrue("up: over the head", top < -1.3f); assertTrue("down: beside the body", low > 4f)
        assertTrue("right arm on the right", up[2] > .9f); assertTrue("left arm on the left", down[2] < -.9f)
    }

    private fun mask(n: String): PersonMask {
        val b = GlTest.load(File(GlTest.photos, "${n}_mask.png")); val d = ByteArray(b.width * b.height); for (y in 0 until b.height) for (x in 0 until b.width) d[y * b.width + x] = (b.getPixel(x, y) and 255).toByte()
        val f = File(GlTest.photos, "${n}_face.txt").readText().trim().split(' ').map { it.toFloat() }; return PersonMask(b.width, b.height, d, FaceBox(f[0], f[1], f[2], f[3]))
    }

    @Test fun drawnOnTheWall() {
        assumeTrue(GlTest.photos != null && RealGl.start())
        for (n in (System.getenv("PLAY_NAMES") ?: "lady,man").split(',')) {
            val b = GlTest.load(File(GlTest.photos, "$n.png")); val m = mask(n)
            for (move in (System.getenv("PLAY_MOVES")?.split(',')?.map { ShadowMove.valueOf(it) } ?: ShadowMove.entries)) {
                val gl = PlayGl(); val s = ShadowScene(); s.post = { it() }; s.open(gl); s.move = move; val pic = GlTest.upload(b); val o = GlPicture(pic.w, pic.h); val all = ArrayList<Bitmap>(); var t = 1_000_000_000L
                if (move == ShadowMove.MINE) { s.learn(); repeat(40) { s.draw(gl, pic, mask(n), t, o); t += 66_000_000L }; var ok = false; s.learned { ok = it }; assertTrue(ok) }
                val every = if (move == ShadowMove.AWAY) 14 else 5; for (i in 0 until 9 * every + 1) { s.draw(gl, pic, m, t, o); t += 66_000_000L; if (i % every == 0 && i > 0) all += GlTest.read(o) }
                assertEquals("no OpenGL error", 0, GLES20.glGetError()); GlTest.sheet(all, 9, 210, "shadow_${n}_${move.id}"); s.close(); gl.release(); pic.release(); o.release()
            }
            // painted walls
            val all = ArrayList<Bitmap>(); for (w in ShadowWall.entries) { val gl = PlayGl(); val s = ShadowScene(); s.post = { it() }; s.open(gl); s.wall = w; val pic = GlTest.upload(b); val o = GlPicture(pic.w, pic.h); for (i in 0 until 34) s.draw(gl, pic, m, 1_000_000_000L + i * 66_000_000L, o); all += GlTest.read(o); s.close(); gl.release(); pic.release(); o.release() }
            GlTest.sheet(all, 6, 300, "shadow_${n}_walls")
        }
    }
}
