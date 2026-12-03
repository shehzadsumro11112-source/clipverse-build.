package com.clipverse.app.feature.proeditor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

/** Width of one second on the timeline. */
const val DP_PER_SECOND = 80f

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
    positionMs: Long,
    totalMs: Long,
    onScrubStart: () -> Unit,
    onScrub: (Long) -> Unit,
    onSelectClip: (Long?) -> Unit,
    onClipAction: (ClipAction, Clip) -> Unit,
    modifier: Modifier = Modifier,
    audio: AudioItem? = null,
    texts: List<TextItem> = emptyList(),
    selectedTextId: Long? = null,
    onAddAudio: () -> Unit = {},
    onRemoveAudio: () -> Unit = {},
    onAddText: () -> Unit = {},
    onEditText: (TextItem) -> Unit = {}
) {
    val density = LocalDensity.current
    val laneCount = textLanes(texts).second
    val pxPerMs = with(density) { DP_PER_SECOND.dp.toPx() } / 1000f
    val totalPx = max(1, (totalMs * pxPerMs).roundToInt())
    val position by rememberUpdatedState(positionMs)

    BoxWithConstraints(
        modifier = modifier
            .height(TimelineLayout.cardHeight(laneCount))
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0xFF15151F))
            .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { onSelectClip(null) }
            .pointerInput(totalMs, pxPerMs) {
                detectHorizontalDragGestures(onDragStart = { onScrubStart() }) { change, dx ->
                    change.consume()
                    onScrub((position - dx / pxPerMs).toLong().coerceIn(0, totalMs))
                }
            }
    ) {
        val widthPx = constraints.maxWidth.toFloat()
        val halfPx = widthPx / 2f
        // Short video: strip starts at the left edge and the playhead travels across it.
        // Long video: playhead stays in the middle and the strip slides (like the design).
        val offsetPx: Float = if (totalPx <= widthPx) 0f
        else (halfPx - positionMs * pxPerMs).coerceIn(widthPx - totalPx, 0f)
        val offsetX = offsetPx.roundToInt()
        val playheadX = positionMs * pxPerMs + offsetPx
        // visible part of the content, in content pixels (+ small margin)
        val viewStart = -offsetPx - 100f
        val viewEnd = widthPx - offsetPx + 100f

        Column(
            Modifier
                .padding(top = 6.dp)
                .layout { measurable, c ->
                    // content is exactly as wide as the project; it may be wider than the card
                    val p = measurable.measure(Constraints(totalPx, totalPx, 0, c.maxHeight))
                    layout(c.maxWidth, p.height) { p.place(offsetX, 0) }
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
                onAction = onClipAction
            )
            androidx.compose.foundation.layout.Spacer(Modifier.height(8.dp))
            AudioLane(audio, totalMs, pxPerMs, onClick = onAddAudio, onRemove = onRemoveAudio)
            androidx.compose.foundation.layout.Spacer(Modifier.height(TimelineLayout.Gap))
            TextLanes(texts, selectedTextId, pxPerMs, onEdit = onEditText)
        }

        // fixed "add" buttons: pills while a lane is empty, a small + at the right end of the text lane otherwise
        if (audio == null) {
            AddPill("Add audio", MusicIcon, onAddAudio, Modifier.offset(x = 12.dp, y = TimelineLayout.RowsTop))
        }
        if (texts.isEmpty()) {
            AddPill("Add text", TextIcon, onAddText, Modifier.offset(x = 12.dp, y = TimelineLayout.textTop()))
        } else {
            AddPill("", AddIcon, onAddText, Modifier.align(androidx.compose.ui.Alignment.TopEnd).offset(x = (-8).dp, y = TimelineLayout.textTop()))
        }

        Playhead(playheadX, Modifier.fillMaxSize())
    }
}

/** 00:00  00:01 ... labels with small ticks (4 minor ticks per second). Draws only what is visible. */
@Composable
private fun Ruler(totalMs: Long, pxPerMs: Float, viewStart: Float, viewEnd: Float, modifier: Modifier) {
    val measurer = rememberTextMeasurer()
    Canvas(modifier) {
        val pxPerSec = pxPerMs * 1000f
        val totalSec = ceil(totalMs / 1000f).toInt()
        val firstSec = max(0, floor(viewStart / pxPerSec).toInt() - 1)
        val lastSec = minOf(totalSec, ceil(viewEnd / pxPerSec).toInt() + 1)
        for (sec in firstSec..lastSec) {
            val x = sec * pxPerSec
            drawLine(Color(0xFF8A8A9A), Offset(x, size.height - 12.dp.toPx()), Offset(x, size.height), 1.5.dp.toPx())
            // skip a label that would fall outside the ruler (negative width crashes Compose text drawing)
            if (size.width - (x + 4.dp.toPx()) > 1f) {
                drawText(
                    measurer, formatTime(sec * 1000L), Offset(x + 4.dp.toPx(), 0f),
                    style = TextStyle(color = if (sec == 0) Color.White else Color(0xFF8A8A9A), fontSize = 12.sp)
                )
            }
            for (k in 1..9) {
                val mx = x + k * pxPerSec / 10f
                drawLine(Color(0xFF4A4A58), Offset(mx, size.height - (if (k == 5) 9.dp else 5.dp).toPx()), Offset(mx, size.height), 1.dp.toPx())
            }
        }
    }
}

/** White line in the centre with a small triangle on top. */
@Composable
private fun Playhead(xPx: Float, modifier: Modifier) {
    Canvas(modifier) {
        val x = xPx
        drawLine(Color.White, Offset(x, 6.dp.toPx()), Offset(x, size.height), 2.dp.toPx())
        val tri = Path().apply {
            moveTo(x - 9.dp.toPx(), 0f); lineTo(x + 9.dp.toPx(), 0f); lineTo(x, 12.dp.toPx()); close()
        }
        drawPath(tri, Color.White)
    }
}
