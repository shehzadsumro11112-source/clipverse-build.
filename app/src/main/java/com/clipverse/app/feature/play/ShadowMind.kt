package com.clipverse.app.feature.play

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** What the shadow does. */
enum class ShadowMove(val id: String, val label: String, val emoji: String, val help: String) {
    BHANGRA("bhangra", "Bhangra", "🕺", "Stand still. Your shadow dances bhangra."),
    WAVE("wave", "Says hello", "👋", "Stand still. Your shadow waves on its own."),
    MINE("mine", "My moves", "🔁", "Dance first. Then stand still, and your shadow dances for you."),
    CREW("crew", "Dance crew", "👯", "Four more shadows dance behind you."),
    AWAY("away", "Walks away", "🚶", "Your shadow gets bored and leaves. It comes back."),
    GIANT("giant", "Giant", "👹", "Your shadow grows and reaches for you."),
    LATE("late", "Too slow", "🐌", "Your shadow does what you do, a little later.");
    companion object { fun of(id: String?) = entries.firstOrNull { it.id == id } ?: BHANGRA }
}

/** One arm: angles in radians, 0 = hangs down, PI = straight up, outwards; [bend] = how far the lower arm is turned against the upper arm; [hand] = turn of the hand. */
class ArmPose(val lift: Float, val bend: Float, val hand: Float, val shown: Float = 1f)

/**
 * One shadow in one picture. It is made of the person's own outline ([back] seconds old), moved, scaled around the place where the person stands, and
 * bent like a dancer. [arms] are drawn on: the person's real arms hang down, only the shadow lifts them.
 */
class ShadowPose(val dx: Float, val dy: Float, val scale: Float, val dark: Float, val back: Float = 0f, val sway: Float = 0f, val hip: Float = 0f, val dip: Float = 0f, val flip: Boolean = false, val left: ArmPose? = null, val right: ArmPose? = null, /** 1 = as wide as the person, smaller = it turns to the side */ val thin: Float = 1f, /** the moves that were recorded */ val own: Boolean = false)

/** The dances, as numbers. [t] = seconds since the shadow came alive. Lengths are measured in faces (the width of the person's face), so near and far look the same. */
object ShadowMind {
    /** beats a second: 112 a minute */
    const val BEAT = 112f / 60f
    private const val TAU = 2f * PI.toFloat()
    private fun s(x: Float) = sin(x * TAU)
    private fun smooth(k: Float) = ease(k)

    /** where the shadow falls when it only lies on the wall: a lamp stands at the front left */
    private const val SX = 1.45f; private const val SY = -.34f

    fun poses(m: ShadowMove, t: Float): List<ShadowPose> = when (m) {
        ShadowMove.BHANGRA -> { val k = smooth(t / .8f); listOf(dancer(t, k, SX, SY, 1.16f, .62f)) }
        ShadowMove.WAVE -> {
            // it looks as if nothing happened, then it lifts one arm
            val c = t % 7.5f; val up = smooth((c - .9f) / .55f) * (1 - smooth((c - 5.6f) / .6f)); val w = s(c * 1.9f) * up
            listOf(ShadowPose(SX, SY, 1.16f, .62f, sway = .10f * w, right = ArmPose(2.55f * up, .55f + .42f * w, .35f * w, min(1f, up * 6f))))
        }
        ShadowMove.MINE -> listOf(ShadowPose(SX, SY, 1.16f, .64f, own = true))
        ShadowMove.CREW -> {
            val k = smooth(t / 1.0f); val far = smooth((t - .3f) / 1.1f)
            listOf(dancer(t, k, -2.9f * far, -.55f, .84f, .40f * far), dancer(t, k, 3.0f * far, -.55f, .84f, .40f * far), dancer(t, k, -1.55f * far, -.25f, .98f, .52f * far), dancer(t, k, 1.75f * far + SX * (1 - far), -.25f, .98f, .56f))
        }
        ShadowMove.AWAY -> {
            val c = t % 13f; val leave = smooth((c - 2.6f) / 2.6f); val back = smooth((c - 9.2f) / .75f); val x = leave * (1 - back); val walking = c in 2.5f..5.4f; val running = c in 9.1f..10.0f; val step = if (walking) abs(s(c * 1.7f / 2)) else if (running) abs(s(c * 3.4f / 2)) else 0f
            // before it goes it looks at its watch and waves; when it is back it breathes heavily
            val bye = smooth((c - 1.1f) / .4f) * (1 - smooth((c - 3.1f) / .4f)); val puff = if (c in 10f..12.6f) .05f * abs(s(c * 1.5f)) else 0f
            listOf(ShadowPose(SX + 9.5f * x, SY - .10f * step, 1.16f, .62f, sway = if (walking || running) .16f * s(c * 1.7f / 2) else .06f * s(c * .4f), dip = puff, thin = 1f - .30f * smooth((c - 2.4f) / .4f) * (1 - back), right = ArmPose(2.6f * bye, .5f + .5f * s(c * 2.1f) * bye, .3f * s(c * 2.1f), min(1f, bye * 6f))))
        }
        ShadowMove.GIANT -> {
            val k = smooth(t / 2.6f); val claw = smooth((t - 1.6f) / 1.4f); val sw = s(t * .28f)
            listOf(ShadowPose(SX * (1 - .8f * k) + .35f * sw * k, SY - .55f * k, 1.16f + .90f * k, .56f + .14f * k, sway = .16f * sw * k,
                left = ArmPose(2.05f * claw + .12f * s(t * .9f), .95f + .22f * s(t * .7f), .5f, min(1f, claw * 5f)), right = ArmPose(2.05f * claw + .12f * s(t * .9f + .3f), .95f + .22f * s(t * .7f + .4f), .5f, min(1f, claw * 5f))))
        }
        ShadowMove.LATE -> listOf(ShadowPose(SX, SY, 1.16f, .62f, back = min(.95f, t * .5f)))
    }

