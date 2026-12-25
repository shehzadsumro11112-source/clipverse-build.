package com.clipverse.app.feature.photofx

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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
import com.clipverse.app.feature.glam.FilterStrip
import com.clipverse.app.feature.glam.FilterThumbs
import com.clipverse.app.feature.style.StyleSound
import com.clipverse.app.feature.style.StyleTune
import com.clipverse.app.feature.wish.BigButton
import com.clipverse.app.feature.wish.Chip
import com.clipverse.app.feature.wish.Head
import com.clipverse.app.feature.wish.Small
import com.clipverse.app.feature.wish.rememberResumed
import com.clipverse.app.feature.wish.send
import com.clipverse.app.feature.wish.shareUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Photos that come from the camera or from Photo filters: the page takes them when it opens. */
object PhotoFxDoor { val photos = ArrayList<Bitmap>(); var kind: PhotoFxKind? = null }

/** Photo effects: the photos on top as the finished video, below what can be changed. Works without login; everything is made on the phone. */
@Composable
fun PhotoFxScreen(onBack: () -> Unit, onPost: (Uri) -> Unit, vm: PhotoFxViewModel = viewModel()) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { PhotoFxDoor.kind?.let { vm.choose(it); PhotoFxDoor.kind = null }; PhotoFxDoor.photos.toList().also { PhotoFxDoor.photos.clear() }.forEach { vm.addBitmap(it) } }
    LaunchedEffect(vm.step) { if (vm.withAd) ExportAd.preloadOne(ctx) }
    BackHandler { when (vm.step) { PhotoFxViewModel.Step.EDIT -> onBack(); PhotoFxViewModel.Step.MAKING -> vm.cancel(); PhotoFxViewModel.Step.DONE -> vm.step = PhotoFxViewModel.Step.EDIT } }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF2A0B24), CvColors.Background, CvColors.Background))).statusBarsPadding()) {
        if (vm.step == PhotoFxViewModel.Step.DONE) Done(vm, onPost)
        else Edit(vm, vm.step == PhotoFxViewModel.Step.MAKING, onBack) { val ad = vm.withAd; vm.make(); if (ad) ExportAd.showOne(findActivity(ctx)) }
    }
}

private enum class Part(val label: String) { EFFECT("Effect"), FILTER("Filter"), MUSIC("Music") }

/** the first good moment of a design, drawn once and kept */
private val covers = java.util.concurrent.ConcurrentHashMap<PhotoFxKind, Bitmap>()
@Composable
internal fun rememberFxCover(k: PhotoFxKind): Bitmap? {
    val ctx = LocalContext.current.applicationContext
    val b by produceState(covers[k], k) {
        if (value == null) value = withContext(Dispatchers.Default) { runCatching {
            val r = PhotoFxRenderer(ctx, PhotoFxInput(k, PhotoFxSamples.get(ctx), mark = false), 270); val at = when (k) { PhotoFxKind.FRAMES -> 1.5f; PhotoFxKind.ROSES -> 1.02f; PhotoFxKind.HEARTS -> 1.15f; PhotoFxKind.WALL -> .95f; PhotoFxKind.GARDEN -> 3.2f }
            Bitmap.createBitmap(270, 480, Bitmap.Config.ARGB_8888).also { r.draw(android.graphics.Canvas(it), at); r.release(); covers[k] = it }
        }.getOrNull() }
    }
    return b
}

