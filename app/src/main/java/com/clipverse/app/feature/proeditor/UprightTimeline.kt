@file:OptIn(ExperimentalFoundationApi::class)

package com.clipverse.app.feature.proeditor

import android.net.Uri
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.splineBasedDecay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Colours and sizes of the upright editor. */
internal object Up {
    val Bg = Color(0xFF0D0D13)
    val Panel = Color(0xFF15151E)
    val Tile = Color(0xFF242431)
    val LaneBg = Color(0xFF181821)
    val Soft = Color(0xFF9292A4)
    val Violet = Color(0xFF7C5CFF)
    val RulerH = 26.dp
    val StripH = 56.dp
    val BarH = 32.dp
    val Gap = 6.dp
    val TileW = 46.dp
    val HandleW = 16.dp
    val StripTop = 8.dp
    const val DpPerSecond = 64f
}

/** What the upright timeline can ask for. Times are timeline ms unless a name says otherwise. */
class UprightActions(
    val scrubStart: () -> Unit = {},
    val scrub: (Long) -> Unit = {},
    val scrubEnd: () -> Unit = {},
    val selectClip: (Long?) -> Unit = {},
    /** an edge of a clip was pulled: the used part of its file (source ms), and where the playhead belongs now */
    val trimClip: (id: Long, fromMs: Long, toMs: Long, playheadMs: Long) -> Unit = { _, _, _, _ -> },
    /** the picture at the edge that is being pulled (null = nothing is pulled any more) */
    val edgeLook: (Uri?, Long) -> Unit = { _, _ -> },
    val moveClip: (id: Long, to: Int) -> Unit = { _, _ -> },
    val addClip: () -> Unit = {},
    val cut: (Long) -> Unit = {},
    val muteAll: () -> Unit = {},
    val cover: () -> Unit = {},
    val addAudio: () -> Unit = {},
    val addText: () -> Unit = {},
    val gestureStart: () -> Unit = {},
    val selectLayer: (Long) -> Unit = {},
    val moveLayer: (Long, Long) -> Unit = { _, _ -> },
    val resizeLayer: (Long, Long, Long) -> Unit = { _, _, _ -> },
    val selectPhoto: (Long) -> Unit = {},
    val movePhoto: (Long, Long) -> Unit = { _, _ -> },
    val resizePhoto: (Long, Long, Long) -> Unit = { _, _, _ -> },
    /** 0 = the first music track */
    val selectSound: (Long) -> Unit = {},
    val moveSound: (Long, Long) -> Unit = { _, _ -> },
    val resizeSound: (Long, Long, Long) -> Unit = { _, _, _ -> },
    val moveVoice: (Long) -> Unit = {},
    val removeVoice: () -> Unit = {},
    val selectText: (Long) -> Unit = {},
    val moveText: (Long, Long) -> Unit = { _, _ -> },
    val resizeText: (Long, Long, Long) -> Unit = { _, _, _ -> }
)

/** Does the track still run on after a quick finger? Then the next touch only stops it: it must not catch an edge that happens to pass under it. */
private val LocalRunning = staticCompositionLocalOf<() -> Boolean> { { false } }

/** The edge of a clip under a finger. [from] .. [to] = the used part of its file (source ms). */
internal class Pull(
    val id: Long, val left: Boolean, val from: Long, val to: Long,
    val from0: Long, val speed: Float, val offset0: Float, val finger: Float, val done: Boolean = false
) {
    fun copy(from: Long = this.from, to: Long = this.to, offset0: Float = this.offset0, finger: Float = this.finger, done: Boolean = this.done) =
        Pull(id, left, from, to, from0, speed, offset0, finger, done)
}

/** A clip that is carried to another place: all clips are small squares then. [finger] and [left] are pixels from the start of the track. */
internal data class Carry(val id: Long, val order: List<Long>, val finger: Float, val left: Float)

/**
 * The timeline of the upright editor: the playhead stands still in the middle and the tracks run under it, from the first to the last picture.
 *  - one finger sideways: the time; two fingers: smaller / bigger; up / down: the other tracks
 *  - tap a clip: it is chosen; pull its white edges: shorter / longer; hold it: carry it to another place
 *  - hold a layer / photo / sound / text bar: move it in time; pull its edges: shorter / longer
 *  - the small white button on a cut: the transition
 * Nothing here changes the project while a finger is still pulling an edge of a clip (every change of the clips loads the player again): the new length is set when it is let go.
 */