    /** a bhangra dancer: shoulders bounce on every beat, hips swing on every second one, the arms change every four beats */
    private fun dancer(t: Float, k: Float, dx: Float, dy: Float, scale: Float, dark: Float): ShadowPose {
        val b = t * BEAT; val bounce = abs(s(b / 2)); val swing = s(b / 2); val part = floor(b / 8f).toInt() % 3; val into = smooth((b % 8f) / .5f)
        fun arms(p: Int): FloatArray = when (p) {
            // both arms up, the lower arms turn like wipers
            0 -> floatArrayOf(2.45f + .16f * bounce, .55f + .45f * s(b / 2 + .1f), .5f * s(b), 2.45f + .16f * bounce, .55f - .45f * s(b / 2 + .1f), .5f * s(b))
            // one arm up, the other at the hip, they change with the beat
            1 -> { val c = smooth((s(b / 4) + .35f) / .7f); floatArrayOf(.75f + 1.95f * c, 1.75f - 1.35f * c, .4f * s(b), 2.70f - 1.95f * c, .40f + 1.35f * c, .4f * s(b)) }
            // shoulders high, hands out: the arms wave like wings
            else -> floatArrayOf(1.62f + .34f * swing, .42f + .5f * bounce, .4f * s(b), 1.62f - .34f * swing, .42f + .5f * bounce, .4f * s(b))
        }
        val a = arms(part); val o = arms((part + 2) % 3); val q = FloatArray(6) { mixf(o[it], a[it], into) }
        return ShadowPose(dx + .26f * swing * k, dy, scale, dark, sway = .52f * swing * k, hip = -.42f * s(b / 2 + .08f) * k, dip = .20f * bounce * k,
            left = ArmPose(q[0] * k, q[1] * k, q[2], min(1f, k * 5f)), right = ArmPose(q[3] * k, q[4] * k, q[5], min(1f, k * 5f)))
    }

    // ---------------------------------------------------------------- bending, the same sums as in the shader

    /** How far a point is moved: [u] = how many faces it lies below the middle of the face. The head goes one way, the hips the other. */
    fun bendX(p: ShadowPose, u: Float): Float { val v = u / 6f; return p.sway * (1f - 1.25f * v) + p.hip * sin(PI.toFloat() * (v / 1.05f).coerceIn(0f, 1f)) }
    fun bendY(p: ShadowPose, u: Float): Float = p.dip * (1f - (u / 6f).coerceIn(0f, 1f))

    /**
     * Arms as thick lines, in faces from the middle of the face (x to the right, y down): x1, y1, x2, y2, r1, r2 for every part.
     * [side] = -1 the arm on the left of the picture, 1 the one on the right.
     */
    fun arm(p: ShadowPose, a: ArmPose, side: Int): FloatArray {
        val o = ArrayList<Float>(); fun line(x1: Float, y1: Float, x2: Float, y2: Float, r1: Float, r2: Float) { o += x1; o += y1; o += x2; o += y2; o += r1; o += r2 }
        val sy = 1.42f; val sx = side * 1.12f * p.thin; val x0 = sx + bendX(p, sy); val y0 = sy + bendY(p, sy); val up = 1.55f; val low = 1.40f
        // 0 = down, PI = up; the arm goes outwards
        val a1 = a.lift; val x1 = x0 + side * sin(a1) * up; val y1 = y0 + cos(a1) * up; val a2 = a1 + a.bend; val x2 = x1 + side * sin(a2) * low; val y2 = y1 + cos(a2) * low
        line(sx * .55f + bendX(p, sy), sy + .22f + bendY(p, sy), x0, y0, .42f, .34f); line(x0, y0, x1, y1, .33f, .255f); line(x1, y1, x2, y2, .25f, .165f)
        // the hand: a palm and five fingers
        val h = a2 + a.hand; val dx = side * sin(h); val dy = cos(h); val nx = -dy; val ny = dx; val px = x2 + dx * .24f; val py = y2 + dy * .24f; line(x2, y2, px + dx * .06f, py + dy * .06f, .16f, .205f)
        for (f in -2..1) { val sp = (f + .5f) * .105f; val bx = px + nx * sp + dx * .10f; val by = py + ny * sp + dy * .10f; val fan = (f + .5f) * .16f; val l = .37f - .035f * abs(f + .5f); line(bx, by, bx + (dx * cos(fan) + nx * sin(fan)) * l, by + (dy * cos(fan) + ny * sin(fan)) * l, .058f, .046f) }
        // the thumb looks to the head
        val th = -side; val bx = px + nx * .13f * th - dx * .08f; val by = py + ny * .13f * th - dy * .08f; line(bx, by, bx + nx * .20f * th + dx * .15f, by + ny * .20f * th + dy * .15f, .062f, .05f)
        return o.toFloatArray()
    }
}
