package com.clipverse.app.studio

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader

/** Draws the demo footage in code, so the app needs no media files. */
object Art {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    fun draw(canvas: Canvas, r: RectF, asset: Asset, time: Float) = draw(canvas, r, asset.scene, time)

    fun draw(canvas: Canvas, r: RectF, kind: Int, time: Float) {
        synchronized(this) {
            canvas.save()
            canvas.clipRect(r)
            canvas.translate(r.left, r.top)
            scene(canvas, r.width(), r.height(), kind, time)
            canvas.restore()
        }
    }

    private fun fill(color: Int) {
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = color
    }

    private fun sky(c: Canvas, w: Float, h: Float, top: Long, bottom: Long) {
        fill(-1)
        paint.shader = LinearGradient(0f, 0f, 0f, h, top.toInt(), bottom.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, paint)
        paint.shader = null
    }

    private fun triangle(c: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) {
        path.reset()
        path.moveTo(x1, y1)
        path.lineTo(x2, y2)
        path.lineTo(x3, y3)
        path.close()
        c.drawPath(path, paint)
    }

    private fun scene(c: Canvas, w: Float, h: Float, kind: Int, t: Float) {
        // a negative number is an opaque colour: the colour matte clip
        if (kind < 0) {
            fill(kind)
            c.drawRect(0f, 0f, w, h, paint)
            return
        }
        when (kind) {
            ADJUSTMENT -> {
                // bin picture of the adjustment clip (on the timeline it shows what is under it)
                sky(c, w, h, 0xFF4A1C6E, 0xFF8E44AD)
                fill(0x40FFFFFF)
                var x = -h
                while (x < w) {
                    triangle(c, x, h, x + h * 0.12f, h, x + h * 0.12f + h, 0f)
                    x += h * 0.35f
                }
                fill(-1)
                paint.textSize = h * 0.2f
                paint.textAlign = Paint.Align.CENTER
                c.drawText("ADJUST", w / 2, h * 0.58f, paint)
                paint.textAlign = Paint.Align.LEFT
            }
            NESTED -> {
                // bin picture of a nested sequence (on the timeline it shows that sequence's own picture)
                sky(c, w, h, 0xFF0E3B4A, 0xFF1F7A8C)
                fill(0x55FFFFFF)
                for (i in 0 until 3) c.drawRect(w * 0.14f, h * (0.2f + i * 0.2f), w * (0.86f - i * 0.12f), h * (0.32f + i * 0.2f), paint)
                fill(-1)
                paint.textSize = h * 0.18f
                paint.textAlign = Paint.Align.CENTER
                c.drawText("SEQUENCE", w / 2, h * 0.92f, paint)
                paint.textAlign = Paint.Align.LEFT
            }
            0 -> {
                sky(c, w, h, 0xFF3B1E5E, 0xFFFF9A4D)
                fill(0xFFFFE08A.toInt())
                c.drawCircle(w * 0.5f, h * (0.45f + 0.03f * t), h * 0.16f, paint)
                fill(0xFF241533.toInt())
                c.drawRect(0f, h * 0.72f, w, h, paint)
            }
            1 -> {
                sky(c, w, h, 0xFF4C8FD6, 0xFFCFE8FF)
                val d = (t * 0.012f) * w
                fill(0xFF5B6E8C.toInt())
                triangle(c, -w * 0.1f - d, h, w * 0.3f - d, h * 0.3f, w * 0.7f - d, h)
                fill(0xFF3F516E.toInt())
                triangle(c, w * 0.3f - d, h, w * 0.75f - d, h * 0.2f, w * 1.2f - d, h)
                fill(0xFF2E6B47.toInt())
                c.drawRect(0f, h * 0.82f, w, h, paint)
            }
            2 -> {
                sky(c, w, h, 0xFF050818, 0xFF2A2F66)
                for (i in 0 until 8) {
                    val x = w * i / 8f
                    val top = h * (0.3f + ((i * 37) % 40) / 100f)
                    fill(0xFF11142A.toInt())
                    c.drawRect(x + 2, top, x + w / 8f - 2, h, paint)
                    fill(0xFFFFD867.toInt())
                    var y = top + h * 0.05f
                    var row = 0
                    while (y < h * 0.95f) {
                        if ((i + row + (t * 2).toInt()) % 3 != 0) {
                            c.drawRect(x + w * 0.03f, y, x + w * 0.05f, y + h * 0.03f, paint)
                            c.drawRect(x + w * 0.07f, y, x + w * 0.09f, y + h * 0.03f, paint)
                        }
                        y += h * 0.09f
                        row++
                    }
                }
            }
            3 -> {
                sky(c, w, h, 0xFF67C7F0, 0xFFE8F8FF)
                fill(0xFF1784B8.toInt())
                c.drawRect(0f, h * 0.5f, w, h * 0.75f, paint)
                fill(0xFFF0D9A0.toInt())
                c.drawRect(0f, h * 0.72f, w, h, paint)
                val x = (w * (0.15f + t * 0.08f)) % w
                fill(0xFF33261F.toInt())
                c.drawCircle(x, h * 0.66f, h * 0.045f, paint)
                c.drawRect(x - h * 0.025f, h * 0.7f, x + h * 0.025f, h * 0.86f, paint)
            }
            4 -> {
                sky(c, w, h, 0xFF9CC7B0, 0xFFDDEFD8)
                fill(0xFF1F5A38.toInt())
                for (i in 0 until 10) {
                    val x = w * ((i * 0.13f + t * 0.02f) % 1.2f) - w * 0.1f
                    triangle(c, x - w * 0.09f, h * 0.75f, x, h * (0.18f + (i % 3) * 0.1f), x + w * 0.09f, h * 0.75f)
                }
                fill(0xFF6B5540.toInt())
                c.drawRect(0f, h * 0.72f, w, h, paint)
                fill(0xFF8A7358.toInt())
                triangle(c, w * 0.15f, h, w * 0.5f, h * 0.72f, w * 0.85f, h)
            }
            5 -> {
                sky(c, w, h, 0xFF1E3D2A, 0xFF4F7D4A)
                fill(0xFFF06B9A.toInt())
                for (i in 0 until 6) {
                    val a = i * Math.PI / 3 + t * 0.2
                    c.drawCircle(w * 0.5f + (Math.cos(a) * h * 0.2).toFloat(), h * 0.5f + (Math.sin(a) * h * 0.2).toFloat(), h * 0.14f, paint)
                }
                fill(0xFFFFD447.toInt())
                c.drawCircle(w * 0.5f, h * 0.5f, h * 0.13f, paint)
            }
            6 -> {
                sky(c, w, h, 0xFF15151A, 0xFF3A2E12)
                fill(0xFFE5B94E.toInt())
                c.drawCircle(w * 0.5f, h * 0.5f, h * 0.3f, paint)
                fill(0xFF15151A.toInt())
                triangle(c, w * 0.5f - h * 0.1f, h * 0.35f, w * 0.5f + h * 0.17f, h * 0.5f, w * 0.5f - h * 0.1f, h * 0.65f)
            }
            11 -> {
                val bars = longArrayOf(0xFFC0C0C0, 0xFFC0C000, 0xFF00C0C0, 0xFF00C000, 0xFFC000C0, 0xFFC00000, 0xFF0000C0)
                for (i in bars.indices) {
                    fill(bars[i].toInt())
                    c.drawRect(w * i / 7f, 0f, w * (i + 1) / 7f + 1f, h * 0.75f, paint)
                }
                for (i in 0 until 12) {
                    val v = i * 255 / 11
                    fill(0xFF000000.toInt() or (v shl 16) or (v shl 8) or v)
                    c.drawRect(w * i / 12f, h * 0.75f, w * (i + 1) / 12f + 1f, h, paint)
                }
            }
            10 -> {
                fill(0xFF00C000.toInt())
                c.drawRect(0f, 0f, w, h, paint)
                val x = w * 0.5f + (Math.sin(t * 1.3).toFloat()) * w * 0.12f
                fill(0xFF2B4A9B.toInt())
                c.drawRect(x - h * 0.14f, h * 0.48f, x + h * 0.14f, h, paint)
                fill(0xFFE8B48C.toInt())
                c.drawCircle(x, h * 0.34f, h * 0.13f, paint)
                fill(0xFF3A2418.toInt())
                c.drawRect(x - h * 0.13f, h * 0.2f, x + h * 0.13f, h * 0.28f, paint)
                fill(0xFFE8B48C.toInt())
                val wave = (Math.sin(t * 6.0).toFloat()) * h * 0.05f
                c.drawCircle(x + h * 0.25f + wave, h * 0.42f, h * 0.05f, paint)
            }
            else -> {
                sky(c, w, h, 0xFF10261C, 0xFF1C3A2C)
                fill(0xFF5FE09A.toInt())
                var x = 4f
                var i = 0
                while (x < w - 4) {
                    val a = Math.abs(Math.sin(i * 0.7 + t * 6) * Math.sin(i * 0.23 + kind)).toFloat()
                    val half = h * (0.03f + a * 0.35f)
                    c.drawRect(x, h / 2 - half, x + w / 90f, h / 2 + half, paint)
                    x += w / 60f
                    i++
                }
            }
        }
    }
}
