package com.clipverse.app.feature.sounds

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.data.model.SoundRef
import com.clipverse.app.feature.home.ChannelAvatar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Calendar
import java.util.Locale

/** The lists of the page. */
enum class SoundTab(val label: String) { YOU("For you"), DESI("Desi"), HOT("Hot"), MOODS("Moods"), SAVED("Saved"), RECENT("Recent") }

private class Lines(val items: List<Sound> = emptyList(), val loading: Boolean = false, val error: String? = null, val more: Boolean = false, val page: Int = 1)

/** where the Desi beats stand first in "For you": the phone's country or language */
internal fun desiFirst(l: Locale = Locale.getDefault()) = l.country in setOf("PK", "IN", "BD", "NP", "LK", "AF", "AE", "SA", "QA", "KW", "OM", "BH") || l.language in setOf("ur", "hi", "pa", "bn", "sd", "ps", "gu", "mr", "ta", "te", "ne")

/** "For you": other beats every day, then what people use on ClipVerse, then free songs; mixed, nothing twice */
internal fun forYou(beats: List<Sound>, hot: List<Sound>, songs: List<Sound>, day: Int, desi: Boolean): List<Sound> {
    val b = beats.shuffled(kotlin.random.Random(day)); val a = b.take(if (desi) 9 else 4).toMutableList(); val h = hot.take(12).toMutableList(); val s = songs.take(12).toMutableList(); val out = ArrayList<Sound>()
    while (a.isNotEmpty() || h.isNotEmpty() || s.isNotEmpty()) { if (desi) { a.removeFirstOrNull()?.let(out::add); h.removeFirstOrNull()?.let(out::add); a.removeFirstOrNull()?.let(out::add); s.removeFirstOrNull()?.let(out::add) } else { s.removeFirstOrNull()?.let(out::add); h.removeFirstOrNull()?.let(out::add); a.removeFirstOrNull()?.let(out::add) } }
    return out.distinctBy { it.url }
}

/** one of our own beats, with its picture and its best part */
private fun dress(s: Sound): Sound = SoundApi.beats?.items?.firstOrNull { it.id == s.id }?.copy(uses = s.uses) ?: s

private fun mmss(ms: Long) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)

/**
 * "Add sound": tap a line to hear it, choose the part, save it, use it. The picture of the camera (or the page) stays visible above;
 * only "Close" or Back closes it, a tap beside it does not. [onUse] gets the sound with the chosen part, and its file on the phone.
 */
@Composable
fun SoundSheet(onUse: (SoundRef, File) -> Unit, onClose: () -> Unit, first: SoundTab = SoundTab.YOU, phone: Boolean = true, startMood: String = "happy") = Dialog(
    onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false, decorFitsSystemWindows = false)
) {
    com.clipverse.app.core.ui.WholeScreen()
    Box(Modifier.fillMaxSize().statusBarsPadding(), contentAlignment = Alignment.BottomCenter) { SoundPage(onUse, onClose, first, phone, Modifier.fillMaxWidth().fillMaxHeight(if (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 680) .92f else .82f), startMood) }
}

