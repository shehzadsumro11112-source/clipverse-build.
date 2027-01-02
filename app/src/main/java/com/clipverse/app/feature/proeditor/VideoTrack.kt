package com.clipverse.app.feature.proeditor

import android.net.Uri
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.zIndex
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CallSplit
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class ClipAction(val label: String, val icon: ImageVector) {
    SPLIT("Split", Icons.Filled.CallSplit),
    TRIM("Trim", Icons.Filled.Crop),
    DELETE("Delete", Icons.Filled.Delete),
    DUPLICATE("Duplicate", Icons.Filled.ContentCopy),
    SPEED("Speed", Icons.Filled.Speed)
}

val ThumbWidth = 56.dp
val StripHeight = 60.dp

/**
 * The film-strip row (landscape). Each clip is as wide as its timeline duration; only what is on the screen exists (see [TimeWindow]).
 *
 * Tap = select: the chosen clip has a white frame with an edge to pull on each side (shorter / longer), like the layers below it.
 * Hold and pull = carry it to another place. Hold and let go = Split / Trim / Delete / Duplicate / Speed.
 */
@Composable
internal fun VideoTrack(
    clips: List<Clip>,
    selectedClipId: Long?,
    pxPerMs: Float,
    viewStartPx: Float,
    viewEndPx: Float,
    win: TimeWindow,
    hands: ClipHands,
    onSelect: (Long) -> Unit,
    onAction: (ClipAction, Clip) -> Unit,
    modifier: Modifier = Modifier,
    onAddClip: (() -> Unit)? = null,     // Version 18: white square "+" after the last clip (adds MAIN clips)
    onCutClick: ((Long) -> Unit)? = null // Version 19: tap on the white pill of a cut (id of the clip before the cut)
) {
    val density = LocalDensity.current
    val winNow by rememberUpdatedState(win)
    val handsNow by rememberUpdatedState(hands)
    val carry = hands.carry
    val pull = hands.pull
    Box(
        modifier.fillMaxWidth().height(StripHeight).pointerInput(Unit) {
            detectDragGesturesAfterLongPress(onDragStart = { handsNow.hold(it.x + winNow.from) }, onDragEnd = { handsNow.drop() }, onDragCancel = { handsNow.drop() }) { c, d -> c.consume(); handsNow.carryBy(d.x) }
        }
    ) {
        if (carry != null) { CarryRow(carry, clips, StripHeight, win.from); return@Box }
        var leftPx = 0f
        clips.forEach { clip ->
            val left = leftPx
            val widthPx = clip.timelineMs * pxPerMs
            leftPx += widthPx
            if (left + widthPx >= viewStartPx && left <= viewEndPx) androidx.compose.runtime.key(clip.id) {
                ClipStrip(
                    clip = clip, selected = clip.id == selectedClipId, widthPx = widthPx, leftPx = left, pxPerMs = pxPerMs, viewStartPx = viewStartPx, viewEndPx = viewEndPx, win = win,
                    menuOpen = hands.menuFor == clip.id, onMenuClosed = { hands.menuFor = null },
                    onClick = { onSelect(clip.id) }, onAction = { onAction(it, clip) }
                )
            }
        }
        val end = leftPx
        // white pill on every cut between two clips (drawn on top, so it is tapped first)
        if (onCutClick != null && clips.size > 1 && pull == null) {
            val halfHit = with(density) { (CutHitWidth / 2).toPx() }
            val at = clips.indexOfFirst { it.id == selectedClipId }
            var x = 0f
            clips.forEachIndexed { i, clip ->
                x += clip.timelineMs * pxPerMs
                if (i < clips.lastIndex && x in viewStartPx..viewEndPx) {
                    val atPx = x - win.from
                    // Version 20: the real overlap = a white band as wide as the transition (it follows the duration slider)
                    val nx = clips[i + 1]
                    if (nx.ovSrcMs > 0L) {
                        val bandPx = (nx.ovSrcMs / nx.speed) * pxPerMs
                        Box(
                            Modifier
                                .offset { IntOffset((atPx - bandPx).roundToInt(), 0) }
                                .width(with(density) { bandPx.toDp() })
                                .height(StripHeight)
                                .background(Color.White.copy(alpha = 0.78f), RoundedCornerShape(3.dp))
                                .border(1.dp, Color.White, RoundedCornerShape(3.dp))
                                .clickable { onCutClick(clip.id) }
                        )
                    }
                    // the edges of the chosen clip are there to be pulled: no button under that finger
                    if (at != i && at != i + 1) CutMarker(
                        transition = clip.transition,
                        onClick = { onCutClick(clip.id) },
                        modifier = Modifier.offset { IntOffset((atPx - halfHit).roundToInt(), 0) }
                    )
                }
            }
        }
        // the chosen clip: an edge to pull on each side
        val at = clips.indexOfFirst { it.id == selectedClipId }
        if (at >= 0) {
            val c = clips[at]
            val left = clips.take(at).sumOf { it.timelineMs } * pxPerMs
            val w = c.timelineMs * pxPerMs
            androidx.compose.runtime.key("edges", c.id) {
                // a very short clip has its second edge behind it, so that a finger finds both
                val handle = with(density) { Up.HandleW.toPx() }
                val behind = w < handle * 3
                Edge(true, "Clip start", Modifier.offset { IntOffset((left - win.from).roundToInt(), 0) }.zIndex(2f), StripHeight, { handsNow.grab(c.id, true) }, { handsNow.pullBy(it) }, { handsNow.letGo() })
                Edge(false, "Clip end", Modifier.offset { IntOffset((left + w - win.from - if (behind) 0f else handle).roundToInt(), 0) }.zIndex(2f), StripHeight, { handsNow.grab(c.id, false) }, { handsNow.pullBy(it) }, { handsNow.letGo() })
                if (pull != null) Box(Modifier.offset { IntOffset((max(left, viewStartPx) - win.from + handle).roundToInt(), 0) }.zIndex(2f).padding(5.dp)) { Tag(seconds(c.timelineMs), Color(0xCC000000)) }
            }
        }
        if (onAddClip != null && pull == null) Box(Modifier.offset { IntOffset((end - win.from).roundToInt(), 0) }.height(StripHeight), contentAlignment = Alignment.CenterStart) { AddClipPlusButton(onAddClip) }
    }
}

