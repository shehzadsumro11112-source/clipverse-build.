package com.clipverse.app.feature.play

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** The way a thing leaves one video and comes into the next one. */
enum class Way(val id: String) {
    /** into the camera: it fills the screen, there the two videos are joined */ LENS("lens"),
    LEFT("left"), RIGHT("right"), UP("up");
    companion object { fun of(id: String?) = entries.firstOrNull { it.id == id } ?: LENS }
}

/** How a thing left: [y] = height (0..1), [turn] = which side of it was seen. */
class Leave(val way: Way, val y: Float = .45f, val turn: Float = 0f)

/** Smooths a number that trembles, without falling behind when it moves quickly (One Euro filter). */
internal class Calm(private val least: Float, private val quick: Float) {
    private var x = 0f; private var dx = 0f; private var t = -1f
    fun next(v: Float, at: Float): Float {
        if (t < 0f || at - t > .5f || at <= t) { x = v; dx = 0f; t = at; return v }
        val dt = at - t; t = at; val d = (v - x) / dt; dx += a(1f, dt) * (d - dx); x += a(least + quick * abs(dx), dt) * (v - x); return x
    }
    private fun a(cut: Float, dt: Float): Float { val r = 2f * PI.toFloat() * cut * dt; return r / (r + 1f) }
    fun reset() { t = -1f }
}

internal fun mixf(a: Float, b: Float, k: Float) = a + (b - a) * k
internal fun ease(k: Float): Float { val t = k.coerceIn(0f, 1f); return t * t * (3 - 2 * t) }

/**
 * The game itself: where the thing is at every moment, when it is thrown, caught, or hits somebody. It only knows numbers (no camera, no drawing),
 * so all of it can be tested on a computer. Places are pixels of the 720 x 1280 picture, times are seconds.
 */
class CatchMind(val thing: Thing, private val entry: Leave? = null, private val rnd: () -> Float = { Math.random().toFloat() }) {
    enum class Phase { /** it waits in the air */ FREE, HELD, GOING, GONE, /** still in the other video */ AWAY, COMING, HIT, /** it lies on the floor */ DOWN }
    enum class Event { HELD, THROWN, GONE, COMING, CAUGHT, HIT, FELL, PICKED }

    var phase = if (entry == null) Phase.FREE else Phase.AWAY; private set
    /** a quick movement of the hand throws it */
    @Volatile var armed = false
    var leave: Leave? = null; private set
    var onEvent: (Event) -> Unit = {}

    // what is drawn
    var x = W / 2; private set; var y = REST_Y; private set; var size = 330f; private set; var angle = 0f; private set; var turn = 0f; private set
    var dx = 0f; private set; var dy = 0f; private set; var zoom = 0f; private set
    /** the thing is so close that its colour covers the picture (0..1) */
    var cover = 0f; private set
    /** the whole picture shakes: pixels */
    var shakeX = 0f; private set; var shakeY = 0f; private set
    val visible: Boolean get() = phase != Phase.GONE && phase != Phase.AWAY && phase != Phase.DOWN
    /** the shadow on the hand */
    var touch = 0f; private set

    class Bit(var x: Float, var y: Float, var vx: Float, var vy: Float, var a: Float, var va: Float, val size: Float, val kind: Int, val born: Float, val life: Float)
    val bits = ArrayList<Bit>()

    private var t0 = 0f; private var now = -1f; private var heldAt = 0f
    private var hx = 0f; private var hy = 0f; private var hs = 0f; private var ha = 0f; private var handAt = -9f
    private val cx = Calm(1.7f, .020f); private val cy = Calm(1.7f, .020f); private val cs = Calm(.9f, .010f); private val ca = Calm(1.2f, 1.2f); private var aRaw = 0f
    // where the flight began
    private var fx = 0f; private var fy = 0f; private var fs = 0f; private var fa = 0f; private var ft = 0f; private var vx = 0f; private var vy = 0f
    private var shakeAt = -9f; private var shakePower = 0f; private var hitVx = 0f; private var hitVy = 0f
    private class Look(val t: Float, val x: Float, val y: Float, val s: Float)
    private val looks = ArrayDeque<Look>(); private var peak = 0f; private var peakAt = 0f; private var peakVx = 0f; private var peakVy = 0f; private var peakG = 0f; private var swing = false
    private var headX = 0f; private var headY = 0f; private var headS = 0f; private var headAt = -9f
    private var before = floatArrayOf(x, y, size)

    private fun go(p: Phase) { phase = p; t0 = now }

