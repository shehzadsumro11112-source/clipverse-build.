package com.clipverse.app.feature.style

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.clipverse.app.feature.glam.Glam
import com.clipverse.app.feature.glam.GlamArt
import com.clipverse.app.feature.wish.hex
import com.clipverse.app.feature.wish.leaf
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Drawn example pictures: they stand in the designs until the user has chosen photos. Nothing here is a photo of a real person. */
object StyleSamples {
    private val made = HashMap<StyleKind, List<StylePhoto>>()
    @Synchronized fun of(k: StyleKind): List<StylePhoto> = made.getOrPut(k) {
        when (k) {
            StyleKind.MEHNDI -> (0..3).map { hand(it) to "" }
            StyleKind.OUTFIT -> (0..3).map { dress(it) to listOf("Eid look", "Wedding guest", "Everyday", "Party")[it] }
            StyleKind.GLOW -> listOf(face("none") to "", face("bridal") to "Bridal look")
            StyleKind.RECIPE -> listOf(food(0) to "Fry the onions until golden", food(1) to "Add spices and chicken", food(2) to "Layer with rice and steam for 20 minutes")
        }.mapIndexed { i, (b, t) -> StylePhoto(-1L - i, b, t) }
    }
    val ingredients = listOf("Rice, 2 cups", "Chicken, 500 g", "Onions, 3", "Yogurt, 1 cup", "Biryani spices")

    private fun page(w: Int = 600, h: Int = 800, draw: (Canvas) -> Unit) = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { draw(Canvas(it)) }
    private fun down(c: Canvas, vararg col: Int) = c.drawRect(0f, 0f, 600f, 800f, Paint().apply { shader = LinearGradient(0f, 0f, 0f, 800f, col, null, Shader.TileMode.CLAMP) })

    private fun face(look: String): Bitmap { val f = GlamArt.lookThumb(Glam.look(look), 800); return page { c -> c.drawBitmap(f, null, RectF(-100f, 0f, 700f, 800f), Paint(Paint.FILTER_BITMAP_FLAG)); f.recycle() } }

