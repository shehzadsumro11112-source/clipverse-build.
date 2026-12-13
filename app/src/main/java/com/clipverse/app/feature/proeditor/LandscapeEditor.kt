package com.clipverse.app.feature.proeditor

import androidx.compose.material.icons.filled.StayCurrentPortrait
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlin.math.roundToInt

// Landscape ClipVerse Editor (Media | Preview | Properties on top, labelled timeline below), like the design picture.

internal val LPanel = Color(0xFF12121D)
internal val LPanel2 = Color(0xFF181826)
internal val LLine = Color(0xFF26263A)
internal val LMuted = Color(0xFF9A9AB2)
internal val LGradA = Color(0xFF7C4DFF)
internal val LGradB = Color(0xFF4F7CFF)

internal fun Modifier.lPanel(): Modifier =
    this.clip(RoundedCornerShape(12.dp)).background(LPanel).border(1.dp, LLine, RoundedCornerShape(12.dp))

@Composable
internal fun PanelTitle(text: String, modifier: Modifier = Modifier, trailing: @Composable (() -> Unit)? = null) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(3.dp).height(15.dp).clip(RoundedCornerShape(2.dp)).background(Brush.verticalGradient(listOf(LGradA, LGradB))))
        Spacer(Modifier.width(7.dp))
        Text(text, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

/** Film strip + play triangle, purple-blue. */
@Composable
internal fun LandLogo(modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width; val h = size.height
        val brush = Brush.linearGradient(listOf(Color(0xFF8B5CFF), LGradB), Offset.Zero, Offset(w, h))
        val sw = w * 0.22f
        drawRoundRect(brush, Offset(w * 0.04f, h * 0.08f), Size(sw, h * 0.84f), CornerRadius(w * 0.06f))
        for (i in 0 until 4) drawRect(Color(0xFF0F0F1A), Offset(w * 0.04f + sw * 0.28f, h * (0.17f + i * 0.18f)), Size(sw * 0.44f, h * 0.08f))
        val tri = androidx.compose.ui.graphics.Path().apply { moveTo(w * 0.32f, h * 0.1f); lineTo(w * 0.96f, h * 0.5f); lineTo(w * 0.32f, h * 0.9f); close() }
        drawPath(tri, brush)
    }
}

/** One top bar: back, logo, "ClipVerse Editor", menu, undo / redo, Export. */
@Composable
internal fun LandTopBar(
    onBack: () -> Unit, canUndo: Boolean, canRedo: Boolean, onUndo: () -> Unit, onRedo: () -> Unit, onExport: () -> Unit,
    menu: List<Pair<String, () -> Unit>>,
    onSwitchLayout: (() -> Unit)? = null      // the portrait (CapCut style) layout
) {
    Row(
        Modifier.fillMaxWidth().height(50.dp)
            .background(Brush.verticalGradient(listOf(Color(0xFF151526), Color(0xFF0F0F1A))))
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White, modifier = Modifier.size(34.dp).clip(CircleShape).clickable(onClick = onBack).padding(5.dp))
        Spacer(Modifier.width(6.dp))
        LandLogo(Modifier.size(26.dp))
        Spacer(Modifier.width(8.dp))
        Text("ClipVerse Editor", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
        Spacer(Modifier.width(14.dp))
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            menu.forEachIndexed { i, (label, go) ->
                Text(
                    label, color = Color(0xFFC9C9DC), fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = go).padding(horizontal = 9.dp, vertical = 6.dp)
                )
                if (i < menu.lastIndex) Box(Modifier.width(1.dp).height(13.dp).background(Color(0xFF3A3A52)))
            }
        }
        if (onSwitchLayout != null) Icon(
            Icons.Filled.StayCurrentPortrait, "Portrait editor", tint = Color(0xFFCFCFE2),
            modifier = Modifier.size(36.dp).clip(CircleShape).clickable(onClick = onSwitchLayout).padding(7.dp)
        )
        Icon(
            Icons.AutoMirrored.Filled.Undo, "Undo", tint = Color(0xFFCFCFE2),
            modifier = Modifier.size(36.dp).alpha(if (canUndo) 1f else 0.3f).clip(CircleShape).clickable(enabled = canUndo, onClick = onUndo).padding(7.dp)
        )
        Icon(
            Icons.AutoMirrored.Filled.Redo, "Redo", tint = Color(0xFFCFCFE2),
            modifier = Modifier.size(36.dp).alpha(if (canRedo) 1f else 0.3f).clip(CircleShape).clickable(enabled = canRedo, onClick = onRedo).padding(7.dp)
        )
        Spacer(Modifier.width(8.dp))
        Row(
            Modifier.clip(RoundedCornerShape(10.dp)).background(Brush.horizontalGradient(listOf(LGradA, LGradB)))
                .clickable(onClick = onExport).padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Export", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
            Spacer(Modifier.width(6.dp))
            Icon(Icons.Filled.IosShare, null, tint = Color.White, modifier = Modifier.size(16.dp))
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(LLine))
}

