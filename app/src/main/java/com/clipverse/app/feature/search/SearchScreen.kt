package com.clipverse.app.feature.search

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.clipverse.app.core.find.Tags
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.core.ui.StayOnTop
import com.clipverse.app.core.util.Fmt
import com.clipverse.app.data.model.ShortVideo
import com.clipverse.app.feature.home.VideoThumb
import com.clipverse.app.feature.people.Note
import com.clipverse.app.feature.people.PersonRow
import com.clipverse.app.feature.people.Tab
import com.clipverse.app.feature.profile.VideoViewerDialog

/** The round field to type in; used here, in lists of people and for a new message. */
@Composable
fun SearchField(text: String, onText: (String) -> Unit, hint: String, modifier: Modifier = Modifier, focus: FocusRequester? = null, onSearch: () -> Unit = {}) {
    val hide = LocalFocusManager.current
    BasicTextField(
        text, onText, modifier.fillMaxWidth().then(if (focus != null) Modifier.focusRequester(focus) else Modifier), singleLine = true, textStyle = TextStyle(color = Color.White, fontSize = 16.sp), cursorBrush = SolidColor(CvColors.Pink),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { hide.clearFocus(); onSearch() }),
        decorationBox = { inner ->
            Row(Modifier.height(44.dp).clip(RoundedCornerShape(50)).background(CvColors.SurfaceHigh).padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Search, null, tint = CvColors.TextSecondary, modifier = Modifier.size(21.dp))
                Box(Modifier.weight(1f).padding(horizontal = 9.dp), contentAlignment = Alignment.CenterStart) { if (text.isEmpty()) Text(hint, color = CvColors.TextSecondary, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); inner() }
                if (text.isNotEmpty()) Icon(Icons.Filled.Close, "Clear", tint = CvColors.TextSecondary, modifier = Modifier.clip(CircleShape).clickable { onText("") }.padding(8.dp).size(20.dp))
            }
        }
    )
}

/** Search: what was looked for lately, what is popular, and while somebody types the videos, people and hashtags that fit. */
@Composable
fun SearchScreen(onBack: () -> Unit, onOpenUser: (String) -> Unit, onOpenWatch: (String) -> Unit, onTag: (String) -> Unit, onOpenUpload: () -> Unit, vm: SearchViewModel = viewModel()) {
    val focus = remember { FocusRequester() }; val hide = LocalFocusManager.current; var viewing by remember { mutableStateOf<Pair<ShortVideo, List<ShortVideo>>?>(null) }
    var first by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(Unit) { if (first) { first = false; kotlinx.coroutines.delay(250); runCatching { focus.requestFocus() } } }
    fun open(v: ShortVideo, l: List<ShortVideo>) { hide.clearFocus(); vm.done(); if (v.type == "long") onOpenWatch(v.id) else viewing = v to l }
    fun user(uid: String) { hide.clearFocus(); vm.done(); onOpenUser(uid) }
    fun tag(t: String) { hide.clearFocus(); vm.done(); onTag(t) }
    Column(Modifier.fillMaxSize().background(CvColors.Background).statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 14.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(46.dp).clip(CircleShape).clickable(onClick = onBack), contentAlignment = Alignment.Center) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White) }
            SearchField(vm.typed, vm::type, "Videos, people, #hashtags", Modifier.weight(1f), focus) { vm.done() }
        }
        val r = vm.results
        if (r == null) Start(vm, ::tag) { v, l -> open(v, l) }
        else {
            Row(Modifier.fillMaxWidth()) { listOf("Top" to .7f, "Videos" to 1f, "People" to 1f, "Hashtags" to 1.3f).forEach { (t, w) -> Tab(t, vm.tab == t, Modifier.weight(w)) { vm.tab = t } } }
            val grid = rememberLazyGridState(); StayOnTop(grid, r, r.query + vm.tab)
            LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize(), grid, contentPadding = PaddingValues(bottom = 24.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                val people = when (vm.tab) { "Top" -> r.people.take(3); "People" -> r.people; else -> emptyList() }; val tags = when (vm.tab) { "Top" -> r.tags.take(8); "Hashtags" -> r.tags; else -> emptyList() }; val videos = if (vm.tab == "Top" || vm.tab == "Videos") r.videos else emptyList()
                if (people.isNotEmpty()) {
                    if (vm.tab == "Top") wide("p") { Head("People", if (r.people.size > 3) "See all" else null) { vm.tab = "People" } }
                    items(people, key = { "p" + it.uid }, span = { GridItemSpan(2) }) { p -> PersonRow(p, { user(p.uid) }) }
                }
                if (tags.isNotEmpty()) {
                    if (vm.tab == "Top") { wide("t") { Head("Hashtags") }; wide("tt") { Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { tags.forEach { c -> Chip("#" + c.tag) { tag(c.tag) } } } } }
                    else items(tags, key = { "t" + it.tag }, span = { GridItemSpan(2) }) { c -> TagRow(c) { tag(c.tag) } }
                }
                if (videos.isNotEmpty()) {
                    if (vm.tab == "Top") wide("v") { Head("Videos") }
                    items(videos, key = { "v" + it.id }) { v -> Tile(v, Modifier.padding(top = 2.dp)) { open(v, r.videos) }; if (v === videos.last()) LaunchedEffect(videos.size) { vm.more() } }
                }
                if (vm.looking) wide("w") { Row(Modifier.fillMaxWidth().padding(18.dp), Arrangement.Center, Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(20.dp), color = CvColors.Pink, strokeWidth = 2.5.dp); Text("Looking through older videos", color = CvColors.TextSecondary, fontSize = 14.sp, modifier = Modifier.padding(start = 12.dp)) } }
                else if (people.isEmpty() && tags.isEmpty() && videos.isEmpty() && !vm.loading) wide("n") { Note(when (vm.tab) { "People" -> "Nobody with this name was found."; "Hashtags" -> "No hashtag like this yet."; else -> "Nothing found for \"${r.query}\".\nTry another word or a shorter one." }) }
            }
        }
    }
    viewing?.let { (v, l) -> VideoViewerDialog(v, { viewing = null }, onOpenUser = { user(it) }, list = l, onTag = { tag(it) }, onOpenUpload = onOpenUpload) }
}

