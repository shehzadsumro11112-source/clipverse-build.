package com.clipverse.app.studio

/* Moving, sizing and layering pictures by touch. No Android classes here, so it can be tested alone. */

/** Where a picture sits: offset (fractions of the frame), size and turn, as the Layouter stores them. */
data class Placement(val x: Float, val y: Float, val scale: Float, val rotation: Float)

const val MIN_SCALE = 0.05f
const val MAX_SCALE = 8f
const val MIN_TEXT = 0.02f
const val MAX_TEXT = 0.8f

/**
 * The placement after the picture was moved by ([dx], [dy]) pixels, made [factor] times larger and
 * turned by [turn] degrees about the middle of what is seen. ([cx], [cy]) is that middle in frame
 * pixels and [w] x [h] the frame.
 */
fun place(start: Placement, cx: Float, cy: Float, w: Float, h: Float, dx: Float, dy: Float, factor: Float, turn: Float): Placement {
    val scale = Math.max(MIN_SCALE, Math.min(MAX_SCALE, start.scale * factor))
    val k = scale / start.scale
    // from the point the Layouter turns the picture about to the middle of what is seen
    val ax = cx - (w / 2f + start.x * w)
    val ay = cy - (h / 2f + start.y * h)
    val angle = Math.toRadians(turn.toDouble())
    val cos = Math.cos(angle).toFloat()
    val sin = Math.sin(angle).toFloat()
    val px = cx + dx - (ax * cos - ay * sin) * k
    val py = cy + dy - (ax * sin + ay * cos) * k
    return Placement((px - w / 2f) / w, (py - h / 2f) / h, scale, start.rotation + turn)
}

/**
 * Applies the difference between [from] and [to] to a clip that started as [start]; a clip with
 * keyframes keeps its movement, the whole path is moved, sized and turned.
 */
fun Clip.applyPlacement(start: Clip, from: Placement, to: Placement) {
    if (start.keys.isEmpty()) {
        x = to.x
        y = to.y
        scale = to.scale
        rotation = to.rotation
        return
    }
    val k = to.scale / from.scale
    keys = start.keys.map {
        it.copy(x = it.x + to.x - from.x, y = it.y + to.y - from.y,
            scale = Math.max(MIN_SCALE, Math.min(MAX_SCALE, it.scale * k)), rotation = it.rotation + to.rotation - from.rotation)
    }
}

/**
 * Brings a picture one layer forward ([step] = -1) or sends it back (+1). Clips in the way change
 * places with it. False when a track is locked, there is no such layer or nothing fits.
 */
fun Project.shiftLayer(clip: Clip, step: Int): Boolean {
    val from = clip.track
    // tracks that are not added (V5–V8) are skipped
    var to = from + step
    while (to in 0 until VIDEO_TRACKS && !present[to]) to += step
    if (to < 0 || to >= VIDEO_TRACKS || from >= VIDEO_TRACKS || locked[from] || locked[to]) return false
    fun overlap(a: Clip, b: Clip) = a.start < b.end - 0.001f && b.start < a.end - 0.001f
    val inWay = clips.filter { it.track == to && overlap(it, clip) }
    val others = clips.filter { it.track == from && it.id != clip.id }
    if (inWay.any { moving -> others.any { overlap(moving, it) } }) return false
    for (c in inWay) c.track = from
    clip.track = to
    return true
}

/**
 * The track for a new picture on top of what is there between [start] and [start] + [duration]:
 * V1 when nothing is there, else the closest free track above; if none is free above, any free one.
 * -1 when every track is taken or locked.
 */
fun Project.layerTrack(start: Float, duration: Float): Int {
    val end = start + duration
    fun busy(track: Int) = clips.filter { it.track == track && it.start < end - 0.001f && start < it.end - 0.001f }
    val free = (V1 downTo 0).filter { !locked[it] && busy(it).isEmpty() }
    // titles and captions stay above; a new picture only has to be above the other pictures
    val top = (0 until VIDEO_TRACKS).firstOrNull { t -> busy(t).any { it.assetId != -1 } } ?: VIDEO_TRACKS
    return free.firstOrNull { it < top && it != T1 } ?: free.firstOrNull { it != T1 } ?: free.firstOrNull() ?: -1
}

/**
 * Left, top, right, bottom of what is not see-through, or null. A row or column needs a few such
 * pixels to count, so specks left over by a chroma key do not stretch the box.
 */
fun opaqueBox(px: IntArray, w: Int, h: Int): IntArray? {
    val columns = IntArray(w)
    val rows = IntArray(h)
    for (y in 0 until h) for (x in 0 until w) {
        if (px[y * w + x] ushr 24 > 40) {
            columns[x]++
            rows[y]++
        }
    }
    val needX = Math.max(2, h / 90)
    val needY = Math.max(2, w / 90)
    val left = columns.indexOfFirst { it >= needX }
    val top = rows.indexOfFirst { it >= needY }
    if (left < 0 || top < 0) return null
    return intArrayOf(left, top, columns.indexOfLast { it >= needX } + 1, rows.indexOfLast { it >= needY } + 1)
}