// ------------------------------------------------------------------ Media panel

/** One video / photo in the Media panel. */
class MediaBinEntry(val uri: android.net.Uri, val isImage: Boolean, val name: String)

private fun nameOf(uri: android.net.Uri, fallback: String): String =
    uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() && it.length <= 40 } ?: fallback

/** What the Media panel shows: everything imported there, then the videos / photos already used in the edit. */
internal fun mediaEntries(bin: List<EditorViewModel.BinItem>, state: EditorState): List<MediaBinEntry> {
    val out = ArrayList<MediaBinEntry>()
    val seen = HashSet<android.net.Uri>()
    bin.forEachIndexed { i, b -> if (seen.add(b.uri)) out += MediaBinEntry(b.uri, b.isImage, nameOf(b.uri, if (b.isImage) "Photo ${i + 1}" else "Video ${i + 1}")) }
    state.clips.forEachIndexed { i, c -> if (seen.add(c.uri)) out += MediaBinEntry(c.uri, false, nameOf(c.uri, "Clip ${i + 1}")) }
    state.overlays.forEachIndexed { i, o -> if (seen.add(o.uri)) out += MediaBinEntry(o.uri, false, nameOf(o.uri, "Overlay ${i + 1}")) }
    state.images.forEachIndexed { i, l -> if (seen.add(l.uri)) out += MediaBinEntry(l.uri, true, nameOf(l.uri, "Photo ${i + 1}")) }
    return out
}

/**
 * Left panel: search + Import + the media tiles.
 * Tap a tile = add it to the timeline at the playhead. Long-press and drag it = drop it on VIDEO 1 or the BROLL track.
 * Positions are in root coordinates (positionInRoot).
 */
@Composable
internal fun MediaPanel(
    entries: List<MediaBinEntry>,
    onImport: () -> Unit,
    onTap: (MediaBinEntry) -> Unit,
    onDragStart: (MediaBinEntry, Offset) -> Unit,
    onDrag: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
    modifier: Modifier
) {
    var query by remember { mutableStateOf("") }
    val shown = entries.filter { query.isBlank() || it.name.contains(query, ignoreCase = true) }

    Column(modifier.lPanel().padding(10.dp)) {
        PanelTitle("Media")
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).height(32.dp).clip(RoundedCornerShape(8.dp)).background(LPanel2).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.Search, null, tint = LMuted, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(5.dp))
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text("Search media...", color = LMuted, fontSize = 11.sp, maxLines = 1)
                    BasicTextField(
                        value = query, onValueChange = { query = it }, singleLine = true,
                        textStyle = TextStyle(color = Color.White, fontSize = 11.sp), cursorBrush = SolidColor(LGradA),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            Spacer(Modifier.width(6.dp))
            Row(
                Modifier.height(32.dp).clip(RoundedCornerShape(8.dp)).background(LGradA.copy(alpha = 0.12f))
                    .border(1.dp, LGradA, RoundedCornerShape(8.dp)).clickable(onClick = onImport).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.Add, null, tint = Color(0xFFB8A4FF), modifier = Modifier.size(14.dp))
                Text("Import", color = Color(0xFFB8A4FF), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.height(8.dp))
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())) {
            if (shown.isEmpty()) Text(if (query.isBlank()) "Tap Import to add videos or photos" else "Nothing found", color = LMuted, fontSize = 11.sp)
            shown.chunked(2).forEach { row ->
                Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { e -> MediaTile(e, onTap, onDragStart, onDrag, onDragEnd, onDragCancel, Modifier.weight(1f)) }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            if (shown.isNotEmpty()) Text("Tap = add  •  Hold & drag = drop on timeline", color = LMuted, fontSize = 9.sp)
        }
    }
}

