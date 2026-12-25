package com.clipverse.app.feature.play

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import com.clipverse.app.feature.glam.FilterArt
import com.clipverse.app.feature.wish.heartPath
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Small things that fly around when something is caught or hits somebody. */
enum class Bits { PETALS, HEARTS, STARS, CONFETTI, DROPS }

/**
 * A thing that can be thrown. Its pictures (own 3D models) are in assets/play: a sheet of 32 views for the turn in the air and one large view for the hand.
 * [size] = how large its picture is compared with the hand; [gx], [gy] = where the hand holds it (0..1 in its picture); [reach] = how far that place lies
 * from the middle of the palm towards the fingers; [follow] = how much it turns with the hand (a cup stays upright); [spin] = turns per second.
 */
enum class Thing(
    val id: String, val label: String, val emoji: String, val said: String, val size: Float, val gx: Float, val gy: Float, val reach: Float, val follow: Float, val spin: Float,
    val cover: Int, val bits: Bits, val smack: String, val bonk: String
) {
    SLIPPER("slipper", "Flying slipper", "🥿", "a flying slipper", 3.0f, .60f, .74f, .10f, 1f, 1.9f, 0xFF2C5FDB.toInt(), Bits.STARS, "slap", "slap2"),
    ROSE("rose", "Rose", "🌹", "a rose", 3.7f, .455f, .70f, .05f, 1f, 1.1f, 0xFF8E0B1C.toInt(), Bits.PETALS, "soft", "soft"),
    HEART("heart", "Heart", "❤️", "a heart", 1.9f, .5f, .62f, .25f, .6f, 1.3f, 0xFFD40C2C.toInt(), Bits.HEARTS, "pop", "pop"),
    FOOTBALL("football", "Football", "⚽", "a football", 2.1f, .5f, .60f, .30f, .4f, 1.6f, 0xFFE9EAEC.toInt(), Bits.STARS, "ball", "ball2"),
    CRICKET("cricket", "Cricket ball", "🏏", "a cricket ball", 1.12f, .5f, .52f, .20f, .4f, 2.2f, 0xFF8A1218.toInt(), Bits.STARS, "ball", "ball2"),
    CHAI("chai", "Cup of chai", "☕", "a cup of chai", 2.0f, .48f, .80f, .35f, .12f, .9f, 0xFFF1ECE4.toInt(), Bits.DROPS, "clink", "clink"),
    GIFT("gift", "Gift", "🎁", "a gift", 2.3f, .48f, .78f, .30f, .35f, 1.2f, 0xFF6A2BD8.toInt(), Bits.CONFETTI, "soft", "ball2"),
    EIDI("eidi", "Eidi", "💵", "an Eidi envelope", 2.7f, .48f, .78f, .12f, .9f, 1.5f, 0xFF12664A.toInt(), Bits.CONFETTI, "paper", "paper");

    companion object {
        fun of(id: String?) = entries.firstOrNull { it.id == id } ?: SLIPPER
        const val COLS = 8; const val ROWS = 4
    }
}

object ThingArt {
    private fun open(ctx: Context, name: String): Bitmap = ctx.assets.open("play/$name").use { s -> BitmapFactory.decodeStream(s, null, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888; inScaled = false }) } ?: throw IllegalStateException("picture $name")
    /** 32 views, 8 x 4 */
    fun turn(ctx: Context, t: Thing): Bitmap = open(ctx, "${t.id}_turn.webp")
    fun big(ctx: Context, t: Thing): Bitmap = open(ctx, "${t.id}.webp")
    private val small = java.util.concurrent.ConcurrentHashMap<Thing, Bitmap>()
    /** for buttons and lists */
    fun icon(ctx: Context, t: Thing): Bitmap = small.getOrPut(t) { val b = big(ctx, t); Bitmap.createScaledBitmap(b, 256, 256, true) }

    /** four small pictures next to each other */
    fun bits(ctx: Context, k: Bits): Bitmap {
        val n = 128; val o = Bitmap.createBitmap(n * 4, n, Bitmap.Config.ARGB_8888); val c = Canvas(o); val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        fun stored(i: Int, id: String) { val b = FilterArt.bitmap(ctx, id); val s = minOf(118f / b.width, 118f / b.height); c.save(); c.translate(i * n + n / 2f, n / 2f); c.scale(s, s); c.drawBitmap(b, -b.width / 2f, -b.height / 2f, p); c.restore() }
        when (k) {
            Bits.PETALS -> listOf("fl_petalred", "fl_petalred2", "fl_petalred", "fl_petalred2").forEachIndexed { i, s -> stored(i, s) }
            Bits.HEARTS -> listOf(0xFFE8143C, 0xFFFF5C86, 0xFFFFA3BC, 0xFFE8143C).forEachIndexed { i, col -> val h = heartPath(i * n + 64f, 62f, 46f); p.color = col.toInt(); c.drawPath(h, p); p.color = 0x66FFFFFF; c.drawCircle(i * n + 46f, 46f, 9f, p) }
            Bits.STARS -> for (i in 0 until 4) {
                val path = Path(); for (j in 0 until 10) { val r = if (j % 2 == 0) 54f else 23f; val a = -PI / 2 + j * PI / 5; val x = i * n + 64f + r * cos(a).toFloat(); val y = 64f + r * sin(a).toFloat(); if (j == 0) path.moveTo(x, y) else path.lineTo(x, y) }; path.close()
                p.style = Paint.Style.FILL; p.color = intArrayOf(0xFFFFD23C.toInt(), 0xFFFFE98A.toInt(), 0xFFFFB31E.toInt(), 0xFFFFF4C0.toInt())[i]; c.drawPath(path, p); p.style = Paint.Style.STROKE; p.strokeWidth = 5f; p.strokeJoin = Paint.Join.ROUND; p.color = 0xFFB86A00.toInt(); c.drawPath(path, p); p.style = Paint.Style.FILL
            }
            Bits.CONFETTI -> listOf(0xFFFFC93C, 0xFFFF4D8D, 0xFF35C8F0, 0xFF7ADB5C).forEachIndexed { i, col -> p.color = col.toInt(); c.drawRoundRect(i * n + 34f, 18f, i * n + 94f, 110f, 9f, 9f, p); p.color = 0x44FFFFFF; c.drawRect(i * n + 34f, 18f, i * n + 60f, 110f, p) }
            Bits.DROPS -> for (i in 0 until 4) { val s = 1f - i * .16f; p.color = 0xE6A8622E.toInt(); val x = i * n + 64f; val path = Path(); path.moveTo(x, 64f - 50f * s); path.cubicTo(x + 40f * s, 64f, x + 34f * s, 64f + 46f * s, x, 64f + 46f * s); path.cubicTo(x - 34f * s, 64f + 46f * s, x - 40f * s, 64f, x, 64f - 50f * s); c.drawPath(path, p); p.color = Color.argb(120, 255, 235, 210); c.drawCircle(x - 11f * s, 64f + 14f * s, 8f * s, p) }
        }
        return o
    }
}