    /** the thing comes out of the other video now */
    fun begin() { if (phase == Phase.AWAY) { start = true } }
    @Volatile private var start = false
    /** where the head is, in case nobody catches it */
    fun head(x: Float, y: Float, s: Float) { headX = x; headY = y; headS = s; headAt = now }
    /** the button, or a finger that flicks over the screen; the direction may be zero */
    fun toss(tx: Float = 0f, ty: Float = 0f) { wish = floatArrayOf(tx, ty) }
    @Volatile private var wish: FloatArray? = null

    /** practice: the thing comes back from below after it was thrown */
    fun again() { if (phase == Phase.GONE) { x = W / 2; y = H + 260f; size = 330f; angle = 0f; turn = 0f; leave = null; go(Phase.FREE) } }

    fun step(t: Float, hand: Hand?) {
        val dt = if (now < 0f) 1 / 30f else (t - now).coerceIn(.001f, .2f); if (now < 0f) t0 = t; now = t
        see(hand)
        if (start && phase == Phase.AWAY) { start = false; go(Phase.COMING); onEvent(Event.COMING) }
        cover = 0f; touch = 0f; val seen = t - handAt < .12f
        when (phase) {
            Phase.FREE -> {
                val sway = .045f * sin(t * .9f); val far = (if (turn > .5f) turn - 1f else turn) - sway; turn = (sway + far * exp(-dt * 6f) + 1f) % 1f; val ty = REST_Y + 12f * sin(t * 2.1f); val k = 1 - exp(-dt * 7f); x += (W / 2 - x) * k; y += (ty - y) * k; size += (330f - size) * k; angle -= angle * k
                if (seen) grab(Event.HELD)
            }
            Phase.HELD -> {
                val k = if (t0 == heldAt) ease((t - t0) / GRAB) else 1f; val g = grip()
                // the last way into the hand is short, so nothing jumps
                x = mixf(fx, g[0], k); y = mixf(fy, g[1], k); size = mixf(fs, hs * thing.size, k); angle = turnTo(fa, ha * thing.follow, k); turn = mixf(ft, 0f, k)
                touch = k
                if (t - handAt > .45f) { go(Phase.FREE) }
            }
            Phase.COMING -> {
                val d = when (entry!!.way) { Way.LENS -> .78f; Way.UP -> .72f; else -> .70f }; val u = ((t - t0) / d).coerceIn(0f, 1f); val e = 1 - (1 - u).pow(2.2f)
                val to = target(); val ty = to[1]; val s0: Float; val x0: Float; val y0: Float; val end = to[2]
                when (entry.way) {
                    Way.LENS -> { x0 = W / 2; y0 = H * .46f; s0 = HUGE }
                    Way.UP -> { x0 = to[0]; y0 = -end * .55f; s0 = end }
                    // what leaves on the right comes in on the left
                    Way.RIGHT -> { x0 = -end * .55f; y0 = H * entry.y; s0 = end }
                    Way.LEFT -> { x0 = W + end * .55f; y0 = H * entry.y; s0 = end }
                }
                size = if (entry.way == Way.LENS) end + (s0 - end) * (1 - u).pow(3.2f) else mixf(s0, end, e)
                x = mixf(x0, to[0], e) + (if (entry.way == Way.LENS) 60f * sin(u * PI.toFloat()) else 0f); y = mixf(y0, ty, if (entry.way == Way.UP) u * u * .5f + u * .5f else e) - (if (entry.way == Way.UP) 0f else 130f * sin(u * PI.toFloat()) * (1 - u))
                val n = floor(thing.spin * d + 1f); turn = ((1 - u) * (n + .62f)) % 1f; angle = (1 - u) * .5f
                if (entry.way == Way.LENS) cover = (1 - (t - t0) / .13f).coerceIn(0f, 1f)
                if (u >= 1f) {
                    if (t - handAt < .3f) { grab(Event.CAUGHT); burst(if (thing.bits == Bits.DROPS) 5 else 9, .8f); kick(9f) }
                    else { hitVx = (if (x < W / 2) -1 else 1) * (150f + 170f * rnd()); hitVy = -620f; fx = x; fy = y; fs = size; ft = 0f; go(Phase.HIT); onEvent(Event.HIT); burst(26, 1.5f); kick(26f) }
                }
            }
            Phase.HIT -> {
                val u = t - t0; x = fx + hitVx * u; y = fy + hitVy * u + 1300f * u * u; angle = 5.2f * u * (if (hitVx < 0) -1 else 1); turn = (u * thing.spin * .8f) % 1f; size = fs * (1 + .10f * u)
                if (y > H + size * .6f) { go(Phase.DOWN); onEvent(Event.FELL) }
            }
            // somebody picks it up: it comes from below into the hand
            Phase.DOWN -> if (t - t0 > .5f && seen) { x = hx; y = H + hs * thing.size * .6f; size = hs * thing.size; angle = 0f; turn = 0f; grab(Event.PICKED) } else if (t - t0 > 3.5f) { x = W / 2; y = H + 200f; go(Phase.FREE) }
            Phase.GOING -> {
                val l = leave!!; val u: Float
                when (l.way) {
                    Way.LENS -> {
                        u = ((t - t0) / .40f).coerceIn(0f, 1f); val g = u * u * (.35f + .65f * u); size = fs + (HUGE - fs) * g; x = mixf(fx, W / 2, ease(u)) + vx * .05f * u * (1 - u) * 4; y = mixf(fy, H * .46f, ease(u)) - 90f * sin(u * PI.toFloat()); cover = ((u - .78f) / .21f).coerceIn(0f, 1f)
                    }
                    Way.UP -> { u = ((t - t0) / .36f).coerceIn(0f, 1f); y = mixf(fy, -fs * .62f, u * (.55f + .45f * u)); x = fx + (vx * .12f).coerceIn(-120f, 120f) * u; size = fs * (1 + .10f * u) }
                    else -> { u = ((t - t0) / .34f).coerceIn(0f, 1f); val edge = if (l.way == Way.RIGHT) W + fs * .62f else -fs * .62f; x = mixf(fx, edge, u * (.6f + .4f * u)); y = mixf(fy, H * l.y, ease(u)) - 40f * sin(u * PI.toFloat()); size = fs * (1 + .06f * u) }
                }
                turn = (ft + (t - t0) * thing.spin) % 1f; angle = fa * (1 - u) + .5f * u
                if (u >= 1f) { go(Phase.GONE); onEvent(Event.GONE) }
            }
            else -> Unit
        }
        throwing(hand != null)
        wish?.let { w -> wish = null; if (phase == Phase.FREE || phase == Phase.HELD) { val far = hypot(w[0], w[1]); throwIt(if (far < 1f) Way.LENS else way(w[0], w[1], 0f), w[0], w[1]) } }

        // small things in the air
        val i = bits.iterator(); while (i.hasNext()) { val b = i.next(); if (t - b.born > b.life) { i.remove(); continue }; b.vy += (if (thing.bits == Bits.PETALS) 420f else 1300f) * dt; if (thing.bits == Bits.PETALS) { b.vx *= (1 - 1.6f * dt); b.vy *= (1 - 1.6f * dt) }; b.x += b.vx * dt; b.y += b.vy * dt; b.a += b.va * dt }
        val s = (t - shakeAt); val p = if (s in 0f..0.35f) shakePower * exp(-11f * s) else 0f; shakeX = p * sin(s * 95f); shakeY = p * cos(s * 78f)

        // the shutter is open for 60 % of a thirtieth of a second
        val f = .6f / 30f / dt; val fast = visible && (phase == Phase.GOING || phase == Phase.COMING || phase == Phase.HIT || phase == Phase.HELD)
        dx = if (fast) (x - before[0]) * f else 0f; dy = if (fast) (y - before[1]) * f else 0f; zoom = if (fast && (phase == Phase.GOING || phase == Phase.COMING)) (abs(size - before[2]) / max(size, 1f) * f).coerceIn(0f, .5f) else 0f
        if (hypot(dx, dy) < 5f) { dx = 0f; dy = 0f }
        val m = size * .55f; val len = hypot(dx, dy); if (len > m) { dx *= m / len; dy *= m / len }
        before[0] = x; before[1] = y; before[2] = size
    }

