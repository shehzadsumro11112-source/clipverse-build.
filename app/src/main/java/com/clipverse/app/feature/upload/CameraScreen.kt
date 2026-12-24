package com.clipverse.app.feature.upload

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.FlipCameraAndroid
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.feature.glam.GlamEffect
import com.clipverse.app.feature.glam.GlamEngine
import com.clipverse.app.feature.glam.GlamPanel
import com.clipverse.app.feature.glam.GlamSettings
import com.clipverse.app.feature.glam.GlamSheet
import com.clipverse.app.feature.glam.HideStyle
import com.clipverse.app.feature.glam.VoiceFx
import com.clipverse.app.feature.glam.VoiceStyle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/*
 * ClipVerse's own camera (Record a video), TikTok / CapCut style:
 *  - flip front / back, flash (torch), timer 3 s / 10 s, length 15 s / 60 s / 3 min
 *  - tap the big button to record, tap again to pause, record more parts, then the tick
 *  - Glam (make-up, jewellery, smooth skin), Hide My Face and a changed voice (feature/glam); they start only when they are chosen
 * [onDone] gets the video file; [onFallback] = the phone's own camera app (when permission is refused or the camera fails).
 */
@Composable
fun CameraScreen(onDone: (Uri) -> Unit, onClose: () -> Unit, onFallback: () -> Unit, open: GlamSheet? = null) {
    val ctx = LocalContext.current
    fun granted(p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED
    var camOk by remember { mutableStateOf(granted(Manifest.permission.CAMERA)) }
    var micOk by remember { mutableStateOf(granted(Manifest.permission.RECORD_AUDIO)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        camOk = r[Manifest.permission.CAMERA] ?: granted(Manifest.permission.CAMERA)
        micOk = r[Manifest.permission.RECORD_AUDIO] ?: granted(Manifest.permission.RECORD_AUDIO)
        if (!camOk) onFallback()
    }
    LaunchedEffect(Unit) { if (!camOk || !micOk) ask.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) }
    BackHandler(onBack = onClose)
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (camOk) CameraBody(micOk, onDone, onClose, onFallback, open)
    }
}

