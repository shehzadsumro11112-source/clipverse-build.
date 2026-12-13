package com.clipverse.app.feature.proeditor

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.CallSplit
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Texture
import androidx.compose.material.icons.filled.Whatshot
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOutMap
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/*
 * Version 19: CapCut-style transitions.
 *  - CutMarker       : white vertical pill with "||" on every cut between two main clips (small icon when a transition is set)
 *  - TransitionSheet : bottom sheet: tabs, Apply to all, grid of 16 transitions, View matching assets, duration slider 0.1s - 1.2s
 * The effect itself (TransitionEffect) lives in GlEffects.kt and is used by the preview and the export.
 */

private val Cyan = Color(0xFF00C8E0)
private val SheetBg = Color(0xFF242424)
private val Muted = Color(0xFF9A9AA6)

/** Small icon of each transition (index = transitionNames). */
val transitionIcons: List<ImageVector> = listOf(
    Icons.Filled.Block, Icons.Filled.Compress, Icons.Filled.ZoomIn, Icons.Filled.Dashboard,
    Icons.Filled.Flip, Icons.Filled.DarkMode, Icons.Filled.Layers, Icons.Filled.LightMode,
    Icons.Filled.Whatshot, Icons.Filled.CenterFocusStrong, Icons.Filled.CallSplit, Icons.Filled.ZoomOutMap,
    Icons.Filled.Texture, Icons.Filled.FlashOn, Icons.Filled.AutoAwesome, Icons.Filled.GridView
)

/** Clip effects (index = fxNames) that go well with each transition: "View matching assets". */
private val matchingFx: Map<Int, List<Int>> = mapOf(
    1 to listOf(5, 1), 2 to listOf(10, 3), 3 to listOf(1, 9), 4 to listOf(9, 4), 5 to listOf(4, 8),
    6 to listOf(3, 8), 7 to listOf(6, 3), 8 to listOf(2, 9), 9 to listOf(10, 3), 10 to listOf(10, 5),
    11 to listOf(10, 6), 12 to listOf(1, 7), 13 to listOf(6, 10), 14 to listOf(6, 9), 15 to listOf(7, 1)
)

/** Width of the tappable area on a cut (the white pill itself is thinner). */
val CutHitWidth = 32.dp

/** White, thin, tall pill on a cut. "||" when there is no transition, the transition's icon when there is one. */
@Composable
fun CutMarker(transition: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier.width(CutHitWidth).height(StripHeight).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.width(18.dp).height(StripHeight - 6.dp).clip(RoundedCornerShape(6.dp)).background(Color.White),
            contentAlignment = Alignment.Center
        ) {
            if (hasTransition(transition)) {
                Icon(transitionIcons.getOrElse(transition) { Icons.Filled.AutoAwesome }, transitionNameOf(transition), tint = Color(0xFF7C3AED), modifier = Modifier.size(14.dp))
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    Box(Modifier.width(2.5.dp).height(16.dp).background(Color(0xFF111111)))
                    Box(Modifier.width(2.5.dp).height(16.dp).background(Color(0xFF111111)))
                }
            }
        }
    }
}

/** CapCut-like tabs. "AI transition" = the transitions that suit most cuts (smart picks). */
private val aiPicks = listOf(0, 2, 9, 13, 10, 1, 6, 11)
private val newYearPicks = listOf(0, 13, 7, 15, 5, 9, 8, 14)

/**
 * Transition picker for the cut after [leftClip] (CapCut style): search, AI transition, saved, Trending, New Year, tick;
 * "Apply to all"; a grid of thumbnails (the real frames of the two clips, drawn the way the transition moves) with name + Free tag;
 * the duration slider. Picking or sliding changes the project at once and the editor plays the cut in the preview.
 * Portrait: bottom sheet. Landscape: a panel on the right side, so the preview stays big and visible.
 */
