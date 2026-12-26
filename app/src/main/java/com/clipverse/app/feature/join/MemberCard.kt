package com.clipverse.app.feature.join

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import com.clipverse.app.R
import com.clipverse.app.core.di.ServiceLocator
import kotlinx.coroutines.CancellationException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** Which member somebody is, counted by the day of joining: 1 = the first one. */
class Member(val number: Long, val joined: Long) { val founding get() = number in 1..Members.FIRST }

object Members {
    /** so many people get the founding member card */
    const val FIRST = 1000L
    private val known = ConcurrentHashMap<String, Member>()

    suspend fun of(uid: String, mine: Boolean = false): Member? {
        known[uid]?.let { return it }
        return try { ServiceLocator.profiles.member(uid, mine)?.let { (n, at) -> Member(n, at) }?.also { known[uid] = it } } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
    }
}

/** Draws the member card (1200 x 756) and the picture for sharing it. The background was made for ClipVerse. */
object MemberCard {
    const val W = 1200; const val H = 756
    private val faces = ConcurrentHashMap<String, Typeface>()
    private fun font(ctx: Context, n: String) = faces.getOrPut(n) { Typeface.createFromAsset(ctx.assets, "wish/fonts/wish_$n.ttf") }
    private fun gold(top: Float, bottom: Float) = LinearGradient(0f, top, 0f, bottom, intArrayOf(0xFFFFF6D2.toInt(), 0xFFF7CF78.toInt(), 0xFFB9792B.toInt(), 0xFFFCE6A8.toInt()), floatArrayOf(0f, .42f, .66f, 1f), Shader.TileMode.CLAMP)
    private fun paint(f: Typeface, size: Float, color: Int = -1) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { typeface = f; textSize = size; this.color = color }

    /** the text gets smaller until it fits, then it is cut */
    private fun Canvas.fit(t: String, x: Float, y: Float, p: Paint, most: Float, least: Float) {
        while (p.measureText(t) > most && p.textSize > least) p.textSize -= 2f
        var s = t; if (p.measureText(s) > most) { while (s.length > 1 && p.measureText("$s…") > most) s = s.dropLast(1); s = "$s…" }
        drawText(s, x, y, p)
    }

