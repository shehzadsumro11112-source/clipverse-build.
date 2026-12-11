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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.border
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
 * Chroma key, like CapCut. NOT a dialog: it is a panel at the bottom of the editor (in place of the toolbar), so the
 * preview stays fully touchable. The colour is picked by dragging the round picker on the preview (see [ChromaPickerLayer]).
 *   Reset  |  Chroma key  |  tick
 *   [ colour picker circle ]  "Color picker"
 *   Intensity (50) / Shadow (0) / Feather edge (Free) / Clean up edge
 */
@Composable
fun ChromaKeyPanel(
    overlay: OverlayClip,
    onReset: () -> Unit,
    onDone: () -> Unit,
    onSim: (Float) -> Unit,
    onShadow: (Float) -> Unit,
    onSmooth: (Float) -> Unit,
    onClean: (Float) -> Unit
) {
    val cyan = Color(0xFF00C8E0)
    val picked = listOf(overlay.chromaC1, overlay.chromaC2, overlay.chromaC3).firstOrNull { it != 0 }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)).background(Color(0xFF1C1C1E))
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        // title row: Reset | Chroma key | tick
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Reset", fontSize = 16.sp, color = Color(0xFFD0D0D8), modifier = Modifier.clickable(onClick = onReset).padding(vertical = 6.dp, horizontal = 2.dp))
            Text("Chroma key", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Color.White, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.weight(1f))
            androidx.compose.material3.Icon(
                androidx.compose.material.icons.Icons.Filled.Check, "Done", tint = Color.White,
                modifier = Modifier.size(28.dp).clickable(onClick = onDone)
            )
        }
        // colour picker icon (shows the picked colour) + label
        Column(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(46.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color(0xFF2C2C2E))
                    .border(2.dp, Color.White, androidx.compose.foundation.shape.CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Box(Modifier.size(30.dp).clip(androidx.compose.foundation.shape.CircleShape)
                    .background(if (picked != null) Color(picked) else Color(0xFF3A3A3C)))
            }
            Text("Color picker", fontSize = 13.sp, color = Color.White, modifier = Modifier.padding(top = 4.dp))
        }
        ChromaSliderRow("Intensity", overlay.chromaSim, onSim, cyan)
        ChromaSliderRow("Shadow", overlay.chromaShadow, onShadow, cyan)
        ChromaSliderRow("Feather edge", overlay.chromaSmooth, onSmooth, cyan, free = true)
        ChromaSliderRow("Clean up edge", overlay.chromaClean, onClean, cyan)
    }
}

/** "Intensity            50" above a thin slider (0 .. 100). */
@Composable
private fun ChromaSliderRow(label: String, value: Float, onChange: (Float) -> Unit, cyan: Color, free: Boolean = false) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, fontSize = 14.sp, color = Color.White)
            if (free) {
                Text(
                    "Free", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.Black,
                    modifier = Modifier.padding(start = 6.dp).clip(RoundedCornerShape(4.dp)).background(cyan).padding(horizontal = 5.dp, vertical = 1.dp)
                )
            }
            Box(Modifier.weight(1f))
            Text("${(value * 100).roundToInt()}", fontSize = 14.sp, color = Color.White)
        }
        Slider(
            value = value, onValueChange = onChange, valueRange = 0f..1f,
            colors = androidx.compose.material3.SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = cyan, inactiveTrackColor = Color(0xFF48484A)),
            modifier = Modifier.heightIn(max = 28.dp)
        )
    }
}

/**
 * The round colour picker on the PREVIEW (shown while the Chroma key panel is open). Touch or drag anywhere: the circle
 * follows the finger and the colour of the overlay picture under it becomes the key colour at once.
 * The point is mapped from the preview into the overlay's own picture (position, size, turn and flip at the playhead).
 */
