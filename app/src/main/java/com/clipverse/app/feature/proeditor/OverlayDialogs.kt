package com.clipverse.app.feature.proeditor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt

private val ChipOn = Color(0xFF7C5CFF)
private val ChipOff = Color(0xFF2A2A38)

/** A small group of tappable pills, three per row. */
@Composable
private fun Chips(labels: List<String>, selected: Int, onPick: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        labels.withIndex().chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (i, label) ->
                    val on = i == selected
                    Text(
                        label, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                        color = if (on) Color.White else Color(0xFFB8B8C8),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (on) ChipOn else ChipOff)
                            .clickable { onPick(i) }
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}

private val speedValues = listOf(0.25f, 0.5f, 0.75f, 1f, 1.5f, 2f, 3f, 4f)

/** Speed of an overlay video (its sound follows). */
@Composable
fun OverlaySpeedDialog(overlay: OverlayClip, onSpeed: (Float) -> Unit, onDismiss: () -> Unit) {
    val current = speedValues.indices.minByOrNull { abs(speedValues[it] - overlay.speed) } ?: 3
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
        title = { Text("Speed") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Chips(speedValues.map { "${it}x" }, current) { onSpeed(speedValues[it]) }
                Text("The bar on the timeline gets shorter or longer with the speed.", fontSize = 12.sp, color = Color(0xFF9A9AAE))
            }
        }
    )
}

/** Shape the overlay video is cut into. */
@Composable
fun OverlayMaskDialog(overlay: OverlayClip, onMask: (Int) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
        title = { Text("Mask") },
        text = { Chips(listOf("None", "Circle", "Rounded"), overlay.mask, onMask) }
    )
}

/** Green screen: removes a plain background colour from the overlay video. */
@Composable
fun OverlayChromaDialog(
    overlay: OverlayClip,
    onOn: (Boolean) -> Unit,
    onKey: (Int) -> Unit,
    onSim: (Float) -> Unit,
    onSmooth: (Float) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
        title = { Text("Green screen") },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Remove background", fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Switch(checked = overlay.chroma, onCheckedChange = onOn)
                }
                Text("Colour to remove", fontSize = 13.sp, color = Color(0xFF9A9AAE))
                Chips(listOf("Green", "Blue", "Red"), overlay.chromaKey, onKey)
                Text("Strength ${(overlay.chromaSim * 100).roundToInt()}%", fontSize = 14.sp)
                Slider(value = overlay.chromaSim, onValueChange = onSim, valueRange = 0.02f..0.7f)
                Text("Soft edge ${(overlay.chromaSmooth * 100).roundToInt()}%", fontSize = 14.sp)
                Slider(value = overlay.chromaSmooth, onValueChange = onSmooth, valueRange = 0.01f..0.4f)
                Text("Works best when the video has one plain colour behind the person or object.", fontSize = 12.sp, color = Color(0xFF9A9AAE))
            }
        }
    )
}

private val animNames = listOf("None", "Zoom", "Left", "Right", "Up", "Down", "Spin")

/** Animation when the overlay video appears (In) and when it leaves (Out). */
@Composable
fun OverlayAnimDialog(
    overlay: OverlayClip,
    onIn: (Int) -> Unit,
    onOut: (Int) -> Unit,
    onMs: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val maxMs = minOf(2000L, overlay.lengthMs / 2).coerceAtLeast(300L).toFloat()
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
        title = { Text("Animation") },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("In (when it appears)", fontSize = 13.sp, color = Color(0xFF9A9AAE))
                Chips(animNames, overlay.animIn, onIn)
                Text("Out (when it leaves)", fontSize = 13.sp, color = Color(0xFF9A9AAE))
                Chips(animNames, overlay.animOut, onOut)
                Text("Duration ${"%.1f".format(overlay.animMs / 1000f)} s", fontSize = 14.sp)
                Slider(value = overlay.animMs.toFloat().coerceIn(200f, maxMs), onValueChange = { onMs(it.toLong()) }, valueRange = 200f..maxMs)
            }
        }
    )
}
