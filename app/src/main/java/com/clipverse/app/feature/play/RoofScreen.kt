package com.clipverse.app.feature.play

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlipCameraAndroid
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private val Dark = Brush.verticalGradient(listOf(Color(0xFF1A0B2E), CvColors.Background, CvColors.Background))
private val Whats = Brush.horizontalGradient(listOf(Color(0xFF1FAF54), Color(0xFF25D366)))

/**
 * One Roof: everybody records a few seconds where they are, the film shows all of them at one table.
 * [start] = a code from a link (https://v.clipverse.click/r/<code>).
 */
@Composable
fun RoofScreen(start: String?, onBack: () -> Unit, onPost: (Uri) -> Unit, vm: RoofViewModel = viewModel()) {
    val ctx = LocalContext.current; var used by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(start) { if (!start.isNullOrBlank() && used != start) { used = start; vm.openCode(start) } }
    LaunchedEffect(vm.step) { if (vm.withAd && vm.step == RoofViewModel.Step.HOUSE) ExportAd.preloadOne(ctx) }
    fun back() { when (vm.step) { RoofViewModel.Step.HOME -> onBack(); RoofViewModel.Step.HOUSE -> if (vm.busy != null) { vm.cancel(); if (vm.house == null) vm.home() } else vm.home(); RoofViewModel.Step.CAMERA -> if (vm.house?.people.isNullOrEmpty() && vm.house?.mine != false) vm.home() else vm.step = RoofViewModel.Step.HOUSE; RoofViewModel.Step.FILM -> { vm.cancel(); vm.step = RoofViewModel.Step.HOUSE } } }
    BackHandler { back() }
    when (vm.step) {
        RoofViewModel.Step.HOME -> RoofHome(vm, onBack)
        RoofViewModel.Step.HOUSE -> HousePage(vm) { back() }
        RoofViewModel.Step.CAMERA -> NeedsCamera("The camera sees you and puts you at the table. Your real room is never sent, only you.", { back() }) { mic -> var round by remember { mutableIntStateOf(0) }; key(round) { RoofCamera(vm, mic, { back() }) { round++ } } }
        RoofViewModel.Step.FILM -> Column(Modifier.fillMaxSize().background(Dark).statusBarsPadding()) {
            Head("Your film 🎬", { back() }); val f = vm.film
            if (f != null) Finished(f, vm.saved, vm::save, vm.filmWords(), onPost, "Back to the table", Icons.Filled.PersonAdd) { back() }
            else if (vm.busy == null && vm.problem != null) Column(Modifier.weight(1f).fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) { Text(vm.problem!!, color = Color.White, fontSize = 17.sp, textAlign = TextAlign.Center); BigButton("Try again", Icons.Filled.Refresh, CvColors.Gradient) { vm.makeFilm() } }
            else Working(vm.busy ?: "Seating everybody", vm.percent, Modifier.weight(1f).fillMaxWidth()) { back() }
        }
    }
}

// ------------------------------------------------------------------------------------------------ the room as a picture

private class RoomBits(val wall: Bitmap, val sofa: Bitmap, val table: Bitmap)