/** Thumbnail of a video (frame at 0) or a photo. */
@Composable
internal fun MediaThumb(e: MediaBinEntry, modifier: Modifier) {
    val ctx = LocalContext.current
    Box(modifier.background(Color(0xFF1B1B2B))) {
        if (e.isImage) {
            AsyncImage(model = e.uri, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            var bmp by remember(e.uri) { mutableStateOf<android.graphics.Bitmap?>(null) }
            LaunchedEffect(e.uri) { bmp = try { ThumbnailStore.frame(ctx, e.uri, 0L) } catch (_: Exception) { null } }
            bmp?.let { androidx.compose.foundation.Image(it.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        }
    }
}

@Composable
private fun MediaTile(
    e: MediaBinEntry,
    onTap: (MediaBinEntry) -> Unit,
    onDragStart: (MediaBinEntry, Offset) -> Unit,
    onDrag: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
    modifier: Modifier
) {
    var origin by remember { mutableStateOf(Offset.Zero) }
    val tapNow by rememberUpdatedState(onTap)
    val startNow by rememberUpdatedState(onDragStart)
    val dragNow by rememberUpdatedState(onDrag)
    val endNow by rememberUpdatedState(onDragEnd)
    val cancelNow by rememberUpdatedState(onDragCancel)
    Column(
        modifier
            .onGloballyPositioned { origin = it.positionInRoot() }
            .pointerInput(e.uri) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val lp = awaitLongPressOrCancellation(down.id)
                    if (lp == null) {
                        // a short tap (not a scroll of the list) adds it at the playhead
                        val ch = currentEvent.changes.firstOrNull { it.id == down.id }
                        if (ch != null && !ch.pressed && !ch.isConsumed && (ch.position - down.position).getDistance() < viewConfiguration.touchSlop) tapNow(e)
                        return@awaitEachGesture
                    }
                    lp.consume()
                    startNow(e, origin + lp.position)
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id }
                        if (ch == null) { cancelNow(); return@awaitEachGesture }
                        if (!ch.pressed) { endNow(); return@awaitEachGesture }
                        dragNow(ch.positionChange())
                        ch.consume()
                    }
                }
            }
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 10f).clip(RoundedCornerShape(7.dp))) {
            MediaThumb(e, Modifier.fillMaxSize())
            Text(
                if (e.isImage) "Photo" else "Video", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xA6000000)).padding(horizontal = 4.dp, vertical = 1.dp)
            )
        }
        Text(e.name, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
    }
}

/** Decorative waveform bars (same picture every time for the same seed). */
@Composable
internal fun Waveform(seed: Int, color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val r = java.util.Random(seed.toLong())
        val step = 3.dp.toPx()
        var x = 0f
        while (x < size.width) {
            val a = (0.25f + r.nextFloat() * 0.75f) * (0.6f + 0.4f * kotlin.math.sin(x / 37f))
            val h = a * size.height
            drawRect(color, Offset(x, (size.height - h) / 2f), Size(step * 0.6f, h))
            x += step
        }
    }
}

// ------------------------------------------------------------------ Properties panel