@Composable
fun TransitionSheet(
    leftClip: Clip,
    rightClip: Clip?,
    applyAll: Boolean,
    onPick: (Int) -> Unit,
    onDuration: (Long) -> Unit,
    onApplyAll: (Boolean) -> Unit,
    onMatchingFx: (Int) -> Unit,
    onToast: (String) -> Unit,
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
            Box(
                Modifier.width((conf.screenWidthDp * 0.46f).dp).height(conf.screenHeightDp.dp)
                    .background(SheetBg)
            ) {
                androidx.activity.compose.BackHandler(onBack = onDismiss)
                TransitionPanel(leftClip, rightClip, applyAll, onPick, onDuration, onApplyAll, onMatchingFx, onToast, onDismiss, columns = 4, Modifier.fillMaxSize().padding(top = 8.dp))
            }
        }
    } else {
        TransitionBottomSheet(leftClip, rightClip, applyAll, onPick, onDuration, onApplyAll, onMatchingFx, onToast, onDismiss)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TransitionBottomSheet(
    leftClip: Clip, rightClip: Clip?, applyAll: Boolean, onPick: (Int) -> Unit, onDuration: (Long) -> Unit,
    onApplyAll: (Boolean) -> Unit, onMatchingFx: (Int) -> Unit, onToast: (String) -> Unit, onDismiss: () -> Unit
) {
    val sheetHeight = (LocalConfiguration.current.screenHeightDp * 0.52f).dp
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SheetBg, contentColor = Color.White, scrimColor = Color.Transparent
    ) {
        TransitionPanel(leftClip, rightClip, applyAll, onPick, onDuration, onApplyAll, onMatchingFx, onToast, onDismiss, columns = 4,
            Modifier.fillMaxWidth().height(sheetHeight).navigationBarsPadding())
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TransitionPanel(
    leftClip: Clip, rightClip: Clip?, applyAll: Boolean, onPick: (Int) -> Unit, onDuration: (Long) -> Unit,
    onApplyAll: (Boolean) -> Unit, onMatchingFx: (Int) -> Unit, onToast: (String) -> Unit, onDismiss: () -> Unit,
    columns: Int, modifier: Modifier
) {
    var tab by remember { mutableIntStateOf(1) }                    // 0 AI transition, 1 Trending, 2 New Year, 3 Saved
    var searchOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var matchOpen by remember { mutableStateOf(false) }
    // Version 20: the Saved tab is kept for good (SharedPreferences), not only while the editor is open
    val prefs = androidx.compose.ui.platform.LocalContext.current.getSharedPreferences("clipverse_transitions", android.content.Context.MODE_PRIVATE)
    val saved = remember {
        mutableStateListOf<Int>().apply {
            runCatching { prefs.getString("saved", "").orEmpty().split(',').mapNotNull { it.trim().toIntOrNull() }.filter { hasTransition(it) }.distinct() }
                .getOrDefault(emptyList()).let { addAll(it) }
        }
    }
    val persistSaved = { runCatching { prefs.edit().putString("saved", saved.joinToString(",")).apply() }; Unit }
    val startMs = if (leftClip.transitionMs > 0L) leftClip.transitionMs else TRANSITION_DEFAULT_MS
    var dur by remember(leftClip.id) { mutableFloatStateOf(startMs / 1000f) }

    val all = transitionNames.indices.toList()
    val glAll = GlTransitions.ids.map { GlTransitions.kindOf(it) }
    val shown: List<Int> = when {
        searchOpen && query.isNotBlank() -> (all + glAll).filter { it != 0 && transitionNameOf(it).contains(query.trim(), ignoreCase = true) }
        tab == 0 -> aiPicks
        tab == 2 -> newYearPicks
        tab == 3 -> listOf(0) + saved.toList()
        tab >= 10 -> listOf(0) + GlTransitions.tabs.getOrNull(tab - 10)?.second.orEmpty().map { GlTransitions.kindOf(it) }
        else -> all + GlTransitions.trending.map { GlTransitions.kindOf(it) }      // Trending: ClipVerse's own + the most popular GL ones
    }

    Column(modifier) {
        // ---- tabs: search, AI transition, saved, Trending, New Year, tick
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Icon(Icons.Filled.Search, "Search", tint = Color.White, modifier = Modifier.size(22.dp).clickable { searchOpen = !searchOpen; if (!searchOpen) query = "" })
                Row(
                    Modifier.clickable { tab = 0; searchOpen = false; query = "" },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.AutoAwesome, null, tint = if (tab == 0) Color.White else Muted, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    TabText("AI transition", tab == 0) { tab = 0; searchOpen = false; query = "" }
                }
                Icon(if (tab == 3) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder, "Saved", tint = if (tab == 3) Color.White else Muted,
                    modifier = Modifier.size(20.dp).clickable { tab = 3; searchOpen = false; query = "" })
                TabText("Trending", tab == 1) { tab = 1; searchOpen = false; query = "" }
                GlTransitions.tabs.forEachIndexed { i, (name, _) -> TabText(name, tab == 10 + i) { tab = 10 + i; searchOpen = false; query = "" } }
                TabText("New Year", tab == 2) { tab = 2; searchOpen = false; query = "" }
            }
            Icon(Icons.Filled.Check, "Done", tint = Color.White, modifier = Modifier.padding(start = 8.dp).size(26.dp).clickable(onClick = onDismiss))
        }
        if (searchOpen) {
            TextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                placeholder = { Text("Search transitions", color = Muted) },
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color(0xFF333333), unfocusedContainerColor = Color(0xFF333333),
                    focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }

        // ---- Apply to all
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 8.dp).clickable { onApplyAll(!applyAll) },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(20.dp).clip(CircleShape)
                    .then(if (applyAll) Modifier.background(Cyan) else Modifier.border(1.5.dp, Muted, CircleShape)),
                contentAlignment = Alignment.Center
            ) { if (applyAll) Icon(Icons.Filled.Check, null, tint = Color.Black, modifier = Modifier.size(14.dp)) }
            Spacer(Modifier.width(10.dp))
            Text("Apply to all", fontSize = 14.sp, fontWeight = FontWeight.Medium)
        }

        // ---- grid + "View matching assets"
        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 64.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(shown, key = { it }) { kind ->
                    val selected = kind == leftClip.transition
                    val shape = RoundedCornerShape(8.dp)
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            Modifier.fillMaxWidth().aspectRatio(1f).clip(shape)
                                .then(if (selected) Modifier.border(2.5.dp, Color.White, shape) else Modifier)
                                .combinedClickable(
                                    onClick = { onPick(kind) },
                                    onLongClick = {
                                        if (kind != 0) {
                                            if (saved.contains(kind)) { saved.remove(kind); persistSaved(); onToast("Removed from Saved") } else { saved.add(kind); persistSaved(); onToast("Saved") }
                                        }
                                    }
                                )
                        ) {
                            TransitionThumb(kind, leftClip, rightClip)
                            if (kind != 0) Text(
                                "Free", color = Color.Black, fontSize = 8.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.align(Alignment.TopEnd).padding(3.dp).clip(RoundedCornerShape(4.dp)).background(Cyan).padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                            if (tab == 0 && kind != 0) Icon(
                                Icons.Filled.AutoAwesome, "AI pick", tint = Color.White,
                                modifier = Modifier.align(Alignment.TopStart).padding(3.dp).size(12.dp)
                            )
                        }
                        Text(
                            transitionNameOf(kind), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                            color = if (selected) Color.White else Color(0xFFBDBDC6), modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }
            }
            Column(Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 8.dp, end = 12.dp)) {
                if (matchOpen) MatchingPanel(leftClip, onMatchingFx)
                if (leftClip.transition != 0) Row(
                    Modifier.clip(RoundedCornerShape(24.dp)).background(Color(0xE63A3A3A))
                        .clickable { matchOpen = !matchOpen }
                        .padding(start = 6.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(28.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFF2A2A35))) {
                        TransitionThumb(leftClip.transition, leftClip, rightClip)
                    }
                    Spacer(Modifier.width(8.dp))
                    Text("View matching assets", fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.Filled.KeyboardArrowUp, null, tint = Color.White, modifier = Modifier.size(18.dp))
                }
            }
        }

        // ---- duration slider 0.1s ... 1.2s (shown once a transition is picked, like CapCut)
        if (leftClip.transition != 0) Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("0.1s", fontSize = 12.sp, color = Color(0xFFD0D0D8))
            Slider(
                value = dur, valueRange = 0.1f..1.2f,
                onValueChange = { dur = it; onDuration((it * 1000f).roundToInt().toLong()) },
                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Cyan, inactiveTrackColor = Color(0xFF4A4A4A)),
                modifier = Modifier.weight(1f).padding(horizontal = 6.dp)
            )
            Text("${"%.1f".format(dur)}s", fontSize = 12.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun TabText(text: String, active: Boolean, onClick: () -> Unit) {
    Column(Modifier.clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text, fontSize = 15.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal, color = if (active) Color.White else Muted, maxLines = 1, softWrap = false)
        Spacer(Modifier.height(3.dp))
        Box(Modifier.width(24.dp).height(2.5.dp).background(if (active) Cyan else Color.Transparent))
    }
}

