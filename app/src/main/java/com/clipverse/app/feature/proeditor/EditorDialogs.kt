package com.clipverse.app.feature.proeditor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

private val Panel = Color(0xFF1B1B27)
private val Accent = Color(0xFF7C5CFF)

/** Which popup is open. */
sealed interface EditorDialog {
    data class Trim(val clipId: Long) : EditorDialog
    data class Speed(val clipId: Long) : EditorDialog
    data class Volume(val clipId: Long) : EditorDialog
    data class Text(val itemId: Long?, val kind: TextKind) : EditorDialog
    data class CaptionWords(val groupId: Long) : EditorDialog
    data class TextAnim(val itemId: Long) : EditorDialog
    object Tts : EditorDialog
    object ExportOptions : EditorDialog
    object Exporting : EditorDialog
}

@Composable
fun TrimDialog(clip: Clip, onApply: (Long, Long) -> Unit, onDismiss: () -> Unit) {
    var range by remember { mutableStateOf(clip.startMs.toFloat()..clip.endMs.toFloat()) }
    ToolBox(
        onDismissRequest = onDismiss, containerColor = Panel, titleContentColor = Color.White, textContentColor = Color.White,
        title = { Text("Trim") },
        text = {
            Column {
                Text("${formatTime(range.start.toLong())}  -  ${formatTime(range.endInclusive.toLong())}", color = Color(0xFFD9CCF2))
                RangeSlider(
                    value = range, onValueChange = { range = it },
                    valueRange = 0f..clip.sourceDurationMs.toFloat(),
                    colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent)
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val s = range.start.toLong(); val e = range.endInclusive.toLong()
                if (e - s >= 300) onApply(s, e)
            }) { Text("Apply", color = Accent) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun SpeedDialog(clip: Clip, onApply: (Float) -> Unit, onDismiss: () -> Unit) {
    var v by remember { mutableFloatStateOf(clip.speed) }
    SliderDialog("Speed", String.format(Locale.US, "%.2fx", v), v, 0.25f..4f, { v = (it * 20).toInt() / 20f }, { onApply(v) }, onDismiss, listOf(0.5f, 1f, 1.5f, 2f, 3f, 4f))
}

@Composable
fun VolumeDialog(clip: Clip, onApply: (Float) -> Unit, onDismiss: () -> Unit) {
    var v by remember { mutableFloatStateOf(clip.volume) }
    SliderDialog("Volume", "${(v * 100).toInt()}%", v, 0f..1f, { v = it }, { onApply(v) }, onDismiss)
}

@Composable
fun AudioVolumeDialog(volume: Float, onApply: (Float) -> Unit, onDismiss: () -> Unit) {
    var v by remember { mutableFloatStateOf(volume) }
    SliderDialog("Music volume", "${(v * 100).toInt()}%", v, 0f..1f, { v = it }, { onApply(v) }, onDismiss)
}

/** Freeze frame: how long the picture stays still (chips 1 / 2 / 3 / 5 s, default 2 s). */
@Composable
fun FreezeDialog(onApply: (Float) -> Unit, onDismiss: () -> Unit) {
    var sec by remember { mutableFloatStateOf(2f) }
    ToolBox(
        onDismissRequest = onDismiss, containerColor = Panel, titleContentColor = Color.White, textContentColor = Color.White,
        title = { Text("Freeze frame") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("How long should the picture stay still?", color = Color(0xFFD9CCF2))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1f, 2f, 3f, 5f).forEach { v ->
                        val on = sec == v
                        Text(
                            "${v.toInt()} s", color = Color.White, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(50))
                                .background(if (on) Accent else Color(0xFF34344A))
                                .clickable { sec = v }
                                .padding(vertical = 13.dp),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(sec) }) { Text("Done", color = Accent) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/** Music fade: two sliders (0 - 5 s, step 0.1 s); together they never exceed half of the bar length. */
@Composable
fun AudioFadeDialog(fadeInMs: Long, fadeOutMs: Long, barMs: Long, onApply: (Long, Long) -> Unit, onDismiss: () -> Unit) {
    val capMs = (barMs / 2).coerceAtLeast(0L)
    val maxEach = minOf(5000L, capMs).toFloat() / 1000f
    var fin by remember { mutableFloatStateOf((fadeInMs.coerceAtMost(capMs)) / 1000f) }
    var fout by remember { mutableFloatStateOf((fadeOutMs.coerceAtMost(capMs)) / 1000f) }
    fun step(v: Float) = Math.round(v * 10f) / 10f
    val total = capMs / 1000f
    ToolBox(
        onDismissRequest = onDismiss, containerColor = Panel, titleContentColor = Color.White, textContentColor = Color.White,
        title = { Text("Fade") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Fade in", color = Color(0xFFD9CCF2))
                Text(String.format(Locale.US, "%.1fs", fin), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Accent)
                Slider(
                    value = fin, onValueChange = { fin = step(it).coerceAtMost((total - fout).coerceAtLeast(0f)) },
                    valueRange = 0f..maxOf(maxEach, 0.1f), enabled = maxEach > 0f,
                    colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent)
                )
                Text("Fade out", color = Color(0xFFD9CCF2))
                Text(String.format(Locale.US, "%.1fs", fout), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Accent)
                Slider(
                    value = fout, onValueChange = { fout = step(it).coerceAtMost((total - fin).coerceAtLeast(0f)) },
                    valueRange = 0f..maxOf(maxEach, 0.1f), enabled = maxEach > 0f,
                    colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent)
                )
            }
        },
        confirmButton = { TextButton(onClick = { onApply(Math.round(fin * 1000f).toLong(), Math.round(fout * 1000f).toLong()) }) { Text("Done", color = Accent) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun SliderDialog(
    title: String, valueText: String, value: Float, range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit, onApply: () -> Unit, onDismiss: () -> Unit, quick: List<Float> = emptyList()          // values to tap instead of sliding
) {
    ToolBox(
        onDismissRequest = onDismiss, containerColor = Panel, titleContentColor = Color.White, textContentColor = Color.White,
        title = { Text(title) },
        text = {
            Column {
                Text(valueText, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Accent)
                Slider(value = value, onValueChange = onChange, valueRange = range, colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent))
                if (quick.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    quick.forEach { q ->
                        val on = kotlin.math.abs(q - value) < 0.01f
                        Text(
                            (if (q % 1f == 0f) "${q.toInt()}" else "$q") + "x", color = Color.White, fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 1, softWrap = false,
                            modifier = Modifier.weight(1f).clip(RoundedCornerShape(50)).background(if (on) Accent else Color(0xFF34344A)).clickable { onChange(q) }.padding(vertical = 9.dp)
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onApply) { Text("Apply", color = Accent) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/** Write / edit text, caption or nothing else. [onDelete] is only shown when editing an existing item. */
@Composable
fun TextInputDialog(
    initial: String, isNew: Boolean, onConfirm: (String) -> Unit, onDelete: (() -> Unit)?, onDismiss: () -> Unit
) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Panel, titleContentColor = Color.White, textContentColor = Color.White,
        title = { Text(if (isNew) "Add text" else "Edit text") },
        text = { OutlinedTextField(value = text, onValueChange = { text = it }, placeholder = { Text("Type here...") }) },
        confirmButton = { TextButton(onClick = { if (text.isNotBlank()) onConfirm(text.trim()) }) { Text(if (isNew) "Add" else "Save", color = Accent) } },
        dismissButton = {
            Row {
                if (onDelete != null) TextButton(onClick = onDelete) { Text("Delete", color = Color(0xFFFF6B6B)) }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    )
}

/** 720p Free / 1080p Go Pro / 4K Go Pro. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportOptionsSheet(isPro: Boolean, onPick: (ExportQuality) -> Unit, onDismiss: () -> Unit, onSettings: (fps: Int, high: Boolean) -> Unit = { _, _ -> }, totalMs: Long = 0L, aspect: Float = 9f / 16f) {
    var fps by remember { mutableStateOf(0) }
    var high by remember { mutableStateOf(false) }
    val free = androidx.compose.ui.platform.LocalContext.current.let { c -> remember { FilmSize.free(c) } }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Panel, contentColor = Color.White) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Export", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text("Frame rate", color = Color(0xFF9A9AAE), fontSize = 13.sp)
            ChipRow(listOf("Original" to 0, "24 fps" to 24, "30 fps" to 30, "60 fps" to 60), fps) { fps = it; onSettings(fps, high) }
            if (fps == 60) Text("60 fps keeps the smoothness of videos filmed at 60 fps. Videos filmed at 30 fps stay 30 fps.", color = Color(0xFF9A9AAE), fontSize = 12.sp)
            Text("Quality", color = Color(0xFF9A9AAE), fontSize = 13.sp)
            ChipRow(listOf("Standard" to 0, "High (bigger file)" to 1), if (high) 1 else 0) { high = it == 1; onSettings(fps, high) }
            if (FilmSize.isFilm(totalMs)) Text(
                "This is a film of ${formatTime(totalMs)}. The export can take as long as the film or longer. Charge the phone, and keep ClipVerse open.",
                color = Color(0xFFFFC83D), fontSize = 12.sp
            )
            ExportQuality.values().forEach { q ->
                val locked = q.isPro && !isPro
                val size = FilmSize.bytes(totalMs, FilmSize.videoBits(q.shortSide, aspect, fps, high, totalMs))
                val room = totalMs <= 0L || free >= FilmSize.needs(totalMs, size)
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF26263A)).clickable(enabled = room) { onPick(q) }.padding(16.dp).alpha(if (room) 1f else 0.5f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(q.label, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Text(
                            (if (q.isPro || isPro) "No watermark" else "With ClipVerse watermark") + if (totalMs > 0L) "  •  about ${FilmSize.words(size)}" else "",
                            color = Color(0xFF9A9AAE), fontSize = 13.sp
                        )
                        if (!room) Text("Not enough room: ${FilmSize.words(FilmSize.needs(totalMs, size))} needed, ${FilmSize.words(free)} free", color = Color(0xFFFF6B6B), fontSize = 12.sp)
                    }
                    if (q.isPro) Icon(Icons.Filled.WorkspacePremium, null, tint = Color(0xFFFFC83D))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (locked) "\uD83D\uDD12 Go Pro" else if (q.isPro) "Pro" else if (isPro) "Pro" else "Free",
                        color = if (locked) Color(0xFFFFC83D) else Color(0xFF5CFF8A), fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

/** 0-100% bar while Transformer renders. */
@Composable
fun ExportProgressDialog(progress: Int, onCancel: () -> Unit, film: Boolean = false) {
    val since = remember { android.os.SystemClock.elapsedRealtime() }
    AlertDialog(
        onDismissRequest = {}, containerColor = Panel, titleContentColor = Color.White, textContentColor = Color.White,
        title = { Text("Exporting...") },
        text = {
            // the screen stays on: Android stops apps that work behind a dark screen
            val view = androidx.compose.ui.platform.LocalView.current
            androidx.compose.runtime.DisposableEffect(view) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth(), color = Accent)
                Text("$progress%", fontWeight = FontWeight.Bold)
                FilmSize.left(progress, android.os.SystemClock.elapsedRealtime() - since)?.let { Text(it, color = Color(0xFF9A9AAE), fontSize = 13.sp) }
                if (film) Text("Keep ClipVerse open and the phone on the charger. The screen stays on.", color = Color(0xFFFFC83D), fontSize = 13.sp)
            }
        },
        confirmButton = { TextButton(onClick = onCancel) { Text("Cancel", color = Color(0xFFFF6B6B)) } }
    )
}

/** Edit caption: every word of the group can be re-typed and moved in time (50 ms steps). */
@Composable
fun CaptionWordsDialog(initial: List<CapWord>, onApply: (List<CapWord>) -> Unit, onDismiss: () -> Unit) {
    val words = remember { mutableStateListOf<CapWord>().also { it.addAll(initial) } }
    fun t(ms: Long) = String.format(Locale.US, "%d:%02d.%02d", ms / 60000, (ms / 1000) % 60, (ms % 1000) / 10)
    @Composable
    fun Step(label: String, onClick: () -> Unit) = Text(
        label, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(Color(0xFF34344A)).clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 8.dp)
    )
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Panel, titleContentColor = Color.White, textContentColor = Color.White,
        title = { Text("Edit caption") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (words.size > 1 || words.isNotEmpty()) {
                    Text("Drag the handles to move each word in time", color = Color(0xFFD9CCF2), fontSize = 12.sp)
                    WordTimingBar(words, onChange = { i, w -> words[i] = w })
                }
                words.forEachIndexed { i, w ->
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFF26263A)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = w.text, onValueChange = { v -> words[i] = w.copy(text = v.replace(" ", "")) },
                                singleLine = true, modifier = Modifier.weight(1f),
                                colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = Color.White, unfocusedTextColor = Color.White, focusedBorderColor = Accent, unfocusedBorderColor = Color(0xFF4A4A63), cursorColor = Accent)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Delete", color = Color(0xFFFF6B6B), fontSize = 13.sp, modifier = Modifier.clickable { words.removeAt(i) }.padding(8.dp))
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Starts ${t(w.startMs)}", color = Color(0xFFD9CCF2), fontSize = 13.sp, modifier = Modifier.weight(1f))
                            Step("-") { words[i] = w.copy(startMs = (w.startMs - 50L).coerceAtLeast(0L)) }
                            Step("+") { words[i] = w.copy(startMs = w.startMs + 50L) }
                        }
                        if (i == words.lastIndex) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Ends ${t(w.endMs)}", color = Color(0xFFD9CCF2), fontSize = 13.sp, modifier = Modifier.weight(1f))
                            Step("-") { words[i] = w.copy(endMs = (w.endMs - 50L).coerceAtLeast(w.startMs + 150L)) }
                            Step("+") { words[i] = w.copy(endMs = w.endMs + 50L) }
                        }
                    }
                }
                Text(
                    "+ Add word", color = Accent, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable {
                        val last = words.lastOrNull()
                        words.add(CapWord("word", (last?.endMs ?: 0L), (last?.endMs ?: 0L) + 400L))
                    }.padding(vertical = 6.dp)
                )
            }
        },
        confirmButton = { TextButton(onClick = { onApply(words.toList()) }) { Text("Done", color = Accent) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/** One bar for the whole caption: every word has a handle at its start (the last word also at its end). Drag = move in time. */
@Composable
private fun WordTimingBar(words: List<CapWord>, onChange: (Int, CapWord) -> Unit) {
    if (words.isEmpty()) return
    val lo = (words.first().startMs - 600L).coerceAtLeast(0L)
    val hi = words.last().endMs + 600L
    val span = (hi - lo).toFloat().coerceAtLeast(1f)
    val colors = listOf(Color(0xFF7C5CFF), Color(0xFF4DE1FF), Color(0xFFFFD400), Color(0xFFFF4DDB), Color(0xFF5CFF8A))
    BoxWithConstraints(Modifier.fillMaxWidth().height(74.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFF26263A))) {
        val wPx = with(LocalDensity.current) { maxWidth.toPx() }
        val density = LocalDensity.current
        fun xOf(ms: Long) = (ms - lo) / span * wPx
        // coloured spans
        words.forEachIndexed { i, w ->
            val x0 = xOf(w.startMs); val x1 = xOf(if (i < words.lastIndex) words[i + 1].startMs else w.endMs)
            Box(
                Modifier.offset { IntOffset(x0.roundToInt(), with(density) { 26.dp.roundToPx() }) }
                    .size(with(density) { (x1 - x0).coerceAtLeast(2f).toDp() }, 22.dp)
                    .clip(RoundedCornerShape(6.dp)).background(colors[i % colors.size].copy(alpha = 0.55f))
            )
            Text(w.text, color = Color.White, fontSize = 11.sp, maxLines = 1,
                modifier = Modifier.offset { IntOffset(x0.roundToInt() + 4, with(density) { 8.dp.roundToPx() }) })
        }
        // handles
        @Composable
        fun handle(key: Any, ms: Long, color: Color, onMove: (Long) -> Unit) {
            val h = 26.dp
            Box(
                Modifier
                    .offset { IntOffset((xOf(ms) - with(density) { h.toPx() } / 2f).roundToInt(), with(density) { 44.dp.roundToPx() }) }
                    .size(h)
                    .clip(CircleShape).background(color)
                    .pointerInput(key) {
                        detectDragGestures { change, drag ->
                            change.consume()
                            onMove((drag.x / wPx * span).toLong())
                        }
                    }
            )
        }
        words.forEachIndexed { i, w ->
            val minMs = if (i > 0) words[i - 1].startMs + 100L else 0L
            val maxMs = if (i < words.lastIndex) words[i + 1].startMs - 100L else w.endMs - 150L
            handle(Pair("s", i), w.startMs, colors[i % colors.size]) { d ->
                val cur = words[i]
                onChange(i, cur.copy(startMs = (cur.startMs + d).coerceIn(minMs, maxOf(minMs, maxMs))))
            }
        }
        val last = words.last()
        handle("end", last.endMs, Color.White) { d ->
            val cur = words.last()
            onChange(words.lastIndex, cur.copy(endMs = (cur.endMs + d).coerceAtLeast(cur.startMs + 150L)))
        }
    }
}

@Composable
private fun ChipRow(items: List<Pair<String, Int>>, selected: Int, onPick: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { (label, v) ->
            val on = v == selected
            Text(
                label, color = Color.White, fontSize = 14.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) Accent else Color(0xFF34344A)).clickable { onPick(v) }.padding(horizontal = 16.dp, vertical = 10.dp)
            )
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
/** Text animation: three groups of chips (In / Out / Loop) and the length of the in / out animation. */
@Composable
fun TextAnimDialog(item: TextItem, onApply: (Int, Int, Int, Long) -> Unit, onDismiss: () -> Unit) {
    var aIn by remember { mutableStateOf(item.animIn) }
    var aOut by remember { mutableStateOf(item.animOut) }
    var aLoop by remember { mutableStateOf(item.animLoop) }
    var ms by remember { mutableFloatStateOf(item.animMs.toFloat()) }
    ToolBox(
        scrolls = true,
        onDismissRequest = onDismiss, containerColor = Panel, titleContentColor = Color.White, textContentColor = Color.White,
        title = { Text("Animation") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("In", color = Color(0xFFD9CCF2), fontSize = 13.sp)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("None" to 0, "Fade" to 1, "Pop" to 2, "Slide up" to 3, "Slide left" to 4, "Zoom" to 5, "Typewriter" to 6).forEach { (n, v) ->
                        AnimChip(n, aIn == v) { aIn = v }
                    }
                }
                Text("Out", color = Color(0xFFD9CCF2), fontSize = 13.sp)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("None" to 0, "Fade" to 1, "Slide down" to 2, "Zoom out" to 3).forEach { (n, v) -> AnimChip(n, aOut == v) { aOut = v } }
                }
                Text("Loop", color = Color(0xFFD9CCF2), fontSize = 13.sp)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("None" to 0, "Pulse" to 1, "Shake" to 2, "Float" to 3).forEach { (n, v) -> AnimChip(n, aLoop == v) { aLoop = v } }
                }
                Text("Speed of in / out: ${String.format(Locale.US, "%.1f", ms / 1000f)} s", color = Color(0xFFD9CCF2), fontSize = 13.sp)
                Slider(value = ms, onValueChange = { ms = it }, valueRange = 200f..2000f, colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent))
            }
        },
        confirmButton = { TextButton(onClick = { onApply(aIn, aOut, aLoop, ms.toLong()) }) { Text("Done", color = Accent) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun AnimChip(label: String, on: Boolean, onClick: () -> Unit) = Text(
    label, color = Color.White, fontSize = 14.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
    modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) Accent else Color(0xFF34344A)).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 9.dp)
)

/** Text to speech: text box, language, voice style, speed. The voice is added as the voice-over. */
@Composable
fun TtsDialog(onCreate: (text: String, localeTag: String, voiceKind: Int, rate: Float) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    var lang by remember { mutableStateOf("en-US") }
    var kind by remember { mutableStateOf(0) }
    var rate by remember { mutableFloatStateOf(1f) }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Panel, titleContentColor = Color.White, textContentColor = Color.White,
        title = { Text("Text to speech") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = text, onValueChange = { text = it.take(600) }, placeholder = { Text("Type what the voice should say...") },
                    modifier = Modifier.fillMaxWidth(), minLines = 3, maxLines = 6,
                    colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White, focusedBorderColor = Accent, unfocusedBorderColor = Color(0xFF4A4A63), cursorColor = Accent)
                )
                Text("Language", color = Color(0xFFD9CCF2), fontSize = 13.sp)
                ChipRow(listOf("English" to 0, "Urdu" to 1, "Hindi" to 2), when (lang) { "ur-PK" -> 1; "hi-IN" -> 2; else -> 0 }) { lang = listOf("en-US", "ur-PK", "hi-IN")[it] }
                Text("Voice", color = Color(0xFFD9CCF2), fontSize = 13.sp)
                ChipRow(listOf("Normal" to 0, "Deep" to 1, "High" to 2), kind) { kind = it }
                Text("Speed: ${String.format(Locale.US, "%.1f", rate)}x", color = Color(0xFFD9CCF2), fontSize = 13.sp)
                Slider(value = rate, onValueChange = { rate = it }, valueRange = 0.6f..1.6f, colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent))
                Text("Uses the voices installed on your phone. This replaces the current voice-over.", color = Color(0xFF9A9AAE), fontSize = 12.sp)
            }
        },
        confirmButton = { TextButton(onClick = { onCreate(text, lang, kind, rate) }) { Text("Create", color = Accent) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
