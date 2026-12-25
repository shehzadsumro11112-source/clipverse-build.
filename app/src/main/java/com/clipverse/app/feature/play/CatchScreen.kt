package com.clipverse.app.feature.play

import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FlipCameraAndroid
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.clipverse.app.core.ads.ExportAd
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.core.util.CrashReport
import com.clipverse.app.core.util.findActivity
import com.clipverse.app.feature.wish.BigButton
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
import java.io.File

private val Dark = Brush.verticalGradient(listOf(Color(0xFF1A0B2E), CvColors.Background, CvColors.Background))
private val Whats = Brush.horizontalGradient(listOf(Color(0xFF1FAF54), Color(0xFF25D366)))

/**
 * Catch It: a thing is thrown out of one video and caught with the hand in the next one. With friends (a link) or on one phone that goes round.
 * [start] = a code from a link (https://v.clipverse.click/c/<code>).
 */
@Composable
fun CatchScreen(start: String?, onBack: () -> Unit, onPost: (Uri) -> Unit, vm: CatchViewModel = viewModel()) {
    val ctx = LocalContext.current; var used by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(start) { if (!start.isNullOrBlank() && used != start) { used = start; vm.openCode(start) } }
    LaunchedEffect(vm.step) { if (vm.withAd && vm.step == CatchViewModel.Step.CHAIN) ExportAd.preloadOne(ctx); if (vm.step == CatchViewModel.Step.HOME) vm.refreshAll() }
    BackHandler { when (vm.step) { CatchViewModel.Step.HOME -> onBack(); CatchViewModel.Step.CAMERA -> if (vm.chain != null) vm.step = CatchViewModel.Step.CHAIN else vm.home(); CatchViewModel.Step.CHAIN -> if (vm.busy != null) vm.cancel() else vm.home(); CatchViewModel.Step.FILM -> { vm.cancel(); vm.step = CatchViewModel.Step.CHAIN } } }
    when (vm.step) {
        CatchViewModel.Step.HOME -> Home(vm, onBack)
        CatchViewModel.Step.CAMERA -> NeedsCamera("The camera sees your hand, so you can throw and catch things with it. Nothing is uploaded until you send a link.", { vm.home() }) { mic -> CatchCamera(vm, mic) }
        CatchViewModel.Step.CHAIN -> ChainPage(vm)
        CatchViewModel.Step.FILM -> FilmPage(vm, onPost)
    }
}

// ------------------------------------------------------------------------------------------------ 1. what is thrown

/** The chosen thing: it hangs in the air, and turns once when it is touched. */
@Composable
internal fun ThingShow(t: Thing, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val big by produceState<Bitmap?>(null, t) { value = null; value = withContext(Dispatchers.IO) { ThingArt.big(ctx, t) } }
    val sheet by produceState<Bitmap?>(null, t) { value = null; value = withContext(Dispatchers.IO) { ThingArt.turn(ctx, t) } }
    val turn = remember { Animatable(0f) }; val scope = rememberCoroutineScope()
    LaunchedEffect(sheet) { if (sheet != null) { turn.snapTo(0f); turn.animateTo(1f, tween(850)) } }
    val air = rememberInfiniteTransition(label = "air"); val sway by air.animateFloat(-1f, 1f, infiniteRepeatable(tween(1900), RepeatMode.Reverse), label = "sway")
    Canvas(modifier.graphicsLayer { rotationZ = sway * 4.5f; translationY = sway * 9.dp.toPx() }.clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) { scope.launch { turn.snapTo(0f); turn.animateTo(1f, tween(850)) } }) {
        val s = size.minDimension; val to = IntSize(s.toInt(), s.toInt()); val at = IntOffset(((size.width - s) / 2).toInt(), ((size.height - s) / 2).toInt()); val sh = sheet; val b = big; val k = turn.value
        if (sh != null && k > .01f && k < .99f) { val i = (k * 32).toInt().coerceIn(0, 31); drawImage(sh.asImageBitmap(), IntOffset(i % 8 * 256, i / 8 * 256), IntSize(256, 256), at, to, filterQuality = FilterQuality.Medium) }
        else if (b != null) drawImage(b.asImageBitmap(), IntOffset.Zero, IntSize(b.width, b.height), at, to, filterQuality = FilterQuality.High)
    }
}