/** The room with the people who are there. [plus] = the free seats can be touched. */
@Composable
internal fun RoomPicture(room: Room, words: String, people: List<Pair<Bitmap?, GuestInfo>>, modifier: Modifier = Modifier, cam: Cam = RoofPlan.WIDE, seats: List<Seat> = RoofPlan.seats(people.size), free: Seat? = null, ghosts: Int = 0, onFree: () -> Unit = {}) {
    val ctx = LocalContext.current; val app = ctx.applicationContext
    val bits by produceState<RoomBits?>(null, room) { value = withContext(Dispatchers.IO) { runCatching { RoomBits(RoofArt.layer(app, room, "wall", true), RoofArt.layer(app, room, "sofa", true), RoofArt.layer(app, room, "table", true)) }.getOrNull() } }
    val title by produceState<Bitmap?>(null, room, words) { delay(120); value = withContext(Dispatchers.Default) { RoofArt.title(app, room, words) } }
    BoxWithConstraints(modifier.background(Color(0xFF123A35))) {
        val wide = maxWidth
        Canvas(Modifier.fillMaxSize()) {
            val b = bits ?: return@Canvas; val k = size.width / 720f; val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
            drawIntoCanvas { c ->
                // in a lower frame the middle of the camera is the middle of the frame
                val n = c.nativeCanvas; n.save(); n.translate(0f, (size.height - 1280f * k) / 2)
                fun put(m: Bitmap, q: Place) = n.drawBitmap(m, null, RectF(q.x * k, q.y * k, (q.x + q.w) * k, (q.y + q.h) * k), p)
                put(b.wall, RoofPlan.seen(RoofPlan.LAYER, cam, RoofPlan.WALL)); title?.let { t -> put(t, RoofPlan.seen(Place(room.tx - t.width / 4f, room.ty - t.height / 4f, t.width / 2f, t.height / 2f), cam, RoofPlan.WALL)) }
                fun row(front: Boolean) { for (i in people.indices.filter { seats[it].front == front }.sortedByDescending { kotlin.math.abs(seats[it].x) }) people[i].first?.let { s -> put(s, RoofPlan.seen(RoofPlan.place(people[i].second, seats[i]), cam, if (front) RoofPlan.FRONT else RoofPlan.BACK)) } }
                row(false); put(b.sofa, RoofPlan.seen(RoofPlan.LAYER, cam, RoofPlan.SOFA)); row(true)
                // before anybody is there: soft outlines show where people will sit
                if (ghosts > 0) { p.color = 0x38FFFFFF; for (g in RoofPlan.seats(ghosts)) { val f = RoofPlan.faceAt(g); val d = if (g.front) RoofPlan.FRONT else RoofPlan.BACK; val q = RoofPlan.seen(Place(f.cx, f.cy, f.w, f.h), cam, d); val e = q.w * k; val x = q.x * k; val y = q.y * k
                    val o = android.graphics.Path().apply { addOval(RectF(x - .62f * e, y - .86f * e, x + .62f * e, y + .74f * e), android.graphics.Path.Direction.CW) }; o.op(android.graphics.Path().apply { addRoundRect(RectF(x - 1.45f * e, y + .98f * e, x + 1.45f * e, y + 7f * e), 1.05f * e, 1.05f * e, android.graphics.Path.Direction.CW) }, android.graphics.Path.Op.UNION); o.op(android.graphics.Path().apply { addRect(x - .28f * e, y + .5f * e, x + .28f * e, y + 1.3f * e, android.graphics.Path.Direction.CW) }, android.graphics.Path.Op.UNION); n.drawPath(o, p) }; p.color = -0x1000000 }
                put(b.table, RoofPlan.seen(RoofPlan.LAYER, cam, RoofPlan.TABLE)); n.restore()
            }
        }
        if (free != null) {
            val f = RoofPlan.faceAt(free); val q = RoofPlan.seen(Place(f.cx, f.cy, 0f, 0f), cam, if (free.front) RoofPlan.FRONT else RoofPlan.BACK)
            Box(Modifier.offset(wide * (q.x / 720f) - 24.dp, wide * (q.y / 720f) - 24.dp).size(48.dp).clip(CircleShape).background(Color(0xCCD13FC8)).border(2.dp, Color.White, CircleShape).clickable(onClickLabel = "Add somebody", onClick = onFree), contentAlignment = Alignment.Center) { Icon(Icons.Filled.Add, "Add somebody", tint = Color.White) }
        }
    }
}

// ------------------------------------------------------------------------------------------------ 1. which room

