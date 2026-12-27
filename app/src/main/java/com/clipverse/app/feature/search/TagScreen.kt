package com.clipverse.app.feature.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.data.model.ShortVideo
import com.clipverse.app.feature.people.Note
import com.clipverse.app.feature.profile.VideoViewerDialog

/** Everything with one hashtag, and a button to make a video with it. */
@Composable
fun TagScreen(tag: String, onBack: () -> Unit, onOpenUser: (String) -> Unit, onOpenWatch: (String) -> Unit, onTag: (String) -> Unit, onOpenUpload: () -> Unit, vm: TagViewModel = viewModel()) {
    LaunchedEffect(tag) { vm.open(tag) }
    var newest by rememberSaveable { mutableStateOf(false) }; var viewing by remember { mutableStateOf<ShortVideo?>(null) }
    val list = remember(vm.videos, newest) { if (newest) vm.videos.sortedByDescending { it.createdAt } else vm.videos.sortedByDescending { it.views + it.likedBy.size * 5L + it.comments.size * 8L } }
    Column(Modifier.fillMaxSize().background(CvColors.Background).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(46.dp).clip(CircleShape).clickable(onClick = onBack), contentAlignment = Alignment.Center) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White) }
        }
        LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            item(key = "head", span = { GridItemSpan(3) }) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(74.dp).clip(RoundedCornerShape(20.dp)).background(CvColors.Gradient), contentAlignment = Alignment.Center) { Text("#", color = Color.White, fontSize = 42.sp, fontWeight = FontWeight.Bold) }
                        Column(Modifier.weight(1f).padding(start = 15.dp)) {
                            Text("#$tag", color = CvColors.TextPrimary, fontSize = 23.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (list.isNotEmpty()) Text(videosText(list.size, list.sumOf { it.views }), color = CvColors.TextSecondary, fontSize = 14.sp, modifier = Modifier.padding(top = 3.dp))
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 16.dp).clip(RoundedCornerShape(50)).background(CvColors.Gradient).clickable { NextPost.tag = tag; onOpenUpload() }.padding(vertical = 13.dp), Arrangement.Center, Alignment.CenterVertically) {
                        Icon(Icons.Filled.Videocam, null, tint = Color.White, modifier = Modifier.size(22.dp)); Text("Make a video with #$tag", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 9.dp))
                    }
                    if (list.size > 3) Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { Chip("Popular", !newest) { newest = false }; Chip("New", newest) { newest = true } }
                    Box(Modifier.padding(top = 10.dp))
                }
            }
            items(list, key = { it.id }) { v -> Tile(v, Modifier.padding(top = 2.dp), small = true) { if (v.type == "long") onOpenWatch(v.id) else viewing = v } }
            if (vm.loading) item(key = "load", span = { GridItemSpan(3) }) { Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(28.dp), color = CvColors.Pink) } }
            else if (list.isEmpty()) item(key = "none", span = { GridItemSpan(3) }) { if (vm.problem) Note("Could not load. Check your internet and try again.") { vm.load() } else Note("No video with #$tag yet. Make the first one!") }
        }
    }
    viewing?.let { v -> VideoViewerDialog(v, { viewing = null }, onOpenUser = onOpenUser, list = list, onTag = { if (it != tag) onTag(it) }, onOpenUpload = onOpenUpload) }
}
