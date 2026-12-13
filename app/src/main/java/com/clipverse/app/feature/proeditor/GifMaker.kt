package com.clipverse.app.feature.proeditor

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream

/*
 * "Save as GIF": turns the exported MP4 into an animated GIF (no library needed).
 *  - frames are read at [fps] and scaled to at most [maxW] wide
 *  - ONE palette of 256 colours for the whole GIF (median cut over a few sample frames), so colours do not flicker
 *  - every frame is LZW-compressed the GIF89a way and loops forever
 */
object GifMaker {
    suspend fun mp4ToGif(context: Context, video: File, out: File, maxW: Int = 480, fps: Int = 12, maxSec: Int = 15, onProgress: (Int) -> Unit = {}): File =
        withContext(Dispatchers.Default) {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(video.absolutePath)
                val durMs = (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L).coerceAtMost(maxSec * 1000L)
                val stepMs = 1000L / fps
                val count = (durMs / stepMs).toInt().coerceAtLeast(1)
                val first = r.getFrameAtTime(0) ?: error("no picture")
                val w = (minOf(maxW, first.width) and 1.inv()).coerceAtLeast(2)
                val h = (first.height * w / first.width.toFloat()).toInt().coerceAtLeast(2)
                fun frame(i: Int): IntArray? {
                    val b = r.getFrameAtTime(i * stepMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST) ?: return null
                    val s = Bitmap.createScaledBitmap(b, w, h, true)
                    val px = IntArray(w * h); s.getPixels(px, 0, w, 0, 0, w, h)
                    if (s !== b) s.recycle(); b.recycle()
                    return px
                }
                // palette from up to 8 frames spread over the video
                val hist = IntArray(32768)
                val samples = (0 until 8).map { it * (count - 1) / 7 }.distinct()
                for (i in samples) frame(i)?.forEach { c -> hist[((c shr 9) and 0x7C00) or ((c shr 6) and 0x3E0) or ((c shr 3) and 0x1F)]++ }
                val (palette, lut) = medianCut(hist)
                out.outputStream().buffered().use { os ->
                    val g = GifWriter(os, w, h, (100 / fps).coerceAtLeast(2), palette)
                    val idx = ByteArray(w * h)
                    var last: IntArray? = null
                    for (i in 0 until count) {
                        ensureActive()
                        val px = frame(i) ?: last ?: continue
                        last = px
                        for (k in px.indices) { val c = px[k]; idx[k] = lut[((c shr 9) and 0x7C00) or ((c shr 6) and 0x3E0) or ((c shr 3) and 0x1F)] }
                        g.frame(idx)
                        onProgress((i + 1) * 100 / count)
                    }
                    g.finish()
                }
                out
            } finally { runCatching { r.release() } }
        }

    /** Median cut on a 15-bit (5:5:5) histogram -> 256 colours + a table colour15 -> palette index. Boxes always cover the whole cube. */
    private fun medianCut(hist: IntArray): Pair<IntArray, ByteArray> {
        class Box(val lo: IntArray, val hi: IntArray) {   // inclusive bounds per channel (0..31): r, g, b
            var count = 0L
            fun recount() { count = 0; forEach { count += hist[it] } }
            inline fun forEach(f: (Int) -> Unit) {
                for (rr in lo[0]..hi[0]) for (gg in lo[1]..hi[1]) for (bb in lo[2]..hi[2]) f((rr shl 10) or (gg shl 5) or bb)
            }
        }
        val boxes = ArrayList<Box>()
        boxes += Box(intArrayOf(0, 0, 0), intArrayOf(31, 31, 31)).also { it.recount() }
        while (boxes.size < 256) {
            // split the box with the most pixels that can still be split
            val b = boxes.filter { (0..2).any { c -> it.hi[c] > it.lo[c] } }.maxByOrNull { it.count } ?: break
            if (b.count == 0L && boxes.size > 16) break
            val ch = (0..2).maxByOrNull { b.hi[it] - b.lo[it] }!!
            // median along that channel
            val per = LongArray(32)
            b.forEach { c -> per[(c shr (10 - ch * 5)) and 31] += hist[c].toLong() }
            var acc = 0L; var cut = b.lo[ch]
            for (v in b.lo[ch] until b.hi[ch]) { acc += per[v]; cut = v; if (acc * 2 >= b.count) break }
            val a = Box(b.lo.clone(), b.hi.clone().also { it[ch] = cut })
            val c = Box(b.lo.clone().also { it[ch] = cut + 1 }, b.hi.clone())
            a.recount(); c.recount()
            boxes.remove(b); boxes += a; boxes += c
        }
        val palette = IntArray(256)
        val lut = ByteArray(32768)
        boxes.forEachIndexed { i, b ->
            var sr = 0L; var sg = 0L; var sb = 0L; var n = 0L
            b.forEach { c -> val k = hist[c].toLong(); sr += ((c shr 10) and 31) * k; sg += ((c shr 5) and 31) * k; sb += (c and 31) * k; n += k; lut[c] = i.toByte() }
            palette[i] = if (n > 0) {
                ((sr * 255 / (31 * n)).toInt() shl 16) or ((sg * 255 / (31 * n)).toInt() shl 8) or (sb * 255 / (31 * n)).toInt()
            } else {
                ((((b.lo[0] + b.hi[0]) / 2) * 255 / 31) shl 16) or ((((b.lo[1] + b.hi[1]) / 2) * 255 / 31) shl 8) or (((b.lo[2] + b.hi[2]) / 2) * 255 / 31)
            }
        }
        return palette to lut
    }

    /** Saves the GIF in the public gallery: Pictures/ClipVerse. */
    suspend fun saveToGallery(context: Context, gif: File): Uri? = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < 29) {
            val dir = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: return@withContext null
            val copy = File(dir, "ClipVerse_${System.currentTimeMillis()}.gif"); gif.copyTo(copy, overwrite = true)
            return@withContext Uri.fromFile(copy)
        }
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "ClipVerse_${System.currentTimeMillis()}.gif")
            put(MediaStore.Images.Media.MIME_TYPE, "image/gif")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/ClipVerse")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext null
        resolver.openOutputStream(uri)!!.use { os -> gif.inputStream().use { it.copyTo(os) } }
        values.clear(); values.put(MediaStore.Images.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        uri
    }
}