@Composable
fun UprightTimeline(
    state: EditorState,
    positionMs: () -> Long,
    scroll: ScrollState,
    act: UprightActions,
    modifier: Modifier = Modifier,
    hint: String? = null                // a few words at the bottom, for people who are new here
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val totalMs = state.totalMs
    val base = with(density) { Up.DpPerSecond.dp.toPx() } / 1000f
    val mostZoom = (MOST_TIMELINE_PX / (max(1L, totalMs) * base)).coerceAtMost(6f)
    var zoomWish by remember { mutableFloatStateOf(1f) }
    val zoom = zoomWish.coerceIn(min(0.08f, mostZoom), mostZoom)
    val ppm = base * zoom

    var pull by remember { mutableStateOf<Pull?>(null) }
    var carry by remember { mutableStateOf<Carry?>(null) }
    val shown = pull?.let { p -> state.clips.map { if (it.id == p.id) it.copy(startMs = p.from, endMs = p.to) else it } } ?: state.clips

    val clipsNow by rememberUpdatedState(state.clips)
    val chosenNow by rememberUpdatedState(state.selectedClipId)
    // the pulled clip stays as it was let go until the project has the new length: no jump in between
    fun settle(before: List<Clip>) = scope.launch {
        var n = 0
        while (clipsNow === before && n < 40) { withFrameNanos { }; n++ }
        withFrameNanos { }
        if (pull?.done == true) pull = null
        delay(450)                      // until then the player shows its own picture again
        if (pull == null) act.edgeLook(null, 0L)
    }

    BoxWithConstraints(modifier.background(Up.Bg).clipToBounds()) {
        val half = constraints.maxWidth / 2f
        val wide = constraints.maxWidth.toFloat()
        val viewH = maxHeight
        // where time 0 is on the screen now
        val offsetNow: () -> Float = {
            val p = pull
            if (p != null) p.offset0 + (if (p.left) (p.from - p.from0) / p.speed * ppm else 0f) else half - positionMs() * ppm
        }
        val offsetLast by rememberUpdatedState(offsetNow)
        val ppmLast by rememberUpdatedState(ppm)
        val totalLast by rememberUpdatedState(totalMs)
        val posLast by rememberUpdatedState(positionMs)
        val actLast by rememberUpdatedState(act)
        val shownLast by rememberUpdatedState(shown)

        // ---- one finger: the time (it runs on a little when it is let go), two fingers: the size
        var run by remember { mutableStateOf<Job?>(null) }
        val scrubber: suspend PointerInputScope.() -> Unit = {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                run?.cancel(); run = null
                var scrubbing = false
                var px = 0f
                var py = 0f
                var at = 0f
                val slop = viewConfiguration.touchSlop
                val speed = VelocityTracker()
                do {
                    val event = awaitPointerEvent()
                    if (event.changes.any { it.isConsumed }) break                  // an edge, a held bar or the up / down scroll has this finger
                    if (event.changes.count { it.pressed } >= 2) {
                        val z = event.calculateZoom()
                        if (z != 1f) zoomWish = (zoomWish * z).coerceIn(0.08f, 6f)
                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                    } else {
                        event.changes.firstOrNull()?.let { speed.addPointerInputChange(it) }
                        val pan = event.calculatePan()
                        px += pan.x; py += pan.y
                        if (!scrubbing && abs(py) > slop && abs(py) > abs(px)) break
                        if (scrubbing || (abs(px) > slop && abs(px) >= abs(py))) {
                            if (!scrubbing) { scrubbing = true; at = posLast().toFloat(); actLast.scrubStart() }
                            at = (at - pan.x / ppmLast).coerceIn(0f, totalLast.toFloat())
                            actLast.scrub(at.toLong())
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    }
                } while (event.changes.any { it.pressed })
                if (scrubbing) {
                    val v = speed.calculateVelocity().x
                    if (abs(v) < 400f) actLast.scrubEnd()
                    else run = scope.launch {
                        try {
                            var last = 0f
                            AnimationState(0f, -v).animateDecay(splineBasedDecay(density)) {
                                at = (at + (value - last) / ppmLast).coerceIn(0f, totalLast.toFloat()); last = value
                                actLast.scrub(at.toLong())
                                if (at <= 0f || at >= totalLast) cancelAnimation()
                            }
                        } finally { actLast.scrubEnd() }
                    }
                }
            }
        }

        // ---- a finger that pulls an edge or carries a clip to the side of the screen: the track runs on
        val side = with(density) { 40.dp.toPx() }
        val runOn = with(density) { 420.dp.toPx() }
        LaunchedEffect(pull != null && pull?.done == false, carry != null) {
            if (pull == null && carry == null) return@LaunchedEffect
            var t0 = withFrameNanos { it }
            while (true) {
                val t = withFrameNanos { it }
                val dt = ((t - t0) / 1e9f).coerceAtMost(0.05f); t0 = t
                val p = pull
                val c = carry
                if (p != null && !p.done) {
                    val over = when { p.finger < side -> (p.finger - side) / side; p.finger > wide - side -> (p.finger - wide + side) / side; else -> 0f }
                    if (over != 0f) {
                        val d = over.coerceIn(-1.5f, 1.5f) * runOn * dt
                        val q = pulled(p, shownLast.firstOrNull { it.id == p.id }, d / ppmLast)
                        val gone = (if (p.left) q.from - p.from else q.to - p.to) / p.speed * ppmLast
                        if (gone != 0f) { pull = q.copy(offset0 = q.offset0 - gone); actLast.edgeLook(clipsNow.firstOrNull { it.id == q.id }?.uri, if (q.left) q.from else q.to - 1L) }
                    }
                } else if (c != null) {
                    val cell = with(density) { (Up.StripH + Up.Gap).toPx() }
                    val x = offsetLast() + c.finger
                    val d = when { x < side -> runOn * dt; x > wide - side -> -runOn * dt; else -> 0f }
                    if (d != 0f && c.order.size * cell > wide * 0.8f) carry = carried(c.copy(left = c.left + d), cell) { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                } else if (p == null) return@LaunchedEffect
            }
        }

        CompositionLocalProvider(LocalRunning provides { run?.isActive == true }) { Column(Modifier.fillMaxSize()) {
            TimeRuler(totalMs, ppm, offsetNow, Modifier.fillMaxWidth().height(Up.RulerH).pointerInput(Unit, scrubber))
            Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)) {
                Box(
                    Modifier.fillMaxWidth().heightIn(min = viewH - Up.RulerH)
                        .pointerInput(Unit, scrubber)
                        .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { act.selectClip(null) }
                ) {
                    // what is on the screen only has to be known roughly (it decides which small pictures exist)
                    val seed by remember { derivedStateOf { (offsetLast() / 240f).roundToInt() } }
                    val seen = -seed * 240f - 360f to -seed * 240f + wide + 360f
                    val win = timeWindow(max(totalMs, shown.sumOf { it.timelineMs }) * ppm, seen.first, seen.second)
                    Box(
                        Modifier.padding(top = Up.StripTop, bottom = 14.dp).layout { m, c ->
                            val w = max(1, win.wide.roundToInt())
                            val p = m.measure(Constraints(w, w, 0, c.maxHeight))
                            layout(c.maxWidth, p.height) { p.place((offsetNow() + win.from).roundToInt(), 0) }
                        }
                    ) {
                        Column(Modifier.alpha(if (carry != null) 0.35f else 1f)) {
                            Spacer(Modifier.height(Up.StripH + 10.dp))
                            if (state.clips.isNotEmpty()) Lanes(state, ppm, wide, win, positionMs, offsetNow, act)
                        }
                        MainTrack(
                            clips = shown, state = state, ppm = ppm, seen = seen, win = win, pull = pull, carry = carry, act = act,
                            onPull = { id, left ->
                                val c = clipsNow.firstOrNull { it.id == id }
                                if (c != null) {
                                    val start = clipsNow.takeWhile { it.id != id }.sumOf { it.timelineMs }
                                    val o = offsetLast()
                                    pull = Pull(id, left, c.startMs, c.endMs, c.startMs, c.speed, o, o + (if (left) start else start + c.timelineMs) * ppmLast)
                                    act.scrubStart()
                                    act.edgeLook(c.uri, if (left) c.startMs else c.endMs - 1L)
                                }
                            },
                            onPulling = { dx ->
                                pull?.takeIf { !it.done }?.let { p ->
                                    val q = pulled(p.copy(finger = p.finger + dx), clipsNow.firstOrNull { it.id == p.id }, dx / ppmLast)
                                    pull = q
                                    if (q.from != p.from || q.to != p.to) act.edgeLook(clipsNow.firstOrNull { it.id == q.id }?.uri, if (q.left) q.from else q.to - 1L)
                                }
                            },
                            onPulled = {
                                val p = pull
                                val c = clipsNow.firstOrNull { it.id == p?.id }
                                if (p == null || c == null || (p.from == c.startMs && p.to == c.endMs)) { pull = null; act.edgeLook(null, 0L); act.scrubEnd() }
                                else {
                                    val start = clipsNow.takeWhile { it.id != p.id }.sumOf { it.timelineMs }
                                    pull = p.copy(done = true)
                                    settle(clipsNow)
                                    act.trimClip(p.id, p.from, p.to, playheadAfter(positionMs(), start, c.timelineMs, ((p.to - p.from) / p.speed).toLong(), p.left))
                                }
                            },
                            onHold = { x ->
                                var acc = 0f
                                val i = clipsNow.indexOfFirst { acc += it.timelineMs * ppmLast; x < acc }
                                // a finger that rests on an edge of the chosen clip holds the edge, not the clip
                                val chosen = clipsNow.indexOfFirst { it.id == chosenNow }
                                val edge = with(density) { Up.HandleW.toPx() }
                                val s = clipsNow.take(max(0, chosen)).sumOf { it.timelineMs } * ppmLast
                                val onEdge = chosen >= 0 && (x in s - edge..s || x in (s + clipsNow[chosen].timelineMs * ppmLast).let { it..it + edge })
                                if (i >= 0 && clipsNow.size > 1 && !onEdge && pull == null) {
                                    val cell = with(density) { (Up.StripH + Up.Gap).toPx() }
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    act.scrubStart(); act.scrubEnd()
                                    carry = Carry(clipsNow[i].id, clipsNow.map { it.id }, x, x - (i + 0.5f) * cell)
                                }
                            },
                            onCarry = { dx ->
                                carry?.let { c -> carry = carried(c.copy(finger = c.finger + dx), with(density) { (Up.StripH + Up.Gap).toPx() }) { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) } }
                            },
                            onDrop = { carry?.let { c -> carry = null; act.moveClip(c.id, c.order.indexOf(c.id)) } }
                        )
                        if (state.clips.isNotEmpty() && carry == null && win.from == 0f) SideTiles(state, act)
                    }
                    // always at hand at the right side: one more clip for the main track
                    if (pull == null && carry == null) Box(
                        Modifier.align(Alignment.TopEnd).padding(end = 10.dp).offset(y = Up.StripTop + (Up.StripH - 38.dp) / 2)
                            .size(38.dp).clip(RoundedCornerShape(9.dp)).background(Color.White).clickable(onClick = act.addClip),
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Filled.Add, "Add clip", tint = Color(0xFF15151E), modifier = Modifier.size(26.dp)) }
                }
            }
        } }
        if (state.clips.isEmpty()) Text(
            "Tap + to add a video", color = Up.Soft, fontSize = 13.sp, modifier = Modifier.align(Alignment.TopCenter).padding(top = Up.RulerH + Up.StripTop + 18.dp)
        )
        // the playhead
        if (carry == null && state.clips.isNotEmpty()) Canvas(Modifier.fillMaxSize()) {
            val top = (Up.RulerH - 4.dp).toPx()
            drawLine(Color(0x66000000), Offset(half, top), Offset(half, size.height), 4.dp.toPx(), StrokeCap.Round)
            drawLine(Color.White, Offset(half, top), Offset(half, size.height), 2.dp.toPx(), StrokeCap.Round)
        }
        if (hint != null && pull == null && carry == null) Text(
            hint, color = Color.White, fontSize = 11.sp, lineHeight = 14.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp, vertical = 6.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xF02D2A45)).padding(horizontal = 12.dp, vertical = 5.dp)
        )
        // more tracks below: a thin line at the side shows where we are
        if (scroll.maxValue > 0) {
            val vh = with(density) { (viewH - Up.RulerH).toPx() }
            Box(
                Modifier.align(Alignment.TopEnd).padding(end = 2.dp).offset {
                    IntOffset(0, (with(density) { Up.RulerH.toPx() } + (vh - vh * vh / (vh + scroll.maxValue)) * scroll.value / max(1, scroll.maxValue)).roundToInt())
                }.width(3.dp).height(with(density) { (vh * vh / (vh + scroll.maxValue)).toDp() }).clip(RoundedCornerShape(2.dp)).background(Color(0x66FFFFFF))
            )
        }
    }
}

