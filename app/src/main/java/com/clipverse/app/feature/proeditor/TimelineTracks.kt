package com.clipverse.app.feature.proeditor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val AudioColor = Color(0xFF1F7A8C)
private val VoiceColor = Color(0xFF2C47A8)
private val OverlayColor = Color(0xFF2D4AA0)
private val ImageColor = Color(0xFFB0409A)
private val SelectedBorder = Color.White

private fun textColor(kind: TextKind) = when (kind) {
    TextKind.TEXT -> Color(0xFF8B4DF5)
    TextKind.CAPTION -> Color(0xFF3B6FD4)
    TextKind.STICKER -> Color(0xFFC98A1B)
}

private fun textIcon(kind: TextKind) = when (kind) {
    TextKind.TEXT -> Icons.Filled.TextFields
    TextKind.CAPTION -> Icons.Filled.ClosedCaption
    TextKind.STICKER -> Icons.Filled.EmojiEmotions
}

/** Vertical layout of the timeline card (dp). Shared by TimelineView and the fixed "add" pills. */
object TimelineLayout {
    val RowsTop = 122.dp          // top of the first lane: 6 padding + 34 ruler + 14 gap + 60 strip + 8 gap
    val AudioH = 32.dp
    val Gap = 6.dp
    val LaneH = 30.dp
    const val MaxLanes = 2
    const val ImageMaxLanes = 3

    private val Lane: Dp get() = AudioH + Gap
    const val MaxOverlays = 6
    fun imageTop(overlayRows: Int): Dp = RowsTop + Lane * overlayRows
    fun audioTop(overlayRows: Int, imageLanes: Int = 0): Dp =
        imageTop(overlayRows) + if (imageLanes > 0) LaneH * imageLanes + Gap else 0.dp
    fun textTop(overlayRows: Int, hasVoice: Boolean, imageLanes: Int = 0, extraTracks: Int = 0): Dp =
        audioTop(overlayRows, imageLanes) + Lane * ((if (hasVoice) 2 else 1) + extraTracks)
    fun cardHeight(lanes: Int, overlayRows: Int, hasVoice: Boolean, imageLanes: Int = 0, extraTracks: Int = 0): Dp =
        textTop(overlayRows, hasVoice, imageLanes, extraTracks) + LaneH * max(1, lanes) + 10.dp
}

/** Puts overlapping pictures on different lanes. Returns layer id -> lane, and the number of lanes used. */
fun imageLaneMap(images: List<ImageLayer>): Pair<Map<Long, Int>, Int> {
    val laneEnds = ArrayList<Long>()
    val result = HashMap<Long, Int>()
    images.sortedBy { it.startMs }.forEach { t ->
        var lane = laneEnds.indexOfFirst { it <= t.startMs }
        if (lane == -1) {
            lane = if (laneEnds.size < TimelineLayout.ImageMaxLanes) { laneEnds.add(0L); laneEnds.lastIndex } else laneEnds.indices.minByOrNull { laneEnds[it] }!!
        }
        laneEnds[lane] = t.endMs
        result[t.id] = lane
    }
    return result to laneEnds.size
}

/** Puts overlapping texts on different lanes. Returns item id -> lane, and the number of lanes used (max 3). */
fun textLanes(texts: List<TextItem>): Pair<Map<Long, Int>, Int> {
    val laneEnds = ArrayList<Long>()
    val result = HashMap<Long, Int>()
    texts.sortedBy { it.startMs }.forEach { t ->
        var lane = laneEnds.indexOfFirst { it <= t.startMs }
        if (lane == -1) {
            lane = if (laneEnds.size < TimelineLayout.MaxLanes) { laneEnds.add(0L); laneEnds.lastIndex } else laneEnds.indices.minByOrNull { laneEnds[it] }!!
        }
        laneEnds[lane] = t.endMs
        result[t.id] = lane
    }
    return result to laneEnds.size
}

/**
 * Horizontal drag that reports a new time in ms: (value at drag start) + (finger distance / pxPerMs).
 * Uses rememberUpdatedState so the gesture is never restarted while the item moves under the finger.
 */
@Composable
private fun dragMs(pxPerMs: Float, currentMs: Long, onStart: () -> Unit, onChange: (Long) -> Unit): Modifier {
    val ppm by rememberUpdatedState(pxPerMs)
    val cur by rememberUpdatedState(currentMs)
    val start by rememberUpdatedState(onStart)
    val change by rememberUpdatedState(onChange)
    return Modifier.pointerInput(Unit) {
        var base = 0L
        var acc = 0f
        // only a SIDEWAYS drag moves the bar; an up / down drag is left to the timeline's vertical scroll
        detectHorizontalDragGestures(onDragStart = { base = cur; acc = 0f; start() }) { c, dx ->
            c.consume()
            acc += dx
            change(base + (acc / ppm).toLong())
        }
    }
}

