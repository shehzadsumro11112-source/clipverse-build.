package com.clipverse.app.feature.proeditor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.PlayerView
import kotlin.math.roundToInt

/**
 * The picture-in-picture video on top of the preview, like CapCut:
 *  - one finger drags it, two fingers pinch it bigger / smaller,
 *  - when selected, the round handle in the corner also resizes it,
 *  - it is only visible while the playhead is inside its bar on the timeline.
 * Position and size are fractions of the video frame, so they match the exported video.
 */
@Composable
fun OverlayPreview(
    controller: PreviewController,
    overlay: OverlayClip,
    selected: Boolean,
    areaW: Dp,
    areaH: Dp,
    onSelect: () -> Unit,
    onGestureStart: () -> Unit,
    onTransform: (dx: Float, dy: Float, zoom: Float) -> Unit,
    onResizeScale: (Float) -> Unit
) {
    val density = LocalDensity.current
    val areaWPx = with(density) { areaW.toPx() }
    val areaHPx = with(density) { areaH.toPx() }
    val areaWNow by rememberUpdatedState(areaWPx)
    val areaHNow by rememberUpdatedState(areaHPx)
    val selectNow by rememberUpdatedState(onSelect)
    val startNow by rememberUpdatedState(onGestureStart)
    val transformNow by rememberUpdatedState(onTransform)
    val resizeNow by rememberUpdatedState(onResizeScale)

    val start = overlay.timelineStartMs
    val end = overlay.timelineEndMs
    val visible by remember(start, end) { derivedStateOf { controller.positionMs in start until end } }

    val wPx = overlay.scale * areaWPx
    val hPx = wPx * overlay.height / overlay.width.coerceAtLeast(1).toFloat()
    val xPx = overlay.x * areaWPx - wPx / 2f
    val yPx = overlay.y * areaHPx - hPx / 2f

    val interaction = remember { MutableInteractionSource() }
    val touch = if (visible) {
        Modifier
            .clickable(indication = null, interactionSource = interaction) { selectNow() }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var started = false
                    do {
                        val ev = awaitPointerEvent()
                        val zoom = ev.calculateZoom()
                        val pan = ev.calculatePan()
                        if (zoom != 1f || pan != Offset.Zero) {
                            if (!started) { started = true; startNow() }      // only a real move / pinch makes an undo step
                            transformNow(pan.x / areaWNow, pan.y / areaHNow, zoom)
                            ev.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (ev.changes.any { it.pressed })
                }
            }
    } else Modifier

    Box(
        Modifier
            .offset { IntOffset(xPx.roundToInt(), yPx.roundToInt()) }
            .size(with(density) { wPx.toDp() }, with(density) { hPx.toDp() })
            .alpha(if (visible) 1f else 0f)
            .then(touch)
            .then(if (selected && visible) Modifier.border(2.dp, Color.White) else Modifier)
    ) {
        AndroidView(
            factory = { ctx ->
                (android.view.LayoutInflater.from(ctx).inflate(com.clipverse.app.R.layout.editor_player, null) as PlayerView).apply {
                    useController = false
                    player = controller.overlayPlayer
                }
            },
            onRelease = { it.player = null },
            modifier = Modifier.fillMaxSize()
        )
        if (selected && visible) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .offset(12.dp, 12.dp)
                    .size(26.dp)
                    .background(Color.White, CircleShape)
                    .pointerInput(Unit) {
                        detectDragGestures(onDragStart = { startNow() }) { c, drag ->
                            c.consume()
                            // the corner moves by dx while the centre stays put, so the width changes by 2 * dx
                            resizeNow(2f * drag.x / areaWNow)
                        }
                    },
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Filled.OpenInFull, "Resize", tint = Color.Black, modifier = Modifier.size(14.dp)) }
        }
    }
}
