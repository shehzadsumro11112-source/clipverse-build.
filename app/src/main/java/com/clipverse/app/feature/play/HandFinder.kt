package com.clipverse.app.feature.play

import android.content.Context
import com.clipverse.app.feature.glam.GlPicture
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** 21 points of a hand in pixels of the picture: 0 = wrist, then four for each finger from its root to its tip (1 thumb, 5 index, 9 middle, 13 ring, 17 little finger). */
class Hand(val x: FloatArray, val y: FloatArray, val z: FloatArray, /** 1 = right hand as the model sees it */ val side: Float) {
    private fun mid(vararg i: Int, f: FloatArray) = i.sumOf { f[it].toDouble() }.toFloat() / i.size
    /** the middle of the palm */
    val px = mid(0, 5, 9, 13, 17, f = x) * .8f + x[9] * .2f; val py = mid(0, 5, 9, 13, 17, f = y) * .8f + y[9] * .2f
    /** wrist to the root of the middle finger, or the width of the palm when the hand points at the camera */
    val size: Float = max(hypot(x[9] - x[0], y[9] - y[0]), 1.45f * hypot(x[17] - x[5], y[17] - y[5]))
    /** the way the fingers' roots lie as seen from the wrist: 0 = up, clockwise */
    val angle: Float = atan2(x[9] - x[0], -(y[9] - y[0]))
    /** 0 = fist, 1 = flat hand: how far the finger tips are away from the wrist */
    val open: Float = run { var s = 0f; for (f in intArrayOf(5, 9, 13, 17)) { val root = hypot(x[f] - x[0], y[f] - y[0]); val tip = hypot(x[f + 3] - x[0], y[f + 3] - y[0]); s += ((tip / max(root, 1f) - .95f) / .85f).coerceIn(0f, 1f) }; s / 4 }
    /** 0 = this finger is straight, 1 = bent (index, middle, ring, little finger) */
    fun bent(i: Int): Float { val f = 5 + 4 * i; val root = hypot(x[f] - x[0], y[f] - y[0]); val tip = hypot(x[f + 3] - x[0], y[f + 3] - y[0]); return 1f - ((tip / max(root, 1f) - 1.12f) / .30f).coerceIn(0f, 1f) }
    /** 1 = the palm looks at the camera, -1 = the back of the hand. The thumb's side tells it together with left / right. */
    val palm: Float = run { val c = (x[5] - x[0]) * (y[17] - y[0]) - (y[5] - y[0]) * (x[17] - x[0]); val s = c / max(size * size, 1f) * 2.6f; (if (side > .5f) -s else s).coerceIn(-1f, 1f) }

    companion object {
        fun mix(a: Hand, b: Hand, k: Float): Hand {
            fun m(p: FloatArray, q: FloatArray) = FloatArray(21) { p[it] + (q[it] - p[it]) * k }
            return Hand(m(a.x, b.x), m(a.y, b.y), m(a.z, b.z), if (k < .5f) a.side else b.side)
        }
    }
}

/** The sums around the two models, without Android, so they can be tested on any computer. */
internal object HandMath {
    const val PALM = 192; const val MARK = 224
    /** a turned square of the picture: middle, size, angle (clockwise) */
    class Region(val cx: Float, val cy: Float, val size: Float, val angle: Float)
    class Palm(val score: Float, val cx: Float, val cy: Float, val w: Float, val h: Float, val pts: FloatArray)

    /** middle of every place the palm model looks at */
    val anchors: FloatArray = run {
        val a = ArrayList<Float>(); for ((stride, n) in listOf(8 to 2, 16 to 6)) { val g = PALM / stride; for (y in 0 until g) for (x in 0 until g) repeat(n) { a += (x + .5f) / g * PALM; a += (y + .5f) / g * PALM } }; a.toFloatArray()
    }

    /** the palms in the answer of the model, best first; [box] = 2016 x 18, [score] = 2016 numbers; in pixels of the 192 x 192 picture */
    fun palms(box: FloatArray, score: FloatArray, least: Float = .55f): List<Palm> {
        val all = ArrayList<Palm>()
        for (i in score.indices) {
            val s = 1f / (1f + exp(-score[i].coerceIn(-80f, 80f))); if (s < least) continue
            val ax = anchors[2 * i]; val ay = anchors[2 * i + 1]; val o = i * 18
            all += Palm(s, box[o] + ax, box[o + 1] + ay, box[o + 2], box[o + 3], FloatArray(14) { box[o + 4 + it] + (if (it % 2 == 0) ax else ay) })
        }
        all.sortByDescending { it.score }; val keep = ArrayList<Palm>()
        for (p in all) if (keep.none { same(it, p) > .3f }) keep += p
        return keep
    }
    private fun same(a: Palm, b: Palm): Float {
        val x = max(0f, min(a.cx + a.w / 2, b.cx + b.w / 2) - max(a.cx - a.w / 2, b.cx - b.w / 2)); val y = max(0f, min(a.cy + a.h / 2, b.cy + b.h / 2) - max(a.cy - a.h / 2, b.cy - b.h / 2)); val i = x * y
        return i / (a.w * a.h + b.w * b.h - i + 1e-6f)
    }
    private fun norm(a: Float): Float { val t = 2 * PI.toFloat(); return a - t * floor((a + PI.toFloat()) / t) }