@Composable
private fun PropRow(label: String, value: String, swatch: Color? = null, onClick: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color(0xFFCFCFE0), fontSize = 11.sp, modifier = Modifier.width(62.dp), maxLines = 1)
        Row(
            Modifier.weight(1f).height(30.dp).clip(RoundedCornerShape(7.dp)).background(LPanel2).border(1.dp, Color(0xFF2B2B40), RoundedCornerShape(7.dp))
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (swatch != null) {
                Box(Modifier.size(width = 64.dp, height = 14.dp).clip(RoundedCornerShape(7.dp)).background(swatch))
                Spacer(Modifier.weight(1f))
            } else Text(value, color = Color.White, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (onClick != null) Icon(Icons.Filled.KeyboardArrowDown, null, tint = LMuted, modifier = Modifier.size(14.dp))
        }
    }
}

@Composable
private fun LSection(text: String) {
    Text(text, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp, bottom = 6.dp))
}

private class GridItem(val label: String, val icon: ImageVector, val danger: Boolean, val onClick: () -> Unit)

@Composable
private fun ToolGrid(items: List<GridItem>) {
    items.chunked(3).forEach { row ->
        Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            row.forEach { it2 ->
                val tint = if (it2.danger) Color(0xFFFF5A6E) else Color.White
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(9.dp)).background(LPanel2).clickable(onClick = it2.onClick).padding(vertical = 7.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(it2.icon, it2.label, tint = tint, modifier = Modifier.size(19.dp))
                    Spacer(Modifier.height(3.dp))
                    Text(it2.label, color = tint, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

private val animInLabels = listOf("None", "Fade In", "Pop", "Slide up", "Slide left", "Zoom", "Typewriter")

/**
 * Right panel. Something selected: its properties + its tools (the same buttons as the bottom bar in portrait) + Done.
 * Nothing selected: project properties + all tool tabs + Add overlay.
 */
@Composable
internal fun PropertiesContent(
    state: EditorState,
    selClip: Clip?, selText: TextItem?, selTitle: String?,
    ctxItems: List<CtxItem>?, onDone: (() -> Unit)?,
    onEditText: () -> Unit, onTextStyle: () -> Unit, onTextAnim: () -> Unit,
    onTab: (ToolTab) -> Unit, onAddOverlay: () -> Unit, onRatio: () -> Unit, onFilters: () -> Unit
) {
    val globalFilter = filterDefs.getOrNull(state.filterIndex)?.name ?: "None"
    PanelTitle(if (ctxItems != null) (selTitle ?: "Properties") else "Properties") {
        if (onDone != null) {
            Box(
                Modifier.size(26.dp).clip(CircleShape).background(Brush.linearGradient(listOf(LGradA, LGradB))).clickable(onClick = onDone),
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Filled.Check, "Done", tint = Color.White, modifier = Modifier.size(16.dp)) }
        }
    }
    Spacer(Modifier.height(8.dp))
    when {
        selText != null -> {
            LSection("Text")
            PropRow("Text:", selText.text.replace('\n', ' '), onClick = onEditText)
            PropRow("Font:", fontSpecs.getOrNull(selText.fontIndex)?.name ?: "Sans", onClick = onTextStyle)
            PropRow("Size:", (selText.sizeFrac * 1080f).roundToInt().toString(), onClick = onTextStyle)
            val col = selText.colorArgb?.let { Color(it) } ?: textStyles.getOrNull(selText.styleIndex)?.color ?: Color.White
            PropRow("Color:", "", swatch = col, onClick = onTextStyle)
            if (selText.kind != TextKind.CAPTION) {
                LSection("Animation")
                val a = animInLabels.getOrNull(selText.animIn) ?: "None"
                PropRow("In:", if (selText.animIn == 0) a else "$a ${"%.1f".format(selText.animMs / 1000f)}s", onClick = onTextAnim)
            }
            PropRow("Filter:", globalFilter, onClick = onFilters)
        }
        selClip != null -> {
            LSection("Clip")
            PropRow("Length:", formatTime(selClip.timelineMs))
            PropRow("Speed:", "${"%.2f".format(selClip.speed).trimEnd('0').trimEnd('.')}x")
            PropRow("Volume:", "${(selClip.volume * 100).roundToInt()}%")
            PropRow("Filter:", filterDefs.getOrNull(effFilterIndex(state, selClip))?.name ?: "None", onClick = onFilters)
        }
        ctxItems == null -> {
            LSection("Project")
            PropRow("Ratio:", cropOptions.firstOrNull { it.first == state.crop }?.second ?: "Original", onClick = onRatio)
            PropRow("Filter:", globalFilter, onClick = onFilters)
            PropRow("Length:", formatTime(state.totalMs))
            PropRow("Clips:", state.clips.size.toString())
        }
    }
    LSection("Tools")
    if (ctxItems != null) {
        ToolGrid(ctxItems.map { GridItem(it.label, it.icon, it.danger, it.onClick) })
    } else {
        ToolGrid(ToolTab.values().map { t -> GridItem(t.label, t.icon, false) { onTab(t) } })
        Spacer(Modifier.height(4.dp))
        Row(
            Modifier.fillMaxWidth().height(34.dp).clip(RoundedCornerShape(9.dp)).background(Brush.horizontalGradient(listOf(LGradA, LGradB)))
                .clickable(onClick = onAddOverlay),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Filled.Layers, null, tint = Color.White, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Add overlay", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

// ------------------------------------------------------------------ track labels (left of the timeline)

/** VIDEO 1 / OVERLAY / PHOTO / MUSIC / VOICEOVER / TEXT labels, lined up with the timeline lanes. */
@Composable
internal fun TrackLabels(state: EditorState, modifier: Modifier) {
    val overlays = state.overlays.size
    val imageLanes = imageLaneMap(state.images).second
    val textLaneCount = textLanes(state.texts).second
    val hasVoice = state.voice != null
    val extra = state.extraAudios.size
    val h = TimelineLayout.cardHeight(textLaneCount, overlays, hasVoice, imageLanes, extra)
    val lane = TimelineLayout.AudioH + TimelineLayout.Gap
    Box(modifier.height(h)) {
        @Composable
        fun label(text: String, top: Dp, height: Dp, color: Color) {
            Box(
                Modifier.offset(y = top).padding(start = 6.dp, end = 4.dp).fillMaxWidth().height(height)
                    .clip(RoundedCornerShape(6.dp)).background(color.copy(alpha = 0.22f)),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(text, color = Color(0xFFE6E6F2), fontSize = 10.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.padding(start = 7.dp))
            }
        }
        Text("TRACKS", color = LMuted, fontSize = 9.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.offset(x = 12.dp, y = 14.dp))
        label("VIDEO 1", 54.dp, 60.dp, Color(0xFF5B55E6))
        for (i in 0 until overlays) label(if (overlays == 1) "BROLL" else "BROLL ${i + 1}", TimelineLayout.RowsTop + lane * i, TimelineLayout.AudioH, Color(0xFF2D4AA0))
        if (imageLanes > 0) label("PHOTO", TimelineLayout.imageTop(overlays), TimelineLayout.LaneH * imageLanes, Color(0xFFB0409A))
        val aTop = TimelineLayout.audioTop(overlays, imageLanes)
        label("MUSIC", aTop, TimelineLayout.AudioH, Color(0xFF1F7A8C))
        for (k in 0 until extra) label("MUSIC ${k + 2}", aTop + lane * (k + 1), TimelineLayout.AudioH, Color(0xFF1F7A8C))
        if (hasVoice) label("VOICEOVER", aTop + lane * (1 + extra), TimelineLayout.AudioH, Color(0xFF2C47A8))
        label("TEXT", TimelineLayout.textTop(overlays, hasVoice, imageLanes, extra), TimelineLayout.LaneH * maxOf(1, textLaneCount), Color(0xFF8B4DF5))
    }
}
