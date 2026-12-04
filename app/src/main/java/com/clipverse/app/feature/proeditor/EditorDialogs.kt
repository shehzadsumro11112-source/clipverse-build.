package com.clipverse.app.feature.proeditor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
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
    object ExportOptions : EditorDialog
    object Exporting : EditorDialog
}

@Composable
fun TrimDialog(clip: Clip, onApply: (Long, Long) -> Unit, onDismiss: () -> Unit) {
    var range by remember { mutableStateOf(clip.startMs.toFloat()..clip.endMs.toFloat()) }
    AlertDialog(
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
    SliderDialog("Speed", String.format(Locale.US, "%.2fx", v), v, 0.25f..4f, { v = (it * 20).toInt() / 20f }, { onApply(v) }, onDismiss)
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

@Composable
private fun SliderDialog(
    title: String, valueText: String, value: Float, range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit, onApply: () -> Unit, onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Panel, titleContentColor = Color.White, textContentColor = Color.White,
        title = { Text(title) },
        text = {
            Column {
                Text(valueText, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Accent)
                Slider(value = value, onValueChange = onChange, valueRange = range, colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent))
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
fun ExportOptionsSheet(isPro: Boolean, onPick: (ExportQuality) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Panel, contentColor = Color.White) {
        Column(Modifier.padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Export", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            ExportQuality.values().forEach { q ->
                val locked = q.isPro && !isPro
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF26263A)).clickable { onPick(q) }.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(q.label, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Text(
                            if (q.isPro || isPro) "No watermark" else "With ClipVerse watermark",
                            color = Color(0xFF9A9AAE), fontSize = 13.sp
                        )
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
fun ExportProgressDialog(progress: Int, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = {}, containerColor = Panel, titleContentColor = Color.White, textContentColor = Color.White,
        title = { Text("Exporting...") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth(), color = Accent)
                Text("$progress%", fontWeight = FontWeight.Bold)
            }
        },
        confirmButton = { TextButton(onClick = onCancel) { Text("Cancel", color = Color(0xFFFF6B6B)) } }
    )
}