/** The edge follows the finger by [ms] (timeline ms), inside the file and never shorter than 0.3 s. */
internal fun pulled(p: Pull, clip: Clip?, ms: Float): Pull {
    val c = clip ?: return p
    val d = (ms * p.speed).toLong()
    val least = (300 * p.speed).toLong().coerceAtLeast(1L)
    return if (p.left) p.copy(from = (p.from + d).coerceIn(min(c.ovSrcMs, p.to - least), p.to - least)) else p.copy(to = (p.to + d).coerceIn(p.from + least, max(p.from + least, c.sourceDurationMs)))
}

/** Where the playhead belongs after an edge was pulled: it stays on the picture that it was on, as far as that picture is still there. */
internal fun playheadAfter(pos: Long, clipStart: Long, oldLen: Long, newLen: Long, left: Boolean): Long = when {
    pos < clipStart -> pos
    pos >= clipStart + oldLen -> pos + newLen - oldLen                                    // later clips move with the cut
    left -> max(clipStart, pos + newLen - oldLen)
    else -> min(pos, clipStart + newLen - 1L)
}

/** The carried clip takes the place that is under the finger; [tick] when it changes its place. */
internal fun carried(c: Carry, cell: Float, tick: () -> Unit): Carry {
    val now = c.order.indexOf(c.id)
    val to = floor((c.finger - c.left) / cell).toInt().coerceIn(0, c.order.lastIndex)
    if (to == now) return c
    tick()
    return c.copy(order = c.order.toMutableList().apply { add(to, removeAt(now)) })
}

