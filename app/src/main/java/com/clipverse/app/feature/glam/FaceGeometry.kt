package com.clipverse.app.feature.glam

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * From 468 face points to the shapes that are painted on the face. Only arithmetic, no Android and no OpenGL, so it can be tested on a computer.
 * All positions are pixels of the UPRIGHT picture (x to the right, y down); z has the same scale (smaller = nearer to the camera).
 */

/** Point numbers of the face mesh. "R" = the person's right side, which is on the LEFT of the picture. */
object FaceIdx {
    const val COUNT = 468
    val oval = intArrayOf(10, 338, 297, 332, 284, 251, 389, 356, 454, 323, 361, 288, 397, 365, 379, 378, 400, 377, 152, 148, 176, 149, 150, 136, 172, 58, 132, 93, 234, 127, 162, 21, 54, 103, 67, 109)
    val lipsOut = intArrayOf(61, 185, 40, 39, 37, 0, 267, 269, 270, 409, 291, 375, 321, 405, 314, 17, 84, 181, 91, 146)
    val lipsIn = intArrayOf(78, 191, 80, 81, 82, 13, 312, 311, 310, 415, 308, 324, 318, 402, 317, 14, 87, 178, 88, 95)

    // every eye line runs from the outer corner to the inner corner
    val upR = intArrayOf(33, 246, 161, 160, 159, 158, 157, 173, 133)
    val upL = intArrayOf(263, 466, 388, 387, 386, 385, 384, 398, 362)
    val loR = intArrayOf(33, 7, 163, 144, 145, 153, 154, 155, 133)
    val loL = intArrayOf(263, 249, 390, 373, 374, 380, 381, 382, 362)
    val creaseR = intArrayOf(130, 247, 30, 29, 27, 28, 56, 190, 243)
    val creaseL = intArrayOf(359, 467, 260, 259, 257, 258, 286, 414, 463)
    val orbR = intArrayOf(226, 113, 225, 224, 223, 222, 221, 189, 244)
    val orbL = intArrayOf(446, 342, 445, 444, 443, 442, 441, 413, 464)
    val underR = intArrayOf(130, 25, 110, 24, 23, 22, 26, 112, 243)
    val underL = intArrayOf(359, 255, 339, 254, 253, 252, 256, 341, 463)
    val browUpR = intArrayOf(70, 63, 105, 66, 107)
    val browLoR = intArrayOf(46, 53, 52, 65, 55)
    val browUpL = intArrayOf(300, 293, 334, 296, 336)
    val browLoL = intArrayOf(276, 283, 282, 295, 285)
}

/** A growing list of triangles; every corner is x, y, cover (0..1). */
class Tris(start: Int = 1536) {
    var v = FloatArray(start); private set
    var n = 0; private set                                   // floats used
    val vertices: Int get() = n / 3
    fun clear() { n = 0 }
    fun add(x: Float, y: Float, a: Float) {
        if (n + 3 > v.size) v = v.copyOf(v.size * 2)
        v[n] = x; v[n + 1] = y; v[n + 2] = a; n += 3
    }
    fun tri(ax: Float, ay: Float, aa: Float, bx: Float, by: Float, ba: Float, cx: Float, cy: Float, ca: Float) { add(ax, ay, aa); add(bx, by, ba); add(cx, cy, ca) }
    /** the band between two lines of the same length (x, y pairs), with the cover of each line */
    fun band(p: FloatArray, pa: FloatArray, q: FloatArray, qa: FloatArray, closed: Boolean) {
        val m = p.size / 2
        for (i in 0 until if (closed) m else m - 1) {
            val j = (i + 1) % m
            tri(p[2 * i], p[2 * i + 1], pa[i], q[2 * i], q[2 * i + 1], qa[i], p[2 * j], p[2 * j + 1], pa[j])
            tri(p[2 * j], p[2 * j + 1], pa[j], q[2 * i], q[2 * i + 1], qa[i], q[2 * j], q[2 * j + 1], qa[j])
        }
    }
    /** a filled shape around its own middle */
    fun fan(line: FloatArray, a: Float) {
        val m = line.size / 2; var cx = 0f; var cy = 0f
        for (i in 0 until m) { cx += line[2 * i]; cy += line[2 * i + 1] }
        cx /= m; cy /= m
        for (i in 0 until m) { val j = (i + 1) % m; tri(cx, cy, a, line[2 * i], line[2 * i + 1], a, line[2 * j], line[2 * j + 1], a) }
    }
    /** a soft spot: cover [a] in the middle, 0 at the edge. (ax, ay) and (bx, by) = the two half axes */
    fun spot(cx: Float, cy: Float, ax: Float, ay: Float, bx: Float, by: Float, a: Float, seg: Int = 28) {
        for (i in 0 until seg) {
            val s = 2.0 * PI * i / seg; val t = 2.0 * PI * (i + 1) / seg
            val c1 = cos(s).toFloat(); val s1 = sin(s).toFloat(); val c2 = cos(t).toFloat(); val s2 = sin(t).toFloat()
            tri(cx, cy, a, cx + ax * c1 + bx * s1, cy + ay * c1 + by * s1, 0f, cx + ax * c2 + bx * s2, cy + ay * c2 + by * s2, 0f)
        }
    }
}

