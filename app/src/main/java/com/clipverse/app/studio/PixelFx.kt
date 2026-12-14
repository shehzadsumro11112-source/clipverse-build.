package com.clipverse.app.studio

/* Pixel effects on non-premultiplied ARGB arrays. Pure Kotlin, testable on the JVM. */

val VIDEO_FX = arrayOf("Blur", "Sharpen", "Mosaic", "Mirror", "Flip", "Old Film", "Emboss", "Sketch", "Negative", "Vignette", "Strobe",
    "Monotone", "Soft Focus", "Video Noise", "Median", "Motion Blur", "Raster Wave", "Loop Slide", "Block Color",
    "Posterize", "Cinema Bars", "Film Grain", "Film Burn")

private fun clamp(v: Int) = if (v < 0) 0 else if (v > 255) 255 else v

private fun argb(a: Int, r: Int, g: Int, b: Int) = (a shl 24) or (clamp(r) shl 16) or (clamp(g) shl 8) or clamp(b)

private fun luma(c: Int) = (((c shr 16) and 255) * 77 + ((c shr 8) and 255) * 150 + (c and 255) * 29) shr 8

/** Removes pixels whose colour is close to [key]. tolerance, softness, spill are 0..1. */
fun chromaKey(px: IntArray, count: Int, key: Int, tolerance: Float, softness: Float, spill: Float) {
    val kr = (key shr 16) and 255
    val kg = (key shr 8) and 255
    val kb = key and 255
    val kcb = ((-43 * kr - 85 * kg + 128 * kb) shr 8) + 128
    val kcr = ((128 * kr - 107 * kg - 21 * kb) shr 8) + 128
    val inner = tolerance * 140f
    val width = Math.max(1f, softness * 100f)
    val greenKey = kg >= kr && kg >= kb
    val blueKey = !greenKey && kb >= kr
    for (i in 0 until count) {
        val c = px[i]
        var a = c ushr 24
        if (a == 0) continue
        val r = (c shr 16) and 255
        var g = (c shr 8) and 255
        var b = c and 255
        val cb = ((-43 * r - 85 * g + 128 * b) shr 8) + 128
        val cr = ((128 * r - 107 * g - 21 * b) shr 8) + 128
        val d = Math.sqrt(((cb - kcb) * (cb - kcb) + (cr - kcr) * (cr - kcr)).toDouble()).toFloat()
        val keep = (d - inner) / width
        if (keep <= 0f) {
            px[i] = 0
            continue
        }
        if (keep < 1f) a = (a * keep).toInt()
        // remove the colour that the backdrop reflects onto the subject
        if (spill > 0f) {
            if (greenKey) {
                val limit = Math.max(r, b)
                if (g > limit) g -= ((g - limit) * spill).toInt()
            } else if (blueKey) {
                val limit = Math.max(r, g)
                if (b > limit) b -= ((b - limit) * spill).toInt()
            }
        }
        px[i] = argb(a, r, g, b)
    }
}

/** Removes dark pixels (or bright ones when [invert] is true). */
fun lumaKey(px: IntArray, count: Int, threshold: Float, softness: Float, invert: Boolean) {
    val edge = threshold * 255f
    val width = Math.max(1f, softness * 128f)
    for (i in 0 until count) {
        val c = px[i]
        val a = c ushr 24
        if (a == 0) continue
        var keep = (luma(c) - edge) / width
        if (invert) keep = (edge - luma(c)) / width
        if (keep <= 0f) px[i] = 0
        else if (keep < 1f) px[i] = (c and 0x00FFFFFF) or ((a * keep).toInt() shl 24)
    }
}

/** Box blur in two passes; colours are weighted by alpha so keyed edges stay clean. */
fun boxBlur(px: IntArray, temp: IntArray, w: Int, h: Int, radius: Int) {
    if (radius < 1) return
    blurLines(px, temp, h, w, w, 1, radius)
    blurLines(temp, px, w, h, 1, w, radius)
}

