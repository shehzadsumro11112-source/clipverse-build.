package com.clipverse.app.feature.photofx

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.clipverse.app.feature.style.StylePhoto
import com.clipverse.app.feature.wish.WishTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Photo effects: the plan is complete for every number of photos, every design draws at every moment. FX_OUT = folder for contact sheets, FX_PHOTOS = photos to use. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class PhotoFxTest {
    private val ctx get() = RuntimeEnvironment.getApplication()

    @Test fun plans() {
        for (k in PhotoFxKind.entries) for (n in 1..8) {
            val photos = List(n) { StylePhoto(it.toLong(), Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)) }; val p = PhotoFxPlan(PhotoFxInput(k, photos))
            assertEquals("every photo is seen ($k, $n)", (0 until n).toSet(), p.steps.map { it.to }.toSet())
            // one move ends with the photo the next one begins with
            for (i in 1 until p.steps.size) assertEquals("$k $n step $i", p.steps[i - 1].to, p.steps[i].from)
            assertTrue("$k $n: ${p.total} s", p.total in 8f..30f)
            for (s in p.steps) { val beats = s.at / WishTime.BEAT; assertEquals("on the beat", Math.round(beats).toFloat(), beats, .01f) }
        }
    }

    @Test fun designs() {
        val out = System.getenv("FX_OUT")?.let { File(it).apply { mkdirs() } }; assumeTrue(out != null)
        val own = System.getenv("FX_PHOTOS")?.split(',')?.mapIndexed { i, f -> StylePhoto(i.toLong(), BitmapFactory.decodeFile(f)) }
        val want = System.getenv("FX_KINDS")?.split(',')?.map { PhotoFxKind.valueOf(it) } ?: PhotoFxKind.entries; val step = (System.getenv("FX_STEP") ?: ".5").toFloat()
        for (k in want) {
            val r = PhotoFxRenderer(ctx, PhotoFxInput(k, own ?: PhotoFxSamples.get(ctx)), 540); val n = (r.total / WishTime.BEAT / step).toInt(); val cols = 14; val w = 150; val h = 267
            val sheet = Bitmap.createBitmap(cols * w, (n + cols - 1) / cols * h, Bitmap.Config.ARGB_8888); val c = Canvas(sheet); val f = Bitmap.createBitmap(540, 960, Bitmap.Config.ARGB_8888); val p = Paint(Paint.FILTER_BITMAP_FLAG); val txt = Paint().apply { color = Color.YELLOW; textSize = 15f }
            val half = Bitmap.createBitmap(270, 480, Bitmap.Config.ARGB_8888); var ms = 0L
            for (i in 0 until n) {
                val t = i * step * WishTime.BEAT; val t0 = System.nanoTime(); r.draw(Canvas(f), t); ms += System.nanoTime() - t0; Canvas(half).drawBitmap(f, null, RectF(0f, 0f, 270f, 480f), p)
                val x = (i % cols) * w.toFloat(); val y = (i / cols) * h.toFloat(); c.drawBitmap(half, null, RectF(x, y, x + w, y + h), p); val s = r.plan.steps[r.plan.at(t)]; c.drawText("${s.move} ${"%.1f".format((t - s.at) / WishTime.BEAT)}", x + 4, y + 16, txt)
            }
            File(out, "fx_$k.jpg").outputStream().use { sheet.compress(Bitmap.CompressFormat.JPEG, 88, it) }; println("STYLE $k: ${r.total} s, ${ms / n / 100_000 / 10f} ms a picture"); r.release()
        }
    }
}