@Composable
internal fun SoundPage(onUse: (SoundRef, File) -> Unit, onClose: () -> Unit, first: SoundTab, phone: Boolean, modifier: Modifier = Modifier, startMood: String = "happy") {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val keys = LocalSoftwareKeyboardController.current
    var tab by remember { mutableStateOf(first) }; var group by remember { mutableStateOf("All") }; var mood by remember { mutableStateOf(startMood) }
    var typed by remember { mutableStateOf("") }; var find by remember { mutableStateOf<String?>(null) }
    val lists = remember { mutableStateMapOf<String, Lines>() }; var shelf by remember { mutableStateOf(0) }
    var sel by remember { mutableStateOf<Sound?>(null) }; var from by remember { mutableLongStateOf(0L) }; var part by remember { mutableStateOf(false) }
    var on by remember { mutableStateOf(false) }; var at by remember { mutableLongStateOf(0L) }; var getting by remember { mutableStateOf(false) }; var aiOpen by remember { mutableStateOf(false) }
    val me by ServiceLocator.auth.user.collectAsState(); val aiOn = rememberAiSongsOn()

    // ---- listening
    val player = remember { ExoPlayer.Builder(ctx).build().apply { trackSelectionParameters = trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true).build() } }
    DisposableEffect(Unit) {
        val l = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { on = player.playWhenReady && player.playbackState != Player.STATE_ENDED }
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) { player.seekTo(from); player.play() } }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) { on = false; Toast.makeText(ctx, "This sound does not play. Try another one.", Toast.LENGTH_SHORT).show() }
        }
        player.addListener(l); onDispose { player.removeListener(l); player.release() }
    }
    LaunchedEffect(on) { while (on) { at = player.currentPosition; delay(60) } }
    // the app goes to the background: silence
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(owner) { val o = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) { player.pause(); on = false } }; owner.lifecycle.addObserver(o); onDispose { owner.lifecycle.removeObserver(o) } }
    fun hear(s: Sound) {
        if (sel?.url == s.url) { if (on) { player.pause(); on = false } else { player.play(); on = true }; return }
        sel = s; from = s.best; at = from; part = false; player.setMediaItem(MediaItem.fromUri(s.url), from); player.prepare(); player.play(); on = true
    }

    // ---- the lists
    fun load(key: String, page: Int = 1, get: suspend () -> Pair<List<Sound>, Boolean>) {
        val old = lists[key]; if (old != null && (old.loading || page == 1 && old.error == null && old.items.isNotEmpty())) return
        lists[key] = Lines(old?.items.orEmpty(), true, page = page)
        scope.launch {
            lists[key] = try { val (l, more) = get(); Lines(((if (page > 1) old?.items.orEmpty() else emptyList()) + l).distinctBy { it.url }, more = more, page = page) }
            catch (c: CancellationException) { throw c } catch (e: Exception) { Lines(old?.items.orEmpty(), error = e.message?.takeIf { it.endsWith(".") } ?: "No answer. Check your internet and try again.", page = (page - 1).coerceAtLeast(1)) }
        }
    }
    fun mood(m: String, page: Int = 1) = load("mood:$m", page) { SafeMusicApi.search(m, page).let { p -> p.items.map(Sound::of) to p.more } }
    fun search(q: String, page: Int = 1) = load("find:$q", page) {
        val here = if (page > 1) emptyList() else (runCatching { SoundApi.beats(ctx).items }.getOrDefault(emptyList()) + runCatching { SoundApi.hot().map(::dress) }.getOrDefault(emptyList())).filter { s -> q.lowercase().split(' ').all { w -> w in (s.title + " " + s.artist + " " + s.group).lowercase() } }
        val web = runCatching { SafeMusicApi.search(q, page) }; if (here.isEmpty() && web.isFailure) throw web.exceptionOrNull()!!
        (here + web.getOrNull()?.items.orEmpty().map(Sound::of)) to (web.getOrNull()?.more == true)
    }
    val key = find?.let { "find:$it" } ?: when (tab) { SoundTab.MOODS -> "mood:$mood"; else -> tab.name }
    fun open() {
        val f = find; if (f != null) return search(f)
        when (tab) {
            SoundTab.DESI -> load(key) { SoundApi.beats(ctx).items to false }
            SoundTab.HOT -> load(key) { runCatching { SoundApi.beats(ctx) }; SoundApi.hot().map(::dress) to false }
            SoundTab.MOODS -> mood(mood)
            SoundTab.YOU -> load(key) {
                val b = runCatching { SoundApi.beats(ctx).items }; val h = runCatching { SoundApi.hot() }; val s = runCatching { SafeMusicApi.search("happy").items.map(Sound::of) }
                if (b.isFailure && h.isFailure && s.isFailure) throw b.exceptionOrNull()!!
                forYou(b.getOrDefault(emptyList()), h.getOrDefault(emptyList()).map(::dress), s.getOrDefault(emptyList()), Calendar.getInstance().get(Calendar.DAY_OF_YEAR), desiFirst()) to false
            }
            SoundTab.SAVED -> scope.launch { me?.let { runCatching { SoundHub.ensureLoaded(it.uid) } }; shelf++ }
            SoundTab.RECENT -> Unit
        }
    }
    LaunchedEffect(key) { open() }
    val saved = remember(shelf, SoundHub.saved, me) { (if (me != null) SoundHub.saved.asReversed().map { SoundShelf.known(ctx, it) } else emptyList()) + SoundShelf.saved(ctx) }.distinctBy { it.url }
    fun save(s: Sound) {
        val u = me
        if (u == null) { val now = SoundShelf.toggle(ctx, s); shelf++; Toast.makeText(ctx, if (now) "Saved. You find it under Saved." else "Removed from Saved", Toast.LENGTH_SHORT).show(); return }
        if (SoundShelf.saved(ctx).any { it.url == s.url }) { SoundShelf.toggle(ctx, s); shelf++; if (SoundHub.saved.none { it.url == s.url }) return }
        scope.launch { try { val now = SoundHub.toggleSaved(u.uid, SoundRef(s.id, s.url, s.by)); shelf++; Toast.makeText(ctx, if (now) "Saved. You find it under Saved." else "Removed from Saved", Toast.LENGTH_SHORT).show() } catch (c: CancellationException) { throw c } catch (e: Exception) { Toast.makeText(ctx, "Could not save it. Try again.", Toast.LENGTH_SHORT).show() } }
    }
    fun use(ref: SoundRef, remember: Sound?) {
        if (getting) return; getting = true; player.pause(); on = false
        scope.launch {
            try { val f = SoundFiles.get(ctx, ref); remember?.let { SoundShelf.used(ctx, it) }; onUse(ref, f) } catch (c: CancellationException) { throw c } catch (e: Exception) { Toast.makeText(ctx, e.message ?: "The sound could not be added. Try again.", Toast.LENGTH_LONG).show() }
            getting = false
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u ->
        if (u != null) scope.launch { try { val r = SoundFiles.fromPhone(ctx, u); onUse(r, SoundFiles.get(ctx, r)) } catch (c: CancellationException) { throw c } catch (e: Exception) { Toast.makeText(ctx, e.message ?: "This song could not be opened.", Toast.LENGTH_LONG).show() } }
    }

    Column(modifier.clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)).background(CvColors.Surface).navigationBarsPadding().imePadding()) {
        // ---- title, search, a song from the phone
        // focusable: old phones (Android 7 and 8) give the first place of a new window the focus; without this it was the search, and the keyboard covered the list
        Row(Modifier.fillMaxWidth().focusable().padding(start = 16.dp, end = 6.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Add sound", color = CvColors.TextPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Icon(Icons.Filled.Close, "Close", tint = CvColors.TextPrimary, modifier = Modifier.clip(CircleShape).clickable(onClick = onClose).padding(10.dp).size(24.dp))
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(21.dp)).background(CvColors.SurfaceHigh).padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Search, null, tint = CvColors.TextSecondary, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f)) {
                    if (typed.isEmpty()) Text("Search sounds", color = CvColors.TextSecondary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    BasicTextField(typed, { typed = it.take(60) }, Modifier.fillMaxWidth().semantics { contentDescription = "Search sounds" }, singleLine = true, textStyle = TextStyle(color = CvColors.TextPrimary, fontSize = 15.sp), cursorBrush = SolidColor(CvColors.Pink),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { if (typed.isNotBlank()) { find = typed.trim(); keys?.hide() } }))
                }
                if (typed.isNotEmpty() || find != null) Icon(Icons.Filled.Close, "Clear the search", tint = CvColors.TextSecondary, modifier = Modifier.clip(CircleShape).clickable { typed = ""; find = null; keys?.hide() }.padding(8.dp).size(18.dp))
            }
            if (phone) Row(Modifier.height(42.dp).clip(RoundedCornerShape(21.dp)).background(CvColors.SurfaceHigh).clickable { pick.launch("audio/*") }.padding(horizontal = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.PhoneAndroid, null, tint = CvColors.TextPrimary, modifier = Modifier.size(17.dp)); Spacer(Modifier.width(5.dp)); Text("My phone", color = CvColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        // ---- the lists
        if (find == null) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp)) {
                SoundTab.entries.forEach { t ->
                    val now = t == tab
                    Column(Modifier.clip(RoundedCornerShape(10.dp)).clickable { tab = t }.semantics { selected = now }.padding(horizontal = 9.dp, vertical = 9.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(t.label, color = if (now) CvColors.TextPrimary else CvColors.TextSecondary, fontSize = 15.sp, fontWeight = if (now) FontWeight.Bold else FontWeight.Medium)
                        Box(Modifier.padding(top = 4.dp).size(26.dp, 3.dp).clip(RoundedCornerShape(2.dp)).background(if (now) CvColors.Gradient else SolidColor(Color.Transparent)))
                    }
                }
            }
            val chips = when (tab) { SoundTab.DESI -> SoundApi.beats?.groups?.let { listOf("All") + it }.orEmpty(); SoundTab.MOODS -> SafeMusicApi.moods; else -> emptyList() }
            if (chips.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                chips.forEach { c ->
                    val now = c == if (tab == SoundTab.DESI) group else mood
                    Text(c.replaceFirstChar { it.uppercase() }, color = if (now) Color.White else CvColors.TextPrimary, fontSize = 13.sp, fontWeight = if (now) FontWeight.Bold else FontWeight.Medium,
                        modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(if (now) CvColors.Pink else CvColors.SurfaceHigh).clickable { if (tab == SoundTab.DESI) group = c else mood = c }.semantics { selected = now }.padding(horizontal = 13.dp, vertical = 8.dp))
                }
            }
        } else Text("Results for \"$find\"", color = CvColors.TextSecondary, fontSize = 13.sp, modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp))

        val st = lists[key] ?: Lines(loading = find != null || tab != SoundTab.SAVED && tab != SoundTab.RECENT)
        val shown = when { find != null -> st.items; tab == SoundTab.SAVED -> saved; tab == SoundTab.RECENT -> remember(shelf) { SoundShelf.recent(ctx) }; tab == SoundTab.DESI && group != "All" -> st.items.filter { it.group == group }; else -> st.items }
        val rows = rememberLazyListState(); LaunchedEffect(key, group) { rows.scrollToItem(0) }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            LazyColumn(Modifier.fillMaxSize(), rows, contentPadding = PaddingValues(top = 4.dp, bottom = 10.dp)) {
                if (aiOn && tab == SoundTab.MOODS && find == null) item {
                    Text("✨ Make your own song with AI", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(CvColors.Gradient).clickable { player.pause(); on = false; aiOpen = true }.padding(14.dp))
                }
                items(shown, key = { it.url }) { s ->
                    val mine = sel?.url == s.url
                    SoundLine(s, mine, mine && on, saved.any { it.url == s.url }, mine && part, mine && getting, onTap = { hear(s) }, onPart = { part = !part; if (part) { val i = shown.indexOfFirst { it.url == s.url } + if (aiOn && tab == SoundTab.MOODS && find == null) 1 else 0; if (i >= 0) scope.launch { rows.animateScrollToItem(i) } } }, onSave = { save(s) }, onUse = { use(s.ref(from), s) }) {
                        PartBar(s, from, if (on) at else from) { v, end -> from = v; if (end) { player.seekTo(v); player.play(); on = true } }
                    }
                }
                if (st.more && !st.loading && st.error == null) item { TextButton({ if (find != null) search(find!!, st.page + 1) else mood(mood, st.page + 1) }, Modifier.fillMaxWidth()) { Text("More songs", color = CvColors.Pink, fontWeight = FontWeight.Bold) } }
                if (st.loading && shown.isNotEmpty()) item { Box(Modifier.fillMaxWidth().padding(14.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), color = CvColors.Pink, strokeWidth = 2.5.dp) } }
                if (shown.isEmpty() && !st.loading) item {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 34.dp, vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(st.error ?: when { find != null -> "Nothing found. Try another word."; tab == SoundTab.SAVED -> "No saved sounds yet. Tap a sound, then the bookmark."; tab == SoundTab.RECENT -> "The sounds you use come here."; tab == SoundTab.HOT -> "No sounds here yet. When people use the sound of a video, it shows up here."; else -> "Nothing here yet." }, color = CvColors.TextSecondary, fontSize = 14.sp, textAlign = TextAlign.Center)
                        if (st.error != null) TextButton({ open() }) { Text("Try again", color = CvColors.Pink, fontWeight = FontWeight.Bold) }
                    }
                }
                if (shown.isNotEmpty() && !st.loading) item { Text(if (phone) "Songs here are free to use. A famous song from your phone can make your video silent for others." else "Songs here are free to use in your videos.", color = CvColors.TextSecondary, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) }
            }
            if (st.loading && shown.isEmpty()) CircularProgressIndicator(Modifier.align(Alignment.Center).size(30.dp), color = CvColors.Pink)
        }
    }
    if (aiOpen) AiSongDialog(onUse = { t -> aiOpen = false; val s = Sound.of(t); use(s.ref(0), s) }, onClose = { aiOpen = false })
}

