package com.clipverse.app.feature.style

import android.graphics.Bitmap
import android.media.MediaPlayer
import android.net.Uri
import android.view.LayoutInflater
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.clipverse.app.R
import com.clipverse.app.core.ads.ExportAd
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.core.util.findActivity
import com.clipverse.app.feature.wish.BigButton
import com.clipverse.app.feature.wish.Chip
import com.clipverse.app.feature.wish.Head
import com.clipverse.app.feature.wish.Label
import com.clipverse.app.feature.wish.NameField
import com.clipverse.app.feature.wish.Small
import com.clipverse.app.feature.wish.rememberResumed
import com.clipverse.app.feature.wish.send
import com.clipverse.app.feature.wish.shareUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Mehndi & Style videos: choose a kind, add photos, done. Works without login; everything is made on the phone. */
@Composable
fun StyleScreen(start: String?, onBack: () -> Unit, onPost: (Uri) -> Unit, vm: StyleViewModel = viewModel()) {
    val ctx = LocalContext.current
    var used by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(start) { if (!used) { used = true; StyleKind.entries.firstOrNull { it.name.equals(start, true) }?.let { vm.choose(it) } } }
    LaunchedEffect(vm.step) { if (vm.withAd) ExportAd.preloadOne(ctx) }
    BackHandler { when (vm.step) { StyleViewModel.Step.PICK -> onBack(); StyleViewModel.Step.EDIT -> vm.step = StyleViewModel.Step.PICK; StyleViewModel.Step.MAKING -> vm.cancel(); StyleViewModel.Step.DONE -> vm.step = StyleViewModel.Step.EDIT } }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF2A0B24), CvColors.Background, CvColors.Background))).statusBarsPadding()) {
        when (vm.step) {
            StyleViewModel.Step.PICK -> Pick(vm, onBack)
            StyleViewModel.Step.EDIT, StyleViewModel.Step.MAKING -> Edit(vm, vm.step == StyleViewModel.Step.MAKING) { val ad = vm.withAd; vm.make(); if (ad) ExportAd.showOne(findActivity(ctx)) }
            StyleViewModel.Step.DONE -> Done(vm, onPost)
        }
    }
}

/** the first picture of a kind, drawn once and kept */
private val covers = java.util.concurrent.ConcurrentHashMap<String, Bitmap>()
@Composable
internal fun rememberCover(k: StyleKind, palette: Int = 0): Bitmap? {
    val ctx = LocalContext.current.applicationContext
    val b by produceState(covers["$k$palette"], k, palette) {
        if (value == null) value = withContext(Dispatchers.Default) { runCatching { val r = StyleRenderer(ctx, StyleInput(k, palette, photos = StyleSamples.of(k), mark = false), 360); Bitmap.createBitmap(360, 640, Bitmap.Config.ARGB_8888).also { r.draw(android.graphics.Canvas(it), 0f); r.release(); covers["$k$palette"] = it } }.getOrNull() }
    }
    return b
}