@Composable
internal fun ThingIcon(t: Thing, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current; val b by produceState<Bitmap?>(null, t) { value = withContext(Dispatchers.IO) { ThingArt.icon(ctx, t) } }
    Box(modifier) { b?.let { Image(it.asImageBitmap(), t.label, Modifier.fillMaxSize()) } }
}

@Composable
private fun Home(vm: CatchViewModel, onBack: () -> Unit) {
    var code by rememberSaveable { mutableStateOf("") }; var askCode by rememberSaveable { mutableStateOf(false) }; val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().background(Dark).statusBarsPadding()) {
        Head("Catch It", onBack)
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Throw it out of your video. Your friend catches it with the hand, in the next video.", color = CvColors.TextSecondary, fontSize = 14.5.sp, lineHeight = 20.sp)
            Box(Modifier.fillMaxWidth().height(214.dp).clip(RoundedCornerShape(26.dp)).background(Brush.radialGradient(listOf(Color(0xFF6E2BB8), Color(0xFF2B1150)))), contentAlignment = Alignment.Center) {
                ThingShow(vm.thing, Modifier.size(196.dp))
                Text(vm.thing.label, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 9.dp).clip(RoundedCornerShape(50)).background(Color(0x66000000)).padding(horizontal = 13.dp, vertical = 5.dp))
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                Thing.entries.forEach { t ->
                    val on = t == vm.thing
                    Box(Modifier.size(68.dp).clip(RoundedCornerShape(18.dp)).background(if (on) Color(0xFF4A2380) else Color(0xFF241A38)).border(if (on) 2.dp else 0.dp, if (on) CvColors.Pink else Color.Transparent, RoundedCornerShape(18.dp)).clickable { vm.choose(t) }, contentAlignment = Alignment.Center) { ThingIcon(t, Modifier.size(56.dp)) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NameField("Your name", vm.name, "Name", vm::name, Modifier.weight(1f)); NameField("City", vm.city, "City", vm::city, Modifier.weight(1f))
            }
            BigButton("Throw it", Icons.Filled.PlayArrow, CvColors.Gradient) { vm.begin() }
            if (!askCode) Text("A friend threw something at you? Enter the code", color = CvColors.TextSecondary, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { askCode = true }.padding(vertical = 9.dp))
            else Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                NameField("Code or link", code, "aB3xY7k2", { code = it }, Modifier.weight(1f))
                Text("Open", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.padding(top = 7.dp).clip(RoundedCornerShape(24.dp)).background(CvColors.Gradient).clickable {
                    val c = TogetherApi.codeOf(code); if (c == null || c.first == "r") Toast.makeText(ctx, "That is not a Catch It code.", Toast.LENGTH_SHORT).show() else vm.openCode(c.second)
                }.padding(horizontal = 20.dp, vertical = 14.dp))
            }
            if (vm.chains.isNotEmpty()) {
                Label("My throws")
                vm.chains.forEach { c -> key(c.id) { ChainRow(vm, c) } }
            } else HowItWorks()
            Spacer(Modifier.navigationBarsPadding().height(20.dp))
        }
    }
}

@Composable
private fun HowItWorks() {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color(0xFF1C1430)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        listOf("✋" to "Hold your hand up. It lies in your hand.", "🎯" to "Record, say something and throw it at the camera.", "📲" to "Send the link. Your friend catches it and throws on.", "🎬" to "ClipVerse joins all videos into one film.").forEach { (e, t) ->
            Row(verticalAlignment = Alignment.CenterVertically) { Text(e, fontSize = 21.sp, modifier = Modifier.width(36.dp)); Text(t, color = Color(0xFFE4DBF3), fontSize = 14.5.sp, lineHeight = 19.sp) }
        }
    }
}