/** How the face stands: middle, size and direction (a turned face gets shorter sides in the picture, [w] and [h] stay the same). */
class Pose(f: FloatArray) {
    val w: Float; val h: Float
    /** one step to the right / up on the face, as it looks in the picture (shorter when the face is turned) */
    val rx: Float; val ry: Float; val rz: Float
    val ux: Float; val uy: Float
    /** the same directions with the full length 1 in the picture */
    val rux: Float; val ruy: Float; val uux: Float; val uuy: Float
    /** middle of the whole face, hairline to chin */
    val cx: Float; val cy: Float
    init {
        fun d(a: Int, b: Int, k: Int) = f[3 * a + k] - f[3 * b + k]
        val wx = d(454, 234, 0); val wy = d(454, 234, 1); val wz = d(454, 234, 2)
        w = max(1f, sqrt(wx * wx + wy * wy + wz * wz))
        rx = wx / w; ry = wy / w; rz = wz / w
        val hx = d(10, 152, 0); val hy = d(10, 152, 1); val hz = d(10, 152, 2)
        h = max(1f, sqrt(hx * hx + hy * hy + hz * hz))
        ux = hx / h; uy = hy / h
        val ul = max(1e-3f, hypot(ux, uy)); uux = ux / ul; uuy = uy / ul
        // sideways = the up direction turned by a quarter (steady, also when the face is turned far)
        val s = if (-uuy * wx + uux * wy >= 0) 1f else -1f
        rux = -uuy * s; ruy = uux * s
        cx = (f[30] + f[456]) / 2f; cy = (f[31] + f[457]) / 2f
    }
    /** 1 = the ear on this side of the PICTURE can be seen, 0 = it is turned away */
    fun earSeen(left: Boolean): Float { val t = if (left) -rz else rz; return 1f - smooth01((t - .22f) / .24f) }
}

fun smooth01(t: Float): Float { val x = t.coerceIn(0f, 1f); return x * x * (3f - 2f * x) }

object FaceGeometry {
    private val SIDES = floatArrayOf(-1f, 1f)
    private val VARY = floatArrayOf(.2f, -.7f, .9f, -.3f, .5f, -1f, .1f, .7f, -.5f, 1f, -.2f)
    private fun FloatArray.px(i: Int) = this[3 * i]
    private fun FloatArray.py(i: Int) = this[3 * i + 1]

    /** A smooth line through face points: [sub] steps between two points. Result: x, y pairs. */
    fun curve(f: FloatArray, idx: IntArray, sub: Int, closed: Boolean): FloatArray {
        val m = idx.size
        val count = if (closed) m * sub else (m - 1) * sub + 1
        val out = FloatArray(count * 2)
        fun at(i: Int): Int = if (closed) idx[((i % m) + m) % m] else idx[i.coerceIn(0, m - 1)]
        for (k in 0 until count) {
            val i = k / sub; val t = (k % sub) / sub.toFloat()
            val a = at(i - 1); val b = at(i); val c = at(i + 1); val d = at(i + 2)
            out[2 * k] = catmull(f.px(a), f.px(b), f.px(c), f.px(d), t)
            out[2 * k + 1] = catmull(f.py(a), f.py(b), f.py(c), f.py(d), t)
        }
        return out
    }

    private fun catmull(a: Float, b: Float, c: Float, d: Float, t: Float): Float =
        .5f * (2f * b + (c - a) * t + (2f * a - 5f * b + 4f * c - d) * t * t + (3f * b - a - 3f * c + d) * t * t * t)

    /** The lips, without the open mouth. Soft edges. */
    fun lips(f: FloatArray, out: Tris) {
        val w = Pose(f).w
        val o = curve(f, FaceIdx.lipsOut, 4, true); val i = curve(f, FaceIdx.lipsIn, 4, true)
        val m = o.size / 2
        val e0 = FloatArray(2 * m); val e1 = FloatArray(2 * m); val e2 = FloatArray(2 * m); val e3 = FloatArray(2 * m)
        val zero = FloatArray(m); val one = FloatArray(m) { 1f }
        for (k in 0 until m) {
            val dx = o[2 * k] - i[2 * k]; val dy = o[2 * k + 1] - i[2 * k + 1]
            val len = max(1e-3f, hypot(dx, dy)); val nx = dx / len; val ny = dy / len
            val a = w * .007f; val b = min(len * .40f, w * .014f); val c = min(len * .25f, w * .008f); val d = min(len * .20f, w * .004f)
            e0[2 * k] = o[2 * k] + nx * a; e0[2 * k + 1] = o[2 * k + 1] + ny * a
            e1[2 * k] = o[2 * k] - nx * b; e1[2 * k + 1] = o[2 * k + 1] - ny * b
            e2[2 * k] = i[2 * k] + nx * c; e2[2 * k + 1] = i[2 * k + 1] + ny * c
            e3[2 * k] = i[2 * k] - nx * d; e3[2 * k + 1] = i[2 * k + 1] - ny * d
        }
        out.band(e0, zero, e1, one, true); out.band(e1, one, e2, one, true); out.band(e2, one, e3, zero, true)
    }

    private class Eye(f: FloatArray, val pose: Pose, right: Boolean) {
        val up = curve(f, if (right) FaceIdx.upR else FaceIdx.upL, 5, false)          // outer corner first
        val lo = curve(f, if (right) FaceIdx.loR else FaceIdx.loL, 5, false)
        val m = up.size / 2
        val width = max(1f, hypot(up[0] - up[2 * m - 2], up[1] - up[2 * m - 1]))
        /** away from the nose, along the eye */
        val ox = (up[0] - up[2 * m - 2]) / width; val oy = (up[1] - up[2 * m - 1]) / width
        /** up, standing on the eye line */
        val nx: Float; val ny: Float
        /** 0 = shut, 1 = wide open */
        val open: Float
        init {
            val s = if (-oy * pose.uux + ox * pose.uuy >= 0) 1f else -1f
            nx = -oy * s; ny = ox * s
            val mid = m / 2
            open = smooth01((hypot(up[2 * mid] - lo[2 * mid], up[2 * mid + 1] - lo[2 * mid + 1]) / width - .05f) / .14f)
        }
    }

