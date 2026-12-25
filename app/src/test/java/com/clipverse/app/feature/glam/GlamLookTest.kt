package com.clipverse.app.feature.glam

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.opengl.GLES20
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The Glam Camera's drawing, with real OpenGL on the computer. The test pictures (faces that a computer made, no real people) are not part
 * of the project: GLAM_FACES = folder with name.png + name.txt (468 x, y, z), GLAM_OUT = folder for the results. Without them only the sums are tested.
 */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [RealGl.Gles::class, RealGl.Utils::class], sdk = [34])
class GlamLookTest {
    private val faces = System.getenv("GLAM_FACES")?.let { File(it) }
    private val out = File(System.getenv("GLAM_OUT") ?: "build/glam").apply { mkdirs() }
    private fun save(b: Bitmap, n: String) = File(out, "$n.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }

    private fun upload(b: Bitmap): GlPicture {
        val p = GlPicture(b.width, b.height); val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        val d = ByteBuffer.allocateDirect(px.size * 4).order(ByteOrder.nativeOrder())
        for (y in b.height - 1 downTo 0) for (x in 0 until b.width) { val c = px[y * b.width + x]; d.put((c shr 16).toByte()); d.put((c shr 8).toByte()); d.put(c.toByte()); d.put(-1) }
        d.position(0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, p.tex)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, b.width, b.height, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, d); return p
    }
    private fun read(p: GlPicture): Bitmap {
        p.into(); val d = ByteBuffer.allocateDirect(p.w * p.h * 4).order(ByteOrder.nativeOrder()); GLES20.glReadPixels(0, 0, p.w, p.h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, d)
        val px = IntArray(p.w * p.h)
        for (y in 0 until p.h) for (x in 0 until p.w) { val o = ((p.h - 1 - y) * p.w + x) * 4; px[y * p.w + x] = (255 shl 24) or ((d.get(o).toInt() and 255) shl 16) or ((d.get(o + 1).toInt() and 255) shl 8) or (d.get(o + 2).toInt() and 255) }
        return Bitmap.createBitmap(px, p.w, p.h, Bitmap.Config.ARGB_8888)
    }
    private fun turned(b: Bitmap, deg: Int): Bitmap = if (deg % 360 == 0) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(deg.toFloat()) }, false)
    private fun points(n: String) = File(faces, "$n.txt").readText().trim().split(' ').map { it.toFloat() }.toFloatArray()
    private fun picture(n: String): Bitmap = BitmapFactory.decodeFile(File(faces, "$n.png").path, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888; inScaled = false })

    /** the finished picture, upright again; [turn] = how the camera's buffer lies */
    private fun render(r: GlamRenderer, b: Bitmap, f: List<FloatArray>, s: GlamSettings, turn: Int = 90, veil: Float = 0f, stale: List<FaceGeometry.Cover> = emptyList()): Bitmap {
        val src = upload(turned(b, 360 - turn)); val dst = GlPicture(src.w, src.h)
        f.firstOrNull()?.let { p -> FaceGeometry.tone(p) { x, y -> if (x in 0 until b.width && y in 0 until b.height) b.getPixel(x, y) and 0xFFFFFF else -1 }?.let { r.tone = it } }
        r.draw(src, turn, FaceFrame(f, stale, veil), s, 1_000_000_000L, listOf({ dst.into() }))
        assertEquals("no OpenGL error", 0, GLES20.glGetError())
        val o = turned(read(dst), turn); src.release(); dst.release(); return o
    }

    @Test fun drawnPictures() {
        assumeTrue(System.getenv("GLAM_OUT") != null)
        val ids = listOf("jhumka_ruby", "jhumka_emerald", "jhumka_silver", "chandbali", "ear_flower", "tikka_ruby", "tikka_chand", "tikka_flower", "nath_gold")
        val sheet = Bitmap.createBitmap(ids.size * 256, 512, Bitmap.Config.ARGB_8888); val c = Canvas(sheet); c.drawColor(0xFFE9B08C.toInt())
        ids.forEachIndexed { i, id -> c.drawBitmap(GlamArt.bitmap(id), i * 256f, 0f, null) }; save(sheet, "art_jewels")
        save(GlamArt.lookThumb(Glam.looks[0], 720), "drawn_face")
        val m = HideStyle.entries.mapNotNull { it.sprite }; val s2 = Bitmap.createBitmap(m.size * 512, 512, Bitmap.Config.ARGB_8888); val c2 = Canvas(s2); c2.drawColor(0xFF9AA7B8.toInt()); val p = Paint(Paint.FILTER_BITMAP_FLAG)
        m.forEachIndexed { i, id -> c2.drawBitmap(Bitmap.createScaledBitmap(GlamArt.bitmap(id), 512, 512, true), i * 512f, 0f, p) }; save(s2, "art_masks")
        val s3 = Bitmap.createBitmap(Glam.looks.size * 240, 480, Bitmap.Config.ARGB_8888); val c3 = Canvas(s3)
        Glam.looks.forEachIndexed { i, l -> c3.drawBitmap(GlamArt.lookThumb(l, 240), i * 240f, 0f, null) }
        HideStyle.entries.forEachIndexed { i, h -> c3.drawBitmap(GlamArt.hideThumb(h, 240), i * 240f, 240f, null) }; save(s3, "art_thumbs")
    }

    @Test fun looksOnFaces() {
        assumeTrue(faces != null && System.getenv("GLAM_OUT") != null && RealGl.start())
        val r = GlamRenderer { GlamArt.bitmap(it) }
        val want = System.getenv("GLAM_LOOKS")?.split(',') ?: Glam.looks.map { it.id }
        for (n in (System.getenv("GLAM_NAMES") ?: "a,b,c,d,e,f").split(',')) {
            val b = picture(n); val f = points(n)
            for (id in want) save(render(r, b, listOf(f), GlamSettings(lookId = id)), "look_${n}_$id")
        }
        r.release()
    }

    /** every filter on every face; also without a face, with a hidden face, and turned the way the phone's camera lies */
    @Test fun filters() {
        assumeTrue(faces != null && System.getenv("GLAM_OUT") != null && RealGl.start())
        val ctx = org.robolectric.RuntimeEnvironment.getApplication(); val r = GlamRenderer { FilterArt.bitmap(ctx, it) }
        val want = System.getenv("GLAM_LOOKS")?.split(',') ?: Filters.all.map { it.id }; var ms = 0L; var n = 0
        for (name in (System.getenv("GLAM_NAMES") ?: "a,c").split(',')) {
            val b = picture(name); val f = points(name)
            for (id in want) { val t = System.currentTimeMillis(); val o = render(r, b, listOf(f), GlamSettings(filterId = id, smooth = .62f)); ms += System.currentTimeMillis() - t; n++; save(o, "fx_${name}_$id") }
            // the four ways the camera's picture can lie give the same result
            val up = render(r, b, listOf(f), GlamSettings(filterId = "cocoa", smooth = .62f), 0)
            for (turn in listOf(90, 180, 270)) assertTrue("turn $turn", far(up, render(r, b, listOf(f), GlamSettings(filterId = "cocoa", smooth = .62f), turn)) < 3f)
            save(render(r, b, emptyList(), GlamSettings(filterId = "golden", smooth = .62f)), "fx_${name}_NOFACE")
            save(render(r, b, listOf(f), GlamSettings(filterId = "honey", hide = HideStyle.BLUR)), "fx_${name}_HIDDEN")
            save(render(r, b, listOf(f), GlamSettings(filterId = "snow", lookId = "bridal", smooth = .62f)), "fx_${name}_BRIDAL")
        }
        println("STYLE filters: ${ms / maxOf(1, n)} ms each"); r.release()
    }

    /** the page for photos has a context of its own and gives the same picture as the camera's code, the right way up */
    @Test @Config(shadows = [RealGl.Gles::class, RealGl.Utils::class, RealGl.Egl::class], sdk = [34]) fun photosLookLikeTheCamera() {
        assumeTrue(faces != null && System.getenv("GLAM_OUT") != null && RealGl.start())
        val ctx = org.robolectric.RuntimeEnvironment.getApplication(); val name = (System.getenv("GLAM_NAMES") ?: "a").split(',')[0]; val b = picture(name); val f = points(name); val s = GlamSettings(filterId = "rose", smooth = .62f)
        val r = GlamRenderer { FilterArt.bitmap(ctx, it) }; val camera = render(r, b, listOf(f), s, 0); r.release(); RealGl.away()
        val p = PhotoFilter(ctx, b); p.useFaces(listOf(f))
        kotlinx.coroutines.runBlocking {
            // the computer keeps red and blue the other way round than a phone when bytes are copied into a bitmap
            val full = p.draw(s).swapped(); save(full, "photo_full"); assertTrue("same as the camera: ${far(camera, full)}", far(camera, full) < 2.5f)
            val small = p.draw(s, 400).swapped(); assertEquals(400, maxOf(small.width, small.height)); save(small, "photo_small")
            val plain = p.draw(GlamSettings(smooth = 0f)).swapped(); assertTrue("nothing chosen, nothing changed: ${far(b, plain)}", far(b, plain) < 1f)
        }
        p.close(); Thread.sleep(300); assertTrue(RealGl.here())
    }

    private fun Bitmap.swapped(): Bitmap { val px = IntArray(width * height); getPixels(px, 0, width, 0, 0, width, height); for (i in px.indices) { val c = px[i]; px[i] = (c and 0xFF00FF00.toInt()) or ((c and 255) shl 16) or ((c shr 16) and 255) }; return Bitmap.createBitmap(px, width, height, Bitmap.Config.ARGB_8888) }

    /** mean difference of two pictures, 0..255 */
    private fun far(a: Bitmap, b: Bitmap): Float {
        assertEquals(a.width, b.width); assertEquals(a.height, b.height); var d = 0L; var n = 0
        for (y in 0 until a.height step 7) for (x in 0 until a.width step 7) { val p = a.getPixel(x, y); val q = b.getPixel(x, y); for (s in intArrayOf(0, 8, 16)) { d += kotlin.math.abs(((p shr s) and 255) - ((q shr s) and 255)); n++ } }
        return d / n.toFloat()
    }

    @Test fun hiddenFaces() {
        assumeTrue(faces != null && System.getenv("GLAM_OUT") != null && RealGl.start())
        val r = GlamRenderer { GlamArt.bitmap(it) }
        for (n in listOf("a", "d")) { val b = picture(n); val f = points(n); for (h in HideStyle.entries) if (h != HideStyle.OFF) save(render(r, b, listOf(f), GlamSettings(hide = h)), "hide_${n}_${h.name}") }
        save(render(r, picture("b"), emptyList(), GlamSettings(hide = HideStyle.BLUR), veil = 1f), "hide_b_VEIL")
        r.release()
    }
}
