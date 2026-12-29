package com.clipverse.app.feature.proeditor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

/** Width of one second on the timeline. */
const val DP_PER_SECOND = 80f

/** Filled in by the timeline: turns an x (pixels from the timeline's left edge) into a time, for drag & drop from the Media panel. */
class TimelineDropMap { var xToMs: (Float) -> Long = { 0L } }

private val PlayheadRed = Color(0xFFFF3B5C)

/**
 * Timeline card: time ruler on top, film strip below, white playhead fixed in the centre.
 *
 * Instead of a scroll container, the content is simply shifted left by (positionMs * pxPerMs).
 * Dragging with a finger changes the position (scrub); playing changes it automatically.
 * That way playback and scrubbing can never fight each other.
 */
@Composable
fun TimelineView(
    clips: List<Clip>,
    selectedClipId: Long?,
    positionMs: () -> Long,          // a function, so only the parts that draw the playhead re-run 30-60x per second
    totalMs: Long,
    onScrubStart: () -> Unit,
    onScrub: (Long) -> Unit,
    onScrubEnd: () -> Unit,
    onSelectClip: (Long?) -> Unit,
    onClipAction: (ClipAction, Clip) -> Unit,
    modifier: Modifier = Modifier,
    onAddClip: (() -> Unit)? = null,
    onCutClick: ((Long) -> Unit)? = null,
    overlays: List<OverlayClip> = emptyList(),
    selectedOverlayId: Long? = null,
    onSelectOverlay: (Long) -> Unit = {},
    onMoveOverlay: (Long, Long) -> Unit = { _, _ -> },
    onResizeOverlay: (Long, Long, Long) -> Unit = { _, _, _ -> },
    images: List<ImageLayer> = emptyList(),
    selectedImageId: Long? = null,
    onSelectImage: (Long) -> Unit = {},
    onMoveImage: (Long, Long) -> Unit = { _, _ -> },
    onResizeImage: (Long, Long, Long) -> Unit = { _, _, _ -> },
    audio: AudioItem? = null,
    extraAudios: List<AudioItem> = emptyList(),
    selectedExtraId: Long? = null,
    onSelectExtra: (Long) -> Unit = {},
    onRemoveExtra: (Long) -> Unit = {},
    onMoveExtra: (Long, Long) -> Unit = { _, _ -> },
    voice: AudioItem? = null,
    texts: List<TextItem> = emptyList(),
    selectedTextId: Long? = null,
    onAddAudio: () -> Unit = {},
    audioSelected: Boolean = false,
    onSelectAudio: () -> Unit = {},
    onRemoveAudio: () -> Unit = {},
    onRemoveVoice: () -> Unit = {},
    onAddText: () -> Unit = {},
    onSelectText: (TextItem) -> Unit = {},
    onGestureStart: () -> Unit = {},
    onMoveAudio: (Long) -> Unit = {},
    onMoveVoice: (Long) -> Unit = {},
    onMoveText: (Long, Long) -> Unit = { _, _ -> },
    onResizeText: (Long, Long, Long) -> Unit = { _, _, _ -> },
    dropMap: TimelineDropMap? = null
) {
    val density = LocalDensity.current
    val laneCount = textLanes(texts).second
    val imageLaneCount = imageLaneMap(images).second
    val hasVoice = voice != null
    val extraCount = extraAudios.size
    val hasOverlay = overlays.size
    var zoom by remember { mutableFloatStateOf(1f) }          // pinch to zoom the timeline
    val unit = with(density) { DP_PER_SECOND.dp.toPx() } / 1000f
    val pxPerMs = unit * minOf(zoom, MOST_TIMELINE_PX / (max(1L, totalMs) * unit))          // (a video of 20 minutes was too wide to be measured: the app closed)
    val totalPx = max(1, (totalMs * pxPerMs).roundToInt())
    // the content is a little wider than the project so the white "+" after the last clip is inside the timeline (and tappable)
    val contentPx = totalPx + if (onAddClip != null) with(density) { AddClipSlot.toPx() }.roundToInt() else 0
    val positionNow by rememberUpdatedState(positionMs)
    val ppmNow by rememberUpdatedState(pxPerMs)

    BoxWithConstraints(
        modifier = modifier
            .height(TimelineLayout.cardHeight(laneCount, hasOverlay, hasVoice, imageLaneCount, extraCount))
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0xFF12121D))
            .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { onSelectClip(null) }
            .pointerInput(totalMs) {
                // one finger: scrub the timeline.  two fingers: pinch to zoom.
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var scrubbing = false
                    var pannedPx = 0f
                    var pannedY = 0f
                    val slop = viewConfiguration.touchSlop
                    do {
                        val event = awaitPointerEvent()
                        if (event.changes.any { it.isConsumed }) break      // a bar / handle took this drag
                        if (event.changes.count { it.pressed } >= 2) {
                            val z = event.calculateZoom()
                            if (z != 1f) zoom = (zoom * z).coerceIn(0.15f, 6f)
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        } else {
                            val pan = event.calculatePan()
                            val dx = pan.x
                            pannedPx += dx
                            pannedY += pan.y
                            // up / down first: this finger scrolls the tracks (the parent's vertical scroll), not the time
                            if (!scrubbing && abs(pannedY) > slop && abs(pannedY) > abs(pannedPx)) break
                            if (scrubbing || (abs(pannedPx) > slop && abs(pannedPx) >= abs(pannedY))) {
                                if (!scrubbing) { scrubbing = true; onScrubStart() }
                                onScrub((positionNow() - dx / ppmNow).toLong().coerceIn(0, totalMs))
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                    if (scrubbing) onScrubEnd()
                }
            }
    ) {
        val widthPx = constraints.maxWidth.toFloat()
        val halfPx = widthPx / 2f
        // Short video: strip starts at the left edge and the playhead travels across it.
        // Long video: playhead stays in the middle and the strip slides (like the design).
        val offsetFor: (Long) -> Float = { pos ->
            if (contentPx <= widthPx) 0f else (halfPx - pos * pxPerMs).coerceIn(widthPx - contentPx, 0f)
        }
        // What is visible only needs to be known roughly (it decides which thumbnails / ruler marks exist), so it is
        // computed from the position rounded to 0.5 s with a wide margin. That way the heavy parts recompose
        // twice a second instead of on every frame; the sliding itself happens in the layout / draw phase below.
        dropMap?.xToMs = { x -> ((x - offsetFor(positionNow())) / ppmNow).toLong().coerceIn(0L, totalMs) }
        val seed by remember { derivedStateOf { positionMs() / 500L } }
        val qOffset = offsetFor(seed * 500L)
        val margin = 500f * pxPerMs + 200f
        val viewStart = -qOffset - margin
        val viewEnd = widthPx - qOffset + margin

        Column(
            Modifier
                .padding(top = 6.dp)
                .layout { measurable, c ->
                    // content is exactly as wide as the project; it may be wider than the card
                    val p = measurable.measure(Constraints(contentPx, contentPx, 0, c.maxHeight))
                    layout(c.maxWidth, p.height) { p.place(offsetFor(positionMs()).roundToInt(), 0) }
                }
        ) {
            Ruler(totalMs, pxPerMs, viewStart, viewEnd, Modifier.fillMaxWidth().height(34.dp))
            androidx.compose.foundation.layout.Spacer(Modifier.height(14.dp))
            VideoTrack(
                clips = clips,
                selectedClipId = selectedClipId,
                pxPerMs = pxPerMs,
                viewStartPx = viewStart,
                viewEndPx = viewEnd,
                onSelect = onSelectClip,
                onAction = onClipAction,
                onAddClip = onAddClip,
                onCutClick = onCutClick
            )
            androidx.compose.foundation.layout.Spacer(Modifier.height(8.dp))
            overlays.forEach { ov ->
                OverlayLane(
                    ov, ov.id == selectedOverlayId, pxPerMs,
                    onSelect = { onSelectOverlay(ov.id) }, onGestureStart = onGestureStart,
                    onMove = { onMoveOverlay(ov.id, it) }, onResize = { a, b -> onResizeOverlay(ov.id, a, b) }
                )
                androidx.compose.foundation.layout.Spacer(Modifier.height(TimelineLayout.Gap))
            }
            if (images.isNotEmpty()) {
                ImageLanes(
                    images, selectedImageId, pxPerMs,
                    onSelect = onSelectImage, onGestureStart = onGestureStart, onMove = onMoveImage, onResize = onResizeImage
                )
                androidx.compose.foundation.layout.Spacer(Modifier.height(TimelineLayout.Gap))
            }
            AudioLane(audio, totalMs, pxPerMs, selected = audioSelected, onClick = onSelectAudio, onRemove = onRemoveAudio, onGestureStart = onGestureStart, onMove = onMoveAudio)
            androidx.compose.foundation.layout.Spacer(Modifier.height(TimelineLayout.Gap))
            extraAudios.forEach { ex ->
                AudioLane(
                    ex, totalMs, pxPerMs, selected = audioSelected && selectedExtraId == ex.id,
                    onClick = { onSelectExtra(ex.id) }, onRemove = { onRemoveExtra(ex.id) },
                    onGestureStart = onGestureStart, onMove = { onMoveExtra(ex.id, it) }
                )
                androidx.compose.foundation.layout.Spacer(Modifier.height(TimelineLayout.Gap))
            }
            if (voice != null) {
                VoiceLane(voice, totalMs, pxPerMs, onRemove = onRemoveVoice, onGestureStart = onGestureStart, onMove = onMoveVoice)
                androidx.compose.foundation.layout.Spacer(Modifier.height(TimelineLayout.Gap))
            }
            TextLanes(
                texts, selectedTextId, pxPerMs,
                onSelect = onSelectText, onGestureStart = onGestureStart, onMove = onMoveText, onResize = onResizeText
            )
        }

        // fixed "add" buttons: pills while a lane is empty, a small + at the right end of the text lane otherwise
        if (audio == null) {
            AddPill("Add audio", MusicIcon, onAddAudio, Modifier.offset(x = 12.dp, y = TimelineLayout.audioTop(hasOverlay, imageLaneCount)))
        } else if (extraCount < MAX_TRACKS - 1) {
            // a small + at the right end of the first music lane: add one more track
            AddPill("", AddIcon, onAddAudio, Modifier.align(androidx.compose.ui.Alignment.TopEnd).offset(x = (-8).dp, y = TimelineLayout.audioTop(hasOverlay, imageLaneCount)))
        }
        if (texts.isEmpty()) {
            AddPill("Add text", TextIcon, onAddText, Modifier.offset(x = 12.dp, y = TimelineLayout.textTop(hasOverlay, hasVoice, imageLaneCount, extraCount)))
        } else {
            AddPill("", AddIcon, onAddText, Modifier.align(androidx.compose.ui.Alignment.TopEnd).offset(x = (-8).dp, y = TimelineLayout.textTop(hasOverlay, hasVoice, imageLaneCount, extraCount)))
        }

        Playhead({ positionMs() * pxPerMs + offsetFor(positionMs()) }, Modifier.fillMaxSize())
    }
}