    /** [m] = null: the card as an example for guests */
    fun draw(ctx: Context, name: String, m: Member?, photo: Bitmap? = null): Bitmap {
        val o = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888); val c = Canvas(o)
        ctx.assets.open("join/member_card.webp").use { BitmapFactory.decodeStream(it) }?.let { c.drawBitmap(it, null, Rect(0, 0, W, H), Paint(Paint.FILTER_BITMAP_FLAG)); it.recycle() }
        val soft = 0x66000000
        // the logo
        (ctx.resources.getDrawable(R.drawable.cv_logo, null) as? BitmapDrawable)?.bitmap?.let { b -> round(c, b, RectF(64f, 56f, 136f, 128f), 20f) }
        c.drawText("ClipVerse", 156f, 108f, paint(font(ctx, "bold"), 46f))
        val founding = m == null || m.founding
        c.drawText(if (founding) "FOUNDING MEMBER" else "MEMBER", 64f, 232f, paint(font(ctx, "royal"), 50f).apply { letterSpacing = .09f; shader = gold(192f, 236f); setShadowLayer(8f, 0f, 3f, soft) })
        // the number
        val n = m?.number?.let { String.format(Locale.US, "%,d", it) } ?: "?"; val big = paint(font(ctx, "royal"), 210f).apply { shader = gold(275f, 440f); setShadowLayer(14f, 0f, 6f, soft) }; val small = paint(font(ctx, "royal"), 84f).apply { shader = gold(275f, 440f); setShadowLayer(10f, 0f, 4f, soft) }
        val w = small.measureText("No."); c.drawText("No.", 64f, 440f, small); while (big.measureText(n) > 470f) big.textSize -= 6f; c.drawText(n, 64f + w + 22f, 440f, big)
        c.fit(name.ifBlank { "ClipVerse member" }, 64f, 566f, paint(font(ctx, "bold"), 60f).apply { setShadowLayer(8f, 0f, 3f, soft) }, 640f, 38f)
        val since = m?.joined?.takeIf { it > 0 }?.let { "Member since " + SimpleDateFormat("MMMM yyyy", Locale.US).format(Date(it)) } ?: "clipverse.click"
        c.drawText(since, 64f, 640f, paint(font(ctx, "text"), 32f, 0xFFD9CBF3.toInt()))
        // the photo in the middle of the pattern
        val x = 960f; val y = 400f; val r = 132f
        c.drawCircle(x, y, r + 22f, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = RadialGradient(x, y, r + 22f, intArrayOf(0x99000000.toInt(), 0x99000000.toInt(), 0), floatArrayOf(0f, .86f, 1f), Shader.TileMode.CLAMP) })
        if (photo != null) round(c, photo, RectF(x - r, y - r, x + r, y + r), r)
        else {
            c.drawCircle(x, y, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = LinearGradient(x - r, y - r, x + r, y + r, 0xFFD13FC8.toInt(), 0xFF6A24D8.toInt(), Shader.TileMode.CLAMP) })
            val l = if (m == null) "?" else name.trim().take(1).uppercase().ifBlank { "C" }; val p = paint(font(ctx, "bold"), 130f).apply { textAlign = Paint.Align.CENTER }; c.drawText(l, x, y - (p.ascent() + p.descent()) / 2, p)
        }
        c.drawCircle(x, y, r + 4f, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 9f; shader = LinearGradient(x - r, y - r, x + r, y + r, intArrayOf(0xFFFFF3C4.toInt(), 0xFFE0A94A.toInt(), 0xFFFFEDB5.toInt(), 0xFFB87A2A.toInt()), null, Shader.TileMode.CLAMP) })
        return o
    }

    private fun round(c: Canvas, b: Bitmap, to: RectF, r: Float) {
        val k = maxOf(to.width() / b.width, to.height() / b.height); val m = Matrix().apply { setScale(k, k); postTranslate(to.centerX() - b.width * k / 2, to.centerY() - b.height * k / 2) }
        c.drawRoundRect(to, r, r, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { shader = BitmapShader(if (b.config == Bitmap.Config.HARDWARE) b.copy(Bitmap.Config.ARGB_8888, false) else b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(m) } })
    }

    /** the picture for WhatsApp, Instagram and the like (1080 x 1350) */
    fun poster(ctx: Context, card: Bitmap, m: Member): Bitmap {
        val w = 1080; val h = 1350; val o = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(o)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { shader = LinearGradient(0f, 0f, 0f, h.toFloat(), intArrayOf(0xFF3A137A.toInt(), 0xFF170829.toInt(), 0xFF0B0614.toInt()), null, Shader.TileMode.CLAMP) })
        c.drawCircle(540f, 520f, 700f, Paint().apply { shader = RadialGradient(540f, 520f, 700f, 0x55B44BFF, 0, Shader.TileMode.CLAMP) })
        val mid = { f: String, s: Float, col: Int -> paint(font(ctx, f), s, col).apply { textAlign = Paint.Align.CENTER } }
        c.drawText(if (m.founding) "I am one of the first" else "I am on ClipVerse", 540f, 170f, mid("bold", 72f, -1))
        c.save(); c.rotate(-5f, 540f, 560f); val cw = 940f; val ch = cw * H / W; val to = RectF(540f - cw / 2, 560f - ch / 2, 540f + cw / 2, 560f + ch / 2)
        c.drawRoundRect(RectF(to.left + 14, to.top + 40, to.right - 14, to.bottom + 34), 60f, 60f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66000000; maskFilter = android.graphics.BlurMaskFilter(40f, android.graphics.BlurMaskFilter.Blur.NORMAL) }); c.drawBitmap(card, null, to, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)); c.restore()
        c.drawText(if (m.founding) "FOUNDING MEMBER" else "MEMBER", 540f, 1000f, mid("royal", 62f, -1).apply { letterSpacing = .08f; shader = gold(954f, 1004f) })
        c.drawText("No. " + String.format(Locale.US, "%,d", m.number), 540f, 1120f, mid("royal", 110f, -1).apply { shader = gold(1036f, 1122f) })
        c.drawText("ClipVerse", 540f, 1224f, mid("bold", 54f, -1)); c.drawText("Short videos. Free on Google Play.", 540f, 1284f, mid("text", 36f, 0xFFD9CBF3.toInt()))
        return o
    }
}
