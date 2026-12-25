package com.clipverse.app.feature.play

import android.app.Application
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlipCameraAndroid
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.MusicOff
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.clipverse.app.core.ads.ExportAd
import com.clipverse.app.core.pro.ProAccess
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.core.util.CrashReport
import com.clipverse.app.core.util.ShareLinks
import com.clipverse.app.core.util.findActivity
import com.clipverse.app.feature.proeditor.ExportManager
import com.clipverse.app.feature.wish.BigButton
import com.clipverse.app.feature.wish.Head
import com.clipverse.app.feature.wish.rememberResumed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

class ShadowViewModel(app: Application) : AndroidViewModel(app) {
    private val me = PlayMe(app); private val dir = File(app.cacheDir, "wish").apply { mkdirs() }
    var move by mutableStateOf(ShadowMove.BHANGRA); var wall by mutableStateOf(ShadowWall.MINE); var music by mutableStateOf(true)
    var film by mutableStateOf<File?>(null); var saved by mutableStateOf(false)
    val withAd: Boolean get() = !ProAccess.isPaidPro && me.films > 1
    fun newFile(): File { dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(3)?.forEach { it.delete() }; return File(dir, "ClipVerse-shadow-${System.currentTimeMillis()}.mp4") }
    fun taken(f: File) { film = f; saved = false; me.films = me.films + 1 }
    suspend fun save(): Boolean { val f = film ?: return false; saved = try { ExportManager(getApplication<Application>()).saveToGallery(f) != null } catch (e: CancellationException) { throw e } catch (e: Throwable) { Log.w("Shadow", "save", e); false }; return saved }
    fun words() = when (move) { ShadowMove.AWAY -> "🚶 My shadow left me 😅"; ShadowMove.GIANT -> "👹 Look behind me!"; ShadowMove.WAVE -> "👋 Wait for my shadow..."; else -> "🕺 I stand still. My shadow dances!" } + "\nMake your own, free in ClipVerse:\n${ShareLinks.BASE}/shadow"
}

/** Living Shadow: the person stands still, the shadow on the wall does what it wants. */
@Composable
fun ShadowScreen(onBack: () -> Unit, onPost: (Uri) -> Unit, vm: ShadowViewModel = viewModel()) {
    val ctx = LocalContext.current; val f = vm.film; var round by remember { mutableIntStateOf(0) }
    LaunchedEffect(f) { if (f != null && vm.withAd) ExportAd.preloadOne(ctx) }
    fun next() { val ad = vm.withAd; vm.film = null; round++; if (ad) ExportAd.showOne(findActivity(ctx)) }
    BackHandler { if (f != null) next() else onBack() }
    if (f != null) Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF1A0B2E), CvColors.Background, CvColors.Background))).statusBarsPadding()) {
        Head("Your shadow 🕺", { next() }); Finished(f, vm.saved, vm::save, vm.words(), onPost, "New video", Icons.Filled.Refresh) { next() }
    } else NeedsCamera("The camera sees you and gives your shadow its own life. Nothing is uploaded, everything happens on your phone.", onBack) { mic -> key(round) { ShadowCamera(vm, mic, onBack) { round++ } } }
}

private const val LESSON = 8f
private const val LONGEST = 60_000L
private enum class Doing { LOOK, COUNT_LESSON, LESSON, COUNT_REC, REC, SAVING }

