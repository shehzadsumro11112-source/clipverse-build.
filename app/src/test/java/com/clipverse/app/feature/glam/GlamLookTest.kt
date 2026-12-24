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

    @Test fun hiddenFaces() {
        assumeTrue(faces != null && System.getenv("GLAM_OUT") != null && RealGl.start())
        val r = GlamRenderer { GlamArt.bitmap(it) }
        for (n in listOf("a", "d")) { val b = picture(n); val f = points(n); for (h in HideStyle.entries) if (h != HideStyle.OFF) save(render(r, b, listOf(f), GlamSettings(hide = h)), "hide_${n}_${h.name}") }
        save(render(r, picture("b"), emptyList(), GlamSettings(hide = HideStyle.BLUR), veil = 1f), "hide_b_VEIL")
        r.release()
    }
}
