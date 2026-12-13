package com.clipverse.app.feature.proeditor

import android.graphics.BitmapFactory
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
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * CapCut-style "Animations" panel for the selected video clip:
 *   top    : search, In | Out | Combo, tick
 *   tabs   : Trending, Basic, Light, Glitch, Mask, 3D, Vibration
 *   grid   : None + a picture of every animation (assets/anim/thumbs), name below, the chosen one framed
 *   bottom : how long the animation lasts (0.2 s .. up to 3 s, never longer than the clip allows)
 * Landscape: a panel on the right (the preview stays big). Portrait: a bottom sheet.
 * Picking / sliding changes the project at once; the editor then plays that part of the clip in the preview.
 */

private val ACyan = Color(0xFF00C8E0)
private val ASheetBg = Color(0xFF242424)
private val AMuted = Color(0xFF9A9AA6)

/** Small pictures shipped in assets (animations and transitions), decoded once. */
object AssetThumbs {
    private val cache = HashMap<String, ImageBitmap?>()
    fun cached(path: String): ImageBitmap? = synchronized(cache) { cache[path] }
    fun load(ctx: android.content.Context, path: String): ImageBitmap? {
        synchronized(cache) { if (cache.containsKey(path)) return cache[path] }
        val b = runCatching { ctx.assets.open(path).use { BitmapFactory.decodeStream(it) }?.asImageBitmap() }.getOrNull()
        synchronized(cache) { cache[path] = b }
        return b
    }
}

/** An asset picture filling its box (loads in the background). */
@Composable
fun AssetThumb(path: String, contentDescription: String?, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val bmp by produceState(AssetThumbs.cached(path), path) { if (value == null) value = withContext(Dispatchers.IO) { AssetThumbs.load(ctx, path) } }
    bmp?.let { Image(it, contentDescription, contentScale = ContentScale.Crop, modifier = modifier) }
}

