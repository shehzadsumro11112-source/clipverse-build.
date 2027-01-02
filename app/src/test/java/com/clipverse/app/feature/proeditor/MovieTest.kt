package com.clipverse.app.feature.proeditor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.abs

/** The movie tools and the effects that people bring from outside, without a phone. */
@RunWith(RobolectricTestRunner::class)
class MovieTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private fun clip(id: Long, ms: Long, anim: String? = null) = Clip(id, Uri.parse("file:///x/$id.mp4"), ms, 0L, ms, 1920, 1080, animIn = anim)

    @Test fun bars() {
        assertEquals(0f, Movie.barPart(0f, 16f / 9f), 0f)
        val p = Movie.barPart(2.39f, 16f / 9f); assertEquals(2.39f, (16f / 9f) / (1f - 2f * p), 0.01f)
        assertEquals(0f, Movie.barPart(1.85f, 2.4f), 0f)
        for ((_, b) in Movie.bars.drop(1)) assertTrue(Movie.barPart(b, 9f / 16f) in 0.05f..0.13f)
    }

    /** the middle of the layer lies where it should, and Media3 never gets a number that ends the export */
    @Test fun anchorsStayInside() {
        for (part in listOf(0.1f, 0.6f, 1f, 2.5f)) for (i in -40..40) {
            val c = i / 10f; val (a, o) = Movie.anchor(c, part)
            assertTrue(a in -1f..1f && o in -1f..1f)
            val middle = a - o * part
            if (abs(c) <= 1f + part) assertEquals(c, middle, 0.001f) else assertTrue(abs(middle) >= 1f + part - 0.001f)       // outside either way
        }
    }

    @Test fun lanesKeepTheOrder() {
        fun t(id: Long, a: Long, b: Long) = TextItem(id, "$id", TextKind.TEXT, a, b, sizeFrac = .05f, y = .5f)
        val many = (0 until 60).map { t(it.toLong(), it * 1000L, it * 1000L + 1000L) }
        assertEquals(1, Movie.lanes(many).size)
        val l = Movie.lanes(listOf(t(1, 0, 3000), t(2, 1000, 5000), t(3, 4000, 6000)))
        assertEquals(listOf(listOf(1L), listOf(2L), listOf(3L)), l.map { x -> x.map { it.id } })
        assertEquals(2, Movie.lanes(listOf(t(1, 0, 3000), t(2, 1000, 5000), t(3, 5000, 6000))).size)
    }

    @Test fun creditsRollOverTheWholePicture() {
        for (aspect in listOf(16f / 9f, 9f / 16f, 1f)) {
            var id = 1L
            val text = (1..40).joinToString("\n") { if (it % 5 == 0) "" else "Name number $it" }
            val r = Movie.credits(text, 10_000L, aspect) { id++ }
            assertTrue("${r.items.size}", r.items.size in 3..6)
            assertEquals(32, r.items.sumOf { i -> i.text.lines().count { it.isNotBlank() } })
            for (i in r.items) {
                val h = i.text.lines().size * i.sizeFrac * 1.24f * minOf(1f, aspect)
                val first = i.y + textAnimAt(i, i.startMs).dy; val last = i.y + textAnimAt(i, i.endMs).dy
                assertTrue("comes in from below $first", first - h / 2 >= 0.99f); assertTrue("goes out at the top $last", last + h / 2 <= 0.01f)
                assertTrue(i.text.lines().size <= 14)
            }
            // all blocks move with one speed and never lie on each other
            val t = 10_000L + r.lengthMs / 2
            val on = r.items.filter { t in it.startMs until it.endMs }.map { it.y + textAnimAt(it, t).dy to it.text.lines().size * it.sizeFrac * 1.24f * minOf(1f, aspect) }.sortedBy { it.first }
            on.zipWithNext().forEach { (a, b) -> assertTrue(a.first + a.second / 2 <= b.first - b.second / 2 + 0.001f) }
        }
        assertEquals(0, Movie.credits("  \n ", 0L, 1f) { 1L }.items.size)
    }

    @Test fun looksAndBlack() {
        var s = EditorState(clips = listOf(clip(1, 4000).copy(filter = 5), clip(2, 1000)))
        for (l in Movie.looks) { assertTrue(l.name, Movie.indexOf(l) > 0); assertEquals(l.name, Movie.worn(Movie.wear(s, l))?.name) }
        assertNull(Movie.worn(Movie.wear(Movie.wear(s, Movie.looks[0]), null)))
        s = Movie.toBlack(Movie.fromBlack(s, true), true)
        assertEquals("Fade", s.clips[0].animIn); assertEquals(1500L, s.clips[0].animInMs); assertEquals("Fade", s.clips[1].animOut); assertEquals(500L, s.clips[1].animOutMs)
        assertTrue(Movie.opensFromBlack(s) && Movie.endsInBlack(s)); assertTrue(ClipAnims.valid("Fade") == "Fade")
    }

    // ---------------------------------------------------------------- music that gives way
    @Test fun theMusicGoesDownAndComesBack() {
        val d = Duck(Duck.join(listOf(5000L..6000L, 6500L..8000L, 20_000L..20_050L, 30_000L..31_000L)), 0.65f)
        assertEquals(2, d.times.size)
        assertEquals(1f, d.gainAt(0), 0f); assertEquals(1f, d.gainAt(4700), 0.01f); assertEquals(0.35f, d.gainAt(5000), 0.01f); assertEquals(0.35f, d.gainAt(6300), 0.01f); assertEquals(0.35f, d.gainAt(8000), 0.01f)
        assertEquals(1f, d.gainAt(8700), 0.01f); assertEquals(1f, d.gainAt(20_000), 0f); assertEquals(0.35f, d.gainAt(30_500), 0.01f)
        var last = d.gainAt(0); for (ms in 0L..40_000L step 5) { val g = d.gainAt(ms); assertTrue("jump at $ms", abs(g - last) < 0.03f); last = g }
    }

    @Test fun loudPartsOfAFile() {
        val loud = FloatArray(400) { if (it in 80 until 160) 0.8f else 0.05f }                 // 40 a second: loud from 2 s to 4 s
        assertEquals(listOf(2000L..4000L), Duck.loudTimes(loud, 0, 10_000, 0))
        assertEquals(listOf(11_000L..13_000L), Duck.loudTimes(loud, 1000, 6000, 10_000))
        assertEquals(listOf(1000L..2000L), Duck.loudTimes(loud, 0, 5000, 0, speed = 2f))
    }

    @Test fun theExportDoesTheSame() {
        val d = Duck(listOf(1000L..2000L), 0.5f); val p = DuckProcessor(d, 500L)
        val f = androidx.media3.common.audio.AudioProcessor.AudioFormat(48_000, 2, androidx.media3.common.C.ENCODING_PCM_16BIT)
        p.configure(f); p.flush()
        val all = ArrayList<Short>()
        repeat(200) {                                                                              // 200 x 10 ms, in pieces that do not fit the 5 ms steps
            val n = 477; val b = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder()); repeat(n * 2) { b.putShort(10_000) }; b.flip()
            p.queueInput(b); val o = p.output; while (o.hasRemaining()) all += o.getShort()
        }
        fun at(ms: Long) = all[((ms - 500L) * 48).toInt() * 2] / 10_000f
        for (ms in listOf(510L, 800L, 900L, 1000L, 1500L, 2100L, 2400L)) assertEquals("$ms", d.gainAt(ms), at(ms), 0.02f)
    }

    // ---------------------------------------------------------------- effects from outside
    private fun png(w: Int, h: Int, draw: (Canvas) -> Unit = {}) = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { draw(Canvas(it)) }

    @Test fun whatStandsAroundTheEffect() {
        val white = Paint().apply { color = Color.WHITE }
        fun of(back: Int) = MyFx.ground(png(320, 180) { it.drawColor(back); it.drawCircle(160f, 90f, 50f, white) })
        assertEquals(MyFx.Kind.SCREEN, of(Color.BLACK)); assertEquals(MyFx.Kind.GREEN, of(Color.rgb(20, 200, 40))); assertEquals(MyFx.Kind.BLUE, of(Color.rgb(20, 40, 220))); assertEquals(MyFx.Kind.VIDEO, of(Color.rgb(180, 170, 150)))
    }

    @Test fun aPackIsRead() {
        val cube = "TITLE \"t\"\nLUT_3D_SIZE 2\n" + (0 until 8).joinToString("\n") { "${it and 1}.0 ${it shr 1 and 1}.0 ${it shr 2 and 1}.0" }
        val pic = ByteArrayOutputStream().also { png(64, 64) { c -> c.drawColor(Color.RED) }.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val zip = File(ctx.cacheDir, "Pack.zip")
        ZipOutputStream(zip.outputStream()).use { z ->
            fun put(n: String, b: ByteArray) { z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() }
            put("LUTs/Film: Gold & Teal.cube", cube.toByteArray()); put("../../evil/frame.png", pic); put("__MACOSX/._frame.png", pic); put("readme.txt", "x".toByteArray()); put("broken.cube", "no".toByteArray()); put("project.aep", ByteArray(20))
        }
        val d = MyFx.import(ctx, listOf(Uri.fromFile(zip)))
        assertEquals(2, d.added); assertEquals(listOf("broken.cube"), d.refused)
        val l = MyFx.list(ctx); assertEquals(setOf("Film Gold Teal", "frame"), l.map { it.name }.toSet())
        assertTrue(l.all { it.file.parentFile == MyFx.dir(ctx) && it.file.exists() })
        assertNotNull(LutLoader.load(l.first { it.kind == MyFx.Kind.LUT }.file.path))
        assertEquals(2, MyFx.import(ctx, listOf(Uri.fromFile(zip))).added); assertEquals("no doubles", 2, MyFx.list(ctx).size)
        val other = File(ctx.cacheDir, "film.aep").apply { writeText("x") }
        assertEquals(0, MyFx.import(ctx, listOf(Uri.fromFile(other))).added)
        assertTrue("nothing half is left", MyFx.dir(ctx).listFiles()!!.none { it.name.startsWith("new.") })
        // a project that is deleted does not take the effect with it
        val lut = l.first { it.kind == MyFx.Kind.LUT }.file
        val v = File(ctx.filesDir, "v.mp4").apply { writeText("v") }
        ProjectStore.save(ctx, "p9", v.path, EditorState(clips = listOf(clip(1, 2000).copy(uri = Uri.fromFile(v))), lutPath = lut.path, duck = 0.4f, bars = 2.39f))
        assertTrue(lut.path in ProjectStore.usedPaths(ctx))
        val s = ProjectStore.load(ctx, "p9")!!; assertEquals(0.4f, s.duck, 0f); assertEquals(2.39f, s.bars, 0f)
        ProjectStore.delete(ctx, "p9"); assertTrue(lut.exists())
    }

    @Test fun thePictureWaitsForTheSoundOnlyWhereThereIsSound() {
        val p = SoundPace(listOf(0L until 60_000L, 120_000L until 180_000L)); val m = p.meter(0L)
        m.configure(androidx.media3.common.audio.AudioProcessor.AudioFormat(48_000, 1, androidx.media3.common.C.ENCODING_PCM_16BIT)); m.flush()
        assertTrue(!p.ahead(10_000)); assertTrue(p.ahead(20_000)); assertTrue("a silent clip", !p.ahead(90_000)); assertTrue("the sound of this part has not begun", !p.ahead(150_000))
        m.queueInput(ByteBuffer.allocateDirect(48_000 * 2 * 10).order(ByteOrder.nativeOrder())); m.output            // ten seconds
        assertTrue(!p.ahead(20_000)); assertTrue(p.ahead(30_000))
    }

    /** a film of some gigabytes stays in the gallery; the app keeps a note */
    @Test fun aFilmIsNotCopied() {
        val files = com.clipverse.app.feature.editor.EditorFiles; val v = File(ctx.cacheDir, "a.mp4").apply { writeText("v") }
        assertEquals(Uri.fromFile(v), files.uriOf(v)); assertNull(files.refer(ctx, Uri.fromFile(v)))
        val note = File(files.dir(ctx), "film_1.ref").apply { writeText("content://media/external/video/media/77") }
        assertEquals("content://media/external/video/media/77", files.uriOf(note).toString())
        ProjectStore.save(ctx, "p8", note.path, EditorState(clips = listOf(clip(1, 2000)))); files.clear(ctx); assertTrue("the note of a saved project stays", note.exists())
        ProjectStore.delete(ctx, "p8"); files.clear(ctx); assertTrue(!note.exists())
    }

    @Test fun filmSizes() {
        assertTrue(FilmSize.isFilm(3 * 3_600_000L)); assertTrue(!FilmSize.isFilm(60_000L))
        for (side in listOf(480, 720, 1080)) { val b = FilmSize.videoBits(side, 16f / 9f, 30, false, 3 * 3_600_000L); println("SHOT film $side: $b bits/s = ${FilmSize.bytes(3 * 3_600_000L, b) / 1_000_000} MB") }
    }
}
