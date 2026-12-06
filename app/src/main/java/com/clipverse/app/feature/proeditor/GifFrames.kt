package com.clipverse.app.feature.proeditor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Movie
import java.io.File

/**
 * Plays a GIF frame by frame with android.graphics.Movie (works on every Android version).
 * [frameAt] draws the picture for a time into one reused bitmap, so the preview stays light.
 */
class GifFrames private constructor(private val movie: Movie, val width: Int, val height: Int, val durationMs: Int) {
    private var bmp: Bitmap? = null
    private var canvas: Canvas? = null

    /** Frame at [timeMs] (the GIF loops). The returned bitmap is reused by the next call: copy it if you keep it. */
    fun frameAt(timeMs: Long, maxSide: Int): Bitmap {
        val k = minOf(1f, maxSide / maxOf(width, height).toFloat())
        val w = (width * k).toInt().coerceAtLeast(1)
        val h = (height * k).toInt().coerceAtLeast(1)
        var b = bmp
        if (b == null || b.width != w || b.height != h) {
            b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); bmp = b; canvas = Canvas(b)
        }
        val c = canvas!!
        b.eraseColor(Color.TRANSPARENT)
        movie.setTime((timeMs % durationMs).toInt().coerceAtLeast(0))
        c.save(); c.scale(k, k); movie.draw(c, 0f, 0f); c.restore()
        return b
    }

    companion object {
        /** null when the file is not a GIF Movie can read. */
        fun open(file: File): GifFrames? = runCatching {
            val m = Movie.decodeFile(file.absolutePath) ?: return null
            if (m.width() <= 0 || m.height() <= 0) return null
            GifFrames(m, m.width(), m.height(), if (m.duration() > 0) m.duration() else 1000)
        }.getOrNull()
    }
}
