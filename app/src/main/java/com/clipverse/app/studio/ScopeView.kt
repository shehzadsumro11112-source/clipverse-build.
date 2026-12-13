package com.clipverse.app.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View

/** Histogram, luma waveform and vectorscope of one video frame. */
class ScopeView(context: Context, picture: Bitmap) : View(context) {
    private val wave = Bitmap.createBitmap(picture.width, 256, Bitmap.Config.ARGB_8888)
    private val vector = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
    private val red = IntArray(256)
    private val green = IntArray(256)
    private val blue = IntArray(256)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        val w = picture.width
        val h = picture.height
        val px = IntArray(w * h)
        picture.getPixels(px, 0, w, 0, 0, w, h)
        wave.eraseColor(-16777216)
        vector.eraseColor(-16777216)
        for (i in px.indices) {
            val c = px[i]
            val r = (c shr 16) and 255
            val g = (c shr 8) and 255
            val b = c and 255
            red[r]++
            green[g]++
            blue[b]++
            val y = (r * 77 + g * 150 + b * 29) shr 8
            wave.setPixel(i % w, 255 - y, 0xFF7CFFA0.toInt())
            val cb = Math.max(0, Math.min(255, ((-43 * r - 85 * g + 128 * b) shr 8) + 128))
            val cr = Math.max(0, Math.min(255, ((128 * r - 107 * g - 21 * b) shr 8) + 128))
            vector.setPixel(cb, 255 - cr, 0xFF000000.toInt() or (c and 0xFFFFFF) or 0x404040)
        }
    }

    override fun onDraw(canvas: Canvas) {
        val d = resources.displayMetrics.density
        val w = width / 3f
        val top = 14 * d
        val h = height - top
        paint.style = Paint.Style.FILL
        canvas.drawColor(-16777216)

        var max = 1
        for (i in 1 until 255) max = Math.max(max, Math.max(red[i], Math.max(green[i], blue[i])))
        val channels = arrayOf(red, green, blue)
        val colors = intArrayOf(0x99FF4040.toInt(), 0x9940FF40.toInt(), 0x994080FF.toInt())
        for (c in 0..2) {
            paint.color = colors[c]
            for (i in 0..255) {
                val x = 4 * d + i * (w - 8 * d) / 256
                val bar = Math.min(1f, channels[c][i].toFloat() / max) * h
                canvas.drawRect(x, height - bar, x + (w - 8 * d) / 256 + 1, height.toFloat(), paint)
            }
        }
        paint.color = -1
        canvas.drawBitmap(wave, null, android.graphics.RectF(w + 4 * d, top, 2 * w - 4 * d, height.toFloat()), paint)
        val side = Math.min(w - 8 * d, h)
        val left = 2 * w + (w - side) / 2
        canvas.drawBitmap(vector, null, android.graphics.RectF(left, top, left + side, top + side), paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = d
        paint.color = 0x88FFFFFF.toInt()
        canvas.drawCircle(left + side / 2, top + side / 2, side / 2 - d, paint)
        canvas.drawLine(left, top + side / 2, left + side, top + side / 2, paint)
        canvas.drawLine(left + side / 2, top, left + side / 2, top + side, paint)
        paint.style = Paint.Style.FILL
        paint.color = 0xFFE5B94E.toInt()
        paint.textSize = 10 * d
        canvas.drawText("Histogram", 4 * d, 11 * d, paint)
        canvas.drawText("Waveform", w + 4 * d, 11 * d, paint)
        canvas.drawText("Vectorscope", 2 * w + 4 * d, 11 * d, paint)
    }
}