private fun LazyGridScope.wide(key: String, content: @Composable () -> Unit) = item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }

@Composable
private fun Start(vm: SearchViewModel, onTag: (String) -> Unit, onOpen: (ShortVideo, List<ShortVideo>) -> Unit) {
    val grid = rememberLazyGridState(); StayOnTop(grid, listOf(vm.recent.size, vm.trending.size, vm.popular.size))
    LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize(), grid, contentPadding = PaddingValues(bottom = 24.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) { start(vm, onTag, onOpen) }
}

private fun LazyGridScope.start(vm: SearchViewModel, onTag: (String) -> Unit, onOpen: (ShortVideo, List<ShortVideo>) -> Unit) {
    if (vm.recent.isNotEmpty()) {
        wide("r") { Head("Recent", "Clear all") { vm.forgetAll() } }
        items(vm.recent, key = { "r$it" }, span = { GridItemSpan(3) }) { q ->
            Row(Modifier.fillMaxWidth().clickable { vm.type(q) }.padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.History, null, tint = CvColors.TextSecondary, modifier = Modifier.size(21.dp)); Text(q, color = CvColors.TextPrimary, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 13.dp))
                Icon(Icons.Filled.Close, "Remove $q", tint = CvColors.TextSecondary, modifier = Modifier.clip(CircleShape).clickable { vm.forget(q) }.padding(11.dp).size(18.dp))
            }
        }
    }
    if (vm.trending.isNotEmpty()) { wide("t") { Head("Hashtags people use now") }; items(vm.trending, key = { "t" + it.tag }, span = { GridItemSpan(3) }) { c -> TagRow(c) { onTag(c.tag) } } }
    if (vm.popular.isNotEmpty()) { wide("v") { Head("Popular videos") }; items(vm.popular, key = { "v" + it.id }) { v -> Tile(v, Modifier.padding(top = 2.dp), small = true) { onOpen(v, vm.popular) } } }
    if (vm.problem) wide("e") { Note("Could not load. Check your internet and try again.") { vm.load() } }
    else if (vm.loading && vm.popular.isEmpty()) wide("l") { Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = CvColors.Pink) } }
}

@Composable
private fun Head(text: String, more: String? = null, onMore: () -> Unit = {}) = Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 16.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(text, color = CvColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
    if (more != null) Text(more, color = CvColors.Pink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onMore).padding(horizontal = 10.dp, vertical = 5.dp))
}

@Composable
internal fun Chip(text: String, on: Boolean = false, onClick: () -> Unit) = Text(text, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
    modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) CvColors.Gradient else SolidColor(CvColors.SurfaceHigh)).clickable(onClick = onClick).semantics { selected = on }.padding(horizontal = 15.dp, vertical = 9.dp))

internal fun videosText(n: Int, views: Long) = (if (n == 1) "1 video" else "$n videos") + if (views > 0) " · " + Fmt.count(views) + " views" else ""

@Composable
private fun TagRow(c: Tags.Count, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.size(42.dp).clip(CircleShape).background(CvColors.SurfaceHigh), contentAlignment = Alignment.Center) { Text("#", color = CvColors.Pink, fontSize = 21.sp, fontWeight = FontWeight.Bold) }
    Column(Modifier.weight(1f).padding(start = 13.dp)) { Text(c.tag, color = CvColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(videosText(c.videos, c.views), color = CvColors.TextSecondary, fontSize = 13.sp) }
    Text("›", color = CvColors.TextSecondary, fontSize = 22.sp)
}

/** The picture of a video with its words (large) or only its views (small). */
@Composable
internal fun Tile(v: ShortVideo, modifier: Modifier = Modifier, small: Boolean = false, onClick: () -> Unit) = Box(modifier.fillMaxWidth().aspectRatio(if (small) .75f else .72f).clip(RoundedCornerShape(if (small) 4.dp else 8.dp)).clickable(onClickLabel = "Play", onClick = onClick)) {
    VideoThumb(v, Modifier.fillMaxSize(), showDuration = false)
    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(if (small) 44.dp else 96.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xD9000000)))))
    if (v.type == "long" && v.duration > 0) Text(Fmt.duration(v.duration), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xCC000000)).padding(horizontal = 5.dp, vertical = 2.dp))
    Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 8.dp, vertical = 7.dp)) {
        if (!small && v.headline.isNotBlank()) Text(v.headline.replace('\n', ' '), color = Color.White, fontSize = 13.5.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (small) Text("▶ " + Fmt.count(v.views), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        else Row(Modifier.padding(top = 3.dp)) { Text("@" + v.user, color = Color(0xE6FFFFFF), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)); Spacer(Modifier.width(6.dp)); Text("♥ " + Fmt.count(v.likedBy.size.toLong()), color = Color(0xE6FFFFFF), fontSize = 12.sp) }
    }
}
