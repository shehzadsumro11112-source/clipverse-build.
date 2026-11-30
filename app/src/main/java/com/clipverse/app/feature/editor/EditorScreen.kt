@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.clipverse.app.feature.editor

import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.view.LayoutInflater
import android.view.View
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.ui.PlayerView
import com.clipverse.app.R
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.core.ui.GradientButton
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Slice 1H: the video Editor. Preview on top, timeline, tool tabs, tool panel. */
@Composable
fun EditorScreen(vm: EditorViewModel) {
    val ctx = LocalContext.current
    val p = vm.project ?: return
    val pb = remember { EditorPlayback(ctx) }
    DisposableEffect(Unit) { onDispose { pb.release() } }

    val pState = rememberUpdatedState(p)

    // keep the draft and leave
    BackHandler {
        pb.setPlaying(pState.value, false)
        Toast.makeText(ctx, "Draft saved", Toast.LENGTH_SHORT).show()
        vm.exitKeepDraft()
    }

    // pause when the app goes to the background
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_PAUSE) {
                if (pb.recording) {
                    pb.stopRecording(pState.value)?.let { vm.setVoice(it) }
                } else if (pb.playing) pb.setPlaying(pState.value, false)
            }
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }

    LaunchedEffect(p.videoPath) { pb.loadVideo(p.videoPath, p.segments.first().startMs) }
    LaunchedEffect(p.musicPath) { pb.loadMusic(p.musicPath) }
    LaunchedEffect(p.voicePath) { pb.loadVoice(p.voicePath) }
    LaunchedEffect(p.videoVolume, p.musicVolume, p.voiceVolume, p.speed, pb.recording) { pb.applyLevels(p) }

    // the playback loop
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(40)
            val cur = pState.value
            if (pb.playing) {
                val ended = pb.tick(cur)
                vm.playheadMs = pb.position
                if (ended) {
                    if (pb.recording) {
                        pb.stopRecording(cur)?.let { vm.setVoice(it) }
                        Toast.makeText(ctx, "Voice-over saved", Toast.LENGTH_SHORT).show()
                    }
                    vm.playheadMs = cur.segments.first().startMs
                }
            }
        }
    }

    fun seek(ms: Long) {
        pb.seekSource(ms)
        vm.playheadMs = ms
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .navigationBarsPadding()
    ) {
        // ---- top bar ----
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "✕",
                color = Color.White,
                fontSize = 22.sp,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable {
                        pb.setPlaying(p, false)
                        Toast.makeText(ctx, "Draft saved", Toast.LENGTH_SHORT).show()
                        vm.exitKeepDraft()
                    }
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            )
            Text(
                "Edit video",
                color = Color.White,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.Center
            )
            GradientButton(
                text = "Next",
                onClick = {
                    if (pb.recording) pb.stopRecording(p)?.let { vm.setVoice(it) }
                    pb.setPlaying(p, false)
                    vm.goDetails()
                }
            )
        }

        // ---- preview stage ----
        BoxWithConstraints(
            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            val density = LocalDensity.current
            val areaW = with(density) { maxWidth.toPx() }
            val areaH = with(density) { maxHeight.toPx() }
            val (cw, ch) = p.cropSize()
            val aspect = cw / ch
            val stageW = if (areaW / areaH > aspect) areaH * aspect else areaW
            val stageH = stageW / aspect
            val k = stageW / cw // screen pixels per pixel of the (rotated) video frame

            Box(
                modifier = Modifier
                    .size(with(density) { stageW.toDp() }, with(density) { stageH.toDp() })
                    .clipToBounds()
                    .background(Color.Black)
                    .pointerInput(Unit) {
                        detectTapGestures {
                            vm.selectedItem = null
                            pb.setPlaying(pState.value, !pb.playing)
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                AndroidView(
                    modifier = Modifier
                        .requiredSize(with(density) { (p.srcWidth * k).toDp() }, with(density) { (p.srcHeight * k).toDp() })
                        .graphicsLayer { rotationZ = p.rotation.toFloat() },
                    factory = { c ->
                        (LayoutInflater.from(c).inflate(R.layout.editor_player, null) as PlayerView).apply {
                            player = pb.main
                        }
                    },
                    update = { v ->
                        if (v.tag != p.filterId) {
                            val m = Filters.previewMatrix(p.filterId)
                            if (m == null) {
                                v.setLayerType(View.LAYER_TYPE_NONE, null)
                            } else {
                                val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(m) }
                                v.setLayerType(View.LAYER_TYPE_HARDWARE, paint)
                            }
                            v.tag = p.filterId
                        }
                    },
                    onRelease = { it.player = null }
                )

                // ---- texts and stickers (drag = move, two fingers = size) ----
                val showSel = vm.tool == Tool.TEXT || vm.tool == Tool.STICKER
                p.stickers.forEach { s ->
                    OverlayItem(
                        id = s.id, x = s.x, y = s.y, stageW = stageW, stageH = stageH,
                        selected = showSel && vm.selectedItem == s.id, vm = vm
                    ) {
                        Text(s.emoji, fontSize = with(density) { (s.size * stageH).toSp() })
                    }
                }
                p.texts.forEach { t ->
                    OverlayItem(
                        id = t.id, x = t.x, y = t.y, stageW = stageW, stageH = stageH,
                        selected = showSel && vm.selectedItem == t.id, vm = vm
                    ) {
                        Text(
                            t.text,
                            color = Color(t.color),
                            fontSize = with(density) { (t.size * stageH).toSp() },
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            style = TextStyle(
                                shadow = androidx.compose.ui.graphics.Shadow(
                                    Color(0xCC000000), Offset(0f, 2f), 6f
                                )
                            )
                        )
                    }
                }

                if (!pb.playing) {
                    Text(
                        "▶",
                        color = Color.White.copy(alpha = 0.8f),
                        fontSize = 44.sp,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
            }
        }

        // ---- play + time ----
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                if (pb.playing) "❚❚" else "▶",
                color = Color.White,
                fontSize = 18.sp,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color(0x33FFFFFF))
                    .clickable { pb.setPlaying(p, !pb.playing) }
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            )
            Text(
                "  ${fmt(p.outPosition(vm.playheadMs))} / ${fmt(p.outDurationMs)}",
                color = Color.White,
                fontSize = 13.sp
            )
            Text(
                "   " + (p.segments.size).let { if (it > 1) "$it parts" else "" },
                color = CvColors.TextSecondary,
                fontSize = 12.sp
            )
        }

        // ---- timeline ----
        Timeline(
            p = p,
            selected = vm.selectedSegment,
            playhead = vm.playheadMs,
            canTrim = vm.tool == Tool.TRIM,
            onSeek = { seek(it) },
            onSelect = { vm.selectSegmentAt(it) },
            onStart = { i, ms ->
                vm.setSegmentStart(i, ms)
                seek(ms)
            },
            onEnd = { i, ms ->
                vm.setSegmentEnd(i, ms)
                seek((ms - 300).coerceAtLeast(0L))
            },
            modifier = Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 12.dp)
        )

        // ---- tool tabs ----
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Tool.entries.forEach { t ->
                Text(
                    t.label,
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (vm.tool == t) CvColors.Pink else Color(0x33FFFFFF))
                        .clickable {
                            vm.tool = t
                            vm.selectedItem = null
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }

        // ---- tool panel ----
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(176.dp)
                .background(Color(0xFF111111))
                .verticalScroll(rememberScrollState())
                .padding(12.dp)
        ) {
            ToolPanel(vm = vm, p = p, pb = pb, onSeek = { seek(it) })
        }
    }
}

