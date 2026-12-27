package com.clipverse.app.feature.upload

import java.io.File
import java.io.RandomAccessFile

/**
 * Phones can write the place where a clip was filmed into the file ("location tags" in the camera). A posted video must never carry it.
 * This takes the place out of an MP4 / MOV file. The file keeps its length; picture and sound are not touched.
 * (From Android 10 the system hides the place already; Android 7 to 9 and clips from other phones need this.)
 */
object PlaceMark {
    private const val FREE = 0x66726565                      // "free": a box that players skip
    private val PLACE = setOf(0xA978797A.toInt(), code("loci"), code("gps "), code("gps0"))   // (c)xyz, loci, ...
    private val INSIDE = setOf(code("moov"), code("trak"), code("udta"), code("ilst"))
    private val META = code("meta"); private val KEYS = code("keys"); private val ILST = code("ilst"); private val DATA = code("data"); private val UUID = code("uuid"); private val HDLR = code("hdlr")

    private fun code(s: String) = s.fold(0) { a, c -> (a shl 8) or (c.code and 0xFF) }

    /** How many place notes were taken out. A file that is not an MP4 stays as it is. */
    fun wipe(f: File): Int = RandomAccessFile(f, "rw").use { r -> Walk(r).level(0, r.length(), 0, emptySet()) }

    private class Walk(val r: RandomAccessFile) {
        private var left = 4000                              // boxes at most, for broken files

        fun level(from: Long, to: Long, depth: Int, named: Set<Int>): Int {
            var at = from; var n = 0
            while (at + 8 <= to && left-- > 0) {
                r.seek(at); var size = r.readInt().toLong() and 0xFFFFFFFFL; val type = r.readInt(); var head = 8L
                if (size == 1L) { if (at + 16 > to) break; size = r.readLong(); head = 16 } else if (size == 0L) size = to - at
                if (size < head || at + size > to) break
                val body = at + head; val end = at + size
                when {
                    type in PLACE -> { r.seek(at + 4); r.writeInt(FREE); fill(body, end, 0); n++ }
                    type in named -> { value(body, end); n++ }                                       // a value whose key speaks of a place
                    type == META && depth < 6 -> n += meta(body, end, depth)
                    type in INSIDE && depth < 6 -> n += level(body, end, depth + 1, emptySet())
                    type == UUID && end - body in 17..4_000_000 && text(body + 16, end).contains("GPSL", true) -> { r.seek(at + 4); r.writeInt(FREE); fill(body, end, 0); n++ }
                }
                at = end
            }
            return n
        }

        /** "meta" with names and values (iPhone and others): the names say which value is a place. */
        private fun meta(from: Long, to: Long, depth: Int): Int {
            if (from + 12 > to) return 0
            r.seek(from + 4); val first = if (r.readInt() == HDLR) from else from + 4                 // with or without 4 bytes of version
            val named = HashSet<Int>(); var at = first
            while (at + 8 <= to) {
                r.seek(at); val size = r.readInt().toLong() and 0xFFFFFFFFL; val type = r.readInt(); if (size < 8 || at + size > to) break
                if (type == KEYS && size >= 16) {
                    r.seek(at + 12); val count = r.readInt().coerceIn(0, 500); var k = at + 16
                    for (i in 1..count) {
                        if (k + 8 > at + size) break
                        r.seek(k); val len = r.readInt().toLong() and 0xFFFFFFFFL; if (len < 8 || k + len > at + size) break
                        if (text(k + 8, k + len).let { it.contains("location", true) || it.contains("gps", true) }) named += i
                        k += len
                    }
                }
                at += size
            }
            at = first; var n = 0
            while (at + 8 <= to) {
                r.seek(at); val size = r.readInt().toLong() and 0xFFFFFFFFL; val type = r.readInt(); if (size < 8 || at + size > to) break
                if (type == ILST) n += level(at + 8, at + size, depth + 1, named)
                at += size
            }
            return n
        }

        /** Empties the value inside an "ilst" entry; its frame stays so the file can still be read. */
        private fun value(from: Long, to: Long) {
            if (from + 16 > to) { fill(from, to, 0); return }
            r.seek(from + 4); if (r.readInt() != DATA) { fill(from, to, 0); return }
            r.seek(from + 8); fill(from + 16, to, if (r.readInt() == 1) 32 else 0)                     // 1 = text: spaces
        }

        private fun text(from: Long, to: Long): String { val b = ByteArray((to - from).coerceIn(0, 4_000_000).toInt()); r.seek(from); r.readFully(b); return String(b, Charsets.ISO_8859_1) }
        private fun fill(from: Long, to: Long, with: Int) {
            r.seek(from); val b = ByteArray(8192) { with.toByte() }; var n = to - from
            while (n > 0) { val k = minOf(n, b.size.toLong()).toInt(); r.write(b, 0, k); n -= k }
        }
    }
}
