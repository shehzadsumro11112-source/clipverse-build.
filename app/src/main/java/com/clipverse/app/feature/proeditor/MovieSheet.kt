@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.clipverse.app.feature.proeditor

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val Panel = Color(0xFF1B1B27)
private val Tile = Color(0xFF26263A)
private val Accent = Color(0xFF7C5CFF)
private val Muted = Color(0xFF9A9AAE)

@Composable
private fun Head(text: String, hint: String? = null) = Column {
    Text(text, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    if (hint != null) Text(hint, color = Muted, fontSize = 12.sp, lineHeight = 15.sp)
}

@Composable
private fun Pill(text: String, on: Boolean, onClick: () -> Unit) = Text(
    text, color = Color.White, fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, maxLines = 1,
    modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(if (on) Accent else Tile).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp)
)

@Composable
private fun Pills(content: @Composable () -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }

/** One sound of the film. The picture is not touched while the finger moves; the value is set when it is lifted. */
@Composable
private fun Fader(name: String, value: Float, onSet: (Float) -> Unit) {
    var v by remember(value) { mutableFloatStateOf(value.coerceIn(0f, 1f)) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(name, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(104.dp))
        Slider(
            value = v, onValueChange = { v = it }, onValueChangeFinished = { onSet(v) }, modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent)
        )
        Text("${(v * 100).toInt()}", color = Muted, fontSize = 12.sp, textAlign = TextAlign.End, modifier = Modifier.width(30.dp))
    }
}

/** Movie tools: sound mixer, music that gives way to the voice, looks, bars, black, credits. [change] = one step that can be undone. */
@Composable
fun MovieSheet(state: EditorState, listening: Boolean, change: (String?, (EditorState) -> EditorState) -> Unit, onCredits: (String) -> Unit, onDismiss: () -> Unit) {
    var credits by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Panel, contentColor = Color.White, scrimColor = Color.Transparent) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) { MovieTools(state, listening, change) { credits = true } }
    }
    if (credits) CreditsDialog(onAdd = { credits = false; onCredits(it) }, onDismiss = { credits = false })
}

@Composable
internal fun MovieTools(state: EditorState, listening: Boolean, change: (String?, (EditorState) -> EditorState) -> Unit, onCredits: () -> Unit) {
    Text("Movie", fontSize = 20.sp, fontWeight = FontWeight.Bold)
    Head("Sound mixer")
    Column {
        if (state.clips.isNotEmpty()) Fader("Video", state.clips.maxOf { it.volume }) { v -> change("mixv") { s -> s.copy(clips = s.clips.map { it.copy(volume = v) }) } }
        state.overlays.forEachIndexed { i, o -> key(o.id) { Fader("Overlay ${i + 1}", o.volume) { v -> change("mixo${o.id}") { s -> s.copy(overlays = s.overlays.map { if (it.id == o.id) it.copy(volume = v) else it }) } } } }
        state.audio?.let { a -> Fader(a.name, a.volume) { v -> change("mixa") { s -> s.copy(audio = s.audio?.copy(volume = v)) } } }
        state.extraAudios.forEach { a -> key(a.id) { Fader(a.name, a.volume) { v -> change("mixa${a.id}") { s -> s.copy(extraAudios = s.extraAudios.map { if (it.id == a.id) it.copy(volume = v) else it }) } } } }
        state.voice?.let { a -> Fader("Your voice", a.volume) { v -> change("mixw") { s -> s.copy(voice = s.voice?.copy(volume = v)) } } }
    }
    val music = listOfNotNull(state.audio).plus(state.extraAudios).any { !it.waveform }
    Head("Lower the music while somebody speaks", if (!music) "Add music first: Audio, then Music." else if (listening) "Listening to your film..." else null)
    Pills { Duck.steps.forEach { (n, v) -> Pill(n, state.duck == v) { change(null) { it.copy(duck = v) } } } }
    Head("Film look")
    val worn = Movie.worn(state)
    Pills {
        Pill("None", state.filterIndex == 0) { change(null) { Movie.wear(it, null) } }
        Movie.looks.forEach { l -> Pill(l.name, worn === l) { change(null) { Movie.wear(it, l) } } }
    }
    Head("Cinema bars")
    Pills { Movie.bars.forEach { (n, v) -> Pill(n, state.bars == v) { change(null) { it.copy(bars = v) } } } }
    Head("Beginning and end")
    Pills {
        val a = Movie.opensFromBlack(state); val b = Movie.endsInBlack(state)
        Pill("Open from black", a) { change(null) { Movie.fromBlack(it, !a) } }
        Pill("End in black", b) { change(null) { Movie.toBlack(it, !b) } }
        Pill("Rolling credits", false, onCredits)
    }
}

@Composable
private fun CreditsDialog(onAdd: (String) -> Unit, onDismiss: () -> Unit) {
    var t by remember { mutableStateOf(Movie.SAMPLE) }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Panel, titleContentColor = Color.White, textContentColor = Color.White,
        title = { Text("Rolling credits") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("They roll over black after the end of your film.", color = Muted, fontSize = 13.sp)
                OutlinedTextField(
                    t, { t = it.take(4000) }, modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 260.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White, focusedBorderColor = Accent, cursorColor = Accent)
                )
            }
        },
        confirmButton = { TextButton(onClick = { onAdd(t) }, enabled = t.isNotBlank()) { Text("Add", color = Color.White, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = Muted) } }
    )
}

