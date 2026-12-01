@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.clipverse.app.feature.editor

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.feature.upload.VideoPrep
import java.io.File

private val textColors = listOf(
    0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0xFFFFD60A.toInt(), 0xFFFF2D7A.toInt(),
    0xFFFF3B30.toInt(), 0xFF34C759.toInt(), 0xFF0A84FF.toInt(), 0xFF5AC8FA.toInt()
)

private val emojis = listOf(
    "😀", "😂", "🤣", "😍", "😎", "🥳", "😮", "😭", "🔥", "❤️", "💯", "✨",
    "👍", "👏", "🙌", "💪", "🎉", "🎵", "⭐", "🌈", "🚀", "🐱", "🍕", "👑"
)

@Composable
internal fun ToolPanel(vm: EditorViewModel, p: EditProject, pb: EditorPlayback, onSeek: (Long) -> Unit) {
    when (vm.tool) {
        Tool.TRIM -> TrimPanel(vm, p)
        Tool.SPLIT -> SplitPanel(vm, p, pb)
        Tool.FILTER -> FilterPanel(vm, p)
        Tool.TEXT -> TextPanel(vm, p)
        Tool.STICKER -> StickerPanel(vm, p)
        Tool.MUSIC -> MusicPanel(vm, p)
        Tool.VOICE -> VoicePanel(vm, p, pb)
        Tool.SPEED -> SpeedPanel(vm, p)
        Tool.ROTATE -> RotatePanel(vm, p)
        Tool.CROP -> CropPanel(vm, p)
        Tool.COVER -> CoverPanel(vm, p, onSeek)
    }
}

// ---------------------------------------------------------------- small helpers

@Composable
private fun Hint(text: String) {
    Text(text, color = CvColors.TextSecondary, fontSize = 12.sp)
}

@Composable
private fun PillButton(text: String, selected: Boolean = false, onClick: () -> Unit) {
    Text(
        text,
        color = Color.White,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) CvColors.Pink else Color(0x33FFFFFF))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    )
}

@Composable
private fun LabeledSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Column {
        Text(label, color = Color.White, fontSize = 12.sp)
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = CvColors.Pink,
                activeTrackColor = CvColors.Pink,
                inactiveTrackColor = Color(0x55FFFFFF)
            )
        )
    }
}

@Composable
private fun ColorRow(current: Int, onPick: (Int) -> Unit) {
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        textColors.forEach { c ->
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(Color(c))
                    .border(if (c == current) 3.dp else 1.dp, if (c == current) CvColors.Pink else Color(0x66FFFFFF), CircleShape)
                    .clickable { onPick(c) }
            )
        }
    }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = Color.White,
    unfocusedTextColor = Color.White,
    focusedBorderColor = CvColors.Pink,
    unfocusedBorderColor = Color(0x66FFFFFF),
    cursorColor = CvColors.Pink
)

// ---------------------------------------------------------------- 1) trim

@Composable
private fun TrimPanel(vm: EditorViewModel, p: EditProject) {
    val i = vm.selectedSegment.coerceIn(0, p.segments.lastIndex)
    val s = p.segments[i]
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "Part ${i + 1}: ${fmt(s.startMs)} - ${fmt(s.endMs)}  (${fmt(s.length)})",
            color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold
        )
        Hint("Drag the two white handles on the timeline to cut the start and the end. Drag anywhere else to move the playhead.")
        Text(
            "Final length: ${fmt(p.outDurationMs)}",
            color = if (p.outDurationMs > LONG_MAX_MS) CvColors.Error else CvColors.TextSecondary,
            fontSize = 12.sp
        )
        if (vm.canDeleteSegment()) {
            PillButton("Delete this part") { vm.deleteSegment() }
        }
    }
}

// ---------------------------------------------------------------- 9) split

@Composable
private fun SplitPanel(vm: EditorViewModel, p: EditProject, pb: EditorPlayback) {
    val ctx = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Hint("Move the playhead where you want to cut, then tap Split. Then tap a part on the timeline and delete it, or trim each part.")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton("Split at playhead") {
                pb.setPlaying(p, false)
                if (vm.split(vm.playheadMs)) Toast.makeText(ctx, "Split into 2 parts", Toast.LENGTH_SHORT).show()
                else Toast.makeText(ctx, "Move the playhead inside a part (not at its edge).", Toast.LENGTH_SHORT).show()
            }
            if (vm.canDeleteSegment()) PillButton("Delete selected part") { vm.deleteSegment() }
        }
        Hint("Parts: ${p.segments.size}   Selected: ${vm.selectedSegment + 1}")
    }
}

