package com.clipverse.app.feature.style

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** Style videos, drawn by the real code on the computer. */
@RunWith(RobolectricTestRunner::class)
class StyleTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private fun input(k: StyleKind, pal: Int = 0, photos: List<StylePhoto> = StyleSamples.of(k)) =
        StyleInput(k, pal, by = "@sara.designs", time = if (k == StyleKind.RECIPE) "45 min" else "", serves = if (k == StyleKind.RECIPE) "4 people" else "", ingredients = if (k == StyleKind.RECIPE) StyleSamples.ingredients else emptyList(), photos = photos)
    private fun picture(r: StyleRenderer, t: Float, w: Int = 270): Bitmap = Bitmap.createBitmap(w, w * 16 / 9, Bitmap.Config.ARGB_8888).also { r.draw(Canvas(it), t) }

    @Test fun everyMomentIsFilled() {
        for (k in StyleKind.entries) for (n in listOf(k.min, 5.coerceAtMost(k.max), k.max)) {
            val s = StyleSamples.of(k); val r = StyleRenderer(ctx, input(k, n, (0 until n).map { StylePhoto(it.toLong(), s[it % s.size].bitmap, if (it % 2 == 0) "A line of text for number $it that is rather long and must fit into its place" else "") }), 270)
            assertTrue("$k with $n photos: ${r.total} s", r.total in 8f..50f)
            var t = 0f; while (t < r.total) { val b = picture(r, t); for (p in listOf(b.getPixel(1, 1), b.getPixel(268, 478), b.getPixel(135, 240))) assertEquals("$k at $t: no holes", 255, Color.alpha(p)); t += .47f }
            assertEquals("the plan has no gaps", r.total, r.plan.parts.last().let { it.at + it.len }, .001f); r.plan.parts.zipWithNext().forEach { (a, b) -> assertEquals(a.at + a.len, b.at, .001f) }
            r.release()
        }
    }

    @Test fun longerVideosRepeatTheTuneWithoutAClick() {
        // a tone that does not fit at the place where the tune starts again: without the soft change it would click
        val rate = 8000; val n = (31.5f * rate).toInt(); val pcm = ShortArray(n * 2) { i -> (Math.sin(2 * Math.PI * 221.3 * (i / 2) / rate) * 9000).toInt().toShort() }
        fun jump(a: ShortArray): Int { var m = 0; for (i in 2 until a.size) m = maxOf(m, Math.abs(a[i] - a[i - 2])); return m }
        val natural = jump(pcm)
        for (s in listOf(9f, 29f, 31.5f, 47.3f, 70f)) {
            val o = StyleSound.arrange(pcm, rate, 2, s); assertEquals((s * rate).toInt() * 2, o.size); assertTrue("$s s: ${jump(o)} / $natural", jump(o) <= natural * 1.1f)
            assertTrue("quiet at the end", Math.abs(o[o.size - 3].toInt()) < 60); for (t in 1 until (s - 2).toInt()) { val from = t * rate * 2; assertTrue("sound at $t", (from until from + 800).maxOf { Math.abs(o[it].toInt()) } > 3000) }
        }
        assertEquals(3f, StyleSound.place(3f), 0f); assertEquals(StyleSound.LOOP_FROM + 1f, StyleSound.place(StyleSound.LOOP_TO + 1f), .001f)
    }

    /** STYLE_OUT = a folder: pictures to look at */
    @Test fun pictures() {
        val out = System.getenv("STYLE_OUT")?.let { File(it).apply { mkdirs() } }; org.junit.Assume.assumeTrue(out != null)
        for (k in StyleKind.entries) {
            val r = StyleRenderer(ctx, input(k), 540); val times = ArrayList<Float>()
            for (p in r.plan.parts) when (p.what) { StylePlan.What.PHOTO -> if (p.index < 2 || k == StyleKind.RECIPE) { if (p.index == 0) times += p.at + .2f; times += p.at + p.len * (if (k == StyleKind.GLOW) .22f else .7f); if (k == StyleKind.GLOW) { times += p.at + p.len * .42f; times += p.at + p.len * .55f; times += p.at + p.len * .9f } } else -> times += p.at + p.len * (if (p.what == StylePlan.What.TITLE) .0f else .85f) }
            val sheet = Bitmap.createBitmap(times.size * 270, 480, Bitmap.Config.ARGB_8888); val c = Canvas(sheet)
            times.forEachIndexed { i, t -> c.drawBitmap(Bitmap.createScaledBitmap(picture(r, t, 540), 270, 480, true), i * 270f, 0f, null) }; r.release()
            File(out, "style_$k.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 90, it) }
            val s2 = Bitmap.createBitmap(3 * 270, 480, Bitmap.Config.ARGB_8888); val c2 = Canvas(s2); for (q in 0..2) { val r2 = StyleRenderer(ctx, input(k, q), 270); c2.drawBitmap(picture(r2, 0f), q * 270f, 0f, null); r2.release() }
            File(out, "colors_$k.png").outputStream().use { s2.compress(Bitmap.CompressFormat.PNG, 90, it) }
        }
    }
}
