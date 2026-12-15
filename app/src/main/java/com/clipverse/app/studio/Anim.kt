package com.clipverse.app.studio

/* Keyframes, colour grading, masks, motion analysis, audio sync and subtitles. Pure Kotlin. */

/** Layouter keyframe; [t] is seconds from the start of the clip. */
data class Key(val t: Float, val x: Float, val y: Float, val scale: Float, val rotation: Float, val opacity: Float)

/** A timed value: volume uses [x], positions use [x] and [y]. */
data class Point(val t: Float, val x: Float, val y: Float = 0f)

private fun mix(a: Float, b: Float, p: Float) = a + (b - a) * p

/** Linear interpolation; before the first and after the last point the end value is held. */
fun pointAt(points: List<Point>, t: Float): Point {
    if (points.isEmpty()) return Point(t, 0f, 0f)
    if (t <= points[0].t) return points[0]
    for (i in 1 until points.size) {
        val b = points[i]
        if (t <= b.t) {
            val a = points[i - 1]
            val p = if (b.t - a.t < 0.0001f) 1f else (t - a.t) / (b.t - a.t)
            return Point(t, mix(a.x, b.x, p), mix(a.y, b.y, p))
        }
    }
    return points[points.size - 1]
}

fun keyAt(keys: List<Key>, t: Float): Key {
    if (t <= keys[0].t) return keys[0]
    for (i in 1 until keys.size) {
        val b = keys[i]
        if (t <= b.t) {
            val a = keys[i - 1]
            val p = if (b.t - a.t < 0.0001f) 1f else (t - a.t) / (b.t - a.t)
            return Key(t, mix(a.x, b.x, p), mix(a.y, b.y, p), mix(a.scale, b.scale, p),
                mix(a.rotation, b.rotation, p), mix(a.opacity, b.opacity, p))
        }
    }
    return keys[keys.size - 1]
}

/** Adds a key, replacing one that is within half a frame of the same time. */
fun withKey(keys: List<Key>, key: Key): List<Key> =
    (keys.filter { Math.abs(it.t - key.t) > 0.02f } + key).sortedBy { it.t }

fun withPoint(points: List<Point>, point: Point): List<Point> =
    (points.filter { Math.abs(it.t - point.t) > 0.02f } + point).sortedBy { it.t }

/** Where the picture is at [local] seconds: keyframes win over the fixed values. */
fun Clip.lookAt(local: Float): Key =
    if (keys.isEmpty()) Key(local, x, y, scale, rotation, opacity) else keyAt(keys, local)

/** The opacity line (MIX) at [local] seconds: 1 = fully seen, 0 = gone. */
fun Clip.mixAt(local: Float) = if (mixKeys.isEmpty()) 1f else Math.max(0f, Math.min(1f, pointAt(mixKeys, local).x))

fun Clip.moveKeys(delta: Float) {
    keys = keys.map { it.copy(t = it.t + delta) }
    volumeKeys = volumeKeys.map { it.copy(t = it.t + delta) }
    mixKeys = mixKeys.map { it.copy(t = it.t + delta) }
    maskKeys = maskKeys.map { it.copy(t = it.t + delta) }
    shake = shake.map { it.copy(t = it.t + delta) }
    wordTimes = wordTimes.map { it + delta }
}

fun Clip.stretchKeys(factor: Float) {
    keys = keys.map { it.copy(t = it.t * factor) }
    volumeKeys = volumeKeys.map { it.copy(t = it.t * factor) }
    mixKeys = mixKeys.map { it.copy(t = it.t * factor) }
    maskKeys = maskKeys.map { it.copy(t = it.t * factor) }
    shake = shake.map { it.copy(t = it.t * factor) }
    wordTimes = wordTimes.map { it * factor }
}

// ---------- colour grading ----------

fun Clip.hasGrade() = shadowAmount != 0f || midAmount != 0f || highAmount != 0f ||
        curve0 != 0f || curve1 != 0.25f || curve2 != 0.5f || curve3 != 0.75f || curve4 != 1f

