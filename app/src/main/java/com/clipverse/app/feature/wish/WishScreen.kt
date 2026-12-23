package com.clipverse.app.feature.wish

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PlayArrow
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.clipverse.app.R
import com.clipverse.app.core.ads.ExportAd
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.core.util.findActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Wish videos: choose a design, write the friend's name, send the video. Works without login; everything is made on the phone.
 * [start] = a design from a link (https://v.clipverse.click/w/<design>).
 */
@Composable
fun WishScreen(start: String?, onBack: () -> Unit, onPost: (Uri) -> Unit, vm: WishViewModel = viewModel()) {
    val ctx = LocalContext.current
    var linkUsed by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(start) { if (!linkUsed) { linkUsed = true; WishDesigns.byId(start)?.let { vm.choose(it); vm.step = WishViewModel.Step.EDIT } } }
    LaunchedEffect(vm.step) { if (vm.withAd) ExportAd.preloadOne(ctx) }
    BackHandler {
        when (vm.step) {
            WishViewModel.Step.PICK -> onBack()
            WishViewModel.Step.EDIT -> vm.step = WishViewModel.Step.PICK
            WishViewModel.Step.MAKING -> vm.cancel()
            WishViewModel.Step.DONE -> vm.step = WishViewModel.Step.EDIT
        }
    }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF1A0B2E), CvColors.Background, CvColors.Background))).statusBarsPadding()) {
        when (vm.step) {
            WishViewModel.Step.PICK -> Pick(vm, onBack)
            WishViewModel.Step.EDIT, WishViewModel.Step.MAKING -> Edit(vm, making = vm.step == WishViewModel.Step.MAKING) {
                val ad = vm.withAd
                vm.make()
                // the ad fills the time in which the video is made; nobody waits for an ad, and the first video has none
                if (ad) ExportAd.showOne(findActivity(ctx))
            }
            WishViewModel.Step.DONE -> Done(vm, onPost)
        }
    }
}

// ------------------------------------------------------------------------------------------------ 1. choose

@Composable
private fun Head(title: String, onBack: () -> Unit, right: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().height(54.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White)
        }
        Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 4.dp))
        right()
    }
}

@Composable
private fun Chip(text: String, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Text(
        text, color = if (on) Color.White else CvColors.TextSecondary, fontSize = 14.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1, softWrap = false,
        modifier = modifier.clip(RoundedCornerShape(50)).then(if (on) Modifier.background(CvColors.Gradient) else Modifier.background(Color(0xFF241A38)))
            .clickable(onClick = onClick).padding(horizontal = 15.dp, vertical = 9.dp)
    )
}

@Composable
private fun NameField(label: String, value: String, hint: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, error: Boolean = false, lines: Int = 1, focus: FocusRequester? = null) {
    val fm = LocalFocusManager.current
    OutlinedTextField(
        value = value, onValueChange = { onChange(it.replace('\n', ' ')) },
        label = { Text(label) }, placeholder = { Text(hint, color = CvColors.TextSecondary.copy(alpha = .6f)) },
        isError = error, singleLine = lines == 1, maxLines = lines, shape = RoundedCornerShape(16.dp),
        textStyle = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Color.White),
        keyboardOptions = KeyboardOptions(capitalization = if (lines == 1) KeyboardCapitalization.Words else KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { fm.clearFocus() }),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = CvColors.Pink, unfocusedBorderColor = Color(0xFF45365F), focusedLabelColor = CvColors.Pink, unfocusedLabelColor = CvColors.TextSecondary,
            cursorColor = CvColors.Pink, focusedContainerColor = Color(0x33120A20), unfocusedContainerColor = Color(0x33120A20), errorBorderColor = CvColors.Error, errorLabelColor = CvColors.Error
        ),
        modifier = modifier.fillMaxWidth().then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
    )
}

