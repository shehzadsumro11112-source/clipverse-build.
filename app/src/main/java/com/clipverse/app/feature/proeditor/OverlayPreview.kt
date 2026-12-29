package com.clipverse.app.feature.proeditor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.clip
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
    onTransform: (dx: Float, dy: Float, zoom: Float, turn: Float) -> Unit,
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
    val ghost = overlay.blend != 0 && controller.blendPreviewOn     // drawn by the GPU blend effect, not by this view
    // Version 22.1: a keyed layer (Normal blend) is keyed on the CPU and drawn right here, so the removed colour is really transparent
    val keyedView = overlay.chroma && !ghost
    val visible by remember(start, end) { derivedStateOf { controller.positionMs in start until end } }
    val overlayNow by rememberUpdatedState(overlay)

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
                        val turn = ev.calculateRotation()          // degrees, two-finger twist
                        if (zoom != 1f || pan != Offset.Zero || turn != 0f) {
                            if (!started) { started = true; startNow() }      // only a real move / pinch / twist makes an undo step
                            transformNow(pan.x / areaWNow, pan.y / areaHNow, zoom, turn)
                            ev.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (ev.changes.any { it.pressed })
                }
            }
    } else Modifier

    // Position, size, turn and opacity come from overlay.lookAt(time): keyframes + fades + animations. They are read in the
    // layout / draw phase, so while playing only this one box is re-laid out; nothing recomposes.
    Box(
        Modifier
            .offset {
                val o = overlayNow
                val l = o.lookAt(controller.positionMs)
                val w = l.scale * areaWNow
                val h = w * o.height / o.width.coerceAtLeast(1).toFloat()
                IntOffset((l.x * areaWNow - w / 2f).roundToInt(), (l.y * areaHNow - h / 2f).roundToInt())
            }
            .layout { measurable, _ ->
                val o = overlayNow
                val l = o.lookAt(controller.positionMs)
                val w = (l.scale * areaWNow).roundToInt().coerceAtLeast(2)
                val h = (w * o.height / o.width.coerceAtLeast(1).toFloat()).roundToInt().coerceAtLeast(2)
                val placeable = measurable.measure(Constraints.fixed(w, h))
                layout(w, h) { placeable.place(0, 0) }
            }
            .graphicsLayer {
                val l = overlayNow.lookAt(controller.positionMs)
                alpha = if (visible) l.opacity else 0f
                rotationZ = l.rotation
            }
            .then(touch)
            .then(if (selected && visible) Modifier.border(2.dp, Color.White) else Modifier)
    ) {
        Box(Modifier.fillMaxSize().clip(maskShape(overlay.mask))) {
            if (keyedView) {
                KeyedLayerView(controller, overlay)
            } else if (!ghost && controller.showsStills(overlay.id)) {
                LayerStills(controller, overlay)
            } else {
                AndroidView(
                    factory = { ctx ->
                        (android.view.LayoutInflater.from(ctx).inflate(com.clipverse.app.R.layout.editor_player, null) as PlayerView).apply {
                            useController = false
                        }
                    },
                    update = { it.player = if (!ghost && controller.overlayVersion >= 0) controller.overlayPlayerFor(overlay.id) else null },
                    onRelease = { it.player = null },
                    modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = if (overlay.flipH) -1f else 1f }
                )
            }
        }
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

/**
 * Version 22.1: a green-screen layer in the preview.
 *  - paused (or scrubbing): one exact frame of the layer is decoded once and keyed on the CPU; every slider move only re-keys that
 *    frame, so the picture changes within a few frames of the finger and the removed colour is transparent (colour 0, no green leak)
 *  - playing: the newest frame of the layer's own player, keyed the same way
 * Flip is already inside the picture, so no extra mirror here.
 */
@Composable
private fun KeyedLayerView(controller: PreviewController, overlay: OverlayClip) {
    // -1 while playing; while paused it changes every 40 ms of playhead movement (scrubbing)
    val pausedBucket by remember { derivedStateOf { if (controller.isPlaying) -1L else controller.positionMs / 40L } }
    val fingerprint = "${overlay.uri}|${overlay.startMs}|${overlay.endMs}|${overlay.speed}|${overlay.timelineStartMs}|${overlay.flipH}|" +
        "${overlay.chromaKey}|${overlay.chromaSim}|${overlay.chromaSmooth}|${overlay.chromaC1}|${overlay.chromaC2}|${overlay.chromaC3}|" +
        "${overlay.chromaShadow}|${overlay.chromaClean}"
    androidx.compose.runtime.LaunchedEffect(fingerprint, pausedBucket) {
        val t = controller.positionMs
        if (pausedBucket >= 0L && t >= overlay.timelineStartMs && t < overlay.timelineEndMs) controller.requestKeyedStill(overlay, t)
    }
    val bmp = controller.keyedBitmapFor(overlay.id)
    if (bmp != null && !bmp.isRecycled) {
        androidx.compose.foundation.Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = null,
            contentScale = androidx.compose.ui.layout.ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize()
        )
    }
}

/**
 * A layer whose own player cannot run next to the main video on this phone (too few video decoders): still pictures that follow the playhead,
 * two for each second. The main video plays on, and the export has the real layer.
 */
@Composable
private fun LayerStills(controller: PreviewController, overlay: OverlayClip) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val now by rememberUpdatedState(overlay)
    val at by remember(overlay.id) {
        derivedStateOf {
            val o = now
            o.startMs + (((controller.positionMs - o.timelineStartMs) * o.speed).toLong().coerceIn(0L, (o.endMs - o.startMs - 1L).coerceAtLeast(0L))) / 500L * 500L
        }
    }
    var pic by remember(overlay.uri) { androidx.compose.runtime.mutableStateOf<android.graphics.Bitmap?>(null) }
    androidx.compose.runtime.LaunchedEffect(overlay.uri, at) { ThumbnailStore.frame(ctx, overlay.uri, at)?.let { pic = it } }
    pic?.let {
        androidx.compose.foundation.Image(
            bitmap = it.asImageBitmap(), contentDescription = null, contentScale = androidx.compose.ui.layout.ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = if (overlay.flipH) -1f else 1f }
        )
    }
}
