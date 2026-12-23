package com.clipverse.app.feature.proeditor

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Smart editing tools that run on the phone (no server):
 *  - [MotionTracker]: a text / sticker follows a moving thing in the video (CapCut "Tracking")
 *  - [SubjectReframe]: Auto Reframe 9:16 that keeps the person in the picture (not just a centre crop)
 */

/** Small grey picture of one video frame, for the trackers. */
internal class GrayFrame(val w: Int, val h: Int, val px: IntArray) {
    operator fun get(x: Int, y: Int): Int = px[y * w + x]

    companion object {
        fun of(b: Bitmap, targetW: Int): GrayFrame {
            val scaled = if (b.width == targetW) b else Bitmap.createScaledBitmap(b, targetW, max(8, (b.height * targetW.toFloat() / b.width).roundToInt()), true)
            val w = scaled.width; val h = scaled.height
            val argb = IntArray(w * h)
            scaled.getPixels(argb, 0, w, 0, 0, w, h)
            val g = IntArray(w * h) { i -> val c = argb[i]; ((c shr 16 and 255) * 77 + (c shr 8 and 255) * 150 + (c and 255) * 29) shr 8 }
            if (scaled !== b) scaled.recycle()
            return GrayFrame(w, h, g)
        }
    }
}

/** Frames of a video file at a given source time, small and fast. */
internal class FrameReader(ctx: Context, clip: Clip, private val width: Int) : AutoCloseable {
    private val r = MediaMetadataRetriever().apply { setDataSource(ctx, clip.uri) }
    private val srcW = max(1, clip.width)
    private val srcH = max(1, clip.height)

    fun bitmapAt(srcMs: Long): Bitmap? = runCatching {
        val us = srcMs * 1000L
        if (Build.VERSION.SDK_INT >= 27) {
            val h = max(8, (srcH * width.toFloat() / srcW).roundToInt())
            r.getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST, width, h)
        } else r.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST)
    }.getOrNull()

    fun grayAt(srcMs: Long): GrayFrame? = bitmapAt(srcMs)?.let { b -> GrayFrame.of(b, width).also { b.recycle() } }

    override fun close() { runCatching { r.release() } }
}

/**
 * Maps between the edited picture (the "canvas": what is exported, 0..1 both ways) and a clip's own frame (0..1),
 * for a clip shown with "fill" (centre crop, used when a Ratio is chosen) or the same shape (Original ratio).
 */
internal class CanvasMap(clip: Clip, canvasAspect: Float) {
    private val srcAspect = max(1, clip.width).toFloat() / max(1, clip.height)
    private val fw = if (srcAspect > canvasAspect) canvasAspect / srcAspect else 1f   // share of the frame's width that is seen
    private val fh = if (srcAspect < canvasAspect) srcAspect / canvasAspect else 1f   // share of its height
    fun toFrame(x: Float, y: Float) = (0.5f + (x - 0.5f) * fw) to (0.5f + (y - 0.5f) * fh)
    fun toCanvasDx(dx: Float) = dx / fw
    fun toCanvasDy(dy: Float) = dy / fh
}

object MotionTracker {
    private const val WIDTH = 192          // grey frames are this wide
    private const val STEP_MS = 100L       // 10 checks per second
    private const val MAX_MS = 30_000L