    /** Eyeliner on the upper lid, with a wing at the outer corner. [strength] thickness, [wing] length of the wing (0..1). */
    fun liner(f: FloatArray, strength: Float, wing: Float, out: Tris) {
        if (strength <= 0f) return
        val pose = Pose(f); val w = pose.w
        for (right in booleanArrayOf(true, false)) {
            val e = Eye(f, pose, right)
            val wingSteps = if (wing > 0f) 8 else 0
            val n = e.m + wingSteps
            val r0 = FloatArray(2 * n); val r1 = FloatArray(2 * n); val r2 = FloatArray(2 * n); val r3 = FloatArray(2 * n)
            val zero = FloatArray(n); val one = FloatArray(n)
            val fe = w * .0036f
            val outerT = w * (.0035f + .0125f * strength)
            val len = w * .062f * wing
            // up and outwards, about 28 degrees
            val dx = e.ox * .86f + e.nx * .50f; val dy = e.oy * .86f + e.ny * .50f
            for (k in 0 until n) {
                val x: Float; val y: Float; val t: Float; val a: Float
                if (k < e.m) {                                    // inner corner -> outer corner
                    val j = e.m - 1 - k; val s = k / (e.m - 1f)
                    x = e.up[2 * j]; y = e.up[2 * j + 1]
                    t = w * .0018f + (outerT - w * .0018f) * s * s.coerceAtLeast(.25f)
                    a = smooth01(s / .16f + .10f)
                } else {
                    val q = (k - e.m + 1f) / wingSteps
                    x = e.up[0] + dx * len * q; y = e.up[1] + dy * len * q
                    t = outerT * (1f - q) * (1f - .25f * q); a = 1f - .35f * q * q
                }
                val c = if (k < e.m) 1f else 1f - .7f * ((k - e.m + 1f) / wingSteps)
                r0[2 * k] = x - e.nx * fe * c; r0[2 * k + 1] = y - e.ny * fe * c
                r1[2 * k] = x; r1[2 * k + 1] = y
                r2[2 * k] = x + e.nx * t; r2[2 * k + 1] = y + e.ny * t
                r3[2 * k] = x + e.nx * (t + fe * c); r3[2 * k + 1] = y + e.ny * (t + fe * c)
                one[k] = a
            }
            out.band(r0, zero, r1, one, false); out.band(r1, one, r2, one, false); out.band(r2, one, r3, zero, false)
        }
    }

    /** Kajal: a soft dark line under the eye. */
    fun kajal(f: FloatArray, strength: Float, out: Tris) {
        if (strength <= 0f) return
        val pose = Pose(f); val w = pose.w
        for (right in booleanArrayOf(true, false)) {
            val e = Eye(f, pose, right); val n = e.lo.size / 2
            val r0 = FloatArray(2 * n); val r1 = FloatArray(2 * n); val r2 = FloatArray(2 * n); val r3 = FloatArray(2 * n)
            val zero = FloatArray(n); val a1 = FloatArray(n); val a2 = FloatArray(n)
            for (k in 0 until n) {
                val s = k / (n - 1f)                               // 0 = outer corner
                val fade = smooth01(s / .06f + .35f) * smooth01((1f - s) / .10f + .25f)
                val x = e.lo[2 * k]; val y = e.lo[2 * k + 1]
                val th = w * (.0022f + .0040f * strength) * (.75f + .25f * (1f - s))
                fun put(r: FloatArray, down: Float) { r[2 * k] = x - e.nx * down; r[2 * k + 1] = y - e.ny * down }
                put(r0, -w * .0028f); put(r1, w * .0008f); put(r2, w * .0008f + th); put(r3, w * .0008f + th + w * (.004f + .009f * strength))
                a1[k] = fade; a2[k] = fade * .72f
            }
            out.band(r0, zero, r1, a1, false); out.band(r1, a1, r2, a2, false); out.band(r2, a2, r3, zero, false)
        }
    }