@Composable
private fun Pick(vm: StyleViewModel, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Head("Style videos", onBack)
        Text("Your photos become a video with music. Free, ready in seconds.", color = CvColors.TextSecondary, fontSize = 14.sp, modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 12.dp))
        LazyVerticalGrid(GridCells.Fixed(2), Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            items(StyleKind.entries, key = { it.name }) { k ->
                Column(Modifier.clickable { vm.choose(k) }) {
                    Box(Modifier.fillMaxWidth().aspectRatio(9f / 16f).clip(RoundedCornerShape(18.dp)).background(Color(0xFF2B1C33))) { rememberCover(k)?.let { Image(it.asImageBitmap(), k.label, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
                    Text(k.label, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.padding(top = 8.dp, start = 4.dp))
                    Text(k.sub, color = CvColors.TextSecondary, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 2, modifier = Modifier.padding(start = 4.dp, end = 4.dp))
                }
            }
        }
    }
}

@Composable
private fun Edit(vm: StyleViewModel, making: Boolean, onMake: () -> Unit) {
    val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val screen = LocalConfiguration.current.screenHeightDp
    var sound by rememberSaveable { mutableStateOf(true) }
    var missing by remember { mutableStateOf(false) }
    val many = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { missing = false; vm.add(it) }
    fun pick() = many.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))

    Column(Modifier.fillMaxSize().imePadding()) {
        Head(vm.kind.label, { if (making) vm.cancel() else vm.step = StyleViewModel.Step.PICK }) {
            Box(Modifier.size(44.dp).clip(CircleShape).clickable { sound = !sound }, contentAlignment = Alignment.Center) { Icon(if (sound) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff, if (sound) "Sound off" else "Sound on", tint = Color.White) }
        }
        Box(Modifier.fillMaxWidth().height((if (typing) screen * .24f else screen * .44f).dp).padding(vertical = 4.dp), contentAlignment = Alignment.Center) {
            LivePreview(vm, still = typing, sound = sound && !making && !typing, moving = !making, Modifier.aspectRatio(9f / 16f).clip(RoundedCornerShape(16.dp)).border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(16.dp)))
            if (!vm.enough) Text("Example", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 26.dp).clip(RoundedCornerShape(50)).background(Color(0xB3000000)).padding(horizontal = 10.dp, vertical = 4.dp))
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Spacer(Modifier.height(2.dp))
            vm.problem?.let { Text(it, color = CvColors.Error, fontSize = 14.sp) }
            // photos
            if (vm.photos.size < vm.kind.max) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (vm.photos.isEmpty()) CvColors.Gradient else androidx.compose.ui.graphics.SolidColor(Color(0xFF2A1F40))).clickable { pick() }.padding(horizontal = 16.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.AddAPhoto, null, tint = Color.White, modifier = Modifier.size(24.dp)); Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (vm.photos.isEmpty()) "Add your photos" else "Add more photos", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text(if (vm.kind == StyleKind.GLOW) "First the before photo, then the after photo" else "Up to ${vm.kind.max}. They stay on your phone.", color = Color(0xE6FFFFFF), fontSize = 12.sp)
                }
                if (vm.loading) CircularProgressIndicator(Modifier.size(22.dp), color = Color.White, strokeWidth = 2.5.dp)
            }
            if (missing) Text(if (vm.kind == StyleKind.GLOW) "Add a before photo and an after photo first" else "Add a photo first", color = CvColors.Error, fontSize = 13.sp)
            if (vm.odd && vm.photos.isNotEmpty()) Text("One photo has no partner yet. Add its after photo, or it will be left out.", color = Color(0xFFFFC46A), fontSize = 13.sp)
            vm.photos.forEachIndexed { i, p -> PhotoRow(vm, i, p) }

            NameField("Title", vm.title, vm.kind.title, vm::setTitleText)
            if (vm.kind == StyleKind.RECIPE) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { NameField("Time", vm.time, "45 min", vm::setTimeText, Modifier.weight(1f)); NameField("Serves", vm.serves, "4 people", vm::setServesText, Modifier.weight(1f)) }
                OutlinedTextField(vm.ingredients, vm::setIngredientsText, label = { Text("Ingredients, one per line (optional)") }, minLines = 3, maxLines = 8, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White, focusedBorderColor = CvColors.Pink, unfocusedBorderColor = Color(0xFF45365F), focusedLabelColor = CvColors.Pink, unfocusedLabelColor = CvColors.TextSecondary, cursorColor = CvColors.Pink))
            }
            NameField("Last line", vm.last, vm.kind.last, vm::setLastText)
            NameField("Your name", vm.by, "@yourname (optional)", vm::setByText)
            Label("Colour")
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                vm.kind.palettes.forEachIndexed { i, c ->
                    Row(Modifier.clip(RoundedCornerShape(50)).background(Color(0xFF241A38)).border(2.dp, if (vm.palette == i) CvColors.Pink else Color.Transparent, RoundedCornerShape(50)).clickable { vm.palette = i }.padding(start = 7.dp, end = 14.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(26.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Color(c.back[1]), Color(c.accent))))); Text(c.name, color = Color.White, fontSize = 14.sp, modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
            Label("Music")
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { StyleTune.entries.forEach { t -> Chip(if (t == StyleTune.NONE) t.label else "♪ ${t.label}", vm.tune == t) { vm.tune = t; sound = true } } }
            Spacer(Modifier.height(10.dp))
        }
        val fm = LocalFocusManager.current
        BigButton("Make video", Icons.Filled.AutoAwesome, CvColors.Gradient, Modifier.padding(horizontal = 16.dp, vertical = 10.dp).then(if (typing) Modifier else Modifier.navigationBarsPadding())) { if (!vm.enough) { missing = true; pick() } else { fm.clearFocus(); onMake() } }
    }
    if (making) Box(Modifier.fillMaxSize().background(Color(0xF20B0614)).clickable(enabled = false) {}, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(136.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(progress = { 1f }, Modifier.fillMaxSize(), color = Color(0xFF33244D), strokeWidth = 10.dp); CircularProgressIndicator(progress = { vm.progress / 100f }, Modifier.fillMaxSize(), color = CvColors.Pink, strokeWidth = 10.dp)
                Text("${vm.progress}%", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold)
            }
            Text("Making your video", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 22.dp))
            Text("Keep ClipVerse open", color = CvColors.TextSecondary, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp, bottom = 20.dp))
            Text("Cancel", color = CvColors.TextSecondary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clip(RoundedCornerShape(50)).clickable { vm.cancel() }.padding(horizontal = 22.dp, vertical = 10.dp))
        }
    }
}

