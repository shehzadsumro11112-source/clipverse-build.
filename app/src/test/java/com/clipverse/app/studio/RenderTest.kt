package com.clipverse.app.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The editor's picture, drawn by the real Renderer on the computer (no phone needed). */
@RunWith(RobolectricTestRunner::class)
class RenderTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun picture(scene: Scene, time: Float, w: Int = 320, h: Int = 180): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val r = Renderer(context, w)
        r.render(Canvas(b), RectF(0f, 0f, w.toFloat(), h.toFloat()), scene, time)
        r.release()
        return b
    }

    private fun brightness(scene: Scene, time: Float): Int {
        val b = picture(scene, time)
        var sum = 0
        for (y in 20 until 160 step 10) for (x in 20 until 300 step 10) {
            val c = b.getPixel(x, y)
            sum += Color.red(c) + Color.green(c) + Color.blue(c)
        }
        return sum
    }

    private fun demo(): Project {
        val p = Project()
        p.loadDemo()
        p.clips.clear()
        return p
    }

    private fun video(p: Project) = p.assets.first { it.type == VIDEO }.also { it.hasAudio = false }

    @Test
    fun clipIsDrawn() {
        val p = demo()
        p.add(video(p), V1, 0f, 0f, 3f)
        val b = brightness(p.scene(false), 1f)
        assertTrue("nothing drawn: $b", b > 5000)
        // after the clip ends the frame is black
        assertEquals(0, brightness(p.scene(false), 5f))
    }

    @Test
    fun adjustmentClipChangesWhatIsUnder() {
        val p = demo()
        p.add(video(p), V1, 0f, 0f, 6f)
        val before = brightness(p.scene(false), 1f)
        val asset = p.addAsset("Adjustment Clip", PHOTO, 6f, ADJUSTMENT)
        val adj = p.add(asset, V1 - 1, 0f, 0f, 6f)
        val same = brightness(p.scene(false), 1f)
        assertTrue("empty adjustment changed the picture: $before -> $same", Math.abs(same - before) <= before / 50 + 50)
        adj.brightness = 0.35f
        val brighter = brightness(p.scene(false), 1f)
        assertTrue("not brighter: $before -> $brighter", brighter > before + before / 10)
        adj.maskShape = "Rectangle"
        adj.maskEffect = "Cut Out"
        adj.maskW = 0.2f
        adj.maskH = 0.2f
        val masked = brightness(p.scene(false), 1f)
        assertTrue("mask did not limit it: $before $masked $brighter", masked in (before + 1) until brighter)
    }

    @Test
    fun nestedSequenceLooksTheSame() {
        val p = demo()
        val v = video(p)
        val a = p.add(v, V1, 0f, 0f, 3f)
        val b = p.add(v, V1 - 1, 1f, 0f, 2f)
        b.brightness = 0.3f
        b.scale = 0.6f
        val whole = picture(p.scene(false), 1.5f)
        val made = p.nestClips(listOf(a.id, b.id), "Inside")!!
        assertEquals(1, p.clips.size)
        val nested = picture(p.scene(false), 1.5f)
        var diff = 0L
        for (y in 0 until 180 step 4) for (x in 0 until 320 step 4) {
            val c1 = whole.getPixel(x, y)
            val c2 = nested.getPixel(x, y)
            diff += Math.abs(Color.red(c1) - Color.red(c2)) + Math.abs(Color.green(c1) - Color.green(c2)) +
                Math.abs(Color.blue(c1) - Color.blue(c2))
        }
        val average = diff.toFloat() / (80 * 45 * 3)
        assertTrue("nested picture differs by $average per channel", average < 3f)
        // effects on the nested clip work
        made.brightness = -0.4f
        val darker = picture(p.scene(false), 1.5f)
        assertTrue(Color.red(darker.getPixel(160, 90)) < Color.red(nested.getPixel(160, 90)) ||
            Color.green(darker.getPixel(160, 90)) < Color.green(nested.getPixel(160, 90)))
    }

    @Test
    fun safeColourMakesBarsLegal() {
        val p = demo()
        val bars = p.assets.first { it.type == PHOTO && it.uri == null && it.scene == 11 }
        val clip = p.add(bars, V1, 0f, 0f, 3f)
        fun worst(): Float {
            val b = picture(p.scene(false), 1f, 160, 90)
            var k = 1f
            for (y in 0 until 90 step 3) for (x in 0 until 160 step 3) {
                val c = b.getPixel(x, y)
                k = Math.min(k, safeFactor(Color.red(c) / 255f, Color.green(c) / 255f, Color.blue(c) / 255f))
            }
            return k
        }
        val plain = worst()
        clip.safeColor = true
        val safe = worst()
        assertTrue("bars already safe: $plain", plain < 0.9f)
        assertTrue("still illegal: $safe", safe > 0.95f)
        // with colour correction on, safe colour comes last
        clip.saturation = 2f
        assertTrue(worst() > 0.95f)
    }

    @Test
    fun hiddenTrackAndOpacity() {
        val p = demo()
        p.add(video(p), V1, 0f, 0f, 3f)
        val full = brightness(p.scene(false), 1f)
        p.hidden[V1] = true
        assertEquals(0, brightness(p.scene(false), 1f))
        p.hidden[V1] = false
        p.clips[0].opacity = 0.5f
        val half = brightness(p.scene(false), 1f)
        assertTrue("opacity: $full -> $half", half in (full / 3)..(full * 2 / 3))
    }
}
