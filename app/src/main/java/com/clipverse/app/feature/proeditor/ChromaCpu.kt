package com.clipverse.app.feature.proeditor

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Version 22.1: the green-screen key on the CPU, for the PREVIEW.
 * Same maths and constants as CHROMA_GLSL (OverlayShaders.kt) = the export shader: hue window x saturation ramp x value ramp
 * per picked colour, edge clean-up, feather, spill suppression and shadow. The preview no longer depends on the GPU effect
 * chain: the layer's picture is keyed here, so the removed colour is transparent (colour 0) before anything draws it.
 */
object ChromaCpu {

    private val DXU = intArrayOf(1, -1, 0, 0, 1, -1, 1, -1)
    private val DYU = intArrayOf(0, 0, 1, -1, 1, 1, -1, -1)

    private fun smooth(e0: Float, e1: Float, x: Float): Float {
        val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun hsv(r: Float, g: Float, b: Float, out: FloatArray) {
        val mx = max(r, max(g, b))
        val mn = min(r, min(g, b))
        val d = mx - mn
        var h = 0f
        if (d > 1e-6f) {
            h = (if (mx == r) ((g - b) / d) % 6f else if (mx == g) (b - r) / d + 2f else (r - g) / d + 4f) / 6f
            if (h < 0f) h += 1f
        }
        out[0] = h
        out[1] = if (mx > 1e-6f) d / mx else 0f
        out[2] = mx
    }

    /** 0 = keep, 1 = remove, for ONE key colour (kh, ks, kv). */
    private fun keyAmount(h: Float, s: Float, v: Float, kh: Float, ks: Float, sim: Float): Float {
        var dh = abs(h - kh)
        dh = min(dh, 1f - dh)
        val hTol = 0.012f + 0.12f * sim
        val hSoft = 0.020f + 0.06f * sim
        val hueW = 1f - smooth(hTol, hTol + hSoft, dh)
        val sMin = ks * (0.40f + (0.06f - 0.40f) * sim)
        val sFull = max(ks * (0.85f + (0.50f - 0.85f) * sim), sMin + 0.08f)
        val satW = smooth(sMin, sFull, s)
        val valW = smooth(0.06f, 0.22f, v)          // near-black has no real hue: never key it
        return hueW * satW * valW
    }

    /** min / max / sum of the matte on a ring of 8 points (erosion / dilation / blur taps). o = [min, max, sum] */
    private fun ring(matte: FloatArray, w: Int, h: Int, x: Int, y: Int, r: Int, d: Int, o: FloatArray) {
        var mn = 1f
        var mx = 0f
        var sm = 0f
        for (k in 0 until 8) {
            val rad = if (k < 4) r else d
            val xx = (x + DXU[k] * rad).coerceIn(0, w - 1)
            val yy = (y + DYU[k] * rad).coerceIn(0, h - 1)
            val a = matte[yy * w + xx]
            if (a < mn) mn = a
            if (a > mx) mx = a
            sm += a
        }
        o[0] = mn; o[1] = mx; o[2] = sm
    }

    /** Keys [px] (ARGB, straight alpha, [w] x [h]) in place. Pixels that are already transparent (a mask) stay transparent. */
    fun keyInPlace(px: IntArray, w: Int, h: Int, fx: OverlayFx) {
        val n = w * h
        if (n <= 0 || px.size < n || !fx.chroma) return
        val sim = fx.similarity
        val feather = fx.smooth
        val shadow = fx.shadow
        val clean = fx.clean
        val keys = fx.keys
        val kn = fx.keyCount
        val hs = FloatArray(3)

        // 1) raw matte of every pixel: 1 = keep, 0 = background
        val matte = FloatArray(n)
        for (i in 0 until n) {
            val c = px[i]
            hsv(((c shr 16) and 0xFF) / 255f, ((c shr 8) and 0xFF) / 255f, (c and 0xFF) / 255f, hs)
            var rem = keyAmount(hs[0], hs[1], hs[2], keys[0], keys[1], sim)
            if (kn > 1) rem = max(rem, keyAmount(hs[0], hs[1], hs[2], keys[3], keys[4], sim))
            if (kn > 2) rem = max(rem, keyAmount(hs[0], hs[1], hs[2], keys[6], keys[7], sim))
            matte[i] = 1f - rem
        }

        val scale = max(min(w, h) / 720f, 0.5f)           // same look at 540p, 720p, 1080p, 4K (like the shader)
        val rClean = ((1f + 2f * clean) * scale).roundToInt().coerceAtLeast(1)
        val dClean = (rClean * 0.7071f).roundToInt().coerceAtLeast(1)
        val rFeather = ((0.5f + 7f * feather) * scale).roundToInt().coerceAtLeast(1)
        val dFeather = (rFeather * 0.7071f).roundToInt().coerceAtLeast(1)
        val ringOut = FloatArray(3)
        val hTol = 0.012f + 0.12f * sim

        for (y in 0 until h) {
            for (x in 0 until w) {
                val i = y * w + x
                val c = px[i]
                val a0 = (c ushr 24) and 0xFF
                if (a0 == 0) continue
                val m0 = matte[i]
                var m = m0
                // a pixel that is plainly background (no kept pixel within the feather / clean-up reach, no shadow wanted) is just removed
                if (m0 <= 0.001f && shadow <= 0.001f) {
                    var near = false
                    if (feather > 0.001f || clean > 0.001f) {
                        val rr0 = max(if (feather > 0.001f) rFeather else 0, if (clean > 0.001f) rClean else 0)
                        ring(matte, w, h, x, y, rr0, max(1, (rr0 * 0.7071f).roundToInt()), ringOut)
                        near = ringOut[1] > 0.001f
                    }
                    if (!near) { px[i] = 0; continue }
                }

                // 2) edge clean-up: erosion pulls the fringe in, a little dilation gives thin hair back
                if (clean > 0.001f) {
                    ring(matte, w, h, x, y, rClean, dClean, ringOut)
                    val shaped = ringOut[0] + (ringOut[1] - ringOut[0]) * 0.25f
                    m = m0 + (shaped - m0) * (clean * 1.5f).coerceIn(0f, 1f)
                }
                // 3) feather edge: blur of the matte (centre + 8 taps)
                if (feather > 0.001f) {
                    ring(matte, w, h, x, y, rFeather, dFeather, ringOut)
                    val blur = (m0 * 2f + ringOut[2]) / 10f
                    m = m + (blur - m) * (feather * 4f).coerceIn(0f, 1f)
                }
                if (clean > 0.001f) {
                    val k = clean * 0.25f
                    m = ((m - k) / (1f - k)).coerceIn(0f, 1f)       // choke
                }

                val r = ((c shr 16) and 0xFF) / 255f
                val g = ((c shr 8) and 0xFF) / 255f
                val b = (c and 0xFF) / 255f
                hsv(r, g, b, hs)

                // 4) nearest key of this pixel (for spill + shadow)
                var kh = keys[0]
                var kv = keys[2]
                var dh = abs(hs[0] - keys[0]); dh = min(dh, 1f - dh)
                if (kn > 1) { var d1 = abs(hs[0] - keys[3]); d1 = min(d1, 1f - d1); if (d1 < dh) { dh = d1; kh = keys[3]; kv = keys[5] } }
                if (kn > 2) { var d2 = abs(hs[0] - keys[6]); d2 = min(d2, 1f - d2); if (d2 < dh) { dh = d2; kh = keys[6]; kv = keys[8] } }

                // 5) spill suppression: take the screen colour out of kept pixels that lean towards the key hue
                var rr = r
                var gg = g
                var bb = b
                val nearW = 1f - smooth(hTol * 1.5f, hTol * 3.5f + 0.05f, dh)
                if (nearW > 0f && m > 0f) {
                    val ch = if (kh > 0.1667f && kh < 0.5f) 1 else if (kh >= 0.5f && kh < 0.8333f) 2 else 0
                    val dom = if (ch == 0) r else if (ch == 1) g else b
                    val other = (r + g + b - dom) * 0.5f
                    val spill = max(dom - other, 0f)
                    val amt = spill * nearW * (0.80f + 0.20f * clean)
                    val back = amt * 0.25f
                    rr = (r + (if (ch == 0) -amt else back)).coerceIn(0f, 1f)
                    gg = (g + (if (ch == 1) -amt else back)).coerceIn(0f, 1f)
                    bb = (b + (if (ch == 2) -amt else back)).coerceIn(0f, 1f)
                }

                // 6) shadow: darker-than-screen background pixels stay as a soft black shadow
                val hueW = 1f - smooth(hTol, hTol + 0.02f + 0.06f * sim, dh)
                val sh = shadow * hueW * (1f - hs[2] / max(kv, 0.05f)).coerceIn(0f, 1f) * 0.9f
                val alpha: Float
                if (sh > m) { alpha = sh; rr = 0f; gg = 0f; bb = 0f } else alpha = m

                val a = (a0 * alpha).roundToInt().coerceIn(0, 255)
                // premultiplied-safe: a removed pixel has colour 0, so nothing green can leak through
                px[i] = if (a == 0) 0 else ((a shl 24) or ((rr * 255f + 0.5f).toInt() shl 16) or ((gg * 255f + 0.5f).toInt() shl 8) or (bb * 255f + 0.5f).toInt())
            }
        }
    }

    /** Percent (0..100) of the visible pixels that stay visible (alpha > 12%) after the key. */
    fun keptPercent(px: IntArray, w: Int, h: Int, fx: OverlayFx): Float {
        val copy = px.copyOf()
        keyInPlace(copy, w, h, fx)
        var vis = 0
        var kept = 0
        for (i in 0 until w * h) {
            if (((px[i] ushr 24) and 0xFF) == 0) continue
            vis++
            if (((copy[i] ushr 24) and 0xFF) > 30) kept++
        }
        return if (vis == 0) 0f else kept * 100f / vis
    }
}

/**
 * One PAUSED frame of an overlay video (exact time, up to 540 px wide), kept so that every slider move only re-keys it:
 * no new decode, so the picture changes within a few frames of the finger. Runs on its own thread; stale requests are skipped.
 */
internal class KeyedStill(private val context: Context) {
    private val exec = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private var retriever: MediaMetadataRetriever? = null
    private var retrieverUri: String = ""
    private var rawKey = ""
    private var raw: IntArray? = null
    private var rawW = 0
    private var rawH = 0
    @Volatile private var seq = 0