@SuppressLint("MissingPermission")
@Composable
private fun CameraBody(withAudio: Boolean, onDone: (Uri) -> Unit, onClose: () -> Unit, onFallback: () -> Unit, open: GlamSheet?) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var front by remember { mutableStateOf(false) }
    var wide by remember { mutableStateOf(false) }             // false = 9:16 (standing), true = 16:9 (phone turned sideways)
    var deviceRot by remember { mutableIntStateOf(android.view.Surface.ROTATION_0) }
    // how the phone is held (the screen itself stays upright): a 16:9 video follows it, so the picture is never sideways
    DisposableEffect(Unit) {
        val l = object : android.view.OrientationEventListener(ctx) {
            override fun onOrientationChanged(o: Int) {
                if (o == ORIENTATION_UNKNOWN) return
                deviceRot = when (o) {
                    in 45..134 -> android.view.Surface.ROTATION_270
                    in 135..224 -> android.view.Surface.ROTATION_180
                    in 225..314 -> android.view.Surface.ROTATION_90
                    else -> android.view.Surface.ROTATION_0
                }
            }
        }
        if (l.canDetectOrientation()) l.enable()
        onDispose { l.disable() }
    }
    var torch by remember { mutableStateOf(false) }
    var timer by remember { mutableIntStateOf(0) }            // 0, 3, 10 seconds
    var limitSec by remember { mutableIntStateOf(60) }
    var countdown by remember { mutableIntStateOf(0) }
    var recording by remember { mutableStateOf<Recording?>(null) }
    var paused by remember { mutableStateOf(false) }
    var recordedMs by remember { mutableLongStateOf(0L) }
    var finishing by remember { mutableStateOf(false) }
    val file = remember { File(File(ctx.cacheDir, "camera").apply { mkdirs() }, "rec_${System.currentTimeMillis()}.mp4") }
    val previewView = remember { PreviewView(ctx).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
    var camera by remember { mutableStateOf<Camera?>(null) }
    val capture = remember {
        VideoCapture.withOutput(Recorder.Builder().setQualitySelector(QualitySelector.from(Quality.FHD, androidx.camera.video.FallbackStrategy.lowerQualityOrHigherThan(Quality.SD))).build())
    }

    // ---- Glam Camera and Hide My Face. The engine starts only when one of them is chosen; without it the camera works as always.
    val scope = rememberCoroutineScope()
    val main = remember { android.os.Handler(android.os.Looper.getMainLooper()) }
    var engine by remember { mutableStateOf<GlamEngine?>(null) }
    var glam by remember { mutableStateOf(GlamSettings(smooth = 0f)) }
    var sheet by remember { mutableStateOf<GlamSheet?>(null) }
    var voice by remember { mutableStateOf(VoiceStyle.ORIGINAL) }
    var faces by remember { mutableIntStateOf(-1) }
    var discard by remember { mutableStateOf(false) }           // the recording that is just ending must not be used
    var voiceAt by remember { mutableIntStateOf(-1) }           // the voice is being changed: percent
    var voiceFailed by remember { mutableStateOf(false) }
    var askLeave by remember { mutableStateOf(false) }

    fun change(s: GlamSettings) { glam = s; engine?.settings = s }
    /** the effects do not work on this phone: back to the normal camera, and never with a face that should be hidden */
    fun effectsFailed(e: GlamEngine, why: Throwable) {
        if (engine !== e) return
        com.clipverse.app.core.util.CrashReport.crumb("glam camera failed: ${why.javaClass.simpleName} ${why.message}")
        if (recording != null) { discard = true; recording?.stop() }
        val hid = glam.hiding
        engine = null; glam = GlamSettings(smooth = 0f); sheet = null; faces = -1
        android.widget.Toast.makeText(ctx, if (hid) "Hide My Face does not work on this phone." else "Camera effects do not work on this phone.", android.widget.Toast.LENGTH_LONG).show()
    }
    fun openSheet(k: GlamSheet) {
        sheet = k
        if (k == GlamSheet.VOICE) return
        if (engine == null) {
            if (recording != null) return
            val e = GlamEngine { why -> main.post { engine?.let { effectsFailed(it, why) } } }
            val am = ctx.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager
            val mem = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
            if (am.isLowRamDevice || mem.totalMem < 3_400_000_000L || Runtime.getRuntime().availableProcessors() < 8) e.maxSide = 1280
            e.onFaces = { n -> main.post { faces = n } }
            // the first look: natural for Glam, blur for Hide My Face, so something happens at once
            glam = if (k == GlamSheet.GLAM) GlamSettings(lookId = "natural") else GlamSettings(smooth = 0f, hide = HideStyle.BLUR)
            e.settings = glam; engine = e
            front = true; torch = false
        } else if (k == GlamSheet.HIDE && !glam.hiding) change(glam.copy(hide = HideStyle.BLUR))
        else if (k == GlamSheet.GLAM && !glam.hiding && glam.plain) change(GlamSettings(lookId = "natural"))
    }
    LaunchedEffect(Unit) { if (open != null) openSheet(open) }
    DisposableEffect(Unit) { onDispose { engine?.close() } }

    // bind the camera (again when it is flipped or the effects start; not while recording)
    DisposableEffect(front, engine) {
        val e = engine
        val future = ProcessCameraProvider.getInstance(ctx)
        var provider: ProcessCameraProvider? = null
        var gone = false
        future.addListener({
            if (gone) return@addListener
            try {
                provider = future.get()
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                provider?.unbindAll()
                val which = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                camera = if (e == null) provider?.bindToLifecycle(owner, which, preview, capture)
                else provider?.bindToLifecycle(owner, which, androidx.camera.core.UseCaseGroup.Builder().addUseCase(preview).addUseCase(capture)
                    .addEffect(GlamEffect.of(e) { why -> main.post { effectsFailed(e, why) } }).build())
                camera?.cameraControl?.enableTorch(torch && !front)
            } catch (x: Exception) {
                com.clipverse.app.core.util.CrashReport.crumb("camera bind failed: ${x.message}")
                if (e != null) effectsFailed(e, x) else onFallback()
            }
        }, ContextCompat.getMainExecutor(ctx))
        onDispose { gone = true; runCatching { provider?.unbindAll() }; if (e != null && engine !== e) e.close() }
    }
    // the way the phone is held: a face can only be found when it stands upright
    LaunchedEffect(engine, camera, deviceRot) { val c = camera; val e = engine; if (c != null && e != null) e.turn = c.cameraInfo.getSensorRotationDegrees(deviceRot) }
    LaunchedEffect(torch, camera) { runCatching { camera?.cameraControl?.enableTorch(torch && !front) } }

    /** hands the video on, with the chosen voice. If that fails the user decides; the real voice is never used by itself. */
    fun deliver(v: VoiceStyle) {
        voiceFailed = false
        if (v == VoiceStyle.ORIGINAL) { onDone(Uri.fromFile(file)); return }
        voiceAt = 0
        scope.launch {
            try {
                val f = VoiceFx.apply(ctx, file, v) { voiceAt = it }
                file.delete(); onDone(Uri.fromFile(f))
            } catch (c: CancellationException) { throw c }
            catch (x: Exception) { com.clipverse.app.core.util.CrashReport.crumb("voice failed: ${x.message}"); voiceAt = -1; voiceFailed = true }
        }
    }
    fun startRecording() {
        // 9:16 = always a standing video; 16:9 = a lying video, turned the way the phone is held (sideways left / right)
        capture.targetRotation = if (!wide) android.view.Surface.ROTATION_0
            else if (deviceRot == android.view.Surface.ROTATION_270) android.view.Surface.ROTATION_270 else android.view.Surface.ROTATION_90
        val pending = capture.output.prepareRecording(ctx, FileOutputOptions.Builder(file).build())
        recording = (if (withAudio) pending.withAudioEnabled() else pending).start(ContextCompat.getMainExecutor(ctx)) { ev ->
            when (ev) {
                is VideoRecordEvent.Status -> recordedMs = ev.recordingStats.recordedDurationNanos / 1_000_000L
                is VideoRecordEvent.Finalize -> {
                    recording = null
                    if (discard) { discard = false; finishing = false; recordedMs = 0L; file.delete() }
                    else if (!ev.hasError() || ev.error == VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED) {
                        if (file.length() > 0) deliver(if (withAudio) voice else VoiceStyle.ORIGINAL)
                    } else {
                        finishing = false
                        android.widget.Toast.makeText(ctx, "Recording failed. Please try again.", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
                else -> Unit
            }
        }
        paused = false
    }
    fun finish() { if (recording != null) { finishing = true; recording?.stop() } }
    /** X or back: an open list closes first; something that is already recorded is never lost without a question */
    fun leave() {
        when {
            finishing || voiceAt >= 0 || voiceFailed -> Unit
            sheet != null -> sheet = null
            recording != null -> { if (!paused) { recording?.pause(); paused = true }; askLeave = true }
            else -> onClose()
        }
    }
    BackHandler { leave() }

    // timer countdown, then record
    LaunchedEffect(countdown) {
        if (countdown > 0) { delay(1000); countdown--; if (countdown == 0) { if (recording == null) startRecording() else { recording?.resume(); paused = false } } }
    }
    // length limit
    LaunchedEffect(recordedMs) { if (recording != null && recordedMs >= limitSec * 1000L) finish() }

    fun onShutter() {
        when {
            countdown > 0 -> countdown = 0
            recording == null -> if (timer > 0) countdown = timer else startRecording()
            paused -> if (timer > 0) countdown = timer else { recording?.resume(); paused = false }
            else -> { recording?.pause(); paused = true }
        }
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView({ previewView }, Modifier.fillMaxSize())
        // a tap on the picture closes the open list
        if (sheet != null) Box(Modifier.fillMaxSize().clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) { sheet = null })

        // progress bar (how much of the length is used)
        Box(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 6.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x55FFFFFF))) {
            Box(Modifier.fillMaxWidth((recordedMs / (limitSec * 1000f)).coerceIn(0f, 1f)).height(4.dp).background(CvColors.Gradient))
        }
        // top bar
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 16.dp, start = 8.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            CamIcon(Icons.Filled.Close, "Close") { leave() }
            Spacer(Modifier.weight(1f))
            Text(fmt(recordedMs), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.size(44.dp))
        }
        // what is on: makes sure that nobody forgets it
        Column(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 66.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (glam.hiding) Pill("Face hidden", CvColors.Pink)
            if (voice != VoiceStyle.ORIGINAL && withAudio) Pill(if (voice == VoiceStyle.MUTE) "No sound" else "Voice: ${voice.label}", Color(0x99000000))
            // a moment later, so it does not flicker
            var hint by remember { mutableStateOf<String?>(null) }
            LaunchedEffect(faces, glam.hiding, glam.plain, engine) {
                hint = null
                if (engine != null && faces == 0 && !glam.plain) { delay(if (glam.hiding) 500 else 1500); hint = if (glam.hiding) "No face found: the whole picture is hidden" else "Show your face to the camera" }
            }
            hint?.let { Pill(it, Color(0x99000000)) }
        }
        // right side tools (hidden while recording and while a list is open)
        if ((recording == null || paused) && sheet == null) Column(
            Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(end = 10.dp, top = 70.dp), verticalArrangement = Arrangement.spacedBy(13.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (recording == null || engine != null) {
                CamTool(Icons.Filled.AutoAwesome, "Glam", engine != null && !glam.hiding && !glam.plain) { openSheet(GlamSheet.GLAM) }
                CamTool(Icons.Filled.VisibilityOff, "Hide face", glam.hiding) { openSheet(GlamSheet.HIDE) }
            }
            if (withAudio) CamTool(Icons.Filled.RecordVoiceOver, "Voice", voice != VoiceStyle.ORIGINAL) { openSheet(GlamSheet.VOICE) }
            if (recording == null) CamTool(Icons.Filled.FlipCameraAndroid, "Flip") { front = !front; if (front) torch = false }
            CamTool(if (torch) Icons.Filled.FlashOn else Icons.Filled.FlashOff, "Flash") { if (!front) torch = !torch }
            CamTool(Icons.Filled.Timer, if (timer == 0) "Timer" else "${timer}s") { timer = when (timer) { 0 -> 3; 3 -> 10; else -> 0 } }
        }
        // countdown
        if (countdown > 0) Text("$countdown", color = Color.White, fontSize = 96.sp, fontWeight = FontWeight.Black, modifier = Modifier.align(Alignment.Center))

        // bottom: length chips, shutter, done
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(bottom = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            sheet?.let { k -> if (recording == null || paused) { GlamPanel(k, glam, { change(it) }, voice, { voice = it }, { sheet = null }); Spacer(Modifier.height(14.dp)) } }
            if (recording == null && sheet == null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 10.dp)) {
                listOf(false to "9:16", true to "16:9").forEach { (w, l) ->
                    Text(l, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(RoundedCornerShape(14.dp))
                            .background(if (wide == w) CvColors.Gradient else androidx.compose.ui.graphics.SolidColor(Color(0x55000000)))
                            .clickable { wide = w }.padding(horizontal = 16.dp, vertical = 6.dp))
                }
            }
            if (wide && sheet == null && recording == null && (deviceRot == android.view.Surface.ROTATION_0 || deviceRot == android.view.Surface.ROTATION_180)) Text(
                "Turn the phone sideways for 16:9", color = Color.White, fontSize = 13.sp,
                modifier = Modifier.padding(bottom = 8.dp).clip(RoundedCornerShape(10.dp)).background(Color(0x88000000)).padding(horizontal = 10.dp, vertical = 4.dp)
            )
            if (recording == null && sheet == null) Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(bottom = 14.dp)) {
                listOf(15 to "15s", 60 to "60s", 180 to "3m").forEach { (s, l) ->
                    Text(l, color = if (limitSec == s) Color.White else Color(0xAAFFFFFF), fontSize = 14.sp,
                        fontWeight = if (limitSec == s) FontWeight.Bold else FontWeight.Normal,
                        modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(if (limitSec == s) Color(0x55000000) else Color.Transparent)
                            .clickable { limitSec = s }.padding(horizontal = 12.dp, vertical = 5.dp))
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
                Spacer(Modifier.size(52.dp))
                val active = recording != null && !paused
                Box(
                    Modifier.size(82.dp).clip(CircleShape).border(5.dp, Color.White, CircleShape).clickable(enabled = !finishing) { onShutter() },
                    contentAlignment = Alignment.Center
                ) {
                    Box(Modifier.size(if (active) 30.dp else 64.dp).clip(if (active) RoundedCornerShape(6.dp) else CircleShape).background(Color(0xFFFF2D55)))
                }
                if (recording != null && recordedMs > 500) Box(
                    Modifier.size(52.dp).clip(CircleShape).background(CvColors.Gradient).clickable(enabled = !finishing) { finish() },
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Filled.Check, "Done", tint = Color.White, modifier = Modifier.size(30.dp)) }
                else Spacer(Modifier.size(52.dp))
            }
            Text(
                when { finishing -> "Saving..."; recording == null -> "Tap to record"; paused -> "Paused: tap to record more"; else -> "Tap to pause" },
                color = Color.White, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp)
            )
        }

        if (askLeave) Box(Modifier.fillMaxSize().background(Color(0xCC000000)).clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) {}, contentAlignment = Alignment.Center) {
            Column(Modifier.padding(28.dp).clip(RoundedCornerShape(22.dp)).background(CvColors.SurfaceHigh).padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Delete this video?", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("You have recorded ${fmt(recordedMs)}.", color = CvColors.TextSecondary, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp, bottom = 8.dp))
                Choice("Keep recording") { askLeave = false }
                Choice("Delete") { discard = true; recording?.stop(); onClose() }
            }
        }
        if (voiceAt >= 0 || voiceFailed) Box(Modifier.fillMaxSize().background(Color(0xCC000000)).clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) {}, contentAlignment = Alignment.Center) {
            Column(Modifier.padding(28.dp).clip(RoundedCornerShape(22.dp)).background(CvColors.SurfaceHigh).padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (!voiceFailed) {
                    Text(if (voice == VoiceStyle.MUTE) "Removing the sound..." else "Changing your voice...", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text("$voiceAt%", color = CvColors.TextSecondary, fontSize = 15.sp, modifier = Modifier.padding(top = 8.dp))
                } else {
                    Text("The voice could not be changed", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    Text("Your real voice is still in the video.", color = CvColors.TextSecondary, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp, bottom = 12.dp))
                    Choice("Try again") { deliver(voice) }
                    if (voice != VoiceStyle.MUTE) Choice("Remove the sound") { voice = VoiceStyle.MUTE; deliver(VoiceStyle.MUTE) }
                    Choice("Use my real voice") { deliver(VoiceStyle.ORIGINAL) }
                    Choice("Delete this video") { file.delete(); onClose() }
                }
            }
        }
    }
}

@Composable
private fun Choice(text: String, onClick: () -> Unit) = Text(text, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
    modifier = Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0x26FFFFFF)).clickable(onClick = onClick).padding(vertical = 12.dp))

@Composable
private fun Pill(text: String, back: Color) = Text(text, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
    modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(back).padding(horizontal = 12.dp, vertical = 6.dp))

@Composable
private fun CamIcon(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).clip(CircleShape).background(Color(0x55000000)).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = Color.White, modifier = Modifier.size(26.dp))
    }
}

@Composable
private fun CamTool(icon: ImageVector, label: String, on: Boolean = false, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable(onClick = onClick)) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(if (on) CvColors.Gradient else androidx.compose.ui.graphics.SolidColor(Color(0x55000000))), contentAlignment = Alignment.Center) {
            Icon(icon, label, tint = Color.White, modifier = Modifier.size(24.dp))
        }
        Text(label, color = Color.White, fontSize = 11.sp, modifier = Modifier.padding(top = 3.dp))
    }
}

private fun fmt(ms: Long): String { val s = ms / 1000; return "%d:%02d".format(s / 60, s % 60) }