// ------------------------------------------------------------------ main track

@Composable
private fun MainTrack(
    clips: List<Clip>, state: EditorState, ppm: Float, seen: Pair<Float, Float>, win: TimeWindow, pull: Pull?, carry: Carry?, act: UprightActions,
    onPull: (Long, Boolean) -> Unit, onPulling: (Float) -> Unit, onPulled: () -> Unit,
    onHold: (Float) -> Unit, onCarry: (Float) -> Unit, onDrop: () -> Unit
) {
    val density = LocalDensity.current
    val hold by rememberUpdatedState(onHold)
    val winNow by rememberUpdatedState(win)
    val move by rememberUpdatedState(onCarry)
    val drop by rememberUpdatedState(onDrop)
    Box(
        Modifier.fillMaxWidth().height(Up.StripH).pointerInput(Unit) {
            detectDragGesturesAfterLongPress(onDragStart = { hold(it.x + winNow.from) }, onDragEnd = { drop() }, onDragCancel = { drop() }) { c, d -> c.consume(); move(d.x) }
        }
    ) {
        if (carry != null) { CarryRow(carry, state.clips, from = win.from); return@Box }
        var x = 0f
        clips.forEach { c ->
            val left = x
            val w = c.timelineMs * ppm
            x += w
            if (left + w >= seen.first && left <= seen.second) key(c.id) {
                ClipPictures(
                    c, left, w, ppm, seen, win, chosen = c.id == state.selectedClipId,
                    onClick = { act.selectClip(if (c.id == state.selectedClipId) null else c.id) }
                )
            }
        }
        // the chosen clip: a white frame with an edge to pull on each side
        val at = clips.indexOfFirst { it.id == state.selectedClipId }
        if (at >= 0) {
            val c = clips[at]
            val left = clips.take(at).sumOf { it.timelineMs } * ppm
            val w = c.timelineMs * ppm
            val p = win.part(left, w)
            key("frame", c.id) {
                Box(
                    Modifier.offset { IntOffset(p.x.roundToInt(), 0) }.width(with(density) { p.width.toDp() }).height(Up.StripH).zIndex(1f)
                        .drawBehind {
                            val t = 2.dp.toPx()
                            drawLine(Color.White, Offset(0f, t / 2), Offset(size.width, t / 2), t); drawLine(Color.White, Offset(0f, size.height - t / 2), Offset(size.width, size.height - t / 2), t)
                        }
                ) {
                    Text(
                        seconds(c.timelineMs), color = Color.White, fontSize = 10.sp, lineHeight = 11.sp, maxLines = 1, softWrap = false,
                        modifier = Modifier.padding(5.dp).clip(RoundedCornerShape(3.dp)).background(Color(0xAA000000)).padding(horizontal = 4.dp, vertical = 1.dp)
                    )
                }
                Edge(true, "Clip start", Modifier.offset { IntOffset((left - win.from - Up.HandleW.toPx()).roundToInt(), 0) }.zIndex(2f), Up.StripH, { onPull(c.id, true) }, onPulling, onPulled)
                Edge(false, "Clip end", Modifier.offset { IntOffset((left - win.from + w).roundToInt(), 0) }.zIndex(2f), Up.StripH, { onPull(c.id, false) }, onPulling, onPulled)
            }
        }
        // the small white button on every cut
        if (pull == null) {
            var cut = 0f
            clips.forEachIndexed { i, c ->
                cut += c.timelineMs * ppm
                val here = cut
                if (i < clips.lastIndex && at != i && at != i + 1 && here in seen.first..seen.second) key("cut", c.id) {
                    CutButton(c.transition, { act.cut(c.id) }, Modifier.offset { IntOffset((here - win.from - 17.dp.toPx()).roundToInt(), 0) }.zIndex(1f))
                }
            }
        }
    }
}

