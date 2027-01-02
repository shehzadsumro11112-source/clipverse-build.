package com.clipverse.app.feature.proeditor

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * "My effects": effects that people bring from outside (bought or free packs), kept in the app and used in every project.
 *   a video on black (fire, dust, light leaks, snow ...)  = lies over the picture, black is not seen (blend mode Screen)
 *   a video on green / blue                               = the colour is taken out
 *   a .cube file                                          = a colour look (LUT)
 *   PNG / JPG / WebP / GIF                                = a picture on top
 *   MP3 / WAV / M4A ...                                   = a sound at the playhead
 *   a .zip                                                = a whole pack of them
 * The kind is part of the file name, so the list needs no book-keeping: "<kind>__<name>.<ext>".
 */
object MyFx {
    enum class Kind(val key: String, val label: String) {
        SCREEN("screen", "Over the video"), GREEN("green", "Green screen"), BLUE("blue", "Blue screen"), VIDEO("video", "Video"),
        LUT("lut", "Colour look"), PICTURE("picture", "Picture"), GIF("gif", "GIF"), SOUND("sound", "Sound")
    }
    class Item(val file: File, val kind: Kind, val name: String)
    /** what an import did */
    class Done(val added: Int, val refused: List<String>, val noRoom: Boolean = false)

    private val videos = setOf("mp4", "mov", "webm", "mkv", "3gp", "m4v"); private val pictures = setOf("png", "jpg", "jpeg", "webp")
    private val sounds = setOf("mp3", "wav", "m4a", "aac", "ogg", "flac", "opus")
    val known: Set<String> = videos + pictures + sounds + setOf("gif", "cube", "zip")
    private const val MOST_FILES = 300

    fun dir(ctx: Context) = File(ctx.filesDir, "myfx").apply { mkdirs() }

    fun list(ctx: Context): List<Item> = (dir(ctx).listFiles() ?: emptyArray()).sortedByDescending { it.lastModified() }.mapNotNull { f ->
        val k = Kind.values().firstOrNull { f.name.startsWith(it.key + "__") } ?: return@mapNotNull null
        Item(f, k, f.nameWithoutExtension.substringAfter("__").replace('_', ' ').trim())
    }

    /** a name that is safe as a file name, whatever the pack calls it */
    fun clean(name: String): String = name.substringAfterLast('/').substringAfterLast('\\').substringBeforeLast('.').replace(Regex("[^\\p{L}\\p{N} ()-]"), " ").replace(Regex("\\s+"), " ").trim().take(48).ifBlank { "Effect" }
    fun extOf(name: String): String = name.substringAfterLast('.', "").lowercase(Locale.US)