@Composable
private fun ChainRow(vm: CatchViewModel, c: Chain) {
    val pic by produceState<Bitmap?>(null, c.id, c.clips.size) { value = c.clips.lastOrNull { vm.file(it).exists() }?.let { vm.still(it) } }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color(0xFF1C1430)).clickable { vm.open(c) }.padding(9.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(46.dp).height(78.dp).clip(RoundedCornerShape(11.dp)).background(Color(0xFF2E2147)), contentAlignment = Alignment.Center) { pic?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }; ThingIcon(c.thing, Modifier.align(Alignment.BottomEnd).size(28.dp)) }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(c.names, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val more = when { c.kids.isNotEmpty() -> "${c.kids.joinToString(", ") { it.name }} caught it!"; c.clips.size > 1 -> "${c.clips.size} videos${if (c.cities.size > 1) " · ${c.cities.size} cities" else ""}"; c.last?.code?.isNotBlank() == true -> "Waiting for a friend to catch it"; else -> "Not sent yet" }
            Text(more, color = if (c.kids.isNotEmpty()) Color(0xFF4BE08A) else CvColors.TextSecondary, fontSize = 13.sp, fontWeight = if (c.kids.isNotEmpty()) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
        }
        Icon(Icons.Filled.Close, "Remove", tint = CvColors.TextSecondary, modifier = Modifier.size(36.dp).clip(CircleShape).clickable { vm.remove(c) }.padding(9.dp))
    }
}

// ------------------------------------------------------------------------------------------------ 2. the camera

/** before = who catches now; SHOW = the other video plays; LIVE = the camera */
private enum class Stage { WAIT, COUNT, SHOW, LIVE, ENDING }
private const val LONGEST = 20_000L

@Composable
private fun CatchCamera(vm: CatchViewModel, mic: Boolean) { var round by remember { mutableIntStateOf(0) }; key(round) { CatchRound(vm, mic) { round++ } } }

