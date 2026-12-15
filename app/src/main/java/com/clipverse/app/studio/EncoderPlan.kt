package com.clipverse.app.studio

/* Chooses how to ask the phone for a video of a given size. Pure Kotlin. */

const val AVC = "video/avc"
const val HEVC = "video/hevc"

/**
 * What one encoder of the phone says it can do with the wanted size.
 * upright / turned: 0 = no, 1 = size is listed, 2 = size and 30 fps are listed.
 */
class EncoderInfo(
    val name: String, val mime: String, val hardware: Boolean,
    val upright: Int, val turned: Int, val maxBitrate: Int
)

/** One try: encoder [name] (null = the phone's default), stored size, and whether it is stored sideways. */
data class Attempt(val name: String?, val mime: String, val width: Int, val height: Int, val turned: Boolean, val bitrate: Int)

fun normalBitrate(width: Int, height: Int): Int {
    val long = Math.max(width, height)
    return if (long > 2560) 40000000 else if (long > 1920) 20000000 else if (long > 1280) 12000000 else 6000000
}

/** The tries in the order to make them. Every try keeps the full resolution. */
fun planAttempts(encoders: List<EncoderInfo>, width: Int, height: Int, preferHevc: Boolean = false): List<Attempt> {
    val wanted = normalBitrate(width, height)
    val big = Math.max(width, height) > 1920
    val portrait = height > width

    class Ranked(val score: Int, val attempt: Attempt)

    val ranked = ArrayList<Ranked>()
    for (e in encoders) {
        for (turned in booleanArrayOf(false, true)) {
            if (turned && !portrait) continue
            val level = if (turned) e.turned else e.upright
            if (level == 0) continue
            // H.265 first when the user asked for smaller files (User Settings › Export)
            val codec = if (preferHevc) (if (e.mime == HEVC) 5000 else 0) else (if (e.mime == AVC) 10 else 0)
            val score = level * 1000 + (if (e.hardware) 100 else 0) + (if (turned) 0 else 20) + codec
            // H.265 needs fewer bits for the same picture
            val target = if (e.mime == HEVC) wanted * 3 / 4 else wanted
            val bitrate = if (e.maxBitrate > 0) Math.min(target, e.maxBitrate) else target
            ranked.add(Ranked(score, Attempt(e.name, e.mime, if (turned) height else width,
                if (turned) width else height, turned, bitrate)))
        }
    }
    val listed = ranked.sortedByDescending { it.score }.map { it.attempt }
    val result = ArrayList<Attempt>()
    val standard = Attempt(null, AVC, width, height, false, wanted)
    // up to 1080p the default encoder is what has been working, so it stays first (unless H.265 is wanted)
    if (!big && !preferHevc) result.add(standard)
    result.addAll(listed)
    if (!big && preferHevc) result.add(standard)
    // some phones accept a lower data rate than they were first asked for
    if (big) for (a in listed) result.add(a.copy(bitrate = Math.min(a.bitrate, 20000000)))
    // last resort: phones sometimes list less than they can do
    if (big) {
        result.add(standard.copy(bitrate = Math.min(wanted, 25000000)))
        result.add(Attempt(null, HEVC, width, height, false, 20000000))
        if (portrait) result.add(Attempt(null, AVC, height, width, true, 25000000))
    }
    return result.distinct()
}