// ---------------------------------------------------------------- 2) filters

@Composable
private fun FilterPanel(vm: EditorViewModel, p: EditProject) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Hint("Tap a filter. The preview changes at once.")
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Filters.all.forEach { f ->
                PillButton(f.name, selected = p.filterId == f.id) { vm.setFilter(f.id) }
            }
        }
    }
}

// ---------------------------------------------------------------- 3) text

@Composable
private fun TextPanel(vm: EditorViewModel, p: EditProject) {
    var input by remember { mutableStateOf("") }
    var color by remember { mutableIntStateOf(textColors[0]) }
    val sel = p.texts.firstOrNull { it.id == vm.selectedItem }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it.take(80) },
                placeholder = { Text("Type your text", color = CvColors.TextSecondary) },
                singleLine = true,
                modifier = Modifier.weight(1f),
                colors = fieldColors()
            )
            PillButton("Add", selected = true) {
                vm.addText(input, color)
                input = ""
            }
        }
        ColorRow(current = sel?.color ?: color) { c ->
            color = c
            sel?.let { vm.editText(it.id, color = c) }
        }
        if (sel != null) {
            LabeledSlider("Size", sel.size, 0.02f..0.2f) { vm.setItemSize(sel.id, it) }
            PillButton("Delete this text") { vm.deleteItem(sel.id) }
        } else {
            Hint("Add a text, then drag it on the video to move it. Pinch with two fingers to resize. Tap a text to select it.")
        }
    }
}

// ---------------------------------------------------------------- 7) stickers

@Composable
private fun StickerPanel(vm: EditorViewModel, p: EditProject) {
    val sel = p.stickers.firstOrNull { it.id == vm.selectedItem }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            emojis.chunked(12).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { e ->
                        Text(
                            e,
                            fontSize = 28.sp,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { vm.addSticker(e) }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }
        if (sel != null) {
            LabeledSlider("Size", sel.size, 0.04f..0.5f) { vm.setItemSize(sel.id, it) }
            PillButton("Delete this sticker") { vm.deleteItem(sel.id) }
        } else {
            Hint("Tap an emoji to add it. Drag it on the video to move it, pinch to resize.")
        }
    }
}

// ---------------------------------------------------------------- 4) music

@Composable
private fun MusicPanel(vm: EditorViewModel, p: EditProject) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u: Uri? ->
        if (u != null) vm.setMusic(u)
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton(if (p.musicPath == null) "Choose a song" else "Change song") { picker.launch("audio/*") }
            if (p.musicPath != null) PillButton("Remove") { vm.clearMusic() }
        }
        if (p.musicPath != null) {
            Text("♪ " + p.musicName, color = Color.White, fontSize = 13.sp, maxLines = 1)
        } else {
            Hint("Pick a song from your phone.")
        }
        LabeledSlider("Video sound: ${(p.videoVolume * 100).toInt()}%", p.videoVolume, 0f..2f) { vm.setVideoVolume(it) }
        if (p.musicPath != null) {
            LabeledSlider("Music: ${(p.musicVolume * 100).toInt()}%", p.musicVolume, 0f..2f) { vm.setMusicVolume(it) }
        }
        Hint("Above 100% is only heard in the final video. The song starts with the video and ends when the video ends.")

        // sounds saved from other videos (Shorts menu > Save sound)
        val me by com.clipverse.app.core.di.ServiceLocator.auth.user.collectAsState()
        androidx.compose.runtime.LaunchedEffect(me?.uid) { me?.uid?.let { com.clipverse.app.feature.sounds.SoundHub.ensureLoaded(it) } }
        val saved = com.clipverse.app.feature.sounds.SoundHub.saved
        Text("Saved sounds", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        if (vm.soundBusy) Text("Adding the sound...", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
        vm.soundError?.let { Text(it, color = CvColors.Error, fontSize = 12.sp) }
        if (saved.isEmpty()) {
            Hint("No saved sounds yet. On a Short tap the three dots, then Save sound.")
        } else {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                saved.forEach { s ->
                    PillButton("♪ " + s.by.ifBlank { "Original" }, selected = p.soundUrl == s.url) { vm.useSound(s) }
                }
            }
            Hint("Using a saved sound turns the original video sound off. You can turn it back on with the Video sound slider.")
        }
    }
}

