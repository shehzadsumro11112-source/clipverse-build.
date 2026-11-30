package com.clipverse.app.feature.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface

/** Draws all texts and stickers into ONE transparent picture the size of the final video (the exporter lays it over the video). */
object OverlayRenderer {
    fun render(p: EditProject, width: Int, height: Int): Bitmap? {
        if (p.texts.isEmpty() && p.stickers.isEmpty()) return null
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)

        for (s in p.stickers) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = s.size * height
                textAlign = Paint.Align.CENTER
            }
            val fm = paint.fontMetrics
            c.drawText(s.emoji, s.x * width, s.y * height - (fm.ascent + fm.descent) / 2f, paint)
        }

        for (t in p.texts) {
            val size = t.size * height
            val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = size
                color = t.color
                typeface = Typeface.DEFAULT_BOLD
                textAlign = Paint.Align.CENTER
                setShadowLayer(size * 0.08f, 0f, size * 0.03f, 0xCC000000.toInt())
            }
            val lines = t.text.split('\n')
            val lineH = size * 1.2f
            val top = t.y * height - lineH * lines.size / 2f
            lines.forEachIndexed { i, line ->
                val fm = fill.fontMetrics
                val baseline = top + lineH * i + lineH / 2f - (fm.ascent + fm.descent) / 2f
                c.drawText(line, t.x * width, baseline, fill)
            }
        }
        return bmp
    }
}
