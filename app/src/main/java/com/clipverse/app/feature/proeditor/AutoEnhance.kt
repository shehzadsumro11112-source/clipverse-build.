package com.clipverse.app.feature.proeditor

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Auto Enhance (on the phone, no server): looks at a few frames of the project, measures brightness, contrast, colourfulness and
 * colour cast, and returns the Adjust slider values (-1..1) that bring them to a pleasant level: [brightness, contrast, saturation, warmth].
 * The sliders stay editable afterwards.
 */
object AutoEnhance {
    fun analyze(ctx: Context, clips: List<Clip>): FloatArray? {
        if (clips.isEmpty()) return null
        var sumY = 0.0; var sumY2 = 0.0; var sumS = 0.0; var sumR = 0.0; var sumB = 0.0; var n = 0L
        val mmr = MediaMetadataRetriever()
        try {
            val picks = ArrayList<Pair<Clip, Long>>()
            val perClip = (6 / clips.size).coerceAtLeast(1)
            for (c in clips.take(6)) for (k in 0 until perClip) {
                picks += c to (c.startMs + (c.endMs - c.startMs) * (2 * k + 1) / (2 * perClip))
            }
            var lastUri: android.net.Uri? = null
            for ((c, t) in picks) {
                if (lastUri != c.uri) { mmr.setDataSource(ctx, c.uri); lastUri = c.uri }
                val full = mmr.getFrameAtTime(t * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: continue
                val bmp = Bitmap.createScaledBitmap(full, 96, max(2, 96 * full.height / full.width), true)
                if (bmp !== full) full.recycle()
                val px = IntArray(bmp.width * bmp.height)
                bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
                for (p in px) {
                    val r = ((p shr 16) and 255) / 255.0
                    val g = ((p shr 8) and 255) / 255.0
                    val b = (p and 255) / 255.0
                    val y = 0.299 * r + 0.587 * g + 0.114 * b
                    val mx = max(r, max(g, b)); val mn = min(r, min(g, b))
                    sumY += y; sumY2 += y * y; sumR += r; sumB += b
                    sumS += if (mx > 0.02) (mx - mn) / mx else 0.0
                    n++
                }
                bmp.recycle()
            }
        } finally { runCatching { mmr.release() } }
        if (n < 100) return null
        val meanY = sumY / n
        val std = sqrt(max(0.0, sumY2 / n - meanY * meanY))
        val sat = sumS / n
        val cast = (sumB - sumR) / n                         // > 0 = bluish, < 0 = reddish
        val brightness = ((0.46 - meanY) * 0.8).coerceIn(-0.25, 0.25)
        val contrast = ((0.22 - std) * 1.6).coerceIn(-0.15, 0.30)
        val saturation = (0.40 - sat).coerceIn(-0.15, 0.30)
        val warmth = if (abs(cast) > 0.05) (cast * 0.6).coerceIn(-0.10, 0.10) else 0.0
        return floatArrayOf(brightness.toFloat(), contrast.toFloat(), saturation.toFloat(), warmth.toFloat())
    }
}