@Composable
private fun Edit(vm: PhotoFxViewModel, making: Boolean, onBack: () -> Unit, onMake: () -> Unit) {
    val ctx = LocalContext.current
    var sound by rememberSaveable { mutableStateOf(true) }; var part by rememberSaveable { mutableStateOf(Part.EFFECT) }
    val many = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(PhotoFxViewModel.MAX)) { vm.add(it) }
    fun pick() = many.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    val thumbs = remember { FilterThumbs() }; val first = vm.photos.firstOrNull()?.id
    LaunchedEffect(part, first) { if (part == Part.FILTER) thumbs.update(ctx, vm.original()) }

    Column(Modifier.fillMaxSize()) {
        Head("Photo effects", { if (making) vm.cancel() else onBack() }) {
            Box(Modifier.size(44.dp).clip(CircleShape).clickable { sound = !sound }, contentAlignment = Alignment.Center) { Icon(if (sound) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff, if (sound) "Sound off" else "Sound on", tint = Color.White) }
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 4.dp), contentAlignment = Alignment.Center) {
            LivePreview(vm, sound && !making, !making, Modifier.aspectRatio(9f / 16f).clip(RoundedCornerShape(18.dp)).border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(18.dp)))
            if (vm.photos.isEmpty()) Text("Example", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 30.dp).clip(RoundedCornerShape(50)).background(Color(0xB3000000)).padding(horizontal = 10.dp, vertical = 4.dp))
        }
        vm.problem?.let { Text(it, color = CvColors.Error, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp)) }
        // the photos
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (vm.photos.size < PhotoFxViewModel.MAX) Row(Modifier.height(62.dp).clip(RoundedCornerShape(14.dp)).background(if (vm.photos.isEmpty()) CvColors.Gradient else androidx.compose.ui.graphics.SolidColor(Color(0xFF2A1F40))).clickable { pick() }.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.AddAPhoto, "Add photos", tint = Color.White, modifier = Modifier.size(24.dp))
                if (vm.photos.size < 3) Column(Modifier.padding(start = 10.dp)) { Text(if (vm.photos.isEmpty()) "Add your photos" else "Add more", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold); if (vm.photos.isEmpty()) Text("1 to ${PhotoFxViewModel.MAX}. They stay on your phone.", color = Color(0xE6FFFFFF), fontSize = 12.sp) }
            }
            vm.photos.forEachIndexed { i, p ->
                Box(Modifier.width(46.dp).height(62.dp)) {
                    Image(p.bitmap.asImageBitmap(), "Photo ${i + 1}", Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)).clickable { vm.first(p.id) }, contentScale = ContentScale.Crop)
                    Box(Modifier.align(Alignment.TopEnd).size(24.dp).clip(CircleShape).background(Color(0xB3000000)).clickable { vm.remove(p.id) }, contentAlignment = Alignment.Center) { Icon(Icons.Filled.Close, "Remove photo ${i + 1}", tint = Color.White, modifier = Modifier.size(15.dp)) }
                }
            }
            if (vm.loading) CircularProgressIndicator(Modifier.size(24.dp), color = Color.White, strokeWidth = 2.5.dp)
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Part.entries.forEach { p -> val on = p == part
                Text(p.label, color = if (on) Color.White else Color(0xAAFFFFFF), fontSize = 14.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(if (on) Color(0x33FFFFFF) else Color.Transparent).clickable { part = p }.semantics { selected = on }.padding(horizontal = 14.dp, vertical = 7.dp)) }
        }
        Box(Modifier.fillMaxWidth().height(118.dp).padding(top = 8.dp)) {
            when (part) {
                Part.EFFECT -> Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PhotoFxKind.entries.forEach { k -> val on = vm.kind == k
                        Column(Modifier.width(78.dp).clickable { vm.choose(k) }.semantics { contentDescription = k.label; selected = on }, horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.size(78.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xFF2B1C33)).border(if (on) 3.dp else 0.dp, if (on) CvColors.Pink else Color.Transparent, RoundedCornerShape(16.dp))) { rememberFxCover(k)?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize().padding(if (on) 3.dp else 0.dp).clip(RoundedCornerShape(13.dp)), contentScale = ContentScale.Crop) } }
                            Text(k.label, color = if (on) Color.White else Color(0xCCFFFFFF), fontSize = 11.sp, lineHeight = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
                Part.FILTER -> FilterStrip(vm.filter, { vm.choose(it) }, thumbs)
                Part.MUSIC -> Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { StyleTune.entries.forEach { t -> Chip(if (t == StyleTune.NONE) t.label else "♪ ${t.label}", vm.tune == t) { vm.music(t); sound = true } } }
            }
        }
        BigButton(if (vm.photos.isEmpty()) "Add photos" else "Make video", if (vm.photos.isEmpty()) Icons.Filled.AddAPhoto else Icons.Filled.AutoAwesome, CvColors.Gradient, Modifier.navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 10.dp)) { if (vm.photos.isEmpty()) pick() else onMake() }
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