@Composable
private fun CatchRound(vm: CatchViewModel, mic: Boolean, again: () -> Unit) {
    val ctx = LocalContext.current; val view = LocalView.current; val main = remember { Handler(Looper.getMainLooper()) }; val from = vm.from; val thing = vm.chain?.thing ?: vm.thing
    var stage by remember { mutableStateOf(if (from == null) Stage.LIVE else Stage.WAIT) }; var front by rememberSaveable { mutableStateOf(true) }
    var recording by remember { mutableStateOf(false) }; var hand by remember { mutableStateOf(false) }; var held by remember { mutableStateOf(false) }; var hit by remember { mutableStateOf(false) }; var thrown by remember { mutableStateOf(false) }
    var began by remember { mutableLongStateOf(0L) }; var count by remember { mutableIntStateOf(3) }; var broken by remember { mutableStateOf(false) }; var alive by remember { mutableStateOf(true) }; var practised by remember { mutableStateOf(false) }
    val sounds = remember { PlaySounds(ctx).apply { load("whoosh", "come", thing.smack, thing.bonk, "tick", "go") } }; DisposableEffect(Unit) { onDispose { alive = false; sounds.release() } }
    val finder = remember { HandFinder(ctx) }
    // the label carries the name: it is made when the name is known
    val scene = remember { CatchScene(ctx, thing, from?.leave, null, finder) }
    val recorder = remember { arrayOfNulls<PlayRecorder>(1) }; val file = remember { vm.newFile() }
    fun fail(why: Throwable) { if (!alive || broken) return; broken = true; CrashReport.crumb("catch it: ${why.javaClass.simpleName} ${why.message}") }
    val engine = remember { PlayEngine(scene) { why -> main.post { fail(why) } } }
    DisposableEffect(Unit) { onDispose { engine.close(); finder.close() } }

    fun finished(ok: Boolean, ms: Long, leave: Leave?) {
        if (!alive) return
        if (ok && ms > 400) vm.taken(file, leave, ms) else { file.delete(); Toast.makeText(ctx, "The recording did not work. Please try again.", Toast.LENGTH_SHORT).show(); again() }
    }
    fun prepare(): Boolean = try {
        recorder[0] = PlayRecorder(file, PlayEngine.W, PlayEngine.H, mic) { ok, ms -> main.post { finished(ok, ms, scene.mind.leave) } }; true
    } catch (e: Throwable) { fail(e); false }
    fun go() { recorder[0]?.let { r -> scene.on = true; engine.record(r); recording = true; began = System.currentTimeMillis(); if (!mic) Toast.makeText(ctx, "Without the microphone the video has no voice.", Toast.LENGTH_SHORT).show() } }

    remember {
        scene.mind.armed = true; scene.post = { b -> engine.post(b) }; scene.onHand = { s -> main.post { hand = s } }
        scene.onEvent = { e, time ->
            // while it is recorded the sound goes into the film, else out of the loudspeaker
            val name = when (e) { CatchMind.Event.THROWN -> "whoosh"; CatchMind.Event.COMING -> "come"; CatchMind.Event.CAUGHT -> thing.smack; CatchMind.Event.HIT -> thing.bonk; CatchMind.Event.PICKED, CatchMind.Event.HELD -> null; else -> null }
            if (name != null) { val r = recorder[0]; if (scene.on && r != null) r.sound(sounds.pcm(name), engine.clock(time)) else main.post { sounds.play(name) } }
            val rec = scene.on
            if (e == CatchMind.Event.GONE && rec) { scene.on = true; engine.endRecord() }
            main.post {
                when (e) {
                    CatchMind.Event.HELD, CatchMind.Event.PICKED -> { held = true; view.feel() }
                    CatchMind.Event.COMING -> stage = Stage.LIVE
                    CatchMind.Event.CAUGHT -> { held = true; hit = false; view.feel(true) }
                    CatchMind.Event.HIT -> { hit = true; view.feel(true) }
                    CatchMind.Event.THROWN -> { thrown = true; view.feel(true) }
                    CatchMind.Event.GONE -> if (rec) stage = Stage.ENDING else main.postDelayed({ if (alive) { thrown = false; held = false; practised = true; engine.post { scene.mind.again() } } }, 650)
                    CatchMind.Event.FELL -> Unit
                }
            }
        }
        true
    }
    // nobody throws for a long time: it flies by itself; if there is nothing to throw, the clip ends here
    LaunchedEffect(recording) { if (recording) { delay(LONGEST); if (stage == Stage.LIVE) scene.mind.toss(); delay(2500); if (stage == Stage.LIVE) { stage = Stage.ENDING; engine.post { scene.keepIt() }; engine.endRecord() } } }
    // another app came to the front: a clip with a hole is no use
    val resumed = rememberResumed(); LaunchedEffect(resumed) { if (!resumed && stage != Stage.WAIT && !(stage == Stage.LIVE && !recording) && stage != Stage.ENDING) again() }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { for (n in listOf("whoosh", "come", thing.smack, thing.bonk)) sounds.pcm(n) } }
    LaunchedEffect(stage) {
        if (stage == Stage.COUNT) { for (i in 3 downTo 1) { count = i; sounds.play("tick", .5f); delay(800) }; if (prepare()) stage = Stage.SHOW }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        PlayCamera(engine, front, Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().pointerInput(Unit) {
            // a finger can throw it too
            var x = 0f; var y = 0f; detectDragGestures(onDragStart = { x = 0f; y = 0f }, onDragEnd = { if (kotlin.math.hypot(x, y) > 130f && stage == Stage.LIVE) scene.mind.toss(x, y) }) { _, d -> x += d.x; y += d.y }
        }) { fail(it) }

        if (stage == Stage.SHOW && from != null) Box(Modifier.fillMaxSize().background(Color.Black).statusBarsPadding().navigationBarsPadding()) {
            // on the same phone only the throw is seen again, a friend's video is seen from its beginning
            OnceVideo(vm.file(from), if (vm.passed) (from.ms - 2600).coerceAtLeast(0) else 0L, Modifier.fillMaxSize()) { go(); scene.mind.begin() }
        }
        if (stage == Stage.WAIT && from != null) WhoCatches(vm, from, thing) { sounds.play("go", .5f); scene.name(ClipLabel(vm.catcherName.trim(), vm.catcherCity.trim(), (vm.chain?.clips?.size ?: 0) + 1)); stage = Stage.COUNT }
        if (stage == Stage.COUNT) Box(Modifier.fillMaxSize().background(Color(0x99000000)), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) { Text("$count", color = Color.White, fontSize = 120.sp, fontWeight = FontWeight.Black); Text("Hold your open hand up ✋", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
        }

        // ---- top
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundIcon(Icons.Filled.Close, "Close") { if (vm.chain != null) vm.step = CatchViewModel.Step.CHAIN else vm.home() }
            Spacer(Modifier.weight(1f))
            if (recording && stage != Stage.ENDING) RecTime(began)
            Spacer(Modifier.weight(1f))
            if (!recording && stage != Stage.SHOW) RoundIcon(Icons.Filled.FlipCameraAndroid, "Flip camera") { front = !front } else Spacer(Modifier.size(44.dp))
        }

        // ---- bottom
        if (stage == Stage.LIVE) Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 22.dp, start = 16.dp, end = 16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            val text = when {
                thrown -> null
                hit && !held -> "It hit you! 😄 Show your hand to pick it up"
                from != null && held -> "You have it! Say something, then throw it on"
                from != null -> null
                !recording && !held -> "Show your open hand to the camera ✋"
                !recording && practised -> "Good throw! Now press the red button and do it again"
                !recording -> "Now press the red button"
                !hand -> "Show your hand ✋"
                else -> "Say something, then throw it at the camera!"
            }
            if (text != null) Hint(text)
            if (!recording) RecButton { if (from == null && prepare()) { scene.name(ClipLabel(vm.catcherName.trim(), vm.catcherCity.trim(), 1)); go() } }
            else if (!thrown) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (from != null && held) Pill("Keep it", Color(0xCC2A1F40)) { stage = Stage.ENDING; engine.post { scene.keepIt() }; main.postDelayed({ engine.endRecord() }, 250) }
                Pill("Throw", Color(0xFFD13FC8)) { scene.mind.toss() }
            }
        }
        if (stage == Stage.ENDING) Box(Modifier.fillMaxSize().background(Color(0x66000000)), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Color.White) }
        if (broken) CameraBroken(again)
    }
}