/** one sound; the chosen one shows what can be done with it */
@Composable
private fun SoundLine(s: Sound, chosen: Boolean, playing: Boolean, saved: Boolean, part: Boolean, getting: Boolean, onTap: () -> Unit, onPart: () -> Unit, onSave: () -> Unit, onUse: () -> Unit, bar: @Composable () -> Unit) =
    Column(Modifier.fillMaxWidth().background(if (chosen) CvColors.SurfaceHigh else Color.Transparent).clickable(onClick = onTap).semantics { selected = chosen }.padding(horizontal = 14.dp, vertical = 7.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(50.dp).clip(RoundedCornerShape(11.dp)).background(Brush.linearGradient(listOf(Color(s.c1), Color(s.c2)))), contentAlignment = Alignment.Center) {
                if (s.uid.isNotBlank()) ChannelAvatar(s.uid, s.artist, 38) else Text(s.emoji.ifBlank { "♪" }, fontSize = if (s.emoji.isBlank()) 24.sp else 22.sp, color = Color.White)
                if (playing) Box(Modifier.fillMaxSize().background(Color(0x77000000)), contentAlignment = Alignment.Center) { Beats() }
            }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(s.title, color = if (chosen) CvColors.Pink else CvColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(s.artist, if (s.uses > 1) "${s.uses} videos" else null, if (s.ms > 0) mmss(s.ms) else null).joinToString(" · "), color = CvColors.TextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (chosen) Box(Modifier.width(66.dp).height(36.dp).clip(RoundedCornerShape(18.dp)).background(CvColors.Gradient).clickable(enabled = !getting, onClick = onUse), contentAlignment = Alignment.Center) {
                if (getting) CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp) else Text("Use", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        }
        if (chosen) Row(Modifier.padding(start = 54.dp, top = 3.dp)) { Tool(Icons.Filled.ContentCut, "Choose part", part, onPart); Tool(if (saved) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder, if (saved) "Saved" else "Save", saved, onSave) }
        if (part) bar()
    }

@Composable
private fun Tool(icon: ImageVector, label: String, on: Boolean, onClick: () -> Unit) = Row(Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(horizontal = 9.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
    Icon(icon, null, tint = if (on) CvColors.Pink else CvColors.TextPrimary, modifier = Modifier.size(17.dp)); Text(label, color = if (on) CvColors.Pink else CvColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 6.dp))
}

/** three small bars that move while it plays */
@Composable
private fun Beats() {
    val t = rememberInfiniteTransition(label = "beats")
    Row(Modifier.height(20.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
        listOf(420, 300, 520).forEach { d -> val h by t.animateFloat(.25f, 1f, infiniteRepeatable(tween(d), RepeatMode.Reverse), label = "bar"); Box(Modifier.width(4.dp).fillMaxHeight(h).clip(RoundedCornerShape(2.dp)).background(Color.White)) }
    }
}

/** the whole song as a wave: a tap or a finger sets where it begins in the video */
@Composable
private fun PartBar(s: Sound, from: Long, at: Long, onFrom: (Long, Boolean) -> Unit) {
    val ctx = LocalContext.current; var ms by remember(s.url) { mutableLongStateOf(s.ms) }
    val peaks by produceState<FloatArray?>(null, s.url) { value = runCatching { val f = SoundFiles.get(ctx, s.ref(0)); withContext(Dispatchers.IO) { SoundFiles.lengthMs(f).takeIf { it > 0 }?.let { ms = it }; SoundFiles.peaks(f) } }.getOrNull() }
    val most = (ms - 3000).coerceAtLeast(0); val now = androidx.compose.runtime.rememberUpdatedState(onFrom); val start = androidx.compose.runtime.rememberUpdatedState(from)
    Column(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp)) {
        Text(if (ms <= 3500) "This sound is short: it is used from the beginning." else "In your video it begins at ${mmss(from)}. Slide to change.", color = CvColors.TextSecondary, fontSize = 12.sp)
        if (ms > 3500) Canvas(Modifier.fillMaxWidth().height(58.dp).padding(top = 6.dp).semantics { contentDescription = "Begins at ${mmss(from)}" }
            .pointerInput(ms) { detectTapGestures { o -> now.value((o.x / size.width * ms).toLong().coerceIn(0, most), true) } }
            .pointerInput(ms) { var x = 0f; detectHorizontalDragGestures(onDragStart = { o -> x = o.x }, onDragEnd = { now.value(start.value, true) }) { c, d -> c.consume(); x += d; now.value((x / size.width * ms).toLong().coerceIn(0, most), false) } }
        ) {
            val p = peaks; val n = p?.size ?: 72; val step = size.width / n; val w = step * .62f
            for (i in 0 until n) {
                val h = ((p?.get(i) ?: .14f).coerceIn(.06f, 1f)) * size.height; val t = ms * i / n
                drawRoundRect(if (t < from - ms / n) Color(0x44FFFFFF) else if (t <= at) CvColors.Pink else Color(0xFFCBB7E8), Offset(i * step, (size.height - h) / 2), Size(w, h), CornerRadius(w / 2))
            }
            val x = size.width * from / ms; drawRoundRect(Color.White, Offset(x - 1.5.dp.toPx(), 0f), Size(3.dp.toPx(), size.height), CornerRadius(2.dp.toPx()))
        }
    }
}
