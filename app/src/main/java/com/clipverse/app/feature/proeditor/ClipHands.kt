package com.clipverse.app.feature.proeditor

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import kotlin.math.abs
import kotlin.math.max

/**
 * What a finger does with the clips of the main track in the landscape editor: pull an edge of the chosen clip (shorter / longer), or hold a clip and
 * carry it to another place. The upright editor works the same way (see [UprightTimeline]); the sums are shared.
 * Nothing changes the project while an edge is being pulled (every change of the clips loads the player again): the new length is set when it is let go.
 */
internal class ClipHands(
    private val haptic: HapticFeedback,
    private val clips: () -> List<Clip>,
    private val ppm: () -> Float,
    /** where time 0 is on the screen */
    private val offset: () -> Float,
    private val position: () -> Long,
    private val cell: Float,
    private val slop: Float,
    private val act: () -> ClipMoves,
    private val settle: (List<Clip>) -> Unit
) {
    var pull by mutableStateOf<Pull?>(null)
    var carry by mutableStateOf<Carry?>(null)
    var menuFor by mutableStateOf<Long?>(null)
    /** where the finger took the edge */
    var grabbedAt = 0f; private set
    private var held: Long? = null; private var heldAt = 0f; private var moved = 0f

    private fun startOf(id: Long) = clips().takeWhile { it.id != id }.sumOf { it.timelineMs }

    fun grab(id: Long, left: Boolean) {
        val c = clips().firstOrNull { it.id == id } ?: return
        val o = offset()
        pull = Pull(id, left, c.startMs, c.endMs, c.startMs, c.speed, o, o + (if (left) startOf(id) else startOf(id) + c.timelineMs) * ppm())
        grabbedAt = pull!!.finger
        act().begin()
        look(c.uri, left, c.startMs, c.endMs)
    }

    fun pullBy(dx: Float) {
        val p = pull?.takeIf { !it.done } ?: return
        val c = clips().firstOrNull { it.id == p.id } ?: return
        val q = pulled(p.copy(finger = p.finger + dx), c, dx / ppm())
        pull = q
        if (q.from != p.from || q.to != p.to) look(c.uri, q.left, q.from, q.to)
    }

    /** The finger is at the side of the screen: the track runs on by [d] pixels. */
    fun runOn(d: Float) {
        val p = pull?.takeIf { !it.done } ?: return
        val c = clips().firstOrNull { it.id == p.id } ?: return
        val q = pulled(p, c, d / ppm())
        val gone = (if (p.left) q.from - p.from else q.to - p.to) / p.speed * ppm()
        if (gone != 0f) { pull = q.copy(offset0 = q.offset0 - gone); look(c.uri, q.left, q.from, q.to) }
    }

    fun letGo() {
        val p = pull; val c = clips().firstOrNull { it.id == p?.id }
        if (p == null || c == null || (p.from == c.startMs && p.to == c.endMs)) { pull = null; act().look(null, 0L); act().end(); return }
        pull = p.copy(done = true)
        settle(clips())
        act().trim(p.id, p.from, p.to, playheadAfter(position(), startOf(p.id), c.timelineMs, ((p.to - p.from) / p.speed).toLong(), p.left))
    }

    /** A finger rests on the track at [x] (pixels from the start of the project). */
    fun hold(x: Float) {
        if (pull != null) return
        var acc = 0f
        val i = clips().indexOfFirst { acc += it.timelineMs * ppm(); x < acc }
        if (i < 0) return
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        held = clips()[i].id; heldAt = x; moved = 0f
    }

    fun carryBy(dx: Float) {
        val id = held ?: return
        moved += dx
        val now = carry
        if (now == null) {
            val i = clips().indexOfFirst { it.id == id }
            if (abs(moved) < slop || clips().size < 2 || i < 0) return
            act().begin(); act().end()
            carry = Carry(id, clips().map { it.id }, heldAt + moved, heldAt - (i + 0.5f) * cell)
        } else carry = carried(now.copy(finger = now.finger + dx), cell) { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    }

    fun drop() {
        val id = held; held = null
        val c = carry
        if (c != null) { carry = null; act().move(c.id, max(0, c.order.indexOf(c.id))) }
        else if (id != null && abs(moved) < slop) menuFor = id
    }

    private fun look(uri: Uri, left: Boolean, from: Long, to: Long) = act().look(uri, if (left) from else to - 1L)
}

/** What the page does with it. */
class ClipMoves(
    /** the finger begins / ends: the preview stands still in between */
    val begin: () -> Unit = {}, val end: () -> Unit = {},
    /** the used part of the file (source ms), and where the playhead belongs now */
    val trim: (id: Long, fromMs: Long, toMs: Long, playheadMs: Long) -> Unit = { _, _, _, _ -> },
    /** the picture at the edge that is being pulled (null = nothing is pulled any more) */
    val look: (Uri?, Long) -> Unit = { _, _ -> },
    val move: (id: Long, to: Int) -> Unit = { _, _ -> }
)