    /** Upper lashes. They fade away while the eye is shut. */
    fun lashes(f: FloatArray, strength: Float, out: Tris) {
        if (strength <= 0f) return
        val pose = Pose(f); val w = pose.w; val count = 15
        for (right in booleanArrayOf(true, false)) {
            val e = Eye(f, pose, right); val vis = e.open
            if (vis <= .02f) continue
            for (i in 0 until count) {
                val s = .01f + .80f * i / (count - 1f) + VARY[i % VARY.size] * .012f    // from the outer corner inwards
                val k = s * (e.m - 1); val j = k.toInt().coerceAtMost(e.m - 2); val t = k - j
                val x = e.up[2 * j] + (e.up[2 * j + 2] - e.up[2 * j]) * t; val y = e.up[2 * j + 1] + (e.up[2 * j + 3] - e.up[2 * j + 1]) * t
                val lean = 1.55f * (1f - s) - .30f + VARY[(i + 3) % VARY.size] * .10f       // outer lashes lean outwards, inner ones a little inwards
                val dl = hypot(1f, lean); val dx = (e.nx + e.ox * lean) / dl; val dy = (e.ny + e.oy * lean) / dl
                val len = w * .044f * (.45f + .55f * strength) * (.34f + .66f * smooth01((1f - s) * 1.25f)) * (1f + VARY[(i * 2 + 1) % VARY.size] * .16f)
                val hw = w * .0018f * (.7f + .3f * strength)
                // three steps, curling up
                var px = x + e.nx * w * .001f; var py = y + e.ny * w * .001f; var pw = hw; var pa = .95f * vis
                for (q in 1..4) {
                    val g = q / 4f
                    val cx = x + dx * len * g + e.nx * len * .42f * g * g; val cy = y + dy * len * g + e.ny * len * .42f * g * g
                    val vx = cx - px; val vy = cy - py; val vl = max(1e-3f, hypot(vx, vy)); val sx = -vy / vl; val sy = vx / vl
                    val cw = hw * (1f - g) + w * .0003f; val ca = .95f * vis * (1f - .35f * g)
                    // finer than a pixel: the line keeps its width and gets lighter instead, and both sides are soft
                    val w0 = max(pw, .55f) + .65f; val w1 = max(cw, .55f) + .65f
                    val a0 = pa * min(1f, .35f + pw / .75f); val a1 = ca * min(1f, .35f + cw / .75f)
                    for (side in SIDES) {
                        out.tri(px, py, a0, px + sx * w0 * side, py + sy * w0 * side, 0f, cx, cy, a1)
                        out.tri(px + sx * w0 * side, py + sy * w0 * side, 0f, cx + sx * w1 * side, cy + sy * w1 * side, 0f, cx, cy, a1)
                    }
                    px = cx; py = cy; pw = cw; pa = ca
                }
            }
        }
    }

    /** Eye shadow: full on the lid, gone below the eyebrow. */
    fun shadow(f: FloatArray, out: Tris) {
        val pose = Pose(f); val w = pose.w
        for (right in booleanArrayOf(true, false)) {
            val lid = curve(f, if (right) FaceIdx.upR else FaceIdx.upL, 3, false)
            val cr = curve(f, if (right) FaceIdx.creaseR else FaceIdx.creaseL, 3, false)
            val orb = curve(f, if (right) FaceIdx.orbR else FaceIdx.orbL, 3, false)
            val e = Eye(f, pose, right); val n = lid.size / 2 + 1
            fun ext(src: FloatArray, outw: Float, upw: Float): FloatArray {     // one more column outside the outer corner
                val r = FloatArray(2 * n); r[0] = src[0] + e.ox * w * outw + e.nx * w * upw; r[1] = src[1] + e.oy * w * outw + e.ny * w * upw
                System.arraycopy(src, 0, r, 2, src.size); return r
            }
            val a = ext(lid, .045f, .014f); val b = ext(cr, .050f, .026f); val c = ext(orb, .040f, .036f)
            // the shadow ends halfway to the eyebrow
            for (k in 0 until 2 * n) c[k] = b[k] + (c[k] - b[k]) * .98f
            val zero = FloatArray(n); val aa = FloatArray(n); val ab = FloatArray(n)
            for (k in 0 until n) {
                val s = k / (n - 1f); val fade = if (k == 0) 0f else smooth01((1f - s) / .30f + .12f)
                aa[k] = fade; ab[k] = fade * .60f
            }
            val mid = FloatArray(2 * n) { b[it] + (c[it] - b[it]) * .46f }; val am = FloatArray(n) { ab[it] * .52f }
            out.band(a, aa, b, ab, false); out.band(b, ab, mid, am, false); out.band(mid, am, c, zero, false)
        }
    }

    /** Blush on both cheeks, lifted towards the temples. The cheek that is turned away gets less. */
    fun blush(f: FloatArray, out: Tris) {
        val p = Pose(f)
        for (left in booleanArrayOf(true, false)) {
            val ids = if (left) intArrayOf(50, 205, 117, 50) else intArrayOf(280, 425, 346, 280)
            var x = 0f; var y = 0f; for (i in ids) { x += f.px(i); y += f.py(i) }; x /= ids.size; y /= ids.size
            val s = if (left) -1f else 1f
            val far = if (left) -p.rz else p.rz                   // > 0: this cheek is further away
            val k = 1f - smooth01((far - .15f) / .55f)
            if (k <= .02f) continue
            val c = .90f; val n = .42f                             // about 25 degrees up, outwards
            val ax = (p.rx * s * c + p.ux * n) * p.w * .235f; val ay = (p.ry * s * c + p.uy * n) * p.w * .235f
            val bx = (-p.rx * s * n + p.ux * c) * p.w * .150f; val by = (-p.ry * s * n + p.uy * c) * p.w * .150f
            out.spot(x + (p.rx * s) * p.w * .012f, y + (p.ry * s) * p.w * .012f, ax, ay, bx, by, k)
        }
    }

