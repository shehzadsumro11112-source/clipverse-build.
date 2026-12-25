package com.clipverse.app.feature.play

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface

/** A point of warm light that flickers: place in the 720 x 1280 picture, size, and the layer it belongs to (its distance). */
class Glow(val x: Float, val y: Float, val r: Float, val d: Float, val strong: Float = 1f)
private fun lamp(x: Float, y: Float, z: Float, r: Float, strong: Float) = RoofPlan.spot(x, y, z).let { Glow(it[0], it[1], r, RoofPlan.WALL, strong) }
private fun flame(x: Float, y: Float, z: Float = .785f, r: Float = 30f) = RoofPlan.spot(x, y, z).let { Glow(it[0], it[1], r, RoofPlan.TABLE, .95f) }

/** The rooms. The pictures are own 3D models: assets/play/room_<id>_wall|sofa|table.webp; the lights stand where they stand in the models. */
enum class Room(
    val id: String, val label: String, val emoji: String, val title: String, val greeting: String, val font: String, val ink: IntArray, /** middle of the title and its widest width */ val tx: Float, val ty: Float, val tw: Float,
    /** the light of the room on people */ val warm: FloatArray, val tune: String, val glows: List<Glow>
) {
    EID("eid", "Eid table", "🌙", "Eid Mubarak", "Eid Mubarak!", "wish_script", intArrayOf(0xFFFFF3C4.toInt(), 0xFFF2C14E.toInt(), 0xFFB9791F.toInt()), 360f, 326f, 310f, floatArrayOf(1.05f, .985f, .90f), "daff",
        listOf(lamp(-.84f, 1.12f, 2.26f, 86f, .5f), lamp(.86f, 1.05f, 2.31f, 80f, .5f), lamp(-.60f, 1.35f, 2.63f, 58f, .45f), lamp(.62f, 1.38f, 2.67f, 60f, .45f), flame(-.02f, -1.20f), flame(-.42f, -1.19f), flame(.43f, -1.21f), flame(.62f, -.545f), flame(-.56f, -.53f), flame(0f, -.50f))),
    LIVING("living", "Family evening", "🫖", "Family Time", "We miss you!", "wish_script", intArrayOf(0xFFFFF6D8.toInt(), 0xFFFFD27A.toInt(), 0xFFC98A2B.toInt()), 360f, 300f, 330f, floatArrayOf(1.06f, .98f, .88f), "warm",
        listOf(lamp(-1.18f, 1.02f, 2.52f, 120f, .4f), lamp(1.18f, 1.02f, 2.52f, 120f, .4f), flame(.02f, -1.20f), flame(-.50f, -1.21f), flame(.56f, -1.20f), flame(.86f, -.70f), flame(-.90f, -.72f))),
    BIRTHDAY("birthday", "Birthday", "🎂", "Happy Birthday", "Happy birthday!", "wish_script", intArrayOf(0xFFF2738C.toInt(), 0xFFD0265F.toInt(), 0xFF8E1045.toInt()), 360f, 318f, 330f, floatArrayOf(1.03f, 1f, .96f), "party",
        listOf(flame(-.02f, -1.20f), flame(-.62f, -1.20f), flame(.66f, -1.21f), flame(0f, -.82f, 1.112f, 46f), flame(.045f, -.80f, 1.112f, 26f), flame(-.045f, -.84f, 1.112f, 26f)));

    companion object { fun of(id: String?) = entries.firstOrNull { it.id == id } ?: entries.first() }
}

object RoofArt {
    fun layer(ctx: Context, r: Room, name: String, half: Boolean = false): Bitmap = ctx.assets.open("play/room_${r.id}_$name.webp").use { s -> BitmapFactory.decodeStream(s, null, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888; inScaled = false; if (half) inSampleSize = 2 }) } ?: throw IllegalStateException("room ${r.id} $name")
    private val fonts = java.util.concurrent.ConcurrentHashMap<String, Typeface>()
    fun font(ctx: Context, name: String): Typeface = fonts.getOrPut(name) { runCatching { Typeface.createFromAsset(ctx.assets, "wish/fonts/$name.ttf") }.getOrDefault(Typeface.DEFAULT_BOLD) }

    /** The words on the wall, in gold letters with a shadow; two lines when it is long. The picture is twice as large as it is seen. */
    fun title(ctx: Context, r: Room, text: String): Bitmap {
        val t = text.trim().ifBlank { r.title }.take(40); val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { typeface = font(ctx, r.font); textAlign = Paint.Align.CENTER; textSize = 160f }; val wide = r.tw * 2
        val words = t.split(' ').filter { it.isNotEmpty() }
        // one line if it gets large enough, else the split that makes both lines most alike
        var lines = listOf(t); if (words.size > 1) { val one = wide / p.measureText(t); val two = (1 until words.size).map { k -> listOf(words.take(k).joinToString(" "), words.drop(k).joinToString(" ")) }.minByOrNull { l -> l.maxOf { p.measureText(it) } }!!; if (one < .92f && wide / two.maxOf { p.measureText(it) } > one * 1.25f) lines = two }
        p.textSize = (160f * wide / lines.maxOf { p.measureText(it) }).coerceAtMost(190f); val m = p.fontMetrics; val step = (m.descent - m.ascent) * (if (lines.size > 1) .82f else 1f); val h = (step * lines.size + p.textSize * .5f).toInt(); val b = Bitmap.createBitmap((wide * 1.16f).toInt(), h, Bitmap.Config.ARGB_8888); val c = Canvas(b); val x = b.width / 2f; var y = p.textSize * .25f - m.ascent * .92f
        for (l in lines) {
            p.shader = null; p.color = 0xB0000000.toInt(); p.maskFilter = BlurMaskFilter(p.textSize * .055f, BlurMaskFilter.Blur.NORMAL); c.drawText(l, x + p.textSize * .03f, y + p.textSize * .055f, p); p.maskFilter = null
            // thickness of the letters, then their gold face
            p.color = r.ink[2]; for (k in 4 downTo 1) c.drawText(l, x + k * .6f, y + k * .9f, p)
            p.shader = LinearGradient(0f, y - p.textSize * .75f, 0f, y + p.textSize * .2f, r.ink, floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP); c.drawText(l, x, y, p); y += step
        }
        return b
    }
}
