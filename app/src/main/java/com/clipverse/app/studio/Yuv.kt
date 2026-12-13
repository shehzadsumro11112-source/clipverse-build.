package com.clipverse.app.studio

/** One decoded YUV 4:2:0 picture, planes copied into plain arrays. */
class YuvPlanes {
    var y = ByteArray(0)
    var u = ByteArray(0)
    var v = ByteArray(0)
    var yRow = 0
    var yPixel = 1
    var uRow = 0
    var uPixel = 1
    var vRow = 0
    var vPixel = 1
    /** 1 for 10-bit (P010) pictures: the high byte of each value is used */
    var high = 0
}

/** Limited-range YUV to ARGB, cropping and scaling (nearest pixel) in one pass. */
fun yuvToArgb(
    p: YuvPlanes, cropLeft: Int, cropTop: Int, cropW: Int, cropH: Int,
    outW: Int, outH: Int, out: IntArray, hd: Boolean
) {
    val rv = if (hd) 459 else 409
    val gu = if (hd) 55 else 100
    val gv = if (hd) 136 else 208
    val bu = if (hd) 541 else 516
    val xs = IntArray(outW) { cropLeft + (it.toLong() * cropW / outW).toInt() }
    var n = 0
    for (row in 0 until outH) {
        val sy = cropTop + (row.toLong() * cropH / outH).toInt()
        val yBase = sy * p.yRow + p.high
        val uBase = (sy / 2) * p.uRow + p.high
        val vBase = (sy / 2) * p.vRow + p.high
        for (col in 0 until outW) {
            val sx = xs[col]
            val c = ((p.y[yBase + sx * p.yPixel].toInt() and 255) - 16) * 298 + 128
            val d = (p.u[uBase + (sx / 2) * p.uPixel].toInt() and 255) - 128
            val e = (p.v[vBase + (sx / 2) * p.vPixel].toInt() and 255) - 128
            var r = (c + rv * e) shr 8
            var g = (c - gu * d - gv * e) shr 8
            var b = (c + bu * d) shr 8
            if (r < 0) r = 0 else if (r > 255) r = 255
            if (g < 0) g = 0 else if (g > 255) g = 255
            if (b < 0) b = 0 else if (b > 255) b = 255
            out[n++] = -16777216 or (r shl 16) or (g shl 8) or b
        }
    }
}
