package com.clipverse.app.feature.proeditor

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/*
 * A film of three hours is millions of pixels wide when one second can be seen well, but Compose cannot measure a part that is wider than about
 * 260,000 pixels (the app closes). So only a WINDOW of the timeline exists: a piece around the screen. Every clip and bar is placed from the start
 * of that window, and a bar that is longer than the window is cut at its sides, far outside the screen.
 */

/** So wide may a project become when somebody zooms in (three hours: about 130 dp for one second). */
internal const val MOST_TIMELINE_PX = 4_000_000f
private const val WINDOW_PX = 150_000f
private const val NEAR_PX = 1_500f
private const val STEP_PX = 50_000f
/** longer parts are cut at the window */
private const val LONG_PX = 60_000f

/** [from] = where the window begins (pixels from the start of the project), [wide] = its width. [nearFrom] .. [nearTo] = the screen and a little more at each side. */
data class TimeWindow(val from: Float, val wide: Float, val nearFrom: Float = -1e9f, val nearTo: Float = 1e9f) {
    /** A clip or bar inside the window: [x] from the start of the window; [cut] = how much of its left side is not there. */
    fun part(left: Float, width: Float): Part {
        if (width <= LONG_PX || wide <= 0f) return Part(left - from, width, 0f)
        val l = left.coerceAtLeast(from).coerceAtMost(left + width - 1f)
        val r = (left + width).coerceAtMost(from + wide).coerceAtLeast(l + 1f)
        return Part(l - from, r - l, l - left)
    }
    /** is it near the screen? */
    fun has(left: Float, width: Float) = left + width >= nearFrom && left <= nearTo
}
data class Part(val x: Float, val width: Float, val cut: Float)

/** The window for a project that is [total] pixels wide, when the screen shows it from [seenFrom] on. It moves in big steps, so it seldom changes. */
internal fun timeWindow(total: Float, seenFrom: Float, seenTo: Float): TimeWindow {
    val all = max(1f, total)
    val n0 = (floor(seenFrom / NEAR_PX) - 1f) * NEAR_PX; val n1 = (floor(seenTo / NEAR_PX) + 2f) * NEAR_PX
    if (all <= WINDOW_PX) return TimeWindow(0f, all, n0, n1)
    val from = (floor(seenFrom / STEP_PX) * STEP_PX - STEP_PX).coerceIn(0f, floor((all - STEP_PX) / STEP_PX) * STEP_PX)
    return TimeWindow(from, min(WINDOW_PX, all - from), n0, n1)
}