@Composable
private fun Pick(vm: WishViewModel, onBack: () -> Unit) {
    val all = remember { WishDesigns.occasions() }
    var filter by rememberSaveable { mutableStateOf<String?>(null) }
    val list = remember(filter) { all.filter { filter == null || it.name == filter }.flatMap { o -> WishDesigns.all.filter { it.occasion == o } } }
    Column(Modifier.fillMaxSize()) {
        Head("Wish videos", onBack)
        Text("Your friend's name in a beautiful video. Free, ready in seconds.", color = CvColors.TextSecondary, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 18.dp))
        NameField("Friend's name", vm.to, "Write the name, see it in every design", vm::name, Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("All", filter == null) { filter = null }
            all.forEach { o -> Chip("${o.emoji} ${o.label}", filter == o.name) { filter = o.name } }
        }
        LazyVerticalGrid(
            GridCells.Fixed(2), Modifier.weight(1f).imePadding(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            items(list, key = { it.id }) { d ->
                Column(Modifier.clickable { vm.choose(d); vm.step = WishViewModel.Step.EDIT }) {
                    Box(Modifier.fillMaxWidth().aspectRatio(9f / 16f).clip(RoundedCornerShape(18.dp)).background(Color(0xFF241A38))) {
                        WishPoster(d, vm.to, vm.lang, Modifier.fillMaxSize())
                        Box(Modifier.align(Alignment.BottomEnd).padding(9.dp).size(34.dp).clip(CircleShape).background(Color(0x8C000000)), contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(22.dp))
                        }
                    }
                    Text(d.name, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.padding(top = 8.dp, start = 4.dp))
                    Text(d.occasion.label, color = CvColors.TextSecondary, fontSize = 12.sp, maxLines = 1, modifier = Modifier.padding(start = 4.dp))
                }
            }
        }
    }
}

/** two pictures at a time, so typing stays smooth */
@OptIn(ExperimentalCoroutinesApi::class)
private val posterPool = Dispatchers.Default.limitedParallelism(2)

fun posterAsset(id: String) = "file:///android_asset/wish/posters/$id.webp"