    /** Reads the chosen files (blocking). */
    fun import(ctx: Context, uris: List<Uri>, onStep: (Int) -> Unit = {}): Done {
        var n = 0; val no = ArrayList<String>()
        try {
            for (u in uris) {
                val shown = runCatching { ctx.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null } }.getOrNull() ?: u.lastPathSegment.orEmpty()
                var ext = extOf(shown)
                if (ext !in known) ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(ctx.contentResolver.getType(u)).orEmpty().lowercase(Locale.US)
                val ins = runCatching { ctx.contentResolver.openInputStream(u) }.getOrNull()
                if (ins == null || ext !in known) { ins?.close(); no += shown.ifBlank { "a file" }; continue }
                ins.use { i ->
                    if (ext != "zip") { if (take(ctx, i, shown, ext)) onStep(++n) else no += shown }
                    else {
                        val before = n
                        ZipInputStream(i.buffered()).use { z ->
                            var seen = 0
                            while (seen < MOST_FILES) {
                                val e = z.nextEntry ?: break
                                val base = e.name.substringAfterLast('/')
                                if (e.isDirectory || base.startsWith(".") || "__MACOSX" in e.name || extOf(base) !in known - "zip") continue
                                seen++
                                if (take(ctx, z, base, extOf(base))) onStep(++n) else no += base
                            }
                        }
                        if (n == before) no += shown
                    }
                }
            }
        } catch (e: NoRoom) { return Done(n, no, true) } catch (e: IOException) { no += e.message ?: "a file" } catch (e: IllegalArgumentException) { no += "a zip that could not be read" }
        return Done(n, no)
    }

    private class NoRoom : IOException("no room")

    private fun take(ctx: Context, ins: InputStream, name: String, ext: String): Boolean {
        val d = dir(ctx); val tmp = File(d, "new.$ext")
        try {
            tmp.outputStream().use { o ->
                val buf = ByteArray(64 * 1024); var sum = 0L
                while (true) {
                    val r = ins.read(buf); if (r < 0) break
                    o.write(buf, 0, r); sum += r
                    if (sum % (8L * 1024 * 1024) < r && d.usableSpace < 250_000_000L) throw NoRoom()
                }
            }
            val kind = when (ext) {
                "cube" -> if (LutLoader.load(tmp.absolutePath) != null) Kind.LUT else null
                "gif" -> if (GifFrames.open(tmp) != null) Kind.GIF else null
                in pictures -> { val b = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }; android.graphics.BitmapFactory.decodeFile(tmp.path, b); if (b.outWidth > 0) Kind.PICTURE else null }
                in sounds -> if (MusicLibrary.durationOf(tmp) > 0L) Kind.SOUND else null
                else -> lookAt(tmp)
            } ?: return false
            var out = File(d, "${kind.key}__${clean(name)}.$ext"); var i = 2
            while (out.exists()) { if (out.length() == tmp.length()) { out.setLastModified(System.currentTimeMillis()); return true }; out = File(d, "${kind.key}__${clean(name)} ${i++}.$ext") }
            return tmp.renameTo(out)
        } finally { tmp.delete() }
    }

    /** What stands around the effect in this video: black, green, blue, or a real picture. */
    private fun lookAt(f: File): Kind? {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(f.path)
            val len = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: return null
            val kinds = listOf(0.15f, 0.4f, 0.6f, 0.85f).mapNotNull { p -> r.getFrameAtTime((len * p * 1000).toLong(), MediaMetadataRetriever.OPTION_CLOSEST_SYNC) }.map { b -> ground(b).also { b.recycle() } }
            if (kinds.isEmpty()) return null
            return kinds.groupingBy { it }.eachCount().maxByOrNull { it.value }!!.key
        } catch (e: Exception) { return null } finally { runCatching { r.release() } }
    }

    /** The edge of a picture tells what the background is. */
    internal fun ground(b: Bitmap): Kind {
        var n = 0; var green = 0; var blue = 0; var light = 0L; var all = 0L; var m = 0
        val w = b.width; val h = b.height
        for (y in 0 until 36) for (x in 0 until 36) {
            val c = b.getPixel((x + 0.5f).times(w).div(36).toInt().coerceIn(0, w - 1), (y + 0.5f).times(h).div(36).toInt().coerceIn(0, h - 1))
            val r = c shr 16 and 255; val g = c shr 8 and 255; val u = c and 255; val l = (r * 3 + g * 6 + u) / 10
            all += l; m++
            if (x in 2..33 && y in 2..33) continue
            n++; light += l
            if (g > 80 && g > r * 1.35f && g > u * 1.35f) green++ else if (u > 80 && u > r * 1.5f && u > g * 1.35f) blue++
        }
        return when { green > n * 0.6f -> Kind.GREEN; blue > n * 0.6f -> Kind.BLUE; light / n < 34 || all / m < 60 -> Kind.SCREEN; else -> Kind.VIDEO }
    }

    /** How wide a layer has to be (1 = the frame) so that it covers the whole frame. */
    fun cover(layerW: Int, layerH: Int, frameAspect: Float): Float = maxOf(1f, layerW / layerH.coerceAtLeast(1).toFloat() / frameAspect.coerceAtLeast(0.01f))
}