@Composable
private fun Pill(text: String, color: Color, onClick: () -> Unit) = Text(text, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clip(RoundedCornerShape(28.dp)).background(color).clickable(onClick = onClick).padding(horizontal = 30.dp, vertical = 15.dp))

@Composable
internal fun RecButton(onClick: () -> Unit) {
    Box(Modifier.size(78.dp).clip(CircleShape).background(Color(0x55FFFFFF)).border(4.dp, Color.White, CircleShape).semantics { contentDescription = "Record" }.clickable(onClick = onClick), contentAlignment = Alignment.Center) { Box(Modifier.size(58.dp).clip(CircleShape).background(Color(0xFFF2284B))) }
}

/** the red point with the time, and a ring that fills until the longest time */
@Composable
private fun RecTime(began: Long) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }; LaunchedEffect(began) { while (true) { now = System.currentTimeMillis(); delay(200) } }
    val s = ((now - began) / 1000).coerceAtLeast(0)
    Row(Modifier.clip(RoundedCornerShape(50)).background(Color(0x99000000)).padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(16.dp)) { drawCircle(Color(0xFFF2284B), size.minDimension * .3f); drawArc(Color.White, -90f, 360f * ((now - began) / LONGEST.toFloat()).coerceIn(0f, 1f), false, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round)) }
        Text("  0:%02d".format(s), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

/** Before the thing comes: who catches it, and what to do. */
@Composable
private fun WhoCatches(vm: CatchViewModel, from: Clip, thing: Thing, onReady: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color(0xB3080312)).imePadding(), contentAlignment = Alignment.Center) {
        Column(Modifier.fillMaxWidth().statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 64.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ThingShow(thing, Modifier.size(150.dp))
            Text("${from.name} threw ${thing.said}!", color = Color.White, fontSize = 25.sp, lineHeight = 31.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center)
            Text(if (vm.passed) "Give the phone to the next person." else "Watch the video to the end, then catch it with your hand.", color = Color(0xFFD9CFEA), fontSize = 16.sp, lineHeight = 22.sp, textAlign = TextAlign.Center)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (vm.passed) { NameField("Who catches it?", vm.guestName, "Name", { vm.guestName = it.take(22) }, Modifier.weight(1f)); NameField("City", vm.guestCity, "City", { vm.guestCity = it.take(22) }, Modifier.weight(1f)) }
                else { NameField("Your name", vm.name, "Name", vm::name, Modifier.weight(1f)); NameField("City", vm.city, "City", vm::city, Modifier.weight(1f)) }
            }
            BigButton("I am ready", Icons.Filled.PlayArrow, CvColors.Gradient, onClick = onReady)
        }
    }
}