@Composable
private fun RoofHome(vm: RoofViewModel, onBack: () -> Unit) {
    val ctx = LocalContext.current; var code by rememberSaveable { mutableStateOf("") }; var askCode by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(Dark).statusBarsPadding().imePadding()) {
        Head("One Roof", onBack)
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Family in different cities? Everybody records 10 seconds, ClipVerse seats you all at one table.", color = CvColors.TextSecondary, fontSize = 14.5.sp, lineHeight = 20.sp)
            RoomPicture(vm.room, vm.words, emptyList(), Modifier.fillMaxWidth().aspectRatio(.98f).clip(RoundedCornerShape(24.dp)), Cam(.92f, 360f, 612f), ghosts = 3)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) { Room.entries.forEach { r ->
                val on = vm.room == r
                Column(Modifier.weight(1f).clickable { vm.choose(r) }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().aspectRatio(1.15f).clip(RoundedCornerShape(16.dp)).background(Color(0xFF241A38)).border(if (on) 3.dp else 1.dp, if (on) CvColors.Pink else CvColors.Outline, RoundedCornerShape(16.dp))) { roomSmall(r)?.let { Image(it.asImageBitmap(), r.label, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
                    Text(r.label, color = if (on) Color.White else CvColors.TextSecondary, fontSize = 12.5.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1, modifier = Modifier.padding(top = 5.dp))
                }
            } }
            NameField("Words on the wall", vm.words, vm.room.title, vm::words)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { NameField("Your name", vm.name, "Name", vm::name, Modifier.weight(1f)); NameField("City", vm.place, "City", vm::place, Modifier.weight(1f)) }
            if (!askCode) Text("Somebody saved you a seat? Enter the code", color = CvColors.TextSecondary, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { askCode = true }.padding(vertical = 9.dp))
            else Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                NameField("Code or link", code, "aB3xY7k2", { code = it }, Modifier.weight(1f))
                Text("Open", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.padding(top = 7.dp).clip(RoundedCornerShape(24.dp)).background(CvColors.Gradient).clickable { val c = TogetherApi.codeOf(code); if (c == null || c.first == "c") Toast.makeText(ctx, "That is not a One Roof code.", Toast.LENGTH_SHORT).show() else vm.openCode(c.second) }.padding(horizontal = 20.dp, vertical = 14.dp))
            }
            if (vm.houses.isNotEmpty()) { Label("My rooms"); vm.houses.forEach { h -> key(h.id) {
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color(0xFF1C1430)).clickable { vm.show(h) }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(h.room.emoji, fontSize = 27.sp, modifier = Modifier.width(44.dp)); Column(Modifier.weight(1f)) { Text(h.words, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(if (h.people.isEmpty()) "Nobody yet" else h.people.joinToString(", ") { it.name }, color = CvColors.TextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp)) }
                    Icon(Icons.Filled.Close, "Remove", tint = CvColors.TextSecondary, modifier = Modifier.size(36.dp).clip(CircleShape).clickable { vm.remove(h) }.padding(9.dp))
                }
            } } }
            Spacer(Modifier.height(4.dp))
        }
        // always in sight, also on small phones and while somebody writes
        Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp)) { BigButton("Take my seat", Icons.Filled.PhotoCamera, CvColors.Gradient) { vm.open() } }
    }
}

// ------------------------------------------------------------------------------------------------ 2. the table

@Composable
private fun HousePage(vm: RoofViewModel, onBack: () -> Unit) {
    val ctx = LocalContext.current; val h = vm.house; var ask by remember { mutableStateOf<Visitor?>(null) }; val busy = vm.busy != null
    val resumed = rememberResumed(); LaunchedEffect(resumed, h?.code) { while (resumed) { delay(12_000); vm.refresh() } }
    Column(Modifier.fillMaxSize().background(Dark).statusBarsPadding()) {
        Head(h?.words ?: "One Roof", onBack)
        if (h == null) { val b = vm.busy; if (b != null) Working(b, vm.percent, Modifier.weight(1f).fillMaxWidth()) { onBack() } else Column(Modifier.weight(1f).fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) { Text(vm.problem ?: "Nothing here.", color = Color.White, fontSize = 17.sp, lineHeight = 24.sp, textAlign = TextAlign.Center); BigButton("Open my own room", null, CvColors.Gradient) { vm.home() } }; return@Column }
        val me = h.people.any { it.key.isNotBlank() || it.id.isBlank() }; val n = h.people.size
        Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
            // one seat more than people: the free one has a plus
            val seats = RoofPlan.seats(if (n < RoofPlan.MOST) n + 1 else n); val people = remember(h, vm.drawn) { h.people.map { vm.still(it) to it.info } }
            RoomPicture(h.room, h.words, people, Modifier.aspectRatio(9f / 16f).clip(RoundedCornerShape(18.dp)), RoofPlan.family(maxOf(3, seats.size)), seats, seats.getOrNull(n).takeIf { !busy }) { vm.sit(me) }
            vm.busy?.let { Working(it, vm.percent, Modifier.fillMaxSize()) { vm.cancel() } }
        }
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(9.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (n > 0) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                h.people.forEach { p -> Row(Modifier.clip(RoundedCornerShape(50)).background(Color(0xFF241A38)).clickable { ask = p }.padding(start = 13.dp, end = 13.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) { Text(p.name, color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold); if (p.place.isNotBlank()) Text("  ${p.place}", color = CvColors.TextSecondary, fontSize = 12.sp) } }
            }
            vm.problem?.let { Text(it, color = CvColors.Error, fontSize = 14.sp, lineHeight = 19.sp, textAlign = TextAlign.Center) }
            if (!me) {
                Text(if (h.host.isBlank()) "A seat is free for you" else "${h.host} saved you a seat", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                BigButton("Take my seat", Icons.Filled.PhotoCamera, CvColors.Gradient) { if (!busy) vm.sit(false) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { if (n > 0) Small("See the film", Icons.Filled.Movie, Modifier.weight(1f)) { if (!busy) film(vm, ctx) }; Small("Report", Icons.Filled.Close, Modifier.weight(1f)) { if (!busy) vm.report() } }
            } else {
                BigButton("Invite the family", Icons.Filled.Share, Whats) { if (!busy) vm.invite { sendText(ctx, it) } }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!vm.full) Small("Add someone here", Icons.Filled.PersonAdd, Modifier.weight(1f)) { if (!busy) vm.sit(true) }
                    Row(Modifier.weight(1f).height(46.dp).clip(RoundedCornerShape(23.dp)).background(CvColors.Gradient).clickable { if (!busy) film(vm, ctx) }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) { Icon(Icons.Filled.Movie, null, tint = Color.White, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(7.dp)); Text("Make the film", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1) }
                }
            }
        }
    }
    ask?.let { p -> AlertDialog(onDismissRequest = { ask = null }, containerColor = CvColors.Surface, title = { Text(p.name, color = Color.White) }, text = { Text(if (vm.may(p)) "Take this person away from the table? The recording is deleted." else "Only ${p.name} or the host can do that.", color = CvColors.TextSecondary) },
        confirmButton = { if (vm.may(p)) TextButton(onClick = { vm.stand(p); ask = null }) { Text("Take away", color = CvColors.Error) } }, dismissButton = { TextButton(onClick = { ask = null }) { Text("Keep", color = Color.White) } }) }
}
private fun film(vm: RoofViewModel, ctx: android.content.Context) { val ad = vm.withAd; vm.makeFilm(); if (ad) ExportAd.showOne(findActivity(ctx)) }