@Composable
fun ChromaPickerLayer(
    controller: PreviewController,
    overlay: OverlayClip,
    areaW: androidx.compose.ui.unit.Dp,
    areaH: androidx.compose.ui.unit.Dp,
    onGestureStart: () -> Unit,
    onPick: (Int) -> Unit
) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val wPx = with(density) { areaW.toPx() }
    val hPx = with(density) { areaH.toPx() }
    val overlayNow by androidx.compose.runtime.rememberUpdatedState(overlay)
    val pickNow by androidx.compose.runtime.rememberUpdatedState(onPick)
    val startNow by androidx.compose.runtime.rememberUpdatedState(onGestureStart)
    val frame by androidx.compose.runtime.produceState<android.graphics.Bitmap?>(null, overlay.id, overlay.uri, overlay.startMs, overlay.endMs) {
        val o = overlayNow
        val rel = ((controller.positionMs - o.timelineStartMs) * o.speed).toLong().coerceIn(0L, (o.endMs - o.startMs - 1L).coerceAtLeast(0L))
        var b = try { ThumbnailStore.frame(ctx, o.uri, o.startMs + rel) } catch (_: Exception) { null }
        if (b == null) { kotlinx.coroutines.delay(300); b = try { ThumbnailStore.frame(ctx, o.uri, o.startMs) } catch (_: Exception) { null } }
        value = b
    }
    val frameNow by androidx.compose.runtime.rememberUpdatedState(frame)
    var pos by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(androidx.compose.ui.geometry.Offset(wPx / 2f, hPx / 2f)) }
    var lastArgb by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) }

    fun pickAt(p: androidx.compose.ui.geometry.Offset) {
        val bmp = frameNow ?: return
        val o = overlayNow
        val l = o.lookAt(controller.positionMs)
        val w = l.scale * wPx
        val h = w * o.height / o.width.coerceAtLeast(1).toFloat()
        val dx = p.x - l.x * wPx
        val dy = p.y - l.y * hPx
        val rad = Math.toRadians(-l.rotation.toDouble())          // undo the turn of the overlay
        val rx = (dx * Math.cos(rad) - dy * Math.sin(rad)).toFloat()
        val ry = (dx * Math.sin(rad) + dy * Math.cos(rad)).toFloat()
        var u = rx / w + 0.5f
        val v = ry / h + 0.5f
        if (u < 0f || u > 1f || v < 0f || v > 1f) return          // the finger is not on the overlay picture
        if (o.flipH) u = 1f - u
        val x = (u * bmp.width).toInt().coerceIn(0, bmp.width - 1)
        val y = (v * bmp.height).toInt().coerceIn(0, bmp.height - 1)
        var r = 0; var g = 0; var b = 0; var n = 0
        for (yy in (y - 3)..(y + 3)) for (xx in (x - 3)..(x + 3)) {          // average a small square: a noisy pixel must not decide
            if (xx < 0 || yy < 0 || xx >= bmp.width || yy >= bmp.height) continue
            val px = bmp.getPixel(xx, yy)
            r += android.graphics.Color.red(px); g += android.graphics.Color.green(px); b += android.graphics.Color.blue(px); n++
        }
        if (n == 0) return
        val argb = android.graphics.Color.rgb(r / n, g / n, b / n)
        if (argb != lastArgb) { lastArgb = argb; pickNow(argb) }
    }

    Box(
        Modifier.fillMaxSize().pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                startNow()
                pos = down.position; pickAt(down.position); down.consume()
                do {
                    val ev = awaitPointerEvent()
                    val ch = ev.changes.firstOrNull()
                    if (ch != null && ch.pressed) { pos = ch.position; pickAt(ch.position); ch.consume() }
                } while (ev.changes.any { it.pressed })
            }
        }
    ) {
        // small status line (which path keys the preview, frames, timing): so the result can be reported from the phone alone
        Text(
            controller.chromaStatus(overlay.id), fontSize = 9.sp, color = Color(0xCCFFFFFF),
            modifier = Modifier.align(Alignment.TopStart).padding(4.dp).background(Color(0x66000000))
        )
        val ring = 22.dp
        Column(
            Modifier
                .offset { androidx.compose.ui.unit.IntOffset((pos.x - with(density) { 80.dp.toPx() }).roundToInt(), (pos.y - with(density) { ring.toPx() }).roundToInt()) }
                .width(160.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                Modifier.size(ring * 2).clip(androidx.compose.foundation.shape.CircleShape)
                    .background(if (lastArgb != 0) Color(lastArgb) else Color(0x33FFFFFF))
                    .border(3.dp, Color.White, androidx.compose.foundation.shape.CircleShape)
            ) {
                Box(Modifier.fillMaxSize().padding(1.dp).border(1.dp, Color(0x66000000), androidx.compose.foundation.shape.CircleShape))
            }
            Text(
                "Drag to select color", fontSize = 13.sp, color = Color.White, fontWeight = FontWeight.Medium,
                style = androidx.compose.ui.text.TextStyle(shadow = androidx.compose.ui.graphics.Shadow(Color.Black, androidx.compose.ui.geometry.Offset(0f, 1f), 6f)),
                modifier = Modifier.padding(top = 8.dp)
            )
        }
    }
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