@Composable
private fun PhotoRow(vm: StyleViewModel, i: Int, p: StylePhoto) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF1E1530)).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(62.dp).height(78.dp).clip(RoundedCornerShape(10.dp))) {
            Image(p.bitmap.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Text(vm.kind.label(i), color = Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, textAlign = TextAlign.Center, modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0xA6000000)).padding(vertical = 2.dp))
        }
        Spacer(Modifier.width(10.dp))
        // short words: the label must stay on one line on narrow phones
        val what = when (vm.kind) { StyleKind.RECIPE -> "What to do here"; StyleKind.OUTFIT -> "Name (optional)"; StyleKind.GLOW -> if (i % 2 == 1) "Text (optional)" else null; StyleKind.MEHNDI -> "Text (optional)" }
        Box(Modifier.weight(1f)) { if (what != null) NameField(what, p.text, "", { vm.write(p.id, it) }, lines = 2) else Text("Before", color = CvColors.TextSecondary, fontSize = 14.sp) }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Tap(Icons.Filled.KeyboardArrowUp, "Move up", i > 0) { vm.move(p.id, -1) }; Tap(Icons.Filled.KeyboardArrowDown, "Move down", i < vm.photos.lastIndex) { vm.move(p.id, 1) }
        }
        Tap(Icons.Filled.Close, "Remove photo", true) { vm.remove(p.id) }
    }
}
@Composable
private fun Tap(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, on: Boolean, onClick: () -> Unit) = Box(Modifier.size(38.dp).clip(CircleShape).clickable(enabled = on, onClick = onClick), contentAlignment = Alignment.Center) { Icon(icon, label, tint = if (on) CvColors.TextSecondary else Color(0x33FFFFFF), modifier = Modifier.size(24.dp)) }

/** the video itself, drawn live, with its music */
@Composable
private fun LivePreview(vm: StyleViewModel, still: Boolean, sound: Boolean, moving: Boolean, modifier: Modifier) {
    val ctx = LocalContext.current.applicationContext; val input = vm.input(); val scope = rememberCoroutineScope()
    var renderer by remember { mutableStateOf<StyleRenderer?>(null) }
    LaunchedEffect(input) {
        if (renderer != null) delay(220)
        val next = withContext(Dispatchers.Default) { runCatching { StyleRenderer(ctx, input, 540) }.getOrNull() } ?: return@LaunchedEffect
        val old = renderer; renderer = next; if (old != null) scope.launch { delay(300); old.release() }
    }
    DisposableEffect(Unit) { onDispose { renderer?.release() } }
    val music = remember(vm.tune) { vm.tune.asset?.let { a -> runCatching { MediaPlayer().apply { ctx.assets.openFd(a).use { setDataSource(it.fileDescriptor, it.startOffset, it.length) }; prepare(); setVolume(.85f, .85f) } }.getOrNull() } }
    DisposableEffect(music) { onDispose { runCatching { music?.release() } } }
    val resumed = rememberResumed(); val loud by rememberUpdatedState(sound && resumed)
    LaunchedEffect(music, sound, resumed) { if (!(sound && resumed)) runCatching { music?.pause() } }
    var t by remember { mutableFloatStateOf(0f) }
    val total by rememberUpdatedState(renderer?.total ?: 10f); val run = renderer != null && !still && moving && resumed
    LaunchedEffect(run, music, vm.kind) {
        if (!run) return@LaunchedEffect
        var begin = -1L; var playing = false; var last = 0L; var loops = 0
        while (true) withFrameNanos { now ->
            if (begin < 0 || now - begin > (total + .6f) * 1e9f) { begin = now; playing = false; loops = 0 }
            val s = (now - begin) / 1e9f; val loop = if (s < StyleSound.LOOP_TO) 0 else 1 + ((s - StyleSound.LOOP_TO) / (StyleSound.LOOP_TO - StyleSound.LOOP_FROM)).toInt()
            if (s >= total) runCatching { if (music?.isPlaying == true) music.pause() }
            else if (!playing || loop != loops || (loud && runCatching { music?.isPlaying == false }.getOrDefault(false) && s < total - .5f)) { playing = true; loops = loop; if (loud) runCatching { music?.seekTo((StyleSound.place(s) * 1000).toInt()); music?.start() } }
            if (now - last > 30_000_000L) { last = now; t = s.coerceAtMost(total) }
        }
    }
    Box(modifier.background(Color(0xFF2B1C33)), contentAlignment = Alignment.Center) {
        val r = renderer
        if (r == null) rememberCover(vm.kind, vm.palette)?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        else Canvas(Modifier.fillMaxSize()) { val at = if (still) 0f else t; drawIntoCanvas { r.draw(it.nativeCanvas, at, size.width, size.height) } }
    }
}