@Composable
private fun ShadowCamera(vm: ShadowViewModel, mic: Boolean, onBack: () -> Unit, again: () -> Unit) {
    val ctx = LocalContext.current; val view = LocalView.current; val main = remember { Handler(Looper.getMainLooper()) }
    var front by rememberSaveable { mutableStateOf(true) }; var doing by remember { mutableStateOf(Doing.LOOK) }; var count by remember { mutableIntStateOf(3) }; var lesson by remember { mutableFloatStateOf(0f) }; var began by remember { mutableLongStateOf(0L) }
    var seen by remember { mutableIntStateOf(-1) }; var taught by remember { mutableStateOf(false) }; var broken by remember { mutableStateOf(false) }; var alive by remember { mutableStateOf(true) }; var walls by remember { mutableStateOf(false) }; var help by remember { mutableStateOf(true) }
    val sounds = remember { PlaySounds(ctx).apply { load("tick", "go") } }; val scene = remember { ShadowScene() }; val rec = remember { arrayOfNulls<PlayRecorder>(1) }
    fun fail(why: Throwable) { if (!alive || broken) return; broken = true; CrashReport.crumb("living shadow: ${why.javaClass.simpleName} ${why.message}") }
    val engine = remember { PlayEngine(scene) { why -> main.post { fail(why) } } }
    remember {
        scene.post = { b -> engine.post(b) }; scene.onSeen = { s -> main.post { seen = s } }
        // the music begins with the first step of the shadow
        scene.onBorn = { time -> val r = rec[0]; if (scene.on && r != null && vm.music) { val at = engine.clock(time)
            when (vm.move) {
                ShadowMove.BHANGRA, ShadowMove.CREW, ShadowMove.MINE -> { val p = sounds.pcm("dhol"); for (i in 0..14) r.sound(p, at + i * p.size * 1_000_000_000L / PlayRecorder.RATE, .72f) }
                ShadowMove.GIANT -> { val p = sounds.pcm("hum"); for (i in 0..10) r.sound(p, at + i * p.size * 1_000_000_000L / PlayRecorder.RATE, .8f) }
                ShadowMove.AWAY -> { val p = sounds.pcm("step"); for (c in 0..4) { for (i in 0..5) r.sound(p, at + ((13.0 * c + 2.7 + i * .42) * 1e9).toLong(), .9f - i * .13f); for (i in 0..3) r.sound(p, at + ((13.0 * c + 9.2 + i * .17) * 1e9).toLong(), .5f + i * .13f) } }
                else -> Unit
            } } }
        true
    }
    DisposableEffect(Unit) { onDispose { alive = false; sounds.release(); engine.close() } }
    LaunchedEffect(vm.move) { scene.move = vm.move; scene.restart(.5f); help = true; delay(4500); help = false }
    LaunchedEffect(vm.wall) { scene.wall = vm.wall }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { for (n in listOf("dhol", "hum", "step")) sounds.pcm(n) } }

    fun start() {
        val f = vm.newFile()
        try {
            val r = PlayRecorder(f, PlayEngine.W, PlayEngine.H, mic) { ok, ms -> main.post { if (alive) { if (ok && ms > 500) vm.taken(f) else { f.delete(); Toast.makeText(ctx, "The recording did not work. Please try again.", Toast.LENGTH_SHORT).show(); again() } } } }
            rec[0] = r; scene.on = true; engine.record(r); scene.restart(1.1f); began = System.currentTimeMillis(); doing = Doing.REC; view.feel(true)
        } catch (e: Throwable) { fail(e) }
    }
    val resumed = rememberResumed(); LaunchedEffect(resumed) { if (!resumed && doing != Doing.LOOK && doing != Doing.SAVING) { if (doing == Doing.REC && System.currentTimeMillis() - began > 1500) { doing = Doing.SAVING; engine.endRecord() } else again() } }
    fun stop() { if (doing == Doing.REC) { doing = Doing.SAVING; engine.endRecord(); view.feel(true) } }
    LaunchedEffect(doing) {
        when (doing) {
            Doing.COUNT_LESSON, Doing.COUNT_REC -> { for (i in 3 downTo 1) { count = i; sounds.play("tick", .5f); delay(900) }; if (doing == Doing.COUNT_REC) start() else { sounds.play("go", .6f); scene.learn(); doing = Doing.LESSON } }
            Doing.LESSON -> { val t0 = System.currentTimeMillis(); while (true) { lesson = (System.currentTimeMillis() - t0) / 1000f; if (lesson >= LESSON) break; delay(50) }; sounds.play("go", .6f); scene.learned { ok -> main.post { taught = ok; if (ok) scene.restart(.3f) else Toast.makeText(ctx, "Your moves were not seen. Step back a little and try again.", Toast.LENGTH_LONG).show() } }; doing = Doing.LOOK }
            Doing.REC -> { delay(LONGEST); stop() }
            else -> Unit
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        PlayCamera(engine, front, Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) { fail(it) }
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundIcon(Icons.Filled.Close, "Close") { onBack() }; Spacer(Modifier.weight(1f))
            if (doing == Doing.REC) Clock(began); Spacer(Modifier.weight(1f))
            if (doing == Doing.LOOK) RoundIcon(Icons.Filled.FlipCameraAndroid, "Flip camera") { front = !front } else Spacer(Modifier.size(44.dp))
        }
        if (doing == Doing.LOOK) Column(Modifier.align(Alignment.CenterEnd).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.End) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (walls) Row(Modifier.padding(end = 8.dp).clip(RoundedCornerShape(24.dp)).background(Color(0x99000000)).padding(6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ShadowWall.entries.forEach { w -> Box(Modifier.size(34.dp).clip(CircleShape).background(if (w == ShadowWall.MINE) Color(0xFF3A3345) else Color(w.color)).border(if (vm.wall == w) 3.dp else 1.dp, if (vm.wall == w) Color.White else Color(0x55FFFFFF), CircleShape).clickable(onClickLabel = w.label) { vm.wall = w }, contentAlignment = Alignment.Center) { if (w == ShadowWall.MINE) Text("🏠", fontSize = 15.sp) } }
                }
                RoundIcon(Icons.Filled.Palette, "Wall colour") { walls = !walls }
            }
            RoundIcon(if (vm.music) Icons.Filled.MusicNote else Icons.Filled.MusicOff, "Music in the video") { vm.music = !vm.music; Toast.makeText(ctx, if (vm.music) "Music will be in your video" else "No music in your video", Toast.LENGTH_SHORT).show() }
        }
        if (doing == Doing.COUNT_LESSON || doing == Doing.COUNT_REC) Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("$count", color = Color.White, fontSize = 120.sp, fontWeight = FontWeight.Black); Hint(if (doing == Doing.COUNT_LESSON) "Get ready to dance!" else "Stand still, arms down")
        }
        if (doing == Doing.LESSON) Column(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 70.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(contentAlignment = Alignment.Center) { CircularProgressIndicator({ (lesson / LESSON).coerceIn(0f, 1f) }, Modifier.size(74.dp), color = CvColors.Pink, strokeWidth = 7.dp, trackColor = Color(0x55FFFFFF)); Text("${(LESSON - lesson).toInt() + 1}", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Black) }; Hint("Dance now! Your shadow learns it")
        }
        Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 18.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(13.dp)) {
            if (doing == Doing.LOOK) {
                val text = when { seen == 0 -> "Step into the picture"; seen == 2 -> "Step back a little"; vm.move == ShadowMove.MINE && taught -> "Now stand still and record"; help -> vm.move.help; else -> null }
                if (text != null) Hint(text, Modifier.padding(horizontal = 20.dp))
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ShadowMove.entries.forEach { m ->
                        val on = m == vm.move
                        Column(Modifier.width(84.dp).clip(RoundedCornerShape(18.dp)).background(if (on) Color(0xE64A2380) else Color(0xA6140A24)).border(if (on) 2.dp else 1.dp, if (on) CvColors.Pink else Color(0x33FFFFFF), RoundedCornerShape(18.dp)).clickable { vm.move = m; scene.restart(.5f) }.padding(vertical = 9.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(m.emoji, fontSize = 25.sp); Text(m.label, color = Color.White, fontSize = 12.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
                        }
                    }
                }
                if (vm.move == ShadowMove.MINE && !taught) Text("Teach it my dance", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clip(RoundedCornerShape(30.dp)).background(CvColors.Gradient).clickable { doing = Doing.COUNT_LESSON }.padding(horizontal = 30.dp, vertical = 17.dp))
                else Row(verticalAlignment = Alignment.CenterVertically) {
                    val again2 = vm.move == ShadowMove.MINE
                    if (again2) Text("New dance", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.width(92.dp).clip(RoundedCornerShape(20.dp)).background(Color(0xA6140A24)).clickable { taught = false; doing = Doing.COUNT_LESSON }.padding(vertical = 10.dp))
                    RecButton { doing = Doing.COUNT_REC }; if (again2) Spacer(Modifier.width(92.dp))
                }
            }
            if (doing == Doing.REC) Box(Modifier.size(78.dp).clip(CircleShape).background(Color(0x55FFFFFF)).border(4.dp, Color.White, CircleShape).semantics { contentDescription = "Stop" }.clickable { stop() }, contentAlignment = Alignment.Center) { Box(Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFFF2284B))) }
        }
        if (doing == Doing.SAVING) Box(Modifier.fillMaxSize().background(Color(0x66000000)), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Color.White) }
        if (broken) CameraBroken(again)
    }
}

@Composable
private fun Clock(began: Long) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }; LaunchedEffect(began) { while (true) { now = System.currentTimeMillis(); delay(200) } }; val s = ((now - began) / 1000).coerceAtLeast(0)
    Row(Modifier.clip(RoundedCornerShape(50)).background(Color(0x99000000)).padding(horizontal = 13.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(9.dp).clip(CircleShape).background(Color(0xFFF2284B))); Text("  %d:%02d".format(s / 60, s % 60), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
}

@Composable
internal fun CameraBroken(again: () -> Unit) {
    Column(Modifier.fillMaxSize().background(CvColors.Background).padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically)) {
        Text("The camera could not start", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text("Close other apps that use the camera and try again.", color = CvColors.TextSecondary, fontSize = 15.sp, textAlign = TextAlign.Center)
        BigButton("Try again", Icons.Filled.Refresh, CvColors.Gradient) { again() }
    }
}