    private fun see(h: Hand?) {
        if (h == null) return
        if (now - handAt > .4f) { cx.reset(); cy.reset(); cs.reset(); ca.reset(); aRaw = h.angle }
        // the angle goes on over the full circle instead of jumping
        var d = h.angle - aRaw; while (d > PI) d -= 2 * PI.toFloat(); while (d < -PI) d += 2 * PI.toFloat(); aRaw += d
        hx = cx.next(h.px, now); hy = cy.next(h.py, now); hs = cs.next(h.size, now).coerceIn(38f, 420f); ha = ca.next(aRaw, now); handAt = now
        looks.addLast(Look(now, h.px, h.py, h.size)); while (looks.size > 14 || (looks.size > 1 && now - looks.first().t > .4f)) looks.removeFirst()
    }

    /** the middle of the thing's picture when the hand holds it */
    private fun grip(): FloatArray {
        val s = hs * thing.size; val a = ha * thing.follow; val ox = (thing.gx - .5f) * s; val oy = (thing.gy - .5f) * s; val c = cos(a); val n = sin(a)
        // towards the fingers
        val rx = hx + sin(ha) * thing.reach * hs; val ry = hy - cos(ha) * thing.reach * hs
        return floatArrayOf(rx - (ox * c - oy * n), ry - (ox * n + oy * c))
    }
    private fun target(): FloatArray {
        if (now - handAt < .3f) { val g = grip(); return floatArrayOf(g[0], g[1], hs * thing.size) }
        if (now - headAt < 2.5f) return floatArrayOf(headX, headY, (headS * .60f * thing.size).coerceIn(150f, 600f))
        return floatArrayOf(W / 2, H * .42f, 130f * thing.size)
    }
    private fun turnTo(a: Float, b: Float, k: Float): Float { var d = (b - a) % (2 * PI.toFloat()); if (d > PI) d -= 2 * PI.toFloat(); if (d < -PI) d += 2 * PI.toFloat(); return a + d * k }

