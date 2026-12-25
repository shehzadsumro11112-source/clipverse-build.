package com.clipverse.app.feature.style

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import com.clipverse.app.R
import com.clipverse.app.feature.wish.CX
import com.clipverse.app.feature.wish.H
import com.clipverse.app.feature.wish.Sprite
import com.clipverse.app.feature.wish.TextLook
import com.clipverse.app.feature.wish.W
import com.clipverse.app.feature.wish.WishArt
import com.clipverse.app.feature.wish.WishTime.BEAT
import com.clipverse.app.feature.wish.argb
import com.clipverse.app.feature.wish.backOut
import com.clipverse.app.feature.wish.clamp01
import com.clipverse.app.feature.wish.hex
import com.clipverse.app.feature.wish.seg
import com.clipverse.app.feature.wish.smooth
import com.clipverse.app.feature.wish.wave

/** The small "ClipVerse" at the lower edge and the last card of a video that was made in the app. */
internal class BrandCard(private val art: WishArt) {
    private val brand = art.asset(R.drawable.cv_logo)
    private val plain = solid()
    private val logo: Sprite?; private val invite: Sprite; private val pill: Sprite; private val link: Sprite

    init {
        logo = brand?.let { b -> art.pic(300f, 300f) { c -> art.radial(c, 150f, 150f, 150f, hex(0x88D13FC8), hex(0x00D13FC8)); c.drawRoundRect(40f, 40f, 260f, 260f, 50f, 50f, logoPaint(b, 40f, 220f)) } }
        invite = art.text("Make your own video", TextLook("wish_bold", Color.WHITE, shadow = hex(0x99000000), shadowR = .10f, line = 1.18f), 84f, 900f, 2)
        val inPill = art.text("Free on Google Play", TextLook("wish_bold", Color.WHITE), 48f, 640f); val w = inPill.w + 180f
        pill = art.pic(w, 122f) { c ->
            c.drawRoundRect(8f, 8f, w - 8f, 114f, 53f, 53f, solid().apply { shader = LinearGradient(0f, 0f, w, 0f, hex(0xFFD13FC8), hex(0xFF8B3DF0), Shader.TileMode.CLAMP) })
            c.drawPath(Path().apply { moveTo(56f, 38f); lineTo(56f, 84f); lineTo(94f, 61f); close() }, solid().apply { style = Paint.Style.FILL_AND_STROKE; strokeWidth = 8f; strokeJoin = Paint.Join.ROUND }); art.put(c, inPill, 120f + inPill.w / 2, 61f)
        }
        link = art.text("clipverse.click", TextLook("wish_text", hex(0xFFEDE6FF), shadow = hex(0x88000000), shadowR = .1f), 46f, 800f)
    }

    private fun logoPaint(b: Bitmap, at: Float, size: Float) = solid().apply { shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(Matrix().apply { setScale(size / b.width, size / b.height); postTranslate(at, at) }) } }

    /** logo and name in one line, in colour [col] */
    fun mark(col: Int): Sprite {
        val txt = art.text("ClipVerse", TextLook("wish_text", col, shadow = if (Color.luminance(col) > .5f) hex(0xAA000000) else hex(0xAAFFFFFF), shadowR = .12f), 34f, 400f)
        return art.pic(txt.w + 100f, 70f) { c -> brand?.let { c.drawRoundRect(12f, 12f, 58f, 58f, 13f, 13f, logoPaint(it, 12f, 46f)) }; art.put(c, txt, 70f + txt.w / 2, 36f) }
    }

    /** the last card; [d] = seconds since it began */
    fun end(c: Canvas, d: Float) {
        plain.color = argb(.87f * smooth(seg(d, 0f, .3f)), hex(0xFF0B0418)); c.drawRect(0f, 0f, W, H, plain)
        fun pop(at: Float) = backOut(clamp01((d - at) / .34f), 1.5f)
        fun a(at: Float) = clamp01((d - at) / .14f)
        logo?.let { art.put(c, it, CX, 690f, pop(.05f), a(.05f)) }
        if (d > .12f) art.put(c, invite, CX, 950f, .8f + .2f * pop(.12f), a(.12f)); val y = 950f + invite.h / 2 + 120f
        if (d > .22f) art.put(c, pill, CX, y, pop(.22f) * (1 + .02f * wave(d, BEAT * 2)), a(.22f)); if (d > .32f) art.put(c, link, CX, y + 124f, 1f, a(.32f))
    }
}
