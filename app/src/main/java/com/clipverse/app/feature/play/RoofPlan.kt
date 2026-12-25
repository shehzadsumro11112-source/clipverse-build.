package com.clipverse.app.feature.play

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/*
 * One Roof, the sums: where everybody sits, where the camera looks, who speaks when. Places are pixels of a 720 x 1280 picture. The rooms are own 3D
 * pictures in three layers (wall, sofa, table); the numbers here are the ones of the camera they were rendered with, so people sit where they should.
 */

/** Where somebody sits: [x] in metres from the middle, in the front row (on the sofa) or in the back row (behind it). */
class Seat(val x: Float, val front: Boolean)

/** How a guest was recorded: the face in the 720 x 1280 picture, and when the parts begin (milliseconds): smile, message, wave, end. */
class GuestInfo(val face: FaceBox, val parts: LongArray, /** middle colour of the face, 0..1 */ val light: FloatArray = floatArrayOf(.6f, .48f, .42f), val child: Boolean = false) {
    val smile: Long get() = parts[1] - parts[0]; val say: Long get() = parts[2] - parts[1]; val wave: Long get() = parts[3] - parts[2]
    fun json(): JSONObject = JSONObject().put("face", JSONArray(listOf(face.cx.toDouble(), face.cy.toDouble(), face.w.toDouble(), face.h.toDouble()))).put("parts", JSONArray(parts.toList())).put("light", JSONArray(light.map { it.toDouble() })).put("child", child)
    companion object {
        /** numbers from another phone are only used when they make sense */
        fun of(j: JSONObject): GuestInfo? = runCatching {
            val f = j.getJSONArray("face"); val p = j.getJSONArray("parts"); val l = j.optJSONArray("light"); fun n(a: JSONArray, i: Int) = a.getDouble(i).toFloat()
            val face = FaceBox(n(f, 0), n(f, 1), n(f, 2), n(f, 3)); val parts = LongArray(4) { p.getLong(it) }
            require(face.cx in 0f..720f && face.cy in 0f..1280f && face.w in 40f..500f && face.h in 40f..700f); require(parts[0] >= 0 && parts[1] >= parts[0] + 300 && parts[2] >= parts[1] && parts[3] >= parts[2] && parts[3] < 60_000)
            GuestInfo(face, parts, if (l != null && l.length() == 3) FloatArray(3) { n(l, it).coerceIn(.05f, 1f) } else floatArrayOf(.6f, .48f, .42f), j.optBoolean("child"))
        }.getOrNull()
    }
}

/** Where the camera looks: ([x], [y]) comes to the middle of the picture, [zoom] times as large. */
class Cam(val zoom: Float, val x: Float, val y: Float) { fun to(o: Cam, k: Float) = Cam(kotlin.math.exp(mixf(kotlin.math.ln(zoom), kotlin.math.ln(o.zoom), k)), mixf(x, o.x, k), mixf(y, o.y, k)) }

/** A rectangle in the picture: left, top, width, height. */
class Place(val x: Float, val y: Float, val w: Float, val h: Float)

object RoofPlan {
    const val W = 720f; const val H = 1280f
    // the camera of the 3D pictures (metres): distance to the front row, height of the picture there, its upper edge, height of the camera
    private const val D = 3.2f; private const val TALL = 2.9f; private const val TOP = 2.85f; private const val CAMZ = 1.85f
    /** the layers are 10 % larger than the picture, so the camera can move */
    const val OVER = 1.1f
    private const val PX = H / TALL
    const val WALL = 4.95f; const val BACK = 3.75f; const val SOFA = 3.54f; const val FRONT = 3.2f; const val TABLE = 2.4f
    const val MOST = 8

    fun px(x: Float, d: Float) = W / 2 + x * D / d * PX
    fun py(z: Float, d: Float) = (TOP - (CAMZ + (z - CAMZ) * D / d)) * PX

    /** a point of the 3D room (metres: right, away from the front row, up) in the picture */
    fun spot(x: Float, y: Float, z: Float): FloatArray = floatArrayOf(px(x, D + y), py(z, D + y))

