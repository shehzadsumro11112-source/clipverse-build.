package com.clipverse.app.feature.photofx

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.clipverse.app.feature.glam.FilterArt
import com.clipverse.app.feature.style.StylePhoto
import com.clipverse.app.feature.wish.hex

/** Example pictures until the user has chosen photos: our own flowers in soft light. No photo of a real person. */
object PhotoFxSamples {
    private var made: List<StylePhoto>? = null
    @Synchronized fun get(ctx: Context): List<StylePhoto> = made ?: listOf(
        Triple("fl_rosepink", 0xFFF7D9CF, 0xFFD98E8A), Triple("fl_frangipani", 0xFFBFE3DC, 0xFF3F8F8A), Triple("fl_lily", 0xFFE9DDF5, 0xFF9C86C8), Triple("fl_daisy", 0xFFFFE7B3, 0xFFE8A24F)
    ).mapIndexed { i, (id, a, b) -> StylePhoto(-1L - i, picture(ctx, id, hex(a), hex(b), i)) }.also { made = it }

    private fun picture(ctx: Context, id: String, light: Int, dark: Int, i: Int): Bitmap {
        val o = Bitmap.createBitmap(540, 960, Bitmap.Config.ARGB_8888); val c = Canvas(o); val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        c.drawRect(0f, 0f, 540f, 960f, Paint().apply { shader = LinearGradient(0f, 0f, 540f, 960f, light, dark, Shader.TileMode.CLAMP) })
        c.drawRect(0f, 0f, 540f, 960f, Paint().apply { shader = RadialGradient(170f, 230f, 520f, hex(0x99FFFFFF), hex(0x00FFFFFF), Shader.TileMode.CLAMP) })
        val f = FilterArt.bitmap(ctx, id)
        fun put(x: Float, y: Float, w: Float, r: Float, a: Int) { p.alpha = a; c.save(); c.rotate(r, x, y); c.drawBitmap(f, null, RectF(x - w / 2, y - w / 2 * f.height / f.width, x + w / 2, y + w / 2 * f.height / f.width), p); c.restore() }
        put(455f, 175f, 250f, 40f + 20 * i, 150); put(90f, 800f, 280f, -30f, 170); put(275f, 470f, 500f, 8f * i - 10f, 255); f.recycle(); return o
    }
}