    @Volatile var bitmap: Bitmap? = null; private set
    @Volatile var error: String? = null; private set
    @Volatile var keyMs: Long = 0L; private set
    @Volatile var w: Int = 0; private set
    @Volatile var h: Int = 0; private set

    fun request(o: OverlayClip, srcMs: Long, onDone: () -> Unit) {
        val my = ++seq
        try {
            exec.execute {
                if (my != seq) return@execute                       // a newer request is waiting: skip this one
                try {
                    val key = "${o.uri}@${srcMs / 40L}@${o.flipH}"
                    if (key != rawKey || raw == null) {
                        val uriStr = o.uri.toString()
                        if (retriever == null || retrieverUri != uriStr) {
                            runCatching { retriever?.release() }
                            retriever = MediaMetadataRetriever().apply { setDataSource(context, o.uri) }
                            retrieverUri = uriStr
                        }
                        val full = retriever!!.getFrameAtTime(srcMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST)
                            ?: throw IllegalStateException("no frame at ${srcMs}ms")
                        val bmp = if (full.width > 400) Bitmap.createScaledBitmap(full, 400, max(1, full.height * 400 / full.width), true) else full
                        val bw = bmp.width
                        val bh = bmp.height
                        val px = IntArray(bw * bh)
                        bmp.getPixels(px, 0, bw, 0, 0, bw, bh)
                        if (bmp !== full) bmp.recycle()
                        full.recycle()
                        if (o.flipH) {
                            for (yy in 0 until bh) for (xx in 0 until bw / 2) {
                                val a = yy * bw + xx
                                val b = yy * bw + (bw - 1 - xx)
                                val t = px[a]; px[a] = px[b]; px[b] = t
                            }
                        }
                        raw = px; rawW = bw; rawH = bh; rawKey = key
                    }
                    if (my != seq) return@execute
                    val t0 = android.os.SystemClock.uptimeMillis()
                    val out = raw!!.copyOf()
                    val fx = overlayFxFor(o, withMask = false)
                    if (fx != null && fx.chroma) ChromaCpu.keyInPlace(out, rawW, rawH, fx)
                    val bm = Bitmap.createBitmap(rawW, rawH, Bitmap.Config.ARGB_8888)
                    bm.setPixels(out, 0, rawW, 0, 0, rawW, rawH)
                    if (my != seq) return@execute
                    keyMs = android.os.SystemClock.uptimeMillis() - t0
                    w = rawW; h = rawH
                    error = null
                    bitmap = bm
                    main.post { onDone() }
                } catch (e: Throwable) {
                    error = (e.javaClass.simpleName + ": " + (e.message ?: "")).take(80)
                    main.post { onDone() }
                }
            }
        } catch (_: Throwable) { /* executor already shut down */ }
    }

    fun release() {
        seq++
        runCatching { exec.shutdownNow() }
        // the retriever is released on the worker's thread pool shutdown path: do it here too, it is cheap and safe
        runCatching { retriever?.release() }
        retriever = null
    }
}