    /** seats for [n] people, in the order in which they come: the first ones sit in the middle of the front row */
    fun seats(n: Int): List<Seat> = when (n) {
        0 -> emptyList()
        1 -> listOf(Seat(0f, true))
        2 -> listOf(Seat(-.31f, true), Seat(.31f, true))
        3 -> listOf(Seat(0f, true), Seat(-.56f, true), Seat(.56f, true))
        4 -> listOf(Seat(-.31f, true), Seat(.31f, true), Seat(-.66f, false), Seat(.66f, false))
        5 -> listOf(Seat(0f, true), Seat(-.56f, true), Seat(.56f, true), Seat(-.31f, false), Seat(.31f, false))
        6 -> listOf(Seat(0f, true), Seat(-.56f, true), Seat(.56f, true), Seat(-.62f, false), Seat(0f, false), Seat(.62f, false))
        7 -> listOf(Seat(0f, true), Seat(-.56f, true), Seat(.56f, true), Seat(-.25f, false), Seat(.25f, false), Seat(-.74f, false), Seat(.74f, false))
        else -> listOf(Seat(-.21f, true), Seat(.21f, true), Seat(-.62f, true), Seat(.62f, true), Seat(-.24f, false), Seat(.24f, false), Seat(-.72f, false), Seat(.72f, false))
    }

    /** width of a face, a little larger than in life: faces are what people want to see */
    private const val FACE = .168f
    fun faceAt(s: Seat, child: Boolean = false): FaceBox {
        val d = if (s.front) FRONT else BACK; val z = (if (s.front) 1.19f else 1.62f) - (if (child) .13f else 0f); val w = FACE * D / d * PX * (if (child) .86f else 1f); return FaceBox(px(s.x, d), py(z, d), w, w * 1.3f)
    }
    /** down to here the person must be seen: the edge of the table, or of the sofa for the back row */
    fun edge(s: Seat) = if (s.front) py(.72f, 2.80f) + 26f else py(.98f, SOFA) + 26f

    /** where the guest's whole 720 x 1280 picture lies so that the face is on its seat */
    fun place(g: GuestInfo, s: Seat): Place {
        val f = faceAt(s, g.child); var k = f.w / g.face.w; val need = edge(s) - f.cy; val have = (H - g.face.cy) * k
        // the picture ends too early (the face was very close): a little larger, the rest is filled at the lower edge
        if (have < need) k *= min(1.14f, need / have)
        return Place(f.cx - g.face.cx * k, f.cy - g.face.cy * k, W * k, H * k)
    }

    /** a place in the picture as the camera sees it, for something that is [d] metres away */
    fun seen(p: Place, c: Cam, d: Float): Place {
        // half of the way the camera turns, half of it it walks: near things move more than far ones
        val f = .62f + .38f * D / d; val fx = W / 2 + (c.x - W / 2) * f; val fy = H / 2 + (c.y - H / 2) * f
        return Place(W / 2 + (p.x - fx) * c.zoom, H / 2 + (p.y - fy) * c.zoom, p.w * c.zoom, p.h * c.zoom)
    }
    /** the whole layer of a room */
    val LAYER = Place(-W * (OVER - 1) / 2, -H * (OVER - 1) / 2, W * OVER, H * OVER)

    /** the camera may only look where the room is */
    fun safe(c: Cam): Cam {
        val near = .62f + .38f * D / TABLE; val mx = max(0f, (W * OVER / 2 - W / 2 / c.zoom) / near); val my = max(0f, (H * OVER / 2 - H / 2 / c.zoom) / near)
        return Cam(c.zoom, W / 2 + (c.x - W / 2).coerceIn(-mx, mx), H / 2 + (c.y - H / 2).coerceIn(-my, my))
    }
    val WIDE = Cam(1f, W / 2, H / 2)
    /** all people large in the picture: a small family is seen from nearer */
    fun family(n: Int): Cam = when { n <= 1 -> safe(Cam(1.75f, W / 2, 800f)); n == 2 -> safe(Cam(1.5f, W / 2, 790f)); n == 3 -> safe(Cam(1.22f, W / 2, 720f)); n <= 5 -> safe(Cam(1.06f, W / 2, 660f)); else -> WIDE }
    /** one person, with the neighbours beside */
    fun close(s: Seat): Cam { val f = faceAt(s); val z = if (s.front) 2.0f else 2.2f; return safe(Cam(z, f.cx, f.cy + .11f * H / z)) }
}