    /** Light on the cheekbones, the nose and above the lips. */
    fun glow(f: FloatArray, out: Tris) {
        val p = Pose(f); val w = p.w
        for (left in booleanArrayOf(true, false)) {
            val i = if (left) 117 else 346; val s = if (left) -1f else 1f
            val far = if (left) -p.rz else p.rz; val k = 1f - smooth01((far - .10f) / .40f)
            val ax = (p.rx * s * .88f + p.ux * .47f) * w * .085f; val ay = (p.ry * s * .88f + p.uy * .47f) * w * .085f
            val bx = (-p.rx * s * .47f + p.ux * .88f) * w * .036f; val by = (-p.ry * s * .47f + p.uy * .88f) * w * .036f
            out.spot(f.px(i) + p.rx * s * w * .010f - p.ux * w * .012f, f.py(i) + p.ry * s * w * .010f - p.uy * w * .012f, ax, ay, bx, by, k * .8f)
        }
        out.spot(f.px(195), f.py(195), p.rx * w * .017f, p.ry * w * .017f, p.ux * w * .085f, p.uy * w * .085f, .85f)
        out.spot(f.px(4) + p.ux * w * .012f, f.py(4) + p.uy * w * .012f, p.rx * w * .022f, p.ry * w * .022f, p.ux * w * .020f, p.uy * w * .020f, .7f)
        out.spot(f.px(0) + p.ux * w * .014f, f.py(0) + p.uy * w * .014f, p.rx * w * .035f, p.ry * w * .035f, p.ux * w * .010f, p.uy * w * .010f, .6f)
    }

    // ---------------------------------------------------------------- the filters

    /** a usual skin tone, until the real one is known */
    val TONE = floatArrayOf(.72f, .56f, .47f)
    private val TONE_AT = intArrayOf(50, 280, 101, 330, 151, 108, 337, 205, 425, 4, 6, 117, 346, 69, 299)

    /** The tone of this skin: the middle one of 15 places on the face, so shine, shadow and hair do not count. [at] = colour of a pixel (0xRRGGBB), or -1 outside. */
    fun tone(f: FloatArray, at: (Int, Int) -> Int): FloatArray? {
        val list = ArrayList<FloatArray>()
        for (i in TONE_AT) {
            var r = 0f; var g = 0f; var b = 0f; var n = 0; val x = f.px(i).toInt(); val y = f.py(i).toInt()
            for (dy in -1..1) for (dx in -1..1) { val c = at(x + dx, y + dy); if (c != -1) { r += (c shr 16) and 255; g += (c shr 8) and 255; b += c and 255; n++ } }
            if (n > 0) list += floatArrayOf(r / n / 255f, g / n / 255f, b / n / 255f)
        }
        if (list.size < 6) return null
        list.sortBy { .299f * it[0] + .587f * it[1] + .114f * it[2] }
        val m = list.size / 2; val part = list.subList((m - 2).coerceAtLeast(0), (m + 4).coerceAtMost(list.size))
        return FloatArray(3) { k -> (part.sumOf { it[k].toDouble() } / part.size).toFloat() }
    }

    /** The face up to the hairline and a little to the sides (the skin test of the drawing program leaves out hair and beard). */
    fun wholeFace(f: FloatArray, out: Tris) {
        val p = Pose(f); val o = curve(f, FaceIdx.oval, 2, true); val r2 = max(1e-3f, p.rx * p.rx + p.ry * p.ry); val u2 = max(1e-3f, p.ux * p.ux + p.uy * p.uy)
        for (i in 0 until o.size / 2) {
            val dx = o[2 * i] - p.cx; val dy = o[2 * i + 1] - p.cy; val up = (dx * p.ux + dy * p.uy) / u2 / p.h; val side = (dx * p.rx + dy * p.ry) / r2 / p.w
            val a = ((up - .05f) / .45f).coerceIn(0f, 1f) * .30f * p.h; val b = side * .10f * p.w
            o[2 * i] += p.ux * a + p.rx * b; o[2 * i + 1] += p.uy * a + p.ry * b
        }
        out.fan(o, 1f)
    }

    fun neck(f: FloatArray, out: Tris) {
        val p = Pose(f); out.spot(p.cx - p.ux * p.h * .62f, p.cy - p.uy * p.h * .62f, p.rx * p.w * .56f, p.ry * p.w * .56f, p.ux * p.h * .40f, p.uy * p.h * .40f, 1f)
    }

    private fun ring(f: FloatArray, a: IntArray, b: IntArray, sub: Int, grow: Float): FloatArray {
        val u = curve(f, a, sub, false); val l = curve(f, b, sub, false); val n = u.size / 2; val r = FloatArray(4 * n); System.arraycopy(u, 0, r, 0, 2 * n)
        for (k in 0 until n) { r[2 * n + 2 * k] = l[2 * (n - 1 - k)]; r[2 * n + 2 * k + 1] = l[2 * (n - 1 - k) + 1] }
        return grown(r, grow)
    }

    /** eyes, eyebrows and lips: no skin */
    fun features(f: FloatArray, out: Tris) {
        val w = Pose(f).w
        out.fan(ring(f, FaceIdx.upR, FaceIdx.loR, 2, w * .004f), 1f); out.fan(ring(f, FaceIdx.upL, FaceIdx.loL, 2, w * .004f), 1f)
        out.fan(ring(f, FaceIdx.browUpR, FaceIdx.browLoR, 2, w * .012f), 1f); out.fan(ring(f, FaceIdx.browUpL, FaceIdx.browLoL, 2, w * .012f), 1f)
        out.fan(grown(curve(f, FaceIdx.lipsOut, 2, true), w * .012f), 1f)
    }

    /** inside of the open eyes, soft at the lids */
    fun eyes(f: FloatArray, out: Tris) {
        val w = Pose(f).w
        for ((a, b) in listOf(FaceIdx.upR to FaceIdx.loR, FaceIdx.upL to FaceIdx.loL)) {
            val i = ring(f, a, b, 3, -w * .004f); val o = ring(f, a, b, 3, w * .003f); val n = i.size / 2
            out.fan(i, 1f); out.band(i, FloatArray(n) { 1f }, o, FloatArray(n), true)
        }
    }