private fun blurLines(src: IntArray, dst: IntArray, lines: Int, length: Int, lineStep: Int, step: Int, radius: Int) {
    for (line in 0 until lines) {
        val base = line * lineStep
        var a = 0
        var r = 0
        var g = 0
        var b = 0
        val size = radius * 2 + 1
        for (i in -radius..radius) {
            val c = src[base + Math.max(0, Math.min(length - 1, i)) * step]
            val ca = c ushr 24
            a += ca
            r += ((c shr 16) and 255) * ca
            g += ((c shr 8) and 255) * ca
            b += (c and 255) * ca
        }
        for (i in 0 until length) {
            dst[base + i * step] = if (a == 0) 0 else argb(a / size, r / a, g / a, b / a)
            val out = src[base + Math.max(0, i - radius) * step]
            val inc = src[base + Math.min(length - 1, i + radius + 1) * step]
            val oa = out ushr 24
            val ia = inc ushr 24
            a += ia - oa
            r += ((inc shr 16) and 255) * ia - ((out shr 16) and 255) * oa
            g += ((inc shr 8) and 255) * ia - ((out shr 8) and 255) * oa
            b += (inc and 255) * ia - (out and 255) * oa
        }
    }
}

private fun mosaic(px: IntArray, w: Int, h: Int, block: Int) {
    var y = 0
    while (y < h) {
        var x = 0
        while (x < w) {
            val c = px[Math.min(h - 1, y + block / 2) * w + Math.min(w - 1, x + block / 2)]
            for (yy in y until Math.min(h, y + block)) for (xx in x until Math.min(w, x + block)) px[yy * w + xx] = c
            x += block
        }
        y += block
    }
}

/**
 * Applies one video filter. [amount] is 0..1, [time] drives animated filters.
 * Sizes are relative to the picture width, so preview and export look alike.
 */
