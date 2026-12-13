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
        val key = "${item.text}|${item.hiStart}|${item.hiEnd}|${item.styleIndex}|${item.fontIndex}|${item.colorArgb}|${item.hiScale}|${item.curve}|${sizePx.toInt()}|$maxW"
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
        // text templates: gradient fill (top -> bottom of a line); a chosen colour turns the gradient off
        fun gradientFor(top: Float, bottom: Float): android.graphics.Shader? =
            if (st.gradient != null && item.colorArgb == null && st.gradient.size >= 2)
                android.graphics.LinearGradient(0f, top, 0f, bottom, st.gradient.map { it.toArgb() }.toIntArray(), null, android.graphics.Shader.TileMode.CLAMP)
            else null
        if (item.curve != 0f && item.kind != TextKind.CAPTION && text.isNotBlank()) return drawCurved(text, item, st, face, sizePx, base, ::gradientFor)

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
                val tw = w.sz
                if (glowColor != null) {                // neon: layered soft glow (wide + tight) around the letters, then a bright core
                    val gc = if (active) hi else glowColor
                    for ((rad, alpha) in listOf(0.55f to 0.45f, 0.32f to 0.7f, 0.14f to 1f)) {
                        val g = Paint(fill).apply {
                            this.color = gc; this.alpha = (255 * alpha).toInt()
                            style = Paint.Style.FILL_AND_STROKE; strokeWidth = tw * 0.05f
                            maskFilter = android.graphics.BlurMaskFilter(tw * rad, android.graphics.BlurMaskFilter.Blur.NORMAL)
                        }
                        c.drawText(w.t, x, baseline, g)
                    }
                }
                if (st.shadow) {                        // soft drop shadow (blurred) + a tight contact shadow
                    val soft = Paint(fill).apply {
                        this.color = 0xB3000000.toInt(); style = Paint.Style.FILL_AND_STROKE; strokeWidth = tw * st.strokeEm
                        maskFilter = android.graphics.BlurMaskFilter(tw * 0.14f, android.graphics.BlurMaskFilter.Blur.NORMAL)
                    }
                    c.drawText(w.t, x + tw * 0.05f, baseline + tw * 0.09f, soft)
                    val tight = Paint(fill).apply {
                        this.color = 0x66000000; style = Paint.Style.FILL_AND_STROKE; strokeWidth = tw * st.strokeEm
                        maskFilter = android.graphics.BlurMaskFilter(tw * 0.04f, android.graphics.BlurMaskFilter.Blur.NORMAL)
                    }
                    c.drawText(w.t, x + tw * 0.02f, baseline + tw * 0.04f, tight)
                }
                if (st.stroke != null) {
                    // the spoken word of an Outline caption gets a bolder outline in white so the colour fill stands out
                    line.color = if (st.name == "Outline" && active) android.graphics.Color.WHITE else st.stroke.toArgb()
                    if (st.name == "Outline") line.strokeWidth = tw * (if (active) 0.10f else 0.07f) * 2f
                    c.drawText(w.t, x, baseline, line)
                }
                fill.color = color; fill.clearShadowLayer(); fill.maskFilter = null; fill.alpha = 255
                fill.shader = if (!active) gradientFor(cy - w.sz * 0.6f, cy + w.sz * 0.4f) else null
                if (!(st.name == "Outline" && !active)) c.drawText(w.t, x, baseline, fill)   // Outline: only the spoken word is filled
                fill.shader = null
                x += w.w + space
            }
        }
        return bmp
    }

    /** Curved text: one line on an arc (curve 1 = half circle arching up, -1 = arching down). Same stroke / glow / shadow / gradient. */
    private fun drawCurved(
        text: String, item: TextItem, st: TextStyleSpec, face: Typeface, sizePx: Float, base: Int,
        gradientFor: (Float, Float) -> android.graphics.Shader?
    ): Bitmap {
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = face; textSize = sizePx; style = Paint.Style.FILL; color = base }
        val w = fill.measureText(text).coerceAtLeast(1f)
        val theta = (kotlin.math.abs(item.curve).coerceIn(0.05f, 1f) * Math.PI).toFloat()   // angle of the arc
        val r = w / theta
        val half = theta / 2f
        val pad = sizePx * 0.9f
        val bw = (2f * r * kotlin.math.sin(half) + pad * 2 + sizePx).toInt().coerceAtLeast(2)
        val bh = (r * (1f - kotlin.math.cos(half)) + sizePx * 1.6f + pad * 2).toInt().coerceAtLeast(2)
        val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val up = item.curve > 0f
        val cx = bw / 2f
        val path = android.graphics.Path()
        val deg = Math.toDegrees(theta.toDouble()).toFloat()
        if (up) {   // centre below the text: letters stand on the outside of the top of the circle
            val cy = pad + sizePx + r
            path.addArc(RectF(cx - r, cy - r, cx + r, cy + r), 270f - deg / 2f, deg)
        } else {    // centre above: the line sags like a smile
            val cy = bh - pad - sizePx * 0.3f - r
            path.addArc(RectF(cx - r, cy - r, cx + r, cy + r), 90f + deg / 2f, -deg)
        }
        val tw = sizePx
        st.glow?.toArgb()?.let { gc ->
            for ((rad, alpha) in listOf(0.55f to 0.45f, 0.32f to 0.7f, 0.14f to 1f)) {
                val g = Paint(fill).apply { color = gc; this.alpha = (255 * alpha).toInt(); style = Paint.Style.FILL_AND_STROKE; strokeWidth = tw * 0.05f
                    maskFilter = android.graphics.BlurMaskFilter(tw * rad, android.graphics.BlurMaskFilter.Blur.NORMAL) }
                c.drawTextOnPath(text, path, 0f, 0f, g)
            }
        }
        if (st.shadow) {
            val soft = Paint(fill).apply { color = 0xB3000000.toInt(); style = Paint.Style.FILL_AND_STROKE; strokeWidth = tw * st.strokeEm
                maskFilter = android.graphics.BlurMaskFilter(tw * 0.14f, android.graphics.BlurMaskFilter.Blur.NORMAL) }
            c.drawTextOnPath(text, path, tw * 0.05f, tw * 0.09f, soft)
        }
        st.stroke?.let { sc ->
            val line = Paint(fill).apply { color = sc.toArgb(); style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; strokeWidth = tw * st.strokeEm * 2f }
            c.drawTextOnPath(text, path, 0f, 0f, line)
        }
        fill.shader = gradientFor(0f, bh.toFloat())
        c.drawTextOnPath(text, path, 0f, 0f, fill)
        return bmp
    }
}