    /** an open hand with henna */
    private fun hand(i: Int) = page { c ->
        val back = listOf(longArrayOf(0xFFF7E3CF, 0xFFE9C6A4), longArrayOf(0xFFF6D3DA, 0xFFE7A6B5), longArrayOf(0xFFDDE9D8, 0xFFA9C7A2), longArrayOf(0xFFE4DAF2, 0xFFBDA6DE))[i]; down(c, hex(back[0]), hex(back[1]))
        val skin = hex(listOf(0xFFE8B48E, 0xFFC98A62, 0xFFF0C8A4, 0xFFA96C48)[i]); val shade = hex(listOf(0xFFCB8F68, 0xFFA66A44, 0xFFD8A27C, 0xFF834E30)[i]); val henna = hex(listOf(0xFF7A2E12, 0xFF4E1A0A, 0xFF8A3A16, 0xFF3A1206)[i])
        c.save(); if (i % 2 == 1) c.scale(-1f, 1f, 300f, 400f); c.rotate(-4f + 2f * i, 300f, 500f)
        val hand = Path(); fun finger(x: Float, y: Float, w: Float, l: Float, r: Float) { val f = Path().apply { addRoundRect(RectF(x - w / 2, y - l, x + w / 2, y + 60f), w / 2, w / 2, Path.Direction.CW) }; f.transform(android.graphics.Matrix().apply { setRotate(r, x, y) }); hand.op(f, Path.Op.UNION) }
        hand.addRoundRect(RectF(178f, 380f, 424f, 660f), 86f, 86f, Path.Direction.CW); hand.op(Path().apply { moveTo(206f, 600f); lineTo(396f, 600f); lineTo(384f, 840f); lineTo(218f, 840f); close() }, Path.Op.UNION)
        finger(214f, 430f, 58f, 214f, -9f); finger(272f, 404f, 60f, 270f, -3f); finger(334f, 406f, 60f, 256f, 3f); finger(392f, 436f, 54f, 196f, 10f); finger(196f, 560f, 66f, 196f, -48f)
        c.drawPath(hand, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = RadialGradient(280f, 420f, 460f, skin, shade, Shader.TileMode.CLAMP); setShadowLayer(18f, 0f, 10f, hex(0x55000000)) })
        c.save(); c.clipPath(hand); val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = henna; style = Paint.Style.STROKE; strokeWidth = 5f; strokeCap = Paint.Cap.ROUND }; val f = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = henna }
        // flower in the palm
        val x = 302f; val y = 520f; val petals = 8 + 2 * i; c.drawCircle(x, y, 14f, f); for (r in floatArrayOf(26f, 66f)) c.drawCircle(x, y, r, p)
        for (k in 0 until petals) { val a = 2 * PI * k / petals; val px = x + cos(a).toFloat() * 46f; val py = y + sin(a).toFloat() * 46f; c.drawCircle(px, py, 13f, p); val qx = x + cos(a + PI / petals).toFloat() * 82f; val qy = y + sin(a + PI / petals).toFloat() * 82f; c.drawCircle(qx, qy, 6.5f, f) }
        // finger tips and bands
        fun tip(cx: Float, cy: Float, w: Float, l: Float, r: Float) { c.save(); c.rotate(r, cx, cy); c.drawRoundRect(RectF(cx - w / 2, cy - l - 4f, cx + w / 2, cy - l + 58f), w / 2, w / 2, f); for (k in 0..2) c.drawLine(cx - w / 2, cy - l + 78f + k * (if (k == 2) 22f else 13f), cx + w / 2, cy - l + 78f + k * (if (k == 2) 22f else 13f), p); for (k in 0..3) c.drawCircle(cx, cy - l + 138f + k * 22f, 5.6f - k * .8f, f); c.restore() }
        tip(214f, 430f, 58f, 214f, -9f); tip(272f, 404f, 60f, 270f, -3f); tip(334f, 406f, 60f, 256f, 3f); tip(392f, 436f, 54f, 196f, 10f); tip(196f, 560f, 66f, 196f, -48f)
        // bracelet
        for (k in 0..4) c.drawLine(190f, 672f + k * 24f, 412f, 672f + k * 24f, p); for (k in 0..11) { c.drawCircle(206f + k * 18f, 684f, 5f, f); c.drawArc(RectF(198f + k * 18f, 722f, 216f + k * 18f, 742f), 180f, 180f, false, p) }
        c.restore(); c.restore()
    }

    /** a long dress */
    private fun dress(i: Int) = page { c ->
        val back = listOf(longArrayOf(0xFFEFF7F2, 0xFFC3E0D2), longArrayOf(0xFFFFF0E2, 0xFFF3C79C), longArrayOf(0xFFF0EEFB, 0xFFC9C2EE), longArrayOf(0xFFFDE8EF, 0xFFF1AFC6))[i]; down(c, hex(back[0]), hex(back[1]))
        c.drawOval(RectF(120f, 724f, 480f, 780f), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = hex(0x33000000) })
        val a = hex(listOf(0xFF1E8A66, 0xFFB5162E, 0xFF5A4FCF, 0xFFE0407A)[i]); val b = hex(listOf(0xFF0B4A36, 0xFF66081A, 0xFF2E2684, 0xFF8E1746)[i]); val gold = hex(0xFFF1CD74); val pt = Paint(Paint.ANTI_ALIAS_FLAG); val ln = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = gold; style = Paint.Style.STROKE; strokeWidth = 6f; strokeCap = Paint.Cap.ROUND }
        // hanger
        c.drawPath(Path().apply { moveTo(300f, 92f); cubicTo(300f, 60f, 340f, 60f, 332f, 34f); moveTo(300f, 92f); lineTo(190f, 160f); moveTo(300f, 92f); lineTo(410f, 160f) }, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = hex(0xFF8A6A4A); style = Paint.Style.STROKE; strokeWidth = 9f; strokeCap = Paint.Cap.ROUND })
        val skirt = Path().apply { moveTo(232f, 352f); cubicTo(196f, 480f, 120f, 620f, 96f, 742f); quadTo(300f, 792f, 504f, 742f); cubicTo(480f, 620f, 404f, 480f, 368f, 352f); close() }
        val top = Path().apply { moveTo(212f, 148f); quadTo(300f, 214f, 388f, 148f); lineTo(442f, 196f); lineTo(474f, 380f); lineTo(414f, 396f); lineTo(388f, 268f); lineTo(372f, 360f); lineTo(228f, 360f); lineTo(212f, 268f); lineTo(186f, 396f); lineTo(126f, 380f); lineTo(158f, 196f); close() }
        pt.shader = LinearGradient(100f, 0f, 500f, 0f, intArrayOf(b, a, b, a, b), null, Shader.TileMode.CLAMP); c.drawPath(skirt, pt); pt.shader = LinearGradient(140f, 0f, 460f, 0f, intArrayOf(b, a, a, b), null, Shader.TileMode.CLAMP); c.drawPath(top, pt)
        c.save(); c.clipPath(skirt); for (k in 0..6) c.drawLine(300f + (k - 3) * 18f, 352f, 300f + (k - 3) * 78f, 780f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = hex(0x33000000); strokeWidth = 5f }); for (r in 0..1) { val y = 690f + r * 34f; c.drawPath(Path().apply { moveTo(80f, y); quadTo(300f, y + 50f, 520f, y) }, ln) }
        for (k in 0..15) c.drawCircle(100f + k * 27f, 668f + 26f * sin(k / 15f * PI).toFloat(), 7f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = gold }); if (i != 2) for (r in 0..3) for (k in 0..6) c.drawCircle(300f + (k - 3) * (34f + r * 14f) + (if (r % 2 == 0) 0f else 16f), 420f + r * 62f, 4.6f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = gold }); c.restore()
        c.drawPath(Path().apply { moveTo(214f, 152f); quadTo(300f, 216f, 386f, 152f) }, ln); c.drawLine(300f, 188f, 300f, 340f, ln); c.drawRoundRect(RectF(226f, 344f, 374f, 368f), 8f, 8f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = gold }); for (s in intArrayOf(-1, 1)) c.drawLine(300f + s * 118f, 372f, 300f + s * 172f, 358f, ln)
    }

    /** a pan, a pot, a plate of biryani */
    private fun food(i: Int) = page { c ->
        down(c, hex(listOf(0xFFF2D7B0, 0xFFE9C9A8, 0xFFD9E3C6)[i]), hex(listOf(0xFFD9AF7C, 0xFFC99B73, 0xFFA9BE8C)[i])); val pt = Paint(Paint.ANTI_ALIAS_FLAG)
        for (k in 0..9) c.drawLine(0f, k * 90f, 600f, k * 90f + 20f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = hex(0x18000000); strokeWidth = 4f })
        val cx = 300f; val cy = 410f
        fun disc(r: Float, a: Long, b: Long) { pt.shader = RadialGradient(cx - r * .3f, cy - r * .35f, r * 1.6f, hex(a), hex(b), Shader.TileMode.CLAMP); c.drawCircle(cx, cy, r, pt); pt.shader = null }
        c.drawCircle(cx + 8f, cy + 18f, 252f, pt.apply { color = hex(0x44000000) })
        if (i == 2) { disc(250f, 0xFFFFFFFF, 0xFFDDE2E8); c.drawCircle(cx, cy, 214f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = hex(0xFF9DB6C9); style = Paint.Style.STROKE; strokeWidth = 5f }) }
        else { c.drawRoundRect(RectF(500f, 380f, 640f, 436f), 26f, 26f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = hex(0xFF3A2A24) }); disc(250f, 0xFF4A4A52, 0xFF1E1E24); disc(222f, 0xFF5E4A3E, 0xFF33241C) }
        // what is inside, always the same picture
        fun r(n: Int): Float { val s = sin(n * 12.9898 + i * 78.233) * 43758.5453; return (s - kotlin.math.floor(s)).toFloat() }
        val n = if (i == 2) 620 else 190; val big = if (i == 2) 196f else 204f
        for (k in 0 until n) { val a = r(k) * 2 * PI.toFloat(); val d = big * kotlin.math.sqrt(r(k + 1000)); val x = cx + cos(a) * d; val y = cy + sin(a) * d; c.save(); c.rotate(r(k + 2000) * 360f, x, y)
            if (i == 2) { pt.color = hex(listOf(0xFFFFF6E0, 0xFFFFE9B8, 0xFFF9C55A, 0xFFF2A23A)[(r(k + 3000) * 4).toInt().coerceAtMost(3)]); c.drawRoundRect(RectF(x - 15f, y - 4f, x + 15f, y + 4f), 4f, 4f, pt) }
            else { pt.color = hex(listOf(0xFFE8A24A, 0xFFD07C2A, 0xFFF3C06A, 0xFFB5601C)[(r(k + 3000) * 4).toInt().coerceAtMost(3)]); pt.style = Paint.Style.STROKE; pt.strokeWidth = 8f; pt.strokeCap = Paint.Cap.ROUND; c.drawArc(RectF(x - 26f, y - 14f, x + 26f, y + 18f), 200f, 140f, false, pt); pt.style = Paint.Style.FILL }
            c.restore() }
        if (i > 0) for (k in 0..5) { val a = k * 1.05f + .4f; val d = 96f + 40f * r(k + 5000); val x = cx + cos(a) * d; val y = cy + sin(a) * d; pt.shader = RadialGradient(x - 14f, y - 14f, 62f, hex(0xFFD9733A), hex(0xFF7E2E10), Shader.TileMode.CLAMP); c.drawOval(RectF(x - 46f, y - 32f, x + 46f, y + 32f), pt); pt.shader = null }
        for (k in 0..(if (i == 0) 3 else 11)) { val a = r(k + 6000) * 6.28f; val d = 170f * r(k + 7000); leaf(c, cx + cos(a) * d, cy + sin(a) * d, 34f, r(k + 8000) * 360f, hex(0xFF3F8A3A)) }
        if (i == 2) for (k in 0..2) { val a = 2.1f * k + 1f; val x = cx + cos(a) * 120f; val y = cy + sin(a) * 120f; c.drawCircle(x, y, 32f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }); c.drawCircle(x, y, 17f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = hex(0xFFF7B32B) }) }
    }
}