/** The cover of a design; as soon as a name is written it is drawn again with that name. */
@Composable
fun WishPoster(d: WishDesign, name: String, lang: WishLang, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current.applicationContext
    val live by produceState<Bitmap?>(null, d.id, name, lang) {
        if (name.isBlank() && lang == WishLang.EN) { value = null; return@produceState }
        delay(320)
        value = withContext(posterPool) {
            runCatching {
                val inp = WishInput(d, name.trim().ifBlank { d.sample }, "", d.occasion.messages(lang).first(), lang, null, mark = false)
                Bitmap.createBitmap(360, 640, Bitmap.Config.ARGB_8888).also { b -> WishRenderer(ctx, inp, 360, withEnd = false).run { draw(android.graphics.Canvas(b), WishTime.POSTER); release() } }
            }.getOrNull()
        }
    }
    Box(modifier) {
        AsyncImage(posterAsset(d.id), d.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        live?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}

// ------------------------------------------------------------------------------------------------ 2. write

@Composable
private fun Edit(vm: WishViewModel, making: Boolean, onMake: () -> Unit) {
    val ctx = LocalContext.current
    val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val screen = LocalConfiguration.current.screenHeightDp
    var sound by rememberSaveable { mutableStateOf(true) }
    var missing by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    var crop by remember { mutableStateOf<Uri?>(null) }
    var writing by rememberSaveable { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let { u -> crop = u } }

    Column(Modifier.fillMaxSize().imePadding()) {
        Head(vm.design.name, { if (making) vm.cancel() else vm.step = WishViewModel.Step.PICK }) {
            Box(Modifier.size(44.dp).clip(CircleShape).clickable { sound = !sound }, contentAlignment = Alignment.Center) {
                Icon(if (sound) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff, if (sound) "Sound off" else "Sound on", tint = Color.White)
            }
        }
        Box(Modifier.fillMaxWidth().height((if (typing) screen * .27f else screen * .46f).dp).padding(vertical = 4.dp), contentAlignment = Alignment.Center) {
            LivePreview(vm, still = typing, sound = sound && !making && !typing, moving = !making, Modifier.aspectRatio(9f / 16f).clip(RoundedCornerShape(16.dp)).border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(16.dp)))
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Spacer(Modifier.height(2.dp))          // room for the small label on the frame of the first field
            vm.problem?.let { Text(it, color = CvColors.Error, fontSize = 14.sp) }
            NameField(if (vm.design.occasion == WishOccasion.WEDDING) "Names of the couple" else "Friend's name", vm.to, vm.design.occasion.nameHint, { missing = false; vm.name(it) }, error = missing, focus = focus)
            if (missing) Text("Write the name first", color = CvColors.Error, fontSize = 13.sp)

            // photo
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF1E1530)).clickable { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(46.dp).clip(CircleShape).background(CvColors.Gradient), contentAlignment = Alignment.Center) {
                    val p = vm.photo
                    if (p != null) Image(p.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Icon(Icons.Filled.AddAPhoto, null, tint = Color.White, modifier = Modifier.size(22.dp))
                }
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(if (vm.photo == null) "Add a photo" else "Change the photo", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(if (vm.photo == null) "Optional. It stays on your phone." else "Looks great!", color = CvColors.TextSecondary, fontSize = 12.sp)
                }
                if (vm.photo != null) Box(Modifier.size(40.dp).clip(CircleShape).clickable { vm.photo = null }, contentAlignment = Alignment.Center) { Icon(Icons.Filled.Close, "Remove photo", tint = CvColors.TextSecondary) }
            }

            Label("Message")
            val ready = vm.design.occasion.messages(vm.lang)
            ready.forEach { m ->
                val on = !writing && vm.message == m
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (on) Color(0xFF3A1F57) else Color(0xFF1E1530)).border(1.dp, if (on) CvColors.Pink else Color.Transparent, RoundedCornerShape(14.dp))
                    .clickable { writing = false; vm.own = m }.padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(m, color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    if (on) Icon(Icons.Filled.Check, null, tint = CvColors.Pink, modifier = Modifier.size(18.dp))
                }
            }
            if (writing) NameField("Your own message", vm.own.orEmpty(), "Write something from the heart", { vm.own = it.take(110) }, lines = 3)
            else Text("✍️  Write my own", color = CvColors.Pink, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { writing = true; vm.own = "" }.padding(vertical = 6.dp, horizontal = 4.dp))

            NameField("Your name", vm.from, "Shown at the end: From ...", vm::sender)

            Label("Language")
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { WishLang.entries.forEach { l -> Chip(l.label, vm.lang == l) { vm.language(l) } } }
            Label("Music")
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { WishTune.entries.forEach { t -> Chip(if (t == WishTune.NONE) t.label else "♪ ${t.label}", vm.tune == t) { vm.music(t); sound = true } } }
            Label("Design")
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                remember { WishDesigns.occasions().flatMap { o -> WishDesigns.all.filter { it.occasion == o } } }.forEach { d ->
                    AsyncImage(posterAsset(d.id), d.name, Modifier.width(62.dp).aspectRatio(9f / 16f).clip(RoundedCornerShape(10.dp))
                        .then(if (d.id == vm.design.id) Modifier.border(2.5.dp, CvColors.Gradient, RoundedCornerShape(10.dp)) else Modifier).clickable { vm.choose(d) }, contentScale = ContentScale.Crop)
                }
            }
            Spacer(Modifier.height(10.dp))
        }
        val fm = LocalFocusManager.current
        BigButton("Make video", Icons.Filled.AutoAwesome, CvColors.Gradient, Modifier.padding(horizontal = 16.dp, vertical = 10.dp).then(if (typing) Modifier else Modifier.navigationBarsPadding())) {
            if (vm.to.isBlank()) { missing = true; runCatching { focus.requestFocus() } } else { fm.clearFocus(); onMake() }
        }
    }

    crop?.let { u -> WishPhotoDialog(u, onDone = { vm.photo = it; crop = null }, onCancel = { crop = null }) }

    if (making) Box(Modifier.fillMaxSize().background(Color(0xF20B0614)).clickable(enabled = false) {}, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(136.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(progress = { 1f }, Modifier.fillMaxSize(), color = Color(0xFF33244D), strokeWidth = 10.dp)
                CircularProgressIndicator(progress = { vm.progress / 100f }, Modifier.fillMaxSize(), color = CvColors.Pink, strokeWidth = 10.dp)
                Text("${vm.progress}%", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold)
            }
            Spacer(Modifier.height(22.dp))
            Text("Making the video for ${vm.to.trim()}", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 32.dp))
            Text("This takes only a few seconds", color = CvColors.TextSecondary, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
            Spacer(Modifier.height(20.dp))
            Text("Cancel", color = CvColors.TextSecondary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clip(RoundedCornerShape(50)).clickable { vm.cancel() }.padding(horizontal = 22.dp, vertical = 10.dp))
        }
    }
}