    /** the places under the eyes where tiredness shows */
    fun underEyes(f: FloatArray, out: Tris) {
        val p = Pose(f)
        for ((ids, s) in listOf(FaceIdx.underR to -1f, FaceIdx.underL to 1f)) {
            var x = 0f; var y = 0f; for (k in 2..6) { x += f.px(ids[k]) / 5f; y += f.py(ids[k]) / 5f }
            out.spot(x - p.ux * p.w * .030f + p.rx * s * p.w * .004f, y - p.uy * p.w * .030f + p.ry * s * p.w * .004f, p.rx * p.w * .115f, p.ry * p.w * .115f, p.ux * p.w * .052f, p.uy * p.w * .052f, .9f)
        }
    }

    /** the whole head with the hair */
    fun head(f: FloatArray, out: Tris) {
        val p = Pose(f); val cx = p.cx + p.uux * p.h * .16f; val cy = p.cy + p.uuy * p.h * .16f; val n = 40; val o = FloatArray(2 * n)
        for (i in 0 until n) { val t = 2 * PI * i / n; val c = cos(t).toFloat() * p.w * .80f; val s = sin(t).toFloat() * p.h * .86f; o[2 * i] = cx + p.rux * c + p.uux * s; o[2 * i + 1] = cy + p.ruy * c + p.uuy * s }
        out.fan(o, 1f)
    }

    /** A flower over one ear ([left] = on the left side of the PICTURE). [size] 0..1 while it grows. */
    fun flower(f: FloatArray, aspect: Float, left: Boolean, size: Float = 1f): Quad {
        val p = Pose(f); val s = if (left) -1f else 1f; val a1 = if (left) 127 else 356; val a2 = if (left) 162 else 389
        val x = f.px(a1) * .5f + f.px(a2) * .5f; val y = f.py(a1) * .5f + f.py(a2) * .5f; val h = p.w * .44f * size.coerceAtLeast(.001f); val a = .20f * s
        val rx = p.rux * cos(a) - p.uux * sin(a); val ry = p.ruy * cos(a) - p.uuy * sin(a); val dx = -p.uux * cos(a) - p.rux * sin(a); val dy = -p.uuy * cos(a) - p.ruy * sin(a)
        val away = if (left) -p.rz else p.rz; val turned = 1f - .30f * smooth01((away - .10f) / .50f); val out = p.w * (.055f + .10f * smooth01(away / .20f))
        // the right one is the same flower seen in a mirror
        return quad(x + s * p.rux * out + p.uux * p.w * .07f, y + s * p.ruy * out + p.uuy * p.w * .07f, -s * rx * turned, -s * ry * turned, dx, dy, h * aspect, h, .5f, .5f, 1f)
    }

    /** Glasses as a curved strip in front of the eyes, so they turn with the head. Corners of a strip: x, y, u, v. */
    fun glasses(f: FloatArray, aspect: Float, cols: Int = 16): FloatArray {
        val p = Pose(f)
        fun mid(k: Int) = (f[3 * 33 + k] + f[3 * 133 + k] + f[3 * 263 + k] + f[3 * 362 + k]) / 4f
        // right and up on the face in space, and forward (towards the camera = smaller z)
        val hx = f.px(10) - f.px(152); val hy = f.py(10) - f.py(152); val hz = f[32] - f[3 * 152 + 2]
        val r = floatArrayOf(p.rx, p.ry, p.rz); val u = floatArrayOf(hx / p.h, hy / p.h, hz / p.h)
        var n = floatArrayOf(r[1] * u[2] - r[2] * u[1], r[2] * u[0] - r[0] * u[2], r[0] * u[1] - r[1] * u[0]); if (n[2] > 0f) n = floatArrayOf(-n[0], -n[1], -n[2])
        val w = p.w * 1.15f; val h = w / aspect; val front = p.w * .085f; val out = FloatArray(8 * (cols + 1))
        val cx = mid(0) - p.ux * p.w * .012f; val cy = mid(1) - p.uy * p.w * .012f
        for (i in 0..cols) for (j in 0..1) {
            val s = i / cols.toFloat() - .5f; val x = s * w; val y = (.5f - j) * h; val z = front - .42f * x * x / p.w
            val deep = r[2] * x + u[2] * y + n[2] * z; val near = 1f - .16f * (deep - n[2] * front) / p.w                // a little bigger where it is nearer
            val o = 8 * i + 4 * j
            out[o] = cx + (r[0] * x + u[0] * y + n[0] * z) * near; out[o + 1] = cy + (r[1] * x + u[1] * y + n[1] * z) * near; out[o + 2] = i / cols.toFloat(); out[o + 3] = j.toFloat()
        }
        return out
    }

    /** the same shape, every point moved away from the middle by [d] */
    fun grown(line: FloatArray, d: Float): FloatArray {
        val m = line.size / 2; var cx = 0f; var cy = 0f
        for (i in 0 until m) { cx += line[2 * i]; cy += line[2 * i + 1] }
        cx /= m; cy /= m
        return FloatArray(line.size).also { r ->
            for (i in 0 until m) {
                val x = line[2 * i] - cx; val y = line[2 * i + 1] - cy; val l = max(1e-3f, hypot(x, y))
                r[2 * i] = line[2 * i] + x / l * d; r[2 * i + 1] = line[2 * i + 1] + y / l * d
            }
        }
    }

    // ---------------------------------------------------------------- hiding

