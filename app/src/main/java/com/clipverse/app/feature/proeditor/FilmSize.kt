package com.clipverse.app.feature.proeditor

import android.content.Context
import android.os.Build
import android.os.Environment
import java.io.File
import java.util.Locale

/**
 * Films (20 minutes and longer, up to three hours and more). With the numbers for a short clip three hours in 1080p would be 12 GB, twice on the phone
 * (the file, then the copy in the gallery). So a film gets the numbers that film sites use, is written straight into the gallery's folder, and the page says before
 * the start how big it will be and whether there is room for it.
 */
object FilmSize {
    const val FILM_MS = 20 * 60_000L
    private const val SOUND = 130_000L
    /** Android's own file writer stops at 4 GB. Above this size Media3's writer is used: it counts with 64 bits. */
    const val BIG_FILE = 3_400_000_000L

    fun isFilm(totalMs: Long) = totalMs >= FILM_MS

    /** Bits for one second of picture. [aspect] = width / height. 0 is never returned: this is also the guess for short videos, where the phone decides. */
    fun videoBits(shortSide: Int, aspect: Float, fps: Int, high: Boolean, totalMs: Long): Long {
        val long = maxOf(aspect, 1f / aspect.coerceAtLeast(0.01f)).coerceIn(1f, 2.6f)
        val pixels = shortSide.toDouble() * shortSide * long
        val rate = (if (fps in 10..60) fps else 30) / 30.0
        if (!isFilm(totalMs)) return (if (high) minOf(50_000_000.0, shortSide.toDouble() * shortSide * 16 / 9 * 30 * 0.35) else pixels * 30 * rate * 0.14).toLong()
        val perPixel = when { shortSide <= 720 -> 3.4; shortSide <= 1080 -> 2.9; else -> 2.3 }
        return (pixels * perPixel * (if (rate > 1) 1 + (rate - 1) * 0.5 else 1.0) * (if (high) 1.7 else 1.0)).toLong()
    }

    fun bytes(totalMs: Long, videoBits: Long): Long = totalMs * (videoBits + SOUND) / 8000L

    fun words(bytes: Long): String = if (bytes >= 1_000_000_000L) String.format(Locale.US, "%.1f GB", bytes / 1e9) else "${(bytes / 1_000_000L).coerceAtLeast(1L)} MB"

    fun free(ctx: Context): Long = runCatching { ctx.filesDir.usableSpace }.getOrDefault(Long.MAX_VALUE)

    /** What has to be free: a film is written once, a short video is copied to the gallery afterwards. A little room stays for the phone itself. */
    fun needs(totalMs: Long, bytes: Long): Long = (if (isFilm(totalMs) && direct) bytes else bytes * 2) + 300_000_000L

    /** From Android 11 on an app may write its own film into the folder Movies. */
    private val direct get() = Build.VERSION.SDK_INT >= 30
    private fun folder() = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "ClipVerse")

    /** The place for a film: Movies/ClipVerse, or null when it has to go the usual way. */
    fun place(totalMs: Long): File? {
        if (!isFilm(totalMs) || !direct) return null
        return runCatching {
            val f = File(folder().apply { mkdirs() }, "ClipVerse_${System.currentTimeMillis()}.mp4")
            if (f.createNewFile()) f else null
        }.getOrNull()
    }
    fun inGallery(f: File): Boolean = f.parentFile?.absolutePath == folder().absolutePath

    /** "about 1 h 20 min left", from what was done until now. */
    fun left(percent: Int, sinceMs: Long): String? {
        if (percent < 1 || sinceMs < 20_000L) return null
        val m = sinceMs * (100 - percent) / percent / 60_000L
        return when { m < 1 -> "less than a minute left"; m < 60 -> "about $m min left"; else -> "about ${m / 60} h ${m % 60} min left" }
    }
}
