package com.clipverse.app

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.Log
import android.widget.FrameLayout
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.clipverse.app.feature.proeditor.GlTransitions
import com.clipverse.app.feature.proeditor.TransitionOverlayView
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream

/** The transition overlay draws upright pictures: A at the start, B at the end (classic and GL transitions). */
@RunWith(AndroidJUnit4::class)
class OverlayViewTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx = inst.targetContext
    private fun say(s: String) { println(s); Log.e("ANIMTEST", s) }

    /** top half [top], bottom half [bottom]; [flip] = stored upside down (like the tail pictures). */
    private fun jpeg(top: Int, bottom: Int, flip: Boolean): ByteArray {
        val b = Bitmap.createBitmap(90, 160, Bitmap.Config.ARGB_8888)
        val c = Canvas(b); val p = Paint()
        p.color = if (flip) bottom else top; c.drawRect(0f, 0f, 90f, 80f, p)
        p.color = if (flip) top else bottom; c.drawRect(0f, 80f, 90f, 160f, p)
        val o = ByteArrayOutputStream(); b.compress(Bitmap.CompressFormat.JPEG, 95, o); return o.toByteArray()
    }
    private fun name(c: Int) = when {
        Color.red(c) > 180 && Color.green(c) < 90 && Color.blue(c) < 90 -> "RED"
        Color.blue(c) > 180 && Color.red(c) < 90 && Color.green(c) < 90 -> "BLUE"
        Color.green(c) > 180 && Color.red(c) < 90 && Color.blue(c) < 90 -> "GREEN"
        Color.red(c) > 180 && Color.green(c) > 180 && Color.blue(c) < 90 -> "YELLOW"
        else -> "#%06X".format(c and 0xFFFFFF)
    }

    @Test fun upright() {
        val host = inst.startActivitySync(Intent().setClassName(ctx.packageName, TestHostActivity::class.java.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as TestHostActivity
        lateinit var v: TransitionOverlayView
        inst.runOnMainSync { v = TransitionOverlayView(host); (host.tv.parent as FrameLayout).addView(v, FrameLayout.LayoutParams(180, 320)) }
        Thread.sleep(1500)
        val a = "a" to jpeg(Color.RED, Color.BLUE, flip = true)        // clip 1: red top, blue bottom
        val b = "b" to jpeg(Color.GREEN, Color.YELLOW, flip = false)   // clip 2: green top, yellow bottom
        val results = ArrayList<String>()
        var ok = true
        for ((label, kind) in listOf("classic Zoom Swipe" to 2, "GL fade" to GlTransitions.kindOf("Fade"), "GL CrossZoom" to GlTransitions.kindOf("CrossZoom"))) {
            for (p in listOf(0f, 1f)) {
                inst.runOnMainSync { v.draw(kind, a, b, p) }
                Thread.sleep(if (results.isEmpty()) 6000 else 700)         // the first picture also makes the shader: a slow emulator needs its time
                var bmp: Bitmap? = null
                inst.runOnMainSync { bmp = v.bitmap }
                val top = name(bmp!!.getPixel(90, 60)); val bot = name(bmp!!.getPixel(90, 260))
                results += "$label p=$p top=$top bottom=$bot"
                val want = if (p == 0f) "RED" to "BLUE" else "GREEN" to "YELLOW"
                if (top != want.first || bot != want.second) ok = false
            }
        }
        say("OVERLAY upright=$ok broken=${v.broken}\n" + results.joinToString("\n"))
        inst.runOnMainSync { v.release(); host.finish() }
        assertTrue(ok)
    }
}