/** Red, green and blue strength of a hue (0..360), balanced so they add up to zero. */
private fun tint(hue: Float): FloatArray {
    val h = ((hue % 360f) + 360f) % 360f / 60f
    val x = 1f - Math.abs(h % 2f - 1f)
    val c = when (h.toInt()) {
        0 -> floatArrayOf(1f, x, 0f)
        1 -> floatArrayOf(x, 1f, 0f)
        2 -> floatArrayOf(0f, 1f, x)
        3 -> floatArrayOf(0f, x, 1f)
        4 -> floatArrayOf(x, 0f, 1f)
        else -> floatArrayOf(1f, 0f, x)
    }
    val mean = (c[0] + c[1] + c[2]) / 3f
    return floatArrayOf(c[0] - mean, c[1] - mean, c[2] - mean)
}

/** Tone curve plus three-way (shadow, midtone, highlight) colour: 256 entries for each of R, G, B. */
fun gradeLut(c: Clip): IntArray {
    val curve = floatArrayOf(c.curve0, c.curve1, c.curve2, c.curve3, c.curve4)
    val shadow = tint(c.shadowHue)
    val mid = tint(c.midHue)
    val high = tint(c.highHue)
    val lut = IntArray(768)
    for (i in 0..255) {
        val v = i / 255f
        val part = Math.min(3, (v * 4).toInt())
        val base = mix(curve[part], curve[part + 1], v * 4 - part)
        for (ch in 0..2) {
            val out = base +
                    shadow[ch] * c.shadowAmount * 0.5f * (1 - base) * (1 - base) +
                    mid[ch] * c.midAmount * 2f * base * (1 - base) * 0.6f +
                    high[ch] * c.highAmount * 0.5f * base * base
            lut[ch * 256 + i] = Math.max(0, Math.min(255, Math.round(out * 255)))
        }
    }
    return lut
}

fun applyLut(px: IntArray, count: Int, lut: IntArray) {
    for (i in 0 until count) {
        val c = px[i]
        px[i] = (c and -16777216) or (lut[(c shr 16) and 255] shl 16) or
                (lut[256 + ((c shr 8) and 255)] shl 8) or lut[512 + (c and 255)]
    }
}

// ---------- mask ----------

val MASK_EFFECTS = arrayOf("Blur", "Mosaic", "Mono", "Colour", "Cut Out")

/**
 * Applies the clip's mask: the effect is used inside the shape (or outside it) with a soft edge.
 * [orig] and [temp] are scratch arrays of at least w*h.
 */
fun applyMask(px: IntArray, orig: IntArray, temp: IntArray, w: Int, h: Int, c: Clip, centreX: Float, centreY: Float) {
    val n = w * h
    System.arraycopy(px, 0, orig, 0, n)
    when (c.maskEffect) {
        "Blur" -> boxBlur(px, temp, w, h, Math.max(2, w / 40))
        "Mosaic" -> applyFx("Mosaic", 0.6f, 0f, px, temp, w, h)
        "Mono" -> for (i in 0 until n) {
            val p = px[i]
            val l = (((p shr 16) and 255) * 77 + ((p shr 8) and 255) * 150 + (p and 255) * 29) shr 8
            px[i] = (p and -16777216) or (l shl 16) or (l shl 8) or l
        }
        "Colour" -> for (i in 0 until n) px[i] = (px[i] and -16777216) or (c.maskColor and 0x00FFFFFF)
        else -> for (i in 0 until n) px[i] = px[i] and 0x00FFFFFF
    }
    val cx = centreX * w
    val cy = centreY * h
    val halfW = Math.max(1f, c.maskW * w / 2)
    val halfH = Math.max(1f, c.maskH * h / 2)
    val soft = 1f + c.maskFeather * w * 0.1f
    val round = c.maskShape == "Ellipse"
    for (y in 0 until h) for (x in 0 until w) {
        val dx = x + 0.5f - cx
        val dy = y + 0.5f - cy
        val distance = if (round) {
            val r = Math.sqrt((dx * dx / (halfW * halfW) + dy * dy / (halfH * halfH)).toDouble()).toFloat()
            (r - 1f) * Math.min(halfW, halfH)
        } else Math.max(Math.abs(dx) - halfW, Math.abs(dy) - halfH)
        var m = Math.max(0f, Math.min(1f, 0.5f - distance / soft))
        if (c.maskOutside) m = 1f - m
        val i = y * w + x
        if (m <= 0f) px[i] = orig[i]
        else if (m < 1f) px[i] = blend(orig[i], px[i], (m * 256).toInt())
    }
}