/** Music / voice-over bar (inside the sliding content). Drag it left or right to change where it starts. */
@Composable
fun SoundLane(
    item: AudioItem?, totalMs: Long, pxPerMs: Float, color: Color, icon: ImageVector, selected: Boolean,
    onClick: () -> Unit, onRemove: () -> Unit, onGestureStart: () -> Unit, onMove: (Long) -> Unit, win: TimeWindow = TimeWindow(0f, 0f)
) {
    val density = LocalDensity.current
    Box(Modifier.fillMaxWidth().height(TimelineLayout.AudioH)) {
        if (item != null) {
            val lenMs = min(item.durationMs, max(totalMs - item.startMs, 300L))
            val whole = max(lenMs * pxPerMs, with(density) { 90.dp.toPx() })
            val p = win.part(item.startMs * pxPerMs, whole)
            val width = with(density) { p.width.toDp() }
            val drag = dragMs(pxPerMs, item.startMs, onGestureStart, onMove)
            val peaks = rememberWaveform(item)   // null for music; only a text-to-speech voice has a waveform
            val shownPart = (lenMs.toFloat() / item.durationMs.coerceAtLeast(1L)).coerceIn(0.02f, 1f)
            Row(
                Modifier
                    .offset { IntOffset(p.x.roundToInt(), 0) }
                    .width(width).height(TimelineLayout.AudioH)
                    .clip(RoundedCornerShape(8.dp)).background(color)
                    .then(
                        if (peaks != null) Modifier.drawBehind {
                            val n = peaks.size
                            val shown = (n * shownPart).toInt().coerceIn(1, n)
                            val slot = size.width / shown
                            val barW = (slot * 0.55f).coerceAtLeast(1f)
                            val mid = size.height / 2f
                            for (i in 0 until shown) {
                                val h = (peaks[i] * size.height * 0.78f).coerceAtLeast(2f)
                                val x = i * slot + slot / 2f
                                drawLine(Color.White.copy(alpha = 0.38f), androidx.compose.ui.geometry.Offset(x, mid - h / 2f), androidx.compose.ui.geometry.Offset(x, mid + h / 2f), strokeWidth = barW)
                            }
                        } else Modifier
                    )
                    .then(if (selected) Modifier.border(2.dp, SelectedBorder, RoundedCornerShape(8.dp)) else Modifier)
                    .clickable(onClick = onClick)
                    .then(drag)
                    // fade ramps: a subtle dark diagonal over the part where the sound is still getting louder / quieter
                    .then(
                        if (item.fadeInMs > 0L || item.fadeOutMs > 0L) Modifier.drawBehind {
                            val ramp = Color.Black.copy(alpha = 0.28f)
                            val fi = if (p.cut > 0f) 0f else (item.fadeInMs * pxPerMs).coerceIn(0f, size.width)
                            val fo = if (p.cut + p.width < whole - 1f) 0f else (item.fadeOutMs * pxPerMs).coerceIn(0f, size.width)
                            if (fi > 0f) drawPath(androidx.compose.ui.graphics.Path().apply {
                                moveTo(0f, 0f); lineTo(fi, 0f); lineTo(0f, size.height); close()
                            }, ramp)
                            if (fo > 0f) drawPath(androidx.compose.ui.graphics.Path().apply {
                                moveTo(size.width, 0f); lineTo(size.width - fo, 0f); lineTo(size.width, size.height); close()
                            }, ramp)
                        } else Modifier
                    )
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(icon, null, tint = Color.White, modifier = Modifier.size(16.dp))
                Text(
                    item.name, color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(horizontal = 6.dp)
                )
                Icon(Icons.Filled.Close, "Remove", tint = Color.White, modifier = Modifier.size(18.dp).clickable(onClick = onRemove))
            }
        }
    }
}

/**
 * Overlay-video bar (inside the sliding content). Tap = select, drag = move, and when selected
 * the handles on both ends trim it. Shows the first frame of the video at its left end.
 */