// ------------------------------------------------------------------------------------------------ 3. what was recorded

@Composable
private fun ChainPage(vm: CatchViewModel) {
    val ctx = LocalContext.current; val c = vm.chain; val scope = rememberCoroutineScope(); val last = c?.last
    Column(Modifier.fillMaxSize().background(Dark).statusBarsPadding()) {
        val mine = last?.code.isNullOrBlank() || last?.key?.isNotBlank() == true
        Head(when { c == null -> "Catch It"; last?.leave == null -> "The end 🎬"; mine -> "Thrown! 🎯"; else -> "${last.name} threw ${c.thing.said}!" }, { if (vm.busy != null) vm.cancel(); vm.home() })
        if (c == null || last == null) { Wait(vm, Modifier.weight(1f)); return@Column }
        val f = vm.file(last)
        Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.aspectRatio(9f / 16f).clip(RoundedCornerShape(18.dp)).background(Color(0xFF241A38))) {
                // a friend's throw is a surprise: it is only seen when the hand is ready
                if (f.exists() && mine) LoopVideo(f, Modifier.fillMaxSize()) else Column(Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) { ThingShow(c.thing, Modifier.fillMaxWidth().aspectRatio(1f)); Text("Can you catch it?", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center) }
            }
            if (vm.busy != null) Wait(vm, Modifier.fillMaxSize())
        }
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(9.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (c.clips.size > 1) Text(c.names, color = Color(0xFFE4DBF3), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            vm.problem?.let { Text(it, color = CvColors.Error, fontSize = 14.sp, lineHeight = 19.sp, textAlign = TextAlign.Center) }
            c.kids.take(3).forEach { k -> Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF12351F)).clickable { vm.openCode(k.code) }.padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) { Text("${k.name} caught it! 🎉", color = Color(0xFF7DF0AC), fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis); Text(if (k.ended) "See it" else "Catch it back", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold) } }
            val busy = vm.busy != null
            if (!mine) {
                if (last.leave != null) BigButton("Catch it", Icons.Filled.PlayArrow, CvColors.Gradient) { if (!busy) vm.catchIt() }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Small("See the film", Icons.Filled.Movie, Modifier.weight(1f)) { if (!busy) film(vm, ctx) }; Small("Report", Icons.Filled.Close, Modifier.weight(1f)) { if (!busy) vm.report() } }
            } else if (last.leave != null) {
                BigButton("Send it to a friend", Icons.Filled.Share, Whats) { if (!busy) vm.send { _, words -> sendText(ctx, words) } }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Small("Pass the phone", Icons.Filled.Groups, Modifier.weight(1f)) { if (!busy) vm.pass() }
                    if (c.clips.size > 1) Small("See the film", Icons.Filled.Movie, Modifier.weight(1f)) { if (!busy) film(vm, ctx) } else Small("Once more", Icons.Filled.Refresh, Modifier.weight(1f)) { if (!busy) vm.retake() }
                }
                if (c.clips.size > 1) Text("Record this one again", color = CvColors.TextSecondary, fontSize = 13.5.sp, modifier = Modifier.clip(RoundedCornerShape(14.dp)).clickable { if (!busy) vm.retake() }.padding(horizontal = 14.dp, vertical = 6.dp))
            } else {
                BigButton("See the film", Icons.Filled.Movie, CvColors.Gradient) { if (!busy) film(vm, ctx) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Small("Send the link", Icons.Filled.Share, Modifier.weight(1f)) { if (!busy) vm.send { _, words -> sendText(ctx, words) } }; Small("Once more", Icons.Filled.Refresh, Modifier.weight(1f)) { if (!busy) vm.retake() } }
            }
        }
    }
}

private fun film(vm: CatchViewModel, ctx: android.content.Context) { val ad = vm.withAd; vm.makeFilm(); if (ad) ExportAd.showOne(findActivity(ctx)) }