/** Minimal GIF89a writer: global 256-colour palette, endless loop, every frame full size. */
class GifWriter(private val os: OutputStream, private val w: Int, private val h: Int, private val delayCs: Int, palette: IntArray) {
    init {
        os.write("GIF89a".toByteArray())
        le(w); le(h)
        os.write(0xF7); os.write(0); os.write(0)            // global colour table, 256 colours
        for (i in 0 until 256) { val c = palette.getOrElse(i) { 0 }; os.write((c shr 16) and 255); os.write((c shr 8) and 255); os.write(c and 255) }
        os.write(byteArrayOf(0x21, 0xFF.toByte(), 0x0B)); os.write("NETSCAPE2.0".toByteArray()); os.write(byteArrayOf(3, 1, 0, 0, 0))   // loop forever
    }

    private fun le(v: Int) { os.write(v and 255); os.write((v shr 8) and 255) }

    fun frame(indices: ByteArray) {
        os.write(byteArrayOf(0x21, 0xF9.toByte(), 4, 0x04)); le(delayCs); os.write(0); os.write(0)    // graphic control: keep, delay
        os.write(0x2C); le(0); le(0); le(w); le(h); os.write(0)                                          // image descriptor
        os.write(8)                                                                                     // LZW minimum code size
        val data = lzw(indices)
        var p = 0
        while (p < data.size) { val n = minOf(255, data.size - p); os.write(n); os.write(data, p, n); p += n }
        os.write(0)
    }

    fun finish() { os.write(0x3B); os.flush() }

    /** GIF LZW: codes LSB first, 9..12 bits, clear code when the table is full. */
    private fun lzw(idx: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(idx.size / 2)
        val clear = 256; val eoi = 257
        var size = 9; var next = 258
        var acc = 0L; var bits = 0
        val dict = HashMap<Int, Int>(8192)
        fun emit(code: Int) {
            acc = acc or (code.toLong() shl bits); bits += size
            while (bits >= 8) { out.write((acc and 255).toInt()); acc = acc ushr 8; bits -= 8 }
            if (next > (1 shl size) - 1 && size < 12) size++
        }
        emit(clear)
        if (idx.isEmpty()) { emit(eoi); if (bits > 0) out.write((acc and 255).toInt()); return out.toByteArray() }
        var prefix = idx[0].toInt() and 255
        for (i in 1 until idx.size) {
            val k = idx[i].toInt() and 255
            val key = (prefix shl 8) or k
            val code = dict[key]
            if (code != null) { prefix = code; continue }
            emit(prefix)
            if (next < 4096) dict[key] = next++
            else { emit(clear); dict.clear(); size = 9; next = 258 }
            prefix = k
        }
        emit(prefix)
        emit(eoi)
        if (bits > 0) out.write((acc and 255).toInt())
        return out.toByteArray()
    }
}
