package com.clipverse.app.feature.proeditor

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.min

/**
 * Version 32.1: the Filters panel, laid out like CapCut's. It is NOT a modal sheet: it takes the place of the timeline + toolbar,
 * so the preview stays on screen above it and the play / undo row keeps working. Tabs (Filters | Adjust | tick), a search button and
 * category names, a 5-column grid of tiles (the first one = no filter), a white frame on the chosen tile, and a strength slider.
 * Every tile shows a real frame of the user's video with that look on it. A tap / slider move shows in the preview at once (LiveGrade).
 */
private val PanelBg = Color(0xFF14141C)
private val ChipBg = Color(0xFF26262E)
private val FpCyan = Color(0xFF19D3E6)
private val FpDim = Color(0xFF8A8A94)

/** The 9 classic filters have no CPU twin of their Media3 effects, so their tiles use these look values (same numbers as filterDefs at full strength). */
private class ClassicLook(val rs: Float, val gs: Float, val bs: Float, val bright: Float, val contrast: Float, val sat: Float)

private val classicLooks = mapOf(
    "Vintage" to ClassicLook(1.12f, 1f, 0.75f, 0f, -0.1f, -20f),
    "Cinematic" to ClassicLook(0.94f, 1f, 1.08f, 0f, 0.25f, 0f),
    "Bright" to ClassicLook(1f, 1f, 1f, 0.2f, 0f, 15f),
    "Dark Mood" to ClassicLook(1f, 1f, 1f, -0.2f, 0.25f, -15f),
    "Desi Vibes" to ClassicLook(1.1f, 1.03f, 0.9f, 0f, 0.1f, 45f),
    "Black & White" to ClassicLook(1f, 1f, 1f, 0f, 0f, -100f),
    "Warm" to ClassicLook(1.2f, 1f, 0.8f, 0f, 0f, 0f),
    "Cool" to ClassicLook(0.8f, 1f, 1.2f, 0f, 0f, 0f),
    "Beauty" to ClassicLook(1f, 1f, 1f, 0.08f, -0.12f, 10f)
)

private fun classicThumb(src: Bitmap, c: ClassicLook, size: Int): Bitmap {
    val side = min(src.width, src.height)
    val sq = Bitmap.createBitmap(src, (src.width - side) / 2, (src.height - side) / 2, side, side)
    val small = Bitmap.createScaledBitmap(sq, size, size, true)
    val px = IntArray(size * size)
    small.getPixels(px, 0, size, 0, 0, size, size)
    val sa = 1f + c.sat / 100f
    for (i in px.indices) {
        val p = px[i]
        var r = android.graphics.Color.red(p) / 255f * c.rs + c.bright
        var g = android.graphics.Color.green(p) / 255f * c.gs + c.bright
        var b = android.graphics.Color.blue(p) / 255f * c.bs + c.bright
        r = (r - .5f) * (1f + c.contrast) + .5f
        g = (g - .5f) * (1f + c.contrast) + .5f
        b = (b - .5f) * (1f + c.contrast) + .5f
        val l = .2126f * r + .7152f * g + .0722f * b
        r = (l + (r - l) * sa).coerceIn(0f, 1f)
        g = (l + (g - l) * sa).coerceIn(0f, 1f)
        b = (l + (b - l) * sa).coerceIn(0f, 1f)
        px[i] = android.graphics.Color.rgb((r * 255f + .5f).toInt(), (g * 255f + .5f).toInt(), (b * 255f + .5f).toInt())
    }
    small.setPixels(px, 0, size, 0, 0, size, size)
    return small
}

private val thumbCache = android.util.LruCache<String, ImageBitmap>(160)

/** The tile picture, made off the main thread and remembered, so opening the panel again is instant. */
@Composable
private fun rememberThumb(frame: Bitmap?, frameKey: String, index: Int, def: FilterDef): ImageBitmap? {
    val key = "$frameKey#$index"
    val bmp by produceState<ImageBitmap?>(thumbCache.get(key), frame, key) {
        if (frame == null || value != null) return@produceState
        value = withContext(Dispatchers.Default) {
            runCatching {
                val raw = if (def.look != null) renderFilterThumb(frame, def.look, 120)
                else classicLooks[def.name]?.let { classicThumb(frame, it, 120) }
                raw?.asImageBitmap()
            }.getOrNull()
        }?.also { thumbCache.put(key, it) }
    }
    return bmp
}