/** the video itself, drawn live, with its music */
@Composable
private fun LivePreview(vm: PhotoFxViewModel, sound: Boolean, moving: Boolean, modifier: Modifier) {
    val ctx = LocalContext.current.applicationContext; val scope = rememberCoroutineScope(); val kind = vm.kind; val photos = vm.photos
    var renderer by remember { mutableStateOf<PhotoFxRenderer?>(null) }
    LaunchedEffect(kind, photos) {
        if (renderer != null) delay(120)
        val next = withContext(Dispatchers.Default) { runCatching { PhotoFxRenderer(ctx, vm.input(ctx), 540) }.getOrNull() } ?: return@LaunchedEffect
        val old = renderer; renderer = next; if (old != null) scope.launch { delay(300); old.release() }
    }
    DisposableEffect(Unit) { onDispose { renderer?.release() } }
    val music = remember(vm.tune) { vm.tune.asset?.let { a -> runCatching { MediaPlayer().apply { ctx.assets.openFd(a).use { setDataSource(it.fileDescriptor, it.startOffset, it.length) }; prepare(); setVolume(.85f, .85f) } }.getOrNull() } }
    DisposableEffect(music) { onDispose { runCatching { music?.release() } } }
    val resumed = rememberResumed(); val loud by rememberUpdatedState(sound && resumed)
    LaunchedEffect(music, sound, resumed) { if (!(sound && resumed)) runCatching { music?.pause() } }
    var t by remember { mutableFloatStateOf(0f) }
    // the end card is not needed here
    val total by rememberUpdatedState(renderer?.plan?.end ?: 10f); val run = renderer != null && moving && resumed
    LaunchedEffect(run, music, kind) {
        if (!run) return@LaunchedEffect
        var begin = -1L; var playing = false; var last = 0L; var loops = 0
        while (true) withFrameNanos { now ->
            if (begin < 0 || now - begin > total * 1e9f) { begin = now; playing = false; loops = 0 }
            val s = (now - begin) / 1e9f; val loop = if (s < StyleSound.LOOP_TO) 0 else 1 + ((s - StyleSound.LOOP_TO) / (StyleSound.LOOP_TO - StyleSound.LOOP_FROM)).toInt()
            if (!playing || loop != loops || (loud && runCatching { music?.isPlaying == false }.getOrDefault(false) && s < total - .5f)) { playing = true; loops = loop; if (loud) runCatching { music?.seekTo((StyleSound.place(s) * 1000).toInt()); music?.start() } }
            if (now - last > 30_000_000L) { last = now; t = s.coerceAtMost(total - .001f) }
        }
    }
    Box(modifier.background(Color(0xFF2B1C33)), contentAlignment = Alignment.Center) {
        val r = renderer
        if (r == null) rememberFxCover(kind)?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        else Canvas(Modifier.fillMaxSize()) { val at = t; drawIntoCanvas { r.draw(it.nativeCanvas, at, size.width, size.height) } }
    }
}

@Composable
private fun Done(vm: PhotoFxViewModel, onPost: (Uri) -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val file = vm.file ?: return; val resumed = rememberResumed()
    val player = remember(file) { ExoPlayer.Builder(ctx).build().apply { setMediaItem(MediaItem.fromUri(Uri.fromFile(file))); repeatMode = Player.REPEAT_MODE_ONE; prepare() } }
    DisposableEffect(player) { onDispose { player.release() } }
    LaunchedEffect(player, resumed) { player.playWhenReady = resumed }
    Column(Modifier.fillMaxSize()) {
        Head("Your video is ready 🎉", { vm.step = PhotoFxViewModel.Step.EDIT })
        Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
            AndroidView(modifier = Modifier.aspectRatio(9f / 16f).clip(RoundedCornerShape(18.dp)), factory = { c -> (LayoutInflater.from(c).inflate(R.layout.editor_player, null) as PlayerView).apply { this.player = player } }, onRelease = { it.player = null })
        }
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            BigButton("Post on ClipVerse", Icons.Filled.Public, CvColors.Gradient) { onPost(shareUri(ctx, file)) }
            val text = "Made with ClipVerse, free: https://clipverse.click"
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Small("WhatsApp", Icons.Filled.Share, Modifier.weight(1.2f)) { if (!send(ctx, file, text, "com.whatsapp") && !send(ctx, file, text, "com.whatsapp.w4b")) send(ctx, file, text, null) }
                Small("Share", Icons.Filled.Share, Modifier.weight(1f)) { send(ctx, file, text, null) }
                Small(if (vm.saved) "Saved" else "Save", if (vm.saved) Icons.Filled.Check else Icons.Filled.Download, Modifier.weight(1f)) {
                    if (!vm.saved) scope.launch { val ok = vm.save(); Toast.makeText(ctx, if (!ok) "Could not save the video" else if (android.os.Build.VERSION.SDK_INT >= 29) "Saved in your gallery (Movies/ClipVerse)" else "Saved in the phone's ClipVerse folder. To keep it in the gallery, use Share.", Toast.LENGTH_LONG).show() }
                }
            }
            Text("Try another effect", color = CvColors.TextSecondary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).clickable { vm.step = PhotoFxViewModel.Step.EDIT }.padding(vertical = 10.dp))
        }
    }
}