/**
 * Adjustment clips: keeps the picture only inside the mask (or outside it with "outside"), with the same
 * soft edge, so the clip's colour and effects change only that area of what is under it.
 */
fun maskAlpha(px: IntArray, w: Int, h: Int, c: Clip, centreX: Float, centreY: Float) {
    val cx = centreX * w
    val cy = centreY * h
    val halfW = Math.max(1f, c.maskW * w / 2)
    val halfH = Math.max(1f, c.maskH * h / 2)
    val soft = 1f + c.maskFeather * w * 0.1f
    val round = c.maskShape == "Ellipse"
    for (y in 0 until h) for (x in 0 until w) {
        val dx = x + 0.5f - cx
        val dy = y + 0.5f - cy
        val distance = if (round) {
            val r = Math.sqrt((dx * dx / (halfW * halfW) + dy * dy / (halfH * halfH)).toDouble()).toFloat()
            (r - 1f) * Math.min(halfW, halfH)
        } else Math.max(Math.abs(dx) - halfW, Math.abs(dy) - halfH)
        var m = Math.max(0f, Math.min(1f, 0.5f - distance / soft))
        if (c.maskOutside) m = 1f - m
        val i = y * w + x
        if (m >= 1f) continue
        val p = px[i]
        val alpha = Math.round((p ushr 24) * m)
        px[i] = (p and 0x00FFFFFF) or (alpha shl 24)
    }
}

