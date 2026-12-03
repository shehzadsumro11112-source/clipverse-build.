package com.clipverse.app.feature.proeditor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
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

private val AudioColor = Color(0xFF6D4AFF)
private val TextColor = Color(0xFF2F8F83)
private val SelectedBorder = Color.White

/** Vertical layout of the timeline card (dp). Shared by TimelineView and the fixed "add" pills. */
object TimelineLayout {
    val RowsTop = 122.dp          // top of the audio lane: 6 padding + 34 ruler + 14 gap + 60 strip + 8 gap
    val AudioH = 32.dp
    val Gap = 6.dp
    val LaneH = 30.dp
    const val MaxLanes = 3

    fun textTop(): Dp = RowsTop + AudioH + Gap
    fun cardHeight(lanes: Int): Dp = RowsTop + AudioH + Gap + LaneH * max(1, lanes) + 10.dp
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

/** Audio lane (inside the sliding content): a purple bar as long as the music, starting at 00:00. */
@Composable
fun AudioLane(audio: AudioItem?, totalMs: Long, pxPerMs: Float, onClick: () -> Unit, onRemove: () -> Unit) {
    val density = LocalDensity.current
    Box(Modifier.fillMaxWidth().height(TimelineLayout.AudioH)) {
        if (audio != null) {
            val widthPx = min(audio.durationMs, max(totalMs, 1L)) * pxPerMs
            val width = with(density) { widthPx.toDp() }.coerceAtLeast(90.dp)
            Row(
                Modifier
                    .width(width).height(TimelineLayout.AudioH)
                    .clip(RoundedCornerShape(8.dp)).background(AudioColor)
                    .clickable(onClick = onClick)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.MusicNote, null, tint = Color.White, modifier = Modifier.size(16.dp))
                Text(
                    audio.name, color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(horizontal = 6.dp)
                )
                Icon(Icons.Filled.Close, "Remove", tint = Color.White, modifier = Modifier.size(18.dp).clickable(onClick = onRemove))
            }
        }
    }
}

/** Text lanes (inside the sliding content): each text / caption / sticker is a bar from its start to its end time. */
@Composable
fun TextLanes(texts: List<TextItem>, selectedId: Long?, pxPerMs: Float, onEdit: (TextItem) -> Unit) {
    val density = LocalDensity.current
    val (lanes, count) = textLanes(texts)
    Box(Modifier.fillMaxWidth().height(TimelineLayout.LaneH * max(1, count))) {
        texts.forEach { t ->
            val lane = lanes[t.id] ?: 0
            val selected = t.id == selectedId
            val widthDp = with(density) { ((t.endMs - t.startMs) * pxPerMs).toDp() }.coerceAtLeast(56.dp)
            val shape = RoundedCornerShape(8.dp)
            Row(
                Modifier
                    .offset { IntOffset((t.startMs * pxPerMs).roundToInt(), with(density) { (TimelineLayout.LaneH * lane).roundToPx() }) }
                    .width(widthDp).height(TimelineLayout.LaneH - 4.dp)
                    .clip(shape).background(TextColor)
                    .then(if (selected) Modifier.border(2.dp, SelectedBorder, shape) else Modifier)
                    .clickable { onEdit(t) }
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.TextFields, null, tint = Color.White, modifier = Modifier.size(14.dp))
                Text(
                    t.text, color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier.padding(start = 6.dp)
                )
            }
        }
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
        Text(label, color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(start = 6.dp))
    }
}

val AddIcon: ImageVector get() = Icons.Filled.Add
val MusicIcon: ImageVector get() = Icons.Filled.MusicNote
val TextIcon: ImageVector get() = Icons.Filled.TextFields