    /** The part of the picture that must be hidden: middle, the two half axes. Bigger than the face: hairline, chin and cheeks are inside. */
    class Cover(val cx: Float, val cy: Float, val ax: Float, val ay: Float, val bx: Float, val by: Float) {
        val a: Float get() = hypot(ax, ay)
        val b: Float get() = hypot(bx, by)
        fun grown(k: Float) = Cover(cx, cy, ax * k, ay * k, bx * k, by * k)
        /** is this point inside? (the soft edge is outside) */
        fun holds(x: Float, y: Float): Boolean {
            val dx = x - cx; val dy = y - cy; val u = (dx * ax + dy * ay) / (a * a); val v = (dx * bx + dy * by) / (b * b)
            return u * u + v * v <= 1f
        }
    }

    fun cover(f: FloatArray): Cover {
        val p = Pose(f)
        // the real points decide, so a wide laugh or a turned head stays inside as well
        var ex = 0f; var ey0 = 0f; var ey1 = 0f
        for (i in FaceIdx.oval) {
            val dx = f.px(i) - p.cx; val dy = f.py(i) - p.cy
            ex = max(ex, abs(dx * p.rux + dy * p.ruy)); val v = dx * p.uux + dy * p.uuy
            ey0 = min(ey0, v); ey1 = max(ey1, v)
        }
        val a = max(ex * 1.32f, p.w * .56f)
        val top = ey1 * 1.42f; val bottom = -ey0 * 1.20f
        val b = (top + bottom) / 2f; val shift = (top - bottom) / 2f
        return Cover(p.cx + p.uux * shift, p.cy + p.uuy * shift, p.rux * a, p.ruy * a, p.uux * b, p.uuy * b)
    }

    /** The cover as triangles: full inside, soft (or [hard]) at the edge. */
    fun coverTris(c: Cover, hard: Boolean, out: Tris, seg: Int = 48) {
        val edge = if (hard) 1.015f else 1.16f
        for (i in 0 until seg) {
            val s = 2.0 * PI * i / seg; val t = 2.0 * PI * (i + 1) / seg
            fun x(q: Double, k: Float) = c.cx + (c.ax * cos(q).toFloat() + c.bx * sin(q).toFloat()) * k
            fun y(q: Double, k: Float) = c.cy + (c.ay * cos(q).toFloat() + c.by * sin(q).toFloat()) * k
            out.tri(c.cx, c.cy, 1f, x(s, 1f), y(s, 1f), 1f, x(t, 1f), y(t, 1f), 1f)
            out.tri(x(s, 1f), y(s, 1f), 1f, x(s, edge), y(s, edge), 0f, x(t, 1f), y(t, 1f), 1f)
            out.tri(x(t, 1f), y(t, 1f), 1f, x(s, edge), y(s, edge), 0f, x(t, edge), y(t, edge), 0f)
        }
    }

    // ---------------------------------------------------------------- jewellery and masks: four corners of a picture

    /** Corner points of a picture: top left, top right, bottom left, bottom right (x, y pairs), and how much it can be seen. */
    class Quad(val p: FloatArray, val alpha: Float)

    private fun quad(ox: Float, oy: Float, rx: Float, ry: Float, dx: Float, dy: Float, w: Float, h: Float, ax: Float, ay: Float, alpha: Float): Quad {
        // (ax, ay) = the place inside the picture (0..1) that sits on (ox, oy); r = right, d = down
        fun c(u: Float, v: Float, k: Int) = if (k == 0) ox + rx * (u - ax) * w + dx * (v - ay) * h else oy + ry * (u - ax) * w + dy * (v - ay) * h
        return Quad(floatArrayOf(c(0f, 0f, 0), c(0f, 0f, 1), c(1f, 0f, 0), c(1f, 0f, 1), c(0f, 1f, 0), c(0f, 1f, 1), c(1f, 1f, 0), c(1f, 1f, 1)), alpha)
    }

    /** Tikka: the pendant lies on the upper forehead, the chain goes up into the hair. [aspect] = width / height of the picture. */
    fun tikka(f: FloatArray, aspect: Float): Quad {
        val p = Pose(f); val x = f.px(10) + (f.px(151) - f.px(10)) * .50f; val y = f.py(10) + (f.py(151) - f.py(10)) * .50f
        val h = p.h * .36f; val seen = 1f - smooth01((abs(p.rz) - .55f) / .25f)
        return quad(x, y, p.rx, p.ry, -p.ux, -p.uy, h * aspect, h, .5f, .74f, seen)
    }

    /** Where the ear lobe is. */
    fun lobe(f: FloatArray, left: Boolean): FloatArray {
        val p = Pose(f); val a = if (left) 93 else 323; val b = if (left) 132 else 361; val s = if (left) -1f else 1f
        return floatArrayOf(f.px(a) + (f.px(b) - f.px(a)) * .40f + p.rx * s * p.w * .030f, f.py(a) + (f.py(b) - f.py(a)) * .40f + p.ry * s * p.w * .030f)
    }

    /** An earring hangs straight down (whatever the head does) and swings by [angle] radians. */
    fun earring(f: FloatArray, left: Boolean, angle: Float, aspect: Float): Quad {
        val p = Pose(f); val l = lobe(f, left); val h = p.h * .345f
        val s = sin(angle); val c = cos(angle)
        return quad(l[0], l[1], (if (left) 1f else -1f) * c, (if (left) 1f else -1f) * -s, s, c, h * aspect, h, .5f, .035f, p.earSeen(left))
    }

