package com.clipverse.app.feature.proeditor

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Locale

private val Panel = Color(0xFF1B1B27)
private val Accent = Color(0xFF7C5CFF)
private const val STRIP_FRAMES = 14

/** Timeline time -> (clip, position inside its source file). Same maths as PreviewController.seekToGlobal. */
private fun sourcePosition(clips: List<Clip>, timelineMs: Long): Pair<Clip, Long>? {
    var acc = 0L
    for ((i, c) in clips.withIndex()) {
        if (timelineMs < acc + c.timelineMs || i == clips.lastIndex) {
            val within = ((timelineMs - acc).coerceAtLeast(0L) * c.speed).toLong().coerceIn(0L, (c.endMs - c.startMs).coerceAtLeast(0L))
            return c to (c.startMs + within)
        }
        acc += c.timelineMs
    }
    return null
}

private fun coverTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return String.format(Locale.US, "%d:%02d.%d", s / 60, s % 60, (ms % 1000) / 100)
}

/**
 * "Choose cover": a big frame, a strip of frames and a slider. While it is open the preview player is moved to the
 * same time (onSeek). "Set cover" saves the time; "Cancel" keeps the old cover.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CoverSheet(
    clips: List<Clip>, totalMs: Long, initialMs: Long,
    onSeek: (Long) -> Unit, onSet: (Long) -> Unit, onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val maxMs = totalMs.coerceAtLeast(1L)
    var t by remember { mutableFloatStateOf(initialMs.coerceIn(0L, maxMs).toFloat()) }

    // one retriever per source file for the big frame; a mutex keeps two decodes from using it at once
    val retrievers = remember { HashMap<String, MediaMetadataRetriever>() }
    val gate = remember { Mutex() }
    DisposableEffect(Unit) {
        onDispose { synchronized(retrievers) { retrievers.values.forEach { try { it.release() } catch (_: Exception) {} }; retrievers.clear() } }
    }

    val bucket = (t / 100f).toInt()      // a new frame every 0.1 s of sliding
    val big by produceState<Bitmap?>(null, bucket) {
        delay(60)                        // while the finger is still moving, the older request is cancelled
        val pos = sourcePosition(clips, bucket * 100L) ?: return@produceState
        val (clip, srcMs) = pos
        value = withContext(Dispatchers.IO) {
            gate.withLock {
                try {
                    val r = synchronized(retrievers) {
                        retrievers.getOrPut(clip.uri.toString()) { MediaMetadataRetriever().apply { setDataSource(ctx.applicationContext, clip.uri) } }
                    }
                    val bmp = r.getFrameAtTime(srcMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST) ?: return@withLock null
                    val scale = 720f / maxOf(bmp.width, bmp.height)
                    if (scale < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt().coerceAtLeast(1), (bmp.height * scale).toInt().coerceAtLeast(1), true) else bmp
                } catch (e: Exception) { null }
            }
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Panel, contentColor = Color.White) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Choose cover", fontSize = 20.sp, fontWeight = FontWeight.Bold)

            // big frame
            Box(
                Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(16.dp)).background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                big?.let { Image(it.asImageBitmap(), "Cover frame", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().height(220.dp)) }
                Text(
                    "Cover  ${coverTime(t.toLong())}", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.TopStart).padding(10.dp).clip(RoundedCornerShape(50)).background(Accent).padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }

            // thumbnail strip
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(List(STRIP_FRAMES) { it }) { _, i ->
                    val at = if (STRIP_FRAMES <= 1) 0L else (maxMs * i) / (STRIP_FRAMES - 1)
                    val near = kotlin.math.abs(t - at) <= maxMs / (STRIP_FRAMES * 2f)
                    val thumb by produceState<Bitmap?>(null, at) {
                        val p = sourcePosition(clips, at) ?: return@produceState
                        value = ThumbnailStore.peek(p.first.uri, p.second) ?: ThumbnailStore.frame(ctx, p.first.uri, p.second)
                    }
                    Box(
                        Modifier.width(52.dp).height(78.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF26263A))
                            .then(if (near) Modifier.border(2.dp, Accent, RoundedCornerShape(8.dp)) else Modifier)
                            .clickable { t = at.toFloat(); onSeek(at) }
                    ) {
                        thumb?.let { Image(it.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize()) }
                    }
                }
            }

            Slider(
                value = t, onValueChange = { t = it; onSeek(it.toLong()) }, valueRange = 0f..maxMs.toFloat(),
                colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent)
            )

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onDismiss, modifier = Modifier.weight(1f).height(48.dp)) { Text("Cancel", color = Color.White) }
                Spacer(Modifier.width(0.dp))
                Button(
                    onClick = { onSet(t.toLong().coerceIn(0L, totalMs)) },
                    modifier = Modifier.weight(1f).height(48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.White)
                ) { Text("Set cover", fontWeight = FontWeight.Bold) }
            }
        }
    }
}
