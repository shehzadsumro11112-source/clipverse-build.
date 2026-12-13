package com.clipverse.app.studio

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View

/** Left and right output level, green to red, on a decibel scale. */
class MeterView(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    private val paint = Paint()
    private val shown = floatArrayOf(0f, 0f)

    fun set(left: Float, right: Float) {
        val values = floatArrayOf(left, right)
        for (i in 0..1) {
            // -48 dB .. 0 dB
            val db = if (values[i] <= 0f) -48.0 else 20 * Math.log10(values[i].toDouble())
            val target = Math.max(0.0, Math.min(1.0, (db + 48) / 48)).toFloat()
            shown[i] = if (values[i] <= 0f) 0f else Math.max(target, shown[i] - 0.06f)
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val h = height / 2f
        for (i in 0..1) {
            paint.color = 0xFF1B1B1D.toInt()
            canvas.drawRect(0f, i * h + 1, width.toFloat(), (i + 1) * h - 1, paint)
            val end = width * shown[i]
            val zones = floatArrayOf(0f, 0.75f, 0.92f, 1f)
            val colors = intArrayOf(0xFF4FD67A.toInt(), 0xFFE5B94E.toInt(), 0xFFFF4B4B.toInt())
            for (z in 0..2) {
                val from = width * zones[z]
                if (end <= from) break
                paint.color = colors[z]
                canvas.drawRect(from, i * h + 1, Math.min(end, width * zones[z + 1]), (i + 1) * h - 1, paint)
            }
        }
    }
}