@Composable
private fun ClipStrip(
    clip: Clip,
    selected: Boolean,
    widthPx: Float,
    leftPx: Float,
    pxPerMs: Float,
    viewStartPx: Float,
    viewEndPx: Float,
    win: TimeWindow,
    menuOpen: Boolean,
    onMenuClosed: () -> Unit,
    onClick: () -> Unit,
    onAction: (ClipAction) -> Unit
) {
    val density = LocalDensity.current
    val thumbPx = with(density) { ThumbWidth.toPx() }
    val shape = RoundedCornerShape(6.dp)
    val p = win.part(leftPx, widthPx)

    val count = max(1, ceil(widthPx / thumbPx).toInt())
    val first = max(0, floor((viewStartPx - leftPx) / thumbPx).toInt())
    val last = min(count - 1, ceil((viewEndPx - leftPx) / thumbPx).toInt())

    Box(
        modifier = Modifier.offset { IntOffset(p.x.roundToInt(), 0) }.width(with(density) { p.width.toDp() })
            .height(StripHeight)
            .clip(shape)
            .background(Color(0xFF2A2A35))
            .then(if (selected) Modifier.border(2.dp, Color.White, shape) else Modifier)
            .clickable(onClick = onClick)
    ) {
        for (i in first..last) {
            // timeline time at the centre of this thumbnail -> time inside the source file
            val tlMs = (i + 0.5f) * thumbPx / pxPerMs
            val srcMs = (clip.startMs + tlMs * clip.speed).toLong().coerceIn(clip.startMs, max(clip.startMs, clip.endMs - 1))
            FrameThumb(
                uri = clip.uri,
                ms = srcMs,
                placeholderMs = clip.startMs,
                modifier = Modifier
                    .offset { IntOffset((i * thumbPx - p.cut).roundToInt(), 0) }
                    .size(ThumbWidth, StripHeight)
            )
        }
        // film perforations (top + bottom dashed lines)
        Box(
            Modifier
                .matchParentSize()
                .drawBehind {
                    val dash = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 6.dp.toPx()))
                    val sw = 4.dp.toPx()
                    drawLine(Color(0xAA000000), Offset(0f, 3.dp.toPx()), Offset(size.width, 3.dp.toPx()), sw, pathEffect = dash)
                    drawLine(Color(0xAA000000), Offset(0f, size.height - 3.dp.toPx()), Offset(size.width, size.height - 3.dp.toPx()), sw, pathEffect = dash)
                }
        )
        // Version 33: the name of this clip's filter, written on the clip (like CapCut's filter bar)
        if (clip.filter > 0) filterDefs.getOrNull(clip.filter)?.let { fd ->
            Text(
                fd.name, color = Color.White, fontSize = 10.sp, maxLines = 1,
                modifier = Modifier.align(Alignment.BottomStart).padding(4.dp)
                    .background(Color(0xCCD14FB5), RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 1.dp)
            )
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = onMenuClosed, containerColor = Color(0xFF22222E)) {
            ClipAction.values().forEach { a ->
                DropdownMenuItem(
                    text = { Text(a.label, color = Color.White) },
                    leadingIcon = { Icon(a.icon, null, tint = Color.White) },
                    onClick = { onMenuClosed(); onAction(a) }
                )
            }
        }
    }
}

/**
 * One video frame. Shows the clip's first frame instantly (cached) as a placeholder,
 * then swaps in the exact frame as soon as it is decoded in the background.
 */
@Composable
internal fun FrameThumb(uri: Uri, ms: Long, placeholderMs: Long, modifier: Modifier) {
    val context = LocalContext.current
    var bmp by remember(uri, ms / 500) { mutableStateOf(ThumbnailStore.peek(uri, ms) ?: ThumbnailStore.peek(uri, placeholderMs)) }
    LaunchedEffect(uri, ms / 500) {
        if (ThumbnailStore.peek(uri, ms) == null) {
            if (bmp == null) ThumbnailStore.frame(context, uri, placeholderMs)?.let { bmp = it }
            ThumbnailStore.frame(context, uri, ms)?.let { bmp = it }
        } else bmp = ThumbnailStore.peek(uri, ms)
    }
    val b = bmp
    if (b != null) {
        Image(b.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = modifier)
    } else {
        Box(modifier.background(Color(0xFF2A2A35)))
    }
}