/**
 * Thumbnail of a transition, CapCut style: the real last frame of the clip before the cut and first frame of the clip after it,
 * drawn the way this transition moves (split, zoom, flip, fade, flash, slice ...). "None" = the no-entry sign.
 */
@Composable
private fun TransitionThumb(kind: Int, leftClip: Clip, rightClip: Clip?) {
    if (kind == 0) {
        Box(Modifier.fillMaxSize().background(Color(0xFF333336)), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Block, "None", tint = Color(0xFFBDBDC6), modifier = Modifier.size(26.dp))
        }
        return
    }
    GlTransitions.idOf(kind)?.let { id ->       // GL transition: its ready-made picture
        AssetThumb("trans/thumbs/$id.webp", transitionNameOf(kind), Modifier.fillMaxSize())
        return
    }
    val r = rightClip ?: leftClip
    val aMs = (leftClip.endMs - 1).coerceAtLeast(leftClip.startMs)
    @Composable fun A(m: Modifier) = FrameThumb(leftClip.uri, aMs, leftClip.startMs, m)
    @Composable fun B(m: Modifier) = FrameThumb(r.uri, r.startMs, r.startMs, m)
    Box(Modifier.fillMaxSize().background(Color(0xFF2A2A35))) {
        when (kind) {
            1, 10 -> {          // Slam Merge / Slice Zoom: the two pictures side by side, split by a (slanted) line
                Row(Modifier.fillMaxSize()) { A(Modifier.weight(1f).fillMaxSize()); B(Modifier.weight(1f).fillMaxSize()) }
                Box(Modifier.align(Alignment.Center).width(3.dp).fillMaxHeight(0.9f).graphicsLayer { rotationZ = if (kind == 10) 18f else 0f }.background(Color.White))
            }
            2, 11 -> B(Modifier.fillMaxSize().graphicsLayer { scaleX = if (kind == 2) 1.45f else 1.8f; scaleY = scaleX; translationX = if (kind == 2) 18f else 0f })
            3 -> {               // Hi-tech Panel: panels
                B(Modifier.fillMaxSize())
                Row(Modifier.fillMaxSize()) { repeat(3) { Box(Modifier.weight(1f).fillMaxSize().border(1.dp, Color(0xAA22D3EE))) } }
            }
            4 -> B(Modifier.fillMaxSize().graphicsLayer { rotationY = 38f; cameraDistance = 6f * density })
            5 -> { A(Modifier.fillMaxSize()); Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0x33000000), Color(0xE6000000))))) }
            6 -> { A(Modifier.fillMaxSize()); B(Modifier.fillMaxSize().graphicsLayer { alpha = 0.5f }) }
            7 -> { B(Modifier.fillMaxSize()); Box(Modifier.fillMaxSize().background(Color(0x88FFFFFF))) }
            8 -> { B(Modifier.fillMaxSize()); Box(Modifier.fillMaxSize().background(Color(0x66FF6A00))) }
            9 -> {
                B(Modifier.fillMaxSize().graphicsLayer { scaleX = 1.25f; scaleY = 1.25f })
                Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.radialGradient(listOf(Color.Transparent, Color(0xCC000000)))))
            }
            12 -> B(Modifier.fillMaxSize().graphicsLayer { rotationZ = 10f; scaleX = 1.3f; scaleY = 1.3f })
            13 -> { B(Modifier.fillMaxSize().graphicsLayer { scaleX = 1.2f; scaleY = 1.2f }); Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.radialGradient(listOf(Color(0xCCFFFFFF), Color.Transparent)))) }
            14 -> { A(Modifier.fillMaxSize()); Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color.Transparent, Color(0xAAFFFFFF), Color.Transparent)))) }
            15 -> {
                Column(Modifier.fillMaxSize()) {
                    Row(Modifier.weight(1f)) { A(Modifier.weight(1f).fillMaxSize()); B(Modifier.weight(1f).fillMaxSize()) }
                    Row(Modifier.weight(1f)) { B(Modifier.weight(1f).fillMaxSize()); A(Modifier.weight(1f).fillMaxSize()) }
                }
            }
            else -> B(Modifier.fillMaxSize())
        }
    }
}

/** "View matching assets": clip effects that suit the chosen transition. Tapping one sets it on the clip before the cut. */
@Composable
private fun MatchingPanel(leftClip: Clip, onApply: (Int) -> Unit) {
    val ids = matchingFx[leftClip.transition].orEmpty()
    Column(
        Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xFF2F2F33)).padding(12.dp)
    ) {
        Text("Matching effects for ${transitionNameOf(leftClip.transition)}", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Text("Added to the clip before the cut", fontSize = 11.sp, color = Muted, modifier = Modifier.padding(top = 2.dp, bottom = 8.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (listOf(0) + ids).forEach { fx ->
                val on = leftClip.fx == fx
                Text(
                    if (fx == 0) "No effect" else fxNames[fx], fontSize = 14.sp, maxLines = 1,
                    color = if (on) Color.Black else Color.White,
                    modifier = Modifier.clip(RoundedCornerShape(20.dp)).background(if (on) Color.White else Color(0xFF45454B))
                        .clickable { onApply(fx) }.padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }
    }
}
