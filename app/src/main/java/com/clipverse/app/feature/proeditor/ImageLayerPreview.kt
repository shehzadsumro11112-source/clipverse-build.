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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlin.math.roundToInt

internal fun maskShape(mask: Int) = when (mask) {
    1 -> CircleShape                          // on a non-square picture this is an oval
    2 -> RoundedCornerShape(percent = 20)
    else -> RoundedCornerShape(0.dp)
}

/**
 * One picture overlay on the preview, like CapCut:
 *  one finger drags it, two fingers pinch (size) and twist (turn) it, the round corner handle resizes it.
 * It is only visible while the playhead is inside its bar on the timeline.
 * Position / size are fractions of the video frame, so they match the exported video.
 */
@Composable
fun ImageLayerView(
    layer: ImageLayer,
    controller: PreviewController,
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

    val start = layer.startMs
    val end = layer.endMs
    // a blended layer is drawn by the GPU blend effect; this box then only takes the touches and shows the frame
    val ghost = layer.blend != 0 && controller.blendPreviewOn
    val visible by remember(start, end) { derivedStateOf { controller.positionMs in start until end } }
    val interaction = remember { MutableInteractionSource() }
    if (!visible) return

    val wPx = layer.scale * areaWPx
    val hPx = wPx * layer.height / layer.width.coerceAtLeast(1).toFloat()
    val xPx = layer.x * areaWPx - wPx / 2f
    val yPx = layer.y * areaHPx - hPx / 2f

    // the outer box is not turned, so finger movements are measured on screen
    Box(
        Modifier
            .offset { IntOffset(xPx.roundToInt(), yPx.roundToInt()) }
            .size(with(density) { wPx.toDp() }, with(density) { hPx.toDp() })
            .clickable(indication = null, interactionSource = interaction) { selectNow() }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var started = false
                    do {
                        val ev = awaitPointerEvent()
                        val zoom = ev.calculateZoom()
                        val pan = ev.calculatePan()
                        val turn = ev.calculateRotation()
                        if (zoom != 1f || pan != Offset.Zero || turn != 0f) {
                            if (!started) { started = true; selectNow(); startNow() }     // only a real move makes an undo step
                            transformNow(pan.x / areaWNow, pan.y / areaHNow, zoom, turn)
                            ev.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (ev.changes.any { it.pressed })
                }
            }
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { rotationZ = layer.rotation; alpha = if (ghost) 0f else layer.opacity }
                .clip(maskShape(layer.mask))
                .then(if (selected && !ghost) Modifier.border(2.dp, Color.White) else Modifier)
        ) {
            if (layer.animated) {
                val gif = remember(layer.uri) { layer.uri.path?.let { GifFrames.open(java.io.File(it)) } }
                if (gif != null) {
                    val frame = (controller.positionMs - start).coerceAtLeast(0L) / 40L      // a new picture every 40 ms
                    val img = remember(frame, layer.uri) { gif.frameAt(frame * 40L, 480).asImageBitmap() }
                    androidx.compose.foundation.Image(
                        bitmap = img, contentDescription = null, contentScale = ContentScale.FillBounds,
                        modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = if (layer.flipH) -1f else 1f }
                    )
                }
            } else AsyncImage(
                model = layer.uri, contentDescription = null, contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = if (layer.flipH) -1f else 1f }
            )
        }
        if (selected && ghost) Box(Modifier.fillMaxSize().graphicsLayer { rotationZ = layer.rotation }.border(2.dp, Color.White))
        if (selected) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .offset(12.dp, 12.dp)
                    .size(26.dp)
                    .background(Color.White, CircleShape)
                    .pointerInput(Unit) {
                        detectDragGestures(onDragStart = { startNow() }) { c, drag ->
                            c.consume()
                            resizeNow(2f * drag.x / areaWNow)
                        }
                    },
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Filled.OpenInFull, "Resize", tint = Color.Black, modifier = Modifier.size(14.dp)) }
        }
    }
}

/** Opacity slider + mask choice for the selected picture. */
@Composable
fun ImageAdjustDialog(
    layer: ImageLayer,
    onOpacity: (Float) -> Unit,
    onMask: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    ToolBox(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
        title = { Text("Picture") },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Opacity ${(layer.opacity * 100).roundToInt()}%", fontSize = 14.sp)
                Slider(
                    value = layer.opacity, onValueChange = onOpacity, valueRange = 0.05f..1f,
                    colors = SliderDefaults.colors()
                )
                Text("Mask", fontSize = 14.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("None", "Oval", "Rounded").forEachIndexed { i, name ->
                        Text(
                            name, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                            color = if (layer.mask == i) Color.White else Color(0xFF444455),
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (layer.mask == i) Color(0xFF7C5CFF) else Color(0xFFE4E1F2))
                                .clickable { onMask(i) }
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }
    )
}

/** Settings of an overlay video: opacity, volume, fade in, fade out. */
@Composable
fun OverlayAdjustDialog(
    overlay: OverlayClip,
    onOpacity: (Float) -> Unit,
    onVolume: (Float) -> Unit,
    onFadeIn: (Long) -> Unit,
    onFadeOut: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val fadeMax = minOf(3000L, overlay.lengthMs / 2).coerceAtLeast(100L).toFloat()
    ToolBox(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
        title = { Text("Video layer") },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Opacity ${(overlay.opacity * 100).roundToInt()}%", fontSize = 14.sp)
                Slider(value = overlay.opacity, onValueChange = onOpacity, valueRange = 0.05f..1f)
                Text("Volume ${(overlay.volume * 100).roundToInt()}%", fontSize = 14.sp)
                Slider(value = overlay.volume, onValueChange = onVolume, valueRange = 0f..1f)
                Text("Fade in ${"%.1f".format(overlay.fadeInMs / 1000f)} s", fontSize = 14.sp)
                Slider(value = overlay.fadeInMs.toFloat(), onValueChange = { onFadeIn(it.toLong()) }, valueRange = 0f..fadeMax)
                Text("Fade out ${"%.1f".format(overlay.fadeOutMs / 1000f)} s", fontSize = 14.sp)
                Slider(value = overlay.fadeOutMs.toFloat(), onValueChange = { onFadeOut(it.toLong()) }, valueRange = 0f..fadeMax)
            }
        }
    )
}