    /**
     * Follows the thing under ([x], [y]) (canvas fractions) from timeline [fromMs] to [toMs].
     * Returns the path as offsets from the start (canvas fractions), one point per check.
     * Works through cuts by starting again on the next clip at the last place.
     */
    suspend fun track(
        ctx: Context, clips: List<Clip>, canvasAspect: Float, fromMs: Long, toMs: Long, x: Float, y: Float,
        onProgress: (Int) -> Unit
    ): List<TrackPt> = withContext(Dispatchers.Default) {
        val end = min(toMs, fromMs + MAX_MS)
        if (end - fromMs < 200L) return@withContext emptyList()
        val out = ArrayList<TrackPt>()
        var cx = x; var cy = y                 // where the thing is now (canvas)
        var t = fromMs
        var readerClip: Clip? = null
        var reader: FrameReader? = null
        var template: IntArray? = null
        var tw = 0; var th = 0
        var lastGray: GrayFrame? = null
        try {
            while (t <= end) {
                ensureActive()
                // which clip is on screen at timeline time t, and where in its file
                var acc = 0L
                var clip: Clip? = null
                var srcMs = 0L
                for (c in clips) {
                    if (t < acc + c.timelineMs) { clip = c; srcMs = c.startMs + ((t - acc) * c.speed).toLong(); break }
                    acc += c.timelineMs
                }
                if (clip == null) break
                if (clip !== readerClip) {
                    reader?.close()
                    reader = FrameReader(ctx, clip, WIDTH)
                    readerClip = clip
                    template = null                 // new shot: take a new picture of the thing
                }
                val g = reader!!.grayAt(srcMs) ?: break
                val map = CanvasMap(clip, canvasAspect)
                val (fx, fy) = map.toFrame(cx, cy)
                if (template == null) {
                    tw = (g.w * 0.14f).roundToInt().coerceIn(12, 40); th = tw
                    template = cut(g, (fx * g.w).roundToInt(), (fy * g.h).roundToInt(), tw, th)
                } else {
                    val px = (fx * g.w).roundToInt(); val py = (fy * g.h).roundToInt()
                    val r = (g.w * 0.10f).roundToInt().coerceIn(6, 24)
                    val best = search(g, template!!, tw, th, px, py, r)
                    if (best != null) {
                        val nfx = best.first.toFloat() / g.w; val nfy = best.second.toFloat() / g.h
                        cx += map.toCanvasDx(nfx - fx); cy += map.toCanvasDy(nfy - fy)
                        cx = cx.coerceIn(0f, 1f); cy = cy.coerceIn(0f, 1f)
                        // slowly refresh the picture of the thing (it turns / changes size), 20 % new each time
                        val fresh = cut(g, best.first, best.second, tw, th)
                        for (i in template!!.indices) template!![i] = (template!![i] * 4 + fresh[i]) / 5
                    }
                }
                lastGray = g
                out += TrackPt(t - fromMs, cx - x, cy - y)
                onProgress((((t - fromMs) * 100) / (end - fromMs).coerceAtLeast(1L)).toInt())
                t += STEP_MS
            }
        } finally {
            reader?.close()
        }
        if (lastGray == null) emptyList() else smooth(out)
    }

    internal fun cut(g: GrayFrame, cx: Int, cy: Int, w: Int, h: Int): IntArray {
        val out = IntArray(w * h)
        for (j in 0 until h) for (i in 0 until w) {
            val x = (cx - w / 2 + i).coerceIn(0, g.w - 1); val y = (cy - h / 2 + j).coerceIn(0, g.h - 1)
            out[j * w + i] = g[x, y]
        }
        return out
    }

    /** Best match of [tpl] around (px, py) within radius r: smallest sum of differences (brightness changes evened out). */
    internal fun search(g: GrayFrame, tpl: IntArray, w: Int, h: Int, px: Int, py: Int, r: Int): Pair<Int, Int>? {
        val tMean = tpl.average().toInt()
        var best = Long.MAX_VALUE; var bx = px; var by = py
        for (dy in -r..r step 2) for (dx in -r..r step 2) {
            val cx = px + dx; val cy = py + dy
            if (cx - w / 2 < 0 || cy - h / 2 < 0 || cx + w / 2 >= g.w || cy + h / 2 >= g.h) continue
            best = scoreAt(g, tpl, w, h, cx, cy, tMean, best).let { s -> if (s < best) { bx = cx; by = cy; s } else best }
        }
        if (best == Long.MAX_VALUE) return null
        // fine search around the best (1 px steps)
        var fbest = best; var fx = bx; var fy = by
        for (dy in -1..1) for (dx in -1..1) {
            val cx = bx + dx; val cy = by + dy
            if (cx - w / 2 < 0 || cy - h / 2 < 0 || cx + w / 2 >= g.w || cy + h / 2 >= g.h) continue
            val s = scoreAt(g, tpl, w, h, cx, cy, tMean, fbest)
            if (s < fbest) { fbest = s; fx = cx; fy = cy }
        }
        // too different: the thing left the picture or is hidden -> stay where it was
        val perPixel = fbest / (w * h)
        return if (perPixel > 40) null else fx to fy
    }