    /** Nose ring on the person's right nostril (left in the picture). */
    fun nath(f: FloatArray, aspect: Float): Quad {
        val p = Pose(f); val h = p.w * .122f
        return quad(f.px(64) + p.rx * p.w * .012f + p.ux * p.w * .012f, f.py(64) + p.ry * p.w * .012f + p.uy * p.w * .012f, p.rux, p.ruy, -p.uux, -p.uuy, h * aspect, h, .60f, .10f, 1f - smooth01((-p.rz - .12f) / .25f))
    }

    /** A mask over the whole face. */
    fun mask(f: FloatArray, aspect: Float, scale: Float): Quad {
        val p = Pose(f); val c = cover(f); val h = c.b * 2f * scale
        // a turned head: the mask gets a little narrower, but never as narrow as the face
        val k = .72f + .28f * hypot(p.rx, p.ry)
        return quad(c.cx, c.cy, p.rux * k, p.ruy * k, -p.uux, -p.uuy, h * aspect, h, .5f, .5f, 1f)
    }
}

/** An earring as a little pendulum: it swings when the head moves. */
class Swing {
    var angle = 0f; private set
    private var speed = 0f; private var lx = 0f; private var lv = 0f; private var lt = 0L; private var has = false
    fun step(x: Float, length: Float, timeNs: Long): Float {
        val dt = (timeNs - lt) / 1e9f
        if (!has || dt <= 0f || dt > .3f) { has = true; lx = x; lv = 0f; lt = timeNs; if (dt > .3f || dt < 0f) { angle = 0f; speed = 0f }; return angle }
        val v = (x - lx) / dt; val acc = ((v - lv) / dt / max(8f, length)).coerceIn(-260f, 260f)
        lx = x; lv = v; lt = timeNs
        var left = dt
        while (left > 0f) {
            val h = min(left, .006f); left -= h
            speed += (-105f * sin(angle) - 3.6f * speed - acc * .55f * cos(angle)) * h
            angle = (angle + speed * h).coerceIn(-.85f, .85f)
        }
        return angle
    }
    fun reset() { has = false; angle = 0f; speed = 0f }
}

/** Keeps the points quiet while the face is still and follows at once when it moves. */
class FaceSmoother {
    private var last: FloatArray? = null
    fun reset() { last = null }
    fun next(f: FloatArray): FloatArray {
        val l = last
        if (l == null || l.size != f.size) { last = f.copyOf(); return f }
        val w = Pose(f).w
        // how far did the whole face move?
        var mx = 0f; var my = 0f
        for (i in FaceIdx.oval) { mx += f[3 * i] - l[3 * i]; my += f[3 * i + 1] - l[3 * i + 1] }
        mx /= FaceIdx.oval.size; my /= FaceIdx.oval.size
        if (hypot(mx, my) > w * .35f) { last = f.copyOf(); return f }
        val out = FloatArray(f.size)
        for (i in 0 until f.size / 3) {
            val dx = f[3 * i] - l[3 * i]; val dy = f[3 * i + 1] - l[3 * i + 1]
            val k = (.38f + hypot(dx, dy) / w * 46f).coerceAtMost(1f)
            out[3 * i] = l[3 * i] + dx * k; out[3 * i + 1] = l[3 * i + 1] + dy * k; out[3 * i + 2] = l[3 * i + 2] + (f[3 * i + 2] - l[3 * i + 2]) * max(k, .5f)
        }
        last = out
        return out
    }
}

/** The faces between two looks at the picture: [t] 0 = [a], 1 = [b]. */
fun mixFace(a: FloatArray, b: FloatArray, t: Float): FloatArray {
    if (t <= 0f) return a; if (t >= 1f || a.size != b.size) return b
    return FloatArray(a.size) { a[it] + (b[it] - a[it]) * t }
}

/** Upright pixel (x, y, 1) -> position on the camera buffer in OpenGL (-1..1, y up). [turn] = degrees clockwise that make the buffer upright. Column order. */
fun uprightToGl(turn: Int, bufW: Int, bufH: Int): FloatArray {
    val w = bufW.toFloat(); val h = bufH.toFloat()
    // buffer pixel: bx = a x + b y + c, by = d x + e y + g
    val m = when (((turn % 360) + 360) % 360) {
        90 -> floatArrayOf(0f, 1f, 0f, -1f, 0f, h)
        180 -> floatArrayOf(-1f, 0f, w, 0f, -1f, h)
        270 -> floatArrayOf(0f, -1f, w, 1f, 0f, 0f)
        else -> floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f)
    }
    // gl: X = 2 bx / w - 1, Y = 1 - 2 by / h
    return floatArrayOf(
        2f * m[0] / w, -2f * m[3] / h, 0f,
        2f * m[1] / w, -2f * m[4] / h, 0f,
        2f * m[2] / w - 1f, 1f - 2f * m[5] / h, 1f
    )
}

/** Place on the camera buffer (0..1, y up) -> place in the upright picture (0..1, y down). Column order. */
fun glToUpright(turn: Int): FloatArray = when (((turn % 360) + 360) % 360) {
    90 -> floatArrayOf(0f, 1f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)
    180 -> floatArrayOf(-1f, 0f, 0f, 0f, 1f, 0f, 1f, 0f, 1f)
    270 -> floatArrayOf(0f, -1f, 0f, -1f, 0f, 0f, 1f, 1f, 1f)
    else -> floatArrayOf(1f, 0f, 0f, 0f, -1f, 0f, 0f, 1f, 1f)
}