/** Time labels with small ticks. The label step grows when zoomed out so numbers never overlap. Draws only what is visible. */
@Composable
private fun Ruler(totalMs: Long, pxPerMs: Float, viewStart: Float, viewEnd: Float, modifier: Modifier) {
    val measurer = rememberTextMeasurer()
    Canvas(modifier) {
        val pxPerSec = pxPerMs * 1000f
        val steps = intArrayOf(1, 2, 5, 10, 15, 30, 60, 120, 300, 600)
        val stepSec = steps.firstOrNull { it * pxPerSec >= 64.dp.toPx() } ?: steps.last()
        val totalSec = ceil(totalMs / 1000f).toInt()
        val firstSec = (max(0, floor(viewStart / pxPerSec).toInt() - stepSec) / stepSec) * stepSec
        val lastSec = minOf(totalSec, ceil(viewEnd / pxPerSec).toInt() + stepSec)
        val minor = if (stepSec == 1) 10 else 5
        var sec = firstSec
        while (sec <= lastSec) {
            val x = sec * pxPerSec
            drawLine(Color(0xFF8A8A9A), Offset(x, size.height - 12.dp.toPx()), Offset(x, size.height), 1.5.dp.toPx())
            // skip a label that would fall outside the ruler (negative width crashes Compose text drawing)
            if (size.width - (x + 4.dp.toPx()) > 1f) {
                drawText(
                    measurer, formatTime(sec * 1000L), Offset(x + 4.dp.toPx(), 0f),
                    style = TextStyle(color = if (sec == 0) Color.White else Color(0xFF8A8A9A), fontSize = 12.sp)
                )
            }
            for (k in 1 until minor) {
                val mx = x + k * stepSec * pxPerSec / minor
                drawLine(Color(0xFF4A4A58), Offset(mx, size.height - (if (k * 2 == minor) 9.dp else 5.dp).toPx()), Offset(mx, size.height), 1.dp.toPx())
            }
            sec += stepSec
        }
    }
}

/** White line in the centre with a small triangle on top. */
@Composable
private fun Playhead(xPx: () -> Float, modifier: Modifier) {
    Canvas(modifier) {
        val x = xPx()          // read while drawing: moving the playhead only redraws this one canvas
        drawLine(PlayheadRed, Offset(x, 6.dp.toPx()), Offset(x, size.height), 2.dp.toPx())
        val tri = Path().apply {
            moveTo(x - 9.dp.toPx(), 0f); lineTo(x + 9.dp.toPx(), 0f); lineTo(x, 12.dp.toPx()); close()
        }
        drawPath(tri, PlayheadRed)
    }
}