@Composable
private fun Label(t: String) = Text(t, color = CvColors.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))

@Composable
private fun BigButton(text: String, icon: ImageVector?, brush: Brush, modifier: Modifier = Modifier, height: Int = 54, onClick: () -> Unit) {
    Row(modifier.fillMaxWidth().height(height.dp).clip(RoundedCornerShape(27.dp)).background(brush).clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        if (icon != null) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(22.dp)); Spacer(Modifier.width(9.dp)) }
        Text(text, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** The wish video itself, drawn live. [still] = the finished picture stands while the person is typing. */
@Composable
private fun LivePreview(vm: WishViewModel, still: Boolean, sound: Boolean, moving: Boolean, modifier: Modifier) {
    val ctx = LocalContext.current.applicationContext
    val input = vm.input()
    var renderer by remember { mutableStateOf<WishRenderer?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(input) {
        if (renderer != null) delay(140)
        val next = withContext(Dispatchers.Default) { runCatching { WishRenderer(ctx, input) }.getOrNull() } ?: return@LaunchedEffect
        val old = renderer
        renderer = next
        // the old pictures go as soon as the new ones are on the screen
        if (old != null) scope.launch { delay(300); old.release() }
    }
    DisposableEffect(Unit) { onDispose { renderer?.release() } }
    // the music, started again with every round
    val tune = vm.tune
    val music = remember(tune) {
        tune.asset?.let { a -> runCatching { MediaPlayer().apply { ctx.assets.openFd(a).use { setDataSource(it.fileDescriptor, it.startOffset, it.length) }; prepare(); setVolume(.85f, .85f) } }.getOrNull() }
    }
    DisposableEffect(music) { onDispose { runCatching { music?.release() } } }
    val resumed = rememberResumed()
    val loud by rememberUpdatedState(sound && resumed)
    LaunchedEffect(music, sound, resumed) { if (!(sound && resumed)) runCatching { music?.pause() } }

    var t by remember { mutableFloatStateOf(0f) }
    val run = renderer != null && !still && moving && resumed
    LaunchedEffect(run, music, vm.design.id) {
        if (!run) return@LaunchedEffect
        var begin = -1L; var playing = false; var last = 0L
        while (true) withFrameNanos { now ->
            if (begin < 0 || now - begin > (WishTime.TOTAL + .7f) * 1e9f) { begin = now; playing = false }
            val s = (now - begin) / 1e9f
            if (!playing || (loud && runCatching { music?.isPlaying == false }.getOrDefault(false) && s < WishTime.TOTAL - .4f)) {
                playing = true
                if (loud) runCatching { music?.seekTo((s * 1000).toInt()); music?.start() }
            }
            // 30 pictures a second, like the video
            if (now - last > 30_000_000L) { last = now; t = s.coerceAtMost(WishTime.TOTAL) }
        }
    }
    Box(modifier.background(Color(0xFF241A38)), contentAlignment = Alignment.Center) {
        val r = renderer
        if (r == null) AsyncImage(posterAsset(vm.design.id), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Canvas(Modifier.fillMaxSize()) { val at = if (still || !moving) WishTime.POSTER else t; drawIntoCanvas { r.draw(it.nativeCanvas, at, size.width, size.height) } }
    }
}

@Composable
private fun rememberResumed(): Boolean {
    val owner = LocalLifecycleOwner.current
    var on by remember { mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(owner) {
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) on = true else if (e == Lifecycle.Event.ON_PAUSE) on = false }
        owner.lifecycle.addObserver(o); onDispose { owner.lifecycle.removeObserver(o) }
    }
    return on
}

// ------------------------------------------------------------------------------------------------ 3. send

@Composable
private fun Done(vm: WishViewModel, onPost: (Uri) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val file = vm.file ?: return
    val resumed = rememberResumed()
    val player = remember(file) { ExoPlayer.Builder(ctx).build().apply { setMediaItem(MediaItem.fromUri(Uri.fromFile(file))); repeatMode = Player.REPEAT_MODE_ONE; prepare() } }
    DisposableEffect(player) { onDispose { player.release() } }
    LaunchedEffect(player, resumed) { player.playWhenReady = resumed }

    Column(Modifier.fillMaxSize()) {
        Head("Ready for ${vm.to.trim()} 🎉", { vm.step = WishViewModel.Step.EDIT })
        val cover by produceState<Bitmap?>(null, file) {
            value = withContext(Dispatchers.IO) { runCatching { MediaMetadataRetriever().run { setDataSource(file.path); getFrameAtTime(0).also { release() } } }.getOrNull() }
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
            cover?.let { Image(it.asImageBitmap(), null, Modifier.aspectRatio(9f / 16f).clip(RoundedCornerShape(18.dp)), contentScale = ContentScale.Crop) }
            AndroidView(
                modifier = Modifier.aspectRatio(9f / 16f).clip(RoundedCornerShape(18.dp)),
                factory = { c -> (LayoutInflater.from(c).inflate(R.layout.editor_player, null) as PlayerView).apply { this.player = player } },
                onRelease = { it.player = null }
            )
        }
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            BigButton("Send on WhatsApp", Icons.Filled.Share, Brush.horizontalGradient(listOf(Color(0xFF1FAF54), Color(0xFF25D366)))) {
                vm.count("whatsapp")
                if (!send(ctx, file, vm.caption(), "com.whatsapp") && !send(ctx, file, vm.caption(), "com.whatsapp.w4b")) send(ctx, file, vm.caption(), null)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Small("Share", Icons.Filled.Share, Modifier.weight(1f)) { vm.count("share"); send(ctx, file, vm.caption(), null) }
                Small(if (vm.saved) "Saved" else "Save", if (vm.saved) Icons.Filled.Check else Icons.Filled.Download, Modifier.weight(1f)) {
                    if (!vm.saved) scope.launch {
                        val ok = vm.save()
                        val where = if (android.os.Build.VERSION.SDK_INT >= 29) "Saved in your gallery (Movies/ClipVerse)" else "Saved in the phone's ClipVerse folder. To keep it in the gallery, use Share."
                        Toast.makeText(ctx, if (ok) where else "Could not save the video", Toast.LENGTH_LONG).show()
                    }
                }
                Small("Post", Icons.Filled.Public, Modifier.weight(1f)) { vm.count("post"); onPost(shareUri(ctx, file)) }
            }
            BigButton("Make one for another friend", Icons.Filled.PersonAdd, CvColors.Gradient, height = 50) { vm.another() }
        }
    }
}

@Composable
private fun Small(text: String, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    Row(modifier.height(46.dp).clip(RoundedCornerShape(23.dp)).background(Color(0xFF2A1F40)).clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(7.dp))
        Text(text, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

private fun shareUri(ctx: Context, f: File): Uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)

/** Sends the video with its text; [pkg] = straight to that app. false = that app is not on the phone. */
private fun send(ctx: Context, f: File, text: String, pkg: String?): Boolean {
    val uri = shareUri(ctx, f)
    val i = Intent(Intent.ACTION_SEND).apply {
        type = "video/mp4"; putExtra(Intent.EXTRA_STREAM, uri); putExtra(Intent.EXTRA_TEXT, text)
        clipData = ClipData.newRawUri("", uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (pkg != null) setPackage(pkg)
    }
    return try { ctx.startActivity(if (pkg != null) i else Intent.createChooser(i, "Send the video")); true } catch (e: ActivityNotFoundException) { false }
}