private fun blend(a: Int, b: Int, k: Int): Int {
    val aa = a ushr 24
    val ba = b ushr 24
    val alpha = aa + (((ba - aa) * k) shr 8)
    // a cut-out pixel has no colour of its own
    val from = if (ba == 0) a else b
    fun channel(shift: Int): Int {
        val x = (a shr shift) and 255
        val y = (from shr shift) and 255
        return x + (((y - x) * k) shr 8)
    }
    return (alpha shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
}

/** Track matte: the picture shows only where the matte is bright. */
fun applyMatte(px: IntArray, matte: IntArray, count: Int) {
    for (i in 0 until count) {
        val m = matte[i]
        val l = (((m shr 16) and 255) * 77 + ((m shr 8) and 255) * 150 + (m and 255) * 29) shr 8
        val keep = l * (m ushr 24) / 255
        val a = (px[i] ushr 24) * keep / 255
        px[i] = (px[i] and 0x00FFFFFF) or (a shl 24)
    }
}

// ---------- motion tracking and stabilising (grey pictures) ----------

fun grey(px: IntArray, count: Int): IntArray {
    val out = IntArray(count)
    for (i in 0 until count) {
        val c = px[i]
        out[i] = (((c shr 16) and 255) * 77 + ((c shr 8) and 255) * 150 + (c and 255) * 29) shr 8
    }
    return out
}

/** Finds the square around ([x], [y]) of picture [a] again in picture [b]; returns x, y. */
fun trackPoint(a: IntArray, b: IntArray, w: Int, h: Int, x: Int, y: Int, half: Int, search: Int): IntArray {
    var best = Long.MAX_VALUE
    var bestX = x
    var bestY = y
    for (dy in -search..search) for (dx in -search..search) {
        val nx = x + dx
        val ny = y + dy
        if (nx < half || ny < half || nx >= w - half || ny >= h - half) continue
        var sum = 0L
        for (j in -half..half) {
            if (sum > best) break
            val ay = y + j
            if (ay < 0 || ay >= h) continue
            for (i in -half..half) {
                val ax = x + i
                if (ax < 0 || ax >= w) continue
                sum += Math.abs(a[ay * w + ax] - b[(ny + j) * w + nx + i])
            }
        }
        // ties go to the smallest movement
        if (sum < best || sum == best && dx * dx + dy * dy < (bestX - x) * (bestX - x) + (bestY - y) * (bestY - y)) {
            best = sum
            bestX = nx
            bestY = ny
        }
    }
    return intArrayOf(bestX, bestY)
}

/** How far the whole picture moved from [a] to [b]: dx, dy. */
fun frameShift(a: IntArray, b: IntArray, w: Int, h: Int, search: Int): IntArray {
    var best = Long.MAX_VALUE
    var bestX = 0
    var bestY = 0
    for (dy in -search..search) for (dx in -search..search) {
        var sum = 0L
        var y = search
        while (y < h - search && sum <= best) {
            var x = search
            while (x < w - search) {
                sum += Math.abs(a[y * w + x] - b[(y + dy) * w + x + dx])
                x += 2
            }
            y += 2
        }
        if (sum < best || sum == best && dx * dx + dy * dy < bestX * bestX + bestY * bestY) {
            best = sum
            bestX = dx
            bestY = dy
        }
    }
    return intArrayOf(bestX, bestY)
}

/**
 * Turns the camera path (position of the picture over time) into corrections that move each
 * frame towards a smoothed path.
 */
fun stabilize(path: List<Point>, radius: Int): List<Point> = path.indices.map { i ->
    val r = Math.min(radius, Math.min(i, path.size - 1 - i))
    var sx = 0f
    var sy = 0f
    for (j in i - r..i + r) {
        sx += path[j].x
        sy += path[j].y
    }
    val n = r * 2 + 1
    Point(path[i].t, sx / n - path[i].x, sy / n - path[i].y)
}

// ---------- multicam sync ----------

/**
 * Compares two loudness curves (same rate) and returns how many steps later the same sound
 * happens in [other] than in [base]. Negative means earlier.
 */
fun soundOffset(base: FloatArray, other: FloatArray, maxLag: Int): Int {
    fun centred(v: FloatArray): FloatArray {
        var mean = 0f
        for (x in v) mean += x
        mean /= Math.max(1, v.size)
        return FloatArray(v.size) { v[it] - mean }
    }
    val a = centred(base)
    val b = centred(other)
    var best = 0.0
    var lag = 0
    for (l in -maxLag..maxLag) {
        var dot = 0.0
        var na = 0.0
        var nb = 0.0
        var count = 0
        var i = Math.max(0, -l)
        while (i < a.size && i + l < b.size) {
            dot += a[i] * b[i + l]
            na += a[i] * a[i]
            nb += b[i + l] * b[i + l]
            count++
            i++
        }
        // need at least one second of overlap
        if (count < 50 || na <= 0 || nb <= 0) continue
        val score = dot / Math.sqrt(na * nb) * Math.min(1.0, count / 250.0)
        if (score > best + 1e-9) {
            best = score
            lag = l
        }
    }
    return lag
}

// ---------- subtitles ----------

class Subtitle(val start: Float, val end: Float, val text: String)

fun parseSrt(content: String): List<Subtitle> {
    val time = Regex("""(\d+):(\d\d):(\d\d)[,.](\d{1,3})\s*-->\s*(\d+):(\d\d):(\d\d)[,.](\d{1,3})""")
    val result = ArrayList<Subtitle>()
    val lines = content.replace("﻿", "").replace("\r", "").split("\n")
    var i = 0
    while (i < lines.size) {
        val match = time.find(lines[i])
        i++
        if (match == null) continue
        val v = match.groupValues
        fun seconds(at: Int) = v[at].toInt() * 3600 + v[at + 1].toInt() * 60 + v[at + 2].toInt() +
                v[at + 3].padEnd(3, '0').toInt() / 1000f
        val text = StringBuilder()
        while (i < lines.size && lines[i].trim().isNotEmpty()) {
            if (text.isNotEmpty()) text.append('\n')
            text.append(lines[i].replace(Regex("<[^>]*>"), "").trim())
            i++
        }
        val start = seconds(1)
        val end = seconds(5)
        if (end > start && text.isNotEmpty()) result.add(Subtitle(start, end, text.toString()))
    }
    return result.sortedBy { it.start }
}