    /** where the whole hand is, from the palm: wrist (0) to the root of the middle finger (2) is "up" */
    fun region(p: Palm): Region {
        val a = norm((PI / 2).toFloat() - atan2(-(p.pts[5] - p.pts[1]), p.pts[4] - p.pts[0])); val s = max(p.w, p.h)
        return Region(p.cx + .5f * p.h * sin(a), p.cy - .5f * p.h * cos(a), s * 2.6f, a)
    }
    private val INNER = intArrayOf(0, 1, 2, 3, 5, 6, 9, 10, 13, 14, 17, 18)
    /** where the hand will be in the next picture, from its points now */
    fun region(x: FloatArray, y: FloatArray): Region {
        val tx = ((x[5] + x[13]) / 2 + x[9]) / 2; val ty = ((y[5] + y[13]) / 2 + y[9]) / 2; val a = norm((PI / 2).toFloat() - atan2(-(ty - y[0]), tx - x[0]))
        var l = 1e9f; var r = -1e9f; var t = 1e9f; var b = -1e9f; for (i in INNER) { l = min(l, x[i]); r = max(r, x[i]); t = min(t, y[i]); b = max(b, y[i]) }
        val cx = (l + r) / 2; val cy = (t + b) / 2; val ca = cos(-a); val sa = sin(-a); l = 1e9f; r = -1e9f; t = 1e9f; b = -1e9f
        for (i in INNER) { val dx = x[i] - cx; val dy = y[i] - cy; val u = dx * ca - dy * sa; val v = dx * sa + dy * ca; l = min(l, u); r = max(r, u); t = min(t, v); b = max(b, v) }
        val mu = (l + r) / 2; val mv = (t + b) / 2 - .1f * (b - t)
        return Region(cx + mu * cos(a) - mv * sin(a), cy + mu * sin(a) + mv * cos(a), max(r - l, b - t) * 2f, a)
    }
    /** a point of the 224 x 224 picture back into the big one */
    fun back(g: Region, u: Float, v: Float, out: FloatArray) {
        val k = g.size / MARK; val dx = (u - MARK / 2f) * k; val dy = (v - MARK / 2f) * k; out[0] = g.cx + dx * cos(g.angle) - dy * sin(g.angle); out[1] = g.cy + dx * sin(g.angle) + dy * cos(g.angle)
    }
}

/**
 * Finds one hand in every picture, on the phone. Two small models (Google MediaPipe, Apache 2.0): the first finds a palm anywhere, the second
 * finds the 21 points. While a hand is followed only the second one runs, that is quick enough for every picture of the camera.
 */
class HandFinder(ctx: Context) {
    private val app = ctx.applicationContext
    private val work = Executors.newSingleThreadExecutor { Thread(it, "play-hand").apply { priority = Thread.MAX_PRIORITY - 1 } }
    private var palm: Interpreter? = null; private var mark: Interpreter? = null
    @Volatile private var gone = false

    private val palmIn = room(HandMath.PALM); private val markIn = room(HandMath.MARK)
    private fun room(n: Int): ByteBuffer = ByteBuffer.allocateDirect(n * n * 3 * 4).order(ByteOrder.nativeOrder())
    private val box = Array(1) { Array(2016) { FloatArray(18) } }; private val score = Array(1) { Array(2016) { FloatArray(1) } }
    private val pts = Array(1) { FloatArray(63) }; private val sure = Array(1) { FloatArray(1) }; private val side = Array(1) { FloatArray(1) }; private val world = Array(1) { FloatArray(63) }

    /** the place where the hand is looked for next; null = not known, the palm model searches */
    @Volatile private var region: HandMath.Region? = null
    private var turnOf = 0; @Volatile private var misses = 0
    @Volatile var problem: Throwable? = null; private set
    /** milliseconds of the last look (for tests) */
    @Volatile var cost = 0L; private set

