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
import androidx.compose.material.icons.filled.FlipCameraAndroid
import androidx.compose.material.icons.filled.Timer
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.clipverse.app.core.theme.CvColors
import kotlinx.coroutines.delay
import java.io.File

/*
 * ClipVerse's own camera (Record a video), TikTok / CapCut style:
 *  - flip front / back, flash (torch), timer 3 s / 10 s, length 15 s / 60 s / 3 min
 *  - tap the big button to record, tap again to pause, record more parts, then the tick
 * [onDone] gets the video file; [onFallback] = the phone's own camera app (when permission is refused or the camera fails).
 */
@Composable
fun CameraScreen(onDone: (Uri) -> Unit, onClose: () -> Unit, onFallback: () -> Unit) {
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
        if (camOk) CameraBody(micOk, onDone, onClose, onFallback)
    }
}

@SuppressLint("MissingPermission")
@Composable
private fun CameraBody(withAudio: Boolean, onDone: (Uri) -> Unit, onClose: () -> Unit, onFallback: () -> Unit) {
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

    // bind the camera (again when it is flipped; not while recording)
    DisposableEffect(front) {
        val future = ProcessCameraProvider.getInstance(ctx)
        var provider: ProcessCameraProvider? = null
        future.addListener({
            try {
                provider = future.get()
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                provider?.unbindAll()
                camera = provider?.bindToLifecycle(owner, if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
                camera?.cameraControl?.enableTorch(torch && !front)
            } catch (e: Exception) {
                com.clipverse.app.core.util.CrashReport.crumb("camera bind failed: ${e.message}")
                onFallback()
            }
        }, ContextCompat.getMainExecutor(ctx))
        onDispose { runCatching { provider?.unbindAll() } }
    }
    LaunchedEffect(torch, camera) { runCatching { camera?.cameraControl?.enableTorch(torch && !front) } }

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
                    if (!ev.hasError() || ev.error == VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED) {
                        if (file.length() > 0) onDone(Uri.fromFile(file))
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

        // progress bar (how much of the length is used)
        Box(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 6.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x55FFFFFF))) {
            Box(Modifier.fillMaxWidth((recordedMs / (limitSec * 1000f)).coerceIn(0f, 1f)).height(4.dp).background(CvColors.Gradient))
        }
        // top bar
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 16.dp, start = 8.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            CamIcon(Icons.Filled.Close, "Close") { recording?.stop(); onClose() }
            Spacer(Modifier.weight(1f))
            Text(fmt(recordedMs), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.size(44.dp))
        }
        // right side tools (hidden while recording)
        if (recording == null || paused) Column(
            Modifier.align(Alignment.CenterEnd).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (recording == null) CamTool(Icons.Filled.FlipCameraAndroid, "Flip") { front = !front; if (front) torch = false }
            CamTool(if (torch) Icons.Filled.FlashOn else Icons.Filled.FlashOff, "Flash") { if (!front) torch = !torch }
            CamTool(Icons.Filled.Timer, if (timer == 0) "Timer" else "${timer}s") { timer = when (timer) { 0 -> 3; 3 -> 10; else -> 0 } }
        }
        // countdown
        if (countdown > 0) Text("$countdown", color = Color.White, fontSize = 96.sp, fontWeight = FontWeight.Black, modifier = Modifier.align(Alignment.Center))

        // bottom: length chips, shutter, done
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(bottom = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (recording == null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 10.dp)) {
                listOf(false to "9:16", true to "16:9").forEach { (w, l) ->
                    Text(l, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(RoundedCornerShape(14.dp))
                            .background(if (wide == w) CvColors.Gradient else androidx.compose.ui.graphics.SolidColor(Color(0x55000000)))
                            .clickable { wide = w }.padding(horizontal = 16.dp, vertical = 6.dp))
                }
            }
            if (wide && recording == null && (deviceRot == android.view.Surface.ROTATION_0 || deviceRot == android.view.Surface.ROTATION_180)) Text(
                "Turn the phone sideways for 16:9", color = Color.White, fontSize = 13.sp,
                modifier = Modifier.padding(bottom = 8.dp).clip(RoundedCornerShape(10.dp)).background(Color(0x88000000)).padding(horizontal = 10.dp, vertical = 4.dp)
            )
            if (recording == null) Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(bottom = 14.dp)) {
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
    }
}

@Composable
private fun CamIcon(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).clip(CircleShape).background(Color(0x55000000)).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = Color.White, modifier = Modifier.size(26.dp))
    }
}

@Composable
private fun CamTool(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable(onClick = onClick)) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(Color(0x55000000)), contentAlignment = Alignment.Center) {
            Icon(icon, label, tint = Color.White, modifier = Modifier.size(24.dp))
        }
        Text(label, color = Color.White, fontSize = 11.sp, modifier = Modifier.padding(top = 3.dp))
    }
}

private fun fmt(ms: Long): String { val s = ms / 1000; return "%d:%02d".format(s / 60, s % 60) }