/** The pictures of one clip. Only those near the screen exist. */
@Composable
private fun ClipPictures(clip: Clip, left: Float, width: Float, ppm: Float, seen: Pair<Float, Float>, win: TimeWindow, chosen: Boolean, onClick: () -> Unit) {
    val density = LocalDensity.current
    val one = with(density) { Up.StripH.toPx() }
    val gap = with(density) { 1.dp.toPx() }
    val count = max(1, ceil(width / one).toInt())
    val first = max(0, floor((seen.first - left) / one).toInt())
    val last = min(count - 1, ceil((seen.second - left) / one).toInt())
    val p = win.part(left, width)
    Box(
        Modifier.offset { IntOffset((p.x + gap).roundToInt(), 0) }.width(with(density) { (p.width - 2 * gap).coerceAtLeast(2f).toDp() }).height(Up.StripH)
            .clip(RoundedCornerShape(if (chosen) 0.dp else 5.dp)).background(Up.Tile)
            .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }, onClick = onClick)
    ) {
        for (i in first..last) {
            val ms = (clip.startMs + (i + 0.5f) * one / ppm * clip.speed).toLong().coerceIn(clip.startMs, max(clip.startMs, clip.endMs - 1))
            FrameThumb(clip.uri, ms, clip.startMs, Modifier.offset { IntOffset((i * one - p.cut).roundToInt(), 0) }.size(Up.StripH))
        }
        Row(Modifier.align(Alignment.BottomStart).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            if (clip.speed != 1f) Tag(String.format(Locale.US, if (clip.speed * 10 % 10 == 0f) "%.0fx" else "%.1fx", clip.speed), Color(0xAA000000))
            if (clip.volume == 0f) Box(Modifier.clip(RoundedCornerShape(3.dp)).background(Color(0xAA000000)).padding(2.dp)) { Icon(Icons.Filled.VolumeOff, null, tint = Color.White, modifier = Modifier.size(9.dp)) }
            if (clip.filter > 0) filterDefs.getOrNull(clip.filter)?.let { Tag(it.name, Color(0xCC8E4DE0)) }
        }
    }
}

internal fun seconds(ms: Long) = if (ms < 600_000L) String.format(Locale.US, "%.1fs", ms / 1000f) else formatTime(ms)

@Composable
internal fun Tag(text: String, bg: Color) = Text(
    text, color = Color.White, fontSize = 9.sp, lineHeight = 10.sp, maxLines = 1, softWrap = false,
    modifier = Modifier.clip(RoundedCornerShape(3.dp)).background(bg).padding(horizontal = 4.dp, vertical = 1.dp)
)

/** A white edge to pull. */
@Composable
internal fun Edge(left: Boolean, name: String, modifier: Modifier, tall: Dp, onStart: () -> Unit, onDrag: (Float) -> Unit, onEnd: () -> Unit) {
    val start by rememberUpdatedState(onStart)
    val drag by rememberUpdatedState(onDrag)
    val end by rememberUpdatedState(onEnd)
    val running by rememberUpdatedState(LocalRunning.current)
    Box(
        modifier.width(Up.HandleW).height(tall)
            .clip(if (left) RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp) else RoundedCornerShape(topEnd = 6.dp, bottomEnd = 6.dp)).background(Color.White)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (running()) return@awaitEachGesture
                    var pulling = false
                    var sum = Offset.Zero
                    val least = 3.dp.toPx()                          // a finger on an edge means the edge: it follows almost at once
                    try {
                        while (true) {
                            val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!c.pressed) { if (pulling) c.consume(); break }
                            if (c.isConsumed) break
                            val d = c.positionChange()
                            sum += d
                            if (!pulling && abs(sum.y) > viewConfiguration.touchSlop && abs(sum.y) > abs(sum.x) * 2) break          // up / down: the other tracks
                            if (!pulling && abs(sum.x) > least) { pulling = true; start(); drag(sum.x); c.consume() }
                            else if (pulling) { if (d.x != 0f) drag(d.x); c.consume() }
                        }
                    } finally { if (pulling) end() }          // also when the edge goes away under the finger: nothing may stay half pulled
                }
            }
            .semantics { contentDescription = name },
        contentAlignment = Alignment.Center
    ) { Box(Modifier.width(3.dp).height(14.dp).clip(RoundedCornerShape(2.dp)).background(Color(0xFF3A3A48))) }
}

/** White square on a cut: a line without a transition, the transition's own sign with one. */
@Composable
private fun CutButton(transition: Int, onClick: () -> Unit, modifier: Modifier) {
    Box(modifier.width(34.dp).height(Up.StripH).clickable(indication = null, interactionSource = remember { MutableInteractionSource() }, onClick = onClick), contentAlignment = Alignment.Center) {
        Box(Modifier.size(22.dp).clip(RoundedCornerShape(6.dp)).background(Color.White), contentAlignment = Alignment.Center) {
            if (hasTransition(transition)) Icon(transitionIcons.getOrElse(transition) { transitionIcons[14] }, "Transition " + transitionNameOf(transition), tint = Up.Violet, modifier = Modifier.size(15.dp))
            else Icon(CutSign, "Add transition", tint = Color(0xFF15151E), modifier = Modifier.size(14.dp))
        }
    }
}

