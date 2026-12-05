package com.clipverse.app.feature.proeditor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.ui.graphics.toArgb

/**
 * Draws one caption (a group of 2-3 words, one of them being "spoken") as a picture, with a real stroke, shadow,
 * glow and boxes. The editor preview and the exported video use this same function, so they look the same.
 * sizePx = font size in pixels, maxW = the widest a line may be (it wraps after that).
 */
object CaptionRenderer {
    private val cache = object : LinkedHashMap<String, Bitmap>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?) = size > 12
    }

    fun render(item: TextItem, sizePx: Float, maxW: Int): Bitmap {
        val key = "${item.text}|${item.hiStart}|${item.hiEnd}|${item.styleIndex}|${item.fontIndex}|${item.colorArgb}|${item.hiScale}|${sizePx.toInt()}|$maxW"
        synchronized(cache) { cache[key]?.let { if (!it.isRecycled) return it } }
        val bmp = draw(item, sizePx, maxW)
        synchronized(cache) { cache[key] = bmp }
        return bmp
    }

    private fun draw(item: TextItem, sizePx: Float, maxW: Int): Bitmap {
        val st = styleFor(item)
        val raw = item.text
        val text = if (st.upper) raw.uppercase() else raw
        val words = text.split(' ').filter { it.isNotEmpty() }
        // which word is the spoken one (hiStart is a character index in the original text)
        val hiIdx = if (item.hiStart >= 0) raw.substring(0, item.hiStart.coerceAtMost(raw.length)).count { it == ' ' } else -1

        val face = when (item.fontIndex) {
            0 -> Typeface.create("sans-serif-black", Typeface.NORMAL)
            else -> Typeface.create(fontSpecs[item.fontIndex.coerceIn(0, fontSpecs.lastIndex)].android, Typeface.BOLD)
        }
        val base = item.colorArgb ?: st.color.toArgb()
        val hi = st.hi.toArgb()
        val pad = (sizePx * 0.5f).toInt()
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = face; textSize = sizePx; style = Paint.Style.FILL }
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = face; textSize = sizePx; style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND; strokeWidth = sizePx * st.strokeEm * 2f
        }
        fun sizeOf(i: Int) = if (i == hiIdx) sizePx * item.hiScale else sizePx

        // lay the words out in lines
        val space = sizePx * 0.28f
        class W(val t: String, val i: Int, val w: Float, val sz: Float)
        val lines = ArrayList<ArrayList<W>>(); var cur = ArrayList<W>(); var curW = 0f
        for ((i, t) in words.withIndex()) {
            fill.textSize = sizeOf(i)
            val w = fill.measureText(t)
            if (cur.isNotEmpty() && curW + space + w > maxW - pad * 2) { lines += cur; cur = ArrayList(); curW = 0f }
            cur += W(t, i, w, sizeOf(i)); curW += (if (cur.size > 1) space else 0f) + w
        }
        if (cur.isNotEmpty()) lines += cur
        if (lines.isEmpty()) return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        val lineH = sizePx * 1.25f * (item.hiScale.coerceAtLeast(1f))
        val widths = lines.map { l -> l.sumOf { it.w.toDouble() }.toFloat() + space * (l.size - 1) }
        val bw = (widths.max() + pad * 2).toInt().coerceAtLeast(2)
        val bh = (lineH * lines.size + pad * 2).toInt().coerceAtLeast(2)
        val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)

        for ((li, l) in lines.withIndex()) {
            var x = (bw - widths[li]) / 2f
            val cy = pad + lineH * li + lineH / 2f
            // box behind the line
            st.bg?.let { bg ->
                val r = RectF(x - sizePx * 0.3f, cy - lineH * 0.46f, x + widths[li] + sizePx * 0.3f, cy + lineH * 0.46f)
                c.drawRoundRect(r, sizePx * 0.32f, sizePx * 0.32f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bg.toArgb() })
            }
            for (w in l) {
                val active = w.i == hiIdx
                fill.textSize = w.sz; line.textSize = w.sz
                val baseline = cy + w.sz * 0.35f
                if (active && st.activeBox != null) {   // karaoke: a rounded colour box behind the spoken word
                    val r = RectF(x - sizePx * 0.18f, cy - lineH * 0.42f, x + w.w + sizePx * 0.18f, cy + lineH * 0.42f)
                    c.drawRoundRect(r, sizePx * 0.28f, sizePx * 0.28f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = st.activeBox.toArgb() })
                }
                val color = if (active && st.activeBox == null) hi else if (active) base else base
                val glowColor = st.glow?.toArgb()
                if (glowColor != null) {                // neon: soft coloured glow around the letters
                    val g = Paint(fill).apply { this.color = if (active) hi else glowColor; setShadowLayer(sizePx * 0.45f, 0f, 0f, if (active) hi else glowColor) }
                    c.drawText(w.t, x, baseline, g); c.drawText(w.t, x, baseline, g)
                }
                if (st.shadow) {                        // drop shadow
                    val sh = Paint(fill).apply { this.color = 0x00000000; setShadowLayer(sizePx * 0.18f, sizePx * 0.06f, sizePx * 0.10f, 0xE6000000.toInt()) }
                    c.drawText(w.t, x, baseline, sh)
                }
                if (st.stroke != null) { line.color = st.stroke.toArgb(); c.drawText(w.t, x, baseline, line) }
                fill.color = color; fill.clearShadowLayer()
                if (!(st.name == "Outline" && !active)) c.drawText(w.t, x, baseline, fill)   // Outline: only the spoken word is filled
                x += w.w + space
            }
        }
        return bmp
    }
}
