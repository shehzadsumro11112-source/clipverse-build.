package com.clipverse.app.feature.proeditor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ---------------------------------------------------------------------------------------------
// Crop (pinch zoom): the clip toolbar "Crop" button opens this mode. Two fingers on the preview make the picture bigger or
// smaller (1x - 4x), one finger moves it. It is saved as ONE zoom / move keyframe of the clip (ClipKf), so the existing
// zoom engine (clipMotionEffect) shows it in the preview and in the export. "Reset" removes it.
// ---------------------------------------------------------------------------------------------

/**
 * The zoom of the clip that is being cropped, read by the preview effect on every frame. A finger move only changes these numbers
 * (no rebuild of the effect chain), the clip itself is saved a moment after the fingers stop.
 */
class LiveCrop {
    @Volatile var clipId: Long = -1L
    @Volatile var scale: Float = 1f
    @Volatile var x: Float = 0f
    @Volatile var y: Float = 0f

    fun start(clip: Clip) {
        val k = if (clip.keyframes.isEmpty()) ClipKf(0L) else clipKfLook(clip.keyframes, 0L)
        scale = k.scale; x = k.x; y = k.y
        clipId = clip.id
    }

    fun stop() { clipId = -1L }
    fun reset() { scale = 1f; x = 0f; y = 0f }

    /** Adds a finger move ([dx], [dy] already in the clip's own picture direction) and a pinch factor. Returns the new zoom. */
    fun apply(dx: Float, dy: Float, zoom: Float): Float {
        val s = (scale * zoom).coerceIn(1f, 4f)
        val room = (s - 1f) / 2f          // how far the picture may move before an edge would show (same rule as clipMotionEffect)
        scale = s
        x = (x + dx).coerceIn(-room, room)
        y = (y + dy).coerceIn(-room, room)
        return s
    }
}

/**
 * A finger move on the preview ([fx], [fy] = share of the shown frame) -> the move inside the clip's own picture.
 * The zoom works on the picture BEFORE mirror, turn and the ratio crop, so those are undone here.
 */
fun cropDeltaToSource(state: EditorState, clip: Clip, fx: Float, fy: Float): Pair<Float, Float> {
    var x = fx
    var y = fy
    val turned = state.rotation % 180 != 0
    val srcAspect = clip.width.toFloat().coerceAtLeast(1f) / clip.height.coerceAtLeast(1).toFloat()
    val picAspect = if (turned) 1f / srcAspect else srcAspect
    val outAspect = outputAspect(state)
    // a ratio crop (fill) shows only a part of the picture on one side: a drag over the whole frame covers less of the picture
    if (cropAspect(state.crop) != null && state.fitMode == 0) {
        if (outAspect < picAspect) x *= outAspect / picAspect
        else if (outAspect > picAspect) y *= picAspect / outAspect
    }
    when (((state.rotation % 360) + 360) % 360) {
        90 -> { val nx = y; val ny = -x; x = nx; y = ny }
        180 -> { x = -x; y = -y }
        270 -> { val nx = -y; val ny = x; x = nx; y = ny }
    }
    if (state.mirror) x = -x
    return x to y
}

/**
 * Drawn over the preview while the Crop mode is open: catches the two-finger pinch and the one-finger move, shows a hint, the
 * zoom, a thirds grid, and the "Reset" / "Done" buttons.
 * [onTransform] gets the finger move as a share of the frame and the pinch factor, and returns the new zoom.
 */
@Composable
fun CropZoomLayer(
    startScale: Float,
    onTransform: (fx: Float, fy: Float, zoom: Float) -> Float,
    onReset: () -> Unit,
    onDone: () -> Unit
) {
    var shown by remember { mutableFloatStateOf(startScale) }
    Box(
        Modifier
            .fillMaxSize()
            .border(2.dp, Color.White.copy(alpha = 0.85f))
            .drawBehind {
                val line = Color.White.copy(alpha = 0.28f)
                for (i in 1..2) {
                    drawLine(line, Offset(size.width * i / 3f, 0f), Offset(size.width * i / 3f, size.height), 1.dp.toPx())
                    drawLine(line, Offset(0f, size.height * i / 3f), Offset(size.width, size.height * i / 3f), 1.dp.toPx())
                }
            }
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    shown = onTransform(pan.x / size.width.coerceAtLeast(1), pan.y / size.height.coerceAtLeast(1), zoom)
                }
            }
    ) {
        Text(
            "Pinch to zoom, drag to move  -  ${"%.1f".format(shown)}x",
            color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .align(Alignment.TopCenter).padding(top = 8.dp)
                .clip(RoundedCornerShape(50)).background(Color(0xAA000000)).padding(horizontal = 12.dp, vertical = 5.dp)
        )
        Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CropPill("Reset", false) { shown = 1f; onReset() }
            CropPill("Done", true, onDone)
        }
    }
}

@Composable
private fun CropPill(label: String, primary: Boolean, onClick: () -> Unit) {
    Text(
        label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (primary) Color(0xFF7C5CFF) else Color(0xCC1B1B27))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 7.dp)
    )
}