@Composable
private fun Done(vm: StyleViewModel, onPost: (Uri) -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val file = vm.file ?: return; val resumed = rememberResumed()
    val player = remember(file) { ExoPlayer.Builder(ctx).build().apply { setMediaItem(MediaItem.fromUri(Uri.fromFile(file))); repeatMode = Player.REPEAT_MODE_ONE; prepare() } }
    DisposableEffect(player) { onDispose { player.release() } }
    LaunchedEffect(player, resumed) { player.playWhenReady = resumed }
    Column(Modifier.fillMaxSize()) {
        Head("Your video is ready 🎉", { vm.step = StyleViewModel.Step.EDIT })
        Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
            AndroidView(modifier = Modifier.aspectRatio(9f / 16f).clip(RoundedCornerShape(18.dp)), factory = { c -> (LayoutInflater.from(c).inflate(R.layout.editor_player, null) as PlayerView).apply { this.player = player } }, onRelease = { it.player = null })
        }
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            BigButton("Post on ClipVerse", Icons.Filled.Public, CvColors.Gradient) { onPost(shareUri(ctx, file)) }
            val text = "${vm.title.trim()}\n\nMade with ClipVerse, free: https://clipverse.click"
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Small("WhatsApp", Icons.Filled.Share, Modifier.weight(1.2f)) { if (!send(ctx, file, text, "com.whatsapp") && !send(ctx, file, text, "com.whatsapp.w4b")) send(ctx, file, text, null) }
                Small("Share", Icons.Filled.Share, Modifier.weight(1f)) { send(ctx, file, text, null) }
                Small(if (vm.saved) "Saved" else "Save", if (vm.saved) Icons.Filled.Check else Icons.Filled.Download, Modifier.weight(1f)) {
                    if (!vm.saved) scope.launch { val ok = vm.save(); Toast.makeText(ctx, if (!ok) "Could not save the video" else if (android.os.Build.VERSION.SDK_INT >= 29) "Saved in your gallery (Movies/ClipVerse)" else "Saved in the phone's ClipVerse folder. To keep it in the gallery, use Share.", Toast.LENGTH_LONG).show() }
                }
            }
            Text("Make another one", color = CvColors.TextSecondary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).clickable { vm.fresh() }.padding(vertical = 10.dp))
        }
    }
}

/** The way to the style videos on Home, in Edit and on the Upload page. */
@Composable
fun StyleBanner(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val small = LocalConfiguration.current.screenWidthDp < 350
    Row(modifier.fillMaxWidth().height(148.dp).clip(RoundedCornerShape(22.dp)).background(Brush.linearGradient(listOf(Color(0xFF7A1244), Color(0xFFC92F6E), Color(0xFFF07A5A)))).clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(start = if (small) 14.dp else 18.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("💃 Style videos", color = Color.White, fontSize = if (small) 15.sp else 17.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
            Text("Mehndi, outfits, before & after, recipes: from your photos", color = Color.White.copy(alpha = .92f), fontSize = 12.5.sp, lineHeight = 16.sp, maxLines = 3)
            Text("Make one", color = Color(0xFFB01E58), fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 3.dp).clip(RoundedCornerShape(50)).background(Color.White).padding(horizontal = 14.dp, vertical = 6.dp))
        }
        val cards = if (small) listOf(StyleKind.MEHNDI, StyleKind.GLOW) else listOf(StyleKind.MEHNDI, StyleKind.OUTFIT, StyleKind.GLOW)
        Box(Modifier.width(if (small) 112.dp else 152.dp).fillMaxHeight()) {
            cards.forEachIndexed { i, k -> Box(Modifier.align(Alignment.Center).offset(x = ((i - (cards.size - 1) / 2f) * 38).dp, y = (if (i == 1 && !small) 0 else 8).dp).rotate((i - (cards.size - 1) / 2f) * 9f).width(66.dp).aspectRatio(9f / 16f).clip(RoundedCornerShape(9.dp)).background(Color(0x66000000)).border(1.5.dp, Color.White.copy(alpha = .85f), RoundedCornerShape(9.dp))) { rememberCover(k)?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } } }
        }
    }
}
