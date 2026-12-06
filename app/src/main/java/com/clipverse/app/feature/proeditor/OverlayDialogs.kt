package com.clipverse.app.feature.proeditor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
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

/**
 * Chroma key (like CapCut): tap the picture to pick the colour to remove (up to 3 points), then Intensity,
 * Shadow, Feather edge and Clean up edge. The panel sits at the bottom with no dimming, so the preview stays visible.
 */
@Composable
fun OverlayChromaDialog(
    overlay: OverlayClip,
    frame: android.graphics.Bitmap?,
    onOn: (Boolean) -> Unit,
    onKey: (Int) -> Unit,
    onPick: (Int) -> Unit,
    onClearPicks: () -> Unit,
    onSim: (Float) -> Unit,
    onSmooth: (Float) -> Unit,
    onShadow: (Float) -> Unit,
    onClean: (Float) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit
) {
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.SideEffect {
        (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window?.let { w ->
            w.setDimAmount(0f)
            w.setGravity(android.view.Gravity.BOTTOM)
        }
    }
    val picks = listOf(overlay.chromaC1, overlay.chromaC2, overlay.chromaC3).filter { it != 0 }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
        dismissButton = { TextButton(onClick = onReset) { Text("Reset") } },
        title = { Text("Chroma key") },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Remove background", fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Switch(checked = overlay.chroma, onCheckedChange = onOn)
                }
                Text("Color picker: tap the background (tap 2-3 places, light and dark parts, for uneven light)", fontSize = 12.sp, color = Color(0xFF9A9AAE))
                if (frame != null) {
                    androidx.compose.foundation.Image(
                        bitmap = frame.asImageBitmap(), contentDescription = "Pick a colour",
                        contentScale = androidx.compose.ui.layout.ContentScale.FillBounds,
                        modifier = Modifier.heightIn(max = 130.dp).aspectRatio(frame.width.toFloat() / frame.height)
                            .align(Alignment.CenterHorizontally).clip(RoundedCornerShape(10.dp))
                            .pointerInput(frame) {
                                detectTapGestures { off ->
                                    val x = (off.x / size.width * frame.width).toInt().coerceIn(0, frame.width - 1)
                                    val y = (off.y / size.height * frame.height).toInt().coerceIn(0, frame.height - 1)
                                    // average a small square so a noisy pixel does not decide
                                    var r = 0; var g = 0; var b = 0; var n = 0
                                    for (yy in (y - 3)..(y + 3)) for (xx in (x - 3)..(x + 3)) {
                                        if (xx < 0 || yy < 0 || xx >= frame.width || yy >= frame.height) continue
                                        val p = frame.getPixel(xx, yy)
                                        r += android.graphics.Color.red(p); g += android.graphics.Color.green(p); b += android.graphics.Color.blue(p); n++
                                    }
                                    if (n > 0) onPick(android.graphics.Color.rgb(r / n, g / n, b / n))
                                }
                            }
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (picks.isEmpty()) {
                        Chips(listOf("Green", "Blue", "Red"), overlay.chromaKey, onKey)
                    } else {
                        picks.forEach { Box(Modifier.size(28.dp).clip(RoundedCornerShape(14.dp)).background(Color(it))) }
                        Text("Clear", fontSize = 13.sp, color = Color(0xFFFF4D8D), modifier = Modifier.clickable { onClearPicks() }.padding(6.dp))
                    }
                }
                Text("Intensity ${(overlay.chromaSim * 100).roundToInt()}%", fontSize = 14.sp)
                Slider(value = overlay.chromaSim, onValueChange = onSim, valueRange = 0f..1f)
                Text("Shadow ${(overlay.chromaShadow * 100).roundToInt()}%", fontSize = 14.sp)
                Slider(value = overlay.chromaShadow, onValueChange = onShadow, valueRange = 0f..1f)
                Text("Feather edge ${(overlay.chromaSmooth * 100).roundToInt()}%", fontSize = 14.sp)
                Slider(value = overlay.chromaSmooth, onValueChange = onSmooth, valueRange = 0f..1f)
                Text("Clean up edge ${(overlay.chromaClean * 100).roundToInt()}%", fontSize = 14.sp)
                Slider(value = overlay.chromaClean, onValueChange = onClean, valueRange = 0f..1f)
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