/** What one guest does at a moment of the film: which part, and the moment inside the guest's own video (milliseconds). */
class Act(val part: Int, val ms: Long)

/** The film: everybody smiles, then one after the other speaks and the camera goes there, at the end all wave together. */
class RoofTime(val guests: List<GuestInfo>, val seats: List<Seat> = RoofPlan.seats(guests.size)) {
    private val talks: List<Int> = guests.indices.filter { guests[it].say > 600 }
    private val start = FloatArray(guests.size) { -1f }
    /** the moment when all begin to wave */
    val finale: Float
    val total: Float
    init {
        var t = INTRO
        for (i in talks) { t += MOVE; start[i] = t; t += guests[i].say / 1000f + AFTER }
        finale = t + (if (talks.isEmpty()) .4f else MOVE); total = finale + max(2.4f, guests.maxOfOrNull { it.wave }?.div(1000f) ?: 2.4f) + 1.1f
    }
    /** when guest [i] begins to speak; -1 = says nothing */
    fun speaks(i: Int) = start[i]
    /** who is speaking (or is just about to), -1 = nobody */
    fun speaker(t: Float): Int = talks.firstOrNull { t >= start[it] - MOVE * .5f && t < start[it] + guests[it].say / 1000f + AFTER * .5f } ?: -1

    fun act(i: Int, t: Float): Act {
        val g = guests[i]
        if (t >= finale) return Act(2, min(g.parts[2] + ((t - finale) * 1000).toLong(), g.parts[3] - 40).coerceAtLeast(g.parts[2]))
        val s = start[i]
        if (s >= 0 && t >= s && t < s + g.say / 1000f) return Act(1, g.parts[1] + ((t - s) * 1000).toLong())
        // the smile again and again; everybody begins somewhere else, so they do not move together
        val from = if (s >= 0 && t >= s) s + g.say / 1000f else 0f; val long = max(400L, g.smile - 120L); return Act(0, g.parts[0] + (((t - from) * 1000).toLong() + (if (from == 0f) i * 370L else 0L)) % long)
    }

    fun cam(t: Float): Cam {
        val all = RoofPlan.family(guests.size); val wide = RoofPlan.WIDE
        // slow movement all the time: a film, not a photo
        fun breath(c: Cam) = RoofPlan.safe(Cam(c.zoom * (1f + .012f * sin(t * .8f)), c.x + 7f * sin(t * .55f), c.y + 5f * sin(t * .43f + 1f)))
        if (talks.isEmpty() || t < INTRO) return breath(wide.to(all, ease(t / (INTRO + .2f))))
        var was = all
        for (i in talks) {
            val c = RoofPlan.close(seats[i]); val s = start[i]
            if (t < s - MOVE) return breath(was)
            if (t < s) { val k = ease((t - s + MOVE) / MOVE); val m = was.to(c, k); val far = abs(c.x - was.x) / RoofPlan.W; return breath(Cam(m.zoom * (1f - .30f * far * sin(k * 3.1416f)), m.x, m.y)) }
            // while somebody speaks the camera comes a little closer
            val end = s + guests[i].say / 1000f + AFTER; if (t < end) return breath(Cam(c.zoom * (1f + .05f * ((t - s) / 6f).coerceAtMost(1f)), c.x, c.y))
            was = Cam(c.zoom * (1f + .05f * ((end - s) / 6f).coerceAtMost(1f)), c.x, c.y)
        }
        val k = ease((t - (finale - MOVE)) / (MOVE + .35f)); return breath(was.to(all, k).to(wide, .55f * ease((t - finale) / 3f)))
    }

    companion object { const val INTRO = 2.6f; const val MOVE = .95f; const val AFTER = .35f }
}