@Composable
fun AnimationSheet(
    clip: Clip,
    onPick: (slot: Int, anim: String?) -> Unit,
    onDuration: (slot: Int, ms: Long) -> Unit,
    onDismiss: () -> Unit
) {
    val conf = LocalConfiguration.current
    val land = conf.screenWidthDp > conf.screenHeightDp
    if (land) {
        androidx.compose.ui.window.Popup(
            alignment = Alignment.TopEnd,
            onDismissRequest = onDismiss,
            properties = androidx.compose.ui.window.PopupProperties(focusable = true, dismissOnClickOutside = false)
        ) {
            Box(Modifier.width((conf.screenWidthDp * 0.46f).dp).height(conf.screenHeightDp.dp).background(ASheetBg)) {
                androidx.activity.compose.BackHandler(onBack = onDismiss)
                AnimationPanel(clip, onPick, onDuration, onDismiss, Modifier.fillMaxSize().padding(top = 8.dp))
            }
        }
    } else {
        AnimationBottomSheet(clip, onPick, onDuration, onDismiss)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AnimationBottomSheet(clip: Clip, onPick: (Int, String?) -> Unit, onDuration: (Int, Long) -> Unit, onDismiss: () -> Unit) {
    val h = (LocalConfiguration.current.screenHeightDp * 0.55f).dp
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = ASheetBg, contentColor = Color.White, scrimColor = Color.Transparent
    ) {
        AnimationPanel(clip, onPick, onDuration, onDismiss, Modifier.fillMaxWidth().height(h).navigationBarsPadding())
    }
}

@Composable
private fun AnimationPanel(clip: Clip, onPick: (Int, String?) -> Unit, onDuration: (Int, Long) -> Unit, onDismiss: () -> Unit, modifier: Modifier) {
    val inId = ClipAnims.valid(clip.animIn)
    val outId = ClipAnims.valid(clip.animOut)
    // open on the tab that already has an animation (Combo when In and Out are the same)
    var slot by remember(clip.id) { mutableIntStateOf(if (inId != null && inId == outId) 2 else if (inId == null && outId != null) 1 else 0) }
    var cat by remember { mutableIntStateOf(0) }
    var searchOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }

    val chosen: String? = when (slot) { 0 -> inId; 1 -> outId; else -> if (inId != null && inId == outId) inId else null }
    val curMs = when (slot) { 1 -> clip.animOutMs; else -> clip.animInMs }.let { if (it > 0) it else ClipAnims.DEFAULT_MS }
    // never longer than the clip (Combo: half of it, because it plays at both ends)
    val maxMs = (if (slot == 2) clip.timelineMs / 2 else clip.timelineMs).coerceIn(ClipAnims.MIN_MS + 100L, ClipAnims.MAX_MS)
    var dur by remember(clip.id, slot) { mutableFloatStateOf(curMs.coerceIn(ClipAnims.MIN_MS, maxMs) / 1000f) }

    val shown: List<String> = if (searchOpen && query.isNotBlank()) {
        ClipAnims.all.filter { ClipAnims.nameOf(it).contains(query.trim(), ignoreCase = true) }
    } else ClipAnims.categories[cat].second

    Column(modifier) {
        // ---- search, In | Out | Combo, tick
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Search, "Search", tint = if (searchOpen) ACyan else Color.White,
                modifier = Modifier.size(22.dp).clickable { searchOpen = !searchOpen; if (!searchOpen) query = "" })
            Spacer(Modifier.width(18.dp))
            listOf("In", "Out", "Combo").forEachIndexed { i, label ->
                Column(Modifier.padding(end = 18.dp).clickable { slot = i }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(label, color = if (slot == i) Color.White else AMuted, fontSize = 15.sp, fontWeight = if (slot == i) FontWeight.Bold else FontWeight.Normal)
                    Box(Modifier.padding(top = 3.dp).width(18.dp).height(2.dp).background(if (slot == i) Color.White else Color.Transparent))
                }
            }
            Spacer(Modifier.weight(1f))
            Icon(Icons.Filled.Check, "Done", tint = Color.White, modifier = Modifier.size(26.dp).clickable(onClick = onDismiss))
        }
        if (searchOpen) {
            TextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                placeholder = { Text("Search animations", color = AMuted) },
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color(0xFF333333), unfocusedContainerColor = Color(0xFF333333),
                    focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
            )
        } else {
            // ---- categories
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                ClipAnims.categories.forEachIndexed { i, (name, _) ->
                    Text(name, color = if (cat == i) Color.White else AMuted, fontSize = 14.sp,
                        fontWeight = if (cat == i) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.clickable { cat = i })
                }
            }
        }

        // ---- grid: None + animations
        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) {
            item(key = "none") { AnimTile(null, chosen == null) { onPick(slot, null) } }
            items(shown, key = { it }) { id -> AnimTile(id, chosen == id) { onPick(slot, id) } }
        }

        // ---- duration
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("%.1fs".format(ClipAnims.MIN_MS / 1000f), color = AMuted, fontSize = 12.sp)
            Slider(
                value = dur,
                onValueChange = { dur = it; onDuration(slot, (it * 1000f).toLong()) },
                valueRange = ClipAnims.MIN_MS / 1000f..maxMs / 1000f,
                enabled = chosen != null,
                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = ACyan, inactiveTrackColor = Color(0xFF4A4A4A)),
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
            )
            Text("%.1fs".format(dur), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun AnimTile(id: String?, selected: Boolean, onClick: () -> Unit) {
    Column(Modifier.clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(0.82f).clip(RoundedCornerShape(10.dp)).background(Color(0xFF333333))
                .then(if (selected) Modifier.border(2.dp, ACyan, RoundedCornerShape(10.dp)) else Modifier),
            contentAlignment = Alignment.Center
        ) {
            if (id == null) {
                Icon(Icons.Filled.Block, "None", tint = Color.White, modifier = Modifier.size(26.dp))
            } else {
                AssetThumb("anim/thumbs/$id.webp", ClipAnims.nameOf(id), Modifier.fillMaxSize())
            }
        }
        Text(
            if (id == null) "None" else ClipAnims.nameOf(id),
            color = if (selected) Color.White else AMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp).fillMaxWidth()
        )
    }
}