fun applyFx(name: String, amount: Float, time: Float, px: IntArray, temp: IntArray, w: Int, h: Int) {
    val n = w * h
    when (name) {
        "Blur" -> boxBlur(px, temp, w, h, Math.max(1, (amount * w * 0.02f).toInt()))
        "Mosaic" -> mosaic(px, w, h, Math.max(2, (amount * w * 0.06f).toInt()))
        "Mirror" -> for (y in 0 until h) for (x in 0 until w / 2) px[y * w + w - 1 - x] = px[y * w + x]
        "Flip" -> for (y in 0 until h) for (x in 0 until w / 2) {
            val a = y * w + x
            val b = y * w + w - 1 - x
            val t = px[a]
            px[a] = px[b]
            px[b] = t
        }
        "Negative" -> for (i in 0 until n) px[i] = px[i] xor 0x00FFFFFF
        "Sharpen" -> {
            System.arraycopy(px, 0, temp, 0, n)
            val k = (amount * 256).toInt()
            for (y in 1 until h - 1) for (x in 1 until w - 1) {
                val i = y * w + x
                val c = temp[i]
                val l = temp[i - 1]
                val r = temp[i + 1]
                val u = temp[i - w]
                val d = temp[i + w]
                fun channel(shift: Int): Int {
                    val v = (c shr shift) and 255
                    val around = ((l shr shift) and 255) + ((r shr shift) and 255) +
                            ((u shr shift) and 255) + ((d shr shift) and 255)
                    return v + (((v * 4 - around) * k) shr 8)
                }
                px[i] = argb(c ushr 24, channel(16), channel(8), channel(0))
            }
        }
        "Emboss", "Sketch" -> {
            System.arraycopy(px, 0, temp, 0, n)
            val step = Math.max(1, w / 640)
            val gain = 1f + amount * 4f
            for (y in 0 until h) for (x in 0 until w) {
                val i = y * w + x
                val j = Math.min(h - 1, y + step) * w + Math.min(w - 1, x + step)
                val difference = ((luma(temp[i]) - luma(temp[j])) * gain).toInt()
                val v = if (name == "Emboss") 128 + difference else 255 - Math.abs(difference) * 2
                px[i] = argb(temp[i] ushr 24, v, v, v)
            }
        }
        "Vignette" -> {
            val cx = w / 2f
            val cy = h / 2f
            val max = cx * cx + cy * cy
            for (y in 0 until h) for (x in 0 until w) {
                val i = y * w + x
                val c = px[i]
                val d = ((x - cx) * (x - cx) + (y - cy) * (y - cy)) / max
                val k = (256 * Math.max(0f, 1f - d * amount * 1.6f)).toInt()
                px[i] = argb(c ushr 24, (((c shr 16) and 255) * k) shr 8, (((c shr 8) and 255) * k) shr 8, ((c and 255) * k) shr 8)
            }
        }
        "Old Film" -> {
            val frame = (time * 30).toInt()
            var seed = frame * 1103515245 + 12345
            val flicker = 232 + ((seed ushr 16) and 31)
            val grain = (amount * 60).toInt() + 1
            for (i in 0 until n) {
                val c = px[i]
                seed = seed * 1103515245 + 12345
                val noise = ((seed ushr 16) and 127) * grain / 127 - grain / 2
                val l = (luma(c) * flicker) / 256 + noise
                px[i] = argb(c ushr 24, l * 290 / 256, l * 245 / 256, l * 180 / 256)
            }
            // vertical scratches that jump around
            for (s in 0 until 1 + (amount * 3).toInt()) {
                seed = seed * 1103515245 + 12345
                val x = ((seed ushr 16) and 0x7FFF) % w
                for (y in 0 until h) {
                    val i = y * w + x
                    if (px[i] ushr 24 != 0) px[i] = argb(px[i] ushr 24, 225, 215, 190)
                }
            }
        }
        "Monotone" -> {
            // the strength slider picks the tone: amber through blue
            val tr = 255 - (amount * 150).toInt()
            val tg = 215
            val tb = 105 + (amount * 150).toInt()
            for (i in 0 until n) {
                val c = px[i]
                val l = luma(c)
                px[i] = argb(c ushr 24, l * tr / 220, l * tg / 220, l * tb / 220)
            }
        }
        "Soft Focus" -> {
            val original = px.copyOf(n)
            boxBlur(px, temp, w, h, Math.max(2, w / 80))
            val k = (amount * 220).toInt()
            for (i in 0 until n) {
                val a = original[i]
                val b = px[i]
                fun channel(shift: Int): Int {
                    val x = (a shr shift) and 255
                    val y = (b shr shift) and 255
                    // screen the blurred picture over the sharp one
                    val glow = 255 - (255 - x) * (255 - y) / 255
                    return x + (((glow - x) * k) shr 8)
                }
                px[i] = argb(a ushr 24, channel(16), channel(8), channel(0))
            }
        }
        "Video Noise" -> {
            var seed = (time * 30).toInt() * 1103515245 + 12345
            val strength = (amount * 120).toInt() + 1
            for (i in 0 until n) {
                val c = px[i]
                seed = seed * 1103515245 + 12345
                val d = ((seed ushr 16) and 127) * strength / 127 - strength / 2
                px[i] = argb(c ushr 24, ((c shr 16) and 255) + d, ((c shr 8) and 255) + d, (c and 255) + d)
            }
        }
        "Median" -> {
            System.arraycopy(px, 0, temp, 0, n)
            val around = IntArray(9)
            val step = 1 + (amount * w / 400).toInt()
            for (y in 0 until h) for (x in 0 until w) {
                var k = 0
                for (j in -1..1) for (i in -1..1) {
                    around[k++] = temp[Math.max(0, Math.min(h - 1, y + j * step)) * w + Math.max(0, Math.min(w - 1, x + i * step))]
                }
                var r = 0
                var g = 0
                var b = 0
                for (shift in intArrayOf(16, 8, 0)) {
                    val v = IntArray(9) { (around[it] shr shift) and 255 }
                    v.sort()
                    if (shift == 16) r = v[4] else if (shift == 8) g = v[4] else b = v[4]
                }
                px[y * w + x] = argb(temp[y * w + x] ushr 24, r, g, b)
            }
        }
        "Motion Blur" -> {
            System.arraycopy(px, 0, temp, 0, n)
            val radius = Math.max(1, (amount * w * 0.03f).toInt())
            blurLines(temp, px, h, w, w, 1, radius)
        }
        "Raster Wave" -> {
            System.arraycopy(px, 0, temp, 0, n)
            val size = amount * w * 0.05f
            for (y in 0 until h) {
                val shift = (Math.sin(y * 40.0 / h + time * 6) * size).toInt()
                for (x in 0 until w) px[y * w + x] = temp[y * w + Math.max(0, Math.min(w - 1, x + shift))]
            }
        }
        "Loop Slide" -> {
            System.arraycopy(px, 0, temp, 0, n)
            val shift = ((time * amount * w).toInt() % w + w) % w
            for (y in 0 until h) for (x in 0 until w) px[y * w + x] = temp[y * w + (x + shift) % w]
        }
        "Block Color" -> {
            val hue = amount * 6f
            val part = (hue - hue.toInt()) * 255
            val rgb = when (hue.toInt() % 6) {
                0 -> intArrayOf(255, part.toInt(), 0)
                1 -> intArrayOf(255 - part.toInt(), 255, 0)
                2 -> intArrayOf(0, 255, part.toInt())
                3 -> intArrayOf(0, 255 - part.toInt(), 255)
                4 -> intArrayOf(part.toInt(), 0, 255)
                else -> intArrayOf(255, 0, 255 - part.toInt())
            }
            for (i in 0 until n) px[i] = argb(px[i] ushr 24, rgb[0], rgb[1], rgb[2])
        }
        "Posterize" -> {
            val levels = 2 + ((1f - amount) * 6).toInt()
            val table = IntArray(256) { (it * levels / 256) * 255 / (levels - 1) }
            for (i in 0 until n) {
                val c = px[i]
                px[i] = argb(c ushr 24, table[(c shr 16) and 255], table[(c shr 8) and 255], table[c and 255])
            }
        }
        "Cinema Bars" -> {
            // black bars above and below; the amount sets how thick
            val bar = (h * (0.04f + amount * 0.16f)).toInt()
            px.fill(-16777216, 0, bar * w)
            px.fill(-16777216, n - bar * w, n)
        }
        "Film Grain" -> {
            // grain keeps the same size in preview and export, and changes 24 times a second
            val cell = Math.max(1, w / 640)
            val frameSeed = (time * 24).toInt() * 7919
            val strength = (amount * 80).toInt()
            for (y in 0 until h) for (x in 0 until w) {
                val i = y * w + x
                var k = (x / cell) * 374761393 + (y / cell) * 668265263 + frameSeed
                k = (k xor (k ushr 13)) * 1274126177
                val v = (((k ushr 16) and 255) - 128) * strength / 128
                val c = px[i]
                px[i] = argb(c ushr 24, ((c shr 16) and 255) + v, ((c shr 8) and 255) + v, (c and 255) + v)
            }
        }
        "Film Burn" -> {
            // two warm flares drifting in from the edges
            val x1 = w * (0.1f + 0.15f * Math.sin(time * 1.7).toFloat())
            val y1 = h * (0.3f + 0.3f * Math.sin(time * 0.9 + 1).toFloat())
            val x2 = w * (0.95f + 0.1f * Math.sin(time * 1.3 + 2).toFloat())
            val y2 = h * (0.75f + 0.2f * Math.cos(time * 1.1).toFloat())
            val reach = Math.max(w, h) * 0.45f
            val flicker = 0.75f + 0.25f * Math.sin(time * 11.0).toFloat()
            val power = amount * flicker
            for (y in 0 until h) for (x in 0 until w) {
                val i = y * w + x
                val a = Math.max(0f, 1f - Math.hypot((x - x1).toDouble(), (y - y1).toDouble()).toFloat() / reach)
                val b = Math.max(0f, 1f - Math.hypot((x - x2).toDouble(), (y - y2).toDouble()).toFloat() / reach)
                val glow = (a * a + b * b) * power
                if (glow <= 0f) continue
                val c = px[i]
                // screen blend with orange light
                val r = (c shr 16) and 255
                val g = (c shr 8) and 255
                val bl = c and 255
                val k = Math.min(1f, glow)
                px[i] = argb(c ushr 24, r + ((255 - r) * k).toInt(), g + ((255 - g) * k * 0.55f).toInt(), bl + ((255 - bl) * k * 0.15f).toInt())
            }
        }
        "Strobe" -> {
            val period = 0.4f - amount * 0.3f
            if ((time / period).toInt() % 2 == 1) for (i in 0 until n) px[i] = px[i] and -16777216
        }
    }
}