/**
 * A text / sticker on the preview: one finger drags it, two fingers pinch (size) and twist (turn) it,
 * tap selects it. Position is a fraction of the frame, so it matches the exported video.
 */
@Composable
fun TextLayerView(
    item: TextItem,
    selected: Boolean,
    shortPx: Float,
    areaW: Dp,
    areaH: Dp,
    onSelect: () -> Unit,
    onGestureStart: () -> Unit,
    onTransform: (dx: Float, dy: Float, zoom: Float, turn: Float) -> Unit,
    positionProvider: () -> Long = { -1L }
) {
    val density = LocalDensity.current
    val areaWPx = with(density) { areaW.toPx() }
    val areaHPx = with(density) { areaH.toPx() }
    val areaWNow by rememberUpdatedState(areaWPx)
    val areaHNow by rememberUpdatedState(areaHPx)
    val selectNow by rememberUpdatedState(onSelect)
    val startNow by rememberUpdatedState(onGestureStart)
    val transformNow by rememberUpdatedState(onTransform)
    var size by remember { mutableStateOf(IntSize.Zero) }
    val style = styleFor(item)
    val color = item.colorArgb?.let { Color(it) } ?: style.color
    val animated = item.isMoving   // animations or a motion-tracking path
    // typewriter: how many letters are shown now (only recomposes while the letters change)
    val shownChars by remember(item) {
        androidx.compose.runtime.derivedStateOf {
            if (animated && item.animIn == 6) kotlin.math.ceil(textAnimAt(item, positionProvider().coerceAtLeast(item.startMs)).chars * item.text.length).toInt().coerceIn(1, item.text.length)
            else item.text.length
        }
    }

    Box(
        Modifier
            .offset { IntOffset((item.x * areaWPx - size.width / 2f).roundToInt(), (item.y * areaHPx - size.height / 2f).roundToInt()) }
            .onSizeChanged { size = it }
            .graphicsLayer {
                // text animation (in / out / loop), same maths as the export
                val p = positionProvider()
                if (animated && p >= 0L) {
                    val a = textAnimAt(item, p)
                    alpha = a.alpha; scaleX = a.scale; scaleY = a.scale
                    translationX = a.dx * areaWPx; translationY = a.dy * areaHPx
                }
            }
            .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { selectNow() }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var started = false
                    do {
                        val ev = awaitPointerEvent()
                        val zoom = ev.calculateZoom()
                        val pan = ev.calculatePan()
                        val turn = ev.calculateRotation()
                        if (zoom != 1f || pan != Offset.Zero || turn != 0f) {
                            if (!started) { started = true; selectNow(); startNow() }
                            transformNow(pan.x / areaWNow, pan.y / areaHNow, zoom, turn)
                            ev.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (ev.changes.any { it.pressed })
                }
            }
    ) {
        if (item.kind == TextKind.CAPTION) {
            // same picture as in the exported video
            val bmp = remember(item.text, item.hiStart, item.hiEnd, item.styleIndex, item.fontIndex, item.colorArgb, item.hiScale, item.sizeFrac, shortPx) {
                CaptionRenderer.render(item, item.sizeFrac * shortPx, (shortPx * 0.94f).toInt())
            }
            androidx.compose.foundation.Image(
                bmp.asImageBitmap(), null,
                modifier = Modifier
                    .size(with(density) { bmp.width.toDp() }, with(density) { bmp.height.toDp() })
                    .graphicsLayer { rotationZ = item.rotation }
                    .then(if (selected) Modifier.border(1.5.dp, Color.White) else Modifier)
            )
        } else {
            Text(
                item.text.take(shownChars), color = color,
                fontSize = with(density) { (item.sizeFrac * shortPx).toSp() },
                fontFamily = fontSpecs[item.fontIndex.coerceIn(0, fontSpecs.lastIndex)].compose,
                fontWeight = if (style.bold) FontWeight.Bold else FontWeight.Normal,
                fontStyle = if (style.italic) androidx.compose.ui.text.font.FontStyle.Italic else androidx.compose.ui.text.font.FontStyle.Normal,
                textAlign = if (item.center) androidx.compose.ui.text.style.TextAlign.Center else null,
                modifier = Modifier
                    .graphicsLayer { rotationZ = item.rotation }
                    .then(if (selected) Modifier.border(1.5.dp, Color.White) else Modifier)
                    .background(style.bg ?: Color.Transparent)
                    .padding(2.dp)
            )
        }
    }
}