    init { work.execute { runCatching { load() }.onFailure { problem = it; android.util.Log.w("HandFinder", "load", it) } } }
    private fun model(name: String): Interpreter {
        val b = app.assets.open("play/$name").use { it.readBytes() }; val d = ByteBuffer.allocateDirect(b.size).order(ByteOrder.nativeOrder()); d.put(b); d.rewind()
        return Interpreter(d, Interpreter.Options().setNumThreads(if (Runtime.getRuntime().availableProcessors() >= 6) 3 else 2))
    }
    private fun load() { palm = model("palm.tflite"); mark = model("hand.tflite") }

    private val table = FloatArray(256) { it / 255f }
    private fun fill(from: ByteBuffer, to: ByteBuffer, n: Int) {
        val f = to.asFloatBuffer(); val row = ByteArray(n * 4); val o = FloatArray(n * 3); f.clear(); from.position(0)
        repeat(n) { from.get(row); for (i in 0 until n) { o[3 * i] = table[row[4 * i].toInt() and 255]; o[3 * i + 1] = table[row[4 * i + 1].toInt() and 255]; o[3 * i + 2] = table[row[4 * i + 2].toInt() and 255] }; f.put(o) }
        to.rewind()
    }

    /** on the engine's thread; [answer] comes from another one */
    fun look(gl: PlayGl, pic: GlPicture, answer: (Hand?) -> Unit) {
        if (gone || problem != null) { answer(null); return }
        val g = region
        if (g != null) {
            val b = gl.cut(pic, g.cx, g.cy, g.size, g.angle, HandMath.MARK)
            run({ answer(null) }) { answer(points(b, g)) }
        } else {
            // the whole picture, its upper part and its lower part take turns: small hands are found too
            val w = pic.w.toFloat(); val h = pic.h.toFloat(); val s: Float; val cy: Float
            when (turnOf++ % 4) { 0 -> { s = w; cy = h * .5f }; 1 -> { s = h; cy = h / 2 }; 2 -> { s = w; cy = w / 2 + h * .06f }; else -> { s = w; cy = h - w / 2 - h * .04f } }
            val b = gl.cut(pic, w / 2, cy, s, 0f, HandMath.PALM)
            run({ answer(null) }) { search(b, w / 2 - s / 2, cy - s / 2, s / HandMath.PALM); answer(null) }
        }
    }
    private fun run(failed: () -> Unit, block: () -> Unit) {
        try { work.execute { if (gone) failed() else try { val t = System.nanoTime(); block(); cost = (System.nanoTime() - t) / 1_000_000 } catch (e: Throwable) { problem = e; android.util.Log.w("HandFinder", "look", e); failed() } } }
        catch (e: java.util.concurrent.RejectedExecutionException) { failed() }
    }

    private fun search(b: ByteBuffer, x0: Float, y0: Float, k: Float) {
        val m = palm ?: return; fill(b, palmIn, HandMath.PALM)
        m.runForMultipleInputsOutputs(arrayOf<Any>(palmIn), mapOf(0 to box, 1 to score))
        val flat = FloatArray(2016 * 18); for (i in 0 until 2016) System.arraycopy(box[0][i], 0, flat, i * 18, 18)
        val p = HandMath.palms(flat, FloatArray(2016) { score[0][it][0] }).maxByOrNull { it.score * kotlin.math.sqrt(max(it.w, 1f)) } ?: return
        val g = HandMath.region(p); region = HandMath.Region(x0 + g.cx * k, y0 + g.cy * k, g.size * k, g.angle); misses = 0
    }

    private fun points(b: ByteBuffer, g: HandMath.Region): Hand? {
        val m = mark ?: return null; fill(b, markIn, HandMath.MARK)
        m.runForMultipleInputsOutputs(arrayOf<Any>(markIn), mapOf(0 to pts, 1 to sure, 2 to side, 3 to world))
        if (sure[0][0] < .5f) { if (++misses >= 2) region = null; return null }
        misses = 0
        val x = FloatArray(21); val y = FloatArray(21); val z = FloatArray(21); val o = FloatArray(2); val p = pts[0]
        for (i in 0 until 21) { HandMath.back(g, p[3 * i], p[3 * i + 1], o); x[i] = o[0]; y[i] = o[1]; z[i] = p[3 * i + 2] * g.size / HandMath.MARK }
        region = HandMath.region(x, y).takeIf { it.size > 24f && it.cx > -200 && it.cx < 920 && it.cy > -200 && it.cy < 1480 }
        return Hand(x, y, z, side[0][0])
    }

    fun close() { gone = true; work.execute { runCatching { palm?.close() }; runCatching { mark?.close() }; palm = null; mark = null }; work.shutdown() }
}