@Composable
fun OverlayLane(
    overlay: OverlayClip, selected: Boolean, pxPerMs: Float,
    onSelect: () -> Unit, onGestureStart: () -> Unit,
    onMove: (Long) -> Unit, onResize: (Long, Long) -> Unit, win: TimeWindow = TimeWindow(0f, 0f)
) {
    val density = LocalDensity.current
    Box(Modifier.fillMaxWidth().height(TimelineLayout.AudioH)) {
        run {
            val p = win.part(overlay.timelineStartMs * pxPerMs, max(overlay.lengthMs * pxPerMs, with(density) { 64.dp.toPx() }))
            val width = with(density) { p.width.toDp() }
            val shape = RoundedCornerShape(8.dp)
            val body = dragMs(pxPerMs, overlay.timelineStartMs, { onSelect(); onGestureStart() }, onMove)
            val left = dragMs(pxPerMs, overlay.timelineStartMs, onGestureStart) { onResize(it, overlay.timelineEndMs) }
            val right = dragMs(pxPerMs, overlay.timelineEndMs, onGestureStart) { onResize(overlay.timelineStartMs, it) }
            Box(
                Modifier
                    .offset { IntOffset(p.x.roundToInt(), 0) }
                    .width(width).height(TimelineLayout.AudioH)
            ) {
                Row(
                    Modifier
                        .fillMaxSize().clip(shape).background(OverlayColor)
                        .then(if (selected) Modifier.border(2.dp, SelectedBorder, shape) else Modifier)
                        .clickable(onClick = onSelect)
                        .then(body)
                        .padding(horizontal = if (selected) 16.dp else 4.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FrameThumb(overlay.uri, overlay.startMs, overlay.startMs, Modifier.size(26.dp).clip(RoundedCornerShape(5.dp)))
                    Icon(Icons.Filled.Layers, null, tint = Color.White, modifier = Modifier.padding(start = 6.dp).size(14.dp))
                    Text(
                        "Overlay", color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 4.dp)
                    )
                }
                // keyframes: small white diamonds on the bar (drawing only, they do not take touches)
                if (overlay.keyframes.isNotEmpty()) {
                    Box(
                        Modifier.matchParentSize().drawBehind {
                            val r = 5.dp.toPx()
                            overlay.keyframes.forEach { k ->
                                val cx = k.tMs * pxPerMs - p.cut
                                val cy = size.height / 2f
                                val d = androidx.compose.ui.graphics.Path().apply {
                                    moveTo(cx, cy - r); lineTo(cx + r, cy); lineTo(cx, cy + r); lineTo(cx - r, cy); close()
                                }
                                drawPath(d, Color.White)
                            }
                        }
                    )
                }
                if (selected) {
                    Handle(Modifier.align(Alignment.CenterStart).then(left))
                    Handle(Modifier.align(Alignment.CenterEnd).then(right))
                }
            }
        }
    }
}

@Composable
fun AudioLane(
    audio: AudioItem?, totalMs: Long, pxPerMs: Float, selected: Boolean = false,
    onClick: () -> Unit, onRemove: () -> Unit, onGestureStart: () -> Unit, onMove: (Long) -> Unit, win: TimeWindow = TimeWindow(0f, 0f)
) = SoundLane(audio, totalMs, pxPerMs, AudioColor, Icons.Filled.MusicNote, selected, onClick, onRemove, onGestureStart, onMove, win)

@Composable
fun VoiceLane(
    voice: AudioItem?, totalMs: Long, pxPerMs: Float,
    onRemove: () -> Unit, onGestureStart: () -> Unit, onMove: (Long) -> Unit, win: TimeWindow = TimeWindow(0f, 0f)
) = SoundLane(voice, totalMs, pxPerMs, VoiceColor, Icons.Filled.Mic, false, {}, onRemove, onGestureStart, onMove, win)

/**
 * Text lanes (inside the sliding content): every text / caption / sticker is a bar from its start to its end time.
 * Tap = select. Drag the bar = move it. A selected bar has handles on both ends to change its length.
 */
