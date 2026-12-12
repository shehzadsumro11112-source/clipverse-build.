package com.clipverse.app.feature.proeditor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

// Transform (like CapCut): the selected main clip is zoomed / moved with two fingers on the preview, plus Rotate, Mirror, Advanced.
// It is stored as ONE keyframe on the clip (the zoom / move system the preview and the export already use).

private val XfTeal = Color(0xFF22D3EE)

/** On the preview while Transform is open: pinch = zoom, drag = move (the whole video picture). Teal frame shows the mode. */
@Composable
fun ClipTransformLayer(xf: ClipKf, onStart: () -> Unit, onChange: (ClipKf) -> Unit, onEnd: () -> Unit) {
    val xfNow by rememberUpdatedState(xf)
    val startNow by rememberUpdatedState(onStart)
    val changeNow by rememberUpdatedState(onChange)
    val endNow by rememberUpdatedState(onEnd)
    Box(
        Modifier.fillMaxSize()
            .border(2.dp, XfTeal)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    startNow()
                    do {
                        val ev = awaitPointerEvent()
                        val z = ev.calculateZoom()
                        val p = ev.calculatePan()
                        if (z != 1f || p != Offset.Zero) {
                            val cur = xfNow
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val h = size.height.toFloat().coerceAtLeast(1f)
                            changeNow(
                                cur.copy(
                                    scale = (cur.scale * z).coerceIn(XF_MIN_SCALE, XF_MAX_SCALE),
                                    x = (cur.x + p.x / w).coerceIn(-1f, 1f),
                                    y = (cur.y + p.y / h).coerceIn(-1f, 1f)
                                )
                            )
                        }
                        ev.changes.forEach { if (it.positionChanged()) it.consume() }
                    } while (ev.changes.any { it.pressed })
                    endNow()
                }
            }
    ) {
        Text(
            "Pinch = zoom  •  Drag = move", color = Color.White, fontSize = 10.sp,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 6.dp).clip(RoundedCornerShape(6.dp))
                .background(Color(0x99000000)).padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}

const val XF_MIN_SCALE = 0.3f
const val XF_MAX_SCALE = 4f

@Composable
private fun XfButton(label: String, icon: ImageVector, on: Boolean = false, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(10.dp)).background(if (on) XfTeal.copy(alpha = 0.18f) else Color(0xFF1E1E2C))
            .clickable(onClick = onClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, label, tint = if (on) XfTeal else Color.White, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(3.dp))
        Text(label, color = if (on) XfTeal else Color.White, fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
private fun XfSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, text: String, onChange: (Float) -> Unit, onDone: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color(0xFFCFCFE0), fontSize = 11.sp, modifier = Modifier.width(54.dp))
        Slider(
            value = value.coerceIn(range.start, range.endInclusive), onValueChange = onChange, onValueChangeFinished = onDone, valueRange = range,
            colors = SliderDefaults.colors(thumbColor = XfTeal, activeTrackColor = XfTeal), modifier = Modifier.weight(1f)
        )
        Text(text, color = Color.White, fontSize = 11.sp, modifier = Modifier.width(44.dp))
    }
}

/**
 * Transform buttons: Rotate (90°), Mirror, Advanced (scale / position sliders), Reset, Done.
 * [onChange] = live while sliding, [onCommit] = save (one undo step).
 */
@Composable
fun TransformPanel(
    xf: ClipKf, mirrored: Boolean, hasKeyframes: Boolean,
    onRotate: () -> Unit, onMirror: () -> Unit, onReset: () -> Unit, onDone: () -> Unit,
    onChange: (ClipKf) -> Unit, onCommit: () -> Unit,
    modifier: Modifier = Modifier
) {
    var advanced by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth().padding(horizontal = 12.dp).navigationBarsPadding().padding(bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Transform", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text("${(xf.scale * 100).roundToInt()}%", color = XfTeal, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(10.dp))
            Box(
                Modifier.size(30.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Color(0xFF7C4DFF), Color(0xFF4F7CFF)))).clickable(onClick = onDone),
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Filled.Check, "Done", tint = Color.White, modifier = Modifier.size(18.dp)) }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            XfButton("Rotate", Icons.Filled.RotateRight, onClick = onRotate, modifier = Modifier.weight(1f))
            XfButton("Mirror", Icons.Filled.Flip, on = mirrored, onClick = onMirror, modifier = Modifier.weight(1f))
            XfButton("Advanced", Icons.Filled.Tune, on = advanced, onClick = { advanced = !advanced }, modifier = Modifier.weight(1f))
            XfButton("Reset", Icons.Filled.Refresh, onClick = onReset, modifier = Modifier.weight(1f))
        }
        if (advanced) {
            Spacer(Modifier.height(6.dp))
            XfSlider("Scale", xf.scale, XF_MIN_SCALE..XF_MAX_SCALE, "${(xf.scale * 100).roundToInt()}%", { onChange(xf.copy(scale = it)) }, onCommit)
            XfSlider("Left/Right", xf.x, -1f..1f, "${(xf.x * 100).roundToInt()}", { onChange(xf.copy(x = it)) }, onCommit)
            XfSlider("Up/Down", xf.y, -1f..1f, "${(xf.y * 100).roundToInt()}", { onChange(xf.copy(y = it)) }, onCommit)
        }
        Text(
            if (hasKeyframes) "This clip has zoom keyframes: moving it here makes one fixed zoom for the whole clip."
            else "Pinch the video in the preview to zoom, drag to move. Rotate and Mirror work on the whole video.",
            color = Color(0xFF9A9AB2), fontSize = 10.sp, modifier = Modifier.padding(top = 6.dp)
        )
    }
}
