package com.clipverse.app.feature.proeditor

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
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * CapCut-style "Effects" panel for the selected video clip: search, Apply to all, tick; tabs (Trending, Split, Blur, Glitch,
 * Retro, Light, Bling, Nature, Distortion, Comic, Party, Basic); grid of pictures; strength slider. Changes show in the preview at once.
 */

private val ECyan = Color(0xFF00C8E0)
private val EBg = Color(0xFF242424)
private val EMuted = Color(0xFF9A9AA6)

@Composable
fun EffectsSheet(clip: Clip, onPick: (String?, Boolean) -> Unit, onAmount: (Float, Boolean) -> Unit, onDismiss: () -> Unit) {
    val conf = LocalConfiguration.current
    if (conf.screenWidthDp > conf.screenHeightDp) {
        androidx.compose.ui.window.Popup(
            alignment = Alignment.TopEnd, onDismissRequest = onDismiss,
            properties = androidx.compose.ui.window.PopupProperties(focusable = true, dismissOnClickOutside = false)
        ) {
            Box(Modifier.width((conf.screenWidthDp * 0.46f).dp).height(conf.screenHeightDp.dp).background(EBg)) {
                androidx.activity.compose.BackHandler(onBack = onDismiss)
                EffectsPanel(clip, onPick, onAmount, onDismiss, Modifier.fillMaxSize().padding(top = 8.dp))
            }
        }
    } else EffectsBottomSheet(clip, onPick, onAmount, onDismiss)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EffectsBottomSheet(clip: Clip, onPick: (String?, Boolean) -> Unit, onAmount: (Float, Boolean) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = EBg, contentColor = Color.White, scrimColor = Color.Transparent
    ) {
        EffectsPanel(clip, onPick, onAmount, onDismiss, Modifier.fillMaxWidth().height((LocalConfiguration.current.screenHeightDp * 0.55f).dp).navigationBarsPadding())
    }
}

@Composable
private fun EffectsPanel(clip: Clip, onPick: (String?, Boolean) -> Unit, onAmount: (Float, Boolean) -> Unit, onDismiss: () -> Unit, modifier: Modifier) {
    var cat by remember { mutableIntStateOf(0) }
    var all by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val chosen = FxLibrary.valid(clip.fxLib)
    var amount by remember(clip.id) { mutableFloatStateOf(if (clip.fxAmount > 0f) clip.fxAmount else 1f) }
    val shown = if (searchOpen && query.isNotBlank()) FxLibrary.all.filter { FxLibrary.nameOf(it).contains(query.trim(), ignoreCase = true) }
        else FxLibrary.categories[cat].second

    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Search, "Search", tint = if (searchOpen) ECyan else Color.White,
                modifier = Modifier.size(22.dp).clickable { searchOpen = !searchOpen; if (!searchOpen) query = "" })
            Spacer(Modifier.width(14.dp))
            Text("Effects", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Row(Modifier.clip(RoundedCornerShape(16.dp)).clickable { all = !all; if (all && chosen != null) onPick(chosen, true) }.padding(6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(18.dp).clip(CircleShape).then(if (all) Modifier.background(ECyan) else Modifier.border(1.5.dp, EMuted, CircleShape)),
                    contentAlignment = Alignment.Center
                ) { if (all) Icon(Icons.Filled.Check, null, tint = Color.Black, modifier = Modifier.size(12.dp)) }
                Spacer(Modifier.width(6.dp))
                Text("Apply to all", fontSize = 13.sp, color = Color.White)
            }
            Spacer(Modifier.width(10.dp))
            Icon(Icons.Filled.Check, "Done", tint = Color.White, modifier = Modifier.size(26.dp).clickable(onClick = onDismiss))
        }
        if (searchOpen) {
            TextField(
                value = query, onValueChange = { query = it }, singleLine = true, placeholder = { Text("Search effects", color = EMuted) },
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color(0xFF333333), unfocusedContainerColor = Color(0xFF333333),
                    focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent
                ),
                shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
            )
        } else {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                FxLibrary.categories.forEachIndexed { i, (name, _) ->
                    Text(name, color = if (cat == i) Color.White else EMuted, fontSize = 14.sp,
                        fontWeight = if (cat == i) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.clickable { cat = i })
                }
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) {
            item(key = "none") { FxTile(null, chosen == null) { onPick(null, all) } }
            items(shown, key = { it }) { id -> FxTile(id, chosen == id) { onPick(id, all) } }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Strength", color = EMuted, fontSize = 12.sp)
            Slider(
                value = amount, onValueChange = { amount = it; onAmount(it, all) }, valueRange = 0.05f..1f, enabled = chosen != null,
                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = ECyan, inactiveTrackColor = Color(0xFF4A4A4A)),
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
            )
            Text("${(amount * 100).toInt()}", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun FxTile(id: String?, selected: Boolean, onClick: () -> Unit) {
    Column(Modifier.clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(0.82f).clip(RoundedCornerShape(10.dp)).background(Color(0xFF333333))
                .then(if (selected) Modifier.border(2.dp, ECyan, RoundedCornerShape(10.dp)) else Modifier),
            contentAlignment = Alignment.Center
        ) {
            if (id == null) Icon(Icons.Filled.Block, "None", tint = Color.White, modifier = Modifier.size(26.dp))
            else AssetThumb("fx/thumbs/$id.webp", FxLibrary.nameOf(id), Modifier.fillMaxSize())
        }
        Text(
            if (id == null) "None" else FxLibrary.nameOf(id), color = if (selected) Color.White else EMuted, fontSize = 11.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp).fillMaxWidth()
        )
    }
}
