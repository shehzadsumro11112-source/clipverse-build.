package com.clipverse.app.feature.proeditor

import android.net.Uri
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.Image
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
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
 * The film-strip row. Each clip is as wide as its timeline duration.
 * Only the thumbnails that are currently on screen are composed (viewStartPx..viewEndPx),
 * so long videos stay smooth.
 *
 * Tap = select (white border). Long press = Split / Trim / Delete / Duplicate / Speed.
 */
@Composable
fun VideoTrack(
    clips: List<Clip>,
    selectedClipId: Long?,
    pxPerMs: Float,
    viewStartPx: Float,
    viewEndPx: Float,
    onSelect: (Long) -> Unit,
    onAction: (ClipAction, Clip) -> Unit,
    modifier: Modifier = Modifier,
    onAddClip: (() -> Unit)? = null,     // Version 18: white square "+" after the last clip (adds MAIN clips)
    onCutClick: ((Long) -> Unit)? = null // Version 19: tap on the white pill of a cut (id of the clip before the cut)
) {
    val density = LocalDensity.current
    Row(modifier, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Box {
            Row {
                var leftPx = 0f
                clips.forEach { clip ->
                    val widthPx = clip.timelineMs * pxPerMs
                    ClipStrip(
                        clip = clip,
                        selected = clip.id == selectedClipId,
                        widthPx = widthPx,
                        leftPx = leftPx,
                        pxPerMs = pxPerMs,
                        viewStartPx = viewStartPx,
                        viewEndPx = viewEndPx,
                        onClick = { onSelect(clip.id) },
                        onAction = { onAction(it, clip) },
                        modifier = Modifier.width(with(density) { widthPx.toDp() })
                    )
                    leftPx += widthPx
                }
            }
            // white pill on every cut between two clips (drawn on top, so it is tapped first)
            if (onCutClick != null && clips.size > 1) {
                val halfHit = with(density) { (CutHitWidth / 2).toPx() }
                var x = 0f
                clips.forEachIndexed { i, clip ->
                    x += clip.timelineMs * pxPerMs
                    if (i < clips.lastIndex) {
                        val atPx = x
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
                        CutMarker(
                            transition = clip.transition,
                            onClick = { onCutClick(clip.id) },
                            modifier = Modifier.offset { IntOffset((atPx - halfHit).roundToInt(), 0) }
                        )
                    }
                }
            }
        }
        if (onAddClip != null) AddClipPlusButton(onAddClip)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ClipStrip(
    clip: Clip,
    selected: Boolean,
    widthPx: Float,
    leftPx: Float,
    pxPerMs: Float,
    viewStartPx: Float,
    viewEndPx: Float,
    onClick: () -> Unit,
    onAction: (ClipAction) -> Unit,
    modifier: Modifier
) {
    val density = LocalDensity.current
    val thumbPx = with(density) { ThumbWidth.toPx() }
    val shape = RoundedCornerShape(6.dp)
    var menuOpen by remember { mutableStateOf(false) }

    val count = max(1, ceil(widthPx / thumbPx).toInt())
    val first = max(0, floor((viewStartPx - leftPx) / thumbPx).toInt())
    val last = min(count - 1, ceil((viewEndPx - leftPx) / thumbPx).toInt())

    Box(
        modifier = modifier
            .height(StripHeight)
            .clip(shape)
            .background(Color(0xFF2A2A35))
            .then(if (selected) Modifier.border(2.dp, Color.White, shape) else Modifier)
            .combinedClickable(onClick = onClick, onLongClick = { menuOpen = true })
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
                    .offset { IntOffset((i * thumbPx).roundToInt(), 0) }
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
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, containerColor = Color(0xFF22222E)) {
            ClipAction.values().forEach { a ->
                DropdownMenuItem(
                    text = { Text(a.label, color = Color.White) },
                    leadingIcon = { Icon(a.icon, null, tint = Color.White) },
                    onClick = { menuOpen = false; onAction(a) }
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