// ------------------------------------------------------------------ my effects

@Composable
fun MyFxSheet(items: List<MyFx.Item>, busy: Int?, lut: String?, onAdd: () -> Unit, onUse: (MyFx.Item) -> Unit, onDelete: (MyFx.Item) -> Unit, onNoLut: () -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Panel, contentColor = Color.White, scrimColor = Color.Transparent) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) { MyFxTools(items, busy, lut, onAdd, onUse, onDelete, onNoLut) }
    }
}

@Composable
internal fun MyFxTools(items: List<MyFx.Item>, busy: Int?, lut: String?, onAdd: () -> Unit, onUse: (MyFx.Item) -> Unit, onDelete: (MyFx.Item) -> Unit, onNoLut: () -> Unit) {
    var ask by remember { mutableStateOf<MyFx.Item?>(null) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("My effects", fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (lut != null) TextButton(onClick = onNoLut) { Text("Remove colour look", color = Muted, fontSize = 13.sp) }
    }
    Row(
        Modifier.fillMaxWidth().height(46.dp).clip(RoundedCornerShape(12.dp)).background(Accent).clickable(enabled = busy == null, onClick = onAdd),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
    ) {
        if (busy != null) CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp) else Icon(Icons.Filled.Add, null, tint = Color.White, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(if (busy == null) "Add from phone" else if (busy == 0) "Adding..." else "Adding... $busy", color = Color.White, fontWeight = FontWeight.Bold)
    }
    Text(
        if (items.isEmpty()) "Add effects that you downloaded: videos on black or green (fire, dust, light leaks, smoke), colour looks (.cube), PNG, GIF, sounds, or a whole pack (.zip). Files made for other editing programs cannot be opened."
        else "Tap to put it at the white line. Hold to delete.",
        color = Muted, fontSize = 12.sp, lineHeight = 16.sp
    )
    BoxWithConstraints {
        val n = (maxWidth / 104.dp).toInt().coerceIn(3, 8)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items.chunked(n).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { i -> key(i.file.path) { FxTile(i, on = i.file.path == lut, onUse = { onUse(i) }, onHold = { ask = i }, modifier = Modifier.weight(1f)) } }
                    repeat(n - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
    ask?.let { i ->
        AlertDialog(
            onDismissRequest = { ask = null }, containerColor = Panel, titleContentColor = Color.White, textContentColor = Color.White,
            title = { Text("Delete this effect?") }, text = { Text(i.name) },
            confirmButton = { TextButton(onClick = { ask = null; onDelete(i) }) { Text("Delete", color = Color(0xFFFF6B6B), fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton(onClick = { ask = null }) { Text("Cancel", color = Muted) } }
        )
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun FxTile(item: MyFx.Item, on: Boolean, onUse: () -> Unit, onHold: () -> Unit, modifier: Modifier) {
    val ctx = LocalContext.current
    val pic by produceState<Bitmap?>(null, item.file.path) {
        value = when (item.kind) {
            MyFx.Kind.SCREEN, MyFx.Kind.GREEN, MyFx.Kind.BLUE, MyFx.Kind.VIDEO -> ThumbnailStore.frame(ctx, Uri.fromFile(item.file), 1000L)
            MyFx.Kind.PICTURE -> withContext(Dispatchers.IO) {
                runCatching {
                    val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(item.file.path, b)
                    BitmapFactory.decodeFile(item.file.path, BitmapFactory.Options().apply { inSampleSize = (maxOf(b.outWidth, b.outHeight) / 240).coerceAtLeast(1) })
                }.getOrNull()
            }
            MyFx.Kind.GIF -> withContext(Dispatchers.IO) { runCatching { GifFrames.open(item.file)?.let { it.frameAt(it.durationMs / 2L, 200).copy(Bitmap.Config.ARGB_8888, false) } }.getOrNull() }
            else -> null
        }
    }
    Column(
        modifier.clip(RoundedCornerShape(12.dp)).background(Tile).then(if (on) Modifier.border(2.dp, Accent, RoundedCornerShape(12.dp)) else Modifier)
            .combinedClickable(onClick = onUse, onLongClick = onHold)
    ) {
        Box(Modifier.fillMaxWidth().height(64.dp).background(Color(0xFF101018)), contentAlignment = Alignment.Center) {
            val p = pic
            if (p != null) Image(p.asImageBitmap(), null, contentScale = if (item.kind == MyFx.Kind.PICTURE || item.kind == MyFx.Kind.GIF) ContentScale.Fit else ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Icon(when (item.kind) { MyFx.Kind.SOUND -> Icons.Filled.MusicNote; MyFx.Kind.LUT -> Icons.Filled.Palette; else -> Icons.Filled.AutoAwesome }, null, tint = Muted)
        }
        Text(item.name, color = Color.White, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 5.dp))
        Text(item.kind.label, color = Muted, fontSize = 10.sp, maxLines = 1, modifier = Modifier.padding(start = 6.dp, end = 6.dp, bottom = 6.dp))
    }
}