/** One text / sticker on the preview. Drag to move, pinch to resize, tap to select. */
@Composable
private fun OverlayItem(
    id: Long,
    x: Float,
    y: Float,
    stageW: Float,
    stageH: Float,
    selected: Boolean,
    vm: EditorViewModel,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .layout { m, c ->
                val pl = m.measure(c.copy(minWidth = 0, minHeight = 0))
                layout(pl.width, pl.height) {
                    pl.place(
                        (x * stageW - pl.width / 2f).roundToInt(),
                        (y * stageH - pl.height / 2f).roundToInt()
                    )
                }
            }
            .then(if (selected) Modifier.border(1.5.dp, Color.White, RoundedCornerShape(6.dp)) else Modifier)
            .pointerInput(id) { detectTapGestures { vm.selectedItem = id } }
            .pointerInput(id, stageW, stageH) {
                detectTransformGestures { _, pan, zoom, _ ->
                    if (vm.selectedItem != id) vm.selectedItem = id
                    vm.moveItem(id, pan.x / stageW, pan.y / stageH)
                    if (zoom != 1f) vm.scaleItem(id, zoom)
                }
            }
            .padding(4.dp)
    ) { content() }
}

// ---------------------------------------------------------------- timeline

@Composable
private fun Timeline(
    p: EditProject,
    selected: Int,
    playhead: Long,
    canTrim: Boolean,
    onSeek: (Long) -> Unit,
    onSelect: (Long) -> Unit,
    onStart: (Int, Long) -> Unit,
    onEnd: (Int, Long) -> Unit,
    modifier: Modifier
) {
    val pS = rememberUpdatedState(p)
    val selS = rememberUpdatedState(selected)
    val canTrimS = rememberUpdatedState(canTrim)
    val seekS = rememberUpdatedState(onSeek)
    val selectS = rememberUpdatedState(onSelect)
    val startS = rememberUpdatedState(onStart)
    val endS = rememberUpdatedState(onEnd)
    var w by remember { mutableFloatStateOf(1f) }
    val density = LocalDensity.current
    val slop = with(density) { 28.dp.toPx() }
    val pink = CvColors.Pink

    Canvas(
        modifier = modifier
            .onSizeChanged { w = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(Unit) {
                var mode = 0 // 0 = move the playhead, 1 = trim start, 2 = trim end
                var seg = 0
                detectDragGestures(
                    onDragStart = { o ->
                        val cur = pS.value
                        seg = selS.value.coerceIn(0, cur.segments.lastIndex)
                        val s = cur.segments[seg]
                        val xs = s.startMs.toFloat() / cur.durationMs * w
                        val xe = s.endMs.toFloat() / cur.durationMs * w
                        val ds = abs(o.x - xs)
                        val de = abs(o.x - xe)
                        mode = when {
                            !canTrimS.value -> 0
                            ds <= slop && ds <= de -> 1
                            de <= slop -> 2
                            else -> 0
                        }
                        if (mode == 0) {
                            val ms = (o.x / w * cur.durationMs).toLong().coerceIn(0L, cur.durationMs)
                            selectS.value(ms)
                            seekS.value(ms)
                        }
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        val cur = pS.value
                        val ms = (change.position.x / w * cur.durationMs).toLong().coerceIn(0L, cur.durationMs)
                        when (mode) {
                            1 -> startS.value(seg, ms)
                            2 -> endS.value(seg, ms)
                            else -> seekS.value(ms)
                        }
                    }
                )
            }
            .pointerInput(Unit) {
                detectTapGestures { o ->
                    val cur = pS.value
                    val ms = (o.x / w * cur.durationMs).toLong().coerceIn(0L, cur.durationMs)
                    selectS.value(ms)
                    seekS.value(ms)
                }
            }
    ) {
        val top = 10.dp.toPx()
        val bottom = size.height - 10.dp.toPx()
        val h = bottom - top
        drawRoundRect(
            color = Color(0xFF2A2A2A),
            topLeft = Offset(0f, top),
            size = Size(size.width, h),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(8.dp.toPx())
        )
        p.segments.forEachIndexed { i, s ->
            val x1 = s.startMs.toFloat() / p.durationMs * size.width
            val x2 = s.endMs.toFloat() / p.durationMs * size.width
            drawRect(
                color = if (i == selected) pink else pink.copy(alpha = 0.55f),
                topLeft = Offset(x1, top),
                size = Size((x2 - x1).coerceAtLeast(2f), h)
            )
            // thin line where two parts touch
            drawRect(Color.Black, Offset(x1 - 0.75f, top), Size(1.5f, h))
        }
        p.segments.getOrNull(selected)?.let { s ->
            val x1 = s.startMs.toFloat() / p.durationMs * size.width
            val x2 = s.endMs.toFloat() / p.durationMs * size.width
            val hw = 7.dp.toPx()
            drawRect(Color.White, Offset(x1 - hw / 2, top - 4.dp.toPx()), Size(hw, h + 8.dp.toPx()))
            drawRect(Color.White, Offset(x2 - hw / 2, top - 4.dp.toPx()), Size(hw, h + 8.dp.toPx()))
        }
        val px = (playhead.toFloat() / p.durationMs * size.width).coerceIn(0f, size.width)
        drawRect(Color.White, Offset(px - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height))
    }
}

internal fun fmt(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val tenth = ((ms % 1000) / 100).coerceAtLeast(0)
    return String.format(Locale.US, "%d:%02d.%d", s / 60, s % 60, tenth)
}