/** Our own sign for "a cut": two halves with a line between them. */
private val CutSign: ImageVector by lazy {
    ImageVector.Builder("cut", 14.dp, 14.dp, 14f, 14f).apply {
        fun part(x0: Float, x1: Float, y0: Float, y1: Float) = addPath(
            androidx.compose.ui.graphics.vector.PathBuilder().apply { moveTo(x0, y0); lineTo(x1, y0); lineTo(x1, y1); lineTo(x0, y1); close() }.nodes,
            fill = androidx.compose.ui.graphics.SolidColor(Color.Black)
        )
        part(6.1f, 7.9f, 0.5f, 13.5f); part(1f, 4.2f, 4.2f, 9.8f); part(9.8f, 13f, 4.2f, 9.8f)
    }.build()
}

/** While a clip is carried: every clip is one small square; the carried one is under the finger. */
@Composable
internal fun CarryRow(c: Carry, clips: List<Clip>, tall: Dp = Up.StripH, from: Float = 0f) {
    val density = LocalDensity.current
    val cell = with(density) { (tall + Up.Gap).toPx() }
    val size = with(density) { tall.toPx() }
    clips.forEach { clip ->
        key(clip.id) {
            val mine = clip.id == c.id
            val home = c.left + (c.order.indexOf(clip.id)) * cell + (cell - size) / 2
            val x by animateFloatAsState(if (mine) c.finger - size / 2 else home, if (mine) androidx.compose.animation.core.snap() else androidx.compose.animation.core.tween(160), label = "place")
            Box(
                Modifier.offset { IntOffset((x - from).roundToInt(), if (mine) -8.dp.roundToPx() else 0) }.zIndex(if (mine) 2f else 1f).size(tall)
                    .clip(RoundedCornerShape(7.dp)).background(Up.Tile).then(if (mine) Modifier.border(2.dp, Color.White, RoundedCornerShape(7.dp)) else Modifier)
            ) {
                FrameThumb(clip.uri, clip.startMs, clip.startMs, Modifier.fillMaxSize())
                Box(Modifier.align(Alignment.BottomEnd).padding(3.dp)) { Tag(seconds(clip.timelineMs), Color(0xAA000000)) }
            }
        }
    }
}

/** Left of the first clip: its own sound on / off, and the cover. */
@Composable
private fun SideTiles(state: EditorState, act: UprightActions) {
    val silent = state.clips.isNotEmpty() && state.clips.all { it.volume == 0f }
    Row(Modifier.offset(x = -(Up.TileW * 2 + 24.dp)).height(Up.StripH), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Column(
            Modifier.width(Up.TileW).fillMaxHeight().clip(RoundedCornerShape(8.dp)).background(Up.Tile).clickable(onClick = act.muteAll),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
        ) {
            Icon(if (silent) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp, null, tint = Color.White, modifier = Modifier.size(18.dp))
            Text(if (silent) "Unmute" else "Mute", color = Color(0xFFD4D4E0), fontSize = 10.sp, lineHeight = 13.sp, maxLines = 1, softWrap = false)
        }
        Box(Modifier.width(Up.TileW).fillMaxHeight().clip(RoundedCornerShape(8.dp)).background(Up.Tile).clickable(onClick = act.cover), contentAlignment = Alignment.Center) {
            var left = state.coverMs
            val c = state.clips.firstOrNull { x -> (left < x.timelineMs).also { if (!it) left -= x.timelineMs } } ?: state.clips.first()
            FrameThumb(c.uri, (c.startMs + left * c.speed).toLong().coerceIn(c.startMs, max(c.startMs, c.endMs - 1)), c.startMs, Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Color(0x80000000)))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Filled.Edit, null, tint = Color.White, modifier = Modifier.size(14.dp))
                Text("Cover", color = Color.White, fontSize = 10.sp, lineHeight = 13.sp, maxLines = 1, softWrap = false)
            }
        }
    }
}

// ------------------------------------------------------------------ the other tracks

private val LayerColor = Color(0xFF3657C8)
private val PhotoColor = Color(0xFFB0409A)
private val SoundColor = Color(0xFF1F7A8C)
private val VoiceColor = Color(0xFF7A5A1E)

private fun textColor(kind: TextKind) = when (kind) {
    TextKind.TEXT -> Color(0xFF8B4DF5)
    TextKind.CAPTION -> Color(0xFF3B6FD4)
    TextKind.STICKER -> Color(0xFFB97A12)
}

private fun textIcon(kind: TextKind) = when (kind) {
    TextKind.TEXT -> Icons.Filled.TextFields
    TextKind.CAPTION -> Icons.Filled.ClosedCaption
    TextKind.STICKER -> Icons.Filled.EmojiEmotions
}