    private fun scoreAt(g: GrayFrame, tpl: IntArray, w: Int, h: Int, cx: Int, cy: Int, tMean: Int, stopAt: Long): Long {
        var mean = 0L
        val x0 = cx - w / 2; val y0 = cy - h / 2
        for (j in 0 until h step 2) for (i in 0 until w step 2) mean += g[x0 + i, y0 + j]
        val m = (mean / (((h + 1) / 2) * ((w + 1) / 2))).toInt()
        var s = 0L
        for (j in 0 until h) {
            val row = (y0 + j) * g.w + x0
            for (i in 0 until w) s += abs((g.px[row + i] - m) - (tpl[j * w + i] - tMean))
            if (s >= stopAt) return s
        }
        return s
    }

    /** Takes out the small shakes: average of each point with its neighbours. */
    private fun smooth(p: List<TrackPt>): List<TrackPt> {
        if (p.size < 5) return p
        return p.mapIndexed { i, pt ->
            val a = max(0, i - 2); val b = min(p.lastIndex, i + 2)
            var sx = 0f; var sy = 0f
            for (k in a..b) { sx += p[k].dx; sy += p[k].dy }
            TrackPt(pt.tMs, sx / (b - a + 1), sy / (b - a + 1))
        }
    }
}

object SubjectReframe {
    private const val STEP_MS = 400L
    private const val WIDTH = 256

    /**
     * Keyframes that move clip [c] sideways so the person stays inside a [cropAspect] (e.g. 9:16) window.
     * Empty when the clip is not wider than the window, or no person is found.
     */
    suspend fun keyframes(ctx: Context, c: Clip, cropAspect: Float, onProgress: (Int) -> Unit = {}): List<ClipKf> = withContext(Dispatchers.Default) {
        val srcAspect = max(1, c.width).toFloat() / max(1, c.height)
        if (srcAspect <= cropAspect * 1.05f) return@withContext emptyList()
        val shown = cropAspect / srcAspect                 // share of the width the window shows
        val limit = (1f - shown) / 2f                       // how far the picture may move before black shows
        val seg = Segmentation.getClient(SelfieSegmenterOptions.Builder().setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE).build())
        val pts = ArrayList<Pair<Long, Float?>>()           // (time from clip start on the timeline, person centre x or null)
        try {
            FrameReader(ctx, c, WIDTH).use { fr ->
                val total = c.timelineMs
                var t = 0L
                while (t <= total) {
                    ensureActive()
                    val b = fr.bitmapAt(c.startMs + (t * c.speed).toLong())
                    var centre: Float? = null
                    if (b != null) {
                        runCatching {
                            val mask = Tasks.await(seg.process(InputImage.fromBitmap(b, 0)))
                            val buf = mask.buffer; buf.rewind()
                            val mw = mask.width; val mh = mask.height
                            var sum = 0.0; var sx = 0.0
                            for (yy in 0 until mh) for (xx in 0 until mw) {
                                val v = buf.float
                                if (v > 0.5f) { sum += v; sx += v * xx }
                            }
                            if (sum > mw * mh * 0.02) centre = (sx / sum / mw).toFloat()
                        }
                        b.recycle()
                    }
                    pts += t to centre
                    onProgress(((t * 100) / total.coerceAtLeast(1L)).toInt())
                    t += STEP_MS
                }
            }
        } finally {
            seg.close()
        }
        if (pts.none { it.second != null }) return@withContext emptyList()
        // fill the gaps (no person seen) with the nearest seen place, then smooth
        val xs = FloatArray(pts.size)
        var last = pts.firstNotNullOf { it.second }
        for (i in pts.indices) { pts[i].second?.let { last = it }; xs[i] = last }
        val sm = FloatArray(xs.size) { i ->
            val a = max(0, i - 2); val b = min(xs.lastIndex, i + 2)
            var s = 0f; for (k in a..b) s += xs[k]; s / (b - a + 1)
        }
        // shift = 0.5 - centre (move the picture so the person is in the middle), never so far that black shows
        val kfs = ArrayList<ClipKf>()
        var prev = Float.NaN
        for (i in pts.indices) {
            val shift = (0.5f - sm[i]).coerceIn(-limit, limit)
            if (prev.isNaN() || abs(shift - prev) > 0.015f || i == pts.lastIndex) {
                kfs += ClipKf(pts[i].first, 1f, shift, 0f)
                prev = shift
            }
        }
        kfs
    }
}
