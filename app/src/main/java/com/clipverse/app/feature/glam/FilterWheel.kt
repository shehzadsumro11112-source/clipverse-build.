package com.clipverse.app.feature.glam

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipverse.app.core.theme.CvColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The small pictures of the filters: the user's own camera picture (or photo) in the colours of each filter. Until there is one,
 * they show one of our flowers. Drawn off the main thread.
 */
class FilterThumbs {
    private val map = mutableStateMapOf<String, ImageBitmap>()
    private val one = Mutex()
    operator fun get(id: String): ImageBitmap? = map[id]
    val empty: Boolean get() = map.isEmpty()

    /** [from] = any picture; [middle] = what should be in the middle (0..1 of its height), faces are in the upper half; [face] = only a face, see [GlamEngine.Peek] */
    suspend fun update(ctx: Context, from: Bitmap?, middle: Float = .42f, face: FloatArray? = null) {
        one.withLock {
            withContext(Dispatchers.Default) {
                val base = cut(from ?: FilterArt.bitmap(ctx, "fl_rosepink"), middle, from == null, face != null)
                val px = IntArray(SIDE * SIDE); base.getPixels(px, 0, SIDE, 0, 0, SIDE, SIDE)
                for (f in Filters.all) { val b = draw(ctx, f, px, face).asImageBitmap(); withContext(Dispatchers.Main.immediate) { map[f.id] = b } }
            }
        }
    }

    companion object {
        const val SIDE = 132

        internal fun cut(b: Bitmap, middle: Float, art: Boolean, face: Boolean = false): Bitmap {
            val o = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888); val c = Canvas(o); val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
            if (art) { c.drawColor(0xFFD9B8A8.toInt()); c.drawBitmap(b, null, RectF(SIDE * .06f, SIDE * .06f, SIDE * .94f, SIDE * .94f), p); return o }
            val s = if (face) minOf(b.width, b.height) else (minOf(b.width, b.height) * .82f).toInt(); val x = (b.width - s) / 2; val y = (b.height * middle - s / 2f).toInt().coerceIn(0, b.height - s)
            // in two steps, so the small picture is smooth
            val half = Bitmap.createBitmap(SIDE * 2, SIDE * 2, Bitmap.Config.ARGB_8888); Canvas(half).drawBitmap(b, Rect(x, y, x + s, y + s), Rect(0, 0, SIDE * 2, SIDE * 2), p)
            c.drawBitmap(half, null, Rect(0, 0, SIDE, SIDE), p); half.recycle(); return o
        }

        internal fun draw(ctx: Context, f: LookFilter, px: IntArray, face: FloatArray? = null): Bitmap {
            val o = IntArray(px.size) { f.tint(px[it]) }; val b = Bitmap.createBitmap(o, SIDE, SIDE, Bitmap.Config.ARGB_8888).copy(Bitmap.Config.ARGB_8888, true)
            val id = f.flower ?: f.glasses
            if (id != null) {
                val s = art(ctx, id); val g = f.glasses != null; val w = SIDE * (if (face != null) face[2] * (if (g) 1.07f else .66f) else if (g) .90f else .66f); val h = w * s.height / s.width
                // on a face they are worn: the glasses on the eyes, the flower at the ear
                val x = if (face != null) SIDE * (if (g) face[0] else face[0] - face[2] * .57f) - w / 2 else if (g) (SIDE - w) / 2 else SIDE * .04f
                val y = if (face != null) SIDE * (face[1] + face[2] * (if (g) .025f else -.11f)) - h / 2 else if (g) (SIDE - h) * .46f else SIDE * .30f
                Canvas(b).drawBitmap(s, null, RectF(x, y, x + w, y + h), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            }
            return b
        }

        private val small = HashMap<String, Bitmap>()
        @Synchronized private fun art(ctx: Context, id: String): Bitmap = small.getOrPut(id) { val b = FilterArt.bitmap(ctx, id); Bitmap.createScaledBitmap(b, 176, 176 * b.height / b.width, true).also { if (it !== b) b.recycle() } }
    }
}

/** Beauty, Mood, Film, ...: a tap brings the wheel to the first filter of that group. */
@Composable
fun FilterGroups(chosen: String, onChoose: (String) -> Unit, modifier: Modifier = Modifier) {
    val group = Filters.of(chosen).group
    Row(modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Filters.groups.forEach { g ->
            val on = g == group
            Text(g, color = if (on) Color.White else Color(0xE6FFFFFF), fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1, style = shade,
                modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(if (on) Color(0x66000000) else Color.Transparent).clickable { onChoose(Filters.all.first { it.group == g }.id) }.semantics { selected = on }.padding(horizontal = 11.dp, vertical = 6.dp))
        }
    }
}