@Composable
fun FilterPanel(state: EditorState, actions: EditorActions, startOnAdjust: Boolean, onDone: () -> Unit) {
    val ctx = LocalContext.current
    var adjustTab by remember { mutableStateOf(startOnAdjust) }
    var cat by remember { mutableStateOf("Featured") }
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }

    // a real frame of the user's video: every tile shows what its filter does to THIS video
    val first = state.clips.firstOrNull()
    val frame by produceState<Bitmap?>(null, first?.uri) {
        value = first?.let { ThumbnailStore.frame(ctx, it.uri, it.startMs) }
    }
    val frameKey = "${first?.uri}@${first?.startMs}"
    // Version 33: the filter belongs to ONE clip (the one under the playhead); the panel shows that clip's filter and strength
    val cur = state.clips.firstOrNull { it.id == state.selectedClipId } ?: state.clips.firstOrNull()
    val curIdx = cur?.let { effFilterIndex(state, it) } ?: 0
    val curAmt = cur?.let { effFilterAmount(state, it) } ?: 1f

    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)).background(PanelBg).navigationBarsPadding()
    ) {
        // header: tabs + tick
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(52.dp), verticalAlignment = Alignment.CenterVertically) {
            PanelTab("Filters", !adjustTab) { adjustTab = false }
            Spacer(Modifier.width(26.dp))
            PanelTab("Adjust", adjustTab) { adjustTab = true }
            Spacer(Modifier.weight(1f))
            Icon(Icons.Filled.Check, contentDescription = "Done", tint = Color.White, modifier = Modifier.size(30.dp).clickable(onClick = onDone))
        }
        if (adjustTab) {
            Column(
                Modifier.fillMaxWidth().height(240.dp).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) { AdjustOptions(state, actions) }
        } else {
            // search button + category names (or the search box)
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier.size(38.dp).clip(CircleShape).background(ChipBg).clickable { searching = !searching; if (!searching) query = "" },
                    contentAlignment = Alignment.Center
                ) { Icon(if (searching) Icons.Filled.Close else Icons.Filled.Search, contentDescription = "Search", tint = Color.White, modifier = Modifier.size(20.dp)) }
                if (searching) {
                    BasicTextField(
                        value = query, onValueChange = { query = it }, singleLine = true,
                        textStyle = TextStyle(color = Color.White, fontSize = 15.sp), cursorBrush = SolidColor(FpCyan),
                        modifier = Modifier.weight(1f).clip(RoundedCornerShape(19.dp)).background(ChipBg).padding(horizontal = 14.dp, vertical = 10.dp),
                        decorationBox = { inner ->
                            Box { if (query.isEmpty()) Text("Search filters", color = FpDim, fontSize = 15.sp); inner() }
                        }
                    )
                } else {
                    Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                        filterCategories.forEach { c ->
                            Text(
                                c, color = if (cat == c) Color.White else FpDim, fontSize = 15.sp,
                                fontWeight = if (cat == c) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier.clickable { cat = c }.padding(vertical = 6.dp)
                            )
                        }
                    }
                }
            }
            val q = query.trim()
            val shown = if (q.isEmpty() && cat == "Featured") {
                featuredFilterNames.mapNotNull { n -> filterDefs.withIndex().firstOrNull { it.index != 0 && it.value.name == n } }
            } else filterDefs.withIndex().filter { (i, f) ->
                i != 0 && (if (q.isNotEmpty()) f.name.contains(q, ignoreCase = true) else (cat == "All" || f.cat == cat))
            }
            LazyVerticalGrid(
                columns = GridCells.Fixed(5),
                modifier = Modifier.fillMaxWidth().height(186.dp).padding(top = 10.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item(key = "none") { NoFilterTile(curIdx == 0) { actions.setFilter(0) } }
                items(shown, key = { it.index }) { iv ->
                    FilterTile(iv.value, iv.index, curIdx == iv.index, frame, frameKey) { actions.setFilter(iv.index) }
                }
            }
            // strength slider (a fixed height, so the panel does not jump when a filter is picked)
            Row(Modifier.fillMaxWidth().height(46.dp).padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                if (curIdx != 0) {
                    Slider(
                        value = curAmt, onValueChange = actions::setFilterIntensity,
                        modifier = Modifier.weight(1f),
                        colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = FpCyan, inactiveTrackColor = Color(0x44FFFFFF))
                    )
                    Text("${(curAmt * 100).toInt()}", color = Color.White, fontSize = 13.sp, modifier = Modifier.width(36.dp), textAlign = TextAlign.End)
                } else {
                    Text("Pick a filter", color = FpDim, fontSize = 13.sp)
                }
            }
            Row(Modifier.padding(horizontal = 16.dp).padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(
                    if (state.lutPath == null) "Import LUT (.cube)" else "LUT on - replace", color = FpCyan, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable { actions.importLut() }.padding(vertical = 6.dp)
                )
                if (state.lutPath != null) Text("Remove LUT", color = FpDim, fontSize = 13.sp, modifier = Modifier.clickable { actions.removeLut() }.padding(vertical = 6.dp))
            }
        }
    }
}

@Composable
private fun PanelTab(label: String, on: Boolean, onClick: () -> Unit) {
    Column(Modifier.clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, color = if (on) Color.White else FpDim, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 6.dp))
        Box(Modifier.width(26.dp).height(3.dp).background(if (on) FpCyan else Color.Transparent))
    }
}

@Composable
private fun NoFilterTile(selected: Boolean, onTap: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        Modifier.aspectRatio(0.8f).clip(shape).background(ChipBg).clickable(onClick = onTap)
            .then(if (selected) Modifier.border(2.dp, Color.White, shape) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.size(28.dp)) {
            val s = size.minDimension
            drawCircle(Color(0xFFB0B0BA), radius = s / 2f - 2f, style = Stroke(width = 3f))
            drawLine(Color(0xFFB0B0BA), Offset(s * 0.22f, s * 0.78f), Offset(s * 0.78f, s * 0.22f), strokeWidth = 3f)
        }
    }
}

@Composable
private fun FilterTile(def: FilterDef, index: Int, selected: Boolean, frame: Bitmap?, frameKey: String, onTap: () -> Unit) {
    val thumb = rememberThumb(frame, frameKey, index, def)
    val shape = RoundedCornerShape(10.dp)
    Box(
        Modifier.aspectRatio(0.8f).clip(shape).background(def.swatch).clickable(onClick = onTap)
            .then(if (selected) Modifier.border(2.dp, Color.White, shape) else Modifier)
    ) {
        if (thumb != null) Image(bitmap = thumb, contentDescription = def.name, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
        Text(
            def.name, color = Color.White, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(def.swatch.copy(alpha = 0.78f)).padding(horizontal = 2.dp, vertical = 3.dp)
        )
    }
}
