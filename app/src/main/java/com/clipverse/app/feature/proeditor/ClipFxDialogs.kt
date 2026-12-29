package com.clipverse.app.feature.proeditor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
private fun FxChip(label: String, on: Boolean, onClick: () -> Unit) = Text(
    label, color = Color.White, fontSize = 14.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
    modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) Color(0xFF7C5CFF) else Color(0xFF34344A)).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 9.dp)
)

@Composable
private fun FxLabel(text: String, hint: String? = null) {
    Text(text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    if (hint != null) Text(hint, fontSize = 12.sp, color = Color(0xFF9A98B5))
}

/** Voice effects, noise reduction, speed curve and camera motion for one clip (and the voice-over effect). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ClipFxDialog(
    clip: Clip,
    hasVoiceOver: Boolean,
    voiceOverFx: Int,
    onVoiceFx: (Int) -> Unit,
    onVoiceOverFx: (Int) -> Unit,
    onDenoise: () -> Unit,
    onCurve: (SpeedCurve?) -> Unit,
    onMotion: (Int) -> Unit,
    onFx: (Int) -> Unit,
    onEq: (Int) -> Unit,
    onKeyframes: () -> Unit,
    onDismiss: () -> Unit
) {
    ToolBox(
        scrolls = true,
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
        title = { Text("Clip effects") },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FxLabel("Voice effect (video sound)")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    voiceFxNames.forEachIndexed { i, n -> FxChip(n, clip.voiceFx == i) { onVoiceFx(i) } }
                }
                if (hasVoiceOver) {
                    FxLabel("Voice effect (voice-over)")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        voiceFxNames.forEachIndexed { i, n -> FxChip(n, voiceOverFx == i) { onVoiceOverFx(i) } }
                    }
                }
                FxLabel("Video effect", "Runs on this whole clip.")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    fxNames.forEachIndexed { i, n -> FxChip(n, clip.fx == i) { onFx(i) } }
                }
                FxLabel("Equalizer", "Changes bass / treble of the video sound. Heard in the exported video.")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    eqNames.forEachIndexed { i, n -> FxChip(n, clip.eq == i) { onEq(i) } }
                }
                FxLabel("Noise reduction", "Removes background hiss and rumble from the video sound. Heard in the exported video.")
                FxChip(if (clip.denoise) "On" else "Off", clip.denoise, onDenoise)
                FxLabel("Speed curve", "Cuts this clip into parts with different speeds.")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FxChip("Normal", false) { onCurve(null) }
                    speedCurves.forEach { c -> FxChip(c.name, false) { onCurve(c) } }
                }
                FxLabel("Zoom / move keyframes", if (clip.keyframes.isEmpty()) "Set your own zoom and move at any moment of the clip." else "${clip.keyframes.size} keyframes on this clip.")
                FxChip("Edit keyframes...", clip.keyframes.isNotEmpty(), onKeyframes)
                FxLabel("Camera motion", "A ready-made zoom / pan (it becomes keyframes you can edit).")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    motionNames.forEachIndexed { i, n -> FxChip(n, clip.motion == i) { onMotion(i) } }
                }
            }
        }
    )
}

/** Beat sync: choose how often the video is cut. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BeatSyncDialog(onApply: (every: Int) -> Unit, onDismiss: () -> Unit) {
    ToolBox(
        onDismissRequest = onDismiss,
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        title = { Text("Beat sync") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("The beat of your music is found on the phone and the video is cut on it.", fontSize = 13.sp)
                FxLabel("Cut on every...")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("beat" to 1, "2nd beat" to 2, "4th beat" to 4, "8th beat" to 8).forEach { (n, v) -> FxChip(n, false) { onApply(v) } }
                }
            }
        }
    )
}

/** Blend mode of a picture / video layer. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BlendDialog(current: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    ToolBox(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
        title = { Text("Blend mode") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("How the layer mixes with the video below it. The mix is seen live in the preview and in the exported video.", fontSize = 13.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    blendNames.forEachIndexed { i, n -> FxChip(n, current == i) { onPick(i) } }
                }
            }
        }
    )
}


/** Zoom / move keyframe of a main clip at the playhead. [relMs] = playhead time inside the clip. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ClipKeyframeDialog(
    clip: Clip,
    relMs: Long,
    inside: Boolean,
    onSet: (scale: Float, x: Float, y: Float) -> Unit,
    onRemove: () -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit
) {
    val start = clipKfLook(clip.keyframes, relMs)
    var scale by androidx.compose.runtime.remember(clip.id, relMs) { androidx.compose.runtime.mutableFloatStateOf(start.scale) }
    var x by androidx.compose.runtime.remember(clip.id, relMs) { androidx.compose.runtime.mutableFloatStateOf(start.x) }
    var y by androidx.compose.runtime.remember(clip.id, relMs) { androidx.compose.runtime.mutableFloatStateOf(start.y) }
    val here = clip.keyframes.any { kotlin.math.abs(it.tMs - relMs) <= 80L }
    ToolBox(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
        title = { Text("Keyframe at ${formatTime(relMs)}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!inside) Text("Move the playhead inside this clip first.", fontSize = 13.sp, color = Color(0xFFFFB84D))
                Text("Between two keyframes the picture moves smoothly. Seen in the preview and in the export.", fontSize = 12.sp, color = Color(0xFF9A98B5))
                Text("Zoom  ${"%.2f".format(scale)}x", fontSize = 13.sp)
                androidx.compose.material3.Slider(scale, { scale = it }, valueRange = 1f..3f)
                Text("Move left / right  ${(x * 100).toInt()}", fontSize = 13.sp)
                androidx.compose.material3.Slider(x, { x = it }, valueRange = -0.5f..0.5f)
                Text("Move up / down  ${(y * 100).toInt()}", fontSize = 13.sp)
                androidx.compose.material3.Slider(y, { y = it }, valueRange = -0.5f..0.5f)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FxChip(if (here) "Update keyframe" else "Set keyframe here", true) { if (inside) onSet(scale, x, y) }
                    if (here) FxChip("Remove this one", false) { onRemove() }
                    if (clip.keyframes.isNotEmpty()) FxChip("Clear all", false) { onClear() }
                }
            }
        }
    )
}


/** Search GIFs (through our server) and tap one to add it. */
@Composable
fun GifSearchDialog(onPick: (GifItem) -> Unit, onDismiss: () -> Unit) {
    var query by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
    var found by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<List<GifItem>>(emptyList()) }
    var busy by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var error by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun run() {
        busy = true; error = null
        scope.launch {
            try { found = GifApi.search(query) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { error = e.message ?: "GIF search failed" }
            busy = false
        }
    }
    androidx.compose.runtime.LaunchedEffect(Unit) { run() }          // trending GIFs first
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        title = { Text("Search GIFs") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("happy, fire, funny...") },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { run() })
                )
                if (busy) Text("Searching...", fontSize = 13.sp, color = Color(0xFF9A98B5))
                error?.let { Text(it, fontSize = 13.sp, color = Color(0xFFFF6B6B)) }
                androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                    columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(3),
                    modifier = Modifier.fillMaxWidth().height(320.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(found.size) { i ->
                        val g = found[i]
                        coil.compose.AsyncImage(
                            model = g.thumb, contentDescription = null, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                            modifier = Modifier.height(96.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF26263A)).clickable { onPick(g) }
                        )
                    }
                }
                Text("GIFs by GIPHY", fontSize = 11.sp, color = Color(0xFF9A98B5))
            }
        }
    )
}