@Composable
internal fun Working(text: String, percent: Int, modifier: Modifier = Modifier, onCancel: (() -> Unit)? = null) {
    Column(modifier.background(Color(0xCC0B0614)), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically)) {
        if (percent > 0) Box(contentAlignment = Alignment.Center) { CircularProgressIndicator({ percent / 100f }, Modifier.size(84.dp), color = CvColors.Pink, strokeWidth = 6.dp, trackColor = Color(0x33FFFFFF)); Text("$percent%", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
        else CircularProgressIndicator(Modifier.size(60.dp), color = CvColors.Pink, strokeWidth = 5.dp)
        Text(text, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        if (onCancel != null) Text("Cancel", color = CvColors.TextSecondary, fontSize = 15.sp, modifier = Modifier.clip(RoundedCornerShape(20.dp)).clickable(onClick = onCancel).padding(horizontal = 22.dp, vertical = 10.dp))
    }
}

@Composable
private fun Wait(vm: CatchViewModel, modifier: Modifier) {
    val b = vm.busy
    if (b != null) Working(b, vm.percent, modifier.fillMaxWidth()) { vm.cancel(); if (vm.chain == null) vm.home() }
    else Column(modifier.fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
        Text(vm.problem ?: "Nothing here.", color = Color.White, fontSize = 17.sp, lineHeight = 24.sp, textAlign = TextAlign.Center); BigButton("Throw something yourself", null, CvColors.Gradient) { vm.home() }
    }
}

// ------------------------------------------------------------------------------------------------ 4. the film

@Composable
private fun FilmPage(vm: CatchViewModel, onPost: (Uri) -> Unit) {
    val f = vm.film
    Column(Modifier.fillMaxSize().background(Dark).statusBarsPadding()) {
        Head("Your film 🎬", { vm.cancel(); vm.step = CatchViewModel.Step.CHAIN })
        if (f == null) {
            if (vm.busy == null && vm.problem != null) Column(Modifier.weight(1f).fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) { Text(vm.problem!!, color = Color.White, fontSize = 17.sp, textAlign = TextAlign.Center); BigButton("Try again", Icons.Filled.Refresh, CvColors.Gradient) { vm.makeFilm() } }
            else Working(vm.busy ?: "Making your film", vm.percent, Modifier.weight(1f).fillMaxWidth()) { vm.cancel(); vm.step = CatchViewModel.Step.CHAIN }
        } else Finished(f, vm.saved, vm::save, vm.filmWords(), onPost, "New throw", Icons.Filled.Refresh) { vm.home() }
    }
}

/** A finished video: seen, sent, saved, posted. */
@Composable
internal fun androidx.compose.foundation.layout.ColumnScope.Finished(f: File, saved: Boolean, save: suspend () -> Boolean, words: String, onPost: (Uri) -> Unit, next: String, nextIcon: androidx.compose.ui.graphics.vector.ImageVector, onNext: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) { LoopVideo(f, Modifier.aspectRatio(9f / 16f).clip(RoundedCornerShape(18.dp))) }
    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        BigButton("Send on WhatsApp", Icons.Filled.Share, Whats) { if (!send(ctx, f, words, "com.whatsapp") && !send(ctx, f, words, "com.whatsapp.w4b")) send(ctx, f, words, null) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Small("Share", Icons.Filled.Share, Modifier.weight(1f)) { send(ctx, f, words, null) }
            Small(if (saved) "Saved" else "Save", if (saved) Icons.Filled.Check else Icons.Filled.Download, Modifier.weight(1f)) {
                if (!saved) scope.launch { val ok = save(); Toast.makeText(ctx, if (!ok) "Could not save the video" else if (android.os.Build.VERSION.SDK_INT >= 29) "Saved in your gallery (Movies/ClipVerse)" else "Saved in the phone's ClipVerse folder. To keep it in the gallery, use Share.", Toast.LENGTH_LONG).show() }
            }
            Small("Post", Icons.Filled.Public, Modifier.weight(1f)) { onPost(shareUri(ctx, f)) }
        }
        BigButton(next, nextIcon, CvColors.Gradient, height = 50, onClick = onNext)
    }
}