// ------------------------------------------------------------------------------------------------ 3. sitting down

private enum class Sit { WHO, AIM, COUNT, SMILE, SAY, WAVE, SAVING }
private const val SMILE_S = 3.2f; private const val SAY_S = 8f; private const val WAVE_S = 2.8f

@Composable
private fun RoofCamera(vm: RoofViewModel, mic: Boolean, onBack: () -> Unit, again: () -> Unit) {
    val ctx = LocalContext.current; val view = LocalView.current; val main = remember { Handler(Looper.getMainLooper()) }; val h = vm.house ?: return
    var sit by remember { mutableStateOf(if (vm.other || !h.mine && vm.name.isBlank()) Sit.WHO else Sit.AIM) }; var front by rememberSaveable { mutableStateOf(true) }; var count by remember { mutableIntStateOf(3) }; var part by remember { mutableFloatStateOf(0f) }; var seen by remember { mutableIntStateOf(-1) }
    var broken by remember { mutableStateOf(false) }; var alive by remember { mutableStateOf(true) }; var done by remember { mutableStateOf(false) }; var child by remember { mutableStateOf(false) }
    val sounds = remember { PlaySounds(ctx).apply { load("tick", "go") } }; val file = remember { vm.newFile() }; val rec = remember { arrayOfNulls<PlayRecorder>(1) }; val still = remember { arrayOfNulls<Bitmap>(1) }
    val scene = remember {
        val n = h.people.size; val seats = RoofPlan.seats(n + 1); val others = h.people.mapIndexedNotNull { i, p -> vm.still(p)?.let { RoofScene.Other(it, p.info, seats[i]) } }
        RoofScene(ctx, h.room, h.words, seats[n], others)
    }
    fun fail(why: Throwable) { if (!alive || broken) return; broken = true; CrashReport.crumb("one roof: ${why.javaClass.simpleName} ${why.message}") }
    val engine = remember { PlayEngine(scene) { why -> main.post { fail(why) } }.also { e -> scene.post = { b -> e.post(b) }; scene.onSeen = { s -> main.post { seen = s } }; scene.onStill = { b -> main.post { still[0] = b } } } }
    DisposableEffect(Unit) { onDispose { alive = false; sounds.release(); engine.close() } }
    fun bad() { file.delete(); Toast.makeText(ctx, "That did not work. Please try again.", Toast.LENGTH_SHORT).show(); again() }
    fun start() {
        try {
            val r = PlayRecorder(file, RoofPainter.PW, RoofPainter.PH, mic, 2_900_000) { ok, _ -> engine.post { val i = scene.info(); main.post { if (alive) { if (ok && i != null) vm.taken(file, i, still[0]) else bad() } } } }
            rec[0] = r; scene.on = true; engine.record(r); view.feel(true); sit = Sit.SMILE
        } catch (e: Throwable) { fail(e) }
    }
    LaunchedEffect(child) { scene.child = child }
    val resumed = rememberResumed(); LaunchedEffect(resumed) { if (!resumed && (sit == Sit.COUNT || sit == Sit.SMILE || sit == Sit.SAY || sit == Sit.WAVE)) again() }
    LaunchedEffect(sit) {
        suspend fun run(seconds: Float) { val t0 = System.currentTimeMillis(); done = false; while (true) { part = (System.currentTimeMillis() - t0) / 1000f; if (part >= seconds || done) break; delay(40) } }
        when (sit) {
            Sit.COUNT -> { for (i in 3 downTo 1) { count = i; sounds.play("tick", .5f); delay(850) }; start() }
            Sit.SMILE -> { run(SMILE_S); rec[0]?.sync(); scene.mark(); view.feel(); sit = Sit.SAY }
            Sit.SAY -> { run(SAY_S); rec[0]?.sync(); scene.mark(); view.feel(); sit = Sit.WAVE }
            Sit.WAVE -> { run(WAVE_S); sit = Sit.SAVING; engine.endRecord(); view.feel(true) }
            else -> Unit
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        PlayCamera(engine, front, Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) { fail(it) }
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundIcon(Icons.Filled.Close, "Close") { onBack() }; Spacer(Modifier.weight(1f)); if (sit == Sit.AIM) RoundIcon(Icons.Filled.FlipCameraAndroid, "Flip camera") { front = !front }
        }
        if (sit == Sit.COUNT) Text("$count", color = Color.White, fontSize = 120.sp, fontWeight = FontWeight.Black, modifier = Modifier.align(Alignment.Center))
        val recording = sit == Sit.SMILE || sit == Sit.SAY || sit == Sit.WAVE
        if (recording) Column(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 66.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val all = when (sit) { Sit.SMILE -> SMILE_S; Sit.SAY -> SAY_S; else -> WAVE_S }
            Box(contentAlignment = Alignment.Center) { CircularProgressIndicator({ (part / all).coerceIn(0f, 1f) }, Modifier.size(66.dp), color = Color(0xFFF2284B), strokeWidth = 6.dp, trackColor = Color(0x66FFFFFF)); Text(when (sit) { Sit.SMILE -> "😊"; Sit.SAY -> "🎤"; else -> "👋" }, fontSize = 27.sp) }
            Hint(when (sit) { Sit.SMILE -> "Smile into the camera"; Sit.SAY -> "Now say something to everybody"; else -> "Wave and shout: ${h.room.greeting}" }, Modifier.padding(horizontal = 24.dp))
        }
        Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 22.dp, start = 16.dp, end = 16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (sit == Sit.AIM) {
                Hint(when (seen) { 0 -> "Look into the camera"; 2 -> "Hold the phone further away"; 3 -> "Come a little closer"; 4 -> "Move to the middle"; else -> "This is your seat! Smile, say something, wave" })
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (child) "👧 Child" else "🧑 Adult", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.width(88.dp).clip(RoundedCornerShape(20.dp)).background(Color(0xA6140A24)).clickable { child = !child }.padding(vertical = 10.dp))
                    Spacer(Modifier.width(12.dp)); RecButton { if (seen == 0 || seen < 0) Toast.makeText(ctx, "Your face is not seen yet.", Toast.LENGTH_SHORT).show() else sit = Sit.COUNT }; Spacer(Modifier.width(100.dp))
                }
            }
            if (sit == Sit.SAY && part > 1.2f) Text("Done", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clip(RoundedCornerShape(28.dp)).background(Color(0xFFD13FC8)).clickable { done = true }.padding(horizontal = 34.dp, vertical = 15.dp))
        }
        if (sit == Sit.SAVING) Box(Modifier.fillMaxSize().background(Color(0x66000000)), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Color.White) }
        if (sit == Sit.WHO) Box(Modifier.fillMaxSize().background(Color(0xB3080312)).imePadding(), contentAlignment = Alignment.Center) {
            Column(Modifier.fillMaxWidth().statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 64.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (vm.other) "Who sits down now?" else "Welcome to \"${h.words}\"", color = Color.White, fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (vm.other) { NameField("Name", vm.otherName, "Ammi", { vm.otherName = it.take(22) }, Modifier.weight(1f)); NameField("City", vm.otherPlace, "City", { vm.otherPlace = it.take(22) }, Modifier.weight(1f)) }
                    else { NameField("Your name", vm.name, "Name", vm::name, Modifier.weight(1f)); NameField("City", vm.place, "City", vm::place, Modifier.weight(1f)) }
                }
                BigButton("Take a seat", Icons.Filled.PlayArrow, CvColors.Gradient) { sit = Sit.AIM }
            }
        }
        if (broken) CameraBroken(again)
    }
}