@Composable
fun TextLanes(
    texts: List<TextItem>, selectedId: Long?, pxPerMs: Float,
    onSelect: (TextItem) -> Unit, onGestureStart: () -> Unit,
    onMove: (Long, Long) -> Unit, onResize: (Long, Long, Long) -> Unit, win: TimeWindow = TimeWindow(0f, 0f)
) {
    val density = LocalDensity.current
    val (lanes, count) = textLanes(texts)
    Box(Modifier.fillMaxWidth().height(TimelineLayout.LaneH * max(1, count))) {
        texts.forEach { t -> if (t.id == selectedId || win.wide == 0f || win.has(t.startMs * pxPerMs, (t.endMs - t.startMs) * pxPerMs + 200f)) androidx.compose.runtime.key(t.id) {
            val lane = lanes[t.id] ?: 0
            val selected = t.id == selectedId
            val p = win.part(t.startMs * pxPerMs, max((t.endMs - t.startMs) * pxPerMs, with(density) { 56.dp.toPx() }))
            val widthDp = with(density) { p.width.toDp() }
            val shape = RoundedCornerShape(8.dp)
            val body = dragMs(pxPerMs, t.startMs, { onSelect(t); onGestureStart() }) { onMove(t.id, it) }
            val left = dragMs(pxPerMs, t.startMs, onGestureStart) { onResize(t.id, it, t.endMs) }
            val right = dragMs(pxPerMs, t.endMs, onGestureStart) { onResize(t.id, t.startMs, it) }
            Box(
                Modifier
                    .offset { IntOffset(p.x.roundToInt(), with(density) { (TimelineLayout.LaneH * lane).roundToPx() }) }
                    .width(widthDp).height(TimelineLayout.LaneH - 4.dp)
            ) {
                Row(
                    Modifier
                        .fillMaxSize()
                        .clip(shape).background(textColor(t.kind))
                        .then(if (selected) Modifier.border(2.dp, SelectedBorder, shape) else Modifier)
                        .clickable { onSelect(t) }
                        .then(body)
                        .padding(horizontal = if (selected) 16.dp else 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(textIcon(t.kind), null, tint = Color.White, modifier = Modifier.size(14.dp))
                    Text(
                        t.text, color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        modifier = Modifier.padding(start = 6.dp)
                    )
                }
                if (selected) {
                    Handle(Modifier.align(Alignment.CenterStart).then(left))
                    Handle(Modifier.align(Alignment.CenterEnd).then(right))
                }
            }
        } }
    }
}

/**
 * Picture-overlay bars (inside the sliding content). Tap = select, drag = move, a selected bar has handles to trim
 * (change where the picture starts / ends).
 */
@Composable
fun ImageLanes(
    images: List<ImageLayer>, selectedId: Long?, pxPerMs: Float,
    onSelect: (Long) -> Unit, onGestureStart: () -> Unit,
    onMove: (Long, Long) -> Unit, onResize: (Long, Long, Long) -> Unit, win: TimeWindow = TimeWindow(0f, 0f)
) {
    val density = LocalDensity.current
    val (lanes, count) = imageLaneMap(images)
    Box(Modifier.fillMaxWidth().height(TimelineLayout.LaneH * max(1, count))) {
        images.forEach { l -> androidx.compose.runtime.key(l.id) {
            val lane = lanes[l.id] ?: 0
            val selected = l.id == selectedId
            val p = win.part(l.startMs * pxPerMs, max((l.endMs - l.startMs) * pxPerMs, with(density) { 56.dp.toPx() }))
            val widthDp = with(density) { p.width.toDp() }
            val shape = RoundedCornerShape(8.dp)
            val body = dragMs(pxPerMs, l.startMs, { onSelect(l.id); onGestureStart() }) { onMove(l.id, it) }
            val left = dragMs(pxPerMs, l.startMs, onGestureStart) { onResize(l.id, it, l.endMs) }
            val right = dragMs(pxPerMs, l.endMs, onGestureStart) { onResize(l.id, l.startMs, it) }
            Box(
                Modifier
                    .offset { IntOffset(p.x.roundToInt(), with(density) { (TimelineLayout.LaneH * lane).roundToPx() }) }
                    .width(widthDp).height(TimelineLayout.LaneH - 4.dp)
            ) {
                Row(
                    Modifier
                        .fillMaxSize()
                        .clip(shape).background(ImageColor)
                        .then(if (selected) Modifier.border(2.dp, SelectedBorder, shape) else Modifier)
                        .clickable { onSelect(l.id) }
                        .then(body)
                        .padding(horizontal = if (selected) 16.dp else 4.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    coil.compose.AsyncImage(
                        model = l.uri, contentDescription = null,
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        modifier = Modifier.size(22.dp).clip(RoundedCornerShape(4.dp))
                    )
                    Text(
                        "Photo", color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        modifier = Modifier.padding(start = 6.dp)
                    )
                }
                if (selected) {
                    Handle(Modifier.align(Alignment.CenterStart).then(left))
                    Handle(Modifier.align(Alignment.CenterEnd).then(right))
                }
            }
        } }
    }
}

@Composable
private fun Handle(modifier: Modifier) {
    Box(modifier.width(16.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
        Box(Modifier.width(4.dp).height(14.dp).clip(RoundedCornerShape(2.dp)).background(Color.White))
    }
}

/** Fixed (does not slide) "Add ..." pill shown while a lane is empty. */
@Composable
fun AddPill(label: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .height(TimelineLayout.AudioH)
            .clip(RoundedCornerShape(50)).background(Color(0xFF26263A))
            .clickable(onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(16.dp))
        if (label.isNotEmpty()) Text(label, color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(start = 6.dp))
    }
}

val AddIcon: ImageVector get() = Icons.Filled.Add
val MusicIcon: ImageVector get() = Icons.Filled.MusicNote
val TextIcon: ImageVector get() = Icons.Filled.TextFields