    private var caught = false
    private fun grab(e: Event) { caught = e == Event.CAUGHT; fx = x; fy = y; fs = size; fa = angle; ft = if (turn > .5f) turn - 1f else turn; go(Phase.HELD); heldAt = t0; peak = 0f; swing = false; onEvent(e) }
    private fun kick(p: Float) { shakeAt = now; shakePower = p }
    private fun burst(n: Int, power: Float) {
        repeat(n) { i -> val a = 2 * PI.toFloat() * rnd(); val v = (170f + 430f * rnd()) * power; bits += Bit(x, y, v * cos(a), v * sin(a) - 230f * power, 360f * rnd() / 57.3f, (rnd() - .5f) * 16f, (34f + 42f * rnd()) * (if (thing.bits == Bits.DROPS) .7f else 1f), i % 4, now, .7f + .7f * rnd()) }
    }

    // ---------------------------------------------------------------- is it being thrown?

    private fun way(vx: Float, vy: Float, g: Float): Way = when {
        g > 1.6f -> Way.LENS
        abs(vx) > 1.35f * abs(vy) -> if (vx > 0) Way.RIGHT else Way.LEFT
        vy < 0 && abs(vy) > 2.2f * abs(vx) && g < .6f -> Way.UP
        else -> Way.LENS
    }

    private fun throwing(seen: Boolean) {
        if (phase != Phase.HELD || !armed || now - heldAt < (if (caught) .75f else .32f)) { swing = false; peak = 0f; return }
        if (seen && looks.size >= 3) {
            val b = looks.last(); val a = looks.lastOrNull { b.t - it.t >= .055f } ?: looks.first(); val dt = b.t - a.t
            if (dt > .02f) {
                val s = max(hs, 40f); val ux = (b.x - a.x) / dt / s; val uy = (b.y - a.y) / dt / s; val g = ln(b.s / max(a.s, 1f)) / dt; val v = hypot(ux, uy) + 3.0f * max(0f, g)
                if (v > FAST) { swing = true; if (v > peak) { peak = v; peakAt = now; peakVx = ux; peakVy = uy; peakG = g } }
                // the hand slows down again: this is the moment the thing leaves it
                if (swing && (v < peak * .74f || now - peakAt > .10f)) throwIt(way(peakVx, peakVy, peakG), peakVx * s, peakVy * s)
            }
        }
        // a very quick hand is only a blur and cannot be found: also then it was thrown
        else if (swing && now - handAt > .07f) throwIt(way(peakVx, peakVy, peakG), peakVx * hs, peakVy * hs)
        else if (!seen && peak == 0f && looks.size >= 3 && now - handAt in .06f..0.2f) {
            val b = looks.last(); val a = looks[looks.size - 3]; val dt = b.t - a.t; val s = max(hs, 40f)
            if (dt > .02f) { val ux = (b.x - a.x) / dt / s; val uy = (b.y - a.y) / dt / s; if (hypot(ux, uy) > FAST * .62f) throwIt(way(ux, uy, 0f), ux * s, uy * s) }
        }
    }

    private fun throwIt(w: Way, px: Float, py: Float) {
        fx = x; fy = y; fs = size; fa = angle; ft = turn; vx = px; vy = py; swing = false; peak = 0f
        val rise = if (abs(px) > 1f) (py / abs(px)) * (if (px > 0) W - x else x) * .5f else 0f
        leave = Leave(w, ((y + rise) / H).coerceIn(.18f, .74f), turn); go(Phase.GOING); onEvent(Event.THROWN)
    }

    companion object {
        const val W = 720f; const val H = 1280f; const val REST_Y = 830f; const val HUGE = 2700f
        private const val GRAB = .20f
        /** hands per second: about one metre a second, quicker than people move while they talk */
        const val FAST = 10.5f
    }
}
