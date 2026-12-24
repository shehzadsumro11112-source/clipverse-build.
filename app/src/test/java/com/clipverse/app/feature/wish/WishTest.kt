package com.clipverse.app.feature.wish

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.clipverse.app.core.push.PendingOpen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.Calendar

/** Wish videos: drawn by the real code on the computer (no phone needed). */
@RunWith(RobolectricTestRunner::class)
class WishTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private fun day(y: Int, m: Int, d: Int) = Calendar.getInstance().apply { clear(); set(y, m - 1, d, 12, 0) }
    private fun input(d: WishDesign, to: String = "Ali", lang: WishLang = WishLang.EN, msg: String? = null, photo: Bitmap? = null) =
        WishInput(d, to, "Shehzad", msg ?: d.occasion.messages(lang)[0], lang, photo, true, 2027)
    private fun picture(r: WishRenderer, t: Float, w: Int = 270): Bitmap = Bitmap.createBitmap(w, w * 16 / 9, Bitmap.Config.ARGB_8888).also { r.draw(Canvas(it), t) }
    private fun different(a: Bitmap, b: Bitmap): Float {
        var n = 0; var s = 0L
        for (y in 0 until a.height step 5) for (x in 0 until a.width step 5) { val p = a.getPixel(x, y); val q = b.getPixel(x, y); s += Math.abs(Color.red(p) - Color.red(q)) + Math.abs(Color.green(p) - Color.green(q)) + Math.abs(Color.blue(p) - Color.blue(q)); n += 3 }
        return s / n.toFloat()
    }

    @Test fun everyDesignDrawsItsWholeStoryAndIsNeverEmpty() {
        for (d in WishDesigns.all) {
            val r = WishRenderer(ctx, input(d), 270)
            var t = 0f
            while (t <= WishTime.TOTAL) { val b = picture(r, t); for (p in listOf(b.getPixel(1, 1), b.getPixel(268, 478), b.getPixel(135, 240))) assertEquals("${d.id} at $t: no holes", 255, Color.alpha(p)); t += .35f }
            // the first picture (WhatsApp's thumbnail) is the full card with the name; the same time gives the same picture
            assertTrue(d.id, different(picture(r, 0f), picture(r, WishTime.POSTER)) < .5f)
            assertTrue("${d.id}: the name is on the first picture", different(picture(r, 0f), picture(WishRenderer(ctx, input(d, "Muhammad"), 270), 0f)) > 1f)
            assertTrue("${d.id}: end card", different(picture(r, 10.4f), picture(r, 8.4f)) > 8f)
        }
    }

    @Test fun afterReleaseNothingIsDrawnAndNothingBreaks() {
        val r = WishRenderer(ctx, input(WishDesigns.all[0]), 270); picture(r, 5f); r.release(); r.release()
        assertEquals(0, picture(r, 5f).getPixel(100, 100))
    }

    @Test fun textsFitWhateverIsWritten() {
        val art = WishArt(ctx, 270)
        val look = TextLook("wish_script", Color.WHITE)
        for (s in listOf("Al", "Ali Raza", "Muhammad Abdullah Khan Sumro", "Maximiliana-Alexandrowna", "عائشہ خان", "محمد عبداللہ", "राहुल शर्मा", "Zara ❤️🎉", "O'Neil & Çağrı"))
            for (lines in 1..2) { val p = art.text(s, look, 260f, 900f, lines, 1.5f); assertTrue("$s is ${p.w} wide", p.w <= 965f); assertTrue(p.w > 20f) }
        // small texts too (Urdu letters are drawn bigger there): invitations, messages, buttons
        for (l in WishLang.entries) for (s in listOf(l.invite, l.free, l.from("Muhammad Abdullah Khan Sumro")) + WishOccasion.entries.flatMap { it.messages(l) }) for ((size, w) in listOf(88f to 900f, 56f to 700f, 50f to 420f)) for (lines in 1..3) {
            val p = art.text(s, look, size, w, lines); assertTrue("$s at $size is ${p.w} wide, room $w", p.w <= w * 1.07f)
        }
        // couples stay together: the "&" begins the second line or all is one line
        val (l, _) = art.linesOf("Abdul-Rehman & Fatima-Zahra", look, 300f, 700f, 2)
        assertTrue(l.toString(), l.size == 1 || l[1].startsWith("&"))
        // a long message with a photo still ends above the lower edge
        val ph = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        for (d in WishDesigns.all) picture(WishRenderer(ctx, input(d, "Muhammad Abdullah Khan", msg = "x".repeat(20) + " and a very long message that goes on and on, with joy, health, love and a lot of success for all", photo = ph), 270), 5.8f)
    }

    @Test fun everyLanguageHasItsTexts() {
        for (l in WishLang.entries) { assertTrue(l.invite.isNotBlank() && l.free.isNotBlank() && l.from("Ali").contains("Ali")); for (o in WishOccasion.entries) { assertTrue(o.title(l).isNotBlank()); assertEquals("$o $l", 3, o.messages(l).toSet().size); assertTrue(o.messages(l).all { it.length <= 110 }) } }
    }

    @Test fun everyDesignHasItsCoverAndTune() {
        for (d in WishDesigns.all) { ctx.assets.open("wish/posters/${d.id}.webp").use { assertTrue(it.readBytes().size > 5000) }; ctx.assets.open(d.tune.asset!!).use { assertTrue(it.readBytes().size > 50_000) } }
        // the web page knows the same designs
        val js = File("../server-add/account-server/wish.js").readText()
        for (d in WishDesigns.all) { assertTrue(d.id, js.replace('"', '\'').contains("['${d.id}', '${d.name}', '${d.occasion.label}']")); assertTrue(File("../server-add/account-server/public/wish/${d.id}-card.jpg").exists()) }
    }

    @Test fun newYearIsFirstOnlyInItsSeason() {
        assertEquals(WishOccasion.NEW_YEAR, WishDesigns.occasions(day(2026, 12, 23)).first()); assertEquals(WishOccasion.NEW_YEAR, WishDesigns.occasions(day(2027, 1, 7)).first())
        assertEquals(WishOccasion.BIRTHDAY, WishDesigns.occasions(day(2027, 1, 8)).first()); assertEquals(WishOccasion.entries.toSet(), WishDesigns.occasions(day(2027, 5, 1)).toSet())
        assertEquals(2027, WishDesigns.year(day(2026, 12, 23))); assertEquals(2027, WishDesigns.year(day(2027, 1, 3))); assertEquals(2028, WishDesigns.year(day(2027, 11, 3)))
    }

    @Test fun wishLinksOpenTheDesign() {
        PendingOpen.wish.value = null; PendingOpen.fromLink("v.clipverse.click", listOf("w", "neon")); assertEquals("neon", PendingOpen.wish.value); assertNotNull(WishDesigns.byId("neon"))
        PendingOpen.fromLink("v.clipverse.click", listOf("w")); assertEquals("", PendingOpen.wish.value)
        PendingOpen.wish.value = null; PendingOpen.fromLink("evil.example", listOf("w", "neon")); assertNull(PendingOpen.wish.value)
        PendingOpen.fromLink("v.clipverse.click", listOf("w", "../x")); assertEquals("", PendingOpen.wish.value); PendingOpen.wish.value = null
        PendingOpen.videoId.value = null; PendingOpen.fromLink("v.clipverse.click", listOf("s", "D8cDLT2m3naWvpSZnQSW")); assertEquals("D8cDLT2m3naWvpSZnQSW", PendingOpen.videoId.value); PendingOpen.videoId.value = null
    }

    @Test fun photoIsCutWhereThePersonPutIt() {
        // left half red, right half blue, twice as wide as high
        val b = Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888); Canvas(b).apply { drawColor(Color.RED); drawRect(200f, 0f, 400f, 200f, android.graphics.Paint().apply { color = Color.BLUE }) }
        val (rx, ry) = WishPhoto.room(b, 1f); assertEquals(.5f, rx, .001f); assertEquals(0f, ry, .001f)
        val mid = WishPhoto.cut(b, 1f, 0f, 0f, 100); assertEquals(Color.RED, mid.getPixel(20, 50)); assertEquals(Color.BLUE, mid.getPixel(80, 50))
        assertEquals(Color.RED, WishPhoto.cut(b, 1f, .5f, 0f, 100).getPixel(80, 50)); assertEquals(Color.BLUE, WishPhoto.cut(b, 1f, -.5f, 0f, 100).getPixel(20, 50))
        for (z in listOf(1f, 2.3f)) { val (x, y) = WishPhoto.room(b, z); for (sx in listOf(-1, 1)) for (sy in listOf(-1, 1)) { val c = WishPhoto.cut(b, z, x * sx, y * sy, 50); for (p in listOf(1 to 1, 48 to 1, 1 to 48, 48 to 48)) assertEquals("no empty corner", 255, Color.alpha(c.getPixel(p.first, p.second))) } }
    }

    /** WISH_OUT = a folder: pictures of the designs in WISH_IDS at several moments, to look at them on the computer. */
    @Test fun pictures() {
        val out = System.getenv("WISH_OUT")?.let { File(it).apply { mkdirs() } }; org.junit.Assume.assumeTrue(out != null)
        val face = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888).also { com.clipverse.app.feature.glam.GlamArt.lookThumb(com.clipverse.app.feature.glam.Glam.look("rose"), 400).let { f -> Canvas(it).drawBitmap(f, 0f, 0f, null) } }
        for (id in System.getenv("WISH_IDS").split(',')) { val d = WishDesigns.byId(id)!!
            val cases = listOf(input(d, d.sample) to listOf(.2f, 1.1f, 1.7f, 2.3f, 3.2f, 5.6f, 8f), input(d, "Ayesha Khan", WishLang.UR, photo = face) to listOf(5.6f), input(d, "Zara", WishLang.HI) to listOf(5.6f), input(d, "Muhammad Abdullah & Fatima", WishLang.RU, photo = face) to listOf(5.6f))
            val sheet = Bitmap.createBitmap(10 * 270, 480, Bitmap.Config.ARGB_8888); val c = Canvas(sheet); var n = 0
            for ((inp, ts) in cases) { val r = WishRenderer(ctx, inp, 540); for (t in ts) { c.drawBitmap(Bitmap.createScaledBitmap(picture(r, t, 540), 270, 480, true), n * 270f, 0f, null); n++ }; r.release() }
            // the cover in the app and the picture on the web page
            WishRenderer(ctx, WishInput(d, d.sample, "", d.occasion.messages(WishLang.EN)[0], WishLang.EN, null, false, 2027), 1080, withEnd = false).let { r -> File(out, "poster_$id.png").outputStream().use { picture(r, WishTime.POSTER, 1080).compress(Bitmap.CompressFormat.PNG, 90, it) }; r.release() }
            // the end card in every language
            val ends = Bitmap.createBitmap(5 * 270, 480, Bitmap.Config.ARGB_8888); WishLang.entries.forEachIndexed { i, l -> val r = WishRenderer(ctx, input(d, "Ayesha", l, d.occasion.messages(l)[1]), 270); Canvas(ends).drawBitmap(picture(r, if (i % 2 == 0) 10.4f else 8f), i * 270f, 0f, null); r.release() }
            File(out, "ends_$id.png").outputStream().use { ends.compress(Bitmap.CompressFormat.PNG, 90, it) }
            val urdu = Bitmap.createBitmap(3 * 270, 480, Bitmap.Config.ARGB_8888); for (i in 0..2) { val r = WishRenderer(ctx, input(d, "محمد عبداللہ", WishLang.UR, d.occasion.messages(WishLang.UR)[i]), 270); Canvas(urdu).drawBitmap(picture(r, 8f), i * 270f, 0f, null); r.release() }
            File(out, "urdu_$id.png").outputStream().use { urdu.compress(Bitmap.CompressFormat.PNG, 90, it) }
            File(out, "wish_$id.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 90, it) }
        }
    }
}