@Composable
private fun Lanes(state: EditorState, ppm: Float, wide: Float, win: TimeWindow, positionMs: () -> Long, offsetNow: () -> Float, act: UprightActions) {
    // a moved bar holds on to the playhead and to the cuts
    val stops: () -> List<Long> = { ArrayList<Long>().apply { add(positionMs()); var t = 0L; add(t); state.clips.forEach { t += it.timelineMs; add(t) } } }
    state.overlays.forEach { o ->
        key("layer", o.id) {
            Lane {
                Bar(
                    o.timelineStartMs, o.timelineEndMs, ppm, win, LayerColor, o.id == state.selectedOverlayId, "Overlay  " + seconds(o.lengthMs), Icons.Filled.Layers, stops,
                    thumb = { m -> FrameThumb(o.uri, o.startMs, o.startMs, m) },
                    deco = if (o.keyframes.isEmpty()) null else { _ ->
                        val r = 5.dp.toPx()
                        o.keyframes.forEach { k ->
                            val x = k.tMs * ppm; val y = size.height / 2f
                            drawPath(Path().apply { moveTo(x, y - r); lineTo(x + r, y); lineTo(x, y + r); lineTo(x - r, y); close() }, Color.White)
                        }
                    },
                    onSelect = { act.selectLayer(o.id) }, onStart = act.gestureStart, onMove = { act.moveLayer(o.id, it) }, onResize = { a, b -> act.resizeLayer(o.id, a, b) }
                )
            }
        }
    }
    if (state.images.isNotEmpty()) {
        val (lane, count) = imageLaneMap(state.images)
        for (n in 0 until count) Lane {
            state.images.filter { lane[it.id] == n }.forEach { l ->
                key("photo", l.id) {
                    Bar(
                        l.startMs, l.endMs, ppm, win, PhotoColor, l.id == state.selectedImageId, "Photo", null, stops,
                        thumb = { m -> coil.compose.AsyncImage(l.uri, null, contentScale = ContentScale.Crop, modifier = m) },
                        onSelect = { act.selectPhoto(l.id) }, onStart = act.gestureStart, onMove = { act.movePhoto(l.id, it) }, onResize = { a, b -> act.resizePhoto(l.id, a, b) }
                    )
                }
            }
        }
    }
    if (state.audio == null && state.extraAudios.isEmpty()) EmptyLane("Add audio", Icons.Filled.MusicNote, win, offsetNow, act.addAudio)
    (listOfNotNull(state.audio?.let { 0L to it }) + state.extraAudios.map { it.id to it }).forEach { (id, a) ->
        key("sound", id) {
            val loud = rememberSoundPicture(a.uri)
            Lane {
                Bar(
                    a.startMs, a.startMs + a.barLengthMs(state.totalMs), ppm, win, SoundColor, state.selectedAudio && (state.selectedExtraId ?: 0L) == id, a.name, Icons.Filled.MusicNote, stops,
                    deco = { w ->
                        if (loud != null) { val off = -offsetNow() - a.startMs * ppm; soundLines(loud, a.inMs, ppm, off, off + wide, w) }
                        val ramp = Color.Black.copy(alpha = 0.3f)
                        val fi = (a.fadeInMs * ppm).coerceIn(0f, w); val fo = (a.fadeOutMs * ppm).coerceIn(0f, w)
                        if (fi > 0f) drawPath(Path().apply { moveTo(0f, 0f); lineTo(fi, 0f); lineTo(0f, size.height); close() }, ramp)
                        if (fo > 0f) drawPath(Path().apply { moveTo(w, 0f); lineTo(w - fo, 0f); lineTo(w, size.height); close() }, ramp)
                    },
                    onSelect = { act.selectSound(id) }, onStart = act.gestureStart, onMove = { act.moveSound(id, it) }, onResize = { s, e -> act.resizeSound(id, s, e) }
                )
            }
        }
    }
    state.voice?.let { v ->
        val loud = rememberSoundPicture(v.uri)
        Lane {
            Bar(
                v.startMs, v.startMs + v.barLengthMs(state.totalMs), ppm, win, VoiceColor, false, v.name.ifBlank { "Voice" }, Icons.Filled.Mic, stops,
                deco = { w -> if (loud != null) { val off = -offsetNow() - v.startMs * ppm; soundLines(loud, v.inMs, ppm, off, off + wide, w) } },
                onSelect = {}, onStart = act.gestureStart, onMove = act.moveVoice, onResize = null, onRemove = act.removeVoice
            )
        }
    }
    if (state.texts.isEmpty()) EmptyLane("Add text", Icons.Filled.TextFields, win, offsetNow, act.addText)
    else {
        val (lane, count) = textLanes(state.texts)
        for (n in 0 until count) Lane {
            state.texts.filter { lane[it.id] == n && (it.id == state.selectedTextId || win.has(it.startMs * ppm, (it.endMs - it.startMs) * ppm)) }.forEach { t ->          // (the words of a whole film are thousands of bars)
                key("text", t.id) {
                    Bar(
                        t.startMs, t.endMs, ppm, win, textColor(t.kind), t.id == state.selectedTextId, t.text, textIcon(t.kind), stops,
                        onSelect = { act.selectText(t.id) }, onStart = act.gestureStart, onMove = { act.moveText(t.id, it) }, onResize = { a, b -> act.resizeText(t.id, a, b) }
                    )
                }
            }
        }
    }
}

@Composable
private fun Lane(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth().height(Up.BarH)) { content() }
    Spacer(Modifier.height(Up.Gap))
}

/** An empty track, as long as the project; its words stay on the screen. */
@Composable
private fun EmptyLane(label: String, icon: ImageVector, win: TimeWindow, offsetNow: () -> Float, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().height(Up.BarH).clip(RoundedCornerShape(6.dp)).background(Up.LaneBg).clickable(onClick = onClick), contentAlignment = Alignment.CenterStart) {
        Row(
            Modifier.offset { IntOffset(max(0f, 8.dp.toPx() - offsetNow() - win.from).roundToInt(), 0) }.padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, null, tint = Up.Soft, modifier = Modifier.size(15.dp))
            Text("+ $label", color = Color(0xFFB9B9C8), fontSize = 12.sp, maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 6.dp))
        }
    }
    Spacer(Modifier.height(Up.Gap))
}