// ---------------------------------------------------------------- 8) voice-over

@Composable
private fun VoicePanel(vm: EditorViewModel, p: EditProject, pb: EditorPlayback) {
    val ctx = LocalContext.current
    fun begin() {
        if (!pb.startRecording(p)) Toast.makeText(ctx, "The microphone could not be started.", Toast.LENGTH_SHORT).show()
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) begin() else Toast.makeText(ctx, "Allow the microphone to record your voice.", Toast.LENGTH_LONG).show()
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (pb.recording) {
                PillButton("■ Stop recording", selected = true) {
                    pb.stopRecording(p)?.let {
                        vm.setVoice(it)
                        Toast.makeText(ctx, "Voice-over saved", Toast.LENGTH_SHORT).show()
                    }
                }
                Text("● Recording...", color = CvColors.Error, fontSize = 13.sp)
            } else {
                PillButton(if (p.voicePath == null) "● Record voice-over" else "● Record again") {
                    if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) begin()
                    else permission.launch(Manifest.permission.RECORD_AUDIO)
                }
                if (p.voicePath != null) PillButton("Remove") { vm.clearVoice() }
            }
        }
        if (p.voicePath != null && !pb.recording) {
            LabeledSlider("Voice volume: ${(p.voiceVolume * 100).toInt()}%", p.voiceVolume, 0f..2f) { vm.setVoiceVolume(it) }
        }
        Hint("Recording starts from the beginning of the video and the video sound is muted meanwhile. Use headphones for the best result.")
    }
}

// ---------------------------------------------------------------- 5) speed

@Composable
private fun SpeedPanel(vm: EditorViewModel, p: EditProject) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf(0.5f to "0.5x Slow", 1f to "1x Normal", 2f to "2x Fast").forEach { (v, label) ->
                PillButton(label, selected = p.speed == v) { vm.setSpeed(v) }
            }
        }
        Hint("Final length: ${fmt(p.outDurationMs)}")
    }
}

// ---------------------------------------------------------------- 10) rotate / crop

@Composable
private fun RotatePanel(vm: EditorViewModel, p: EditProject) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PillButton("Rotate 90°  (now ${p.rotation}°)") { vm.rotate() }
        Hint("Each tap turns the video a quarter turn to the right.")
    }
}

@Composable
private fun CropPanel(vm: EditorViewModel, p: EditProject) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("orig" to "Original", "9:16" to "9:16 Tall", "1:1" to "1:1 Square", "4:5" to "4:5", "16:9" to "16:9 Wide").forEach { (v, label) ->
                PillButton(label, selected = p.crop == v) { vm.setCrop(v) }
            }
        }
        Hint("The picture is cut from the centre to the shape you choose.")
    }
}

// ---------------------------------------------------------------- 6) cover

/** Source position (ms) of a position in the FINAL video. */
internal fun sourceAt(p: EditProject, outMs: Long): Long {
    var rest = (outMs * p.speed).toLong()
    for (s in p.segments) {
        if (rest <= s.length) return s.startMs + rest
        rest -= s.length
    }
    return p.segments.last().endMs
}

@Composable
private fun CoverPanel(vm: EditorViewModel, p: EditProject, onSeek: (Long) -> Unit) {
    val ctx = LocalContext.current
    val frame by produceState<ImageBitmap?>(null, p.videoPath, p.coverMs) {
        kotlinx.coroutines.delay(150)
        value = VideoPrep.frameAt(ctx, Uri.fromFile(File(p.videoPath)), p.coverMs)?.asImageBitmap()
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(width = 84.dp, height = 112.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0x22FFFFFF))
        ) {
            frame?.let { Image(bitmap = it, contentDescription = "Cover", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().height(112.dp)) }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Hint("Slide to choose the cover picture (${fmt(p.outPosition(p.coverMs))})")
            LabeledSlider("", p.outPosition(p.coverMs).toFloat(), 0f..p.outDurationMs.toFloat().coerceAtLeast(1f)) {
                val src = sourceAt(p, it.toLong())
                vm.setCover(src)
                onSeek(src)
            }
        }
    }
}