/**
 * The filters as a row of round pictures around the record button. The one in the ring is on: swipe to change, tap another one to choose it,
 * tap the ring to record ([onShutter]).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FilterWheel(chosen: String, onChoose: (String) -> Unit, thumbs: FilterThumbs, shutter: String, onShutter: () -> Unit, modifier: Modifier = Modifier, state: LazyListState = rememberLazyListState(Filters.all.indexOfFirst { it.id == chosen }.coerceAtLeast(0))) {
    val now by rememberUpdatedState(chosen); val choose by rememberUpdatedState(onChoose)
    BoxWithConstraints(modifier.fillMaxWidth().height(RING), contentAlignment = Alignment.Center) {
        val side = (maxWidth - ITEM) / 2
        /** the picture that stands in the ring now */
        val middle by remember { derivedStateOf {
            val i = state.layoutInfo; val c = (i.viewportStartOffset + i.viewportEndOffset) / 2
            i.visibleItemsInfo.minByOrNull { kotlin.math.abs(it.offset + it.size / 2 - c) }?.index ?: -1
        } }
        // the filter follows the finger, but only when a picture stays in the ring for a moment
        var byCode by remember { mutableStateOf(false) }
        LaunchedEffect(state) {
            snapshotFlow { middle to state.isScrollInProgress }.distinctUntilChanged().collectLatest { (i, moving) ->
                if (i < 0 || byCode) return@collectLatest
                if (moving) delay(110); Filters.all.getOrNull(i)?.let { if (it.id != now) choose(it.id) }
            }
        }
        // chosen somewhere else (a tap, a group, a swipe over the picture)
        LaunchedEffect(chosen) {
            val i = Filters.all.indexOfFirst { it.id == chosen }
            if (i >= 0 && middle >= 0 && i != middle && !state.isScrollInProgress) {
                byCode = true
                try { if (kotlin.math.abs(i - middle) > 7) state.scrollToItem((i + if (i > middle) -4 else 4).coerceIn(0, Filters.all.lastIndex)); state.animateScrollToItem(i) } finally { byCode = false }
            }
        }
        LazyRow(state = state, contentPadding = PaddingValues(horizontal = side), horizontalArrangement = Arrangement.spacedBy(GAP), verticalAlignment = Alignment.CenterVertically,
            flingBehavior = rememberSnapFlingBehavior(state, SnapPosition.Center), modifier = Modifier.fillMaxSize()) {
            itemsIndexed(Filters.all, key = { _, f -> f.id }) { i, f ->
                val on = i == middle
                Box(Modifier.size(ITEM).clip(CircleShape).background(Color(0x55000000))
                    .clickable(remember { MutableInteractionSource() }, null) { if (on && f.id == now) onShutter() else choose(f.id) }
                    .semantics { contentDescription = if (on) shutter else "Filter " + f.name; selected = on }, contentAlignment = Alignment.Center) {
                    if (f.none) { if (on) Box(Modifier.fillMaxSize().padding(3.dp).clip(CircleShape).background(Color(0xFFFF2D55))) else Icon(Icons.Filled.Block, null, tint = Color.White, modifier = Modifier.size(28.dp)) }
                    else thumbs[f.id]?.let { Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().padding(if (on) 0.dp else 4.dp).clip(CircleShape)) }
                }
            }
        }
        Box(Modifier.size(RING).border(5.dp, Color.White, CircleShape))
    }
}

private val ITEM = 64.dp
private val GAP = 10.dp
private val RING = 82.dp

/** The name of the filter, large over the picture for a moment after a change. */
@Composable
fun FilterName(id: String, modifier: Modifier = Modifier) {
    var shown by remember { mutableStateOf(false) }; var first by remember { mutableStateOf(true) }
    LaunchedEffect(id) { if (first) { first = false; if (id == "none") return@LaunchedEffect }; shown = true; delay(1100); shown = false }
    AnimatedVisibility(shown, modifier, enter = fadeIn(), exit = fadeOut()) {
        val f = Filters.of(id)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(f.name, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center, style = shade)
            if (f.group.isNotEmpty()) Text(f.group, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, style = shade)
        }
    }
}
/** white words that can also be read on a bright picture */
internal val shade = androidx.compose.ui.text.TextStyle(shadow = androidx.compose.ui.graphics.Shadow(Color(0xAA000000), blurRadius = 12f))

/** The filters as a list with names (for photos). */
@Composable
fun FilterStrip(chosen: String, onChoose: (String) -> Unit, thumbs: FilterThumbs, modifier: Modifier = Modifier) {
    val state = rememberLazyListState((Filters.all.indexOfFirst { it.id == chosen } - 1).coerceAtLeast(0))
    LaunchedEffect(chosen) {
        val i = Filters.all.indexOfFirst { it.id == chosen }; val seen = state.layoutInfo.visibleItemsInfo
        if (i >= 0 && seen.isNotEmpty() && (i <= seen.first().index || i >= seen.last().index)) state.animateScrollToItem((i - 1).coerceAtLeast(0))
    }
    LazyRow(modifier, state = state, contentPadding = PaddingValues(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        itemsIndexed(Filters.all, key = { _, f -> f.id }) { _, f ->
            val on = f.id == chosen
            Column(Modifier.clickable(remember { MutableInteractionSource() }, null) { onChoose(f.id) }.semantics { contentDescription = "Filter " + f.name; selected = on }, horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(68.dp).clip(RoundedCornerShape(18.dp)).background(Color(0xFF2B1C33)).border(if (on) 3.dp else 0.dp, if (on) CvColors.Pink else Color.Transparent, RoundedCornerShape(18.dp)), contentAlignment = Alignment.Center) {
                    thumbs[f.id]?.let { Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().padding(if (on) 3.dp else 0.dp).clip(RoundedCornerShape(if (on) 15.dp else 18.dp))) }
                }
                Text(f.name, color = if (on) Color.White else Color(0xCCFFFFFF), fontSize = 11.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp).size(68.dp, 16.dp))
            }
        }
    }
}