/** One bar on a track. Tap = choose, hold = move it in time, pull an edge of the chosen one = shorter / longer. */
@Composable
private fun Bar(
    from: Long, to: Long, ppm: Float, win: TimeWindow, color: Color, chosen: Boolean, label: String, icon: ImageVector?, stops: () -> List<Long>,
    onSelect: () -> Unit, onStart: () -> Unit, onMove: ((Long) -> Unit)?, onResize: ((Long, Long) -> Unit)?,
    thumb: (@Composable (Modifier) -> Unit)? = null, deco: (androidx.compose.ui.graphics.drawscope.DrawScope.(Float) -> Unit)? = null, onRemove: (() -> Unit)? = null
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val fromNow by rememberUpdatedState(from)
    val toNow by rememberUpdatedState(to)
    val ppmNow by rememberUpdatedState(ppm)
    val stopsNow by rememberUpdatedState(stops)
    val select by rememberUpdatedState(onSelect)
    val start by rememberUpdatedState(onStart)
    val move by rememberUpdatedState(onMove)
    val resize by rememberUpdatedState(onResize)
    val near = with(density) { 7.dp.toPx() }
    var held by remember { mutableStateOf(false) }
    var stuck by remember { mutableStateOf<Long?>(null) }
    // the time where this edge holds on, or the time itself
    fun hold(t: Long, len: Long): Long {
        val tol = near / ppmNow
        val s = stopsNow().firstOrNull { abs(t - it) < tol }?.let { it to it } ?: stopsNow().firstOrNull { len > 0L && abs(t + len - it) < tol }?.let { it to it - len }
        if (s?.first != stuck) { stuck = s?.first; if (s != null) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
        return s?.second ?: t
    }
    val seen = remember { BringIntoViewRequester() }
    LaunchedEffect(chosen) { if (chosen) runCatching { withFrameNanos { }; seen.bringIntoView() } }
    val x = (from * ppm - win.from).roundToInt()
    val wide = ((to - from) * ppm).coerceAtLeast(with(density) { 6.dp.toPx() })
    val p = win.part(from * ppm, wide)
    val shape = RoundedCornerShape(if (chosen) 0.dp else 6.dp)
    Row(
        Modifier.offset { IntOffset(p.x.roundToInt(), if (held) -2.dp.roundToPx() else 0) }.width(with(density) { p.width.toDp() }).height(Up.BarH).zIndex(if (chosen) 1f else 0f)
            .bringIntoViewRequester(seen).alpha(if (held) 0.85f else 1f)
            .clip(shape).background(color)
            .then(if (deco == null) Modifier else Modifier.drawBehind { if (p.cut == 0f) deco(wide) else { drawContext.transform.translate(-p.cut, 0f); deco(wide); drawContext.transform.translate(p.cut, 0f) } })
            .then(if (chosen) Modifier.border(2.dp, Color.White, shape) else Modifier)
            .pointerInput(Unit) {
                var at = 0L
                var acc = 0f
                detectDragGesturesAfterLongPress(
                    onDragStart = { at = fromNow; acc = 0f; stuck = null; held = move != null; haptic.performHapticFeedback(HapticFeedbackType.LongPress); select(); if (move != null) start() },
                    onDragEnd = { held = false }, onDragCancel = { held = false }
                ) { c, d -> c.consume(); acc += d.x; move?.invoke(hold(at + (acc / ppmNow).toLong(), toNow - fromNow)) }
            }
            .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }, onClick = onSelect)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (thumb != null) thumb(Modifier.size(24.dp).clip(RoundedCornerShape(4.dp)))
        if (icon != null) Icon(icon, null, tint = Color.White, modifier = Modifier.padding(start = 4.dp).size(14.dp))
        Text(
            label, color = Color.White, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.weight(1f, fill = false).padding(start = 5.dp)
        )
        if (onRemove != null) Icon(Icons.Filled.Close, "Remove", tint = Color.White, modifier = Modifier.padding(start = 6.dp).size(18.dp).clickable(onClick = onRemove))
    }
    if (chosen && onResize != null) {
        var at by remember { mutableStateOf(0L) }
        var acc by remember { mutableFloatStateOf(0f) }
        Edge(true, "Bar start", Modifier.offset { IntOffset((x - Up.HandleW.toPx()).roundToInt(), 0) }.zIndex(2f), Up.BarH, { at = fromNow; acc = 0f; stuck = null; start() },
            { acc += it; resize?.invoke(hold(at + (acc / ppmNow).toLong(), 0L), toNow) }, {})
        Edge(false, "Bar end", Modifier.offset { IntOffset((x + wide).roundToInt(), 0) }.zIndex(2f), Up.BarH, { at = toNow; acc = 0f; stuck = null; start() },
            { acc += it; resize?.invoke(fromNow, hold(at + (acc / ppmNow).toLong(), 0L)) }, {})
    }
}

// ------------------------------------------------------------------ ruler

/** The times above the tracks, with a dot between two of them. */
@Composable
private fun TimeRuler(totalMs: Long, ppm: Float, offsetNow: () -> Float, modifier: Modifier) {
    val measurer = rememberTextMeasurer(cacheSize = 32)          // (it is drawn with every picture while the video plays)
    val style = remember { TextStyle(color = Color(0xFF8A8A9C), fontSize = 10.sp) }
    Canvas(modifier) {
        val perSec = ppm * 1000f
        val step = intArrayOf(1, 2, 5, 10, 15, 30, 60, 120, 300, 600, 1200, 1800).firstOrNull { it * perSec >= 60.dp.toPx() } ?: 3600
        val zero = offsetNow()
        val from = max(0, floor(-zero / perSec / step).toInt() - 1)
        val to = min(ceil(totalMs / 1000f / step).toInt() + 1, ceil((size.width - zero) / perSec / step).toInt() + 1)
        for (n in from..to) {
            val x = zero + n * step * perSec
            val t = measurer.measure(formatTime(n * step * 1000L), style)
            if (x + t.size.width > 0f && x - t.size.width < size.width) drawText(t, topLeft = Offset(x - t.size.width / 2f, (size.height - t.size.height) / 2f))
            drawCircle(Color(0xFF5A5A6B), 1.4.dp.toPx(), Offset(x + step * perSec / 2f, size.height / 2f))
        }
    }
}
