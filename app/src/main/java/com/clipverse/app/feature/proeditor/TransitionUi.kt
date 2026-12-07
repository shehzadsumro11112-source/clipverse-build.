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
            if (transition in 1..transitionIcons.lastIndex) {
                Icon(transitionIcons[transition], transitionNames[transition], tint = Color(0xFF7C3AED), modifier = Modifier.size(14.dp))
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    Box(Modifier.width(2.5.dp).height(16.dp).background(Color(0xFF111111)))
                    Box(Modifier.width(2.5.dp).height(16.dp).background(Color(0xFF111111)))
                }
            }
        }
    }
}

/**
 * Transition picker for the cut after [leftClip]. Everything is live: picking a transition or moving the slider
 * changes the project at once (the editor then plays the cut in the preview).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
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
    var tab by remember { mutableIntStateOf(0) }                    // 0 Trending, 1 New Year, 2 Saved
    var searchOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var matchOpen by remember { mutableStateOf(false) }
    // Version 20: the Saved tab is kept for good (SharedPreferences), not only while the editor is open
    val prefs = androidx.compose.ui.platform.LocalContext.current.getSharedPreferences("clipverse_transitions", android.content.Context.MODE_PRIVATE)
    val saved = remember {
        mutableStateListOf<Int>().apply {
            runCatching { prefs.getString("saved", "").orEmpty().split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..transitionNames.lastIndex }.distinct() }
                .getOrDefault(emptyList()).let { addAll(it) }
        }
    }
    val persistSaved = { runCatching { prefs.edit().putString("saved", saved.joinToString(",")).apply() }; Unit }
    val startMs = if (leftClip.transitionMs > 0L) leftClip.transitionMs else TRANSITION_DEFAULT_MS
    var dur by remember(leftClip.id) { mutableFloatStateOf(startMs / 1000f) }

    val all = transitionNames.indices.toList()
    val shown: List<Int> = when {
        searchOpen && query.isNotBlank() -> all.filter { transitionNames[it].contains(query.trim(), ignoreCase = true) }
        tab == 1 -> listOf(0, 13, 7, 15, 5, 9)
        tab == 2 -> listOf(0) + saved.toList()
        else -> all
    }

    val sheetHeight = (LocalConfiguration.current.screenHeightDp * 0.52f).dp
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SheetBg, contentColor = Color.White, scrimColor = Color.Transparent
    ) {
        Column(Modifier.fillMaxWidth().height(sheetHeight).navigationBarsPadding()) {
            // ---- tabs: search, saved, Trending, New Year, tick
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    Icon(Icons.Filled.Search, "Search", tint = Color.White, modifier = Modifier.size(26.dp).clickable { searchOpen = !searchOpen; if (!searchOpen) query = "" })
                    Icon(if (tab == 2) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder, "Saved", tint = if (tab == 2) Color.White else Muted,
                        modifier = Modifier.size(24.dp).clickable { tab = 2; searchOpen = false; query = "" })
                    TabText("Trending", tab == 0) { tab = 0; searchOpen = false; query = "" }
                    TabText("New Year", tab == 1) { tab = 1; searchOpen = false; query = "" }
                }
                Icon(Icons.Filled.Check, "Done", tint = Color.White, modifier = Modifier.padding(start = 8.dp).size(28.dp).clickable(onClick = onDismiss))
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
            Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFF3A3A3A)))

            // ---- Apply to all
            Row(
                Modifier.padding(horizontal = 14.dp, vertical = 10.dp).clickable { onApplyAll(!applyAll) },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.size(26.dp).clip(CircleShape)
                        .then(if (applyAll) Modifier.background(Cyan) else Modifier.border(2.dp, Muted, CircleShape)),
                    contentAlignment = Alignment.Center
                ) { if (applyAll) Icon(Icons.Filled.Check, null, tint = Color.Black, modifier = Modifier.size(18.dp)) }
                Spacer(Modifier.width(12.dp))
                Text("Apply to all", fontSize = 19.sp, fontWeight = FontWeight.Medium)
            }

            // ---- grid + "View matching assets"
            Box(Modifier.weight(1f).fillMaxWidth()) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(4),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 72.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(shown, key = { it }) { kind ->
                        val selected = kind == leftClip.transition
                        val shape = RoundedCornerShape(12.dp)
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                Modifier.fillMaxWidth().aspectRatio(1f).clip(shape)
                                    .then(if (selected) Modifier.border(3.dp, Color.White, shape) else Modifier)
                                    .combinedClickable(
                                        onClick = { onPick(kind) },
                                        onLongClick = {
                                            if (kind != 0) {
                                                if (saved.contains(kind)) { saved.remove(kind); persistSaved(); onToast("Removed from Saved") } else { saved.add(kind); persistSaved(); onToast("Saved") }
                                            }
                                        }
                                    )
                            ) { TransitionThumb(kind, leftClip, rightClip) }
                            Text(
                                transitionNames[kind], fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                                color = if (selected) Color.White else Color(0xFFD0D0D8), modifier = Modifier.padding(top = 5.dp)
                            )
                        }
                    }
                }
                Column(Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 10.dp, end = 12.dp)) {
                    if (matchOpen) MatchingPanel(leftClip, onMatchingFx)
                    Row(
                        Modifier.clip(RoundedCornerShape(28.dp)).background(Color(0xFF3A3A3A))
                            .clickable {
                                if (leftClip.transition == 0) onToast("Pick a transition first") else matchOpen = !matchOpen
                            }
                            .padding(start = 8.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF2A2A35))) {
                            TransitionThumb(leftClip.transition, leftClip, rightClip, withIcon = false)
                        }
                        Spacer(Modifier.width(12.dp))
                        Text("View matching assets", fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                        Spacer(Modifier.width(10.dp))
                        Icon(Icons.Filled.KeyboardArrowUp, null, tint = Color.White, modifier = Modifier.size(24.dp))
                    }
                }
            }

            // ---- duration slider 0.1s ... 1.2s
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("0.1s", fontSize = 16.sp, color = Color(0xFFD0D0D8))
                Slider(
                    value = dur, valueRange = 0.1f..1.2f,
                    onValueChange = { dur = it; onDuration((it * 1000f).roundToInt().toLong()) },
                    colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Cyan, inactiveTrackColor = Color(0xFF4A4A4A)),
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                )
                Text("1.2s", fontSize = 16.sp, color = Color(0xFFD0D0D8))
            }
        }
    }
}

@Composable
private fun TabText(text: String, active: Boolean, onClick: () -> Unit) {
    Column(Modifier.clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text, fontSize = 19.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal, color = if (active) Color.White else Muted, maxLines = 1, softWrap = false)
        Spacer(Modifier.height(4.dp))
        Box(Modifier.width(30.dp).height(3.dp).background(if (active) Cyan else Color.Transparent))
    }
}

/** Thumbnail of a transition: the last frame of the clip before the cut and the first frame of the clip after it, with the transition's icon. */
@Composable
private fun TransitionThumb(kind: Int, leftClip: Clip, rightClip: Clip?, withIcon: Boolean = true) {
    if (kind == 0 && withIcon) {
        Box(Modifier.fillMaxSize().background(Color(0xFF333336)), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Block, "None", tint = Color(0xFFBDBDC6), modifier = Modifier.size(34.dp))
        }
        return
    }
    Box(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxSize()) {
            FrameThumb(leftClip.uri, (leftClip.endMs - 1).coerceAtLeast(leftClip.startMs), leftClip.startMs, Modifier.weight(1f).fillMaxSize())
            val r = rightClip ?: leftClip
            FrameThumb(r.uri, r.startMs, r.startMs, Modifier.weight(1f).fillMaxSize())
        }
        if (withIcon && kind in 1..transitionIcons.lastIndex) {
            Box(
                Modifier.align(Alignment.Center).size(30.dp).clip(CircleShape).background(Color(0x99000000)),
                contentAlignment = Alignment.Center
            ) { Icon(transitionIcons[kind], transitionNames[kind], tint = Color.White, modifier = Modifier.size(18.dp)) }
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
        Text("Matching effects for ${transitionNames[leftClip.transition]}", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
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
