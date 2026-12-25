package com.clipverse.app.feature.play

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface

/** The last picture of a film: how many people, how many cities, and what it was made with. */
internal object CatchCard {
    private fun text(size: Float, color: Int, face: String = "sans-serif-black", bold: Boolean = true) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { textSize = size; this.color = color; textAlign = Paint.Align.CENTER; typeface = Typeface.create(face, if (bold) Typeface.BOLD else Typeface.NORMAL) }
    /** makes the letters smaller until the text fits */
    private fun fit(c: Canvas, s: String, x: Float, y: Float, wide: Float, p: Paint) { val k = p.textSize; while (p.measureText(s) > wide && p.textSize > 18f) p.textSize *= .95f; c.drawText(s, x, y, p); p.textSize = k }

    fun draw(ctx: Context, chain: Chain, mark: Boolean): Bitmap {
        val w = PlayEngine.W; val h = PlayEngine.H; val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        p.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), intArrayOf(0xFF3C1173.toInt(), 0xFF1A0838.toInt(), 0xFF0B0614.toInt()), floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP); c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        p.shader = RadialGradient(360f, 430f, 430f, intArrayOf(0x88D13FC8.toInt(), 0x338B3DF0, 0), floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP); c.drawRect(0f, 0f, w.toFloat(), 900f, p); p.shader = null
        // rays behind the thing
        c.save(); c.translate(360f, 430f); p.color = 0x14FFFFFF; val ray = android.graphics.Path().apply { moveTo(-14f, -120f); lineTo(14f, -120f); lineTo(52f, -640f); lineTo(-52f, -640f); close() }; repeat(16) { c.drawPath(ray, p); c.rotate(22.5f) }; c.restore()
        val t = ThingArt.big(ctx, chain.thing); val s = 470f; p.color = Color.BLACK
        c.save(); c.translate(360f, 430f); c.rotate(-8f); p.alpha = 90; val shadow = t.extractAlpha(); p.maskFilter = android.graphics.BlurMaskFilter(24f, android.graphics.BlurMaskFilter.Blur.NORMAL); c.drawBitmap(shadow, null, RectF(-s / 2 + 12, -s / 2 + 30, s / 2 + 12, s / 2 + 30), p); p.maskFilter = null; p.alpha = 255; c.drawBitmap(t, null, RectF(-s / 2, -s / 2, s / 2, s / 2), p); c.restore(); shadow.recycle(); t.recycle()

        val people = chain.people; val cities = chain.cities
        val big = if (people > 1) "$people people" else if (chain.clips.size > 1) "${chain.clips.size} throws" else "1 throw"
        fit(c, big, 360f, 780f, 640f, text(92f, Color.WHITE))
        val second = when { cities.size > 1 -> "${cities.size} cities"; cities.size == 1 -> cities[0]; else -> "one ${chain.thing.label.lowercase()}" }
        fit(c, second, 360f, 852f, 620f, text(52f, 0xFFFFC93C.toInt()))
        val names = chain.clips.map { it.name.trim() }.filter { it.isNotEmpty() }; val way = if (names.size <= 5) names.joinToString("  →  ") else names.take(3).joinToString("  →  ") + "  →  …  →  " + names.last()
        if (way.isNotEmpty()) fit(c, way, 360f, 926f, 620f, text(34f, 0xFFE8DDF8.toInt(), "sans-serif-medium", false))
        if (mark) {
            p.shader = LinearGradient(110f, 0f, 610f, 0f, 0xFFD13FC8.toInt(), 0xFF8B3DF0.toInt(), Shader.TileMode.CLAMP); c.drawRoundRect(RectF(110f, 1010f, 610f, 1108f), 49f, 49f, p); p.shader = null
            c.drawText("Catch It in ClipVerse", 360f, 1072f, text(39f, Color.WHITE)); c.drawText("Free on Google Play", 360f, 1158f, text(30f, 0xFFB9B0CC.toInt(), "sans-serif-medium", false))
        }
        return b
    }
}
