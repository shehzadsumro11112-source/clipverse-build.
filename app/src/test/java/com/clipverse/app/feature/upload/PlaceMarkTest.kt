package com.clipverse.app.feature.upload

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File

/** A posted video must not say where it was filmed. */
class PlaceMarkTest {
    private val L1 = Charsets.ISO_8859_1
    private fun box(type: String, vararg parts: ByteArray): ByteArray { val o = ByteArrayOutputStream(); val d = DataOutputStream(o); d.writeInt(8 + parts.sumOf { it.size }); d.write(type.toByteArray(L1)); parts.forEach(d::write); return o.toByteArray() }
    private fun int(n: Int) = byteArrayOf((n shr 24).toByte(), (n shr 16).toByte(), (n shr 8).toByte(), n.toByte())
    private fun key(name: String) = int(8 + name.length) + "mdta$name".toByteArray(L1)
    private fun entry(i: Int, text: String) = box(String(int(i), L1), box("data", int(1), int(0), text.toByteArray(L1)))
    private fun file(b: ByteArray) = File.createTempFile("place", ".mp4").apply { writeBytes(b); deleteOnExit() }
    private fun has(f: File, s: String) = String(f.readBytes(), L1).contains(s)

    @Test fun androidAndIphoneNotesAreTakenOut() {
        val picture = ByteArray(5000) { (it % 251).toByte() }
        val iphone = box("meta", box("hdlr", ByteArray(24)), box("keys", int(0), int(2), key("com.apple.quicktime.location.ISO6709"), key("com.apple.quicktime.make")), box("ilst", entry(1, "+31.5204+074.3587/"), entry(2, "Phone")))
        val b = box("ftyp", "isom".toByteArray()) + box("moov", box("mvhd", ByteArray(100)), box("udta", box("\u00A9xyz", int(0x00120000), "+24.8607+067.0011/".toByteArray()), box("loci", int(0), "Karachi".toByteArray(), ByteArray(12)), box("name", "My clip".toByteArray())), iphone) + box("mdat", picture)
        val f = file(b); assertEquals(3, PlaceMark.wipe(f)); val after = f.readBytes()
        assertEquals("the length stays", b.size, after.size)
        listOf("24.8607", "067.0011", "Karachi", "31.5204", "074.3587", "\u00A9xyz", "loci").forEach { assertFalse(it, has(f, it)) }
        assertTrue(has(f, "My clip")); assertTrue(has(f, "Phone")); assertTrue(has(f, "mvhd"))
        assertArrayEquals("picture and sound stay", picture, after.copyOfRange(after.size - picture.size, after.size))
        assertEquals("nothing left for a second time", 0, PlaceMark.wipe(f).let { if (has(f, "24.8607")) 1 else 0 })
    }

    @Test fun otherFilesStayAsTheyAre() {
        for (b in listOf(ByteArray(0), "not a video at all".toByteArray(), ByteArray(4096) { 7 }, box("ftyp", "isom".toByteArray()) + box("mdat", ByteArray(300) { 9 }), int(1) + "moov".toByteArray() + ByteArray(8) { -1 })) {
            val f = file(b); assertEquals(0, PlaceMark.wipe(f)); assertArrayEquals(b, f.readBytes())
        }
    }

    /** real files, made by a video program: PLACE_DIR=folder */
    @Test fun realFiles() {
        val dir = System.getenv("PLACE_DIR"); assumeTrue(!dir.isNullOrBlank())
        File(dir!!).listFiles()!!.filter { it.extension in listOf("mp4", "mov", "3gp") && !it.name.startsWith("out") }.forEach { src ->
            val f = File(dir, "out_${src.name}"); src.copyTo(f, true); val n = PlaceMark.wipe(f); println("PLACE ${src.name}: $n taken out, ${src.length()} -> ${f.length()}"); assertTrue(src.name, n > 0); assertFalse(src.name, has(f, "24.86"))
        }
    }
}
